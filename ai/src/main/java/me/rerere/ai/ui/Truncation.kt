package me.rerere.ai.ui

import me.rerere.ai.core.MessageRole
import me.rerere.ai.core.merge

const val FINISH_REASON_INTERRUPTED = "interrupted"
const val FINISH_REASON_STALLED = "stream_stalled"
const val FINISH_REASON_SILENT_EOF = "silent_eof"
const val FINISH_REASON_EMPTY_RESPONSE = "empty_response"

enum class MessageTruncationKind {
    NONE,
    LENGTH,
    INTERRUPTED,
    SAFETY,
    EMPTY,
}

fun classifyFinishReason(finishReason: String?): MessageTruncationKind {
    val normalized = finishReason?.trim()?.lowercase()?.takeIf { it.isNotEmpty() } ?: return MessageTruncationKind.NONE
    return when {
        normalized == "max_tokens" ||
            normalized == "length" ||
            normalized == "max_output_tokens" ||
            normalized == "model_context_window_exceeded" ||
            normalized.contains("max_output_tokens") ||
            normalized.contains("max_tokens") -> MessageTruncationKind.LENGTH

        normalized == FINISH_REASON_INTERRUPTED ||
            normalized == FINISH_REASON_STALLED ||
            normalized == FINISH_REASON_SILENT_EOF ||
            normalized == "stream_error" -> MessageTruncationKind.INTERRUPTED

        normalized == "safety" ||
            normalized == "recitation" ||
            normalized == "prohibited_content" ||
            normalized == "blocklist" ||
            normalized == "spii" ||
            normalized == "content_filter" ||
            normalized == "refusal" ||
            normalized == "image_safety" ||
            normalized == "image_prohibited_content" ||
            normalized == "malformed_function_call" -> MessageTruncationKind.SAFETY

        normalized == FINISH_REASON_EMPTY_RESPONSE ||
            normalized == "other" ||
            normalized == "no_content" -> MessageTruncationKind.EMPTY

        else -> MessageTruncationKind.NONE
    }
}

private val THINK_TAG_BLOCK_REGEX = Regex("<think\\b[^>]*>[\\s\\S]*?</think>", RegexOption.IGNORE_CASE)
private val LEADING_UNCLOSED_THINK_REGEX = Regex("\\A\\s*<think\\b[^>]*>[\\s\\S]*\\z", RegexOption.IGNORE_CASE)

/** 剥离纯文本中的 `<think>...</think>`（含不区分大小写、多行与开头未闭合的纯思考块），用于判定是否存在有效正文。 */
fun String.stripThinkTags(): String =
    replace(THINK_TAG_BLOCK_REGEX, "").replace(LEADING_UNCLOSED_THINK_REGEX, "")

fun UIMessage.hasVisibleAssistantOutput(): Boolean {
    if (toText().stripThinkTags().isNotBlank()) return true
    if (getTools().isNotEmpty()) return true
    return parts.any {
        it is UIMessagePart.ServerTool ||
            it is UIMessagePart.Image ||
            it is UIMessagePart.Video ||
            it is UIMessagePart.Audio ||
            it is UIMessagePart.Document
    }
}

fun UIMessage.truncationKind(): MessageTruncationKind {
    if (role != MessageRole.ASSISTANT) return MessageTruncationKind.NONE
    val byReason = classifyFinishReason(finishReason)
    if (byReason != MessageTruncationKind.NONE) return byReason
    // 模型返回 0 字正文（含只吐了思考链但正文为空、且无工具/图片调用），绝不假装正常完成
    return if (!hasVisibleAssistantOutput()) MessageTruncationKind.EMPTY else MessageTruncationKind.NONE
}

fun isAutoContinuableTruncation(finishReason: String?): Boolean = when (classifyFinishReason(finishReason)) {
    MessageTruncationKind.LENGTH,
    MessageTruncationKind.INTERRUPTED,
    -> true

    MessageTruncationKind.NONE,
    MessageTruncationKind.SAFETY,
    MessageTruncationKind.EMPTY,
    -> false
}

private val TERMINAL_PUNCTUATION = setOf(
    '。', '！', '？', '…', '”', '’', '」', '』', '》', '】', '）', '：', '；',
    '.', '!', '?', '"', '\'', ')', ']', '}', '`', '~', '～', ':', ';',
)

private val CODE_FENCE_REGEX = Regex("```")
private val TRAILING_CLOSING_TAG_REGEX = Regex("</[A-Za-z_][\\w.:-]*\\s*>$")

/**
 * 仅在服务端未返回任何 finishReason（null）时辅助判断是否像中途断尾：
 * 正常收尾的句子通常以句末标点、引号、闭合括号、冒号/分号或 XML 闭合标签结束；
 * 若以普通文字、逗号或未闭合代码块结尾，则大概率被静默掐断。
 */
fun looksTruncatedMidSentence(text: String): Boolean {
    val trimmed = text.trimEnd()
    if (trimmed.length < 40) return false
    val fenceCount = CODE_FENCE_REGEX.findAll(trimmed).count()
    if (fenceCount % 2 == 1) return true
    if (TRAILING_CLOSING_TAG_REGEX.containsMatchIn(trimmed)) return false
    val lastChar = trimmed.last()
    return lastChar !in TERMINAL_PUNCTUATION
}

/**
 * 续写文本无缝拼接（Suffix-Prefix Overlap Trim）：
 * 消除模型续写时常见的“复述最后半句再接着写”问题，容忍续写开头多出的空白或省略号。
 */
