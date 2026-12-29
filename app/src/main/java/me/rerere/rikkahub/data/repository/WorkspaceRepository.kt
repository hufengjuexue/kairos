package me.rerere.rikkahub.data.repository

import android.content.Context
import android.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import me.rerere.rikkahub.data.datastore.SettingsStore
import me.rerere.rikkahub.data.db.dao.WorkspaceDAO
import me.rerere.rikkahub.data.db.entity.WorkspaceEntity
import me.rerere.rikkahub.data.model.Assistant
import me.rerere.rikkahub.data.model.QWEN_MIN_IDLE_MINUTES
import me.rerere.rikkahub.data.model.SandboxProvider
import me.rerere.rikkahub.data.model.SandboxService
import me.rerere.rikkahub.data.model.SandboxWorkspaceDraft
import me.rerere.rikkahub.data.model.SandboxWorkspaceSettings
import me.rerere.rikkahub.data.model.SshJumpHostDraft
import me.rerere.rikkahub.data.model.SshJumpHostSettings
import me.rerere.rikkahub.data.model.SshWorkspaceDraft
import me.rerere.rikkahub.data.model.SshWorkspaceSettings
import me.rerere.rikkahub.data.model.WorkspaceStorageMount
import me.rerere.rikkahub.data.model.normalizeStorageMountPath
import me.rerere.rikkahub.data.model.withoutWorkspace
import me.rerere.rikkahub.service.ChatService
import me.rerere.rikkahub.utils.JsonInstant
import me.rerere.rikkahub.utils.SecretCipher
import me.rerere.workspace.RemoteShell
import org.koin.core.context.GlobalContext
import me.rerere.workspace.RootfsInstallProgress
import me.rerere.workspace.RootfsInstallStage
import me.rerere.workspace.RootfsInstaller
import me.rerere.workspace.WorkspaceBackend
import me.rerere.workspace.WorkspaceBackgroundCommand
import me.rerere.workspace.WorkspaceCommandResult
import me.rerere.workspace.WorkspaceFileEntry
import me.rerere.workspace.WorkspaceLayout
import me.rerere.workspace.WorkspaceManager
import me.rerere.workspace.WorkspaceShellStatus
import me.rerere.workspace.WorkspaceStorageArea
import me.rerere.workspace.WorkspaceType
import me.rerere.workspace.sandbox.SandboxConnectionConfig
import me.rerere.workspace.sandbox.SandboxDialect
import me.rerere.workspace.sandbox.SandboxSessions
import me.rerere.workspace.sandbox.SandboxStatus
import me.rerere.workspace.sandbox.SandboxWorkspaceBackend
import me.rerere.workspace.ssh.SshAuthType
import me.rerere.workspace.ssh.SshConnectionConfig
import me.rerere.workspace.ssh.SshConnectionPool
import me.rerere.workspace.ssh.SshJumpHostConfig
import me.rerere.workspace.ssh.SshProbeResult
import me.rerere.workspace.ssh.SshWorkspaceBackend
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import kotlin.uuid.Uuid

