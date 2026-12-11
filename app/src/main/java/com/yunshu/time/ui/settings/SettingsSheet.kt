@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package com.yunshu.time.ui.settings

import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.selection.toggleable
import com.yunshu.time.ui.components.GlassAlertDialog as AlertDialog
import com.yunshu.time.ui.components.GlassButton as Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DatePicker
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import com.yunshu.time.ui.components.GlassOutlinedButton as OutlinedButton
import com.yunshu.time.ui.components.GlassTextField as OutlinedTextField
import com.yunshu.time.ui.components.GlassSlider as Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.yunshu.time.data.model.Course
import com.yunshu.time.data.datastore.TimetableSettings
import com.yunshu.time.navigation.BackAnimationMode
import com.yunshu.time.navigation.BackAnimationPreferences
import com.yunshu.time.ui.theme.AppIcons
import com.yunshu.time.ui.theme.GlassColors
import com.yunshu.time.ui.theme.PageBackground
import com.yunshu.time.core.domain.WeekCalculator
import com.yunshu.time.data.model.SectionTime
import com.yunshu.time.data.model.ScheduleTemplate
import com.yunshu.time.data.repo.CloudRepository
import com.yunshu.time.data.remote.AuthState
import com.yunshu.time.reminder.ReminderScheduler
import com.yunshu.time.ui.components.SectionTitle
import com.yunshu.time.ui.components.SettingEntry
import com.yunshu.time.ui.components.StepperRow
import com.yunshu.time.ui.components.ToggleRow
import com.yunshu.time.ui.components.LocalPlainSettings
import com.yunshu.time.ui.theme.AppShapes
import com.yunshu.time.ui.theme.liquidGlass
import com.yunshu.time.ui.theme.glassSelectionTint
import com.yunshu.time.data.datastore.AppThemeMode
import com.yunshu.time.ui.timetable.TimetableViewModel
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlin.math.roundToInt

enum class SettingsPage {
    MENU, TIMETABLE, APPEARANCE, IMPORT_SHARE, TOOLS, DATA,
    THEME, BACK_ANIMATION, SEMESTER, SCHEDULE, SCHEDULE_EDIT, DISPLAY, REMINDER, WIDGET, SKIN, SYNC, EXPORT, ABOUT
}
private val LocalSettingsBack = staticCompositionLocalOf<(() -> Unit)?> { null }

/** 设置菜单和详情均由独立 Activity 承载，支持系统和兼容返回动画。 */
@Composable
fun SettingsPageScreen(
    page: SettingsPage,
    state: com.yunshu.time.ui.timetable.TimetableUiState,
    vm: TimetableViewModel,
    templateId: Long,
    exportCourses: List<Course>?,
    requestCloudRestore: Boolean = false,
    onCloudRestoreRequestHandled: () -> Unit,
    onBack: () -> Unit,
    onNavigateLogin: () -> Unit,
    onNavigateClock: () -> Unit,
    onNavigateEduImport: () -> Unit,
    onShareOptions: () -> Unit,
    onShareImport: () -> Unit,
    onOpenPage: (SettingsPage) -> Unit,
    onEditTemplate: (ScheduleTemplate) -> Unit,
    onExportIcs: (Boolean) -> Unit
) {
    val context = LocalContext.current
    var saving by remember { mutableStateOf(false) }
    // 仅正在落库时暂缓关闭窗口，完成后再返回，避免清除 ViewModel 时取消保存。
    androidx.activity.compose.BackHandler(enabled = saving) { }
    // 教务导入需要登录：未登录时在点击处拦截，登录态就位后回到设置页再继续。
    var showEduLoginPrompt by remember { mutableStateOf(false) }
    var eduImportResumeOnLogin by remember { mutableStateOf(false) }
    LaunchedEffect(state.isLoggedIn, eduImportResumeOnLogin) {
        if (state.isLoggedIn && eduImportResumeOnLogin) {
            eduImportResumeOnLogin = false
            showEduLoginPrompt = false
            onNavigateEduImport()
        }
    }
    fun requestEduImport() {
        if (state.isLoggedIn) {
            eduImportResumeOnLogin = false
            onNavigateEduImport()
        } else {
            eduImportResumeOnLogin = true
            showEduLoginPrompt = true
        }
    }
    PageBackground(Modifier.fillMaxSize()) {
    Column(
        modifier = Modifier.fillMaxSize().safeDrawingPadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 16.dp)
    ) {
        CompositionLocalProvider(LocalSettingsBack provides { if (!saving) onBack() }, LocalPlainSettings provides true) {
            when (page) {
                SettingsPage.MENU -> MenuPage(state.auth, onNavigateLogin, onOpenPage)
                SettingsPage.TIMETABLE -> {
                    SheetTitle("课表设置")
                    SettingEntry(AppIcons.calendar, "学期设置", "开学日期 · 总周数 · 学年学期") { onOpenPage(SettingsPage.SEMESTER) }
                    SettingEntry(AppIcons.clock, "上课时间", "多套节次时间模板管理") { onOpenPage(SettingsPage.SCHEDULE) }
                    SettingEntry(AppIcons.tune, "显示设置", "课程卡内容 · 时间轴 · 格子间距") { onOpenPage(SettingsPage.DISPLAY) }
                    // 切换栏被手动收起后，这里是进入 / 离开考试视图的唯一入口。
                    // 已在考试视图时给出「返回上课」，避免收起切换栏后被困在考试页。
                    if (state.settings.viewMode == "exam") {
                        SettingEntry(AppIcons.tabCourse, "上课视图", "返回上课视图（切换栏隐藏时也从这里返回）") {
                            vm.setViewMode("class")
                            onBack()
                        }
                    } else {
                        SettingEntry(AppIcons.tabExam, "考试安排", "切换到考试视图（切换栏隐藏时也从这里进入）") {
                            vm.setViewMode("exam")
                            onBack()
                        }
                    }
                }
                SettingsPage.APPEARANCE -> AppearancePage(state, vm, onOpenPage)
                SettingsPage.IMPORT_SHARE -> {
                    SheetTitle("导入与分享")
                    SettingEntry(AppIcons.upload, "教务导入", "适配导入或 AI 智能解析", onClick = { requestEduImport() })
                    SettingEntry(AppIcons.qr, "口令导入", "粘贴口令或链接导入他人课表", onClick = onShareImport)
                    SettingEntry(AppIcons.share, "分享课表", "口令导出 · 分享设置", onClick = onShareOptions)
                }
                SettingsPage.TOOLS -> {
                    SheetTitle("提醒与工具")
                    CloudPushEntry()
                    SettingEntry(AppIcons.bell, "课前提醒", "提前分钟 · 次日汇总") { onOpenPage(SettingsPage.REMINDER) }
                    SettingEntry(AppIcons.widget, "桌面小组件", "添加 2x2 / 2x4 课表组件") { onOpenPage(SettingsPage.WIDGET) }
                    SettingEntry(AppIcons.clock, "课程时钟", "全屏时钟 · 当前/下节课程", onClick = onNavigateClock)
                }
                SettingsPage.DATA -> {
                    SheetTitle("数据与备份")
                    SettingEntry(AppIcons.image, "导出", "导出图片 · 导出系统日历") { onOpenPage(SettingsPage.EXPORT) }
                    SettingEntry(AppIcons.cloud, "云同步与备份", "自动同步 · 备份与恢复") { onOpenPage(SettingsPage.SYNC) }
                }
                SettingsPage.BACK_ANIMATION -> BackAnimationPage()
                SettingsPage.THEME -> ThemePage(state, vm)
                SettingsPage.SEMESTER -> SemesterPage(state, vm)
                SettingsPage.SCHEDULE -> SchedulePage(state, vm, onEditTemplate)
                SettingsPage.SCHEDULE_EDIT -> {
                    val templateError by vm.templateError.collectAsState()
                    val template = if (templateId == 0L) ScheduleTemplate(name = "新时间模板", times = emptyList())
                        else state.templates.firstOrNull { it.id == templateId }
                    if (template == null) {
                        SheetTitle("时间模板")
                        Text("模板已不存在，请返回重新选择")
                    } else ScheduleEditPage(
                        template = template,
                        saving = saving,
                        error = templateError,
                        onSave = { value, activate ->
                            saving = true
                            vm.saveTemplate(value, activate) { ok -> saving = false; if (ok) onBack() }
                        },
                        onDelete = { id ->
                            if (state.templates.size <= 1) {
                                android.widget.Toast.makeText(context, "至少保留一套时间模板", android.widget.Toast.LENGTH_SHORT).show()
                            } else {
                                saving = true
                                vm.deleteTemplate(id) { ok -> saving = false; if (ok) onBack() }
                            }
                        }
                    )
                }
                SettingsPage.DISPLAY -> DisplayPage(state, vm)
                SettingsPage.REMINDER -> ReminderPage(state, vm)
                SettingsPage.WIDGET -> WidgetPage(state, vm)
                SettingsPage.SKIN -> SkinPage(state, vm)
                SettingsPage.SYNC -> SyncPage(state, vm, onNavigateLogin, requestCloudRestore, onCloudRestoreRequestHandled)
                SettingsPage.EXPORT -> ExportPage(state, vm, exportCourses, onExportIcs)
                SettingsPage.ABOUT -> {
                    SheetTitle("关于")
                    AboutPage()
                }
            }
        }
    }
    }
    if (showEduLoginPrompt) {
        com.yunshu.time.ui.edu.EduLoginRequiredDialog(
            onDismiss = {
                showEduLoginPrompt = false
                eduImportResumeOnLogin = false
            },
            onGoLogin = {
                showEduLoginPrompt = false
                onNavigateLogin()
            }
        )
    }
}

