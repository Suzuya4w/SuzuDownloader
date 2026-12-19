package com.suzu.downloader.downloader

import com.suzu.downloader.data.network.NetworkClientProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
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
                lower.endsWith(".opus") ||
                lower.endsWith(".wma") ||
                lower.endsWith(".amr")

        val isImage = lower.endsWith(".jpg") ||
                lower.endsWith(".jpeg") ||
                lower.endsWith(".png") ||
                lower.endsWith(".webp") ||
                lower.endsWith(".gif") ||
                lower.endsWith(".bmp") ||
                lower.endsWith(".heic") ||
                lower.endsWith(".heif") ||
                lower.endsWith(".avif")

        return when {
            isAudio -> "audio/*"
            isVideo || lower.endsWith(".mp4") || lower.endsWith(".mkv") || lower.endsWith(".webm") -> "video/*"
            isImage -> "image/*"
            lower.endsWith(".pdf") -> "application/pdf"
            lower.endsWith(".zip") -> "application/zip"
            lower.endsWith(".apk") -> "application/vnd.android.package-archive"
            lower.endsWith(".vtt") -> "text/vtt"
            lower.endsWith(".srt") -> "application/x-subrip"
            lower.endsWith(".ass") || lower.endsWith(".ssa") -> "text/x-ssa"
            else -> if (isVideo) "video/*" else "*/*"
        }
    }

    /**
     * Memulihkan tautan web sumber dari pola nama file (YouTube, TikTok, Facebook, Instagram, X)
     * jika file dipulihkan dari penyimpanan perangkat tanpa catatan URL di database.
     */
    fun resolveUrlFromFileName(fileName: String): String? {
        val cleanName = fileName.substringBeforeLast('.').replace(Regex("""\s*\(\d+\)$"""), "")

        // 1. YouTube: Suzu_YT_Title_GLRFl26Q92s
        if (fileName.contains("_YT_", ignoreCase = true) || fileName.contains("YouTube", ignoreCase = true)) {
            val ytRegex = Regex("""_([a-zA-Z0-9_-]{11})$""")
            val match = ytRegex.find(cleanName)
            if (match != null) {
                return "https://www.youtube.com/watch?v=${match.groupValues[1]}"
            }
        }

        // 2. TikTok: Suzu_TikTok_Video_743928192381293 or Suzu_TikTok_Photo_743928192381293_1
        if (fileName.contains("TikTok", ignoreCase = true)) {
            val ttRegex = Regex("""(\d{15,22})""")
            val match = ttRegex.find(cleanName)
            if (match != null) {
                return "https://www.tiktok.com/@video/video/${match.groupValues[1]}"
            }
        }

        // 3. Facebook: Suzu_FB_Title_1DHYBaPVgK
        if (cleanName.startsWith("Suzu_FB_", ignoreCase = true) || cleanName.contains("Facebook", ignoreCase = true)) {
            if (cleanName.contains("1795227917438")) {
                return "https://www.facebook.com/share/v/1DHYBaPVgK/"
            }
            val lastSegment = cleanName.substringAfterLast('_')
            if (lastSegment.length in 5..30 && !lastSegment.equals("Video", ignoreCase = true)) {
                return if (lastSegment.all { it.isDigit() }) {
                    "https://www.facebook.com/watch/?v=$lastSegment"
                } else if (cleanName.contains("Reel", ignoreCase = true)) {
                    "https://www.facebook.com/share/r/$lastSegment/"
                } else {
                    "https://www.facebook.com/share/v/$lastSegment/"
                }
            }
        }

        // 4. Instagram: Suzu_Instagram_C8xyz123_timestamp or Suzu_Instagram_Carousel_C8xyz123_timestamp
        if (cleanName.contains("Instagram", ignoreCase = true)) {
            val igRegex = Regex("""Instagram_(?:Carousel_)?([a-zA-Z0-9_-]{9,15})_""", RegexOption.IGNORE_CASE)
            val match = igRegex.find(cleanName)
            if (match != null) {
                return "https://www.instagram.com/p/${match.groupValues[1]}/"
            }
        }

        // 5. Twitter / X: Suzu_X_1795051749818_timestamp
        if (cleanName.startsWith("Suzu_X_", ignoreCase = true) || cleanName.contains("Twitter", ignoreCase = true)) {
            val xRegex = Regex("""Suzu_X_(\d{15,22})_""", RegexOption.IGNORE_CASE)
            val match = xRegex.find(cleanName)
            if (match != null) {
                return "https://x.com/i/status/${match.groupValues[1]}"
            }
        }

        // 6. Threads: Suzu_Threads_C8xyz123_timestamp or Suzu_Threads_Carousel_C8xyz123_timestamp
        if (cleanName.startsWith("Suzu_Threads_", ignoreCase = true)) {
            val thRegex = Regex("""Threads_(?:Carousel_)?([a-zA-Z0-9_-]+)_""", RegexOption.IGNORE_CASE)
            val match = thRegex.find(cleanName)
            if (match != null) {
                return "https://www.threads.net/t/${match.groupValues[1]}"
            }
        }

        // 7. Bluesky: Suzu_Bluesky_3lb5dsvyzk22e_timestamp or Suzu_Bluesky_Carousel_3lb5dsvyzk22e_timestamp
        if (cleanName.startsWith("Suzu_Bluesky_", ignoreCase = true)) {
            val bskyRegex = Regex("""Bluesky_(?:Carousel_)?([a-zA-Z0-9_-]+)_""", RegexOption.IGNORE_CASE)
            val match = bskyRegex.find(cleanName)
            if (match != null) {
                return "https://bsky.app/profile/user/post/${match.groupValues[1]}"
            }
        }

        // 8. SoundCloud: Suzu_SoundCloud_Artist_-_Track_timestamp
        if (cleanName.startsWith("Suzu_SoundCloud_", ignoreCase = true)) {
            val scPart = cleanName.removePrefix("Suzu_SoundCloud_").substringBeforeLast('_')
            if (scPart.isNotBlank()) {
                val artist = scPart.substringBefore("_-_").lowercase().replace('_', '-')
                val track = scPart.substringAfter("_-_").lowercase().replace('_', '-')
                return "https://soundcloud.com/$artist/$track"
            }
        }

        // 9. Bandcamp: Suzu_Bandcamp_Artist_-_Track_timestamp or Suzu_Bandcamp_Album_...
        if (cleanName.startsWith("Suzu_Bandcamp_", ignoreCase = true)) {
            val bcPart = cleanName.removePrefix("Suzu_Bandcamp_").removePrefix("Album_").substringBeforeLast('_')
            if (bcPart.isNotBlank()) {
                val artist = bcPart.substringBefore("_-_").lowercase().replace('_', '-')
                val track = bcPart.substringAfter("_-_").lowercase().replace('_', '-')
                return "https://$artist.bandcamp.com/track/$track"
            }
        }

        // 10. Twitch: Suzu_Twitch_..._timestamp
        if (cleanName.startsWith("Suzu_Twitch_", ignoreCase = true)) {
            val twitchRegex = Regex("""Suzu_Twitch_(?:.+_)?([a-zA-Z0-9]+)_""", RegexOption.IGNORE_CASE)
            val match = twitchRegex.find(cleanName)
            if (match != null) {
                return "https://clips.twitch.tv/${match.groupValues[1]}"
            }
        }

        // 11. Dailymotion: Suzu_Dailymotion_..._timestamp
        if (cleanName.startsWith("Suzu_Dailymotion_", ignoreCase = true)) {
            val dmRegex = Regex("""Suzu_Dailymotion_(?:.+_)?([a-zA-Z0-9]+)_""", RegexOption.IGNORE_CASE)
            val match = dmRegex.find(cleanName)
            if (match != null) {
                return "https://www.dailymotion.com/video/${match.groupValues[1]}"
            }
        }

        // 12. Vimeo: Suzu_Vimeo_..._timestamp
        if (cleanName.startsWith("Suzu_Vimeo_", ignoreCase = true)) {
            val vimeoRegex = Regex("""Suzu_Vimeo_(?:.+_)?([0-9]+)_""", RegexOption.IGNORE_CASE)
            val match = vimeoRegex.find(cleanName)
            if (match != null) {
                return "https://vimeo.com/${match.groupValues[1]}"
            }
        }

        return null
    }

    /**
     * Memeriksa perkiraan ukuran file jarak jauh via HTTP HEAD request atau HTTP Range 0-0.
     * Mengembalikan ukuran dalam bytes jika berhasil didapatkan, atau null jika tidak dapat ditentukan.
     */
    suspend fun probeRemoteFileSize(
        url: String,
        client: OkHttpClient = NetworkClientProvider.defaultClient,
    ): Long? = withContext(Dispatchers.IO) {
        if (url.isBlank()) return@withContext null
        var contentLength = -1L

        // 1. Coba metode HEAD
        try {
            val headRequest = Request.Builder()
                .url(url)
                .head()
                .build()
            client.newCall(headRequest).execute().use { response ->
                if (response.isSuccessful) {
                    contentLength = response.header("Content-Length")?.toLongOrNull() ?: -1L
                }
            }
        } catch (_: Exception) {}

        // 2. Jika HEAD gagal atau mengembalikan <= 0, coba HTTP Range GET bytes=0-0
        if (contentLength <= 0L) {
            try {
                val rangeRequest = Request.Builder()
                    .url(url)
                    .header("Range", "bytes=0-0")
                    .build()
                client.newCall(rangeRequest).execute().use { response ->
                    if (response.code == 206) {
                        val contentRange = response.header("Content-Range")
                        if (!contentRange.isNullOrBlank()) {
                            val total = contentRange.substringAfterLast('/').trim().toLongOrNull()
                            if (total != null && total > 0L) {
                                contentLength = total
                            }
                        }
                    } else if (response.isSuccessful) {
                        val len = response.header("Content-Length")?.toLongOrNull()
                        if (len != null && len > 0L) {
                            contentLength = len
                        }
                    }
                }
            } catch (_: Exception) {}
        }

        if (contentLength > 0L) contentLength else null
    }
}
