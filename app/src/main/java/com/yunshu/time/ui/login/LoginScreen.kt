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
import com.yunshu.time.ui.theme.GlassColors
import com.yunshu.time.ui.theme.LocalGlassDark
import com.yunshu.time.ui.theme.PageBackground
import com.yunshu.time.ui.theme.glassSelectionTint
import com.yunshu.time.ui.theme.liquidGlass
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

// 底部圆形入口配色：青（短信）、蓝（更多）。云枢校园入口直接使用该 App 的图标，不再上色。
private val EntrySms = Color(0xFF54CCE4)

/** 品牌主图的亮蓝，作为登录页品牌块强调色（玻璃质感不变，仅换色相）。 */
private val BrandBlue = Color(0xFF0A72F0)
private val BrandBlueDeep = Color(0xFF0559C8)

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
    // 默认使用短信验证码登录：未注册的手机号验证通过后由服务端自动注册。
    var smsMode by rememberSaveable { mutableStateOf(true) }
    var moreOpen by rememberSaveable { mutableStateOf(false) }
    val context = LocalContext.current
    val auth by vm.auth.collectAsStateWithLifecycle(initialValue = null)
    val lifecycleOwner = LocalLifecycleOwner.current
    var openingCampus by rememberSaveable { mutableStateOf(false) }
    val dark = LocalGlassDark.current
    val busy = loading || openingCampus || sendingSms
    val weight = FontWeight(if (dark) 440 else 500)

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

    // 一键登录：配置缺失时入口自动回落到短信登录，不会留下点不动的按钮。
    val oneTapConfigured = com.yunshu.time.BuildConfig.UNI_VERIFY_CONFIGURED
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
                    smsMode = smsMode,
                    onSmsModeChange = { smsMode = it },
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
                        color = EntrySms,
                        onClick = { vm.error.value = ""; smsMode = true },
                        icon = AppIcons.mail,
                        label = "短信",
                        enabled = !busy
                    )
                    RoundEntry(
                        color = GlassColors.primary,
                        onClick = openCampusLogin,
                        iconRes = R.drawable.yunshu_campus_logo,
                        label = "云枢校园",
                        enabled = !busy && AppEnvironment.CAMPUS_AUTH_SUPPORTED
                    )
                    RoundEntry(
                        color = GlassColors.primary,
                        onClick = { moreOpen = true },
                        icon = AppIcons.tune,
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
                SheetRow(
                    title = if (smsMode) "账号密码登录" else "短信验证码登录",
                    subtitle = "切换当前账号登录方式",
                    onClick = {
                        smsMode = !smsMode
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
                if (AppEnvironment.CAMPUS_AUTH_SUPPORTED) {
                    SheetRow(
                        title = "云枢校园 App 授权登录",
                        subtitle = "首次授权将创建晚风课表账号；已绑定则登录原账号。已有晚风账号请先登录，再到云同步与备份中绑定。",
                        onClick = {
                            moreOpen = false
                            openCampusLogin()
                        }
                    )
                }
                Text(
                    "登录即表示同意《用户协议》与《隐私政策》。",
                    fontSize = 11.sp,
                    fontWeight = weight,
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

/** 账号密码 / 短信验证码表单卡片。 */
@Composable
private fun AccountCard(
    vm: LoginViewModel,
    smsMode: Boolean,
    onSmsModeChange: (Boolean) -> Unit,
    name: String,
    password: String,
    agree: Boolean,
    error: String,
    loading: Boolean,
    busy: Boolean,
    weight: FontWeight
) {
    val inspectorMode = smsMode
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .liquidGlass(tint = MaterialTheme.colorScheme.surface.copy(alpha = 0.55f))
            .padding(horizontal = 18.dp, vertical = 18.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                if (inspectorMode) "短信验证码登录" else "账号密码登录",
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f)
            )
            TextButton(
                onClick = {
                    onSmsModeChange(!inspectorMode)
                    vm.error.value = ""
                },
                enabled = !busy
            ) {
                Text(
                    if (inspectorMode) "密码登录" else "短信登录",
                    fontSize = 12.sp,
                    fontWeight = weight
                )
            }
        }
        if (inspectorMode) {
            SmsLoginInputs(vm, busy = busy)
        } else {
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
        Row(verticalAlignment = Alignment.CenterVertically) {
            Checkbox(checked = agree, onCheckedChange = { vm.agree.value = it }, enabled = !busy)
            Text(
                "我已阅读并同意用户协议与隐私政策",
                fontSize = 12.sp,
                fontWeight = weight,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        if (error.isNotBlank()) {
            Text(error, fontSize = 12.sp, color = MaterialTheme.colorScheme.error)
        }
        GlassButton(
            onClick = { if (inspectorMode) vm.loginWithSms() else vm.login() },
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
    }
}

/** 底部圆形入口，对应参考图的三个圆形图标。 */
@Composable
private fun RoundEntry(
    label: String,
    onClick: () -> Unit,
    enabled: Boolean,
    color: Color? = null,
    icon: androidx.compose.ui.graphics.vector.ImageVector? = null,
    iconRes: Int? = null
) {
    val alpha = if (enabled) 1f else 0.45f
    Column(
        modifier = Modifier.width(76.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(
            modifier = Modifier
                .size(54.dp)
                .then(
                    if (iconRes != null) {
                        // 整圆直接铺该 App 的图标（圆形裁切）。
                        Modifier.clip(CircleShape)
                    } else {
                        Modifier.liquidGlass(
                            shape = CircleShape,
                            tint = (color ?: GlassColors.primary).copy(alpha = if (enabled) 0.72f else 0.24f),
                            blurRadius = 14.dp,
                            refractionHeight = 9.dp
                        )
                    }
                )
                .clickable(enabled = enabled, role = Role.Button, onClick = onClick),
            contentAlignment = Alignment.Center
        ) {
            if (iconRes != null) {
                Image(
                    painter = painterResource(iconRes),
                    contentDescription = label,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize().alpha(alpha)
                )
            } else if (icon != null) {
                Icon(
                    icon,
                    contentDescription = label,
                    tint = Color.White.copy(alpha = alpha),
                    modifier = Modifier.size(22.dp)
                )
            }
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
