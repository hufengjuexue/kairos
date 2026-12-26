package me.rerere.rikkahub.data.ai

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.filterIsInstance
import kotlinx.coroutines.flow.single
import kotlinx.coroutines.withContext
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toInstant
import me.rerere.ai.agent.AgentEvent
import me.rerere.ai.agent.AgentFinishReason
import me.rerere.ai.agent.AgentHooks
import me.rerere.ai.agent.AgentRequest
import me.rerere.ai.agent.StepRequest
import me.rerere.ai.agent.runAgent
import me.rerere.ai.core.MessageRole
import me.rerere.ai.core.ReasoningLevel
import me.rerere.ai.core.Tool
import me.rerere.ai.provider.Model
import me.rerere.ai.provider.ModelAbility
import me.rerere.ai.provider.ProviderManager
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import me.rerere.ai.ui.UIMessage
import me.rerere.ai.ui.UIMessagePart
import me.rerere.common.android.Logging
import me.rerere.rikkahub.data.ai.prompts.MemoryConsolidationConversation
import me.rerere.rikkahub.data.ai.prompts.buildGraphOnlySyncInput
import me.rerere.rikkahub.data.ai.prompts.buildGraphOnlySyncPrompt
import me.rerere.rikkahub.data.ai.prompts.buildMemoryConsolidationInput
import me.rerere.rikkahub.data.ai.prompts.buildMemoryConsolidationPrompt
import me.rerere.rikkahub.data.ai.tools.MemoryGraphToolNames
import me.rerere.rikkahub.data.ai.tools.MemoryToolNames
import me.rerere.rikkahub.data.ai.tools.buildMemoryGraphTools
import me.rerere.rikkahub.data.ai.tools.buildMemoryTools
import me.rerere.rikkahub.data.ai.tools.createMemoryConversationTools
import me.rerere.rikkahub.data.ai.tools.dialogueMessages
import me.rerere.rikkahub.data.ai.tools.memoryWritePath
import me.rerere.rikkahub.data.datastore.Settings
import me.rerere.rikkahub.data.datastore.SettingsStore
import me.rerere.rikkahub.data.datastore.findModelById
import me.rerere.rikkahub.data.datastore.findProvider
import me.rerere.rikkahub.data.datastore.getAssistantById
import me.rerere.rikkahub.data.db.dao.MemoryConsolidationDAO
import me.rerere.rikkahub.data.db.entity.MemoryConsolidationEntity
import me.rerere.rikkahub.data.model.Assistant
import me.rerere.rikkahub.data.model.Conversation
import me.rerere.rikkahub.data.model.MemoryFile
import me.rerere.rikkahub.data.model.MemoryGraphSnapshot
import me.rerere.rikkahub.data.model.getChatModelOf
import me.rerere.rikkahub.data.repository.ConversationRepository
import me.rerere.rikkahub.data.repository.MemoryGraphRepository
import me.rerere.rikkahub.data.repository.MemoryRepository
import me.rerere.rikkahub.data.repository.memoryId
import kotlin.uuid.Uuid

private const val TAG = "MemoryConsolidator"

private const val MAX_STEPS = 32
private const val MAX_CONVERSATIONS_PER_RUN = 8

// 找待整理的对话时最多读这么多个候选：每个都要把消息读出来，刚开启记忆时候选可能有几百个
private const val MAX_SCANNED_CONVERSATIONS = 50
private const val MAX_TURNS_PER_CONVERSATION = 12
private const val MAX_GRAPH_SYNC_TURNS_PER_CONVERSATION = 20
private const val MAX_TRANSCRIPT_LENGTH = 120_000
private const val RECENT_CONTEXT_MESSAGES = 6
private const val RECENT_CONTEXT_MESSAGE_LENGTH = 1500
private const val USER_MESSAGE_LENGTH = 8000
private const val ASSISTANT_MESSAGE_LENGTH = 8000

// 更早的对话不再补整理：刚开启记忆或导入了一批旧对话时，不该把整段历史都交给模型
private const val PENDING_WINDOW_MS = 7L * 24 * 60 * 60 * 1000

/**
 * 后台记忆整理：把各个对话里上次整理之后新增的轮次交给一个只带记忆工具和对话查询工具的 agent，
 * 由它决定哪些事实值得长期保存。
 *
 * 主对话默认不写记忆，只在用户明确要求时才写；日常的积累都靠这里。
 * 什么时候整理由 [MemoryConsolidationScheduler] 决定。
 */
