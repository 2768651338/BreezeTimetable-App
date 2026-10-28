@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package com.yunshu.time.ui.info

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import com.yunshu.time.ui.components.GlassBottomSheet as ModalBottomSheet
import com.yunshu.time.ui.components.GlassButton as Button
import com.yunshu.time.ui.components.GlassOutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.yunshu.time.core.domain.CourseOps
import com.yunshu.time.core.domain.WeekCalculator
import com.yunshu.time.core.domain.WeekText
import com.yunshu.time.data.model.Course
import com.yunshu.time.data.model.SectionTime
import com.yunshu.time.ui.theme.AppShapes
import java.time.LocalDate
import java.time.format.DateTimeFormatter

/** 课程信息弹窗：详情 + 上课周次 + 共同上课人数 + 编辑入口。 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CourseInfoSheet(
    course: Course,
    cellCourses: List<Course>,
    sectionTimes: List<SectionTime>,
    week: Int,
    startDate: String,
    weekStartsOnSunday: Boolean,
    classmatesEnabled: Boolean,
    onQueryClassmates: (name: String, sectionLabel: String, teacher: String, cb: (String) -> Unit) -> Unit,
    onEdit: (Course) -> Unit,
    onDismiss: () -> Unit
) {
    var shown by remember(course) { mutableStateOf(course) }
    var classmates by remember(shown, classmatesEnabled) { mutableStateOf("") }
    DisposableEffect(shown, classmatesEnabled) {
        var active = true
        if (classmatesEnabled) {
            val label = if (shown.startSection == shown.endSection) "第${shown.startSection}节" else "第${shown.startSection}-${shown.endSection}节"
            onQueryClassmates(shown.name, label, shown.teacher) { if (active) classmates = it }
        }
        onDispose { active = false }
    }

    val start = sectionTimes.getOrNull(shown.startSection - 1)
    val end = sectionTimes.getOrNull(shown.endSection - 1)

    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp)
        ) {
            Text(shown.name, fontSize = 19.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface)
            if (cellCourses.size > 1) {
                Text(
                    "该时段共 ${cellCourses.size} 门课程",
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(top = 2.dp)
                )
            }
            if (cellCourses.size > 1) {
                androidx.compose.foundation.layout.FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.fillMaxWidth().padding(top = 6.dp)
                ) {
                    cellCourses.forEach { c ->
                        TextButton(onClick = { shown = c }) {
                            Text(
                                c.name + if (c == shown) " ✓" else "",
                                fontSize = 12.sp,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                }
            }

            DetailRow("时间", "${dayName(shown.dayIndex, weekStartsOnSunday)} 第${shown.startSection}-${shown.endSection}节")
            if (start != null && end != null) {
                DetailRow("节次时间", "${start.start}-${end.end}")
            }
            DetailRow("地点", shown.location.ifBlank { "未填写" })
            DetailRow("教师", shown.teacher.ifBlank { "未填写" })
            if (shown.remark.isNotBlank()) DetailRow("备注", shown.remark)
            DetailRow("上课周次", WeekText.compress(shown.weeks).takeIf { it.isNotBlank() }?.let { "${it}周" } ?: "无")
            if (classmates.isNotBlank()) {
                DetailRow("共同上课", classmates)
            }

            Spacer(modifier = Modifier.height(16.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Button(
                    onClick = { onEdit(shown) },
                    modifier = Modifier.weight(1f).height(44.dp),
                    shape = AppShapes.pill
                ) {
                    Text("编辑课程")
                }
                GlassOutlinedButton(
                    onClick = onDismiss,
                    modifier = Modifier.weight(1f).height(44.dp),
                    shape = AppShapes.pill
                ) {
                    Text("关闭")
                }
            }
        }
    }
}

@Composable
private fun DetailRow(label: String, value: String) {
    Row(modifier = Modifier.fillMaxWidth().padding(top = 10.dp)) {
        Text(label, fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(end = 16.dp))
        Text(value, fontSize = 13.sp, fontWeight = FontWeight.Medium, color = MaterialTheme.colorScheme.onSurface)
    }
}

private fun dayName(dayIndex: Int, weekStartsOnSunday: Boolean): String {
    val days = if (weekStartsOnSunday) listOf("周日", "周一", "周二", "周三", "周四", "周五", "周六")
        else listOf("周一", "周二", "周三", "周四", "周五", "周六", "周日")
    return days.getOrElse(dayIndex) { "" }
}
