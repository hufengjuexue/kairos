package me.rerere.rikkahub.ui.pages.chat

import android.graphics.BitmapFactory
import android.graphics.BitmapShader
import android.graphics.Paint
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import me.rerere.rikkahub.R
import kotlin.math.pow

private val KairosObsidian = Color(0xFF040507)
private val KairosWarmGold = Color(0xFFF6D28B)
private val KairosWarmGoldPeak = Color(0xFFFFF4DC)
private val KairosPlatinumBlue = Color(0xFFB4D2FF)
private val KairosPlatinumBluePeak = Color(0xFFEAF4FF)
private val KairosWarmGoldLight = Color(0xFF9A6700)
private val KairosPlatinumBlueLight = Color(0xFF1D56B8)

private const val KAIROS_PHASE_DURATION_SEC = 1.38f
private const val KAIROS_PHASE_COMMIT_SEC = 0.64f

/**
 * 与 Kairos 冷启动电影级开屏 100% 同源的 Android 13+ AGSL GPU RuntimeShader（120Hz 原生渲染 · 1.38 秒四幕因果交接）：
 * - 严格绑定物理左右对应关系：
 *   - 左弧 = CHRONOS（角色剧场 · 瑞士暖金琥珀）
 *   - 右弧 = KAIROS（Agent 工坊 · 铂银冰蓝电光）
 * - 四幕电影级光影叙事：
 *   1. 0.00s ~ 0.24s：纯黑曜石幕布丝滑合拢，3D 金属双弧侧倾亮相；此刻「旧弧」保持满亮余辉，「新弧」沉睡于暗黑哑光钛黑
 *   2. 0.22s ~ 0.50s：能量沿「旧弧」向中央奇点极速向心回吸（Drain Wave），同时 3D 双弧完成优雅陀螺仪翻面展平；旧弧缓缓沉暗
 *   3. 0.46s ~ 0.88s：能量灌满奇点瞬间引爆，刀锋 `/` 光束斩开时空狭缝，离心锻造光浪（Forge Wave）与 5 根精工弦线
 *      单向狂飙冲入「新弧」，将其锻造成璀璨的 3D 瑞士腕表级亮棱金属（旧弧克制暗沉陪衬，一暗一亮对比鲜明！）
 *      · 0.64s 波峰帧：全黑 100% 遮罩瞬间静默提交切页（0 闪白、0 掉帧）
 *   4. 0.86s ~ 1.38s：二爆脉冲 + 电影宽银幕横向变形光晕（Anamorphic Flare）+ C1 三阶冲穿中央狭缝（15.5x 刀锋抗锯齿）揭幕新世界
 */