class MemoryConsolidator(
    private val providerManager: ProviderManager,
    private val usageRecorder: UsageRecorder,
    private val memoryRepository: MemoryRepository,
    private val memoryGraphRepository: MemoryGraphRepository,
    private val conversationRepo: ConversationRepository,
    private val consolidationDao: MemoryConsolidationDAO,
    private val settingsStore: SettingsStore,
    private val memorySkillProvider: () -> String? = { null },
) : MemoryConsolidationWorker {

    override suspend fun pendingOf(conversation: Conversation): PendingMemoryConversation? =
        withContext(Dispatchers.IO) {
            if (conversation.isWorkspaceChat) return@withContext null
            val assistant = settingsStore.awaitLoaded().getAssistantById(conversation.assistantId)
                ?.takeIf { it.enableMemory } ?: return@withContext null
            val pending = loadPendingTurns(conversation)
            if (pending.turns.isEmpty()) {
                null
            } else {
                PendingMemoryConversation(
                    conversationId = conversation.id,
                    memoryId = assistant.memoryId,
                    turns = pending.totalTurns,
                    automatic = assistant.autoConsolidateMemory,
                    minTurnsToAutoDream = assistant.autoConsolidateTurnThreshold.coerceAtLeast(0),
                    chars = pending.totalChars,
                    minCharsToAutoDream = assistant.autoConsolidateCharThreshold.coerceAtLeast(0),
                    displayName = assistant.name,
                )
            }
        }

    override suspend fun memoryIdsWithUpdates(): List<String> = withContext(Dispatchers.IO) {
        val assistants = settingsStore.awaitLoaded().assistants.filter { it.enableMemory }
        if (assistants.isEmpty()) return@withContext emptyList()
        val updated = consolidationDao.getAssistantIdsWithUpdatedConversations(
            assistantIds = assistants.map { it.id.toString() },
            since = System.currentTimeMillis() - PENDING_WINDOW_MS,
        ).toSet()
        assistants.filter { it.id.toString() in updated }.map { it.memoryId }.distinct()
    }

    override suspend fun findPending(memoryId: String): List<PendingMemoryConversation> =
        withContext(Dispatchers.IO) {
            val assistants = settingsStore.awaitLoaded().assistants
                .filter { it.enableMemory && it.memoryId == memoryId }
            // 开着和关了自动整理的助手分开找：混在一起截断的话，关了的助手的对话一直不整理、一直排在前面，
            // 会把要自动整理的对话挤掉
            assistants.partition { it.autoConsolidateMemory }.toList()
                .filter { it.isNotEmpty() }
                .flatMap { group -> findPendingOf(group.map { it.id.toString() }) }
        }

    private suspend fun findPendingOf(assistantIds: List<String>): List<PendingMemoryConversation> {
        val candidates = consolidationDao.getUpdatedConversationIds(
            assistantIds = assistantIds,
            since = System.currentTimeMillis() - PENDING_WINDOW_MS,
            limit = MAX_SCANNED_CONVERSATIONS,
        )
        return collectPending(candidates, limit = MAX_CONVERSATIONS_PER_RUN) { id ->
            conversationRepo.getConversationById(Uuid.parse(id))?.let { pendingOf(it) }
        }
    }

    override suspend fun markConsolidated(conversation: Conversation) {
        withContext(Dispatchers.IO) {
            advance(conversation.id, maxOf(System.currentTimeMillis(), conversation.updateAt.toEpochMilli()))
        }
    }

    override suspend fun resetPendingTurns(
        memoryId: String,
        targetTurns: Int,
        knownConversationIds: Set<Uuid>,
    ): PendingResetResult? = withContext(Dispatchers.IO) {
        val settings = settingsStore.awaitLoaded()
        val assistants = settings.assistants.filter { it.enableMemory && it.memoryId == memoryId }
        if (assistants.isEmpty()) return@withContext null
        val assistantIds = assistants.map { it.id }.toSet()
        val recentIds = consolidationDao.getRecentConversationIds(
            assistantIds = assistantIds.map { it.toString() },
            limit = MAX_SCANNED_CONVERSATIONS,
        ).mapNotNull { runCatching { Uuid.parse(it) }.getOrNull() }
        val allCandidateIds = (recentIds + knownConversationIds).distinct()
        val conversations = allCandidateIds
            .mapNotNull { conversationRepo.getConversationById(it) }
            .filter { it.assistantId in assistantIds && !it.isWorkspaceChat }
            .sortedByDescending { it.updateAt }

        suspend fun markConversationDone(conv: Conversation) {
            val existingAt = consolidationDao.getConsolidatedAt(conv.id.toString()) ?: 0L
            val pending = pendingMemoryTurns(
                messages = conv.dialogueMessages(),
                updatedAt = conv.updateAt.toEpochMilli(),
                consolidatedAt = 0L,
                maxTurns = Int.MAX_VALUE,
            )
            val targetCutoff = pending.consolidatedThrough ?: return
            if (targetCutoff > existingAt) {
                advance(conv.id, targetCutoff)
            }
        }

        val normalizedTarget = targetTurns.coerceAtLeast(0)
        if (normalizedTarget <= 0) {
            conversations.forEach { markConversationDone(it) }
            return@withContext PendingResetResult(targetTurns = 0, actualPendingTurns = 0)
        }

        // 只回拨 7 天活跃窗口内最新一段含有已完成有文字轮次的对话（与 findPending 同口径，避免 Toast 与界面计数不一致）；
        // 其余候选对话推进至最新已完成位置，确保总计数准确
        val windowStart = System.currentTimeMillis() - PENDING_WINDOW_MS
        var targetConv: Conversation? = null
        var targetCursor: Long? = null
        for (conv in conversations) {
            if (conv.updateAt.toEpochMilli() < windowStart) continue
            val cursor = cursorForLastPendingTurns(conv.dialogueMessages(), normalizedTarget)
            if (cursor != null) {
                targetConv = conv
                targetCursor = cursor
                break
            }
        }
        if (targetConv == null || targetCursor == null) {
            conversations.forEach { markConversationDone(it) }
            return@withContext PendingResetResult(targetTurns = 0, actualPendingTurns = 0)
        }
        conversations.forEach { conv ->
            if (conv.id != targetConv.id) {
                markConversationDone(conv)
            }
        }
        advance(targetConv.id, targetCursor)
        val actualPending = pendingMemoryTurns(
            messages = targetConv.dialogueMessages(),
            updatedAt = targetConv.updateAt.toEpochMilli(),
            consolidatedAt = targetCursor,
            maxTurns = Int.MAX_VALUE,
        ).totalTurns
        val cleanTitle = targetConv.title.replace(Regex("[\\r\\n]+"), " ").trim().ifEmpty { "未命名对话" }
        PendingResetResult(
            targetTurns = normalizedTarget,
            targetConversationTitle = cleanTitle,
            actualPendingTurns = actualPending,
        )
    }

    override suspend fun consolidate(
        memoryId: String,
        conversationIds: Set<Uuid>,
        fullReview: Boolean,
    ): MemoryConsolidationRun? = consolidate(memoryId, conversationIds, fullReview) {}

    override suspend fun consolidate(
        memoryId: String,
        conversationIds: Set<Uuid>,
        fullReview: Boolean,
        onProgress: (String) -> Unit,
    ): MemoryConsolidationRun? = consolidate(memoryId, conversationIds, fullReview, emptyMap(), onProgress)

    override suspend fun consolidate(
        memoryId: String,
        conversationIds: Set<Uuid>,
        fullReview: Boolean,
        cutoffByConvId: Map<Uuid, Long>,
        onProgress: (String) -> Unit,
    ): MemoryConsolidationRun? = withContext(Dispatchers.IO) {
        try {
            consolidateStore(memoryId, conversationIds, fullReview, cutoffByConvId, onProgress)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Logging.log(TAG, "consolidate $memoryId: $e")
            throw e
        }
    }

    override suspend fun syncGraph(memoryId: String): GraphSyncRun = withContext(Dispatchers.IO) {
        try {
            syncGraphOnly(memoryId)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Logging.log(TAG, "syncGraph $memoryId: $e")
            throw e
        }
    }

    override suspend fun restoreGraphSnapshot(
        memoryId: String,
        snapshot: MemoryGraphSnapshot,
    ) = withContext(Dispatchers.IO) {
        memoryGraphRepository.restoreSnapshot(memoryId, snapshot)
    }

    /**
     * 独立关系图谱同步：只读当前记忆库与近期对话，只挂载图谱读写与只读查询工具，
     * 物理隔离绝不修改任何 Markdown 记忆文件，也不推进记忆整理游标。
     */
    private suspend fun syncGraphOnly(memoryId: String): GraphSyncRun {
        val settings = settingsStore.awaitLoaded()
        val assistants = settings.assistants.filter { it.enableMemory && it.memoryId == memoryId }
        if (assistants.isEmpty()) {
            return GraphSyncRun(memoryId = memoryId, finishedAt = System.currentTimeMillis())
        }
        val assistantIds = assistants.map { it.id }.toSet()
        val files = memoryRepository.getFiles(memoryId)
        val beforeSnapshot = memoryGraphRepository.getSnapshot(memoryId)

        val recentIds = consolidationDao.getRecentConversationIds(
            assistantIds = assistantIds.map { it.toString() },
            limit = MAX_CONVERSATIONS_PER_RUN,
        )
        val loadedConversations = recentIds
            .mapNotNull { id -> runCatching { Uuid.parse(id) }.getOrNull()?.let { conversationRepo.getConversationById(it) } }
            .filter { it.assistantId in assistantIds }
            .sortedByDescending { it.updateAt }
        val recentConversations = loadedConversations
            .mapNotNull { conversation -> buildRecentConversationSnapshot(conversation) }
            .withinGraphTranscriptBudget()

        if (files.isEmpty() && recentConversations.isEmpty() && beforeSnapshot.nodes.isEmpty()) {
            return GraphSyncRun(memoryId = memoryId, finishedAt = System.currentTimeMillis())
        }

        val (model, reasoningLevel) = settings.consolidationModel(loadedConversations.firstOrNull(), assistants.first())
            ?: error("No model available")
        val providerSetting = model.findProvider(settings.providers) ?: error("Provider not found")

        val tools = buildGraphOnlySyncTools(
            memoryRepository = memoryRepository,
            memoryGraphRepository = memoryGraphRepository,
            conversationRepo = conversationRepo,
            memoryId = memoryId,
            assistantIds = assistantIds,
            sourceConversationId = recentConversations.singleOrNull()?.id,
        )
        val systemPrompt = buildGraphOnlySyncPrompt()
        val params = backgroundTextGenerationParams(model, Uuid.random(), reasoningLevel)
        val hooks = object : AgentHooks {
            override suspend fun prepareStep(messages: List<UIMessage>): StepRequest {
                val system = (listOf(systemPrompt) + tools.map { it.systemPrompt(model, messages) })
                    .filter { it.isNotBlank() }
                    .joinToString("\n")
                return StepRequest(messages = listOf(UIMessage.system(system)) + messages, params = params)
            }
        }

        val finished = runAgent(
            request = AgentRequest(
                provider = usageRecorder.wrap(
                    providerManager.getProviderByType(providerSetting),
                    UsageTag(UsageSource.MEMORY),
                ),
                providerSetting = providerSetting,
                messages = listOf(
                    UIMessage.user(
                        buildGraphOnlySyncInput(
                            files = files,
                            snapshot = beforeSnapshot,
                            conversations = recentConversations,
                            assistantName = assistants.first().name,
                            userNickname = settings.displaySetting.userNickname,
                        )
                    )
                ),
                tools = tools,
                stream = true,
                maxSteps = MAX_STEPS,
                retry = settings.retryPolicy(),
            ),
            hooks = hooks,
        ).filterIsInstance<AgentEvent.Finished>().single()
        if (finished.reason == AgentFinishReason.StepLimitReached) {
            Logging.log(TAG, "syncGraph $memoryId: stopped after $MAX_STEPS steps")
        }

        val afterSnapshot = memoryGraphRepository.getSnapshot(memoryId)
        val beforeNodeIds = beforeSnapshot.nodes.map { it.id }.toSet()
        val beforeEdgeMap = beforeSnapshot.edges.associateBy { it.id }
        val addedNodes = afterSnapshot.nodes.count { it.id !in beforeNodeIds }
        val addedEdges = afterSnapshot.edges.count { it.id !in beforeEdgeMap }
        val supersededEdges = afterSnapshot.edges.count { edge ->
            val old = beforeEdgeMap[edge.id]
            old != null && old.isCurrent && !edge.isCurrent
        }

        val hasChanges = addedNodes > 0 || addedEdges > 0 || supersededEdges > 0
        return GraphSyncRun(
            memoryId = memoryId,
            finishedAt = System.currentTimeMillis(),
            addedNodes = addedNodes,
            addedEdges = addedEdges,
            supersededEdges = supersededEdges,
            rollbackSnapshot = beforeSnapshot.takeIf { hasChanges },
        )
    }

    private fun buildRecentConversationSnapshot(conversation: Conversation): MemoryConsolidationConversation? {
        val dialogue = conversation.dialogueMessages()
        val turns = memoryTurnsOf(dialogue)
            .filter { it.hasUserText && it.isFinished }
            .takeLast(MAX_GRAPH_SYNC_TURNS_PER_CONVERSATION)
        if (turns.isEmpty()) return null
        val transcript = turns
            .flatMap { it.messages }
            .toMemoryTranscript(USER_MESSAGE_LENGTH, ASSISTANT_MESSAGE_LENGTH)
        if (transcript.isBlank()) return null
        return MemoryConsolidationConversation(
            id = conversation.id.toString(),
            title = conversation.title,
            recentContext = "",
            newTurns = transcript,
        )
    }

    /**
     * 压缩检查点前打捞记忆与时序关系图谱：仅提取即将被折叠进摘要的对话轮次，
     * 让事实条目和关系演变边先落库再丢弃原文上下文。
     */
    suspend fun extractBeforeCompression(
        conversation: Conversation,
        messagesToCompress: List<UIMessage>,
    ): MemoryConsolidationRun? = withContext(Dispatchers.IO) {
        val settings = settingsStore.awaitLoaded()
        val assistant = settings.getAssistantById(conversation.assistantId)
            ?.takeIf { it.enableMemory } ?: return@withContext null

        val dialogue = messagesToCompress.filter {
            it.role == MessageRole.USER || it.role == MessageRole.ASSISTANT
        }
        if (dialogue.isEmpty()) return@withContext null

        val consolidatedAt = consolidationDao.getConsolidatedAt(conversation.id.toString())
            ?: initialMemoryProgress(dialogue).also { advance(conversation.id, it) }
        val pending = pendingMemoryTurns(
            messages = dialogue,
            updatedAt = conversation.updateAt.toEpochMilli(),
            consolidatedAt = consolidatedAt,
            maxTurns = Int.MAX_VALUE,
        )
        if (pending.turns.isEmpty()) {
            pending.consolidatedThrough?.let { advance(conversation.id, it) }
            return@withContext null
        }

        val batch = Batch(
            conversation = conversation,
            dialogue = dialogue,
            pending = pending,
            previousConsolidatedAt = consolidatedAt,
            cutoffAt = null,
        )
        runConsolidationAgent(
            settings = settings,
            memoryId = assistant.memoryId,
            assistants = listOf(assistant),
            batches = listOf(batch),
            fullReview = false,
            sourceConversationId = conversation.id.toString(),
        )
    }

    private suspend fun consolidateStore(
        memoryId: String,
        conversationIds: Set<Uuid>,
        fullReview: Boolean,
        cutoffByConvId: Map<Uuid, Long> = emptyMap(),
        onProgress: (String) -> Unit = {},
    ): MemoryConsolidationRun? {
        val settings = settingsStore.awaitLoaded()
        val assistants = settings.assistants.filter { it.enableMemory && it.memoryId == memoryId }
        if (assistants.isEmpty()) return null
        val assistantIds = assistants.map { it.id }.toSet()

        val assistantById = assistants.associateBy { it.id }
        val batches = conversationIds
            .mapNotNull { conversationRepo.getConversationById(it) }
            .filter { it.assistantId in assistantIds && !it.isWorkspaceChat }
            .sortedByDescending { it.updateAt }
            .mapNotNull { conversation ->
                val cutoffAt = cutoffByConvId[conversation.id]
                val threshold = assistantById[conversation.assistantId]?.autoConsolidateTurnThreshold ?: MAX_TURNS_PER_CONVERSATION
                val maxTurns = if (threshold > 0) maxOf(MAX_TURNS_PER_CONVERSATION, threshold) else 100
                val loaded = loadPendingTurnsWithMeta(conversation, maxTurns = maxTurns, cutoffAt = cutoffAt)
                if (loaded.pending.turns.isEmpty()) null else Batch(
                    conversation = conversation,
                    dialogue = loaded.sourceDialogue,
                    pending = loaded.pending,
                    previousConsolidatedAt = loaded.previousConsolidatedAt,
                    cutoffAt = cutoffAt,
                )
            }
            .withinTranscriptBudget()

        return runConsolidationAgent(
            settings = settings,
            memoryId = memoryId,
            assistants = assistants,
            batches = batches,
            fullReview = fullReview,
            sourceConversationId = batches.singleOrNull()?.conversation?.id?.toString(),
            onProgress = onProgress,
        )
    }

    private suspend fun runConsolidationAgent(
        settings: Settings,
        memoryId: String,
        assistants: List<Assistant>,
        batches: List<Batch>,
        fullReview: Boolean,
        sourceConversationId: String? = null,
        onProgress: (String) -> Unit = {},
    ): MemoryConsolidationRun? {
        val assistantIds = assistants.map { it.id }.toSet()
        val files = memoryRepository.getFiles(memoryId)
        val graphSnapshot = memoryGraphRepository.getSnapshot(memoryId)
        val hasGraphData = graphSnapshot.nodes.isNotEmpty()
        // 没有新的轮次时，只有手动清理且记忆库或关系图谱里有东西才值得调用模型
        if (batches.isEmpty() && (!fullReview || (files.isEmpty() && !hasGraphData))) return null

        val (model, reasoningLevel) = settings.consolidationModel(
            batches.firstOrNull()?.conversation,
            assistants.first()
        )
            ?: error("No model available")
        val providerSetting = model.findProvider(settings.providers) ?: error("Provider not found")
        val modelLabel = model.displayName.ifBlank { model.modelId }
        onProgress("[$modelLabel] 准备记忆与对话…")

        // 自动整理只增改；删文件只在用户手动要求清理整个记忆库时才允许
        val tools = buildMemoryTools(memoryRepository, memoryId)
            .filter { fullReview || it.name != MemoryToolNames.DELETE } +
            buildMemoryGraphTools(
                repository = memoryGraphRepository,
                assistantId = memoryId,
                sourceConversationId = sourceConversationId,
            ) +
            createMemoryConversationTools(conversationRepo, assistantIds)
        val systemPrompt = buildMemoryConsolidationPrompt(
            fullReview = fullReview,
            skillPlaybook = runCatching { memorySkillProvider() }.getOrNull(),
        )
        // 整次整理的每一步用同一个会话 ID，服务端才能命中前面几步的缓存
        val params = backgroundTextGenerationParams(model, Uuid.random(), reasoningLevel)
        var stepIndex = 0
        val hooks = object : AgentHooks {
            override suspend fun prepareStep(messages: List<UIMessage>): StepRequest {
                stepIndex++
                onProgress("[$modelLabel] 第 $stepIndex 步 · 等待响应…")
                val system = (listOf(systemPrompt) + tools.map { it.systemPrompt(model, messages) })
                    .filter { it.isNotBlank() }
                    .joinToString("\n")
                return StepRequest(messages = listOf(UIMessage.system(system)) + messages, params = params)
            }
        }

        val finished = try {
            var finalEvent: AgentEvent.Finished? = null
            runAgent(
                request = AgentRequest(
                    provider = usageRecorder.wrap(
                        providerManager.getProviderByType(providerSetting),
                        UsageTag(UsageSource.MEMORY),
                    ),
                    providerSetting = providerSetting,
                    messages = listOf(
                        UIMessage.user(
                            buildMemoryConsolidationInput(
                                files = files,
                                conversations = batches.map { it.input },
                                graphSnapshot = graphSnapshot,
                                assistantName = assistants.first().name,
                                userNickname = settings.displaySetting.userNickname,
                            )
                        )
                    ),
                    tools = tools,
                    // 走流式通道：兼容抗截断 SSE 中转站，并激活 Google 首包秒切与流中防卡死看门狗
                    stream = true,
                    maxSteps = MAX_STEPS,
                    retry = settings.retryPolicy(),
                ),
                hooks = hooks,
            ).collect { event ->
                when (event) {
                    is AgentEvent.Retrying -> onProgress("[$modelLabel] 网络重试中 (${event.attempt})…")
                    is AgentEvent.MessageUpdated -> {
                        val lastTool = event.message.getTools().lastOrNull()
                        val stage = when {
                            lastTool != null && !lastTool.isExecuted -> "调用 ${lastTool.toolName}…"
                            lastTool != null && lastTool.isExecuted -> "已执行 ${lastTool.toolName}…"
                            else -> "分析与整理中…"
                        }
                        onProgress("[$modelLabel] 第 ${stepIndex.coerceAtLeast(1)} 步 · $stage")
                    }
                    is AgentEvent.Finished -> finalEvent = event
                    else -> Unit
                }
            }
            finalEvent ?: error("Consolidation finished without final event")
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            val msg = e.message?.takeIf { it.isNotBlank() } ?: e.toString()
            if (msg.startsWith("[$modelLabel]")) throw e
            throw IllegalStateException("[$modelLabel] $msg", e)
        }
        if (finished.reason == AgentFinishReason.StepLimitReached) {
            Logging.log(TAG, "consolidate $memoryId: stopped after $MAX_STEPS steps")
        }

        // 生成中途失败会抛出，走不到这里：进度不推进，下次连同新的轮次一起重试；
        // 若传入了触发快照 cutoffAt，双重钳位绝不超过 cutoffAt，确保做梦期间新聊的轮次绝不被误吞
        val advanced = batches.filter { batch ->
            val rawThrough = batch.pending.consolidatedThrough ?: return@filter false
            val targetThrough = batch.cutoffAt?.let { minOf(rawThrough, it) } ?: rawThrough
            if (targetThrough <= batch.previousConsolidatedAt) return@filter false
            advance(batch.conversation.id, targetThrough)
        }

        val afterSnapshot = memoryGraphRepository.getSnapshot(memoryId)
        val beforeNodeIds = graphSnapshot.nodes.map { it.id }.toSet()
        val beforeEdgeMap = graphSnapshot.edges.associateBy { it.id }
        val addedNodes = afterSnapshot.nodes.count { it.id !in beforeNodeIds }
        val addedEdges = afterSnapshot.edges.count { it.id !in beforeEdgeMap }
        val supersededEdges = afterSnapshot.edges.count { edge ->
            val old = beforeEdgeMap[edge.id]
            old != null && old.isCurrent && !edge.isCurrent
        }

        val steps = finished.message.getTools()
        val remaining = memoryRepository.getFiles(memoryId).associateBy { it.path }
        val touched = steps.mapNotNull { it.memoryWritePath() }
            .map { raw ->
                val norm = MemoryFile.normalizePath(raw) ?: raw
                if (norm in remaining) norm
                else MemoryFile.pinnedAliasOf(norm)?.takeIf { it in remaining } ?: MemoryFile.canonicalPinnedPath(norm)
            }
            .distinct()
        val changedPaths = touched.filter { it in remaining }
        val deletedPaths = touched.filterNot { it in remaining }
        val titles = touched.mapNotNull { path -> remaining[path]?.let { path to it.title } }.toMap()
        val inspectedConversations = batches.map { it.displaySummary }
        val toolTraceSummary = formatToolTraceSummary(steps)
        val rawReport = finished.message.toText().trim()
        val reasoningSummary = finished.message.parts
            .filterIsInstance<UIMessagePart.Reasoning>()
            .joinToString("\n\n") { it.reasoning.trim() }
            .trim()
        val fallbackReport = buildFallbackConsolidationReport(
            changedPaths = changedPaths,
            deletedPaths = deletedPaths,
            titles = titles,
            addedNodes = addedNodes,
            addedEdges = addedEdges,
            supersededEdges = supersededEdges,
        )
        val finalReport = buildString {
            append(rawReport.ifBlank { fallbackReport })
            if (reasoningSummary.isNotBlank()) {
                val clipped = if (reasoningSummary.length > 1500) reasoningSummary.take(1500) + "…" else reasoningSummary
                append("\n\n<details><summary>整理思考摘要</summary>\n\n")
                append(clipped)
                append("\n</details>")
            }
        }.trim().ifBlank { null }

        return MemoryConsolidationRun(
            memoryId = memoryId,
            finishedAt = System.currentTimeMillis(),
            fullReview = fullReview,
            changedPaths = changedPaths,
            deletedPaths = deletedPaths,
            titles = titles,
            addedNodes = addedNodes,
            addedEdges = addedEdges,
            supersededEdges = supersededEdges,
            advancedConversations = advanced.map { it.conversation.id }.toSet(),
            inspectedConversations = inspectedConversations,
            assistantReport = finalReport,
            toolTraceSummary = toolTraceSummary,
        )
    }

    private data class LoadedPendingTurns(
        val pending: PendingMemoryTurns,
        val previousConsolidatedAt: Long,
        val sourceDialogue: List<UIMessage>,
    )

    private suspend fun loadPendingTurns(
        conversation: Conversation,
        maxTurns: Int = MAX_TURNS_PER_CONVERSATION,
        cutoffAt: Long? = null,
    ): PendingMemoryTurns = loadPendingTurnsWithMeta(conversation, maxTurns, cutoffAt).pending

    private suspend fun loadPendingTurnsWithMeta(
        conversation: Conversation,
        maxTurns: Int = MAX_TURNS_PER_CONVERSATION,
        cutoffAt: Long? = null,
    ): LoadedPendingTurns {
        val rawMessages = conversation.dialogueMessages()
        val messages = if (cutoffAt == null) rawMessages else freezeDialogueAtCutoff(rawMessages, cutoffAt)
        val consolidatedAt = consolidationDao.getConsolidatedAt(conversation.id.toString())
            // 第一次见到这个对话：定下从哪里开始整理并记下来，这之后的轮次一轮都不会被跳过
            ?: initialMemoryProgress(rawMessages).also { advance(conversation.id, it) }
        val pending = pendingMemoryTurnsWithCutoff(
            messages = messages,
            updatedAt = conversation.updateAt.toEpochMilli(),
            consolidatedAt = consolidatedAt,
            cutoffAt = cutoffAt,
            maxTurns = maxTurns,
        )
        // 没有新的轮次（比如只是重新生成了回复）也推进进度（且绝不超过 cutoffAt），免得每次扫描都把它读出来
        if (pending.turns.isEmpty() && cutoffAt == null) {
            pending.consolidatedThrough?.let { advance(conversation.id, it) }
        }
        return LoadedPendingTurns(
            pending = pending,
            previousConsolidatedAt = consolidatedAt,
            sourceDialogue = messages,
        )
    }

    // 返回进度是否写进去了
    private suspend fun advance(conversationId: Uuid, consolidatedAt: Long): Boolean = runCatching {
        consolidationDao.upsert(MemoryConsolidationEntity(conversationId.toString(), consolidatedAt))
    }.onFailure {
        // 对话在整理期间被删掉时外键约束会拒绝写入
        Logging.log(TAG, "advance $conversationId: $it")
    }.isSuccess
}

