package com.suzu.downloader.worker

import android.content.Context
import android.os.Build
import com.suzu.downloader.R
import com.suzu.downloader.data.model.MediaFormatOption
import com.suzu.downloader.data.model.MediaItem
import com.suzu.downloader.util.FileNameFormatter
import org.json.JSONObject
import java.io.File
import java.net.URLDecoder

/**
 * Helper pemrosesan format, penamaan berkas, header HTTP, dan validasi pasca-unduh untuk DownloadWorker.
 */
object DownloadPostProcessor {

    fun parseRequestHeaders(headersJson: String?): Map<String, String>? {
        if (headersJson.isNullOrBlank()) return null
        return try {
            val jsonObj = JSONObject(headersJson)
            val map = mutableMapOf<String, String>()
            val keys = jsonObj.keys()
            while (keys.hasNext()) {
                val key = keys.next()
                map[key] = jsonObj.optString(key)
            }
            map
        } catch (_: Exception) {
            null
        }
    }

    fun applyPreferredQuality(
        rawMediaItem: MediaItem,
        preferredQuality: String?,
        customTitle: String?,
        isAudioOnly: Boolean = false,
    ): MediaItem {
        if (preferredQuality.isNullOrBlank() || rawMediaItem.formatOptions.isEmpty()) {
            return rawMediaItem
        }
        val matchedOption = rawMediaItem.formatOptions.firstOrNull {
            it.id.equals(preferredQuality, ignoreCase = true) ||
                it.qualityLabel.equals(preferredQuality, ignoreCase = true) ||
                it.label.contains(preferredQuality, ignoreCase = true)
        } ?: return rawMediaItem

        val isAudio = matchedOption.ext.lowercase() in setOf("mp3", "m4a", "ogg", "opus", "flac", "wav", "aac") || !matchedOption.isVideo
        val ext = if (matchedOption.ext.isNotBlank()) ".${matchedOption.ext}" else if (isAudio) ".m4a" else ".mp4"
        val resolvedTitle = if (rawMediaItem.title.contains('.')) {
            rawMediaItem.title.substringBeforeLast('.') + ext
        } else {
            "${rawMediaItem.title}$ext"
        }
        return rawMediaItem.copy(
            title = customTitle ?: resolvedTitle,
            downloadUrls = listOf(matchedOption.downloadUrl),
            isVideo = !isAudio,
            audioUrl = if (!isAudio && !isAudioOnly && !matchedOption.requiresAudioMux) null else rawMediaItem.audioUrl,
        )
    }

    /**
     * Menentukan ekstensi berkas audio yang sesuai berdasarkan opsi format atau petunjuk URL/MIME,
     * menghindari pemaksaan ekstensi `.mp3` pada stream M4A/AAC atau Opus/WebM.
     */
    fun resolveAudioExtension(
        audioUrl: String,
        formatOptions: List<MediaFormatOption> = emptyList(),
        defaultExt: String = "m4a",
    ): String {
        val matchedOpt = formatOptions.firstOrNull { !it.isVideo && it.downloadUrl == audioUrl && it.ext.isNotBlank() }
        if (matchedOpt != null) {
            return matchedOpt.ext.lowercase()
        }

        val cleanPath = audioUrl.substringBefore('?').substringBefore('#').lowercase()
        val pathExt = cleanPath.substringAfterLast('.', "")
        when (pathExt) {
            "mp3" -> return "mp3"
            "m4a", "mp4" -> return "m4a"
            "aac" -> return "aac"
            "ogg" -> return "ogg"
            "opus" -> return "opus"
            "flac" -> return "flac"
            "wav" -> return "wav"
            "webm" -> return "opus"
        }

        val decodedUrl = try {
            URLDecoder.decode(audioUrl, "UTF-8").lowercase()
        } catch (_: Exception) {
            audioUrl.lowercase()
        }
        return when {
            decodedUrl.contains("mime=audio/mpeg") || decodedUrl.contains("mime=audio/mp3") -> "mp3"
            decodedUrl.contains("mime=audio/mp4") || decodedUrl.contains("mime=audio/aac") -> "m4a"
            decodedUrl.contains("mime=audio/ogg") -> "ogg"
            decodedUrl.contains("mime=audio/webm") || decodedUrl.contains("mime=audio/opus") -> "opus"
            decodedUrl.contains("mime=audio/flac") -> "flac"
            decodedUrl.contains("mime=audio/wav") -> "wav"
            else -> defaultExt
        }
    }

