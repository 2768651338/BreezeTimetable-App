package com.yunshu.time.ui.timetable

import android.os.Build
import android.util.Log
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredHeight
import androidx.compose.foundation.layout.requiredWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.yunshu.time.ui.theme.AppIcons
import com.yunshu.time.ui.theme.AppShapes
import com.yunshu.time.ui.theme.LocalGlassBackdrop
import com.yunshu.time.ui.theme.LocalGlassDark
import com.yunshu.time.ui.theme.LocalPerformanceMode
import com.yunshu.time.ui.theme.LocalReduceMotion
import com.yunshu.time.ui.theme.nexioSurface
import kotlin.math.pow

internal const val MORE_MENU_LOG_TAG = "TimetableMoreMenu"

internal const val MORE_MENU_ROW_STAGGER = 0.075f
internal const val MORE_MENU_REVEAL_AT = 0.72f
private const val MORE_MENU_SHADOW_START = 0.28f
private const val MORE_MENU_REVEAL_SLANT = 0.22f
private const val MORE_MENU_REVEAL_FEATHER = 0.16f

private val MoreMenuOpenSpring = spring<Float>(
    dampingRatio = 0.78f,
    stiffness = 420f,
    visibilityThreshold = 0.001f
)
private val MoreMenuCloseTween = tween<Float>(
    durationMillis = 160,
    easing = CubicBezierEasing(0.1f, 0.8f, 0.3f, 1f)
)

/** 各行共用一次弹簧进度：上排先起，下排错峰追上；收起时下排先消失，上排多留片刻。 */
internal fun moreMenuRowProgress(openProgress: Float, rowIndex: Int): Float {
    if (rowIndex <= 0) return openProgress
    val delay = (MORE_MENU_ROW_STAGGER * rowIndex).coerceAtMost(0.9f)
    return (openProgress - delay) / (1f - delay)
}

internal fun moreMenuRevealProgress(openProgress: Float): Float =
    (openProgress / MORE_MENU_REVEAL_AT).coerceIn(0f, 1f)

internal fun moreMenuShadowProgress(openProgress: Float): Float =
    ((openProgress - MORE_MENU_SHADOW_START) / (1f - MORE_MENU_SHADOW_START)).coerceIn(0f, 1f)

internal fun moreMenuItemScale(rowProgress: Float): Float = 0.5f + 0.5f * rowProgress

internal fun moreMenuItemAlpha(rowProgress: Float): Float =
    rowProgress.coerceIn(0f, 1f).pow(1.5f)

private data class MoreMenuEntry(
    val label: String,
    val icon: ImageVector,
    val enabled: Boolean,
    val action: () -> Unit
)

/**
 * 从罩面擦开、浮层弹入到快速缩回锚点的首页更多菜单。
 * 进度只有一个 Animatable：连续开合直接反向，不重置起点、不叠加多个动画。
 */
