package me.rerere.rikkahub.ui.pages.extensions.workspace

import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.OpenableColumns
import android.text.format.DateUtils
import android.webkit.MimeTypeMap
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.StringRes
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.FloatingToolbarDefaults.ScreenOffset
import androidx.compose.material3.HorizontalFloatingToolbar
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import kotlinx.coroutines.delay
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import me.rerere.hugeicons.HugeIcons
import me.rerere.hugeicons.stroke.Add01
import me.rerere.hugeicons.stroke.Alert02
import me.rerere.hugeicons.stroke.ArrowDown01
import me.rerere.hugeicons.stroke.ArrowRight01
import me.rerere.hugeicons.stroke.ArrowTurnBackward
import me.rerere.hugeicons.stroke.ArrowUp01
import me.rerere.hugeicons.stroke.Bash
import me.rerere.hugeicons.stroke.Cancel01
import me.rerere.hugeicons.stroke.CheckList
import me.rerere.hugeicons.stroke.Clock01
import me.rerere.hugeicons.stroke.Code
import me.rerere.hugeicons.stroke.ComputerTerminal01
import me.rerere.hugeicons.stroke.Copy01
import me.rerere.hugeicons.stroke.Delete01
import me.rerere.hugeicons.stroke.File02
import me.rerere.hugeicons.stroke.FileEdit
import me.rerere.hugeicons.stroke.FileExport
import me.rerere.hugeicons.stroke.FileImport
import me.rerere.hugeicons.stroke.FileView
import me.rerere.hugeicons.stroke.FingerPrint
import me.rerere.hugeicons.stroke.CloudServer
import me.rerere.hugeicons.stroke.Folder01
import me.rerere.hugeicons.stroke.FolderAdd
import me.rerere.hugeicons.stroke.FolderOpen
import me.rerere.hugeicons.stroke.MessageAdd01
import me.rerere.hugeicons.stroke.PencilEdit01
import me.rerere.hugeicons.stroke.Refresh01
import me.rerere.hugeicons.stroke.Route01
import me.rerere.hugeicons.stroke.Settings03
import me.rerere.hugeicons.stroke.Share08
import me.rerere.hugeicons.stroke.Sparkles
import me.rerere.hugeicons.stroke.Tick01
import me.rerere.hugeicons.stroke.UserCircle
import me.rerere.hugeicons.stroke.Wrench01
import me.rerere.hugeicons.stroke.Zap
import me.rerere.rikkahub.Screen
import me.rerere.rikkahub.data.ai.tools.WorkspaceFileWriteToolNames
import me.rerere.rikkahub.data.ai.tools.resolveWorkspaceToolApproval
import me.rerere.rikkahub.data.ai.workspace.RpSnapshotSummary
import me.rerere.rikkahub.data.ai.workspace.WorkspaceRpScope
import me.rerere.rikkahub.data.db.entity.WorkspaceEntity
import me.rerere.rikkahub.data.model.Assistant
import me.rerere.rikkahub.data.model.Conversation
import me.rerere.rikkahub.data.model.WorkspaceStorageMount
import me.rerere.rikkahub.data.repository.WorkspaceDefaults
import me.rerere.rikkahub.data.repository.WorkspacePresetInfo
import me.rerere.rikkahub.data.repository.WorkspaceQuickExample
import me.rerere.rikkahub.utils.base64Encode
import kotlin.uuid.Uuid
import androidx.compose.ui.res.stringResource
import me.rerere.rikkahub.R
import me.rerere.rikkahub.ui.components.ai.ExtensionEmptyState
import me.rerere.rikkahub.ui.components.nav.BackButton
import me.rerere.rikkahub.ui.components.ui.CardGroup
import me.rerere.rikkahub.ui.components.ui.CardGroupIcon
import me.rerere.rikkahub.ui.components.ui.ConnectedChoiceButtons
import me.rerere.rikkahub.ui.components.ui.ConnectedChoiceLabel
import me.rerere.rikkahub.ui.components.ui.ImagePreviewDialog
import me.rerere.rikkahub.ui.components.ui.ItemAction
import me.rerere.rikkahub.ui.components.ui.ItemActionMenu
import me.rerere.rikkahub.ui.components.ui.PagerTab
import me.rerere.rikkahub.ui.components.ui.PagerTabs
import me.rerere.rikkahub.ui.components.ui.UIAvatar
import me.rerere.rikkahub.ui.components.ui.cardGroupItemShape
import me.rerere.rikkahub.ui.components.ui.switchItem
import me.rerere.rikkahub.ui.context.LocalNavController
import me.rerere.rikkahub.ui.theme.CustomColors
import me.rerere.rikkahub.utils.fileSizeToString
import me.rerere.rikkahub.utils.navigateToChatPage
import me.rerere.rikkahub.utils.openFile
import me.rerere.rikkahub.utils.writeClipboardText
import me.rerere.ui.components.RikkaConfirmDialog
import me.rerere.workspace.RootfsInstallProgress
import me.rerere.workspace.RootfsInstallStage
import me.rerere.workspace.WorkspaceFileEntry
import me.rerere.workspace.WorkspaceShellStatus
import me.rerere.workspace.WorkspaceStorageArea
import org.koin.androidx.compose.koinViewModel
import org.koin.core.parameter.parametersOf
import java.io.File

private enum class WorkspaceDetailTab(
    override val icon: ImageVector,
    @param:StringRes private val labelRes: Int,
) : PagerTab {
    BASIC(HugeIcons.Settings03, R.string.workspace_detail_tab_basic),
    FILES(HugeIcons.File02, R.string.workspace_detail_tab_files);

    override val label: String
        @Composable get() = stringResource(labelRes)
}

