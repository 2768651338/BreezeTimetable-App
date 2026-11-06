package com.yunshu.time.ui.theme

import android.app.Activity
import android.content.ContextWrapper
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.core.view.WindowCompat
import com.yunshu.time.data.datastore.AppThemeMode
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
    val todayPill = Color(0xFF222222)
    val gridLine = Color(0x0A000000)
    val todayColumn = Color(0x1FC8DCFF)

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
}

object AppShapes {
    val sheet = RoundedCornerShape(28.dp)
    val bottomSheet = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)
    val card = RoundedCornerShape(20.dp)
    val cardSmall = RoundedCornerShape(14.dp)
    val course = RoundedCornerShape(14.dp)
    val chip = RoundedCornerShape(12.dp)
    val pill = RoundedCornerShape(50)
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
    CompositionLocalProvider(LocalGlassDark provides dark, LocalPerformanceMode provides performanceMode) {
        AppConfigProvider {
            MaterialTheme(
                colorScheme = if (dark) DarkScheme else LightScheme,
                typography = if (dark) DarkTypography else AppTypography,
                content = content
            )
        }
    }
}

/** 页面渐变背景。 */
@Composable
fun PageBackground(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    val phase = rememberAuroraPhase()
    val backdrop = rememberGlassLayerBackdrop()
    Box(modifier = modifier) {
        GlassAuroraBackground(phase, Modifier.matchParentSize().glassBackdropSource(backdrop)) { }
        CompositionLocalProvider(LocalGlassBackdrop provides backdrop, LocalGlassBackdropWindow provides LocalView.current) { content() }
    }
}

/** 液体玻璃卡片修饰符。 */
@Composable
fun Modifier.glassCard(shape: Shape = AppShapes.card, emphasized: Boolean = false): Modifier {
    if (LocalPerformanceMode.current) return simpleSurface(shape)
    return this
        .shadow(
            elevation = if (emphasized) 14.dp else 5.dp,
            shape = shape,
            ambientColor = Color(0x1A3C77BA),
            spotColor = Color(0x263C77BA)
        )
        .liquidGlass(shape = shape)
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
    if (!enabled) return this
    return liquidGlass(
        shape = AppShapes.cardSmall,
        tint = MaterialTheme.colorScheme.surface.copy(alpha = 0.90f),
        blurRadius = 12.dp,
        refractionHeight = 6.dp,
        refractionAmount = 10.dp,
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
    else lerp(MaterialTheme.colorScheme.primary, GlassColors.textPrimary, 0.38f).copy(alpha = 0.88f)

/** 课表内容层使用透色与高光，不采样记录自身的底衬。 */
@Composable
fun Modifier.glassContent(tint: Color, shape: Shape = AppShapes.course): Modifier {
    if (LocalPerformanceMode.current) {
        return clip(shape).background(tint.compositeOver(MaterialTheme.colorScheme.background).copy(alpha = 1f))
    }
    val background = LocalGlassContentBackdrop.current
    // 显式传入壁纸底衬；缺少此层时走可读表面回退，不误取包含自身的课表底衬。
    return liquidGlass(shape = shape, tint = tint, blurRadius = 8.dp,
        refractionHeight = 7.dp, refractionAmount = 12.dp, sourceBackdrop = background)
}