class WorkspaceRepository(
    private val dao: WorkspaceDAO,
    private val manager: WorkspaceManager,
    private val rootfsInstaller: RootfsInstaller,
    private val settingsStore: SettingsStore,
    private val sshPool: SshConnectionPool,
    private val sandboxSessions: SandboxSessions,
    private val conversationRepository: ConversationRepository? = null,
) {
    private val bootstrapMutex = Mutex()
    private val statusScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _sharedRootfsReady = MutableStateFlow(false)
    val sharedRootfsReady: StateFlow<Boolean> = _sharedRootfsReady.asStateFlow()

    private val _sharedRootfsProgress = MutableStateFlow<RootfsInstallProgress?>(null)
    val sharedRootfsProgress: StateFlow<RootfsInstallProgress?> = _sharedRootfsProgress.asStateFlow()

    private val _sharedRootfsError = MutableStateFlow<String?>(null)
    val sharedRootfsError: StateFlow<String?> = _sharedRootfsError.asStateFlow()

    init {
        refreshSharedRootfsStatus()
    }

    fun refreshSharedRootfsStatus() {
        statusScope.launch {
            _sharedRootfsReady.value = runCatching { manager.hasSharedRootfs() }.getOrDefault(false)
        }
    }

    fun dismissSharedRootfsError() {
        _sharedRootfsError.value = null
    }

    fun hasSharedRootfs(): Boolean = manager.hasSharedRootfs()

    fun hasOwnRootfs(workspace: WorkspaceEntity): Boolean =
        workspace.capabilities().rootfs && manager.hasOwnRootfs(workspace.root)

    fun usesSharedRootfs(workspace: WorkspaceEntity): Boolean =
        workspace.capabilities().rootfs &&
            manager.hasSharedRootfs() &&
            manager.linuxDir(workspace.root) == manager.sharedLinuxDir()

    fun isOwnRootfsLegacyShadowed(workspace: WorkspaceEntity): Boolean =
        workspace.capabilities().rootfs && manager.isOwnRootfsLegacyShadowed(workspace.root)

    suspend fun removeOwnRootfs(id: String): Boolean = withContext(Dispatchers.IO) {
        val workspace = dao.getById(id) ?: return@withContext false
        if (!workspace.capabilities().rootfs) return@withContext false
        val removed = manager.removeOwnRootfs(workspace.root)
        checkIntegrity()
        removed
    }

    fun listFlow(): Flow<List<WorkspaceEntity>> = dao.listFlow()

    /**
     * 开机自动初始化原生 Agent 底座：
     * 1. 若安装包内自带离线 Ubuntu Rootfs 压缩包，静默流式解压至全局共享底座；
     * 2. 首次启动自动创建开箱即用的「Kairos 工坊」默认项目并铺好白盒 AGENTS.md；
     * 3. 核验所有工作区完整性，共享底座就绪时将所有本地项目同步标记为 READY。
     */
    suspend fun ensureDefaultAgentEnvironment(context: Context) = bootstrapMutex.withLock {
        withContext(Dispatchers.IO) {
            installEmbeddedSharedRootfsIfAvailable(context)
            ensureDefaultWorkshopIfFirstLaunch(context)
            checkIntegrity()
        }
    }

    /** 手动强制重新从 APK 内置包解压部署共享 Ubuntu Linux 底座（供设置子页一键修复） */
    suspend fun reinstallEmbeddedSharedRootfs(context: Context) = bootstrapMutex.withLock {
        withContext(Dispatchers.IO) {
            installEmbeddedSharedRootfsIfAvailable(context, force = true)
            checkIntegrity()
        }
    }

    private suspend fun installEmbeddedSharedRootfsIfAvailable(
        context: Context,
        force: Boolean = false,
    ) {
        val assetPath = WorkspaceDefaults.findEmbeddedRootfsAsset(context)
        if (assetPath == null) {
            if (force) {
                _sharedRootfsError.value = "当前安装包未内置离线 Rootfs 压缩包"
            }
            return
        }
        val pkgStamp = runCatching {
            val info = context.packageManager.getPackageInfo(context.packageName, 0)
            "asset:$assetPath:${info.lastUpdateTime}"
        }.getOrDefault("asset:$assetPath")

        if (!force && rootfsInstaller.isSharedStampCurrent(pkgStamp)) {
            _sharedRootfsReady.value = manager.hasSharedRootfs()
            return
        }

        _sharedRootfsError.value = null
        _sharedRootfsProgress.value = RootfsInstallProgress(stage = RootfsInstallStage.EXTRACTING)
        try {
            val format = RootfsInstaller.ArchiveFormat.fromUrl(assetPath)
            context.assets.open(assetPath).use { stream ->
                rootfsInstaller.installSharedFromStream(
                    input = stream,
                    format = format,
                    stamp = pkgStamp,
                    onProgress = { _sharedRootfsProgress.value = it },
                )
            }
            _sharedRootfsReady.value = manager.hasSharedRootfs()
            markAllLocalWorkspacesReadyIfUsable()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            Log.e(TAG, "installEmbeddedSharedRootfsIfAvailable failed: asset=$assetPath", e)
            _sharedRootfsError.value = e.message ?: "内置 Linux 底座解压失败"
        } finally {
            _sharedRootfsProgress.value = null
            _sharedRootfsReady.value = runCatching { manager.hasSharedRootfs() }.getOrDefault(false)
        }
    }

    private suspend fun ensureDefaultWorkshopIfFirstLaunch(context: Context) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        if (prefs.getBoolean(KEY_DEFAULT_WORKSHOP_BOOTSTRAPPED, false)) return
        val existing = dao.getAll()
        if (existing.isEmpty()) {
            createDefaultWorkshopInternal()
        }
        prefs.edit().putBoolean(KEY_DEFAULT_WORKSHOP_BOOTSTRAPPED, true).apply()
    }

    /** 确保存在至少一个默认工坊项目（供手动做梦等快捷直达入口调用） */
    suspend fun ensureDefaultWorkshop(): WorkspaceEntity = withContext(Dispatchers.IO) {
        dao.getById(WorkspaceDefaults.DEFAULT_WORKSHOP_ID)?.let { return@withContext it }
        dao.getAll().firstOrNull { it.capabilities().localFiles }?.let { return@withContext it }
        createDefaultWorkshopInternal()
    }

    /** 为某个角色解析目标工坊：优先使用角色绑定的工作区，否则直达默认工坊（零强制绑定） */
    suspend fun resolveWorkspaceForAssistant(assistant: Assistant): WorkspaceEntity = withContext(Dispatchers.IO) {
        assistant.workspaceId?.toString()?.let { dao.getById(it) } ?: ensureDefaultWorkshop()
    }

    private suspend fun createDefaultWorkshopInternal(): WorkspaceEntity {
        val now = System.currentTimeMillis()
        val id = WorkspaceDefaults.DEFAULT_WORKSHOP_ID
        val baseName = WorkspaceDefaults.DEFAULT_WORKSHOP_NAME
        val finalName = if (!isNameTaken(baseName, excludeId = id)) baseName else "$baseName (默认)"
        val shellStatus = if (manager.hasSharedRootfs()) {
            WorkspaceShellStatus.READY.name
        } else {
            WorkspaceShellStatus.DISABLED.name
        }
        val workspace = WorkspaceEntity(
            id = id,
            name = finalName,
            root = id,
            shellStatus = shellStatus,
            createdAt = now,
            updatedAt = now,
            lastAccessAt = null,
        )
        manager.ensureWorkspace(workspace.root)
        seedWorkspaceTemplates(workspace.root)
        dao.insert(workspace)
        return workspace
    }

    private fun seedWorkspaceTemplates(root: String) {
        runCatching {
            val filesDir = manager.filesDir(root).apply { mkdirs() }
            val agentsFile = File(filesDir, "AGENTS.md")
            if (!agentsFile.exists()) {
                agentsFile.writeText(WorkspaceDefaults.DEFAULT_AGENTS_MD)
            }
            seedScriptFiles(filesDir)
            seedPresetFiles(filesDir)
            File(filesDir, "exports").mkdirs()
        }.onFailure {
            Log.w(TAG, "seedWorkspaceTemplates failed: root=$root", it)
        }
    }

    private fun seedScriptFiles(filesDir: File) {
        File(filesDir, "scripts").mkdirs()
        WorkspaceDefaults.DEFAULT_SCRIPTS.forEach { (relPath, content) ->
            val target = File(filesDir, relPath)
            if (!target.exists()) {
                target.parentFile?.mkdirs()
                target.writeText(content)
            } else if (relPath == "scripts/kairos_rp.py") {
                // 平滑升级旧版只读镜像 kairos_rp.py 到直连真库版，不覆盖用户已自定义的新版脚本
                val existing = runCatching { target.readText() }.getOrNull()
                if (existing != null && !existing.contains("KAIROS_RP_API") && existing.contains(".kairos/rp")) {
                    runCatching { target.writeText(content) }
                }
            }
        }
    }

    private fun seedPresetFiles(filesDir: File) {
        val presetsDir = File(filesDir, WorkspaceDefaults.PRESETS_DIR).apply { mkdirs() }
        WorkspaceDefaults.DEFAULT_PRESETS.forEach { (relPath, content) ->
            val target = File(filesDir, relPath)
            if (!target.exists()) {
                target.parentFile?.mkdirs()
                target.writeText(content)
            }
        }
    }

    /** 列出工作区 `/workspace/presets/` 下的全部白盒预设（自动补齐默认 4 套，不覆盖用户修改） */
    suspend fun listPresets(workspaceId: String): List<WorkspacePresetInfo> = withContext(Dispatchers.IO) {
        val workspace = dao.getById(workspaceId) ?: return@withContext emptyList()
        if (!workspace.capabilities().localFiles) return@withContext emptyList()
        val filesDir = manager.filesDir(workspace.root).apply { mkdirs() }
        seedPresetFiles(filesDir)
        seedScriptFiles(filesDir)
        val presetsDir = File(filesDir, WorkspaceDefaults.PRESETS_DIR)
        presetsDir.listFiles()
            .orEmpty()
            .filter { it.isFile && it.extension.equals("md", ignoreCase = true) }
            .sortedBy { it.name.lowercase() }
            .map { file ->
                val rel = "${WorkspaceDefaults.PRESETS_DIR}/${file.name}"
                val content = runCatching { file.readText() }.getOrDefault("")
                WorkspaceDefaults.parsePresetInfo(rel, content)
            }
    }

    /** 在 `/workspace/presets/` 下新建一个白盒自定义预设 `.md` 文件并返回其相对路径 */
    suspend fun createCustomPreset(workspaceId: String, name: String): WorkspacePresetInfo = withContext(Dispatchers.IO) {
        val workspace = dao.getById(workspaceId) ?: error("Workspace not found: $workspaceId")
        require(workspace.capabilities().localFiles) { "Custom presets require a local workspace" }
        val cleanName = name.trim().ifBlank { "自定义预设" }
        val slug = buildString {
            for (ch in cleanName) {
                when {
                    ch.isLetterOrDigit() || ch == '_' || ch == '-' -> append(ch)
                    ch.isWhitespace() -> append('-')
                }
            }
        }.trim('-', '_').take(36).ifBlank { "custom-${System.currentTimeMillis() % 10000}" }
        val filesDir = manager.filesDir(workspace.root).apply { mkdirs() }
        val presetsDir = File(filesDir, WorkspaceDefaults.PRESETS_DIR).apply { mkdirs() }
        var file = File(presetsDir, "$slug.md")
        var suffix = 2
        while (file.exists()) {
            file = File(presetsDir, "${slug}_$suffix.md")
            suffix++
        }
        val content = WorkspaceDefaults.newCustomPresetTemplate(cleanName)
        file.writeText(content)
        WorkspaceDefaults.parsePresetInfo("${WorkspaceDefaults.PRESETS_DIR}/${file.name}", content)
    }

    private suspend fun markAllLocalWorkspacesReadyIfUsable() {
        val workspaces = dao.getAll()
        for (workspace in workspaces) {
            if (!workspace.capabilities().localFiles) continue
            val dir = manager.workspaceDir(workspace.root)
            if (dir.exists() && manager.hasRootfs(workspace.root) && workspace.shellStatus != WorkspaceShellStatus.READY.name) {
                updateShellState(workspace.id, WorkspaceShellStatus.READY.name)
            }
        }
    }

    suspend fun checkIntegrity() = withContext(Dispatchers.IO) {
        val workspaces = dao.getAll()
        for (workspace in workspaces) {
            // 文件不在本机的工作区 (如远程) 没有本地目录和 Rootfs
            if (!workspace.capabilities().localFiles) continue
            val dir = manager.workspaceDir(workspace.root)
            if (!dir.exists()) {
                // 目录缺失时不删除记录(例如恢复备份后工作区文件未随数据库一起恢复),
                // 仅标记为 BROKEN 以保留记录与助手绑定, 避免误删用户工作区
                Log.w(TAG, "Workspace directory missing, marking as broken: id=${workspace.id}, root=${workspace.root}")
                if (workspace.shellStatus != WorkspaceShellStatus.BROKEN.name) {
                    updateShellState(workspace.id, WorkspaceShellStatus.BROKEN.name)
                }
                continue
            }
            val usable = manager.hasRootfs(workspace.root)
            if (manager.isOwnRootfsLegacyShadowed(workspace.root)) {
                Log.i(
                    TAG,
                    "Legacy own rootfs lacks python3; shadowed by shared rootfs for workspace id=${workspace.id}, root=${workspace.root}"
                )
            }
            val statusName = workspace.shellStatus
            if (usable && statusName != WorkspaceShellStatus.READY.name) {
                updateShellState(workspace.id, WorkspaceShellStatus.READY.name)
            } else if (!usable && (statusName == WorkspaceShellStatus.READY.name || statusName == WorkspaceShellStatus.INSTALLING.name)) {
                Log.w(TAG, "Rootfs missing, resetting shell status: id=${workspace.id}")
                updateShellState(workspace.id, WorkspaceShellStatus.DISABLED.name)
            }
        }
        _sharedRootfsReady.value = manager.hasSharedRootfs()
    }

    suspend fun getById(id: String): WorkspaceEntity? = dao.getById(id)

    suspend fun create(name: String): WorkspaceEntity {
        val id = Uuid.random().toString()
        val now = System.currentTimeMillis()
        val finalName = name.trim().ifBlank { "Workspace" }
        if (isNameTaken(finalName, excludeId = null)) throw WorkspaceNameTakenException(finalName)
        val initialStatus = if (manager.hasSharedRootfs()) {
            WorkspaceShellStatus.READY.name
        } else {
            WorkspaceShellStatus.DISABLED.name
        }
        val workspace = WorkspaceEntity(
            id = id,
            name = finalName,
            root = id,
            shellStatus = initialStatus,
            createdAt = now,
            updatedAt = now,
            lastAccessAt = null,
        )
        withContext(Dispatchers.IO) {
            manager.ensureWorkspace(workspace.root)
            seedWorkspaceTemplates(workspace.root)
        }
        dao.insert(workspace)
        return workspace
    }

    /** 用一条临时连接测试 SSH 配置; [id] 不为空时, 表单里留空的凭据沿用该工作区已保存的值 */
    suspend fun probeSsh(id: String?, draft: SshWorkspaceDraft): SshProbeResult {
        val previous = id?.let { dao.getById(it)?.sshSettings() }
        return runInterruptible(Dispatchers.IO) {
            sshPool.probe(draft.toSettings(previous).toConnectionConfig())
        }
    }

    /** 新建 ([id] 为 null) 或更新 SSH 工作区 */
    suspend fun saveSsh(id: String?, draft: SshWorkspaceDraft): WorkspaceEntity {
        val existing = id?.let { dao.getById(it) ?: error("Workspace not found: $it") }
        require(existing == null || existing.isSsh()) { "Not an SSH workspace: $id" }
        val finalName = draft.name.trim().ifBlank { "Workspace" }
        if (isNameTaken(finalName, excludeId = id)) throw WorkspaceNameTakenException(finalName)
        val settings = withContext(Dispatchers.IO) { draft.toSettings(existing?.sshSettings()) }
        val config = JsonInstant.encodeToString(settings)
        val now = System.currentTimeMillis()
        val workspace = if (existing != null) {
            check(dao.updateSsh(existing.id, finalName, config, now) > 0) { "Workspace not found: $id" }
            existing.copy(name = finalName, sshConfig = config, updatedAt = now)
        } else {
            val newId = Uuid.random().toString()
            WorkspaceEntity(
                id = newId,
                name = finalName,
                root = newId,
                // 远程工作区不需要安装 Rootfs, 视为 shell 已就绪
                shellStatus = WorkspaceShellStatus.READY.name,
                createdAt = now,
                updatedAt = now,
                type = WorkspaceType.SSH.name,
                sshConfig = config,
            ).also { dao.insert(it) }
        }
        withContext(Dispatchers.IO) { sshPool.close(workspace.id) }
        return workspace
    }

    /** 检查地址和 API Key, 不会创建 sandbox; [id] 不为空时, 留空的 API Key 沿用已保存的值 */
    suspend fun probeSandbox(id: String?, draft: SandboxWorkspaceDraft) {
        val previous = id?.let { dao.getById(it)?.sandboxSettings() }
        runInterruptible(Dispatchers.IO) {
            sandboxSessions.verify(draft.toSettings(previous).toConnectionConfig())
        }
    }

    suspend fun saveSandbox(id: String?, draft: SandboxWorkspaceDraft): WorkspaceEntity {
        val existing = id?.let { dao.getById(it) ?: error("Workspace not found: $it") }
        require(existing == null || existing.isSandbox()) { "Not a sandbox workspace: $id" }
        val finalName = draft.name.trim().ifBlank { "Workspace" }
        if (isNameTaken(finalName, excludeId = id)) throw WorkspaceNameTakenException(finalName)
        val now = System.currentTimeMillis()
        if (existing != null) return updateSandbox(existing, finalName, draft, now)

        val settings = withContext(Dispatchers.IO) { draft.toSettings(previous = null) }
        val newId = Uuid.random().toString()
        return WorkspaceEntity(
            id = newId,
            name = finalName,
            root = newId,
            // 首次使用时才创建 sandbox, 不需要安装, 视为 shell 已就绪
            shellStatus = WorkspaceShellStatus.READY.name,
            createdAt = now,
            updatedAt = now,
            type = WorkspaceType.SANDBOX.name,
            sandboxConfig = JsonInstant.encodeToString(settings),
        ).also { dao.insert(it) }
    }

    private suspend fun updateSandbox(
        existing: WorkspaceEntity,
        name: String,
        draft: SandboxWorkspaceDraft,
        now: Long,
    ): WorkspaceEntity = runInterruptible(Dispatchers.IO) {
        val previous = existing.sandboxSettings()
        val settings = draft.toSettings(previous)
        val config = JsonInstant.encodeToString(settings)
        // 可能正在创建 sandbox, 等它结束后再判断能不能改
        sandboxSessions.exclusive(existing.id) {
            // 这些只在创建时生效, 换了服务商还会找不到原来的 sandbox, 留下没人管的
            if (dao.getSandboxId(existing.id) != null && previous != null && !settings.sameSandboxAs(previous)) {
                throw SandboxLockedException()
            }
            check(dao.updateSandbox(existing.id, name, config, now) > 0) { "Workspace not found: ${existing.id}" }
        }
        existing.copy(name = name, sandboxConfig = config, updatedAt = now)
    }

    suspend fun sandboxStatus(id: String): SandboxStatus = withSandbox(id) { sandboxSessions.status(id, it) }

    suspend fun pauseSandbox(id: String) = withSandbox(id) { sandboxSessions.pause(id, it) }

    suspend fun resetSandbox(id: String) = withSandbox(id) { sandboxSessions.kill(id, it) }

    private suspend fun <T> withSandbox(id: String, block: (SandboxConnectionConfig) -> T): T {
        val workspace = dao.getById(id) ?: error("Workspace not found: $id")
        return runInterruptible(Dispatchers.IO) { block(workspace.sandboxConnection()) }
    }

    suspend fun rename(id: String, name: String): Boolean {
        val workspace = dao.getById(id) ?: return false
        val finalName = name.trim().ifBlank { workspace.name }
        if (isNameTaken(finalName, excludeId = id)) throw WorkspaceNameTakenException(finalName)
        return dao.updateName(id, finalName, System.currentTimeMillis()) > 0
    }

    /** 名字是否已被其他 workspace 占用（trim 后精确匹配，排除 [excludeId] 自身） */
    suspend fun isNameTaken(name: String, excludeId: String?): Boolean {
        val target = name.trim()
        return dao.getAll().any { it.id != excludeId && it.name.trim() == target }
    }

    suspend fun setShellCompatibilityMode(id: String, enabled: Boolean) {
        dao.setShellCompatibilityMode(id, enabled, System.currentTimeMillis())
    }

    /**
     * 保存共享存储挂载列表, 路径规范化后按路径去重; 只对下次执行的命令和新开的终端生效。
     * 新加入的路径必须是可访问的目录, 已保存的路径不再校验, 这样 SD 卡拔出后仍能删除或修改其他条目。
     */
    suspend fun setStorageMounts(id: String, mounts: List<WorkspaceStorageMount>) {
        val workspace = dao.getById(id) ?: error("Workspace not found: $id")
        require(workspace.capabilities().rootfs) { "Storage mounts are only available for local workspaces" }
        val savedPaths = workspace.storageMountList().mapTo(HashSet()) { it.path }
        val normalized = mounts
            .map { it.copy(path = normalizeStorageMountPath(it.path)) }
            .distinctBy { it.path }
        withContext(Dispatchers.IO) {
            normalized.filterNot { it.path in savedPaths }.forEach { mount ->
                require(File(mount.path).isDirectory) {
                    "Folder does not exist, or all files access is not granted: ${mount.path}"
                }
            }
        }
        dao.updateStorageMounts(id, JsonInstant.encodeToString(normalized), System.currentTimeMillis())
    }

    suspend fun setToolApproval(id: String, toolName: String, needsApproval: Boolean): Boolean {
        val workspace = dao.getById(id) ?: return false
        val overrides = workspace.toolApprovalOverrides() + (toolName to needsApproval)
        return dao.updateToolApprovals(id, JsonInstant.encodeToString(overrides), System.currentTimeMillis()) > 0
    }

    /**
     * 安装或重装 Linux Rootfs：
     * - 若该工作区已有独立 Rootfs（老版本迁移或自定义覆盖），原地重装该独立系统；
     * - 否则安装到全 App 唯一共享底座，安装完毕后所有本地项目同步进入 READY 状态。
     */
    suspend fun installRootfs(
        id: String,
        url: String,
        onProgress: (RootfsInstallProgress) -> Unit = {},
    ): Boolean {
        val workspace = dao.getById(id) ?: return false
        require(workspace.capabilities().rootfs) { "Rootfs is not available for ${workspace.type} workspaces" }
        val useOwn = manager.hasOwnRootfs(workspace.root) && !manager.isOwnRootfsLegacyShadowed(workspace.root)
        updateShellState(workspace, WorkspaceShellStatus.INSTALLING.name)
        try {
            // runInterruptible 让协程取消转成线程中断, 打断 install 内阻塞的下载/解压循环
            runInterruptible(Dispatchers.IO) {
                if (useOwn) {
                    rootfsInstaller.install(workspace.root, url, onProgress)
                } else {
                    rootfsInstaller.installSharedFromUrl(url) { p ->
                        _sharedRootfsProgress.value = p
                        onProgress(p)
                    }
                }
            }
            if (useOwn) {
                updateShellState(workspace, WorkspaceShellStatus.READY.name)
            } else {
                _sharedRootfsReady.value = withContext(Dispatchers.IO) { manager.hasSharedRootfs() }
                markAllLocalWorkspacesReadyIfUsable()
            }
            return true
        } catch (e: CancellationException) {
            withContext(NonCancellable) {
                restoreShellState(workspace)
            }
            throw e
        } catch (e: InterruptedException) {
            withContext(NonCancellable) {
                restoreShellState(workspace)
            }
            throw CancellationException("Rootfs install cancelled").also { it.initCause(e) }
        } catch (e: Throwable) {
            Log.e(TAG, "installRootfs failed: workspace=${workspace.id}, root=${workspace.root}, url=$url", e)
            updateShellState(workspace, WorkspaceShellStatus.BROKEN.name)
            throw e
        } finally {
            if (!useOwn) {
                _sharedRootfsProgress.value = null
                refreshSharedRootfsStatus()
            }
        }
    }

    /** 工作区在执行环境内的目录约定, 工作区不存在时返回 null */
    suspend fun layout(id: String): WorkspaceLayout? = dao.getById(id)?.let { workspace ->
        // 只需要目录约定, 不解密凭据也不建立连接
        when {
            workspace.isSsh() -> workspace.sshSettings()?.let { SshWorkspaceBackend.layoutOf(it.remoteDir) }

            workspace.isSandbox() ->
                workspace.sandboxSettings()?.let { SandboxWorkspaceBackend.layoutOf(it.workspaceDir) }

            else -> manager.layout(workspace.extraBindMounts())
        }
    }

    suspend fun listFiles(
        id: String,
        area: WorkspaceStorageArea,
        path: String,
    ): List<WorkspaceFileEntry> {
        val workspace = dao.getById(id) ?: return emptyList()
        return runInterruptible(Dispatchers.IO) { backendOf(workspace).listFiles(area, path) }
    }

    suspend fun readText(
        id: String,
        path: String,
    ): String = readFromBackend(id) { it.readText(path) }

    suspend fun writeText(
        id: String,
        path: String,
        text: String,
        overwrite: Boolean,
    ): WorkspaceFileEntry = withBackend(id) { it.writeText(path, text, overwrite) }

    /**
     * 读取文本用于应用内预览/编辑, 支持两个存储区.
     * FILES 区走 [WorkspaceBackend.readText] (自带大小保护); LINUX 区通过 exportFile 读入内存,
     * 因此这里对 LINUX 区显式做大小限制, 避免大文件撑爆内存.
     */
    suspend fun readTextForPreview(
        id: String,
        area: WorkspaceStorageArea,
        path: String,
    ): String = readFromBackend(id) { backend ->
        when (area) {
            WorkspaceStorageArea.FILES -> backend.readText(path)
            WorkspaceStorageArea.LINUX -> {
                val size = backend.fileSize(area, path)
                require(size <= MAX_PREVIEW_BYTES) {
                    "文件过大, 无法预览 ($size bytes)"
                }
                ByteArrayOutputStream().use { out ->
                    backend.exportFile(area, path, out)
                    out.toString(Charsets.UTF_8.name())
                }
            }
        }
    }

    suspend fun importFile(
        id: String,
        area: WorkspaceStorageArea,
        destinationPath: String,
        fileName: String,
        inputStream: InputStream,
    ): WorkspaceFileEntry = withBackend(id) { it.importFile(area, destinationPath, fileName, inputStream) }

    suspend fun createDirectory(
        id: String,
        area: WorkspaceStorageArea,
        path: String,
    ): WorkspaceFileEntry = withBackend(id) { it.createDirectory(area, path) }

    /** 宿主机上可直接访问的文件; 没有本地落点的工作区返回 null */
    suspend fun resolveFile(
        id: String,
        area: WorkspaceStorageArea,
        path: String,
    ): File? = withBackend(id) { it.localFile(area, path) }

    suspend fun exportFile(
        id: String,
        area: WorkspaceStorageArea,
        path: String,
        outputStream: OutputStream,
    ) = readFromBackend(id) { it.exportFile(area, path, outputStream) }

    /** 按环境内绝对路径读取文件大小, 本地工作区支持 /workspace、bind mount 与 Rootfs 内部路径 */
    suspend fun absoluteFileSize(
        id: String,
        path: String,
    ): Long = readFromBackend(id) { it.absoluteFileSize(path) }

    /** 按环境内绝对路径解析宿主机上的文件, 不存在、不是文件或没有本地落点时返回 null */
    suspend fun resolveAbsoluteFile(
        id: String,
        path: String,
    ): File? = withContext(Dispatchers.IO) {
        val workspace = dao.getById(id) ?: return@withContext null
        runCatching { backendOf(workspace).localAbsoluteFile(path) }
            .getOrNull()
            ?.takeIf { it.isFile }
    }

    /** 执行命令实际使用的 shell 路径 */
    suspend fun shell(id: String): String = readFromBackend(id) { it.shell() }

    /** 按环境内绝对路径写入文本; 本地工作区在 Rootfs 内执行 shell 写入, 因此和命令一样支持取消 */
    suspend fun writeAbsoluteText(
        id: String,
        path: String,
        text: String,
        overwrite: Boolean,
    ): WorkspaceFileEntry {
        val workspace = dao.getById(id) ?: error("Workspace not found: $id")
        return runInterruptible(Dispatchers.IO) {
            backendOf(workspace).writeAbsoluteText(path, text, overwrite)
        }
    }

    /** 按环境内绝对路径导出文件内容, 本地工作区支持 /workspace、bind mount 与 Rootfs 内部路径 */
    suspend fun exportAbsoluteFile(
        id: String,
        path: String,
        outputStream: OutputStream,
    ) = readFromBackend(id) { it.exportAbsoluteFile(path, outputStream) }

    suspend fun deleteFile(
        id: String,
        area: WorkspaceStorageArea,
        path: String,
        recursive: Boolean,
    ): Boolean = withContext(Dispatchers.IO) {
        val workspace = dao.getById(id) ?: return@withContext false
        backendOf(workspace).deleteFile(area, path, recursive)
    }

    suspend fun executeCommand(
        id: String,
        command: String,
        cwd: String = "",
        timeoutMillis: Long = WorkspaceManager.DEFAULT_COMMAND_TIMEOUT_MS,
        stdin: ByteArray? = null,
    ): WorkspaceCommandResult {
        val workspace = dao.getById(id) ?: error("Workspace not found: $id")
        // runInterruptible 让协程取消转化为线程中断，从而打断阻塞的 Process.waitFor 并杀掉进程
        return runInterruptible(Dispatchers.IO) {
            backendOf(workspace).executeCommand(command, cwd, timeoutMillis, stdin)
        }
    }

    /** 在后台启动命令并立即返回, 进程的生命周期由调用方管理 */
    suspend fun startBackgroundCommand(
        id: String,
        command: String,
        cwd: String,
        taskId: String,
    ): WorkspaceBackgroundCommand = withBackend(id) { it.startBackgroundCommand(command, cwd, taskId) }

    /**
     * 云沙箱工作区先终止 sandbox 再删除, 失败时抛出异常并保留工作区, 否则 sandbox 会留在用户账号里没人管;
     * [force] 为 true 时跳过终止。
     */
    suspend fun delete(id: String, force: Boolean = false): Boolean {
        val workspace = dao.getById(id) ?: return false
        val chatService = GlobalContext.getOrNull()?.getOrNull<ChatService>()
        // 非云沙箱或强制删除前先经 ChatService 停止并清理活跃会话，防止后台生成中的会话在删库后重新 flush 复活；
        // 云沙箱非强制删除须先成功终止远端 sandbox，避免远端删除失败却提前清掉本地工作区对话。
        if (!workspace.isSandbox() || force) {
            chatService?.deleteConversationsOfWorkspace(id)
        }
        if (workspace.isSandbox()) {
            runInterruptible(Dispatchers.IO) {
                sandboxSessions.delete(
                    workspaceId = id,
                    config = { if (force) null else workspace.sandboxConnection() },
                    remove = { dao.deleteByIdBlocking(id) },
                )
            }
            if (!force) {
                chatService?.deleteConversationsOfWorkspace(id)
            }
        } else {
            dao.deleteById(id)
        }
        conversationRepository?.deleteConversationsOfWorkspace(id)
        withContext(Dispatchers.IO) {
            sshPool.close(id)
            manager.deleteWorkspace(workspace.root)
        }
        cleanupAssistantReferences(id)
        return true
    }

    private suspend fun cleanupAssistantReferences(workspaceId: String) {
        val id = Uuid.parseOrNull(workspaceId) ?: return
        settingsStore.update { settings ->
            settings.copy(assistants = settings.assistants.map { it.withoutWorkspace(id) })
        }
    }

    /** 打开远程工作区的交互式 shell, 阻塞到连接和 shell 都建立好, 不能在主线程调用 */
    fun openRemoteShell(workspace: WorkspaceEntity, columns: Int, rows: Int): RemoteShell =
        when (val backend = backendOf(workspace)) {
            is SshWorkspaceBackend -> backend.openShell(columns, rows)
            is SandboxWorkspaceBackend -> backend.openShell(columns, rows)
            else -> error("Not a remote workspace: ${workspace.id}")
        }

    private fun backendOf(workspace: WorkspaceEntity): WorkspaceBackend =
        when {
            workspace.isSsh() -> {
                val settings = workspace.sshSettings() ?: error("SSH workspace config is missing: ${workspace.id}")
                SshWorkspaceBackend(sshPool, workspace.id, settings.toConnectionConfig())
            }

            workspace.isSandbox() ->
                SandboxWorkspaceBackend(sandboxSessions, workspace.id, workspace.sandboxConnection())

            else -> manager.backend(workspace.root, workspace.shellCompatibilityMode, workspace.extraBindMounts())
        }

    private fun WorkspaceEntity.sandboxConnection(): SandboxConnectionConfig =
        (sandboxSettings() ?: error("Sandbox workspace config is missing: $id")).toConnectionConfig()
            .copy(revision = sandboxConfig.orEmpty())

    private fun SandboxWorkspaceSettings.toConnectionConfig(): SandboxConnectionConfig = when (provider) {
        SandboxProvider.E2B -> SandboxConnectionConfig(
            apiUrl = apiUrl,
            domain = domain,
            apiKey = encryptedApiKey?.let(::decryptSecret) ?: throw SandboxApiKeyMissingException(),
            template = template,
            workspaceDir = workspaceDir,
            idleTimeoutSeconds = idleMinutes * 60,
            autoPause = autoPause,
            publicAccess = publicAccess,
            dialect = if (service == SandboxService.QWEN) SandboxDialect.QWEN else SandboxDialect.E2B,
        )
    }

    private fun SandboxWorkspaceSettings.sameSandboxAs(other: SandboxWorkspaceSettings): Boolean =
        provider == other.provider && apiUrl == other.apiUrl && domain == other.domain &&
            template == other.template && autoPause == other.autoPause &&
            publicAccess == other.publicAccess

    private fun SandboxWorkspaceDraft.toSettings(previous: SandboxWorkspaceSettings?): SandboxWorkspaceSettings {
        val workspaceDir = workspaceDir.trim().trimEnd('/').ifEmpty { "/" }
        require(workspaceDir.startsWith("/")) { "Working directory must be an absolute path" }
        val isQwen = service == SandboxService.QWEN
        require(apiUrl.isNotBlank() && (isQwen || domain.isNotBlank())) { "API URL and domain are required" }
        require(template.isNotBlank()) { "Template is required" }
        require(idleMinutes >= if (isQwen) QWEN_MIN_IDLE_MINUTES else 1) { "Invalid idle time: $idleMinutes" }
        val apiUrl = apiUrl.trim().trimEnd('/')
        return SandboxWorkspaceSettings(
            service = service,
            apiUrl = apiUrl,
            domain = domain.trim(),
            template = template.trim(),
            workspaceDir = workspaceDir,
            idleMinutes = idleMinutes,
            autoPause = autoPause,
            publicAccess = publicAccess,
            encryptedApiKey = apiKey.trim().takeIf { it.isNotEmpty() }?.let(SecretCipher::encrypt)
                // 换了地址就不沿用, 避免把原来的 API Key 发给别的服务
                ?: previous?.takeIf { it.apiUrl == apiUrl }?.encryptedApiKey,
        )
    }

    private fun SshWorkspaceSettings.toConnectionConfig() = SshConnectionConfig(
        host = host,
        port = port,
        username = username,
        authType = authType,
        password = encryptedPassword?.let(::decryptSecret),
        privateKey = encryptedPrivateKey?.let(::decryptSecret),
        passphrase = encryptedPassphrase?.let(::decryptSecret),
        remoteDir = remoteDir,
        hostKey = hostKey,
        jumpHost = jumpHost?.let { jump ->
            SshJumpHostConfig(
                host = jump.host,
                port = jump.port,
                username = jump.username,
                authType = jump.authType,
                password = jump.encryptedPassword?.let(::decryptSecret),
                privateKey = jump.encryptedPrivateKey?.let(::decryptSecret),
                passphrase = jump.encryptedPassphrase?.let(::decryptSecret),
                hostKey = jump.hostKey,
            )
        },
    )

    /** 表单转成持久化配置并加密凭据。编辑时留空的凭据沿用 [previous] 的密文, 规则见 [encryptCredentials] */
    private fun SshWorkspaceDraft.toSettings(previous: SshWorkspaceSettings?): SshWorkspaceSettings {
        val remoteDir = remoteDir.trim().trimEnd('/').ifEmpty { "/" }
        require(remoteDir.startsWith("/")) { "Remote directory must be an absolute path" }
        require(host.isNotBlank()) { "Host is required" }
        require(username.isNotBlank()) { "Username is required" }
        require(port in 1..65535) { "Invalid port: $port" }
        val credentials = encryptCredentials(
            authType = authType,
            password = password,
            privateKey = privateKey,
            passphrase = passphrase,
            previous = previous?.let {
                EncryptedCredentials(it.encryptedPassword, it.encryptedPrivateKey, it.encryptedPassphrase)
            },
        )
        return SshWorkspaceSettings(
            host = host.trim(),
            port = port,
            username = username.trim(),
            authType = authType,
            remoteDir = remoteDir,
            hostKey = hostKey,
            encryptedPassword = credentials.password,
            encryptedPrivateKey = credentials.privateKey,
            encryptedPassphrase = credentials.passphrase,
            jumpHost = jumpHost?.toSettings(previous?.jumpHost),
        )
    }

    private fun SshJumpHostDraft.toSettings(previous: SshJumpHostSettings?): SshJumpHostSettings {
        require(host.isNotBlank()) { "Jump host is required" }
        require(username.isNotBlank()) { "Jump host username is required" }
        require(port in 1..65535) { "Invalid jump host port: $port" }
        val credentials = encryptCredentials(
            authType = authType,
            password = password,
            privateKey = privateKey,
            passphrase = passphrase,
            previous = previous?.let {
                EncryptedCredentials(it.encryptedPassword, it.encryptedPrivateKey, it.encryptedPassphrase)
            },
        )
        return SshJumpHostSettings(
            host = host.trim(),
            port = port,
            username = username.trim(),
            authType = authType,
            hostKey = hostKey,
            encryptedPassword = credentials.password,
            encryptedPrivateKey = credentials.privateKey,
            encryptedPassphrase = credentials.passphrase,
        )
    }

    private class EncryptedCredentials(val password: String?, val privateKey: String?, val passphrase: String?)

    /**
     * 只保留当前认证方式需要的凭据并加密, 留空的沿用 [previous] 的密文;
     * 私钥口令跟随私钥: 换了新私钥就以表单为准, 沿用旧私钥时口令留空也沿用。
     */
    private fun encryptCredentials(
        authType: SshAuthType,
        password: String,
        privateKey: String,
        passphrase: String,
        previous: EncryptedCredentials?,
    ): EncryptedCredentials {
        val keepPrivateKey = privateKey.isBlank()
        return EncryptedCredentials(
            password = if (authType == SshAuthType.PASSWORD) {
                password.takeIf { it.isNotEmpty() }?.let(SecretCipher::encrypt) ?: previous?.password
            } else {
                null
            },
            privateKey = if (authType == SshAuthType.PRIVATE_KEY) {
                privateKey.takeIf { it.isNotBlank() }?.let { SecretCipher.encrypt(it.trim()) } ?: previous?.privateKey
            } else {
                null
            },
            passphrase = when {
                authType != SshAuthType.PRIVATE_KEY -> null
                passphrase.isNotEmpty() -> SecretCipher.encrypt(passphrase)
                keepPrivateKey -> previous?.passphrase
                else -> null
            },
        )
    }

    private fun decryptSecret(value: String): String = try {
        SecretCipher.decrypt(value)
    } catch (e: Exception) {
        throw WorkspaceCredentialsException(e)
    }

    /**
     * 读操作: 取消时中断线程, 远程读取卡在网络上时也能及时返回。
     * 中途放弃没有副作用; 写操作被打断会留下写了一半的文件, 走 [withBackend] 照常执行完。
     */
    private suspend fun <T> readFromBackend(id: String, block: (WorkspaceBackend) -> T): T {
        val workspace = dao.getById(id) ?: error("Workspace not found: $id")
        return try {
            runInterruptible(Dispatchers.IO) { block(backendOf(workspace)) }
        } catch (e: Exception) {
            // 被中断的读取会抛出 JSch 包装过的 IO 异常, 已取消时统一按取消处理, 免得被当成连接失败
            currentCoroutineContext().ensureActive()
            throw e
        }
    }

    private suspend fun <T> withBackend(id: String, block: (WorkspaceBackend) -> T): T =
        withContext(Dispatchers.IO) {
            val workspace = dao.getById(id) ?: error("Workspace not found: $id")
            block(backendOf(workspace))
        }

    private suspend fun restoreShellState(workspace: WorkspaceEntity) {
        updateShellState(workspace.id, workspace.shellStatus)
    }

    private suspend fun updateShellState(
        workspace: WorkspaceEntity,
        shellStatus: String,
    ) = updateShellState(workspace.id, shellStatus)

    private suspend fun updateShellState(
        workspaceId: String,
        shellStatus: String,
    ) {
        dao.updateShellStatus(
            id = workspaceId,
            shellStatus = shellStatus,
            updatedAt = System.currentTimeMillis(),
        )
    }

    companion object {
        private const val TAG = "WorkspaceRepository"
        private const val MAX_PREVIEW_BYTES = 512L * 1024
        private const val PREFS_NAME = "kairos_workspace_bootstrap"
        private const val KEY_DEFAULT_WORKSHOP_BOOTSTRAPPED = "default_workshop_bootstrapped"
    }
}
