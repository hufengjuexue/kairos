package me.rerere.rikkahub.ui.pages.assistant.detail

import android.util.Log
import androidx.core.net.toUri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import me.rerere.rikkahub.data.ai.DreamThreadRef
import me.rerere.rikkahub.data.ai.GraphSyncStatus
import me.rerere.rikkahub.data.ai.MemoryConsolidationScheduler
import me.rerere.rikkahub.data.ai.MemoryConsolidationStatus
import me.rerere.rikkahub.data.ai.PendingResetResult
import me.rerere.rikkahub.data.ai.WorkshopDreamCoordinator
import me.rerere.rikkahub.data.ai.workspace.RpSnapshotManager
import me.rerere.rikkahub.data.ai.workspace.RpSnapshotSummary
import me.rerere.rikkahub.data.datastore.Settings
import me.rerere.rikkahub.data.datastore.SettingsStore
import me.rerere.rikkahub.data.db.entity.WorkspaceEntity
import me.rerere.rikkahub.data.files.FilesManager
import me.rerere.rikkahub.data.model.Assistant
import me.rerere.rikkahub.data.model.Avatar
import me.rerere.rikkahub.data.model.GraphNodeType
import me.rerere.rikkahub.data.model.MemoryFile
import me.rerere.rikkahub.data.model.MemoryGraphSnapshot
import me.rerere.rikkahub.data.model.Tag
import me.rerere.rikkahub.data.repository.GraphEdgeInput
import me.rerere.rikkahub.data.repository.MemoryGraphRepository
import me.rerere.rikkahub.data.repository.MemoryImportResult
import me.rerere.rikkahub.data.repository.MemoryRepository
import me.rerere.rikkahub.data.repository.MemoryWriteResult
import me.rerere.rikkahub.data.repository.WorkspaceRepository
import me.rerere.rikkahub.data.skills.SkillManager
import me.rerere.rikkahub.data.skills.SkillMetadata
import kotlin.uuid.Uuid

private const val TAG = "AssistantDetailVM"

