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
import java.io.IOException
import java.util.regex.Pattern

/**
 * Scraper tangguh untuk mengekstrak video, gambar tunggal, dan galeri multi-foto dari Reddit.
 *
 * Menerapkan:
 * - Follow-redirect untuk share links modern Reddit (/r/.../s/<id>) dan shortlink redd.it/<id>.
 * - User-Agent khusus standar aplikasi Android dan Cookie over18=1 untuk bypass filter NSFW & anti-403/429.
 * - Resolusi trek audio dinamis melalui probing HEAD request tanpa hardcode (mencegah error 404).
 * - Integrasi otomatis dengan AudioExtractor untuk penggabungan video DASH + audio.
 */
class RedditScraper(
    private val client: OkHttpClient = NetworkClientProvider.defaultClient,
) : MediaScraper {

    companion object {
        const val REDDIT_USER_AGENT = "android:com.suzu.downloader:v1.0 (by /u/SuzuDownloaderApp)"

        private val REDDIT_ID_PATTERN = Pattern.compile(
            "comments/([a-zA-Z0-9]+)",
            Pattern.CASE_INSENSITIVE
        )

        fun extractPostId(url: String): String? {
            val matcher = REDDIT_ID_PATTERN.matcher(url)
            return if (matcher.find()) matcher.group(1) else null
        }
    }

    override suspend fun extract(url: String): Result<MediaItem> = withContext(Dispatchers.IO) {
        runCatching {
            val canonicalUrl = resolveCanonicalPostUrl(url)
            val jsonUrl = "${canonicalUrl.substringBefore('?').trimEnd('/')}.json?raw_json=1"

            val request = Request.Builder()
                .url(jsonUrl)
                .header("User-Agent", REDDIT_USER_AGENT)
                .header("Cookie", buildRedditCookieHeader())
                .header("Accept", "application/json")
                .build()

            val jsonString = client.newCall(request).execute().use { response ->
                if (response.code == 403 || response.code == 429) {
                    throw IOException(AppStrings.get(R.string.err_reddit_rate_limited, "Reddit temporarily rate-limited access (HTTP %d). Please try again shortly.", response.code))
                }
                if (response.code == 404) {
                    throw IOException(AppStrings.get(R.string.err_reddit_not_found, "Reddit post not found or has been deleted."))
                }
                if (!response.isSuccessful) {
                    throw IOException(AppStrings.get(R.string.err_reddit_http_failed, "Failed to load Reddit data (HTTP %d).", response.code))
                }
                response.body?.string().orEmpty()
            }

            if (jsonString.isBlank()) {
                throw IOException(AppStrings.get(R.string.err_reddit_empty_response, "Empty Reddit data response."))
            }

            parseRedditJson(jsonString, canonicalUrl)
        }
    }

    /**
     * Mengikuti pengalihan (redirect) HTTP 301/302 pada share link modern (/s/<kode>)
     * atau shortlink redd.it/<id> hingga mendapatkan URL kanonikal postingan (/comments/<id>/...).
     */
    fun resolveCanonicalPostUrl(inputUrl: String): String {
        val trimmed = inputUrl.trim()
        val isShareOrShortLink = trimmed.contains("/s/", ignoreCase = true) ||
                trimmed.contains("redd.it/", ignoreCase = true)

        if (!isShareOrShortLink && trimmed.contains("/comments/", ignoreCase = true)) {
            return trimmed
        }

        return try {
            val req = Request.Builder()
                .url(trimmed)
                .header("User-Agent", REDDIT_USER_AGENT)
                .header("Cookie", buildRedditCookieHeader())
                .build()

            client.newCall(req).execute().use { resp ->
                val finalUrl = resp.request.url.toString()
                if (finalUrl.contains("/comments/", ignoreCase = true)) {
                    finalUrl
                } else {
                    trimmed
                }
            }
        } catch (_: Exception) {
            trimmed
        }
    }

    /**
     * Mem-parsing JSON respons dari Reddit API.
     */
    fun parseRedditJson(jsonString: String, originalUrl: String): MediaItem {
        val rootArray = JSONArray(jsonString)
        if (rootArray.length() == 0) {
            throw IOException(AppStrings.get(R.string.err_reddit_invalid_structure, "Invalid Reddit data structure."))
        }

        val listingObj = rootArray.getJSONObject(0)
        val children = listingObj.getJSONObject("data").getJSONArray("children")
        if (children.length() == 0) {
            throw IOException(AppStrings.get(R.string.err_reddit_post_not_found, "Reddit post content not found."))
        }

        val postData = children.getJSONObject(0).getJSONObject("data")

        // Tangani crosspost jika ada
        val actualData = if (postData.has("crosspost_parent_list") &&
            postData.getJSONArray("crosspost_parent_list").length() > 0
        ) {
            postData.getJSONArray("crosspost_parent_list").getJSONObject(0)
        } else {
            postData
        }

        val titleRaw = actualData.optString("title").ifBlank { "Reddit_Post" }
        val postId = actualData.optString("id").ifBlank {
            extractPostId(originalUrl) ?: System.currentTimeMillis().toString()
        }

        val cleanTitlePrefix = titleRaw
            .replace(Regex("[^a-zA-Z0-9_.-]"), "_")
            .trim('_')
            .take(40)
            .ifBlank { "Reddit_$postId" }

        val thumbnail = actualData.optString("thumbnail").takeIf {
            it.startsWith("http://", ignoreCase = true) || it.startsWith("https://", ignoreCase = true)
        }

        // 1. Periksa apakah konten berupa Video Reddit (v.redd.it)
        val redditVideo = actualData.optJSONObject("secure_media")?.optJSONObject("reddit_video")
            ?: actualData.optJSONObject("media")?.optJSONObject("reddit_video")

        if (redditVideo != null) {
            val fallbackUrl = redditVideo.optString("fallback_url").replace("&amp;", "&")
            if (fallbackUrl.isNotBlank()) {
                val hasAudio = redditVideo.optBoolean("has_audio", true)
                val baseUrl = fallbackUrl.substringBefore("DASH_")

                // Deteksi trek audio secara dinamis (anti-hardcode 404)
                val audioUrl = if (hasAudio && baseUrl.isNotBlank() && baseUrl != fallbackUrl) {
                    probeRedditAudioUrl(baseUrl)
                } else null

                val height = redditVideo.optInt("height", 720)
                val qualityLabel = if (height > 0) "${height}p" else "Video"
                val fileName = "Suzu_Reddit_${cleanTitlePrefix}_$postId.mp4"

                val formatOptions = mutableListOf<MediaFormatOption>()
                formatOptions.add(
                    MediaFormatOption(
                        id = "reddit_video_$qualityLabel",
                        label = AppStrings.get(R.string.format_video_full_quality_mp4, "Full Quality Video (%s MP4)", qualityLabel),
                        downloadUrl = fallbackUrl,
                        isVideo = true,
                        qualityLabel = qualityLabel,
                        ext = "mp4",
                        requiresAudioMux = audioUrl != null,
                    )
                )

                if (audioUrl != null) {
                    formatOptions.add(
                        MediaFormatOption(
                            id = "reddit_audio_track",
                            label = AppStrings.get(R.string.format_extract_audio_m4a, "Extract Audio Only (M4A)"),
                            downloadUrl = audioUrl,
                            isVideo = false,
                            qualityLabel = "Audio",
                            ext = "m4a",
                        )
                    )
                }

                return MediaItem(
                    title = fileName,
                    downloadUrls = listOf(fallbackUrl),
                    isVideo = true,
                    sourcePlatform = "Reddit",
                    thumbnailUri = thumbnail,
                    audioUrl = audioUrl,
                    formatOptions = formatOptions,
                    sourceUrl = originalUrl,
                )
            }
        }

        // 2. Periksa apakah konten berupa Galeri Multi-Foto (Carousel)
        if (actualData.optBoolean("is_gallery") || actualData.has("gallery_data")) {
            val galleryItems = actualData.optJSONObject("gallery_data")?.optJSONArray("items")
            val metadata = actualData.optJSONObject("media_metadata")

            if (galleryItems != null && metadata != null && galleryItems.length() > 0) {
                val photoUrls = mutableListOf<String>()
                val formatOptions = mutableListOf<MediaFormatOption>()

                formatOptions.add(
                    MediaFormatOption(
                        id = "reddit_all_photos",
                        label = AppStrings.get(R.string.format_download_all_photos, "Download All Photos (%d Images)", galleryItems.length()),
                        downloadUrl = "",
                        isVideo = false,
                        qualityLabel = AppStrings.get(R.string.format_all_count, "All (%d)", galleryItems.length()),
                    )
                )

                for (i in 0 until galleryItems.length()) {
                    val itemId = galleryItems.getJSONObject(i).optString("media_id")
                    val itemMeta = metadata.optJSONObject(itemId) ?: continue
                    val sObj = itemMeta.optJSONObject("s") ?: continue
                    val rawUrl = sObj.optString("u").ifBlank { sObj.optString("gif") }
                    val cleanUrl = rawUrl.replace("&amp;", "&")
                    if (cleanUrl.isNotBlank()) {
                        photoUrls.add(cleanUrl)
                        formatOptions.add(
                            MediaFormatOption(
                                id = "reddit_photo_${i + 1}",
                                label = AppStrings.get(R.string.format_photo_index, "Photo %d", i + 1),
                                downloadUrl = cleanUrl,
                                isVideo = false,
                                qualityLabel = AppStrings.get(R.string.format_photo_index, "Photo %d", i + 1),
                                ext = "jpg",
                            )
                        )
                    }
                }

                if (photoUrls.isNotEmpty()) {
                    return MediaItem(
                        title = "Suzu_Reddit_${cleanTitlePrefix}_$postId.jpg",
                        downloadUrls = photoUrls,
                        isVideo = false,
                        sourcePlatform = "Reddit",
                        thumbnailUri = photoUrls.firstOrNull() ?: thumbnail,
                        formatOptions = formatOptions,
                        sourceUrl = originalUrl,
                    )
                }
            }
        }

        // 3. Periksa apakah konten berupa Gambar Tunggal / GIF (i.redd.it / direct url)
        val directUrlRaw = actualData.optString("url_overridden_by_dest")
            .ifBlank { actualData.optString("url") }
            .replace("&amp;", "&")

        if (directUrlRaw.isNotBlank()) {
            val lower = directUrlRaw.lowercase()
            val isDirectMedia = lower.contains("i.redd.it") ||
                    lower.endsWith(".jpg") ||
                    lower.endsWith(".jpeg") ||
                    lower.endsWith(".png") ||
                    lower.endsWith(".webp") ||
                    lower.endsWith(".gif") ||
                    lower.endsWith(".mp4")

            if (isDirectMedia) {
                val isVideo = lower.endsWith(".mp4")
                val ext = when {
                    isVideo -> "mp4"
                    lower.endsWith(".gif") -> "gif"
                    lower.endsWith(".png") -> "png"
                    lower.endsWith(".webp") -> "webp"
                    else -> "jpg"
                }

                return MediaItem(
                    title = "Suzu_Reddit_${cleanTitlePrefix}_$postId.$ext",
                    downloadUrls = listOf(directUrlRaw),
                    isVideo = isVideo,
                    sourcePlatform = "Reddit",
                    thumbnailUri = if (!isVideo) directUrlRaw else thumbnail,
                    sourceUrl = originalUrl,
                )
            }
        }

        // 4. Periksa pratinjau gambar jika tidak ada direct media
        val previewImages = actualData.optJSONObject("preview")?.optJSONArray("images")
        if (previewImages != null && previewImages.length() > 0) {
            val firstImgSource = previewImages.getJSONObject(0).optJSONObject("source")
            val previewUrl = firstImgSource?.optString("url")?.replace("&amp;", "&")
            if (!previewUrl.isNullOrBlank()) {
                return MediaItem(
                    title = "Suzu_Reddit_${cleanTitlePrefix}_$postId.jpg",
                    downloadUrls = listOf(previewUrl),
                    isVideo = false,
                    sourcePlatform = "Reddit",
                    thumbnailUri = previewUrl,
                    sourceUrl = originalUrl,
                )
            }
        }

        throw IOException(AppStrings.get(R.string.err_reddit_no_media, "No downloadable video or image media found in this Reddit post."))
    }

    /**
     * Memverifikasi kandidat URL audio Reddit menggunakan HEAD request cepat
     * guna memastikan URL audio valid dan mencegah terjadinya HTTP 404 saat proses muxing.
     */
    fun probeRedditAudioUrl(baseUrl: String): String? {
        val candidates = listOf(
            "${baseUrl}DASH_AUDIO_128.mp4",
            "${baseUrl}DASH_audio.mp4",
            "${baseUrl}DASH_AUDIO_64.mp4",
            "${baseUrl}audio",
        )

        for (cand in candidates) {
            try {
                val req = Request.Builder()
                    .url(cand)
                    .head()
                    .header("User-Agent", REDDIT_USER_AGENT)
                    .header("Cookie", buildRedditCookieHeader())
                    .build()

                client.newCall(req).execute().use { resp ->
                    if (resp.isSuccessful) {
                        return cand
                    }
                }
            } catch (_: Exception) {
            }
        }

        return null
    }

    private fun buildRedditCookieHeader(): String {
        val saved = CookieStorageRepository.getSavedCookie(CookieStorageRepository.PLATFORM_REDDIT)
        if (saved.isNullOrBlank()) return "over18=1"
        return if (saved.contains("over18=", ignoreCase = true)) saved else "$saved; over18=1"
    }
}
