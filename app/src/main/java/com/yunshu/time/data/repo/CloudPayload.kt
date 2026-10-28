package com.yunshu.time.data.repo

import com.yunshu.time.data.datastore.TimetableSettings
import com.yunshu.time.data.model.Course
import com.yunshu.time.data.model.ScheduleTemplate
import com.yunshu.time.data.model.SectionTime
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import java.time.LocalDate
import java.time.LocalTime
import javax.inject.Inject
import javax.inject.Singleton

/**
 * 云同步 / 口令分享 JSON 负载：结构与参考实现 collectExportData 一致，
 * 可被既有后端与 H5 分享落地页（pages/share/timetable-share）直接消费。
 */
@Singleton
class CloudPayload @Inject constructor(private val json: Json) {

    // ---------- 构建 ----------

    fun build(
        courses: List<Course>,
        templates: List<ScheduleTemplate>,
        activeScheduleId: Long,
        settings: TimetableSettings,
        currentWeek: Int,
        onlyCurrentWeek: Boolean = false,
        hideRemarks: Boolean = false
    ): String {
        val activeTemplate = templates.firstOrNull { it.id == activeScheduleId }
            ?: templates.firstOrNull { it.isDefault } ?: templates.firstOrNull()
        val sectionCount = maxOf(activeTemplate?.sectionCount ?: 6, courses.maxOfOrNull { it.endSection } ?: 0)
        val sectionLabels = (1..sectionCount).map { "第${it}节" }

        val weeksWithCourses = courses.flatMapTo(mutableSetOf()) { it.weeks }
        require(weeksWithCourses.all { it in 1..52 }) { "课程周次超出学期支持范围" }
        val maxWeek = maxOf(settings.maxWeek, weeksWithCourses.maxOrNull() ?: 1, currentWeek)
        require(maxWeek in 1..52 && currentWeek in 1..maxWeek) { "学期周次无效" }
        require(courses.all { it.weeks.isNotEmpty() && it.dayIndex in 0..6 && it.startSection > 0 && it.endSection >= it.startSection }) {
            "课程位置无效，无法完整导出"
        }
        val weeks = weeksWithCourses.sorted()
        val exportedWeeks = if (onlyCurrentWeek) weeks.filter { it == currentWeek } else weeks

        val allTimetables = buildJsonObject {
            for (w in exportedWeeks) {
                put(w.toString(), buildWeekTable(courses, w, sectionCount, hideRemarks))
            }
        }

        val currentTable = allTimetables[currentWeek.toString()] ?: buildWeekTable(courses, currentWeek, sectionCount, hideRemarks)

        return buildJsonObject {
            put("sections", JsonArray(sectionLabels.map { JsonPrimitive(it) }))
            put("allTimetables", allTimetables)
            put("timetable", currentTable)
            put("currentWeek", currentWeek)
            put("maxWeek", maxWeek)
            put("startDate", settings.startDate)
            put(
                "semesterInfo",
                buildJsonObject { put("year", settings.semesterYear); put("term", settings.semesterTerm) }
            )
            put(
                "scheduleList",
                buildJsonArray {
                    templates.forEach { t ->
                        add(
                            buildJsonObject {
                                put("id", t.id)
                                put("name", t.name)
                                put("isDefault", t.isDefault)
                                put(
                                    "items",
                                    buildJsonArray {
                                        t.times.forEach { s ->
                                            add(
                                                buildJsonObject {
                                                    // H5 的时间模板 index 从 0 起，本地模型从 1 起。
                                                    put("index", s.index - 1)
                                                    put("start", s.start.toString())
                                                    put("end", s.end.toString())
                                                }
                                            )
                                        }
                                    }
                                )
                            }
                        )
                    }
                }
            )
            put("activeScheduleId", activeScheduleId)
            put("showTimeInfo", settings.showTimeInfo)
            put(
                "cardDisplaySettings",
                buildJsonObject {
                    put("cardShowLocation", settings.cardDisplay.showLocation)
                    put("cardShowTeacher", settings.cardDisplay.showTeacher)
                    put("cardShowRemark", !hideRemarks && settings.cardDisplay.showRemark)
                    put("cardShowOtherWeek", settings.cardDisplay.showOtherWeek)
                }
            )
            put("weekStartsOnSunday", settings.weekStartsOnSunday)
            put("customBgImage", if (hideRemarks) "" else settings.customBgImage)
            if (!hideRemarks) {
                put("backgroundHistory", JsonArray(settings.backgroundHistory.map { JsonPrimitive(it) }))
            }
        }.toString()
    }

