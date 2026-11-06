package com.yunshu.time.widget

import android.app.AlarmManager
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.util.Log
import androidx.room.withTransaction
import com.yunshu.time.core.domain.CourseOps
import com.yunshu.time.core.domain.WeekCalculator
import com.yunshu.time.data.datastore.TimetableSettings
import com.yunshu.time.data.model.Course
import com.yunshu.time.data.model.Exam
import com.yunshu.time.data.model.ScheduleTemplate
import com.yunshu.time.data.repo.appConfigRepository
import dagger.hilt.android.EntryPointAccessors
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.format.DateTimeFormatter

/**
 * 桌面小组件数据桥：课表 → SharedPreferences JSON（schemaVersion 2，与参考契约字段对齐）→ 刷新 Provider。
 * 渲染后在下一节次边界设置单次精准闹钟自刷新（ACTION_SECTION_TICK），候选集恒含次日 0 点防跨午夜失效。
 */
object WidgetSync {

    const val PREFS = "yunshu_timetable"
    const val KEY_DATA = "timetable_data"
    const val ACTION_SECTION_TICK = com.yunshu.time.BuildConfig.APPLICATION_ID + ".widget.SECTION_TICK"
    const val ACTION_REFRESH = com.yunshu.time.BuildConfig.APPLICATION_ID + ".widget.REFRESH"
    const val EXTRA_TARGET = "target_page"
    const val TARGET_TIMETABLE = "timetable"

    private val json = Json { ignoreUnknownKeys = true }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val refreshMutex = Mutex()

    fun buildPayload(
        context: Context,
        courses: List<Course>,
        exams: List<Exam>,
        templates: List<ScheduleTemplate>,
        activeTemplate: ScheduleTemplate?,
        settings: TimetableSettings,
        now: LocalDateTime = LocalDateTime.now()
    ): JsonObject {
        val startDate = settings.startDateOrNull()
        val today = now.toLocalDate()
        val weekInfo = if (startDate != null && settings.maxWeek > 0) {
            WeekCalculator.computeCurrentWeek(startDate, settings.maxWeek, today, settings.weekStartsOnSunday)
        } else {
            WeekCalculator.WeekInfo(1, true, false)
        }
        val todayCol = WeekCalculator.todayColumn(today, settings.weekStartsOnSunday)
        val times = activeTemplate?.times ?: emptyList()
        val termCourses = if (weekInfo.preTerm || weekInfo.postTerm) emptyList() else courses
        val todayCourses = termCourses
            .filter { it.dayIndex == todayCol && CourseOps.attends(it, weekInfo.week) }
            .sortedBy { it.startSection }
        val sectionCount = activeTemplate?.sectionCount ?: 6

        // weekTimetable：节×天二维表（展示周）
        val weekTable = buildJsonArray {
            for (s in 1..sectionCount) {
                add(
                    buildJsonArray {
                        for (d in 0..6) {
                            val cell = termCourses.firstOrNull {
                                it.dayIndex == d && it.startSection <= s && it.endSection >= s && CourseOps.attends(it, weekInfo.week)
                            }
                            add(
                                if (cell == null) kotlinx.serialization.json.JsonNull
                                else buildJsonObject {
                                    put("name", cell.name)
                                    put("location", cell.location)
                                    put("teacher", cell.teacher)
                                    put("remark", cell.remark)
                                }
                            )
                        }
                    }
                )
            }
        }

        val upcomingExams = exams
            .filter { runCatching { LocalDate.parse(it.examDate) }.getOrNull()?.isAfter(today.minusDays(1)) == true }
            .sortedBy { it.examDate }
            .take(3)

        val display = settings.widgetDisplay
        val nowTime = now.toLocalTime()

        // 今日课程展开（供列表布局直接渲染）
        val todayItems = buildJsonArray {
            for (c in todayCourses) {
                val st = times.firstOrNull { it.index == c.startSection }
                val en = times.firstOrNull { it.index == c.endSection }
                val period = if (st != null && en != null && en.end.isAfter(st.start)) st.start to en.end else null
                add(
                    buildJsonObject {
                        put("id", c.id)
                        put("section", c.startSection)
                        put("name", c.name)
                        put("location", c.location)
                        put("teacher", c.teacher)
                        put("time", period?.let { "${it.first.format(TF)}–${it.second.format(TF)}" } ?: "")
                        put("current", period?.let { !nowTime.isBefore(it.first) && nowTime.isBefore(it.second) } == true)
                        put("past", period?.let { !nowTime.isBefore(it.second) } == true)
                    }
                )
            }
        }

        return buildJsonObject {
            put("schemaVersion", 2)
            put("date", today.toString())
            put("generatedAt", now.toString())
            put("currentWeek", weekInfo.week)
            put("maxWeek", settings.maxWeek)
            put("startDate", settings.startDate)
            put("weekStartsOnSunday", settings.weekStartsOnSunday)
            put("preTerm", weekInfo.preTerm)
            put("postTerm", weekInfo.postTerm)
            put("todayLabel", todayChinese(today))
            put(
                "sectionTimes",
                buildJsonArray {
                    times.forEach { t ->
                        add(
                            buildJsonObject {
                                put("label", "第${t.index}节")
                                put("name", "第${t.index}节")
                                put("time", "${t.start.format(TF)}–${t.end.format(TF)}")
                                put("startTime", t.start.toString())
                                put("endTime", t.end.toString())
                            }
                        )
                    }
                }
            )
            put("courses", todayItems)
            put("weekTimetable", weekTable)
            put(
                "exams",
                buildJsonArray {
                    upcomingExams.forEach { e ->
                        add(
                            buildJsonObject {
                                put("courseName", e.courseName)
                                put("examType", e.examType)
                                put("examDate", e.examDate)
                                put("startTime", e.startTime)
                                put("endTime", e.endTime)
                                put("room", e.room)
                            }
                        )
                    }
                }
            )
            put(
                "display",
                buildJsonObject {
                    put("smallMode", display.smallMode)
                    put("maxCourses", display.maxCourses.coerceIn(1, 6))
                }
            )
        }
    }

