package me.rerere.ai.provider.providers.google

import android.content.Context
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.channels.onFailure
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.buffer
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonArrayBuilder
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.encodeToJsonElement
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import me.rerere.ai.core.MessageRole
import me.rerere.ai.core.ReasoningLevel
import me.rerere.ai.core.TokenUsage
import me.rerere.ai.provider.BuiltInTools
import me.rerere.ai.provider.DecisionAnswer
import me.rerere.ai.provider.DecisionGenerationParams
import me.rerere.ai.provider.DecisionGenerationResult
import me.rerere.ai.provider.DecisionQuestion
import me.rerere.ai.provider.EmbeddingGenerationParams
import me.rerere.ai.provider.EmbeddingGenerationResult
import me.rerere.ai.provider.EmbeddingTaskType
import me.rerere.ai.provider.KeyRotationMode
import me.rerere.ai.provider.Modality
import me.rerere.ai.provider.Model
import me.rerere.ai.provider.ModelAbility
import me.rerere.ai.provider.ModelType
import me.rerere.ai.provider.Provider
import me.rerere.ai.provider.ProviderQuota
import me.rerere.ai.provider.ProviderSetting
import me.rerere.ai.provider.TextGenerationResult
import me.rerere.ai.provider.TextGenerationParams
import me.rerere.ai.provider.runQuotaQuery
import me.rerere.ai.provider.providers.PartGroup
import me.rerere.ai.provider.providers.google.vertex.ServiceAccountTokenProvider
import me.rerere.ai.provider.providers.groupPartsByToolBoundary
import me.rerere.ai.provider.stream.SseEvent
import me.rerere.ai.registry.ModelRegistry
import me.rerere.ai.ui.GoogleThoughtMetadata
import me.rerere.ai.ui.ServerToolMetadata
import me.rerere.ai.ui.ServerToolProtocol
import me.rerere.ai.ui.ServerToolStatus
import me.rerere.ai.ui.StreamChunk
import me.rerere.ai.ui.UIMessage
import me.rerere.ai.ui.UIMessageAnnotation
import me.rerere.ai.ui.UIMessagePart
import me.rerere.ai.ui.metadataAs
import me.rerere.ai.ui.toMetadata
import me.rerere.ai.util.GoogleDispatchCandidate
import me.rerere.ai.util.GoogleQuotaBucket
import me.rerere.ai.util.HttpException
import me.rerere.ai.util.KeyRoulette
import me.rerere.ai.util.classifyGoogleModelBucket
import me.rerere.ai.util.parseApiKeys
import me.rerere.ai.util.parseErrorDetail
import me.rerere.ai.util.configureReferHeaders
import me.rerere.ai.util.configureSessionHeaders
import me.rerere.ai.util.encodeBase64
import me.rerere.ai.util.json
import me.rerere.ai.util.logRequestBody
import me.rerere.ai.util.mergeCustomBody
import me.rerere.ai.util.mergeCustomHeaders
import me.rerere.ai.util.removeElements
import me.rerere.ai.util.stringSafe
import me.rerere.ai.util.logResponseContent
import me.rerere.common.http.await
import me.rerere.common.http.jsonPrimitiveOrNull
import me.rerere.common.http.sse.newEventSource
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okhttp3.sse.EventSource
import okhttp3.sse.EventSourceListener
import org.apache.commons.text.StringEscapeUtils
import kotlin.time.Clock
import kotlin.uuid.Uuid

private const val TAG = "GoogleProvider"
internal const val DEFAULT_GOOGLE_FIRST_EVENT_TIMEOUT_MS = 10_000L
internal const val DEFAULT_GOOGLE_MID_STREAM_STALL_TIMEOUT_MS = 30_000L

internal fun canGoogleModelFailover(modelId: String?): Boolean {
    val bucket = modelId?.let { classifyGoogleModelBucket(it) } ?: return false
    return bucket == GoogleQuotaBucket.GEMINI_HELIUM ||
        bucket == GoogleQuotaBucket.GEMINI_4_HYDROGEN ||
        bucket == GoogleQuotaBucket.GEMINI_3_8 ||
        bucket == GoogleQuotaBucket.GEMINI_3_6
}

internal fun isGoogleFailoverStatusCode(code: Int, allowModelFailover: Boolean = false): Boolean =
    code == 429 ||
        code == 401 ||
        code == 402 ||
        code == 403 ||
        code in 500..599 ||
        (allowModelFailover && code == 404)

internal fun supportsGoogleXHighThinking(modelId: String): Boolean {
    val norm = modelId.trim().removePrefix("models/").lowercase()
    return ModelRegistry.GEMINI_HELIUM.match(modelId = modelId) ||
        (ModelRegistry.GEMINI_4.match(modelId = modelId) && "carbon" !in norm && "argon" !in norm)
}

internal fun buildGoogleThinkingConfig(modelId: String, params: TextGenerationParams): JsonObject {
    val level = if (params.disableReasoning) ReasoningLevel.OFF else params.reasoningLevel
    val isGeminiPro = modelId.contains(Regex("2\\.5.*pro", RegexOption.IGNORE_CASE))
    val useThinkingLevel =
        ModelRegistry.GEMINI_3_SERIES.match(modelId = modelId) ||
            ModelRegistry.GEMINI_4.match(modelId = modelId) ||
            ModelRegistry.GEMINI_HELIUM.match(modelId = modelId)
    return buildJsonObject {
        put("includeThoughts", true)
        if (useThinkingLevel) {
            when (level) {
                ReasoningLevel.AUTO -> {} // 自动模式，不设置参数
                ReasoningLevel.OFF -> put("thinkingLevel", "minimal")
                ReasoningLevel.LOW -> put("thinkingLevel", "low")
                ReasoningLevel.MEDIUM -> put("thinkingLevel", "medium")
                ReasoningLevel.HIGH -> put("thinkingLevel", "high")
                ReasoningLevel.XHIGH, ReasoningLevel.MAX -> put(
                    "thinkingLevel",
                    if (supportsGoogleXHighThinking(modelId)) "xhigh" else "high",
                )
            }
        } else {
            when (level) {
                ReasoningLevel.AUTO -> {} // 自动模式，不设置参数
                ReasoningLevel.OFF -> {
                    if (!isGeminiPro) {
                        put("thinkingBudget", 0)
                        put("includeThoughts", false)
                    }
                }
                else -> put("thinkingBudget", level.budgetTokens)
            }
        }
    }
}

internal fun extractSseErrorStatusCode(data: String): Int? = runCatching {
    val root = json.parseToJsonElement(data) as? JsonObject ?: return@runCatching null
    val errObj = (root["error"] as? JsonObject) ?: root
    val codeElem = errObj["code"] as? JsonPrimitive
    codeElem?.intOrNull?.let { return@runCatching it }
    val statusToken = (codeElem?.contentOrNull ?: errObj["status"]?.jsonPrimitiveOrNull?.contentOrNull)
        ?.trim()
        ?.lowercase()
        ?: return@runCatching null
    statusToken.toIntOrNull()?.let { return@runCatching it }
    when (statusToken) {
        "resource_exhausted", "rate_limit_exceeded", "too_many_requests" -> 429
        "unauthenticated", "invalid_api_key" -> 401
        "payment_required" -> 402
        "permission_denied", "forbidden" -> 403
        "not_found" -> 404
        "unavailable", "service_unavailable", "overloaded" -> 503
        "deadline_exceeded", "gateway_timeout", "timeout" -> 504
        "internal", "internal_error" -> 500
        else -> null
    }
}.getOrNull()

