package com.yunshu.time.ui.exams

import androidx.compose.foundation.background
import com.yunshu.time.ui.theme.photoReadableSurface
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Refresh
import com.yunshu.time.ui.components.GlassAlertDialog as AlertDialog
import com.yunshu.time.ui.components.GlassButton as Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import com.yunshu.time.ui.components.GlassBottomSheet as ModalBottomSheet
import com.yunshu.time.ui.components.GlassOutlinedButton as OutlinedButton
import com.yunshu.time.ui.components.GlassTextField as OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.yunshu.time.data.datastore.TimetableSettings
import com.yunshu.time.data.model.Exam
import com.yunshu.time.data.model.SectionTime
import com.yunshu.time.ui.theme.AppShapes
import com.yunshu.time.ui.theme.liquidGlass
import com.yunshu.time.ui.theme.glassContent
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.time.format.ResolverStyle
import java.util.Locale

/** 考试锚定节次：开始时间落入的节次（无则 1）。 */
fun anchorSection(exam: Exam, times: List<SectionTime>): Int {
    val start = runCatching { LocalTime.parse(exam.startTime) }.getOrNull() ?: return 1
    times.forEachIndexed { i, t ->
        if (!start.isBefore(t.start) && start.isBefore(t.end)) return i + 1
    }
    return 1
}

/** 考试网格：按考试日期列 + 锚定节次行渲染考试卡。 */
@Composable
fun ExamGridPage(
    week: Int,
    weekDates: List<LocalDate>,
    exams: List<Exam>,
    sectionTimes: List<SectionTime>,
    sectionCount: Int,
    settings: TimetableSettings,
    rowHeight: androidx.compose.ui.unit.Dp,
    onManage: () -> Unit
) {
    val dark = com.yunshu.time.ui.theme.LocalGlassDark.current
    val photoBackground = settings.customBgImage.isNotBlank()
    val axisColor = if (photoBackground) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant
    Row(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.width(42.dp).photoReadableSurface(photoBackground)) {
            repeat(sectionCount) { i ->
                Box(modifier = Modifier.height(rowHeight), contentAlignment = Alignment.Center) {
                    Text("${i + 1}", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = axisColor)
                }
            }
        }
        Row(modifier = Modifier.weight(1f)) {
            for (day in 0..6) {
                BoxWithConstraints(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .padding(horizontal = 1.5.dp)
                ) {
                    Column(modifier = Modifier.fillMaxSize()) {
                        repeat(sectionCount) { i ->
                            Box(
                                modifier = Modifier
                                    .height(rowHeight)
                                    .fillMaxWidth()
                                    .clip(AppShapes.cardSmall)
                                    .background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.02f))
                                    .clickable { onManage() }
                            )
                        }
                    }
                    // 该列当周考试
                    val date = weekDates.getOrNull(day)
                    val dayExams = exams.filter { runCatching { LocalDate.parse(it.examDate) }.getOrNull() == date }
                    dayExams.take(2).forEach { exam ->
                        val section = anchorSection(exam, sectionTimes)
                        val colorPair = com.yunshu.time.core.domain.MacaronPalette.pair(exam.courseName.hashCode(), dark)
                        Box(
                            modifier = Modifier
                                .offset(y = rowHeight * (section - 1))
                                .fillMaxWidth()
                                .height(rowHeight - 6.dp)
                                .padding(2.dp)
                                .glassContent(colorPair.background)
                                .clickable { onManage() }
                                .padding(4.dp)
                        ) {
                            Column {
                                Text("考 ${exam.courseName}", fontSize = 9.sp, fontWeight = FontWeight.Bold, color = colorPair.text, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                Text("${exam.startTime}", fontSize = 8.sp, color = colorPair.text.copy(alpha = 0.8f), maxLines = 1)
                            }
                        }
                    }
                }
            }
        }
    }
}

