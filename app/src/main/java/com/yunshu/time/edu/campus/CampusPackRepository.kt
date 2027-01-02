package com.yunshu.time.edu.campus

import android.content.Context
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Headers
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Dns
import okhttp3.Request
import okhttp3.Response
import java.io.File
import java.io.IOException
import java.net.InetAddress
import java.net.Inet6Address
import java.net.UnknownHostException
import java.net.Proxy
import java.util.concurrent.TimeUnit
import java.security.MessageDigest

/**
 * Remote catalogue and package cache. Only validated HTTPS URLs are fetched; account
 * values are deliberately not persisted by this class.
 */
class CampusPackRepository(
    private val context: Context,
    catalogueUrls: List<String> = DEFAULT_CATALOGUE_URLS,
    private val client: OkHttpClient = defaultClient(),
) {
    private val endpoints = CampusPackEndpointPolicy.endpoints(catalogueUrls)
    private val root = File(context.noBackupFilesDir, "campus-packs/${CampusPackEndpointPolicy.cacheKey(endpoints)}")
    private val sourceFile = File(root, SOURCE_FILE)
    private val safeClient = client.newBuilder().dns(CampusPackPublicDns).build()

    init {
        // Keep construction safe for Compose/main-thread callers. DNS and address
        // classification happen in fetch() on Dispatchers.IO instead.
        endpoints.forEach { url ->
            require(CampusPackUrlPolicy.validateStructural(url) != null) { "功能包目录地址必须是 HTTPS 地址" }
        }
        root.mkdirs()
    }

    /** Read the signed-with-the-APK catalogue without opening a socket. */
    fun bundledCatalogue(): CampusPackCatalogue? = runCatching {
        context.assets.open("$BUNDLED_ASSET_ROOT/index.json").bufferedReader(Charsets.UTF_8).use { input ->
            CampusPackParser.parseCatalogue(input.readText())
        }
    }.getOrNull()

    /** Bundled copy wins for first launch; a refresh result is optional, never a gate. */
    fun localCatalogue(): CampusPackCatalogue? = bundledCatalogue() ?: cachedCatalogue()

    fun hasBundledPack(summary: CampusPackSummary): Boolean {
        if (summary.path != CampusPackParser.expectedPath(summary.id)) return false
        return runCatching {
            context.assets.open("$BUNDLED_ASSET_ROOT/${summary.path}").use { true }
        }.getOrDefault(false)
    }

    /**
     * Parse a real file from the APK. Null means this engine cannot execute its
     * script dialect; it must never turn an incompatibility into a network download.
     */
    fun bundledPack(summary: CampusPackSummary): CampusPack? {
        if (!hasBundledPack(summary)) return null
        return runCatching {
            val text = context.assets.open("$BUNDLED_ASSET_ROOT/${summary.path}")
                .bufferedReader(Charsets.UTF_8).use { it.readText() }
            CampusPackParser.parsePack(text).takeIf {
                it.id == summary.id && it.version == summary.version
            }
        }.getOrNull()
    }

    fun cachedCatalogue(): CampusPackCatalogue? =
        readFile(File(root, CATALOGUE_FILE))?.let { runCatching { CampusPackParser.parseCatalogue(it) }.getOrNull() }

    fun cachedPack(id: String): CampusPack? {
        if (!CampusPackParser.isValidId(id)) return null
        return readFile(packFile(id))?.let { runCatching { CampusPackParser.parsePack(it) }.getOrNull() }
    }

    suspend fun refreshCatalogue(): CampusPackCatalogue = withContext(Dispatchers.IO) {
        var lastFailure: Throwable? = null
        for (source in orderedSources()) {
            val response = try {
                fetch(source, MAX_CATALOGUE_BYTES)
            } catch (error: IOException) {
                lastFailure = error
                continue
            }
            val catalogue = try {
                CampusPackParser.parseCatalogue(response.body).also { catalogue ->
                    require(catalogue.protocolVersion <= CampusPackParser.PROTOCOL_VERSION) { "功能包目录协议版本过高" }
                    require(catalogue.packs.isNotEmpty()) { "功能包目录为空或不可用" }
                }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                lastFailure = error
                continue
            }
            atomicWrite(File(root, CATALOGUE_FILE), response.bytes)
            atomicWrite(sourceFile, source.toByteArray(Charsets.UTF_8))
            return@withContext catalogue
        }
        throw CampusPackEndpointPolicy.unavailable("目录", lastFailure)
    }

    suspend fun downloadPack(summary: CampusPackSummary): CampusPack = withContext(Dispatchers.IO) {
        require(CampusPackParser.isValidId(summary.id)) { "功能包 id 不合法" }
        require(summary.path == CampusPackParser.expectedPath(summary.id)) { "功能包路径不合法" }
        var lastFailure: Throwable? = null
        for (source in orderedSources()) {
            val base = source.toHttpUrlOrNull() ?: continue
            val parentPath = base.encodedPath.substringBeforeLast('/', "")
            val url = base.newBuilder().encodedPath("${parentPath.trimEnd('/')}/${summary.path}").build()
            val response = try {
                fetch(url.toString(), MAX_PACK_BYTES)
            } catch (error: IOException) {
                lastFailure = error
                continue
            }
            val pack = try {
                CampusPackParser.parsePack(response.body).also { pack ->
                    require(pack.id == summary.id) { "下载包 id 与目录不一致" }
                    require(pack.version == summary.version) { "下载包版本与目录不一致" }
                }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                lastFailure = error
                continue
            }
            atomicWrite(packFile(summary.id), response.bytes)
            atomicWrite(sourceFile, source.toByteArray(Charsets.UTF_8))
            return@withContext pack
        }
        throw CampusPackEndpointPolicy.unavailable("下载", lastFailure)
    }

    suspend fun ensurePack(summary: CampusPackSummary): CampusPack =
        bundledPack(summary)?.takeIf { it.version == summary.version }
            ?: cachedPack(summary.id)?.takeIf { it.version == summary.version }
            ?: downloadPack(summary)

    fun catalogueFile(): File = File(root, CATALOGUE_FILE)

    fun packFile(id: String): File = File(root, CampusPackParser.expectedPath(id))

    private fun orderedSources(): List<String> =
        CampusPackEndpointPolicy.ordered(endpoints, readFile(sourceFile)?.trim())

    private suspend fun fetch(rawUrl: String, maxBytes: Long): Downloaded = withContext(Dispatchers.IO) {
        var current = CampusPackUrlPolicy.validate(rawUrl) ?: throw IOException("远端地址未通过 HTTPS 安全校验")
        val originHost = current.host.lowercase()
        repeat(MAX_REDIRECTS + 1) { hop ->
            val request = Request.Builder().url(current).header("Accept", "application/json,text/plain;q=0.9").get().build()
            safeClient.newCall(request).execute().use { response ->
                if (response.isRedirect) {
                    if (hop >= MAX_REDIRECTS) throw IOException("重定向次数过多")
                    val location = response.header("Location") ?: throw IOException("重定向缺少地址")
                    val next = current.resolve(location) ?: throw IOException("远端重定向地址无效")
                    val validated = CampusPackUrlPolicy.validate(next.toString())
                        ?: throw IOException("远端重定向地址未通过 HTTPS 安全校验")
                    if (!CampusPackEndpointPolicy.redirectAllowed(originHost, validated)) throw IOException("远端重定向目标不在允许范围内")
                    current = validated
                    return@use
                }
                if (!response.isSuccessful) throw IOException("远端返回 HTTP ${response.code}")
                val bytes = readBounded(response, maxBytes)
                val body = bytes.toString(Charsets.UTF_8)
                return@withContext Downloaded(bytes, body)
            }
        }
        error("网络请求未完成")
    }

    private fun readBounded(response: Response, maxBytes: Long): ByteArray {
        val body = response.body ?: throw IOException("响应为空")
        val declared = body.contentLength()
        if (declared > maxBytes) throw IOException("响应内容过大")
        body.byteStream().use { input ->
            val output = java.io.ByteArrayOutputStream(minOf(maxBytes, 64 * 1024).toInt())
            val buffer = ByteArray(16 * 1024)
            var total = 0L
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                total += count
                if (total > maxBytes) throw IOException("响应内容过大")
                output.write(buffer, 0, count)
            }
            return output.toByteArray()
        }
    }

    private fun readFile(file: File): String? = runCatching { if (file.isFile) file.readText(Charsets.UTF_8) else null }.getOrNull()

    private fun atomicWrite(file: File, bytes: ByteArray) {
        file.parentFile?.mkdirs()
        val temp = File(file.parentFile, "${file.name}.tmp")
        temp.writeBytes(bytes)
        if (!temp.renameTo(file)) {
            temp.delete()
            throw IOException("功能包缓存写入失败")
        }
    }

    private data class Downloaded(val bytes: ByteArray, val body: String)

    companion object {
        private const val BUNDLED_ASSET_ROOT = "edu_ai_dock_campus"
        const val DEFAULT_CATALOGUE_URL = "https://raw.githubusercontent.com/HaoZai000/edu-ai-dock/main/campus-packs/index.json"
        const val DEFAULT_MIRROR_URL = "https://gitee.com/com_haooz_account/edu-ai-dock/raw/main/campus-packs/index.json"
        val DEFAULT_CATALOGUE_URLS: List<String> = listOf(DEFAULT_MIRROR_URL, DEFAULT_CATALOGUE_URL)
        private const val CATALOGUE_FILE = "index.json"
        private const val SOURCE_FILE = "source.txt"
        private const val MAX_CATALOGUE_BYTES = 1L * 1024 * 1024
        private const val MAX_PACK_BYTES = 4L * 1024 * 1024
        private const val MAX_REDIRECTS = 3

        private fun defaultClient(): OkHttpClient = OkHttpClient.Builder()
            .proxy(Proxy.NO_PROXY)
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .writeTimeout(15, TimeUnit.SECONDS)
            .callTimeout(30, TimeUnit.SECONDS)
            .followRedirects(false)
            .followSslRedirects(false)
            .build()
    }
}

