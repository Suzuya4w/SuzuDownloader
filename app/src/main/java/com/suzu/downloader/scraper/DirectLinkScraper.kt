package com.suzu.downloader.scraper

import com.suzu.downloader.data.model.MediaItem
import com.suzu.downloader.data.network.NetworkClientProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.jsoup.Jsoup
import java.net.URI

/**
 * Scraper untuk tautan langsung (Direct Link file download).
 * Mengekstrak nama file dan menentukan tipe konten (video/dokumen/arsip).
 *
 * Jika URL tidak memiliki ekstensi file langsung dan mengarah ke laman web yang
 * memuat video (OpenGraph / HTML5 video), scraper ini otomatis mengekstrak URL raw video
 * guna mencegah terunduhnya dokumen HTML semata.
 */
class DirectLinkScraper(
    private val client: OkHttpClient = NetworkClientProvider.defaultClient,
) : MediaScraper {

    companion object {
        private val KNOWN_EXTENSIONS = setOf(
            "mp4", "mkv", "webm", "mov", "avi", "3gp", "flv", "m4v",
            "mp3", "wav", "m4a", "aac", "ogg", "flac",
            "jpg", "jpeg", "png", "webp", "gif", "svg",
            "pdf", "zip", "rar", "7z", "tar", "gz", "apk", "exe", "iso", "bin",
            "m3u8"
        )
    }

    override suspend fun extract(url: String): Result<MediaItem> = withContext(Dispatchers.IO) {
        runCatching {
            val trimmed = url.trim()
            val uri = URI(trimmed)
            val path = uri.path ?: ""
            val rawFileName = path.substringAfterLast('/').takeIf { it.isNotBlank() }
                ?: "download_${System.currentTimeMillis()}"

            val cleanFileName = rawFileName.substringBefore('?')
            val extension = cleanFileName.substringAfterLast('.', "").lowercase()

            val isHls = extension == "m3u8" || trimmed.contains(".m3u8", ignoreCase = true)
            val hasDirectExtension = KNOWN_EXTENSIONS.contains(extension) || isHls

            // Jika URL adalah tautan direct ke file yang jelas ekstensinya atau stream HLS
            if (hasDirectExtension) {
                val isVideo = isHls || extension in setOf("mp4", "mkv", "webm", "mov", "avi", "3gp", "m4v")
                val finalName = if (isHls) {
                    cleanFileName.substringBeforeLast('.') + ".mp4"
                } else cleanFileName
                return@runCatching MediaItem(
                    title = finalName,
                    downloadUrls = listOf(trimmed),
                    isVideo = isVideo,
                    sourcePlatform = "DirectLink",
                    thumbnailUri = null,
                )
            }

            // Jika URL tidak memiliki ekstensi file langsung, periksa apakah laman berisi video (OpenGraph)
            var extractedVideoUrl: String? = null
            var ogTitle: String? = null
            var ogImage: String? = null

            try {
                val request = Request.Builder()
                    .url(trimmed)
                    .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
                    .build()

                client.newCall(request).execute().use { response ->
                    val contentType = response.header("Content-Type")?.lowercase().orEmpty()
                    if (response.isSuccessful && contentType.contains("text/html")) {
                        val html = response.body?.string().orEmpty()
                        val doc = Jsoup.parse(html)

                        extractedVideoUrl = doc.selectFirst("meta[property=og:video]")?.attr("content")?.takeIf { it.isNotBlank() }
                            ?: doc.selectFirst("meta[property=og:video:url]")?.attr("content")?.takeIf { it.isNotBlank() }
                            ?: doc.selectFirst("meta[property=og:video:secure_url]")?.attr("content")?.takeIf { it.isNotBlank() }
                            ?: doc.selectFirst("meta[property=twitter:player:stream]")?.attr("content")?.takeIf { it.isNotBlank() }
                            ?: doc.selectFirst("video source")?.attr("src")?.takeIf { it.isNotBlank() }
                            ?: doc.selectFirst("video")?.attr("src")?.takeIf { it.isNotBlank() }

                        ogTitle = doc.selectFirst("meta[property=og:title]")?.attr("content")
                            ?: doc.title()
                        ogImage = doc.selectFirst("meta[property=og:image]")?.attr("content")
                    }
                }
            } catch (_: Exception) {
                // Abaikan jika bukan laman web HTML atau koneksi gagal
            }

            if (!extractedVideoUrl.isNullOrBlank()) {
                val safeTitle = (ogTitle ?: "Video")
                    .replace(Regex("[^a-zA-Z0-9]"), "_")
                    .trim('_')
                    .take(30)
                    .ifBlank { "Direct_Video" }
                val title = "Suzu_${safeTitle}_${System.currentTimeMillis()}.mp4"

                return@runCatching MediaItem(
                    title = title,
                    downloadUrls = listOf(extractedVideoUrl!!),
                    isVideo = true,
                    sourcePlatform = "DirectLink",
                    thumbnailUri = ogImage,
                )
            }

            // Fallback untuk direct file tanpa ekstensi yang dikenal
            val fallbackTitle = if (cleanFileName.contains('.')) {
                cleanFileName
            } else {
                "${cleanFileName}_${System.currentTimeMillis()}"
            }

            MediaItem(
                title = fallbackTitle,
                downloadUrls = listOf(trimmed),
                isVideo = false,
                sourcePlatform = "DirectLink",
                thumbnailUri = null,
            )
        }
    }
}
