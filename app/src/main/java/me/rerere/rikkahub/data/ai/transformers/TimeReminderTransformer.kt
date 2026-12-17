package me.rerere.rikkahub.data.ai.transformers

import kotlinx.datetime.TimeZone
import kotlinx.datetime.toInstant
import me.rerere.ai.core.MessageRole
import me.rerere.ai.ui.UIMessage
import me.rerere.ai.ui.UIMessagePart
import me.rerere.rikkahub.data.datastore.GlobalTimelineMode
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale
import kotlin.time.Instant
import kotlin.time.toJavaInstant

/**
 * 静默固化时间线转换器（100% 保护 Prompt Cache、消除聚光灯效应）。
 *
 * 将基于每条用户消息不可变 [UIMessage.createdAt] 生成的极简元数据时间戳（如 `[2026-12-15 周二 20:13]`）
 * 直接轻贴在该用户消息文本头部，不另起独立消息、不打断 USER/ASSISTANT 交替、也不修改 ASSISTANT 消息（防 AI 学舌）：
 * - `intervalMinutes <= 0`：每条用户消息都固化时间戳（像聊天软件原生时间线，均匀无聚光灯）；
 * - `intervalMinutes > 0`：满足「首条用户消息 / 距上次锚点累计满间隔 / 距上条消息停顿超间隔 / 跨自然日」任一条件即附带时间戳。
 */
object TimeReminderTransformer : InputMessageTransformer {
    override suspend fun transform(
        ctx: TransformerContext,
        messages: List<UIMessage>,
    ): List<UIMessage> {
        if (ctx.isWorkspaceChat) return messages
        val chronos = ctx.settings.chronosSetting
        return when (chronos.globalTimelineMode) {
            GlobalTimelineMode.DISABLED -> messages
            GlobalTimelineMode.EVERY_MESSAGE -> applyTimeReminder(messages, intervalMinutes = 0)
            GlobalTimelineMode.INTERVAL -> applyTimeReminder(
                messages,
                intervalMinutes = chronos.globalTimelineIntervalMinutes.coerceAtLeast(1),
            )
            GlobalTimelineMode.FOLLOW_CHARACTER -> {
                if (!ctx.assistant.enableTimeReminder) messages
                else applyTimeReminder(messages, ctx.assistant.timeReminderIntervalMinutes)
            }
        }
    }
}

private val DATE_TIME_MINUTE_FORMATTER: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")
private const val PER_MESSAGE_GAP_HINT_SECONDS = 3600L

internal fun applyTimeReminder(
    messages: List<UIMessage>,
    intervalMinutes: Int = 60,
): List<UIMessage> {
    if (messages.isEmpty()) return messages
    val perMessageMode = intervalMinutes <= 0
    val thresholdSeconds = if (perMessageMode) 0L else intervalMinutes.toLong() * 60L
    val tz = TimeZone.currentSystemDefault()
    val zoneId = ZoneId.systemDefault()

    var lastAnchorInstant: Instant? = null
    var lastAnchorDate: LocalDate? = null
    var prevRealInstant: Instant? = null

    return messages.map { current ->
        if (current.isContextCheckpoint || current.isNoticeOnly) {
            return@map current
        }
        if (current.role != MessageRole.USER || current.isSynthetic) {
            if (!current.isSynthetic && (current.role == MessageRole.USER || current.role == MessageRole.ASSISTANT)) {
                prevRealInstant = current.createdAt.toInstant(tz)
            }
            return@map current
        }

        val currInstant = current.createdAt.toInstant(tz)
        val currDate = currInstant.toJavaInstant().atZone(zoneId).toLocalDate()
        val gapSincePrev = prevRealInstant?.let { (currInstant - it).inWholeSeconds }
        val elapsedSinceAnchor = lastAnchorInstant?.let { (currInstant - it).inWholeSeconds }
        val crossedDay = lastAnchorDate != null && currDate != lastAnchorDate

        val shouldStamp = when {
            perMessageMode -> true
            lastAnchorInstant == null -> true
            crossedDay -> true
            gapSincePrev != null && gapSincePrev > thresholdSeconds -> true
            elapsedSinceAnchor != null && elapsedSinceAnchor >= thresholdSeconds -> true
            else -> false
        }

        prevRealInstant = currInstant
        if (!shouldStamp) return@map current

        lastAnchorInstant = currInstant
        lastAnchorDate = currDate

        val gapHintSeconds = when {
            gapSincePrev == null -> null
            perMessageMode && gapSincePrev >= PER_MESSAGE_GAP_HINT_SECONDS -> gapSincePrev
            !perMessageMode && gapSincePrev > thresholdSeconds -> gapSincePrev
            else -> null
        }

        current.withInlineTimestamp(buildTimestampHeader(currInstant, gapHintSeconds, zoneId))
    }
}

private fun UIMessage.withInlineTimestamp(header: String): UIMessage {
    val firstTextIndex = parts.indexOfFirst { it is UIMessagePart.Text }
    if (firstTextIndex < 0) {
        return copy(parts = listOf(UIMessagePart.Text(header)) + parts)
    }
    val updatedParts = parts.toMutableList()
    val original = updatedParts[firstTextIndex] as UIMessagePart.Text
    val prefixedText = if (original.text.isEmpty()) header else "$header\n${original.text}"
    updatedParts[firstTextIndex] = original.copy(text = prefixedText)
    return copy(parts = updatedParts)
}

private fun buildTimestampHeader(
    instant: Instant,
    gapSeconds: Long?,
    zoneId: ZoneId,
): String {
    val zoned = instant.toJavaInstant().atZone(zoneId)
    val dayOfWeek = zoned.dayOfWeek.getDisplayName(TextStyle.SHORT, Locale.getDefault())
    val timeStr = zoned.format(DATE_TIME_MINUTE_FORMATTER)
    return if (gapSeconds != null && gapSeconds > 0L) {
        "[$timeStr $dayOfWeek · +${formatGap(gapSeconds)}]"
    } else {
        "[$timeStr $dayOfWeek]"
    }
}

private fun formatGap(seconds: Long): String = when {
    seconds < 3600L -> "${(seconds / 60L).coerceAtLeast(1L)}m"
    seconds < 86400L -> "${seconds / 3600L}h"
    else -> "${seconds / 86400L}d"
}
