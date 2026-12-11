package com.yunshu.time.ui.edu

object EduSchools {
    data class School(
        val id: String,
        val name: String,
        val eduUrl: String,
        val loginPath: String,
        val loginHint: String = "",
        val timetablePath: String? = null
    ) {
        val entryUrl: String get() = eduUrl.trimEnd('/') + loginPath
        val timetableUrl: String? get() = timetablePath?.let { eduUrl.trimEnd('/') + it }
    }

    val SUPPORTED = listOf(
        School("gxstnu", "广西科技师范学院", "https://jw.gxstnu.edu.cn", "/jsxsd/",
            timetablePath = "/jsxsd/xskb/xskb_list.do"),
        School("guat", "桂林航天工业学院", "https://i.guat.edu.cn",
            "/service/sso?appId=378063446501220352", "支持微信扫码或手机号登录；校外按学校提示通过 WebVPN 访问")
    )

    fun find(id: String?): School? = SUPPORTED.firstOrNull { it.id == id }

    const val DESKTOP_UA =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36"
}
