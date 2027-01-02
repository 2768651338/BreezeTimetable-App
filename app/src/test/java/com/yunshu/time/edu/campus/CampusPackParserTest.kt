package com.yunshu.time.edu.campus

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import okhttp3.HttpUrl.Companion.toHttpUrl

class CampusPackParserTest {
    @Test
    fun catalogueKeepsOnlyValidV2PackEntries() {
        val catalogue = CampusPackParser.parseCatalogue(
            """
            {"protocol_version":2,"packs":[
              {"id":"demo","name":"Demo","description":"fixture","version":"1","category":"tool","capabilities":[{"id":"timetable"}],"path":"packs/demo.json"},
              {"id":"../unsafe","name":"bad","version":"1","path":"packs/../unsafe.json"},
              {"id":"future","name":"future","version":"1","path":"packs/future.json","category":"other"}
            ]}
            """.trimIndent()
        )
        assertEquals(2, catalogue.protocolVersion)
        assertEquals(listOf("demo"), catalogue.packs.map { it.id })
        assertEquals("packs/demo.json", catalogue.packs.single().path)
    }

    @Test
    fun futureCatalogueProtocolIsNotInterpretedAsCurrent() {
        val catalogue = CampusPackParser.parseCatalogue("{\"protocol_version\":3,\"packs\":[{\"id\":\"demo\"}]}")
        assertEquals(3, catalogue.protocolVersion)
        assertTrue(catalogue.packs.isEmpty())
        assertTrue(CampusPackParser.parseCatalogue("{\"packs\":[]}").packs.isEmpty())
    }

    @Test
    fun packRejectsUnsupportedRecordsAndIllegalRequestFeatures() {
        val records = """
            {"id":"demo","version":"1","fields":[],"capabilities":[
              {"kind":"records","request":{"method":"GET","url":"'https://example.com'"}}
            ]}
        """.trimIndent()
        val bodyJson = """
            {"protocol_version":2,"id":"demo","version":"1","fields":[{"key":"baseUrl","kind":"url"}],"capabilities":[
              {"id":"timetable","kind":"timetable","request":{"method":"GET","url":"'https://example.com'","bodyJson":"{}"},"once":true,"term":"'t'","maxSections":"12","rows":"body['rows']","row":{"name":"row['name']","sections":"[1,2]","day":"1","weeks":"[1]"}}
            ]}
        """.trimIndent()
        assertTrue(runCatching { CampusPackParser.parsePack(records) }.isFailure)
        assertTrue(runCatching { CampusPackParser.parsePack(bodyJson) }.isFailure)
        val withTimetable = """
            {"protocol_version":2,"id":"demo","version":"1","fields":[{"key":"baseUrl","kind":"url"}],"capabilities":[
              {"id":"records","kind":"records"},
              {"id":"timetable","kind":"timetable","request":{"method":"GET","url":"'https://example.com'"},"once":true,"term":"'t'","maxSections":"12","rows":"body['rows']","row":{"name":"row['name']","sections":"[1,2]","day":"1","weeks":"[1]"}}
            ]}
        """.trimIndent()
        assertEquals("demo", CampusPackParser.parsePack(withTimetable).id)
        assertFalse(CampusPackParser.isValidId("../demo"))
        assertFalse(CampusPackParser.isValidId("UPPER"))
    }

    @Test
    fun fixtureRowsMapToNormalizedCourses() {
        val pack = CampusPackParser.parsePack(
            """
            {"protocol_version":2,"id":"fixture","version":"1","category":"tool","fields":[{"key":"baseUrl","kind":"url"}],"defs":{"weeks":"weekRanges(row['weeks'])"},"capabilities":[
              {"id":"timetable","kind":"timetable","request":{"method":"GET","url":"'https://example.com'"},"once":true,"term":"'2026-1'","maxSections":"12","rows":"body['rows']","row":{
                "name":"row['name']","code":"row['code']","teacher":"row['teacher']","room":"row['room']","sections":"[row['start'],row['end']]","note":"row['note']","day":"row['day']","weeks":"weeks"
              }}
            ]}
            """.trimIndent()
        )
        val result = CampusPackRuntime().normalizeTimetable(
            pack,
            mapOf("rows" to listOf(
                mapOf("name" to "数学", "code" to "M01", "teacher" to "李老师", "room" to "A101", "start" to 1, "end" to 2, "note" to "必修", "day" to 2, "weeks" to "1-3"),
            )),
        )
        assertEquals("2026-1", result.term)
        assertEquals(3, result.totalWeeks)
        assertEquals(1, result.courses.size)
        assertEquals("数学", result.courses.single().name)
        assertEquals(1, result.courses.single().dayIndex)
        assertEquals(listOf(1, 2, 3), result.courses.single().weeks)
    }

    @Test
    fun urlPolicyRejectsPlaintextCredentialsAndPrivateHosts() {
        assertTrue(CampusPackUrlPolicy.validate("http://example.com") == null)
        assertTrue(CampusPackUrlPolicy.validate("https://user:secret@example.com") == null)
        assertTrue(CampusPackUrlPolicy.validate("https://127.0.0.1/") == null)
        assertTrue(CampusPackUrlPolicy.validate("https://127.1/") == null)
        assertTrue(CampusPackUrlPolicy.validate("https://2130706433/") == null)
        assertTrue(CampusPackUrlPolicy.validate("https://[::1]/") == null)
        assertTrue(CampusPackUrlPolicy.validate("https://[2001:db8::1]/") == null)
        assertTrue(CampusPackUrlPolicy.validate("https://localhost/") == null)
        assertTrue(CampusPackUrlPolicy.validate("https://example.com/") != null)
    }

