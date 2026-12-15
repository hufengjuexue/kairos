package me.rerere.rikkahub.ui.pages.chat

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import me.rerere.ai.core.MessageRole
import me.rerere.ai.ui.UIMessage
import me.rerere.ai.ui.UIMessagePart
import me.rerere.hugeicons.HugeIcons
import me.rerere.hugeicons.stroke.Copy01
import me.rerere.hugeicons.stroke.Share04
import me.rerere.rikkahub.R
import me.rerere.rikkahub.data.ai.PromptDebugCache
import me.rerere.rikkahub.data.model.Assistant
import me.rerere.rikkahub.data.model.Conversation
import me.rerere.rikkahub.ui.components.message.rememberSheetScrollGuard
import me.rerere.rikkahub.ui.context.LocalToaster
import me.rerere.ui.toast.ToastType
import kotlin.math.ceil
import kotlin.math.roundToInt

internal enum class ContextSegmentKind {
    SYSTEM_PROMPT,
    MEMORY_AND_GRAPH,
    HISTORY_DIALOGUE,
    TOOLS_AND_MEDIA,
}

internal data class ContextSegment(
    val kind: ContextSegmentKind,
    val chars: Int,
    val estimatedTokens: Int,
)

internal data class ContextBreakdownReport(
    val isLiveRequest: Boolean,
    val messageCount: Int,
    val totalChars: Int,
    val totalEstimatedTokens: Int,
    val segments: List<ContextSegment>,
    val hasPreviousTurn: Boolean,
    val commonPrefixCount: Int,
    val stablePrefixTokens: Int,
) {
    val prefixStabilityPercent: Int
        get() = if (totalEstimatedTokens <= 0) 0 else {
            ((stablePrefixTokens.toDouble() / totalEstimatedTokens.toDouble()) * 100.0)
                .roundToInt()
                .coerceIn(0, 100)
        }
}

private val MEMORY_TAG_REGEX = Regex(
    pattern = """<(?:memory_context|memories|memory_graph|recalled_memories|memory)[^>]*>[\s\S]*?</(?:memory_context|memories|memory_graph|recalled_memories|memory)>""",
    option = RegexOption.IGNORE_CASE,
)

private val MEMORY_SECTION_MARKERS = listOf(
    "<memory",
    "<recalled_memories",
    "<memory_graph",
    "相关记忆",
    "关系图谱",
    "早期对话回顾",
    "Long-term memory",
    "Recalled memory",
    "Memory files",
    "/core.md",
    "/state.md",
)

