package com.yunshu.time.ui.timetable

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
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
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
import com.yunshu.time.ui.theme.LocalGlassDark
import com.yunshu.time.ui.theme.LocalReduceMotion
import com.yunshu.time.ui.theme.axisRailColor
import com.yunshu.time.ui.theme.axisTickColor
import com.yunshu.time.ui.theme.fineNoise
import com.yunshu.time.ui.theme.flowGlassCard
import com.yunshu.time.ui.theme.photoReadableSurface
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import kotlin.math.roundToInt

/** 课表网格的共享度量：表头与网格必须使用同一组值，否则列会错位。 */
object TimetableMetrics {
    /** 左侧时间轴宽度（按断点变化）。 */
    fun axisWidth(breakpoint: TimetableBreakpoint): Dp = when (breakpoint) {
        TimetableBreakpoint.COMPACT -> 34.dp
        TimetableBreakpoint.REGULAR -> 42.dp
        TimetableBreakpoint.WIDE -> 50.dp
        TimetableBreakpoint.EXPANDED -> 56.dp
    }

    /** 网格与表头共用左右留白（按断点变化）。 */
    fun horizontalPadding(breakpoint: TimetableBreakpoint): Dp = when (breakpoint) {
        TimetableBreakpoint.COMPACT -> 6.dp
        TimetableBreakpoint.REGULAR -> 8.dp
        TimetableBreakpoint.WIDE -> 14.dp
        TimetableBreakpoint.EXPANDED -> 20.dp
    }

}

/** 按课程块密度划分的宽度断点（判定依据见改动说明）。 */
enum class TimetableBreakpoint {
    COMPACT,   // < 360dp：日列约 36dp，只够两行中文，轴宽与留白收紧
    REGULAR,   // 360–599dp：手机默认档，沿用既有视觉基线
    WIDE,      // 600–839dp：平板竖屏，日列 ≥ 66dp，放大字号与留白
    EXPANDED;  // ≥ 840dp：平板横屏/折叠展开，内容居中限宽

    companion object {
        fun of(width: Dp): TimetableBreakpoint = when {
            width < 360.dp -> COMPACT
            width < 600.dp -> REGULAR
            width < 840.dp -> WIDE
            else -> EXPANDED
        }
    }
}

/** 断点派生出的字号与行高。 */
internal class GridTypography(
    val axisSectionSp: Int,
    val axisTimeSp: Int,
    val titleSp: Int,
    val titleLineSp: Int,
    val detailSp: Int,
    val detailLineSp: Int,
    val showStartTime: Boolean,
    /** 紧凑档日列只有 ~39dp，卡片内边距与列间隙都要收紧才放得下三个汉字。 */
    val tight: Boolean
)

internal fun typographyFor(breakpoint: TimetableBreakpoint): GridTypography = when (breakpoint) {
    // 时刻是 6 位数字，比节次号更需要笔画宽度：8~9sp 时抗锯齿会把笔画摊薄，
    // 实测对比度只有 3.8:1（同色号的节次号有 7.5:1），因此下限抬到 10sp。
    TimetableBreakpoint.COMPACT -> GridTypography(11, 0, 9, 11, 8, 10, false, true)
    TimetableBreakpoint.REGULAR -> GridTypography(13, 10, 10, 13, 9, 12, true, false)
    TimetableBreakpoint.WIDE -> GridTypography(14, 10, 11, 14, 10, 13, true, false)
    TimetableBreakpoint.EXPANDED -> GridTypography(15, 11, 12, 15, 10, 14, true, false)
}

/**
 * 同列重叠课程分栏。
 *
 * 返回 courseId → (lane, lanes)。同一簇（时间互相重叠的课）按结束节次贪心分配车道，
 * 每门课的宽度即 `1/lanes`，因此两门课叠在同一节次时并排显示而不是互相压盖。
 */
internal fun overlapLanes(courses: List<Course>): Map<Long, Pair<Int, Int>> {
    if (courses.size <= 1) return emptyMap()
    val sorted = courses.sortedWith(compareBy({ it.startSection }, { it.endSection }, { it.id }))
    val result = HashMap<Long, Pair<Int, Int>>(sorted.size)
    var clusterStart = 0
    while (clusterStart < sorted.size) {
        var clusterEnd = sorted[clusterStart].endSection
        var index = clusterStart + 1
        while (index < sorted.size && sorted[index].startSection <= clusterEnd) {
            clusterEnd = maxOf(clusterEnd, sorted[index].endSection)
            index++
        }
        val cluster = sorted.subList(clusterStart, index)
        if (cluster.size > 1) {
            val laneEnds = ArrayList<Int>()
            val laneOf = IntArray(cluster.size)
            cluster.forEachIndexed { position, course ->
                var lane = laneEnds.indexOfFirst { it < course.startSection }
                if (lane == -1) {
                    lane = laneEnds.size
                    laneEnds.add(course.endSection)
                } else {
                    laneEnds[lane] = course.endSection
                }
                laneOf[position] = lane
            }
            val lanes = laneEnds.size
            cluster.forEachIndexed { position, course -> result[course.id] = laneOf[position] to lanes }
        }
        clusterStart = index
    }
    return result
}

