package me.rerere.rikkahub.ui.pages.chat

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import me.rerere.hugeicons.HugeIcons
import me.rerere.hugeicons.stroke.ArrowDataTransferVertical
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

/**
 * 源自 Kairos 亲生 Logo 的黑金 / 铂银双弧几何美学：
 * - 左弧（Chronos · 剧场）：炽暖金高光，代表线性流淌的角色故事线
 * - 右弧（Kairos · 工坊）：冷冽铂银/微暖白金高光，代表切开时间线的幕后 Agent 控制台
 * - 中央斜切线（62°）与奇点光珠：两弧永不相触的狭缝，一剑劈开两个次元
 */
private val KairosObsidian = Color(0xFF060608)
private val KairosMetalDark = Color(0xFF1A1B20)
private val KairosMetalMid = Color(0xFF3E4049)
private val KairosWarmGold = Color(0xFFFFD485)
private val KairosAmberGlow = Color(0xFFF5A623)
private val KairosPlatinum = Color(0xFFE4ECFF)
private val KairosIceSilver = Color(0xFFA7C7FF)

data class KairosPhaseTransitionRequest(
    val id: Long,
    val toWorkshop: Boolean,
    val origin: Offset?,
    val subtitle: String,
    val onCommit: () -> Unit,
)

/**
 * 跨路由常驻的相位跃迁调度器：
 * 挂载在 RouteActivity 最顶层，确保在双弧合拢波峰瞬间执行 NavDisplay 切页时动画 100% 连续不闪白。
 */
object KairosPhaseTransitionController {
    private val _active = MutableStateFlow<KairosPhaseTransitionRequest?>(null)
    val active: StateFlow<KairosPhaseTransitionRequest?> = _active.asStateFlow()

    fun trigger(
        toWorkshop: Boolean,
        origin: Offset?,
        subtitle: String,
        onCommit: () -> Unit,
    ) {
        if (_active.value != null) {
            onCommit()
            return
        }
        _active.value = KairosPhaseTransitionRequest(
            id = System.nanoTime(),
            toWorkshop = toWorkshop,
            origin = origin,
            subtitle = subtitle,
            onCommit = onCommit,
        )
    }

    internal fun clear(id: Long) {
        if (_active.value?.id == id) {
            _active.value = null
        }
    }
}

/**
 * 放置在抽屉角色头像正上方的「Kairos 双弧奇点切换键」：
 * - 左侧：1:1 源自 Kairos Logo 的动态双弧 + 62° 切线 + 炽金奇点徽章
 *   - 角色相位：左弧内缘泛起暖金反光，右弧沉入暗银
 *   - 工坊相位：右弧内缘点亮铂银高光，左弧沉入暗影
 * - 卡片背景斜斜划过一道极细的 62° Logo 切线光丝
 * - 主点击：触发机械震感 + 全屏 Kairos 双弧闸门合拢劈开跃迁动画，无缝进入另一世界
 * - 右侧小按钮：仅在抽屉内快速切换列表预览（不立刻跳转主界面）
 */
