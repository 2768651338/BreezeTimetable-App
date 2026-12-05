package com.yunshu.time.ui.login

import android.content.res.Configuration
import android.content.res.ColorStateList
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.text.SpannableString
import android.text.Spanned
import android.text.method.LinkMovementMethod
import android.text.style.URLSpan
import android.util.Log
import android.view.Gravity
import android.widget.Button
import android.widget.CheckBox
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.lifecycle.lifecycleScope
import com.g.gysdk.EloginActivityParam
import com.g.gysdk.GYManager
import com.g.gysdk.GYResponse
import com.g.gysdk.GyCallBack
import com.g.gysdk.GyConfig
import com.yunshu.time.BuildConfig
import com.yunshu.time.data.datastore.AppThemeMode
import com.yunshu.time.data.datastore.SettingsStore
import com.yunshu.time.data.repo.CloudRepository
import com.yunshu.time.data.repo.appConfig
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.Job
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.util.concurrent.atomic.AtomicBoolean
import javax.inject.Inject

/** 运营商授权页面：SDK 获取凭据，手机号及最终会话只由业务后台确认。 */
@AndroidEntryPoint
class UniVerifyActivity : ComponentActivity() {
    @Inject lateinit var cloudRepository: CloudRepository
    @Inject lateinit var settingsStore: SettingsStore
    private lateinit var status: TextView
    private lateinit var number: TextView
    private lateinit var slogan: TextView
    private lateinit var privacy: TextView
    private lateinit var consent: CheckBox
    private lateinit var login: Button
    private lateinit var retry: Button
    private var generation = 0
    private var watchdog: Job? = null
    private val exchanging = AtomicBoolean(false)

