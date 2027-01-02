package com.yunshu.time.data.remote

import android.content.Context
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import kotlinx.serialization.json.Json
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.logging.HttpLoggingInterceptor
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory
import java.util.concurrent.TimeUnit
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton

class SessionExpiredException : IOException("登录已失效，请重新登录")

/** Only public configuration and anonymous statistics may reach the product API. */
class AuthInterceptor @Inject constructor() : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val original = chain.request()
        if (!AppApiRoutePolicy.isAllowed(original.method, original.url, AppEnvironment.API_BASE.toHttpUrl())) {
            throw IOException("此业务已改为仅在本机处理，晚风服务器不再接收该请求")
        }
        // Build a fresh public GET, rather than forwarding stale tokens, cookies,
        // device identifiers or headers retained by a legacy call site.
        val request = Request.Builder().url(original.url).get().header("Accept", "application/json").build()
        return chain.withConnectTimeout(10, TimeUnit.SECONDS)
            .withReadTimeout(15, TimeUnit.SECONDS).proceed(request)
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
            .followRedirects(false)
            .followSslRedirects(false)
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