private const val KAIROS_PHASE_AGSL = """
uniform shader arcTex;
uniform float2 uRes;
uniform float2 uTexSize;
uniform float uTime;
uniform float uToWorkshop;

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
    float isLeftF;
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
    float c1 = 0.68;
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
    g.isLeftF = isLeft ? 1.0 : 0.0;
    return g;
}

half4 main(float2 fragCoord) {
    float t = uTime;
    float fadeIn = sstep(0.0, 0.16, t);
    float fadeOut = 1.0 - sstep(1.04, 1.38, t);
    float overlayAlpha = fadeIn * fadeOut;
    if (overlayAlpha <= 0.001) {
        return half4(0.0);
    }

    float minDim = min(uRes.x, uRes.y);
    float stagePx = minDim * 1.06;
    float pxScale = minDim / 432.0;
    float2 center = float2(uRes.x * 0.5, uRes.y * 0.485);

    // 左弧专属色温（Chronos 暖金琥珀）与右弧专属色温（Kairos 铂蓝冷银）
    float3 leftTint = float3(1.00, 0.86, 0.56);
    float3 leftHot = float3(1.00, 0.94, 0.76);
    float3 leftSub = float3(0.95, 0.72, 0.38);

    float3 rightTint = float3(0.70, 0.86, 1.00);
    float3 rightHot = float3(0.90, 0.96, 1.00);
    float3 rightSub = float3(0.54, 0.70, 0.98);

    float dirSign = (uToWorkshop > 0.5) ? 1.0 : -1.0;
    float3 targetTint = mix(leftTint, rightTint, uToWorkshop);
    float3 targetHot = mix(leftHot, rightHot, uToWorkshop);
    float3 targetSub = mix(leftSub, rightSub, uToWorkshop);
    float3 sourceTint = mix(rightTint, leftTint, uToWorkshop);

    // 1. 全程 C1 镜头推进 + 0.86s 起冲穿中央狭缝（15.5x 物理像素抗锯齿）
    float tWarp = 0.86;
    float scale = 1.0;
    if (t <= tWarp) {
        float p = t / tWarp;
        scale = 0.84 + 0.23 * (0.60 * p + 0.40 * safePow(p, 1.45));
    } else {
        float dt = t - tWarp;
        float u = min(dt / 0.50, 1.0);
        scale = 1.07 + 0.16 * dt + 14.5 * safePow(u, 3.30);
    }

    // 2. 3D 陀螺仪空间翻面展平（从旧弧侧朝新弧侧优雅旋转回正，充分展示 3D 实体金属厚度切面）
    float tiltYaw = 0.0;
    float tiltPitch = 0.0;
    if (t < 0.46) {
        float k = t / 0.46;
        tiltYaw = dirSign * (28.0 - 6.0 * k);
        tiltPitch = -dirSign * (11.0 - 2.0 * k);
    } else {
        float unfold = easeOutBackSubtle(clamp((t - 0.46) / 0.42, 0.0, 1.0));
        tiltYaw = dirSign * 22.0 * (1.0 - unfold);
        tiltPitch = -dirSign * 9.0 * (1.0 - unfold);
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
    float aaStep = 1.0 / (stagePx * scale);
    float lineUnit = (minDim / 540.0) / (stagePx * scale);

    float2 pF = projectPlaneZ(uv, e1, e2, e3, 0.0);
    float2 pM = projectPlaneZ(uv, e1, e2, e3, -0.017);
    float2 pB = projectPlaneZ(uv, e1, e2, e3, -0.034);

    ArcGeom gF = evalArcGeom(pF);
    ArcGeom gM = evalArcGeom(pM);
    ArcGeom gB = evalArcGeom(pB);

    float distSparkF = length(pF - float2(SX, SY));

    // 判断当前像素属于哪一侧弧：进工坊时右弧(isLeftF=0)为目标弧；回剧场时左弧(isLeftF=1)为目标弧
    float isTargetF = mix(gF.isLeftF, 1.0 - gF.isLeftF, uToWorkshop);
    float isSourceF = 1.0 - isTargetF;
    float isTargetB = mix(gB.isLeftF, 1.0 - gB.isLeftF, uToWorkshop);
    float isSourceB = 1.0 - isTargetB;

    float3 arcTintF = mix(rightTint, leftTint, gF.isLeftF);
    float3 arcHotF = mix(rightHot, leftHot, gF.isLeftF);
    float3 arcSubF = mix(rightSub, leftSub, gF.isLeftF);

    // 阶段 A：旧弧能量向心回吸至奇点（0.20s -> 0.48s，drainR 从 0.62 收缩至 0.0）
    float drainP = clamp((t - 0.20) / 0.28, 0.0, 1.0);
    float drainR = (1.0 - safePow(drainP, 1.15)) * 0.64;
    float drainWaveF = exp(-safePow((distSparkF - drainR) / 0.038, 2.0))
        * sstep(0.18, 0.24, t)
        * (1.0 - sstep(0.45, 0.52, t))
        * isSourceF;
    // 旧弧回吸前满亮，回吸波扫过后迅速退回克制的暗黑哑光金属（0.18）
    float sourceLit = mix(0.18, 1.0, (t < 0.20) ? 1.0 : (1.0 - sstep(drainR - 0.05, drainR + 0.04, distSparkF)));
    sourceLit = mix(sourceLit, 0.18, sstep(0.44, 0.54, t));

    // 阶段 B：奇点引爆 -> 新弧离心锻造光浪（0.48s -> 0.86s，forgeR 从 0.0 扩张至 0.68）
    float tIgnite = 0.48;
    float forgeP = clamp((t - tIgnite) / 0.36, 0.0, 1.0);
    float forgeR = safePow(forgeP, 0.78) * 0.68;
    float forgeWaveF = exp(-safePow((distSparkF - forgeR) / 0.036, 2.0))
        * sstep(tIgnite, tIgnite + 0.03, t)
        * (1.0 - sstep(0.80, 0.90, t))
        * isTargetF;
    // 新弧点火前沉睡于暗黑轮廓（0.16），锻造光浪扫过后瞬间绽放满亮（1.0）
    float targetLit = (t > tIgnite)
        ? mix(0.16, 1.0, sstep(distSparkF - 0.015, distSparkF + 0.085, forgeR))
        : 0.16;

    // 当前像素所属弧的最终实时能量系数（左亮→右亮 或 右亮→左亮！）
    float arcEnergyF = isSourceF * sourceLit + isTargetF * targetLit;
    float arcEnergyB = isSourceB * sourceLit + isTargetB * targetLit;
    float activeWaveF = drainWaveF + forgeWaveF;

    float3 frame = float3(0.0);

    float frontSolid = sstep(-aaStep * 0.9, aaStep * 0.9, gF.sdf) * gF.endMask;
    float midSolid = sstep(-aaStep * 0.9, aaStep * 0.9, gM.sdf) * gM.endMask;
    float backSolid = sstep(-aaStep * 0.9, aaStep * 0.9, gB.sdf) * gB.endMask;
    float extrudeSide = clamp(max(midSolid, backSolid) - frontSolid, 0.0, 1.0);

    // 层 1：真实 3D 金属实体侧壁厚度切面 + 锐利背面棱线（亮弧高光耀眼，暗弧冷钢沉稳）
    float sideRim = exp(-safePow(distSparkF / 0.30, 2.0));
    float3 sideTint = mix(rightTint, leftTint, gB.isLeftF);
    float3 sideCol = mix(float3(0.24, 0.27, 0.33), sideTint, sideRim * arcEnergyB);
    float backEdgeSharp = exp(-safePow(abs(gB.sdf) / (lineUnit * 1.1), 2.4)) * gB.endMask * (1.0 - frontSolid);
    float3 sideRgb = (extrudeSide * sideCol * (0.35 + 0.68 * arcEnergyB)
        + backEdgeSharp * mix(float3(0.45, 0.48, 0.56), sideTint, arcEnergyB) * (0.32 + 0.55 * arcEnergyB));
    frame += sideRgb * (1.0 + activeWaveF * 1.35);

    // 层 2：高清拉丝钛黑金属主表面 + 屏幕原生分辨率顺弧拉丝微纹 + 瑞士腕表级双倒角亮棱
    if (frontSolid > 0.001 || gF.endMask > 0.001) {
        float texValid = (pF.x >= 0.0 && pF.x <= 1.0 && pF.y >= 0.0 && pF.y <= 1.0) ? 1.0 : 0.0;
        float3 texCol = float3(arcTex.eval(clamp(pF, 0.0, 1.0) * uTexSize).rgb) * texValid;

        float brushed = 0.50 * sin(gF.wCross * 135.0 + gF.uLen * 2.5)
            + 0.32 * sin(gF.wCross * 290.0 - gF.uLen * 4.0)
            + 0.18 * sin(gF.wCross * 520.0 + gF.uLen * 6.0);
        float brushedMul = 1.0 + 0.16 * brushed;

        float innerBevel = exp(-safePow(abs(gF.dIn - lineUnit * 1.2) / (lineUnit * 1.35), 2.2)) * gF.endMask;
        float outerBevel = exp(-safePow(abs(gF.dOut - lineUnit * 1.1) / (lineUnit * 1.25), 2.2)) * gF.endMask;
        float nearSpark = exp(-safePow(distSparkF / 0.28, 2.0));

        // 亮弧倒角呈现炽烈暖金或冷冽铂蓝，暗弧退回低饱和深钛灰，对比度一眼拉满！
        float3 innerBevelCol = mix(float3(0.32, 0.35, 0.42), mix(arcSubF, arcHotF, nearSpark), arcEnergyF)
            * (0.28 + 1.08 * arcEnergyF * (0.42 + 0.72 * nearSpark));
        float3 outerBevelCol = mix(float3(0.32, 0.35, 0.42), arcTintF, arcEnergyF * 0.65)
            * (0.22 + 0.42 * arcEnergyF);

        // 金属表层本身也随激活弧微染冷/暖色调并拉高拉丝反光
        float3 tintedTex = mix(texCol * 0.46, texCol * brushedMul * mix(float3(1.0), arcTintF * 1.08, 0.35), arcEnergyF);
        float crownSheen = exp(-safePow((gF.wCross - 0.32) / 0.24, 2.0)) * 0.14 * frontSolid * arcEnergyF;
        float3 baseMetal = (tintedTex + crownSheen * arcHotF) * frontSolid;
        float3 bevelRgb = innerBevel * innerBevelCol + outerBevel * outerBevelCol;

        // 二次光泽扫过新弧（0.76s -> 1.05s）与冲屏脉动
        float sheenR = ((t - 0.72) / 0.34) * 0.66;
        float sheenBand = exp(-safePow((distSparkF - sheenR) / 0.065, 2.0))
            * sstep(0.72, 0.78, t)
            * (1.0 - sstep(0.98, 1.08, t))
            * isTargetF;
        float warpRimPulse = exp(-safePow((t - 0.88) / 0.08, 2.0)) * isTargetF;

        float3 waveSheen = (baseMetal + frontSolid * 0.18 * arcTintF) * (activeWaveF * 1.55 + sheenBand * 0.65) * arcHotF;
        float3 bevelBoost = bevelRgb * (1.0 + activeWaveF * 1.65 + warpRimPulse * 0.65 * nearSpark);

        float3 frontMetalRgb = baseMetal + bevelBoost + waveSheen;
        frame = frame * (1.0 - frontSolid) + frontMetalRgb;
    }

    // 层 3：新弧未点亮前的精致暗银线稿骨架 + 锻造瞬间沿「新弧」织亮 5 根根根分明的顺弧精工弦线
    if (gF.uLen >= -0.02 && gF.uLen <= 1.02) {
        float endFadeF = clamp(gF.uLen / 0.09, 0.0, 1.0) * clamp((1.0 - gF.uLen) / 0.09, 0.0, 1.0);
        // 点火前在新弧上勾勒克制的精密等待线稿，让人看清“右弧/左弧正等待被点亮”
        float preTargetWire = isTargetF * sstep(0.04, 0.20, t) * (1.0 - sstep(tIgnite, tIgnite + 0.22, t));
        if (preTargetWire > 0.002) {
            float wLine = lineUnit * 1.30;
            float inLine = exp(-safePow(abs(gF.dIn) / wLine, 2.6));
            float outLine = exp(-safePow(abs(gF.dOut) / wLine, 2.6));
            frame += (inLine * 0.55 + outLine * 0.42) * endFadeF * preTargetWire * targetTint;
        }

        // 锻造光浪扫过新弧 & 旧弧回吸瞬间：5 根顺弧精工弦线随光浪闪耀掠过！
        if ((forgeWaveF > 0.005 || drainWaveF > 0.005) && gF.sdf >= -aaStep * 0.5 && gF.endMask > 0.02) {
            float arcThick = max(gF.dIn + gF.dOut, 1e-4);
            float wStrandNorm = max((lineUnit * 1.05) / arcThick, 0.015);
            for (int i = 0; i < 5; i++) {
                float fi = float(i);
                float sp = 0.17 + fi * 0.165;
                float sCore = exp(-safePow(abs(gF.wCross - sp) / wStrandNorm, 2.5));
                float strandAmp = sCore * endFadeF * (forgeWaveF * 1.15 + drainWaveF * 0.72);
                frame += strandAmp * mix(arcSubF, arcHotF, 1.0 - sp);
            }
        }
    }

    // 层 4：刀锋锐利 `/` 斜切光束（0.42s 斩出，进工坊左下→右上冷铂蓝；回剧场右上→左下暖琥珀金）
    if (t >= 0.40) {
        float bp = clamp((t - 0.40) / 0.16, 0.0, 1.0);
        float bpEased = safePow(bp, 0.72);
        float yBot = uRes.y + 60.0 * pxScale;
        float yTop = -60.0 * pxScale;
        float xBot = center.x + SLOPE_DX_DY * (yBot - center.y);
        float xTop = center.x + SLOPE_DX_DY * (yTop - center.y);

        float2 pStart = (uToWorkshop > 0.5) ? float2(xBot, yBot) : float2(xTop, yTop);
        float2 pEnd = (uToWorkshop > 0.5) ? float2(xTop, yTop) : float2(xBot, yBot);
        float2 seg = pEnd - pStart;
        float vLen = length(seg);
        float2 uDir = seg / vLen;

        float2 rel = fragCoord - pStart;
        float sAlong = dot(rel, uDir);
        float dPerp = abs(rel.x * (-uDir.y) + rel.y * uDir.x) / pxScale;

        float headS = bpEased * vLen;
        float inBeam = sstep(headS + 16.0 * pxScale, headS - 6.0 * pxScale, sAlong)
            * sstep(-20.0 * pxScale, 80.0 * pxScale, sAlong);
        float headTip = exp(-safePow((sAlong - headS) / (26.0 * pxScale), 2.0))
            * exp(-safePow(dPerp / 3.4, 2.0))
            * (1.0 - sstep(0.54, 0.64, t));

        float ignitePulse = exp(-safePow((t - 0.50) / 0.075, 2.0));
        float warpPulse = exp(-safePow((t - 0.88) / 0.095, 2.0));
        float beamIntensity = 0.42 + 1.05 * ignitePulse + 1.05 * warpPulse;

        float distAlongCenter = abs((fragCoord.y - center.y) / (uRes.y * 0.42));
        float axialFalloff = exp(-safePow(distAlongCenter, 1.8) * max(1.30 - 0.95 * (ignitePulse + warpPulse), 0.08));

        float beamW = 1.0 + 0.50 * warpPulse + 0.32 * sstep(0.86, 1.20, t);
        float coreLine = exp(-safePow(dPerp / (0.82 * beamW), 2.2)) * inBeam;
        float haloLine = exp(-safePow(dPerp / (3.6 * beamW), 2.0)) * inBeam * 0.40;
        float wideGlow = exp(-safePow(dPerp / (13.0 * beamW), 2.0)) * inBeam * (0.10 + 0.16 * (ignitePulse + warpPulse));

        float beamFade = 1.0 - sstep(1.00, 1.32, t);
        float3 beamRgb = (coreLine * 1.20 + headTip * 1.30) * float3(1.0, 0.995, 0.98)
            + (haloLine + wideGlow) * targetTint;
        frame += beamRgb * (beamIntensity * axialFalloff * beamFade);
    }

    // 层 5：中央奇点（色温在 0.44s~0.56s 亲眼可见地从旧弧色温切换为新弧色温！）
    float sparkColorMix = sstep(0.42, 0.56, t);
    float3 sparkMidTint = mix(sourceTint, targetTint, sparkColorMix);
    float3 sparkHaloTint = mix(sourceTint * 0.85, targetSub, sparkColorMix);

    float idleGlow = sstep(0.06, 0.22, t) * 0.42;
    float chargeBurst = exp(-safePow((t - 0.48) / 0.072, 2.0)) * 1.22;
    float holdGlow = sstep(0.46, 0.54, t) * 0.55;
    float warpBurst = exp(-safePow((t - 0.88) / 0.082, 2.0)) * 1.28;
    float sparkFade = 1.0 - sstep(0.96, 1.26, t);
    float sparkEnergy = (idleGlow + chargeBurst + holdGlow + warpBurst) * sparkFade;

    if (sparkEnergy > 0.002) {
        float sRadScale = safePow(scale, 0.52) * (0.68 + 0.34 * sstep(0.18, 0.50, t));
        float2 dScVec = (fragCoord - center) / pxScale;
        float dSc = length(dScVec);

        float core = exp(-safePow(dSc / max(3.6 * sRadScale, 0.5), 2.4));
        float mid = exp(-safePow(dSc / max(12.2 * sRadScale, 1.0), 1.8)) * 0.72;
        float halo = exp(-safePow(dSc / max(38.0 * sRadScale, 1.0), 1.5)) * 0.26;

        float flashK = exp(-safePow((t - 0.48) / 0.068, 2.0)) + exp(-safePow((t - 0.88) / 0.078, 2.0));
        float anamorphic = exp(-safePow(abs(dScVec.y) / (1.3 * sRadScale), 2.0))
            * exp(-safePow(abs(dScVec.x) / (48.0 * (0.24 + flashK)), 2.0))
            * (0.08 + 0.68 * flashK);

        float3 sparkRgb = core * 1.32 * float3(1.0, 0.995, 0.97)
            + mid * sparkMidTint
            + halo * sparkHaloTint
            + anamorphic * mix(sourceTint, targetHot, sparkColorMix);
        frame += sparkRgb * sparkEnergy;
    }

    // 电影级 Reinhard 软压 Tone Mapping，杜绝高光死白过曝
    frame = clamp(frame / (1.0 + 0.20 * frame), 0.0, 1.0);
    return half4(half3(frame * overlayAlpha), half(overlayAlpha));
}
"""