/** Endpoint selection is pure so fallback ordering and user-facing failures can be unit-tested. */
internal object CampusPackEndpointPolicy {
    fun endpoints(requested: List<String>): List<String> {
        require(requested.isNotEmpty()) { "至少需要一个功能包目录地址" }
        return requested.distinct()
    }

    fun ordered(endpoints: List<String>, preferred: String?): List<String> =
        if (preferred != null && preferred in endpoints) {
            listOf(preferred) + endpoints.filterNot { it == preferred }
        } else {
            endpoints
        }

    /**
     * Gitee's raw-file endpoint redirects its public files to its signed asset CDN.
     * Permit only that one HTTPS destination; every other origin stays same-host.
     */
    fun redirectAllowed(originHost: String, target: HttpUrl): Boolean {
        if (target.host.equals(originHost, ignoreCase = true)) return true
        return target.scheme == "https" && target.port == 443 &&
            originHost.equals("gitee.com", ignoreCase = true) &&
            target.host.equals("raw.giteeusercontent.com", ignoreCase = true)
    }

    fun cacheKey(endpoints: List<String>): String {
        val canonical = endpoints.firstOrNull { it == CampusPackRepository.DEFAULT_CATALOGUE_URL } ?: endpoints.first()
        return MessageDigest.getInstance("SHA-256")
            .digest(canonical.toByteArray(Charsets.UTF_8))
            .take(12)
            .joinToString("") { byte -> "%02x".format(byte) }
    }

