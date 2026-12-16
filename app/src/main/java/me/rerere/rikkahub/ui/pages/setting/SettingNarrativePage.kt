package me.rerere.rikkahub.ui.pages.setting

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LargeFlexibleTopAppBar
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import me.rerere.rikkahub.data.datastore.ChronosSetting
import me.rerere.rikkahub.data.datastore.GlobalTimelineMode
import me.rerere.rikkahub.data.datastore.NarrativePacing
import me.rerere.rikkahub.data.datastore.NarrativePerspective
import me.rerere.rikkahub.ui.components.nav.BackButton
import me.rerere.rikkahub.ui.components.ui.CardGroup
import me.rerere.rikkahub.ui.components.ui.ConnectedChoiceButtons
import me.rerere.rikkahub.ui.components.ui.ConnectedChoiceLabel
import me.rerere.rikkahub.ui.components.ui.switchItem
import me.rerere.rikkahub.ui.theme.CustomColors
import me.rerere.rikkahub.utils.plus
import org.koin.androidx.compose.koinViewModel

/**
 * Chronos · 演绎与叙事规范：
 * 遵循现代强模型 RP 轻规则理念（仅注入 1~2 句硬约束，绝不做酒馆玄学滑块与万字破限），
 * 同时集中管理行内静默时间线时间戳与空回复静默重拉策略。
 */
