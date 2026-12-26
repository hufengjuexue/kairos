package me.rerere.rikkahub.data.ai

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import me.rerere.rikkahub.data.ai.tools.dialogueMessages
import me.rerere.rikkahub.data.ai.workspace.RpSnapshotManager
import me.rerere.rikkahub.data.datastore.SettingsStore
import me.rerere.rikkahub.data.db.dao.MemoryConsolidationDAO
import me.rerere.rikkahub.data.model.Assistant
import me.rerere.rikkahub.data.model.memoryTitleOf
import me.rerere.rikkahub.data.repository.ConversationRepository
import me.rerere.rikkahub.data.repository.WorkspaceRepository
import me.rerere.rikkahub.data.repository.memoryId
import me.rerere.rikkahub.service.ChatService
import kotlin.uuid.Uuid

private const val DREAM_THREAD_PREFS = "kairos_dream_threads"

/**
 * 活跃做梦对话的冻结水位线登记表：
 * `memoryId -> (rpConversationId -> frozenCutoffEpochMs)`。
 * 让工坊真 Agent 对话收尾调用 `rp_conversation(action="mark_dream_done")` 时自动钳位到触发瞬间的截止时间，
 * 既不在聊天框里塞 13 位时间戳数字，也确保做梦期间用户新聊的轮次绝不被误吞。
 */
internal object DreamCutoffRegistry {
    private val lock = Any()
    private val active = mutableMapOf<String, Map<Uuid, Long>>()

    fun register(memoryId: String, cutoffs: Map<Uuid, Long>) {
        synchronized(lock) {
            active[memoryId] = cutoffs.toMap()
        }
    }

    fun get(memoryId: String): Map<Uuid, Long>? = synchronized(lock) {
        active[memoryId]
    }

    fun clear(memoryId: String, expected: Map<Uuid, Long>) {
        synchronized(lock) {
            if (active[memoryId] === expected || active[memoryId] == expected) {
                active.remove(memoryId)
            }
        }
    }
}

/** 某个角色/记忆库在 Kairos Agent 工坊里绑定的活跃做梦对话线程。 */
data class DreamThreadRef(
    val conversationId: Uuid,
    val workspaceId: String,
)

/**
 * 持久化 `memoryId -> DreamThreadRef`，让自动做梦和手动做梦默认续接在同一个可见工坊对话里，
 * 由用户自己决定何时开新对话。
 */
class WorkshopDreamThreadStore(
    private val prefs: SharedPreferences? = null,
) {
    private val lock = Any()
    private val entries = mutableMapOf<String, DreamThreadRef>()
    private val _threadsFlow = MutableStateFlow<Map<String, DreamThreadRef>>(emptyMap())
    val threadsFlow: StateFlow<Map<String, DreamThreadRef>> = _threadsFlow.asStateFlow()

    init {
        if (prefs != null) {
            val loaded = mutableMapOf<String, DreamThreadRef>()
            prefs.all.forEach { (key, value) ->
                val raw = value as? String ?: return@forEach
                decodeRef(raw)?.let { loaded[key] = it }
            }
            entries.putAll(loaded)
            _threadsFlow.value = loaded.toMap()
        }
    }

    fun get(memoryId: String): DreamThreadRef? = synchronized(lock) { entries[memoryId] }

    fun observe(memoryId: String) = threadsFlow.map { it[memoryId] }

    fun set(memoryId: String, ref: DreamThreadRef) {
        synchronized(lock) {
            entries[memoryId] = ref
            prefs?.edit()?.putString(memoryId, encodeRef(ref))?.apply()
            _threadsFlow.value = entries.toMap()
        }
    }

    fun clear(memoryId: String) {
        synchronized(lock) {
            entries.remove(memoryId)
            prefs?.edit()?.remove(memoryId)?.apply()
            _threadsFlow.value = entries.toMap()
        }
    }

    companion object {
        fun fromContext(context: Context): WorkshopDreamThreadStore =
            WorkshopDreamThreadStore(
                context.getSharedPreferences(DREAM_THREAD_PREFS, Context.MODE_PRIVATE)
            )

        internal fun encodeRef(ref: DreamThreadRef): String = "${ref.conversationId}|${ref.workspaceId}"

        internal fun decodeRef(raw: String): DreamThreadRef? {
            val sep = raw.indexOf('|')
            if (sep <= 0 || sep >= raw.lastIndex) return null
            val convId = runCatching { Uuid.parse(raw.substring(0, sep)) }.getOrNull() ?: return null
            val wsId = raw.substring(sep + 1).takeIf { it.isNotBlank() } ?: return null
            return DreamThreadRef(conversationId = convId, workspaceId = wsId)
        }
    }
}

