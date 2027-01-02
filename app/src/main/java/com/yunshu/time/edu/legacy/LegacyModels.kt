package com.yunshu.time.edu.legacy

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.Transient
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.intOrNull
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

internal const val LEGACY_INDEX_LIMIT = 4 * 1024 * 1024
internal const val LEGACY_SCRIPT_LIMIT = 1024 * 1024
internal const val LEGACY_GENERAL_TOOL_ENTRY_MESSAGE =
    "该通用工具没有固定教务入口，当前版本不能直接打开；请先进入本校教务网页，再在校内入口使用。"

internal open class LegacyFormatException(message: String) : IllegalArgumentException(message)

/** Explicit, expected compatibility gap; not a malformed-JSON parse failure. */
internal class LegacyUnsupportedException(message: String) : LegacyFormatException(message)

@Serializable
internal data class LegacySchoolIndex(
    @SerialName("protocol_version") val protocolVersion: Int,
    @SerialName("version_id") val versionId: String,
    val schools: List<LegacySchool>,
)

@Serializable
internal data class LegacySchool(
    val id: String,
    val name: String,
    val initial: String = "",
    val adapters: List<LegacyAdapter> = emptyList(),
)

@Serializable
internal data class LegacyAdapter(
    @SerialName("adapter_id") val adapterId: String,
    @SerialName("adapter_name") val adapterName: String,
    @SerialName("import_url") val importUrl: String,
    val category: Int,
    @SerialName("asset_js_path") val assetJsPath: String,
    val description: String = "",
    val maintainer: String = "",
    @SerialName("script_available") val scriptAvailable: Boolean = true,
    @Transient val source: LegacyAdapterSource = LegacyAdapterSource.AI_DOCK,
)

internal enum class LegacyAdapterSource { SHIGUANG, AI_DOCK }

/** A validated school + adapter pair. The catalogue model itself is never mutated. */
internal data class LegacySelection(val school: LegacySchool, val adapter: LegacyAdapter) {
    val key: String get() = "legacy-${adapter.source.name.lowercase()}-${school.id}-${adapter.adapterId}"
}

internal enum class LegacyCatalogueOrigin { NETWORK, CACHE, BUNDLED }

internal data class LegacyCatalogueSnapshot(
    val index: LegacySchoolIndex,
    val origin: LegacyCatalogueOrigin,
    val primaryVersion: String = index.versionId,
    val secondaryVersion: String? = null,
    val primaryAdapterCount: Int = index.schools.sumOf { it.adapters.size },
    val secondaryAdapterCount: Int = 0,
)

internal data class LegacyScript(
    val code: String,
    val fromCache: Boolean,
)