@Composable
internal fun TimetableMoreMenuOverlay(
    visible: Boolean,
    fileImportBusy: Boolean,
    editing: Boolean,
    onDismissRequest: () -> Unit,
    onEduImport: () -> Unit,
    onFileImport: () -> Unit,
    onManualAdd: () -> Unit,
    returnFocusRequester: FocusRequester
) {
    val reduceMotion = LocalReduceMotion.current
    val performanceMode = LocalPerformanceMode.current
    val dark = LocalGlassDark.current
    val backdrop = LocalGlassBackdrop.current
    val hostView = LocalView.current
    val hardwareAccelerated = hostView.isHardwareAccelerated
    val realGlass = !performanceMode && backdrop != null &&
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && hardwareAccelerated
    val progress = remember { Animatable(0f) }
    var rendered by remember { mutableStateOf(false) }
    var hadOpened by remember { mutableStateOf(false) }
    var committing by remember { mutableStateOf(false) }
    var focusedRow by remember { mutableIntStateOf(0) }
    val rowFocusRequesters = remember { List(3) { FocusRequester() } }
    val currentOnDismissRequest by rememberUpdatedState(onDismissRequest)

    LaunchedEffect(visible, reduceMotion) {
        if (visible) {
            rendered = true
            if (reduceMotion) progress.snapTo(1f)
            else progress.animateTo(1f, MoreMenuOpenSpring)
        } else if (rendered) {
            if (reduceMotion) progress.snapTo(0f)
            else progress.animateTo(0f, MoreMenuCloseTween)
            rendered = false
            Log.i(MORE_MENU_LOG_TAG, "更多菜单收起完成")
        }
    }
    LaunchedEffect(visible) {
        if (visible) committing = false
    }
    LaunchedEffect(visible, rendered) {
        if (visible && rendered) {
            hadOpened = true
            focusedRow = 0
            withFrameNanos { }
            hostView.requestFocus()
            rowFocusRequesters[0].requestFocus()
        } else if (!visible && !rendered && hadOpened) {
            hadOpened = false
            // 等浮层离场后再把焦点交还顶栏「更多」。
            hostView.requestFocus()
            returnFocusRequester.requestFocus()
        }
    }

    BackHandler(enabled = visible) {
        Log.i(MORE_MENU_LOG_TAG, "收起更多菜单：系统返回")
        currentOnDismissRequest()
    }

    if (!rendered) return

    val openProgress = progress.value
    val revealProgress = moreMenuRevealProgress(openProgress)
    val shadowProgress = moreMenuShadowProgress(openProgress)
    val direction = if (LocalLayoutDirection.current == LayoutDirection.Ltr) 1f else -1f
    val density = LocalDensity.current
    val rowShiftPx = with(density) { 8.dp.toPx() }
    val screenWidth = LocalConfiguration.current.screenWidthDp.dp
    val cardWidth = if (screenWidth >= 280.dp) minOf(184.dp, screenWidth - 68.dp) else screenWidth - 24.dp
    val rowHeight = 48.dp
    val verticalPadding = 6.dp
    val cardHeight = rowHeight * 3 + verticalPadding * 2
    val settledGlass = realGlass && openProgress >= MORE_MENU_REVEAL_AT
    val elevation = (0.8f + 4.2f * shadowProgress).dp
    val veilBrush = remember(dark) {
        if (dark) Brush.verticalGradient(listOf(Color(0xFF252B38), Color(0xFF1A1E29)))
        else Brush.verticalGradient(listOf(Color(0xFFFDFEFF), Color(0xFFF3F6FB)))
    }
    val entries = listOf(
        MoreMenuEntry("教务导入", AppIcons.upload, enabled = true, action = onEduImport),
        MoreMenuEntry(
            if (fileImportBusy) "正在处理备份…" else "从文件导入",
            AppIcons.download,
            enabled = !fileImportBusy,
            action = onFileImport
        ),
        MoreMenuEntry(
            if (editing) "退出编辑" else "手动添加",
            AppIcons.pencil,
            enabled = true,
            action = onManualAdd
        )
    )
    val enabledRows = entries.indices.filter { entries[it].enabled }
    val labelColor = MaterialTheme.colorScheme.onSurface
    val iconColor = MaterialTheme.colorScheme.onSurfaceVariant
    val labelWeight = FontWeight(if (dark) 460 else 500)
    val shadowInk = Color(0xFF0B1018)
    val panelScale = moreMenuItemScale(openProgress)

    Box(Modifier.fillMaxSize()) {
        if (visible) {
            Box(
                Modifier.matchParentSize().pointerInput(Unit) {
                    detectTapGestures(
                        onTap = {
                            Log.i(MORE_MENU_LOG_TAG, "收起更多菜单：点击菜单外区域")
                            currentOnDismissRequest()
                        }
                    )
                }
            )
        }
        Box(
            modifier = Modifier
                .align(Alignment.TopEnd)
                .statusBarsPadding()
                .padding(end = 12.dp)
                .width(cardWidth)
                .height(cardHeight)
        ) {
            // 玻璃采样层按实际缩放后的尺寸重新布局，避免图形层包住 SoftGlass 导致采样失效。
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .requiredWidth(cardWidth * panelScale)
                    .requiredHeight(cardHeight * panelScale)
            ) {
                if (settledGlass) {
                    Box(
                        Modifier
                            .matchParentSize()
                            .nexioSurface(shape = AppShapes.card, elevation = elevation, rimAlpha = 0.9f)
                    )
                } else {
                    if (!performanceMode && shadowProgress > 0.001f) {
                        // 投影单独放在罩面离屏层之外，避免圆角外的弥散阴影被 DstIn 层裁掉。
                        Box(
                            Modifier
                                .matchParentSize()
                                .graphicsLayer { alpha = shadowProgress }
                                .shadow(
                                    elevation = elevation,
                                    shape = AppShapes.card,
                                    clip = false,
                                    ambientColor = shadowInk.copy(alpha = if (dark) 0.18f else 0.05f),
                                    spotColor = shadowInk.copy(alpha = if (dark) 0.28f else 0.10f)
                                )
                        )
                    }
                    Box(
                        Modifier
                            .matchParentSize()
                            .sweepRevealMask { moreMenuRevealProgress(progress.value) }
                            .background(brush = veilBrush, shape = AppShapes.card)
                    )
                }
            }
            if (visible) {
                Box(
                    Modifier.matchParentSize().pointerInput(Unit) {
                        detectTapGestures(onTap = { })
                    }
                )
            }
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .graphicsLayer {
                        scaleX = panelScale
                        scaleY = panelScale
                        transformOrigin = TransformOrigin(if (direction > 0f) 1f else 0f, 0f)
                    }
                    .padding(vertical = verticalPadding)
                    .then(if (visible) Modifier else Modifier.clearAndSetSemantics { })
                    .onPreviewKeyEvent { event ->
                        if (!visible || event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                        val previous = event.key == Key.DirectionUp || event.key == Key.DirectionLeft ||
                            (event.key == Key.Tab && event.isShiftPressed)
                        val next = event.key == Key.DirectionDown || event.key == Key.DirectionRight ||
                            (event.key == Key.Tab && !event.isShiftPressed)
                        if (!previous && !next) return@onPreviewKeyEvent false
                        val currentIndex = enabledRows.indexOf(focusedRow).takeIf { it >= 0 } ?: 0
                        val target = if (previous) {
                            if (currentIndex <= 0) enabledRows.last() else enabledRows[currentIndex - 1]
                        } else {
                            if (currentIndex >= enabledRows.lastIndex) enabledRows.first() else enabledRows[currentIndex + 1]
                        }
                        focusedRow = target
                        rowFocusRequesters.getOrNull(target)?.requestFocus()
                        true
                    }
            ) {
                entries.forEachIndexed { index, entry ->
                    val rowProgress = moreMenuRowProgress(openProgress, index)
                    val rowAlpha = moreMenuItemAlpha(rowProgress)
                    val settled = rowProgress.coerceIn(0f, 1f)
                    val interactionSource = remember { MutableInteractionSource() }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(rowHeight)
                            .graphicsLayer {
                                alpha = rowAlpha
                                translationX = direction * (1f - settled) * rowShiftPx
                            }
                            .focusRequester(rowFocusRequesters[index])
                            .onFocusChanged { if (it.isFocused) focusedRow = index }
                            .clickable(
                                interactionSource = interactionSource,
                                indication = LocalIndication.current,
                                enabled = entry.enabled && visible && !committing,
                                role = Role.Button,
                                onClickLabel = entry.label
                            ) {
                                if (committing) return@clickable
                                committing = true
                                Log.i(
                                    MORE_MENU_LOG_TAG,
                                    "选择更多菜单项：key=${when (index) { 0 -> "edu_import"; 1 -> "file_import"; else -> "manual_add" }} label=${entry.label}"
                                )
                                currentOnDismissRequest()
                                entry.action()
                            }
                            .padding(horizontal = 14.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        // 只模糊行内图文，不包裹可点击/聚焦的外层，动态滤镜退场不会打断焦点。
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .blur(
                                    (if (reduceMotion) 0f else (1f - rowAlpha).coerceIn(0f, 1f) * 4.5f).dp
                                ),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = entry.icon,
                                contentDescription = null,
                                tint = if (entry.enabled) iconColor else iconColor.copy(alpha = 0.45f),
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(Modifier.width(10.dp))
                            Text(
                                text = entry.label,
                                color = if (entry.enabled) labelColor else labelColor.copy(alpha = 0.55f),
                                fontSize = 13.sp,
                                fontWeight = labelWeight,
                                lineHeight = 17.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * 普通 Compose 绘制的罩面擦除：从起始上角向右下推进，前缘带软渐变尾迹。
 * 不包裹 SoftGlass 的 drawBackdrop，避免独立离屏层打断真实玻璃采样。
 */
private fun Modifier.sweepRevealMask(reveal: () -> Float): Modifier =
    this
        .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
        .drawWithContent {
            drawContent()
            val w = size.width
            val h = size.height
            if (w <= 0f || h <= 0f) return@drawWithContent
            val amount = reveal().coerceIn(0f, 1f)
            val ltr = layoutDirection == LayoutDirection.Ltr
            val sweepSpan = w + MORE_MENU_REVEAL_SLANT * h
            val dx = sweepSpan / (1f + MORE_MENU_REVEAL_SLANT * MORE_MENU_REVEAL_SLANT)
            val dy = MORE_MENU_REVEAL_SLANT * dx
            val start = Offset(if (ltr) 0f else w, 0f)
            val end = Offset(if (ltr) dx else w - dx, dy)
            val cutoff = amount * (1f + MORE_MENU_REVEAL_FEATHER) - MORE_MENU_REVEAL_FEATHER
            val fadeStart = (cutoff + MORE_MENU_REVEAL_FEATHER).coerceIn(0f, 1f)
            val brush = Brush.linearGradient(
                colorStops = arrayOf(
                    0f to Color.Black,
                    cutoff.coerceIn(0f, 1f) to Color.Black,
                    fadeStart to Color.Transparent,
                    1f to Color.Transparent
                ),
                start = start,
                end = end
            )
            drawRect(brush = brush, blendMode = BlendMode.DstIn)
        }
