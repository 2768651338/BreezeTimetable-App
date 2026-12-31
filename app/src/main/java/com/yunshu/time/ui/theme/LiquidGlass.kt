package com.yunshu.time.ui.theme

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.haooz.softglass.backdrop.GlassBackdrop
import com.haooz.softglass.backdrop.backdrops.LayerBackdrop
import com.haooz.softglass.backdrop.backdrops.layerBackdrop
import com.yunshu.time.data.datastore.AppUiStyle
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlin.coroutines.coroutineContext
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * 液体玻璃基础设施（项目内 SoftGlass 实时渲染，光学参数与 Kyant0/AndroidLiquidGlass 同源）。
 *
 * 屏幕内容通过 [glassBackdropSource] 记录进底衬，悬浮的玻璃面（顶栏、分段控件、按钮、弹层等）
 * 用 [liquidGlass] 对底衬做实时模糊、位移折射、色散与边缘高光。内容层必须只包含被折射的内容，
 * 悬浮玻璃自身位于录制层之外，避免把自己录进底衬。
 *
 * 能力分级：
 * - Android 13+（API 33）：实时 AGSL 液态玻璃（位移折射、色散、方向光高光）
 * - Android 12（API 31/32）：仅离屏模糊不可用的着色器路径，回退到可读表面
 * - Android 12 以下 / 性能模式 / 无底衬环境：回退为半透明渐变，保留表面着色
 */
val LocalGlassBackdrop = staticCompositionLocalOf<GlassBackdrop?> { null }
/** 仅含背景（壁纸 / 极光），课程内容取样此层，避免把课程与悬浮玻璃录回底衬。 */
val LocalGlassContentBackdrop = staticCompositionLocalOf<LayerBackdrop?> { null }
val LocalGlassDark = staticCompositionLocalOf { false }
val LocalPerformanceMode = staticCompositionLocalOf { false }

/** 纯背景采样层：性能模式、API 31 以下或未硬件加速时不分配离屏层。 */
@Composable
fun rememberGlassLayerBackdrop(): LayerBackdrop? = rememberNexioGlassLayerBackdrop()

/** 背景 + 页面内容的合成采样层；必须与 [glassBackdropSource] 成对使用。 */
@Composable
fun rememberGlassBackdrop(phase: State<Float>, background: LayerBackdrop? = null): LayerBackdrop? =
    rememberNexioGlassBackdrop(phase, background)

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
        else if (LocalUiStyle.current == AppUiStyle.NEXIO) Modifier.drawBehind { drawNexioLiquidBackground(dark, phase.value) }
        else Modifier.drawBehind { drawGlassAurora(dark, phase.value) }
    Box(modifier = modifier.then(background), content = content)
}

/** 渐变底色 + 三团缓慢漂移的马卡龙色斑（暗色模式用暗色调）。 */
internal fun DrawScope.drawGlassAurora(dark: Boolean, phase: Float) {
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

/** 内容层调用：把整个界面绘制记录进玻璃底衬（每帧重录，滚动与动画即时反映到玻璃）。 */
fun Modifier.glassBackdropSource(backdrop: LayerBackdrop?): Modifier =
    if (backdrop == null) this else layerBackdrop(backdrop, alwaysRecord = true)

/**
 * 液体玻璃悬浮面（两种界面风格共用的唯一入口）。
 *
 * 保留既有参数以兼容各调用点：毛玻璃模糊、边缘折射与表面着色膜由统一的液态光学模型接管，
 * 不再分别走第二套渲染管线。着色膜决定玻璃类型：
 * - 低透明度或未指定 tint → 清透中性玻璃（底衬本色，高通透 + 边缘高光 + 色散）
 * - 高不透明度 tint（主色、课程色）→ 同色系的着色液态玻璃
 *
 * @param tint 玻璃表面的可读性着色膜；[Color.Unspecified] 使用随亮暗主题调整的清透膜。
 * @param sourceBackdrop 采样底衬，默认当前页面的完整内容层。
 */
@Composable
@Suppress("UNUSED_PARAMETER")
fun Modifier.liquidGlass(
    shape: Shape = AppShapes.card,
    tint: Color = Color.Unspecified,
    blurRadius: Dp = 20.dp,
    refractionHeight: Dp = 12.dp,
    refractionAmount: Dp = 24.dp,
    sourceBackdrop: GlassBackdrop? = LocalGlassBackdrop.current
): Modifier = nexioSurface(shape = shape, tint = tint, elevation = 2.dp, sourceBackdrop = sourceBackdrop)
