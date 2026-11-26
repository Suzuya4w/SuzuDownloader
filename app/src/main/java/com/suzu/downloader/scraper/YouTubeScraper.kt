package com.suzu.downloader.scraper

import com.suzu.downloader.data.model.MediaFormatOption
import com.suzu.downloader.data.model.MediaItem
import com.suzu.downloader.data.model.NetworkConfig
import com.suzu.downloader.data.network.NetworkClientProvider
import com.suzu.downloader.data.network.NewPipeDownloader
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import org.schabi.newpipe.extractor.NewPipe
import org.schabi.newpipe.extractor.stream.StreamInfo
import java.io.IOException
import java.net.URI
import java.util.regex.Pattern

/**
 * Scraper untuk mengekstraksi video dan audio dari YouTube (Video reguler & YouTube Shorts)
 * menggunakan NewPipeExtractor native on-device secara langsung tanpa perlu mem-bundle binary python/yt-dlp.
 */
class YouTubeScraper(
    private val client: OkHttpClient = NetworkClientProvider.defaultClient,
    private val fallbackConfigProvider: () -> NetworkConfig = { NetworkClientProvider.currentConfig },
    private val nativeExtractor: ((canonicalUrl: String, videoId: String) -> MediaItem?)? = null,
) : MediaScraper {

    companion object {
        private val YOUTUBE_ID_PATTERN = Pattern.compile(
            "(?:v=|youtu\\.be/|shorts/|embed/|live/)([a-zA-Z0-9_-]{11})"
        )

        val COBALT_INSTANCES = listOf(
            "https://api.cobalt.tools",
            "https://cobalt-api.kwiatekm.tokyo",
        )

        val INVIDIOUS_INSTANCES = listOf(
            "https://invidious.nerdvpn.de",
            "https://yewtu.be",
        )

        fun normalizeInstanceBaseUrl(rawUrl: String?): String? {
            val trimmed = rawUrl?.trim()?.trimEnd('/')?.takeIf { it.isNotBlank() } ?: return null
            return try {
                val uri = URI(trimmed)
                val scheme = uri.scheme?.lowercase() ?: return null
                val host = uri.host?.lowercase()?.takeIf { it.isNotBlank() } ?: return null
                val isLocalHttp = scheme == "http" && (
                    host == "localhost" ||
                        host == "127.0.0.1" ||
                        host == "::1" ||
                        host.startsWith("10.") ||
                        host.startsWith("192.168.") ||
                        isPrivate172Host(host)
                    )
                if (scheme == "https" || isLocalHttp) {
                    val portPart = if (uri.port != -1) ":${uri.port}" else ""
                    val pathPart = uri.rawPath?.trimEnd('/').orEmpty()
                    "$scheme://$host$portPart$pathPart"
                } else {
                    null
                }
            } catch (_: Exception) {
                null
            }
        }

        private fun isPrivate172Host(host: String): Boolean {
            if (!host.startsWith("172.")) return false
            val secondOctet = host.removePrefix("172.").substringBefore('.').toIntOrNull() ?: return false
            return secondOctet in 16..31
        }

        fun extractVideoId(url: String): String? {
            val matcher = YOUTUBE_ID_PATTERN.matcher(url)
            return if (matcher.find()) matcher.group(1) else null
        }
    }

    private fun ensureNewPipeInitialized() {
        try {
            if (NewPipe.getDownloader() == null) {
                NewPipe.init(NewPipeDownloader(client))
            }
        } catch (_: Exception) {
            try {
                NewPipe.init(NewPipeDownloader(client))
            } catch (_: Exception) {}
        }
    }

    override suspend fun extract(url: String): Result<MediaItem> = withContext(Dispatchers.IO) {
        runCatching {
            val videoId = extractVideoId(url)
                ?: throw IllegalArgumentException("Format tautan YouTube tidak valid atau ID video tidak ditemukan.")

            val canonicalUrl = "https://www.youtube.com/watch?v=$videoId"

            // 1. Prioritas Utama: Ekstraksi Native langsung di perangkat via NewPipeExtractor
            try {
                val nativeItem = if (nativeExtractor != null) {
                    nativeExtractor.invoke(canonicalUrl, videoId)
                } else {
                    ensureNewPipeInitialized()
                    extractViaNewPipe(canonicalUrl, videoId)
                }
                if (nativeItem != null) return@runCatching nativeItem
            } catch (_: Exception) {
                // Fallback ke metode API jika ada kendala
            }

            // Fallback: Ambil judul & thumbnail via YouTube oEmbed
            val (oEmbedTitle, oEmbedThumb) = fetchOEmbedInfo(canonicalUrl)
            val thumbnail = oEmbedThumb
                ?: "https://i.ytimg.com/vi/$videoId/maxresdefault.jpg"

            val cleanTitlePrefix = (oEmbedTitle ?: "YouTube_Video")
                .replace(Regex("[^a-zA-Z0-9_.-]"), "_")
                .trim('_')
                .take(40)
                .ifBlank { "YouTube_${videoId}" }

            val fileName = "Suzu_YT_${cleanTitlePrefix}_${videoId}.mp4"

            val fallbackConfig = fallbackConfigProvider()
            val customCobaltUrl = normalizeInstanceBaseUrl(fallbackConfig.customCobaltUrl)
            val customCobaltApiKey = fallbackConfig.customCobaltApiKey.trim().takeIf { it.isNotBlank() }
            val cobaltTargets = buildList {
                if (customCobaltUrl != null) {
                    add(customCobaltUrl to customCobaltApiKey)
                }
                COBALT_INSTANCES.filterNot { it.equals(customCobaltUrl, ignoreCase = true) }.forEach {
                    add(it to null)
                }
            }

            // 2. Fallback: Coba Cobalt instances (custom terlebih dahulu jika disetel)
            for ((instance, apiKey) in cobaltTargets) {
                try {
                    val item = extractFromCobalt(instance, canonicalUrl, videoId, fileName, thumbnail, apiKey)
                    if (item != null) return@runCatching item
                } catch (_: Exception) {}
            }

            val customInvidiousUrl = normalizeInstanceBaseUrl(fallbackConfig.customInvidiousUrl)
            val invidiousTargets = buildList {
                if (customInvidiousUrl != null) {
                    add(customInvidiousUrl)
                }
                INVIDIOUS_INSTANCES.filterNot { it.equals(customInvidiousUrl, ignoreCase = true) }.forEach {
                    add(it)
                }
            }

            // 3. Fallback: Coba Invidious instances (custom terlebih dahulu jika disetel)
            for (instance in invidiousTargets) {
                try {
                    val item = extractFromInvidious(instance, videoId, fileName, thumbnail)
                    if (item != null) return@runCatching item
                } catch (_: Exception) {}
            }

            throw IOException("Gagal mengekstrak video YouTube. Pastikan video bersifat publik dan koneksi internet stabil.")
        }
    }

    fun extractViaNewPipe(canonicalUrl: String, videoId: String): MediaItem? {
        val streamInfo = StreamInfo.getInfo(canonicalUrl)
        val title = streamInfo.name.orEmpty().ifBlank { "YouTube_$videoId" }
        val cleanTitlePrefix = title
            .replace(Regex("[^a-zA-Z0-9_.-]"), "_")
            .trim('_')
            .take(40)
            .ifBlank { "YouTube_$videoId" }

        val thumbUrl = streamInfo.thumbnails?.firstOrNull()?.url
            ?: "https://i.ytimg.com/vi/$videoId/maxresdefault.jpg"

        val formatOptions = mutableListOf<MediaFormatOption>()

        // 1. Audio Streams (M4A / Opus) - Urutkan bitrate tertinggi untuk kualitas maksimal
        val audioStreams = streamInfo.audioStreams.orEmpty().sortedByDescending { it.averageBitrate }
        var bestAudioUrl: String? = null
        var bestM4aUrl: String? = null

        for (aStream in audioStreams) {
            val aUrl = aStream.content
            if (aUrl.isNullOrBlank()) continue
            val formatName = aStream.format?.getName() ?: "m4a"
            val bitrate = if (aStream.averageBitrate > 0) "${aStream.averageBitrate}kbps" else "Audio"
            val isM4a = formatName.equals("m4a", ignoreCase = true) ||
                    formatName.contains("mp4", ignoreCase = true) ||
                    formatName.contains("aac", ignoreCase = true)

            if (bestM4aUrl == null && isM4a) {
                bestM4aUrl = aUrl
            }
            if (bestAudioUrl == null) {
                bestAudioUrl = aUrl
            }

            val audioExt = when {
                isM4a -> "m4a"
                formatName.contains("ogg", ignoreCase = true) -> "ogg"
                formatName.contains("opus", ignoreCase = true) || formatName.contains("webm", ignoreCase = true) -> "opus"
                formatName.contains("mp3", ignoreCase = true) -> "mp3"
                else -> "m4a"
            }

            formatOptions.add(
                MediaFormatOption(
                    id = "yt_native_audio_${bitrate}_$formatName",
                    label = "Audio ($bitrate $formatName)",
                    downloadUrl = aUrl,
                    isVideo = false,
                    qualityLabel = bitrate,
                    ext = audioExt,
                )
            )
        }

        val primaryAudioUrl = bestM4aUrl ?: bestAudioUrl

        // 2. Progressive Video Streams (jika tersedia, video + audio menyatu)
        val videoStreams = streamInfo.videoStreams.orEmpty()
        var bestVideoUrl: String? = null

        for (vStream in videoStreams) {
            val streamUrl = vStream.content
            if (streamUrl.isNullOrBlank()) continue
            val quality = vStream.resolution ?: "Video"
            val formatName = vStream.format?.getName() ?: "mp4"

            if (bestVideoUrl == null) {
                bestVideoUrl = streamUrl
            }

            formatOptions.add(
                MediaFormatOption(
                    id = "yt_native_${quality}_$formatName",
                    label = "$quality (MP4)",
                    downloadUrl = streamUrl,
                    isVideo = true,
                    qualityLabel = quality,
                    ext = formatName,
                )
            )
        }

        // 3. Video-Only Streams (DASH) - MP4 (H.264)
        // YouTube modern memisahkan aliran video & audio, sehingga videoOnlyStreams adalah sumber utama 1080p, 720p, 480p, 360p
        val videoOnlyStreams = streamInfo.videoOnlyStreams.orEmpty()
        for (voStream in videoOnlyStreams) {
            val streamUrl = voStream.content
            if (streamUrl.isNullOrBlank()) continue
            val formatName = voStream.format?.getName() ?: ""
            val isMp4 = formatName.contains("mp4", ignoreCase = true) || formatName.contains("mpeg", ignoreCase = true)
            if (!isMp4) continue

            val quality = voStream.resolution ?: "Video"
            if (bestVideoUrl == null) {
                bestVideoUrl = streamUrl
            }

            if (formatOptions.none { it.qualityLabel == quality && it.isVideo }) {
                formatOptions.add(
                    MediaFormatOption(
                        id = "yt_native_vo_${quality}_mp4",
                        label = "$quality (MP4)",
                        downloadUrl = streamUrl,
                        isVideo = true,
                        qualityLabel = quality,
                        ext = "mp4",
                        requiresAudioMux = true,
                    )
                )
            }
        }

        if (bestVideoUrl == null && primaryAudioUrl == null) return null

        val primaryUrl = bestVideoUrl ?: primaryAudioUrl!!
        val isVideo = bestVideoUrl != null
        val ext = if (isVideo) "mp4" else "m4a"
        val fileName = "Suzu_YT_${cleanTitlePrefix}_$videoId.$ext"

        return MediaItem(
            title = fileName,
            downloadUrls = listOf(primaryUrl),
            isVideo = isVideo,
            sourcePlatform = "YouTube",
            thumbnailUri = thumbUrl,
            audioUrl = primaryAudioUrl,
            formatOptions = formatOptions,
        )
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
        apiKey: String? = null,
    ): MediaItem? {
        val payload = JSONObject().apply {
            put("url", url)
            put("videoQuality", "1080")
            put("downloadMode", "auto")
        }
        val mediaType = "application/json; charset=utf-8".toMediaType()
        val body = payload.toString().toRequestBody(mediaType)

        val requestBuilder = Request.Builder()
            .url("$instance/")
            .header("Accept", "application/json")
            .header("Content-Type", "application/json")
            .header("User-Agent", "SuzuDownloader/1.0")
        if (!apiKey.isNullOrBlank()) {
            val authValue = if (
                apiKey.startsWith("Api-Key ", ignoreCase = true) ||
                apiKey.startsWith("Bearer ", ignoreCase = true)
            ) {
                apiKey
            } else {
                "Api-Key $apiKey"
            }
            requestBuilder.header("Authorization", authValue)
        }
        val request = requestBuilder.post(body).build()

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
            val clen = stream.optString("clen").toLongOrNull() ?: stream.optLong("contentLength").takeIf { it > 0L }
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
                        fileSizeEstimate = clen,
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