@Composable
fun KairosPhaseSwitchOrb(
    isWorkshopMode: Boolean,
    targetLabel: String,
    onPhaseJump: (origin: Offset?) -> Unit,
    onPeekToggle: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val haptic = LocalHapticFeedback.current
    var centerInRoot by remember { mutableStateOf<Offset?>(null) }

    // 0f = 剧场（左弧点亮），1f = 工坊（右弧点亮）
    val phaseProgress by animateFloatAsState(
        targetValue = if (isWorkshopMode) 1f else 0f,
        animationSpec = spring(dampingRatio = 0.72f, stiffness = 320f),
        label = "kairos_arc_phase",
    )

    val infinite = rememberInfiniteTransition(label = "kairos_singularity_pulse")
    val pulse by infinite.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 2600, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "pulse",
    )

    val activeAccent by animateColorAsState(
        targetValue = if (isWorkshopMode) KairosIceSilver else KairosWarmGold,
        animationSpec = tween(320),
        label = "active_accent",
    )

    val shape = RoundedCornerShape(18.dp)
    Box(
        modifier = modifier
            .padding(horizontal = 4.dp)
            .onGloballyPositioned { coords ->
                val pos = coords.positionInRoot()
                centerInRoot = Offset(
                    x = pos.x + coords.size.width * 0.22f,
                    y = pos.y + coords.size.height * 0.5f,
                )
            }
            .clip(shape)
            .border(
                width = 1.dp,
                brush = Brush.linearGradient(
                    colors = listOf(
                        activeAccent.copy(alpha = 0.42f + 0.22f * pulse),
                        KairosMetalMid.copy(alpha = 0.35f),
                        KairosWarmGold.copy(alpha = 0.28f + 0.16f * (1f - pulse)),
                    )
                ),
                shape = shape,
            )
            .clickable {
                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                onPhaseJump(centerInRoot)
            },
    ) {
        Surface(
            color = KairosObsidian.copy(alpha = 0.94f),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Box(modifier = Modifier.fillMaxWidth()) {
                // 背景极细 62° Logo 斜切光丝 + 奇点边缘辉光
                Canvas(modifier = Modifier.matchParentSize()) {
                    if (size.width <= 1f || size.height <= 1f) return@Canvas
                    val splitX = size.width * (0.28f + 0.08f * phaseProgress)
                    val dx = size.height * 0.48f
                    drawLine(
                        brush = Brush.linearGradient(
                            colors = listOf(
                                Color.Transparent,
                                activeAccent.copy(alpha = 0.38f + 0.18f * pulse),
                                Color.Transparent,
                            ),
                            start = Offset(splitX + dx, 0f),
                            end = Offset(splitX - dx, size.height),
                        ),
                        start = Offset(splitX + dx, 0f),
                        end = Offset(splitX - dx, size.height),
                        strokeWidth = 1.1.dp.toPx(),
                    )
                    // 奇点微弱暖金散射
                    drawCircle(
                        brush = Brush.radialGradient(
                            colors = listOf(
                                activeAccent.copy(alpha = 0.14f + 0.06f * pulse),
                                Color.Transparent,
                            ),
                            center = Offset(28.dp.toPx(), size.height * 0.5f),
                            radius = size.height * 1.15f,
                        ),
                        radius = size.height * 1.15f,
                        center = Offset(28.dp.toPx(), size.height * 0.5f),
                    )
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 8.dp, top = 7.dp, bottom = 7.dp, end = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    // 1:1 复刻 Kairos Logo 的微型动态双弧奇点徽章
                    Box(
                        modifier = Modifier
                            .size(38.dp)
                            .clip(RoundedCornerShape(11.dp)),
                    ) {
                        Canvas(modifier = Modifier.fillMaxSize()) {
                            drawKairosTwinArcLogo(
                                activeSide = phaseProgress,
                                separation = 0f,
                                slashProgress = 1f,
                                singularityIntensity = 0.85f + 0.15f * pulse,
                                drawBackdrop = true,
                            )
                        }
                    }

                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(1.dp),
                    ) {
                        Text(
                            text = if (isWorkshopMode) "KAIROS · 工坊" else "CHRONOS · 剧场",
                            style = MaterialTheme.typography.labelLarge.copy(
                                fontWeight = FontWeight.SemiBold,
                                letterSpacing = 0.6.sp,
                            ),
                            color = Color.White,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = if (isWorkshopMode) {
                                "切回角色 · $targetLabel"
                            } else {
                                "切入 Agent · $targetLabel"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = activeAccent.copy(alpha = 0.92f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }

                    // 右侧轻量预览切换键：仅在抽屉内切列表，不立刻跳主聊天页
                    Surface(
                        onClick = {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onPeekToggle()
                        },
                        shape = CircleShape,
                        color = activeAccent.copy(alpha = 0.14f),
                        modifier = Modifier.size(30.dp),
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = HugeIcons.ArrowDataTransferVertical,
                                contentDescription = "仅切换抽屉列表视图",
                                modifier = Modifier.size(15.dp),
                                tint = activeAccent,
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * 工坊相位专属：抽屉顶部极细 2dp 铂银 / 暖金切线流光条，与 Kairos Logo 同源克制美学。
 */
@Composable
fun KairosWorkshopEnergyBar(
    modifier: Modifier = Modifier,
) {
    val infinite = rememberInfiniteTransition(label = "kairos_slash_bar")
    val shift by infinite.animateFloat(
        initialValue = -0.25f,
        targetValue = 1.25f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 3000, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "slash_shift",
    )
    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .height(2.dp)
            .clip(CircleShape),
    ) {
        drawRect(
            brush = Brush.horizontalGradient(
                colors = listOf(
                    KairosMetalMid.copy(alpha = 0.2f),
                    KairosIceSilver.copy(alpha = 0.85f),
                    KairosWarmGold.copy(alpha = 0.98f),
                    KairosIceSilver.copy(alpha = 0.85f),
                    KairosMetalMid.copy(alpha = 0.2f),
                ),
                startX = size.width * (shift - 0.45f),
                endX = size.width * (shift + 0.45f),
            )
        )
    }
}

/**
 * 挂载在 RouteActivity 最顶层的全屏「Kairos 双弧切镜跃迁」电影级特效层。
 * 100% 围绕 Kairos 亲生 Logo（左弧 + 右弧 + 62° 斜切光刃 + 中央炽金奇点）演绎：
 * - Phase 1 (0 -> 240ms)：
 *   左右两道巨大黑曜石金属月弧从屏幕两侧轰然合拢成完整 Kairos Logo 构图；
 *   一道极细 62° 炽金斜切光刃顺着狭缝一剑劈开屏幕，中央奇点瞬间炸亮并把双弧内缘金属倒角打亮高光！
 * - 波峰瞬间 (t = 240ms)：
 *   双弧严丝合缝包裹全屏，后台静默执行 onCommit() 秒切 Agent 工坊 / 角色剧场，绝对 0 闪烁！
 * - Phase 2 (240 -> 560ms)：
 *   奇点微芒收束消散，两道巨大金属月弧如天文时间之门般沿着相反弧轨优雅滑开，揭幕全新世界！
 */
@Composable
fun KairosPhaseTransitionHost() {
    val request by KairosPhaseTransitionController.active.collectAsState()
    val current = request ?: return

    val progress = remember(current.id) { Animatable(0f) }

    LaunchedEffect(current.id) {
        var committed = false
        // Phase 1：双弧疾驰合拢 + 斜切光刃劈屏 + 奇点点亮（240ms）
        progress.animateTo(
            targetValue = 0.46f,
            animationSpec = tween(
                durationMillis = 240,
                easing = CubicBezierEasing(0.18f, 1f, 0.32f, 1f),
            ),
        )
        if (!committed) {
            committed = true
            current.onCommit()
        }
        // Phase 2：短暂停顿感后双弧旋开揭幕（320ms）
        progress.animateTo(
            targetValue = 1f,
            animationSpec = tween(
                durationMillis = 320,
                easing = CubicBezierEasing(0.45f, 0f, 0.2f, 1f),
            ),
        )
        KairosPhaseTransitionController.clear(current.id)
    }

    val t = progress.value
    val toWorkshop = current.toWorkshop

    // 双弧开合度 separation：1.0 = 完全在屏幕外，0.0 = 完美合拢成 Kairos Logo
    val separation = if (t < 0.46f) {
        val p = (t / 0.46f).coerceIn(0f, 1f)
        (1f - p) * (1f - p)
    } else {
        val p = ((t - 0.46f) / 0.54f).coerceIn(0f, 1f)
        p * p
    }

    // 暗幕透明度：合拢时深邃纯黑（0.96），分开时顺滑退场露底
    val veilAlpha = (1f - separation).coerceIn(0f, 1f) * 0.96f

    // 62° 切线光刃生长与消散
    val slashProgress = when {
        t < 0.12f -> 0f
        t < 0.42f -> ((t - 0.12f) / 0.30f).coerceIn(0f, 1f)
        t < 0.68f -> 1f
        else -> (1f - (t - 0.68f) / 0.32f).coerceIn(0f, 1f)
    }

    // 中央炽金奇点光珠：在双弧几乎相切的波峰最炽烈
    val singularityIntensity = when {
        t < 0.20f -> 0f
        t < 0.46f -> ((t - 0.20f) / 0.26f).coerceIn(0f, 1f)
        t < 0.66f -> 1f
        else -> (1f - (t - 0.66f) / 0.34f).coerceIn(0f, 1f)
    }

    // 哪一侧弧线被点亮高光（从旧世界平滑过渡到新世界）
    val activeSide = if (toWorkshop) {
        (t / 0.55f).coerceIn(0f, 1f)
    } else {
        (1f - t / 0.55f).coerceIn(0f, 1f)
    }

    // 底部极简仪式感相位字标
    val textAlpha = when {
        t < 0.24f -> 0f
        t < 0.44f -> ((t - 0.24f) / 0.20f).coerceIn(0f, 1f)
        t < 0.68f -> 1f
        else -> (1f - (t - 0.68f) / 0.26f).coerceIn(0f, 1f)
    }

    Box(
        modifier = Modifier.fillMaxSize(),
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            // 1. 深空黑曜石底幕（随双弧合拢而渐深，双弧打开时迅速透明露出新界面）
            drawRect(color = KairosObsidian.copy(alpha = veilAlpha))

            // 2. 全屏巨型 Kairos 双弧奇点构图（左右双弧实心暗影遮罩 + 拉丝金属圆环 + 62° 切线 + 炽金奇点）
            drawKairosFullscreenGate(
                activeSide = activeSide,
                separation = separation,
                slashProgress = slashProgress,
                singularityIntensity = singularityIntensity,
                toWorkshop = toWorkshop,
            )
        }

        // 底部克制电影感等宽铭文（绝不挡住中央奇点！）
        if (textAlpha > 0.02f) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(4.dp),
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 86.dp, start = 24.dp, end = 24.dp)
                    .graphicsLayer {
                        alpha = textAlpha
                        translationY = (1f - textAlpha) * 14f
                    },
            ) {
                Text(
                    text = if (toWorkshop) "KAIROS // AGENT" else "CHRONOS // THEATER",
                    color = Color.White,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                    fontFamily = FontFamily.Monospace,
                    letterSpacing = 3.2.sp,
                )
                Text(
                    text = current.subtitle,
                    color = (if (toWorkshop) KairosIceSilver else KairosWarmGold).copy(alpha = 0.88f),
                    fontSize = 11.sp,
                    fontFamily = FontFamily.Monospace,
                    letterSpacing = 1.1.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

/**
 * 1:1 复刻 Kairos 亲生 Logo 的微缩矢量绘制（用于切换键徽章）：
 * - 两道关于中心点严格 180° 对称的金属拉丝月弧
 * - 穿过狭缝的 62° 极细斜切光丝
 * - 正中炽白暖金奇点光珠，打亮当前激活侧弧线的内缘高光
 */
private fun DrawScope.drawKairosTwinArcLogo(
    activeSide: Float, // 0f = 左弧（剧场）, 1f = 右弧（工坊）
    separation: Float,
    slashProgress: Float,
    singularityIntensity: Float,
    drawBackdrop: Boolean,
) {
    clipRect {
        if (size.minDimension <= 1f) return@clipRect
        if (drawBackdrop) {
            drawRect(color = KairosObsidian)
        }
        val minDim = size.minDimension
        val c = center

        // 切线方向：约 62°（右上 -> 左下），垂直法向 nx/ny 指向左上与右下
        val nx = 0.885f
        val ny = 0.465f
        val radius = minDim * 0.56f
        val ringWidth = minDim * 0.105f
        val gapHalf = minDim * (0.055f + 0.35f * separation)
        val centerOffset = radius + ringWidth * 0.48f + gapHalf

        val leftCenter = Offset(c.x - nx * centerOffset, c.y - ny * centerOffset)
        val rightCenter = Offset(c.x + nx * centerOffset, c.y + ny * centerOffset)

        val leftHighlight = 1f - activeSide * 0.45f
        val rightHighlight = 0.55f + activeSide * 0.45f

        // 左弧（剧场：暖金边缘反光）
        drawMetallicArc(
            arcCenter = leftCenter,
            radius = radius,
            ringWidth = ringWidth,
            singularity = c,
            rimColor = KairosWarmGold,
            rimAlpha = 0.92f * leftHighlight,
            bodyAlpha = 0.95f,
        )

        // 右弧（工坊：铂银微金边缘反光）
        drawMetallicArc(
            arcCenter = rightCenter,
            radius = radius,
            ringWidth = ringWidth,
            singularity = c,
            rimColor = lerpColor(KairosWarmGold, KairosPlatinum, activeSide),
            rimAlpha = 0.92f * rightHighlight,
            bodyAlpha = 0.95f,
        )

        // 穿过狭缝的 62° 极细斜切线
        if (slashProgress > 0.01f) {
            val tx = 0.465f
            val ty = -0.885f
            val halfLen = minDim * 0.72f * slashProgress
            val p1 = Offset(c.x - tx * halfLen, c.y - ty * halfLen)
            val p2 = Offset(c.x + tx * halfLen, c.y + ty * halfLen)
            drawLine(
                brush = Brush.linearGradient(
                    colors = listOf(
                        Color.Transparent,
                        KairosWarmGold.copy(alpha = 0.85f * singularityIntensity),
                        Color.White.copy(alpha = 0.95f * singularityIntensity),
                        KairosWarmGold.copy(alpha = 0.85f * singularityIntensity),
                        Color.Transparent,
                    ),
                    start = p1,
                    end = p2,
                ),
                start = p1,
                end = p2,
                strokeWidth = (minDim * 0.022f).coerceAtLeast(1f),
                cap = StrokeCap.Round,
            )
        }

        // 正中央炽白暖金奇点光珠
        if (singularityIntensity > 0.01f) {
            val dotR = minDim * 0.055f
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        KairosWarmGold.copy(alpha = 0.72f * singularityIntensity),
                        KairosAmberGlow.copy(alpha = 0.25f * singularityIntensity),
                        Color.Transparent,
                    ),
                    center = c,
                    radius = dotR * 3.8f,
                ),
                radius = dotR * 3.8f,
                center = c,
            )
            drawCircle(
                color = Color.White.copy(alpha = singularityIntensity),
                radius = dotR,
                center = c,
            )
        }
    }
}

/**
 * 全屏版 Kairos 双弧闸门跃迁渲染：
 * 两道与 Logo 同比例的巨型黑曜石金属弧线从两侧滑入合拢，斜切光刃顺缝一剑劈开，奇点炽亮后双弧优雅滑开！
 */
private fun DrawScope.drawKairosFullscreenGate(
    activeSide: Float,
    separation: Float,
    slashProgress: Float,
    singularityIntensity: Float,
    toWorkshop: Boolean,
) {
    if (size.minDimension <= 1f) return
    val c = center
    val baseSpan = size.minDimension
    val diag = hypot(size.width, size.height)

    // 严格保持 Kairos Logo 的 62° 斜切几何法向
    val nx = 0.885f
    val ny = 0.465f
    val tx = 0.465f
    val ty = -0.885f

    val radius = baseSpan * 0.72f
    val ringWidth = baseSpan * 0.095f
    // 分开时双弧彻底滑出画面，合拢时在屏幕正中央留下 Logo 经典狭缝
    val travel = baseSpan * 0.78f * separation
    val gapHalf = baseSpan * 0.042f
    val centerOffset = radius + ringWidth * 0.45f + gapHalf + travel

    val leftCenter = Offset(c.x - nx * centerOffset, c.y - ny * centerOffset)
    val rightCenter = Offset(c.x + nx * centerOffset, c.y + ny * centerOffset)

    val arcAlpha = (1f - separation * 0.85f).coerceIn(0f, 1f)

    // 两道巨型暗黑弧体本身的实体阴影（让画面有真实机械闸门合拢/分开的空间遮挡感）
    if (arcAlpha > 0.02f) {
        drawCircle(
            color = KairosObsidian.copy(alpha = 0.94f * arcAlpha),
            radius = radius,
            center = leftCenter,
        )
        drawCircle(
            color = KairosObsidian.copy(alpha = 0.94f * arcAlpha),
            radius = radius,
            center = rightCenter,
        )

        val leftRim = lerpColor(KairosWarmGold, KairosMetalMid, activeSide * 0.45f)
        val rightRim = lerpColor(KairosWarmGold, KairosPlatinum, activeSide)

        // 左巨弧（Chronos 剧场侧）
        drawMetallicArc(
            arcCenter = leftCenter,
            radius = radius,
            ringWidth = ringWidth,
            singularity = c,
            rimColor = leftRim,
            rimAlpha = 0.95f * arcAlpha * (0.55f + 0.45f * singularityIntensity),
            bodyAlpha = arcAlpha,
        )

        // 右巨弧（Kairos 工坊侧）
        drawMetallicArc(
            arcCenter = rightCenter,
            radius = radius,
            ringWidth = ringWidth,
            singularity = c,
            rimColor = rightRim,
            rimAlpha = 0.95f * arcAlpha * (0.55f + 0.45f * singularityIntensity),
            bodyAlpha = arcAlpha,
        )
    }

    // 62° 斜切光刃：进工坊时从右上劈向左下，回剧场时反向温柔收束
    if (slashProgress > 0.01f) {
        val halfLen = diag * 0.62f * slashProgress
        val dir = if (toWorkshop) 1f else -1f
        val startPt = Offset(c.x + tx * halfLen * dir, c.y + ty * halfLen * dir)
        val endPt = Offset(c.x - tx * halfLen * dir, c.y - ty * halfLen * dir)
        val slashGlowColor = if (toWorkshop) KairosIceSilver else KairosWarmGold

        // 外层宽辉光
        drawLine(
            brush = Brush.linearGradient(
                colors = listOf(
                    Color.Transparent,
                    slashGlowColor.copy(alpha = 0.32f * slashProgress),
                    KairosWarmGold.copy(alpha = 0.55f * slashProgress),
                    slashGlowColor.copy(alpha = 0.32f * slashProgress),
                    Color.Transparent,
                ),
                start = startPt,
                end = endPt,
            ),
            start = startPt,
            end = endPt,
            strokeWidth = 10.dp.toPx(),
            cap = StrokeCap.Round,
        )
        // 内层锋利白金细刃
        drawLine(
            brush = Brush.linearGradient(
                colors = listOf(
                    Color.Transparent,
                    KairosWarmGold.copy(alpha = 0.9f * slashProgress),
                    Color.White.copy(alpha = 0.98f * slashProgress),
                    KairosWarmGold.copy(alpha = 0.9f * slashProgress),
                    Color.Transparent,
                ),
                start = startPt,
                end = endPt,
            ),
            start = startPt,
            end = endPt,
            strokeWidth = 1.6.dp.toPx(),
            cap = StrokeCap.Round,
        )
    }

    // 中央炽白暖金奇点光珠 + 沿切线的细腻星芒
    if (singularityIntensity > 0.01f) {
        val coreR = (8.5f + 2.5f * singularityIntensity).dp.toPx()
        // 外层柔和暖金散射（顺带映照在两道弧线内缘！）
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(
                    KairosWarmGold.copy(alpha = 0.68f * singularityIntensity),
                    KairosAmberGlow.copy(alpha = 0.24f * singularityIntensity),
                    Color.Transparent,
                ),
                center = c,
                radius = coreR * 8.5f,
            ),
            radius = coreR * 8.5f,
            center = c,
        )
        // 中层致密金环晕
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(
                    Color.White.copy(alpha = singularityIntensity),
                    KairosWarmGold.copy(alpha = 0.85f * singularityIntensity),
                    Color.Transparent,
                ),
                center = c,
                radius = coreR * 2.4f,
            ),
            radius = coreR * 2.4f,
            center = c,
        )
        // 炽白核心点
        drawCircle(
            color = Color.White.copy(alpha = singularityIntensity),
            radius = coreR * 0.68f,
            center = c,
        )
    }
}

