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

        val xmlClosed = "这是一段带完整结构化结尾标签的长回复内容，确认不会因为结尾是右尖括号被误判为断尾。</reply>"
        assertFalse(looksTruncatedMidSentence(xmlClosed))

        val colonEnded = "下面是一段用来引导后续列表或者代码模块的完整长句子，这里使用中文冒号自然收尾："
        assertFalse(looksTruncatedMidSentence(colonEnded))

        val semicolonEnded = "这是一段结构完整的中文排比或者阶段性陈述句，用来确认分号收尾不会被误判为中断；"
        assertFalse(looksTruncatedMidSentence(semicolonEnded))

        val unclosedCodeWithXml = "下面是尚未闭合的代码示例，即便末尾是闭合标签也仍然应该被识别成断尾：\n```xml\n<root></root>"
        assertTrue(looksTruncatedMidSentence(unclosedCodeWithXml))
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

    @Test
    fun `think-only text is treated as empty while ServerTool counts as visible output`() {
        val thinkOnlyLower = UIMessage(
            role = MessageRole.ASSISTANT,
            parts = listOf(UIMessagePart.Text("<think>先在脑子里推演一下剧情\n第二行思考</think>\n   ")),
            finishReason = "STOP",
        )
        assertFalse(thinkOnlyLower.hasVisibleAssistantOutput())
        assertEquals(MessageTruncationKind.EMPTY, thinkOnlyLower.truncationKind())

        val thinkOnlyUpper = UIMessage(
            role = MessageRole.ASSISTANT,
            parts = listOf(UIMessagePart.Text("<THINK>ONLY THOUGHT</THINK>")),
            finishReason = "STOP",
        )
        assertFalse(thinkOnlyUpper.hasVisibleAssistantOutput())
        assertEquals(MessageTruncationKind.EMPTY, thinkOnlyUpper.truncationKind())

        val thinkWithBody = UIMessage(
            role = MessageRole.ASSISTANT,
            parts = listOf(UIMessagePart.Text("<think>思考一下</think>\n真正的正文回复。")),
            finishReason = "STOP",
        )
        assertTrue(thinkWithBody.hasVisibleAssistantOutput())
        assertEquals(MessageTruncationKind.NONE, thinkWithBody.truncationKind())

        val serverToolOnly = UIMessage(
            role = MessageRole.ASSISTANT,
            parts = listOf(
                UIMessagePart.ServerTool(
                    toolCallId = "srv-1",
                    toolName = "google_search",
                    status = ServerToolStatus.COMPLETED,
                )
            ),
            finishReason = "STOP",
        )
        assertTrue(serverToolOnly.hasVisibleAssistantOutput())
        assertEquals(MessageTruncationKind.NONE, serverToolOnly.truncationKind())
    }

    @Test
    fun `mergeContinuation preserves original truncation finishReason when continuation returns empty STOP`() {
        val base = UIMessage(
            role = MessageRole.ASSISTANT,
            parts = listOf(UIMessagePart.Text("她推开门，正要开口")),
            finishReason = "MAX_TOKENS",
        )
        val emptyDelta = UIMessage(
            role = MessageRole.ASSISTANT,
            parts = listOf(UIMessagePart.Text("<think>想续写但卡住了</think>")),
            finishReason = "STOP",
        )

        val merged = base.mergeContinuation(emptyDelta)
        assertEquals("MAX_TOKENS", merged.finishReason)
    }
}
