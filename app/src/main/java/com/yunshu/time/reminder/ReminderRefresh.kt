package com.yunshu.time.reminder

import android.content.BroadcastReceiver
import android.content.Context
import android.util.Log
import androidx.room.withTransaction
import com.yunshu.time.data.datastore.SettingsStore
import com.yunshu.time.data.db.AppDatabase
import com.yunshu.time.data.repo.TimetableRepository
import com.yunshu.time.widget.WidgetSync
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import java.time.ZonedDateTime

@EntryPoint
@InstallIn(SingletonComponent::class)
interface ReminderEntryPoint {
    fun repository(): TimetableRepository
    fun settingsStore(): SettingsStore
    fun database(): AppDatabase
}

/** 前台变更和冷启动广播共用真实快照及调度锁，禁止传入缓存的提醒设置。 */
object ReminderRefresh {
    private const val TAG = "ReminderRefresh"
    private val mutex = Mutex()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /** refreshWidgets=true 时，使用同一份 Room/设置快照更新所有现有小组件。 */
    suspend fun refresh(context: Context, refreshWidgets: Boolean = false) = withContext(Dispatchers.IO) {
        val appContext = context.applicationContext
        mutex.withLock {
            val entry = EntryPointAccessors.fromApplication(appContext, ReminderEntryPoint::class.java)
            val repo = entry.repository()
            // 与仓库切换周起始日的写事务串行，避免读到平移前课程和切换后设置。
            val (settings, courses, templates) = entry.database().withTransaction {
                Triple(entry.settingsStore().snapshot(), repo.coursesSnapshot(), repo.templatesSnapshot())
            }
            ensureActive()
            val active = templates.firstOrNull { it.id == settings.activeScheduleId }
                ?: templates.firstOrNull { it.isDefault }
                ?: templates.firstOrNull()
            val now = ZonedDateTime.now()
            try {
                ReminderScheduler.deliverDue(appContext, courses, active, settings, now)
            } finally {
                // 通知被系统拒绝等异常不能中断次日闹钟和课程的持续续排。
                ReminderScheduler.reschedule(appContext, courses, active, settings, now)
            }
            ensureActive()
            if (refreshWidgets) {
                WidgetSync.push(appContext, courses, emptyList(), templates, active, settings)
            }
        }
    }

    internal fun receive(context: Context, result: BroadcastReceiver.PendingResult, refreshWidgets: Boolean) {
        val appContext = context.applicationContext
        // 在协程启动之前预登记重试，防止读库失败后唯一的一次性闹钟已被消费。
        retry(appContext)
        scope.launch {
            try {
                withTimeout(8_000L) { refresh(appContext, refreshWidgets) }
            } catch (error: TimeoutCancellationException) {
                Log.e(TAG, "后台重建超时，已保留后续重试", error)
                retry(appContext)
            } catch (error: CancellationException) {
                retry(appContext)
                throw error
            } catch (error: Exception) {
                Log.e(TAG, "后台重建失败，稍后重新读取真实数据", error)
                retry(appContext)
            } finally {
                result.finish()
            }
        }
    }

    fun retry(context: Context) {
        try {
            ReminderScheduler.scheduleRetry(context.applicationContext)
        } catch (error: RuntimeException) {
            Log.e(TAG, "系统拒绝登记后台重试", error)
        }
    }
}
