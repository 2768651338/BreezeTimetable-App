package com.yunshu.time.ui.share

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import com.yunshu.time.ui.components.GlassAlertDialog as AlertDialog
import com.yunshu.time.ui.components.GlassButton as Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import com.yunshu.time.ui.components.GlassBottomSheet as ModalBottomSheet
import com.yunshu.time.ui.components.GlassOutlinedButton as OutlinedButton
import com.yunshu.time.ui.components.GlassTextField as OutlinedTextField
import com.yunshu.time.ui.components.GlassSwitch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.yunshu.time.ui.theme.AppShapes
import com.yunshu.time.data.repo.CloudRepository.OwnedShare

private val validShareCode = Regex("(?:[A-Z0-9]{6}|[A-F0-9]{32})")
private val codeInShareText = Regex("口令\\s*[:：]\\s*([A-Fa-f0-9]{32}|[A-Za-z0-9]{6})(?![A-Za-z0-9])")

private fun normalizeShareInput(value: String): String {
    val text = value.trim()
    codeInShareText.find(text)?.let { return it.groupValues[1].uppercase() }
    val fromLink = runCatching {
        val uri = Uri.parse(text)
        val route = uri.fragment?.let(Uri::parse)
        sequenceOf(uri, route).filterNotNull().filter { it.isHierarchical }.mapNotNull {
            it.getQueryParameter("c") ?: it.getQueryParameter("shareCode")
        }.firstOrNull()
    }.getOrNull()?.trim()?.uppercase()
    if (fromLink != null && validShareCode.matches(fromLink)) return fromLink
    return text.filterNot(Char::isWhitespace).uppercase().take(80)
}

@Composable
fun OwnedSharesSheet(
    load: suspend () -> Result<List<OwnedShare>>,
    revoke: suspend (String) -> Result<Unit>,
    onDismiss: () -> Unit
) {
    var rows by remember { mutableStateOf<List<OwnedShare>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }
    var reload by remember { mutableStateOf(0) }
    var confirmation by remember { mutableStateOf<String?>(null) }
    var pending by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(reload) {
        loading = true
        error = null
        load().onSuccess { rows = it }.onFailure { error = it.message ?: "无法读取分享列表" }
        loading = false
    }
    LaunchedEffect(pending) {
        val code = pending ?: return@LaunchedEffect
        error = null
        revoke(code).onSuccess { rows = rows.filterNot { it.code == code } }
            .onFailure { error = it.message ?: "撤销失败，请重试" }
        pending = null
    }

    ModalBottomSheet(onDismissRequest = { if (pending == null) onDismiss() }) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("我的分享", style = MaterialTheme.typography.titleLarge)
            Text("撤销后口令无法继续导入，已经另存的课表仍在对方设备上。")
            error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            if (loading) Text("正在读取分享…")
            else if (rows.isEmpty() && error == null) Text("暂无有效分享")
            TextButton(onClick = { loading = true; reload++ }, enabled = !loading && pending == null) { Text("刷新") }
            for (share in rows) {
                Text(share.code)
                Text("有效期至 ${java.text.DateFormat.getDateTimeInstance().format(java.util.Date(share.expiresAt))}")
                OutlinedButton(onClick = { confirmation = share.code }, enabled = !loading && pending == null) {
                    Text(if (pending == share.code) "正在撤销…" else "撤销口令")
                }
            }
        }
    }
    confirmation?.let { code ->
        AlertDialog(
            onDismissRequest = { confirmation = null },
            title = { Text("撤销分享口令") },
            text = { Text("撤销后，收到此口令的人将无法继续导入课表。") },
            confirmButton = { TextButton(onClick = { confirmation = null; pending = code }) { Text("确认撤销") } },
            dismissButton = { TextButton(onClick = { confirmation = null }) { Text("取消") } }
        )
    }
}

