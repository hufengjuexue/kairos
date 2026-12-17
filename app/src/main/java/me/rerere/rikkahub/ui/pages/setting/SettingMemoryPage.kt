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
import androidx.lifecycle.compose.LifecycleResumeEffect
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
    var isClearing by remember { mutableStateOf(false) }

    fun reloadCacheStats() {
        scope.launch {
            cacheStats = withContext(Dispatchers.IO) { VectorStoreCache.stats(context) }
        }
    }

    LaunchedEffect(Unit) {
        reloadCacheStats()
    }
    LifecycleResumeEffect(Unit) {
        reloadCacheStats()
        onPauseOrDispose {}
    }

    val memoryEnabledCount = remember(settings.assistants) {
        settings.assistants.count { it.enableMemory }
    }
    val dreamEnabledCount = remember(settings.assistants) {
        settings.assistants.count { it.enableMemory && it.autoConsolidateMemory }
    }

    Scaffold(
        topBar = {
            LargeFlexibleTopAppBar(
                title = { Text(stringResource(R.string.kairos_i18n_mem_page_title)) },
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
                    title = { Text(stringResource(R.string.kairos_i18n_mem_vector_pipeline_title)) },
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
                        headlineContent = { Text(stringResource(R.string.kairos_i18n_mem_vector_enable_title)) },
                        supportingContent = {
                            Text(stringResource(R.string.kairos_i18n_mem_vector_enable_desc))
                        },
                    )
                    if (settings.vectorStorageEnabled) {
                        formItem(
                            headlineContent = { Text(stringResource(R.string.kairos_i18n_mem_embedding_model_title)) },
                            supportingContent = {
                                Text(stringResource(R.string.kairos_i18n_mem_embedding_model_desc))
                            },
                            leadingContent = {
                                CardGroupIcon(
                                    HugeIcons.Database02,
                                    containerColor = containerColor,
                                    contentColor = contentColor,
                                )
                            },
                        ) {
                            val resolvedEmbeddingName = resolvedEmbedding?.displayName
                            ModelField(
                                model = embeddingModel.currentModel,
                                onClick = { embeddingModel.open() },
                                placeholder = if (resolvedEmbeddingName != null) {
                                    stringResource(R.string.kairos_i18n_mem_embedding_auto_match, resolvedEmbeddingName)
                                } else {
                                    stringResource(R.string.kairos_i18n_mem_embedding_auto_fallback)
                                },
                                onClear = { vm.updateSettings { it.copy(vectorStorageModelId = null) } },
                            )
                        }
                        formItem(
                            headlineContent = { Text(stringResource(R.string.kairos_i18n_mem_decision_model_title)) },
                            supportingContent = {
                                Text(stringResource(R.string.kairos_i18n_mem_decision_model_desc))
                            },
                            leadingContent = {
                                CardGroupIcon(
                                    HugeIcons.Sparkles,
                                    containerColor = MaterialTheme.colorScheme.tertiaryContainer,
                                    contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
                                )
                            },
                        ) {
                            val resolvedDecisionName = resolvedDecision?.displayName
                            ModelField(
                                model = decisionModel.currentModel,
                                onClick = { decisionModel.open() },
                                placeholder = if (resolvedDecisionName != null) {
                                    stringResource(R.string.kairos_i18n_mem_decision_auto_enabled, resolvedDecisionName)
                                } else {
                                    stringResource(R.string.kairos_i18n_mem_decision_auto_fallback)
                                },
                                onClear = { vm.updateSettings { it.copy(vectorDecisionModelId = null) } },
                            )
                        }
                        formItem(
                            headlineContent = { Text(stringResource(R.string.kairos_i18n_mem_similarity_threshold_title)) },
                            supportingContent = { Text(stringResource(R.string.kairos_i18n_mem_similarity_threshold_desc)) },
                            trailingContent = {
                                CardGroupValue("${(settings.vectorStorageThreshold.coerceIn(0.1f, 0.8f) * 100).roundToInt()}%")
                            },
                        ) {
                            Slider(
                                value = settings.vectorStorageThreshold.coerceIn(0.1f, 0.8f),
                                onValueChange = { v ->
                                    val snapped = ((v * 20f).roundToInt() / 20f).coerceIn(0.1f, 0.8f)
                                    vm.updateSettings { s -> s.copy(vectorStorageThreshold = snapped) }
                                },
                                valueRange = 0.1f..0.8f,
                                steps = 13,
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                        formItem(
                            headlineContent = { Text(stringResource(R.string.kairos_i18n_mem_scan_depth_title)) },
                            supportingContent = { Text(stringResource(R.string.kairos_i18n_mem_scan_depth_desc)) },
                            trailingContent = {
                                CardGroupValue(
                                    stringResource(R.string.kairos_i18n_mem_scan_depth_value, settings.vectorStorageScanDepth)
                                )
                            },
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
                    title = { Text(stringResource(R.string.kairos_i18n_mem_context_protect_title)) },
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
                    title = { Text(stringResource(R.string.kairos_i18n_mem_auto_dream_group_title)) },
                ) {
                    formItem(
                        headlineContent = { Text(stringResource(R.string.kairos_i18n_mem_auto_dream_override_title)) },
                        supportingContent = {
                            Text(
                                stringResource(
                                    R.string.kairos_i18n_mem_auto_dream_override_desc,
                                    dreamEnabledCount,
                                    memoryEnabledCount,
                                )
                            )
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
                                    val eligibleCount = settings.assistants.count { it.enableMemory }
                                    if (eligibleCount == 0) {
                                        toaster.show(
                                            context.getString(R.string.kairos_i18n_mem_auto_dream_no_eligible_toast),
                                            type = ToastType.Info,
                                        )
                                    } else {
                                        vm.updateSettings { s ->
                                            s.copy(
                                                assistants = s.assistants.map { assistant ->
                                                    if (assistant.enableMemory) {
                                                        assistant.copy(autoConsolidateMemory = true)
                                                    } else {
                                                        assistant
                                                    }
                                                }
                                            )
                                        }
                                        val skipped = settings.assistants.size - eligibleCount
                                        val msg = if (skipped > 0) {
                                            context.getString(
                                                R.string.kairos_i18n_mem_auto_dream_enabled_partial_toast,
                                                eligibleCount,
                                                skipped,
                                            )
                                        } else {
                                            context.getString(
                                                R.string.kairos_i18n_mem_auto_dream_enabled_all_toast,
                                                eligibleCount,
                                            )
                                        }
                                        toaster.show(msg, type = ToastType.Success)
                                    }
                                },
                                modifier = Modifier.weight(1f),
                            ) {
                                Text(stringResource(R.string.kairos_i18n_mem_auto_dream_enable_all))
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
                                    toaster.show(
                                        context.getString(R.string.kairos_i18n_mem_auto_dream_paused_all_toast),
                                        type = ToastType.Info,
                                    )
                                },
                                modifier = Modifier.weight(1f),
                            ) {
                                Text(stringResource(R.string.kairos_i18n_mem_auto_dream_pause_all))
                            }
                        }
                    }
                    settings.assistants.forEach { assistant ->
                        val displayName = assistant.name.ifBlank { defaultAssistantName }
                        item(
                            onClick = {
                                navController.navigate(Screen.AssistantMemory(assistant.id.toString()))
                            },
                            headlineContent = { Text(displayName) },
                            supportingContent = {
                                val statusText = when {
                                    !assistant.enableMemory -> stringResource(R.string.kairos_i18n_mem_assistant_status_disabled)
                                    assistant.autoConsolidateMemory -> stringResource(
                                        R.string.kairos_i18n_mem_assistant_status_auto_dream,
                                        assistant.autoConsolidateTurnThreshold,
                                        assistant.autoConsolidateCharThreshold,
                                    )
                                    else -> stringResource(R.string.kairos_i18n_mem_assistant_status_manual)
                                }
                                Text(statusText)
                            },
                            trailingContent = { Icon(HugeIcons.ArrowRight01, contentDescription = null) },
                        )
                    }
                }
            }

            item(key = "vector_cache") {
                val stats = cacheStats
                CardGroup(
                    title = { Text(stringResource(R.string.kairos_i18n_mem_vec_cache_group_title)) },
                ) {
                    formItem(
                        headlineContent = { Text(stringResource(R.string.kairos_i18n_mem_vec_cache_title)) },
                        supportingContent = {
                            Text(
                                if (stats == null) {
                                    stringResource(R.string.kairos_i18n_mem_vec_cache_counting)
                                } else {
                                    stringResource(
                                        R.string.kairos_i18n_mem_vec_cache_stats,
                                        stats.fileCount,
                                        stats.totalBytes.fileSizeToString(),
                                    )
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
                                enabled = !isClearing,
                            ) {
                                Text(stringResource(R.string.kairos_i18n_mem_vec_cache_refresh))
                            }
                            FilledTonalButton(
                                onClick = { showClearCacheConfirm = true },
                                enabled = !isClearing && (stats?.fileCount ?: 0) > 0,
                            ) {
                                if (isClearing) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(16.dp),
                                        strokeWidth = 2.dp,
                                    )
                                } else {
                                    Icon(HugeIcons.Clean, contentDescription = null, modifier = Modifier.size(18.dp))
                                }
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    if (isClearing) {
                                        stringResource(R.string.kairos_i18n_mem_vec_cache_clearing)
                                    } else {
                                        stringResource(R.string.kairos_i18n_mem_vec_cache_clear_rebuild)
                                    }
                                )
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
        title = stringResource(R.string.kairos_i18n_mem_vec_cache_clear_dialog_title),
        confirmText = stringResource(R.string.confirm),
        dismissText = stringResource(R.string.cancel),
        onConfirm = {
            if (isClearing) return@RikkaConfirmDialog
            showClearCacheConfirm = false
            isClearing = true
            scope.launch {
                try {
                    val removed = withContext(Dispatchers.IO) { VectorStoreCache.clearAll(context) }
                    MemoryVectorTailTransformer.clearAllFrozenRecalls()
                    MemoryVectorTailTransformer.resetFailureCooldowns()
                    cacheStats = withContext(Dispatchers.IO) { VectorStoreCache.stats(context) }
                    toaster.show(
                        context.getString(R.string.kairos_i18n_mem_vec_cache_cleared_toast, removed),
                        type = ToastType.Success,
                    )
                } finally {
                    isClearing = false
                }
            }
        },
        onDismiss = { showClearCacheConfirm = false },
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(stringResource(R.string.kairos_i18n_mem_vec_cache_clear_dialog_desc))
        }
    }
}
