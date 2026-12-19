package me.rerere.rikkahub.ui.components.onboarding

import android.graphics.BitmapFactory
import android.graphics.BitmapShader
import android.graphics.Paint
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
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
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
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
import kotlin.math.exp
import kotlin.math.min
import kotlin.math.pow

private val PureObsidianBackdrop = Color(0xFF000000)
private const val KAIROS_SPLASH_DURATION_SEC = 2.42f

private const val KAIROS_SPLASH_AGSL = """
uniform shader arcTex;
uniform float2 uRes;
uniform float2 uTexSize;
uniform float uTime;

const float SX = 0.5000;
const float SY = 0.4954;
const float SLOPE_DX_DY = -0.50858;
const float RAD_TO_DEG = 57.2957795;

struct ArcGeom {
    float dIn;
    float dOut;
    float wCross;
    float uLen;
    float sdf;
    float endMask;
};

float sstep(float e0, float e1, float x) {
    float t = clamp((x - e0) / (e1 - e0), 0.0, 1.0);
    return t * t * (3.0 - 2.0 * t);
}

float safePow(float x, float y) {
    return pow(max(abs(x), 1e-5), y);
}

float easeOutCubic(float x) {
    float c = clamp(x, 0.0, 1.0);
    float inv = 1.0 - c;
    return 1.0 - inv * inv * inv;
}

float easeOutBackSubtle(float x) {
    float c = clamp(x, 0.0, 1.0);
    float c1 = 0.75;
    float c3 = c1 + 1.0;
    float m = c - 1.0;
    return 1.0 + c3 * m * m * m + c1 * m * m;
}

float2 projectPlaneZ(float2 uv, float3 e1, float3 e2, float3 e3, float zLocal) {
    float D = 2.35;
    float rhsU = (D - zLocal * e3.z) * uv.x - D * zLocal * e3.x;
    float rhsV = (D - zLocal * e3.z) * uv.y - D * zLocal * e3.y;
    float a11 = D * e1.x + uv.x * e1.z;
    float a12 = D * e2.x + uv.x * e2.z;
    float a21 = D * e1.y + uv.y * e1.z;
    float a22 = D * e2.y + uv.y * e2.z;
    float det = a11 * a22 - a12 * a21;
    if (abs(det) < 1e-5) {
        det = 1e-5;
    }
    return float2(
        (rhsU * a22 - rhsV * a12) / det + SX,
        (a11 * rhsV - a21 * rhsU) / det + SY
    );
}

ArcGeom evalArcGeom(float2 p) {
    bool isLeft = (p.x - SX - SLOPE_DX_DY * (p.y - SY)) < 0.0;
    float dIn;
    float dOut;
    float uLen;
    if (isLeft) {
        dIn = 0.3382 - length(p - float2(0.1390, 0.4120));
        dOut = length(p - float2(0.0707, 0.3949)) - 0.3473;
        float angL = atan(p.y - 0.4120, p.x - 0.1390) * RAD_TO_DEG;
        uLen = (angL - (-48.0)) / (73.0 - (-48.0));
    } else {
        dIn = 0.3260 - length(p - float2(0.8439, 0.5951));
        dOut = length(p - float2(0.9010, 0.6096)) - 0.3240;
        float angR = atan(p.y - 0.5951, p.x - 0.8439) * RAD_TO_DEG;
        if (angR < 0.0) angR += 360.0;
        uLen = (angR - 128.0) / (255.0 - 128.0);
    }
    ArcGeom g;
    g.dIn = dIn;
    g.dOut = dOut;
    g.wCross = clamp(dIn / max(dIn + dOut, 1e-4), 0.0, 1.0);
    g.uLen = uLen;
    g.sdf = min(dIn, dOut);
    g.endMask = sstep(-0.02, 0.14, uLen) * (1.0 - sstep(0.86, 1.02, uLen));
    return g;
}

half4 main(float2 fragCoord) {
    float t = uTime;
    float overlayAlpha = 1.0 - sstep(1.98, 2.38, t);
    if (overlayAlpha <= 0.001) {
        return half4(0.0);
    }

    float minDim = min(uRes.x, uRes.y);
    float stagePx = minDim * 1.05;
    float pxScale = minDim / 432.0;
    float2 center = float2(uRes.x * 0.5, uRes.y * 0.485);

    // 1. 全程不断气 C1 镜头推进 + 强化 30° 3D 翻身展面
    float tWarp = 1.76;
    float scale = 1.0;
    if (t <= tWarp) {
        float p = t / tWarp;
        scale = 0.87 + 0.20 * (0.60 * p + 0.40 * safePow(p, 1.55));
    } else {
        float dt = t - tWarp;
        float u = min(dt / 0.62, 1.0);
        scale = 1.07 + 0.118 * dt + 14.5 * safePow(u, 3.35);
    }

    float tiltYaw = 0.0;
    float tiltPitch = 0.0;
    if (t < 0.86) {
        float k = t / 0.86;
        tiltYaw = 30.0 - 6.0 * k;
        tiltPitch = -13.0 + 3.0 * k;
    } else {
        float unfold = easeOutBackSubtle((t - 0.86) / 0.48);
        tiltYaw = 24.0 * (1.0 - unfold);
        tiltPitch = -10.0 * (1.0 - unfold);
    }

    float yawRad = tiltYaw / RAD_TO_DEG;
    float pitchRad = tiltPitch / RAD_TO_DEG;
    float cyR = cos(yawRad);
    float syR = sin(yawRad);
    float cxR = cos(pitchRad);
    float sxR = sin(pitchRad);
    float3 e1 = float3(cyR, 0.0, -syR);
    float3 e2 = float3(syR * sxR, cxR, cyR * sxR);
    float3 e3 = float3(syR * cxR, -sxR, cyR * cxR);

    float2 uv = (fragCoord - center) / (stagePx * scale);
    // 物理像素级 1px 抗锯齿步长（冲屏放大 15x 依然刀锋锐利）+ 等比基准线宽单位（适配 1.5K/2K 屏视觉一致）
    float aaStep = 1.0 / (stagePx * scale);
    float lineUnit = (minDim / 540.0) / (stagePx * scale);

    float2 pF = projectPlaneZ(uv, e1, e2, e3, 0.0);
    float2 pM = projectPlaneZ(uv, e1, e2, e3, -0.016);
    float2 pB = projectPlaneZ(uv, e1, e2, e3, -0.032);

    ArcGeom gF = evalArcGeom(pF);
    ArcGeom gM = evalArcGeom(pM);
    ArcGeom gB = evalArcGeom(pB);

    float distSparkF = length(pF - float2(SX, SY));
    float wireP = easeOutCubic(t / 0.44);
    float tIgnite = 0.86;
    float waveP = clamp((t - tIgnite) / 0.44, 0.0, 1.0);
    float waveR = safePow(waveP, 0.80) * 0.65;

    float metalReveal = (t > tIgnite) ? sstep(distSparkF - 0.012, distSparkF + 0.080, waveR) : 0.0;
    float forgeWaveGlow = exp(-safePow((distSparkF - waveR) / 0.032, 2.0))
        * sstep(tIgnite, tIgnite + 0.035, t)
        * (1.0 - sstep(1.22, 1.34, t));
    float wireRemain = (t > tIgnite) ? (1.0 - sstep(distSparkF + 0.008, distSparkF + 0.11, waveR)) : 1.0;

    float3 frame = float3(0.0);

    float frontSolid = sstep(-aaStep * 0.9, aaStep * 0.9, gF.sdf) * gF.endMask;
    float midSolid = sstep(-aaStep * 0.9, aaStep * 0.9, gM.sdf) * gM.endMask;
    float backSolid = sstep(-aaStep * 0.9, aaStep * 0.9, gB.sdf) * gB.endMask;
    float extrudeSide = clamp(max(midSolid, backSolid) - frontSolid, 0.0, 1.0);

    // 层 1A：3D 背面立体骨架线稿（冷钢青银，与前表面亮白金构成一眼可见的 3D 纵深）
    float startGain = sstep(0.0, 0.06, t);
    if (t > 0.005 && t < 1.36 && wireRemain > 0.001 && gB.uLen >= -0.02 && gB.uLen <= 1.02) {
        float wBack = lineUnit * 1.15;
        float backInLine = exp(-safePow(abs(gB.dIn) / wBack, 2.4));
        float backOutLine = exp(-safePow(abs(gB.dOut) / wBack, 2.4));
        float drawnB = sstep(wireP + 0.015, wireP - 0.015, gB.uLen);
        float endFadeB = clamp(gB.uLen / 0.09, 0.0, 1.0) * clamp((1.0 - gB.uLen) / 0.09, 0.0, 1.0);
        float backWire = (backInLine * 0.65 + backOutLine * 0.55) * drawnB * endFadeB * wireRemain * startGain * (1.0 - frontSolid * 0.65);
        frame += (backWire * (1.0 + forgeWaveGlow * 1.5)) * float3(0.52, 0.58, 0.72);
    }

    // 层 1B：真实 3D 金属实体侧壁（点火后露出的冷金立体厚度切面 + 锐利背面棱线）
    if (t > tIgnite && metalReveal > 0.001) {
        float sideRimGold = exp(-safePow(distSparkF / 0.28, 2.0));
        float3 sideCol = mix(float3(0.34, 0.36, 0.42), float3(0.96, 0.82, 0.52), sideRimGold);
        float backEdgeSharp = exp(-safePow(abs(gB.sdf) / (lineUnit * 1.1), 2.4)) * gB.endMask * (1.0 - frontSolid);
        float3 sideRgb = (extrudeSide * sideCol * 0.92 + backEdgeSharp * float3(0.85, 0.80, 0.68) * 0.75) * metalReveal;
        frame += sideRgb * (1.0 + forgeWaveGlow * 1.2);
    }

    // 层 2：无限分辨率前表面拉丝钛黑金属 + 瑞士腕表级双倒角亮棱
    if (t > tIgnite && metalReveal > 0.001 && (frontSolid > 0.001 || gF.endMask > 0.001)) {
        float texValid = (pF.x >= 0.0 && pF.x <= 1.0 && pF.y >= 0.0 && pF.y <= 1.0) ? 1.0 : 0.0;
        float3 texCol = float3(arcTex.eval(clamp(pF, 0.0, 1.0) * uTexSize).rgb) * texValid;

        // 屏幕原生分辨率超清顺弧拉丝微纹（冲屏放大 15x 依旧丝丝锋利不糊）
        float brushed = 0.50 * sin(gF.wCross * 135.0 + gF.uLen * 2.5)
            + 0.32 * sin(gF.wCross * 290.0 - gF.uLen * 4.0)
            + 0.18 * sin(gF.wCross * 520.0 + gF.uLen * 6.0);
        float brushedMul = 1.0 + 0.14 * brushed;

        // 内外解析倒角高光棱边（Bevel Specular Edge）
        float innerBevel = exp(-safePow(abs(gF.dIn - lineUnit * 1.2) / (lineUnit * 1.35), 2.2)) * gF.endMask;
        float outerBevel = exp(-safePow(abs(gF.dOut - lineUnit * 1.1) / (lineUnit * 1.25), 2.2)) * gF.endMask;
        float nearSpark = exp(-safePow(distSparkF / 0.26, 2.0));
        float3 innerBevelCol = mix(float3(0.82, 0.74, 0.56), float3(1.00, 0.92, 0.72), nearSpark) * (0.42 + 0.85 * nearSpark);
        float3 outerBevelCol = float3(0.62, 0.66, 0.76) * 0.42;

        float crownSheen = exp(-safePow((gF.wCross - 0.32) / 0.24, 2.0)) * 0.10 * frontSolid;
        float sheenR = ((t - 1.24) / 0.56) * 0.64;
        float sheenBand = exp(-safePow((distSparkF - sheenR) / 0.065, 2.0))
            * sstep(1.24, 1.34, t)
            * (1.0 - sstep(1.66, 1.80, t));

        float3 baseMetal = (texCol * brushedMul + crownSheen * float3(0.9, 0.88, 0.82)) * frontSolid;
        float3 bevelRgb = innerBevel * innerBevelCol + outerBevel * outerBevelCol;

        float rimPulse = 0.25 + 0.80 * exp(-safePow((t - 0.94) / 0.085, 2.0)) + 0.95 * exp(-safePow((t - 1.78) / 0.08, 2.0));
        float3 forgeSheen = baseMetal * (forgeWaveGlow * 1.15 + sheenBand * 0.52) * float3(1.18, 1.03, 0.80);
        float3 bevelBoost = bevelRgb * (1.0 + forgeWaveGlow * 1.4 + rimPulse * 0.35 * nearSpark);

        float3 frontMetalRgb = (baseMetal + bevelBoost + forgeSheen) * metalReveal;
        frame = frame * (1.0 - frontSolid * metalReveal) + frontMetalRgb;
    }

    // 层 3：刀锋级前表面矢量线稿 + 5 根根根分明顺弧精工弦线
    if (t > 0.005 && t < 1.36 && wireRemain > 0.001 && gF.uLen >= -0.02 && gF.uLen <= 1.02) {
        float tipActive = (1.0 - sstep(0.38, 0.50, t)) * startGain;
        float drawnF = sstep(wireP + 0.015, wireP - 0.015, gF.uLen);
        float endFadeF = clamp(gF.uLen / 0.09, 0.0, 1.0) * clamp((1.0 - gF.uLen) / 0.09, 0.0, 1.0);
        float forgeBoost = 1.0 + forgeWaveGlow * 1.55;

        float wIn = lineUnit * 1.55;
        float wOut = lineUnit * 1.30;
        float inCore = exp(-safePow(abs(gF.dIn) / wIn, 2.8)) * 1.30;
        float inHalo = exp(-safePow(abs(gF.dIn) / (wIn * 2.6), 2.0)) * 0.16;
        float outCore = exp(-safePow(abs(gF.dOut) / wOut, 2.8)) * 1.20;
        float outHalo = exp(-safePow(abs(gF.dOut) / (wOut * 2.5), 2.0)) * 0.14;

        float tipIn = exp(-safePow((gF.uLen - wireP) / 0.04, 2.0)) * exp(-safePow(abs(gF.dIn) / (wIn * 2.2), 2.0)) * tipActive;
        float tipOut = exp(-safePow((gF.uLen - wireP) / 0.04, 2.0)) * exp(-safePow(abs(gF.dOut) / (wOut * 2.2), 2.0)) * tipActive;

        frame += ((inCore + inHalo) * drawnF * endFadeF * wireRemain * startGain * forgeBoost) * float3(1.0, 0.95, 0.82);
        frame += ((outCore + outHalo) * drawnF * endFadeF * wireRemain * startGain * forgeBoost) * float3(0.88, 0.92, 1.00);
        frame += ((tipIn + tipOut) * endFadeF * 1.25) * float3(1.0, 0.99, 0.95);

        if (t > 0.34 && gF.sdf >= -aaStep * 0.5 && gF.endMask > 0.02) {
            float arcThick = max(gF.dIn + gF.dOut, 1e-4);
            float wStrandNorm = max((lineUnit * 1.05) / arcThick, 0.014);
            float endFadeBand = clamp(gF.uLen / 0.10, 0.0, 1.0) * clamp((1.0 - gF.uLen) / 0.10, 0.0, 1.0);
            float forgeMul = 1.0 + forgeWaveGlow * 1.65;
            for (int i = 0; i < 5; i++) {
                float fi = float(i);
                float sp = 0.17 + fi * 0.165;
                float rank = 2.0 - abs(fi - 2.0);
                float t0 = 0.36 + rank * 0.12;
                float spProg = easeOutCubic((t - t0) / 0.24);
                if (spProg > 0.001) {
                    float dirU = (i == 0 || i == 2 || i == 4) ? gF.uLen : (1.0 - gF.uLen);
                    float sCore = exp(-safePow(abs(gF.wCross - sp) / wStrandNorm, 2.6));
                    float sDrawn = sstep(spProg + 0.02, spProg - 0.02, dirU);
                    float sTip = exp(-safePow((dirU - spProg) / 0.045, 2.0)) * (1.0 - sstep(t0 + 0.20, t0 + 0.27, t));
                    float kGold = 1.0 - sp;
                    float3 sCol = mix(float3(0.84, 0.88, 0.98), float3(1.0, 0.93, 0.76), kGold);
                    float sAmp = sCore * (0.88 * sDrawn + 0.90 * sTip) * endFadeBand * wireRemain * forgeMul;
                    frame += sAmp * sCol;
                }
            }
        }
    }

    // 层 4：左下 -> 右上 `/` 刀锋锐利光束
    if (t >= 0.78) {
        float bp = clamp((t - 0.78) / 0.18, 0.0, 1.0);
        float bpEased = safePow(bp, 0.72);
        float yBot = uRes.y + 60.0 * pxScale;
        float yTop = -60.0 * pxScale;
        float xBot = center.x + SLOPE_DX_DY * (yBot - center.y);
        float xTop = center.x + SLOPE_DX_DY * (yTop - center.y);

        float2 seg = float2(xTop - xBot, yTop - yBot);
        float vLen = length(seg);
        float2 uDir = seg / vLen;

        float2 rel = fragCoord - float2(xBot, yBot);
        float sAlong = dot(rel, uDir);
        float dPerp = abs(rel.x * (-uDir.y) + rel.y * uDir.x) / pxScale;

        float headS = bpEased * vLen;
        float inBeam = sstep(headS + 14.0 * pxScale, headS - 6.0 * pxScale, sAlong)
            * sstep(-20.0 * pxScale, 80.0 * pxScale, sAlong);
        float headTip = exp(-safePow((sAlong - headS) / (24.0 * pxScale), 2.0))
            * exp(-safePow(dPerp / 3.2, 2.0))
            * (1.0 - sstep(0.92, 1.04, t));

        float ignitePulse = exp(-safePow((t - 0.88) / 0.085, 2.0));
        float warpPulse = exp(-safePow((t - 1.78) / 0.105, 2.0));
        float beamIntensity = 0.45 + 0.95 * ignitePulse + 0.95 * warpPulse;

        float distAlongCenter = abs((fragCoord.y - center.y) / (uRes.y * 0.42));
        float axialFalloff = exp(-safePow(distAlongCenter, 1.8) * max(1.35 - 0.95 * (ignitePulse + warpPulse), 0.08));

        float beamW = 1.0 + 0.48 * warpPulse + 0.30 * sstep(1.76, 2.15, t);
        float coreLine = exp(-safePow(dPerp / (0.80 * beamW), 2.2)) * inBeam;
        float haloLine = exp(-safePow(dPerp / (3.4 * beamW), 2.0)) * inBeam * 0.36;
        float wideGlow = exp(-safePow(dPerp / (12.0 * beamW), 2.0)) * inBeam * (0.09 + 0.14 * (ignitePulse + warpPulse));

        float beamFade = 1.0 - sstep(1.96, 2.28, t);
        float3 beamRgb = (coreLine * 1.18 + headTip * 1.25) * float3(1.0, 0.99, 0.96)
            + (haloLine + wideGlow) * float3(1.0, 0.85, 0.56);
        frame += beamRgb * (beamIntensity * axialFalloff * beamFade);
    }

    // 层 5：中心暖金奇点（锐利炽白核 + 克制暖金晕）
    float emerge = sstep(0.70, 0.83, t) * 0.45;
    float igniteBurst = sstep(0.84, 0.91, t) * 0.65 + exp(-safePow((t - 0.88) / 0.068, 2.0)) * 0.95;
    float warpBurst = exp(-safePow((t - 1.78) / 0.082, 2.0)) * 1.15;
    float sparkFade = 1.0 - sstep(1.86, 2.14, t);
    float sparkEnergy = (emerge + igniteBurst + warpBurst) * sparkFade;

    if (sparkEnergy > 0.002) {
        float sRadScale = safePow(scale, 0.55) * (0.65 + 0.35 * sstep(0.70, 0.92, t));
        float2 dScVec = (fragCoord - center) / pxScale;
        float dSc = length(dScVec);

        float core = exp(-safePow(dSc / max(3.6 * sRadScale, 0.5), 2.4));
        float mid = exp(-safePow(dSc / max(11.5 * sRadScale, 1.0), 1.8)) * 0.68;
        float halo = exp(-safePow(dSc / max(36.0 * sRadScale, 1.0), 1.5)) * 0.24;

        float flashK = exp(-safePow((t - 0.88) / 0.068, 2.0)) + exp(-safePow((t - 1.78) / 0.08, 2.0));
        float anamorphic = exp(-safePow(abs(dScVec.y) / (1.25 * sRadScale), 2.0))
            * exp(-safePow(abs(dScVec.x) / (42.0 * (0.25 + flashK)), 2.0))
            * (0.08 + 0.58 * flashK);

        float3 sparkRgb = core * 1.28 * float3(1.0, 0.99, 0.95)
            + mid * float3(1.0, 0.87, 0.58)
            + halo * float3(0.96, 0.76, 0.42)
            + anamorphic * float3(1.0, 0.92, 0.74);
        frame += sparkRgb * sparkEnergy;
    }

    frame = clamp(frame / (1.0 + 0.20 * frame), 0.0, 1.0);
    return half4(half3(frame * overlayAlpha), half(overlayAlpha));
}
"""

