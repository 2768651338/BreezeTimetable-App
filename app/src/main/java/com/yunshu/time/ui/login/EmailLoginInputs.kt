package com.yunshu.time.ui.login

import android.os.SystemClock
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.sp
import com.yunshu.time.ui.components.GlassTextField
import com.yunshu.time.ui.components.LocalAppConfig
import com.yunshu.time.ui.theme.LocalGlassDark
import kotlinx.coroutines.delay

/**
 * 邮箱验证码登录输入区。
 *
 * 与 [SmsLoginInputs] 刻意分开：两条链路各自的倒计时、提示与校验互不影响，
 * 共用一个状态会在切换方式时把上一次的倒计时带过去。
 */
@Composable
internal fun EmailLoginInputs(vm: LoginViewModel, busy: Boolean) {
    // 位数与重发间隔由后台下发，默认值与服务端一致，改后台不用发版。
    val integrations = LocalAppConfig.current.integrations
    val codeLength = integrations.mailCodeLength
    val email by vm.email.collectAsState()
    val code by vm.emailCode.collectAsState()
    val sending by vm.sendingEmail.collectAsState()
    val retryAt by vm.emailRetryAt.collectAsState()
    val notice by vm.emailNotice.collectAsState()
    var now by remember { mutableLongStateOf(SystemClock.elapsedRealtime()) }
    LaunchedEffect(retryAt) {
        now = SystemClock.elapsedRealtime()
        while (now < retryAt) {
            delay(250L)
            now = SystemClock.elapsedRealtime()
        }
    }
    val secondsLeft = ((retryAt - now).coerceAtLeast(0L) + 999L) / 1_000L
    val weight = FontWeight(if (LocalGlassDark.current) 360 else 400)
    Column {
        GlassTextField(email, { vm.email.value = it.take(320) },
            label = { Text("邮箱地址") }, singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email, imeAction = ImeAction.Next),
            enabled = !busy && !sending, modifier = Modifier.fillMaxWidth())
        GlassTextField(code, { vm.emailCode.value = it.take(codeLength) },
            label = { Text("${codeLength}位邮箱验证码") }, singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword, imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { vm.loginWithEmail() }),
            enabled = !busy && !sending, modifier = Modifier.fillMaxWidth())
        TextButton(
            onClick = { vm.sendEmailLogin(integrations.mailResendSeconds * 1_000L) },
            enabled = !busy && !sending && secondsLeft == 0L
        ) {
            Text(when {
                sending -> "正在发送验证码…"
                secondsLeft > 0L -> "${secondsLeft}秒后可重新获取"
                else -> "发送邮箱验证码"
            }, style = TextStyle(fontFeatureSettings = "tnum"))
        }
        if (notice.isNotBlank()) Text(notice, fontSize = 12.sp, fontWeight = weight,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text("未注册的邮箱验证后将自动创建账号。", fontSize = 12.sp,
            fontWeight = weight, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