@Composable
private fun SheetTitle(text: String) {
    val onBack = LocalSettingsBack.current
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(bottom = 10.dp)) {
        if (onBack != null) {
            IconButton(onClick = onBack) {
                Icon(AppIcons.arrowBack, contentDescription = "返回", tint = MaterialTheme.colorScheme.onSurface)
            }
        }
        Text(
            text,
            fontSize = 17.sp,
            fontWeight = FontWeight(if (com.yunshu.time.ui.theme.LocalGlassDark.current) 660 else 700),
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(1f)
        )
    }
}

@Composable
private fun MenuPage(auth: AuthState, onNavigateLogin: () -> Unit, onNav: (SettingsPage) -> Unit) {
    SheetTitle("设置")
    SettingsCategory(
        AppIcons.person,
        when {
            auth.isLoggedIn -> auth.userName.ifBlank { "已登录晚风课表账号" }
            auth.sessionExpired -> "重新登录晚风课表账号"
            else -> "登录晚风课表账号"
        },
        when {
            auth.isLoggedIn -> "已登录 · 管理云同步与备份"
            auth.sessionExpired -> "登录已失效，请重新登录"
            else -> "登录后可同步与备份课表"
        }
    ) {
        if (auth.isLoggedIn) onNav(SettingsPage.SYNC) else onNavigateLogin()
    }
    SettingsCategory(AppIcons.calendar, "课表设置", "学期设置 · 上课时间 · 课程卡显示") { onNav(SettingsPage.TIMETABLE) }
    SettingsCategory(AppIcons.palette, "外观与体验", "主题换肤 · 返回动画 · 运行性能") { onNav(SettingsPage.APPEARANCE) }
    SettingsCategory(AppIcons.share, "导入与分享", "教务导入 · 口令导入 · 分享课表") { onNav(SettingsPage.IMPORT_SHARE) }
    SettingsCategory(AppIcons.bell, "提醒与工具", "课前提醒 · 桌面小组件 · 课程时钟") { onNav(SettingsPage.TOOLS) }
    SettingsCategory(AppIcons.database, "数据与备份", "图片与日历导出 · 云同步与备份") { onNav(SettingsPage.DATA) }
    SettingsCategory(AppIcons.info, "关于", "应用介绍 · 版本信息") { onNav(SettingsPage.ABOUT) }
}

