package me.rerere.rikkahub.data.datastore

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.Transient
import me.rerere.ai.core.ReasoningLevel
import me.rerere.ai.provider.ChatGPTRegistration
import me.rerere.ai.provider.ProviderSetting
import me.rerere.ai.ui.ModelSnapshot
import me.rerere.asr.ASRProviderSetting
import me.rerere.mediagen.provider.MediaGenerationProviderSetting
import me.rerere.rikkahub.data.ai.mcp.McpServerConfig
import me.rerere.rikkahub.data.ai.prompts.DEFAULT_OCR_PROMPT
import me.rerere.rikkahub.data.ai.prompts.DEFAULT_SUGGESTION_PROMPT
import me.rerere.rikkahub.data.ai.prompts.DEFAULT_TITLE_PROMPT
import me.rerere.rikkahub.data.ai.prompts.DEFAULT_TRANSLATION_PROMPT
import me.rerere.rikkahub.data.model.Assistant
import me.rerere.rikkahub.data.model.Avatar
import me.rerere.rikkahub.data.model.Lorebook
import me.rerere.rikkahub.data.model.MessageActionsConfig
import me.rerere.rikkahub.data.model.Persona
import me.rerere.rikkahub.data.model.PromptInjection
import me.rerere.rikkahub.data.model.QuickMessage
import me.rerere.rikkahub.data.model.Tag
import me.rerere.rikkahub.data.sync.s3.S3Config
import me.rerere.rikkahub.ui.theme.CustomTheme
import me.rerere.rikkahub.ui.theme.PresetThemes
import me.rerere.search.SearchCommonOptions
import me.rerere.search.SearchServiceOptions
import me.rerere.tts.provider.TTSProviderSetting
import kotlin.uuid.Uuid

