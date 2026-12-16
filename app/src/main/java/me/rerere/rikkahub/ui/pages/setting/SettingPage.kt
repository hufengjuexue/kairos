package me.rerere.rikkahub.ui.pages.setting

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LargeFlexibleTopAppBar
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import me.rerere.ai.provider.ProviderSetting
import me.rerere.ai.util.KeyPoolMonitor
import me.rerere.hugeicons.HugeIcons
import me.rerere.hugeicons.stroke.AiMagic
import me.rerere.hugeicons.stroke.Alert01
import me.rerere.hugeicons.stroke.Book03
import me.rerere.hugeicons.stroke.Book04
import me.rerere.hugeicons.stroke.ChartColumn
import me.rerere.hugeicons.stroke.Clapping01
import me.rerere.hugeicons.stroke.Clipboard
import me.rerere.hugeicons.stroke.Clock01
import me.rerere.hugeicons.stroke.Database02
import me.rerere.hugeicons.stroke.FolderCode
import me.rerere.hugeicons.stroke.GlobalSearch
import me.rerere.hugeicons.stroke.Idea01
import me.rerere.hugeicons.stroke.Image02
import me.rerere.hugeicons.stroke.Internet
import me.rerere.hugeicons.stroke.Key01
import me.rerere.hugeicons.stroke.Layers01
import me.rerere.hugeicons.stroke.Link01
import me.rerere.hugeicons.stroke.LookTop
import me.rerere.hugeicons.stroke.McpServer
import me.rerere.hugeicons.stroke.Notification01
import me.rerere.hugeicons.stroke.PaintBoard
import me.rerere.hugeicons.stroke.Puzzle
import me.rerere.hugeicons.stroke.QuillWrite01
import me.rerere.hugeicons.stroke.ServerStack01
import me.rerere.hugeicons.stroke.SlidersHorizontal
import me.rerere.hugeicons.stroke.UserCircle
import me.rerere.hugeicons.stroke.Voice
import me.rerere.rikkahub.BuildConfig
import me.rerere.rikkahub.DEFAULT_IM_MODE
import me.rerere.rikkahub.IM_MODE_PREFERENCE
import me.rerere.rikkahub.R
import me.rerere.rikkahub.Screen
import me.rerere.rikkahub.data.ai.VectorStoreCache
import me.rerere.rikkahub.data.ai.resolveDecisionModel
import me.rerere.rikkahub.data.ai.resolveEmbeddingModel
import me.rerere.rikkahub.data.datastore.ChatFontFamily
import me.rerere.rikkahub.data.datastore.GlobalTimelineMode
import me.rerere.rikkahub.data.datastore.NarrativePacing
import me.rerere.rikkahub.data.datastore.NarrativePerspective
import me.rerere.rikkahub.data.datastore.findModelById
import me.rerere.rikkahub.data.datastore.getCurrentAssistant
import me.rerere.rikkahub.data.datastore.isNotConfigured
import me.rerere.rikkahub.data.files.FilesManager
import me.rerere.rikkahub.data.repository.WorkspaceRepository
import me.rerere.rikkahub.ui.components.nav.BackButton
import me.rerere.rikkahub.ui.components.onboarding.OnboardingGuideOverlay
import me.rerere.rikkahub.ui.components.ui.CardGroup
import me.rerere.rikkahub.ui.components.ui.CardGroupIcon
import me.rerere.rikkahub.ui.components.ui.permission.LocalNetworkPermissionCard
import me.rerere.rikkahub.ui.components.ui.permission.NotificationPermissionCard
import me.rerere.rikkahub.ui.components.ui.permission.rememberLocalNetworkPermissionState
import me.rerere.rikkahub.ui.components.ui.permission.rememberNotificationPermissionState
import me.rerere.rikkahub.ui.context.LocalNavController
import me.rerere.rikkahub.ui.hooks.rememberAmoledDarkMode
import me.rerere.rikkahub.ui.hooks.rememberColorMode
import me.rerere.rikkahub.ui.hooks.rememberSharedPreferenceBoolean
import me.rerere.rikkahub.ui.theme.ColorMode
import me.rerere.rikkahub.ui.theme.CustomColors
import me.rerere.rikkahub.utils.plus
import me.rerere.rikkahub.web.WebServerManager
import org.koin.androidx.compose.koinViewModel
import org.koin.compose.koinInject
import kotlin.math.roundToInt