@Composable
private fun SettingsCategory(icon: ImageVector, title: String, description: String, onClick: () -> Unit) {
    val dark = com.yunshu.time.ui.theme.LocalGlassDark.current
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)
            .clip(AppShapes.cardSmall)
            .background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.025f))
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 18.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        // 一级分类和二级条目共用同一个图标容器：34dp 圆角块 + 19dp 图标。
        // 之前一级是 22dp 裸图标、二级是带底色块，层级看起来反倒是一级更轻。
        val iconTint = if (dark) GlassColors.iconTintDark else GlassColors.iconTintLight
        Box(
            modifier = Modifier
                .size(34.dp)
                .background(iconTint.copy(alpha = 0.14f), AppShapes.chip),
            contentAlignment = Alignment.Center
        ) {
            Icon(icon, null, tint = iconTint, modifier = Modifier.size(19.dp))
        }
        Column(Modifier.weight(1f)) {
            Text(title, fontSize = 15.sp, fontWeight = FontWeight(if (dark) 460 else 500), color = MaterialTheme.colorScheme.onSurface)
            Text(description, fontSize = 11.sp, fontWeight = FontWeight(if (dark) 360 else 400),
                color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 4.dp))
        }
        Icon(AppIcons.chevronRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(18.dp))
    }
}

@Composable
private fun AppearancePage(state: com.yunshu.time.ui.timetable.TimetableUiState, vm: TimetableViewModel, onNav: (SettingsPage) -> Unit) {
    val backMode = BackAnimationPreferences.rememberMode()
    SheetTitle("外观与体验")
    SettingEntry(AppIcons.moon, "深色模式", state.settings.themeMode.title) { onNav(SettingsPage.THEME) }
    SettingEntry(AppIcons.palette, "个性换肤", "自定义课表背景图") { onNav(SettingsPage.SKIN) }
    SettingEntry(AppIcons.redo, "返回动画", backMode.title) { onNav(SettingsPage.BACK_ANIMATION) }
    SectionTitle("运行体验")
    ToggleRow(
        AppIcons.tune, "性能模式", "简洁界面，关闭玻璃特效",
        state.settings.performanceMode
    ) { vm.updateSettings { it.copy(performanceMode = !it.performanceMode) } }
    ToggleRow(
        AppIcons.widget, "启动卡顿提醒", "卡顿时建议开启性能模式",
        state.settings.startupPerformanceCheckEnabled
    ) { enabled -> vm.updateSettings { it.copy(startupPerformanceCheckEnabled = enabled) } }
}

@Composable
private fun ThemePage(state: com.yunshu.time.ui.timetable.TimetableUiState, vm: TimetableViewModel) {
    SheetTitle("深色模式")
    AppThemeMode.entries.forEach { mode ->
        val description = when (mode) {
            AppThemeMode.SYSTEM -> "根据系统设置自动切换"
            AppThemeMode.LIGHT -> "始终使用浅色界面"
            AppThemeMode.DARK -> "始终使用深色界面"
        }
        val icon = when (mode) {
            AppThemeMode.SYSTEM -> AppIcons.auto
            AppThemeMode.LIGHT -> AppIcons.sun
            AppThemeMode.DARK -> AppIcons.moon
        }
        SettingEntry(
            icon, mode.title, description,
            trailing = { RadioButton(selected = state.settings.themeMode == mode, onClick = null) },
            onClick = { vm.updateSettings { it.copy(themeMode = mode) } }
        )
    }
}

