package com.suzu.downloader.scraper

import com.suzu.downloader.R
import com.suzu.downloader.ui.util.AppStrings

import com.suzu.downloader.data.model.MediaFormatOption
import com.suzu.downloader.data.model.MediaItem
import com.suzu.downloader.data.network.NetworkClientProvider
import com.suzu.downloader.data.repository.CookieStorageRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.FormBody
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import org.jsoup.Jsoup
import java.io.IOException
import java.util.regex.Pattern

/**
 * Scraper untuk mengekstraksi video TikTok (tanpa watermark & kualitas maksimal HD)
 * serta mendukung unduhan multi-foto untuk konten Slideshow / Photo Mode.
 */
class TikTokScraper(
    private val client: OkHttpClient = NetworkClientProvider.defaultClient,
    private val cookieProvider: () -> String? = {
        CookieStorageRepository.getSavedCookie(CookieStorageRepository.PLATFORM_TIKTOK)
    },
) : MediaScraper {

    data class TikTokAudioMetadata(
        val sourceUrl: String,
        val audioStreamUrl: String?,
        val title: String,
        val artist: String,
        val album: String = "",
        val durationSec: Int? = null,
        val thumbnailUrl: String? = null,
        val isOriginalSound: Boolean = false,
        val soundId: String? = null,
        val fullTrackQuery: String? = null,
    )

    companion object {
        private val VIDEO_ID_PATTERN = Pattern.compile("(?:video|photo|v)/([0-9]+)")
        private val MUSIC_ID_PATTERN = Pattern.compile("(?:music/[^/]+-|music/)([0-9]+)")
        private val MUSIC_SLUG_PATTERN = Pattern.compile("/music/([^/?#]+?)(?:-[0-9]+)?(?:[/?#]|$)", Pattern.CASE_INSENSITIVE)
        private val ORIGINAL_SOUND_PREFIX_REGEX = Regex(
            "^(?:original\\s+sound|suara\\s+asli|son\\s+original|sonido\\s+original|som\\s+original|оригинальный\\s+звук)\\s*[-–—:|]*\\s*",
            RegexOption.IGNORE_CASE,
        )

        internal fun buildFullTrackQuery(
            musicTitle: String,
            musicAuthor: String,
            isOriginalSound: Boolean,
        ): String? {
            val cleanedTitle = musicTitle
                .replace(ORIGINAL_SOUND_PREFIX_REGEX, "")
                .replace(Regex("\\s+"), " ")
                .trim(' ', '-', '–', '—')
            if (cleanedTitle.length < 2) return null
            val lowerTitle = cleanedTitle.lowercase()
            if (isOriginalSound && (lowerTitle == musicAuthor.lowercase().trim() || cleanedTitle.split(" ").size <= 1)) {
                return null
            }
            val cleanAuthor = musicAuthor.trim()
            if (cleanAuthor.isBlank() ||
                lowerTitle.contains(cleanAuthor.lowercase()) ||
                isOriginalSound
            ) {
                return cleanedTitle
            }
            return "$cleanAuthor - $cleanedTitle"
        }

        private fun extractSlugTitleFromMusicUrl(url: String): String? {
            val matcher = MUSIC_SLUG_PATTERN.matcher(url)
            if (!matcher.find()) return null
            val rawSlug = matcher.group(1)?.trim().orEmpty()
            if (rawSlug.isBlank() || rawSlug.all { it.isDigit() }) return null
            return rawSlug.replace('-', ' ').replace('_', ' ').replace(Regex("\\s+"), " ").trim()
        }
    }

    /**
     * Mengekstrak metadata audio & URL stream MP3 dari link video/musik TikTok untuk kebutuhan
     * pemutar Music Hub (judul lagu asli `music_info`, artis, cover, durasi, serta query versi full).
     */
    suspend fun extractAudioMetadata(url: String): Result<TikTokAudioMetadata> = withContext(Dispatchers.IO) {
        runCatching {
            val trimmed = url.trim()
            if (trimmed.contains("/music/", ignoreCase = true)) {
                val ssstikRes = extractViaSsstik(trimmed).getOrNull()
                val streamUrl = ssstikRes?.audioUrl ?: ssstikRes?.downloadUrls?.firstOrNull()
                if (!streamUrl.isNullOrBlank()) {
                    val slugTitle = extractSlugTitleFromMusicUrl(trimmed)
                    val soundId = extractMusicIdFromUrl(trimmed)
                    val displayTitle = slugTitle?.takeIf { it.isNotBlank() } ?: "TikTok Audio ${soundId.orEmpty()}".trim()
                    val isOrig = slugTitle?.contains("original sound", ignoreCase = true) == true ||
                        slugTitle?.contains("suara asli", ignoreCase = true) == true
                    return@runCatching TikTokAudioMetadata(
                        sourceUrl = trimmed,
                        audioStreamUrl = streamUrl,
                        title = displayTitle,
                        artist = "TikTok",
                        album = "TikTok Audio",
                        thumbnailUrl = ssstikRes?.thumbnailUri,
                        isOriginalSound = isOrig,
                        soundId = soundId,
                        fullTrackQuery = buildFullTrackQuery(displayTitle, "", isOrig),
                    )
                }
            }

            // 1. Prioritas utama: TikWM JSON karena menyediakan `data.music_info` lengkap (judul, artis, durasi, cover)
            val tikWmMeta = extractAudioMetadataViaTikWm(trimmed)
            if (tikWmMeta.isSuccess) {
                return@runCatching tikWmMeta.getOrThrow()
            }

            // 2. Fallback: SSSTik atau extractor standar TikTokScraper
            val fallbackItem = extractViaSsstik(trimmed).getOrNull() ?: extract(trimmed).getOrThrow()
            val audioStream = fallbackItem.audioUrl
                ?: fallbackItem.formatOptions.firstOrNull { !it.isVideo }?.downloadUrl
                ?: fallbackItem.downloadUrls.firstOrNull()
            val soundId = extractMusicIdFromUrl(trimmed) ?: extractIdFromUrl(trimmed)
            val slugTitle = extractSlugTitleFromMusicUrl(trimmed)
            val fallbackTitle = slugTitle?.takeIf { it.isNotBlank() }
                ?: fallbackItem.title.removeSuffix(".mp3").removeSuffix(".mp4").replace('_', ' ')
            TikTokAudioMetadata(
                sourceUrl = trimmed,
                audioStreamUrl = audioStream,
                title = fallbackTitle,
                artist = "TikTok",
                album = "TikTok Audio",
                thumbnailUrl = fallbackItem.thumbnailUri,
                soundId = soundId,
                fullTrackQuery = buildFullTrackQuery(fallbackTitle, "", isOriginalSound = true),
            )
        }
    }

    private fun extractAudioMetadataViaTikWm(url: String): Result<TikTokAudioMetadata> {
        return try {
            val apiUrl = "https://www.tikwm.com/api/?url=${java.net.URLEncoder.encode(url, "UTF-8")}"
            val apiRequest = Request.Builder()
                .url(apiUrl)
                .header("Accept", "application/json")
                .header("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36")
                .build()
            client.newCall(apiRequest).execute().use { response ->
                if (!response.isSuccessful) {
                    return Result.failure(IOException("HTTP ${response.code} saat mengakses TikWM"))
                }
                val body = response.body?.string().orEmpty()
                parseTikWmAudioMetadata(body, url)
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    /**
     * Mem-parsing `data.music_info` dan field audio dari respons JSON TikWM.
     * Terisolasi dari panggilan HTTP agar dapat diuji via Unit Test.
     */
    fun parseTikWmAudioMetadata(jsonString: String, originalUrl: String): Result<TikTokAudioMetadata> {
        val json = JSONObject(jsonString)
        if (json.optInt("code", -1) != 0) {
            val msg = json.optString("msg", "API response error")
            return Result.failure(IOException(AppStrings.get(R.string.err_tiktok_audio_meta_failed, "Failed to fetch TikTok audio metadata: %s", msg)))
        }
        val data = json.optJSONObject("data")
            ?: return Result.failure(IOException(AppStrings.get(R.string.err_tiktok_tikwm_empty, "Empty TikWM data")))
        val musicInfo = data.optJSONObject("music_info")
        val authorObj = data.optJSONObject("author")

        val streamUrl = musicInfo?.optString("play")?.takeIf { it.isNotBlank() }
            ?: data.optString("music").takeIf { it.isNotBlank() }
            ?: data.optString("play").takeIf { it.isNotBlank() }
            ?: return Result.failure(IOException(AppStrings.get(R.string.err_tiktok_audio_url_not_found, "TikTok audio URL not found")))

        val videoId = data.optString("id").takeIf { it.isNotBlank() } ?: extractIdFromUrl(originalUrl)
        val soundId = musicInfo?.optString("id")?.takeIf { it.isNotBlank() }
            ?: extractMusicIdFromUrl(originalUrl)
            ?: videoId
        val isOriginal = musicInfo?.optBoolean("original", false) ?: false
        val rawMusicTitle = musicInfo?.optString("title")?.trim().orEmpty()
        val rawMusicAuthor = musicInfo?.optString("author")?.trim().orEmpty()
        val videoTitle = data.optString("title").trim()
        val videoCreator = authorObj?.optString("nickname")?.trim()
            ?.takeIf { it.isNotBlank() }
            ?: authorObj?.optString("unique_id")?.trim().orEmpty()

        val cleanedMusicTitle = rawMusicTitle
            .replace(ORIGINAL_SOUND_PREFIX_REGEX, "")
            .trim(' ', '-', '–', '—')
        val effectiveTitle = when {
            cleanedMusicTitle.isNotBlank() && !cleanedMusicTitle.equals(rawMusicAuthor, ignoreCase = true) -> cleanedMusicTitle
            rawMusicTitle.isNotBlank() -> rawMusicTitle
            videoTitle.isNotBlank() -> videoTitle.take(80)
            else -> "TikTok Audio ${soundId.orEmpty()}".trim()
        }
        val effectiveArtist = rawMusicAuthor.ifBlank { videoCreator.ifBlank { "TikTok" } }
        val durationSec = musicInfo?.optInt("duration", 0)?.takeIf { it > 0 }
            ?: data.optInt("duration", 0).takeIf { it > 0 }
        val cover = musicInfo?.optString("cover")?.takeIf { it.isNotBlank() }
            ?: data.optString("cover").takeIf { it.isNotBlank() }
        val album = musicInfo?.optString("album")?.trim().orEmpty().ifBlank { "TikTok Audio" }

        return Result.success(
            TikTokAudioMetadata(
                sourceUrl = originalUrl,
                audioStreamUrl = streamUrl,
                title = effectiveTitle,
                artist = effectiveArtist,
                album = album,
                durationSec = durationSec,
                thumbnailUrl = cover,
                isOriginalSound = isOriginal,
                soundId = soundId,
                fullTrackQuery = buildFullTrackQuery(rawMusicTitle.ifBlank { effectiveTitle }, effectiveArtist, isOriginal),
            )
        )
    }

    override suspend fun extract(url: String): Result<MediaItem> = withContext(Dispatchers.IO) {
        runCatching {
            // A. Jika link adalah link musik TikTok (/music/), gunakan SSSTik audio extractor langsung
            if (url.contains("/music/", ignoreCase = true)) {
                val ssstikMusic = extractViaSsstik(url)
                if (ssstikMusic.isSuccess) {
                    return@runCatching ssstikMusic.getOrThrow()
                }
            }

            // 1. Tier 1: Ekstraksi via API TikWM (mendukung video HD & slideshow foto tanpa watermark)
            val tikWmResult = extractViaTikWm(url)
            if (tikWmResult.isSuccess) {
                val item = tikWmResult.getOrThrow()
                // Jika konten berupa Photo Mode / slideshow (isVideo == false), cek apakah halaman TikTok
                // memiliki stream video gerak asli (Live Photo .mp4) per slide di imagePost.images[].video
                if (!item.isVideo) {
                    val livePhotoItem = extractLivePhotoFromHtml(url).getOrNull()
                    if (livePhotoItem != null && livePhotoItem.isVideo) {
                        return@runCatching livePhotoItem
                    }
                }
                return@runCatching item
            }

            // 2. Tier 2: Fallback via SSSTik jika TikWM gagal (video & audio)
            val ssstikFallback = extractViaSsstik(url)
            if (ssstikFallback.isSuccess) {
                return@runCatching ssstikFallback.getOrThrow()
            }

            // 3. Tier 3: Fallback via TikMate jika SSSTik gagal (video HD tanpa watermark)
            val tikMateFallback = extractViaTikMate(url)
            if (tikMateFallback.isSuccess) {
                return@runCatching tikMateFallback.getOrThrow()
            }

            // 4. Tier 4: Fallback ekstraksi langsung dari HTML TikTok jika seluruh API eksternal gagal
            val cookies = cookieProvider()?.takeIf { it.isNotBlank() }
            val pageRequestBuilder = Request.Builder()
                .url(url)
                .header("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Safari/537.36")
                .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
                .header("Accept-Language", "en-US,en;q=0.9")
                .header("Referer", "https://www.tiktok.com/")
            if (!cookies.isNullOrBlank()) {
                pageRequestBuilder.header("Cookie", cookies)
            }
            val pageRequest = pageRequestBuilder.build()

            client.newCall(pageRequest).execute().use { response ->
                val finalUrl = response.request.url.toString()
                if (finalUrl.contains("/music/", ignoreCase = true)) {
                    val ssstikMusic = extractViaSsstik(finalUrl)
                    if (ssstikMusic.isSuccess) {
                        return@runCatching ssstikMusic.getOrThrow()
                    }
                }
                if (!response.isSuccessful) {
                    throw IOException(AppStrings.get(R.string.err_tiktok_http_failed, "Failed to access TikTok, HTTP code: %d", response.code))
                }
                val html = response.body?.string().orEmpty()
                parseHtml(html, url).getOrThrow()
            }
        }
    }

    /**
     * Mengekstrak media TikTok melalui endpoint TikWM.
     */
    fun extractViaTikWm(url: String): Result<MediaItem> {
        return try {
            val apiUrl = "https://www.tikwm.com/api/?url=${java.net.URLEncoder.encode(url, "UTF-8")}"
            val apiRequest = Request.Builder()
                .url(apiUrl)
                .header("Accept", "application/json")
                .header("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36")
                .build()

            client.newCall(apiRequest).execute().use { response ->
                if (!response.isSuccessful) {
                    return Result.failure(IOException("HTTP ${response.code} saat mengakses TikWM"))
                }
                val body = response.body?.string().orEmpty()
                parseTikWmJson(body, url)
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    /**
     * Mengekstrak media atau audio TikTok melalui backend parser SSSTik.
     * Sangat handal untuk link audio/sound mandiri (/music/...).
     */
    fun extractViaSsstik(url: String): Result<MediaItem> {
        return try {
            val homeRequest = Request.Builder()
                .url("https://ssstik.io/en")
                .header("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Safari/537.36")
                .build()

            val homeHtml = client.newCall(homeRequest).execute().use { resp ->
                if (!resp.isSuccessful) return Result.failure(IOException("HTTP ${resp.code} saat mengakses SSSTik"))
                resp.body?.string().orEmpty()
            }

            val ttPattern = Pattern.compile("""(?:s_tt\s*=\s*['"]|tt:\s*['"])([^'"]+)['"]""")
            val matcher = ttPattern.matcher(homeHtml)
            if (!matcher.find()) {
                return Result.failure(IOException(AppStrings.get(R.string.err_tiktok_ssstik_token_missing, "SSSTik token not found")))
            }
            val tt = matcher.group(1) ?: return Result.failure(IOException("Token null"))

            val formBody = FormBody.Builder()
                .add("id", url)
                .add("locale", "en")
                .add("tt", tt)
                .build()

            val postRequest = Request.Builder()
                .url("https://ssstik.io/abc?url=dl")
                .header("HX-Request", "true")
                .header("HX-Current-URL", "https://ssstik.io/en")
                .header("Origin", "https://ssstik.io")
                .header("Referer", "https://ssstik.io/en")
                .header("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Safari/537.36")
                .post(formBody)
                .build()

            val resultHtml = client.newCall(postRequest).execute().use { resp ->
                if (!resp.isSuccessful) return Result.failure(IOException("HTTP ${resp.code} saat memproses SSSTik"))
                resp.body?.string().orEmpty()
            }

            parseSsstikHtml(resultHtml, url)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    /**
     * Mem-parsing potongan HTML hasil respons endpoint SSSTik.
     */
    fun parseSsstikHtml(html: String, originalUrl: String): Result<MediaItem> {
        val doc = Jsoup.parse(html)
        val soundId = extractMusicIdFromUrl(originalUrl)
            ?: extractIdFromUrl(originalUrl)
            ?: "${System.currentTimeMillis()}"

        // 1. Cek apakah terdapat tautan unduhan audio MP3
        val audioLinks = doc.select("a.music_direct, a.music, a[href*=.mp3], a[href*=tikcdn.io]")
        var chosenAudioUrl: String? = null
        for (el in audioLinks) {
            val href = el.attr("href").trim()
            if (href.isNotBlank()) {
                if (href.contains("tiktokcdn", ignoreCase = true)) {
                    chosenAudioUrl = href
                    break
                } else if (chosenAudioUrl == null) {
                    chosenAudioUrl = href
                }
            }
        }

        if (!chosenAudioUrl.isNullOrBlank()) {
            val title = "Suzu_TikTok_Audio_${soundId}.mp3"
            return Result.success(
                MediaItem(
                    title = title,
                    downloadUrls = listOf(chosenAudioUrl),
                    isVideo = false,
                    sourcePlatform = "TikTok",
                    thumbnailUri = null,
                    audioUrl = chosenAudioUrl,
                )
            )
        }

        // 2. Jika bukan musik, cari tautan video tanpa watermark
        val videoLinks = doc.select("a.without_watermark, a.without_watermark_direct, a[href*=tikcdn]")
        val videoUrl = videoLinks.firstOrNull()?.attr("href")?.trim()
        if (!videoUrl.isNullOrBlank()) {
            val title = "Suzu_TikTok_${soundId}.mp4"
            return Result.success(
                MediaItem(
                    title = title,
                    downloadUrls = listOf(videoUrl),
                    isVideo = true,
                    sourcePlatform = "TikTok",
                    thumbnailUri = null,
                    audioUrl = null,
                )
            )
        }

        return Result.failure(IOException(AppStrings.get(R.string.err_tiktok_ssstik_extract_failed, "Failed to extract media link from SSSTik")))
    }

    /**
     * Mengekstrak media TikTok melalui endpoint TikMate.
     */
    fun extractViaTikMate(url: String): Result<MediaItem> {
        return try {
            val formBody = FormBody.Builder()
                .add("url", url)
                .build()

            val request = Request.Builder()
                .url("https://api.tikmate.app/api/lookup")
                .header("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36")
                .header("Origin", "https://tikmate.app")
                .header("Referer", "https://tikmate.app/")
                .post(formBody)
                .build()

            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    return Result.failure(IOException("HTTP ${response.code} saat mengakses TikMate"))
                }
                val body = response.body?.string().orEmpty()
                parseTikMateJson(body, url)
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    /**
     * Mem-parsing response JSON dari endpoint TikMate.
     */
    fun parseTikMateJson(jsonString: String, originalUrl: String): Result<MediaItem> {
        val json = JSONObject(jsonString)
        if (!json.optBoolean("success", false)) {
            val msg = json.optString("message", AppStrings.get(R.string.err_tiktok_tikmate_failed, "TikMate API lookup failed"))
            return Result.failure(IOException(msg))
        }

        val videoId = json.optString("id").takeIf { it.isNotBlank() }
            ?: extractIdFromUrl(originalUrl)
            ?: "${System.currentTimeMillis()}"

        val hdToken = json.optString("hd_token").takeIf { it.isNotBlank() }
        val token = json.optString("token").takeIf { it.isNotBlank() }

        val downloadUrl = when {
            hdToken != null -> "https://tikmate.app/download/$hdToken/$videoId.mp4?hd=1"
            token != null -> "https://tikmate.app/download/$token/$videoId.mp4"
            else -> return Result.failure(IOException(AppStrings.get(R.string.err_tiktok_tikmate_no_token, "TikMate did not return a valid download token")))
        }

        val cover = json.optString("cover").takeIf { it.isNotBlank() }
        val title = "Suzu_TikTok_${videoId}_${System.currentTimeMillis()}.mp4"

        return Result.success(
            MediaItem(
                title = title,
                downloadUrls = listOf(downloadUrl),
                isVideo = true,
                sourcePlatform = "TikTok",
                thumbnailUri = cover,
                audioUrl = null,
            )
        )
    }

    /**
     * Mem-parsing response JSON dari endpoint TikWM.
     * Terisolasi dari panggilan HTTP agar dapat diuji via Unit Test.
     */
    fun parseTikWmJson(jsonString: String, originalUrl: String): Result<MediaItem> {
        val json = JSONObject(jsonString)
        if (json.optInt("code", -1) != 0) {
            val msg = json.optString("msg", "API response error")
            return Result.failure(IOException(AppStrings.get(R.string.err_tiktok_data_failed, "Failed to fetch TikTok data: %s", msg)))
        }

        val data = json.getJSONObject("data")
        val videoId = data.optString("id").takeIf { it.isNotBlank() }
            ?: extractIdFromUrl(originalUrl)
            ?: "${System.currentTimeMillis()}"
        val coverUrl = data.optString("cover").takeIf { it.isNotBlank() }

        // A. Cek apakah konten berupa Slideshow / Photo Mode / Live Photo
        val imagesArray = data.optJSONArray("images")
        val liveImagesArray = data.optJSONArray("live_images")
        val imageUrls = mutableListOf<String>()
        if (imagesArray != null) {
            for (i in 0 until imagesArray.length()) {
                val imgUrl = imagesArray.optString(i).trim()
                if (imgUrl.startsWith("http", ignoreCase = true)) {
                    imageUrls.add(imgUrl)
                }
            }
        }
        val liveImageUrls = mutableListOf<String>()
        if (liveImagesArray != null) {
            for (i in 0 until liveImagesArray.length()) {
                val liveUrl = liveImagesArray.optString(i).trim()
                if (liveUrl.startsWith("http", ignoreCase = true)) {
                    liveImageUrls.add(liveUrl)
                }
            }
        }

        if (imageUrls.isNotEmpty() || liveImageUrls.isNotEmpty()) {
            fun inferImageExt(rawUrl: String): String {
                val cleanPath = rawUrl.substringBefore('?').substringBefore('#').lowercase()
                return when {
                    cleanPath.endsWith(".webp") -> "webp"
                    cleanPath.endsWith(".png") -> "png"
                    cleanPath.endsWith(".gif") -> "gif"
                    cleanPath.endsWith(".jpeg") -> "jpeg"
                    else -> "jpg"
                }
            }

            val formatOptions = mutableListOf<MediaFormatOption>()
            val hasLiveVideos = liveImageUrls.isNotEmpty()
            val motionPairCount = minOf(imageUrls.size, liveImageUrls.size)
            val musicUrl = data.optString("music").takeIf { it.isNotBlank() }

            // 1. Jika postingan Live Photo (memiliki stream MP4 gerak di `data.live_images`)
            if (hasLiveVideos) {
                // Opsi Android Motion Photo (.jpg bergerak untuk Google Photos / Galeri Samsung & Xiaomi / Suzu)
                if (motionPairCount > 1) {
                    formatOptions.add(
                        MediaFormatOption(
                            id = "tiktok_all_motion_photos",
                            label = AppStrings.get(
                                R.string.format_tiktok_all_motion_photos,
                                "All Motion Photos (%d Live Photos · JPG)",
                                motionPairCount,
                            ),
                            downloadUrl = imageUrls.first(),
                            isVideo = false,
                            qualityLabel = "$motionPairCount Motion JPG",
                            ext = "jpg",
                            batchUrls = imageUrls.take(motionPairCount),
                            batchCompanionUrls = liveImageUrls.take(motionPairCount),
                        )
                    )
                }

                if (liveImageUrls.size > 1) {
                    formatOptions.add(
                        MediaFormatOption(
                            id = "tiktok_all_live_videos",
                            label = AppStrings.get(
                                R.string.format_tiktok_all_live_videos,
                                "All Live Clips (%d MP4 Videos)",
                                liveImageUrls.size,
                            ),
                            downloadUrl = liveImageUrls.first(),
                            isVideo = true,
                            qualityLabel = "${liveImageUrls.size} Live MP4",
                            ext = "mp4",
                            batchUrls = liveImageUrls,
                        )
                    )
                    if (musicUrl != null) {
                        formatOptions.add(
                            MediaFormatOption(
                                id = "tiktok_all_live_videos_music",
                                label = AppStrings.get(
                                    R.string.format_tiktok_all_live_videos_music,
                                    "All Live Clips + Music (%d MP4)",
                                    liveImageUrls.size,
                                ),
                                downloadUrl = liveImageUrls.first(),
                                isVideo = true,
                                qualityLabel = "${liveImageUrls.size} MP4 + Musik",
                                ext = "mp4",
                                requiresAudioMux = true,
                                batchUrls = liveImageUrls,
                                batchCompanionUrls = List(liveImageUrls.size) { musicUrl },
                            )
                        )
                    }
                } else if (musicUrl != null) {
                    formatOptions.add(
                        MediaFormatOption(
                            id = "tiktok_live_video_music_single",
                            label = AppStrings.get(
                                R.string.format_tiktok_live_video_music_single,
                                "Live Clip + Music (MP4)",
                            ),
                            downloadUrl = liveImageUrls.first(),
                            isVideo = true,
                            qualityLabel = "MP4 + Musik",
                            ext = "mp4",
                            requiresAudioMux = true,
                            companionUrl = musicUrl,
                        )
                    )
                }

                liveImageUrls.forEachIndexed { idx, liveUrl ->
                    formatOptions.add(
                        MediaFormatOption(
                            id = "tiktok_live_video_${idx + 1}",
                            label = AppStrings.get(
                                R.string.format_tiktok_live_video_index,
                                "Live Clip %d of %d (MP4 Video)",
                                idx + 1,
                                liveImageUrls.size,
                            ),
                            downloadUrl = liveUrl,
                            isVideo = true,
                            qualityLabel = "Live ${idx + 1}",
                            ext = "mp4",
                        )
                    )
                }

                for (idx in 0 until motionPairCount) {
                    formatOptions.add(
                        MediaFormatOption(
                            id = "tiktok_motion_photo_${idx + 1}",
                            label = AppStrings.get(
                                R.string.format_tiktok_motion_photo_index,
                                "Motion Photo %d of %d (Live Photo · JPG)",
                                idx + 1,
                                motionPairCount,
                            ),
                            downloadUrl = imageUrls[idx],
                            isVideo = false,
                            qualityLabel = "Motion ${idx + 1}",
                            ext = "jpg",
                            companionUrl = liveImageUrls[idx],
                        )
                    )
                }
            }

            // 2. Opsi Unduh Semua Foto Statis HD (jika lebih dari 1 gambar)
            if (imageUrls.size > 1) {
                formatOptions.add(
                    MediaFormatOption(
                        id = "tiktok_all_photos",
                        label = AppStrings.get(R.string.format_download_all_photos, "Download All Photos (%d Images)", imageUrls.size),
                        downloadUrl = imageUrls.first(),
                        isVideo = false,
                        qualityLabel = "${imageUrls.size} Foto",
                        ext = inferImageExt(imageUrls.first()),
                        batchUrls = imageUrls,
                    )
                )
            }

            // 3. Opsi Unduh Perorangan / Individual Slide Foto Statis
            imageUrls.forEachIndexed { index, imgUrl ->
                formatOptions.add(
                    MediaFormatOption(
                        id = "tiktok_photo_${index + 1}",
                        label = AppStrings.get(R.string.format_photo_index_of, "Photo %d of %d", index + 1, imageUrls.size),
                        downloadUrl = imgUrl,
                        isVideo = false,
                        qualityLabel = "Foto ${index + 1}",
                        ext = inferImageExt(imgUrl),
                    )
                )
            }

            // 4. Opsi Video Animasi / Dynamic Video Slideshow (hanya jika URL benar-benar video, bukan MP3 audio)
            val dynamicVideoUrl = data.optString("play").takeIf { it.isNotBlank() }
                ?: data.optString("wmplay").takeIf { it.isNotBlank() }
            val isActualDynamicVideo = !hasLiveVideos &&
                dynamicVideoUrl != null &&
                dynamicVideoUrl != musicUrl &&
                !dynamicVideoUrl.substringBefore('?').endsWith(".mp3", ignoreCase = true) &&
                !dynamicVideoUrl.contains("mime_type=audio_", ignoreCase = true)
            if (isActualDynamicVideo) {
                formatOptions.add(
                    MediaFormatOption(
                        id = "tiktok_dynamic_video",
                        label = AppStrings.get(R.string.format_video_slideshow_mp4, "Animated Slideshow Video (MP4)"),
                        downloadUrl = dynamicVideoUrl!!,
                        isVideo = true,
                        qualityLabel = "Video MP4",
                        ext = "mp4",
                    )
                )
            }

            // 5. Opsi Musik Pengiring Slideshow (jika ada)
            if (musicUrl != null) {
                formatOptions.add(
                    MediaFormatOption(
                        id = "tiktok_music",
                        label = AppStrings.get(R.string.format_audio_background_mp3, "Background Music (MP3 Audio)"),
                        downloadUrl = musicUrl,
                        isVideo = false,
                        qualityLabel = "Audio",
                        ext = "mp3",
                    )
                )
            }

            if (hasLiveVideos) {
                return Result.success(
                    MediaItem(
                        title = "LivePhoto_${videoId}.mp4",
                        downloadUrls = liveImageUrls,
                        isVideo = true,
                        sourcePlatform = "TikTok",
                        thumbnailUri = coverUrl ?: imageUrls.firstOrNull(),
                        audioUrl = musicUrl,
                        formatOptions = formatOptions,
                        isCarousel = liveImageUrls.size > 1,
                    )
                )
            }

            val firstExt = inferImageExt(imageUrls.first())
            val title = "Photo_${videoId}.$firstExt"
            return Result.success(
                MediaItem(
                    title = title,
                    downloadUrls = imageUrls,
                    isVideo = false,
                    sourcePlatform = "TikTok",
                    thumbnailUri = coverUrl ?: imageUrls.firstOrNull(),
                    audioUrl = musicUrl,
                    formatOptions = formatOptions,
                    isCarousel = imageUrls.size > 1,
                )
            )
        }

        // B. Konten Video Standar (Maksimal: Prioritaskan 'hdplay', lalu 'play', lalu 'wmplay')
        val hdplay = data.optString("hdplay").takeIf { it.isNotBlank() }
        val play = data.optString("play").takeIf { it.isNotBlank() }
        val videoUrl = hdplay ?: play ?: data.optString("wmplay").takeIf { it.isNotBlank() }

        if (videoUrl.isNullOrBlank()) {
            return Result.failure(IOException(AppStrings.get(R.string.err_tiktok_no_valid_url, "No valid TikTok video URL found.")))
        }

        val musicUrl = data.optString("music").takeIf { it.isNotBlank() }
        val hdSize = data.optLong("hd_size").takeIf { it > 0L }
        val sdSize = data.optLong("size").takeIf { it > 0L }

        val formatOptions = mutableListOf<MediaFormatOption>()
        if (hdplay != null) {
            formatOptions.add(
                MediaFormatOption(
                    id = "tiktok_hd",
                    label = AppStrings.get(R.string.format_video_hd_no_wm, "HD Video (No Watermark)"),
                    downloadUrl = hdplay,
                    isVideo = true,
                    qualityLabel = "HD",
                    fileSizeEstimate = hdSize,
                )
            )
        }
        if (play != null && play != hdplay) {
            formatOptions.add(
                MediaFormatOption(
                    id = "tiktok_sd",
                    label = AppStrings.get(R.string.format_video_standard_lite, "Standard Video (Light Size)"),
                    downloadUrl = play,
                    isVideo = true,
                    qualityLabel = "SD",
                    fileSizeEstimate = sdSize,
                )
            )
        }
        if (musicUrl != null) {
            formatOptions.add(
                MediaFormatOption(
                    id = "tiktok_music",
                    label = AppStrings.get(R.string.format_audio_original_mp3, "Original Music Audio (MP3)"),
                    downloadUrl = musicUrl,
                    isVideo = false,
                    qualityLabel = "MP3",
                    ext = "mp3",
                )
            )
        }

        val title = "Suzu_TikTok_${videoId}_${System.currentTimeMillis()}.mp4"
        return Result.success(
            MediaItem(
                title = title,
                downloadUrls = listOf(videoUrl),
                isVideo = true,
                sourcePlatform = "TikTok",
                thumbnailUri = coverUrl,
                audioUrl = musicUrl,
                formatOptions = formatOptions,
            )
        )
    }

    /**
     * Mengambil stream video gerak asli (.mp4) dari struktur `imagePost.images[].video`
     * pada halaman TikTok untuk postingan Live Photo.
     */
    private fun resolveActiveTikTokCookies(): String? {
        val repoCookie = cookieProvider()?.takeIf { it.isNotBlank() }
        val webViewCookie = runCatching {
            android.webkit.CookieManager.getInstance()?.getCookie("https://www.tiktok.com")
        }.getOrNull()?.takeIf { it.isNotBlank() }
        return listOfNotNull(repoCookie, webViewCookie)
            .distinct()
            .joinToString("; ")
            .takeIf { it.isNotBlank() }
    }

    private fun extractLivePhotoFromHtml(url: String): Result<MediaItem> {
        return try {
            val ua = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Safari/537.36"
            val savedCookies = resolveActiveTikTokCookies()

            fun fetchAndParseLivePhoto(targetUrl: String): Pair<MediaItem?, String> {
                val reqBuilder = Request.Builder()
                    .url(targetUrl)
                    .header("User-Agent", ua)
                    .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
                    .header("Accept-Language", "en-US,en;q=0.9")
                    .header("Referer", "https://www.tiktok.com/")
                if (!savedCookies.isNullOrBlank()) {
                    reqBuilder.header("Cookie", savedCookies)
                }

                return client.newCall(reqBuilder.build()).execute().use { response ->
                    val finalUrl = response.request.url.toString()
                    if (!response.isSuccessful) {
                        return@use Pair(null, finalUrl)
                    }
                    val responseCookies = response.headers("Set-Cookie")
                        .mapNotNull { it.substringBefore(';').trim().takeIf { kv -> kv.contains('=') } }
                    val mergedCookies = listOfNotNull(
                        savedCookies,
                        responseCookies.joinToString("; ").takeIf { it.isNotBlank() },
                    ).joinToString("; ")

                    val mediaHeaders = buildMap {
                        put("User-Agent", ua)
                        put("Referer", "https://www.tiktok.com/")
                        if (mergedCookies.isNotBlank()) {
                            put("Cookie", mergedCookies)
                        }
                    }

                    val html = response.body?.string().orEmpty()
                    val doc = Jsoup.parse(html)
                    val videoId = extractIdFromUrl(finalUrl)
                        ?: extractIdFromUrl(targetUrl)
                        ?: "${System.currentTimeMillis()}"
                    val ogImage = doc.selectFirst("meta[property=og:image]")?.attr("content")
                    val rehydrationScript = doc.selectFirst("script#__UNIVERSAL_DATA_FOR_REHYDRATION__, script#SIGI_STATE")?.data().orEmpty()

                    val parsed = parseLivePhotoFromRehydrationJson(
                        jsonBlob = rehydrationScript,
                        videoId = videoId,
                        fallbackCover = ogImage,
                        requestHeaders = mediaHeaders,
                    )
                    Pair(parsed, finalUrl)
                }
            }

            val (firstItem, resolvedUrl) = fetchAndParseLivePhoto(url)
            if (firstItem != null && firstItem.isVideo) {
                return Result.success(firstItem)
            }

            val resolvedVideoId = extractIdFromUrl(resolvedUrl) ?: extractIdFromUrl(url)
            if (!resolvedVideoId.isNullOrBlank()) {
                val detailApiUrl = "https://www.tiktok.com/api/item/detail/?aid=1988&itemId=$resolvedVideoId"
                val detailReq = Request.Builder()
                    .url(detailApiUrl)
                    .header("User-Agent", ua)
                    .header("Accept", "application/json, text/plain, */*")
                    .header("Referer", "https://www.tiktok.com/")
                    .apply {
                        if (!savedCookies.isNullOrBlank()) header("Cookie", savedCookies)
                    }
                    .build()

                val apiLiveItem = runCatching {
                    client.newCall(detailReq).execute().use { resp ->
                        if (!resp.isSuccessful) return@use null
                        val body = resp.body?.string().orEmpty()
                        val mediaHeaders = buildMap {
                            put("User-Agent", ua)
                            put("Referer", "https://www.tiktok.com/")
                            if (!savedCookies.isNullOrBlank()) put("Cookie", savedCookies)
                        }
                        parseLivePhotoFromRehydrationJson(
                            jsonBlob = body,
                            videoId = resolvedVideoId,
                            requestHeaders = mediaHeaders,
                        )
                    }
                }.getOrNull()

                if (apiLiveItem != null && apiLiveItem.isVideo) {
                    return Result.success(apiLiveItem)
                }
            }

            if (resolvedUrl.contains("/photo/", ignoreCase = true)) {
                val videoRouteUrl = resolvedUrl.replaceFirst("/photo/", "/video/", ignoreCase = true)
                val (videoRouteItem, _) = fetchAndParseLivePhoto(videoRouteUrl)
                if (videoRouteItem != null && videoRouteItem.isVideo) {
                    return Result.success(videoRouteItem)
                }
            }

            Result.failure(IOException("Bukan postingan Live Photo dengan stream video"))
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    /**
     * Mem-parsing string HTML TikTok untuk ekstraksi video / Live Photo fallback.
     */
    fun parseHtml(html: String, originalUrl: String): Result<MediaItem> {
        val doc = Jsoup.parse(html)
        val videoId = extractIdFromUrl(originalUrl) ?: "${System.currentTimeMillis()}"

        val ogVideo = doc.selectFirst("meta[property=og:video], meta[property=og:video:url]")?.attr("content")
        val ogImage = doc.selectFirst("meta[property=og:image]")?.attr("content")

        if (!ogVideo.isNullOrBlank()) {
            val title = "Video_${videoId}.mp4"
            return Result.success(
                MediaItem(
                    title = title,
                    downloadUrls = listOf(ogVideo),
                    isVideo = true,
                    sourcePlatform = "TikTok",
                    thumbnailUri = ogImage,
                )
            )
        }

        // Fallback parsing dari script JSON TikTok (__UNIVERSAL_DATA_FOR_REHYDRATION__ / SIGI_STATE)
        val rehydrationScript = doc.selectFirst("script#__UNIVERSAL_DATA_FOR_REHYDRATION__, script#SIGI_STATE")?.data().orEmpty()
        if (rehydrationScript.isNotBlank()) {
            val liveOrPhotoItem = parseLivePhotoFromRehydrationJson(
                jsonBlob = rehydrationScript,
                videoId = videoId,
                fallbackCover = ogImage,
                requestHeaders = mapOf("Referer" to "https://www.tiktok.com/"),
            )
            if (liveOrPhotoItem != null) {
                return Result.success(liveOrPhotoItem)
            }

            val playUrl = extractJsonVideoUrl(rehydrationScript)
            if (!playUrl.isNullOrBlank()) {
                val title = "Video_${videoId}.mp4"
                return Result.success(
                    MediaItem(
                        title = title,
                        downloadUrls = listOf(playUrl),
                        isVideo = true,
                        sourcePlatform = "TikTok",
                        thumbnailUri = ogImage,
                    )
                )
            }
        }

        return Result.failure(IOException(AppStrings.get(R.string.err_tiktok_no_media, "No media found on this TikTok page.")))
    }

    internal fun parseLivePhotoFromRehydrationJson(
        jsonBlob: String,
        videoId: String,
        fallbackCover: String? = null,
        requestHeaders: Map<String, String> = emptyMap(),
    ): MediaItem? {
        if (jsonBlob.isBlank()) return null
        return try {
            val root = JSONObject(jsonBlob)
            val defaultScope = root.optJSONObject("__DEFAULT_SCOPE__")
            val itemStruct = root.optJSONObject("itemInfo")?.optJSONObject("itemStruct")
                ?: defaultScope?.optJSONObject("webapp.video-detail")
                    ?.optJSONObject("itemInfo")
                    ?.optJSONObject("itemStruct")
                ?: defaultScope?.optJSONObject("webapp.reflow.video.detail")
                    ?.optJSONObject("itemInfo")
                    ?.optJSONObject("itemStruct")
                ?: root.optJSONObject("ItemModule")?.let { itemModule ->
                    itemModule.optJSONObject(videoId)
                        ?: itemModule.keys().asSequence().firstOrNull()?.let { itemModule.optJSONObject(it) }
                }
                ?: return null

            val imagePost = itemStruct.optJSONObject("imagePost") ?: return null
            val images = imagePost.optJSONArray("images") ?: return null
            if (images.length() == 0) return null

            val liveVideoUrls = mutableListOf<String>()
            val staticImageUrls = mutableListOf<String>()

            for (i in 0 until images.length()) {
                val slideObj = images.optJSONObject(i) ?: continue
                val imgUrl = extractFirstHttpUrl(slideObj.optJSONObject("imageURL")?.optJSONArray("urlList"))
                if (imgUrl != null) {
                    staticImageUrls.add(imgUrl)
                }

                val liveVideoObj = slideObj.optJSONObject("video")
                    ?: slideObj.optJSONObject("livePhoto")
                    ?: slideObj.optJSONObject("live_photo")
                val liveVidUrl = extractLiveSlideVideoUrl(liveVideoObj)
                if (liveVidUrl != null) {
                    liveVideoUrls.add(liveVidUrl)
                }
            }

            if (liveVideoUrls.isEmpty() && staticImageUrls.isEmpty()) return null

            val musicUrl = itemStruct.optJSONObject("music")
                ?.optString("playUrl")
                ?.replace("\\u002F", "/")
                ?.replace("\\/", "/")
                ?.takeIf { it.startsWith("http") }
            val cover = itemStruct.optJSONObject("video")
                ?.optString("cover")
                ?.replace("\\u002F", "/")
                ?.replace("\\/", "/")
                ?.takeIf { it.startsWith("http") }
                ?: fallbackCover
                ?: staticImageUrls.firstOrNull()

            fun inferImageExt(rawUrl: String): String {
                val cleanPath = rawUrl.substringBefore('?').substringBefore('#').lowercase()
                return when {
                    cleanPath.endsWith(".webp") -> "webp"
                    cleanPath.endsWith(".png") -> "png"
                    cleanPath.endsWith(".gif") -> "gif"
                    cleanPath.endsWith(".jpeg") -> "jpeg"
                    else -> "jpg"
                }
            }

            val formatOptions = mutableListOf<MediaFormatOption>()
            val motionPairCount = minOf(staticImageUrls.size, liveVideoUrls.size)
            if (liveVideoUrls.isNotEmpty()) {
                if (liveVideoUrls.size > 1) {
                    formatOptions.add(
                        MediaFormatOption(
                            id = "tiktok_all_live_videos",
                            label = AppStrings.get(
                                R.string.format_tiktok_all_live_videos,
                                "All Live Photos (%d MP4 Videos)",
                                liveVideoUrls.size,
                            ),
                            downloadUrl = liveVideoUrls.first(),
                            isVideo = true,
                            qualityLabel = "${liveVideoUrls.size} Live MP4",
                            ext = "mp4",
                            batchUrls = liveVideoUrls,
                        )
                    )
                }
                if (motionPairCount > 1) {
                    formatOptions.add(
                        MediaFormatOption(
                            id = "tiktok_all_motion_photos",
                            label = AppStrings.get(
                                R.string.format_tiktok_all_motion_photos,
                                "All Motion Photos (%d Moving JPGs)",
                                motionPairCount,
                            ),
                            downloadUrl = staticImageUrls.first(),
                            isVideo = false,
                            qualityLabel = "$motionPairCount Motion JPG",
                            ext = "jpg",
                            batchUrls = staticImageUrls.take(motionPairCount),
                            batchCompanionUrls = liveVideoUrls.take(motionPairCount),
                        )
                    )
                }
                liveVideoUrls.forEachIndexed { idx, vidUrl ->
                    formatOptions.add(
                        MediaFormatOption(
                            id = "tiktok_live_video_${idx + 1}",
                            label = AppStrings.get(
                                R.string.format_tiktok_live_video_index,
                                "Live Photo %d of %d (MP4)",
                                idx + 1,
                                liveVideoUrls.size,
                            ),
                            downloadUrl = vidUrl,
                            isVideo = true,
                            qualityLabel = "Live ${idx + 1}",
                            ext = "mp4",
                        )
                    )
                }
                for (idx in 0 until motionPairCount) {
                    formatOptions.add(
                        MediaFormatOption(
                            id = "tiktok_motion_photo_${idx + 1}",
                            label = AppStrings.get(
                                R.string.format_tiktok_motion_photo_index,
                                "Motion Photo %d of %d (Moving JPG)",
                                idx + 1,
                                motionPairCount,
                            ),
                            downloadUrl = staticImageUrls[idx],
                            isVideo = false,
                            qualityLabel = "Motion ${idx + 1}",
                            ext = "jpg",
                            companionUrl = liveVideoUrls[idx],
                        )
                    )
                }
            }

            if (staticImageUrls.size > 1) {
                formatOptions.add(
                    MediaFormatOption(
                        id = "tiktok_all_photos",
                        label = AppStrings.get(R.string.format_download_all_photos, "Download All Photos (%d Images)", staticImageUrls.size),
                        downloadUrl = staticImageUrls.first(),
                        isVideo = false,
                        qualityLabel = "${staticImageUrls.size} Foto",
                        ext = inferImageExt(staticImageUrls.first()),
                        batchUrls = staticImageUrls,
                    )
                )
            }

            staticImageUrls.forEachIndexed { idx, imgUrl ->
                formatOptions.add(
                    MediaFormatOption(
                        id = "tiktok_photo_${idx + 1}",
                        label = AppStrings.get(R.string.format_photo_index_of, "Photo %d of %d", idx + 1, staticImageUrls.size),
                        downloadUrl = imgUrl,
                        isVideo = false,
                        qualityLabel = "Foto ${idx + 1}",
                        ext = inferImageExt(imgUrl),
                    )
                )
            }

            if (musicUrl != null) {
                formatOptions.add(
                    MediaFormatOption(
                        id = "tiktok_music",
                        label = AppStrings.get(R.string.format_audio_background_mp3, "Background Music (MP3 Audio)"),
                        downloadUrl = musicUrl,
                        isVideo = false,
                        qualityLabel = "Audio",
                        ext = "mp3",
                    )
                )
            }

            if (liveVideoUrls.isNotEmpty()) {
                MediaItem(
                    title = "LivePhoto_${videoId}.mp4",
                    downloadUrls = liveVideoUrls,
                    isVideo = true,
                    sourcePlatform = "TikTok",
                    thumbnailUri = cover,
                    audioUrl = musicUrl,
                    formatOptions = formatOptions,
                    isCarousel = liveVideoUrls.size > 1,
                    customHeaders = requestHeaders,
                )
            } else {
                val firstExt = inferImageExt(staticImageUrls.first())
                MediaItem(
                    title = "Photo_${videoId}.$firstExt",
                    downloadUrls = staticImageUrls,
                    isVideo = false,
                    sourcePlatform = "TikTok",
                    thumbnailUri = cover,
                    audioUrl = musicUrl,
                    formatOptions = formatOptions,
                    isCarousel = staticImageUrls.size > 1,
                    customHeaders = requestHeaders,
                )
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun extractLiveSlideVideoUrl(videoObj: JSONObject?): String? {
        if (videoObj == null) return null

        fun readAddrField(fieldName: String): String? {
            val raw = videoObj.opt(fieldName) ?: return null
            return when (raw) {
                is String -> raw.replace("\\u002F", "/").replace("\\/", "/").takeIf { it.startsWith("http") }
                is JSONObject -> extractFirstHttpUrl(raw.optJSONArray("UrlList") ?: raw.optJSONArray("urlList"))
                else -> null
            }
        }

        readAddrField("playAddr")?.let { return it }
        readAddrField("downloadAddr")?.let { return it }

        val bitrateInfo = videoObj.optJSONArray("bitrateInfo")
        if (bitrateInfo != null) {
            for (i in 0 until bitrateInfo.length()) {
                val brObj = bitrateInfo.optJSONObject(i) ?: continue
                val playAddrObj = brObj.optJSONObject("PlayAddr") ?: brObj.optJSONObject("playAddr")
                val url = extractFirstHttpUrl(playAddrObj?.optJSONArray("UrlList") ?: playAddrObj?.optJSONArray("urlList"))
                if (url != null) return url
            }
        }
        return null
    }

    private fun extractFirstHttpUrl(urlList: JSONArray?): String? {
        if (urlList == null) return null
        for (i in 0 until urlList.length()) {
            val candidate = urlList.optString(i)
                .replace("\\u002F", "/")
                .replace("\\/", "/")
                .trim()
            if (candidate.startsWith("http")) return candidate
        }
        return null
    }

    private fun extractJsonVideoUrl(jsonBlob: String): String? {
        val pattern = Regex(""""(?:playAddr|downloadAddr)"\s*:\s*"(https?:[^"]+)"""")
        val raw = pattern.find(jsonBlob)?.groupValues?.getOrNull(1) ?: return null
        return raw.replace("\\u002F", "/").replace("\\/", "/").takeIf { it.startsWith("http") }
    }

    private fun extractIdFromUrl(url: String): String? {
        val matcher = VIDEO_ID_PATTERN.matcher(url)
        return if (matcher.find()) matcher.group(1) else null
    }

    private fun extractMusicIdFromUrl(url: String): String? {
        val matcher = MUSIC_ID_PATTERN.matcher(url)
        return if (matcher.find()) matcher.group(1) else null
    }
}
