package com.yunshu.time.data.model

import java.time.LocalTime
import kotlinx.serialization.Serializable

/** 节次时间（index 1 起）。 */
data class SectionTime(val index: Int, val start: LocalTime, val end: LocalTime)

/** 上课时间模板（多套时间表）。 */
data class ScheduleTemplate(
    val id: Long = 0,
    val name: String,
    val isDefault: Boolean = false,
    val times: List<SectionTime>
) {
    val sectionCount: Int get() = times.size
}

/**
 * 课程（关系型建模，网格按需展开）。
 * dayIndex 0 基网格列；startSection/endSection 1 起且闭区间；weeks 为教学周显式集合。
 */
@Serializable
data class Course(
    val id: Long = 0,
    val name: String,
    val location: String = "",
    val teacher: String = "",
    val remark: String = "",
    val dayIndex: Int,
    val startSection: Int,
    val endSection: Int,
    val weeks: List<Int>,
    val colorIndex: Int = 0,
    val updatedAt: Long = 0
)

/** 考试：教务排考（edu）或本地手动（local）。 */
data class Exam(
    val id: Long = 0,
    val source: String = SOURCE_LOCAL,
    val courseName: String,
    val examType: String = "",
    val examDate: String,   // YYYY-MM-DD
    val startTime: String,  // HH:mm
    val endTime: String,    // HH:mm
    val room: String = "",
    val remark: String = ""
) {
    companion object {
        const val SOURCE_EDU = "edu"
        const val SOURCE_LOCAL = "local"
        const val LOCAL_LIMIT = 100
    }
}

/** 视图模式。 */
enum class ViewMode { CLASS, EXAM }

/** 课程卡显示开关。 */
data class CardDisplaySettings(
    val showLocation: Boolean = true,
    val showTeacher: Boolean = true,
    val showRemark: Boolean = true,
    val showOtherWeek: Boolean = false
)

/** 小组件显示配置。 */
data class WidgetDisplayConfig(
    val smallMode: String = MODE_NEXT, // next | list
    val maxCourses: Int = 3
) {
    companion object {
        const val MODE_NEXT = "next"
        const val MODE_LIST = "list"
    }
}

/** 课前提醒配置。 */
data class ReminderSettings(
    val enabled: Boolean = false,
    val minutes: Int = 15,
    val tomorrowEnabled: Boolean = false,
    val nextDaySummaryEnabled: Boolean = false
)

/** 伙伴关系（云端）。 */
data class PartnerRelation(
    val hasRelation: Boolean,
    val partnerUid: Long = 0,
    val relationType: String = "",
    val customLabel: String = "",
    val shareTimetable: Boolean = false
)

/** 默认 12 节时间模板（与参考实现一致）。 */
object DefaultSchedule {
    val TIMES: List<SectionTime> = listOf(
        Pair("08:20", "09:00"), Pair("09:05", "09:45"), Pair("09:50", "10:35"),
        Pair("10:45", "11:25"), Pair("11:30", "12:10"), Pair("14:30", "15:10"),
        Pair("15:15", "15:55"), Pair("16:10", "16:50"), Pair("16:55", "17:35"),
        Pair("19:30", "20:10"), Pair("20:15", "20:55"), Pair("21:00", "21:40")
    ).mapIndexed { i, (s, e) -> SectionTime(i + 1, LocalTime.parse(s), LocalTime.parse(e)) }
}
