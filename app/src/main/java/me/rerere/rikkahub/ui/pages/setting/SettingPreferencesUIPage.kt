package me.rerere.rikkahub.ui.pages.setting

import android.content.Context
import android.graphics.Typeface
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LargeFlexibleTopAppBar
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import me.rerere.ui.toast.ToastType
import java.io.File
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import me.rerere.hugeicons.HugeIcons
import me.rerere.hugeicons.stroke.ArrowRight01
import me.rerere.hugeicons.stroke.Delete02
import me.rerere.hugeicons.stroke.FileImport
import me.rerere.hugeicons.stroke.Refresh01
import me.rerere.rikkahub.R
import me.rerere.rikkahub.data.datastore.ChainOfThoughtStyle
import me.rerere.rikkahub.data.datastore.ChatFontFamily
import me.rerere.rikkahub.data.datastore.DisplaySetting
import me.rerere.rikkahub.data.files.FileFolders
import me.rerere.rikkahub.data.files.FileUtils
import me.rerere.rikkahub.ui.components.message.MessageActionsEditorSheet
import me.rerere.rikkahub.ui.components.nav.BackButton
import me.rerere.rikkahub.ui.components.richtext.MarkdownBlock
import me.rerere.rikkahub.ui.components.ui.CardGroup
import me.rerere.rikkahub.ui.components.ui.CardGroupValue
import me.rerere.rikkahub.ui.components.ui.ConnectedChoiceButtons
import me.rerere.rikkahub.ui.components.ui.ConnectedChoiceLabel
import me.rerere.rikkahub.ui.components.ui.switchItem
import me.rerere.rikkahub.ui.context.LocalSettings
import me.rerere.rikkahub.ui.context.LocalToaster
import me.rerere.rikkahub.ui.theme.CustomColors
import me.rerere.rikkahub.ui.theme.rememberChatFontFamily
import me.rerere.rikkahub.utils.plus
import org.koin.androidx.compose.koinViewModel

