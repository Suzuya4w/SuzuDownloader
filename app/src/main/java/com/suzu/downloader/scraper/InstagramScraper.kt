package com.suzu.downloader.scraper

import com.suzu.downloader.data.model.MediaFormatOption
import com.suzu.downloader.data.model.MediaItem
import com.suzu.downloader.data.network.NetworkClientProvider
import com.suzu.downloader.data.repository.CookieStorageRepository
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
 * Mendukung ekstraksi postingan publik (via embed & OpenGraph) serta postingan privat
 * akun yang diikuti jika session cookies tersedia dari CookieStorageRepository.
 */
class InstagramScraper(
    private val client: OkHttpClient = NetworkClientProvider.defaultClient,
    private val cookieProvider: () -> String? = {
        CookieStorageRepository.getSavedCookie(CookieStorageRepository.PLATFORM_INSTAGRAM)
    },
) : MediaScraper {

    private val shortcodePattern = Pattern.compile(
        "/(?:p|reel|reels|tv)/([a-zA-Z0-9_-]+)",
        Pattern.CASE_INSENSITIVE
    )

    override suspend fun extract(url: String): Result<MediaItem> = withContext(Dispatchers.IO) {
        runCatching {
            val matcher = shortcodePattern.matcher(url)
            val shortcode = if (matcher.find()) matcher.group(1) ?: "IG_${System.currentTimeMillis()}" else "IG_${System.currentTimeMillis()}"
            val cookies = cookieProvider()?.takeIf { it.isNotBlank() }

            // 1. Jika sesi login/cookies tersedia, coba panggil API endpoint Instagram terlebih dahulu
            //    (karena akun privat hanya bisa diekstraksi via sesi akun terautentikasi)
            if (!cookies.isNullOrBlank()) {
                val apiMedia = fetchFromInstagramApi(shortcode, cookies)
                if (apiMedia != null) {
                    return@runCatching apiMedia
                }
            }

            // 2. Ekstraksi dari halaman embed Instagram (sangat cepat & stabil untuk postingan publik)
            val embedUrl = "https://www.instagram.com/p/$shortcode/embed/captioned/"
            val embedRequest = Request.Builder()
                .url(embedUrl)
                .header("Referer", "https://www.instagram.com/")
                .build()

            var embedMediaItem: MediaItem? = null
            try {
                client.newCall(embedRequest).execute().use { response ->
                    if (response.isSuccessful) {
                        val html = response.body?.string().orEmpty()
                        embedMediaItem = parseEmbedHtml(html, shortcode)
                    }
                }
            } catch (_: Exception) {
                // Lanjut ke fallback jika embed gagal
            }

            if (embedMediaItem != null) {
                return@runCatching embedMediaItem!!
            }

            // 3. Fallback: Ekstraksi dari URL asli menggunakan OpenGraph & JSON-LD (dengan Cookie jika ada)
            val originalRequestBuilder = Request.Builder()
                .url(url)
                .header("User-Agent", DESKTOP_USER_AGENT)
                .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")

            if (!cookies.isNullOrBlank()) {
                originalRequestBuilder.header("Cookie", cookies)
            }

            var videoUrl: String? = null
            var imageUrl: String? = null

            try {
                client.newCall(originalRequestBuilder.build()).execute().use { response ->
                    if (response.isSuccessful) {
                        val html = response.body?.string().orEmpty()
                        val doc = Jsoup.parse(html)

                        val ogVideo = doc.selectFirst("meta[property=og:video], meta[property=og:video:secure_url]")?.attr("content")
                        val ogImage = doc.selectFirst("meta[property=og:image], meta[property=og:image:secure_url]")?.attr("content")

                        if (!ogVideo.isNullOrBlank()) videoUrl = ogVideo
                        if (!ogImage.isNullOrBlank()) imageUrl = ogImage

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
            } catch (_: Exception) {
            }

            val finalDownloadUrl = videoUrl ?: imageUrl
            if (finalDownloadUrl == null) {
                if (cookies.isNullOrBlank()) {
                    throw IOException("Gagal mengekstrak media Instagram. Akun mungkin bersifat private (perlu login via Akun & Cookies di Pengaturan) atau tautan tidak valid.")
                } else {
                    throw IOException("Gagal mengekstrak media Instagram. Pastikan akun Anda sudah mem-follow akun private ini atau perbarui sesi login di Pengaturan.")
                }
            }

            val isVideo = videoUrl != null
            val extension = if (isVideo) "mp4" else "jpg"
            val title = "Suzu_Instagram_${shortcode}_${System.currentTimeMillis()}.$extension"

            val formatOptions = mutableListOf<MediaFormatOption>()
            if (isVideo) {
                formatOptions.add(
                    MediaFormatOption(
                        id = "ig_video",
                        label = "Video Kualitas Asli (MP4)",
                        downloadUrl = finalDownloadUrl,
                        isVideo = true,
                        qualityLabel = "MP4",
                    )
                )
                formatOptions.add(
                    MediaFormatOption(
                        id = "ig_audio",
                        label = "Audio Saja (M4A)",
                        downloadUrl = finalDownloadUrl,
                        isVideo = false,
                        qualityLabel = "Audio",
                        ext = "m4a",
                    )
                )
            } else {
                formatOptions.add(
                    MediaFormatOption(
                        id = "ig_photo",
                        label = "Foto Kualitas Asli (JPG)",
                        downloadUrl = finalDownloadUrl,
                        isVideo = false,
                        qualityLabel = "JPG",
                        ext = "jpg",
                    )
                )
            }

            MediaItem(
                title = title,
                downloadUrls = listOf(finalDownloadUrl),
                isVideo = isVideo,
                sourcePlatform = "Instagram",
                thumbnailUri = imageUrl,
                formatOptions = formatOptions,
                isCarousel = false,
            )
        }
    }

    /**
     * Memanggil endpoint API internal Instagram dengan session cookie untuk akun privat.
     */
    private fun fetchFromInstagramApi(shortcode: String, cookies: String): MediaItem? {
        val apiUrl = "https://www.instagram.com/p/$shortcode/?__a=1&__d=dis"
        val reqBuilder = Request.Builder()
            .url(apiUrl)
            .header("User-Agent", DESKTOP_USER_AGENT)
            .header("Accept", "*/*")
            .header("X-IG-App-ID", IG_APP_ID)
            .header("X-Requested-With", "XMLHttpRequest")
            .header("Referer", "https://www.instagram.com/p/$shortcode/")
            .header("Cookie", cookies)

        val csrf = CookieStorageRepository.extractCookieValue(cookies, "csrftoken")
        if (!csrf.isNullOrBlank()) {
            reqBuilder.header("X-CSRFToken", csrf)
        }

        return try {
            client.newCall(reqBuilder.build()).execute().use { response ->
                if (response.isSuccessful) {
                    val body = response.body?.string().orEmpty()
                    if (body.startsWith("{")) {
                        parseInstagramApiResponse(body, shortcode)
                    } else null
                } else null
            }
        } catch (_: Exception) {
            null
        }
    }

    /**
     * Mem-parsing JSON response API Instagram (mendukung pola items dan GraphQL).
     * Terisolasi dari panggilan HTTP agar dapat diuji secara terpisah via Unit Test.
     */
    fun parseInstagramApiResponse(jsonStr: String, shortcode: String): MediaItem? {
        return runCatching {
            val root = JSONObject(jsonStr)

            // Pola 1: Format items [...] (Web API __a=1)
            val items = root.optJSONArray("items")
            if (items != null && items.length() > 0) {
                val item = items.getJSONObject(0)
                val carouselMedia = item.optJSONArray("carousel_media")

                if (carouselMedia != null && carouselMedia.length() > 1) {
                    val slideUrls = mutableListOf<String>()
                    var thumbUrl: String? = null
                    for (i in 0 until carouselMedia.length()) {
                        val slide = carouselMedia.getJSONObject(i)
                        val slideVideo = slide.optJSONArray("video_versions")?.optJSONObject(0)?.optString("url")
                        val slideImg = slide.optJSONObject("image_versions2")?.optJSONArray("candidates")?.optJSONObject(0)?.optString("url")
                        val selected = slideVideo?.takeIf { it.isNotBlank() } ?: slideImg?.takeIf { it.isNotBlank() }
                        if (selected != null) {
                            slideUrls.add(selected)
                            if (thumbUrl == null) thumbUrl = slideImg ?: slideVideo
                        }
                    }

                    if (slideUrls.isNotEmpty()) {
                        val title = "Suzu_Instagram_Carousel_${shortcode}_${System.currentTimeMillis()}.jpg"
                        return MediaItem(
                            title = title,
                            downloadUrls = slideUrls,
                            isVideo = false,
                            sourcePlatform = "Instagram",
                            thumbnailUri = thumbUrl ?: slideUrls.first(),
                            formatOptions = listOf(
                                MediaFormatOption(
                                    id = "ig_carousel",
                                    label = "Unduh Semua Slide (${slideUrls.size} Media)",
                                    downloadUrl = slideUrls.first(),
                                    isVideo = false,
                                    qualityLabel = "${slideUrls.size} Slide",
                                )
                            ),
                            isCarousel = true,
                        )
                    }
                }

                // Single item video
                val videoVersions = item.optJSONArray("video_versions")
                val videoUrl = videoVersions?.optJSONObject(0)?.optString("url")?.takeIf { it.isNotBlank() }

                // Single item image
                val imageCandidates = item.optJSONObject("image_versions2")?.optJSONArray("candidates")
                val imageUrl = imageCandidates?.optJSONObject(0)?.optString("url")?.takeIf { it.isNotBlank() }

                val finalUrl = videoUrl ?: imageUrl ?: return null
                val isVideo = videoUrl != null
                val ext = if (isVideo) "mp4" else "jpg"
                val title = "Suzu_Instagram_${shortcode}_${System.currentTimeMillis()}.$ext"

                val formatOptions = mutableListOf<MediaFormatOption>()
                if (isVideo) {
                    formatOptions.add(
                        MediaFormatOption(
                            id = "ig_video",
                            label = "Video Kualitas Asli (MP4)",
                            downloadUrl = finalUrl,
                            isVideo = true,
                            qualityLabel = "MP4",
                        )
                    )
                    formatOptions.add(
                        MediaFormatOption(
                            id = "ig_audio",
                            label = "Audio Saja (M4A)",
                            downloadUrl = finalUrl,
                            isVideo = false,
                            qualityLabel = "Audio",
                            ext = "m4a",
                        )
                    )
                } else {
                    formatOptions.add(
                        MediaFormatOption(
                            id = "ig_photo",
                            label = "Foto Kualitas Asli (JPG)",
                            downloadUrl = finalUrl,
                            isVideo = false,
                            qualityLabel = "JPG",
                            ext = "jpg",
                        )
                    )
                }

                return MediaItem(
                    title = title,
                    downloadUrls = listOf(finalUrl),
                    isVideo = isVideo,
                    sourcePlatform = "Instagram",
                    thumbnailUri = imageUrl,
                    formatOptions = formatOptions,
                    isCarousel = false,
                )
            }

            // Pola 2: Format graphql.shortcode_media
            val media = root.optJSONObject("graphql")?.optJSONObject("shortcode_media")
                ?: root.optJSONObject("shortcode_media")

            if (media != null) {
                val sidecar = media.optJSONObject("edge_sidecar_to_children")
                val edges = sidecar?.optJSONArray("edges")
                if (edges != null && edges.length() > 1) {
                    val slideUrls = mutableListOf<String>()
                    var thumbUrl: String? = null
                    for (i in 0 until edges.length()) {
                        val node = edges.getJSONObject(i).getJSONObject("node")
                        val isNodeVideo = node.optBoolean("is_video", false)
                        val slideUrl = if (isNodeVideo) node.optString("video_url") else node.optString("display_url")
                        val displayUrl = node.optString("display_url")
                        if (slideUrl.isNotBlank()) {
                            slideUrls.add(slideUrl)
                            if (thumbUrl == null && displayUrl.isNotBlank()) thumbUrl = displayUrl
                        }
                    }
                    if (slideUrls.isNotEmpty()) {
                        val title = "Suzu_Instagram_Carousel_${shortcode}_${System.currentTimeMillis()}.jpg"
                        return MediaItem(
                            title = title,
                            downloadUrls = slideUrls,
                            isVideo = false,
                            sourcePlatform = "Instagram",
                            thumbnailUri = thumbUrl ?: slideUrls.first(),
                            formatOptions = listOf(
                                MediaFormatOption(
                                    id = "ig_carousel",
                                    label = "Unduh Semua Slide (${slideUrls.size} Media)",
                                    downloadUrl = slideUrls.first(),
                                    isVideo = false,
                                    qualityLabel = "${slideUrls.size} Slide",
                                )
                            ),
                            isCarousel = true,
                        )
                    }
                }

                val isVideo = media.optBoolean("is_video", false)
                val videoUrl = media.optString("video_url").takeIf { it.isNotBlank() }
                val displayUrl = media.optString("display_url").takeIf { it.isNotBlank() }
                val finalUrl = if (isVideo && videoUrl != null) videoUrl else displayUrl ?: return null
                val ext = if (isVideo && videoUrl != null) "mp4" else "jpg"
                val title = "Suzu_Instagram_${shortcode}_${System.currentTimeMillis()}.$ext"

                val formatOptions = mutableListOf<MediaFormatOption>()
                if (isVideo && videoUrl != null) {
                    formatOptions.add(
                        MediaFormatOption(
                            id = "ig_video",
                            label = "Video Kualitas Asli (MP4)",
                            downloadUrl = finalUrl,
                            isVideo = true,
                            qualityLabel = "MP4",
                        )
                    )
                    formatOptions.add(
                        MediaFormatOption(
                            id = "ig_audio",
                            label = "Audio Saja (M4A)",
                            downloadUrl = finalUrl,
                            isVideo = false,
                            qualityLabel = "Audio",
                            ext = "m4a",
                        )
                    )
                } else {
                    formatOptions.add(
                        MediaFormatOption(
                            id = "ig_photo",
                            label = "Foto Kualitas Asli (JPG)",
                            downloadUrl = finalUrl,
                            isVideo = false,
                            qualityLabel = "JPG",
                            ext = "jpg",
                        )
                    )
                }

                return MediaItem(
                    title = title,
                    downloadUrls = listOf(finalUrl),
                    isVideo = isVideo && videoUrl != null,
                    sourcePlatform = "Instagram",
                    thumbnailUri = displayUrl,
                    formatOptions = formatOptions,
                    isCarousel = false,
                )
            }

            null
        }.getOrNull()
    }

    /**
     * Mem-parsing potongan HTML halaman embed Instagram.
     * Terisolasi dari panggilan HTTP agar dapat diuji secara terpisah via Unit Test.
     */
    fun parseEmbedHtml(html: String, shortcode: String): MediaItem? {
        val doc = Jsoup.parse(html)
        val carouselUrls = mutableListOf<String>()
        var videoUrl: String? = null
        var imageUrl: String? = null

        // A. Cek apakah terdapat data JSON sidecar / carousel di tag script
        val scriptElements = doc.select("script")
        for (script in scriptElements) {
            val scriptText = script.data()
            if (scriptText.contains("edge_sidecar_to_children")) {
                try {
                    val startIdx = scriptText.indexOf("{\"shortcode_media\"")
                    if (startIdx != -1) {
                        val candidate = scriptText.substring(startIdx)
                        val jsonPart = candidate.substringBefore(";</script>").substringBefore(");")
                        val json = JSONObject(jsonPart)
                        val media = json.optJSONObject("shortcode_media")
                        if (media != null) {
                            val sidecar = media.optJSONObject("edge_sidecar_to_children")
                            val edges = sidecar?.optJSONArray("edges")
                            if (edges != null && edges.length() > 0) {
                                for (i in 0 until edges.length()) {
                                    val node = edges.getJSONObject(i).getJSONObject("node")
                                    val isNodeVideo = node.optBoolean("is_video", false)
                                    val itemUrl = if (isNodeVideo) {
                                        node.optString("video_url")
                                    } else {
                                        node.optString("display_url")
                                    }
                                    if (itemUrl.isNotBlank()) {
                                        carouselUrls.add(itemUrl)
                                    }
                                }
                            }
                        }
                    }
                } catch (_: Exception) {
                }
            }
        }

        // B. Cek tag video HTML5
        val videoElement = doc.selectFirst("video.EmbeddedMediaVideo, video")
        videoUrl = videoElement?.attr("src")?.takeIf { it.isNotBlank() }

        // C. Cek gambar thumbnail / slide images
        val imageElements = doc.select("img.EmbeddedMediaImage, .Slide img, article img")
        val distinctImages = imageElements.mapNotNull {
            it.attr("src").takeIf { src -> src.isNotBlank() && !src.contains("/s150x150/") }
        }.distinct()

        if (carouselUrls.isEmpty() && distinctImages.size > 1) {
            carouselUrls.addAll(distinctImages)
        }

        imageUrl = distinctImages.firstOrNull() ?: doc.selectFirst("img")?.attr("src")?.takeIf { it.isNotBlank() }

        if (carouselUrls.size > 1) {
            val title = "Suzu_Instagram_Carousel_${shortcode}_${System.currentTimeMillis()}.jpg"
            val formatOptions = listOf(
                MediaFormatOption(
                    id = "ig_all_slides",
                    label = "Unduh Semua Slide (${carouselUrls.size} Media)",
                    downloadUrl = carouselUrls.first(),
                    isVideo = false,
                    qualityLabel = "${carouselUrls.size} Slide",
                )
            )
            return MediaItem(
                title = title,
                downloadUrls = carouselUrls,
                isVideo = false,
                sourcePlatform = "Instagram",
                thumbnailUri = imageUrl ?: carouselUrls.first(),
                formatOptions = formatOptions,
                isCarousel = true,
            )
        }

        val finalUrl = videoUrl ?: imageUrl ?: return null
        val isVideo = videoUrl != null
        val ext = if (isVideo) "mp4" else "jpg"
        val title = "Suzu_Instagram_${shortcode}_${System.currentTimeMillis()}.$ext"

        val formatOptions = mutableListOf<MediaFormatOption>()
        if (isVideo) {
            formatOptions.add(
                MediaFormatOption(
                    id = "ig_video",
                    label = "Video Kualitas Asli (MP4)",
                    downloadUrl = finalUrl,
                    isVideo = true,
                    qualityLabel = "MP4",
                )
            )
            formatOptions.add(
                MediaFormatOption(
                    id = "ig_audio",
                    label = "Audio Saja (M4A)",
                    downloadUrl = finalUrl,
                    isVideo = false,
                    qualityLabel = "Audio",
                    ext = "m4a",
                )
            )
        } else {
            formatOptions.add(
                MediaFormatOption(
                    id = "ig_photo",
                    label = "Foto Kualitas Asli (JPG)",
                    downloadUrl = finalUrl,
                    isVideo = false,
                    qualityLabel = "JPG",
                    ext = "jpg",
                )
            )
        }

        return MediaItem(
            title = title,
            downloadUrls = listOf(finalUrl),
            isVideo = isVideo,
            sourcePlatform = "Instagram",
            thumbnailUri = imageUrl,
            formatOptions = formatOptions,
            isCarousel = false,
        )
    }

    companion object {
        private const val IG_APP_ID = "936619743392459"
        private const val DESKTOP_USER_AGENT = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Safari/537.36"
    }
}
