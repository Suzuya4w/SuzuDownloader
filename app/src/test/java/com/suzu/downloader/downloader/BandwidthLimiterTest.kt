package com.suzu.downloader.downloader

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.system.measureTimeMillis

class BandwidthLimiterTest {

    @Test
    fun unlimitedLimiter_acquiresInstantlyWithoutDelay() = runBlocking {
        val limiter = BandwidthLimiter(0L)
        assertFalse(limiter.isLimited)

        val time = measureTimeMillis {
            repeat(10) {
                limiter.acquire(1024 * 1024) // 1 MB per call
            }
        }

        assertTrue("Unlimited harus selesai hampir seketika (< 50ms), waktu: ${time}ms", time < 50)
    }

    @Test
    fun throttledLimiter_enforcesBandwidthLimit() = runBlocking {
        // Batasi ke 100 KB/s (102,400 bytes/s)
        val limit = 100 * 1024L
        val limiter = BandwidthLimiter(limit)
        assertTrue(limiter.isLimited)

        // Reset bucket
        limiter.reset()

        // Ambil 50 KB (menghabiskan kuota awal)
        limiter.acquire(50 * 1024)

        // Ambil 50 KB lagi
        val elapsed = measureTimeMillis {
            limiter.acquire(50 * 1024)
        }

        // 50 KB pada 100 KB/s membutuhkan waktu ~500ms
        assertTrue("Waktu unduh harus tertahan (delay non-blocking), aktual: ${elapsed}ms", elapsed >= 200)
    }

    @Test
    fun realTimeLimitChange_updatesThrottlingImmediately() = runBlocking {
        val limiter = BandwidthLimiter(0L)
        assertEquals(0L, limiter.maxBytesPerSecond)

        // Ubah batas saat runtime
        limiter.maxBytesPerSecond = BandwidthLimiter.LIMIT_2_MB
        assertEquals(BandwidthLimiter.LIMIT_2_MB, limiter.maxBytesPerSecond)
        assertTrue(limiter.isLimited)

        // Ubah kembali ke unlimited
        limiter.maxBytesPerSecond = BandwidthLimiter.UNLIMITED
        assertEquals(BandwidthLimiter.UNLIMITED, limiter.maxBytesPerSecond)
        assertFalse(limiter.isLimited)
    }
}
