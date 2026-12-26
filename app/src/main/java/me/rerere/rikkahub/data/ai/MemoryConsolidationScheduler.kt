package me.rerere.rikkahub.data.ai

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import me.rerere.rikkahub.data.model.Conversation
import me.rerere.rikkahub.data.model.MemoryGraphSnapshot
import java.util.concurrent.atomic.AtomicLong
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes
import kotlin.time.TimeSource
import kotlin.uuid.Uuid

/** 一个对话里还没整理进记忆库 [memoryId] 的轮数 */
data class PendingMemoryConversation(
    val conversationId: Uuid,
    val memoryId: String,
    val turns: Int,
    /**
     * 助手是否开着自动整理；关着时只记下待整理的轮数，等用户手动整理。
     * 是记下时的设置，改了开关要等下次查到这个对话才更新
     */
    val automatic: Boolean = true,
    /** 累计达到该轮次后才触发自动做梦；<= 1 且字数门槛关闭时退回兼容的空闲/切屏触发模式 */
    val minTurnsToAutoDream: Int = 1,
    /** 待整理对话累计正文总字数 */
    val chars: Int = 0,
    /** 累计达到该字数后也触发自动做梦（与轮次满足任一即可）；<= 0 表示关闭按字数触发 */
    val minCharsToAutoDream: Int = 0,
    /** 展示给用户的助手/记忆库名称（用于前台做梦提醒） */
    val displayName: String = "",
)

/** 一次整理的结果 */
data class MemoryConsolidationRun(
    val memoryId: String,
    val finishedAt: Long,
    /** 是否顺带清理了整个记忆库 */
    val fullReview: Boolean,
    val changedPaths: List<String> = emptyList(),
    val deletedPaths: List<String> = emptyList(),
    /** [changedPaths] 里各个文件在界面上显示的标题 */
    val titles: Map<String, String> = emptyMap(),
    /** 本次整理同步带来的时序关系图谱变更统计 */
    val addedNodes: Int = 0,
    val addedEdges: Int = 0,
    val supersededEdges: Int = 0,
    /** 整理进度推进了的对话；为空说明这次没有推进任何对话 */
    val advancedConversations: Set<Uuid> = emptySet(),
    /** 这次整理花了多久，由调度器填 */
    val duration: Duration = Duration.ZERO,
    val error: String? = null,
    /** 若本次是在 Kairos Agent 工坊可见对话框中执行的白盒做梦，记录对应工坊对话与工作区 */
    val dreamConversationId: Uuid? = null,
    val dreamWorkspaceId: String? = null,
    val viaWorkshop: Boolean = false,
    /** 检视过的对话标题与新增轮数/字数摘要（不含冰冷 UUID 与楼层号） */
    val inspectedConversations: List<String> = emptyList(),
    /** 模型最终输出的人话变更汇报与思考摘要 */
    val assistantReport: String? = null,
    /** 实际调用的记忆/图谱工具变更明细摘要 */
    val toolTraceSummary: String? = null,
    /** 若本次做梦执行前自动留存了轻量回滚快照，记录其快照 ID 供一键撤销 */
    val rollbackSnapshotId: String? = null,
) {
    val hasGraphChanges: Boolean get() = addedNodes > 0 || addedEdges > 0 || supersededEdges > 0
    val hasChanges: Boolean get() = changedPaths.isNotEmpty() || deletedPaths.isNotEmpty() || hasGraphChanges
}

/** 前台做梦事件：供界面在自动做梦开始与完成时弹出可点击提醒，直达 Kairos Agent 工坊对话框 */
sealed interface MemoryDreamEvent {
    val memoryId: String
    val displayName: String
    val automatic: Boolean
    val conversationId: Uuid?
    val workspaceId: String?

    data class Started(
        override val memoryId: String,
        override val displayName: String,
        val pendingTurns: Int,
        val pendingChars: Int = 0,
        override val automatic: Boolean,
        override val conversationId: Uuid? = null,
        override val workspaceId: String? = null,
    ) : MemoryDreamEvent

    data class Finished(
        override val memoryId: String,
        override val displayName: String,
        val run: MemoryConsolidationRun,
        override val automatic: Boolean,
        override val conversationId: Uuid? = run.dreamConversationId,
        override val workspaceId: String? = run.dreamWorkspaceId,
    ) : MemoryDreamEvent
}

/** 手动整理分了几批时合成一次结果：后一批的改动覆盖前一批，失败时保留失败信息 */
internal operator fun MemoryConsolidationRun.plus(next: MemoryConsolidationRun): MemoryConsolidationRun {
    val deleted = (deletedPaths - next.changedPaths.toSet() + next.deletedPaths).distinct()
    return next.copy(
        fullReview = fullReview || next.fullReview,
        changedPaths = (changedPaths + next.changedPaths).distinct() - next.deletedPaths.toSet(),
        deletedPaths = deleted,
        titles = (titles + next.titles) - deleted.toSet(),
        addedNodes = addedNodes + next.addedNodes,
        addedEdges = addedEdges + next.addedEdges,
        supersededEdges = supersededEdges + next.supersededEdges,
        advancedConversations = advancedConversations + next.advancedConversations,
        duration = duration + next.duration,
        inspectedConversations = (inspectedConversations + next.inspectedConversations).distinct(),
        assistantReport = listOfNotNull(
            assistantReport?.takeIf { it.isNotBlank() },
            next.assistantReport?.takeIf { it.isNotBlank() },
        ).joinToString("\n\n").ifBlank { null },
        toolTraceSummary = listOfNotNull(
            toolTraceSummary?.takeIf { it.isNotBlank() },
            next.toolTraceSummary?.takeIf { it.isNotBlank() },
        ).joinToString("\n").ifBlank { null },
        rollbackSnapshotId = next.rollbackSnapshotId ?: rollbackSnapshotId,
    )
}

