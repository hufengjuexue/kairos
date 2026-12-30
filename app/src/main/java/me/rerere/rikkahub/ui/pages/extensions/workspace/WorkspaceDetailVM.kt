package me.rerere.rikkahub.ui.pages.extensions.workspace

import android.content.ContentResolver
import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import android.webkit.MimeTypeMap
import androidx.annotation.StringRes
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.getAndUpdate
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import me.rerere.ai.ui.UIMessagePart
import me.rerere.rikkahub.R
import me.rerere.rikkahub.data.ai.workspace.RpSnapshotManager
import me.rerere.rikkahub.data.ai.workspace.RpSnapshotSummary
import me.rerere.rikkahub.data.ai.workspace.WorkspaceRpDataExporter
import me.rerere.rikkahub.data.ai.workspace.WorkspaceRpScope
import me.rerere.rikkahub.data.datastore.SettingsStore
import me.rerere.rikkahub.data.db.entity.WorkspaceEntity
import me.rerere.rikkahub.data.model.Assistant
import me.rerere.rikkahub.data.model.Conversation
import me.rerere.rikkahub.data.model.WorkspaceStorageMount
import me.rerere.rikkahub.data.repository.ConversationRepository
import me.rerere.rikkahub.data.repository.SandboxApiKeyMissingException
import me.rerere.rikkahub.data.repository.SandboxLockedException
import me.rerere.rikkahub.data.repository.WorkspaceCredentialsException
import me.rerere.rikkahub.data.repository.WorkspaceDefaults
import me.rerere.rikkahub.data.repository.WorkspaceNameTakenException
import me.rerere.rikkahub.data.repository.WorkspacePresetInfo
import me.rerere.rikkahub.data.repository.WorkspaceQuickExample
import me.rerere.rikkahub.data.repository.WorkspaceRepository
import me.rerere.rikkahub.service.BackgroundShellManager
import me.rerere.rikkahub.service.ChatService
import me.rerere.workspace.RootfsInstallProgress
import me.rerere.workspace.RootfsInstallStage
import me.rerere.workspace.WorkspaceCommandResult
import me.rerere.workspace.WorkspaceFileEntry
import me.rerere.workspace.WorkspaceLayout
import me.rerere.workspace.WorkspaceManager
import me.rerere.workspace.WorkspacePathExistsException
import me.rerere.workspace.WorkspaceStorageArea
import me.rerere.workspace.deleteRecursivelyNoFollow
import me.rerere.workspace.sandbox.SandboxAddressException
import me.rerere.workspace.sandbox.SandboxAuthException
import me.rerere.workspace.sandbox.SandboxBusyException
import me.rerere.workspace.sandbox.SandboxLostException
import me.rerere.workspace.sandbox.SandboxRedirectException
import me.rerere.workspace.sandbox.SandboxRequestException
import me.rerere.workspace.sandbox.SandboxStatus
import org.koin.core.context.GlobalContext
import java.io.File
import java.io.InputStream
import kotlin.uuid.Uuid