@Composable
fun WorkspaceDetailPage(id: String) {
    val navController = LocalNavController.current
    val vm: WorkspaceDetailVM = koinViewModel(parameters = { parametersOf(id) })
    val state by vm.state.collectAsStateWithLifecycle()
    val allAssistants by vm.allAssistants.collectAsStateWithLifecycle()
    val boundAssistantIds by vm.boundAssistantIds.collectAsStateWithLifecycle()
    val rpScope by vm.rpScope.collectAsStateWithLifecycle()
    val sharedRootfsProgress by vm.sharedRootfsProgress.collectAsStateWithLifecycle()
    val syncMessage by vm.syncMessage.collectAsStateWithLifecycle()
    val presets by vm.presets.collectAsStateWithLifecycle()
    val migratingRootfs by vm.migratingRootfs.collectAsStateWithLifecycle()
    val selectedPresetPath by vm.selectedPresetPath.collectAsStateWithLifecycle()
    val snapshots by vm.snapshots.collectAsStateWithLifecycle()
    val loadingSnapshots by vm.loadingSnapshots.collectAsStateWithLifecycle()
    val restoringSnapshotId by vm.restoringSnapshotId.collectAsStateWithLifecycle()
    val launchingExampleId by vm.launchingExampleId.collectAsStateWithLifecycle()
    val installProgress by vm.installProgress.collectAsStateWithLifecycle()
    val installError by vm.installError.collectAsStateWithLifecycle()
    val settingsError by vm.settingsError.collectAsStateWithLifecycle()
    val pagerState = rememberPagerState { WorkspaceDetailTab.entries.size }
    val scope = rememberCoroutineScope()
    var deleteTarget by remember { mutableStateOf<WorkspaceFileEntry?>(null) }
    var showManageAssistantsDialog by remember { mutableStateOf(false) }
    var showCreatePresetDialog by remember { mutableStateOf(false) }
    var newPresetName by remember { mutableStateOf("") }
    var showSnapshotDialog by remember { mutableStateOf(false) }
    var snapshotDialogShowAll by remember { mutableStateOf(false) }
    var confirmRestoreTarget by remember { mutableStateOf<RpSnapshotSummary?>(null) }
    var showAdvancedEnvDialog by remember { mutableStateOf(false) }
    var showStorageMountsDialog by remember { mutableStateOf(false) }
    var showInstallDialog by remember { mutableStateOf(false) }
    var showCreateFolderDialog by remember { mutableStateOf(false) }
    var previewImageUri by remember { mutableStateOf<String?>(null) }
    val context = LocalContext.current

    LifecycleResumeEffect(id) {
        vm.refreshAll()
        onPauseOrDispose {}
    }

    val openDirectoryInFiles: (String) -> Unit = { targetPath ->
        vm.navigateToDirectory(WorkspaceStorageArea.FILES, targetPath)
        scope.launch {
            pagerState.animateScrollToPage(WorkspaceDetailTab.FILES.ordinal)
        }
    }

    LaunchedEffect(syncMessage) {
        val msg = syncMessage ?: return@LaunchedEffect
        Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
        vm.dismissSyncMessage()
    }
    val filePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments(),
    ) { uris ->
        vm.importFiles(uris, context.contentResolver)
    }
    var exportTarget by remember { mutableStateOf<WorkspaceFileEntry?>(null) }
    val exportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("*/*"),
    ) { uri ->
        val entry = exportTarget.also { exportTarget = null } ?: return@rememberLauncherForActivityResult
        if (uri == null) return@rememberLauncherForActivityResult
        vm.exportFile(entry, uri, context.contentResolver)
    }
    val directoryExportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree(),
    ) { uri ->
        vm.exportFilesToDirectory(uri, context.contentResolver)
    }

    val onFilesTab = pagerState.currentPage == WorkspaceDetailTab.FILES.ordinal
    val effectiveInstallProgress = installProgress ?: sharedRootfsProgress
    val sandboxState by vm.sandboxState.collectAsStateWithLifecycle()

    LifecycleResumeEffect(vm) {
        vm.onResume()
        onPauseOrDispose {}
    }
    LaunchedEffect(onFilesTab) {
        // 打开文件页可能唤醒了沙箱, 切回来时更新状态
        if (onFilesTab) vm.onFilesTabOpened() else vm.refreshSandboxStatus()
    }

    BackHandler(enabled = onFilesTab && state.path.isNotBlank()) {
        vm.goUp()
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = state.workspace?.name ?: stringResource(R.string.workspace_detail_title),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                },
                navigationIcon = { BackButton() },
                actions = {
                    if (onFilesTab) {
                        IconButton(
                            onClick = { filePicker.launch(arrayOf("*/*")) },
                            enabled = !state.importing,
                        ) {
                            Icon(
                                HugeIcons.FileImport,
                                contentDescription = stringResource(R.string.workspace_detail_import_file),
                            )
                        }
                    }
                    IconButton(
                        onClick = {
                            navigateToChatPage(
                                navigator = navController,
                                chatId = Uuid.random(),
                                workspaceId = id,
                                workspacePreset = selectedPresetPath,
                            )
                        }
                    ) {
                        Icon(HugeIcons.MessageAdd01, contentDescription = "打开工坊对话")
                    }
                    IconButton(
                        onClick = {
                            // 不在文件页时只查状态, 不启动沙箱
                            if (state.workspace?.isSandbox() == true && !onFilesTab) {
                                vm.refreshSandboxStatus()
                            } else {
                                vm.refreshAll()
                            }
                        },
                    ) {
                        Icon(HugeIcons.Refresh01, contentDescription = null)
                    }
                    if (state.workspace?.supportsTerminal() == true) {
                        IconButton(onClick = { navController.navigate(Screen.WorkspaceTerminal(id)) }) {
                            Icon(HugeIcons.ComputerTerminal01, contentDescription = null)
                        }
                    }
                },
                colors = CustomColors.topBarColors,
            )
        },
        containerColor = CustomColors.topBarColors.containerColor,
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .consumeWindowInsets(innerPadding),
        ) {
            PagerTabs(
                pagerState = pagerState,
                tabs = WorkspaceDetailTab.entries,
                modifier = Modifier.padding(vertical = 4.dp),
                contentPadding = PaddingValues(horizontal = 16.dp),
            )

            HorizontalPager(
                state = pagerState,
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
            ) { page ->
                when (WorkspaceDetailTab.entries[page]) {
                    WorkspaceDetailTab.BASIC -> WorkspaceBasicPage(
                        workspace = state.workspace,
                        allAssistants = allAssistants,
                        boundAssistantIds = boundAssistantIds,
                        rpScope = rpScope,
                        presets = presets,
                        selectedPresetPath = selectedPresetPath,
                        launchingExampleId = launchingExampleId,
                        usesSharedRootfs = state.usesSharedRootfs,
                        hasOwnRootfs = state.hasOwnRootfs,
                        pythonAvailable = state.pythonAvailable,
                        migratingRootfs = migratingRootfs,
                        installProgress = effectiveInstallProgress,
                        onManageAssistants = { showManageAssistantsDialog = true },
                        onOpenAssistantMemory = { assistant ->
                            navController.navigate(Screen.AssistantMemory(assistant.id.toString()))
                        },
                        onOpenAssistantDetail = { assistant ->
                            navController.navigate(Screen.AssistantDetail(assistant.id.toString()))
                        },
                        onOpenScopedSnapshots = {
                            snapshotDialogShowAll = false
                            showSnapshotDialog = true
                            vm.loadSnapshots(scopedOnly = true)
                        },
                        onOpenAllSnapshots = {
                            snapshotDialogShowAll = true
                            showSnapshotDialog = true
                            vm.loadSnapshots(scopedOnly = false)
                        },
                        onSelectPreset = vm::selectPreset,
                        onEditPreset = { preset ->
                            navController.navigate(
                                Screen.WorkspaceFileEditor(id, WorkspaceStorageArea.FILES.name, preset.relativePath)
                            )
                        },
                        onCreatePreset = {
                            newPresetName = ""
                            showCreatePresetDialog = true
                        },
                        onLaunchQuickExample = { example ->
                            vm.startQuickExampleConversation(example) { convId, presetPath ->
                                navigateToChatPage(
                                    navigator = navController,
                                    chatId = convId,
                                    workspaceId = id,
                                    workspacePreset = presetPath,
                                )
                            }
                        },
                        onOpenDirectoryInFiles = openDirectoryInFiles,
                        onOpenWebServerSettings = { navController.navigate(Screen.SettingWeb) },
                        onOpenTerminal = { navController.navigate(Screen.WorkspaceTerminal(id)) },
                        onMigrateToSharedRootfs = { vm.migrateToSharedRootfs(context) },
                        onOpenAdvancedEnv = { showAdvancedEnvDialog = true },
                        onOpenStorageMounts = { showStorageMountsDialog = true },
                        onEditSsh = { navController.navigate(Screen.WorkspaceSshEditor(id)) },
                        sandboxState = sandboxState,
                        onPauseSandbox = vm::pauseSandbox,
                        onResetSandbox = vm::resetSandbox,
                        onEditSandbox = { navController.navigate(Screen.WorkspaceSandboxEditor(id)) },
                    )

                    WorkspaceDetailTab.FILES -> WorkspaceFilesPage(
                        state = state,
                        isActive = onFilesTab,
                        onSelectArea = vm::selectArea,
                        onGoUp = vm::goUp,
                        onCreateFolder = { showCreateFolderDialog = true },
                        onResolveImage = { entry, area -> vm.resolveImageFile(entry, area) },
                        onOpen = { entry ->
                            when {
                                entry.isDirectory -> vm.open(entry)

                                entry.name.substringAfterLast('.').equals("svg", ignoreCase = true) ->
                                    navController.navigate(
                                        Screen.WorkspaceFileEditor(id, state.area.name, entry.path)
                                    )

                                else -> when (entry.detectFileType()) {
                                    WorkspaceFileType.TEXT -> navController.navigate(
                                        Screen.WorkspaceFileEditor(id, state.area.name, entry.path)
                                    )

                                    WorkspaceFileType.IMAGE -> vm.exportToCacheFile(entry, context.cacheDir) { file ->
                                        // 传绝对路径 (而非 content:// URI): Coil 可直接加载,
                                        // 预览弹窗的保存按钮 saveMessageImage 只认 "/" 开头路径, content URI 会报错
                                        previewImageUri = file.absolutePath
                                    }

                                    WorkspaceFileType.OTHER -> vm.exportToCacheFile(entry, context.cacheDir) { file ->
                                        runCatching { context.openFile(file) }
                                    }
                                }
                            }
                        },
                        onDelete = { deleteTarget = it },
                        onBatchExport = { entries ->
                            if (vm.prepareBatchExport(entries)) directoryExportLauncher.launch(null)
                        },
                        onExport = { entry ->
                            exportTarget = entry
                            exportLauncher.launch(entry.name)
                        },
                        onShare = { entry ->
                            vm.exportToCacheFile(entry, context.cacheDir) { file ->
                                val uri = FileProvider.getUriForFile(
                                    context,
                                    "${context.packageName}.fileprovider",
                                    file,
                                )
                                val intent = Intent(Intent.ACTION_SEND).apply {
                                    type = "application/octet-stream"
                                    putExtra(Intent.EXTRA_STREAM, uri)
                                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                }
                                context.startActivity(Intent.createChooser(intent, null))
                            }
                        },
                    )
                }
            }
        }
    }

    state.exportResult?.let { result ->
        TransferResultDialog(
            title = stringResource(R.string.workspace_detail_export_result),
            summary = stringResource(R.string.workspace_detail_exported_count, result.succeeded, result.total),
            failures = result.failures,
            onDismiss = vm::dismissExportResult,
        )
    }

    state.importResult?.let { result ->
        TransferResultDialog(
            title = stringResource(R.string.workspace_detail_import_result),
            summary = stringResource(R.string.workspace_detail_imported_count, result.succeeded, result.total),
            failures = result.failures,
            onDismiss = vm::dismissImportResult,
        )
    }

    if (showCreateFolderDialog) {
        CreateFolderDialog(
            onDismiss = { showCreateFolderDialog = false },
            onConfirm = { name ->
                vm.createDirectory(name)
                showCreateFolderDialog = false
            },
        )
    }

    state.workspace?.let { workspace ->
        if (showInstallDialog) {
            InstallRootfsDialog(
                workspace = workspace,
                onDismiss = { showInstallDialog = false },
                onConfirm = { url ->
                    vm.installRootfs(url)
                    showInstallDialog = false
                },
            )
        }
    }

    installError?.let { message ->
        AlertDialog(
            onDismissRequest = vm::dismissInstallError,
            title = { Text(stringResource(R.string.workspace_detail_rootfs_install_failed)) },
            text = { Text(message.ifBlank { stringResource(R.string.workspace_detail_rootfs_install_failed) }) },
            confirmButton = {
                TextButton(onClick = vm::dismissInstallError) {
                    Text(stringResource(R.string.common_confirm))
                }
            },
        )
    }

    settingsError?.let { message ->
        AlertDialog(
            onDismissRequest = vm::dismissSettingsError,
            title = { Text(stringResource(R.string.workspace_detail_settings_save_failed)) },
            text = { Text(message.ifBlank { stringResource(R.string.workspace_detail_settings_save_failed) }) },
            confirmButton = {
                TextButton(onClick = vm::dismissSettingsError) {
                    Text(stringResource(R.string.common_confirm))
                }
            },
        )
    }

    previewImageUri?.let { uri ->
        ImagePreviewDialog(
            images = listOf(uri),
            onDismissRequest = { previewImageUri = null },
        )
    }

    deleteTarget?.let { entry ->
        RikkaConfirmDialog(
            show = true,
            title = if (entry.isDirectory) stringResource(R.string.workspace_detail_delete_directory) else stringResource(R.string.workspace_detail_delete_file),
            confirmText = stringResource(R.string.common_delete),
            dismissText = stringResource(R.string.common_cancel),
            onConfirm = {
                vm.delete(entry)
                deleteTarget = null
            },
            onDismiss = { deleteTarget = null },
        ) {
            Text(stringResource(R.string.workspace_detail_will_delete, entry.path))
        }
    }

    if (showManageAssistantsDialog) {
        ManageBoundAssistantsDialog(
            workspaceId = id,
            allAssistants = allAssistants,
            initialSelectedIds = boundAssistantIds,
            onDismiss = { showManageAssistantsDialog = false },
            onConfirm = { selectedIds ->
                showManageAssistantsDialog = false
                vm.updateBoundAssistants(selectedIds)
            },
        )
    }

    if (showSnapshotDialog) {
        SnapshotListDialog(
            title = if (snapshotDialogShowAll) "历史快照管理" else "快照回滚",
            showAllCharacters = snapshotDialogShowAll,
            snapshots = snapshots,
            loading = loadingSnapshots,
            restoringSnapshotId = restoringSnapshotId,
            onRefresh = { vm.loadSnapshots(scopedOnly = !snapshotDialogShowAll) },
            onRequestRestore = { confirmRestoreTarget = it },
            onDismiss = { showSnapshotDialog = false },
        )
    }

    confirmRestoreTarget?.let { target ->
        RikkaConfirmDialog(
            show = true,
            title = "恢复快照",
            confirmText = stringResource(R.string.common_confirm),
            dismissText = stringResource(R.string.common_cancel),
            onConfirm = {
                confirmRestoreTarget = null
                vm.restoreSnapshot(target.id) {
                    vm.loadSnapshots(scopedOnly = !snapshotDialogShowAll)
                }
            },
            onDismiss = { confirmRestoreTarget = null },
        ) {
            Text(
                "确定将「${target.assistantName}」恢复到 ${snapshotRelativeTime(target.createdAt)}（${snapshotReasonLabel(target.reason)}）的状态吗？" +
                    "角色记忆、关系图谱与设定将覆盖回滚至该快照。",
            )
        }
    }

    if (showAdvancedEnvDialog) {
        AdvancedWorkspaceEnvDialog(
            workspace = state.workspace,
            usesSharedRootfs = state.usesSharedRootfs,
            hasOwnRootfs = state.hasOwnRootfs,
            migratingRootfs = migratingRootfs,
            installProgress = effectiveInstallProgress,
            onInstallRootfs = {
                showAdvancedEnvDialog = false
                showInstallDialog = true
            },
            onToolApprovalChange = vm::setToolApproval,
            onShellCompatibilityModeChange = vm::setShellCompatibilityMode,
            onDismiss = { showAdvancedEnvDialog = false },
        )
    }

    if (showStorageMountsDialog) {
        WorkspaceStorageMountDialog(
            workspace = state.workspace,
            onMountsChange = vm::setStorageMounts,
            onDismiss = { showStorageMountsDialog = false },
        )
    }

    if (showCreatePresetDialog) {
        AlertDialog(
            onDismissRequest = { showCreatePresetDialog = false },
            title = { Text("新建白盒 Agent 预设") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "会在 /workspace/presets/ 生成对应 .md 文件，创建后可直接编辑，也支持随时在工坊对话顶栏切换。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    OutlinedTextField(
                        value = newPresetName,
                        onValueChange = { newPresetName = it },
                        label = { Text("预设名称（如：恋爱线审稿 / 战力裁判）") },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                    )
                }
            },
            confirmButton = {
                TextButton(
                    enabled = newPresetName.isNotBlank(),
                    onClick = {
                        val name = newPresetName.trim()
                        showCreatePresetDialog = false
                        vm.createCustomPreset(name) { created ->
                            navController.navigate(
                                Screen.WorkspaceFileEditor(id, WorkspaceStorageArea.FILES.name, created.relativePath)
                            )
                        }
                    },
                ) {
                    Text("创建并编辑")
                }
            },
            dismissButton = {
                TextButton(onClick = { showCreatePresetDialog = false }) {
                    Text(stringResource(R.string.common_cancel))
                }
            },
        )
    }
}