/** 构造统一的白盒工坊做梦指令：自动/手动均透明汇报，听候用户进一步修改或决定。 */
internal fun buildWorkshopDreamPrompt(
    assistantName: String,
    assistantId: Uuid,
    pendingTurns: Int = 0,
    pendingChars: Int = 0,
    pendingConversationIds: Set<Uuid> = emptySet(),
    automatic: Boolean = false,
): String = buildString {
    val charName = assistantName.ifBlank { "当前角色" }
    if (automatic) {
        val stats = buildList {
            if (pendingTurns > 0) add("累计新增约 $pendingTurns 轮")
            if (pendingChars > 0) add("约 $pendingChars 字")
        }.joinToString("、")
        val statsSuffix = if (stats.isNotEmpty()) "（$stats）" else ""
        appendLine("【自动做梦触发】请按 `rp-memory-workshop` 技能为角色「$charName」(assistant_id=$assistantId) 做一次记忆与关系图谱整理$statsSuffix：")
    } else {
        appendLine("请按 `rp-memory-workshop` 技能为角色「$charName」(assistant_id=$assistantId) 做一次记忆与关系图谱整理：")
    }
    if (pendingConversationIds.isNotEmpty()) {
        val ids = pendingConversationIds.joinToString(", ") { it.toString() }
        appendLine("1. 重点检查该角色本次未整理的新增对话（conversation_id: $ids）及对应最新楼层；")
    } else {
        appendLine("1. 检查该角色近期未整理的新增对话与楼层；")
    }
    appendLine("2. 对照现有记忆与时序关系图谱，通过 `rp_memory` 与 `rp_graph` 安全更新后，立刻调用 `rp_conversation(action=\"mark_dream_done\")` 推进整理游标（不要等到最后写汇报时才调用）；")
    appendLine("3. 最后给我一份简短、客观、中性的变更汇报（仅列出检视了哪些对话、新增/修改/删除了哪些记忆文件与图谱关系及原因）；严禁复述对话里的敏感或露骨原文细节，以免触发输出审核截断。若我需要调整、撤回或补充会直接在这条对话里回复你。")
}.trim()

internal fun buildWorkshopDreamTitle(assistantName: String): String {
    val label = assistantName.ifBlank { "角色" }
    return "做梦整理 · $label"
}

/** 构造白盒做梦记录的简明触发摘要（USER 消息），绝不输出冰冷 UUID 与楼层号。 */
internal fun buildWorkshopDreamTriggerSummary(
    assistantName: String,
    manual: Boolean,
    inspectedConversations: List<String>,
    pendingTurns: Int,
    pendingChars: Int,
): String = buildString {
    val charName = assistantName.ifBlank { "当前角色" }
    val kind = if (manual) "手动做梦整理" else "自动做梦整理"
    val stats = buildList {
        if (pendingTurns > 0) add("约 $pendingTurns 轮")
        if (pendingChars > 0) add("约 $pendingChars 字")
    }.joinToString(" · ")
    val statsSuffix = if (stats.isNotEmpty()) "（$stats）" else ""
    append("【$kind】角色「$charName」$statsSuffix")
    if (inspectedConversations.isNotEmpty()) {
        append("\n检视范围：")
        append(inspectedConversations.joinToString("、"))
    }
    if (manual) {
        append("\n模式：含全库记忆与关系图谱一致性核查")
    }
}