/**
 * 绘制带有真实金属拉丝质感与内缘高光（Rim Light）的单侧弧环：
 * 靠近中央奇点的一侧闪耀锐利暖金/铂银倒角反光，向两端自然渐隐入深黑。
 */
private fun DrawScope.drawMetallicArc(
    arcCenter: Offset,
    radius: Float,
    ringWidth: Float,
    singularity: Offset,
    rimColor: Color,
    rimAlpha: Float,
    bodyAlpha: Float,
) {
    val angleRad = atan2(singularity.y - arcCenter.y, singularity.x - arcCenter.x)
    val facingDeg = Math.toDegrees(angleRad.toDouble()).toFloat()
    val sweep = 152f
    val startDeg = facingDeg - sweep / 2f

    // 用径向距离计算最靠近奇点的边缘点，用于定向金属反光渐变
    val rimEdgePoint = Offset(
        x = arcCenter.x + cos(angleRad) * (radius + ringWidth * 0.45f),
        y = arcCenter.y + sin(angleRad) * (radius + ringWidth * 0.45f),
    )

    val topLeft = Offset(arcCenter.x - radius, arcCenter.y - radius)
    val arcSize = Size(radius * 2f, radius * 2f)

    // 1. 金属拉丝主弧体（靠近奇点偏亮银灰，远离渐隐入黑）
    drawArc(
        brush = Brush.radialGradient(
            colors = listOf(
                KairosMetalMid.copy(alpha = 0.92f * bodyAlpha),
                KairosMetalDark.copy(alpha = 0.78f * bodyAlpha),
                Color.Transparent,
            ),
            center = rimEdgePoint,
            radius = radius * 1.15f,
        ),
        startAngle = startDeg,
        sweepAngle = sweep,
        useCenter = false,
        topLeft = topLeft,
        size = arcSize,
        style = Stroke(width = ringWidth, cap = StrokeCap.Butt),
    )

    // 2. 外缘锐利高光倒角（最贴近奇点的一道极细暖金/铂银金属反光！）
    val outerR = radius + ringWidth * 0.46f
    val outerTopLeft = Offset(arcCenter.x - outerR, arcCenter.y - outerR)
    val outerSize = Size(outerR * 2f, outerR * 2f)
    drawArc(
        brush = Brush.radialGradient(
            colors = listOf(
                Color.White.copy(alpha = rimAlpha),
                rimColor.copy(alpha = rimAlpha * 0.82f),
                rimColor.copy(alpha = rimAlpha * 0.18f),
                Color.Transparent,
            ),
            center = rimEdgePoint,
            radius = radius * 0.72f,
        ),
        startAngle = facingDeg - 62f,
        sweepAngle = 124f,
        useCenter = false,
        topLeft = outerTopLeft,
        size = outerSize,
        style = Stroke(width = (ringWidth * 0.16f).coerceAtLeast(1.4.dp.toPx()), cap = StrokeCap.Round),
    )

    // 3. 内缘微弱暗银轮廓线（增加立体金属厚度）
    val innerR = radius - ringWidth * 0.44f
    if (innerR > 2f) {
        drawArc(
            brush = Brush.radialGradient(
                colors = listOf(
                    KairosMetalMid.copy(alpha = 0.52f * bodyAlpha),
                    Color.Transparent,
                ),
                center = rimEdgePoint,
                radius = radius * 0.85f,
            ),
            startAngle = facingDeg - 54f,
            sweepAngle = 108f,
            useCenter = false,
            topLeft = Offset(arcCenter.x - innerR, arcCenter.y - innerR),
            size = Size(innerR * 2f, innerR * 2f),
            style = Stroke(width = 1.dp.toPx(), cap = StrokeCap.Round),
        )
    }
}

private fun lerpColor(a: Color, b: Color, t: Float): Color {
    val k = t.coerceIn(0f, 1f)
    return Color(
        red = a.red + (b.red - a.red) * k,
        green = a.green + (b.green - a.green) * k,
        blue = a.blue + (b.blue - a.blue) * k,
        alpha = a.alpha + (b.alpha - a.alpha) * k,
    )
}
