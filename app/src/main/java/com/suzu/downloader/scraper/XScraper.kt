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
import java.net.URLEncoder
import java.util.regex.Pattern
import kotlin.math.floor

/**
 * Scraper untuk mengekstraksi video, GIF, dan foto dari postingan status X / Twitter.
 */
class XScraper(
    private val client: OkHttpClient = NetworkClientProvider.defaultClient,
    private val cookieProvider: () -> String? = {
        CookieStorageRepository.getSavedCookie(CookieStorageRepository.PLATFORM_X)
    },
) : MediaScraper {

    companion object {
        private const val DESKTOP_USER_AGENT =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"
        private const val API_USER_AGENT = "SuzuDownloader/1.0"
        private const val X_FXTWITTER_API_URL = "https://api.fxtwitter.com/status/"
        private const val X_VXTWITTER_API_URL = "https://api.vxtwitter.com/Twitter/status/"
        private const val X_WEB_BEARER_TOKEN =
            "AAAAAAAAAAAAAAAAAAAAANRILgAAAAAAnNwIzUejRCOuH5E6I8xnZz4puTs%3D1Zv7ttfk8LF81IUq16cHjhLTvJu4FA33AGWWjCpTnA"
        private const val X_GRAPHQL_TWEET_URL =
            "https://x.com/i/api/graphql/OoGj62W04bQ0g4T1y6J7kA/TweetResultByRestId"
    }

    private data class ParsedVideoVariant(
        val bitrate: Int,
        val url: String,
    )

    private data class ParsedVideoEntry(
        val isGif: Boolean,
        val width: Int,
        val height: Int,
        val thumbnailUrl: String?,
        val variants: List<ParsedVideoVariant>,
    ) {
        val bestUrl: String?
            get() = variants.maxByOrNull { it.bitrate }?.url
    }

    private data class ParsedPhotoEntry(
        val url: String,
        val width: Int,
        val height: Int,
    )

    private val tweetIdPattern = Pattern.compile("status(?:es)?/([0-9]+)")

    override suspend fun extract(url: String): Result<MediaItem> = withContext(Dispatchers.IO) {
        runCatching {
            val matcher = tweetIdPattern.matcher(url)
            val tweetId = if (matcher.find()) {
                matcher.group(1) ?: throw IllegalArgumentException(
                    AppStrings.get(R.string.err_x_no_tweet_id, "Could not extract tweet ID from URL")
                )
            } else {
                throw IllegalArgumentException(
                    AppStrings.get(R.string.err_x_invalid_url, "Invalid X/Twitter URL format")
                )
            }

            // 1. Ekstraksi via FxTwitter API (Publik, mendukung multi-GIF, multi-video, foto orig, dan multi-bitrate)
            extractViaFxTwitter(tweetId, url)?.let { return@runCatching it }

            // 2. Fallback publik via VxTwitter API (jika FxTwitter gagal atau rate-limit)
            extractViaVxTwitter(tweetId, url)?.let { return@runCatching it }

            // 3. Fallback via Twitter Syndication API (dengan token yang dihitung secara valid)
            extractViaSyndication(tweetId, url)?.let { return@runCatching it }

            // 4. Ekstraksi Terautentikasi via X GraphQL (untuk akun privat / konten NSFW / dibatasi login)
            val cookies = cookieProvider()?.takeIf { it.isNotBlank() }
            if (!cookies.isNullOrBlank()) {
                try {
                    val authItem = extractViaAuthenticatedGraphQl(tweetId, cookies, url)
                    if (authItem != null) return@runCatching authItem
                } catch (_: Exception) {
                    // Lanjut ke fallback OpenGraph
                }
            }

            // 5. Fallback terakhir: Ekstraksi via OpenGraph HTML tags (dengan Cookie jika tersedia)
            var videoUrl: String? = null
            val imageUrls = mutableListOf<String>()
            val pageRequestBuilder = Request.Builder()
                .url(url)
                .header("User-Agent", DESKTOP_USER_AGENT)
                .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
            if (!cookies.isNullOrBlank()) {
                pageRequestBuilder.header("Cookie", cookies)
            }

            try {
                client.newCall(pageRequestBuilder.build()).execute().use { response ->
                    if (response.isSuccessful) {
                        val html = response.body?.string().orEmpty()
                        val doc = Jsoup.parse(html)

                        val ogVideo = doc.selectFirst(
                            "meta[property=og:video:secure_url], meta[property=og:video:url], meta[property=og:video]"
                        )?.attr("content")
                        val ogImage = doc.selectFirst("meta[property=og:image]")?.attr("content")

                        if (!ogVideo.isNullOrBlank()) videoUrl = ogVideo
                        if (!ogImage.isNullOrBlank() && !ogImage.contains("abs.twimg.com")) {
                            imageUrls.add(ogImage)
                        }
                    }
                }
            } catch (_: Exception) {
                // Abaikan dan lempar error standar di bawah
            }

            val isVideo = videoUrl != null
            val downloadUrls = if (isVideo) listOf(videoUrl!!) else imageUrls

            if (downloadUrls.isEmpty()) {
                throw IOException(
                    AppStrings.get(
                        R.string.err_x_no_media,
                        "Failed to extract X/Twitter media. The post may have no media or the account is restricted."
                    )
                )
            }

            val formatOptions = mutableListOf<MediaFormatOption>()
            val isCarousel = !isVideo && imageUrls.size > 1
            if (isCarousel) {
                formatOptions.add(
                    MediaFormatOption(
                        id = "x_all_photos",
                        label = AppStrings.get(
                            R.string.format_download_all_photos,
                            "Download All Photos (%d Images)",
                            imageUrls.size
                        ),
                        downloadUrl = imageUrls.first(),
                        isVideo = false,
                        qualityLabel = "${imageUrls.size} Foto",
                        ext = "jpg",
                        batchUrls = imageUrls,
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
                thumbnailUri = downloadUrls.firstOrNull(),
                formatOptions = formatOptions,
                isCarousel = isCarousel,
                sourceUrl = url,
            )
        }
    }

    private fun extractViaFxTwitter(tweetId: String, sourceUrl: String): MediaItem? {
        val request = Request.Builder()
            .url("$X_FXTWITTER_API_URL$tweetId")
            .header("Accept", "application/json")
            .header("User-Agent", API_USER_AGENT)
            .build()

        return try {
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return null
                val body = response.body?.string().orEmpty()
                parseFxTwitterJson(body, tweetId, sourceUrl)
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun extractViaVxTwitter(tweetId: String, sourceUrl: String): MediaItem? {
        val request = Request.Builder()
            .url("$X_VXTWITTER_API_URL$tweetId")
            .header("Accept", "application/json")
            .header("User-Agent", API_USER_AGENT)
            .build()

        return try {
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return null
                val body = response.body?.string().orEmpty()
                parseVxTwitterJson(body, tweetId, sourceUrl)
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun extractViaSyndication(tweetId: String, sourceUrl: String): MediaItem? {
        val token = computeSyndicationToken(tweetId)
        val syndicationUrl = "https://cdn.syndication.twimg.com/tweet-result?id=$tweetId&lang=en&token=$token"
        val syndicationRequest = Request.Builder()
            .url(syndicationUrl)
            .header("Accept", "application/json")
            .header("Origin", "https://platform.twitter.com")
            .header("Referer", "https://platform.twitter.com/")
            .build()

        return try {
            client.newCall(syndicationRequest).execute().use { response ->
                if (!response.isSuccessful) return null
                val body = response.body?.string().orEmpty()
                if (!body.trimStart().startsWith("{")) return null
                val json = JSONObject(body)
                val mediaArray = json.optJSONArray("mediaDetails") ?: return null
                val author = json.optJSONObject("user")?.optString("screen_name")?.takeIf { it.isNotBlank() }
                parseTweetMediaArray(mediaArray, tweetId, sourceUrl, author)
            }
        } catch (_: Exception) {
            null
        }
    }

    internal fun computeSyndicationToken(tweetId: String): String {
        val idNum = tweetId.toDoubleOrNull() ?: return "x"
        val value = (idNum / 1e15) * Math.PI
        val digits = "0123456789abcdefghijklmnopqrstuvwxyz"
        var intPart = floor(value)
        var fracPart = value - intPart
        val intBuf = StringBuilder()
        if (intPart == 0.0) {
            intBuf.append('0')
        } else {
            while (intPart > 0.0) {
                val rem = (intPart % 36.0).toInt().coerceIn(0, 35)
                intBuf.append(digits[rem])
                intPart = floor(intPart / 36.0)
            }
            intBuf.reverse()
        }
        val fracBuf = StringBuilder()
        for (i in 0 until 12) {
            if (fracPart <= 0.0) break
            fracPart *= 36.0
            val digit = floor(fracPart).toInt().coerceIn(0, 35)
            fracBuf.append(digits[digit])
            fracPart -= digit
        }
        return (intBuf.toString() + fracBuf.toString()).replace("0", "").ifBlank { "x" }
    }

    private fun extractViaAuthenticatedGraphQl(
        tweetId: String,
        cookies: String,
        sourceUrl: String? = null,
    ): MediaItem? {
        val variables = JSONObject().apply {
            put("tweetId", tweetId)
            put("withCommunity", false)
            put("includePromotedContent", false)
            put("withVoice", false)
        }.toString()
        val features = JSONObject().apply {
            put("creator_subscriptions_tweet_preview_api_enabled", true)
            put("tweetypie_unmention_optimization_enabled", true)
            put("responsive_web_edit_tweet_api_enabled", true)
            put("graphql_is_translatable_rweb_tweet_is_translatable_enabled", true)
            put("view_counts_everywhere_api_enabled", true)
            put("longform_notetweets_consumption_enabled", true)
            put("responsive_web_twitter_article_tweet_consumption_enabled", false)
            put("tweet_awards_web_tipping_enabled", false)
            put("freedom_of_speech_not_reach_fetch_enabled", true)
            put("standardized_nudges_misinfo", true)
            put("tweet_with_visibility_results_prefer_gql_limited_actions_policy_enabled", true)
            put("longform_notetweets_rich_text_read_enabled", true)
            put("longform_notetweets_inline_media_enabled", true)
            put("responsive_web_graphql_exclude_directive_enabled", true)
            put("verified_phone_label_enabled", false)
            put("responsive_web_media_download_video_enabled", false)
            put("responsive_web_graphql_skip_user_profile_image_extensions_enabled", false)
            put("responsive_web_graphql_timeline_navigation_enabled", true)
            put("responsive_web_enhance_cards_enabled", false)
        }.toString()

        val graphQlUrl = "$X_GRAPHQL_TWEET_URL?variables=${URLEncoder.encode(variables, "UTF-8")}&features=${URLEncoder.encode(features, "UTF-8")}"
        val reqBuilder = Request.Builder()
            .url(graphQlUrl)
            .header("User-Agent", DESKTOP_USER_AGENT)
            .header("Accept", "*/*")
            .header("Authorization", "Bearer $X_WEB_BEARER_TOKEN")
            .header("Cookie", cookies)
            .header("Referer", "https://x.com/i/status/$tweetId")
            .header("x-twitter-active-user", "yes")
            .header("x-twitter-auth-type", "OAuth2Session")
        val ct0 = CookieStorageRepository.extractCookieValue(cookies, "ct0")
        if (!ct0.isNullOrBlank()) {
            reqBuilder.header("x-csrf-token", ct0)
        }

        return client.newCall(reqBuilder.build()).execute().use { resp ->
            if (!resp.isSuccessful) return null
            val body = resp.body?.string().orEmpty()
            parseGraphQlJson(body, tweetId, sourceUrl)
        }
    }

    fun parseFxTwitterJson(
        jsonString: String,
        tweetId: String,
        sourceUrl: String? = null,
    ): MediaItem? {
        if (!jsonString.trimStart().startsWith("{")) return null
        val root = try {
            JSONObject(jsonString)
        } catch (_: Exception) {
            return null
        }
        if (root.optInt("code", 200) != 200) return null
        val tweet = root.optJSONObject("tweet") ?: return null
        val author = tweet.optJSONObject("author")?.optString("screen_name")?.takeIf { it.isNotBlank() }
        val mediaObj = tweet.optJSONObject("media") ?: return null

        val allItems = mutableListOf<JSONObject>()
        val allArray = mediaObj.optJSONArray("all")
        if (allArray != null && allArray.length() > 0) {
            for (i in 0 until allArray.length()) {
                allArray.optJSONObject(i)?.let { allItems.add(it) }
            }
        } else {
            mediaObj.optJSONArray("videos")?.let { arr ->
                for (i in 0 until arr.length()) arr.optJSONObject(i)?.let { allItems.add(it) }
            }
            mediaObj.optJSONArray("photos")?.let { arr ->
                for (i in 0 until arr.length()) arr.optJSONObject(i)?.let { allItems.add(it) }
            }
        }

        if (allItems.isEmpty()) return null

        val videoEntries = mutableListOf<ParsedVideoEntry>()
        val photoEntries = mutableListOf<ParsedPhotoEntry>()

        for (media in allItems) {
            val type = media.optString("type").lowercase()
            val directUrl = media.optString("url").takeIf { it.isNotBlank() }
            val width = media.optInt("width", 0)
            val height = media.optInt("height", 0)

            if (type == "video" || type == "gif" || type == "animated_gif") {
                val thumbUrl = media.optString("thumbnail_url").takeIf { it.isNotBlank() }
                val variantList = mutableListOf<ParsedVideoVariant>()
                val seenUrls = mutableSetOf<String>()

                val variants = media.optJSONArray("variants")
                if (variants != null) {
                    for (j in 0 until variants.length()) {
                        val variant = variants.optJSONObject(j) ?: continue
                        val contentType = variant.optString("content_type")
                        val vUrl = variant.optString("url")
                        if (contentType == "video/mp4" && vUrl.isNotBlank() && seenUrls.add(vUrl)) {
                            variantList.add(ParsedVideoVariant(variant.optInt("bitrate", 0), vUrl))
                        }
                    }
                }

                if (variantList.isEmpty()) {
                    val formats = media.optJSONArray("formats")
                    if (formats != null) {
                        for (j in 0 until formats.length()) {
                            val format = formats.optJSONObject(j) ?: continue
                            val container = format.optString("container").lowercase()
                            val fUrl = format.optString("url")
                            if (container == "mp4" && fUrl.isNotBlank() && seenUrls.add(fUrl)) {
                                variantList.add(ParsedVideoVariant(format.optInt("bitrate", 0), fUrl))
                            }
                        }
                    }
                }

                if (variantList.isEmpty() && directUrl != null && !directUrl.contains(".m3u8")) {
                    variantList.add(ParsedVideoVariant(0, directUrl))
                }

                if (variantList.isNotEmpty()) {
                    variantList.sortByDescending { it.bitrate }
                    val isGif = type == "gif" ||
                        type == "animated_gif" ||
                        variantList.any { it.url.contains("/tweet_video/") }
                    videoEntries.add(
                        ParsedVideoEntry(
                            isGif = isGif,
                            width = width,
                            height = height,
                            thumbnailUrl = thumbUrl,
                            variants = variantList,
                        )
                    )
                }
            } else if (type == "photo" || type == "image") {
                if (directUrl != null) {
                    photoEntries.add(ParsedPhotoEntry(url = directUrl, width = width, height = height))
                }
            }
        }

        return buildMediaItem(
            tweetId = tweetId,
            videoEntries = videoEntries,
            photoEntries = photoEntries,
            sourceUrl = sourceUrl,
            author = author,
        )
    }

    fun parseVxTwitterJson(
        jsonString: String,
        tweetId: String,
        sourceUrl: String? = null,
    ): MediaItem? {
        if (!jsonString.trimStart().startsWith("{")) return null
        val root = try {
            JSONObject(jsonString)
        } catch (_: Exception) {
            return null
        }
        val mediaArray = root.optJSONArray("media_extended") ?: return null
        if (mediaArray.length() == 0) return null
        val author = root.optString("user_screen_name").takeIf { it.isNotBlank() }

        val videoEntries = mutableListOf<ParsedVideoEntry>()
        val photoEntries = mutableListOf<ParsedPhotoEntry>()

        for (i in 0 until mediaArray.length()) {
            val media = mediaArray.optJSONObject(i) ?: continue
            val type = media.optString("type").lowercase()
            val directUrl = media.optString("url").takeIf { it.isNotBlank() } ?: continue
            val sizeObj = media.optJSONObject("size")
            val width = sizeObj?.optInt("width", 0) ?: 0
            val height = sizeObj?.optInt("height", 0) ?: 0

            if (type == "video" || type == "gif" || type == "animated_gif") {
                val thumbUrl = media.optString("thumbnail_url").takeIf { it.isNotBlank() }
                val isGif = type == "gif" || type == "animated_gif" || directUrl.contains("/tweet_video/")
                videoEntries.add(
                    ParsedVideoEntry(
                        isGif = isGif,
                        width = width,
                        height = height,
                        thumbnailUrl = thumbUrl,
                        variants = listOf(ParsedVideoVariant(0, directUrl)),
                    )
                )
            } else if (type == "image" || type == "photo") {
                photoEntries.add(ParsedPhotoEntry(url = directUrl, width = width, height = height))
            }
        }

        return buildMediaItem(
            tweetId = tweetId,
            videoEntries = videoEntries,
            photoEntries = photoEntries,
            sourceUrl = sourceUrl,
            author = author,
        )
    }

    fun parseGraphQlJson(
        jsonString: String,
        tweetId: String,
        sourceUrl: String? = null,
    ): MediaItem? {
        if (!jsonString.trimStart().startsWith("{")) return null
        val root = try {
            JSONObject(jsonString)
        } catch (_: Exception) {
            return null
        }
        val rawResult = root.optJSONObject("data")
            ?.optJSONObject("tweetResult")
            ?.optJSONObject("result")
            ?: return null

        val tweetObj = if (rawResult.optString("__typename") == "TweetWithVisibilityResults") {
            rawResult.optJSONObject("tweet") ?: rawResult
        } else {
            rawResult
        }

        val legacy = tweetObj.optJSONObject("legacy") ?: return null
        val mediaArray = legacy.optJSONObject("extended_entities")?.optJSONArray("media")
            ?: legacy.optJSONObject("entities")?.optJSONArray("media")
            ?: return null

        return parseTweetMediaArray(mediaArray, tweetId, sourceUrl)
    }

    private fun parseTweetMediaArray(
        mediaArray: JSONArray,
        tweetId: String,
        sourceUrl: String? = null,
        author: String? = null,
    ): MediaItem? {
        val videoEntries = mutableListOf<ParsedVideoEntry>()
        val photoEntries = mutableListOf<ParsedPhotoEntry>()

        for (i in 0 until mediaArray.length()) {
            val media = mediaArray.optJSONObject(i) ?: continue
            val type = media.optString("type").lowercase()

            if (type == "video" || type == "animated_gif" || type == "gif") {
                val previewImage = media.optString("media_url_https").takeIf { it.isNotBlank() }
                val originalInfo = media.optJSONObject("original_info")
                val width = originalInfo?.optInt("width", 0) ?: 0
                val height = originalInfo?.optInt("height", 0) ?: 0
                val videoInfo = media.optJSONObject("video_info") ?: continue
                val variants = videoInfo.optJSONArray("variants") ?: continue

                val variantList = mutableListOf<ParsedVideoVariant>()
                val seenUrls = mutableSetOf<String>()
                for (j in 0 until variants.length()) {
                    val variant = variants.optJSONObject(j) ?: continue
                    val contentType = variant.optString("content_type")
                    if (contentType == "video/mp4") {
                        val bitrate = variant.optInt("bitrate", 0)
                        val vUrl = variant.optString("url")
                        if (vUrl.isNotBlank() && seenUrls.add(vUrl)) {
                            variantList.add(ParsedVideoVariant(bitrate, vUrl))
                        }
                    }
                }

                if (variantList.isNotEmpty()) {
                    variantList.sortByDescending { it.bitrate }
                    val isGif = type == "animated_gif" ||
                        type == "gif" ||
                        variantList.any { it.url.contains("/tweet_video/") }
                    videoEntries.add(
                        ParsedVideoEntry(
                            isGif = isGif,
                            width = width,
                            height = height,
                            thumbnailUrl = previewImage,
                            variants = variantList,
                        )
                    )
                }
            } else if (type == "photo") {
                val photoUrl = media.optString("media_url_https").takeIf { it.isNotBlank() }
                if (photoUrl != null) {
                    val originalInfo = media.optJSONObject("original_info")
                    photoEntries.add(
                        ParsedPhotoEntry(
                            url = photoUrl,
                            width = originalInfo?.optInt("width", 0) ?: 0,
                            height = originalInfo?.optInt("height", 0) ?: 0,
                        )
                    )
                }
            }
        }

        return buildMediaItem(
            tweetId = tweetId,
            videoEntries = videoEntries,
            photoEntries = photoEntries,
            sourceUrl = sourceUrl,
            author = author,
        )
    }

    private fun buildMediaItem(
        tweetId: String,
        videoEntries: List<ParsedVideoEntry>,
        photoEntries: List<ParsedPhotoEntry>,
        sourceUrl: String? = null,
        author: String? = null,
    ): MediaItem? {
        val videoUrls = videoEntries.mapNotNull { it.bestUrl }
        val photoUrls = photoEntries.map { it.url }

        val hasVideos = videoUrls.isNotEmpty()
        val downloadUrls = if (hasVideos) videoUrls else photoUrls
        if (downloadUrls.isEmpty()) return null

        val formatOptions = mutableListOf<MediaFormatOption>()

        if (videoEntries.size == 1) {
            val entry = videoEntries.first()
            val bestUrl = entry.bestUrl
            if (entry.isGif && bestUrl != null) {
                val dimLabel = if (entry.width > 0 && entry.height > 0) " (${entry.width}x${entry.height})" else ""
                formatOptions.add(
                    MediaFormatOption(
                        id = "x_gif_0",
                        label = "GIF MP4$dimLabel",
                        downloadUrl = bestUrl,
                        isVideo = true,
                        qualityLabel = "GIF",
                        ext = "mp4",
                    )
                )
            } else {
                for (variant in entry.variants) {
                    val (label, quality) = formatVideoQuality(variant.bitrate, entry.width, entry.height)
                    formatOptions.add(
                        MediaFormatOption(
                            id = "x_${variant.bitrate}",
                            label = label,
                            downloadUrl = variant.url,
                            isVideo = true,
                            qualityLabel = quality,
                            ext = "mp4",
                        )
                    )
                }
                if (bestUrl != null) {
                    formatOptions.add(
                        MediaFormatOption(
                            id = "x_audio",
                            label = AppStrings.get(R.string.format_audio_only_m4a, "Audio Only (M4A)"),
                            downloadUrl = bestUrl,
                            isVideo = false,
                            qualityLabel = "Audio",
                            ext = "m4a",
                        )
                    )
                }
            }
        } else if (videoEntries.size > 1) {
            val allGifs = videoEntries.all { it.isGif }
            val countLabel = if (allGifs) "${videoEntries.size} GIF" else "${videoEntries.size} Video"
            formatOptions.add(
                MediaFormatOption(
                    id = "x_all_videos",
                    label = AppStrings.get(
                        R.string.format_download_all_slides,
                        "Download All Slides (%d Media)",
                        videoUrls.size
                    ),
                    downloadUrl = videoUrls.first(),
                    isVideo = true,
                    qualityLabel = countLabel,
                    ext = "mp4",
                    batchUrls = videoUrls,
                )
            )
            videoEntries.forEachIndexed { index, entry ->
                val bestUrl = entry.bestUrl ?: return@forEachIndexed
                val dimLabel = if (entry.width > 0 && entry.height > 0) " (${entry.width}x${entry.height})" else ""
                val itemName = if (entry.isGif) "GIF" else "Video"
                formatOptions.add(
                    MediaFormatOption(
                        id = if (entry.isGif) "x_gif_${index + 1}" else "x_video_${index + 1}",
                        label = "$itemName #${index + 1}$dimLabel",
                        downloadUrl = bestUrl,
                        isVideo = true,
                        qualityLabel = "$itemName ${index + 1}",
                        ext = "mp4",
                    )
                )
            }
        }

        if (photoUrls.size > 1) {
            formatOptions.add(
                MediaFormatOption(
                    id = "x_all_photos",
                    label = AppStrings.get(
                        R.string.format_download_all_photos,
                        "Download All Photos (%d Images)",
                        photoUrls.size
                    ),
                    downloadUrl = photoUrls.first(),
                    isVideo = false,
                    qualityLabel = "${photoUrls.size} Foto",
                    ext = "jpg",
                    batchUrls = photoUrls,
                )
            )
        }
        if (photoUrls.size > 1 || (hasVideos && photoUrls.isNotEmpty())) {
            photoEntries.forEachIndexed { index, photo ->
                val dimLabel = if (photo.width > 0 && photo.height > 0) " (${photo.width}x${photo.height})" else ""
                formatOptions.add(
                    MediaFormatOption(
                        id = "x_photo_${index + 1}",
                        label = "Foto #${index + 1}$dimLabel",
                        downloadUrl = photo.url,
                        isVideo = false,
                        qualityLabel = "Foto ${index + 1}",
                        ext = "jpg",
                    )
                )
            }
        }

        val isCarousel = downloadUrls.size > 1
        val extension = if (hasVideos) "mp4" else "jpg"
        val title = "Suzu_X_${tweetId}_${System.currentTimeMillis()}.$extension"
        val thumbnailUri = videoEntries.firstOrNull { !it.thumbnailUrl.isNullOrBlank() }?.thumbnailUrl
            ?: photoUrls.firstOrNull()
            ?: downloadUrls.firstOrNull()

        return MediaItem(
            title = title,
            downloadUrls = downloadUrls,
            isVideo = hasVideos,
            sourcePlatform = "X",
            thumbnailUri = thumbnailUri,
            formatOptions = formatOptions,
            isCarousel = isCarousel,
            sourceUrl = sourceUrl,
            author = author,
        )
    }

    private fun formatVideoQuality(bitrate: Int, width: Int, height: Int): Pair<String, String> = when {
        bitrate >= 2_000_000 -> "1080p (Full HD)" to "1080p"
        bitrate >= 800_000 -> "720p (HD)" to "720p"
        bitrate >= 400_000 -> "480p (SD)" to "480p"
        bitrate > 0 -> "360p (Hemat Kuota)" to "360p"
        width > 0 && height > 0 -> "MP4 (${width}x${height})" to "${width}x${height}"
        else -> "Original (MP4)" to "Original"
    }
}

