package me.rerere.rikkahub.ui.components.message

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
}
