package com.suzu.downloader.data.model

import com.suzu.downloader.scraper.FileHosterResolver
import com.suzu.downloader.sniffer.SniffedMediaItem
import com.suzu.downloader.sniffer.SnifferMetadataResolver
import java.util.UUID

/**
 * State untuk setiap item media yang dipratinjau dalam lembar pratinjau terpadu.
 */
data class PreviewItemState(
    val id: String = UUID.randomUUID().toString(),
    val sourceUrl: String,
    val platform: SupportedPlatform,
    val title: String,
    val thumbnailUri: String? = null,
    val isVideo: Boolean = true,
    val isCarousel: Boolean = false,
    val carouselCount: Int = 1,
    val formatOptions: List<MediaFormatOption> = emptyList(),
    val selectedFormat: MediaFormatOption? = null,
    val isAudioOnly: Boolean = false,
    val isSelected: Boolean = true,
    val errorMessage: String? = null,
    val mediaItem: MediaItem? = null,
) {
    val hasResolvedStreamUrl: Boolean
        get() {
            val opt = selectedFormat ?: formatOptions.firstOrNull()
            val optUrl = opt?.downloadUrl?.trim().orEmpty()
            if (optUrl.isNotBlank() && !opt!!.id.startsWith("deferred_") && !opt.id.startsWith("default_")) {
                return true
            }
            return mediaItem?.downloadUrls?.firstOrNull()?.isNotBlank() == true
        }

    val isStreamable: Boolean
        get() {
            val opt = selectedFormat ?: formatOptions.firstOrNull()
            val url = opt?.downloadUrl?.takeIf { it.isNotBlank() }
                ?: mediaItem?.downloadUrls?.firstOrNull()
                ?: sourceUrl
            if (FileHosterResolver.isArchiveNameOrUrl(title) || FileHosterResolver.isArchiveNameOrUrl(url)) {
                return false
            }
            return isVideo || isAudioOnly || (opt?.isVideo == true)
        }

    fun toSniffedMediaItem(): SniffedMediaItem? {
        if (!isStreamable || !hasResolvedStreamUrl) return null
        val preferredOpt = selectedFormat?.takeIf {
            !it.id.contains("_vo_") && !it.id.contains("video_only")
        } ?: formatOptions.firstOrNull {
            it.isVideo && !it.id.contains("_vo_") && !it.id.contains("video_only")
        } ?: selectedFormat ?: formatOptions.firstOrNull()

        val streamUrl = preferredOpt?.downloadUrl
            ?: mediaItem?.downloadUrls?.firstOrNull()
            ?: sourceUrl
        val lower = streamUrl.lowercase()
        val isAudio = isAudioOnly || (preferredOpt?.isVideo == false) || (!isVideo && preferredOpt == null)
        return SniffedMediaItem(
            id = id,
            url = streamUrl,
            title = title,
            pageUrl = sourceUrl,
            isHls = lower.contains(".m3u8"),
            isDash = lower.contains(".mpd"),
            isVideo = !isAudio,
            sizeBytes = preferredOpt?.fileSizeEstimate,
            quality = preferredOpt?.qualityLabel
                ?: SnifferMetadataResolver.extractQualityFromText("$title $streamUrl"),
            thumbnailUri = thumbnailUri,
        )
    }
}

/**
 * State keseluruhan lembar pratinjau terpadu.
 */
data class UnifiedPreviewSheetState(
    val items: List<PreviewItemState>,
    val isScheduleMode: Boolean = false,
    val isSaveToVault: Boolean = false,
) {
    val selectedCount: Int
        get() = items.count { it.isSelected }

    val totalEstimatedBytes: Long
        get() = items.filter { it.isSelected }.sumOf { item ->
            item.selectedFormat?.fileSizeEstimate ?: 0L
        }
}
