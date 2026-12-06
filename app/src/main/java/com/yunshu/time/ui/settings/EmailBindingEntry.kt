package com.yunshu.time.ui.settings

import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.LifecycleEventEffect
import com.yunshu.time.data.remote.AuthState
import com.yunshu.time.data.repo.CloudRepository
import com.yunshu.time.ui.components.GlassButton
import com.yunshu.time.ui.components.GlassTextField
import com.yunshu.time.ui.components.LocalAppConfig
import com.yunshu.time.ui.components.SettingEntry
import com.yunshu.time.ui.theme.AppIcons
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import android.os.SystemClock
import javax.inject.Inject

@HiltViewModel
class EmailBindingViewModel @Inject constructor(val repository: CloudRepository) : ViewModel()

/**
 * 邮箱绑定入口：云端通道开启时才出现，未绑定时点按弹出绑定对话框。
 *
 * 绑定邮箱只是可选项，不影响其它功能；绑定后可用于找回账号、接收通知邮件。
 * 开关与发信参数都由后台下发，客户端只负责把状态画出来。
 */
@Composable
internal fun EmailBindingEntry(auth: AuthState, vm: EmailBindingViewModel = hiltViewModel()) {
    // 后台把邮件通道关掉时整块隐藏，避免用户对着一个必然失败的入口操作。
    val integrations = LocalAppConfig.current.integrations
    val mailEnabled = integrations.mail || !integrations.managed
    if (!mailEnabled) return

    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var status by remember(auth.uid, auth.token) { mutableStateOf<CloudRepository.EmailBinding?>(null) }
    var message by remember(auth.uid, auth.token) { mutableStateOf("正在查询邮箱绑定状态…") }
    var busy by remember(auth.uid, auth.token) { mutableStateOf(false) }
    var dialogOpen by remember { mutableStateOf(false) }

    fun describe(binding: CloudRepository.EmailBinding): String = when {
        binding.bound && binding.verified -> "已绑定 ${binding.email}"
        binding.bound -> "已绑定 ${binding.email}（待验证）"
        else -> "未绑定，绑定后可用邮箱接收验证码"
    }

    fun refresh() {
        scope.launch {
            busy = true
            vm.repository.emailBindingStatus()
                .onSuccess { status = it; message = describe(it) }
                .onFailure { status = null; message = it.message ?: "绑定状态查询失败，点按重试" }
            busy = false
        }
    }

    // 绑定对话框里可能改了绑定关系，回到本页时重新拉一次真实状态。
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { refresh() }

    SettingEntry(
        AppIcons.mail,
        "邮箱",
        message,
        onClick = if (busy) null else ({ dialogOpen = true })
    )

    if (!dialogOpen) return
    EmailBindDialog(
        repository = vm.repository,
        current = status,
        resendSeconds = integrations.mailResendSeconds,
        onDismiss = { dialogOpen = false },
        onChanged = { binding ->
            status = binding
            message = binding?.let(::describe) ?: message
            dialogOpen = false
            if (binding == null) refresh()
        }
    )
}

/**
 * 绑定/解绑邮箱对话框。
 *
 * 验证码位数与重发间隔来自后台，倒计时完全由服务端返回的 resendSeconds 驱动，
 * 所以后台调整参数后老版本客户端也会跟着变。
 */