    fun applyAudioOnlyOverride(mediaItem: MediaItem, isAudioOnly: Boolean): MediaItem {
        if (!isAudioOnly || mediaItem.audioUrl.isNullOrBlank()) return mediaItem
        val resolvedExt = resolveAudioExtension(
            audioUrl = mediaItem.audioUrl,
            formatOptions = mediaItem.formatOptions,
            defaultExt = "m4a",
        )
        val audioTitle = if (mediaItem.title.contains('.')) {
            mediaItem.title.substringBeforeLast('.') + ".$resolvedExt"
        } else {
            "${mediaItem.title}.$resolvedExt"
        }
        return MediaItem(
            title = audioTitle,
            downloadUrls = listOf(mediaItem.audioUrl),
            isVideo = false,
            sourcePlatform = mediaItem.sourcePlatform,
            thumbnailUri = mediaItem.thumbnailUri,
            author = mediaItem.author,
        )
    }

    fun applyNamingTemplate(
        mediaItem: MediaItem,
        customTitle: String?,
        isAudioOnly: Boolean,
        platformDisplayName: String,
        preferredQuality: String?,
        namingTemplate: String,
    ): MediaItem {
        return if (customTitle.isNullOrBlank()) {
            val rawExt = mediaItem.title.substringAfterLast('.', if (mediaItem.isVideo) "mp4" else "jpg")
            val formatted = FileNameFormatter.format(
                template = namingTemplate,
                title = mediaItem.title,
                platform = platformDisplayName,
                author = mediaItem.author,
                quality = preferredQuality,
                ext = rawExt,
            )
            mediaItem.copy(title = formatted)
        } else {
            val titleWithExt = if (!customTitle.contains('.')) {
                val ext = if (mediaItem.isVideo) "mp4" else if (isAudioOnly) "m4a" else "mp4"
                "$customTitle.$ext"
            } else {
                customTitle
            }
            mediaItem.copy(title = titleWithExt)
        }
    }

    fun isExplicitHtmlTarget(url: String, fileName: String? = null): Boolean {
        val cleanPath = url.substringBefore('?').substringBefore('#').lowercase()
        val cleanName = fileName?.trim()?.lowercase().orEmpty()
        return cleanPath.endsWith(".html") ||
            cleanPath.endsWith(".htm") ||
            cleanPath.endsWith(".xhtml") ||
            cleanName.endsWith(".html") ||
            cleanName.endsWith(".htm") ||
            cleanName.endsWith(".xhtml")
    }

    /**
     * Memvalidasi file hasil unduhan tidak kosong, tidak korup (< 1KB untuk biner/media),
     * dan bukan halaman web HTML kecuali targetnya memang eksplisit file HTML.
     * Mengembalikan pesan error jika tidak valid, atau null jika file valid.
     */
    fun validateDownloadedFile(
        tempFile: File,
        context: Context? = null,
        allowHtml: Boolean = false,
    ): String? {
        val minSizeBytes = if (allowHtml) 1L else 1024L
        if (!tempFile.exists() || tempFile.length() < minSizeBytes) {
            val size = if (tempFile.exists()) tempFile.length() else 0L
            return context?.getString(R.string.error_downloaded_file_corrupt, size)
                ?: "Downloaded file is invalid or corrupt ($size B)"
        }
        if (allowHtml) {
            return null
        }
        val fileHeader = try {
            tempFile.inputStream().use { input ->
                val sample = ByteArray(minOf(128, tempFile.length().toInt()))
                val read = input.read(sample)
                if (read > 0) String(sample, 0, read, Charsets.UTF_8) else ""
            }
        } catch (_: Exception) {
            ""
        }
        if (fileHeader.contains("<html", ignoreCase = true) || fileHeader.contains("<!doctype", ignoreCase = true)) {
            return context?.getString(R.string.error_downloaded_html_page)
                ?: "Downloaded content is an HTML web page, not media."
        }
        return null
    }

