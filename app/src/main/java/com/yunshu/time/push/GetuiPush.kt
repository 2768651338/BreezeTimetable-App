package com.yunshu.time.push

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.os.Build
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.igexin.sdk.PushManager
import com.yunshu.time.BuildConfig
import com.yunshu.time.MainActivity
import com.yunshu.time.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.io.File

/**
 * 独立个推客户端通道。
 *
 * AppID 由构建占位符写入清单；AppKey 与 MasterSecret 仅供服务端使用，不进入 APK。
 */
object GetuiPush {
    data class State(
        val enabled: Boolean = false,
        val registered: Boolean = false,
        val online: Boolean = false,
        val bound: Boolean = false,
        val clientId: String = "",
        val message: String = "尚未开启云端消息推送"
    )

    private const val PREFS = "getui_push"
    private const val LEGACY_PREFS = "uni_push"
    private const val KEY_ENABLED = "enabled"
    private const val KEY_CLIENT_ID = "client_id"
    private const val KEY_BOUND_CLIENT_ID = "bound_client_id"
    private const val KEY_BOUND_UID = "bound_uid"
    private const val KEY_BINDING_SCOPE = "binding_scope"
    private const val KEY_SUBMITTED_CLIENT_ID = "submitted_client_id"
    private const val KEY_SUBMITTED_UID = "submitted_uid"
    private const val CHANNEL_ID = "getui_cloud_messages"
    private const val MAX_PAYLOAD_BYTES = 64 * 1024

    private val mutableState = MutableStateFlow(State())
    val state = mutableState.asStateFlow()
    private val mutableBindingRefresh = MutableStateFlow(0L)
    val bindingRefresh = mutableBindingRefresh.asStateFlow()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var registrationTimeout: Job? = null
    private var initialized = false
    private var diagnosticsInstalled = false