data class MemoryConsolidationStatus(
    val pendingTurns: Int = 0,
    val pendingChars: Int = 0,
    val running: Boolean = false,
    val progressText: String? = null,
    val lastRun: MemoryConsolidationRun? = null,
    val activeDreamConversationId: Uuid? = null,
    val activeDreamWorkspaceId: String? = null,
    val lastDreamConversationId: Uuid? = null,
    val lastDreamWorkspaceId: String? = null,
    /** 最近一次做梦整理前自动留存的轻量快照 ID，供记忆页一键撤销上次做梦 */
    val lastDreamSnapshotId: String? = null,
)

/** 独立同步关系图谱（只读记忆库/对话，绝不改写 Markdown 记忆文件）的单次结果 */
data class GraphSyncRun(
    val memoryId: String,
    val finishedAt: Long,
    val addedNodes: Int = 0,
    val addedEdges: Int = 0,
    val supersededEdges: Int = 0,
    val duration: Duration = Duration.ZERO,
    val error: String? = null,
    /** 同步前快照（仅当本次同步实际改动了图谱且尚未撤回时保留，用于一键撤回） */
    val rollbackSnapshot: MemoryGraphSnapshot? = null,
    val undone: Boolean = false,
) {
    val hasChanges: Boolean get() = addedNodes > 0 || addedEdges > 0 || supersededEdges > 0
    val canUndo: Boolean get() = !undone && error == null && hasChanges && rollbackSnapshot != null
}

data class GraphSyncStatus(
    val running: Boolean = false,
    val lastRun: GraphSyncRun? = null,
)

/** 调度器依赖的整理能力，由 [MemoryConsolidator] 实现 */
interface MemoryConsolidationWorker {
    /** [conversation] 里还没整理的轮次；助手没开记忆或没有新的轮次时返回 null，没开自动整理也照样返回 */
    suspend fun pendingOf(conversation: Conversation): PendingMemoryConversation?

    /** 可能有对话没整理完的记忆库。只按更新时间粗筛，不保证真有新的轮次 */
    suspend fun memoryIdsWithUpdates(): List<String>

    /**
     * 从数据库里找出记忆库 [memoryId] 下还有轮次没整理的对话。
     * 开着和关了自动整理的助手各自最多返回一次整理能处理的数量
     */
    suspend fun findPending(memoryId: String): List<PendingMemoryConversation>

    /** 把 [conversation] 现有的内容都算作整理过，只有之后新增的轮次才会被整理 */
    suspend fun markConsolidated(conversation: Conversation)

    /**
     * 手动纠正待整理轮数：
     * - [targetTurns] <= 0：将该记忆库全部候选对话的游标推进到最新已完成轮次（清零）；
     * - [targetTurns] > 0：仅保留最近一段有内容的对话回拨到最近 [targetTurns] 个已完成轮次前，其余标为已整理。
     */
    suspend fun resetPendingTurns(
        memoryId: String,
        targetTurns: Int,
        knownConversationIds: Set<Uuid> = emptySet(),
    ): PendingResetResult? = null

    /**
     * 整理 [conversationIds] 里新增的轮次，[fullReview] 时再把整个记忆库清理一遍。
     * 没有可做的事时返回 null，失败时抛出。
     */
    suspend fun consolidate(
        memoryId: String,
        conversationIds: Set<Uuid>,
        fullReview: Boolean,
    ): MemoryConsolidationRun?

    suspend fun consolidate(
        memoryId: String,
        conversationIds: Set<Uuid>,
        fullReview: Boolean,
        onProgress: (String) -> Unit,
    ): MemoryConsolidationRun? = consolidate(memoryId, conversationIds, fullReview)

    /**
     * 整理 [conversationIds] 里新增的轮次；传入 [cutoffByConvId] 时严格截断在各对话触发瞬间的截止水位线内，
     * 绝不混入触发后用户与角色新聊的轮次，且游标最多只推进到对应 cutoff。
     */
    suspend fun consolidate(
        memoryId: String,
        conversationIds: Set<Uuid>,
        fullReview: Boolean,
        cutoffByConvId: Map<Uuid, Long>,
        onProgress: (String) -> Unit,
    ): MemoryConsolidationRun? = consolidate(memoryId, conversationIds, fullReview, onProgress)

    /** 仅同步关系图谱：只读记忆库与近期对话，绝不修改任何 Markdown 记忆文件或整理进度 */
    suspend fun syncGraph(memoryId: String): GraphSyncRun? = null

    /** 将关系图谱恢复到同步前快照 */
    suspend fun restoreGraphSnapshot(memoryId: String, snapshot: MemoryGraphSnapshot) {}
}

/** 手动纠正待整理轮数的真实落盘结果 */
data class PendingResetResult(
    val targetTurns: Int,
    val targetConversationTitle: String? = null,
    val actualPendingTurns: Int = 0,
)

/** 整理期间让进程不被系统冻结或回收；拿不到时返回的句柄什么都不做，整理照常进行 */
fun interface MemoryDreamKeepAlive {
    fun acquire(): AutoCloseable
}

