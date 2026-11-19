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
 * Scraper untuk mengekstraksi video TikTok (tanpa watermark & kualitas maksimal HD)
 * serta mendukung unduhan multi-foto untuk konten Slideshow / Photo Mode.
 */
class TikTokScraper(
    private val client: OkHttpClient = NetworkClientProvider.defaultClient,
) : MediaScraper {

    companion object {
        private val VIDEO_ID_PATTERN = Pattern.compile("(?:video|photo|v)/([0-9]+)")
    }

    override suspend fun extract(url: String): Result<MediaItem> = withContext(Dispatchers.IO) {
        runCatching {
            if (url.contains("/music/", ignoreCase = true)) {
                throw IOException("TIKTOK_MUSIC_PAGE")
            }

            var result: Result<MediaItem>? = null

            // 1. Ekstraksi via API TikWM (mendukung video HD & slideshow foto tanpa watermark)
            try {
                val apiUrl = "https://www.tikwm.com/api/?url=${java.net.URLEncoder.encode(url, "UTF-8")}"
                val apiRequest = Request.Builder()
                    .url(apiUrl)
                    .header("Accept", "application/json")
                    .header("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36")
                    .build()

                client.newCall(apiRequest).execute().use { response ->
                    if (response.isSuccessful) {
                        val body = response.body?.string().orEmpty()
                        val parsed = parseTikWmJson(body, url)
                        if (parsed.isSuccess) {
                            result = parsed
                        }
                    }
                }
            } catch (_: Exception) {
            }

            if (result != null && result!!.isSuccess) {
                return@runCatching result!!.getOrThrow()
            }

            // 2. Fallback: Ekstraksi langsung dari HTML TikTok jika API eksternal gagal
            val pageRequest = Request.Builder()
                .url(url)
                .header("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Safari/537.36")
                .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
                .header("Accept-Language", "en-US,en;q=0.9")
                .build()

            client.newCall(pageRequest).execute().use { response ->
                val finalUrl = response.request.url.toString()
                if (finalUrl.contains("/music/", ignoreCase = true)) {
                    throw IOException("TIKTOK_MUSIC_PAGE")
                }
                if (!response.isSuccessful) {
                    throw IOException("Gagal mengakses TikTok, HTTP kode: ${response.code}")
                }
                val html = response.body?.string().orEmpty()
                parseHtml(html, url).getOrThrow()
            }
        }
    }

    /**
     * Mem-parsing response JSON dari endpoint TikWM.
     * Terisolasi dari panggilan HTTP agar dapat diuji via Unit Test.
     */
    fun parseTikWmJson(jsonString: String, originalUrl: String): Result<MediaItem> {
        val json = JSONObject(jsonString)
        if (json.optInt("code", -1) != 0) {
            val msg = json.optString("msg", "API response error")
            return Result.failure(IOException("Gagal mengambil data TikTok: $msg"))
        }

        val data = json.getJSONObject("data")
        val videoId = data.optString("id").takeIf { it.isNotBlank() }
            ?: extractIdFromUrl(originalUrl)
            ?: "${System.currentTimeMillis()}"
        val coverUrl = data.optString("cover").takeIf { it.isNotBlank() }

        // A. Cek apakah konten berupa Slideshow / Photo Mode
        val imagesArray = data.optJSONArray("images")
        if (imagesArray != null && imagesArray.length() > 0) {
            val imageUrls = mutableListOf<String>()
            for (i in 0 until imagesArray.length()) {
                val imgUrl = imagesArray.optString(i)
                if (imgUrl.isNotBlank()) {
                    imageUrls.add(imgUrl)
                }
            }
            if (imageUrls.isNotEmpty()) {
                val title = "Suzu_TikTok_Photo_${videoId}_${System.currentTimeMillis()}.jpg"
                return Result.success(
                    MediaItem(
                        title = title,
                        downloadUrls = imageUrls,
                        isVideo = false,
                        sourcePlatform = "TikTok",
                        thumbnailUri = coverUrl ?: imageUrls.firstOrNull(),
                    )
                )
            }
        }

        // B. Konten Video Standar (Maksimal: Prioritaskan 'hdplay', lalu 'play', lalu 'wmplay')
        val videoUrl = data.optString("hdplay").takeIf { it.isNotBlank() }
            ?: data.optString("play").takeIf { it.isNotBlank() }
            ?: data.optString("wmplay").takeIf { it.isNotBlank() }

        if (videoUrl.isNullOrBlank()) {
            return Result.failure(IOException("Tidak ditemukan URL video TikTok yang valid."))
        }

        val musicUrl = data.optString("music").takeIf { it.isNotBlank() }

        val title = "Suzu_TikTok_${videoId}_${System.currentTimeMillis()}.mp4"
        return Result.success(
            MediaItem(
                title = title,
                downloadUrls = listOf(videoUrl),
                isVideo = true,
                sourcePlatform = "TikTok",
                thumbnailUri = coverUrl,
                audioUrl = musicUrl,
            )
        )
    }

    /**
     * Mem-parsing string HTML TikTok untuk ekstraksi video fallback.
     */
    fun parseHtml(html: String, originalUrl: String): Result<MediaItem> {
        val doc = Jsoup.parse(html)
        val videoId = extractIdFromUrl(originalUrl) ?: "${System.currentTimeMillis()}"

        val ogVideo = doc.selectFirst("meta[property=og:video], meta[property=og:video:url]")?.attr("content")
        val ogImage = doc.selectFirst("meta[property=og:image]")?.attr("content")

        if (ogVideo.isNullOrBlank()) {
            return Result.failure(IOException("Gagal menemukan media di halaman TikTok."))
        }

        val title = "Suzu_TikTok_${videoId}_${System.currentTimeMillis()}.mp4"
        return Result.success(
            MediaItem(
                title = title,
                downloadUrls = listOf(ogVideo),
                isVideo = true,
                sourcePlatform = "TikTok",
                thumbnailUri = ogImage,
            )
        )
    }

    private fun extractIdFromUrl(url: String): String? {
        val matcher = VIDEO_ID_PATTERN.matcher(url)
        return if (matcher.find()) matcher.group(1) else null
    }
}
