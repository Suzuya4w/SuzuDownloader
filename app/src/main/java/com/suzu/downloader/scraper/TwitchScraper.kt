package com.suzu.downloader.scraper

import com.suzu.downloader.R
import com.suzu.downloader.ui.util.AppStrings

import com.suzu.downloader.data.model.MediaFormatOption
import com.suzu.downloader.data.model.MediaItem
import com.suzu.downloader.data.network.NetworkClientProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.io.IOException
import java.net.URLEncoder
import java.util.regex.Pattern

/**
 * Scraper untuk mengekstraksi klip video dari Twitch (clips.twitch.tv atau twitch.tv/{channel}/clip/{slug}).
 * Menggunakan GraphQL endpoint resmi Twitch (gql.twitch.tv) dengan Client-ID publik web,
 * serta menyematkan Playback Access Token (signature & token) ke setiap URL video.
 */
class TwitchScraper(
    private val client: OkHttpClient = NetworkClientProvider.defaultClient,
) : MediaScraper {

    override suspend fun extract(url: String): Result<MediaItem> = withContext(Dispatchers.IO) {
        runCatching {
            val slug = extractSlug(url)
                ?: throw IllegalArgumentException("Format URL Twitch Clip tidak valid. Contoh: https://clips.twitch.tv/AwkwardHelplessWolverine")

            val gqlBody = JSONObject().apply {
                put("query", """
                    query(${'$'}slug: ID!) {
                      clip(slug: ${'$'}slug) {
                        id
                        title
                        thumbnailURL
                        broadcaster {
                          displayName
                        }
                        playbackAccessToken(params: {platform: "web", playerBackend: "mediaplayer"}) {
                          signature
                          value
                        }
                        videoQualities {
                          frameRate
                          quality
                          sourceURL
                        }
                      }
                    }
                """.trimIndent())
                put("variables", JSONObject().apply {
                    put("slug", slug)
                })
            }.toString()

            val request = Request.Builder()
                .url(TWITCH_GQL_URL)
                .header("Client-ID", TWITCH_WEB_CLIENT_ID)
                .header("User-Agent", USER_AGENT)
                .header("Accept", "application/json")
                .header("Content-Type", "application/json")
                .post(gqlBody.toRequestBody("application/json".toMediaType()))
                .build()

            val jsonResponse = client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    throw IOException("HTTP error ${response.code} saat mengakses Twitch GQL: ${response.message}")
                }
                response.body?.string().orEmpty()
            }

            parseGqlClipResponse(jsonResponse, slug)
                ?: throw IOException(AppStrings.get(R.string.err_twitch_no_clip, "Could not find Twitch clip data. The clip may have been deleted or expired."))
        }
    }

    /**
     * Mengekstrak slug klip dari URL Twitch.
     */
    fun extractSlug(url: String): String? {
        val clipsDomainPattern = Pattern.compile("clips\\.twitch\\.tv/([a-zA-Z0-9_-]+)", Pattern.CASE_INSENSITIVE)
        val m1 = clipsDomainPattern.matcher(url)
        if (m1.find()) {
            return m1.group(1)
        }

        val channelClipPattern = Pattern.compile("/clip/([a-zA-Z0-9_-]+)", Pattern.CASE_INSENSITIVE)
        val m2 = channelClipPattern.matcher(url)
        if (m2.find()) {
            return m2.group(1)
        }

        return null
    }

    /**
     * Mem-parsing JSON response dari Twitch GraphQL endpoint.
     */
    fun parseGqlClipResponse(jsonStr: String, slug: String): MediaItem? {
        return runCatching {
            val root = JSONObject(jsonStr)
            val data = root.optJSONObject("data") ?: return null
            val clip = data.optJSONObject("clip") ?: return null

            val title = clip.optString("title").takeIf { it.isNotBlank() } ?: "Twitch_Clip_$slug"
            val broadcaster = clip.optJSONObject("broadcaster")?.optString("displayName").orEmpty()
            val thumbnail = clip.optString("thumbnailURL").takeIf { it.isNotBlank() }

            val playbackTokenObj = clip.optJSONObject("playbackAccessToken") ?: return null
            val signature = playbackTokenObj.optString("signature").takeIf { it.isNotBlank() } ?: return null
            val rawValue = playbackTokenObj.optString("value").takeIf { it.isNotBlank() } ?: return null
            val encodedValue = URLEncoder.encode(rawValue, "UTF-8")

            val qualitiesArray = clip.optJSONArray("videoQualities") ?: return null
            if (qualitiesArray.length() == 0) return null

            data class QualityItem(val quality: String, val frameRate: Double, val url: String)
            val qualityItems = mutableListOf<QualityItem>()

            for (i in 0 until qualitiesArray.length()) {
                val qObj = qualitiesArray.optJSONObject(i) ?: continue
                val quality = qObj.optString("quality").takeIf { it.isNotBlank() } ?: "Source"
                val frameRate = qObj.optDouble("frameRate", 30.0)
                val rawSourceUrl = qObj.optString("sourceURL").takeIf { it.isNotBlank() } ?: continue

                // Sematkan signature & playback token
                val separator = if (rawSourceUrl.contains("?")) "&" else "?"
                val authorizedUrl = "$rawSourceUrl${separator}sig=$signature&token=$encodedValue"
                qualityItems.add(QualityItem(quality, frameRate, authorizedUrl))
            }

            if (qualityItems.isEmpty()) return null

            // Urutkan kualitas tertinggi terlebih dahulu
            val sortedQualities = qualityItems.sortedByDescending { it.quality.filter { ch -> ch.isDigit() }.toIntOrNull() ?: 0 }
            val bestQuality = sortedQualities.first()

            val safeTitle = sanitizeFileName(if (broadcaster.isNotBlank()) "${broadcaster}_-_$title" else title)
            val fileName = "Suzu_Twitch_${safeTitle}_${System.currentTimeMillis()}.mp4"

            val formatOptions = mutableListOf<MediaFormatOption>()
            for ((idx, q) in sortedQualities.withIndex()) {
                val fpsLabel = if (q.frameRate > 35) "${q.quality}p60" else "${q.quality}p"
                formatOptions.add(
                    MediaFormatOption(
                        id = "twitch_video_${q.quality}",
                        label = if (idx == 0) AppStrings.get(R.string.format_video_best_variant_mp4, "Best Quality (%s MP4)", fpsLabel) else "Resolusi $fpsLabel (MP4)",
                        downloadUrl = q.url,
                        isVideo = true,
                        qualityLabel = fpsLabel,
                        ext = "mp4",
                    )
                )
            }

            // Opsi Audio Saja
            formatOptions.add(
                MediaFormatOption(
                    id = "twitch_audio",
                    label = AppStrings.get(R.string.format_audio_only_m4a, "Audio Only (M4A)"),
                    downloadUrl = bestQuality.url,
                    isVideo = false,
                    qualityLabel = "Audio",
                    ext = "m4a",
                )
            )

            MediaItem(
                title = fileName,
                downloadUrls = listOf(bestQuality.url),
                isVideo = true,
                sourcePlatform = "Twitch",
                thumbnailUri = thumbnail,
                formatOptions = formatOptions,
                isCarousel = false,
            )
        }.getOrNull()
    }

    private fun sanitizeFileName(name: String): String {
        return name.replace(Regex("""[\\/:*?"<>|\s]+"""), "_").take(60)
    }

    companion object {
        private const val TWITCH_GQL_URL = "https://gql.twitch.tv/gql"
        private const val TWITCH_WEB_CLIENT_ID = "kimne78kx3ncx6brgo4mv6wki5h1ko"
        private const val USER_AGENT = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Safari/537.36"
    }
}
