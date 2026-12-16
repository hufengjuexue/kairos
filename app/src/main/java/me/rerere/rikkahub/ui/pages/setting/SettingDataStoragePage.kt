package me.rerere.rikkahub.ui.pages.setting

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.Icon
import androidx.compose.material3.LargeFlexibleTopAppBar
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import me.rerere.hugeicons.HugeIcons
import me.rerere.hugeicons.stroke.ArrowRight01
import me.rerere.hugeicons.stroke.ChartColumn
import me.rerere.hugeicons.stroke.Database02
import me.rerere.hugeicons.stroke.FloppyDisk
import me.rerere.hugeicons.stroke.Layers01
import me.rerere.rikkahub.R
import me.rerere.rikkahub.Screen
import me.rerere.rikkahub.data.ai.VectorStoreCache
import me.rerere.rikkahub.data.files.FilesManager
import me.rerere.rikkahub.ui.components.nav.BackButton
import me.rerere.rikkahub.ui.components.ui.CardGroup
import me.rerere.rikkahub.ui.components.ui.CardGroupIcon
import me.rerere.rikkahub.ui.context.LocalNavController
import me.rerere.rikkahub.ui.theme.CustomColors
import me.rerere.rikkahub.utils.fileSizeToString
import me.rerere.rikkahub.utils.plus
import org.koin.androidx.compose.koinViewModel
import org.koin.compose.koinInject
import java.util.concurrent.TimeUnit

/**
 * 数据与存储统一枢纽：
 * 聚合云端/本地备份恢复、聊天附件空间统计与清理、向量缓存与 AI 用量统计总览。
 */
@Composable
fun SettingDataStoragePage(
    vm: SettingVM = koinViewModel(),
    filesManager: FilesManager = koinInject(),
) {
    val settings by vm.settings.collectAsStateWithLifecycle()
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    val navController = LocalNavController.current
    val context = LocalContext.current

    val storageState by produceState(-1 to 0L) {
        value = filesManager.countChatFiles()
    }
    val vectorCacheStats by produceState<VectorStoreCache.Stats?>(null) {
        value = withContext(Dispatchers.IO) { VectorStoreCache.stats(context) }
    }

    val backupStatusText = run {
        val parts = buildList {
            if (settings.webDavConfig.url.isNotBlank()) add("WebDAV 已配")
            if (settings.s3Config.bucket.isNotBlank()) add("S3 已配")
            val last = settings.backupReminderConfig.lastBackupTime
            if (last > 0L) {
                val days = TimeUnit.MILLISECONDS.toDays((System.currentTimeMillis() - last).coerceAtLeast(0L))
                add(if (days == 0L) "今日已备份" else "${days} 天前备份")
            }
        }
        if (parts.isEmpty()) {
            stringResource(R.string.setting_page_data_backup_desc)
        } else {
            parts.joinToString(" · ")
        }
    }

    Scaffold(
        topBar = {
            LargeFlexibleTopAppBar(
                title = { Text("数据与存储") },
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
            item(key = "backup_and_storage") {
                val containerColor = MaterialTheme.colorScheme.secondaryContainer
                val contentColor = MaterialTheme.colorScheme.onSecondaryContainer
                CardGroup(
                    title = { Text("备份与本机存储") },
                ) {
                    item(
                        onClick = { navController.navigate(Screen.Backup) },
                        leadingContent = {
                            CardGroupIcon(
                                HugeIcons.Database02,
                                containerColor = containerColor,
                                contentColor = contentColor,
                            )
                        },
                        headlineContent = { Text(stringResource(R.string.setting_page_data_backup)) },
                        supportingContent = { Text(backupStatusText) },
                        trailingContent = { Icon(HugeIcons.ArrowRight01, contentDescription = null) },
                    )
                    item(
                        onClick = { navController.navigate(Screen.SettingFiles) },
                        leadingContent = {
                            CardGroupIcon(
                                HugeIcons.FloppyDisk,
                                containerColor = containerColor,
                                contentColor = contentColor,
                            )
                        },
                        headlineContent = { Text(stringResource(R.string.setting_page_chat_storage)) },
                        supportingContent = {
                            if (storageState.first == -1) {
                                Text(stringResource(R.string.calculating))
                            } else {
                                Text(
                                    stringResource(
                                        R.string.setting_page_chat_storage_desc,
                                        storageState.first,
                                        storageState.second / 1024 / 1024.0,
                                    )
                                )
                            }
                        },
                        trailingContent = { Icon(HugeIcons.ArrowRight01, contentDescription = null) },
                    )
                }
            }

            item(key = "cache_and_stats") {
                val containerColor = MaterialTheme.colorScheme.primaryContainer
                val contentColor = MaterialTheme.colorScheme.onPrimaryContainer
                CardGroup(
                    title = { Text("索引缓存与用量统计") },
                ) {
                    item(
                        onClick = { navController.navigate(Screen.SettingMemory) },
                        leadingContent = {
                            CardGroupIcon(
                                HugeIcons.Layers01,
                                containerColor = containerColor,
                                contentColor = contentColor,
                            )
                        },
                        headlineContent = { Text("VEC1 本地向量缓存") },
                        supportingContent = {
                            val stats = vectorCacheStats
                            Text(
                                if (stats == null) {
                                    "正在统计…"
                                } else {
                                    "${stats.fileCount} 条向量索引 · ${stats.totalBytes.fileSizeToString()}（前往记忆引擎管理）"
                                }
                            )
                        },
                        trailingContent = { Icon(HugeIcons.ArrowRight01, contentDescription = null) },
                    )
                    item(
                        onClick = { navController.navigate(Screen.Stats) },
                        leadingContent = {
                            CardGroupIcon(
                                HugeIcons.ChartColumn,
                                containerColor = containerColor,
                                contentColor = contentColor,
                            )
                        },
                        headlineContent = { Text("AI 用量与耗时统计") },
                        supportingContent = { Text("查看各模型 Token 消耗、调用频次与 3 模型召回耗时拆解") },
                        trailingContent = { Icon(HugeIcons.ArrowRight01, contentDescription = null) },
                    )
                }
            }
        }
    }
}
