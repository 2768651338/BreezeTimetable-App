package com.yunshu.time.ui.timetable

import android.util.Log
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.yunshu.time.ui.theme.AppIcons
import com.yunshu.time.ui.theme.AppShapes
import com.yunshu.time.ui.theme.LocalGlassDark
import com.yunshu.time.ui.theme.LocalReduceMotion
import com.yunshu.time.ui.theme.liquidGlass
import kotlinx.coroutines.delay

private const val TAG = "HomeTabBar"

/** 触发自动收起需要的累计滚动距离。 */
private val AutoHideScrollThreshold = 40.dp

/** 手动下拖超过槽位高度的这个比例，松手即收起。 */
private const val HideOffsetFraction = 0.4f

/** 手动下拖松手时的甩动速度（px/s），超过即收起。 */
private const val HideVelocity = 1_000f

/** 手动收起后提示停留时长；到点自动淡出，避免长期遮挡课表。 */
private const val HintVisibleMillis = 6_000L

/**
 * 课表首页底部「上课 / 考试」切换栏的收起状态。
 *
 * 两条收起路径共用同一份位移 [offsetPx] 和同一套动效，但语义不同：
 * - [autoHidden]：页面向下滚动引发的**临时**收起，向上滑回即恢复，不写任何设置；
 * - 手动收起：用户在切换栏上向下拖动触发，由设置项 `homeTabBarVisible` **持久化**，
 *   收起后原位置换成「前往设置打开」的提示，是重新打开切换栏的唯一非设置入口。
 *
 * 状态本身不持有 Composable，[nestedScrollConnection] 需要挂在滚动内容的祖先节点上。
 */
@Stable
class HomeTabBarState internal constructor(
    private val hideThresholdPx: Float
) {
    /** 槽位实测高度（px），即完全收起需要的位移量；0 表示尚未测量。 */
    internal var slotHeightPx by mutableFloatStateOf(0f)

    /** 当前收起位移（px）：0 = 完全展开，[slotHeightPx] = 完全收起。 */
    internal var offsetPx by mutableFloatStateOf(0f)

    /** 手指拖动期间由拖动直接改写 [offsetPx]，动画让位。 */
    internal var dragging by mutableStateOf(false)

    /** 首次测量到槽位高度前不播放动画，避免冷启动时在 0 位置闪一帧。 */
    internal var ready by mutableStateOf(false)

    /** 页面向下滚动引发的临时收起。 */
    internal var autoHidden by mutableStateOf(false)

    private var accumulated = 0f

    /**
     * 页面滚动观察者：向下滚动累计超过阈值即临时收起，反向滑回同距离恢复。
     * 方向反转清零累计量，避免「收起后要反向滑满一整段才恢复」的粘滞感。
     */
    val nestedScrollConnection: NestedScrollConnection = object : NestedScrollConnection {
        override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
            val dy = available.y
            if (!dy.isFinite() || dy == 0f) return Offset.Zero
            if (dy > 0f && accumulated < 0f) accumulated = 0f
            if (dy < 0f && accumulated > 0f) accumulated = 0f
            accumulated += dy
            if (!autoHidden && accumulated <= -hideThresholdPx) {
                accumulated = 0f
                autoHidden = true
                Log.i(TAG, "页面向下滚动，切换栏自动收起")
            } else if (autoHidden && accumulated >= hideThresholdPx) {
                accumulated = 0f
                autoHidden = false
                Log.i(TAG, "页面向上滚动，切换栏恢复显示")
            }
            return Offset.Zero
        }
    }

    /** 手动收起后清掉临时的自动收起标记，避免恢复时被残留状态压住。 */
    internal fun onBarRestored() {
        autoHidden = false
        accumulated = 0f
    }
}

@Composable
fun rememberHomeTabBarState(): HomeTabBarState {
    val density = LocalDensity.current
    return remember(density) {
        HomeTabBarState(hideThresholdPx = with(density) { AutoHideScrollThreshold.toPx() })
    }
}

