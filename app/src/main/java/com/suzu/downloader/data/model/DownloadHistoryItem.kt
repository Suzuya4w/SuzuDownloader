package com.suzu.downloader.data.model

enum class SupportedPlatform(val displayName: String) {
    INSTAGRAM("Instagram"),
    FACEBOOK("Facebook"),
    TIKTOK("TikTok"),
    X("X"),
    DIRECT_LINK("Direct"),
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
) {
    val relativeStoragePath: String
        get() = com.suzu.downloader.data.media.MediaStoreManager.resolveRelativeSubDir(fileName, isVideo)
}

fun com.suzu.downloader.data.local.entity.DownloadHistoryEntity.toHistoryItem(): DownloadHistoryItem {
    return DownloadHistoryItem(
        id = id,
        fileName = fileName,
        platform = SupportedPlatform.fromString(platform),
        thumbnailUri = thumbnailUri,
        mediaUri = mediaUri,
        isVideo = isVideo,
        timestamp = timestamp,
    )
}

fun DownloadHistoryItem.toEntity(): com.suzu.downloader.data.local.entity.DownloadHistoryEntity {
    return com.suzu.downloader.data.local.entity.DownloadHistoryEntity(
        id = id,
        fileName = fileName,
        platform = platform.name,
        thumbnailUri = thumbnailUri,
        mediaUri = mediaUri ?: "",
        isVideo = isVideo,
        timestamp = timestamp,
    )
}