@Composable
private fun ManageBoundAssistantsDialog(
    workspaceId: String,
    allAssistants: List<Assistant>,
    initialSelectedIds: Set<Uuid>,
    onDismiss: () -> Unit,
    onConfirm: (Set<Uuid>) -> Unit,
) {
    var selected by remember(initialSelectedIds) { mutableStateOf(initialSelectedIds) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("管理关联角色") },
        text = {
            if (allAssistants.isEmpty()) {
                Text(
                    text = "当前暂无可选角色，请先在角色页创建角色。",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = "勾选后，本项目会优先聚焦所选角色；若全部不勾选，则默认互通全部角色。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    allAssistants.forEach { assistant ->
                        val checked = assistant.id in selected
                        val boundElsewhere = assistant.workspaceId != null &&
                            assistant.workspaceId.toString() != workspaceId
                        Surface(
                            onClick = {
                                selected = if (checked) selected - assistant.id else selected + assistant.id
                            },
                            shape = RoundedCornerShape(14.dp),
                            color = if (checked) {
                                MaterialTheme.colorScheme.secondaryContainer
                            } else {
                                MaterialTheme.colorScheme.surfaceContainerLow
                            },
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Checkbox(
                                    checked = checked,
                                    onCheckedChange = null,
                                )
                                UIAvatar(
                                    name = assistant.name.ifBlank { "未命名角色" },
                                    value = assistant.avatar,
                                    modifier = Modifier.size(34.dp),
                                    onUpdate = null,
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = assistant.name.ifBlank { "未命名角色" },
                                        style = MaterialTheme.typography.bodyLarge,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    val statusText = buildString {
                                        append(if (assistant.enableMemory) "记忆已开启" else "记忆未开启")
                                        if (boundElsewhere) append(" · 当前已绑定其他项目（勾选将改绑至本项目）")
                                    }
                                    Text(
                                        text = statusText,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(selected) }) {
                Text(stringResource(R.string.common_confirm))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.common_cancel))
            }
        },
    )
}

