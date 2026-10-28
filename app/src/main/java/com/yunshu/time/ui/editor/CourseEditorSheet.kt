@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package com.yunshu.time.ui.editor

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.DeleteOutline
import com.yunshu.time.ui.components.GlassButton as Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import com.yunshu.time.ui.components.GlassBottomSheet as ModalBottomSheet
import com.yunshu.time.ui.components.GlassTextField as OutlinedTextField
import com.yunshu.time.ui.components.GlassAlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.yunshu.time.core.domain.CourseOps
import com.yunshu.time.data.model.Course
import com.yunshu.time.data.model.SectionTime
import com.yunshu.time.ui.timetable.EditorTarget
import com.yunshu.time.ui.theme.AppShapes
import com.yunshu.time.ui.theme.liquidGlass
import com.yunshu.time.ui.theme.glassSelectionTint

private val SectionSelectionSaver = listSaver<Set<Int>, Int>(
    save = { it.toList() },
    restore = { it.toSet() }
)

/**
 * 课程编辑抽屉：名称/地点/教师/备注 + 周次多选（含全学期/单周/双周预设）+ 节次多选（连排）。
 * 保存时非连续节次自动拆分为多个课程块（与参考实现写入语义一致）。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CourseEditorSheet(
    target: EditorTarget,
    sectionCount: Int,
    sectionTimes: List<SectionTime>,
    maxWeek: Int,
    currentWeek: Int,
    editMode: Boolean,
    saving: Boolean,
    saveError: String?,
    onSave: (List<Course>) -> Unit,
    onDeleteExisting: (Long) -> Unit,
    onDismiss: () -> Unit
) {
    val existing = target.existing
    var name by rememberSaveable { mutableStateOf(existing?.name ?: "") }
    var location by rememberSaveable { mutableStateOf(existing?.location ?: "") }
    var teacher by rememberSaveable { mutableStateOf(existing?.teacher ?: "") }
    var remark by rememberSaveable { mutableStateOf(existing?.remark ?: "") }
    var selectedWeeks by rememberSaveable(stateSaver = SectionSelectionSaver) {
        mutableStateOf((existing?.weeks ?: listOf(currentWeek)).toSet())
    }
    var selectedSections by rememberSaveable(stateSaver = SectionSelectionSaver) {
        mutableStateOf(
            (existing?.startSection?.let { s -> (s..(existing.endSection)).toSet() } ?: setOf(target.section))
        )
    }
    var showDeleteConfirm by rememberSaveable { mutableStateOf(false) }
    var nameError by rememberSaveable { mutableStateOf(false) }
    var weeksError by rememberSaveable { mutableStateOf<String?>(null) }
    var sectionsError by rememberSaveable { mutableStateOf<String?>(null) }

    fun selectWeeks(weeks: Set<Int>) {
        if (saving) return
        selectedWeeks = weeks
        weeksError = null
    }

    fun toggleWeek(w: Int) {
        selectWeeks(if (w in selectedWeeks) selectedWeeks - w else selectedWeeks + w)
    }
    fun toggleSection(s: Int) {
        if (saving) return
        selectedSections = if (s in selectedSections) selectedSections - s else selectedSections + s
        sectionsError = null
    }

    ModalBottomSheet(onDismissRequest = { if (!saving) onDismiss() }) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    if (existing == null) "添加课程" else "编辑课程",
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f)
                )
                if (existing != null && existing.id != 0L) {
                    TextButton(onClick = { showDeleteConfirm = true }, enabled = !saving) {
                        Icon(Icons.Rounded.DeleteOutline, contentDescription = null, tint = MaterialTheme.colorScheme.error, modifier = Modifier.height(18.dp))
                        Text("删除", fontSize = 13.sp, color = MaterialTheme.colorScheme.error)
                    }
                }
            }

            OutlinedTextField(
                value = name,
                onValueChange = { name = it; nameError = false },
                enabled = !saving,
                label = { Text("课程名 *") },
                isError = nameError,
                supportingText = { if (nameError) Text("请填写课程名") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth().padding(top = 6.dp)
            )
            OutlinedTextField(
                value = location,
                onValueChange = { location = it },
                enabled = !saving,
                label = { Text("地点") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth().padding(top = 4.dp)
            )
            OutlinedTextField(
                value = teacher,
                onValueChange = { teacher = it },
                enabled = !saving,
                label = { Text("教师") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth().padding(top = 4.dp)
            )
            OutlinedTextField(
                value = remark,
                onValueChange = { remark = it },
                enabled = !saving,
                label = { Text("备注") },
                modifier = Modifier.fillMaxWidth().padding(top = 4.dp)
            )

            // ---- 周次多选 ----
            Text("上课周次（已选 ${selectedWeeks.size} 周）", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurface, modifier = Modifier.padding(top = 14.dp))
            weeksError?.let { Text(it, fontSize = 12.sp, color = MaterialTheme.colorScheme.error) }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 6.dp)) {
                PresetChip("全学期", filled = selectedWeeks.size == maxWeek, enabled = !saving) { selectWeeks((1..maxWeek).toSet()) }
                PresetChip("单周", filled = selectedWeeks.isNotEmpty() && selectedWeeks.all { it % 2 == 1 }, enabled = !saving) { selectWeeks((1..maxWeek).filter { it % 2 == 1 }.toSet()) }
                PresetChip("双周", filled = selectedWeeks.isNotEmpty() && selectedWeeks.all { it % 2 == 0 }, enabled = !saving) { selectWeeks((1..maxWeek).filter { it % 2 == 0 }.toSet()) }
                PresetChip("仅本周", filled = selectedWeeks == setOf(currentWeek), enabled = !saving) { selectWeeks(setOf(currentWeek)) }
            }
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.fillMaxWidth().padding(top = 8.dp)
            ) {
                (1..maxWeek).forEach { w ->
                    val active = w in selectedWeeks
                    Box(
                        modifier = Modifier
                            .liquidGlass(AppShapes.chip, if (active) glassSelectionTint() else MaterialTheme.colorScheme.surface.copy(alpha = 0.25f), blurRadius = 8.dp, refractionHeight = 6.dp)
                            .clickable(enabled = !saving) { toggleWeek(w) }
                            .padding(horizontal = 10.dp, vertical = 5.dp)
                    ) {
                        Text("$w", fontSize = 12.sp, color = if (active) Color.White else MaterialTheme.colorScheme.onSurface)
                    }
                }
            }

            // ---- 节次多选 ----
            Text("节次（已选 ${selectedSections.size} 节）", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurface, modifier = Modifier.padding(top = 14.dp))
            sectionsError?.let { Text(it, fontSize = 12.sp, color = MaterialTheme.colorScheme.error) }
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.fillMaxWidth().padding(top = 8.dp)
            ) {
                (1..sectionCount).forEach { s ->
                    val active = s in selectedSections
                    val t = sectionTimes.getOrNull(s - 1)
                    Box(
                        modifier = Modifier
                            .liquidGlass(AppShapes.chip, if (active) glassSelectionTint() else MaterialTheme.colorScheme.surface.copy(alpha = 0.25f), blurRadius = 8.dp, refractionHeight = 6.dp)
                            .clickable(enabled = !saving) { toggleSection(s) }
                            .padding(horizontal = 10.dp, vertical = 5.dp)
                    ) {
                        Column {
                            Text(
                                "第${s}节",
                                fontSize = 12.sp,
                                color = if (active) Color.White else MaterialTheme.colorScheme.onSurface
                            )
                            if (t != null) {
                                Text(
                                    "${t.start}-${t.end}",
                                    fontSize = 9.sp,
                                    color = if (active) Color.White.copy(alpha = 0.8f) else MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(18.dp))
            val validationError = when {
                nameError -> "请填写课程名"
                weeksError != null -> weeksError
                else -> sectionsError
            }
            (saveError ?: validationError)?.let {
                Text(it, fontSize = 12.sp, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(bottom = 8.dp))
            }
            Button(
                enabled = !saving,
                onClick = {
                    nameError = name.isBlank()
                    weeksError = when {
                        selectedWeeks.isEmpty() -> "请至少选择一个上课周次"
                        selectedWeeks.any { it !in 1..maxWeek } -> "上课周次须在第1至${maxWeek}周之间，请重新选择"
                        else -> null
                    }
                    sectionsError = when {
                        selectedSections.isEmpty() -> "请至少选择一个上课节次"
                        selectedSections.any { it !in 1..sectionCount } -> "上课节次须在第1至${sectionCount}节之间，请重新选择"
                        else -> null
                    }
                    if (nameError || weeksError != null || sectionsError != null) return@Button
                    val day = target.dayIndex
                    val runs = CourseOps.normalizeRuns(selectedSections)
                    val weeks = selectedWeeks.sorted()
                    val blocks = runs.mapIndexed { index, run ->
                        Course(
                            id = if (index == 0) existing?.id ?: 0L else 0L,
                            name = name,
                            location = location,
                            teacher = teacher,
                            remark = remark,
                            dayIndex = day,
                            startSection = run.first,
                            endSection = run.last,
                            weeks = weeks,
                            colorIndex = existing?.colorIndex ?: 0
                        )
                    }
                    onSave(blocks)
                },
                modifier = Modifier.fillMaxWidth().height(46.dp),
                shape = AppShapes.pill
            ) {
                Text(if (saving) "保存中…" else "保存", fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
            }
        }
    }

    if (showDeleteConfirm && existing != null) {
        GlassAlertDialog(
            onDismissRequest = { showDeleteConfirm = false },
            title = { Text("删除课程") },
            text = { Text("确认删除「${existing.name}」（第${existing.startSection}-${existing.endSection}节）？该操作不可恢复。") },
            confirmButton = {
                TextButton(onClick = {
                    showDeleteConfirm = false
                    onDeleteExisting(existing.id)
                }) { Text("删除", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { showDeleteConfirm = false }) { Text("取消") } }
        )
    }
}

@Composable
private fun PresetChip(label: String, filled: Boolean, enabled: Boolean, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .liquidGlass(AppShapes.pill, if (filled) glassSelectionTint() else MaterialTheme.colorScheme.surface.copy(alpha = 0.25f), blurRadius = 8.dp, refractionHeight = 6.dp)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 5.dp)
    ) {
        Text(label, fontSize = 12.sp, color = if (filled) Color.White else MaterialTheme.colorScheme.onSurface)
    }
}
