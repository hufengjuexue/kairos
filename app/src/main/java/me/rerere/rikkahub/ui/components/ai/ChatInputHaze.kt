package me.rerere.rikkahub.ui.components.ai

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import dev.chrisbanes.haze.HazeInput
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.blur.HazeBlurStyle
import dev.chrisbanes.haze.blur.hazeBlur
import dev.chrisbanes.haze.blur.material3.Material3
import dev.chrisbanes.haze.glass.GlassDefaults
import dev.chrisbanes.haze.glass.GlassStyle
import dev.chrisbanes.haze.glass.GlassStyleScope
import dev.chrisbanes.haze.glass.OpticalSizeValue
import dev.chrisbanes.haze.glass.hazeGlass
import dev.chrisbanes.haze.glass.material3.material3
import me.rerere.rikkahub.data.datastore.BackgroundEffectType
import me.rerere.rikkahub.data.datastore.DisplaySetting
import me.rerere.rikkahub.ui.theme.LocalDarkMode

/**
 * 输入框容器的背景效果（模糊或玻璃），未开启时原样返回。
 *
 * 开启后容器本身需要保持透明，[containerColor] 由效果负责铺底和着色。
 */
@Composable
internal fun Modifier.chatInputHaze(
    hazeState: HazeState,
    displaySetting: DisplaySetting,
    containerColor: Color,
    shape: RoundedCornerShape,
    subtleSurface: Boolean = false,
): Modifier {
    if (!displaySetting.enableBlurEffect) return this
    return when (displaySetting.backgroundEffectType) {
        BackgroundEffectType.BLUR -> hazeBlur(
            input = HazeInput.Sources(hazeState),
            style = HazeBlurStyle.Material3 {
                blurRadius(if (subtleSurface) 16.dp else 12.dp)
            },
        )

        BackgroundEffectType.GLASS -> {
            val darkMode = LocalDarkMode.current
            val baseStyle = GlassStyle.material3(
                containerColor = containerColor,
                tint = containerColor.copy(alpha = if (subtleSurface) 0.44f else 0.30f),
            )
            // 2.1.0 起样式按实例比较，记住它，避免每次重组都换一个新样式
            val style = remember(baseStyle, darkMode, shape, subtleSurface) {
                baseStyle.then {
                    appearanceResponse(dark = darkMode, subtleSurface = subtleSurface)
                    // Keep background text from competing with the input text.
                    optics {
                        copy(
                            blurRadius = OpticalSizeValue.Fixed(if (subtleSurface) 20.dp else 16.dp),
                            depth = OpticalSizeValue.Fixed(if (subtleSurface) 0.35f else 0.5f),
                        )
                    }
                    shape(shape)
                }
            }
            hazeGlass(
                input = HazeInput.Sources(hazeState),
                style = style,
            )
        }
    }
}

// Haze 按系统夜间模式选玻璃的明暗预设，应用内单独设置主题时会选错（深色主题下被提亮发白），
// 所以按应用主题显式写入。同时区分顶栏胶囊（保留柔和液态高光）与底部高频输入框（去硬边、低反光沉底）。
private fun GlassStyleScope.appearanceResponse(
    dark: Boolean,
    subtleSurface: Boolean,
) {
    if (dark) {
        specularIntensity(if (subtleSurface) 0.14f else 0.28f)
        edgeShadow(Color.Black.copy(alpha = if (subtleSurface) 0.26f else 0.32f))
        ambientResponse(0.08f)
        contrast(0.08f)
        whitePoint(-0.22f)
        chromaMultiplier(1.1f)
        if (subtleSurface) {
            edgeOutline(Color.Transparent, 0.dp)
            rimHighlight(0f, 0.dp, 0f)
        } else {
            edgeOutline(Color.Black.copy(alpha = 0.35f), 0.6.dp, topAndBottomStrength = 0.1f)
            rimHighlight(0.14f, 0.8.dp, 0f)
        }
    } else {
        specularIntensity(if (subtleSurface) 0.22f else GlassDefaults.specularIntensity * 0.75f)
        edgeShadow(GlassDefaults.edgeShadow)
        ambientResponse(GlassDefaults.ambientResponse)
        contrast(GlassDefaults.contrast)
        whitePoint(GlassDefaults.whitePoint)
        chromaMultiplier(GlassDefaults.chromaMultiplier)
        if (subtleSurface) {
            edgeOutline(Color.Transparent, 0.dp)
            rimHighlight(0f, 0.dp, 0f)
        } else {
            edgeOutline(Color.Black.copy(alpha = 0.28f), 0.6.dp, topAndBottomStrength = 0.2f)
            rimHighlight(0.32f, 0.8.dp, 0f)
        }
    }
}