/** 构造白盒做梦记录的清晰变更汇报（ASSISTANT 消息），供用户核对并随时直接回复返工/撤回。 */
internal fun buildWorkshopDreamReportMarkdown(
    run: MemoryConsolidationRun,
): String = buildString {
    val summaryBits = buildList {
        if (run.changedPaths.isNotEmpty()) {
            val labels = run.changedPaths.joinToString("、") { path ->
                run.titles[path]?.takeIf { it.isNotBlank() } ?: memoryTitleOf(path.substringAfterLast('/').removeSuffix(".md"))
            }
            add("更新记忆：$labels")
        }
        if (run.deletedPaths.isNotEmpty()) {
            val labels = run.deletedPaths.joinToString("、") { path ->
                memoryTitleOf(path.substringAfterLast('/').removeSuffix(".md"))
            }
            add("删除记忆：$labels")
        }
        val graphBits = buildList {
            if (run.addedNodes > 0) add("新增实体 ${run.addedNodes}")
            if (run.addedEdges > 0) add("新增关系 ${run.addedEdges}")
            if (run.supersededEdges > 0) add("归档旧关系 ${run.supersededEdges}")
        }
        if (graphBits.isNotEmpty()) {
            add("关系图谱：${graphBits.joinToString(" · ")}")
        }
    }
    if (summaryBits.isNotEmpty()) {
        appendLine("**本次变更概览**")
        summaryBits.forEach { appendLine("- $it") }
        appendLine()
    }
    val report = run.assistantReport?.trim().orEmpty()
    if (report.isNotEmpty()) {
        appendLine(report)
        appendLine()
    }
    val trace = run.toolTraceSummary?.trim().orEmpty()
    if (trace.isNotEmpty()) {
        appendLine("<details><summary>执行明细（记忆与图谱工具）</summary>")
        appendLine()
        appendLine(trace)
        appendLine("</details>")
        appendLine()
    }
    append("_以上记录基于触发瞬间冻结的增量对话整理，不会混入期间新聊内容。若发现遗漏、写错或想撤回，直接在这条对话里回复我即可。_")
    run.rollbackSnapshotId?.takeIf { it.isNotBlank() }?.let { snapshotId ->
        appendLine()
        append("已自动留存整理前快照（ID: $snapshotId），不满意可在角色记忆页一键撤销，或直接在这里回复我微调。")
    }
}.trim()

/**
 * 白盒工坊真实对话做梦协调器：
 * - 手动与自动做梦统一走真正的 Kairos Agent 工坊自然对话（[ChatService.runWorkshopDreamTurn]），
 *   绝不走后台黑盒批处理（也不搞只把批处理日志镜像进聊天框的伪直播）；
 * - 依赖工坊原生直连数据库的 7 大 `rp_*` 工具（零 PRoot/Python 翻楼层开销），
 *   用户在对话框里实时看到 Agent 的每一步思考与工具调用，随时可点停止打断、中途插话引导、完成后继续返工。
 */
