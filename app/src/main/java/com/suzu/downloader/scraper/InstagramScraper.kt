package com.suzu.downloader.scraper

import com.suzu.downloader.data.model.MediaItem
import com.suzu.downloader.data.network.NetworkClientProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import org.jsoup.Jsoup
import java.io.IOException
import java.util.regex.Pattern

/**
 * Scraper untuk mengekstraksi raw media dari Instagram (Reels, Posts, Carousel).
 */
class InstagramScraper(
    private val client: OkHttpClient = NetworkClientProvider.defaultClient,
) : MediaScraper {

    private val shortcodePattern = Pattern.compile(
        "/(?:p|reel|reels|tv)/([a-zA-Z0-9_-]+)",
        Pattern.CASE_INSENSITIVE
    )

    override suspend fun extract(url: String): Result<MediaItem> = withContext(Dispatchers.IO) {
        runCatching {
            val matcher = shortcodePattern.matcher(url)
            val shortcode = if (matcher.find()) matcher.group(1) ?: "IG_${System.currentTimeMillis()}" else "IG_${System.currentTimeMillis()}"

            // 1. Coba ekstraksi dari halaman embed Instagram (lebih stabil & tidak memerlukan login)
            val embedUrl = "https://www.instagram.com/p/$shortcode/embed/captioned/"
            val embedRequest = Request.Builder()
                .url(embedUrl)
                .header("Referer", "https://www.instagram.com/")
                .build()

            var videoUrl: String? = null
            var imageUrl: String? = null

            try {
                client.newCall(embedRequest).execute().use { response ->
                    if (response.isSuccessful) {
                        val html = response.body?.string().orEmpty()
                        val doc = Jsoup.parse(html)

                        // Cari tag video HTML5
                        val videoElement = doc.selectFirst("video.EmbeddedMediaVideo, video")
                        videoUrl = videoElement?.attr("src")?.takeIf { it.isNotBlank() }

                        // Cari gambar thumbnail / cover
                        val imageElement = doc.selectFirst("img.EmbeddedMediaImage, img")
                        imageUrl = imageElement?.attr("src")?.takeIf { it.isNotBlank() }
                    }
                }
            } catch (_: Exception) {
                // Lanjut ke fallback jika embed gagal
            }

            // 2. Jika belum menemukan video, coba fallback ke URL asli dengan User-Agent mobile
            if (videoUrl == null) {
                val originalRequest = Request.Builder()
                    .url(url)
                    .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
                    .build()

                client.newCall(originalRequest).execute().use { response ->
                    if (response.isSuccessful) {
                        val html = response.body?.string().orEmpty()
                        val doc = Jsoup.parse(html)

                        // Meta tags OpenGraph
                        val ogVideo = doc.selectFirst("meta[property=og:video], meta[property=og:video:secure_url]")?.attr("content")
                        val ogImage = doc.selectFirst("meta[property=og:image], meta[property=og:image:secure_url]")?.attr("content")

                        if (!ogVideo.isNullOrBlank()) videoUrl = ogVideo
                        if (!ogImage.isNullOrBlank()) imageUrl = ogImage

                        // JSON-LD schema
                        if (videoUrl == null) {
                            val jsonLd = doc.selectFirst("script[type=application/ld+json]")?.data()
                            if (!jsonLd.isNullOrBlank()) {
                                try {
                                    val json = JSONObject(jsonLd)
                                    if (json.has("video")) {
                                        val vObj = json.getJSONObject("video")
                                        videoUrl = vObj.optString("contentUrl").takeIf { it.isNotBlank() }
                                    }
                                } catch (_: Exception) {
                                }
                            }
                        }
                    }
                }
            }

            val finalDownloadUrl = videoUrl ?: imageUrl
                ?: throw IOException("Gagal mengekstrak media Instagram. Akun mungkin bersifat private atau link tidak valid.")

            val isVideo = videoUrl != null
            val extension = if (isVideo) "mp4" else "jpg"
            val title = "Suzu_Instagram_${shortcode}_${System.currentTimeMillis()}.$extension"

            MediaItem(
                title = title,
                downloadUrls = listOf(finalDownloadUrl),
                isVideo = isVideo,
                sourcePlatform = "Instagram",
                thumbnailUri = imageUrl,
            )
        }
    }
}
