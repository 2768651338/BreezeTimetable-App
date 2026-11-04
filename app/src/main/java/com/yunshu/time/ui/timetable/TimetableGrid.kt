package com.yunshu.time.ui.timetable

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.yunshu.time.core.domain.CourseOps
import com.yunshu.time.core.domain.MacaronPalette
import com.yunshu.time.core.domain.WeekText
import com.yunshu.time.data.datastore.TimetableSettings
import com.yunshu.time.data.model.Course
import com.yunshu.time.data.model.SectionTime
import com.yunshu.time.ui.theme.AppShapes
import com.yunshu.time.ui.theme.GlassColors
import com.yunshu.time.ui.theme.glassContent
import com.yunshu.time.ui.theme.photoReadableSurface
import java.time.LocalDate
import java.time.LocalTime
import kotlin.math.roundToInt

/** 单周网格：节次轴 + 7 天列 + 课程卡层（含编辑态点击/长按拖拽换位）。 */
@Composable
fun WeekGridPage(
    week: Int,
    weekDates: List<LocalDate>,
    courses: List<Course>,
    sectionTimes: List<SectionTime>,
    sectionCount: Int,
    settings: TimetableSettings,
    rowHeight: androidx.compose.ui.unit.Dp,
    editMode: Boolean,
    nowCourseId: Long?,
    onCellTap: (day: Int, section: Int) -> Unit,
    onCourseTap: (course: Course, cellCourses: List<Course>) -> Unit,
    onCourseMove: (id: Long, day: Int, start: Int) -> Unit,
    onGhostTap: (course: Course) -> Unit
) {
    val spacing = with(LocalDensity.current) { (settings.gridSpacing * 0.8f).dp }
    val dark = !MaterialTheme.colorScheme.surface.luminanceIsLight()
    val photoBackground = settings.customBgImage.isNotBlank()
    val axisColor = if (photoBackground) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant

    Row(modifier = Modifier.fillMaxWidth()) {
        // 节次轴
        Column(
            modifier = Modifier.width(42.dp).photoReadableSurface(photoBackground),
            verticalArrangement = Arrangement.spacedBy(spacing)
        ) {
            repeat(sectionCount) { i ->
                Column(
                    modifier = Modifier.height(rowHeight).fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    Text("${i + 1}", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = axisColor)
                    if (settings.showTimeInfo) {
                        val t = sectionTimes.getOrNull(i)
                        if (t != null) {
                            Text(
                                "${t.start.format(java.time.format.DateTimeFormatter.ofPattern("HH:mm"))}",
                                fontSize = 8.sp,
                                color = if (photoBackground) axisColor else axisColor.copy(alpha = 0.7f),
                                maxLines = 1
                            )
                        }
                    }
                }
            }
        }

        // 7 天列
        Row(modifier = Modifier.weight(1f)) {
            for (day in 0..6) {
                DayColumn(
                    modifier = Modifier.weight(1f),
                    week = week,
                    day = day,
                    courses = courses,
                    sectionCount = sectionCount,
                    dragSectionCount = sectionTimes.size,
                    rowHeight = rowHeight,
                    spacing = spacing,
                    nowCourseId = nowCourseId,
                    dark = dark,
                    showLocation = settings.cardDisplay.showLocation,
                    showTeacher = settings.cardDisplay.showTeacher,
                    showRemark = settings.cardDisplay.showRemark,
                    showOtherWeek = settings.cardDisplay.showOtherWeek,
                    editMode = editMode,
                    weekDates = weekDates,
                    onCellTap = onCellTap,
                    onCourseTap = onCourseTap,
                    onCourseMove = onCourseMove,
                    onGhostTap = onGhostTap
                )
            }
        }
    }
}

