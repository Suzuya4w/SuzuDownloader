package com.suzu.downloader.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.FloatState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import com.suzu.downloader.service.SharedDiscRotation
import kotlinx.coroutines.isActive

/**
 * Mengembalikan [FloatState] sudut rotasi CD yang tersinkronisasi di seluruh layar & overlay.
 * Baca `.floatValue` hanya di dalam `graphicsLayer {}` agar animasi berjalan murni di GPU
 * tanpa memicu recomposition per-frame.
 */
@Composable
fun rememberSynchronizedDiscAngle(
    isActive: Boolean,
    isPlaying: Boolean,
    animate: Boolean = isPlaying,
    minFrameIntervalNanos: Long = 0L,
): FloatState {
    val angleState = remember { mutableFloatStateOf(SharedDiscRotation.currentAngle()) }

    LaunchedEffect(isActive, isPlaying, animate, minFrameIntervalNanos) {
        SharedDiscRotation.updatePlayback(isActive = isActive, isPlaying = isPlaying)
        angleState.floatValue = SharedDiscRotation.currentAngle()
        if (!isActive || !isPlaying || !animate) return@LaunchedEffect

        var lastNanos = 0L
        while (coroutineContext.isActive) {
            withFrameNanos { frameNanos ->
                if (minFrameIntervalNanos > 0L && lastNanos != 0L && (frameNanos - lastNanos) < minFrameIntervalNanos) {
                    return@withFrameNanos
                }
                lastNanos = frameNanos
                angleState.floatValue = SharedDiscRotation.currentAngle(frameNanos)
            }
        }
    }

    return angleState
}