internal fun analyzeContextBreakdown(
    snapshot: PromptDebugCache.DebugSnapshot?,
    conversation: Conversation,
    assistant: Assistant?,
): ContextBreakdownReport {
    val isLiveRequest = snapshot != null
    val messages: List<UIMessage> = snapshot?.current ?: buildList {
        val sys = assistant?.systemPrompt?.trim().orEmpty()
        if (sys.isNotEmpty()) add(UIMessage.system(sys))
        conversation.messageNodes.forEach { node ->
            val msg = node.currentMessage
            if (!msg.isContextCheckpoint && !msg.isNoticeOnly) add(msg)
        }
    }

    var systemChars = 0
    var memoryChars = 0
    var historyChars = 0
    var toolAndMediaChars = 0

    fun classifySystemText(text: String) {
        if (text.isEmpty()) return
        val matchedTags = MEMORY_TAG_REGEX.findAll(text).toList()
        if (matchedTags.isNotEmpty()) {
            val taggedLength = matchedTags.sumOf { it.value.length }
            memoryChars += taggedLength
            systemChars += (text.length - taggedLength).coerceAtLeast(0)
            return
        }
        val looksLikeMemoryBlock = MEMORY_SECTION_MARKERS.any { marker ->
            text.contains(marker, ignoreCase = true)
        }
        if (looksLikeMemoryBlock) {
            memoryChars += text.length
        } else {
            systemChars += text.length
        }
    }

    messages.forEach { msg ->
        msg.parts.forEach { part ->
            when (part) {
                is UIMessagePart.Text -> {
                    when (msg.role) {
                        MessageRole.SYSTEM -> classifySystemText(part.text)
                        MessageRole.USER, MessageRole.ASSISTANT -> historyChars += part.text.length
                        else -> toolAndMediaChars += part.text.length
                    }
                }
                is UIMessagePart.Tool -> {
                    toolAndMediaChars += part.toolName.length + part.input.length +
                        part.output.filterIsInstance<UIMessagePart.Text>().sumOf { it.text.length }
                }
                is UIMessagePart.ServerTool -> {
                    toolAndMediaChars += part.toolName.length +
                        (part.input?.toString()?.length ?: 0) +
                        (part.output?.toString()?.length ?: 0)
                }
                is UIMessagePart.ToolResult -> {
                    toolAndMediaChars += part.content.toString().length
                }
                is UIMessagePart.Image,
                is UIMessagePart.Document,
                is UIMessagePart.Audio,
                is UIMessagePart.Video -> {
                    // 多模态占位按固定等效字符估算
                    toolAndMediaChars += 600
                }
                else -> Unit
            }
        }
    }

    fun charsToTokens(chars: Int): Int = if (chars <= 0) 0 else ceil(chars * 0.35).toInt()

    val segments = listOf(
        ContextSegment(ContextSegmentKind.SYSTEM_PROMPT, systemChars, charsToTokens(systemChars)),
        ContextSegment(ContextSegmentKind.MEMORY_AND_GRAPH, memoryChars, charsToTokens(memoryChars)),
        ContextSegment(ContextSegmentKind.HISTORY_DIALOGUE, historyChars, charsToTokens(historyChars)),
        ContextSegment(ContextSegmentKind.TOOLS_AND_MEDIA, toolAndMediaChars, charsToTokens(toolAndMediaChars)),
    )
    val totalChars = segments.sumOf { it.chars }
    val totalTokens = segments.sumOf { it.estimatedTokens }

    val commonPrefix = snapshot?.commonPrefixCount ?: 0
    val stablePrefixChars = if (snapshot?.previous != null && commonPrefix > 0) {
        snapshot.current.take(commonPrefix).sumOf { messageCharLength(it) }
    } else {
        0
    }

    return ContextBreakdownReport(
        isLiveRequest = isLiveRequest,
        messageCount = messages.size,
        totalChars = totalChars,
        totalEstimatedTokens = totalTokens,
        segments = segments,
        hasPreviousTurn = snapshot?.previous != null,
        commonPrefixCount = commonPrefix,
        stablePrefixTokens = charsToTokens(stablePrefixChars),
    )
}

private fun messageCharLength(msg: UIMessage): Int = msg.parts.sumOf { part ->
    when (part) {
        is UIMessagePart.Text -> part.text.length
        is UIMessagePart.Tool -> part.toolName.length + part.input.length +
            part.output.filterIsInstance<UIMessagePart.Text>().sumOf { it.text.length }
        is UIMessagePart.ServerTool -> part.toolName.length +
            (part.input?.toString()?.length ?: 0) +
            (part.output?.toString()?.length ?: 0)
        is UIMessagePart.ToolResult -> part.content.toString().length
        is UIMessagePart.Image,
        is UIMessagePart.Document,
        is UIMessagePart.Audio,
        is UIMessagePart.Video -> 600
        else -> 0
    }
}

internal data class StoryScriptResult(
    val title: String,
    val fullText: String,
    val totalChars: Int,
    val entryCount: Int,
)

/**
 * 剥离思考链、工具调用与系统通知，按纯剧本 / 小说模式组装当前对话正文。
 */
