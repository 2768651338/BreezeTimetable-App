@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package com.yunshu.time.ui.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.yunshu.time.ui.theme.AppShapes
import com.yunshu.time.ui.theme.LocalPerformanceMode
import com.yunshu.time.ui.theme.LocalGlassBackdrop
import com.yunshu.time.ui.theme.LocalGlassBackdropWindow
import com.yunshu.time.ui.theme.rememberGlassLayerBackdrop
import com.yunshu.time.ui.theme.glassBackdropSource
import com.yunshu.time.ui.theme.glassSelectionTint
import com.yunshu.time.ui.theme.liquidGlass
import com.kyant.backdrop.backdrops.rememberCombinedBackdrop
import kotlin.math.ceil

/** 原生 Slider 处理手势、离散步进、键盘和无障碍；材质与拖动反馈单独绘制。 */
@Composable
fun GlassSlider(
    value: Float,
    onValueChange: (Float) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    onValueChangeFinished: (() -> Unit)? = null,
    valueRange: ClosedFloatingPointRange<Float> = 0f..1f,
    steps: Int = 0
) {
    val simple = LocalPerformanceMode.current
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val dragged by source.collectIsDraggedAsState()
    val focused by source.collectIsFocusedAsState()
    val interaction by animateFloatAsState(
        if (enabled && (pressed || dragged)) 1f else 0f,
        spring(dampingRatio = 0.8f, stiffness = 650f),
        label = "sliderPress"
    )
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    // 滑块中心始终跟随原生 Slider，不对拖动位置施加延迟。
    // Compose 动画自动遵守系统动画时长设置，关闭动画后保留即时按压反馈。
    val thumbMotion = Modifier.graphicsLayer {
        val press = interaction
        scaleX = 1f + press * (if (simple) 0.35f else 0.14f)
        scaleY = 1f - press * 0.08f
    }
    val colors = MaterialTheme.colorScheme
    val trackBackdrop = rememberGlassLayerBackdrop()
    val pageBackdrop = LocalGlassBackdrop.current
    val thumbBackdrop = if (pageBackdrop != null && trackBackdrop != null) {
        rememberCombinedBackdrop(pageBackdrop, trackBackdrop)
    } else pageBackdrop
    val flatThumb: @Composable () -> Unit = {
        Box(
            Modifier.size(48.dp).drawBehind {
                if (enabled && focused) drawOval(
                    color = colors.primary,
                    topLeft = Offset(1.dp.toPx(), 5.dp.toPx()),
                    size = Size(size.width - 2.dp.toPx(), size.height - 10.dp.toPx()),
                    style = Stroke(width = 2.dp.toPx())
                )
            }, contentAlignment = Alignment.Center
        ) {
            Box(
                Modifier.size(width = 40.dp, height = 30.dp).then(thumbMotion)
                    .then(if (simple) {
                        Modifier.background(colors.surface.copy(alpha = if (enabled) 1f else 0.45f), AppShapes.pill)
                    } else {
                        Modifier.liquidGlass(
                            AppShapes.pill,
                            colors.surface.copy(alpha = if (enabled) 0.35f else 0.65f),
                            blurRadius = 2.dp,
                            refractionHeight = (8f + interaction * 3f).dp,
                            refractionAmount = (14f + interaction * 10f).dp
                        )
                    })
                    .drawBehind {
                        val grip = colors.primary.copy(alpha = if (enabled) 0.8f else 0.3f)
                        for (direction in listOf(-1, 1)) {
                            val x = center.x + direction * 2.5.dp.toPx()
                            drawLine(grip, Offset(x, center.y - 4.dp.toPx()),
                                Offset(x, center.y + 4.dp.toPx()),
                                strokeWidth = 1.5.dp.toPx(), cap = StrokeCap.Round)
                        }
                    }
            )
        }
    }

    if (simple) {
        androidx.compose.material3.Slider(
            value = value, onValueChange = onValueChange,
            modifier = modifier.semantics { if (!enabled) disabled() }, enabled = enabled,
            onValueChangeFinished = onValueChangeFinished, valueRange = valueRange, steps = steps,
            interactionSource = source,
            thumb = { flatThumb() }
        )
        return
    }
    val activeColor = glassSelectionTint()

    androidx.compose.material3.Slider(
        value = value,
        onValueChange = onValueChange,
        modifier = modifier.semantics { if (!enabled) disabled() },
        enabled = enabled,
        valueRange = valueRange,
        steps = steps,
        onValueChangeFinished = onValueChangeFinished,
        interactionSource = source,
        thumb = {
            // 只记录轨道；拇指取样背景与轨道的合成层，不把自身录回底衬。
            CompositionLocalProvider(
                LocalGlassBackdrop provides thumbBackdrop,
                LocalGlassBackdropWindow provides LocalView.current
            ) { flatThumb() }
        },
        track = { state ->
            val span = state.valueRange.endInclusive - state.valueRange.start
            val fraction = if (span > 0f) ((state.value - state.valueRange.start) / span).coerceIn(0f, 1f) else 0f
            Box(
                Modifier.fillMaxWidth().height(10.dp).glassBackdropSource(trackBackdrop)
                    .liquidGlass(
                        AppShapes.pill,
                        colors.surface.copy(alpha = if (enabled) 0.32f else 0.18f),
                        blurRadius = 8.dp,
                        refractionHeight = 4.dp,
                        refractionAmount = 8.dp
                    )
            ) {
                Box(
                    Modifier.align(Alignment.CenterStart)
                        .fillMaxWidth(fraction)
                        .fillMaxHeight()
                        .background(
                            Brush.horizontalGradient(listOf(
                                activeColor.copy(alpha = if (enabled) 0.90f else 0.25f),
                                colors.primary.copy(alpha = if (enabled) 0.95f else 0.25f)
                            )),
                            AppShapes.pill
                        )
                )
                Box(
                    Modifier.matchParentSize().drawBehind {
                        if (steps > 0 && size.width > 0f) {
                            val intervals = steps + 1
                            val stride = maxOf(1, ceil(intervals * 12.dp.toPx() / size.width).toInt())
                            for (index in stride until intervals step stride) {
                                val position = index.toFloat() / intervals
                                val x = size.width * if (rtl) 1f - position else position
                                val color = if (position <= fraction) Color.White.copy(alpha = if (enabled) 0.55f else 0.2f)
                                    else colors.onSurfaceVariant.copy(alpha = if (enabled) 0.22f else 0.1f)
                                drawCircle(color, radius = 0.9.dp.toPx(), center = Offset(x, center.y))
                            }
                        }
                    }
                )
            }
        }
    )
}
