package me.rerere.rikkahub.ui.pages.setting

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.Icon
import androidx.compose.material3.LargeFlexibleTopAppBar
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import me.rerere.hugeicons.HugeIcons
import me.rerere.hugeicons.stroke.ArrowRight01
import me.rerere.hugeicons.stroke.Moon02
import me.rerere.hugeicons.stroke.SmartPhone01
import me.rerere.hugeicons.stroke.Sun01
import me.rerere.rikkahub.R
import me.rerere.rikkahub.Screen
import me.rerere.rikkahub.data.datastore.BackgroundEffectType
import me.rerere.rikkahub.ui.components.nav.BackButton
import me.rerere.rikkahub.ui.components.ui.CardGroup
import me.rerere.rikkahub.ui.components.ui.ConnectedChoiceButtons
import me.rerere.rikkahub.ui.components.ui.ConnectedChoiceLabel
import me.rerere.rikkahub.ui.components.ui.switchItem
import me.rerere.rikkahub.ui.context.LocalNavController
import me.rerere.rikkahub.ui.hooks.rememberAmoledDarkMode
import me.rerere.rikkahub.ui.hooks.rememberColorMode
import me.rerere.rikkahub.ui.pages.setting.components.PresetThemeButtonGroup
import me.rerere.rikkahub.ui.theme.ColorMode
import me.rerere.rikkahub.ui.theme.CustomColors
import me.rerere.rikkahub.utils.plus
import org.koin.androidx.compose.koinViewModel

/**
 * 外观与主题一站式页面：
 * 整合深浅色模式、动态配色、AMOLED 纯黑、预设色盘直接点选、自定义主题、背景模糊/毛玻璃
 * 以及 Chronos ⇄ Kairos 双弧切屏动效开关，彻底消除 4 层套娃跳转。
 */