private fun phaseSmoothstep(e0: Float, e1: Float, x: Float): Float {
    val t = ((x - e0) / (e1 - e0)).coerceIn(0f, 1f)
    return t * t * (3f - 2f * t)
}

private fun phaseEaseOutCubic(x: Float): Float {
    val inv = 1f - x.coerceIn(0f, 1f)
    return 1f - inv * inv * inv
}

data class KairosPhaseTransitionRequest(
    val id: Long,
    val toWorkshop: Boolean,
    val subtitle: String,
    val onCommit: () -> Unit,
)

/**
 * 跨路由常驻的相位跃迁调度器：
 * 挂载在 RouteActivity 最顶层，确保在 0.64s 波峰黑幕帧静默完成 NavDisplay 切页，动画 100% 连续不断帧。
 */
object KairosPhaseTransitionController {
    private val _active = MutableStateFlow<KairosPhaseTransitionRequest?>(null)
    val active: StateFlow<KairosPhaseTransitionRequest?> = _active.asStateFlow()

    fun trigger(
        toWorkshop: Boolean,
        subtitle: String,
        onCommit: () -> Unit,
    ) {
        if (_active.value != null) {
            return
        }
        _active.value = KairosPhaseTransitionRequest(
            id = System.nanoTime(),
            toWorkshop = toWorkshop,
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
 * 紧贴在角色头像（或工坊详情按钮）正左侧的精致 32dp「Chronos / Kairos 双弧流光胶囊切换钮」：
 * - 周边灯光严格统一至目标相位色温（切往 KAIROS 为纯正铂蓝扫光，切往 CHRONOS 为纯正香槟暖金扫光），
 *   通过圆角周缘 360° 丝滑巡游扫光 + 克制外溢氛围柔光呈现高级质感，绝不冷暖硬撞割裂；
 * - 左侧微缩双弧图腾保留清晰双弧几何本体，去过曝白斑与边缘硬切；
 * - 点击即触发机械震感 + 1.38s AGSL 120Hz 左右弧能量跨奇点交接跃迁。
 */
@Composable
fun KairosPhaseMedallionButton(
    isWorkshopMode: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    compact: Boolean = false,
) {
    val isLightSurface = MaterialTheme.colorScheme.surface.luminance() > 0.5f
    val haptic = LocalHapticFeedback.current
    val infinite = rememberInfiniteTransition(label = "kairos_medallion_lights")
    val pulse by infinite.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 3000, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "pulse",
    )
    val sweepPhase by infinite.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 4600, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "sweep_phase",
    )

    // 0f = 左弧（Chronos）亮暖金，1f = 右弧（Kairos）亮铂蓝
    val litSide by animateFloatAsState(
        targetValue = if (isWorkshopMode) 1f else 0f,
        animationSpec = tween(320),
        label = "lit_side",
    )
    val activeColor by animateColorAsState(
        targetValue = if (isWorkshopMode) KairosPlatinumBlue else KairosWarmGold,
        animationSpec = tween(320),
        label = "active_color",
    )
    val targetColor by animateColorAsState(
        targetValue = if (isWorkshopMode) KairosWarmGold else KairosPlatinumBlue,
        animationSpec = tween(320),
        label = "target_color",
    )
    val targetPeak by animateColorAsState(
        targetValue = if (isWorkshopMode) KairosWarmGoldPeak else KairosPlatinumBluePeak,
        animationSpec = tween(320),
        label = "target_peak",
    )
    val targetLabel = if (isWorkshopMode) "CHRONOS" else "KAIROS"
    val accessibilityLabel = if (isWorkshopMode) "切回 Chronos 剧场" else "切入 Kairos 工坊"

    val emblem: @Composable (Modifier) -> Unit = { emblemModifier ->
        // 微缩双弧图腾：保留清晰双弧本体，去过曝白斑与边缘硬切
        Box(
            modifier = emblemModifier
                .clip(CircleShape)
                .background(KairosObsidian),
            contentAlignment = Alignment.Center,
        ) {
            Image(
                painter = painterResource(id = R.drawable.kairos_splash_arcs),
                contentDescription = accessibilityLabel,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        scaleX = 1.12f
                        scaleY = 1.12f
                    },
            )
            Canvas(modifier = Modifier.fillMaxSize()) {
                if (size.minDimension <= 1f) return@Canvas
                val c = center
                val w = size.width
                val h = size.height
                val dx = h * 0.24f

                // 克制压暗非激活半侧（保留双弧可见度，主次分明）
                val dimLeft = 0.42f * litSide
                val dimRight = 0.42f * (1f - litSide)
                if (dimLeft > 0.02f) {
                    drawRect(
                        brush = Brush.horizontalGradient(
                            colors = listOf(KairosObsidian.copy(alpha = dimLeft), Color.Transparent),
                            startX = 0f,
                            endX = w * 0.54f,
                        )
                    )
                }
                if (dimRight > 0.02f) {
                    drawRect(
                        brush = Brush.horizontalGradient(
                            colors = listOf(Color.Transparent, KairosObsidian.copy(alpha = dimRight)),
                            startX = w * 0.46f,
                            endX = w,
                        )
                    )
                }

                // 柔和内敛的激活侧微光（半径收在圆内，不撞边界硬切）
                val litCenter = Offset(
                    x = w * (0.30f + 0.40f * litSide),
                    y = h * (0.48f + 0.04f * litSide),
                )
                val innerR = size.minDimension * 0.40f
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            activeColor.copy(alpha = 0.18f + 0.10f * pulse),
                            Color.Transparent,
                        ),
                        center = litCenter,
                        radius = innerR,
                    ),
                    radius = innerR,
                    center = litCenter,
                )

