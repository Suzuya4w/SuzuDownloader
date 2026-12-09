package com.suzu.downloader.music

import com.suzu.downloader.data.model.MusicAlbumDetail
import com.suzu.downloader.data.model.MusicAlbumResult
import com.suzu.downloader.data.model.MusicArtistLink
import com.suzu.downloader.data.model.MusicArtistProfile
import com.suzu.downloader.data.model.MusicArtistResult
import com.suzu.downloader.data.model.MusicSearchResult
import com.suzu.downloader.data.model.RadioMood
import com.suzu.downloader.data.model.stripLeadingArtistFromTitle
import com.suzu.downloader.data.network.NetworkClientProvider
import com.suzu.downloader.data.network.NewPipeDownloader
import com.suzu.downloader.data.repository.CookieStorageRepository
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
import java.security.MessageDigest
import java.util.Locale
import kotlin.math.abs

enum class MusicSearchMode {
    YOUTUBE_MUSIC,
    YOUTUBE_GENERAL,
    ARTISTS,
}

/**
 * Pencari lagu audio studio tanpa login Google:
 * 1. Prioritas utama: YouTube Music `WEB_REMIX` filter `Songs` (mengutamakan track album/Topic resmi,
 *    tahan terhadap typo, dan mengembalikan artis, judul, album, durasi, serta thumbnail bersih).
 * 2. Fallback: NewPipeExtractor `SearchInfo` dengan filter `music_songs` jika `WEB_REMIX` gagal.
 */
