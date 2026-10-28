package com.yunshu.time.ui.clock

import androidx.compose.foundation.Canvas
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import com.yunshu.time.core.domain.CourseOps
import com.yunshu.time.core.domain.WeekCalculator
import com.yunshu.time.data.model.Course
import com.yunshu.time.data.model.SectionTime
import com.yunshu.time.ui.timetable.TimetableViewModel
import com.yunshu.time.ui.theme.AppShapes
import com.yunshu.time.ui.theme.PageBackground
import com.yunshu.time.ui.theme.glassSelectionTint
import com.yunshu.time.ui.theme.LocalGlassDark
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import java.time.LocalDateTime
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter

/**
 * 课程时钟：全屏时钟（数字 / 翻页 / 表盘三种样式），显示当前与下一节课，屏幕常亮。
 * 点击屏幕切换控件显隐；锁定后仅底部解锁按钮可操作，时钟和课程继续刷新。
 */
@Composable
fun CourseClockScreen(
    onExit: () -> Unit,
    locked: Boolean,
    onLockChanged: (Boolean) -> Unit,
    coursesOverride: List<com.yunshu.time.data.model.Course>? = null,
    vm: TimetableViewModel = hiltViewModel()
) {
    val state by vm.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val window = (context as? android.app.Activity)?.window

    // 屏幕常亮
    DisposableEffect(window) {
        window?.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        onDispose {
            window?.clearFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
    }

    val lifecycleOwner = LocalLifecycleOwner.current
    var clockNow by remember { mutableStateOf(LocalDateTime.now()) }
    LaunchedEffect(lifecycleOwner) {
        lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while (isActive) {
                // 每次重新读取系统时间，按下一整秒对齐；恢复前台时立即执行，避免累计漂移。
                clockNow = LocalDateTime.now()
                delay(1_000L - Math.floorMod(System.currentTimeMillis(), 1_000L))
            }
        }
    }

    var controlsVisible by rememberSaveable { mutableStateOf(true) }
    var animateLockStatus by remember { mutableStateOf(false) }
    val styles = listOf("digital" to "数字", "flip" to "翻页", "analog" to "表盘")
    val currentStyle = state.settings.clockStyle

    val startDate = state.settings.startDateOrNull()
    val today = clockNow.toLocalDate()
    val now = clockNow.toLocalTime()
    val weekInfo = startDate?.let { WeekCalculator.computeCurrentWeek(it, state.settings.maxWeek, today, state.settings.weekStartsOnSunday) }
    val week = weekInfo?.week ?: 1
    val todayCol = WeekCalculator.todayColumn(today, state.settings.weekStartsOnSunday)
    val times = state.activeTemplate?.times ?: emptyList()
    val (currentCourse, nextCourse) = if (weekInfo?.preTerm == true || weekInfo?.postTerm == true) null to null
        else CourseOps.nowAndNext(coursesOverride ?: state.effectiveCourses, week, todayCol, times, now)

    PageBackground(
        modifier = Modifier
            .fillMaxSize()
            .then(if (locked) Modifier else Modifier.clickable { controlsVisible = !controlsVisible })
    ) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        if (maxWidth > maxHeight) {
            Row(
                Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()
                    .padding(start = 24.dp, end = 24.dp, top = 72.dp, bottom = 84.dp),
                horizontalArrangement = Arrangement.spacedBy(24.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                    ClockFace(currentStyle, now, today, compact = true)
                }
                ClockCourses(currentCourse, nextCourse, times,
                    Modifier.weight(1f).verticalScroll(rememberScrollState(), enabled = !locked))
            }
        } else {
            Column(
                modifier = Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Spacer(modifier = Modifier.weight(0.6f))
                ClockFace(currentStyle, now, today)
                Spacer(modifier = Modifier.height(28.dp))
                ClockCourses(currentCourse, nextCourse, times, Modifier.fillMaxWidth())
                Spacer(modifier = Modifier.weight(1f))
                Spacer(modifier = Modifier.height(72.dp))
            }
        }

        if (controlsVisible) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    styles.forEach { (style, label) ->
                        val active = currentStyle == style
                        Text(
                            label,
                            fontSize = 12.sp,
                            fontWeight = clockWeight(),
                            color = (if (active) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant)
                                .copy(alpha = if (locked) 0.6f else 1f),
                            modifier = Modifier
                                .clockSurface(AppShapes.pill, selected = active)
                                .clickable(enabled = !locked) { vm.setClockStyle(style) }
                                .defaultMinSize(minHeight = 44.dp)
                                .padding(horizontal = 14.dp, vertical = 12.dp)
                        )
                    }
                }
                IconButton(
                    onClick = onExit,
                    enabled = !locked,
                    modifier = Modifier.size(48.dp).clockSurface(AppShapes.pill)
                ) {
                Icon(
                    Icons.Rounded.Close,
                    contentDescription = "退出时钟",
                    tint = MaterialTheme.colorScheme.onSurface.copy(alpha = if (locked) 0.38f else 1f),
                    modifier = Modifier.size(24.dp)
                )
                }
            }
        }

        Row(
            modifier = Modifier.align(Alignment.BottomCenter)
                .fillMaxWidth().navigationBarsPadding()
                .padding(horizontal = 24.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    "第${week}周 · ${listOf("周一","周二","周三","周四","周五","周六","周日")[today.dayOfWeek.value - 1]}",
                    fontSize = 13.sp, fontWeight = clockWeight(),
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (locked) LockStatus(animateLockStatus) { animateLockStatus = false }
            }
            val lockColor = if (locked) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface
            Row(
                modifier = Modifier
                    .clockSurface(AppShapes.pill, selected = locked)
                    .clickable(role = Role.Button) {
                        controlsVisible = true
                        animateLockStatus = !locked
                        onLockChanged(!locked)
                    }
                    .semantics(mergeDescendants = true) {
                        contentDescription = if (locked) "解锁时钟" else "锁定时钟"
                        stateDescription = if (locked) "已锁定" else "未锁定"
                    }
                    .defaultMinSize(minWidth = 96.dp, minHeight = 48.dp)
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(if (locked) Icons.Rounded.LockOpen else Icons.Rounded.Lock, null, tint = lockColor, modifier = Modifier.size(18.dp))
                Text(if (locked) "解锁" else "锁定", color = lockColor, fontSize = 13.sp, fontWeight = clockWeight())
            }
        }
    }
    }
}

