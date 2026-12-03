package com.yunshu.time.data.remote

import android.content.Context
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.coroutines.runBlocking
import okhttp3.Interceptor
import okhttp3.FormBody
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Response
import okhttp3.logging.HttpLoggingInterceptor
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory
import java.util.concurrent.TimeUnit
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton

class SessionExpiredException : IOException("登录已失效，请重新登录")

/** 请求头注入 token（与参考实现 request.js 双头一致），按服务端契约处理会话失效。 */
class AuthInterceptor @Inject constructor(
    private val authStore: AuthStore,
    private val json: Json
) : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        // 公开应用配置不携带用户凭据，也不能使当前登录态失效。
        if (chain.request().url.encodedPath == "/system/app") {
            return chain.withConnectTimeout(10, TimeUnit.SECONDS)
                .withReadTimeout(15, TimeUnit.SECONDS).proceed(chain.request())
        }
        val session = chain.request().tag(AuthState::class.java)
            ?: runBlocking { authStore.snapshot() }
        val submittedForm = chain.request().body as? FormBody
        val submittedToken = submittedForm?.let { form ->
            (0 until form.size).firstOrNull { form.name(it) == "token" }?.let { form.value(it) }
        }
        val token = submittedToken ?: session.token
        val builder = chain.request().newBuilder()
        if (token.isNotBlank()) {
            builder.header("token", token)
            builder.header("Authorization", "Bearer $token")
        }
        val request = builder.build()
        val form = request.body as? FormBody
        val path = request.url.encodedPath
        val timetableAi = (path == "/gpt/aiSuggest" && form != null &&
            (0 until form.size).any { form.name(it) == "scene" && form.value(it) == "timetable" }) ||
            path == "/timetable/parseEduAi"
        // 课表 AI 需要生成整份课程 JSON（含自纠重试与分片），不能沿用普通接口的 30 秒读取上限。
        val requestChain = if (timetableAi) chain.withReadTimeout(150, TimeUnit.SECONDS) else chain
        val response = requestChain.proceed(request)
        if (token.isNotBlank() && request.url.encodedPath != "/typechoUsers/userLogin") {
            // 服务端鉴权错误可能使用 HTTP 200 + code:401；权限/封禁错误不能当成登录失效。
            val body = if (response.body?.contentType()?.subtype?.contains("json", ignoreCase = true) == true) {
                runCatching { json.parseToJsonElement(response.peekBody(64 * 1024).string()) as? JsonObject }.getOrNull()
            } else null
            val message = ApiEnvelope.msg(body)
            // 教务、伙伴等业务也可能提示“未登录”，仅匹配云枢明确的失效消息。
            val expiredMessage = listOf(
                "用户未登录或Token验证失败", "登录状态已失效，请重新登录",
                "登录已过期，请重新登录", "登录已失效，请重新登录"
            ).any { message.equals(it, ignoreCase = true) }
            val accessDenied = listOf("权限", "封禁", "禁止", "校验接口异常").any { message.contains(it) }
            // 退出必须由服务端明确确认；网关等返回的普通 HTTP 401 不能当作退出成功。
            val signingOut = request.url.encodedPath == "/typechoUsers/signOut"
            val expired = (ApiEnvelope.code(body) in listOf(0, 401) && expiredMessage) ||
                (response.code == 401 && !accessDenied && !signingOut)
            if (expired) {
                response.close()
                runBlocking { authStore.expireIfCurrent(token) }
                throw SessionExpiredException()
            }
        }
        return response
    }
}

@Module
@InstallIn(SingletonComponent::class)
object DataModule {

    @Provides
    @Singleton
    fun provideDatabase(@ApplicationContext context: Context): com.yunshu.time.data.db.AppDatabase =
        com.yunshu.time.data.db.AppDatabase.get(context)
}

@Module
@InstallIn(SingletonComponent::class)
object NetworkModule {

    @Provides
    @Singleton
    fun provideJson(): Json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        encodeDefaults = true
    }

    @Provides
    @Singleton
    fun provideOkHttp(authInterceptor: AuthInterceptor): OkHttpClient =
        OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .writeTimeout(30, TimeUnit.SECONDS)
            .addInterceptor(authInterceptor)
            .addInterceptor(HttpLoggingInterceptor().apply {
                level = if (com.yunshu.time.BuildConfig.DEBUG) {
                    HttpLoggingInterceptor.Level.BASIC
                } else {
                    HttpLoggingInterceptor.Level.NONE
                }
            })
            .build()

    @Provides
    @Singleton
    fun provideApi(client: OkHttpClient, json: Json): YunshuApi =
        Retrofit.Builder()
            .baseUrl(AppEnvironment.API_BASE)
            .client(client)
            .addConverterFactory(json.asConverterFactory("application/json".toMediaType()))
            .build()
            .create(YunshuApi::class.java)
}
