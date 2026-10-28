package com.yunshu.time.reminder

import android.Manifest
import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.yunshu.time.BuildConfig
import com.yunshu.time.MainActivity
import com.yunshu.time.R
import com.yunshu.time.core.domain.CourseOps
import com.yunshu.time.core.domain.WeekCalculator
import com.yunshu.time.data.datastore.TimetableSettings
import com.yunshu.time.data.model.Course
import com.yunshu.time.data.model.ScheduleTemplate
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZonedDateTime

/** AlarmManager 持有未来七天的提醒；独立的每日刷新闹钟负责持续续排。 */
object ReminderScheduler {

    const val CHANNEL_COURSE = "course_reminder"
    const val CHANNEL_SUMMARY = "tomorrow_summary"
    const val ACTION_REMIND = BuildConfig.APPLICATION_ID + ".reminder.REMIND"
    const val ACTION_SUMMARY = BuildConfig.APPLICATION_ID + ".reminder.SUMMARY"
    const val ACTION_REFRESH = BuildConfig.APPLICATION_ID + ".reminder.REFRESH"
    const val ACTION_BOOT = Intent.ACTION_BOOT_COMPLETED
    const val PREF = "reminder_scheduled"
    private const val TAG = "ReminderScheduler"
    private const val KEY_PENDING = "pending_v2"
    private const val KEY_NEXT_ID = "next_id"
    private const val DELIVERED_PREFIX = "delivered."
    private const val EXTRA_EXPIRES_AT = "com.yunshu.time.reminder.EXPIRES_AT"
    private const val SUMMARY_CODE = -1
    private const val REFRESH_CODE = -2
    private const val LEGACY_SUMMARY_CODE = 9999
    private val json = Json { ignoreUnknownKeys = true }
    private val alarmSerializer = ListSerializer(RegisteredAlarm.serializer())

    @Serializable
    private data class RegisteredAlarm(val id: Int, val action: String, val data: String? = null)

    private data class Occurrence(val date: LocalDate, val course: Course, val startsAt: ZonedDateTime) {
        val key: String get() = Uri.Builder()
            .scheme("yunshu-time")
            .authority(BuildConfig.APPLICATION_ID)
            .appendPath("reminder")
            .appendPath(date.toString())
            .appendPath(course.id.toString())
            .appendPath(course.startSection.toString())
            .build().toString()
    }

