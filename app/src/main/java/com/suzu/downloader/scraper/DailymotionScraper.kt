package com.suzu.downloader.scraper

import com.suzu.downloader.R
import com.suzu.downloader.ui.util.AppStrings

import com.suzu.downloader.data.model.MediaFormatOption
import com.suzu.downloader.data.model.MediaItem
import com.suzu.downloader.data.network.NetworkClientProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Cookie
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.IOException
import java.util.regex.Pattern

/**
 * Scraper untuk mengekstraksi video dari Dailymotion (dailymotion.com atau dai.ly).
 * Mengambil metadata resmi player Dailymotion (/player/metadata/video/{id}),
 * meneruskan session cookies (v1st, dmts) ke CDN proxy, dan mengekstrak stream master HLS / MP4.
 */
class DailymotionScraper(
    private val client: OkHttpClient = NetworkClientProvider.defaultClient,
) : MediaScraper {

    override suspend fun extract(url: String): Result<MediaItem> = withContext(Dispatchers.IO) {
        runCatching {
            val videoId = extractVideoId(url)
                ?: throw IllegalArgumentException("Format URL Dailymotion tidak valid. Contoh: https://www.dailymotion.com/video/x8abcd atau https://dai.ly/x8abcd")

            val metadataUrl = "https://www.dailymotion.com/player/metadata/video/$videoId"
            val request = Request.Builder()
                .url(metadataUrl)
                .header("User-Agent", USER_AGENT)
                .header("Accept", "application/json")
                .header("Referer", "https://www.dailymotion.com/")
                .build()

            val (jsonResponse, responseCookies) = client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    throw IOException("HTTP error ${response.code} saat mengakses Dailymotion: ${response.message}")
                }
                val body = response.body?.string().orEmpty()
                val cookies = Cookie.parseAll(response.request.url, response.headers)
                body to cookies
            }

            // Meneruskan cookie respons (seperti v1st & dmts) ke domain dailymotion.com untuk akses proxy CDN
            forwardCookiesToCdnDomain(responseCookies)

            parseMetadataResponse(jsonResponse, videoId)
                ?: throw IOException(AppStrings.get(R.string.err_dailymotion_extract_failed, "Failed to extract video stream from Dailymotion metadata. The video may be private or deleted."))
        }
    }

    /**
     * Mengekstrak video ID dari URL Dailymotion.
     */
    fun extractVideoId(url: String): String? {
        val dailyPattern = Pattern.compile("dai\\.ly/([a-zA-Z0-9]+)", Pattern.CASE_INSENSITIVE)
        val m1 = dailyPattern.matcher(url)
        if (m1.find()) {
            return m1.group(1)
        }

        val standardPattern = Pattern.compile("dailymotion\\.com/video/([a-zA-Z0-9]+)", Pattern.CASE_INSENSITIVE)
        val m2 = standardPattern.matcher(url)
        if (m2.find()) {
            return m2.group(1)
        }

        return null
    }

    /**
     * Mem-parsing JSON respons dari /player/metadata/video/{id}.
     */
    fun parseMetadataResponse(jsonStr: String, videoId: String): MediaItem? {
        return runCatching {
            val root = JSONObject(jsonStr)

            val title = root.optString("title").takeIf { it.isNotBlank() } ?: "Dailymotion_$videoId"
            val posterUrl = root.optString("poster_url").takeIf { it.isNotBlank() }
                ?: extractBestPoster(root.optJSONObject("posters"))

            val qualitiesObj = root.optJSONObject("qualities") ?: return null
            val formatOptions = mutableListOf<MediaFormatOption>()

            // 1. Ekstraksi Master Playlist HLS (qualities.auto)
            val autoArray = qualitiesObj.optJSONArray("auto")
            var masterHlsUrl: String? = null
            if (autoArray != null && autoArray.length() > 0) {
                for (i in 0 until autoArray.length()) {
                    val q = autoArray.optJSONObject(i) ?: continue
                    val streamUrl = q.optString("url").takeIf { it.isNotBlank() }
                    if (streamUrl != null) {
                        masterHlsUrl = streamUrl
                        formatOptions.add(
                            MediaFormatOption(
                                id = "dm_hls_auto",
                                label = AppStrings.get(R.string.format_video_original_hls_mp4, "Original Quality Video (HLS / MP4)"),
                                downloadUrl = streamUrl,
                                isVideo = true,
                                qualityLabel = "HLS",
                                ext = "mp4",
                            )
                        )
                        break
                    }
                }
            }

            // 2. Ekstraksi format kualitas resolusi tertentu jika tersedia (misal 1080, 720, 480, 380, 240)
            val resolutionKeys = listOf("1080", "720", "480", "380", "240")
            for (res in resolutionKeys) {
                val resArray = qualitiesObj.optJSONArray(res) ?: continue
                for (i in 0 until resArray.length()) {
                    val item = resArray.optJSONObject(i) ?: continue
                    val resUrl = item.optString("url").takeIf { it.isNotBlank() } ?: continue
                    val mime = item.optString("type")
                    val isMp4 = mime.contains("mp4")

                    formatOptions.add(
                        MediaFormatOption(
                            id = "dm_video_$res",
                            label = AppStrings.get(R.string.format_video_resolution, "Resolution %dp (%s)", res, if (isMp4) "MP4" else "HLS"),
                            downloadUrl = resUrl,
                            isVideo = true,
                            qualityLabel = "${res}p",
                            ext = "mp4",
                        )
                    )
                    break
                }
            }

            if (formatOptions.isEmpty()) return null

            val primaryOption = formatOptions.first()
            val primaryUrl = primaryOption.downloadUrl

            // Opsi Audio Saja
            formatOptions.add(
                MediaFormatOption(
                    id = "dm_audio",
                    label = AppStrings.get(R.string.format_audio_only_m4a, "Audio Only (M4A)"),
                    downloadUrl = primaryUrl,
                    isVideo = false,
                    qualityLabel = "Audio",
                    ext = "m4a",
                )
            )

            val safeTitle = sanitizeFileName(title)
            val fileName = "Suzu_Dailymotion_${safeTitle}_${System.currentTimeMillis()}.mp4"

            MediaItem(
                title = fileName,
                downloadUrls = listOf(primaryUrl),
                isVideo = true,
                sourcePlatform = "Dailymotion",
                thumbnailUri = posterUrl,
                formatOptions = formatOptions,
                isCarousel = false,
            )
        }.getOrNull()
    }

    private fun extractBestPoster(posters: JSONObject?): String? {
        if (posters == null) return null
        val keys = listOf("1080", "720", "480", "360", "240", "60")
        for (k in keys) {
            val url = posters.optString(k).takeIf { it.isNotBlank() }
            if (url != null) return url
        }
        return null
    }

    private fun forwardCookiesToCdnDomain(cookies: List<Cookie>) {
        if (cookies.isEmpty()) return
        val cdnBase = "https://dailymotion.com".toHttpUrlOrNull() ?: return
        NetworkClientProvider.cookieJar.saveFromResponse(cdnBase, cookies)
    }

    private fun sanitizeFileName(name: String): String {
        return name.replace(Regex("""[\\/:*?"<>|\s]+"""), "_").take(60)
    }

    companion object {
        private const val USER_AGENT = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Safari/537.36"
    }
}
