package com.yunshu.time.edu

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Call
import okhttp3.Callback
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.io.IOException
import java.security.KeyStore
import java.util.concurrent.TimeUnit
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** User-owned OpenAI-compatible endpoint. The secret is never returned to the UI after saving. */
data class EduAiEndpointConfig(
    val baseUrl: String,
    val model: String,
    val apiKey: String,
    val keyConfigured: Boolean = apiKey.isNotBlank()
) {
    fun validated(): EduAiEndpointConfig {
        val endpoint = parseBaseUrl(baseUrl)
        require(model.isNotBlank() && model.length <= 200) { "请输入有效的模型名称" }
        require(apiKey.isNotBlank() && apiKey.length <= 4096 && apiKey.trim().all { it.code in 33..126 }) { "请输入有效的 API Key" }
        return copy(baseUrl = endpoint.toString().trimEnd('/'), model = model.trim(), apiKey = apiKey.trim())
    }

    override fun toString() = "EduAiEndpointConfig(baseUrl=$baseUrl, model=$model, apiKey=[REDACTED])"

    companion object {
        fun parseBaseUrl(value: String): HttpUrl {
            val url = value.trim().toHttpUrlOrNull() ?: error("请输入有效的 HTTPS API 地址")
            require(url.isHttps) { "AI 服务地址必须使用 HTTPS" }
            require(url.username.isEmpty() && url.password.isEmpty() && url.query == null && url.fragment == null) {
                "API 地址不能包含账号密码、查询参数或片段"
            }
            require(url.host.isNotBlank()) { "AI 服务地址缺少主机名" }
            return url
        }

        fun completionUrl(base: String): HttpUrl {
            val parsed = parseBaseUrl(base)
            if (parsed.encodedPath.trimEnd('/').endsWith("/chat/completions")) return parsed
            return parsed.newBuilder().addPathSegments("chat/completions").build()
        }
    }
}

data class EduAiEndpointMetadata(val baseUrl: String, val model: String, val keyConfigured: Boolean)

/** AES-GCM encrypted preferences; the AES key is generated and held by Android Keystore. */
@Singleton
class EduAiEndpointStore @Inject constructor(@ApplicationContext context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("edu_ai_endpoint_secure", Context.MODE_PRIVATE)

    @Synchronized
    fun load(): EduAiEndpointConfig? {
        val encoded = prefs.getString(KEY_VALUE, null) ?: return null
        val packed = Base64.decode(encoded, Base64.NO_WRAP)
        require(packed.size > IV_LENGTH) { "本机 AI 配置无法解密，请重新设置" }
        val iv = packed.copyOfRange(0, IV_LENGTH)
        val ciphertext = packed.copyOfRange(IV_LENGTH, packed.size)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, getOrCreateKey(), GCMParameterSpec(128, iv))
        val json = Json.parseToJsonElement(cipher.doFinal(ciphertext).decodeToString()).jsonObject
        return EduAiEndpointConfig(
            baseUrl = json.getValue("baseUrl").jsonPrimitive.content,
            model = json.getValue("model").jsonPrimitive.content,
            apiKey = json.getValue("apiKey").jsonPrimitive.content
        )
    }

    @Synchronized
    fun loadMetadata(): EduAiEndpointMetadata? = load()?.let { EduAiEndpointMetadata(it.baseUrl, it.model, true) }

    @Synchronized
    fun save(config: EduAiEndpointConfig) {
        val valid = config.validated()
        val plain = buildJsonObject {
            put("baseUrl", valid.baseUrl)
            put("model", valid.model)
            put("apiKey", valid.apiKey)
        }.toString().toByteArray(Charsets.UTF_8)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey())
        val packed = cipher.iv + cipher.doFinal(plain)
        check(prefs.edit().putString(KEY_VALUE, Base64.encodeToString(packed, Base64.NO_WRAP)).commit()) {
            "无法保存本机 AI 配置"
        }
    }

    @Synchronized
    fun clear() {
        check(prefs.edit().remove(KEY_VALUE).commit()) { "清除本机 AI 配置失败，请重试" }
    }

    private fun getOrCreateKey(): SecretKey {
        val store = KeyStore.getInstance(ANDROID_KEY_STORE).apply { load(null) }
        (store.getKey(KEY_ALIAS, null) as? SecretKey)?.let { return it }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEY_STORE)
        generator.init(
            KeyGenParameterSpec.Builder(KEY_ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setRandomizedEncryptionRequired(true)
                .build()
        )
        return generator.generateKey()
    }

    private companion object {
        const val KEY_VALUE = "encrypted_config"
        const val KEY_ALIAS = "breezetimetable.edu.ai.endpoint.v1"
        const val ANDROID_KEY_STORE = "AndroidKeyStore"
        const val IV_LENGTH = 12
    }
}

