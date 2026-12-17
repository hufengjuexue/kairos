package me.rerere.rikkahub.ui.pages.setting

import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LargeFlexibleTopAppBar
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import me.rerere.hugeicons.HugeIcons
import me.rerere.hugeicons.stroke.ArrowRight01
import me.rerere.hugeicons.stroke.FolderCode
import me.rerere.hugeicons.stroke.Link01
import me.rerere.hugeicons.stroke.Puzzle
import me.rerere.hugeicons.stroke.Refresh01
import me.rerere.rikkahub.R
import me.rerere.rikkahub.Screen
import me.rerere.rikkahub.data.ai.workspace.RpSyncCharacterSummary
import me.rerere.rikkahub.data.ai.workspace.RpSyncSummary
import me.rerere.rikkahub.data.ai.workspace.WorkspaceRpDataExporter
import me.rerere.rikkahub.data.repository.WorkspaceDefaults
import me.rerere.rikkahub.data.repository.WorkspaceRepository
import me.rerere.rikkahub.ui.components.nav.BackButton
import me.rerere.rikkahub.ui.components.ui.CardGroup
import me.rerere.rikkahub.ui.components.ui.CardGroupIcon
import me.rerere.rikkahub.ui.components.ui.switchItem
import me.rerere.rikkahub.ui.context.LocalNavController
import me.rerere.rikkahub.ui.context.LocalToaster
import me.rerere.rikkahub.ui.theme.CustomColors
import me.rerere.rikkahub.utils.plus
import me.rerere.ui.toast.ToastType
import me.rerere.workspace.WorkspaceManager
import org.koin.androidx.compose.koinViewModel
import org.koin.compose.koinInject
import java.io.File
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * Kairos · Chronos 数据桥接中心：
 * 管控 Chronos 剧场资产（角色卡、记忆档案、关系图谱、历史对话）向 Kairos 工坊只读镜像目录
 * `/workspace/.kairos/rp/` 的自动/手动同步，打通前台演戏与后台脚本世界施工。
 */
