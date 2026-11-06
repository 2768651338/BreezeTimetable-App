package com.yunshu.time.data.repo

import com.yunshu.time.data.datastore.SettingsStore
import com.yunshu.time.data.model.Course
import com.yunshu.time.data.model.Exam
import com.yunshu.time.data.model.PartnerRelation
import com.yunshu.time.data.remote.ApiEnvelope
import com.yunshu.time.data.remote.AuthState
import com.yunshu.time.data.remote.AuthStore
import com.yunshu.time.data.remote.SessionExpiredException
import com.yunshu.time.data.remote.YunshuApi
import com.yunshu.time.data.repo.CloudPayload.ParsedSnapshot
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import javax.inject.Inject
import javax.inject.Singleton
import java.io.IOException
import java.io.InterruptedIOException

/** 云端仓库：登录 / 同步 / 口令 / 伙伴 / 教务 / AI。 */
@Singleton
class CloudRepository @Inject constructor(
    private val api: YunshuApi,
    private val authStore: AuthStore,
    private val settingsStore: SettingsStore,
    private val timetableRepo: TimetableRepository,
    private val cloudPayload: CloudPayload
) {

    companion object {
        const val CAMPUS_CLIENT = "yunshu_time_android"
        const val CAMPUS_REDIRECT = "com.yunshu.timetable://oauth/callback"
        const val H5_BASE = com.yunshu.time.data.remote.AppEnvironment.SHARE_BASE
        const val SHARE_PATH = "#/pages/share/timetable-share?c="
        fun shareLink(code: String) = H5_BASE + SHARE_PATH + code

        /** 外部导入负载上限（4MB），防超大响应导致 OOM。 */
        const val MAX_IMPORT_JSON = 4_000_000
    }

    sealed class SyncEvent {
        data class Conflict(val cloudUpdatedAt: Long) : SyncEvent()
        data class Synced(val updatedAt: Long) : SyncEvent()
        data class Failure(val message: String) : SyncEvent()
    }

    val syncEvents = MutableSharedFlow<SyncEvent>(extraBufferCapacity = 8)
    private val latestSync = MutableStateFlow<SyncEvent?>(null)
    val syncStatus = latestSync.asStateFlow()
    private val backupMutex = Mutex()

    private suspend fun publishSync(event: SyncEvent) {
        latestSync.value = event
        syncEvents.emit(event)
    }

    /** Retrofit 的协程取消必须继续向上传播，不能包装成普通网络失败。 */
    private suspend fun <T> networkResult(block: suspend () -> T): Result<T> = try {
        Result.success(block())
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (error: Exception) {
        Result.failure(if (error is IOException) IllegalStateException(cloudErrorMessage(error), error) else error)
    }

    private fun cloudErrorMessage(error: Exception): String = when (error) {
        is SessionExpiredException -> error.message.orEmpty()
        is InterruptedIOException -> "网络连接超时，请检查网络后重试"
        is IOException -> "网络连接失败，请检查网络后重试"
        else -> error.message ?: "请求失败，请稍后重试"
    }

    private suspend fun requireSession(): AuthState = authStore.snapshot().also {
        check(it.isLoggedIn) { "请先登录后再使用云备份与恢复" }
    }

    private suspend fun checkSession(session: AuthState) {
        check(authStore.snapshot() == session) { "登录状态已变化，请重新操作" }
    }

    // ---------- 登录 ----------

    suspend fun login(name: String, password: String): Result<Unit> = networkResult {
        val submittedName = name.trim()
        require(submittedName.isNotBlank() && password.isNotEmpty()) { "请输入用户名和密码" }
        val params = buildJsonObject {
            put("name", submittedName)
            put("password", password)
            put("app", "timetable")
        }.toString()
        val body = api.userLogin(params)
        saveLoginResponse(body, submittedName)
    }

    suspend fun requestCampusAuthorization(challenge: String, state: String): Result<String> = networkResult {
        val body = api.campusAuthorizationRequest(CAMPUS_CLIENT, CAMPUS_REDIRECT, challenge, "S256", state)
        check(ApiEnvelope.code(body) == 1) { ApiEnvelope.msg(body) }
        val id = ApiEnvelope.data(body)?.get("requestId")?.jsonPrimitive?.contentOrNull
        check(id != null && id.matches(Regex("[A-Za-z0-9_-]{43}"))) { "授权响应异常，请稍后重试" }
        id
    }

    private fun mainlandPhone(phone: String): String {
        val digits = phone.filterNot(Char::isWhitespace).removePrefix("+86")
        require(digits.matches(Regex("1[3-9][0-9]{9}"))) { "请输入正确的中国大陆手机号" }
        return "+86$digits"
    }

    suspend fun sendSmsCode(phone: String): Result<Unit> = networkResult {
        val body = api.sendSmsCode(mainlandPhone(phone))
        check(ApiEnvelope.code(body) == 1) { ApiEnvelope.msg(body).ifBlank { "验证码发送失败，请稍后重试" } }
    }

    suspend fun loginWithSms(phone: String, code: String): Result<Unit> = networkResult {
        require(code.matches(Regex("[0-9]{6}"))) { "请输入六位短信验证码" }
        saveLoginResponse(api.phoneLogin(mainlandPhone(phone), code), "云枢账号")
    }

    suspend fun loginWithUniVerify(accessToken: String, openId: String): Result<Unit> = networkResult {
        require(accessToken.isNotBlank() && openId.isNotBlank()) { "运营商授权结果无效，请重新授权" }
        saveLoginResponse(api.univerifyLogin(accessToken, openId), "云枢账号")
    }

    suspend fun loginWithCampusAuthorization(code: String, verifier: String): Result<Unit> = networkResult {
        saveLoginResponse(api.campusAuthorizationToken(CAMPUS_CLIENT, CAMPUS_REDIRECT, code, verifier))
    }

    private suspend fun saveLoginResponse(body: JsonObject, fallbackName: String = "") {
        check(ApiEnvelope.code(body) == 1) { ApiEnvelope.msg(body) }
        val data = ApiEnvelope.data(body)
        val user = data?.get("userInfo") as? JsonObject
        val token = ((data?.get("token") as? JsonPrimitive)?.contentOrNull
            ?: (user?.get("token") as? JsonPrimitive)?.contentOrNull)?.takeIf { it.isNotBlank() }
            ?: throw IllegalStateException("登录响应缺少 token")
        val uid = (data?.get("uid") as? JsonPrimitive)?.longOrNull
            ?: (user?.get("uid") as? JsonPrimitive)?.longOrNull
            ?: 0L
        require(uid > 0) { "登录响应缺少有效用户编号" }
        backupMutex.withLock {
            if (authStore.snapshot().uid != uid) settingsStore.update {
                it.copy(cloudUpdatedAt = 0, autoSyncEnabled = false)
            }
            authStore.save(token, uid, (data?.get("name") as? JsonPrimitive)?.contentOrNull
                ?: (user?.get("name") as? JsonPrimitive)?.contentOrNull ?: fallbackName)
            latestSync.value = null
        }
    }

    suspend fun logout(): Result<Unit> = networkResult {
        val session = authStore.snapshot()
        backupMutex.withLock {
            check(authStore.snapshot().token == session.token) { "登录账号已变化，请重新操作" }
            if (session.isLoggedIn) {
                try {
                    val response = api.signOut(session.token, session)
                    check(ApiEnvelope.code(response) == 1) { ApiEnvelope.msg(response) }
                } catch (_: SessionExpiredException) {
                    // A confirmed expired session has already been revoked.
                }
            }
            val current = authStore.snapshot()
            check(current.token == session.token || !current.isLoggedIn) { "登录账号已变化，请重新操作" }
            settingsStore.update { it.copy(autoSyncEnabled = false, cloudUpdatedAt = 0) }
            authStore.clear()
            latestSync.value = null
        }
    }

    fun observeAuth() = authStore.authState

    // ---------- 云同步 ----------

    /** 手动/自动备份：乐观锁 baseUpdatedAt；409 上报冲突事件。 */
    suspend fun backupNow(expectedVersion: Long? = null): Boolean = backupMutex.withLock { performBackup(expectedVersion) }

    private suspend fun performBackup(expectedVersion: Long?): Boolean {
        return try {
            val session = requireSession()
            val settings = settingsStore.snapshot()
            val params = cloudPayload.build(
                courses = timetableRepo.coursesSnapshot(),
                templates = timetableRepo.templatesSnapshot(),
                activeScheduleId = settings.activeScheduleId,
                settings = settings,
                currentWeek = settings.currentWeek
            )
            checkSession(session)
            val body = api.timetableSync(params, expectedVersion ?: settings.cloudUpdatedAt, session)
            checkSession(session)
            when (ApiEnvelope.code(body)) {
                1 -> {
                    val updatedAt = ApiEnvelope.updatedAt(body)
                    if (updatedAt > 0) settingsStore.update { it.copy(cloudUpdatedAt = updatedAt) }
                    publishSync(SyncEvent.Synced(updatedAt))
                    true
                }
                409 -> {
                    publishSync(SyncEvent.Conflict((body["cloudUpdatedAt"] as? JsonPrimitive)?.longOrNull ?: 0L))
                    false
                }
                else -> {
                    publishSync(SyncEvent.Failure(ApiEnvelope.msg(body)))
                    false
                }
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            publishSync(SyncEvent.Failure(cloudErrorMessage(error)))
            false
        }
    }

    /** 拉取云端快照（不落库，由调用方决定覆盖策略）。 */
    private suspend fun pullCloudSnapshot(session: AuthState): ParsedSnapshot {
        val body = api.timetableGet(session)
        checkSession(session)
        check(ApiEnvelope.code(body) == 1) { ApiEnvelope.msg(body) }
        val dataStr = ApiEnvelope.dataString(body)
            ?: throw IllegalStateException("云端暂无课表备份")
        check(dataStr.length <= MAX_IMPORT_JSON) { "云端数据异常过大" }
        return cloudPayload.parseSnapshot(dataStr).copy(cloudUpdatedAt = ApiEnvelope.updatedAt(body))
    }

    /** 从云端恢复：只读远端，再由本地仓库统一应用课程、模板与设置。 */
    suspend fun restoreFromCloud(): Result<Int> = backupMutex.withLock {
        networkResult {
            val session = requireSession()
            val previousStatus = latestSync.value
            val snapshot = pullCloudSnapshot(session)
            checkSession(session)
            val count = timetableRepo.applySnapshot(snapshot, replace = true)
            latestSync.compareAndSet(previousStatus, null)
            count
        }
    }

    /** 自动同步：订阅数据变更，3 秒防抖推送。 */
    fun startAutoSync(scope: CoroutineScope) {
        scope.launch {
            val businessSettings = settingsStore.settings.map {
                it.copy(cloudUpdatedAt = 0, performanceMode = false, startupPerformanceCheckEnabled = true,
                    themeMode = com.yunshu.time.data.datastore.AppThemeMode.SYSTEM,
                    viewMode = "class", clockStyle = "digital", clockShowSeconds = true,
                    reminder = com.yunshu.time.data.datastore.TimetableSettings.Reminder(),
                    widgetDisplay = com.yunshu.time.data.datastore.TimetableSettings.WidgetDisplay())
            }.distinctUntilChanged()
            combine(timetableRepo.changes.onStart { emit(0L) }, businessSettings, authStore.authState) { _, _, _ -> Unit }
                .debounce(3000)
                .collect {
                    val settings = settingsStore.snapshot()
                    val auth = authStore.snapshot()
                    if (settings.autoSyncEnabled && auth.isLoggedIn) {
                        backupNow()
                    }
                }
        }
    }

    // ---------- 口令分享 ----------

    suspend fun exportShareCode(onlyCurrentWeek: Boolean, hideRemarks: Boolean, displayedWeek: Int): Result<Pair<String, String>> =
        networkResult {
            val settings = settingsStore.snapshot()
            val params = cloudPayload.build(
                courses = timetableRepo.coursesSnapshot(),
                templates = timetableRepo.templatesSnapshot(),
                activeScheduleId = settings.activeScheduleId,
                settings = settings,
                currentWeek = displayedWeek.coerceIn(1, settings.maxWeek),
                onlyCurrentWeek = onlyCurrentWeek,
                hideRemarks = hideRemarks
            )
            val body = api.timetableShareCode(params)
            check(ApiEnvelope.code(body) == 1) { ApiEnvelope.msg(body) }
            val data = ApiEnvelope.data(body)
            val code = (data?.get("shareCode") as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() }
                ?: throw IllegalStateException("口令生成失败")
            code to shareLink(code)
        }

    suspend fun importShareCode(code: String): Result<ParsedSnapshot> = networkResult {
        val normalizedCode = code.trim().uppercase(java.util.Locale.ROOT)
        require(normalizedCode.length == 6 && normalizedCode.all { it in 'A'..'Z' || it in '0'..'9' }) { "请输入六位分享口令" }
        val body = api.timetableImportCode(normalizedCode)
        check(ApiEnvelope.code(body) == 1) { ApiEnvelope.msg(body) }
        val dataStr = ApiEnvelope.dataString(body)
            ?: throw IllegalStateException("口令无效或已过期")
        check(dataStr.length <= MAX_IMPORT_JSON) { "分享数据异常过大" }
        cloudPayload.parseSnapshot(dataStr)
    }

    // ---------- 共同上课 ----------

    suspend fun classmatesCount(courseName: String, sectionLabel: String, teacher: String): Result<String> =
        networkResult {
            val body = api.timetableClassmates(courseName, sectionLabel, teacher)
            if (ApiEnvelope.code(body) != 1) return@networkResult ""
            val data = ApiEnvelope.data(body)
            data?.get("countText")?.jsonPrimitive?.content
                ?: data?.get("count")?.jsonPrimitive?.content?.let { "约 ${it} 人" }
                ?: ""
        }

    // ---------- 伙伴 ----------

    suspend fun fetchPartnerRelation(): Result<PartnerRelation?> = networkResult {
        val body = api.myRelation()
        if (ApiEnvelope.code(body) != 1) return@networkResult null
        val data = ApiEnvelope.data(body) ?: return@networkResult null
        val has = data["hasRelation"]?.jsonPrimitive?.content?.toBooleanStrictOrNull() ?: false
        if (!has) return@networkResult null
        val relation = data["relation"] as? JsonObject ?: return@networkResult null
        val share = relation["shareConfig"] as? JsonObject
        PartnerRelation(
            hasRelation = true,
            partnerUid = relation["partnerUid"]?.jsonPrimitive?.content?.toLongOrNull() ?: 0L,
            relationType = relation["relationType"]?.jsonPrimitive?.content ?: "",
            customLabel = relation["customLabel"]?.jsonPrimitive?.content ?: "",
            shareTimetable = share?.get("timetable")?.jsonPrimitive?.content?.toBooleanStrictOrNull() ?: false
        )
    }

    suspend fun fetchPartnerTimetable(): Result<ParsedSnapshot> = networkResult {
        val body = api.partnerTimetable()
        check(ApiEnvelope.code(body) == 1) {
            if (ApiEnvelope.code(body) == 403) "对方未开启课表共享" else ApiEnvelope.msg(body)
        }
        val dataStr = ApiEnvelope.dataString(body)
            ?: (ApiEnvelope.data(body)?.get("timetableData")?.jsonPrimitive?.content)
            ?: throw IllegalStateException("对方暂无课表数据")
        check(dataStr.length <= MAX_IMPORT_JSON) { "伙伴课表数据异常过大" }
        cloudPayload.parseSnapshot(dataStr)
    }

    // ---------- 教务考试 ----------

    suspend fun fetchEduExams(): Result<List<Exam>> = networkResult {
        val body = api.myExams()
        check(ApiEnvelope.code(body) == 1) { ApiEnvelope.msg(body) }
        val data = ApiEnvelope.data(body)
        val list = requireNotNull(data?.get("list") as? kotlinx.serialization.json.JsonArray) {
            "教务考试响应格式异常，原有考试未更新"
        }
        list.mapIndexed { index, el ->
            val obj = requireNotNull(el as? JsonObject) { "第${index + 1}条教务考试格式异常" }
            fun f(k: String): String {
                val value = obj[k] ?: return ""
                if (value == kotlinx.serialization.json.JsonNull) return ""
                require(value is JsonPrimitive && value.isString) { "第${index + 1}条教务考试字段格式异常：$k" }
                return value.content
            }
            Exam(
                source = Exam.SOURCE_EDU,
                courseName = f("courseName"),
                examType = f("examType"),
                examDate = f("examDate"),
                startTime = f("startTime"),
                endTime = f("endTime"),
                room = listOf(f("roomCampus"), f("roomBuilding"), f("roomName")).filter { it.isNotBlank() }.joinToString(""),
                remark = f("remark")
            )
        }
    }

    // ---------- 教务解析 ----------

    /** 青果课表已由 WebView 原生 DOM 确定性采集，复用整批结构校验，无需上传页面。 */
    suspend fun parseCollectedEduCourses(content: String): Result<List<Course>> = networkResult {
        check(content.length <= MAX_IMPORT_JSON) { "教务页面内容异常过大" }
        cloudPayload.parseEduCourses(content)
    }

    suspend fun parseEduHtml(html: String, schoolId: String): Result<List<Course>> = networkResult {
        check(schoolId.isNotBlank()) { "请重新选择学校后再解析" }
        val token = authStore.snapshot().token
        check(token.isNotBlank()) { "请先登录" }
        check(html.length <= MAX_IMPORT_JSON) { "教务页面内容异常过大" }
        val body = api.parseEdu(token, schoolId, html)
        check(ApiEnvelope.code(body) == 1) { ApiEnvelope.msg(body) }
        val coursesJson = (ApiEnvelope.data(body)?.get("courses") as? kotlinx.serialization.json.JsonArray)
            ?: throw IllegalStateException("解析结果为空")
        val courses = cloudPayload.parseEduCourses(coursesJson.toString())
        check(courses.isNotEmpty()) { "未解析到有效课程，请打开有课的学期理论课表后重试" }
        courses
    }

    // ---------- AI ----------

    suspend fun parseEduHtmlWithAi(html: String): Result<List<Course>> = networkResult {
        check(html.isNotBlank()) { "课表内容为空，请打开当前学期课表后重试" }
        check(html.length <= 200 * 1024) { "课表内容超过 AI 解析上限，请仅打开当前学期课表后重试" }
        val content = aiSuggest("timetable", html).getOrThrow().trim()
        check(content.length <= MAX_IMPORT_JSON) { "AI 返回内容过大，请重新解析" }
        cloudPayload.parseEduCourses(content)
    }

    suspend fun aiSuggest(scene: String, context: String): Result<String> = networkResult {
        val token = authStore.snapshot().token
        check(token.isNotBlank()) { "请先登录" }
        val body = api.aiSuggest(token, scene, context)
        check(ApiEnvelope.code(body) == 1) { ApiEnvelope.msg(body) }
        (ApiEnvelope.data(body)?.get("content")?.jsonPrimitive?.content)
            ?: throw IllegalStateException("AI 未返回内容")
    }
}