@Composable
private fun WorkspaceSectionTitle(
    title: String,
    subtitle: String,
) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(title)
        Text(
            text = subtitle,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

private fun snapshotReasonLabel(reason: String): String = when (reason.trim().lowercase()) {
    "auto_dream" -> "自动做梦前"
    "manual_dream" -> "手动做梦前"
    "web_api_bundle_update" -> "局域网直连修改前"
    "manual" -> "手动快照"
    else -> reason.ifBlank { "自动快照" }
}

private fun snapshotRelativeTime(time: Long): String = DateUtils.getRelativeTimeSpanString(
    time,
    System.currentTimeMillis(),
    DateUtils.MINUTE_IN_MILLIS,
    DateUtils.FORMAT_ABBREV_MONTH,
).toString()

@Composable
private fun SnapshotListDialog(
    title: String,
    showAllCharacters: Boolean,
    snapshots: List<RpSnapshotSummary>,
    loading: Boolean,
    restoringSnapshotId: String?,
    onRefresh: () -> Unit,
    onRequestRestore: (RpSnapshotSummary) -> Unit,
    onDismiss: () -> Unit,
) {
    val characterNames = remember(snapshots) {
        snapshots.map { it.assistantName.ifBlank { "未命名角色" } }.distinct()
    }
    var selectedCharacter by remember(showAllCharacters, snapshots) {
        mutableStateOf<String?>(null)
    }
    val filteredSnapshots = remember(snapshots, selectedCharacter) {
        if (selectedCharacter == null) snapshots
        else snapshots.filter { it.assistantName.ifBlank { "未命名角色" } == selectedCharacter }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 420.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                if (loading) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 24.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        LoadingIndicator()
                    }
                } else if (snapshots.isEmpty()) {
                    Text(
                        text = "暂无自动快照记录。每次做梦整理或 AI 修改角色卡、记忆、图谱、世界书前，系统会自动留存回滚点。",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    if (showAllCharacters && characterNames.size > 1) {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            FilterChip(
                                selected = selectedCharacter == null,
                                onClick = { selectedCharacter = null },
                                label = { Text("全部 (${snapshots.size})") },
                            )
                            characterNames.forEach { name ->
                                val count = snapshots.count { it.assistantName.ifBlank { "未命名角色" } == name }
                                FilterChip(
                                    selected = selectedCharacter == name,
                                    onClick = { selectedCharacter = name },
                                    label = { Text("$name ($count)") },
                                )
                            }
                        }
                    }
                    filteredSnapshots.forEach { snapshot ->
                        val isRestoring = restoringSnapshotId == snapshot.id
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerLow,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Column(
                                    modifier = Modifier.weight(1f),
                                    verticalArrangement = Arrangement.spacedBy(3.dp),
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    ) {
                                        Text(
                                            text = snapshot.assistantName.ifBlank { "未命名角色" },
                                            style = MaterialTheme.typography.bodyMedium,
                                            fontWeight = FontWeight.Medium,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        Surface(
                                            shape = CircleShape,
                                            color = MaterialTheme.colorScheme.secondaryContainer,
                                        ) {
                                            Text(
                                                text = snapshotReasonLabel(snapshot.reason),
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSecondaryContainer,
                                                modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                                            )
                                        }
                                    }
                                    Text(
                                        text = "${snapshotRelativeTime(snapshot.createdAt)} · 记忆 ${snapshot.memoryFileCount} · 节点 ${snapshot.graphNodeCount} · 关系 ${snapshot.graphEdgeCount}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                FilledTonalButton(
                                    enabled = restoringSnapshotId == null,
                                    onClick = { onRequestRestore(snapshot) },
                                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                                ) {
                                    Text(if (isRestoring) "恢复中…" else "恢复")
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("关闭")
            }
        },
        dismissButton = {
            TextButton(enabled = !loading, onClick = onRefresh) {
                Text("刷新")
            }
        },
    )
}

@Composable
private fun AdvancedWorkspaceEnvDialog(
    workspace: WorkspaceEntity?,
    usesSharedRootfs: Boolean,
    hasOwnRootfs: Boolean,
    migratingRootfs: Boolean,
    installProgress: RootfsInstallProgress?,
    onInstallRootfs: () -> Unit,
    onToolApprovalChange: (String, Boolean) -> Unit,
    onShellCompatibilityModeChange: (Boolean) -> Unit,
    onDismiss: () -> Unit,
) {
    val shellStatus = workspace?.shellStatus
    val hasRootfs = workspace?.capabilities()?.rootfs ?: true
    val installing = installProgress != null || shellStatus == WorkspaceShellStatus.INSTALLING.name || migratingRootfs
    val rootfsReady = shellStatus == WorkspaceShellStatus.READY.name
    val installButtonText = when {
        migratingRootfs -> "正在迁移至共享底座…"
        installing -> stringResource(R.string.workspace_detail_installing)
        rootfsReady && usesSharedRootfs -> "重装 / 自定义更换底座"
        rootfsReady -> stringResource(R.string.workspace_detail_reinstall_rootfs)
        else -> stringResource(R.string.workspace_detail_install_rootfs)
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("工具审批与高级环境") },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 460.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (hasRootfs) {
                    CardGroup(title = { Text(stringResource(R.string.workspace_detail_enable_shell)) }) {
                        formItem(
                            headlineContent = { Text(stringResource(R.string.workspace_detail_area_rootfs)) },
                            supportingContent = {
                                Text(
                                    when {
                                        hasOwnRootfs -> "当前仍存在旧版独立 Linux 底座，建议优先在上一层迁移至共享底座。"
                                        usesSharedRootfs -> "内置共享 Ubuntu 底座随 App 更新自动维护，平时无需手动操作；仅在需要自定义下载其他 Rootfs 包时点击下方按钮。"
                                        else -> stringResource(R.string.workspace_detail_enable_shell_desc)
                                    }
                                )
                            },
                            leadingContent = { CardGroupIcon(HugeIcons.Bash) },
                        ) {
                            Button(
                                onClick = onInstallRootfs,
                                enabled = workspace != null && !installing,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text(installButtonText)
                            }
                            installProgress?.let { RootfsProgress(it) }
                        }
                        switchItem(
                            checked = workspace?.shellCompatibilityMode ?: false,
                            onCheckedChange = onShellCompatibilityModeChange,
                            enabled = workspace != null,
                            supportingContent = {
                                Text(stringResource(R.string.workspace_detail_compatibility_mode_desc))
                            },
                            leadingContent = { CardGroupIcon(HugeIcons.Wrench01) },
                            headlineContent = { Text(stringResource(R.string.workspace_detail_compatibility_mode)) },
                        )
                    }
                }
                WorkspaceToolApprovalCard(
                    workspace = workspace,
                    onToolApprovalChange = onToolApprovalChange,
                )
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("完成")
            }
        },
    )
}

