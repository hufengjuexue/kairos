package me.rerere.rikkahub.ui.components.message

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import kotlinx.datetime.toJavaLocalDateTime
import me.rerere.ai.core.TokenUsage
import me.rerere.ai.ui.MessageTruncationKind
import me.rerere.ai.ui.UIMessage
import me.rerere.ai.ui.UIMessagePart
import me.rerere.ai.ui.truncationKind
import me.rerere.hugeicons.HugeIcons
import me.rerere.hugeicons.stroke.Layers01
import me.rerere.hugeicons.stroke.Repeat
import me.rerere.hugeicons.stroke.Zap
import me.rerere.rikkahub.R
import me.rerere.rikkahub.data.datastore.findArchivedModel
import me.rerere.rikkahub.data.datastore.findModelById
import me.rerere.rikkahub.data.model.MessageNode
import me.rerere.rikkahub.ui.context.LocalSettings
import me.rerere.rikkahub.utils.formatNumber
import me.rerere.rikkahub.utils.toFixed
import java.text.NumberFormat
import java.time.Duration

private const val BURST_MIN_STREAM_MS = 500L
private const val BURST_MIN_TOKENS = 50
private const val MAX_PLAUSIBLE_STREAM_TPS = 1000f
private const val MAX_PLAUSIBLE_TOTAL_TPS = 2000f

internal enum class TpsMode {
    /** 正常逐字流式生成：仅按首内容 token 到流结束的纯吐字耗时计算（不含首包等待与请求握手） */
    STREAMING,
    /** 服务端思考/缓冲后批量吐出：自动回退使用含首包等待的真实请求总耗时，杜绝 0.1s 吐几千算出几万 TPS */
    BURST_TOTAL,
    /** 旧消息无流式耗时记录：使用消息创建到完成的总时长估算 */
    WALL_CLOCK,
}

internal data class TpsMetrics(
    val tps: Float,
    val mode: TpsMode,
)

/**
 * 计算物理合理的有效 TPS：
 * 1. 正常流式回复：只用纯流式生成耗时 [generationTimeMs]（剔除网络握手、排队与 TTFT 首包等待），避免算慢；
 * 2. 服务端憋大招一口气冲过来（耗时极短或瞬时速率突破物理上限）：自动改用请求总耗时 [ttftMs + generationTimeMs]
 *    （或墙钟 [wallDurationMs]）计算真实吞吐速率，杜绝“0.几秒输出几千、TPS 几万”的失真数值。
 */
internal fun computeEffectiveTps(
    completionTokens: Int,
    generationTimeMs: Long?,
    ttftMs: Long?,
    wallDurationMs: Long?,
): TpsMetrics? {
    if (completionTokens <= 0) return null

    val genMs = generationTimeMs?.takeIf { it > 0L }
    val validTtft = ttftMs?.takeIf { it > 0L }
    val validWall = wallDurationMs?.takeIf { it > 0L }

    if (genMs != null) {
        val streamTps = completionTokens * 1000f / genMs
        val isBurst = (genMs < BURST_MIN_STREAM_MS && completionTokens >= BURST_MIN_TOKENS) ||
            streamTps > MAX_PLAUSIBLE_STREAM_TPS
        if (!isBurst) {
            return TpsMetrics(tps = streamTps, mode = TpsMode.STREAMING)
        }
        val combinedRequestMs = if (validTtft != null) validTtft + genMs else null
        val fallbackMs = maxOf(combinedRequestMs ?: 0L, validWall ?: 0L, genMs)
        val fallbackTps = completionTokens * 1000f / fallbackMs
        if (fallbackMs < 100L && fallbackTps > MAX_PLAUSIBLE_TOTAL_TPS) return null
        return TpsMetrics(
            tps = fallbackTps.coerceAtMost(MAX_PLAUSIBLE_TOTAL_TPS),
            mode = TpsMode.BURST_TOTAL,
        )
    }

    if (validWall != null) {
        val wallTps = completionTokens * 1000f / validWall
        if (validWall < 100L && wallTps > MAX_PLAUSIBLE_TOTAL_TPS) return null
        return TpsMetrics(
            tps = wallTps.coerceAtMost(MAX_PLAUSIBLE_TOTAL_TPS),
            mode = TpsMode.WALL_CLOCK,
        )
    }
    return null
}

