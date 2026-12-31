package com.yunshu.time.ui.theme

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.foundation.IndicationNodeFactory
import androidx.compose.foundation.interaction.FocusInteraction
import androidx.compose.foundation.interaction.HoverInteraction
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.node.DelegatableNode
import androidx.compose.ui.node.DrawModifierNode
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * NexioUI 的按压高光反馈（参照 NexioUI `NexioIndication` 的弹簧参数与叠层增量）：
 * 以 `onBackground` 色在整块内容上叠加淡层——浅色模式略压暗，深色模式提亮，
 * 不使用 Material 水波纹；悬停、聚焦与按压共用同一层，并在释放时用欠阻尼弹簧回落。
 */
@Immutable
data class NexioIndication(
    private val color: Color = Color.Black
) : IndicationNodeFactory {
    override fun create(interactionSource: InteractionSource): DelegatableNode =
        NexioIndicationNode(interactionSource, color)

    private class NexioIndicationNode(
        private val interactionSource: InteractionSource,
        private val color: Color
    ) : Modifier.Node(), DrawModifierNode {
        private var isPressed = false
        private var isHovered = false
        private var isFocused = false
        private val animatedAlpha = Animatable(0f)
        private var animationJob: Job? = null

        private fun targetAlpha(): Float = clampAlpha(
            (if (isHovered) HOVER_ALPHA else 0f) +
                (if (isFocused) FOCUS_ALPHA else 0f) +
                (if (isPressed) PRESS_ALPHA else 0f)
        )

        override fun onAttach() {
            coroutineScope.launch {
                interactionSource.interactions.collect { interaction ->
                    val previousPressed = isPressed
                    val previousHovered = isHovered
                    val previousFocused = isFocused
                    when (interaction) {
                        is PressInteraction.Press -> isPressed = true
                        is PressInteraction.Release, is PressInteraction.Cancel -> isPressed = false
                        is HoverInteraction.Enter -> isHovered = true
                        is HoverInteraction.Exit -> isHovered = false
                        is FocusInteraction.Focus -> isFocused = true
                        is FocusInteraction.Unfocus -> isFocused = false
                        else -> return@collect
                    }
                    val target = targetAlpha()
                    // 与参考实现同参：按压进入 1.0/0.2s，按压释放 0.95/0.35s（欠阻尼回弹）；
                    // 悬停/聚焦更舒缓，避免指针移动时闪烁。
                    val spec = when {
                        previousPressed != isPressed ->
                            if (isPressed) PressEnterSpring else PressExitSpring
                        previousHovered != isHovered ->
                            if (isHovered) HoverEnterSpring else HoverExitSpring
                        previousFocused != isFocused ->
                            if (isFocused) HoverEnterSpring else HoverExitSpring
                        else -> return@collect
                    }
                    animationJob?.cancel()
                    animationJob = coroutineScope.launch {
                        animatedAlpha.animateTo(targetValue = target, animationSpec = spec)
                    }
                }
            }
        }

        override fun ContentDrawScope.draw() {
            drawContent()
            val alpha = animatedAlpha.value
            if (alpha > 0f) drawRect(color = color, alpha = alpha, size = size)
        }
    }

    private companion object {
        /** 按压叠层增量（与 NexioUI 参考一致）。 */
        const val PRESS_ALPHA = 0.10f
        const val FOCUS_ALPHA = 0.08f
        const val HOVER_ALPHA = 0.06f

        /** 以响应时长换算刚度：stiffness = (2π / response)²。 */
        val PressEnterSpring = spring<Float>(dampingRatio = 1.0f, stiffness = 986.96f)
        val PressExitSpring = spring<Float>(dampingRatio = 0.95f, stiffness = 322.51f)
        val HoverEnterSpring = spring<Float>(dampingRatio = 1.0f, stiffness = 109.66f)
        val HoverExitSpring = spring<Float>(dampingRatio = 0.96f, stiffness = 986.96f)

        fun clampAlpha(value: Float): Float = value.coerceIn(0f, 0.24f)
    }
}