internal object LegacyProtocol {
    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = false
        explicitNulls = false
    }
    private val idPattern = Regex("^[A-Za-z0-9_-]{1,96}$")
    private val segmentPattern = Regex("^[A-Za-z0-9][A-Za-z0-9_.-]{0,127}$")

    /**
     * Strict parser for the public catalogue. Forward-incompatible protocols are
     * rejected rather than guessed; callers then keep their previous snapshot.
     */
    fun parseIndex(raw: String): LegacySchoolIndex {
        if (raw.isBlank() || raw.toByteArray(Charsets.UTF_8).size > LEGACY_INDEX_LIMIT) {
            throw LegacyFormatException("课表目录超出大小限制或为空")
        }
        val protocol = try {
            (Json.parseToJsonElement(raw.removePrefix("\uFEFF")) as? JsonObject)
                ?.get("protocol_version")?.let { (it as? kotlinx.serialization.json.JsonPrimitive)?.intOrNull }
        } catch (error: Exception) {
            null
        } ?: throw LegacyFormatException("课表目录格式无效")
        if (protocol != 1 && protocol != 2) {
            throw LegacyFormatException("课表目录协议版本不受支持（$protocol）")
        }
        val decoded = try {
            json.decodeFromString(LegacySchoolIndex.serializer(), raw.removePrefix("\uFEFF"))
        } catch (error: Exception) {
            throw LegacyFormatException("课表目录格式无效")
        }
        if (decoded.protocolVersion != protocol) throw LegacyFormatException("课表目录协议版本不一致")
        if (decoded.versionId.isBlank() || decoded.versionId.length > 128) {
            throw LegacyFormatException("课表目录版本标识无效")
        }
        if (decoded.schools.isEmpty() || decoded.schools.size > 500) {
            throw LegacyFormatException("课表目录学校数量无效")
        }
        val schoolIds = mutableSetOf<String>()
        val adapterIds = mutableSetOf<String>()
        val schools = decoded.schools.map { school ->
            val id = school.id.trim()
            if (!idPattern.matches(id) || !schoolIds.add(id)) {
                throw LegacyFormatException("课表目录包含无效或重复的学校 ID")
            }
            val name = school.name.trim()
            if (name.isEmpty() || name.length > 80) throw LegacyFormatException("课表目录中的学校名称无效")
            if (school.initial.length > 4) throw LegacyFormatException("课表目录中的学校分组无效")
            if (school.adapters.isEmpty() || school.adapters.size > 50) {
                throw LegacyFormatException("课表目录中的学校适配数量无效")
            }
            val adapters = school.adapters.map { adapter ->
                val adapterId = adapter.adapterId.trim()
                val adapterName = adapter.adapterName.trim()
                if (!idPattern.matches(adapterId) || !adapterIds.add(adapterId)) {
                    throw LegacyFormatException("课表目录包含无效或重复的适配器 ID")
                }
                if (adapterName.isEmpty() || adapterName.length > 100) {
                    throw LegacyFormatException("课表目录中的适配器名称无效")
                }
                if (adapter.category !in 1..3) throw LegacyFormatException("课表目录包含不支持的适配器分类")
                if (!isSafeAssetPath(adapter.assetJsPath)) throw LegacyFormatException("课表目录包含不安全的脚本路径")
                if (!adapter.scriptAvailable && protocol == 1) {
                    throw LegacyFormatException("旧版课表目录不支持脚本可用性标记")
                }
                val importUrl = if (adapter.importUrl.isBlank()) {
                    // Only the six protocol-2 general-purpose tools may omit a
                    // fixed school entry. They still cannot be opened directly:
                    // repository.fetchScript and the UI both reject blank URLs.
                    if (protocol == 2 && adapter.category == 1) "" else {
                        throw LegacyFormatException("适配器提供的教务地址无效")
                    }
                } else {
                    validateSchoolUrl(adapter.importUrl).toString()
                }
                adapter.copy(
                    adapterId = adapterId,
                    adapterName = adapterName,
                    importUrl = importUrl,
                    description = adapter.description.trim().takeIf { it.length <= 1000 }
                        ?: throw LegacyFormatException("课表目录中的适配器说明无效"),
                    maintainer = adapter.maintainer.trim().takeIf { it.length <= 120 }
                        ?: throw LegacyFormatException("课表目录中的维护者信息无效"),
                    source = if (protocol == 2) LegacyAdapterSource.SHIGUANG else LegacyAdapterSource.AI_DOCK,
                )
            }
            school.copy(id = id, name = name, initial = school.initial, adapters = adapters)
        }
        return decoded.copy(versionId = decoded.versionId.trim(), schools = schools)
    }

    /**
     * Merges the pinned primary catalogue with the secondary AI catalogue.
     * A secondary school joins a primary school with the same ID or exact
     * name; primary order and fields are retained. Adapter IDs are unique
     * across both catalogues, so primary adapters always win and secondary
     * duplicates are skipped. The result uses protocol 2 in memory and is
     * never serialized.
     */
    fun merge(primary: LegacySchoolIndex, secondary: LegacySchoolIndex?): LegacySchoolIndex {
        if (secondary == null) return primary
        val merged = linkedMapOf<String, LegacySchool>()
        val byName = hashMapOf<String, LegacySchool>()
        primary.schools.forEach { school ->
            merged[school.id] = school
            byName.putIfAbsent(school.name, school)
        }
        val adapterIds = primary.schools.flatMap { it.adapters }.mapTo(mutableSetOf()) { it.adapterId }
        secondary.schools.forEach { incoming ->
            val extras = incoming.adapters.filter { adapterIds.add(it.adapterId) }
            if (extras.isEmpty()) return@forEach
            val matched = merged[incoming.id] ?: byName[incoming.name]
            if (matched == null) {
                val admitted = incoming.copy(adapters = extras)
                merged[admitted.id] = admitted
                byName.putIfAbsent(admitted.name, admitted)
            } else {
                val target = merged.getValue(matched.id)
                merged[target.id] = target.copy(adapters = target.adapters + extras)
            }
        }
        return LegacySchoolIndex(protocolVersion = 2, versionId = "${primary.versionId}+${secondary.versionId}", schools = merged.values.toList())
    }

    /** Only an ordinary http(s) school URL with no embedded credentials is accepted. */
    fun validateSchoolUrl(value: String): HttpUrl {
        val raw = value.trim()
        if (raw.isEmpty() || raw.length > 2048 || raw.any { it.isWhitespace() || it.isISOControl() }) {
            throw LegacyFormatException("适配器提供的教务地址无效")
        }
        val url = raw.toHttpUrlOrNull() ?: throw LegacyFormatException("适配器提供的教务地址无效")
        if ((!url.isHttps && url.scheme != "http") || url.username.isNotEmpty() || url.password.isNotEmpty()) {
            throw LegacyFormatException("适配器提供的教务地址协议或凭据不安全")
        }
        return url
    }

    /**
     * Asset paths are unescaped, fragment-free script paths under resources/
     * with a .js suffix and no traversal segment. Query strings and
     * percent-encoding are rejected so the URL we validate is the exact path
     * we request.
     */
    fun isSafeAssetPath(path: String): Boolean {
        if (path.length !in "resources/x/a.js".length..512 || path != path.trim()) return false
        if (!path.startsWith("resources/") || !path.endsWith(".js")) return false
        val parts = path.removePrefix("resources/").split('/')
        return parts.size in 2..8 && parts.all { it != "." && it != ".." && segmentPattern.matches(it) }
    }
}

