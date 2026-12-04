package com.yunshu.time.ui.components

import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.VectorPainter
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.updateTransition
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.background
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.absoluteOffset
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.AbsoluteAlignment
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.yunshu.time.ui.theme.rememberGlassLayerBackdrop
import com.yunshu.time.ui.theme.LocalPerformanceMode
import com.yunshu.time.ui.theme.LocalGlassDark
import com.yunshu.time.ui.theme.AppShapes
import com.yunshu.time.ui.theme.LocalGlassBackdrop
import com.yunshu.time.ui.theme.glassSelectionTint
import com.yunshu.time.ui.theme.liquidGlass
import kotlin.math.abs

/** 只动画化选中透镜，选项的布局和触摸区域始终固定。 */
@Composable
internal fun LiquidSegmentedControl(
    options: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    showPressFeedback: Boolean = true,
    icons: List<ImageVector?> = emptyList()
) {
    if (options.isEmpty()) return
    val selected = selectedIndex.coerceIn(options.indices)
    val cellIcons = options.indices.map { icons.getOrNull(it) }
    if (LocalPerformanceMode.current) {
        SimpleSegmentedControl(options, selected, onSelect, modifier, showPressFeedback, cellIcons)
        return
    }
    val density = LocalDensity.current
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val textStyle = LocalTextStyle.current.copy(
        fontSize = 13.sp, fontWeight = FontWeight(if (LocalGlassDark.current) 560 else 600),
        fontFeatureSettings = "tnum"
    )
    val textMeasurer = rememberTextMeasurer()
    val labels = options.map { textMeasurer.measure(it, style = textStyle, maxLines = 1) }
    // 有图标的项按「图标 + 间隙 + 文字」重算宽度，没图标的保持原来的纯文字尺寸。
    val iconSide = 16.dp
    val iconGap = 6.dp
    val hasIcons = cellIcons.any { it != null }
    // 有图标时左右内边距收到 16dp，否则 88dp 的最小宽度装不下「图标 + 两个字」。
    val cellPadding = if (hasIcons) 16.dp else 22.dp
    val cellWidth = if (hasIcons) {
        maxOf(96.dp, with(density) { labels.maxOf { it.size.width }.toDp() } + iconSide + iconGap + cellPadding * 2)
    } else {
        maxOf(88.dp, with(density) { labels.maxOf { it.size.width }.toDp() } + 44.dp)
    }
    val gap = 2.dp
    val surfaceBackdrop = rememberGlassLayerBackdrop()

    Box(
        modifier.liquidGlass(AppShapes.pill, blurRadius = 16.dp, exportedBackdrop = surfaceBackdrop)
            .selectableGroup()
            .padding(4.dp)
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(gap)) {
            options.forEachIndexed { index, label ->
                Box(
                    Modifier.width(cellWidth)
                        .defaultMinSize(minHeight = 44.dp)
                        .selectable(
                            selected = index == selected,
                            interactionSource = remember { MutableInteractionSource() },
                            indication = if (showPressFeedback) LocalIndication.current else null,
                            role = Role.Tab,
                            onClick = { onSelect(index) }
                        )
                        .padding(horizontal = cellPadding, vertical = 8.dp),
                    contentAlignment = Alignment.Center
                ) {
                    SegmentedLabel(
                        icon = cellIcons[index],
                        label = label,
                        style = textStyle,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        iconSide = iconSide,
                        iconGap = iconGap
                    )
                }
            }
        }
        CompositionLocalProvider(LocalGlassBackdrop provides surfaceBackdrop) {
            // 字体、密度或方向改变时按新几何直接定位；首次进入不从另一端飞入。
            key(cellWidth, density.density, density.fontScale, rtl, options, cellIcons) {
                LiquidSelectionLens(
                    selected = selected,
                    labels = labels,
                    icons = cellIcons,
                    iconSide = iconSide,
                    iconGap = iconGap,
                    cellWidth = cellWidth,
                    gap = gap,
                    rtl = rtl,
                    modifier = Modifier.matchParentSize()
                )
            }
        }
    }
}

@Composable
private fun SimpleSegmentedControl(
    options: List<String>,
    selected: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier,
    showPressFeedback: Boolean,
    icons: List<ImageVector?>
) {
    val iconSide = 16.dp
    val iconGap = 6.dp
    val colors = MaterialTheme.colorScheme
    Row(
        modifier.clip(AppShapes.pill).background(colors.surfaceVariant).selectableGroup().padding(4.dp),
        horizontalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        options.forEachIndexed { index, label ->
            Box(
                Modifier.defaultMinSize(minWidth = 88.dp, minHeight = 44.dp)
                    .clip(AppShapes.pill)
                    .background(if (index == selected) colors.primary else Color.Transparent)
                    .selectable(
                        selected = index == selected,
                        interactionSource = remember { MutableInteractionSource() },
                        indication = if (showPressFeedback) LocalIndication.current else null,
                        role = Role.Tab,
                        onClick = { onSelect(index) }
                    )
                    .padding(horizontal = if (icons.any { it != null }) 16.dp else 22.dp, vertical = 8.dp),
                contentAlignment = Alignment.Center
            ) {
                SegmentedLabel(
                    icon = icons.getOrNull(index),
                    label = label,
                    style = LocalTextStyle.current.copy(fontSize = 13.sp, fontWeight = FontWeight.SemiBold),
                    color = if (index == selected) colors.onPrimary else colors.onSurfaceVariant,
                    iconSide = iconSide,
                    iconGap = iconGap
                )
            }
        }
    }
}