class GoogleProvider(
    private val client: OkHttpClient,
    context: Context? = null,
    private val firstEventTimeoutMs: Long = DEFAULT_GOOGLE_FIRST_EVENT_TIMEOUT_MS,
    private val midStreamStallTimeoutMs: Long = DEFAULT_GOOGLE_MID_STREAM_STALL_TIMEOUT_MS,
) : Provider<ProviderSetting.Google> {
    private val keyRoulette = if (context != null) KeyRoulette.lru(context) else KeyRoulette.default()
    private val serviceAccountTokenProvider by lazy {
        ServiceAccountTokenProvider(client)
    }
    private val interactionsAPI = InteractionsAPI(
        client = client,
        keyRoulette = keyRoulette,
        firstEventTimeoutMs = firstEventTimeoutMs,
        midStreamStallTimeoutMs = midStreamStallTimeoutMs,
        authorize = { setting, request ->
            if (setting.vertexAI && setting.useServiceAccount) {
                signRequestWithKey(setting, request, key = null).request
            } else {
                request
            }
        },
    )

    override suspend fun getQuota(providerSetting: ProviderSetting.Google): ProviderQuota? =
        client.runQuotaQuery(providerSetting) {
            if (!providerSetting.isKeyPoolEnabled()) {
                parseApiKeys(providerSetting.apiKey).firstOrNull() ?: providerSetting.apiKey
            } else {
                keyRoulette.next(providerSetting.apiKey, providerSetting.id.toString())
            }
        }

    // Vertex AI 只有服务账号走 Interactions，且区域须为 global/us/eu，否则仍走 generateContent
    private fun ProviderSetting.Google.usesInteractionsApi() = useInteractionsApi &&
        (!vertexAI || (useServiceAccount && location in VERTEX_INTERACTIONS_LOCATIONS))

    private fun buildUrl(providerSetting: ProviderSetting.Google, path: String): HttpUrl {
        return if (!providerSetting.vertexAI) {
            val cleanBase = providerSetting.baseUrl.trim().trimEnd('/')
            "$cleanBase/$path".toHttpUrl()
        } else if (providerSetting.useServiceAccount) {
            "https://aiplatform.googleapis.com/v1/projects/${providerSetting.projectId}/locations/${providerSetting.location}/$path".toHttpUrl()
        } else {
            "https://aiplatform.googleapis.com/v1/$path".toHttpUrl()
        }
    }

    private data class SignedRequest(
        val request: Request,
        val usedKey: String?,
    )

    private fun bodyBytesForModel(
        baseBody: JsonObject,
        baseBytes: String,
        params: TextGenerationParams,
        effectiveModel: String,
    ): String {
        if (effectiveModel == params.model.modelId) return baseBytes
        if (!params.model.abilities.contains(ModelAbility.REASONING)) return baseBytes
        val genConfig = baseBody["generationConfig"] as? JsonObject ?: return baseBytes
        val updatedThinking = buildGoogleThinkingConfig(effectiveModel, params)
        val existingThinking = genConfig["thinkingConfig"] as? JsonObject
        if (existingThinking == updatedThinking) return baseBytes
        val updatedGenConfig = JsonObject(genConfig + ("thinkingConfig" to updatedThinking))
        return json.encodeToString(JsonObject(baseBody + ("generationConfig" to updatedGenConfig)))
    }

    private fun maxKeyAttempts(
        providerSetting: ProviderSetting.Google,
        keysOverride: String? = null,
        modelId: String? = null,
    ): Int {
        if (providerSetting.vertexAI && providerSetting.useServiceAccount) return 1
        if (!providerSetting.isKeyPoolEnabled()) return 1
        val keyCount = parseApiKeys(keysOverride ?: providerSetting.apiKey).size.coerceAtLeast(1)
        val bucket = modelId?.let { classifyGoogleModelBucket(it) }
        val isPrimaryChatRp = bucket == GoogleQuotaBucket.GEMINI_HELIUM ||
            bucket == GoogleQuotaBucket.GEMINI_4_HYDROGEN ||
            bucket == GoogleQuotaBucket.GEMINI_3_8 ||
            bucket == GoogleQuotaBucket.GEMINI_3_6
        return if (isPrimaryChatRp) {
            (keyCount * 4 + 2).coerceIn(5, 64)
        } else {
            keyCount.coerceIn(1, 32)
        }
    }

    internal fun ProviderSetting.Google.effectiveAuxKeys(): String? =
        if (!isKeyPoolEnabled()) {
            parseApiKeys(apiKey).firstOrNull()
        } else {
            auxiliaryApiKey.takeIf { parseApiKeys(it).isNotEmpty() }
                ?: parseApiKeys(apiKey).take(2).takeIf { it.isNotEmpty() }?.joinToString("\n")
        }

    private fun buildGenerateContentUrl(
        providerSetting: ProviderSetting.Google,
        modelId: String,
        stream: Boolean,
    ): HttpUrl {
        val action = if (stream) "streamGenerateContent" else "generateContent"
        val normalizedModel = modelId.removePrefix("models/")
        val path = if (providerSetting.vertexAI) {
            "publishers/google/models/$normalizedModel:$action"
        } else {
            "models/$normalizedModel:$action"
        }
        val base = buildUrl(providerSetting = providerSetting, path = path)
        return if (stream) {
            base.newBuilder().addQueryParameter("alt", "sse").build()
        } else {
            base
        }
    }

    private suspend fun signRequestWithKey(
        providerSetting: ProviderSetting.Google,
        request: Request,
        key: String?,
    ): SignedRequest {
        return if (providerSetting.vertexAI && providerSetting.useServiceAccount) {
            val accessToken = serviceAccountTokenProvider.fetchAccessToken(
                serviceAccountEmail = providerSetting.serviceAccountEmail.trim(),
                privateKeyPem = StringEscapeUtils.unescapeJson(providerSetting.privateKey.trim()),
            )
            SignedRequest(
                request = request.newBuilder()
                    .addHeader("Authorization", "Bearer $accessToken")
                    .build(),
                usedKey = null,
            )
        } else {
            val actualKey = key.orEmpty()
            val signed = if (providerSetting.vertexAI) {
                request.newBuilder()
                    .url(request.url.newBuilder().addQueryParameter("key", actualKey).build())
                    .build()
            } else {
                request.newBuilder()
                    .addHeader("x-goog-api-key", actualKey)
                    .build()
            }
            SignedRequest(request = signed, usedKey = actualKey)
        }
    }

    private suspend fun executeWithModelFailover(
        providerSetting: ProviderSetting.Google,
        requestedModelId: String?,
        keysOverride: String? = null,
        errorPrefix: String = "Failed to get response",
        buildRawRequest: (effectiveModel: String) -> Request,
    ): Pair<String, String> {
        val useServiceAccount = providerSetting.vertexAI && providerSetting.useServiceAccount
        val useKeyPool = !useServiceAccount && providerSetting.isKeyPoolEnabled()
        val effectiveKeys = keysOverride ?: providerSetting.apiKey
        val maxAttempts = maxKeyAttempts(providerSetting, keysOverride, requestedModelId)
        val triedCandidates = linkedSetOf<GoogleDispatchCandidate>()

        for (attempt in 0 until maxAttempts) {
            val candidate = when {
                useServiceAccount -> GoogleDispatchCandidate("", requestedModelId.orEmpty())
                !useKeyPool -> GoogleDispatchCandidate(
                    apiKey = parseApiKeys(effectiveKeys).firstOrNull().orEmpty(),
                    modelId = requestedModelId.orEmpty(),
                )
                else -> keyRoulette.nextGoogleCandidate(
                    keys = effectiveKeys,
                    requestedModelId = requestedModelId.orEmpty(),
                    excluded = triedCandidates,
                ) ?: break
            }
            triedCandidates.add(candidate)

            val effectiveModel = candidate.modelId
            val reportedModel = effectiveModel.ifBlank { null }
            val signed = signRequestWithKey(
                providerSetting = providerSetting,
                request = buildRawRequest(effectiveModel),
                key = if (useServiceAccount) null else candidate.apiKey,
            )
            val response = try {
                client.newCall(signed.request).await()
            } catch (e: IOException) {
                if (useKeyPool && !signed.usedKey.isNullOrBlank()) {
                    keyRoulette.reportGoogleNetworkError(
                        key = signed.usedKey,
                        reason = e.message,
                        modelId = reportedModel,
                    )
                }
                val hasMoreCandidates = useKeyPool &&
                    attempt + 1 < maxAttempts &&
                    keyRoulette.nextGoogleCandidate(
                        keys = effectiveKeys,
                        requestedModelId = requestedModelId.orEmpty(),
                        excluded = triedCandidates,
                    ) != null
                if (!signed.usedKey.isNullOrBlank() && hasMoreCandidates) {
                    Log.w(TAG, "Key/model ($reportedModel) failed with network error (${e.message}), failing over (${attempt + 1}/$maxAttempts)")
                    continue
                }
                throw e
            }
            val bodyStr = response.use { res ->
                if (res.isSuccessful) {
                    if (useKeyPool) {
                        signed.usedKey?.takeIf { it.isNotBlank() }?.let {
                            keyRoulette.reportSuccess(it, reportedModel)
                        }
                    }
                    return@use res.body.string()
                }
                val code = res.code
                val retryAfter = res.header("Retry-After")
                val errBody = res.body.string()
                if (useKeyPool && !signed.usedKey.isNullOrBlank()) {
                    keyRoulette.reportGoogleError(signed.usedKey, code, retryAfter, errBody, reportedModel)
                }
                val hasMoreCandidates = useKeyPool &&
                    attempt + 1 < maxAttempts &&
                    keyRoulette.nextGoogleCandidate(
                        keys = effectiveKeys,
                        requestedModelId = requestedModelId.orEmpty(),
                        excluded = triedCandidates,
                    ) != null
                if (!signed.usedKey.isNullOrBlank() &&
                    isGoogleFailoverStatusCode(code, canGoogleModelFailover(requestedModelId)) &&
                    hasMoreCandidates
                ) {
                    Log.w(TAG, "Key/model ($reportedModel) failed with HTTP $code, failing over (${attempt + 1}/$maxAttempts)")
                    return@use null
                }
                throw Exception("$errorPrefix: $code $errBody")
            }
            if (bodyStr != null) return bodyStr to effectiveModel
        }
        throw Exception("$errorPrefix: all API keys exhausted")
    }

    private suspend fun executeWithKeyFailover(
        providerSetting: ProviderSetting.Google,
        sessionId: String? = null,
        modelId: String? = null,
        keysOverride: String? = null,
        rotationModeOverride: KeyRotationMode? = null,
        errorPrefix: String = "Failed to get response",
        buildRawRequest: () -> Request,
    ): String = executeWithModelFailover(
        providerSetting = providerSetting,
        requestedModelId = modelId,
        keysOverride = keysOverride,
        errorPrefix = errorPrefix,
        buildRawRequest = { buildRawRequest() },
    ).first

    override suspend fun listModels(providerSetting: ProviderSetting.Google): List<Model> =
        withContext(Dispatchers.IO) {
            val url = buildUrl(providerSetting = providerSetting, path = "models?pageSize=100")
            val body = runCatching {
                executeWithKeyFailover(providerSetting = providerSetting, errorPrefix = "Failed to list models") {
                    Request.Builder()
                        .url(url)
                        .headers(providerSetting.mergeCustomHeaders())
                        .get()
                        .build()
                }
            }.getOrNull() ?: return@withContext emptyList()

            logResponseContent(TAG) { "listModels: $body" }
            val bodyObject = json.parseToJsonElement(body).jsonObject
            val models = bodyObject["models"]?.jsonArray ?: return@withContext emptyList()

            models.mapNotNull {
                val modelObject = it.jsonObject

                // 忽略非 chat / embedding / decision 模型；兼容缺少 supportedGenerationMethods / displayName 的接口
                val modelId = modelObject["name"]?.jsonPrimitiveOrNull?.contentOrNull
                    ?.substringAfter("/")
                    ?.takeIf { id -> id.isNotBlank() }
                    ?: return@mapNotNull null
                val supportedGenerationMethods =
                    (modelObject["supportedGenerationMethods"] as? JsonArray)
                        ?.mapNotNull { method -> method.jsonPrimitiveOrNull?.contentOrNull }
                        .orEmpty()
                val isDecisionModel = modelId.contains("decision", ignoreCase = true) ||
                    supportedGenerationMethods.any {
                        it.contains("decision", ignoreCase = true) || it.equals("decide", ignoreCase = true)
                    }
                if ("generateContent" !in supportedGenerationMethods &&
                    "embedContent" !in supportedGenerationMethods &&
                    !isDecisionModel
                ) {
                    return@mapNotNull null
                }

                Model(
                    modelId = modelId,
                    displayName = modelObject["displayName"]?.jsonPrimitiveOrNull?.contentOrNull
                        ?.takeIf { name -> name.isNotBlank() } ?: modelId,
                    type = when {
                        isDecisionModel -> ModelType.DECISION
                        "generateContent" in supportedGenerationMethods -> ModelType.CHAT
                        else -> ModelType.EMBEDDING
                    },
                )
            }
        }

    override suspend fun generateText(
        providerSetting: ProviderSetting.Google,
        messages: List<UIMessage>,
        params: TextGenerationParams,
    ): TextGenerationResult = withContext(Dispatchers.IO) {
        if (providerSetting.usesInteractionsApi()) {
            return@withContext interactionsAPI.generateText(providerSetting, messages, params)
        }

        val requestBody = buildCompletionRequestBody(messages, params)
        val bodyBytes = json.encodeToString(requestBody)

        val (bodyStr, effectiveModel) = executeWithModelFailover(
            providerSetting = providerSetting,
            requestedModelId = params.model.modelId,
            errorPrefix = "Failed to get response",
        ) { effectiveModel ->
            val url = buildGenerateContentUrl(
                providerSetting = providerSetting,
                modelId = effectiveModel,
                stream = false,
            )
            val attemptBodyBytes = bodyBytesForModel(requestBody, bodyBytes, params, effectiveModel)
            Request.Builder()
                .url(url)
                .headers(providerSetting.mergeCustomHeaders(params.customHeaders))
                .configureSessionHeaders(url.toString(), params.sessionId)
                .post(attemptBodyBytes.toRequestBody("application/json".toMediaType()))
                .configureReferHeaders(providerSetting.baseUrl)
                .build()
        }
        val bodyJson = json.parseToJsonElement(bodyStr).jsonObject

        val candidate = bodyJson["candidates"]?.jsonArray?.firstOrNull()?.jsonObject
            ?: error("No candidates in response")
        TextGenerationResult(
            id = Uuid.random().toString(),
            model = effectiveModel,
            message = parseMessage(candidate),
            finishReason = candidate["finishReason"]?.jsonPrimitive?.contentOrNull,
            usage = parseUsageMeta(bodyJson["usageMetadata"] as? JsonObject),
        )
    }

    override suspend fun streamText(
        providerSetting: ProviderSetting.Google,
        messages: List<UIMessage>,
        params: TextGenerationParams,
    ): Flow<StreamChunk> = if (providerSetting.usesInteractionsApi()) {
        interactionsAPI.streamText(providerSetting, messages, params)
    } else {
        streamGenerateContent(providerSetting, messages, params)
    }

    private fun streamGenerateContent(
        providerSetting: ProviderSetting.Google,
        messages: List<UIMessage>,
        params: TextGenerationParams,
    ): Flow<StreamChunk> = callbackFlow {
        val requestBody = buildCompletionRequestBody(messages, params)
        val bodyJsonStr = json.encodeToString(requestBody)

        logRequestBody(TAG, "streamText") { bodyJsonStr }

        val responseId = Uuid.random().toString()
        val useServiceAccount = providerSetting.vertexAI && providerSetting.useServiceAccount
        val maxAttempts = maxKeyAttempts(providerSetting, modelId = params.model.modelId)
        val attemptIndex = AtomicInteger(0)
        val hasEmittedEvent = AtomicBoolean(false)
        val activeEventSource = AtomicReference<EventSource?>(null)
        val activeWatchdog = AtomicReference<Job?>(null)
        val activeStallWatchdog = AtomicReference<Job?>(null)
        val triedCandidates = ConcurrentHashMap.newKeySet<GoogleDispatchCandidate>()
        val scope = this

        fun sendChunks(chunks: Iterable<StreamChunk>) {
            chunks.forEach { chunk ->
                trySend(chunk).onFailure { e ->
                    Log.w(TAG, "onEvent: chunk dropped (${e?.message})")
                }
            }
        }

        val useKeyPool = !useServiceAccount && providerSetting.isKeyPoolEnabled()

        fun launchAttempt() {
            scope.launch {
                val currentAttempt = attemptIndex.get()
                val candidate = when {
                    useServiceAccount -> GoogleDispatchCandidate("", params.model.modelId)
                    !useKeyPool -> GoogleDispatchCandidate(
                        apiKey = parseApiKeys(providerSetting.apiKey).firstOrNull().orEmpty(),
                        modelId = params.model.modelId,
                    )
                    else -> keyRoulette.nextGoogleCandidate(
                        keys = providerSetting.apiKey,
                        requestedModelId = params.model.modelId,
                        excluded = triedCandidates,
                    )
                }
                if (candidate == null) {
                    close(Exception("Failed to get response: all API keys exhausted"))
                    return@launch
                }
                triedCandidates.add(candidate)

                val effectiveModel = candidate.modelId
                val attemptBodyJsonStr = bodyBytesForModel(requestBody, bodyJsonStr, params, effectiveModel)
                val attemptUrl = buildGenerateContentUrl(
                    providerSetting = providerSetting,
                    modelId = effectiveModel,
                    stream = true,
                )
                val signed = try {
                    signRequestWithKey(
                        providerSetting = providerSetting,
                        request = Request.Builder()
                            .url(attemptUrl)
                            .headers(providerSetting.mergeCustomHeaders(params.customHeaders))
                            .configureSessionHeaders(attemptUrl.toString(), params.sessionId)
                            .post(attemptBodyJsonStr.toRequestBody("application/json".toMediaType()))
                            .configureReferHeaders(providerSetting.baseUrl)
                            .build(),
                        key = if (useServiceAccount) null else candidate.apiKey,
                    )
                } catch (e: Throwable) {
                    close(e)
                    return@launch
                }

                if (!scope.isActive) return@launch

                val decoder = GoogleStreamDecoder(responseId, effectiveModel)
                val listenerSuperseded = AtomicBoolean(false)
                val successReported = AtomicBoolean(false)
                val attemptEventSource = AtomicReference<EventSource?>(null)
                val attemptWatchdog = AtomicReference<Job?>(null)
                val attemptStallWatchdog = AtomicReference<Job?>(null)

                fun cancelAttemptWatchdog() {
                    attemptWatchdog.getAndSet(null)?.cancel()
                    attemptStallWatchdog.getAndSet(null)?.cancel()
                }

                fun resetMidStreamStallWatchdog() {
                    if (midStreamStallTimeoutMs <= 0L) return
                    val stallJob = scope.launch {
                        delay(midStreamStallTimeoutMs)
                        if (listenerSuperseded.compareAndSet(false, true)) {
                            if (useKeyPool) {
                                signed.usedKey?.takeIf { it.isNotBlank() }?.let { key ->
                                    keyRoulette.reportGoogleNetworkError(
                                        key = key,
                                        reason = "Mid-stream stall timeout after ${midStreamStallTimeoutMs}ms",
                                        modelId = effectiveModel,
                                    )
                                }
                            }
                            Log.w(
                                TAG,
                                "Stream key/model ($effectiveModel) stalled mid-response >${midStreamStallTimeoutMs}ms, aborting for checkpoint continuation"
                            )
                            attemptEventSource.get()?.cancel()
                            close(IOException("Stream stalled mid-response after ${midStreamStallTimeoutMs}ms"))
                        }
                    }
                    attemptStallWatchdog.getAndSet(stallJob)?.cancel()
                    activeStallWatchdog.getAndSet(stallJob)?.takeIf { it != stallJob }?.cancel()
                }

                val listener = object : EventSourceListener() {
                    override fun onEvent(
                        eventSource: EventSource,
                        id: String?,
                        type: String?,
                        data: String
                    ) {
                        if (listenerSuperseded.get()) return
                        logResponseContent(TAG) { "onEvent: $data" }

                        try {
                            val result = decoder.accept(SseEvent(id = id, event = type, data = data))
                            if (listenerSuperseded.get()) return

                            val hasContent = result.chunks.any {
                                it !is StreamChunk.Usage && it !is StreamChunk.Finish
                            }
                            if (result.completed) {
                                if (!listenerSuperseded.compareAndSet(false, true)) return
                                cancelAttemptWatchdog()
                                if (hasContent) {
                                    hasEmittedEvent.set(true)
                                    if (useKeyPool && successReported.compareAndSet(false, true)) {
                                        signed.usedKey?.takeIf { it.isNotBlank() }?.let {
                                            keyRoulette.reportSuccess(it, effectiveModel)
                                        }
                                    }
                                }
                                if (result.chunks.isNotEmpty()) {
                                    sendChunks(result.chunks)
                                }
                                close()
                            } else {
                                if (hasContent) {
                                    attemptWatchdog.getAndSet(null)?.cancel()
                                    hasEmittedEvent.set(true)
                                    if (useKeyPool && successReported.compareAndSet(false, true)) {
                                        signed.usedKey?.takeIf { it.isNotBlank() }?.let {
                                            keyRoulette.reportSuccess(it, effectiveModel)
                                        }
                                    }
                                }
                                if (result.chunks.isNotEmpty()) {
                                    sendChunks(result.chunks)
                                }
                                if (hasEmittedEvent.get()) {
                                    resetMidStreamStallWatchdog()
                                }
                            }
                        } catch (e: Throwable) {
                            if (!listenerSuperseded.compareAndSet(false, true)) return
                            cancelAttemptWatchdog()

                            val sseErrorCode = if (e is HttpException) extractSseErrorStatusCode(data) else null
                            if (useKeyPool && !signed.usedKey.isNullOrBlank() && sseErrorCode != null) {
                                keyRoulette.reportGoogleError(
                                    key = signed.usedKey,
                                    statusCode = sseErrorCode,
                                    responseBody = data,
                                    modelId = effectiveModel,
                                )
                            }

                            val allowModelFailover = canGoogleModelFailover(params.model.modelId)
                            val canFailover = !hasEmittedEvent.get() &&
                                useKeyPool &&
                                !signed.usedKey.isNullOrBlank() &&
                                e is HttpException &&
                                sseErrorCode != null &&
                                isGoogleFailoverStatusCode(sseErrorCode, allowModelFailover) &&
                                currentAttempt + 1 < maxAttempts &&
                                keyRoulette.nextGoogleCandidate(
                                    keys = providerSetting.apiKey,
                                    requestedModelId = params.model.modelId,
                                    excluded = triedCandidates,
                                ) != null

                            if (canFailover) {
                                attemptIndex.incrementAndGet()
                                Log.w(
                                    TAG,
                                    "Stream key/model ($effectiveModel) emitted SSE error HTTP $sseErrorCode before content, failing over (${currentAttempt + 2}/$maxAttempts)"
                                )
                                attemptEventSource.get()?.cancel()
                                launchAttempt()
                                return
                            }

                            Log.e(TAG, "Failed to parse stream event: $data", e)
                            close(e)
                        }
                    }

                    override fun onFailure(
                        eventSource: EventSource,
                        t: Throwable?,
                        response: Response?
                    ) {
                        if (!listenerSuperseded.compareAndSet(false, true)) return
                        cancelAttemptWatchdog()
                        var exception = t
                        val bodyStr = response?.body?.stringSafe()

                        if (useKeyPool && !signed.usedKey.isNullOrBlank()) {
                            if (response != null) {
                                keyRoulette.reportGoogleError(
                                    key = signed.usedKey,
                                    statusCode = response.code,
                                    retryAfterHeader = response.header("Retry-After"),
                                    responseBody = bodyStr,
                                    modelId = effectiveModel,
                                )
                            } else if (t != null && !hasEmittedEvent.get()) {
                                keyRoulette.reportGoogleNetworkError(
                                    key = signed.usedKey,
                                    reason = t.message,
                                    modelId = effectiveModel,
                                )
                            }
                        }

                        val hasMoreCandidates = useKeyPool &&
                            currentAttempt + 1 < maxAttempts &&
                            keyRoulette.nextGoogleCandidate(
                                keys = providerSetting.apiKey,
                                requestedModelId = params.model.modelId,
                                excluded = triedCandidates,
                            ) != null

                        val allowModelFailover = canGoogleModelFailover(params.model.modelId)
                        val isFailoverTrigger = (response != null && isGoogleFailoverStatusCode(response.code, allowModelFailover)) ||
                            (response == null && t != null)
                        val canFailover = !hasEmittedEvent.get() &&
                            !signed.usedKey.isNullOrBlank() &&
                            isFailoverTrigger &&
                            hasMoreCandidates

                        if (canFailover) {
                            attemptIndex.incrementAndGet()
                            val reason = response?.let { "HTTP ${it.code}" } ?: (t?.message ?: "network error")
                            Log.w(
                                TAG,
                                "Stream key/model ($effectiveModel) failed with $reason, failing over (${currentAttempt + 2}/$maxAttempts)"
                            )
                            launchAttempt()
                            return
                        }

                        t?.printStackTrace()
                        println("[onFailure] 发生错误: ${t?.message}")

                        try {
                            if (t == null && response != null) {
                                if (!bodyStr.isNullOrBlank()) {
                                    val detail = try {
                                        json.parseToJsonElement(bodyStr).parseErrorDetail().message ?: "Unknown error"
                                    } catch (_: Throwable) {
                                        bodyStr.take(300)
                                    }
                                    exception = HttpException("HTTP ${response.code}: $detail")
                                } else {
                                    exception = HttpException("Unknown error: ${response.code}")
                                }
                            }
                        } catch (e: Throwable) {
                            Log.w(TAG, "onFailure: failed to parse from $bodyStr", e)
                            exception = HttpException("HTTP ${response?.code ?: 0}: ${e.message ?: "Stream failed"}")
                        } finally {
                            close(exception ?: Exception("Stream failed"))
                        }
                    }

                    override fun onClosed(eventSource: EventSource) {
                        if (!listenerSuperseded.compareAndSet(false, true)) return
                        cancelAttemptWatchdog()
                        println("[onClosed] 连接已关闭")
                        sendChunks(decoder.onClosed())
                        close()
                    }
                }

                val eventSource = client.newEventSource(signed.request, listener)
                attemptEventSource.set(eventSource)
                activeEventSource.getAndSet(eventSource)?.cancel()

                val watchdog = if (useKeyPool && firstEventTimeoutMs > 0L && !signed.usedKey.isNullOrBlank()) {
                    scope.launch {
                        delay(firstEventTimeoutMs)
                        if (hasEmittedEvent.get() || listenerSuperseded.get()) return@launch
                        val hasMoreCandidates = currentAttempt + 1 < maxAttempts &&
                            keyRoulette.nextGoogleCandidate(
                                keys = providerSetting.apiKey,
                                requestedModelId = params.model.modelId,
                                excluded = triedCandidates,
                            ) != null
                        if (hasMoreCandidates && listenerSuperseded.compareAndSet(false, true)) {
                            keyRoulette.reportGoogleNetworkError(
                                key = signed.usedKey,
                                reason = "First-token timeout after ${firstEventTimeoutMs}ms",
                                modelId = effectiveModel,
                            )
                            attemptIndex.incrementAndGet()
                            Log.w(
                                TAG,
                                "Stream key/model ($effectiveModel) stalled >${firstEventTimeoutMs}ms before first token, failing over (${currentAttempt + 2}/$maxAttempts)"
                            )
                            attemptEventSource.get()?.cancel()
                            launchAttempt()
                        }
                    }
                } else {
                    null
                }
                attemptWatchdog.set(watchdog)
                activeWatchdog.getAndSet(watchdog)?.cancel()
                if (hasEmittedEvent.get() || listenerSuperseded.get()) {
                    watchdog?.cancel()
                }
            }
        }

        launchAttempt()

        awaitClose {
            println("[awaitClose] 关闭eventSource")
            activeWatchdog.getAndSet(null)?.cancel()
            activeStallWatchdog.getAndSet(null)?.cancel()
            activeEventSource.get()?.cancel()
        }
        // trySend 在缓冲满时会静默丢弃 delta，导致回复中间缺字 (#1295)，因此缓冲必须无界
    }.buffer(Channel.UNLIMITED).flowOn(Dispatchers.IO)

    private fun buildCompletionRequestBody(
        messages: List<UIMessage>,
        params: TextGenerationParams
    ): JsonObject = buildJsonObject {
        // System message if available
        val systemMessage = messages.firstOrNull { it.role == MessageRole.SYSTEM }
        if (systemMessage != null &&
            !params.model.outputModalities.contains(Modality.IMAGE) &&
            !params.systemPromptInChat
        ) {
            put("systemInstruction", buildJsonObject {
                putJsonArray("parts") {
                    add(buildJsonObject {
                        put(
                            "text",
                            systemMessage.parts.filterIsInstance<UIMessagePart.Text>()
                                .joinToString("\n\n") { it.text })
                    })
                }
            })
        }

        // Generation config
        put("generationConfig", buildJsonObject {
            if (params.temperature != null) put("temperature", params.temperature)
            if (params.topP != null) put("topP", params.topP)
            if (params.topK != null) put("topK", params.topK)
            if (params.maxTokens != null) put("maxOutputTokens", params.maxTokens)
            if (params.model.outputModalities.contains(Modality.IMAGE)) {
                put("responseModalities", buildJsonArray {
                    add(JsonPrimitive("TEXT"))
                    add(JsonPrimitive("IMAGE"))
                })
            }
            if (params.model.abilities.contains(ModelAbility.REASONING)) {
                put("thinkingConfig", buildGoogleThinkingConfig(params.model.modelId, params))
            }
        })

        // Contents (user messages)
        put(
            "contents",
            buildContents(
                messages = messages,
                systemPromptInChat = params.systemPromptInChat,
                imageOutput = params.model.outputModalities.contains(Modality.IMAGE),
            )
        )

        // Client function tools and model built-in tools share the same array.
        val useFunctionTools =
            params.tools.isNotEmpty() && params.model.abilities.contains(ModelAbility.TOOL)
        val useBuiltInTools = params.model.tools.any {
            it == BuiltInTools.Search || it == BuiltInTools.UrlContext
        }
        if (useFunctionTools || useBuiltInTools) {
            putJsonArray("tools") {
                if (useFunctionTools) {
                    add(buildJsonObject {
                        putJsonArray("functionDeclarations") {
                            params.tools.forEach { tool ->
                                add(buildJsonObject {
                                    put("name", JsonPrimitive(tool.name))
                                    put("description", JsonPrimitive(tool.description))
                                    put(
                                        key = "parameters",
                                        element = json.encodeToJsonElement(tool.parameters())
                                            .removeElements(
                                                listOf(
                                                    "const",
                                                    "exclusiveMaximum",
                                                    "exclusiveMinimum",
                                                    "format",
                                                    "additionalProperties",
                                                    "propertyNames",
                                                    "enum",
                                                )
                                            )
                                    )
                                })
                            }
                        }
                    })
                }
                params.model.tools.forEach { builtInTool ->
                    when (builtInTool) {
                        BuiltInTools.Search -> {
                            add(buildJsonObject {
                                put("googleSearch", buildJsonObject {})
                            })
                        }

                        BuiltInTools.UrlContext -> {
                            add(buildJsonObject {
                                put("urlContext", buildJsonObject {})
                            })
                        }

                        else -> {}
                    }
                }
            }
        }
        if (useFunctionTools && useBuiltInTools) {
            put("toolConfig", buildJsonObject {
                put("includeServerSideToolInvocations", true)
            })
        }

        // Safety Settings
        putJsonArray("safetySettings") {
            add(buildJsonObject {
                put("category", "HARM_CATEGORY_HARASSMENT")
                put("threshold", "OFF")
            })
            add(buildJsonObject {
                put("category", "HARM_CATEGORY_HATE_SPEECH")
                put("threshold", "OFF")
            })
            add(buildJsonObject {
                put("category", "HARM_CATEGORY_SEXUALLY_EXPLICIT")
                put("threshold", "OFF")
            })
            add(buildJsonObject {
                put("category", "HARM_CATEGORY_DANGEROUS_CONTENT")
                put("threshold", "OFF")
            })
            add(buildJsonObject {
                put("category", "HARM_CATEGORY_CIVIC_INTEGRITY")
                put("threshold", "OFF")
            })
        }
    }.mergeCustomBody(params.customBody)

    private fun commonRoleToGoogleRole(role: MessageRole): String {
        return when (role) {
            MessageRole.USER -> "user"
            MessageRole.SYSTEM -> "system"
            MessageRole.ASSISTANT -> "model"
            MessageRole.TOOL -> "user" // google api中, tool结果是用户role发送的
        }
    }

    private fun googleRoleToCommonRole(role: String): MessageRole {
        return when (role) {
            "user" -> MessageRole.USER
            "system" -> MessageRole.SYSTEM
            "model" -> MessageRole.ASSISTANT
            else -> error("Unknown role $role")
        }
    }

    private fun parseMessage(message: JsonObject): UIMessage {
        val role = googleRoleToCommonRole(
            message["role"]?.jsonPrimitive?.contentOrNull ?: "model"
        )
        val content = message["content"]?.jsonObject ?: error("No content")
        val parts = parseMessageParts(content["parts"]?.jsonArray)

        val groundingMetadata = message["groundingMetadata"]?.jsonObject
        logResponseContent(TAG) { "parseMessage: $groundingMetadata" }
        val annotations = parseSearchGroundingMetadata(groundingMetadata)

        return UIMessage(
            role = role,
            parts = parts,
            annotations = annotations
        )
    }

    private fun parseSearchGroundingMetadata(jsonObject: JsonObject?): List<UIMessageAnnotation> {
        if (jsonObject == null) return emptyList()
        val groundingChunks = jsonObject["groundingChunks"]?.jsonArray ?: emptyList()
        val chunks = groundingChunks.mapNotNull { chunk ->
            val web = chunk.jsonObject["web"]?.jsonObject ?: return@mapNotNull null
            val uri = web["uri"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
            val title = web["title"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
            UIMessageAnnotation.UrlCitation(
                title = title,
                url = uri
            )
        }
        logResponseContent(TAG) { "parseSearchGroundingMetadata: $chunks" }
        return chunks
    }

    private fun parseMessageParts(parts: JsonArray?): List<UIMessagePart> = buildList {
        parts.orEmpty().forEachIndexed { index, element ->
            val part = parseMessagePart(element.jsonObject, index) ?: return@forEachIndexed
            if (part is UIMessagePart.Text && part.text.isEmpty() && part.metadata != null) {
                // 不带文本的签名 part：挂到前一个还没有签名的文本/思考 part 上，否则单独保留
                val previous = lastOrNull()
                when {
                    previous is UIMessagePart.Text && previous.metadata == null ->
                        set(lastIndex, previous.copy(metadata = part.metadata))

                    previous is UIMessagePart.Reasoning && previous.metadata == null ->
                        set(lastIndex, previous.copy(metadata = part.metadata))

                    else -> add(part)
                }
                return@forEachIndexed
            }
            if (part !is UIMessagePart.ServerTool) {
                add(part)
                return@forEachIndexed
            }

            val existingIndex = indexOfFirst {
                it is UIMessagePart.ServerTool && it.toolCallId == part.toolCallId
            }
            if (existingIndex < 0) {
                add(part)
            } else {
                val existing = get(existingIndex) as UIMessagePart.ServerTool
                set(
                    existingIndex, existing.copy(
                        toolName = part.toolName.ifBlank { existing.toolName },
                        input = part.input ?: existing.input,
                        output = part.output ?: existing.output,
                        status = if (part.isFinished) part.status else existing.status,
                        metadata = mergeGoogleMetadata(existing.metadata, part.metadata),
                    )
                )
            }
        }
    }

    private fun parseMessagePart(jsonObject: JsonObject, index: Int): UIMessagePart? {
        return when {
            jsonObject.containsKey("text") -> {
                val thought = jsonObject["thought"]?.jsonPrimitive?.booleanOrNull ?: false
                val text = jsonObject["text"]?.jsonPrimitive?.content ?: ""
                if (thought) UIMessagePart.Reasoning(
                    reasoning = text,
                    createdAt = Clock.System.now(),
                    finishedAt = null,
                    metadata = jsonObject.toGoogleThoughtMetadata(),
                ) else UIMessagePart.Text(
                    text = text,
                    metadata = jsonObject.toGoogleThoughtMetadata(),
                )
            }

            jsonObject.containsKey("functionCall") -> {
                val functionCall = jsonObject["functionCall"]!!.jsonObject
                val toolCallId = functionCall["id"]?.jsonPrimitive?.contentOrNull
                    ?: Uuid.random().toString()
                UIMessagePart.Tool(
                    toolCallId = toolCallId,
                    toolName = functionCall["name"]!!.jsonPrimitive.content,
                    input = json.encodeToString(functionCall["args"]),
                    output = emptyList(),
                    metadata = GoogleThoughtMetadata(
                        thoughtSignature = jsonObject["thoughtSignature"]?.jsonPrimitive?.contentOrNull,
                    ).toMetadata()
                )
            }

            jsonObject.containsKey("toolCall") -> {
                val toolCall = jsonObject["toolCall"]!!.jsonObject
                UIMessagePart.ServerTool(
                    toolCallId = toolCall["id"]?.jsonPrimitive?.contentOrNull
                        ?: Uuid.random().toString(),
                    toolName = toolCall["toolType"]?.jsonPrimitive?.contentOrNull ?: "",
                    input = toolCall["args"],
                    status = ServerToolStatus.IN_PROGRESS,
                    metadata = ServerToolMetadata(
                        protocol = ServerToolProtocol.GOOGLE_GENERATE_CONTENT,
                        call = jsonObject,
                        callIndex = index,
                    ).toMetadata(),
                )
            }

            jsonObject.containsKey("toolResponse") -> {
                val toolResponse = jsonObject["toolResponse"]!!.jsonObject
                UIMessagePart.ServerTool(
                    toolCallId = toolResponse["id"]?.jsonPrimitive?.contentOrNull
                        ?: Uuid.random().toString(),
                    toolName = toolResponse["toolType"]?.jsonPrimitive?.contentOrNull ?: "",
                    output = toolResponse["response"],
                    status = ServerToolStatus.COMPLETED,
                    metadata = ServerToolMetadata(
                        protocol = ServerToolProtocol.GOOGLE_GENERATE_CONTENT,
                        result = jsonObject,
                        resultIndex = index,
                    ).toMetadata(),
                )
            }

            jsonObject.containsKey("inlineData") -> {
                val inlineData = jsonObject["inlineData"]!!.jsonObject
                val mime = inlineData["mimeType"]?.jsonPrimitive?.content ?: "image/png"
                val data = inlineData["data"]?.jsonPrimitive?.content ?: ""
                val thought = jsonObject["thought"]?.jsonPrimitive?.booleanOrNull ?: false
                val thoughtSignature = jsonObject["thoughtSignature"]?.jsonPrimitive?.contentOrNull
                require(mime.startsWith("image/")) {
                    "Only image mime type is supported"
                }
                // 如果是思考过程中的草稿图，直接忽略
                if (thought) {
                    return UIMessagePart.Reasoning(
                        reasoning = "[Draft Image]\n",
                        createdAt = Clock.System.now(),
                        finishedAt = null
                    )
                }
                UIMessagePart.Image(
                    url = "data:$mime;base64,$data",
                    metadata = GoogleThoughtMetadata(thoughtSignature = thoughtSignature)
                        .takeIf { thoughtSignature != null }
                        ?.toMetadata()
                )
            }

            // Gemini 可能单独下发只含 thoughtSignature 的 part
            jsonObject.containsKey("thoughtSignature") -> UIMessagePart.Text(
                text = "",
                metadata = jsonObject.toGoogleThoughtMetadata(),
            )

            // 未知 part 直接跳过，避免整次请求失败
            else -> null
        }
    }

    @JvmOverloads
    private fun buildContents(
        messages: List<UIMessage>,
        systemPromptInChat: Boolean = false,
        imageOutput: Boolean = false,
    ): JsonArray {
        val firstSystemMessage = messages.firstOrNull { it.role == MessageRole.SYSTEM }
        return buildJsonArray {
            var ackInserted = false
            messages.forEach { message ->
                if (message.role == MessageRole.SYSTEM) {
                    if (imageOutput) return@forEach
                    if (!systemPromptInChat) {
                        // 首条 SYSTEM 已写入顶层 systemInstruction；中部 SYSTEM（记忆向量注入/世界书等）
                        // 在 Gemini contents 中转为 user 轮原位保留，避免被静默丢弃
                        if (message === firstSystemMessage) return@forEach
                        addSystemAsUserTurn(message)
                        return@forEach
                    }
                    addSystemAsUserTurn(message)
                    if (!ackInserted) {
                        ackInserted = true
                        add(buildJsonObject {
                            put("role", "model")
                            putJsonArray("parts") {
                                add(buildJsonObject { put("text", "Understood.") })
                            }
                        })
                    }
                    return@forEach
                }
                if (!message.isValidToUpload()) return@forEach
                if (message.role == MessageRole.ASSISTANT) {
                    addModelMessage(message)
                } else {
                    addUserMessage(message)
                }
            }
        }.let(::mergeConsecutiveUserTurns)
    }

    /**
     * Gemini 要求 contents 中 user/model 严格交替，连续 user 轮会触发 400。
     * 中部 SYSTEM 转 user 轮（如尾部向量记忆注入）后若与相邻 user 轮（含图片/音视频 inlineData 等多模态 part）
     * 相接，直接合并两轮 parts 数组保证请求合法。
     */
    private fun mergeConsecutiveUserTurns(contents: JsonArray): JsonArray {
        val items = contents.map { it.jsonObject }.toMutableList()
        var index = 1
        while (index < items.size) {
            val current = items[index]
            val previous = items[index - 1]
            val isConsecutiveUser = previous["role"]?.jsonPrimitive?.contentOrNull == "user" &&
                current["role"]?.jsonPrimitive?.contentOrNull == "user"
            if (!isConsecutiveUser) {
                index++
                continue
            }
            val prevParts = previous["parts"]?.jsonArray.orEmpty()
            val currParts = current["parts"]?.jsonArray.orEmpty()
            items[index - 1] = buildJsonObject {
                put("role", "user")
                put("parts", JsonArray(prevParts + currParts))
            }
            items.removeAt(index)
        }
        return JsonArray(items)
    }

    private fun JsonArrayBuilder.addSystemAsUserTurn(message: UIMessage) {
        val textParts = message.parts.filterIsInstance<UIMessagePart.Text>()
            .filter { it.text.isNotBlank() }
        if (textParts.isEmpty()) return
        add(buildJsonObject {
            put("role", "user")
            putJsonArray("parts") {
                textParts.forEach { part ->
                    add(buildJsonObject { put("text", part.text) })
                }
            }
        })
    }

    private fun JsonArrayBuilder.addModelMessage(message: UIMessage) {
        val groups = groupPartsByToolBoundary(message.parts)
        val partsBuffer = mutableListOf<JsonObject>()

        for (group in groups) {
            when (group) {
                is PartGroup.Content -> {
                    group.parts.flatMap { it.toGoogleParts() }.forEach { partsBuffer.add(it) }
                }

                is PartGroup.Tools -> {
                    // 添加 functionCall 到 parts 缓冲
                    group.tools.forEach { partsBuffer.add(it.toFunctionCallPart()) }

                    // 输出 model 消息
                    add(buildJsonObject {
                        put("role", "model")
                        putJsonArray("parts") { partsBuffer.forEach { add(it) } }
                    })
                    partsBuffer.clear()

                    // 紧跟 functionResponse
                    add(buildJsonObject {
                        put("role", "user")
                        putJsonArray("parts") {
                            group.tools.forEach { add(it.toFunctionResponsePart()) }
                        }
                    })
                }
            }
        }

        // 输出剩余内容
        if (partsBuffer.isNotEmpty()) {
            add(buildJsonObject {
                put("role", "model")
                putJsonArray("parts") { partsBuffer.forEach { add(it) } }
            })
        }
    }

    private fun JsonArrayBuilder.addUserMessage(message: UIMessage) {
        add(buildJsonObject {
            put("role", commonRoleToGoogleRole(message.role))
            putJsonArray("parts") {
                message.parts.flatMap { it.toGoogleParts() }.forEach { add(it) }
            }
        })
    }

    private fun UIMessagePart.toGoogleParts(): List<JsonObject> = when (this) {
        is UIMessagePart.ServerTool -> toGoogleServerToolParts()
        else -> listOfNotNull(toGooglePart())
    }

    private fun UIMessagePart.toGooglePart(): JsonObject? = when (this) {
        is UIMessagePart.Text -> {
            val thoughtSignature = metadataAs<GoogleThoughtMetadata>()?.thoughtSignature
            buildJsonObject {
                put("text", text)
                thoughtSignature?.let { put("thoughtSignature", it) }
            }
        }

        is UIMessagePart.Reasoning -> {
            val thoughtSignature = metadataAs<GoogleThoughtMetadata>()?.thoughtSignature
            buildJsonObject {
                put("text", reasoning)
                put("thought", true)
                thoughtSignature?.let { put("thoughtSignature", it) }
            }
        }

        is UIMessagePart.Image -> {
            encodeBase64(false).getOrNull()?.let { encoded ->
                buildJsonObject {
                    put("inlineData", buildJsonObject {
                        put("mimeType", encoded.mimeType)
                        put("data", encoded.base64)
                    })
                    metadataAs<GoogleThoughtMetadata>()?.thoughtSignature?.let {
                        put("thoughtSignature", it)
                    }
                }
            }
        }

        is UIMessagePart.Video -> {
            encodeBase64(false).getOrNull()?.let { base64Data ->
                buildJsonObject {
                    put("inlineData", buildJsonObject {
                        put("mimeType", "video/mp4")
                        put("data", base64Data)
                    })
                }
            }
        }

        is UIMessagePart.Audio -> {
            encodeBase64(false).getOrNull()?.let { base64Data ->
                buildJsonObject {
                    put("inlineData", buildJsonObject {
                        put("mimeType", "audio/mp3")
                        put("data", base64Data)
                    })
                }
            }
        }

        else -> null
    }

    private fun UIMessagePart.Tool.toFunctionCallPart() = buildJsonObject {
        put("functionCall", buildJsonObject {
            put("name", toolName)
            put("args", inputAsJson())
            put("id", toolCallId)
        })
        metadataAs<GoogleThoughtMetadata>()?.thoughtSignature?.let {
            put("thoughtSignature", it)
        }
    }

    private fun UIMessagePart.Tool.toFunctionResponsePart() = buildJsonObject {
            put("functionResponse", buildJsonObject {
                put("name", toolName)
                put("id", toolCallId)

                // 1. 拆分出纯文本部分
                val textParts = output.filterIsInstance<UIMessagePart.Text>()
                
                // 2. 提取所有的多模态(图片/视频/音频)，并直接转为 Google 要求的格式
                // 过滤出最终包含 inlineData 的数据块
                val mediaGoogleParts = output
                    .filter { it !is UIMessagePart.Text }
                    .mapNotNull { it.toGooglePart() }
                    .filter { it.containsKey("inlineData") } 

                // 3. 构建给模型看的结构化 response 节点
                put("response", buildJsonObject {
                    // 处理文本结果
                    if (textParts.isNotEmpty()) {
                        put(
                            "result", 
                            textParts.joinToString("\n") { it.text }
                        )
                    } else if (mediaGoogleParts.isEmpty()) {
                        // 如果工具啥都没返回，给个兜底成功状态
                        put("result", " ")
                    }

                    // 处理媒体数据（图片、音频、视频），打上 $ref 标签
                    mediaGoogleParts.forEachIndexed { index, _ ->
                        val refName = "media_ref_$index"
                        put(refName, buildJsonObject {
                            put("\$ref", refName)
                        })
                    }
                })

                // 4. 将真实的 Base64 多媒体数据挂载到 parts 中，并建立指针绑定
                if (mediaGoogleParts.isNotEmpty()) {
                    putJsonArray("parts") {
                        mediaGoogleParts.forEachIndexed { index, googlePart ->
                            val refName = "media_ref_$index"
                            val inlineData = googlePart["inlineData"]!!.jsonObject

                            add(buildJsonObject {
                                // 重新组装 inlineData，并在内部注入 displayName
                                put("inlineData", buildJsonObject {
                                    // 复制原有的 mimeType 和 data
                                    inlineData.forEach { (k, v) -> put(k, v) }
                                    // 添加能够让 $ref 认出它的唯一名称
                                    put("displayName", refName)
                                })
                                
                                // 保留可能存在的其他字段
                                googlePart.forEach { (k, v) ->
                                    if (k != "inlineData") put(k, v)
                                }
                            })
                        }
                    }
                }
            })
        }

    private fun UIMessagePart.ServerTool.toGoogleServerToolParts(): List<JsonObject> {
        val metadata = metadataAs<ServerToolMetadata>()
        val protocol = metadata?.protocol
        if (protocol != null && protocol != ServerToolProtocol.GOOGLE_GENERATE_CONTENT) {
            return emptyList()
        }

        return buildList {
            metadata?.call?.let(::add)
            metadata?.result?.let(::add)
        }
    }

    private fun JsonObject.toGoogleThoughtMetadata() =
        this["thoughtSignature"]?.jsonPrimitive?.contentOrNull?.let {
            GoogleThoughtMetadata(thoughtSignature = it).toMetadata()
        }

    private fun mergeGoogleMetadata(first: JsonObject?, second: JsonObject?): JsonObject? = when {
        first == null -> second
        second == null -> first
        else -> JsonObject(first + second)
    }

    private fun parseUsageMeta(jsonObject: JsonObject?): TokenUsage? {
        if (jsonObject == null) {
            return null
        }
        val promptTokens = jsonObject["promptTokenCount"]?.jsonPrimitiveOrNull?.intOrNull ?: 0
        val thoughtTokens = jsonObject["thoughtsTokenCount"]?.jsonPrimitiveOrNull?.intOrNull ?: 0
        val cachedTokens = jsonObject["cachedContentTokenCount"]?.jsonPrimitiveOrNull?.intOrNull ?: 0
        val candidatesTokens = jsonObject["candidatesTokenCount"]?.jsonPrimitiveOrNull?.intOrNull ?: 0
        val totalTokens = jsonObject["totalTokenCount"]?.jsonPrimitiveOrNull?.intOrNull ?: 0
        return TokenUsage(
            promptTokens = promptTokens,
            completionTokens = candidatesTokens + thoughtTokens,
            totalTokens = totalTokens,
            cachedTokens = cachedTokens
        )
    }

    override suspend fun generateEmbedding(
        providerSetting: ProviderSetting.Google,
        params: EmbeddingGenerationParams,
    ): EmbeddingGenerationResult = withContext(Dispatchers.IO) {
        require(params.input.isNotEmpty()) { "Embedding input cannot be empty" }
        val rawModelId = params.model.modelId.removePrefix("models/")
        val allEmbeddings = mutableListOf<List<Float>>()

        // Gemini Developer API batchEmbedContents 单批最多 100 条
        val indexedInputs = params.input.mapIndexed { idx, text ->
            text to params.titles.getOrNull(idx)
        }
        indexedInputs.chunked(100).forEach { chunk ->
            val isSingle = chunk.size == 1
            val path = if (isSingle) {
                if (providerSetting.vertexAI) {
                    "publishers/google/models/$rawModelId:embedContent"
                } else {
                    "models/$rawModelId:embedContent"
                }
            } else {
                if (providerSetting.vertexAI) {
                    "publishers/google/models/$rawModelId:batchEmbedContents"
                } else {
                    "models/$rawModelId:batchEmbedContents"
                }
            }
            val url = buildUrl(providerSetting = providerSetting, path = path)
            val requestBody = if (isSingle) {
                buildEmbedContentRequestBody(
                    modelId = rawModelId,
                    text = chunk.first().first,
                    taskType = params.taskType,
                    title = chunk.first().second,
                    dimensions = params.dimensions,
                )
            } else {
                buildBatchEmbedContentsRequestBody(
                    modelId = rawModelId,
                    texts = chunk.map { it.first },
                    taskType = params.taskType,
                    titles = chunk.map { it.second },
                    dimensions = params.dimensions,
                )
            }
            val bodyBytes = json.encodeToString(requestBody)
            logRequestBody(TAG, "generateEmbedding") { bodyBytes }

            val auxKeys = providerSetting.effectiveAuxKeys()
            val bodyStr = executeWithKeyFailover(
                providerSetting = providerSetting,
                sessionId = null,
                modelId = params.model.modelId,
                keysOverride = auxKeys,
                rotationModeOverride = KeyRotationMode.SEQUENTIAL,
                errorPrefix = "Failed to generate embedding",
            ) {
                Request.Builder()
                    .url(url)
                    .headers(providerSetting.mergeCustomHeaders(params.customHeaders))
                    .post(bodyBytes.toRequestBody("application/json".toMediaType()))
                    .configureReferHeaders(providerSetting.baseUrl)
                    .build()
            }
            val bodyJson = json.parseToJsonElement(bodyStr).jsonObject
            if (isSingle) {
                allEmbeddings.add(parseEmbedContentResponse(bodyJson))
            } else {
                allEmbeddings.addAll(parseBatchEmbedContentsResponse(bodyJson))
            }
        }

        EmbeddingGenerationResult(
            model = params.model.modelId,
            embeddings = allEmbeddings,
        )
    }

    internal fun buildEmbedContentRequestBody(
        modelId: String,
        text: String,
        taskType: EmbeddingTaskType? = null,
        title: String? = null,
        dimensions: Int? = null,
    ): JsonObject {
        val modelResource = "models/${modelId.removePrefix("models/")}"
        return buildJsonObject {
            put("model", modelResource)
            put("content", buildJsonObject {
                putJsonArray("parts") {
                    add(buildJsonObject { put("text", text) })
                }
            })
            taskType?.let { put("taskType", it.name) }
            // Google REST 规范：title 仅在 taskType == RETRIEVAL_DOCUMENT 时有效
            if (taskType == EmbeddingTaskType.RETRIEVAL_DOCUMENT && !title.isNullOrBlank()) {
                put("title", title)
            }
            dimensions?.let { put("outputDimensionality", it) }
        }
    }

    internal fun buildBatchEmbedContentsRequestBody(
        modelId: String,
        texts: List<String>,
        taskType: EmbeddingTaskType? = null,
        titles: List<String?> = emptyList(),
        dimensions: Int? = null,
    ): JsonObject {
        return buildJsonObject {
            putJsonArray("requests") {
                texts.forEachIndexed { idx, text ->
                    add(
                        buildEmbedContentRequestBody(
                            modelId = modelId,
                            text = text,
                            taskType = taskType,
                            title = titles.getOrNull(idx),
                            dimensions = dimensions,
                        )
                    )
                }
            }
        }
    }

    internal fun parseEmbedContentResponse(bodyJson: JsonObject): List<Float> =
        bodyJson["embedding"]?.jsonObject?.get("values")?.jsonArray
            ?.map { it.jsonPrimitive.content.toFloat() }
            ?: error("No embedding values in response")

    internal fun parseBatchEmbedContentsResponse(bodyJson: JsonObject): List<List<Float>> =
        bodyJson["embeddings"]?.jsonArray?.map { item ->
            item.jsonObject["values"]?.jsonArray
                ?.map { it.jsonPrimitive.content.toFloat() }
                ?: error("No embedding values in batch response")
        } ?: error("No embeddings in batch response")

    override suspend fun evaluateDecisions(
        providerSetting: ProviderSetting.Google,
        params: DecisionGenerationParams,
    ): DecisionGenerationResult = withContext(Dispatchers.IO) {
        val requestBody = buildDecisionsRequestBody(params)
        val bodyBytes = json.encodeToString(requestBody)
        val url = buildUrl(providerSetting = providerSetting, path = "decisions")
        logRequestBody(TAG, "evaluateDecisions") { bodyBytes }

        val auxKeys = providerSetting.effectiveAuxKeys()
        val bodyStr = executeWithKeyFailover(
            providerSetting = providerSetting,
            sessionId = null,
            modelId = params.model.modelId,
            keysOverride = auxKeys,
            rotationModeOverride = KeyRotationMode.SEQUENTIAL,
            errorPrefix = "Failed to evaluate decisions",
        ) {
            Request.Builder()
                .url(url)
                .headers(providerSetting.mergeCustomHeaders(params.customHeaders))
                .post(bodyBytes.toRequestBody("application/json".toMediaType()))
                .configureReferHeaders(providerSetting.baseUrl)
                .build()
        }
        val bodyJson = json.parseToJsonElement(bodyStr).jsonObject
        parseDecisionsResponse(bodyJson)
    }

    internal fun buildDecisionsRequestBody(params: DecisionGenerationParams): JsonObject = buildJsonObject {
        put("model", params.model.modelId)
        put("input", params.input)
        put("questions", buildJsonObject {
            params.questions.forEach { (key, question) ->
                put(key, buildJsonObject {
                    when (question) {
                        is DecisionQuestion.Score -> {
                            put("type", "score")
                            put("instructions", question.instructions)
                            putJsonArray("criteria") {
                                question.criteria.forEach { add(JsonPrimitive(it)) }
                            }
                        }

                        is DecisionQuestion.Noul -> {
                            put("type", "noul")
                            put("instructions", question.instructions)
                            if (question.trueDescription != null || question.falseDescription != null) {
                                put("criteria", buildJsonObject {
                                    question.trueDescription?.let { put("true_description", it) }
                                    question.falseDescription?.let { put("false_description", it) }
                                })
                            }
                        }
                    }
                })
            }
        })
    }.mergeCustomBody(params.customBody)

    internal fun parseDecisionsResponse(bodyJson: JsonObject): DecisionGenerationResult {
        val answers = bodyJson["answers"]?.jsonObject?.entries?.associate { (key, value) ->
            val obj = value.jsonObject
            key to DecisionAnswer(
                score = obj["score"]?.jsonPrimitiveOrNull?.doubleOrNull,
                noulScore = obj["noul_score"]?.jsonPrimitiveOrNull?.doubleOrNull,
                confidence = obj["confidence"]?.jsonPrimitiveOrNull?.doubleOrNull,
            )
        }.orEmpty()
        val usage = parseUsageMeta(bodyJson["usageMetadata"] as? JsonObject)
            ?: (bodyJson["usage"] as? JsonObject)?.let { usageObj ->
                val prompt = usageObj["total_input_tokens"]?.jsonPrimitiveOrNull?.intOrNull
                    ?: usageObj["prompt_tokens"]?.jsonPrimitiveOrNull?.intOrNull
                    ?: usageObj["input_tokens"]?.jsonPrimitiveOrNull?.intOrNull
                    ?: 0
                val completion = usageObj["total_output_tokens"]?.jsonPrimitiveOrNull?.intOrNull
                    ?: usageObj["completion_tokens"]?.jsonPrimitiveOrNull?.intOrNull
                    ?: usageObj["output_tokens"]?.jsonPrimitiveOrNull?.intOrNull
                    ?: 0
                val total = usageObj["total_tokens"]?.jsonPrimitiveOrNull?.intOrNull ?: (prompt + completion)
                if (prompt > 0 || completion > 0 || total > 0) {
                    TokenUsage(promptTokens = prompt, completionTokens = completion, totalTokens = total)
                } else {
                    null
                }
            }
        return DecisionGenerationResult(answers = answers, usage = usage)
    }
}
