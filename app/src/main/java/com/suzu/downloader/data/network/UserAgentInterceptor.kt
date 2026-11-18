package com.suzu.downloader.data.network

import okhttp3.Interceptor
import okhttp3.Response
import kotlin.random.Random

/**
 * Interceptor untuk merotasi User-Agent secara realistis (Desktop & Mobile)
 * guna meminimalisir kemungkinan deteksi bot oleh platform media sosial.
 */
class UserAgentInterceptor(
    private val randomUserAgent: Boolean = true,
) : Interceptor {

    companion object {
        val USER_AGENTS = listOf(
            // Android Chrome
            "Mozilla/5.0 (Linux; Android 14; Pixel 8 Pro Build/UD1A.231105.004) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.6367.113 Mobile Safari/537.36",
            // Samsung Internet
            "Mozilla/5.0 (Linux; Android 14; SAMSUNG SM-S928B) AppleWebKit/537.36 (KHTML, like Gecko) SamsungBrowser/24.0 Chrome/117.0.5938.140 Mobile Safari/537.36",
            // Desktop Chrome (Windows)
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Safari/537.36",
            // Desktop Chrome (macOS)
            "Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Safari/537.36",
            // Desktop Firefox
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64; rv:125.0) Gecko/20100101 Firefox/125.0",
            // iOS Safari
            "Mozilla/5.0 (iPhone; CPU iPhone OS 17_4_1 like Mac OS X) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/17.4.1 Mobile/15E148 Safari/604.1",
        )

        const val DEFAULT_USER_AGENT = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Safari/537.36"
    }

    override fun intercept(chain: Interceptor.Chain): Response {
        val originalRequest = chain.request()

        // Jika header User-Agent sudah diisi secara spesifik oleh caller, pertahankan
        if (originalRequest.header("User-Agent") != null) {
            return chain.proceed(originalRequest)
        }

        val chosenUserAgent = if (randomUserAgent) {
            USER_AGENTS[Random.nextInt(USER_AGENTS.size)]
        } else {
            DEFAULT_USER_AGENT
        }

        val newRequest = originalRequest.newBuilder()
            .header("User-Agent", chosenUserAgent)
            .build()

        return chain.proceed(newRequest)
    }
}
