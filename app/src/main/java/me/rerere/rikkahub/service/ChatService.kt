package me.rerere.rikkahub.service

import android.app.Application
import android.util.Log
import androidx.annotation.StringRes
import androidx.core.net.toUri
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.completeWith
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import me.rerere.ai.agent.AgentEvent
import me.rerere.ai.agent.AgentFinishReason
import me.rerere.ai.agent.ApprovalReview
import me.rerere.ai.agent.EmptyResponseRetryException
import me.rerere.ai.agent.RetryAttempt
import me.rerere.ai.agent.isAdmissionTimeout
import me.rerere.ai.agent.runAgent
import me.rerere.ai.core.MessageRole
import me.rerere.ai.provider.BuiltInTools
import me.rerere.ai.provider.Model
import me.rerere.ai.provider.ModelAbility
import me.rerere.ai.ui.ToolApprovalState
import me.rerere.ai.ui.UIMessage
import me.rerere.ai.ui.UIMessagePart
import me.rerere.ai.ui.isEmptyInputMessage
import me.rerere.common.android.Logging
import me.rerere.rikkahub.AppScope
import me.rerere.rikkahub.R
import me.rerere.rikkahub.data.ai.ChatRequestFactory
import me.rerere.rikkahub.data.ai.ChatTurnContext
import me.rerere.rikkahub.data.ai.ConversationMetaGenerator
import me.rerere.rikkahub.data.ai.MemoryConsolidationScheduler
import me.rerere.rikkahub.data.ai.MemoryConsolidator
import me.rerere.rikkahub.data.ai.ToolApprovalReviewer
import me.rerere.rikkahub.data.ai.TranslationHandler
import me.rerere.rikkahub.data.ai.mcp.McpManager
import me.rerere.rikkahub.data.ai.prompts.buildCompressPrompt
import me.rerere.rikkahub.data.ai.tools.InvalidMcpServerNamesException
import me.rerere.rikkahub.data.ai.tools.shouldUseExternalWebSearch
import me.rerere.rikkahub.data.ai.transformers.PlaceholderTransformer
import me.rerere.rikkahub.data.ai.transformers.MemoryVectorTailTransformer
import me.rerere.rikkahub.data.ai.transformers.WorkspaceReminderTransformer
import me.rerere.rikkahub.data.datastore.SettingsStore
import me.rerere.rikkahub.data.datastore.getAssistantById
import me.rerere.rikkahub.data.datastore.getCurrentAssistant
import me.rerere.rikkahub.data.event.AppEvent
import me.rerere.rikkahub.data.event.AppEventBus
import me.rerere.rikkahub.data.files.ChatDraftStore
import me.rerere.rikkahub.data.files.FilesManager
import me.rerere.rikkahub.data.model.Assistant
import me.rerere.rikkahub.data.model.Conversation
import me.rerere.rikkahub.data.model.ConversationConfig
import me.rerere.rikkahub.data.model.MessageNode
import me.rerere.rikkahub.data.model.bindConfig
import me.rerere.rikkahub.data.model.cancelInterruptedTools
import me.rerere.rikkahub.data.model.deleteMessage
import me.rerere.rikkahub.data.model.editMessage
import me.rerere.rikkahub.data.model.fillModelSnapshots
import me.rerere.rikkahub.data.model.fork
import me.rerere.rikkahub.data.model.getAssistantOf
import me.rerere.rikkahub.data.model.getChatModelOf
import me.rerere.rikkahub.data.model.getStoredAssistantOf
import me.rerere.rikkahub.data.model.getWorkspaceDefaultModel
import me.rerere.rikkahub.data.model.getWorkspaceDefaultReasoningLevel
import me.rerere.rikkahub.data.model.insertContextCheckpoint
import me.rerere.rikkahub.data.model.isAwaitingToolApproval
import me.rerere.rikkahub.data.model.lastContextTokens
import me.rerere.rikkahub.data.model.localFileUrls
import me.rerere.rikkahub.data.model.replaceUserRegexes
import me.rerere.rikkahub.data.model.revokeAutoApprovals
import me.rerere.rikkahub.data.model.selectBranch
import me.rerere.rikkahub.data.model.toMessageNode
import me.rerere.rikkahub.data.model.withAssistantUpdate
import me.rerere.rikkahub.data.model.withNodeFavorite
import me.rerere.rikkahub.data.model.withToolApproval
import me.rerere.rikkahub.data.model.withTranslation
import me.rerere.rikkahub.data.model.withoutConversationFields
import me.rerere.rikkahub.data.model.withoutUnresumableToolCalls
import me.rerere.rikkahub.data.repository.ConversationRepository
import me.rerere.rikkahub.data.repository.FolderRepository
import me.rerere.rikkahub.web.BadRequestException
import me.rerere.rikkahub.web.NotFoundException
import java.net.ConnectException
import java.net.NoRouteToHostException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeSource
import kotlin.uuid.Uuid

private const val TAG = "ChatService"

// 一轮回复里连续调用工具可以跑很久，每隔这么久把已经执行完的步骤落一次库
private val TurnCheckpointInterval = 30.seconds

// 删除消息后的撤销窗口（Snackbar 约 6 秒）期间暂留关联本地文件，超时未撤销再安全清理
private val UndoDeleteFileRetention = 15.seconds

data class ChatError(
    val id: Uuid = Uuid.random(),
    val title: String? = null,
    val error: Throwable,
    val conversationId: Uuid? = null,
    val timestamp: Long = System.currentTimeMillis(),
    val solution: ChatErrorSolution? = null,
    /** 几秒后自动消失；要等很久才出结果的操作设为 false，失败时用户多半没盯着屏幕 */
    val autoDismiss: Boolean = true,
) {
    /** 不属于任何对话的错误在哪个对话里都显示 */
    fun isVisibleIn(id: Uuid): Boolean = conversationId == null || conversationId == id
}

enum class ChatErrorSolution {
    CheckFastModelSettings,
}

