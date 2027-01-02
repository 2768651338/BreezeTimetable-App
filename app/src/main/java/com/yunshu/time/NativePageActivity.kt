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
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Surface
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
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.yunshu.time.data.model.Course
import com.yunshu.time.navigation.BackAnimationPreferences
import com.yunshu.time.performance.StartupPerformanceViewModel
import com.yunshu.time.ui.clock.CourseClockScreen
import com.yunshu.time.ui.edu.EduImportScreen
import com.yunshu.time.ui.settings.SettingsPage
import com.yunshu.time.ui.settings.SettingsPageScreen
import com.yunshu.time.ui.theme.AppIcons
import com.yunshu.time.ui.theme.YunshuTimeTheme
import com.yunshu.time.ui.timetable.TimetableUiState
import com.yunshu.time.ui.timetable.TimetableViewModel
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

enum class NativePage { CLOCK, EDU, SETTINGS }

/** 完整页面使用独立窗口；按本机偏好选择系统窗口动画或系统手势驱动的兼容动画。 */
@AndroidEntryPoint
open class NativePageActivity : ComponentActivity() {
    @Inject lateinit var settingsStore: SettingsStore
    private val performancePreferences: StartupPerformanceViewModel by viewModels()
    private val timetable: TimetableViewModel by viewModels()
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
        updateClockLock(page == NativePage.CLOCK && savedInstanceState?.getBoolean("course_clock_locked") == true)
        onBackPressedDispatcher.addCallback(this, clockBackBlocker)
        setContent {
            val preferences by performancePreferences.preferences.collectAsStateWithLifecycle()
            val themeMode by settingsStore.themeMode.collectAsStateWithLifecycle(initialValue = AppThemeMode.SYSTEM)
            YunshuTimeTheme(
                themeMode = themeMode,
                performanceMode = preferences?.performanceMode ?: true
            ) {
                Surface(Modifier.fillMaxSize()) {
                    when (page) {
                        NativePage.CLOCK -> {
                            CourseClockScreen(
                                onExit = { if (!clockLocked) finish() },
                                locked = clockLocked,
                                onLockChanged = ::updateClockLock
                            )
                        }
                        NativePage.EDU -> EduImportGate()
                        NativePage.SETTINGS -> SettingsContent(checkNotNull(settingsPage), exportCourses = null)
                    }
                }
            }
        }
    }

    @Composable
    private fun EduImportGate() {
        ObserveMessages()
        EduImportScreen(onExit = ::finish, onImported = { finish() }, vm = timetable)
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
    private fun SettingsContent(page: SettingsPage, exportCourses: List<Course>?) {
        ObserveMessages()
        val state by timetable.uiState.collectAsStateWithLifecycle()
        val requestedWeek = intent.getIntExtra(EXTRA_WEEK, 1).coerceIn(1, 52)
        LaunchedEffect(state.loading, state.settings.maxWeek) {
            if (!state.loading) timetable.setDisplayedWeek(requestedWeek.coerceAtMost(state.settings.maxWeek))
        }
        val scope = rememberCoroutineScope()
        var openingPage by remember { mutableStateOf(false) }
        val settingsPageLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            val action = result.data?.getStringExtra(EXTRA_ACTION)
            if (result.resultCode == RESULT_OK && action == ACTION_FILE_IMPORT) {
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
            onBack = ::finish,
            onNavigateClock = { navigate { openClock(this) } },
            onNavigateEduImport = { open(this, NativePage.EDU) },
            onFileImport = { closeWithAction(ACTION_FILE_IMPORT) },
            onOpenPage = { destination ->
                navigate {
                    val pageIntent = prepareSettingsIntent(this, destination, state)
                    if (lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) settingsPageLauncher.launch(pageIntent)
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

    private fun closeWithAction(action: String) {
        setResult(RESULT_OK, Intent().putExtra(EXTRA_ACTION, action))
        finish()
    }

    companion object {
        const val EXTRA_ACTION = "settings_action"
        const val ACTION_FILE_IMPORT = "file_import"
        private const val EXTRA_PAGE = "native_page"
        private const val EXTRA_SETTINGS_PAGE = "settings_page"
        private const val EXTRA_WEEK = "displayed_week"
        private const val EXTRA_TEMPLATE_ID = "template_id"

        fun open(context: Context, page: NativePage) {
            context.startActivity(Intent(context, pageClass(context)).putExtra(EXTRA_PAGE, page.name))
        }

        suspend fun openSettings(context: Context, page: SettingsPage, state: TimetableUiState) {
            val intent = prepareSettingsIntent(context, page, state)
            val activity = findActivity(context)
            if (activity?.lifecycle?.currentState?.isAtLeast(Lifecycle.State.RESUMED) == true) context.startActivity(intent)
        }

        suspend fun createSettingsMenuIntent(context: Context, state: TimetableUiState): Intent =
            prepareSettingsIntent(context, SettingsPage.MENU, state)

        /** 直达设置子页，供首页等入口一键跳到具体设置项。 */
        suspend fun createSettingsIntent(context: Context, page: SettingsPage, state: TimetableUiState): Intent =
            prepareSettingsIntent(context, page, state)

        private suspend fun prepareSettingsIntent(context: Context, page: SettingsPage, state: TimetableUiState): Intent =
            settingsIntent(context, page, state.displayedWeek)

        private suspend fun openClock(context: Context) {
            if (findActivity(context)?.lifecycle?.currentState?.isAtLeast(Lifecycle.State.RESUMED) == true) {
                context.startActivity(Intent(context, pageClass(context)).putExtra(EXTRA_PAGE, NativePage.CLOCK.name))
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

        private tailrec fun findActivity(context: Context): ComponentActivity? = when (context) {
            is ComponentActivity -> context
            is ContextWrapper -> findActivity(context.baseContext)
            else -> null
        }
    }
}
