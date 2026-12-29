package me.rerere.rikkahub.data.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import me.rerere.ai.core.MessageRole
import me.rerere.ai.core.ReasoningLevel
import me.rerere.ai.provider.CustomBody
import me.rerere.ai.provider.CustomHeader
import me.rerere.ai.ui.UIMessage
import me.rerere.ai.ui.UIMessagePart
import me.rerere.rikkahub.data.ai.tools.local.LocalToolOption
import me.rerere.rikkahub.data.skills.BuiltinSkills
import me.rerere.rikkahub.utils.SimpleCache
import java.util.concurrent.TimeUnit
import kotlin.uuid.Uuid

const val DEFAULT_AUTO_DREAM_TURN_THRESHOLD = 50
val AUTO_DREAM_TURN_PRESETS = listOf(0, 20, 50, 100, 200)
const val DEFAULT_AUTO_DREAM_CHAR_THRESHOLD = 30_000
val AUTO_DREAM_CHAR_PRESETS = listOf(0, 10_000, 30_000, 50_000, 100_000)

@Serializable
data class Assistant(
    val id: Uuid = Uuid.random(),
    val chatModelId: Uuid? = null, // 如果为null, 使用全局默认模型
    val ttsProviderId: Uuid? = null, // 助手专属 TTS 音色/提供商；为 null 时沿用全局默认 TTS
    val name: String = "",
    val avatar: Avatar = Avatar.Dummy,
    val useAssistantAvatar: Boolean = false, // 使用助手头像替代模型头像
    val tags: List<Uuid> = emptyList(),
    val systemPrompt: String = "",
    val temperature: Float? = null,
    val topP: Float? = null,
    // 上下文消息条数上限, 超出后阶梯式截断; 0 表示不限制
    val contextMessageLimit: Int = 0,
    val streamOutput: Boolean = true,
    val enableMemory: Boolean = false,
    val useGlobalMemory: Boolean = false, // 已废弃，仅保留以兼容旧配置反序列化
    val autoConsolidateMemory: Boolean = false, // 默认关闭后台自动做梦，优先由内置记忆整理技能当面可控执行
    val autoConsolidateTurnThreshold: Int = DEFAULT_AUTO_DREAM_TURN_THRESHOLD, // 自动做梦累计触发轮次（未满不偷跑）
    val autoConsolidateCharThreshold: Int = DEFAULT_AUTO_DREAM_CHAR_THRESHOLD, // 自动做梦累计触发字数（0 表示关闭按字数触发；与轮次满足任一即触发）
    val enableRecentChatsReference: Boolean = false,
    val messageTemplate: String = "{{ message }}",
    val presetMessages: List<UIMessage> = emptyList(),
    val quickMessageIds: Set<Uuid> = emptySet(),
    val regexes: List<AssistantRegex> = emptyList(),
    val reasoningLevel: ReasoningLevel = ReasoningLevel.AUTO,
    val maxTokens: Int? = null,
    val customHeaders: List<CustomHeader> = emptyList(),
    val customBodies: List<CustomBody> = emptyList(),
    val mcpServers: Set<Uuid> = emptySet(),
    val localTools: List<LocalToolOption> = emptyList(),
    val enableWebSearch: Boolean = false, // 网络搜索开关(每个助手独立)
    val workspaceId: Uuid? = null, // 主工作区，会话的工作目录属于它
    val extraWorkspaceIds: Set<Uuid> = emptySet(), // 附加工作区，只能是远程的
    // 绑定工作区默认只表示数据关联；打开后才在 RP 主对话窗口里挂载工作区文件/Shell 工具（避免演戏误触和浪费 token）
    val enableWorkspaceToolsInChat: Boolean = false,
    val background: String? = null, // 聊天页背景图地址(本地文件 URI 或网络 URL), 为 null 时无背景
    val backgroundOpacity: Float = 1.0f, // 背景图不透明度(0~1)
    val useGradientBackground: Boolean = false, // 开启后聊天页使用动态渐变背景
    val modeInjectionIds: Set<Uuid> = emptySet(), // 关联的模式注入 ID
    val lorebookIds: Set<Uuid> = emptySet(), // 关联的 Lorebook ID
    val enabledSkills: Set<String> = setOf(BuiltinSkills.DEFAULT_MEMORY_SKILL_NAME), // 默认开启可控的记忆整理技能，可按助手自由开关
    val enableTimeReminder: Boolean = false, // 时间线静默静态时间戳注入
    val timeReminderIntervalMinutes: Int = 0, // 时间戳打点频率（分钟；0 = 每条用户消息均附带静默时间戳）
    val allowConversationSystemPrompt: Boolean = false, // 允许对话单独重写 system prompt
    val alternateGreetings: List<String> = emptyList(), // 角色卡备选开场白
    val cardDescription: String = "",
    val cardPersonality: String = "",
    val cardScenario: String = "",
    val cardCreatorNotes: String = "",
    val topK: Int? = null,
    val enableProxyFix: Boolean = false,
    val enableAntiEmptyResponse: Boolean = false,
    val disableReasoning: Boolean = false,
    val enableTransientPrune: Boolean = false,
)

