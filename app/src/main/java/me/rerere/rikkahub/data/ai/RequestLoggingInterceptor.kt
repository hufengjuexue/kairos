package me.rerere.rikkahub.data.ai

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.longOrNull
import me.rerere.common.android.LogEntry
import me.rerere.common.android.Logging
import me.rerere.rikkahub.utils.JsonInstantPretty
import okhttp3.Interceptor
import okhttp3.MediaType
import okhttp3.RequestBody
import okhttp3.Response
import okhttp3.ResponseBody
import okio.Buffer
import okio.BufferedSource
import okio.ForwardingSource
import okio.Sink
import okio.Timeout
import okio.buffer
import java.io.ByteArrayOutputStream
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.uuid.Uuid

internal const val MAX_REQUEST_BODY_BYTES = 128 * 1024
private const val MAX_REQUEST_BODY_READ_LIMIT = 2L * 1024 * 1024
internal const val MAX_NON_STREAM_BODY_BYTES = 32 * 1024
internal const val MAX_SSE_TAIL_BYTES = 16 * 1024
private const val MAX_NON_STREAM_USAGE_TAIL_BYTES = 8 * 1024
private const val MAX_SSE_LINE_BYTES = 256 * 1024

class RequestLoggingInterceptor : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        if (!Logging.isRequestLoggingEnabled()) {
            return chain.proceed(chain.request())
        }

        val request = chain.request()
        val startTime = System.currentTimeMillis()
        val logId = Uuid.random()

        val requestHeaders = request.headers.toRedactedMap()
        val requestBody = request.body?.let { captureRequestBodyPreview(it) }

        val response: Response
        try {
            response = chain.proceed(request)
        } catch (e: Exception) {
            Logging.logRequest(
                LogEntry.RequestLog(
                    id = logId,
                    tag = "HTTP",
                    url = request.url.toString(),
                    method = request.method,
                    requestHeaders = requestHeaders,
                    requestBody = requestBody,
                    durationMs = System.currentTimeMillis() - startTime,
                    error = e.message,
                )
            )
            throw e
        }

        val durationMs = System.currentTimeMillis() - startTime
        val responseHeaders = response.headers.toRedactedMap()

        Logging.logRequest(
            LogEntry.RequestLog(
                id = logId,
                tag = "HTTP",
                url = request.url.toString(),
                method = request.method,
                requestHeaders = requestHeaders,
                requestBody = requestBody,
                responseCode = response.code,
                responseHeaders = responseHeaders,
                durationMs = durationMs,
            )
        )

        val rawBody = response.body
        val contentType = rawBody.contentType()
        val acceptHeader = request.header("Accept")
        if (!isLoggableResponseContentType(contentType, acceptHeader)) {
            return response
        }

        val isLineStream = isLineDelimitedStreamContentType(contentType, acceptHeader)
        val capture = ResponseLogCapture(isEventStream = isLineStream)
        val wrappedBody = TeeResponseBody(
            delegate = rawBody,
            capture = capture,
            onFinish = { captured ->
                if (captured.usageJson != null || captured.bodyPreview != null || captured.error != null) {
                    Logging.updateRequest(logId) { existing ->
                        existing.copy(
                            responseUsage = captured.usageJson ?: existing.responseUsage,
                            responseBody = captured.bodyPreview ?: existing.responseBody,
                            error = captured.error ?: existing.error,
                        )
                    }
                }
            },
        )
        return response.newBuilder().body(wrappedBody).build()
    }
}

private val SENSITIVE_HEADER_NAMES = setOf(
    "authorization",
    "proxy-authorization",
    "x-api-key",
    "x-goog-api-key",
    "api-key",
    "cookie",
    "set-cookie",
)

internal fun okhttp3.Headers.toRedactedMap(): Map<String, String> {
    return names().associateWith { name ->
        if (name.lowercase(Locale.ROOT) in SENSITIVE_HEADER_NAMES) {
            "██"
        } else {
            values(name).joinToString("; ")
        }
    }
}

