package com.yunshu.time.ui.settings

import android.content.Intent
import android.widget.Toast
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.core.text.HtmlCompat
import com.yunshu.time.BuildConfig
import com.yunshu.time.data.model.AppRelease
import com.yunshu.time.data.repo.appConfigRepository
import com.yunshu.time.ui.components.GlassAlertDialog
import com.yunshu.time.ui.components.LocalAppConfig
import com.yunshu.time.ui.components.SettingEntry
import com.yunshu.time.ui.theme.LocalGlassDark
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

@Composable
internal fun AppUpdateEntry() {
    val context = LocalContext.current
    val repository = context.appConfigRepository
    val scope = rememberCoroutineScope()
    var checking by remember { mutableStateOf(false) }
    var feedback by remember { mutableStateOf<String?>(null) }
    var offered by remember { mutableStateOf<AppRelease?>(null) }

    SettingEntry(
        Icons.Rounded.SystemUpdate,
        if (checking) "正在检查更新…" else "检查更新",
        feedback ?: "当前版本 ${BuildConfig.VERSION_NAME}",
        onClick = if (checking) null else (checkUpdate@{
            if (checking) return@checkUpdate
            checking = true
            feedback = null
            scope.launch {
                try {
                    val refreshed = withTimeoutOrNull(25_000L) { repository.refresh(force = true) }
                    if (refreshed != true) {
                        feedback = "检查失败，请检查网络后重试"
                    } else {
                        val release = repository.config.value.release
                        when {
                            release == null -> feedback = "暂未发布有效的版本信息，请稍后重试"
                            release.versionCode <= BuildConfig.VERSION_CODE -> feedback = "当前已是最新版本"
                            else -> {
                                repository.claimUpdatePrompt(release.versionCode)
                                offered = release
                                feedback = "发现新版本 ${release.version}"
                            }
                        }
                    }
                } finally {
                    checking = false
                }
            }
        })
    )
    offered?.let { release -> AppUpdateDialog(release) { offered = null } }
}

/** 主页面统一提示，同一次应用运行中每个发布版本只自动提示一次。 */
@Composable
fun AutomaticAppUpdatePrompt() {
    val repository = LocalContext.current.appConfigRepository
    val release = LocalAppConfig.current.release
    var offered by remember { mutableStateOf<AppRelease?>(null) }
    LaunchedEffect(release) {
        if (release != null && release.versionCode > BuildConfig.VERSION_CODE &&
            release.downloadUrl != null && repository.claimUpdatePrompt(release.versionCode)) {
            offered = release
        }
    }
    offered?.let { value -> AppUpdateDialog(value) { offered = null } }
}

@Composable
private fun AppUpdateDialog(release: AppRelease, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val normalWeight = FontWeight(if (LocalGlassDark.current) 360 else 400)
    val notes = remember(release.notes) {
        HtmlCompat.fromHtml(release.notes, HtmlCompat.FROM_HTML_MODE_COMPACT).toString().trim()
    }
    GlassAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("发现新版本 ${release.version}") },
        text = {
            Column {
                Text("当前版本 ${BuildConfig.VERSION_NAME} · 新版本 ${release.version}", fontWeight = normalWeight)
                if (notes.isNotBlank()) Text(notes, Modifier.padding(top = 12.dp), fontWeight = normalWeight)
                if (release.downloadUrl == null) Text(
                    "新版本暂未提供可用的下载地址，请稍后再试。",
                    Modifier.padding(top = 12.dp), color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontWeight = normalWeight
                )
            }
        },
        confirmButton = {
            if (release.downloadUrl == null) TextButton(onClick = onDismiss) { Text("知道了") }
            else TextButton(onClick = {
                val opened = runCatching {
                    context.startActivity(Intent(Intent.ACTION_VIEW, release.downloadUrl.toUri()))
                }.isSuccess
                if (opened) onDismiss()
                else Toast.makeText(context, "无法打开下载地址，请检查是否已安装浏览器", Toast.LENGTH_LONG).show()
            }) { Text("前往下载") }
        },
        dismissButton = if (release.downloadUrl == null) null else ({
            TextButton(onClick = onDismiss) { Text("稍后再说") }
        })
    )
}