@Composable
fun SettingPage(vm: SettingVM = koinViewModel()) {
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    val navController = LocalNavController.current
    val context = LocalContext.current
    val settings by vm.settings.collectAsStateWithLifecycle()
    val filesManager: FilesManager = koinInject()
    val workspaceRepository: WorkspaceRepository = koinInject()
    val webServerManager: WebServerManager = koinInject()
    val localNetworkPermission = rememberLocalNetworkPermissionState()
    val notificationPermission = rememberNotificationPermissionState()
    var showGuideOverlay by remember { mutableStateOf(false) }

    val workspaces by workspaceRepository.listFlow().collectAsStateWithLifecycle(initialValue = emptyList())
    val webServerState by webServerManager.state.collectAsStateWithLifecycle()
    val keyPoolVersion by KeyPoolMonitor.statusVersion.collectAsStateWithLifecycle()
    val colorMode by rememberColorMode()
    val amoledDarkMode by rememberAmoledDarkMode()
    val imMode by rememberSharedPreferenceBoolean(IM_MODE_PREFERENCE, DEFAULT_IM_MODE)

    val storageState by produceState(-1 to 0L) {
        value = filesManager.countChatFiles()
    }
    val vectorCacheStats by produceState<VectorStoreCache.Stats?>(null) {
        value = withContext(Dispatchers.IO) { VectorStoreCache.stats(context) }
    }
    val sharedLinuxReady by produceState(initialValue = false, workspaces.size) {
        value = withContext(Dispatchers.IO) { workspaceRepository.hasSharedRootfs() }
    }

    // 实时派生各核心模块摘要状态（消除静态废话）
    val chatModel = remember(settings) { settings.findModelById(settings.chatModelId) }
    val resolvedEmbedding = remember(settings) { settings.resolveEmbeddingModel()?.second }
    val resolvedDecision = remember(settings) { settings.resolveDecisionModel()?.second }
    val pipelineReadyCount = listOf(
        chatModel != null,
        settings.vectorStorageEnabled && resolvedEmbedding != null,
        settings.vectorStorageEnabled && resolvedDecision != null,
    ).count { it }

    val googleKeySummary = remember(settings.providers, keyPoolVersion) {
        val snapshots = settings.providers
            .filterIsInstance<ProviderSetting.Google>()
            .filter { it.enabled && it.apiKey.isNotBlank() }
            .flatMap { KeyPoolMonitor.inspectPool(it.apiKey) }
        val total = snapshots.size
        val ready = snapshots.count { !it.hasAnyCooling }
        ready to total
    }

    val currentAssistantName = remember(settings) {
        settings.getCurrentAssistant().name.ifBlank { "默认角色" }
    }
    val activePersona = remember(settings) {
        settings.resolveActivePersona(settings.assistantId)
    }
    val enabledProvidersCount = remember(settings.providers) {
        settings.providers.count { it.enabled }
    }
    val currentTtsProvider = remember(settings.ttsProviders, settings.selectedTTSProviderId) {
        settings.ttsProviders.firstOrNull { it.id == settings.selectedTTSProviderId }
    }
    val currentSearchService = remember(settings.searchServices, settings.searchServiceSelected) {
        settings.searchServices.getOrNull(settings.searchServiceSelected)
    }
    val currentThemeName = when {
        settings.dynamicColor -> "动态取色"
        else -> settings.customThemes.firstOrNull { it.id == settings.themeId }?.name?.ifBlank { "自定义主题" }
            ?: when (settings.themeId) {
                "sakura" -> stringResource(R.string.theme_name_sakura)
                "ocean" -> stringResource(R.string.theme_name_ocean)
                "spring" -> stringResource(R.string.theme_name_spring)
                "autumn" -> stringResource(R.string.theme_name_autumn)
                "black" -> stringResource(R.string.theme_name_black)
                "minimal" -> stringResource(R.string.theme_name_minimal)
                "claude" -> stringResource(R.string.theme_name_claude)
                else -> settings.themeId
            }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        Scaffold(
            topBar = {
                LargeFlexibleTopAppBar(
                    title = {
                        Text(text = stringResource(R.string.settings))
                    },
                    navigationIcon = {
                        BackButton()
                    },
                    actions = {
                        IconButton(onClick = { showGuideOverlay = true }) {
                            Icon(
                                imageVector = HugeIcons.Idea01,
                                contentDescription = "Kairos 上手教程",
                            )
                        }
                    },
                    scrollBehavior = scrollBehavior,
                    colors = CustomColors.topBarColors,
                )
            },
            modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
            containerColor = CustomColors.topBarColors.containerColor,
        ) { innerPadding ->
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = innerPadding + PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                if (settings.isNotConfigured()) {
                    item(key = "provider_warning") {
                        ProviderConfigWarningCard(
                            onClick = { navController.navigate(Screen.QuickStart) }
                        )
                    }
                }

                if (localNetworkPermission?.allRequiredPermissionsGranted == false) {
                    item("localNetworkPermission") {
                        LocalNetworkPermissionCard(permissionState = localNetworkPermission)
                    }
                }

                if (notificationPermission?.allRequiredPermissionsGranted == false) {
                    item("notificationPermission") {
                        NotificationPermissionCard(permissionState = notificationPermission)
                    }
                }

                // 顶部全局控制台概览卡（一眼总览主模型、3 引擎管线、Google 号池、Ubuntu 底座与用量统计）
                item(key = "kairos_control_overview") {
                    KairosControlOverviewCard(
                        chatModelName = chatModel?.displayName ?: "未配置主模型",
                        pipelineReadyCount = pipelineReadyCount,
                        googleKeysReady = googleKeySummary.first,
                        googleKeysTotal = googleKeySummary.second,
                        sharedLinuxReady = sharedLinuxReady,
                        workspaceCount = workspaces.size,
                        onOpenModels = { navController.navigate(Screen.SettingModels) },
                        onOpenStats = { navController.navigate(Screen.Stats) },
                    )
                }

                // 一、Chronos · 沉浸剧场（7 项完整 RP 闭环）
                item(key = "chronos_theater") {
                    val containerColor = MaterialTheme.colorScheme.primaryContainer
                    val contentColor = MaterialTheme.colorScheme.onPrimaryContainer
                    val chronos = settings.chronosSetting
                    val display = settings.displaySetting
                    val proactive = settings.proactiveMessageSetting

                    val memorySummary = buildString {
                        append(if (settings.vectorStorageEnabled) "尾召回已开 · 阈值 ${(settings.vectorStorageThreshold * 100).roundToInt()}%" else "尾召回未开启")
                        vectorCacheStats?.let { stats ->
                            append(" · 缓存 ${stats.fileCount} 条")
                        }
                    }
                    val narrativeSummary = buildList {
                        when (chronos.perspective) {
                            NarrativePerspective.SECOND_PERSON -> add("第二人称")
                            NarrativePerspective.THIRD_PERSON -> add("第三人称")
                            NarrativePerspective.FOLLOW_CHARACTER -> Unit
                        }
                        when (chronos.pacing) {
                            NarrativePacing.CONCISE_DIALOGUE -> add("紧凑对话")
                            NarrativePacing.IMMERSIVE_NOVEL -> add("细腻小说")
                            NarrativePacing.FREE -> Unit
                        }
                        if (chronos.preventUserImpersonation) add("禁代皮")
                        if (chronos.reduceTranslationese) add("去翻译腔")
                        when (chronos.globalTimelineMode) {
                            GlobalTimelineMode.EVERY_MESSAGE -> add("每条时间线")
                            GlobalTimelineMode.INTERVAL -> add("每${chronos.globalTimelineIntervalMinutes}m时间线")
                            GlobalTimelineMode.DISABLED -> add("时间线关")
                            GlobalTimelineMode.FOLLOW_CHARACTER -> Unit
                        }
                        add("空回重试 ${chronos.emptyResponseMaxRetries} 次")
                    }.joinToString(" · ")

                    val readingFontLabel = when (display.chatFontFamily) {
                        ChatFontFamily.DEFAULT -> "默认字体"
                        ChatFontFamily.SERIF -> "衬线体"
                        ChatFontFamily.MONOSPACE -> "等宽体"
                        ChatFontFamily.CUSTOM -> display.chatCustomFontName.ifBlank { "自定义字体" }
                    }
                    val readingSummary = "$readingFontLabel · 字号 ${(display.fontSizeRatio * 100).roundToInt()}% · 行高 ${"%.2f".format(display.lineHeightRatio)}x"

                    val proactiveSummary = if (proactive.enabled) {
                        "已开启 · 间隔 ${proactive.minIntervalMinutes}~${proactive.maxIntervalMinutes} 分钟"
                    } else {
                        "未开启 · 允许角色闲置时段自然续聊"
                    }

                    CardGroup(
                        title = { Text("Chronos · 沉浸剧场") },
                    ) {
                        item(
                            onClick = { navController.navigate(Screen.Assistant) },
                            leadingContent = { CardGroupIcon(HugeIcons.LookTop, containerColor = containerColor, contentColor = contentColor) },
                            headlineContent = { Text(stringResource(R.string.setting_page_assistant)) },
                            supportingContent = { Text("共 ${settings.assistants.size} 个角色 · 当前：$currentAssistantName") },
                        )
                        item(
                            onClick = { navController.navigate(Screen.Persona) },
                            leadingContent = { CardGroupIcon(HugeIcons.UserCircle, containerColor = containerColor, contentColor = contentColor) },
                            headlineContent = { Text(stringResource(R.string.setting_page_persona)) },
                            supportingContent = {
                                Text(
                                    if (activePersona != null) {
                                        "当前扮演：${activePersona.name.ifBlank { activePersona.title }} · 共 ${settings.personas.size} 套人设"
                                    } else {
                                        "未启用 · 共 ${settings.personas.size} 套玩家人设"
                                    }
                                )
                            },
                        )
                        item(
                            onClick = { navController.navigate(Screen.Prompts) },
                            leadingContent = { CardGroupIcon(HugeIcons.Book03, containerColor = containerColor, contentColor = contentColor) },
                            headlineContent = { Text("世界书与模式注入") },
                            supportingContent = { Text("${settings.lorebooks.size} 本世界书 · ${settings.modeInjections.size} 条模式注入规则") },
                        )
                        item(
                            onClick = { navController.navigate(Screen.SettingMemory) },
                            leadingContent = { CardGroupIcon(HugeIcons.Layers01, containerColor = containerColor, contentColor = contentColor) },
                            headlineContent = { Text("记忆与世界演进") },
                            supportingContent = { Text(memorySummary) },
                        )
                        item(
                            onClick = { navController.navigate(Screen.SettingNarrative) },
                            leadingContent = { CardGroupIcon(HugeIcons.QuillWrite01, containerColor = containerColor, contentColor = contentColor) },
                            headlineContent = { Text("演绎与叙事规范") },
                            supportingContent = { Text(narrativeSummary) },
                        )
                        item(
                            onClick = { navController.navigate(Screen.SettingPreferencesUI) },
                            leadingContent = { CardGroupIcon(HugeIcons.Book04, containerColor = containerColor, contentColor = contentColor) },
                            headlineContent = { Text("沉浸阅读与排版") },
                            supportingContent = { Text(readingSummary) },
                        )
                        item(
                            onClick = { navController.navigate(Screen.SettingProactiveMessage) },
                            leadingContent = { CardGroupIcon(HugeIcons.Clock01, containerColor = containerColor, contentColor = contentColor) },
                            headlineContent = { Text(stringResource(R.string.setting_page_proactive_message)) },
                            supportingContent = { Text(proactiveSummary) },
                        )
                    }
                }

                // 二、Kairos · Agent 工坊（5 项完整执行与反哺闭环）
                item(key = "kairos_workshop") {
                    val containerColor = MaterialTheme.colorScheme.tertiaryContainer
                    val contentColor = MaterialTheme.colorScheme.onTertiaryContainer
                    val enabledMcpCount = settings.mcpServers.count { it.commonOptions.enable }
                    val workshopSummary = buildString {
                        append("${workspaces.size} 个项目 · ")
                        append(if (sharedLinuxReady) "Ubuntu 26.04 底座就绪" else "Ubuntu 底座待初始化")
                    }
                    val bridgeSummary = if (settings.chronosSetting.autoSyncRpDataOnWorkshopTurn) {
                        "自动增量同步已开启 · 镜像 /workspace/.kairos/rp"
                    } else {
                        "自动同步已关闭 · 可手动触发剧场数据同步"
                    }
                    val searchSummary = currentSearchService?.let {
                        "当前引擎：${it.javaClass.simpleName.removeSuffix("Options")} · 返回 ${settings.searchCommonOptions.resultSize} 条"
                    } ?: stringResource(R.string.setting_page_search_service_desc)

                    CardGroup(
                        title = { Text("Kairos · Agent 工坊") },
                    ) {
                        item(
                            onClick = { navController.navigate(Screen.Workspaces) },
                            leadingContent = { CardGroupIcon(HugeIcons.FolderCode, containerColor = containerColor, contentColor = contentColor) },
                            headlineContent = { Text("工坊与运行环境") },
                            supportingContent = { Text(workshopSummary) },
                        )
                        item(
                            onClick = { navController.navigate(Screen.Skills) },
                            leadingContent = { CardGroupIcon(HugeIcons.Puzzle, containerColor = containerColor, contentColor = contentColor) },
                            headlineContent = { Text("技能 (Skills)") },
                            supportingContent = { Text("管理内置 RP 世界施工技能包与自定义白盒 Agent 技能") },
                        )
                        item(
                            onClick = { navController.navigate(Screen.SettingChronosBridge) },
                            leadingContent = { CardGroupIcon(HugeIcons.Link01, containerColor = containerColor, contentColor = contentColor) },
                            headlineContent = { Text("Chronos 数据桥接") },
                            supportingContent = { Text(bridgeSummary) },
                        )
                        item(
                            onClick = { navController.navigate(Screen.SettingMcp) },
                            leadingContent = { CardGroupIcon(HugeIcons.McpServer, containerColor = containerColor, contentColor = contentColor) },
                            headlineContent = { Text("MCP 工具协议") },
                            supportingContent = { Text("已启用 $enabledMcpCount / ${settings.mcpServers.size} 个 MCP 服务器") },
                        )
                        item(
                            onClick = { navController.navigate(Screen.SettingSearch) },
                            leadingContent = { CardGroupIcon(HugeIcons.GlobalSearch, containerColor = containerColor, contentColor = contentColor) },
                            headlineContent = { Text(stringResource(R.string.setting_page_search_service)) },
                            supportingContent = { Text(searchSummary) },
                        )
                    }
                }

                // 三、引擎与多模态（4 项算力、号池与感官底座）
                item(key = "engine_multimodal") {
                    val containerColor = MaterialTheme.colorScheme.secondaryContainer
                    val contentColor = MaterialTheme.colorScheme.onSecondaryContainer
                    val providerSummary = buildString {
                        append("已启用 $enabledProvidersCount / ${settings.providers.size} 个服务商")
                        if (googleKeySummary.second > 0) {
                            append(" · Google 号池 ${googleKeySummary.first}/${googleKeySummary.second} 就绪")
                        }
                    }
                    val modelSummary = "主对话：${chatModel?.displayName ?: "未选择"} · 3 引擎 $pipelineReadyCount/3 就绪"
                    val ttsScopeLabel = when {
                        settings.displaySetting.ttsOnlyReadQuoted -> "仅引号"
                        settings.displaySetting.ttsOnlyReadOutsideBrackets -> "跳过括号"
                        else -> "全文"
                    }
                    val speechSummary = "${currentTtsProvider?.name?.ifBlank { "系统语音" } ?: "系统语音"} · $ttsScopeLabel · ${"%.1f".format(settings.defaultTTSPlaybackSpeed)}x"
                    val mediaSummary = if (settings.mediaGenerationProviders.isNotEmpty()) {
                        "已配置 ${settings.mediaGenerationProviders.size} 个生图/视频服务商"
                    } else {
                        stringResource(R.string.setting_page_media_desc)
                    }

                    CardGroup(
                        title = { Text("引擎与多模态") },
                    ) {
                        item(
                            onClick = { navController.navigate(Screen.SettingProvider) },
                            leadingContent = { CardGroupIcon(HugeIcons.Key01, containerColor = containerColor, contentColor = contentColor) },
                            headlineContent = { Text("AI 提供商与号池") },
                            supportingContent = { Text(providerSummary) },
                        )
                        item(
                            onClick = { navController.navigate(Screen.SettingModels) },
                            leadingContent = { CardGroupIcon(HugeIcons.AiMagic, containerColor = containerColor, contentColor = contentColor) },
                            headlineContent = { Text(stringResource(R.string.setting_page_default_model)) },
                            supportingContent = { Text(modelSummary) },
                        )
                        item(
                            onClick = { navController.navigate(Screen.SettingSpeech) },
                            leadingContent = { CardGroupIcon(HugeIcons.Voice, containerColor = containerColor, contentColor = contentColor) },
                            headlineContent = { Text(stringResource(R.string.setting_page_tts_service)) },
                            supportingContent = { Text(speechSummary) },
                        )
                        item(
                            onClick = { navController.navigate(Screen.SettingMedia) },
                            leadingContent = { CardGroupIcon(HugeIcons.Image02, containerColor = containerColor, contentColor = contentColor) },
                            headlineContent = { Text("媒体生成与素材") },
                            supportingContent = { Text(mediaSummary) },
                        )
                    }
                }

                // 四、外观与交互（3 个厚实直达页，彻底消灭 4 层套娃与黑盒）
                item(key = "appearance_and_interaction") {
                    val containerColor = MaterialTheme.colorScheme.primaryContainer
                    val contentColor = MaterialTheme.colorScheme.onPrimaryContainer
                    val colorModeLabel = when (colorMode) {
                        ColorMode.SYSTEM -> stringResource(R.string.setting_page_color_mode_system)
                        ColorMode.LIGHT -> stringResource(R.string.setting_page_color_mode_light)
                        ColorMode.DARK -> stringResource(R.string.setting_page_color_mode_dark)
                    }
                    val themeSummary = buildList {
                        add(colorModeLabel)
                        add(currentThemeName)
                        if (amoledDarkMode) add("AMOLED 纯黑")
                        if (settings.displaySetting.enableBlurEffect) add("毛玻璃")
                    }.joinToString(" · ")

                    val interactionSummary = "${if (imMode) "IM 模式" else "经典模式"} · ${settings.quickMessages.size} 条快捷短语"

                    val notifySummary = buildList {
                        if (settings.displaySetting.enableNotificationOnMessageGeneration) add("生成通知")
                        if (settings.displaySetting.enableFloatingChatWindow) add("后台悬浮窗")
                    }.let { list ->
                        if (list.isEmpty()) "后台保活、悬浮窗与更新提醒" else "已开启：${list.joinToString(" · ")}"
                    }

                    CardGroup(
                        title = { Text("外观与交互") },
                    ) {
                        item(
                            onClick = { navController.navigate(Screen.SettingPreferencesTheme) },
                            leadingContent = { CardGroupIcon(HugeIcons.PaintBoard, containerColor = containerColor, contentColor = contentColor) },
                            headlineContent = { Text("外观与主题") },
                            supportingContent = { Text(themeSummary) },
                        )
                        item(
                            onClick = { navController.navigate(Screen.SettingPreferencesGeneral) },
                            leadingContent = { CardGroupIcon(HugeIcons.SlidersHorizontal, containerColor = containerColor, contentColor = contentColor) },
                            headlineContent = { Text("交互与快捷短语") },
                            supportingContent = { Text(interactionSummary) },
                        )
                        item(
                            onClick = { navController.navigate(Screen.SettingPreferencesNotification) },
                            leadingContent = { CardGroupIcon(HugeIcons.Notification01, containerColor = containerColor, contentColor = contentColor) },
                            headlineContent = { Text("通知与后台保活") },
                            supportingContent = { Text(notifySummary) },
                        )
                    }
                }

                // 五、连接、数据与系统（5 项：连接 -> 数据 -> 排障 -> 关于）
                item(key = "connectivity_and_system") {
                    val containerColor = MaterialTheme.colorScheme.secondaryContainer
                    val contentColor = MaterialTheme.colorScheme.onSecondaryContainer
                    val networkSummary = if (settings.networkSetting.proxyUrl.isNotBlank()) {
                        "代理：${settings.networkSetting.proxyUrl}"
                    } else {
                        "直连 · 网络自动重试${if (settings.networkSetting.enableAutoRetry) "已开" else "已关"}"
                    }
                    val webSummary = if (webServerState.isRunning) {
                        "运行中 · 端口 ${webServerState.port}（支持电脑大屏访问）"
                    } else {
                        "未启动 · 支持电脑大屏浏览器直连编辑长剧本与设定"
                    }
                    val dataSummary = if (storageState.first == -1) {
                        "正在统计本机附件与备份状态…"
                    } else {
                        val mb = "%.2f".format(storageState.second / 1024.0 / 1024.0)
                        "${storageState.first} 个附件 · ${mb} MB · 云端与本地备份"
                    }

                    CardGroup(
                        title = { Text("连接、数据与系统") },
                    ) {
                        item(
                            onClick = { navController.navigate(Screen.SettingPreferencesNetwork) },
                            leadingContent = { CardGroupIcon(HugeIcons.Internet, containerColor = containerColor, contentColor = contentColor) },
                            headlineContent = { Text("网络与代理") },
                            supportingContent = { Text(networkSummary) },
                        )
                        item(
                            onClick = { navController.navigate(Screen.SettingWeb) },
                            leadingContent = { CardGroupIcon(HugeIcons.ServerStack01, containerColor = containerColor, contentColor = contentColor) },
                            headlineContent = { Text(stringResource(R.string.setting_page_web_server)) },
                            supportingContent = { Text(webSummary) },
                        )
                        item(
                            onClick = { navController.navigate(Screen.SettingDataStorage) },
                            leadingContent = { CardGroupIcon(HugeIcons.Database02, containerColor = containerColor, contentColor = contentColor) },
                            headlineContent = { Text("数据与存储") },
                            supportingContent = { Text(dataSummary) },
                        )
                        item(
                            onClick = { navController.navigate(Screen.Log) },
                            leadingContent = { CardGroupIcon(HugeIcons.Clipboard, containerColor = containerColor, contentColor = contentColor) },
                            headlineContent = { Text(stringResource(R.string.setting_page_request_logs)) },
                            supportingContent = { Text(stringResource(R.string.setting_page_request_logs_desc)) },
                        )
                        item(
                            onClick = { navController.navigate(Screen.SettingAbout) },
                            leadingContent = { CardGroupIcon(HugeIcons.Clapping01, containerColor = containerColor, contentColor = contentColor) },
                            headlineContent = { Text("关于 Kairos") },
                            supportingContent = { Text("v${BuildConfig.VERSION_NAME} · 版本信息与开发者调试") },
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
private fun KairosControlOverviewCard(
    chatModelName: String,
    pipelineReadyCount: Int,
    googleKeysReady: Int,
    googleKeysTotal: Int,
    sharedLinuxReady: Boolean,
    workspaceCount: Int,
    onOpenModels: () -> Unit,
    onOpenStats: () -> Unit,
) {
    Surface(
        onClick = onOpenModels,
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(24.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(
            1.dp,
            MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f),
        ),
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
                        text = "Kairos 运行态总览",
                        style = MaterialTheme.typography.titleMediumEmphasized,
                    )
                    Text(
                        text = "主脑：$chatModelName",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Surface(
                    onClick = onOpenStats,
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.primaryContainer,
                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            imageVector = HugeIcons.ChartColumn,
                            contentDescription = null,
                            modifier = Modifier.size(14.dp),
                        )
                        Spacer(Modifier.width(5.dp))
                        Text(
                            text = "用量统计",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OverviewPill(
                    label = "3 引擎管线",
                    value = "$pipelineReadyCount / 3 就绪",
                    highlighted = pipelineReadyCount == 3,
                    modifier = Modifier.weight(1f),
                )
                OverviewPill(
                    label = "Google 号池",
                    value = if (googleKeysTotal > 0) "$googleKeysReady / $googleKeysTotal 健康" else "未配置",
                    highlighted = googleKeysTotal > 0 && googleKeysReady > 0,
                    modifier = Modifier.weight(1f),
                )
                OverviewPill(
                    label = "Linux 底座",
                    value = if (sharedLinuxReady) "就绪 · ${workspaceCount}项目" else "待初始化",
                    highlighted = sharedLinuxReady,
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

@Composable
private fun OverviewPill(
    label: String,
    value: String,
    highlighted: Boolean,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(14.dp),
        color = if (highlighted) {
            MaterialTheme.colorScheme.surfaceContainerHigh
        } else {
            MaterialTheme.colorScheme.surfaceContainer
        },
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = if (highlighted) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = value,
                style = MaterialTheme.typography.bodySmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                color = MaterialTheme.colorScheme.onSurface,
            )
        }
    }
}

@Composable
private fun ProviderConfigWarningCard(onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.extraLarge,
        color = MaterialTheme.colorScheme.errorContainer,
        contentColor = MaterialTheme.colorScheme.onErrorContainer,
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(56.dp)
                        .background(MaterialTheme.colorScheme.error, MaterialShapes.Cookie9Sided.toShape()),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = HugeIcons.Alert01,
                        contentDescription = null,
                        modifier = Modifier.size(28.dp),
                        tint = MaterialTheme.colorScheme.onError,
                    )
                }
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Text(
                        text = stringResource(R.string.setting_page_config_api_title),
                        style = MaterialTheme.typography.titleMediumEmphasized,
                    )
                    Text(
                        text = stringResource(R.string.setting_page_config_api_desc),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
            }
            Button(
                onClick = onClick,
                modifier = Modifier.align(Alignment.End),
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.error,
                    contentColor = MaterialTheme.colorScheme.onError,
                ),
            ) {
                Text(stringResource(R.string.setting_page_config))
            }
        }
    }
}
