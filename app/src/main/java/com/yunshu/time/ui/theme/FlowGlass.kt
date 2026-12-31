package com.yunshu.time.ui.theme

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PointMode
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.isActive
import kotlin.coroutines.coroutineContext
import kotlin.random.Random
import com.yunshu.time.data.datastore.AppUiStyle

/**
 * 流光玻璃的共用基元。
 *
 * 设计约束（对应验收项）：
 * - 所有流光都画在内容之下（drawBehind / 底层节点），不覆盖文字，也不参与命中测试。
 * - 噪点用固定种子的点表一次性生成，不使用位图、不引入第三方依赖，只在尺寸变化时重建缓存。
 * - 系统开启「减少动态效果」时（[LocalReduceMotion]）不创建任何无限动画，只保留静态高光。
 */
val LocalReduceMotion = staticCompositionLocalOf { false }

private const val FLOW_DURATION_MS = 11000

/**
 * 读取系统「减少动态效果」偏好。
 *
 * 通过 [MotionDurationScale] 判定：系统把动画时长缩放设为 0（无障碍「减少动态效果」或
 * 开发者选项）时缩放因子为 0，说明用户要求关闭动画。性能模式同样视为关闭动画。
 */
@Composable
fun rememberReduceMotion(performanceMode: Boolean = LocalPerformanceMode.current): Boolean {
    if (performanceMode) return true
    val reduced = remember { mutableStateOf(false) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(lifecycle) {
        val motionScale = coroutineContext[MotionDurationScale] ?: return@LaunchedEffect
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            snapshotFlow { motionScale.scaleFactor }.collect { reduced.value = it <= 0f }
        }
    }
    return reduced.value
}

/**
 * 流光相位 0..1 的共享循环；[reduceMotion] 为真时返回固定相位，形成静止高光。
 *
 * 只创建一次并向下传递，避免每张课程卡各建一条动画。
 */
@Composable
fun rememberFlowPhase(reduceMotion: Boolean = rememberReduceMotion()): State<Float> {
    // Nexio 风格没有流光动画：与减少动态效果同样停在固定相位，不创建循环。
    if (reduceMotion || LocalUiStyle.current == AppUiStyle.NEXIO) return remember { mutableFloatStateOf(0.62f) }
    val phase = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        while (isActive) {
            phase.animateTo(1f, tween(FLOW_DURATION_MS, easing = LinearEasing))
            phase.snapTo(0f)
        }
    }
    return phase.asState()
}

/**
 * 细噪点：固定种子生成归一化点表，尺寸变化时重建点列表，之后每帧只做一次 drawPoints。
 * 点直径亚像素级，只为打散玻璃表面的镜面感。
 */
@Composable
fun Modifier.fineNoise(
    seed: Int = 7,
    dark: Boolean = LocalGlassDark.current,
    alpha: Float = 0.045f,
    count: Int = 90
): Modifier {
    if (LocalUiStyle.current == AppUiStyle.NEXIO) return this
    val normalized = remember(seed, count) {
        val random = Random(seed)
        FloatArray(count * 2) { random.nextFloat() }
    }
    val color = if (dark) Color.White.copy(alpha = alpha) else Color(0xFF17233B).copy(alpha = alpha * 0.75f)
    return drawWithCache {
        val points = ArrayList<Offset>(count)
        for (i in 0 until count) {
            points.add(Offset(normalized[i * 2] * size.width, normalized[i * 2 + 1] * size.height))
        }
        val stroke = 0.9.dp.toPx().coerceAtMost(size.minDimension * 0.08f)
        onDrawBehind {
            if (points.isEmpty() || stroke <= 0f) return@onDrawBehind
            drawPoints(points, PointMode.Points, color, strokeWidth = stroke, cap = StrokeCap.Round)
        }
    }
}

/** 边缘高光：沿形状轮廓描一圈上亮下暗的细线，模拟玻璃切边。 */
@Composable
fun Modifier.glassEdgeHighlight(
    shape: Shape = AppShapes.card,
    dark: Boolean = LocalGlassDark.current,
    intensity: Float = 1f
): Modifier {
    if (LocalUiStyle.current == AppUiStyle.NEXIO) return this
    val top = if (dark) Color.White.copy(alpha = 0.20f * intensity) else Color.White.copy(alpha = 0.62f * intensity)
    val bottom = if (dark) Color.White.copy(alpha = 0.05f * intensity) else Color(0xFF2C3F63).copy(alpha = 0.10f * intensity)
    return drawBehind {
        if (size.minDimension <= 0f) return@drawBehind
        val outline = shape.createOutline(size, layoutDirection, this)
        drawOutline(
            outline = outline,
            brush = Brush.verticalGradient(listOf(top, bottom)),
            style = Stroke(width = 1.dp.toPx())
        )
    }
}