    @Test
    fun originBindingRejectsPublicAttackerHostAndScopesCookies() {
        val school = "https://jw.example.com/login".toHttpUrl()
        val attacker = "https://attacker.example.com/collect".toHttpUrl()
        val schoolOrigin = CampusPackOriginPolicy.from(school)
        val attackerOrigin = CampusPackOriginPolicy.from(attacker)
        assertTrue(runCatching { CampusPackOriginPolicy.requireSame(schoolOrigin, attackerOrigin) }.isFailure)

        val jar = CampusPackRuntime.CampusPackCookieJar()
        jar.put(schoolOrigin, "JSESSIONID", "secret-cookie")
        assertEquals("JSESSIONID=secret-cookie", jar.header("https://jw.example.com/login".toHttpUrl()))
        assertEquals("", jar.header("https://attacker.example.com/collect".toHttpUrl()))
    }

    @Test
    fun secretPackRequiresOneValidatedUrlAnchor() {
        val pack = CampusPackParser.parsePack(
            """
            {"protocol_version":2,"id":"secret","version":"1","fields":[{"key":"baseUrl","kind":"url"},{"key":"password","kind":"text","required":true}],"capabilities":[
              {"id":"timetable","kind":"timetable","request":{"method":"GET","url":"'https://example.com'"},"once":true,"term":"'t'","maxSections":"12","rows":"body['rows']","row":{"name":"row['name']","sections":"[1,2]","day":"1","weeks":"[1]"}}
            ]}
            """.trimIndent()
        )
        assertTrue(runCatching { CampusPackOriginPolicy.anchor(pack, mapOf("password" to "secret")) }.isFailure)
    }

    @Test
    fun cyclicDefinitionsFailWithBoundedExpressionError() {
        val defs = mapOf(
            "first" to CampusExpression.parse("second"),
            "second" to CampusExpression.parse("first"),
        )
        val result = runCatching { CampusExpression.parse("first").eval(emptyMap(), defs) }
        assertTrue(result.exceptionOrNull() is CampusExpressionException)
        assertTrue(result.exceptionOrNull()?.message.orEmpty().contains("循环引用"))
    }

    @Test
    fun regexRejectsNestedQuantifierAndOversizedInput() {
        val linearPattern = CampusExpression.parse("regexFirst('course-123', 'course-(\\\\d+)', 1)")
            .eval(emptyMap())
        assertEquals("123", linearPattern)
        val unsupportedBackreference = runCatching {
            CampusExpression.parse("regexFirst('aa', '(a)\\\\1')").eval(emptyMap())
        }
        assertTrue(unsupportedBackreference.isFailure)
        val oversized = runCatching {
            CampusExpression.parse("regexFirst(x, 'x')").eval(mapOf("x" to "a".repeat(65 * 1024)))
        }
        assertTrue(oversized.exceptionOrNull() is CampusExpressionException)
    }

    @Test
    fun sensitiveKeysBecomeSecretEvenWhenPackDeclaresText() {
        val pack = CampusPackParser.parsePack(
            """
            {"protocol_version":2,"id":"sensitive","version":"1","fields":[
              {"key":"baseUrl","kind":"text"},{"key":"apiKey","kind":"text"},{"key":"sessionToken","kind":"text"}
            ],"capabilities":[{"id":"timetable","kind":"timetable","request":{"url":"'https://example.com'"},"once":true,"term":"'t'","maxSections":"12","rows":"[]","row":{"name":"row['name']","sections":"[1,2]","day":"1","weeks":"[1]"}}]}
            """.trimIndent()
        )
        assertEquals(CampusFieldKind.URL, pack.fields.first { it.key == "baseUrl" }.kind)
        assertEquals(CampusFieldKind.SECRET, pack.fields.first { it.key == "apiKey" }.kind)
        assertEquals(CampusFieldKind.SECRET, pack.fields.first { it.key == "sessionToken" }.kind)
        assertTrue(runCatching { CampusPackParser.parsePack("""{"id":"missing-version","version":"1","fields":[],"capabilities":[]}""") }.isFailure)
    }

    @Test
    fun runtimeHasOneCumulativeRequestResponseAndExpressionBudget() {
        val budget = CampusPackExecutionBudget()
        repeat(96) { budget.request() }
        assertTrue(runCatching { budget.request() }.isFailure)
        budget.response(4 * 1024 * 1024)
        budget.response(4 * 1024 * 1024)
        budget.response(4 * 1024 * 1024)
        budget.response(4 * 1024 * 1024)
        assertTrue(runCatching { budget.response(1) }.isFailure)
        val expressionBudget = CampusExpressionBudget(maxSteps = 8)
        val expression = CampusExpression.parse("1 + 2")
        repeat(2) { expression.eval(emptyMap(), budget = expressionBudget) }
        assertTrue(runCatching { expression.eval(emptyMap(), budget = expressionBudget) }.isFailure)
    }

    @Test
    fun resolverRejectsSpecialUseAddressRanges() {
        listOf("100.64.0.1", "192.0.2.1", "198.51.100.2", "203.0.113.4", "240.0.0.1", "2001:db8::1").forEach { host ->
            assertFalse("$host should not be public", CampusPackUrlPolicy.isPublicAddress(java.net.InetAddress.getByName(host)))
        }
        assertTrue(CampusPackUrlPolicy.isPublicAddress(java.net.InetAddress.getByName("93.184.216.34")))
        assertTrue(CampusPackUrlPolicy.isPublicAddress(java.net.InetAddress.getByName("2606:4700:4700::1111")))
    }
}
