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

    private val highlightPattern = Pattern.compile(
        "/stories/highlights/([0-9a-zA-Z_-]+)",
        Pattern.CASE_INSENSITIVE
    )

    private val storyPattern = Pattern.compile(
        "/stories/([a-zA-Z0-9_.-]+)(?:/([0-9]+))?",
        Pattern.CASE_INSENSITIVE
    )

    override suspend fun extract(url: String): Result<MediaItem> = withContext(Dispatchers.IO) {
        runCatching {
            val cookies = cookieProvider()?.takeIf { it.isNotBlank() }

            // 0. Cek apakah URL merupakan Instagram Story atau Highlight
            val highlightMatcher = highlightPattern.matcher(url)
            val isHighlight = highlightMatcher.find()
            val storyMatcher = storyPattern.matcher(url)
            val isStory = !isHighlight && storyMatcher.find() && !url.contains("/stories/highlights/")

            if (isHighlight || isStory) {
                return@runCatching extractStoryOrHighlight(url, cookies, isHighlight, highlightMatcher, storyMatcher)
            }

            val matcher = shortcodePattern.matcher(url)
            val shortcode = if (matcher.find()) matcher.group(1) ?: "IG_${System.currentTimeMillis()}" else "IG_${System.currentTimeMillis()}"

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
     * Mengekstrak Instagram Stories atau Highlights via reels_media API.
     * Memerlukan session cookies dari akun Instagram pengguna.
     */
    private fun extractStoryOrHighlight(
        url: String,
        cookies: String?,
        isHighlight: Boolean,
        highlightMatcher: java.util.regex.Matcher,
        storyMatcher: java.util.regex.Matcher
    ): MediaItem {
        if (cookies.isNullOrBlank()) {
            throw IOException("Mengunduh Instagram Stories atau Highlights memerlukan sesi login. Silakan login ke akun Instagram Anda di menu Pengaturan > Akun & Cookies.")
        }

        val reelId: String
        val targetMediaId: String?
        val identifier: String

        if (isHighlight) {
            val highlightId = highlightMatcher.group(1).orEmpty()
            if (highlightId.isBlank()) {
                throw IOException("ID Highlight Instagram tidak valid")
            }
            reelId = "highlight:$highlightId"
            targetMediaId = extractQueryParam(url, "story_media_id")
            identifier = "highlight_$highlightId"
        } else {
            val username = storyMatcher.group(1).orEmpty()
            if (username.isBlank()) {
                throw IOException("Username Instagram Story tidak valid")
            }
            targetMediaId = storyMatcher.group(2)?.takeIf { it.isNotBlank() }
            identifier = username

            // Resolusi username ke numeric user ID via web_profile_info
            val numericUserId = fetchUserIdFromUsername(username, cookies)
                ?: throw IOException("Tidak dapat menemukan ID pengguna untuk akun '@$username'. Akun mungkin diprivat, dinonaktifkan, atau sesi cookies Anda telah kadaluwarsa.")
            reelId = numericUserId
        }

        val reelsJson = fetchReelsMedia(reelId, cookies)
            ?: throw IOException("Gagal mengakses endpoint reels media Instagram. Pastikan akun Anda telah mem-follow akun ini jika privat.")

        return parseReelsMediaResponse(reelsJson, reelId, targetMediaId, identifier)
            ?: throw IOException("Tidak ada Story atau Highlight aktif yang ditemukan untuk tautan ini (mungkin telah kadaluwarsa lebih dari 24 jam atau telah dihapus).")
    }

    /**
     * Mengambil numeric user ID dari username via endpoint web_profile_info.
     */
    fun fetchUserIdFromUsername(username: String, cookies: String): String? {
        val profileUrl = "https://www.instagram.com/api/v1/users/web_profile_info/?username=$username"
        val reqBuilder = Request.Builder()
            .url(profileUrl)
            .header("User-Agent", DESKTOP_USER_AGENT)
            .header("Accept", "*/*")
            .header("X-IG-App-ID", IG_APP_ID)
            .header("X-Requested-With", "XMLHttpRequest")
            .header("Referer", "https://www.instagram.com/$username/")
            .header("Cookie", cookies)

        val csrf = CookieStorageRepository.extractCookieValue(cookies, "csrftoken")
        if (!csrf.isNullOrBlank()) {
            reqBuilder.header("X-CSRFToken", csrf)
        }

        return try {
            client.newCall(reqBuilder.build()).execute().use { response ->
                if (response.isSuccessful) {
                    val body = response.body?.string().orEmpty()
                    parseUserIdFromProfileJson(body)
                } else null
            }
        } catch (_: Exception) {
            null
        }
    }

    /**
     * Mem-parsing numeric user ID dari JSON web_profile_info.
     */
    fun parseUserIdFromProfileJson(jsonStr: String): String? {
        return runCatching {
            val json = JSONObject(jsonStr)
            json.optJSONObject("data")?.optJSONObject("user")?.optString("id")?.takeIf { it.isNotBlank() }
        }.getOrNull()
    }

    /**
     * Memanggil reels_media API untuk mengambil data Story/Highlight reel.
     */
    fun fetchReelsMedia(reelId: String, cookies: String): String? {
        val reelsUrl = "https://www.instagram.com/api/v1/feed/reels_media/?reel_ids=$reelId"
        val reqBuilder = Request.Builder()
            .url(reelsUrl)
            .header("User-Agent", DESKTOP_USER_AGENT)
            .header("Accept", "*/*")
            .header("X-IG-App-ID", IG_APP_ID)
            .header("X-Requested-With", "XMLHttpRequest")
            .header("Referer", "https://www.instagram.com/")
            .header("Cookie", cookies)

        val csrf = CookieStorageRepository.extractCookieValue(cookies, "csrftoken")
        if (!csrf.isNullOrBlank()) {
            reqBuilder.header("X-CSRFToken", csrf)
        }

        return try {
            client.newCall(reqBuilder.build()).execute().use { response ->
                if (response.isSuccessful) {
                    response.body?.string()
                } else null
            }
        } catch (_: Exception) {
            null
        }
    }

    /**
     * Mem-parsing JSON respons dari endpoint reels_media.
     */
    fun parseReelsMediaResponse(
        jsonStr: String,
        reelId: String,
        targetMediaId: String?,
        identifier: String
    ): MediaItem? {
        return runCatching {
            val root = JSONObject(jsonStr)

            // Dapatkan objek reel dari "reels" atau "reels_media"
            val reelObj = root.optJSONObject("reels")?.let { reels ->
                reels.optJSONObject(reelId)
                    ?: reels.optJSONObject(reelId.removePrefix("highlight:"))
                    ?: reels.keys().asSequence().firstOrNull()?.let { reels.optJSONObject(it) }
            } ?: root.optJSONArray("reels_media")?.optJSONObject(0) ?: return null

            val itemsArray = reelObj.optJSONArray("items") ?: return null
            if (itemsArray.length() == 0) return null

            val itemsList = mutableListOf<JSONObject>()
            for (i in 0 until itemsArray.length()) {
                val item = itemsArray.optJSONObject(i) ?: continue
                itemsList.add(item)
            }

            // Jika terdapat targetMediaId spesifik, cari item yang cocok
            val matchedItem = if (!targetMediaId.isNullOrBlank()) {
                itemsList.firstOrNull { item ->
                    val pk = item.optString("pk")
                    val id = item.optString("id")
                    pk == targetMediaId || id.startsWith(targetMediaId)
                }
            } else {
                null
            }

            // Jika hanya meminta 1 story tertentu yang cocok
            if (matchedItem != null) {
                return parseSingleStoryItem(matchedItem, identifier)
            }

            // Jika hanya ada 1 story dalam reel
            if (itemsList.size == 1) {
                return parseSingleStoryItem(itemsList.first(), identifier)
            }

            // Jika banyak story dan tidak ada filter spesifik, jadikan carousel / multi-media
            val slideUrls = mutableListOf<String>()
            var thumbUrl: String? = null
            for (item in itemsList) {
                val videoUrl = item.optJSONArray("video_versions")?.optJSONObject(0)?.optString("url")?.takeIf { it.isNotBlank() }
                val imgUrl = item.optJSONObject("image_versions2")?.optJSONArray("candidates")?.optJSONObject(0)?.optString("url")?.takeIf { it.isNotBlank() }
                val selected = videoUrl ?: imgUrl
                if (selected != null) {
                    slideUrls.add(selected)
                    if (thumbUrl == null) thumbUrl = imgUrl ?: videoUrl
                }
            }

            if (slideUrls.isNotEmpty()) {
                val title = "Suzu_Instagram_Story_${identifier}_${System.currentTimeMillis()}.jpg"
                return MediaItem(
                    title = title,
                    downloadUrls = slideUrls,
                    isVideo = false,
                    sourcePlatform = "Instagram",
                    thumbnailUri = thumbUrl ?: slideUrls.first(),
                    formatOptions = listOf(
                        MediaFormatOption(
                            id = "ig_story_all",
                            label = "Unduh Semua Story (${slideUrls.size} Media)",
                            downloadUrl = slideUrls.first(),
                            isVideo = false,
                            qualityLabel = "${slideUrls.size} Story",
                        )
                    ),
                    isCarousel = true,
                )
            }

            null
        }.getOrNull()
    }

    private fun parseSingleStoryItem(item: JSONObject, identifier: String): MediaItem? {
        val videoVersions = item.optJSONArray("video_versions")
        val videoUrl = videoVersions?.optJSONObject(0)?.optString("url")?.takeIf { it.isNotBlank() }

        val imageCandidates = item.optJSONObject("image_versions2")?.optJSONArray("candidates")
        val imageUrl = imageCandidates?.optJSONObject(0)?.optString("url")?.takeIf { it.isNotBlank() }

        val finalUrl = videoUrl ?: imageUrl ?: return null
        val isVideo = videoUrl != null
        val ext = if (isVideo) "mp4" else "jpg"
        val itemId = item.optString("pk").takeIf { it.isNotBlank() } ?: item.optString("id").takeIf { it.isNotBlank() } ?: identifier
        val title = "Suzu_Instagram_Story_${identifier}_${itemId}_${System.currentTimeMillis()}.$ext"

        val formatOptions = mutableListOf<MediaFormatOption>()
        if (isVideo) {
            formatOptions.add(
                MediaFormatOption(
                    id = "ig_story_video",
                    label = "Video Story (MP4)",
                    downloadUrl = finalUrl,
                    isVideo = true,
                    qualityLabel = "MP4",
                )
            )
            formatOptions.add(
                MediaFormatOption(
                    id = "ig_story_audio",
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
                    id = "ig_story_photo",
                    label = "Foto Story (JPG)",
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
            thumbnailUri = imageUrl ?: finalUrl,
            formatOptions = formatOptions,
            isCarousel = false,
        )
    }

    private fun extractQueryParam(url: String, paramName: String): String? {
        val pattern = Pattern.compile("[?&]$paramName=([^&#]+)")
        val matcher = pattern.matcher(url)
        return if (matcher.find()) matcher.group(1) else null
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
