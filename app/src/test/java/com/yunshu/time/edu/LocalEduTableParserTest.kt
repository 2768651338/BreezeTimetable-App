package com.yunshu.time.edu

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class LocalEduTableParserTest {
    @Test
    fun parsesQzWeeklyTableWithWeekdayHeadersAndExplicitSchedule() {
        val html = """
            <table class="qz-weeklyTable">
              <thead><tr><th>节次</th><th>星期一</th><th>星期二</th><th>星期三</th><th>星期四</th><th>星期五</th></tr></thead>
              <tbody><tr><td>1-2</td><td class="qz-hasCourse"><span class="qz-hasCourse-title">高等数学</span><span class="qz-hasCourse-detailitem">老师：张老师;时间：1-5周,7周[1-2节];地点：A101</span></td></tr></tbody>
            </table>
        """.trimIndent()

        val course = LocalEduTableParser.parse(html).single()
        assertEquals("高等数学", course.name)
        assertEquals("张老师", course.teacher)
        assertEquals("A101", course.location)
        assertEquals(0, course.dayIndex)
        assertEquals(1, course.startSection)
        assertEquals(2, course.endSection)
        assertEquals(listOf(1, 2, 3, 4, 5, 7), course.weeks)
    }

    @Test
    fun parsesKingosoftKbcontentWithoutGuessingRowAsSection() {
        val html = """
            <table id="mytable"><tbody><tr>
              <td><div class="kbcontent">大学英语<br>李老师<br>1-16周(单)[3-4节]<br>综合楼202</div></td>
              <td></td><td></td><td></td><td></td><td></td><td></td>
            </tr></tbody></table>
        """.trimIndent()

        val course = LocalEduTableParser.parse(html).single()
        assertEquals("大学英语", course.name)
        assertEquals("李老师", course.teacher)
        assertEquals("综合楼202", course.location)
        assertEquals(0, course.dayIndex)
        assertEquals(3, course.startSection)
        assertEquals(4, course.endSection)
        assertEquals((1..15 step 2).toList(), course.weeks)
    }

    @Test
    fun rejectsAmbiguousTablesAndMissingSchedule() {
        assertThrows(IllegalArgumentException::class.java) {
            LocalEduTableParser.parse("<table class='qz-weeklyTable'></table><table class='qz-weeklyTable'></table>")
        }
        assertThrows(IllegalArgumentException::class.java) {
            LocalEduTableParser.parse("""
                <table id="mytable"><tr><td><div class="kbcontent">课程<br>教师<br>仅有周次</div></td></tr></table>
            """.trimIndent())
        }
    }

    @Test
    fun rejectsUnknownMarkupAndContradictoryParity() {
        assertThrows(IllegalArgumentException::class.java) { LocalEduTableParser.parse("<p>unrelated</p>") }
        assertThrows(IllegalArgumentException::class.java) {
            LocalEduTableParser.parse("""
                <table id="mytable"><tr><td><div class="kbcontent">课程<br>教师<br>1-16周(单双)[1节]</div></td></tr></table>
            """.trimIndent())
        }
    }

    @Test
    fun respectsPhysicalQzColumnWhenWeekendHeadersAreMissing() {
        val html = """
            <table class="qz-weeklyTable">
              <thead><tr><th>节次</th><th>星期一</th><th>星期三</th><th>星期四</th><th>星期五</th><th>星期六</th></tr></thead>
              <tbody><tr><td>1</td><td></td><td class="qz-hasCourse"><span class="qz-hasCourse-title">物理</span><span class="qz-hasCourse-detailitem">时间：2-4周[1节]</span></td><td></td><td></td><td></td></tr></tbody>
            </table>
        """.trimIndent()
        assertEquals(2, LocalEduTableParser.parse(html).single().dayIndex)
    }

    @Test
    fun expandsQzRowspanAndIgnoresNestedCourseTables() {
        val html = """
            <table class="qz-weeklyTable">
              <thead><tr><th>节次</th><th>星期一</th><th>星期二</th><th>星期三</th><th>星期四</th><th>星期五</th></tr></thead>
              <tbody>
                <tr><td rowspan="2">1-2</td><td rowspan="2" class="qz-hasCourse"><span class="qz-hasCourse-title">合班课</span><span class="qz-hasCourse-detailitem">时间：1-8周[1-2节]</span><table><tr><td class="qz-hasCourse"><span class="qz-hasCourse-title">伪嵌套</span></td></tr></table></td><td></td><td></td><td></td><td></td></tr>
                <tr><td></td><td></td><td></td><td></td></tr>
              </tbody>
            </table>
        """.trimIndent()
        val courses = LocalEduTableParser.parse(html)
        assertEquals(1, courses.size)
        assertEquals("合班课", courses.single().name)
    }

    @Test
    fun rejectsMalformedRangesAndRepeatedSectionMarkers() {
        assertThrows(IllegalArgumentException::class.java) {
            LocalEduTableParser.parse("""
                <table id="mytable"><tr><td><div class="kbcontent">课程<br>教师<br>1-0周[1节]</div></td></tr></table>
            """.trimIndent())
        }
        assertThrows(IllegalArgumentException::class.java) {
            LocalEduTableParser.parse("""
                <table id="mytable"><tr><td><div class="kbcontent">课程<br>教师<br>1-8周[1节][3节]</div></td></tr></table>
            """.trimIndent())
        }
    }

    @Test
    fun resolvesMultiRowQzHeadersAndRejectsDuplicateWeekdays() {
        val html = """
            <table class="qz-weeklyTable">
              <thead>
                <tr><th rowspan="2">节次</th><th colspan="5">本周课程</th></tr>
                <tr><th>星期一</th><th>星期二</th><th>星期三</th><th>星期四</th><th>星期五</th></tr>
              </thead>
              <tbody><tr><td>1-2</td>
                <td></td><td class="qz-hasCourse"><span class="qz-hasCourse-title">多行表头课</span><span class="qz-hasCourse-detailitem">时间：1-4周[1-2节]</span></td>
                <td></td><td></td><td></td>
              </tr></tbody>
            </table>
        """.trimIndent()
        val course = LocalEduTableParser.parse(html).single()
        assertEquals("多行表头课", course.name)
        assertEquals(1, course.dayIndex)

        val duplicateHeader = html.replace("<th>星期二</th>", "<th>星期一</th>")
        assertThrows(IllegalArgumentException::class.java) { LocalEduTableParser.parse(duplicateHeader) }
    }
}
