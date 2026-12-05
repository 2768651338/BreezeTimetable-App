package com.yunshu.time

import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.os.Bundle
import com.yunshu.time.data.datastore.AppThemeMode
import com.yunshu.time.data.datastore.SettingsStore
import javax.inject.Inject
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.yunshu.time.data.model.Course
import com.yunshu.time.navigation.BackAnimationPreferences
import com.yunshu.time.performance.StartupPerformanceViewModel
import com.yunshu.time.ui.clock.CourseClockScreen
import com.yunshu.time.ui.edu.EduImportScreen
import com.yunshu.time.ui.components.GlassButton
import com.yunshu.time.ui.login.LoginScreen
import com.yunshu.time.ui.settings.SettingsPage
import com.yunshu.time.ui.settings.SettingsPageScreen
import com.yunshu.time.ui.theme.AppIcons
import com.yunshu.time.ui.theme.PageBackground
import com.yunshu.time.ui.theme.YunshuTimeTheme
import com.yunshu.time.ui.timetable.TimetableUiState
import com.yunshu.time.ui.timetable.TimetableViewModel
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import java.io.File
import java.util.UUID

enum class NativePage { LOGIN, CLOCK, EDU, SETTINGS }

/** 完整页面使用独立窗口；按本机偏好选择系统窗口动画或系统手势驱动的兼容动画。 */
@AndroidEntryPoint
open class NativePageActivity : ComponentActivity() {
    @Inject lateinit var settingsStore: SettingsStore
    private val performancePreferences: StartupPerformanceViewModel by viewModels()
    private val timetable: TimetableViewModel by viewModels()
    private var exportSnapshotName: String? = null
    protected var clockLocked by mutableStateOf(false)
        private set
    private val clockBackBlocker = object : OnBackPressedCallback(false) {
        override fun handleOnBackPressed() { }
    }

    private fun updateClockLock(locked: Boolean) {
        clockLocked = locked
        clockBackBlocker.isEnabled = locked
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val page = NativePage.entries.firstOrNull { it.name == intent.getStringExtra(EXTRA_PAGE) }
        val settingsPage = SettingsPage.entries.firstOrNull { it.name == intent.getStringExtra(EXTRA_SETTINGS_PAGE) }
        if (page == null || (page == NativePage.SETTINGS && settingsPage == null)) {
            finish()
            return
        }
        exportSnapshotName = intent.getStringExtra(EXTRA_EXPORT_SNAPSHOT)
        updateClockLock(page == NativePage.CLOCK && savedInstanceState?.getBoolean("course_clock_locked") == true)
        onBackPressedDispatcher.addCallback(this, clockBackBlocker)
        setContent {
            val preferences by performancePreferences.preferences.collectAsStateWithLifecycle()
            val themeMode by settingsStore.themeMode.collectAsStateWithLifecycle(initialValue = AppThemeMode.SYSTEM)
            YunshuTimeTheme(themeMode = themeMode, performanceMode = preferences?.performanceMode ?: true) {
                Surface(Modifier.fillMaxSize()) {
                    when (page) {
                        NativePage.LOGIN -> LoginScreen(onBack = ::finish)
                        NativePage.CLOCK -> CourseSnapshot { courses ->
                            CourseClockScreen(
                                onExit = { if (!clockLocked) finish() },
                                locked = clockLocked,
                                onLockChanged = ::updateClockLock,
                                coursesOverride = courses
                            )
                        }
                        NativePage.EDU -> EduImportGate()
                        NativePage.SETTINGS -> CourseSnapshot { courses -> SettingsContent(checkNotNull(settingsPage), courses) }
                    }
                }
            }
        }
    }

    @Composable
    private fun EduImportGate() {
        ObserveMessages()
        val auth by timetable.uiState.collectAsStateWithLifecycle()
        if (!auth.isLoggedIn) {
            // 登录页登录成功后自动 finish 回到本页，auth 变为已登录时这里会直接换成导入界面。
            EduLoginRequiredScreen(
                onExit = ::finish,
                onGoLogin = { startActivity(Intent(this, pageClass(this)).putExtra(EXTRA_PAGE, NativePage.LOGIN.name)) }
            )
        } else {
            EduImportScreen(onExit = ::finish, onImported = { finish() }, vm = timetable)
        }
    }