data class ConversationTokenUsage(
    val promptTokens: Long,
    val cachedTokens: Long,
    val completionTokens: Long,
    val totalTokens: Long,
    val replyCount: Int,
    val totalSteps: Int,
)

/**
 * 汇总整个会话（含同节点重生成分支）真实产生的累计 Token 消耗。
 */
internal fun computeConversationTokenUsage(nodes: List<MessageNode>): ConversationTokenUsage? {
    var prompt = 0L
    var cached = 0L
    var completion = 0L
    var total = 0L
    var replies = 0
    var steps = 0

    for (node in nodes) {
        for (msg in node.messages) {
            val usage = msg.usage ?: continue
            val msgPrompt = usage.promptTokens.coerceAtLeast(0).toLong()
            val msgCached = usage.cachedTokens.coerceAtLeast(0).toLong()
            val msgCompletion = usage.completionTokens.coerceAtLeast(0).toLong()
            val msgTotal = if (usage.totalTokens > 0) {
                usage.totalTokens.toLong()
            } else {
                msgPrompt + msgCompletion
            }
            if (msgTotal <= 0L && msgPrompt <= 0L && msgCompletion <= 0L) continue

            prompt += msgPrompt
            cached += msgCached
            completion += msgCompletion
            total += msgTotal
            replies += 1
            steps += (msg.stepCount ?: 1).coerceAtLeast(1)
        }
    }

    if (replies == 0) return null
    return ConversationTokenUsage(
        promptTokens = prompt,
        cachedTokens = cached,
        completionTokens = completion,
        totalTokens = total,
        replyCount = replies,
        totalSteps = steps,
    )
}

/**
 * 消息底部精简遥测行：默认只保留最关键的 TPS 与上下文占用（多步附步数），点击展开高密度 Dashboard 面板。
 */
@Composable
fun ChatMessageNerdLine(
    message: UIMessage,
    modifier: Modifier = Modifier,
    conversationUsage: ConversationTokenUsage? = null,
    color: Color = MaterialTheme.colorScheme.secondary.copy(alpha = 0.5f),
) {
    val settings = LocalSettings.current
    val usage = message.usage
    if (!settings.displaySetting.showTokenUsage || usage == null) return

    val stats = remember(message) { message.nerdStats(usage) }
    val resolvedModel = remember(settings.providers, message.modelId) {
        settings.findModelById(message.modelId)
    }
    val contextLength = resolvedModel?.contextLength?.takeIf { it > 0 }
    val archivedModel = remember(settings.archivedModels, message.modelId) {
        settings.findArchivedModel(message.modelId)
    }
    val modelName = remember(resolvedModel, message.modelSnapshot, archivedModel) {
        resolvedModel?.displayName?.takeIf { it.isNotBlank() }
            ?: resolvedModel?.modelId?.takeIf { it.isNotBlank() }
            ?: message.modelSnapshot?.displayName?.takeIf { it.isNotBlank() }
            ?: message.modelSnapshot?.modelId?.takeIf { it.isNotBlank() }
            ?: archivedModel?.displayName?.takeIf { it.isNotBlank() }
            ?: archivedModel?.modelId?.takeIf { it.isNotBlank() }
    }
    var showDetails by rememberSaveable { mutableStateOf(false) }

    ProvideTextStyle(MaterialTheme.typography.labelSmall.copy(color = color)) {
        CompositionLocalProvider(LocalContentColor provides color) {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                itemVerticalAlignment = Alignment.CenterVertically,
                modifier = modifier
                    .clip(RoundedCornerShape(8.dp))
                    .clickable { showDetails = true }
                    .padding(horizontal = 4.dp, vertical = 2.dp),
            ) {
                if (stats.steps > 1) {
                    StatsItem(
                        icon = { StatsIcon(HugeIcons.Repeat, stringResource(R.string.chat_message_usage_step_count)) },
                        content = { Text(text = stringResource(R.string.chat_message_usage_steps, stats.steps)) }
                    )
                }
                stats.tpsMetrics?.let { tps ->
                    StatsItem(
                        icon = { StatsIcon(HugeIcons.Zap, stringResource(R.string.chat_message_usage_speed)) },
                        content = { Text(text = "${tps.tps.toFixed(1)} tok/s") }
                    )
                }
                StatsItem(
                    icon = { StatsIcon(HugeIcons.Layers01, stringResource(R.string.chat_message_usage_context)) },
                    content = {
                        if (stats.isContextUnknown) {
                            Text(text = stringResource(R.string.chat_message_usage_context_short, "--"))
                        } else {
                            Text(text = stringResource(R.string.chat_message_usage_context_short, stats.contextTokens.formatNumber()))
                            val cacheRate = stats.cacheHitRate
                            if (cacheRate != null && stats.lastUsage.cachedTokens > 0) {
                                Text(text = " (${(cacheRate * 100f).toFixed(0)}%)")
                            }
                        }
                    }
                )
            }
        }
    }

    if (showDetails) {
        UsageDashboardSheet(
            stats = stats,
            conversationUsage = conversationUsage,
            modelName = modelName,
            contextLength = contextLength,
            onDismiss = { showDetails = false },
        )
    }
}