@Composable
private fun BackAnimationPage() {
    val context = LocalContext.current
    val selected = BackAnimationPreferences.rememberMode()
    SheetTitle("返回动画")
    Text(
        "切换后，重新打开页面生效。兼容动画同样使用系统返回手势，松开返回，滑回边缘取消。",
        fontSize = 13.sp,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(bottom = 12.dp)
    )
    if (Build.VERSION.SDK_INT < 34) {
        Text("当前系统不提供页面返回手势进度，使用系统返回方式。", fontSize = 13.sp)
    }
    BackAnimationMode.entries.filter { Build.VERSION.SDK_INT >= 34 || it != BackAnimationMode.COMPATIBLE }.forEach { mode ->
        SettingEntry(
            AppIcons.gear,
            mode.title,
            mode.description,
            trailing = {
                RadioButton(selected = selected == mode, onClick = { BackAnimationPreferences.setMode(context, mode) })
            },
            onClick = { BackAnimationPreferences.setMode(context, mode) }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SemesterPage(state: com.yunshu.time.ui.timetable.TimetableUiState, vm: TimetableViewModel) {
    SheetTitle("学期设置")
    var showDatePicker by remember { mutableStateOf(false) }
    var yearDraft by rememberSaveable { mutableStateOf(state.settings.semesterYear) }
    var yearDirty by rememberSaveable { mutableStateOf(false) }
    var yearFocused by remember { mutableStateOf(false) }
    var yearSaving by remember { mutableStateOf(false) }
    var yearSaveError by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(state.settings.semesterYear, yearFocused) {
        if (!yearFocused && !yearDirty && !yearSaving) yearDraft = state.settings.semesterYear
    }
    val yearValid = TimetableSettings.isValidSemesterYear(yearDraft)
    SettingEntry(
        AppIcons.calendarPlus, "开学日期",
        state.settings.startDate.ifBlank { "未设置（设置后自动计算周次）" }
    ) { showDatePicker = true }
    StepperRow("总周数", "${state.settings.maxWeek}", { vm.updateSettings { it.copy(maxWeek = (it.maxWeek - 1).coerceIn(1, 52)) } }, { vm.updateSettings { it.copy(maxWeek = (it.maxWeek + 1).coerceIn(1, 52)) } })
    StepperRow("学期（春=1/秋=2）", "${state.settings.semesterTerm}", { vm.updateSettings { it.copy(semesterTerm = (it.semesterTerm - 1).coerceIn(1, 2)) } }, { vm.updateSettings { it.copy(semesterTerm = (it.semesterTerm + 1).coerceIn(1, 2)) } })
    OutlinedTextField(
        value = yearDraft,
        onValueChange = { value ->
            yearDraft = value
            yearDirty = true
            yearSaveError = null
        },
        enabled = !yearSaving && !state.loading,
        isError = !yearValid || yearSaveError != null,
        supportingText = {
            Text(yearSaveError ?: if (!yearValid) "请输入连续两个年份，例如2026-2027；当前输入尚未保存"
                else if (yearDirty) "修改后点击「保存学年」；留空表示不设置学年" else "可留空")
        },
        label = { Text("学年（如 2025-2026）") },
        singleLine = true,
        modifier = Modifier.fillMaxWidth().padding(top = 8.dp).onFocusChanged { yearFocused = it.isFocused }
    )
    TextButton(
        enabled = !yearSaving && !state.loading && yearValid && yearDirty,
        onClick = {
            val submitted = yearDraft.trim()
            yearSaving = true
            yearSaveError = null
            vm.saveSemesterYear(submitted) { result ->
                result.onSuccess {
                    yearDraft = submitted
                    yearDirty = false
                }.onFailure { yearSaveError = it.message ?: "学年保存失败，请重试" }
                yearSaving = false
            }
        }
    ) { Text(if (yearSaving) "保存中…" else "保存学年") }
    ToggleRow(
        AppIcons.calendar, "周日起始",
        "切换后课表列序变为 日一二三四五六",
        state.settings.weekStartsOnSunday
    ) { enabled -> vm.setWeekStartsOnSunday(enabled) }

    if (showDatePicker) {
        val density = LocalDensity.current
        val windowWidth = with(density) { LocalWindowInfo.current.containerSize.width.toDp() }
        val pickerState = rememberDatePickerState(
            initialSelectedDateMillis = state.settings.startDateOrNull()
                ?.atStartOfDay(ZoneId.of("UTC"))?.toInstant()?.toEpochMilli()
                ?: System.currentTimeMillis(),
            initialDisplayMode = if (windowWidth < 400.dp || density.fontScale > 1.2f) {
                androidx.compose.material3.DisplayMode.Input
            } else androidx.compose.material3.DisplayMode.Picker
        )
        AlertDialog(
            onDismissRequest = { showDatePicker = false },
            wide = true,
            title = { Text("选择开学日期（第 1 周周一）") },
            text = {
                Box(modifier = Modifier.fillMaxWidth()) {
                    DatePicker(state = pickerState, showModeToggle = false, colors = androidx.compose.material3.DatePickerDefaults.colors(containerColor = Color.Transparent))
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    pickerState.selectedDateMillis?.let { millis ->
                        val date = Instant.ofEpochMilli(millis).atZone(ZoneId.of("UTC")).toLocalDate()
                        vm.updateSettings { it.copy(startDate = date.format(DateTimeFormatter.ISO_LOCAL_DATE)) }
                    }
                    showDatePicker = false
                }) { Text("确定") }
            },
            dismissButton = { TextButton(onClick = { showDatePicker = false }) { Text("取消") } }
        )
    }
}

@Composable
private fun SchedulePage(
    state: com.yunshu.time.ui.timetable.TimetableUiState,
    vm: TimetableViewModel,
    onEdit: (ScheduleTemplate) -> Unit
) {
    val busy by vm.templateBusy.collectAsState()
    val error by vm.templateError.collectAsState()
    SheetTitle("上课时间模板")
    error?.let { Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(bottom = 8.dp)) }
    state.templates.forEach { template ->
        val active = template.id == (state.activeTemplate?.id ?: -1L)
        SettingEntry(
            AppIcons.clock,
            template.name + if (active) " · 使用中" else "",
            "${template.sectionCount} 节 · ${template.times.firstOrNull()?.start ?: ""} 起",
            trailing = {
                Row {
                    TextButton(onClick = { onEdit(template) }, enabled = !busy) { Text("编辑", fontSize = 12.sp) }
                    if (!active) {
                        TextButton(onClick = { vm.setActiveTemplate(template.id) }, enabled = !busy) { Text("启用", fontSize = 12.sp) }
                    }
                }
            },
            onClick = if (busy) null else ({ vm.setActiveTemplate(template.id) })
        )
    }
    Button(
        enabled = !busy,
        onClick = { onEdit(ScheduleTemplate(name = "新时间模板", times = emptyList())) },
        modifier = Modifier.fillMaxWidth().padding(top = 10.dp).height(44.dp),
        shape = AppShapes.pill
    ) {
        Icon(AppIcons.plus, contentDescription = null, modifier = Modifier.height(18.dp))
        Text("新建模板", fontSize = 14.sp)
    }
}

@Composable
private fun ScheduleEditPage(
    template: ScheduleTemplate,
    saving: Boolean,
    error: String?,
    onSave: (ScheduleTemplate, Boolean) -> Unit,
    onDelete: (Long) -> Unit
) {
    var name by remember { mutableStateOf(template.name) }
    var times by remember { mutableStateOf(template.times.ifEmpty { listOf(SectionTime(1, LocalTime.of(8, 20), LocalTime.of(9, 0))) }) }
    var picking by remember { mutableStateOf<SectionTime?>(null) }
    var activate by remember { mutableStateOf(false) }

    SheetTitle(if (template.id == 0L) "新建模板" else "编辑模板")
    OutlinedTextField(
        value = name, onValueChange = { name = it },
        enabled = !saving,
        label = { Text("模板名称") }, singleLine = true,
        modifier = Modifier.fillMaxWidth()
    )
    Text("节次时间（点击修改）", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurface, modifier = Modifier.padding(top = 10.dp))
    times.forEachIndexed { idx, t ->
        Row(
            modifier = Modifier.fillMaxWidth().padding(top = 6.dp).liquidGlass(AppShapes.chip)
                .clickable(enabled = !saving) { picking = t }
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("第${idx + 1}节", fontSize = 13.sp, modifier = Modifier.weight(1f), color = MaterialTheme.colorScheme.onSurface)
            Text(
                "${t.start.format(DateTimeFormatter.ofPattern("HH:mm"))} - ${t.end.format(DateTimeFormatter.ofPattern("HH:mm"))}",
                fontSize = 13.sp, color = MaterialTheme.colorScheme.primary
            )
        }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.padding(top = 10.dp)) {
        OutlinedButton(onClick = {
            times = times + SectionTime(times.size + 1, LocalTime.of(19, 30), LocalTime.of(20, 10))
        }, enabled = !saving, modifier = Modifier.weight(1f)) { Text("添加一节", fontSize = 13.sp) }
        OutlinedButton(onClick = {
            if (times.size > 1) times = times.dropLast(1)
        }, enabled = !saving, modifier = Modifier.weight(1f)) { Text("删除末节", fontSize = 13.sp) }
    }
    if (template.id != 0L) {
        TextButton(onClick = { onDelete(template.id) }, enabled = !saving, modifier = Modifier.padding(top = 6.dp)) {
            Icon(AppIcons.trash, contentDescription = null, tint = MaterialTheme.colorScheme.error, modifier = Modifier.height(16.dp))
            Text("删除模板", fontSize = 13.sp, color = MaterialTheme.colorScheme.error)
        }
    }
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 4.dp)) {
        Checkbox(checked = activate, onCheckedChange = { activate = it }, enabled = !saving)
        Text("保存后立即启用该模板", fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    error?.let { Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(top = 8.dp)) }
    Button(
        enabled = !saving,
        onClick = {
            onSave(template.copy(name = name.ifBlank { "未命名模板" }, times = times.mapIndexed { i, t -> t.copy(index = i + 1) }), activate)
        },
        modifier = Modifier.fillMaxWidth().padding(top = 10.dp).height(46.dp),
        shape = AppShapes.pill
    ) { Text(if (saving) "保存中…" else "保存", fontSize = 15.sp) }

    picking?.let { t ->
        val startState = rememberTimePickerState(t.start.hour, t.start.minute, is24Hour = true)
        val endState = rememberTimePickerState(t.end.hour, t.end.minute, is24Hour = true)
        AlertDialog(
            onDismissRequest = { picking = null },
            title = { Text("修改第 ${times.indexOf(t) + 1} 节时间") },
            text = {
                Column {
                    Text("开始", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    TimePicker(state = startState)
                    Text("结束", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    TimePicker(state = endState)
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    picking = null
                    times = times.map {
                        if (it == t) it.copy(
                            start = LocalTime.of(startState.hour, startState.minute),
                            end = LocalTime.of(endState.hour, endState.minute)
                        ) else it
                    }
                }) { Text("确定") }
            },
            dismissButton = { TextButton(onClick = { picking = null }) { Text("取消") } }
        )
    }
}

@Composable
private fun DisplayPage(state: com.yunshu.time.ui.timetable.TimetableUiState, vm: TimetableViewModel) {
    SheetTitle("显示设置")
    val cd = state.settings.cardDisplay
    ToggleRow(AppIcons.eye, "显示地点", null, cd.showLocation) { v -> vm.updateSettings { it.copy(cardDisplay = it.cardDisplay.copy(showLocation = v)) } }
    ToggleRow(AppIcons.info, "显示教师", null, cd.showTeacher) { v -> vm.updateSettings { it.copy(cardDisplay = it.cardDisplay.copy(showTeacher = v)) } }
    ToggleRow(AppIcons.pencil, "显示备注", null, cd.showRemark) { v -> vm.updateSettings { it.copy(cardDisplay = it.cardDisplay.copy(showRemark = v)) } }
    ToggleRow(AppIcons.calendar, "显示非本周课程", "灰虚线卡片提示其他周的课程", cd.showOtherWeek) { v -> vm.updateSettings { it.copy(cardDisplay = it.cardDisplay.copy(showOtherWeek = v)) } }
    ToggleRow(AppIcons.clock, "节次轴显示时间", null, state.settings.showTimeInfo) { v -> vm.updateSettings { it.copy(showTimeInfo = v) } }
    ToggleRow(
        AppIcons.tabCourse,
        "显示底部「上课 / 考试」切换栏",
        "手动收起切换栏后，可在这里重新显示",
        state.settings.homeTabBarVisible
    ) { v -> vm.setHomeTabBarVisible(v) }
    Text("格子间距：${state.settings.gridSpacing}", fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurface, modifier = Modifier.padding(top = 12.dp, bottom = 4.dp))
    Slider(
        value = state.settings.gridSpacing.toFloat(),
        onValueChange = { v -> vm.updateSettings { it.copy(gridSpacing = v.roundToInt().coerceIn(0, 20)) } },
        modifier = Modifier.fillMaxWidth().semantics { contentDescription = "格子间距" },
        valueRange = 0f..20f,
        steps = 19
    )
}

@Composable
private fun ReminderPage(state: com.yunshu.time.ui.timetable.TimetableUiState, vm: TimetableViewModel) {
    SheetTitle("课前提醒")
    val context = LocalContext.current
    var pendingNotificationSetting by rememberSaveable { mutableStateOf<String?>(null) }
    val permLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        val setting = pendingNotificationSetting
        pendingNotificationSetting = null
        vm.updateSettings {
            it.copy(reminder = when (setting) {
                "course" -> it.reminder.copy(enabled = granted)
                "summary" -> it.reminder.copy(nextDaySummaryEnabled = granted)
                else -> it.reminder
            })
        }
        if (!granted) android.widget.Toast.makeText(context, "未获得通知权限，提醒未开启", android.widget.Toast.LENGTH_SHORT).show()
    }
    fun requestNotifications(setting: String) {
        if (Build.VERSION.SDK_INT >= 33 && androidx.core.content.ContextCompat.checkSelfPermission(
                context, android.Manifest.permission.POST_NOTIFICATIONS
            ) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            pendingNotificationSetting = setting
            permLauncher.launch(android.Manifest.permission.POST_NOTIFICATIONS)
        } else {
            android.widget.Toast.makeText(context, "请先在系统设置中允许此应用发送通知", android.widget.Toast.LENGTH_LONG).show()
        }
    }
    ToggleRow(
        AppIcons.bell, "启用课前提醒",
        if (state.settings.reminder.enabled) "提前 ${state.settings.reminder.minutes} 分钟通知" else "未开启",
        state.settings.reminder.enabled
    ) { v ->
        if (v && ReminderScheduler.hasPermission(context).not()) {
            requestNotifications("course")
        } else {
            vm.updateSettings { it.copy(reminder = it.reminder.copy(enabled = v)) }
        }
    }
    if (state.settings.reminder.enabled) {
        Text("提前分钟", fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 8.dp, bottom = 4.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(5, 10, 15, 30, 60).forEach { m ->
                val active = state.settings.reminder.minutes == m
                Box(
                    modifier = Modifier.liquidGlass(AppShapes.pill, if (active) glassSelectionTint() else MaterialTheme.colorScheme.surface.copy(alpha = 0.25f), blurRadius = 8.dp)
                        .clickable { vm.updateSettings { it.copy(reminder = it.reminder.copy(minutes = m)) } }
                        .padding(horizontal = 14.dp, vertical = 6.dp)
                ) {
                    Text("${m}分", fontSize = 12.sp, color = if (active) Color.White else MaterialTheme.colorScheme.onSurface)
                }
            }
        }
    }
    ToggleRow(AppIcons.bell, "提醒至下一次上课", "通知在所提醒的课程开始时自动消失", state.settings.reminder.tomorrowEnabled) { v -> vm.updateSettings { it.copy(reminder = it.reminder.copy(tomorrowEnabled = v)) } }
    ToggleRow(AppIcons.bellSummary, "次日课程汇总", "每晚 21:00 推送明天课程概览", state.settings.reminder.nextDaySummaryEnabled) { v ->
        if (v && ReminderScheduler.hasPermission(context).not()) {
            requestNotifications("summary")
        } else {
            vm.updateSettings { it.copy(reminder = it.reminder.copy(nextDaySummaryEnabled = v)) }
        }
    }
}