    fun unavailable(resource: String, cause: Throwable?): IOException =
        IOException("在线功能包${resource}暂时不可用，请检查网络后重试", cause)

    /** Transport libraries often report bare English strings (for example "timeout"). */
    fun userMessage(cause: Throwable?, fallback: String): String {
        val message = cause?.message?.trim().orEmpty()
        return if (message.isNotEmpty() && message.any { it.code > 0x7f }) message else fallback
    }
}

/** URL policy is kept pure so security cases can be unit-tested without Android. */
object CampusPackUrlPolicy {
    fun validateStructural(raw: String): HttpUrl? {
        val url = raw.trim().toHttpUrlOrNull() ?: return null
        if (url.scheme != "https" || url.username.isNotEmpty() || url.password.isNotEmpty() || url.fragment != null) return null
        if (url.host.isBlank() || url.host.equals("localhost", true) || url.host.endsWith(".local", true)) return null
        val host = url.host
        if (host.contains(':')) {
            // A colon cannot occur in a DNS hostname; parse IPv6 literals locally
            // without performing DNS on the caller (Compose may construct this on UI).
            val address = runCatching {
                require('%' !in host) { "IPv6 zone identifiers are not allowed" }
                InetAddress.getByName(host)
            }.getOrNull() ?: return null
            if (address !is Inet6Address || !isPublicAddress(address)) return null
        } else if (host.all { it.isDigit() || it == '.' }) {
            // Reject abbreviated/octal/hex numeric host forms instead of letting
            // URL or resolver implementations reinterpret them as local addresses.
            val parts = host.split('.')
            if (parts.size != 4 || parts.any { it.isEmpty() || (it.length > 1 && it[0] == '0') }) return null
            val octets = parts.map { it.toIntOrNull()?.takeIf { value -> value in 0..255 } ?: return null }
            val address = InetAddress.getByAddress(ByteArray(4) { octets[it].toByte() })
            if (!isPublicAddress(address)) return null
        }
        return url
    }

