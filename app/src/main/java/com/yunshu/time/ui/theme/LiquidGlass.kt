package com.yunshu.time.ui.theme

import android.os.Build
import android.view.View
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.background
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.animation.core.Animatable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.State
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.platform.LocalView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.isActive
import kotlinx.coroutines.flow.first
import kotlin.coroutines.coroutineContext
import kotlin.math.roundToInt
import androidx.compose.ui.graphics.isUnspecified
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.shape.CornerBasedShape
import com.kyant.backdrop.backdrops.LayerBackdrop
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import com.kyant.backdrop.drawBackdrop
import com.kyant.backdrop.Backdrop
import com.kyant.backdrop.effects.blur
import com.kyant.backdrop.effects.lens
import com.kyant.backdrop.effects.vibrancy
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * 液体玻璃基础设施（选型：Kyant0/AndroidLiquidGlass backdrop 1.0.6）。
 *
 * 屏幕内容通过 [glassBackdropSource] 记录进底衬，悬浮的玻璃面（顶栏、分段控件等）
 * 用 [liquidGlass] 对底衬做毛玻璃 + 边缘折射。
 *
 * 能力分级：
 * - Android 13+（API 33）：vibrancy + blur + lens 真实折射
 * - Android 12（API 31/32）：仅 blur 毛玻璃
 * - Android 12 以下 / 无底衬环境：回退为半透明渐变，保留表面着色
 */
val LocalGlassBackdrop = staticCompositionLocalOf<LayerBackdrop?> { null }
val LocalGlassBackdropWindow = staticCompositionLocalOf<View?> { null }
val LocalGlassDark = staticCompositionLocalOf { false }
val LocalPerformanceMode = staticCompositionLocalOf { false }

/** 简洁模式不分配底衬及其 GraphicsLayer，切换时由 Compose 释放旧的记录层。 */
@Composable
fun rememberGlassLayerBackdrop(): LayerBackdrop? {
    if (LocalPerformanceMode.current) return null
    return rememberLayerBackdrop()
}

/** LayerBackdrop 的跨窗口回退仅按窗口内坐标计算；补足 Dialog/Popup 的窗口原点偏移。 */
private class WindowRelativeBackdrop(
    private val source: LayerBackdrop,
    private val sourceView: View,
    private val targetView: View
) : Backdrop {
    override val isCoordinatesDependent = true
    private val screenLocation = IntArray(2)
    private val windowLocation = IntArray(2)

    private fun windowOrigin(view: View): Offset {
        view.getLocationOnScreen(screenLocation)
        view.getLocationInWindow(windowLocation)
        return Offset((screenLocation[0] - windowLocation[0]).toFloat(), (screenLocation[1] - windowLocation[1]).toFloat())
    }

    override fun DrawScope.drawBackdrop(density: Density, coordinates: LayoutCoordinates?, layerBlock: (GraphicsLayerScope.() -> Unit)?) {
        if (!sourceView.isAttachedToWindow || !targetView.isAttachedToWindow) return
        val delta = windowOrigin(targetView) - windowOrigin(sourceView)
        withTransform({ translate(-delta.x, -delta.y) }) {
            with(source) { drawBackdrop(density, coordinates, layerBlock) }
        }
    }
}

/**
 * 创建屏幕级玻璃底衬：铺渐变底色 + 漂移的极光色斑，再叠加经 layerBackdrop 记录的内容。
 * 必须与 [glassBackdropSource] 成对使用，否则玻璃面只会折射到纯色背景。
 * [phase] 必须与 [GlassAuroraBackground] 共用同一份 [rememberAuroraPhase] 结果，
 * 保证玻璃折射的色斑与真实背景逐帧一致。
 */
@Composable
fun rememberGlassBackdrop(phase: State<Float>): LayerBackdrop? {
    if (LocalPerformanceMode.current) return null
    val dark = LocalGlassDark.current
    return rememberLayerBackdrop {
        drawGlassAurora(dark, phase.value)
        drawContent()
    }
}

