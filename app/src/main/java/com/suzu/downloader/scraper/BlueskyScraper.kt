package com.suzu.downloader.scraper

import com.suzu.downloader.R
import com.suzu.downloader.ui.util.AppStrings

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
 * Scraper untuk mengekstraksi media (Video HLS, Foto tunggal, Multi-foto) dari Bluesky (bsky.app / bsky.social).
 * Memanfaatkan public XRPC AT Protocol endpoint (public.api.bsky.app) tanpa autentikasi,
 * dengan fallback ke ekstraksi OpenGraph jika endpoint API tidak dapat dijangkau.
 */
class BlueskyScraper(
    private val client: OkHttpClient = NetworkClientProvider.defaultClient,
) : MediaScraper {

    private val postUrlPattern = Pattern.compile(
        "profile/([^/?#]+)/post/([^/?#]+)",
        Pattern.CASE_INSENSITIVE
    )

    override suspend fun extract(url: String): Result<MediaItem> = withContext(Dispatchers.IO) {
        runCatching {
            val matcher = postUrlPattern.matcher(url)
            val (handle, rkey) = if (matcher.find()) {
                val h = matcher.group(1).orEmpty()
                val r = matcher.group(2).orEmpty()
                h to r
            } else {
                throw IllegalArgumentException("Format URL Bluesky tidak valid. Contoh: https://bsky.app/profile/user.bsky.social/post/3lb5...")
            }

            // 1. Ekstraksi via Bluesky Public XRPC AT Protocol Endpoint
            val xrpcUrl = "https://public.api.bsky.app/xrpc/app.bsky.feed.getPostThread?uri=at://$handle/app.bsky.feed.post/$rkey&depth=0"
            val apiRequest = Request.Builder()
                .url(xrpcUrl)
                .header("Accept", "application/json")
                .header("User-Agent", USER_AGENT)
                .build()

            var itemFromApi: MediaItem? = null
            try {
                client.newCall(apiRequest).execute().use { response ->
                    if (response.isSuccessful) {
                        val body = response.body?.string().orEmpty()
                        itemFromApi = parseThreadResponse(body, rkey)
                    }
                }
            } catch (_: Exception) {
                // Lanjut ke fallback HTML jika jaringan ke XRPC gagal
            }

            if (itemFromApi != null) {
                return@runCatching itemFromApi!!
            }

            // 2. Fallback: Ekstraksi dari HTML OpenGraph
            val htmlRequest = Request.Builder()
                .url(url)
                .header("User-Agent", USER_AGENT)
                .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
                .build()

            val html = client.newCall(htmlRequest).execute().use { response ->
                if (!response.isSuccessful) {
                    throw IOException("HTTP error ${response.code} saat mengakses Bluesky: ${response.message}")
                }
                response.body?.string().orEmpty()
            }

            parseHtmlFallback(html, rkey)
                ?: throw IOException(AppStrings.get(R.string.err_bluesky_no_media, "Could not find media in Bluesky post. It may be text-only or deleted."))
        }
    }

    /**
     * Mem-parsing JSON response dari XRPC getPostThread.
     * Terisolasi dari HTTP call agar mudah diuji dengan Unit Test.
     */
    fun parseThreadResponse(jsonStr: String, rkey: String): MediaItem? {
        return runCatching {
            val root = JSONObject(jsonStr)
            val thread = root.optJSONObject("thread") ?: return null
            val post = thread.optJSONObject("post") ?: return null
            val embed = post.optJSONObject("embed") ?: return null

            // Cek jika embed dibungkus dalam recordWithMedia
            val effectiveEmbed = if (embed.optString("\$type") == "app.bsky.embed.recordWithMedia#view") {
                embed.optJSONObject("media") ?: embed
            } else {
                embed
            }

            val embedType = effectiveEmbed.optString("\$type")

            // A. Video Bluesky (HLS .m3u8 playlist)
            if (embedType == "app.bsky.embed.video#view" || effectiveEmbed.has("playlist")) {
                val playlistUrl = effectiveEmbed.optString("playlist").takeIf { it.isNotBlank() }
                val thumbUrl = effectiveEmbed.optString("thumbnail").takeIf { it.isNotBlank() }

                if (playlistUrl != null) {
                    val title = "Suzu_Bluesky_${rkey}_${System.currentTimeMillis()}.mp4"
                    return MediaItem(
                        title = title,
                        downloadUrls = listOf(playlistUrl),
                        isVideo = true,
                        sourcePlatform = "Bluesky",
                        thumbnailUri = thumbUrl,
                        formatOptions = listOf(
                            MediaFormatOption(
                                id = "bsky_video_best",
                                label = AppStrings.get(R.string.format_video_original_hls_mp4, "Original Quality Video (HLS / MP4)"),
                                downloadUrl = playlistUrl,
                                isVideo = true,
                                qualityLabel = "HLS",
                                ext = "mp4",
                            ),
                            MediaFormatOption(
                                id = "bsky_audio",
                                label = AppStrings.get(R.string.format_audio_only_m4a, "Audio Only (M4A)"),
                                downloadUrl = playlistUrl,
                                isVideo = false,
                                qualityLabel = "Audio",
                                ext = "m4a",
                            ),
                        ),
                        isCarousel = false,
                    )
                }
            }

            // B. Gambar Bluesky (Single atau Multi-image / Carousel)
            if (embedType == "app.bsky.embed.images#view" || effectiveEmbed.has("images")) {
                val imagesArray = effectiveEmbed.optJSONArray("images")
                if (imagesArray != null && imagesArray.length() > 0) {
                    val imageUrls = mutableListOf<String>()
                    var firstThumb: String? = null

                    for (i in 0 until imagesArray.length()) {
                        val imgObj = imagesArray.optJSONObject(i) ?: continue
                        val fullsize = imgObj.optString("fullsize").takeIf { it.isNotBlank() }
                            ?: imgObj.optString("thumb").takeIf { it.isNotBlank() }
                        val thumb = imgObj.optString("thumb").takeIf { it.isNotBlank() }

                        if (fullsize != null) {
                            imageUrls.add(fullsize)
                            if (firstThumb == null) firstThumb = thumb ?: fullsize
                        }
                    }

                    if (imageUrls.size > 1) {
                        val title = "Suzu_Bluesky_Carousel_${rkey}_${System.currentTimeMillis()}.jpg"
                        return MediaItem(
                            title = title,
                            downloadUrls = imageUrls,
                            isVideo = false,
                            sourcePlatform = "Bluesky",
                            thumbnailUri = firstThumb ?: imageUrls.first(),
                            formatOptions = listOf(
                                MediaFormatOption(
                                    id = "bsky_carousel",
                                    label = AppStrings.get(R.string.format_download_all_images, "Download All Images (%d Photos)", imageUrls.size),
                                    downloadUrl = imageUrls.first(),
                                    isVideo = false,
                                    qualityLabel = "${imageUrls.size} Foto",
                                    ext = "jpg",
                                )
                            ),
                            isCarousel = true,
                        )
                    } else if (imageUrls.isNotEmpty()) {
                        val singleUrl = imageUrls.first()
                        val title = "Suzu_Bluesky_${rkey}_${System.currentTimeMillis()}.jpg"
                        return MediaItem(
                            title = title,
                            downloadUrls = listOf(singleUrl),
                            isVideo = false,
                            sourcePlatform = "Bluesky",
                            thumbnailUri = firstThumb ?: singleUrl,
                            formatOptions = listOf(
                                MediaFormatOption(
                                    id = "bsky_photo",
                                    label = AppStrings.get(R.string.format_photo_full_jpg, "Full Quality Photo (JPG)"),
                                    downloadUrl = singleUrl,
                                    isVideo = false,
                                    qualityLabel = "JPG",
                                    ext = "jpg",
                                )
                            ),
                            isCarousel = false,
                        )
                    }
                }
            }

            null
        }.getOrNull()
    }

    /**
     * Mem-parsing HTML respons halaman Bluesky via OpenGraph tags.
     */
    fun parseHtmlFallback(html: String, rkey: String): MediaItem? {
        if (html.isBlank()) return null
        val doc = Jsoup.parse(html)

        val ogVideo = doc.selectFirst("meta[property=og:video], meta[property=og:video:url], meta[property=og:video:secure_url]")
            ?.attr("content")?.takeIf { it.isNotBlank() }

        val ogImage = doc.selectFirst("meta[property=og:image], meta[property=og:image:url]")
            ?.attr("content")?.takeIf { it.isNotBlank() }

        if (ogVideo != null) {
            val isHls = ogVideo.contains(".m3u8")
            val ext = if (isHls) "mp4" else "mp4"
            val title = "Suzu_Bluesky_${rkey}_${System.currentTimeMillis()}.$ext"
            return MediaItem(
                title = title,
                downloadUrls = listOf(ogVideo),
                isVideo = true,
                sourcePlatform = "Bluesky",
                thumbnailUri = ogImage,
                formatOptions = listOf(
                    MediaFormatOption(
                        id = "bsky_video_og",
                        label = AppStrings.get(R.string.format_video_original_mp4, "Original Quality Video (MP4)"),
                        downloadUrl = ogVideo,
                        isVideo = true,
                        qualityLabel = if (isHls) "HLS" else "MP4",
                        ext = ext,
                    ),
                    MediaFormatOption(
                        id = "bsky_audio_og",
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
            val title = "Suzu_Bluesky_${rkey}_${System.currentTimeMillis()}.jpg"
            return MediaItem(
                title = title,
                downloadUrls = listOf(ogImage),
                isVideo = false,
                sourcePlatform = "Bluesky",
                thumbnailUri = ogImage,
                formatOptions = listOf(
                    MediaFormatOption(
                        id = "bsky_image_og",
                        label = AppStrings.get(R.string.format_photo_full_jpg, "Full Quality Photo (JPG)"),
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

    companion object {
        private const val USER_AGENT = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Safari/537.36"
    }
}