                // 精致纤细的 62° 切线与克制奇点微光
                drawLine(
                    brush = Brush.linearGradient(
                        colors = listOf(
                            Color.Transparent,
                            activeColor.copy(alpha = 0.36f + 0.16f * pulse),
                            Color.White.copy(alpha = 0.62f),
                            activeColor.copy(alpha = 0.36f + 0.16f * pulse),
                            Color.Transparent,
                        ),
                        start = Offset(c.x + dx, h * 0.08f),
                        end = Offset(c.x - dx, h * 0.92f),
                    ),
                    start = Offset(c.x + dx, h * 0.08f),
                    end = Offset(c.x - dx, h * 0.92f),
                    strokeWidth = 0.65.dp.toPx(),
                    cap = StrokeCap.Round,
                )
                val glowR = size.minDimension * (0.12f + 0.025f * pulse)
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            Color.White.copy(alpha = 0.72f),
                            activeColor.copy(alpha = 0.28f + 0.12f * pulse),
                            Color.Transparent,
                        ),
                        center = c,
                        radius = glowR,
                    ),
                    radius = glowR,
                    center = c,
                )
            }
        }
    }

    // 统一色温的圆角周缘等速扫光 + 克制外溢柔光（按真实周长 PathMeasure 推进，绝不变形歪框、零接缝）
    val pillPath = remember { Path() }
    val segmentPath = remember { Path() }
    val pathMeasure = remember { PathMeasure() }

    val glowBorderModifier = Modifier.drawBehind {
        if (size.width <= 2f || size.height <= 2f) return@drawBehind
        val halfBorder = 0.6.dp.toPx()
        val r = (size.height / 2f - halfBorder).coerceAtLeast(1f)
        val cr = CornerRadius(r, r)

        pillPath.reset()
        pillPath.addRoundRect(
            RoundRect(
                left = halfBorder,
                top = halfBorder,
                right = size.width - halfBorder,
                bottom = size.height - halfBorder,
                cornerRadius = cr,
            )
        )
        pathMeasure.setPath(pillPath, forceClosed = true)
        val totalLen = pathMeasure.length
        if (totalLen <= 1f) return@drawBehind

        // 1. 基础暗金属细轮廓（克制低调，定住黑曜石胶囊精致边线）
        drawPath(
            path = pillPath,
            color = targetColor.copy(alpha = if (isLightSurface) 0.30f else 0.22f),
            style = Stroke(width = 0.8.dp.toPx()),
        )

        // 2. 沿真实周长等速推进的外溢氛围微光（仅在扫光经过的弧段自然晕开一层柔焦光雾）
        val auraSteps = 10
        val auraSpan = 0.30f // 占周长 30%
        val auraStart = sweepPhase - auraSpan * 0.68f
        val auraMaxAlpha = if (isLightSurface) 0.14f else 0.20f
        val auraStroke = Stroke(width = 4.2.dp.toPx(), cap = StrokeCap.Round)
        for (i in 0 until auraSteps) {
            val u0 = i.toFloat() / auraSteps
            val u1 = (i + 1).toFloat() / auraSteps
            val uMid = (u0 + u1) * 0.5f
            // 彗星形权重：拖尾平滑、头部 0.72 处最亮后迅速收柔
            val intensity = cometEnvelope(uMid)
            if (intensity <= 0.01f) continue
            drawWrappedSegment(
                measure = pathMeasure,
                totalLen = totalLen,
                normStart = auraStart + u0 * auraSpan,
                normEnd = auraStart + u1 * auraSpan + 0.004f,
                dst = segmentPath,
                color = targetColor.copy(alpha = auraMaxAlpha * intensity),
                style = auraStroke,
            )
        }

        // 3. 沿胶囊圆角边线丝滑巡游的抛光流光芯（前短后长彗星尾，色温纯正不撞色）
        val coreSteps = 14
        val coreSpan = 0.28f
        val coreStart = sweepPhase - coreSpan * 0.72f
        val coreStroke = Stroke(width = 1.25.dp.toPx(), cap = StrokeCap.Round)
        for (i in 0 until coreSteps) {
            val u0 = i.toFloat() / coreSteps
            val u1 = (i + 1).toFloat() / coreSteps
            val uMid = (u0 + u1) * 0.5f
            val intensity = cometEnvelope(uMid)
            if (intensity <= 0.01f) continue
            val segColor = lerp(
                start = targetColor,
                stop = targetPeak,
                fraction = ((intensity - 0.55f) / 0.45f).coerceIn(0f, 1f),
            ).copy(alpha = (0.94f * intensity).coerceIn(0f, 1f))
            drawWrappedSegment(
                measure = pathMeasure,
                totalLen = totalLen,
                normStart = coreStart + u0 * coreSpan,
                normEnd = coreStart + u1 * coreSpan + 0.004f,
                dst = segmentPath,
                color = segColor,
                style = coreStroke,
            )
        }
    }

    if (compact) {
        Box(
            modifier = modifier
                .size(34.dp)
                .then(glowBorderModifier)
                .semantics { contentDescription = accessibilityLabel }
                .clip(CircleShape)
                .background(KairosObsidian.copy(alpha = 0.95f))
                .clickable {
                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                    onClick()
                },
            contentAlignment = Alignment.Center,
        ) {
            emblem(Modifier.size(24.dp))
        }
        return
    }

    val pillShape = RoundedCornerShape(16.dp)
    Row(
        modifier = modifier
            .height(32.dp)
            .then(glowBorderModifier)
            .semantics { contentDescription = accessibilityLabel }
            .clip(pillShape)
            .background(
                Brush.horizontalGradient(
                    colors = listOf(
                        KairosObsidian.copy(alpha = 0.96f),
                        Color(0xFF0D0F14).copy(alpha = 0.95f),
                    )
                )
            )
            .clickable {
                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                onClick()
            }
            .padding(start = 4.dp, end = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        emblem(Modifier.size(20.dp))
        Text(
            text = targetLabel,
            color = targetColor.copy(alpha = 0.94f),
            fontSize = 9.5.sp,
            fontWeight = FontWeight.Medium,
            fontFamily = FontFamily.Monospace,
            letterSpacing = 0.55.sp,
            maxLines = 1,
        )
    }
}