    fun detectArchiveOrDocMagicExtension(file: File): String? {
        return try {
            val header = ByteArray(8)
            val read = file.inputStream().use { it.read(header) }
            if (read < 4) return null
            when {
                // RAR ("Rar!")
                header[0] == 0x52.toByte() && header[1] == 0x61.toByte() &&
                    header[2] == 0x72.toByte() && header[3] == 0x21.toByte() -> "rar"
                // ZIP ("PK\x03\x04")
                header[0] == 0x50.toByte() && header[1] == 0x4B.toByte() &&
                    header[2] == 0x03.toByte() && header[3] == 0x04.toByte() -> "zip"
                // 7z ("7z\xBC\xAF\x27\x1C")
                read >= 6 && header[0] == 0x37.toByte() && header[1] == 0x7A.toByte() &&
                    header[2] == 0xBC.toByte() && header[3] == 0xAF.toByte() &&
                    header[4] == 0x27.toByte() && header[5] == 0x1C.toByte() -> "7z"
                // PDF ("%PDF")
                header[0] == 0x25.toByte() && header[1] == 0x50.toByte() &&
                    header[2] == 0x44.toByte() && header[3] == 0x46.toByte() -> "pdf"
                else -> null
            }
        } catch (_: Exception) {
            null
        }
    }

    /**
     * Mendeteksi format kontainer audio sebenarnya melalui magic bytes untuk mencegah ketidakcocokan
     * ekstensi (misalnya stream M4A/Opus yang tersimpan dengan nama `.mp3`).
     */
    fun detectAudioMagicExtension(file: File): String? {
        return try {
            val header = ByteArray(16)
            val read = file.inputStream().use { it.read(header) }
            if (read < 4) return null
            val b0 = header[0].toInt() and 0xFF
            val b1 = header[1].toInt() and 0xFF
            when {
                // ID3 tag ("ID3") atau MPEG Layer III frame sync (b1: 111x x01x)
                (header[0] == 0x49.toByte() && header[1] == 0x44.toByte() && header[2] == 0x33.toByte()) ||
                    (b0 == 0xFF && (b1 and 0xE0) == 0xE0 && (b1 and 0x06) == 0x02) -> "mp3"
                // Ogg container ("OggS")
                header[0] == 0x4F.toByte() && header[1] == 0x67.toByte() &&
                    header[2] == 0x67.toByte() && header[3] == 0x53.toByte() -> "ogg"
                // FLAC ("fLaC")
                header[0] == 0x66.toByte() && header[1] == 0x4C.toByte() &&
                    header[2] == 0x61.toByte() && header[3] == 0x43.toByte() -> "flac"
                // WAV ("RIFF....WAVE")
                read >= 12 && header[0] == 0x52.toByte() && header[1] == 0x49.toByte() &&
                    header[2] == 0x46.toByte() && header[3] == 0x46.toByte() &&
                    header[8] == 0x57.toByte() && header[9] == 0x41.toByte() &&
                    header[10] == 0x56.toByte() && header[11] == 0x45.toByte() -> "wav"
                // EBML / WebM (\x1A\x45\xDF\xA3)
                header[0] == 0x1A.toByte() && header[1] == 0x45.toByte() &&
                    header[2] == 0xDF.toByte() && header[3] == 0xA3.toByte() -> "webm"
                // ISO Base Media / MP4 / M4A ("....ftyp")
                read >= 8 && header[4] == 0x66.toByte() && header[5] == 0x74.toByte() &&
                    header[6] == 0x79.toByte() && header[7] == 0x70.toByte() -> "m4a"
                else -> null
            }
        } catch (_: Exception) {
            null
        }
    }

    fun replaceFileExtension(fileName: String, newExt: String): String {
        val cleanExt = newExt.trimStart('.')
        return if (fileName.contains('.')) {
            "${fileName.substringBeforeLast('.')}.$cleanExt"
        } else {
            "$fileName.$cleanExt"
        }
    }

    /**
     * Mengembalikan ekstensi target Ogg-Opus ("opus" atau "ogg") jika pengguna secara eksplisit
     * memilih format Opus/Ogg dan perangkat mendukung MUXER_OUTPUT_OGG (Android 10+).
     */
    fun resolveRequestedOggOpusExtension(
        displayName: String,
        sdkInt: Int = Build.VERSION.SDK_INT,
    ): String? {
        if (sdkInt < Build.VERSION_CODES.Q) return null
        return when (displayName.substringAfterLast('.', "").lowercase()) {
            "opus" -> "opus"
            "ogg" -> "ogg"
            else -> null
        }
    }