    private fun buildWeekTable(
        courses: List<Course>,
        week: Int,
        sectionCount: Int,
        hideRemarks: Boolean
    ): JsonArray {
        // rows[sectionIndex0][dayIndex0] = cell | null
        val rows: Array<Array<JsonObject?>> = Array(sectionCount) { arrayOfNulls(7) }
        val sorted = courses.filter { it.weeks.contains(week) }.sortedBy { it.id }
        for (c in sorted) {
            if (c.dayIndex !in 0..6) continue
            for (s in c.startSection..c.endSection) {
                val r = s - 1
                if (r !in rows.indices) continue
                val cell = rows[r][c.dayIndex]
                if (cell == null) {
                    rows[r][c.dayIndex] = cellOf(c, hideRemarks)
                } else {
                    // 同格多课程：追加进 overlaps
                    val overlaps = (cell["overlaps"] as? JsonArray) ?: JsonArray(emptyList())
                    rows[r][c.dayIndex] = buildJsonObject {
                        cell.forEach { (k, v) -> if (k != "overlaps") put(k, v) }
                        put("overlaps", JsonArray(overlaps + cellOf(c, hideRemarks)))
                    }
                }
            }
        }
        return JsonArray(rows.map { row -> JsonArray(row.map { it ?: JsonNull }) })
    }

    private fun cellOf(c: Course, hideRemarks: Boolean): JsonObject = buildJsonObject {
        put("name", c.name)
        put("location", c.location)
        put("teacher", c.teacher)
        put("remark", if (hideRemarks) "" else c.remark)
        // 保留相邻同名课和同名重叠课各自的跨度；既有 H5 忽略这些扩展字段。
        put("nativeStartSection", c.startSection)
        put("nativeEndSection", c.endSection)
    }

    // ---------- 解析（云恢复 / 口令导入） ----------

    data class ParsedSnapshot(
        val courses: List<Course>,
        val maxWeek: Int,
        val startDate: String,
        val semesterYear: String,
        val semesterTerm: Int,
        val weekStartsOnSunday: Boolean,
        val templates: List<ScheduleTemplate> = emptyList(),
        val activeScheduleId: Long? = null,
        val currentWeek: Int = 1,
        val cloudUpdatedAt: Long = 0L,
        val showTimeInfo: Boolean? = null,
        val cardDisplay: TimetableSettings.CardDisplay? = null,
        val customBgImage: String? = null,
        val backgroundHistory: List<String>? = null,
        val sectionCount: Int = 0
    )

    private data class CourseDetails(val name: String, val location: String, val teacher: String, val remark: String)
    private data class CellKey(val details: CourseDetails, val start: Int?, val end: Int?)
    private data class Block(
        val day: Int, val start: Int, val end: Int, val details: CourseDetails, val occurrence: Int = 0
    )

    private fun JsonObject.text(key: String): String? = (this[key] as? JsonPrimitive)?.contentOrNull
    private fun JsonObject.number(key: String): Int? = (this[key] as? JsonPrimitive)?.intOrNull
    private fun JsonObject.flag(key: String): Boolean? = (this[key] as? JsonPrimitive)?.booleanOrNull

