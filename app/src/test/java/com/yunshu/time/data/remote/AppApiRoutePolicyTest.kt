package com.yunshu.time.data.remote

import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AppApiRoutePolicyTest {
    private val base = "https://apitimetable.yuncampus.cn/".toHttpUrl()

    private fun allowed(method: String, path: String): Boolean =
        AppApiRoutePolicy.isAllowed(method, base.resolve(path)!!, base)

    @Test
    fun onlyPublicConfigAndAnonymousClassmateAggregateAreAllowed() {
        assertTrue(allowed("GET", "system/app?key=${AppEnvironment.APP_KEY}"))
        assertTrue(allowed("GET", "timetable/classmates?courseName=数学&sectionLabel=第1-2节&teacher=李老师"))
        assertFalse(allowed("POST", "system/app"))
        assertFalse(allowed("POST", "timetable/classmates"))
        assertFalse(allowed("POST", "timetable/parseEdu"))
        assertFalse(allowed("POST", "timetable/parseEduAi"))
        assertFalse(allowed("GET", "timetable/sync"))
        assertFalse(allowed("GET", "account/export"))
    }

    @Test
    fun noCourseDataTokenOrArbitraryOriginMayUsePublicRoutes() {
        assertFalse(allowed("GET", "timetable/classmates"))
        assertFalse(allowed("GET", "timetable/classmates?courseName=private"))
        assertFalse(allowed("GET", "timetable/classmates?courseName=数学&sectionLabel=第1-2节&teacher=李老师&token=private"))
        assertFalse(allowed("GET", "timetable/classmates?courseName=数学&courseName=物理&sectionLabel=第1-2节&teacher=李老师"))
        assertTrue(allowed("GET", "timetable/classmates?courseName=数学&sectionLabel=第1-2节&teacher="))
        assertFalse(allowed("GET", "system/app?key=${AppEnvironment.APP_KEY}&token=private"))
        assertFalse(allowed("GET", "system/app?key=${AppEnvironment.APP_KEY}&key=duplicate"))
        assertFalse(allowed("GET", "system/app?key=wrong"))
        assertFalse(allowed("GET", "https://untrusted.example/system/app?key=${AppEnvironment.APP_KEY}"))
        assertFalse(allowed("GET", "https://user:secret@apitimetable.yuncampus.cn/timetable/classmates"))
        assertFalse(allowed("GET", "timetable/classmates#private"))
    }
}
