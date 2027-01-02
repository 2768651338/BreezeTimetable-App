package com.yunshu.time.edu.legacy

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException
import java.time.format.ResolverStyle

/** Validated, still-unmapped course data produced by a community adapter. */
internal data class LegacyCourseDraft(
    val name: String,
    val teacher: String,
    val position: String,
    val remark: String,
    /** ISO weekday: 1=Monday … 7=Sunday. */
    val day: Int,
    val startSection: Int,
    val endSection: Int,
    val weeks: List<Int>,
)

internal data class LegacyImportConfig(
    val semesterStartDate: String? = null,
    val semesterTotalWeeks: Int? = null,
    /** ISO weekday used as the first timetable column. Only Monday and Sunday are representable. */
    val firstDayOfWeek: Int? = null,
    val classDurationMinutes: Int? = null,
    val breakDurationMinutes: Int? = null,
    /** True when either unsupported duration preference was present, even if ignored. */
    val hasIgnoredDurationPreferences: Boolean = false,
)

internal data class LegacyTimeSlotDraft(
    val number: Int,
    val start: LocalTime,
    val end: LocalTime,
)

internal data class LegacyImportBundle(
    val courses: List<LegacyCourseDraft>,
    val config: LegacyImportConfig = LegacyImportConfig(),
    val slots: List<LegacyTimeSlotDraft> = emptyList(),
)

/**
 * Parses the JSON arguments accepted by the public adapter bridge. The adapter
 * is untrusted data: types, ranges, cardinalities and time strings are checked
 * here before anything reaches the timetable database.
 */
internal object LegacyImportParser {
    private const val MAX_COURSE_PAYLOAD = 2 * 1024 * 1024
    private const val MAX_CONFIG_PAYLOAD = 32 * 1024
    private const val MAX_SLOT_PAYLOAD = 128 * 1024
    private const val MAX_COURSES = 5000
    private const val MAX_WEEKS = 60
    private const val MAX_SECTIONS = 30
    private const val MAX_WEEK_SETTING = 52
    private val strictDate = DateTimeFormatter.ofPattern("uuuu-MM-dd").withResolverStyle(ResolverStyle.STRICT)
    private val clock = Regex("^([01]?\\d|2[0-3]):([0-5]\\d)$")

    fun parseCourses(raw: String): List<LegacyCourseDraft> {
        if (raw.isBlank() || raw.toByteArray(Charsets.UTF_8).size > MAX_COURSE_PAYLOAD) {
            throw LegacyFormatException("适配器返回的课程数据为空或超出大小限制")
        }
        val array = decode(raw) as? JsonArray
            ?: throw LegacyFormatException("适配器返回的课程数据不是数组")
        if (array.size !in 1..MAX_COURSES) throw LegacyFormatException("适配器返回的课程数量无效")
        // Check custom-time rows first. Some real adapters omit section fields
        // on early-reading rows; a precise unsupported-field refusal is more
        // truthful than a generic "missing startSection" error.
        val customCount = array.count { element ->
            (element as? JsonObject)?.get("isCustomTime")?.let(::asBoolean) == true
        }
        if (customCount > 0) {
            throw LegacyUnsupportedException(
                "不支持的字段：本次提取包含 $customCount 条按课程单独设置的上课时间（isCustomTime）。当前 Android 版本无法准确保存，已整次拒绝，未导入或覆盖任何课程。"
            )
        }
        return array.mapIndexed { index, element ->
            parseCourse(element, index + 1)
        }
    }

