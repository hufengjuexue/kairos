package me.rerere.rikkahub.ui.components.onboarding

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import me.rerere.hugeicons.HugeIcons
import me.rerere.hugeicons.stroke.ArrowLeft01
import me.rerere.hugeicons.stroke.ArrowRight01
import me.rerere.hugeicons.stroke.BubbleChat
import me.rerere.hugeicons.stroke.Database02
import me.rerere.hugeicons.stroke.Github
import me.rerere.hugeicons.stroke.Idea01
import me.rerere.hugeicons.stroke.Sparkles
import me.rerere.hugeicons.stroke.Tick01
import me.rerere.rikkahub.R
import me.rerere.rikkahub.ui.context.LocalToaster
import me.rerere.ui.toast.ToastType

private val PureObsidianBackdrop = Color(0xFF000000)

/**
 * 冷启动电影级开屏（全程约 2.45 秒，严格对齐原图 app-icon.png 的错位双弧与左下→右上 `/` 光束几何）：
 * 1. 0.00s ~ 0.72s：极细双线白金矢量线稿沿左右大圆弧对称延伸描绘成型
 * 2. 0.56s ~ 1.24s：线稿丝滑镀出原图拉丝钛黑金属弧面，同时夹缝中央暖金奇点亮起
 * 3. 1.08s ~ 1.72s：底部从容浮现原版完整文案「K A I R O S / 恰逢其时的记忆 · 只需 3 个模型」
 * 4. 1.72s ~ 2.45s：白金细光束自左下向右上（/）高速贯穿中心奇点，穿过瞬间同步指数放大冲屏穿越
 */
