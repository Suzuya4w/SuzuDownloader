package com.suzu.downloader.scraper

import com.suzu.downloader.data.model.MediaItem
import com.suzu.downloader.data.network.NetworkClientProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.jsoup.Jsoup
import java.io.IOException
import java.util.regex.Pattern

/**
 * Scraper untuk mengekstraksi video dari Facebook (Reels, Watch, Video Posts, Share Links).
 *
 * Menerapkan Anti-Bot Bypass khusus:
 * Menggunakan header User-Agent resmi crawler pratinjau Facebook (facebookexternalhit)
 * dan fallback ke browser Desktop Chrome. Hal ini memicu server Facebook untuk menyajikan
 * tag OpenGraph (og:video) lengkap tanpa mengalihkan pengguna ke halaman login.
 */
class FacebookScraper(
    private val client: OkHttpClient = NetworkClientProvider.defaultClient,
) : MediaScraper {

    companion object {
        const val CRAWLER_USER_AGENT = "facebookexternalhit/1.1 (+http://www.facebook.com/externalhit_uatext.php)"
        const val DESKTOP_USER_AGENT = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Safari/537.36"

        private val FB_ID_PATTERN = Pattern.compile(
            "(?:reel|videos|watch/?\\?v=|share/v/|share/r/)/([a-zA-Z0-9_-]+)",
            Pattern.CASE_INSENSITIVE
        )

        private val HD_URL_PATTERN = Pattern.compile("\"(?:browser_native_hd_url|playable_url_quality_hd)\":\"(https:[^\"]+)\"")
        private val SD_URL_PATTERN = Pattern.compile("\"(?:browser_native_sd_url|playable_url)\":\"(https:[^\"]+)\"")
    }

    override suspend fun extract(url: String): Result<MediaItem> = withContext(Dispatchers.IO) {
        runCatching {
            // Percobaan 1: Menggunakan User-Agent facebookexternalhit untuk membypass login wall
            var html = fetchHtml(url, CRAWLER_USER_AGENT)
            var parseResult = parseHtml(html, url)

            // Percobaan 2: Fallback ke User-Agent Desktop jika percobaan pertama belum menemukan video
            if (parseResult.isFailure) {
                try {
                    html = fetchHtml(url, DESKTOP_USER_AGENT)
                    parseResult = parseHtml(html, url)
                } catch (_: Exception) {
                }
            }

            parseResult.getOrThrow()
        }
    }

    private fun fetchHtml(url: String, userAgent: String): String {
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", userAgent)
            .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,image/avif,image/webp,*/*;q=0.8")
            .header("Accept-Language", "en-US,en;q=0.9")
            .header("Sec-Fetch-Mode", "navigate")
            .build()

        return client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                throw IOException("Gagal mengakses tautan Facebook, HTTP kode: ${response.code}")
            }
            response.body?.string().orEmpty()
        }
    }

    /**
     * Mem-parsing string HTML Facebook untuk mengekstrak direct URL video MP4.
     * Dibuat terpisah agar dapat diuji secara terisolasi via Unit Test.
     */
    fun parseHtml(html: String, originalUrl: String): Result<MediaItem> {
        val doc = Jsoup.parse(html)

        // 1. Coba ekstraksi dari OpenGraph video tags
        var videoUrl = doc.selectFirst("meta[property=og:video]")?.attr("content")?.takeIf { it.isNotBlank() }
            ?: doc.selectFirst("meta[property=og:video:secure_url]")?.attr("content")?.takeIf { it.isNotBlank() }
            ?: doc.selectFirst("meta[property=og:video:url]")?.attr("content")?.takeIf { it.isNotBlank() }
            ?: doc.selectFirst("meta[property=twitter:player:stream]")?.attr("content")?.takeIf { it.isNotBlank() }

        // 2. Jika belum ditemukan, cari dari JSON embedded script (HD atau SD URL)
        if (videoUrl.isNullOrBlank()) {
            val hdMatcher = HD_URL_PATTERN.matcher(html)
            if (hdMatcher.find()) {
                videoUrl = unescapeJsonUrl(hdMatcher.group(1).orEmpty())
            } else {
                val sdMatcher = SD_URL_PATTERN.matcher(html)
                if (sdMatcher.find()) {
                    videoUrl = unescapeJsonUrl(sdMatcher.group(1).orEmpty())
                }
            }
        }

        if (videoUrl.isNullOrBlank()) {
            return Result.failure(
                IOException("Gagal menemukan tautan video Facebook. Konten mungkin bersifat private atau memerlukan login.")
            )
        }

        // 3. Ekstrak gambar sampul/thumbnail
        val imageUrl = doc.selectFirst("meta[property=og:image]")?.attr("content")
            ?: doc.selectFirst("meta[property=og:image:secure_url]")?.attr("content")

        // 4. Ekstrak judul dan ID video untuk nama file
        val rawTitle = doc.selectFirst("meta[property=og:title]")?.attr("content")
            ?: doc.title()
            ?: "Facebook_Video"

        val matcher = FB_ID_PATTERN.matcher(originalUrl)
        val videoId = if (matcher.find()) matcher.group(1) ?: "${System.currentTimeMillis()}" else "${System.currentTimeMillis()}"

        val safeTitlePrefix = rawTitle
            .replace(Regex("[^a-zA-Z0-9]"), "_")
            .trim('_')
            .take(30)
            .ifBlank { "Video" }

        val fileName = "Suzu_FB_${safeTitlePrefix}_${videoId}.mp4"

        return Result.success(
            MediaItem(
                title = fileName,
                downloadUrls = listOf(videoUrl),
                isVideo = true,
                sourcePlatform = "Facebook",
                thumbnailUri = imageUrl,
            )
        )
    }

    private fun unescapeJsonUrl(escapedUrl: String): String {
        return escapedUrl
            .replace("\\/", "/")
            .replace("\\u0025", "%")
            .replace("&amp;", "&")
    }
}