private class Batch(
    val conversation: Conversation,
    private val dialogue: List<UIMessage>,
    val pending: PendingMemoryTurns,
    val previousConsolidatedAt: Long,
    val cutoffAt: Long?,
) {
    val displaySummary: String by lazy {
        val cleanTitle = conversation.title.replace(Regex("[\\r\\n]+"), " ").trim().ifEmpty { "未命名对话" }
        val chars = pending.turns.sumOf { turn -> turn.messages.sumOf { it.value.toText().trim().length } }
        "「$cleanTitle」（新增 ${pending.turns.size} 轮 · 约 $chars 字）"
    }

    val input: MemoryConsolidationConversation by lazy {
        val messages = dialogue.withIndex().filterNot { it.value.isContextCheckpoint }
        val firstPosition = pending.turns.first().position
        MemoryConsolidationConversation(
            id = conversation.id.toString(),
            title = conversation.title,
            recentContext = messages
                .filter { it.index < firstPosition }
                .takeLast(RECENT_CONTEXT_MESSAGES)
                .toMemoryTranscript(RECENT_CONTEXT_MESSAGE_LENGTH, RECENT_CONTEXT_MESSAGE_LENGTH),
            newTurns = pending.turns
                .flatMap { it.messages }
                .toMemoryTranscript(USER_MESSAGE_LENGTH, ASSISTANT_MESSAGE_LENGTH),
        )
    }
}

