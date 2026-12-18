package me.rerere.rikkahub.data.ai

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import me.rerere.ai.util.stringSafe
import me.rerere.common.android.LogEntry
import me.rerere.common.android.Logging
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import kotlin.uuid.Uuid

class RequestLoggingInterceptorTest {

    @Before
    fun setUp() {
        Logging.clear()
        Logging.setRequestLoggingEnabled(false)
    }

    @After
    fun tearDown() {
        Logging.clear()
        Logging.setRequestLoggingEnabled(false)
    }

    @Test
    fun `sse capture extracts OpenAI and DeepSeek usage including reasoning_tokens across chunk splits`() {
        val sse = buildString {
            appendLine("data: {\"id\":\"1\",\"choices\":[{\"delta\":{\"reasoning_content\":\"thinking\"}}],\"usage\":null}")
            appendLine()
            appendLine("data: {\"id\":\"1\",\"choices\":[{\"delta\":{\"content\":\"你好世界\"}}]}")
            appendLine()
            appendLine(
                "data: {\"id\":\"1\",\"choices\":[],\"usage\":{\"prompt_tokens\":29300,\"completion_tokens\":446," +
                    "\"total_tokens\":29746,\"prompt_tokens_details\":{\"cached_tokens\":24600}," +
                    "\"completion_tokens_details\":{\"reasoning_tokens\":310}}}"
            )
            appendLine()
            appendLine("data: [DONE]")
        }
        val rawBytes = sse.toByteArray(Charsets.UTF_8)
        val capture = ResponseLogCapture(isEventStream = true)
        // 故意按 7 字节碎片切分，验证跨包 UTF-8 汉字和跨包 JSON 行均不损坏
        var pos = 0
        while (pos < rawBytes.size) {
            val len = minOf(7, rawBytes.size - pos)
            capture.append(rawBytes, pos, len)
            pos += len
        }

        val result = capture.finish()
        assertNotNull(result.usageJson)
        val parsed = Json.parseToJsonElement(result.usageJson!!).jsonObject
        assertEquals(29300, parsed["prompt_tokens"]!!.jsonPrimitive.int)
        assertEquals(446, parsed["completion_tokens"]!!.jsonPrimitive.int)
        assertEquals(
            310,
            parsed["completion_tokens_details"]!!.jsonObject["reasoning_tokens"]!!.jsonPrimitive.int,
        )
        assertTrue(result.bodyPreview!!.contains("你好世界"))
    }

    @Test
    fun `sse capture extracts Gemini usageMetadata including thoughtsTokenCount and response usageMetadata`() {
        val sse = buildString {
            appendLine("data: {\"candidates\":[{\"content\":{\"parts\":[{\"text\":\"hello\"}]}}],\"usageMetadata\":{\"promptTokenCount\":1200,\"candidatesTokenCount\":150,\"thoughtsTokenCount\":300,\"cachedContentTokenCount\":800,\"totalTokenCount\":1650}}")
            appendLine()
        }
        val capture = ResponseLogCapture(isEventStream = true)
        capture.append(sse.toByteArray(Charsets.UTF_8))

        val result = capture.finish()
        assertNotNull(result.usageJson)
        val parsed = Json.parseToJsonElement(result.usageJson!!).jsonObject
        assertEquals(1200, parsed["promptTokenCount"]!!.jsonPrimitive.int)
        assertEquals(300, parsed["thoughtsTokenCount"]!!.jsonPrimitive.int)
        assertEquals(800, parsed["cachedContentTokenCount"]!!.jsonPrimitive.int)

        val wrappedGemini = "data: {\"response\":{\"usageMetadata\":{\"promptTokenCount\":55,\"thoughtsTokenCount\":25}}}\n"
        val wCapture = ResponseLogCapture(isEventStream = true).apply {
            append(wrappedGemini.toByteArray(Charsets.UTF_8))
        }
        val wParsed = Json.parseToJsonElement(wCapture.finish().usageJson!!).jsonObject
        assertEquals(55, wParsed["promptTokenCount"]!!.jsonPrimitive.int)
        assertEquals(25, wParsed["thoughtsTokenCount"]!!.jsonPrimitive.int)
    }