@Composable
private fun QuickExampleCard(
    example: WorkspaceQuickExample,
    launching: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    val isNative = example.badge.contains("原生")
    val badgeContainer = if (isNative) {
        MaterialTheme.colorScheme.primaryContainer
    } else {
        MaterialTheme.colorScheme.tertiaryContainer
    }
    val badgeContent = if (isNative) {
        MaterialTheme.colorScheme.onPrimaryContainer
    } else {
        MaterialTheme.colorScheme.onTertiaryContainer
    }

    Surface(
        onClick = onClick,
        enabled = enabled,
        shape = RoundedCornerShape(18.dp),
        color = CustomColors.listItemColors.containerColor,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            CardGroupIcon(
                icon = if (isNative) HugeIcons.Zap else HugeIcons.Code,
                containerColor = badgeContainer,
                contentColor = badgeContent,
            )
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                    itemVerticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = example.title,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Medium,
                    )
                    Surface(
                        shape = CircleShape,
                        color = badgeContainer,
                        contentColor = badgeContent,
                    ) {
                        Text(
                            text = example.badge,
                            style = MaterialTheme.typography.labelSmall,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                            maxLines = 1,
                        )
                    }
                }
                Text(
                    text = example.summary,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (launching) {
                LoadingIndicator(modifier = Modifier.size(20.dp))
            } else {
                Icon(
                    HugeIcons.ArrowRight01,
                    contentDescription = "运行示例",
                    modifier = Modifier.size(18.dp),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

private fun whiteboxDirectoryHint(entry: WorkspaceFileEntry): String? {
    if (!entry.isDirectory) return null
    val normalized = entry.path.trim('/').replace('\\', '/')
    return when (normalized) {
        "presets" -> "Agent 预设 · 可编辑提示词 (.md)"
        "scripts" -> "脚本轮子 · 可复用 Python / Shell 脚本"
        "exports" -> "导出成果 · 编译与生成产物"
        else -> null
    }
}

@Composable
private fun WorkspaceBasicPage(
    workspace: WorkspaceEntity?,
    allAssistants: List<Assistant>,
    boundAssistantIds: Set<Uuid>,
    rpScope: WorkspaceRpScope,
    presets: List<WorkspacePresetInfo>,
    selectedPresetPath: String,
    launchingExampleId: String?,
    usesSharedRootfs: Boolean,
    hasOwnRootfs: Boolean,
    pythonAvailable: Boolean,
    migratingRootfs: Boolean,
    installProgress: RootfsInstallProgress?,
    onManageAssistants: () -> Unit,
    onOpenAssistantMemory: (Assistant) -> Unit,
    onOpenAssistantDetail: (Assistant) -> Unit,
    onOpenScopedSnapshots: () -> Unit,
    onOpenAllSnapshots: () -> Unit,
    onSelectPreset: (String) -> Unit,
    onEditPreset: (WorkspacePresetInfo) -> Unit,
    onCreatePreset: () -> Unit,
    onLaunchQuickExample: (WorkspaceQuickExample) -> Unit,
    onOpenDirectoryInFiles: (String) -> Unit,
    onOpenWebServerSettings: () -> Unit,
    onOpenTerminal: () -> Unit,
    onMigrateToSharedRootfs: () -> Unit,
    onOpenAdvancedEnv: () -> Unit,
    onOpenStorageMounts: () -> Unit,
    onEditSsh: () -> Unit,
    sandboxState: SandboxUiState,
    onPauseSandbox: () -> Unit,
    onResetSandbox: () -> Unit,
    onEditSandbox: () -> Unit,
) {
    val hasLocalFiles = workspace?.capabilities()?.localFiles ?: true
    val boundAssistants = remember(allAssistants, boundAssistantIds) {
        allAssistants.filter { it.id in boundAssistantIds }
    }
    val displayedAssistants = if (boundAssistants.isNotEmpty()) boundAssistants else rpScope.assistants
    val roleSectionSubtitle = when {
        allAssistants.isEmpty() -> "当前可管理全部角色（暂无角色，创建后可在此绑定）"
        boundAssistants.isNotEmpty() -> "已绑定 ${boundAssistants.size} 个角色 · 点击卡片直达记忆与关系图谱"
        else -> "未绑定特定角色 · 当前可管理全部角色（${allAssistants.size} 个）"
    }

    val shellStatus = workspace?.shellStatus
    val hasRootfs = workspace?.capabilities()?.rootfs ?: true
    val installing = installProgress != null || shellStatus == WorkspaceShellStatus.INSTALLING.name || migratingRootfs
    val rootfsReady = shellStatus == WorkspaceShellStatus.READY.name
    val pythonTag = when {
        !rootfsReady -> ""
        pythonAvailable -> " · 含 Python 3"
        else -> " · 未检测到 Python 3"
    }
    val quickExamples = remember { WorkspaceDefaults.quickExamples }
    var advancedExpanded by rememberSaveable(workspace?.id) { mutableStateOf(false) }
    val showStorageMountEntry = hasRootfs && canUseStorageMounts()
    val storageMounts = workspace?.storageMountList().orEmpty()
    var hasAllFilesAccess by remember { mutableStateOf(hasAllFilesAccessPermission()) }
    LifecycleResumeEffect(Unit) {
        hasAllFilesAccess = hasAllFilesAccessPermission()
        onPauseOrDispose { }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        if (workspace?.isSsh() == true) {
            item {
                SshConnectionCard(workspace = workspace, onEdit = onEditSsh)
            }
        }
        if (workspace?.isSandbox() == true) {
            item {
                WorkspaceSandboxCard(
                    workspace = workspace,
                    state = sandboxState,
                    onPause = onPauseSandbox,
                    onReset = onResetSandbox,
                    onEdit = onEditSandbox,
                )
            }
        }
        // 顶部醒目提醒：检测到旧版独立 Linux 底座时，一进页面直接告知，避免藏在底部折叠区
        if (hasRootfs && hasOwnRootfs) {
            item {
                Surface(
                    shape = RoundedCornerShape(20.dp),
                    color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.7f),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Icon(
                                imageVector = HugeIcons.Alert02,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSecondaryContainer,
                                modifier = Modifier.size(20.dp),
                            )
                            Text(
                                text = "检测到旧版独立 Linux 底座$pythonTag",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSecondaryContainer,
                            )
                        }
                        Text(
                            text = "新版已改为所有项目共用一套内置共享 Ubuntu 底座。清理旧独立副本可释放手机存储空间，不会删除你的角色卡、对话、记忆或工作区文件。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.9f),
                        )
                        FilledTonalButton(
                            onClick = onMigrateToSharedRootfs,
                            enabled = workspace != null && !installing,
                        ) {
                            Text(if (migratingRootfs) "正在清理并切回共享底座…" else "一键清理旧版独立底座")
                        }
                    }
                }
            }
        }

        // 区块 1：绑定的角色（给人看的，打开就懂）
        item {
            CardGroup(
                title = {
                    WorkspaceSectionTitle(
                        title = "绑定的角色",
                        subtitle = roleSectionSubtitle,
                    )
                },
            ) {
                if (displayedAssistants.isEmpty()) {
                    item(
                        headlineContent = { Text("当前可管理全部角色") },
                        supportingContent = { Text("创建角色后，可在此多选绑定本项目聚焦协作的角色") },
                        leadingContent = { CardGroupIcon(HugeIcons.UserCircle) },
                    )
                } else {
                    displayedAssistants.forEach { assistant ->
                        val isExplicitBound = assistant.id in boundAssistantIds
                        val statusLine = buildString {
                            append(if (isExplicitBound) "已绑定本项目" else "可管理全部角色")
                            append(" · ")
                            append(if (assistant.enableMemory) "记忆已开启" else "记忆未开启")
                        }
                        item(
                            onClick = { onOpenAssistantMemory(assistant) },
                            headlineContent = { Text(assistant.name.ifBlank { "未命名角色" }) },
                            supportingContent = { Text(statusLine) },
                            leadingContent = {
                                UIAvatar(
                                    name = assistant.name.ifBlank { "未命名角色" },
                                    value = assistant.avatar,
                                    modifier = Modifier.size(40.dp),
                                    onUpdate = null,
                                )
                            },
                            trailingContent = {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    IconButton(onClick = { onOpenAssistantDetail(assistant) }) {
                                        Icon(
                                            HugeIcons.Settings03,
                                            contentDescription = "角色设置",
                                            modifier = Modifier.size(18.dp),
                                        )
                                    }
                                    Icon(
                                        HugeIcons.ArrowRight01,
                                        contentDescription = "打开记忆与图谱",
                                        modifier = Modifier.size(18.dp),
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            },
                        )
                    }
                }
                item(
                    onClick = onManageAssistants,
                    headlineContent = { Text("管理绑定角色") },
                    supportingContent = { Text("多选绑定或解绑本项目关联的角色") },
                    leadingContent = { CardGroupIcon(HugeIcons.Add01) },
                )
                item(
                    onClick = onOpenScopedSnapshots,
                    headlineContent = { Text("快照回滚") },
                    supportingContent = {
                        Text(
                            if (boundAssistants.isNotEmpty()) {
                                "查看本项目绑定角色最近的自动快照，支持一键恢复"
                            } else {
                                "查看全部角色最近的自动快照，支持一键恢复"
                            }
                        )
                    },
                    leadingContent = { CardGroupIcon(HugeIcons.ArrowTurnBackward) },
                    trailingContent = {
                        Icon(
                            HugeIcons.ArrowRight01,
                            contentDescription = "打开快照回滚",
                            modifier = Modifier.size(18.dp),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    },
                )
            }
        }

        // 区块 2：Agent 预设
        if (hasLocalFiles) {
            item {
                CardGroup(
                    title = {
                        WorkspaceSectionTitle(
                            title = "Agent 预设",
                            subtitle = "干不同活一键切换，也可自己新建或直接让 AI 帮你改。",
                        )
                    },
                ) {
                    presets.forEach { preset ->
                        val isSelected = preset.relativePath == selectedPresetPath
                        item(
                            onClick = { onSelectPreset(preset.relativePath) },
                            headlineContent = { Text(preset.name) },
                            supportingContent = {
                                Text(
                                    preset.description.ifBlank { preset.relativePath },
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            },
                            leadingContent = { CardGroupIcon(HugeIcons.Sparkles) },
                            trailingContent = {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    if (isSelected) {
                                        Icon(
                                            HugeIcons.Tick01,
                                            contentDescription = "当前默认预设",
                                            modifier = Modifier.size(18.dp),
                                            tint = MaterialTheme.colorScheme.primary,
                                        )
                                    }
                                    IconButton(onClick = { onEditPreset(preset) }) {
                                        Icon(
                                            HugeIcons.PencilEdit01,
                                            contentDescription = "编辑预设",
                                            modifier = Modifier.size(18.dp),
                                        )
                                    }
                                }
                            },
                        )
                    }
                    item(
                        onClick = onCreatePreset,
                        headlineContent = { Text("新建预设") },
                        supportingContent = { Text("在 presets/ 下创建自定义 Agent 预设 (.md)") },
                        leadingContent = { CardGroupIcon(HugeIcons.Add01) },
                    )
                }
            }

            // 区块 3：开箱实战示例（4 张快捷示例卡）
            item {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    WorkspaceSectionTitle(
                        title = "开箱实战示例",
                        subtitle = "点一张卡片即自动切换推荐预设、新开对话并直接开跑。",
                    )
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        quickExamples.forEach { example ->
                            QuickExampleCard(
                                example = example,
                                launching = launchingExampleId == example.id,
                                enabled = launchingExampleId == null,
                                onClick = { onLaunchQuickExample(example) },
                            )
                        }
                    }
                }
            }
        }

        // 底部折叠/次级区：「AI 工作区与高级（透明白盒）」
        item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Surface(
                    onClick = { advancedExpanded = !advancedExpanded },
                    shape = RoundedCornerShape(18.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        CardGroupIcon(HugeIcons.Settings03)
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            Text(
                                text = "AI 工作区与高级（透明白盒）",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Medium,
                            )
                            Text(
                                text = "以下规则与脚本主要供 AI 阅读和执行，平时直接在对话中指挥 AI 修改即可，也可随时点开查看或编辑。",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Icon(
                            imageVector = if (advancedExpanded) HugeIcons.ArrowUp01 else HugeIcons.ArrowDown01,
                            contentDescription = if (advancedExpanded) "收起" else "展开",
                            modifier = Modifier.size(20.dp),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }

                AnimatedVisibility(visible = advancedExpanded) {
                    CardGroup {
                        // 1. AI 工作区文件
                        if (hasLocalFiles) {
                            item(
                                onClick = { onOpenDirectoryInFiles("") },
                                headlineContent = { Text("AI 工作区文件") },
                                supportingContent = {
                                    Text("切到「文件」Tab 查看/编辑 AGENTS.md、presets/、scripts/ 与外部导入资料（已隐藏 .kairos 缓存）")
                                },
                                leadingContent = { CardGroupIcon(HugeIcons.FolderOpen) },
                                trailingContent = {
                                    Icon(
                                        HugeIcons.ArrowRight01,
                                        contentDescription = "打开文件页",
                                        modifier = Modifier.size(18.dp),
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                },
                            )
                        }

                        // 2. PRoot 运行环境 & 数据通道
                        formItem(
                            headlineContent = { Text("PRoot 运行环境 & 数据通道") },
                            supportingContent = {
                                Text(
                                    buildString {
                                        if (hasRootfs) {
                                            append(
                                                when {
                                                    hasOwnRootfs -> "检测到旧版独立 Linux 底座$pythonTag"
                                                    usesSharedRootfs -> "内置共享 Ubuntu 底座$pythonTag"
                                                    else -> "内置共享 Ubuntu 底座尚未初始化"
                                                }
                                            )
                                            append("\n")
                                        }
                                        append("本机 PRoot 直连通道已自动就绪")
                                    }
                                )
                            },
                            leadingContent = { CardGroupIcon(HugeIcons.ComputerTerminal01) },
                            trailingContent = if (hasRootfs) {
                                { ShellStatusBadge(shellStatus) }
                            } else {
                                null
                            },
                        ) {
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                if (hasRootfs && hasOwnRootfs) {
                                    FilledTonalButton(
                                        onClick = onMigrateToSharedRootfs,
                                        enabled = workspace != null && !installing,
                                    ) {
                                        Text(if (migratingRootfs) "清理迁移中…" else "一键清理旧版独立底座")
                                    }
                                }
                                OutlinedButton(onClick = onOpenWebServerSettings) {
                                    Icon(
                                        imageVector = HugeIcons.CloudServer,
                                        contentDescription = null,
                                        modifier = Modifier.size(ButtonDefaults.IconSize),
                                    )
                                    Spacer(Modifier.width(ButtonDefaults.IconSpacing))
                                    Text("Web 服务器 · 局域网直连")
                                }
                                if (workspace?.supportsTerminal() == true) {
                                    TextButton(onClick = onOpenTerminal) {
                                        Text("打开终端")
                                    }
                                }
                                if (workspace?.isSsh() == true) {
                                    TextButton(onClick = onEditSsh) {
                                        Text("编辑 SSH 连接")
                                    }
                                }
                            }
                            installProgress?.let { RootfsProgress(it) }
                        }

                        // 2.5 手机本地文件夹挂载（独立可点行，不再藏进底部小字弹窗）
                        if (showStorageMountEntry) {
                            val storageSummary = when {
                                !hasAllFilesAccess -> "未授权「所有文件访问权限」 · 点此开启并一键创建 Kairos 文件夹"
                                storageMounts.isEmpty() -> "未挂载目录 · 点此一键创建 Kairos 文件夹或选择手机目录"
                                else -> "已挂载 ${storageMounts.size} 个目录 · AI 可直接读写，免手动导入导出"
                            }
                            item(
                                onClick = onOpenStorageMounts,
                                headlineContent = { Text("手机本地文件夹挂载") },
                                supportingContent = { Text(storageSummary) },
                                leadingContent = { CardGroupIcon(HugeIcons.FolderOpen) },
                                trailingContent = {
                                    Icon(
                                        HugeIcons.ArrowRight01,
                                        contentDescription = "管理手机本地文件夹挂载",
                                        modifier = Modifier.size(18.dp),
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                },
                            )
                        }

                        // 2.6 工具审批与高级环境（独立可点行）
                        item(
                            onClick = onOpenAdvancedEnv,
                            headlineContent = { Text("工具审批与高级环境") },
                            supportingContent = { Text("管理工具免审批策略、PRoot 兼容模式与底座维护") },
                            leadingContent = { CardGroupIcon(HugeIcons.Wrench01) },
                            trailingContent = {
                                Icon(
                                    HugeIcons.ArrowRight01,
                                    contentDescription = "打开工具审批与高级环境",
                                    modifier = Modifier.size(18.dp),
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            },
                        )

                        // 3. 历史快照管理
                        item(
                            onClick = onOpenAllSnapshots,
                            headlineContent = { Text("历史快照管理") },
                            supportingContent = { Text("打开完整快照列表，按角色筛选并一键还原") },
                            leadingContent = { CardGroupIcon(HugeIcons.Clock01) },
                            trailingContent = {
                                Icon(
                                    HugeIcons.ArrowRight01,
                                    contentDescription = "打开历史快照",
                                    modifier = Modifier.size(18.dp),
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            },
                        )
                    }
                }
            }
        }
    }
}

// Shell 状态标签，就绪和出错用不同的底色区分
@Composable
private fun ShellStatusBadge(status: String?) {
    val colorScheme = MaterialTheme.colorScheme
    val (containerColor, contentColor) = when (status) {
        WorkspaceShellStatus.READY.name -> colorScheme.primaryContainer to colorScheme.onPrimaryContainer
        WorkspaceShellStatus.BROKEN.name -> colorScheme.errorContainer to colorScheme.onErrorContainer
        else -> colorScheme.secondaryContainer to colorScheme.onSecondaryContainer
    }
    Surface(
        shape = CircleShape,
        color = containerColor,
        contentColor = contentColor,
    ) {
        Text(
            text = status?.toShellStatusLabel() ?: "-",
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
            style = MaterialTheme.typography.labelLarge,
            maxLines = 1,
        )
    }
}

@Composable
private fun SshConnectionCard(
    workspace: WorkspaceEntity,
    onEdit: () -> Unit,
) {
    val settings = workspace.sshSettings()
    CardGroup(title = { Text(stringResource(R.string.workspace_detail_ssh_connection)) }) {
        item(
            leadingContent = { CardGroupIcon(HugeIcons.CloudServer) },
            headlineContent = { Text(stringResource(R.string.workspace_detail_ssh_address)) },
            supportingContent = {
                Text(settings?.let { "${it.username}@${it.host}:${it.port}" } ?: stringResource(R.string.workspace_detail_ssh_config_missing))
            },
        )
        settings?.jumpHost?.let { jump ->
            item(
                leadingContent = { CardGroupIcon(HugeIcons.Route01) },
                headlineContent = { Text(stringResource(R.string.workspace_ssh_editor_jump_host)) },
                supportingContent = { Text("${jump.username}@${jump.host}:${jump.port}") },
            )
        }
        item(
            leadingContent = { CardGroupIcon(HugeIcons.Folder01) },
            headlineContent = { Text(stringResource(R.string.workspace_detail_ssh_remote_dir)) },
            supportingContent = { Text(settings?.remoteDir ?: "-") },
        )
        item(
            leadingContent = { CardGroupIcon(HugeIcons.FingerPrint) },
            headlineContent = { Text(stringResource(R.string.workspace_detail_ssh_host_key)) },
            supportingContent = {
                val hostKey = settings?.hostKey
                Text(
                    text = hostKey?.let { "${it.type}\n${it.fingerprint}" } ?: stringResource(R.string.workspace_detail_ssh_host_key_unconfirmed),
                    fontFamily = if (hostKey != null) FontFamily.Monospace else null,
                )
            },
        )
        item(
            onClick = onEdit,
            leadingContent = { CardGroupIcon(HugeIcons.PencilEdit01) },
            headlineContent = { Text(stringResource(R.string.workspace_detail_ssh_edit)) },
            supportingContent = { Text(stringResource(R.string.workspace_detail_ssh_edit_desc)) },
        )
    }
}

@Composable
private fun WorkspaceToolApprovalCard(
    workspace: WorkspaceEntity?,
    onToolApprovalChange: (String, Boolean) -> Unit,
) {
    val overrides = workspace?.toolApprovalOverrides().orEmpty()
    val fileWriteTools = workspace?.capabilities()?.fileWriteTools ?: true
    val tools = workspaceToolApprovalItems().filter { (toolName) ->
        fileWriteTools || toolName !in WorkspaceFileWriteToolNames
    }

    CardGroup(
        title = {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(stringResource(R.string.workspace_detail_tool_approval))
                Text(
                    text = stringResource(R.string.workspace_detail_tool_approval_desc),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
    ) {
        tools.forEach { (toolName, label, icon) ->
            switchItem(
                checked = resolveWorkspaceToolApproval(toolName, overrides, isSsh = workspace?.isSsh() == true),
                onCheckedChange = { onToolApprovalChange(toolName, it) },
                enabled = workspace != null,
                supportingContent = {
                    Text(
                        text = toolName,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                },
                leadingContent = { CardGroupIcon(icon) },
                headlineContent = { Text(label) },
            )
        }
    }
}

@Composable
private fun workspaceToolApprovalItems() = listOf(
    Triple("workspace_read_file", stringResource(R.string.workspace_detail_tool_read_file), HugeIcons.FileView),
    Triple("workspace_write_file", stringResource(R.string.workspace_detail_tool_write_file), HugeIcons.PencilEdit01),
    Triple("workspace_edit_file", stringResource(R.string.workspace_detail_tool_edit_file), HugeIcons.FileEdit),
    Triple("workspace_shell", stringResource(R.string.workspace_detail_tool_shell), HugeIcons.ComputerTerminal01),
)

@Composable
private fun RootfsProgress(progress: RootfsInstallProgress) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        val fraction = progress.totalBytes?.takeIf { it > 0 }?.let {
            (progress.bytesRead.toFloat() / it).coerceIn(0f, 1f)
        }
        if (fraction != null && progress.stage == RootfsInstallStage.DOWNLOADING) {
            LinearWavyProgressIndicator(
                progress = { fraction },
                modifier = Modifier.fillMaxWidth(),
            )
        } else {
            LinearWavyProgressIndicator(modifier = Modifier.fillMaxWidth())
        }
        Text(
            text = when (progress.stage) {
                RootfsInstallStage.DOWNLOADING -> {
                    val total = progress.totalBytes?.let { " / ${it.fileSizeToString()}" }.orEmpty()
                    stringResource(R.string.workspace_detail_downloading, progress.bytesRead.fileSizeToString(), total)
                }

                RootfsInstallStage.EXTRACTING -> {
                    val entry = progress.currentEntry?.let { " · $it" }.orEmpty()
                    stringResource(R.string.workspace_detail_extracting, progress.entriesExtracted, entry)
                }

                RootfsInstallStage.INSTALLED -> stringResource(R.string.workspace_detail_install_complete)
            },
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun InstallRootfsDialog(
    workspace: WorkspaceEntity,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit,
) {
    var url by rememberSaveable(workspace.id) { mutableStateOf(DEFAULT_ROOTFS_URL) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.workspace_detail_install_rootfs)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    text = stringResource(R.string.workspace_detail_install_rootfs_desc, workspace.name),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                OutlinedTextField(
                    value = url,
                    onValueChange = { url = it },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text(stringResource(R.string.workspace_detail_download_url)) },
                    maxLines = 5,
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    AssistChip(
                        onClick = { url = DEFAULT_ROOTFS_URL },
                        label = { Text("Ubuntu 官方源") },
                    )
                    AssistChip(
                        onClick = { url = TUNA_ROOTFS_URL },
                        label = { Text("清华镜像源（国内加速）") },
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onConfirm(url.trim()) },
                enabled = url.isNotBlank(),
            ) {
                Text(stringResource(R.string.common_install))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.common_cancel))
            }
        },
    )
}

@Composable
internal fun WorkspaceError.text(): String = detail ?: stringResource(messageRes, *args.toTypedArray())

internal fun WorkspaceError.text(context: Context): String =
    detail ?: context.getString(messageRes, *args.toTypedArray())

@Composable
private fun TransferResultDialog(
    title: String,
    summary: String,
    failures: List<WorkspaceTransferFailure>,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(summary)
                failures.forEach { Text("${it.name}: ${it.error.text()}") }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.common_confirm)) }
        },
    )
}

