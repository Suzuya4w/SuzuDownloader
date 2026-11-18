package com.suzu.downloader.scraper

import com.suzu.downloader.data.model.MediaItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.URI

/**
 * Scraper untuk tautan langsung (Direct Link file download).
 * Mengekstrak nama file dan menentukan tipe konten (video/dokumen/arsip).
 */
class DirectLinkScraper : MediaScraper {

    override suspend fun extract(url: String): Result<MediaItem> = withContext(Dispatchers.Default) {
        runCatching {
            val trimmed = url.trim()
            val uri = URI(trimmed)
            val path = uri.path ?: ""
            val rawFileName = path.substringAfterLast('/').takeIf { it.isNotBlank() }
                ?: "download_${System.currentTimeMillis()}"

            // Bersihkan query string jika ada pada nama file
            val cleanFileName = rawFileName.substringBefore('?')
            val lower = cleanFileName.lowercase()

            val isVideo = lower.endsWith(".mp4") ||
                    lower.endsWith(".mkv") ||
                    lower.endsWith(".webm") ||
                    lower.endsWith(".mov") ||
                    lower.endsWith(".avi")

            val title = if (cleanFileName.contains('.')) {
                cleanFileName
            } else {
                "${cleanFileName}_${System.currentTimeMillis()}"
            }

            MediaItem(
                title = title,
                downloadUrls = listOf(trimmed),
                isVideo = isVideo,
                sourcePlatform = "DirectLink",
                thumbnailUri = null,
            )
        }
    }
}
