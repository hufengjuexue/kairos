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
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LargeFlexibleTopAppBar
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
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
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import me.rerere.ai.provider.ModelType
import me.rerere.hugeicons.HugeIcons
import me.rerere.hugeicons.stroke.ArrowRight01
import me.rerere.hugeicons.stroke.Brain02
import me.rerere.hugeicons.stroke.Clean
import me.rerere.hugeicons.stroke.Database02
import me.rerere.hugeicons.stroke.Layers01
import me.rerere.hugeicons.stroke.Sparkles
import me.rerere.rikkahub.R
import me.rerere.rikkahub.Screen
import me.rerere.rikkahub.data.ai.VectorStoreCache
import me.rerere.rikkahub.data.ai.resolveDecisionModel
import me.rerere.rikkahub.data.ai.resolveEmbeddingModel
import me.rerere.rikkahub.data.ai.transformers.MemoryVectorTailTransformer
import me.rerere.rikkahub.data.datastore.AUTO_COMPRESS_THRESHOLD_RANGE
import me.rerere.rikkahub.ui.components.ai.ModelField
import me.rerere.rikkahub.ui.components.ai.ModelListSheet
import me.rerere.rikkahub.ui.components.ai.rememberModelListState
import me.rerere.rikkahub.ui.components.nav.BackButton
import me.rerere.rikkahub.ui.components.ui.CardGroup
import me.rerere.rikkahub.ui.components.ui.CardGroupIcon
import me.rerere.rikkahub.ui.components.ui.CardGroupValue
import me.rerere.rikkahub.ui.components.ui.switchItem
import me.rerere.rikkahub.ui.context.LocalNavController
import me.rerere.rikkahub.ui.context.LocalToaster
import me.rerere.rikkahub.ui.theme.CustomColors
import me.rerere.rikkahub.utils.fileSizeToString
import me.rerere.rikkahub.utils.plus
import me.rerere.ui.components.RikkaConfirmDialog
import me.rerere.ui.toast.ToastType
import org.koin.androidx.compose.koinViewModel
import kotlin.math.roundToInt

/**
 * Chronos · 记忆与世界演进总控中心：
 * 统一收口尾部向量检索（Embedding 2 / Decision 2）、长剧情上下文压缩、
 * 跨角色自动做梦策略与本地 VEC1 向量缓存维护。
 */
