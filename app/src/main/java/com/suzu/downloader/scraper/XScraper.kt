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

/**
 * Scraper untuk mengekstraksi video dan foto dari postingan status X / Twitter.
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
        private const val X_WEB_BEARER_TOKEN =
            "AAAAAAAAAAAAAAAAAAAAANRILgAAAAAAnNwIzUejRCOuH5E6I8xnZz4puTs%3D1Zv7ttfk8LF81IUq16cHjhLTvJu4FA33AGWWjCpTnA"
        private const val X_GRAPHQL_TWEET_URL =
            "https://x.com/i/api/graphql/OoGj62W04bQ0g4T1y6J7kA/TweetResultByRestId"
    }

    private val tweetIdPattern = Pattern.compile("status/([0-9]+)")

    override suspend fun extract(url: String): Result<MediaItem> = withContext(Dispatchers.IO) {
        runCatching {
            val matcher = tweetIdPattern.matcher(url)
            val tweetId = if (matcher.find()) {
                matcher.group(1) ?: throw IllegalArgumentException(AppStrings.get(R.string.err_x_no_tweet_id, "Could not extract tweet ID from URL"))
            } else {
                throw IllegalArgumentException(AppStrings.get(R.string.err_x_invalid_url, "Invalid X/Twitter URL format"))
            }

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
                        val mediaArray = json.optJSONArray("mediaDetails")
                        if (mediaArray != null) {
                            val parsed = parseTweetMediaArray(mediaArray, tweetId)
                            if (parsed != null) return@runCatching parsed
                        }
                    }
                }
            } catch (_: Exception) {
                // Lanjut ke fallback terautentikasi / HTML jika syndication API gagal
            }

            // 2. Ekstraksi Terautentikasi via X GraphQL (untuk konten NSFW / sensitif / dibatasi login)
            val cookies = cookieProvider()?.takeIf { it.isNotBlank() }
            if (!cookies.isNullOrBlank()) {
                try {
                    val authItem = extractViaAuthenticatedGraphQl(tweetId, cookies)
                    if (authItem != null) return@runCatching authItem
                } catch (_: Exception) {
                    // Lanjut ke fallback OpenGraph
                }
            }

            // 3. Fallback: Ekstraksi via OpenGraph HTML tags (dengan Cookie jika tersedia)
            var videoUrl: String? = null
            val imageUrls = mutableListOf<String>()
            val pageRequestBuilder = Request.Builder()
                .url(url)
                .header("User-Agent", DESKTOP_USER_AGENT)
                .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
            if (!cookies.isNullOrBlank()) {
                pageRequestBuilder.header("Cookie", cookies)
            }

            client.newCall(pageRequestBuilder.build()).execute().use { response ->
                if (response.isSuccessful) {
                    val html = response.body?.string().orEmpty()
                    val doc = Jsoup.parse(html)

                    val ogVideo = doc.selectFirst("meta[property=og:video:url], meta[property=og:video]")?.attr("content")
                    val ogImage = doc.selectFirst("meta[property=og:image]")?.attr("content")

                    if (!ogVideo.isNullOrBlank()) videoUrl = ogVideo
                    if (!ogImage.isNullOrBlank()) imageUrls.add(ogImage)
                }
            }

            val isVideo = videoUrl != null
            val downloadUrls = if (isVideo) listOf(videoUrl!!) else imageUrls

            if (downloadUrls.isEmpty()) {
                throw IOException(AppStrings.get(R.string.err_x_no_media, "Failed to extract X/Twitter media. The post may have no media or the account is restricted."))
            }

            val formatOptions = mutableListOf<MediaFormatOption>()
            val isCarousel = !isVideo && imageUrls.size > 1
            if (isCarousel) {
                formatOptions.add(
                    MediaFormatOption(
                        id = "x_all_photos",
                        label = AppStrings.get(R.string.format_download_all_photos, "Download All Photos (%d Images)", imageUrls.size),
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
                thumbnailUri = downloadUrls.firstOrNull(),
                formatOptions = formatOptions,
                isCarousel = isCarousel,
            )
        }
    }

    private fun extractViaAuthenticatedGraphQl(tweetId: String, cookies: String): MediaItem? {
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
            parseGraphQlJson(body, tweetId)
        }
    }

    fun parseGraphQlJson(jsonString: String, tweetId: String): MediaItem? {
        if (jsonString.isBlank()) return null
        val root = JSONObject(jsonString)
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

        return parseTweetMediaArray(mediaArray, tweetId)
    }

    private fun parseTweetMediaArray(mediaArray: JSONArray, tweetId: String): MediaItem? {
        var videoUrl: String? = null
        val imageUrls = mutableListOf<String>()
        var previewImage: String? = null
        val formatOptions = mutableListOf<MediaFormatOption>()

        for (i in 0 until mediaArray.length()) {
            val media = mediaArray.optJSONObject(i) ?: continue
            val type = media.optString("type")

            if (type == "video" || type == "animated_gif") {
                previewImage = media.optString("media_url_https").takeIf { it.isNotBlank() }
                val videoInfo = media.optJSONObject("video_info") ?: continue
                val variants = videoInfo.optJSONArray("variants") ?: continue

                var maxBitrate = -1
                var bestVariantUrl: String? = null
                val videoVariants = mutableListOf<Pair<Int, String>>()

                for (j in 0 until variants.length()) {
                    val variant = variants.optJSONObject(j) ?: continue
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

                if (bestVariantUrl != null && videoUrl == null) {
                    videoUrl = bestVariantUrl
                    formatOptions.add(
                        MediaFormatOption(
                            id = "x_audio",
                            label = AppStrings.get(R.string.format_audio_only_m4a, "Audio Only (M4A)"),
                            downloadUrl = bestVariantUrl,
                            isVideo = false,
                            qualityLabel = "Audio",
                            ext = "m4a",
                        )
                    )
                }
            } else if (type == "photo") {
                val photoUrl = media.optString("media_url_https").takeIf { it.isNotBlank() }
                if (photoUrl != null) {
                    imageUrls.add(photoUrl)
                }
            }
        }

        val isVideo = videoUrl != null
        val downloadUrls = if (isVideo) listOf(videoUrl!!) else imageUrls
        if (downloadUrls.isEmpty()) return null

        val isCarousel = !isVideo && imageUrls.size > 1
        if (isCarousel) {
            formatOptions.add(
                MediaFormatOption(
                    id = "x_all_photos",
                    label = AppStrings.get(R.string.format_download_all_photos, "Download All Photos (%d Images)", imageUrls.size),
                    downloadUrl = imageUrls.first(),
                    isVideo = false,
                    qualityLabel = "${imageUrls.size} Foto",
                )
            )
        }

        val extension = if (isVideo) "mp4" else "jpg"
        val title = "Suzu_X_${tweetId}_${System.currentTimeMillis()}.$extension"

        return MediaItem(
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
