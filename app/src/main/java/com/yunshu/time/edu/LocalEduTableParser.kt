package com.yunshu.time.edu

import com.yunshu.time.data.model.Course
import org.jsoup.Jsoup
import org.jsoup.nodes.Element

/** Local deterministic parser for the QZ weekly table and Kingosoft kbcontent layouts. */
object LocalEduTableParser {
    private val weekdays = mapOf(
        "星期一" to 0, "星期二" to 1, "星期三" to 2, "星期四" to 3,
        "星期五" to 4, "星期六" to 5, "星期日" to 6, "星期天" to 6
    )

    fun parse(html: String): List<Course> {
        require(html.isNotBlank()) { "课表页面内容为空" }
        val document = Jsoup.parse(html)
        val qz = document.select("table.qz-weeklyTable")
        val kingosoft = document.select("table#mytable, table#kbtable, .kbcontent").let { matches ->
            if (matches.any { it.tagName() == "table" }) matches.filter { it.tagName() == "table" }
            else if (matches.isNotEmpty()) document.select("table").filter { table -> table.select(".kbcontent").isNotEmpty() }
            else emptyList()
        }
        require(qz.isEmpty() || kingosoft.isEmpty()) { "同时检测到强智和青果课表，无法确定解析格式" }
        return when {
            qz.size == 1 -> parseQz(qz.single())
            qz.size > 1 -> throw IllegalArgumentException("检测到多张强智课表，无法确定要导入的课表")
            kingosoft.size == 1 -> parseKingosoft(kingosoft.single())
            kingosoft.size > 1 -> throw IllegalArgumentException("检测到多张青果课表，无法确定要导入的课表")
            else -> throw IllegalArgumentException("未识别到强智或青果的学期二维课表，请切换到二维表视图后重试")
        }
    }

    private fun grid(table: Element): List<List<Element?>> {
        // Do not accidentally treat a nested table in a course description as timetable rows.
        val rows = table.select("tr").filter { it.closest("table") == table }
        val result = MutableList(rows.size) { mutableListOf<Element?>() }
        val pending = mutableMapOf<Pair<Int, Int>, Element>()
        rows.forEachIndexed { rowIndex, row ->
            val slots = result[rowIndex]
            var col = 0
            fun ensure(index: Int) { while (slots.size <= index) slots.add(null) }
            pending.filterKeys { it.first == rowIndex }.forEach { (key, value) ->
                ensure(key.second)
                slots[key.second] = value
            }
            row.select("th, td").filter { it.closest("table") == table }.forEach { element ->
                while (pending.containsKey(rowIndex to col) || (col < slots.size && slots[col] != null)) col++
                val rowSpan = element.attr("rowspan").toIntOrNull()?.coerceAtLeast(1) ?: 1
                val colSpan = element.attr("colspan").toIntOrNull()?.coerceAtLeast(1) ?: 1
                repeat(colSpan) { offset ->
                    ensure(col + offset)
                    slots[col + offset] = element
                    if (rowSpan > 1) {
                        for (nextRow in rowIndex + 1 until minOf(rows.size, rowIndex + rowSpan)) {
                            pending[nextRow to (col + offset)] = element
                        }
                    }
                }
                col += colSpan
            }
        }
        return result
    }

    private fun parseQz(table: Element): List<Course> {
        val header = table.selectFirst("thead") ?: error("强智课表缺少星期表头")
        val headerRow = header.select("tr").firstOrNull { it.closest("table") == table }
            ?: error("强智课表缺少星期表头")
        val allRows = grid(table)
        val allTableRows = table.select("tr").filter { it.closest("table") == table }
        val headerRowIndices = header.select("tr").filter { it.closest("table") == table }
            .map(allTableRows::indexOf).filter { it >= 0 }.toSet()
        check(allTableRows.indexOf(headerRow) in headerRowIndices)
        val headerCandidates = headerRowIndices.mapNotNull { rowIndex ->
            val columns = allRows[rowIndex].mapIndexedNotNull { column, cell ->
                val day = cell?.takeIf { it.tagName() == "th" }
                    ?.let { weekdays[it.text().filterNot(Char::isWhitespace)] }
                day?.let { column to it }
            }
            columns.takeIf { it.isNotEmpty() }?.let { rowIndex to it }
        }
        val mostWeekdays = headerCandidates.maxOfOrNull { it.second.size } ?: 0
        require(mostWeekdays >= 5) { "当前页面不是可识别的学期二维课表，请切换到二维表视图" }
        val bestHeaders = headerCandidates.filter { it.second.size == mostWeekdays }
        val mappings = bestHeaders.map { (_, columns) -> columns.joinToString(",") { "${it.first}:${it.second}" } }.distinct()
        require(mappings.size == 1) { "强智课表星期表头存在歧义，无法确定课程日期" }
        val dayColumns = bestHeaders.first().second
        require(dayColumns.map { it.second }.distinct().size == dayColumns.size) {
            "强智课表星期表头存在重复日期，无法确定课程日期"
        }
        val bodyOffset = if (table.select("tbody tr").any { it.closest("table") == table }) {
            table.select("thead tr").count { it.closest("table") == table }
        } else 0
        val courses = mutableListOf<Course>()
        val seen = mutableSetOf<String>()
        allRows.drop(bodyOffset).forEach { row ->
            dayColumns.forEach dayColumn@{ (column, day) ->
                val cell = row.getOrNull(column) ?: return@dayColumn
                if (!cell.classNames().contains("qz-hasCourse")) return@dayColumn
                val names = cell.select(".qz-hasCourse-title").filter { it.closest("table") == table }
                val details = cell.select(".qz-hasCourse-detailitem").filter { it.closest("table") == table }
                val count = maxOf(names.size, details.size)
                require(count > 0) { "强智课程块缺少课程信息" }
                repeat(count) { index ->
                    val name = names.getOrNull(index)?.text()?.trim().orEmpty()
                    require(name.isNotBlank()) { "强智课表存在无课程名的课程块，无法确定课程" }
                    val detail = details.getOrNull(index)?.text().orEmpty()
                    val schedule = parseSchedule(detail)
                    val course = Course(
                        name = name,
                        teacher = field(detail, "老师"),
                        location = field(detail, "地点"),
                        dayIndex = day,
                        startSection = schedule.second.first,
                        endSection = schedule.second.last,
                        weeks = schedule.first
                    )
                    val key = courseKey(course)
                    if (seen.add(key)) courses += course
                }
            }
        }
        require(courses.isNotEmpty()) { "当前学期课表没有课程，请确认已选择本学期后重试" }
        return courses
    }

