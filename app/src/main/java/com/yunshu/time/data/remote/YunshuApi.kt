package com.yunshu.time.data.remote

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.longOrNull
import retrofit2.http.Field
import retrofit2.http.FormUrlEncoded
import retrofit2.http.GET
import retrofit2.http.POST
import retrofit2.http.Query
import retrofit2.http.Tag

/**
 * 晚风课表独立 API（BASE https://apitimetable.yuncampus.cn/）。
 * 响应统一为 JsonObject 宽松解析：{code:1, data:..., msg:..., updatedAt:...}。
 */
interface YunshuApi {

    @GET("system/app")
    suspend fun getAppInfo(@Query("key") key: String): JsonObject

    // ---- 登录 ----
    @FormUrlEncoded
    @POST("typechoUsers/userLogin")
    suspend fun userLogin(@Field("params") params: String): JsonObject

    @FormUrlEncoded
    @POST("sms/sendCode")
    suspend fun sendSmsCode(@Field("phone") phone: String): JsonObject

    @FormUrlEncoded
    @POST("typechoUsers/phoneLogin")
    suspend fun phoneLogin(@Field("phone") phone: String, @Field("code") code: String,
        @Field("app") app: String = "timetable"): JsonObject

    @FormUrlEncoded
    @POST("typechoUsers/univerifyLogin")
    suspend fun univerifyLogin(@Field("access_token") accessToken: String, @Field("openid") openId: String,
        @Field("client_id") client: String = "yunshu_time_android",
        @Field("app") app: String = "timetable"): JsonObject

    // 邮箱验证码登录/注册：手机号拿不到或短信通道没配时的兜底入口。
    // 邮箱未注册时后端直接建号，因此这两条是公开接口，不带会话。
    @FormUrlEncoded
    @POST("typechoUsers/email/code")
    suspend fun sendEmailLoginCode(@Field("email") email: String): JsonObject

    @FormUrlEncoded
    @POST("typechoUsers/emailLogin")
    suspend fun emailLogin(@Field("email") email: String, @Field("code") code: String): JsonObject

    @FormUrlEncoded
    @POST("typechoUsers/signOut")
    suspend fun signOut(
        @Field("token") token: String,
        @Field("previousClientId") previousClientId: String?,
        @Tag session: AuthState,
        @Field("appType") appType: String = "timetable"
    ): JsonObject

    @FormUrlEncoded
    @POST("typechoUsers/signOutAll")
    suspend fun signOutAll(@Field("token") token: String, @Tag session: AuthState): JsonObject

    @FormUrlEncoded
    @POST("typechoUsers/setClientId")
    suspend fun setPushClientId(
        @Field("token") token: String,
        @Field("clientId") clientId: String,
        @Field("previousClientId") previousClientId: String?,
        @Field("pushDisplayVersion") displayVersion: String,
        @Tag session: AuthState,
        @Field("appType") appType: String = "timetable"
    ): JsonObject

    @FormUrlEncoded
    @POST("appAuth/request")
    suspend fun campusAuthorizationRequest(
        @Field("client_id") client: String,
        @Field("redirect_uri") redirect: String,
        @Field("code_challenge") challenge: String,
        @Field("code_challenge_method") method: String,
        @Field("state") state: String
    ): JsonObject

    @FormUrlEncoded
    @POST("appAuth/token")
    suspend fun campusAuthorizationToken(
        @Field("client_id") client: String,
        @Field("redirect_uri") redirect: String,
        @Field("code") code: String,
        @Field("code_verifier") verifier: String,
        @Field("request_id") requestId: String
    ): JsonObject

    @GET("account/campus")
    suspend fun campusBindingStatus(@Tag session: AuthState): JsonObject

    @FormUrlEncoded
    @POST("account/campus/request")
    suspend fun campusBindingRequest(
        @Field("client_id") client: String,
        @Field("redirect_uri") redirect: String,
        @Field("code_challenge") challenge: String,
        @Field("code_challenge_method") method: String,
        @Field("state") state: String,
        @Tag session: AuthState
    ): JsonObject

    @FormUrlEncoded
    @POST("account/campus/bind")
    suspend fun campusBindingConfirm(
        @Field("client_id") client: String,
        @Field("redirect_uri") redirect: String,
        @Field("code") code: String,
        @Field("code_verifier") verifier: String,
        @Field("request_id") requestId: String,
        @Tag session: AuthState
    ): JsonObject

    // ---- 邮箱绑定 ----
    @GET("account/email")
    suspend fun accountEmail(@Tag session: AuthState): JsonObject

    @FormUrlEncoded
    @POST("account/email/code")
    suspend fun accountEmailCode(@Field("email") email: String, @Tag session: AuthState): JsonObject

    @FormUrlEncoded
    @POST("account/email/bind")
    suspend fun accountEmailBind(@Field("email") email: String, @Field("code") code: String, @Tag session: AuthState): JsonObject

