package com.suzu.downloader.scraper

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
import java.util.regex.Pattern

/**
 * Scraper untuk mengekstraksi video dan audio dari YouTube (Video reguler & YouTube Shorts)
 * menggunakan extractor API publik yang ringan tanpa perlu mem-bundle binary yt-dlp.
 */
class YouTubeScraper(
    private val client: OkHttpClient = NetworkClientProvider.defaultClient,
) : MediaScraper {

    companion object {
        private val YOUTUBE_ID_PATTERN = Pattern.compile(
            "(?:v=|youtu\\.be/|shorts/|embed/)([a-zA-Z0-9_-]{11})"
        )

        val COBALT_INSTANCES = listOf(
            "https://api.cobalt.tools",
            "https://cobalt-api.kwiatekm.tokyo",
            "https://api.co.wuk.sh",
        )

        val INVIDIOUS_INSTANCES = listOf(
            "https://invidious.nerdvpn.de",
            "https://inv.tux.pizza",
            "https://vid.puffyan.us",
        )

        fun extractVideoId(url: String): String? {
            val matcher = YOUTUBE_ID_PATTERN.matcher(url)
            return if (matcher.find()) matcher.group(1) else null
        }
    }

    override suspend fun extract(url: String): Result<MediaItem> = withContext(Dispatchers.IO) {
        runCatching {
            val videoId = extractVideoId(url)
                ?: throw IllegalArgumentException("Format tautan YouTube tidak valid atau ID video tidak ditemukan.")

            val canonicalUrl = "https://www.youtube.com/watch?v=$videoId"

            // 1. Ambil judul & thumbnail asli via YouTube oEmbed
            val (oEmbedTitle, oEmbedThumb) = fetchOEmbedInfo(canonicalUrl)
            val thumbnail = oEmbedThumb
                ?: "https://i.ytimg.com/vi/$videoId/maxresdefault.jpg"

            val cleanTitlePrefix = (oEmbedTitle ?: "YouTube_Video")
                .replace(Regex("[^a-zA-Z0-9_.-]"), "_")
                .trim('_')
                .take(40)
                .ifBlank { "YouTube_${videoId}" }

            val fileName = "Suzu_YT_${cleanTitlePrefix}_${videoId}.mp4"

            // 2. Coba ekstraksi dari Cobalt instances
            for (instance in COBALT_INSTANCES) {
                try {
                    val item = extractFromCobalt(instance, canonicalUrl, videoId, fileName, thumbnail)
                    if (item != null) return@runCatching item
                } catch (_: Exception) {
                }
            }

            // 3. Fallback: Coba ekstraksi dari Invidious public instances
            for (instance in INVIDIOUS_INSTANCES) {
                try {
                    val item = extractFromInvidious(instance, videoId, fileName, thumbnail)
                    if (item != null) return@runCatching item
                } catch (_: Exception) {
                }
            }

            throw IOException("Gagal mengekstrak video YouTube dari seluruh instance API. Silakan periksa koneksi internet atau coba beberapa saat lagi.")
        }
    }

    private fun fetchOEmbedInfo(url: String): Pair<String?, String?> {
        return try {
            val oEmbedUrl = "https://www.youtube.com/oembed?url=${java.net.URLEncoder.encode(url, "UTF-8")}&format=json"
            val req = Request.Builder()
                .url(oEmbedUrl)
                .header("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36")
                .build()
            client.newCall(req).execute().use { resp ->
                if (resp.isSuccessful) {
                    val json = JSONObject(resp.body?.string().orEmpty())
                    val title = json.optString("title").takeIf { it.isNotBlank() }
                    val thumb = json.optString("thumbnail_url").takeIf { it.isNotBlank() }
                    title to thumb
                } else null to null
            }
        } catch (_: Exception) {
            null to null
        }
    }

    private fun extractFromCobalt(
        instance: String,
        url: String,
        videoId: String,
        fileName: String,
        thumbUrl: String?,
    ): MediaItem? {
        val payload = JSONObject().apply {
            put("url", url)
            put("videoQuality", "1080")
            put("downloadMode", "auto")
        }
        val mediaType = "application/json; charset=utf-8".toMediaType()
        val body = payload.toString().toRequestBody(mediaType)

        val request = Request.Builder()
            .url("$instance/")
            .header("Accept", "application/json")
            .header("Content-Type", "application/json")
            .header("User-Agent", "SuzuDownloader/1.0")
            .post(body)
            .build()

        return client.newCall(request).execute().use { resp ->
            if (!resp.isSuccessful) return null
            val respString = resp.body?.string().orEmpty()
            parseCobaltJson(respString, videoId, fileName, thumbUrl)
        }
    }

    private fun extractFromInvidious(
        instance: String,
        videoId: String,
        fileName: String,
        thumbUrl: String?,
    ): MediaItem? {
        val request = Request.Builder()
            .url("$instance/api/v1/videos/$videoId")
            .header("Accept", "application/json")
            .header("User-Agent", "SuzuDownloader/1.0")
            .build()

        return client.newCall(request).execute().use { resp ->
            if (!resp.isSuccessful) return null
            val respString = resp.body?.string().orEmpty()
            parseInvidiousJson(respString, videoId, fileName, thumbUrl)
        }
    }

    fun parseCobaltJson(
        jsonString: String,
        videoId: String,
        fileName: String,
        thumbUrl: String?,
    ): MediaItem? {
        val json = JSONObject(jsonString)
        val downloadUrl = json.optString("url").takeIf { it.isNotBlank() }
            ?: json.optString("stream").takeIf { it.isNotBlank() }
            ?: return null

        val audioUrl = json.optString("audio").takeIf { it.isNotBlank() }
        val formatOptions = mutableListOf<MediaFormatOption>()

        formatOptions.add(
            MediaFormatOption(
                id = "yt_cobalt_video",
                label = "Video Kualitas Tinggi (MP4)",
                downloadUrl = downloadUrl,
                isVideo = true,
                qualityLabel = "1080p / 720p",
            )
        )

        if (audioUrl != null) {
            formatOptions.add(
                MediaFormatOption(
                    id = "yt_cobalt_audio",
                    label = "Audio Musik (MP3)",
                    downloadUrl = audioUrl,
                    isVideo = false,
                    qualityLabel = "MP3",
                    ext = "mp3",
                )
            )
        } else {
            formatOptions.add(
                MediaFormatOption(
                    id = "yt_cobalt_audio_extract",
                    label = "Ekstrak Audio Saja (M4A)",
                    downloadUrl = downloadUrl,
                    isVideo = false,
                    qualityLabel = "Audio",
                    ext = "m4a",
                )
            )
        }

        return MediaItem(
            title = fileName,
            downloadUrls = listOf(downloadUrl),
            isVideo = true,
            sourcePlatform = "YouTube",
            thumbnailUri = thumbUrl,
            audioUrl = audioUrl,
            formatOptions = formatOptions,
        )
    }

    fun parseInvidiousJson(
        jsonString: String,
        videoId: String,
        fileName: String,
        thumbUrl: String?,
    ): MediaItem? {
        val json = JSONObject(jsonString)
        val title = json.optString("title").ifBlank { fileName }
        val formatStreams = json.optJSONArray("formatStreams") ?: return null
        val formatOptions = mutableListOf<MediaFormatOption>()
        var bestVideoUrl: String? = null

        for (i in 0 until formatStreams.length()) {
            val stream = formatStreams.getJSONObject(i)
            val streamUrl = stream.optString("url")
            val container = stream.optString("container")
            val quality = stream.optString("qualityLabel")
            if (streamUrl.isNotBlank() && (container.equals("mp4", ignoreCase = true) || streamUrl.contains(".mp4"))) {
                if (bestVideoUrl == null) {
                    bestVideoUrl = streamUrl
                }
                formatOptions.add(
                    MediaFormatOption(
                        id = "yt_invidious_$quality",
                        label = "$quality (MP4)",
                        downloadUrl = streamUrl,
                        isVideo = true,
                        qualityLabel = quality,
                    )
                )
            }
        }

        val adaptiveFormats = json.optJSONArray("adaptiveFormats")
        var bestAudioUrl: String? = null
        if (adaptiveFormats != null) {
            for (i in 0 until adaptiveFormats.length()) {
                val format = adaptiveFormats.getJSONObject(i)
                val type = format.optString("type")
                if (type.startsWith("audio/")) {
                    val aUrl = format.optString("url")
                    if (aUrl.isNotBlank()) {
                        bestAudioUrl = aUrl
                        formatOptions.add(
                            MediaFormatOption(
                                id = "yt_invidious_audio",
                                label = "Audio Saja (M4A)",
                                downloadUrl = aUrl,
                                isVideo = false,
                                qualityLabel = "Audio",
                                ext = "m4a",
                            )
                        )
                        break
                    }
                }
            }
        }

        if (bestVideoUrl == null && bestAudioUrl == null) return null

        val primaryUrl = bestVideoUrl ?: bestAudioUrl!!
        val isVideo = bestVideoUrl != null
        val ext = if (isVideo) "mp4" else "m4a"
        val safeFileName = "Suzu_YT_${title.replace(Regex("[^a-zA-Z0-9_.-]"), "_").trim('_').take(40)}_$videoId.$ext"

        return MediaItem(
            title = safeFileName,
            downloadUrls = listOf(primaryUrl),
            isVideo = isVideo,
            sourcePlatform = "YouTube",
            thumbnailUri = thumbUrl,
            audioUrl = bestAudioUrl,
            formatOptions = formatOptions,
        )
    }
}
