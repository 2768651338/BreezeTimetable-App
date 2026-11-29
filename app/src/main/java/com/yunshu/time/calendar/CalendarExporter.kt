package com.yunshu.time.calendar

import android.content.ContentUris
import android.content.ContentProviderOperation
import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.provider.CalendarContract
import com.yunshu.time.core.domain.WeekCalculator
import com.yunshu.time.data.datastore.TimetableSettings
import com.yunshu.time.data.model.Course
import com.yunshu.time.data.model.ScheduleTemplate
import com.yunshu.time.data.repo.appConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZonedDateTime
import java.util.UUID

/**
 * 导出系统日历：写入以应用名显示的本地日历（无则创建），上限 400 条日程。
 * 失败时由调用方降级生成 .ics 分享。
 */
object CalendarExporter {

    const val MAX_EVENTS = 400
    // 仅用于识别旧版本已创建的日历，继续使用原日历 ID 和已有日程。
    private const val LEGACY_CALENDAR_NAME = "云枢时刻"
    private const val CALENDAR_IDENTITY = "yunshu_timetable"
    private val exportMutex = Mutex()

    internal data class PendingEvent(
        val identity: String,
        val course: Course,
        val begin: ZonedDateTime,
        val end: ZonedDateTime,
        val description: String
    )

    private data class ExistingEvent(
        val id: Long,
        val identity: String?,
        val ownerPackage: String?,
        val title: String?,
        val begin: Long,
        val end: Long,
        val location: String?,
        val description: String?
    )

    /** 预览、Provider 和 ICS 共用同一份有效日程，零条时不创建空日历。 */
    internal fun pendingEvents(
        courses: List<Course>,
        template: ScheduleTemplate?,
        settings: TimetableSettings,
        weeksScope: IntRange? = null,
        sourceKey: String = "local"
    ): List<PendingEvent> {
        val start = requireNotNull(settings.startDateOrNull()) { "请先设置开学日期" }
        require(settings.maxWeek in 1..52) { "学期周数无效" }
        val times = requireNotNull(template) { "请先设置节次时间" }.times.associateBy { it.index }
        val today = LocalDate.now()
        val zone = ZoneId.systemDefault()
        val pending = linkedMapOf<String, PendingEvent>()
        for (course in courses.sortedBy { it.id }) {
            for (week in course.weeks.distinct().sorted()) {
                if (week !in 1..settings.maxWeek || (weeksScope != null && week !in weeksScope)) continue
                val date = requireNotNull(WeekCalculator.dateOf(start, week, course.dayIndex, settings.weekStartsOnSunday)) {
                    "课程「${course.name}」的星期无效"
                }
                if (date.isBefore(today) || date.isBefore(start)) continue
                require(course.startSection > 0 && course.endSection >= course.startSection) { "课程节次无效" }
                val st = requireNotNull(times[course.startSection]) { "课程「${course.name}」缺少开始节次时间" }
                val et = requireNotNull(times[course.endSection]) { "课程「${course.name}」缺少结束节次时间" }
                require(et.end.isAfter(st.start)) { "课程「${course.name}」的结束时间须晚于开始时间" }
                val begin = LocalDateTime.of(date, st.start).atZone(zone)
                val end = LocalDateTime.of(date, et.end).atZone(zone)
                require(end.isAfter(begin)) { "课程「${course.name}」在当前时区的时间无效" }
                val courseKey = if (course.id > 0) course.id.toString() else
                    UUID.nameUUIDFromBytes("${course.name}\u0000${course.dayIndex}\u0000${course.startSection}\u0000${course.endSection}".toByteArray(Charsets.UTF_8)).toString()
                val identity = UUID.nameUUIDFromBytes("$sourceKey\u0000$start\u0000$courseKey\u0000$week".toByteArray(Charsets.UTF_8)).toString()
                pending[identity] = PendingEvent(
                    identity, course, begin, end,
                    listOfNotNull(
                        course.location.takeIf { it.isNotBlank() }?.let { "地点：$it" },
                        course.teacher.takeIf { it.isNotBlank() }?.let { "教师：$it" },
                        course.remark.takeIf { it.isNotBlank() },
                        "第${course.startSection}-${course.endSection}节"
                    ).joinToString("\n")
                )
                if (pending.size == MAX_EVENTS) return pending.values.toList()
            }
        }
        return pending.values.toList()
    }

