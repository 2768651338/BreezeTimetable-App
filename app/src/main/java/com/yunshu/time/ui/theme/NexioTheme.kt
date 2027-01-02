package com.yunshu.time.ui.theme

import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.material3.Typography
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.isUnspecified
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.haooz.softglass.GlassMaterialLevel
import com.haooz.softglass.GlassPreset
import com.haooz.softglass.chromeStyle
import com.haooz.softglass.liquidClear
import com.haooz.softglass.tuning
import com.haooz.softglass.backdrop.GlassBackdrop
import com.haooz.softglass.backdrop.GlassEffectScope
import com.haooz.softglass.backdrop.drawBackdrop
import com.haooz.softglass.backdrop.effects.blur
import com.haooz.softglass.backdrop.effects.runtimeShaderEffect
import com.haooz.softglass.glass.BrightLargeTone
import com.haooz.softglass.glass.CustomizeFill
import com.haooz.softglass.glass.GlassFill
import com.haooz.softglass.glass.LiquidLens
import com.haooz.softglass.glass.SOFT_GLASS_LIVE_SHADER
import com.haooz.softglass.glass.SoftGlassStyle
import com.haooz.softglass.glass.ThemeFill
import com.haooz.softglass.glass.applySoftGlass
import com.yunshu.time.ui.theme.nexio.shape.ContinuousCapsule
import com.yunshu.time.ui.theme.nexio.shape.ContinuousRoundedRectangle

/**
 * 液态玻璃风格（内部标识 NEXIO）：连续圆角、克制的蓝色强调，背景与表面由 SoftGlass 折射呈现。
 * 令牌取值参考 HaoZai000/NexioUI 的公开色板（Apache-2.0），按课表场景补充语义色。
 */
object NexioColors {
    val backgroundLight = Color(0xFFFAFAFA)
    val surfaceLight = Color(0xFFFFFFFF)
    val surfaceMutedLight = Color(0xFFF0F0F0)
    val textLight = Color(0xFF131313)
    val textSecondaryLight = Color(0xFF797979)
    val outlineLight = Color(0xFFD9D9D9)
    val primary = Color(0xFF3482FF)

    val backgroundDark = Color(0xFF121212)
    val surfaceDark = Color(0xFF1E1E1E)
    val surfaceMutedDark = Color(0xFF2A2A2A)
    val textDark = Color(0xFFEDEDED)
    val textSecondaryDark = Color(0xFFA3A3A3)
    val outlineDark = Color(0xFF3A3A3A)
    val primaryDark = Color(0xFF4D94FF)

    val error = Color(0xFFD93025)
    val errorContainerLight = Color(0xFFFDECEA)
    val errorContainerDark = Color(0xFF3B1F1C)
}

/** 连续圆角形状：卡片 20dp、小卡片 14dp、胶囊全圆角。仅由本地几何生成，不依赖第三方运行时库。 */
object NexioShapes {
    val sheet: Shape = ContinuousRoundedRectangle(28.dp)
    val bottomSheet: Shape = ContinuousRoundedRectangle(topStart = 28.dp, topEnd = 28.dp)
    val card: Shape = ContinuousRoundedRectangle(20.dp)
    val cardSmall: Shape = ContinuousRoundedRectangle(14.dp)
    val course: Shape = ContinuousRoundedRectangle(14.dp)
    val chip: Shape = ContinuousRoundedRectangle(12.dp)
    val pill: Shape = ContinuousCapsule
}

internal val NexioLightScheme = lightColorScheme(
    primary = NexioColors.primary,
    onPrimary = Color.White,
    primaryContainer = Color(0xFFE6F0FF),
    onPrimaryContainer = Color(0xFF0A1B33),
    secondary = NexioColors.primary,
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFECECEC),
    onSecondaryContainer = NexioColors.textLight,
    background = NexioColors.backgroundLight,
    onBackground = NexioColors.textLight,
    surface = NexioColors.surfaceLight,
    onSurface = NexioColors.textLight,
    surfaceVariant = NexioColors.surfaceMutedLight,
    onSurfaceVariant = NexioColors.textSecondaryLight,
    outline = NexioColors.outlineLight,
    outlineVariant = Color(0xFFE8E8E8),
    error = NexioColors.error,
    onError = Color.White,
    errorContainer = NexioColors.errorContainerLight,
    onErrorContainer = Color(0xFF5F1A14)
)

