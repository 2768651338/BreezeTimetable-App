package com.yunshu.time.edu.legacy

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

/**
 * Merged catalogue + runtime adapter loader. The pinned Shiguang primary
 * catalogue and its scripts are shipped in the APK and are always preferred.
 * The legacy edu-ai-dock secondary catalogue can be refreshed from its two
 * pinned HTTPS mirrors; only secondary adapter JavaScript is downloaded.
 */
internal class LegacyCatalogueRepository(
    context: Context,
    baseClient: OkHttpClient = OkHttpClient(),
) {
    private val appContext = context.applicationContext
    private val root = File(appContext.filesDir, "legacy_catalogue")
    private val indexCache = File(root, "school_index.json")
    private val scriptCache = File(root, "scripts")
    private val client = baseClient.newBuilder()
        .followRedirects(false)
        .followSslRedirects(false)
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .build()

    suspend fun initialSnapshot(): LegacyCatalogueSnapshot = withContext(Dispatchers.IO) {
        val primary = readBundledPrimary()
        val cached = readCachedSecondary()
        val secondary = cached ?: runCatching { readBundledSecondary() }.getOrNull()
        snapshot(primary, secondary, if (cached != null) LegacyCatalogueOrigin.CACHE else LegacyCatalogueOrigin.BUNDLED)
    }

    /**
     * Network refresh updates only the secondary AI catalogue from the pinned
     * mirrors. The primary bundled snapshot is never replaced by network data.
     * A failed refresh never overwrites the last valid cache.
     */
    suspend fun refresh(): LegacyCatalogueSnapshot = withContext(Dispatchers.IO) {
        val primary = readBundledPrimary()
        var lastError: Exception? = null
        for (url in LegacySourcePolicy.indexUrls) {
            try {
                val raw = fetchText(url.toString(), LEGACY_INDEX_LIMIT)
                val parsed = LegacyProtocol.parseIndex(raw)
                if (parsed.protocolVersion != 1) throw LegacyFormatException("旧 AI 目录协议版本不受支持")
                writeCache(indexCache, raw, LEGACY_INDEX_LIMIT)
                return@withContext snapshot(primary, parsed, LegacyCatalogueOrigin.NETWORK)
            } catch (failure: Exception) {
                lastError = failure
            }
        }
        throw LegacyFormatException("目录刷新失败，已保留上次可用目录（${lastError?.message ?: "网络不可用"}）")
    }

    suspend fun fetchScript(adapter: LegacyAdapter): LegacyScript = withContext(Dispatchers.IO) {
        if (adapter.importUrl.isBlank()) {
            throw LegacyUnsupportedException(LEGACY_GENERAL_TOOL_ENTRY_MESSAGE)
        }
        if (!adapter.scriptAvailable) throw LegacyUnsupportedException("该教务适配器暂未提供可执行脚本")
        if (adapter.source == LegacyAdapterSource.SHIGUANG) {
            return@withContext readBundledPrimaryScript(adapter)
        }
        val urls = LegacySourcePolicy.scriptUrls(adapter.assetJsPath)
        val cache = File(scriptCache, sha256(adapter.assetJsPath) + ".js")
        var lastError: Exception? = null
        for (url in urls) {
            try {
                val raw = fetchText(url.toString(), LEGACY_SCRIPT_LIMIT)
                validateScript(raw)
                writeCache(cache, raw, LEGACY_SCRIPT_LIMIT)
                return@withContext LegacyScript(raw, fromCache = false)
            } catch (failure: Exception) {
                lastError = failure
            }
        }
        if (cache.isFile && cache.length() in 1..LEGACY_SCRIPT_LIMIT.toLong()) {
            val cached = runCatching { cache.readText(Charsets.UTF_8) }.getOrNull()
            if (cached != null && runCatching { validateScript(cached) }.isSuccess) {
                return@withContext LegacyScript(cached, fromCache = true)
            }
        }
        throw LegacyFormatException("适配脚本下载失败，请检查网络后重试（${lastError?.message ?: "没有可用来源"}）")
    }

    private fun readBundledPrimary(): LegacySchoolIndex =
        LegacyProtocol.parseIndex(readAsset("edu_shiguang/school_index.json"))

    private fun readBundledSecondary(): LegacySchoolIndex =
        LegacyProtocol.parseIndex(readAsset("edu_ai_dock/school_index.json"))

    private fun readBundledPrimaryScript(adapter: LegacyAdapter): LegacyScript {
        if (!LegacyProtocol.isSafeAssetPath(adapter.assetJsPath)) {
            throw LegacyFormatException("内置适配脚本路径无效")
        }
        val raw = try {
            readAsset("edu_shiguang/${adapter.assetJsPath}")
        } catch (_: IOException) {
            throw LegacyFormatException("内置适配脚本缺失，无法运行该适配器")
        }
        validateScript(raw)
        return LegacyScript(raw, fromCache = false)
    }

    private fun snapshot(
        primary: LegacySchoolIndex,
        secondary: LegacySchoolIndex?,
        origin: LegacyCatalogueOrigin,
    ): LegacyCatalogueSnapshot {
        val merged = LegacyProtocol.merge(primary, secondary)
        return LegacyCatalogueSnapshot(
            index = merged,
            origin = origin,
            primaryVersion = primary.versionId,
            secondaryVersion = secondary?.versionId,
            primaryAdapterCount = primary.schools.sumOf { it.adapters.size },
            secondaryAdapterCount = secondary?.schools?.sumOf { it.adapters.size } ?: 0,
        )
    }

    private fun readCachedSecondary(): LegacySchoolIndex? {
        if (!indexCache.isFile || indexCache.length() !in 1..LEGACY_INDEX_LIMIT.toLong()) return null
        return runCatching {
            val parsed = LegacyProtocol.parseIndex(indexCache.readText(Charsets.UTF_8))
            if (parsed.protocolVersion == 1) parsed else null
        }.getOrNull()
    }

    private fun readAsset(path: String): String =
        appContext.assets.open(path).bufferedReader(Charsets.UTF_8).use { it.readText() }

    private fun validateScript(raw: String) {
        if (raw.isBlank() || raw.any { it == '\u0000' } || '\uFFFD' in raw) {
            throw LegacyFormatException("适配脚本内容无效")
        }
    }

    private fun fetchText(url: String, limit: Int): String {
        val request = Request.Builder().url(url).get().header("Accept", "application/json, text/javascript, */*;q=0.1").build()
        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw IOException("HTTP ${response.code}")
            if (response.request.url.toString() != url) throw IOException("来源重定向未获允许")
            val body = response.body ?: throw IOException("响应为空")
            if (body.contentLength() > limit) throw IOException("响应超出大小限制")
            val bytes = readLimited(body.byteStream(), limit)
            if (bytes.isEmpty()) throw IOException("响应为空")
            return String(bytes, Charsets.UTF_8)
        }
    }

    private fun readLimited(input: java.io.InputStream, limit: Int): ByteArray {
        input.use { stream ->
            val output = java.io.ByteArrayOutputStream()
            val buffer = ByteArray(8192)
            var total = 0
            while (true) {
                val read = stream.read(buffer)
                if (read < 0) break
                total += read
                if (total > limit) throw IOException("响应超出大小限制")
                output.write(buffer, 0, read)
            }
            return output.toByteArray()
        }
    }

    private fun writeCache(file: File, raw: String, limit: Int) {
        val bytes = raw.toByteArray(Charsets.UTF_8)
        if (bytes.isEmpty() || bytes.size > limit) throw IOException("缓存大小无效")
        val parent = file.parentFile ?: throw IOException("缓存目录无效")
        if (!parent.isDirectory && !parent.mkdirs()) throw IOException("无法创建缓存目录")
        val temporary = File(parent, file.name + ".tmp")
        temporary.writeBytes(bytes)
        if (!temporary.renameTo(file)) {
            file.delete()
            if (!temporary.renameTo(file)) {
                temporary.delete()
                throw IOException("无法写入缓存")
            }
        }
    }

    private fun sha256(value: String): String =
        MessageDigest.getInstance("SHA-256").digest(value.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
}
