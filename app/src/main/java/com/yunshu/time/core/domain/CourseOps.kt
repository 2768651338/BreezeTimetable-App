package com.yunshu.time.core.domain

import com.yunshu.time.data.model.Course
import com.yunshu.time.data.model.SectionTime

/**
 * 课程网格运算：单格多课程（重叠保留）、连排跨度反推、时间冲突预检、
 * 非本周幽灵课、课程色序分配。参考实现 timetable-cell.js / 冲突逻辑的原生翻译。
 */
object CourseOps {

    /** 课程内容签名：名称/地点/教师/备注，用于连排反推与去重。 */
    fun signature(course: Course): String =
        listOf(course.name, course.location, course.teacher, course.remark)
            .joinToString("\u0001") { it.trim() }

    /** 课程在指定周是否上课。 */
    fun attends(course: Course, week: Int): Boolean = course.weeks.contains(week)

    /**
     * 指定周指定格的所有课程（同格多门：按写入顺序，首门平铺展示，其余进 overlaps）。
     * 返回按写入顺序（id 升序）。
     */
    fun cellCourses(courses: List<Course>, week: Int, dayIndex: Int, section: Int): List<Course> {
        return courses
            .filter { it.dayIndex == dayIndex && it.startSection <= section && it.endSection >= section && attends(it, week) }
            .sortedBy { it.id }
    }

    /**
     * 反推某课程在 [week] 的连排跨度（同签名连续节次合并），返回 null 表示该周此节无课。
     */
    fun spanAt(courses: List<Course>, week: Int, dayIndex: Int, section: Int): Pair<Course, Int>? {
        val cell = cellCourses(courses, week, dayIndex, section)
        if (cell.isEmpty()) return null
        val course = cell.first()
        var start = course.startSection
        var end = course.endSection
        // 向上合并
        while (start > 1) {
            val above = cellCourses(courses, week, dayIndex, start - 1)
            if (above.isNotEmpty() && signature(above.first()) == signature(course) &&
                above.first().startSection <= start - 1 && above.first().endSection >= start - 1
            ) start-- else break
        }
        // 向下合并
        while (true) {
            val below = cellCourses(courses, week, dayIndex, end + 1)
            if (below.isNotEmpty() && signature(below.first()) == signature(course) &&
                below.first().startSection <= end + 1 && below.first().endSection >= end + 1
            ) end++ else break
        }
        return course to (end - start + 1)
    }

    /**
     * 冲突预检：候选（day + 节次区间 + 周次集合）与现有课程的节次在任一共同周内重叠。
     * [excludeId] 用于编辑场景排除自身。
     */
    fun findConflicts(
        dayIndex: Int,
        startSection: Int,
        endSection: Int,
        weeks: Set<Int>,
        existing: List<Course>,
        excludeId: Long? = null
    ): List<Course> {
        return existing.filter { course ->
            course.id != excludeId &&
                course.dayIndex == dayIndex &&
                course.startSection <= endSection &&
                course.endSection >= startSection &&
                course.weeks.any { it in weeks }
        }
    }

    /**
     * 节次多选集合 → 连排区间列表（非连续自动拆分为多块）。
     * 如 {1,2,3,6} -> [1..3, 6..6]。
     */
    fun normalizeRuns(sections: Collection<Int>): List<IntRange> {
        val sorted = sections.filter { it >= 1 }.distinct().sorted()
        if (sorted.isEmpty()) return emptyList()
        val runs = mutableListOf<IntRange>()
        var start = sorted.first()
        var prev = start
        for (s in sorted.drop(1)) {
            if (s == prev + 1) prev = s
            else {
                runs.add(start..prev)
                start = s
                prev = s
            }
        }
        runs.add(start..prev)
        return runs
    }

    /** 课程色序：同名沿用已有色号，新名字按出现顺序取下一色。 */
    fun colorIndexFor(name: String, existing: List<Course>): Int {
        val order = LinkedHashMap<String, Int>()
        for (c in existing.sortedBy { it.id }) {
            if (!order.containsKey(c.name)) order[c.name] = order.size
        }
        return order[name] ?: order.size
    }

    /**
     * 幽灵课：[week] 无课但其他周同日同节有课。返回 (展示周次文本, 课程)。
     * 每格最多展示一条（取节次跨度最大者）。
     */
    fun ghostCourse(courses: List<Course>, week: Int, dayIndex: Int, section: Int): Course? {
        val others = courses.filter {
            it.dayIndex == dayIndex && it.startSection <= section && it.endSection >= section && !attends(it, week)
        }
        if (others.isEmpty()) return null
        // 优先展示与该节起始对齐的课程
        return others.minByOrNull { it.startSection * 100 - it.endSection }
    }

    /** 某周第 [dayIndex] 天的课程块（合并连排，按开始节次排序）。 */
    fun dayBlocks(courses: List<Course>, week: Int, dayIndex: Int): List<Course> {
        return courses.filter { it.dayIndex == dayIndex && attends(it, week) }
    }

    /** 当前课程与今日下一门课程，按真实开始时间排序，不依赖课程的保存顺序。 */
    fun nowAndNext(
        courses: List<Course>,
        week: Int,
        dayIndex: Int,
        times: List<SectionTime>,
        now: java.time.LocalTime
    ): Pair<Course?, Course?> {
        val today = courses.filter { it.dayIndex == dayIndex && attends(it, week) }
            .filter { c ->
                val start = times.getOrNull(c.startSection - 1)
                val end = times.getOrNull(c.endSection - 1)
                c.startSection <= c.endSection && start != null && end != null && start.start.isBefore(end.end)
            }
            .sortedWith(compareBy<Course> { times[it.startSection - 1].start }
                .thenBy { times[it.endSection - 1].end }.thenBy { it.id })
        val current = today.firstOrNull { c ->
            val st = times.getOrNull(c.startSection - 1)
            val en = times.getOrNull(c.endSection - 1)
            st != null && en != null && !now.isBefore(st.start) && now.isBefore(en.end)
        }
        val next = today.firstOrNull { c ->
            val st = times.getOrNull(c.startSection - 1)
            st != null && st.start.isAfter(now)
        }
        return current to next
    }
}