@Serializable
data class QuickMessage(
    val id: Uuid = Uuid.random(),
    val title: String = "",
    val content: String = "",
)

@Serializable
enum class AssistantAffectScope {
    USER,
    ASSISTANT,
}

@Serializable
data class AssistantRegex(
    val id: Uuid,
    val name: String = "",
    val enabled: Boolean = true,
    val findRegex: String = "", // 正则表达式
    val replaceString: String = "", // 替换字符串
    val affectingScope: Set<AssistantAffectScope> = setOf(),
    val visualOnly: Boolean = false, // 是否仅在视觉上影响
)

// 流式输出时每个chunk都会调用replaceRegexes，正则必须缓存编译结果，
// 否则长回复期间会重复编译上万次；编译失败也缓存，避免反复构造异常
private val regexCache = SimpleCache.builder<String, Result<Regex>>()
    .expireAfterWrite(10, TimeUnit.MINUTES)
    .build()

private fun compileRegexCached(pattern: String): Regex? {
    regexCache.getIfPresent(pattern)?.let { return it.getOrNull() }
    val result = runCatching { Regex(pattern) }.onFailure { it.printStackTrace() }
    regexCache.put(pattern, result)
    return result.getOrNull()
}

fun String.replaceRegexes(
    assistant: Assistant?,
    scope: AssistantAffectScope,
    visual: Boolean = false
): String {
    if (assistant == null) return this
    if (assistant.regexes.isEmpty()) return this
    return assistant.regexes.fold(this) { acc, regex ->
        if (regex.enabled && regex.visualOnly == visual && regex.affectingScope.contains(scope)) {
            val compiled = compileRegexCached(regex.findRegex) ?: return@fold acc
            try {
                acc.replace(
                    regex = compiled,
                    replacement = regex.replaceString,
                )
            } catch (e: Exception) {
                e.printStackTrace()
                // 替换字符串可能引用不存在的分组，失败时返回原字符串
                acc
            }
        } else {
            acc
        }
    }
}

/** 对用户输入的文本应用助手作用于用户消息的正则替换 */
fun List<UIMessagePart>.replaceUserRegexes(assistant: Assistant): List<UIMessagePart> = map { part ->
    if (part is UIMessagePart.Text) {
        part.copy(text = part.text.replaceRegexes(assistant, AssistantAffectScope.USER, visual = false))
    } else {
        part
    }
}

/**
 * 注入位置
 */
@Serializable
enum class InjectionPosition {
    @SerialName("before_system_prompt")
    BEFORE_SYSTEM_PROMPT, // 系统提示词之前

    @SerialName("after_system_prompt")
    AFTER_SYSTEM_PROMPT, // 系统提示词之后（最常用）

    @SerialName("top_of_chat")
    TOP_OF_CHAT, // 对话最开头（第一条用户消息之前）

    @SerialName("bottom_of_chat")
    BOTTOM_OF_CHAT, // 最新消息之前（当前用户输入之前）

    @SerialName("at_depth")
    AT_DEPTH, // 在指定深度位置插入（从最新消息往前数）
}