    private val TF: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm")

    fun todayChinese(date: LocalDate): String =
        listOf("周一", "周二", "周三", "周四", "周五", "周六", "周日")[
            date.dayOfWeek.value - 1
        ]

    /** 协调器入口挂起等待落盘；获得刷新锁后重新读库，避免传入的旧快照覆盖时间刷新。 */
    @Suppress("UNUSED_PARAMETER")
    suspend fun push(
        context: Context,
        courses: List<Course>,
        exams: List<Exam>,
        templates: List<ScheduleTemplate>,
        activeTemplate: ScheduleTemplate?,
        settings: TimetableSettings
    ) {
        // 调用方的广播不能先于持久化/列表通知完成，故此入口挂起等待实际更新结束。
        rebuild(context.applicationContext)
    }

    fun clear(context: Context) {
        val appContext = context.applicationContext
        scope.launch {
            try {
                refreshMutex.withLock { publish(appContext, null) }
            } catch (error: Exception) {
                Log.e("WidgetSync", "Unable to clear timetable widget snapshots", error)
            }
        }
    }

    /** 所有入口均从 Room / DataStore 重建；广播工作移至 IO，完成或失败都释放 PendingResult。 */
    fun refresh(context: Context, pendingResult: BroadcastReceiver.PendingResult? = null) {
        val appContext = context.applicationContext
        // 消费单次节次闹钟前先保留重试，进程回收、读库失败或超时后仍有下一次真实刷新。
        scheduleTickAt(appContext, System.currentTimeMillis() + 60_000L)
        scope.launch {
            try {
                withTimeout(8_000L) { rebuild(appContext) }
            } catch (error: Exception) {
                Log.e("WidgetSync", "Unable to refresh timetable widgets from persistent data", error)
                scheduleTickAt(appContext, System.currentTimeMillis() + 60_000L)
            } finally {
                pendingResult?.finish()
            }
        }
    }