    fun ensureChannels(context: Context) {
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_COURSE, "课前提醒", NotificationManager.IMPORTANCE_HIGH).apply {
                description = "课程即将开始的提醒"
            }
        )
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_SUMMARY, "次日课程汇总", NotificationManager.IMPORTANCE_DEFAULT).apply {
                description = "前一天晚上推送明天课程概览"
            }
        )
    }

    internal fun coursesOn(date: LocalDate, courses: List<Course>, settings: TimetableSettings): List<Course> {
        val start = settings.startDateOrNull() ?: return emptyList()
        if (settings.maxWeek !in 1..52) return emptyList()
        val week = WeekCalculator.computeCurrentWeek(start, settings.maxWeek, date, settings.weekStartsOnSunday)
        if (week.preTerm || week.postTerm) return emptyList()
        val column = WeekCalculator.todayColumn(date, settings.weekStartsOnSunday)
        return courses.filter {
            it.id > 0 && it.dayIndex == column && it.startSection > 0 &&
                it.endSection >= it.startSection && CourseOps.attends(it, week.week)
        }.sortedWith(compareBy<Course> { it.startSection }.thenBy { it.id })
    }

    private fun occurrences(
        date: LocalDate,
        courses: List<Course>,
        template: ScheduleTemplate?,
        settings: TimetableSettings,
        now: ZonedDateTime
    ): List<Occurrence> {
        if (template == null) return emptyList()
        return coursesOn(date, courses, settings).mapNotNull { course ->
            val section = template.times.firstOrNull { it.index == course.startSection } ?: return@mapNotNull null
            if (template.times.none { it.index == course.endSection }) return@mapNotNull null
            Occurrence(date, course, date.atTime(section.start).atZone(now.zone))
        }
    }

    private fun preferences(context: Context) = context.getSharedPreferences(PREF, Context.MODE_PRIVATE)

    private fun registered(prefs: SharedPreferences): List<RegisteredAlarm> = try {
        json.decodeFromString(alarmSerializer, prefs.getString(KEY_PENDING, "[]") ?: "[]")
    } catch (error: SerializationException) {
        // 登记损坏只影响定位旧闹钟，不能阻止从真实课表重新建立未来提醒。
        Log.e(TAG, "提醒登记损坏，将从数据库重建", error)
        emptyList()
    }

    private fun nextId(prefs: SharedPreferences, alarms: Collection<RegisteredAlarm>): Int {
        val largest = alarms.maxOfOrNull { it.id } ?: 0
        check(largest < Int.MAX_VALUE) { "课前提醒编号已耗尽" }
        return maxOf(prefs.getInt(KEY_NEXT_ID, 1), largest + 1, 1)
    }

    private fun alarmIntent(context: Context, alarm: RegisteredAlarm) =
        Intent(context, ReminderReceiver::class.java).setAction(alarm.action).apply {
            data = alarm.data?.let(Uri::parse)
        }

    private fun cancel(context: Context, manager: AlarmManager, alarm: RegisteredAlarm) {
        val pending = PendingIntent.getBroadcast(
            context, alarm.id, alarmIntent(context, alarm),
            PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE
        ) ?: return
        manager.cancel(pending)
        pending.cancel()
    }

    private fun schedule(context: Context, manager: AlarmManager, alarm: RegisteredAlarm, trigger: Long) {
        val pending = PendingIntent.getBroadcast(
            context, alarm.id, alarmIntent(context, alarm),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        try {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S || manager.canScheduleExactAlarms()) {
                manager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, trigger, pending)
                return
            }
        } catch (_: SecurityException) {
            // 特殊权限可能在检查后被撤销；保留真实的非精确闹钟。
        }
        manager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, trigger, pending)
    }

    private fun scheduleRefresh(context: Context, trigger: Long) {
        val manager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val pending = PendingIntent.getBroadcast(
            context, REFRESH_CODE,
            alarmIntent(context, RegisteredAlarm(REFRESH_CODE, ACTION_REFRESH)),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        // 维护任务不依赖精确权限；该权限被撤销后仍能醒来按实际权限重建课程和汇总。
        manager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, trigger, pending)
    }

    /** 广播收到后、任何仓库 IO 之前调用；读取失败或进程中断后仍有后续唤醒。 */
    internal fun scheduleRetry(context: Context) =
        scheduleRefresh(context, System.currentTimeMillis() + 15 * 60_000L)

    /** 必须使用 ReminderRefresh 的串行真实快照入口，避免旧设置覆盖用户刚关闭的开关。 */
    internal suspend fun reschedule(
        context: Context,
        courses: List<Course>,
        template: ScheduleTemplate?,
        settings: TimetableSettings,
        now: ZonedDateTime
    ) {
        currentCoroutineContext().ensureActive()
        val manager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val prefs = preferences(context)
        // 迁移旧版本：SUMMARY 和 REMIND 的 action 不同，不能用同一个 Intent 取消。
        prefs.getStringSet("pending", emptySet()).orEmpty().forEach { value ->
            currentCoroutineContext().ensureActive()
            val id = value.toIntOrNull() ?: return@forEach
            cancel(context, manager, RegisteredAlarm(id, if (id == LEGACY_SUMMARY_CODE) ACTION_SUMMARY else ACTION_REMIND))
        }
        // 旧代码可能已覆盖登记集合而遗留 9999；无条件按正确的 action 检查一次。
        cancel(context, manager, RegisteredAlarm(LEGACY_SUMMARY_CODE, ACTION_SUMMARY))
        cancel(context, manager, RegisteredAlarm(SUMMARY_CODE, ACTION_SUMMARY))

        val old = registered(prefs)
        val oldByKey = old.filter { it.action == ACTION_REMIND }.associateBy { it.data }
        var nextId = nextId(prefs, old)
        val planned = mutableListOf<Pair<RegisteredAlarm, Long>>()
        val minutes = settings.reminder.minutes
        if (settings.reminder.enabled && minutes in 0..1440) {
            for (offset in 0..7L) {
                currentCoroutineContext().ensureActive()
                val date = now.toLocalDate().plusDays(offset)
                val delivered = prefs.getStringSet(DELIVERED_PREFIX + date.toEpochDay(), emptySet()).orEmpty()
                for (occurrence in occurrences(date, courses, template, settings, now)) {
                    currentCoroutineContext().ensureActive()
                    val trigger = occurrence.startsAt.minusMinutes(minutes.toLong()).toInstant()
                    if (!trigger.isAfter(now.toInstant()) || occurrence.key in delivered) continue
                    val previousId = oldByKey[occurrence.key]?.id
                    val id = previousId ?: nextId.also {
                        check(it < Int.MAX_VALUE) { "课前提醒编号已耗尽" }
                        nextId++
                    }
                    planned.add(RegisteredAlarm(id, ACTION_REMIND, occurrence.key) to trigger.toEpochMilli())
                }
            }
        }
        if (settings.reminder.nextDaySummaryEnabled) {
            val todayAt = now.toLocalDate().atTime(21, 0).atZone(now.zone)
            val at = if (todayAt.isAfter(now)) todayAt else todayAt.plusDays(1)
            planned.add(RegisteredAlarm(SUMMARY_CODE, ACTION_SUMMARY) to at.toInstant().toEpochMilli())
        }

        // 先持久化取消所需的完整标识，再动 AlarmManager，异常中断也能找到所有已登记闹钟。
        check(prefs.edit()
            .putString(KEY_PENDING, json.encodeToString(alarmSerializer, (old + planned.map { it.first }).distinct()))
            .putInt(KEY_NEXT_ID, nextId)
            .remove("pending").remove("tomorrow_count").remove("tomorrow_first")
            .commit()) { "无法保存提醒登记" }
        val refresh = RegisteredAlarm(REFRESH_CODE, ACTION_REFRESH)
        if (settings.reminder.enabled || settings.reminder.nextDaySummaryEnabled) {
            val nextDay = now.toLocalDate().plusDays(1).atTime(0, 5).atZone(now.zone)
            scheduleRefresh(context, nextDay.toInstant().toEpochMilli())
        } else {
            cancel(context, manager, refresh)
        }
        val plannedAlarms = planned.map { it.first }.toSet()
        // 相同 PendingIntent 的 set 会替换原闹钟；保留这些标识，避免重建中断导致整批消失。
        old.filter { it !in plannedAlarms }.forEach {
            currentCoroutineContext().ensureActive()
            cancel(context, manager, it)
        }
        var failed = false
        for ((alarm, trigger) in planned.sortedBy { it.second }) {
            currentCoroutineContext().ensureActive()
            try {
                schedule(context, manager, alarm, trigger)
            } catch (error: RuntimeException) {
                failed = true
                Log.e(TAG, "无法登记提醒 ${alarm.action} ${alarm.data}", error)
            }
        }
        check(prefs.edit()
            .putString(KEY_PENDING, json.encodeToString(alarmSerializer, planned.map { it.first }))
            .commit()) { "无法更新提醒登记" }
        if (failed) scheduleRetry(context)
        val cleanup = prefs.edit()
        prefs.all.keys.filter { it.startsWith(DELIVERED_PREFIX) }.forEach { key ->
            val day = key.removePrefix(DELIVERED_PREFIX).toLongOrNull()
            if (day == null || day < now.toLocalDate().minusDays(8).toEpochDay()) cleanup.remove(key)
        }
        cleanup.apply()
    }

    /** 同时触发或被系统合并的闹钟一次处理所有到期课程，重叠课程分别通知。 */
    internal suspend fun deliverDue(
        context: Context,
        courses: List<Course>,
        template: ScheduleTemplate?,
        settings: TimetableSettings,
        now: ZonedDateTime
    ) {
        currentCoroutineContext().ensureActive()
        refreshActiveCourseNotifications(context, courses, template, settings, now)
        if (!hasPermission(context)) return
        val prefs = preferences(context)
        val minutes = settings.reminder.minutes
        if (settings.reminder.enabled && minutes in 0..1440) {
            val byKey = registered(prefs).filter { it.action == ACTION_REMIND }.associateBy { it.data }
            var nextId = nextId(prefs, byKey.values)
            // 最多提前 24 小时；夏令时的 23 小时日可能跨到后天凌晨。
            for (offset in 0..2L) {
                currentCoroutineContext().ensureActive()
                val date = now.toLocalDate().plusDays(offset)
                val storageKey = DELIVERED_PREFIX + date.toEpochDay()
                val delivered = prefs.getStringSet(storageKey, emptySet()).orEmpty().toMutableSet()
                for (occurrence in occurrences(date, courses, template, settings, now)) {
                    currentCoroutineContext().ensureActive()
                    val trigger = occurrence.startsAt.minusMinutes(minutes.toLong())
                    val deadline = if (minutes == 0) occurrence.startsAt.plusMinutes(1) else occurrence.startsAt
                    if (trigger.isAfter(now) || !now.isBefore(deadline) || occurrence.key in delivered) continue
                    val id = byKey[occurrence.key]?.id ?: nextId.also {
                        check(it < Int.MAX_VALUE) { "课前提醒编号已耗尽" }
                        nextId++
                        check(prefs.edit().putInt(KEY_NEXT_ID, nextId).commit()) { "无法保存提醒编号" }
                    }
                    val course = occurrence.course
                    val body = "第${course.startSection}节 ${occurrence.startsAt.toLocalTime()} @${course.location.ifBlank { "未填教室" }}"
                    val expiresAt = if (settings.reminder.tomorrowEnabled) occurrence.startsAt.toInstant().toEpochMilli() else 0L
                    if (postCourseReminder(context, course.name, body, id, occurrence.key, expiresAt)) {
                        delivered.add(occurrence.key)
                        check(prefs.edit().putStringSet(storageKey, delivered.toSet()).commit()) { "无法保存提醒投递记录" }
                    }
                }
            }
        }
        if (settings.reminder.nextDaySummaryEnabled && !now.toLocalTime().isBefore(LocalTime.of(21, 0))) {
            currentCoroutineContext().ensureActive()
            val date = now.toLocalDate()
            val storageKey = DELIVERED_PREFIX + date.toEpochDay()
            val delivered = prefs.getStringSet(storageKey, emptySet()).orEmpty().toMutableSet()
            if (ACTION_SUMMARY in delivered) return
            val tomorrow = coursesOn(date.plusDays(1), courses, settings)
            if (tomorrow.isEmpty()) return
            val body = tomorrow.joinToString("\n") { course ->
                val time = template?.times?.firstOrNull { it.index == course.startSection }?.start
                "${time?.let { "$it " }.orEmpty()}第${course.startSection}节 ${course.name} @${course.location.ifBlank { "未填教室" }}"
            }
            if (postTomorrowSummary(context, tomorrow.size, body)) {
                delivered.add(ACTION_SUMMARY)
                check(prefs.edit().putStringSet(storageKey, delivered.toSet()).commit()) { "无法保存汇总投递记录" }
            }
        }
    }

    /** 设置、课表或系统时间变化时，同步已经显示的通知，不重新投递被用户清除的通知。 */
    private suspend fun refreshActiveCourseNotifications(
        context: Context,
        courses: List<Course>,
        template: ScheduleTemplate?,
        settings: TimetableSettings,
        now: ZonedDateTime
    ) {
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val prefs = preferences(context)
        for (active in manager.activeNotifications) {
            currentCoroutineContext().ensureActive()
            if (active.notification.channelId != CHANNEL_COURSE ||
                active.notification.flags and Notification.FLAG_GROUP_SUMMARY != 0) continue
            val tag = active.tag
            val date = tag?.let { key ->
                val parts = Uri.parse(key).pathSegments
                if (parts.size == 4 && parts[0] == "reminder") runCatching { LocalDate.parse(parts[1]) }.getOrNull() else null
            }
            val occurrence = date?.let { day -> occurrences(day, courses, template, settings, now).firstOrNull { it.key == tag } }
            val expiresAt = if (settings.reminder.tomorrowEnabled) occurrence?.startsAt?.toInstant()?.toEpochMilli() ?: 0L else 0L
            if (!settings.reminder.enabled || occurrence == null || (expiresAt > 0 && expiresAt <= System.currentTimeMillis())) {
                manager.cancel(tag, active.id)
                continue
            }
            if (expiresAt == 0L && active.notification.extras.getLong(EXTRA_EXPIRES_AT) == 0L) continue
            // 重新按墙钟计算剩余时间，系统校时后也不会沿用旧的单调时钟超时。
            val timeout = if (expiresAt == 0L) 0L else (expiresAt - System.currentTimeMillis()).coerceAtLeast(1L)
            val notificationId = if (expiresAt == 0L) {
                // 旧版Android不会撤销被更新为0的系统超时；新ID隔离旧超时，逻辑课程tag保持不变。
                val id = nextId(prefs, registered(prefs))
                check(id < Int.MAX_VALUE) { "课前提醒编号已耗尽" }
                check(prefs.edit().putInt(KEY_NEXT_ID, id + 1).commit()) { "无法保存提醒编号" }
                id
            } else active.id
            // Compat复制通知，避免旧系统recoverBuilder沿用原extras覆盖新到期标记。
            val updated = NotificationCompat.Builder(context, active.notification)
                .setTimeoutAfter(timeout)
                .setOnlyAlertOnce(true)
                .setSilent(expiresAt == 0L)
                .addExtras(Bundle().apply { putLong(EXTRA_EXPIRES_AT, expiresAt) })
                .build()
            if (notificationId != active.id) manager.cancel(tag, active.id)
            manager.notify(tag, notificationId, updated)
        }
    }

    private fun postCourseReminder(context: Context, title: String, body: String, id: Int, key: String, expiresAt: Long): Boolean {
        if (!hasPermission(context)) return false
        val timeout = if (expiresAt == 0L) 0L else expiresAt - System.currentTimeMillis()
        if (expiresAt > 0 && timeout <= 0) return false
        ensureChannels(context)
        val intent = PendingIntent.getActivity(
            context, id, Intent(context, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notification = NotificationCompat.Builder(context, CHANNEL_COURSE)
            .setSmallIcon(R.drawable.ic_reminder)
            .setContentTitle(title)
            .setContentText(body)
            .setAutoCancel(true)
            .setContentIntent(intent)
            .setTimeoutAfter(timeout)
            .addExtras(Bundle().apply { putLong(EXTRA_EXPIRES_AT, expiresAt) })
            .build()
        return try {
            NotificationManagerCompat.from(context).notify(key, id, notification)
            true
        } catch (_: SecurityException) {
            false
        }
    }

    private fun postTomorrowSummary(context: Context, count: Int, body: String): Boolean {
        if (!hasPermission(context)) return false
        ensureChannels(context)
        val open = PendingIntent.getActivity(
            context, SUMMARY_CODE, Intent(context, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notification = NotificationCompat.Builder(context, CHANNEL_SUMMARY)
            .setSmallIcon(R.drawable.ic_reminder)
            .setContentTitle("明天有 $count 节课")
            .setContentText(body.lineSequence().firstOrNull().orEmpty())
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setContentIntent(open)
            .setAutoCancel(true)
            .build()
        return try {
            NotificationManagerCompat.from(context).notify(SUMMARY_CODE, notification)
            true
        } catch (_: SecurityException) {
            false
        }
    }

    fun hasPermission(context: Context): Boolean =
        (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU || ContextCompat.checkSelfPermission(
            context, Manifest.permission.POST_NOTIFICATIONS
        ) == PackageManager.PERMISSION_GRANTED) && NotificationManagerCompat.from(context).areNotificationsEnabled()
}

class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action !in setOf(ReminderScheduler.ACTION_REMIND, ReminderScheduler.ACTION_SUMMARY, ReminderScheduler.ACTION_REFRESH)) return
        ReminderRefresh.receive(context, goAsync(), refreshWidgets = intent.action == ReminderScheduler.ACTION_REFRESH)
    }
}

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action !in setOf(
                Intent.ACTION_BOOT_COMPLETED, Intent.ACTION_TIME_CHANGED, Intent.ACTION_TIMEZONE_CHANGED,
                Intent.ACTION_MY_PACKAGE_REPLACED, AlarmManager.ACTION_SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED
            )) return
        // TIME_SET / TIMEZONE_CHANGED 由两个 widget Provider 自行刷新；此处只重建提醒。
        // WidgetSync.push 内部从库重建且有独立互斥，不回调 ReminderRefresh。
        val refreshWidgets = intent.action == Intent.ACTION_BOOT_COMPLETED || intent.action == Intent.ACTION_MY_PACKAGE_REPLACED
        ReminderRefresh.receive(context, goAsync(), refreshWidgets)
    }
}