@Composable
internal fun rememberSheetScrollGuard(scrollState: ScrollState): NestedScrollConnection = remember(scrollState) {
    createSheetScrollGuard(isScrollable = { scrollState.maxValue > 0 })
}

/**
 * 协调可滚底部弹窗与外层 ModalBottomSheet 的嵌套手势：
 * - onPostScroll 不拦截任何拖动余量：内容滑到顶（scrollState.value == 0）后手指继续下拉，
 *   剩余向下位移无缝透传给 ModalBottomSheet，直接下滑关闭弹窗；
 * - onPostFling 仅在本次惯性滚动确实消费了内部向下滚动（consumed.y > 0）时吸收撞顶余速，
 *   防止“从底部快速甩回顶部”误把弹窗甩关；若本就在顶部或已滑到顶继续下拉后松手（consumed.y == 0），
 *   全部余速透传给 ModalBottomSheet 顺滑关闭。
 */
internal fun createSheetScrollGuard(isScrollable: () -> Boolean): NestedScrollConnection =
    object : NestedScrollConnection {
        override suspend fun onPostFling(
            consumed: Velocity,
            available: Velocity,
        ): Velocity {
            if (!isScrollable()) return Velocity.Zero
            if (consumed.y > 0f && available.y > 0f) {
                return Velocity(0f, available.y)
            }
            return Velocity.Zero
        }
    }

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun UsageDashboardSheet(
    stats: NerdStats,
    conversationUsage: ConversationTokenUsage?,
    modelName: String?,
    contextLength: Int?,
    onDismiss: () -> Unit,
) {
    val colorScheme = MaterialTheme.colorScheme
    val sheetState = rememberBottomSheetState(
        initialValue = SheetValue.Hidden,
        enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded),
    )
    val scrollState = rememberScrollState()
    val scrollGuard = rememberSheetScrollGuard(scrollState)
    val windowHeight = LocalWindowInfo.current.containerDpSize.height
    val maxSheetHeight = (windowHeight * 0.78f).coerceAtLeast(360.dp)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = maxSheetHeight),
        ) {
            // 固定顶栏：位于滚动容器之外，作为原生无冲突拖拽关闭区域
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
                    .padding(bottom = 10.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = stringResource(R.string.chat_message_usage_title),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    if (!modelName.isNullOrBlank()) {
                        DashboardBadge(
                            text = modelName,
                            containerColor = colorScheme.secondaryContainer,
                            contentColor = colorScheme.onSecondaryContainer,
                        )
                    }
                    FinishStatusBadge(truncationKind = stats.truncationKind)
                }
            }

            if (scrollState.value > 0) {
                HorizontalDivider(color = colorScheme.outlineVariant.copy(alpha = 0.45f))
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f, fill = false)
                    .nestedScroll(scrollGuard)
                    .verticalScroll(scrollState)
                    .padding(horizontal = 16.dp)
                    .padding(bottom = 20.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                // 2x2 高密度 KPI 网格卡片（同行等高对齐，副标题开放 2 行防长文本被截断遮挡）
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(IntrinsicSize.Min),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    val tpsText = stats.tpsMetrics?.let { "${it.tps.toFixed(1)} tok/s" } ?: "--"
                    val tpsSubtitle = when (stats.tpsMetrics?.mode) {
                        TpsMode.STREAMING -> stringResource(R.string.chat_message_usage_tps_streaming)
                        TpsMode.BURST_TOTAL -> stringResource(R.string.chat_message_usage_tps_burst)
                        TpsMode.WALL_CLOCK -> stringResource(R.string.chat_message_usage_tps_wall)
                        null -> stringResource(R.string.chat_message_usage_no_data)
                    }
                    DashboardMetricTile(
                        label = stringResource(R.string.chat_message_usage_speed),
                        value = tpsText,
                        subtitle = tpsSubtitle,
                        valueColor = if (stats.tpsMetrics?.mode == TpsMode.BURST_TOTAL) {
                            colorScheme.tertiary
                        } else {
                            colorScheme.onSurface
                        },
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight(),
                    )

                    val ttftText = stats.ttftMs?.let { formatDurationMs(it) } ?: "--"
                    val preMs = stats.preRetrievalMs
                    val totalTimeText = buildList {
                        if (preMs > 0L) {
                            add(stringResource(R.string.chat_message_usage_pre_retrieval_short, formatDurationMs(preMs)))
                        }
                        stats.totalElapsedMs?.let {
                            add(stringResource(R.string.chat_message_usage_total_duration_short, formatDurationMs(it)))
                        }
                    }.joinToString("\n").ifEmpty { stringResource(R.string.chat_message_usage_no_data) }
                    DashboardMetricTile(
                        label = stringResource(R.string.chat_message_usage_ttft),
                        value = ttftText,
                        subtitle = totalTimeText,
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight(),
                    )
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(IntrinsicSize.Min),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    val cacheRate = stats.cacheHitRate
                    val cacheValue = if (cacheRate != null) "${(cacheRate * 100f).toFixed(1)}%" else "--"
                    val cacheSub = if (stats.lastUsage.promptTokens > 0) {
                        "${stats.lastUsage.cachedTokens.formatNumber()} / ${stats.lastUsage.promptTokens.formatNumber()}"
                    } else {
                        stringResource(R.string.chat_message_usage_no_data)
                    }
                    DashboardMetricTile(
                        label = stringResource(R.string.chat_message_usage_cache_rate),
                        value = cacheValue,
                        subtitle = cacheSub,
                        valueColor = if ((cacheRate ?: 0f) >= 0.5f) colorScheme.primary else colorScheme.onSurface,
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight(),
                    )

                    val outputSub = buildList {
                        if (stats.textChars > 0) {
                            add(stringResource(R.string.chat_message_usage_text_chars, stats.textChars.formatNumber()))
                        }
                        if (stats.reasoningChars > 0) {
                            add(stringResource(R.string.chat_message_usage_reasoning_chars, stats.reasoningChars.formatNumber()))
                        }
                    }.joinToString("\n").ifEmpty {
                        stringResource(R.string.chat_message_usage_steps, stats.steps)
                    }
                    val outputValue = if (stats.total.completionTokens >= 100_000) {
                        "${stats.total.completionTokens.formatNumber()} tok"
                    } else {
                        "${stats.total.completionTokens.exact()} tok"
                    }
                    DashboardMetricTile(
                        label = stringResource(R.string.chat_message_usage_output),
                        value = outputValue,
                        subtitle = outputSub,
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight(),
                    )
                }

                // 上下文窗口分布条卡片
                DashboardPanel {
                    val contextTokens = stats.contextTokens
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = stringResource(R.string.chat_message_usage_context),
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Medium,
                        )
                        if (stats.isContextUnknown) {
                            UsageValue(
                                text = "上游未返回",
                                color = colorScheme.onSurfaceVariant,
                            )
                        } else if (contextLength != null) {
                            val fraction = contextTokens.toFloat() / contextLength
                            UsageValue(
                                text = "${contextTokens.formatNumber()} / ${contextLength.formatNumber()} · ${(fraction * 100).toFixed(0)}%",
                                color = if (fraction >= 0.9f) colorScheme.error else colorScheme.onSurfaceVariant,
                            )
                        } else {
                            UsageValue(
                                text = "${contextTokens.exact()} tok",
                                color = colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    if (!stats.isContextUnknown) {
                        ContextUsageBar(lastUsage = stats.lastUsage, contextLength = contextLength)
                    }
                }

                // 耗时拆解卡片（前置向量检索 / 决策精排 / 主模型首字 / 流式生成）
                val embedMs = stats.embeddingTimeMs
                val decisionMs = stats.decisionTimeMs
                val ttftMs = stats.ttftMs
                val genMs = stats.generationTimeMs
                val hasPreRetrieval = (embedMs != null && embedMs > 0L) || (decisionMs != null && decisionMs > 0L)
                val hasTimingBreakdown = hasPreRetrieval || (ttftMs != null && genMs != null && (ttftMs > 0L || genMs > 0L))
                if (hasTimingBreakdown) {
                    DashboardPanel {
                        val sumMs = ((embedMs ?: 0L) + (decisionMs ?: 0L) + (ttftMs ?: 0L) + (genMs ?: 0L)).coerceAtLeast(1L)
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = stringResource(R.string.chat_message_usage_timing_breakdown),
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Medium,
                            )
                            UsageValue(
                                text = formatDurationMs(sumMs),
                                color = colorScheme.onSurfaceVariant,
                            )
                        }
                        val timingSegments = buildList {
                            if (embedMs != null && embedMs > 0L) {
                                add(
                                    UsageSegment(
                                        label = stringResource(R.string.chat_message_usage_vector_recall),
                                        tokens = embedMs.toInt().coerceAtLeast(1),
                                        color = colorScheme.tertiary,
                                        displayValue = "${formatDurationMs(embedMs)} (${(embedMs * 100f / sumMs).toFixed(0)}%)",
                                    )
                                )
                            }
                            if (decisionMs != null && decisionMs > 0L) {
                                add(
                                    UsageSegment(
                                        label = stringResource(R.string.chat_message_usage_decision_rerank),
                                        tokens = decisionMs.toInt().coerceAtLeast(1),
                                        color = Color(0xFFD97706),
                                        displayValue = "${formatDurationMs(decisionMs)} (${(decisionMs * 100f / sumMs).toFixed(0)}%)",
                                    )
                                )
                            }
                            if (ttftMs != null && ttftMs > 0L) {
                                add(
                                    UsageSegment(
                                        label = stringResource(
                                            if (hasPreRetrieval) {
                                                R.string.chat_message_usage_model_ttft_wait
                                            } else {
                                                R.string.chat_message_usage_ttft_wait
                                            }
                                        ),
                                        tokens = ttftMs.toInt().coerceAtLeast(1),
                                        color = colorScheme.secondary,
                                        displayValue = "${formatDurationMs(ttftMs)} (${(ttftMs * 100f / sumMs).toFixed(0)}%)",
                                    )
                                )
                            }
                            if (genMs != null && genMs > 0L) {
                                add(
                                    UsageSegment(
                                        label = stringResource(R.string.chat_message_usage_stream_gen),
                                        tokens = genMs.toInt().coerceAtLeast(1),
                                        color = colorScheme.primary,
                                        displayValue = "${formatDurationMs(genMs)} (${(genMs * 100f / sumMs).toFixed(0)}%)",
                                    )
                                )
                            }
                        }
                        SegmentedProgressBar(
                            segments = timingSegments,
                            capacity = sumMs.toInt(),
                        )
                    }
                }

                // 多步累计消耗（仅多步时显示）
                if (stats.steps > 1) {
                    DashboardPanel {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = stringResource(R.string.chat_message_usage_multistep_summary, stats.steps),
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Medium,
                            )
                            UsageValue(
                                text = "${stats.total.totalTokens.takeIf { it > 0 }?.exact() ?: (stats.total.promptTokens + stats.total.completionTokens).exact()} tok",
                                color = colorScheme.onSurfaceVariant,
                            )
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            CompactStatColumn(
                                label = stringResource(R.string.chat_message_usage_total_input),
                                value = stats.total.promptTokens.toLong().formatCompactOrExact(),
                                modifier = Modifier.weight(1f),
                            )
                            CompactStatColumn(
                                label = stringResource(R.string.chat_message_usage_total_cached),
                                value = stats.total.cachedTokens.toLong().formatCompactOrExact(),
                                modifier = Modifier.weight(1f),
                            )
                            CompactStatColumn(
                                label = stringResource(R.string.chat_message_usage_total_output),
                                value = stats.total.completionTokens.toLong().formatCompactOrExact(),
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                }

                // 本轮工具调用明细（仅调用过工具时显示）
                if (stats.toolCounts.isNotEmpty()) {
                    DashboardPanel {
                        Text(
                            text = stringResource(R.string.chat_message_usage_tools_used, stats.toolCounts.values.sum()),
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Medium,
                        )
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            stats.toolCounts.forEach { (toolName, count) ->
                                val label = if (count > 1) "$toolName ×$count" else toolName
                                DashboardBadge(
                                    text = label,
                                    containerColor = colorScheme.surfaceContainerHighest,
                                    contentColor = colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }

                // 整个会话累计 Token 消耗
                if (conversationUsage != null) {
                    DashboardPanel {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            val title = if (conversationUsage.totalSteps > conversationUsage.replyCount) {
                                stringResource(
                                    R.string.chat_message_usage_conversation_summary_steps,
                                    conversationUsage.replyCount,
                                    conversationUsage.totalSteps,
                                )
                            } else {
                                stringResource(
                                    R.string.chat_message_usage_conversation_summary,
                                    conversationUsage.replyCount,
                                )
                            }
                            Text(
                                text = title,
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Medium,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                            UsageValue(
                                text = "${conversationUsage.totalTokens.formatCompactOrExact()} tok",
                                color = colorScheme.onSurfaceVariant,
                            )
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            CompactStatColumn(
                                label = stringResource(R.string.chat_message_usage_total_input),
                                value = conversationUsage.promptTokens.formatCompactOrExact(),
                                modifier = Modifier.weight(1f),
                            )
                            CompactStatColumn(
                                label = stringResource(R.string.chat_message_usage_total_cached),
                                value = conversationUsage.cachedTokens.formatCompactOrExact(),
                                modifier = Modifier.weight(1f),
                            )
                            CompactStatColumn(
                                label = stringResource(R.string.chat_message_usage_total_output),
                                value = conversationUsage.completionTokens.formatCompactOrExact(),
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DashboardPanel(
    content: @Composable () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            content()
        }
    }
}

@Composable
private fun DashboardMetricTile(
    label: String,
    value: String,
    subtitle: String,
    modifier: Modifier = Modifier,
    valueColor: Color = MaterialTheme.colorScheme.onSurface,
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = modifier,
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = value,
                style = MaterialTheme.typography.titleMedium.copy(
                    fontWeight = FontWeight.SemiBold,
                    fontFeatureSettings = "tnum",
                ),
                color = valueColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                color = MaterialTheme.colorScheme.outline,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun CompactStatColumn(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        UsageValue(text = value)
    }
}

@Composable
private fun DashboardBadge(
    text: String,
    containerColor: Color,
    contentColor: Color,
) {
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = containerColor,
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            color = contentColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
        )
    }
}

@Composable
private fun FinishStatusBadge(truncationKind: MessageTruncationKind) {
    val colorScheme = MaterialTheme.colorScheme
    val (labelRes, isWarn) = when (truncationKind) {
        MessageTruncationKind.NONE -> R.string.chat_message_usage_finish_ok to false
        MessageTruncationKind.LENGTH,
        MessageTruncationKind.INTERRUPTED -> R.string.chat_message_usage_finish_truncated to true
        MessageTruncationKind.SAFETY -> R.string.chat_message_usage_finish_safety to true
        MessageTruncationKind.EMPTY -> R.string.chat_message_usage_finish_empty to true
    }
    DashboardBadge(
        text = stringResource(labelRes),
        containerColor = if (isWarn) colorScheme.errorContainer else colorScheme.primaryContainer.copy(alpha = 0.7f),
        contentColor = if (isWarn) colorScheme.onErrorContainer else colorScheme.onPrimaryContainer,
    )
}

@Composable
private fun UsageValue(text: String, color: Color = Color.Unspecified) {
    Text(
        text = text,
        color = color,
        style = MaterialTheme.typography.bodyMedium.copy(fontFeatureSettings = "tnum"),
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
    )
}

private data class UsageSegment(
    val label: String,
    val tokens: Int,
    val color: Color,
    val displayValue: String = tokens.exact(),
)

@Composable
private fun ContextUsageBar(
    lastUsage: TokenUsage,
    contextLength: Int?,
) {
    val colorScheme = MaterialTheme.colorScheme
    val segments = listOf(
        UsageSegment(stringResource(R.string.chat_message_usage_cached), lastUsage.cachedTokens, colorScheme.primary),
        UsageSegment(
            stringResource(R.string.chat_message_usage_input),
            (lastUsage.promptTokens - lastUsage.cachedTokens).coerceAtLeast(0),
            colorScheme.primary.copy(alpha = 0.45f),
        ),
        UsageSegment(stringResource(R.string.chat_message_usage_output), lastUsage.completionTokens, colorScheme.tertiary),
    ).filter { it.tokens > 0 }
    val contextTokens = lastUsage.promptTokens + lastUsage.completionTokens
    val capacity = maxOf(contextLength ?: 0, contextTokens, 1)
    SegmentedProgressBar(segments = segments, capacity = capacity)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SegmentedProgressBar(
    segments: List<UsageSegment>,
    capacity: Int,
) {
    val colorScheme = MaterialTheme.colorScheme
    val usedTotal = segments.sumOf { it.tokens }
    val safeCapacity = maxOf(capacity, usedTotal, 1)
    val hasFreeSpace = safeCapacity > usedTotal
    val trackColor = colorScheme.surfaceContainerHighest

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(8.dp)
        ) {
            val gap = 2.dp.toPx()
            val radius = CornerRadius(size.height / 2)
            val gaps = if (hasFreeSpace) segments.size else (segments.size - 1).coerceAtLeast(0)
            val available = (size.width - gap * gaps).coerceAtLeast(1f)
            var x = 0f
            segments.forEach { segment ->
                if (x >= size.width) return@forEach
                val width = (segment.tokens.toFloat() / safeCapacity * available).coerceAtLeast(size.height)
                drawRoundRect(
                    color = segment.color,
                    topLeft = Offset(x, 0f),
                    size = Size(width.coerceAtMost(size.width - x), size.height),
                    cornerRadius = radius,
                )
                x += width + gap
            }
            if (hasFreeSpace && x < size.width) {
                drawRoundRect(
                    color = trackColor,
                    topLeft = Offset(x, 0f),
                    size = Size(size.width - x, size.height),
                    cornerRadius = radius,
                )
            }
        }
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            segments.forEach { segment ->
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(6.dp)
                            .background(segment.color, CircleShape)
                    )
                    Text(
                        text = "${segment.label} ${segment.displayValue}",
                        style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                        color = colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

@Composable
private fun StatsIcon(imageVector: ImageVector, contentDescription: String) {
    Icon(
        imageVector = imageVector,
        contentDescription = contentDescription,
        modifier = Modifier.size(12.dp)
    )
}

@Composable
fun StatsItem(
    icon: @Composable () -> Unit,
    content: @Composable () -> Unit
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(1.dp),
    ) {
        icon()
        content()
    }
}

private data class NerdStats(
    val total: TokenUsage,
    val lastUsage: TokenUsage,
    val steps: Int,
    val contextTokens: Int,
    val isContextUnknown: Boolean,
    val cacheHitRate: Float?,
    val embeddingTimeMs: Long?,
    val decisionTimeMs: Long?,
    val generationTimeMs: Long?,
    val ttftMs: Long?,
    val totalElapsedMs: Long?,
    val tpsMetrics: TpsMetrics?,
    val textChars: Int,
    val reasoningChars: Int,
    val toolCounts: Map<String, Int>,
    val finishReason: String?,
    val truncationKind: MessageTruncationKind,
) {
    val preRetrievalMs: Long
        get() = (embeddingTimeMs ?: 0L) + (decisionTimeMs ?: 0L)
}

private fun UIMessage.nerdStats(usage: TokenUsage): NerdStats {
    val last = lastRequestUsage() ?: usage
    val wallDurationMs = finishedAt?.let { doneAt ->
        Duration.between(
            createdAt.toJavaLocalDateTime(),
            doneAt.toJavaLocalDateTime()
        ).toMillis()
    }?.takeIf { it > 0L }
    val embedMs = embeddingTimeMs?.takeIf { it > 0L }
    val decMs = decisionTimeMs?.takeIf { it > 0L }
    val preMs = (embedMs ?: 0L) + (decMs ?: 0L)
    val genMs = generationTimeMs?.takeIf { it > 0L }
    val resolvedTtftMs = ttftMs?.takeIf { it > 0L }
    val totalElapsedMs = when {
        resolvedTtftMs != null && genMs != null -> preMs + resolvedTtftMs + genMs
        wallDurationMs != null -> wallDurationMs
        genMs != null -> preMs + genMs
        preMs > 0L -> preMs
        else -> null
    }
    val tpsMetrics = computeEffectiveTps(
        completionTokens = usage.completionTokens,
        generationTimeMs = genMs,
        ttftMs = resolvedTtftMs,
        wallDurationMs = wallDurationMs,
    )
    val cacheHitRate = if (last.promptTokens > 0) {
        (last.cachedTokens.toFloat() / last.promptTokens).coerceIn(0f, 1f)
    } else {
        null
    }
    val resolvedContextTokens = resolveContextTokens(last)
    val textChars = parts.filterIsInstance<UIMessagePart.Text>().sumOf { it.text.trim().length }
    val reasoningChars = parts.filterIsInstance<UIMessagePart.Reasoning>().sumOf { it.reasoning.trim().length }
    val toolCounts = buildMap<String, Int> {
        parts.filterIsInstance<UIMessagePart.Tool>().forEach { tool ->
            put(tool.toolName, (get(tool.toolName) ?: 0) + 1)
        }
    }
    return NerdStats(
        total = usage,
        lastUsage = last,
        steps = stepCount ?: 1,
        contextTokens = resolvedContextTokens,
        isContextUnknown = isContextUnknown(resolvedContextTokens, textChars, reasoningChars),
        cacheHitRate = cacheHitRate,
        embeddingTimeMs = embedMs,
        decisionTimeMs = decMs,
        generationTimeMs = genMs,
        ttftMs = resolvedTtftMs,
        totalElapsedMs = totalElapsedMs,
        tpsMetrics = tpsMetrics,
        textChars = textChars,
        reasoningChars = reasoningChars,
        toolCounts = toolCounts,
        finishReason = finishReason,
        truncationKind = truncationKind(),
    )
}

internal fun resolveContextTokens(usage: TokenUsage): Int {
    val sum = usage.promptTokens + usage.completionTokens
    return if (sum > 0) sum else usage.totalTokens.coerceAtLeast(0)
}

internal fun isContextUnknown(contextTokens: Int, textChars: Int, reasoningChars: Int = 0): Boolean =
    contextTokens == 0 && (textChars > 0 || reasoningChars > 0)

private fun formatDurationMs(ms: Long): String = when {
    ms < 1000L -> "${ms}ms"
    ms < 60_000L -> "${(ms / 1000f).toFixed(1)}s"
    else -> {
        val totalSec = ms / 1000L
        val m = totalSec / 60L
        val s = totalSec % 60L
        "${m}m ${s}s"
    }
}

private fun Int.exact(): String = NumberFormat.getIntegerInstance().format(this)

private fun Long.exact(): String = NumberFormat.getIntegerInstance().format(this)

internal fun Long.formatCompactOrExact(): String = when {
    this < 1_000_000L -> exact()
    this < 1_000_000_000L -> "${(this / 1_000_000.0).toFixed(2)}M"
    else -> "${(this / 1_000_000_000.0).toFixed(2)}B"
}
