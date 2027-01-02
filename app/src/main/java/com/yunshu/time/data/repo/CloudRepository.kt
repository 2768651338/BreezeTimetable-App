package com.yunshu.time.data.repo

import android.content.Context
import android.util.Log
import com.yunshu.time.data.datastore.SettingsStore
import com.yunshu.time.data.model.Course
import com.yunshu.time.data.model.PartnerRelation
import com.yunshu.time.data.remote.ApiEnvelope
import com.yunshu.time.data.remote.AuthState
import com.yunshu.time.data.remote.AuthStore
import com.yunshu.time.data.remote.SessionExpiredException
import com.yunshu.time.data.remote.YunshuApi
import com.yunshu.time.data.repo.CloudPayload.ParsedSnapshot
import com.yunshu.time.edu.EduAiEndpointClient
import com.yunshu.time.edu.EduAiEndpointConfig
import com.yunshu.time.edu.EduAiEndpointMetadata
import com.yunshu.time.edu.EduAiEndpointStore
import com.yunshu.time.edu.LocalEduTableParser
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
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
import kotlinx.coroutines.withContext
import kotlinx.coroutines.Dispatchers
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import java.io.IOException
import java.io.InterruptedIOException
import javax.inject.Inject
import javax.inject.Singleton
import retrofit2.HttpException