    /** SDK 判定「当前 Activity 已 resumed」依赖 Application 级生命周期回调，必须早于界面创建注册。 */
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // 一键登录 SDK 用 ActivityLifecycleCallbacks 记录「哪个 Activity 在台上」，
        // 回调注册晚于本页 onResume 时永远收不到 resume 事件，点登录必被判「不得遮挡 activity」。
        // 因此必须在任何挂起操作之前同步预初始化，不依赖 DataStore 读取完成。
        if (BuildConfig.UNI_VERIFY_CONFIGURED) {
            runCatching { GYManager.getInstance().preInit(applicationContext) }
                .onFailure { Log.e(TAG, "preInit failed", it) }
        }
        lifecycleScope.launch {
            val mode = settingsStore.snapshot().themeMode
            val dark = mode == AppThemeMode.DARK || (mode == AppThemeMode.SYSTEM &&
                resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES)
            createPage(dark)
            if (!BuildConfig.UNI_VERIFY_CONFIGURED) fail("一键登录尚未配置，请返回使用其他登录方式")
            else if (isInMultiWindowMode) fail("请退出分屏后使用一键登录，或返回使用其他登录方式")
            else startAuthorization()
        }
    }

    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()

    private fun createPage(dark: Boolean) {
        val foreground = if (dark) 0xFFE6EAF2.toInt() else 0xFF17233B.toInt()
        val primary = if (dark) 0xFF4C7DD8.toInt() else 0xFF3C77BA.toInt()
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(24), dp(36), dp(24), dp(24))
        }
        val scroll = ScrollView(this).apply {
            fitsSystemWindows = true
            setBackgroundColor(if (dark) 0xFF14171D.toInt() else 0xFFF4F8FE.toInt())
            addView(root)
        }
        fun text(value: String, size: Float = 15f): TextView = TextView(this).apply {
            text = value
            textSize = size
            setTextColor(foreground)
            gravity = Gravity.CENTER
            setPadding(0, dp(10), 0, dp(10))
            if (Build.VERSION.SDK_INT >= 28) typeface = Typeface.create(Typeface.DEFAULT, if (dark) 360 else 400, false)
            root.addView(this, LinearLayout.LayoutParams(-1, -2))
        }
        fun button(value: String): Button = Button(this).apply {
            text = value
            isAllCaps = false
            setTextColor(0xFFF8FAFF.toInt())
            background = GradientDrawable().apply { setColor(primary); cornerRadius = dp(24).toFloat() }
            elevation = 0f
            stateListAnimator = null
            if (Build.VERSION.SDK_INT >= 28) typeface = Typeface.create(Typeface.DEFAULT, if (dark) 460 else 500, false)
            root.addView(this, LinearLayout.LayoutParams(-1, -2).apply {
                topMargin = dp(12)
                bottomMargin = dp(8)
                height = dp(52)
            })
        }
        text(appConfig.name, 24f)
        text("本机号码一键登录", 20f)
        number = text("正在准备运营商认证…", 28f).apply {
            typeface = if (Build.VERSION.SDK_INT >= 28) Typeface.create(Typeface.MONOSPACE, if (dark) 360 else 400, false)
                else Typeface.MONOSPACE
            fontFeatureSettings = "tnum"
        }
        slogan = text("")
        // 先让用户看到并勾选协议，再出现登录按钮：勾选与登录之间不能隔着按钮，否则容易误点。
        consent = CheckBox(this).apply {
            text = "我已阅读并同意下方运营商协议"
            setTextColor(foreground)
            buttonTintList = ColorStateList.valueOf(primary)
            if (Build.VERSION.SDK_INT >= 28) typeface = Typeface.create(Typeface.DEFAULT, if (dark) 360 else 400, false)
            isChecked = false
            isEnabled = false
            root.addView(this, LinearLayout.LayoutParams(-1, -2))
        }
        privacy = text("").apply { movementMethod = LinkMovementMethod.getInstance(); setLinkTextColor(primary) }
        login = button("本机号码一键登录").apply { isEnabled = false }
        text("授权后将使用本机号码登录云枢账号；未注册的号码将自动注册。", 13f)
        status = text("正在连接认证服务…", 13f)
        retry = button("重新准备认证").apply { setOnClickListener { startAuthorization() } }
        button("返回使用其他登录方式").setOnClickListener { finish() }
        setContentView(scroll)
    }

    private fun callback(id: Int, success: (GYResponse) -> Unit) = object : GyCallBack {
        override fun onSuccess(response: GYResponse) = runOnUiThread {
            if (!isFinishing && !isDestroyed && generation == id) {
                try { success(response) }
                catch (_: Exception) { fail("认证组件处理失败，请重新准备或使用其他登录方式") }
                catch (_: LinkageError) { fail("当前设备无法加载认证组件，请使用其他登录方式") }
            }
        }
        override fun onFailed(response: GYResponse) = runOnUiThread {
            if (!isFinishing && !isDestroyed && generation == id) {
                val reason = runCatching { JSONObject(response.msg).optString("errorDesc") }.getOrNull()
                fail(reason?.take(200)?.takeIf(String::isNotBlank) ?: "运营商认证失败，请检查 SIM 卡和移动网络")
            }
        }
    }

    private fun startAuthorization() {
        if (exchanging.get()) return
        val id = ++generation
        consent.isChecked = false
        consent.isEnabled = false
        login.isEnabled = false
        retry.isEnabled = false
        status.text = "正在准备运营商认证，请保持 SIM 卡和移动数据可用…"
        watchdog?.cancel()
        watchdog = lifecycleScope.launch {
            delay(40_000L)
            if (generation == id) fail("认证准备超时，请检查网络后重试或使用其他登录方式")
        }
        try {
            val manager = GYManager.getInstance()
            manager.setImeiEnable(applicationContext, false)
            manager.setImsiEnable(applicationContext, false)
            manager.setMacEnable(applicationContext, false)
            manager.setIccidEnable(applicationContext, false)
            manager.setSerialNumberEnable(applicationContext, false)
            manager.preInit(applicationContext)
            manager.init(GyConfig.with(applicationContext).debug(false).eLoginDebug(false)
                .callBack(callback(id) { manager.ePreLogin(8_000, callback(id) { bindAuthorizationPage(id) }) })
                .build())
        } catch (error: Exception) {
            Log.e(TAG, "startAuthorization failed", error)
            fail("一键登录初始化失败，请返回使用其他登录方式")
        } catch (error: LinkageError) {
            Log.e(TAG, "startAuthorization failed", error)
            fail("当前设备无法加载认证组件，请使用其他登录方式")
        }
    }

    private fun bindAuthorizationPage(id: Int) {
        val manager = GYManager.getInstance()
        val prelogin = manager.preLoginResult
        if (prelogin == null || !prelogin.isValid || prelogin.privacyName.isNullOrBlank() ||
            com.yunshu.time.data.model.AppConfig.httpUrl(prelogin.privacyUrl) == null) {
            fail("无法取得有效的运营商协议，请重新准备认证")
            return
        }
        val title = prelogin.privacyName
        privacy.text = SpannableString("我已阅读并同意$title，并同意使用本机号码登录").apply {
            val start = "我已阅读并同意".length
            setSpan(URLSpan(prelogin.privacyUrl), start, start + title.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        watchdog?.cancel()
        status.text = "请阅读运营商协议，确认后勾选并登录"
        consent.isChecked = false
        consent.isEnabled = true
        login.isEnabled = true
        retry.isEnabled = false
        val param = EloginActivityParam().setActivity(this).setNumberTextview(number)
            .setSloganTextview(slogan).setLoginButton(login).setPrivacyCheckbox(consent)
            .setPrivacyTextview(privacy).setUiErrorListener { message ->
                Log.e(TAG, "ui error: $message")
                runOnUiThread { status.text = uiErrorText(message); login.isEnabled = true }
            }.setLoginOnClickListener {
                check(consent.isChecked) { "请先阅读并同意运营商协议" }
                check(!exchanging.get()) { "正在登录，请稍候" }
                status.text = "正在进行运营商认证…"
                login.post { login.isEnabled = false }
            }
        login.post {
            if (!isFinishing && generation == id) manager.eAccountLogin(param, 10_000, callback(id) { response ->
                if (exchanging.compareAndSet(false, true)) lifecycleScope.launch {
                    try {
                        val token = JSONObject(response.msg).getJSONObject("data").getString("token")
                        status.text = "正在确认云枢账号…"
                        cloudRepository.loginWithUniVerify(token, response.gyuid).fold(
                            onSuccess = { finish() },
                            onFailure = { fail(it.message ?: "账号登录失败，请使用其他方式重试") }
                        )
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (_: Exception) {
                        if (!isFinishing) fail("授权响应无效，请重新准备认证")
                    } finally { exchanging.set(false) }
                }
            })
        }
    }

    /** 运营商 SDK 的合规报错对用户没有可操作性，转换成能照做的提示；原文仍写进日志便于回溯。 */
    private fun uiErrorText(message: String): String = when {
        message.contains("不得遮挡 activity") -> "认证组件尚未就绪，请返回上一页重新进入一键登录"
        message.contains("隐私协议未打勾") -> "请先勾选协议再登录"
        message.contains("不得修改必要元素内容") -> "认证界面内容异常，请点「重新准备认证」重试"
        message.contains("不得遮挡必要元素") || message.contains("不得隐藏必要元素") ->
            "认证界面被遮挡，请关闭悬浮窗、录屏或分屏后重试"
        message.contains("必要元素尺寸太小") || message.contains("颜色可见度太低") ->
            "认证界面显示异常，请调整字体或显示大小后重试"
        message.contains("正在登录中") -> "正在进行运营商认证，请稍候"
        else -> message.take(200)
    }

    private fun fail(message: String) {
        generation++
        watchdog?.cancel()
        Log.e(TAG, "unverify failed: $message")
        if (::status.isInitialized) status.text = message
        if (::login.isInitialized) login.isEnabled = false
        if (::retry.isInitialized) retry.isEnabled = BuildConfig.UNI_VERIFY_CONFIGURED
    }

    override fun onDestroy() {
        generation++
        watchdog?.cancel()
        runCatching { GYManager.getInstance().releaseNetwork() }
        super.onDestroy()
    }

    private companion object {
        const val TAG = "UniVerify"
    }
}
