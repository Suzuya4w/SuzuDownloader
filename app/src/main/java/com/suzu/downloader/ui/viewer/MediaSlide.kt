package com.suzu.downloader.ui.viewer

/**
 * Model data untuk setiap slide media di dalam In-App Media Viewer.
 */
data class MediaSlide(
    val id: Long,
    val fileName: String,
    val mediaUri: String,
    val isVideo: Boolean,
    val thumbnailUri: String? = null,
    val platform: String? = null,
    val sourceUrl: String? = null,
    val timestamp: Long = 0L,
    val fileSize: Long = 0L,
    val isVault: Boolean = false,
)