/** 生成极光色斑的漂移相位；一个屏幕只创建一次，同时喂给底衬与真实背景。 */
@Composable
fun rememberAuroraPhase(): State<Float> {
    if (LocalPerformanceMode.current) return remember { mutableFloatStateOf(0f) }
    val phase = remember { Animatable(0f) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(lifecycle) {
        val motionScale = coroutineContext[MotionDurationScale]
        // 透明的兼容窗口会保留上一页可见；暂停上一页的装饰动画，避免多层持续重绘。
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            val end = (2.0 * PI).toFloat()
            while (isActive) {
                // 系统关闭动画时挂起，重新开启后自动继续，避免零时长循环持续请求帧。
                if (motionScale != null) snapshotFlow { motionScale.scaleFactor }.first { it > 0f }
                val remaining = (26000 * (1f - phase.value / end)).roundToInt().coerceAtLeast(1)
                phase.animateTo(end, tween(durationMillis = remaining, easing = LinearEasing))
                phase.snapTo(0f)
            }
        }
    }
    return phase.asState()
}

/** 真实屏幕背景：与玻璃底衬绘制同一套渐变 + 极光色斑。 */
@Composable
fun GlassAuroraBackground(
    phase: State<Float>,
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit
) {
    val dark = LocalGlassDark.current
    val background = if (LocalPerformanceMode.current) Modifier.background(MaterialTheme.colorScheme.background)
        else Modifier.drawBehind { drawGlassAurora(dark, phase.value) }
    Box(modifier = modifier.then(background), content = content)
}

/** 渐变底色 + 三团缓慢漂移的马卡龙色斑（暗色模式用暗色调）。 */
private fun DrawScope.drawGlassAurora(dark: Boolean, phase: Float) {
    drawRect(
        Brush.verticalGradient(
            listOf(
                if (dark) GlassColors.bgDarkTop else GlassColors.bgLightTop,
                if (dark) GlassColors.bgDarkBottom else GlassColors.bgLightBottom
            )
        )
    )
    val w = size.width
    val h = size.height
    if (dark) {
        auroraBlob(Offset(w * (0.16f + 0.03f * sin(phase)), h * (0.10f + 0.02f * cos(phase * 0.7f))), w * 0.50f, Color(0xFF2E4C8F), 0.55f)
        auroraBlob(Offset(w * (0.86f + 0.04f * cos(phase * 1.1f)), h * (0.26f + 0.02f * sin(phase * 0.9f))), w * 0.45f, Color(0xFF7A3E6F), 0.50f)
        auroraBlob(Offset(w * (0.50f + 0.06f * sin(phase * 0.5f)), h * (0.94f + 0.015f * cos(phase * 0.6f))), w * 0.60f, Color(0xFF1E5E52), 0.50f)
    } else {
        auroraBlob(Offset(w * (0.16f + 0.03f * sin(phase)), h * (0.10f + 0.02f * cos(phase * 0.7f))), w * 0.50f, Color(0xFFA8C8FF), 0.60f)
        auroraBlob(Offset(w * (0.86f + 0.04f * cos(phase * 1.1f)), h * (0.26f + 0.02f * sin(phase * 0.9f))), w * 0.45f, Color(0xFFFFC7E0), 0.55f)
        auroraBlob(Offset(w * (0.50f + 0.06f * sin(phase * 0.5f)), h * (0.94f + 0.015f * cos(phase * 0.6f))), w * 0.60f, Color(0xFFB5F0D8), 0.55f)
    }
}

/** 柔和圆形光斑：径向渐变从颜色到透明，无需 blur。 */
private fun DrawScope.auroraBlob(center: Offset, radius: Float, color: Color, alpha: Float) {
    drawCircle(
        brush = Brush.radialGradient(
            colors = listOf(color.copy(alpha = alpha), color.copy(alpha = 0f)),
            center = center,
            radius = radius
        ),
        radius = radius,
        center = center
    )
}

/** 内容层调用：把整个界面绘制记录进玻璃底衬。 */
fun Modifier.glassBackdropSource(backdrop: LayerBackdrop?): Modifier =
    if (backdrop == null) this else layerBackdrop(backdrop)

