package com.yunshu.time.push

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.util.Log
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.igexin.sdk.PushManager
import com.yunshu.time.BuildConfig
import com.yunshu.time.MainActivity
import com.yunshu.time.R
import com.yunshu.time.data.repo.appConfig
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.json.JSONObject

/** uniPush 2.0 官方 Android 通道：客户端凭据来自本机配置，服务端密钥不进入 APK。 */
object UniPush {
    data class State(val enabled: Boolean = false, val registered: Boolean = false, val online: Boolean = false,
        val message: String = "尚未开启云端消息推送")
    private val mutableState = MutableStateFlow(State())
    val state = mutableState.asStateFlow()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var registrationTimeout: Job? = null
    private fun preferences(context: Context) = context.getSharedPreferences("uni_push", Context.MODE_PRIVATE)
    fun enabled(context: Context) = preferences(context).getBoolean("enabled", false)

    fun restore(context: Context) { if (enabled(context)) enable(context) }

    private fun installDiagnostics(context: Context) {
        if (!BuildConfig.DEBUG) return
        val metadata = context.packageManager.getApplicationInfo(context.packageName, PackageManager.GET_META_DATA).metaData
        val identifiers = listOf("GETUI_APPID", "GY_APP_ID", "PUSH_APPID", "dcloud_appkey")
            .mapNotNull { metadata?.getString(it)?.takeIf(String::isNotBlank) }
        fun redact(value: String): String {
            var result = value
            identifiers.forEach { result = result.replace(it, "[标识已隐藏]") }
            return result.replace(Regex("\\b[0-9A-Fa-f]{16,}\\b"), "[标识已隐藏]").take(2_000)
        }
        PushManager.getInstance().setDebugLogger(context.applicationContext) { message ->
            Log.d("UniPushDiagnostics", redact(message.orEmpty()))
        }
    }

    fun enable(context: Context) {
        if (!BuildConfig.UNI_PUSH_CONFIGURED) {
            mutableState.value = State(message = "推送服务尚未配置")
            return
        }
        preferences(context).edit().putBoolean("enabled", true).apply()
        mutableState.value = State(enabled = true, message = "正在注册推送服务…")
        registrationTimeout?.cancel()
        registrationTimeout = scope.launch {
            delay(30_000L)
            if (!enabled(context)) return@launch
            val cachedClientId = runCatching {
                PushManager.getInstance().getClientid(context.applicationContext)
            }.getOrNull()?.takeIf { it.isNotBlank() }
            if (BuildConfig.DEBUG) Log.d("UniPushDiagnostics", "SDK CID cache available=${cachedClientId != null}")
            if (cachedClientId != null) {
                onClientId(context, cachedClientId)
                return@launch
            }
            mutableState.update { current ->
                if (current.enabled && !current.registered && !current.online) current.copy(
                    message = "尚未取得推送标识，请检查网络和推送应用配置后重试") else current
            }
        }
        try {
            val sdk = PushManager.getInstance()
            if (BuildConfig.DEBUG) {
                installDiagnostics(context)
                sdk.checkManifest(context.applicationContext)
            }
            sdk.setImeiEnable(context, false)
            sdk.setImsiEnable(context, false)
            sdk.setMacEnable(context, false)
            sdk.setIccIdEnable(context, false)
            sdk.setSerialNumberEnable(context, false)
            sdk.setLinkMerge(context, false)
            sdk.setScenePush(context, false)
            sdk.setEmergencyPush(context, false)
            sdk.preInit(context.applicationContext)
            sdk.initialize(context.applicationContext)
            sdk.setNotificationIcon(context.applicationContext, "ic_reminder", "ic_launcher_foreground")
            sdk.turnOnPush(context.applicationContext)
            sdk.getClientid(context)?.takeIf { it.isNotBlank() }?.let { onClientId(context, it) }
        } catch (_: Exception) {
            mutableState.value = State(enabled = true, message = "推送初始化失败，请关闭后重试")
        } catch (_: LinkageError) {
            mutableState.value = State(enabled = true, message = "当前设备无法加载推送组件，请关闭后重试")
        }
    }

    fun disable(context: Context) {
        registrationTimeout?.cancel()
        preferences(context).edit().putBoolean("enabled", false).remove("clientId").apply()
        runCatching { PushManager.getInstance().turnOffPush(context.applicationContext) }
        mutableState.value = State()
    }

    fun onClientId(context: Context, clientId: String) {
        if (!enabled(context) || clientId.isBlank()) return
        registrationTimeout?.cancel()
        preferences(context).edit().putString("clientId", clientId).apply()
        mutableState.update { current ->
            if (enabled(context)) current.copy(enabled = true, registered = true,
                message = "已取得推送标识，等待云端消息") else current
        }
    }

    fun onOnline(context: Context, online: Boolean) {
        mutableState.update { current ->
            if (enabled(context)) current.copy(enabled = true, online = online,
                message = if (online) "推送服务已连接" else "推送服务暂未连接，将自动重试") else current
        }
    }

    fun notifyMessage(context: Context, payload: ByteArray?, messageId: String) {
        if (Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(context,
                Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
        if (!enabled(context) || payload == null || payload.size > 64 * 1024 ||
            !NotificationManagerCompat.from(context).areNotificationsEnabled()) return
        val data = runCatching { JSONObject(payload.toString(Charsets.UTF_8)) }.getOrNull()
        val title = data?.optString("title")?.takeIf { it.isNotBlank() }?.take(200) ?: context.appConfig.name
        val content = data?.optString("content")?.takeIf { it.isNotBlank() }?.take(2_000)
            ?: "收到一条云端消息，点按打开应用"
        val manager = context.getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(NotificationChannel("cloud_messages", "云端消息", NotificationManager.IMPORTANCE_DEFAULT))
        val id = messageId.hashCode()
        val intent = Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        val pending = PendingIntent.getActivity(context, id, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val notification = NotificationCompat.Builder(context, "cloud_messages")
            .setSmallIcon(R.drawable.ic_reminder).setContentTitle(title).setContentText(content)
            .setStyle(NotificationCompat.BigTextStyle().bigText(content)).setContentIntent(pending).setAutoCancel(true).build()
        runCatching { manager.notify(id, notification) }
    }
}