    private fun parseKingosoft(table: Element): List<Course> {
        val courses = mutableListOf<Course>()
        val seen = mutableSetOf<String>()
        grid(table).forEach { row ->
            row.forEachIndexed { day, cell ->
                if (cell == null || cell.closest("table") != table || cell.select(".kbcontent").isEmpty()) return@forEachIndexed
                cell.select("div.kbcontent").filter { it.closest("table") == table }.forEach { block ->
                    val lines = block.wholeText().split('\n').map(String::trim).filter(String::isNotEmpty)
                    require(lines.size >= 3) { "青果课表课程块格式不完整，无法确定课程信息" }
                    val schedule = parseSchedule(lines[2])
                    val course = Course(
                        name = lines[0], teacher = lines[1], location = lines.getOrElse(3) { "" },
                        dayIndex = day.also { require(it in 0..6) { "青果课表星期列超出支持范围" } }, startSection = schedule.second.first,
                        endSection = schedule.second.last, weeks = schedule.first
                    )
                    val key = courseKey(course)
                    if (seen.add(key)) courses += course
                }
            }
        }
        require(courses.isNotEmpty()) { "当前学期课表没有课程，请确认已选择本学期后重试" }
        return courses
    }

    /** Returns explicit sorted weeks and the required inclusive section range. */
    private fun parseSchedule(text: String): Pair<List<Int>, IntRange> {
        val sectionMatches = Regex("\\[([^]]*)]").findAll(text).toList()
        require(sectionMatches.size == 1) { "课程缺少唯一明确节次，无法确定上课节次" }
        val sectionText = sectionMatches.single().groupValues[1]
        val sectionMatch = Regex("\\s*(\\d{1,2})(?:\\s*[-~～至]\\s*(\\d{1,2}))?\\s*(?:节)?\\s*").matchEntire(sectionText)
            ?: error("课表节次格式无效，无法确定上课节次")
        val sectionStart = sectionMatch.groupValues[1].toInt()
        val sectionEnd = sectionMatch.groupValues[2].ifBlank { sectionMatch.groupValues[1] }.toInt()
        require(sectionStart >= 1 && sectionEnd >= sectionStart) { "课表节次格式无效，无法确定上课节次" }
        var before = text.substringBefore('[').trim()
        val timeLabel = Regex(".*?时间[:：]").find(before)
        if (timeLabel != null) before = before.substring(timeLabel.range.last + 1)
        before = before.trim().removePrefix("第")
        val parityMatches = Regex("[（(]\\s*([单双])\\s*[）)]").findAll(before).toList()
        require(parityMatches.size <= 1) { "课表周次重复标注单双周，无法确定具体周次" }
        val parity = parityMatches.singleOrNull()?.groupValues?.get(1)
        before = Regex("[（(]\\s*[单双]\\s*[）)]").replace(before, "").trim()
        val weekParts = before.split(Regex("[,，、;；]"))
        require(weekParts.isNotEmpty() && weekParts.all { part ->
            Regex("\\s*\\d{1,2}(?:\\s*[-~～至]\\s*\\d{1,2})?\\s*周?\\s*").matches(part)
        }) { "课表周次格式无效，无法确定上课周次" }
        val weeks = sortedSetOf<Int>()
        weekParts.forEach { part ->
            val match = Regex("(\\d{1,2})(?:\\s*[-~～至]\\s*(\\d{1,2}))?").find(part)
                ?: error("课表周次格式无效，无法确定上课周次")
            val start = match.groupValues[1].toInt()
            val end = match.groupValues[2].ifBlank { match.groupValues[1] }.toInt()
            require(start >= 1 && end >= start && end <= 52) { "课表周次超出第 1 至 52 周范围，请确认当前学期课表" }
            (start..end).filter { parity != "单" || it % 2 == 1 }.filter { parity != "双" || it % 2 == 0 }.forEach(weeks::add)
        }
        require(weeks.isNotEmpty()) { "课表周次为空，无法确定上课周次" }
        return weeks.toList() to (sectionStart..sectionEnd)
    }

    private fun field(text: String, label: String): String =
        Regex("$label[:：]\\s*([^;；\\n]*)").find(text)?.groupValues?.get(1)?.trim().orEmpty()

    private fun courseKey(course: Course) = listOf(
        course.name, course.teacher, course.location, course.dayIndex, course.startSection,
        course.endSection, course.weeks.joinToString(",")
    ).joinToString("\u0001")
}
