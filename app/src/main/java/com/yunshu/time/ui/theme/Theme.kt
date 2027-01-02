package com.yunshu.time.ui.theme

import android.app.Activity
import android.content.ContextWrapper
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.core.view.WindowCompat
import com.yunshu.time.data.datastore.AppThemeMode
import com.yunshu.time.ui.components.AppConfigProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.window.DialogWindowProvider
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.isUnspecified
import androidx.compose.ui.unit.dp

/**
 * 液态玻璃主题：真实底衬折射、表面反光、柔和阴影与大圆角。
 */
object GlassColors {
    /** 时间轴节次号与时刻：比次级灰更暗/更亮，保证小字在玻璃底上仍达 AA。 */
    val axisTextLight = Color(0xFF3E4C66)
    val axisTextDark = Color(0xFFC3CBD9)
    val todayPill = Color(0xFF222222)
}

/** 形状令牌：统一使用曲率连续的液态玻璃软圆角。 */
object AppShapes {
    val sheet: Shape = NexioShapes.sheet
    val bottomSheet: Shape = NexioShapes.bottomSheet
    val card: Shape = NexioShapes.card
    val cardSmall: Shape = NexioShapes.cardSmall
    val course: Shape = NexioShapes.course
    val chip: Shape = NexioShapes.chip
    val pill: Shape = NexioShapes.pill
}

private val NexioLightTypography = nexioTypography(dark = false)
private val NexioDarkTypography = nexioTypography(dark = true)

@Composable
fun YunshuTimeTheme(
    themeMode: AppThemeMode = AppThemeMode.SYSTEM,
    performanceMode: Boolean = LocalPerformanceMode.current,
    content: @Composable () -> Unit
) {
    val dark = when (themeMode) {
        AppThemeMode.SYSTEM -> isSystemInDarkTheme()
        AppThemeMode.LIGHT -> false
        AppThemeMode.DARK -> true
    }
    val view = LocalView.current
    SideEffect {
        // Compose/原生兼容页可能使用 ContextWrapper，不能直接把 context 强转为 Activity。
        val window = (view.parent as? DialogWindowProvider)?.window
            ?: generateSequence(view.context) { context ->
                (context as? ContextWrapper)?.baseContext?.takeUnless { it === context }
            }.filterIsInstance<Activity>().firstOrNull()?.window
        if (window != null) {
            WindowCompat.getInsetsController(window, view).apply {
                isAppearanceLightStatusBars = !dark
                isAppearanceLightNavigationBars = !dark
            }
        }
    }
    // 先读取系统偏好，再与性能模式合并；避免在 `||` 右侧调用可组合函数。
    val systemReduceMotion = rememberReduceMotion(performanceMode = false)
    val reduceMotion = performanceMode || systemReduceMotion
    // 以 onBackground 叠层替代水波纹：浅色用黑（压暗），深色用白（提亮成按压高光）。
    val indication = remember(dark) { NexioIndication(if (dark) Color.White else Color.Black) }
    CompositionLocalProvider(
        LocalGlassDark provides dark,
        LocalPerformanceMode provides performanceMode,
        LocalReduceMotion provides reduceMotion,
        LocalIndication provides indication
    ) {
        AppConfigProvider {
            MaterialTheme(
                colorScheme = if (dark) NexioDarkScheme else NexioLightScheme,
                typography = if (dark) NexioDarkTypography else NexioLightTypography,
                content = content
            )
        }
    }
}

/** 页面渐变背景。只把背景录入采样层，页面内容中的玻璃面直接取样这层背景。 */
@Composable
fun PageBackground(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    val phase = rememberAuroraPhase()
    val backdrop = rememberGlassLayerBackdrop()
    Box(modifier = modifier) {
        GlassAuroraBackground(
            phase,
            Modifier.matchParentSize().glassBackdropSource(backdrop)
        ) { }
        CompositionLocalProvider(
            LocalGlassBackdrop provides backdrop,
            LocalGlassContentBackdrop provides backdrop
        ) { content() }
    }
}

