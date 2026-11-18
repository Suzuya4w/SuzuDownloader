package com.suzu.downloader.data.model

enum class SupportedPlatform(val displayName: String) {
    INSTAGRAM("Instagram"),
    TIKTOK("TikTok"),
    X("X"),
    UNKNOWN("Other");

    companion object {
        fun fromString(value: String): SupportedPlatform {
            return entries.firstOrNull { it.displayName.equals(value, ignoreCase = true) || it.name.equals(value, ignoreCase = true) }
                ?: UNKNOWN
        }
    }
}

data class DownloadHistoryItem(
    val id: Long = 0,
    val fileName: String,
    val platform: SupportedPlatform,
    val thumbnailUri: String? = null,
    val mediaUri: String? = null,
    val isVideo: Boolean = true,
    val timestamp: Long = System.currentTimeMillis(),
)
