package com.yunshu.time.ui.login

import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import com.yunshu.time.ui.components.GlassButton as Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import com.yunshu.time.ui.components.GlassTextField as OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.DisposableEffect
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import com.yunshu.time.ui.components.LocalAppConfig
import com.yunshu.time.ui.components.AppLogo
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.yunshu.time.data.remote.AuthStore
import com.yunshu.time.data.repo.CloudRepository
import com.yunshu.time.ui.theme.AppShapes
import com.yunshu.time.ui.theme.PageBackground
import com.yunshu.time.ui.theme.liquidGlass
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class LoginViewModel @Inject constructor(
    private val cloudRepo: CloudRepository,
    private val authStore: AuthStore
) : ViewModel() {

    val name = MutableStateFlow("")
    val password = MutableStateFlow("")
    val agree = MutableStateFlow(false)
    val loading = MutableStateFlow(false)
    val error = MutableStateFlow("")
    val phone = MutableStateFlow("")
    val smsCode = MutableStateFlow("")
    val sendingSms = MutableStateFlow(false)
    val smsRetryAt = MutableStateFlow(0L)
    val smsNotice = MutableStateFlow("")
    val auth = authStore.authState

    fun prepareCampusLogin(): Boolean {
        if (loading.value || sendingSms.value) return false
        if (!agree.value) {
            error.value = "请先阅读并同意用户协议和隐私政策"
            return false
        }
        error.value = ""
        return true
    }

    fun login() {
        if (loading.value || sendingSms.value) return
        val submittedName = name.value.trim()
        val submittedPassword = password.value
        if (submittedName.isBlank() || submittedPassword.isEmpty()) {
            error.value = "请输入用户名和密码"
            return
        }
        if (!agree.value) {
            error.value = "请先阅读并同意用户协议和隐私政策"
            return
        }
        if (!loading.compareAndSet(false, true)) return
        error.value = ""
        viewModelScope.launch {
            try {
                cloudRepo.login(submittedName, submittedPassword)
                    .onFailure { error.value = it.message ?: "登录失败，请稍后重试" }
            } finally {
                loading.value = false
            }
        }
    }

    fun sendSms() {
        if (!prepareCampusLogin() || sendingSms.value) return
        if (smsRetryAt.value > android.os.SystemClock.elapsedRealtime()) return
        val submittedPhone = phone.value
        if (!sendingSms.compareAndSet(false, true)) return
        smsNotice.value = ""
        viewModelScope.launch {
            try {
                cloudRepo.sendSmsCode(submittedPhone)
                    .onSuccess {
                        smsRetryAt.value = android.os.SystemClock.elapsedRealtime() + 60_000L
                        smsNotice.value = "验证码已发送，请留意短信"
                    }
                    .onFailure { error.value = it.message ?: "验证码发送失败，请稍后重试" }
            } finally {
                sendingSms.value = false
            }
        }
    }

    fun loginWithSms() {
        if (!prepareCampusLogin()) return
        val submittedPhone = phone.value
        val submittedCode = smsCode.value.trim()
        if (!loading.compareAndSet(false, true)) return
        viewModelScope.launch {
            try {
                cloudRepo.loginWithSms(submittedPhone, submittedCode)
                    .onFailure { error.value = it.message ?: "登录失败，请稍后重试" }
            } finally {
                loading.value = false
            }
        }
    }
}