private fun Color.luminanceIsLight(): Boolean =
    (0.299f * red + 0.587f * green + 0.114f * blue) > 0.5f

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun DayColumn(
    modifier: Modifier = Modifier,
    week: Int,
    day: Int,
    courses: List<Course>,
    sectionCount: Int,
    dragSectionCount: Int,
    rowHeight: androidx.compose.ui.unit.Dp,
    spacing: androidx.compose.ui.unit.Dp,
    nowCourseId: Long?,
    dark: Boolean,
    showLocation: Boolean,
    showTeacher: Boolean,
    showRemark: Boolean,
    showOtherWeek: Boolean,
    editMode: Boolean,
    weekDates: List<LocalDate>,
    onCellTap: (Int, Int) -> Unit,
    onCourseTap: (Course, List<Course>) -> Unit,
    onCourseMove: (Long, Int, Int) -> Unit,
    onGhostTap: (Course) -> Unit
) {
    var dragTargetSection by remember { mutableStateOf(-1) }

    BoxWithConstraints(
        modifier = modifier
            .fillMaxHeight()
            .padding(horizontal = 1.5.dp)
    ) {
        val columnWidth = maxWidth
        // 背景格
        Column(
            modifier = Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.spacedBy(spacing)
        ) {
            repeat(sectionCount) { i ->
                Box(
                    modifier = Modifier
                        .height(rowHeight)
                        .fillMaxWidth()
                        .clip(AppShapes.cardSmall)
                        .background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.02f))
                        .clickable(enabled = editMode) { onCellTap(day, i + 1) },
                    contentAlignment = Alignment.Center
                ) {
                    if (dragTargetSection == i + 1) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(2.dp)
                                .border(
                                    1.5.dp,
                                    MaterialTheme.colorScheme.primary,
                                    AppShapes.cardSmall
                                )
                        )
                    }
                }
            }
        }

        // 幽灵课（非本周有课）
        if (showOtherWeek && !editMode) {
            var ghostPlaced = 0
            for (i in 0 until sectionCount) {
                val cell = CourseOps.cellCourses(courses, week, day, i + 1)
                if (cell.isNotEmpty()) continue
                val ghost = CourseOps.ghostCourse(courses, week, day, i + 1) ?: continue
                if (ghostPlaced >= 1) break
                ghostPlaced++
                GhostCard(
                    course = ghost,
                    modifier = Modifier
                        .offset(y = (rowHeight + spacing) * i)
                        .width(columnWidth)
                        .height(rowHeight - 4.dp)
                        .padding(2.dp),
                    onClick = { onGhostTap(ghost) }
                )
            }
        }

        // 课程卡层
        val placed = courses.filter { it.dayIndex == day && CourseOps.attends(it, week) }
        for (course in placed) {
            // 只在起始节渲染一次（同格多课都渲染，纵向叠放）
            CourseCardItem(
                course = course,
                week = week,
                sectionCount = dragSectionCount,
                rowHeight = rowHeight,
                spacing = spacing,
                columnWidth = columnWidth,
                dark = dark,
                showLocation = showLocation,
                showTeacher = showTeacher,
                showRemark = showRemark,
                isNow = nowCourseId != null && course.id == nowCourseId,
                editMode = editMode,
                onTap = {
                    val cell = CourseOps.cellCourses(courses, week, day, course.startSection)
                    onCourseTap(course, cell)
                },
                onMoveTo = { targetSection -> onCourseMove(course.id, day, targetSection) },
                onDragTargetChange = { dragTargetSection = it }
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun CourseCardItem(
    course: Course,
    week: Int,
    sectionCount: Int,
    rowHeight: androidx.compose.ui.unit.Dp,
    spacing: androidx.compose.ui.unit.Dp,
    columnWidth: androidx.compose.ui.unit.Dp,
    dark: Boolean,
    showLocation: Boolean,
    showTeacher: Boolean,
    showRemark: Boolean,
    isNow: Boolean,
    editMode: Boolean,
    onTap: () -> Unit,
    onMoveTo: (Int) -> Unit,
    onDragTargetChange: (Int) -> Unit
) {
    val pair = MacaronPalette.pair(course.colorIndex, dark)
    val span = course.endSection - course.startSection + 1
    val cardHeight = rowHeight * span.coerceAtLeast(1) + spacing * (span.coerceAtLeast(1) - 1) - 4.dp
    val density = LocalDensity.current
    val rowPx = with(density) { (rowHeight + spacing).toPx() }
    val maxStart = if (course.startSection >= 1 && course.endSection >= course.startSection && span in 1..sectionCount) {
        sectionCount - span + 1
    } else 0
    var dragging by remember(course, editMode, rowPx, sectionCount) { mutableStateOf(false) }
    var dragOffsetY by remember(course, editMode, rowPx, sectionCount) { mutableStateOf(0f) }
    val latestOnMoveTo by rememberUpdatedState(onMoveTo)
    val latestOnDragTargetChange by rememberUpdatedState(onDragTargetChange)

    val borderModifier = if (isNow && !com.yunshu.time.ui.theme.LocalPerformanceMode.current) {
        val transition = rememberInfiniteTransition(label = "pulse")
        val alpha by transition.animateFloat(
            initialValue = 0.35f, targetValue = 1f,
            animationSpec = infiniteRepeatable(tween(700, easing = LinearEasing), RepeatMode.Reverse),
            label = "pulseAlpha"
        )
        Modifier.border(2.dp, Color(0xFFFFC832).copy(alpha = alpha), AppShapes.course)
    } else if (isNow) Modifier.border(2.dp, Color(0xFFFFC832), AppShapes.course) else Modifier

    Box(
        modifier = Modifier
            .offset { IntOffset(0, (rowPx * (course.startSection - 1) + if (dragging) dragOffsetY else 0f).roundToInt()) }
            .width(columnWidth)
            .height(cardHeight)
            .padding(2.dp)
            .alpha(if (dragging) 0.35f else 1f)
            .glassContent(pair.background)
            .then(borderModifier)
            .combinedClickable(onClick = onTap)
            .pointerInput(course, editMode, rowPx, sectionCount) {
                if (!editMode || maxStart < 1 || !rowPx.isFinite() || rowPx <= 0f) return@pointerInput
                val minOffset = (1 - course.startSection) * rowPx
                val maxOffset = (maxStart - course.startSection) * rowPx
                fun targetSection() = (course.startSection + (dragOffsetY / rowPx).roundToInt()).coerceIn(1, maxStart)
                fun clearDrag() {
                    dragging = false
                    dragOffsetY = 0f
                    latestOnDragTargetChange(-1)
                }
                try {
                    detectDragGesturesAfterLongPress(
                        onDragStart = {
                            dragOffsetY = 0f.coerceIn(minOffset, maxOffset)
                            dragging = true
                            latestOnDragTargetChange(targetSection())
                        },
                        onDragEnd = {
                            val target = targetSection()
                            clearDrag()
                            if (target != course.startSection) latestOnMoveTo(target)
                        },
                        onDragCancel = { clearDrag() },
                        onDrag = { change, dragAmount ->
                            change.consume()
                            dragOffsetY = (dragOffsetY + dragAmount.y).coerceIn(minOffset, maxOffset)
                            latestOnDragTargetChange(targetSection())
                        }
                    )
                } finally {
                    clearDrag()
                }
            }
            .padding(horizontal = 4.dp, vertical = 3.dp)
    ) {
        Column(modifier = Modifier.fillMaxSize(), verticalArrangement = Arrangement.Top) {
            Text(
                course.name,
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold,
                lineHeight = 13.sp,
                color = pair.text,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis
            )
            if (showLocation && course.location.isNotBlank()) {
                Text(
                    "@${course.location}",
                    fontSize = 9.sp,
                    lineHeight = 12.sp,
                    color = pair.text.copy(alpha = 0.85f),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
            if (showTeacher && course.teacher.isNotBlank()) {
                Text(
                    course.teacher,
                    fontSize = 9.sp,
                    lineHeight = 12.sp,
                    color = pair.text.copy(alpha = 0.75f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            if (showRemark && course.remark.isNotBlank()) {
                Text(
                    course.remark,
                    fontSize = 9.sp,
                    lineHeight = 12.sp,
                    color = pair.text.copy(alpha = 0.7f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun GhostCard(course: Course, modifier: Modifier, onClick: () -> Unit) {
    val dark = !MaterialTheme.colorScheme.surface.luminanceIsLight()
    val ghostColor = if (dark) Color(0xFF8A93A6) else Color(0xFF8A93A0)
    Box(
        modifier = modifier
            .clip(AppShapes.course)
            .drawBehind {
                drawRoundRect(
                    color = ghostColor.copy(alpha = 0.45f),
                    cornerRadius = CornerRadius(14.dp.toPx(), 14.dp.toPx()),
                    style = Stroke(width = 1.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(6f, 4f)))
                )
            }
            .clickable(onClick = onClick)
            .padding(horizontal = 4.dp, vertical = 3.dp)
    ) {
        Column {
            Text(
                course.name,
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold,
                lineHeight = 12.sp,
                color = ghostColor,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                WeekText.format(course.weeks),
                fontSize = 8.sp,
                color = ghostColor
            )
        }
    }
}
