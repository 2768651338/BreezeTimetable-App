package com.yunshu.time.data.repo

import android.content.Context
import android.util.Log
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
import com.yunshu.time.push.GetuiPush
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
import kotlinx.coroutines.withTimeoutOrNull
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

/** 服务端下发的 AI 解析能力：未配置时 enabled=false，上限为单次模型调用字节数。 */
data class EduAiInfo(val enabled: Boolean, val maxInputBytes: Int, val maxParts: Int)

/** 云端仓库：登录 / 同步 / 口令 / 伙伴 / 教务 / AI。 */
@Singleton
class CloudRepository @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val api: YunshuApi,
    private val authStore: AuthStore,
    private val settingsStore: SettingsStore,
    private val timetableRepo: TimetableRepository,
    private val cloudPayload: CloudPayload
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
    private val pushBindingMutex = Mutex()
    private val pushBindingStarted = java.util.concurrent.atomic.AtomicBoolean(false)
    private var boundSessionToken = ""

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
        is HttpException -> httpErrorBody(error)?.let(ApiEnvelope::msg)
            ?: "网络服务请求失败（HTTP ${error.code()}），请稍后重试"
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

    suspend fun logout(): Result<Unit> = networkResult {
        val session = authStore.snapshot()
        backupMutex.withLock {
            pushBindingMutex.withLock {
                check(authStore.snapshot().token == session.token) { "登录账号已变化，请重新操作" }
                if (session.isLoggedIn) {
                    val previousClientId = GetuiPush.submittedClientId(context, session.uid)
                        .ifBlank { GetuiPush.clientId(context) }
                    try {
                        val response = api.signOut(session.token, previousClientId.takeIf(String::isNotBlank), session)
                        check(ApiEnvelope.code(response) == 1) { ApiEnvelope.msg(response) }
                        GetuiPush.markUnbound(context)
                    } catch (_: SessionExpiredException) {
                        // A confirmed expired session has already been revoked.
                        GetuiPush.markUnbound(context)
                    }
                }
                val current = authStore.snapshot()
                check(current.token == session.token || !current.isLoggedIn) { "登录账号已变化，请重新操作" }
                settingsStore.update { it.copy(autoSyncEnabled = false, cloudUpdatedAt = 0) }
                authStore.clear()
                boundSessionToken = ""
                latestSync.value = null
            }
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

    /**
     * 绑定、解绑和退出共用一把锁；状态变化不取消已经发出的写请求。
     * 联网、SDK 重连和前台恢复均能重新触发有限重试。
     */
    fun startPushBinding(scope: CoroutineScope) {
        if (!pushBindingStarted.compareAndSet(false, true)) return
        scope.launch {
            combine(authStore.authState, GetuiPush.state, GetuiPush.bindingRefresh) { auth, push, refresh ->
                PushBindingSignal(
                    token = auth.token,
                    uid = auth.uid,
                    enabled = push.enabled,
                    registered = push.registered,
                    clientId = push.clientId,
                    online = push.online,
                    refresh = refresh
                )
            }.distinctUntilChanged().collect { signal ->
                if (signal.token.isBlank() || signal.uid <= 0 || signal.clientId.isBlank()) return@collect
                reconcilePushBinding(signal)
            }
        }
    }

    private suspend fun reconcilePushBinding(signal: PushBindingSignal) {
        val delays = longArrayOf(0L, 2_000L, 5_000L)
        for ((index, wait) in delays.withIndex()) {
            if (wait > 0) delay(wait)
            val completed = pushBindingMutex.withLock {
                val session = authStore.snapshot()
                val push = GetuiPush.state.value
                if (session.token != signal.token || session.uid != signal.uid ||
                    push.enabled != signal.enabled || push.clientId != signal.clientId) return@withLock true
                if (push.enabled) {
                    if (!push.registered) return@withLock true
                    if (boundSessionToken == session.token && GetuiPush.isBound(context, push.clientId, session.uid)) {
                        return@withLock true
                    }
                    // 保留可能已经到达服务端的 CID，响应丢失时仍能准确解绑。
                    GetuiPush.recordBindingAttempt(context, push.clientId, session.uid)
                    val updated = updatePushClient(session, push.clientId, null)
                    val currentSession = authStore.snapshot()
                    val currentPush = GetuiPush.state.value
                    if (currentSession.token != session.token || currentSession.uid != session.uid) return@withLock true
                    if (currentPush.enabled != push.enabled || currentPush.clientId != push.clientId) {
                        boundSessionToken = ""
                        GetuiPush.requestBindingRetry()
                        return@withLock true
                    }
                    if (updated) {
                        GetuiPush.markBound(context, push.clientId, session.uid)
                        boundSessionToken = session.token
                    }
                    updated
                } else {
                    val submitted = GetuiPush.submittedClientId(context, session.uid)
                    if (submitted.isBlank()) return@withLock true
                    boundSessionToken = ""
                    val updated = updatePushClient(session, "", submitted)
                    if (updated && authStore.snapshot().token == session.token) GetuiPush.markUnbound(context)
                    updated
                }
            }
            if (completed) return
            if (index == delays.lastIndex) GetuiPush.markBindingFailed(context)
        }
    }

    private suspend fun updatePushClient(
        session: AuthState,
        clientId: String,
        previousClientId: String?
    ): Boolean = try {
        val response = api.setPushClientId(session.token, clientId, previousClientId, "2", session)
        ApiEnvelope.code(response) == 1 && response["pushAppType"]?.jsonPrimitive?.contentOrNull == "timetable"
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (expired: SessionExpiredException) {
        false
    } catch (error: Exception) {
        Log.w("GetuiPushBinding", "推送账号绑定请求失败 type=${error.javaClass.simpleName}")
        false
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

    /** AI 解析结果：课程本身仍由 CloudPayload 整批校验；notices 用于提示 AI 无法确定的内容。 */
    data class EduAiResult(val courses: List<Course>, val notices: List<String>)

    /** 探测服务端 AI 能力与统一输入上限；未配置时 enabled=false，客户端据此禁用入口。 */
    suspend fun eduAiInfo(): Result<EduAiInfo> = networkResult {
        val token = authStore.snapshot().token
        check(token.isNotBlank()) { "请先登录" }
        val body = api.eduAiInfo()
        check(ApiEnvelope.code(body) == 1) { ApiEnvelope.msg(body) }
        val data = ApiEnvelope.data(body)
        EduAiInfo(
            enabled = data?.get("enabled")?.jsonPrimitive?.booleanOrNull ?: false,
            maxInputBytes = data?.get("maxInputBytes")?.jsonPrimitive?.intOrNull ?: (256 * 1024),
            maxParts = data?.get("maxParts")?.jsonPrimitive?.intOrNull ?: 7
        )
    }

    suspend fun parseEduHtmlWithAi(
        content: String,
        maxWeek: Int,
        sectionCount: Int
    ): Result<EduAiResult> = networkResult {
        check(content.isNotBlank()) { "课表内容为空，请打开当前学期课表后重试" }
        // 与服务端同一口径：按 UTF-8 字节判断，而不是字符数。
        check(content.toByteArray(Charsets.UTF_8).size <= 1024 * 1024) { "课表内容超过上限，请仅打开当前学期课表后重试" }
        val session = authStore.snapshot()
        check(session.token.isNotBlank()) { "请先登录" }
        val body = api.parseEduAi(session, content, maxWeek.toString(), sectionCount.toString(), "1")
        checkSession(session)
        check(ApiEnvelope.code(body) == 1) { ApiEnvelope.msg(body) }
        val initial = ApiEnvelope.data(body) ?: error("AI 解析响应异常，请稍后重试")
        val data = if (initial["status"]?.jsonPrimitive?.contentOrNull == "processing") {
            val jobId = initial["jobId"]?.jsonPrimitive?.contentOrNull
            check(jobId != null && jobId.matches(Regex("[0-9a-f-]{36}"))) { "AI 解析任务编号无效，请稍后重试" }
            withTimeoutOrNull(135_000L) { awaitEduAiResult(session, jobId) }
                ?: error("等待 AI 解析结果超时，未导入课程，请稍后重试")
        } else initial
        val coursesJson = (data["courses"] as? JsonArray)
            ?: throw IllegalStateException("AI 解析结果缺少课程数组，本批未导入")
        val notices = (data["notices"] as? JsonArray)?.mapNotNull { it.jsonPrimitive.contentOrNull }.orEmpty()
        EduAiResult(cloudPayload.parseEduCourses(coursesJson.toString()), notices)
    }

    private suspend fun awaitEduAiResult(session: AuthState, jobId: String): JsonObject {
        while (true) {
            delay(2_000L)
            checkSession(session)
            val body = api.eduAiResult(session, jobId)
            checkSession(session)
            check(ApiEnvelope.code(body) == 1) { ApiEnvelope.msg(body) }
            val data = ApiEnvelope.data(body) ?: error("AI 解析响应异常，请稍后重试")
            when (data["status"]?.jsonPrimitive?.contentOrNull) {
                "completed" -> return data
                "processing" -> continue
                else -> error("AI 解析任务状态异常，请稍后重试")
            }
        }
    }

    suspend fun aiSuggest(scene: String, context: String): Result<String> = networkResult {
        val token = authStore.snapshot().token
        check(token.isNotBlank()) { "请先登录" }
        val body = api.aiSuggest(token, scene, context)
        check(ApiEnvelope.code(body) == 1) { ApiEnvelope.msg(body) }
        (ApiEnvelope.data(body)?.get("content")?.jsonPrimitive?.content)
            ?: throw IllegalStateException("AI 未返回内容")
    }

    private data class PushBindingSignal(
        val token: String,
        val uid: Long,
        val enabled: Boolean,
        val registered: Boolean,
        val clientId: String,
        val online: Boolean,
        val refresh: Long
    )
}
