package com.yunshu.time.ui.login

import android.content.Intent
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import coil.compose.AsyncImage
import com.yunshu.time.R
import com.yunshu.time.data.remote.AppEnvironment
import com.yunshu.time.data.remote.AuthStore
import com.yunshu.time.data.repo.CloudRepository
import com.yunshu.time.ui.components.GlassBottomSheet
import com.yunshu.time.ui.components.GlassButton
import com.yunshu.time.ui.components.GlassOutlinedButton
import com.yunshu.time.ui.components.GlassTextField
import com.yunshu.time.ui.components.LocalAppConfig
import com.yunshu.time.ui.theme.AppIcons
import com.yunshu.time.ui.theme.AppShapes
import com.yunshu.time.ui.theme.LocalGlassDark
import com.yunshu.time.ui.theme.PageBackground
import com.yunshu.time.ui.theme.glassSelectionTint
import com.yunshu.time.ui.theme.liquidGlass
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

// 底部圆形入口的三个徽章统一按「整圆成品图」呈现，与云枢校园入口（真 App 图标整圆裁切）同级：
// 不再是「纯色圆底 + 白色线框图标」那种两层拼贴，而是自带渐变底、内沿光圈、顶部高光与实心主体
// 图形的圆徽。短信、更多两枚由 4 倍超采样绘制后下采样为 288px，放在 drawable-nodpi 免二次缩放。

/** 品牌主图的亮蓝，作为登录页品牌块强调色（玻璃质感不变，仅换色相）。 */
private val BrandBlue = Color(0xFF0A72F0)
private val BrandBlueDeep = Color(0xFF0559C8)