internal val NexioDarkScheme = darkColorScheme(
    primary = NexioColors.primaryDark,
    onPrimary = Color.White,
    primaryContainer = Color(0xFF1D3557),
    onPrimaryContainer = Color(0xFFD6E4FF),
    secondary = NexioColors.primaryDark,
    onSecondary = Color.White,
    secondaryContainer = Color(0xFF282828),
    onSecondaryContainer = NexioColors.textDark,
    background = NexioColors.backgroundDark,
    onBackground = NexioColors.textDark,
    surface = NexioColors.surfaceDark,
    onSurface = NexioColors.textDark,
    surfaceVariant = NexioColors.surfaceMutedDark,
    onSurfaceVariant = NexioColors.textSecondaryDark,
    outline = NexioColors.outlineDark,
    outlineVariant = Color(0xFF2E2E2E),
    error = Color(0xFFFF8A80),
    onError = Color(0xFF3B0907),
    errorContainer = NexioColors.errorContainerDark,
    onErrorContainer = Color(0xFFFFDAD6)
)

/** Nexio 字阶：标题半粗、正文常规、标签中等；数字等宽，暗色统一减轻 40 字重。 */
internal fun nexioTypography(dark: Boolean): Typography {
    val base = Typography()
    fun TextStyle.style(weight: Int): TextStyle = copy(
        fontWeight = FontWeight((weight - if (dark) 40 else 0).coerceIn(1, 1000)),
        fontFeatureSettings = "tnum"
    )
    return Typography(
        displayLarge = base.displayLarge.style(600),
        displayMedium = base.displayMedium.style(600),
        displaySmall = base.displaySmall.style(600),
        headlineLarge = base.headlineLarge.style(600),
        headlineMedium = base.headlineMedium.style(600),
        headlineSmall = base.headlineSmall.style(600),
        titleLarge = TextStyle(fontSize = 22.sp, lineHeight = 28.sp, letterSpacing = (-0.2).sp).style(600),
        titleMedium = TextStyle(fontSize = 17.sp, lineHeight = 22.sp).style(600),
        titleSmall = base.titleSmall.style(600),
        bodyLarge = TextStyle(fontSize = 16.sp, lineHeight = 24.sp).style(400),
        bodyMedium = TextStyle(fontSize = 15.sp, lineHeight = 22.sp).style(400),
        bodySmall = base.bodySmall.style(400),
        labelLarge = TextStyle(fontSize = 14.sp, lineHeight = 20.sp).style(600),
        labelMedium = base.labelMedium.style(500),
        labelSmall = base.labelSmall.style(500)
    )
}

/** 折射带里的棱镜色散强度；高通透玻璃的边缘色边由它控制，0 为无色散。 */
private const val LIQUID_DISPERSION = 0.42f

/**
 * 清透液态口径：提高通透度、抬亮倒角边光，让底衬内容能直接在玻璃体内辨认，只在折射带边缘留下
 * 色散与高光。tinted（主色、课程色）表面保持 liquidClear 的玻璃体浓度，确保白字对比度。
 */
private fun SoftGlassStyle.liquidCrystal(): SoftGlassStyle = copy(
    bodyDensity = 0.30f,
    saturation = 1.18f,
    innerColorWhite = 0.24f,
    innerColorMix = 0.10f,
    luminanceAmount = 0.04f,
    reflectionStrength = 0.98f,
    reflectionLighten = 1.25f,
    lightIntensity = 1.9f,
    lightOppositeIntensity = 1.0f,
    innerBottom = 0.10f,
    edgeHighlight = true
)

/**
 * 液态玻璃表面：真实采样底衬 → 背景模糊 →
 * SoftGlass AGSL 液态位移折射 / 色散 / 方向光 / 倒角高光。
 * 低透明度 tint 或未指定时使用高通透中性玻璃；高不透明度 tint（主色、课程色）保留色相。
 * API 33 以下、性能模式、无采样层或软件绘制时退回可读的固体膜，不创建额外离屏层。
 */
