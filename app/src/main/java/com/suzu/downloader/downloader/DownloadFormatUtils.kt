package com.suzu.downloader.downloader

import java.util.Locale

/**
 * Utilitas untuk memformat metrik unduhan:
 * - Kecepatan transfer (KB/s, MB/s)
 * - Estimasi sisa waktu (ETA)
 * - Ukuran byte ke unit terstruktur (B, KB, MB, GB)
 * - Resolusi MIME type untuk membuka media dengan aplikasi yang tepat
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

    /**
     * Memformat durasi waktu dalam milidetik ke representasi mm:ss atau hh:mm:ss.
     */
    fun formatDuration(millis: Long): String {
        if (millis <= 0) return "00:00"
        val totalSeconds = millis / 1000
        val seconds = totalSeconds % 60
        val minutes = (totalSeconds / 60) % 60
        val hours = totalSeconds / 3600
        return if (hours > 0) {
            String.format(Locale.US, "%02d:%02d:%02d", hours, minutes, seconds)
        } else {
            String.format(Locale.US, "%02d:%02d", minutes, seconds)
        }
    }

    /**
     * Menentukan MIME type yang tepat berdasarkan ekstensi nama file dan flag isVideo.
     * Memastikan audio (.m4a, .mp3, dll) dibuka dengan aplikasi pemutar musik dan
     * bukan penampil gambar/foto.
     */
    fun resolveMimeType(fileName: String, isVideo: Boolean = false): String {
        val lower = fileName.lowercase()
        val isAudio = lower.endsWith(".m4a") ||
                lower.endsWith(".mp3") ||
                lower.endsWith(".wav") ||
                lower.endsWith(".aac") ||
                lower.endsWith(".ogg") ||
                lower.endsWith(".flac") ||
                lower.endsWith(".opus")

        val isImage = lower.endsWith(".jpg") ||
                lower.endsWith(".jpeg") ||
                lower.endsWith(".png") ||
                lower.endsWith(".webp") ||
                lower.endsWith(".gif")

        return when {
            isAudio -> "audio/*"
            isVideo || lower.endsWith(".mp4") || lower.endsWith(".mkv") || lower.endsWith(".webm") -> "video/*"
            isImage -> "image/*"
            lower.endsWith(".pdf") -> "application/pdf"
            lower.endsWith(".zip") -> "application/zip"
            lower.endsWith(".apk") -> "application/vnd.android.package-archive"
            else -> if (isVideo) "video/*" else "*/*"
        }
    }
}