private fun splashSmoothstep(e0: Float, e1: Float, x: Float): Float {
    val t = ((x - e0) / (e1 - e0)).coerceIn(0f, 1f)
    return t * t * (3f - 2f * t)
}

private fun splashEaseOutCubic(x: Float): Float {
    val inv = 1f - x.coerceIn(0f, 1f)
    return 1f - inv * inv * inv
}

/**
 * 冷启动电影级开屏（全程 2.42 秒，单连续时间轴 + Android 13+ AGSL RuntimeShader 120Hz 原生渲染）：
 * 1. 0.00s ~ 0.44s：18° 3D 侧倾视角下，纯粹镂空的高亮白金/冷银双轮廓矢量线稿对称勾勒成型
 * 2. 0.36s ~ 0.82s：弧内 5 根根根分明的顺弧精工弦线双向交替织密闭合，闭合刹那中心暖金奇点浮现
 * 3. 0.78s ~ 1.32s：左下→右上（/）锋利光束穿刺奇点瞬间点火，暖金光浪沿弧爆发把线稿锻造成 3D 拉丝钛黑金属并同步 3D 翻身展平
 * 4. 1.04s ~ 2.42s：原版完整标语「K A I R O S / 恰逢其时的记忆 · 只需 3 个模型」收敛浮现，随后光束与奇点二爆引领镜头无缝冲穿中央狭缝落入聊天页
 */
