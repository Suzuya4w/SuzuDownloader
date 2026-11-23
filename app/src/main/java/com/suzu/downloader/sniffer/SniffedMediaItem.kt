package com.suzu.downloader.sniffer

import com.suzu.downloader.downloader.DownloadFormatUtils

data class SniffedMediaItem(
    val id: String = java.util.UUID.randomUUID().toString(),
    val url: String,
    val mimeType: String? = null,
    val title: String,
    val pageUrl: String,
    val headers: Map<String, String> = emptyMap(),
    val isHls: Boolean = false,
    val isDash: Boolean = false,
    val isVideo: Boolean = true,
    val timestamp: Long = System.currentTimeMillis(),
    val sizeBytes: Long? = null,
    val quality: String? = null,
    val durationMs: Long? = null,
    val thumbnailUri: String? = null,
) {
    val headersJson: String
        get() {
            if (headers.isEmpty()) return "{}"
            val jsonObj = org.json.JSONObject()
            headers.forEach { (k, v) -> jsonObj.put(k, v) }
            return jsonObj.toString()
        }

    val displayExt: String
        get() = when {
            isHls -> "HLS"
            isDash -> "DASH"
            url.contains(".mp4", ignoreCase = true) -> "MP4"
            url.contains(".webm", ignoreCase = true) -> "WebM"
            url.contains(".mkv", ignoreCase = true) -> "MKV"
            url.contains(".mp3", ignoreCase = true) -> "MP3"
            url.contains(".m4a", ignoreCase = true) -> "M4A"
            !isVideo -> "Audio"
            else -> "Video"
        }

    val formattedSize: String?
        get() = sizeBytes?.takeIf { it > 0 }?.let { DownloadFormatUtils.formatBytes(it) }

    val formattedDuration: String?
        get() = durationMs?.takeIf { it > 0 }?.let { DownloadFormatUtils.formatDuration(it) }
}
