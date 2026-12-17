package me.rerere.rikkahub.ui.pages.setting

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.Icon
import androidx.compose.material3.LargeFlexibleTopAppBar
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import me.rerere.hugeicons.HugeIcons
import me.rerere.hugeicons.stroke.ArrowRight01
import me.rerere.hugeicons.stroke.Zap
import me.rerere.rikkahub.DEFAULT_IM_MODE
import me.rerere.rikkahub.IM_MODE_PREFERENCE
import me.rerere.rikkahub.R
import me.rerere.rikkahub.Screen
import me.rerere.rikkahub.data.datastore.ChatScrollMode
import me.rerere.rikkahub.data.datastore.DisplaySetting
import me.rerere.rikkahub.ui.components.nav.BackButton
import me.rerere.rikkahub.ui.components.ui.CardGroup
import me.rerere.rikkahub.ui.components.ui.CardGroupIcon
import me.rerere.rikkahub.ui.components.ui.CardGroupValue
import me.rerere.rikkahub.ui.components.ui.ConnectedChoiceButtons
import me.rerere.rikkahub.ui.components.ui.ConnectedChoiceLabel
import me.rerere.rikkahub.ui.components.ui.switchItem
import me.rerere.rikkahub.ui.context.LocalNavController
import me.rerere.rikkahub.ui.hooks.rememberSharedPreferenceBoolean
import me.rerere.rikkahub.ui.theme.CustomColors
import me.rerere.rikkahub.utils.plus
import org.koin.androidx.compose.koinViewModel
import kotlin.math.roundToInt

/**
 * 交互与快捷短语：
 * 集中管理操作模式、发送行为、滚动与导航手势、粘贴与媒体输入、音量键翻页、触觉反馈与快捷短语管理。
 * （背景模糊/毛玻璃已归位至「外观与主题」。）
 */