@Composable
fun SettingPreferencesUIPage(vm: SettingVM = koinViewModel()) {
    val settings by vm.settings.collectAsStateWithLifecycle()
    var displaySetting by remember(settings) { mutableStateOf(settings.displaySetting) }
    val context = LocalContext.current
    val toaster = LocalToaster.current
    val scope = rememberCoroutineScope()
    val chatFontFamily = rememberChatFontFamily(displaySetting)
    var showActionsEditor by remember { mutableStateOf(false) }

    fun updateDisplaySetting(transform: (DisplaySetting) -> DisplaySetting) {
        displaySetting = transform(displaySetting)
        vm.updateSettings { it.copy(displaySetting = transform(it.displaySetting)) }
    }

    val importSuccessMsg = stringResource(R.string.setting_display_page_custom_font_import_success)
    val importFailedMsg = stringResource(R.string.setting_display_page_custom_font_import_failed)
    val resetSuccessMsg = stringResource(R.string.kairos_opt_p2_typography_reset_toast)
    val activeTypographyPreset = remember(displaySetting) {
        TypographyPreset.match(displaySetting)
    }
    val fontPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        uri ?: return@rememberLauncherForActivityResult
        scope.launch {
            runCatching {
                withContext(Dispatchers.IO) {
                    importCustomChatFontInternal(context, uri)
                }
            }.onSuccess { importedFont ->
                updateDisplaySetting {
                    it.copy(
                        chatFontFamily = ChatFontFamily.CUSTOM,
                        chatCustomFontPath = importedFont.relativePath,
                        chatCustomFontName = importedFont.displayName,
                    )
                }
                toaster.show(importSuccessMsg, type = ToastType.Success)
            }.onFailure { error ->
                toaster.show(importFailedMsg.format(error.message.orEmpty()), type = ToastType.Error)
            }
        }
    }

    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()

    Scaffold(
        topBar = {
            LargeFlexibleTopAppBar(
                title = {
                    Text(stringResource(R.string.kairos_i18n_ui_title))
                },
                navigationIcon = {
                    BackButton()
                },
                scrollBehavior = scrollBehavior,
                colors = CustomColors.topBarColors
            )
        },
        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        containerColor = CustomColors.topBarColors.containerColor
    ) { contentPadding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = contentPadding + PaddingValues(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            item(key = "typography_presets") {
                CardGroup(
                    title = { Text(stringResource(R.string.kairos_opt_p2_typography_preset_section)) },
                ) {
                    formItem(
                        headlineContent = { Text(stringResource(R.string.kairos_opt_p2_typography_preset_title)) },
                        supportingContent = { Text(stringResource(R.string.kairos_opt_p2_typography_preset_desc)) },
                        trailingContent = {
                            TextButton(
                                onClick = {
                                    updateDisplaySetting { current -> current.resetTypographyDefaults() }
                                    toaster.show(resetSuccessMsg, type = ToastType.Success)
                                },
                            ) {
                                Icon(
                                    imageVector = HugeIcons.Refresh01,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp),
                                )
                                Spacer(Modifier.width(4.dp))
                                Text(stringResource(R.string.kairos_opt_p2_typography_preset_reset))
                            }
                        },
                    ) {
                        ConnectedChoiceButtons<TypographyPreset?>(
                            options = TypographyPreset.entries,
                            selected = activeTypographyPreset,
                            onSelect = { preset ->
                                preset?.let { target ->
                                    updateDisplaySetting { current -> target.applyTo(current) }
                                }
                            },
                        ) { preset, selected ->
                            ConnectedChoiceLabel(
                                text = when (preset) {
                                    TypographyPreset.STANDARD -> stringResource(R.string.kairos_opt_p2_typography_preset_standard)
                                    TypographyPreset.NOVEL -> stringResource(R.string.kairos_opt_p2_typography_preset_novel)
                                    TypographyPreset.CHAT_BUBBLE -> stringResource(R.string.kairos_opt_p2_typography_preset_bubble)
                                    null -> ""
                                },
                                selected = selected,
                            )
                        }
                    }
                }
            }

            item {
                CardGroup(
                    title = { Text(stringResource(R.string.setting_page_message_display_settings)) },
                ) {
                    switchItem(
                        checked = displaySetting.showUserAvatar,
                        onCheckedChange = { checked -> updateDisplaySetting { it.copy(showUserAvatar = checked) } },
                        supportingContent = { Text(stringResource(R.string.setting_display_page_show_user_avatar_desc)) },
                        headlineContent = { Text(stringResource(R.string.setting_display_page_show_user_avatar_title)) },
                    )
                    switchItem(
                        checked = displaySetting.showAssistantBubble,
                        onCheckedChange = { checked -> updateDisplaySetting { it.copy(showAssistantBubble = checked) } },
                        supportingContent = { Text(stringResource(R.string.setting_display_page_show_assistant_bubble_desc)) },
                        headlineContent = { Text(stringResource(R.string.setting_display_page_show_assistant_bubble_title)) },
                    )
                    if (displaySetting.showAssistantBubble) {
                        switchItem(
                            checked = displaySetting.splitAssistantBubbleByParagraph,
                            onCheckedChange = { checked ->
                                updateDisplaySetting { it.copy(splitAssistantBubbleByParagraph = checked) }
                            },
                            supportingContent = { Text(stringResource(R.string.setting_display_page_split_assistant_bubble_desc)) },
                            headlineContent = { Text(stringResource(R.string.setting_display_page_split_assistant_bubble_title)) },
                        )
                    }
                    formItem(
                        headlineContent = { Text(stringResource(R.string.setting_display_page_bubble_opacity_title)) },
                        trailingContent = {
                            CardGroupValue("${(displaySetting.bubbleOpacity.coerceIn(0.1f, 1.0f) * 100).roundToInt()}%")
                        },
                    ) {
                        Slider(
                            value = displaySetting.bubbleOpacity.coerceIn(0.1f, 1.0f),
                            onValueChange = { raw ->
                                val snapped = ((raw * 10f).roundToInt() / 10f).coerceIn(0.1f, 1.0f)
                                updateDisplaySetting { it.copy(bubbleOpacity = snapped) }
                            },
                            valueRange = 0.1f..1.0f,
                            steps = 8,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
            }

            item {
                CardGroup(
                    title = { Text(stringResource(R.string.kairos_i18n_ui_section_metadata)) },
                ) {
                    switchItem(
                        checked = displaySetting.showModelIcon,
                        onCheckedChange = { checked -> updateDisplaySetting { it.copy(showModelIcon = checked) } },
                        supportingContent = { Text(stringResource(R.string.setting_display_page_chat_list_model_icon_desc)) },
                        headlineContent = { Text(stringResource(R.string.setting_display_page_chat_list_model_icon_title)) },
                    )
                    switchItem(
                        checked = displaySetting.showModelName,
                        onCheckedChange = { checked -> updateDisplaySetting { it.copy(showModelName = checked) } },
                        supportingContent = { Text(stringResource(R.string.setting_display_page_show_model_name_desc)) },
                        headlineContent = { Text(stringResource(R.string.setting_display_page_show_model_name_title)) },
                    )
                    switchItem(
                        checked = displaySetting.showDateTimeInMessage,
                        onCheckedChange = { checked -> updateDisplaySetting { it.copy(showDateTimeInMessage = checked) } },
                        supportingContent = { Text(stringResource(R.string.setting_display_page_show_datetime_in_message_desc)) },
                        headlineContent = { Text(stringResource(R.string.setting_display_page_show_datetime_in_message_title)) },
                    )
                    switchItem(
                        checked = displaySetting.showTokenUsage,
                        onCheckedChange = { checked -> updateDisplaySetting { it.copy(showTokenUsage = checked) } },
                        supportingContent = { Text(stringResource(R.string.setting_display_page_show_token_usage_desc)) },
                        headlineContent = { Text(stringResource(R.string.setting_display_page_show_token_usage_title)) },
                    )
                }
            }

            item {
                CardGroup(
                    title = { Text(stringResource(R.string.kairos_i18n_ui_section_rp_actions)) },
                ) {
                    switchItem(
                        checked = displaySetting.showThinkingContent,
                        onCheckedChange = { checked -> updateDisplaySetting { it.copy(showThinkingContent = checked) } },
                        supportingContent = { Text(stringResource(R.string.setting_display_page_show_thinking_content_desc)) },
                        headlineContent = { Text(stringResource(R.string.setting_display_page_show_thinking_content_title)) },
                    )
                    switchItem(
                        checked = displaySetting.autoCloseThinking,
                        onCheckedChange = { checked -> updateDisplaySetting { it.copy(autoCloseThinking = checked) } },
                        supportingContent = { Text(stringResource(R.string.setting_display_page_auto_collapse_thinking_desc)) },
                        headlineContent = { Text(stringResource(R.string.setting_display_page_auto_collapse_thinking_title)) },
                    )
                    formItem(
                        headlineContent = { Text(stringResource(R.string.setting_display_page_chain_of_thought_style_title)) },
                    ) {
                        ConnectedChoiceButtons(
                            options = ChainOfThoughtStyle.entries,
                            selected = displaySetting.chainOfThoughtStyle,
                            onSelect = { style -> updateDisplaySetting { it.copy(chainOfThoughtStyle = style) } },
                        ) { style, selected ->
                            ConnectedChoiceLabel(
                                text = when (style) {
                                    ChainOfThoughtStyle.CARD -> stringResource(R.string.setting_display_page_chain_of_thought_style_card)
                                    ChainOfThoughtStyle.TEXT -> stringResource(R.string.setting_display_page_chain_of_thought_style_text)
                                },
                                selected = selected,
                            )
                        }
                    }
                    switchItem(
                        checked = displaySetting.enableLatexRendering,
                        onCheckedChange = { checked -> updateDisplaySetting { it.copy(enableLatexRendering = checked) } },
                        supportingContent = { Text(stringResource(R.string.setting_display_page_enable_latex_rendering_desc)) },
                        headlineContent = { Text(stringResource(R.string.setting_display_page_enable_latex_rendering_title)) },
                    )
                    switchItem(
                        checked = displaySetting.enableQuoteHighlight,
                        onCheckedChange = { checked -> updateDisplaySetting { it.copy(enableQuoteHighlight = checked) } },
                        supportingContent = { Text(stringResource(R.string.setting_display_page_enable_quote_highlight_desc)) },
                        headlineContent = { Text(stringResource(R.string.setting_display_page_enable_quote_highlight_title)) },
                    )
                    if (displaySetting.enableQuoteHighlight) {
                        val isQuoteHexError = !isValidHexColorInput(displaySetting.quoteColorHex)
                        formItem(
                            headlineContent = { Text(stringResource(R.string.setting_display_page_quote_color)) },
                            supportingContent = { Text(stringResource(R.string.setting_display_page_rp_colors_desc)) },
                        ) {
                            Column(
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                OutlinedTextField(
                                    value = displaySetting.quoteColorHex,
                                    onValueChange = { raw -> updateDisplaySetting { it.copy(quoteColorHex = raw.take(9)) } },
                                    label = { Text(stringResource(R.string.setting_display_page_quote_color)) },
                                    placeholder = { Text("#E18A24") },
                                    singleLine = true,
                                    isError = isQuoteHexError,
                                    supportingText = if (isQuoteHexError) {
                                        { Text(stringResource(R.string.kairos_i18n_ui_quote_hex_error)) }
                                    } else {
                                        null
                                    },
                                    modifier = Modifier.fillMaxWidth(),
                                )
                                val presets = remember {
                                    listOf(
                                        "#E18A24" to Color(0xFFE18A24),
                                        "#D97757" to Color(0xFFD97757),
                                        "#4F8A8B" to Color(0xFF4F8A8B),
                                        "#9B6B9E" to Color(0xFF9B6B9E),
                                    )
                                }
                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    presets.forEach { (hex, color) ->
                                        val selected = displaySetting.quoteColorHex.equals(hex, ignoreCase = true)
                                        Box(
                                            modifier = Modifier
                                                .size(26.dp)
                                                .clip(CircleShape)
                                                .background(color)
                                                .border(
                                                    width = if (selected) 2.dp else 1.dp,
                                                    color = if (selected) {
                                                        MaterialTheme.colorScheme.primary
                                                    } else {
                                                        MaterialTheme.colorScheme.outlineVariant
                                                    },
                                                    shape = CircleShape,
                                                )
                                                .clickable {
                                                    updateDisplaySetting { it.copy(quoteColorHex = hex) }
                                                },
                                        )
                                    }
                                    if (displaySetting.quoteColorHex.isNotBlank()) {
                                        TextButton(
                                            onClick = { updateDisplaySetting { it.copy(quoteColorHex = "") } },
                                        ) {
                                            Text(stringResource(R.string.kairos_i18n_ui_reset_default))
                                        }
                                    }
                                }
                            }
                        }
                    }
                    switchItem(
                        checked = displaySetting.enableBracketButton,
                        onCheckedChange = { checked -> updateDisplaySetting { it.copy(enableBracketButton = checked) } },
                        supportingContent = { Text(stringResource(R.string.setting_display_page_bracket_button_desc)) },
                        headlineContent = { Text(stringResource(R.string.setting_display_page_bracket_button_title)) },
                    )
                    if (displaySetting.enableBracketButton) {
                        val bracketPresets = listOf("（）", "()", "【】", "[]", "“”", "**", "「」")
                        formItem(
                            headlineContent = { Text(stringResource(R.string.setting_display_page_bracket_symbol_title)) },
                        ) {
                            Column(
                                modifier = Modifier.fillMaxWidth(),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                FlowRow(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalArrangement = Arrangement.spacedBy(4.dp),
                                ) {
                                    bracketPresets.forEach { preset ->
                                        FilterChip(
                                            selected = displaySetting.bracketButtonSymbol == preset,
                                            onClick = {
                                                updateDisplaySetting { it.copy(bracketButtonSymbol = preset) }
                                            },
                                            label = { Text(preset) },
                                        )
                                    }
                                }
                                OutlinedTextField(
                                    value = displaySetting.bracketButtonSymbol,
                                    onValueChange = { raw -> updateDisplaySetting { it.copy(bracketButtonSymbol = raw.take(8)) } },
                                    singleLine = true,
                                    modifier = Modifier.fillMaxWidth(),
                                )
                            }
                        }
                    }
                    item(
                        onClick = { showActionsEditor = true },
                        headlineContent = { Text(stringResource(R.string.kairos_i18n_ui_custom_actions_title)) },
                        supportingContent = {
                            val normalized = displaySetting.messageActionsConfig.normalized()
                            Text(
                                stringResource(
                                    R.string.kairos_i18n_ui_custom_actions_summary,
                                    normalized.quickActions.size,
                                    normalized.menuActions.size,
                                )
                            )
                        },
                        trailingContent = { Icon(HugeIcons.ArrowRight01, contentDescription = null) },
                    )
                }
            }

            item {
                CardGroup(
                    title = { Text(stringResource(R.string.kairos_i18n_ui_section_typography)) },
                ) {
                    formItem(
                        headlineContent = { Text(stringResource(R.string.setting_display_page_chat_font_family_title)) },
                    ) {
                        ConnectedChoiceButtons(
                            options = ChatFontFamily.entries,
                            selected = displaySetting.chatFontFamily,
                            onSelect = { family ->
                                if (family == ChatFontFamily.CUSTOM && displaySetting.chatCustomFontPath.isBlank()) {
                                    fontPickerLauncher.launch(CustomFontMimeTypesUI)
                                } else {
                                    updateDisplaySetting { it.copy(chatFontFamily = family) }
                                }
                            },
                            minHeight = 64.dp,
                        ) { family, _ ->
                            // 每个按钮用对应的字体写一个样字
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Text(
                                    text = "Aa",
                                    fontFamily = family.toFontFamilyUI(chatFontFamily),
                                    style = MaterialTheme.typography.titleMedium,
                                )
                                Text(
                                    text = family.labelUI(),
                                    autoSize = TextAutoSize.StepBased(minFontSize = 9.sp, maxFontSize = 11.sp),
                                    maxLines = 1,
                                    softWrap = false,
                                    overflow = TextOverflow.Ellipsis,
                                    style = MaterialTheme.typography.labelSmall,
                                )
                            }
                        }
                    }
                    item(
                        onClick = { fontPickerLauncher.launch(CustomFontMimeTypesUI) },
                        headlineContent = { Text(stringResource(R.string.setting_display_page_custom_font_title)) },
                        supportingContent = {
                            Text(
                                if (displaySetting.chatCustomFontName.isNotBlank()) {
                                    displaySetting.chatCustomFontName
                                } else {
                                    stringResource(R.string.setting_display_page_custom_font_not_imported)
                                }
                            )
                        },
                        trailingContent = {
                            Row {
                                IconButton(
                                    onClick = { fontPickerLauncher.launch(CustomFontMimeTypesUI) }
                                ) {
                                    Icon(
                                        HugeIcons.FileImport,
                                        contentDescription = stringResource(
                                            R.string.setting_display_page_custom_font_import
                                        )
                                    )
                                }
                                if (displaySetting.chatCustomFontPath.isNotBlank()) {
                                    IconButton(
                                        onClick = {
                                            deleteCustomChatFontInternal(context, displaySetting.chatCustomFontPath)
                                            updateDisplaySetting {
                                                it.copy(
                                                    chatFontFamily = ChatFontFamily.DEFAULT,
                                                    chatCustomFontPath = "",
                                                    chatCustomFontName = "",
                                                )
                                            }
                                        }
                                    ) {
                                        Icon(
                                            HugeIcons.Delete02,
                                            contentDescription = stringResource(
                                                R.string.setting_display_page_custom_font_remove
                                            )
                                        )
                                    }
                                }
                            }
                        }
                    )
                    formItem(
                        headlineContent = { Text(stringResource(R.string.setting_display_page_font_size_title)) },
                        trailingContent = {
                            CardGroupValue("${(displaySetting.fontSizeRatio.coerceIn(0.5f, 2.0f) * 100).roundToInt()}%")
                        },
                    ) {
                        Slider(
                            value = displaySetting.fontSizeRatio.coerceIn(0.5f, 2.0f),
                            onValueChange = { raw ->
                                val snapped = ((raw * 20f).roundToInt() / 20f).coerceIn(0.5f, 2.0f)
                                updateDisplaySetting { it.copy(fontSizeRatio = snapped) }
                            },
                            valueRange = 0.5f..2.0f,
                            steps = 29,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                    formItem(
                        headlineContent = { Text(stringResource(R.string.kairos_i18n_ui_line_height_title)) },
                        supportingContent = { Text(stringResource(R.string.kairos_i18n_ui_line_height_desc)) },
                        trailingContent = {
                            CardGroupValue("${String.format(Locale.US, "%.2f", displaySetting.lineHeightRatio.coerceIn(0.9f, 1.8f))}x")
                        },
                    ) {
                        Slider(
                            value = displaySetting.lineHeightRatio.coerceIn(0.9f, 1.8f),
                            onValueChange = { raw ->
                                val snapped = ((raw * 20f).roundToInt() / 20f).coerceIn(0.9f, 1.8f)
                                updateDisplaySetting { it.copy(lineHeightRatio = snapped) }
                            },
                            valueRange = 0.9f..1.8f,
                            steps = 17,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                    formItem(
                        headlineContent = { Text(stringResource(R.string.kairos_i18n_ui_paragraph_spacing_title)) },
                        supportingContent = { Text(stringResource(R.string.kairos_i18n_ui_paragraph_spacing_desc)) },
                        trailingContent = {
                            CardGroupValue("${String.format(Locale.US, "%.1f", displaySetting.paragraphSpacingRatio.coerceIn(0.6f, 2.0f))}x")
                        },
                    ) {
                        Slider(
                            value = displaySetting.paragraphSpacingRatio.coerceIn(0.6f, 2.0f),
                            onValueChange = { raw ->
                                val snapped = ((raw * 10f).roundToInt() / 10f).coerceIn(0.6f, 2.0f)
                                updateDisplaySetting { it.copy(paragraphSpacingRatio = snapped) }
                            },
                            valueRange = 0.6f..2.0f,
                            steps = 13,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        // 实时 RP 排版预览（同步反映字体、字号、行高、段间距与引号高亮色，拖动零滞后）
                        CompositionLocalProvider(
                            LocalSettings provides settings.copy(displaySetting = displaySetting)
                        ) {
                            Surface(
                                modifier = Modifier.fillMaxWidth(),
                                shape = MaterialTheme.shapes.large,
                                color = MaterialTheme.colorScheme.surfaceContainer,
                            ) {
                                val fontRatio = displaySetting.fontSizeRatio.coerceIn(0.5f, 2.0f)
                                val lineRatio = displaySetting.lineHeightRatio.coerceIn(0.9f, 1.8f)
                                MarkdownBlock(
                                    content = stringResource(R.string.kairos_i18n_ui_rp_preview_sample),
                                    modifier = Modifier.padding(12.dp),
                                    style = LocalTextStyle.current.copy(
                                        fontSize = LocalTextStyle.current.fontSize * fontRatio,
                                        lineHeight = LocalTextStyle.current.lineHeight * fontRatio * lineRatio,
                                        fontFamily = chatFontFamily,
                                    ),
                                )
                            }
                        }
                    }
                }
            }

            item {
                CardGroup(
                    title = { Text(stringResource(R.string.setting_page_code_display_settings)) },
                ) {
                    switchItem(
                        checked = displaySetting.codeBlockAutoWrap,
                        onCheckedChange = { checked -> updateDisplaySetting { it.copy(codeBlockAutoWrap = checked) } },
                        supportingContent = { Text(stringResource(R.string.setting_display_page_code_block_auto_wrap_desc)) },
                        headlineContent = { Text(stringResource(R.string.setting_display_page_code_block_auto_wrap_title)) },
                    )
                    switchItem(
                        checked = displaySetting.codeBlockAutoCollapse,
                        onCheckedChange = { checked -> updateDisplaySetting { it.copy(codeBlockAutoCollapse = checked) } },
                        supportingContent = { Text(stringResource(R.string.setting_display_page_code_block_auto_collapse_desc)) },
                        headlineContent = { Text(stringResource(R.string.setting_display_page_code_block_auto_collapse_title)) },
                    )
                    switchItem(
                        checked = displaySetting.showLineNumbers,
                        onCheckedChange = { checked -> updateDisplaySetting { it.copy(showLineNumbers = checked) } },
                        supportingContent = { Text(stringResource(R.string.setting_display_page_show_line_numbers_desc)) },
                        headlineContent = { Text(stringResource(R.string.setting_display_page_show_line_numbers_title)) },
                    )
                }
            }
        }
    }

    if (showActionsEditor) {
        MessageActionsEditorSheet(
            config = displaySetting.messageActionsConfig,
            onConfigChange = { updatedConfig ->
                updateDisplaySetting { it.copy(messageActionsConfig = updatedConfig.normalized()) }
            },
            onDismissRequest = { showActionsEditor = false },
        )
    }
}

private val DefaultTypographyDisplaySetting = DisplaySetting()

private enum class TypographyPreset(
    val chatFontFamily: ChatFontFamily,
    val fontSizeRatio: Float,
    val lineHeightRatio: Float,
    val paragraphSpacingRatio: Float,
    val showAssistantBubble: Boolean,
    val splitAssistantBubbleByParagraph: Boolean,
    val enableQuoteHighlight: Boolean,
) {
    STANDARD(
        chatFontFamily = DefaultTypographyDisplaySetting.chatFontFamily,
        fontSizeRatio = DefaultTypographyDisplaySetting.fontSizeRatio,
        lineHeightRatio = DefaultTypographyDisplaySetting.lineHeightRatio,
        paragraphSpacingRatio = DefaultTypographyDisplaySetting.paragraphSpacingRatio,
        showAssistantBubble = DefaultTypographyDisplaySetting.showAssistantBubble,
        splitAssistantBubbleByParagraph = DefaultTypographyDisplaySetting.splitAssistantBubbleByParagraph,
        enableQuoteHighlight = DefaultTypographyDisplaySetting.enableQuoteHighlight,
    ),
    NOVEL(
        chatFontFamily = ChatFontFamily.SERIF,
        fontSizeRatio = 1.05f,
        lineHeightRatio = 1.45f,
        paragraphSpacingRatio = 1.35f,
        showAssistantBubble = false,
        splitAssistantBubbleByParagraph = false,
        enableQuoteHighlight = true,
    ),
    CHAT_BUBBLE(
        chatFontFamily = ChatFontFamily.DEFAULT,
        fontSizeRatio = 1.0f,
        lineHeightRatio = 1.15f,
        paragraphSpacingRatio = 1.05f,
        showAssistantBubble = true,
        splitAssistantBubbleByParagraph = true,
        enableQuoteHighlight = false,
    );

    fun applyTo(setting: DisplaySetting): DisplaySetting = setting.copy(
        chatFontFamily = chatFontFamily,
        fontSizeRatio = fontSizeRatio,
        lineHeightRatio = lineHeightRatio,
        paragraphSpacingRatio = paragraphSpacingRatio,
        showAssistantBubble = showAssistantBubble,
        splitAssistantBubbleByParagraph = splitAssistantBubbleByParagraph,
        enableQuoteHighlight = enableQuoteHighlight,
    )

    companion object {
        fun match(setting: DisplaySetting): TypographyPreset? = entries.firstOrNull { preset ->
            setting.chatFontFamily == preset.chatFontFamily &&
                abs(setting.fontSizeRatio - preset.fontSizeRatio) < 0.001f &&
                abs(setting.lineHeightRatio - preset.lineHeightRatio) < 0.001f &&
                abs(setting.paragraphSpacingRatio - preset.paragraphSpacingRatio) < 0.001f &&
                setting.showAssistantBubble == preset.showAssistantBubble &&
                setting.splitAssistantBubbleByParagraph == preset.splitAssistantBubbleByParagraph &&
                setting.enableQuoteHighlight == preset.enableQuoteHighlight
        }
    }
}

private fun DisplaySetting.resetTypographyDefaults(): DisplaySetting {
    val defaults = DefaultTypographyDisplaySetting
    return copy(
        chatFontFamily = defaults.chatFontFamily,
        fontSizeRatio = defaults.fontSizeRatio,
        lineHeightRatio = defaults.lineHeightRatio,
        paragraphSpacingRatio = defaults.paragraphSpacingRatio,
        showAssistantBubble = defaults.showAssistantBubble,
        splitAssistantBubbleByParagraph = defaults.splitAssistantBubbleByParagraph,
        bubbleOpacity = defaults.bubbleOpacity,
        enableQuoteHighlight = defaults.enableQuoteHighlight,
        quoteColorHex = defaults.quoteColorHex,
        enableBracketButton = defaults.enableBracketButton,
        bracketButtonSymbol = defaults.bracketButtonSymbol,
    )
}

private fun isValidHexColorInput(input: String): Boolean {
    val trimmed = input.trim()
    if (trimmed.isEmpty()) return true
    val clean = trimmed.removePrefix("#")
    return (clean.length == 6 || clean.length == 8) &&
        clean.all { it.isDigit() || it.lowercaseChar() in 'a'..'f' }
}

private val CustomFontMimeTypesUI = arrayOf(
    "font/*",
    "application/x-font-ttf",
    "application/x-font-otf",
    "application/vnd.ms-opentype",
    "application/octet-stream",
    "*/*",
)

private val CustomFontExtensionsUI = setOf("ttf", "otf", "ttc")

private data class ImportedChatFontUI(
    val relativePath: String,
    val displayName: String,
)

@Composable
private fun ChatFontFamily.labelUI(): String = when (this) {
    ChatFontFamily.DEFAULT -> stringResource(R.string.setting_display_page_chat_font_family_default)
    ChatFontFamily.SERIF -> stringResource(R.string.setting_display_page_chat_font_family_serif)
    ChatFontFamily.MONOSPACE -> stringResource(R.string.setting_display_page_chat_font_family_monospace)
    ChatFontFamily.CUSTOM -> stringResource(R.string.setting_display_page_chat_font_family_custom)
}

private fun ChatFontFamily.toFontFamilyUI(customFontFamily: FontFamily): FontFamily = when (this) {
    ChatFontFamily.DEFAULT -> FontFamily.Default
    ChatFontFamily.SERIF -> FontFamily.Serif
    ChatFontFamily.MONOSPACE -> FontFamily.Monospace
    ChatFontFamily.CUSTOM -> customFontFamily
}

private fun importCustomChatFontInternal(context: Context, uri: Uri): ImportedChatFontUI {
    val displayName = FileUtils.getFileNameFromUri(context, uri)?.takeIf { it.isNotBlank() } ?: "custom_font"
    val extension = displayName.substringAfterLast('.', "")
        .lowercase()
        .takeIf { it in CustomFontExtensionsUI }
        ?: "ttf"
    val fontDir = File(context.filesDir, FileFolders.FONTS).apply { mkdirs() }
    val targetFile = File(fontDir, "chat_font.${System.currentTimeMillis()}.$extension")
    val tempFile = File(fontDir, "chat_font_import.tmp")

    try {
        tempFile.delete()
        context.contentResolver.openInputStream(uri)?.use { input ->
            tempFile.outputStream().use { output ->
                input.copyTo(output)
            }
        } ?: error("Unable to open selected font")

        runCatching {
            Typeface.createFromFile(tempFile)
        }.onFailure { error ->
            throw IllegalArgumentException(error.message ?: "Invalid font file", error)
        }

        replaceCustomChatFontInternal(fontDir, tempFile, targetFile)
    } catch (error: Throwable) {
        tempFile.delete()
        throw error
    }

    val relativePath = FileUtils.getRelativePathInFilesDir(context.filesDir, targetFile)
        ?: "${FileFolders.FONTS}/${targetFile.name}"
    return ImportedChatFontUI(relativePath = relativePath, displayName = displayName)
}

private fun replaceCustomChatFontInternal(fontDir: File, tempFile: File, targetFile: File) {
    val existingFiles = fontDir.listFiles { file ->
        file.isFile && file.name.startsWith("chat_font.") && file != tempFile
    }?.toList().orEmpty()
    val backups = existingFiles.map { file ->
        file to File(fontDir, "previous_${file.name}").also { it.delete() }
    }

    try {
        backups.forEach { (file, backup) ->
            check(file.renameTo(backup)) { "Unable to prepare existing font for replacement" }
        }
        check(tempFile.renameTo(targetFile)) { "Unable to save selected font" }
        backups.forEach { (_, backup) -> backup.delete() }
    } catch (error: Throwable) {
        tempFile.delete()
        backups.forEach { (file, backup) ->
            if (!file.exists() && backup.exists()) {
                backup.renameTo(file)
            }
        }
        throw error
    }
}

private fun deleteCustomChatFontInternal(context: Context, relativePath: String) {
    val filesDir = runCatching { context.filesDir.canonicalFile }.getOrNull() ?: return
    val fontFile = runCatching { File(filesDir, relativePath).canonicalFile }.getOrNull() ?: return
    if (fontFile.path.startsWith("${filesDir.path}${File.separator}")) {
        fontFile.delete()
    }
}