    private fun parseCourse(element: JsonElement, label: Int): LegacyCourseDraft {
        val obj = element as? JsonObject ?: throw LegacyFormatException("第 $label 门课程格式无效")
        val name = requiredText(obj, listOf("name", "courseName"), label, 160)
        val teacher = optionalText(obj, listOf("teacher", "teachers"), label, 200)
        val position = optionalText(obj, listOf("position", "location", "room"), label, 200)
        val remark = optionalText(obj, listOf("remark", "note"), label, 500)
        val day = optionalIntByKey(obj, listOf("day", "dayOfWeek"), label)
            ?: throw LegacyFormatException("第 $label 门课程缺少有效的 day（无法使用 dayOfWeek 或 weekday 规范化）")
        if (day !in 1..7) throw LegacyFormatException("第 $label 门课程的星期无效")
        val startElement = obj["startSection"]?.takeUnless { it is JsonNull }
        val endElement = obj["endSection"]?.takeUnless { it is JsonNull }
        val singleSection = obj["section"]?.takeUnless { it is JsonNull }
        val (start, end) = when {
            startElement != null && endElement != null -> {
                val s = asInt(startElement)
                    ?: throw LegacyFormatException("第 $label 门课程缺少有效的 startSection")
                val e = asInt(endElement)
                    ?: throw LegacyFormatException("第 $label 门课程缺少有效的 endSection")
                s to e
            }
            // `section` occurs in adapter intermediates and may reach the
            // final payload as a single section number. Only an unambiguous
            // scalar integer is accepted; objects/arrays/ranges are refused.
            startElement == null && endElement == null && singleSection != null -> {
                val s = asInt(singleSection)
                    ?: throw LegacyUnsupportedException("第 $label 门课程使用了无法规范化的 section 字段（仅支持单节次整数），已拒绝本次导入")
                s to s
            }
            else -> throw LegacyUnsupportedException("第 $label 门课程缺少成对的起止节次字段 startSection/endSection，已拒绝本次导入")
        }
        if (start !in 1..MAX_SECTIONS || end !in start..MAX_SECTIONS) {
            throw LegacyFormatException("第 $label 门课程的节次无效")
        }
        val weeksElement = obj["weeks"]?.takeUnless { it is JsonNull }
        val weeks: List<Int> = if (weeksElement != null) {
            val array = weeksElement as? JsonArray
                ?: throw LegacyFormatException("第 $label 门课程的 weeks 必须是周次数组")
            if (array.isEmpty() || array.size > MAX_WEEKS) {
                throw LegacyFormatException("第 $label 门课程的周次数量无效")
            }
            array.map { week ->
                val value = asInt(week) ?: throw LegacyFormatException("第 $label 门课程包含无效周次")
                if (value !in 1..MAX_WEEKS) throw LegacyFormatException("第 $label 门课程包含无效周次")
                value
            }.distinct().sorted()
        } else {
            // Some adapters temporarily describe a contiguous range as
            // startWeek/endWeek. Normalize only when both endpoints are
            // explicit integers; never turn missing/partial weeks into a
            // silently empty timetable row.
            val startWeek = obj["startWeek"]?.takeUnless { it is JsonNull }?.let { element ->
                asInt(element) ?: throw LegacyUnsupportedException("第 $label 门课程的 startWeek 不是整数，无法规范化周次，已拒绝本次导入")
            }
            val endWeek = obj["endWeek"]?.takeUnless { it is JsonNull }?.let { element ->
                asInt(element) ?: throw LegacyUnsupportedException("第 $label 门课程的 endWeek 不是整数，无法规范化周次，已拒绝本次导入")
            }
            if (startWeek == null || endWeek == null) {
                throw LegacyFormatException("第 $label 门课程缺少 weeks 周次数组")
            }
            if (startWeek !in 1..MAX_WEEKS || endWeek !in startWeek..MAX_WEEKS) {
                throw LegacyFormatException("第 $label 门课程的 startWeek/endWeek 周次范围无效")
            }
            (startWeek..endWeek).toList()
        }
        return LegacyCourseDraft(name, teacher, position, remark, day, start, end, weeks)
    }

    fun parseConfig(raw: String): LegacyImportConfig {
        if (raw.toByteArray(Charsets.UTF_8).size > MAX_CONFIG_PAYLOAD) {
            throw LegacyFormatException("适配器返回的学期配置超出大小限制")
        }
        val obj = decode(raw) as? JsonObject
            ?: throw LegacyFormatException("适配器返回的学期配置格式无效")
        val startDate = optionalRawText(obj, "semesterStartDate")?.takeIf { it.isNotBlank() }?.let { value ->
            try {
                LocalDate.parse(value, strictDate).toString()
            } catch (_: DateTimeParseException) {
                throw LegacyFormatException("适配器返回的开学日期无效，未导入")
            }
        }
        val totalWeeks = optionalInt(obj, "semesterTotalWeeks")?.let { value ->
            if (value == 0) null
            else if (value !in 1..MAX_WEEK_SETTING) {
                throw LegacyFormatException("适配器返回每学期 $value 周，超出当前版本支持的 1–52 周，未导入")
            } else value
        }
        val firstDay = optionalInt(obj, "firstDayOfWeek")?.let { value ->
            if (value !in 1..7) throw LegacyFormatException("适配器返回的每周起始日无效")
            if (value != 1 && value != 7) {
                throw LegacyFormatException("适配器要求每周从${weekdayName(value)}开始，当前版本仅支持周一或周日作为第一列")
            }
            value
        }
        val duration = optionalInt(obj, "defaultClassDuration")?.takeIf { it in 1..240 }
        val gap = optionalInt(obj, "defaultBreakDuration")?.takeIf { it in 0..120 }
        val hasDurationPreferences = listOf("defaultClassDuration", "defaultBreakDuration").any { key ->
            val element = obj[key]
            element != null && element !is JsonNull
        }
        return LegacyImportConfig(startDate, totalWeeks, firstDay, duration, gap, hasDurationPreferences)
    }