    private suspend fun rebuild(context: Context) = withContext(Dispatchers.IO) {
        context.appConfigRepository.loadCache()
        refreshMutex.withLock {
            val entryPoint = EntryPointAccessors.fromApplication(context, WidgetDataEntryPoint::class.java)
            val repo = entryPoint.timetableRepository()
            // 与周起始日平移课程的写事务串行，防止课程列与设置来自不同版本。
            val (settings, courses, templates) = entryPoint.database().withTransaction {
                Triple(entryPoint.settingsStore().snapshot(), repo.coursesSnapshot(), repo.templatesSnapshot())
            }
            val exams = repo.observeExams().first()
            val active = templates.firstOrNull { it.id == settings.activeScheduleId }
                ?: templates.firstOrNull { it.isDefault }
                ?: templates.firstOrNull()
            ensureActive()
            // 在读取结束后取当前日期时间，避免 IO 跨午夜时仍构建前一天的快照。
            publish(context, buildPayload(context, courses, exams, templates, active, settings))
        }
    }

    private fun publish(context: Context, payload: JsonObject?) {
        val manager = AppWidgetManager.getInstance(context)
        val small = ComponentName(context, TimetableWidgetSmall::class.java)
        val medium = ComponentName(context, TimetableWidgetMedium::class.java)
        val smallIds = manager.getAppWidgetIds(small)
        val mediumIds = manager.getAppWidgetIds(medium)
        WidgetSnapshotStore.write(context, payload, smallIds, mediumIds)
        for ((cn, ids) in listOf(small to smallIds, medium to mediumIds)) {
            if (ids.isNotEmpty()) {
                TimetableWidgetRenderer.renderAll(context, manager, cn, ids)
            }
        }
        scheduleNextTick(context)
    }

    /** 渲染完成后调度下一节次边界自刷新。 */
    fun scheduleNextTick(context: Context, now: LocalDateTime = LocalDateTime.now()) {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val raw = prefs.getString(KEY_DATA, null)
        val payload = raw?.let { runCatching { json.parseToJsonElement(it) as? JsonObject }.getOrNull() }
        val generatedAt = (payload?.get("generatedAt") as? JsonPrimitive)?.content
            ?.let { runCatching { LocalDateTime.parse(it) }.getOrNull() } ?: now
        val times = (payload?.get("sectionTimes") as? JsonArray)?.mapNotNull { it as? JsonObject }.orEmpty()
        val boundaries = mutableListOf<LocalDateTime>()
        for (t in times) {
            for (key in listOf("startTime", "endTime")) {
                val value = (t[key] as? JsonPrimitive)?.content ?: continue
                runCatching { LocalTime.parse(value) }.getOrNull()?.let {
                    boundaries.add(generatedAt.toLocalDate().atTime(it))
                }
            }
        }
        boundaries.add(generatedAt.toLocalDate().plusDays(1).atStartOfDay()) // 恒含次日 0 点
        val next = boundaries.filter { it.isAfter(generatedAt) }.minOrNull() ?: return
        // 若落盘/launcher IPC 跨越边界，立即补刷，不能把已经跨过的边界跳到下一节。
        val triggerAt = if (next.isAfter(now)) next else now.plusSeconds(1)
        val triggerMillis = triggerAt.atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()
        scheduleTickAt(context, triggerMillis)
    }

    private fun scheduleTickAt(context: Context, triggerMillis: Long) {
        runCatching {
            val alarm = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
            val intent = Intent(context, SectionTickReceiver::class.java).setAction(ACTION_SECTION_TICK)
            val pi = PendingIntent.getBroadcast(
                context, 2001, intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            val manager = AppWidgetManager.getInstance(context)
            if (manager.getAppWidgetIds(ComponentName(context, TimetableWidgetSmall::class.java)).isEmpty() &&
                manager.getAppWidgetIds(ComponentName(context, TimetableWidgetMedium::class.java)).isEmpty()
            ) {
                alarm.cancel(pi)
                return
            }
            try {
                if (android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.S || alarm.canScheduleExactAlarms()) {
                    alarm.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerMillis, pi)
                } else {
                    alarm.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerMillis, pi)
                }
            } catch (_: SecurityException) {
                alarm.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerMillis, pi)
            }
        }.onFailure { Log.e("WidgetSync", "Unable to schedule timetable widget refresh", it) }
    }
}