    /** DNS is checked and pinned at connect time by CampusPackPublicDns. */
    fun validate(raw: String): HttpUrl? = validateStructural(raw)

    internal fun isPublicAddress(address: InetAddress): Boolean {
        val bytes = address.address
        if (address.isAnyLocalAddress || address.isLoopbackAddress || address.isLinkLocalAddress || address.isSiteLocalAddress || address.isMulticastAddress) return false
        if (bytes.size == 4) {
            val a = bytes[0].toInt() and 0xff
            val b = bytes[1].toInt() and 0xff
            val c = bytes[2].toInt() and 0xff
            return !(a == 0 || a == 10 || (a == 100 && b in 64..127) || (a == 127) ||
                (a == 169 && b == 254) || (a == 172 && b in 16..31) ||
                (a == 192 && (b == 0 || b == 2 || b == 168)) ||
                (a == 192 && b == 88 && c == 99) ||
                (a == 198 && b in 18..19) || (a == 198 && b == 51 && c == 100) ||
                (a == 203 && b == 0 && c == 113) || a >= 224)
        }
        if (address !is Inet6Address) return false
        val first = bytes.firstOrNull()?.toInt()?.and(0xff) ?: return false
        // Public IPv6 global-unicast space is 2000::/3. Exclude documentation,
        // transition and benchmarking ranges whose addresses are not globally routed.
        if (first and 0xe0 != 0x20) return false
        val second = bytes.getOrNull(1)?.toInt()?.and(0xff) ?: return false
        val third = bytes.getOrNull(2)?.toInt()?.and(0xff) ?: return false
        val fourth = bytes.getOrNull(3)?.toInt()?.and(0xff) ?: return false
        val fifth = bytes.getOrNull(4)?.toInt()?.and(0xff) ?: return false
        val sixth = bytes.getOrNull(5)?.toInt()?.and(0xff) ?: return false
        val seventh = bytes.getOrNull(6)?.toInt()?.and(0xff) ?: return false
        val eighth = bytes.getOrNull(7)?.toInt()?.and(0xff) ?: return false
        if (first == 0x20 && second == 0x01 && third == 0x0d && fourth == 0xb8) return false // RFC 3849
        if (first == 0x20 && second == 0x01 && third == 0x00 && (fourth and 0x80) == 0) return false // IANA special-purpose 2001::/23
        if (first == 0x20 && second == 0x02) return false // 6to4
        if (first == 0x3f && second == 0xff) return false // documentation prefix
        // IPv4-mapped/compatible and unspecified forms are not valid public service origins.
        if ((first == 0x00 && bytes.drop(1).all { it.toInt() == 0 }) ||
            (first == 0x00 && bytes.take(10).all { it.toInt() == 0 } && bytes[10].toInt() == -1 && bytes[11].toInt() == -1)) return false
        // Keep variables read to validate a complete, well-sized IPv6 address in this branch.
        @Suppress("UNUSED_VARIABLE") val tail = listOf(second, third, fourth, fifth, sixth, seventh, eighth)
        return true
    }
}

/** Resolve once, reject mixed/private answer sets, and return these exact addresses
 * to OkHttp for the connection so a second DNS lookup cannot rebind the destination. */
internal object CampusPackPublicDns : Dns {
    override fun lookup(hostname: String): List<InetAddress> {
        val addresses = try {
            Dns.SYSTEM.lookup(hostname)
        } catch (error: UnknownHostException) {
            throw error
        } catch (error: Exception) {
            throw UnknownHostException("教务主机 DNS 解析失败").apply { initCause(error) }
        }
        if (addresses.isEmpty() || addresses.any { !CampusPackUrlPolicy.isPublicAddress(it) }) {
            throw UnknownHostException("教务主机解析到非公网地址，已阻止连接")
        }
        return addresses
    }
}

private fun String.toHttpUrlOrNull(): HttpUrl? = runCatching { toHttpUrl() }.getOrNull()