@Composable
fun SettingNarrativePage(vm: SettingVM = koinViewModel()) {
    val settings by vm.settings.collectAsStateWithLifecycle()
    val chronos = settings.chronosSetting
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()

    fun updateChronos(fn: (ChronosSetting) -> ChronosSetting) {
        vm.updateSettings { latest ->
            latest.copy(chronosSetting = fn(latest.chronosSetting))
        }
    }

    Scaffold(
        topBar = {
            LargeFlexibleTopAppBar(
                title = { Text("演绎与叙事规范") },
                navigationIcon = { BackButton() },
                scrollBehavior = scrollBehavior,
                colors = CustomColors.topBarColors,
            )
        },
        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        containerColor = CustomColors.topBarColors.containerColor,
    ) { contentPadding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = contentPadding + PaddingValues(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            item(key = "narrative_rules") {
                val previewDirective = chronos.buildLightweightNarrativeDirective()
                CardGroup(
                    title = { Text("轻量全局叙事基调（仅 Chronos 剧场生效）") },
                ) {
                    formItem(
                        headlineContent = { Text("默认叙事视角") },
                        supportingContent = { Text("未指定时完全遵循各角色卡自身写法") },
                    ) {
                        ConnectedChoiceButtons(
                            options = NarrativePerspective.entries,
                            selected = chronos.perspective,
                            onSelect = { p -> updateChronos { it.copy(perspective = p) } },
                            modifier = Modifier.fillMaxWidth(),
                        ) { option, selected ->
                            ConnectedChoiceLabel(
                                text = when (option) {
                                    NarrativePerspective.FOLLOW_CHARACTER -> "跟随角色"
                                    NarrativePerspective.SECOND_PERSON -> "第二人称"
                                    NarrativePerspective.THIRD_PERSON -> "第三人称"
                                },
                                selected = selected,
                            )
                        }
                    }
                    formItem(
                        headlineContent = { Text("篇幅与叙事节奏") },
                        supportingContent = { Text("轻量引导回复颗粒度，不强行截断模型发挥") },
                    ) {
                        ConnectedChoiceButtons(
                            options = NarrativePacing.entries,
                            selected = chronos.pacing,
                            onSelect = { p -> updateChronos { it.copy(pacing = p) } },
                            modifier = Modifier.fillMaxWidth(),
                        ) { option, selected ->
                            ConnectedChoiceLabel(
                                text = when (option) {
                                    NarrativePacing.FREE -> "自由发挥"
                                    NarrativePacing.CONCISE_DIALOGUE -> "紧凑对话"
                                    NarrativePacing.IMMERSIVE_NOVEL -> "细腻小说"
                                },
                                selected = selected,
                            )
                        }
                    }
                    switchItem(
                        checked = chronos.preventUserImpersonation,
                        onCheckedChange = { v -> updateChronos { it.copy(preventUserImpersonation = v) } },
                        headlineContent = { Text("禁止代写用户台词与动作") },
                        supportingContent = { Text("约束模型不要替玩家开口说话或越权决定玩家心理反应") },
                    )
                    switchItem(
                        checked = chronos.reduceTranslationese,
                        onCheckedChange = { v -> updateChronos { it.copy(reduceTranslationese = v) } },
                        headlineContent = { Text("抑制翻译腔与 AI 套话") },
                        supportingContent = { Text("鼓励克制自然、有生活颗粒感的现代中文表达") },
                    )
                    formItem(
                        headlineContent = { Text("实际注入预览") },
                        supportingContent = {
                            Text("仅在开启任一项时附带极简一行约束，零冗余、不污染前缀缓存")
                        },
                    ) {
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = MaterialTheme.shapes.large,
                            color = MaterialTheme.colorScheme.surfaceContainer,
                        ) {
                            Text(
                                text = previewDirective ?: "当前全部为「跟随角色 / 自由」默认态，不附加额外全局叙事指令。",
                                modifier = Modifier.padding(12.dp),
                                style = MaterialTheme.typography.bodySmall,
                                color = if (previewDirective != null) {
                                    MaterialTheme.colorScheme.onSurface
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                            )
                        }
                    }
                }
            }

            item(key = "timeline_anchor") {
                val intervalPresets = listOf(15, 30, 60, 180, 360)
                CardGroup(
                    title = { Text("行内静默时间线时间戳") },
                ) {
                    formItem(
                        headlineContent = { Text("时间线注入策略") },
                        supportingContent = {
                            Text("在用户消息头部静默固化不可变时间戳，帮角色感知真实时间流逝且 100% 保前缀缓存")
                        },
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            ConnectedChoiceButtons(
                                options = GlobalTimelineMode.entries,
                                selected = chronos.globalTimelineMode,
                                onSelect = { m -> updateChronos { it.copy(globalTimelineMode = m) } },
                                modifier = Modifier.fillMaxWidth(),
                            ) { mode, selected ->
                                ConnectedChoiceLabel(
                                    text = when (mode) {
                                        GlobalTimelineMode.FOLLOW_CHARACTER -> "跟随角色"
                                        GlobalTimelineMode.EVERY_MESSAGE -> "每条消息"
                                        GlobalTimelineMode.INTERVAL -> "按间隔"
                                        GlobalTimelineMode.DISABLED -> "全局关闭"
                                    },
                                    selected = selected,
                                )
                            }
                            if (chronos.globalTimelineMode == GlobalTimelineMode.INTERVAL) {
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalArrangement = Arrangement.spacedBy(4.dp),
                                ) {
                                    intervalPresets.forEach { mins ->
                                        FilterChip(
                                            selected = chronos.globalTimelineIntervalMinutes == mins,
                                            onClick = {
                                                updateChronos { it.copy(globalTimelineIntervalMinutes = mins) }
                                            },
                                            label = {
                                                Text(if (mins >= 60) "${mins / 60} 小时" else "${mins} 分钟")
                                            },
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            item(key = "empty_response_fallback") {
                val retryOptions = listOf(0, 1, 2, 3)
                CardGroup(
                    title = { Text("异常与空回复兜底") },
                ) {
                    formItem(
                        headlineContent = { Text("空正文自动静默重拉次数") },
                        supportingContent = {
                            Text("遇到策略吞字或只吐思考链无正文时自动换 Key 重拉；全部失败后仍会明牌展示红色报错条")
                        },
                    ) {
                        ConnectedChoiceButtons(
                            options = retryOptions,
                            selected = chronos.emptyResponseMaxRetries.coerceIn(0, 3),
                            onSelect = { count -> updateChronos { it.copy(emptyResponseMaxRetries = count) } },
                            modifier = Modifier.fillMaxWidth(),
                        ) { count, selected ->
                            ConnectedChoiceLabel(
                                text = if (count == 0) "不重试" else "$count 次",
                                selected = selected,
                            )
                        }
                    }
                }
            }
        }
    }
}
