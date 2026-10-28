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
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.yunshu.time.ui.theme.AppShapes
import com.yunshu.time.ui.theme.LocalPerformanceMode
import com.yunshu.time.ui.theme.glassSelectionTint
import com.yunshu.time.ui.theme.liquidGlass
import kotlin.math.ceil
import kotlin.math.abs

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
    val span = valueRange.endInclusive - valueRange.start
    val fraction = if (span > 0f) ((value - valueRange.start) / span).coerceIn(0f, 1f) else 0f
    val followedFraction by animateFloatAsState(
        fraction,
        spring(dampingRatio = 1f, stiffness = 650f),
        label = "sliderValueFollow"
    )
    val dragMotion by animateFloatAsState(
        if (enabled && dragged) ((fraction - followedFraction) * 24f).coerceIn(-1f, 1f) else 0f,
        spring(dampingRatio = 0.8f, stiffness = 650f),
        label = "sliderDragMotion"
    )
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    // 原生 Slider 始终立即更新数值和滑块中心；跟随仅作用于绘制层，偏移最多 2dp。
    // Compose 动画自动遵守系统动画时长设置，关闭动画后保留即时按压反馈。
    val thumbMotion = Modifier.graphicsLayer {
        val press = interaction
        val follow = dragMotion.coerceIn(-1f, 1f)
        val direction = if (rtl) -follow else follow
        scaleX = 1f + press * (if (simple) 0.35f else 0.14f) + abs(follow) * 0.16f
        scaleY = 1f - press * 0.08f
        translationX = -direction * 2.dp.toPx()
        rotationZ = -direction * if (simple) 0.8f else 2f
    }

    if (simple) {
        androidx.compose.material3.Slider(
            value = value, onValueChange = onValueChange,
            modifier = modifier.semantics { if (!enabled) disabled() }, enabled = enabled,
            onValueChangeFinished = onValueChangeFinished, valueRange = valueRange, steps = steps,
            interactionSource = source,
            thumb = {
                androidx.compose.material3.SliderDefaults.Thumb(
                    interactionSource = source,
                    enabled = enabled,
                    modifier = thumbMotion
                )
            }
        )
        return
    }
    val colors = MaterialTheme.colorScheme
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
            // 测量尺寸固定，变形只作用于绘制层，不改变轨道端点或手指与数值的映射。
            Box(
                Modifier.size(48.dp).drawBehind {
                    drawOval(
                        colors.primary.copy(alpha = if (enabled) maxOf(interaction.coerceIn(0f, 1f) * 0.12f, if (focused) 0.12f else 0f) else 0f),
                        topLeft = Offset(1.dp.toPx(), 5.dp.toPx()),
                        size = Size(size.width - 2.dp.toPx(), size.height - 10.dp.toPx())
                    )
                },
                contentAlignment = Alignment.Center
            ) {
                Box(
                    Modifier.size(width = 40.dp, height = 30.dp)
                        .then(thumbMotion)
                        .liquidGlass(
                            AppShapes.pill,
                            colors.surface.copy(alpha = if (enabled) 0.72f else 0.45f),
                            blurRadius = 10.dp,
                            refractionHeight = (9f + interaction * 3f).dp,
                            refractionAmount = (22f + interaction * 18f).dp
                        )
                        .drawBehind {
                            val grip = colors.primary.copy(alpha = if (enabled) 0.8f else 0.3f)
                            for (direction in listOf(-1, 1)) {
                                val x = center.x + direction * 2.5.dp.toPx()
                                drawLine(
                                    grip,
                                    Offset(x, center.y - 4.dp.toPx()),
                                    Offset(x, center.y + 4.dp.toPx()),
                                    strokeWidth = 1.5.dp.toPx(),
                                    cap = StrokeCap.Round
                                )
                            }
                        }
                )
            }
        },
        track = { state ->
            val span = state.valueRange.endInclusive - state.valueRange.start
            val fraction = if (span > 0f) ((state.value - state.valueRange.start) / span).coerceIn(0f, 1f) else 0f
            Box(
                Modifier.fillMaxWidth().height(10.dp)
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