    fun parseSnapshot(text: String): ParsedSnapshot {
        val root = json.parseToJsonElement(text).jsonObject
        val currentWeek = root.number("currentWeek") ?: 1
        require(currentWeek in 1..52) { "课表当前周次无效" }
        val table = when (val all = root["allTimetables"]) {
            is JsonObject -> all
            null, JsonNull -> {
                val current = root["timetable"] as? JsonArray
                    ?: throw IllegalArgumentException("备份缺少有效课表数据")
                JsonObject(mapOf(currentWeek.toString() to current))
            }
            else -> throw IllegalArgumentException("备份课表格式无效")
        }
        val declaredMaxWeek = root.number("maxWeek") ?: 20
        require(declaredMaxWeek in 1..52) { "备份学期周数无效" }
        val weekNumbers = table.keys.map {
            it.toIntOrNull()?.takeIf { week -> week in 1..52 }
                ?: throw IllegalArgumentException("备份包含无效周次")
        }
        val maxWeek = maxOf(declaredMaxWeek, weekNumbers.maxOrNull() ?: 1, currentWeek)
        val startDate = root.text("startDate") ?: ""
        if (startDate.isNotBlank()) LocalDate.parse(startDate)
        val semester = root["semesterInfo"] as? JsonObject
        val semesterYear = semester?.text("year") ?: ""
        val semesterTerm = semester?.number("term") ?: 1
        val weekStartsOnSunday = root.flag("weekStartsOnSunday") ?: false
        val blocks = LinkedHashMap<Block, MutableSet<Int>>()
        var sectionCount = (root["sections"] as? JsonArray)?.size ?: 0

        // 先在每周内按列恢复连续跨度和重叠层数，再跨周聚合同一完整课程块。
        for ((weekKey, weekEl) in table) {
            val w = weekKey.toInt()
            val rows = (weekEl as? JsonArray)?.map { row ->
                (row as? JsonArray)?.also { require(it.size == 7) { "备份课表须包含七天" } }
                    ?: throw IllegalArgumentException("备份课表行格式无效")
            } ?: throw IllegalArgumentException("备份周课表格式无效")
            sectionCount = maxOf(sectionCount, rows.size)
            val occurrences = mutableMapOf<Block, Int>()
            for (day in 0..6) {
                val active = linkedMapOf<CellKey, MutableList<Int>>()
                for (r in 0..rows.size) {
                    val counts = linkedMapOf<CellKey, Int>()
                    if (r < rows.size) {
                        val cell = rows[r][day]
                        require(cell is JsonObject || cell == JsonNull) { "备份课程格格式无效" }
                        val pending = ArrayDeque<JsonObject>()
                        if (cell is JsonObject) pending.addLast(cell)
                        while (pending.isNotEmpty()) {
                            val entry = pending.removeFirst()
                            val name = entry.text("name")
                            if (!name.isNullOrBlank()) {
                                val start = entry.number("nativeStartSection")
                                val end = entry.number("nativeEndSection")
                                require((start == null && end == null) ||
                                    (start != null && end != null && start in 1..(r + 1) && end in (r + 1)..rows.size)) {
                                    "备份课程跨度无效"
                                }
                                val key = CellKey(
                                    CourseDetails(name, entry.text("location") ?: "", entry.text("teacher") ?: "", entry.text("remark") ?: ""),
                                    start, end
                                )
                                counts[key] = (counts[key] ?: 0) + 1
                            }
                            when (val overlaps = entry["overlaps"]) {
                                null, JsonNull -> Unit
                                is JsonArray -> overlaps.forEach {
                                    pending.addLast(it as? JsonObject ?: throw IllegalArgumentException("重叠课程格式无效"))
                                }
                                else -> throw IllegalArgumentException("重叠课程格式无效")
                            }
                        }
                    }
                    for (key in (active.keys + counts.keys).toSet()) {
                        val starts = active.getOrPut(key) { mutableListOf() }
                        val count = counts[key] ?: 0
                        while (starts.size > count) {
                            val block = Block(day, starts.removeAt(starts.lastIndex), r, key.details)
                            val occurrence = occurrences[block] ?: 0
                            occurrences[block] = occurrence + 1
                            blocks.getOrPut(block.copy(occurrence = occurrence)) { mutableSetOf() }.add(w)
                        }
                        while (starts.size < count) starts.add(r + 1)
                        if (starts.isEmpty()) active.remove(key)
                    }
                }
            }
        }

        var colorOrder = 0
        val nameColors = LinkedHashMap<String, Int>()
        val courses = blocks.map { (block, weeks) ->
            val name = block.details.name
            val color = nameColors.getOrPut(name) { colorOrder++ }
            Course(
                id = 0,
                name = name,
                location = block.details.location,
                teacher = block.details.teacher,
                remark = block.details.remark,
                dayIndex = block.day,
                startSection = block.start,
                endSection = block.end,
                weeks = weeks.sorted(),
                colorIndex = color
            )
        }
        val (templates, activeScheduleId) = parseTemplates(root)
        val display = root["cardDisplaySettings"] as? JsonObject
        return ParsedSnapshot(
            courses = courses,
            maxWeek = maxWeek,
            startDate = startDate,
            semesterYear = semesterYear,
            semesterTerm = semesterTerm,
            weekStartsOnSunday = weekStartsOnSunday,
            templates = templates,
            activeScheduleId = activeScheduleId,
            currentWeek = currentWeek,
            showTimeInfo = root.flag("showTimeInfo"),
            cardDisplay = display?.let {
                TimetableSettings.CardDisplay(
                    showLocation = it.flag("cardShowLocation") ?: true,
                    showTeacher = it.flag("cardShowTeacher") ?: true,
                    showRemark = it.flag("cardShowRemark") ?: true,
                    showOtherWeek = it.flag("cardShowOtherWeek") ?: false
                )
            },
            customBgImage = root.text("customBgImage"),
            backgroundHistory = (root["backgroundHistory"] as? JsonArray)?.map {
                (it as? JsonPrimitive)?.contentOrNull ?: throw IllegalArgumentException("背景历史格式无效")
            },
            sectionCount = sectionCount
        )
    }

