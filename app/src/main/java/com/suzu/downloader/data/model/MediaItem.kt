package com.suzu.downloader.data.model

/**
 * Representasi seragam hasil ekstraksi media baik dari media sosial maupun tautan langsung.
 *
 * @property title Nama unik file atau judul postingan
 * @property downloadUrls Daftar URL direct (.mp4, .jpg, atau direct file link). Mendukung single & carousel/batch
 * @property isVideo True jika media berupa video, False jika foto atau dokumen
 * @property sourcePlatform Sumber platform ("Instagram", "TikTok", "X", "DirectLink")
 * @property thumbnailUri URL gambar pratonton/thumbnail jika tersedia
 */
data class MediaItem(
    val title: String,
    val downloadUrls: List<String>,
    val isVideo: Boolean,
    val sourcePlatform: String,
    val thumbnailUri: String? = null,
    val audioUrl: String? = null,
)