    @Composable
    private fun EduLoginRequiredScreen(onExit: () -> Unit, onGoLogin: () -> Unit) {
        PageBackground(Modifier.fillMaxSize()) {
            Column(Modifier.fillMaxSize().statusBarsPadding()) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(onClick = onExit) {
                        Icon(AppIcons.arrowBack, contentDescription = "返回", tint = MaterialTheme.colorScheme.onSurface)
                    }
                    Text(
                        "教务导入",
                        fontSize = 16.sp,
                        fontWeight = FontWeight(600),
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Column(
                        modifier = Modifier.padding(horizontal = 32.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(
                            AppIcons.lock,
                            contentDescription = null,
                            modifier = Modifier.size(44.dp),
                            tint = MaterialTheme.colorScheme.primary
                        )
                        Text(
                            "需要登录",
                            fontSize = 18.sp,
                            fontWeight = FontWeight(600),
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            "教务导入需要登录云枢账号，登录后才能解析并保存课表。登录成功后会自动继续进入教务导入。",
                            fontSize = 13.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center
                        )
                        GlassButton(onClick = onGoLogin, modifier = Modifier.padding(top = 6.dp)) { Text("去登录") }
                    }
                }
            }
        }
    }

    @Composable
    private fun ObserveMessages() {
        LaunchedEffect(timetable) {
            timetable.events.collect { event ->
                if (event is TimetableViewModel.Event.Toast) {
                    Toast.makeText(this@NativePageActivity, event.message, Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    @Composable
    private fun CourseSnapshot(content: @Composable (List<Course>?) -> Unit) {
        // 跨窗口保留伙伴课程上下文，避免时钟或导出误用本人的课程。
        var exportCourses by remember { mutableStateOf<List<Course>?>(null) }
        var snapshotReady by remember { mutableStateOf(exportSnapshotName == null) }
        LaunchedEffect(exportSnapshotName) {
            val name = exportSnapshotName ?: return@LaunchedEffect
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val file = exportSnapshotFile(this@NativePageActivity, name)
                    Json.decodeFromString(ListSerializer(Course.serializer()), file.readText())
                }
            }
            result.onSuccess { exportCourses = it; snapshotReady = true }.onFailure {
                Toast.makeText(this@NativePageActivity, "页面课程内容已失效，请重新打开页面", Toast.LENGTH_LONG).show()
                finish()
            }
        }
        if (snapshotReady) content(exportCourses)
        else Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
    }

    @Composable
    private fun SettingsContent(page: SettingsPage, exportCourses: List<Course>?) {
        ObserveMessages()
        val state by timetable.uiState.collectAsStateWithLifecycle()
        var requestCloudRestore by rememberSaveable { mutableStateOf(intent.getBooleanExtra(EXTRA_REQUEST_CLOUD_RESTORE, false)) }
        val requestedWeek = intent.getIntExtra(EXTRA_WEEK, 1).coerceIn(1, 52)
        LaunchedEffect(state.loading, state.settings.maxWeek) {
            if (!state.loading) timetable.setDisplayedWeek(requestedWeek.coerceAtMost(state.settings.maxWeek))
        }
        val scope = rememberCoroutineScope()
        var openingPage by remember { mutableStateOf(false) }
        val settingsPageLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            val action = result.data?.getStringExtra(EXTRA_ACTION)
            if (result.resultCode == RESULT_OK && action in setOf(ACTION_SHARE_OPTIONS, ACTION_SHARE_IMPORT)) {
                closeWithAction(checkNotNull(action))
            }
        }
        DisposableEffect(Unit) {
            val observer = LifecycleEventObserver { _, event ->
                if (event == Lifecycle.Event.ON_RESUME) openingPage = false
            }
            lifecycle.addObserver(observer)
            onDispose { lifecycle.removeObserver(observer) }
        }
        fun navigate(action: suspend () -> Unit) {
            if (openingPage) return
            openingPage = true
            scope.launch {
                try { action() }
                catch (e: CancellationException) { openingPage = false; throw e }
                catch (_: Exception) {
                    openingPage = false
                    Toast.makeText(this@NativePageActivity, "页面打开失败，请重试", Toast.LENGTH_LONG).show()
                }
            }
        }

        var pendingIcsFile by rememberSaveable { mutableStateOf<String?>(null) }
        var preparingIcs by remember { mutableStateOf(false) }
        val launcher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/calendar")) { uri ->
            val fileName = pendingIcsFile
            pendingIcsFile = null
            if (fileName != null) timetable.finishIcsExport(fileName, uri)
        }
        if (state.loading || state.displayedWeek != requestedWeek.coerceAtMost(state.settings.maxWeek)) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
            return
        }
        SettingsPageScreen(
            page = page,
            state = state,
            vm = timetable,
            templateId = intent.getLongExtra(EXTRA_TEMPLATE_ID, 0L),
            exportCourses = exportCourses,
            requestCloudRestore = requestCloudRestore,
            onCloudRestoreRequestHandled = { requestCloudRestore = false },
            onBack = ::finish,
            onNavigateLogin = { navigate { open(this, NativePage.LOGIN) } },
            onNavigateClock = { navigate { openClock(this, exportCourses) } },
            onNavigateEduImport = { open(this, NativePage.EDU) },
            onShareOptions = { closeWithAction(ACTION_SHARE_OPTIONS) },
            onShareImport = { closeWithAction(ACTION_SHARE_IMPORT) },
            onOpenPage = { destination ->
                navigate {
                    val selected = if (exportCourses == null) state else state.copy(partnerView = true, partnerCourses = exportCourses)
                    val pageIntent = prepareSettingsIntent(this, destination, selected)
                    var launched = false
                    try {
                        if (lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) {
                            settingsPageLauncher.launch(pageIntent)
                            launched = true
                        }
                    } finally { if (!launched) discardSnapshot(this, pageIntent) }
                }
            },
            onEditTemplate = { template ->
                startActivity(settingsIntent(this, SettingsPage.SCHEDULE_EDIT, state.displayedWeek, template.id))
            },
            onExportIcs = { onlyCurrentWeek ->
                if (!preparingIcs && pendingIcsFile == null) {
                    preparingIcs = true
                    timetable.prepareIcsExport(onlyCurrentWeek, exportCourses) { fileName ->
                        preparingIcs = false
                        if (fileName != null) {
                            if (lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) {
                                pendingIcsFile = fileName
                                try {
                                    launcher.launch("yunshu_timetable.ics")
                                } catch (_: android.content.ActivityNotFoundException) {
                                    pendingIcsFile = null
                                    timetable.finishIcsExport(fileName, null)
                                    Toast.makeText(this, "系统文件选择器不可用", Toast.LENGTH_LONG).show()
                                }
                            } else timetable.finishIcsExport(fileName, null)
                        }
                    }
                }
            }
        )
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putBoolean("course_clock_locked", clockLocked)
        super.onSaveInstanceState(outState)
    }

