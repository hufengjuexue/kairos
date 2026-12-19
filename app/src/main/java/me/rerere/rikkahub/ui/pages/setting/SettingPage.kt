package me.rerere.rikkahub.ui.pages.setting

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LargeFlexibleTopAppBar
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import me.rerere.ai.provider.ProviderSetting
import me.rerere.ai.util.GoogleQuotaBucket
import me.rerere.ai.util.KeyCooldownReason
import me.rerere.ai.util.KeyPoolItemSnapshot
import me.rerere.ai.util.KeyPoolMonitor
import me.rerere.hugeicons.HugeIcons
import me.rerere.hugeicons.stroke.AiMagic
import me.rerere.hugeicons.stroke.Alert01
import me.rerere.hugeicons.stroke.Book03
import me.rerere.hugeicons.stroke.Book04
import me.rerere.hugeicons.stroke.Cancel01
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
import me.rerere.hugeicons.stroke.Search01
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
import me.rerere.rikkahub.data.datastore.findEnabledModelById
import me.rerere.rikkahub.data.datastore.getCurrentAssistant
import me.rerere.rikkahub.data.datastore.getSelectedTTSProvider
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
import me.rerere.rikkahub.web.WebServerManager
import org.koin.androidx.compose.koinViewModel
import org.koin.compose.koinInject
import java.util.Locale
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
    var isSearching by rememberSaveable { mutableStateOf(false) }
    var searchQuery by rememberSaveable { mutableStateOf("") }
    val searchFocusRequester = remember { FocusRequester() }
    val focusManager = LocalFocusManager.current
    val layoutDirection = LocalLayoutDirection.current

    BackHandler(enabled = isSearching) {
        isSearching = false
        searchQuery = ""
    }

    LaunchedEffect(isSearching) {
        if (isSearching) {
            searchFocusRequester.requestFocus()
        }
    }

    val workspaces by workspaceRepository.listFlow().collectAsStateWithLifecycle(initialValue = emptyList())
    val webServerState by webServerManager.state.collectAsStateWithLifecycle()
    val keyPoolVersion by KeyPoolMonitor.statusVersion.collectAsStateWithLifecycle()
    val colorMode by rememberColorMode()
    val amoledDarkMode by rememberAmoledDarkMode()
    val imMode by rememberSharedPreferenceBoolean(IM_MODE_PREFERENCE, DEFAULT_IM_MODE)

    var resumeTick by remember { mutableIntStateOf(0) }
    var keyPoolRefreshTick by remember { mutableIntStateOf(0) }
    LifecycleResumeEffect(Unit) {
        resumeTick++
        workspaceRepository.refreshSharedRootfsStatus()
        onPauseOrDispose {}
    }

    val storageState by produceState(-1 to 0L, resumeTick) {
        value = withContext(Dispatchers.IO) { filesManager.countChatFiles() }
    }
    val vectorCacheStats by produceState<VectorStoreCache.Stats?>(null, resumeTick) {
        value = withContext(Dispatchers.IO) { VectorStoreCache.stats(context) }
    }
    val sharedLinuxReady by workspaceRepository.sharedRootfsReady.collectAsStateWithLifecycle()

    // 实时派生各核心模块摘要状态（与 SettingModelPage 完全同口径，消除静态废话）
    val chatModel = remember(settings) { settings.findEnabledModelById(settings.chatModelId) }
    val resolvedEmbedding = remember(settings) {
        if (settings.vectorStorageEnabled) settings.resolveEmbeddingModel()?.second else null
    }
    val resolvedDecision = remember(settings) {
        if (settings.vectorStorageEnabled) settings.resolveDecisionModel()?.second else null
    }
    val pipelineReadyCount = listOf(
        chatModel != null,
        settings.vectorStorageEnabled && resolvedEmbedding != null,
        settings.vectorStorageEnabled && resolvedDecision != null,
    ).count { it }

    val googleKeyPoolState = remember(settings.providers, keyPoolVersion, keyPoolRefreshTick, resumeTick) {
        val now = System.currentTimeMillis()
        val snapshots = settings.providers
            .filterIsInstance<ProviderSetting.Google>()
            .filter { it.enabled && it.isKeyPoolEnabled() && it.apiKey.isNotBlank() }
            .flatMap { KeyPoolMonitor.inspectPool(it.apiKey, now) }
            .distinctBy { it.key }
        val total = snapshots.size
        val ready = snapshots.count { isGoogleKeyServable(it) }
        val nextRecoveryAt = snapshots
            .asSequence()
            .flatMap { snap ->
                sequenceOf(snap.globalCooldownUntilMs) +
                    snap.bucketUsage.values.asSequence().map { it.cooldownUntilMs }
            }
            .filter { it > now }
            .minOrNull()
        GoogleKeyPoolUiState(
            readyCount = ready,
            totalCount = total,
            nextRecoveryAt = nextRecoveryAt,
        )
    }
    LaunchedEffect(googleKeyPoolState.nextRecoveryAt, keyPoolVersion) {
        val nextAt = googleKeyPoolState.nextRecoveryAt ?: return@LaunchedEffect
        val waitMs = (nextAt - System.currentTimeMillis()).coerceAtLeast(0L) + 250L
        delay(waitMs)
        keyPoolRefreshTick++
    }

    val defaultCharacterLabel = stringResource(R.string.kairos_i18n_home_default_character)
    val currentAssistantName = remember(settings, defaultCharacterLabel) {
        settings.getCurrentAssistant().name.ifBlank { defaultCharacterLabel }
    }
    val activePersona = remember(settings) {
        settings.resolveActivePersona(settings.assistantId)
    }
    val enabledProvidersCount = remember(settings.providers) {
        settings.providers.count { it.enabled }
    }
    val enabledGoogleProviders = remember(settings.providers) {
        settings.providers
            .filterIsInstance<ProviderSetting.Google>()
            .filter { it.enabled && it.isKeyPoolEnabled() }
    }
    val currentTtsProvider = remember(settings.ttsProviders, settings.selectedTTSProviderId) {
        settings.getSelectedTTSProvider()
    }
    val currentSearchService = remember(settings.searchServices, settings.searchServiceSelected) {
        settings.searchServices.getOrNull(settings.searchServiceSelected)
    }
    val customThemeLabel = stringResource(R.string.kairos_i18n_home_theme_custom)
    val currentThemeName = when {
        settings.dynamicColor -> stringResource(R.string.kairos_i18n_home_theme_dynamic_color)
        else -> settings.customThemes.firstOrNull { it.id == settings.themeId }?.name?.ifBlank { customThemeLabel }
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

    // 在 @Composable 作用域内统一预计算全部 5 个分组与 24 个一级设置项，供常规列表与搜索过滤复用
    val primaryContainer = MaterialTheme.colorScheme.primaryContainer
    val onPrimaryContainer = MaterialTheme.colorScheme.onPrimaryContainer
    val tertiaryContainer = MaterialTheme.colorScheme.tertiaryContainer
    val onTertiaryContainer = MaterialTheme.colorScheme.onTertiaryContainer
    val secondaryContainer = MaterialTheme.colorScheme.secondaryContainer
    val onSecondaryContainer = MaterialTheme.colorScheme.onSecondaryContainer

    // 一、Chronos · 沉浸剧场
    val chronosSectionTitle = stringResource(R.string.kairos_i18n_home_section_chronos)
    val chronos = settings.chronosSetting
    val display = settings.displaySetting
    val proactive = settings.proactiveMessageSetting

    val assistantSummary = stringResource(
        R.string.kairos_i18n_home_assistant_summary,
        settings.assistants.size,
        currentAssistantName,
    )
    val personaSummary = if (activePersona != null) {
        stringResource(
            R.string.kairos_i18n_home_persona_active_summary,
            activePersona.name.ifBlank { activePersona.title },
            settings.personas.size,
        )
    } else {
        stringResource(
            R.string.kairos_i18n_home_persona_inactive_summary,
            settings.personas.size,
        )
    }
    val promptsSummary = stringResource(
        R.string.kairos_i18n_home_prompts_summary,
        settings.lorebooks.size,
        settings.modeInjections.size,
    )
    val memoryRecallText = if (settings.vectorStorageEnabled) {
        stringResource(
            R.string.kairos_i18n_home_memory_recall_on,
            (settings.vectorStorageThreshold * 100).roundToInt(),
        )
    } else {
        stringResource(R.string.kairos_i18n_home_memory_recall_off)
    }
    val memoryCacheText = vectorCacheStats?.let { stats ->
        stringResource(R.string.kairos_i18n_home_memory_cache_count, stats.fileCount)
    }
    val memorySummary = if (memoryCacheText != null) {
        "$memoryRecallText · $memoryCacheText"
    } else {
        memoryRecallText
    }
    val perspectiveLabel = when (chronos.perspective) {
        NarrativePerspective.SECOND_PERSON -> stringResource(R.string.kairos_i18n_home_narrative_second_person)
        NarrativePerspective.THIRD_PERSON -> stringResource(R.string.kairos_i18n_home_narrative_third_person)
        NarrativePerspective.FOLLOW_CHARACTER -> null
    }
    val pacingLabel = when (chronos.pacing) {
        NarrativePacing.CONCISE_DIALOGUE -> stringResource(R.string.kairos_i18n_home_narrative_concise_dialogue)
        NarrativePacing.IMMERSIVE_NOVEL -> stringResource(R.string.kairos_i18n_home_narrative_immersive_novel)
        NarrativePacing.FREE -> null
    }
    val noImpersonationLabel = if (chronos.preventUserImpersonation) {
        stringResource(R.string.kairos_i18n_home_narrative_no_impersonation)
    } else {
        null
    }
    val noTranslationeseLabel = if (chronos.reduceTranslationese) {
        stringResource(R.string.kairos_i18n_home_narrative_no_translationese)
    } else {
        null
    }
    val customDirectiveLabel = if (chronos.customGlobalDirective.isNotBlank()) {
        stringResource(R.string.kairos_opt_p2_narrative_custom_directive)
    } else {
        null
    }
    val timelineLabel = when (chronos.globalTimelineMode) {
        GlobalTimelineMode.EVERY_MESSAGE -> stringResource(R.string.kairos_i18n_home_narrative_timeline_every)
        GlobalTimelineMode.INTERVAL -> stringResource(
            R.string.kairos_i18n_home_narrative_timeline_interval,
            chronos.globalTimelineIntervalMinutes,
        )
        GlobalTimelineMode.DISABLED -> stringResource(R.string.kairos_i18n_home_narrative_timeline_off)
        GlobalTimelineMode.FOLLOW_CHARACTER -> null
    }
    val emptyRetryLabel = stringResource(
        R.string.kairos_i18n_home_narrative_empty_retry,
        chronos.emptyResponseMaxRetries,
    )
    val narrativeSummary = listOfNotNull(
        perspectiveLabel,
        pacingLabel,
        noImpersonationLabel,
        noTranslationeseLabel,
        customDirectiveLabel,
        timelineLabel,
        emptyRetryLabel,
    ).joinToString(" · ")

    val customFontLabel = stringResource(R.string.kairos_i18n_home_font_custom)
    val readingFontLabel = when (display.chatFontFamily) {
        ChatFontFamily.DEFAULT -> stringResource(R.string.kairos_i18n_home_font_default)
        ChatFontFamily.SERIF -> stringResource(R.string.kairos_i18n_home_font_serif)
        ChatFontFamily.MONOSPACE -> stringResource(R.string.kairos_i18n_home_font_monospace)
        ChatFontFamily.CUSTOM -> display.chatCustomFontName.ifBlank { customFontLabel }
    }
    val readingSummary = stringResource(
        R.string.kairos_i18n_home_reading_summary,
        readingFontLabel,
        (display.fontSizeRatio * 100).roundToInt(),
        String.format(Locale.US, "%.2f", display.lineHeightRatio),
    )
    val proactiveSummary = if (proactive.enabled) {
        stringResource(
            R.string.kairos_i18n_home_proactive_on,
            proactive.minIntervalMinutes,
            proactive.maxIntervalMinutes,
        )
    } else {
        stringResource(R.string.kairos_i18n_home_proactive_off)
    }

    val chronosItems = listOf(
        SettingEntryData(
            screen = Screen.Assistant,
            icon = HugeIcons.LookTop,
            containerColor = primaryContainer,
            contentColor = onPrimaryContainer,
            sectionTitle = chronosSectionTitle,
            title = stringResource(R.string.setting_page_assistant),
            summary = assistantSummary,
            keywords = stringResource(R.string.kairos_opt_p2_kw_assistant),
        ),
        SettingEntryData(
            screen = Screen.Persona,
            icon = HugeIcons.UserCircle,
            containerColor = primaryContainer,
            contentColor = onPrimaryContainer,
            sectionTitle = chronosSectionTitle,
            title = stringResource(R.string.setting_page_persona),
            summary = personaSummary,
            keywords = stringResource(R.string.kairos_opt_p2_kw_persona),
        ),
        SettingEntryData(
            screen = Screen.Prompts,
            icon = HugeIcons.Book03,
            containerColor = primaryContainer,
            contentColor = onPrimaryContainer,
            sectionTitle = chronosSectionTitle,
            title = stringResource(R.string.kairos_i18n_home_prompts_title),
            summary = promptsSummary,
            keywords = stringResource(R.string.kairos_opt_p2_kw_prompts),
        ),
        SettingEntryData(
            screen = Screen.SettingMemory,
            icon = HugeIcons.Layers01,
            containerColor = primaryContainer,
            contentColor = onPrimaryContainer,
            sectionTitle = chronosSectionTitle,
            title = stringResource(R.string.kairos_i18n_home_memory_title),
            summary = memorySummary,
            keywords = stringResource(R.string.kairos_opt_p2_kw_memory),
        ),
        SettingEntryData(
            screen = Screen.SettingNarrative,
            icon = HugeIcons.QuillWrite01,
            containerColor = primaryContainer,
            contentColor = onPrimaryContainer,
            sectionTitle = chronosSectionTitle,
            title = stringResource(R.string.kairos_i18n_home_narrative_title),
            summary = narrativeSummary,
            keywords = stringResource(R.string.kairos_opt_p2_kw_narrative),
        ),
        SettingEntryData(
            screen = Screen.SettingPreferencesUI,
            icon = HugeIcons.Book04,
            containerColor = primaryContainer,
            contentColor = onPrimaryContainer,
            sectionTitle = chronosSectionTitle,
            title = stringResource(R.string.kairos_i18n_home_reading_title),
            summary = readingSummary,
            keywords = stringResource(R.string.kairos_opt_p2_kw_reading),
        ),
        SettingEntryData(
            screen = Screen.SettingProactiveMessage,
            icon = HugeIcons.Clock01,
            containerColor = primaryContainer,
            contentColor = onPrimaryContainer,
            sectionTitle = chronosSectionTitle,
            title = stringResource(R.string.setting_page_proactive_message),
            summary = proactiveSummary,
            keywords = stringResource(R.string.kairos_opt_p2_kw_proactive),
        ),
    )

    // 二、Kairos · Agent 工坊
    val workshopSectionTitle = stringResource(R.string.kairos_i18n_home_section_workshop)
    val enabledMcpCount = settings.mcpServers.count { it.commonOptions.enable }
    val workshopSummary = if (sharedLinuxReady) {
        stringResource(R.string.kairos_i18n_home_workshop_summary_ready, workspaces.size)
    } else {
        stringResource(R.string.kairos_i18n_home_workshop_summary_pending, workspaces.size)
    }
    val bridgeSummary = if (settings.chronosSetting.autoSyncRpDataOnWorkshopTurn) {
        stringResource(R.string.kairos_i18n_home_bridge_summary_on)
    } else {
        stringResource(R.string.kairos_i18n_home_bridge_summary_off)
    }
    val mcpSummary = stringResource(
        R.string.kairos_i18n_home_mcp_summary,
        enabledMcpCount,
        settings.mcpServers.size,
    )
    val searchSummary = if (currentSearchService != null) {
        stringResource(
            R.string.kairos_i18n_home_search_summary,
            currentSearchService.javaClass.simpleName.removeSuffix("Options"),
            settings.searchCommonOptions.resultSize,
        )
    } else {
        stringResource(R.string.setting_page_search_service_desc)
    }

    val workshopItems = listOf(
        SettingEntryData(
            screen = Screen.Workspaces,
            icon = HugeIcons.FolderCode,
            containerColor = tertiaryContainer,
            contentColor = onTertiaryContainer,
            sectionTitle = workshopSectionTitle,
            title = stringResource(R.string.kairos_i18n_home_workshop_title),
            summary = workshopSummary,
            keywords = stringResource(R.string.kairos_opt_p2_kw_workshop),
        ),
        SettingEntryData(
            screen = Screen.Skills,
            icon = HugeIcons.Puzzle,
            containerColor = tertiaryContainer,
            contentColor = onTertiaryContainer,
            sectionTitle = workshopSectionTitle,
            title = stringResource(R.string.kairos_i18n_home_skills_title),
            summary = stringResource(R.string.kairos_i18n_home_skills_desc),
            keywords = stringResource(R.string.kairos_opt_p2_kw_skills),
        ),
        SettingEntryData(
            screen = Screen.SettingChronosBridge,
            icon = HugeIcons.Link01,
            containerColor = tertiaryContainer,
            contentColor = onTertiaryContainer,
            sectionTitle = workshopSectionTitle,
            title = stringResource(R.string.kairos_i18n_home_bridge_title),
            summary = bridgeSummary,
            keywords = stringResource(R.string.kairos_opt_p2_kw_bridge),
        ),
        SettingEntryData(
            screen = Screen.SettingMcp,
            icon = HugeIcons.McpServer,
            containerColor = tertiaryContainer,
            contentColor = onTertiaryContainer,
            sectionTitle = workshopSectionTitle,
            title = stringResource(R.string.kairos_i18n_home_mcp_title),
            summary = mcpSummary,
            keywords = stringResource(R.string.kairos_opt_p2_kw_mcp),
        ),
        SettingEntryData(
            screen = Screen.SettingSearch,
            icon = HugeIcons.GlobalSearch,
            containerColor = tertiaryContainer,
            contentColor = onTertiaryContainer,
            sectionTitle = workshopSectionTitle,
            title = stringResource(R.string.setting_page_search_service),
            summary = searchSummary,
            keywords = stringResource(R.string.kairos_opt_p2_kw_search),
        ),
    )

    // 三、引擎与多模态
    val engineSectionTitle = stringResource(R.string.kairos_i18n_home_section_engine)
    val providerSummary = if (googleKeyPoolState.totalCount > 0) {
        stringResource(
            R.string.kairos_i18n_home_provider_summary_with_pool,
            enabledProvidersCount,
            settings.providers.size,
            googleKeyPoolState.readyCount,
            googleKeyPoolState.totalCount,
        )
    } else {
        stringResource(
            R.string.kairos_i18n_home_provider_summary,
            enabledProvidersCount,
            settings.providers.size,
        )
    }
    val chatDisplayName = chatModel?.displayName ?: stringResource(R.string.kairos_i18n_home_unselected)
    val modelSummary = if (settings.vectorStorageEnabled) {
        stringResource(
            R.string.kairos_i18n_home_model_summary_on,
            chatDisplayName,
            pipelineReadyCount,
        )
    } else {
        stringResource(
            R.string.kairos_i18n_home_model_summary_off,
            chatDisplayName,
            pipelineReadyCount,
        )
    }
    val ttsScopeLabel = when {
        settings.displaySetting.ttsOnlyReadQuoted -> stringResource(R.string.kairos_i18n_home_tts_scope_quoted)
        settings.displaySetting.ttsOnlyReadOutsideBrackets -> stringResource(R.string.kairos_i18n_home_tts_scope_outside_brackets)
        else -> stringResource(R.string.kairos_i18n_home_tts_scope_full)
    }
    val systemVoiceLabel = stringResource(R.string.kairos_i18n_home_tts_system_voice)
    val ttsProviderName = currentTtsProvider?.name?.ifBlank { systemVoiceLabel } ?: systemVoiceLabel
    val speechSummary = "$ttsProviderName · $ttsScopeLabel · ${String.format(Locale.US, "%.1f", settings.defaultTTSPlaybackSpeed)}x"
    val mediaSummary = if (settings.mediaGenerationProviders.isNotEmpty()) {
        stringResource(R.string.kairos_i18n_home_media_summary, settings.mediaGenerationProviders.size)
    } else {
        stringResource(R.string.setting_page_media_desc)
    }

    val engineItems = listOf(
        SettingEntryData(
            screen = Screen.SettingProvider,
            icon = HugeIcons.Key01,
            containerColor = secondaryContainer,
            contentColor = onSecondaryContainer,
            sectionTitle = engineSectionTitle,
            title = stringResource(R.string.kairos_i18n_home_provider_title),
            summary = providerSummary,
            keywords = stringResource(R.string.kairos_opt_p2_kw_provider),
        ),
        SettingEntryData(
            screen = Screen.SettingModels,
            icon = HugeIcons.AiMagic,
            containerColor = secondaryContainer,
            contentColor = onSecondaryContainer,
            sectionTitle = engineSectionTitle,
            title = stringResource(R.string.setting_page_default_model),
            summary = modelSummary,
            keywords = stringResource(R.string.kairos_opt_p2_kw_models),
        ),
        SettingEntryData(
            screen = Screen.SettingSpeech,
            icon = HugeIcons.Voice,
            containerColor = secondaryContainer,
            contentColor = onSecondaryContainer,
            sectionTitle = engineSectionTitle,
            title = stringResource(R.string.setting_page_tts_service),
            summary = speechSummary,
            keywords = stringResource(R.string.kairos_opt_p2_kw_speech),
        ),
        SettingEntryData(
            screen = Screen.SettingMedia,
            icon = HugeIcons.Image02,
            containerColor = secondaryContainer,
            contentColor = onSecondaryContainer,
            sectionTitle = engineSectionTitle,
            title = stringResource(R.string.kairos_i18n_home_media_title),
            summary = mediaSummary,
            keywords = stringResource(R.string.kairos_opt_p2_kw_media),
        ),
    )

    // 四、外观与交互
    val appearanceSectionTitle = stringResource(R.string.kairos_i18n_home_section_appearance)
    val colorModeLabel = when (colorMode) {
        ColorMode.SYSTEM -> stringResource(R.string.setting_page_color_mode_system)
        ColorMode.LIGHT -> stringResource(R.string.setting_page_color_mode_light)
        ColorMode.DARK -> stringResource(R.string.setting_page_color_mode_dark)
    }
    val amoledLabel = if (amoledDarkMode) {
        stringResource(R.string.kairos_i18n_home_theme_amoled)
    } else {
        null
    }
    val blurLabel = if (settings.displaySetting.enableBlurEffect) {
        stringResource(R.string.kairos_i18n_home_theme_blur)
    } else {
        null
    }
    val themeSummary = listOfNotNull(
        colorModeLabel,
        currentThemeName,
        amoledLabel,
        blurLabel,
    ).joinToString(" · ")
    val chatModeLabel = if (imMode) {
        stringResource(R.string.kairos_i18n_home_mode_im)
    } else {
        stringResource(R.string.kairos_i18n_home_mode_classic)
    }
    val interactionSummary = stringResource(
        R.string.kairos_i18n_home_interaction_summary,
        chatModeLabel,
        settings.quickMessages.size,
    )
    val notifyGenerationLabel = if (settings.displaySetting.enableNotificationOnMessageGeneration) {
        stringResource(R.string.kairos_i18n_home_notify_generation)
    } else {
        null
    }
    val notifyFloatingLabel = if (settings.displaySetting.enableFloatingChatWindow) {
        stringResource(R.string.kairos_i18n_home_notify_floating)
    } else {
        null
    }
    val enabledNotifyItems = listOfNotNull(notifyGenerationLabel, notifyFloatingLabel)
    val notifySummary = if (enabledNotifyItems.isEmpty()) {
        stringResource(R.string.kairos_i18n_home_notify_summary_empty)
    } else {
        stringResource(
            R.string.kairos_i18n_home_notify_summary_enabled,
            enabledNotifyItems.joinToString(" · "),
        )
    }

    val appearanceItems = listOf(
        SettingEntryData(
            screen = Screen.SettingPreferencesTheme,
            icon = HugeIcons.PaintBoard,
            containerColor = primaryContainer,
            contentColor = onPrimaryContainer,
            sectionTitle = appearanceSectionTitle,
            title = stringResource(R.string.kairos_i18n_home_theme_title),
            summary = themeSummary,
            keywords = stringResource(R.string.kairos_opt_p2_kw_theme),
        ),
        SettingEntryData(
            screen = Screen.SettingPreferencesGeneral,
            icon = HugeIcons.SlidersHorizontal,
            containerColor = primaryContainer,
            contentColor = onPrimaryContainer,
            sectionTitle = appearanceSectionTitle,
            title = stringResource(R.string.kairos_i18n_home_interaction_title),
            summary = interactionSummary,
            keywords = stringResource(R.string.kairos_opt_p2_kw_interaction),
        ),
        SettingEntryData(
            screen = Screen.SettingPreferencesNotification,
            icon = HugeIcons.Notification01,
            containerColor = primaryContainer,
            contentColor = onPrimaryContainer,
            sectionTitle = appearanceSectionTitle,
            title = stringResource(R.string.kairos_i18n_home_notify_title),
            summary = notifySummary,
            keywords = stringResource(R.string.kairos_opt_p2_kw_notification),
        ),
    )

    // 五、连接、数据与系统
    val systemSectionTitle = stringResource(R.string.kairos_i18n_home_section_system)
    val networkSummary = if (settings.networkSetting.proxyUrl.isNotBlank()) {
        stringResource(R.string.kairos_i18n_home_network_proxy, settings.networkSetting.proxyUrl)
    } else if (settings.networkSetting.enableAutoRetry) {
        stringResource(R.string.kairos_i18n_home_network_direct_retry_on)
    } else {
        stringResource(R.string.kairos_i18n_home_network_direct_retry_off)
    }
    val webSummary = if (webServerState.isRunning) {
        stringResource(R.string.kairos_i18n_home_web_running, webServerState.port)
    } else {
        stringResource(R.string.kairos_i18n_home_web_stopped)
    }
    val dataSummary = if (storageState.first == -1) {
        stringResource(R.string.kairos_i18n_home_data_loading)
    } else {
        val mb = String.format(Locale.US, "%.2f", storageState.second / 1024.0 / 1024.0)
        stringResource(R.string.kairos_i18n_home_data_summary, storageState.first, mb)
    }
    val aboutSummary = stringResource(
        R.string.kairos_i18n_home_about_summary,
        BuildConfig.VERSION_NAME,
    )

    val systemItems = listOf(
        SettingEntryData(
            screen = Screen.SettingPreferencesNetwork,
            icon = HugeIcons.Internet,
            containerColor = secondaryContainer,
            contentColor = onSecondaryContainer,
            sectionTitle = systemSectionTitle,
            title = stringResource(R.string.kairos_i18n_home_network_title),
            summary = networkSummary,
            keywords = stringResource(R.string.kairos_opt_p2_kw_network),
        ),
        SettingEntryData(
            screen = Screen.SettingWeb,
            icon = HugeIcons.ServerStack01,
            containerColor = secondaryContainer,
            contentColor = onSecondaryContainer,
            sectionTitle = systemSectionTitle,
            title = stringResource(R.string.setting_page_web_server),
            summary = webSummary,
            keywords = stringResource(R.string.kairos_opt_p2_kw_web),
        ),
        SettingEntryData(
            screen = Screen.SettingDataStorage,
            icon = HugeIcons.Database02,
            containerColor = secondaryContainer,
            contentColor = onSecondaryContainer,
            sectionTitle = systemSectionTitle,
            title = stringResource(R.string.kairos_i18n_home_data_title),
            summary = dataSummary,
            keywords = stringResource(R.string.kairos_opt_p2_kw_data),
        ),
        SettingEntryData(
            screen = Screen.Log,
            icon = HugeIcons.Clipboard,
            containerColor = secondaryContainer,
            contentColor = onSecondaryContainer,
            sectionTitle = systemSectionTitle,
            title = stringResource(R.string.setting_page_request_logs),
            summary = stringResource(R.string.setting_page_request_logs_desc),
            keywords = stringResource(R.string.kairos_opt_p2_kw_log),
        ),
        SettingEntryData(
            screen = Screen.SettingAbout,
            icon = HugeIcons.Clapping01,
            containerColor = secondaryContainer,
            contentColor = onSecondaryContainer,
            sectionTitle = systemSectionTitle,
            title = stringResource(R.string.kairos_i18n_home_about_title),
            summary = aboutSummary,
            keywords = stringResource(R.string.kairos_opt_p2_kw_about),
        ),
    )

    val settingSections = listOf(
        SettingSectionData(key = "chronos_theater", title = chronosSectionTitle, items = chronosItems),
        SettingSectionData(key = "kairos_workshop", title = workshopSectionTitle, items = workshopItems),
        SettingSectionData(key = "engine_multimodal", title = engineSectionTitle, items = engineItems),
        SettingSectionData(key = "appearance_and_interaction", title = appearanceSectionTitle, items = appearanceItems),
        SettingSectionData(key = "connectivity_and_system", title = systemSectionTitle, items = systemItems),
    )
    val allSettingItems = chronosItems + workshopItems + engineItems + appearanceItems + systemItems
    val normalizedQuery = searchQuery.trim()
    val filteredSettingItems = remember(normalizedQuery, allSettingItems) {
        if (normalizedQuery.isEmpty()) {
            emptyList()
        } else {
            val tokens = normalizedQuery.lowercase(Locale.ROOT)
                .split(Regex("\\s+"))
                .filter { it.isNotBlank() }
            allSettingItems.filter { entry ->
                val haystack = "${entry.title} ${entry.sectionTitle} ${entry.summary} ${entry.keywords}"
                    .lowercase(Locale.ROOT)
                tokens.all { token -> haystack.contains(token) }
            }
        }
    }
    val searchResultHeader = stringResource(R.string.kairos_opt_p2_search_results_header, filteredSettingItems.size)
    val searchEmptyTitle = stringResource(R.string.kairos_opt_p2_search_empty_title)
    val searchEmptyDesc = stringResource(R.string.kairos_opt_p2_search_empty_desc)
    val searchPlaceholder = stringResource(R.string.kairos_opt_p2_search_placeholder)
    val searchClearDesc = stringResource(R.string.kairos_opt_p2_search_clear_desc)
    val searchCloseDesc = stringResource(R.string.kairos_opt_p2_search_close_desc)
    val searchButtonDesc = stringResource(R.string.kairos_opt_p2_search_button_desc)
    val chatModelUnconfiguredLabel = stringResource(R.string.kairos_i18n_home_chat_model_unconfigured)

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
                        IconButton(
                            onClick = {
                                if (isSearching) {
                                    isSearching = false
                                    searchQuery = ""
                                } else {
                                    isSearching = true
                                }
                            }
                        ) {
                            Icon(
                                imageVector = if (isSearching) HugeIcons.Cancel01 else HugeIcons.Search01,
                                contentDescription = if (isSearching) searchCloseDesc else searchButtonDesc,
                            )
                        }
                        IconButton(onClick = { showGuideOverlay = true }) {
                            Icon(
                                imageVector = HugeIcons.Idea01,
                                contentDescription = stringResource(R.string.kairos_i18n_home_guide_content_desc),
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
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(top = innerPadding.calculateTopPadding())
                    .imePadding(),
            ) {
                AnimatedVisibility(
                    visible = isSearching,
                    enter = expandVertically() + fadeIn(),
                    exit = shrinkVertically() + fadeOut(),
                ) {
                    OutlinedTextField(
                        value = searchQuery,
                        onValueChange = { searchQuery = it },
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(
                                start = innerPadding.calculateStartPadding(layoutDirection) + 16.dp,
                                end = innerPadding.calculateEndPadding(layoutDirection) + 16.dp,
                                top = 4.dp,
                                bottom = 8.dp,
                            )
                            .focusRequester(searchFocusRequester),
                        placeholder = { Text(searchPlaceholder) },
                        leadingIcon = {
                            Icon(
                                imageVector = HugeIcons.Search01,
                                contentDescription = null,
                            )
                        },
                        trailingIcon = {
                            IconButton(
                                onClick = {
                                    if (searchQuery.isNotEmpty()) {
                                        searchQuery = ""
                                    } else {
                                        isSearching = false
                                    }
                                }
                            ) {
                                Icon(
                                    imageVector = HugeIcons.Cancel01,
                                    contentDescription = if (searchQuery.isNotEmpty()) searchClearDesc else searchCloseDesc,
                                )
                            }
                        },
                        singleLine = true,
                        shape = RoundedCornerShape(20.dp),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        keyboardActions = KeyboardActions(onSearch = { focusManager.clearFocus() }),
                    )
                }

                LazyColumn(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                    contentPadding = PaddingValues(
                        start = innerPadding.calculateStartPadding(layoutDirection) + 16.dp,
                        end = innerPadding.calculateEndPadding(layoutDirection) + 16.dp,
                        top = 8.dp,
                        bottom = innerPadding.calculateBottomPadding() + 8.dp,
                    ),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    if (isSearching && normalizedQuery.isNotEmpty()) {
                        if (filteredSettingItems.isEmpty()) {
                            item(key = "settings_search_empty") {
                                Surface(
                                    modifier = Modifier.fillMaxWidth(),
                                    shape = RoundedCornerShape(24.dp),
                                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                                ) {
                                    Column(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 24.dp, vertical = 36.dp),
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                        verticalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        Icon(
                                            imageVector = HugeIcons.Search01,
                                            contentDescription = null,
                                            modifier = Modifier.size(32.dp),
                                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                        Spacer(Modifier.height(2.dp))
                                        Text(
                                            text = searchEmptyTitle,
                                            style = MaterialTheme.typography.titleMedium,
                                            textAlign = TextAlign.Center,
                                        )
                                        Text(
                                            text = searchEmptyDesc,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            textAlign = TextAlign.Center,
                                        )
                                    }
                                }
                            }
                        } else {
                            item(key = "settings_search_results") {
                                CardGroup(
                                    title = { Text(searchResultHeader) },
                                ) {
                                    filteredSettingItems.forEach { entry ->
                                        item(
                                            onClick = {
                                                focusManager.clearFocus()
                                                navController.navigate(entry.screen)
                                            },
                                            leadingContent = {
                                                CardGroupIcon(
                                                    entry.icon,
                                                    containerColor = entry.containerColor,
                                                    contentColor = entry.contentColor,
                                                )
                                            },
                                            headlineContent = { Text(entry.title) },
                                            supportingContent = { Text("${entry.sectionTitle} · ${entry.summary}") },
                                        )
                                    }
                                }
                            }
                        }
                    } else {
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
                                chatModelName = chatModel?.displayName ?: chatModelUnconfiguredLabel,
                                pipelineReadyCount = pipelineReadyCount,
                                vectorStorageEnabled = settings.vectorStorageEnabled,
                                googleKeysReady = googleKeyPoolState.readyCount,
                                googleKeysTotal = googleKeyPoolState.totalCount,
                                sharedLinuxReady = sharedLinuxReady,
                                workspaceCount = workspaces.size,
                                onOpenModels = { navController.navigate(Screen.SettingModels) },
                                onOpenProviders = {
                                    val singleGoogle = enabledGoogleProviders.singleOrNull()
                                    if (singleGoogle != null) {
                                        navController.navigate(
                                            Screen.SettingProviderDetail(providerId = singleGoogle.id.toString())
                                        )
                                    } else {
                                        navController.navigate(Screen.SettingProvider)
                                    }
                                },
                                onOpenWorkspaces = { navController.navigate(Screen.Workspaces) },
                                onOpenStats = { navController.navigate(Screen.Stats) },
                            )
                        }

                        settingSections.forEach { section ->
                            item(key = section.key) {
                                CardGroup(
                                    title = { Text(section.title) },
                                ) {
                                    section.items.forEach { entry ->
                                        item(
                                            onClick = { navController.navigate(entry.screen) },
                                            leadingContent = {
                                                CardGroupIcon(
                                                    entry.icon,
                                                    containerColor = entry.containerColor,
                                                    contentColor = entry.contentColor,
                                                )
                                            },
                                            headlineContent = { Text(entry.title) },
                                            supportingContent = { Text(entry.summary) },
                                        )
                                    }
                                }
                            }
                        }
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

private val PRIMARY_GOOGLE_CHAT_BUCKETS = listOf(
    GoogleQuotaBucket.GEMINI_HELIUM,
    GoogleQuotaBucket.GEMINI_4_HYDROGEN,
    GoogleQuotaBucket.GEMINI_3_8,
    GoogleQuotaBucket.GEMINI_3_6,
)

private data class GoogleKeyPoolUiState(
    val readyCount: Int,
    val totalCount: Int,
    val nextRecoveryAt: Long?,
)

private data class SettingEntryData(
    val screen: Screen,
    val icon: ImageVector,
    val containerColor: Color,
    val contentColor: Color,
    val sectionTitle: String,
    val title: String,
    val summary: String,
    val keywords: String,
)

private data class SettingSectionData(
    val key: String,
    val title: String,
    val items: List<SettingEntryData>,
)

private fun isGoogleKeyServable(snapshot: KeyPoolItemSnapshot): Boolean {
    if (snapshot.globalReason != KeyCooldownReason.READY) return false
    return PRIMARY_GOOGLE_CHAT_BUCKETS.any { bucket ->
        val usage = snapshot.bucketUsage[bucket]
        usage == null || (usage.reason == KeyCooldownReason.READY && usage.used < bucket.perKeyDailyLimit)
    }
}

@Composable
private fun KairosControlOverviewCard(
    chatModelName: String,
    pipelineReadyCount: Int,
    vectorStorageEnabled: Boolean,
    googleKeysReady: Int,
    googleKeysTotal: Int,
    sharedLinuxReady: Boolean,
    workspaceCount: Int,
    onOpenModels: () -> Unit,
    onOpenProviders: () -> Unit,
    onOpenWorkspaces: () -> Unit,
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
                        text = stringResource(R.string.kairos_i18n_home_overview_title),
                        style = MaterialTheme.typography.titleMediumEmphasized,
                    )
                    Text(
                        text = stringResource(R.string.kairos_i18n_home_overview_primary_brain, chatModelName),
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
                            text = stringResource(R.string.kairos_i18n_home_overview_usage_stats),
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
                    label = stringResource(R.string.kairos_i18n_home_overview_pipeline_label),
                    value = if (vectorStorageEnabled) {
                        stringResource(R.string.kairos_i18n_home_overview_pipeline_ready, pipelineReadyCount)
                    } else {
                        stringResource(R.string.kairos_i18n_home_overview_pipeline_vector_off, pipelineReadyCount)
                    },
                    highlighted = pipelineReadyCount == 3,
                    onClick = onOpenModels,
                    modifier = Modifier.weight(1f),
                )
                OverviewPill(
                    label = stringResource(R.string.kairos_i18n_home_overview_google_pool_label),
                    value = if (googleKeysTotal > 0) {
                        stringResource(
                            R.string.kairos_i18n_home_overview_google_pool_ready,
                            googleKeysReady,
                            googleKeysTotal,
                        )
                    } else {
                        stringResource(R.string.kairos_i18n_home_overview_unconfigured)
                    },
                    highlighted = googleKeysTotal > 0 && googleKeysReady > 0,
                    onClick = onOpenProviders,
                    modifier = Modifier.weight(1f),
                )
                OverviewPill(
                    label = stringResource(R.string.kairos_i18n_home_overview_linux_label),
                    value = if (sharedLinuxReady) {
                        stringResource(R.string.kairos_i18n_home_overview_linux_ready, workspaceCount)
                    } else {
                        stringResource(R.string.kairos_i18n_home_overview_linux_pending)
                    },
                    highlighted = sharedLinuxReady,
                    onClick = onOpenWorkspaces,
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
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        onClick = onClick,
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
