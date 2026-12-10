package com.suzu.downloader.util

import android.app.ActivityManager
import android.content.Context
import android.os.Build

/**
 * Deteksi ringan perangkat entry-level / low-RAM untuk menyesuaikan efek GPU berat
 * (seperti RenderEffect blur dan frame-rate visualizer spektrum) agar UI & menu tetap responsif.
 */
object DevicePerformanceUtils {
    private const val LOW_RAM_THRESHOLD_BYTES = 4L * 1024L * 1024L * 1024L // <= 4 GB RAM

    @Volatile
    private var cachedIsLowEnd: Boolean? = null

    fun isLowEndDevice(context: Context): Boolean {
        cachedIsLowEnd?.let { return it }
        val result = runCatching {
            val am = context.applicationContext.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
            if (am == null) {
                false
            } else if (am.isLowRamDevice) {
                true
            } else {
                val memInfo = ActivityManager.MemoryInfo()
                am.getMemoryInfo(memInfo)
                memInfo.totalMem in 1L..LOW_RAM_THRESHOLD_BYTES
            }
        }.getOrDefault(false)
        cachedIsLowEnd = result
        return result
    }

    /**
     * RenderEffect blur (`Modifier.blur`) hanya aktif di Android 12+ pada perangkat non-low-end.
     */
    fun shouldEnableRealtimeBlur(context: Context): Boolean =
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && !isLowEndDevice(context)

    /**
     * Interval minimum antar-frame draw untuk visualizer spektrum audio:
     * ~30 FPS (32ms) di perangkat entry-level, ~60 FPS (16ms) di perangkat standar.
     */
    fun spectrumMinFrameIntervalNanos(context: Context): Long =
        if (isLowEndDevice(context)) 32_000_000L else 16_000_000L
}