internal fun buildStoryScript(
    conversation: Conversation,
    assistantName: String,
    userNickname: String,
    includeSpeakerNames: Boolean = true,
    includeUserMessages: Boolean = true,
): StoryScriptResult {
    val cleanAssistantName = assistantName.trim().ifBlank { "AI" }
    val cleanUserName = userNickname.trim().ifBlank { "你" }
    val entries = mutableListOf<String>()

    conversation.messageNodes.forEach { node ->
        val msg = node.currentMessage
        if (msg.isContextCheckpoint || msg.isNoticeOnly) return@forEach
        if (msg.role != MessageRole.USER && msg.role != MessageRole.ASSISTANT) return@forEach
        if (msg.role == MessageRole.USER && !includeUserMessages) return@forEach

        val body = msg.parts
            .filterIsInstance<UIMessagePart.Text>()
            .map { it.text.trim() }
            .filter { it.isNotEmpty() }
            .joinToString("\n\n")
            .trim()
        if (body.isEmpty()) return@forEach

        val formatted = if (includeSpeakerNames) {
            val speaker = if (msg.role == MessageRole.USER) cleanUserName else cleanAssistantName
            "【$speaker】\n$body"
        } else {
            body
        }
        entries.add(formatted)
    }

    val title = conversation.title.trim()
    val fullText = buildString {
        if (title.isNotEmpty()) {
            append("# ")
            append(title)
            append("\n\n")
        }
        append(entries.joinToString("\n\n"))
    }.trim()

    return StoryScriptResult(
        title = title,
        fullText = fullText,
        totalChars = fullText.length,
        entryCount = entries.size,
    )
}