@Composable
fun SettingChronosBridgePage(
    vm: SettingVM = koinViewModel(),
    workspaceRepository: WorkspaceRepository = koinInject(),
    workspaceManager: WorkspaceManager = koinInject(),
    rpDataExporter: WorkspaceRpDataExporter = koinInject(),
) {
    val settings by vm.settings.collectAsStateWithLifecycle()
    val workspaces by workspaceRepository.listFlow().collectAsStateWithLifecycle(initialValue = emptyList())
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    val navController = LocalNavController.current
    val context = LocalContext.current
    val toaster = LocalToaster.current
    val scope = rememberCoroutineScope()

    var syncingWorkspaceId by remember { mutableStateOf<String?>(null) }
    var isSyncingAll by remember { mutableStateOf(false) }
    val syncResults = remember { mutableStateMapOf<String, RpSyncSummary>() }
    var resumeTick by remember { mutableIntStateOf(0) }
    val localWorkspaces = remember(workspaces) { workspaces.filter { it.capabilities().localFiles } }
    val mirrorPath = "${WorkspaceManager.ROOTFS_WORKSPACE_DIR}/${WorkspaceDefaults.RP_DATA_RELATIVE_DIR}"

    LifecycleResumeEffect(Unit) {
        resumeTick++
        onPauseOrDispose {}
    }

    LaunchedEffect(workspaces, resumeTick) {
        val loaded = withContext(Dispatchers.IO) {
            workspaces.mapNotNull { ws ->
                if (!ws.capabilities().localFiles) return@mapNotNull null
                val manifestFile = File(
                    workspaceManager.filesDir(ws.root),
                    "${WorkspaceDefaults.RP_DATA_RELATIVE_DIR}/manifest.json",
                )
                readManifestSummary(ws.id, mirrorPath, manifestFile)?.let { ws.id to it }
            }
        }
        loaded.forEach { (wsId, summary) ->
            val current = syncResults[wsId]
            if (current == null || summary.syncedAt >= current.syncedAt) {
                syncResults[wsId] = summary
            }
        }
    }

    Scaffold(
        topBar = {
            LargeFlexibleTopAppBar(
                title = { Text(stringResource(R.string.kairos_i18n_bridge_page_title)) },
                navigationIcon = { BackButton() },
                scrollBehavior = scrollBehavior,
                colors = CustomColors.topBarColors,
            )
        },
        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        containerColor = CustomColors.topBarColors.containerColor,
    ) { contentPadding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = contentPadding + PaddingValues(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            item(key = "sync_policy") {
                CardGroup(
                    title = { Text(stringResource(R.string.kairos_i18n_bridge_sync_policy_title)) },
                ) {
                    switchItem(
                        checked = settings.chronosSetting.autoSyncRpDataOnWorkshopTurn,
                        onCheckedChange = { enabled ->
                            vm.updateSettings {
                                it.copy(
                                    chronosSetting = it.chronosSetting.copy(
                                        autoSyncRpDataOnWorkshopTurn = enabled
                                    )
                                )
                            }
                        },
                        leadingContent = {
                            CardGroupIcon(
                                HugeIcons.Link01,
                                containerColor = MaterialTheme.colorScheme.tertiaryContainer,
                                contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
                            )
                        },
                        headlineContent = { Text(stringResource(R.string.kairos_i18n_bridge_auto_sync_title)) },
                        supportingContent = {
                            Text(stringResource(R.string.kairos_i18n_bridge_auto_sync_desc, mirrorPath))
                        },
                    )
                }
            }

            item(key = "workspace_mirrors") {
                val scopeByWsId = remember(settings, workspaces) {
                    workspaces.associate { ws -> ws.id to rpDataExporter.resolveScope(settings, ws.id) }
                }
                CardGroup(
                    title = { Text(stringResource(R.string.kairos_i18n_bridge_mirrors_group_title, workspaces.size)) },
                ) {
                    if (workspaces.isEmpty()) {
                        item(
                            onClick = { navController.navigate(Screen.Workspaces) },
                            headlineContent = { Text(stringResource(R.string.kairos_i18n_bridge_no_workspace_title)) },
                            supportingContent = { Text(stringResource(R.string.kairos_i18n_bridge_no_workspace_desc)) },
                            trailingContent = { Icon(HugeIcons.ArrowRight01, contentDescription = null) },
                        )
                    } else {
                        if (localWorkspaces.size >= 2) {
                            formItem(
                                headlineContent = {
                                    Text(stringResource(R.string.kairos_opt_p1_bridge_sync_all_title))
                                },
                                supportingContent = {
                                    Text(
                                        stringResource(
                                            R.string.kairos_opt_p1_bridge_sync_all_desc,
                                            localWorkspaces.size,
                                        )
                                    )
                                },
                            ) {
                                FilledTonalButton(
                                    enabled = !isSyncingAll && syncingWorkspaceId == null,
                                    onClick = {
                                        if (isSyncingAll || syncingWorkspaceId != null) return@FilledTonalButton
                                        val targets = localWorkspaces.toList()
                                        val currentSettings = settings
                                        isSyncingAll = true
                                        scope.launch {
                                            var successCount = 0
                                            var skippedCount = 0
                                            var failedCount = 0
                                            try {
                                                for (ws in targets) {
                                                    syncingWorkspaceId = ws.id
                                                    try {
                                                        val summary = rpDataExporter.sync(ws.id, currentSettings)
                                                        syncResults[ws.id] = summary
                                                        if (summary.skippedReason != null) {
                                                            skippedCount++
                                                        } else {
                                                            successCount++
                                                        }
                                                    } catch (e: CancellationException) {
                                                        throw e
                                                    } catch (_: Throwable) {
                                                        failedCount++
                                                    }
                                                }
                                                when {
                                                    failedCount > 0 && skippedCount > 0 -> {
                                                        toaster.show(
                                                            context.getString(
                                                                R.string.kairos_opt_p1_bridge_sync_all_partial_skipped_toast,
                                                                successCount,
                                                                skippedCount,
                                                                failedCount,
                                                            ),
                                                            type = ToastType.Error,
                                                        )
                                                    }
                                                    failedCount > 0 -> {
                                                        toaster.show(
                                                            context.getString(
                                                                R.string.kairos_opt_p1_bridge_sync_all_partial_toast,
                                                                successCount,
                                                                failedCount,
                                                            ),
                                                            type = ToastType.Error,
                                                        )
                                                    }
                                                    skippedCount > 0 -> {
                                                        toaster.show(
                                                            context.getString(
                                                                R.string.kairos_opt_p1_bridge_sync_all_skipped_toast,
                                                                successCount,
                                                                skippedCount,
                                                            ),
                                                            type = ToastType.Info,
                                                        )
                                                    }
                                                    else -> {
                                                        toaster.show(
                                                            context.getString(
                                                                R.string.kairos_opt_p1_bridge_sync_all_success_toast,
                                                                successCount,
                                                            ),
                                                            type = ToastType.Success,
                                                        )
                                                    }
                                                }
                                            } finally {
                                                syncingWorkspaceId = null
                                                isSyncingAll = false
                                            }
                                        }
                                    },
                                ) {
                                    if (isSyncingAll) {
                                        CircularProgressIndicator(
                                            modifier = Modifier.size(16.dp),
                                            strokeWidth = 2.dp,
                                        )
                                    } else {
                                        Icon(
                                            HugeIcons.Refresh01,
                                            contentDescription = null,
                                            modifier = Modifier.size(16.dp),
                                        )
                                    }
                                    Spacer(Modifier.width(6.dp))
                                    Text(
                                        if (isSyncingAll) {
                                            stringResource(R.string.kairos_opt_p1_bridge_btn_syncing_all)
                                        } else {
                                            stringResource(
                                                R.string.kairos_opt_p1_bridge_btn_sync_all,
                                                localWorkspaces.size,
                                            )
                                        }
                                    )
                                }
                            }
                        }
                        workspaces.forEach { ws ->
                            val isLocal = ws.capabilities().localFiles
                            val scopeInfo = scopeByWsId[ws.id] ?: rpDataExporter.resolveScope(settings, ws.id)
                            val lastSummary = syncResults[ws.id]
                            val isSyncing = syncingWorkspaceId == ws.id
                            formItem(
                                headlineContent = { Text(ws.name) },
                                supportingContent = {
                                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                        Text(
                                            if (scopeInfo.isBoundSubset) {
                                                stringResource(
                                                    R.string.kairos_i18n_bridge_scope_bound,
                                                    scopeInfo.assistants.size,
                                                )
                                            } else {
                                                stringResource(
                                                    R.string.kairos_i18n_bridge_scope_all,
                                                    scopeInfo.assistants.size,
                                                )
                                            }
                                        )
                                        if (!isLocal) {
                                            Text(
                                                text = stringResource(R.string.kairos_i18n_bridge_remote_ssh_hint),
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            )
                                        } else if (lastSummary != null) {
                                            if (lastSummary.skippedReason != null) {
                                                Text(
                                                    text = localizeSkippedReason(context, lastSummary.skippedReason),
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                )
                                            } else {
                                                val convs = lastSummary.characters.sumOf { it.conversationCount }
                                                val memFiles = lastSummary.characters.sumOf { it.memoryFileCount }
                                                val nodes = lastSummary.characters.sumOf { it.graphNodeCount }
                                                val edges = lastSummary.characters.sumOf { it.graphEdgeCount }
                                                val timeLabel = formatSyncTimestamp(context, lastSummary.syncedAt)
                                                Text(
                                                    text = stringResource(
                                                        R.string.kairos_i18n_bridge_last_sync_summary,
                                                        timeLabel,
                                                        lastSummary.characters.size,
                                                        convs,
                                                        memFiles,
                                                        nodes,
                                                        edges,
                                                    ),
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = MaterialTheme.colorScheme.primary,
                                                )
                                            }
                                        }
                                    }
                                },
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    FilledTonalButton(
                                        enabled = isLocal && !isSyncingAll && syncingWorkspaceId == null,
                                        onClick = {
                                            syncingWorkspaceId = ws.id
                                            scope.launch {
                                                try {
                                                    val summary = rpDataExporter.sync(ws.id, settings)
                                                    syncResults[ws.id] = summary
                                                    if (summary.skippedReason != null) {
                                                        toaster.show(
                                                            localizeSkippedReason(context, summary.skippedReason),
                                                            type = ToastType.Info,
                                                        )
                                                    } else {
                                                        toaster.show(
                                                            context.getString(
                                                                R.string.kairos_i18n_bridge_sync_success_toast,
                                                                summary.characters.size,
                                                                ws.name,
                                                            ),
                                                            type = ToastType.Success,
                                                        )
                                                    }
                                                } catch (e: CancellationException) {
                                                    throw e
                                                } catch (err: Throwable) {
                                                    toaster.show(
                                                        context.getString(
                                                            R.string.kairos_i18n_bridge_sync_failed_toast,
                                                            err.message.orEmpty(),
                                                        ),
                                                        type = ToastType.Error,
                                                    )
                                                } finally {
                                                    syncingWorkspaceId = null
                                                }
                                            }
                                        },
                                    ) {
                                        if (isSyncing) {
                                            CircularProgressIndicator(
                                                modifier = Modifier.size(16.dp),
                                                strokeWidth = 2.dp,
                                            )
                                        } else {
                                            Icon(HugeIcons.Refresh01, contentDescription = null, modifier = Modifier.size(16.dp))
                                        }
                                        Spacer(Modifier.width(6.dp))
                                        Text(
                                            when {
                                                !isLocal -> stringResource(R.string.kairos_i18n_bridge_btn_remote_no_mirror)
                                                isSyncing -> stringResource(R.string.kairos_i18n_bridge_btn_syncing)
                                                else -> stringResource(R.string.kairos_i18n_bridge_btn_sync_now)
                                            }
                                        )
                                    }
                                    OutlinedButton(
                                        onClick = { navController.navigate(Screen.WorkspaceDetail(ws.id)) },
                                    ) {
                                        Text(stringResource(R.string.kairos_i18n_bridge_btn_open_workspace))
                                    }
                                }
                            }
                        }
                    }
                }
            }

            item(key = "quick_links") {
                CardGroup(
                    title = { Text(stringResource(R.string.kairos_i18n_bridge_quick_links_title)) },
                ) {
                    item(
                        onClick = { navController.navigate(Screen.Workspaces) },
                        leadingContent = {
                            CardGroupIcon(
                                HugeIcons.FolderCode,
                                containerColor = MaterialTheme.colorScheme.secondaryContainer,
                                contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                            )
                        },
                        headlineContent = { Text(stringResource(R.string.kairos_i18n_bridge_link_workspaces_title)) },
                        supportingContent = { Text(stringResource(R.string.kairos_i18n_bridge_link_workspaces_desc)) },
                        trailingContent = { Icon(HugeIcons.ArrowRight01, contentDescription = null) },
                    )
                    item(
                        onClick = { navController.navigate(Screen.Skills) },
                        leadingContent = {
                            CardGroupIcon(
                                HugeIcons.Puzzle,
                                containerColor = MaterialTheme.colorScheme.secondaryContainer,
                                contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                            )
                        },
                        headlineContent = { Text(stringResource(R.string.kairos_i18n_bridge_link_skills_title)) },
                        supportingContent = { Text(stringResource(R.string.kairos_i18n_bridge_link_skills_desc)) },
                        trailingContent = { Icon(HugeIcons.ArrowRight01, contentDescription = null) },
                    )
                }
            }
        }
    }
}

