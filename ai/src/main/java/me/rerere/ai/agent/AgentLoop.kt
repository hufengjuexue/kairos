package me.rerere.ai.agent

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.FlowCollector
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import me.rerere.ai.core.MessageRole
import me.rerere.ai.core.sum
import me.rerere.ai.provider.TextGenerationParams
import me.rerere.ai.ui.FINISH_REASON_EMPTY_RESPONSE
import me.rerere.ai.ui.FINISH_REASON_INTERRUPTED
import me.rerere.ai.ui.FINISH_REASON_SILENT_EOF
import me.rerere.ai.ui.MessageTruncationKind
import me.rerere.ai.ui.StreamChunk
import me.rerere.ai.ui.StreamChunkHandler
import me.rerere.ai.ui.ToolApprovalState
import me.rerere.ai.ui.UIMessage
import me.rerere.ai.ui.UIMessagePart
import me.rerere.ai.ui.classifyFinishReason
import me.rerere.ai.ui.finishReasoning
import me.rerere.ai.ui.isAutoContinuableTruncation
import me.rerere.ai.ui.looksTruncatedMidSentence
import me.rerere.ai.ui.mergeContinuation
import me.rerere.ai.ui.mergeContinuedText
import me.rerere.ai.ui.stripThinkTags
import me.rerere.ai.util.json
import java.io.IOException
import kotlin.time.Clock
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.TimeMark
import kotlin.time.TimeSource

// 输出为空的工具会被当成没执行过，之后每一步都会再执行一次，所以换成占位文本
private const val EMPTY_TOOL_OUTPUT = "(no output)"

// 流中断前至少吐出这么多有效字符才启用“保底续写”，避免只吐了几个字就强行续写
private const val MIN_CHECKPOINT_TEXT_CHARS = 40

// 模型返回 0 字空正文（含只吐思考链无正文）时自动静默重拉的间隔
private const val EMPTY_RESPONSE_RETRY_DELAY_MS = 350L

// 连续重复调用完全相同的工具与参数达到阈值时，先提醒纠错，仍不改则在执行前熔断防空烧额度
private const val LOOP_WARN_STREAK = 2
private const val LOOP_ABORT_STREAK = 4
// A->B->A->B 交替死循环检测窗口：连续 2 个完整周期提醒，连续 3 个完整周期熔断
private const val PING_PONG_WARN_WINDOW = 4
private const val PING_PONG_ABORT_WINDOW = 6

private class StreamChunkHandlingException(override val cause: Throwable) : RuntimeException(cause)

