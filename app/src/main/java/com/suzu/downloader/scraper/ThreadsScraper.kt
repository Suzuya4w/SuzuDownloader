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
import org.json.JSONArray
import org.json.JSONObject
import org.jsoup.Jsoup
import java.io.IOException
import java.util.regex.Pattern

/**
 * Scraper untuk mengekstraksi media (Video, Foto, Carousel) dari Meta Threads (threads.net / threads.com).
 * Menggunakan Social Crawler User-Agent (facebookexternalhit) untuk memicu SSR Meta,
 * serta mengekstrak data dari Relay JSON (data-sjs) dan OpenGraph meta tags.
 */
class ThreadsScraper(
    private val client: OkHttpClient = NetworkClientProvider.defaultClient,
    private val cookieProvider: () -> String? = {
        CookieStorageRepository.getSavedCookie(CookieStorageRepository.PLATFORM_THREADS)
    },
) : MediaScraper {

    private val postPattern = Pattern.compile(
        "/(?:post|t)/([a-zA-Z0-9_-]+)",
        Pattern.CASE_INSENSITIVE
    )

    override suspend fun extract(url: String): Result<MediaItem> = withContext(Dispatchers.IO) {
        runCatching {
            val matcher = postPattern.matcher(url)
            val shortcode = if (matcher.find()) {
                matcher.group(1) ?: "threads_${System.currentTimeMillis()}"
            } else {
                "threads_${System.currentTimeMillis()}"
            }

            val cookies = cookieProvider()?.takeIf { it.isNotBlank() }

            // 1. Jika session cookies tersedia, coba muat halaman dengan sesi terautentikasi terlebih dahulu
            if (!cookies.isNullOrBlank()) {
                try {
                    val authReq = Request.Builder()
                        .url(url)
                        .header("User-Agent", DESKTOP_USER_AGENT)
                        .header("Cookie", cookies)
                        .header("Referer", "https://www.threads.net/")
                        .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
                        .header("Accept-Language", "en-US,en;q=0.9")
                        .header("Sec-Fetch-Mode", "navigate")
                        .build()
                    client.newCall(authReq).execute().use { response ->
                        if (response.isSuccessful) {
                            val html = response.body?.string().orEmpty()
                            val authItem = parseHtml(html, shortcode)
                            if (authItem != null) return@runCatching authItem
                        }
                    }
                } catch (_: Exception) {
                    // Fallback ke SSR crawler
                }
            }

            // 2. Ekstraksi via Social Crawler SSR (untuk postingan publik)
            val request = Request.Builder()
                .url(url)
                .header("User-Agent", CRAWLER_USER_AGENT)
                .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
                .header("Accept-Language", "en-US,en;q=0.9")
                .header("Sec-Fetch-Mode", "navigate")
                .build()

            val html = client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    throw IOException("HTTP error ${response.code} saat mengakses Threads: ${response.message}")
                }
                response.body?.string().orEmpty()
            }

            parseHtml(html, shortcode)
                ?: throw IOException(AppStrings.get(R.string.err_threads_no_media, "Could not find media in Threads post. It may be text-only or deleted."))
        }
    }

    /**
     * Mem-parsing HTML respons Threads.
     * Publik untuk memfasilitasi Unit Test tanpa panggilan jaringan HTTP aktif.
     */
    fun parseHtml(html: String, shortcode: String): MediaItem? {
        if (html.isBlank()) return null
        val doc = Jsoup.parse(html)

        // 1. Coba ekstraksi dari script Relay JSON (data-sjs atau JSON script)
        val scriptElements = doc.select("script")
        for (script in scriptElements) {
            val scriptContent = script.data().trim()
            if (scriptContent.isBlank()) continue

            if (script.hasAttr("data-sjs") ||
                scriptContent.contains("video_versions") ||
                scriptContent.contains("carousel_media") ||
                scriptContent.contains("image_versions2")
            ) {
                val mediaItem = parseJsonBlob(scriptContent, shortcode)
                if (mediaItem != null) {
                    return mediaItem
                }
            }
        }

        // 2. Coba ekstraksi JSON-LD jika ada
        val jsonLd = doc.selectFirst("script[type=application/ld+json]")?.data()
        if (!jsonLd.isNullOrBlank()) {
            val ldItem = parseJsonLd(jsonLd, shortcode)
            if (ldItem != null) return ldItem
        }

        // 3. Fallback: Ekstraksi dari OpenGraph Meta Tags
        val ogVideo = doc.selectFirst("meta[property=og:video], meta[property=og:video:url], meta[property=og:video:secure_url]")
            ?.attr("content")?.takeIf { it.isNotBlank() }

        val ogImage = doc.selectFirst("meta[property=og:image], meta[property=og:image:url], meta[property=og:image:secure_url]")
            ?.attr("content")?.takeIf { it.isNotBlank() }

        val ogTitle = doc.selectFirst("meta[property=og:title], meta[name=twitter:title]")
            ?.attr("content")?.takeIf { it.isNotBlank() }

        if (ogVideo != null) {
            val title = "Suzu_Threads_${shortcode}_${System.currentTimeMillis()}.mp4"
            return MediaItem(
                title = title,
                downloadUrls = listOf(ogVideo),
                isVideo = true,
                sourcePlatform = "Threads",
                thumbnailUri = ogImage,
                formatOptions = listOf(
                    MediaFormatOption(
                        id = "threads_video_best",
                        label = AppStrings.get(R.string.format_video_original_mp4, "Original Quality Video (MP4)"),
                        downloadUrl = ogVideo,
                        isVideo = true,
                        qualityLabel = "MP4",
                    ),
                    MediaFormatOption(
                        id = "threads_audio",
                        label = AppStrings.get(R.string.format_audio_only_m4a, "Audio Only (M4A)"),
                        downloadUrl = ogVideo,
                        isVideo = false,
                        qualityLabel = "Audio",
                        ext = "m4a",
                    ),
                ),
                isCarousel = false,
            )
        }

        if (ogImage != null) {
            val title = "Suzu_Threads_${shortcode}_${System.currentTimeMillis()}.jpg"
            return MediaItem(
                title = title,
                downloadUrls = listOf(ogImage),
                isVideo = false,
                sourcePlatform = "Threads",
                thumbnailUri = ogImage,
                formatOptions = listOf(
                    MediaFormatOption(
                        id = "threads_image",
                        label = AppStrings.get(R.string.format_photo_original_jpg, "Original Quality Photo (JPG)"),
                        downloadUrl = ogImage,
                        isVideo = false,
                        qualityLabel = "JPG",
                        ext = "jpg",
                    )
                ),
                isCarousel = false,
            )
        }

        return null
    }

    private fun parseJsonLd(jsonLd: String, shortcode: String): MediaItem? {
        return runCatching {
            val json = JSONObject(jsonLd)
            var videoUrl: String? = null
            var imageUrl: String? = null

            if (json.has("video")) {
                val vObj = json.optJSONObject("video")
                videoUrl = vObj?.optString("contentUrl")?.takeIf { it.isNotBlank() }
            }
            if (videoUrl == null && json.has("contentUrl")) {
                videoUrl = json.optString("contentUrl").takeIf { it.isNotBlank() }
            }
            if (json.has("image")) {
                val img = json.opt("image")
                imageUrl = when (img) {
                    is String -> img
                    is JSONObject -> img.optString("url")
                    is JSONArray -> img.optString(0)
                    else -> null
                }
            }

            if (videoUrl != null) {
                MediaItem(
                    title = "Suzu_Threads_${shortcode}_${System.currentTimeMillis()}.mp4",
                    downloadUrls = listOf(videoUrl),
                    isVideo = true,
                    sourcePlatform = "Threads",
                    thumbnailUri = imageUrl,
                    formatOptions = listOf(
                        MediaFormatOption(
                            id = "threads_video_best",
                            label = AppStrings.get(R.string.format_video_original_mp4, "Original Quality Video (MP4)"),
                            downloadUrl = videoUrl,
                            isVideo = true,
                            qualityLabel = "MP4",
                        ),
                        MediaFormatOption(
                            id = "threads_audio",
                            label = AppStrings.get(R.string.format_audio_only_m4a, "Audio Only (M4A)"),
                            downloadUrl = videoUrl,
                            isVideo = false,
                            qualityLabel = "Audio",
                            ext = "m4a",
                        ),
                    ),
                    isCarousel = false,
                )
            } else if (imageUrl != null) {
                MediaItem(
                    title = "Suzu_Threads_${shortcode}_${System.currentTimeMillis()}.jpg",
                    downloadUrls = listOf(imageUrl),
                    isVideo = false,
                    sourcePlatform = "Threads",
                    thumbnailUri = imageUrl,
                    formatOptions = listOf(
                        MediaFormatOption(
                            id = "threads_image",
                            label = AppStrings.get(R.string.format_photo_original_jpg, "Original Quality Photo (JPG)"),
                            downloadUrl = imageUrl,
                            isVideo = false,
                            qualityLabel = "JPG",
                            ext = "jpg",
                        )
                    ),
                    isCarousel = false,
                )
            } else null
        }.getOrNull()
    }

    /**
     * Mem-parsing JSON blob dari Relay script.
     */
    fun parseJsonBlob(blob: String, shortcode: String): MediaItem? {
        return runCatching {
            val jsonString = blob.trim()
            val root = if (jsonString.startsWith("{")) {
                JSONObject(jsonString)
            } else {
                val startIdx = jsonString.indexOf('{')
                val endIdx = jsonString.lastIndexOf('}')
                if (startIdx != -1 && endIdx > startIdx) {
                    JSONObject(jsonString.substring(startIdx, endIdx + 1))
                } else {
                    return null
                }
            }

            findMediaInJsonObject(root, shortcode)
        }.getOrNull()
    }

    private fun findMediaInJsonObject(obj: JSONObject, shortcode: String): MediaItem? {
        // A. Cek carousel_media terlebih dahulu
        val carouselList = mutableListOf<String>()
        var carouselThumb: String? = null

        fun searchCarousel(current: Any) {
            when (current) {
                is JSONObject -> {
                    if (current.has("carousel_media")) {
                        val arr = current.optJSONArray("carousel_media")
                        if (arr != null && arr.length() > 1) {
                            for (i in 0 until arr.length()) {
                                val item = arr.optJSONObject(i) ?: continue
                                val vUrl = extractBestVideoUrl(item)
                                val imgUrl = extractBestImageUrl(item)
                                val selected = vUrl ?: imgUrl
                                if (selected != null) {
                                    carouselList.add(selected)
                                    if (carouselThumb == null) carouselThumb = imgUrl ?: vUrl
                                }
                            }
                        }
                    }
                    if (carouselList.isEmpty()) {
                        val keys = current.keys()
                        while (keys.hasNext()) {
                            val k = keys.next()
                            searchCarousel(current.get(k))
                            if (carouselList.isNotEmpty()) break
                        }
                    }
                }
                is JSONArray -> {
                    for (i in 0 until current.length()) {
                        val element = current.get(i)
                        searchCarousel(element)
                        if (carouselList.isNotEmpty()) break
                    }
                }
            }
        }

        searchCarousel(obj)

        if (carouselList.size > 1) {
            val title = "Suzu_Threads_Carousel_${shortcode}_${System.currentTimeMillis()}.jpg"
            return MediaItem(
                title = title,
                downloadUrls = carouselList,
                isVideo = false,
                sourcePlatform = "Threads",
                thumbnailUri = carouselThumb ?: carouselList.first(),
                formatOptions = listOf(
                    MediaFormatOption(
                        id = "threads_carousel",
                        label = AppStrings.get(R.string.format_download_all_slides, "Download All Slides (%d Media)", carouselList.size),
                        downloadUrl = carouselList.first(),
                        isVideo = false,
                        qualityLabel = "${carouselList.size} Slide",
                    )
                ),
                isCarousel = true,
            )
        }

        // B. Cek single media (video atau gambar)
        var bestVideo: String? = null
        var bestImage: String? = null

        fun searchSingleMedia(current: Any) {
            when (current) {
                is JSONObject -> {
                    if (bestVideo == null) {
                        val vUrl = extractBestVideoUrl(current)
                        if (vUrl != null) bestVideo = vUrl
                    }
                    if (bestImage == null) {
                        val imgUrl = extractBestImageUrl(current)
                        if (imgUrl != null) bestImage = imgUrl
                    }
                    if (bestVideo == null || bestImage == null) {
                        val keys = current.keys()
                        while (keys.hasNext()) {
                            val k = keys.next()
                            searchSingleMedia(current.get(k))
                        }
                    }
                }
                is JSONArray -> {
                    for (i in 0 until current.length()) {
                        val element = current.get(i)
                        searchSingleMedia(element)
                    }
                }
            }
        }

        searchSingleMedia(obj)

        if (bestVideo != null) {
            val title = "Suzu_Threads_${shortcode}_${System.currentTimeMillis()}.mp4"
            return MediaItem(
                title = title,
                downloadUrls = listOf(bestVideo!!),
                isVideo = true,
                sourcePlatform = "Threads",
                thumbnailUri = bestImage,
                formatOptions = listOf(
                    MediaFormatOption(
                        id = "threads_video_best",
                        label = AppStrings.get(R.string.format_video_original_mp4, "Original Quality Video (MP4)"),
                        downloadUrl = bestVideo!!,
                        isVideo = true,
                        qualityLabel = "MP4",
                    ),
                    MediaFormatOption(
                        id = "threads_audio",
                        label = AppStrings.get(R.string.format_audio_only_m4a, "Audio Only (M4A)"),
                        downloadUrl = bestVideo!!,
                        isVideo = false,
                        qualityLabel = "Audio",
                        ext = "m4a",
                    ),
                ),
                isCarousel = false,
            )
        }

        if (bestImage != null) {
            val title = "Suzu_Threads_${shortcode}_${System.currentTimeMillis()}.jpg"
            return MediaItem(
                title = title,
                downloadUrls = listOf(bestImage!!),
                isVideo = false,
                sourcePlatform = "Threads",
                thumbnailUri = bestImage,
                formatOptions = listOf(
                    MediaFormatOption(
                        id = "threads_image",
                        label = AppStrings.get(R.string.format_photo_original_jpg, "Original Quality Photo (JPG)"),
                        downloadUrl = bestImage!!,
                        isVideo = false,
                        qualityLabel = "JPG",
                        ext = "jpg",
                    )
                ),
                isCarousel = false,
            )
        }

        return null
    }

    private fun extractBestVideoUrl(obj: JSONObject): String? {
        val videoVersions = obj.optJSONArray("video_versions")
        if (videoVersions != null && videoVersions.length() > 0) {
            // Urutan pertama biasanya kualitas terbaik
            val first = videoVersions.optJSONObject(0)
            val url = first?.optString("url")?.takeIf { it.isNotBlank() }
            if (url != null) return url
        }
        return obj.optString("video_url").takeIf { it.isNotBlank() }
    }

    private fun extractBestImageUrl(obj: JSONObject): String? {
        val imgVersions = obj.optJSONObject("image_versions2")
        val candidates = imgVersions?.optJSONArray("candidates")
        if (candidates != null && candidates.length() > 0) {
            val first = candidates.optJSONObject(0)
            val url = first?.optString("url")?.takeIf { it.isNotBlank() }
            if (url != null) return url
        }
        return obj.optString("display_url").takeIf { it.isNotBlank() }
            ?: obj.optString("thumbnail_url").takeIf { it.isNotBlank() }
    }

    companion object {
        // User-Agent crawler Facebook external hit untuk meminta render SSR OpenGraph dari Meta
        private const val CRAWLER_USER_AGENT = "facebookexternalhit/1.1 (+http://www.facebook.com/externalhit_uatext.php)"
        private const val DESKTOP_USER_AGENT =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"
    }
}