private val SYNC_TIME_FORMATTER: DateTimeFormatter =
    DateTimeFormatter.ofPattern("MM-dd HH:mm").withZone(ZoneId.systemDefault())

private fun formatSyncTimestamp(context: Context, epochMillis: Long): String {
    if (epochMillis <= 0L) return context.getString(R.string.kairos_i18n_bridge_unknown_time)
    return SYNC_TIME_FORMATTER.format(Instant.ofEpochMilli(epochMillis))
}

private fun localizeSkippedReason(context: Context, reason: String): String = when {
    reason.contains("Remote workspace", ignoreCase = true) ->
        context.getString(R.string.kairos_i18n_bridge_skip_remote)
    reason.contains("Workspace not found", ignoreCase = true) ->
        context.getString(R.string.kairos_i18n_bridge_skip_not_found)
    else -> context.getString(R.string.kairos_i18n_bridge_skip_default)
}

private fun readManifestSummary(
    workspaceId: String,
    rootfsBaseDir: String,
    manifestFile: File,
): RpSyncSummary? {
    if (!manifestFile.isFile) return null
    return runCatching {
        val obj = Json.parseToJsonElement(manifestFile.readText()).jsonObject
        val syncedAt = obj["synced_at"]?.jsonPrimitive?.longOrNull ?: manifestFile.lastModified()
        val isBoundSubset = obj["scope_mode"]?.jsonPrimitive?.contentOrNull == "bound_characters"
        val chars = obj["characters"]?.jsonArray.orEmpty().mapNotNull { elem ->
            val item = elem.jsonObject
            RpSyncCharacterSummary(
                assistantId = item["assistant_id"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                memoryId = item["memory_id"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                name = item["name"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                slug = item["slug"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                conversationCount = item["conversation_count"]?.jsonPrimitive?.intOrNull ?: 0,
                updatedConversations = 0,
                memoryFileCount = item["memory_file_count"]?.jsonPrimitive?.intOrNull ?: 0,
                graphNodeCount = item["graph_node_count"]?.jsonPrimitive?.intOrNull ?: 0,
                graphEdgeCount = item["graph_edge_count"]?.jsonPrimitive?.intOrNull ?: 0,
                rootfsDir = item["dir"]?.jsonPrimitive?.contentOrNull.orEmpty(),
            )
        }
        RpSyncSummary(
            workspaceId = workspaceId,
            syncedAt = syncedAt,
            isBoundSubset = isBoundSubset,
            rootfsBaseDir = rootfsBaseDir,
            characters = chars,
        )
    }.getOrNull()
}