/**
 * Hard-coded upstream write boundary for executable resources. Import URLs are
 * deliberately not restricted to these hosts (school systems are diverse), but
 * catalogue and JavaScript are only fetched from the official repository/mirror.
 */
internal object LegacySourcePolicy {
    const val GITHUB_BASE = "https://raw.githubusercontent.com/HaoZai000/edu-ai-dock/main/"
    const val GITEE_BASE = "https://gitee.com/com_haooz_account/edu-ai-dock/raw/main/"
    private val githubBase = GITHUB_BASE.toHttpUrl()
    private val giteeBase = GITEE_BASE.toHttpUrl()
    val indexUrls: List<HttpUrl> = listOf(
        githubBase.resolve("index/school_index.json")!!,
        giteeBase.resolve("index/school_index.json")!!,
    )

    fun scriptUrls(assetPath: String): List<HttpUrl> {
        require(LegacyProtocol.isSafeAssetPath(assetPath)) { "unsafe legacy script path" }
        return listOfNotNull(githubBase.resolve(assetPath), giteeBase.resolve(assetPath)).filter(::isAllowedScriptUrl)
    }

    fun isAllowedIndexUrl(url: HttpUrl): Boolean =
        url.isHttps && url.username.isEmpty() && url.password.isEmpty() && url.query == null && url.fragment == null &&
            (url.host == githubBase.host || url.host == giteeBase.host) && indexUrls.any { it == url }

    fun isAllowedScriptUrl(url: HttpUrl): Boolean {
        if (!url.isHttps || url.port != 443 || url.username.isNotEmpty() || url.password.isNotEmpty()) return false
        if (url.query != null || url.fragment != null) return false
        val base = when (url.host) {
            githubBase.host -> githubBase
            giteeBase.host -> giteeBase
            else -> return false
        }
        if (!url.encodedPath.startsWith(base.encodedPath + "resources/") || !url.encodedPath.endsWith(".js")) return false
        return url.pathSegments.none { it == "." || it == ".." }
    }
}
