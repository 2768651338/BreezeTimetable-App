package com.yunshu.time.ui.theme

import android.app.Activity
import android.content.ContextWrapper
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.core.view.WindowCompat
import com.yunshu.time.data.datastore.AppThemeMode
import com.yunshu.time.data.datastore.AppUiStyle
import com.yunshu.time.ui.components.AppConfigProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.window.DialogWindowProvider
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.isUnspecified
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

/**
 * 液态玻璃主题：真实底衬折射、表面反光、柔和阴影与大圆角。
 */

object GlassColors {
    // 浅色
    val bgLightTop = Color(0xFFF4F8FE)
    val bgLightBottom = Color(0xFFE7F0FA)
    val glassLightTop = Color(0xFFF2F7FF)
    val glassLightBottom = Color(0xFFDCE9F7)
    val borderLight = Color(0x99FFFFFF)
    val borderLightBottom = Color(0x33FFFFFF)
    val textPrimary = Color(0xFF17233B)
    val textSecondary = Color(0xFF6B7A94)
    val primary = Color(0xFF3C77BA)
    val accent = Color(0xFF5B8DEF)
    /**
     * 图标块的墨色与 [primary] 分开：19dp 的实心图标在 14% 透明底上要求 3:1，
     * 深色主题沿用 primaryDark 只有 3.3:1，提亮到这组值后可到 5.3:1。
     */
    val iconTintLight = Color(0xFF3C77BA)
    val iconTintDark = Color(0xFF7FA8EA)
    val todayPill = Color(0xFF222222)
    val gridLine = Color(0x0A000000)
    val todayColumn = Color(0x1FC8DCFF)

    // 流光玻璃（浅色）
    val flowHighlight = Color(0x8CFFFFFF)
    /** 时间轴节次号与时刻：比次级灰更暗/更亮，保证 8~11sp 小字在玻璃底上仍达 AA。 */
    val axisTextLight = Color(0xFF3E4C66)
    val axisTextDark = Color(0xFFC3CBD9)
    val axisRailLight = Color(0x1A17233B)
    val tickLineLight = Color(0x14000000)
    val plateLight = Color(0x14FFFFFF)

    // 深色
    val bgDarkTop = Color(0xFF14171D)
    val bgDarkBottom = Color(0xFF1A1F2A)
    val glassDarkTop = Color(0xFF2A3342)
    val glassDarkBottom = Color(0xFF212938)
    val borderDark = Color(0x33FFFFFF)
    val textDarkPrimary = Color(0xFFE6EAF2)
    val textDarkSecondary = Color(0xFF8A93A6)
    val primaryDark = Color(0xFF4C7DD8)
    val todayPillDark = Color(0xFF2857A8)
    val gridLineDark = Color(0x14FFFFFF)
    val todayColumnDark = Color(0x232857A8)

    // 流光玻璃（深色）
    val flowHighlightDark = Color(0x33FFFFFF)
    val axisRailDark = Color(0x24FFFFFF)
    val tickLineDark = Color(0x1FFFFFFF)
    val plateDark = Color(0x0DFFFFFF)
}

/** 当前界面风格；流光玻璃为默认值，旧调用方不传时行为保持不变。 */
val LocalUiStyle = staticCompositionLocalOf { AppUiStyle.FLOW }

/** 形状令牌：流光玻璃沿用圆角矩形，Nexio 改用曲率连续的软圆角。 */
object AppShapes {
    val sheet: Shape
        @Composable get() = if (LocalUiStyle.current == AppUiStyle.NEXIO) NexioShapes.sheet else RoundedCornerShape(28.dp)
    val bottomSheet: Shape
        @Composable get() = if (LocalUiStyle.current == AppUiStyle.NEXIO) NexioShapes.bottomSheet
        else RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)
    val card: Shape
        @Composable get() = if (LocalUiStyle.current == AppUiStyle.NEXIO) NexioShapes.card else RoundedCornerShape(20.dp)
    val cardSmall: Shape
        @Composable get() = if (LocalUiStyle.current == AppUiStyle.NEXIO) NexioShapes.cardSmall else RoundedCornerShape(14.dp)
    val course: Shape
        @Composable get() = if (LocalUiStyle.current == AppUiStyle.NEXIO) NexioShapes.course else RoundedCornerShape(14.dp)
    val chip: Shape
        @Composable get() = if (LocalUiStyle.current == AppUiStyle.NEXIO) NexioShapes.chip else RoundedCornerShape(12.dp)
    val pill: Shape
        @Composable get() = if (LocalUiStyle.current == AppUiStyle.NEXIO) NexioShapes.pill else RoundedCornerShape(50)
}

private val LightScheme = lightColorScheme(
    primary = GlassColors.primary,
    onPrimary = Color.White,
    secondary = GlassColors.accent,
    background = GlassColors.bgLightTop,
    surface = GlassColors.glassLightTop,
    onBackground = GlassColors.textPrimary,
    onSurface = GlassColors.textPrimary,
    onSurfaceVariant = GlassColors.textSecondary,
    surfaceVariant = Color(0xFFEFF5FC),
    outline = Color(0xFFB9C6D8)
)