@Composable
private fun clockWeight(weight: FontWeight = FontWeight.Normal): FontWeight =
    FontWeight((weight.weight - if (LocalGlassDark.current) 40 else 0).coerceAtLeast(1))

@Composable
private fun Modifier.clockSurface(shape: Shape, selected: Boolean = false): Modifier =
    clip(shape).background(if (selected) glassSelectionTint().copy(alpha = 1f)
        else (if (LocalGlassDark.current) Color(0xFFE6EAF2) else Color(0xFF17233B)).copy(alpha = 0.025f))

@Composable
private fun LockStatus(animate: Boolean, onFinished: () -> Unit) {
    val progress = remember { Animatable(if (animate) 0f else 1f) }
    LaunchedEffect(animate) {
        if (animate) { progress.animateTo(1f, tween(240)); onFinished() } else progress.snapTo(1f)
    }
    Row(Modifier.clearAndSetSemantics { text = AnnotatedString("已锁定") }) {
        listOf("已", "锁", "定").forEachIndexed { index, character ->
            val amount = ((progress.value * 240f - index * 35f) / 170f).coerceIn(0f, 1f)
            Text(character, fontSize = 12.sp, fontWeight = clockWeight(), color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.graphicsLayer { alpha = amount }.blur((3f * (1f - amount)).dp))
        }
    }
}

@Composable
private fun ClockFace(style: String, now: LocalTime, today: LocalDate, compact: Boolean = false) {
    when (style) {
        "analog" -> AnalogClock(now, modifier = Modifier.size(if (compact) 156.dp else 240.dp))
        "flip" -> FlipClock(now, compact)
        else -> DigitalClock(now, today, compact)
    }
}

@Composable
private fun ClockCourses(current: Course?, next: Course?, times: List<SectionTime>, modifier: Modifier) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(14.dp)) {
        listOf((if (current != null) "正在上课" else "当前无课") to current, "下一节" to next).forEach { (label, course) ->
            ClockCourseCard(label, course?.name, course?.let { c ->
                val start = times.getOrNull(c.startSection - 1)
                val end = times.getOrNull(c.endSection - 1)
                "第${c.startSection}节 ${start?.start ?: ""}–${end?.end ?: ""} @${c.location.ifBlank { "-" }}"
            })
        }
    }
}

@Composable
private fun DigitalClock(now: LocalTime, today: LocalDate, compact: Boolean = false) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        BoxWithConstraints(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            val baseSize = if (compact) 56.sp else 84.sp
            val measurer = rememberTextMeasurer()
            val weight = clockWeight(FontWeight.Bold)
            val measured = measurer.measure("88:88:88", TextStyle(fontSize = baseSize, fontWeight = weight, fontFamily = FontFamily.Monospace, fontFeatureSettings = "tnum", letterSpacing = 2.sp))
            val factor = with(LocalDensity.current) { (maxWidth.toPx() / measured.size.width.coerceAtLeast(1)).coerceAtMost(1f) }
            Text(
                now.format(DateTimeFormatter.ofPattern("HH:mm:ss")),
                fontSize = baseSize * factor,
                fontWeight = weight,
                fontFamily = FontFamily.Monospace,
                style = TextStyle(fontFeatureSettings = "tnum"),
                color = MaterialTheme.colorScheme.onSurface,
                letterSpacing = 2.sp * factor,
                maxLines = 1
            )
        }
        Text(
            today.format(DateTimeFormatter.ofPattern("MM月dd日 EEEE")),
            fontSize = 15.sp,
            fontWeight = clockWeight(),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 6.dp)
        )
    }
}