@Composable
private fun WidgetPage(
    state: com.yunshu.time.ui.timetable.TimetableUiState,
    vm: TimetableViewModel
) {
    SheetTitle("桌面小组件")
    WidgetPinEntries()
    SectionTitle("2x2 显示模式")
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        listOf("next" to "下一节课", "list" to "今日列表").forEach { (mode, label) ->
            val active = state.settings.widgetDisplay.smallMode == mode
            Box(
                modifier = Modifier.liquidGlass(AppShapes.pill, if (active) glassSelectionTint() else MaterialTheme.colorScheme.surface.copy(alpha = 0.25f), blurRadius = 8.dp)
                    .clickable { vm.updateSettings { it.copy(widgetDisplay = it.widgetDisplay.copy(smallMode = mode)) } }
                    .padding(horizontal = 16.dp, vertical = 6.dp)
            ) { Text(label, fontSize = 12.sp, color = if (active) Color.White else MaterialTheme.colorScheme.onSurface) }
        }
    }
    StepperRow("列表最多课程数", "${state.settings.widgetDisplay.maxCourses}", { vm.updateSettings { it.copy(widgetDisplay = it.widgetDisplay.copy(maxCourses = (it.widgetDisplay.maxCourses - 1).coerceIn(3, 5))) } }, { vm.updateSettings { it.copy(widgetDisplay = it.widgetDisplay.copy(maxCourses = (it.widgetDisplay.maxCourses + 1).coerceIn(3, 5))) } })
}