// 超出的对话留在待整理里，这次整理完后会接着处理；至少带上一个，否则永远轮不到
private fun List<Batch>.withinTranscriptBudget(): List<Batch> {
    var length = 0
    return take(MAX_CONVERSATIONS_PER_RUN).filterIndexed { index, batch ->
        length += batch.input.newTurns.length
        index == 0 || length <= MAX_TRANSCRIPT_LENGTH
    }
}

private fun List<MemoryConsolidationConversation>.withinGraphTranscriptBudget(): List<MemoryConsolidationConversation> {
    var length = 0
    return take(MAX_CONVERSATIONS_PER_RUN).filterIndexed { index, conversation ->
        length += conversation.newTurns.length
        index == 0 || length <= MAX_TRANSCRIPT_LENGTH
    }
}

/**
 * 纯图谱同步专用工具集：严格只允许读取 Markdown 记忆与对话，只允许读写关系图谱，
 * 物理剔除全部 Markdown 写/改/追加/删除工具，确保绝无篡改记忆文件的可能。
 */
internal fun buildGraphOnlySyncTools(
    memoryRepository: MemoryRepository,
    memoryGraphRepository: MemoryGraphRepository,
    conversationRepo: ConversationRepository,
    memoryId: String,
    assistantIds: Set<Uuid>,
    sourceConversationId: String? = null,
): List<Tool> = buildMemoryTools(memoryRepository, memoryId)
    .filter { it.name !in MemoryToolNames.WRITES } +
    buildMemoryGraphTools(
        repository = memoryGraphRepository,
        assistantId = memoryId,
        sourceConversationId = sourceConversationId,
    ) +
    createMemoryConversationTools(conversationRepo, assistantIds)