@Composable
fun LoginScreen(
    onBack: () -> Unit,
    vm: LoginViewModel = hiltViewModel()
) {
    val name by vm.name.collectAsState()
    val password by vm.password.collectAsState()
    val agree by vm.agree.collectAsState()
    val loading by vm.loading.collectAsState()
    val error by vm.error.collectAsState()
    val sendingSms by vm.sendingSms.collectAsState()
    var smsMode by rememberSaveable { mutableStateOf(false) }
    val context = LocalContext.current
    val auth by vm.auth.collectAsStateWithLifecycle(initialValue = null)
    val lifecycleOwner = LocalLifecycleOwner.current
    var openingCampus by rememberSaveable { mutableStateOf(false) }
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) openingCampus = false
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    androidx.compose.runtime.LaunchedEffect(auth?.isLoggedIn) {
        if (auth?.isLoggedIn == true) {
            android.widget.Toast.makeText(context, "登录成功", android.widget.Toast.LENGTH_SHORT).show()
            onBack()
        }
    }

    PageBackground(modifier = Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .verticalScroll(rememberScrollState())
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "返回", tint = MaterialTheme.colorScheme.onSurface)
                }
            }
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 28.dp)
                    .padding(top = 24.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                AppLogo(Modifier.size(72.dp))
                Text(LocalAppConfig.current.name, fontSize = 22.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface, modifier = Modifier.padding(top = 14.dp))
                Text("登录后可同步课表、口令分享与教务导入", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 4.dp))
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp, vertical = 28.dp)
                    .liquidGlass(tint = MaterialTheme.colorScheme.surface.copy(alpha = 0.50f))
                    .padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                if (smsMode) SmsLoginInputs(vm, busy = loading || openingCampus)
                else {
                OutlinedTextField(
                    value = name,
                    onValueChange = { vm.name.value = it },
                    label = { Text("晚风课表用户名") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = password,
                    onValueChange = { vm.password.value = it },
                    label = { Text("密码") },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    modifier = Modifier.fillMaxWidth()
                )
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = agree, onCheckedChange = { vm.agree.value = it })
                    Text("我已阅读并同意用户协议与隐私政策", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if (error.isNotBlank()) {
                    Text(error, fontSize = 12.sp, color = MaterialTheme.colorScheme.error)
                }
                Button(
                    onClick = { if (smsMode) vm.loginWithSms() else vm.login() },
                    enabled = !loading && !openingCampus && !sendingSms,
                    modifier = Modifier.fillMaxWidth().height(46.dp),
                    shape = AppShapes.pill
                ) {
                    if (loading) {
                        CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp, color = MaterialTheme.colorScheme.onPrimary)
                    } else {
                        Text("登 录", fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
                TextButton(onClick = {
                    smsMode = !smsMode
                    vm.error.value = ""
                }, enabled = !loading && !openingCampus && !sendingSms) {
                    Text(if (smsMode) "使用账号密码登录" else "使用短信验证码登录")
                }
                if (com.yunshu.time.BuildConfig.UNI_VERIFY_CONFIGURED) Button(
                    onClick = {
                        if (!openingCampus && vm.prepareCampusLogin()) {
                            openingCampus = true
                            try { context.startActivity(Intent(context, UniVerifyActivity::class.java)) }
                            catch (_: Exception) { openingCampus = false; vm.error.value = "无法打开一键登录，请使用其他方式" }
                        }
                    }, enabled = !loading && !openingCampus && !sendingSms,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
                ) { Text("本机号码一键登录") }
                if (com.yunshu.time.data.remote.AppEnvironment.CAMPUS_AUTH_SUPPORTED) Button(
                    onClick = {
                        if (!openingCampus && vm.prepareCampusLogin()) {
                            openingCampus = true
                            try {
                                context.startActivity(Intent(context, CampusLoginActivity::class.java).setAction(CampusLoginActivity.ACTION_START))
                            } catch (_: android.content.ActivityNotFoundException) {
                                openingCampus = false
                                vm.error.value = "无法打开授权页面，请稍后重试"
                            } catch (_: SecurityException) {
                                openingCampus = false
                                vm.error.value = "系统未允许打开授权页面，请重试"
                            }
                        }
                    },
                    enabled = !loading && !openingCampus && !sendingSms,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                    shape = AppShapes.pill
                ) {
                    Text("使用云枢校园 App 授权登录", fontSize = 14.sp,
                        fontWeight = FontWeight(if (com.yunshu.time.ui.theme.LocalGlassDark.current) 460 else 500))
                }
                Text("首次云枢校园授权将创建晚风课表账号；已绑定则登录原账号。已有晚风账号请先登录，再到云同步与备份中绑定。", fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}