@Composable
fun KairosSplashOverlay(
    visible: Boolean,
    onFinished: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    if (!visible) return

    val lineProgress = remember { Animatable(0f) }
    val lineAlpha = remember { Animatable(1f) }
    val metalAlpha = remember { Animatable(0f) }
    val sparkProgress = remember { Animatable(0f) }
    val captionAlpha = remember { Animatable(0f) }
    val captionOffsetY = remember { Animatable(12f) }
    val beamProgress = remember { Animatable(0f) }
    val zoomScale = remember { Animatable(1f) }
    val overlayAlpha = remember { Animatable(1f) }

    LaunchedEffect(Unit) {
        // 节拍 1 (0.00s ~ 0.72s): 极细白金双线矢量线稿沿大圆弧延伸画出
        launch {
            lineProgress.animateTo(1f, tween(720, easing = FastOutSlowInEasing))
        }

        // 节拍 2 (0.56s ~ 1.24s): 原图拉丝金属双弧渐显“镀金” + 中心暖金奇点亮起
        delay(560)
        launch {
            metalAlpha.animateTo(1f, tween(580, easing = FastOutSlowInEasing))
        }
        launch {
            delay(140)
            lineAlpha.animateTo(0f, tween(420, easing = FastOutSlowInEasing))
        }
        launch {
            delay(140)
            sparkProgress.animateTo(1f, tween(380, easing = FastOutSlowInEasing))
        }

        // 节拍 3 (1.08s ~ 1.72s): 原版完整字体从容浮现
        delay(520)
        launch {
            launch { captionAlpha.animateTo(1f, tween(420, easing = FastOutSlowInEasing)) }
            captionOffsetY.animateTo(0f, tween(420, easing = FastOutSlowInEasing))
        }

        // 节拍 4 (1.72s ~ 2.45s): 左下 → 右上 (/) 光束穿透中心，穿过瞬间同步指数放大冲屏穿越
        delay(640)
        launch {
            beamProgress.animateTo(1f, tween(460, easing = CubicBezierEasing(0.25f, 0.08f, 0.25f, 1f)))
        }
        delay(160)
        val warpEasing = CubicBezierEasing(0.62f, 0f, 0.94f, 1f)
        launch { captionAlpha.animateTo(0f, tween(180, easing = FastOutSlowInEasing)) }
        launch {
            delay(280)
            overlayAlpha.animateTo(0f, tween(280, easing = FastOutSlowInEasing))
        }
        zoomScale.animateTo(10f, tween(560, easing = warpEasing))
        onFinished()
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .graphicsLayer { alpha = overlayAlpha.value }
            .background(PureObsidianBackdrop)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = {},
            ),
        contentAlignment = Alignment.Center,
    ) {
        // 缩放舞台：与原图 ic_launcher_foreground.png 1:1 对齐的 340dp 方形基准框 + 全屏穿透光束层
        Box(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    scaleX = zoomScale.value
                    scaleY = zoomScale.value
                },
            contentAlignment = Alignment.Center,
        ) {
            // 阶段 02 镀入的原图级拉丝钛黑双弧（纯净无缝纯黑底，与下方线稿 0px 误差重合）
            Image(
                painter = painterResource(id = R.drawable.kairos_splash_arcs),
                contentDescription = "Kairos",
                contentScale = ContentScale.Fit,
                modifier = Modifier
                    .size(340.dp)
                    .graphicsLayer { alpha = metalAlpha.value },
            )

            // 阶段 01 极细双线矢量线稿 + 阶段 02 中心暖金奇点 + 阶段 04 左下→右上 `/` 贯穿光束
            Canvas(modifier = Modifier.fillMaxSize()) {
                val stagePx = 340.dp.toPx().coerceAtMost(size.minDimension)
                val ox = (size.width - stagePx) / 2f
                val oy = (size.height - stagePx) / 2f

                val pLine = lineProgress.value
                val aLine = lineAlpha.value
                if (pLine > 0.001f && aLine > 0.001f) {
                    val outerStroke = Stroke(width = 1.15.dp.toPx(), cap = StrokeCap.Round)
                    val innerStroke = Stroke(width = 0.85.dp.toPx(), cap = StrokeCap.Round)

                    fun drawSymArc(
                        cxNorm: Float,
                        cyNorm: Float,
                        rNorm: Float,
                        midDeg: Float,
                        fullSpanDeg: Float,
                        color: Color,
                        stroke: Stroke,
                    ) {
                        val r = rNorm * stagePx
                        val cx = ox + cxNorm * stagePx
                        val cy = oy + cyNorm * stagePx
                        val sweep = fullSpanDeg * pLine
                        drawArc(
                            color = color,
                            startAngle = midDeg - sweep / 2f,
                            sweepAngle = sweep,
                            useCenter = false,
                            topLeft = Offset(cx - r, cy - r),
                            size = Size(r * 2f, r * 2f),
                            alpha = aLine,
                            style = stroke,
                        )
                    }

                    // 严格对齐原图实测拟合圆弧（左上大弧 + 右下大弧，内外双细线稿同步对称延伸）
                    val rimGold = Color(0xFFEADCC2)
                    val innerPlatinum = Color(0x99C7CBD4)
                    drawSymArc(0.1513f, 0.4163f, 0.3289f, midDeg = 14f, fullSpanDeg = 116f, color = rimGold, stroke = outerStroke)
                    drawSymArc(0.0683f, 0.4034f, 0.3513f, midDeg = 14f, fullSpanDeg = 104f, color = innerPlatinum, stroke = innerStroke)
                    drawSymArc(0.8311f, 0.5917f, 0.3169f, midDeg = 195f, fullSpanDeg = 122f, color = rimGold, stroke = outerStroke)
                    drawSymArc(0.8997f, 0.6066f, 0.3267f, midDeg = 196f, fullSpanDeg = 112f, color = innerPlatinum, stroke = innerStroke)
                }

                // 奇点坐标（严格对应原图狭缝正中）
                val sx = ox + 0.5000f * stagePx
                val sy = oy + 0.4954f * stagePx

                // 阶段 04：左下 → 右上 (/) 极细白金光束高速贯穿中心奇点
                val pBeam = beamProgress.value
                if (pBeam > 0.001f) {
                    val slopeDxDy = -0.50858f
                    val yStart = size.height + 40.dp.toPx()
                    val yEnd = -40.dp.toPx()
                    val xStart = sx + slopeDxDy * (yStart - sy)
                    val xEnd = sx + slopeDxDy * (yEnd - sy)
                    val startPt = Offset(xStart, yStart)
                    val endPt = Offset(xEnd, yEnd)
                    val curEnd = Offset(
                        x = startPt.x + (endPt.x - startPt.x) * pBeam,
                        y = startPt.y + (endPt.y - startPt.y) * pBeam,
                    )
                    val beamBrush = Brush.linearGradient(
                        colors = listOf(
                            Color(0x00F5DFAF),
                            Color(0xCCF7E2B6),
                            Color(0xFFFFFFFF),
                            Color(0xCCF7E2B6),
                            Color(0x00F5DFAF),
                        ),
                        start = startPt,
                        end = endPt,
                    )
                    drawLine(
                        brush = beamBrush,
                        start = startPt,
                        end = curEnd,
                        strokeWidth = 3.2.dp.toPx(),
                        cap = StrokeCap.Round,
                        alpha = 0.32f,
                    )
                    drawLine(
                        brush = beamBrush,
                        start = startPt,
                        end = curEnd,
                        strokeWidth = 1.15.dp.toPx(),
                        cap = StrokeCap.Round,
                    )
                }

                // 阶段 02：中心暖金白奇点亮光
                val pSpark = sparkProgress.value
                if (pSpark > 0.001f) {
                    val haloR = 26.dp.toPx() * pSpark
                    drawCircle(
                        brush = Brush.radialGradient(
                            colors = listOf(
                                Color(0xE6FFF7E0),
                                Color(0x55F3C978),
                                Color.Transparent,
                            ),
                            center = Offset(sx, sy),
                            radius = haloR.coerceAtLeast(1f),
                        ),
                        radius = haloR,
                        center = Offset(sx, sy),
                    )
                    drawCircle(
                        color = Color(0xFFFFFDF7),
                        radius = 3.6.dp.toPx() * pSpark,
                        center = Offset(sx, sy),
                    )
                }
            }
        }

        // 阶段 03：完整保留原版核心标语（一字不改）
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(bottom = 72.dp)
                .graphicsLayer {
                    alpha = captionAlpha.value
                    translationY = captionOffsetY.value
                },
        ) {
            Text(
                text = "K A I R O S",
                color = Color(0xFFF6F1E6),
                fontSize = 22.sp,
                fontWeight = FontWeight.SemiBold,
                letterSpacing = 6.sp,
            )
            Text(
                text = "恰逢其时的记忆 · 只需 3 个模型",
                color = Color(0xFFA7ACB9),
                style = MaterialTheme.typography.bodySmall,
            )
        }
    }
}