class WorkspaceDetailVM(
    private val id: String,
    private val repository: WorkspaceRepository,
    private val conversationRepository: ConversationRepository,
    private val settingsStore: SettingsStore,
    private val rpDataExporter: WorkspaceRpDataExporter,
    private val terminalSessionManager: WorkspaceTerminalSessionManager,
    private val backgroundShellManager: BackgroundShellManager,
    private val rpSnapshotManager: RpSnapshotManager? = null,
    private val chatService: ChatService? = null,
) : ViewModel() {
    private fun resolveChatService(): ChatService = chatService ?: GlobalContext.get().get()
    private fun resolveSnapshotManager(): RpSnapshotManager = rpSnapshotManager ?: GlobalContext.get().get()
    private fun resolveWorkspaceManager(): WorkspaceManager? =
        GlobalContext.getOrNull()?.getOrNull<WorkspaceManager>()
    private val _state = MutableStateFlow(WorkspaceDetailState())
    val state = _state.asStateFlow()

    val conversations: StateFlow<List<Conversation>> = conversationRepository
        .getConversationsOfWorkspace(id)
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    val allAssistants: StateFlow<List<Assistant>> = settingsStore.settingsFlow
        .map { it.assistants }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    val boundAssistantIds: StateFlow<Set<Uuid>> = settingsStore.settingsFlow
        .map { settings ->
            settings.assistants
                .filter { it.workspaceId?.toString() == id }
                .map { it.id }
                .toSet()
        }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptySet())

    val rpScope: StateFlow<WorkspaceRpScope> = settingsStore.settingsFlow
        .map { settings -> rpDataExporter.resolveScope(settings, id) }
        .stateIn(
            viewModelScope,
            SharingStarted.Eagerly,
            WorkspaceRpScope(emptyList(), isBoundSubset = false),
        )

    val sharedRootfsProgress: StateFlow<RootfsInstallProgress?> = repository.sharedRootfsProgress

    private val _syncMessage = MutableStateFlow<String?>(null)
    val syncMessage: StateFlow<String?> = _syncMessage.asStateFlow()

    private val _presets = MutableStateFlow<List<WorkspacePresetInfo>>(emptyList())
    val presets: StateFlow<List<WorkspacePresetInfo>> = _presets.asStateFlow()

    private val _scripts = MutableStateFlow<List<WorkspaceFileEntry>>(emptyList())
    val scripts: StateFlow<List<WorkspaceFileEntry>> = _scripts.asStateFlow()

    private val _migratingRootfs = MutableStateFlow(false)
    val migratingRootfs: StateFlow<Boolean> = _migratingRootfs.asStateFlow()

    private val _selectedPresetPath = MutableStateFlow(WorkspaceDefaults.DEFAULT_PRESET_PATH)
    val selectedPresetPath: StateFlow<String> = _selectedPresetPath.asStateFlow()

    private val _snapshots = MutableStateFlow<List<RpSnapshotSummary>>(emptyList())
    val snapshots: StateFlow<List<RpSnapshotSummary>> = _snapshots.asStateFlow()

    private val _loadingSnapshots = MutableStateFlow(false)
    val loadingSnapshots: StateFlow<Boolean> = _loadingSnapshots.asStateFlow()

    private val _restoringSnapshotId = MutableStateFlow<String?>(null)
    val restoringSnapshotId: StateFlow<String?> = _restoringSnapshotId.asStateFlow()

    private val _launchingExampleId = MutableStateFlow<String?>(null)
    val launchingExampleId: StateFlow<String?> = _launchingExampleId.asStateFlow()

    fun selectPreset(relativePath: String) {
        _selectedPresetPath.value = relativePath
    }

    /** 加载快照列表：[scopedOnly] = true 时优先聚焦本项目绑定角色（未绑定时返回全部角色）。 */
    fun loadSnapshots(scopedOnly: Boolean = true) {
        if (_loadingSnapshots.value) return
        viewModelScope.launch {
            _loadingSnapshots.value = true
            try {
                val manager = resolveSnapshotManager()
                val targetIds = if (scopedOnly) boundAssistantIds.value else emptySet()
                val loaded = withContext(Dispatchers.IO) {
                    if (targetIds.isEmpty()) {
                        manager.listSnapshots(assistantId = null)
                    } else {
                        targetIds.flatMap { assistantId -> manager.listSnapshots(assistantId) }
                            .distinctBy { it.id }
                            .sortedByDescending { it.createdAt }
                    }
                }
                _snapshots.value = loaded
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _syncMessage.value = "加载快照失败：${e.message ?: "未知错误"}"
            } finally {
                _loadingSnapshots.value = false
            }
        }
    }

    fun restoreSnapshot(snapshotId: String, onRestored: (RpSnapshotSummary) -> Unit = {}) {
        if (_restoringSnapshotId.value != null) return
        viewModelScope.launch {
            _restoringSnapshotId.value = snapshotId
            try {
                val restored = resolveSnapshotManager().restoreSnapshot(snapshotId)
                _syncMessage.value = "已恢复「${restored.assistantName}」的快照（记忆、图谱与设定已回滚）"
                onRestored(restored)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _syncMessage.value = "恢复快照失败：${e.message ?: "快照可能已损坏或不存在"}"
            } finally {
                _restoringSnapshotId.value = null
            }
        }
    }

    /** 点击开箱实战示例：自动切到推荐预设，新建工坊对话并直接发送渲染好的 prompt，随后跳入对话实时看 Agent 开跑。 */
    fun startQuickExampleConversation(
        example: WorkspaceQuickExample,
        onReady: (conversationId: Uuid, presetPath: String) -> Unit,
    ) {
        if (_launchingExampleId.value != null) return
        _launchingExampleId.value = example.id
        viewModelScope.launch {
            try {
                val targetPreset = if (_presets.value.any { it.relativePath == example.recommendedPresetPath }) {
                    example.recommendedPresetPath
                } else {
                    _selectedPresetPath.value.takeIf { it.isNotBlank() } ?: example.recommendedPresetPath
                }
                _selectedPresetPath.value = targetPreset

                val boundIds = boundAssistantIds.value
                val characterName = allAssistants.value
                    .firstOrNull { it.id in boundIds }
                    ?.name
                    ?.takeIf { it.isNotBlank() }
                    ?: rpScope.value.assistants.firstOrNull()?.name?.takeIf { it.isNotBlank() }
                val prompt = WorkspaceDefaults.renderExamplePrompt(example, characterName)
                val newConvId = Uuid.random()
                val service = resolveChatService()
                service.initializeConversation(
                    conversationId = newConvId,
                    workspaceId = id,
                    workspacePreset = targetPreset,
                )
                service.sendMessage(
                    conversationId = newConvId,
                    content = listOf(UIMessagePart.Text(prompt)),
                    answer = true,
                )
                onReady(newConvId, targetPreset)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _syncMessage.value = "启动示例对话失败：${e.message ?: "未知错误"}"
            } finally {
                _launchingExampleId.value = null
            }
        }
    }

    fun loadPresets() {
        viewModelScope.launch {
            val loaded = runCatching { repository.listPresets(id) }.getOrDefault(emptyList())
            _presets.value = loaded
            if (loaded.isNotEmpty() && loaded.none { it.relativePath == _selectedPresetPath.value }) {
                _selectedPresetPath.value = loaded.first().relativePath
            }
        }
    }

    fun loadScripts() {
        viewModelScope.launch {
            val loaded = runCatching {
                repository.listFiles(
                    id = id,
                    area = WorkspaceStorageArea.FILES,
                    path = "scripts",
                )
            }.getOrDefault(emptyList())
            _scripts.value = loaded
                .filterNot { isHiddenInternalCache(it.path, it.name) }
                .sortedWith(
                    compareBy<WorkspaceFileEntry>(
                        { if (it.isDirectory) 1 else 0 },
                        {
                            when (it.name.lowercase()) {
                                "kairos_rp.py" -> 0
                                "readme.md" -> 2
                                else -> 1
                            }
                        },
                        { it.name.lowercase() },
                    )
                )
        }
    }

    fun createScript(rawName: String, onCreated: (String) -> Unit) {
        val cleaned = rawName.trim()
        if (cleaned.isEmpty()) return
        if (cleaned.contains('/') || cleaned.contains('\\') || cleaned.contains("..")) {
            _syncMessage.value = "脚本文件名不能包含路径分隔符或 .."
            return
        }
        val fileName = if ('.' in cleaned) cleaned else "$cleaned.py"
        val ext = fileName.substringAfterLast('.', "").lowercase()
        val template = when (ext) {
            "py" -> """
                #!/usr/bin/env python3
                '''
                自定义工坊脚本：scripts/$fileName
                已自动注入 PYTHONPATH=/workspace/scripts，可直接 import kairos_rp as rp
                '''
                import kairos_rp as rp


                def main() -> None:
                    chars = rp.characters()
                    print(f"当前可访问角色数：{len(chars)}")


                if __name__ == "__main__":
                    main()
            """.trimIndent() + "\n"
            "sh" -> """
                #!/usr/bin/env bash
                set -euo pipefail

                echo "运行脚本：/workspace/scripts/$fileName"
            """.trimIndent() + "\n"
            else -> ""
        }
        val relativePath = "scripts/$fileName"
        viewModelScope.launch {
            runCatching {
                repository.writeText(id, relativePath, template, overwrite = false)
            }.onSuccess {
                loadScripts()
                refresh()
                onCreated(relativePath)
            }.onFailure { e ->
                _syncMessage.value = "创建脚本失败：${e.message ?: "文件可能已存在"}"
            }
        }
    }

    fun updateBoundAssistants(selectedIds: Set<Uuid>) {
        val wsUuid = runCatching { Uuid.parse(id) }.getOrNull()
        if (wsUuid == null) {
            _settingsError.value = "无效的项目 ID，无法更新关联角色"
            return
        }
        viewModelScope.launch {
            try {
                settingsStore.update { settings ->
                    settings.copy(
                        assistants = settings.assistants.map { assistant ->
                            when {
                                assistant.id in selectedIds -> assistant.copy(workspaceId = wsUuid)
                                assistant.workspaceId == wsUuid -> assistant.copy(workspaceId = null)
                                else -> assistant
                            }
                        }
                    )
                }
                _syncMessage.value = if (selectedIds.isEmpty()) {
                    "已解除显式角色绑定（当前默认互通全部角色）"
                } else {
                    "已更新关联角色（共 ${selectedIds.size} 个）"
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _settingsError.value = e.message ?: "更新关联角色失败"
            }
        }
    }

    fun createCustomPreset(name: String, onCreated: (WorkspacePresetInfo) -> Unit) {
        viewModelScope.launch {
            runCatching { repository.createCustomPreset(id, name) }
                .onSuccess { created ->
                    _selectedPresetPath.value = created.relativePath
                    loadPresets()
                    refresh()
                    onCreated(created)
                }
                .onFailure { e ->
                    _syncMessage.value = "创建预设失败：${e.message ?: "未知错误"}"
                }
        }
    }

    fun dismissSyncMessage() {
        _syncMessage.value = null
    }

    fun refreshAll() {
        loadWorkspace()
        loadPresets()
        loadScripts()
        refresh()
    }

    fun ensureAgentsFile(onReady: () -> Unit) {
        viewModelScope.launch {
            runCatching {
                val existing = runCatching { repository.readText(id, "AGENTS.md") }.getOrNull()
                if (existing == null) {
                    repository.writeText(id, "AGENTS.md", WorkspaceDefaults.DEFAULT_AGENTS_MD, overwrite = false)
                }
            }
            onReady()
        }
    }

    fun deleteConversation(conversation: Conversation) {
        viewModelScope.launch {
            try {
                resolveChatService().deleteConversation(conversation.id)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _syncMessage.value = "删除对话失败：${e.message ?: "未知错误"}"
            }
        }
    }

    fun togglePinConversation(conversation: Conversation) {
        viewModelScope.launch {
            try {
                resolveChatService().toggleConversationPinned(conversation.id)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _syncMessage.value = "更新置顶状态失败：${e.message ?: "未知错误"}"
            }
        }
    }

    fun renameConversation(conversation: Conversation, title: String) {
        val trimmed = title.trim()
        if (trimmed.isEmpty()) return
        viewModelScope.launch {
            try {
                resolveChatService().updateTitle(conversation.id, trimmed)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _syncMessage.value = "重命名失败：${e.message ?: "未知错误"}"
            }
        }
    }

    private var pendingExport: Pair<WorkspaceStorageArea, List<WorkspaceFileEntry>>? = null

    fun prepareBatchExport(entries: List<WorkspaceFileEntry>): Boolean {
        val files = entries.filterNot { it.isDirectory }
        if (pendingExport != null || state.value.exporting || files.isEmpty()) return false
        pendingExport = state.value.area to files
        return true
    }

    fun dismissExportResult() {
        _state.update { it.copy(exportResult = null) }
    }

    fun exportFilesToDirectory(treeUri: Uri?, resolver: ContentResolver) {
        val (area, entries) = pendingExport.also { pendingExport = null } ?: return
        if (treeUri == null) return
        _state.update {
            it.copy(
                exporting = true,
                exportCompleted = 0,
                exportTotal = entries.size,
                exportResult = null
            )
        }
        viewModelScope.launch {
            var succeeded = 0
            val failures = mutableListOf<WorkspaceTransferFailure>()
            try {
                withContext(Dispatchers.IO) {
                    val parent = DocumentsContract.buildDocumentUriUsingTree(
                        treeUri,
                        DocumentsContract.getTreeDocumentId(treeUri)
                    )
                    entries.forEachIndexed { index, entry ->
                        ensureActive()
                        var destination: Uri? = null
                        try {
                            val mime = MimeTypeMap.getSingleton().getMimeTypeFromExtension(
                                entry.name.substringAfterLast('.', "").lowercase()
                            ) ?: "application/octet-stream"
                            val document = DocumentsContract.createDocument(resolver, parent, mime, entry.name)
                                ?: throw WorkspaceUiException(R.string.workspace_detail_create_target_failed)
                            destination = document
                            val output = resolver.openOutputStream(document)
                                ?: throw WorkspaceUiException(R.string.workspace_detail_open_target_failed)
                            output.use { repository.exportFile(id, area, entry.path, it) }
                            succeeded++
                            destination = null
                        } catch (error: CancellationException) {
                            throw error
                        } catch (error: Exception) {
                            failures += WorkspaceTransferFailure(
                                name = entry.name,
                                error = error.toWorkspaceError(R.string.workspace_detail_export_failed),
                            )
                        } finally {
                            // 只清理本次创建但未完整写入的文件。
                            destination?.let { runCatching { DocumentsContract.deleteDocument(resolver, it) } }
                        }
                        _state.update { it.copy(exportCompleted = index + 1) }
                    }
                }
                _state.update {
                    it.copy(exportResult = WorkspaceTransferResult(succeeded, entries.size, failures))
                }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                _state.update { it.copy(error = error.toWorkspaceError(R.string.workspace_detail_export_failed)) }
            } finally {
                _state.update { it.copy(exporting = false) }
            }
        }
    }

    private val _terminalState = MutableStateFlow(WorkspaceTerminalState())
    val terminalState = _terminalState.asStateFlow()

    private val _installProgress = MutableStateFlow<RootfsInstallProgress?>(null)
    val installProgress = _installProgress.asStateFlow()

    private val _installError = MutableStateFlow<String?>(null)
    val installError = _installError.asStateFlow()

    private val _settingsError = MutableStateFlow<String?>(null)
    val settingsError = _settingsError.asStateFlow()

    fun dismissSettingsError() {
        _settingsError.value = null
    }

    init {
        // 终端页也用这个 VM 但不会调用 onResume, 工作区信息必须在这里加载
        loadWorkspace()
        viewModelScope.launch {
            val startsOnAccess = repository.getById(id)?.capabilities()?.startsOnAccess ?: return@launch
            if (!startsOnAccess) refresh()
        }
    }

    private val _sandboxState = MutableStateFlow(SandboxUiState())
    val sandboxState = _sandboxState.asStateFlow()

    /** 页面回到前台时调用: 可能刚在编辑页改过配置, sandbox 也可能已经自动暂停 */
    fun onResume() {
        loadWorkspace()
        loadPresets()
        loadScripts()
        refreshSandboxStatus()
    }

    fun navigateToDirectory(
        area: WorkspaceStorageArea = WorkspaceStorageArea.FILES,
        path: String = "",
    ) {
        val raw = path.trim('/').replace('\\', '/')
        val safePath = if (area == WorkspaceStorageArea.FILES && isHiddenInternalCache(raw, raw.substringAfterLast('/'))) {
            ""
        } else {
            raw
        }
        _state.update {
            it.copy(
                area = area,
                path = safePath,
                entries = emptyList(),
                error = null,
            )
        }
        refresh()
    }

    fun refreshSandboxStatus() = updateSandbox {}

    fun pauseSandbox() = updateSandbox { repository.pauseSandbox(id) }

    fun resetSandbox() = updateSandbox {
        repository.resetSandbox(id)
        state.value.workspace?.let { terminalSessionManager.closeWorkspace(it.root) }
        _state.update { it.copy(path = "", entries = emptyList(), error = null) }
        filesRequested = false
    }

    private fun updateSandbox(action: suspend () -> Unit) {
        if (sandboxState.value.busy) return
        _sandboxState.update { it.copy(busy = true, error = null) }
        viewModelScope.launch {
            try {
                if (repository.getById(id)?.isSandbox() != true) return@launch
                action()
                val status = repository.sandboxStatus(id)
                _sandboxState.update { it.copy(status = status) }
                loadWorkspace()
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                _sandboxState.update { it.copy(error = error.toWorkspaceError(R.string.workspace_detail_load_failed)) }
            } finally {
                _sandboxState.update { it.copy(busy = false) }
            }
        }
    }

    private var filesRequested = false

    /** 列文件会启动沙箱并开始计费, 所以这类工作区等用户打开文件页才加载 */
    fun onFilesTabOpened() {
        if (!filesRequested) refresh()
    }

    fun selectArea(area: WorkspaceStorageArea) {
        _state.update {
            it.copy(
                area = area,
                path = "",
                entries = emptyList(),
                error = null,
            )
        }
        refresh()
    }

    fun open(entry: WorkspaceFileEntry) {
        if (!entry.isDirectory) return
        _state.update { it.copy(path = entry.path, entries = emptyList(), error = null) }
        refresh()
    }

    fun goUp() {
        val path = state.value.path
        if (path.isBlank()) return
        _state.update {
            it.copy(
                path = path.substringBeforeLast('/', missingDelimiterValue = ""),
                entries = emptyList(),
                error = null,
            )
        }
        refresh()
    }

    private var refreshJob: Job? = null

    fun refresh() {
        // 远程工作区列目录要走网络, 快速切换目录时旧请求可能晚到, 只保留最新一次
        filesRequested = true
        val currentArea = state.value.area
        val currentPath = state.value.path
        refreshJob?.cancel()
        refreshJob = viewModelScope.launch {
            _state.update { it.copy(loading = true, error = null) }
            try {
                val entries = repository.listFiles(
                    id = id,
                    area = currentArea,
                    path = currentPath,
                )
                val visibleEntries = if (currentArea == WorkspaceStorageArea.FILES) {
                    entries.filterNot { isHiddenInternalCache(it.path, it.name) }
                } else {
                    entries
                }
                _state.update { it.copy(entries = visibleEntries, loading = false) }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                _state.update {
                    it.copy(
                        entries = emptyList(),
                        loading = false,
                        error = error.toWorkspaceError(R.string.workspace_detail_load_failed),
                    )
                }
            }
        }
    }

    fun delete(entry: WorkspaceFileEntry) {
        viewModelScope.launch {
            runCatching {
                repository.deleteFile(
                    id = id,
                    area = state.value.area,
                    path = entry.path,
                    recursive = entry.isDirectory,
                )
            }.onSuccess {
                refresh()
            }.onFailure { error ->
                _state.update { it.copy(error = error.toWorkspaceError(R.string.workspace_detail_delete_failed)) }
            }
        }
    }

    fun createDirectory(name: String) {
        val area = state.value.area
        val parent = state.value.path
        viewModelScope.launch {
            try {
                repository.createDirectory(
                    id = id,
                    area = area,
                    path = if (parent.isBlank()) name else "$parent/$name",
                )
                refresh()
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                _state.update {
                    it.copy(
                        error = error.toWorkspaceError(R.string.workspace_detail_create_folder_failed)
                    )
                }
            }
        }
    }

    fun dismissImportResult() {
        _state.update { it.copy(importResult = null) }
    }

    /** 逐个导入到当前目录, 单个文件失败不影响其余文件; 有失败时才弹出结果 */
    fun importFiles(uris: List<Uri>, resolver: ContentResolver) {
        if (uris.isEmpty() || state.value.importing) return
        // 导入期间用户可能切到别的目录, 目标以选文件时所在的目录为准
        val area = state.value.area
        val destinationPath = state.value.path
        _state.update {
            it.copy(
                importing = true,
                importCompleted = 0,
                importTotal = uris.size,
                importResult = null,
            )
        }
        viewModelScope.launch {
            val failures = mutableListOf<WorkspaceTransferFailure>()
            try {
                uris.forEachIndexed { index, uri ->
                    var fileName = uri.lastPathSegment ?: "imported_file"
                    try {
                        withContext(Dispatchers.IO) {
                            resolver.queryDisplayName(uri)?.let { fileName = it }
                            val input = resolver.openInputStream(uri)
                                ?: throw WorkspaceUiException(R.string.workspace_detail_open_source_failed)
                            input.use { repository.importFile(id, area, destinationPath, fileName, it) }
                        }
                    } catch (error: CancellationException) {
                        throw error
                    } catch (error: Exception) {
                        failures += WorkspaceTransferFailure(
                            name = fileName,
                            error = error.toWorkspaceError(R.string.workspace_detail_import_failed),
                        )
                    }
                    _state.update { it.copy(importCompleted = index + 1) }
                }
                if (failures.isNotEmpty()) {
                    _state.update {
                        it.copy(
                            importResult = WorkspaceTransferResult(
                                succeeded = uris.size - failures.size,
                                total = uris.size,
                                failures = failures,
                            )
                        )
                    }
                }
                refresh()
            } finally {
                _state.update { it.copy(importing = false) }
            }
        }
    }

    private fun ContentResolver.queryDisplayName(uri: Uri): String? =
        query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
            val nameIndex = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
            if (nameIndex >= 0 && cursor.moveToFirst()) cursor.getString(nameIndex) else null
        }

    fun exportFile(entry: WorkspaceFileEntry, uri: Uri, resolver: ContentResolver) {
        viewModelScope.launch {
            runCatching {
                // 部分 ROM 的 SAF 返回的 Uri 并没有真正创建文件, 打开时会抛 FileNotFoundException
                val outputStream = withContext(Dispatchers.IO) { resolver.openOutputStream(uri) }
                    ?: throw WorkspaceUiException(R.string.workspace_detail_open_target_failed)
                repository.exportFile(
                    id = id,
                    area = state.value.area,
                    path = entry.path,
                    outputStream = outputStream,
                )
            }.onFailure { error ->
                _state.update { it.copy(error = error.toWorkspaceError(R.string.workspace_detail_export_failed)) }
            }
        }
    }

    suspend fun resolveImageFile(
        entry: WorkspaceFileEntry,
        area: WorkspaceStorageArea,
    ): File? = repository.resolveFile(id, area, entry.path)

    /**
     * 把当前区域下的文件导出到 cacheDir 的临时文件, 完成后回调 [onReady].
     * 供分享 / 图片预览 / 交给系统应用打开等复用 (它们都需要一个 FileProvider 可访问的真实 File).
     */
    fun exportToCacheFile(entry: WorkspaceFileEntry, cacheDir: File, onReady: (File) -> Unit) {
        viewModelScope.launch {
            runCatching {
                val dir = File(cacheDir, "workspace_share").apply { mkdirs() }
                val file = File(dir, entry.name)
                file.outputStream().use { output ->
                    repository.exportFile(
                        id = id,
                        area = state.value.area,
                        path = entry.path,
                        outputStream = output,
                    )
                }
                file
            }.onSuccess(onReady).onFailure { error ->
                _state.update { it.copy(error = error.toWorkspaceError(R.string.workspace_detail_export_failed)) }
            }
        }
    }

    fun setShellCompatibilityMode(enabled: Boolean) {
        viewModelScope.launch {
            try {
                repository.setShellCompatibilityMode(id, enabled)
                val workspace = repository.getById(id)
                _state.update { it.copy(workspace = workspace) }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                _settingsError.value = error.message.orEmpty()
            }
        }
    }

    fun setStorageMounts(mounts: List<WorkspaceStorageMount>) {
        viewModelScope.launch {
            try {
                repository.setStorageMounts(id, mounts)
                val workspace = repository.getById(id)
                _state.update { it.copy(workspace = workspace) }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                _settingsError.value = error.message.orEmpty()
            }
        }
    }

    fun setToolApproval(toolName: String, needsApproval: Boolean) {
        viewModelScope.launch {
            val workspace = state.value.workspace ?: return@launch
            repository.setToolApproval(workspace.id, toolName, needsApproval)
            loadWorkspace()
        }
    }

    fun installRootfs(url: String) {
        viewModelScope.launch {
            _installError.value = null
            val workspace = state.value.workspace ?: return@launch
            _installProgress.value = RootfsInstallProgress(stage = RootfsInstallStage.DOWNLOADING)
            try {
                terminalSessionManager.closeWorkspace(workspace.root)
                backgroundShellManager.killWorkspace(workspace.id)
                repository.installRootfs(workspace.id, url) { progress ->
                    _installProgress.value = progress
                }
                loadWorkspace()
                refresh()
            } catch (e: CancellationException) {
                throw e
            } catch (error: Throwable) {
                _installError.value = error.message.orEmpty()
            } finally {
                _installProgress.value = null
            }
        }
    }

    fun migrateToSharedRootfs(context: Context) {
        if (_migratingRootfs.value) return
        val workspace = state.value.workspace ?: return
        val wsManager = resolveWorkspaceManager()
        if (wsManager == null) {
            _installError.value = "未能获取工作区环境管理器，无法迁移"
            return
        }
        viewModelScope.launch {
            _migratingRootfs.value = true
            _installError.value = null
            try {
                terminalSessionManager.closeWorkspace(workspace.root)
                backgroundShellManager.killWorkspace(workspace.id)
                if (!repository.hasSharedRootfs()) {
                    repository.reinstallEmbeddedSharedRootfs(context.applicationContext)
                }
                val sharedReady = withContext(Dispatchers.IO) { repository.hasSharedRootfs() }
                if (!sharedReady) {
                    _installError.value = repository.sharedRootfsError.value
                        ?: "内置共享 Linux 底座尚未就绪，已保留原有独立底座"
                    return@launch
                }
                withContext(Dispatchers.IO) {
                    wsManager.ownLinuxDir(workspace.root).deleteRecursivelyNoFollow()
                }
                repository.checkIntegrity()
                loadWorkspace()
                loadScripts()
                refresh()
                _syncMessage.value = "已迁移至内置共享 Linux 底座"
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                _installError.value = e.message ?: "迁移至内置共享底座失败"
            } finally {
                _migratingRootfs.value = false
            }
        }
    }

    fun dismissInstallError() {
        _installError.value = null
    }

    fun executeTerminalCommand(command: String) {
        val trimmed = command.trim()
        if (trimmed.isBlank()) return
        // 原子地完成「检查 running」与「置 running=true」, 避免两次快速提交并发启动两条命令
        val previous = _terminalState.getAndUpdate { state ->
            if (state.running) {
                state
            } else {
                state.copy(
                    running = true,
                    input = "",
                    history = state.history + WorkspaceTerminalEntry.Command(trimmed),
                )
            }
        }
        if (previous.running) return
        viewModelScope.launch {
            runCatching {
                repository.executeCommand(id, trimmed)
            }.onSuccess { result ->
                _terminalState.update {
                    it.copy(
                        running = false,
                        history = it.history + WorkspaceTerminalEntry.Result(result),
                    )
                }
            }.onFailure { error ->
                _terminalState.update {
                    it.copy(
                        running = false,
                        history = it.history + WorkspaceTerminalEntry.Error(error.message ?: "命令执行失败"),
                    )
                }
            }
        }
    }

    fun updateTerminalInput(input: String) {
        _terminalState.update { it.copy(input = input) }
    }

    fun clearTerminal() {
        _terminalState.update { it.copy(history = emptyList()) }
    }

    private fun loadWorkspace() {
        viewModelScope.launch {
            val workspace = repository.getById(id)
            val layout = repository.layout(id)
            val (usesShared, hasOwn, hasShared, pythonAvailable) = withContext(Dispatchers.IO) {
                val shared = workspace?.let { repository.usesSharedRootfs(it) } ?: false
                val own = workspace?.let { repository.hasOwnRootfs(it) } ?: false
                val sharedReady = runCatching { repository.hasSharedRootfs() }.getOrDefault(false)
                val wsManager = resolveWorkspaceManager()
                val hasPython = if (workspace != null && workspace.capabilities().rootfs && wsManager != null) {
                    val dir = wsManager.linuxDir(workspace.root)
                    File(dir, "usr/bin/python3").exists() ||
                        File(dir, "bin/python3").exists() ||
                        File(dir, "usr/local/bin/python3").exists()
                } else {
                    false
                }
                WorkspaceRuntimeProbe(shared, own, sharedReady, hasPython)
            }
            _state.update {
                it.copy(
                    workspace = workspace,
                    layout = layout,
                    usesSharedRootfs = usesShared,
                    hasOwnRootfs = hasOwn,
                    hasSharedRootfs = hasShared,
                    pythonAvailable = pythonAvailable,
                )
            }
        }
    }
}

