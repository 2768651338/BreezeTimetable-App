package com.yunshu.time.ui.timetable

import com.yunshu.time.ui.components.GlassAlertDialog as AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.yunshu.time.core.domain.WeekText

/**
 * 时间冲突弹窗（参考实现「时间冲突提醒 → 同时保留」契约）。
 * DraftBlocks：编辑草稿冲突；EduImport：教务导入整批冲突。
 */
@Composable
fun ConflictDialog(
    conflict: PendingConflict,
    onKeepBoth: () -> Unit,
    onCancel: () -> Unit
) {
    val (title, body) = when (conflict) {
        is PendingConflict.DraftBlocks -> {
            val names = conflict.conflicts.joinToString("、") { "「${it.name}」" }.take(60)
            "时间冲突提醒" to
                "新课程与 $names 在相同时段冲突。\n\n选择「同时保留」后两门课都会显示在课表格中。"
        }
        is PendingConflict.EduImport -> {
            val names = conflict.conflicts.joinToString("、") { "「${it.name}」" }.take(60)
            "导入冲突提醒" to
                "导入课程与现有 $names 在相同时段冲突。\n\n选择「同时保留」将全部写入，重叠课程都会显示。"
        }
    }
    AlertDialog(
        onDismissRequest = onCancel,
        title = { Text(title, fontSize = 17.sp, fontWeight = FontWeight.Bold) },
        text = { Text(body, fontSize = 14.sp) },
        confirmButton = {
            TextButton(onClick = onKeepBoth) { Text("同时保留", color = MaterialTheme.colorScheme.primary) }
        },
        dismissButton = {
            TextButton(onClick = onCancel) { Text("取消") }
        }
    )
}
