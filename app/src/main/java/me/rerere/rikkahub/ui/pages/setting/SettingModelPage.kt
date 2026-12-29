package me.rerere.rikkahub.ui.pages.setting

import androidx.annotation.StringRes
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LargeFlexibleTopAppBar
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlin.math.roundToInt
import me.rerere.ai.provider.ModelType
import me.rerere.hugeicons.HugeIcons
import me.rerere.hugeicons.stroke.AiBrain01
import me.rerere.hugeicons.stroke.AiEditing
import me.rerere.hugeicons.stroke.ArrowDown01
import me.rerere.hugeicons.stroke.ArrowRight01
import me.rerere.hugeicons.stroke.ArrowUp01
import me.rerere.hugeicons.stroke.Brain02
import me.rerere.hugeicons.stroke.BubbleChat
import me.rerere.hugeicons.stroke.FolderCode
import me.rerere.hugeicons.stroke.Idea01
import me.rerere.hugeicons.stroke.Layers01
import me.rerere.hugeicons.stroke.ScanText
import me.rerere.hugeicons.stroke.Settings03
import me.rerere.hugeicons.stroke.Tick01
import me.rerere.hugeicons.stroke.Translate
import me.rerere.hugeicons.stroke.Zap
import me.rerere.rikkahub.R
import me.rerere.rikkahub.Screen
import me.rerere.rikkahub.data.ai.resolveDecisionModel
import me.rerere.rikkahub.data.ai.resolveEmbeddingModel
import me.rerere.rikkahub.data.datastore.Settings
import me.rerere.rikkahub.data.datastore.findEnabledModelById
import me.rerere.rikkahub.ui.components.ai.ModelField
import me.rerere.rikkahub.ui.components.ai.ModelListSheet
import me.rerere.rikkahub.ui.components.ai.ModelListState
import me.rerere.rikkahub.ui.components.ai.ReasoningButton
import me.rerere.rikkahub.ui.components.ai.rememberModelListState
import me.rerere.rikkahub.ui.components.nav.BackButton
import me.rerere.rikkahub.ui.components.onboarding.OnboardingGuideOverlay
import me.rerere.rikkahub.ui.components.ui.CardGroup
import me.rerere.rikkahub.ui.components.ui.CardGroupIcon
import me.rerere.rikkahub.ui.components.ui.CardGroupScope
import me.rerere.rikkahub.ui.components.ui.PagerTab
import me.rerere.rikkahub.ui.components.ui.PagerTabs
import me.rerere.rikkahub.ui.components.ui.switchItem
import me.rerere.rikkahub.ui.context.LocalNavController
import me.rerere.rikkahub.ui.theme.CustomColors
import org.koin.androidx.compose.koinViewModel

private enum class ModelSettingTab(
    override val icon: ImageVector,
    @param:StringRes private val labelRes: Int,
) : PagerTab {
    MODEL(HugeIcons.AiBrain01, R.string.setting_model_page_tab_model),
    PROMPT(HugeIcons.AiEditing, R.string.setting_model_page_tab_prompt);

    override val label: String
        @Composable get() = stringResource(labelRes)
}

