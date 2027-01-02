package com.yunshu.time

import android.app.Application
import com.yunshu.time.data.repo.AppConfigRepository
import com.yunshu.time.reminder.ReminderScheduler
import dagger.Lazy
import dagger.hilt.android.HiltAndroidApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import com.yunshu.time.widget.WidgetSync
import javax.inject.Inject

@HiltAndroidApp
class YunshuTimeApp : Application() {

    @Inject lateinit var coordinator: Lazy<ChangeCoordinator>
    @Inject lateinit var appConfigRepositoryLazy: Lazy<AppConfigRepository>

    val appConfigRepository: AppConfigRepository
        get() = appConfigRepositoryLazy.get()

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    override fun onCreate() {
        super.onCreate()
        val processName = if (android.os.Build.VERSION.SDK_INT >= 28) Application.getProcessName() else
            getSystemService(android.app.ActivityManager::class.java)?.runningAppProcesses
                ?.firstOrNull { it.pid == android.os.Process.myPid() }?.processName
        if (processName != null && processName != packageName) {
            // No product backend features are initialized in SDK/remote service processes.
            return
        }
        // Hilt 在 super.onCreate() 注入；只保留本地提醒、课表更新与公开公告/版本配置。
        ReminderScheduler.ensureChannels(this)
        coordinator.get().start()
        appScope.launch {
            appConfigRepository.config.collect { WidgetSync.refresh(this@YunshuTimeApp) }
        }
        appScope.launch { appConfigRepository.refresh() }
    }

}
