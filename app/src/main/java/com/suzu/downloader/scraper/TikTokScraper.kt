package com.suzu.downloader.scraper

import com.suzu.downloader.data.model.MediaFormatOption
import com.suzu.downloader.data.model.MediaItem
import com.suzu.downloader.data.network.NetworkClientProvider
import com.suzu.downloader.data.repository.CookieStorageRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.FormBody
import okhttp3.OkHttpClient
import okhttp3.Request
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

    companion object {
        private val VIDEO_ID_PATTERN = Pattern.compile("(?:video|photo|v)/([0-9]+)")
        private val MUSIC_ID_PATTERN = Pattern.compile("(?:music/[^/]+-|music/)([0-9]+)")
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
                return@runCatching tikWmResult.getOrThrow()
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
                    throw IOException("Gagal mengakses TikTok, HTTP kode: ${response.code}")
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
                return Result.failure(IOException("Token SSSTik tidak ditemukan"))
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

        return Result.failure(IOException("Gagal mengekstrak tautan media dari SSSTik"))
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
            val msg = json.optString("message", "TikMate API lookup gagal")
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
            else -> return Result.failure(IOException("TikMate tidak mengembalikan token unduhan yang valid"))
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
            return Result.failure(IOException("Gagal mengambil data TikTok: $msg"))
        }

        val data = json.getJSONObject("data")
        val videoId = data.optString("id").takeIf { it.isNotBlank() }
            ?: extractIdFromUrl(originalUrl)
            ?: "${System.currentTimeMillis()}"
        val coverUrl = data.optString("cover").takeIf { it.isNotBlank() }

        // A. Cek apakah konten berupa Slideshow / Photo Mode
        val imagesArray = data.optJSONArray("images")
        if (imagesArray != null && imagesArray.length() > 0) {
            val imageUrls = mutableListOf<String>()
            for (i in 0 until imagesArray.length()) {
                val imgUrl = imagesArray.optString(i)
                if (imgUrl.isNotBlank()) {
                    imageUrls.add(imgUrl)
                }
            }
            if (imageUrls.isNotEmpty()) {
                val title = "Suzu_TikTok_Photo_${videoId}_${System.currentTimeMillis()}.jpg"
                val formatOptions = mutableListOf<MediaFormatOption>()

                // 1. Opsi Unduh Semua Foto (jika lebih dari 1 gambar)
                if (imageUrls.size > 1) {
                    formatOptions.add(
                        MediaFormatOption(
                            id = "tiktok_all_photos",
                            label = "Unduh Semua Foto (${imageUrls.size} Gambar)",
                            downloadUrl = imageUrls.first(),
                            isVideo = false,
                            qualityLabel = "${imageUrls.size} Foto",
                        )
                    )
                }

                // 2. Opsi Unduh Perorangan / Individual Slide Foto
                imageUrls.forEachIndexed { index, imgUrl ->
                    formatOptions.add(
                        MediaFormatOption(
                            id = "tiktok_photo_${index + 1}",
                            label = "Foto ${index + 1} dari ${imageUrls.size}",
                            downloadUrl = imgUrl,
                            isVideo = false,
                            qualityLabel = "Foto ${index + 1}",
                            ext = "jpg",
                        )
                    )
                }

                // 3. Opsi Video Animasi / Dynamic Video Slideshow (jika didukung TikTok API)
                val dynamicVideoUrl = data.optString("play").takeIf { it.isNotBlank() }
                    ?: data.optString("wmplay").takeIf { it.isNotBlank() }
                if (dynamicVideoUrl != null) {
                    formatOptions.add(
                        MediaFormatOption(
                            id = "tiktok_dynamic_video",
                            label = "Video Animasi Slideshow (MP4)",
                            downloadUrl = dynamicVideoUrl,
                            isVideo = true,
                            qualityLabel = "Video MP4",
                            ext = "mp4",
                        )
                    )
                }

                // 4. Opsi Musik Pengiring Slideshow (jika ada)
                val musicUrl = data.optString("music").takeIf { it.isNotBlank() }
                if (musicUrl != null) {
                    formatOptions.add(
                        MediaFormatOption(
                            id = "tiktok_music",
                            label = "Musik Pengiring (Audio MP3)",
                            downloadUrl = musicUrl,
                            isVideo = false,
                            qualityLabel = "Audio",
                            ext = "mp3",
                        )
                    )
                }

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
        }

        // B. Konten Video Standar (Maksimal: Prioritaskan 'hdplay', lalu 'play', lalu 'wmplay')
        val hdplay = data.optString("hdplay").takeIf { it.isNotBlank() }
        val play = data.optString("play").takeIf { it.isNotBlank() }
        val videoUrl = hdplay ?: play ?: data.optString("wmplay").takeIf { it.isNotBlank() }

        if (videoUrl.isNullOrBlank()) {
            return Result.failure(IOException("Tidak ditemukan URL video TikTok yang valid."))
        }

        val musicUrl = data.optString("music").takeIf { it.isNotBlank() }
        val hdSize = data.optLong("hd_size").takeIf { it > 0L }
        val sdSize = data.optLong("size").takeIf { it > 0L }

        val formatOptions = mutableListOf<MediaFormatOption>()
        if (hdplay != null) {
            formatOptions.add(
                MediaFormatOption(
                    id = "tiktok_hd",
                    label = "Video HD (Tanpa Watermark)",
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
                    label = "Video Standar (Ukuran Ringan)",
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
                    label = "Audio Musik Asli (MP3)",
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
     * Mem-parsing string HTML TikTok untuk ekstraksi video fallback.
     */
    fun parseHtml(html: String, originalUrl: String): Result<MediaItem> {
        val doc = Jsoup.parse(html)
        val videoId = extractIdFromUrl(originalUrl) ?: "${System.currentTimeMillis()}"

        val ogVideo = doc.selectFirst("meta[property=og:video], meta[property=og:video:url]")?.attr("content")
        val ogImage = doc.selectFirst("meta[property=og:image]")?.attr("content")

        if (!ogVideo.isNullOrBlank()) {
            val title = "Suzu_TikTok_${videoId}_${System.currentTimeMillis()}.mp4"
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
            val playUrl = extractJsonVideoUrl(rehydrationScript)
            if (!playUrl.isNullOrBlank()) {
                val title = "Suzu_TikTok_${videoId}_${System.currentTimeMillis()}.mp4"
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

        return Result.failure(IOException("Gagal menemukan media di halaman TikTok."))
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