/** 单周网格：节次轴 + 7 天列 + 课程卡层（含编辑态点击/长按拖拽换位）。 */
@Composable
fun WeekGridPage(
    week: Int,
    weekDates: List<LocalDate>,
    courses: List<Course>,
    sectionTimes: List<SectionTime>,
    sectionCount: Int,
    settings: TimetableSettings,
    rowHeight: Dp,
    breakpoint: TimetableBreakpoint,
    editMode: Boolean,
    nowCourseId: Long?,
    onCellTap: (day: Int, section: Int) -> Unit,
    onCourseTap: (course: Course, cellCourses: List<Course>) -> Unit,
    onCourseMove: (id: Long, day: Int, start: Int) -> Unit,
    onGhostTap: (course: Course) -> Unit
) {
    val spacing = with(LocalDensity.current) { (settings.gridSpacing * 0.8f).dp }
    val dark = LocalGlassDark.current
    val photoBackground = settings.customBgImage.isNotBlank()
    // 时间轴用独立的 AA 级配色：次级灰在玻璃底上实测只有 3.7:1，小字号不够读。
    val axisColor = if (photoBackground) {
        MaterialTheme.colorScheme.onSurface
    } else if (dark) {
        com.yunshu.time.ui.theme.GlassColors.axisTextDark
    } else {
        com.yunshu.time.ui.theme.GlassColors.axisTextLight
    }
    val axisTimeColor = axisColor
    val type = remember(breakpoint) { typographyFor(breakpoint) }
    val axisWidth = TimetableMetrics.axisWidth(breakpoint)
    val reduceMotion = LocalReduceMotion.current
    val rowStridePx = with(LocalDensity.current) { (rowHeight + spacing).toPx() }

    Row(modifier = Modifier.fillMaxWidth()) {
        TimeAxisColumn(
            modifier = Modifier.width(axisWidth),
            sectionTimes = sectionTimes,
            sectionCount = sectionCount,
            rowHeight = rowHeight,
            spacing = spacing,
            type = type,
            showTimeInfo = settings.showTimeInfo,
            axisColor = axisColor,
            axisTimeColor = axisTimeColor,
            dark = dark,
            photoBackground = photoBackground
        )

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
                    rowStridePx = rowStridePx,
                    spacing = spacing,
                    nowCourseId = nowCourseId,
                    dark = dark,
                    type = type,
                    showLocation = settings.cardDisplay.showLocation,
                    showTeacher = settings.cardDisplay.showTeacher,
                    showRemark = settings.cardDisplay.showRemark,
                    showOtherWeek = settings.cardDisplay.showOtherWeek,
                    editMode = editMode,
                    reduceMotion = reduceMotion,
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

/**
 * 左侧时间轴：竖轨 + 每节刻度线，步长与网格行高同源，因此刻度始终对齐课程块边界。
 */
@Composable
private fun TimeAxisColumn(
    modifier: Modifier,
    sectionTimes: List<SectionTime>,
    sectionCount: Int,
    rowHeight: Dp,
    spacing: Dp,
    type: GridTypography,
    showTimeInfo: Boolean,
    axisColor: Color,
    axisTimeColor: Color,
    dark: Boolean,
    photoBackground: Boolean
) {
    val railColor = axisRailColor(dark)
    val tickColor = axisTickColor(dark)
    // 在可组合作用域先把步长换算成像素，drawBehind 里不能再读 CompositionLocal。
    val stridePx = with(LocalDensity.current) { (rowHeight + spacing).toPx() }
    val rowPx = with(LocalDensity.current) { rowHeight.toPx() }
    val halfSpacingPx = with(LocalDensity.current) { spacing.toPx() } * 0.5f
    val onePx = with(LocalDensity.current) { 1.dp.toPx() }
    Column(
        modifier = modifier
            .photoReadableSurface(photoBackground)
            .drawBehind {
                if (stridePx <= 0f || size.height <= 0f) return@drawBehind
                // 竖轨：一条淡线，作为整列的视觉基准
                val railX = size.width - onePx * 0.5f
                drawLine(
                    color = railColor,
                    start = Offset(railX, 0f),
                    end = Offset(railX, size.height),
                    strokeWidth = onePx
                )
                // 刻度：每节「顶边」一条短线。门牌号与课程块都从顶边开始定位，
                // 因此刻度画在 i*stride 处才能与课程块上沿严格同线（画在底边会整体下移一个缝）。
                for (i in 0 until sectionCount) {
                    val y = (i * stridePx + halfSpacingPx).coerceIn(0f, size.height)
                    drawLine(
                        color = tickColor,
                        start = Offset(size.width * 0.45f, y),
                        end = Offset(size.width, y),
                        strokeWidth = onePx
                    )
                }
            },
        verticalArrangement = Arrangement.spacedBy(spacing)
    ) {
        repeat(sectionCount) { i ->
            Column(
                modifier = Modifier.height(rowHeight).fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                Text(
                    "${i + 1}",
                    fontSize = type.axisSectionSp.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = axisColor
                )
                if (showTimeInfo && type.showStartTime) {
                    val t = sectionTimes.getOrNull(i)
                    if (t != null) {
                        Text(
                            t.start.format(AXIS_TIME_FORMAT),
                            fontSize = type.axisTimeSp.sp,
                            // 时刻与节次号同色：8~11sp 的小字靠字号区分主次，靠 α 会掉到 3:1 以下。
                            color = axisTimeColor,
                            maxLines = 1
                        )
                    }
                }
            }
        }
    }
}

private val AXIS_TIME_FORMAT: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm")

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun DayColumn(
    modifier: Modifier = Modifier,
    week: Int,
    day: Int,
    courses: List<Course>,
    sectionCount: Int,
    dragSectionCount: Int,
    rowHeight: Dp,
    rowStridePx: Float,
    spacing: Dp,
    nowCourseId: Long?,
    dark: Boolean,
    type: GridTypography,
    showLocation: Boolean,
    showTeacher: Boolean,
    showRemark: Boolean,
    showOtherWeek: Boolean,
    editMode: Boolean,
    reduceMotion: Boolean,
    weekDates: List<LocalDate>,
    onCellTap: (Int, Int) -> Unit,
    onCourseTap: (Course, List<Course>) -> Unit,
    onCourseMove: (Long, Int, Int) -> Unit,
    onGhostTap: (Course) -> Unit
) {
    var dragTargetSection by remember { mutableStateOf(-1) }
    val placed = remember(courses, week, day) {
        courses.filter { it.dayIndex == day && CourseOps.attends(it, week) }
    }
    val lanes = remember(placed) { overlapLanes(placed) }

    BoxWithConstraints(
        modifier = modifier
            .fillMaxHeight()
            .padding(horizontal = if (type.tight) 0.5.dp else 1.5.dp)
    ) {
        val columnWidth = maxWidth
        // 每格底线的位置与网格步长同源，drawBehind 里只做绘制。
        val cellStridePx = with(LocalDensity.current) { (rowHeight + spacing).toPx() }
        val cellBottomInsetPx = with(LocalDensity.current) { spacing.toPx() } * 0.5f
        val cellLinePx = with(LocalDensity.current) { 1.dp.toPx() }
        val cellLineColor = axisTickColor(dark)
        // 背景格：更接近玻璃的浅底 + 每格细分隔线
        Column(
            modifier = Modifier.fillMaxSize().drawBehind {
                if (cellStridePx <= 0f || size.height <= 0f) return@drawBehind
                // 与左侧刻度同一条基准：每节顶边 + 半个缝，正好落在两个背景格之间的缝中央。
                var y = cellBottomInsetPx
                while (y < size.height) {
                    drawLine(cellLineColor, Offset(0f, y), Offset(size.width, y), cellLinePx)
                    y += cellStridePx
                }
            },
            verticalArrangement = Arrangement.spacedBy(spacing)
        ) {
            repeat(sectionCount) { i ->
                Box(
                    modifier = Modifier
                        .height(rowHeight)
                        .fillMaxWidth()
                        .clip(AppShapes.cardSmall)
                        .background(MaterialTheme.colorScheme.onSurface.copy(alpha = if (dark) 0.035f else 0.022f))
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

        // 课程卡层：重叠课程按 lanes 并排，绝不互相压盖
        for (course in placed) {
            val laneInfo = lanes[course.id] ?: (0 to 1)
            val lanes_ = laneInfo.second.coerceAtLeast(1)
            val lane = laneInfo.first.coerceIn(0, lanes_ - 1)
            val cardWidth = columnWidth / lanes_
            CourseCardItem(
                course = course,
                week = week,
                sectionCount = dragSectionCount,
                rowHeight = rowHeight,
                rowStridePx = rowStridePx,
                spacing = spacing,
                cardWidth = cardWidth,
                lane = lane,
                lanes = lanes_,
                dark = dark,
                type = type,
                showLocation = showLocation,
                showTeacher = showTeacher,
                showRemark = showRemark,
                isNow = nowCourseId != null && course.id == nowCourseId,
                editMode = editMode,
                reduceMotion = reduceMotion,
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
    rowHeight: Dp,
    rowStridePx: Float,
    spacing: Dp,
    cardWidth: Dp,
    lane: Int,
    lanes: Int,
    dark: Boolean,
    type: GridTypography,
    showLocation: Boolean,
    showTeacher: Boolean,
    showRemark: Boolean,
    isNow: Boolean,
    editMode: Boolean,
    reduceMotion: Boolean,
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
    val densityValue = rowStridePx

    // 「正在进行」的金色描边：减少动态效果时不呼吸，只保留静态边框。
    val borderModifier = if (isNow) {
        Modifier.border(2.dp, Color(0xFFFFC832).copy(alpha = if (reduceMotion) 0.9f else 1f), AppShapes.course)
            .drawBehind {
                // 静态外发光，代替无限动画表达「当前课」
                drawRoundRect(
                    color = Color(0xFFFFC832).copy(alpha = if (reduceMotion) 0.18f else 0.26f),
                    cornerRadius = CornerRadius(16.dp.toPx(), 16.dp.toPx()),
                    style = Stroke(width = 1.dp.toPx())
                )
            }
    } else Modifier

    Box(
        modifier = Modifier
            .offset {
                val laneShift = if (lanes > 1) (cardWidth.toPx() * lane).roundToInt() else 0
                IntOffset(
                    laneShift,
                    (rowPx * (course.startSection - 1) + if (dragging) dragOffsetY else 0f).roundToInt()
                )
            }
            .width(cardWidth)
            .height(cardHeight)
            .padding(2.dp)
            .alpha(if (dragging) 0.35f else 1f)
            .flowGlassCard(tint = pair.background, seed = course.id.toInt(), dark = dark)
            .then(borderModifier)
            .combinedClickable(onClick = onTap)
            .pointerInput(course, editMode, densityValue, sectionCount) {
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
            .padding(
                horizontal = when {
                    lanes > 1 -> 2.dp
                    type.tight -> 3.dp
                    else -> 4.dp
                },
                vertical = 3.dp
            )
    ) {
        Column(modifier = Modifier.fillMaxSize(), verticalArrangement = Arrangement.Top) {
            Text(
                course.name,
                fontSize = type.titleSp.sp,
                fontWeight = FontWeight.Bold,
                lineHeight = type.titleLineSp.sp,
                color = pair.text,
                maxLines = if (lanes > 1) 2 else 3,
                overflow = TextOverflow.Ellipsis
            )
            if (showLocation && course.location.isNotBlank()) {
                Text(
                    "@${course.location}",
                    fontSize = type.detailSp.sp,
                    lineHeight = type.detailLineSp.sp,
                    color = pair.text.copy(alpha = 0.92f),
                    maxLines = if (lanes > 1) 1 else 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
            if (showTeacher && course.teacher.isNotBlank()) {
                Text(
                    course.teacher,
                    fontSize = type.detailSp.sp,
                    lineHeight = type.detailLineSp.sp,
                    color = pair.text.copy(alpha = 0.88f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            if (showRemark && course.remark.isNotBlank()) {
                Text(
                    course.remark,
                    fontSize = type.detailSp.sp,
                    lineHeight = type.detailLineSp.sp,
                    color = pair.text.copy(alpha = 0.88f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun GhostCard(course: Course, modifier: Modifier, onClick: () -> Unit) {
    val dark = LocalGlassDark.current
    val ghostColor = if (dark) Color(0xFF8A93A6) else Color(0xFF8A93A0)
    // 先上噪点再裁形，避免噪点溢出圆角（顺序敏感）。
    Box(
        modifier = modifier
            .fineNoise(seed = course.id.toInt(), dark = dark, alpha = 0.03f, count = 48)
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
