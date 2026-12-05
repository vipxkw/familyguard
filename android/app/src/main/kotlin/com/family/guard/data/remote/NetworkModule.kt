package com.family.guard.data.remote

import com.jakewharton.retrofit2.converter.kotlinx.serialization.asConverterFactory
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.logging.HttpLoggingInterceptor
import retrofit2.Retrofit
import java.util.concurrent.TimeUnit

object NetworkModule {

    val json: Json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        explicitNulls = false
        coerceInputValues = true
    }

    val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .writeTimeout(20, TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
            .addInterceptor(
                HttpLoggingInterceptor().apply { level = HttpLoggingInterceptor.Level.BASIC }
            )
            .addInterceptor { chain ->
                val response = chain.proceed(chain.request())
                // 家长令牌过期（30 天 / 服务端换 Secret）：清掉本地令牌，
                // ParentApp 监听到令牌消失会退回登录页，而不是让页面一直显示 HTTP 401
                if (response.code == 401 &&
                    chain.request().url.encodedPath.startsWith("/api/devices")
                ) {
                    runBlocking {
                        runCatching { com.family.guard.di.ServiceLocator.policyStore.clearParent() }
                    }
                }
                response
            }
            .build()
    }

    val api: GuardApi by lazy {
        Retrofit.Builder()
            .baseUrl("http://127.0.0.1/")
            .client(client)
            .addConverterFactory(json.asConverterFactory("application/json".toMediaType()))
            .build()
            .create(GuardApi::class.java)
    }
}