/**
 * 底部切换栏槽位。
 *
 * - [visible] 来自设置项 `homeTabBarVisible`；为 false 且用户没有通过设置恢复时，
 *   槽位显示「已隐藏，前往设置打开」的提示，提示整体可点进设置。
 * - 手指在切换栏上向下拖动超过 [HideOffsetFraction]（或甩动速度超过 [HideVelocity]）
 *   松手后调用 [onRequestHide]，落库后即成为持久的手动收起。
 * - 自动收起（[HomeTabBarState.autoHidden]）只平移，不出现提示，符合「自动隐藏时不提示」。
 */
@Composable
fun HomeTabBarSlot(
    state: HomeTabBarState,
    visible: Boolean,
    onRequestHide: () -> Unit,
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit
) {
    val reduceMotion = LocalReduceMotion.current
    val currentOnRequestHide by rememberUpdatedState(onRequestHide)
    val dark = LocalGlassDark.current
    val hintShape = AppShapes.pill
    val hintTint = Color.White.copy(alpha = if (dark) 0.12f else 0.34f)

    // 本地先落地，设置流回来是异步的；两者以 visible 为准做最终校正。
    var manualHidden by remember { mutableStateOf(!visible) }

    // 提示只在「用户亲手收起的那一刻」出现一次，过一会儿自己退场：
    // 常驻的提示会一直压住课表，反而挡路；用户想看说明可以再收起一次。
    // 用 hintToken 而不是 manualHidden 来驱动，是因为冷启动时 visible 会先发出默认值
    // 再发出真实值，若监听 manualHidden 就会把「继承来的收起态」误判成一次收起动作，
    // 每次打开 App 都在底部弹一条用户早已看过的说明。
    var hintToken by remember { mutableStateOf(0) }
    var hintVisible by remember { mutableStateOf(false) }
    LaunchedEffect(visible) {
        manualHidden = !visible
        if (visible) {
            state.onBarRestored()
            hintVisible = false
        }
    }
    LaunchedEffect(hintToken) {
        if (hintToken == 0) return@LaunchedEffect   // 首帧：从不显示
        hintVisible = true
        delay(HintVisibleMillis)
        hintVisible = false
    }

    val hidden = manualHidden || state.autoHidden
    val travelPx = state.slotHeightPx
    val spec = if (reduceMotion) {
        tween<Float>(durationMillis = 140)
    } else {
        spring<Float>(dampingRatio = 0.86f, stiffness = Spring.StiffnessMediumLow)
    }

    LaunchedEffect(hidden, travelPx, state.dragging) {
        if (travelPx <= 0f) return@LaunchedEffect
        if (!state.ready) {
            // 首帧直接落到目标位置，宁可不动也不要从展开态滑出去。
            state.offsetPx = if (hidden) travelPx else 0f
            state.ready = true
            return@LaunchedEffect
        }
        if (state.dragging) return@LaunchedEffect
        animate(
            initialValue = state.offsetPx,
            targetValue = if (hidden) travelPx else 0f,
            animationSpec = spec
        ) { value, _ -> state.offsetPx = value }
    }

    val renderOffset = when {
        state.dragging -> state.offsetPx
        !state.ready -> if (hidden) travelPx else 0f
        else -> state.offsetPx
    }
    val renderAlpha = when {
        travelPx <= 0f -> if (hidden) 0f else 1f
        else -> (1f - renderOffset / travelPx).coerceIn(0f, 1f)
    }

    Box(modifier = modifier.fillMaxWidth()) {
        // 手动收起后的提示：占住切换栏原来的槽位，可一键跳转设置。
        // 停留 [HintVisibleMillis] 后自动淡出，避免常驻提示长期遮挡课表。
        AnimatedVisibility(
            visible = hintVisible,
            modifier = Modifier.align(Alignment.BottomCenter),
            enter = fadeIn(tween(durationMillis = 220, delayMillis = 140)) +
                slideInVertically(tween(durationMillis = 220, delayMillis = 140)) { it / 3 },
            exit = fadeOut(tween(durationMillis = 200)) +
                slideOutVertically(tween(durationMillis = 200)) { it / 4 }
        ) {
            HomeTabBarHint(
                shape = hintShape,
                tint = hintTint,
                onOpenSettings = onOpenSettings
            )
        }

        Box(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .onSizeChanged { state.slotHeightPx = it.height.toFloat() }
                .graphicsLayer {
                    translationY = renderOffset
                    alpha = renderAlpha
                }
                // 收起后这段区域在视觉上已经滑出屏幕，但布局位置仍在原位。
                // 用 Initial 阶段吞掉点击，避免「看不见却能点到」以及无障碍读出隐藏控件。
                .then(
                    if (hidden) {
                        Modifier
                            .pointerInput(Unit) {
                                awaitPointerEventScope {
                                    while (true) {
                                        awaitPointerEvent(PointerEventPass.Initial)
                                            .changes
                                            .forEach { it.consume() }
                                    }
                                }
                            }
                            .clearAndSetSemantics { }
                    } else {
                        Modifier
                    }
                )
        ) {
            val dragModifier = if (hidden) Modifier else Modifier.pointerInput(Unit) {
                val velocityTracker = VelocityTracker()
                detectVerticalDragGestures(
                    onDragStart = {
                        velocityTracker.resetTracking()
                        state.dragging = true
                    },
                    onVerticalDrag = { change, dragAmount ->
                        change.consume()
                        velocityTracker.addPosition(change.uptimeMillis, change.position)
                        val limit = state.slotHeightPx
                        state.offsetPx = (state.offsetPx + dragAmount).coerceIn(0f, limit)
                    },
                    onDragEnd = {
                        val limit = state.slotHeightPx
                        val velocity = velocityTracker.calculateVelocity().y
                        val hide = limit > 0f && (
                            state.offsetPx >= limit * HideOffsetFraction || velocity > HideVelocity
                            )
                        state.dragging = false
                        if (hide) {
                            Log.i(TAG, "在切换栏上向下拖动，手动收起")
                            hintToken++          // 只有用户拖拽收起才点亮提示
                            currentOnRequestHide()
                        }
                    },
                    onDragCancel = { state.dragging = false }
                )
            }
            Row(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(bottom = 12.dp)
                    .then(dragModifier),
                horizontalArrangement = Arrangement.Center
            ) {
                content()
            }
        }
    }
}