internal class AgentLoop(
    private val request: AgentRequest,
    private val hooks: AgentHooks,
    private val events: FlowCollector<AgentEvent>,
) {
    private val history: List<UIMessage>

    // 本轮的助手消息；新的一轮在第一次请求模型时才创建
    private var message: UIMessage?

    init {
        val last = request.messages.lastOrNull()
        if (last?.role == MessageRole.ASSISTANT) {
            history = request.messages.dropLast(1)
            message = last
        } else {
            history = request.messages
            message = null
        }
    }

    suspend fun run() {
        var steps = 0
        var autoContinuations = 0
        var lastStepPrevTextLen = 0
        var lastToolSignature: List<Pair<String, String>>? = null
        var identicalToolStreak = 0
        val recentBatchSignatures = ArrayDeque<List<Pair<String, String>>>()
        while (true) {
            val current = message
            var toolsExecuted = false
            var isContinuation = false
            if (current != null && current.getTools().any { !it.isExecuted }) {
                val pending = requestApprovals(current)
                if (pending.isNotEmpty()) return finish(AgentFinishReason.AwaitingApproval(pending))
                // 覆盖 Auto 与 AutoApproved，避免自动审批放行的工具绕过死循环熔断；用户手动 Approved 视为显式重试
                val batchSignature = checkNotNull(message).getTools()
                    .filter {
                        !it.isExecuted &&
                            (it.approvalState == ToolApprovalState.Auto || it.approvalState is ToolApprovalState.AutoApproved)
                    }
                    .map { it.toolName to canonicalizeToolInput(it.input) }
                if (batchSignature.isNotEmpty() && batchSignature == lastToolSignature) {
                    identicalToolStreak++
                } else {
                    lastToolSignature = batchSignature.takeIf { it.isNotEmpty() }
                    identicalToolStreak = if (batchSignature.isNotEmpty()) 1 else 0
                }
                if (batchSignature.isNotEmpty()) {
                    recentBatchSignatures.addLast(batchSignature)
                    while (recentBatchSignatures.size > PING_PONG_ABORT_WINDOW) {
                        recentBatchSignatures.removeFirst()
                    }
                } else {
                    recentBatchSignatures.clear()
                }
                val isPingPongAbort = isAlternatingLoop(recentBatchSignatures, PING_PONG_ABORT_WINDOW)
                val isPingPongWarn = !isPingPongAbort && isAlternatingLoop(recentBatchSignatures, PING_PONG_WARN_WINDOW)

                if (identicalToolStreak >= LOOP_ABORT_STREAK || isPingPongAbort) {
                    val abortReason = if (isPingPongAbort) {
                        "Stopped automatically after repeating an alternating tool call loop to prevent wasting tokens."
                    } else {
                        "Stopped automatically after repeating the exact same tool call(s) $identicalToolStreak times in a row to prevent wasting tokens."
                    }
                    // 熔断前不实际执行重复工具，但必须为未闭合的 tool_call 填回错误结果，保证消息历史协议合法
                    abortPendingTools(abortReason)
                    update(checkNotNull(message).let { it.copy(parts = it.parts + UIMessagePart.Notice(title = "Loop Guard", text = abortReason)) })
                    return finish(AgentFinishReason.StepLimitReached)
                }

                executeTools()
                toolsExecuted = true
                if (identicalToolStreak >= LOOP_WARN_STREAK || isPingPongWarn) {
                    val warnNotice = if (isPingPongWarn) {
                        "You are alternating between the exact same tool calls without progress. Break the loop — try a different approach or report the result to the user."
                    } else {
                        "You repeated the exact same tool call(s) with identical arguments. Do NOT repeat them again — change your arguments, choose a different tool, or report the result to the user."
                    }
                    update(checkNotNull(message).let { it.copy(parts = it.parts + UIMessagePart.Notice(title = "Loop Guard", text = warnNotice)) })
                }
            } else if (current != null && steps > 0) {
                val currentTextLen = current.toText().length
                val canAutoContinue = request.autoContinueOnTruncation &&
                    autoContinuations < request.maxAutoContinuations &&
                    currentTextLen > lastStepPrevTextLen &&
                    isAutoContinuableTruncation(current.finishReason)
                if (canAutoContinue) {
                    autoContinuations++
                    isContinuation = true
                    events.emit(
                        AgentEvent.Continuing(
                            attempt = autoContinuations,
                            maxAttempts = request.maxAutoContinuations,
                            reason = current.finishReason,
                        )
                    )
                } else {
                    return finish(AgentFinishReason.Completed)
                }
            } else if (current != null && steps == 0) {
                // 手动续写末尾已有的助手正文回复（非工具恢复、非检查点通知恢复）
                isContinuation = !current.parts.lastOrNull().isModelsTurn() && current.toText().isNotBlank()
            }
            if (steps == request.maxSteps) return finish(AgentFinishReason.StepLimitReached)
            // 只在刚执行完工具时问：接着一条已经执行完的消息继续时不问，否则暂停之后再运行又会立刻暂停
            if (toolsExecuted && hooks.shouldPause(checkNotNull(message))) return finish(AgentFinishReason.Paused)
            lastStepPrevTextLen = message?.toText()?.length ?: 0
            generateStep(isContinuation = isContinuation)
            steps++
        }
    }

    // 新的工具调用按定义判断是否需要审批，先交给 hooks 审核，没有放行的标为 Pending；返回仍在等待审批的调用
    private suspend fun requestApprovals(current: UIMessage): Set<String> {
        val undecided = current.getTools().filter { tool ->
            !tool.isExecuted && tool.approvalState == ToolApprovalState.Auto &&
                findTool(tool.toolName)?.needsApproval?.invoke(tool.inputAsJson()) == true
        }
        if (undecided.isNotEmpty()) {
            val reviewable = undecided.filter { findTool(it.toolName)?.requiresUserInput == false }
            val reviews = if (reviewable.isEmpty()) {
                emptyMap()
            } else {
                events.emit(AgentEvent.ReviewingApprovals)
                hooks.reviewApprovals(current, reviewable)
            }
            update(
                current.copy(
                    parts = current.parts.map { part ->
                        if (part !is UIMessagePart.Tool || part !in undecided) return@map part
                        val review = reviews[part.toolCallId]?.takeIf { part in reviewable }
                        part.copy(
                            approvalState = if (review?.approved == true) {
                                ToolApprovalState.AutoApproved(review.reason)
                            } else {
                                ToolApprovalState.Pending(review?.reason.orEmpty())
                            }
                        )
                    }
                )
            )
        }
        return checkNotNull(message).getTools().filter { it.isPending }.mapTo(LinkedHashSet()) { it.toolCallId }
    }

    private suspend fun generateStep(isContinuation: Boolean) {
        if (!isContinuation) {
            appendPendingParts()
        }
        val current = message
        val step = hooks.prepareStep(
            messages = if (current == null) history else history + current,
            isContinuation = isContinuation,
        )
        val params = step.params.copy(tools = request.tools)
        // 只带着追加内容创建的消息还没有模型 id
        val base = current?.let { it.copy(modelId = it.modelId ?: params.model.id) } ?: UIMessage(
            role = MessageRole.ASSISTANT,
            parts = emptyList(),
            modelId = params.model.id,
        )
        if (isContinuation) {
            val (delta, elapsed) = if (request.stream) {
                streamContinuation(step.messages, params, base)
            } else {
                generateContinuation(step.messages, params, base)
            }
            val finishedDelta = hooks.finishStep(delta, newPartsFrom = 0)
            val merged = mergeStepContinuation(base, finishedDelta, elapsed)
            update(merged.copy(finishedAt = now()))
        } else {
            val maxEmptyRetries = request.retry.maxEmptyResponseRetries.coerceIn(0, 3)
            var emptyAttempt = 0
            var generated: UIMessage
            while (true) {
                generated = if (request.stream) {
                    stream(step.messages, params, base)
                } else {
                    generate(step.messages, params, base)
                }
                if (!isEmptyGeneratedStep(generated, base)) {
                    break
                }
                if (classifyFinishReason(generated.finishReason) == MessageTruncationKind.SAFETY) {
                    break
                }
                if (emptyAttempt >= maxEmptyRetries) {
                    // 依然空回复：若底层已给出明确的策略拦截码（如 PROHIBITED_CONTENT / SAFETY）则原样保留，
                    // 否则强制标记为 EMPTY_RESPONSE，绝不留一个假装正常完成的空白气泡
                    val existingKind = classifyFinishReason(generated.finishReason)
                    if (existingKind != MessageTruncationKind.SAFETY && existingKind != MessageTruncationKind.EMPTY) {
                        generated = generated.copy(finishReason = FINISH_REASON_EMPTY_RESPONSE)
                    }
                    break
                }
                emptyAttempt++
                // 清除上一次空回复尝试在流式预览里残留的孤立 Reasoning / usage / ttftMs
                events.emit(AgentEvent.MessageUpdated(base))
                events.emit(
                    AgentEvent.Retrying(
                        RetryAttempt(
                            cause = EmptyResponseRetryException(),
                            retry = emptyAttempt,
                            maxRetries = maxEmptyRetries,
                            delay = EMPTY_RESPONSE_RETRY_DELAY_MS.milliseconds,
                        )
                    )
                )
                delay(EMPTY_RESPONSE_RETRY_DELAY_MS)
            }
            update(hooks.finishStep(generated, newPartsFrom = base.parts.size).copy(finishedAt = now()))
        }
    }

    private fun isEmptyGeneratedStep(generated: UIMessage, base: UIMessage): Boolean {
        val addedParts = generated.parts.drop(base.parts.size)
        if (addedParts.isEmpty()) return true
        val combinedText = addedParts
            .filterIsInstance<UIMessagePart.Text>()
            .joinToString("") { it.text }
        if (combinedText.stripThinkTags().isNotBlank()) return false
        return addedParts.none { part ->
            when (part) {
                is UIMessagePart.Tool,
                is UIMessagePart.ServerTool,
                is UIMessagePart.Image,
                is UIMessagePart.Video,
                is UIMessagePart.Audio,
                is UIMessagePart.Document,
                -> true
                else -> false
            }
        }
    }

    // 续写普通回复时最后一个 part 不是执行完的工具或通知，这时追加会把续写变成新的一轮
    private suspend fun appendPendingParts() {
        val current = message
        if (current != null && !current.parts.lastOrNull().isModelsTurn()) return
        val parts = hooks.pendingParts()
        if (parts.isEmpty()) return
        val base = current ?: UIMessage(role = MessageRole.ASSISTANT, parts = emptyList())
        update(base.copy(parts = base.parts + parts))
    }

    private suspend fun stream(
        messages: List<UIMessage>,
        params: TextGenerationParams,
        base: UIMessage,
    ): UIMessage {
        // 多轮工具调用共用同一条助手消息，消息上已有的 usage 和耗时来自之前的步骤。
        // 本步从清空的统计开始（merge 只适合同一次请求内的快照），再与之前的步骤累加。
        val stepStart = base.copy(usage = null, generationTimeMs = null, ttftMs = null, finishReason = null)
        val baseTextLen = stepStart.toText().stripThinkTags().length
        return try {
            withRetry(request.retry, onRetry = { events.emit(AgentEvent.Retrying(it)) }) {
                // 每次重试都从本步开始时的消息重新合并，不会把重试的响应接在已经展示的半截回复后面；
                // 各次尝试共用同一个消息 id，调用方直接覆盖即可。
                val handler = StreamChunkHandler(params.model)
                var attempt = stepStart
                val requestMark = TimeSource.Monotonic.markNow()
                var firstContentMark: TimeMark? = null
                var stepTtft: Duration? = null
                var sawFinishChunk = false
                try {
                    request.provider.streamText(request.providerSetting, messages, params).collect { chunk ->
                        try {
                            if (firstContentMark == null && chunk.isContentToken()) {
                                firstContentMark = TimeSource.Monotonic.markNow()
                                stepTtft = requestMark.elapsedNow()
                            }
                            if (chunk is StreamChunk.Finish) sawFinishChunk = true
                            attempt = handler.handle(listOf(attempt), chunk).single()
                            preview(
                                attempt.withStepStats(
                                    stepBase = base,
                                    stepTime = firstContentMark?.elapsedNow() ?: Duration.ZERO,
                                    stepTtft = stepTtft,
                                ),
                                newPartsFrom = base.parts.size,
                            )
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Throwable) {
                            // 合并失败或下游处理失败都不是网络故障，不能重放模型请求
                            throw StreamChunkHandlingException(e)
                        }
                    }
                } catch (e: IOException) {
                    // 若开启抗截断且本次流已吐出足够有效正文（剔除 <think> 思考块），保留检查点转入自动续写，不再清空重写
                    val emittedChars = (attempt.toText().stripThinkTags().length - baseTextLen).coerceAtLeast(0)
                    if (request.autoContinueOnTruncation && emittedChars >= MIN_CHECKPOINT_TEXT_CHARS) {
                        return@withRetry attempt.copy(finishReason = FINISH_REASON_INTERRUPTED)
                            .finishReasoning()
                            .withStepStats(
                                stepBase = base,
                                stepTime = firstContentMark?.elapsedNow() ?: Duration.ZERO,
                                stepTtft = stepTtft ?: requestMark.elapsedNow(),
                            )
                    }
                    throw e
                }
                val finalAttempt = maybeMarkSilentEof(
                    attempt = attempt,
                    emittedChars = (attempt.toText().stripThinkTags().length - baseTextLen).coerceAtLeast(0),
                    sawFinishChunk = sawFinishChunk,
                )
                finalAttempt.withStepStats(
                    stepBase = base,
                    stepTime = firstContentMark?.elapsedNow() ?: Duration.ZERO,
                    stepTtft = stepTtft ?: requestMark.elapsedNow(),
                )
            }
        } catch (e: StreamChunkHandlingException) {
            throw e.cause
        }
    }

    private suspend fun streamContinuation(
        messages: List<UIMessage>,
        params: TextGenerationParams,
        base: UIMessage,
    ): Pair<UIMessage, Duration> {
        val deltaStart = UIMessage(
            id = base.id,
            role = MessageRole.ASSISTANT,
            parts = emptyList(),
            modelId = params.model.id,
        )
        return try {
            withRetry(request.retry, onRetry = { events.emit(AgentEvent.Retrying(it)) }) {
                val handler = StreamChunkHandler(params.model)
                var delta = deltaStart
                val requestMark = TimeSource.Monotonic.markNow()
                var firstContentMark: TimeMark? = null
                var stepTtft: Duration? = null
                var sawFinishChunk = false
                try {
                    request.provider.streamText(request.providerSetting, messages, params).collect { chunk ->
                        try {
                            if (firstContentMark == null && chunk.isContentToken()) {
                                firstContentMark = TimeSource.Monotonic.markNow()
                                stepTtft = requestMark.elapsedNow()
                            }
                            if (chunk is StreamChunk.Finish) sawFinishChunk = true
                            delta = handler.handle(listOf(delta), chunk).single()
                            val previewedDelta = hooks.previewStep(
                                delta.copy(ttftMs = stepTtft?.inWholeMilliseconds),
                                newPartsFrom = 0,
                            )
                            val merged = mergeStepContinuation(
                                base = base,
                                delta = previewedDelta,
                                stepTime = firstContentMark?.elapsedNow() ?: Duration.ZERO,
                            )
                            events.emit(AgentEvent.MessageUpdated(merged))
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Throwable) {
                            throw StreamChunkHandlingException(e)
                        }
                    }
                } catch (e: IOException) {
                    val emittedChars = delta.toText().stripThinkTags().length
                    if (request.autoContinueOnTruncation && emittedChars >= MIN_CHECKPOINT_TEXT_CHARS) {
                        val elapsed = firstContentMark?.elapsedNow() ?: Duration.ZERO
                        val resolvedTtft = (stepTtft ?: requestMark.elapsedNow()).inWholeMilliseconds
                        return@withRetry delta.copy(
                            finishReason = FINISH_REASON_INTERRUPTED,
                            ttftMs = resolvedTtft,
                        ).finishReasoning() to elapsed
                    }
                    throw e
                }
                val finalDelta = maybeMarkSilentEof(
                    attempt = delta,
                    emittedChars = delta.toText().stripThinkTags().length,
                    sawFinishChunk = sawFinishChunk,
                    combinedText = mergeContinuedText(base.toText(), delta.toText()),
                ).copy(ttftMs = (stepTtft ?: requestMark.elapsedNow()).inWholeMilliseconds)
                finalDelta to (firstContentMark?.elapsedNow() ?: Duration.ZERO)
            }
        } catch (e: StreamChunkHandlingException) {
            throw e.cause
        }
    }

    private fun maybeMarkSilentEof(
        attempt: UIMessage,
        emittedChars: Int,
        sawFinishChunk: Boolean,
        combinedText: String = attempt.toText(),
    ): UIMessage {
        if (!request.autoContinueOnTruncation) return attempt
        if (attempt.getTools().isNotEmpty()) return attempt
        if (emittedChars < MIN_CHECKPOINT_TEXT_CHARS) return attempt
        if (!sawFinishChunk) {
            return attempt.copy(finishReason = FINISH_REASON_SILENT_EOF).finishReasoning()
        }
        if (attempt.finishReason == null && looksTruncatedMidSentence(combinedText)) {
            return attempt.copy(finishReason = FINISH_REASON_SILENT_EOF).finishReasoning()
        }
        return attempt
    }

    private fun mergeStepContinuation(base: UIMessage, delta: UIMessage, stepTime: Duration): UIMessage {
        val merged = base.mergeContinuation(delta.copy(usage = null, lastUsage = null))
        val mergedTtft = when {
            base.ttftMs == null && delta.ttftMs == null -> null
            else -> (base.ttftMs ?: 0L) + (delta.ttftMs ?: 0L)
        }
        return merged.copy(
            usage = base.usage.sum(delta.usage),
            lastUsage = delta.usage ?: base.lastUsage,
            generationTimeMs = (base.generationTimeMs ?: 0L) + stepTime.inWholeMilliseconds,
            ttftMs = mergedTtft,
            stepCount = (base.stepCount ?: 0) + 1,
        )
    }

    private suspend fun generate(
        messages: List<UIMessage>,
        params: TextGenerationParams,
        base: UIMessage,
    ): UIMessage {
        // 非流式拿不到首 token 时间，只能统计最后一次尝试的整个请求耗时
        var requestMark = TimeSource.Monotonic.markNow()
        val result = withRetry(request.retry, onRetry = { events.emit(AgentEvent.Retrying(it)) }) {
            requestMark = TimeSource.Monotonic.markNow()
            request.provider.generateText(request.providerSetting, messages, params)
        }
        val requestTime = requestMark.elapsedNow()
        // 和流式一样只追加 part，不并进之前步骤的文本或推理里，否则 newPartsFrom 之后就不全是这一步的内容了。
        // 一次请求只有一份 usage；没有返回时保持为空，累加时沿用之前步骤的统计
        val generated = base.copy(
            parts = base.parts + result.message.parts,
            annotations = result.message.annotations.ifEmpty { base.annotations },
            modelId = params.model.id,
            usage = result.usage,
            finishReason = result.finishReason,
        ).finishReasoning().withStepStats(base, requestTime)
        preview(generated, newPartsFrom = base.parts.size)
        return generated
    }

    private suspend fun generateContinuation(
        messages: List<UIMessage>,
        params: TextGenerationParams,
        base: UIMessage,
    ): Pair<UIMessage, Duration> {
        var requestMark = TimeSource.Monotonic.markNow()
        val result = withRetry(request.retry, onRetry = { events.emit(AgentEvent.Retrying(it)) }) {
            requestMark = TimeSource.Monotonic.markNow()
            request.provider.generateText(request.providerSetting, messages, params)
        }
        val requestTime = requestMark.elapsedNow()
        val delta = UIMessage(
            id = base.id,
            role = MessageRole.ASSISTANT,
            parts = result.message.parts,
            annotations = result.message.annotations,
            modelId = params.model.id,
            usage = result.usage,
            finishReason = result.finishReason,
        ).finishReasoning()
        val previewed = hooks.previewStep(delta, newPartsFrom = 0)
        events.emit(AgentEvent.MessageUpdated(mergeStepContinuation(base, previewed, requestTime)))
        return delta to requestTime
    }

    // 同批工具全部声明为无副作用只读且均已放行时并发执行以缩短多工具延迟；其余严格串行保安全与顺序。
    private suspend fun executeTools() {
        val tools = checkNotNull(message).getTools().filter { !it.isExecuted }
        val canParallelize = tools.size >= 2 && tools.all { tool ->
            (tool.approvalState == ToolApprovalState.Auto ||
                tool.approvalState == ToolApprovalState.Approved ||
                tool.approvalState is ToolApprovalState.AutoApproved) &&
                findTool(tool.toolName)?.readOnly == true
        }
        if (canParallelize) {
            val start = Clock.System.now()
            tools.forEach { tool ->
                updateTool(tool.toolCallId) { it.copy(startedAt = start, finishedAt = null) }
            }
            val results = coroutineScope {
                tools.map { tool ->
                    async { tool.toolCallId to execute(tool) }
                }.awaitAll()
            }
            val finishedAt = Clock.System.now()
            results.forEach { (toolCallId, output) ->
                updateTool(toolCallId) { it.copy(output = output, finishedAt = finishedAt) }
            }
            return
        }
        for (tool in tools) {
            // 只给真正运行的工具计时；开始时先写一次，界面才能在执行中实时显示耗时
            val runs = when (tool.approvalState) {
                ToolApprovalState.Auto, ToolApprovalState.Approved, is ToolApprovalState.AutoApproved -> true
                else -> false
            }
            if (runs) updateTool(tool.toolCallId) { it.copy(startedAt = Clock.System.now(), finishedAt = null) }
            val output = execute(tool)
            updateTool(tool.toolCallId) {
                it.copy(output = output, finishedAt = if (runs) Clock.System.now() else it.finishedAt)
            }
        }
    }

    private suspend fun abortPendingTools(reason: String) {
        val pendingTools = checkNotNull(message).getTools().filter { !it.isExecuted }
        for (tool in pendingTools) {
            val output = when (val state = tool.approvalState) {
                is ToolApprovalState.Denied -> errorOutput(
                    "Tool execution denied by user. Reason: ${state.reason.ifBlank { "No reason provided" }}"
                )
                is ToolApprovalState.Answered -> listOf(UIMessagePart.Text(state.answer))
                else -> errorOutput(reason)
            }
            updateTool(tool.toolCallId) { it.copy(output = output) }
        }
    }

    private suspend fun updateTool(toolCallId: String, transform: (UIMessagePart.Tool) -> UIMessagePart.Tool) {
        val current = checkNotNull(message)
        update(
            current.copy(
                parts = current.parts.map { part ->
                    if (part is UIMessagePart.Tool && part.toolCallId == toolCallId) transform(part) else part
                }
            )
        )
    }

    private suspend fun execute(tool: UIMessagePart.Tool): List<UIMessagePart> =
        when (val state = tool.approvalState) {
            is ToolApprovalState.Denied -> errorOutput(
                "Tool execution denied by user. Reason: ${state.reason.ifBlank { "No reason provided" }}"
            )

            is ToolApprovalState.Answered -> listOf(UIMessagePart.Text(state.answer))
            ToolApprovalState.Auto, ToolApprovalState.Approved, is ToolApprovalState.AutoApproved -> runTool(tool)
            is ToolApprovalState.Pending -> error("Tool ${tool.toolCallId} is still waiting for approval")
        }

    private suspend fun runTool(tool: UIMessagePart.Tool): List<UIMessagePart> = try {
        val definition = findTool(tool.toolName) ?: error("Tool ${tool.toolName} not found")
        val args = runCatching { json.parseToJsonElement(tool.input.ifBlank { "{}" }) }
            .getOrElse { error("Invalid tool arguments JSON for ${tool.toolName}: ${it.message}") }
        definition.execute(args).ifEmpty { listOf(UIMessagePart.Text(EMPTY_TOOL_OUTPUT)) }
    } catch (e: CancellationException) {
        // 取消必须向上传播，否则停止生成会被误报为工具执行错误
        throw e
    } catch (e: Throwable) {
        val briefStack = e.stackTrace
            .filter { it.className.startsWith("me.rerere.") }
            .take(2)
            .joinToString(" <- ") { "${it.fileName ?: it.className.substringAfterLast('.')}:${it.lineNumber}" }
        val location = if (briefStack.isNotEmpty()) " ($briefStack)" else ""
        errorOutput("[${e.javaClass.simpleName}] ${e.message ?: "unexpected error"}$location")
    }

    private fun findTool(name: String) = request.tools.find { it.name == name }

    private suspend fun update(updated: UIMessage) {
        message = updated
        events.emit(AgentEvent.MessageUpdated(updated))
    }

    // 生成中途的内容只发给调用方，这一步结束前循环内部一直基于原始内容合并
    private suspend fun preview(generating: UIMessage, newPartsFrom: Int) {
        events.emit(AgentEvent.MessageUpdated(hooks.previewStep(generating, newPartsFrom)))
    }

    private suspend fun finish(reason: AgentFinishReason) {
        events.emit(AgentEvent.Finished(checkNotNull(message), reason))
    }
}