/** 云端仓库：登录 / 同步 / 口令 / 伙伴 / 教务 / AI。 */
@Singleton
class CloudRepository @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val api: YunshuApi,
    private val authStore: AuthStore,
    private val settingsStore: SettingsStore,
    private val timetableRepo: TimetableRepository,
    private val cloudPayload: CloudPayload,
    private val eduAiEndpointStore: EduAiEndpointStore,
    private val eduAiEndpointClient: EduAiEndpointClient
) {

    companion object {
        const val CAMPUS_CLIENT = "yunshu_time_android"
        const val CAMPUS_REDIRECT = "com.yunshu.timetable://oauth/callback"
        // 分享域名跟随 API 基址（diagnostic 包可被构建参数改写），故不能是编译期常量。
        val H5_BASE: String = com.yunshu.time.data.remote.AppEnvironment.SHARE_BASE
        const val SHARE_PATH = "timetable/importCode?shareCode="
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
        Result.failure(if (error is IOException || error is HttpException) IllegalStateException(cloudErrorMessage(error), error) else error)
    }

    private fun httpErrorBody(error: HttpException): JsonObject? = runCatching {
        error.response()?.errorBody()?.use { Json.parseToJsonElement(it.string()) as? JsonObject }
    }.getOrNull()

    private fun cloudErrorMessage(error: Exception): String = when (error) {
        is SessionExpiredException -> error.message.orEmpty()
        is HttpException -> {
            val message = httpErrorBody(error)?.let(ApiEnvelope::msg)
                ?: "网络服务请求失败（HTTP ${error.code()}），请稍后重试"
            val requestId = error.response()?.headers()?.get("X-Request-ID")
            if (requestId != null && Regex("[a-zA-Z0-9-]{16,64}").matches(requestId)) {
                "$message（请求编号 $requestId）"
            } else {
                message
            }
        }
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

    suspend fun requestCampusAuthorization(challenge: String, state: String, binding: Boolean = false): Result<String> = networkResult {
        val body = if (binding) {
            val session = requireSession()
            api.campusBindingRequest(CAMPUS_CLIENT, CAMPUS_REDIRECT, challenge, "S256", state, session)
                .also { checkSession(session) }
        } else api.campusAuthorizationRequest(CAMPUS_CLIENT, CAMPUS_REDIRECT, challenge, "S256", state)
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

    /**
     * 邮箱验证码登录/注册（兜底入口：手机号收不到短信、或短信通道尚未配置时使用）。
     *
     * 与 [sendEmailCode]（登录后绑定邮箱）是两条链路：这里不需要会话，邮箱没注册过时
     * 后端在同一个事务里建号并直接返回 token，所以一次调用就能进主界面。
     */
    suspend fun sendLoginEmailCode(email: String): Result<Int> = networkResult {
        val body = api.sendEmailLoginCode(normalizedEmail(email))
        check(ApiEnvelope.code(body) == 1) { ApiEnvelope.msg(body).ifBlank { "验证码发送失败，请稍后重试" } }
        (ApiEnvelope.data(body)?.get("resendSeconds") as? JsonPrimitive)?.intOrNull ?: 60
    }

    suspend fun loginWithEmailCode(email: String, code: String): Result<Unit> = networkResult {
        require(code.matches(Regex("[0-9]{4,8}"))) { "请输入邮箱验证码" }
        saveLoginResponse(api.emailLogin(normalizedEmail(email), code), "云枢账号")
    }

    suspend fun loginWithCampusAuthorization(code: String, verifier: String, requestId: String): Result<Unit> = networkResult {
        val session = authStore.snapshot()
        saveLoginResponse(api.campusAuthorizationToken(CAMPUS_CLIENT, CAMPUS_REDIRECT, code, verifier, requestId), expectedSession = session)
    }

    suspend fun campusBindingStatus(): Result<Boolean> = networkResult {
        val session = requireSession()
        val body = api.campusBindingStatus(session)
        checkSession(session)
        check(ApiEnvelope.code(body) == 1) { ApiEnvelope.msg(body) }
        val bound = ApiEnvelope.data(body)?.get("bound") as? JsonPrimitive
        check(bound?.content == "true" || bound?.content == "false") { "绑定状态响应无效" }
        bound?.content == "true"
    }

    // ---- 邮箱绑定 ----
    // 服务端只回 verified/email 这类非密钥字段，客户端不需要缓存密码，绑完即用。

    /** 邮箱绑定状态：未绑定时 email 为空串。 */
    data class EmailBinding(val bound: Boolean, val email: String, val verified: Boolean)

    suspend fun emailBindingStatus(): Result<EmailBinding> = networkResult {
        val session = requireSession()
        val body = api.accountEmail(session)
        checkSession(session)
        check(ApiEnvelope.code(body) == 1) { ApiEnvelope.msg(body) }
        val data = ApiEnvelope.data(body)
        val bound = (data?.get("bound") as? JsonPrimitive)?.contentOrNull == "true"
        val verified = (data?.get("verified") as? JsonPrimitive)?.contentOrNull == "true"
        EmailBinding(bound = bound, email = (data?.get("email") as? JsonPrimitive)?.contentOrNull.orEmpty(), verified = verified)
    }

    suspend fun sendEmailCode(email: String): Result<Int> = networkResult {
        val session = requireSession()
        val body = api.accountEmailCode(normalizedEmail(email), session)
        checkSession(session)
        check(ApiEnvelope.code(body) == 1) { ApiEnvelope.msg(body).ifBlank { "验证码发送失败，请稍后重试" } }
        // 服务端下发重发间隔，客户端据此倒计时，改后台不用发版。
        (ApiEnvelope.data(body)?.get("resendSeconds") as? JsonPrimitive)?.intOrNull ?: 60
    }

    suspend fun bindEmail(email: String, code: String): Result<Unit> = networkResult {
        val session = requireSession()
        require(code.matches(Regex("[0-9]{4,8}"))) { "请输入邮件中的验证码" }
        val body = api.accountEmailBind(normalizedEmail(email), code, session)
        checkSession(session)
        check(ApiEnvelope.code(body) == 1) { ApiEnvelope.msg(body) }
    }

    suspend fun unbindEmail(): Result<Unit> = networkResult {
        val session = requireSession()
        val body = api.accountEmailUnbind(session)
        checkSession(session)
        check(ApiEnvelope.code(body) == 1) { ApiEnvelope.msg(body) }
    }

    /**
     * 邮箱只做保守校验：真正的合法性由服务端确认，这里挡掉明显写错的输入，
     * 避免用户对着一个必失败的表单等验证码。
     */
    internal fun normalizedEmail(email: String): String {
        val value = email.trim().lowercase()
        require(value.length in 6..320 && value.matches(Regex("^[^\\s@]+@[^\\s@]+\\.[^\\s@]+$"))) { "请输入有效邮箱地址" }
        return value
    }

    suspend fun bindCampusAuthorization(code: String, verifier: String, requestId: String): Result<Unit> = networkResult {
        val session = requireSession()
        val body = api.campusBindingConfirm(CAMPUS_CLIENT, CAMPUS_REDIRECT, code, verifier, requestId, session)
        checkSession(session)
        check(ApiEnvelope.code(body) == 1) { ApiEnvelope.msg(body) }
    }

    private suspend fun saveLoginResponse(body: JsonObject, fallbackName: String = "", expectedSession: AuthState? = null) {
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
            if (expectedSession != null) checkSession(expectedSession)
            if (authStore.snapshot().uid != uid) settingsStore.update {
                it.copy(cloudUpdatedAt = 0, autoSyncEnabled = false)
            }
            authStore.save(token, uid, (data?.get("name") as? JsonPrimitive)?.contentOrNull
                ?: (user?.get("name") as? JsonPrimitive)?.contentOrNull ?: fallbackName)
            latestSync.value = null
        }
    }

    suspend fun logout(allDevices: Boolean = false, expectedToken: String? = null): Result<Unit> = networkResult {
        val session = authStore.snapshot()
        check(expectedToken == null || expectedToken == session.token) { "登录状态已变化，请重新操作" }
        backupMutex.withLock {
            check(authStore.snapshot().token == session.token) { "登录账号已变化，请重新操作" }
            check(!allDevices || session.isLoggedIn) { "请重新登录后再退出全部设备" }
            if (session.isLoggedIn) {
                try {
                    val response = if (allDevices) api.signOutAll(session.token, session)
                    else api.signOut(session.token, null, session)
                    check(ApiEnvelope.code(response) == 1) { ApiEnvelope.msg(response) }
                } catch (error: SessionExpiredException) {
                    if (allDevices) throw error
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
        } catch (error: HttpException) {
            if (error.code() == 409) {
                val body = httpErrorBody(error)
                publishSync(SyncEvent.Conflict((body?.get("cloudUpdatedAt") as? JsonPrimitive)?.longOrNull ?: 0L))
            } else {
                publishSync(SyncEvent.Failure(cloudErrorMessage(error)))
            }
            false
        } catch (error: Exception) {
            publishSync(SyncEvent.Failure(cloudErrorMessage(error)))
            false
        }
    }

    suspend fun exportAccount(expectedToken: String): Result<JsonObject> = networkResult {
        val session = requireSession()
        check(session.token == expectedToken) { "登录状态已变化，请重新操作" }
        val body = api.accountExport(session)
        checkSession(session)
        check(ApiEnvelope.code(body) == 1) { ApiEnvelope.msg(body) }
        body["data"] as? JsonObject ?: error("账号数据格式无效")
    }

    /** 拉取云端快照（不落库，由调用方决定覆盖策略）。 */
    suspend fun listCloudHistory(): Result<List<Long>> = networkResult {
        val session = requireSession()
        val body = api.timetableHistory(session)
        checkSession(session)
        check(ApiEnvelope.code(body) == 1) { ApiEnvelope.msg(body) }
        val versions = body["data"] as? JsonArray ?: error("云备份历史格式无效")
        versions.map { item ->
            val version = ((item as? JsonObject)?.get("updated") as? JsonPrimitive)?.longOrNull
            check(version != null && version in 1L..9_999_999_999L) { "云备份版本无效" }
            version
        }
    }

    private suspend fun pullCloudSnapshot(session: AuthState, version: Long?): ParsedSnapshot {
        val body = api.timetableGet(session, version)
        checkSession(session)
        check(ApiEnvelope.code(body) == 1) { ApiEnvelope.msg(body) }
        val dataStr = ApiEnvelope.dataString(body)
            ?: throw IllegalStateException("云端暂无课表备份")
        check(dataStr.length <= MAX_IMPORT_JSON) { "云端数据异常过大" }
        val updatedAt = ApiEnvelope.updatedAt(body)
        check(version == null || version == updatedAt) { "云端返回的备份版本已变化，请重新选择" }
        return cloudPayload.parseSnapshot(dataStr).copy(cloudUpdatedAt = updatedAt)
    }

    /** 从云端恢复：只读远端，再由本地仓库统一应用课程、模板与设置。 */
    suspend fun restoreFromCloud(version: Long? = null, expectedAccount: AuthState? = null): Result<Int> = backupMutex.withLock {
        networkResult {
            val session = requireSession()
            check(expectedAccount == null || session == expectedAccount) { "登录状态已变化，请重新选择备份" }
            val previousStatus = latestSync.value
            val snapshot = pullCloudSnapshot(session, version)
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
                    homeTabBarVisible = true,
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

    data class OwnedShare(val code: String, val expiresAt: Long)

    suspend fun listShares(): Result<List<OwnedShare>> = networkResult {
        val session = authStore.snapshot()
        check(session.isLoggedIn) { "请先登录后管理分享" }
        val body = api.timetableShares(session)
        checkSession(session)
        check(ApiEnvelope.code(body) == 1) { ApiEnvelope.msg(body) }
        val rows = ApiEnvelope.data(body)?.get("rows") as? JsonArray ?: error("服务器返回的分享列表无效")
        rows.map { row ->
            val entry = row as? JsonObject ?: error("服务器返回的分享记录无效")
            val code = (entry["code"] as? JsonPrimitive)?.contentOrNull ?: error("分享记录缺少口令")
            val expiresAt = (entry["expires_at"] as? JsonPrimitive)?.contentOrNull?.toLongOrNull() ?: error("分享记录缺少有效期")
            OwnedShare(code, expiresAt)
        }
    }

    suspend fun revokeShare(code: String): Result<Unit> = networkResult {
        val session = authStore.snapshot()
        check(session.isLoggedIn) { "请先登录后管理分享" }
        val body = api.timetableRevokeShare(code, session)
        checkSession(session)
        check(ApiEnvelope.code(body) == 1) { ApiEnvelope.msg(body) }
    }

    suspend fun exportShareCode(onlyCurrentWeek: Boolean, hideRemarks: Boolean, displayedWeek: Int): Result<Pair<String, String>> =
        networkResult {
            val session = authStore.snapshot()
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
            val signedIn = session.takeIf { it.isLoggedIn }
            checkSession(session)
            val body = api.timetableShareCode(params, signedIn?.let { "long" }, signedIn)
            checkSession(session)
            check(ApiEnvelope.code(body) == 1) { ApiEnvelope.msg(body) }
            val data = ApiEnvelope.data(body)
            val code = (data?.get("shareCode") as? JsonPrimitive)?.contentOrNull?.takeIf { it.matches(Regex("(?:[A-Z0-9]{6}|[A-F0-9]{32})")) }
                ?: throw IllegalStateException("口令生成失败")
            code to shareLink(code)
        }

    suspend fun importShareCode(code: String): Result<ParsedSnapshot> = networkResult {
        val normalizedCode = code.trim().uppercase(java.util.Locale.ROOT)
        require(normalizedCode.matches(Regex("(?:[A-Z0-9]{6}|[A-F0-9]{32})"))) { "请输入 6 位或 32 位分享口令" }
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
            // The user explicitly retained this aggregate statistic; send only its
            // minimal course tuple and never attach the logged-in AuthState.
            val body = api.timetableClassmates(courseName.trim(), sectionLabel, teacher.trim())
            if (ApiEnvelope.code(body) != 1) return@networkResult ""
            val data = ApiEnvelope.data(body)
            if (data?.get("available")?.jsonPrimitive?.booleanOrNull == false) {
                return@networkResult "暂不可用"
            }
            data?.get("countText")?.jsonPrimitive?.content
                ?: data?.get("count")?.jsonPrimitive?.content?.let { "约 ${it} 人" }
                ?: ""
        }

    // ---------- 教务解析 ----------

    /** QZ and Kingosoft HTML parsing stays on-device; no account or service call is involved. */
    suspend fun parseEduHtmlLocally(html: String): Result<List<Course>> = networkResult {
        check(html.toByteArray(Charsets.UTF_8).size <= MAX_IMPORT_JSON) { "教务页面内容异常过大" }
        withContext(Dispatchers.Default) { LocalEduTableParser.parse(html) }
    }

    /** GUAT is collected as a structured object from its visible DOM, then only validated locally. */
    suspend fun parseCollectedEduCourses(content: String): Result<List<Course>> = networkResult {
        check(content.length <= MAX_IMPORT_JSON) { "教务页面内容异常过大" }
        cloudPayload.parseEduCourses(content)
    }

    // ---------- AI ----------

    /** AI 解析结果：课程本身仍由 CloudPayload 整批校验；notices 用于提示 AI 无法确定的内容。 */
    data class EduAiResult(val courses: List<Course>, val notices: List<String>)

    suspend fun getEduAiEndpointMetadata(): EduAiEndpointMetadata? = withContext(Dispatchers.IO) {
        eduAiEndpointStore.loadMetadata()
    }

    suspend fun saveEduAiEndpoint(baseUrl: String, model: String, apiKey: String?) = withContext(Dispatchers.IO) {
        val normalizedUrl = EduAiEndpointConfig.parseBaseUrl(baseUrl).toString().trimEnd('/')
        val secret = apiKey?.takeIf { it.isNotBlank() } ?: run {
            val existing = eduAiEndpointStore.load() ?: error("请输入 API Key")
            check(existing.baseUrl == normalizedUrl) { "服务地址已变化，请重新填写 API Key，旧密钥不会发往新地址" }
            existing.apiKey
        }
        val config = EduAiEndpointConfig(normalizedUrl, model.trim(), secret).validated()
        eduAiEndpointStore.save(config)
    }

    suspend fun clearEduAiEndpoint() = withContext(Dispatchers.IO) {
        eduAiEndpointStore.clear()
    }

    suspend fun parseEduHtmlWithAi(
        content: String,
        maxWeek: Int,
        sectionCount: Int,
        schoolId: String?
    ): Result<EduAiResult> = networkResult {
        check(schoolId == null) { "AI 通用解析不需要学校适配信息，请重新打开导入" }
        val config = withContext(Dispatchers.IO) { eduAiEndpointStore.load() }
            ?: error("请先配置自己的 OpenAI 兼容 API 地址、模型和 API Key")
        val raw = eduAiEndpointClient.parse(config, content, maxWeek, sectionCount)
        val courses = cloudPayload.parseEduCourses(raw)
        check(courses.isNotEmpty()) { "AI 未解析到有效课程，请核对页面并重试" }
        val notices = (Json.parseToJsonElement(raw) as? JsonObject)?.get("notices") as? JsonArray
        check(notices == null || notices.all { it is JsonPrimitive && it.isString }) { "AI 返回的附注格式无效，本批未导入" }
        EduAiResult(courses, notices?.map { it.jsonPrimitive.content } ?: emptyList())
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