/** 考试管理抽屉：全部考试列表 + 本地添加 + 教务拉取。 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ExamManagerSheet(
    exams: List<Exam>,
    sectionTimes: List<SectionTime>,
    syncingEdu: Boolean,
    onAdd: () -> Unit,
    onAddExam: (Exam) -> Unit,
    onDeleteExam: (Long) -> Unit,
    onFetchEdu: () -> Unit,
    onDismiss: () -> Unit
) {
    var showEditor by rememberSaveable { mutableStateOf(false) }
    var deleteTarget by remember { mutableStateOf<Exam?>(null) }

    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
                .padding(bottom = 24.dp)
        ) {
            androidx.compose.foundation.layout.Row(verticalAlignment = Alignment.CenterVertically) {
                Text("考试安排", fontSize = 17.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface, modifier = Modifier.weight(1f))
                TextButton(onClick = onFetchEdu, enabled = !syncingEdu) {
                    Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.height(16.dp))
                    Text(if (syncingEdu) "同步中…" else "同步教务", fontSize = 12.sp)
                }
            }
            if (exams.isEmpty()) {
                Text(
                    "暂无考试安排\n点击下方「添加本地考试」或「同步教务」拉取排考",
                    fontSize = 13.sp,
                    lineHeight = 20.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.fillMaxWidth().padding(vertical = 24.dp),
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center
                )
            }
            exams.forEach { exam ->
                val date = runCatching { LocalDate.parse(exam.examDate) }.getOrNull()
                val section = anchorSection(exam, sectionTimes)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 8.dp)
                        .liquidGlass(AppShapes.chip)
                        .clickable { if (exam.source == Exam.SOURCE_LOCAL) deleteTarget = exam }
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(exam.courseName, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurface)
                        Text(
                            listOfNotNull(
                                exam.examDate + date?.dayOfWeek?.let { " ${it.toChinese()}" }.orEmpty(),
                                "${exam.startTime}-${exam.endTime}",
                                exam.room.takeIf { it.isNotBlank() },
                                exam.examType.takeIf { it.isNotBlank() },
                                if (exam.source == Exam.SOURCE_EDU) "教务" else "本地 · 第$section 节"
                            ).joinToString("  "),
                            fontSize = 11.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    if (exam.source == Exam.SOURCE_LOCAL) {
                        Icon(Icons.Rounded.DeleteOutline, contentDescription = "删除", tint = MaterialTheme.colorScheme.error, modifier = Modifier.clickable { deleteTarget = exam })
                    }
                }
            }
            Button(
                onClick = { showEditor = true },
                modifier = Modifier.fillMaxWidth().padding(top = 14.dp).height(46.dp),
                shape = AppShapes.pill
            ) {
                Icon(Icons.Rounded.Add, contentDescription = null)
                Text("添加本地考试", fontSize = 14.sp)
            }
        }
    }

    if (showEditor) {
        ExamEditorDialog(
            onConfirm = { exam ->
                onAddExam(exam)
                showEditor = false
            },
            onDismiss = { showEditor = false }
        )
    }

    deleteTarget?.let { exam ->
        AlertDialog(
            onDismissRequest = { deleteTarget = null },
            title = { Text("删除考试") },
            text = { Text("确认删除「${exam.courseName}」（${exam.examDate}）？") },
            confirmButton = {
                TextButton(onClick = { onDeleteExam(exam.id); deleteTarget = null }) {
                    Text("删除", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = { TextButton(onClick = { deleteTarget = null }) { Text("取消") } }
        )
    }
}

@Composable
private fun ExamEditorDialog(onConfirm: (Exam) -> Unit, onDismiss: () -> Unit) {
    var courseName by rememberSaveable { mutableStateOf("") }
    var examType by rememberSaveable { mutableStateOf("期末考试") }
    var examDate by rememberSaveable { mutableStateOf(LocalDate.now().format(DateTimeFormatter.ISO_LOCAL_DATE)) }
    var startTime by rememberSaveable { mutableStateOf("14:30") }
    var endTime by rememberSaveable { mutableStateOf("16:00") }
    var room by rememberSaveable { mutableStateOf("") }
    var remark by rememberSaveable { mutableStateOf("") }
    var validationAttempted by rememberSaveable { mutableStateOf(false) }
    val nameFocusRequester = remember { FocusRequester() }
    val dateFocusRequester = remember { FocusRequester() }
    val startFocusRequester = remember { FocusRequester() }
    val endFocusRequester = remember { FocusRequester() }
    val timeFormatter = remember {
        DateTimeFormatter.ofPattern("HH:mm", Locale.ROOT).withResolverStyle(ResolverStyle.STRICT)
    }
    val parsedDate = remember(examDate) {
        runCatching { LocalDate.parse(examDate.trim(), DateTimeFormatter.ISO_LOCAL_DATE) }.getOrNull()
    }
    val parsedStart = remember(startTime, timeFormatter) {
        runCatching { LocalTime.parse(startTime.trim(), timeFormatter) }.getOrNull()
    }
    val parsedEnd = remember(endTime, timeFormatter) {
        runCatching { LocalTime.parse(endTime.trim(), timeFormatter) }.getOrNull()
    }
    val nameError = validationAttempted && courseName.isBlank()
    val dateError = validationAttempted && parsedDate == null
    val startError = validationAttempted && parsedStart == null
    val endError = when {
        !validationAttempted -> null
        parsedEnd == null -> "请输入有效的结束时间（HH:mm）"
        parsedStart != null && !parsedEnd.isAfter(parsedStart) -> "结束时间必须晚于开始时间"
        else -> null
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        modifier = Modifier.imePadding(),
        text = {
            // 标题、表单和操作共用 GlassAlertDialog 的滚动区域，避免键盘或大字号挤出按钮。
            Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("添加本地考试", style = MaterialTheme.typography.titleLarge)
                OutlinedTextField(
                    value = courseName,
                    onValueChange = { courseName = it },
                    modifier = Modifier.fillMaxWidth().focusRequester(nameFocusRequester),
                    label = { Text("课程名 *") },
                    isError = nameError,
                    supportingText = if (nameError) { { Text("请填写课程名") } } else null,
                    singleLine = true
                )
                OutlinedTextField(value = examType, onValueChange = { examType = it }, label = { Text("类型") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(
                    value = examDate,
                    onValueChange = { examDate = it },
                    modifier = Modifier.fillMaxWidth().focusRequester(dateFocusRequester),
                    label = { Text("日期（YYYY-MM-DD）") },
                    isError = dateError,
                    supportingText = if (dateError) { { Text("请输入有效日期（YYYY-MM-DD）") } } else null,
                    singleLine = true
                )
                OutlinedTextField(
                    value = startTime,
                    onValueChange = { startTime = it },
                    modifier = Modifier.fillMaxWidth().focusRequester(startFocusRequester),
                    label = { Text("开始时间（HH:mm）") },
                    isError = startError,
                    supportingText = if (startError) { { Text("请输入有效的开始时间（HH:mm）") } } else null,
                    singleLine = true
                )
                OutlinedTextField(
                    value = endTime,
                    onValueChange = { endTime = it },
                    modifier = Modifier.fillMaxWidth().focusRequester(endFocusRequester),
                    label = { Text("结束时间（HH:mm）") },
                    isError = endError != null,
                    supportingText = if (endError != null) { { Text(endError) } } else null,
                    singleLine = true
                )
                OutlinedTextField(value = room, onValueChange = { room = it }, label = { Text("考场") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = remark, onValueChange = { remark = it }, label = { Text("备注") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    TextButton(onClick = onDismiss) { Text("取消") }
                    TextButton(onClick = {
                        validationAttempted = true
                        when {
                            courseName.isBlank() -> nameFocusRequester.requestFocus()
                            parsedDate == null -> dateFocusRequester.requestFocus()
                            parsedStart == null -> startFocusRequester.requestFocus()
                            parsedEnd == null -> endFocusRequester.requestFocus()
                            !parsedEnd.isAfter(parsedStart) -> endFocusRequester.requestFocus()
                            else -> onConfirm(
                                Exam(
                                    source = Exam.SOURCE_LOCAL,
                                    courseName = courseName.trim(),
                                    examType = examType.trim(),
                                    examDate = parsedDate.format(DateTimeFormatter.ISO_LOCAL_DATE),
                                    startTime = parsedStart.format(timeFormatter),
                                    endTime = parsedEnd.format(timeFormatter),
                                    room = room.trim(),
                                    remark = remark.trim()
                                )
                            )
                        }
                    }) { Text("保存") }
                }
            }
        },
        confirmButton = {}
    )
}

private fun java.time.DayOfWeek.toChinese(): String = when (this) {
    java.time.DayOfWeek.MONDAY -> "周一"
    java.time.DayOfWeek.TUESDAY -> "周二"
    java.time.DayOfWeek.WEDNESDAY -> "周三"
    java.time.DayOfWeek.THURSDAY -> "周四"
    java.time.DayOfWeek.FRIDAY -> "周五"
    java.time.DayOfWeek.SATURDAY -> "周六"
    java.time.DayOfWeek.SUNDAY -> "周日"
}