private fun UIMessagePart?.isModelsTurn() =
    (this is UIMessagePart.Tool && isExecuted) || this is UIMessagePart.Notice

private fun errorOutput(error: String): List<UIMessagePart> =
    listOf(UIMessagePart.Text(buildJsonObject { put("error", error) }.toString()))

private fun canonicalizeToolInput(raw: String): String {
    val trimmed = raw.trim()
    if (trimmed.isEmpty()) return "{}"
    return runCatching {
        canonicalizeJsonElement(json.parseToJsonElement(trimmed)).toString()
    }.getOrDefault(trimmed)
}

private fun canonicalizeJsonElement(element: JsonElement): JsonElement = when (element) {
    is JsonObject -> JsonObject(
        element.entries.sortedBy { it.key }.associate { (k, v) -> k to canonicalizeJsonElement(v) }
    )
    is JsonArray -> JsonArray(element.map(::canonicalizeJsonElement))
    else -> element
}

private fun isAlternatingLoop(
    history: ArrayDeque<List<Pair<String, String>>>,
    window: Int,
): Boolean {
    if (history.size < window) return false
    val tail = history.toList().takeLast(window)
    val a = tail[0]
    val b = tail[1]
    if (a == b) return false
    return tail.indices.all { idx -> tail[idx] == if (idx % 2 == 0) a else b }
}

