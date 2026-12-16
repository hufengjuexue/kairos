package me.rerere.ai.ui

import me.rerere.ai.core.MessageRole
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.time.Clock

class TruncationTest {
    @Test
    fun `classifyFinishReason categorizes length, interrupted, safety and normal stops`() {
        assertEquals(MessageTruncationKind.LENGTH, classifyFinishReason("MAX_TOKENS"))
        assertEquals(MessageTruncationKind.LENGTH, classifyFinishReason("length"))
        assertEquals(MessageTruncationKind.LENGTH, classifyFinishReason("max_tokens"))
        assertEquals(MessageTruncationKind.LENGTH, classifyFinishReason("incomplete:max_output_tokens"))

        assertEquals(MessageTruncationKind.INTERRUPTED, classifyFinishReason(FINISH_REASON_INTERRUPTED))
        assertEquals(MessageTruncationKind.INTERRUPTED, classifyFinishReason(FINISH_REASON_STALLED))
        assertEquals(MessageTruncationKind.INTERRUPTED, classifyFinishReason(FINISH_REASON_SILENT_EOF))

        assertEquals(MessageTruncationKind.SAFETY, classifyFinishReason("SAFETY"))
        assertEquals(MessageTruncationKind.SAFETY, classifyFinishReason("PROHIBITED_CONTENT"))
        assertEquals(MessageTruncationKind.SAFETY, classifyFinishReason("content_filter"))

        assertEquals(MessageTruncationKind.EMPTY, classifyFinishReason(FINISH_REASON_EMPTY_RESPONSE))
        assertEquals(MessageTruncationKind.EMPTY, classifyFinishReason("OTHER"))
        assertEquals(MessageTruncationKind.EMPTY, UIMessage.assistant("").truncationKind())
        assertEquals(
            MessageTruncationKind.EMPTY,
            UIMessage(
                role = MessageRole.ASSISTANT,
                parts = listOf(UIMessagePart.Reasoning("思考了一堆但正文被吞")),
                finishReason = "STOP",
            ).truncationKind(),
        )

        assertEquals(MessageTruncationKind.NONE, classifyFinishReason("STOP"))
        assertEquals(MessageTruncationKind.NONE, classifyFinishReason("end_turn"))
        assertEquals(MessageTruncationKind.NONE, classifyFinishReason(null))

        assertTrue(isAutoContinuableTruncation("MAX_TOKENS"))
        assertTrue(isAutoContinuableTruncation(FINISH_REASON_INTERRUPTED))
        assertFalse(isAutoContinuableTruncation("SAFETY"))
        assertFalse(isAutoContinuableTruncation(FINISH_REASON_EMPTY_RESPONSE))
        assertFalse(isAutoContinuableTruncation("STOP"))
    }

    @Test
    fun `mergeContinuedText trims duplicated suffix-prefix overlap seamlessly`() {
        assertEquals(
            "她推开门，走进了漆黑的走廊。",
            mergeContinuedText("她推开门，走进了", "走进了漆黑的走廊。"),
        )
        assertEquals(
            "她推开门，走进了漆黑的走廊。",
            mergeContinuedText("她推开门，走进了", "\n...走进了漆黑的走廊。"),
        )
        assertEquals(
            "她推开门，走进了漆黑的走廊。",
            mergeContinuedText("她推开门，走进了", "……走进了漆黑的走廊。"),
        )
        assertEquals(
            "她推开门，走进了漆黑的走廊。",
            mergeContinuedText("她推开门，走进了", "漆黑的走廊。"),
        )
        // 纯复读时返回原文，不重复拼接
        assertEquals(
            "她推开门，走进了走廊",
            mergeContinuedText("她推开门，走进了走廊", "走进了走廊"),
        )
    }

    @Test
    fun `looksTruncatedMidSentence detects unclosed fences and mid-clause cutoffs`() {
        val complete = "这是一个完整结束的长句子，用来确认正常句末标点不会被误判为截断。".repeat(2)
        assertFalse(looksTruncatedMidSentence(complete))

        val midClause = "她推开厚重的铁门，走廊尽头的灯光忽明忽暗，就在她准备开口说话的瞬".repeat(2)
        assertTrue(looksTruncatedMidSentence(midClause))

        val unclosedCode = "下面是完整实现代码示例：\n```kotlin\nfun demo() {\n    println(\"hello world\")\n}"
        assertTrue(looksTruncatedMidSentence(unclosedCode))
    }

    @Test
    fun `mergeContinuation keeps prose unbroken and merges reasoning blocks`() {
        val now = Clock.System.now()
        val base = UIMessage(
            role = MessageRole.ASSISTANT,
            parts = listOf(
                UIMessagePart.Reasoning("第一步思考", createdAt = now, finishedAt = now),
                UIMessagePart.Text("她推开门，走进了"),
            ),
            finishReason = "MAX_TOKENS",
        )
        val delta = UIMessage(
            role = MessageRole.ASSISTANT,
            parts = listOf(
                UIMessagePart.Reasoning("续写思考", createdAt = now, finishedAt = now),
                UIMessagePart.Text("走进了漆黑的走廊。"),
            ),
            finishReason = "STOP",
        )

        val merged = base.mergeContinuation(delta)
        assertEquals(2, merged.parts.size)
        val reasoning = merged.parts[0] as UIMessagePart.Reasoning
        val text = merged.parts[1] as UIMessagePart.Text
        assertTrue(reasoning.reasoning.contains("第一步思考"))
        assertTrue(reasoning.reasoning.contains("续写思考"))
        assertEquals("她推开门，走进了漆黑的走廊。", text.text)
        assertEquals("STOP", merged.finishReason)
    }
}
