package com.yunshu.time.data.model

import com.yunshu.time.data.remote.AppEnvironment
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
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

/** 第三方能力的运行时开关：由后台「集成配置」下发，缺省一律视为关闭，避免暴露未配置的入口。 */
data class AppIntegrations(
    /** 服务端是否下发了 integrations：false 表示老服务端，客户端沿用编译期能力位。 */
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
    val description: String = "${name}帮助你管理课程与考试，支持教务导入、课表分享、云端备份与恢复，并提供课前提醒、桌面小组件和课程时钟。",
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

        fun fromRemote(data: JsonObject, json: Json): AppConfig {
            fun text(key: String): String? = (data[key] as? JsonPrimitive)
                ?.takeIf { it.isString }?.contentOrNull?.trim()?.takeIf { it.isNotBlank() }
            val name = canonicalBrand(checkNotNull(text("name")?.takeIf { it.length <= 200 && it.none(Char::isISOControl) }))
            val defaults = AppConfig(name = name)
            fun shown(key: String) = (data[key] as? JsonPrimitive)?.contentOrNull in listOf("1", "true")
            val website = httpUrl(text("website"))
                ?: httpUrl(text("aboutYunshuWebsite"))?.takeIf { shown("aboutYunshuWebsiteShow") }
                ?: defaults.website
            fun nested(key: String): JsonElement? = when (val value = data[key]) {
                is JsonPrimitive -> value.takeIf { it.isString }?.contentOrNull?.let {
                    runCatching { json.parseToJsonElement(it) }.getOrNull()
                }
                else -> value
            }
            fun JsonObject.text(key: String): String? = (get(key) as? JsonPrimitive)
                ?.takeIf { it.isString }?.contentOrNull?.trim()?.takeIf { it.isNotBlank() }
            val links = buildList {
                if (shown("aboutYunshuWebsiteShow")) httpUrl(text("aboutYunshuWebsite"))?.let { add(AppLink("云枢官网", it)) }
                if (shown("aboutSchoolWebsiteShow")) httpUrl(text("aboutSchoolWebsite"))?.let { add(AppLink("学校官网", it)) }
                val labels = mapOf("bilibili" to "哔哩哔哩", "douyin" to "抖音", "weibo" to "微博", "qq" to "QQ群")
                (nested("aboutSocialLinks") as? JsonObject)?.entries?.take(20)?.forEach { (key, value) ->
                    val item = value as? JsonObject ?: return@forEach
                    if ((item["show"] as? JsonPrimitive)?.contentOrNull in listOf("1", "true")) {
                        httpUrl(item.text("url"))?.let { add(AppLink(labels[key] ?: key, it)) }
                    }
                }
            }
            val partners = (nested("aboutPartners") as? JsonArray).orEmpty().take(30).mapNotNull { value ->
                val item = value as? JsonObject ?: return@mapNotNull null
                val name = item.text("name") ?: return@mapNotNull null
                AppLink(name, httpUrl(item.text("url")).orEmpty())
            }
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
            // integrations 是后台「集成配置」的能力位；老服务端不返回该字段时全部按关闭处理。
            val integrations = (nested("integrations") as? JsonObject)?.let { raw ->
                fun section(key: String): JsonObject? = raw[key] as? JsonObject
                fun on(key: String): Boolean {
                    val value = raw[key] as? JsonObject ?: return false
                    return (value["enabled"] as? JsonPrimitive)?.contentOrNull in listOf("1", "true")
                }
                fun int(key: String, field: String, fallback: Int, min: Int, max: Int): Int {
                    val value = (section(key)?.get(field) as? JsonPrimitive)?.intOrNull ?: return fallback
                    return value.coerceIn(min, max)
                }
                AppIntegrations(
                    managed = true,
                    sms = on("sms"),
                    smsResendSeconds = int("sms", "resendSeconds", 60, 10, 600),
                    smsCodeLength = int("sms", "codeLength", 6, 4, 8),
                    uniVerify = on("uniVerify"),
                    campus = on("campus"),
                    mail = on("mail"),
                    mailResendSeconds = int("mail", "resendSeconds", 60, 10, 600),
                    mailCodeLength = int("mail", "codeLength", 6, 4, 8)
                )
            } ?: AppIntegrations()
            return AppConfig(
                name = name,
                description = canonicalBrand(text("description")?.takeIf { it.length <= 20_000 } ?: defaults.description),
                website = website,
                logo = httpUrl(text("logo")).orEmpty(),
                mail = text("mail")?.takeIf { android.util.Patterns.EMAIL_ADDRESS.matcher(it).matches() }.orEmpty(),
                links = links.distinctBy { it.url }.filterNot { it.url == website },
                partners = partners, notices = notices, release = release, integrations = integrations
            )
        }
    }
}