/**
 * 提示词注入
 *
 * - ModeInjection: 基于模式开关的注入（如学习模式）
 * - RegexInjection: 基于正则匹配的注入（Lorebook）
 */
@Serializable
sealed class PromptInjection {
    abstract val id: Uuid
    abstract val name: String
    abstract val enabled: Boolean
    abstract val priority: Int
    abstract val position: InjectionPosition
    abstract val content: String
    abstract val injectDepth: Int // 当 position 为 AT_DEPTH 时使用，表示从最新消息往前数的位置
    abstract val role: MessageRole // 注入角色：USER 或 ASSISTANT

    /**
     * 模式注入 - 基于开关状态触发
     */
    @Serializable
    @SerialName("mode")
    data class ModeInjection(
        override val id: Uuid = Uuid.random(),
        override val name: String = "",
        override val enabled: Boolean = true,
        override val priority: Int = 0,
        override val position: InjectionPosition = InjectionPosition.AFTER_SYSTEM_PROMPT,
        override val content: String = "",
        override val injectDepth: Int = 4,
        override val role: MessageRole = MessageRole.USER,
    ) : PromptInjection()

    /**
     * 正则注入 - 基于内容匹配触发（世界书）
     */
    @Serializable
    @SerialName("regex")
    data class RegexInjection(
        override val id: Uuid = Uuid.random(),
        override val name: String = "",
        override val enabled: Boolean = true,
        override val priority: Int = 0,
        override val position: InjectionPosition = InjectionPosition.AFTER_SYSTEM_PROMPT,
        override val content: String = "",
        override val injectDepth: Int = 4,
        override val role: MessageRole = MessageRole.USER,
        val keywords: List<String> = emptyList(), // 主触发关键词
        val secondaryKeys: List<String> = emptyList(), // 副触发关键词
        val selective: Boolean = false, // 启用副关键词过滤
        val selectiveLogic: SelectiveLogic = SelectiveLogic.AND_ANY, // 副关键词逻辑
        val useRegex: Boolean = false, // 是否使用正则匹配
        val caseSensitive: Boolean = false, // 大小写敏感
        val matchWholeWords: Boolean = false, // 整词匹配
        val scanDepth: Int = 4, // 扫描最近N条消息
        val scanUserOnly: Boolean = true, // 仅扫描用户消息，防止 AI 自身回复误触发世界书
        val constantActive: Boolean = false, // 常驻激活（无需匹配）
        val probability: Int = 100, // 触发概率 0..100
        val useProbability: Boolean = false, // 是否启用概率过滤
        val sticky: Int = 0, // 激活后粘性持续轮数
        val cooldown: Int = 0, // 冷却轮数
        val delay: Int = 0, // 延迟生效轮数（历史非系统消息数不足则跳过）
    ) : PromptInjection()
}

@Serializable
enum class SelectiveLogic {
    @SerialName("and_any")
    AND_ANY,

    @SerialName("not_all")
    NOT_ALL,

    @SerialName("not_any")
    NOT_ANY,

    @SerialName("and_all")
    AND_ALL,
}

/**
 * Lorebook - 组织管理多个 RegexInjection
 */
@Serializable
data class Lorebook(
    val id: Uuid = Uuid.random(),
    val name: String = "",
    val description: String = "",
    val enabled: Boolean = true,
    val entries: List<PromptInjection.RegexInjection> = emptyList(),
)

private val regexKeyCache = SimpleCache.builder<String, Result<Regex>>()
    .expireAfterWrite(10, TimeUnit.MINUTES)
    .build()