@Composable
internal fun ContextBreakdownSheet(
    conversation: Conversation,
    assistant: Assistant?,
    onDismissRequest: () -> Unit,
) {
    val report = remember(conversation.id, conversation.messageNodes.size, assistant?.id) {
        analyzeContextBreakdown(
            snapshot = PromptDebugCache.getSnapshot(conversation.id),
            conversation = conversation,
            assistant = assistant,
        )
    }
    val maxSheetHeight = (LocalWindowInfo.current.containerDpSize.height * 0.80f).coerceAtLeast(360.dp)
    val scrollState = rememberScrollState()
    val scrollGuard = rememberSheetScrollGuard(scrollState)

    val segmentColors = mapOf(
        ContextSegmentKind.SYSTEM_PROMPT to MaterialTheme.colorScheme.primary,
        ContextSegmentKind.MEMORY_AND_GRAPH to MaterialTheme.colorScheme.tertiary,
        ContextSegmentKind.HISTORY_DIALOGUE to MaterialTheme.colorScheme.secondary,
        ContextSegmentKind.TOOLS_AND_MEDIA to MaterialTheme.colorScheme.outline,
    )

    ModalBottomSheet(
        onDismissRequest = onDismissRequest,
        sheetState = rememberBottomSheetState(
            initialValue = SheetValue.Hidden,
            enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded),
        ),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = maxSheetHeight),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = stringResource(R.string.chat_toolbox_context_breakdown),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                )
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = if (report.isLiveRequest) {
                        MaterialTheme.colorScheme.primaryContainer
                    } else {
                        MaterialTheme.colorScheme.surfaceContainerHigh
                    },
                ) {
                    Text(
                        text = stringResource(
                            if (report.isLiveRequest) {
                                R.string.chat_toolbox_context_source_live
                            } else {
                                R.string.chat_toolbox_context_source_estimated
                            }
                        ),
                        style = MaterialTheme.typography.labelSmall,
                        color = if (report.isLiveRequest) {
                            MaterialTheme.colorScheme.onPrimaryContainer
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                    )
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f, fill = false)
                    .nestedScroll(scrollGuard)
                    .verticalScroll(scrollState)
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                // 总量概览
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.Bottom,
                        ) {
                            Column {
                                Text(
                                    text = stringResource(R.string.chat_toolbox_context_total_tokens),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                Text(
                                    text = "~${formatCompactTokens(report.totalEstimatedTokens)} tok",
                                    style = MaterialTheme.typography.headlineSmall,
                                    fontWeight = FontWeight.SemiBold,
                                )
                            }
                            Text(
                                text = stringResource(
                                    R.string.chat_toolbox_context_summary_meta,
                                    report.totalChars,
                                    report.messageCount,
                                ),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }

                        // 彩色堆叠占比条
                        if (report.totalEstimatedTokens > 0) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(10.dp)
                                    .clip(RoundedCornerShape(999.dp))
                                    .background(MaterialTheme.colorScheme.surfaceContainerHighest),
                                horizontalArrangement = Arrangement.spacedBy(2.dp),
                            ) {
                                report.segments.filter { it.estimatedTokens > 0 }.forEach { seg ->
                                    val weight = (seg.estimatedTokens.toFloat() / report.totalEstimatedTokens)
                                        .coerceAtLeast(0.02f)
                                    Box(
                                        modifier = Modifier
                                            .weight(weight)
                                            .height(10.dp)
                                            .background(segmentColors[seg.kind] ?: MaterialTheme.colorScheme.primary)
                                    )
                                }
                            }
                        }
                    }
                }

                // 各分块明细
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        report.segments.forEach { seg ->
                            val pct = if (report.totalEstimatedTokens <= 0) {
                                0
                            } else {
                                ((seg.estimatedTokens.toDouble() / report.totalEstimatedTokens) * 100.0).roundToInt()
                            }
                            val label = when (seg.kind) {
                                ContextSegmentKind.SYSTEM_PROMPT ->
                                    stringResource(R.string.chat_toolbox_context_segment_system)
                                ContextSegmentKind.MEMORY_AND_GRAPH ->
                                    stringResource(R.string.chat_toolbox_context_segment_memory)
                                ContextSegmentKind.HISTORY_DIALOGUE ->
                                    stringResource(R.string.chat_toolbox_context_segment_history)
                                ContextSegmentKind.TOOLS_AND_MEDIA ->
                                    stringResource(R.string.chat_toolbox_context_segment_tools)
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(10.dp)
                                        .clip(CircleShape)
                                        .background(segmentColors[seg.kind] ?: MaterialTheme.colorScheme.primary)
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = label,
                                        style = MaterialTheme.typography.bodyMedium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        text = stringResource(R.string.chat_toolbox_context_chars_count, seg.chars),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                Column(horizontalAlignment = Alignment.End) {
                                    Text(
                                        text = "~${formatCompactTokens(seg.estimatedTokens)} tok",
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.Medium,
                                    )
                                    Text(
                                        text = "$pct%",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                    }
                }

                // 前缀缓存稳定度卡片（有上一轮真实请求对比时展示）
                if (report.hasPreviousTurn) {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.45f),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Text(
                                text = stringResource(
                                    R.string.chat_toolbox_context_prefix_title,
                                    report.prefixStabilityPercent,
                                ),
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold,
                            )
                            Text(
                                text = stringResource(
                                    R.string.chat_toolbox_context_prefix_desc,
                                    report.commonPrefixCount,
                                    report.messageCount,
                                ),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                } else if (!report.isLiveRequest) {
                    Text(
                        text = stringResource(R.string.chat_toolbox_context_estimated_hint),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 4.dp),
                    )
                }
            }
        }
    }
}

