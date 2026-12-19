package me.rerere.rikkahub.data.ai.transformers

import android.content.Context
import android.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import me.rerere.ai.core.MessageRole
import me.rerere.ai.core.ReasoningLevel
import me.rerere.ai.provider.DecisionGenerationParams
import me.rerere.ai.provider.DecisionQuestion
import me.rerere.ai.provider.EmbeddingGenerationParams
import me.rerere.ai.provider.EmbeddingTaskType
import me.rerere.ai.provider.Model
import me.rerere.ai.provider.ModelType
import me.rerere.ai.provider.Provider
import me.rerere.ai.provider.ProviderManager
import me.rerere.ai.provider.ProviderSetting
import me.rerere.ai.provider.TextGenerationParams
import me.rerere.ai.ui.UIMessage
import me.rerere.rikkahub.R
import me.rerere.rikkahub.data.ai.UsageRecorder
import me.rerere.rikkahub.data.ai.UsageSource
import me.rerere.rikkahub.data.ai.UsageTag
import me.rerere.rikkahub.data.ai.VectorStoreCache
import me.rerere.rikkahub.data.ai.resolveDecisionModel
import me.rerere.rikkahub.data.ai.resolveEmbeddingModel
import me.rerere.rikkahub.data.model.GraphNodeType
import me.rerere.rikkahub.data.model.MemoryFile
import me.rerere.rikkahub.data.model.MemoryGraphSnapshot
import me.rerere.rikkahub.data.repository.MemoryGraphRepository
import me.rerere.rikkahub.data.repository.MemoryRepository
import me.rerere.rikkahub.data.repository.memoryId
import org.koin.core.component.KoinComponent
import org.koin.core.component.inject
import java.util.LinkedHashMap
import java.util.concurrent.ConcurrentHashMap
import kotlin.time.TimeSource
import kotlin.uuid.Uuid

private const val TAG = "MemoryVectorTail"

/**
 * 记忆库 + 溢出历史对话自动尾部近因注入转换器（两阶段检索 + 决策精排）：
 * - /core.md 与 /state.md（及旧版 /profile.md、/preferences.md）已在头部常驻；
 * - 一阶段（粗召回）：优先走云端 Embedding 余弦相似度并持久化到 VectorStoreCache，无模型时退回本地词法相关性；
 * - 二阶段（决策重排）：若配置了 Google `gemini-decision-2`（Decisions API 单前向批量打分）或轻量快速对话模型，
 *   对扩召回候选池（Embedding + 词法并集）做精准上下文裁决，过滤误召回并保留 Top-K；接口异常自动冷却并无感回退一阶段结果；
 * - 将命中片段以独立 synthetic system 消息注入最后一条 User 消息前，同轮工具多步循环冻结召回结果，100% 保护前缀缓存。
 */
object MemoryVectorTailTransformer : InputMessageTransformer, KoinComponent {

    private val providerManager: ProviderManager by inject()
    private val memoryRepository: MemoryRepository by inject()
    private val memoryGraphRepository: MemoryGraphRepository by inject()
    private val usageRecorder: UsageRecorder by inject()

    internal data class RecallChunk(
        val namespace: String,
        val path: String,
        val title: String,
        val order: Int,
        val text: String,
        val dedupeId: String? = null,
    ) {
        val embedText: String get() = "[$path ($title)]\n$text"
        val uniqueKey: String
            get() = if (dedupeId != null) "$namespace\n$dedupeId\n$order" else "$namespace\n$path\n$order"
    }

    data class TurnRecallTiming(
        val embeddingTimeMs: Long? = null,
        val decisionTimeMs: Long? = null,
    ) {
        val hasAny: Boolean get() = embeddingTimeMs != null || decisionTimeMs != null
    }

    private data class FrozenMemoryRecall(
        val lastUserMsgId: String,
        val stateHash: Int,
        val prompt: String,
    )

    private data class OverflowChunkCacheKey(
        val conversationId: String,
        val overflowCount: Int,
        val firstOverflowId: Uuid?,
        val lastOverflowId: Uuid?,
        val assistantName: String,
        val maxSectionChars: Int,
    )

