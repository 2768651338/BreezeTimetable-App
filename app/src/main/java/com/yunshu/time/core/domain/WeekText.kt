package com.yunshu.time.core.domain

/**
 * 上课周次文案：明确周次和单双周实际范围；卡片超长缩略为「多周」。
 */
object WeekText {

    /** 合并连续周为闭区间列表，如 {1,2,3,7} -> [1..3, 7..7]。 */
    fun mergeRanges(weeks: Collection<Int>): List<IntRange> {
        val sorted = weeks.filter { it >= 1 }.distinct().sorted()
        if (sorted.isEmpty()) return emptyList()
        val ranges = mutableListOf<IntRange>()
        var start = sorted.first()
        var prev = start
        for (w in sorted.drop(1)) {
            if (w == prev + 1) {
                prev = w
            } else {
                ranges.add(start..prev)
                start = w
                prev = w
            }
        }
        ranges.add(start..prev)
        return ranges
    }

    /** 展开为显式周次集合。 */
    fun expand(text: String): Set<Int> {
        val result = mutableSetOf<Int>()
        val clean = text.trim().removeSuffix("周")
        if (clean.isEmpty()) return result
        for (part in clean.split(",", "，", ";", "；")) {
            val seg = part.trim()
            if (seg.isEmpty()) continue
            val dash = seg.split("-", "–", "~", "～")
            if (dash.size == 2) {
                val a = dash[0].trim().toIntOrNull() ?: continue
                val b = dash[1].trim().toIntOrNull() ?: continue
                if (a in 1..200 && b in 1..200 && a <= b) result.addAll(a..b)
            } else {
                val n = seg.toIntOrNull()
                if (n != null && n in 1..200) result.add(n)
            }
        }
        return result
    }

    /** 压缩为存储文本，如 "1-4,7"。 */
    fun compress(weeks: Collection<Int>): String {
        return mergeRanges(weeks).joinToString(",") { r ->
            if (r.first == r.last) "${r.first}" else "${r.first}-${r.last}"
        }
    }

    /** 单项如「8周」，连续隔周如「2-6周（双周）」；卡片文案超过12字符时缩略。 */
    fun format(weeks: Collection<Int>): String {
        val sorted = weeks.filter { it >= 1 }.distinct().sorted()
        if (sorted.isEmpty()) return ""
        val min = sorted.first()
        val max = sorted.last()
        val allOdd = sorted.all { it % 2 == 1 }
        val allEven = sorted.all { it % 2 == 0 }
        val coversEveryOther = sorted.size == (max - min) / 2 + 1
        val text = when {
            sorted.size == 1 -> "${min}周"
            allOdd && coversEveryOther -> "${min}-${max}周（单周）"
            allEven && coversEveryOther -> "${min}-${max}周（双周）"
            else -> compress(sorted) + "周"
        }
        return if (text.length > 12) "多周" else text
    }
}