@Composable
private fun CreateFolderDialog(
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit,
) {
    var input by rememberSaveable { mutableStateOf("") }
    val name = input.trim()
    // 只在当前目录下建一层, 不接受路径
    val invalid = name == "." || name == ".." || name.any { it == '/' || it == '\\' }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.chat_page_create_folder)) },
        text = {
            OutlinedTextField(
                value = input,
                onValueChange = { input = it },
                modifier = Modifier.fillMaxWidth(),
                label = { Text(stringResource(R.string.chat_page_folder_name)) },
                isError = invalid,
                singleLine = true,
            )
        },
        confirmButton = {
            TextButton(
                onClick = { onConfirm(name) },
                enabled = name.isNotEmpty() && !invalid,
            ) {
                Text(stringResource(R.string.common_confirm))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.common_cancel))
            }
        },
    )
}

@Composable
private fun WorkspaceFilesPage(
    state: WorkspaceDetailState,
    isActive: Boolean,
    onSelectArea: (WorkspaceStorageArea) -> Unit,
    onGoUp: () -> Unit,
    onCreateFolder: () -> Unit,
    onResolveImage: suspend (WorkspaceFileEntry, WorkspaceStorageArea) -> File?,
    onOpen: (WorkspaceFileEntry) -> Unit,
    onDelete: (WorkspaceFileEntry) -> Unit,
    onExport: (WorkspaceFileEntry) -> Unit,
    onBatchExport: (List<WorkspaceFileEntry>) -> Unit,
    onShare: (WorkspaceFileEntry) -> Unit,
) {
    var selecting by remember(state.area, state.path) { mutableStateOf(false) }
    var selectedPaths by remember(state.area, state.path) { mutableStateOf(emptySet<String>()) }
    val visibleEntries = remember(state.entries, state.area) {
        if (state.area == WorkspaceStorageArea.FILES) {
            state.entries.filterNot { isHiddenInternalCache(it.path, it.name) }
        } else {
            state.entries
        }
    }
    val files = visibleEntries.filterNot { it.isDirectory }
    val selectedFiles = files.filter { it.path in selectedPaths }
    val allSelected = files.isNotEmpty() && selectedFiles.size == files.size
    fun toggleSelection(entry: WorkspaceFileEntry) {
        selectedPaths = if (entry.path in selectedPaths) selectedPaths - entry.path else selectedPaths + entry.path
    }
    fun exitSelection() {
        selecting = false
        selectedPaths = emptySet()
    }
    BackHandler(enabled = selecting && isActive) {
        exitSelection()
    }
    val showLoading = rememberDelayedVisibility(state.loading)
    Box(modifier = Modifier.fillMaxSize()) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                start = 16.dp,
                top = 16.dp,
                end = 16.dp,
                // 多选时底部留出悬浮工具栏的位置
                bottom = if (selecting) 128.dp else 16.dp,
            ),
        ) {
            item {
                Column(
                    modifier = Modifier.padding(bottom = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    WorkspaceAreaSelector(
                        selected = state.area,
                        hasRootfs = state.workspace?.capabilities()?.rootfs ?: true,
                        onSelected = onSelectArea,
                    )
                    WorkspacePathBar(
                        path = state.path,
                        canGoUp = state.path.isNotBlank(),
                        onGoUp = onGoUp,
                        onCreateFolder = onCreateFolder,
                    )
                    if (state.area == WorkspaceStorageArea.FILES && state.path.isBlank()) {
                        Text(
                            text = "已自动隐藏内部只读缓存，以下均为可直接查看、编辑或导出的白盒文件",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 4.dp),
                        )
                    }
                    // 刷新时保留现有列表, 只在顶部提示正在加载
                    if (showLoading && visibleEntries.isNotEmpty()) {
                        LinearWavyProgressIndicator(modifier = Modifier.fillMaxWidth())
                    }
                    if (state.exporting) {
                        TransferProgressCard(
                            label = stringResource(
                                R.string.workspace_detail_exporting,
                                state.exportCompleted,
                                state.exportTotal,
                            ),
                            completed = state.exportCompleted,
                            total = state.exportTotal,
                        )
                    }
                    if (state.importing) {
                        TransferProgressCard(
                            label = stringResource(
                                R.string.workspace_detail_importing,
                                state.importCompleted,
                                state.importTotal,
                            ),
                            completed = state.importCompleted,
                            total = state.importTotal,
                        )
                    }
                    state.error?.let { ErrorCard(it.text()) }
                }
            }

            if (showLoading && visibleEntries.isEmpty()) {
                item {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 48.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        LoadingIndicator()
                    }
                }
            }

            if (!state.loading && visibleEntries.isEmpty() && state.error == null) {
                item {
                    ExtensionEmptyState(
                        message = stringResource(R.string.workspace_detail_empty_directory),
                        icon = HugeIcons.FolderOpen,
                    )
                }
            }

            // 文件列表排成一个分组：首尾大圆角，项与项之间留 2dp 的缝
            itemsIndexed(visibleEntries, key = { _, entry -> "${state.area.name}:${entry.path}" }) { index, entry ->
                WorkspaceFileItem(
                    entry = entry,
                    area = state.area,
                    copyPath = state.layout?.absolutePath(state.area, entry.path),
                    shape = cardGroupItemShape(index, visibleEntries.size),
                    modifier = Modifier.padding(bottom = if (index == visibleEntries.lastIndex) 0.dp else 2.dp),
                    onResolveImage = { onResolveImage(entry, state.area) },
                    selecting = selecting,
                    selected = entry.path in selectedPaths,
                    onLongClick = {
                        selecting = true
                        selectedPaths = selectedPaths + entry.path
                    },
                    onOpen = {
                        if (selecting && !entry.isDirectory) toggleSelection(entry) else onOpen(entry)
                    },
                    onDelete = { onDelete(entry) },
                    onExport = { onExport(entry) },
                    onShare = { onShare(entry) },
                )
            }
        }

        AnimatedVisibility(
            visible = selecting,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .offset(y = -ScreenOffset),
            enter = fadeIn() + scaleIn(initialScale = 0.8f),
            exit = fadeOut() + scaleOut(targetScale = 0.8f),
        ) {
            HorizontalFloatingToolbar(
                expanded = true,
                colors = CustomColors.floatingToolbarColors,
                leadingContent = {
                    IconButton(onClick = { exitSelection() }) {
                        Icon(HugeIcons.Cancel01, contentDescription = stringResource(R.string.workspace_detail_exit_selection))
                    }
                },
                trailingContent = {
                    IconButton(
                        onClick = {
                            selectedPaths = if (allSelected) emptySet() else files.map { it.path }.toSet()
                        },
                    ) {
                        Icon(
                            HugeIcons.CheckList,
                            contentDescription = stringResource(
                                if (allSelected) R.string.chat_page_deselect_all else R.string.chat_page_select_all
                            ),
                        )
                    }
                },
            ) {
                Button(
                    onClick = { onBatchExport(selectedFiles) },
                    enabled = selectedFiles.isNotEmpty() && !state.exporting,
                ) {
                    Icon(
                        imageVector = HugeIcons.FileExport,
                        contentDescription = null,
                        modifier = Modifier.size(ButtonDefaults.IconSize),
                    )
                    Spacer(Modifier.width(ButtonDefaults.IconSpacing))
                    Text("${stringResource(R.string.common_export)} (${selectedFiles.size})")
                }
            }
        }
    }
}

