package com.yunshu.time.ui.edu

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp
import com.yunshu.time.ui.components.GlassAlertDialog
import com.yunshu.time.ui.components.GlassButton

/** 教务导入的前置登录提示：未登录时在点击入口处就要说明原因，并提供直达登录的入口。 */
@Composable
fun EduLoginRequiredDialog(
    onDismiss: () -> Unit,
    onGoLogin: () -> Unit
) {
    GlassAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("需要登录") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("教务导入需要登录云枢账号，登录后才能解析并保存课表。")
                Text(
                    "登录成功后会自动继续进入教务导入。",
                    fontSize = MaterialTheme.typography.bodySmall.fontSize,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        },
        confirmButton = { GlassButton(onClick = onGoLogin) { Text("去登录") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } }
    )
}
