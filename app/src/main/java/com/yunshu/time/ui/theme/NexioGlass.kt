package com.yunshu.time.ui.theme

import android.os.Build
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.platform.LocalView
import com.haooz.softglass.backdrop.backdrops.LayerBackdrop
import com.haooz.softglass.backdrop.backdrops.rememberLayerBackdrop
import com.yunshu.time.data.datastore.AppUiStyle
import kotlin.math.cos
import kotlin.math.sin

/*
 * 液态玻璃底衬与采样层（SoftGlass，Apache-2.0，已 vendor 到 com.haooz.softglass）。
 * 流光玻璃与 Nexio 两种风格共用：API 31+ 硬件加速设备上录制背景与页面内容，
 * 供悬浮玻璃做实时模糊、AGSL 位移折射、色散与方向光高光；其余环境回退可读表面。
 * 采样层只记录背景 / 页面内容，液态玻璃节点本身位于被采样层之外，避免自采样导致的反馈糊团。
 */

/** 硬件加速 + API 31+ 时创建纯背景采样层；性能模式不分配离屏层。 */
@Composable
fun rememberNexioGlassLayerBackdrop(): LayerBackdrop? {
    if (LocalPerformanceMode.current ||
        Build.VERSION.SDK_INT < Build.VERSION_CODES.S || !LocalView.current.isHardwareAccelerated
    ) return null
    return rememberLayerBackdrop(recordScale = 0.65f)
}

/**
 * 记录「背景采样层 + 页面内容」的合成底衬，供悬浮在内容之上的顶栏、分段栏与弹层折射。
 * 调用方必须只把它挂在纯内容节点上，液态玻璃节点应为兄弟节点。
 * 两种界面风格共用这条真实采样管线，仅底衬背景绘制随风格切换。
 */
@Composable
fun rememberNexioGlassBackdrop(phase: State<Float>, background: LayerBackdrop? = null): LayerBackdrop? {
    if (LocalPerformanceMode.current ||
        Build.VERSION.SDK_INT < Build.VERSION_CODES.S || !LocalView.current.isHardwareAccelerated
    ) return null
    val dark = LocalGlassDark.current
    val style = LocalUiStyle.current
    // lambda 必须稳定：SoftGlass 的 rememberLayerBackdrop 以 onDraw 引用作 remember key。
    val onDraw: ContentDrawScope.() -> Unit = androidx.compose.runtime.remember(background, dark, phase, style) {
        {
            if (background != null) {
                drawLayer(background.graphicsLayer)
            } else if (style == AppUiStyle.NEXIO) {
                drawNexioLiquidBackground(dark, phase.value)
            } else {
                drawGlassAurora(dark, phase.value)
            }
            drawContent()
        }
    }
    return rememberLayerBackdrop(recordScale = 0.8f, onDraw = onDraw)
}

/** 液态背景：柔和的冷调底色上，蓝 / 紫 / 青 / 玫 / 蜜桃色光团随相位缓慢漂移。 */
internal fun DrawScope.drawNexioLiquidBackground(dark: Boolean, phase: Float) {
    val w = size.width
    val h = size.height
    if (w <= 0f || h <= 0f) return
    drawRect(
        Brush.linearGradient(
            if (dark) listOf(Color(0xFF070C1A), Color(0xFF0E1226), Color(0xFF08151D))
            else listOf(Color(0xFFEAF2FF), Color(0xFFF4EFFF), Color(0xFFECF9F8)),
            start = Offset.Zero,
            end = Offset(w, h)
        )
    )
    if (dark) {
        nexioBlob(Offset(w * (0.16f + 0.04f * sin(phase)), h * (0.12f + 0.03f * cos(phase * 0.7f))), w * 0.66f, Color(0xFF1E4DFF), 0.60f)
        nexioBlob(Offset(w * (0.86f + 0.04f * cos(phase * 1.1f)), h * (0.22f + 0.03f * sin(phase * 0.9f))), w * 0.56f, Color(0xFF6F46FF), 0.52f)
        nexioBlob(Offset(w * (0.32f + 0.05f * sin(phase * 0.5f)), h * (0.88f + 0.02f * cos(phase * 0.6f))), w * 0.60f, Color(0xFF0FA9A0), 0.48f)
        nexioBlob(Offset(w * (0.93f + 0.03f * sin(phase * 0.8f)), h * (0.80f + 0.03f * cos(phase * 1.2f))), w * 0.50f, Color(0xFFD14782), 0.34f)
        nexioBlob(Offset(w * (0.55f + 0.04f * cos(phase * 0.4f)), h * (0.48f + 0.04f * sin(phase * 0.9f))), w * 0.38f, Color(0xFF1AB6E8), 0.22f)
        drawRect(Brush.verticalGradient(listOf(Color(0x14FFFFFF), Color.Transparent, Color(0x0A000000))))
    } else {
        nexioBlob(Offset(w * (0.18f + 0.05f * sin(phase)), h * (0.10f + 0.03f * cos(phase * 0.7f))), w * 0.64f, Color(0xFF5B9DFF), 0.62f)
        nexioBlob(Offset(w * (0.86f + 0.04f * cos(phase * 1.1f)), h * (0.24f + 0.03f * sin(phase * 0.9f))), w * 0.56f, Color(0xFFA78BFF), 0.56f)
        nexioBlob(Offset(w * (0.30f + 0.06f * sin(phase * 0.5f)), h * (0.86f + 0.025f * cos(phase * 0.6f))), w * 0.60f, Color(0xFF6FE3D2), 0.50f)
        nexioBlob(Offset(w * (0.94f + 0.03f * sin(phase * 0.8f)), h * (0.80f + 0.03f * cos(phase * 1.2f))), w * 0.48f, Color(0xFFFFB2CF), 0.44f)
        nexioBlob(Offset(w * (0.58f + 0.04f * cos(phase * 0.4f)), h * (0.50f + 0.05f * sin(phase * 0.9f))), w * 0.40f, Color(0xFFFFE6A8), 0.30f)
        // 顶部薄高光与底部极轻的暗角，让玻璃的倒角高光更清晰。
        drawRect(Brush.verticalGradient(listOf(Color(0x55FFFFFF), Color.Transparent), endY = h * 0.42f), alpha = 0.8f)
        drawRect(Brush.verticalGradient(listOf(Color.Transparent, Color(0x14000000)), startY = h * 0.55f), alpha = 0.6f)
    }
}

private fun DrawScope.nexioBlob(center: Offset, radius: Float, color: Color, alpha: Float) {
    drawCircle(
        brush = Brush.radialGradient(
            colors = listOf(color.copy(alpha = alpha), color.copy(alpha = alpha * 0.55f), color.copy(alpha = 0f)),
            center = center,
            radius = radius
        ),
        radius = radius,
        center = center
    )
}