    private fun parseTemplates(root: JsonObject): Pair<List<ScheduleTemplate>, Long?> {
        val entries = when (val schedules = root["scheduleList"]) {
            null, JsonNull -> return emptyList<ScheduleTemplate>() to null
            is JsonArray -> schedules.map { it as? JsonObject ?: throw IllegalArgumentException("时间模板格式无效") }
            else -> throw IllegalArgumentException("时间模板格式无效")
        }
        val sourceIds = entries.map { it.text("id")?.takeIf { id -> id.isNotBlank() } ?: throw IllegalArgumentException("时间模板缺少编号") }
        require(sourceIds.distinct().size == sourceIds.size) { "备份时间模板编号重复" }
        val reserved = sourceIds.mapNotNull { it.toLongOrNull()?.takeIf { id -> id > 0 } }.toSet()
        val ids = linkedMapOf<String, Long>()
        var nextId = 1L
        val templates = entries.mapIndexed { position, entry ->
            val sourceId = sourceIds[position]
            val numericId = sourceId.toLongOrNull()?.takeIf { it > 0 && it !in ids.values }
            val id = numericId ?: run {
                while (nextId in reserved || nextId in ids.values) nextId++
                nextId++
            }
            ids[sourceId] = id
            val items = (entry["items"] as? JsonArray)?.map {
                it as? JsonObject ?: throw IllegalArgumentException("时间模板节次格式无效")
            } ?: throw IllegalArgumentException("时间模板缺少节次")
            require(items.isNotEmpty()) { "时间模板不能为空" }
            val zeroBased = items.any { it.number("index") == 0 }
            val times = items.mapIndexed { index, item ->
                val section = item.number("index")?.let { if (zeroBased) it + 1 else it } ?: (index + 1)
                val start = LocalTime.parse(item.text("start") ?: throw IllegalArgumentException("时间模板缺少开始时间"))
                val end = LocalTime.parse(item.text("end") ?: throw IllegalArgumentException("时间模板缺少结束时间"))
                require(start < end) { "时间模板结束时间须晚于开始时间" }
                SectionTime(section, start, end)
            }.sortedBy { it.index }
            require(times.map { it.index } == (1..times.size).toList()) { "时间模板节次须从第一节起连续排列" }
            ScheduleTemplate(id, entry.text("name") ?: "导入时间表", entry.flag("isDefault") ?: false, times)
        }
        val activeId = root.text("activeScheduleId")?.let { ids[it] }
        return templates to activeId
    }

