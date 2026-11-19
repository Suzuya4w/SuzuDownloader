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
 * Scraper untuk mengekstraksi video dan foto dari postingan status X / Twitter.
 */
class XScraper(
    private val client: OkHttpClient = NetworkClientProvider.defaultClient,
) : MediaScraper {

    private val tweetIdPattern = Pattern.compile("status/([0-9]+)")

    override suspend fun extract(url: String): Result<MediaItem> = withContext(Dispatchers.IO) {
        runCatching {
            val matcher = tweetIdPattern.matcher(url)
            val tweetId = if (matcher.find()) {
                matcher.group(1) ?: throw IllegalArgumentException("Tidak dapat menemukan ID tweet dari URL")
            } else {
                throw IllegalArgumentException("Format URL X/Twitter tidak valid")
            }

            var videoUrl: String? = null
            val imageUrls = mutableListOf<String>()
            var previewImage: String? = null
            val formatOptions = mutableListOf<MediaFormatOption>()

            // 1. Ekstraksi via Twitter Syndication API (Anonim & mendukung multi-bitrate)
            val syndicationUrl = "https://cdn.syndication.twimg.com/tweet-result?id=$tweetId&lang=en&token=x"
            val syndicationRequest = Request.Builder()
                .url(syndicationUrl)
                .header("Accept", "application/json")
                .header("Origin", "https://platform.twitter.com")
                .header("Referer", "https://platform.twitter.com/")
                .build()

            try {
                client.newCall(syndicationRequest).execute().use { response ->
                    if (response.isSuccessful) {
                        val body = response.body?.string().orEmpty()
                        val json = JSONObject(body)

                        if (json.has("mediaDetails")) {
                            val mediaArray = json.getJSONArray("mediaDetails")
                            for (i in 0 until mediaArray.length()) {
                                val media = mediaArray.getJSONObject(i)
                                val type = media.optString("type")

                                if (type == "video" || type == "animated_gif") {
                                    previewImage = media.optString("media_url_https").takeIf { it.isNotBlank() }
                                    if (media.has("video_info")) {
                                        val videoInfo = media.getJSONObject("video_info")
                                        val variants = videoInfo.getJSONArray("variants")

                                        var maxBitrate = -1
                                        var bestVariantUrl: String? = null
                                        val videoVariants = mutableListOf<Pair<Int, String>>()

                                        for (j in 0 until variants.length()) {
                                            val variant = variants.getJSONObject(j)
                                            val contentType = variant.optString("content_type")
                                            if (contentType == "video/mp4") {
                                                val bitrate = variant.optInt("bitrate", 0)
                                                val vUrl = variant.optString("url")
                                                if (vUrl.isNotBlank()) {
                                                    videoVariants.add(bitrate to vUrl)
                                                    if (bitrate > maxBitrate) {
                                                        maxBitrate = bitrate
                                                        bestVariantUrl = vUrl
                                                    }
                                                }
                                            }
                                        }

                                        videoVariants.sortByDescending { it.first }
                                        for ((bitrate, vUrl) in videoVariants) {
                                            val (label, quality) = when {
                                                bitrate >= 2_000_000 -> "1080p (Full HD)" to "1080p"
                                                bitrate >= 800_000 -> "720p (HD)" to "720p"
                                                bitrate >= 400_000 -> "480p (SD)" to "480p"
                                                else -> "360p (Hemat Kuota)" to "360p"
                                            }
                                            formatOptions.add(
                                                MediaFormatOption(
                                                    id = "x_${bitrate}",
                                                    label = label,
                                                    downloadUrl = vUrl,
                                                    isVideo = true,
                                                    qualityLabel = quality,
                                                )
                                            )
                                        }

                                        if (bestVariantUrl != null) {
                                            videoUrl = bestVariantUrl
                                            formatOptions.add(
                                                MediaFormatOption(
                                                    id = "x_audio",
                                                    label = "Audio Saja (M4A)",
                                                    downloadUrl = bestVariantUrl,
                                                    isVideo = false,
                                                    qualityLabel = "Audio",
                                                    ext = "m4a",
                                                )
                                            )
                                        }
                                    }
                                } else if (type == "photo") {
                                    val photoUrl = media.optString("media_url_https").takeIf { it.isNotBlank() }
                                    if (photoUrl != null) {
                                        imageUrls.add(photoUrl)
                                    }
                                }
                            }
                        }
                    }
                }
            } catch (_: Exception) {
                // Lanjut ke fallback jika syndication API gagal
            }

            // 2. Fallback: Ekstraksi via OpenGraph HTML tags
            if (videoUrl == null && imageUrls.isEmpty()) {
                val pageRequest = Request.Builder()
                    .url(url)
                    .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
                    .build()

                client.newCall(pageRequest).execute().use { response ->
                    if (response.isSuccessful) {
                        val html = response.body?.string().orEmpty()
                        val doc = Jsoup.parse(html)

                        val ogVideo = doc.selectFirst("meta[property=og:video:url], meta[property=og:video]")?.attr("content")
                        val ogImage = doc.selectFirst("meta[property=og:image]")?.attr("content")

                        if (!ogVideo.isNullOrBlank()) videoUrl = ogVideo
                        if (!ogImage.isNullOrBlank()) imageUrls.add(ogImage)
                    }
                }
            }

            val isVideo = videoUrl != null
            val downloadUrls = if (isVideo) listOf(videoUrl!!) else imageUrls

            if (downloadUrls.isEmpty()) {
                throw IOException("Gagal mengekstrak media X/Twitter. Postingan mungkin tidak berisi media atau akun dibatasi.")
            }

            val isCarousel = !isVideo && imageUrls.size > 1
            if (isCarousel) {
                formatOptions.add(
                    MediaFormatOption(
                        id = "x_all_photos",
                        label = "Unduh Semua Foto (${imageUrls.size} Gambar)",
                        downloadUrl = imageUrls.first(),
                        isVideo = false,
                        qualityLabel = "${imageUrls.size} Foto",
                    )
                )
            }

            val extension = if (isVideo) "mp4" else "jpg"
            val title = "Suzu_X_${tweetId}_${System.currentTimeMillis()}.$extension"

            MediaItem(
                title = title,
                downloadUrls = downloadUrls,
                isVideo = isVideo,
                sourcePlatform = "X",
                thumbnailUri = previewImage ?: downloadUrls.firstOrNull(),
                formatOptions = formatOptions,
                isCarousel = isCarousel,
            )
        }
    }
}