@Composable
fun SettingMemoryPage(vm: SettingVM = koinViewModel()) {
    val settings by vm.settings.collectAsStateWithLifecycle()
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    val navController = LocalNavController.current
    val context = LocalContext.current
    val toaster = LocalToaster.current
    val scope = rememberCoroutineScope()

    val embeddingModel = rememberModelListState(
        modelId = settings.vectorStorageModelId,
        providers = settings.providers,
        type = ModelType.EMBEDDING,
    )
    val decisionModel = rememberModelListState(
        modelId = settings.vectorDecisionModelId,
        providers = settings.providers,
        type = ModelType.DECISION,
        allowedTypes = setOf(ModelType.DECISION, ModelType.CHAT),
    )
    val resolvedEmbedding = remember(settings) { settings.resolveEmbeddingModel()?.second }
    val resolvedDecision = remember(settings) { settings.resolveDecisionModel()?.second }

    var cacheStats by remember { mutableStateOf<VectorStoreCache.Stats?>(null) }
    var showClearCacheConfirm by remember { mutableStateOf(false) }

    fun reloadCacheStats() {
        scope.launch {
            cacheStats = withContext(Dispatchers.IO) { VectorStoreCache.stats(context) }
        }
    }

    LaunchedEffect(Unit) {
        reloadCacheStats()
    }

    val dreamEnabledCount = remember(settings.assistants) {
        settings.assistants.count { it.enableMemory && it.autoConsolidateMemory }
    }

    Scaffold(
        topBar = {
            LargeFlexibleTopAppBar(
                title = { Text("记忆与世界演进") },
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
            item(key = "vector_recall") {
                val containerColor = MaterialTheme.colorScheme.secondaryContainer
                val contentColor = MaterialTheme.colorScheme.onSecondaryContainer
                CardGroup(
                    title = { Text("尾部向量召回与精排管线") },
                ) {
                    switchItem(
                        checked = settings.vectorStorageEnabled,
                        onCheckedChange = { v -> vm.updateSettings { it.copy(vectorStorageEnabled = v) } },
                        leadingContent = {
                            CardGroupIcon(
                                HugeIcons.Layers01,
                                containerColor = containerColor,
                                contentColor = contentColor,
                            )
                        },
                        headlineContent = { Text("启用尾部记忆向量检索") },
                        supportingContent = {
                            Text("对记忆档案、关系图谱与溢出早年对话做非对称检索，仅尾部注入死保 Prompt Caching")
                        },
                    )
                    if (settings.vectorStorageEnabled) {
                        formItem(
                            headlineContent = { Text("嵌入模型 (Embedding 2)") },
                            supportingContent = {
                                Text("一阶段语义海选并持久化 VEC1 本地缓存；留空自动匹配可用嵌入模型或词法兜底")
                            },
                            leadingContent = {
                                CardGroupIcon(
                                    HugeIcons.Database02,
                                    containerColor = containerColor,
                                    contentColor = contentColor,
                                )
                            },
                        ) {
                            ModelField(
                                model = embeddingModel.currentModel,
                                onClick = { embeddingModel.open() },
                                placeholder = resolvedEmbedding?.displayName?.let { "自动匹配：$it" }
                                    ?: "自动匹配（无嵌入模型时走词法兜底）",
                                onClear = { vm.updateSettings { it.copy(vectorStorageModelId = null) } },
                            )
                        }
                        formItem(
                            headlineContent = { Text("决策重排模型 (Decision 2)") },
                            supportingContent = {
                                Text("对 48 条候选记忆结合 6000 字近期语境精排裁决，过滤无关误召回")
                            },
                            leadingContent = {
                                CardGroupIcon(
                                    HugeIcons.Sparkles,
                                    containerColor = MaterialTheme.colorScheme.tertiaryContainer,
                                    contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
                                )
                            },
                        ) {
                            ModelField(
                                model = decisionModel.currentModel,
                                onClick = { decisionModel.open() },
                                placeholder = resolvedDecision?.displayName?.let { "自动启用：$it" }
                                    ?: "自动匹配 Decision 模型（无则跳过重排）",
                                onClear = { vm.updateSettings { it.copy(vectorDecisionModelId = null) } },
                            )
                        }
                        formItem(
                            headlineContent = { Text("语义相似度阈值") },
                            supportingContent = { Text("越低召回越宽松，建议 20%~35% 交给 Decision 2 精排裁决") },
                            trailingContent = { CardGroupValue("${(settings.vectorStorageThreshold * 100).toInt()}%") },
                        ) {
                            Slider(
                                value = settings.vectorStorageThreshold,
                                onValueChange = { v -> vm.updateSettings { s -> s.copy(vectorStorageThreshold = v) } },
                                valueRange = 0.1f..0.8f,
                                steps = 13,
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                        formItem(
                            headlineContent = { Text("检索扫描深度") },
                            supportingContent = { Text("取最近几条非系统消息拼接为本轮 Embedding Query") },
                            trailingContent = { CardGroupValue("最近 ${settings.vectorStorageScanDepth} 条") },
                        ) {
                            Slider(
                                value = settings.vectorStorageScanDepth.toFloat().coerceIn(1f, 8f),
                                onValueChange = { v ->
                                    vm.updateSettings { s ->
                                        s.copy(vectorStorageScanDepth = v.roundToInt().coerceIn(1, 8))
                                    }
                                },
                                valueRange = 1f..8f,
                                steps = 6,
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                    }
                }
            }

            item(key = "context_compress") {
                CardGroup(
                    title = { Text("长剧情上下文保护") },
                ) {
                    switchItem(
                        checked = settings.enableAutoCompress,
                        onCheckedChange = {
                            vm.updateSettings { latest -> latest.copy(enableAutoCompress = it) }
                        },
                        supportingContent = { Text(stringResource(R.string.setting_display_page_auto_compress_desc)) },
                        headlineContent = { Text(stringResource(R.string.setting_display_page_auto_compress_title)) },
                    )
                    if (settings.enableAutoCompress) {
                        formItem(
                            headlineContent = { Text(stringResource(R.string.setting_display_page_auto_compress_threshold_title)) },
                            supportingContent = { Text(stringResource(R.string.setting_display_page_auto_compress_threshold_desc)) },
                            trailingContent = {
                                CardGroupValue("${(settings.autoCompressThreshold * 100).roundToInt()}%")
                            },
                        ) {
                            Slider(
                                value = settings.autoCompressThreshold,
                                onValueChange = {
                                    val value = (it * 20).roundToInt() / 20f
                                    vm.updateSettings { latest -> latest.copy(autoCompressThreshold = value) }
                                },
                                valueRange = AUTO_COMPRESS_THRESHOLD_RANGE,
                                steps = 8,
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                    }
                }
            }

            item(key = "auto_dream_overview") {
                val defaultAssistantName = stringResource(R.string.assistant_page_default_assistant)
                CardGroup(
                    title = { Text("跨角色自动做梦与关系图谱") },
                ) {
                    formItem(
                        headlineContent = { Text("全局自动做梦覆盖") },
                        supportingContent = {
                            Text("当前 $dreamEnabledCount / ${settings.assistants.size} 个角色已开启记忆与自动做梦整理")
                        },
                        leadingContent = {
                            CardGroupIcon(
                                HugeIcons.Brain02,
                                containerColor = MaterialTheme.colorScheme.primaryContainer,
                                contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                            )
                        },
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            FilledTonalButton(
                                onClick = {
                                    vm.updateSettings { s ->
                                        s.copy(
                                            assistants = s.assistants.map {
                                                it.copy(enableMemory = true, autoConsolidateMemory = true)
                                            }
                                        )
                                    }
                                    toaster.show("已为全部角色开启记忆与自动做梦", type = ToastType.Success)
                                },
                                modifier = Modifier.weight(1f),
                            ) {
                                Text("全部开启")
                            }
                            OutlinedButton(
                                onClick = {
                                    vm.updateSettings { s ->
                                        s.copy(
                                            assistants = s.assistants.map {
                                                it.copy(autoConsolidateMemory = false)
                                            }
                                        )
                                    }
                                    toaster.show("已暂停全部角色的后台自动做梦", type = ToastType.Info)
                                },
                                modifier = Modifier.weight(1f),
                            ) {
                                Text("全部暂停")
                            }
                        }
                    }
                    settings.assistants.forEach { assistant ->
                        val displayName = assistant.name.ifBlank { defaultAssistantName }
                        val statusText = when {
                            !assistant.enableMemory -> "记忆已关闭"
                            assistant.autoConsolidateMemory ->
                                "自动做梦已开 · 满 ${assistant.autoConsolidateTurnThreshold} 轮 / ${assistant.autoConsolidateCharThreshold} 字触发"
                            else -> "仅手动整理记忆"
                        }
                        item(
                            onClick = {
                                navController.navigate(Screen.AssistantMemory(assistant.id.toString()))
                            },
                            headlineContent = { Text(displayName) },
                            supportingContent = { Text(statusText) },
                            trailingContent = { Icon(HugeIcons.ArrowRight01, contentDescription = null) },
                        )
                    }
                }
            }

            item(key = "vector_cache") {
                val stats = cacheStats
                CardGroup(
                    title = { Text("本地 VEC1 向量缓存") },
                ) {
                    formItem(
                        headlineContent = { Text("非对称向量索引缓存") },
                        supportingContent = {
                            Text(
                                if (stats == null) {
                                    "正在统计缓存体积…"
                                } else {
                                    "已持久化 ${stats.fileCount} 条向量切片，占用 ${stats.totalBytes.fileSizeToString()}"
                                }
                            )
                        },
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            OutlinedButton(
                                onClick = { reloadCacheStats() },
                            ) {
                                Text("刷新统计")
                            }
                            FilledTonalButton(
                                onClick = { showClearCacheConfirm = true },
                                enabled = (stats?.fileCount ?: 0) > 0,
                            ) {
                                Icon(HugeIcons.Clean, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("清空并重建索引")
                            }
                        }
                    }
                }
            }
        }
    }

    ModelListSheet(state = embeddingModel) {
        vm.updateSettings { latest -> latest.copy(vectorStorageModelId = it.id) }
    }
    ModelListSheet(state = decisionModel) {
        vm.updateSettings { latest -> latest.copy(vectorDecisionModelId = it.id) }
    }

    RikkaConfirmDialog(
        show = showClearCacheConfirm,
        title = "清空本地向量缓存",
        confirmText = stringResource(R.string.confirm),
        dismissText = stringResource(R.string.cancel),
        onConfirm = {
            showClearCacheConfirm = false
            scope.launch {
                val removed = withContext(Dispatchers.IO) { VectorStoreCache.clearAll(context) }
                MemoryVectorTailTransformer.clearAllFrozenRecalls()
                reloadCacheStats()
                toaster.show("已清理 $removed 条本地向量缓存，下次对话将按最新嵌入模型自动重建", type = ToastType.Success)
            }
        },
        onDismiss = { showClearCacheConfirm = false },
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("仅清理本地向量索引缓存文件，不会删除任何角色记忆档案、关系图谱或聊天记录。")
        }
    }
}