/**
 * 安全读取文本/JSON 请求体预览：
 * - 跳过 one-shot 与 multipart/二进制媒体体（防止图片/音频乱码入内存）；
 * - 使用有界 [BoundedCaptureSink] 接收 writeTo，即使 contentLength() == -1L 也严格封顶内存上限。
 */
internal fun captureRequestBodyPreview(
    body: RequestBody,
    maxCaptureBytes: Int = MAX_REQUEST_BODY_BYTES,
): String? {
    if (body.isOneShot()) return null
    val contentType = body.contentType()
    if (contentType != null && !isTextRequestContentType(contentType)) {
        val len = runCatching { body.contentLength() }.getOrDefault(-1L)
        val sizePart = if (len >= 0L) ", $len bytes" else ""
        return "... (non-text request body omitted: ${contentType.type}/${contentType.subtype}$sizePart)"
    }
    val declaredLen = runCatching { body.contentLength() }.getOrDefault(-1L)
    if (declaredLen > MAX_REQUEST_BODY_READ_LIMIT) {
        return "... (request body omitted, size $declaredLen bytes)"
    }
    return runCatching {
        val sink = BoundedCaptureSink(maxCaptureBytes)
        val buffered = sink.buffer()
        body.writeTo(buffered)
        buffered.flush()
        val bytes = sink.capturedBytes()
        val total = sink.totalBytes
        if (total > bytes.size) {
            "${decodeUtf8Head(bytes, isTruncatedTail = true)}\n... (truncated, total $total bytes)"
        } else {
            bytes.toString(Charsets.UTF_8)
        }
    }.getOrNull()
}

internal fun isTextRequestContentType(contentType: MediaType): Boolean {
    val type = contentType.type.lowercase()
    val subtype = contentType.subtype.lowercase()
    if (type == "text") return true
    if (type == "application") {
        return subtype == "json" ||
            subtype == "x-www-form-urlencoded" ||
            subtype == "xml" ||
            subtype.endsWith("+json") ||
            subtype.endsWith("+xml")
    }
    return false
}

internal fun isLoggableResponseContentType(
    contentType: MediaType?,
    acceptHeader: String? = null,
): Boolean {
    if (contentType == null) {
        // 兼容 ChatGPT Codex 等不返回 Content-Type 的 SSE 流
        return acceptHeader?.contains("text/event-stream", ignoreCase = true) == true
    }
    val type = contentType.type.lowercase()
    val subtype = contentType.subtype.lowercase()
    if (type == "text") return true
    if (type == "application") {
        return subtype == "json" ||
            subtype == "problem+json" ||
            subtype == "ndjson" ||
            subtype == "x-ndjson" ||
            subtype == "event-stream" ||
            subtype.endsWith("+json")
    }
    return false
}

internal fun isEventStreamContentType(contentType: MediaType?): Boolean {
    if (contentType == null) return false
    val type = contentType.type.lowercase()
    val subtype = contentType.subtype.lowercase()
    return (type == "text" || type == "application") && subtype == "event-stream"
}

internal fun isLineDelimitedStreamContentType(
    contentType: MediaType?,
    acceptHeader: String? = null,
): Boolean {
    if (contentType == null) {
        return acceptHeader?.contains("text/event-stream", ignoreCase = true) == true
    }
    if (isEventStreamContentType(contentType)) return true
    val type = contentType.type.lowercase()
    val subtype = contentType.subtype.lowercase()
    return type == "application" && (subtype == "ndjson" || subtype == "x-ndjson")
}

internal data class CapturedResponse(
    val usageJson: String?,
    val bodyPreview: String?,
    val error: String? = null,
)