@Serializable
data class Settings(
    @Transient
    val init: Boolean = false,
    val dynamicColor: Boolean = true,
    val themeId: String = PresetThemes[0].id,
    val customThemes: List<CustomTheme> = emptyList(),
    val developerMode: Boolean = false,
    val displaySetting: DisplaySetting = DisplaySetting(),
    val networkSetting: NetworkSetting = NetworkSetting(),
    val favoriteModels: List<Uuid> = emptyList(),
    val chatModelId: Uuid = Uuid.random(),
    val fastModelId: Uuid = Uuid.random(),
    val fastModelReasoningLevel: ReasoningLevel = ReasoningLevel.AUTO,
    // 记忆整理用的模型，没设置时用快速模型
    val memoryModelId: Uuid? = null,
    val memoryModelReasoningLevel: ReasoningLevel = ReasoningLevel.AUTO,
    // Agent 工坊默认模型，没设置时回退记忆整理模型 -> 快速模型 -> 主对话模型
    val workspaceModelId: Uuid? = null,
    val workspaceModelReasoningLevel: ReasoningLevel = ReasoningLevel.AUTO,
    val enableAutoTitle: Boolean = true,
    val enableToolAutoApproval: Boolean = false, // 需要审批的工具调用先由快速模型审核, 放行的直接执行（默认关闭，按需开启）
    val titlePrompt: String = DEFAULT_TITLE_PROMPT,
    val translateModeId: Uuid = Uuid.random(),
    val translatePrompt: String = DEFAULT_TRANSLATION_PROMPT,
    val translateThinkingBudget: Int = 0,
    // 翻译页的目标语言，存 BCP 47 语言标签
    val translateTargetLanguage: String = "zh-CN",
    val enableSuggestion: Boolean = false,
    val suggestionPrompt: String = DEFAULT_SUGGESTION_PROMPT,
    // 回复结束后上下文占用达到聊天模型上下文窗口的 autoCompressThreshold 时自动压缩历史
    val enableAutoCompress: Boolean = true,
    val autoCompressThreshold: Float = 0.8f,
    val ocrModelId: Uuid = Uuid.random(),
    val ocrPrompt: String = DEFAULT_OCR_PROMPT,
    val assistantId: Uuid = DEFAULT_ASSISTANT_ID,
    val providers: List<ProviderSetting> = DEFAULT_PROVIDERS,
    // 历史模型名称快照（key = Model.id.toString()）：模型或提供商被删除后，旧消息与用量统计仍可还原原模型名
    val archivedModels: Map<String, ModelSnapshot> = emptyMap(),
    // 这台设备用过的 ChatGPT 客户端注册，最近用的在最后。不跟着提供商删除，否则重新添加后又要注册一个
    val chatGPTRegistrations: List<ChatGPTRegistration> = emptyList(),
    val assistants: List<Assistant> = DEFAULT_ASSISTANTS,
    val assistantTags: List<Tag> = emptyList(),
    val searchServices: List<SearchServiceOptions> = listOf(SearchServiceOptions.DEFAULT),
    val searchCommonOptions: SearchCommonOptions = SearchCommonOptions(),
    val searchServiceSelected: Int = 0,
    val mcpServers: List<McpServerConfig> = emptyList(),
    val webDavConfig: WebDavConfig = WebDavConfig(),
    val s3Config: S3Config = S3Config(),
    // RemoteFileStore 上传临时素材用的桶，和备份的 s3Config 互不影响；items 字段在这里不使用
    val uploadS3Config: S3Config = S3Config(),
    val mediaGenerationProviders: List<MediaGenerationProviderSetting> = emptyList(),
    val ttsProviders: List<TTSProviderSetting> = DEFAULT_TTS_PROVIDERS,
    val selectedTTSProviderId: Uuid = DEFAULT_SYSTEM_TTS_ID,
    val defaultTTSPlaybackSpeed: Float = 1.0f,
    val asrProviders: List<ASRProviderSetting> = emptyList(),
    val selectedASRProviderId: Uuid? = null,
    val modeInjections: List<PromptInjection.ModeInjection> = DEFAULT_MODE_INJECTIONS,
    val lorebooks: List<Lorebook> = emptyList(),
    val quickMessages: List<QuickMessage> = emptyList(),
    val webServerEnabled: Boolean = false,
    val webServerPort: Int = 8080,
    val webServerJwtEnabled: Boolean = false,
    val webServerAccessPassword: String = "",
    val webServerLocalhostOnly: Boolean = false,
    val backupReminderConfig: BackupReminderConfig = BackupReminderConfig(),
    // 向量检索（Vector Storage）
    val vectorStorageEnabled: Boolean = false,
    val vectorStorageModelId: Uuid? = null,
    val vectorDecisionModelId: Uuid? = null,
    val vectorStorageThreshold: Float = 0.25f,
    val vectorStorageScanDepth: Int = 2,
    // 玩家人设 (User Personas) 与主动消息
    val personas: List<Persona> = emptyList(),
    val activePersonaId: Uuid? = null,
    val proactiveMessageSetting: ProactiveMessageSetting = ProactiveMessageSetting(),
    // Chronos 沉浸剧场叙事与 Kairos 桥接全局配置
    val chronosSetting: ChronosSetting = ChronosSetting(),
) {
    fun resolveActivePersona(assistantId: Uuid? = null): Persona? {
        val persona = personas.firstOrNull { it.id == activePersonaId } ?: return null
        if (!persona.enabled) return null
        if (assistantId != null && persona.lockedCharacterIds.isNotEmpty() && assistantId !in persona.lockedCharacterIds) {
            return null
        }
        return persona
    }

    companion object {
        // 构造一个用于初始化的settings, 但它不能用于保存，防止使用初始值存储
        fun dummy() = Settings(init = true)
    }
}

@Serializable
data class NetworkSetting(
    val userAgent: String = "",
    val proxyUrl: String = "",
    val proxyUsername: String = "",
    val proxyPassword: String = "",
    val enableAutoRetry: Boolean = true,
)

@Serializable
enum class ChatFontFamily {
    @SerialName("default")
    DEFAULT,

    @SerialName("serif")
    SERIF,