class ChatService(
    private val context: Application,
    private val appScope: AppScope,
    private val appEventBus: AppEventBus,
    private val settingsStore: SettingsStore,
    private val conversationRepo: ConversationRepository,
    private val requestFactory: ChatRequestFactory,
    private val memoryConsolidationScheduler: MemoryConsolidationScheduler,
    private val memoryConsolidator: MemoryConsolidator,
    private val translationHandler: TranslationHandler,
    private val metaGenerator: ConversationMetaGenerator,
    private val toolApprovalReviewer: ToolApprovalReviewer,
    val mcpManager: McpManager,
    private val filesManager: FilesManager,
    private val folderRepository: FolderRepository,
    private val backgroundShellManager: BackgroundShellManager,
    private val draftStore: ChatDraftStore,
) {
    /** 一次 agent 运行发给模型的消息，和回复要写进的节点 */
    private class ReplyTarget(val history: List<UIMessage>, val nodeId: Uuid) {
        /** 接着已有的助手消息写时是它的 id，新开回复时为空 */
        val continuedMessageId: Uuid? get() = history.lastOrNull()?.takeIf { it.role == MessageRole.ASSISTANT }?.id
    }

    private fun replyTargetOf(conversation: Conversation, regenerateNodeId: Uuid?): ReplyTarget {
        val nodes = conversation.messageNodes
        val history = if (regenerateNodeId != null) {
            val index = nodes.indexOfFirst { it.id == regenerateNodeId }
            check(index != -1) { "Message node $regenerateNodeId not found" }
            conversation.currentMessages.take(index)
        } else {
            conversation.currentMessages
        }
        val nodeId = when {
            history.lastOrNull()?.role == MessageRole.ASSISTANT -> nodes[history.lastIndex].id
            regenerateNodeId != null -> regenerateNodeId
            else -> Uuid.random()
        }
        return ReplyTarget(history, nodeId)
    }

    /** 一轮生成的结果 */
    private sealed interface TurnResult {
        data class Finished(val reason: AgentFinishReason) : TurnResult

        /** 没能完成：错误已经报告给用户，消息队列也已暂停 */
        data object Failed : TurnResult
    }

    private val conversationStore = object : ConversationStore {
        override suspend fun prepareWrite(): (Conversation) -> Conversation {
            // 会话落库即视为开始，此时把助手的配置固定到会话上
            val settings = settingsStore.awaitLoaded()
            return { it.bindConfig(settings).fillModelSnapshots(settings) }
        }

        override suspend fun write(previous: Conversation?, current: Conversation) {
            val sanitized = sanitizeBase64Images(current, syncSession = true)
            if (previous == null && !conversationRepo.existsConversationById(sanitized.id)) {
                conversationRepo.insertConversation(sanitized)
            } else {
                conversationRepo.updateConversation(sanitized)
            }
            if (previous != null && previous.messageNodes !== sanitized.messageNodes) {
                withContext(Dispatchers.IO) { deleteUnreferencedFiles(previous, sanitized) }
                val currentNodeIds = sanitized.messageNodes.mapTo(HashSet()) { it.id }
                val removedNodeIds = previous.messageNodes.map { it.id }.filterNot { it in currentNodeIds }
                if (removedNodeIds.isNotEmpty()) conversationRepo.deleteNodeFavorites(sanitized.id, removedNodeIds)
            }
        }
    }

    private val sessionManager = ConversationSessionManager(
        scope = appScope,
        store = conversationStore,
        createInitialConversation = { id ->
            Conversation.ofId(id, assistantId = settingsStore.settingsFlow.value.getCurrentAssistant().id)
        },
        onGenerationFinished = ::onSessionGenerationFinished,
        onSessionRemoved = memoryConsolidationScheduler::onConversationLeft,
    )

    private val _errors = MutableStateFlow<List<ChatError>>(emptyList())
    val errors: StateFlow<List<ChatError>> = _errors.asStateFlow()

    fun addError(
        error: Throwable,
        conversationId: Uuid? = null,
        title: String? = null,
        solution: ChatErrorSolution? = null,
        autoDismiss: Boolean = true,
    ) {
        if (error is CancellationException) return
        val added = ChatError(
            title = title,
            error = error,
            conversationId = conversationId,
            solution = solution,
            autoDismiss = autoDismiss,
        )
        _errors.update { it + added }
    }

    fun dismissError(id: Uuid) {
        _errors.update { list -> list.filter { it.id != id } }
    }

    /** 清掉在这个对话里显示的错误，其他对话的留着 */
    fun clearErrors(conversationId: Uuid) {
        _errors.update { list -> list.filterNot { it.isVisibleIn(conversationId) } }
    }

    private val _generationDoneFlow = MutableSharedFlow<Uuid>()
    val generationDoneFlow: SharedFlow<Uuid> = _generationDoneFlow.asSharedFlow()

    // 会话被删除后发出，还开着这个会话的页面据此清空输入框（草稿和附件已经删掉了）
    private val _conversationDeletedFlow = MutableSharedFlow<Uuid>(extraBufferCapacity = 16)
    val conversationDeletedFlow: SharedFlow<Uuid> = _conversationDeletedFlow.asSharedFlow()

    private data class PendingUndoRetention(
        val id: Uuid = Uuid.random(),
        val conversationId: Uuid,
        val fileUrls: MutableSet<String>,
        var cleanupJob: Job? = null,
    )

    private val undoRetentionLock = Any()
    private val pendingUndoRetentions = mutableListOf<PendingUndoRetention>()

    fun cleanup() = runCatching {
        clearAllUndoRetentions()
        sessionManager.cleanup()
    }

    init {
        appScope.launch {
            backgroundShellManager.noticeEvents.collect { event ->
                when (event) {
                    is BackgroundShellNoticeEvent.Posted -> postNotice(event.conversationId, event.key, event.notice)
                    is BackgroundShellNoticeEvent.Withdrawn ->
                        sessionManager.get(event.conversationId)?.inbox?.withdraw(event.key)
                }
            }
        }
    }

    private fun onSessionGenerationFinished(session: ConversationSession, cause: Throwable?) {
        // 取消只来自停止（已自行暂停）或删除，这里再暂停会盖掉停止后用户发送时恢复的队列
        if (cause != null && cause !is CancellationException) session.inbox.pause()
        if (session.state.value.isAwaitingToolApproval) {
            session.inbox.failReplyWaiters(context.getString(R.string.chat_page_voice_tool_approval))
        }
        appScope.launch {
            // 先压缩再处理收件箱：压缩任务结束时会再回到这里
            if (cause == null && launchAutoCompressIfNeeded(session) != null) return@launch
            dispatchInbox(session.id)
        }
    }

    // 保留 UI/Web 的入口，生命周期和状态查询统一交给 SessionManager。
    fun addConversationReference(conversationId: Uuid) {
        sessionManager.acquire(conversationId)
    }

    fun removeConversationReference(conversationId: Uuid) {
        sessionManager.release(conversationId)
    }

    fun getConversationFlow(conversationId: Uuid): StateFlow<Conversation> =
        sessionManager.getConversationFlow(conversationId)

    /** 会话的最新内容：已加载的以内存为准，否则读数据库 */
    suspend fun getConversation(conversationId: Uuid): Conversation? =
        sessionManager.get(conversationId)?.takeIf { it.isInitialized }?.state?.value
            ?: conversationRepo.getConversationById(conversationId)

    fun getGenerationJobStateFlow(conversationId: Uuid): Flow<Job?> =
        sessionManager.getGenerationJobStateFlow(conversationId)

    fun getProcessingStatusFlow(conversationId: Uuid): StateFlow<String?> =
        sessionManager.getProcessingStatusFlow(conversationId)

    fun getReplyMessageIdFlow(conversationId: Uuid): StateFlow<Uuid?> =
        sessionManager.getReplyMessageIdFlow(conversationId)

    fun getGenerationStartedAtFlow(conversationId: Uuid): StateFlow<Long?> =
        sessionManager.getGenerationStartedAtFlow(conversationId)

    fun getConversationJobs(): Flow<Map<Uuid, Job?>> = sessionManager.getConversationJobs()

    /** 任务槽里的任务在做什么，槽空着时是 null */
    fun getActivityFlow(conversationId: Uuid): Flow<SessionActivity?> =
        sessionManager.getActivityFlow(conversationId)

    private fun launchGenerationJob(
        conversationId: Uuid,
        keepAliveInBackground: Boolean = true,
        activity: SessionActivity = SessionActivity.Generating,
        block: suspend () -> Unit,
    ): Job {
        if (!keepAliveInBackground) return appScope.launch(start = CoroutineStart.LAZY) { block() }

        return appScope.launch(start = CoroutineStart.LAZY) {
            val generationId = Uuid.random()
            val foregroundStarted = ChatGenerationForegroundService.acquire(
                context = context,
                generationId = generationId,
                conversationId = conversationId,
                activity = activity,
            )
            try {
                block()
            } finally {
                if (foregroundStarted) {
                    ChatGenerationForegroundService.release(context, generationId)
                }
            }
        }
    }

    // ---- 初始化对话 ----

    /** 会话是否已经落库；内存里没有这个会话时按已落库处理 */
    fun isConversationPersisted(conversationId: Uuid): Boolean =
        sessionManager.snapshot().firstOrNull { it.id == conversationId }?.existsInDatabase ?: true

    /**
     * 加载会话并把当前助手切成会话所属的助手。
     * 会话还不存在时用 [assistantId] 新建（为空则用当前助手）：显式传入，避免其他会话初始化时并发改了当前助手。
     */
    suspend fun initializeConversation(
        conversationId: Uuid,
        assistantId: Uuid? = null,
        workspaceId: String? = null,
        workspacePreset: String? = null,
    ) {
        withLoadedSession(
            conversationId = conversationId,
            newConversationAssistantId = assistantId,
            newConversationWorkspaceId = workspaceId,
            newConversationWorkspacePreset = workspacePreset,
        ) { session ->
            val conv = session.state.value
            // 工作区后台对话不切换前台正在演戏的 RP 角色
            if (!conv.isWorkspaceChat) {
                settingsStore.selectAssistant(conv.assistantId)
            }
        }
    }

    private suspend fun ensureInitialized(session: ConversationSession) {
        session.initialize(
            load = { loadConversation(session.id) },
            create = { newConversation(session.id) },
        )
    }

    /** 持有会话引用并确保已加载后执行 [block]；[createIfMissing] 为 false 时数据库里没有就抛 NotFoundException */
    private suspend fun <T> withLoadedSession(
        conversationId: Uuid,
        createIfMissing: Boolean = true,
        newConversationAssistantId: Uuid? = null,
        newConversationWorkspaceId: String? = null,
        newConversationWorkspacePreset: String? = null,
        block: suspend (ConversationSession) -> T,
    ): T = sessionManager.withSession(conversationId) { session ->
        session.initialize(
            load = { loadConversation(conversationId) },
            create = {
                if (!createIfMissing) throw NotFoundException("Conversation not found")
                newConversation(
                    conversationId,
                    newConversationAssistantId,
                    newConversationWorkspaceId,
                    newConversationWorkspacePreset,
                )
            },
        )
        block(session)
    }

    // 新建对话, 并添加预设消息与备选开场白（[assistantId] 为空或助手已被删除时用当前助手；同步替换 {{user}}/{{char}} 等安全宏）
    private suspend fun newConversation(
        conversationId: Uuid,
        assistantId: Uuid? = null,
        workspaceId: String? = null,
        workspacePreset: String? = null,
    ): Conversation {
        val settings = settingsStore.awaitLoaded()
        val normalizedWorkspaceId = workspaceId?.takeIf { it.isNotBlank() }
        if (normalizedWorkspaceId != null) {
            val normalizedPreset = workspacePreset?.takeIf { it.isNotBlank() }
            val base = Conversation.ofId(
                id = conversationId,
                assistantId = assistantId ?: settings.getCurrentAssistant().id,
                newConversation = true,
                workspaceId = normalizedWorkspaceId,
            )
            // 未指定预设时保持 config = null，使空白工坊会话的模型、思考深度与内置搜索在首次落库前
            // 全部实时跟随设置页最新配置（首次落库或用户手动调整时再通过 bindConfig 固定）。
            if (normalizedPreset == null) {
                return base
            }
            val defaultModel = settings.getWorkspaceDefaultModel()
            val builtInSearch = defaultModel != null && BuiltInTools.Search in defaultModel.tools
            val wsUuid = runCatching { Uuid.parse(normalizedWorkspaceId) }.getOrNull()
            val defaultReasoningLevel = settings.getWorkspaceDefaultReasoningLevel()
            return base.copy(
                config = ConversationConfig(
                    // 留空 chatModelId，保证带预设的新建空白工坊会话同样实时跟随设置页 workspaceModelId
                    chatModelId = null,
                    reasoningLevel = defaultReasoningLevel,
                    builtInSearch = builtInSearch,
                    workspaceId = wsUuid,
                    workspacePreset = normalizedPreset,
                )
            )
        }
        val assistant = assistantId?.let { settings.getAssistantById(it) } ?: settings.getCurrentAssistant()
        fun renderGreeting(text: String) = PlaceholderTransformer.substituteGreetingMacros(
            text = text,
            settings = settings,
            assistant = assistant,
        )
        val renderedPresets = assistant.presetMessages.map { msg ->
            msg.copy(
                parts = msg.parts.map { part ->
                    if (part is UIMessagePart.Text) part.copy(text = renderGreeting(part.text)) else part
                }
            )
        }
        val renderedAlts = assistant.alternateGreetings
            .filter { it.isNotBlank() }
            .map { UIMessage.assistant(renderGreeting(it)) }

        val base = Conversation.ofId(
            id = conversationId,
            assistantId = assistant.id,
            newConversation = true
        )
        if (renderedAlts.isEmpty()) {
            return base.updateCurrentMessages(renderedPresets)
        }
        val nodes = when {
            renderedPresets.firstOrNull()?.role == MessageRole.ASSISTANT -> {
                val firstNode = MessageNode(
                    messages = listOf(renderedPresets.first()) + renderedAlts,
                    selectIndex = 0,
                )
                listOf(firstNode) + renderedPresets.drop(1).map { it.toMessageNode() }
            }
            renderedPresets.isEmpty() -> {
                listOf(MessageNode(messages = renderedAlts, selectIndex = 0))
            }
            else -> {
                renderedPresets.map { it.toMessageNode() } +
                    listOf(MessageNode(messages = renderedAlts, selectIndex = 0))
            }
        }
        return base.copy(messageNodes = nodes)
    }

    // 引入会话配置之前创建的会话没有固定配置，加载时按助手当前的值补上，之后不再随助手变化。
    private suspend fun loadConversation(conversationId: Uuid): Conversation? {
        val conversation = conversationRepo.getConversationById(conversationId) ?: return null
        // settingsFlow 在启动初期还是占位值，固定配置必须基于真实设置
        val bound = conversation.bindConfig(settingsStore.awaitLoaded())
        if (bound !== conversation) conversationRepo.updateConversationConfig(bound)
        return bound
    }

    /**
     * 加载会话后在最新状态上修改并落库。
     * 删除消息或切换分支也可能解除工具审批阻塞，落库后重新检查队列。
     */
    private suspend fun mutate(conversationId: Uuid, transform: (Conversation) -> Conversation): Conversation =
        withLoadedSession(conversationId) { session ->
            session.update(transform)
            session.flush().also { dispatchInbox(conversationId) }
        }

    /**
     * 落库前兜底将残留的 base64 图片转为本地磁盘文件，避免流式生图中途停止、断流或 30s 检查点
     * 触发 ConversationRepository 的 hasBase64Part() 断言崩溃，并将转换结果同步回内存会话。
     */
    private suspend fun sanitizeBase64Images(
        conversation: Conversation,
        syncSession: Boolean = true,
    ): Conversation {
        val hasBase64 = conversation.messageNodes.any { node ->
            node.messages.any { it.hasBase64Part() }
        }
        if (!hasBase64) return conversation

        val convertedByMessageId = HashMap<Uuid, Pair<UIMessage, UIMessage>>()
        val sanitizedNodes = conversation.messageNodes.map { node ->
            var nodeChanged = false
            val newMessages = node.messages.map { message ->
                if (!message.hasBase64Part()) {
                    message
                } else {
                    val converted = filesManager.convertBase64ImagePartToLocalFile(message)
                    if (converted !== message) {
                        nodeChanged = true
                        convertedByMessageId[message.id] = message to converted
                    }
                    converted
                }
            }
            if (nodeChanged) node.copy(messages = newMessages) else node
        }
        val sanitized = conversation.copy(messageNodes = sanitizedNodes)

        if (syncSession && convertedByMessageId.isNotEmpty()) {
            sessionManager.get(conversation.id)?.takeIf { it.isInitialized }?.tryUpdate { latest ->
                var memoryChanged = false
                val updatedNodes = latest.messageNodes.map { node ->
                    var nodeChanged = false
                    val updatedMessages = node.messages.map { message ->
                        val (original, converted) = convertedByMessageId[message.id] ?: return@map message
                        if (message === original || message == original) {
                            nodeChanged = true
                            converted
                        } else if (message.hasBase64Part()) {
                            val patched = applyConvertedImageParts(message, original, converted)
                            if (patched !== message) {
                                nodeChanged = true
                                patched
                            } else {
                                message
                            }
                        } else {
                            message
                        }
                    }
                    if (nodeChanged) {
                        memoryChanged = true
                        node.copy(messages = updatedMessages)
                    } else {
                        node
                    }
                }
                if (memoryChanged) latest.copy(messageNodes = updatedNodes) else null
            }
        }
        return sanitized
    }

    private fun applyConvertedImageParts(
        current: UIMessage,
        original: UIMessage,
        converted: UIMessage,
    ): UIMessage {
        val originalImageUrls = original.parts
            .filterIsInstance<UIMessagePart.Image>()
            .mapTo(HashSet()) { it.url }
        val replacements = HashMap<String, String?>()
        var convertedIndex = 0
        for (part in original.parts) {
            if (part is UIMessagePart.Image && part.url.startsWith("data:")) {
                val candidate = converted.parts.getOrNull(convertedIndex) as? UIMessagePart.Image
                if (candidate != null && !candidate.url.startsWith("data:") && candidate.url !in originalImageUrls) {
                    replacements[part.url] = candidate.url
                    convertedIndex++
                } else {
                    replacements[part.url] = null
                }
            } else {
                convertedIndex++
            }
        }
        if (replacements.isEmpty()) return current
        var changed = false
        val newParts = current.parts.mapNotNull { part ->
            if (part is UIMessagePart.Image && part.url in replacements) {
                changed = true
                replacements[part.url]?.let { newUrl -> part.copy(url = newUrl) }
            } else {
                part
            }
        }
        return if (changed) current.copy(parts = newParts) else current
    }

    // 只删上次落库时引用、这次落库不再引用的文件；只在内存里出现过的文件宁可漏删也不误删
    private fun deleteUnreferencedFiles(previous: Conversation, current: Conversation) {
        val session = sessionManager.get(current.id)
        val queuedFiles = (session?.inbox?.state?.value?.messages.orEmpty() +
            listOfNotNull(session?.submittingMessage))
            .flatMap { it.parts }.localFileUrls().map { it.toUri() }
        val undoRetainedFiles = currentUndoRetainedUrls().map { it.toUri() }
        val retainedFiles = (current.files + queuedFiles + undoRetainedFiles).toSet()
        val deletedFiles = previous.files.filter { it !in retainedFiles }
        if (deletedFiles.isNotEmpty()) {
            filesManager.deleteChatFiles(deletedFiles)
            Log.w(TAG, "deleteUnreferencedFiles: $deletedFiles")
        }
    }

    private fun registerUndoRetention(conversationId: Uuid, initialUrls: Set<String>): PendingUndoRetention =
        PendingUndoRetention(
            conversationId = conversationId,
            fileUrls = initialUrls.toMutableSet(),
        ).also { retention ->
            synchronized(undoRetentionLock) {
                pendingUndoRetentions.add(retention)
            }
        }

    private fun addUrlsToUndoRetention(retention: PendingUndoRetention, urls: Set<String>) {
        if (urls.isEmpty()) return
        synchronized(undoRetentionLock) {
            if (retention in pendingUndoRetentions) {
                retention.fileUrls.addAll(urls)
            }
        }
    }

    private fun scheduleUndoRetentionCleanup(retention: PendingUndoRetention) {
        val job = appScope.launch(Dispatchers.IO) {
            delay(UndoDeleteFileRetention)
            val urlsToCheck = synchronized(undoRetentionLock) {
                if (!pendingUndoRetentions.remove(retention)) return@launch
                val stillRetained = pendingUndoRetentions.flatMapTo(HashSet()) { it.fileUrls }
                retention.fileUrls.toSet() - stillRetained
            }
            if (urlsToCheck.isNotEmpty()) {
                deleteGloballyUnreferencedFiles(urlsToCheck)
            }
        }
        synchronized(undoRetentionLock) {
            if (retention in pendingUndoRetentions) {
                retention.cleanupJob = job
            } else {
                job.cancel()
            }
        }
    }

    private fun cancelUndoRetention(retentionId: Uuid) {
        val job = synchronized(undoRetentionLock) {
            val index = pendingUndoRetentions.indexOfFirst { it.id == retentionId }
            if (index == -1) null else pendingUndoRetentions.removeAt(index).cleanupJob
        }
        job?.cancel()
    }

    private fun releaseUndoRetentions(conversationId: Uuid, restoredUrls: Set<String>) {
        if (restoredUrls.isEmpty()) return
        val jobsToCancel = mutableListOf<Job>()
        synchronized(undoRetentionLock) {
            val iterator = pendingUndoRetentions.iterator()
            while (iterator.hasNext()) {
                val retention = iterator.next()
                if (retention.conversationId != conversationId) continue
                retention.fileUrls.removeAll(restoredUrls)
                if (retention.fileUrls.isEmpty()) {
                    retention.cleanupJob?.let(jobsToCancel::add)
                    iterator.remove()
                }
            }
        }
        jobsToCancel.forEach { it.cancel() }
    }

    private fun drainUndoRetentionsForConversation(conversationId: Uuid): Set<String> {
        val jobsToCancel = mutableListOf<Job>()
        val drainedUrls = HashSet<String>()
        val stillRetained = synchronized(undoRetentionLock) {
            val iterator = pendingUndoRetentions.iterator()
            while (iterator.hasNext()) {
                val retention = iterator.next()
                if (retention.conversationId == conversationId) {
                    drainedUrls.addAll(retention.fileUrls)
                    retention.cleanupJob?.let(jobsToCancel::add)
                    iterator.remove()
                }
            }
            pendingUndoRetentions.flatMapTo(HashSet()) { it.fileUrls }
        }
        jobsToCancel.forEach { it.cancel() }
        return drainedUrls - stillRetained
    }

    private fun clearAllUndoRetentions() {
        val jobsToCancel = synchronized(undoRetentionLock) {
            pendingUndoRetentions.mapNotNull { it.cleanupJob }.also {
                pendingUndoRetentions.clear()
            }
        }
        jobsToCancel.forEach { it.cancel() }
    }

    private fun currentUndoRetainedUrls(): Set<String> = synchronized(undoRetentionLock) {
        if (pendingUndoRetentions.isEmpty()) emptySet()
        else pendingUndoRetentions.flatMapTo(HashSet()) { it.fileUrls }
    }

    private suspend fun deleteGloballyUnreferencedFiles(candidates: Set<String>) {
        if (candidates.isEmpty()) return
        try {
            // 未打开的会话及未选中的分支也可能引用同一附件
            val persistedReferences = candidates.filter { conversationRepo.hasFileReference(it) }.toSet()
            // 挂起查询期间可能发生恢复、新发消息或新暂留，删除前重新汇总内存引用与暂留表
            val activeMemoryReferences = buildSet {
                sessionManager.snapshot().forEach { session ->
                    session.state.value.messageNodes.forEach { node ->
                        node.messages.forEach { msg -> addAll(msg.parts.localFileUrls()) }
                    }
                    session.inbox.state.value.messages.forEach { addAll(it.parts.localFileUrls()) }
                    session.submittingMessage?.let { addAll(it.parts.localFileUrls()) }
                }
                addAll(currentUndoRetainedUrls())
            }
            val unusedFiles = candidates - persistedReferences - activeMemoryReferences
            if (unusedFiles.isNotEmpty()) {
                filesManager.deleteChatFiles(unusedFiles.map { it.toUri() })
                Log.w(TAG, "deleteGloballyUnreferencedFiles: $unusedFiles")
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Failed to clean expired undo-retained files", e)
        }
    }

    // ---- 发送消息 ----

    fun getInboxFlow(conversationId: Uuid): StateFlow<InboxState> =
        sessionManager.getInboxFlow(conversationId)

    /** 删除收件箱里的一项：用户输入连同只被它引用的附件一起删，通知直接丢弃 */
    fun removeInboxItem(conversationId: Uuid, itemId: Uuid) {
        (sessionManager.get(conversationId)?.inbox?.remove(itemId) as? QueuedMessage)
            ?.let(::cleanupQueuedAttachments)
        dispatchInbox(conversationId)
    }

    fun beginEditQueuedMessage(conversationId: Uuid, messageId: Uuid): QueuedMessage? =
        sessionManager.get(conversationId)?.inbox?.beginEdit(messageId)

    fun finishEditQueuedMessage(
        conversationId: Uuid,
        messageId: Uuid,
        parts: List<UIMessagePart>? = null
    ) {
        sessionManager.get(conversationId)?.inbox?.finishEdit(messageId, parts)
            ?.let(::cleanupQueuedAttachments)
        dispatchInbox(conversationId)
    }

    private fun cleanupQueuedAttachments(previous: QueuedMessage) {
        val candidates = previous.parts.localFileUrls()
        if (candidates.isEmpty()) return
        appScope.launch {
            try {
                // 未打开的会话及未选中的分支也可能引用同一附件。
                val persistedReferences =
                    candidates.filter { conversationRepo.hasFileReference(it) }.toSet()
                // 数据库查询挂起期间队列可能已推进，删除前重新读取内存引用。
                val currentSessions = sessionManager.snapshot()
                val unusedFiles = unreferencedQueuedAttachmentUrls(
                    previous = previous,
                    conversations = currentSessions.map { it.state.value },
                    pendingMessages = currentSessions.flatMap {
                        it.inbox.state.value.messages + listOfNotNull(it.submittingMessage)
                    },
                ) - persistedReferences - currentUndoRetainedUrls()
                if (unusedFiles.isNotEmpty()) {
                    filesManager.deleteChatFiles(unusedFiles.map { it.toUri() })
                }
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                // 无法确认引用时保留文件，避免误删。
                Log.w(TAG, "Failed to clean queued attachments", e)
            }
        }
    }

    fun resumeInbox(conversationId: Uuid) {
        sessionManager.get(conversationId)?.inbox?.resume()
        dispatchInbox(conversationId)
    }

    fun sendMessage(conversationId: Uuid, content: List<UIMessagePart>, answer: Boolean = true) {
        if (content.isEmptyInputMessage()) return
        val session = sessionManager.getOrCreate(conversationId)
        synchronized(session) {
            // 没有排队的用户输入时，新消息就是用户要继续的意思；等待中的通知跟着这一轮发出
            if (session.inbox.state.value.messages.isEmpty()) session.inbox.resume()
            session.inbox.enqueue(content, answer)
            dispatchInbox(conversationId)
        }
    }

    /** 确保白盒做梦工坊对话已初始化，并在新对话尚无标题时预置清晰标题并落库。 */
    suspend fun ensureWorkshopDreamConversation(
        conversationId: Uuid,
        workspaceId: String,
        assistantId: Uuid,
        initialTitle: String,
    ) {
        withLoadedSession(
            conversationId = conversationId,
            newConversationAssistantId = assistantId,
            newConversationWorkspaceId = workspaceId,
        ) { session ->
            if (session.state.value.title.isBlank() && initialTitle.isNotBlank()) {
                session.update { it.copy(title = initialTitle) }
                session.flush()
            }
        }
    }

    /**
     * 将极速冻结快照做梦的结果作为两条清晰的白盒记录（简明触发说明 USER + 变更明细与模型汇报 ASSISTANT）
     * 直接追加持久化到该角色绑定的可见工坊对话中。
     * - 绝不检查/抛出 `memory_dream_workshop_busy`；
     * - 若用户恰好正在该工坊对话内生成回复，等待其本步结束后静默追加，绝不打断也不弹窗报错。
     */
    suspend fun recordWorkshopDreamResult(
        conversationId: Uuid,
        workspaceId: String,
        assistantId: Uuid,
        initialTitle: String,
        triggerSummary: String,
        reportText: String,
    ) {
        withLoadedSession(
            conversationId = conversationId,
            newConversationAssistantId = assistantId,
            newConversationWorkspaceId = workspaceId,
        ) { session ->
            while (true) {
                val activeJob = synchronized(session) { session.getJob() } ?: break
                activeJob.join()
            }
            val userMessage = UIMessage(
                role = MessageRole.USER,
                parts = listOf(UIMessagePart.Text(triggerSummary)),
            )
            val assistantMessage = UIMessage(
                role = MessageRole.ASSISTANT,
                parts = listOf(UIMessagePart.Text(reportText)),
            )
            session.update { current ->
                current.copy(
                    title = if (current.title.isBlank() && initialTitle.isNotBlank()) initialTitle else current.title,
                    messageNodes = current.messageNodes +
                        userMessage.toMessageNode() +
                        assistantMessage.toMessageNode(),
                    updateAt = java.time.Instant.now(),
                )
            }
            session.flush()
        }
    }

    /**
     * 主路径：在 Kairos Agent 工坊的可见对话线程中发起一轮真正的自然对话并挂起等待本轮汇报结束。
     * - 手动与自动做梦统一走此入口（依托原生直连 DB 的 `rp_*` 工具），让用户实时看到 Agent 每一步思考与工具调用，
     *   并支持随时点击停止打断、中途插话引导与完成后继续返工；严禁退回后台黑盒批处理。
     * - 彻底移除 `memory_dream_workshop_busy` 弹窗报错：若当前正在生成，静默等待完成后排队执行，绝不打断用户聊天；
     * - 取消挂起时优先撤回尚未派发的消息，仅在已出队执行中时才终止生成，绝不误杀用户其他回合。
     */
    suspend fun runWorkshopDreamTurn(
        conversationId: Uuid,
        workspaceId: String,
        assistantId: Uuid,
        initialTitle: String,
        prompt: String,
    ): String? {
        ensureWorkshopDreamConversation(
            conversationId = conversationId,
            workspaceId = workspaceId,
            assistantId = assistantId,
            initialTitle = initialTitle,
        )
        val reply = CompletableDeferred<String?>()
        val session = sessionManager.getOrCreate(conversationId)
        // 若用户恰好正在该工坊对话内生成回复，静默等待本步结束再排队，绝不抛出"暂不插队"
        while (true) {
            val activeJob = synchronized(session) { session.getJob() } ?: break
            activeJob.join()
        }
        val queuedId = synchronized(session) {
            val inboxState = session.inbox.state.value
            if (session.state.value.isAwaitingToolApproval) {
                return@synchronized null
            }
            if (inboxState.paused && inboxState.messages.isNotEmpty()) {
                return@synchronized null
            }
            if (inboxState.messages.isEmpty()) session.inbox.resume()
            session.inbox.enqueue(
                parts = listOf(UIMessagePart.Text(prompt)),
                answer = true,
                reply = reply,
                isWorkshopDream = true,
            ).also {
                dispatchInbox(conversationId)
            }
        } ?: return null
        return try {
            reply.await()
        } catch (e: CancellationException) {
            val shouldStop = synchronized(session) {
                val removedBeforeDispatch = session.inbox.remove(queuedId) != null
                !removedBeforeDispatch && session.activeQueuedMessageId == queuedId
            }
            if (shouldStop) {
                withContext(NonCancellable) {
                    stopGeneration(conversationId)
                }
            }
            throw e
        }
    }

    /** Enqueue immediately; the result belongs to this item even after edits or later turns. */
    fun enqueueVoiceMessage(conversationId: Uuid, text: String): Deferred<String?> {
        val session = sessionManager.getOrCreate(conversationId)
        val reply = CompletableDeferred<String?>()
        synchronized(session) {
            check(text.isNotBlank()) { context.getString(R.string.chat_page_voice_empty) }
            check(!session.inbox.state.value.paused || session.inbox.state.value.messages.isEmpty()) {
                context.getString(R.string.chat_page_voice_resume_queue)
            }
            check(!session.state.value.isAwaitingToolApproval) {
                context.getString(R.string.chat_page_voice_tools_before_resume)
            }
            if (session.inbox.state.value.messages.isEmpty()) session.inbox.resume()
            session.inbox.enqueue(listOf(UIMessagePart.Text(text)), reply = reply)
            dispatchInbox(conversationId)
        }
        return reply
    }

    /**
     * 放入一条运行时通知，例如后台命令结束。
     * 正在生成时这一轮在下一步请求模型前取走；空闲时主动开一轮，不用等用户再发消息。
     */
    fun postNotice(conversationId: Uuid, key: String, notice: UIMessagePart.Notice) {
        sessionManager.getOrCreate(conversationId).inbox.post(key, notice)
        dispatchInbox(conversationId)
    }

    /** 会话空闲时从收件箱开始下一轮：先发用户输入，只剩通知时单独开一轮 */
    private fun dispatchInbox(conversationId: Uuid): Job? {
        val session = sessionManager.get(conversationId) ?: return null
        synchronized(session) {
            if (!session.canStartNextTurn) return null
            return when (val next = session.inbox.takeNext() ?: return null) {
                is InboxTurn.Message -> {
                    session.submittingMessage = next.message
                    sendQueuedMessage(session, next.message)
                }

                InboxTurn.Notices -> sendQueuedNotices(session)
            }
        }
    }

    private fun sendQueuedMessage(session: ConversationSession, queued: QueuedMessage): Job {
        val conversationId = session.id
        // 新消息开始初始化前就清掉旧回复，初始化失败或任务启动前取消也不能留下旧预览。
        session.replyMessageId.value = null
        session.activeQueuedMessageId = queued.id
        val job = launchGenerationJob(
            conversationId = conversationId,
            keepAliveInBackground = queued.answer,
        ) {
            try {
                ensureInitialized(session)
                finishInterruptedPendingTools(session)

                val assistant = settingsStore.awaitLoaded().getStoredAssistantOf(session.state.value)
                val processedContent = queued.parts.replaceUserRegexes(assistant)

                val previousIds = session.state.value.currentMessages.mapTo(HashSet()) { it.id }
                // 等待中的通知存成用户消息之前的节点：写进回复的话，重新生成时就丢了。
                // 不回复时留在收件箱，这一轮结束后单独开一轮
                val notices = if (queued.answer) session.inbox.takeNotices() else emptyList()
                session.update {
                    it.copy(
                        messageNodes = it.messageNodes +
                            listOfNotNull(notices.takeIf { n -> n.isNotEmpty() }?.toNoticeNode()) +
                            UIMessage(
                                role = MessageRole.USER,
                                parts = processedContent,
                            ).toMessageNode(),
                    )
                }
                session.flush()
                session.submittingMessage = null

                val result = if (queued.answer) runTurn(session) else null

                queued.reply?.completeWith(runCatching {
                    check(result != TurnResult.Failed) {
                        context.getString(
                            if (queued.isWorkshopDream) R.string.memory_dream_generation_failed
                            else R.string.chat_page_voice_generation_failed
                        )
                    }
                    check((result as? TurnResult.Finished)?.reason !is AgentFinishReason.AwaitingApproval) {
                        context.getString(
                            if (queued.isWorkshopDream) R.string.memory_dream_awaiting_approval
                            else R.string.chat_page_voice_tool_approval
                        )
                    }
                    session.state.value.currentMessages
                        .filter { it.id !in previousIds && it.role == MessageRole.ASSISTANT }
                        .joinToString("\n") { it.toText() }
                })
                // Voice owns playback, including when its observer has already left the page.
                // The ordinary autoplay collector must not read a late voice reply again.
                if (queued.reply == null) _generationDoneFlow.emit(conversationId)
            } catch (e: Exception) {
                queued.reply?.completeExceptionally(e)
                e.printStackTrace()
                reportFailure(session, e, R.string.error_title_send_message)
            }
        }
        job.invokeOnCompletion { cause ->
            if (cause != null) queued.reply?.completeExceptionally(cause)
            synchronized(session) {
                if (session.submittingMessage?.id == queued.id) session.submittingMessage = null
                if (session.activeQueuedMessageId == queued.id) session.activeQueuedMessageId = null
            }
        }
        session.setJob(job)
        return job
    }

    /** 只有通知在等时开的一轮：通知存成一个 user 节点，模型的回复是它的下一个节点 */
    private fun sendQueuedNotices(session: ConversationSession): Job {
        val conversationId = session.id
        session.replyMessageId.value = null
        val job = launchGenerationJob(conversationId = conversationId) {
            try {
                // 通知来自已经开始过的会话；会话刚被删除时不能重新创建
                session.initialize(
                    load = { loadConversation(conversationId) },
                    create = { throw NotFoundException("Conversation not found") },
                )
                // 加载前不知道是否在等审批；审批后执行完工具，这一轮会自己取走通知
                if (session.state.value.isAwaitingToolApproval) return@launchGenerationJob
                val notices = session.inbox.takeNotices()
                if (notices.isEmpty()) return@launchGenerationJob
                // 存成 user 节点：重新生成和分支都和普通消息一样
                session.update { it.copy(messageNodes = it.messageNodes + notices.toNoticeNode()) }
                session.flush()
                runTurn(session)
                _generationDoneFlow.emit(conversationId)
            } catch (e: NotFoundException) {
                Log.w(TAG, "sendQueuedNotices: conversation $conversationId not found, dropping notices")
                session.inbox.takeNotices()
            } catch (e: Exception) {
                reportFailure(session, e, R.string.error_title_generation)
            }
        }
        session.setJob(job)
        return job
    }

    private fun List<UIMessagePart.Notice>.toNoticeNode() =
        UIMessage(role = MessageRole.USER, parts = this).toMessageNode()

    // 发送、重新生成和审批失败时报告错误并暂停队列，排队的消息等用户处理完再继续
    private fun reportFailure(session: ConversationSession, error: Exception, @StringRes title: Int) {
        if (error is CancellationException) throw error
        session.inbox.pause()
        addError(error, session.id, title = context.getString(title))
    }

    // ---- 重新生成消息 ----

    /** 重新生成用户消息时去掉它之后的节点再回复；重新生成助手消息时在它的节点上新开一个分支 */
    fun regenerateAtMessage(conversationId: Uuid, messageId: Uuid) {
        val session = sessionManager.getOrCreate(conversationId)
        synchronized(session) {
            val previousJob = session.getJob()
            val job = launchGenerationJob(conversationId = conversationId) {
                try {
                    previousJob?.join()
                    session.replyMessageId.value = null
                    ensureInitialized(session)
                    val node = session.state.value.getMessageNodeByMessageId(messageId)
                        ?: return@launchGenerationJob

                    if (node.role == MessageRole.USER) {
                        session.tryUpdate { conversation ->
                            val index = conversation.messageNodes.indexOfFirst { it.id == node.id }
                            // 查找之后这条消息被删掉了
                            if (index == -1) return@tryUpdate null
                            conversation.copy(messageNodes = conversation.messageNodes.take(index + 1))
                        } ?: return@launchGenerationJob
                        session.flush()
                        runTurn(session)
                    } else {
                        runTurn(session, regenerateNodeId = node.id)
                    }

                    _generationDoneFlow.emit(conversationId)
                } catch (e: Exception) {
                    reportFailure(session, e, R.string.error_title_regenerate_message)
                }
            }

            session.setJob(job)
        }
    }

    /** 原地无缝续写末尾助手消息（不产生额外用户气泡，支持截断救场与编辑删尾后重续） */
    fun continueMessage(conversationId: Uuid, messageId: Uuid) {
        val session = sessionManager.getOrCreate(conversationId)
        synchronized(session) {
            val previousJob = session.getJob()
            val job = launchGenerationJob(conversationId = conversationId) {
                try {
                    previousJob?.join()
                    session.replyMessageId.value = null
                    ensureInitialized(session)
                    val conversation = session.state.value
                    val lastNode = conversation.messageNodes.lastOrNull() ?: return@launchGenerationJob
                    if (lastNode.role != MessageRole.ASSISTANT) return@launchGenerationJob
                    val msgIndex = lastNode.messages.indexOfFirst { it.id == messageId }
                    if (msgIndex == -1) return@launchGenerationJob

                    session.update { latest ->
                        val tail = latest.messageNodes.lastOrNull() ?: return@update latest
                        if (tail.id != lastNode.id) return@update latest
                        val updatedMessages = tail.messages.mapIndexed { idx, msg ->
                            if (idx == msgIndex) msg.copy(finishReason = null) else msg
                        }
                        val updatedTail = tail.copy(messages = updatedMessages, selectIndex = msgIndex)
                        latest.copy(
                            messageNodes = latest.messageNodes.dropLast(1) + updatedTail,
                            chatSuggestions = emptyList(),
                        )
                    }
                    session.flush()
                    runTurn(session)
                    _generationDoneFlow.emit(conversationId)
                } catch (e: Exception) {
                    reportFailure(session, e, R.string.error_title_generation)
                }
            }

            session.setJob(job)
        }
    }

    // ---- 处理工具调用审批 ----

    fun handleToolApproval(
        conversationId: Uuid,
        toolCallId: String,
        approved: Boolean,
        reason: String = "",
        answer: String? = null,
    ) {
        val session = sessionManager.getOrCreate(conversationId)
        synchronized(session) {
            val previousJob = session.getJob()

            val hasOtherPendingTools = session.state.value.currentMessages.any { message ->
                message.getTools().any { it.isPending && it.toolCallId != toolCallId }
            }

            val job = launchGenerationJob(
                conversationId = conversationId,
                keepAliveInBackground = !hasOtherPendingTools,
            ) {
                try {
                    afterPreviousGeneration(previousJob) {
                        ensureInitialized(session)
                        val newApprovalState = when {
                            answer != null -> ToolApprovalState.Answered(answer)
                            approved -> ToolApprovalState.Approved
                            else -> ToolApprovalState.Denied(reason)
                        }

                        val updated = session.tryUpdate { it.withToolApproval(toolCallId, newApprovalState) }
                            ?: return@afterPreviousGeneration
                        session.flush()

                        // Only continue generation when all pending tools are handled
                        if (!updated.isAwaitingToolApproval) {
                            runTurn(session)
                        }

                        _generationDoneFlow.emit(conversationId)
                    }
                } catch (e: Exception) {
                    reportFailure(session, e, R.string.error_title_tool_approval)
                }
            }

            session.setJob(job, cancelPrevious = false)
        }
    }

    // ---- 生成回复 ----

    /**
     * 生成一轮回复：请求模型、执行工具，直到模型不再调用工具、有工具需要审批或达到步数上限。
     *
     * 默认接着当前分支的末尾回复；[regenerateNodeId] 不为空时只发送这个节点之前的消息，回复作为它的新分支。
     * 发送的最后一条是助手消息时从它继续（比如审批之后），回复写回那条消息。
     * 开了自动压缩时，工具执行完发现上下文占用达到阈值就在这里压缩，之后的步骤写进检查点后面新的一条回复。
     * 失败时报告错误、暂停消息队列并返回 [TurnResult.Failed]；取消时直接抛出。
     */
    private suspend fun runTurn(session: ConversationSession, regenerateNodeId: Uuid? = null): TurnResult {
        val conversationId = session.id
        // 先清理上一轮状态；确定历史后，仅为真正的续写恢复消息 ID。
        session.replyMessageId.value = null
        // 生成开始前失败时通知只用来取消 Live Update，用不到发送者名称
        var senderName = ""
        var endedEmitted = false
        try {
            val settings = settingsStore.awaitLoaded()
            // 清掉上一轮的建议；没法继续执行的工具调用发给模型会被拒绝，先去掉。
            // 重新生成时只清理要发给模型的节点，被重新生成的节点保持原样，旧回复留作分支
            val conversation = session.update { latest ->
                val untilNode = regenerateNodeId
                    ?.let { nodeId -> latest.messageNodes.indexOfFirst { it.id == nodeId } }
                    ?.takeIf { it != -1 }
                    ?: latest.messageNodes.size
                val cleaned = latest.copy(chatSuggestions = emptyList()).withoutUnresumableToolCalls(untilNode)
                // 等审批期间关掉了自动审批，之前放行但还没执行的调用也要用户确认
                if (isAutoApprovalEnabled()) cleaned else cleaned.revokeAutoApprovals(regenerateNodeId)
            }

            var target = replyTargetOf(conversation, regenerateNodeId)
            // 接着上一条助手消息写时就是它，否则等第一次输出。要在 createContext 之前换掉，
            // 它会挂起也可能失败，期间或失败后不能还指着上一轮的回复
            session.replyMessageId.value = target.continuedMessageId
            // 中途压缩把检查点插在回复之后；重新生成较早的消息时后面还有别的节点，不压缩
            val canCompress = regenerateNodeId == null || conversation.messageNodes.lastOrNull()?.id == regenerateNodeId

            val turn = requestFactory.createContext(settings, conversation, target.history)
            senderName = if (turn.assistant.useAssistantAvatar) {
                turn.assistant.name.ifEmpty { context.getString(R.string.assistant_page_default_assistant) }
            } else {
                turn.model.displayName
            }
            warnIfToolsUnavailable(turn, conversationId)

            var emergencyLimit: Int? = null
            var overflowAttempt = 0
            var finishReason: AgentFinishReason? = null
            // 上一段是压缩后新开的；摘要加系统提示词本身就超过阈值时再压也没用，这一轮不再压缩
            var afterCompression = false
            var compressionUseless = false
            var lastCheckpoint = TimeSource.Monotonic.markNow()
            // 新一轮生成（含重新生成 Roll / 编辑重发）清除上一轮冻结的召回结果，
            // 确保每次 Roll 都能重新执行向量召回与决策精排；同轮多步工具调用期间仍保持冻结以护前缀缓存
            MemoryVectorTailTransformer.clearFrozenRecall(conversationId)
            WorkspaceReminderTransformer.clearFrozenPrompt(conversationId)
            try {
                while (true) {
                    var emittedContent = false
                    var turnRecallTiming: MemoryVectorTailTransformer.TurnRecallTiming? = null
                    MemoryVectorTailTransformer.clearTurnTiming(conversationId)
                    val replyNodeId = target.nodeId
                    val history = target.history
                    val freshReply = afterCompression
                    val (request, hooks) = requestFactory.createAgent(
                        turn = turn,
                        messages = target.history,
                        processingStatus = session.processingStatus,
                        emergencyLimit = emergencyLimit,
                        takePendingParts = session.inbox::takeNotices,
                        pauseAfterTools = pause@{ message ->
                            if (!canCompress || compressionUseless) return@pause false
                            // 同一条回复只试一次，压缩失败后接着它写时不再重试
                            if (message.id == session.autoCompressedReplyId) return@pause false
                            if (!reachesAutoCompressThreshold(turn.model, message.contextTokens())) return@pause false
                            if (freshReply && (message.stepCount ?: 0) <= 1) {
                                compressionUseless = true
                                return@pause false
                            }
                            true
                        },
                        reviewApprovals = { message, calls ->
                            // 接着已有回复写时 history 的最后一条是它的旧版本
                            reviewToolApprovals(session, turn, history.filter { it.id != message.id } + message, calls)
                        },
                    )
                    finishReason = null
                    try {
                        runAgent(request, hooks).flowOn(Dispatchers.IO).collect { event ->
                            when (event) {
                                is AgentEvent.MessageUpdated -> {
                                    // 生成过程中只有网络重试的提示会留着，收到新内容说明重试已经成功
                                    session.processingStatus.value = null
                                    if (turnRecallTiming == null) {
                                        turnRecallTiming = MemoryVectorTailTransformer.consumeTurnTiming(conversationId)
                                    }
                                    val enrichedMessage = turnRecallTiming?.let { timing ->
                                        event.message.copy(
                                            embeddingTimeMs = timing.embeddingTimeMs ?: event.message.embeddingTimeMs,
                                            decisionTimeMs = timing.decisionTimeMs ?: event.message.decisionTimeMs,
                                        )
                                    } ?: event.message
                                    if (enrichedMessage.toText().isNotEmpty() || enrichedMessage.getTools().isNotEmpty()) {
                                        emittedContent = true
                                    }
                                    session.update { it.upsertMessage(replyNodeId, enrichedMessage) }
                                    session.replyMessageId.value = enrichedMessage.id
                                    // 通知等边缘副作用由 ChatNotificationManager 消费；
                                    // tryEmit 不挂起，事件丢失只影响单次通知更新，不能反压生成链
                                    appEventBus.tryEmit(
                                        AppEvent.ChatGenerationUpdate(conversationId, enrichedMessage, senderName)
                                    )
                                    // 平时等这一轮结束才落库，中途进程崩溃或被杀时整轮的操作都没了 (#2377)。
                                    // 工具执行完是完整的一步，只在这里存，不会把生成到一半的内容写进库
                                    if (enrichedMessage.endsWithExecutedTool() &&
                                        lastCheckpoint.elapsedNow() >= TurnCheckpointInterval
                                    ) {
                                        lastCheckpoint = TimeSource.Monotonic.markNow()
                                        saveTurnCheckpoint(session)
                                    }
                                }

                                is AgentEvent.Retrying -> {
                                    logRetry(event.attempt)
                                    session.processingStatus.value = retryStatus(event.attempt)
                                }

                                is AgentEvent.Continuing -> {
                                    Log.i(
                                        TAG,
                                        "runTurn: auto-continuing (${event.attempt}/${event.maxAttempts}, reason=${event.reason})"
                                    )
                                    session.processingStatus.value = context.getString(
                                        R.string.chat_generation_auto_continuing,
                                        event.attempt,
                                        event.maxAttempts,
                                    )
                                }

                                AgentEvent.ReviewingApprovals -> if (isAutoApprovalEnabled()) {
                                    session.processingStatus.value =
                                        context.getString(R.string.chat_page_auto_approval_reviewing)
                                }

                                is AgentEvent.Finished -> {
                                    Log.i(TAG, "runTurn: finished (${event.reason})")
                                    finishReason = event.reason
                                }
                            }
                        }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        if (!emittedContent && overflowAttempt < 3 && isContextLengthError(e)) {
                            overflowAttempt++
                            val baseCount = emergencyLimit
                                ?: turn.assistant.contextMessageLimit.takeIf { it > 0 && it < target.history.size }
                                ?: target.history.size
                            val nextLimit = (baseCount * 65 / 100).coerceAtLeast(4)
                            if (nextLimit < baseCount) {
                                emergencyLimit = nextLimit
                                session.processingStatus.value =
                                    context.getString(R.string.chat_generation_context_trimming, nextLimit)
                                Log.w(TAG, "Context overflow, trimming to $nextLimit messages (attempt $overflowAttempt)", e)
                                continue
                            }
                        }
                        throw e
                    }
                    if (finishReason != AgentFinishReason.Paused) break

                    afterCompression = compressMidTurn(session)
                    WorkspaceReminderTransformer.clearFrozenPrompt(conversationId)
                    emergencyLimit = null
                    overflowAttempt = 0
                    // 压缩成功：检查点在末尾，新开一条回复；失败：接着刚才那条回复写
                    target = replyTargetOf(session.state.value, regenerateNodeId = null)
                    session.replyMessageId.value = target.continuedMessageId
                }
            } finally {
                withContext(NonCancellable) {
                    session.processingStatus.value = null
                    // 可能被取消了，或者意外结束，兜底保存
                    val finished = session.finishGeneration()
                    // 生成结束：取消 Live Update 通知，后台时发送完成通知
                    endedEmitted = true
                    appEventBus.emit(
                        AppEvent.ChatGenerationEnded(
                            conversationId = conversationId,
                            senderName = senderName,
                            contentPreview = finished.currentMessages.lastOrNull()
                                ?.toText()?.take(50)?.trim() ?: "",
                        )
                    )
                }
            }

            val reason = checkNotNull(finishReason)
            // 等待审批时这一轮还没结束，标题、建议和记忆整理等审批之后再做
            if (reason !is AgentFinishReason.AwaitingApproval) {
                sessionManager.launchWithSession(conversationId) { generateTitle(conversationId) }
                sessionManager.launchWithSession(conversationId) { generateSuggestion(conversationId) }
                if (turn.assistant.enableMemory) memoryConsolidationScheduler.onTurnFinished(session.state.value)
            }
            return TurnResult.Finished(reason)
        } catch (e: CancellationException) {
            if (!endedEmitted) {
                endedEmitted = true
                appEventBus.tryEmit(AppEvent.ChatGenerationEnded(conversationId, senderName, null))
            }
            throw e
        } catch (e: InvalidMcpServerNamesException) {
            session.inbox.pause()
            addError(
                error = IllegalStateException(
                    context.getString(R.string.error_mcp_invalid_server_name, e.names.joinToString(", "))
                ),
                conversationId = conversationId,
            )
            return TurnResult.Failed
        } catch (e: Exception) {
            // 兜底取消 Live Update 通知（生成开始前失败时上面的 finally 不会执行）
            if (!endedEmitted) {
                endedEmitted = true
                appEventBus.tryEmit(AppEvent.ChatGenerationEnded(conversationId, senderName, null))
            }
            session.inbox.pause()
            e.printStackTrace()
            addError(e, conversationId, title = context.getString(R.string.error_title_generation))
            Logging.log(TAG, "runTurn: $e")
            Logging.log(TAG, e.stackTraceToString())
            return TurnResult.Failed
        } catch (e: OutOfMemoryError) {
            // 组装请求体时一次性分配上百 MB（多张大图的 base64）会 OOM。它不是 Exception，
            // 不接住就只会落到 AppScope 打日志，界面看不到任何错误 (#2365)。
            // 抛出后那块大分配已随栈展开释放，可以继续运行
            if (!endedEmitted) {
                endedEmitted = true
                appEventBus.tryEmit(AppEvent.ChatGenerationEnded(conversationId, senderName, null))
            }
            session.inbox.pause()
            Log.e(TAG, "runTurn: out of memory", e)
            Logging.log(TAG, "runTurn: $e")
            addError(
                IllegalStateException(
                    "Out of memory while building the request. The conversation likely contains too many " +
                        "or too large images; remove some of them or start a new conversation.",
                    e
                ),
                conversationId,
                title = context.getString(R.string.error_title_generation)
            )
            return TurnResult.Failed
        }
    }

    // 每次都读最新的开关：生成到一半关掉后，后面的工具调用要立刻恢复手动审批
    private fun isAutoApprovalEnabled(): Boolean = settingsStore.settingsFlow.value.enableToolAutoApproval

    /** 自动审批开启时让快速模型审核工具调用，审核失败时报告错误，全部留给用户审批 */
    private suspend fun reviewToolApprovals(
        session: ConversationSession,
        turn: ChatTurnContext,
        messages: List<UIMessage>,
        calls: List<UIMessagePart.Tool>,
    ): Map<String, ApprovalReview> {
        if (!isAutoApprovalEnabled()) return emptyMap()
        return try {
            val reviews = toolApprovalReviewer.review(turn, messages, calls)
            // 审核期间可能刚被关掉
            if (isAutoApprovalEnabled()) reviews else emptyMap()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Failed to review tool approvals for ${session.id}", e)
            addError(
                error = e,
                conversationId = session.id,
                title = context.getString(R.string.error_title_auto_approval),
                solution = ChatErrorSolution.CheckFastModelSettings,
            )
            emptyMap()
        }
    }

    // 中途落库只是多一层保险，失败了不影响这一轮继续，结束时还会再存一次
    private suspend fun saveTurnCheckpoint(session: ConversationSession) {
        try {
            session.flush()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Failed to save turn checkpoint for ${session.id}", e)
        }
    }

    // 模型不支持工具调用时，搜索和 MCP 工具都不会生效，提醒一下
    private fun warnIfToolsUnavailable(turn: ChatTurnContext, conversationId: Uuid) {
        if (ModelAbility.TOOL in turn.model.abilities) return
        if (shouldUseExternalWebSearch(turn.assistant, turn.model) ||
            mcpManager.getAllAvailableTools(turn.assistant).isNotEmpty()
        ) {
            addError(
                IllegalStateException(context.getString(R.string.tools_warning)),
                conversationId,
                title = context.getString(R.string.error_title_tool_unavailable)
            )
        }
    }

    private fun isContextLengthError(error: Throwable): Boolean {
        var cur: Throwable? = error
        val needles = listOf(
            "maximum context length",
            "context_length_exceeded",
            "too many tokens",
            "token limit",
            "exceeds the maximum",
            "context window",
        )
        var depth = 0
        while (cur != null && depth < 5) {
            val msg = cur.message?.lowercase().orEmpty()
            if (needles.any { it in msg }) return true
            cur = cur.cause
            depth++
        }
        return false
    }

    private fun logRetry(attempt: RetryAttempt) {
        Log.w(
            TAG,
            "Provider request failed, retrying in ${attempt.delay} (${attempt.retry}/${attempt.maxRetries})",
            attempt.cause,
        )
    }

    private fun retryStatus(attempt: RetryAttempt): String {
        val cause = attempt.cause
        if (cause is EmptyResponseRetryException || cause?.message == "empty_response") {
            return context.getString(R.string.chat_generation_empty_response_retrying)
        }
        val reason = when {
            cause.isAdmissionTimeout() -> R.string.chat_generation_provider_busy
            cause is UnknownHostException -> R.string.chat_generation_network_unknown_host
            cause is SocketTimeoutException -> R.string.chat_generation_network_timeout
            cause is ConnectException || cause is NoRouteToHostException -> R.string.chat_generation_network_unreachable
            else -> R.string.chat_generation_network_disconnected
        }
        return context.getString(
            R.string.chat_generation_network_retrying,
            context.getString(reason),
            attempt.retry,
            attempt.maxRetries,
        )
    }

    private suspend fun finishInterruptedPendingTools(session: ConversationSession) {
        session.tryUpdate { it.cancelInterruptedTools() }
        session.flush()
    }

    // ---- 生成标题 ----

    suspend fun generateTitle(
        conversationId: Uuid,
        force: Boolean = false
    ): Unit = withContext(Dispatchers.IO) {
        withLoadedSession<Unit>(conversationId) { session ->
            val incarnation = session.incarnation
            val conversation = session.state.value
            if (!force && conversation.title.isNotBlank()) return@withLoadedSession

            val settings = settingsStore.awaitLoaded()
            // 关掉自动生成后只跳过对话结束时的自动调用，手动重新生成照常执行
            if (!force && !settings.enableAutoTitle) return@withLoadedSession

            runCatching {
                val title = metaGenerator.generateTitle(settings, conversation)
                // 只写标题这一列：这时可能已经在生成下一轮，不能把还没生成完的内容一起落库。
                // 生成期间会话被删除的话不写入
                session.updateMetadata(
                    transform = { it.copy(title = title) },
                    persist = { conversationRepo.updateTitle(conversationId, title) },
                    expectedIncarnation = incarnation,
                )
            }.onFailure {
                it.printStackTrace()
                addError(
                    error = it,
                    conversationId = conversationId,
                    title = context.getString(R.string.error_title_generate_title),
                    solution = ChatErrorSolution.CheckFastModelSettings,
                )
            }
        }
    }

    // ---- 生成建议 ----

    private suspend fun generateSuggestion(conversationId: Uuid): Unit = withContext(Dispatchers.IO) {
        sessionManager.withSession<Unit>(conversationId) { session ->
            runCatching {
                val settings = settingsStore.awaitLoaded()
                if (!settings.enableSuggestion) return@runCatching

                // 上一轮的建议在这一轮开始时已经清掉了
                ensureInitialized(session)
                val incarnation = session.incarnation
                val suggestions = metaGenerator.generateSuggestions(settings, session.state.value)
                    ?: return@runCatching

                // 只写建议这一列，理由同标题
                session.updateMetadata(
                    transform = { it.copy(chatSuggestions = suggestions) },
                    persist = { conversationRepo.updateChatSuggestions(conversationId, suggestions) },
                    expectedIncarnation = incarnation,
                )
            }.onFailure {
                it.printStackTrace()
            }
        }
    }

    // ---- 压缩对话历史 ----

    /**
     * 开始把上一个检查点之后的消息压缩成摘要检查点，不等它完成。
     *
     * 压缩和生成一样在会话的任务槽里跑：聊天页显示压缩中，切换对话、离开页面都不影响，停止生成可以取消；
     * 失败报告到这个对话的错误里。返回失败只表示没能开始，比如正在生成。
     *
     * [keepRecentMessages] 为 0 时压缩全部消息，请求和上一轮对话前缀一致，缓存命中最好；
     * 大于 0 时最近的这些消息不参与压缩、留在检查点之后，对话已经超出模型上下文、整段发不出去时用来缩小压缩请求。
     */
    suspend fun compressConversation(
        conversationId: Uuid,
        additionalPrompt: String,
        keepRecentMessages: Int = 0,
    ): Result<Unit> = runCatching {
        withLoadedSession(conversationId) { session ->
            synchronized(session) {
                // 生成中的回复还没写完，压缩不到它，检查点也不能插到它前面。
                // 等审批时允许压缩：保留区可以把待审批的工具留在检查点之后
                check(session.getJob() == null) { context.getString(R.string.chat_page_compress_blocked_generating) }
                launchCompressionJob(
                    session = session,
                    additionalPrompt = additionalPrompt,
                    keepRecentMessages = keepRecentMessages,
                    clearSuggestions = true,
                ) { result ->
                    // 停止生成取消的不算失败，addError 会忽略
                    result.onFailure { e ->
                        addError(
                            error = e,
                            conversationId = session.id,
                            title = context.getString(R.string.error_title_compress_conversation),
                            autoDismiss = false,
                        )
                    }
                }
            }
        }
    }

    /**
     * 回复结束后上下文占用达到设置的比例时开一个任务自动压缩，返回这个任务；不需要压缩时返回 null。
     * 上一轮失败或被停止时队列是暂停的，这时不压缩，等用户恢复队列、下一轮结束后再看。
     */
    private fun launchAutoCompressIfNeeded(session: ConversationSession): Job? {
        synchronized(session) {
            val settings = settingsStore.settingsFlow.value
            if (!settings.enableAutoCompress || !session.isInitialized) return null
            if (!session.canStartNextTurn || session.inbox.state.value.paused) return null
            val conversation = session.state.value
            val reply = conversation.currentMessages.lastOrNull { it.role == MessageRole.ASSISTANT } ?: return null
            if (reply.id == session.autoCompressedReplyId) return null
            // 已经压缩过的话检查点在回复之后，这里取到的是 null
            val model = settings.getChatModelOf(conversation) ?: return null
            if (!reachesAutoCompressThreshold(model, conversation.lastContextTokens())) return null

            session.autoCompressedReplyId = reply.id
            return launchCompressionJob(
                session = session,
                additionalPrompt = "",
                keepRecentMessages = 0,
                // 建议是这一轮刚生成的，自动压缩不清掉
                clearSuggestions = false,
            ) { result ->
                result.onFailure { e ->
                    Log.w(TAG, "Auto compression failed", e)
                    // 这一轮的回复已经完成，压缩失败不暂停队列；取消时 addError 会忽略
                    addError(
                        error = e,
                        conversationId = session.id,
                        title = context.getString(R.string.error_title_auto_compress),
                        autoDismiss = false,
                    )
                }
            }
        }
    }

    /**
     * 开一个压缩任务占住任务槽，调用方须持有会话锁并确认槽是空的。
     *
     * 和生成共用任务槽：期间界面显示加载中，新消息照常排队、压缩完再发，停止生成能取消它，
     * 重新生成会取消它，审批会排在它后面。[onResult] 恰好调用一次，取消时收到 CancellationException。
     * 失败只交给 [onResult]，任务本身正常结束，免得被当成生成失败暂停收件箱。
     */
    private fun launchCompressionJob(
        session: ConversationSession,
        additionalPrompt: String,
        keepRecentMessages: Int,
        clearSuggestions: Boolean,
        onResult: (Result<Unit>) -> Unit,
    ): Job {
        // 成功回调之后、任务结束之前被取消的话完成回调还会再报一次取消，只认第一次
        val delivered = AtomicBoolean(false)
        val deliver = { result: Result<Unit> -> if (delivered.compareAndSet(false, true)) onResult(result) }
        val job = launchGenerationJob(conversationId = session.id, activity = SessionActivity.Compressing) {
            session.processingStatus.value = context.getString(R.string.chat_page_compressing)
            try {
                insertCompressionCheckpoint(session, additionalPrompt, keepRecentMessages, clearSuggestions)
                deliver(Result.success(Unit))
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                deliver(Result.failure(e))
            } finally {
                session.processingStatus.value = null
            }
        }
        // 包括任务还没进入函数体就被取消的情况
        job.invokeOnCompletion { cause -> if (cause != null) deliver(Result.failure(cause)) }
        session.setJob(job, activity = SessionActivity.Compressing)
        return job
    }

    private fun reachesAutoCompressThreshold(model: Model, contextTokens: Int?): Boolean {
        val settings = settingsStore.settingsFlow.value
        if (!settings.enableAutoCompress || contextTokens == null || model.contextLength <= 0) return false
        return contextTokens >= model.contextLength * settings.autoCompressThreshold
    }

    /**
     * 一轮回复的中途压缩上下文：这时回复里的工具都已经执行完，把到它为止的全部消息压成检查点。
     * 在生成任务里直接做，任务槽和前台服务一直占着，停止生成同样能取消。
     *
     * @return 是否压缩成功；失败时报告错误，这一轮照常继续
     */
    private suspend fun compressMidTurn(session: ConversationSession): Boolean {
        val reply = session.state.value.currentMessages.lastOrNull { it.role == MessageRole.ASSISTANT }
        session.autoCompressedReplyId = reply?.id
        // 压缩前把已经生成的内容存下来
        session.finishGeneration()
        session.setActivity(SessionActivity.Compressing)
        session.processingStatus.value = context.getString(R.string.chat_page_compressing)
        return try {
            insertCompressionCheckpoint(
                session = session,
                additionalPrompt = "",
                keepRecentMessages = 0,
                clearSuggestions = false,
                midTurn = true,
            )
            true
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            Log.w(TAG, "Mid-turn compression failed", e)
            addError(
                error = e,
                conversationId = session.id,
                title = context.getString(R.string.error_title_auto_compress),
                autoDismiss = false,
            )
            false
        } finally {
            session.processingStatus.value = null
            // 被取消时任务槽可能已经换成别的任务，不能改它的状态
            if (currentCoroutineContext().isActive) session.setActivity(SessionActivity.Generating)
        }
    }

    /**
     * 把上一个检查点之后、最近 [keepRecentMessages] 条之前的消息压缩成摘要检查点。
     * 只在占着任务槽的任务里调用：期间别的生成开始时会先取消它，提交时不用再检查是否在生成。
     */
    private suspend fun insertCompressionCheckpoint(
        session: ConversationSession,
        additionalPrompt: String,
        keepRecentMessages: Int,
        clearSuggestions: Boolean,
        midTurn: Boolean = false,
    ) {
        // 上次压缩失败的错误不会自动消失，重新压缩时清掉：成功了不该还显示失败，再失败也不会越堆越多
        _errors.update { list -> list.filterNot { !it.autoDismiss && it.conversationId == session.id } }
        val conversation = session.state.value
        val nodes = conversation.messageNodes
        val checkpointIndex = nodes.indexOfLast { it.currentMessage.isContextCheckpoint }
        // 压缩范围是 (checkpointIndex, endIndex)，之后的节点原样保留
        val endIndex = nodes.size - keepRecentMessages.coerceAtLeast(0)
        // 上一个检查点之后没有可压缩的消息
        if (endIndex <= checkpointIndex + 1) {
            throw IllegalStateException(
                context.getString(
                    if (keepRecentMessages > 0) {
                        R.string.chat_page_compress_not_enough_messages
                    } else {
                        R.string.chat_page_compress_nothing_to_compress
                    }
                )
            )
        }
        // 未完成的工具调用没有结果，请求会被服务端拒绝；压到检查点之前也再不会执行。
        // 保留区里的不发给压缩请求，压缩后照常留在检查点之后，不用检查
        check(nodes.subList(checkpointIndex + 1, endIndex).none { node ->
            node.currentMessage.getTools().any { it.isPending || it.canResumeExecution }
        }) { context.getString(R.string.chat_page_compress_handle_pending_tools) }

        // 压缩检查点前先打捞记忆与时序关系图谱（失败不阻塞压缩）
        try {
            memoryConsolidator.extractBeforeCompression(
                conversation = conversation,
                messagesToCompress = conversation.currentMessages.take(endIndex),
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Logging.log("ChatService", "Pre-compression memory extraction skipped: $e")
        }

        // 必须和对话用同一个模型、同一套请求组装，才能命中提示词缓存；
        // 历史也传完整的，只传要压缩的那段会让工具列表和对话不一致
        val turn = requestFactory.createContext(
            settings = settingsStore.awaitLoaded(),
            conversation = conversation,
            history = conversation.currentMessages,
        )
        val summary = requestFactory.generateCompressionSummary(
            turn = turn,
            messages = conversation.currentMessages.take(endIndex),
            compressPrompt = buildCompressPrompt(
                additionalPrompt = additionalPrompt,
                locale = Locale.getDefault().displayName,
                midTurn = midTurn,
            ),
            onRetry = { attempt ->
                logRetry(attempt)
                session.processingStatus.value = retryStatus(attempt)
            },
            onReceiving = { session.processingStatus.value = context.getString(R.string.chat_page_compressing) },
        )

        // 原消息原样保留，摘要插在压缩范围的最后一条消息之后。摘要生成期间对话可能已变化，
        // 因此按节点定位插入到最新状态。
        session.update { latest ->
            val updated = latest.insertContextCheckpoint(
                afterNodeId = nodes[endIndex - 1].id,
                summary = summary,
            ) ?: throw IllegalStateException(
                context.getString(R.string.chat_page_compress_conversation_changed)
            )
            if (clearSuggestions) updated.copy(chatSuggestions = emptyList()) else updated
        }
        session.flush()
    }

    // ---- 聊天页配置 ----

    /**
     * 聊天页对助手的修改：会话持有的字段只改当前会话，其余写回助手设置。
     *
     * @param update 接收会话视角下的助手，返回修改后的助手
     */
    suspend fun updateChatAssistant(conversationId: Uuid, update: (Assistant) -> Assistant) {
        withLoadedSession(conversationId) { session ->
            val settings = settingsStore.awaitLoaded()
            val conversation = session.state.value
            val stored = settings.getStoredAssistantOf(conversation)
            val updated = update(settings.getAssistantOf(conversation))
            val assistant = updated.withoutConversationFields(conversation, stored)
            session.updateMetadata(
                transform = { latest ->
                    val target = if (latest.isWorkspaceChat && latest.config == null) {
                        latest.bindConfig(settings)
                    } else {
                        latest
                    }
                    target.withAssistantUpdate(updated, settings)
                },
                persist = conversationRepo::updateConversationConfig,
            )
            if (!conversation.isWorkspaceChat && assistant != stored) {
                settingsStore.update { latest ->
                    latest.copy(assistants = latest.assistants.map { if (it.id == assistant.id) assistant else it })
                }
            }
        }
    }

    /** 切换工作区后台对话使用的白盒预设 `.md` 路径 */
    suspend fun updateWorkspacePreset(conversationId: Uuid, presetPath: String?) {
        withLoadedSession(conversationId) { session ->
            val settings = settingsStore.awaitLoaded()
            session.updateMetadata(
                transform = { latest ->
                    val bound = latest.bindConfig(settings)
                    bound.copy(
                        config = bound.config?.copy(workspacePreset = presetPath?.takeIf { it.isNotBlank() })
                    )
                },
                persist = conversationRepo::updateConversationConfig,
            )
        }
    }

    /**
     * 切换搜索方式，传 null 的一项保持不变。
     * 模型内置搜索在会话开始前是模型自身的开关，开始后固定在会话上。
     */
    suspend fun updateChatSearch(
        conversationId: Uuid,
        enableWebSearch: Boolean? = null,
        builtInSearch: Boolean? = null,
    ) {
        withLoadedSession(conversationId) { session ->
            val conversation = session.state.value
            if (conversation.config != null || conversation.isWorkspaceChat) {
                val settings = settingsStore.awaitLoaded()
                session.updateMetadata(
                    transform = { latest ->
                        val target = if (latest.config == null) latest.bindConfig(settings) else latest
                        target.copy(
                            config = target.config?.let { config ->
                                config.copy(
                                    enableWebSearch = enableWebSearch ?: config.enableWebSearch,
                                    builtInSearch = builtInSearch ?: config.builtInSearch,
                                )
                            }
                        )
                    },
                    persist = conversationRepo::updateConversationConfig,
                )
                return@withLoadedSession
            }
            settingsStore.update { settings ->
                val assistant = settings.getAssistantOf(conversation)
                val model = settings.getChatModelOf(conversation)
                settings.copy(
                    assistants = if (enableWebSearch == null) {
                        settings.assistants
                    } else {
                        settings.assistants.map {
                            if (it.id == assistant.id) it.copy(enableWebSearch = enableWebSearch) else it
                        }
                    },
                    providers = if (builtInSearch == null || model == null) {
                        settings.providers
                    } else {
                        settings.providers.map { provider ->
                            provider.editModel(
                                model.copy(
                                    tools = if (builtInSearch) {
                                        model.tools + BuiltInTools.Search
                                    } else {
                                        model.tools - BuiltInTools.Search
                                    }
                                )
                            )
                        }
                    },
                )
            }
        }
    }

    // 工作目录和配置一起按列落库；还没落过库的新会话先留在内存里，发出第一条消息时一起写入
    suspend fun updateWorkspaceCwd(conversationId: Uuid, workspaceCwd: String?) {
        withLoadedSession(conversationId) { session ->
            session.updateMetadata(
                transform = { it.copy(workspaceCwd = workspaceCwd) },
                persist = conversationRepo::updateConversationConfig,
            )
        }
    }

    suspend fun updateConversationSystemPrompt(conversationId: Uuid, systemPrompt: String?) {
        updateColumn(
            conversationId = conversationId,
            transform = { it.copy(customSystemPrompt = systemPrompt) },
            persist = { conversationRepo.updateCustomSystemPrompt(conversationId, systemPrompt) },
        )
    }

    suspend fun updateTitle(conversationId: Uuid, title: String) {
        updateColumn(
            conversationId = conversationId,
            transform = { it.copy(title = title) },
            persist = { conversationRepo.updateTitle(conversationId, title) },
        )
    }

    /**
     * 用户在聊天页改的单列字段：已落库的会话只写这一列，生成中也不会顺带写入还没生成完的回复；
     * 还没落过库的新会话整份落库，留下记录（没有内容的新会话仍然不写）。
     */
    private suspend fun updateColumn(
        conversationId: Uuid,
        transform: (Conversation) -> Conversation,
        persist: suspend () -> Unit,
    ) {
        withLoadedSession(conversationId) { session ->
            session.updateMetadata(transform, persist = { persist() })
            if (!session.existsInDatabase) session.flush()
        }
    }

    // ---- 会话元数据 ----

    private suspend fun updateConversationMetadata(
        conversationId: Uuid,
        transform: (Conversation) -> Conversation,
        persist: suspend (Conversation) -> Unit,
    ) {
        withLoadedSession(conversationId, createIfMissing = false) { session ->
            session.updateMetadata(transform, persist)
        }
    }

    suspend fun toggleConversationPinned(conversationId: Uuid) {
        updateConversationMetadata(
            conversationId = conversationId,
            transform = { it.copy(isPinned = !it.isPinned) },
            persist = { conversationRepo.updatePinStatus(conversationId, it.isPinned) },
        )
    }

    suspend fun moveConversationToAssistant(conversationId: Uuid, assistantId: Uuid) {
        updateConversationMetadata(
            conversationId = conversationId,
            // 文件夹属于助手，移动后清除原助手的文件夹归属。
            transform = { it.copy(assistantId = assistantId, folderId = null) },
            persist = { conversationRepo.updateConversationAssistant(conversationId, it.assistantId) },
        )
    }

    /**
     * 移动会话到文件夹（folderId 为 null 表示移出到未归类）。
     * 有 session 的会话先改内存，免得之后整份落库时写回旧的文件夹；没有的只改这一列，不必加载整个会话。
     */
    suspend fun moveConversationToFolder(conversationId: Uuid, folderId: Uuid?) {
        if (sessionManager.get(conversationId) == null) {
            conversationRepo.updateConversationFolderId(conversationId, folderId)
            // 写库期间页面可能刚好打开了这个会话，加载时读到的可能是旧值，再同步一次内存
            if (sessionManager.get(conversationId) == null) return
        }
        updateConversationMetadata(
            conversationId = conversationId,
            transform = { it.copy(folderId = folderId) },
            persist = { conversationRepo.updateConversationFolderId(conversationId, folderId) },
        )
    }

    /**
     * 还没开始的新会话跟随抽屉里选中的文件夹，首次落库时归入；已经落库的会话不受影响，移动走 [moveConversationToFolder]。
     */
    suspend fun updateDraftConversationFolder(conversationId: Uuid, folderId: Uuid?) {
        val folder = folderId?.let { folderRepository.getFolderById(it) }
        withLoadedSession(conversationId) { session ->
            session.updateDraft { latest ->
                if (latest.isWorkspaceChat) return@updateDraft latest
                // 文件夹属于助手：已被删除或不属于会话的助手时不归入
                val target = folder?.takeIf { it.assistantId == latest.assistantId }?.id
                if (latest.folderId == target) latest else latest.copy(folderId = target)
            }
        }
    }

    /**
     * 文件夹内是否存在正在生成回复的会话。
     * 仅活跃 session 可能在生成；内存态 folderId 为权威（移动会先同步内存态）。
     */
    fun hasGeneratingConversationInFolder(folderId: Uuid): Boolean {
        return sessionManager.snapshot().any { it.isGenerating && it.state.value.folderId == folderId }
    }

    /**
     * 删除文件夹（folder_id 归属会被清空，会话本身保留）。
     * 已加载的会话先改内存再删库，之后落库不会写回已删除的文件夹。
     */
    suspend fun deleteFolder(folderId: Uuid) {
        sessionManager.snapshot()
            .filter { it.isInitialized && it.state.value.folderId == folderId }
            .forEach { session ->
                // 这一列由下面删文件夹时统一清空，这里只改内存，不让会话因此变成有未落库的修改
                session.updateMetadata(
                    transform = { if (it.folderId == folderId) it.copy(folderId = null) else it },
                    persist = {},
                )
            }
        folderRepository.deleteFolder(folderId)
    }

    // ---- 删除会话 ----

    /**
     * 删除会话：停掉生成后在会话的写锁内删库，内存换成一个还没落过库的新会话。
     * 还停在这个会话上的页面看到的是空会话，之后再发消息会新建记录，不会写回已删除的那条。
     */
    suspend fun deleteConversation(conversationId: Uuid) {
        val session = sessionManager.getOrCreate(conversationId)
        discardQueuedMessages(session)
        val orphanedUndoUrls = drainUndoRetentionsForConversation(conversationId)
        val loadedState = session.takeIf { it.isInitialized }?.state?.value
        val persistedState = if (loadedState == null) conversationRepo.getConversationById(conversationId) else null
        val existingWorkspaceId = (loadedState ?: persistedState)?.workspaceId
        val existingWorkspacePreset = (loadedState ?: persistedState)?.config?.workspacePreset
        session.replace(
            newConversation(
                conversationId = conversationId,
                workspaceId = existingWorkspaceId,
                workspacePreset = existingWorkspacePreset,
            ),
            existsInDatabase = false,
        ) { previous ->
            conversationRepo.getConversationById(conversationId)?.let { conversationRepo.deleteConversation(it) }
            // 数据库那份不知道只在内存里出现过的附件
            previous?.let { filesManager.deleteChatFiles(it.files) }
        }
        if (orphanedUndoUrls.isNotEmpty()) {
            appScope.launch(Dispatchers.IO) { deleteGloballyUnreferencedFiles(orphanedUndoUrls) }
        }
        sessionManager.removeIfIdle(session)
        draftStore.discard(conversationId)
        _conversationDeletedFlow.emit(conversationId)
        // 后台命令随会话一起终止, 撤销删除也不会恢复; 终止要等宽限期, 不阻塞删除
        appScope.launch { backgroundShellManager.killConversation(conversationId) }
    }

    suspend fun deleteConversationsOfAssistant(assistantId: Uuid) {
        val persisted = conversationRepo.getConversationsOfAssistant(assistantId).first().map { it.id }
        val loaded = sessionManager.snapshot()
            .filter {
                it.isInitialized &&
                    !it.state.value.isWorkspaceChat &&
                    it.state.value.assistantId == assistantId
            }
            .map { it.id }
        (persisted + loaded).distinct().forEach { deleteConversation(it) }
    }

    suspend fun deleteConversationsOfWorkspace(workspaceId: String) {
        val persisted = conversationRepo.getConversationsOfWorkspace(workspaceId).first().map { it.id }
        val loaded = sessionManager.snapshot()
            .filter { it.isInitialized && it.state.value.workspaceId == workspaceId }
            .map { it.id }
        (persisted + loaded).distinct().forEach { deleteConversation(it) }
    }

    private fun discardQueuedMessages(session: ConversationSession) {
        session.inbox.pause()
        session.inbox.state.value.messages.forEach { queued ->
            (session.inbox.remove(queued.id) as? QueuedMessage)?.let(::cleanupQueuedAttachments)
        }
        session.inbox.takeNotices()
    }

    // ---- 翻译消息 ----

    fun translateMessage(
        conversationId: Uuid,
        message: UIMessage,
        targetLanguage: Locale
    ) {
        appScope.launch(Dispatchers.IO) {
            sessionManager.withSession<Unit>(conversationId) { session ->
                try {
                    ensureInitialized(session)
                    val settings = settingsStore.awaitLoaded()

                    val messageText = message.parts.filterIsInstance<UIMessagePart.Text>()
                        .joinToString("\n\n") { it.text }
                        .trim()

                    if (messageText.isBlank()) return@withSession

                    val loadingText = context.getString(R.string.translating)
                    session.update { it.withTranslation(message.id, loadingText) }

                    translationHandler.translateText(
                        settings = settings,
                        sourceText = messageText,
                        targetLanguage = targetLanguage
                    ) { translatedText ->
                        session.update { it.withTranslation(message.id, translatedText) }
                    }.collect()

                    session.flush()
                } catch (e: Exception) {
                    if (e is CancellationException) throw e
                    if (session.isInitialized) session.update { it.withTranslation(message.id, null) }
                    addError(e, conversationId, title = context.getString(R.string.error_title_translate_message))
                }
            }
        }
    }

    suspend fun clearTranslationField(conversationId: Uuid, messageId: Uuid) {
        mutate(conversationId) { it.withTranslation(messageId, null) }
    }

    // ---- 消息操作 ----

    suspend fun editMessage(
        conversationId: Uuid,
        messageId: Uuid,
        parts: List<UIMessagePart>
    ) {
        if (parts.isEmptyInputMessage()) return
        val settings = settingsStore.awaitLoaded()

        mutate(conversationId) { conversation ->
            conversation.editMessage(messageId, parts.replaceUserRegexes(settings.getStoredAssistantOf(conversation)))
        }
    }

    /** [fromLastCheckpoint] 为 true 时不带最近一次压缩之前的消息，见 [fork] */
    suspend fun forkConversationAtMessage(
        conversationId: Uuid,
        messageId: Uuid,
        fromLastCheckpoint: Boolean = false,
    ): Conversation {
        val source = withLoadedSession(conversationId) { it.state.value }
        val existingTitles = conversationRepo.getTitlesOfAssistant(source.assistantId)
        val fork = source.fork(messageId, existingTitles, fromLastCheckpoint, copyFile = ::copyChatFile)
            ?: throw NotFoundException("Message not found")
        // 新会话直接落库，打开时再从数据库加载
        val forkConversation = sanitizeBase64Images(
            conversationStore.prepareWrite()(fork),
            syncSession = false,
        )
        conversationRepo.insertConversation(forkConversation)
        if (!forkConversation.isWorkspaceChat) {
            memoryConsolidationScheduler.onConversationForked(forkConversation)
        }
        return forkConversation
    }

    private fun copyChatFile(url: String): String =
        filesManager.createChatFilesByContents(listOf(url.toUri())).firstOrNull()?.toString() ?: url

    suspend fun selectMessageNode(
        conversationId: Uuid,
        nodeId: Uuid,
        selectIndex: Int
    ) {
        mutate(conversationId) { conversation ->
            val targetNode = conversation.messageNodes.firstOrNull { it.id == nodeId }
                ?: throw NotFoundException("Message node not found")
            if (selectIndex !in targetNode.messages.indices) {
                throw BadRequestException("Invalid selectIndex")
            }
            if (targetNode.selectIndex == selectIndex) return@mutate conversation
            conversation.selectBranch(nodeId, selectIndex)
        }
    }

    // 收藏记录在单独的表里，节点上的标记只用于显示，不需要落库
    suspend fun setNodeFavorite(conversationId: Uuid, nodeId: Uuid, favorite: Boolean) {
        val session = sessionManager.get(conversationId)?.takeIf { it.isInitialized } ?: return
        session.updateMetadata(transform = { it.withNodeFavorite(nodeId, favorite) }, persist = {})
    }

    suspend fun deleteMessage(
        conversationId: Uuid,
        messageId: Uuid,
        failIfMissing: Boolean = true,
    ) {
        mutate(conversationId) { conversation ->
            conversation.deleteMessage(messageId)
                ?: if (failIfMissing) throw NotFoundException("Message not found") else conversation
        }
    }

    suspend fun deleteMessage(
        conversationId: Uuid,
        message: UIMessage,
    ) {
        deleteMessage(conversationId, message.id, failIfMissing = false)
    }

    suspend fun deleteMessageWithSnapshot(
        conversationId: Uuid,
        message: UIMessage,
    ): List<MessageNode>? {
        var snapshot: List<MessageNode>? = null
        val retention = registerUndoRetention(conversationId, message.parts.localFileUrls())
        try {
            mutate(conversationId) { conversation ->
                conversation.getMessageNodeByMessageId(message.id)
                    ?.messages
                    ?.firstOrNull { it.id == message.id }
                    ?.parts
                    ?.localFileUrls()
                    ?.let { addUrlsToUndoRetention(retention, it) }
                val updated = conversation.deleteMessage(message.id)
                if (updated != null) {
                    snapshot = conversation.messageNodes
                    updated
                } else {
                    conversation
                }
            }
        } catch (e: Throwable) {
            cancelUndoRetention(retention.id)
            throw e
        }
        val hasRetainedUrls = synchronized(undoRetentionLock) { retention.fileUrls.isNotEmpty() }
        if (snapshot != null && hasRetainedUrls) {
            scheduleUndoRetentionCleanup(retention)
        } else {
            cancelUndoRetention(retention.id)
        }
        return snapshot
    }

    suspend fun restoreConversationNodes(
        conversationId: Uuid,
        nodes: List<MessageNode>,
    ) {
        val restoredUrls = nodes
            .flatMap { node -> node.messages.flatMap { it.parts } }
            .localFileUrls()
        mutate(conversationId) { conversation ->
            conversation.copy(messageNodes = nodes)
        }
        releaseUndoRetentions(conversationId, restoredUrls)
    }

    suspend fun appendProactiveAssistantMessage(
        conversationId: Uuid,
        message: UIMessage,
    ) {
        mutate(conversationId) { conversation ->
            conversation.copy(messageNodes = conversation.messageNodes + MessageNode.of(message))
        }
    }

    // 停止当前会话生成任务（不清理会话缓存）
    suspend fun stopGeneration(conversationId: Uuid) {
        val session = sessionManager.get(conversationId) ?: return
        val jobs = synchronized(session) {
            session.inbox.pause()
            session.cancelJobs()
        }
        if (jobs.isEmpty()) return
        jobs.forEach { it.join() }
        if (session.isInitialized) finishInterruptedPendingTools(session)
    }
}

// 一批工具按顺序执行，最后一个有了结果就是都执行完了；模型开始回复后末尾是新内容，不再成立
private fun UIMessage.endsWithExecutedTool(): Boolean =
    (parts.lastOrNull() as? UIMessagePart.Tool)?.isExecuted == true
