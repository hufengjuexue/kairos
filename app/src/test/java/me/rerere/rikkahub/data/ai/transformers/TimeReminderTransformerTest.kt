package me.rerere.rikkahub.data.ai.transformers

import kotlinx.datetime.LocalDateTime
import me.rerere.ai.core.MessageRole
import me.rerere.ai.ui.UIMessage
import me.rerere.ai.ui.UIMessagePart
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TimeReminderTransformerTest {

    private fun userMessage(text: String, createdAt: LocalDateTime) = UIMessage(
        role = MessageRole.USER,
        parts = listOf(UIMessagePart.Text(text)),
        createdAt = createdAt,
    )

    private fun assistantMessage(text: String, createdAt: LocalDateTime) = UIMessage(
        role = MessageRole.ASSISTANT,
        parts = listOf(UIMessagePart.Text(text)),
        createdAt = createdAt,
    )

    private fun getMessageText(msg: UIMessage): String =
        msg.parts.filterIsInstance<UIMessagePart.Text>().joinToString("") { it.text }

    @Test
    fun `single message stamps inline timestamp without adding extra message`() {
        val messages = listOf(userMessage("Hello", LocalDateTime(2026, 2, 22, 10, 0, 0)))
        val result = applyTimeReminder(messages)
        assertEquals(1, result.size)
        val text = getMessageText(result[0])
        assertTrue(text.startsWith("[2026-02-22 10:00 "))
        assertTrue(text.endsWith("\nHello"))
        assertFalse(text.contains("+"))
    }

    @Test
    fun `per-message mode stamps every user message and never touches assistant replies`() {
        val messages = listOf(
            userMessage("第一句", LocalDateTime(2026, 2, 22, 20, 0, 0)),
            assistantMessage("回复一", LocalDateTime(2026, 2, 22, 20, 1, 0)),
            userMessage("第二句", LocalDateTime(2026, 2, 22, 20, 3, 0)),
            assistantMessage("回复二", LocalDateTime(2026, 2, 22, 20, 4, 0)),
            userMessage("隔了两小时", LocalDateTime(2026, 2, 22, 22, 10, 0)),
        )
        val result = applyTimeReminder(messages, intervalMinutes = 0)
        assertEquals(5, result.size)
        assertTrue(getMessageText(result[0]).startsWith("[2026-02-22 20:00 "))
        assertEquals("回复一", getMessageText(result[1]))
        assertTrue(getMessageText(result[2]).startsWith("[2026-02-22 20:03 "))
        assertFalse(getMessageText(result[2]).contains("+"))
        assertEquals("回复二", getMessageText(result[3]))
        assertTrue(getMessageText(result[4]).contains("+2h]"))
    }

    @Test
    fun `continuous chatting past elapsed interval still stamps periodic anchor`() {
        // 每 20 分钟聊一句，单次停顿从未超过 60 分钟，但累计到第 4 句已过 60 分钟 -> 必须补打时间锚点
        val messages = listOf(
            userMessage("M1", LocalDateTime(2026, 2, 22, 21, 0, 0)),
            assistantMessage("A1", LocalDateTime(2026, 2, 22, 21, 1, 0)),
            userMessage("M2", LocalDateTime(2026, 2, 22, 21, 20, 0)),
            assistantMessage("A2", LocalDateTime(2026, 2, 22, 21, 21, 0)),
            userMessage("M3", LocalDateTime(2026, 2, 22, 21, 40, 0)),
            assistantMessage("A3", LocalDateTime(2026, 2, 22, 21, 41, 0)),
            userMessage("M4", LocalDateTime(2026, 2, 22, 22, 0, 0)),
        )
        val result = applyTimeReminder(messages, intervalMinutes = 60)
        assertEquals(7, result.size)
        assertTrue(getMessageText(result[0]).startsWith("[2026-02-22 21:00 "))
        assertEquals("M2", getMessageText(result[2]))
        assertEquals("M3", getMessageText(result[4]))
        assertTrue(getMessageText(result[6]).startsWith("[2026-02-22 22:00 "))
        assertFalse(getMessageText(result[6]).contains("+"))
    }

    @Test
    fun `crossing midnight always stamps new date even for short gap`() {
        val messages = listOf(
            userMessage("快零点了", LocalDateTime(2026, 2, 22, 23, 55, 0)),
            assistantMessage("嗯", LocalDateTime(2026, 2, 22, 23, 56, 0)),
            userMessage("跨天了", LocalDateTime(2026, 2, 23, 0, 2, 0)),
        )
        val result = applyTimeReminder(messages, intervalMinutes = 60)
        assertEquals(3, result.size)
        assertTrue(getMessageText(result[0]).startsWith("[2026-02-22 23:55 "))
        assertTrue(getMessageText(result[2]).startsWith("[2026-02-23 00:02 "))
    }

    @Test
    fun `gap larger than interval formats minutes hours and days`() {
        val minResult = applyTimeReminder(
            listOf(
                userMessage("A", LocalDateTime(2026, 2, 22, 10, 0, 0)),
                userMessage("B", LocalDateTime(2026, 2, 22, 10, 30, 0)),
            ),
            intervalMinutes = 15,
        )
        assertTrue(getMessageText(minResult[1]).contains("+30m]"))

        val hourResult = applyTimeReminder(
            listOf(
                userMessage("A", LocalDateTime(2026, 2, 22, 10, 0, 0)),
                userMessage("B", LocalDateTime(2026, 2, 22, 12, 0, 0)),
            ),
            intervalMinutes = 60,
        )
        assertTrue(getMessageText(hourResult[1]).contains("+2h]"))

        val dayResult = applyTimeReminder(
            listOf(
                userMessage("A", LocalDateTime(2026, 2, 20, 10, 0, 0)),
                userMessage("B", LocalDateTime(2026, 2, 22, 10, 0, 0)),
            ),
            intervalMinutes = 60,
        )
        assertTrue(getMessageText(dayResult[1]).contains("+2d]"))
    }

    @Test
    fun `large interval should not overflow or stamp prematurely`() {
        val messages = listOf(
            userMessage("Hello", LocalDateTime(2026, 2, 22, 10, 0, 0)),
            userMessage("World", LocalDateTime(2026, 2, 22, 12, 0, 0)),
        )
        assertEquals("World", getMessageText(applyTimeReminder(messages, intervalMinutes = 180)[1]))
        assertEquals("World", getMessageText(applyTimeReminder(messages, intervalMinutes = Int.MAX_VALUE)[1]))
    }

    @Test
    fun `empty messages should return empty`() {
        assertEquals(0, applyTimeReminder(emptyList()).size)
    }
}