@Composable
private fun SkinPage(state: com.yunshu.time.ui.timetable.TimetableUiState, vm: TimetableViewModel) {
    SheetTitle("个性换肤")
    val saving by vm.backgroundSaving.collectAsState()
    val pickLauncher = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) {
            vm.setCustomBackground(uri)
        }
    }
    SettingEntry(
        AppIcons.image, "选择背景图",
        "从相册选择图片作为课表背景",
        onClick = if (saving) null else ({ pickLauncher.launch(androidx.activity.result.PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) })
    )
    if (saving) Text("正在设置背景…", color = MaterialTheme.colorScheme.onSurfaceVariant)
    if (state.settings.customBgImage.isNotBlank()) {
        SettingEntry(AppIcons.trash, "恢复默认背景", "当前已使用自定义背景", onClick = if (saving) null else ({ vm.clearCustomBackground() }))
    }
    if (state.settings.backgroundHistory.isNotEmpty()) {
        SectionTitle("历史背景（最多 10 条）")
        state.settings.backgroundHistory.forEachIndexed { i, path ->
            SettingEntry(
                AppIcons.image, "背景 ${i + 1}",
                path.substringAfterLast("/"),
                onClick = if (saving) null else ({ vm.useCustomBackground(path) })
            )
        }
    }
}