    @SerialName("monospace")
    MONOSPACE,

    @SerialName("custom")
    CUSTOM,
}

// 发送消息后聊天列表怎么滚
@Serializable
enum class ChatScrollMode {
    // 用户消息停在顶部，回复在下方展开
    @SerialName("pin_message")
    PIN_MESSAGE,

    // 滚到底部并跟随回复输出
    @SerialName("follow_reply")
    FOLLOW_REPLY,
}

@Serializable
enum class BackgroundEffectType {
    @SerialName("blur")
    BLUR,

    @SerialName("glass")
    GLASS,
}

@Serializable
enum class ConversationSortOrder {
    @SerialName("update_time")
    UPDATE_TIME,

    @SerialName("create_time")
    CREATE_TIME,
}

@Serializable
enum class ChainOfThoughtStyle {
    // 卡片包裹，步骤之间用时间线串起来
    @SerialName("card")
    CARD,

    // 无容器，步骤以图标 + 文字平铺在消息流里
    @SerialName("text")
    TEXT,
}

@Serializable
data class DisplaySetting(
    val userAvatar: Avatar = Avatar.Dummy,
    val userNickname: String = "",
    val showUserAvatar: Boolean = true,
    val showAssistantBubble: Boolean = false,
    val splitAssistantBubbleByParagraph: Boolean = false,
    val bubbleOpacity: Float = 1.0f,
    val showModelIcon: Boolean = false,
    val showModelName: Boolean = false,
    val showDateTimeInMessage: Boolean = false,
    val showTokenUsage: Boolean = true,
    val showThinkingContent: Boolean = true,
    val autoCloseThinking: Boolean = true,
    val chainOfThoughtStyle: ChainOfThoughtStyle = ChainOfThoughtStyle.CARD,
    val updateCheckDisabledUntilEpochMillis: Long = 0L,
    val showMessageJumper: Boolean = true,
    val messageJumperOnLeft: Boolean = false,
    val fontSizeRatio: Float = 1.0f,
    val lineHeightRatio: Float = 1.0f,
    val paragraphSpacingRatio: Float = 1.0f,
    val enablePhaseTransitionAnimation: Boolean = true,
    val enableMessageGenerationHapticEffect: Boolean = false,
    val skipCropImage: Boolean = true,
    val enableNotificationOnMessageGeneration: Boolean = false,
    val enableLiveUpdateNotification: Boolean = false,
    val enableFloatingChatWindow: Boolean = false,
    val codeBlockAutoWrap: Boolean = false,
    val codeBlockAutoCollapse: Boolean = false,
    val showLineNumbers: Boolean = false,
    val ttsOnlyReadQuoted: Boolean = false,
    val ttsOnlyReadOutsideBrackets: Boolean = false,
    val autoPlayTTSAfterGeneration: Boolean = false,
    val voiceModeListenWhileReplying: Boolean = true,
    val pasteLongTextAsFile: Boolean = false,
    val pasteLongTextThreshold: Int = 1000,
    val sendOnEnter: Boolean = false,
    val chatScrollMode: ChatScrollMode = ChatScrollMode.FOLLOW_REPLY,
    val swipeToConversationMap: Boolean = true,
    val enableLatexRendering: Boolean = false,
    val enableQuoteHighlight: Boolean = true,
    val quoteColorHex: String = "",
    val enableBracketButton: Boolean = true,
    val bracketButtonSymbol: String = "（）",
    val enableBlurEffect: Boolean = false,
    val backgroundEffectType: BackgroundEffectType = BackgroundEffectType.BLUR,
    val chatFontFamily: ChatFontFamily = ChatFontFamily.DEFAULT,
    val chatCustomFontPath: String = "",
    val chatCustomFontName: String = "",
    val enableVolumeKeyScroll: Boolean = false,
    val volumeKeyScrollRatio: Float = 1.0f,
    val conversationSortOrder: ConversationSortOrder = ConversationSortOrder.UPDATE_TIME,
    val messageActionsConfig: MessageActionsConfig = MessageActionsConfig(),
)

