package me.rerere.rikkahub.data.ai

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import me.rerere.ai.ui.UIMessagePart
import me.rerere.rikkahub.data.ai.tools.dialogueMessages
import me.rerere.rikkahub.data.datastore.SettingsStore
import me.rerere.rikkahub.data.db.dao.MemoryConsolidationDAO
import me.rerere.rikkahub.data.db.entity.MemoryConsolidationEntity
import me.rerere.rikkahub.data.model.Assistant
import me.rerere.rikkahub.data.repository.ConversationRepository
import me.rerere.rikkahub.data.repository.WorkspaceRepository
import me.rerere.rikkahub.data.repository.memoryId
import me.rerere.rikkahub.service.ChatService
import kotlin.uuid.Uuid

private const val DREAM_THREAD_PREFS = "kairos_dream_threads"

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
    appendLine("2. 对照现有记忆与时序关系图谱，通过 `rp_memory_*` 与 `rp_graph_*` 安全更新；")
    appendLine("3. 整理完毕后调用 `rp_mark_dream_done` 推进整理游标；")
    appendLine("4. 最后给我一份完整清晰的变更汇报（说明检视了哪些剧情、新增/修改/删除了哪些记忆与图谱关系及原因），方便我核对，若我需要调整、撤回或补充会直接在这条对话里回复你。")
}.trim()

internal fun buildWorkshopDreamTitle(assistantName: String): String {
    val label = assistantName.ifBlank { "角色" }
    return "做梦整理 · $label"
}

/**
 * Kairos Agent 白盒做梦协调器：
 * - 统一管理每个角色的专属工坊做梦对话框（默认复用同一对话，保留上下文与用户约定；仅当旧对话被删除或用户主动选「新开对话」时新建）；
 * - 承担 [WorkshopDreamRunner]，将后台自动做梦直接落入真实的 Kairos Agent 工坊对话线程执行，彻底消除黑盒。
 */
class WorkshopDreamCoordinator(
    private val settingsStore: SettingsStore,
    private val workspaceRepository: WorkspaceRepository,
    private val conversationRepository: ConversationRepository,
    private val consolidationDAO: MemoryConsolidationDAO,
    private val threadStore: WorkshopDreamThreadStore,
    private val lazyChatService: Lazy<ChatService>,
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
     * 手动发起白盒工坊做梦：
     * 直接通过 [ChatService] 在目标工坊对话中初始化并发送整理指令（不依赖导航参数 autoSend，
     * 彻底杜绝进程被杀重建后重复发送做梦指令），返回对话坐标供界面干净跳转。
     */
    suspend fun startManualDreamInWorkshop(
        assistant: Assistant,
        pendingTurns: Int = 0,
        pendingChars: Int = 0,
        forceNew: Boolean = false,
    ): DreamThreadRef {
        val ref = prepareManualDreamThread(assistant, forceNew = forceNew)
        val prompt = buildWorkshopDreamPrompt(
            assistantName = assistant.name,
            assistantId = assistant.id,
            pendingTurns = pendingTurns,
            pendingChars = pendingChars,
            automatic = false,
        )
        lazyChatService.value.sendMessage(
            conversationId = ref.conversationId,
            content = listOf(UIMessagePart.Text(prompt)),
            answer = true,
        )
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

        val ref = resolveOrCreateThread(assistant, forceNew = false)
        onThreadReady(ref.conversationId, ref.workspaceId)
        onProgress("正在 Kairos 工坊对话中整理记忆与图谱…")

        // 开始执行前先快照每条待整理对话当时的截止水位线，确保做梦期间用户新聊的消息绝不被后续游标误吞
        val cutoffByConvId = mutableMapOf<Uuid, Long>()
        for (convId in pendingConversationIds) {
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

        val prompt = buildWorkshopDreamPrompt(
            assistantName = assistant.name.ifBlank { displayName },
            assistantId = assistant.id,
            pendingTurns = pendingTurns,
            pendingChars = pendingChars,
            pendingConversationIds = pendingConversationIds,
            automatic = !manual,
        )

        val reply = lazyChatService.value.runWorkshopDreamTurn(
            conversationId = ref.conversationId,
            workspaceId = ref.workspaceId,
            assistantId = assistant.id,
            initialTitle = buildWorkshopDreamTitle(assistant.name.ifBlank { displayName }),
            prompt = prompt,
        )

        // 若 Agent 本轮正常完成但漏调 rp_mark_dream_done，按启动前快照水位线补推游标（外键容错，绝不误吞期间新消息）
        // 若 reply 为空或空白，仅确认已由工具推进过的游标，绝不盲推
        val advanced = mutableSetOf<Uuid>()
        val shouldBackfill = !reply.isNullOrBlank()
        for ((convId, cutoff) in cutoffByConvId) {
            val latest = runCatching { consolidationDAO.getConsolidatedAt(convId.toString()) }.getOrNull() ?: 0L
            if (latest >= cutoff) {
                advanced += convId
            } else if (shouldBackfill) {
                val ok = runCatching {
                    consolidationDAO.upsert(MemoryConsolidationEntity(convId.toString(), cutoff))
                }.isSuccess
                if (ok) advanced += convId
            }
        }

        return WorkshopDreamRunResult(
            conversationId = ref.conversationId,
            workspaceId = ref.workspaceId,
            advancedConversations = advanced,
            summaryPreview = reply?.trim()?.take(160),
        )
    }
}
