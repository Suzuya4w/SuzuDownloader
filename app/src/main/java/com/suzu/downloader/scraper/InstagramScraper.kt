package com.suzu.downloader.scraper

import com.suzu.downloader.data.model.MediaFormatOption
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

            // 1. Ekstraksi dari halaman embed Instagram (mendukung Reels, Single Post, & Carousel)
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

            // 2. Fallback: Ekstraksi dari URL asli menggunakan OpenGraph & JSON-LD
            val originalRequest = Request.Builder()
                .url(url)
                .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
                .build()

            var videoUrl: String? = null
            var imageUrl: String? = null

            client.newCall(originalRequest).execute().use { response ->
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

            val finalDownloadUrl = videoUrl ?: imageUrl
                ?: throw IOException("Gagal mengekstrak media Instagram. Akun mungkin bersifat private atau link tidak valid.")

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
}
