package com.suzu.downloader.downloader

import java.util.Locale

/**
 * Utilitas untuk memformat metrik unduhan:
 * - Kecepatan transfer (KB/s, MB/s)
 * - Estimasi sisa waktu (ETA)
 * - Ukuran byte ke unit terstruktur (B, KB, MB, GB)
 */
object DownloadFormatUtils {

    /**
     * Memformat kecepatan transfer data ke unit yang mudah dibaca (KB/s atau MB/s).
     */
    fun formatSpeed(bytesPerSec: Long): String {
        if (bytesPerSec <= 0) return ""
        val kb = bytesPerSec / 1024.0
        val mb = kb / 1024.0
        return if (mb >= 1.0) {
            String.format(Locale.US, "%.1f MB/s", mb)
        } else {
            String.format(Locale.US, "%.0f KB/s", kb)
        }
    }

    /**
     * Memformat sisa waktu unduhan (ETA) berdasarkan sisa byte dan kecepatan saat ini.
     */
    fun formatEta(remainingBytes: Long, bytesPerSec: Long): String {
        if (remainingBytes <= 0 || bytesPerSec <= 0) return ""
        val seconds = remainingBytes / bytesPerSec
        return when {
            seconds < 60 -> "${seconds}s"
            seconds < 3600 -> String.format(Locale.US, "%02d:%02d", seconds / 60, seconds % 60)
            else -> String.format(Locale.US, "%02d:%02d:%02d", seconds / 3600, (seconds % 3600) / 60, seconds % 60)
        }
    }

    /**
     * Memformat ukuran byte ke unit representatif (B, KB, MB, atau GB).
     */
    fun formatBytes(bytes: Long): String {
        if (bytes <= 0) return "0 B"
        val kb = bytes / 1024.0
        val mb = kb / 1024.0
        val gb = mb / 1024.0
        return when {
            gb >= 1.0 -> String.format(Locale.US, "%.2f GB", gb)
            mb >= 1.0 -> String.format(Locale.US, "%.1f MB", mb)
            kb >= 1.0 -> String.format(Locale.US, "%.0f KB", kb)
            else -> "$bytes B"
        }
    }
}