class MusicSearchClient(
    private val client: OkHttpClient = NetworkClientProvider.defaultClient,
    private val youtubeCookieProvider: () -> String? = {
        CookieStorageRepository.getSavedCookie(CookieStorageRepository.PLATFORM_YOUTUBE)
    },
) {

    data class YtMusicRadioPage(
        val tracks: List<MusicSearchResult>,
        val continuationToken: String? = null,
        val playlistId: String? = null,
        val visitorData: String? = null,
        val relatedBrowseId: String? = null,
    )

    companion object {
        private const val YTM_SEARCH_URL = "https://music.youtube.com/youtubei/v1/search?prettyPrint=false"
        private const val YTM_NEXT_URL = "https://music.youtube.com/youtubei/v1/next?prettyPrint=false"
        private const val YTM_BROWSE_URL = "https://music.youtube.com/youtubei/v1/browse?prettyPrint=false"
        private const val YT_WEB_NEXT_URL = "https://www.youtube.com/youtubei/v1/next?prettyPrint=false"
        private const val YTM_SONGS_PARAMS = "EgWKAQIIAWoKEAMQBBAJEAoQBQ%3D%3D"
        private const val YTM_ARTISTS_PARAMS = "EgWKAQIgAWoKEAMQBBAJEAoQBQ%3D%3D"
        private const val YTM_ALBUMS_PARAMS = "EgWKAQIYAWoKEAMQBBAJEAoQBQ%3D%3D"
        private const val YTM_CLIENT_VERSION = "1.20250303.01.00"
        private const val YT_WEB_CLIENT_VERSION = "2.20250303.01.00"
        private val DURATION_REGEX = Regex("\\b(\\d{1,2}):(\\d{2})(?::(\\d{2}))?\\b")

        @Volatile
        private var cachedVisitorData: String? = null

        /**
         * Membangun header `Authorization: SAPISIDHASH ...` standar YouTube Web/Music
         * saat pengguna memiliki session cookie YouTube tersimpan di CookieStorageRepository.
         */
        internal fun buildSapisidHashAuthHeader(
            cookieHeader: String,
            origin: String,
            nowEpochSec: Long = System.currentTimeMillis() / 1000L,
        ): String? {
            val sapisid = CookieStorageRepository.extractCookieValue(cookieHeader, "SAPISID")
                ?.takeIf { it.isNotBlank() }
                ?: CookieStorageRepository.extractCookieValue(cookieHeader, "__Secure-3PAPISID")
                    ?.takeIf { it.isNotBlank() }
                ?: return null
            val input = "$nowEpochSec $sapisid $origin"
            val digest = MessageDigest.getInstance("SHA-1").digest(input.toByteArray(Charsets.UTF_8))
            val hex = digest.joinToString("") { "%02x".format(it) }
            return "SAPISIDHASH ${nowEpochSec}_$hex"
        }

        private val TYPE_PREFIX_LABELS = setOf(
            "song",
            "video",
            "single",
            "ep",
            "album",
            "playlist",
            "artist",
            "podcast",
            "lagu",
        )
        private val GENERIC_QUERY_TOKENS = setOf(
            "official",
            "audio",
            "video",
            "music",
            "lyric",
            "lyrics",
            "visualizer",
            "hd",
            "4k",
            "hq",
            "song",
        )

        private val REUPLOADER_CHANNEL_KEYWORDS = listOf(
            "lyrics",
            "lyric",
            "7clouds",
            "nightcore",
            "vibe music",
            "syrebralvibes",
            "taj tracks",
            "unique vibes",
            "chilltracks",
            "karaoke",
            "sing king",
            "8d tunes",
            "slowed",
            "sped up",
        )

        private fun isLikelyReuploaderChannel(artistLower: String, queryLower: String): Boolean {
            if (artistLower.isBlank()) return false
            return REUPLOADER_CHANNEL_KEYWORDS.any { kw ->
                artistLower.contains(kw) && !queryLower.contains(kw)
            }
        }

        private fun normalizeTokens(text: String): List<String> {
            return SmartRadioEngine.normalizeText(text)
                .lowercase()
                .replace(Regex("\\b(?:feat\\.?|ft\\.?|featuring)\\b.*$"), "")
                .split(Regex("[^a-z0-9]+"))
                .filter { it.length >= 2 && it !in GENERIC_QUERY_TOKENS }
        }

        private fun normalizeCompact(text: String): String {
            return SmartRadioEngine.normalizeText(text)
                .lowercase()
                .replace(Regex("\\b(?:feat\\.?|ft\\.?|featuring)\\b.*$"), "")
                .replace(Regex("[^a-z0-9]+"), "")
        }

        private fun countMatchingTokens(queryTokens: List<String>, haystackTokens: List<String>, haystackCompact: String): Int {
            var matched = 0
            for (qt in queryTokens) {
                val hit = haystackTokens.any { ht ->
                    ht == qt || (qt.length >= 4 && (ht.contains(qt) || qt.contains(ht)))
                } || (qt.length >= 4 && haystackCompact.contains(qt))
                if (hit) matched++
            }
            return matched
        }

        internal fun computeQueryRelevanceScore(item: MusicSearchResult, query: String): Int {
            val queryTokens = normalizeTokens(query)
            if (queryTokens.isEmpty()) return 0

            val haystackText = "${item.title} ${item.artist} ${item.album}"
            val haystackTokens = normalizeTokens(haystackText)
            val haystackCompact = normalizeCompact(haystackText)
            val matched = countMatchingTokens(queryTokens, haystackTokens, haystackCompact)
            val ratio = matched.toFloat() / queryTokens.size.toFloat()

            var score = when {
                ratio >= 0.99f -> 120
                ratio >= 0.70f -> 70
                ratio >= 0.50f -> 15
                matched > 0 -> -90
                else -> -220
            }

            val seed = SmartRadioEngine.parseSeedText(query)
            val targetTitle = seed.title.ifBlank { query }
            val cleanTargetTitle = normalizeCompact(targetTitle)
            val cleanItemTitle = normalizeCompact(stripLeadingArtistFromTitle(item.artist, item.title))
            if (cleanTargetTitle.isNotBlank() && cleanItemTitle.isNotBlank()) {
                score += when {
                    cleanItemTitle == cleanTargetTitle -> 80
                    cleanItemTitle.contains(cleanTargetTitle) || cleanTargetTitle.contains(cleanItemTitle) -> 45
                    else -> {
                        val titleTokens = normalizeTokens(targetTitle)
                        val itemTitleTokens = normalizeTokens(item.title)
                        if (titleTokens.isNotEmpty()) {
                            val tMatched = countMatchingTokens(titleTokens, itemTitleTokens, cleanItemTitle)
                            val tRatio = tMatched.toFloat() / titleTokens.size.toFloat()
                            when {
                                tRatio >= 0.75f -> 35
                                tRatio < 0.40f -> -120
                                else -> 0
                            }
                        } else 0
                    }
                }
            }
            return score
        }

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
            val maxScan = (limit * 2).coerceAtLeast(limit)
            val lowerQuery = queryForJunkCheck.lowercase()
            val queryAllowsLong = listOf("full", "concert", "konser", "live", "mix", "medley", "hour")
                .any { lowerQuery.contains(it) }

            for (renderer in renderers) {
                if (results.size >= maxScan) break
                val videoId = renderer.optJSONObject("playlistItemData")?.optString("videoId")?.trim().orEmpty()
                if (videoId.isBlank() || !seenVideoIds.add(videoId)) continue

                val flexCols = renderer.optJSONArray("flexColumns") ?: continue
                val colTexts = mutableListOf<String>()
                var extractedArtistLinks: List<MusicArtistLink> = emptyList()
                var extractedAlbumBrowseId: String? = null
                for (i in 0 until flexCols.length()) {
                    val runs = flexCols.optJSONObject(i)
                        ?.optJSONObject("musicResponsiveListItemFlexColumnRenderer")
                        ?.optJSONObject("text")
                        ?.optJSONArray("runs")
                    colTexts.add(extractRunsText(runs))
                    if (i == 1 && runs != null) {
                        if (extractedArtistLinks.isEmpty()) {
                            extractedArtistLinks = extractArtistLinksFromRuns(runs)
                        }
                        if (extractedAlbumBrowseId == null) {
                            extractedAlbumBrowseId = extractAlbumBrowseIdFromRuns(runs)
                        }
                    }
                }
                val artistBrowseId = extractedArtistLinks.firstOrNull()?.browseId

                val songTitle = colTexts.getOrNull(0)?.trim().orEmpty()
                if (songTitle.isBlank()) continue
                val metaText = colTexts.getOrNull(1)?.trim().orEmpty()
                // Hanya buang kategori karaoke/loop/non-lagu di sini; versi live/remix/cover tetap
                // dipertahankan lalu diturunkan peringkatnya di rankStudioResults agar kreator asli tidak terbuang.
                if (SmartRadioEngine.isHardCatalogJunk(songTitle, queryForJunkCheck) ||
                    SmartRadioEngine.isHardCatalogJunk(metaText, queryForJunkCheck)
                ) {
                    continue
                }

                val rawParts = metaText.split("•").map { it.trim() }.filter { it.isNotBlank() }
                val firstLower = rawParts.firstOrNull()?.lowercase().orEmpty()
                if (firstLower in setOf("album", "playlist", "artist", "podcast") && parseDurationText(metaText) == null) {
                    continue
                }
                val metaParts = if (firstLower in TYPE_PREFIX_LABELS) {
                    rawParts.drop(1)
                } else {
                    rawParts
                }
                val artist = metaParts.getOrNull(0)
                    ?.takeIf { parseDurationText(it) == null }
                    .orEmpty()
                val durationSec = parseDurationText(metaText)
                if (!queryAllowsLong && durationSec != null && durationSec > 720) {
                    continue
                }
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
                        artistBrowseId = artistBrowseId,
                        artistLinks = extractedArtistLinks,
                        albumBrowseId = extractedAlbumBrowseId,
                    )
                )
            }
            return rankStudioResults(results, queryForJunkCheck).take(limit)
        }

        /**
         * Memeringkat kandidat hasil pencarian agar versi studio / official audio / lyric
         * berada di atas, sedangkan acara langsung / konser / durasi tak wajar diturunkan.
         */
        fun rankStudioResults(
            candidates: List<MusicSearchResult>,
            query: String,
            preserveOriginalOrderBias: Boolean = false,
        ): List<MusicSearchResult> {
            if (candidates.size <= 1) return candidates
            val lowerQuery = query.lowercase()
            val queryTokens = normalizeTokens(query)
            val queryAllowsLong = listOf("full", "concert", "konser", "live", "mix", "medley", "hour")
                .any { lowerQuery.contains(it) }

            return candidates.withIndex().sortedByDescending { (origIdx, item) ->
                var score = computeQueryRelevanceScore(item, query)
                val titleLower = item.title.lowercase()
                val artistLower = item.artist.lowercase()
                val albumLower = item.album.lowercase()
                val combined = "$titleLower $artistLower $albumLower"

                if (SmartRadioEngine.isLiveShowOrEvent(combined, query)) score -= 220
                else if (SmartRadioEngine.isJunkVersion(combined, query)) score -= 110

                // Bonus kuat jika nama artis/kreator cocok langsung dengan query agar kreator asli menang atas re-uploader
                val artistTokens = normalizeTokens(item.artist)
                if (artistTokens.isNotEmpty() && queryTokens.isNotEmpty()) {
                    val artistCompact = normalizeCompact(item.artist)
                    val matchedArtistTokens = countMatchingTokens(artistTokens, queryTokens, normalizeCompact(query))
                    val artistRatio = matchedArtistTokens.toFloat() / artistTokens.size.toFloat()
                    when {
                        artistRatio >= 0.80f -> score += 55
                        matchedArtistTokens > 0 || (artistCompact.length >= 4 && normalizeCompact(query).contains(artistCompact)) -> score += 28
                    }
                }

                if (isLikelyReuploaderChannel(artistLower, lowerQuery)) {
                    score -= 35
                }

                when {
                    titleLower.contains("official audio") || artistLower.endsWith("topic") -> score += 35
                    titleLower.contains("official music video") || titleLower.contains("official video") -> score += 24
                    titleLower.contains("lyric") && !isLikelyReuploaderChannel(artistLower, lowerQuery) -> score += 8
                }
                if (item.album.isNotBlank() && !SmartRadioEngine.isLiveShowOrEvent(albumLower, query)) {
                    score += 18
                }
                val dur = item.durationSec
                if (!queryAllowsLong && dur != null) {
                    when {
                        dur > 660 -> score -= 100
                        dur < 45 -> score -= 80
                        dur in 90..480 -> score += 12
                    }
                }
                if (preserveOriginalOrderBias) {
                    // Pada mode YouTube umum, beri bobot tambahan pada urutan asli YouTube agar kreator resmi #1-#3 tidak tertimbun
                    score += (10 - origIdx).coerceAtLeast(0) * 6
                }
                // Pertahankan urutan asli untuk skor yang sama
                score * 100 - origIdx
            }.map { it.value }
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

        private fun collectObjectsByKey(node: Any?, targetKey: String, out: MutableList<JSONObject>) {
            when (node) {
                is JSONObject -> {
                    val matched = node.optJSONObject(targetKey)
                    if (matched != null) {
                        out.add(matched)
                    }
                    val keys = node.keys()
                    while (keys.hasNext()) {
                        val key = keys.next()
                        collectObjectsByKey(node.opt(key), targetKey, out)
                    }
                }
                is JSONArray -> {
                    for (i in 0 until node.length()) {
                        collectObjectsByKey(node.opt(i), targetKey, out)
                    }
                }
            }
        }

        private fun collectPrimaryPlaylistPanelRenderers(node: Any?, out: MutableList<JSONObject>) {
            when (node) {
                is JSONObject -> {
                    val wrapper = node.optJSONObject("playlistPanelVideoWrapperRenderer")
                    if (wrapper != null) {
                        // Hanya ambil primaryRenderer (versi Audio/Song utama) dan lewati blok
                        // `counterpart` / `counterpartRenderer` (versi MV) agar tidak memakan jatah
                        // limit atau memicu lagu duplikat dengan videoId berbeda.
                        val primary = wrapper.optJSONObject("primaryRenderer")
                        if (primary != null) {
                            collectPrimaryPlaylistPanelRenderers(primary, out)
                        }
                        return
                    }
                    val direct = node.optJSONObject("playlistPanelVideoRenderer")
                    if (direct != null) {
                        out.add(direct)
                        return
                    }
                    val keys = node.keys()
                    while (keys.hasNext()) {
                        val key = keys.next()
                        if (key == "counterpart" || key == "counterpartRenderer") continue
                        collectPrimaryPlaylistPanelRenderers(node.opt(key), out)
                    }
                }
                is JSONArray -> {
                    for (i in 0 until node.length()) {
                        collectPrimaryPlaylistPanelRenderers(node.opt(i), out)
                    }
                }
            }
        }

        private fun findFirstStringUnderKeys(node: Any?, targetKeys: Set<String>, fieldName: String): String? {
            when (node) {
                is JSONObject -> {
                    for (tk in targetKeys) {
                        val obj = node.optJSONObject(tk)
                        val found = obj?.optString(fieldName)?.trim()?.takeIf { it.isNotBlank() }
                        if (found != null) return found
                    }
                    val keys = node.keys()
                    while (keys.hasNext()) {
                        val key = keys.next()
                        val res = findFirstStringUnderKeys(node.opt(key), targetKeys, fieldName)
                        if (res != null) return res
                    }
                }
                is JSONArray -> {
                    for (i in 0 until node.length()) {
                        val res = findFirstStringUnderKeys(node.opt(i), targetKeys, fieldName)
                        if (res != null) return res
                    }
                }
            }
            return null
        }

        private fun findRelatedBrowseId(node: Any?): String? {
            when (node) {
                is JSONObject -> {
                    val browseId = node.optJSONObject("browseEndpoint")?.optString("browseId")?.trim().orEmpty()
                    if (browseId.startsWith("MPTRt_")) return browseId
                    val keys = node.keys()
                    while (keys.hasNext()) {
                        val key = keys.next()
                        val found = findRelatedBrowseId(node.opt(key))
                        if (found != null) return found
                    }
                }
                is JSONArray -> {
                    for (i in 0 until node.length()) {
                        val found = findRelatedBrowseId(node.opt(i))
                        if (found != null) return found
                    }
                }
            }
            return null
        }

        /**
         * Mem-parsing respons `youtubei/v1/next` (YouTube Music Radio `RDAMVM`/`RD` maupun
         * YouTube Related `compactVideoRenderer`) menjadi halaman lengkap [YtMusicRadioPage]
         * beserta `continuationToken`, `visitorData`, dan `relatedBrowseId`.
         */
        fun parseYtMusicRadioPage(
            jsonString: String,
            seedVideoId: String = "",
            limit: Int = 25,
            fallbackPlaylistId: String? = null,
        ): YtMusicRadioPage {
            if (jsonString.isBlank()) return YtMusicRadioPage(emptyList())
            val root = try {
                JSONObject(jsonString)
            } catch (_: Exception) {
                return YtMusicRadioPage(emptyList())
            }

            val visitorData = root.optJSONObject("responseContext")
                ?.optString("visitorData")
                ?.trim()
                ?.takeIf { it.isNotBlank() }
            if (visitorData != null) {
                cachedVisitorData = visitorData
            }
            val continuationToken = findFirstStringUnderKeys(
                node = root,
                targetKeys = setOf("nextRadioContinuationData", "nextContinuationData"),
                fieldName = "continuation",
            )
            val relatedBrowseId = findRelatedBrowseId(root)

            val results = mutableListOf<MusicSearchResult>()
            val seenVideoIds = mutableSetOf<String>()
            if (seedVideoId.isNotBlank()) seenVideoIds.add(seedVideoId)

            // 1. Prioritas: primary playlistPanelVideoRenderer (abaikan counterpart MV agar tidak duplikat/terpotong)
            val panelRenderers = mutableListOf<JSONObject>()
            collectPrimaryPlaylistPanelRenderers(root, panelRenderers)
            for (renderer in panelRenderers) {
                if (results.size >= limit) break
                val videoId = renderer.optString("videoId").trim()
                if (videoId.length != 11 || !seenVideoIds.add(videoId)) continue

                val rawTitle = extractRunsText(renderer.optJSONObject("title")?.optJSONArray("runs")).trim()
                if (rawTitle.isBlank()) continue

                val shortByline = extractRunsText(renderer.optJSONObject("shortBylineText")?.optJSONArray("runs")).trim()
                val longByline = extractRunsText(renderer.optJSONObject("longBylineText")?.optJSONArray("runs")).trim()
                val bylineParts = longByline.split("•").map { it.trim() }.filter { it.isNotBlank() }
                val rawArtist = shortByline.ifBlank { bylineParts.firstOrNull().orEmpty() }
                    .removeSuffix(" - Topic")
                    .trim()
                val album = bylineParts.drop(1)
                    .firstOrNull { part ->
                        parseDurationText(part) == null &&
                            !part.matches(Regex("^\\d{4}$")) &&
                            !part.contains("views", ignoreCase = true) &&
                            !part.contains("plays", ignoreCase = true)
                    }
                    .orEmpty()

                val lengthText = extractRunsText(renderer.optJSONObject("lengthText")?.optJSONArray("runs"))
                    .ifBlank { renderer.optJSONObject("lengthText")?.optString("simpleText").orEmpty() }
                val durationSec = parseDurationText(lengthText)
                if (durationSec != null && (durationSec < 40 || durationSec > 720)) continue

                val thumbs = renderer.optJSONObject("thumbnail")?.optJSONArray("thumbnails")
                val bestThumb = thumbs?.optJSONObject(thumbs.length() - 1)?.optString("url")
                    ?.takeIf { it.isNotBlank() }
                    ?: "https://i.ytimg.com/vi/$videoId/hqdefault.jpg"

                val (cleanArtist, cleanTitle) = SmartRadioEngine.cleanLabelArtistAndTitle(
                    artist = rawArtist,
                    title = stripLeadingArtistFromTitle(rawArtist, rawTitle),
                )

                results.add(
                    MusicSearchResult(
                        videoId = videoId,
                        title = cleanTitle,
                        artist = cleanArtist,
                        album = album,
                        durationSec = durationSec,
                        thumbnailUrl = bestThumb,
                        watchUrl = "https://www.youtube.com/watch?v=$videoId",
                    )
                )
            }

            if (results.size >= 4) {
                return YtMusicRadioPage(
                    tracks = results,
                    continuationToken = continuationToken,
                    playlistId = fallbackPlaylistId,
                    visitorData = visitorData,
                    relatedBrowseId = relatedBrowseId,
                )
            }

            // 2. Fallback: compactVideoRenderer (Up Next / Related Videos dari YouTube Web `next`)
            val compactRenderers = mutableListOf<JSONObject>()
            collectObjectsByKey(root, "compactVideoRenderer", compactRenderers)
            for (renderer in compactRenderers) {
                if (results.size >= limit) break
                val videoId = renderer.optString("videoId").trim()
                if (videoId.length != 11 || !seenVideoIds.add(videoId)) continue

                val rawTitle = renderer.optJSONObject("title")?.let { titleObj ->
                    titleObj.optString("simpleText").ifBlank { extractRunsText(titleObj.optJSONArray("runs")) }
                }?.trim().orEmpty()
                if (rawTitle.isBlank()) continue

                val rawArtist = extractRunsText(renderer.optJSONObject("longBylineText")?.optJSONArray("runs"))
                    .ifBlank { extractRunsText(renderer.optJSONObject("shortBylineText")?.optJSONArray("runs")) }
                    .removeSuffix(" - Topic")
                    .trim()
                val lengthText = renderer.optJSONObject("lengthText")?.let { lenObj ->
                    lenObj.optString("simpleText").ifBlank { extractRunsText(lenObj.optJSONArray("runs")) }
                }.orEmpty()
                val durationSec = parseDurationText(lengthText)
                if (durationSec != null && (durationSec < 40 || durationSec > 720)) continue

                val thumbs = renderer.optJSONObject("thumbnail")?.optJSONArray("thumbnails")
                val bestThumb = thumbs?.optJSONObject(thumbs.length() - 1)?.optString("url")
                    ?.takeIf { it.isNotBlank() }
                    ?: "https://i.ytimg.com/vi/$videoId/hqdefault.jpg"

                val (cleanArtist, cleanTitle) = SmartRadioEngine.cleanLabelArtistAndTitle(
                    artist = rawArtist,
                    title = stripLeadingArtistFromTitle(rawArtist, rawTitle),
                )

                results.add(
                    MusicSearchResult(
                        videoId = videoId,
                        title = cleanTitle,
                        artist = cleanArtist,
                        durationSec = durationSec,
                        thumbnailUrl = bestThumb,
                        watchUrl = "https://www.youtube.com/watch?v=$videoId",
                    )
                )
            }

            return YtMusicRadioPage(
                tracks = results,
                continuationToken = continuationToken,
                playlistId = fallbackPlaylistId,
                visitorData = visitorData,
                relatedBrowseId = relatedBrowseId,
            )
        }

        /**
         * Mem-parsing respons `youtubei/v1/next` menjadi daftar lagu rekomendasi berurutan.
         */
        fun parseYtMusicRadioResponse(
            jsonString: String,
            seedVideoId: String = "",
            limit: Int = 25,
        ): List<MusicSearchResult> = parseYtMusicRadioPage(
            jsonString = jsonString,
            seedVideoId = seedVideoId,
            limit = limit,
        ).tracks

        /**
         * Mem-parsing respons `youtubei/v1/browse` dari tab **Related** (`MPTRt_...`) YouTube Music
         * ("You might also like") menjadi kandidat lagu tambahan.
         */
        fun parseYtMusicRelatedBrowseResponse(
            jsonString: String,
            limit: Int = 15,
        ): List<MusicSearchResult> {
            if (jsonString.isBlank()) return emptyList()
            val root = try {
                JSONObject(jsonString)
            } catch (_: Exception) {
                return emptyList()
            }
            val renderers = mutableListOf<JSONObject>()
            collectRenderers(root, renderers)

            val results = mutableListOf<MusicSearchResult>()
            val seenIds = mutableSetOf<String>()
            for (renderer in renderers) {
                if (results.size >= limit) break
                val videoId = renderer.optJSONObject("playlistItemData")?.optString("videoId")?.trim()
                    ?.takeIf { it.length == 11 }
                    ?: findFirstStringUnderKeys(renderer, setOf("watchEndpoint"), "videoId")
                        ?.takeIf { it.length == 11 }
                    ?: continue
                if (!seenIds.add(videoId)) continue

                val flexCols = renderer.optJSONArray("flexColumns") ?: continue
                val colTexts = mutableListOf<String>()
                var extractedArtistLinks: List<MusicArtistLink> = emptyList()
                var extractedAlbumBrowseId: String? = null
                for (i in 0 until flexCols.length()) {
                    val runs = flexCols.optJSONObject(i)
                        ?.optJSONObject("musicResponsiveListItemFlexColumnRenderer")
                        ?.optJSONObject("text")
                        ?.optJSONArray("runs")
                    colTexts.add(extractRunsText(runs))
                    if (i == 1 && runs != null) {
                        if (extractedArtistLinks.isEmpty()) {
                            extractedArtistLinks = extractArtistLinksFromRuns(runs)
                        }
                        if (extractedAlbumBrowseId == null) {
                            extractedAlbumBrowseId = extractAlbumBrowseIdFromRuns(runs)
                        }
                    }
                }
                val artistBrowseId = extractedArtistLinks.firstOrNull()?.browseId
                val rawTitle = colTexts.getOrNull(0)?.trim().orEmpty()
                if (rawTitle.isBlank()) continue
                val metaText = colTexts.getOrNull(1)?.trim().orEmpty()
                val rawParts = metaText.split("•").map { it.trim() }.filter { it.isNotBlank() }
                val firstLower = rawParts.firstOrNull()?.lowercase().orEmpty()
                if (firstLower in setOf("album", "playlist", "artist", "podcast")) continue
                val metaParts = if (firstLower in TYPE_PREFIX_LABELS) rawParts.drop(1) else rawParts
                val rawArtist = metaParts.getOrNull(0)?.takeIf { parseDurationText(it) == null }.orEmpty()
                val durationSec = parseDurationText(metaText)
                if (durationSec != null && (durationSec < 40 || durationSec > 720)) continue
                val album = metaParts.drop(1).firstOrNull { parseDurationText(it) == null }.orEmpty()

                val thumbs = renderer.optJSONObject("thumbnail")
                    ?.optJSONObject("musicThumbnailRenderer")
                    ?.optJSONObject("thumbnail")
                    ?.optJSONArray("thumbnails")
                val bestThumb = thumbs?.optJSONObject(thumbs.length() - 1)?.optString("url")
                    ?.takeIf { it.isNotBlank() }
                    ?: "https://i.ytimg.com/vi/$videoId/hqdefault.jpg"

                val (cleanArtist, cleanTitle) = SmartRadioEngine.cleanLabelArtistAndTitle(
                    artist = rawArtist,
                    title = stripLeadingArtistFromTitle(rawArtist, rawTitle),
                )
                results.add(
                    MusicSearchResult(
                        videoId = videoId,
                        title = cleanTitle,
                        artist = cleanArtist,
                        album = album,
                        durationSec = durationSec,
                        thumbnailUrl = bestThumb,
                        watchUrl = "https://www.youtube.com/watch?v=$videoId",
                    )
                )
            }
            return results
        }

        private fun extractBestThumbnail(obj: JSONObject?): String? {
            if (obj == null) return null
            val direct = obj.optJSONArray("thumbnails")
            val arr = direct
                ?: obj.optJSONObject("musicThumbnailRenderer")?.optJSONObject("thumbnail")?.optJSONArray("thumbnails")
                ?: obj.optJSONObject("croppedSquareThumbnailRenderer")?.optJSONObject("thumbnail")?.optJSONArray("thumbnails")
                ?: obj.optJSONObject("thumbnail")?.optJSONArray("thumbnails")
                ?: return null
            if (arr.length() == 0) return null
            return arr.optJSONObject(arr.length() - 1)?.optString("url")?.takeIf { it.isNotBlank() }
        }

        private fun extractBrowseInfo(endpointContainer: JSONObject?): Pair<String, String>? {
            if (endpointContainer == null) return null
            val browseEndpoint = endpointContainer.optJSONObject("navigationEndpoint")?.optJSONObject("browseEndpoint")
                ?: endpointContainer.optJSONObject("browseEndpoint")
                ?: return null
            val browseId = browseEndpoint.optString("browseId").trim()
            if (browseId.isBlank()) return null
            val pageType = browseEndpoint
                .optJSONObject("browseEndpointContextSupportedConfigs")
                ?.optJSONObject("browseEndpointContextMusicConfig")
                ?.optString("pageType")
                ?.trim()
                .orEmpty()
            return browseId to pageType
        }

        private fun extractFlexColumnTexts(renderer: JSONObject): List<String> {
            val flexCols = renderer.optJSONArray("flexColumns") ?: return emptyList()
            val out = mutableListOf<String>()
            for (i in 0 until flexCols.length()) {
                val runs = flexCols.optJSONObject(i)
                    ?.optJSONObject("musicResponsiveListItemFlexColumnRenderer")
                    ?.optJSONObject("text")
                    ?.optJSONArray("runs")
                out.add(extractRunsText(runs).trim())
            }
            return out
        }

        private fun extractFixedColumnDuration(renderer: JSONObject): Int? {
            val fixedCols = renderer.optJSONArray("fixedColumns") ?: return null
            for (i in 0 until fixedCols.length()) {
                val runs = fixedCols.optJSONObject(i)
                    ?.optJSONObject("musicResponsiveListItemFixedColumnRenderer")
                    ?.optJSONObject("text")
                    ?.optJSONArray("runs")
                val dur = parseDurationText(extractRunsText(runs))
                if (dur != null) return dur
            }
            return null
        }

        private fun extractAlbumBrowseIdFromRuns(runs: JSONArray?): String? {
            if (runs == null) return null
            for (i in 0 until runs.length()) {
                val run = runs.optJSONObject(i) ?: continue
                val bInfo = extractBrowseInfo(run) ?: continue
                if (isAlbumBrowse(bInfo.first, bInfo.second)) return bInfo.first
            }
            return null
        }

        private fun extractAlbumBrowseIdFromFlexColumns(renderer: JSONObject): String? {
            val flexCols = renderer.optJSONArray("flexColumns") ?: return null
            for (i in 1 until flexCols.length()) {
                val runs = flexCols.optJSONObject(i)
                    ?.optJSONObject("musicResponsiveListItemFlexColumnRenderer")
                    ?.optJSONObject("text")
                    ?.optJSONArray("runs")
                val found = extractAlbumBrowseIdFromRuns(runs)
                if (found != null) return found
            }
            return null
        }

        private fun extractArtistLinksFromRuns(runs: JSONArray?): List<MusicArtistLink> {
            if (runs == null) return emptyList()
            val out = mutableListOf<MusicArtistLink>()
            val seen = mutableSetOf<String>()
            for (i in 0 until runs.length()) {
                val run = runs.optJSONObject(i) ?: continue
                val bInfo = extractBrowseInfo(run) ?: continue
                if (!isArtistBrowse(bInfo.first, bInfo.second)) continue
                val name = run.optString("text").trim()
                if (name.isBlank()) continue
                if (seen.add(bInfo.first)) {
                    out.add(MusicArtistLink(name = name, browseId = bInfo.first))
                }
            }
            return out
        }

        private fun extractArtistLinksFromFlexColumns(renderer: JSONObject): List<MusicArtistLink> {
            val flexCols = renderer.optJSONArray("flexColumns") ?: return emptyList()
            val out = mutableListOf<MusicArtistLink>()
            val seen = mutableSetOf<String>()
            for (i in 1 until flexCols.length()) {
                val runs = flexCols.optJSONObject(i)
                    ?.optJSONObject("musicResponsiveListItemFlexColumnRenderer")
                    ?.optJSONObject("text")
                    ?.optJSONArray("runs")
                for (link in extractArtistLinksFromRuns(runs)) {
                    val key = link.browseId ?: link.name.lowercase()
                    if (seen.add(key)) out.add(link)
                }
            }
            return out
        }

        /**
         * Memilih 1 (atau maksimal 2 jika keduanya cocok dengan query / kolaborator lagu #1)
         * kartu Artis untuk ditampilkan menyatu (inline) di hasil pencarian `YT Music (Studio)`.
         */
        fun selectInlineArtistsForSongQuery(
            query: String,
            songs: List<MusicSearchResult>,
            artists: List<MusicArtistResult>,
            maxCount: Int = 2,
        ): Pair<List<MusicArtistResult>, Boolean>? {
            if (artists.isEmpty()) return null
            val queryCompact = normalizeCompact(query)
            if (queryCompact.length < 2) return null
            val topSong = songs.firstOrNull()
            val topSongArtistLinks = topSong?.resolvedArtistLinks().orEmpty()
            val topSongBrowseIds = topSongArtistLinks.mapNotNull { it.browseId }.toSet()
            val topSongArtistKeys = topSongArtistLinks.map { SmartRadioEngine.primaryArtistKey(it.name) }
                .filter { it.length >= 3 }
                .toSet()

            val matched = artists.filter { art ->
                val artKey = SmartRadioEngine.primaryArtistKey(art.name)
                (art.browseId in topSongBrowseIds) ||
                    (artKey.length >= 3 && (queryCompact.contains(artKey) || artKey.contains(queryCompact))) ||
                    (artKey.length >= 3 && artKey in topSongArtistKeys)
            }.distinctBy { it.browseId }.take(maxCount)

            if (matched.isEmpty()) return null

            val firstKey = SmartRadioEngine.primaryArtistKey(matched.first().name)
            val placeAtTop = matched.size == 1 && firstKey.isNotBlank() &&
                (queryCompact == firstKey || (queryCompact.length >= 4 && firstKey.contains(queryCompact) && queryCompact.length >= firstKey.length * 0.7))
            return matched to placeAtTop
        }

        /**
         * Memilih 1 kartu Artis utama untuk ditampilkan menyatu (inline) di hasil pencarian lagu.
         */
        fun selectInlineArtistForSongQuery(
            query: String,
            songs: List<MusicSearchResult>,
            artists: List<MusicArtistResult>,
        ): Pair<MusicArtistResult, Boolean>? {
            val res = selectInlineArtistsForSongQuery(query, songs, artists, maxCount = 1) ?: return null
            return res.first.first() to res.second
        }

        private fun isArtistBrowse(browseId: String, pageType: String): Boolean {
            return pageType == "MUSIC_PAGE_TYPE_ARTIST" ||
                browseId.startsWith("UC") ||
                browseId.startsWith("MPLAUC")
        }

        private fun isAlbumBrowse(browseId: String, pageType: String): Boolean {
            return pageType == "MUSIC_PAGE_TYPE_ALBUM" ||
                browseId.startsWith("MPREb_")
        }

        /**
         * Mem-parsing respons pencarian Artis dari YouTube Music (`musicCardShelfRenderer` & `musicResponsiveListItemRenderer`).
         */
        fun parseYtMusicArtistSearchResponse(
            jsonString: String,
            limit: Int = 15,
        ): List<MusicArtistResult> {
            if (jsonString.isBlank()) return emptyList()
            val root = try {
                JSONObject(jsonString)
            } catch (_: Exception) {
                return emptyList()
            }

            val results = mutableListOf<MusicArtistResult>()
            val seenIds = mutableSetOf<String>()

            // 1. Cek Top Result card (`musicCardShelfRenderer`) bila ada
            val cardShelves = mutableListOf<JSONObject>()
            collectObjectsByKey(root, "musicCardShelfRenderer", cardShelves)
            for (card in cardShelves) {
                if (results.size >= limit) break
                val titleObj = card.optJSONObject("title")
                val firstRun = titleObj?.optJSONArray("runs")?.optJSONObject(0)
                val browseInfo = extractBrowseInfo(firstRun) ?: extractBrowseInfo(card)
                if (browseInfo != null && isArtistBrowse(browseInfo.first, browseInfo.second)) {
                    val name = extractRunsText(titleObj?.optJSONArray("runs")).trim()
                    if (name.isNotBlank() && seenIds.add(browseInfo.first)) {
                        val rawSub = extractRunsText(card.optJSONObject("subtitle")?.optJSONArray("runs")).trim()
                        val cleanSub = rawSub.split("•").map { it.trim() }
                            .filter { it.isNotBlank() && it.lowercase() !in setOf("artist", "artis") }
                            .joinToString(" • ")
                        results.add(
                            MusicArtistResult(
                                browseId = browseInfo.first,
                                name = name,
                                subtitle = cleanSub,
                                thumbnailUrl = extractBestThumbnail(card.optJSONObject("thumbnail")),
                            )
                        )
                    }
                }
            }

            // 2. Baris hasil artis standar (`musicResponsiveListItemRenderer`)
            val renderers = mutableListOf<JSONObject>()
            collectRenderers(root, renderers)
            for (renderer in renderers) {
                if (results.size >= limit) break
                val browseInfo = extractBrowseInfo(renderer) ?: continue
                if (!isArtistBrowse(browseInfo.first, browseInfo.second)) continue
                if (!seenIds.add(browseInfo.first)) continue

                val colTexts = extractFlexColumnTexts(renderer)
                val name = colTexts.getOrNull(0)?.trim().orEmpty()
                if (name.isBlank()) continue
                val rawSub = colTexts.getOrNull(1)?.trim().orEmpty()
                val cleanSub = rawSub.split("•").map { it.trim() }
                    .filter { it.isNotBlank() && it.lowercase() !in setOf("artist", "artis") }
                    .joinToString(" • ")

                results.add(
                    MusicArtistResult(
                        browseId = browseInfo.first,
                        name = name,
                        subtitle = cleanSub,
                        thumbnailUrl = extractBestThumbnail(renderer.optJSONObject("thumbnail")),
                    )
                )
            }
            return results
        }

        /**
         * Mem-parsing halaman profil Artis dari `music.youtube.com/youtubei/v1/browse` (`browseId = UC...`)
         * menjadi [MusicArtistProfile] (Header, Top Songs, Albums/Singles, Related Artists).
         */
        fun parseYtMusicArtistProfileResponse(
            jsonString: String,
            browseId: String,
            fallbackName: String = "",
            fallbackThumb: String? = null,
        ): MusicArtistProfile {
            if (jsonString.isBlank()) {
                return MusicArtistProfile(browseId = browseId, name = fallbackName, thumbnailUrl = fallbackThumb)
            }
            val root = try {
                JSONObject(jsonString)
            } catch (_: Exception) {
                return MusicArtistProfile(browseId = browseId, name = fallbackName, thumbnailUrl = fallbackThumb)
            }

            val headerObj = root.optJSONObject("header")
            val immersive = headerObj?.optJSONObject("musicImmersiveHeaderRenderer")
            val visual = headerObj?.optJSONObject("musicVisualHeaderRenderer")
            val simple = headerObj?.optJSONObject("musicHeaderRenderer")
            val activeHeader = immersive ?: visual ?: simple

            val artistName = extractRunsText(activeHeader?.optJSONObject("title")?.optJSONArray("runs"))
                .trim()
                .ifBlank { fallbackName }
            val description = extractRunsText(activeHeader?.optJSONObject("description")?.optJSONArray("runs")).trim()
            val subCountText = activeHeader
                ?.optJSONObject("subscriptionButton")
                ?.optJSONObject("subscribeButtonRenderer")
                ?.let { subBtn ->
                    extractRunsText(subBtn.optJSONObject("longSubscriberCountText")?.optJSONArray("runs"))
                        .ifBlank { extractRunsText(subBtn.optJSONObject("shortSubscriberCountText")?.optJSONArray("runs")) }
                        .ifBlank { extractRunsText(subBtn.optJSONObject("subscriberCountText")?.optJSONArray("runs")) }
                }
                ?.trim()
                .orEmpty()
            val monthlyListeners = extractRunsText(activeHeader?.optJSONObject("monthlyListenerCount")?.optJSONArray("runs")).trim()
            val headerSubtitle = monthlyListeners.ifBlank { subCountText }
            val headerThumb = extractBestThumbnail(activeHeader?.optJSONObject("thumbnail"))
                ?: extractBestThumbnail(activeHeader?.optJSONObject("foregroundThumbnail"))
                ?: fallbackThumb

            val radioWatch = activeHeader
                ?.optJSONObject("startRadioButton")
                ?.optJSONObject("buttonRenderer")
                ?.optJSONObject("navigationEndpoint")
                ?.optJSONObject("watchEndpoint")
                ?: activeHeader
                    ?.optJSONObject("playButton")
                    ?.optJSONObject("buttonRenderer")
                    ?.optJSONObject("navigationEndpoint")
                    ?.optJSONObject("watchEndpoint")
            val radioVideoId = radioWatch?.optString("videoId")?.trim()?.takeIf { it.length == 11 }
            val radioPlaylistId = radioWatch?.optString("playlistId")?.trim()?.takeIf { it.isNotBlank() }

            // 1. Top Songs (`musicShelfRenderer`)
            val topSongs = mutableListOf<MusicSearchResult>()
            val seenSongIds = mutableSetOf<String>()
            var topSongsBrowseId: String? = null
            val musicShelves = mutableListOf<JSONObject>()
            collectObjectsByKey(root, "musicShelfRenderer", musicShelves)
            for (shelf in musicShelves) {
                if (topSongsBrowseId == null) {
                    val bottomBrowse = extractBrowseInfo(shelf.optJSONObject("bottomEndpoint"))
                        ?: extractBrowseInfo(shelf.optJSONObject("title")?.optJSONArray("runs")?.optJSONObject(0))
                    if (bottomBrowse != null && bottomBrowse.first.startsWith("VL")) {
                        topSongsBrowseId = bottomBrowse.first
                    }
                }
                val items = shelf.optJSONArray("contents") ?: continue
                for (i in 0 until items.length()) {
                    val renderer = items.optJSONObject(i)?.optJSONObject("musicResponsiveListItemRenderer") ?: continue
                    val videoId = renderer.optJSONObject("playlistItemData")?.optString("videoId")?.trim()
                        ?.takeIf { it.length == 11 }
                        ?: findFirstStringUnderKeys(renderer, setOf("watchEndpoint"), "videoId")
                            ?.takeIf { it.length == 11 }
                        ?: continue
                    if (!seenSongIds.add(videoId)) continue

                    val cols = extractFlexColumnTexts(renderer)
                    val rawTitle = cols.getOrNull(0).orEmpty().trim()
                    if (rawTitle.isBlank()) continue
                    val col1 = cols.getOrNull(1).orEmpty()
                    val col2 = cols.getOrNull(2).orEmpty()
                    val col3 = cols.getOrNull(3).orEmpty()
                    val rawArtist = col1.split("•").firstOrNull()?.trim()
                        ?.takeIf { it.isNotBlank() && !it.contains("plays", ignoreCase = true) && !it.contains("views", ignoreCase = true) && parseDurationText(it) == null }
                        ?: artistName
                    val album = listOf(col3, col2, col1.substringAfter("•", ""))
                        .map { it.trim() }
                        .firstOrNull { part ->
                            part.isNotBlank() &&
                                parseDurationText(part) == null &&
                                !part.contains("plays", ignoreCase = true) &&
                                !part.contains("views", ignoreCase = true) &&
                                !part.equals(rawArtist, ignoreCase = true)
                        }
                        .orEmpty()
                    val durationSec = extractFixedColumnDuration(renderer)
                        ?: parseDurationText("$col1 $col2 $col3")
                    val thumb = extractBestThumbnail(renderer.optJSONObject("thumbnail"))
                        ?: "https://i.ytimg.com/vi/$videoId/hqdefault.jpg"
                    val (cleanArtist, cleanTitle) = SmartRadioEngine.cleanLabelArtistAndTitle(
                        artist = rawArtist.ifBlank { artistName },
                        title = stripLeadingArtistFromTitle(rawArtist.ifBlank { artistName }, rawTitle),
                    )
                    val trackArtistLinks = extractArtistLinksFromFlexColumns(renderer)
                    val trackAlbumBrowseId = extractAlbumBrowseIdFromFlexColumns(renderer)
                    topSongs.add(
                        MusicSearchResult(
                            videoId = videoId,
                            title = cleanTitle,
                            artist = cleanArtist.ifBlank { artistName },
                            album = album,
                            durationSec = durationSec,
                            thumbnailUrl = thumb,
                            watchUrl = "https://www.youtube.com/watch?v=$videoId",
                            artistBrowseId = trackArtistLinks.firstOrNull()?.browseId ?: browseId,
                            artistLinks = trackArtistLinks,
                            albumBrowseId = trackAlbumBrowseId,
                        )
                    )
                }
            }

            // 2. Albums / Singles & Related Artists (`musicCarouselShelfRenderer` -> `musicTwoRowItemRenderer`)
            val albums = mutableListOf<MusicAlbumResult>()
            val seenAlbumIds = mutableSetOf<String>()
            val relatedArtists = mutableListOf<MusicArtistResult>()
            val seenRelatedIds = mutableSetOf(browseId)

            val twoRowItems = mutableListOf<JSONObject>()
            collectObjectsByKey(root, "musicTwoRowItemRenderer", twoRowItems)
            for (item in twoRowItems) {
                val browseInfo = extractBrowseInfo(item) ?: continue
                val itemTitle = extractRunsText(item.optJSONObject("title")?.optJSONArray("runs")).trim()
                if (itemTitle.isBlank()) continue
                val rawSub = extractRunsText(item.optJSONObject("subtitle")?.optJSONArray("runs")).trim()
                val thumb = extractBestThumbnail(item.optJSONObject("thumbnailRenderer"))
                    ?: extractBestThumbnail(item.optJSONObject("thumbnail"))

                when {
                    isAlbumBrowse(browseInfo.first, browseInfo.second) -> {
                        if (seenAlbumIds.add(browseInfo.first)) {
                            val subParts = rawSub.split("•").map { it.trim() }.filter { it.isNotBlank() }
                            val year = subParts.firstOrNull { it.matches(Regex("^\\d{4}$")) }
                                ?: subParts.lastOrNull().orEmpty()
                            albums.add(
                                MusicAlbumResult(
                                    browseId = browseInfo.first,
                                    title = itemTitle,
                                    artist = artistName,
                                    year = year,
                                    thumbnailUrl = thumb,
                                )
                            )
                        }
                    }
                    isArtistBrowse(browseInfo.first, browseInfo.second) -> {
                        if (seenRelatedIds.add(browseInfo.first)) {
                            relatedArtists.add(
                                MusicArtistResult(
                                    browseId = browseInfo.first,
                                    name = itemTitle,
                                    subtitle = rawSub,
                                    thumbnailUrl = thumb,
                                )
                            )
                        }
                    }
                }
            }

            return MusicArtistProfile(
                browseId = browseId,
                name = artistName,
                subtitle = headerSubtitle,
                description = description,
                thumbnailUrl = headerThumb,
                radioVideoId = radioVideoId,
                radioPlaylistId = radioPlaylistId,
                topSongsBrowseId = topSongsBrowseId,
                topSongs = topSongs,
                albums = albums,
                relatedArtists = relatedArtists,
            )
        }

        /**
         * Mem-parsing hasil pencarian Album di YouTube Music untuk fallback "Go to Album".
         */
        fun parseYtMusicAlbumSearchResponse(
            jsonString: String,
            limit: Int = 5,
        ): List<MusicAlbumResult> {
            if (jsonString.isBlank()) return emptyList()
            val root = try {
                JSONObject(jsonString)
            } catch (_: Exception) {
                return emptyList()
            }
            val renderers = mutableListOf<JSONObject>()
            collectRenderers(root, renderers)
            val out = mutableListOf<MusicAlbumResult>()
            val seen = mutableSetOf<String>()
            for (renderer in renderers) {
                if (out.size >= limit) break
                val bInfo = extractBrowseInfo(renderer) ?: continue
                if (!isAlbumBrowse(bInfo.first, bInfo.second) || !seen.add(bInfo.first)) continue
                val cols = extractFlexColumnTexts(renderer)
                val title = cols.getOrNull(0)?.trim().orEmpty()
                if (title.isBlank()) continue
                val subParts = cols.getOrNull(1).orEmpty().split("•").map { it.trim() }.filter { it.isNotBlank() }
                val year = subParts.firstOrNull { it.matches(Regex("^\\d{4}$")) }.orEmpty()
                val artist = subParts.firstOrNull { p ->
                    p.lowercase() !in TYPE_PREFIX_LABELS && !p.matches(Regex("^\\d{4}$"))
                }.orEmpty()
                out.add(
                    MusicAlbumResult(
                        browseId = bInfo.first,
                        title = title,
                        artist = artist,
                        year = year,
                        thumbnailUrl = extractBestThumbnail(renderer.optJSONObject("thumbnail")),
                    )
                )
            }
            return out
        }

        /**
         * Mem-parsing halaman detail Album/Single dari `music.youtube.com/youtubei/v1/browse` (`browseId = MPREb_...`)
         * menjadi [MusicAlbumDetail] berisi seluruh track dalam album tersebut.
         */
        fun parseYtMusicAlbumResponse(
            jsonString: String,
            browseId: String,
            fallbackTitle: String = "",
            fallbackArtist: String = "",
            fallbackThumb: String? = null,
        ): MusicAlbumDetail {
            if (jsonString.isBlank()) {
                return MusicAlbumDetail(
                    browseId = browseId,
                    title = fallbackTitle,
                    artist = fallbackArtist,
                    thumbnailUrl = fallbackThumb,
                )
            }
            val root = try {
                JSONObject(jsonString)
            } catch (_: Exception) {
                return MusicAlbumDetail(
                    browseId = browseId,
                    title = fallbackTitle,
                    artist = fallbackArtist,
                    thumbnailUrl = fallbackThumb,
                )
            }

            val respHeaders = mutableListOf<JSONObject>()
            collectObjectsByKey(root, "musicResponsiveHeaderRenderer", respHeaders)
            val detailHeaders = mutableListOf<JSONObject>()
            collectObjectsByKey(root, "musicDetailHeaderRenderer", detailHeaders)
            val activeHeader = respHeaders.firstOrNull() ?: detailHeaders.firstOrNull()

            val albumTitle = extractRunsText(activeHeader?.optJSONObject("title")?.optJSONArray("runs"))
                .trim()
                .ifBlank { fallbackTitle }
            val subText = extractRunsText(activeHeader?.optJSONObject("subtitle")?.optJSONArray("runs")).trim()
            val straplineArtist = extractRunsText(activeHeader?.optJSONObject("straplineTextOne")?.optJSONArray("runs")).trim()
            val subParts = subText.split("•").map { it.trim() }.filter { it.isNotBlank() }
            val year = subParts.firstOrNull { it.matches(Regex("^\\d{4}$")) }.orEmpty()
            val albumArtist = straplineArtist
                .ifBlank {
                    subParts.firstOrNull { part ->
                        part.lowercase() !in TYPE_PREFIX_LABELS && !part.matches(Regex("^\\d{4}$"))
                    }.orEmpty()
                }
                .ifBlank { fallbackArtist }
            val albumThumb = extractBestThumbnail(activeHeader?.optJSONObject("thumbnail")) ?: fallbackThumb

            val renderers = mutableListOf<JSONObject>()
            collectRenderers(root, renderers)
            val tracks = mutableListOf<MusicSearchResult>()
            val seenIds = mutableSetOf<String>()

            for (renderer in renderers) {
                val videoId = renderer.optJSONObject("playlistItemData")?.optString("videoId")?.trim()
                    ?.takeIf { it.length == 11 }
                    ?: findFirstStringUnderKeys(renderer, setOf("watchEndpoint"), "videoId")
                        ?.takeIf { it.length == 11 }
                    ?: continue
                if (!seenIds.add(videoId)) continue

                val cols = extractFlexColumnTexts(renderer)
                val rawTitle = cols.getOrNull(0).orEmpty().trim()
                if (rawTitle.isBlank()) continue
                val col1 = cols.getOrNull(1).orEmpty()
                val colArtist = col1.split("•").firstOrNull()?.trim()
                    ?.takeIf {
                        it.isNotBlank() &&
                            parseDurationText(it) == null &&
                            !it.contains("plays", ignoreCase = true) &&
                            !it.contains("views", ignoreCase = true)
                    }
                    .orEmpty()
                val effectiveArtist = colArtist.ifBlank { albumArtist }
                val durationSec = extractFixedColumnDuration(renderer) ?: parseDurationText(cols.joinToString(" "))
                val thumb = extractBestThumbnail(renderer.optJSONObject("thumbnail"))
                    ?: albumThumb
                    ?: "https://i.ytimg.com/vi/$videoId/hqdefault.jpg"
                val (cleanArtist, cleanTitle) = SmartRadioEngine.cleanLabelArtistAndTitle(
                    artist = effectiveArtist,
                    title = stripLeadingArtistFromTitle(effectiveArtist, rawTitle),
                )
                val trackArtistLinks = extractArtistLinksFromFlexColumns(renderer)
                tracks.add(
                    MusicSearchResult(
                        videoId = videoId,
                        title = cleanTitle,
                        artist = cleanArtist.ifBlank { albumArtist },
                        album = albumTitle,
                        durationSec = durationSec,
                        thumbnailUrl = thumb,
                        watchUrl = "https://www.youtube.com/watch?v=$videoId",
                        artistBrowseId = trackArtistLinks.firstOrNull()?.browseId,
                        artistLinks = trackArtistLinks,
                    )
                )
            }

            return MusicAlbumDetail(
                browseId = browseId,
                title = albumTitle,
                artist = albumArtist,
                year = year,
                thumbnailUrl = albumThumb,
                tracks = tracks,
            )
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
        if (ytmResults.size >= 2) {
            return@withContext ytmResults
        }

        // Jika hasil utama terlalu sedikit (misal banyak versi live tersaring), coba query studio eksplisit
        val lowerQ = cleanQuery.lowercase()
        val studioExtra = if (!lowerQ.contains("audio") && !lowerQ.contains("live") && !lowerQ.contains("concert")) {
            try {
                searchViaYtMusic("$cleanQuery official audio", limit)
            } catch (_: Exception) {
                emptyList()
            }
        } else {
            emptyList()
        }
        val mergedYtm = (ytmResults + studioExtra).distinctBy { it.videoId }.take(limit)
        if (mergedYtm.isNotEmpty()) {
            return@withContext mergedYtm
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
                        val (cleanAuthor, cleanTitle) = SmartRadioEngine.cleanLabelArtistAndTitle(
                            artist = author,
                            title = stripLeadingArtistFromTitle(author, title),
                        )
                        return@withContext MusicSearchResult(
                            videoId = videoId,
                            title = cleanTitle,
                            artist = cleanAuthor,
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
        val candidates = searchSongs(query, limit = 12)
        if (candidates.isEmpty()) return@withContext null

        val targetArtistKey = SmartRadioEngine.primaryArtistKey(artist)
        val cleanTargetTitle = normalizeCompact(title)
        val targetTitleTokens = normalizeTokens(title)
        val scoredBest = candidates.map { item ->
            var score = 0
            val combined = "${item.title} ${item.artist} ${item.album}"
            if (SmartRadioEngine.isLiveShowOrEvent(combined, query)) {
                score -= 220
            } else if (SmartRadioEngine.isJunkVersion(combined, query)) {
                score -= 100
            }
            val itemArtistKey = SmartRadioEngine.primaryArtistKey(item.artist)
            if (targetArtistKey.isNotBlank()) {
                when {
                    itemArtistKey.contains(targetArtistKey) || targetArtistKey.contains(itemArtistKey) -> score += 60
                    item.album.lowercase().replace(Regex("[^a-z0-9]"), "").contains(targetArtistKey) -> score += 15
                    normalizeCompact(item.title).contains(targetArtistKey) -> score += 25
                }
            }
            val cleanItemTitle = normalizeCompact(stripLeadingArtistFromTitle(item.artist, item.title))
            if (cleanTargetTitle.isNotBlank()) {
                score += when {
                    cleanItemTitle == cleanTargetTitle -> 140
                    cleanItemTitle.contains(cleanTargetTitle) || cleanTargetTitle.contains(cleanItemTitle) -> 90
                    targetTitleTokens.isNotEmpty() -> {
                        val matched = countMatchingTokens(targetTitleTokens, normalizeTokens(item.title), cleanItemTitle)
                        val ratio = matched.toFloat() / targetTitleTokens.size.toFloat()
                        when {
                            ratio >= 0.70f -> 65
                            ratio >= 0.50f -> 20
                            else -> -260
                        }
                    }
                    else -> 0
                }
            }
            if (item.album.isNotBlank() && !SmartRadioEngine.isLiveShowOrEvent(item.album, query)) {
                score += 12
            }
            if (expectedDurationSec != null && item.durationSec != null) {
                val diff = abs(expectedDurationSec - item.durationSec)
                score += if (diff <= durationToleranceSec) {
                    40 - diff
                } else {
                    -30
                }
            }
            item to score
        }.maxByOrNull { it.second }

        scoredBest?.takeIf { it.second > -80 }?.first
    }

    private fun applyYouTubeHeaders(
        builder: Request.Builder,
        origin: String,
        visitorData: String?,
    ): Request.Builder {
        builder
            .header("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36")
            .header("Origin", origin)
            .header("Referer", "$origin/")
            .header("Content-Type", "application/json")
        val effVisitor = visitorData?.takeIf { it.isNotBlank() } ?: cachedVisitorData
        if (!effVisitor.isNullOrBlank()) {
            builder.header("X-Goog-Visitor-Id", effVisitor)
        }
        val cookie = youtubeCookieProvider()?.takeIf { it.isNotBlank() }
        if (!cookie.isNullOrBlank()) {
            val authHeader = buildSapisidHashAuthHeader(cookie, origin)
            if (authHeader != null) {
                builder
                    .header("Cookie", cookie)
                    .header("Authorization", authHeader)
                    .header("X-Origin", origin)
                    .header("X-Goog-AuthUser", "0")
            }
        }
        return builder
    }

    /**
     * Mengambil halaman penuh rekomendasi Up Next / Automix Radio asli dari YouTube Music
     * (`RDAMVM<videoId>`) lengkap dengan `continuationToken`, `visitorData`, `relatedBrowseId`,
     * dukungan mood tuner, serta autentikasi opsional cookie YouTube (`SAPISIDHASH`).
     */
    suspend fun fetchYouTubeMusicRadioPage(
        videoId: String,
        limit: Int = 25,
        mood: RadioMood = RadioMood.NORMAL,
        continuationToken: String? = null,
        playlistId: String? = null,
        visitorData: String? = null,
    ): YtMusicRadioPage = withContext(Dispatchers.IO) {
        val cleanId = videoId.trim()
        val hasContinuation = !continuationToken.isNullOrBlank()
        if (!hasContinuation && cleanId.length != 11) return@withContext YtMusicRadioPage(emptyList())

        val locale = Locale.getDefault()
        val regionCode = locale.country.takeIf { it.length == 2 }?.uppercase(Locale.ROOT) ?: "US"
        val languageCode = locale.language.takeIf { it.length == 2 }?.lowercase(Locale.ROOT) ?: "en"
        val effectiveVisitor = visitorData?.takeIf { it.isNotBlank() } ?: cachedVisitorData

        fun executeNextRequest(
            endpointUrl: String,
            origin: String,
            clientName: String,
            clientVersion: String,
            reqPlaylistId: String?,
            reqContinuation: String? = null,
        ): YtMusicRadioPage {
            return try {
                val payload = JSONObject().apply {
                    put(
                        "context",
                        JSONObject().apply {
                            put(
                                "client",
                                JSONObject().apply {
                                    put("clientName", clientName)
                                    put("clientVersion", clientVersion)
                                    put("hl", languageCode)
                                    put("gl", regionCode)
                                    if (!effectiveVisitor.isNullOrBlank()) {
                                        put("visitorData", effectiveVisitor)
                                    }
                                }
                            )
                        }
                    )
                    if (!reqContinuation.isNullOrBlank()) {
                        put("continuation", reqContinuation)
                    } else {
                        put("videoId", cleanId)
                    }
                    if (!reqPlaylistId.isNullOrBlank()) {
                        put("playlistId", reqPlaylistId)
                    }
                    put("isAudioOnly", clientName == "WEB_REMIX")
                    put("enablePersistentPlaylistPanel", true)
                    put("tunerSettingValue", mood.tunerSettingValue)
                    if (clientName == "WEB_REMIX" && reqContinuation.isNullOrBlank()) {
                        put("params", "wAEB")
                    }
                }
                val body = payload.toString().toRequestBody("application/json; charset=utf-8".toMediaType())
                val request = applyYouTubeHeaders(
                    builder = Request.Builder().url(endpointUrl).post(body),
                    origin = origin,
                    visitorData = effectiveVisitor,
                ).build()
                client.newCall(request).execute().use { resp ->
                    if (!resp.isSuccessful) return YtMusicRadioPage(emptyList())
                    val bodyStr = resp.body?.string().orEmpty()
                    parseYtMusicRadioPage(
                        jsonString = bodyStr,
                        seedVideoId = cleanId,
                        limit = limit,
                        fallbackPlaylistId = reqPlaylistId,
                    )
                }
            } catch (_: Exception) {
                YtMusicRadioPage(emptyList())
            }
        }

        // 0. Jika punya continuation token dari sesi aktif, lanjutkan sesi RDAMVM yang sama agar tidak drift
        if (hasContinuation) {
            val contPage = executeNextRequest(
                endpointUrl = YTM_NEXT_URL,
                origin = "https://music.youtube.com",
                clientName = "WEB_REMIX",
                clientVersion = YTM_CLIENT_VERSION,
                reqPlaylistId = playlistId ?: cleanId.takeIf { it.length == 11 }?.let { "RDAMVM$it" },
                reqContinuation = continuationToken,
            )
            if (contPage.tracks.size >= 3 || cleanId.length != 11) {
                return@withContext contPage
            }
        }

        // 1. Prioritas utama: YouTube Music Automix Radio (RDAMVM)
        val ytmRadio = executeNextRequest(
            endpointUrl = YTM_NEXT_URL,
            origin = "https://music.youtube.com",
            clientName = "WEB_REMIX",
            clientVersion = YTM_CLIENT_VERSION,
            reqPlaylistId = "RDAMVM$cleanId",
        )
        if (ytmRadio.tracks.size >= 5) return@withContext ytmRadio

        // 2. Fallback: YouTube Music standard Mix (RD)
        val ytmMix = executeNextRequest(
            endpointUrl = YTM_NEXT_URL,
            origin = "https://music.youtube.com",
            clientName = "WEB_REMIX",
            clientVersion = YTM_CLIENT_VERSION,
            reqPlaylistId = "RD$cleanId",
        )
        val mergedYtmTracks = (ytmRadio.tracks + ytmMix.tracks).distinctBy { it.videoId }.take(limit)
        if (mergedYtmTracks.size >= 5) {
            return@withContext YtMusicRadioPage(
                tracks = mergedYtmTracks,
                continuationToken = ytmRadio.continuationToken ?: ytmMix.continuationToken,
                playlistId = ytmRadio.playlistId ?: ytmMix.playlistId,
                visitorData = ytmRadio.visitorData ?: ytmMix.visitorData,
                relatedBrowseId = ytmRadio.relatedBrowseId ?: ytmMix.relatedBrowseId,
            )
        }

        // 3. Fallback: YouTube Web Mix & Related Videos (bagus untuk video umum seperti Nightcore/anime edit)
        val ytWebRelated = executeNextRequest(
            endpointUrl = YT_WEB_NEXT_URL,
            origin = "https://www.youtube.com",
            clientName = "WEB",
            clientVersion = YT_WEB_CLIENT_VERSION,
            reqPlaylistId = "RD$cleanId",
        )
        YtMusicRadioPage(
            tracks = (mergedYtmTracks + ytWebRelated.tracks).distinctBy { it.videoId }.take(limit),
            continuationToken = ytmRadio.continuationToken ?: ytmMix.continuationToken ?: ytWebRelated.continuationToken,
            playlistId = ytmRadio.playlistId ?: ytmMix.playlistId ?: ytWebRelated.playlistId,
            visitorData = ytmRadio.visitorData ?: ytmMix.visitorData ?: ytWebRelated.visitorData,
            relatedBrowseId = ytmRadio.relatedBrowseId ?: ytmMix.relatedBrowseId,
        )
    }

    /**
     * Mencari profil Artis di YouTube Music (menggunakan filter Artists + fallback pencarian umum YTM).
     */
    suspend fun searchArtists(
        query: String,
        limit: Int = 15,
    ): List<MusicArtistResult> = withContext(Dispatchers.IO) {
        val cleanQuery = SmartRadioEngine.normalizeText(query)
        if (cleanQuery.isBlank()) return@withContext emptyList()

        val locale = Locale.getDefault()
        val regionCode = locale.country.takeIf { it.length == 2 }?.uppercase(Locale.ROOT) ?: "US"
        val languageCode = locale.language.takeIf { it.length == 2 }?.lowercase(Locale.ROOT) ?: "en"
        val effectiveVisitor = cachedVisitorData

        fun executeArtistSearch(params: String?): List<MusicArtistResult> {
            return try {
                val payload = JSONObject().apply {
                    put(
                        "context",
                        JSONObject().apply {
                            put(
                                "client",
                                JSONObject().apply {
                                    put("clientName", "WEB_REMIX")
                                    put("clientVersion", YTM_CLIENT_VERSION)
                                    put("hl", languageCode)
                                    put("gl", regionCode)
                                    if (!effectiveVisitor.isNullOrBlank()) {
                                        put("visitorData", effectiveVisitor)
                                    }
                                }
                            )
                        }
                    )
                    put("query", cleanQuery)
                    if (!params.isNullOrBlank()) {
                        put("params", params)
                    }
                }
                val body = payload.toString().toRequestBody("application/json; charset=utf-8".toMediaType())
                val request = applyYouTubeHeaders(
                    builder = Request.Builder().url(YTM_SEARCH_URL).post(body),
                    origin = "https://music.youtube.com",
                    visitorData = effectiveVisitor,
                ).build()
                client.newCall(request).execute().use { resp ->
                    if (!resp.isSuccessful) return emptyList()
                    parseYtMusicArtistSearchResponse(resp.body?.string().orEmpty(), limit = limit)
                }
            } catch (_: Exception) {
                emptyList()
            }
        }

        val filtered = executeArtistSearch(YTM_ARTISTS_PARAMS)
        if (filtered.isNotEmpty()) return@withContext filtered
        executeArtistSearch(null)
    }

    /**
     * Mengambil halaman profil lengkap Artis (`Top Songs`, `Albums & Singles`, `Related Artists`)
     * dari `music.youtube.com/youtubei/v1/browse`.
     */
    suspend fun fetchArtistProfile(
        browseId: String,
        fallbackName: String = "",
        fallbackThumb: String? = null,
    ): MusicArtistProfile? = withContext(Dispatchers.IO) {
        val cleanBrowseId = browseId.trim()
        if (cleanBrowseId.isBlank()) return@withContext null
        val bodyStr = executeYtMusicBrowse(cleanBrowseId) ?: return@withContext null
        var profile = parseYtMusicArtistProfileResponse(
            jsonString = bodyStr,
            browseId = cleanBrowseId,
            fallbackName = fallbackName,
            fallbackThumb = fallbackThumb,
        )
        // Jika Top Songs di halaman utama hanya 5 lagu & tersedia playlist lengkap (`VL...`), ekspansi hingga 25 lagu
        val songsPlaylistId = profile.topSongsBrowseId
        if (profile.topSongs.size <= 5 && !songsPlaylistId.isNullOrBlank()) {
            val expandedJson = executeYtMusicBrowse(songsPlaylistId)
            if (!expandedJson.isNullOrBlank()) {
                val expandedDetail = parseYtMusicAlbumResponse(
                    jsonString = expandedJson,
                    browseId = songsPlaylistId,
                    fallbackTitle = "",
                    fallbackArtist = profile.name,
                    fallbackThumb = profile.thumbnailUrl,
                )
                if (expandedDetail.tracks.size > profile.topSongs.size) {
                    profile = profile.copy(topSongs = expandedDetail.tracks.take(25))
                }
            }
        }
        profile
    }

    /**
     * Mencari album di YouTube Music untuk fallback fitur "Buka Album" saat `albumBrowseId` belum tersedia.
     */
    suspend fun searchAlbums(
        query: String,
        limit: Int = 5,
    ): List<MusicAlbumResult> = withContext(Dispatchers.IO) {
        val cleanQuery = SmartRadioEngine.normalizeText(query)
        if (cleanQuery.isBlank()) return@withContext emptyList()
        val locale = Locale.getDefault()
        val regionCode = locale.country.takeIf { it.length == 2 }?.uppercase(Locale.ROOT) ?: "US"
        val languageCode = locale.language.takeIf { it.length == 2 }?.lowercase(Locale.ROOT) ?: "en"
        val effectiveVisitor = cachedVisitorData
        try {
            val payload = JSONObject().apply {
                put(
                    "context",
                    JSONObject().apply {
                        put(
                            "client",
                            JSONObject().apply {
                                put("clientName", "WEB_REMIX")
                                put("clientVersion", YTM_CLIENT_VERSION)
                                put("hl", languageCode)
                                put("gl", regionCode)
                                if (!effectiveVisitor.isNullOrBlank()) {
                                    put("visitorData", effectiveVisitor)
                                }
                            }
                        )
                    }
                )
                put("query", cleanQuery)
                put("params", YTM_ALBUMS_PARAMS)
            }
            val body = payload.toString().toRequestBody("application/json; charset=utf-8".toMediaType())
            val request = applyYouTubeHeaders(
                builder = Request.Builder().url(YTM_SEARCH_URL).post(body),
                origin = "https://music.youtube.com",
                visitorData = effectiveVisitor,
            ).build()
            client.newCall(request).execute().use { resp ->
                if (!resp.isSuccessful) return@withContext emptyList()
                parseYtMusicAlbumSearchResponse(resp.body?.string().orEmpty(), limit = limit)
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    /**
     * Mengambil detail satu Album / Single beserta daftar seluruh lagunya dari YouTube Music.
     */
    suspend fun fetchAlbumDetail(
        browseId: String,
        fallbackTitle: String = "",
        fallbackArtist: String = "",
        fallbackThumb: String? = null,
    ): MusicAlbumDetail? = withContext(Dispatchers.IO) {
        val cleanBrowseId = browseId.trim()
        if (cleanBrowseId.isBlank()) return@withContext null
        val bodyStr = executeYtMusicBrowse(cleanBrowseId) ?: return@withContext null
        parseYtMusicAlbumResponse(
            jsonString = bodyStr,
            browseId = cleanBrowseId,
            fallbackTitle = fallbackTitle,
            fallbackArtist = fallbackArtist,
            fallbackThumb = fallbackThumb,
        )
    }

    private fun executeYtMusicBrowse(browseId: String): String? {
        val locale = Locale.getDefault()
        val regionCode = locale.country.takeIf { it.length == 2 }?.uppercase(Locale.ROOT) ?: "US"
        val languageCode = locale.language.takeIf { it.length == 2 }?.lowercase(Locale.ROOT) ?: "en"
        val effectiveVisitor = cachedVisitorData
        return try {
            val payload = JSONObject().apply {
                put(
                    "context",
                    JSONObject().apply {
                        put(
                            "client",
                            JSONObject().apply {
                                put("clientName", "WEB_REMIX")
                                put("clientVersion", YTM_CLIENT_VERSION)
                                put("hl", languageCode)
                                put("gl", regionCode)
                                if (!effectiveVisitor.isNullOrBlank()) {
                                    put("visitorData", effectiveVisitor)
                                }
                            }
                        )
                    }
                )
                put("browseId", browseId)
            }
            val body = payload.toString().toRequestBody("application/json; charset=utf-8".toMediaType())
            val request = applyYouTubeHeaders(
                builder = Request.Builder().url(YTM_BROWSE_URL).post(body),
                origin = "https://music.youtube.com",
                visitorData = effectiveVisitor,
            ).build()
            client.newCall(request).execute().use { resp ->
                if (!resp.isSuccessful) return null
                resp.body?.string()
            }
        } catch (_: Exception) {
            null
        }
    }

    /**
     * Mengambil lagu rekomendasi tambahan dari tab **Related** (`MPTRt_...`) YouTube Music.
     */
    suspend fun fetchYouTubeMusicRelated(
        browseId: String,
        limit: Int = 15,
        visitorData: String? = null,
    ): List<MusicSearchResult> = withContext(Dispatchers.IO) {
        val cleanBrowseId = browseId.trim()
        if (cleanBrowseId.isBlank()) return@withContext emptyList()
        val locale = Locale.getDefault()
        val regionCode = locale.country.takeIf { it.length == 2 }?.uppercase(Locale.ROOT) ?: "US"
        val languageCode = locale.language.takeIf { it.length == 2 }?.lowercase(Locale.ROOT) ?: "en"
        val effectiveVisitor = visitorData?.takeIf { it.isNotBlank() } ?: cachedVisitorData
        try {
            val payload = JSONObject().apply {
                put(
                    "context",
                    JSONObject().apply {
                        put(
                            "client",
                            JSONObject().apply {
                                put("clientName", "WEB_REMIX")
                                put("clientVersion", YTM_CLIENT_VERSION)
                                put("hl", languageCode)
                                put("gl", regionCode)
                                if (!effectiveVisitor.isNullOrBlank()) {
                                    put("visitorData", effectiveVisitor)
                                }
                            }
                        )
                    }
                )
                put("browseId", cleanBrowseId)
            }
            val body = payload.toString().toRequestBody("application/json; charset=utf-8".toMediaType())
            val request = applyYouTubeHeaders(
                builder = Request.Builder().url(YTM_BROWSE_URL).post(body),
                origin = "https://music.youtube.com",
                visitorData = effectiveVisitor,
            ).build()
            client.newCall(request).execute().use { resp ->
                if (!resp.isSuccessful) return@withContext emptyList()
                parseYtMusicRelatedBrowseResponse(resp.body?.string().orEmpty(), limit = limit)
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    /**
     * Mengambil rekomendasi lagu Up Next / Automix Radio asli dari YouTube Music (`RDAMVM<videoId>`)
     * dengan fallback ke YouTube Mix (`RD<videoId>`) & Related Videos.
     */
    suspend fun fetchYouTubeMusicRadio(
        videoId: String,
        limit: Int = 25,
        mood: RadioMood = RadioMood.NORMAL,
    ): List<MusicSearchResult> = fetchYouTubeMusicRadioPage(
        videoId = videoId,
        limit = limit,
        mood = mood,
    ).tracks

    private fun searchViaYtMusic(query: String, limit: Int): List<MusicSearchResult> {
        val locale = Locale.getDefault()
        val regionCode = locale.country.takeIf { it.length == 2 }?.uppercase(Locale.ROOT) ?: "US"
        val languageCode = locale.language.takeIf { it.length == 2 }?.lowercase(Locale.ROOT) ?: "en"
        val payload = JSONObject().apply {
            put(
                "context",
                JSONObject().apply {
                    put(
                        "client",
                        JSONObject().apply {
                            put("clientName", "WEB_REMIX")
                            put("clientVersion", YTM_CLIENT_VERSION)
                            put("hl", languageCode)
                            put("gl", regionCode)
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
        val seenIds = mutableSetOf<String>()
        val maxScan = (limit * 2).coerceAtLeast(limit)
        for (item in searchInfo.relatedItems.orEmpty()) {
            if (out.size >= maxScan) break
            if (item !is StreamInfoItem) continue
            val rawUrl = item.url?.trim().orEmpty()
            val videoId = extractVideoIdFromUrl(rawUrl) ?: continue
            if (!seenIds.add(videoId)) continue
            val itemTitle = item.name?.trim().orEmpty()
            if (itemTitle.isBlank()) continue
            val uploader = item.uploaderName?.trim().orEmpty()
            if (songsOnly && SmartRadioEngine.isHardCatalogJunk(itemTitle, query)) {
                continue
            }

            val cleanArtist = uploader.removeSuffix(" - Topic").trim()
            val strippedTitle = stripLeadingArtistFromTitle(cleanArtist, itemTitle)
            val (finalArtist, finalTitle) = SmartRadioEngine.cleanLabelArtistAndTitle(cleanArtist, strippedTitle)
            val dur = item.duration.takeIf { it > 0L }?.toInt()
            out.add(
                MusicSearchResult(
                    videoId = videoId,
                    title = finalTitle,
                    artist = finalArtist,
                    durationSec = dur,
                    thumbnailUrl = item.thumbnails?.lastOrNull()?.url ?: "https://i.ytimg.com/vi/$videoId/hqdefault.jpg",
                    watchUrl = "https://www.youtube.com/watch?v=$videoId",
                )
            )
        }
        return rankStudioResults(out, query, preserveOriginalOrderBias = !songsOnly).take(limit)
    }

    private fun extractVideoIdFromUrl(url: String): String? {
        if (url.isBlank()) return null
        val match = Regex("(?:v=|youtu\\.be/|shorts/|live/|embed/)([a-zA-Z0-9_-]{11})").find(url)
        return match?.groupValues?.getOrNull(1)
    }
}