    private fun <K, V> newLruMap(capacity: Int): MutableMap<K, V> =
        object : LinkedHashMap<K, V>(capacity, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<K, V>): Boolean =
                size > capacity
        }

    private val frozenTurnRecall: MutableMap<String, FrozenMemoryRecall> = newLruMap(MAX_FROZEN_TURNS)
    private val lastTurnTimings: MutableMap<String, TurnRecallTiming> = newLruMap(MAX_FROZEN_TURNS)
    private val overflowChunkCache: MutableMap<OverflowChunkCacheKey, List<RecallChunk>> =
        newLruMap(MAX_OVERFLOW_CHUNK_CACHE)

    fun clearTurnTiming(conversationId: Uuid?) {
        conversationId?.toString()?.let { key ->
            synchronized(lastTurnTimings) { lastTurnTimings.remove(key) }
        }
    }

    /**
     * 清除指定会话的同轮冻结召回缓存：
     * 在新一轮 [ChatService.runTurn] 开始时（含重新生成 Roll / 编辑重发）调用，
     * 既保证同轮多步工具调用期间冻结召回保护 Prompt Caching，又确保每次 Roll 都能重新走向量召回与决策精排。
     */
    fun clearFrozenRecall(conversationId: Uuid?) {
        val convSuffix = ":${conversationId ?: "no-conversation"}"
        synchronized(frozenTurnRecall) {
            frozenTurnRecall.keys.removeIf { it.endsWith(convSuffix) }
        }
    }

    fun clearAllFrozenRecalls() {
        synchronized(frozenTurnRecall) { frozenTurnRecall.clear() }
        synchronized(overflowChunkCache) { overflowChunkCache.clear() }
        resetFailureCooldowns()
    }

    /** 清零嵌入与决策模型的熔断冷却状态（例如切换模型、恢复网络或清空缓存后立即生效）。 */
    fun resetFailureCooldowns() {
        embedFailureUntilByModel.clear()
        decisionFailureUntilByModel.clear()
    }

    fun consumeTurnTiming(conversationId: Uuid?): TurnRecallTiming? {
        val key = conversationId?.toString() ?: return null
        return synchronized(lastTurnTimings) { lastTurnTimings.remove(key) }
    }
    private const val MAX_FROZEN_TURNS = 64
    private const val MAX_OVERFLOW_CHUNK_CACHE = 16
    private const val EMBED_BATCH_SIZE = 64
    private const val EMBED_FAILURE_TTL_MS = 60_000L
    private const val DECISION_FAILURE_TTL_MS = 60_000L
    private const val MAX_RECALLED_CHUNKS = 6
    private const val MAX_LEXICAL_CHUNKS = 4
    private const val MAX_GRAPH_CHUNKS = 6
    private const val MAX_FALLBACK_GRAPH_CHUNKS = 2
    // Decisions API 原生支持 262K 上下文 + 1000 题单前向 0 输出 token；扩充至 48 条候选 + 6000 字语境充分释放精排眼界
    private const val MAX_DECISION_CANDIDATES = 48
    private const val MAX_LEXICAL_CANDIDATES = 12
    private const val MAX_LEXICAL_RESERVED = 8
    // 三源分层保底配额：防止长对话早年口水话挤爆候选池，确保记忆档案与关系图谱公平进入二阶段裁判席
    private const val STRATIFIED_MEMORY_QUOTA = 14
    private const val STRATIFIED_GRAPH_QUOTA = 10
    private const val STRATIFIED_DIALOG_QUOTA = 12
    private const val COARSE_EMBED_FLOOR = 0.12f
    private const val COARSE_LEXICAL_FLOOR = 0.04f
    private const val LEXICAL_FALLBACK_MIN_SCORE = 0.08f
    private const val DECISION_MIN_SCORE = 1.5
    private val DIGITS_REGEX = Regex("\\d+")
    private val NONE_WORD_REGEX = Regex("\\bNONE\\b", RegexOption.IGNORE_CASE)
    private val MARKDOWN_H2_SPLIT_REGEX = Regex("(?m)^(?=##\\s)")
    private val BLANK_LINE_SPLIT_REGEX = Regex("\\n\\s*\\n+")
    private const val MAX_CONTEXT_CHARS_FOR_DECISION = 6000
    private const val MAX_CHUNK_CHARS_FOR_DECISION = 2400
    private const val MIN_DECISION_CONTEXT_MESSAGES = 6
    private const val MAX_SECTION_CHARS = 2200
    private const val MIN_CHUNK_CHARS = 160
    private const val DIALOGUE_PATH = "/history/dialogue"
    private const val DIALOGUE_TITLE = "早期对话回顾"
    private const val EMBED_CACHE_SCHEMA_VERSION = "v2_asym"
    private val DECISION_SCORE_CRITERIA = listOf(
        "0: Irrelevant filler, generic world trivia, or historical noise unrelated to the current scene and reply",
        "1: Weakly tangential keyword overlap only; injecting it would distract rather than help the next reply",
        "2: Meaningfully useful RP continuity (character backstory, secret/taboo, item ownership, emotional subtext, or relevant relationship/event context)",
        "3: Essential continuity for this exact turn (directly referenced or implied, unresolved vow/foreshadowing, active relationship shift, or constraint that prevents OOC/contradiction)",
    )

    // 熔断冷却按 modelId 隔离，切换模型时旧模型的熔断不会连坐新模型
    private val embedFailureUntilByModel = ConcurrentHashMap<Uuid, Long>()
    private val decisionFailureUntilByModel = ConcurrentHashMap<Uuid, Long>()

    private fun isEmbedInCooldown(modelId: Uuid, now: Long = System.currentTimeMillis()): Boolean {
        val until = embedFailureUntilByModel[modelId] ?: return false
        if (now >= until) {
            embedFailureUntilByModel.remove(modelId, until)
            return false
        }
        return true
    }

    private fun markEmbedFailure(modelId: Uuid) {
        embedFailureUntilByModel[modelId] = System.currentTimeMillis() + EMBED_FAILURE_TTL_MS
    }

    private fun isDecisionInCooldown(modelId: Uuid, now: Long = System.currentTimeMillis()): Boolean {
        val until = decisionFailureUntilByModel[modelId] ?: return false
        if (now >= until) {
            decisionFailureUntilByModel.remove(modelId, until)
            return false
        }
        return true
    }

    private fun markDecisionFailure(modelId: Uuid) {
        decisionFailureUntilByModel[modelId] = System.currentTimeMillis() + DECISION_FAILURE_TTL_MS
    }

    override suspend fun transform(
        ctx: TransformerContext,
        messages: List<UIMessage>,
    ): List<UIMessage> {
        if (ctx.isWorkspaceChat) return messages
        if (!ctx.settings.vectorStorageEnabled) return messages

        val candidateFiles = if (ctx.assistant.enableMemory) {
            val allFiles = ctx.memories.ifEmpty {
                withContext(Dispatchers.IO) {
                    try {
                        memoryRepository.getFiles(ctx.assistant.memoryId)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Throwable) {
                        Log.w(TAG, "Failed to load memory files for vector recall", e)
                        emptyList()
                    }
                }
            }
            allFiles.filterNot { MemoryFile.isPinnedPath(it.path) }
        } else {
            emptyList()
        }

        val graphSnapshot = if (ctx.assistant.enableMemory) {
            withContext(Dispatchers.IO) {
                try {
                    memoryGraphRepository.getSnapshot(ctx.assistant.memoryId)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Throwable) {
                    Log.w(TAG, "Failed to load memory graph for vector recall", e)
                    null
                }
            } ?: MemoryGraphSnapshot()
        } else {
            MemoryGraphSnapshot()
        }

        val overflowMessages = ctx.overflowMessages
        if (candidateFiles.isEmpty() && overflowMessages.isEmpty() && graphSnapshot.nodes.isEmpty()) return messages

        val turnKey = "${ctx.assistant.id}:${ctx.conversationId ?: "no-conversation"}"
        val lastUserMsg = messages.lastOrNull { it.role == MessageRole.USER && !it.isSynthetic }
        val lastUserMsgId = lastUserMsg?.id?.toString()
        val lastUserTextHash = lastUserMsg?.toText()?.hashCode() ?: 0
        val memoryHash = candidateFiles.fold(1) { acc, f -> 31 * acc + f.version.hashCode() }
        val graphHash = computeGraphHash(graphSnapshot)
        val overflowHash = overflowMessages.size * 31 + (overflowMessages.lastOrNull()?.id?.hashCode() ?: 0)
        val configHash = (((ctx.settings.vectorStorageModelId?.hashCode() ?: 0) * 31 +
            (ctx.settings.vectorDecisionModelId?.hashCode() ?: 0)) * 31 +
            ctx.settings.vectorStorageThreshold.toBits()) * 31 +
            ctx.settings.vectorStorageScanDepth
        val stateHash = (((memoryHash * 31 + graphHash) * 31 + overflowHash) * 31 + configHash) * 31 + lastUserTextHash

        val recalledPrompt = if (lastUserMsgId != null) {
            val frozen = synchronized(frozenTurnRecall) {
                frozenTurnRecall[turnKey]?.takeIf {
                    it.lastUserMsgId == lastUserMsgId && it.stateHash == stateHash
                }
            }
            if (frozen != null) {
                frozen.prompt
            } else {
                val resolved = resolveRecalledPrompt(
                    context = ctx.context,
                    ctx = ctx,
                    messages = messages,
                    files = candidateFiles,
                    graphSnapshot = graphSnapshot,
                    overflowMessages = overflowMessages,
                )
                synchronized(frozenTurnRecall) {
                    frozenTurnRecall[turnKey] = FrozenMemoryRecall(lastUserMsgId, stateHash, resolved)
                }
                resolved
            }
        } else {
            resolveRecalledPrompt(
                context = ctx.context,
                ctx = ctx,
                messages = messages,
                files = candidateFiles,
                graphSnapshot = graphSnapshot,
                overflowMessages = overflowMessages,
            )
        }

        if (recalledPrompt.isBlank()) return messages

        val lastUserIndex = messages.indexOfLast { it.role == MessageRole.USER }
        val recallMsg = UIMessage.system(recalledPrompt).copy(isSynthetic = true)
        if (lastUserIndex < 0) return messages + recallMsg

        val safeInsertIndex = findSafeInsertIndex(messages, lastUserIndex)
        return buildList {
            addAll(messages)
            add(safeInsertIndex, recallMsg)
        }
    }

    private suspend fun resolveRecalledPrompt(
        context: Context,
        ctx: TransformerContext,
        messages: List<UIMessage>,
        files: List<MemoryFile>,
        graphSnapshot: MemoryGraphSnapshot,
        overflowMessages: List<UIMessage>,
    ): String = withContext(Dispatchers.IO) {
        try {
            val settings = ctx.settings
            val nonSystemMessages = messages.filter { it.role != MessageRole.SYSTEM && !it.isSynthetic }
            val recentMessages = nonSystemMessages.takeLast(settings.vectorStorageScanDepth.coerceAtLeast(1))
            val decisionMessages = nonSystemMessages.takeLast(
                maxOf(settings.vectorStorageScanDepth, MIN_DECISION_CONTEXT_MESSAGES)
            )
            val query = recentMessages
                .joinToString("\n") { it.toText() }
                .trim()
            if (query.isBlank()) return@withContext ""

            val assistantName = ctx.assistant.name.ifBlank { "角色" }
            val graphChunksByNodeId = chunkAllGraphNodesById(graphSnapshot)
            val graphChunks = chunkMatchedGraph(
                snapshot = graphSnapshot,
                query = query,
                preformattedChunksByNodeId = graphChunksByNodeId,
            )
            val chunks = buildList {
                addAll(chunkMemoryFiles(files))
                addAll(
                    chunkOverflowDialogueCached(
                        conversationId = ctx.conversationId?.toString(),
                        overflowMessages = overflowMessages,
                        assistantName = assistantName,
                    )
                )
                addAll(graphChunksByNodeId.values)
            }
            if (chunks.isEmpty() && graphChunks.isEmpty()) return@withContext ""

            val decisionModel = settings.resolveDecisionModel()
                ?.takeIf { !isDecisionInCooldown(it.second.id) }
            val embeddingModel = settings.resolveEmbeddingModel()

            var embeddingTimeMs: Long? = null
            var decisionTimeMs: Long? = null
            var didUpdateStatus = false

            try {
                val scoredEmbed = if (chunks.isNotEmpty() && embeddingModel != null && !isEmbedInCooldown(embeddingModel.second.id)) {
                    ctx.processingStatus.value = context.getString(R.string.chat_processing_vector_recall)
                    didUpdateStatus = true
                    val embedMark = TimeSource.Monotonic.markNow()
                    val result = scoreByEmbedding(
                        context = context,
                        providerSetting = embeddingModel.first,
                        model = embeddingModel.second,
                        query = query,
                        chunks = chunks,
                    )
                    if (result != null) {
                        embeddingTimeMs = embedMark.elapsedNow().inWholeMilliseconds.coerceAtLeast(1L)
                    }
                    result
                } else {
                    null
                }

                val lexicalScores = if (scoredEmbed == null) {
                    scoreByLexical(query, chunks, minScore = COARSE_LEXICAL_FLOOR)
                } else {
                    null
                }
                val baseFallbackHits = if (scoredEmbed != null) {
                    scoredEmbed
                        .asSequence()
                        .filter { it.second >= settings.vectorStorageThreshold }
                        .sortedByDescending { it.second }
                        .take(MAX_RECALLED_CHUNKS)
                        .map { it.first }
                        .toList()
                } else {
                    selectLexicalFallback(lexicalScores.orEmpty())
                }
                val fallbackHits = (graphChunks.take(MAX_FALLBACK_GRAPH_CHUNKS) + baseFallbackHits)
                    .distinctBy { it.uniqueKey }
                    .take(MAX_RECALLED_CHUNKS)
                    .sortedWith(compareBy({ it.path }, { it.order }))

                val hits = if (decisionModel != null) {
                    val coarsePool = buildCoarseCandidatePool(
                        query = query,
                        chunks = chunks,
                        scoredEmbed = scoredEmbed,
                        threshold = settings.vectorStorageThreshold,
                        priorityChunks = graphChunks,
                        precomputedLexicalScores = lexicalScores,
                    )
                    if (coarsePool.isEmpty()) {
                        emptyList()
                    } else {
                        ctx.processingStatus.value = context.getString(R.string.chat_processing_decision_rerank)
                        didUpdateStatus = true
                        val decisionContext = formatDecisionContext(
                            recentMessages = decisionMessages,
                            assistantName = assistantName,
                        )
                        val decisionMark = TimeSource.Monotonic.markNow()
                        val reranked = rerankWithDecisionModel(
                            ctx = ctx,
                            providerSetting = decisionModel.first,
                            model = decisionModel.second,
                            decisionContext = decisionContext,
                            candidates = coarsePool,
                        )
                        decisionTimeMs = decisionMark.elapsedNow().inWholeMilliseconds.coerceAtLeast(1L)
                        reranked ?: fallbackHits
                    }
                } else {
                    fallbackHits
                }

                // 即使最终未命中任何片段，也要记录前置耗时，避免黑盒
                val timing = TurnRecallTiming(
                    embeddingTimeMs = embeddingTimeMs,
                    decisionTimeMs = decisionTimeMs,
                )
                if (timing.hasAny) {
                    ctx.conversationId?.toString()?.let { convKey ->
                        synchronized(lastTurnTimings) {
                            lastTurnTimings[convKey] = timing
                        }
                    }
                }

                if (hits.isEmpty()) return@withContext ""
                Log.d(
                    TAG,
                    "recalled ${hits.size} chunks from ${hits.map { it.path }.distinct()} " +
                        "(embed=${embeddingTimeMs ?: 0}ms, decision=${decisionTimeMs ?: 0}ms)"
                )

                buildString {
                    appendLine("<recalled_memory>")
                    appendLine("[Historical continuity reference recalled for this turn; do not override <core>, <state>, or the immediate scene tone if unrelated.]")
                    hits.groupBy { it.path to it.title }.forEach { (meta, groupedChunks) ->
                        appendLine("[${meta.first} | ${meta.second}]")
                        groupedChunks.forEach { chunk ->
                            appendLine(chunk.text.trim())
                        }
                        appendLine()
                    }
                    append("</recalled_memory>")
                }
            } finally {
                if (didUpdateStatus) {
                    ctx.processingStatus.value = context.getString(R.string.chat_processing_waiting_model)
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            Log.w(TAG, "resolveRecalledPrompt failed, skipping vector tail injection", e)
            ""
        }
    }

    internal fun computeGraphHash(snapshot: MemoryGraphSnapshot): Int {
        val latestUpdatedAt = maxOf(
            snapshot.edges.maxOfOrNull { it.updatedAt } ?: 0L,
            snapshot.nodes.maxOfOrNull { it.updatedAt } ?: 0L,
        )
        return snapshot.nodes.size * 31 +
            snapshot.edges.size * 17 +
            latestUpdatedAt.hashCode()
    }

    private suspend fun scoreByEmbedding(
        context: Context,
        providerSetting: ProviderSetting,
        model: Model,
        query: String,
        chunks: List<RecallChunk>,
    ): List<Pair<RecallChunk, Float>>? {
        val providerHandler = providerManager.getProviderByType(providerSetting)

        // 先请求 query 向量，失败则直接短路，避免白读磁盘缓存
        val queryVector = try {
            providerHandler.generateEmbedding(
                providerSetting = providerSetting,
                params = EmbeddingGenerationParams(
                    model = model,
                    input = listOf(query),
                    taskType = EmbeddingTaskType.RETRIEVAL_QUERY,
                ),
            ).embeddings.firstOrNull()?.toFloatArray()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            Log.w(TAG, "Query embedding failed, entering cooldown for model ${model.modelId}: ${e.message}")
            markEmbedFailure(model.id)
            null
        } ?: return null

        val keyedChunks = chunks.map { chunk ->
            chunk to cacheKey(model.id, chunk.namespace, chunk.embedText)
        }
        val vectorsByKey = HashMap<String, FloatArray>(keyedChunks.size)
        val uncached = mutableListOf<Pair<RecallChunk, String>>()
        val uncachedSeen = HashSet<String>()
        for (pair in keyedChunks) {
            val key = pair.second
            if (vectorsByKey[key] != null) continue
            val cached = VectorStoreCache.get(context, key)
            if (cached != null) {
                vectorsByKey[key] = cached
            } else if (uncachedSeen.add(key)) {
                uncached.add(pair)
            }
        }

        var anyBatchEmbedded = false
        if (uncached.isNotEmpty() && !isEmbedInCooldown(model.id)) {
            for (batch in uncached.chunked(EMBED_BATCH_SIZE)) {
                if (isEmbedInCooldown(model.id)) break
                try {
                    val result = providerHandler.generateEmbedding(
                        providerSetting = providerSetting,
                        params = EmbeddingGenerationParams(
                            model = model,
                            input = batch.map { (chunk, _) -> chunk.embedText },
                            taskType = EmbeddingTaskType.RETRIEVAL_DOCUMENT,
                            titles = batch.map { (chunk, _) -> "${chunk.title} (${chunk.path})" },
                        ),
                    )
                    batch.forEachIndexed { index, (_, key) ->
                        result.embeddings.getOrNull(index)?.let { vec ->
                            val floatArr = vec.toFloatArray()
                            VectorStoreCache.put(context, key, floatArr)
                            vectorsByKey[key] = floatArr
                            anyBatchEmbedded = true
                        }
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Throwable) {
                    Log.w(TAG, "Batch embedding failed, entering cooldown for model ${model.modelId}: ${e.message}")
                    markEmbedFailure(model.id)
                    break
                }
            }
        }

        val scored = keyedChunks.mapNotNull { (chunk, key) ->
            val vec = vectorsByKey[key] ?: return@mapNotNull null
            chunk to VectorStoreCache.cosineSimilarity(queryVector, vec)
        }
        // 当存在未缓存切片、批量嵌入全失败且无可用候选向量或未缓存切片占多数时，返回 null 让上层降级走词法兜底
        if (uncached.isNotEmpty() && !anyBatchEmbedded && (scored.isEmpty() || uncached.size > scored.size)) {
            return null
        }
        return scored
    }

    internal fun chunkMatchedGraph(
        snapshot: MemoryGraphSnapshot,
        query: String,
        preformattedChunksByNodeId: Map<String, RecallChunk>? = null,
    ): List<RecallChunk> {
        if (snapshot.nodes.isEmpty()) return emptyList()
        val normalizedQuery = MemoryGraphSnapshot.normalizeGraphName(query)
        if (normalizedQuery.length < 2) return emptyList()

        data class ScoredNode(
            val node: me.rerere.rikkahub.data.model.MemoryGraphNode,
            val matchScore: Int,
            val hasActiveVow: Boolean,
            val edgeCount: Int,
        )

        val nodeMap = snapshot.nodeMap
        val matched = snapshot.nodes.mapNotNull { node ->
            val keys = buildList {
                if (node.nameNormalized.length >= 2) add(node.nameNormalized)
                node.aliases.forEach { alias ->
                    val norm = MemoryGraphSnapshot.normalizeGraphName(alias)
                    if (norm.length >= 2) add(norm)
                }
            }
            val bestLen = keys
                .filter { normalizedQuery.contains(it) }
                .maxOfOrNull { it.length }
                ?: return@mapNotNull null
            val edges = snapshot.edgesOf(node.id, includeHistorical = true)
            if (edges.isEmpty() && node.summary.isBlank()) return@mapNotNull null
            val hasActiveVow = node.type == GraphNodeType.VOW || edges.any { edge ->
                edge.isCurrent && (
                    nodeMap[edge.fromId]?.type == GraphNodeType.VOW ||
                        nodeMap[edge.toId]?.type == GraphNodeType.VOW
                    )
            }
            ScoredNode(node = node, matchScore = bestLen, hasActiveVow = hasActiveVow, edgeCount = edges.size)
        }.sortedWith(
            compareByDescending<ScoredNode> { it.hasActiveVow }
                .thenByDescending { it.matchScore }
                .thenByDescending { it.edgeCount }
                .thenByDescending { it.node.updatedAt }
        ).take(MAX_GRAPH_CHUNKS)

        if (matched.isEmpty()) return emptyList()

        return matched.mapNotNull { (node, _, _, _) ->
            if (preformattedChunksByNodeId != null) {
                preformattedChunksByNodeId[node.id]
            } else {
                formatGraphNodeChunk(snapshot, node)
            }
        }
    }

    internal fun chunkAllGraphNodesById(snapshot: MemoryGraphSnapshot): Map<String, RecallChunk> {
        if (snapshot.nodes.isEmpty()) return emptyMap()
        return buildMap(snapshot.nodes.size) {
            for (node in snapshot.nodes) {
                formatGraphNodeChunk(snapshot, node)?.let { put(node.id, it) }
            }
        }
    }

    /** 将全部有效图谱节点切片，参与向量语义检索与词法兜底（即使对话未直呼实体名/别名也能按语义召回） */
    internal fun chunkAllGraphNodes(snapshot: MemoryGraphSnapshot): List<RecallChunk> =
        chunkAllGraphNodesById(snapshot).values.toList()

    private fun formatGraphNodeChunk(
        snapshot: MemoryGraphSnapshot,
        node: me.rerere.rikkahub.data.model.MemoryGraphNode,
    ): RecallChunk? {
        val nodeMap = snapshot.nodeMap
        val allEdges = snapshot.edgesOf(node.id, includeHistorical = true)
        if (allEdges.isEmpty() && node.summary.isBlank()) return null

        val currentEdges = allEdges
            .filter { it.isCurrent }
            .sortedByDescending { it.updatedAt }
            .take(6)
        val historicalEdges = allEdges
            .filter { !it.isCurrent }
            .sortedByDescending { it.validTo ?: it.updatedAt }
            .take(3)
        // 2-hop 间接活跃脉络：补足纯文本向量检索搜不到的跨实体因果链
        val twoHopPaths = snapshot.findNetworkPaths(
            anchorIds = setOf(node.id),
            maxDepth = 2,
            limit = 8,
        ).filter { it.size == 2 }.take(3)

        val text = buildString {
            if (node.summary.isNotBlank()) {
                appendLine("概述：${node.summary.trim()}")
            }
            if (node.aliases.isNotEmpty()) {
                appendLine("别名：${node.aliases.joinToString(" / ")}")
            }
            currentEdges.forEach { edge ->
                val fromName = nodeMap[edge.fromId]?.name ?: edge.fromId
                val toName = nodeMap[edge.toId]?.name ?: edge.toId
                val detail = edge.excerpt.trim().takeIf { it.isNotEmpty() }?.let { "（$it）" }.orEmpty()
                appendLine("[现行生效] $fromName —${edge.relation}→ $toName$detail")
            }
            twoHopPaths.forEach { path ->
                val chain = path.joinToString(" ； ") { edge ->
                    val fromName = nodeMap[edge.fromId]?.name ?: edge.fromId
                    val toName = nodeMap[edge.toId]?.name ?: edge.toId
                    "$fromName —${edge.relation}→ $toName"
                }
                appendLine("[关联脉络] $chain")
            }
            historicalEdges.forEach { edge ->
                val fromName = nodeMap[edge.fromId]?.name ?: edge.fromId
                val toName = nodeMap[edge.toId]?.name ?: edge.toId
                val detail = edge.excerpt.trim().takeIf { it.isNotEmpty() }?.let { "（$it）" }.orEmpty()
                appendLine("[历史已变更/已撤销，非现状] $fromName —${edge.relation}→ $toName$detail")
            }
        }.trim()

        return if (text.isBlank()) {
            null
        } else {
            RecallChunk(
                namespace = "graph",
                path = "/graph/${node.name}",
                title = "关系图谱·${node.name}",
                order = 0,
                text = text,
                dedupeId = node.id,
            )
        }
    }

    internal fun buildCoarseCandidatePool(
        query: String,
        chunks: List<RecallChunk>,
        scoredEmbed: List<Pair<RecallChunk, Float>>?,
        threshold: Float,
        priorityChunks: List<RecallChunk> = emptyList(),
        precomputedLexicalScores: List<Pair<RecallChunk, Float>>? = null,
    ): List<RecallChunk> {
        val embedFloor = minOf(threshold, COARSE_EMBED_FLOOR)
        val sortedEmbed = scoredEmbed.orEmpty()
            .asSequence()
            .filter { it.second >= embedFloor }
            .sortedByDescending { it.second }
            .map { it.first }
            .toList()
        val lexicalRanked = (precomputedLexicalScores ?: scoreByLexical(query, chunks, minScore = COARSE_LEXICAL_FLOOR))
            .map { it.first }
        val lexicalTop = lexicalRanked.take(
            if (scoredEmbed == null) MAX_DECISION_CANDIDATES else MAX_LEXICAL_CANDIDATES
        )

        return buildList {
            val seen = HashSet<String>()
            fun addUnique(chunk: RecallChunk): Boolean {
                if (size >= MAX_DECISION_CANDIDATES) return false
                val key = chunk.uniqueKey
                return if (seen.add(key)) {
                    add(chunk)
                    true
                } else {
                    false
                }
            }
            // 1. 直呼实体名/别名的图谱锚点最优先
            priorityChunks.forEach(::addUnique)
            // 2. 三源分层保底配额：有向量分数走向量三源分层，纯词法降级路径同样走三源分层配额
            val primaryRanked = if (scoredEmbed != null) sortedEmbed else lexicalRanked
            primaryRanked.filter { it.namespace == "mem_chunk" }.take(STRATIFIED_MEMORY_QUOTA).forEach(::addUnique)
            primaryRanked.filter { it.namespace == "graph" }.take(STRATIFIED_GRAPH_QUOTA).forEach(::addUnique)
            primaryRanked.filter { it.namespace == "dialog_chunk" }.take(STRATIFIED_DIALOG_QUOTA).forEach(::addUnique)
            // 3. 向量路径下为词法命中预留专属补盲保底席位，防止全量向量把精确词法命中挤出候选池
            if (scoredEmbed != null) {
                var reservedLexicalCount = 0
                for (chunk in lexicalTop) {
                    if (reservedLexicalCount >= MAX_LEXICAL_RESERVED) break
                    if (addUnique(chunk)) reservedLexicalCount++
                }
                // 4. 剩余席位按全局向量相似度补满
                sortedEmbed.forEach(::addUnique)
            }
            lexicalTop.forEach(::addUnique)
        }
    }

    private suspend fun rerankWithDecisionModel(
        ctx: TransformerContext,
        providerSetting: ProviderSetting,
        model: Model,
        decisionContext: String,
        candidates: List<RecallChunk>,
    ): List<RecallChunk>? {
        val rawProvider = providerManager.getProviderByType(providerSetting)
        val provider = usageRecorder.wrap(
            rawProvider,
            UsageTag(
                source = UsageSource.MEMORY,
                assistantId = ctx.assistant.id,
                conversationId = (ctx.conversationId as? Uuid)
                    ?: (ctx.conversationId as? String)?.let { runCatching { Uuid.parse(it) }.getOrNull() },
            ),
        )
        val useDecisionsApi = providerSetting is ProviderSetting.Google &&
            (model.type == ModelType.DECISION || model.modelId.contains("decision", ignoreCase = true))

        return try {
            if (useDecisionsApi) {
                rerankByDecisionsApi(
                    provider = provider,
                    providerSetting = providerSetting,
                    model = model,
                    decisionContext = decisionContext,
                    candidates = candidates,
                )
            } else {
                rerankByChatModel(
                    provider = provider,
                    providerSetting = providerSetting,
                    model = model,
                    decisionContext = decisionContext,
                    candidates = candidates,
                )
            }
        } catch (e: CancellationException) {
            throw e
        } catch (error: Throwable) {
            Log.w(TAG, "Decision rerank failed, falling back to stage-1 recall: ${error.message}")
            markDecisionFailure(model.id)
            null
        }
    }

    @Suppress("UNCHECKED_CAST")
    private suspend fun <T : ProviderSetting> rerankByDecisionsApi(
        provider: Provider<T>,
        providerSetting: ProviderSetting,
        model: Model,
        decisionContext: String,
        candidates: List<RecallChunk>,
    ): List<RecallChunk> {
        val questions = buildDecisionQuestions(candidates)
        val result = provider.evaluateDecisions(
            providerSetting = providerSetting as T,
            params = DecisionGenerationParams(
                model = model,
                input = decisionContext,
                questions = questions,
            ),
        )
        return rankDecisionAnswers(candidates, result.answers)
    }

    @Suppress("UNCHECKED_CAST")
    private suspend fun <T : ProviderSetting> rerankByChatModel(
        provider: Provider<T>,
        providerSetting: ProviderSetting,
        model: Model,
        decisionContext: String,
        candidates: List<RecallChunk>,
    ): List<RecallChunk>? {
        val prompt = buildString {
            appendLine("Select only memory snippets that are genuinely relevant or helpful for continuing the conversation below.")
            appendLine("Output at most $MAX_RECALLED_CHUNKS comma-separated candidate indices ordered from most to least relevant (e.g. `2, 0, 5`), or `NONE` if none apply. Do not explain.")
            appendLine()
            appendLine("<conversation>")
            appendLine(decisionContext)
            appendLine("</conversation>")
            appendLine()
            appendLine("<candidates>")
            candidates.forEachIndexed { index, chunk ->
                appendLine("[$index] [${chunk.path} | ${chunk.title}] ${chunk.text.trim().take(MAX_CHUNK_CHARS_FOR_DECISION)}")
            }
            appendLine("</candidates>")
        }
        val response = provider.generateText(
            providerSetting = providerSetting as T,
            messages = listOf(UIMessage.user(prompt)),
            params = TextGenerationParams(
                model = model,
                temperature = 0f,
                maxTokens = 48,
                disableReasoning = true,
                reasoningLevel = ReasoningLevel.OFF,
            ),
        )
        val reply = response.message.toText()
        val pickedIndices = parseListwiseIndices(reply, candidates.size, MAX_RECALLED_CHUNKS) ?: return null
        return pickedIndices
            .map { candidates[it] }
            .sortedWith(compareBy({ it.path }, { it.order }))
    }

    internal fun buildDecisionQuestions(candidates: List<RecallChunk>): Map<String, DecisionQuestion> =
        buildMap {
            candidates.forEachIndexed { index, chunk ->
                val snippet = chunk.text.trim().take(MAX_CHUNK_CHARS_FOR_DECISION)
                put(
                    "c_$index",
                    DecisionQuestion.Score(
                        instructions = "Roleplay continuity reranking: judge how helpful this candidate memory/graph/dialogue snippet is for writing the next in-character reply to the shared conversation context. Prioritize unresolved vows, foreshadowing, secrets/taboos, active relationships ([现行生效]), and direct emotional/plot callbacks; distinguish [历史已变更/已撤销，非现状] as past history rather than current truth, and score generic irrelevant trivia 0.\n\n[${chunk.path} | ${chunk.title}]\n$snippet",
                        criteria = DECISION_SCORE_CRITERIA,
                    ),
                )
            }
        }

    internal fun rankDecisionAnswers(
        candidates: List<RecallChunk>,
        answers: Map<String, me.rerere.ai.provider.DecisionAnswer>,
        minScore: Double = DECISION_MIN_SCORE,
        limit: Int = MAX_RECALLED_CHUNKS,
    ): List<RecallChunk> = candidates.mapIndexedNotNull { index, chunk ->
        val answer = answers["c_$index"] ?: return@mapIndexedNotNull null
        val score = answer.score ?: answer.noulScore?.times(3.0) ?: return@mapIndexedNotNull null
        if (score < minScore) return@mapIndexedNotNull null
        Triple(chunk, score, answer.confidence ?: 0.0)
    }
        .sortedWith(compareByDescending<Triple<RecallChunk, Double, Double>> { it.second }.thenByDescending { it.third })
        .take(limit)
        .map { it.first }
        .sortedWith(compareBy({ it.path }, { it.order }))

    internal fun parseListwiseIndices(
        reply: String,
        candidateCount: Int,
        limit: Int = MAX_RECALLED_CHUNKS,
    ): List<Int>? {
        val trimmed = reply.trim()
        if (trimmed.isEmpty()) return null
        val numbers = DIGITS_REGEX.findAll(trimmed)
            .mapNotNull { it.value.toIntOrNull() }
            .filter { it in 0 until candidateCount }
            .distinct()
            .take(limit)
            .toList()
        if (numbers.isNotEmpty()) return numbers
        if (NONE_WORD_REGEX.containsMatchIn(trimmed)) {
            return emptyList()
        }
        return null
    }

    internal fun formatDecisionContext(recentMessages: List<UIMessage>, assistantName: String): String {
        val joined = recentMessages.joinToString("\n") { msg ->
            val speaker = if (msg.role == MessageRole.ASSISTANT) assistantName else "User"
            "[$speaker]: ${msg.toText().trim()}"
        }.trim()
        return if (joined.length <= MAX_CONTEXT_CHARS_FOR_DECISION) {
            joined
        } else {
            "…" + joined.takeLast(MAX_CONTEXT_CHARS_FOR_DECISION)
        }
    }

    internal fun recallByLexical(query: String, chunks: List<RecallChunk>): List<RecallChunk> =
        selectLexicalFallback(scoreByLexical(query, chunks, minScore = LEXICAL_FALLBACK_MIN_SCORE))

    private fun selectLexicalFallback(scored: List<Pair<RecallChunk, Float>>): List<RecallChunk> =
        scored
            .asSequence()
            .filter { it.second >= LEXICAL_FALLBACK_MIN_SCORE }
            .take(MAX_LEXICAL_CHUNKS)
            .map { it.first }
            .sortedWith(compareBy({ it.path }, { it.order }))
            .toList()

    private fun scoreByLexical(
        query: String,
        chunks: List<RecallChunk>,
        minScore: Float,
    ): List<Pair<RecallChunk, Float>> {
        val queryTokens = tokenizeForLexical(query)
        if (queryTokens.isEmpty()) return emptyList()
        return chunks.mapNotNull { chunk ->
            val docTokens = tokenizeForLexical(chunk.embedText)
            if (docTokens.isEmpty()) return@mapNotNull null
            val overlap = queryTokens.count { it in docTokens }
            if (overlap == 0) return@mapNotNull null
            val coverage = overlap.toFloat() / queryTokens.size.toFloat()
            val jaccard = overlap.toFloat() / (queryTokens.size + docTokens.size - overlap).toFloat()
            val score = coverage * 0.7f + jaccard * 0.3f
            if (score >= minScore) (chunk to score) else null
        }.sortedByDescending { it.second }
    }

    private fun tokenizeForLexical(text: String): Set<String> {
        val tokens = HashSet<String>()
        val lower = text.lowercase()
        val latinBuffer = StringBuilder()
        val cjkBuffer = StringBuilder()

        fun flushLatin() {
            if (latinBuffer.length >= 2) {
                tokens.add(latinBuffer.toString())
            }
            latinBuffer.setLength(0)
        }

        fun flushCjk() {
            if (cjkBuffer.length == 1) {
                tokens.add(cjkBuffer.toString())
            } else if (cjkBuffer.length >= 2) {
                for (i in 0 until cjkBuffer.length - 1) {
                    tokens.add(cjkBuffer.substring(i, i + 2))
                }
            }
            cjkBuffer.setLength(0)
        }

        for (ch in lower) {
            when {
                ch.isLetterOrDigit() && ch.code < 128 -> {
                    flushCjk()
                    latinBuffer.append(ch)
                }
                Character.UnicodeScript.of(ch.code) == Character.UnicodeScript.HAN -> {
                    flushLatin()
                    cjkBuffer.append(ch)
                }
                else -> {
                    flushLatin()
                    flushCjk()
                }
            }
        }
        flushLatin()
        flushCjk()
        return tokens
    }

    internal fun chunkOverflowDialogueCached(
        conversationId: String?,
        overflowMessages: List<UIMessage>,
        assistantName: String,
    ): List<RecallChunk> {
        if (overflowMessages.isEmpty()) return emptyList()
        if (conversationId == null) return chunkOverflowDialogue(overflowMessages, assistantName)
        val key = OverflowChunkCacheKey(
            conversationId = conversationId,
            overflowCount = overflowMessages.size,
            firstOverflowId = overflowMessages.firstOrNull()?.id,
            lastOverflowId = overflowMessages.lastOrNull()?.id,
            assistantName = assistantName,
            maxSectionChars = MAX_SECTION_CHARS,
        )
        synchronized(overflowChunkCache) {
            overflowChunkCache[key]?.let { return it }
        }
        val computed = chunkOverflowDialogue(overflowMessages, assistantName)
        synchronized(overflowChunkCache) {
            overflowChunkCache[key] = computed
        }
        return computed
    }

    internal fun chunkOverflowDialogue(
        overflowMessages: List<UIMessage>,
        assistantName: String,
    ): List<RecallChunk> {
        val rawTurns = overflowMessages.mapNotNull { msg ->
            if (msg.role != MessageRole.USER && msg.role != MessageRole.ASSISTANT) return@mapNotNull null
            val text = msg.toText().trim()
            if (text.isEmpty()) return@mapNotNull null
            val speaker = if (msg.role == MessageRole.USER) "用户" else assistantName
            speaker to text
        }
        if (rawTurns.isEmpty()) return emptyList()

        val result = mutableListOf<RecallChunk>()
        val buffer = StringBuilder()
        var order = 0

        fun flushBuffer() {
            if (buffer.isNotEmpty()) {
                result.add(
                    RecallChunk(
                        namespace = "dialog_chunk",
                        path = DIALOGUE_PATH,
                        title = DIALOGUE_TITLE,
                        order = order++,
                        text = buffer.toString().trim(),
                    )
                )
                buffer.setLength(0)
            }
        }

        for ((speaker, text) in rawTurns) {
            val singleEntry = "$speaker: $text"
            if (singleEntry.length > MAX_SECTION_CHARS) {
                flushBuffer()
                val maxBody = (MAX_SECTION_CHARS - speaker.length - 16).coerceAtLeast(256)
                val parts = splitIntoBoundedParts(text, maxBody)
                parts.forEachIndexed { idx, part ->
                    val label = if (parts.size > 1) "$speaker (${idx + 1}/${parts.size})" else speaker
                    result.add(
                        RecallChunk(
                            namespace = "dialog_chunk",
                            path = DIALOGUE_PATH,
                            title = DIALOGUE_TITLE,
                            order = order++,
                            text = "$label: $part",
                        )
                    )
                }
                continue
            }
            if (buffer.isNotEmpty() && buffer.length + singleEntry.length + 1 > MAX_SECTION_CHARS) {
                flushBuffer()
            }
            if (buffer.isNotEmpty()) buffer.append('\n')
            buffer.append(singleEntry)
        }
        flushBuffer()
        return result
    }

    internal fun chunkMemoryFiles(files: List<MemoryFile>): List<RecallChunk> {
        val result = mutableListOf<RecallChunk>()
        var globalOrder = 0
        for (file in files) {
            val body = file.editableBody.trim()
            if (body.isEmpty()) continue
            val sections = body.split(MARKDOWN_H2_SPLIT_REGEX)
                .map { it.trim() }
                .filter { it.isNotEmpty() }
            val rawPieces = mutableListOf<String>()
            for (section in sections) {
                if (section.length <= MAX_SECTION_CHARS) {
                    rawPieces.add(section)
                } else {
                    val firstLineEnd = section.indexOf('\n')
                    val header = if (firstLineEnd > 0 && section.startsWith("## ")) {
                        section.substring(0, firstLineEnd).trim()
                    } else {
                        null
                    }
                    val sectionBody = if (header != null) section.substring(firstLineEnd + 1).trim() else section
                    val maxBody = if (header != null) {
                        (MAX_SECTION_CHARS - header.length - 1).coerceAtLeast(256)
                    } else {
                        MAX_SECTION_CHARS
                    }
                    val parts = splitIntoBoundedParts(sectionBody, maxBody)
                    parts.forEach { part ->
                        rawPieces.add(if (header != null) "$header\n$part" else part)
                    }
                }
            }
            val merged = mutableListOf<String>()
            var buffer = ""
            for (piece in rawPieces) {
                if (buffer.isNotEmpty() && buffer.length + 2 + piece.length > MAX_SECTION_CHARS) {
                    merged.add(buffer)
                    buffer = piece
                } else {
                    buffer = if (buffer.isEmpty()) piece else "$buffer\n\n$piece"
                }
                if (buffer.length >= MIN_CHUNK_CHARS) {
                    merged.add(buffer)
                    buffer = ""
                }
            }
            if (buffer.isNotEmpty()) {
                if (merged.isNotEmpty() && merged.last().length + 2 + buffer.length <= MAX_SECTION_CHARS) {
                    merged[merged.lastIndex] = merged.last() + "\n\n" + buffer
                } else {
                    merged.add(buffer)
                }
            }
            for (text in merged) {
                result.add(
                    RecallChunk(
                        namespace = "mem_chunk",
                        path = file.path,
                        title = file.title,
                        order = globalOrder++,
                        text = text,
                    )
                )
            }
        }
        return result
    }

    private fun splitIntoBoundedParts(text: String, maxChars: Int): List<String> {
        if (text.length <= maxChars) return listOf(text)
        val parts = mutableListOf<String>()
        val current = StringBuilder()
        val paragraphs = text.split(BLANK_LINE_SPLIT_REGEX)
            .map { it.trim() }
            .filter { it.isNotEmpty() }

        fun flushCurrent() {
            if (current.isNotEmpty()) {
                parts.add(current.toString().trim())
                current.setLength(0)
            }
        }

        fun appendSegment(seg: String) {
            if (seg.length > maxChars) {
                flushCurrent()
                var start = 0
                while (start < seg.length) {
                    val end = (start + maxChars).coerceAtMost(seg.length)
                    parts.add(seg.substring(start, end))
                    start = end
                }
                return
            }
            val extra = if (current.isEmpty()) 0 else 2
            if (current.length + extra + seg.length > maxChars) {
                flushCurrent()
            }
            if (current.isNotEmpty()) current.append("\n\n")
            current.append(seg)
        }

        for (p in paragraphs) {
            if (p.length <= maxChars) {
                appendSegment(p)
            } else {
                p.lines().map { it.trim() }.filter { it.isNotEmpty() }.forEach(::appendSegment)
            }
        }
        flushCurrent()
        return parts.ifEmpty { listOf(text.take(maxChars)) }
    }

    private fun cacheKey(modelId: Uuid, namespace: String, text: String): String =
        "$EMBED_CACHE_SCHEMA_VERSION\n$modelId\n$namespace\n${text.trim()}"
}
