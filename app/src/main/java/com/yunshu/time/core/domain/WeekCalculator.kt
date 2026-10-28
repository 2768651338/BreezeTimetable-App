package com.yunshu.time.core.domain

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.temporal.ChronoUnit

/**
 * 周次计算：与参考实现三方同构（页面 / 小组件 / 日历导出统一使用）。
 * 0 点对齐、周起始日可切换（周一 / 周日）、clamp [1, maxWeek]，
 * 未开学 preTerm（开学日期在未来）与结课 postTerm（超出总周数）双向守卫。
 */
object WeekCalculator {

    data class WeekInfo(val week: Int, val preTerm: Boolean, val postTerm: Boolean)

    /** 某日期所处学期周（1 起）；开学当周的周起始日为第 1 周起点。 */
    fun computeCurrentWeek(
        startDate: LocalDate,
        maxWeek: Int,
        today: LocalDate,
        weekStartsOnSunday: Boolean
    ): WeekInfo {
        if (today.isBefore(startDate)) return WeekInfo(week = 1, preTerm = true, postTerm = false)
        val anchor = weekStartOf(startDate, weekStartsOnSunday)
        val current = weekStartOf(today, weekStartsOnSunday)
        val diff = ChronoUnit.WEEKS.between(anchor, current).toInt() + 1
        return when {
            diff > maxWeek -> WeekInfo(week = maxWeek, preTerm = false, postTerm = true)
            diff < 1 -> WeekInfo(week = 1, preTerm = true, postTerm = false)
            else -> WeekInfo(week = diff, preTerm = false, postTerm = false)
        }
    }

    /** 该日期所在周的起始日（周一或周日）。 */
    fun weekStartOf(date: LocalDate, weekStartsOnSunday: Boolean): LocalDate {
        return if (weekStartsOnSunday) {
            if (date.dayOfWeek == DayOfWeek.SUNDAY) date else date.minusDays(date.dayOfWeek.value.toLong())
        } else {
            date.minusDays((date.dayOfWeek.value - 1).toLong())
        }
    }

    /** 第 [week] 教学周 7 天的日期（按网格列序 = 周起始日顺序）。 */
    fun weekDates(
        startDate: LocalDate,
        week: Int,
        weekStartsOnSunday: Boolean
    ): List<LocalDate> {
        val anchor = weekStartOf(startDate, weekStartsOnSunday)
        val start = anchor.plusWeeks((week - 1).toLong())
        return (0..6).map { start.plusDays(it.toLong()) }
    }

    /** 第 [week] 教学周第 [dayIndex] 列（0 基）对应日期；越界返回 null。 */
    fun dateOf(
        startDate: LocalDate,
        week: Int,
        dayIndex: Int,
        weekStartsOnSunday: Boolean
    ): LocalDate? {
        if (week < 1 || dayIndex !in 0..6) return null
        return weekDates(startDate, week, weekStartsOnSunday).getOrNull(dayIndex)
    }

    /** 今日是星期几对应的网格列（0 基，按周起始日）。 */
    fun todayColumn(today: LocalDate, weekStartsOnSunday: Boolean): Int {
        return if (weekStartsOnSunday) {
            (today.dayOfWeek.value % 7)
        } else {
            today.dayOfWeek.value - 1
        }
    }
}
