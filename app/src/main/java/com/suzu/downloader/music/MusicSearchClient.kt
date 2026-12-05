package com.suzu.downloader.music

import com.suzu.downloader.data.model.MusicSearchResult
import com.suzu.downloader.data.model.stripLeadingArtistFromTitle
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
import org.schabi.newpipe.extractor.ServiceList
import org.schabi.newpipe.extractor.search.SearchInfo
import org.schabi.newpipe.extractor.stream.StreamInfoItem
import java.net.URLEncoder
import kotlin.math.abs

enum class MusicSearchMode {
    YOUTUBE_MUSIC,
    YOUTUBE_GENERAL,
}

/**
 * Pencari lagu audio studio tanpa login Google:
 * 1. Prioritas utama: YouTube Music `WEB_REMIX` filter `Songs` (mengutamakan track album/Topic resmi,
 *    tahan terhadap typo, dan mengembalikan artis, judul, album, durasi, serta thumbnail bersih).
 * 2. Fallback: NewPipeExtractor `SearchInfo` dengan filter `music_songs` jika `WEB_REMIX` gagal.
 */
class MusicSearchClient(
    private val client: OkHttpClient = NetworkClientProvider.defaultClient,
) {

    companion object {
        private const val YTM_SEARCH_URL = "https://music.youtube.com/youtubei/v1/search?prettyPrint=false"
        private const val YTM_SONGS_PARAMS = "EgWKAQIIAWoKEAMQBBAJEAoQBQ%3D%3D"
        private const val YTM_CLIENT_VERSION = "1.20241101.01.00"
        private val DURATION_REGEX = Regex("\\b(\\d{1,2}):(\\d{2})(?::(\\d{2}))?\\b")

        fun parseDurationText(text: String): Int? {
            val match = DURATION_REGEX.find(text) ?: return null
            val first = match.groupValues[1].toIntOrNull() ?: return null
            val second = match.groupValues[2].toIntOrNull() ?: return null
            val third = match.groupValues.getOrNull(3)?.toIntOrNull()
            return if (third != null) {
                first * 3600 + second * 60 + third
            } else {
                first * 60 + second
            }
        }

        /**
         * Mem-parsing JSON respons `music.youtube.com/youtubei/v1/search` menjadi daftar [MusicSearchResult].
         */
        fun parseYtMusicSearchResponse(
            jsonString: String,
            queryForJunkCheck: String = "",
            limit: Int = 15,
        ): List<MusicSearchResult> {
            if (jsonString.isBlank()) return emptyList()
            val root = JSONObject(jsonString)
            val renderers = mutableListOf<JSONObject>()
            collectRenderers(root, renderers)

            val results = mutableListOf<MusicSearchResult>()
            val seenVideoIds = mutableSetOf<String>()

            for (renderer in renderers) {
                if (results.size >= limit) break
                val videoId = renderer.optJSONObject("playlistItemData")?.optString("videoId")?.trim().orEmpty()
                if (videoId.isBlank() || !seenVideoIds.add(videoId)) continue

                val flexCols = renderer.optJSONArray("flexColumns") ?: continue
                val colTexts = mutableListOf<String>()
                for (i in 0 until flexCols.length()) {
                    val runs = flexCols.optJSONObject(i)
                        ?.optJSONObject("musicResponsiveListItemFlexColumnRenderer")
                        ?.optJSONObject("text")
                        ?.optJSONArray("runs")
                    colTexts.add(extractRunsText(runs))
                }

                val songTitle = colTexts.getOrNull(0)?.trim().orEmpty()
                if (songTitle.isBlank()) continue
                val metaText = colTexts.getOrNull(1)?.trim().orEmpty()
                if (SmartRadioEngine.isJunkVersion(songTitle, queryForJunkCheck) ||
                    SmartRadioEngine.isJunkVersion(metaText, queryForJunkCheck)
                ) {
                    continue
                }

                val metaParts = metaText.split("•").map { it.trim() }.filter { it.isNotBlank() }
                val artist = metaParts.getOrNull(0)
                    ?.takeIf { parseDurationText(it) == null }
                    .orEmpty()
                val durationSec = parseDurationText(metaText)
                val album = metaParts.drop(1)
                    .firstOrNull { parseDurationText(it) == null }
                    .orEmpty()

                val thumbnails = renderer.optJSONObject("thumbnail")
                    ?.optJSONObject("musicThumbnailRenderer")
                    ?.optJSONObject("thumbnail")
                    ?.optJSONArray("thumbnails")
                val bestThumb = thumbnails?.optJSONObject(thumbnails.length() - 1)?.optString("url")
                    ?.takeIf { it.isNotBlank() }
                    ?: "https://i.ytimg.com/vi/$videoId/hqdefault.jpg"

                results.add(
                    MusicSearchResult(
                        videoId = videoId,
                        title = songTitle,
                        artist = artist,
                        album = album,
                        durationSec = durationSec,
                        thumbnailUrl = bestThumb,
                        watchUrl = "https://www.youtube.com/watch?v=$videoId",
                    )
                )
            }
            return results
        }

        private fun extractRunsText(runs: JSONArray?): String {
            if (runs == null) return ""
            val sb = StringBuilder()
            for (i in 0 until runs.length()) {
                val text = runs.optJSONObject(i)?.optString("text").orEmpty()
                sb.append(text)
            }
            return sb.toString()
        }

        private fun collectRenderers(node: Any?, out: MutableList<JSONObject>) {
            when (node) {
                is JSONObject -> {
                    val renderer = node.optJSONObject("musicResponsiveListItemRenderer")
                    if (renderer != null) {
                        out.add(renderer)
                    }
                    val keys = node.keys()
                    while (keys.hasNext()) {
                        val key = keys.next()
                        collectRenderers(node.opt(key), out)
                    }
                }
                is JSONArray -> {
                    for (i in 0 until node.length()) {
                        collectRenderers(node.opt(i), out)
                    }
                }
            }
        }
    }

    /**
     * Mencari lagu/audio dari YouTube Music (studio album) atau YouTube Umum (remix, cover, live, dll).
     */
    suspend fun searchSongs(
        query: String,
        limit: Int = 12,
        mode: MusicSearchMode = MusicSearchMode.YOUTUBE_MUSIC,
    ): List<MusicSearchResult> = withContext(Dispatchers.IO) {
        val cleanQuery = SmartRadioEngine.normalizeText(query)
        if (cleanQuery.isBlank()) return@withContext emptyList()

        if (mode == MusicSearchMode.YOUTUBE_GENERAL) {
            return@withContext try {
                searchViaNewPipeFallback(cleanQuery, limit, songsOnly = false)
            } catch (_: Exception) {
                emptyList()
            }
        }

        val ytmResults = try {
            searchViaYtMusic(cleanQuery, limit)
        } catch (_: Exception) {
            emptyList()
        }
        if (ytmResults.isNotEmpty()) {
            return@withContext ytmResults
        }

        try {
            searchViaNewPipeFallback(cleanQuery, limit, songsOnly = true)
        } catch (_: Exception) {
            emptyList()
        }
    }

    /**
     * Mengambil metadata ringkas satu tautan video YouTube via oEmbed agar cepat untuk pencarian/bulk URL.
     */
    suspend fun fetchYouTubeVideoMetadata(videoUrl: String): MusicSearchResult? = withContext(Dispatchers.IO) {
        val videoId = extractVideoIdFromUrl(videoUrl) ?: return@withContext null
        val canonicalUrl = "https://www.youtube.com/watch?v=$videoId"
        val fallbackThumb = "https://i.ytimg.com/vi/$videoId/hqdefault.jpg"
        try {
            val encoded = URLEncoder.encode(canonicalUrl, "UTF-8")
            val req = Request.Builder()
                .url("https://www.youtube.com/oembed?url=$encoded&format=json")
                .header("User-Agent", "Mozilla/5.0")
                .build()
            client.newCall(req).execute().use { resp ->
                if (resp.isSuccessful) {
                    val obj = JSONObject(resp.body?.string().orEmpty())
                    val title = obj.optString("title").trim()
                    val author = obj.optString("author_name").trim().removeSuffix(" - Topic").trim()
                    val thumb = obj.optString("thumbnail_url").takeIf { it.isNotBlank() } ?: fallbackThumb
                    if (title.isNotBlank()) {
                        return@withContext MusicSearchResult(
                            videoId = videoId,
                            title = stripLeadingArtistFromTitle(author, title),
                            artist = author,
                            thumbnailUrl = thumb,
                            watchUrl = canonicalUrl,
                        )
                    }
                }
            }
        } catch (_: Exception) {
        }
        MusicSearchResult(
            videoId = videoId,
            title = canonicalUrl,
            artist = "YouTube",
            thumbnailUrl = fallbackThumb,
            watchUrl = canonicalUrl,
        )
    }

    /**
     * Mencari versi audio studio terbaik untuk sepasang Artis + Judul dengan toleransi durasi.
     */
    suspend fun resolveStudioTrack(
        artist: String,
        title: String,
        expectedDurationSec: Int? = null,
        durationToleranceSec: Int = 10,
    ): MusicSearchResult? = withContext(Dispatchers.IO) {
        val query = if (artist.isNotBlank()) "$artist $title" else title
        val candidates = searchSongs(query, limit = 6)
        if (candidates.isEmpty()) return@withContext null

        val targetArtistKey = SmartRadioEngine.primaryArtistKey(artist)
        candidates.maxByOrNull { item ->
            var score = 0
            val itemArtistKey = SmartRadioEngine.primaryArtistKey(item.artist)
            if (targetArtistKey.isNotBlank()) {
                when {
                    itemArtistKey.contains(targetArtistKey) || targetArtistKey.contains(itemArtistKey) -> score += 60
                    item.album.lowercase().replace(Regex("[^a-z0-9]"), "").contains(targetArtistKey) -> score += 15
                }
            }
            if (expectedDurationSec != null && item.durationSec != null) {
                val diff = abs(expectedDurationSec - item.durationSec)
                score += if (diff <= durationToleranceSec) {
                    40 - diff
                } else {
                    -30
                }
            }
            score
        }
    }

    private fun searchViaYtMusic(query: String, limit: Int): List<MusicSearchResult> {
        val payload = JSONObject().apply {
            put(
                "context",
                JSONObject().apply {
                    put(
                        "client",
                        JSONObject().apply {
                            put("clientName", "WEB_REMIX")
                            put("clientVersion", YTM_CLIENT_VERSION)
                            put("hl", "en")
                            put("gl", "US")
                        }
                    )
                }
            )
            put("query", query)
            put("params", YTM_SONGS_PARAMS)
        }
        val body = payload.toString().toRequestBody("application/json; charset=utf-8".toMediaType())
        val request = Request.Builder()
            .url(YTM_SEARCH_URL)
            .header("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36")
            .header("Origin", "https://music.youtube.com")
            .header("Content-Type", "application/json")
            .post(body)
            .build()

        client.newCall(request).execute().use { resp ->
            if (!resp.isSuccessful) return emptyList()
            val bodyStr = resp.body?.string().orEmpty()
            return parseYtMusicSearchResponse(bodyStr, queryForJunkCheck = query, limit = limit)
        }
    }

    private fun searchViaNewPipeFallback(
        query: String,
        limit: Int,
        songsOnly: Boolean = true,
    ): List<MusicSearchResult> {
        try {
            if (NewPipe.getDownloader() == null) {
                NewPipe.init(NewPipeDownloader(client))
            }
        } catch (_: Exception) {
        }

        val queryHandler = try {
            val contentFilter = if (songsOnly) listOf("music_songs") else listOf("videos")
            ServiceList.YouTube.searchQHFactory.fromQuery(query, contentFilter, null)
        } catch (_: Exception) {
            ServiceList.YouTube.searchQHFactory.fromQuery(query)
        }
        val searchInfo = SearchInfo.getInfo(ServiceList.YouTube, queryHandler)
        val out = mutableListOf<MusicSearchResult>()
        for (item in searchInfo.relatedItems.orEmpty()) {
            if (out.size >= limit) break
            if (item !is StreamInfoItem) continue
            val rawUrl = item.url?.trim().orEmpty()
            val videoId = extractVideoIdFromUrl(rawUrl) ?: continue
            val itemTitle = item.name?.trim().orEmpty()
            if (itemTitle.isBlank()) continue
            val uploader = item.uploaderName?.trim().orEmpty()
            if (songsOnly && SmartRadioEngine.isJunkVersion(itemTitle, query)) continue

            val cleanArtist = uploader.removeSuffix(" - Topic").trim()
            val cleanTitle = stripLeadingArtistFromTitle(cleanArtist, itemTitle)
            val dur = item.duration.takeIf { it > 0L }?.toInt()
            out.add(
                MusicSearchResult(
                    videoId = videoId,
                    title = cleanTitle,
                    artist = cleanArtist,
                    durationSec = dur,
                    thumbnailUrl = item.thumbnails?.lastOrNull()?.url ?: "https://i.ytimg.com/vi/$videoId/hqdefault.jpg",
                    watchUrl = "https://www.youtube.com/watch?v=$videoId",
                )
            )
        }
        return out
    }

    private fun extractVideoIdFromUrl(url: String): String? {
        if (url.isBlank()) return null
        val match = Regex("(?:v=|youtu\\.be/|shorts/|live/|embed/)([a-zA-Z0-9_-]{11})").find(url)
        return match?.groupValues?.getOrNull(1)
    }
}