    @Synchronized
    fun initialize(context: Context) {
        if (initialized) return
        migrateLegacyPreference(context)
        if (preferences(context).getString(KEY_BINDING_SCOPE, "") != "timetable") {
            preferences(context).edit().remove(KEY_BOUND_CLIENT_ID).remove(KEY_BOUND_UID)
                .putString(KEY_BINDING_SCOPE, "timetable").apply()
        }
        refreshInitialState(context)
        initialized = true
        context.applicationContext.getSystemService(ConnectivityManager::class.java)
            .registerDefaultNetworkCallback(object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: Network) {
                    requestBindingRetry()
                }

                override fun onCapabilitiesChanged(network: Network, capabilities: NetworkCapabilities) {
                    if (capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)) requestBindingRetry()
                }
            })
    }

    private fun preferences(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun enabled(context: Context): Boolean {
        initialize(context)
        return preferences(context).getBoolean(KEY_ENABLED, false)
    }

    fun clientId(context: Context): String {
        initialize(context)
        return preferences(context).getString(KEY_CLIENT_ID, "").orEmpty().trim()
    }

    fun isBound(context: Context, clientId: String, uid: Long): Boolean {
        initialize(context)
        return readBound(context, clientId, uid)
    }

    fun requestBindingRetry() {
        mutableBindingRefresh.update { it + 1 }
    }

    fun recordBindingAttempt(context: Context, clientId: String, uid: Long) {
        preferences(context).edit().putString(KEY_SUBMITTED_CLIENT_ID, clientId)
            .putLong(KEY_SUBMITTED_UID, uid).apply()
    }

    fun submittedClientId(context: Context, uid: Long): String {
        val prefs = preferences(context)
        return when (uid) {
            prefs.getLong(KEY_SUBMITTED_UID, 0L) -> prefs.getString(KEY_SUBMITTED_CLIENT_ID, "").orEmpty()
            prefs.getLong(KEY_BOUND_UID, 0L) -> prefs.getString(KEY_BOUND_CLIENT_ID, "").orEmpty()
            else -> ""
        }
    }

    fun restore(context: Context) {
        initialize(context)
        requestBindingRetry()
        if (!enabled(context)) return
        startSdk(context)
    }

    /**
     * 在 `:pushservice` 进程里初始化 SDK。
     *
     * 个推的主进程与推送进程通过 [com.igexin.sdk.PushService] 互相探活：主进程会查询推送
     * 进程的 pid，而该进程必须同样执行过 `preInit` / `initialize` 才会应答。只做主进程初始化时
     * SDK 日志会停在 `onHandleIntent() = get sdk service pid`，永远不会回调 CID。
     */
    fun initPushProcess(context: Context) {
        if (!BuildConfig.GETUI_PUSH_CONFIGURED) return
        val app = context.applicationContext
        try {
            installDiagnostics(app)
            val sdk = PushManager.getInstance()
            sdk.setImeiEnable(app, false)
            sdk.setImsiEnable(app, false)
            sdk.setMacEnable(app, false)
            sdk.setIccIdEnable(app, false)
            sdk.setSerialNumberEnable(app, false)
            sdk.preInit(app)
            sdk.initialize(app)
        } catch (error: Exception) {
            Log.w(TAG, "推送进程初始化失败 type=${error.javaClass.simpleName}")
        } catch (error: LinkageError) {
            Log.w(TAG, "推送进程组件加载失败 type=${error.javaClass.simpleName}")
        }
    }

    fun enable(context: Context) {
        initialize(context)
        if (!BuildConfig.GETUI_PUSH_CONFIGURED) {
            mutableState.value = State(message = "推送服务尚未配置")
            return
        }
        preferences(context).edit().putBoolean(KEY_ENABLED, true).apply()
        val cachedClientId = clientId(context)
        mutableState.value = State(
            enabled = true,
            registered = cachedClientId.isNotBlank(),
            clientId = cachedClientId,
            bound = isBound(context, cachedClientId, preferences(context).getLong(KEY_BOUND_UID, 0L)),
            message = if (cachedClientId.isBlank()) "正在注册个推服务…" else "正在连接个推服务…"
        )
        startSdk(context)
    }

    fun disable(context: Context) {
        initialize(context)
        registrationTimeout?.cancel()
        preferences(context).edit().putBoolean(KEY_ENABLED, false).apply()
        runCatching { PushManager.getInstance().turnOffPush(context.applicationContext) }
        mutableState.value = State(clientId = clientId(context))
    }

    private fun startSdk(context: Context) {
        if (!BuildConfig.GETUI_PUSH_CONFIGURED || !enabled(context)) return
        registrationTimeout?.cancel()
        registrationTimeout = scope.launch {
            delay(30_000L)
            if (!enabled(context)) return@launch
            val cachedClientId = runCatching {
                PushManager.getInstance().getClientid(context.applicationContext)
            }.getOrNull()?.takeIf(String::isNotBlank)
            if (BuildConfig.DEBUG) Log.d(TAG, "SDK CID cache available=${cachedClientId != null}")
            if (cachedClientId != null) {
                onClientId(context, cachedClientId)
            } else {
                mutableState.update { current ->
                    if (current.enabled && !current.registered) current.copy(
                        message = "尚未取得个推 CID，请检查网络和推送应用配置后重试"
                    ) else current
                }
            }
        }
        try {
            val sdk = PushManager.getInstance()
            if (BuildConfig.DEBUG) {
                installDiagnostics(context)
                sdk.checkManifest(context.applicationContext)
            }
            sdk.setImeiEnable(context.applicationContext, false)
            sdk.setImsiEnable(context.applicationContext, false)
            sdk.setMacEnable(context.applicationContext, false)
            sdk.setIccIdEnable(context.applicationContext, false)
            sdk.setSerialNumberEnable(context.applicationContext, false)
            sdk.setLinkMerge(context, false)
            sdk.setScenePush(context, false)
            sdk.setEmergencyPush(context, false)
            sdk.preInit(context.applicationContext)
            sdk.initialize(context.applicationContext)
            sdk.setNotificationIcon(context.applicationContext, "ic_reminder", "ic_launcher_foreground")
            sdk.turnOnPush(context.applicationContext)
            sdk.getClientid(context.applicationContext)?.takeIf(String::isNotBlank)?.let {
                onClientId(context, it)
            }
        } catch (error: Exception) {
            Log.w(TAG, "个推初始化失败 type=${error.javaClass.simpleName}")
            mutableState.update { it.copy(enabled = true, message = "推送初始化失败，请关闭后重试") }
        } catch (error: LinkageError) {
            Log.w(TAG, "个推组件加载失败 type=${error.javaClass.simpleName}")
            mutableState.update { it.copy(enabled = true, message = "当前设备无法加载推送组件，请关闭后重试") }
        }
    }

    fun onClientId(context: Context, clientId: String) {
        initialize(context)
        val cid = clientId.trim()
        if (!validClientId(cid)) return
        val prefs = preferences(context)
        val previous = prefs.getString(KEY_CLIENT_ID, "").orEmpty()
        val editor = prefs.edit().putString(KEY_CLIENT_ID, cid)
        if (previous != cid) editor.remove(KEY_BOUND_CLIENT_ID).remove(KEY_BOUND_UID)
        editor.apply()
        registrationTimeout?.cancel()
        if (!enabled(context)) {
            mutableState.update { it.copy(clientId = cid) }
            return
        }
        val bound = isBound(context, cid, prefs.getLong(KEY_BOUND_UID, 0L))
        mutableState.update { current ->
            current.copy(
                enabled = true,
                registered = true,
                bound = bound,
                clientId = cid,
                message = when {
                    current.online -> "推送服务已连接"
                    bound -> "推送标识已绑定当前账号"
                    else -> "已取得个推 CID，正在连接"
                }
            )
        }
    }

    fun onOnline(context: Context, online: Boolean) {
        initialize(context)
        if (!enabled(context)) return
        mutableState.update { current ->
            current.copy(
                enabled = true,
                online = online,
                message = when {
                    online -> if (current.bound) "推送已连接并绑定当前账号" else "推送服务已连接"
                    else -> "推送服务暂未连接，将自动重试"
                }
            )
        }
    }

    fun markBound(context: Context, clientId: String, uid: Long) {
        initialize(context)
        if (clientId.isBlank() || uid <= 0L) return
        preferences(context).edit()
            .putString(KEY_BOUND_CLIENT_ID, clientId)
            .putLong(KEY_BOUND_UID, uid)
            .apply()
        mutableState.update { current ->
            if (current.enabled && clientId == GetuiPush.clientId(context)) current.copy(
                bound = true,
                message = if (current.online) "推送已连接并绑定当前账号" else "推送标识已绑定当前账号"
            ) else current
        }
    }

    fun markUnbound(context: Context) {
        initialize(context)
        preferences(context).edit().remove(KEY_BOUND_CLIENT_ID).remove(KEY_BOUND_UID)
            .remove(KEY_SUBMITTED_CLIENT_ID).remove(KEY_SUBMITTED_UID).apply()
        mutableState.update { current ->
            if (!current.enabled) current.copy(bound = false)
            else current.copy(
                bound = false,
                message = if (current.registered) "已取得个推 CID，等待账号绑定" else current.message
            )
        }
    }

    fun markBindingFailed(context: Context) {
        initialize(context)
        mutableState.update { current ->
            current.copy(message = if (current.enabled) "账号绑定暂未完成，联网后将自动重试"
                else "推送已关闭，账号解绑将在联网后重试")
        }
    }

    fun notifyMessage(context: Context, payload: ByteArray?, messageId: String) {
        initialize(context)
        if (!enabled(context) || payload == null || payload.size > MAX_PAYLOAD_BYTES) return
        if (Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) != PackageManager.PERMISSION_GRANTED
        ) return
        if (!NotificationManagerCompat.from(context).areNotificationsEnabled()) return
        val display = parseDisplay(context, payload)
        val manager = context.getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, "云端消息", NotificationManager.IMPORTANCE_DEFAULT)
        )
        val id = (messageId.ifBlank { "${display.title}:${display.content}" }).hashCode()
        val intent = Intent(context, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        val pending = PendingIntent.getActivity(
            context,
            id,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_reminder)
            .setContentTitle(display.title)
            .setContentText(display.content)
            .setStyle(NotificationCompat.BigTextStyle().bigText(display.content))
            .setContentIntent(pending)
            .setAutoCancel(true)
            .build()
        runCatching { manager.notify(id, notification) }
    }

    private fun refreshInitialState(context: Context) {
        val prefs = preferences(context)
        val enabled = prefs.getBoolean(KEY_ENABLED, false)
        val cid = prefs.getString(KEY_CLIENT_ID, "").orEmpty()
        val bound = readBound(context, cid, prefs.getLong(KEY_BOUND_UID, 0L))
        mutableState.value = State(
            enabled = enabled,
            registered = enabled && cid.isNotBlank(),
            bound = bound,
            clientId = cid,
            message = when {
                !enabled -> "尚未开启云端消息推送"
                cid.isBlank() -> "正在注册个推服务…"
                else -> "正在恢复个推连接…"
            }
        )
    }

    private fun migrateLegacyPreference(context: Context) {
        val legacyFile = File(context.applicationContext.dataDir, "shared_prefs/$LEGACY_PREFS.xml")
        if (!legacyFile.isFile) return
        val legacy = context.applicationContext.getSharedPreferences(LEGACY_PREFS, Context.MODE_PRIVATE)
        val current = preferences(context)
        if (!current.contains(KEY_ENABLED) && legacy.contains(KEY_ENABLED)) {
            current.edit().putBoolean(KEY_ENABLED, legacy.getBoolean(KEY_ENABLED, false)).apply()
        }
        legacy.edit().clear().apply()
    }

    private fun installDiagnostics(context: Context) {
        if (diagnosticsInstalled || !BuildConfig.DEBUG) return
        diagnosticsInstalled = true
        val metadata = context.packageManager
            .getApplicationInfo(context.packageName, PackageManager.GET_META_DATA).metaData
        val identifiers = listOf("GETUI_APPID", "GY_APP_ID")
            .mapNotNull { metadata?.getString(it)?.takeIf(String::isNotBlank) }
        fun redact(value: String): String {
            var result = value
            identifiers.forEach { result = result.replace(it, "[标识已隐藏]") }
            return result.replace(Regex("\\b[0-9A-Fa-f]{16,}\\b"), "[标识已隐藏]").take(2_000)
        }
        PushManager.getInstance().setDebugLogger(context.applicationContext) { message ->
            Log.d(TAG, redact(message.orEmpty()))
        }
    }

    private data class Display(val title: String, val content: String)

    private fun parseDisplay(context: Context, payload: ByteArray): Display {
        val fallbackTitle = context.getString(R.string.app_name)
        val raw = payload.toString(Charsets.UTF_8).trim()
        if (raw.isBlank()) return Display(fallbackTitle, "收到一条云端消息，点按打开应用")
        val root = runCatching { JSONObject(raw) }.getOrNull()
            ?: return Display(fallbackTitle, raw.take(2_000))
        val notification = root.optJSONObject("notification") ?: root.optJSONObject("display")
        val title = firstText(notification, "title")
            ?: firstText(root, "title")
            ?: fallbackTitle
        val content = firstText(notification, "content", "body")
            ?: firstText(root, "content", "body", "message")
            ?: "收到一条云端消息，点按打开应用"
        return Display(title.take(200), content.take(2_000))
    }

    private fun firstText(source: JSONObject?, vararg keys: String): String? {
        if (source == null) return null
        for (key in keys) {
            val value = source.optString(key, "").trim()
            if (value.isNotEmpty()) return value
        }
        return null
    }

    private fun validClientId(value: String): Boolean =
        value.length in 1..255 && value.matches(Regex("[a-zA-Z0-9_-]+")) &&
            !value.equals("null", ignoreCase = true) && !value.equals("undefined", ignoreCase = true)

    private fun readBound(context: Context, clientId: String, uid: Long): Boolean {
        if (clientId.isBlank() || uid <= 0L) return false
        val prefs = preferences(context)
        return prefs.getString(KEY_BOUND_CLIENT_ID, "") == clientId && prefs.getLong(KEY_BOUND_UID, 0L) == uid
    }

    private const val TAG = "GetuiPush"
}
