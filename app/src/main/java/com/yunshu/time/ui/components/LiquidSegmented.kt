package com.yunshu.time.ui.components

import android.os.Build
import android.util.Log
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.util.lerp
import com.haooz.softglass.GlassMaterialLevel
import com.haooz.softglass.GlassPreset
import com.haooz.softglass.backdrop.GlassBackdrop
import com.haooz.softglass.backdrop.GlassEffectScope
import com.haooz.softglass.backdrop.backdrops.layerBackdrop
import com.haooz.softglass.backdrop.backdrops.rememberCombinedBackdrop
import com.haooz.softglass.backdrop.backdrops.rememberLayerBackdrop
import com.haooz.softglass.backdrop.drawBackdrop
import com.haooz.softglass.backdrop.effects.blur
import com.haooz.softglass.backdrop.effects.runtimeShaderEffect
import com.haooz.softglass.backdrop.shadow.Shadow
import com.haooz.softglass.glass.BarFill
import com.haooz.softglass.glass.BrightLargeTone
import com.haooz.softglass.glass.GlassPressLightState
import com.haooz.softglass.glass.LiquidLens
import com.haooz.softglass.glass.NoneFill
import com.haooz.softglass.glass.SOFT_GLASS_LIVE_SHADER
import com.haooz.softglass.glass.SoftGlassStyle
import com.haooz.softglass.glass.applySoftGlassLive
import com.haooz.softglass.liquidClear
import com.haooz.softglass.shape.ContinuousCapsule
import com.haooz.softglass.shape.continuousBorder
import com.haooz.softglass.tuning
import com.yunshu.time.ui.theme.AppShapes
import com.yunshu.time.ui.theme.LocalGlassBackdrop
import com.yunshu.time.ui.theme.LocalGlassDark
import com.yunshu.time.ui.theme.LocalPerformanceMode
import com.yunshu.time.ui.theme.LocalReduceMotion
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

private const val TAG = "GlassSegmented"
private const val DOCK_BAR_GLASS_KEY = "BreezeLiquidDockBar"
private const val DOCK_SLIDER_GLASS_KEY = "BreezeLiquidDockSlider"
private const val DOCK_PRESS_RADIUS_PX = 500f
private const val DOCK_PRESS_SCALE = 78f / 56f

/** 横向滑动时选中透镜相对起点的位置：一格行程对应一个选项，越界夹在首尾。 */
internal fun draggedSegmentVisualPosition(
    startVisualIndex: Float,
    dragOffsetX: Float,
    tabWidthPx: Float,
    lastIndex: Int
): Float = if (lastIndex <= 0 || tabWidthPx <= 0f) {
    0f
} else {
    (startVisualIndex + dragOffsetX / tabWidthPx).coerceIn(0f, lastIndex.toFloat())
}

/**
 * 液态玻璃分段控件，按 SoftGlass 官方底栏结构实现：
 * 可见底栏和选中滑块都是 drawBackdrop 玻璃，采样页面录制层；按压时滑块应用 LiquidLens 位移与色散，
 * 按压光由 GlassPressLightState 直接进入 SoftGlass 的运行时着色器。
 * 性能模式、无页面底衬或 Android 13 以下退回实色胶囊。
 */
