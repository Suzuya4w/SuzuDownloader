package com.suzu.downloader.data.network

import okhttp3.Interceptor
import okhttp3.Response
import java.io.IOException

/**
 * Interceptor untuk menangani retry otomatis dengan exponential backoff
 * saat terjadi transient network error atau HTTP 502/503/504 gateway timeout.
 */
class RetryInterceptor(
    private val maxRetries: Int = 3,
    private val initialDelayMs: Long = 1000L,
) : Interceptor {

    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        var response: Response? = null
        var lastException: IOException? = null
        var attempt = 0

        while (attempt < maxRetries) {
            try {
                response?.close()
                response = chain.proceed(request)

                // Jika respon sukses atau kode client error (4xx selain 408/429), jangan retry
                if (response.isSuccessful || (response.code in 400..499 && response.code != 408 && response.code != 429)) {
                    return response
                }

                // Jika server merespon 500, 502, 503, 504 atau 408/429, persiapkan retry
                attempt++
                if (attempt >= maxRetries) {
                    return response
                }
            } catch (e: IOException) {
                lastException = e
                attempt++
                if (attempt >= maxRetries) {
                    throw e
                }
            }

            try {
                val backoff = initialDelayMs * (1L shl (attempt - 1))
                Thread.sleep(backoff)
            } catch (e: InterruptedException) {
                Thread.currentThread().interrupt()
                throw IOException("Retry interrupted", e)
            }
        }

        return response ?: throw (lastException ?: IOException("Request failed after $attempt retries"))
    }
}