    // ---------- 教务 / AI 解析课程协议 ----------

    /**
     * [{courseName, teacher, location, dayIndex(0-6), sections:{start,end}(1起), weeks:[{start,end}]}]
     */
    fun parseEduCourses(text: String): List<Course> {
        val root = try {
            json.parseToJsonElement(text)
        } catch (error: kotlinx.serialization.SerializationException) {
            throw IllegalArgumentException("教务课程 JSON 格式无效，本批未导入，请重新解析", error)
        }
        val arr: JsonArray = when (root) {
            is JsonArray -> root
            is JsonObject -> (root["data"] as? JsonObject)?.get("courses") as? JsonArray
                ?: root["courses"] as? JsonArray
                ?: throw IllegalArgumentException("教务解析结果缺少有效课程数组，本批未导入")
            else -> throw IllegalArgumentException("教务解析结果必须包含课程数组，本批未导入")
        }
        require(arr.isNotEmpty()) { "未解析到课程，本批未导入，请打开当前学期课表后重试" }

        fun invalid(index: Int, field: String, reason: String): Nothing =
            throw IllegalArgumentException("第${index + 1}条课程的 $field $reason；本批未导入，请重新解析当前学期课表")

        fun integer(obj: JsonObject, key: String, index: Int, field: String): Int {
            val value = obj[key] as? JsonPrimitive
            if (value == null || value.isString) invalid(index, field, "必须是整数")
            return value.intOrNull ?: invalid(index, field, "必须是整数")
        }

        fun optionalText(obj: JsonObject, key: String, index: Int): String = when (val value = obj[key]) {
            null, JsonNull -> ""
            is JsonPrimitive -> if (value.isString) value.content else invalid(index, key, "必须是字符串")
            else -> invalid(index, key, "必须是字符串")
        }

        // 一条记录或一个周次段无效即整批失败，不允许过滤后返回部分成功。
        return arr.mapIndexed { index, element ->
            val obj = element as? JsonObject ?: invalid(index, "record", "必须是课程对象")
            val name = (obj["courseName"] as? JsonPrimitive)?.takeIf { it.isString }?.contentOrNull
                ?.takeIf { it.isNotBlank() } ?: invalid(index, "courseName", "必须是非空字符串")
            val teacher = optionalText(obj, "teacher", index)
            val location = optionalText(obj, "location", index)
            val day = integer(obj, "dayIndex", index, "dayIndex")
            if (day !in 0..6) invalid(index, "dayIndex", "必须在0至6之间")

            val sections = obj["sections"] as? JsonObject ?: invalid(index, "sections", "必须明确提供起止节次")
            val start = integer(sections, "start", index, "sections.start")
            val end = integer(sections, "end", index, "sections.end")
            if (start < 1 || end < start) invalid(index, "sections", "必须满足1 ≤ start ≤ end")

            val ranges = obj["weeks"] as? JsonArray ?: invalid(index, "weeks", "必须是非空周次段数组")
            if (ranges.isEmpty()) invalid(index, "weeks", "不能为空")
            val weeks = sortedSetOf<Int>()
            ranges.forEachIndexed { rangeIndex, rangeElement ->
                val field = "weeks[${rangeIndex + 1}]"
                val range = rangeElement as? JsonObject ?: invalid(index, field, "必须是起止周次对象")
                val first = integer(range, "start", index, "$field.start")
                val last = integer(range, "end", index, "$field.end")
                if (first < 1 || last < first || last > 60) {
                    invalid(index, field, "必须满足1 ≤ start ≤ end ≤ 60")
                }
                if (last > 52) invalid(index, field, "超出本客户端第1至52周的支持范围")
                // 仅合并同一课程内重复的周次，不合并或删除课程记录。
                weeks.addAll(first..last)
            }

            Course(
                id = 0, name = name, location = location, teacher = teacher,
                dayIndex = day, startSection = start, endSection = end,
                weeks = weeks.toList(), colorIndex = 0
            )
        }
    }
}