    /**
     * Menerapkan preferensi [LivePhotoDownloadMode] ketika pengguna membagikan / mengunduh
     * postingan TikTok Live Photo secara langsung (tanpa memilih format manual di Preview).
     *
     * Mengembalikan pasangan `(adjustedMediaItem, perSlideCompanionAudioUrls)` agar seluruh
     * slide carousel (slide 1 dan slide 2..N) terproses konsisten sesuai preferensi pengguna.
     */
    fun applyLivePhotoDownloadMode(
        mediaItem: MediaItem,
        mode: com.suzu.downloader.data.preferences.LivePhotoDownloadMode,
    ): Pair<MediaItem, List<String?>> {
        val opts = mediaItem.formatOptions
        if (opts.isEmpty()) return mediaItem to emptyList()

        val allMotionOpt = opts.firstOrNull { it.id == "tiktok_all_motion_photos" }
        val singleMotionOpt = opts.firstOrNull { it.id == "tiktok_motion_photo_1" }
        val allLiveOpt = opts.firstOrNull { it.id == "tiktok_all_live_videos" }
        val singleLiveOpt = opts.firstOrNull { it.id == "tiktok_live_video_1" }
        val isLivePhotoPost = allMotionOpt != null || singleMotionOpt != null || allLiveOpt != null || singleLiveOpt != null
        if (!isLivePhotoPost) return mediaItem to emptyList()

        val musicUrl = opts.firstOrNull { it.id == "tiktok_music" }?.downloadUrl?.takeIf { it.isNotBlank() }
            ?: mediaItem.audioUrl?.takeIf {
                com.suzu.downloader.downloader.MotionPhotoMuxer.unwrapMotionVideoUrl(it) == null && it.isNotBlank()
            }

        val liveVideoUrls: List<String> = when {
            allLiveOpt != null && allLiveOpt.batchUrls.isNotEmpty() -> allLiveOpt.batchUrls
            singleLiveOpt != null -> listOf(singleLiveOpt.downloadUrl)
            else -> mediaItem.downloadUrls
        }

        val baseStem = mediaItem.title.substringBeforeLast('.')
            .removeSuffix("_MP")
            .ifBlank { "LivePhoto" }

        return when (mode) {
            com.suzu.downloader.data.preferences.LivePhotoDownloadMode.MOTION_PHOTO -> {
                val imageUrls = when {
                    allMotionOpt != null && allMotionOpt.batchUrls.isNotEmpty() -> allMotionOpt.batchUrls
                    singleMotionOpt != null -> listOf(singleMotionOpt.downloadUrl)
                    else -> emptyList()
                }
                val companionVideos = when {
                    allMotionOpt != null && allMotionOpt.batchCompanionUrls.isNotEmpty() -> allMotionOpt.batchCompanionUrls
                    singleMotionOpt != null && !singleMotionOpt.companionUrl.isNullOrBlank() -> listOf(singleMotionOpt.companionUrl)
                    else -> emptyList()
                }
                if (imageUrls.isNotEmpty() && companionVideos.size == imageUrls.size) {
                    val wrapped = companionVideos.map {
                        com.suzu.downloader.downloader.MotionPhotoMuxer.wrapMotionVideoUrl(it)
                    }
                    val adjusted = mediaItem.copy(
                        title = "${baseStem}_MP.jpg",
                        downloadUrls = imageUrls,
                        isVideo = false,
                        audioUrl = wrapped.firstOrNull(),
                        isCarousel = imageUrls.size > 1,
                    )
                    adjusted to wrapped
                } else {
                    // Fallback ke video murni jika pasangan gambar+video tidak lengkap
                    val adjusted = mediaItem.copy(
                        title = "$baseStem.mp4",
                        downloadUrls = liveVideoUrls,
                        isVideo = true,
                        audioUrl = null,
                        isCarousel = liveVideoUrls.size > 1,
                    )
                    adjusted to emptyList()
                }
            }

            com.suzu.downloader.data.preferences.LivePhotoDownloadMode.VIDEO_ONLY -> {
                val adjusted = mediaItem.copy(
                    title = "$baseStem.mp4",
                    downloadUrls = liveVideoUrls,
                    isVideo = true,
                    audioUrl = null,
                    isCarousel = liveVideoUrls.size > 1,
                )
                adjusted to emptyList()
            }

            com.suzu.downloader.data.preferences.LivePhotoDownloadMode.VIDEO_WITH_MUSIC -> {
                val perSlideMusic = if (!musicUrl.isNullOrBlank()) {
                    List(liveVideoUrls.size) { musicUrl }
                } else {
                    emptyList()
                }
                val adjusted = mediaItem.copy(
                    title = "$baseStem.mp4",
                    downloadUrls = liveVideoUrls,
                    isVideo = true,
                    audioUrl = musicUrl,
                    isCarousel = liveVideoUrls.size > 1,
                )
                adjusted to perSlideMusic
            }
        }
    }
}