private data class WorkspaceRuntimeProbe(
    val usesShared: Boolean,
    val hasOwn: Boolean,
    val hasShared: Boolean,
    val pythonAvailable: Boolean,
)

internal fun isHiddenInternalCache(path: String, name: String): Boolean {
    val normalized = path.trim('/').replace('\\', '/')
    return name == ".kairos" ||
        normalized == ".kairos" ||
        normalized.startsWith(".kairos/")
}

data class WorkspaceDetailState(
    val workspace: WorkspaceEntity? = null,
    val layout: WorkspaceLayout? = null,
    val usesSharedRootfs: Boolean = false,
    val hasOwnRootfs: Boolean = false,
    val hasSharedRootfs: Boolean = false,
    val pythonAvailable: Boolean = false,
    val area: WorkspaceStorageArea = WorkspaceStorageArea.FILES,
    val path: String = "",
    val entries: List<WorkspaceFileEntry> = emptyList(),
    val loading: Boolean = false,
    val error: WorkspaceError? = null,
    val exporting: Boolean = false,
    val exportCompleted: Int = 0,
    val exportTotal: Int = 0,
    val exportResult: WorkspaceTransferResult? = null,
    val importing: Boolean = false,
    val importCompleted: Int = 0,
    val importTotal: Int = 0,
    val importResult: WorkspaceTransferResult? = null,
)

