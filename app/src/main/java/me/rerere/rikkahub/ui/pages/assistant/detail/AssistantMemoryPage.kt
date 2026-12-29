package me.rerere.rikkahub.ui.pages.assistant.detail

import android.content.Context
import android.text.format.DateUtils
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.StringRes
import me.rerere.hugeicons.HugeIcons
import me.rerere.hugeicons.stroke.Add01
import me.rerere.hugeicons.stroke.ArrowTurnBackward
import me.rerere.hugeicons.stroke.Brain02
import me.rerere.hugeicons.stroke.ChartScatter
import me.rerere.hugeicons.stroke.Delete01
import me.rerere.hugeicons.stroke.FileExport
import me.rerere.hugeicons.stroke.FileImport
import me.rerere.hugeicons.stroke.Settings03
import me.rerere.hugeicons.stroke.SlidersHorizontal
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ContainedLoadingIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LargeFlexibleTopAppBar
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.fastForEach
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import me.rerere.hugeicons.stroke.Sparkles
import me.rerere.rikkahub.R
import me.rerere.rikkahub.Screen
import me.rerere.rikkahub.data.ai.DreamThreadRef
import me.rerere.rikkahub.data.ai.MemoryConsolidationStatus
import me.rerere.rikkahub.data.export.MemorySerializer
import me.rerere.rikkahub.data.model.AUTO_DREAM_CHAR_PRESETS
import me.rerere.rikkahub.data.model.AUTO_DREAM_TURN_PRESETS
import me.rerere.rikkahub.utils.navigateToChatPage
import me.rerere.rikkahub.data.model.Assistant
import me.rerere.rikkahub.data.model.MemoryFile
import me.rerere.rikkahub.data.model.groupByDirectory
import me.rerere.rikkahub.data.model.memoryTitleOf
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import me.rerere.rikkahub.ui.components.ai.ExtensionEmptyState
import me.rerere.rikkahub.ui.components.nav.BackButton
import me.rerere.rikkahub.ui.components.ui.CardGroup
import me.rerere.rikkahub.ui.components.ui.ItemAction
import me.rerere.rikkahub.ui.components.ui.ItemActionMenu
import me.rerere.rikkahub.ui.components.ui.PagerTab
import me.rerere.rikkahub.ui.components.ui.PagerTabs
import me.rerere.rikkahub.ui.components.ui.switchItem
import me.rerere.rikkahub.ui.context.LocalNavController
import me.rerere.rikkahub.ui.context.LocalToaster
import me.rerere.rikkahub.ui.pages.memory.resultText
import me.rerere.rikkahub.ui.theme.CustomColors
import me.rerere.rikkahub.utils.formatNumber
import me.rerere.ui.components.RikkaConfirmDialog
import me.rerere.ui.toast.ToastType
import org.koin.androidx.compose.koinViewModel
import org.koin.core.parameter.parametersOf
import java.time.LocalDate
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

// 记忆文件放第一页：从侧边栏的整理入口进来时能直接看到整理状态
private enum class MemoryTab(
    override val icon: ImageVector,
    @param:StringRes private val labelRes: Int,
) : PagerTab {
    FILES(HugeIcons.Brain02, R.string.assistant_page_manage_memory_title),
    GRAPH(HugeIcons.ChartScatter, R.string.assistant_page_tab_memory_graph),
    SETTINGS(HugeIcons.Settings03, R.string.settings);

    override val label: String
        @Composable get() = stringResource(labelRes)
}

