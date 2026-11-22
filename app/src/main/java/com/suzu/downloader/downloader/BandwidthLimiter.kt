package com.suzu.downloader.downloader

import kotlinx.coroutines.delay

/**
 * Global Shared Token Bucket Bandwidth Limiter.
 *
 * Mengendalikan batas kecepatan unduh (Speed Limiter) secara terpusat untuk
 * seluruh thread dan worker paralel (HTTP Range multi-thread + HLS chunk stream).
 *
 * Menggunakan algoritma Token Bucket dengan delay non-blocking coroutine
 * agar kecepatan stabil dan tidak memicu socket timeout ataupun lonjakan ping.
 */
class BandwidthLimiter(initialMaxBytesPerSec: Long = 0L) {

    @Volatile
    var maxBytesPerSecond: Long = initialMaxBytesPerSec
        set(value) {
            field = value.coerceAtLeast(0L)
        }

    private val lock = Any()
    private var availableTokens: Double = 0.0
    private var lastRefillTimeNs: Long = System.nanoTime()

    val isLimited: Boolean
        get() = maxBytesPerSecond > 0L

    /**
     * Meminta kuota bandwidth sejumlah [bytes].
     * Jika batas kecepatan aktif dan token habis, coroutine akan ditunda secara
     * non-blocking via [delay].
     */
    suspend fun acquire(bytes: Int) {
        val limit = maxBytesPerSecond
        if (limit <= 0L || bytes <= 0) return

        val waitTimeMs: Long = synchronized(lock) {
            val now = System.nanoTime()
            val elapsedSec = (now - lastRefillTimeNs).coerceAtLeast(0L) / 1_000_000_000.0
            lastRefillTimeNs = now

            // Kapasitas bucket maksimal setara kuota 1 detik (minimal 64 KB)
            val maxCapacity = limit.toDouble().coerceAtLeast(64.0 * 1024)
            availableTokens = (availableTokens + elapsedSec * limit).coerceAtMost(maxCapacity)

            availableTokens -= bytes
            if (availableTokens < 0) {
                val deficit = -availableTokens
                val waitSec = deficit / limit
                (waitSec * 1000.0).toLong().coerceAtLeast(1L)
            } else {
                0L
            }
        }

        if (waitTimeMs > 0) {
            delay(waitTimeMs)
        }
    }

    /**
     * Reset token bucket saat terjadi idle atau pergantian unduhan baru.
     */
    fun reset() {
        synchronized(lock) {
            availableTokens = 0.0
            lastRefillTimeNs = System.nanoTime()
        }
    }

    companion object {
        val global = BandwidthLimiter()

        const val UNLIMITED = 0L
        const val LIMIT_512_KB = 512 * 1024L
        const val LIMIT_1_MB = 1024 * 1024L
        const val LIMIT_2_MB = 2 * 1024 * 1024L
        const val LIMIT_5_MB = 5 * 1024 * 1024L
        const val LIMIT_10_MB = 10 * 1024 * 1024L
    }
}