/**
 * 液体玻璃悬浮面。
 *
 * @param tint 玻璃表面的可读性白膜（如 Color.White.copy(alpha = 0.35f)）；
 *   [Color.Unspecified] 表示不铺膜。
 * @param blurRadius 毛玻璃模糊半径。
 * @param refractionHeight 边缘折射高度，限制在非零圆角半径内；直角边允许保留折射。
 * @param refractionAmount 边缘折射偏移量。
 * @param hairline 是否绘制细高光描边（低透明度玻璃在花哨背景上的可读性兜底）。
 */
@Composable
fun Modifier.liquidGlass(
    shape: Shape = AppShapes.card,
    tint: Color = Color.Unspecified,
    blurRadius: Dp = 20.dp,
    refractionHeight: Dp = 12.dp,
    refractionAmount: Dp = 24.dp,
    hairline: Boolean = true,
    exportedBackdrop: LayerBackdrop? = null
): Modifier {
    if (LocalPerformanceMode.current) return simpleSurface(shape, tint)
    val backdrop = LocalGlassBackdrop.current
    val sourceView = LocalGlassBackdropWindow.current
    val targetView = LocalView.current
    val sdk = Build.VERSION.SDK_INT
    val dark = LocalGlassDark.current
    val surfaceTint = if (tint.isUnspecified) {
        if (dark) Color(0xFF182334).copy(alpha = 0.38f) else Color.White.copy(alpha = 0.24f)
    } else tint
    // lens 依赖 RuntimeShader（API 33+）且要求形状为 CornerBasedShape，不满足时自动裁剪效果
    val canLens = sdk >= Build.VERSION_CODES.TIRAMISU && shape is CornerBasedShape
    if (backdrop == null || sdk < Build.VERSION_CODES.S) {
        return glassCard(shape).drawBehind { drawRect(surfaceTint) }
    }
    val windowBackdrop = remember(backdrop, sourceView, targetView) {
        if (sourceView != null && sourceView !== targetView) WindowRelativeBackdrop(backdrop, sourceView, targetView) else backdrop
    }
    return this.drawBackdrop(
        backdrop = windowBackdrop,
        shape = { shape },
        exportedBackdrop = exportedBackdrop,
        shadow = null,
        effects = {
            // 效果节点首次挂载时尚无尺寸，百分比圆角在零尺寸下会产生 NaN。
            if (canLens && size.width > 0f && size.height > 0f && size.width.isFinite() && size.height.isFinite()) {
                vibrancy()
                blur(blurRadius.toPx())
                val outline = shape.createOutline(size, layoutDirection, this)
                val cornerLimit = if (outline is Outline.Rounded) {
                    with(outline.roundRect) {
                        // 贴边抽屉的底角为 0；着色器支持直角，不应因此关闭顶部与边缘折射。
                        minOf(
                            if (topLeftCornerRadius.x > 0f) topLeftCornerRadius.x else Float.MAX_VALUE,
                            if (topRightCornerRadius.x > 0f) topRightCornerRadius.x else Float.MAX_VALUE,
                            if (bottomLeftCornerRadius.x > 0f) bottomLeftCornerRadius.x else Float.MAX_VALUE,
                            if (bottomRightCornerRadius.x > 0f) bottomRightCornerRadius.x else Float.MAX_VALUE
                        )
                    }
                } else 0f
                val height = minOf(refractionHeight.toPx(), cornerLimit, size.minDimension / 2f)
                if (height > 0f) lens(height, refractionAmount.toPx())
            } else {
                blur(blurRadius.toPx())
            }
        },
        onDrawSurface = {
            drawRect(surfaceTint)
            drawRect(glassSheenBrush(dark))
            if (hairline) {
                val outline = shape.createOutline(size, layoutDirection, this)
                val stroke = Stroke(1.dp.toPx())
                when (outline) {
                    is Outline.Generic -> drawPath(outline.path, Color.White.copy(alpha = if (dark) 0.18f else 0.48f), style = stroke)
                    is Outline.Rounded -> drawPath(
                        Path().apply { addRoundRect(outline.roundRect) },
                        Color.White.copy(alpha = if (dark) 0.18f else 0.48f),
                        style = stroke
                    )
                    is Outline.Rectangle -> drawRect(Color.White.copy(alpha = if (dark) 0.18f else 0.48f), style = stroke)
                }
            }
        }
    ).clip(shape)
}
