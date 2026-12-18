package me.rerere.rikkahub.ui.pages.chat

import android.app.Application
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.paging.PagingData
import androidx.paging.cachedIn
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import me.rerere.rikkahub.data.ai.MemoryConsolidationScheduler
import me.rerere.rikkahub.data.ai.MemoryConsolidationStatus
import me.rerere.rikkahub.data.ai.workspace.WorkspaceRpDataExporter
import me.rerere.rikkahub.data.datastore.ConversationSortOrder
import me.rerere.rikkahub.data.datastore.SettingsStore
import me.rerere.rikkahub.data.datastore.getCurrentAssistant
import me.rerere.rikkahub.data.db.entity.WorkspaceEntity
import me.rerere.rikkahub.data.model.Conversation
import me.rerere.rikkahub.data.model.Folder
import me.rerere.rikkahub.data.repository.ConversationRepository
import me.rerere.rikkahub.data.repository.FolderRepository
import me.rerere.rikkahub.data.repository.WorkspaceDefaults
import me.rerere.rikkahub.data.repository.WorkspaceRepository
import me.rerere.rikkahub.data.repository.memoryId
import me.rerere.rikkahub.service.ChatService
import kotlin.uuid.Uuid

class ChatDrawerVM(
    private val context: Application,
    private val settingsStore: SettingsStore,
    private val conversationRepo: ConversationRepository,
    private val folderRepo: FolderRepository,
    private val workspaceRepo: WorkspaceRepository,
    private val rpDataExporter: WorkspaceRpDataExporter,
    private val chatService: ChatService,
    private val memoryConsolidationScheduler: MemoryConsolidationScheduler,
    private val savedStateHandle: SavedStateHandle,
) : ViewModel() {

    private val assistantIdFlow = settingsStore.settingsFlow
        .map { it.assistantId }
        .distinctUntilChanged()

    private val sortOrderFlow = settingsStore.settingsFlow
        .map { it.displaySetting.conversationSortOrder }
        .distinctUntilChanged()

    // 所有工坊/工作区列表（Room Flow，增删改自动刷新）
    val workspaces: StateFlow<List<WorkspaceEntity>> = workspaceRepo.listFlow()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    // 抽屉「工坊」侧当前选中的项目 ID；null 时自动回退到当前角色绑定的工作区或第一个本地工坊
    private val _selectedWorkspaceId = MutableStateFlow<String?>(null)
    val selectedWorkspaceId: StateFlow<String?> = _selectedWorkspaceId.asStateFlow()

    val effectiveWorkspace: StateFlow<WorkspaceEntity?> =
        combine(workspaces, _selectedWorkspaceId, settingsStore.settingsFlow) { list, manualId, settings ->
            if (list.isEmpty()) return@combine null
            val manual = manualId?.let { id -> list.firstOrNull { it.id == id } }
            if (manual != null) return@combine manual
            val boundId = settings.getCurrentAssistant().workspaceId?.toString()
            val bound = boundId?.let { id -> list.firstOrNull { it.id == id } }
            bound ?: list.firstOrNull { !it.isSsh() } ?: list.first()
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    // 当前选中的工坊项目下的专属对话列表（严格按项目隔离，绝不与角色混杂）
    val workspaceConversations: StateFlow<List<Conversation>> = effectiveWorkspace
        .map { it?.id }
        .distinctUntilChanged()
        .flatMapLatest { wsId ->
            if (wsId.isNullOrBlank()) flowOf(emptyList())
            else conversationRepo.getConversationsOfWorkspace(wsId)
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    // 当前选中的文件夹筛选，null 表示「未归类」视图
    private val _selectedFolderId = MutableStateFlow<Uuid?>(null)
    val selectedFolderId: StateFlow<Uuid?> = _selectedFolderId.asStateFlow()

    // 当前助手的文件夹列表（Room Flow，增删改自动刷新）
    val folders: StateFlow<List<Folder>> = assistantIdFlow
        .flatMapLatest { folderRepo.getFoldersOfAssistant(it) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    // 当前助手的记忆整理状态（含正在工坊运行的对话 ID，点击可直接跳入白盒对话围观）
    val memoryDreamStatus: StateFlow<MemoryConsolidationStatus> = settingsStore.settingsFlow
        .map { settings -> settings.getCurrentAssistant().takeIf { it.enableMemory }?.memoryId }
        .distinctUntilChanged()
        .flatMapLatest { memoryId ->
            if (memoryId == null) flowOf(MemoryConsolidationStatus()) else memoryConsolidationScheduler.statusOf(memoryId)
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), MemoryConsolidationStatus())

    // 当前助手的记忆库是否正在整理
    val memoryDreaming: StateFlow<Boolean> = memoryDreamStatus
        .map { it.running }
        .distinctUntilChanged()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), false)

    val conversations: Flow<PagingData<ConversationListItem>> =
        combine(assistantIdFlow, _selectedFolderId, sortOrderFlow) { assistantId, folderId, sortOrder ->
            Triple(assistantId, folderId, sortOrder)
        }
            .flatMapLatest { (assistantId, folderId, sortOrder) ->
                val paging = if (folderId == null) {
                    conversationRepo.getUnfiledConversationsOfAssistantPaging(assistantId, sortOrder)
                } else {
                    conversationRepo.getConversationsOfFolderPaging(folderId, sortOrder)
                }
                paging.map { pagingData ->
                    pagingData.withConversationHeaders(sortOrder) { context.conversationDateLabel(it) }
                }
            }
            .cachedIn(viewModelScope)

    val scrollIndex: Int get() = savedStateHandle["scrollIndex"] ?: 0
    val scrollOffset: Int get() = savedStateHandle["scrollOffset"] ?: 0

    init {
        // 助手切换时重置文件夹筛选，回到「聊天」视图，
        // 避免继续显示上一个助手文件夹内的会话（文件夹是助手内分组）
        viewModelScope.launch {
            assistantIdFlow.collect {
                _selectedFolderId.value = null
            }
        }
    }

    fun saveScrollPosition(index: Int, offset: Int) {
        savedStateHandle["scrollIndex"] = index
        savedStateHandle["scrollOffset"] = offset
    }

    fun selectFolder(folderId: Uuid?) {
        _selectedFolderId.value = folderId
    }

    fun createFolder(name: String) {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) return
        viewModelScope.launch {
            val assistantId = assistantIdFlow.first()
            folderRepo.createFolder(assistantId, trimmed)
        }
    }

    fun renameFolder(folderId: Uuid, name: String) {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) return
        viewModelScope.launch {
            folderRepo.renameFolder(folderId, trimmed)
        }
    }

    /**
     * 删除文件夹。若文件夹内有正在生成回复的会话，拒绝删除并返回 false（UI 层据此提示用户）。
     */
    fun deleteFolder(folderId: Uuid): Boolean {
        if (chatService.hasGeneratingConversationInFolder(folderId)) {
            return false
        }
        viewModelScope.launch {
            // 经 ChatService 删除：会同步清空活跃 session 内存态的 folderId，避免整对象保存写回已删文件夹
            chatService.deleteFolder(folderId)
            if (_selectedFolderId.value == folderId) {
                _selectedFolderId.value = null
            }
        }
        return true
    }

    fun moveConversationToFolder(conversationId: Uuid, folderId: Uuid?) {
        viewModelScope.launch {
            // 经 ChatService 移动：活跃会话会先同步内存态，避免后续整对象保存覆盖 folder_id
            chatService.moveConversationToFolder(conversationId, folderId)
        }
    }

    private var lastCharacterChatId: Uuid? = null
    private var lastWorkshopChatIds: MutableMap<String, Uuid> = mutableMapOf()

    fun rememberCurrentChat(conversation: Conversation, workspaceChatId: String?) {
        if (workspaceChatId != null) {
            lastWorkshopChatIds[workspaceChatId] = conversation.id
        } else {
            lastCharacterChatId = conversation.id
        }
    }

    suspend fun resolveWorkshopJumpTarget(): Pair<String, Uuid> {
        val wsId = ensureTargetWorkspaceId()
        val cached = lastWorkshopChatIds[wsId]
        val existingList = conversationRepo.getConversationsOfWorkspace(wsId).first()
        val targetChatId = when {
            cached != null && existingList.any { it.id == cached } -> cached
            existingList.isNotEmpty() -> existingList.first().id
            else -> Uuid.random()
        }
        return wsId to targetChatId
    }

    suspend fun resolveCharacterJumpTarget(): Uuid {
        val assistantId = assistantIdFlow.first()
        val existingList = conversationRepo.getConversationsOfAssistant(assistantId).first()
        val cached = lastCharacterChatId
        return when {
            cached != null && existingList.any { it.id == cached } -> cached
            existingList.isNotEmpty() -> existingList.first().id
            else -> Uuid.random()
        }
    }

    fun selectWorkspace(workspaceId: String) {
        _selectedWorkspaceId.value = workspaceId
    }

    suspend fun ensureTargetWorkspaceId(): String {
        effectiveWorkspace.value?.id?.let { return it }
        val ws = workspaceRepo.ensureDefaultWorkshop()
        _selectedWorkspaceId.value = ws.id
        return ws.id
    }

    fun createWorkspace(name: String, onCreated: (WorkspaceEntity) -> Unit = {}) {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) return
        viewModelScope.launch {
            try {
                val ws = workspaceRepo.create(trimmed)
                _selectedWorkspaceId.value = ws.id
                onCreated(ws)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
            }
        }
    }

    fun togglePinWorkspaceConversation(conversation: Conversation) {
        viewModelScope.launch {
            try {
                chatService.toggleConversationPinned(conversation.id)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
            }
        }
    }

    fun renameWorkspaceConversation(conversation: Conversation, newTitle: String) {
        val trimmed = newTitle.trim()
        if (trimmed.isEmpty()) return
        viewModelScope.launch {
            try {
                chatService.updateTitle(conversation.id, trimmed)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
            }
        }
    }

    fun deleteWorkspaceConversation(conversation: Conversation): Job = viewModelScope.launch {
        try {
            chatService.deleteConversation(conversation.id)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
        }
    }

    private val _syncingRpData = MutableStateFlow(false)
    val syncingRpData: StateFlow<Boolean> = _syncingRpData.asStateFlow()

    fun syncCurrentWorkspaceRpData(onResult: (String) -> Unit) {
        if (_syncingRpData.value) return
        viewModelScope.launch {
            _syncingRpData.value = true
            try {
                val wsId = ensureTargetWorkspaceId()
                val settings = settingsStore.awaitLoaded()
                val summary = rpDataExporter.sync(wsId, settings)
                val totalConvs = summary.characters.sumOf { it.conversationCount }
                val totalMems = summary.characters.sumOf { it.memoryFileCount }
                val msg = summary.skippedReason
                    ?: "已同步 ${summary.characters.size} 个角色数据（$totalConvs 份对话 / $totalMems 份记忆）"
                onResult(msg)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                onResult("同步失败：${e.message ?: "未知错误"}")
            } finally {
                _syncingRpData.value = false
            }
        }
    }

    fun ensureAgentsFile(workspaceId: String, onReady: () -> Unit) {
        viewModelScope.launch {
            try {
                val existing = try {
                    workspaceRepo.readText(workspaceId, "AGENTS.md")
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    null
                }
                if (existing == null) {
                    workspaceRepo.writeText(workspaceId, "AGENTS.md", WorkspaceDefaults.DEFAULT_AGENTS_MD, overwrite = false)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
            }
            onReady()
        }
    }
}