/**
 * 抽屉顶部瑞士腕表级相位眉标：
 * - CHRONOS（暖金）与 KAIROS（铂蓝）双模式均具备完整对称的动态流光导光条与呼吸圆点；
 * - 流光首尾平滑衰减至透明，绝不被 Clamp 拖成死实心条；
 * - 自动适配深色/浅色主题高对比度配色，触控高度 >= 40dp；
 * - 点击同样支持直接触发相位跃迁。
 */
@Composable
fun KairosPhaseHeaderStrip(
    isWorkshopMode: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val isLightSurface = MaterialTheme.colorScheme.surface.luminance() > 0.5f
    val warmGold = if (isLightSurface) KairosWarmGoldLight else KairosWarmGold
    val platinumBlue = if (isLightSurface) KairosPlatinumBlueLight else KairosPlatinumBlue

    val infinite = rememberInfiniteTransition(label = "kairos_header_strip")
    // 工坊 3.0s 利落巡游，剧场 3.8s 温润漫游
    val workshopShift by infinite.animateFloat(
        initialValue = -0.35f,
        targetValue = 1.35f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 3000, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "workshop_shift",
    )
    val theaterShift by infinite.animateFloat(
        initialValue = -0.35f,
        targetValue = 1.35f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 3800, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "theater_shift",
    )
    val dotPulse by infinite.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 2400, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "dot_pulse",
    )

    val shift = if (isWorkshopMode) workshopShift else theaterShift
    val accent by animateColorAsState(
        targetValue = if (isWorkshopMode) platinumBlue else warmGold,
        animationSpec = tween(320),
        label = "header_accent",
    )
    val beamPeak by animateColorAsState(
        targetValue = when {
            isWorkshopMode && isLightSurface -> Color(0xFF0E3D91)
            isWorkshopMode -> KairosPlatinumBluePeak
            isLightSurface -> Color(0xFF6B4200)
            else -> KairosWarmGoldPeak
        },
        animationSpec = tween(320),
        label = "header_beam_peak",
    )

    Column(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 42.dp)
            .clip(RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(5.dp, Alignment.CenterVertically),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                Box(
                    modifier = Modifier.size(10.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Box(
                        modifier = Modifier
                            .size(10.dp)
                            .clip(CircleShape)
                            .background(accent.copy(alpha = (if (isLightSurface) 0.14f else 0.18f) + 0.16f * dotPulse)),
                    )
                    Box(
                        modifier = Modifier
                            .size(5.dp)
                            .clip(CircleShape)
                            .background(accent.copy(alpha = 0.85f + 0.15f * dotPulse)),
                    )
                }
                Text(
                    text = if (isWorkshopMode) "K A I R O S" else "C H R O N O S",
                    color = accent.copy(alpha = if (isLightSurface) 1f else 0.92f),
                    fontSize = 10.5.sp,
                    fontWeight = if (isLightSurface) FontWeight.SemiBold else FontWeight.Medium,
                    fontFamily = FontFamily.Monospace,
                    letterSpacing = 2.4.sp,
                )
            }
            Text(
                text = if (isWorkshopMode) "工坊 · Agent" else "剧场 · 角色",
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = if (isLightSurface) 0.85f else 0.72f),
                fontSize = 10.5.sp,
                letterSpacing = 0.6.sp,
            )
        }
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(4.dp),
        ) {
            if (size.width <= 1f) return@Canvas
            val beamStart = size.width * (shift - 0.34f)
            val beamEnd = size.width * (shift + 0.34f)
            val trackH = 1.2.dp.toPx()
            val trackTop = (size.height - trackH) / 2f
            val coreH = 1.6.dp.toPx()
            val coreTop = (size.height - coreH) / 2f

            // 1. 底层精密金属微光轨（两端轻衰减）
            drawRoundRect(
                brush = Brush.horizontalGradient(
                    colors = listOf(
                        accent.copy(alpha = if (isLightSurface) 0.10f else 0.06f),
                        accent.copy(alpha = if (isLightSurface) 0.24f else 0.18f),
                        accent.copy(alpha = if (isLightSurface) 0.24f else 0.18f),
                        accent.copy(alpha = if (isLightSurface) 0.10f else 0.06f),
                    ),
                    startX = 0f,
                    endX = size.width,
                ),
                topLeft = Offset(0f, trackTop),
                size = Size(size.width, trackH),
                cornerRadius = CornerRadius(trackH / 2f, trackH / 2f),
            )

            // 2. 上下柔焦漫反射光晕（首尾严格收进 Transparent，绝无 Clamp 拖尾）
            drawRoundRect(
                brush = Brush.horizontalGradient(
                    colors = listOf(
                        Color.Transparent,
                        accent.copy(alpha = if (isLightSurface) 0.10f else 0.14f),
                        accent.copy(alpha = if (isLightSurface) 0.20f else 0.28f),
                        accent.copy(alpha = if (isLightSurface) 0.10f else 0.14f),
                        Color.Transparent,
                    ),
                    startX = beamStart,
                    endX = beamEnd,
                ),
                topLeft = Offset(0f, 0f),
                size = Size(size.width, size.height),
                cornerRadius = CornerRadius(size.height / 2f, size.height / 2f),
            )

            // 3. 居中高密度流光芯（CHRONOS 暖金与 KAIROS 铂蓝对称流动）
            val midAlpha = if (isLightSurface) 0.78f else 0.86f
            drawRoundRect(
                brush = Brush.horizontalGradient(
                    colors = listOf(
                        Color.Transparent,
                        accent.copy(alpha = 0.24f),
                        accent.copy(alpha = midAlpha),
                        beamPeak.copy(alpha = 0.96f),
                        accent.copy(alpha = midAlpha),
                        accent.copy(alpha = 0.24f),
                        Color.Transparent,
                    ),
                    startX = beamStart,
                    endX = beamEnd,
                ),
                topLeft = Offset(0f, coreTop),
                size = Size(size.width, coreH),
                cornerRadius = CornerRadius(coreH / 2f, coreH / 2f),
            )
        }
    }
}

