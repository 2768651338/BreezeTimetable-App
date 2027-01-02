package com.yunshu.time.data.remote

import okhttp3.HttpUrl

/** The only product-backend requests allowed from the mobile app. */
object AppApiRoutePolicy {
    fun isAllowed(method: String, url: HttpUrl, apiBase: HttpUrl): Boolean {
        if (method != "GET" || url.scheme != apiBase.scheme || url.host != apiBase.host || url.port != apiBase.port) return false
        if (url.username.isNotEmpty() || url.password.isNotEmpty() || url.fragment != null) return false
        return when (url.encodedPath) {
            "/system/app" -> url.queryParameterNames == setOf("key") &&
                url.queryParameterValues("key") == listOf(AppEnvironment.APP_KEY)
            "/timetable/classmates" -> {
                val names = url.queryParameterNames
                names == setOf("courseName", "sectionLabel", "teacher") &&
                    names.all { url.queryParameterValues(it)?.size == 1 } &&
                    !url.queryParameter("courseName").isNullOrBlank() &&
                    url.queryParameter("courseName")!!.length <= 200 &&
                    url.queryParameter("sectionLabel")!!.matches(Regex("第[1-9]\\d*(?:-[1-9]\\d*)?节")) &&
                    url.queryParameter("teacher")!!.length <= 200
            }
            else -> false
        }
    }
}