private data class OnboardingSlide(
    val tag: String,
    val title: String,
    val subtitle: String,
    val description: String,
)

private val OnboardingSlides = listOf(
    OnboardingSlide(
        tag = "01 / 07 · 欢迎来到 Kairos",
        title = "基于 RikkaHub 纯净原生\n备份双向兼容 · 随时自由迁移",
        subtitle = "独立包名双开共存 · 零广告零锁死",
        description = "Kairos 基于开源项目 RikkaHub 的原生 Compose 架构打造，专注现代沉浸式 AI 角色扮演与长线记忆体验，彻底剔除冗余推广中转。支持直接导入官方 RikkaHub 备份无痛迁移，也支持在「设置 → 备份与恢复」一键导出上游 RikkaHub 兼容备份，你的数据始终完全属于你。",
    ),
    OnboardingSlide(
        tag = "02 / 07 · 第一阶：零门槛先聊",
        title = "第一阶：零门槛先聊\n1 把 Key 就能直接开演",
        subtitle = "不限平台 · 先把天聊起来",
        description = "刚装好 App 别被高阶参数吓到！先选任意一家你能拿到 Key 的平台（DeepSeek、硅基流动、OpenRouter、Google 等），在「设置 → 提供商」填入 1 把 LLM Key 保存，再去「模型设置 → 主对话模型」选好聊天模型，就能立刻开聊。",
    ),
    OnboardingSlide(
        tag = "03 / 07 · 第二阶：核心模型 01",
        title = "主对话模型 (Chat)\n撑起逻辑与文风上限",
        subtitle = "体验 = 逻辑底座 × 语言颗粒度",
        description = "会聊天之后，想让长线 RP 不失忆、不塞满万字死设定，需要配齐 3 个各司其职的模型。第 1 个是主对话模型：把最聪明的旗舰大脑完全留给正文演出、角色口吻与剧情张力，不被检索杂活分散算力。",
    ),
    OnboardingSlide(
        tag = "04 / 07 · 第二阶：核心模型 02",
        title = "向量嵌入模型 (Embedding)\n负责一阶段广域海选",
        subtitle = "长期设定档案 + 早期历史切片",
        description = "在云端把冷层设定（/topics 等）与溢出窗口的早年对话编码并持久化本地 VEC1 缓存。每一轮先毫秒级算出语义余弦相似度，捞出一阶段候选记忆池（未配时也自动降级词法召回）。",
    ),
    OnboardingSlide(
        tag = "05 / 07 · 第二阶：核心模型 03",
        title = "决策重排模型 (Decision)\n二阶段裁决 + 缓存护盾",
        subtitle = "推荐 gemini-decision-1 · 死保前缀缓存",
        description = "结合当前语境对一阶段候选池精准打分，滤除伪相关噪音后只将最切题的几段从尾部注入——头部 System Prompt 与 /core.md、/state.md 字节级不变，100% 死保云端 Prompt Caching 不被击穿。",
    ),
    OnboardingSlide(
        tag = "06 / 07 · 第三阶：终极谷歌路线 A",
        title = "AIS 自建多项目免费号池\n零成本满配三模型",
        subtitle = "全池跨 Key 逐次轮询 · 强模型优先",
        description = "Google AI Studio 每个独立项目每天免费给 4 Hydrogen (20) + 3.8 Flash (20) + 3.6 Flash (20) 共 60 次主力对话，外加 Embedding 2 (1,000 次/日) 和 Decision 1 (10,000 次/日)！务必点「创建新项目」每项目拿 1 把 Key（同项目多建 Key 额度共享无效），批量粘贴进 Google 提供商即可：全池跨 Key 逐次轮询，优先跑完同档全部健康 Key（Hydrogen → 3.8 → 3.6），10 秒首包超时秒切，全池冷却再降级前 2 把 Key 的 3.5fl 兜底（Embedding / Decision 同样锁定前 2 把 Key）。",
    ),
    OnboardingSlide(
        tag = "07 / 07 · 第三阶：终极谷歌路线 B",
        title = "官方 Gemini App + Gemini Notebook\n零折腾原生绿色 RP",
        subtitle = "Source 知识库静态解耦 · 1~2 句定调即开演",
        description = "连 API 号池都懒得配？直接用纯谷歌官方免费全家桶：把原作小说、人物设定集与世界观丢进 Gemini Notebook（原 NotebookLM）提炼角色关系网、场景锚点与大纲；再在官方 Gemini App（gemini.google.com 或客户端 / Gem）里直接挂载该笔记本作为 Source，开聊仅需 1~2 句定调，0 反代、100% 原生绿色畅玩。",
    ),
)

