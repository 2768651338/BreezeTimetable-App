package com.yunshu.time.ui.login

import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.yunshu.time.data.datastore.AppThemeMode
import com.yunshu.time.data.datastore.SettingsStore
import com.yunshu.time.data.repo.CloudRepository
import com.yunshu.time.data.remote.AuthStore
import com.yunshu.time.ui.components.GlassButton
import com.yunshu.time.ui.theme.LocalGlassDark
import com.yunshu.time.ui.theme.PageBackground
import com.yunshu.time.ui.theme.YunshuTimeTheme
import dagger.hilt.android.AndroidEntryPoint
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import retrofit2.HttpException
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import javax.inject.Inject

@AndroidEntryPoint
class CampusLoginActivity : ComponentActivity() {
    @Inject lateinit var settings: SettingsStore
    private val vm: CampusLoginViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (intent.action == Intent.ACTION_VIEW) vm.receive(intent.data)
        else if (intent.action == ACTION_START || intent.action == ACTION_BIND) begin()
        else vm.fail("请从登录页重新发起授权")
        setContent {
            val theme by settings.themeMode.collectAsStateWithLifecycle(initialValue = AppThemeMode.SYSTEM)
            val preferences by settings.settings.collectAsStateWithLifecycle(initialValue = null)
            val state by vm.ui.collectAsStateWithLifecycle()
            YunshuTimeTheme(themeMode = theme, performanceMode = preferences?.performanceMode ?: true) {
                LaunchedEffect(state.requestId) {
                    val id = state.requestId
                    if (id != null && vm.takeLaunch(id)) {
                        val uri = Uri.Builder().scheme("yunshucampus").authority("authorize").path("/login")
                            .appendQueryParameter("request_id", id).build()
                        try { startActivity(Intent(Intent.ACTION_VIEW, uri).setPackage(CAMPUS_PACKAGE)) }
                        catch (_: android.content.ActivityNotFoundException) { vm.fail("无法打开云枢校园，请安装或更新后重试") }
                        catch (_: SecurityException) { vm.fail("系统未允许打开云枢校园，请重试") }
                    }
                }
                LaunchedEffect(state.success) {
                    if (state.success) { setResult(RESULT_OK); finish() }
                }
                PageBackground(Modifier.fillMaxSize()) {
                    Column(
                        Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState()).padding(28.dp),
                        verticalArrangement = Arrangement.spacedBy(20.dp)
                    ) {
                        val dark = LocalGlassDark.current
                        Text(if (vm.isBinding) "绑定云枢校园账号" else "云枢校园授权登录", style = MaterialTheme.typography.headlineSmall,
                            fontWeight = FontWeight(if (dark) 460 else 500))
                        Text(state.message, color = MaterialTheme.colorScheme.onSurfaceVariant,
                            fontWeight = FontWeight(if (dark) 360 else 400))
                        if (state.busy) CircularProgressIndicator()
                        if (!state.busy) GlassButton(onClick = { begin(retry = true) }, modifier = Modifier.fillMaxWidth()) {
                            Text(if (vm.isBinding && state.requestId == null) "确认绑定并前往云枢校园" else "重新发起授权")
                        }
                        GlassButton(onClick = { setResult(RESULT_CANCELED); finish() }, modifier = Modifier.fillMaxWidth()) {
                            Text(if (vm.isBinding) "返回账号设置" else "返回登录页")
                        }
                    }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (intent.action == Intent.ACTION_VIEW) vm.receive(intent.data)
    }

    private fun begin(retry: Boolean = false) {
        try { packageManager.getPackageInfo(CAMPUS_PACKAGE, 0) }
        catch (_: PackageManager.NameNotFoundException) {
            vm.fail("请先安装云枢校园 App，再使用授权登录。也可以返回使用账号密码登录。")
            return
        }
        val binding = intent.action == ACTION_BIND || vm.isBinding
        if (binding && !retry) vm.prepareBinding() else vm.start(retry, binding)
    }

    companion object {
        const val ACTION_START = "com.yunshu.timetable.START_CAMPUS_LOGIN"
        const val ACTION_BIND = "com.yunshu.timetable.BIND_CAMPUS_ACCOUNT"
        const val CAMPUS_PACKAGE = "com.bit.yunshucampus"
    }
}

data class CampusLoginUi(
    val message: String = "正在准备授权…",
    val busy: Boolean = true,
    val requestId: String? = null,
    val success: Boolean = false
)

@HiltViewModel
class CampusLoginViewModel @Inject constructor(
    private val repository: CloudRepository,
    private val authStore: AuthStore,
    private val saved: SavedStateHandle
) : ViewModel() {
    private val mutableUi = MutableStateFlow(CampusLoginUi(
        message = if (saved.get<String>("state") != null) WAITING else "正在准备授权…",
        busy = false,
        requestId = saved["requestId"]
    ))
    val ui = mutableUi.asStateFlow()
    val isBinding: Boolean get() = saved.get<Boolean>("binding") == true

    fun prepareBinding() {
        if (mutableUi.value.busy || mutableUi.value.success || saved.get<String>("state") != null) return
        saved["binding"] = true
        mutableUi.value = CampusLoginUi("正在确认当前晚风课表账号…")
        viewModelScope.launch {
            val session = authStore.snapshot()
            if (!session.isLoggedIn) { fail("请先登录晚风课表账号，再绑定云枢校园"); return@launch }
            saved["confirmedSession"] = challenge(session.token)
            mutableUi.value = CampusLoginUi("将云枢校园账号绑定到晚风课表账号「${session.userName}」（UID ${session.uid}）。绑定后可授权登录此账号，原有课表保留。请确认后继续。", busy = false)
        }
    }

    fun start(retry: Boolean, binding: Boolean = false) {
        if (mutableUi.value.busy || mutableUi.value.success) return
        if (!retry && saved.get<String>("state") != null) return
        val verifier = random()
        saved["binding"] = binding
        saved["verifier"] = verifier; saved["state"] = random()
        saved["deadline"] = System.currentTimeMillis() + 300_000L
        saved["dispatched"] = false; saved["requestId"] = null
        mutableUi.value = CampusLoginUi()
        viewModelScope.launch {
            val session = authStore.snapshot()
            if (binding && !session.isLoggedIn) { fail("请先登录晚风课表账号，再绑定云枢校园"); return@launch }
            if (binding && saved.get<String>("confirmedSession") != challenge(session.token)) {
                fail("当前账号已变化，请返回账号设置重新确认绑定"); return@launch
            }
            saved["sessionFingerprint"] = challenge(session.token)
            repository.requestCampusAuthorization(challenge(verifier), checkNotNull(saved.get<String>("state")), binding)
                .onSuccess { id ->
                    saved["requestId"] = id
                    mutableUi.value = CampusLoginUi(WAITING, busy = false, requestId = id)
                }
                .onFailure { error ->
                    fail(if (error is HttpException && error.code() == 404) "当前授权服务尚未开放，请使用账号密码登录"
                        else error.message ?: "无法发起授权，请稍后重试")
                }
        }
    }

    fun takeLaunch(id: String): Boolean {
        if (saved.get<String>("requestId") != id || saved.get<Boolean>("dispatched") == true) return false
        saved["dispatched"] = true
        return true
    }

    fun receive(uri: Uri?) {
        if (mutableUi.value.busy || mutableUi.value.success) return
        val expected = saved.get<String>("state")
        val verifier = saved.get<String>("verifier")
        val correctRoute = uri != null && uri.isHierarchical && uri.toString().length <= 1024 &&
            uri.scheme == "com.yunshu.timetable" && uri.host == "oauth" && uri.path == "/callback" &&
            uri.port == -1 && uri.userInfo == null && uri.fragment == null
        if (!correctRoute) { mutableUi.value = mutableUi.value.copy(message = "授权回调无效，请重新发起"); return }
        val callback = checkNotNull(uri)
        val parameters = callback.queryParameterNames
        val validParameters = parameters == setOf("state", "code") || parameters == setOf("state", "error")
        if (!validParameters || parameters.any { callback.getQueryParameters(it).size != 1 } ||
            expected == null || verifier == null || System.currentTimeMillis() > (saved.get<Long>("deadline") ?: 0L) ||
            !MessageDigest.isEqual(expected.toByteArray(), callback.getQueryParameter("state").orEmpty().toByteArray())) {
            // A foreign/replayed callback cannot consume a genuine pending request.
            mutableUi.value = mutableUi.value.copy(message = "授权回调无效或已过期，请返回校园 App 完成授权，或重新发起", busy = false)
            return
        }
        val code = callback.getQueryParameter("code")
        val denied = callback.getQueryParameter("error")
        if (denied != null) { fail(if (denied == "access_denied") "你已取消授权，可以使用账号密码登录" else "授权未完成，请重试"); return }
        if (code == null || !code.matches(Regex("[A-Za-z0-9_-]{43}"))) { fail("授权凭证无效，请重新授权"); return }
        val requestId = saved.get<String>("requestId") ?: run { fail("授权申请已失效，请重新发起"); return }
        val binding = isBinding
        val fingerprint = saved.get<String>("sessionFingerprint")
        clearPending()
        mutableUi.value = CampusLoginUi("正在确认登录…")
        viewModelScope.launch {
            if (fingerprint == null || fingerprint != challenge(authStore.snapshot().token)) {
                fail("当前登录账号已变化，请重新发起授权"); return@launch
            }
            val result = if (binding) repository.bindCampusAuthorization(code, verifier, requestId)
                else repository.loginWithCampusAuthorization(code, verifier, requestId)
            result.onSuccess { mutableUi.value = CampusLoginUi(if (binding) "绑定成功" else "登录成功", busy = false, success = true) }
                .onFailure { fail(it.message ?: "登录确认失败，请重新授权") }
        }
    }

    fun fail(message: String) { clearPending(); mutableUi.value = CampusLoginUi(message, busy = false) }
    private fun clearPending() {
        listOf("verifier", "state", "deadline", "requestId", "dispatched", "sessionFingerprint").forEach { saved.remove<Any>(it) }
    }
    private fun random(): String = ByteArray(32).also { SecureRandom().nextBytes(it) }
        .let { Base64.getUrlEncoder().withoutPadding().encodeToString(it) }
    private fun challenge(value: String): String = Base64.getUrlEncoder().withoutPadding()
        .encodeToString(MessageDigest.getInstance("SHA-256").digest(value.toByteArray(Charsets.US_ASCII)))
    companion object {
        private const val WAITING = "请在云枢校园确认账号并授权。返回后将自动完成登录；如未出现授权页，请更新云枢校园后重试。"
    }
}
