package com.yunshu.time.ui.share

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.yunshu.time.ui.components.GlassAlertDialog as AlertDialog

/** 确认本地 JSON / 教务文件导入：覆盖 / 合并。 */
@Composable
fun ImportConfirmDialog(
    courseCount: Int,
    maxWeek: Int,
    startDate: String,
    loading: Boolean = false,
    error: String? = null,
    onReplace: () -> Unit,
    onMerge: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = { if (!loading) onDismiss() },
        title = { Text("确认导入课表") },
        text = {
            Column {
                Text(
                    "获取到 $courseCount 门课程（共 $maxWeek 周）。\n\n" +
                        "「覆盖本地」会替换课程、时间模板和学期；「合并」保留本地学期和上课时间，合并相同课程的周次。",
                    style = MaterialTheme.typography.bodyMedium
                )
                if (loading) Text("正在导入…", modifier = Modifier.padding(top = 10.dp))
                if (error != null) Text(error, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(top = 10.dp))
            }
        },
        confirmButton = {
            TextButton(onClick = onReplace, enabled = !loading) {
                Text("覆盖本地", color = MaterialTheme.colorScheme.primary)
            }
        },
        dismissButton = {
            Row {
                TextButton(onClick = onMerge, enabled = !loading) { Text("合并") }
                TextButton(onClick = onDismiss, enabled = !loading) { Text("取消") }
            }
        }
    )
}
