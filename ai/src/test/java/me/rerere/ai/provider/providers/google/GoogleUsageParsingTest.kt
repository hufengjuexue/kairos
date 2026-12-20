package me.rerere.ai.provider.providers.google

import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import me.rerere.ai.core.TokenUsage
import me.rerere.ai.provider.stream.SseEvent
import me.rerere.ai.ui.StreamChunk
import me.rerere.ai.util.json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GoogleUsageParsingTest {

    @Test
    fun `all-zero usageMetadata returns null instead of fake zero usage`() {
        val decoder = GoogleStreamDecoder("resp-zero", "gemini-4-hydrogen")
        val result = decoder.accept(
            SseEvent(
                data = """
                    {
                      "candidates": [{"content": {"role": "model", "parts": [{"text": "hello"}]}}],
                      "usageMetadata": {
                        "promptTokenCount": 0,
                        "candidatesTokenCount": 0,
                        "thoughtsTokenCount": 0,
                        "cachedContentTokenCount": 0,
                        "totalTokenCount": 0
                      }
                    }
                """.trimIndent()
            )
        )

        assertTrue(result.chunks.none { it is StreamChunk.Usage })
    }

    @Test
    fun `supports wrapped response usageMetadata and snake_case fields`() {
        val wrapped = json.parseToJsonElement(
            """
                {
                  "response": {
                    "usageMetadata": {
                      "prompt_token_count": 1200,
                      "candidates_token_count": 300,
                      "thoughts_token_count": 150,
                      "cached_content_token_count": 800,
                      "total_token_count": 1650
                    }
                  }
                }
            """.trimIndent()
        ).jsonObject

        assertEquals(
            TokenUsage(
                promptTokens = 1200,
                completionTokens = 450,
                totalTokens = 1650,
                cachedTokens = 800,
            ),
            parseGoogleUsageMetadata(wrapped),
        )
    }

    @Test
    fun `preserves totalTokenCount when prompt and completion counts are zero`() {
        val root = json.parseToJsonElement(
            """
                {
                  "usageMetadata": {
                    "promptTokenCount": 0,
                    "candidatesTokenCount": 0,
                    "totalTokenCount": 987
                  }
                }
            """.trimIndent()
        ).jsonObject

        assertEquals(
            TokenUsage(promptTokens = 0, completionTokens = 0, totalTokens = 987, cachedTokens = 0),
            parseGoogleUsageMetadata(root),
        )
    }

    @Test
    fun `parseInteractionsUsage returns null for all-zero placeholder and preserves non-zero`() {
        val zero = buildJsonObject {
            put("total_input_tokens", 0)
            put("total_output_tokens", 0)
            put("total_thought_tokens", 0)
            put("total_cached_tokens", 0)
            put("total_tokens", 0)
        }
        assertNull(parseInteractionsUsage(zero))

        val totalOnly = buildJsonObject {
            put("total_tokens", 420)
        }
        assertEquals(
            TokenUsage(promptTokens = 0, completionTokens = 0, totalTokens = 420, cachedTokens = 0),
            parseInteractionsUsage(totalOnly),
        )
    }
}
