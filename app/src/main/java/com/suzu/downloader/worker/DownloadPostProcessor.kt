package com.suzu.downloader.worker

import android.content.Context
import com.suzu.downloader.R
import com.suzu.downloader.data.model.MediaItem
import com.suzu.downloader.util.FileNameFormatter
import org.json.JSONObject
import java.io.File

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

        val isAudio = matchedOption.ext in listOf("mp3", "m4a", "ogg") || !matchedOption.isVideo
        val ext = if (matchedOption.ext.isNotBlank()) ".${matchedOption.ext}" else if (isAudio) ".mp3" else ".mp4"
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

    fun applyAudioOnlyOverride(mediaItem: MediaItem, isAudioOnly: Boolean): MediaItem {
        if (!isAudioOnly || mediaItem.audioUrl.isNullOrBlank()) return mediaItem
        val audioTitle = if (mediaItem.title.contains('.')) {
            mediaItem.title.substringBeforeLast('.') + ".mp3"
        } else {
            "${mediaItem.title}.mp3"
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

    /**
     * Memvalidasi file hasil unduhan tidak kosong, tidak korup (< 1KB), dan bukan halaman web HTML.
     * Mengembalikan pesan error jika tidak valid, atau null jika file valid.
     */
    fun validateDownloadedFile(tempFile: File, context: Context? = null): String? {
        if (!tempFile.exists() || tempFile.length() < 1024) {
            val size = if (tempFile.exists()) tempFile.length() else 0L
            return context?.getString(R.string.error_downloaded_file_corrupt, size)
                ?: "Downloaded file is invalid or corrupt ($size B)"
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
}