@Serializable
data class WebDavConfig(
    val url: String = "",
    val username: String = "",
    val password: String = "",
    val path: String = "rikkahub_backups",
    val items: List<BackupItem> = listOf(
        BackupItem.DATABASE,
        BackupItem.FILES
    ),
) {
    @Serializable
    enum class BackupItem {
        DATABASE,
        FILES,
    }
}

@Serializable
data class BackupReminderConfig(
    val enabled: Boolean = false,
    val intervalDays: Int = 7,
    val lastBackupTime: Long = 0L,
)

@Serializable
enum class NarrativePerspective {
    @SerialName("follow_character")
    FOLLOW_CHARACTER,

    @SerialName("second_person")
    SECOND_PERSON,

    @SerialName("third_person")
    THIRD_PERSON,
}

@Serializable
enum class NarrativePacing {
    @SerialName("free")
    FREE,

    @SerialName("concise_dialogue")
    CONCISE_DIALOGUE,

    @SerialName("immersive_novel")
    IMMERSIVE_NOVEL,
}

@Serializable
enum class GlobalTimelineMode {
    @SerialName("follow_character")
    FOLLOW_CHARACTER,

    @SerialName("every_message")
    EVERY_MESSAGE,

    @SerialName("interval")
    INTERVAL,

    @SerialName("disabled")
    DISABLED,
}

/**
 * Chronos 沉浸剧场轻量演绎规范、时间线锚点、空回复兜底与 Kairos 数据桥接全局设置。
 * 遵循现代 RP 轻规则理念（仅注入极简 1~2 句硬约束，零酒馆滑块玄学与万字破限）。
 */
@Serializable
data class ChronosSetting(
    val perspective: NarrativePerspective = NarrativePerspective.FOLLOW_CHARACTER,
    val pacing: NarrativePacing = NarrativePacing.FREE,
    val preventUserImpersonation: Boolean = false,
    val reduceTranslationese: Boolean = false,
    val customGlobalDirective: String = "",
    val globalTimelineMode: GlobalTimelineMode = GlobalTimelineMode.FOLLOW_CHARACTER,
    val globalTimelineIntervalMinutes: Int = 60,
    val emptyResponseMaxRetries: Int = 2,
    val autoSyncRpDataOnWorkshopTurn: Boolean = true,
) {
    fun buildLightweightNarrativeDirective(): String? {
        val clauses = buildList {
            when (perspective) {
                NarrativePerspective.SECOND_PERSON -> add("使用第二人称「你」称呼用户展开叙事与互动")
                NarrativePerspective.THIRD_PERSON -> add("使用自然流畅的第三人称视角展开叙事")
                NarrativePerspective.FOLLOW_CHARACTER -> Unit
            }
            when (pacing) {
                NarrativePacing.CONCISE_DIALOGUE -> add("节奏偏紧凑，以凝练对白和关键动作推动剧情，避免冗长铺陈")
                NarrativePacing.IMMERSIVE_NOVEL -> add("采用细腻的小说体叙事，兼顾神态细节、环境氛围与心理暗流")
                NarrativePacing.FREE -> Unit
            }
            if (preventUserImpersonation) {
                add("严禁替用户发言、代写用户台词或越权决定用户的行动与心理反应")
            }
            if (reduceTranslationese) {
                add("保持与当前对话一致的语言，使用自然地道、克制有颗粒感的表达，避免生硬翻译腔与套话")
            }
            val customClause = customGlobalDirective
                .trim()
                .take(MAX_CUSTOM_GLOBAL_DIRECTIVE_LENGTH)
            if (customClause.isNotEmpty()) {
                add(customClause.trimEnd('。', '；', ';').ifEmpty { customClause })
            }
        }
        if (clauses.isEmpty()) return null
        return "[叙事规范] ${clauses.joinToString("；")}。"
    }

    companion object {
        const val MAX_CUSTOM_GLOBAL_DIRECTIVE_LENGTH = 240
    }
}