/**
 * 页面级流光：两条极淡的斜向光带在网格背后缓慢扫过。
 *
 * 相位以 `() -> Float` 传入，读取发生在绘制阶段，因此每帧只触发重绘、不触发重组。
 * 透明度上限 0.16，且始终位于课程卡之下，不会降低文字对比度。
 */
@Composable
fun Modifier.flowLightBand(
    phase: () -> Float,
    dark: Boolean = LocalGlassDark.current,
    intensity: Float = 1f
): Modifier {
    if (LocalUiStyle.current == AppUiStyle.NEXIO) return this
    val warm = if (dark) Color(0xFF9BD8FF) else Color.White
    val cool = if (dark) Color(0xFFB9F6E0) else Color(0xFFFFE3F1)
    return drawBehind {
        val w = size.width
        val h = size.height
        if (w <= 0f || h <= 0f) return@drawBehind
        val p = phase()
        if (!p.isFinite()) return@drawBehind
        val span = w + h
        val center = -w * 0.45f + span * p
        drawRect(
            Brush.linearGradient(
                0.00f to Color.Transparent,
                0.42f to warm.copy(alpha = 0.10f * intensity),
                0.50f to warm.copy(alpha = 0.16f * intensity),
                0.58f to warm.copy(alpha = 0.07f * intensity),
                1.00f to Color.Transparent,
                start = Offset(center - w * 0.35f, 0f),
                end = Offset(center + w * 0.65f, h)
            )
        )
        val p2 = (p + 0.5f) % 1f
        val center2 = -w * 0.45f + span * p2
        drawRect(
            Brush.linearGradient(
                0.00f to Color.Transparent,
                0.44f to cool.copy(alpha = 0.09f * intensity),
                0.56f to Color.Transparent,
                1.00f to Color.Transparent,
                start = Offset(center2 - w * 0.30f, 0f),
                end = Offset(center2 + w * 0.50f, h)
            )
        )
    }
}

/**
 * 课程卡玻璃面：既有 [glassContent] 着色 + 细噪点 + 边缘高光。
 *
 * 静止高光由 [glassContent] 内部的斜向反光渐变提供；此处不叠加逐卡动画，
 * 保证七十张卡片同时在场时依然只重绘网格底层的单条光带。
 */
@Composable
fun Modifier.flowGlassCard(
    tint: Color,
    seed: Int,
    dark: Boolean = LocalGlassDark.current,
    shape: Shape = AppShapes.course
): Modifier {
    if (LocalUiStyle.current == AppUiStyle.NEXIO) return glassContent(tint, shape)
    return glassContent(tint, shape)
        .fineNoise(seed = seed, dark = dark, alpha = 0.05f, count = 72)
        .glassEdgeHighlight(shape = shape, dark = dark, intensity = 0.9f)
}

/** 时间轴的细分隔线颜色（浅色用低透明墨色，深色用低透明白）。 */
@Composable
fun axisTickColor(dark: Boolean): Color {
    if (LocalUiStyle.current == AppUiStyle.NEXIO) return if (dark) Color(0x14FFFFFF) else Color(0x0F000000)
    return if (dark) Color(0x1FFFFFFF) else Color(0x14000000)
}

/** 时间轴竖轨颜色。 */
@Composable
fun axisRailColor(dark: Boolean): Color {
    if (LocalUiStyle.current == AppUiStyle.NEXIO) return if (dark) Color(0x1FFFFFFF) else Color(0x11172233)
    return if (dark) Color(0x24FFFFFF) else Color(0x1A17233B)
}

/** 流光玻璃页面底衬：把流光光带铺在最底层，内容整体叠在其上。 */
@Composable
fun FlowGlassBackdrop(
    phase: State<Float>,
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit
) {
    if (LocalUiStyle.current == AppUiStyle.NEXIO) {
        Box(modifier = modifier) { content() }
        return
    }
    val dark = LocalGlassDark.current
    Box(modifier = modifier.then(Modifier.flowLightBand({ phase.value }, dark = dark))) {
        content()
    }
}