/** 协议未勾选时的提示文案；勾选后要能原样清掉，所以抽成常量。 */
private const val CONSENT_ERROR = "请先阅读并同意用户协议和隐私政策"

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
    // 邮箱验证码登录：与短信分开一套状态，两条链路的重发间隔与提示互不干扰。
    val email = MutableStateFlow("")
    val emailCode = MutableStateFlow("")
    val sendingEmail = MutableStateFlow(false)
    val emailRetryAt = MutableStateFlow(0L)
    val emailNotice = MutableStateFlow("")
    val auth = authStore.authState

    fun prepareCampusLogin(): Boolean {
        if (loading.value || sendingSms.value || sendingEmail.value) return false
        if (!agree.value) {
            error.value = CONSENT_ERROR
            return false
        }
        error.value = ""
        return true
    }

    fun login() {
        if (loading.value || sendingSms.value || sendingEmail.value) return
        val submittedName = name.value.trim()
        val submittedPassword = password.value
        if (submittedName.isBlank() || submittedPassword.isEmpty()) {
            error.value = "请输入用户名和密码"
            return
        }
        if (!agree.value) {
            error.value = CONSENT_ERROR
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

    // 重发间隔由后台下发（默认 60 秒），调用方把当前配置传进来，改配置不用发版。
    fun sendSms(resendMillis: Long = 60_000L) {
        if (!prepareCampusLogin() || sendingSms.value) return
        if (smsRetryAt.value > android.os.SystemClock.elapsedRealtime()) return
        val submittedPhone = phone.value
        if (!sendingSms.compareAndSet(false, true)) return
        smsNotice.value = ""
        viewModelScope.launch {
            try {
                cloudRepo.sendSmsCode(submittedPhone)
                    .onSuccess {
                        smsRetryAt.value = android.os.SystemClock.elapsedRealtime() + resendMillis.coerceIn(10_000L, 600_000L)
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

    /**
     * 发送邮箱登录验证码。
     *
     * 邮箱未注册时服务端会在验证通过后直接建号，所以这里不区分「注册」与「登录」，
     * 文案统一说「登录或注册」，避免用户以为必须先注册。
     */
    fun sendEmailLogin(resendMillis: Long = 60_000L) {
        if (!prepareCampusLogin() || sendingEmail.value) return
        if (emailRetryAt.value > android.os.SystemClock.elapsedRealtime()) return
        val submittedEmail = email.value
        if (!sendingEmail.compareAndSet(false, true)) return
        emailNotice.value = ""
        viewModelScope.launch {
            try {
                cloudRepo.sendLoginEmailCode(submittedEmail)
                    .onSuccess { serverSeconds ->
                        emailRetryAt.value = android.os.SystemClock.elapsedRealtime() +
                            (serverSeconds * 1_000L).coerceIn(10_000L, 600_000L)
                        emailNotice.value = "验证码已发送，请查收邮件"
                    }
                    .onFailure { error.value = it.message ?: "验证码发送失败，请稍后重试" }
            } finally {
                sendingEmail.value = false
            }
        }
    }

    fun loginWithEmail() {
        if (!prepareCampusLogin()) return
        val submittedEmail = email.value
        val submittedCode = emailCode.value.trim()
        if (!loading.compareAndSet(false, true)) return
        viewModelScope.launch {
            try {
                cloudRepo.loginWithEmailCode(submittedEmail, submittedCode)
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
    val sendingEmail by vm.sendingEmail.collectAsState()
    // 默认使用短信验证码登录：未注册的手机号验证通过后由服务端自动注册。
    // 后台关掉短信通道时默认落到账号密码登录，避免一进来就是不可用的表单。
    // 短信和邮箱都不可用时，「更多」里也不会留下点不动的入口。
    val integrations = LocalAppConfig.current.integrations
    val smsConfigured = integrations.sms || !integrations.managed
    // 邮箱兜底：邮件通道配好就开放，没配就走编译期能力位，两者都没有则整条链路隐藏。
    val emailConfigured = integrations.mail || (!integrations.managed && com.yunshu.time.BuildConfig.MAIL_CONFIGURED)
    // 默认优先短信（未注册手机号验证后自动建号，路径最短）；
    // 短信不可用时落到邮箱，两者都没配才退回账号密码。
    var mode by rememberSaveable {
        mutableStateOf(
            when {
                smsConfigured -> LoginMode.SMS
                emailConfigured -> LoginMode.EMAIL
                else -> LoginMode.ACCOUNT
            }
        )
    }
    var moreOpen by rememberSaveable { mutableStateOf(false) }
    val context = LocalContext.current
    val auth by vm.auth.collectAsStateWithLifecycle(initialValue = null)
    val lifecycleOwner = LocalLifecycleOwner.current
    var openingCampus by rememberSaveable { mutableStateOf(false) }
    val dark = LocalGlassDark.current
    val busy = loading || openingCampus || sendingSms || sendingEmail
    val weight = FontWeight(if (dark) 440 else 500)

    // 短信通道被后台关掉、但用户之前停在短信页时，退回到下一个可用方式，
    // 否则会停在发送按钮永远灰着的表单上。
    LaunchedEffect(smsConfigured, emailConfigured) {
        if (mode == LoginMode.SMS && !smsConfigured) {
            mode = if (emailConfigured) LoginMode.EMAIL else LoginMode.ACCOUNT
        }
        if (mode == LoginMode.EMAIL && !emailConfigured) {
            mode = if (smsConfigured) LoginMode.SMS else LoginMode.ACCOUNT
        }
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) openingCampus = false
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    LaunchedEffect(auth?.isLoggedIn) {
        if (auth?.isLoggedIn == true) {
            android.widget.Toast.makeText(context, "登录成功", android.widget.Toast.LENGTH_SHORT).show()
            onBack()
        }
    }

    // 一键登录：后台「集成配置」下发的能力位优先；老服务端不返回 integrations 时沿用编译期配置。
    // 两种情况都不会留下点不动的按钮，配置缺失时入口直接不显示。
    val oneTapConfigured = integrations.uniVerify || (!integrations.managed && com.yunshu.time.BuildConfig.UNI_VERIFY_CONFIGURED)
    val campusConfigured = integrations.campus || (!integrations.managed && AppEnvironment.CAMPUS_AUTH_SUPPORTED)
    val openOneTap: () -> Unit = {
        if (!busy && vm.prepareCampusLogin()) {
            openingCampus = true
            try {
                context.startActivity(Intent(context, UniVerifyActivity::class.java))
            } catch (_: Exception) {
                openingCampus = false
                vm.error.value = "无法打开一键登录，请使用其他方式"
            }
        }
    }
    val openCampusLogin: () -> Unit = {
        if (!busy && vm.prepareCampusLogin()) {
            openingCampus = true
            try {
                context.startActivity(
                    Intent(context, CampusLoginActivity::class.java).setAction(CampusLoginActivity.ACTION_START)
                )
            } catch (_: android.content.ActivityNotFoundException) {
                openingCampus = false
                vm.error.value = "无法打开授权页面，请稍后重试"
            } catch (_: SecurityException) {
                openingCampus = false
                vm.error.value = "系统未允许打开授权页面，请重试"
            }
        }
    }

    PageBackground(modifier = Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(bottom = 48.dp)
        ) {
            Row(Modifier.fillMaxWidth()) {
                IconButton(onClick = onBack) {
                    Icon(
                        AppIcons.arrowBack,
                        contentDescription = "返回",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.75f)
                    )
                }
            }
            Column(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Spacer(Modifier.height(10.dp))
                BrandTile()
                Spacer(Modifier.height(24.dp))
                AccountCard(
                    vm = vm,
                    mode = mode,
                    onModeChange = { mode = it },
                    smsEnabled = smsConfigured,
                    emailEnabled = emailConfigured,
                    name = name,
                    password = password,
                    agree = agree,
                    error = error,
                    loading = loading,
                    busy = busy,
                    weight = weight
                )
                // 次入口：本机号码一键登录，位于登录按钮下方。未配置一键登录能力时不显示，
                // 此时默认的验证码登录表单本身就是可用入口，不会留下点不动的按钮。
                if (oneTapConfigured) {
                    Spacer(Modifier.height(12.dp))
                    GlassOutlinedButton(
                        onClick = openOneTap,
                        enabled = !busy,
                        modifier = Modifier.fillMaxWidth().height(50.dp),
                        shape = AppShapes.pill
                    ) {
                        Text(
                            "本机号码一键登录",
                            fontSize = 15.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
                Spacer(Modifier.height(34.dp))
                Text(
                    "其他登录方式",
                    fontSize = 12.sp,
                    fontWeight = weight,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.85f)
                )
                Spacer(Modifier.height(18.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    RoundEntry(
                        onClick = { vm.error.value = ""; mode = LoginMode.SMS },
                        iconRes = R.drawable.login_entry_sms,
                        label = "短信",
                        enabled = !busy && smsConfigured
                    )
                    RoundEntry(
                        onClick = openCampusLogin,
                        iconRes = R.drawable.yunshu_campus_logo,
                        label = "云枢校园",
                        enabled = !busy && campusConfigured
                    )
                    RoundEntry(
                        onClick = { moreOpen = true },
                        iconRes = R.drawable.login_entry_more,
                        label = "更多",
                        enabled = true
                    )
                }
                Spacer(Modifier.height(6.dp))
            }
        }
    }

    if (moreOpen) {
        GlassBottomSheet(onDismissRequest = { moreOpen = false }) {
            Column(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 22.dp, vertical = 18.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    "更多登录方式",
                    fontSize = 16.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface
                )
                if (smsConfigured) SheetRow(
                    title = if (mode == LoginMode.SMS) "账号密码登录" else "短信验证码登录",
                    subtitle = "切换当前账号登录方式",
                    onClick = {
                        mode = if (mode == LoginMode.SMS) LoginMode.ACCOUNT else LoginMode.SMS
                        vm.error.value = ""
                        moreOpen = false
                    }
                )
                if (emailConfigured) SheetRow(
                    title = if (mode == LoginMode.EMAIL) "账号密码登录" else "邮箱验证码登录",
                    subtitle = if (mode == LoginMode.EMAIL) {
                        "切换当前账号登录方式"
                    } else {
                        "手机号收不到短信时用它兜底；邮箱未注册会在验证后自动建号"
                    },
                    onClick = {
                        mode = if (mode == LoginMode.EMAIL) LoginMode.ACCOUNT else LoginMode.EMAIL
                        vm.error.value = ""
                        moreOpen = false
                    }
                )
                if (oneTapConfigured) {
                    SheetRow(title = "本机号码一键登录", subtitle = "使用本机号码快速校验", onClick = {
                        moreOpen = false
                        openOneTap()
                    })
                }
                if (campusConfigured) {
                    SheetRow(
                        title = "云枢校园 App 授权登录",
                        subtitle = "首次授权将创建晚风课表账号；已绑定则登录原账号。已有晚风账号请先登录，再到云同步与备份中绑定。",
                        onClick = {
                            moreOpen = false
                            openCampusLogin()
                        }
                    )
                }
                LegalConsentHint(
                    fontSize = 11.sp,
                    weight = weight,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 6.dp)
                )
            }
        }
    }
}

/** 蓝色玻璃方块 + 品牌图形，对应参考图顶部的圆角主图。 */
@Composable
private fun BrandTile() {
    val logo = LocalAppConfig.current.logo.ifBlank { null }
    Box(
        modifier = Modifier
            .size(96.dp)
            .background(
                brush = Brush.linearGradient(listOf(BrandBlue, BrandBlueDeep)),
                shape = AppShapes.card
            )
            .clip(AppShapes.card),
        contentAlignment = Alignment.Center
    ) {
        AsyncImage(
            model = logo,
            contentDescription = null,
            placeholder = painterResource(R.drawable.nightbreeze_logo),
            fallback = painterResource(R.drawable.nightbreeze_logo),
            error = painterResource(R.drawable.nightbreeze_logo),
            contentScale = ContentScale.Fit,
            modifier = Modifier.fillMaxSize().padding(14.dp)
        )
    }
}

/**
 * 登录方式。用枚举而不是布尔：短信、邮箱、账号密码是三条并列链路，
 * 布尔只能表达「是不是短信」，加第三种方式时会退化成互相覆盖的 if 嵌套。
 */
private enum class LoginMode { ACCOUNT, SMS, EMAIL }

/** 账号密码 / 短信验证码 / 邮箱验证码表单卡片。 */
@Composable
private fun AccountCard(
    vm: LoginViewModel,
    mode: LoginMode,
    onModeChange: (LoginMode) -> Unit,
    smsEnabled: Boolean,
    emailEnabled: Boolean,
    name: String,
    password: String,
    agree: Boolean,
    error: String,
    loading: Boolean,
    busy: Boolean,
    weight: FontWeight
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .liquidGlass(tint = MaterialTheme.colorScheme.surface.copy(alpha = 0.55f))
            .padding(horizontal = 18.dp, vertical = 18.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                when (mode) {
                    LoginMode.SMS -> "短信验证码登录"
                    LoginMode.EMAIL -> "邮箱验证码登录"
                    LoginMode.ACCOUNT -> "账号密码登录"
                },
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f)
            )
            // 短信通道被后台关掉时，这里没有可切换的目标，直接隐藏切换入口。
            if (smsEnabled) TextButton(
                onClick = {
                    onModeChange(if (mode == LoginMode.SMS) LoginMode.ACCOUNT else LoginMode.SMS)
                    vm.error.value = ""
                },
                enabled = !busy
            ) {
                Text(
                    if (mode == LoginMode.SMS) "密码登录" else "短信登录",
                    fontSize = 12.sp,
                    fontWeight = weight
                )
            }
        }
        when (mode) {
            LoginMode.SMS -> SmsLoginInputs(vm, busy = busy)
            LoginMode.EMAIL -> EmailLoginInputs(vm, busy = busy)
            LoginMode.ACCOUNT -> {
                GlassTextField(
                    value = name,
                    onValueChange = { vm.name.value = it },
                    label = { Text("晚风课表用户名") },
                    singleLine = true,
                    enabled = !busy,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                    modifier = Modifier.fillMaxWidth()
                )
                GlassTextField(
                    value = password,
                    onValueChange = { vm.password.value = it },
                    label = { Text("密码") },
                    singleLine = true,
                    enabled = !busy,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { vm.login() }),
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Checkbox(
                checked = agree,
                // 勾上即视为已回应那条红字提示，否则提示会一直挂着，像没生效。
                onCheckedChange = {
                    vm.agree.value = it
                    if (it && vm.error.value == CONSENT_ERROR) vm.error.value = ""
                },
                enabled = !busy
            )
            LegalConsentLabel(
                fontSize = 12.sp,
                weight = weight,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        if (error.isNotBlank()) {
            Text(error, fontSize = 12.sp, color = MaterialTheme.colorScheme.error)
        }
        GlassButton(
            onClick = {
                when (mode) {
                    LoginMode.SMS -> vm.loginWithSms()
                    LoginMode.EMAIL -> vm.loginWithEmail()
                    LoginMode.ACCOUNT -> vm.login()
                }
            },
            enabled = !busy,
            modifier = Modifier.fillMaxWidth().height(50.dp),
            shape = AppShapes.pill,
            // 与课表首页底部 tab 的选中态同色：跟随主题与性能模式自动一致。
            tint = glassSelectionTint()
        ) {
            if (loading) {
                CircularProgressIndicator(
                    modifier = Modifier.size(20.dp),
                    strokeWidth = 2.dp,
                    color = MaterialTheme.colorScheme.onPrimary
                )
            } else {
                Text("登 录", fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
            }
        }
        // 邮箱是兜底通道：短信打开时在卡片底部留一句直达入口，省得进「更多」里找。
        if (emailEnabled && mode != LoginMode.EMAIL) {
            TextButton(
                onClick = { onModeChange(LoginMode.EMAIL); vm.error.value = "" },
                enabled = !busy,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("收不到短信？用邮箱验证码登录", fontSize = 12.sp, fontWeight = weight)
            }
        }
    }
}

/**
 * 底部圆形入口，对应参考图的三个圆形图标。
 *
 * 三个入口现在都是「整圆成品图」（真图标或自绘徽章），所以统一走同一条渲染路径：
 * 圆形裁切 + 铺满，不再有纯色圆底叠线框图标的拼贴分支。
 */
@Composable
private fun RoundEntry(
    label: String,
    onClick: () -> Unit,
    enabled: Boolean,
    iconRes: Int
) {
    Column(
        modifier = Modifier.width(76.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(
            modifier = Modifier
                .size(54.dp)
                .clip(CircleShape)
                .clickable(enabled = enabled, role = Role.Button, onClick = onClick),
            contentAlignment = Alignment.Center
        ) {
            Image(
                painter = painterResource(iconRes),
                contentDescription = label,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize().alpha(if (enabled) 1f else 0.45f)
            )
        }
        Text(
            label,
            fontSize = 11.sp,
            fontWeight = FontWeight(if (LocalGlassDark.current) 380 else 420),
            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = if (enabled) 1f else 0.5f),
            modifier = Modifier.padding(top = 8.dp)
        )
    }
}

@Composable
private fun SheetRow(title: String, subtitle: String, onClick: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(AppShapes.cardSmall)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 4.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(3.dp)
    ) {
        Text(title, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurface)
        Text(subtitle, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