// 依次用记忆整理模型、快速模型，推理强度跟着用上的那个；整理要调用工具，都不支持时退回对话模型
private fun Settings.consolidationModel(
    conversation: Conversation?,
    assistant: Assistant,
): Pair<Model, ReasoningLevel>? {
    fun toolModel(id: Uuid?) = id?.let { findModelById(it) }?.takeIf { ModelAbility.TOOL in it.abilities }
    val (model, reasoningLevel) = toolModel(memoryModelId)?.let { it to memoryModelReasoningLevel }
        ?: toolModel(fastModelId)?.let { it to fastModelReasoningLevel }
        ?: (conversation?.let { getChatModelOf(it) } ?: findModelById(assistant.chatModelId ?: chatModelId))
            ?.let { it to fastModelReasoningLevel }
        ?: return null
    return model.copy(tools = emptySet()) to reasoningLevel
}

/**
 * 依次检查 [candidates]，收集前 [limit] 个确实有待整理轮次的。
 *
 * 数量上限要在确认之后才算：候选是按更新时间粗筛的，重新生成过回复、最后一轮没结束的对话都在里面，
 * 先截断再确认的话，排在它们后面真正有新轮次的对话会一直轮不到。
 */
internal suspend fun <T> collectPending(
    candidates: List<T>,
    limit: Int,
    check: suspend (T) -> PendingMemoryConversation?,
): List<PendingMemoryConversation> {
    val found = mutableListOf<PendingMemoryConversation>()
    for (candidate in candidates) {
        if (found.size >= limit) break
        check(candidate)?.let(found::add)
    }
    return found
}

