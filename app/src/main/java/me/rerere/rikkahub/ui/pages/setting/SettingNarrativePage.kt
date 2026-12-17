package me.rerere.rikkahub.ui.pages.setting

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LargeFlexibleTopAppBar
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import me.rerere.hugeicons.HugeIcons
import me.rerere.hugeicons.stroke.Cancel01
import me.rerere.rikkahub.R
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
    var customDirectiveDraft by rememberSaveable { mutableStateOf(chronos.customGlobalDirective) }

    LaunchedEffect(chronos.customGlobalDirective) {
        if (chronos.customGlobalDirective != customDirectiveDraft.trim().take(ChronosSetting.MAX_CUSTOM_GLOBAL_DIRECTIVE_LENGTH)) {
            customDirectiveDraft = chronos.customGlobalDirective
        }
    }

    fun updateChronos(fn: (ChronosSetting) -> ChronosSetting) {
        vm.updateSettings { latest ->
            latest.copy(chronosSetting = fn(latest.chronosSetting))
        }
    }

    Scaffold(
        topBar = {
            LargeFlexibleTopAppBar(
                title = { Text(stringResource(R.string.kairos_i18n_nar_page_title)) },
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
                    title = { Text(stringResource(R.string.kairos_i18n_nar_rules_group_title)) },
                ) {
                    formItem(
                        headlineContent = { Text(stringResource(R.string.kairos_i18n_nar_perspective_title)) },
                        supportingContent = { Text(stringResource(R.string.kairos_i18n_nar_perspective_desc)) },
                    ) {
                        ConnectedChoiceButtons(
                            options = NarrativePerspective.entries,
                            selected = chronos.perspective,
                            onSelect = { p -> updateChronos { it.copy(perspective = p) } },
                            modifier = Modifier.fillMaxWidth(),
                        ) { option, selected ->
                            ConnectedChoiceLabel(
                                text = when (option) {
                                    NarrativePerspective.FOLLOW_CHARACTER -> stringResource(R.string.kairos_i18n_nar_follow_character)
                                    NarrativePerspective.SECOND_PERSON -> stringResource(R.string.kairos_i18n_nar_perspective_second)
                                    NarrativePerspective.THIRD_PERSON -> stringResource(R.string.kairos_i18n_nar_perspective_third)
                                },
                                selected = selected,
                            )
                        }
                    }
                    formItem(
                        headlineContent = { Text(stringResource(R.string.kairos_i18n_nar_pacing_title)) },
                        supportingContent = { Text(stringResource(R.string.kairos_i18n_nar_pacing_desc)) },
                    ) {
                        ConnectedChoiceButtons(
                            options = NarrativePacing.entries,
                            selected = chronos.pacing,
                            onSelect = { p -> updateChronos { it.copy(pacing = p) } },
                            modifier = Modifier.fillMaxWidth(),
                        ) { option, selected ->
                            ConnectedChoiceLabel(
                                text = when (option) {
                                    NarrativePacing.FREE -> stringResource(R.string.kairos_i18n_nar_pacing_free)
                                    NarrativePacing.CONCISE_DIALOGUE -> stringResource(R.string.kairos_i18n_nar_pacing_concise)
                                    NarrativePacing.IMMERSIVE_NOVEL -> stringResource(R.string.kairos_i18n_nar_pacing_novel)
                                },
                                selected = selected,
                            )
                        }
                    }
                    switchItem(
                        checked = chronos.preventUserImpersonation,
                        onCheckedChange = { v -> updateChronos { it.copy(preventUserImpersonation = v) } },
                        headlineContent = { Text(stringResource(R.string.kairos_i18n_nar_no_impersonation_title)) },
                        supportingContent = { Text(stringResource(R.string.kairos_i18n_nar_no_impersonation_desc)) },
                    )
                    switchItem(
                        checked = chronos.reduceTranslationese,
                        onCheckedChange = { v -> updateChronos { it.copy(reduceTranslationese = v) } },
                        headlineContent = { Text(stringResource(R.string.kairos_i18n_nar_reduce_translationese_title)) },
                        supportingContent = { Text(stringResource(R.string.kairos_i18n_nar_reduce_translationese_desc)) },
                    )
                    formItem(
                        headlineContent = { Text(stringResource(R.string.kairos_opt_p1_nar_custom_directive_title)) },
                        supportingContent = { Text(stringResource(R.string.kairos_opt_p1_nar_custom_directive_desc)) },
                    ) {
                        OutlinedTextField(
                            value = customDirectiveDraft,
                            onValueChange = { input ->
                                val clipped = input.take(ChronosSetting.MAX_CUSTOM_GLOBAL_DIRECTIVE_LENGTH)
                                customDirectiveDraft = clipped
                                updateChronos { it.copy(customGlobalDirective = clipped) }
                            },
                            modifier = Modifier.fillMaxWidth(),
                            minLines = 2,
                            maxLines = 3,
                            placeholder = {
                                Text(stringResource(R.string.kairos_opt_p1_nar_custom_directive_placeholder))
                            },
                            trailingIcon = if (customDirectiveDraft.isNotEmpty()) {
                                {
                                    IconButton(
                                        onClick = {
                                            customDirectiveDraft = ""
                                            updateChronos { it.copy(customGlobalDirective = "") }
                                        },
                                    ) {
                                        Icon(
                                            imageVector = HugeIcons.Cancel01,
                                            contentDescription = stringResource(R.string.kairos_opt_p1_nar_custom_directive_clear),
                                        )
                                    }
                                }
                            } else {
                                null
                            },
                            supportingText = {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.End,
                                ) {
                                    Text(
                                        text = stringResource(
                                            R.string.kairos_opt_p1_nar_custom_directive_counter,
                                            customDirectiveDraft.length,
                                            ChronosSetting.MAX_CUSTOM_GLOBAL_DIRECTIVE_LENGTH,
                                        ),
                                        style = MaterialTheme.typography.labelSmall,
                                    )
                                }
                            },
                        )
                    }
                    formItem(
                        headlineContent = { Text(stringResource(R.string.kairos_i18n_nar_preview_title)) },
                        supportingContent = {
                            Text(stringResource(R.string.kairos_i18n_nar_preview_desc))
                        },
                    ) {
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = MaterialTheme.shapes.large,
                            color = MaterialTheme.colorScheme.surfaceContainer,
                        ) {
                            Text(
                                text = previewDirective ?: stringResource(R.string.kairos_i18n_nar_preview_empty),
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
                    title = { Text(stringResource(R.string.kairos_i18n_nar_timeline_group_title)) },
                ) {
                    formItem(
                        headlineContent = { Text(stringResource(R.string.kairos_i18n_nar_timeline_policy_title)) },
                        supportingContent = {
                            Text(stringResource(R.string.kairos_i18n_nar_timeline_policy_desc))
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
                                        GlobalTimelineMode.FOLLOW_CHARACTER -> stringResource(R.string.kairos_i18n_nar_follow_character)
                                        GlobalTimelineMode.EVERY_MESSAGE -> stringResource(R.string.kairos_i18n_nar_timeline_every_message)
                                        GlobalTimelineMode.INTERVAL -> stringResource(R.string.kairos_i18n_nar_timeline_interval)
                                        GlobalTimelineMode.DISABLED -> stringResource(R.string.kairos_i18n_nar_timeline_disabled)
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
                                                Text(
                                                    if (mins >= 60) {
                                                        stringResource(R.string.kairos_i18n_nar_interval_hours, mins / 60)
                                                    } else {
                                                        stringResource(R.string.kairos_i18n_nar_interval_minutes, mins)
                                                    }
                                                )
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
                    title = { Text(stringResource(R.string.kairos_i18n_nar_empty_fallback_group_title)) },
                ) {
                    formItem(
                        headlineContent = { Text(stringResource(R.string.kairos_i18n_nar_empty_retry_title)) },
                        supportingContent = {
                            Text(stringResource(R.string.kairos_i18n_nar_empty_retry_desc))
                        },
                    ) {
                        ConnectedChoiceButtons(
                            options = retryOptions,
                            selected = chronos.emptyResponseMaxRetries.coerceIn(0, 3),
                            onSelect = { count -> updateChronos { it.copy(emptyResponseMaxRetries = count) } },
                            modifier = Modifier.fillMaxWidth(),
                        ) { count, selected ->
                            ConnectedChoiceLabel(
                                text = if (count == 0) {
                                    stringResource(R.string.kairos_i18n_nar_retry_none)
                                } else {
                                    stringResource(R.string.kairos_i18n_nar_retry_times, count)
                                },
                                selected = selected,
                            )
                        }
                    }
                }
            }
        }
    }
}