/**
 * 零阻塞响应体采集器：
 * - SSE / NDJSON 流：逐行扫描提取最后一份原始 usage / usageMetadata JSON（支持 OpenAI / DeepSeek / Responses / Gemini / Claude / Ollama / 非标兜底），
 *   正文仅保留末尾 [maxSseTailBytes] 字节防止长对话撑爆内存；
 * - 普通文本 / JSON：保留前 [maxNonStreamBytes] 字节，同时对超长非流式响应额外保留 8KB 尾段提取末尾 usage 账单。
 */
internal class ResponseLogCapture(
    private val isEventStream: Boolean,
    private val maxNonStreamBytes: Int = MAX_NON_STREAM_BODY_BYTES,
    private val maxSseTailBytes: Int = MAX_SSE_TAIL_BYTES,
) {
    private var totalBytes: Long = 0L
    private val nonStreamBuffer = if (!isEventStream) ByteArrayOutputStream() else null
    private val nonStreamTailRing = if (!isEventStream) TailByteRingBuffer(MAX_NON_STREAM_USAGE_TAIL_BYTES) else null
    private val sseTailRing = if (isEventStream) TailByteRingBuffer(maxSseTailBytes) else null
    private val sseLineBuffer = if (isEventStream) ByteArrayOutputStream() else null
    private var sseLineOverflowed = false
    private val usageExtractor = UsageJsonExtractor()

    @Synchronized
    fun append(bytes: ByteArray, offset: Int = 0, length: Int = bytes.size - offset) {
        if (length <= 0) return
        totalBytes += length.toLong()
        if (isEventStream) {
            sseTailRing?.write(bytes, offset, length)
            feedStreamLines(bytes, offset, length)
        } else {
            nonStreamTailRing?.write(bytes, offset, length)
            val out = nonStreamBuffer ?: return
            val remaining = maxNonStreamBytes - out.size()
            if (remaining > 0) {
                out.write(bytes, offset, minOf(remaining, length))
            }
        }
    }

    @Synchronized
    fun finish(): CapturedResponse {
        if (totalBytes == 0L) return CapturedResponse(usageJson = null, bodyPreview = null)
        return if (isEventStream) {
            flushTrailingStreamLine()
            val ring = sseTailRing
            val tailBytes = ring?.toByteArray() ?: ByteArray(0)
            val omitted = (totalBytes - tailBytes.size).coerceAtLeast(0L)
            val tailText = decodeUtf8Tail(tailBytes, isTruncatedHead = omitted > 0L)
            val preview = if (omitted > 0L) {
                "... (earlier $omitted bytes omitted, showing tail) ...\n$tailText"
            } else {
                tailText
            }.takeIf { it.isNotBlank() }
            CapturedResponse(
                usageJson = usageExtractor.buildPrettyUsageJson(),
                bodyPreview = preview,
            )
        } else {
            val rawBytes = nonStreamBuffer?.toByteArray() ?: ByteArray(0)
            val truncated = totalBytes > rawBytes.size
            val bodyText = decodeUtf8Head(rawBytes, isTruncatedTail = truncated)
            if (!truncated && bodyText.isNotBlank()) {
                usageExtractor.inspectJsonPayload(bodyText)
            } else if (truncated) {
                val tailBytes = nonStreamTailRing?.toByteArray() ?: ByteArray(0)
                val tailText = decodeUtf8Tail(tailBytes, isTruncatedHead = totalBytes > tailBytes.size)
                extractTrailingUsageObjectFromFragment(tailText)?.let { usageExtractor.inspectJsonPayload(it) }
            }
            val preview = if (truncated) {
                "$bodyText\n... (truncated, total $totalBytes bytes)"
            } else {
                bodyText
            }.takeIf { it.isNotBlank() }
            CapturedResponse(
                usageJson = usageExtractor.buildPrettyUsageJson(),
                bodyPreview = preview,
            )
        }
    }

    private fun feedStreamLines(bytes: ByteArray, offset: Int, length: Int) {
        val lineBuf = sseLineBuffer ?: return
        var segStart = offset
        val end = offset + length
        for (i in offset until end) {
            if (bytes[i] == '\n'.code.toByte()) {
                if (!sseLineOverflowed) {
                    val segLen = i - segStart
                    if (lineBuf.size() + segLen <= MAX_SSE_LINE_BYTES) {
                        if (segLen > 0) lineBuf.write(bytes, segStart, segLen)
                        processStreamLine(lineBuf.toByteArray())
                    }
                }
                lineBuf.reset()
                sseLineOverflowed = false
                segStart = i + 1
            }
        }
        if (segStart < end && !sseLineOverflowed) {
            val remLen = end - segStart
            if (lineBuf.size() + remLen <= MAX_SSE_LINE_BYTES) {
                lineBuf.write(bytes, segStart, remLen)
            } else {
                lineBuf.reset()
                sseLineOverflowed = true
            }
        }
    }

    private fun flushTrailingStreamLine() {
        val lineBuf = sseLineBuffer ?: return
        if (!sseLineOverflowed && lineBuf.size() > 0) {
            processStreamLine(lineBuf.toByteArray())
        }
        lineBuf.reset()
        sseLineOverflowed = false
    }

    private fun processStreamLine(lineBytes: ByteArray) {
        if (lineBytes.isEmpty()) return
        val line = lineBytes.toString(Charsets.UTF_8).trimEnd('\r').trim()
        if (line.isEmpty()) return
        // 支持 SSE（data: {...} / data:{...}）与 NDJSON（裸 {...} 行）
        val payload = when {
            line.startsWith("data:") -> line.removePrefix("data:").trim()
            line.startsWith("{") -> line
            else -> return
        }
        if (payload.isEmpty() || payload == "[DONE]") return
        // 快速 JSON key 形态初筛，避免正文 delta 恰好含 usage/token 或 "usage":null 时全量解析 JSON
        if (!mayContainUsageJsonField(payload)) {
            return
        }
        usageExtractor.inspectJsonPayload(payload)
    }
}