/** 手动收起后停在原槽位的提示：说明原因 + 一键进入设置。 */
@Composable
private fun HomeTabBarHint(
    shape: androidx.compose.ui.graphics.Shape,
    tint: Color,
    onOpenSettings: () -> Unit
) {
    val dark = LocalGlassDark.current
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(bottom = 12.dp),
        contentAlignment = Alignment.Center
    ) {
        Row(
            modifier = Modifier
                .liquidGlass(shape = shape, tint = tint, blurRadius = 16.dp)
                .clickable(role = Role.Button) { onOpenSettings() }
                .semantics(mergeDescendants = true) {
                    contentDescription = "上课和考试切换栏已隐藏，点按前往设置重新显示"
                }
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(
                imageVector = AppIcons.tune,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(15.dp)
            )
            Text(
                text = "上课 / 考试切换栏已隐藏",
                fontSize = 12.sp,
                fontWeight = FontWeight(if (dark) 360 else 400),
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false)
            )
            Text(
                text = "前往设置",
                fontSize = 12.sp,
                fontWeight = FontWeight(if (dark) 560 else 600),
                color = MaterialTheme.colorScheme.primary,
                maxLines = 1
            )
            Icon(
                imageVector = AppIcons.chevronRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(13.dp)
            )
        }
    }
}