/**
 * 首次启动「PPT 式点击切换动画」新手指引浮层。
 * 点击中间演示卡片或底部按钮可逐页推进动画，支持左右滑动与随时跳过。
 */
@Composable
fun OnboardingGuideOverlay(
    onFinish: () -> Unit,
    onGoToProviders: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val pagerState = rememberPagerState(pageCount = { OnboardingSlides.size })
    val scope = rememberCoroutineScope()
    val currentPage = pagerState.currentPage
    val isLastPage = currentPage == OnboardingSlides.lastIndex

    // 每切换一页，驱动该页内部的阶梯式 PPT 元素入场动画
    var activeBeat by remember { mutableIntStateOf(0) }
    LaunchedEffect(currentPage) {
        activeBeat = 0
        delay(120)
        activeBeat = 1
        delay(180)
        activeBeat = 2
        delay(180)
        activeBeat = 3
    }

    Surface(
        modifier = modifier
            .fillMaxSize()
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = {},
            ),
        color = MaterialTheme.colorScheme.background,
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            // 顶部品牌标 + 步进胶囊指示器 + 跳过按钮
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Image(
                        painter = painterResource(id = R.drawable.ic_splash_kairos),
                        contentDescription = null,
                        modifier = Modifier
                            .size(28.dp)
                            .clip(CircleShape),
                    )
                    Text(
                        text = "Kairos 指南",
                        style = MaterialTheme.typography.titleSmallEmphasized,
                    )
                }

                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    repeat(OnboardingSlides.size) { index ->
                        val selected = index == currentPage
                        val width by animateDpAsState(
                            targetValue = if (selected) 24.dp else 7.dp,
                            animationSpec = MaterialTheme.motionScheme.fastSpatialSpec(),
                            label = "dot_width_$index",
                        )
                        val dotColor by animateColorAsState(
                            targetValue = if (selected) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.surfaceVariant
                            },
                            animationSpec = MaterialTheme.motionScheme.defaultEffectsSpec(),
                            label = "dot_color_$index",
                        )
                        Box(
                            modifier = Modifier
                                .height(7.dp)
                                .width(width)
                                .clip(CircleShape)
                                .background(dotColor)
                                .clickable {
                                    scope.launch { pagerState.animateScrollToPage(index) }
                                }
                        )
                    }
                }

                TextButton(onClick = onFinish) {
                    Text(if (isLastPage) "关闭" else "跳过")
                }
            }

            // 中央 PPT 幻灯片舞台（支持左右滑动 + 点击卡片直接切换下一页）
            HorizontalPager(
                state = pagerState,
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
            ) { page ->
                val slide = OnboardingSlides[page]
                val isCurrent = page == currentPage
                val stageBeat = if (isCurrent) activeBeat else 3

                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                        .padding(vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(18.dp, Alignment.CenterVertically),
                ) {
                    // 动态可点击演示舞台卡片（点击直接推进到下一张 PPT）
                    Surface(
                        onClick = {
                            if (!isLastPage) {
                                scope.launch { pagerState.animateScrollToPage(currentPage + 1) }
                            } else {
                                onGoToProviders()
                            }
                        },
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(28.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        border = BorderStroke(
                            1.dp,
                            MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f),
                        ),
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(20.dp),
                            verticalArrangement = Arrangement.spacedBy(16.dp),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Surface(
                                    shape = CircleShape,
                                    color = MaterialTheme.colorScheme.primaryContainer,
                                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                                ) {
                                    Text(
                                        text = slide.tag,
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp),
                                        style = MaterialTheme.typography.labelMedium,
                                    )
                                }
                                if (!isLastPage) {
                                    Text(
                                        text = "轻触画面切换 →",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }

                            AnimatedContent(
                                targetState = page,
                                transitionSpec = {
                                    (fadeIn(tween(260)) + slideInHorizontally(tween(260)) { it / 8 } + scaleIn(
                                        initialScale = 0.96f,
                                        animationSpec = tween(260),
                                    )) togetherWith (fadeOut(tween(180)) + slideOutHorizontally(tween(180)) { -it / 8 })
                                },
                                label = "ppt_stage_content",
                            ) { animPage ->
                                PptDiagramStage(
                                    page = animPage,
                                    beat = stageBeat,
                                )
                            }
                        }
                    }

                    // 标题与精炼说明区
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 4.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = slide.title,
                            style = MaterialTheme.typography.headlineSmallEmphasized,
                            fontWeight = FontWeight.Bold,
                        )
                        Text(
                            text = slide.subtitle,
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.primary,
                        )
                        Text(
                            text = slide.description,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            lineHeight = 22.sp,
                        )
                    }
                }
            }

            // 底部控制栏
            if (isLastPage) {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Button(
                        onClick = onGoToProviders,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(52.dp),
                        shape = CircleShape,
                    ) {
                        Icon(
                            imageVector = HugeIcons.Sparkles,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(Modifier.width(8.dp))
                        Text("去添加提供商并配置 3 个模型")
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        FilledTonalButton(
                            onClick = {
                                scope.launch { pagerState.animateScrollToPage(currentPage - 1) }
                            },
                            modifier = Modifier.weight(1f),
                            shape = CircleShape,
                        ) {
                            Icon(HugeIcons.ArrowLeft01, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("上一页")
                        }
                        TextButton(
                            onClick = onFinish,
                            modifier = Modifier.weight(1f),
                        ) {
                            Text("先逛逛聊天页")
                        }
                    }
                }
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    FilledTonalButton(
                        onClick = {
                            scope.launch { pagerState.animateScrollToPage((currentPage - 1).coerceAtLeast(0)) }
                        },
                        enabled = currentPage > 0,
                        shape = CircleShape,
                    ) {
                        Icon(HugeIcons.ArrowLeft01, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("上一页")
                    }

                    Button(
                        onClick = {
                            scope.launch { pagerState.animateScrollToPage(currentPage + 1) }
                        },
                        shape = CircleShape,
                    ) {
                        Text("下一步")
                        Spacer(Modifier.width(6.dp))
                        Icon(HugeIcons.ArrowRight01, contentDescription = null, modifier = Modifier.size(18.dp))
                    }
                }
            }
        }
    }
}