data class SandboxUiState(
    /** 查询到之前为 null */
    val status: SandboxStatus? = null,
    val busy: Boolean = false,
    val error: WorkspaceError? = null,
)

/** 界面展示的错误: 有 [detail] 时原样显示 (系统或远端给出的原因), 否则显示 [messageRes], [args] 是它的参数 */
data class WorkspaceError(
    @param:StringRes val messageRes: Int,
    val detail: String? = null,
    val args: List<Any> = emptyList(),
)

data class WorkspaceTransferFailure(
    val name: String,
    val error: WorkspaceError,
)

/** 批量导入或导出的结果 */
data class WorkspaceTransferResult(
    val succeeded: Int,
    val total: Int,
    val failures: List<WorkspaceTransferFailure>,
)

/** 原因由应用自己给出、需要本地化的失败 */
private class WorkspaceUiException(@param:StringRes val messageRes: Int) : Exception()

internal fun Throwable.toWorkspaceError(@StringRes fallback: Int): WorkspaceError = when (this) {
    is SandboxLostException -> WorkspaceError(R.string.workspace_sandbox_lost)
    is SandboxBusyException -> WorkspaceError(R.string.workspace_sandbox_error_busy)
    is SandboxAuthException -> WorkspaceError(R.string.workspace_sandbox_error_auth, args = listOf(detail))
    is SandboxRequestException -> WorkspaceError(R.string.workspace_sandbox_error_request, args = listOf(code, detail))
    is SandboxAddressException -> WorkspaceError(R.string.workspace_sandbox_error_address, args = listOf(address))
    is SandboxRedirectException ->
        WorkspaceError(R.string.workspace_sandbox_error_redirect, args = listOf(target ?: "HTTP $code"))

    is SandboxLockedException -> WorkspaceError(R.string.workspace_sandbox_locked)
    is SandboxApiKeyMissingException -> WorkspaceError(R.string.workspace_sandbox_error_key_missing)
    is WorkspaceCredentialsException -> WorkspaceError(R.string.workspace_error_credentials)
    is WorkspaceNameTakenException -> WorkspaceError(R.string.workspace_page_name_duplicate)
    is WorkspaceUiException -> WorkspaceError(messageRes)
    is WorkspacePathExistsException -> WorkspaceError(R.string.workspace_detail_name_exists)
    else -> WorkspaceError(fallback, message)
}

data class WorkspaceTerminalState(
    val input: String = "",
    val running: Boolean = false,
    val history: List<WorkspaceTerminalEntry> = emptyList(),
)

sealed interface WorkspaceTerminalEntry {
    data class Command(val command: String) : WorkspaceTerminalEntry
    data class Result(val result: WorkspaceCommandResult) : WorkspaceTerminalEntry
    data class Error(val message: String) : WorkspaceTerminalEntry
}