private val SSE_USAGE_KEY_REGEX = Regex(
    "\"(?:[a-z0-9_.-]*usage[a-z0-9_.-]*|[a-z0-9_.-]*tokens|[a-z0-9_.-]*token_?count)\"\\s*:\\s*(?=\\S)(?!null\\b)",
    RegexOption.IGNORE_CASE,
)

internal fun mayContainUsageJsonField(payload: String): Boolean {
    if (!payload.contains("usage", ignoreCase = true) && !payload.contains("token", ignoreCase = true)) {
        return false
    }
    return SSE_USAGE_KEY_REGEX.containsMatchIn(payload)
}

/** 从超长截断的非流式 JSON 尾段片段中，尝试抠出最后一个完整的 `"usage":{...}` 或 `"usageMetadata":{...}` 对象。 */
internal fun extractTrailingUsageObjectFromFragment(fragment: String): String? {
    val keys = listOf("\"usageMetadata\"", "\"usage\"")
    for (key in keys) {
        var searchFrom = fragment.length
        while (searchFrom > 0) {
            val keyIdx = fragment.lastIndexOf(key, startIndex = searchFrom - 1)
            if (keyIdx < 0) break
            // 跳过 JSON 字符串内转义的 \"usage\"
            if (keyIdx > 0 && fragment[keyIdx - 1] == '\\') {
                var bs = 0
                var p = keyIdx - 1
                while (p >= 0 && fragment[p] == '\\') {
                    bs++
                    p--
                }
                if (bs % 2 == 1) {
                    searchFrom = keyIdx
                    continue
                }
            }
            var colonIdx = keyIdx + key.length
            while (colonIdx < fragment.length && fragment[colonIdx].isWhitespace()) {
                colonIdx++
            }
            if (colonIdx >= fragment.length || fragment[colonIdx] != ':') {
                searchFrom = keyIdx
                continue
            }
            var openIdx = colonIdx + 1
            while (openIdx < fragment.length && fragment[openIdx].isWhitespace()) {
                openIdx++
            }
            if (openIdx >= fragment.length || fragment[openIdx] != '{') {
                searchFrom = keyIdx
                continue
            }
            var depth = 0
            var inString = false
            var escape = false
            for (i in openIdx until fragment.length) {
                val ch = fragment[i]
                if (inString) {
                    if (escape) {
                        escape = false
                    } else if (ch == '\\') {
                        escape = true
                    } else if (ch == '"') {
                        inString = false
                    }
                } else {
                    when (ch) {
                        '"' -> inString = true
                        '{' -> depth++
                        '}' -> {
                            depth--
                            if (depth == 0) {
                                val objSlice = fragment.substring(openIdx, i + 1)
                                return "{$key:$objSlice}"
                            }
                        }
                    }
                }
            }
            searchFrom = keyIdx
        }
    }
    return null
}

