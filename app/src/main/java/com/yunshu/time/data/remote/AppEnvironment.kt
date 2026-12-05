package com.yunshu.time.data.remote

import com.yunshu.time.BuildConfig

/** 与 api.js 一样集中维护应用身份；appKey 仅传给 system/app。 */
object AppEnvironment {
    /**
     * 正式包固定指向生产域名；diagnostic 包由 `-PyunshuDiagnosticApiBaseUrl` 注入，
     * 便于在模拟器/内网连本地 API 做端到端验证，而不用改动源码常量。
     */
    val API_BASE: String = BuildConfig.API_BASE_URL
    // YunshuTime 在后台登记的应用 Key。
    const val APP_KEY = "ebBPeQnm"
    const val CAMPUS_AUTH_SUPPORTED = true
    // 分享链接与课表 API 同源；接收方在晚风课表内粘贴链接或口令导入。
    val SHARE_BASE: String = API_BASE
    const val WEBSITE = "https://www.yuncampus.cn/"

    /** 登录页协议入口；两页托管在官网同源的静态目录下，由官网构建一起发布。 */
    const val USER_AGREEMENT_URL = "https://timetable.yuncampus.cn/link/yhxy.html"
    const val PRIVACY_POLICY_URL = "https://timetable.yuncampus.cn/link/yszc.html"
}
