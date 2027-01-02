package com.yunshu.time.edu.legacy

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class LegacyImportParserTest {
    @Test
    fun normalCourseIsParsedWithoutClaimingCompatibilityForCustomTimes() {
        val courses = LegacyImportParser.parseCourses(
            """
            [{"name":"高等数学","teacher":"张老师","position":"A101","day":1,"startSection":1,"endSection":2,"weeks":[1,2,3],"isCustomTime":false}]
            """.trimIndent()
        )

        assertEquals(1, courses.size)
        assertEquals("高等数学", courses.single().name)
        assertEquals(listOf(1, 2, 3), courses.single().weeks)
    }

    @Test
    fun anyCustomTimeRejectsTheWholeBundleAsExplicitUnsupportedException() {
        val failure = assertThrows(LegacyUnsupportedException::class.java) {
            LegacyImportParser.parseCourses(
                """
                [
                  {"name":"高等数学","day":1,"startSection":1,"endSection":2,"weeks":[1,2]},
                  {"name":"实验课","day":3,"startSection":5,"endSection":6,"weeks":[3],"isCustomTime":true}
                ]
                """.trimIndent()
            )
        }

        assertTrue(failure.message.orEmpty().contains("不支持的字段"))
        assertTrue(failure.message.orEmpty().contains("isCustomTime"))
        assertTrue(failure.message.orEmpty().contains("整次拒绝"))
        assertTrue(failure.message.orEmpty().contains("未导入或覆盖任何课程"))
    }

    @Test
    fun durationPreferencesAreKeptOnlyAsExplicitIgnoredConfiguration() {
        val config = LegacyImportParser.parseConfig(
            """{"semesterStartDate":"2026-09-01","semesterTotalWeeks":20,"firstDayOfWeek":1,"defaultClassDuration":45,"defaultBreakDuration":10}"""
        )

        assertTrue(config.hasIgnoredDurationPreferences)
        assertEquals(45, config.classDurationMinutes)
        assertEquals(10, config.breakDurationMinutes)
        assertEquals("2026-09-01", config.semesterStartDate)
        assertEquals(20, config.semesterTotalWeeks)
    }

    @Test
    fun configWithoutDurationPreferencesDoesNotShowTheIgnoredPreferenceWarning() {
        val config = LegacyImportParser.parseConfig("""{"semesterStartDate":"2026-09-01","semesterTotalWeeks":20}""")

        assertFalse(config.hasIgnoredDurationPreferences)
        assertNull(config.classDurationMinutes)
        assertNull(config.breakDurationMinutes)
    }

    @Test
    fun compatibilityListMatchesAuditedUpstreamScriptsAndDoesNotBlanketAllAdapters() {
        assertEquals(11, LegacyCompatibility.knownCustomTimeAdapterIds.size)
        assertTrue("GXXD_01" in LegacyCompatibility.knownCustomTimeAdapterIds)
        assertTrue("SCEMI_AI_01" in LegacyCompatibility.knownCustomTimeAdapterIds)
        assertTrue("ZZU_01" in LegacyCompatibility.knownCustomTimeAdapterIds)
        assertFalse("QZTC_02" in LegacyCompatibility.knownCustomTimeAdapterIds)
    }

    @Test
    fun canonicalAndAliasKeysAreNormalizedWithoutGuessingStrings() {
        val courses = LegacyImportParser.parseCourses(
            """
            [{
              "courseName":"线性代数","teachers":"李老师","location":"B202","note":"单双周",
              "day":null,"dayOfWeek":2,"section":4,"startWeek":2,"endWeek":4
            }]
            """.trimIndent()
        )

        val course = courses.single()
        assertEquals("线性代数", course.name)
        assertEquals("李老师", course.teacher)
        assertEquals("B202", course.position)
        assertEquals("单双周", course.remark)
        assertEquals(2, course.day)
        assertEquals(4, course.startSection)
        assertEquals(4, course.endSection)
        assertEquals(listOf(2, 3, 4), course.weeks)

        assertThrows(LegacyUnsupportedException::class.java) {
            LegacyImportParser.parseCourses(
                """[{"name":"体育","day":"周二","dayOfWeek":2,"startSection":1,"endSection":2,"weeks":[1]}]"""
            )
        }
    }

    @Test
    fun customTimeIsCheckedBeforeMissingSectionFieldsAndIsNeverNormalized() {
        val failure = assertThrows(LegacyUnsupportedException::class.java) {
            LegacyImportParser.parseCourses(
                """[{"name":"早读","day":1,"weeks":[1],"isCustomTime":true,"customTime":"07:10-07:30"}]"""
            )
        }

        assertTrue(failure.message.orEmpty().contains("isCustomTime"))
        assertFalse(failure.message.orEmpty().contains("startSection"))
    }

    @Test
    fun configRejectsUnsupportedWeekStartAndInvalidStrictDate() {
        val firstDay = assertThrows(LegacyFormatException::class.java) {
            LegacyImportParser.parseConfig("""{"firstDayOfWeek":2}""")
        }
        assertTrue(firstDay.message.orEmpty().contains("仅支持周一或周日"))

        val date = assertThrows(LegacyFormatException::class.java) {
            LegacyImportParser.parseConfig("""{"semesterStartDate":"2026-02-30"}""")
        }
        assertTrue(date.message.orEmpty().contains("开学日期无效"))
    }

    @Test
    fun wrappedAdapterRegistersValidatorFunctionBeforeAdapterBody() {
        val wrapped = LegacyBridgeScript.wrapAdapter(
            "const validateConst = () => true;\nfunction isValidSemester(value) { return true; }\nfunction main() {}"
        )
        val registration = wrapped.indexOf("__nexioLegacyValidators")
        val declaration = wrapped.indexOf("function isValidSemester(")

        assertTrue(registration >= 0)
        assertTrue(declaration > registration)
        assertTrue(wrapped.contains("\"isValidSemester\""))
        assertFalse(wrapped.contains("\"validateConst\""))
    }

    @Test
    fun scriptUrlsStayOnPinnedHttpsMirrorsAndRejectQueriesOrTraversal() {
        val urls = LegacySourcePolicy.scriptUrls("resources/A_01/a.js")
        assertEquals(2, urls.size)
        assertTrue(urls.all { it.isHttps && it.port == 443 })
        assertTrue(LegacySourcePolicy.isAllowedScriptUrl(urls.first()))
        assertFalse(LegacySourcePolicy.isAllowedScriptUrl(urls.first().newBuilder().query("download=1").build()))
        assertFalse(LegacyProtocol.isSafeAssetPath("resources/A_01/../secret.js"))
        assertFalse(LegacyProtocol.isSafeAssetPath("resources/A_01/a.js?raw=1"))
    }

    @Test
    fun onlyProtocol2GeneralToolsMayOmitFixedEntryAndTheirHintSaysToUseOnCampus() {
        val accepted = LegacyProtocol.parseIndex(
            """
            {
              "protocol_version": 2, "version_id": "V2",
              "schools": [{"id": "G", "name": "通用工具", "adapters": [{
                "adapter_id": "G1", "adapter_name": "通用工具", "import_url": "  ",
                "category": 1, "asset_js_path": "resources/G/a.js"
              }]}]
            }
            """.trimIndent()
        )
        assertEquals("", accepted.schools.single().adapters.single().importUrl)
        assertTrue(LEGACY_GENERAL_TOOL_ENTRY_MESSAGE.contains("请先进入本校教务网页"))

        assertThrows(LegacyFormatException::class.java) {
            LegacyProtocol.parseIndex(
                """
                {"protocol_version": 1, "version_id": "V1", "schools": [{"id": "G", "name": "旧目录", "adapters": [{
                  "adapter_id": "G1", "adapter_name": "旧通用工具", "import_url": "",
                  "category": 1, "asset_js_path": "resources/G/a.js"
                }]}]}
                """.trimIndent()
            )
        }
        assertThrows(LegacyFormatException::class.java) {
            LegacyProtocol.parseIndex(
                """
                {"protocol_version": 2, "version_id": "V2", "schools": [{"id": "S", "name": "普通学校", "adapters": [{
                  "adapter_id": "S1", "adapter_name": "普通适配器", "import_url": "",
                  "category": 2, "asset_js_path": "resources/S/a.js"
                }]}]}
                """.trimIndent()
            )
        }

        fun asset(path: String): File {
            val inModule = File("src/main/assets/$path")
            return if (inModule.isFile) inModule else File("app/src/main/assets/$path")
        }
        val primary = LegacyProtocol.parseIndex(asset("edu_shiguang/school_index.json").readText())
        val withBlankEntry = primary.schools.flatMap { it.adapters }.filter { it.importUrl.isBlank() }
        assertEquals(
            setOf("GENERAL_TOOL_01", "GENERAL_TOOL_02", "zhengfang_01", "chaoxing", "qingguo_01", "urp_01"),
            withBlankEntry.map { it.adapterId }.toSet(),
        )
        assertTrue(withBlankEntry.all { it.category == 1 })
        val secondary = LegacyProtocol.parseIndex(asset("edu_ai_dock/school_index.json").readText())
        assertTrue(secondary.schools.flatMap { it.adapters }.all { it.importUrl.isNotBlank() })
    }
}