@Composable
private fun SyncPage(
    state: com.yunshu.time.ui.timetable.TimetableUiState,
    vm: TimetableViewModel,
    onNavigateLogin: () -> Unit,
    requestCloudRestore: Boolean,
    onCloudRestoreRequestHandled: () -> Unit
) {
    SheetTitle("云同步与备份")
    val auth = state.auth
    val status by vm.syncStatus.collectAsState()
    val busy by vm.cloudBusy.collectAsState()
    var confirmRestore by rememberSaveable { mutableStateOf(false) }
    var confirmLocalRecovery by rememberSaveable { mutableStateOf(false) }
    var showHistory by remember(auth) { mutableStateOf(false) }
    var history by remember(auth) { mutableStateOf<Result<List<Long>>?>(null) }
    var selectedHistory by remember(auth) { mutableStateOf<Long?>(null) }
    LaunchedEffect(showHistory, auth) {
        if (showHistory) {
            history = null
            history = vm.listCloudHistory()
        }
    }
    var confirmOverwrite by remember { mutableStateOf<Long?>(null) }
    var confirmLogoutAll by remember(auth.token) { mutableStateOf(false) }
    var exportToken by remember { mutableStateOf<String?>(null) }
    val exportAccount = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        val token = exportToken
        exportToken = null
        if (uri != null && token != null) vm.exportAccount(uri, token)
    }
    LaunchedEffect(requestCloudRestore, auth.isLoggedIn, busy) {
        if (requestCloudRestore && auth.isLoggedIn && !busy) {
            onCloudRestoreRequestHandled()
            confirmRestore = true
        }
    }
    if (auth.isLoggedIn) {
        SettingEntry(
            AppIcons.info, "已登录：${auth.userName}",
            "uid ${auth.uid}",
            trailing = {
                TextButton(onClick = { vm.logout(); }, enabled = !busy) {
                    Icon(AppIcons.logout, contentDescription = "退出", modifier = Modifier.height(16.dp))
                    Text("退出", fontSize = 12.sp)
                }
            }
        )
        CampusBindingEntry(auth)
        EmailBindingEntry(auth)
        SettingEntry(AppIcons.download, "导出账号数据", "保存个人资料、绑定邮箱和当前云备份",
            onClick = if (busy || exportToken != null) null else ({
                exportToken = auth.token
                exportAccount.launch("breeze-account.json")
            }))
        SettingEntry(AppIcons.logout, "退出全部设备", "其他设备也需要重新登录",
            onClick = if (busy) null else ({ confirmLogoutAll = true }))
        if (confirmLogoutAll) {
            AlertDialog(
                onDismissRequest = { confirmLogoutAll = false },
                title = { Text("退出全部设备？") },
                text = { Text("所有设备（包括本机）都需要重新登录。本机课表仍可离线使用。") },
                confirmButton = {
                    TextButton(onClick = {
                        confirmLogoutAll = false
                        vm.logout(allDevices = true, expectedToken = auth.token)
                    }) { Text("退出全部设备") }
                },
                dismissButton = { TextButton(onClick = { confirmLogoutAll = false }) { Text("取消") } }
            )
        }
        ToggleRow(
            AppIcons.upload, "自动同步",
            "修改后 3 秒自动备份到云端（冲突时提醒）",
            state.settings.autoSyncEnabled
        ) { vm.updateSettings { it.copy(autoSyncEnabled = !it.autoSyncEnabled) } }
        SettingEntry(AppIcons.upload, "立即备份", "手动上传当前课表到云端", onClick = if (busy) null else ({ vm.syncNow() }))
        SettingEntry(AppIcons.download, "从云端恢复", "用云端备份覆盖本地课表", onClick = if (busy) null else ({ confirmRestore = true }))
        SettingEntry(AppIcons.download, "历史备份", "查看并恢复之前的云端版本", onClick = if (busy) null else ({ showHistory = true }))
        if (busy) Text("正在处理，请稍候…", modifier = Modifier.padding(top = 12.dp))
        when (val result = status) {
            is CloudRepository.SyncEvent.Synced -> Text("最近备份成功", modifier = Modifier.padding(top = 12.dp))
            is CloudRepository.SyncEvent.Failure -> Text("备份失败：${result.message}", color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(top = 12.dp))
            is CloudRepository.SyncEvent.Conflict -> {
                Text("云端课表已更新，备份未覆盖云端", color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(top = 12.dp))
                TextButton(enabled = !busy && result.cloudUpdatedAt > 0, onClick = { confirmOverwrite = result.cloudUpdatedAt }) {
                    Text("使用本地覆盖云端")
                }
            }
            null -> Unit
        }
    } else {
        SettingEntry(
            AppIcons.info,
            if (auth.sessionExpired) "登录已失效" else "未登录",
            if (auth.sessionExpired) "请重新登录后使用云同步与备份" else "登录后可使用云同步、口令分享、教务导入等云端功能"
        ) { onNavigateLogin() }
    }
    SettingEntry(AppIcons.download, "替换前的本机课表", "恢复上次覆盖前的课程和学期设置", onClick = if (busy) null else ({ confirmLocalRecovery = true }))
    if (confirmLocalRecovery) {
        AlertDialog(
            onDismissRequest = { confirmLocalRecovery = false },
            title = { Text("恢复替换前的本机课表") },
            text = { Text("将替换当前课程、作息和学期设置，并关闭自动云备份。") },
            confirmButton = { TextButton(enabled = !busy, onClick = {
                confirmLocalRecovery = false
                vm.restoreLocalRecovery()
            }) { Text("确认恢复") } },
            dismissButton = { TextButton(onClick = { confirmLocalRecovery = false }) { Text("取消") } }
        )
    }
    if (confirmRestore) {
        AlertDialog(
            onDismissRequest = { confirmRestore = false },
            title = { Text("从云端恢复") },
            text = { Text("将用云端课程、时间模板和学期设置覆盖本地课表。未备份的本地修改会丢失。") },
            confirmButton = { TextButton(onClick = { confirmRestore = false; vm.restoreFromCloud() }) { Text("确认恢复") } },
            dismissButton = { TextButton(onClick = { confirmRestore = false }) { Text("取消") } }
        )
    }
    if (showHistory && auth.isLoggedIn) {
        AlertDialog(
            onDismissRequest = { showHistory = false },
            title = { Text("历史备份") },
            text = {
                val result = history
                Column {
                    if (result == null) Text("正在读取历史备份…")
                    else result.fold(onSuccess = { versions ->
                        if (versions.isEmpty()) Text("暂无历史备份")
                        for (version in versions) {
                            TextButton(enabled = !busy, onClick = {
                                selectedHistory = version
                                showHistory = false
                            }) { Text(cloudBackupTime(version)) }
                        }
                    }, onFailure = { Text(it.message ?: "读取历史备份失败") })
                }
            },
            confirmButton = { TextButton(onClick = { showHistory = false }) { Text("关闭") } }
        )
    }
    selectedHistory?.let { version ->
        AlertDialog(
            onDismissRequest = { selectedHistory = null },
            title = { Text("恢复历史备份") },
            text = { Text("将用 ${cloudBackupTime(version)} 的课程、时间模板和学期设置覆盖本地课表。未备份的本地修改会丢失。") },
            confirmButton = { TextButton(enabled = !busy, onClick = {
                selectedHistory = null
                vm.restoreFromCloud(version, auth)
            }) { Text("确认恢复") } },
            dismissButton = { TextButton(onClick = { selectedHistory = null }) { Text("取消") } }
        )
    }
    confirmOverwrite?.let { version ->
        AlertDialog(
            onDismissRequest = { confirmOverwrite = null },
            title = { Text("使用本地覆盖云端") },
            text = { Text("这会用当前本地课表替换已更新的云端备份。云端再次变化时将重新提示冲突。") },
            confirmButton = { TextButton(onClick = { confirmOverwrite = null; vm.overwriteCloud(version) }) { Text("确认覆盖") } },
            dismissButton = { TextButton(onClick = { confirmOverwrite = null }) { Text("取消") } }
        )
    }
}

private fun cloudBackupTime(version: Long): String = java.text.DateFormat.getDateTimeInstance()
    .format(java.util.Date(version * 1_000L))

