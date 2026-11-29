package com.yunshu.time

import android.app.Application
import com.yunshu.time.data.repo.CloudRepository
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
    @Inject lateinit var cloudRepo: Lazy<CloudRepository>
    @Inject lateinit var appConfigRepositoryLazy: Lazy<AppConfigRepository>

    val appConfigRepository: AppConfigRepository
        get() = appConfigRepositoryLazy.get()

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    override fun onCreate() {
        super.onCreate()
        val processName = if (android.os.Build.VERSION.SDK_INT >= 28) Application.getProcessName() else
            getSystemService(android.app.ActivityManager::class.java)?.runningAppProcesses
                ?.firstOrNull { it.pid == android.os.Process.myPid() }?.processName
        if (processName != null && processName != packageName) return
        // Hilt 在 super.onCreate() 注入；进程判断前只注入 Lazy，避免推送进程构造业务依赖。
        ReminderScheduler.ensureChannels(this)
        coordinator.get().start()
        cloudRepo.get().startAutoSync(appScope)
        appScope.launch {
            appConfigRepository.config.collect { WidgetSync.refresh(this@YunshuTimeApp) }
        }
        appScope.launch { appConfigRepository.refresh() }
        com.yunshu.time.push.GetuiPush.restore(this)
        cloudRepo.get().startPushBinding(appScope)
    }
}