    @POST("account/email/unbind")
    suspend fun accountEmailUnbind(@Tag session: AuthState): JsonObject

    @FormUrlEncoded
    @POST("typechoUsers/userStatus")
    suspend fun userStatus(@Field("token") token: String): JsonObject

    // ---- 课表云同步 ----
    @FormUrlEncoded
    @POST("timetable/sync")
    suspend fun timetableSync(
        @Field("params") params: String,
        @Field("baseUpdatedAt") baseUpdatedAt: Long?,
        @Tag session: AuthState
    ): JsonObject

    @GET("timetable/get")
    suspend fun timetableGet(@Tag session: AuthState, @Query("version") version: Long? = null): JsonObject

    @GET("timetable/history")
    suspend fun timetableHistory(@Tag session: AuthState): JsonObject

    @GET("account/export")
    suspend fun accountExport(@Tag session: AuthState): JsonObject

    // ---- 口令分享 ----
    @FormUrlEncoded
    @POST("timetable/shareCode")
    suspend fun timetableShareCode(@Field("params") params: String, @Field("format") format: String?, @Tag session: AuthState?): JsonObject

    @GET("timetable/importCode")
    suspend fun timetableImportCode(@Query("shareCode") shareCode: String): JsonObject

    @GET("timetable/shares")
    suspend fun timetableShares(@Tag session: AuthState): JsonObject

    @FormUrlEncoded
    @POST("timetable/shares/revoke")
    suspend fun timetableRevokeShare(@Field("shareCode") code: String, @Tag session: AuthState): JsonObject

    // ---- 共同上课 ----
    @GET("timetable/classmates")
    suspend fun timetableClassmates(
        @Query("courseName") courseName: String,
        @Query("sectionLabel") sectionLabel: String,
        @Query("teacher") teacher: String
    ): JsonObject

    // ---- 教务解析 ----
    @FormUrlEncoded
    @POST("timetable/parseEdu")
    suspend fun parseEdu(
        @Tag session: AuthState,
        @Field("token") token: String,
        @Field("schoolId") schoolId: String,
        @Field("html") html: String
    ): JsonObject

    /** AI 自主解析：内容为多行课表，本地上限由 eduAiInfo 下发。 */
    @FormUrlEncoded
    @POST("timetable/parseEduAi")
    suspend fun parseEduAi(
        @Tag session: AuthState,
        @Field("content") content: String,
        @Field("maxWeek") maxWeek: String,
        @Field("sectionCount") sectionCount: String,
        @Field("async") async: String,
        @Field("courseProtocolVersion") courseProtocolVersion: String,
        @Field("requestId") requestId: String
    ): JsonObject

    @GET("timetable/eduAiCurrent")
    suspend fun eduAiCurrent(@Tag session: AuthState): JsonObject

    @GET("timetable/eduAiResult")
    suspend fun eduAiResult(
        @Tag session: AuthState,
        @Query("jobId") jobId: String
    ): JsonObject

    /** 探测 AI 解析能力与上限；未配置时 enabled=false。 */
    @GET("timetable/eduAiInfo")
    suspend fun eduAiInfo(@Tag session: AuthState): JsonObject

    // ---- 考试（教务排考） ----
    @GET("exam/myExams")
    suspend fun myExams(): JsonObject

    // ---- 伙伴关系 ----
    @GET("userRelation/myRelation")
    suspend fun myRelation(): JsonObject

    @GET("userRelation/partnerTimetable")
    suspend fun partnerTimetable(): JsonObject

    // ---- AI ----
    @FormUrlEncoded
    @POST("gpt/aiSuggest")
    suspend fun aiSuggest(
        @Field("token") token: String,
        @Field("scene") scene: String,
        @Field("context") context: String
    ): JsonObject
}

/** API 响应便捷读取。 */
object ApiEnvelope {
    fun code(body: JsonObject?): Int = (body?.get("code") as? JsonPrimitive)?.intOrNull ?: 0
    fun msg(body: JsonObject?): String =
        (body?.get("msg") as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() } ?: "请求失败"
    fun data(body: JsonObject?): JsonObject? = body?.get("data") as? JsonObject
    fun dataString(body: JsonObject?): String? = when (val value = body?.get("data")) {
        is JsonPrimitive -> value.contentOrNull?.takeIf { value.isString }
        is JsonObject -> when (val payload = value["data"]) {
            is JsonPrimitive -> payload.contentOrNull?.takeIf { payload.isString }
            is JsonObject -> payload.toString()
            else -> value.takeIf { "allTimetables" in it || "timetable" in it }?.toString()
        }
        else -> null
    }

    /** 后端版本号为 Unix 秒；读接口在 data.updated，写接口在 updatedAt。 */
    fun updatedAt(body: JsonObject?): Long =
        (body?.get("updatedAt") as? JsonPrimitive)?.longOrNull?.takeIf { it > 0 }
            ?: (data(body)?.get("updated") as? JsonPrimitive)?.longOrNull?.takeIf { it > 0 }
            ?: 0L
}
