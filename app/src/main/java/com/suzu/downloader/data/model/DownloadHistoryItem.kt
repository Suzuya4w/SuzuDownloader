package com.suzu.downloader.data.model

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import java.io.File

enum class SupportedPlatform(val displayName: String) {
    INSTAGRAM("Instagram"),
    FACEBOOK("Facebook"),
    TIKTOK("TikTok"),
    X("X"),
    YOUTUBE("YouTube"),
    REDDIT("Reddit"),
    PINTEREST("Pinterest"),
    THREADS("Threads"),
    BLUESKY("Bluesky"),
    SOUNDCLOUD("SoundCloud"),
    BANDCAMP("Bandcamp"),
    TWITCH("Twitch"),
    DAILYMOTION("Dailymotion"),
    VIMEO("Vimeo"),
    DIRECT_LINK("Direct"),
    UNKNOWN("Other");

    companion object {
        fun fromString(value: String): SupportedPlatform {
            return entries.firstOrNull { it.displayName.equals(value, ignoreCase = true) || it.name.equals(value, ignoreCase = true) }
                ?: UNKNOWN
        }
    }
}

enum class MediaTypeCategory(val displayName: String) {
    VIDEO("Video"),
    IMAGE("Photo"),
    AUDIO("Audio"),
    DOCUMENT("Document"),
}

data class DownloadHistoryItem(
    val id: Long = 0,
    val fileName: String,
    val platform: SupportedPlatform,
    val thumbnailUri: String? = null,
    val mediaUri: String? = null,
    val isVideo: Boolean = true,
    val timestamp: Long = System.currentTimeMillis(),
    val status: String = "COMPLETED", // "COMPLETED", "FAILED", "PAUSED"
    val sourceUrl: String? = null,
    val errorMessage: String? = null,
    val isAudioOnly: Boolean = false,
    val downloadedBytes: Long = 0L,
    val totalBytes: Long = 0L,
    val isVault: Boolean = false,
) {
    val relativeStoragePath: String
        get() = if (isVault) "Internal/Vault" else com.suzu.downloader.data.media.MediaStoreManager.resolveRelativeSubDir(fileName, isVideo)

    val isMissingPhysicalFile: Boolean
        get() = status == "COMPLETED" && mediaUri.isNullOrBlank()
}

val DownloadHistoryItem.mediaTypeCategory: MediaTypeCategory
    get() {
        val lower = fileName.lowercase()
        return when {
            lower.endsWith(".m4a") || lower.endsWith(".mp3") || lower.endsWith(".wav") ||
                    lower.endsWith(".aac") || lower.endsWith(".ogg") || lower.endsWith(".flac") ||
                    lower.endsWith(".opus") -> MediaTypeCategory.AUDIO
            isVideo || lower.endsWith(".mp4") || lower.endsWith(".mkv") || lower.endsWith(".webm") -> MediaTypeCategory.VIDEO
            lower.endsWith(".jpg") || lower.endsWith(".jpeg") || lower.endsWith(".png") ||
                    lower.endsWith(".webp") || lower.endsWith(".gif") -> MediaTypeCategory.IMAGE
            else -> MediaTypeCategory.DOCUMENT
        }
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
        status = status,
        sourceUrl = sourceUrl,
        errorMessage = errorMessage,
        isAudioOnly = isAudioOnly,
        downloadedBytes = downloadedBytes,
        totalBytes = totalBytes,
        isVault = isVault,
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
        status = status,
        sourceUrl = sourceUrl,
        errorMessage = errorMessage,
        isAudioOnly = isAudioOnly,
        downloadedBytes = downloadedBytes,
        totalBytes = totalBytes,
        isVault = isVault,
    )
}

fun DownloadHistoryItem.getFileSizeBytes(context: Context? = null): Long {
    if (totalBytes > 0L) return totalBytes
    if (context == null) return 0L
    val uriStr = mediaUri ?: return 0L
    return try {
        val uri = Uri.parse(uriStr)
        if (uri.scheme.equals("file", ignoreCase = true)) {
            File(uri.path.orEmpty()).length()
        } else {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)?.use { cursor ->
                val sizeIndex = cursor.getColumnIndex(OpenableColumns.SIZE)
                if (sizeIndex != -1 && cursor.moveToFirst()) {
                    cursor.getLong(sizeIndex)
                } else 0L
            } ?: 0L
        }
    } catch (_: Exception) {
        0L
    }
}