@Composable
private fun WorkspaceAreaSelector(
    selected: WorkspaceStorageArea,
    hasRootfs: Boolean,
    onSelected: (WorkspaceStorageArea) -> Unit,
) {
    ConnectedChoiceButtons(
        options = WorkspaceStorageArea.entries,
        selected = selected,
        onSelect = onSelected,
        // 直接放在页面背景上，用更深一档的底色才分得开
        containerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
    ) { area, isSelected ->
        ConnectedChoiceLabel(
            // 没有 Rootfs 的工作区 (如远程) 两个区域分别是工作目录和根目录
            text = when (area) {
                WorkspaceStorageArea.FILES -> stringResource(
                    if (hasRootfs) R.string.workspace_detail_area_files else R.string.workspace_detail_area_working_dir
                )

                WorkspaceStorageArea.LINUX -> stringResource(
                    if (hasRootfs) R.string.workspace_detail_area_rootfs else R.string.workspace_detail_area_root
                )
            },
            selected = isSelected,
            icon = HugeIcons.Tick01,
        )
    }
}

@Composable
private fun WorkspacePathBar(
    path: String,
    canGoUp: Boolean,
    onGoUp: () -> Unit,
    onCreateFolder: () -> Unit,
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = CircleShape,
        color = CustomColors.listItemColors.containerColor,
    ) {
        Row(
            modifier = Modifier.padding(4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            FilledTonalIconButton(
                enabled = canGoUp,
                onClick = onGoUp,
            ) {
                Icon(HugeIcons.ArrowTurnBackward, contentDescription = null)
            }
            Text(
                text = path.ifBlank { "/" },
                modifier = Modifier.weight(1f),
                style = MaterialTheme.typography.bodyMedium,
                fontFamily = FontFamily.Monospace,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                // 路径太长时省略开头，当前所在的目录始终看得到
                overflow = TextOverflow.StartEllipsis,
            )
            FilledTonalIconButton(onClick = onCreateFolder) {
                Icon(
                    HugeIcons.FolderAdd,
                    contentDescription = stringResource(R.string.chat_page_create_folder),
                )
            }
        }
    }
}

