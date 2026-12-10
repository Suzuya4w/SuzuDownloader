package com.suzu.downloader.scraper

import com.suzu.downloader.R
import com.suzu.downloader.ui.util.AppStrings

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
import org.json.JSONArray
import org.json.JSONObject
import org.schabi.newpipe.extractor.NewPipe
import org.schabi.newpipe.extractor.Page
import org.schabi.newpipe.extractor.ServiceList
import org.schabi.newpipe.extractor.channel.ChannelInfo
import org.schabi.newpipe.extractor.channel.tabs.ChannelTabInfo
import org.schabi.newpipe.extractor.channel.tabs.ChannelTabs
import org.schabi.newpipe.extractor.playlist.PlaylistInfo
import org.schabi.newpipe.extractor.stream.StreamInfo
import org.schabi.newpipe.extractor.stream.StreamInfoItem
import java.io.IOException
import java.net.URI
import java.util.regex.Pattern

/**
 * Scraper untuk mengekstraksi video dan audio dari YouTube (Video reguler, YouTube Shorts,
 * serta ekspansi Playlist & Channel) menggunakan NewPipeExtractor native on-device secara langsung
 * tanpa perlu mem-bundle binary python/yt-dlp.
 */
class YouTubeScraper(
    private val client: OkHttpClient = NetworkClientProvider.defaultClient,
    private val fallbackConfigProvider: () -> NetworkConfig = { NetworkClientProvider.currentConfig },
    private val nativeExtractor: ((canonicalUrl: String, videoId: String) -> MediaItem?)? = null,
    private val nativeCollectionExtractor: ((url: String, maxItems: Int) -> ExpandedCollectionResult?)? = null,
) : MediaScraper {

    data class ExpandedCollectionEntry(
        val url: String,
        val title: String,
        val thumbnailUrl: String? = null,
        val durationSeconds: Long = -1L,
        val uploader: String? = null,
    )

    data class ExpandedCollectionResult(
        val collectionTitle: String,
        val isChannel: Boolean,
        val entries: List<ExpandedCollectionEntry>,
        val hasMore: Boolean = false,
    )

    companion object {
        const val DEFAULT_COLLECTION_ITEM_LIMIT = 50

        private val YOUTUBE_ID_PATTERN = Pattern.compile(
            "(?:v=|youtu\\.be/|shorts/|embed/|live/)([a-zA-Z0-9_-]{11})"
        )

        private val PLAYLIST_ID_REGEX = Regex(
            "(?:[?&]|^)list=([a-zA-Z0-9_-]+)"
        )

        private val CHANNEL_ID_REGEX = Regex(
            "^/channel/(UC[a-zA-Z0-9_-]+)",
            RegexOption.IGNORE_CASE,
        )

        private val CHANNEL_PATH_REGEX = Regex(
            "^/(?:@[^/?#]+|channel/UC[a-zA-Z0-9_-]+|c/[^/?#]+|user/[^/?#]+)(?:/(?:videos|shorts|streams|live|featured|releases))?/?$",
            RegexOption.IGNORE_CASE,
        )

        private val CHANNEL_TAB_SUFFIX_REGEX = Regex(
            "/(videos|shorts|streams|live|featured|releases)/?$",
            RegexOption.IGNORE_CASE,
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

        private fun isYouTubeDomainHost(host: String?): Boolean {
            val lower = host?.lowercase()?.removePrefix("www.") ?: return false
            return lower == "youtube.com" ||
                lower == "m.youtube.com" ||
                lower == "music.youtube.com" ||
                lower == "youtube-nocookie.com"
        }

        fun extractPlaylistId(url: String): String? {
            return try {
                val uri = URI(url.trim())
                if (!isYouTubeDomainHost(uri.host)) return null
                val query = uri.rawQuery ?: return null
                PLAYLIST_ID_REGEX.find(query)?.groupValues?.getOrNull(1)?.takeIf { it.isNotBlank() }
            } catch (_: Exception) {
                PLAYLIST_ID_REGEX.find(url)?.groupValues?.getOrNull(1)?.takeIf { it.isNotBlank() }
            }
        }

        fun extractChannelId(url: String): String? {
            return try {
                val path = URI(url.trim()).rawPath ?: return null
                CHANNEL_ID_REGEX.find(path)?.groupValues?.getOrNull(1)?.takeIf { it.isNotBlank() }
            } catch (_: Exception) {
                null
            }
        }

        fun isPlaylistUrl(url: String): Boolean {
            val trimmed = url.trim()
            if (trimmed.isBlank()) return false
            return try {
                val uri = URI(trimmed)
                if (!isYouTubeDomainHost(uri.host)) return false
                val playlistId = extractPlaylistId(trimmed) ?: return false
                val path = uri.rawPath.orEmpty().lowercase()
                val hasVideoId = extractVideoId(trimmed) != null
                playlistId.isNotBlank() && (path.startsWith("/playlist") || !hasVideoId)
            } catch (_: Exception) {
                false
            }
        }

        fun isChannelUrl(url: String): Boolean {
            val trimmed = url.trim()
            if (trimmed.isBlank()) return false
            if (extractVideoId(trimmed) != null || isPlaylistUrl(trimmed)) return false
            return try {
                val uri = URI(trimmed)
                if (!isYouTubeDomainHost(uri.host)) return false
                val path = uri.rawPath.orEmpty()
                CHANNEL_PATH_REGEX.matches(path)
            } catch (_: Exception) {
                false
            }
        }

        fun isCollectionUrl(url: String): Boolean = isPlaylistUrl(url) || isChannelUrl(url)

        fun extractChannelTabFilter(url: String): String? {
            return try {
                val path = URI(url.trim()).rawPath.orEmpty().lowercase()
                val suffix = CHANNEL_TAB_SUFFIX_REGEX.find(path)?.groupValues?.getOrNull(1) ?: return null
                when (suffix) {
                    "shorts" -> ChannelTabs.SHORTS
                    "streams", "live" -> ChannelTabs.LIVESTREAMS
                    "releases" -> ChannelTabs.ALBUMS
                    "videos" -> ChannelTabs.VIDEOS
                    else -> null
                }
            } catch (_: Exception) {
                null
            }
        }

        fun normalizeChannelBaseUrl(url: String): String {
            val trimmed = url.trim()
            return try {
                val uri = URI(trimmed)
                val scheme = uri.scheme?.lowercase() ?: "https"
                val host = uri.host ?: "www.youtube.com"
                val rawPath = uri.rawPath.orEmpty().replace(CHANNEL_TAB_SUFFIX_REGEX, "").trimEnd('/')
                "$scheme://$host$rawPath"
            } catch (_: Exception) {
                trimmed.replace(CHANNEL_TAB_SUFFIX_REGEX, "").trimEnd('/')
            }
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

    private fun resolveInvidiousTargets(): List<String> {
        val customInvidiousUrl = normalizeInstanceBaseUrl(fallbackConfigProvider().customInvidiousUrl)
        return buildList {
            if (customInvidiousUrl != null) {
                add(customInvidiousUrl)
            }
            INVIDIOUS_INSTANCES.filterNot { it.equals(customInvidiousUrl, ignoreCase = true) }.forEach {
                add(it)
            }
        }
    }

    /**
     * Mengekspansi tautan Playlist atau Channel YouTube menjadi daftar item video individual.
     */
    suspend fun expandCollection(
        url: String,
        maxItems: Int = DEFAULT_COLLECTION_ITEM_LIMIT,
    ): Result<ExpandedCollectionResult> = withContext(Dispatchers.IO) {
        runCatching {
            val trimmed = url.trim()
            if (!isCollectionUrl(trimmed)) {
                throw IllegalArgumentException(AppStrings.get(R.string.err_youtube_invalid_playlist, "Not a valid YouTube playlist or channel link."))
            }
            val effectiveLimit = maxItems.coerceAtLeast(1)

            // 1. Prioritas Utama: Ekstraksi Native via NewPipeExtractor (atau test hook)
            try {
                val nativeResult = if (nativeCollectionExtractor != null) {
                    nativeCollectionExtractor.invoke(trimmed, effectiveLimit)
                } else {
                    ensureNewPipeInitialized()
                    expandCollectionViaNewPipe(trimmed, effectiveLimit)
                }
                if (nativeResult != null && nativeResult.entries.isNotEmpty()) {
                    return@runCatching nativeResult
                }
            } catch (_: Exception) {
                // Lanjut ke fallback Invidious jika tersedia
            }

            // 2. Fallback: Invidious API untuk Playlist atau Channel ID (/channel/UC...)
            val invidiousTargets = resolveInvidiousTargets()
            val playlistId = extractPlaylistId(trimmed)
            if (isPlaylistUrl(trimmed) && !playlistId.isNullOrBlank()) {
                for (instance in invidiousTargets) {
                    try {
                        val res = extractPlaylistFromInvidious(instance, playlistId, effectiveLimit)
                        if (res != null && res.entries.isNotEmpty()) {
                            return@runCatching res
                        }
                    } catch (_: Exception) {}
                }
            } else {
                val channelId = extractChannelId(trimmed)
                if (!channelId.isNullOrBlank()) {
                    for (instance in invidiousTargets) {
                        try {
                            val res = extractChannelFromInvidious(instance, channelId, effectiveLimit)
                            if (res != null && res.entries.isNotEmpty()) {
                                return@runCatching res
                            }
                        } catch (_: Exception) {}
                    }
                }
            }

            throw IOException(AppStrings.get(R.string.err_youtube_playlist_load_failed, "Failed to load videos from YouTube playlist or channel. Make sure it is public and your connection is stable."))
        }
    }

    private fun expandCollectionViaNewPipe(
        url: String,
        maxItems: Int,
    ): ExpandedCollectionResult? {
        return if (isPlaylistUrl(url)) {
            val playlistId = extractPlaylistId(url)
            val canonicalPlaylistUrl = if (!playlistId.isNullOrBlank()) {
                "https://www.youtube.com/playlist?list=$playlistId"
            } else {
                url
            }
            val playlistInfo = PlaylistInfo.getInfo(ServiceList.YouTube, canonicalPlaylistUrl)
            val entries = mutableListOf<ExpandedCollectionEntry>()
            val seenUrls = mutableSetOf<String>()

            fun appendItems(items: List<StreamInfoItem>?) {
                if (items == null) return
                for (item in items) {
                    if (entries.size >= maxItems) break
                    val itemUrl = item.url?.trim().orEmpty()
                    if (itemUrl.isBlank() || !seenUrls.add(itemUrl)) continue
                    entries.add(
                        ExpandedCollectionEntry(
                            url = itemUrl,
                            title = item.name?.takeIf { it.isNotBlank() } ?: "YouTube Video",
                            thumbnailUrl = item.thumbnails?.firstOrNull()?.url,
                            durationSeconds = item.duration,
                            uploader = item.uploaderName?.takeIf { it.isNotBlank() },
                        )
                    )
                }
            }

            appendItems(playlistInfo.relatedItems)
            var nextPage: Page? = playlistInfo.nextPage
            while (entries.size < maxItems && nextPage != null) {
                val pageResult = PlaylistInfo.getMoreItems(ServiceList.YouTube, canonicalPlaylistUrl, nextPage)
                val beforeSize = entries.size
                appendItems(pageResult.items)
                nextPage = if (pageResult.hasNextPage() && entries.size > beforeSize) pageResult.nextPage else null
            }

            if (entries.isEmpty()) return null
            ExpandedCollectionResult(
                collectionTitle = playlistInfo.name?.takeIf { it.isNotBlank() } ?: "YouTube Playlist",
                isChannel = false,
                entries = entries,
                hasMore = nextPage != null,
            )
        } else {
            val baseChannelUrl = normalizeChannelBaseUrl(url)
            val requestedTab = extractChannelTabFilter(url)
            val channelInfo = ChannelInfo.getInfo(ServiceList.YouTube, baseChannelUrl)
            val tabs = channelInfo.tabs.orEmpty()
            val targetTab = if (requestedTab != null) {
                tabs.firstOrNull { tab ->
                    tab.contentFilters.any { it.equals(requestedTab, ignoreCase = true) }
                }
            } else {
                null
            } ?: tabs.firstOrNull { tab ->
                tab.contentFilters.any { it.equals(ChannelTabs.VIDEOS, ignoreCase = true) }
            } ?: tabs.firstOrNull { tab ->
                tab.contentFilters.any { it.equals(ChannelTabs.SHORTS, ignoreCase = true) }
            } ?: tabs.firstOrNull { tab ->
                tab.contentFilters.any {
                    it.equals(ChannelTabs.TRACKS, ignoreCase = true) ||
                        it.equals(ChannelTabs.LIVESTREAMS, ignoreCase = true)
                }
            } ?: tabs.firstOrNull() ?: return null

            val tabInfo = ChannelTabInfo.getInfo(ServiceList.YouTube, targetTab)
            val entries = mutableListOf<ExpandedCollectionEntry>()
            val seenUrls = mutableSetOf<String>()

            fun appendTabItems(items: List<org.schabi.newpipe.extractor.InfoItem>?) {
                if (items == null) return
                for (item in items) {
                    if (entries.size >= maxItems) break
                    if (item is StreamInfoItem) {
                        val itemUrl = item.url?.trim().orEmpty()
                        if (itemUrl.isBlank() || !seenUrls.add(itemUrl)) continue
                        entries.add(
                            ExpandedCollectionEntry(
                                url = itemUrl,
                                title = item.name?.takeIf { it.isNotBlank() } ?: "YouTube Video",
                                thumbnailUrl = item.thumbnails?.firstOrNull()?.url,
                                durationSeconds = item.duration,
                                uploader = item.uploaderName?.takeIf { it.isNotBlank() }
                                    ?: channelInfo.name?.takeIf { it.isNotBlank() },
                            )
                        )
                    }
                }
            }

            appendTabItems(tabInfo.relatedItems)
            var nextPage: Page? = tabInfo.nextPage
            while (entries.size < maxItems && nextPage != null) {
                val pageResult = ChannelTabInfo.getMoreItems(ServiceList.YouTube, targetTab, nextPage)
                val beforeSize = entries.size
                appendTabItems(pageResult.items)
                nextPage = if (pageResult.hasNextPage() && entries.size > beforeSize) pageResult.nextPage else null
            }

            if (entries.isEmpty()) return null
            ExpandedCollectionResult(
                collectionTitle = channelInfo.name?.takeIf { it.isNotBlank() } ?: "YouTube Channel",
                isChannel = true,
                entries = entries,
                hasMore = nextPage != null,
            )
        }
    }

    private fun extractPlaylistFromInvidious(
        instance: String,
        playlistId: String,
        maxItems: Int,
    ): ExpandedCollectionResult? {
        val request = Request.Builder()
            .url("$instance/api/v1/playlists/$playlistId")
            .header("Accept", "application/json")
            .header("User-Agent", "SuzuDownloader/1.0")
            .build()

        return client.newCall(request).execute().use { resp ->
            if (!resp.isSuccessful) return null
            val respString = resp.body?.string().orEmpty()
            parseInvidiousPlaylistJson(respString, maxItems)
        }
    }

    private fun extractChannelFromInvidious(
        instance: String,
        channelId: String,
        maxItems: Int,
    ): ExpandedCollectionResult? {
        val request = Request.Builder()
            .url("$instance/api/v1/channels/$channelId/videos")
            .header("Accept", "application/json")
            .header("User-Agent", "SuzuDownloader/1.0")
            .build()

        return client.newCall(request).execute().use { resp ->
            if (!resp.isSuccessful) return null
            val respString = resp.body?.string().orEmpty()
            parseInvidiousChannelVideosJson(respString, maxItems)
        }
    }

    fun parseInvidiousPlaylistJson(
        jsonString: String,
        maxItems: Int = DEFAULT_COLLECTION_ITEM_LIMIT,
    ): ExpandedCollectionResult? {
        if (jsonString.isBlank()) return null
        val json = JSONObject(jsonString)
        val title = json.optString("title").takeIf { it.isNotBlank() } ?: "YouTube Playlist"
        val videos = json.optJSONArray("videos") ?: return null
        val entries = parseInvidiousVideoArray(videos, maxItems)
        if (entries.isEmpty()) return null
        return ExpandedCollectionResult(
            collectionTitle = title,
            isChannel = false,
            entries = entries,
            hasMore = videos.length() > entries.size,
        )
    }

    fun parseInvidiousChannelVideosJson(
        jsonString: String,
        maxItems: Int = DEFAULT_COLLECTION_ITEM_LIMIT,
    ): ExpandedCollectionResult? {
        if (jsonString.isBlank()) return null
        val trimmed = jsonString.trim()
        val (videos, authorName) = if (trimmed.startsWith("[")) {
            JSONArray(trimmed) to null
        } else {
            val obj = JSONObject(trimmed)
            val arr = obj.optJSONArray("videos") ?: return null
            arr to obj.optString("author").takeIf { it.isNotBlank() }
        }
        val entries = parseInvidiousVideoArray(videos, maxItems)
        if (entries.isEmpty()) return null
        return ExpandedCollectionResult(
            collectionTitle = authorName ?: entries.firstNotNullOfOrNull { it.uploader } ?: "YouTube Channel",
            isChannel = true,
            entries = entries,
            hasMore = videos.length() > entries.size,
        )
    }

    private fun parseInvidiousVideoArray(
        videos: JSONArray,
        maxItems: Int,
    ): List<ExpandedCollectionEntry> {
        val entries = mutableListOf<ExpandedCollectionEntry>()
        val seenIds = mutableSetOf<String>()
        for (i in 0 until videos.length()) {
            if (entries.size >= maxItems) break
            val item = videos.optJSONObject(i) ?: continue
            val videoId = item.optString("videoId").trim()
            if (videoId.isBlank() || !seenIds.add(videoId)) continue
            val title = item.optString("title").takeIf { it.isNotBlank() } ?: "YouTube_$videoId"
            val author = item.optString("author").takeIf { it.isNotBlank() }
            val duration = item.optLong("lengthSeconds", -1L)
            val thumb = item.optJSONArray("videoThumbnails")
                ?.optJSONObject(0)
                ?.optString("url")
                ?.takeIf { it.isNotBlank() }
                ?: "https://i.ytimg.com/vi/$videoId/hqdefault.jpg"
            entries.add(
                ExpandedCollectionEntry(
                    url = "https://www.youtube.com/watch?v=$videoId",
                    title = title,
                    thumbnailUrl = thumb,
                    durationSeconds = duration,
                    uploader = author,
                )
            )
        }
        return entries
    }

    override suspend fun extract(url: String): Result<MediaItem> = withContext(Dispatchers.IO) {
        runCatching {
            val trimmedUrl = url.trim()
            if (isCollectionUrl(trimmedUrl)) {
                val expanded = expandCollection(trimmedUrl).getOrThrow()
                val firstEntry = expanded.entries.first()
                val options = expanded.entries.mapIndexed { idx, entry ->
                    MediaFormatOption(
                        id = "yt_collection_item_$idx",
                        label = entry.title,
                        downloadUrl = entry.url,
                        isVideo = true,
                        ext = "mp4",
                    )
                }
                return@runCatching MediaItem(
                    title = expanded.collectionTitle,
                    downloadUrls = expanded.entries.map { it.url },
                    isVideo = true,
                    sourcePlatform = "YouTube",
                    thumbnailUri = firstEntry.thumbnailUrl,
                    formatOptions = options,
                    isCarousel = expanded.entries.size > 1,
                    sourceUrl = trimmedUrl,
                )
            }

            val videoId = extractVideoId(trimmedUrl)
                ?: throw IllegalArgumentException(AppStrings.get(R.string.err_youtube_invalid_url, "Invalid YouTube link format or video ID not found."))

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

            val invidiousTargets = resolveInvidiousTargets()

            // 3. Fallback: Coba Invidious instances (custom terlebih dahulu jika disetel)
            for (instance in invidiousTargets) {
                try {
                    val item = extractFromInvidious(instance, videoId, fileName, thumbnail)
                    if (item != null) return@runCatching item
                } catch (_: Exception) {}
            }

            throw IOException(AppStrings.get(R.string.err_youtube_extract_failed, "Failed to extract YouTube video. Make sure the video is public and your internet connection is stable."))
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
                label = AppStrings.get(R.string.format_video_high_mp4, "High Quality Video (MP4)"),
                downloadUrl = downloadUrl,
                isVideo = true,
                qualityLabel = "1080p / 720p",
            )
        )

        if (audioUrl != null) {
            formatOptions.add(
                MediaFormatOption(
                    id = "yt_cobalt_audio",
                    label = AppStrings.get(R.string.format_audio_music_mp3, "Music Audio (MP3)"),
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
                    label = AppStrings.get(R.string.format_extract_audio_m4a, "Extract Audio Only (M4A)"),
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
                                label = AppStrings.get(R.string.format_audio_only_m4a, "Audio Only (M4A)"),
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