@Composable
fun KairosSplashOverlay(
    visible: Boolean,
    onFinished: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    if (!visible) return

    val context = LocalContext.current
    val timeline = remember { Animatable(0f) }

    LaunchedEffect(Unit) {
        // 先等首两帧落地并预热 GPU AGSL 管线，再留 120ms 越过 Android 系统冷启动窗口退场，
        // 确保人眼看到纯黑屏后严格从 t = 0.000s 第 0 像素起笔画线稿，不被冷启动吞掉前 0.3s
        withFrameNanos {}
        withFrameNanos {}
        delay(120)
        timeline.animateTo(
            targetValue = KAIROS_SPLASH_DURATION_SEC,
            animationSpec = tween(
                durationMillis = (KAIROS_SPLASH_DURATION_SEC * 1000f).toInt(),
                easing = LinearEasing,
            ),
        )
        onFinished()
    }

    val tSec = timeline.value

    // Android 13+ (API 33+) 原生 AGSL RuntimeShader，失败或旧版自动降级到 Canvas 兼容路径
    val shaderBundle = remember(context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            runCatching {
                val bmp = BitmapFactory.decodeResource(context.resources, R.drawable.kairos_splash_arcs)
                    ?: return@runCatching null
                val shader = RuntimeShader(KAIROS_SPLASH_AGSL).apply {
                    setInputShader(
                        "arcTex",
                        BitmapShader(bmp, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP),
                    )
                    setFloatUniform("uTexSize", bmp.width.toFloat(), bmp.height.toFloat())
                }
                val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    this.shader = shader
                }
                Triple(shader, paint, bmp)
            }.getOrNull()
        } else {
            null
        }
    }

    // 底部完整文案动画参数（与预览 1:1 同步：1.04s ~ 1.44s 收敛浮现，1.72s ~ 1.92s 随冲屏淡散）
    val capIn = splashSmoothstep(1.04f, 1.44f, tSec)
    val capOut = 1f - splashSmoothstep(1.72f, 1.92f, tSec)
    val captionAlpha = capIn * capOut
    val captionOffsetDp = if (tSec < 1.50f) (1f - splashEaseOutCubic((tSec - 1.04f) / 0.42f)) * 12f else 0f
    val captionTrackingExtra = if (tSec < 1.54f) (1f - splashEaseOutCubic((tSec - 1.04f) / 0.46f)) * 3.5f else 0f

    Box(
        modifier = modifier
            .fillMaxSize()
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = {},
            ),
        contentAlignment = Alignment.Center,
    ) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && shaderBundle != null) {
            val (runtimeShader, paint, _) = shaderBundle
            Canvas(modifier = Modifier.fillMaxSize()) {
                val curT = timeline.value
                runtimeShader.setFloatUniform("uRes", size.width, size.height)
                runtimeShader.setFloatUniform("uTime", curT)
                drawIntoCanvas { canvas ->
                    canvas.nativeCanvas.drawRect(0f, 0f, size.width, size.height, paint)
                }
            }
        } else {
            KairosSplashLegacyFallback(tSec = tSec)
        }

        // 完整保留原版核心标语（一字不删）
        if (captionAlpha > 0.002f) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .navigationBarsPadding()
                    .padding(bottom = 86.dp)
                    .graphicsLayer {
                        alpha = captionAlpha
                        translationY = captionOffsetDp.dp.toPx()
                    },
            ) {
                Text(
                    text = "K A I R O S",
                    color = Color(0xFFF6F1E6),
                    fontSize = 23.sp,
                    fontWeight = FontWeight.Light,
                    letterSpacing = (6f + captionTrackingExtra).sp,
                )
                Text(
                    text = "恰逢其时的记忆 · 只需 3 个模型",
                    color = Color(0xFFCAD0DE),
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }
    }
}