@Composable
fun AssistantMemoryPage(id: String, initialTab: Int = 0) {
    val vm: AssistantDetailVM = koinViewModel(
        parameters = {
            parametersOf(id)
        }
    )
    val assistant by vm.assistant.collectAsStateWithLifecycle()
    val memories by vm.memories.collectAsStateWithLifecycle()
    val memoryGraph by vm.memoryGraph.collectAsStateWithLifecycle()
    val consolidation by vm.memoryConsolidation.collectAsStateWithLifecycle()
    val dreamThread by vm.dreamThread.collectAsStateWithLifecycle()
    val restoringDreamSnapshot by vm.restoringDreamSnapshot.collectAsStateWithLifecycle()
    val graphSync by vm.graphSync.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val navController = LocalNavController.current
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    val pagerState = rememberPagerState(
        initialPage = initialTab.coerceIn(0, MemoryTab.entries.lastIndex)
    ) { MemoryTab.entries.size }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val toaster = LocalToaster.current
    val snackbarHostState = remember { SnackbarHostState() }
    var showAddGraphDialog by remember { mutableStateOf(false) }
    var isLaunchingDream by remember { mutableStateOf(false) }

    LaunchedEffect(assistant.id) {
        vm.findExistingDreamThread()
    }

    val openDreamConversation: (DreamThreadRef) -> Unit = { ref ->
        navigateToChatPage(
            navigator = navController,
            chatId = ref.conversationId,
            workspaceId = ref.workspaceId,
        )
    }

    val launchDreamInWorkshop: (forceNew: Boolean) -> Unit = { forceNew ->
        if (!isLaunchingDream) {
            isLaunchingDream = true
            scope.launch {
                try {
                    val ref = vm.startManualDreamInWorkshop(forceNew = forceNew)
                    openDreamConversation(ref)
                } finally {
                    isLaunchingDream = false
                }
            }
        }
    }

    val restoreDreamSnapshot: (String) -> Unit = { snapshotId ->
        scope.launch {
            vm.restoreDreamSnapshot(snapshotId)
                .onSuccess {
                    Toast.makeText(
                        context,
                        "已还原至整理前状态（记忆、图谱与设定已恢复）",
                        Toast.LENGTH_SHORT,
                    ).show()
                }
                .onFailure { error ->
                    Toast.makeText(
                        context,
                        "撤销失败：${error.message ?: "快照可能已损坏或不存在"}",
                        Toast.LENGTH_LONG,
                    ).show()
                }
        }
    }

    val exportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            runCatching {
                withContext(Dispatchers.IO) {
                    val json = MemorySerializer.exportToJson(vm.getMemoriesForExport())
                    val output = context.contentResolver.openOutputStream(uri) ?: error("Cannot open $uri")
                    output.use { it.write(json.toByteArray()) }
                }
            }.onSuccess {
                toaster.show(
                    context.getString(R.string.assistant_page_memory_export_success),
                    type = ToastType.Success,
                )
            }.onFailure {
                if (it is CancellationException) throw it
                toaster.show(
                    context.getString(R.string.chat_page_export_failed, it.message.orEmpty()),
                    type = ToastType.Error,
                )
            }
        }
    }
    val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            runCatching {
                withContext(Dispatchers.IO) {
                    vm.importMemories(MemorySerializer.import(context, uri).getOrThrow())
                }
            }.onSuccess { result ->
                toaster.show(
                    context.getString(
                        R.string.assistant_page_memory_import_result,
                        result.added,
                        result.updated,
                        result.unchanged,
                        result.skipped,
                    ),
                    type = ToastType.Success,
                )
            }.onFailure {
                if (it is CancellationException) throw it
                toaster.show(
                    context.getString(R.string.export_import_failed, it.message.orEmpty()),
                    type = ToastType.Error,
                )
            }
        }
    }

    Scaffold(
        topBar = {
            LargeFlexibleTopAppBar(
                title = {
                    Text(stringResource(R.string.assistant_page_tab_memory))
                },
                navigationIcon = {
                    BackButton()
                },
                actions = {
                    when (MemoryTab.entries[pagerState.currentPage]) {
                        MemoryTab.FILES -> {
                            IconButton(onClick = { navController.navigate(Screen.MemoryFile(vm.memoryId, null)) }) {
                                Icon(HugeIcons.Add01, contentDescription = stringResource(R.string.add))
                            }
                            ItemActionMenu(
                                actions = listOf(
                                    ItemAction(
                                        text = stringResource(R.string.text_area_import_from_file),
                                        icon = HugeIcons.FileImport,
                                        // 有些文件管理器认不出 JSON 的类型，不按类型过滤
                                        onClick = { importLauncher.launch(arrayOf("*/*")) },
                                    ),
                                    ItemAction(
                                        text = stringResource(R.string.export_to_file),
                                        icon = HugeIcons.FileExport,
                                        enabled = memories.isNotEmpty(),
                                        onClick = { exportLauncher.launch(memoryExportFileName(context, assistant)) },
                                    ),
                                )
                            )
                        }

                        MemoryTab.GRAPH -> {
                            IconButton(onClick = { showAddGraphDialog = true }) {
                                Icon(HugeIcons.Add01, contentDescription = stringResource(R.string.assistant_page_graph_add_relation))
                            }
                        }

                        MemoryTab.SETTINGS -> Unit
                    }
                },
                scrollBehavior = scrollBehavior,
                colors = CustomColors.topBarColors,
            )
        },
        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        containerColor = CustomColors.topBarColors.containerColor,
        snackbarHost = { SnackbarHost(snackbarHostState) },
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            PagerTabs(
                pagerState = pagerState,
                tabs = MemoryTab.entries,
                modifier = Modifier.padding(bottom = 4.dp),
                contentPadding = PaddingValues(horizontal = 16.dp),
            )

            HorizontalPager(
                state = pagerState,
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
            ) { page ->
                when (MemoryTab.entries[page]) {
                    MemoryTab.FILES -> MemoryFilesTab(
                        memories = memories,
                        consolidation = consolidation.takeIf { assistant.enableMemory },
                        dreamThread = dreamThread.takeIf { assistant.enableMemory },
                        autoDreamThreshold = assistant.autoConsolidateTurnThreshold.takeIf {
                            assistant.enableMemory && assistant.autoConsolidateMemory && it > 0
                        },
                        autoDreamCharThreshold = assistant.autoConsolidateCharThreshold.takeIf {
                            assistant.enableMemory && assistant.autoConsolidateMemory && it > 0
                        },
                        onOpenDreamThread = {
                            if (!isLaunchingDream) {
                                isLaunchingDream = true
                                scope.launch {
                                    try {
                                        val activeConvId = consolidation.activeDreamConversationId
                                        val activeWsId = consolidation.activeDreamWorkspaceId
                                        val target = if (activeConvId != null && !activeWsId.isNullOrBlank()) {
                                            DreamThreadRef(activeConvId, activeWsId)
                                        } else {
                                            vm.findExistingDreamThread() ?: vm.openOrPrepareDreamThread()
                                        }
                                        openDreamConversation(target)
                                    } finally {
                                        isLaunchingDream = false
                                    }
                                }
                            }
                        },
                        onOrganizeMemory = { launchDreamInWorkshop(false) },
                        onOrganizeInNewThread = { launchDreamInWorkshop(true) },
                        onBackgroundOrganizeMemory = { vm.organizeMemory() },
                        onCancelOrganizeMemory = { vm.cancelOrganizeMemory() },
                        onResetPendingTurns = { targetTurns ->
                            scope.launch {
                                vm.resetPendingDreamTurns(targetTurns)
                                    .onSuccess { res ->
                                        val message = if (res.actualPendingTurns <= 0) {
                                            context.getString(R.string.assistant_page_memory_dream_reset_done_zero)
                                        } else {
                                            context.getString(
                                                R.string.assistant_page_memory_dream_reset_done_n,
                                                res.targetConversationTitle.orEmpty(),
                                                res.actualPendingTurns,
                                            )
                                        }
                                        Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
                                    }
                                    .onFailure { error ->
                                        Toast.makeText(
                                            context,
                                            context.getString(
                                                R.string.assistant_page_memory_dream_reset_failed,
                                                error.message ?: "",
                                            ),
                                            Toast.LENGTH_LONG,
                                        ).show()
                                    }
                            }
                        },
                        restoringDreamSnapshot = restoringDreamSnapshot,
                        onRestoreDreamSnapshot = restoreDreamSnapshot,
                        onOpenMemory = { path -> navController.navigate(Screen.MemoryFile(vm.memoryId, path)) },
                        onDeleteMemory = { deleted ->
                            scope.launch {
                                val (ok, snapshotSaved) = vm.deleteMemory(deleted)
                                if (!ok) return@launch
                                snackbarHostState.currentSnackbarData?.dismiss()
                                val msg = context.getString(
                                    if (snapshotSaved) {
                                        R.string.assistant_page_memory_deleted_snackbar
                                    } else {
                                        R.string.assistant_page_memory_deleted_snackbar_plain
                                    },
                                    deleted.title,
                                )
                                val action = snackbarHostState.showSnackbar(
                                    message = msg,
                                    actionLabel = context.getString(R.string.assistant_page_memory_deleted_undo),
                                    duration = SnackbarDuration.Long,
                                )
                                if (action == SnackbarResult.ActionPerformed) {
                                    vm.restoreDeletedMemory(deleted)
                                        .onSuccess {
                                            Toast.makeText(
                                                context,
                                                context.getString(
                                                    R.string.assistant_page_memory_restored_toast,
                                                    deleted.title,
                                                ),
                                                Toast.LENGTH_SHORT,
                                            ).show()
                                        }
                                        .onFailure { error ->
                                            Toast.makeText(
                                                context,
                                                context.getString(
                                                    R.string.assistant_page_memory_restore_failed_toast,
                                                    error.message ?: "",
                                                ),
                                                Toast.LENGTH_LONG,
                                            ).show()
                                        }
                                }
                            }
                        },
                        onOpenSettings = {
                            scope.launch { pagerState.animateScrollToPage(MemoryTab.SETTINGS.ordinal) }
                        },
                    )

                    MemoryTab.GRAPH -> MemoryGraphTab(
                        snapshot = memoryGraph,
                        enableMemory = assistant.enableMemory,
                        graphSync = graphSync.takeIf { assistant.enableMemory },
                        onSyncGraph = { vm.syncGraph() },
                        onUndoGraphSync = { vm.undoLastGraphSync() },
                        showAddRelationDialog = showAddGraphDialog,
                        onDismissAddRelationDialog = { showAddGraphDialog = false },
                        onOpenAddRelationDialog = { showAddGraphDialog = true },
                        onUpsertRelation = vm::upsertGraphRelation,
                        onUpdateNode = vm::updateGraphNode,
                        onUpdateEdge = vm::updateGraphEdge,
                        onSupersedeEdge = vm::supersedeGraphEdge,
                        onRestoreEdge = vm::restoreGraphEdge,
                        onDeleteEdge = vm::deleteGraphEdge,
                        onDeleteNode = vm::deleteGraphNode,
                        onMergeNodes = vm::mergeGraphNodes,
                        onOpenSettings = {
                            scope.launch { pagerState.animateScrollToPage(MemoryTab.SETTINGS.ordinal) }
                        },
                    )

                    MemoryTab.SETTINGS -> MemorySettingsTab(
                        assistant = assistant,
                        onUpdateAssistant = { vm.update(it) },
                    )
                }
            }
        }
    }
}