@Composable
private fun TransferProgressCard(
    label: String,
    completed: Int,
    total: Int,
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        color = CustomColors.listItemColors.containerColor,
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.bodyMedium,
            )
            LinearWavyProgressIndicator(
                progress = { if (total > 0) completed.toFloat() / total else 0f },
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

@Composable
private fun WorkspaceFileItem(
    entry: WorkspaceFileEntry,
    area: WorkspaceStorageArea,
    // 复制出去的路径要能直接给 AI 工具和终端用，所以按执行环境内的绝对路径给
    copyPath: String?,
    shape: Shape,
    onResolveImage: suspend () -> File?,
    selecting: Boolean,
    selected: Boolean,
    onLongClick: () -> Unit,
    onOpen: () -> Unit,
    onDelete: () -> Unit,
    onExport: () -> Unit,
    onShare: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val isImage = !entry.isDirectory && entry.detectFileType() == WorkspaceFileType.IMAGE
    val imageFile by produceState<File?>(
        initialValue = null,
        key1 = if (isImage) area else null,
        key2 = if (isImage) entry.path else null,
        key3 = if (isImage) "${entry.updatedAt}:${entry.sizeBytes}" else null,
    ) {
        if (isImage) {
            value = try {
                onResolveImage()
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                null
            }
        }
    }
    val containerColor by animateColorAsState(
        targetValue = if (selected) {
            MaterialTheme.colorScheme.secondaryContainer
        } else {
            CustomColors.listItemColors.containerColor
        },
        animationSpec = MaterialTheme.motionScheme.defaultEffectsSpec(),
    )

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .combinedClickable(
                onClick = onOpen,
                onLongClick = if (entry.isDirectory) null else onLongClick,
                onLongClickLabel = if (entry.isDirectory) null else stringResource(R.string.workspace_detail_select_file),
            ),
        shape = shape,
        color = containerColor,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, top = 8.dp, bottom = 8.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            when {
                isImage -> {
                    val context = LocalContext.current
                    val imageRequest = remember(imageFile, entry.updatedAt, entry.sizeBytes) {
                        imageFile?.let {
                            ImageRequest.Builder(context)
                                .data(it)
                                .memoryCacheKey("workspace:${it.absolutePath}:${entry.updatedAt}:${entry.sizeBytes}")
                                .build()
                        }
                    }
                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(MaterialTheme.colorScheme.surfaceContainerHighest),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = HugeIcons.File02,
                            contentDescription = null,
                            modifier = Modifier.size(20.dp),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        imageRequest?.let {
                            AsyncImage(
                                model = it,
                                contentDescription = null,
                                modifier = Modifier.fillMaxSize(),
                                contentScale = ContentScale.Crop,
                            )
                        }
                    }
                }

                entry.isDirectory -> CardGroupIcon(
                    icon = HugeIcons.Folder01,
                    containerColor = MaterialTheme.colorScheme.primaryContainer,
                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                )

                // 选中时整行换成 secondaryContainer，图标底色跟着换一档，不然会融进背景
                else -> CardGroupIcon(
                    icon = HugeIcons.File02,
                    containerColor = if (selected) {
                        MaterialTheme.colorScheme.surfaceBright
                    } else {
                        MaterialTheme.colorScheme.secondaryContainer
                    },
                )
            }
            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(horizontal = 16.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = entry.name,
                    style = MaterialTheme.typography.bodyLarge,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = if (area == WorkspaceStorageArea.FILES) {
                        whiteboxDirectoryHint(entry)
                            ?: if (entry.isDirectory) entry.path else "${entry.path} · ${entry.sizeBytes.fileSizeToString()}"
                    } else {
                        if (entry.isDirectory) entry.path else "${entry.path} · ${entry.sizeBytes.fileSizeToString()}"
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (selecting) {
                // 和菜单按钮占一样大的位置，进出多选时行高不跳；点整行切换，勾选框自己不接收点击
                Box(
                    modifier = Modifier.size(48.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    if (!entry.isDirectory) {
                        Checkbox(checked = selected, onCheckedChange = null)
                    }
                }
            } else {
                val context = LocalContext.current
                ItemActionMenu(
                    actions = buildList {
                        if (copyPath != null) {
                            add(
                                ItemAction(
                                    text = stringResource(R.string.workspace_detail_copy_path),
                                    icon = HugeIcons.Copy01,
                                    onClick = {
                                        context.writeClipboardText(copyPath)
                                        // Android 13 起系统会自己弹复制提示
                                        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
                                            Toast.makeText(context, R.string.workspace_detail_path_copied, Toast.LENGTH_SHORT).show()
                                        }
                                    },
                                )
                            )
                        }
                        if (!entry.isDirectory) {
                            add(
                                ItemAction(
                                    text = stringResource(R.string.common_export),
                                    icon = HugeIcons.FileExport,
                                    onClick = onExport,
                                )
                            )
                            add(
                                ItemAction(
                                    text = stringResource(R.string.common_share),
                                    icon = HugeIcons.Share08,
                                    onClick = onShare,
                                )
                            )
                        }
                        add(
                            ItemAction(
                                text = stringResource(R.string.common_delete),
                                icon = HugeIcons.Delete01,
                                destructive = true,
                                onClick = onDelete,
                            )
                        )
                    },
                )
            }
        }
    }
}

@Composable
private fun ErrorCard(message: String) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.errorContainer,
        contentColor = MaterialTheme.colorScheme.onErrorContainer,
    ) {
        Row(
            modifier = Modifier.padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Icon(
                imageVector = HugeIcons.Alert02,
                contentDescription = null,
                modifier = Modifier.size(20.dp),
            )
            Text(
                text = message,
                modifier = Modifier.weight(1f),
                style = MaterialTheme.typography.bodyMedium,
            )
        }
    }
}

/** 加载超过 [delayMillis] 才显示指示器, 本地工作区瞬间完成的加载不会闪一下 */
@Composable
private fun rememberDelayedVisibility(loading: Boolean, delayMillis: Long = 300): Boolean {
    var visible by remember { mutableStateOf(false) }
    LaunchedEffect(loading) {
        if (loading) {
            delay(delayMillis)
            visible = true
        } else {
            visible = false
        }
    }
    return visible
}

@Composable
internal fun WorkspaceEntity.statusLabel(): String = when {
    isSsh() -> sshSettings()?.let { "SSH · ${it.username}@${it.host}" } ?: "SSH"

    isSandbox() -> listOfNotNull(
        stringResource(R.string.workspace_page_type_sandbox),
        sandboxSettings()?.service?.label(),
    ).joinToString(" · ")

    else -> shellStatus.toShellStatusLabel()
}

@Composable
internal fun String.toShellStatusLabel(): String = when (this) {
    WorkspaceShellStatus.DISABLED.name -> stringResource(R.string.workspace_detail_shell_disabled)
    WorkspaceShellStatus.INSTALLING.name -> stringResource(R.string.workspace_detail_shell_installing)
    WorkspaceShellStatus.READY.name -> stringResource(R.string.workspace_detail_shell_ready)
    WorkspaceShellStatus.BROKEN.name -> stringResource(R.string.workspace_detail_shell_broken)
    else -> lowercase()
}

private const val DEFAULT_ROOTFS_URL =
    "https://cdimage.ubuntu.com/ubuntu-base/releases/24.04/release/ubuntu-base-24.04.3-base-arm64.tar.gz"

private const val TUNA_ROOTFS_URL =
    "https://mirrors.tuna.tsinghua.edu.cn/ubuntu-cdimage/ubuntu-base/releases/24.04/release/ubuntu-base-24.04.3-base-arm64.tar.gz"
