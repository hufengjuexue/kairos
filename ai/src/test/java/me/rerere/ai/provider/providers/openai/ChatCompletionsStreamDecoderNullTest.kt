package me.rerere.ai.provider.providers.openai

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import me.rerere.ai.provider.stream.SseEvent
import me.rerere.ai.ui.StreamChunk
import me.rerere.ai.ui.StreamChunkHandler
import me.rerere.ai.ui.UIMessage
import me.rerere.ai.ui.UIMessageAnnotation
import me.rerere.ai.ui.UIMessagePart
import me.rerere.ai.util.KeyRoulette
import me.rerere.ai.util.json
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ChatCompletionsStreamDecoderNullTest {
    @Test
    fun `explicit null fields from compatible relays do not break decoding`() {
        val decoder = ChatCompletionsStreamDecoder()
        val lines = listOf(
            """{"id":"r1","choices":[{"index":0,"delta":{"content":null,"reasoning_content":"We"},"finish_reason":null}],"usage":null}""",
            "null",
            """{"id":"r1","choices":[{"index":0,"delta":{"content":null,"reasoning_content":" need","reasoning_details":[null]},"finish_reason":null}],"usage":null}""",
            """{"id":"r1","choices":[{"index":0,"delta":{"content":"Hi","annotations":[null,{"type":"url_citation","url_citation":null}]},"finish_reason":null}],"usage":null}""",
        )
        val chunks = lines.flatMap { decoder.accept(SseEvent(data = it)).chunks }

        assertEquals(
            "We need",
            chunks.filterIsInstance<StreamChunk.ReasoningDelta>().joinToString("") { it.text },
        )
        assertEquals("Hi", chunks.filterIsInstance<StreamChunk.TextDelta>().joinToString("") { it.text })
        assertEquals(1, chunks.filterIsInstance<StreamChunk.Annotations>().single().annotations.size)
    }

    @Test
    fun `unknown annotation types are skipped in both streaming and non-streaming parsing`() {
        val decoder = ChatCompletionsStreamDecoder()
        val line = """{"id":"r2","choices":[{"index":0,"delta":{"content":"ok","annotations":[{"type":"file_citation","file_citation":{"file_id":"f1"}},{"type":"url_citation","url_citation":{"title":"Docs","url":"https://example.com"}}]}}]}"""
        val chunks = decoder.accept(SseEvent(data = line)).chunks

        val annotations = chunks.filterIsInstance<StreamChunk.Annotations>().single().annotations
        assertEquals(listOf(UIMessageAnnotation.UrlCitation("Docs", "https://example.com")), annotations)

        val api = ChatCompletionsAPI(OkHttpClient(), KeyRoulette.default())
        val parseAnnotations = ChatCompletionsAPI::class.java.getDeclaredMethod("parseAnnotations", JsonArray::class.java)
        parseAnnotations.isAccessible = true
        val array = json.parseToJsonElement(
            """[{"type":"file_citation","file_citation":{"file_id":"f1"}},{"type":"url_citation","url_citation":{"title":"Docs","url":"https://example.com"}}]"""
        ).jsonArray
        @Suppress("UNCHECKED_CAST")
        val nonStreamAnnotations = parseAnnotations.invoke(api, array) as List<UIMessageAnnotation>
        assertEquals(listOf(UIMessageAnnotation.UrlCitation("Docs", "https://example.com")), nonStreamAnnotations)
    }

    @Test
    fun `image data uri extracts real mime type and base64 payload`() {
        val decoder = ChatCompletionsStreamDecoder()
        val handler = StreamChunkHandler()
        val line = """{"id":"r3","choices":[{"index":0,"delta":{"images":[{"type":"image_url","image_url":{"url":"data:image/webp;base64,UklGRh4="}}]}}]}"""

        val chunks = decoder.accept(SseEvent(data = line)).chunks + decoder.onClosed()
        val imageStart = chunks.filterIsInstance<StreamChunk.ImageStart>().single()
        val imageDelta = chunks.filterIsInstance<StreamChunk.ImageDelta>().single()

        assertEquals("image/webp", imageStart.mimeType)
        assertEquals("UklGRh4=", imageDelta.data)

        val messages = chunks.fold(listOf(UIMessage.user("draw"))) { acc, chunk -> handler.handle(acc, chunk) }
        val imagePart = messages.last().parts.filterIsInstance<UIMessagePart.Image>().single()
        assertEquals("data:image/webp;base64,UklGRh4=", imagePart.url)
    }

    @Test
    fun `enableProxyFix flushes buffered text prefix before switching to tool call`() {
        val decoder = ChatCompletionsStreamDecoder(enableProxyFix = true)
        val lines = listOf(
            """{"id":"r4","choices":[{"index":0,"delta":{"content":"Re"}}]}""",
            """{"id":"r4","choices":[{"index":0,"delta":{"tool_calls":[{"index":0,"id":"call_1","type":"function","function":{"name":"lookup","arguments":"{}"}}]}}]}""",
            """{"id":"r4","choices":[{"index":0,"delta":{"content":"done"}}]}""",
        )

        val chunks = lines.flatMap { decoder.accept(SseEvent(data = it)).chunks } + decoder.onClosed()
        val firstTextDeltaIdx = chunks.indexOfFirst { it is StreamChunk.TextDelta && it.text == "Re" }
        val firstTextEndIdx = chunks.indexOfFirst { it is StreamChunk.TextEnd }
        val toolStartIdx = chunks.indexOfFirst { it is StreamChunk.ToolCallStart }
        val secondTextDeltaIdx = chunks.indexOfLast { it is StreamChunk.TextDelta && it.text == "done" }

        assertTrue("Expected holdback text 'Re' before ToolCallStart", firstTextDeltaIdx in 0 until firstTextEndIdx)
        assertTrue("Expected TextEnd before ToolCallStart", firstTextEndIdx in 0 until toolStartIdx)
        assertTrue("Expected later text after ToolCallStart", secondTextDeltaIdx > toolStartIdx)
    }

    @Test
    fun `enableProxyFix still strips leading response tag when reasoning arrives first`() {
        val decoder = ChatCompletionsStreamDecoder(enableProxyFix = true)
        val lines = listOf(
            """{"id":"r5","choices":[{"index":0,"delta":{"reasoning_content":"plan"}}]}""",
            """{"id":"r5","choices":[{"index":0,"delta":{"content":"response"}}]}""",
            """{"id":"r5","choices":[{"index":0,"delta":{"content":": 你好"}}]}""",
        )

        val chunks = lines.flatMap { decoder.accept(SseEvent(data = it)).chunks } + decoder.onClosed()
        assertEquals(
            "你好",
            chunks.filterIsInstance<StreamChunk.TextDelta>().joinToString("") { it.text },
        )
    }

    @Test
    fun `reasoning alias fallback prefers non-blank content and preserves newline deltas`() {
        val decoder = ChatCompletionsStreamDecoder()
        val lines = listOf(
            """{"id":"r6","choices":[{"index":0,"delta":{"reasoning_content":"","reasoning":"Plan A"}}]}""",
            """{"id":"r6","choices":[{"index":0,"delta":{"reasoning_content":"\n","reasoning":"","reasoningContent":""}}]}""",
            """{"id":"r6","choices":[{"index":0,"delta":{"reasoning_content":"\n","reasoning":" ","reasoningContent":"Plan B"}}]}""",
            """{"id":"r6","choices":[{"index":0,"delta":{"content":"Reply"}}]}""",
        )

        val chunks = lines.flatMap { decoder.accept(SseEvent(data = it)).chunks } + decoder.onClosed()
        assertEquals(
            "Plan A\nPlan B",
            chunks.filterIsInstance<StreamChunk.ReasoningDelta>().joinToString("") { it.text },
        )
        assertEquals(
            "Reply",
            chunks.filterIsInstance<StreamChunk.TextDelta>().joinToString("") { it.text },
        )
    }

    @Test
    fun `done without a finish reason is a normal end but a closed connection is not`() {
        val line =
            SseEvent(data = """{"id":"r1","choices":[{"index":0,"delta":{"content":"Hi"},"finish_reason":null}]}""")

        val done = ChatCompletionsStreamDecoder().run {
            accept(line)
            accept(SseEvent(data = "[DONE]")).chunks
        }
        val closed = ChatCompletionsStreamDecoder().run {
            accept(line)
            onClosed()
        }

        assertEquals("stop", (done.last() as StreamChunk.Finish).finishReason)
        assertEquals(null, (closed.last() as StreamChunk.Finish).finishReason)
    }

    @Test
    fun `reasoning_details ignores null overwriting accumulated text`() {
        val decoder = ChatCompletionsStreamDecoder()
        val lines = listOf(
            """{"id":"r7","choices":[{"index":0,"delta":{"reasoning_details":[{"index":0,"type":"reasoning.text","text":"Step 1"}]}}]}""",
            """{"id":"r7","choices":[{"index":0,"delta":{"reasoning_details":[{"index":0,"type":"reasoning.text","text":null,"signature":"sig-1"}]}}]}""",
        )

        val chunks = lines.flatMap { decoder.accept(SseEvent(data = it)).chunks } + decoder.onClosed()
        val lastReasoning = chunks.filterIsInstance<StreamChunk.ReasoningDelta>().last()
        val detail = lastReasoning.metadata!!["openrouter_reasoning_details"]!!.jsonArray.single().jsonObject
        assertEquals("Step 1", detail["text"]!!.jsonPrimitive.content)
        assertEquals("sig-1", detail["signature"]!!.jsonPrimitive.content)
    }
}
