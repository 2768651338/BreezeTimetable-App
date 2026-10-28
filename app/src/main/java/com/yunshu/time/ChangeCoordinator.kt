package com.yunshu.time

import android.content.Context
import android.util.Log
import com.yunshu.time.data.repo.TimetableRepository
import com.yunshu.time.data.datastore.SettingsStore
import com.yunshu.time.reminder.ReminderRefresh
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.retryWhen
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicBoolean
import javax.inject.Inject
import javax.inject.Singleton

/**
 * 数据变更协调：任何课表/设置变更 → 从真实快照重建提醒和小组件。
 * 应用启动即订阅；自动同步由 CloudRepository.startAutoSync 单独承担。
 */
@Singleton
class ChangeCoordinator @Inject constructor(
    @ApplicationContext private val context: Context,
    private val repo: TimetableRepository,
    private val settingsStore: SettingsStore
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val started = AtomicBoolean(false)

    fun start() {
        if (!started.compareAndSet(false, true)) return
        scope.launch {
            // 纯本机材质切换不影响提醒或小组件，避免为它重复调度后台任务。
            val businessSettings = settingsStore.settings.map {
                it.copy(performanceMode = false, startupPerformanceCheckEnabled = true)
            }.distinctUntilChanged()
            // 变更流不重放；启动时也要重建小组件和提醒，避免继续使用升级前的缓存。
            combine(repo.changes.onStart { emit(0L) }, businessSettings) { _, settings -> settings }
                .retryWhen { error, _ ->
                    if (error is CancellationException) throw error
                    Log.e("ChangeCoordinator", "订阅课表或设置失败，稍后重新订阅", error)
                    ReminderRefresh.retry(context)
                    delay(5_000L)
                    true
                }
                .collectLatest {
                    try {
                        ReminderRefresh.refresh(context, refreshWidgets = true)
                    } catch (error: CancellationException) {
                        throw error
                    } catch (error: Exception) {
                        Log.e("ChangeCoordinator", "重建提醒或小组件失败，已安排后台重试", error)
                        ReminderRefresh.retry(context)
                    }
                }
        }
    }
}