fun mergeContinuedText(existing: String, continuation: String): String {
    if (existing.isEmpty()) return continuation
    if (continuation.isEmpty()) return existing

    // 剥离续写开头因模型习惯加上的引导省略号（仅用于匹配重叠，若未命中重叠则保留原文）
    val strippedLeadingSpace = continuation.trimStart(' ', '\t', '\r', '\n')
    val strippedEllipsis = strippedLeadingSpace
        .removePrefix("...")
        .removePrefix("……")
        .removePrefix("…")
        .trimStart(' ', '\t')

    val candidates = buildList {
        add(continuation to false)
        if (strippedLeadingSpace != continuation && strippedLeadingSpace.isNotEmpty()) {
            add(strippedLeadingSpace to true)
        }
        if (strippedEllipsis != strippedLeadingSpace && strippedEllipsis.isNotEmpty()) {
            add(strippedEllipsis to true)
        }
    }

    val existingTrimmedEnd = existing.trimEnd(' ', '\t')
    val maxWindow = 200
    val minOverlap = 3

    for ((candidate, trimmedPrefix) in candidates) {
        // 如果整个续写片段已经在末尾出现过（纯复读），直接返回原文本
        if (candidate.length >= minOverlap && existingTrimmedEnd.endsWith(candidate)) {
            return existing
        }
        val maxLen = minOf(existing.length, candidate.length, maxWindow)
        for (overlap in maxLen downTo minOverlap) {
            if (existing.regionMatches(existing.length - overlap, candidate, 0, overlap)) {
                return existing + candidate.substring(overlap)
            }
        }
        if (existingTrimmedEnd.length != existing.length) {
            val maxTrimLen = minOf(existingTrimmedEnd.length, candidate.length, maxWindow)
            for (overlap in maxTrimLen downTo minOverlap) {
                if (existingTrimmedEnd.regionMatches(existingTrimmedEnd.length - overlap, candidate, 0, overlap)) {
                    return existingTrimmedEnd + candidate.substring(overlap)
                }
            }
        }
        // 未命中重叠时不要吞掉用户/模型原本的换行
        if (!trimmedPrefix) continue
    }

    return existing + continuation
}

/**
 * 将一次续写步骤产出的增量 [delta] 无缝并入已有助手消息 [this]：
 * - 正文文本使用 [mergeContinuedText] 拼入最后一个 [UIMessagePart.Text]，避免把长段落拆成两块；
 * - 思考过程若原消息已有思考块则合并到原思考块，避免在断句正中间插进一张新的思考卡片；
 * - 其余 part（图片、工具、注解等）顺序追加。
 */
fun UIMessage.mergeContinuation(delta: UIMessage): UIMessage {
    val mergedParts = parts.toMutableList()
    var firstDeltaTextMerged = false

    for (part in delta.parts) {
        when (part) {
            is UIMessagePart.Text -> {
                if (part.text.isEmpty() && part.metadata == null) continue
                val lastTextIdx = mergedParts.indexOfLast { it is UIMessagePart.Text }
                val hasBlockingPartAfterText = lastTextIdx >= 0 && mergedParts
                    .subList(lastTextIdx + 1, mergedParts.size)
                    .any { it is UIMessagePart.Tool || it is UIMessagePart.ServerTool || it is UIMessagePart.Image }
                if (!firstDeltaTextMerged && lastTextIdx >= 0 && !hasBlockingPartAfterText) {
                    val prev = mergedParts[lastTextIdx] as UIMessagePart.Text
                    mergedParts[lastTextIdx] = prev.copy(
                        text = mergeContinuedText(prev.text, part.text),
                        metadata = part.metadata ?: prev.metadata,
                    )
                    firstDeltaTextMerged = true
                } else {
                    mergedParts.add(part)
                    firstDeltaTextMerged = true
                }
            }

            is UIMessagePart.Reasoning -> {
                if (part.reasoning.isBlank() && part.metadata == null) continue
                val lastReasoningIdx = mergedParts.indexOfLast { it is UIMessagePart.Reasoning }
                if (lastReasoningIdx >= 0) {
                    val prev = mergedParts[lastReasoningIdx] as UIMessagePart.Reasoning
                    val combined = if (prev.reasoning.isBlank()) {
                        part.reasoning
                    } else {
                        prev.reasoning.trimEnd() + "\n\n---\n\n" + part.reasoning.trimStart()
                    }
                    mergedParts[lastReasoningIdx] = prev.copy(
                        reasoning = combined,
                        finishedAt = part.finishedAt ?: prev.finishedAt,
                        metadata = part.metadata ?: prev.metadata,
                    )
                } else {
                    val firstTextIdx = mergedParts.indexOfFirst { it is UIMessagePart.Text }
                    if (firstTextIdx >= 0) {
                        mergedParts.add(firstTextIdx, part)
                    } else {
                        mergedParts.add(part)
                    }
                }
            }

            else -> mergedParts.add(part)
        }
    }

    val deltaHasVisibleOutput = delta.hasVisibleAssistantOutput()
    val resolvedFinishReason = if (
        !deltaHasVisibleOutput &&
        classifyFinishReason(delta.finishReason) == MessageTruncationKind.NONE &&
        classifyFinishReason(finishReason) != MessageTruncationKind.NONE
    ) {
        finishReason
    } else {
        delta.finishReason
    }

    return copy(
        parts = mergedParts,
        annotations = (annotations + delta.annotations).distinct(),
        finishedAt = delta.finishedAt ?: finishedAt,
        finishReason = resolvedFinishReason,
        modelId = modelId ?: delta.modelId,
        usage = when {
            usage == null -> delta.usage
            delta.usage == null -> usage
            else -> usage.merge(delta.usage)
        },
        lastUsage = delta.lastUsage ?: delta.usage ?: lastUsage,
    )
}