/** 前缘先行、后缘跟随；弹簧在反向点击时延续当前值和速度。 */
@Composable
private fun LiquidSelectionLens(
    selected: Int,
    labels: List<TextLayoutResult>,
    icons: List<ImageVector?>,
    iconSide: Dp,
    iconGap: Dp,
    cellWidth: Dp,
    gap: Dp,
    rtl: Boolean,
    modifier: Modifier = Modifier
) {
    val visualIndex = if (rtl) labels.lastIndex - selected else selected
    val targetStart = (cellWidth + gap).value * visualIndex
    // 透镜里的图标是白色实心剪影，用 VectorPainter 才能直接画进 DrawScope 并着色。
    val painters = icons.map { icon ->
        if (icon == null) null else rememberVectorPainter(icon)
    }
    val transition = updateTransition(targetState = targetStart, label = "liquidSelection")
    val left by transition.animateFloat(
        transitionSpec = {
            spring(
                dampingRatio = if (targetState < initialState) 0.8f else 1f,
                stiffness = if (targetState < initialState) 650f else Spring.StiffnessLow,
                visibilityThreshold = 0.05f
            )
        }, label = "liquidLeft"
    ) { it }
    val right by transition.animateFloat(
        transitionSpec = {
            spring(
                dampingRatio = if (targetState > initialState) 0.8f else 1f,
                stiffness = if (targetState > initialState) 650f else Spring.StiffnessLow,
                visibilityThreshold = 0.05f
            )
        }, label = "liquidRight"
    ) { it + cellWidth.value }

    BoxWithConstraints(modifier) {
        if (maxWidth <= 0.dp) return@BoxWithConstraints
        val minWidth = minOf(cellWidth.value * 0.86f, maxWidth.value)
        val start = left.coerceIn(0f, (maxWidth.value - minWidth).coerceAtLeast(0f))
        val end = right.coerceIn(start + minWidth, maxWidth.value)
        val stretch = ((end - start) / cellWidth.value - 1f).coerceIn(-0.14f, 0.75f)
        val motion = (abs(stretch) * 2f).coerceIn(0f, 1f)
        val movingRight = transition.targetState > transition.currentState

        Box(
            Modifier.align(AbsoluteAlignment.CenterLeft)
                .absoluteOffset { IntOffset(start.dp.roundToPx(), 0) }
                .width((end - start).dp)
                .fillMaxHeight(1f - stretch.coerceAtLeast(0f) * 0.14f)
                .liquidGlass(
                    AppShapes.pill,
                    glassSelectionTint(),
                    blurRadius = (8f + motion * 2f).dp,
                    refractionHeight = (10f + motion * 5f).dp,
                    refractionAmount = (24f + motion * 24f).dp
                )
                .drawBehind {
                    val glint = if (movingRight) size.width * 0.76f else size.width * 0.24f
                    drawRect(Brush.horizontalGradient(
                        listOf(Color.Transparent, Color.White.copy(alpha = motion * 0.14f), Color.Transparent),
                        startX = glint - size.width * 0.3f,
                        endX = glint + size.width * 0.3f
                    ))
                    // 白色前景只随透镜显露，底下的正常文字与点击语义各保留一份。
                    // 图标和文字当成一个整体居中，所以横向从 groupLeft 往右排。
                    val iconSidePx = iconSide.toPx()
                    val iconGapPx = iconGap.toPx()
                    labels.forEachIndexed { index, label ->
                        val position = if (rtl) labels.lastIndex - index else index
                        val cellCenter = ((cellWidth + gap) * position + cellWidth / 2).toPx()
                        val iconPainter = painters.getOrNull(index)
                        val groupWidth = label.size.width + if (iconPainter != null) iconSidePx + iconGapPx else 0f
                        val groupLeft = cellCenter - start.dp.toPx() - groupWidth / 2f
                        if (iconPainter != null) {
                            translate(
                                left = groupLeft,
                                top = (size.height - iconSidePx) / 2f
                            ) {
                                with(iconPainter) {
                                    draw(
                                        size = Size(iconSidePx, iconSidePx),
                                        colorFilter = ColorFilter.tint(Color.White, BlendMode.SrcIn)
                                    )
                                }
                            }
                        }
                        drawText(
                            label,
                            color = Color.White,
                            topLeft = Offset(
                                groupLeft + if (iconPainter != null) iconSidePx + iconGapPx else 0f,
                                (size.height - label.size.height) / 2f
                            )
                        )
                    }
                }
        )
    }
}

/** 分段控件的单元格内容：图标（可选）+ 文字，整体居中。 */
@Composable
private fun SegmentedLabel(
    icon: ImageVector?,
    label: String,
    style: TextStyle,
    color: Color,
    iconSide: Dp,
    iconGap: Dp
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(iconGap)
    ) {
        if (icon != null) {
            Icon(icon, contentDescription = null, tint = color, modifier = Modifier.size(iconSide))
        }
        Text(label, style = style, color = color, maxLines = 1)
    }
}