/** 白盒工坊做梦单轮执行结果 */
data class WorkshopDreamRunResult(
    val conversationId: Uuid?,
    val workspaceId: String?,
    val advancedConversations: Set<Uuid> = emptySet(),
    val summaryPreview: String? = null,
    val error: String? = null,
    val fullReview: Boolean = false,
    val changedPaths: List<String> = emptyList(),
    val deletedPaths: List<String> = emptyList(),
    val titles: Map<String, String> = emptyMap(),
    val addedNodes: Int = 0,
    val addedEdges: Int = 0,
    val supersededEdges: Int = 0,
    val inspectedConversations: List<String> = emptyList(),
    val assistantReport: String? = null,
    val toolTraceSummary: String? = null,
    val rollbackSnapshotId: String? = null,
)

/** 将自动做梦落入 Kairos Agent 工坊真实可见对话线程执行，彻底消除黑盒 */
fun interface WorkshopDreamRunner {
    suspend fun runDreamInWorkshop(
        memoryId: String,
        displayName: String,
        pendingConversationIds: Set<Uuid>,
        pendingTurns: Int,
        pendingChars: Int,
        manual: Boolean,
        onThreadReady: (conversationId: Uuid, workspaceId: String) -> Unit,
        onProgress: (String) -> Unit,
    ): WorkshopDreamRunResult
}

/**
 * 决定什么时候整理记忆：对话空闲一段时间后、攒够轮数时、用户离开对话或切走应用时，或者用户手动触发。
 * 助手关了自动整理时，它的对话只在用户手动触发时整理。
 *
 * 整理以记忆库为单位，一次覆盖这个记忆库下所有有新内容的对话；同一个记忆库同一时间只跑一次。
 */