/** 液态玻璃卡片修饰符。 */
@Composable
fun Modifier.glassCard(shape: Shape = AppShapes.card, emphasized: Boolean = false): Modifier {
    if (LocalPerformanceMode.current) return simpleSurface(shape)
    return nexioSurface(shape, elevation = if (emphasized) 4.dp else 2.dp)
}

/** 性能模式只绘制不透明纯色，不创建阴影、渐变或离屏采样层。 */
@Composable
fun Modifier.simpleSurface(shape: Shape, tint: Color = Color.Unspecified): Modifier {
    val colors = MaterialTheme.colorScheme
    val fill = if (tint.isUnspecified) colors.surface else tint.compositeOver(colors.surface)
    return clip(shape).background(fill.copy(alpha = 1f))
}

/** 照片上的日期和时间轴使用独立壁纸底衬，保证任意照片下的文字对比。 */
@Composable
fun Modifier.photoReadableSurface(enabled: Boolean): Modifier {
    if (!enabled || LocalPerformanceMode.current) return this
    // 高不透明度 surface 膜：只让底色的极光/照片透出，正文与刻度保持高对比。
    return nexioSurface(
        AppShapes.cardSmall,
        tint = MaterialTheme.colorScheme.surface.copy(alpha = 0.90f),
        elevation = 1.dp,
        sourceBackdrop = LocalGlassContentBackdrop.current
    )
}

/** 白色小字使用主色着色膜，叠加玻璃高光后仍保留清晰对比。 */
@Composable
fun glassSelectionTint(): Color = MaterialTheme.colorScheme.primary

/**
 * 课程 / 考试卡片的着色玻璃面：马卡龙本色透底 + 斜向反光。
 * 卡片位于网格内容层内、带显式行列高度；这里只绘制颜色与反光，不挂悬浮采样修饰符，
 * 避免采样布局影响网格卡片的测量尺寸（卡片本体不是悬浮玻璃）。
 */
@Composable
fun Modifier.glassContent(tint: Color, shape: Shape = AppShapes.course): Modifier {
    if (LocalPerformanceMode.current) {
        return clip(shape).background(tint.compositeOver(MaterialTheme.colorScheme.background).copy(alpha = 1f))
    }
    val dark = LocalGlassDark.current
    val sheen = Brush.verticalGradient(
        0f to Color.White.copy(alpha = if (dark) 0.12f else 0.34f),
        0.55f to Color.White.copy(alpha = if (dark) 0.03f else 0.10f),
        1f to Color.Transparent
    )
    return clip(shape)
        .background(tint)
        .background(sheen)
        .drawWithCache {
            val w = size.width
            val h = size.height
            // 斜向镜面反光 + 顶部细亮边 + 底部内阴影，让课程卡即使不挂实时采样也有玻璃厚度。
            val specular = Brush.linearGradient(
                0f to Color.White.copy(alpha = if (dark) 0.16f else 0.26f),
                0.28f to Color.White.copy(alpha = if (dark) 0.05f else 0.08f),
                0.52f to Color.Transparent,
                start = Offset.Zero,
                end = Offset(w * 0.9f, h * 0.8f)
            )
            val rim = Brush.verticalGradient(
                listOf(
                    Color.White.copy(alpha = if (dark) 0.24f else 0.55f),
                    Color.Transparent,
                    if (dark) Color(0xFF060A12).copy(alpha = 0.16f) else Color(0xFF17233B).copy(alpha = 0.06f)
                )
            )
            val outline = shape.createOutline(size, layoutDirection, this)
            val rimWidth = 1.dp.toPx()
            onDrawBehind {
                if (w > 0f && h > 0f) {
                    drawRect(specular)
                    drawRect(
                        Brush.verticalGradient(
                            0.72f to Color.Transparent,
                            1f to (if (dark) Color(0xFF060A12).copy(alpha = 0.16f) else Color(0xFF17233B).copy(alpha = 0.06f))
                        )
                    )
                    drawOutline(outline, brush = rim, style = Stroke(width = rimWidth))
                }
            }
        }
}
