package com.suzu.downloader.data.network

import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit

/**
 * Provider penyedia instance OkHttpClient tersentralisasi dengan konfigurasi interceptor,
 * timeout dinamis (15-30 detik), dan penanganan sesi cookies.
 */
object NetworkClientProvider {

    val cookieJar = InMemoryCookieJar()

    val defaultClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .writeTimeout(30, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .cookieJar(cookieJar)
            .addInterceptor(UserAgentInterceptor())
            .addInterceptor(RetryInterceptor())
            .build()
    }

    /**
     * Client khusus untuk download engine streaming / segmented range requests
     * yang tidak menggunakan RetryInterceptor global (karena retry dikendalikan coroutine engine).
     */
    val downloadClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(60, TimeUnit.SECONDS)
            .writeTimeout(60, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .cookieJar(cookieJar)
            .addInterceptor(UserAgentInterceptor())
            .build()
    }
}