@Composable
private fun EmailBindDialog(
    repository: CloudRepository,
    current: CloudRepository.EmailBinding?,
    resendSeconds: Int,
    onDismiss: () -> Unit,
    onChanged: (CloudRepository.EmailBinding?) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val bound = current?.bound == true
    var email by remember { mutableStateOf(current?.email.orEmpty()) }
    var code by remember { mutableStateOf("") }
    var sending by remember { mutableStateOf(false) }
    var submitting by remember { mutableStateOf(false) }
    var retryAt by remember { mutableLongStateOf(0L) }
    var now by remember { mutableLongStateOf(SystemClock.elapsedRealtime()) }
    var notice by remember { mutableStateOf("") }
    var error by remember { mutableStateOf("") }
    var confirmUnbind by remember { mutableStateOf(false) }

    LaunchedEffect(retryAt) {
        now = SystemClock.elapsedRealtime()
        while (now < retryAt) {
            delay(250L)
            now = SystemClock.elapsedRealtime()
        }
    }
    val secondsLeft = ((retryAt - now).coerceAtLeast(0L) + 999L) / 1_000L
    val busy = sending || submitting
    val codeLength = LocalAppConfig.current.integrations.mailCodeLength

    fun sendCode() {
        if (sending) return
        val submitted = email.trim()
        if (submitted.isEmpty()) {
            error = "请先填写邮箱地址"
            return
        }
        scope.launch {
            sending = true
            error = ""
            notice = ""
            repository.sendEmailCode(submitted)
                .onSuccess { seconds ->
                    retryAt = SystemClock.elapsedRealtime() + seconds.coerceIn(10, 600) * 1_000L
                    notice = "验证码已发送，请查收邮件（含垃圾箱）"
                }
                .onFailure { error = it.message ?: "验证码发送失败，请稍后重试" }
            sending = false
        }
    }

    fun bind() {
        if (submitting) return
        scope.launch {
            submitting = true
            error = ""
            repository.bindEmail(email, code.trim())
                .onSuccess {
                    Toast.makeText(context, "邮箱绑定成功", Toast.LENGTH_SHORT).show()
                    onChanged(CloudRepository.EmailBinding(bound = true, email = email.trim().lowercase(), verified = true))
                }
                .onFailure { error = it.message ?: "绑定失败，请稍后重试" }
            submitting = false
        }
    }

    fun unbind() {
        if (submitting) return
        scope.launch {
            submitting = true
            error = ""
            repository.unbindEmail()
                .onSuccess {
                    Toast.makeText(context, "已解绑邮箱", Toast.LENGTH_SHORT).show()
                    onChanged(CloudRepository.EmailBinding(bound = false, email = "", verified = false))
                }
                .onFailure { error = it.message ?: "解绑失败，请稍后重试" }
            submitting = false
        }
    }

    AlertDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        title = { Text(if (bound) "邮箱绑定" else "绑定邮箱") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (bound) {
                    Text(
                        "当前已绑定 ${current?.email.orEmpty()}。绑定后可用邮箱找回账号。",
                        fontSize = 13.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    Text(
                        "填写常用邮箱，我们会发送一封验证码邮件。邮箱是可选项，不绑定不影响其它功能。",
                        fontSize = 13.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    GlassTextField(
                        value = email,
                        onValueChange = { email = it.take(320) },
                        label = { Text("邮箱地址") },
                        singleLine = true,
                        enabled = !busy,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email, imeAction = ImeAction.Next),
                        modifier = Modifier.fillMaxWidth()
                    )
                    GlassTextField(
                        value = code,
                        onValueChange = { code = it.filter(Char::isDigit).take(codeLength) },
                        label = { Text("${codeLength}位邮箱验证码") },
                        singleLine = true,
                        enabled = !busy,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword, imeAction = ImeAction.Done),
                        modifier = Modifier.fillMaxWidth()
                    )
                    TextButton(
                        onClick = ::sendCode,
                        enabled = !busy && secondsLeft == 0L && email.isNotBlank()
                    ) {
                        Text(
                            when {
                                sending -> "正在发送验证码…"
                                secondsLeft > 0L -> "${secondsLeft}秒后可重新获取"
                                else -> "发送验证码"
                            }
                        )
                    }
                }
                if (notice.isNotBlank()) Text(notice, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (error.isNotBlank()) Text(error, fontSize = 12.sp, color = MaterialTheme.colorScheme.error)
            }
        },
        confirmButton = {
            if (bound) {
                TextButton(onClick = { confirmUnbind = true }, enabled = !busy) { Text("解绑邮箱") }
            } else {
                GlassButton(
                    onClick = ::bind,
                    enabled = !busy && email.isNotBlank() && code.length >= 4
                ) {
                    Text(if (submitting) "正在绑定…" else "确认绑定", fontSize = 13.sp)
                }
            }
        },
        dismissButton = { TextButton(onClick = onDismiss, enabled = !busy) { Text("取消") } }
    )

    if (confirmUnbind) {
        AlertDialog(
            onDismissRequest = { confirmUnbind = false },
            title = { Text("解绑邮箱") },
            text = { Text("解绑后将不再通过该邮箱找回账号，可以随时重新绑定。") },
            confirmButton = {
                TextButton(onClick = { confirmUnbind = false; unbind() }) { Text("确认解绑") }
            },
            dismissButton = { TextButton(onClick = { confirmUnbind = false }) { Text("取消") } }
        )
    }
}
