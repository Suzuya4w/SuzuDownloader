package com.suzu.downloader.data.model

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
)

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
