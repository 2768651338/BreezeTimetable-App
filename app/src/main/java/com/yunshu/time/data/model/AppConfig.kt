package com.yunshu.time.data.model

import com.yunshu.time.data.remote.AppEnvironment
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

data class AppLink(val name: String, val url: String)

data class AppRelease(val version: String, val versionCode: Int, val notes: String, val downloadUrl: String?)

private const val APP_NAME = "晚风课表"
private const val LEGACY_APP_NAME = "云枢课表"
private fun canonicalBrand(value: String): String = value.replace(LEGACY_APP_NAME, APP_NAME)

/** 兼容历史缓存的登录集成字段；本地化版本不会从服务端启用这些能力。 */
data class AppIntegrations(
    /** 历史字段，仅为本地 UI/序列化兼容保留。 */
    val managed: Boolean = false,
    val sms: Boolean = false,
    val smsResendSeconds: Int = 60,
    val smsCodeLength: Int = 6,
    val uniVerify: Boolean = false,
    val campus: Boolean = false,
    val mail: Boolean = false,
    val mailResendSeconds: Int = 60,
    val mailCodeLength: Int = 6
)

/** 应用展示信息与发布版本；安装版本仍以当前包的 BuildConfig 为准。 */
data class AppConfig(
    val name: String = APP_NAME,
    val description: String = "${name}帮助你在本机管理课程与考试，并提供课前提醒、桌面小组件和课程时钟。",
    val website: String = AppEnvironment.WEBSITE,
    val logo: String = "",
    val mail: String = "",
    val links: List<AppLink> = emptyList(),
    val partners: List<AppLink> = emptyList(),
    val notices: List<String> = emptyList(),
    val release: AppRelease? = null,
    val integrations: AppIntegrations = AppIntegrations()
) {
    // 服务端名称可展示，但不能作为未经约束的文件路径。
    val albumName: String get() = name.replace(Regex("[\\\\/:*?\"<>|\\p{Cntrl}]"), "_")
        .trim('.', ' ').take(80).ifBlank { APP_NAME }

    companion object {
        fun httpUrl(value: String?): String? = value?.trim()?.toHttpUrlOrNull()
            ?.takeIf { it.username.isEmpty() && it.password.isEmpty() }?.toString()

        fun fromRemote(data: JsonObject): AppConfig {
            fun text(key: String): String? = (data[key] as? JsonPrimitive)
                ?.takeIf { it.isString }?.contentOrNull?.trim()?.takeIf { it.isNotBlank() }
            val name = canonicalBrand(checkNotNull(text("name")?.takeIf { it.length <= 200 && it.none(Char::isISOControl) }))
            val defaults = AppConfig(name = name)
            fun shown(key: String) = (data[key] as? JsonPrimitive)?.contentOrNull in listOf("1", "true")
            // Keep only public legal notices and update metadata. Server-controlled
            // logos, links, partners and integration switches must never trigger
            // arbitrary host requests or resurrect retired features.
            val notices = listOf("aboutRecordNumber", "aboutPoliceRecordNumber", "aboutAlgorithmRecordNumber", "aboutCopyright")
                .mapNotNull { key -> text(key)?.takeIf { shown("${key}Show") } }
            val releaseCode = (data["versionCode"] as? JsonPrimitive)?.intOrNull?.takeIf { it > 0 }
            val releaseVersion = text("version")?.takeIf { it.length <= 128 && it.none(Char::isISOControl) }
            val release = if (releaseCode != null && releaseVersion != null) AppRelease(
                version = releaseVersion,
                versionCode = releaseCode,
                notes = text("versionIntro").orEmpty().take(20_000),
                downloadUrl = httpUrl(text("androidUrl"))?.takeIf { it.startsWith("https://") }
            ) else null
            return AppConfig(
                name = name,
                description = canonicalBrand(text("description")?.takeIf { it.length <= 20_000 } ?: defaults.description),
                website = defaults.website,
                logo = defaults.logo,
                mail = defaults.mail,
                links = emptyList(),
                partners = emptyList(),
                notices = notices,
                release = release,
                integrations = AppIntegrations()
            )
        }
    }
}
