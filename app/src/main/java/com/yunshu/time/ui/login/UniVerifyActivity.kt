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

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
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
        login = button("本机号码一键登录").apply { isEnabled = false }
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
                .callBack(callback(id) {
                    manager.ePreLogin(8_000, callback(id) { bindAuthorizationPage(id) })
                }).build())
        } catch (_: Exception) {
            fail("一键登录初始化失败，请返回使用其他登录方式")
        } catch (_: LinkageError) {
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
                runOnUiThread { status.text = message.take(200); login.isEnabled = true }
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

    private fun fail(message: String) {
        generation++
        watchdog?.cancel()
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
}