@Composable
fun SettingPreferencesGeneralPage(vm: SettingVM = koinViewModel()) {
    val settings by vm.settings.collectAsStateWithLifecycle()
    var displaySetting by remember(settings) { mutableStateOf(settings.displaySetting) }
    val navController = LocalNavController.current

    fun updateDisplaySetting(transform: (DisplaySetting) -> DisplaySetting) {
        displaySetting = transform(displaySetting)
        vm.updateSettings { it.copy(displaySetting = transform(it.displaySetting)) }
    }

    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()

    Scaffold(
        topBar = {
            LargeFlexibleTopAppBar(
                title = { Text(stringResource(R.string.kairos_i18n_gen_title)) },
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
            item(key = "quick_messages") {
                CardGroup(
                    title = { Text(stringResource(R.string.kairos_i18n_gen_section_quick_input)) },
                ) {
                    item(
                        onClick = { navController.navigate(Screen.QuickMessages) },
                        leadingContent = {
                            CardGroupIcon(
                                HugeIcons.Zap,
                                containerColor = MaterialTheme.colorScheme.primaryContainer,
                                contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                            )
                        },
                        headlineContent = { Text(stringResource(R.string.assistant_page_quick_messages)) },
                        supportingContent = {
                            val count = settings.quickMessages.size
                            Text(
                                if (count > 0) {
                                    stringResource(R.string.kairos_i18n_gen_quick_messages_count, count)
                                } else {
                                    stringResource(R.string.extensions_page_quick_messages_desc)
                                }
                            )
                        },
                        trailingContent = { Icon(HugeIcons.ArrowRight01, contentDescription = null) },
                    )
                }
            }

            item(key = "launch_and_send") {
                var createNewConversationOnStart by rememberSharedPreferenceBoolean(
                    "create_new_conversation_on_start",
                    true,
                )
                var imMode by rememberSharedPreferenceBoolean(IM_MODE_PREFERENCE, DEFAULT_IM_MODE)
                CardGroup(
                    title = { Text(stringResource(R.string.kairos_i18n_gen_section_launch_send)) },
                ) {
                    switchItem(
                        checked = imMode,
                        onCheckedChange = {
                            imMode = it
                            navController.applyImMode(it)
                        },
                        supportingContent = { Text(stringResource(R.string.setting_page_im_mode_desc)) },
                        headlineContent = { Text(stringResource(R.string.setting_page_im_mode)) },
                    )
                    switchItem(
                        checked = createNewConversationOnStart,
                        onCheckedChange = { createNewConversationOnStart = it },
                        supportingContent = { Text(stringResource(R.string.setting_display_page_create_new_conversation_on_start_desc)) },
                        headlineContent = { Text(stringResource(R.string.setting_display_page_create_new_conversation_on_start_title)) },
                    )
                    switchItem(
                        checked = displaySetting.sendOnEnter,
                        onCheckedChange = { checked -> updateDisplaySetting { it.copy(sendOnEnter = checked) } },
                        supportingContent = { Text(stringResource(R.string.setting_display_page_send_on_enter_desc)) },
                        headlineContent = { Text(stringResource(R.string.setting_display_page_send_on_enter_title)) },
                    )
                }
            }

            item(key = "scroll_and_navigation") {
                CardGroup(
                    title = { Text(stringResource(R.string.kairos_i18n_gen_section_scroll_nav)) },
                ) {
                    switchItem(
                        checked = displaySetting.showMessageJumper,
                        onCheckedChange = { checked -> updateDisplaySetting { it.copy(showMessageJumper = checked) } },
                        supportingContent = { Text(stringResource(R.string.setting_display_page_show_message_jumper_desc)) },
                        headlineContent = { Text(stringResource(R.string.setting_display_page_show_message_jumper_title)) },
                    )
                    if (displaySetting.showMessageJumper) {
                        switchItem(
                            checked = displaySetting.messageJumperOnLeft,
                            onCheckedChange = { checked -> updateDisplaySetting { it.copy(messageJumperOnLeft = checked) } },
                            supportingContent = { Text(stringResource(R.string.setting_display_page_message_jumper_position_desc)) },
                            headlineContent = { Text(stringResource(R.string.setting_display_page_message_jumper_position_title)) },
                        )
                    }
                    formItem(
                        headlineContent = { Text(stringResource(R.string.setting_display_page_chat_scroll_mode_title)) },
                        supportingContent = { Text(stringResource(R.string.setting_display_page_chat_scroll_mode_desc)) },
                    ) {
                        ConnectedChoiceButtons(
                            options = ChatScrollMode.entries,
                            selected = displaySetting.chatScrollMode,
                            onSelect = { mode -> updateDisplaySetting { it.copy(chatScrollMode = mode) } },
                        ) { mode, selected ->
                            ConnectedChoiceLabel(
                                text = when (mode) {
                                    ChatScrollMode.PIN_MESSAGE -> stringResource(R.string.setting_display_page_chat_scroll_mode_pin)
                                    ChatScrollMode.FOLLOW_REPLY -> stringResource(R.string.setting_display_page_chat_scroll_mode_follow)
                                },
                                selected = selected,
                            )
                        }
                    }
                    switchItem(
                        checked = displaySetting.swipeToConversationMap,
                        onCheckedChange = { checked -> updateDisplaySetting { it.copy(swipeToConversationMap = checked) } },
                        supportingContent = { Text(stringResource(R.string.setting_display_page_swipe_to_conversation_map_desc)) },
                        headlineContent = { Text(stringResource(R.string.setting_display_page_swipe_to_conversation_map_title)) },
                    )
                }
            }

            item(key = "input_and_media") {
                var pendingPasteThreshold by remember(displaySetting.pasteLongTextThreshold) {
                    mutableIntStateOf(displaySetting.pasteLongTextThreshold.coerceIn(100, 10000))
                }
                CardGroup(
                    title = { Text(stringResource(R.string.kairos_i18n_gen_section_paste_media)) },
                ) {
                    switchItem(
                        checked = displaySetting.skipCropImage,
                        onCheckedChange = { checked -> updateDisplaySetting { it.copy(skipCropImage = checked) } },
                        supportingContent = { Text(stringResource(R.string.setting_display_page_skip_crop_image_desc)) },
                        headlineContent = { Text(stringResource(R.string.setting_display_page_skip_crop_image_title)) },
                    )
                    switchItem(
                        checked = displaySetting.pasteLongTextAsFile,
                        onCheckedChange = { checked -> updateDisplaySetting { it.copy(pasteLongTextAsFile = checked) } },
                        supportingContent = { Text(stringResource(R.string.setting_display_page_paste_long_text_as_file_desc)) },
                        headlineContent = { Text(stringResource(R.string.setting_display_page_paste_long_text_as_file_title)) },
                    )
                    if (displaySetting.pasteLongTextAsFile) {
                        formItem(
                            headlineContent = { Text(stringResource(R.string.setting_display_page_paste_long_text_threshold_title)) },
                            trailingContent = { CardGroupValue("$pendingPasteThreshold") },
                        ) {
                            Slider(
                                value = pendingPasteThreshold.toFloat(),
                                onValueChange = { raw ->
                                    pendingPasteThreshold = raw.roundToInt().coerceIn(100, 10000)
                                },
                                onValueChangeFinished = {
                                    updateDisplaySetting { it.copy(pasteLongTextThreshold = pendingPasteThreshold) }
                                },
                                valueRange = 100f..10000f,
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                    }
                }
            }

            item(key = "hardware_and_haptics") {
                CardGroup(
                    title = { Text(stringResource(R.string.kairos_i18n_gen_section_hardware_haptics)) },
                ) {
                    switchItem(
                        checked = displaySetting.enableMessageGenerationHapticEffect,
                        onCheckedChange = { checked ->
                            updateDisplaySetting { it.copy(enableMessageGenerationHapticEffect = checked) }
                        },
                        supportingContent = { Text(stringResource(R.string.setting_display_page_enable_message_generation_haptic_effect_desc)) },
                        headlineContent = { Text(stringResource(R.string.setting_display_page_enable_message_generation_haptic_effect_title)) },
                    )
                    switchItem(
                        checked = displaySetting.enableVolumeKeyScroll,
                        onCheckedChange = { checked -> updateDisplaySetting { it.copy(enableVolumeKeyScroll = checked) } },
                        supportingContent = { Text(stringResource(R.string.setting_display_page_volume_key_scroll_desc)) },
                        headlineContent = { Text(stringResource(R.string.setting_display_page_volume_key_scroll_title)) },
                    )
                    if (displaySetting.enableVolumeKeyScroll) {
                        formItem(
                            headlineContent = { Text(stringResource(R.string.setting_display_page_volume_key_scroll_ratio)) },
                            trailingContent = {
                                CardGroupValue("${(displaySetting.volumeKeyScrollRatio.coerceIn(0.25f, 1.0f) * 100).roundToInt()}%")
                            },
                        ) {
                            Slider(
                                value = displaySetting.volumeKeyScrollRatio.coerceIn(0.25f, 1.0f),
                                onValueChange = { raw ->
                                    val snapped = ((raw * 4f).roundToInt() / 4f).coerceIn(0.25f, 1.0f)
                                    updateDisplaySetting { it.copy(volumeKeyScrollRatio = snapped) }
                                },
                                valueRange = 0.25f..1.0f,
                                steps = 2,
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                    }
                }
            }
        }
    }
}
