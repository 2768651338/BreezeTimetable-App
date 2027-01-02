package com.yunshu.time.ui.edu

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import com.yunshu.time.data.model.Course
import com.yunshu.time.edu.legacy.LegacySelection
import com.yunshu.time.ui.components.GlassAlertDialog
import com.yunshu.time.ui.components.GlassButton
import com.yunshu.time.ui.components.GlassTextField
import com.yunshu.time.ui.theme.PageBackground
import com.yunshu.time.ui.timetable.TimetableViewModel
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import kotlinx.coroutines.launch

internal enum class EduImportMethod { ADAPTED, AI, LEGACY }

@Composable
fun EduImportScreen(
    onExit: () -> Unit,
    onImported: (List<Course>) -> Unit,
    vm: TimetableViewModel = hiltViewModel()
) {
    var method by rememberSaveable { mutableStateOf<EduImportMethod?>(null) }
    var browserUrl by rememberSaveable { mutableStateOf<String?>(null) }
    var schoolId by rememberSaveable { mutableStateOf<String?>(null) }
    var legacySchoolId by rememberSaveable { mutableStateOf<String?>(null) }
    var legacyAdapterId by rememberSaveable { mutableStateOf<String?>(null) }
    var aiUrl by rememberSaveable { mutableStateOf("") }
    var endpointUrl by rememberSaveable { mutableStateOf("") }
    var endpointModel by rememberSaveable { mutableStateOf("") }
    // Never place a plaintext key in saved-instance state / process-recreation bundles.
    var endpointKey by remember { mutableStateOf("") }
    var endpointConfigured by rememberSaveable { mutableStateOf(false) }
    var endpointBusy by remember { mutableStateOf(false) }
    var endpointError by rememberSaveable { mutableStateOf<String?>(null) }
    var configureEndpoint by rememberSaveable { mutableStateOf(false) }
    var urlError by rememberSaveable { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()

    LaunchedEffect(vm) {
        runCatching { vm.getEduAiEndpointMetadata() }.onSuccess { config ->
            if (config != null) {
                endpointUrl = config.baseUrl
                endpointModel = config.model
                endpointConfigured = config.keyConfigured
            }
        }.onFailure { endpointError = it.message ?: "无法读取本机 AI 配置" }
    }

    val selected = method
    val url = browserUrl
    val school = EduSchools.find(schoolId)
    if (selected == EduImportMethod.LEGACY) {
        LegacyImportScreen(
            initialSchoolId = legacySchoolId,
            initialAdapterId = legacyAdapterId,
            onExit = {
                method = null
                legacySchoolId = null
                legacyAdapterId = null
            },
            onImported = onImported,
            vm = vm,
        )
        return
    }
    if (selected != null && url != null && (selected == EduImportMethod.AI || school != null)) {
        EduBrowserScreen(
            method = selected,
            entryUrl = url,
            school = school,
            onExit = { browserUrl = null; method = null },
            onImported = onImported,
            vm = vm
        )
        return
    }

    PageBackground(Modifier.fillMaxSize()) {
        if (selected == EduImportMethod.AI) {
            GlassAlertDialog(
                onDismissRequest = { method = null },
                title = { Text("AI 教务导入") },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text("通用识别，无需学校适配。请先配置你自己的 OpenAI 兼容 API，再输入学校教务地址。登录后手动进入当前学期课表，发送课表内容前还会再次确认。")
                        GlassTextField(
                            value = aiUrl,
                            onValueChange = { aiUrl = it; urlError = null },
                            label = { Text("教务地址") },
                            supportingText = { Text(urlError ?: "例如：https://jw.gxstnu.edu.cn") },
                            isError = urlError != null,
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        Text(
                            if (endpointConfigured) "已配置：${endpointModel.ifBlank { "模型未设置" }} · ${endpointUrl.toHttpUrlOrNull()?.host.orEmpty()}"
                            else "尚未配置 AI 服务",
                            color = if (endpointConfigured) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error
                        )
                        TextButton(onClick = { configureEndpoint = true; endpointError = null }) {
                            Text(if (endpointConfigured) "配置 AI 服务" else "设置 AI 服务")
                        }
                        Text("隐私提示：只有点击 AI 解析并再次确认后，本页抓取的课表 HTML 才会通过 HTTPS 直接发送给你配置的服务商；不会发送到晚风课表服务器。请勿解析含身份证号、密码、Cookie 或其他敏感信息的页面。", color = MaterialTheme.colorScheme.onSurfaceVariant)
                        endpointError?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                    }
                },
                confirmButton = {
                    GlassButton(onClick = {
                        if (!endpointConfigured) {
                            endpointError = "请先配置并保存 AI 服务"
                            configureEndpoint = true
                            return@GlassButton
                        }
                        val input = aiUrl.trim()
                        val normalized = if ("://" in input) input else "https://$input"
                        val parsed = normalized.toHttpUrlOrNull()
                        if (parsed == null || '.' !in parsed.host || parsed.username.isNotEmpty() || parsed.password.isNotEmpty()) {
                            urlError = "请输入有效的 http/https 教务地址，请勿在地址中填写账号密码"
                        } else {
                            aiUrl = parsed.toString()
                            browserUrl = parsed.toString()
                        }
                    }, enabled = aiUrl.isNotBlank() && !endpointBusy) { Text("打开教务系统") }
                },
                dismissButton = { TextButton(onClick = { method = null }) { Text("返回选择") } }
            )
            if (configureEndpoint) {
                GlassAlertDialog(
                    onDismissRequest = { if (!endpointBusy) configureEndpoint = false },
                    title = { Text("本机 AI 服务配置") },
                    text = {
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            GlassTextField(
                                value = endpointUrl,
                                onValueChange = { endpointUrl = it; endpointError = null },
                                label = { Text("OpenAI 兼容 API 基础地址") },
                                supportingText = { Text("必须为 HTTPS，例如 https://api.openai.com/v1") },
                                isError = endpointError != null,
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth(),
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri)
                            )
                            GlassTextField(
                                value = endpointModel,
                                onValueChange = { endpointModel = it; endpointError = null },
                                label = { Text("模型名称") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                            GlassTextField(
                                value = endpointKey,
                                onValueChange = { endpointKey = it; endpointError = null },
                                label = { Text(if (endpointConfigured) "API Key（留空则保留已保存密钥）" else "API Key") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth(),
                                visualTransformation = PasswordVisualTransformation(),
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password)
                            )
                            Text("密钥仅保存在本机，使用 Android Keystore 加密；请求通过 HTTPS 直接发往上方服务地址。服务商可按其隐私政策处理所收到的课表内容。", color = MaterialTheme.colorScheme.onSurfaceVariant)
                            endpointError?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                        }
                    },
                    confirmButton = {
                        GlassButton(onClick = {
                            endpointBusy = true
                            endpointError = null
                            scope.launch {
                                try {
                                    vm.saveEduAiEndpoint(endpointUrl, endpointModel, endpointKey.takeIf { it.isNotBlank() })
                                    endpointConfigured = true
                                    endpointKey = ""
                                    configureEndpoint = false
                                } catch (error: Exception) {
                                    endpointError = error.message ?: "保存 AI 配置失败"
                                } finally {
                                    endpointBusy = false
                                }
                            }
                        }, enabled = !endpointBusy && endpointUrl.isNotBlank() && endpointModel.isNotBlank()) {
                            Text(if (endpointBusy) "正在保存…" else "安全保存")
                        }
                    },
                    dismissButton = {
                        Column {
                            TextButton(onClick = {
                                endpointBusy = true
                                scope.launch {
                                    runCatching { vm.clearEduAiEndpoint() }
                                        .onSuccess { endpointConfigured = false; endpointKey = ""; endpointError = null }
                                        .onFailure { endpointError = it.message ?: "清除配置失败" }
                                    endpointBusy = false
                                }
                            }, enabled = !endpointBusy) { Text("清除 AI 配置") }
                            TextButton(onClick = { if (!endpointBusy) configureEndpoint = false }) { Text("取消") }
                        }
                    }
                )
            }
        } else {
            EduImportPickerScreen(
                onExit = onExit,
                onImported = onImported,
                onUseAi = {
                    schoolId = null
                    legacySchoolId = null
                    legacyAdapterId = null
                    browserUrl = null
                    urlError = null
                    endpointError = null
                    method = EduImportMethod.AI
                },
                onUseLegacy = { selection: LegacySelection ->
                    schoolId = null
                    legacySchoolId = selection.school.id
                    legacyAdapterId = selection.adapter.adapterId
                    browserUrl = null
                    urlError = null
                    endpointError = null
                    method = EduImportMethod.LEGACY
                },
                onUseSchool = { selectedSchool ->
                    schoolId = selectedSchool.id
                    browserUrl = selectedSchool.entryUrl
                    method = EduImportMethod.ADAPTED
                },
                vm = vm,
            )
        }
    }
}