private fun matchesEntryKey(
    context: String,
    key: String,
    useRegex: Boolean,
    caseSensitive: Boolean,
    matchWholeWords: Boolean,
): Boolean {
    if (key.isEmpty()) return false
    if (useRegex) {
        val normalized = normalizeWorldInfoRegex(key)
        val cacheKey = "${if (caseSensitive) "1" else "0"}:$normalized"
        val compiled = regexKeyCache.getIfPresent(cacheKey)?.getOrNull() ?: run {
            val options = if (caseSensitive) emptySet() else setOf(RegexOption.IGNORE_CASE)
            val res = runCatching { Regex(normalized, options) }
            regexKeyCache.put(cacheKey, res)
            res.getOrNull()
        } ?: return false
        return compiled.containsMatchIn(context)
    }
    if (matchWholeWords && key.all { it.isLetterOrDigit() || it == '_' || it == ' ' }) {
        val pattern = "\\b${Regex.escape(key)}\\b"
        val cacheKey = "w:${if (caseSensitive) "1" else "0"}:$pattern"
        val compiled = regexKeyCache.getIfPresent(cacheKey)?.getOrNull() ?: run {
            val options = if (caseSensitive) emptySet() else setOf(RegexOption.IGNORE_CASE)
            val res = runCatching { Regex(pattern, options) }
            regexKeyCache.put(cacheKey, res)
            res.getOrNull()
        } ?: return false
        return compiled.containsMatchIn(context)
    }
    return context.contains(key, ignoreCase = !caseSensitive)
}

private fun normalizeWorldInfoRegex(raw: String): String {
    if (!raw.startsWith("/") || raw.length < 2) return raw
    val lastSlash = raw.lastIndexOf('/')
    if (lastSlash <= 0) return raw
    val pattern = raw.substring(1, lastSlash)
    val flags = raw.substring(lastSlash + 1)
    if (flags.any { it !in "gimsuyd" }) return raw
    val inlineFlags = buildString {
        if ('i' in flags) append('i')
        if ('m' in flags) append('m')
        if ('s' in flags) append('s')
    }
    return if (inlineFlags.isNotEmpty()) "(?$inlineFlags)$pattern" else pattern
}

/**
 * 检查 RegexInjection 是否被触发
 *
 * @param context 要扫描的上下文文本
 * @return 是否触发
 */
fun PromptInjection.RegexInjection.isTriggered(
    context: String,
    rollProbability: Boolean = true,
): Boolean {
    if (!enabled) return false
    if (constantActive) return true
    if (keywords.isEmpty()) return false

    val primaryMatched = keywords.any { key ->
        matchesEntryKey(context, key, useRegex, caseSensitive, matchWholeWords)
    }
    if (!primaryMatched) return false

    if (selective && secondaryKeys.isNotEmpty()) {
        val secMatches = secondaryKeys.map { key ->
            matchesEntryKey(context, key, useRegex, caseSensitive, matchWholeWords)
        }
        val secondaryPassed = when (selectiveLogic) {
            SelectiveLogic.AND_ANY -> secMatches.any { it }
            SelectiveLogic.AND_ALL -> secMatches.all { it }
            SelectiveLogic.NOT_ALL -> !secMatches.all { it }
            SelectiveLogic.NOT_ANY -> secMatches.none { it }
        }
        if (!secondaryPassed) return false
    }

    if (rollProbability && useProbability && probability < 100) {
        if (kotlin.random.Random.nextInt(100) >= probability.coerceIn(0, 100)) return false
    }
    return true
}

/**
 * 从消息列表中提取用于匹配的上下文文本
 *
 * @param messages 消息列表
 * @param scanDepth 扫描深度（最近N条消息）
 * @param userOnly 为 true 时仅保留最近窗口内的用户消息，避免 AI 自身回复误触发
 * @return 拼接的文本内容
 */
fun extractContextForMatching(
    messages: List<UIMessage>,
    scanDepth: Int,
    userOnly: Boolean = false,
): String {
    return messages
        .takeLast(scanDepth)
        .let { slice -> if (userOnly) slice.filter { it.role == MessageRole.USER } else slice }
        .joinToString("\n") { it.toText() }
}

/**
 * 获取所有被触发的注入，按优先级排序
 *
 * @param injections 所有注入规则
 * @param context 上下文文本
 * @return 被触发的注入列表，按优先级降序排列
 */
fun getTriggeredInjections(
    injections: List<PromptInjection.RegexInjection>,
    context: String
): List<PromptInjection.RegexInjection> {
    return injections
        .filter { it.isTriggered(context) }
        .sortedByDescending { it.priority }
}