@Composable
fun SettingModelPage(vm: SettingVM = koinViewModel()) {
    val settings by vm.settings.collectAsStateWithLifecycle()
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    val pagerState = rememberPagerState { ModelSettingTab.entries.size }
    val navController = LocalNavController.current
    var showGuideOverlay by remember { mutableStateOf(false) }

    Box(modifier = Modifier.fillMaxSize()) {
        Scaffold(
            containerColor = CustomColors.topBarColors.containerColor,
            topBar = {
                LargeFlexibleTopAppBar(
                    title = { Text(stringResource(R.string.setting_model_page_title)) },
                    navigationIcon = { BackButton() },
                    actions = {
                        IconButton(onClick = { showGuideOverlay = true }) {
                            Icon(
                                imageVector = HugeIcons.Idea01,
                                contentDescription = stringResource(R.string.kairos_i18n_model_guide_content_desc),
                            )
                        }
                    },
                    scrollBehavior = scrollBehavior,
                    colors = CustomColors.topBarColors,
                )
            },
            modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        ) { innerPadding ->
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(top = innerPadding.calculateTopPadding())
            ) {
                PagerTabs(
                    pagerState = pagerState,
                    tabs = ModelSettingTab.entries,
                    modifier = Modifier.padding(bottom = 4.dp),
                    contentPadding = PaddingValues(horizontal = 16.dp),
                )

                // 导航条的位置留在列表的内边距里，内容可以滚到它下面
                val contentPadding = PaddingValues(
                    start = 16.dp,
                    top = 8.dp,
                    end = 16.dp,
                    bottom = innerPadding.calculateBottomPadding() + 16.dp,
                )
                HorizontalPager(
                    state = pagerState,
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                ) { page ->
                    when (ModelSettingTab.entries[page]) {
                        ModelSettingTab.MODEL -> ModelSettingsPage(
                            settings = settings,
                            vm = vm,
                            contentPadding = contentPadding,
                            onReplayGuide = { showGuideOverlay = true },
                            onOpenMemory = { navController.navigate(Screen.SettingMemory) },
                        )

                        ModelSettingTab.PROMPT -> PromptSettingsPage(
                            settings = settings,
                            vm = vm,
                            contentPadding = contentPadding,
                        )
                    }
                }
            }
        }

        AnimatedVisibility(
            visible = showGuideOverlay,
            enter = fadeIn(),
            exit = fadeOut(),
        ) {
            OnboardingGuideOverlay(
                onFinish = { showGuideOverlay = false },
                onGoToProviders = {
                    showGuideOverlay = false
                    navController.navigate(Screen.SettingProvider)
                },
            )
        }
    }
}