class WorkshopDreamCoordinator(
    private val settingsStore: SettingsStore,
    private val workspaceRepository: WorkspaceRepository,
    private val conversationRepository: ConversationRepository,
    private val consolidationDAO: MemoryConsolidationDAO,
    private val threadStore: WorkshopDreamThreadStore,
    private val lazyChatService: Lazy<ChatService>,
    private val consolidationWorker: MemoryConsolidationWorker? = null,
    private val lazyScheduler: Lazy<MemoryConsolidationScheduler>? = null,
    private val rpSnapshotManager: RpSnapshotManager? = null,
) : WorkshopDreamRunner {

    private val resolveMutex = Mutex()

    fun observeThread(memoryId: String) = threadStore.observe(memoryId)

    /** 检查该记忆库当前绑定的工坊做梦对话是否仍然存在（内存优先、Room 兜底，避免刚新建尚未落库被误清）。 */
    suspend fun findExistingThread(memoryId: String): DreamThreadRef? {
        val saved = threadStore.get(memoryId) ?: return null
        val existing = lazyChatService.value.getConversation(saved.conversationId)
            ?: conversationRepository.getConversationById(saved.conversationId)
        if (existing != null && existing.isWorkspaceChat && existing.workspaceId == saved.workspaceId) {
            return saved
        }
        threadStore.clear(memoryId)
        return null
    }

    /**
     * 解析该角色要使用的工坊做梦对话框：
     * - [forceNew] = false：若上次的做梦对话仍存在且归属同一工作区，直接复用；否则自动新建；
     * - [forceNew] = true：由用户主动决定新开一条干净的工坊做梦对话，并将其设为新的活跃做梦对话。
     */
    suspend fun resolveOrCreateThread(
        assistant: Assistant,
        forceNew: Boolean = false,
    ): DreamThreadRef = resolveMutex.withLock {
        val memoryId = assistant.memoryId
        val targetWorkspaceId = workspaceRepository.resolveWorkspaceForAssistant(assistant).id
        if (!forceNew) {
            val saved = threadStore.get(memoryId)
            if (saved != null && saved.workspaceId == targetWorkspaceId) {
                val existing = lazyChatService.value.getConversation(saved.conversationId)
                    ?: conversationRepository.getConversationById(saved.conversationId)
                if (existing != null && existing.isWorkspaceChat && existing.workspaceId == saved.workspaceId) {
                    return@withLock saved
                }
            }
        }
        val created = DreamThreadRef(
            conversationId = Uuid.random(),
            workspaceId = targetWorkspaceId,
        )
        threadStore.set(memoryId, created)
        created
    }

    /**
     * 手动发起白盒做梦：
     * - 直接在角色绑定的可见工坊对话里向真正的 Kairos Agent 发送自然指令（[runDreamInWorkshop] → `runWorkshopDreamTurn`）；
     * - 若当前已在做梦，直接返回正在承载本次做梦的对话框坐标，绝不报错或弹“暂不插队”；
     * - 否则立即初始化目标可见对话框并在调度器后台协程拉起真实 Agent 对话，立即返回坐标供界面跳转。
     */
    suspend fun startManualDreamInWorkshop(
        assistant: Assistant,
        pendingTurns: Int = 0,
        pendingChars: Int = 0,
        forceNew: Boolean = false,
    ): DreamThreadRef {
        val scheduler = lazyScheduler?.value
        if (scheduler != null && scheduler.isRunning(assistant.memoryId)) {
            return prepareManualDreamThread(assistant, forceNew = false)
        }
        val ref = prepareManualDreamThread(assistant, forceNew = forceNew)
        checkNotNull(scheduler) {
            "MemoryConsolidationScheduler 未注入 WorkshopDreamCoordinator，无法启动后台极速做梦"
        }
        scheduler.organize(assistant.memoryId)
        return ref
    }

    /** 手动跳入工坊做梦前，确保目标对话已初始化并带有清晰标题（仅空标题新对话才写标题）。 */
    suspend fun prepareManualDreamThread(
        assistant: Assistant,
        forceNew: Boolean = false,
    ): DreamThreadRef {
        val ref = resolveOrCreateThread(assistant, forceNew = forceNew)
        lazyChatService.value.ensureWorkshopDreamConversation(
            conversationId = ref.conversationId,
            workspaceId = ref.workspaceId,
            assistantId = assistant.id,
            initialTitle = buildWorkshopDreamTitle(assistant.name),
        )
        return ref
    }

    override suspend fun runDreamInWorkshop(
        memoryId: String,
        displayName: String,
        pendingConversationIds: Set<Uuid>,
        pendingTurns: Int,
        pendingChars: Int,
        manual: Boolean,
        onThreadReady: (conversationId: Uuid, workspaceId: String) -> Unit,
        onProgress: (String) -> Unit,
    ): WorkshopDreamRunResult {
        val settings = settingsStore.awaitLoaded()
        val assistant = settings.assistants.firstOrNull { it.enableMemory && it.memoryId == memoryId }
            ?: return WorkshopDreamRunResult(
                conversationId = null,
                workspaceId = null,
                error = "未找到启用记忆的角色 ($memoryId)",
            )
        val charName = assistant.name.ifBlank { displayName }
        val dreamTitle = buildWorkshopDreamTitle(charName)
        val ref = resolveOrCreateThread(assistant, forceNew = false)
        lazyChatService.value.ensureWorkshopDreamConversation(
            conversationId = ref.conversationId,
            workspaceId = ref.workspaceId,
            assistantId = assistant.id,
            initialTitle = dreamTitle,
        )
        onThreadReady(ref.conversationId, ref.workspaceId)
        onProgress("正在检查待整理对话…")

        val candidateIds = if (pendingConversationIds.isNotEmpty()) {
            pendingConversationIds
        } else if (manual) {
            consolidationWorker?.findPending(memoryId)?.map { it.conversationId }?.toSet().orEmpty()
        } else {
            emptySet()
        }
        val cutoffByConvId = snapshotCutoffs(candidateIds)
        if (!manual && cutoffByConvId.isEmpty()) {
            return WorkshopDreamRunResult(
                conversationId = ref.conversationId,
                workspaceId = ref.workspaceId,
                summaryPreview = "当前没有新的已完成对话需要整理",
            )
        }

        val targetIds = if (cutoffByConvId.isNotEmpty()) cutoffByConvId.keys else candidateIds
        val beforeCutoffs = targetIds.associateWith { id ->
            runCatching { consolidationDAO.getConsolidatedAt(id.toString()) ?: 0L }.getOrDefault(0L)
        }
        // 做梦改前自动落盘轻量快照，失败绝不阻断真实 Agent 对话主流程
        val rollbackSnapshotId = runCatching {
            rpSnapshotManager?.createSnapshot(
                assistantId = assistant.id,
                reason = if (manual) "manual_dream" else "auto_dream",
            )?.id
        }.getOrNull()

        val prompt = buildWorkshopDreamPrompt(
            assistantName = charName,
            assistantId = assistant.id,
            pendingTurns = pendingTurns,
            pendingChars = pendingChars,
            pendingConversationIds = targetIds,
            automatic = !manual,
        )
        onProgress("正在工坊对话框中实时执行…")

        // 真正走 Kairos Agent 自然对话链路：实时思考、调用原生 rp_* 工具、可随时停止/插话/返工
        // 同步登记冻结水位线，防止 Agent 结束调用 mark_dream_done 时误吞做梦期间新聊的轮次
        val frozenSnapshot = cutoffByConvId.toMap()
        DreamCutoffRegistry.register(memoryId, frozenSnapshot)
        val rawReplyText = try {
            lazyChatService.value.runWorkshopDreamTurn(
                conversationId = ref.conversationId,
                workspaceId = ref.workspaceId,
                assistantId = assistant.id,
                initialTitle = dreamTitle,
                prompt = prompt,
            )
        } finally {
            DreamCutoffRegistry.clear(memoryId, frozenSnapshot)
        }
        val replyText = rawReplyText ?: return WorkshopDreamRunResult(
            conversationId = ref.conversationId,
            workspaceId = ref.workspaceId,
            summaryPreview = "当前工坊对话正等待工具审批或已暂停队列，请先处理后再试",
            rollbackSnapshotId = rollbackSnapshotId,
        )

        val advancedConversations = targetIds.filterTo(LinkedHashSet()) { id ->
            val after = runCatching { consolidationDAO.getConsolidatedAt(id.toString()) ?: 0L }.getOrDefault(0L)
            after > (beforeCutoffs[id] ?: 0L)
        }
        val preview = replyText.lineSequence()
            .firstOrNull { it.isNotBlank() }
            ?.trim()
            ?.take(160)

        return WorkshopDreamRunResult(
            conversationId = ref.conversationId,
            workspaceId = ref.workspaceId,
            advancedConversations = advancedConversations,
            summaryPreview = preview,
            fullReview = manual,
            assistantReport = replyText.takeIf { it.isNotBlank() },
            rollbackSnapshotId = rollbackSnapshotId,
        )
    }

    private suspend fun snapshotCutoffs(conversationIds: Set<Uuid>): Map<Uuid, Long> {
        val cutoffByConvId = mutableMapOf<Uuid, Long>()
        for (convId in conversationIds) {
            val conv = lazyChatService.value.getConversation(convId)
                ?: conversationRepository.getConversationById(convId)
                ?: continue
            if (conv.isWorkspaceChat) continue
            val existingAt = consolidationDAO.getConsolidatedAt(convId.toString()) ?: 0L
            val computed = pendingMemoryTurns(
                messages = conv.dialogueMessages(),
                updatedAt = conv.updateAt.toEpochMilli(),
                consolidatedAt = existingAt,
                maxTurns = Int.MAX_VALUE,
            ).consolidatedThrough ?: continue
            if (computed > existingAt) {
                cutoffByConvId[convId] = computed
            }
        }
        return cutoffByConvId
    }
}
