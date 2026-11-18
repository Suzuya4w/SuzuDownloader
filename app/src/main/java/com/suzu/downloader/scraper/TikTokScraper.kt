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
 * Scraper untuk mengekstraksi video TikTok tanpa watermark.
 */
class TikTokScraper(
    private val client: OkHttpClient = NetworkClientProvider.defaultClient,
) : MediaScraper {

    private val videoIdPattern = Pattern.compile("video/([0-9]+)")

    override suspend fun extract(url: String): Result<MediaItem> = withContext(Dispatchers.IO) {
        runCatching {
            // 1. Ekstrak video via endpoint API publik TikWM (tanpa watermark & andal)
            var videoUrl: String? = null
            var coverUrl: String? = null
            var videoId = "video_${System.currentTimeMillis()}"

            val apiUrl = "https://www.tikwm.com/api/?url=${java.net.URLEncoder.encode(url, "UTF-8")}"
            val apiRequest = Request.Builder()
                .url(apiUrl)
                .header("Accept", "application/json")
                .build()

            try {
                client.newCall(apiRequest).execute().use { response ->
                    if (response.isSuccessful) {
                        val body = response.body?.string().orEmpty()
                        val json = JSONObject(body)
                        if (json.optInt("code", -1) == 0) {
                            val data = json.getJSONObject("data")
                            // Preferensi "play" (tanpa watermark) atau "hdplay"
                            videoUrl = data.optString("play").takeIf { it.isNotBlank() }
                                ?: data.optString("wmplay").takeIf { it.isNotBlank() }
                            coverUrl = data.optString("cover").takeIf { it.isNotBlank() }
                            videoId = data.optString("id").takeIf { it.isNotBlank() } ?: videoId
                        }
                    }
                }
            } catch (_: Exception) {
                // Lanjut ke fallback jika API eksternal gagal
            }

            // 2. Fallback: Ekstraksi langsung dari HTML TikTok
            if (videoUrl == null) {
                val pageRequest = Request.Builder()
                    .url(url)
                    .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
                    .build()

                client.newCall(pageRequest).execute().use { response ->
                    if (response.isSuccessful) {
                        val html = response.body?.string().orEmpty()
                        val doc = Jsoup.parse(html)

                        // Cari dari OpenGraph
                        val ogVideo = doc.selectFirst("meta[property=og:video], meta[property=og:video:url]")?.attr("content")
                        val ogImage = doc.selectFirst("meta[property=og:image]")?.attr("content")

                        if (!ogVideo.isNullOrBlank()) videoUrl = ogVideo
                        if (!ogImage.isNullOrBlank()) coverUrl = ogImage

                        val matcher = videoIdPattern.matcher(url)
                        if (matcher.find()) {
                            videoId = matcher.group(1) ?: videoId
                        }
                    }
                }
            }

            val finalVideoUrl = videoUrl
                ?: throw IOException("Gagal mengekstrak video TikTok. Pastikan tautan valid dan video bersifat publik.")

            val title = "Suzu_TikTok_${videoId}_${System.currentTimeMillis()}.mp4"

            MediaItem(
                title = title,
                downloadUrls = listOf(finalVideoUrl),
                isVideo = true,
                sourcePlatform = "TikTok",
                thumbnailUri = coverUrl,
            )
        }
    }
}