/**
 * Android 12 及以下（无 AGSL RuntimeShader）的连续时间轴降级兼容实现，同样遵循纯线稿 → 0.86s 点火 3D 翻身锻造 → 二爆穿屏。
 */
@Composable
private fun KairosSplashLegacyFallback(tSec: Float) {
    val overlayAlpha = 1f - splashSmoothstep(1.98f, 2.38f, tSec)
    val tWarp = 1.76f
    val scale = if (tSec <= tWarp) {
        val p = tSec / tWarp
        0.86f + 0.21f * (0.60f * p + 0.40f * p.pow(1.55f))
    } else {
        val dt = tSec - tWarp
        val u = (dt / 0.62f).coerceAtMost(1f)
        1.07f + 0.118f * dt + 14.5f * u.pow(3.35f)
    }
    val rotY = if (tSec < 0.86f) {
        18f - 4f * (tSec / 0.86f)
    } else {
        val p = ((tSec - 0.86f) / 0.44f).coerceIn(0f, 1f)
        14f * (1f - splashEaseOutCubic(p))
    }
    val wireP = splashEaseOutCubic(tSec / 0.44f)
    val metalAlpha = splashSmoothstep(0.86f, 1.24f, tSec)
    val wireAlpha = 1f - splashSmoothstep(0.90f, 1.26f, tSec)
    val sparkEnergy = (
        splashSmoothstep(0.70f, 0.83f, tSec) * 0.45f +
            splashSmoothstep(0.84f, 0.91f, tSec) * 0.65f +
            exp(-((tSec - 0.88f) / 0.07f).pow(2)).toFloat() * 0.85f +
            exp(-((tSec - 1.78f) / 0.085f).pow(2)).toFloat() * 1.0f
        ) * (1f - splashSmoothstep(1.86f, 2.14f, tSec))
    val beamP = ((tSec - 0.78f) / 0.18f).coerceIn(0f, 1f).pow(0.72f)
    val beamFade = 1f - splashSmoothstep(1.96f, 2.28f, tSec)

    Box(
        modifier = Modifier
            .fillMaxSize()
            .graphicsLayer { alpha = overlayAlpha }
            .background(PureObsidianBackdrop),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    scaleX = scale
                    scaleY = scale
                    rotationY = rotY
                    cameraDistance = 14f * density
                },
            contentAlignment = Alignment.Center,
        ) {
            Image(
                painter = painterResource(id = R.drawable.kairos_splash_arcs),
                contentDescription = "Kairos",
                contentScale = ContentScale.Fit,
                modifier = Modifier
                    .size(360.dp)
                    .graphicsLayer { alpha = metalAlpha },
            )
            Canvas(modifier = Modifier.fillMaxSize()) {
                val stagePx = min(size.width, size.height) * 1.05f
                val ox = size.width * 0.5f - 0.5000f * stagePx
                val oy = size.height * 0.485f - 0.4954f * stagePx
                if (wireAlpha > 0.005f) {
                    val strokeIn = Stroke(width = 1.6.dp.toPx(), cap = StrokeCap.Round)
                    val strokeOut = Stroke(width = 1.2.dp.toPx(), cap = StrokeCap.Round)
                    fun arc(cxN: Float, cyN: Float, rN: Float, a0: Float, a1: Float, c: Color, s: Stroke) {
                        val r = rN * stagePx
                        val cx = ox + cxN * stagePx
                        val cy = oy + cyN * stagePx
                        drawArc(
                            color = c,
                            startAngle = a0,
                            sweepAngle = (a1 - a0) * wireP,
                            useCenter = false,
                            topLeft = Offset(cx - r, cy - r),
                            size = Size(r * 2f, r * 2f),
                            alpha = wireAlpha,
                            style = s,
                        )
                    }
                    arc(0.1390f, 0.4120f, 0.3382f, -48f, 73f, Color(0xFFFFF2D1), strokeIn)
                    arc(0.0707f, 0.3949f, 0.3473f, -40f, 67f, Color(0xFFDBE5FA), strokeOut)
                    arc(0.8439f, 0.5951f, 0.3260f, 128f, 255f, Color(0xFFFFF2D1), strokeIn)
                    arc(0.9010f, 0.6096f, 0.3240f, 137f, 256f, Color(0xFFDBE5FA), strokeOut)
                }
            }
        }
        Canvas(modifier = Modifier.fillMaxSize()) {
            val sx = size.width * 0.5f
            val sy = size.height * 0.485f
            if (tSec >= 0.78f && beamFade > 0.005f) {
                val yStart = size.height + 60.dp.toPx()
                val yEnd = -60.dp.toPx()
                val startPt = Offset(sx + -0.50858f * (yStart - sy), yStart)
                val endPt = Offset(sx + -0.50858f * (yEnd - sy), yEnd)
                val curEnd = Offset(
                    startPt.x + (endPt.x - startPt.x) * beamP,
                    startPt.y + (endPt.y - startPt.y) * beamP,
                )
                val brush = Brush.linearGradient(
                    colors = listOf(Color(0x00F5DFAF), Color(0xFFF7E2B6), Color(0xFFFFFFFF), Color(0xFFF7E2B6), Color(0x00F5DFAF)),
                    start = startPt,
                    end = endPt,
                )
                drawLine(brush, startPt, curEnd, strokeWidth = 3.2.dp.toPx(), cap = StrokeCap.Round, alpha = 0.35f * beamFade)
                drawLine(brush, startPt, curEnd, strokeWidth = 1.15.dp.toPx(), cap = StrokeCap.Round, alpha = beamFade)
            }
            if (sparkEnergy > 0.005f) {
                val haloR = 32.dp.toPx() * sparkEnergy.coerceAtMost(1.5f)
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(Color(0xF0FFF8E4), Color(0x66F3C978), Color.Transparent),
                        center = Offset(sx, sy),
                        radius = haloR.coerceAtLeast(1f),
                    ),
                    radius = haloR,
                    center = Offset(sx, sy),
                    alpha = sparkEnergy.coerceIn(0f, 1f),
                )
                drawCircle(
                    color = Color(0xFFFFFDF7),
                    radius = 3.8.dp.toPx(),
                    center = Offset(sx, sy),
                    alpha = sparkEnergy.coerceIn(0f, 1f),
                )
            }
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
        description = "Kairos 基于开源项目 RikkaHub 的原生 Compose 架构打造，专注现代沉浸式 AI 角色扮演与长线记忆体验，彻底剔除冗余推广中转。支持直接导入官方 RikkaHub 备份无痛迁移，也支持在「设置 → 数据与存储 → 备份与恢复」一键导出上游 RikkaHub 兼容备份，你的数据始终完全属于你。",
    ),
    OnboardingSlide(
        tag = "02 / 07 · 第一阶：零门槛先聊",
        title = "第一阶：零门槛先聊\n1 把 Key 就能直接开演",
        subtitle = "不限平台 · 先把天聊起来",
        description = "刚装好 App 别被高阶参数吓到！先选任意一家你能拿到 Key 的平台（DeepSeek、硅基流动、OpenRouter、Google 等），在「设置 → AI 提供商与号池」填入 1 把 LLM Key 保存，再去「默认模型和提示词 → 主对话模型」选好聊天模型，就能立刻开聊。",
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
        subtitle = "推荐 gemini-embedding-2 · 长期设定 + 早期历史",
        description = "在云端把冷层设定（/topics 等）与溢出窗口的早年对话编码并持久化本地 VEC1 缓存。每一轮先毫秒级算出语义余弦相似度，捞出一阶段候选记忆池（未配时也自动降级词法召回）。",
    ),
    OnboardingSlide(
        tag = "05 / 07 · 第二阶：核心模型 03",
        title = "决策重排模型 (Decision)\n二阶段裁决 + 缓存护盾",
        subtitle = "推荐 gemini-decision-2 · 死保前缀缓存",
        description = "结合当前语境对一阶段候选池精准打分，滤除伪相关噪音后只将最切题的几段从尾部注入——头部 System Prompt 与 /core.md、/state.md 字节级不变，100% 死保云端 Prompt Caching 不被击穿。",
    ),
    OnboardingSlide(
        tag = "06 / 07 · 第三阶：终极谷歌路线 A",
        title = "AIS 免费 Key 真正香的三件套\n记忆与辅助零成本拉满",
        subtitle = "Embedding 2 (1K) · Decision 2 (10K) · 3.5 Lite (500)",
        description = "实事求是说：AI Studio 免费 Key 的主力对话模型（Helium / Hydrogen / 3.8 / 3.6）只有 5 RPM / 20 RPD，经常 429 撞墙且有封项目 API 权限的风险，平时很难当主力，顶多应急——主力对话建议用顺手的稳定渠道，也千万别拿主号去批量撸免费 Key。但免费 Key 真正封神的是这三个：Embedding 2（1,000 次/日）一阶段非对称向量海选、Decision 2（10,000 次/日）二阶段 48 候选分层精排裁决，加上一直稳能用的 3.5 Flash-Lite（500 次/日）自动生成标题与轻辅助，白嫖体验直接拉满！",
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

    BackHandler {
        onFinish()
    }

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
                    // 动态可点击演示舞台卡片（前几页轻触直接推进到下一张 PPT；末页展示免 API 路线 B，不误跳提供商）
                    val stageCardShape = RoundedCornerShape(28.dp)
                    val stageCardColor = MaterialTheme.colorScheme.surfaceContainerLow
                    val stageCardBorder = BorderStroke(
                        1.dp,
                        MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f),
                    )
                    val stageCardContent: @Composable () -> Unit = {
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
                    if (!isLastPage) {
                        Surface(
                            onClick = {
                                scope.launch { pagerState.animateScrollToPage(currentPage + 1) }
                            },
                            modifier = Modifier.fillMaxWidth(),
                            shape = stageCardShape,
                            color = stageCardColor,
                            border = stageCardBorder,
                            content = stageCardContent,
                        )
                    } else {
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = stageCardShape,
                            color = stageCardColor,
                            border = stageCardBorder,
                            content = stageCardContent,
                        )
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
                    detail = "原版 RikkaHub 备份可在「设置 → 数据与存储」直接还原",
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
                    detail = "AIS 免费辅助三件套 / Gemini App + Gemini Notebook",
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
                    detail = "推荐 gemini-embedding-2 · 档案与早年历史 → VEC1 缓存",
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
                    detail = "推荐 gemini-decision-2（单前向打分）或轻量模型",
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
                    title = "Google AI Studio · 免费辅助三件套封神",
                    detail = "Emb2 + Decision 2 + 3.5 Lite 稳到飞起，主力对话别硬指望免费 Key",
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
                                text = "强烈推荐：Embedding 2(1K/日) + Decision 2(10K/日) + 3.5 Lite(500/日 生成标题稳)",
                                modifier = Modifier.fillMaxWidth(),
                                active = beat >= 1,
                            )
                            PptMiniPill(
                                text = "实话提醒：主力免费 Key 仅 5 RPM / 20 RPD，易 429 且有封 API 权限风险，勿用主号硬撸",
                                modifier = Modifier.fillMaxWidth(),
                                active = beat >= 2,
                            )
                            PptMiniPill(
                                text = "应急号池可选：Helium→Hydrogen→3.8→3.6(各 20/日) · 3.5fl/Emb/Dec 锁前 2 把",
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
