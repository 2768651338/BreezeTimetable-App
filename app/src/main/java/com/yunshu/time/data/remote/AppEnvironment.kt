package com.yunshu.time.data.remote

/** 与 api.js 一样集中维护应用身份；appKey 仅传给 system/app。 */
object AppEnvironment {
    const val API_BASE = "https://api.yuncampus.cn/"
    // YunshuTime 在后台登记的应用 Key。
    const val APP_KEY = "ebBPeQnm"
    // 课表分享必须落到校园的导入页，不能使用可能指向宣传官网的 website。
    const val SHARE_BASE = "https://h5.yuncampus.cn/"
    const val WEBSITE = "https://www.yuncampus.cn/"
}
