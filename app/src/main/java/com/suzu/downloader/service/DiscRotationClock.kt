package com.suzu.downloader.service

import androidx.annotation.VisibleForTesting
import kotlin.math.abs

/**
 * Jam rotasi CD bersama (single source of truth) agar sudut putaran piringan di
 * kartu pemutar utama, Spotlight Focus, Dynamic Island, Mini Player, dan Audio Viewer
 * selalu bergerak dengan kecepatan seragam dan fase yang persis sama tanpa melompat ke 0°.
 */
class DiscRotationClock(
    private val speedDegPerSec: Float = DEFAULT_SPEED_DEG_PER_SEC,
    private val nanoTimeProvider: () -> Long = { System.nanoTime() },
) {
    private val lock = Any()
    private var baseAngleDeg: Float = 0f
    private var runningSinceNanos: Long? = null
    private var lastIsActive: Boolean = false
    private var lastIsPlaying: Boolean = false

    fun updatePlayback(
        isActive: Boolean,
        isPlaying: Boolean,
        nowNanos: Long = nanoTimeProvider(),
    ) {
        synchronized(lock) {
            if (!isActive) {
                baseAngleDeg = 0f
                runningSinceNanos = null
                lastIsActive = false
                lastIsPlaying = false
                return
            }

            if (isPlaying) {
                if (runningSinceNanos == null) {
                    runningSinceNanos = nowNanos
                }
            } else {
                val startedAt = runningSinceNanos
                if (startedAt != null) {
                    baseAngleDeg = computeAngleLocked(startedAt, nowNanos)
                    runningSinceNanos = null
                }
            }
            lastIsActive = true
            lastIsPlaying = isPlaying
        }
    }

    fun currentAngle(nowNanos: Long = nanoTimeProvider()): Float {
        synchronized(lock) {
            val startedAt = runningSinceNanos ?: return baseAngleDeg
            return computeAngleLocked(startedAt, nowNanos)
        }
    }

    @VisibleForTesting
    internal fun reset() {
        synchronized(lock) {
            baseAngleDeg = 0f
            runningSinceNanos = null
            lastIsActive = false
            lastIsPlaying = false
        }
    }

    private fun computeAngleLocked(startedAtNanos: Long, nowNanos: Long): Float {
        val elapsedNanos = (nowNanos - startedAtNanos).coerceAtLeast(0L)
        val deltaDeg = (elapsedNanos / 1_000_000_000.0) * speedDegPerSec
        val wrapped = (baseAngleDeg + deltaDeg) % 360.0
        val normalized = if (wrapped < 0.0) wrapped + 360.0 else wrapped
        return if (abs(normalized - 360.0) < 1e-4) 0f else normalized.toFloat()
    }

    companion object {
        const val DEFAULT_SPEED_DEG_PER_SEC = 28f
    }
}

object SharedDiscRotation {
    val clock = DiscRotationClock()

    fun updatePlayback(isActive: Boolean, isPlaying: Boolean) {
        clock.updatePlayback(isActive = isActive, isPlaying = isPlaying)
    }

    fun currentAngle(nowNanos: Long = System.nanoTime()): Float {
        return clock.currentAngle(nowNanos)
    }
}
