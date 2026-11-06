package com.yunshu.time.ui.edu

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import com.yunshu.time.data.model.Course
import com.yunshu.time.ui.components.GlassAlertDialog
import com.yunshu.time.ui.components.GlassButton
import com.yunshu.time.ui.components.GlassTextField
import com.yunshu.time.ui.theme.PageBackground
import com.yunshu.time.ui.theme.LocalGlassDark
import com.yunshu.time.ui.timetable.TimetableViewModel
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

internal enum class EduImportMethod { ADAPTED, AI }

@Composable
fun EduImportScreen(
    onExit: () -> Unit,
    onImported: (List<Course>) -> Unit,
    vm: TimetableViewModel = hiltViewModel()
) {
    var method by rememberSaveable { mutableStateOf<EduImportMethod?>(null) }
    var browserUrl by rememberSaveable { mutableStateOf<String?>(null) }
    var schoolId by rememberSaveable { mutableStateOf<String?>(null) }
    var aiUrl by rememberSaveable { mutableStateOf("") }
    var urlError by rememberSaveable { mutableStateOf<String?>(null) }
    var showSupportedSchools by rememberSaveable { mutableStateOf(false) }

    val selected = method
    val url = browserUrl
    val school = EduSchools.find(schoolId)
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
        if (showSupportedSchools || selected == EduImportMethod.ADAPTED) {
            SupportedEduSchoolsDialog(
                selecting = selected == EduImportMethod.ADAPTED,
                onDismiss = { showSupportedSchools = false; method = null },
                onSelect = { selectedSchool ->
                    schoolId = selectedSchool.id
                    browserUrl = selectedSchool.entryUrl
                    method = EduImportMethod.ADAPTED
                    showSupportedSchools = false
                }
            )
        } else if (selected == EduImportMethod.AI) {
            GlassAlertDialog(
                onDismissRequest = { method = null },
                title = { Text("方式二 · AI 智能解析") },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text("通用导入，无需学校适配，偶尔可能解析失败。请输入学校教务地址，登录后手动进入当前学期课表。")
                        GlassTextField(
                            value = aiUrl,
                            onValueChange = { aiUrl = it; urlError = null },
                            label = { Text("教务地址") },
                            supportingText = { Text(urlError ?: "例如：https://jw.gxstnu.edu.cn") },
                            isError = urlError != null,
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        Text("点击「AI 解析课表」时，当前课表内容将发送至云端 AI 服务。解析后请核对课程、周次和节次，再确认保存。", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                },
                confirmButton = {
                    GlassButton(onClick = {
                        val input = aiUrl.trim()
                        val normalized = if ("://" in input) input else "https://$input"
                        val parsed = normalized.toHttpUrlOrNull()
                        if (parsed == null || '.' !in parsed.host || parsed.username.isNotEmpty() || parsed.password.isNotEmpty()) {
                            urlError = "请输入有效的 http/https 教务地址，请勿在地址中填写账号密码"
                        } else {
                            aiUrl = parsed.toString()
                            browserUrl = parsed.toString()
                        }
                    }, enabled = aiUrl.isNotBlank()) { Text("打开教务系统") }
                },
                dismissButton = { TextButton(onClick = { method = null }) { Text("返回选择") } }
            )
        } else {
            GlassAlertDialog(
                onDismissRequest = onExit,
                title = { Text("选择教务导入方式") },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                        Column {
                            Surface(
                                onClick = { method = EduImportMethod.ADAPTED },
                                shape = MaterialTheme.shapes.large,
                                color = MaterialTheme.colorScheme.primaryContainer,
                                contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Text("推荐使用 · 导入成功率高", color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold)
                                    Text("方式一 · 适配导入", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                                    Text("针对学校教务系统适配，导入成功率高，需要学校已完成适配。")
                                }
                            }
                            TextButton(
                                onClick = { showSupportedSchools = true },
                                modifier = Modifier.fillMaxWidth()
                            ) { Text("查看已适配学校") }
                        }
                        Surface(
                            onClick = { schoolId = null; method = EduImportMethod.AI },
                            shape = MaterialTheme.shapes.large,
                            color = MaterialTheme.colorScheme.surface,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text("方式二 · AI 智能解析", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                                Text("通用，无需学校适配；AI 偶尔可能解析失败，导入前请核对结果。", color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                },
                confirmButton = { TextButton(onClick = onExit) { Text("取消") } }
            )
        }
    }
}

@Composable
private fun SupportedEduSchoolsDialog(
    selecting: Boolean,
    onDismiss: () -> Unit,
    onSelect: (EduSchools.School) -> Unit
) {
    val weightOffset = if (LocalGlassDark.current) 40 else 0
    GlassAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (selecting) "选择学校" else "已适配学校") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("点击学校打开教务系统，登录后进入当前学期课表。")
                EduSchools.SUPPORTED.forEach { school ->
                    Surface(
                        onClick = { onSelect(school) },
                        shape = MaterialTheme.shapes.medium,
                        color = MaterialTheme.colorScheme.surfaceContainer,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(school.name, fontWeight = FontWeight(600 - weightOffset))
                            Text(school.eduUrl, style = MaterialTheme.typography.bodySmall,
                                fontWeight = FontWeight(400 - weightOffset))
                            if (school.loginHint.isNotBlank()) {
                                Text(school.loginHint, style = MaterialTheme.typography.bodySmall,
                                    fontWeight = FontWeight(400 - weightOffset))
                            }
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("返回选择") } }
    )
}