private val NON_USAGE_TOKEN_KEY_PATTERNS = listOf(
    "access_token",
    "refresh_token",
    "id_token",
    "session_token",
    "csrf_token",
    "auth_token",
    "api_token",
    "page_token",
    "pagetoken",
    "continuation_token",
    "next_token",
    "bearer_token",
    "device_token",
    "push_token",
    "cancel_token",
)

/**
 * 提取主流与非标接口响应中的原始 usage 账单 JSON 对象（严格排除 `"usage": null` 与 OAuth/分页 token 凭据）。
 */
internal class UsageJsonExtractor {
    private var latestStandardUsage: JsonObject? = null
    private var claudeStartUsage: JsonObject? = null
    private var claudeDeltaUsage: JsonObject? = null
    private var fallbackUsageObject: JsonObject? = null

    fun inspectJsonPayload(payload: String) {
        val element = runCatching { JsonInstantPretty.parseToJsonElement(payload) }.getOrNull() ?: return
        when (element) {
            is JsonObject -> inspectJsonObject(element)
            is JsonArray -> element.forEach { item ->
                if (item is JsonObject) inspectJsonObject(item)
            }
            else -> Unit
        }
    }

    private fun inspectJsonObject(obj: JsonObject) {
        val type = (obj["type"] as? JsonPrimitive)?.contentOrNull

        // 1. Anthropic Claude Messages API（头尾分两段报 usage）
        if (type == "message_start") {
            val startUsage = (obj["message"] as? JsonObject)?.get("usage") as? JsonObject
            if (startUsage != null && startUsage.isNotEmpty()) {
                claudeStartUsage = startUsage
                return
            }
        }
        if (type == "message_delta") {
            val deltaUsage = obj["usage"] as? JsonObject
            if (deltaUsage != null && deltaUsage.isNotEmpty()) {
                claudeDeltaUsage = deltaUsage
                return
            }
        }

        // 2. OpenAI ChatCompletions / DeepSeek / Claude 非流式 / 通用顶层 usage
        val directUsage = obj["usage"] as? JsonObject
        if (directUsage != null && directUsage.isNotEmpty()) {
            latestStandardUsage = directUsage
            return
        }

        // 3. Google Gemini GenerateContent（usageMetadata）
        val geminiUsage = obj["usageMetadata"] as? JsonObject
        if (geminiUsage != null && geminiUsage.isNotEmpty()) {
            latestStandardUsage = geminiUsage
            return
        }

        // 4. OpenAI Responses API（response.usage）及部分中转 Gemini（response.usageMetadata）
        val responseObj = obj["response"] as? JsonObject
        val responseUsage = (responseObj?.get("usage") as? JsonObject)?.takeIf { it.isNotEmpty() }
            ?: (responseObj?.get("usageMetadata") as? JsonObject)?.takeIf { it.isNotEmpty() }
        if (responseUsage != null) {
            latestStandardUsage = responseUsage
            return
        }

        // 5. Google Gemini Interactions API（interaction.usage）
        val interactionUsage = (obj["interaction"] as? JsonObject)?.get("usage") as? JsonObject
        if (interactionUsage != null && interactionUsage.isNotEmpty()) {
            latestStandardUsage = interactionUsage
            return
        }

        // 6. 非标中转严格兜底：只接非空用量对象或数值型 token 计数字段（如 Ollama prompt_eval_count/eval_count 或自定义 *_tokens），
        // 绝不把 `"usage": null` 吐字 chunk、OAuth access_token/refresh_token 或 nextPageToken 误当账单！
        val matchedEntry = obj.entries.firstOrNull { (rawKey, value) ->
            isPlausibleFallbackUsageEntry(rawKey, value)
        }
        if (matchedEntry != null) {
            fallbackUsageObject = (matchedEntry.value as? JsonObject) ?: obj
        }
    }