/**
 * 挂载在 RouteActivity 最顶层的全屏「Kairos 左右弧能量交接跃迁」AGSL 120Hz 电影级特效宿主。
 * - 提前预热缓存 RuntimeShader + BitmapShader，点击零解码卡顿，第 1 帧即满帧 120Hz！
 */
@Composable
fun KairosPhaseTransitionHost() {
    val context = LocalContext.current

    val shaderBundle = remember(context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            runCatching {
                val bmp = BitmapFactory.decodeResource(context.resources, R.drawable.kairos_splash_arcs)
                    ?: return@runCatching null
                val shader = RuntimeShader(KAIROS_PHASE_AGSL).apply {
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

    val request by KairosPhaseTransitionController.active.collectAsState()
    BackHandler(enabled = request != null) {
        // 动画期间吞掉返回键，避免误退或打断遮罩提交
    }
    val current = request ?: return

    val timeline = remember(current.id) { Animatable(0f) }

    LaunchedEffect(current.id) {
        try {
            var committed = false
            withFrameNanos {}
            timeline.animateTo(
                targetValue = KAIROS_PHASE_COMMIT_SEC,
                animationSpec = tween(
                    durationMillis = (KAIROS_PHASE_COMMIT_SEC * 1000f).toInt(),
                    easing = LinearEasing,
                ),
            )
            if (!committed) {
                committed = true
                current.onCommit()
            }
            timeline.animateTo(
                targetValue = KAIROS_PHASE_DURATION_SEC,
                animationSpec = tween(
                    durationMillis = ((KAIROS_PHASE_DURATION_SEC - KAIROS_PHASE_COMMIT_SEC) * 1000f).toInt(),
                    easing = LinearEasing,
                ),
            )
        } finally {
            KairosPhaseTransitionController.clear(current.id)
        }
    }

    val tSec = timeline.value
    val toWorkshop = current.toWorkshop

    // 与开屏动画 100% 同源的极简高定字标动态字距收敛（在奇点点燃新弧的 0.44s 浮现，随 0.86s 冲屏淡散）
    val capIn = phaseSmoothstep(0.42f, 0.66f, tSec)
    val capOut = 1f - phaseSmoothstep(0.84f, 1.02f, tSec)
    val captionAlpha = capIn * capOut
    val captionOffsetDp = if (tSec < 0.72f) (1f - phaseEaseOutCubic((tSec - 0.42f) / 0.28f)) * 12f else 0f
    val captionTrackingExtra = if (tSec < 0.76f) (1f - phaseEaseOutCubic((tSec - 0.42f) / 0.30f)) * 3.5f else 0f

    Box(
        modifier = Modifier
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
                runtimeShader.setFloatUniform("uToWorkshop", if (toWorkshop) 1f else 0f)
                drawIntoCanvas { canvas ->
                    canvas.nativeCanvas.drawRect(0f, 0f, size.width, size.height, paint)
                }
            }
        } else {
            KairosPhaseLegacyFallback(tSec = tSec, toWorkshop = toWorkshop)
        }

        if (captionAlpha > 0.002f) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(7.dp),
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .navigationBarsPadding()
                    .padding(bottom = 86.dp, start = 24.dp, end = 24.dp)
                    .graphicsLayer {
                        alpha = captionAlpha
                        translationY = captionOffsetDp.dp.toPx()
                    },
            ) {
                Text(
                    text = if (toWorkshop) "K A I R O S" else "C H R O N O S",
                    color = if (toWorkshop) Color(0xFFEAF2FF) else Color(0xFFF6F1E6),
                    fontSize = 22.sp,
                    fontWeight = FontWeight.Light,
                    letterSpacing = (5.8f + captionTrackingExtra).sp,
                )
                Text(
                    text = current.subtitle,
                    color = (if (toWorkshop) KairosPlatinumBlue else KairosWarmGold).copy(alpha = 0.88f),
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

/**
 * Android 12 及以下（无 AGSL RuntimeShader）兼容降级路径：
 * 直接复用高清真金属纹理 R.drawable.kairos_splash_arcs + 3D 翻面 + 冲屏穿缝。
 */
@Composable
private fun KairosPhaseLegacyFallback(
    tSec: Float,
    toWorkshop: Boolean,
) {
    val fadeIn = phaseSmoothstep(0f, 0.16f, tSec)
    val fadeOut = 1f - phaseSmoothstep(1.04f, 1.38f, tSec)
    val overlayAlpha = fadeIn * fadeOut
    if (overlayAlpha <= 0.002f) return

    val tWarp = 0.86f
    val scale = if (tSec <= tWarp) {
        0.84f + 0.23f * phaseEaseOutCubic(tSec / tWarp)
    } else {
        val dt = tSec - tWarp
        val u = (dt / 0.50f).coerceIn(0f, 1f)
        1.07f + 0.16f * dt + 12f * u.pow(3.2f)
    }
    val dir = if (toWorkshop) 1f else -1f
    val unfold = phaseEaseOutCubic((tSec - 0.36f) / 0.44f)
    val yaw = dir * 24f * (1f - unfold)
    // 从旧弧侧略偏置平滑滑移至新弧侧再归中，强化左右物理方向感
    val shiftPhase = phaseSmoothstep(0.18f, 0.78f, tSec)
    val shiftOffsetDp = dir * (-18f + 36f * shiftPhase) * (1f - phaseSmoothstep(0.76f, 1.02f, tSec))

    val sourceColor = if (toWorkshop) KairosWarmGold else KairosPlatinumBlue
    val targetColor = if (toWorkshop) KairosPlatinumBlue else KairosWarmGold
    val sourceGlow = (1f - phaseSmoothstep(0.24f, 0.56f, tSec)) * overlayAlpha
    val targetGlow = phaseSmoothstep(0.42f, 0.72f, tSec) * (1f - phaseSmoothstep(0.96f, 1.30f, tSec)) * overlayAlpha
    val slashPulse = phaseSmoothstep(0.40f, 0.52f, tSec) * (1f - phaseSmoothstep(0.86f, 1.18f, tSec)) * overlayAlpha

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = overlayAlpha)),
        contentAlignment = Alignment.Center,
    ) {
        // 左右弧冷暖色温渐变光晕（左暖金 Chronos ↔ 右铂蓝 Kairos）
        Canvas(modifier = Modifier.fillMaxSize()) {
            if (size.minDimension <= 1f) return@Canvas
            val minDim = size.minDimension
            val sourceX = if (toWorkshop) size.width * 0.28f else size.width * 0.72f
            val targetX = if (toWorkshop) size.width * 0.72f else size.width * 0.28f
            val cy = size.height * 0.485f

            if (sourceGlow > 0.01f) {
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            sourceColor.copy(alpha = 0.34f * sourceGlow),
                            sourceColor.copy(alpha = 0.10f * sourceGlow),
                            Color.Transparent,
                        ),
                        center = Offset(sourceX, cy),
                        radius = minDim * 0.62f,
                    ),
                    radius = minDim * 0.62f,
                    center = Offset(sourceX, cy),
                )
            }

            if (targetGlow > 0.01f) {
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            targetColor.copy(alpha = 0.42f * targetGlow),
                            targetColor.copy(alpha = 0.14f * targetGlow),
                            Color.Transparent,
                        ),
                        center = Offset(targetX, cy),
                        radius = minDim * 0.68f,
                    ),
                    radius = minDim * 0.68f,
                    center = Offset(targetX, cy),
                )
            }

            if (slashPulse > 0.01f) {
                val dx = size.height * 0.254f
                val centerPt = Offset(size.width * 0.5f, cy)
                drawLine(
                    brush = Brush.linearGradient(
                        colors = listOf(
                            Color.Transparent,
                            targetColor.copy(alpha = 0.72f * slashPulse),
                            Color.White.copy(alpha = 0.90f * slashPulse),
                            targetColor.copy(alpha = 0.72f * slashPulse),
                            Color.Transparent,
                        ),
                        start = Offset(centerPt.x + dx, 0f),
                        end = Offset(centerPt.x - dx, size.height),
                    ),
                    start = Offset(centerPt.x + dx, 0f),
                    end = Offset(centerPt.x - dx, size.height),
                    strokeWidth = (2.2f * density).coerceAtLeast(2f),
                    cap = StrokeCap.Round,
                )
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            Color.White.copy(alpha = 0.85f * slashPulse),
                            targetColor.copy(alpha = 0.45f * slashPulse),
                            Color.Transparent,
                        ),
                        center = centerPt,
                        radius = minDim * 0.18f,
                    ),
                    radius = minDim * 0.18f,
                    center = centerPt,
                )
            }
        }

        Image(
            painter = painterResource(id = R.drawable.kairos_splash_arcs),
            contentDescription = null,
            contentScale = ContentScale.Fit,
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    alpha = overlayAlpha
                    scaleX = scale
                    scaleY = scale
                    rotationY = yaw
                    translationX = shiftOffsetDp.dp.toPx()
                    cameraDistance = 14f * density
                },
        )
    }
}

