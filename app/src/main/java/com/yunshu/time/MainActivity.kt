package com.yunshu.time

import android.os.Bundle
import com.yunshu.time.data.datastore.AppThemeMode
import com.yunshu.time.data.datastore.AppUiStyle
import com.yunshu.time.data.datastore.SettingsStore
import javax.inject.Inject
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.ui.Modifier
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import com.yunshu.time.ui.timetable.TimetableScreen
import com.yunshu.time.ui.theme.YunshuTimeTheme
import dagger.hilt.android.AndroidEntryPoint
import com.yunshu.time.performance.StartupPerformanceAdvisor
import com.yunshu.time.performance.StartupPerformanceViewModel

@AndroidEntryPoint
class MainActivity : ComponentActivity() {
    @Inject lateinit var settingsStore: SettingsStore
    private val performanceAdvisor: StartupPerformanceViewModel by viewModels()

    override fun onStart() {
        super.onStart()
        com.yunshu.time.push.GetuiPush.requestBindingRetry()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val fromWidget = intent?.getBooleanExtra("from_widget", false) == true
        val target = intent?.getStringExtra(com.yunshu.time.widget.WidgetSync.EXTRA_TARGET)
        setContent {
            // 偏好加载期间使用简洁材质，避免已开启性能模式的冷启动先创建玻璃渲染层。
            val performancePreferences by performanceAdvisor.preferences.collectAsStateWithLifecycle()
            val themeMode by settingsStore.themeMode.collectAsStateWithLifecycle(initialValue = AppThemeMode.SYSTEM)
            val uiStyle by settingsStore.uiStyle.collectAsStateWithLifecycle(initialValue = AppUiStyle.FLOW)
            YunshuTimeTheme(
                themeMode = themeMode,
                uiStyle = uiStyle,
                performanceMode = performancePreferences?.performanceMode ?: true
            ) {
                Surface(modifier = Modifier.fillMaxSize()) {
                    TimetableScreen(
                        onNavigateClock = { NativePageActivity.open(this, NativePage.CLOCK) },
                        onNavigateLogin = { NativePageActivity.open(this, NativePage.LOGIN) },
                        onNavigateEduImport = { NativePageActivity.open(this, NativePage.EDU) }
                    )
                }
                StartupPerformanceAdvisor(window, performancePreferences, performanceAdvisor)
                com.yunshu.time.ui.settings.AutomaticAppUpdatePrompt()
            }
        }
        if (fromWidget && target == com.yunshu.time.widget.WidgetSync.TARGET_TIMETABLE) {
            android.widget.Toast.makeText(this, "来自课表小组件", android.widget.Toast.LENGTH_SHORT).show()
        }
    }
}
