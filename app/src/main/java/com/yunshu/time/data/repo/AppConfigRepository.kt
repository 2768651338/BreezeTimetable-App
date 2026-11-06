package com.yunshu.time.data.repo

import com.yunshu.time.data.datastore.AppConfigStore
import com.yunshu.time.data.datastore.CachedAppConfig
import com.yunshu.time.data.model.AppConfig
import com.yunshu.time.data.remote.ApiEnvelope
import com.yunshu.time.data.remote.AppEnvironment
import com.yunshu.time.data.remote.YunshuApi
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class AppConfigRepository @Inject constructor(
    private val api: YunshuApi,
    private val store: AppConfigStore,
    private val json: Json
) {
    private val mutableConfig = MutableStateFlow(AppConfig())
    val config = mutableConfig.asStateFlow()
    private val mutex = Mutex()
    private val cacheMutex = Mutex()
    private var cacheLoaded = false
    private var fetchedAt = 0L
    private var attemptedAt = 0L
    private val promptedVersions = mutableSetOf<Int>()

    @Synchronized
    fun claimUpdatePrompt(versionCode: Int): Boolean = promptedVersions.add(versionCode)

    private fun decode(payload: String): JsonObject? = runCatching {
        (json.parseToJsonElement(payload) as? JsonObject)?.takeIf(::matchesIdentity)
    }.getOrNull()

    private fun matchesIdentity(data: JsonObject): Boolean =
        (data["keyKey"] as? JsonPrimitive)?.contentOrNull == AppEnvironment.APP_KEY &&
            (data["name"] as? JsonPrimitive)?.takeIf { it.isString }?.contentOrNull?.isNotBlank() == true

    /** 仅加载缓存，供小组件等短时后台任务使用，不等待网络。 */
    suspend fun loadCache() = cacheMutex.withLock { loadCacheLocked() }

    private suspend fun loadCacheLocked() {
        if (cacheLoaded) return
        try {
            store.read()?.let { cached ->
                decode(cached.payload)?.let { data ->
                    mutableConfig.value = AppConfig.fromRemote(data, json)
                    fetchedAt = cached.fetchedAt
                }
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            // 缓存不可用时保留本地默认信息，仍继续尝试真实接口。
        }
        cacheLoaded = true
    }

    /** 同一进程串行刷新，失败重试两次，始终保留最后一次有效配置。 */
    suspend fun refresh(force: Boolean = false): Boolean = mutex.withLock {
        loadCache()
        val now = System.currentTimeMillis()
        if (!force && fetchedAt > 0 && now >= fetchedAt && now - fetchedAt < CACHE_TTL) return@withLock true
        if (!force && attemptedAt > 0 && now >= attemptedAt && now - attemptedAt < RETRY_COOLDOWN) return@withLock false
        if (AppEnvironment.APP_KEY.isBlank()) return@withLock false
        attemptedAt = now
        repeat(3) { attempt ->
            try {
                val response = api.getAppInfo(AppEnvironment.APP_KEY)
                check(ApiEnvelope.code(response) == 1) { ApiEnvelope.msg(response) }
                val data = checkNotNull(ApiEnvelope.data(response))
                check(matchesIdentity(data)) { "应用配置身份不匹配" }
                val updated = AppConfig.fromRemote(data, json)
                fetchedAt = System.currentTimeMillis()
                mutableConfig.value = updated
                try {
                    store.save(CachedAppConfig(data.toString(), fetchedAt))
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    // 磁盘不可写不应丢弃本次已经取得的有效配置。
                }
                return@withLock true
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                if (attempt < 2) delay(1_000L * (attempt + 1))
            }
        }
        false
    }

    private companion object {
        const val CACHE_TTL = 24 * 60 * 60 * 1_000L
        const val RETRY_COOLDOWN = 60 * 1_000L
    }
}