@Composable
private fun PptDiagramStage(
    page: Int,
    beat: Int,
) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        when (page) {
            0 -> {
                PptRoleRow(
                    index = "01",
                    icon = HugeIcons.Sparkles,
                    title = "原生 RikkaHub 基因 · 独立双开",
                    detail = "完整保留纯净 Compose 手感，独立包名可与原版共存",
                    highlighted = beat >= 1,
                    accent = MaterialTheme.colorScheme.primary,
                )
                PptRoleRow(
                    index = "02",
                    icon = HugeIcons.Database02,
                    title = "官方备份直接导入 · 无痛迁移",
                    detail = "原版 RikkaHub 备份可在「备份与恢复」直接还原",
                    highlighted = beat >= 2,
                    accent = MaterialTheme.colorScheme.secondary,
                )
                PptRoleRow(
                    index = "03",
                    icon = HugeIcons.Idea01,
                    title = "支持导出上游兼容备份 · 绝不锁死",
                    detail = "随时一键导出官方 RikkaHub 可直接导入的兼容档案",
                    highlighted = beat >= 3,
                    accent = MaterialTheme.colorScheme.tertiary,
                )
            }

            1 -> {
                PptRoleRow(
                    index = "01",
                    icon = HugeIcons.Idea01,
                    title = "第一阶 · 1 把 Key 零门槛先聊",
                    detail = "任意平台填入 LLM Key 并选主对话模型即可开聊",
                    highlighted = beat >= 1,
                    accent = MaterialTheme.colorScheme.primary,
                )
                PptRoleRow(
                    index = "02",
                    icon = HugeIcons.Database02,
                    title = "第二阶 · 三模型分工长线记忆",
                    detail = "Chat + Embedding + Decision，不失忆且保缓存",
                    highlighted = beat >= 2,
                    accent = MaterialTheme.colorScheme.secondary,
                )
                PptRoleRow(
                    index = "03",
                    icon = HugeIcons.Sparkles,
                    title = "第三阶 · 全谷歌免费终极双路线",
                    detail = "AIS 多项目免费号池 / Gemini App + Gemini Notebook",
                    highlighted = beat >= 3,
                    accent = MaterialTheme.colorScheme.tertiary,
                )
            }

            2 -> {
                PptRoleRow(
                    index = "01",
                    icon = HugeIcons.BubbleChat,
                    title = "主对话模型 · 灵魂与逻辑核心",
                    detail = "Claude / Gemini / DeepSeek 等主力大模型",
                    highlighted = true,
                    accent = MaterialTheme.colorScheme.primary,
                )
                AnimatedVisibility(
                    visible = beat >= 1,
                    enter = fadeIn(tween(260)) + slideInVertically(tween(260)) { it / 4 },
                ) {
                    Surface(
                        shape = RoundedCornerShape(18.dp),
                        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            modifier = Modifier.padding(14.dp),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(
                                imageVector = HugeIcons.Idea01,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                            )
                            Text(
                                text = "把高智商窗口完全留给叙事演绎、角色扮演与 MCP/工作区工具调用。",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                        }
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    PptMiniPill(text = "02 Embedding · 一阶段粗召回", modifier = Modifier.weight(1f), active = false)
                    PptMiniPill(text = "03 Decision · 二阶段精排", modifier = Modifier.weight(1f), active = false)
                }
            }

            3 -> {
                PptRoleRow(
                    index = "02",
                    icon = HugeIcons.Database02,
                    title = "向量嵌入模型 · Stage 1 海选",
                    detail = "topics 档案 + 溢出窗口早年历史 → VEC1 缓存",
                    highlighted = true,
                    accent = MaterialTheme.colorScheme.secondary,
                )
                AnimatedVisibility(
                    visible = beat >= 1,
                    enter = fadeIn(tween(260)) + slideInVertically(tween(260)) { it / 4 },
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        PptMiniPill(text = "记忆档案切片", modifier = Modifier.weight(1f), active = beat >= 1)
                        PptMiniPill(text = "早期对话兜底", modifier = Modifier.weight(1f), active = beat >= 2)
                        PptMiniPill(text = "本地毫秒召回", modifier = Modifier.weight(1f), active = beat >= 3)
                    }
                }
                Text(
                    text = "无嵌入模型时会自动走本地词法相关性兜底，配好云端嵌入后召回质量质变。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            4 -> {
                PptRoleRow(
                    index = "03",
                    icon = HugeIcons.Sparkles,
                    title = "决策重排模型 · Stage 2 裁决 + 缓存护盾",
                    detail = "推荐 gemini-decision-1（单前向打分）或轻量模型",
                    highlighted = true,
                    accent = MaterialTheme.colorScheme.tertiary,
                )
                AnimatedVisibility(
                    visible = beat >= 1,
                    enter = fadeIn(tween(260)) + slideInVertically(tween(260)) { it / 4 },
                ) {
                    Surface(
                        shape = RoundedCornerShape(18.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            PptMiniPill(
                                text = "1. 头部设定 & core.md 🔒 字节级不变 · 前缀缓存 100% 命中",
                                modifier = Modifier.fillMaxWidth(),
                                active = beat >= 1,
                            )
                            PptMiniPill(
                                text = "2. Decision 剔除伪相关记忆 → 仅将 Top-6 从尾部注入 ✨",
                                modifier = Modifier.fillMaxWidth(),
                                active = beat >= 2,
                            )
                            PptMiniPill(
                                text = "3. 你的最新输入 💬 逻辑不断档 · 长叙事极其省钱",
                                modifier = Modifier.fillMaxWidth(),
                                active = beat >= 3,
                            )
                        }
                    }
                }
            }

            5 -> {
                PptRoleRow(
                    index = "A",
                    icon = HugeIcons.Sparkles,
                    title = "Google AI Studio · 多项目免费号池",
                    detail = "全谷歌生态零成本配齐三模型 API",
                    highlighted = true,
                    accent = MaterialTheme.colorScheme.primary,
                )
                AnimatedVisibility(
                    visible = beat >= 1,
                    enter = fadeIn(tween(260)) + slideInVertically(tween(260)) { it / 4 },
                ) {
                    Surface(
                        shape = RoundedCornerShape(18.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            PptMiniPill(
                                text = "单独立项目每日：Hydrogen(20) + 3.8(20) + 3.6(20) + Emb2(1K) + Dec1(10K)",
                                modifier = Modifier.fillMaxWidth(),
                                active = beat >= 1,
                            )
                            PptMiniPill(
                                text = "避坑铁律：必须「创建新项目」每项目 1 把 Key，同项目多 Key 共享无效",
                                modifier = Modifier.fillMaxWidth(),
                                active = beat >= 2,
                            )
                            PptMiniPill(
                                text = "自动调度：跨 Key 轮询强模型优先（Hydrogen→3.8→3.6）· 3.5fl/Emb/Dec 锁前 2 把",
                                modifier = Modifier.fillMaxWidth(),
                                active = beat >= 3,
                            )
                        }
                    }
                }
            }

            else -> {
                val uriHandler = LocalUriHandler.current
                val toaster = LocalToaster.current
                Surface(
                    shape = RoundedCornerShape(20.dp),
                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Icon(
                                imageVector = HugeIcons.Idea01,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                            )
                            Text(
                                text = "终极路线 B · 原生绿色全家桶",
                                style = MaterialTheme.typography.titleSmallEmphasized,
                            )
                        }
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                        PptCheckStep(number = "1", text = "Gemini Notebook 导入小说/世界观 → 提炼关系网、锚点与大纲", visible = beat >= 1)
                        PptCheckStep(number = "2", text = "Gemini App / Gem 直接挂载 Gemini Notebook 作为 Source", visible = beat >= 2)
                        PptCheckStep(number = "✓", text = "开聊仅需 1~2 句定调：0 反代、零维护、原生满血体验", visible = beat >= 3)
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    val links = listOf(
                        "AI Studio" to "https://aistudio.google.com/apikey",
                        "Gemini App" to "https://gemini.google.com/",
                        "Gemini Notebook" to "https://notebooklm.google.com/",
                    )
                    links.forEach { (label, url) ->
                        OutlinedButton(
                            onClick = {
                                runCatching { uriHandler.openUri(url) }
                                    .onFailure { toaster.show("无法打开浏览器: ${it.message}", type = ToastType.Error) }
                            },
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
                            modifier = Modifier.weight(1f),
                        ) {
                            Text(label, maxLines = 1, style = MaterialTheme.typography.labelMedium)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PptRoleRow(
    index: String,
    icon: ImageVector,
    title: String,
    detail: String,
    highlighted: Boolean,
    accent: Color,
) {
    val containerColor by animateColorAsState(
        targetValue = if (highlighted) {
            accent.copy(alpha = 0.14f)
        } else {
            MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.55f)
        },
        animationSpec = MaterialTheme.motionScheme.defaultEffectsSpec(),
        label = "ppt_row_bg_$index",
    )
    val borderColor by animateColorAsState(
        targetValue = if (highlighted) accent.copy(alpha = 0.55f) else Color.Transparent,
        animationSpec = MaterialTheme.motionScheme.defaultEffectsSpec(),
        label = "ppt_row_border_$index",
    )

    Surface(
        shape = RoundedCornerShape(18.dp),
        color = containerColor,
        border = BorderStroke(1.dp, borderColor),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(38.dp)
                    .background(
                        color = if (highlighted) accent else MaterialTheme.colorScheme.surfaceVariant,
                        shape = CircleShape,
                    ),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    modifier = Modifier.size(19.dp),
                    tint = if (highlighted) Color.White else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = index,
                        style = MaterialTheme.typography.labelMedium,
                        color = if (highlighted) accent else MaterialTheme.colorScheme.onSurfaceVariant,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleSmallEmphasized,
                    )
                }
                Text(
                    text = detail,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun PptMiniPill(
    text: String,
    active: Boolean,
    modifier: Modifier = Modifier,
) {
    val bg by animateColorAsState(
        targetValue = if (active) {
            MaterialTheme.colorScheme.secondaryContainer
        } else {
            MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.6f)
        },
        animationSpec = MaterialTheme.motionScheme.defaultEffectsSpec(),
        label = "mini_pill_bg",
    )
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(12.dp),
        color = bg,
    ) {
        Text(
            text = text,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
            style = MaterialTheme.typography.labelMedium,
            textAlign = TextAlign.Center,
            color = if (active) {
                MaterialTheme.colorScheme.onSecondaryContainer
            } else {
                MaterialTheme.colorScheme.onSurfaceVariant
            },
        )
    }
}

@Composable
private fun PptCheckStep(
    number: String,
    text: String,
    visible: Boolean,
) {
    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(tween(240)) + slideInHorizontally(tween(240)) { -it / 6 },
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(22.dp)
                    .background(MaterialTheme.colorScheme.primary, CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                if (number == "✓") {
                    Icon(
                        imageVector = HugeIcons.Tick01,
                        contentDescription = null,
                        modifier = Modifier.size(13.dp),
                        tint = MaterialTheme.colorScheme.onPrimary,
                    )
                } else {
                    Text(
                        text = number,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onPrimary,
                        fontWeight = FontWeight.Bold,
                    )
                }
            }
            Text(
                text = text,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurface,
            )
        }
    }
}

/**
 * 累计启动满 10 次后弹出一次的 GitHub Star 邀请框（只打扰一次，关闭或跳转即永久记住）。
 */
@Composable
fun GithubStarDialog(
    launchCount: Int,
    onStar: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = {
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .background(MaterialTheme.colorScheme.primaryContainer, CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = HugeIcons.Github,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onPrimaryContainer,
                    modifier = Modifier.size(24.dp),
                )
            }
        },
        title = {
            Text(
                text = "第 $launchCount 次打开 Kairos 了",
                textAlign = TextAlign.Center,
            )
        },
        text = {
            Text(
                text = "如果 Kairos 的现代化 RP 理念与三模型协作记忆系统合你胃口，欢迎去 GitHub 给仓库点一颗免费的 Star！",
                style = MaterialTheme.typography.bodyMedium,
            )
        },
        confirmButton = {
            Button(
                onClick = onStar,
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.primary,
                ),
            ) {
                Text("去点个 Star")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("下次再说")
            }
        },
    )
}