    override fun onDestroy() {
        if (isFinishing) exportSnapshotName?.let { name ->
            runCatching { exportSnapshotFile(this, name).delete() }
        }
        super.onDestroy()
    }

    private fun closeWithAction(action: String) {
        setResult(RESULT_OK, Intent().putExtra(EXTRA_ACTION, action))
        finish()
    }

    companion object {
        const val EXTRA_ACTION = "settings_action"
        const val ACTION_SHARE_OPTIONS = "share_options"
        const val ACTION_SHARE_IMPORT = "share_import"
        private const val EXTRA_PAGE = "native_page"
        private const val EXTRA_SETTINGS_PAGE = "settings_page"
        private const val EXTRA_WEEK = "displayed_week"
        private const val EXTRA_TEMPLATE_ID = "template_id"
        private const val EXTRA_EXPORT_SNAPSHOT = "export_snapshot"
        private const val EXTRA_REQUEST_CLOUD_RESTORE = "request_cloud_restore"

        fun open(context: Context, page: NativePage) {
            context.startActivity(Intent(context, pageClass(context)).putExtra(EXTRA_PAGE, page.name))
        }

        suspend fun openSettings(context: Context, page: SettingsPage, state: TimetableUiState) {
            val intent = prepareSettingsIntent(context, page, state)
            var launched = false
            try {
                val activity = findActivity(context)
                if (activity?.lifecycle?.currentState?.isAtLeast(Lifecycle.State.RESUMED) == true) {
                    context.startActivity(intent)
                    launched = true
                }
            } finally {
                if (!launched) discardSnapshot(context, intent)
            }
        }

        suspend fun createSettingsMenuIntent(context: Context, state: TimetableUiState): Intent =
            prepareSettingsIntent(context, SettingsPage.MENU, state)

        /** 直达设置子页，供首页等入口一键跳到具体设置项。 */
        suspend fun createSettingsIntent(context: Context, page: SettingsPage, state: TimetableUiState): Intent =
            prepareSettingsIntent(context, page, state)

        fun createCloudRestoreIntent(context: Context, week: Int): Intent =
            settingsIntent(context, SettingsPage.SYNC, week).putExtra(EXTRA_REQUEST_CLOUD_RESTORE, true)

        private suspend fun prepareSettingsIntent(context: Context, page: SettingsPage, state: TimetableUiState): Intent {
            val intent = settingsIntent(context, page, state.displayedWeek)
            if (state.partnerView && page in setOf(SettingsPage.MENU, SettingsPage.TIMETABLE, SettingsPage.APPEARANCE,
                    SettingsPage.IMPORT_SHARE, SettingsPage.TOOLS, SettingsPage.DATA, SettingsPage.EXPORT)) {
                attachSnapshot(context, intent, state.effectiveCourses)
            }
            return intent
        }

        private suspend fun attachSnapshot(context: Context, intent: Intent, courses: List<Course>) {
            val file = File(context.cacheDir, "navigation_exports/${UUID.randomUUID()}.json")
            var ready = false
            try {
                withContext(Dispatchers.IO) {
                    check(file.parentFile!!.isDirectory || file.parentFile!!.mkdirs())
                    file.writeText(Json.encodeToString(ListSerializer(Course.serializer()), courses))
                }
                intent.putExtra(EXTRA_EXPORT_SNAPSHOT, file.name)
                ready = true
            } finally { if (!ready) file.delete() }
        }

        private suspend fun openClock(context: Context, courses: List<Course>?) {
            val intent = Intent(context, pageClass(context)).putExtra(EXTRA_PAGE, NativePage.CLOCK.name)
            if (courses != null) attachSnapshot(context, intent, courses)
            var launched = false
            try {
                if (findActivity(context)?.lifecycle?.currentState?.isAtLeast(Lifecycle.State.RESUMED) == true) {
                    context.startActivity(intent)
                    launched = true
                }
            } finally { if (!launched) discardSnapshot(context, intent) }
        }

        fun discardSnapshot(context: Context, intent: Intent) {
            intent.getStringExtra(EXTRA_EXPORT_SNAPSHOT)?.let { name ->
                runCatching { exportSnapshotFile(context, name).delete() }
            }
        }

        private fun settingsIntent(context: Context, page: SettingsPage, week: Int, templateId: Long = 0L) =
            Intent(context, pageClass(context))
                .putExtra(EXTRA_PAGE, NativePage.SETTINGS.name)
                .putExtra(EXTRA_SETTINGS_PAGE, page.name)
                .putExtra(EXTRA_WEEK, week)
                .putExtra(EXTRA_TEMPLATE_ID, templateId)

        private fun pageClass(context: Context): Class<out NativePageActivity> =
            if (BackAnimationPreferences.useCompatibility(context)) CompatiblePageActivity::class.java
            else NativePageActivity::class.java

        private fun exportSnapshotFile(context: Context, name: String): File {
            val dir = File(context.cacheDir, "navigation_exports").canonicalFile
            val file = File(dir, name).canonicalFile
            require(file.parentFile == dir && file.extension == "json") { "无效的导出快照" }
            return file
        }

        private tailrec fun findActivity(context: Context): ComponentActivity? = when (context) {
            is ComponentActivity -> context
            is ContextWrapper -> findActivity(context.baseContext)
            else -> null
        }
    }
}