@Composable
internal fun LiquidSegmentedControl(
    options: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    showPressFeedback: Boolean = true,
    icons: List<ImageVector?> = emptyList(),
    backdrop: GlassBackdrop? = null,
    enableSwipeSelection: Boolean = false
) {
    if (options.isEmpty()) return
    val selected = selectedIndex.coerceIn(options.indices)
    val cellIcons = options.indices.map { icons.getOrNull(it) }
    val pageBackdrop = backdrop ?: LocalGlassBackdrop.current
    if (LocalPerformanceMode.current || pageBackdrop == null || Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
        SimpleSegmentedControl(options, selected, onSelect, modifier, showPressFeedback, cellIcons, enableSwipeSelection)
        return
    }
    val density = LocalDensity.current
    val densityValue = density.density
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val dark = LocalGlassDark.current
    val isLightTheme = !dark
    val colors = MaterialTheme.colorScheme
    val textStyle = LocalTextStyle.current.copy(
        fontSize = 13.sp,
        fontWeight = FontWeight(if (dark) 560 else 600),
        fontFeatureSettings = "tnum"
    )
    val textMeasurer = rememberTextMeasurer()
    val labels = options.map { textMeasurer.measure(it, style = textStyle, maxLines = 1) }
    val iconSide = 16.dp
    val iconGap = 6.dp
    val hasIcons = cellIcons.any { it != null }
    val cellPadding = if (hasIcons) 16.dp else 22.dp
    val cellWidth = if (hasIcons) {
        maxOf(96.dp, with(density) { labels.maxOf { it.size.width }.toDp() } + iconSide + iconGap + cellPadding * 2)
    } else {
        maxOf(88.dp, with(density) { labels.maxOf { it.size.width }.toDp() } + 44.dp)
    }
    val gap = 2.dp
    val barWidth = cellWidth * options.size + gap * (options.size - 1).coerceAtLeast(0) + 8.dp
    val barHeight = 56.dp
    val sliderHeight = 48.dp
    val tabWidth = (barWidth - 8.dp) / options.size.toFloat()
    val barWidthPx = with(density) { barWidth.toPx() }
    val tabWidthPx = with(density) { tabWidth.toPx() }
    val shape: () -> androidx.compose.ui.graphics.Shape = remember { { ContinuousCapsule() } }

    val reduceMotion = LocalReduceMotion.current
    // 松手后先本地保持目标选项，等设置流把 selectedIndex 推回来再交还给外部状态，
    // 避免 DataStore 落盘的一两帧里透镜先弹回旧项再滑过去。
    var pendingSelection by remember { mutableStateOf<Int?>(null) }
    LaunchedEffect(selected) {
        if (pendingSelection != null) pendingSelection = null
    }
    val displayedSelected = (pendingSelection ?: selected).coerceIn(options.indices)
    val visualIndex = if (rtl) options.lastIndex - displayedSelected else displayedSelected
    val slide = remember { Animatable(visualIndex.toFloat(), 0.001f) }
    var sliding by remember { mutableStateOf(false) }
    var dragging by remember { mutableStateOf(false) }
    var dragPosition by remember { mutableFloatStateOf(visualIndex.toFloat()) }
    var dragGeneration by remember { mutableIntStateOf(0) }
    val currentDisplayedSelection by rememberUpdatedState(displayedSelected)
    val currentOnSelect by rememberUpdatedState(onSelect)
    val scope = rememberCoroutineScope()
    val previewVisualIndex = if (dragging) {
        dragPosition.roundToInt().coerceIn(options.indices)
    } else {
        visualIndex
    }
    val previewSelected = if (rtl) options.lastIndex - previewVisualIndex else previewVisualIndex
    LaunchedEffect(visualIndex, dragging) {
        if (dragging) return@LaunchedEffect
        val target = visualIndex.toFloat()
        if (slide.value != target) {
            sliding = true
            try {
                slide.animateTo(
                    target,
                    if (reduceMotion) tween(durationMillis = 140)
                    else spring(dampingRatio = 1f, stiffness = 1000f, visibilityThreshold = 0.001f)
                )
            } finally {
                sliding = false
            }
        }
    }

    // showPressFeedback 只控制水波纹；透镜鼓起与按压缩放属于材质自身反馈。
    val pressSource = remember { MutableInteractionSource() }
    val pressed by pressSource.collectIsPressedAsState()
    val lensPressed = pressed || sliding || dragging
    val pressProgress by animateFloatAsState(
        targetValue = if (lensPressed) 1f else 0f,
        animationSpec = spring(dampingRatio = 1f, stiffness = 1000f, visibilityThreshold = 0.001f),
        label = "liquidDockLensPress"
    )
    val scaleX by animateFloatAsState(
        targetValue = if (lensPressed) DOCK_PRESS_SCALE else 1f,
        animationSpec = spring(dampingRatio = 0.6f, stiffness = 250f, visibilityThreshold = 0.001f),
        label = "liquidDockScaleX"
    )
    val scaleY by animateFloatAsState(
        targetValue = if (lensPressed) DOCK_PRESS_SCALE else 1f,
        animationSpec = spring(dampingRatio = 0.7f, stiffness = 250f, visibilityThreshold = 0.001f),
        label = "liquidDockScaleY"
    )

    val barStyle = remember(dark) {
        GlassPreset.Default.style
            .copy(fill = BarFill, tone = BrightLargeTone)
            .filled(dark)
            .copy(liquidRefraction = true)
            .liquidClear()
    }
    val barBlur = remember { GlassMaterialLevel.LIQUID.tuning().blurDp.dp }
    val barEffects: GlassEffectScope.() -> Unit = remember(barStyle, barBlur, densityValue) {
        {
            blur(barBlur.toPx())
            val paddingPx = padding
            val panelWidth = size.width
            val panelHeight = size.height
            runtimeShaderEffect(
                key = "${DOCK_BAR_GLASS_KEY}_${panelWidth.toInt()}x${panelHeight.toInt()}" +
                    "_p${paddingPx.toInt()}_d${densityValue.toInt()}",
                shaderString = SOFT_GLASS_LIVE_SHADER,
                uniformShaderName = "content"
            ) {
                applySoftGlassLive(
                    style = barStyle,
                    panelWidth = panelWidth,
                    panelHeight = panelHeight,
                    padding = paddingPx,
                    density = densityValue
                )
            }
        }
    }
    val sliderEffects: GlassEffectScope.() -> Unit = remember(dark, densityValue) {
        {
            val progress = pressProgress.coerceIn(0f, 1f)
            val lensStyle = dockLensStyle(dark, progress, densityValue)
            val panelWidth = size.width
            val panelHeight = size.height
            val paddingPx = padding
            runtimeShaderEffect(
                key = "${DOCK_SLIDER_GLASS_KEY}_${panelWidth.toInt()}x${panelHeight.toInt()}" +
                    "_p${paddingPx.toInt()}_d${densityValue.toInt()}",
                shaderString = SOFT_GLASS_LIVE_SHADER,
                uniformShaderName = "content"
            ) {
                applySoftGlassLive(
                    style = lensStyle,
                    panelWidth = panelWidth,
                    panelHeight = panelHeight,
                    padding = paddingPx,
                    density = densityValue
                )
            }
        }
    }

    val pressLight = remember { GlassPressLightState() }
    LaunchedEffect(pressLight, tabWidthPx, barWidthPx, dark) {
        snapshotFlow {
            val progress = pressProgress.coerceIn(0f, 1f)
            val visualPosition = if (dragging) dragPosition else slide.value
            val centerX = (visualPosition + 0.5f) * tabWidthPx - barWidthPx * 0.5f
            progress to centerX
        }.collect { (progress, centerX) ->
            if (progress <= 0.0005f) {
                pressLight.clear()
            } else {
                val radius = DOCK_PRESS_RADIUS_PX * 0.2f + (DOCK_PRESS_RADIUS_PX - DOCK_PRESS_RADIUS_PX * 0.2f) * progress
                pressLight.update(
                    active = true,
                    x = centerX,
                    y = 0f,
                    radius = radius,
                    intensity = (if (dark) 1f else 0.8f) * progress,
                    ambient = 0.4f,
                    diffuse = 0.4f,
                    heightRatio = 0.4f,
                    noise = 0.08f
                )
            }
        }
    }
    DisposableEffect(pressLight) {
        onDispose { pressLight.clear() }
    }

    val tabsBackdrop = rememberLayerBackdrop()
    val sliderBackdrop = rememberCombinedBackdrop(pageBackdrop, tabsBackdrop)
    val recordKey = remember(dark, barStyle, options, cellIcons, barWidth) {
        listOf(dark, barStyle, options, cellIcons, barWidth)
    }
    val recordProbe = remember { FloatArray(2) }
    val mustRecord: () -> Boolean = remember {
        {
            val progress = pressProgress.coerceIn(0f, 1f)
            val position = if (dragging) dragPosition else slide.value
            val changed = progress != recordProbe[0] || position != recordProbe[1]
            recordProbe[0] = progress
            recordProbe[1] = position
            changed
        }
    }
    val sliderShadow: () -> Shadow? = remember {
        {
            val progress = pressProgress.coerceIn(0f, 1f)
            if (progress > 0.001f) {
                Shadow(
                    radius = 24.dp,
                    offset = DpOffset.Zero,
                    color = Color.Black.copy(alpha = 0.1f),
                    alpha = progress
                )
            } else null
        }
    }
    val sliderSurface: DrawScope.() -> Unit = remember(isLightTheme) {
        {
            val progress = pressProgress.coerceIn(0f, 1f)
            drawRect(
                if (isLightTheme) Color.Black.copy(alpha = 0.06f) else Color.White.copy(alpha = 0.1f),
                alpha = 1f - progress
            )
            drawRect(Color.Black.copy(alpha = 0.03f * progress))
        }
    }

    val dragModifier = if (!enableSwipeSelection || options.size <= 1) {
        Modifier
    } else {
        Modifier.pointerInput(options.size, rtl, tabWidthPx) {
            var dragStartSelection = selected
            var accumulatedOffsetX = 0f
            detectHorizontalDragGestures(
                onDragStart = {
                    dragGeneration += 1
                    dragStartSelection = currentDisplayedSelection
                    pendingSelection = null
                    accumulatedOffsetX = 0f
                    val startVisual = if (rtl) options.lastIndex - dragStartSelection else dragStartSelection
                    dragging = true
                    dragPosition = startVisual.toFloat()
                },
                onHorizontalDrag = { change, dragAmount ->
                    change.consume()
                    accumulatedOffsetX += dragAmount
                    val startVisual = if (rtl) options.lastIndex - dragStartSelection else dragStartSelection
                    dragPosition = draggedSegmentVisualPosition(
                        startVisualIndex = startVisual.toFloat(),
                        dragOffsetX = accumulatedOffsetX,
                        tabWidthPx = tabWidthPx,
                        lastIndex = options.lastIndex
                    )
                },
                onDragEnd = {
                    val generation = dragGeneration
                    val releasePosition = dragPosition
                    val targetVisual = releasePosition.roundToInt().coerceIn(options.indices)
                    val target = if (rtl) options.lastIndex - targetVisual else targetVisual
                    val from = dragStartSelection
                    scope.launch {
                        if (dragGeneration != generation) return@launch
                        slide.snapTo(releasePosition)
                        if (dragGeneration != generation) return@launch
                        dragging = false
                        if (target != from) {
                            pendingSelection = target
                            Log.i(TAG, "底部切换栏横向滑动：${options.getOrNull(from)} → ${options.getOrNull(target)}（松手提交）")
                            currentOnSelect(target)
                        } else {
                            Log.i(TAG, "底部切换栏横向滑动未跨项：仍为${options.getOrNull(from)}")
                        }
                    }
                },
                onDragCancel = {
                    val generation = dragGeneration
                    val releasePosition = dragPosition
                    val from = dragStartSelection
                    scope.launch {
                        if (dragGeneration != generation) return@launch
                        slide.snapTo(releasePosition)
                        if (dragGeneration != generation) return@launch
                        dragging = false
                        Log.i(TAG, "底部切换栏横向滑动取消：回到${options.getOrNull(from)}")
                    }
                }
            )
        }
    }

    Box(modifier = modifier.size(barWidth, barHeight).then(dragModifier)) {
        // 录制副本：只供选中滑块采样，内含经 SoftGlass 渲染的底栏玻璃与按压时放大的标签。
        Box(
            Modifier
                .matchParentSize()
                .clearAndSetSemantics { }
                .layerBackdrop(tabsBackdrop, recordKey = recordKey, mustRecord = mustRecord)
        ) {
            Box(
                Modifier
                    .matchParentSize()
                    .padding(2.5.dp)
                    .drawBackdrop(
                        backdrop = pageBackdrop,
                        shape = shape,
                        effects = barEffects,
                        pressLight = pressLight
                    )
            )
            Row(
                modifier = Modifier.matchParentSize().padding(4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                options.forEachIndexed { index, label ->
                    val isSelected = index == previewSelected
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .graphicsLayer {
                                val scale = lerp(1f, 1.2f, pressProgress.coerceIn(0f, 1f))
                                this.scaleX = scale
                                this.scaleY = scale
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        SegmentedLabel(
                            icon = cellIcons[index],
                            label = label,
                            style = if (isSelected) {
                                textStyle.copy(fontWeight = FontWeight(if (dark) 600 else 680))
                            } else textStyle,
                            color = if (isSelected) colors.onSurface else colors.onSurfaceVariant,
                            iconSide = iconSide,
                            iconGap = iconGap
                        )
                    }
                }
            }
        }

        // 可见底栏：直接采样页面录制层，整条胶囊都是 SoftGlass 液态玻璃。
        Row(
            modifier = Modifier
                .drawBackdrop(
                    backdrop = pageBackdrop,
                    shape = shape,
                    effects = barEffects,
                    shadow = null,
                    layerBlock = {
                        val progress = pressProgress.coerceIn(0f, 1f)
                        val scale = 1f + 0.08f * progress
                        this.scaleX = scale
                        this.scaleY = scale
                    },
                    pressLight = pressLight
                )
                .height(barHeight)
                .fillMaxWidth()
                .padding(4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            options.forEachIndexed { index, label ->
                val isSelected = index == previewSelected
                Box(
                    Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .selectable(
                            selected = index == displayedSelected,
                            interactionSource = pressSource,
                            indication = if (showPressFeedback) LocalIndication.current else null,
                            role = Role.Tab,
                            onClick = {
                                pendingSelection = null
                                currentOnSelect(index)
                            }
                        )
                        .padding(horizontal = 4.dp, vertical = 8.dp),
                    contentAlignment = Alignment.Center
                ) {
                    SegmentedLabel(
                        icon = cellIcons[index],
                        label = label,
                        style = if (isSelected) {
                            textStyle.copy(fontWeight = FontWeight(if (dark) 600 else 680))
                        } else textStyle,
                        color = if (isSelected) colors.onSurface else colors.onSurfaceVariant,
                        iconSide = iconSide,
                        iconGap = iconGap
                    )
                }
            }
        }

        // 选中滑块：采样「页面内容 + 底栏玻璃副本」的组合层；按压时整体鼓起并由 LiquidLens 弯折、色散。
        Box(
            Modifier
                .padding(start = 4.dp, top = 4.dp)
                .size(tabWidth, sliderHeight)
                .graphicsLayer {
                    translationX = (if (dragging) dragPosition else slide.value) * tabWidthPx
                }
                .drawBackdrop(
                    backdrop = sliderBackdrop,
                    shape = shape,
                    effects = sliderEffects,
                    shadow = sliderShadow,
                    layerBlock = {
                        val sx = scaleX
                        val sy = scaleY
                        this.scaleX = sx
                        this.scaleY = sy
                    },
                    onDrawSurface = sliderSurface,
                    pressLight = pressLight
                )
                .continuousBorder(
                    width = { 1.2.dp },
                    color = {
                        val alpha = 0.5f * pressProgress.coerceIn(0f, 1f)
                        (if (isLightTheme) Color.White else Color.Gray).copy(alpha = alpha)
                    },
                    shape = ContinuousCapsule()
                )
        )
    }
}

private fun dockLensStyle(isDark: Boolean, progress: Float, density: Float): SoftGlassStyle {
    val p = progress.coerceIn(0f, 1f)
    return GlassPreset.Default.style
        .copy(fill = NoneFill, tone = BrightLargeTone)
        .filled(isDark)
        .copy(liquidRefraction = true)
        .liquidClear()
        .copy(
            // 滑块比底栏小得多，倒角带按 14dp 收窄，内部保持清透，只有按压边缘进入液态折射与色散。
            // 静止时关闭折射、边光与染色：滑块只透出录制的底栏玻璃。
            edgeWidth = 14f * density,
            refractionScale = p,
            edgeHighlight = p > 0.001f,
            liquidLens = LiquidLens(
                refractionHeight = (10f * p).dp,
                refractionAmount = (22f * p).dp,
                depthEffect = true,
                chromaticAberration = 3.6f * p
            ),
            glassColor = Color.White,
            glassColorMix = 0.02f * p,
            unshade = 0.015f * p,
            bodyDensity = 0.05f * p,
            innerColorWhite = 0.03f * p,
            innerColorMix = 0.02f * p,
            innerBottom = 0.02f * p,
            saturation = 1f + 0.05f * p,
            luminanceAmount = 0.01f * p,
            darker = 0.01f * p,
            reflectionStrength = 0.9f,
            reflectionLighten = 1.15f + 0.15f * p,
            lightIntensity = 1.3f + 0.9f * p,
            lightOppositeIntensity = 0.72f + 0.28f * p
        )
}

@Composable
private fun SimpleSegmentedControl(
    options: List<String>,
    selected: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier,
    showPressFeedback: Boolean,
    icons: List<ImageVector?>,
    enableSwipeSelection: Boolean
) {
    val iconSide = 16.dp
    val iconGap = 6.dp
    val colors = MaterialTheme.colorScheme
    val density = LocalDensity.current
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    var widthPx by remember { mutableIntStateOf(0) }
    var pendingSelection by remember { mutableStateOf<Int?>(null) }
    LaunchedEffect(selected) {
        if (pendingSelection != null) pendingSelection = null
    }
    val displayedSelected = (pendingSelection ?: selected).coerceIn(options.indices)
    var dragging by remember { mutableStateOf(false) }
    var previewVisualPosition by remember {
        mutableFloatStateOf((if (rtl) options.lastIndex - displayedSelected else displayedSelected).toFloat())
    }
    val currentDisplayedSelection by rememberUpdatedState(displayedSelected)
    val currentOnSelect by rememberUpdatedState(onSelect)
    val tabStepPx = ((widthPx - with(density) { 8.dp.toPx() }) / options.size).coerceAtLeast(1f)
    val previewVisualIndex = previewVisualPosition.roundToInt().coerceIn(options.indices)
    val previewSelected = if (dragging) {
        if (rtl) options.lastIndex - previewVisualIndex else previewVisualIndex
    } else {
        displayedSelected
    }
    val dragModifier = if (!enableSwipeSelection || options.size <= 1) {
        Modifier
    } else {
        Modifier.pointerInput(options.size, rtl, tabStepPx) {
            var dragStartSelection = selected
            var accumulatedOffsetX = 0f
            detectHorizontalDragGestures(
                onDragStart = {
                    dragStartSelection = currentDisplayedSelection
                    pendingSelection = null
                    accumulatedOffsetX = 0f
                    val startVisual = if (rtl) options.lastIndex - dragStartSelection else dragStartSelection
                    dragging = true
                    previewVisualPosition = startVisual.toFloat()
                },
                onHorizontalDrag = { change, dragAmount ->
                    change.consume()
                    accumulatedOffsetX += dragAmount
                    val startVisual = if (rtl) options.lastIndex - dragStartSelection else dragStartSelection
                    previewVisualPosition = draggedSegmentVisualPosition(
                        startVisualIndex = startVisual.toFloat(),
                        dragOffsetX = accumulatedOffsetX,
                        tabWidthPx = tabStepPx,
                        lastIndex = options.lastIndex
                    )
                },
                onDragEnd = {
                    val targetVisual = previewVisualPosition.roundToInt().coerceIn(options.indices)
                    val target = if (rtl) options.lastIndex - targetVisual else targetVisual
                    val from = dragStartSelection
                    dragging = false
                    if (target != from) {
                        pendingSelection = target
                        Log.i(TAG, "底部切换栏横向滑动：${options.getOrNull(from)} → ${options.getOrNull(target)}（松手提交，简洁样式）")
                        currentOnSelect(target)
                    } else {
                        Log.i(TAG, "底部切换栏横向滑动未跨项：仍为${options.getOrNull(from)}（简洁样式）")
                    }
                },
                onDragCancel = {
                    dragging = false
                    Log.i(TAG, "底部切换栏横向滑动取消：回到${options.getOrNull(dragStartSelection)}（简洁样式）")
                }
            )
        }
    }
    Row(
        modifier
            .onSizeChanged { widthPx = it.width }
            .then(dragModifier)
            .clip(AppShapes.pill)
            .background(colors.surfaceVariant)
            .selectableGroup()
            .padding(4.dp),
        horizontalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        options.forEachIndexed { index, label ->
            val isSelected = index == previewSelected
            Box(
                Modifier.defaultMinSize(minWidth = 88.dp, minHeight = 44.dp)
                    .clip(AppShapes.pill)
                    .background(if (isSelected) colors.primary else Color.Transparent)
                    .selectable(
                        selected = index == displayedSelected,
                        interactionSource = remember { MutableInteractionSource() },
                        indication = if (showPressFeedback) LocalIndication.current else null,
                        role = Role.Tab,
                        onClick = {
                            pendingSelection = null
                            currentOnSelect(index)
                        }
                    )
                    .padding(horizontal = if (icons.any { it != null }) 16.dp else 22.dp, vertical = 8.dp),
                contentAlignment = Alignment.Center
            ) {
                SegmentedLabel(
                    icon = icons.getOrNull(index),
                    label = label,
                    style = LocalTextStyle.current.copy(
                        fontSize = 13.sp,
                        fontWeight = FontWeight(if (LocalGlassDark.current) 560 else 600)
                    ),
                    color = if (isSelected) colors.onPrimary else colors.onSurfaceVariant,
                    iconSide = iconSide,
                    iconGap = iconGap
                )
            }
        }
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