/**
 * 一轮对话：一条用户消息和它之后直到下一条用户消息之前的回复，消息带着在对话里的位置。
 * 空闲时的运行时通知也存成用户消息，同样单独成一轮。
 */
internal class MemoryTurn(val messages: List<IndexedValue<UIMessage>>) {
    val position: Int get() = messages.first().index
    val userMessage: UIMessage get() = messages.first().value

    // 回复还没出来，或者停在等待工具审批上
    val isFinished: Boolean
        get() = messages.last().value.let { last ->
            last.role == MessageRole.ASSISTANT && last.getTools().all { it.isExecuted }
        }
}

internal class PendingMemoryTurns(
    /** 这次要整理的轮次，积压多时只是最早的一批 */
    val turns: List<MemoryTurn>,
    /** 还没整理的总轮数，不小于 [turns] 的数量 */
    val totalTurns: Int,
    /** 还没整理的轮次累计正文总字数 */
    val totalChars: Int = 0,
    /** 整理完 [turns] 后进度应推进到的时间，没有可推进的内容时为 null */
    val consolidatedThrough: Long?,
)

// 按用户消息切成轮；压缩检查点是模型写的摘要，不是用户说的话。
// 通知单独成一轮，没有用户文字所以不会交给整理器；并进上一轮的话，没等到回复的通知会让上一轮一直算没结束
private fun memoryTurnsOf(messages: List<UIMessage>): List<MemoryTurn> {
    val indexed = messages.withIndex().filterNot { it.value.isContextCheckpoint }
    val starts = indexed.indices.filter { indexed[it].value.role == MessageRole.USER }
    return starts.mapIndexed { i, start ->
        MemoryTurn(indexed.subList(start, starts.getOrElse(i + 1) { indexed.size }))
    }
}