    @Test
    fun `sse capture combines Claude message_start and message_delta usage objects`() {
        val sse = buildString {
            appendLine("event: message_start")
            appendLine("data: {\"type\":\"message_start\",\"message\":{\"id\":\"m1\",\"usage\":{\"input_tokens\":500,\"cache_read_input_tokens\":400,\"output_tokens\":1}}}")
            appendLine()
            appendLine("event: message_delta")
            appendLine("data: {\"type\":\"message_delta\",\"delta\":{\"stop_reason\":\"end_turn\"},\"usage\":{\"output_tokens\":220}}")
            appendLine()
        }
        val capture = ResponseLogCapture(isEventStream = true)
        capture.append(sse.toByteArray(Charsets.UTF_8))

        val result = capture.finish()
        assertNotNull(result.usageJson)
        val parsed = Json.parseToJsonElement(result.usageJson!!).jsonObject
        assertEquals(500, parsed["message_start"]!!.jsonObject["input_tokens"]!!.jsonPrimitive.int)
        assertEquals(220, parsed["message_delta"]!!.jsonObject["output_tokens"]!!.jsonPrimitive.int)
    }

    @Test
    fun `sse and ndjson capture extracts OpenAI Responses, Gemini Interactions, and NDJSON lines`() {
        val responsesSse = "data: {\"type\":\"response.completed\",\"response\":{\"id\":\"r1\",\"usage\":{\"input_tokens\":100,\"output_tokens\":50}}}\n"
        val rCapture = ResponseLogCapture(isEventStream = true).apply {
            append(responsesSse.toByteArray(Charsets.UTF_8))
        }
        val rParsed = Json.parseToJsonElement(rCapture.finish().usageJson!!).jsonObject
        assertEquals(100, rParsed["input_tokens"]!!.jsonPrimitive.int)
        assertEquals(50, rParsed["output_tokens"]!!.jsonPrimitive.int)

        val interactionsSse = "data: {\"event_type\":\"interaction.complete\",\"interaction\":{\"usage\":{\"total_input_tokens\":900,\"total_thought_tokens\":200}}}\n"
        val iCapture = ResponseLogCapture(isEventStream = true).apply {
            append(interactionsSse.toByteArray(Charsets.UTF_8))
        }
        val iParsed = Json.parseToJsonElement(iCapture.finish().usageJson!!).jsonObject
        assertEquals(900, iParsed["total_input_tokens"]!!.jsonPrimitive.int)
        assertEquals(200, iParsed["total_thought_tokens"]!!.jsonPrimitive.int)

        val ndjson = "{\"response\":\"hi\"}\n{\"done\":true,\"usage\":{\"prompt_tokens\":12,\"completion_tokens\":8}}\n"
        val nCapture = ResponseLogCapture(isEventStream = true).apply {
            append(ndjson.toByteArray(Charsets.UTF_8))
        }
        val nParsed = Json.parseToJsonElement(nCapture.finish().usageJson!!).jsonObject
        assertEquals(12, nParsed["prompt_tokens"]!!.jsonPrimitive.int)
        assertEquals(8, nParsed["completion_tokens"]!!.jsonPrimitive.int)
    }

    @Test
    fun `usage extractor ignores null usage chunks, OAuth credentials, and pagination tokens`() {
        val extractor = UsageJsonExtractor()
        extractor.inspectJsonPayload("""{"choices":[{"delta":{"content":"hi"}}],"usage":null}""")
        extractor.inspectJsonPayload("""{"access_token":"secret_abc","refresh_token":"secret_def","id_token":"jwt"}""")
        extractor.inspectJsonPayload("""{"models":[{"name":"m1"}],"nextPageToken":"page_2"}""")
        assertNull(extractor.buildPrettyUsageJson())
    }

    @Test
    fun `non-stream JSON response captures usage even when body exceeds preview limit`() {
        val bigText = "a".repeat(256)
        val json = """{"content":"$bigText","usage":{"prompt_tokens":42,"completion_tokens":18,"total_tokens":60}}"""
        val capture = ResponseLogCapture(isEventStream = false, maxNonStreamBytes = 64)
        capture.append(json.toByteArray(Charsets.UTF_8))

        val result = capture.finish()
        assertNotNull(result.bodyPreview)
        assertTrue(result.bodyPreview!!.contains("truncated"))
        assertNotNull(result.usageJson)
        val parsed = Json.parseToJsonElement(result.usageJson!!).jsonObject
        assertEquals(42, parsed["prompt_tokens"]!!.jsonPrimitive.int)
        assertEquals(18, parsed["completion_tokens"]!!.jsonPrimitive.int)
    }

