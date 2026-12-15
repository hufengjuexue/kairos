package me.rerere.rikkahub.ui.components.message

import me.rerere.ai.core.MessageRole
import me.rerere.ai.core.TokenUsage
import me.rerere.ai.ui.UIMessage
import me.rerere.ai.ui.UIMessagePart
import me.rerere.rikkahub.data.model.MessageNode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ChatMessageNerdLineTest {

    @Test
    fun `normal streaming excludes TTFT so TPS is not artificially slowed`() {
        // 5s TTFT + 10s streaming for 500 completion tokens -> pure streaming TPS should be 50.0, not 33.3
        val metrics = computeEffectiveTps(
            completionTokens = 500,
            generationTimeMs = 10_000L,
            ttftMs = 5_000L,
            wallDurationMs = 15_500L,
        )

        assertNotNull(metrics)
        assertEquals(TpsMode.STREAMING, metrics!!.mode)
        assertEquals(50.0f, metrics.tps, 0.1f)
    }

    @Test
    fun `server burst delivery falls back to total request time instead of showing tens of thousands TPS`() {
        // Server thought for 14.9s then flushed 3000 tokens in 100ms -> should not show 30,000 tok/s
        val metrics = computeEffectiveTps(
            completionTokens = 3000,
            generationTimeMs = 100L,
            ttftMs = 14_900L,
            wallDurationMs = 15_000L,
        )

        assertNotNull(metrics)
        assertEquals(TpsMode.BURST_TOTAL, metrics!!.mode)
        assertEquals(200.0f, metrics.tps, 0.5f)
        assertTrue(metrics.tps < 1000f)
    }

    @Test
    fun `legacy message without generationTimeMs falls back to wall clock`() {
        val metrics = computeEffectiveTps(
            completionTokens = 600,
            generationTimeMs = null,
            ttftMs = null,
            wallDurationMs = 12_000L,
        )

        assertNotNull(metrics)
        assertEquals(TpsMode.WALL_CLOCK, metrics!!.mode)
        assertEquals(50.0f, metrics.tps, 0.1f)
    }

    @Test
    fun `zero completion tokens returns null`() {
        assertNull(
            computeEffectiveTps(
                completionTokens = 0,
                generationTimeMs = 1000L,
                ttftMs = 500L,
                wallDurationMs = 1500L,
            )
        )
    }

    @Test
    fun `conversation token usage aggregates all replies including regenerated branches and falls back when totalTokens is zero`() {
        val userNode = MessageNode.of(
            UIMessage(role = MessageRole.USER, parts = listOf(UIMessagePart.Text("hi")))
        )
        val assistantMultiBranchNode = MessageNode(
            messages = listOf(
                UIMessage(
                    role = MessageRole.ASSISTANT,
                    parts = listOf(UIMessagePart.Text("first draft")),
                    usage = TokenUsage(promptTokens = 10_000, completionTokens = 200, cachedTokens = 4_000, totalTokens = 10_200),
                    stepCount = 1,
                ),
                UIMessage(
                    role = MessageRole.ASSISTANT,
                    parts = listOf(UIMessagePart.Text("regenerated")),
                    usage = TokenUsage(promptTokens = 12_000, completionTokens = 300, cachedTokens = 9_000, totalTokens = 0),
                    stepCount = 3,
                ),
            ),
            selectIndex = 1,
        )

        val summary = computeConversationTokenUsage(listOf(userNode, assistantMultiBranchNode))

        assertNotNull(summary)
        assertEquals(22_000L, summary!!.promptTokens)
        assertEquals(13_000L, summary.cachedTokens)
        assertEquals(500L, summary.completionTokens)
        assertEquals(22_500L, summary.totalTokens)
        assertEquals(2, summary.replyCount)
        assertEquals(4, summary.totalSteps)
    }

    @Test
    fun `conversation token usage returns null when no messages have usage`() {
        val userNode = MessageNode.of(
            UIMessage(role = MessageRole.USER, parts = listOf(UIMessagePart.Text("hello")))
        )
        assertNull(computeConversationTokenUsage(listOf(userNode)))
    }

    @Test
    fun `formatCompactOrExact preserves exact below one million and compacts millions`() {
        assertTrue(96_659L.formatCompactOrExact().contains("96"))
        assertEquals("1.25M", 1_250_000L.formatCompactOrExact())
        assertEquals("2.50B", 2_500_000_000L.formatCompactOrExact())
    }
}