@Composable
private fun ModelSettingsPage(
    settings: Settings,
    vm: SettingVM,
    contentPadding: PaddingValues,
    onReplayGuide: () -> Unit,
    onOpenMemory: () -> Unit,
) {
    val chatModel = rememberModelListState(
        modelId = settings.chatModelId,
        providers = settings.providers,
        type = ModelType.CHAT,
    )
    val fastModel = rememberModelListState(
        modelId = settings.fastModelId,
        providers = settings.providers,
        type = ModelType.CHAT,
    )
    val memoryModel = rememberModelListState(
        modelId = settings.memoryModelId,
        providers = settings.providers,
        type = ModelType.CHAT,
    )
    val workspaceModel = rememberModelListState(
        modelId = settings.workspaceModelId,
        providers = settings.providers,
        type = ModelType.CHAT,
    )
    val translateModel = rememberModelListState(
        modelId = settings.translateModeId,
        providers = settings.providers,
        type = ModelType.CHAT,
    )
    val ocrModel = rememberModelListState(
        modelId = settings.ocrModelId,
        providers = settings.providers,
        type = ModelType.CHAT,
    )

    var showUtilityModels by rememberSaveable { mutableStateOf(false) }

    // 与 SettingPage 完全同口径：仅已启用提供商下的有效模型且对应总开关打开时才计入就绪
    val effectiveChatModel = remember(settings) { settings.findEnabledModelById(settings.chatModelId) }
    val resolvedEmbedding = remember(settings) {
        if (settings.vectorStorageEnabled) settings.resolveEmbeddingModel()?.second else null
    }
    val resolvedDecision = remember(settings) {
        if (settings.vectorStorageEnabled) settings.resolveDecisionModel()?.second else null
    }

    val chatReady = effectiveChatModel != null
    val embeddingReady = settings.vectorStorageEnabled && resolvedEmbedding != null
    val decisionReady = settings.vectorStorageEnabled && resolvedDecision != null
    val coreReadyCount = listOf(chatReady, embeddingReady, decisionReady).count { it }

    val embeddingSlotLabel = when {
        !settings.vectorStorageEnabled -> stringResource(R.string.kairos_i18n_model_slot_disabled)
        resolvedEmbedding != null -> resolvedEmbedding.displayName
        else -> stringResource(R.string.kairos_i18n_model_slot_lexical_fallback)
    }
    val decisionSlotLabel = when {
        !settings.vectorStorageEnabled -> stringResource(R.string.kairos_i18n_model_slot_disabled)
        resolvedDecision != null -> resolvedDecision.displayName
        else -> stringResource(R.string.kairos_i18n_model_slot_inactive)
    }

    val recallSummaryPart = if (settings.vectorStorageEnabled) {
        val embeddingDisplay = resolvedEmbedding?.displayName
            ?: stringResource(R.string.kairos_i18n_model_lexical_fallback_detail)
        val decisionDisplay = resolvedDecision?.displayName
            ?: stringResource(R.string.kairos_i18n_model_slot_inactive)
        stringResource(
            R.string.kairos_i18n_model_pipeline_recall_on,
            embeddingDisplay,
            decisionDisplay,
            (settings.vectorStorageThreshold * 100).roundToInt(),
            settings.vectorStorageScanDepth,
        )
    } else {
        stringResource(R.string.kairos_i18n_model_pipeline_recall_off)
    }
    val autoCompressSummaryPart = if (settings.enableAutoCompress) {
        stringResource(
            R.string.kairos_i18n_model_pipeline_autocompress_on,
            (settings.autoCompressThreshold * 100).roundToInt(),
        )
    } else {
        stringResource(R.string.kairos_i18n_model_pipeline_autocompress_off)
    }
    val memoryPipelineSummary = "$recallSummaryPart · $autoCompressSummaryPart"

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = contentPadding,
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        // 顶部 3 模型协同总览仪表盘
        item(key = "core_overview") {
            CoreEngineOverviewCard(
                readyCount = coreReadyCount,
                chatModelName = effectiveChatModel?.displayName ?: stringResource(R.string.kairos_i18n_model_pending_select),
                chatReady = chatReady,
                embeddingLabel = embeddingSlotLabel,
                embeddingReady = embeddingReady,
                decisionLabel = decisionSlotLabel,
                decisionReady = decisionReady,
                onOpenGuide = onReplayGuide,
                onOpenMemory = onOpenMemory,
            )
        }

        // 01 主对话模型：灵魂与逻辑核心
        item(key = "core_chat") {
            val containerColor = MaterialTheme.colorScheme.primaryContainer
            val contentColor = MaterialTheme.colorScheme.onPrimaryContainer
            val chatModelTitle = stringResource(R.string.setting_model_page_chat_model)
            val chatModelDesc = stringResource(R.string.kairos_i18n_model_chat_desc)
            CardGroup(
                title = {
                    CoreSectionHeader(
                        badge = stringResource(R.string.kairos_i18n_model_chat_badge),
                        title = stringResource(R.string.kairos_i18n_model_chat_section_title),
                        badgeContainerColor = containerColor,
                        badgeContentColor = contentColor,
                    )
                },
            ) {
                modelItem(
                    icon = HugeIcons.BubbleChat,
                    title = chatModelTitle,
                    description = chatModelDesc,
                    state = chatModel,
                    iconContainerColor = containerColor,
                    iconContentColor = contentColor,
                )
            }
        }
        // 02 & 03 记忆与向量检索配置直达卡（单一真相源位于 SettingMemoryPage，消除重复控件）
        item(key = "memory_vector_entry") {
            val containerColor = MaterialTheme.colorScheme.secondaryContainer
            val contentColor = MaterialTheme.colorScheme.onSecondaryContainer
            CardGroup(
                title = {
                    CoreSectionHeader(
                        badge = stringResource(R.string.kairos_i18n_model_memory_badge),
                        title = stringResource(R.string.kairos_i18n_model_memory_section_title),
                        badgeContainerColor = containerColor,
                        badgeContentColor = contentColor,
                    )
                },
            ) {
                item(
                    onClick = onOpenMemory,
                    leadingContent = {
                        CardGroupIcon(
                            HugeIcons.Layers01,
                            containerColor = containerColor,
                            contentColor = contentColor,
                        )
                    },
                    headlineContent = { Text(stringResource(R.string.kairos_i18n_model_memory_entry_title)) },
                    supportingContent = { Text(memoryPipelineSummary) },
                    trailingContent = { Icon(HugeIcons.ArrowRight01, contentDescription = null) },
                )
            }
        }

        // 默认折叠的辅助功能模型（快速助手 / 独立做梦记忆 / 翻译 / OCR）
        item(key = "utility_toggle") {
            Surface(
                onClick = { showUtilityModels = !showUtilityModels },
                shape = RoundedCornerShape(20.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                border = BorderStroke(
                    1.dp,
                    MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
                ),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    CardGroupIcon(
                        icon = HugeIcons.Settings03,
                        containerColor = MaterialTheme.colorScheme.surfaceVariant,
                        contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = stringResource(R.string.kairos_i18n_model_utility_toggle_title),
                            style = MaterialTheme.typography.titleSmallEmphasized,
                        )
                        Text(
                            text = stringResource(R.string.kairos_i18n_model_utility_toggle_desc),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Icon(
                        imageVector = if (showUtilityModels) HugeIcons.ArrowUp01 else HugeIcons.ArrowDown01,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }

        item(key = "utility_panel") {
            AnimatedVisibility(
                visible = showUtilityModels,
                enter = fadeIn() + expandVertically(),
                exit = fadeOut() + shrinkVertically(),
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    val fastBg = MaterialTheme.colorScheme.tertiaryContainer
                    val fastFg = MaterialTheme.colorScheme.onTertiaryContainer
                    val fastModelTitle = stringResource(R.string.setting_model_page_fast_model)
                    val fastModelDesc = stringResource(R.string.setting_model_page_fast_model_desc)
                    val memoryModelTitle = stringResource(R.string.setting_model_page_memory_model)
                    val memoryModelDesc = stringResource(R.string.setting_model_page_memory_model_desc)
                    val memoryModelPlaceholder = stringResource(R.string.setting_model_page_memory_model_follow_fast)
                    val workspaceModelTitle = stringResource(R.string.kairos_i18n_model_workspace_title)
                    val workspaceModelDesc = stringResource(R.string.kairos_i18n_model_workspace_desc)
                    val workspaceModelPlaceholder = stringResource(R.string.kairos_i18n_model_workspace_placeholder)
                    CardGroup(
                        title = { Text(stringResource(R.string.kairos_i18n_model_utility_background_title)) },
                    ) {
                        modelItem(
                            icon = HugeIcons.Zap,
                            title = fastModelTitle,
                            description = fastModelDesc,
                            state = fastModel,
                            iconContainerColor = fastBg,
                            iconContentColor = fastFg,
                        )
                        item(
                            headlineContent = { Text(stringResource(R.string.assistant_page_thinking_budget)) },
                            trailingContent = {
                                ReasoningButton(
                                    reasoningLevel = settings.fastModelReasoningLevel,
                                    onUpdateReasoningLevel = {
                                        vm.updateSettings { latest -> latest.copy(fastModelReasoningLevel = it) }
                                    },
                                )
                            },
                        )
                        switchItem(
                            checked = settings.enableAutoTitle,
                            onCheckedChange = {
                                vm.updateSettings { latest -> latest.copy(enableAutoTitle = it) }
                            },
                            headlineContent = { Text(stringResource(R.string.setting_model_page_enable_auto_title)) },
                        )
                        switchItem(
                            checked = settings.enableSuggestion,
                            onCheckedChange = {
                                vm.updateSettings { latest -> latest.copy(enableSuggestion = it) }
                            },
                            headlineContent = { Text(stringResource(R.string.setting_model_page_enable_suggestion)) },
                        )
                        switchItem(
                            checked = settings.enableToolAutoApproval,
                            onCheckedChange = {
                                vm.updateSettings { latest -> latest.copy(enableToolAutoApproval = it) }
                            },
                            headlineContent = { Text(stringResource(R.string.setting_model_page_enable_tool_auto_approval)) },
                            supportingContent = {
                                Text(stringResource(R.string.setting_model_page_enable_tool_auto_approval_desc))
                            },
                        )
                        modelItem(
                            icon = HugeIcons.Brain02,
                            title = memoryModelTitle,
                            description = memoryModelDesc,
                            state = memoryModel,
                            iconContainerColor = fastBg,
                            iconContentColor = fastFg,
                            placeholder = memoryModelPlaceholder,
                            onClear = { vm.updateSettings { latest -> latest.copy(memoryModelId = null) } },
                        )
                        if (memoryModel.currentModel != null) {
                            item(
                                headlineContent = { Text(stringResource(R.string.assistant_page_thinking_budget)) },
                                trailingContent = {
                                    ReasoningButton(
                                        reasoningLevel = settings.memoryModelReasoningLevel,
                                        onUpdateReasoningLevel = {
                                            vm.updateSettings { latest -> latest.copy(memoryModelReasoningLevel = it) }
                                        },
                                    )
                                },
                            )
                        }
                        modelItem(
                            icon = HugeIcons.FolderCode,
                            title = workspaceModelTitle,
                            description = workspaceModelDesc,
                            state = workspaceModel,
                            iconContainerColor = fastBg,
                            iconContentColor = fastFg,
                            placeholder = workspaceModelPlaceholder,
                            onClear = { vm.updateSettings { latest -> latest.copy(workspaceModelId = null) } },
                        )
                        if (settings.workspaceModelId != null) {
                            item(
                                headlineContent = {
                                    Text(stringResource(R.string.kairos_opt_p1_model_workspace_reasoning_title))
                                },
                                supportingContent = {
                                    Text(stringResource(R.string.kairos_opt_p1_model_workspace_reasoning_desc))
                                },
                                trailingContent = {
                                    ReasoningButton(
                                        reasoningLevel = settings.workspaceModelReasoningLevel,
                                        onUpdateReasoningLevel = {
                                            vm.updateSettings { latest ->
                                                latest.copy(workspaceModelReasoningLevel = it)
                                            }
                                        },
                                    )
                                },
                            )
                        }
                    }

                    val toolBg = MaterialTheme.colorScheme.secondaryContainer
                    val toolFg = MaterialTheme.colorScheme.onSecondaryContainer
                    val translateModelTitle = stringResource(R.string.setting_model_page_translate_model)
                    val translateModelDesc = stringResource(R.string.setting_model_page_translate_model_desc)
                    val ocrModelTitle = stringResource(R.string.setting_model_page_ocr_model)
                    val ocrModelDesc = stringResource(R.string.setting_model_page_ocr_model_desc)
                    CardGroup(
                        title = { Text(stringResource(R.string.kairos_i18n_model_utility_tools_title)) },
                    ) {
                        modelItem(
                            icon = HugeIcons.Translate,
                            title = translateModelTitle,
                            description = translateModelDesc,
                            state = translateModel,
                            iconContainerColor = toolBg,
                            iconContentColor = toolFg,
                        )
                        modelItem(
                            icon = HugeIcons.ScanText,
                            title = ocrModelTitle,
                            description = ocrModelDesc,
                            state = ocrModel,
                            iconContainerColor = toolBg,
                            iconContentColor = toolFg,
                        )
                    }
                }
            }
        }
    }

    ModelListSheet(state = chatModel) {
        vm.updateSettings { latest -> latest.copy(chatModelId = it.id) }
    }
    ModelListSheet(state = fastModel) {
        vm.updateSettings { latest -> latest.copy(fastModelId = it.id) }
    }
    ModelListSheet(state = memoryModel) {
        vm.updateSettings { latest -> latest.copy(memoryModelId = it.id) }
    }
    ModelListSheet(state = workspaceModel) {
        vm.updateSettings { latest -> latest.copy(workspaceModelId = it.id) }
    }
    ModelListSheet(state = translateModel) {
        vm.updateSettings { latest -> latest.copy(translateModeId = it.id) }
    }
    ModelListSheet(state = ocrModel) {
        vm.updateSettings { latest -> latest.copy(ocrModelId = it.id) }
    }
}

@Composable
private fun CoreEngineOverviewCard(
    readyCount: Int,
    chatModelName: String,
    chatReady: Boolean,
    embeddingLabel: String,
    embeddingReady: Boolean,
    decisionLabel: String,
    decisionReady: Boolean,
    onOpenGuide: () -> Unit,
    onOpenMemory: () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(24.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(
            1.dp,
            MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f),
        ),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.kairos_i18n_model_overview_title),
                        style = MaterialTheme.typography.titleMediumEmphasized,
                    )
                    Text(
                        text = stringResource(R.string.kairos_i18n_model_overview_subtitle),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Surface(
                    onClick = onOpenGuide,
                    shape = CircleShape,
                    color = if (readyCount == 3) {
                        MaterialTheme.colorScheme.primaryContainer
                    } else {
                        MaterialTheme.colorScheme.secondaryContainer
                    },
                ) {
                    Text(
                        text = stringResource(R.string.kairos_i18n_model_overview_ready_badge, readyCount),
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                CoreSlotTile(
                    index = stringResource(R.string.kairos_i18n_model_slot_chat_index),
                    value = chatModelName,
                    ready = chatReady,
                    modifier = Modifier.weight(1f),
                )
                CoreSlotTile(
                    index = stringResource(R.string.kairos_i18n_model_slot_embedding_index),
                    value = embeddingLabel,
                    ready = embeddingReady,
                    onClick = onOpenMemory,
                    modifier = Modifier.weight(1f),
                )
                CoreSlotTile(
                    index = stringResource(R.string.kairos_i18n_model_slot_decision_index),
                    value = decisionLabel,
                    ready = decisionReady,
                    onClick = onOpenMemory,
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

@Composable
private fun CoreSlotTile(
    index: String,
    value: String,
    ready: Boolean,
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
) {
    val containerColor = if (ready) {
        MaterialTheme.colorScheme.surfaceContainerHigh
    } else {
        MaterialTheme.colorScheme.surfaceContainer
    }
    val content: @Composable () -> Unit = {
        Column(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    text = index,
                    style = MaterialTheme.typography.labelSmall,
                    color = if (ready) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    fontWeight = FontWeight.SemiBold,
                )
                if (ready) {
                    Icon(
                        imageVector = HugeIcons.Tick01,
                        contentDescription = null,
                        modifier = Modifier.size(12.dp),
                        tint = MaterialTheme.colorScheme.primary,
                    )
                }
            }
            Text(
                text = value,
                style = MaterialTheme.typography.bodySmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                color = if (ready) {
                    MaterialTheme.colorScheme.onSurface
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
            )
        }
    }
    if (onClick != null) {
        Surface(
            onClick = onClick,
            modifier = modifier,
            shape = RoundedCornerShape(14.dp),
            color = containerColor,
            content = content,
        )
    } else {
        Surface(
            modifier = modifier,
            shape = RoundedCornerShape(14.dp),
            color = containerColor,
            content = content,
        )
    }
}

@Composable
private fun CoreSectionHeader(
    badge: String,
    title: String,
    badgeContainerColor: Color,
    badgeContentColor: Color,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Surface(
            shape = CircleShape,
            color = badgeContainerColor,
            contentColor = badgeContentColor,
        ) {
            Text(
                text = badge,
                modifier = Modifier.padding(horizontal = 9.dp, vertical = 2.dp),
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.SemiBold,
            )
        }
        Text(title)
    }
}

// 一项模型设置：图标、用途说明，下面是显示当前模型的选择按钮
private fun CardGroupScope.modelItem(
    icon: ImageVector,
    title: String,
    description: String,
    state: ModelListState,
    iconContainerColor: Color,
    iconContentColor: Color,
    placeholder: String? = null,
    onClear: (() -> Unit)? = null,
) = formItem(
    headlineContent = { Text(title) },
    supportingContent = { Text(description) },
    leadingContent = {
        CardGroupIcon(icon, containerColor = iconContainerColor, contentColor = iconContentColor)
    },
) {
    ModelField(
        model = state.currentModel,
        onClick = { state.open() },
        placeholder = placeholder ?: stringResource(R.string.model_list_select_model),
        onClear = onClear,
    )
}