    @Test
    fun `utf8 tail and head truncation never emit replacement characters across 3-byte Chinese boundaries`() {
        val chinese = "中文测试汉字边界".repeat(4)
        val raw = chinese.toByteArray(Charsets.UTF_8)
        // 故意切在 3 字节中文字符的中间（+1 字节偏移）
        val cutTail = raw.copyOfRange(1, raw.size)
        val tailDecoded = decodeUtf8Tail(cutTail, isTruncatedHead = true)
        assertFalse(tailDecoded.contains('\uFFFD'))
        assertTrue(tailDecoded.startsWith("文测试"))

        val cutHead = raw.copyOfRange(0, 5) // 1 个完整汉字(3B) + 第 2 个汉字的前 2B
        val headDecoded = decodeUtf8Head(cutHead, isTruncatedTail = true)
        assertEquals("中", headDecoded)
    }

    @Test
    fun `tee response body works transparently with stringSafe for 4xx error responses`() {
        val errorJson = """{"error":{"code":429,"status":"RESOURCE_EXHAUSTED","message":"quota exceeded"}}"""
        val rawBody = errorJson.toResponseBody("application/json; charset=utf-8".toMediaType())
        var captured: CapturedResponse? = null
        val teeBody = TeeResponseBody(
            delegate = rawBody,
            capture = ResponseLogCapture(isEventStream = false),
            onFinish = { captured = it },
        )

        val readByProvider = teeBody.stringSafe()
        assertEquals(errorJson, readByProvider)
        assertNotNull(captured)
        assertEquals(errorJson, captured!!.bodyPreview)
    }

    @Test
    fun `request body preview skips multipart binary and bounds oversized json safely`() {
        val multipart = MultipartBody.Builder()
            .setType(MultipartBody.FORM)
            .addFormDataPart("file", "a.png", ByteArray(64).toRequestBody("image/png".toMediaType()))
            .build()
        val multipartPreview = captureRequestBodyPreview(multipart)
        assertNotNull(multipartPreview)
        assertTrue(multipartPreview!!.contains("non-text request body omitted"))

        val largeJson = ("{\"text\":\"" + "中".repeat(200) + "\"}").toRequestBody("application/json".toMediaType())
        val truncatedPreview = captureRequestBodyPreview(largeJson, maxCaptureBytes = 50)
        assertNotNull(truncatedPreview)
        assertTrue(truncatedPreview!!.contains("truncated"))
        assertFalse(truncatedPreview.contains('\uFFFD'))
    }

    @Test
    fun `content type filter supports json, sse, ndjson, Codex headerless sse, and skips binary media`() {
        assertTrue(isLoggableResponseContentType("application/json; charset=utf-8".toMediaType()))
        assertTrue(isLoggableResponseContentType("text/event-stream".toMediaType()))
        assertTrue(isLoggableResponseContentType("application/x-ndjson".toMediaType()))
        assertTrue(isLoggableResponseContentType(null, acceptHeader = "text/event-stream"))
        assertTrue(isLineDelimitedStreamContentType("application/x-ndjson".toMediaType()))
        assertTrue(isLineDelimitedStreamContentType(null, acceptHeader = "text/event-stream"))
        assertFalse(isLoggableResponseContentType("audio/mpeg".toMediaType()))
        assertFalse(isLoggableResponseContentType("image/png".toMediaType()))
        assertFalse(isLoggableResponseContentType("application/octet-stream".toMediaType()))
        assertFalse(isLoggableResponseContentType(null))
    }

    @Test
    fun `logging updateRequest mutates existing entry in place and updates logsFlow`() {
        Logging.setRequestLoggingEnabled(true)
        val id = Uuid.random()
        Logging.logRequest(
            LogEntry.RequestLog(
                id = id,
                tag = "HTTP",
                url = "https://api.example.com/v1/chat/completions",
                method = "POST",
                responseCode = 200,
            )
        )
        assertNull((Logging.logsFlow.value.first() as LogEntry.RequestLog).responseUsage)

        Logging.updateRequest(id) {
            it.copy(
                responseUsage = "{\"total_tokens\": 446}",
                responseBody = "data: [DONE]",
            )
        }

        val updated = Logging.logsFlow.value.first() as LogEntry.RequestLog
        assertEquals("{\"total_tokens\": 446}", updated.responseUsage)
        assertEquals("data: [DONE]", updated.responseBody)
    }
}