/** Direct HTTPS client. It has no Breeze API base URL or app-auth interceptor. */
@Singleton
class EduAiEndpointClient @Inject constructor() {
    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(120, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .callTimeout(150, TimeUnit.SECONDS)
        .followRedirects(false)
        .followSslRedirects(false)
        .retryOnConnectionFailure(false)
        .build()

    suspend fun parse(config: EduAiEndpointConfig, timetableHtml: String, maxWeek: Int, sectionCount: Int): String {
        val validated = config.validated()
        require(timetableHtml.isNotBlank()) { "课表内容为空，请打开当前学期课表后重试" }
        require(timetableHtml.toByteArray(Charsets.UTF_8).size <= MAX_INPUT_BYTES) {
            "课表内容超过 256 KiB 上限，请仅打开当前学期课表后重试"
        }
        require(maxWeek in 1..52 && sectionCount in 1..24) { "本机课表周数或节次设置无效" }
        val endpoint = EduAiEndpointConfig.completionUrl(validated.baseUrl)
        val messages = buildJsonArray {
            add(buildJsonObject {
                put("role", "system")
                put("content", "将提供的教务课表 HTML 转换为 JSON。只返回 JSON，不要 Markdown。结构为 {\"courses\":[{\"courseName\":string,\"teacher\":string,\"location\":string,\"dayIndex\":0-6,\"sections\":{\"start\":1,\"end\":1},\"weeks\":[{\"start\":1,\"end\":1}]}],\"notices\":[]}。只提取页面明确给出的课程、星期、节次和周次；不确定或缺失的课程信息不要猜测，出现无法无损表达的课程时返回错误说明，不要省略后伪装完整。")
            })
            add(buildJsonObject {
                put("role", "user")
                put("content", "本地课表最多第 $maxWeek 周，共 $sectionCount 节。以下是当前页面内容，请解析：\n$timetableHtml")
            })
        }
        val payload = buildJsonObject {
            put("model", validated.model)
            put("temperature", 0)
            put("messages", messages)
        }.toString().toRequestBody(JSON_MEDIA_TYPE)
        val request = Request.Builder()
            .url(endpoint)
            .header("Authorization", "Bearer ${validated.apiKey}")
            .header("Accept", "application/json")
            .post(payload)
            .build()
        return suspendCancellableCoroutine { continuation ->
            val call = client.newCall(request)
            continuation.invokeOnCancellation { call.cancel() }
            call.enqueue(object : Callback {
                override fun onFailure(call: Call, e: IOException) {
                    if (continuation.isActive) continuation.resumeWithException(
                        IllegalStateException("无法连接用户配置的 AI 服务，请检查网络、地址及服务状态")
                    )
                }

                override fun onResponse(call: Call, response: Response) {
                    val outcome = runCatching {
                        response.use { result ->
                            check(result.isSuccessful) { "用户配置的 AI 服务请求失败（HTTP ${result.code}），请检查地址、模型和 API Key" }
                            val body = result.body ?: error("AI 服务未返回有效解析结果")
                            check(body.contentLength() <= MAX_OUTPUT_BYTES) { "AI 服务响应超过 2 MiB 上限，本批未导入" }
                            val source = body.source()
                            source.request(MAX_OUTPUT_BYTES + 1)
                            check(source.buffer.size <= MAX_OUTPUT_BYTES) { "AI 服务响应超过 2 MiB 上限，本批未导入" }
                            decodeCompletion(source.readUtf8())
                        }
                    }
                    if (continuation.isActive) outcome.fold(continuation::resume, continuation::resumeWithException)
                }
            })
        }
    }

    companion object {
        /** Only protocol JSON is returned; upstream error bodies/content are never shown verbatim. */
        internal fun decodeCompletion(responseText: String): String = try {
            val root = Json.parseToJsonElement(responseText).jsonObject
            val choice = root["choices"]?.jsonArray?.firstOrNull()?.jsonObject
                ?: error("AI 服务响应缺少 choices")
            check(choice["finish_reason"]?.jsonPrimitive?.contentOrNull != "length") { "AI 输出被截断，本批未导入" }
            val messageContent = choice["message"]?.jsonObject?.get("content")?.jsonPrimitive?.contentOrNull
                ?: error("AI 服务响应缺少 message.content")
            val extracted = messageContent.trim().removePrefix("```json").removePrefix("```")
                .removeSuffix("```").trim()
            val parsed = Json.parseToJsonElement(extracted)
            require(parsed is JsonArray || parsed is JsonObject) { "AI 返回的课程数据不是 JSON 对象或数组" }
            parsed.toString()
        } catch (error: IllegalStateException) {
            throw IllegalStateException("AI 返回的课程协议无效或不完整，本批未导入，请更换模型或重新解析")
        } catch (error: IllegalArgumentException) {
            throw IllegalStateException("AI 返回的课程协议无效或不完整，本批未导入，请更换模型或重新解析")
        }

        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
        private const val MAX_INPUT_BYTES = 256 * 1024
        private const val MAX_OUTPUT_BYTES = 2L * 1024 * 1024
    }
}