@Composable
fun Modifier.nexioSurface(
    shape: Shape,
    tint: Color = Color.Unspecified,
    elevation: Dp = 2.dp,
    sourceBackdrop: GlassBackdrop? = LocalGlassBackdrop.current,
    preserveHue: Boolean = false,
    rimAlpha: Float = 1f
): Modifier {
    val dark = LocalGlassDark.current
    val colors = MaterialTheme.colorScheme
    // preserveHue 用于课程卡这类本色即低透明度的着色面：色相必须进入玻璃体，不能当清透膜。
    val colored = preserveHue && !tint.isUnspecified || !tint.isUnspecified && tint.alpha >= 0.85f
    val neutral = !colored
    val performance = LocalPerformanceMode.current
    val shadowAlpha = if (dark) 0.32f else 1f
    // 保留调用方已经串联的布局/绘制修饰符（fillMaxWidth、padding、press 缩放等），只追加玻璃材质。
    val shadowModifier = if (performance) this else this.shadow(
        elevation = if (neutral) elevation else elevation * 0.5f,
        shape = shape,
        clip = false,
        ambientColor = Color.Black.copy(alpha = 0.05f * shadowAlpha),
        spotColor = Color.Black.copy(alpha = 0.09f * shadowAlpha)
    )
    val canGlass = !performance && sourceBackdrop != null &&
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && LocalView.current.isHardwareAccelerated
    if (!canGlass) {
        val fallbackFill = if (neutral) {
            if (dark) Color(0xFF1B1F2A) else Color(0xFFF2F5FB)
        } else tint.compositeOver(colors.surface).copy(alpha = 1f)
        return shadowModifier
            .clip(shape)
            .background(fallbackFill)
            .then(
                if (neutral && !performance) Modifier.background(
                    Brush.verticalGradient(
                        0f to if (dark) Color.White.copy(alpha = 0.04f) else Color.White.copy(alpha = 0.30f),
                        0.65f to Color.Transparent
                    )
                ) else Modifier
            )
    }
    val density = LocalDensity.current
    val layoutDirection = LocalLayoutDirection.current
    val densityValue = density.density
    val blurPx = with(density) { GlassMaterialLevel.LIQUID.tuning().panelBlurDp.dp.toPx() }
    val baseStyle = remember(dark, neutral, tint) {
        val fill: GlassFill = if (neutral) ThemeFill else CustomizeFill(tint.copy(alpha = 1f))
        val clear = GlassPreset.Default.chromeStyle(
            level = GlassMaterialLevel.LIQUID,
            isDark = dark,
            fill = fill,
            tone = BrightLargeTone
        ).copy(liquidRefraction = true).liquidClear()
        if (neutral) clear.liquidCrystal() else clear
    }
    val shapeProvider = remember(shape) { { shape } }
    val effects: GlassEffectScope.() -> Unit = remember(baseStyle, blurPx, shape, layoutDirection, densityValue) {
        {
            blur(blurPx)
            val w = size.width
            val h = size.height
            val minSide = minOf(w, h)
            // 连续圆角（Generic Outline）同样从 CornerBasedShape 的角尺寸取值，否则折射场会按直角计算。
            val radiusPx = if (shape is androidx.compose.foundation.shape.CornerBasedShape) {
                val sizeObj = androidx.compose.ui.geometry.Size(w, h)
                val densityObj = androidx.compose.ui.unit.Density(densityValue)
                with(shape) {
                    maxOf(
                        topStart.toPx(sizeObj, densityObj),
                        topEnd.toPx(sizeObj, densityObj),
                        bottomEnd.toPx(sizeObj, densityObj),
                        bottomStart.toPx(sizeObj, densityObj)
                    )
                }.coerceIn(0f, minSide * 0.5f)
            } else 0f
            // 小控件按自身高度等比收窄折射带，避免 28dp 拇指吞掉 42dp 的位移量。
            val lensScale = (minSide / (56f * densityValue)).coerceIn(0.4f, 1f)
            val style = baseStyle.copy(
                liquidLens = LiquidLens(
                    refractionHeight = (10f * lensScale).dp,
                    refractionAmount = (42f * lensScale).dp,
                    depthEffect = true,
                    chromaticAberration = LIQUID_DISPERSION
                )
            )
            runtimeShaderEffect(
                key = "liquid.glass.v2",
                shaderString = SOFT_GLASS_LIVE_SHADER,
                uniformShaderName = "content"
            ) {
                applySoftGlass(
                    style = style,
                    width = w,
                    height = h,
                    radiusPx = radiusPx,
                    density = densityValue
                )
            }
        }
    }
    return shadowModifier
        .drawBackdrop(
            backdrop = sourceBackdrop!!,
            shape = shapeProvider,
            effects = effects,
            shadow = null,
            onDrawSurface = {
                // 玻璃切边的棱镜色散：顶部与底部各一条极细的虹彩反光，被形状裁成圆角弧线。
                val w = size.width
                val h = size.height
                val rimStrength = rimAlpha.coerceIn(0f, 2f)
                if (w > 0f && h > 0f && rimStrength > 0f) {
                    val rim = Brush.horizontalGradient(
                        colors = listOf(
                            Color(0x00FFFFFF), Color(0x99FFC4E1), Color(0xB3FFE7B0), Color(0x99B6FFE8),
                            Color(0xB399E6FF), Color(0x99C7B8FF), Color(0x00FFFFFF)
                        ),
                        startX = 0f,
                        endX = w
                    )
                    val band = 2.0.dp.toPx()
                    val topAlpha = (if (neutral) (if (dark) 0.78f else 0.90f) else 0.52f) * rimStrength
                    drawRect(brush = rim, topLeft = Offset.Zero, size = androidx.compose.ui.geometry.Size(w, band), alpha = topAlpha.coerceAtMost(1f))
                    drawRect(
                        brush = rim,
                        topLeft = Offset(0f, h - band),
                        size = androidx.compose.ui.geometry.Size(w, band),
                        alpha = (topAlpha * 0.78f).coerceAtMost(1f)
                    )
                }
            }
        )
        .clip(shape)
}