/** 口令导出设置：披露粒度（仅当前周 / 隐藏备注）。 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ShareOptionsSheet(
    onExport: (onlyCurrentWeek: Boolean, hideRemarks: Boolean) -> Unit,
    onManage: (() -> Unit)? = null,
    onDismiss: () -> Unit
) {
    var onlyCurrentWeek by remember { mutableStateOf(false) }
    var hideRemarks by remember { mutableStateOf(false) }

    ModalBottomSheet(onDismissRequest = onDismiss) {
        if (onManage != null) TextButton(onClick = onManage) { Text("管理我的分享") }
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp)
        ) {
            Text("导入与分享", fontSize = 17.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface)
            Text(
                "登录后可生成长口令，建议复制分享链接。同学可在晚风课表中粘贴导入，有效期以服务端设置为准。",
                fontSize = 12.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 6.dp)
            )
            ShareToggle("仅分享当前周", onlyCurrentWeek) { onlyCurrentWeek = it }
            ShareToggle("隐藏课程备注", hideRemarks) { hideRemarks = it }
            Spacer(modifier = Modifier.height(16.dp))
            Button(
                onClick = { onExport(onlyCurrentWeek, hideRemarks) },
                modifier = Modifier.fillMaxWidth().height(46.dp),
                shape = AppShapes.pill
            ) { Text("生成口令", fontSize = 15.sp, fontWeight = FontWeight.SemiBold) }
        }
    }
}

@Composable
private fun ShareToggle(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, fontSize = 14.sp, color = MaterialTheme.colorScheme.onSurface, modifier = Modifier.weight(1f))
        GlassSwitch(checked = checked, onCheckedChange = onChange)
    }
}

/** 口令结果弹窗：口令 + 同源导入链接 + 复制/系统分享。 */
@Composable
fun ShareCodeDialog(code: String, link: String, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val appName = com.yunshu.time.ui.components.LocalAppConfig.current.name
    val shareText = "我在${appName}分享了课程表，口令: $code。在晚风课表的口令导入中粘贴口令或链接：$link"
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("课表口令已生成", textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth()) },
        text = {
            Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
                Text(
                    code,
                    fontSize = 34.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 8.sp,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(vertical = 10.dp)
                )
                Text("请在晚风课表中导入，有效期以服务端设置为准", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(modifier = Modifier.height(10.dp))
                Text(
                    link,
                    fontSize = 10.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2
                )
            }
        },
        confirmButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(horizontal = 8.dp)) {
                OutlinedButton(onClick = {
                    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                    cm.setPrimaryClip(ClipData.newPlainText("yunshu_share", shareText))
                    android.widget.Toast.makeText(context, "已复制口令与链接", android.widget.Toast.LENGTH_SHORT).show()
                }) { Text("复制") }
                Button(onClick = {
                    val send = Intent(Intent.ACTION_SEND).apply {
                        type = "text/plain"
                        putExtra(Intent.EXTRA_TEXT, shareText)
                    }
                    context.startActivity(Intent.createChooser(send, "分享课表"))
                }) { Text("分享") }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("关闭") }
        }
    )
}

/** 口令导入：支持新旧口令。 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ShareImportSheet(
    code: String,
    loading: Boolean,
    error: String?,
    onCodeChange: (String) -> Unit,
    onImport: (String) -> Unit,
    onDismiss: () -> Unit
) {
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp)
        ) {
            Text("口令导入", fontSize = 17.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface)
            Text(
                "输入 6 位或 32 位分享口令，也可粘贴完整分享文案或链接。",
                fontSize = 12.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 6.dp)
            )
            OutlinedTextField(
                value = code,
                onValueChange = { if (!loading) onCodeChange(normalizeShareInput(it)) },
                enabled = !loading,
                label = { Text("口令（如 ABC234）") },
                isError = code.isNotEmpty() && (code.length > 6 || code.any { it !in 'A'..'Z' && it !in '0'..'9' }),
                supportingText = if (code.isNotEmpty() && (code.length > 6 || code.any { it !in 'A'..'Z' && it !in '0'..'9' })) {
                    { Text("请输入6位英文字母或数字，也可粘贴分享文案或链接") }
                } else null,
                singleLine = true,
                modifier = Modifier.fillMaxWidth().padding(top = 12.dp)
            )
            if (error != null) {
                Text(error, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(top = 8.dp))
            }
            Spacer(modifier = Modifier.height(16.dp))
            Button(
                onClick = { if (!loading && validShareCode.matches(code)) onImport(code) },
                enabled = !loading && validShareCode.matches(code),
                modifier = Modifier.fillMaxWidth().height(46.dp),
                shape = AppShapes.pill
            ) { Text(if (loading) "正在获取课表…" else "获取课表", fontSize = 15.sp) }
            TextButton(onClick = onDismiss, modifier = Modifier.align(Alignment.End)) { Text("取消") }
        }
    }
}

/** 导入确认：覆盖 / 合并。 */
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
                fontSize = 14.sp
            )
            if (loading) Text("正在导入…", modifier = Modifier.padding(top = 10.dp))
            if (error != null) Text(error, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(top = 10.dp))
            }
        },
        confirmButton = {
            TextButton(onClick = onReplace, enabled = !loading) { Text("覆盖本地", color = MaterialTheme.colorScheme.primary) }
        },
        dismissButton = {
            Row {
                TextButton(onClick = onMerge, enabled = !loading) { Text("合并") }
                TextButton(onClick = onDismiss, enabled = !loading) { Text("取消") }
            }
        }
    )
}