@Composable
private fun FlipClock(now: LocalTime, compact: Boolean = false) {
    // 翻页风格：独立分块数字
    val text = now.format(DateTimeFormatter.ofPattern("HH:mm:ss"))
    BoxWithConstraints(Modifier.fillMaxWidth()) {
    val baseSize = if (compact) 44.sp else 64.sp
    val measurer = rememberTextMeasurer()
    val weight = clockWeight(FontWeight.Bold)
    val measured = measurer.measure("8", TextStyle(fontSize = baseSize, fontWeight = weight, fontFamily = FontFamily.Monospace, fontFeatureSettings = "tnum"))
    val digitWidth = ((maxWidth - 28.dp) / 7.3f - 4.dp).coerceAtLeast(1.dp)
    val factor = with(LocalDensity.current) { (digitWidth.toPx() / measured.size.width.coerceAtLeast(1)).coerceAtMost(1f) }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        text.forEach { ch ->
            val isColon = ch == ':'
            Box(
                modifier = Modifier
                    .weight(if (isColon) 0.65f else 1f)
                    .then(if (isColon) Modifier else Modifier.clockSurface(AppShapes.cardSmall))
                    .padding(vertical = 10.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    ch.toString(),
                    fontSize = (if (isColon) { if (compact) 32.sp else 44.sp } else baseSize) * factor,
                    fontWeight = weight,
                    fontFamily = FontFamily.Monospace,
                    style = TextStyle(fontFeatureSettings = "tnum"),
                    color = MaterialTheme.colorScheme.onSurface
                )
            }
        }
    }
    }
}

@Composable
private fun AnalogClock(now: LocalTime, modifier: Modifier = Modifier) {
    val foreground = MaterialTheme.colorScheme.onSurface
    val secondHand = MaterialTheme.colorScheme.primary
    Canvas(modifier = modifier) {
        val radius = size.minDimension / 2f
        val center = Offset(size.width / 2, size.height / 2)
        drawCircle(color = foreground.copy(alpha = 0.10f), radius = radius, center = center, style = Stroke(width = 6f))
        // 刻度
        for (i in 0 until 60) {
            val angle = Math.toRadians((i * 6).toDouble())
            val cos = Math.cos(angle).toFloat()
            val sin = Math.sin(angle).toFloat()
            val innerR = radius * (if (i % 5 == 0) 0.82f else 0.88f)
            val outerR = radius * 0.94f
            drawLine(
                color = foreground.copy(alpha = if (i % 5 == 0) 0.75f else 0.30f),
                start = Offset(center.x + innerR * cos, center.y + innerR * sin),
                end = Offset(center.x + outerR * cos, center.y + outerR * sin),
                strokeWidth = if (i % 5 == 0) 6f else 2f,
                cap = StrokeCap.Round
            )
        }
        fun hand(ratio: Float, angleDeg: Double, width: Float, color: Color) {
            val angle = Math.toRadians(angleDeg - 90)
            drawLine(
                color = color,
                start = center,
                end = Offset(
                    center.x + (radius * ratio * Math.cos(angle)).toFloat(),
                    center.y + (radius * ratio * Math.sin(angle)).toFloat()
                ),
                strokeWidth = width,
                cap = StrokeCap.Round
            )
        }
        hand(0.50f, now.hour * 30.0 + now.minute * 0.5, 10f, foreground)
        hand(0.72f, now.minute * 6.0 + now.second * 0.1, 6f, foreground)
        hand(0.82f, now.second * 6.0, 2.5f, secondHand)
        drawCircle(foreground, radius = 8f, center = center)
    }
}

@Composable
private fun ClockCourseCard(label: String, name: String?, meta: String?) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clockSurface(AppShapes.card)
            .padding(horizontal = 20.dp, vertical = 14.dp)
    ) {
        Text(label, fontSize = 11.sp, fontWeight = clockWeight(), color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(
            name ?: "—",
            fontSize = 19.sp,
            fontWeight = clockWeight(FontWeight.SemiBold),
            style = TextStyle(lineBreak = LineBreak.Heading),
            color = if (name != null) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.outline
        )
        if (meta != null) {
            Text(meta, fontSize = 12.sp, fontWeight = clockWeight(), style = TextStyle(lineBreak = LineBreak.Paragraph),
                color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 2.dp))
        }
    }
}