@Composable
internal fun StoryScriptSheet(
    conversation: Conversation,
    assistantName: String,
    userNickname: String,
    onDismissRequest: () -> Unit,
) {
    val context = LocalContext.current
    val toaster = LocalToaster.current
    var includeSpeakerNames by remember { mutableStateOf(true) }
    var includeUserMessages by remember { mutableStateOf(true) }

    val script = remember(
        conversation.id,
        conversation.messageNodes,
        assistantName,
        userNickname,
        includeSpeakerNames,
        includeUserMessages,
    ) {
        buildStoryScript(
            conversation = conversation,
            assistantName = assistantName,
            userNickname = userNickname,
            includeSpeakerNames = includeSpeakerNames,
            includeUserMessages = includeUserMessages,
        )
    }

    val maxSheetHeight = (LocalWindowInfo.current.containerDpSize.height * 0.84f).coerceAtLeast(420.dp)
    val scrollState = rememberScrollState()
    val scrollGuard = rememberSheetScrollGuard(scrollState)
    val copiedToast = stringResource(R.string.chat_toolbox_story_copied, script.totalChars)
    val shareTitle = stringResource(R.string.chat_toolbox_story_export_title)

    ModalBottomSheet(
        onDismissRequest = onDismissRequest,
        sheetState = rememberBottomSheetState(
            initialValue = SheetValue.Hidden,
            enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded),
        ),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = maxSheetHeight),
        ) {
            // 顶部标题 + 切换过滤选项
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = stringResource(R.string.chat_toolbox_story_title),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        text = stringResource(
                            R.string.chat_toolbox_story_meta,
                            script.entryCount,
                            script.totalChars,
                        ),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = includeSpeakerNames,
                        onClick = { includeSpeakerNames = !includeSpeakerNames },
                        label = { Text(stringResource(R.string.chat_toolbox_story_show_speaker)) },
                    )
                    FilterChip(
                        selected = includeUserMessages,
                        onClick = { includeUserMessages = !includeUserMessages },
                        label = { Text(stringResource(R.string.chat_toolbox_story_include_user)) },
                    )
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))

            // 正文沉浸阅读区
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f, fill = false)
                    .nestedScroll(scrollGuard)
                    .verticalScroll(scrollState)
                    .padding(horizontal = 20.dp, vertical = 14.dp),
            ) {
                if (script.fullText.isBlank()) {
                    Text(
                        text = stringResource(R.string.chat_toolbox_story_empty),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    SelectionContainer {
                        Text(
                            text = script.fullText,
                            style = MaterialTheme.typography.bodyMedium.copy(lineHeight = 24.sp),
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                    }
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))

            // 底部操作按钮：复制 / 系统分享导出
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                OutlinedButton(
                    onClick = {
                        copyPlainText(context, script.fullText)
                        toaster.show(copiedToast, type = ToastType.Success)
                    },
                    enabled = script.fullText.isNotBlank(),
                    modifier = Modifier.weight(1f),
                ) {
                    Icon(
                        imageVector = HugeIcons.Copy01,
                        contentDescription = null,
                        modifier = Modifier
                            .padding(end = 6.dp)
                            .size(16.dp),
                    )
                    Text(stringResource(R.string.chat_toolbox_story_copy))
                }
                Button(
                    onClick = {
                        sharePlainText(context, shareTitle, script.title, script.fullText)
                    },
                    enabled = script.fullText.isNotBlank(),
                    modifier = Modifier.weight(1f),
                ) {
                    Icon(
                        imageVector = HugeIcons.Share04,
                        contentDescription = null,
                        modifier = Modifier
                            .padding(end = 6.dp)
                            .size(16.dp),
                    )
                    Text(stringResource(R.string.chat_toolbox_story_share))
                }
            }
        }
    }
}

private fun formatCompactTokens(tokens: Int): String = when {
    tokens >= 1_000_000 -> String.format("%.1fM", tokens / 1_000_000.0)
    tokens >= 1_000 -> String.format("%.1fK", tokens / 1_000.0)
    else -> tokens.toString()
}

private fun copyPlainText(context: Context, text: String) {
    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
    clipboard.setPrimaryClip(ClipData.newPlainText("Kairos Story Script", text))
}

private fun sharePlainText(context: Context, chooserTitle: String, subject: String, text: String) {
    val intent = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        if (subject.isNotBlank()) putExtra(Intent.EXTRA_SUBJECT, subject)
        putExtra(Intent.EXTRA_TEXT, text)
    }
    context.startActivity(Intent.createChooser(intent, chooserTitle))
}
