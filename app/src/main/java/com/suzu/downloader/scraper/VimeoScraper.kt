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
import java.io.IOException
import java.util.regex.Pattern

/**
 * Scraper untuk mengekstraksi video dari Vimeo (vimeo.com atau player.vimeo.com).
 * Memanggil config endpoint resmi Vimeo (/video/{id}/config) dengan Referer header
 * untuk menghindari HTTP 403, mendukung progressive MP4 serta HLS (.m3u8) / DASH (.mpd).
 */
class VimeoScraper(
    private val client: OkHttpClient = NetworkClientProvider.defaultClient,
) : MediaScraper {

    override suspend fun extract(url: String): Result<MediaItem> = withContext(Dispatchers.IO) {
        runCatching {
            val videoId = extractVideoId(url)
                ?: throw IllegalArgumentException("Format URL Vimeo tidak valid. Contoh: https://vimeo.com/123456789 atau https://player.vimeo.com/video/123456789")

            val configUrl = "https://player.vimeo.com/video/$videoId/config"
            val request = Request.Builder()
                .url(configUrl)
                .header("User-Agent", USER_AGENT)
                .header("Referer", "https://vimeo.com/")
                .header("Accept", "application/json")
                .build()

            val jsonResponse = client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    throw IOException("HTTP error ${response.code} saat mengakses Vimeo config: ${response.message}")
                }
                response.body?.string().orEmpty()
            }

            parseConfigResponse(jsonResponse, videoId)
                ?: throw IOException(AppStrings.get(R.string.err_vimeo_extract_failed, "Failed to extract media from Vimeo config. The video may be private or password-protected."))
        }
    }

    /**
     * Mengekstrak numeric video ID dari URL Vimeo.
     */
    fun extractVideoId(url: String): String? {
        val pattern = Pattern.compile("vimeo\\.com/(?:channels/[a-zA-Z0-9_-]+/|groups/[a-zA-Z0-9_-]+/videos/|video/)?([0-9]+)", Pattern.CASE_INSENSITIVE)
        val matcher = pattern.matcher(url)
        return if (matcher.find()) {
            matcher.group(1)
        } else null
    }

    /**
     * Mem-parsing JSON respons dari /video/{id}/config.
     */
    fun parseConfigResponse(jsonStr: String, videoId: String): MediaItem? {
        return runCatching {
            val root = JSONObject(jsonStr)

            val videoObj = root.optJSONObject("video")
            val title = videoObj?.optString("title").takeIf { !it.isNullOrBlank() } ?: "Vimeo_$videoId"
            val thumbnail = extractBestThumbnail(videoObj?.optJSONObject("thumbs"))

            val requestObj = root.optJSONObject("request") ?: return null
            val filesObj = requestObj.optJSONObject("files") ?: return null

            val formatOptions = mutableListOf<MediaFormatOption>()

            // 1. Periksa format progressive (Direct MP4)
            val progressiveArray = filesObj.optJSONArray("progressive")
            if (progressiveArray != null && progressiveArray.length() > 0) {
                data class ProgItem(val quality: String, val height: Int, val url: String)
                val progItems = mutableListOf<ProgItem>()

                for (i in 0 until progressiveArray.length()) {
                    val p = progressiveArray.optJSONObject(i) ?: continue
                    val pUrl = p.optString("url").takeIf { it.isNotBlank() } ?: continue
                    val quality = p.optString("quality").takeIf { it.isNotBlank() } ?: "Source"
                    val height = p.optInt("height", 0)
                    progItems.add(ProgItem(quality, height, pUrl))
                }

                val sortedProg = progItems.sortedByDescending { it.height }
                for ((idx, item) in sortedProg.withIndex()) {
                    formatOptions.add(
                        MediaFormatOption(
                            id = "vimeo_mp4_${item.quality}",
                            label = if (idx == 0) AppStrings.get(R.string.format_video_best_variant_mp4, "Best Quality (%s MP4)", item.quality) else "Resolusi ${item.quality} (MP4)",
                            downloadUrl = item.url,
                            isVideo = true,
                            qualityLabel = item.quality,
                            ext = "mp4",
                        )
                    )
                }
            }

            // 2. Jika tidak ada progressive, periksa format HLS (.m3u8)
            if (formatOptions.isEmpty()) {
                val hlsObj = filesObj.optJSONObject("hls")
                val cdns = hlsObj?.optJSONObject("cdns")
                val defaultCdn = hlsObj?.optString("default_cdn").orEmpty()

                var hlsUrl: String? = null
                if (cdns != null) {
                    val chosenCdnObj = cdns.optJSONObject(defaultCdn) ?: cdns.keys().asSequence().firstOrNull()?.let { cdns.optJSONObject(it) }
                    hlsUrl = chosenCdnObj?.optString("avc_url")?.takeIf { it.isNotBlank() && it.contains(".m3u8") }
                        ?: chosenCdnObj?.optString("url")?.takeIf { it.isNotBlank() && it.contains(".m3u8") }
                }

                if (hlsUrl != null) {
                    formatOptions.add(
                        MediaFormatOption(
                            id = "vimeo_hls",
                            label = AppStrings.get(R.string.format_video_stream_original, "Original Quality Stream Video (HLS / MP4)"),
                            downloadUrl = hlsUrl,
                            isVideo = true,
                            qualityLabel = "HLS",
                            ext = "mp4",
                        )
                    )
                }
            }

            // 3. Periksa format DASH (.mpd) jika masih kosong
            if (formatOptions.isEmpty()) {
                val dashObj = filesObj.optJSONObject("dash")
                val cdns = dashObj?.optJSONObject("cdns")
                val defaultCdn = dashObj?.optString("default_cdn").orEmpty()

                var dashUrl: String? = null
                if (cdns != null) {
                    val chosenCdnObj = cdns.optJSONObject(defaultCdn) ?: cdns.keys().asSequence().firstOrNull()?.let { cdns.optJSONObject(it) }
                    dashUrl = chosenCdnObj?.optString("url")?.takeIf { it.isNotBlank() && it.contains(".mpd") }
                }

                if (dashUrl != null) {
                    formatOptions.add(
                        MediaFormatOption(
                            id = "vimeo_dash",
                            label = AppStrings.get(R.string.format_video_stream_dash, "DASH Stream Video (.mpd)"),
                            downloadUrl = dashUrl,
                            isVideo = true,
                            qualityLabel = "DASH",
                            ext = "mp4",
                        )
                    )
                }
            }

            if (formatOptions.isEmpty()) return null

            val primaryOption = formatOptions.first()
            val primaryUrl = primaryOption.downloadUrl

            // Opsi Audio Saja
            formatOptions.add(
                MediaFormatOption(
                    id = "vimeo_audio",
                    label = AppStrings.get(R.string.format_audio_only_m4a, "Audio Only (M4A)"),
                    downloadUrl = primaryUrl,
                    isVideo = false,
                    qualityLabel = "Audio",
                    ext = "m4a",
                )
            )

            val safeTitle = sanitizeFileName(title)
            val fileName = "Suzu_Vimeo_${safeTitle}_${System.currentTimeMillis()}.mp4"

            MediaItem(
                title = fileName,
                downloadUrls = listOf(primaryUrl),
                isVideo = true,
                sourcePlatform = "Vimeo",
                thumbnailUri = thumbnail,
                formatOptions = formatOptions,
                isCarousel = false,
            )
        }.getOrNull()
    }

    private fun extractBestThumbnail(thumbs: JSONObject?): String? {
        if (thumbs == null) return null
        val keys = listOf("1280", "960", "640", "base")
        for (k in keys) {
            val url = thumbs.optString(k).takeIf { it.isNotBlank() }
            if (url != null) return url
        }
        return null
    }

    private fun sanitizeFileName(name: String): String {
        return name.replace(Regex("""[\\/:*?"<>|\s]+"""), "_").take(60)
    }

    companion object {
        private const val USER_AGENT = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Safari/537.36"
    }
}