@Composable
fun SettingPreferencesThemePage(vm: SettingVM = koinViewModel()) {
    val settings by vm.settings.collectAsStateWithLifecycle()
    val displaySetting = settings.displaySetting
    var colorMode by rememberColorMode()
    var amoledDarkMode by rememberAmoledDarkMode()
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    val navController = LocalNavController.current

    Scaffold(
        topBar = {
            LargeFlexibleTopAppBar(
                title = { Text(stringResource(R.string.kairos_i18n_theme_title)) },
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
            item(key = "color_and_theme") {
                CardGroup(
                    title = { Text(stringResource(R.string.kairos_i18n_theme_section_color)) },
                ) {
                    formItem(
                        headlineContent = { Text(stringResource(R.string.setting_page_color_mode)) },
                    ) {
                        ConnectedChoiceButtons(
                            options = ColorMode.entries,
                            selected = colorMode,
                            onSelect = { colorMode = it },
                            modifier = Modifier.fillMaxWidth(),
                        ) { mode, selected ->
                            ConnectedChoiceLabel(
                                text = when (mode) {
                                    ColorMode.SYSTEM -> stringResource(R.string.setting_page_color_mode_system)
                                    ColorMode.LIGHT -> stringResource(R.string.setting_page_color_mode_light)
                                    ColorMode.DARK -> stringResource(R.string.setting_page_color_mode_dark)
                                },
                                selected = selected,
                                icon = mode.themeIcon(),
                            )
                        }
                    }
                    switchItem(
                        checked = settings.dynamicColor,
                        onCheckedChange = { vm.updateSettings { latest -> latest.copy(dynamicColor = it) } },
                        supportingContent = { Text(stringResource(R.string.setting_page_dynamic_color_desc)) },
                        headlineContent = { Text(stringResource(R.string.setting_page_dynamic_color)) },
                    )
                    switchItem(
                        checked = amoledDarkMode,
                        onCheckedChange = { amoledDarkMode = it },
                        supportingContent = { Text(stringResource(R.string.setting_display_page_amoled_dark_mode_desc)) },
                        headlineContent = { Text(stringResource(R.string.setting_display_page_amoled_dark_mode_title)) },
                    )
                    if (!settings.dynamicColor) {
                        formItem(
                            headlineContent = { Text(stringResource(R.string.setting_theme_page_preset_themes)) },
                            supportingContent = { Text(stringResource(R.string.kairos_i18n_theme_preset_desc)) },
                        ) {
                            PresetThemeButtonGroup(
                                themeId = settings.themeId,
                                modifier = Modifier.fillMaxWidth(),
                                onChangeTheme = { id ->
                                    vm.updateSettings { latest -> latest.copy(themeId = id) }
                                },
                            )
                        }
                    }
                    item(
                        onClick = { navController.navigate(Screen.SettingTheme) },
                        headlineContent = { Text(stringResource(R.string.kairos_i18n_theme_custom_manage_title)) },
                        supportingContent = {
                            val count = settings.customThemes.size
                            val base = if (count > 0) {
                                stringResource(R.string.kairos_i18n_theme_custom_manage_count, count)
                            } else {
                                stringResource(R.string.kairos_i18n_theme_custom_manage_empty)
                            }
                            Text(
                                if (settings.dynamicColor) {
                                    stringResource(R.string.kairos_i18n_theme_custom_manage_dynamic_hint, base)
                                } else {
                                    base
                                }
                            )
                        },
                        trailingContent = { Icon(HugeIcons.ArrowRight01, contentDescription = null) },
                    )
                }
            }

            item(key = "visual_effects") {
                CardGroup(
                    title = { Text(stringResource(R.string.kairos_i18n_theme_section_effects)) },
                ) {
                    switchItem(
                        checked = displaySetting.enableBlurEffect,
                        onCheckedChange = { enabled ->
                            vm.updateSettings {
                                it.copy(displaySetting = it.displaySetting.copy(enableBlurEffect = enabled))
                            }
                        },
                        supportingContent = { Text(stringResource(R.string.setting_display_page_background_effect_desc)) },
                        headlineContent = { Text(stringResource(R.string.setting_display_page_background_effect_title)) },
                    )
                    if (displaySetting.enableBlurEffect) {
                        formItem(
                            headlineContent = { Text(stringResource(R.string.setting_display_page_background_effect_type)) },
                        ) {
                            ConnectedChoiceButtons(
                                options = BackgroundEffectType.entries,
                                selected = displaySetting.backgroundEffectType,
                                onSelect = { type ->
                                    vm.updateSettings {
                                        it.copy(displaySetting = it.displaySetting.copy(backgroundEffectType = type))
                                    }
                                },
                                modifier = Modifier.fillMaxWidth(),
                            ) { type, selected ->
                                ConnectedChoiceLabel(
                                    text = when (type) {
                                        BackgroundEffectType.BLUR -> stringResource(R.string.setting_display_page_background_effect_blur)
                                        BackgroundEffectType.GLASS -> stringResource(R.string.setting_display_page_background_effect_glass)
                                    },
                                    selected = selected,
                                )
                            }
                        }
                    }
                    switchItem(
                        checked = displaySetting.enablePhaseTransitionAnimation,
                        onCheckedChange = { enabled ->
                            vm.updateSettings {
                                it.copy(displaySetting = it.displaySetting.copy(enablePhaseTransitionAnimation = enabled))
                            }
                        },
                        headlineContent = { Text(stringResource(R.string.kairos_i18n_theme_phase_transition_title)) },
                        supportingContent = { Text(stringResource(R.string.kairos_i18n_theme_phase_transition_desc)) },
                    )
                }
            }
        }
    }
}

private fun ColorMode.themeIcon(): ImageVector = when (this) {
    ColorMode.SYSTEM -> HugeIcons.SmartPhone01
    ColorMode.LIGHT -> HugeIcons.Sun01
    ColorMode.DARK -> HugeIcons.Moon02
}