private val DarkScheme = darkColorScheme(
    primary = GlassColors.primaryDark,
    onPrimary = Color.White,
    secondary = GlassColors.primaryDark,
    background = GlassColors.bgDarkTop,
    surface = GlassColors.glassDarkTop,
    onBackground = GlassColors.textDarkPrimary,
    onSurface = GlassColors.textDarkPrimary,
    onSurfaceVariant = GlassColors.textDarkSecondary,
    surfaceVariant = Color(0xFF232833),
    outline = Color(0xFF3A4459)
)

val AppTypography = Typography(
    titleLarge = TextStyle(fontWeight = FontWeight.SemiBold, fontSize = androidx.compose.ui.unit.TextUnit(20f, androidx.compose.ui.unit.TextUnitType.Sp)),
    titleMedium = TextStyle(fontWeight = FontWeight.SemiBold, fontSize = androidx.compose.ui.unit.TextUnit(16f, androidx.compose.ui.unit.TextUnitType.Sp)),
    bodyMedium = TextStyle(fontSize = androidx.compose.ui.unit.TextUnit(14f, androidx.compose.ui.unit.TextUnitType.Sp)),
    labelSmall = TextStyle(fontSize = androidx.compose.ui.unit.TextUnit(11f, androidx.compose.ui.unit.TextUnitType.Sp))
).forGlassTheme(dark = false)

private val DarkTypography = AppTypography.forGlassTheme(dark = true)

private val NexioLightTypography = nexioTypography(dark = false)
private val NexioDarkTypography = nexioTypography(dark = true)

/** 数字使用等宽字形，暗色主题在同一字阶上减轻 40 字重。 */
private fun Typography.forGlassTheme(dark: Boolean): Typography {
    fun TextStyle.adjusted() = copy(
        fontWeight = FontWeight(((fontWeight?.weight ?: 400) - if (dark) 40 else 0).coerceIn(1, 1000)),
        fontFeatureSettings = "tnum"
    )
    return Typography(
        displayLarge = displayLarge.adjusted(), displayMedium = displayMedium.adjusted(), displaySmall = displaySmall.adjusted(),
        headlineLarge = headlineLarge.adjusted(), headlineMedium = headlineMedium.adjusted(), headlineSmall = headlineSmall.adjusted(),
        titleLarge = titleLarge.adjusted(), titleMedium = titleMedium.adjusted(), titleSmall = titleSmall.adjusted(),
        bodyLarge = bodyLarge.adjusted(), bodyMedium = bodyMedium.adjusted(), bodySmall = bodySmall.adjusted(),
        labelLarge = labelLarge.adjusted(), labelMedium = labelMedium.adjusted(), labelSmall = labelSmall.adjusted()
    )
}

@Composable
fun YunshuTimeTheme(
    themeMode: AppThemeMode = AppThemeMode.SYSTEM,
    uiStyle: AppUiStyle = AppUiStyle.FLOW,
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
    val flowIndication = LocalIndication.current
    // NexioUI 以 onBackground 叠层替代水波纹：浅色用黑（压暗），深色用白（提亮成按压高光）。
    val nexioIndication = remember(dark) { NexioIndication(if (dark) Color.White else Color.Black) }
    CompositionLocalProvider(
        LocalGlassDark provides dark,
        LocalUiStyle provides uiStyle,
        LocalPerformanceMode provides performanceMode,
        LocalReduceMotion provides reduceMotion,
        LocalIndication provides if (uiStyle == AppUiStyle.NEXIO) nexioIndication else flowIndication
    ) {
        AppConfigProvider {
            MaterialTheme(
                colorScheme = if (uiStyle == AppUiStyle.NEXIO) {
                    if (dark) NexioDarkScheme else NexioLightScheme
                } else if (dark) DarkScheme else LightScheme,
                typography = if (uiStyle == AppUiStyle.NEXIO) {
                    if (dark) NexioDarkTypography else NexioLightTypography
                } else if (dark) DarkTypography else AppTypography,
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

/** 液体玻璃卡片修饰符。 */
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

/** 斜向高光渐变（模拟玻璃反光）。 */
fun glassSheenBrush(dark: Boolean): Brush = Brush.linearGradient(
    colors = if (dark) listOf(Color(0x14FFFFFF), Color.Transparent) else listOf(Color(0x2EFFFFFF), Color.Transparent),
    start = Offset.Zero,
    end = Offset(600f, 900f)
)

/** 白色小字使用较深的着色膜，叠加玻璃高光后仍保留清晰对比。 */
@Composable
fun glassSelectionTint(): Color = if (LocalPerformanceMode.current) MaterialTheme.colorScheme.primary
    else if (LocalUiStyle.current == AppUiStyle.NEXIO) MaterialTheme.colorScheme.primary
    else lerp(MaterialTheme.colorScheme.primary, GlassColors.textPrimary, 0.38f).copy(alpha = 0.88f)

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
        0f to Color.White.copy(alpha = if (dark) 0.10f else 0.34f),
        0.55f to Color.White.copy(alpha = if (dark) 0.02f else 0.10f),
        1f to Color.Transparent
    )
    return clip(shape).background(tint).background(sheen)
}