    fun parseSlots(raw: String): List<LegacyTimeSlotDraft> {
        if (raw.toByteArray(Charsets.UTF_8).size > MAX_SLOT_PAYLOAD) {
            throw LegacyFormatException("适配器返回的作息时间超出大小限制")
        }
        val array = decode(raw) as? JsonArray
            ?: throw LegacyFormatException("适配器返回的作息时间格式无效")
        if (array.isEmpty() || array.size > MAX_SECTIONS) {
            throw LegacyFormatException("适配器返回的作息节次数量无效")
        }
        val parsed = array.mapIndexed { index, element ->
            val obj = element as? JsonObject ?: throw LegacyFormatException("第 ${index + 1} 个作息时段格式无效")
            val number = (obj["number"] ?: obj["index"])?.let(::asInt)
                ?: throw LegacyFormatException("第 ${index + 1} 个作息时段缺少节次编号")
            val start = parseClock(optionalRawText(obj, "startTime"), "第 ${index + 1} 个作息时段的开始时间")
            val end = parseClock(optionalRawText(obj, "endTime"), "第 ${index + 1} 个作息时段的结束时间")
            if (!start.isBefore(end)) throw LegacyFormatException("第 ${index + 1} 个作息时段的结束时间必须晚于开始时间")
            LegacyTimeSlotDraft(number, start, end)
        }
        if (parsed.any { it.number !in 1..MAX_SECTIONS }) throw LegacyFormatException("适配器返回的作息节次编号无效")
        val sorted = parsed.sortedBy { it.number }
        if (sorted.map { it.number } != (1..sorted.size).toList()) {
            throw LegacyFormatException("适配器返回的作息节次不连续")
        }
        return sorted
    }

    private fun parseClock(value: String?, label: String): LocalTime {
        val match = clock.matchEntire(value?.trim().orEmpty())
            ?: throw LegacyFormatException("$label 无效")
        return LocalTime.of(match.groupValues[1].toInt(), match.groupValues[2].toInt())
    }

    private fun decode(raw: String): JsonElement {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) throw LegacyFormatException("适配器返回了空数据")
        return try {
            kotlinx.serialization.json.Json.parseToJsonElement(trimmed)
        } catch (_: Exception) {
            throw LegacyFormatException("适配器返回的数据不是有效 JSON")
        }
    }

    private fun requiredText(obj: JsonObject, keys: List<String>, label: Int, max: Int): String {
        val value = keys.firstNotNullOfOrNull { key ->
            optionalRawText(obj, key)?.takeIf { it.isNotBlank() }
        }
        if (value == null) throw LegacyFormatException("第 $label 门课程缺少 ${keys.joinToString("/")}")
        if (value.length > max) throw LegacyFormatException("第 $label 门课程的 ${keys.first()} 超出长度限制")
        return value.trim()
    }

    private fun optionalText(obj: JsonObject, keys: List<String>, label: Int, max: Int): String {
        val value = keys.firstNotNullOfOrNull { optionalRawText(obj, it) }?.trim().orEmpty()
        if (value.length > max) throw LegacyFormatException("第 $label 门课程的文本字段超出长度限制")
        return value
    }

    private fun optionalRawText(obj: JsonObject, key: String): String? {
        val element = obj[key] ?: return null
        if (element is JsonNull) return null
        val primitive = element as? JsonPrimitive ?: throw LegacyFormatException("字段 $key 必须是文本")
        if (!primitive.isString && primitive.booleanOrNull != null) {
            throw LegacyFormatException("字段 $key 必须是文本")
        }
        return primitive.content
    }

    private fun requiredInt(obj: JsonObject, key: String, label: Int): Int =
        obj[key]?.let(::asInt) ?: throw LegacyFormatException("第 $label 门课程缺少有效的 $key")

    /**
     * Returns the first present numeric alias. This is deliberately strict
     * about types (no JS-style coercion): a string label such as "Monday" or a
     * non-numeric string cannot be guessed into an ISO weekday.
     */
    private fun optionalIntByKey(obj: JsonObject, keys: List<String>, label: Int): Int? {
        for (key in keys) {
            val element = obj[key] ?: continue
            if (element is JsonNull) continue
            val value = asInt(element)
                ?: throw LegacyUnsupportedException("第 $label 门课程字段 $key 的值无法规范化为数字，已拒绝本次导入")
            return value
        }
        return null
    }

    private fun optionalInt(obj: JsonObject, key: String): Int? {
        val value = obj[key]
        if (value == null || value is JsonNull) return null
        return asInt(value) ?: throw LegacyFormatException("配置字段 $key 必须是整数")
    }

    private fun asInt(element: JsonElement): Int? {
        val primitive = element as? JsonPrimitive ?: return null
        if (primitive.isString) return null
        return primitive.intOrNull ?: primitive.doubleOrNull?.takeIf { it.isFinite() && it % 1.0 == 0.0 && it in Int.MIN_VALUE.toDouble()..Int.MAX_VALUE.toDouble() }?.toInt()
    }

    private fun asBoolean(element: JsonElement): Boolean? {
        val primitive = element as? JsonPrimitive ?: return null
        return primitive.booleanOrNull
    }

    private fun weekdayName(day: Int): String = when (day) {
        1 -> "周一"; 2 -> "周二"; 3 -> "周三"; 4 -> "周四"; 5 -> "周五"; 6 -> "周六"; else -> "周日"
    }
}