// 只发了图片之类没有文字的轮次没有可提取的内容
private val MemoryTurn.hasUserText: Boolean get() = userMessage.toText().isNotBlank()

/**
 * 第一次跟踪一个对话时的整理进度：只回看最近 [MAX_TURNS_PER_CONVERSATION] 轮。
 *
 * 助手后来才开启记忆，或者对话是导入的，都可能带着很长的历史，不该全部交给模型。
 * 只有这里会略过旧的轮次；进度定下来之后，它后面的内容都会被整理到。
 */
internal fun initialMemoryProgress(
    messages: List<UIMessage>,
    timeZone: TimeZone = TimeZone.currentSystemDefault(),
): Long {
    val first = memoryTurnsOf(messages).filter { it.hasUserText }.takeLast(MAX_TURNS_PER_CONVERSATION).firstOrNull()
        ?: return 0
    return first.userMessage.createdAt.toInstant(timeZone).toEpochMilliseconds() - 1
}

/**
 * 手动纠正待整理轮数时计算游标位置：回拨到倒数第 [targetTurns] 个已完成有文字轮次的 `createdAt - 1`。
 * 若没有已完成的文字轮次则返回 null。
 */
internal fun cursorForLastPendingTurns(
    messages: List<UIMessage>,
    targetTurns: Int,
    timeZone: TimeZone = TimeZone.currentSystemDefault(),
): Long? {
    val completed = memoryTurnsOf(messages).filter { it.hasUserText && it.isFinished }
    val first = completed.takeLast(targetTurns.coerceAtLeast(1)).firstOrNull() ?: return null
    return (first.userMessage.createdAt.toInstant(timeZone).toEpochMilliseconds() - 1).coerceAtLeast(0L)
}

/**
 * 从 [messages]（当前分支上用户和助手的消息）里找出 [consolidatedAt] 之后新增的轮次。
 *
 * 按用户消息的创建时间判断而不是按下标：重新生成不会改用户消息的时间，所以不会重复整理；
 * 编辑用户消息会产生一条新消息，会被当作新的一轮。
 */
internal fun pendingMemoryTurns(
    messages: List<UIMessage>,
    updatedAt: Long,
    consolidatedAt: Long,
    timeZone: TimeZone = TimeZone.currentSystemDefault(),
    maxTurns: Int = MAX_TURNS_PER_CONVERSATION,
): PendingMemoryTurns {
    fun UIMessage.time() = createdAt.toInstant(timeZone).toEpochMilliseconds()

    val turns = memoryTurnsOf(messages)
    var pending = turns.filter { it.userMessage.time() > consolidatedAt }
    var consolidatedThrough = maxOf(updatedAt, turns.lastOrNull()?.messages?.last()?.value?.time() ?: 0)
    val last = turns.lastOrNull()
    if (last != null && !last.isFinished) {
        // 最后一轮还没结束：留到下次，进度停在它前面
        pending = pending.filter { it !== last }
        consolidatedThrough = last.userMessage.time() - 1
    }

    pending = pending.filter { it.hasUserText }
    val batch = pending.take(maxTurns)
    if (batch.isNotEmpty()) {
        val batchEnd = batch.last().userMessage.time()
        // 积压超过一次能处理的量（比如模型连续失败）时从最早的开始，进度只推进到这一批为止，
        // 剩下的留给下一次；如果直接推进到对话末尾，没交给模型的轮次就再也不会被整理了
        pending.drop(batch.size).firstOrNull { it.userMessage.time() > batchEnd }?.let { next ->
            consolidatedThrough = next.userMessage.time() - 1
        }
        // 交给模型的轮次一定要算整理过。时间相同的轮次靠进度分不开（导入的对话可能整段都是同一个时间），
        // 进度停在它们前面的话就推不动了，同一批会被一遍遍地整理
        consolidatedThrough = maxOf(consolidatedThrough, batchEnd)
    }

    val totalChars = pending.sumOf { turn ->
        turn.messages.sumOf { it.value.toText().trim().length }
    }
    return PendingMemoryTurns(
        turns = batch,
        totalTurns = pending.size,
        totalChars = totalChars,
        consolidatedThrough = consolidatedThrough.takeIf { it > consolidatedAt },
    )
}

/**
 * 按完整轮次冻结对话消息：排除 `userMessage.time() > cutoffAt` 的整轮（含它之后的 ASSISTANT 回复），
 * 确保冻结后的索引与内容严格一致，且不把触发后新生成的回复误并进上一轮。
 */
internal fun freezeDialogueAtCutoff(
    messages: List<UIMessage>,
    cutoffAt: Long,
    timeZone: TimeZone = TimeZone.currentSystemDefault(),
): List<UIMessage> {
    fun UIMessage.time() = createdAt.toInstant(timeZone).toEpochMilliseconds()
    return memoryTurnsOf(messages)
        .filter { it.userMessage.time() <= cutoffAt }
        .flatMap { turn -> turn.messages.map { it.value } }
}

/**
 * 在 [pendingMemoryTurns] 基础上支持触发瞬间冻结的 [cutoffAt] 上限：
 * - 所有 `userMessage.time() > cutoffAt` 的新轮次（含其回复）一律排除在外，绝不混入本次整理批次；
 * - 返回的 `consolidatedThrough` 严格钳位在 `<= cutoffAt` 以内，防止做梦完成后误吞期间新聊的轮次。
 */
internal fun pendingMemoryTurnsWithCutoff(
    messages: List<UIMessage>,
    updatedAt: Long,
    consolidatedAt: Long,
    cutoffAt: Long?,
    timeZone: TimeZone = TimeZone.currentSystemDefault(),
    maxTurns: Int = MAX_TURNS_PER_CONVERSATION,
): PendingMemoryTurns {
    if (cutoffAt == null) {
        return pendingMemoryTurns(
            messages = messages,
            updatedAt = updatedAt,
            consolidatedAt = consolidatedAt,
            timeZone = timeZone,
            maxTurns = maxTurns,
        )
    }
    val frozenMessages = freezeDialogueAtCutoff(messages, cutoffAt, timeZone)
    val raw = pendingMemoryTurns(
        messages = frozenMessages,
        updatedAt = minOf(updatedAt, cutoffAt),
        consolidatedAt = consolidatedAt,
        timeZone = timeZone,
        maxTurns = maxTurns,
    )
    return PendingMemoryTurns(
        turns = raw.turns,
        totalTurns = raw.totalTurns,
        totalChars = raw.totalChars,
        consolidatedThrough = raw.consolidatedThrough?.let { minOf(it, cutoffAt) }?.takeIf { it > consolidatedAt },
    )
}

