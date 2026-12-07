package com.suzu.downloader.service

import org.junit.Assert.assertEquals
import org.junit.Test

class DiscRotationClockTest {

    @Test
    fun `angle advances uniformly and wraps around 360 degrees`() {
        var nowNanos = 1_000_000_000L
        val clock = DiscRotationClock(
            speedDegPerSec = 30f,
            nanoTimeProvider = { nowNanos },
        )

        clock.updatePlayback(isActive = true, isPlaying = true)
        assertEquals(0f, clock.currentAngle(), 0.001f)

        nowNanos += 2_000_000_000L // +2 detik -> 60 derajat
        assertEquals(60f, clock.currentAngle(), 0.001f)

        nowNanos += 11_000_000_000L // total 13 detik -> 390 -> 30 derajat
        assertEquals(30f, clock.currentAngle(), 0.001f)
    }

    @Test
    fun `pause freezes angle and resume continues seamlessly without resetting`() {
        var nowNanos = 5_000_000_000L
        val clock = DiscRotationClock(
            speedDegPerSec = 28f,
            nanoTimeProvider = { nowNanos },
        )

        clock.updatePlayback(isActive = true, isPlaying = true)
        nowNanos += 1_500_000_000L // +1.5s -> 42 deg
        clock.updatePlayback(isActive = true, isPlaying = false)
        assertEquals(42f, clock.currentAngle(), 0.001f)

        // Waktu berlalu saat pause tidak memajukan sudut
        nowNanos += 10_000_000_000L
        assertEquals(42f, clock.currentAngle(), 0.001f)

        // Resume melanjutkan dari 42 derajat
        clock.updatePlayback(isActive = true, isPlaying = true)
        nowNanos += 1_000_000_000L // +1s -> 42 + 28 = 70 deg
        assertEquals(70f, clock.currentAngle(), 0.001f)
    }

    @Test
    fun `stopping playback resets angle back to zero`() {
        var nowNanos = 0L
        val clock = DiscRotationClock(
            speedDegPerSec = 28f,
            nanoTimeProvider = { nowNanos },
        )

        clock.updatePlayback(isActive = true, isPlaying = true)
        nowNanos += 3_000_000_000L
        assertEquals(84f, clock.currentAngle(), 0.001f)

        clock.updatePlayback(isActive = false, isPlaying = false)
        assertEquals(0f, clock.currentAngle(), 0.001f)
    }

    @Test
    fun `same frame timestamp yields identical angle across multiple readers`() {
        var nowNanos = 100_000_000L
        val clock = DiscRotationClock(
            speedDegPerSec = 28f,
            nanoTimeProvider = { nowNanos },
        )

        clock.updatePlayback(isActive = true, isPlaying = true)
        val sharedFrameNanos = 2_600_000_000L

        val inlineCardAngle = clock.currentAngle(sharedFrameNanos)
        val spotlightModalAngle = clock.currentAngle(sharedFrameNanos)
        val miniIslandAngle = clock.currentAngle(sharedFrameNanos)

        assertEquals(inlineCardAngle, spotlightModalAngle, 0f)
        assertEquals(inlineCardAngle, miniIslandAngle, 0f)
        assertEquals(70f, inlineCardAngle, 0.001f)
    }
}
