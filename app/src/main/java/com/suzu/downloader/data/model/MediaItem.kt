package com.suzu.downloader.data.model

/**
 * Pilihan format / resolusi unduhan spesifik (misal HD 1080p, SD 720p, Audio MP3).
 */
data class MediaFormatOption(
    val id: String,
    val label: String,
    val downloadUrl: String,
    val isVideo: Boolean = true,
    val qualityLabel: String? = null,
    val fileSizeEstimate: Long? = null,
    val ext: String = "mp4",
    val requiresAudioMux: Boolean = false,
    val itag: Int? = null,
    val companionUrl: String? = null,
    val batchUrls: List<String> = emptyList(),
    val batchCompanionUrls: List<String> = emptyList(),
)

/**
 * Representasi seragam hasil ekstraksi media baik dari media sosial maupun tautan langsung.
 *
 * @property title Nama unik file atau judul postingan
 * @property downloadUrls Daftar URL direct (.mp4, .jpg, atau direct file link). Mendukung single & carousel/batch
 * @property isVideo True jika media berupa video, False jika foto atau dokumen
 * @property sourcePlatform Sumber platform ("Instagram", "TikTok", "X", "DirectLink")
 * @property thumbnailUri URL gambar pratonton/thumbnail jika tersedia
 * @property audioUrl URL direct audio jika tersedia langsung dari platform
 * @property formatOptions Daftar opsi kualitas/resolusi yang dapat dipilih pengguna
 * @property isCarousel True jika postingan berupa carousel multi-slide (Instagram / TikTok Photo)
 * @property sourceUrl Tautan sumber asli dari halaman/postingan media
 * @property author Nama pembuat konten / author / channel jika tersedia
 */
data class MediaItem(
    val title: String,
    val downloadUrls: List<String>,
    val isVideo: Boolean,
    val sourcePlatform: String,
    val thumbnailUri: String? = null,
    val audioUrl: String? = null,
    val formatOptions: List<MediaFormatOption> = emptyList(),
    val isCarousel: Boolean = false,
    val sourceUrl: String? = null,
    val author: String? = null,
    val customHeaders: Map<String, String> = emptyMap(),
)