/** 格式化实际执行的记忆/图谱工具调用明细，供白盒工坊对话清晰展示每一步变更。 */
internal fun formatToolTraceSummary(tools: List<UIMessagePart.Tool>): String? {
    val lines = tools.mapNotNull { tool ->
        val argsJson = runCatching { Json.parseToJsonElement(tool.input).jsonObject }.getOrNull()
        val outText = tool.output.filterIsInstance<UIMessagePart.Text>().joinToString("") { it.text }
        val outJson = runCatching { Json.parseToJsonElement(outText).jsonObject }.getOrNull()
        val error = (outJson?.get("error") as? JsonPrimitive)?.contentOrNull
        val statusSuffix = when {
            !tool.isExecuted -> "（未执行）"
            error != null -> "（失败：$error）"
            else -> ""
        }
        when (tool.toolName) {
            MemoryToolNames.WRITE -> {
                val path = (outJson?.get("path") as? JsonPrimitive)?.contentOrNull
                    ?: (argsJson?.get("path") as? JsonPrimitive)?.contentOrNull.orEmpty()
                "- 写入记忆 `$path`$statusSuffix"
            }
            MemoryToolNames.STR_REPLACE -> {
                val path = (outJson?.get("path") as? JsonPrimitive)?.contentOrNull
                    ?: (argsJson?.get("path") as? JsonPrimitive)?.contentOrNull.orEmpty()
                "- 修改记忆 `$path`$statusSuffix"
            }
            MemoryToolNames.APPEND -> {
                val path = (outJson?.get("path") as? JsonPrimitive)?.contentOrNull
                    ?: (argsJson?.get("path") as? JsonPrimitive)?.contentOrNull.orEmpty()
                "- 追加记忆 `$path`$statusSuffix"
            }
            MemoryToolNames.DELETE -> {
                val path = (outJson?.get("path") as? JsonPrimitive)?.contentOrNull
                    ?: (argsJson?.get("path") as? JsonPrimitive)?.contentOrNull.orEmpty()
                "- 删除记忆 `$path`$statusSuffix"
            }
            MemoryToolNames.READ -> {
                val paths = when (val raw = argsJson?.get("path")) {
                    is JsonArray -> raw.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }
                    is JsonPrimitive -> listOfNotNull(raw.contentOrNull)
                    else -> emptyList()
                }
                if (paths.isEmpty()) null else "- 读取记忆 ${paths.joinToString("、") { "`$it`" }}$statusSuffix"
            }
            MemoryGraphToolNames.UPSERT_RELATIONS -> {
                val nc = (outJson?.get("nodes_created") as? JsonPrimitive)?.intOrNull ?: 0
                val nu = (outJson?.get("nodes_updated") as? JsonPrimitive)?.intOrNull ?: 0
                val ec = (outJson?.get("edges_created") as? JsonPrimitive)?.intOrNull ?: 0
                val eu = (outJson?.get("edges_updated") as? JsonPrimitive)?.intOrNull ?: 0
                val es = (outJson?.get("edges_superseded") as? JsonPrimitive)?.intOrNull ?: 0
                val detail = buildList {
                    if (nc > 0) add("新增节点 $nc")
                    if (nu > 0) add("更新节点 $nu")
                    if (ec > 0) add("新增关系 $ec")
                    if (eu > 0) add("更新关系 $eu")
                    if (es > 0) add("归档旧关系 $es")
                }.joinToString("、").ifBlank { "无变更" }
                "- 更新关系图谱：$detail$statusSuffix"
            }
            MemoryGraphToolNames.RECALL_RELATIONS -> {
                val entity = (argsJson?.get("entity") as? JsonPrimitive)?.contentOrNull.orEmpty()
                "- 核查关系图谱「$entity」$statusSuffix"
            }
            else -> null
        }
    }
    return lines.takeIf { it.isNotEmpty() }?.joinToString("\n")
}

private fun buildFallbackConsolidationReport(
    changedPaths: List<String>,
    deletedPaths: List<String>,
    titles: Map<String, String>,
    addedNodes: Int,
    addedEdges: Int,
    supersededEdges: Int,
): String {
    val parts = buildList {
        if (changedPaths.isNotEmpty()) {
            val labels = changedPaths.joinToString("、") { path ->
                val title = titles[path]
                if (!title.isNullOrBlank()) "$title (`$path`)" else "`$path`"
            }
            add("更新记忆：$labels")
        }
        if (deletedPaths.isNotEmpty()) {
            add("删除记忆：${deletedPaths.joinToString("、") { "`$it`" }}")
        }
        val graphBits = buildList {
            if (addedNodes > 0) add("新增实体 $addedNodes 个")
            if (addedEdges > 0) add("新增关系 $addedEdges 条")
            if (supersededEdges > 0) add("归档旧关系 $supersededEdges 条")
        }
        if (graphBits.isNotEmpty()) {
            add("关系图谱：${graphBits.joinToString("、")}")
        }
    }
    return if (parts.isEmpty()) {
        "本次检视后无新增需要长期保存的记忆或关系变化。"
    } else {
        parts.joinToString("\n")
    }
}

/**
 * 转成给整理器看的文本，每条消息带上位置编号，方便它用 conversation_read 读被截断的部分。
 *
 * 主对话里按用户要求改过记忆的地方单独标一行，整理器要以用户的明确修改为准。
 */
internal fun List<IndexedValue<UIMessage>>.toMemoryTranscript(userLength: Int, assistantLength: Int): String =
    flatMap { (position, message) ->
        val maxLength = if (message.role == MessageRole.USER) userLength else assistantLength
        val text = message.toText().trim().let { if (it.length > maxLength) it.take(maxLength) + "..." else it }
        val memoryWrites = message.getTools().mapNotNull { tool ->
            tool.memoryWritePath()?.let { "[assistant updated memory: ${tool.toolName} $it]" }
        }
        listOfNotNull("[${message.role.name} #$position]: $text".takeIf { text.isNotEmpty() }) + memoryWrites
    }.joinToString("\n\n")