    private fun isPlausibleFallbackUsageEntry(rawKey: String, value: JsonElement): Boolean {
        if (value is JsonNull) return false
        val key = rawKey.lowercase()
        if (NON_USAGE_TOKEN_KEY_PATTERNS.any { key.contains(it) }) return false
        return when {
            key.contains("usage") -> value is JsonObject && value.isNotEmpty()
            key.endsWith("tokens") || key.endsWith("tokencount") || key.endsWith("token_count") -> {
                (value is JsonPrimitive && (value.longOrNull != null || value.doubleOrNull != null)) ||
                    (value is JsonObject && value.isNotEmpty())
            }
            else -> false
        }
    }

    fun buildPrettyUsageJson(): String? {
        val element: JsonElement = when {
            claudeStartUsage != null && claudeDeltaUsage != null -> buildJsonObject {
                put("message_start", claudeStartUsage!!)
                put("message_delta", claudeDeltaUsage!!)
            }
            claudeDeltaUsage != null -> claudeDeltaUsage!!
            claudeStartUsage != null -> claudeStartUsage!!
            latestStandardUsage != null -> latestStandardUsage!!
            fallbackUsageObject != null -> fallbackUsageObject!!
            else -> return null
        }
        return runCatching {
            JsonInstantPretty.encodeToString(JsonElement.serializer(), element)
        }.getOrNull()
    }
}

internal class BoundedCaptureSink(private val maxBytes: Int) : Sink {
    private val out = ByteArrayOutputStream()
    var totalBytes: Long = 0L
        private set

    override fun write(source: Buffer, byteCount: Long) {
        if (byteCount <= 0L) return
        totalBytes += byteCount
        val remaining = maxBytes - out.size()
        if (remaining > 0) {
            val toRead = minOf(remaining.toLong(), byteCount)
            out.write(source.readByteArray(toRead))
            val discard = byteCount - toRead
            if (discard > 0L) source.skip(discard)
        } else {
            source.skip(byteCount)
        }
    }

    override fun flush() = Unit

    override fun timeout(): Timeout = Timeout.NONE

    override fun close() = Unit

    fun capturedBytes(): ByteArray = out.toByteArray()
}

internal class TeeResponseBody(
    private val delegate: ResponseBody,
    private val capture: ResponseLogCapture,
    private val onFinish: (CapturedResponse) -> Unit,
) : ResponseBody() {
    private val finished = AtomicBoolean(false)
    @Volatile
    private var bufferedSource: BufferedSource? = null

    override fun contentType(): MediaType? = delegate.contentType()

    override fun contentLength(): Long = delegate.contentLength()

    override fun source(): BufferedSource {
        bufferedSource?.let { return it }
        synchronized(this) {
            bufferedSource?.let { return it }
            val teeSource = object : ForwardingSource(delegate.source()) {
                override fun read(sink: Buffer, byteCount: Long): Long {
                    val bytesRead = try {
                        super.read(sink, byteCount)
                    } catch (e: Throwable) {
                        finishOnce(streamError = e)
                        throw e
                    }
                    if (bytesRead == -1L) {
                        finishOnce()
                    } else if (bytesRead > 0L) {
                        runCatching {
                            val startOffset = sink.size - bytesRead
                            if (startOffset >= 0L) {
                                val copy = Buffer()
                                sink.copyTo(copy, startOffset, bytesRead)
                                capture.append(copy.readByteArray())
                            }
                        }
                    }
                    return bytesRead
                }

                override fun close() {
                    try {
                        super.close()
                    } finally {
                        finishOnce()
                    }
                }
            }
            return teeSource.buffer().also { bufferedSource = it }
        }
    }

    override fun close() {
        try {
            val existing = bufferedSource
            if (existing != null) {
                existing.close()
            } else {
                delegate.close()
            }
        } finally {
            finishOnce()
        }
    }

    private fun finishOnce(streamError: Throwable? = null) {
        if (finished.compareAndSet(false, true)) {
            runCatching {
                val base = capture.finish()
                val errorText = streamError?.let {
                    it.message?.takeIf { msg -> msg.isNotBlank() } ?: it::class.simpleName ?: "Stream error"
                }
                onFinish(
                    if (errorText != null) base.copy(error = errorText) else base
                )
            }
        }
    }
}

