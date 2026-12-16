package me.rerere.rikkahub.ui.pages.setting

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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch
import me.rerere.hugeicons.HugeIcons
import me.rerere.hugeicons.stroke.ArrowRight01
import me.rerere.hugeicons.stroke.FolderCode
import me.rerere.hugeicons.stroke.Link01
import me.rerere.hugeicons.stroke.Puzzle
import me.rerere.hugeicons.stroke.Refresh01
import me.rerere.rikkahub.Screen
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

/**
 * Kairos · Chronos 数据桥接中心：
 * 管控 Chronos 剧场资产（角色卡、记忆档案、关系图谱、历史对话）向 Kairos 工坊只读镜像目录
 * `/workspace/.kairos/rp/` 的自动/手动同步，打通前台演戏与后台脚本世界施工。
 */
@Composable
fun SettingChronosBridgePage(
    vm: SettingVM = koinViewModel(),
    workspaceRepository: WorkspaceRepository = koinInject(),
    rpDataExporter: WorkspaceRpDataExporter = koinInject(),
) {
    val settings by vm.settings.collectAsStateWithLifecycle()
    val workspaces by workspaceRepository.listFlow().collectAsStateWithLifecycle(initialValue = emptyList())
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    val navController = LocalNavController.current
    val toaster = LocalToaster.current
    val scope = rememberCoroutineScope()

    var syncingWorkspaceId by remember { mutableStateOf<String?>(null) }
    val syncResults = remember { mutableStateMapOf<String, RpSyncSummary>() }
    val mirrorPath = "${WorkspaceManager.ROOTFS_WORKSPACE_DIR}/${WorkspaceDefaults.RP_DATA_RELATIVE_DIR}"

    Scaffold(
        topBar = {
            LargeFlexibleTopAppBar(
                title = { Text("Chronos 数据桥接") },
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
                    title = { Text("剧场 ⇄ 工坊同步策略") },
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
                        headlineContent = { Text("工坊每轮对话前自动增量同步") },
                        supportingContent = {
                            Text("自动将最新角色档案、记忆 .md、时序图谱 graph.json 与对话镜像到 $mirrorPath，供 Python/rg 毫秒级检索")
                        },
                    )
                }
            }

            item(key = "workspace_mirrors") {
                val scopeByWsId = remember(settings, workspaces) {
                    workspaces.associate { ws -> ws.id to rpDataExporter.resolveScope(settings, ws.id) }
                }
                CardGroup(
                    title = { Text("各工坊项目镜像状态 (${workspaces.size})") },
                ) {
                    if (workspaces.isEmpty()) {
                        item(
                            onClick = { navController.navigate(Screen.Workspaces) },
                            headlineContent = { Text("尚未创建本地工坊项目") },
                            supportingContent = { Text("前往「工坊与运行环境」创建项目后即可同步 Chronos 剧场数据") },
                            trailingContent = { Icon(HugeIcons.ArrowRight01, contentDescription = null) },
                        )
                    } else {
                        workspaces.forEach { ws ->
                            val scopeInfo = scopeByWsId[ws.id] ?: rpDataExporter.resolveScope(settings, ws.id)
                            val lastSummary = syncResults[ws.id]
                            val isSyncing = syncingWorkspaceId == ws.id
                            val scopeText = if (scopeInfo.isBoundSubset) {
                                "聚焦 ${scopeInfo.assistants.size} 个绑定角色"
                            } else {
                                "开放全部 ${scopeInfo.assistants.size} 个角色（零强制绑定）"
                            }
                            formItem(
                                headlineContent = { Text(ws.name) },
                                supportingContent = {
                                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                        Text(scopeText)
                                        if (lastSummary != null) {
                                            val detail = lastSummary.skippedReason ?: run {
                                                val convs = lastSummary.characters.sumOf { it.conversationCount }
                                                val memFiles = lastSummary.characters.sumOf { it.memoryFileCount }
                                                val nodes = lastSummary.characters.sumOf { it.graphNodeCount }
                                                val edges = lastSummary.characters.sumOf { it.graphEdgeCount }
                                                "已同步 ${lastSummary.characters.size} 角色 · $convs 段对话 · $memFiles 记忆文件 · $nodes 节点/$edges 边"
                                            }
                                            Text(
                                                text = detail,
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.primary,
                                            )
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
                                        enabled = syncingWorkspaceId == null,
                                        onClick = {
                                            syncingWorkspaceId = ws.id
                                            scope.launch {
                                                runCatching { rpDataExporter.sync(ws.id, settings) }
                                                    .onSuccess { summary ->
                                                        syncResults[ws.id] = summary
                                                        val msg = summary.skippedReason
                                                            ?: "已同步 ${summary.characters.size} 个角色到 ${ws.name}"
                                                        toaster.show(msg, type = ToastType.Success)
                                                    }
                                                    .onFailure { err ->
                                                        toaster.show("同步失败：${err.message.orEmpty()}", type = ToastType.Error)
                                                    }
                                                syncingWorkspaceId = null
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
                                        Text(if (isSyncing) "同步中…" else "立即同步镜像")
                                    }
                                    OutlinedButton(
                                        onClick = { navController.navigate(Screen.WorkspaceDetail(ws.id)) },
                                    ) {
                                        Text("进入项目")
                                    }
                                }
                            }
                        }
                    }
                }
            }

            item(key = "quick_links") {
                CardGroup(
                    title = { Text("相关协同入口") },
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
                        headlineContent = { Text("工坊与运行环境") },
                        supportingContent = { Text("管理共享 Ubuntu 底座、本地与 SSH 项目") },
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
                        headlineContent = { Text("RP 施工技能包 (Skills)") },
                        supportingContent = { Text("查看与定制用于维护世界书、角色卡与记忆图谱的白盒技能") },
                        trailingContent = { Icon(HugeIcons.ArrowRight01, contentDescription = null) },
                    )
                }
            }
        }
    }
}