class MemoryConsolidationScheduler(
    private val scope: CoroutineScope,
    private val worker: MemoryConsolidationWorker,
    private val keepAlive: MemoryDreamKeepAlive = MemoryDreamKeepAlive { AutoCloseable {} },
    // 应用是否有界面在前台
    private val isAppVisible: () -> Boolean = { true },
    private val idleDelay: Duration = 2.minutes,
    private val maxPendingTurns: Int = 6,
    // 延迟解析白盒工坊做梦执行器，避免与 ChatService 产生循环依赖
    private val workshopDreamRunner: (() -> WorkshopDreamRunner?)? = null,
) {
    private data class ActiveRun(val token: Long, val job: Job)

    private val lock = Any()
    private val runTokenSeq = AtomicLong(0L)

    // memoryId -> (conversationId -> 待整理的对话)
    private val pending = mutableMapOf<String, Map<Uuid, PendingMemoryConversation>>()
    private val timers = mutableMapOf<String, Job>()
    private val activeRuns = mutableMapOf<String, ActiveRun>()
    private val runLocks = mutableMapOf<String, Mutex>()
    private val graphRunLocks = mutableMapOf<String, Mutex>()

    // 上次整理失败、之后还没有新轮次的记忆库
    private val failed = mutableSetOf<String>()

    private val status = MutableStateFlow<Map<String, MemoryConsolidationStatus>>(emptyMap())
    private val graphStatus = MutableStateFlow<Map<String, GraphSyncStatus>>(emptyMap())
    private val _dreamEvents = MutableSharedFlow<MemoryDreamEvent>(extraBufferCapacity = 16)
    val dreamEvents: SharedFlow<MemoryDreamEvent> = _dreamEvents.asSharedFlow()

    fun statusOf(memoryId: String): Flow<MemoryConsolidationStatus> =
        status.map { it[memoryId] ?: MemoryConsolidationStatus() }.distinctUntilChanged()

    fun graphSyncStatusOf(memoryId: String): Flow<GraphSyncStatus> =
        graphStatus.map { it[memoryId] ?: GraphSyncStatus() }.distinctUntilChanged()

    fun isRunning(memoryId: String): Boolean = synchronized(lock) {
        activeRuns[memoryId]?.job?.isActive == true || status.value[memoryId]?.running == true
    }

    /** 一轮对话结束：配置了累计轮次门槛时，未满不偷跑；攒够设定轮次后自动启动后台做梦 */
    fun onTurnFinished(conversation: Conversation) {
        // 应用不在前台时，聊天生成的前台服务一释放进程就可能被冻结，空闲计时走不完。
        // 所以趁它还在先把保活占住，一直占到这次整理结束
        val hold = if (isAppVisible()) null else keepAlive.acquire()
        scope.launch {
            var handedOver = false
            try {
                val item = worker.pendingOf(conversation) ?: return@launch
                markPending(item)
                if (!item.automatic) return@launch
                // 正在做梦期间收到新轮次：只静默记进 pending 池，绝不重复拉起冲突任务、绝不覆写状态或弹“暂不插队”
                if (isRunning(item.memoryId)) return@launch
                val bucket = synchronized(lock) { pending[item.memoryId].orEmpty() }
                if (bucket.usesThresholdGate()) {
                    if (bucket.hasReachedAutoThreshold()) {
                        handedOver = launchRun(item.memoryId, hold)
                    } else {
                        cancelTimer(item.memoryId)
                    }
                } else if (item.turns >= maxPendingTurns) {
                    handedOver = launchRun(item.memoryId, hold)
                } else {
                    restartTimer(item.memoryId, hold)
                    handedOver = true
                }
            } finally {
                if (!handedOver) hold?.close()
            }
        }
    }

    /** [fork] 是从另一个对话分叉出来的：复制过来的轮次由原对话负责整理，这里不再整理一遍 */
    suspend fun onConversationForked(fork: Conversation) {
        worker.markConsolidated(fork)
    }

    /** 应用被切到后台：仅对已达自动触发门槛（或未设轮次门槛）的记忆库立即启动，绝不因 1~2 轮偷跑 */
    fun onAppHidden() {
        synchronized(lock) {
            pending.filterValues { it.isAutoTriggerEligible() }.keys.toList()
        }.forEach(::launchRun)
    }

    /** 用户离开了对话：仅当所属记忆库满足自动触发门槛时才立即启动 */
    fun onConversationLeft(conversationId: Uuid) {
        val memoryId = synchronized(lock) {
            pending.entries.firstOrNull { (_, bucket) ->
                bucket[conversationId]?.automatic == true && bucket.isAutoTriggerEligible()
            }?.key
        } ?: return
        launchRun(memoryId)
    }

    /** 应用启动时补上进程被杀前没来得及整理的对话（同样受累计轮次门槛约束） */
    suspend fun resumePending() {
        // 每个记忆库各查各的：一起查再截断的话，对话少的记忆库会被对话多的挤掉
        worker.memoryIdsWithUpdates().forEach { memoryId ->
            mergePending(memoryId, worker.findPending(memoryId))
            val eligible = synchronized(lock) { pending[memoryId].orEmpty().isAutoTriggerEligible() }
            if (eligible) restartTimer(memoryId)
        }
    }

    /** 用户手动整理整个记忆库：先处理所有待整理的对话，再把记忆库清理一遍 */
    fun organize(memoryId: String) {
        var timerToCancel: Job? = null
        val jobToStart: Job = synchronized(lock) {
            // 查数据库要一会儿，原子检查并标成进行中，免得这期间连点几下或并发覆盖正在运行的任务
            if (activeRuns[memoryId]?.job?.isActive == true || status.value[memoryId]?.running == true) return
            val token = runTokenSeq.incrementAndGet()
            updateStatus(memoryId) { it.copy(running = true, progressText = null) }
            timerToCancel = timers.remove(memoryId)
            val job = scope.launch(start = CoroutineStart.LAZY) {
                var runEntered = false
                try {
                    // 进程重启后内存里的待整理列表可能是空的，把数据库里的也算上
                    mergePending(memoryId, worker.findPending(memoryId))
                    runEntered = true
                    run(memoryId, manual = true, token = token)
                } finally {
                    // run 自己会收尾，这里只管没走到它的情况
                    if (!runEntered) {
                        updateRunStatus(memoryId, token) { it.copy(running = false, progressText = null) }
                    }
                }
            }
            activeRuns[memoryId] = ActiveRun(token = token, job = job)
            job
        }
        timerToCancel?.cancel()
        attachRunCleanup(memoryId, activeRunTokenOf(memoryId, jobToStart), jobToStart)
        jobToStart.start()
    }

    /** 取消指定记忆库的待触发自动做梦定时器（用于手动跳入工坊做梦时避免离页瞬间撞车再插一条自动做梦）。 */
    fun cancelPendingTimer(memoryId: String) {
        cancelTimer(memoryId)
    }

    /** 主动取消正在进行的记忆整理（避免慢通道或异常长时间占用界面） */
    fun cancel(memoryId: String) {
        val (timer, job) = synchronized(lock) {
            val t = timers.remove(memoryId)
            val j = activeRuns.remove(memoryId)?.job
            updateStatus(memoryId) {
                it.copy(
                    running = false,
                    progressText = null,
                    activeDreamConversationId = null,
                    activeDreamWorkspaceId = null,
                )
            }
            t to j
        }
        timer?.cancel()
        job?.cancel()
    }

    /** 撤销上次做梦并恢复快照后，清除已失效的最近快照 ID，避免记忆页继续展示过期撤销入口。 */
    fun clearLastDreamSnapshot(memoryId: String, snapshotId: String? = null) {
        updateStatus(memoryId) { current ->
            val clearSnapshot = snapshotId == null || current.lastDreamSnapshotId == snapshotId
            val updatedLastRun = current.lastRun?.let { last ->
                if (snapshotId == null || last.rollbackSnapshotId == snapshotId) {
                    last.copy(rollbackSnapshotId = null)
                } else {
                    last
                }
            }
            current.copy(
                lastDreamSnapshotId = if (clearSnapshot) null else current.lastDreamSnapshotId,
                lastRun = updatedLastRun,
            )
        }
    }

    /** 工坊 Agent 显式调用 rp_conversation(action="mark_dream_done") 后，立即同步清理内存中的待整理计数，消除残留提示。 */
    fun markExternallyDone(memoryId: String, conversationIds: Set<Uuid>) {
        val remaining = synchronized(lock) {
            failed -= memoryId
            val next = if (conversationIds.isEmpty()) {
                emptyMap()
            } else {
                pending[memoryId].orEmpty() - conversationIds
            }
            pending[memoryId] = next
            next
        }
        if (remaining.isEmpty()) {
            cancelTimer(memoryId)
        }
        updateStatus(memoryId) {
            it.copy(
                pendingTurns = remaining.values.sumOf { item -> item.turns },
                pendingChars = remaining.values.sumOf { item -> item.chars },
            )
        }
    }

    /**
     * 手动纠正指定记忆库的待整理轮数（真实更新 Room 游标表并立即刷新内存计数）：
     * - [targetTurns] <= 0：全部标为已整理并清零（不修改任何记忆文件或图谱）；
     * - [targetTurns] > 0：将最近一段对话的游标回拨至最近 [targetTurns] 个已完成轮次前，其余标为已整理。
     */
    suspend fun resetPendingTurns(memoryId: String, targetTurns: Int): PendingResetResult? {
        if (isRunning(memoryId)) {
            throw IllegalStateException("正在做梦整理中，请先停止后再纠正轮数")
        }
        val normalizedTarget = targetTurns.coerceAtLeast(0)
        cancelTimer(memoryId)
        val knownIds = synchronized(lock) { pending[memoryId].orEmpty().keys.toSet() }
        val result = worker.resetPendingTurns(memoryId, normalizedTarget, knownIds) ?: return null
        synchronized(lock) {
            failed -= memoryId
            pending[memoryId] = emptyMap()
        }
        if (normalizedTarget > 0) {
            mergePending(memoryId, worker.findPending(memoryId))
            updateStatus(memoryId) {
                it.copy(lastRun = it.lastRun?.takeIf { last -> last.error == null })
            }
        } else {
            updateStatus(memoryId) {
                it.copy(
                    pendingTurns = 0,
                    pendingChars = 0,
                    lastRun = it.lastRun?.takeIf { last -> last.error == null },
                )
            }
        }
        return result
    }

    private fun isCurrentRun(memoryId: String, token: Long): Boolean =
        synchronized(lock) { activeRuns[memoryId]?.token == token }

    private fun activeRunTokenOf(memoryId: String, job: Job): Long =
        synchronized(lock) { activeRuns[memoryId]?.takeIf { it.job === job }?.token ?: -1L }

    private fun attachRunCleanup(memoryId: String, token: Long, job: Job, hold: AutoCloseable? = null) {
        job.invokeOnCompletion {
            hold?.close()
            if (token >= 0L) {
                synchronized(lock) {
                    if (activeRuns[memoryId]?.token == token) {
                        activeRuns.remove(memoryId)
                    }
                }
            }
        }
    }

    /** 用户手动独立同步关系图谱：只读记忆库与近期对话，物理隔离绝不修改 Markdown 记忆文件 */
    fun syncGraph(memoryId: String) {
        val accepted = synchronized(lock) {
            if (graphStatus.value[memoryId]?.running == true) {
                false
            } else {
                updateGraphStatus(memoryId) { it.copy(running = true) }
                true
            }
        }
        if (!accepted) return
        scope.launch {
            val mutex = synchronized(lock) { graphRunLocks.getOrPut(memoryId) { Mutex() } }
            var completedInside = false
            try {
                mutex.withLock {
                    synchronized(lock) { updateGraphStatus(memoryId) { it.copy(running = true) } }
                    val hold = keepAlive.acquire()
                    val started = TimeSource.Monotonic.markNow()
                    var run: GraphSyncRun? = null
                    try {
                        run = (worker.syncGraph(memoryId) ?: GraphSyncRun(
                            memoryId = memoryId,
                            finishedAt = System.currentTimeMillis(),
                        )).copy(duration = started.elapsedNow())
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        run = GraphSyncRun(
                            memoryId = memoryId,
                            finishedAt = System.currentTimeMillis(),
                            duration = started.elapsedNow(),
                            error = e.message ?: e.toString(),
                        )
                    } finally {
                        completedInside = true
                        hold.close()
                        synchronized(lock) {
                            updateGraphStatus(memoryId) { it.copy(running = false, lastRun = run ?: it.lastRun) }
                        }
                    }
                }
            } finally {
                if (!completedInside) {
                    synchronized(lock) {
                        updateGraphStatus(memoryId) { it.copy(running = false) }
                    }
                }
            }
        }
    }

    /** 一键撤回上次图谱同步，恢复到同步前的节点与关系边快照 */
    fun undoLastGraphSync(memoryId: String) {
        val accepted = synchronized(lock) {
            val current = graphStatus.value[memoryId]
            if (current == null || current.running || current.lastRun?.canUndo != true) {
                false
            } else {
                updateGraphStatus(memoryId) { it.copy(running = true) }
                true
            }
        }
        if (!accepted) return
        scope.launch {
            val mutex = synchronized(lock) { graphRunLocks.getOrPut(memoryId) { Mutex() } }
            var completedInside = false
            try {
                mutex.withLock {
                    val latestRun = graphStatus.value[memoryId]?.lastRun
                    val targetSnapshot = latestRun?.takeIf { it.canUndo }?.rollbackSnapshot
                    if (targetSnapshot == null) {
                        completedInside = true
                        synchronized(lock) { updateGraphStatus(memoryId) { it.copy(running = false) } }
                        return@withLock
                    }
                    var nextRun: GraphSyncRun = latestRun
                    try {
                        worker.restoreGraphSnapshot(memoryId, targetSnapshot)
                        nextRun = latestRun.copy(
                            finishedAt = System.currentTimeMillis(),
                            rollbackSnapshot = null,
                            undone = true,
                            error = null,
                        )
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        nextRun = latestRun.copy(error = e.message ?: e.toString())
                    } finally {
                        completedInside = true
                        synchronized(lock) {
                            updateGraphStatus(memoryId) {
                                it.copy(
                                    running = false,
                                    lastRun = nextRun,
                                )
                            }
                        }
                    }
                }
            } finally {
                if (!completedInside) {
                    synchronized(lock) {
                        updateGraphStatus(memoryId) { it.copy(running = false) }
                    }
                }
            }
        }
    }

    private fun launchRun(memoryId: String, hold: AutoCloseable? = null): Boolean {
        val (token, jobToStart) = synchronized(lock) {
            if (activeRuns[memoryId]?.job?.isActive == true || status.value[memoryId]?.running == true) return false
            val nextToken = runTokenSeq.incrementAndGet()
            val job = scope.launch(start = CoroutineStart.LAZY) {
                runAutomatically(memoryId, token = nextToken)
            }
            activeRuns[memoryId] = ActiveRun(token = nextToken, job = job)
            nextToken to job
        }
        attachRunCleanup(memoryId, token, jobToStart, hold)
        jobToStart.start()
        return true
    }

    private suspend fun runAutomatically(memoryId: String, token: Long? = null) {
        cancelTimer(memoryId)
        val selfJob = currentCoroutineContext().job
        val activeToken: Long
        if (token != null) {
            activeToken = token
        } else {
            val acquired = synchronized(lock) {
                if (activeRuns[memoryId]?.job?.isActive == true) null
                else runTokenSeq.incrementAndGet().also { next ->
                    activeRuns[memoryId] = ActiveRun(token = next, job = selfJob)
                }
            } ?: return
            attachRunCleanup(memoryId, acquired, selfJob)
            activeToken = acquired
        }
        run(memoryId, manual = false, token = activeToken)
    }

    /**
     * 整理这个记忆库下所有待整理的对话。
     *
     * [manual] 时先顺带清理整个记忆库，关了自动整理的助手的对话也算上；一次处理不完就接着整理，直到处理完。
     * 自动整理一次只处理一批，剩下的交给定时器。
     */
    private suspend fun run(
        memoryId: String,
        manual: Boolean,
        token: Long,
    ): MemoryConsolidationRun? = synchronized(lock) { runLocks.getOrPut(memoryId) { Mutex() } }.withLock {
        if (!isCurrentRun(memoryId, token)) return@withLock null
        // 失败后不自动重试，免得模型一直出错时每次切走应用、离开对话都再调用一遍；
        // 待整理的内容留着，等下一轮对话结束或用户手动触发
        if (!manual && synchronized(lock) { memoryId in failed }) return null
        val initialPending = pendingOf(memoryId, manual)
        if (!manual && initialPending.isEmpty()) return null
        if (!manual && !initialPending.isAutoTriggerEligible()) return null

        val displayName = initialPending.values.firstOrNull { it.displayName.isNotBlank() }?.displayName.orEmpty()
        val initialTurns = initialPending.values.sumOf { it.turns }
        val initialChars = initialPending.values.sumOf { it.chars }

        // 自动与手动做梦均优先走极速冻结快照 + 白盒工坊落盘通道（用户可随时点进看变更汇报、直接沟通返工/撤回）
        val activeWorkshopRunner = workshopDreamRunner?.invoke()
        if (activeWorkshopRunner != null) {
            return@withLock runInWorkshop(
                runner = activeWorkshopRunner,
                memoryId = memoryId,
                displayName = displayName,
                initialPending = initialPending,
                initialTurns = initialTurns,
                initialChars = initialChars,
                manual = manual,
                token = token,
            )
        }

        updateRunStatus(memoryId, token) { it.copy(running = true, progressText = null) }
        if (isCurrentRun(memoryId, token)) {
            _dreamEvents.tryEmit(
                MemoryDreamEvent.Started(
                    memoryId = memoryId,
                    displayName = displayName,
                    pendingTurns = initialTurns,
                    pendingChars = initialChars,
                    automatic = !manual,
                )
            )
        }
        var run: MemoryConsolidationRun? = null
        val hold = keepAlive.acquire()
        try {
            var fullReview = manual
            while (true) {
                val requestedIds = pendingOf(memoryId, manual).keys
                val pass = runOnce(memoryId, requestedIds, fullReview, token)
                if (pass != null) run = run?.let { it + pass } ?: pass
                if (pass?.error != null) break
                // 有对话可能因为超出长度预算被留到下一次，从数据库里再找一遍
                mergePending(memoryId, worker.findPending(memoryId))
                val eligibleLeft = synchronized(lock) { pending[memoryId].orEmpty().isAutoTriggerEligible() }
                // 一批没推进任何对话（进度写不进数据库）就停下，否则同一批会一直被交给模型
                val advanced = pass?.advancedConversations.orEmpty().isNotEmpty()
                if (!manual || !advanced || pendingOf(memoryId, manual).isEmpty()) {
                    if (eligibleLeft && advanced) {
                        restartTimer(memoryId)
                    } else if (!advanced && pass != null && (requestedIds.isNotEmpty() || eligibleLeft)) {
                        synchronized(lock) { failed += memoryId }
                    }
                    break
                }
                fullReview = false
            }
        } finally {
            hold.close()
            updateRunStatus(memoryId, token) {
                it.copy(
                    running = false,
                    progressText = null,
                    activeDreamConversationId = null,
                    activeDreamWorkspaceId = null,
                    lastRun = run ?: it.lastRun,
                    lastDreamSnapshotId = run?.rollbackSnapshotId?.takeIf { id -> id.isNotBlank() }
                        ?: it.lastDreamSnapshotId,
                )
            }
            if (isCurrentRun(memoryId, token)) {
                run?.let { completed ->
                    _dreamEvents.tryEmit(
                        MemoryDreamEvent.Finished(
                            memoryId = memoryId,
                            displayName = displayName,
                            run = completed,
                            automatic = !manual,
                        )
                    )
                }
            }
        }
        run
    }

    /** 白盒做梦：走极速冻结快照整理并将变更汇报落盘到 Kairos Agent 工坊可见对话线程，广播可点击直达的对话 ID 与工作区 ID */
    private suspend fun runInWorkshop(
        runner: WorkshopDreamRunner,
        memoryId: String,
        displayName: String,
        initialPending: Map<Uuid, PendingMemoryConversation>,
        initialTurns: Int,
        initialChars: Int,
        manual: Boolean,
        token: Long,
    ): MemoryConsolidationRun? {
        val started = TimeSource.Monotonic.markNow()
        val pendingIds = initialPending.keys.toSet()
        var startedEmitted = false
        var activeConvId: Uuid? = null
        var activeWsId: String? = null
        var completedRun: MemoryConsolidationRun? = null

        updateRunStatus(memoryId, token) {
            it.copy(
                running = true,
                progressText = null,
            )
        }

        val hold = keepAlive.acquire()
        try {
            val result = try {
                runner.runDreamInWorkshop(
                    memoryId = memoryId,
                    displayName = displayName,
                    pendingConversationIds = pendingIds,
                    pendingTurns = initialTurns,
                    pendingChars = initialChars,
                    manual = manual,
                    onThreadReady = { convId, wsId ->
                        if (!isCurrentRun(memoryId, token)) return@runDreamInWorkshop
                        activeConvId = convId
                        activeWsId = wsId
                        updateRunStatus(memoryId, token) {
                            it.copy(
                                activeDreamConversationId = convId,
                                activeDreamWorkspaceId = wsId,
                                lastDreamConversationId = convId,
                                lastDreamWorkspaceId = wsId,
                            )
                        }
                        if (!startedEmitted && isCurrentRun(memoryId, token)) {
                            startedEmitted = true
                            _dreamEvents.tryEmit(
                                MemoryDreamEvent.Started(
                                    memoryId = memoryId,
                                    displayName = displayName,
                                    pendingTurns = initialTurns,
                                    pendingChars = initialChars,
                                    automatic = !manual,
                                    conversationId = convId,
                                    workspaceId = wsId,
                                )
                            )
                        }
                    },
                    onProgress = { progress ->
                        updateRunStatus(memoryId, token) { current ->
                            if (current.running) current.copy(progressText = progress) else current
                        }
                    },
                )
            } catch (e: CancellationException) {
                if (!currentCoroutineContext().isActive) throw e
                // 用户手动停止：安静收尾，并抑制到下一轮新对话再自动触发，避免离页/切后台死循环重拉
                synchronized(lock) { failed += memoryId }
                return null
            } catch (e: Exception) {
                WorkshopDreamRunResult(
                    conversationId = activeConvId,
                    workspaceId = activeWsId,
                    error = e.message ?: e.toString(),
                )
            }

            val finalConvId = result.conversationId ?: activeConvId
            val finalWsId = result.workspaceId ?: activeWsId
            completedRun = MemoryConsolidationRun(
                memoryId = memoryId,
                finishedAt = System.currentTimeMillis(),
                fullReview = result.fullReview || manual,
                changedPaths = result.changedPaths,
                deletedPaths = result.deletedPaths,
                titles = result.titles,
                addedNodes = result.addedNodes,
                addedEdges = result.addedEdges,
                supersededEdges = result.supersededEdges,
                advancedConversations = result.advancedConversations,
                duration = started.elapsedNow(),
                error = result.error,
                dreamConversationId = finalConvId,
                dreamWorkspaceId = finalWsId,
                viaWorkshop = true,
                inspectedConversations = result.inspectedConversations,
                assistantReport = result.assistantReport,
                toolTraceSummary = result.toolTraceSummary,
                rollbackSnapshotId = result.rollbackSnapshotId,
            )

            val remaining = synchronized(lock) {
                if (result.error != null) {
                    failed += memoryId
                    pending[memoryId].orEmpty()
                } else {
                    if (result.advancedConversations.isEmpty() && pendingIds.isNotEmpty()) {
                        failed += memoryId
                    } else {
                        failed -= memoryId
                    }
                    val cleared = pending[memoryId].orEmpty() - result.advancedConversations
                    pending[memoryId] = cleared
                    cleared
                }
            }
            updateRunStatus(memoryId, token) {
                it.copy(
                    pendingTurns = remaining.values.sumOf { item -> item.turns },
                    pendingChars = remaining.values.sumOf { item -> item.chars },
                    lastDreamConversationId = finalConvId ?: it.lastDreamConversationId,
                    lastDreamWorkspaceId = finalWsId ?: it.lastDreamWorkspaceId,
                )
            }
            // 重新核实数据库里在做梦期间新产生的对话轮次，确保不会被整条抹掉；若残余本身也已达标则排定时空闲接力
            if (result.error == null) {
                val hasEligibleLeft = runCatching {
                    mergePending(memoryId, worker.findPending(memoryId))
                    synchronized(lock) { pending[memoryId].orEmpty().isAutoTriggerEligible() }
                }.getOrDefault(false)
                if (hasEligibleLeft && result.advancedConversations.isNotEmpty()) {
                    restartTimer(memoryId)
                }
            }
        } finally {
            hold.close()
            updateRunStatus(memoryId, token) {
                it.copy(
                    running = false,
                    progressText = null,
                    activeDreamConversationId = null,
                    activeDreamWorkspaceId = null,
                    lastRun = completedRun ?: it.lastRun,
                    lastDreamSnapshotId = completedRun?.rollbackSnapshotId?.takeIf { id -> id.isNotBlank() }
                        ?: it.lastDreamSnapshotId,
                )
            }
            if (isCurrentRun(memoryId, token)) {
                completedRun?.let { run ->
                    _dreamEvents.tryEmit(
                        MemoryDreamEvent.Finished(
                            memoryId = memoryId,
                            displayName = displayName,
                            run = run,
                            automatic = !manual,
                            conversationId = run.dreamConversationId,
                            workspaceId = run.dreamWorkspaceId,
                        )
                    )
                }
            }
        }
        return completedRun
    }

    // 整理一批，失败时记下来并返回带 error 的结果；整理完的对话从待整理列表里拿掉，有剩下的由调用方重新找
    private suspend fun runOnce(
        memoryId: String,
        ids: Set<Uuid>,
        fullReview: Boolean,
        token: Long,
    ): MemoryConsolidationRun? {
        val started = TimeSource.Monotonic.markNow()
        val result = try {
            worker.consolidate(memoryId, ids, fullReview) { progress ->
                updateRunStatus(memoryId, token) { current ->
                    if (current.running) current.copy(progressText = progress) else current
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            MemoryConsolidationRun(
                memoryId = memoryId,
                finishedAt = System.currentTimeMillis(),
                fullReview = fullReview,
                error = e.message ?: e.toString(),
            )
        }?.copy(duration = started.elapsedNow())
        synchronized(lock) {
            if (result?.error != null) {
                failed += memoryId
            } else {
                failed -= memoryId
                pending[memoryId] = pending[memoryId].orEmpty() - ids
            }
        }
        return result
    }

    private fun pendingOf(memoryId: String, manual: Boolean): Map<Uuid, PendingMemoryConversation> =
        synchronized(lock) { pending[memoryId].orEmpty().filterValues { manual || it.automatic } }

    // [hold] 交给定时器管：占到整理结束，定时器被取消或被新的顶掉时放开
    private fun restartTimer(memoryId: String, hold: AutoCloseable? = null) {
        val timer = scope.launch(start = CoroutineStart.LAZY) {
            delay(idleDelay)
            // 整理开始时会取消还在等的定时器，先把自己摘出来，免得被自己取消
            val self = currentCoroutineContext().job
            synchronized(lock) { if (timers[memoryId] === self) timers.remove(memoryId) }
            runAutomatically(memoryId)
        }
        if (hold != null) timer.invokeOnCompletion { hold.close() }
        synchronized(lock) { timers.put(memoryId, timer) }?.cancel()
        timer.start()
    }

    private fun cancelTimer(memoryId: String) {
        synchronized(lock) { timers.remove(memoryId) }?.cancel()
    }

    private fun markPending(item: PendingMemoryConversation) {
        synchronized(lock) { failed -= item.memoryId }
        mergePending(item.memoryId, listOf(item))
    }

    /**
     * 把 [items] 并进待整理列表，返回这个记忆库现在是否有要自动整理的对话。
     *
     * 不能整个换掉：[items] 是从数据库查出来的，查询期间结束的轮次不在里面，换掉会把它们刚记下的待整理弄丢。
     */
    private fun mergePending(memoryId: String, items: List<PendingMemoryConversation>): Boolean {
        val conversations = synchronized(lock) {
            val current = pending[memoryId].orEmpty().toMutableMap()
            for (incoming in items) {
                val existing = current[incoming.conversationId]
                current[incoming.conversationId] = if (existing == null) {
                    incoming
                } else {
                    incoming.copy(
                        turns = maxOf(existing.turns, incoming.turns),
                        chars = maxOf(existing.chars, incoming.chars),
                    )
                }
            }
            current.toMap().also { pending[memoryId] = it }
        }
        updateStatus(memoryId) {
            it.copy(
                pendingTurns = conversations.values.sumOf { item -> item.turns },
                pendingChars = conversations.values.sumOf { item -> item.chars },
            )
        }
        return conversations.hasAutomatic()
    }

    private fun Map<Uuid, PendingMemoryConversation>.hasAutomatic() = values.any { it.automatic }

    private fun Map<Uuid, PendingMemoryConversation>.usesThresholdGate(): Boolean =
        values.any { it.automatic && (it.minTurnsToAutoDream > 1 || it.minCharsToAutoDream > 0) }

    private fun Map<Uuid, PendingMemoryConversation>.hasReachedAutoThreshold(): Boolean {
        val autoItems = values.filter { it.automatic }
        if (autoItems.isEmpty()) return false
        val turnThreshold = autoItems.map { it.minTurnsToAutoDream }.filter { it > 0 }.minOrNull()
        val reachedTurns = turnThreshold != null && autoItems.sumOf { it.turns } >= turnThreshold
        val charThreshold = autoItems.map { it.minCharsToAutoDream }.filter { it > 0 }.minOrNull()
        val reachedChars = charThreshold != null && autoItems.sumOf { it.chars } >= charThreshold
        return reachedTurns || reachedChars
    }

    private fun Map<Uuid, PendingMemoryConversation>.isAutoTriggerEligible(): Boolean =
        hasAutomatic() && (!usesThresholdGate() || hasReachedAutoThreshold())

    private fun updateRunStatus(
        memoryId: String,
        token: Long,
        transform: (MemoryConsolidationStatus) -> MemoryConsolidationStatus,
    ) {
        synchronized(lock) {
            if (activeRuns[memoryId]?.token == token) {
                updateStatus(memoryId, transform)
            }
        }
    }

    private fun updateStatus(memoryId: String, transform: (MemoryConsolidationStatus) -> MemoryConsolidationStatus) {
        status.update { it + (memoryId to transform(it[memoryId] ?: MemoryConsolidationStatus())) }
    }

    private fun updateGraphStatus(memoryId: String, transform: (GraphSyncStatus) -> GraphSyncStatus) {
        graphStatus.update { it + (memoryId to transform(it[memoryId] ?: GraphSyncStatus())) }
    }
}