@Composable
private fun ExportPage(state: com.yunshu.time.ui.timetable.TimetableUiState, vm: TimetableViewModel, exportCourses: List<Course>?, onExportIcs: (Boolean) -> Unit) {
    SheetTitle("导出")
    val context = LocalContext.current
    val appName = com.yunshu.time.ui.components.LocalAppConfig.current.name
    val albumName = com.yunshu.time.ui.components.LocalAppConfig.current.albumName
    val exporting by vm.exportBusy.collectAsState()
    val currentExportIcs by androidx.compose.runtime.rememberUpdatedState(onExportIcs)
    var pendingCalendarScope by rememberSaveable { mutableStateOf<Boolean?>(null) }
    var pendingImagePermission by rememberSaveable { mutableStateOf(false) }
    val busy = exporting || pendingCalendarScope != null || pendingImagePermission

    fun hasPermission(permission: String): Boolean = androidx.core.content.ContextCompat.checkSelfPermission(
        context, permission
    ) == android.content.pm.PackageManager.PERMISSION_GRANTED

    fun exportCalendar(onlyThisWeek: Boolean) {
        vm.exportCalendar(onlyThisWeek, exportCourses) { ok, count ->
            when {
                !ok -> {
                    android.widget.Toast.makeText(context, "系统日历写入未完成，改为导出 ICS 文件", android.widget.Toast.LENGTH_LONG).show()
                    currentExportIcs(onlyThisWeek)
                }
                count == 0 -> android.widget.Toast.makeText(context, "所选范围没有可导出的未来课程", android.widget.Toast.LENGTH_LONG).show()
                else -> android.widget.Toast.makeText(context, "已同步 $count 条日程（重复导出会更新已有日程）", android.widget.Toast.LENGTH_LONG).show()
            }
        }
    }

    val calendarPermissions = arrayOf(android.Manifest.permission.READ_CALENDAR, android.Manifest.permission.WRITE_CALENDAR)
    val calendarPermissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        val onlyThisWeek = pendingCalendarScope
        pendingCalendarScope = null
        if (onlyThisWeek != null) {
            if (calendarPermissions.all { hasPermission(it) }) exportCalendar(onlyThisWeek)
            else {
                android.widget.Toast.makeText(context, "未获得日历读写权限，改为导出 ICS 文件", android.widget.Toast.LENGTH_LONG).show()
                currentExportIcs(onlyThisWeek)
            }
        }
    }
    val imagePermissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        val requested = pendingImagePermission
        pendingImagePermission = false
        if (requested) {
            if (granted && hasPermission(android.Manifest.permission.WRITE_EXTERNAL_STORAGE)) vm.exportCurrentWeekImage(exportCourses)
            else android.widget.Toast.makeText(context, "未获得存储权限，未保存图片", android.widget.Toast.LENGTH_LONG).show()
        }
    }
    SettingEntry(AppIcons.image, "导出当前周课表图片", "保存到相册「${albumName}」目录", onClick = if (busy) null else ({
        if (Build.VERSION.SDK_INT <= Build.VERSION_CODES.P && !hasPermission(android.Manifest.permission.WRITE_EXTERNAL_STORAGE)) {
            pendingImagePermission = true
            try {
                imagePermissionLauncher.launch(android.Manifest.permission.WRITE_EXTERNAL_STORAGE)
            } catch (_: Exception) {
                pendingImagePermission = false
                android.widget.Toast.makeText(context, "无法请求存储权限，未保存图片", android.widget.Toast.LENGTH_LONG).show()
            }
        } else vm.exportCurrentWeekImage(exportCourses)
    }))

    var calendarScopeDialog by remember { mutableStateOf(false) }
    SettingEntry(AppIcons.event, "导出系统日历", "写入本地日历「${appName}」，失败时生成 .ics 文件", onClick = if (busy) null else ({ calendarScopeDialog = true }))
    if (exporting) Text("正在导出，请稍候…", modifier = Modifier.padding(top = 12.dp))

    if (calendarScopeDialog) {
        var onlyThisWeek by remember { mutableStateOf(false) }
        val preview by androidx.compose.runtime.produceState<Result<Int>?>(
            null, onlyThisWeek, state.displayedWeek, state.activeTemplate, state.settings, exportCourses ?: state.effectiveCourses
        ) {
            value = null
            value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
                runCatching {
                    com.yunshu.time.calendar.CalendarExporter.countPending(
                        exportCourses ?: state.effectiveCourses, state.activeTemplate, state.settings,
                        if (onlyThisWeek) state.displayedWeek..state.displayedWeek else null
                    )
                }
            }
        }
        val count = preview?.getOrNull() ?: 0
        AlertDialog(
            onDismissRequest = { calendarScopeDialog = false },
            title = { Text("导出系统日历") },
            text = {
                Column {
                    Text("将把课程按节次时间写入系统日历（上限 400 条）。")
                    Text(when {
                        preview == null -> "正在计算可导出的日程…"
                        preview?.isFailure == true -> preview?.exceptionOrNull()?.message ?: "无法导出，请检查学期与节次设置"
                        count == 0 -> "所选范围没有可导出的未来课程"
                        else -> "本次同步 $count 条日程，重复导出会更新已有日程。"
                    })
                    Spacer(Modifier.height(8.dp))
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.toggleable(
                        value = onlyThisWeek, role = Role.Checkbox, onValueChange = { onlyThisWeek = it }
                    )) {
                        Checkbox(checked = onlyThisWeek, onCheckedChange = null)
                        Text("仅导出当前周（第${state.displayedWeek}周）", fontSize = 13.sp)
                    }
                }
            },
            confirmButton = {
                TextButton(enabled = !busy && preview?.isSuccess == true && count > 0, onClick = {
                    calendarScopeDialog = false
                    if (calendarPermissions.all { hasPermission(it) }) exportCalendar(onlyThisWeek)
                    else {
                        pendingCalendarScope = onlyThisWeek
                        try {
                            calendarPermissionLauncher.launch(calendarPermissions)
                        } catch (_: Exception) {
                            pendingCalendarScope = null
                            android.widget.Toast.makeText(context, "无法请求日历权限，改为导出 ICS 文件", android.widget.Toast.LENGTH_LONG).show()
                            currentExportIcs(onlyThisWeek)
                        }
                    }
                }) { Text("开始导出") }
            },
            dismissButton = { TextButton(onClick = { calendarScopeDialog = false }) { Text("取消") } }
        )
    }
}