    private fun findOrCreateCalendar(context: Context): Long {
        val resolver = context.contentResolver
        val calendarName = context.appConfig.name
        val originalName = context.getString(com.yunshu.time.R.string.app_name)
        val account = context.packageName
        // 使用账户和内部名称识别；用户修改日历显示名后也继续复用同一日历。
        requireNotNull(resolver.query(
            CalendarContract.Calendars.CONTENT_URI,
            arrayOf(CalendarContract.Calendars._ID, CalendarContract.Calendars.CALENDAR_DISPLAY_NAME),
            "${CalendarContract.Calendars.ACCOUNT_TYPE}=? AND ${CalendarContract.Calendars.ACCOUNT_NAME} IN (?,?,?) AND ${CalendarContract.Calendars.NAME} IN (?,?,?)",
            arrayOf(CalendarContract.ACCOUNT_TYPE_LOCAL, account, originalName, LEGACY_CALENDAR_NAME, CALENDAR_IDENTITY, originalName, LEGACY_CALENDAR_NAME),
            "${CalendarContract.Calendars._ID} ASC"
        )) { "无法读取系统日历" }.use { cursor ->
            if (cursor.moveToFirst()) {
                val id = cursor.getLong(0)
                if (cursor.getString(1) != calendarName) {
                    check(resolver.update(
                        ContentUris.withAppendedId(CalendarContract.Calendars.CONTENT_URI, id),
                        ContentValues().apply { put(CalendarContract.Calendars.CALENDAR_DISPLAY_NAME, calendarName) },
                        null, null
                    ) == 1) { "无法更新本地日历名称" }
                }
                return id
            }
        }
        // 创建本地日历
        return run {
            val values = ContentValues().apply {
                put(CalendarContract.Calendars.ACCOUNT_NAME, account)
                put(CalendarContract.Calendars.ACCOUNT_TYPE, CalendarContract.ACCOUNT_TYPE_LOCAL)
                put(CalendarContract.Calendars.NAME, CALENDAR_IDENTITY)
                put(CalendarContract.Calendars.CALENDAR_DISPLAY_NAME, calendarName)
                put(CalendarContract.Calendars.CALENDAR_COLOR, 0xFF5B8DEF.toInt())
                put(CalendarContract.Calendars.CALENDAR_ACCESS_LEVEL, CalendarContract.Calendars.CAL_ACCESS_OWNER)
                put(CalendarContract.Calendars.OWNER_ACCOUNT, account)
                put(CalendarContract.Calendars.SYNC_EVENTS, 1)
                put(CalendarContract.Calendars.VISIBLE, 1)
            }
            val uri = CalendarContract.Calendars.CONTENT_URI.buildUpon()
                .appendQueryParameter(CalendarContract.CALLER_IS_SYNCADAPTER, "true")
                .appendQueryParameter(CalendarContract.Calendars.ACCOUNT_NAME, account)
                .appendQueryParameter(CalendarContract.Calendars.ACCOUNT_TYPE, CalendarContract.ACCOUNT_TYPE_LOCAL)
                .build()
            ContentUris.parseId(requireNotNull(resolver.insert(uri, values)) { "无法创建本地日历" })
        }
    }