class AssistantDetailVM(
    private val id: String,
    private val settingsStore: SettingsStore,
    private val memoryRepository: MemoryRepository,
    private val memoryGraphRepository: MemoryGraphRepository,
    private val memoryConsolidationScheduler: MemoryConsolidationScheduler,
    private val filesManager: FilesManager,
    private val skillManager: SkillManager,
    private val workspaceRepository: WorkspaceRepository,
    private val workshopDreamCoordinator: WorkshopDreamCoordinator,
    private val rpSnapshotManager: RpSnapshotManager,
) : ViewModel() {
    private val assistantId = Uuid.parse(id)

    private val _skills = MutableStateFlow<List<SkillMetadata>>(emptyList())
    val skills = _skills.asStateFlow()

    private val _restoringDreamSnapshot = MutableStateFlow(false)
    val restoringDreamSnapshot: StateFlow<Boolean> = _restoringDreamSnapshot.asStateFlow()

    init {
        viewModelScope.launch(Dispatchers.IO) {
            _skills.value = skillManager.listSkills()
        }
    }

    val settings: StateFlow<Settings> =
        settingsStore.settingsFlow.stateIn(viewModelScope, SharingStarted.Eagerly, Settings.dummy())

    val mcpServerConfigs = settingsStore
        .settingsFlow.map { settings ->
            settings.mcpServers
        }.stateIn(
            scope = viewModelScope,
            started = SharingStarted.Eagerly,
            initialValue = emptyList()
        )

    val assistant: StateFlow<Assistant> = settingsStore
        .settingsFlow
        .map { settings ->
            settings.assistants.find { it.id == assistantId } ?: Assistant()
        }.stateIn(
            scope = viewModelScope,
            started = SharingStarted.Eagerly,
            initialValue = Assistant()
        )

    val memories = assistant
        .flatMapLatest { currentAssistant ->
            memoryRepository.getFilesFlow(memoryIdOf(currentAssistant))
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.Eagerly,
            initialValue = emptyList()
        )

    val memoryGraph: StateFlow<MemoryGraphSnapshot> = assistant
        .flatMapLatest { currentAssistant ->
            memoryGraphRepository.observeSnapshot(memoryIdOf(currentAssistant))
        }
        .stateIn(
            scope = viewModelScope, started = SharingStarted.Eagerly, initialValue = MemoryGraphSnapshot()
        )

    val memoryConsolidation: StateFlow<MemoryConsolidationStatus> = assistant
        .flatMapLatest { currentAssistant ->
            memoryConsolidationScheduler.statusOf(memoryIdOf(currentAssistant))
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.Eagerly,
            initialValue = MemoryConsolidationStatus()
        )

    /** 当前角色在 Kairos Agent 工坊里绑定的活跃做梦对话线程（存在时支持一键跳入看汇报/继续沟通） */
    val dreamThread: StateFlow<DreamThreadRef?> = assistant
        .flatMapLatest { currentAssistant ->
            workshopDreamCoordinator.observeThread(memoryIdOf(currentAssistant))
        }
        .stateIn(
            scope = viewModelScope, started = SharingStarted.Eagerly, initialValue = null
        )

    val graphSync: StateFlow<GraphSyncStatus> = assistant
        .flatMapLatest { currentAssistant ->
            memoryConsolidationScheduler.graphSyncStatusOf(memoryIdOf(currentAssistant))
        }
        .stateIn(
            scope = viewModelScope, started = SharingStarted.Eagerly, initialValue = GraphSyncStatus()
        )

    val providers = settingsStore
        .settingsFlow
        .map { settings ->
            settings.providers
        }.stateIn(
            scope = viewModelScope,
            started = SharingStarted.Eagerly,
            initialValue = emptyList()
        )

    val tags = settingsStore
        .settingsFlow
        .map { settings ->
            settings.assistantTags
        }.stateIn(
            scope = viewModelScope,
            started = SharingStarted.Eagerly,
            initialValue = emptyList()
        )

    val workspaces: StateFlow<List<WorkspaceEntity>> = workspaceRepository
        .listFlow()
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.Eagerly,
            initialValue = emptyList(),
        )

    /** 解析角色记忆整理要跳转的目标工作区（有绑定进专属，未绑定直达默认 Kairos 工坊） */
    suspend fun resolveDreamWorkspaceId(): String =
        workspaceRepository.resolveWorkspaceForAssistant(assistant.value).id

    /** 校验已保存的做梦对话是否仍存在（若已被用户在工坊删除会自动清理绑定） */
    suspend fun findExistingDreamThread(): DreamThreadRef? =
        workshopDreamCoordinator.findExistingThread(memoryIdOf(assistant.value))

    /** 仅打开/准备当前角色的做梦工坊对话，不自动发送消息（供用户只查看历史或自由开聊）。 */
    suspend fun openOrPrepareDreamThread(): DreamThreadRef =
        workshopDreamCoordinator.prepareManualDreamThread(assistant.value, forceNew = false)

    /** 直接在工坊做梦对话中发起手动整理（默认续接同一对话；[forceNew] = true 时按用户意愿新开对话） */
    suspend fun startManualDreamInWorkshop(forceNew: Boolean = false): DreamThreadRef {
        val currentAssistant = assistant.value
        memoryConsolidationScheduler.cancelPendingTimer(memoryIdOf(currentAssistant))
        val status = memoryConsolidation.value
        return workshopDreamCoordinator.startManualDreamInWorkshop(
            assistant = currentAssistant,
            pendingTurns = status.pendingTurns,
            pendingChars = status.pendingChars,
            forceNew = forceNew,
        )
    }

    fun updateTags(tagIds: List<Uuid>, tags: List<Tag>) {
        viewModelScope.launch {
            settingsStore.update { it.copy(assistantTags = tags) }
            update(
                assistant.value.copy(
                    tags = tagIds.toList()
                )
            )
            Log.d(TAG, "updateTags: ${tagIds.joinToString(",")}")
            cleanupUnusedTags()
        }
    }

    fun cleanupUnusedTags() {
        viewModelScope.launch {
            settingsStore.update { settings ->
                val validTagIds = settings.assistantTags.map { it.id }.toSet()

                // 清理 assistant 中的无效 tag id
                val cleanedAssistants = settings.assistants.map { assistant ->
                    val validTags = assistant.tags.filter { tagId ->
                        validTagIds.contains(tagId)
                    }
                    if (validTags.size != assistant.tags.size) {
                        assistant.copy(tags = validTags)
                    } else {
                        assistant
                    }
                }

                // 获取清理后的 assistant 中使用的 tag id
                val usedTagIds = cleanedAssistants.flatMap { it.tags }.toSet()

                // 清理未使用的 tags
                val cleanedTags = settings.assistantTags.filter { tag ->
                    usedTagIds.contains(tag.id)
                }

                // 检查是否需要更新
                val needUpdateAssistants = cleanedAssistants != settings.assistants
                val needUpdateTags = cleanedTags.size != settings.assistantTags.size

                if (needUpdateAssistants || needUpdateTags) {
                    settings.copy(
                        assistants = cleanedAssistants,
                        assistantTags = cleanedTags
                    )
                } else {
                    settings
                }
            }
        }
    }

    fun update(assistant: Assistant) {
        viewModelScope.launch {
            var replaced: Assistant? = null
            settingsStore.update { settings ->
                settings.copy(assistants = settings.assistants.map {
                    if (it.id == assistant.id) {
                        replaced = it
                        assistant
                    } else {
                        it
                    }
                })
            }
            replaced?.let { old ->
                checkAvatarDelete(old = old, new = assistant) // 删除旧头像
                checkBackgroundDelete(old = old, new = assistant) // 删除旧背景
            }
        }
    }

    // 助手还没加载出来时 assistant 是个占位对象，记忆库直接按页面拿到的 assistantId 定位
    private fun memoryIdOf(@Suppress("UNUSED_PARAMETER") assistant: Assistant) = assistantId.toString()

    /** 当前助手读写的记忆库 */
    val memoryId: String get() = memoryIdOf(assistant.value)

    /** 整理所有待整理的对话，并把整个记忆库清理一遍 */
    fun organizeMemory() {
        memoryConsolidationScheduler.organize(memoryId)
    }

    /** 主动取消正在进行的后台/手动做梦整理 */
    fun cancelOrganizeMemory() {
        memoryConsolidationScheduler.cancel(memoryId)
    }

    /** 手动纠正待整理轮数（真实落盘 DB 游标并刷新内存状态，绝不改动任何记忆文件或图谱） */
    suspend fun resetPendingDreamTurns(targetTurns: Int): Result<PendingResetResult> {
        return try {
            val result = memoryConsolidationScheduler.resetPendingTurns(memoryId, targetTurns)
                ?: return Result.failure(IllegalStateException("当前角色未启用记忆"))
            Result.success(result)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Failed to reset pending dream turns to $targetTurns", e)
            Result.failure(e)
        }
    }

    /** 独立同步关系图谱（只读记忆库与近期对话，不修改任何 Markdown 记忆文件） */
    fun syncGraph() {
        memoryConsolidationScheduler.syncGraph(memoryId)
    }

    /** 一键撤销上次关系图谱同步，恢复到同步前快照 */
    fun undoLastGraphSync() {
        memoryConsolidationScheduler.undoLastGraphSync(memoryId)
    }

    /** 一键撤销做梦：从整理前自动留存的快照还原该角色的记忆文件、关系图谱与设定 */
    suspend fun restoreDreamSnapshot(snapshotId: String): Result<RpSnapshotSummary> {
        if (!_restoringDreamSnapshot.compareAndSet(false, true)) {
            return Result.failure(IllegalStateException("正在恢复快照，请稍候"))
        }
        return try {
            // 还原完成后 memories / memoryGraph / assistant 均由 Room 与 SettingsStore Flow 自动刷新
            val restored = rpSnapshotManager.restoreSnapshot(snapshotId)
            memoryConsolidationScheduler.clearLastDreamSnapshot(memoryId, snapshotId)
            Result.success(restored)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Failed to restore dream snapshot: $snapshotId", e)
            Result.failure(e)
        } finally {
            _restoringDreamSnapshot.value = false
        }
    }

    /** 删除记忆文件前自动留存一份快照（不覆盖做梦撤销槽），返回是否删除成功及是否已留快照。 */
    suspend fun deleteMemory(memory: MemoryFile): Pair<Boolean, Boolean> {
        val snapshotSaved = runCatching {
            rpSnapshotManager.createSnapshot(assistantId, reason = "delete_memory")
            true
        }.onFailure { error ->
            Log.w(TAG, "Failed to snapshot before deleting memory: ${memory.path}", error)
        }.getOrDefault(false)
        val result = memoryRepository.deleteFile(memoryIdOf(assistant.value), memory.path)
        return (result is MemoryWriteResult.Success) to snapshotSaved
    }

    /** 从内存备份立即恢复刚删除的记忆文件（原路径、原内容完整写回）。 */
    suspend fun restoreDeletedMemory(memory: MemoryFile): Result<Unit> {
        return when (
            val result = memoryRepository.writeFile(
                assistantId = memoryIdOf(assistant.value),
                path = memory.path,
                content = memory.content,
                ifVersion = null,
            )
        ) {
            is MemoryWriteResult.Success -> Result.success(Unit)
            is MemoryWriteResult.Rejected -> Result.failure(IllegalStateException(result.reason))
            is MemoryWriteResult.Conflict -> Result.failure(IllegalStateException("存在版本冲突"))
        }
    }

    fun upsertGraphRelation(
        fromName: String,
        toName: String,
        relation: String,
        fromType: GraphNodeType = GraphNodeType.CHARACTER,
        toType: GraphNodeType = GraphNodeType.CHARACTER,
        excerpt: String = "",
        replaceRelations: List<String> = emptyList(),
    ) {
        viewModelScope.launch {
            memoryGraphRepository.upsertGraph(
                assistantId = memoryIdOf(assistant.value),
                entities = emptyList(),
                edges = listOf(
                    GraphEdgeInput(
                        fromName = fromName,
                        toName = toName,
                        relation = relation,
                        fromType = fromType,
                        toType = toType,
                        excerpt = excerpt,
                        replaceRelationTypes = replaceRelations,
                    )
                ),
            )
        }
    }

    fun supersedeGraphEdge(edgeId: String) {
        viewModelScope.launch {
            memoryGraphRepository.supersedeEdge(edgeId)
        }
    }

    fun restoreGraphEdge(edgeId: String) {
        viewModelScope.launch {
            memoryGraphRepository.restoreEdge(edgeId)
        }
    }

    fun deleteGraphEdge(edgeId: String) {
        viewModelScope.launch {
            memoryGraphRepository.deleteEdge(edgeId)
        }
    }

    fun deleteGraphNode(nodeId: String) {
        viewModelScope.launch {
            memoryGraphRepository.deleteNode(nodeId)
        }
    }

    fun mergeGraphNodes(sourceNodeId: String, targetNodeId: String) {
        viewModelScope.launch {
            memoryGraphRepository.mergeNodes(
                assistantId = memoryIdOf(assistant.value),
                sourceNodeId = sourceNodeId,
                targetNodeId = targetNodeId,
            )
        }
    }

    fun updateGraphNodeSummary(nodeId: String, summary: String) {
        viewModelScope.launch {
            memoryGraphRepository.updateNodeSummary(nodeId, summary)
        }
    }

    fun updateGraphNode(
        nodeId: String,
        name: String,
        type: GraphNodeType,
        aliases: List<String>,
        summary: String,
    ) {
        viewModelScope.launch {
            memoryGraphRepository.updateNode(
                nodeId = nodeId,
                name = name,
                type = type,
                aliases = aliases,
                summary = summary,
            )
        }
    }

    fun updateGraphEdge(
        edgeId: String,
        relation: String,
        excerpt: String,
    ) {
        viewModelScope.launch {
            memoryGraphRepository.updateEdge(
                edgeId = edgeId,
                relation = relation,
                excerpt = excerpt,
            )
        }
    }

    // 选文件期间进程可能被回收，回来时 assistant 还是占位对象，要等设置读出来再定位记忆库
    private suspend fun awaitMemoryId(): String {
        val assistant = settingsStore.awaitLoaded().assistants.find { it.id == assistantId }
        return memoryIdOf(checkNotNull(assistant) { "Assistant not found" })
    }

    suspend fun getMemoriesForExport(): List<MemoryFile> = memoryRepository.getFiles(awaitMemoryId())

    suspend fun importMemories(files: List<MemoryFile>): MemoryImportResult =
        memoryRepository.importFiles(awaitMemoryId(), files)

    fun checkAvatarDelete(old: Assistant, new: Assistant) {
        if (old.avatar is Avatar.Image && old.avatar != new.avatar) {
            filesManager.deleteChatFiles(listOf(old.avatar.url.toUri()))
        }
    }

    fun checkBackgroundDelete(old: Assistant, new: Assistant) {
        val oldBackground = old.background
        val newBackground = new.background

        if (oldBackground != null && oldBackground != newBackground) {
            try {
                val oldUri = oldBackground.toUri()
                if (oldUri.scheme == "content" || oldUri.scheme == "file") {
                    filesManager.deleteChatFiles(listOf(oldUri))
                }
            } catch (e: Exception) {
                Log.w(TAG, "Failed to delete background file: $oldBackground", e)
            }
        }
    }
}
