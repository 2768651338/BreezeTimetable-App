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
        if (processName != null && processName != packageName) {
            // 个推的 :pushservice 进程必须同样完成 SDK 初始化，否则主进程向 SDK 查询服务
            // pid 时永远等不到应答，CID 无法下发（与官方 Demo 保持一致的用法）。
            if (processName.endsWith(PUSH_PROCESS_SUFFIX)) {
                com.yunshu.time.push.GetuiPush.initPushProcess(this)
            }
            return
        }
        // Hilt 在 super.onCreate() 注入；进程判断前只注入 Lazy，避免推送进程构造业务依赖。
        prepareUniVerifyIfEnabled()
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

    /**
     * 一键登录 SDK 靠 Application 级 ActivityLifecycleCallbacks 判断「页面是否在台上」，
     * 只有在任何 Activity 创建前注册，回调才能收到之后的 onActivityResumed；
     * 晚注册会让登录按钮永远判成「不得遮挡 activity」。这里提前注册，与页面内的兜底调用互为保险。
     */
    private fun prepareUniVerifyIfEnabled() {
        if (!BuildConfig.UNI_VERIFY_CONFIGURED) return
        runCatching { com.g.gysdk.GYManager.getInstance().preInit(this) }
            .onFailure { android.util.Log.e("YunshuTimeApp", "uni verify preInit failed", it) }
    }

    private companion object {
        const val PUSH_PROCESS_SUFFIX = ":pushservice"
    }
}