private fun memoryExportFileName(context: Context, assistant: Assistant): String {
    val owner = if (assistant.useGlobalMemory) {
        "global"
    } else {
        assistant.name.ifBlank { context.getString(R.string.assistant_page_default_assistant) }
    }
    return "memory_${owner.replace(Regex("""[\\/:*?"<>|]"""), "_")}_${LocalDate.now()}.json"
}

@Composable
private fun MemorySettingsTab(
    assistant: Assistant,
    onUpdateAssistant: (Assistant) -> Unit,
) {
    var showTimeReminderIntervalDialog by remember(assistant.id) { mutableStateOf(false) }
    var timeReminderIntervalInput by remember(assistant.id) { mutableStateOf("") }
    var showAutoDreamTurnsDialog by remember(assistant.id) { mutableStateOf(false) }
    var autoDreamTurnsInput by remember(assistant.id) { mutableStateOf("") }
    var showAutoDreamCharsDialog by remember(assistant.id) { mutableStateOf(false) }
    var autoDreamCharsInput by remember(assistant.id) { mutableStateOf("") }

    if (showAutoDreamCharsDialog) {
        val canDisableChars = assistant.autoConsolidateTurnThreshold > 0
        val chars = autoDreamCharsInput.toIntOrNull()?.takeIf { it > 0 || (it == 0 && canDisableChars) }
        AlertDialog(
            onDismissRequest = { showAutoDreamCharsDialog = false },
            title = { Text(stringResource(R.string.assistant_page_memory_auto_dream_chars_title)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    TextField(
                        value = autoDreamCharsInput,
                        onValueChange = { autoDreamCharsInput = it.filter(Char::isDigit) },
                        label = { Text(stringResource(R.string.assistant_page_memory_auto_dream_chars_label)) },
                        supportingText = {
                            Text(
                                stringResource(
                                    if (canDisableChars) {
                                        R.string.assistant_page_memory_auto_dream_chars_hint
                                    } else {
                                        R.string.assistant_page_memory_auto_dream_at_least_one_hint
                                    }
                                )
                            )
                        },
                        isError = chars == null,
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    )
                    @OptIn(ExperimentalLayoutApi::class)
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        AUTO_DREAM_CHAR_PRESETS.filter { it > 0 || canDisableChars }.forEach { preset ->
                            FilterChip(
                                selected = chars == preset,
                                onClick = { autoDreamCharsInput = preset.toString() },
                                label = {
                                    Text(
                                        if (preset == 0) {
                                            stringResource(R.string.assistant_page_memory_auto_dream_chars_off)
                                        } else {
                                            stringResource(R.string.assistant_page_memory_auto_dream_chars_option, preset.formatNumber())
                                        }
                                    )
                                },
                            )
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(
                    enabled = chars != null,
                    onClick = {
                        chars?.let {
                            onUpdateAssistant(assistant.copy(autoConsolidateCharThreshold = it))
                        }
                        showAutoDreamCharsDialog = false
                    },
                ) {
                    Text(stringResource(R.string.assistant_page_save))
                }
            },
            dismissButton = {
                TextButton(onClick = { showAutoDreamCharsDialog = false }) {
                    Text(stringResource(R.string.assistant_page_cancel))
                }
            },
        )
    }

    if (showAutoDreamTurnsDialog) {
        val canDisableTurns = assistant.autoConsolidateCharThreshold > 0
        val turns = autoDreamTurnsInput.toIntOrNull()?.takeIf { it > 0 || (it == 0 && canDisableTurns) }
        AlertDialog(
            onDismissRequest = { showAutoDreamTurnsDialog = false },
            title = { Text(stringResource(R.string.assistant_page_memory_auto_dream_turns_title)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    TextField(
                        value = autoDreamTurnsInput,
                        onValueChange = { autoDreamTurnsInput = it.filter(Char::isDigit) },
                        label = { Text(stringResource(R.string.assistant_page_memory_auto_dream_turns_label)) },
                        supportingText = {
                            Text(
                                stringResource(
                                    if (canDisableTurns) {
                                        R.string.assistant_page_memory_auto_dream_turns_hint
                                    } else {
                                        R.string.assistant_page_memory_auto_dream_at_least_one_hint
                                    }
                                )
                            )
                        },
                        isError = turns == null,
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    )
                    @OptIn(ExperimentalLayoutApi::class)
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        AUTO_DREAM_TURN_PRESETS.filter { it > 0 || canDisableTurns }.forEach { preset ->
                            FilterChip(
                                selected = turns == preset,
                                onClick = { autoDreamTurnsInput = preset.toString() },
                                label = {
                                    Text(
                                        if (preset == 0) {
                                            stringResource(R.string.assistant_page_memory_auto_dream_chars_off)
                                        } else {
                                            stringResource(R.string.assistant_page_memory_auto_dream_turns_option, preset)
                                        }
                                    )
                                },
                            )
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(
                    enabled = turns != null,
                    onClick = {
                        turns?.let {
                            onUpdateAssistant(assistant.copy(autoConsolidateTurnThreshold = it))
                        }
                        showAutoDreamTurnsDialog = false
                    },
                ) {
                    Text(stringResource(R.string.assistant_page_save))
                }
            },
            dismissButton = {
                TextButton(onClick = { showAutoDreamTurnsDialog = false }) {
                    Text(stringResource(R.string.assistant_page_cancel))
                }
            },
        )
    }

    if (showTimeReminderIntervalDialog) {
        val interval = timeReminderIntervalInput.toIntOrNull()?.takeIf { it >= 0 }
        AlertDialog(
            onDismissRequest = { showTimeReminderIntervalDialog = false },
            title = { Text(stringResource(R.string.assistant_page_time_reminder_interval)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    TextField(
                        value = timeReminderIntervalInput,
                        onValueChange = { timeReminderIntervalInput = it.filter(Char::isDigit) },
                        label = { Text(stringResource(R.string.assistant_page_time_reminder_interval_label)) },
                        supportingText = { Text(stringResource(R.string.assistant_page_time_reminder_interval_hint)) },
                        isError = interval == null,
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    )
                    @OptIn(ExperimentalLayoutApi::class)
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        listOf(0, 15, 30, 60).forEach { preset ->
                            FilterChip(
                                selected = interval == preset,
                                onClick = { timeReminderIntervalInput = preset.toString() },
                                label = {
                                    Text(
                                        if (preset == 0) {
                                            stringResource(R.string.assistant_page_time_reminder_every_message)
                                        } else {
                                            stringResource(R.string.assistant_page_time_reminder_interval_value, preset)
                                        }
                                    )
                                },
                            )
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(
                    enabled = interval != null,
                    onClick = {
                        interval?.let {
                            onUpdateAssistant(assistant.copy(timeReminderIntervalMinutes = it))
                        }
                        showTimeReminderIntervalDialog = false
                    },
                ) {
                    Text(stringResource(R.string.assistant_page_save))
                }
            },
            dismissButton = {
                TextButton(onClick = { showTimeReminderIntervalDialog = false }) {
                    Text(stringResource(R.string.assistant_page_cancel))
                }
            },
        )
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        CardGroup {
            switchItem(
                checked = assistant.enableMemory,
                onCheckedChange = {
                    onUpdateAssistant(
                        assistant.copy(
                            enableMemory = it
                        )
                    )
                },
                supportingContent = { Text(stringResource(R.string.assistant_page_memory_desc)) },
                headlineContent = { Text(stringResource(R.string.assistant_page_memory)) },
            )
            switchItem(
                checked = assistant.autoConsolidateMemory,
                onCheckedChange = {
                    onUpdateAssistant(
                        assistant.copy(
                            autoConsolidateMemory = it
                        )
                    )
                },
                enabled = assistant.enableMemory,
                supportingContent = { Text(stringResource(R.string.assistant_page_memory_auto_dream_desc)) },
                headlineContent = { Text(stringResource(R.string.assistant_page_memory_auto_dream)) },
            )
            if (assistant.enableMemory && assistant.autoConsolidateMemory) {
                item(
                    headlineContent = { Text(stringResource(R.string.assistant_page_memory_auto_dream_turns_title)) },
                    supportingContent = { Text(stringResource(R.string.assistant_page_memory_auto_dream_turns_desc)) },
                    trailingContent = {
                        Text(
                            text = if (assistant.autoConsolidateTurnThreshold <= 0) {
                                stringResource(R.string.assistant_page_memory_auto_dream_chars_off)
                            } else {
                                stringResource(
                                    R.string.assistant_page_memory_auto_dream_turns_option,
                                    assistant.autoConsolidateTurnThreshold,
                                )
                            },
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    },
                    onClick = {
                        autoDreamTurnsInput = assistant.autoConsolidateTurnThreshold.toString()
                        showAutoDreamTurnsDialog = true
                    },
                )
                item(
                    headlineContent = { Text(stringResource(R.string.assistant_page_memory_auto_dream_chars_title)) },
                    supportingContent = { Text(stringResource(R.string.assistant_page_memory_auto_dream_chars_desc)) },
                    trailingContent = {
                        Text(
                            text = if (assistant.autoConsolidateCharThreshold <= 0) {
                                stringResource(R.string.assistant_page_memory_auto_dream_chars_off)
                            } else {
                                stringResource(
                                    R.string.assistant_page_memory_auto_dream_chars_option,
                                    assistant.autoConsolidateCharThreshold.formatNumber(),
                                )
                            },
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    },
                    onClick = {
                        autoDreamCharsInput = assistant.autoConsolidateCharThreshold.toString()
                        showAutoDreamCharsDialog = true
                    },
                )
            }
            switchItem(
                checked = assistant.enableRecentChatsReference,
                onCheckedChange = {
                    onUpdateAssistant(
                        assistant.copy(
                            enableRecentChatsReference = it
                        )
                    )
                },
                supportingContent = { Text(stringResource(R.string.assistant_page_recent_chats_desc)) },
                headlineContent = { Text(stringResource(R.string.assistant_page_recent_chats)) },
            )
        }

        CardGroup {
            switchItem(
                checked = assistant.enableTimeReminder,
                onCheckedChange = {
                    onUpdateAssistant(
                        assistant.copy(
                            enableTimeReminder = it
                        )
                    )
                },
                supportingContent = { Text(stringResource(R.string.assistant_page_time_reminder_desc)) },
                headlineContent = { Text(stringResource(R.string.assistant_page_time_reminder)) },
            )
            if (assistant.enableTimeReminder) {
                item(
                    headlineContent = { Text(stringResource(R.string.assistant_page_time_reminder_interval)) },
                    supportingContent = { Text(stringResource(R.string.assistant_page_time_reminder_interval_desc)) },
                    trailingContent = {
                        Text(
                            text = if (assistant.timeReminderIntervalMinutes <= 0) {
                                stringResource(R.string.assistant_page_time_reminder_every_message)
                            } else {
                                stringResource(
                                    R.string.assistant_page_time_reminder_interval_value,
                                    assistant.timeReminderIntervalMinutes
                                )
                            },
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    },
                    onClick = {
                        timeReminderIntervalInput = assistant.timeReminderIntervalMinutes.toString()
                        showTimeReminderIntervalDialog = true
                    },
                )
            }
        }
    }
}

@Composable
private fun MemoryFilesTab(
    memories: List<MemoryFile>,
    // 为 null 时不显示整理入口
    consolidation: MemoryConsolidationStatus?,
    dreamThread: DreamThreadRef?,
    autoDreamThreshold: Int?,
    autoDreamCharThreshold: Int?,
    onOpenDreamThread: () -> Unit,
    onOrganizeMemory: () -> Unit,
    onOrganizeInNewThread: () -> Unit,
    onBackgroundOrganizeMemory: () -> Unit,
    onCancelOrganizeMemory: () -> Unit,
    onResetPendingTurns: (Int) -> Unit,
    restoringDreamSnapshot: Boolean,
    onRestoreDreamSnapshot: (String) -> Unit,
    onOpenMemory: (path: String) -> Unit,
    onDeleteMemory: (MemoryFile) -> Unit,
    onOpenSettings: () -> Unit,
) {
    var pendingDeleteMemory by remember { mutableStateOf<MemoryFile?>(null) }
    val memoryGroups = remember(memories) { memories.groupByDirectory() }

    // 空列表不滚动，占位才能在剩余空间里居中
    if (memoryGroups.isEmpty()) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            if (consolidation != null) {
                MemoryConsolidationSection(
                    status = consolidation,
                    hasDreamThread = dreamThread != null || consolidation.activeDreamConversationId != null,
                    autoDreamThreshold = autoDreamThreshold,
                    autoDreamCharThreshold = autoDreamCharThreshold,
                    onOpenThread = onOpenDreamThread,
                    onOrganize = onOrganizeMemory,
                    onOrganizeInNewThread = onOrganizeInNewThread,
                    onBackgroundOrganize = onBackgroundOrganizeMemory,
                    onCancel = onCancelOrganizeMemory,
                    onResetPendingTurns = onResetPendingTurns,
                    restoringSnapshot = restoringDreamSnapshot,
                    onRestoreSnapshot = onRestoreDreamSnapshot,
                )
            }
            Box(modifier = Modifier.weight(1f)) {
                ExtensionEmptyState(
                    message = stringResource(R.string.assistant_page_memory_empty),
                    description = stringResource(
                        if (consolidation != null) {
                            R.string.assistant_page_memory_empty_hint
                        } else {
                            R.string.assistant_page_memory_empty_disabled_hint
                        }
                    ),
                    buttonText = stringResource(R.string.settings).takeIf { consolidation == null },
                    onAction = onOpenSettings,
                    icon = HugeIcons.Brain02,
                )
            }
        }
        return
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        if (consolidation != null) {
            MemoryConsolidationSection(
                status = consolidation,
                hasDreamThread = dreamThread != null || consolidation.activeDreamConversationId != null,
                autoDreamThreshold = autoDreamThreshold,
                autoDreamCharThreshold = autoDreamCharThreshold,
                onOpenThread = onOpenDreamThread,
                onOrganize = onOrganizeMemory,
                onOrganizeInNewThread = onOrganizeInNewThread,
                onBackgroundOrganize = onBackgroundOrganizeMemory,
                onCancel = onCancelOrganizeMemory,
                onResetPendingTurns = onResetPendingTurns,
                restoringSnapshot = restoringDreamSnapshot,
                onRestoreSnapshot = onRestoreDreamSnapshot,
            )
        }

        memoryGroups.fastForEach { (directory, files) ->
            CardGroup(
                title = { Text(memorySectionTitle(directory)) },
            ) {
                files.fastForEach { memory ->
                    item(
                        onClick = { onOpenMemory(memory.path) },
                        trailingContent = {
                            ItemActionMenu(
                                actions = listOf(
                                    ItemAction(
                                        text = stringResource(R.string.delete),
                                        icon = HugeIcons.Delete01,
                                        destructive = true,
                                        onClick = { pendingDeleteMemory = memory },
                                    ),
                                )
                            )
                        },
                        headlineContent = {
                            Text(
                                text = memory.title,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        },
                        supportingContent = {
                            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                if (memory.description.isNotEmpty()) {
                                    Text(
                                        text = memory.description,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                Text(
                                    text = stringResource(
                                        R.string.assistant_page_memory_updated_at,
                                        relativeTimeOf(memory.updatedAt),
                                    ),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.outline,
                                )
                            }
                        },
                    )
                }
            }
        }
    }

    RikkaConfirmDialog(
        show = pendingDeleteMemory != null,
        title = stringResource(R.string.confirm_delete),
        confirmText = stringResource(R.string.confirm),
        dismissText = stringResource(R.string.cancel),
        onConfirm = {
            pendingDeleteMemory?.let(onDeleteMemory)
            pendingDeleteMemory = null
        },
        onDismiss = { pendingDeleteMemory = null },
        text = {
            Text(
                text = pendingDeleteMemory?.path.orEmpty(),
                maxLines = 8,
                overflow = TextOverflow.Ellipsis
            )
        }
    )
}

/** 记忆整理的状态与工坊对话直达入口（默认续接同一白盒对话，用户自主决定是否开新对话） */
@Composable
private fun MemoryConsolidationSection(
    status: MemoryConsolidationStatus,
    hasDreamThread: Boolean,
    autoDreamThreshold: Int?,
    autoDreamCharThreshold: Int?,
    onOpenThread: () -> Unit,
    onOrganize: () -> Unit,
    onOrganizeInNewThread: () -> Unit,
    onBackgroundOrganize: () -> Unit,
    onCancel: () -> Unit,
    onResetPendingTurns: (Int) -> Unit,
    restoringSnapshot: Boolean,
    onRestoreSnapshot: (String) -> Unit,
) {
    val lastRun = status.lastRun
    val rollbackSnapshotId = (status.lastDreamSnapshotId ?: lastRun?.rollbackSnapshotId)?.takeIf { it.isNotBlank() }
    var showRollbackConfirm by remember(rollbackSnapshotId) { mutableStateOf(false) }
    var showResetPendingDialog by remember { mutableStateOf(false) }
    var resetPendingInput by remember { mutableStateOf("0") }
    val hasActiveWorkshopThread = status.activeDreamConversationId != null && !status.activeDreamWorkspaceId.isNullOrBlank()
    val headerClick: (() -> Unit)? = when {
        status.running && hasActiveWorkshopThread -> onOpenThread
        status.running -> null
        hasDreamThread -> onOpenThread
        else -> onOrganize
    }
    val menuActions = buildList {
        if (hasDreamThread) {
            add(
                ItemAction(
                    text = stringResource(R.string.assistant_page_memory_dream_open_thread),
                    icon = HugeIcons.Brain02,
                    onClick = onOpenThread,
                )
            )
        }
        add(
            ItemAction(
                text = stringResource(R.string.assistant_page_memory_dream_new_thread),
                icon = HugeIcons.Add01,
                onClick = onOrganizeInNewThread,
            )
        )
        add(
            ItemAction(
                text = stringResource(R.string.assistant_page_memory_dream_reset_turns_menu),
                icon = HugeIcons.SlidersHorizontal,
                onClick = {
                    resetPendingInput = "0"
                    showResetPendingDialog = true
                },
            )
        )
        if (rollbackSnapshotId != null && !restoringSnapshot) {
            add(
                ItemAction(
                    text = "撤销上次做梦（回滚快照）",
                    icon = HugeIcons.ArrowTurnBackward,
                    destructive = true,
                    onClick = { showRollbackConfirm = true },
                )
            )
        }
    }

    // 全宽上下分层卡片：顶部标题+待整理胶囊+三点菜单，中部全宽说明文字，底部舒展按钮行（彻底避免挤成窄竖条）
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        color = CustomColors.listItemColors.containerColor,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .let { base ->
                        if (headerClick != null) {
                            base.clickable(onClick = headerClick)
                        } else {
                            base
                        }
                    },
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Row(
                        modifier = Modifier.weight(1f),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        if (status.running) {
                            ContainedLoadingIndicator(modifier = Modifier.size(20.dp))
                        }
                        Text(
                            text = stringResource(
                                if (status.running) R.string.memory_dreaming else R.string.memory_dream_title
                            ),
                            style = MaterialTheme.typography.titleMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (!status.running && status.pendingTurns > 0) {
                            Surface(
                                shape = RoundedCornerShape(999.dp),
                                color = MaterialTheme.colorScheme.primaryContainer,
                                contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                            ) {
                                Text(
                                    text = if (autoDreamThreshold != null && autoDreamThreshold > 1) {
                                        stringResource(
                                            R.string.assistant_page_memory_dream_badge_progress,
                                            status.pendingTurns,
                                            autoDreamThreshold,
                                        )
                                    } else {
                                        stringResource(
                                            R.string.assistant_page_memory_dream_badge_pending,
                                            status.pendingTurns,
                                        )
                                    },
                                    style = MaterialTheme.typography.labelSmall,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                                    maxLines = 1,
                                    softWrap = false,
                                )
                            }
                        }
                    }
                    if (!status.running) {
                        ItemActionMenu(actions = menuActions)
                    }
                }
                Text(
                    text = memoryConsolidationSummary(
                        status = status,
                        autoDreamCharThreshold = autoDreamCharThreshold,
                        hasDreamThread = hasDreamThread,
                    ),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            if (status.running) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (hasActiveWorkshopThread) {
                        FilledTonalButton(
                            onClick = onOpenThread,
                            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                        ) {
                            Text(
                                text = stringResource(R.string.assistant_page_memory_dream_view_chat),
                                maxLines = 1,
                                softWrap = false,
                            )
                        }
                    }
                    TextButton(onClick = onCancel) {
                        Text(
                            text = stringResource(R.string.assistant_page_memory_dream_stop),
                            maxLines = 1,
                            softWrap = false,
                        )
                    }
                }
            } else {
                @OptIn(ExperimentalLayoutApi::class)
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                    itemVerticalAlignment = Alignment.CenterVertically,
                ) {
                    FilledTonalButton(
                        onClick = onOrganize,
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                    ) {
                        Text(
                            text = stringResource(
                                if (lastRun?.error != null) {
                                    R.string.assistant_page_memory_dream_retry
                                } else {
                                    R.string.assistant_page_memory_dream_now
                                }
                            ),
                            maxLines = 1,
                            softWrap = false,
                        )
                    }
                    TextButton(
                        onClick = onOrganizeInNewThread,
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                    ) {
                        Icon(
                            imageVector = HugeIcons.Add01,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = stringResource(R.string.assistant_page_memory_dream_new_thread_short),
                            style = MaterialTheme.typography.labelLarge,
                            maxLines = 1,
                            softWrap = false,
                        )
                    }
                    if (status.pendingTurns > 0) {
                        TextButton(
                            onClick = {
                                resetPendingInput = "0"
                                showResetPendingDialog = true
                            },
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                        ) {
                            Icon(
                                imageVector = HugeIcons.SlidersHorizontal,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(
                                text = stringResource(R.string.assistant_page_memory_dream_reset_turns),
                                style = MaterialTheme.typography.labelLarge,
                                maxLines = 1,
                                softWrap = false,
                            )
                        }
                    }
                    if (rollbackSnapshotId != null) {
                        TextButton(
                            enabled = !restoringSnapshot,
                            onClick = { showRollbackConfirm = true },
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                        ) {
                            Icon(
                                imageVector = HugeIcons.ArrowTurnBackward,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(
                                text = if (restoringSnapshot) {
                                    "还原中…"
                                } else {
                                    stringResource(R.string.assistant_page_memory_dream_rollback_short)
                                },
                                style = MaterialTheme.typography.labelLarge,
                                maxLines = 1,
                                softWrap = false,
                            )
                        }
                    }
                }
            }
        }
    }

    RikkaConfirmDialog(
        show = showRollbackConfirm && rollbackSnapshotId != null,
        title = "撤销上次做梦",
        confirmText = stringResource(R.string.confirm),
        dismissText = stringResource(R.string.cancel),
        onConfirm = {
            showRollbackConfirm = false
            rollbackSnapshotId?.let(onRestoreSnapshot)
        },
        onDismiss = { showRollbackConfirm = false },
        text = {
            Text(
                text = "确定要回滚到整理前自动留存的快照（ID: ${rollbackSnapshotId.orEmpty()}）吗？角色记忆文件、关系图谱与设定将还原到做梦前状态。",
            )
        },
    )

    if (showResetPendingDialog) {
        val parsedTurns = resetPendingInput.toIntOrNull()?.takeIf { it >= 0 }
        val presets = listOf(0, 10, 20, 50)
        AlertDialog(
            onDismissRequest = { showResetPendingDialog = false },
            title = { Text(stringResource(R.string.assistant_page_memory_dream_reset_dialog_title)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = stringResource(R.string.assistant_page_memory_dream_reset_dialog_desc),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    TextField(
                        value = resetPendingInput,
                        onValueChange = { resetPendingInput = it.filter(Char::isDigit).take(4) },
                        label = { Text(stringResource(R.string.assistant_page_memory_dream_reset_input_label)) },
                        supportingText = {
                            Text(
                                if (parsedTurns == 0) {
                                    stringResource(R.string.assistant_page_memory_dream_reset_hint_zero)
                                } else {
                                    stringResource(
                                        R.string.assistant_page_memory_dream_reset_hint_n,
                                        parsedTurns ?: 0,
                                    )
                                }
                            )
                        },
                        isError = parsedTurns == null,
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    )
                    @OptIn(ExperimentalLayoutApi::class)
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        presets.forEach { preset ->
                            FilterChip(
                                selected = parsedTurns == preset,
                                onClick = { resetPendingInput = preset.toString() },
                                label = {
                                    Text(
                                        if (preset == 0) {
                                            stringResource(R.string.assistant_page_memory_dream_reset_preset_zero)
                                        } else {
                                            stringResource(R.string.assistant_page_memory_dream_reset_preset_n, preset)
                                        }
                                    )
                                },
                            )
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(
                    enabled = parsedTurns != null,
                    onClick = {
                        parsedTurns?.let(onResetPendingTurns)
                        showResetPendingDialog = false
                    },
                ) {
                    Text(stringResource(R.string.confirm))
                }
            },
            dismissButton = {
                TextButton(onClick = { showResetPendingDialog = false }) {
                    Text(stringResource(R.string.cancel))
                }
            },
        )
    }
}

@Composable
private fun memoryConsolidationSummary(
    status: MemoryConsolidationStatus,
    autoDreamCharThreshold: Int?,
    hasDreamThread: Boolean,
): String {
    val lastRun = status.lastRun
    return when {
        status.running -> status.progressText?.takeIf { it.isNotBlank() }
            ?: stringResource(R.string.memory_dreaming)
        lastRun?.error != null -> lastRun.resultText()
        else -> listOfNotNull(
            // 轮次已通过标题右侧小药丸显示，正文仅在配置了字数门槛且有累计字数时补充一行字数进度
            status.pendingTurns.takeIf { it > 0 }?.let {
                if (autoDreamCharThreshold != null && autoDreamCharThreshold > 0 && status.pendingChars > 0) {
                    stringResource(
                        R.string.assistant_page_memory_dream_pending_chars_progress,
                        status.pendingChars.formatNumber(),
                        autoDreamCharThreshold.formatNumber(),
                    )
                } else {
                    null
                }
            },
            lastRun?.let { "${relativeTimeOf(it.finishedAt)}: ${it.resultText()} (${durationTextOf(it.duration)})" },
            if (lastRun == null && hasDreamThread) {
                stringResource(R.string.assistant_page_memory_dream_open_thread_hint)
            } else {
                null
            },
        ).joinToString("\n").ifEmpty { stringResource(R.string.assistant_page_memory_dream_hint) }
    }
}

// 按整秒显示成 "42s"、"1m 5s"
private fun durationTextOf(duration: Duration): String = duration.inWholeSeconds.coerceAtLeast(1).seconds.toString()

// 根目录下是 core 和 state；记忆格式约定的几个目录有译名，其余的从目录名推
@Composable
private fun memorySectionTitle(directory: String): String = when (directory) {
    "/" -> stringResource(R.string.assistant_page_memory_section_you)
    "/topics" -> stringResource(R.string.assistant_page_memory_section_topics)
    "/areas" -> stringResource(R.string.assistant_page_memory_section_areas)
    "/arcs" -> "剧情与主线"
    "/people" -> stringResource(R.string.assistant_page_memory_section_people)
    else -> memoryTitleOf(directory.removePrefix("/"))
}

// 一周内显示"41 分钟前"这样的相对时间，更早的显示日期
private fun relativeTimeOf(time: Long): String = DateUtils.getRelativeTimeSpanString(
    time,
    System.currentTimeMillis(),
    DateUtils.MINUTE_IN_MILLIS,
    DateUtils.FORMAT_ABBREV_MONTH,
).toString()