    /** 返回本次同步条数；异常交给调用方明确报失败，禁止把插入异常吞成 0 条成功。 */
    suspend fun export(
        context: Context,
        courses: List<Course>,
        template: ScheduleTemplate?,
        settings: TimetableSettings,
        weeksScope: IntRange? = null,
        sourceKey: String = "local"
    ): Int = withContext(Dispatchers.IO) {
        exportMutex.withLock {
            val pending = pendingEvents(courses, template, settings, weeksScope, sourceKey)
            if (pending.isEmpty()) return@withLock 0
            for (permission in listOf(android.Manifest.permission.READ_CALENDAR, android.Manifest.permission.WRITE_CALENDAR)) {
                check(context.checkSelfPermission(permission) == android.content.pm.PackageManager.PERMISSION_GRANTED) { "未获得日历读写权限" }
            }
            val calendarId = findOrCreateCalendar(context)
            val resolver = context.contentResolver
            val existing = mutableListOf<ExistingEvent>()
            requireNotNull(resolver.query(
                CalendarContract.Events.CONTENT_URI,
                arrayOf(CalendarContract.Events._ID, CalendarContract.Events.CUSTOM_APP_URI, CalendarContract.Events.CUSTOM_APP_PACKAGE,
                    CalendarContract.Events.TITLE, CalendarContract.Events.DTSTART, CalendarContract.Events.DTEND,
                    CalendarContract.Events.EVENT_LOCATION, CalendarContract.Events.DESCRIPTION),
                "${CalendarContract.Events.CALENDAR_ID}=? AND ${CalendarContract.Events.DELETED}=0",
                arrayOf(calendarId.toString()), null
            )) { "无法读取已导出的日程" }.use { cursor ->
                while (cursor.moveToNext()) {
                    existing.add(ExistingEvent(cursor.getLong(0), cursor.getString(1), cursor.getString(2), cursor.getString(3),
                        cursor.getLong(4), cursor.getLong(5), cursor.getString(6), cursor.getString(7)))
                }
            }
            val operations = arrayListOf<ContentProviderOperation>()
            val usedIds = mutableSetOf<Long>()
            for (event in pending) {
                val identityUri = Uri.Builder().scheme("yunshu-calendar").authority(context.packageName)
                    .appendPath(event.identity).build().toString()
                // 接管旧版完全相同的未标记日程；仅合并本应用日历里的同一课程副本。
                val matches = existing.filter { old ->
                    old.id !in usedIds && (
                        (old.identity == identityUri && old.ownerPackage == context.packageName) ||
                            (old.identity.isNullOrEmpty() && old.ownerPackage.isNullOrEmpty() &&
                                old.title == event.course.name && old.begin == event.begin.toInstant().toEpochMilli() &&
                                old.end == event.end.toInstant().toEpochMilli() && old.location.orEmpty() == event.course.location &&
                                old.description.orEmpty() == event.description)
                        )
                }.sortedBy { it.id }
                val values = ContentValues().apply {
                    put(CalendarContract.Events.CALENDAR_ID, calendarId)
                    put(CalendarContract.Events.TITLE, event.course.name)
                    put(CalendarContract.Events.DESCRIPTION, event.description)
                    put(CalendarContract.Events.EVENT_LOCATION, event.course.location)
                    put(CalendarContract.Events.DTSTART, event.begin.toInstant().toEpochMilli())
                    put(CalendarContract.Events.DTEND, event.end.toInstant().toEpochMilli())
                    put(CalendarContract.Events.EVENT_TIMEZONE, event.begin.zone.id)
                    put(CalendarContract.Events.CUSTOM_APP_PACKAGE, context.packageName)
                    put(CalendarContract.Events.CUSTOM_APP_URI, identityUri)
                }
                val first = matches.firstOrNull()
                if (first == null) {
                    // 同一事务内再断言一次，防止进程重建等并发窗口产生相同标识的新副本。
                    operations.add(ContentProviderOperation.newAssertQuery(CalendarContract.Events.CONTENT_URI)
                        .withSelection(
                            "${CalendarContract.Events.CALENDAR_ID}=? AND ${CalendarContract.Events.CUSTOM_APP_PACKAGE}=? AND ${CalendarContract.Events.CUSTOM_APP_URI}=? AND ${CalendarContract.Events.DELETED}=0",
                            arrayOf(calendarId.toString(), context.packageName, identityUri)
                        ).withExpectedCount(0).build())
                }
                operations.add(if (first == null) {
                    ContentProviderOperation.newInsert(CalendarContract.Events.CONTENT_URI).withValues(values).build()
                } else {
                    ContentProviderOperation.newUpdate(ContentUris.withAppendedId(CalendarContract.Events.CONTENT_URI, first.id))
                        .withValues(values).withExpectedCount(1).build()
                })
                for (duplicate in matches.drop(1)) {
                    operations.add(ContentProviderOperation.newDelete(ContentUris.withAppendedId(CalendarContract.Events.CONTENT_URI, duplicate.id))
                        .withExpectedCount(1).build())
                }
                usedIds.addAll(matches.map { it.id })
            }
            // 不允许 yield：由日历 Provider 在同一批次提交，任一失败均向上报告失败。
            val results = resolver.applyBatch(CalendarContract.AUTHORITY, operations)
            check(results.size == operations.size) { "日历批次未完整提交" }
            for (index in results.indices) {
                val complete = when {
                    operations[index].isInsert -> results[index].uri != null
                    operations[index].isAssertQuery -> results[index].count == 0
                    else -> results[index].count == 1
                }
                check(complete) { "日历批次存在未完成的写入" }
            }
            pending.size
        }
    }

    /** 统计将要写入的日程数（用于确认弹窗）。 */
    fun countPending(
        courses: List<Course>,
        template: ScheduleTemplate?,
        settings: TimetableSettings,
        weeksScope: IntRange? = null
    ): Int = pendingEvents(courses, template, settings, weeksScope).size
}

/** .ics 降级导出（日历写入失败或未授权时）。 */
object IcsWriter {

    fun build(
        courses: List<Course>,
        template: ScheduleTemplate?,
        settings: TimetableSettings,
        weeksScope: IntRange? = null,
        sourceKey: String = "local"
    ): String {
        val pending = CalendarExporter.pendingEvents(courses, template, settings, weeksScope, sourceKey)
        if (pending.isEmpty()) return ""
        val sb = StringBuilder()
        sb.append("BEGIN:VCALENDAR\r\n")
        sb.append("VERSION:2.0\r\n")
        sb.append("PRODID:-//YunfengTimetable//CN\r\n")
        sb.append("CALSCALE:GREGORIAN\r\n")
        val ts = java.time.format.DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss'Z'").withZone(java.time.ZoneOffset.UTC)
        val stamp = ts.format(java.time.Instant.now())
        for (event in pending) {
            sb.append("BEGIN:VEVENT\r\n")
            sb.append("UID:yunshu-${event.identity}@yunshu.time\r\n")
            sb.append("DTSTAMP:$stamp\r\n")
            sb.append("DTSTART:${ts.format(event.begin.toInstant())}\r\n")
            sb.append("DTEND:${ts.format(event.end.toInstant())}\r\n")
            sb.append("SUMMARY:${escape(event.course.name)}\r\n")
            if (event.course.location.isNotBlank()) sb.append("LOCATION:${escape(event.course.location)}\r\n")
            sb.append("DESCRIPTION:${escape(event.description)}\r\n")
            sb.append("END:VEVENT\r\n")
        }
        sb.append("END:VCALENDAR\r\n")
        return sb.toString()
    }

    private fun escape(s: String) = s.replace("\r\n", "\n").replace("\r", "\n")
        .replace("\\", "\\\\").replace(",", "\\,").replace(";", "\\;").replace("\n", "\\n")
}
