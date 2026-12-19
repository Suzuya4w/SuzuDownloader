package com.suzu.downloader.sniffer

import com.suzu.downloader.downloader.DownloadFormatUtils

data class HlsVariantOption(
    val label: String,
    val url: String,
    val bandwidth: Long = 0L,
)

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
    val isSubtitle: Boolean = false,
    val subtitleLanguage: String? = null,
    val timestamp: Long = System.currentTimeMillis(),
    val sizeBytes: Long? = null,
    val quality: String? = null,
    val durationMs: Long? = null,
    val thumbnailUri: String? = null,
    val isResolvingMetadata: Boolean = false,
    val hlsVariants: List<HlsVariantOption> = emptyList(),
    val selectedVariantUrl: String? = null,
    val httpStatusCode: Int? = null,
    val customGroup: String? = null,
) {
    val effectiveMediaUrl: String
        get() = selectedVariantUrl?.takeIf { it.isNotBlank() } ?: url

    val effectiveQuality: String?
        get() = selectedVariantUrl?.let { sel ->
            hlsVariants.firstOrNull { it.url == sel }?.label
        } ?: quality

    val isLinkExpired: Boolean
        get() = httpStatusCode != null && httpStatusCode in setOf(401, 403, 404, 410)
    val headersJson: String
        get() {
            if (headers.isEmpty()) return "{}"
            val jsonObj = org.json.JSONObject()
            headers.forEach { (k, v) -> jsonObj.put(k, v) }
            return jsonObj.toString()
        }

    val displayExt: String
        get() = when {
            isSubtitle || url.substringBefore('?').substringBefore('#').endsWith(".vtt", ignoreCase = true) ||
                mimeType?.contains("vtt", ignoreCase = true) == true -> {
                val clean = url.substringBefore('?').substringBefore('#').lowercase()
                when {
                    clean.endsWith(".srt") || mimeType?.contains("subrip", ignoreCase = true) == true -> "SRT"
                    clean.endsWith(".ass") || clean.endsWith(".ssa") || mimeType?.contains("ssa", ignoreCase = true) == true -> "ASS"
                    clean.endsWith(".vtt") || mimeType?.contains("vtt", ignoreCase = true) == true -> "VTT"
                    else -> "SUB"
                }
            }
            isHls -> "HLS"
            isDash -> "DASH"
            url.contains(".rar", ignoreCase = true) || title.endsWith(".rar", ignoreCase = true) || mimeType?.contains("rar", ignoreCase = true) == true -> "RAR"
            url.contains(".zip", ignoreCase = true) || title.endsWith(".zip", ignoreCase = true) || mimeType?.contains("zip", ignoreCase = true) == true -> "ZIP"
            url.contains(".7z", ignoreCase = true) || title.endsWith(".7z", ignoreCase = true) || mimeType?.contains("7z", ignoreCase = true) == true -> "7Z"
            url.contains(".mp4", ignoreCase = true) || mimeType?.contains("mp4", ignoreCase = true) == true -> "MP4"
            url.contains(".webm", ignoreCase = true) || mimeType?.contains("webm", ignoreCase = true) == true -> "WebM"
            url.contains(".mkv", ignoreCase = true) || mimeType?.contains("matroska", ignoreCase = true) == true -> "MKV"
            url.contains(".mp3", ignoreCase = true) || mimeType?.contains("mpeg", ignoreCase = true) == true -> "MP3"
            url.contains(".m4a", ignoreCase = true) || mimeType?.contains("m4a", ignoreCase = true) == true || mimeType?.contains("aac", ignoreCase = true) == true -> "M4A"
            !isVideo && (mimeType?.startsWith("audio/", ignoreCase = true) == true) -> "Audio"
            !isVideo -> "File"
            else -> "Video"
        }

    val formattedSize: String?
        get() = sizeBytes?.takeIf { it > 0 }?.let { DownloadFormatUtils.formatBytes(it) }

    val formattedDuration: String?
        get() = durationMs?.takeIf { it > 0 }?.let { DownloadFormatUtils.formatDuration(it) }
}
