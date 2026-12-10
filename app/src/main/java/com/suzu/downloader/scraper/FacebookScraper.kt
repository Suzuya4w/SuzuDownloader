package com.suzu.downloader.scraper

import com.suzu.downloader.R
import com.suzu.downloader.ui.util.AppStrings

import com.suzu.downloader.data.model.MediaFormatOption
import com.suzu.downloader.data.model.MediaItem
import com.suzu.downloader.data.network.NetworkClientProvider
import com.suzu.downloader.data.repository.CookieStorageRepository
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
 * Menerapkan Anti-Bot & Link Sanitization:
 * - Menggunakan Desktop User-Agent sebagai prioritas utama (menyajikan video fbcdn.net utuh)
 * - Memvalidasi URL direct video stream agar terhindar dari crawler redirect page (lookaside.fbsbx.com)
 *   yang menyebabkan file terunduh hanya berukuran 302 bytes (HTML redirect) dan corrupt.
 */
class FacebookScraper(
    private val client: OkHttpClient = NetworkClientProvider.defaultClient,
    private val cookieProvider: () -> String? = {
        CookieStorageRepository.getSavedCookie(CookieStorageRepository.PLATFORM_FACEBOOK)
    },
) : MediaScraper {

    companion object {
        const val DESKTOP_USER_AGENT = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Safari/537.36"
        const val MOBILE_USER_AGENT = "Mozilla/5.0 (Linux; Android 14; Pixel 8 Pro Build/UD1A.231105.004) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.6367.113 Mobile Safari/537.36"
        const val CRAWLER_USER_AGENT = "facebookexternalhit/1.1 (+http://www.facebook.com/externalhit_uatext.php)"

        val FB_ID_PATTERN = Pattern.compile(
            "(?:reel/|reels/|videos/|share/v/|share/r/|watch/?\\?v=)([a-zA-Z0-9_-]+)",
            Pattern.CASE_INSENSITIVE
        )

        private val HD_URL_PATTERN = Pattern.compile("\"(?:browser_native_hd_url|playable_url_quality_hd)\"\\s*:\\s*\"(https:[^\"]+)\"")
        private val SD_URL_PATTERN = Pattern.compile("\"(?:browser_native_sd_url|playable_url)\"\\s*:\\s*\"(https:[^\"]+)\"")
        private val BASE_URL_PATTERN = Pattern.compile("\"base_url\"\\s*:\\s*\"(https:[^\"]+)\"")
        private val DIRECT_FBCDN_PATTERN = Pattern.compile("(https:\\\\/\\\\/video[^\"'\\s\\\\]+fbcdn\\.net[^\"'\\s\\\\]+)")

        /**
         * Memvalidasi apakah URL merupakan tautan video stream biner yang valid.
         * Mengeliminasi URL redirect lookaside (yang menghasilkan file 302 bytes corrupt)
         * serta tautan halaman web HTML Facebook.
         */
        fun isValidDirectVideoUrl(url: String): Boolean {
            if (url.isBlank()) return false
            // lookaside.fbsbx.com mengembalikan HTML redirect 302 bytes, bukan konten video
            if (url.contains("lookaside.fbsbx.com", ignoreCase = true)) return false
            if (url.contains("facebook.com/", ignoreCase = true)) {
                val isWebPage = url.contains("/reel/", ignoreCase = true) ||
                        url.contains("/watch", ignoreCase = true) ||
                        url.contains("/videos/", ignoreCase = true) ||
                        url.contains("/v/", ignoreCase = true) ||
                        url.contains("video.php", ignoreCase = true) ||
                        url.contains("/share/", ignoreCase = true) ||
                        url.contains("/login", ignoreCase = true)
                if (isWebPage) return false
            }
            return url.contains("fbcdn.net", ignoreCase = true) ||
                    url.contains(".mp4", ignoreCase = true) ||
                    url.contains("bytestart=", ignoreCase = true)
        }
    }

    override suspend fun extract(url: String): Result<MediaItem> = withContext(Dispatchers.IO) {
        runCatching {
            val cookies = cookieProvider()?.takeIf { it.isNotBlank() }

            // Percobaan 1: Menggunakan Desktop User-Agent (prioritas utama untuk mendapatkan raw stream fbcdn)
            var html = fetchHtml(url, DESKTOP_USER_AGENT, cookies)
            var parseResult = parseHtml(html, url)

            // Percobaan 2: Fallback ke Mobile Chrome jika Desktop belum menemukan URL yang valid
            if (parseResult.isFailure) {
                try {
                    html = fetchHtml(url, MOBILE_USER_AGENT, cookies)
                    parseResult = parseHtml(html, url)
                } catch (_: Exception) {
                }
            }

            // Percobaan 3: Fallback ke Crawler User-Agent (tanpa session cookies pengguna)
            if (parseResult.isFailure) {
                try {
                    html = fetchHtml(url, CRAWLER_USER_AGENT, cookies = null)
                    parseResult = parseHtml(html, url)
                } catch (_: Exception) {
                }
            }

            parseResult.getOrThrow()
        }
    }

    private fun fetchHtml(url: String, userAgent: String, cookies: String? = null): String {
        val requestBuilder = Request.Builder()
            .url(url)
            .header("User-Agent", userAgent)
            .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,image/avif,image/webp,*/*;q=0.8")
            .header("Accept-Language", "en-US,en;q=0.9")
            .header("Sec-Fetch-Mode", "navigate")
            .header("Sec-Fetch-Site", "none")
            .header("Sec-Fetch-Dest", "document")
            .header("Sec-Fetch-User", "?1")

        if (!cookies.isNullOrBlank()) {
            requestBuilder.header("Cookie", cookies)
        }

        return client.newCall(requestBuilder.build()).execute().use { response ->
            if (!response.isSuccessful) {
                throw IOException(AppStrings.get(R.string.err_facebook_http_failed, "Failed to access Facebook link, HTTP code: %d", response.code))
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
        var videoUrl: String? = null
        var hdUrl: String? = null
        var sdUrl: String? = null

        // 1. Prioritaskan JSON embedded script (HD URL lebih diutamakan daripada SD)
        val hdMatcher = HD_URL_PATTERN.matcher(html)
        while (hdMatcher.find()) {
            val candidate = unescapeJsonUrl(hdMatcher.group(1).orEmpty())
            if (isValidDirectVideoUrl(candidate)) {
                hdUrl = candidate
                break
            }
        }

        val sdMatcher = SD_URL_PATTERN.matcher(html)
        while (sdMatcher.find()) {
            val candidate = unescapeJsonUrl(sdMatcher.group(1).orEmpty())
            if (isValidDirectVideoUrl(candidate)) {
                sdUrl = candidate
                break
            }
        }

        videoUrl = hdUrl ?: sdUrl

        // 2. Coba ekstraksi dari OpenGraph video tags (hanya jika berupa direct video URL valid)
        if (videoUrl.isNullOrBlank()) {
            val ogCandidates = listOfNotNull(
                doc.selectFirst("meta[property=og:video]")?.attr("content"),
                doc.selectFirst("meta[property=og:video:secure_url]")?.attr("content"),
                doc.selectFirst("meta[property=og:video:url]")?.attr("content"),
                doc.selectFirst("meta[property=twitter:player:stream]")?.attr("content"),
            )
            for (og in ogCandidates) {
                val cleanOg = unescapeJsonUrl(og.trim())
                if (isValidDirectVideoUrl(cleanOg)) {
                    videoUrl = cleanOg
                    break
                }
            }
        }

        // 3. Fallback: Ekstraksi base_url video dari representations JSON
        if (videoUrl.isNullOrBlank()) {
            val baseMatcher = BASE_URL_PATTERN.matcher(html)
            while (baseMatcher.find()) {
                val candidate = unescapeJsonUrl(baseMatcher.group(1).orEmpty())
                if (isValidDirectVideoUrl(candidate)) {
                    videoUrl = candidate
                    break
                }
            }
        }

        // 4. Fallback: Ekstraksi direct fbcdn video link regex dari body
        if (videoUrl.isNullOrBlank()) {
            val fbcdnMatcher = DIRECT_FBCDN_PATTERN.matcher(html)
            while (fbcdnMatcher.find()) {
                val candidate = unescapeJsonUrl(fbcdnMatcher.group(1).orEmpty())
                if (isValidDirectVideoUrl(candidate)) {
                    videoUrl = candidate
                    break
                }
            }
        }

        if (videoUrl.isNullOrBlank()) {
            return Result.failure(
                IOException(AppStrings.get(R.string.err_facebook_no_video, "Could not find Facebook video link. The content may be private or require login."))
            )
        }

        // 5. Ekstrak gambar sampul/thumbnail
        val imageUrl = doc.selectFirst("meta[property=og:image]")?.attr("content")
            ?: doc.selectFirst("meta[property=og:image:secure_url]")?.attr("content")

        // 6. Ekstrak judul dan ID video untuk nama file
        val rawTitle = doc.selectFirst("meta[property=og:title]")?.attr("content")
            ?: doc.title()
            ?: "Facebook_Video"

        val matcher = FB_ID_PATTERN.matcher(originalUrl)
        val videoId = if (matcher.find()) matcher.group(1) ?: "${System.currentTimeMillis()}" else "${System.currentTimeMillis()}"

        val safeTitlePrefix = rawTitle
            .replace(Regex("&[a-zA-Z0-9#]+;"), " ")
            .replace(Regex("[^a-zA-Z0-9]"), "_")
            .trim('_')
            .take(30)
            .ifBlank { "Video" }

        val fileName = "Suzu_FB_${safeTitlePrefix}_${videoId}.mp4"

        val formatOptions = mutableListOf<MediaFormatOption>()
        if (!hdUrl.isNullOrBlank()) {
            formatOptions.add(
                MediaFormatOption(
                    id = "fb_hd",
                    label = AppStrings.get(R.string.format_video_hd_high, "HD (High Quality)"),
                    downloadUrl = hdUrl,
                    isVideo = true,
                    qualityLabel = "HD",
                )
            )
        }
        if (!sdUrl.isNullOrBlank() && sdUrl != hdUrl) {
            formatOptions.add(
                MediaFormatOption(
                    id = "fb_sd",
                    label = AppStrings.get(R.string.format_video_sd_lite, "SD (Standard / Data Saver)"),
                    downloadUrl = sdUrl,
                    isVideo = true,
                    qualityLabel = "SD",
                )
            )
        }
        formatOptions.add(
            MediaFormatOption(
                id = "fb_audio",
                label = AppStrings.get(R.string.format_audio_only_m4a, "Audio Only (M4A)"),
                downloadUrl = videoUrl,
                isVideo = false,
                qualityLabel = "Audio",
                ext = "m4a",
            )
        )

        return Result.success(
            MediaItem(
                title = fileName,
                downloadUrls = listOf(videoUrl),
                isVideo = true,
                sourcePlatform = "Facebook",
                thumbnailUri = imageUrl,
                formatOptions = formatOptions,
            )
        )
    }

    private fun unescapeJsonUrl(escapedUrl: String): String {
        return escapedUrl
            .replace("\\/", "/")
            .replace("\\u0025", "%")
            .replace("\\u0026", "&")
            .replace("&amp;", "&")
    }
}