// 判断是否为真正携带模型生成内容的 chunk（跳过空元数据/start/finish，精准切分 TTFT 与纯吐字耗时）
private fun StreamChunk.isContentToken(): Boolean = when (this) {
    is StreamChunk.TextDelta -> text.isNotEmpty()
    is StreamChunk.ReasoningDelta -> text.isNotEmpty()
    is StreamChunk.ToolCallDelta -> toolNameDelta.isNotEmpty() || inputDelta.isNotEmpty()
    is StreamChunk.ServerToolStart,
    is StreamChunk.ServerToolInputDelta,
    is StreamChunk.ImageDelta,
    is StreamChunk.ImageSnapshot -> true
    else -> false
}

// 把本步的 usage、生成耗时和 TTFT 累加到之前步骤的统计上；接收者只带本步的 usage
private fun UIMessage.withStepStats(
    stepBase: UIMessage,
    stepTime: Duration,
    stepTtft: Duration? = null,
): UIMessage {
    val mergedTtft = when {
        stepBase.ttftMs == null && stepTtft == null -> null
        else -> (stepBase.ttftMs ?: 0L) + (stepTtft?.inWholeMilliseconds ?: 0L)
    }
    return copy(
        usage = stepBase.usage.sum(usage),
        generationTimeMs = (stepBase.generationTimeMs ?: 0L) + stepTime.inWholeMilliseconds,
        ttftMs = mergedTtft,
        // 上下文占用只看最后一次请求，usage 是多步累计值；本步没返回 usage 时沿用之前步骤的
        lastUsage = usage ?: stepBase.lastUsage,
        stepCount = (stepBase.stepCount ?: 0) + 1,
    )
}

private fun now() = Clock.System.now().toLocalDateTime(TimeZone.currentSystemDefault())
