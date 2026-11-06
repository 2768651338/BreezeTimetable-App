package com.yunshu.time.ui.settings

import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Intent
import android.os.Build
import android.os.SystemClock
import android.provider.Settings
import android.widget.Toast
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.HelpOutline
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.yunshu.time.ui.components.GlassAlertDialog
import com.yunshu.time.ui.components.LocalAppConfig
import com.yunshu.time.ui.components.SettingEntry
import com.yunshu.time.ui.theme.LocalGlassDark
import com.yunshu.time.widget.TimetableWidgetMedium
import com.yunshu.time.widget.TimetableWidgetSmall
import com.yunshu.time.widget.WidgetPinner
import kotlinx.coroutines.delay

private data class PendingWidgetPin(val medium: Boolean, val previousIds: Set<Int>)

@Composable
internal fun WidgetPinEntries() {
    val context = LocalContext.current
    val appName = LocalAppConfig.current.name
    val owner = LocalLifecycleOwner.current
    val manager = remember(context) { AppWidgetManager.getInstance(context) }
    fun ids(medium: Boolean) = manager.getAppWidgetIds(ComponentName(context,
        if (medium) TimetableWidgetMedium::class.java else TimetableWidgetSmall::class.java)).toSet()
    var smallPinned by remember { mutableStateOf(ids(false).isNotEmpty()) }
    var mediumPinned by remember { mutableStateOf(ids(true).isNotEmpty()) }
    var pinSupported by remember { mutableStateOf(manager.isRequestPinAppWidgetSupported) }
    var pending by remember { mutableStateOf<PendingWidgetPin?>(null) }
    var status by remember { mutableStateOf<String?>(null) }
    var showHelp by remember { mutableStateOf(false) }
    val normalWeight = FontWeight(if (LocalGlassDark.current) 360 else 400)

    fun refreshPinned() {
        smallPinned = ids(false).isNotEmpty()
        mediumPinned = ids(true).isNotEmpty()
        pinSupported = manager.isRequestPinAppWidgetSupported
    }

    DisposableEffect(owner, manager) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) refreshPinned()
        }
        owner.lifecycle.addObserver(observer)
        onDispose { owner.lifecycle.removeObserver(observer) }
    }
    LaunchedEffect(pending, owner) {
        val request = pending ?: return@LaunchedEffect
        // 系统添加窗口可能暂停当前页面；仅在页面可交互时计时，不打断系统确认。
        owner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            val startedAt = SystemClock.elapsedRealtime()
            while (SystemClock.elapsedRealtime() - startedAt < 15_000L) {
                refreshPinned()
                if ((ids(request.medium) - request.previousIds).isNotEmpty()) {
                    status = "小组件已添加到桌面"
                    pending = null
                    return@repeatOnLifecycle
                }
                delay(500L)
            }
            pending = null
            status = "尚未检测到新增小组件；若未出现添加窗口，可使用手动添加。"
            showHelp = true
        }
    }

    fun requestPin(medium: Boolean) {
        if (pending != null) return
        val previousIds = ids(medium)
        when (WidgetPinner.pin(context, medium)) {
            WidgetPinner.Result.REQUESTED -> {
                pending = PendingWidgetPin(medium, previousIds)
                status = "已向桌面发送请求，请在系统窗口确认。若未弹出窗口，可查看手动添加方法。"
            }
            WidgetPinner.Result.UNSUPPORTED -> {
                status = "当前桌面不支持应用内添加，请手动添加小组件。"
                showHelp = true
            }
            WidgetPinner.Result.FAILED -> {
                status = "桌面未接受添加请求，请检查桌面设置或手动添加。"
                showHelp = true
            }
        }
    }

    SettingEntry(Icons.Rounded.Visibility, "2x2 · 下一节课组件",
        if (pending?.medium == false) "等待系统确认…" else if (smallPinned) "已添加到桌面 · 点击可再添加" else "点击添加到桌面",
        onClick = if (pending != null) null else ({ requestPin(false) }))
    SettingEntry(Icons.Rounded.Visibility, "2x4 · 今日课程列表",
        if (pending?.medium == true) "等待系统确认…" else if (mediumPinned) "已添加到桌面 · 点击可再添加" else "点击添加到桌面",
        onClick = if (pending != null) null else ({ requestPin(true) }))
    status?.let {
        Text(it, Modifier.padding(horizontal = 14.dp, vertical = 8.dp).semantics { liveRegion = LiveRegionMode.Polite },
            color = MaterialTheme.colorScheme.onSurfaceVariant, fontWeight = normalWeight)
    }
    SettingEntry(Icons.AutoMirrored.Rounded.HelpOutline, "手动添加小组件",
        if (pinSupported) "未弹出添加窗口？查看桌面添加方法" else "当前桌面不支持快捷添加，查看操作方法",
        onClick = { showHelp = true })

    if (showHelp) GlassAlertDialog(
        onDismissRequest = { showHelp = false },
        title = { Text("添加桌面小组件") },
        text = {
            Column {
                Text("1. 返回桌面，长按空白处或双指捏合，进入“添加小组件”。\n\n2. 找到“$appName”，选择“课表 · 下一节课”或“课表 · 今日列表”，添加到有足够空间的桌面。",
                    fontWeight = normalWeight)
                if (listOf(Build.MANUFACTURER, Build.BRAND).any {
                    it.equals("xiaomi", true) || it.equals("redmi", true) || it.equals("poco", true)
                }) Text("小米、Redmi 或 POCO：如果先进入小组件商店，请查找“安卓小组件”或“全部应用”入口。若仍无法添加，请检查桌面布局锁定及应用的桌面相关权限。",
                    Modifier.padding(top = 12.dp), fontWeight = normalWeight)
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val opened = runCatching {
                    context.startActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                }.isSuccess
                if (opened) showHelp = false
                else Toast.makeText(context, "无法打开桌面，请按系统主页键返回", Toast.LENGTH_LONG).show()
            }) { Text("前往桌面") }
        },
        dismissButton = {
            TextButton(onClick = {
                val opened = runCatching {
                    context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                        "package:${context.packageName}".toUri()))
                }.isSuccess
                if (opened) showHelp = false
                else Toast.makeText(context, "无法打开应用设置，请从系统设置进入", Toast.LENGTH_LONG).show()
            }) { Text("应用设置") }
            TextButton(onClick = { showHelp = false }) { Text("关闭") }
        }
    )
}