/**
 * 彗星形光带强度包络（u ∈ [0, 1]）：
 * - 尾端 [0, 0.72] 呈柔和二次方爬升，头部 [0.72, 1] 流畅衰减至 0，呈现前短后长的丝滑扫光质感。
 */
private fun cometEnvelope(u: Float): Float {
    val x = u.coerceIn(0f, 1f)
    val peak = 0.72f
    return if (x <= peak) {
        val t = x / peak
        t * t * (3f - 2f * t) * t
    } else {
        val t = (1f - x) / (1f - peak)
        t * t * (3f - 2f * t)
    }
}

/**
 * 沿闭合路径按归一化周长区间 `[normStart, normEnd]` 无缝绘制一段弧长，跨 0/1 接缝自动折返。
 */
private fun DrawScope.drawWrappedSegment(
    measure: PathMeasure,
    totalLen: Float,
    normStart: Float,
    normEnd: Float,
    dst: Path,
    color: Color,
    style: Stroke,
) {
    val span = (normEnd - normStart).coerceIn(0f, 1f)
    if (span <= 0f) return
    val s = ((normStart % 1f) + 1f) % 1f
    val e = s + span
    if (e <= 1f) {
        dst.reset()
        measure.getSegment(s * totalLen, e * totalLen, dst, true)
        drawPath(path = dst, color = color, style = style)
    } else {
        dst.reset()
        measure.getSegment(s * totalLen, totalLen, dst, true)
        drawPath(path = dst, color = color, style = style)
        val rem = (e - 1f) * totalLen
        if (rem > 0.5f) {
            dst.reset()
            measure.getSegment(0f, rem, dst, true)
            drawPath(path = dst, color = color, style = style)
        }
    }
}