internal class TailByteRingBuffer(private val capacity: Int) {
    private val buffer = ByteArray(capacity)
    private var writePos = 0
    private var filled = 0

    fun write(src: ByteArray, offset: Int = 0, length: Int = src.size - offset) {
        if (capacity <= 0 || length <= 0) return
        if (length >= capacity) {
            System.arraycopy(src, offset + length - capacity, buffer, 0, capacity)
            writePos = 0
            filled = capacity
            return
        }
        val firstPart = minOf(length, capacity - writePos)
        System.arraycopy(src, offset, buffer, writePos, firstPart)
        val remaining = length - firstPart
        if (remaining > 0) {
            System.arraycopy(src, offset + firstPart, buffer, 0, remaining)
        }
        writePos = (writePos + length) % capacity
        filled = minOf(capacity, filled + length)
    }

    fun toByteArray(): ByteArray {
        if (filled == 0) return ByteArray(0)
        if (filled < capacity) return buffer.copyOfRange(0, filled)
        val out = ByteArray(capacity)
        val tailLen = capacity - writePos
        System.arraycopy(buffer, writePos, out, 0, tailLen)
        if (writePos > 0) {
            System.arraycopy(buffer, 0, out, tailLen, writePos)
        }
        return out
    }
}

/** 尾部截取 UTF-8：跳过开头最多 3 个可能被截断的多字节续字节（10xxxxxx）。 */
internal fun decodeUtf8Tail(bytes: ByteArray, isTruncatedHead: Boolean): String {
    if (bytes.isEmpty()) return ""
    var start = 0
    if (isTruncatedHead) {
        while (start < bytes.size && start < 3 && (bytes[start].toInt() and 0xC0) == 0x80) {
            start++
        }
    }
    return String(bytes, start, bytes.size - start, Charsets.UTF_8)
}

/** 头部截取 UTF-8：裁掉末尾可能被截断的不完整多字节字符。 */
internal fun decodeUtf8Head(bytes: ByteArray, isTruncatedTail: Boolean): String {
    if (bytes.isEmpty()) return ""
    var end = bytes.size
    if (isTruncatedTail) {
        var leadIndex = end - 1
        var back = 0
        while (leadIndex >= 0 && back < 3 && (bytes[leadIndex].toInt() and 0xC0) == 0x80) {
            leadIndex--
            back++
        }
        if (leadIndex >= 0) {
            val lead = bytes[leadIndex].toInt() and 0xFF
            val expectedLen = when {
                (lead and 0x80) == 0 -> 1
                (lead and 0xE0) == 0xC0 -> 2
                (lead and 0xF0) == 0xE0 -> 3
                (lead and 0xF8) == 0xF0 -> 4
                else -> 1
            }
            if (end - leadIndex < expectedLen) {
                end = leadIndex
            }
        }
    }
    return String(bytes, 0, end, Charsets.UTF_8)
}
