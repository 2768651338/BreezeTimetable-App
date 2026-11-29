package com.yunshu.time.ui.settings

import android.Manifest
import android.content.Intent
import android.os.Build
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.core.app.NotificationManagerCompat
import com.yunshu.time.push.GetuiPush
import com.yunshu.time.ui.components.SettingEntry
import com.yunshu.time.ui.components.ToggleRow

@Composable
internal fun CloudPushEntry() {
    val context = LocalContext.current
    val state by GetuiPush.state.collectAsState()
    var notificationsAllowed by remember { mutableStateOf(NotificationManagerCompat.from(context).areNotificationsEnabled()) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        notificationsAllowed = NotificationManagerCompat.from(context).areNotificationsEnabled()
        if (state.enabled && notificationsAllowed) GetuiPush.restore(context)
    }
    LaunchedEffect(context) { if (GetuiPush.enabled(context) && !state.enabled) GetuiPush.restore(context) }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { allowed ->
        notificationsAllowed = NotificationManagerCompat.from(context).areNotificationsEnabled()
        if (allowed) GetuiPush.enable(context)
        else Toast.makeText(context, "通知权限未开启，可在系统应用设置中开启后重试", Toast.LENGTH_LONG).show()
    }
    ToggleRow(Icons.Rounded.Notifications, "云端消息推送", "使用个推接收应用云端消息", state.enabled) { enable ->
        if (!enable) GetuiPush.disable(context)
        else if (Build.VERSION.SDK_INT >= 33 && !NotificationManagerCompat.from(context).areNotificationsEnabled()) {
            permission.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else GetuiPush.enable(context)
    }
    SettingEntry(Icons.Rounded.Notifications, "推送状态",
        if (state.enabled && !notificationsAllowed) "系统通知已关闭，点按前往设置" else state.message) {
        val opened = runCatching {
            context.startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName))
        }.isSuccess
        if (!opened) Toast.makeText(context, "无法打开通知设置，请从系统设置进入", Toast.LENGTH_LONG).show()
    }
}
