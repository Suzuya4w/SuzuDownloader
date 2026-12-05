package com.suzu.downloader.music

import com.suzu.downloader.data.local.entity.DownloadHistoryEntity
import com.suzu.downloader.data.model.AudioQueueItem
import com.suzu.downloader.data.model.MusicSeed
import com.suzu.downloader.data.model.RadioCandidateTrack
import com.suzu.downloader.data.model.stripLeadingArtistFromTitle
import com.suzu.downloader.data.network.NetworkClientProvider
import com.suzu.downloader.scraper.YouTubeScraper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder
import kotlin.math.max

/**
 * Mesin kurasi Smart Radio & Bulk Playlist tanpa ketergantungan akun Google:
 * - Normalisasi judul & parsing fleksibel input bulk (1 baris dipisah `;`/`|`/`koma cerdas` atau multi-baris).
 * - Toleransi typo lewat resolusi YouTube Music sebelum pencocokan metadata.
 * - Agregasi kandidat hybrid: Deezer (`search` + ISRC + `artist/radio` + `artist/related`) +
 *   MusicBrainz ISRC -> ListenBrainz Labs (`similar-recordings`).
 * - Kurasi dengan filter versi non-studio (live/karaoke/vocals removed/slowed/nightcore/cover),
 *   blokir artis tidak disukai, artist cooldown, batas lagu per artis, dan deteksi file lokal offline.
 */
class SmartRadioEngine(
    private val client: OkHttpClient = NetworkClientProvider.defaultClient,
    private val searchClient: MusicSearchClient = MusicSearchClient(client),
    private val youTubeScraper: YouTubeScraper = YouTubeScraper(client),
) {

    data class DeezerSeedInfo(
        val trackId: Long,
        val artistId: Long,
        val artist: String,
        val title: String,
        val durationSec: Int?,
        val isrc: String?,
        val thumbnailUrl: String? = null,
    )

    companion object {
        private const val USER_AGENT = "SuzuSmartRadio/1.0 ( suzu-downloader@local.invalid )"
        private const val LB_ALGO =
            "session_based_days_7500_session_300_contribution_5_threshold_15_limit_50_skip_30"

        private val JUNK_VERSION_KEYWORDS = listOf(
            "live",
            "slowed",
            "sped up",
            "speed up",
            "nightcore",
            "1 hour",
            "10 hours",
            "karaoke",
            "instrumental",
            "vocals removed",
            "without vocals",
            "backing track",
            "acoustic version",
            "cover",
            "remix",
            "reverb",
            "8d audio",
            "mashup",
            "tribute",
            "made famous",
            "originally performed",
        )

        private val NOISE_PATTERNS = listOf(
            Regex("^Suzu_YT_", RegexOption.IGNORE_CASE),
            Regex("\\.(mp3|m4a|opus|ogg|mp4|webm|flac|wav)$", RegexOption.IGNORE_CASE),
            Regex(
                "\\((?:official\\s*(?:music\\s*)?video|official\\s*audio|lyric\\s*video|lyrics?|visualizer|audio|hd|4k|hq)\\)",
                RegexOption.IGNORE_CASE,
            ),
            Regex(
                "\\[(?:official\\s*(?:music\\s*)?video|official\\s*audio|lyric\\s*video|lyrics?|visualizer|audio|hd|4k|hq)\\]",
                RegexOption.IGNORE_CASE,
            ),
            Regex("\\b(?:official\\s*(?:music\\s*)?video|official\\s*audio|lyric\\s*video)\\b", RegexOption.IGNORE_CASE),
            Regex("\\s*\\(\\d{1,2}:\\d{2}(?::\\d{2})?\\)\\s*$"),
        )

        private val LEADING_BULLET_REGEX = Regex("^\\s*(?:\\d+[.)]\\s*|[-•*]+\\s+)")
        private val SEPARATOR_REGEX = Regex("\\s+(?:-|–|—)\\s+")
        private val YT_URL_REGEX = Regex("https?://(?:www\\.|m\\.|music\\.)?(?:youtube\\.com|youtu\\.be)/\\S+", RegexOption.IGNORE_CASE)

        fun normalizeText(raw: String): String {
            var cleaned = raw.trim().replace(LEADING_BULLET_REGEX, "")
            for (pattern in NOISE_PATTERNS) {
                cleaned = cleaned.replace(pattern, "")
            }
            cleaned = cleaned.replace(Regex("_+"), " ")
            return cleaned.replace(Regex("\\s+"), " ").trim(' ', '-', '–', '—')
        }

        fun normalizeForDedupe(artist: String, title: String): Pair<String, String> {
            fun cleanPart(part: String): String {
                val base = normalizeText(part).lowercase()
                    .replace(Regex("\\b(?:feat\\.?|ft\\.?|featuring)\\b.*$"), "")
                return base.replace(Regex("[^a-z0-9]+"), "")
            }
            return cleanPart(artist) to cleanPart(title)
        }

        fun primaryArtistKey(artist: String): String {
            val base = artist.split(Regex("\\s*(?:,|&|feat\\.?|ft\\.?|with)\\s*", RegexOption.IGNORE_CASE), limit = 2)
                .firstOrNull()
                .orEmpty()
            return base.lowercase().replace(Regex("[^a-z0-9]+"), "")
        }

        fun isJunkVersion(candidateTitle: String, seedContext: String = ""): Boolean {
            val lowerTitle = candidateTitle.lowercase()
            val lowerSeed = seedContext.lowercase()
            return JUNK_VERSION_KEYWORDS.any { kw ->
                Regex("\\b${Regex.escape(kw)}\\b").containsMatchIn(lowerTitle) && !lowerSeed.contains(kw)
            }
        }

        fun parseSeedText(raw: String): MusicSeed {
            val cleaned = normalizeText(raw)
            val match = SEPARATOR_REGEX.find(cleaned)
            return if (match != null) {
                val artist = cleaned.substring(0, match.range.first).trim()
                val title = cleaned.substring(match.range.last + 1).trim()
                MusicSeed(artist = artist, title = title, originalQuery = cleaned)
            } else {
                MusicSeed(artist = "", title = cleaned, originalQuery = cleaned)
            }
        }

        /**
         * Memecah input teks bulk menjadi daftar query/seed lagu secara fleksibel:
         * - Mendukung banyak baris (`\n`), pemisah `;` atau `|`.
         * - Mendukung 1 baris dipisah koma (mis. `linkn prk fant, bad omen jst prtend` atau `Muse - Hysteria, Linkin Park - Faint`)
         *   tanpa merusak judul yang memang mengandung koma seperti `Fall Out Boy - Dance, Dance`.
         * - Otomatis membersihkan nomor urut (`1. `) dan bullet (`• `).
         */
        fun parseBulkInput(rawInput: String): List<String> {
            if (rawInput.isBlank()) return emptyList()
            val primaryChunks = rawInput.split(Regex("[\\r\\n;|]+"))
                .map { it.trim() }
                .filter { it.isNotBlank() }

            val hasSeparatorAnywhere = primaryChunks.any { SEPARATOR_REGEX.containsMatchIn(it) }
            val result = mutableListOf<String>()

            for (chunk in primaryChunks) {
                val cleanedChunk = chunk.replace(LEADING_BULLET_REGEX, "").trim()
                if (cleanedChunk.isBlank()) continue

                if (YT_URL_REGEX.matches(cleanedChunk)) {
                    result.add(cleanedChunk)
                    continue
                }

                if (cleanedChunk.contains(',')) {
                    val commaParts = cleanedChunk.split(',').map { it.replace(LEADING_BULLET_REGEX, "").trim() }
                        .filter { it.isNotBlank() }
                    val partsWithArtistTitleSep = commaParts.count { SEPARATOR_REGEX.containsMatchIn(it) }
                    val shouldSplitComma = partsWithArtistTitleSep >= 2 ||
                        (!hasSeparatorAnywhere && commaParts.size >= 2 && commaParts.all { it.length >= 3 })
                    if (shouldSplitComma) {
                        commaParts.forEach { part ->
                            val norm = normalizeText(part)
                            if (norm.isNotBlank()) result.add(norm)
                        }
                        continue
                    }
                }

                val norm = normalizeText(cleanedChunk)
                if (norm.isNotBlank()) {
                    result.add(norm)
                }
            }
            return result.distinct()
        }

        /**
         * Mengurasi kandidat lagu menggunakan boost multi-seed, filter junk/dislike,
         * batas per artis, dan artist cooldown.
         */
        fun curateCandidates(
            seeds: List<MusicSeed>,
            candidates: List<RadioCandidateTrack>,
            excludeKeys: Set<Pair<String, String>> = emptySet(),
            dislikedArtists: Set<String> = emptySet(),
            limit: Int = 20,
            artistCooldown: Int = 3,
            maxPerArtist: Int = 2,
        ): List<RadioCandidateTrack> {
            val blockedKeys = excludeKeys.toMutableSet()
            seeds.forEach { seed ->
                if (seed.artist.isNotBlank() && seed.title.isNotBlank()) {
                    blockedKeys.add(normalizeForDedupe(seed.artist, seed.title))
                }
            }
            val dislikedKeys = dislikedArtists.map { primaryArtistKey(it) }.filter { it.isNotBlank() }.toSet()
            val seedContext = seeds.joinToString(" ") { "${it.artist} ${it.title} ${it.originalQuery}" }

            val merged = LinkedHashMap<Pair<String, String>, RadioCandidateTrack>()
            for (cand in candidates) {
                val cleanTitle = normalizeText(cand.title)
                if (cleanTitle.isBlank() || isJunkVersion(cleanTitle, seedContext)) continue
                val aKey = primaryArtistKey(cand.artist)
                if (aKey.isBlank() || aKey in dislikedKeys) continue
                val dedupeKey = normalizeForDedupe(cand.artist, cleanTitle)
                if (dedupeKey.first.isBlank() || dedupeKey.second.isBlank() || dedupeKey in blockedKeys) continue

                val existing = merged[dedupeKey]
                if (existing == null) {
                    merged[dedupeKey] = cand.copy(title = cleanTitle)
                } else {
                    val boostedScore = max(existing.score, cand.score) + 15.0
                    val mergedSource = if (cand.source !in existing.source) {
                        "${existing.source}+${cand.source}"
                    } else {
                        existing.source
                    }
                    merged[dedupeKey] = existing.copy(
                        score = boostedScore,
                        source = mergedSource,
                        durationSec = existing.durationSec ?: cand.durationSec,
                        recordingMbid = existing.recordingMbid ?: cand.recordingMbid,
                        watchUrl = existing.watchUrl ?: cand.watchUrl,
                        thumbnailUrl = existing.thumbnailUrl ?: cand.thumbnailUrl,
                        localMediaUri = existing.localMediaUri ?: cand.localMediaUri,
                    )
                }
            }

            val pool = merged.values.sortedByDescending { it.score }.toMutableList()
            val selected = mutableListOf<RadioCandidateTrack>()
            val artistCounts = mutableMapOf<String, Int>()
            val recentArtists = mutableListOf<String>()

            while (selected.size < limit && pool.isNotEmpty()) {
                var pickedIdx = -1
                for (i in pool.indices) {
                    val cand = pool[i]
                    val aKey = primaryArtistKey(cand.artist)
                    if ((artistCounts[aKey] ?: 0) >= maxPerArtist) continue
                    val inCooldown = artistCooldown > 0 && recentArtists.takeLast(artistCooldown).contains(aKey)
                    if (inCooldown) continue
                    pickedIdx = i
                    break
                }

                if (pickedIdx == -1) {
                    for (i in pool.indices) {
                        val aKey = primaryArtistKey(pool[i].artist)
                        if ((artistCounts[aKey] ?: 0) < maxPerArtist) {
                            pickedIdx = i
                            break
                        }
                    }
                }
                if (pickedIdx == -1) break

                val chosen = pool.removeAt(pickedIdx)
                val aKey = primaryArtistKey(chosen.artist)
                selected.add(chosen)
                artistCounts[aKey] = (artistCounts[aKey] ?: 0) + 1
                recentArtists.add(aKey)
            }

            return selected
        }
    }

    /**
     * Menghasilkan daftar rekomendasi radio/playlist dari satu atau beberapa seed (tahan typo),
     * mencocokkan koleksi lokal terlebih dahulu, lalu melengkapi link studio YouTube Music.
     */
    suspend fun generateRadio(
        rawSeeds: List<String>,
        localHistory: List<DownloadHistoryEntity> = emptyList(),
        excludeTrackKeys: Set<Pair<String, String>> = emptySet(),
        dislikedArtists: Set<String> = emptySet(),
        limit: Int = 15,
        artistCooldown: Int = 3,
        maxPerArtist: Int = 2,
        resolveYouTubeLinks: Boolean = true,
    ): List<AudioQueueItem> = withContext(Dispatchers.IO) {
        if (rawSeeds.isEmpty()) return@withContext emptyList()

        val resolvedSeeds = mutableListOf<MusicSeed>()
        val candidates = mutableListOf<RadioCandidateTrack>()
        val seenDeezerArtists = mutableSetOf<Long>()

        for ((idx, raw) in rawSeeds.withIndex()) {
            val initialSeed = parseSeedText(raw)
            // Jika input tanpa pemisah `-` atau berpotensi typo, perbaiki dulu lewat YouTube Music search
            var effectiveArtist = initialSeed.artist
            var effectiveTitle = initialSeed.title
            var dzSeed = lookupDeezerSeed(effectiveArtist, effectiveTitle)
            if (dzSeed == null || effectiveArtist.isBlank()) {
                val ytmHit = searchClient.searchSongs(initialSeed.originalQuery, limit = 1).firstOrNull()
                if (ytmHit != null && ytmHit.artist.isNotBlank()) {
                    effectiveArtist = ytmHit.artist
                    effectiveTitle = ytmHit.title
                    dzSeed = lookupDeezerSeed(effectiveArtist, effectiveTitle)
                }
            }

            resolvedSeeds.add(
                MusicSeed(
                    artist = effectiveArtist.ifBlank { initialSeed.artist },
                    title = effectiveTitle.ifBlank { initialSeed.title },
                    originalQuery = initialSeed.originalQuery,
                )
            )

            if (idx > 0) {
                delay(1150L)
            }

            val mbids = lookupMusicBrainzMbids(
                artist = effectiveArtist,
                title = effectiveTitle,
                isrc = dzSeed?.isrc,
            )
            if (mbids.isNotEmpty()) {
                candidates.addAll(fetchListenBrainzSimilar(mbids))
            }

            if (dzSeed != null && seenDeezerArtists.add(dzSeed.artistId)) {
                candidates.addAll(fetchDeezerCandidates(dzSeed.artistId))
            }
        }

        val curated = curateCandidates(
            seeds = resolvedSeeds,
            candidates = candidates,
            excludeKeys = excludeTrackKeys,
            dislikedArtists = dislikedArtists,
            limit = limit,
            artistCooldown = artistCooldown,
            maxPerArtist = maxPerArtist,
        )

        curated.mapNotNull { track ->
            val localMatch = findLocalHistoryMatch(track.artist, track.title, localHistory)
            if (localMatch != null && !localMatch.mediaUri.isNullOrBlank()) {
                AudioQueueItem(
                    title = track.title,
                    artist = track.artist,
                    sourceUrl = localMatch.sourceUrl ?: localMatch.mediaUri,
                    localUri = localMatch.mediaUri,
                    durationSec = track.durationSec,
                    thumbnailUrl = localMatch.thumbnailUri ?: track.thumbnailUrl,
                    reasonLabel = "Lokal • ${track.source}",
                )
            } else if (resolveYouTubeLinks) {
                val resolvedYt = searchClient.resolveStudioTrack(
                    artist = track.artist,
                    title = track.title,
                    expectedDurationSec = track.durationSec,
                ) ?: return@mapNotNull null
                AudioQueueItem(
                    title = resolvedYt.title.ifBlank { track.title },
                    artist = resolvedYt.artist.ifBlank { track.artist },
                    sourceUrl = resolvedYt.watchUrl,
                    localUri = null,
                    durationSec = resolvedYt.durationSec ?: track.durationSec,
                    thumbnailUrl = resolvedYt.thumbnailUrl ?: track.thumbnailUrl,
                    reasonLabel = track.source,
                )
            } else {
                AudioQueueItem(
                    title = track.title,
                    artist = track.artist,
                    sourceUrl = track.watchUrl.orEmpty(),
                    durationSec = track.durationSec,
                    thumbnailUrl = track.thumbnailUrl,
                    reasonLabel = track.source,
                )
            }
        }
    }

    /**
     * Mengubah daftar input bulk (teks bebas maupun URL / Playlist YouTube) menjadi daftar [AudioQueueItem]
     * terkurasi, mengecek koleksi lokal terlebih dahulu sebelum mencari di YouTube Music / YouTube Umum.
     */
    suspend fun resolveBulkQueries(
        rawBulkInput: String,
        localHistory: List<DownloadHistoryEntity> = emptyList(),
        searchMode: MusicSearchMode = MusicSearchMode.YOUTUBE_MUSIC,
    ): List<AudioQueueItem> = withContext(Dispatchers.IO) {
        val queries = parseBulkInput(rawBulkInput)
        val out = mutableListOf<AudioQueueItem>()
        for (query in queries) {
            if (YT_URL_REGEX.matches(query)) {
                if (YouTubeScraper.isCollectionUrl(query)) {
                    val expanded = youTubeScraper.expandCollection(
                        url = query,
                        maxItems = YouTubeScraper.DEFAULT_COLLECTION_ITEM_LIMIT,
                    ).getOrNull()
                    if (expanded != null && expanded.entries.isNotEmpty()) {
                        for (entry in expanded.entries) {
                            val localByUrl = findLocalHistoryMatchByUrl(entry.url, localHistory)
                            val uploader = entry.uploader?.removeSuffix(" - Topic")?.trim().orEmpty()
                            val cleanTitle = stripLeadingArtistFromTitle(uploader, entry.title)
                            val localHit = localByUrl ?: if (uploader.isNotBlank()) {
                                findLocalHistoryMatch(uploader, cleanTitle, localHistory)
                            } else null
                            out.add(
                                AudioQueueItem(
                                    title = cleanTitle,
                                    artist = uploader,
                                    sourceUrl = entry.url,
                                    localUri = localHit?.mediaUri,
                                    durationSec = entry.durationSeconds.takeIf { it > 0L }?.toInt(),
                                    thumbnailUrl = entry.thumbnailUrl ?: localHit?.thumbnailUri,
                                    reasonLabel = if (localHit != null) "Lokal" else "YouTube Playlist",
                                )
                            )
                        }
                        continue
                    }
                }

                val meta = searchClient.fetchYouTubeVideoMetadata(query)
                val localByUrl = findLocalHistoryMatchByUrl(query, localHistory)
                val localByTitle = if (localByUrl == null && meta != null && meta.artist.isNotBlank()) {
                    findLocalHistoryMatch(meta.artist, meta.title, localHistory)
                } else null
                val localHit = localByUrl ?: localByTitle
                val metaArtist = meta?.artist.orEmpty()
                val metaTitle = meta?.title?.let { stripLeadingArtistFromTitle(metaArtist, it) } ?: query
                out.add(
                    AudioQueueItem(
                        title = metaTitle,
                        artist = metaArtist,
                        sourceUrl = meta?.watchUrl ?: query,
                        localUri = localHit?.mediaUri,
                        thumbnailUrl = meta?.thumbnailUrl ?: localHit?.thumbnailUri,
                        reasonLabel = if (localHit != null) "Lokal" else "YouTube URL",
                    )
                )
                continue
            }

            val seed = parseSeedText(query)
            val localHit = if (seed.artist.isNotBlank()) {
                findLocalHistoryMatch(seed.artist, seed.title, localHistory)
            } else null

            if (localHit != null && !localHit.mediaUri.isNullOrBlank()) {
                out.add(
                    AudioQueueItem(
                        title = seed.title,
                        artist = seed.artist,
                        sourceUrl = localHit.sourceUrl ?: localHit.mediaUri,
                        localUri = localHit.mediaUri,
                        thumbnailUrl = localHit.thumbnailUri,
                        reasonLabel = "Lokal",
                    )
                )
                continue
            }

            val ytHit = searchClient.searchSongs(query, limit = 1, mode = searchMode).firstOrNull() ?: continue
            val localAfterYtm = findLocalHistoryMatchByUrl(ytHit.watchUrl, localHistory)
                ?: findLocalHistoryMatch(ytHit.artist, ytHit.title, localHistory)
            out.add(
                AudioQueueItem(
                    title = ytHit.title,
                    artist = ytHit.artist,
                    sourceUrl = ytHit.watchUrl,
                    localUri = localAfterYtm?.mediaUri,
                    durationSec = ytHit.durationSec,
                    thumbnailUrl = ytHit.thumbnailUrl,
                    reasonLabel = when {
                        localAfterYtm != null -> "Lokal"
                        searchMode == MusicSearchMode.YOUTUBE_GENERAL -> "YouTube"
                        else -> "YouTube Music"
                    },
                )
            )
        }
        out
    }

    fun findLocalHistoryMatchByUrl(
        sourceUrl: String,
        localHistory: List<DownloadHistoryEntity>,
    ): DownloadHistoryEntity? {
        val targetId = YouTubeScraper.extractVideoId(sourceUrl)
        val cleanUrl = sourceUrl.trim().lowercase()
        if (targetId == null && cleanUrl.isBlank()) return null
        return localHistory.firstOrNull { entity ->
            if (entity.status != "COMPLETED" || entity.isVideo || entity.mediaUri.isNullOrBlank()) {
                return@firstOrNull false
            }
            val histUrl = entity.sourceUrl?.trim().orEmpty()
            if (targetId != null && YouTubeScraper.extractVideoId(histUrl) == targetId) {
                true
            } else {
                histUrl.lowercase() == cleanUrl
            }
        }
    }

    fun findLocalHistoryMatch(
        artist: String,
        title: String,
        localHistory: List<DownloadHistoryEntity>,
    ): DownloadHistoryEntity? {
        val (targetA, targetT) = normalizeForDedupe(artist, title)
        if (targetT.isBlank()) return null
        return localHistory.firstOrNull { entity ->
            if (entity.status != "COMPLETED" || entity.isVideo || entity.mediaUri.isNullOrBlank()) {
                return@firstOrNull false
            }
            val normalizedName = normalizeText(entity.fileName).lowercase().replace(Regex("[^a-z0-9]+"), "")
            val hasTitle = normalizedName.contains(targetT)
            val hasArtist = targetA.isBlank() || normalizedName.contains(targetA)
            hasTitle && hasArtist
        }
    }

    fun lookupDeezerSeed(artist: String, title: String): DeezerSeedInfo? {
        val queryStr = if (artist.isNotBlank()) "$artist $title" else title
        if (queryStr.isBlank()) return null
        val encoded = URLEncoder.encode(queryStr, "UTF-8")
        val jsonStr = httpGet("https://api.deezer.com/search?q=$encoded&limit=5") ?: return null
        return try {
            val data = JSONObject(jsonStr).optJSONArray("data") ?: return null
            if (data.length() == 0) return null
            val targetPair = normalizeForDedupe(artist, title)
            var chosen = data.getJSONObject(0)
            for (i in 0 until data.length()) {
                val item = data.getJSONObject(i)
                val itemArtist = item.optJSONObject("artist")?.optString("name").orEmpty()
                val itemTitle = item.optString("title_short").ifBlank { item.optString("title") }
                val candPair = normalizeForDedupe(itemArtist, itemTitle)
                if (targetPair.first.isNotBlank() &&
                    candPair.first == targetPair.first &&
                    (candPair.second == targetPair.second || candPair.second.contains(targetPair.second))
                ) {
                    chosen = item
                    break
                }
            }
            val artistObj = chosen.optJSONObject("artist") ?: return null
            DeezerSeedInfo(
                trackId = chosen.optLong("id"),
                artistId = artistObj.optLong("id"),
                artist = artistObj.optString("name"),
                title = chosen.optString("title_short").ifBlank { chosen.optString("title") },
                durationSec = chosen.optInt("duration", 0).takeIf { it > 0 },
                isrc = chosen.optString("isrc").takeIf { it.isNotBlank() },
                thumbnailUrl = extractDeezerCoverUrl(chosen),
            )
        } catch (_: Exception) {
            null
        }
    }

    suspend fun lookupMusicBrainzMbids(
        artist: String,
        title: String,
        isrc: String? = null,
    ): List<String> {
        val queries = buildList {
            if (!isrc.isNullOrBlank()) add("isrc:$isrc")
            if (artist.isNotBlank() && title.isNotBlank()) {
                add("""recording:"$title" AND artist:"$artist"""")
            }
        }
        for ((idx, rawQuery) in queries.withIndex()) {
            if (idx > 0) delay(1200L)
            val encoded = URLEncoder.encode(rawQuery, "UTF-8")
            val url = "https://musicbrainz.org/ws/2/recording/?query=$encoded&fmt=json&limit=5"
            var responseStr: String? = null
            for (attempt in 0..2) {
                val res = httpGetWithCode(url)
                if (res.first == 200) {
                    responseStr = res.second
                    break
                } else if (res.first == 503 && attempt < 2) {
                    delay(1400L * (attempt + 1))
                } else {
                    break
                }
            }
            if (responseStr.isNullOrBlank()) continue
            val mbids = try {
                val recs = JSONObject(responseStr).optJSONArray("recordings") ?: JSONArray()
                (0 until minOf(5, recs.length())).mapNotNull { i ->
                    recs.optJSONObject(i)?.optString("id")?.takeIf { it.isNotBlank() }
                }
            } catch (_: Exception) {
                emptyList()
            }
            if (mbids.isNotEmpty()) return mbids
        }
        return emptyList()
    }

    fun fetchListenBrainzSimilar(recordingMbids: List<String>): List<RadioCandidateTrack> {
        for (mbid in recordingMbids) {
            val url = "https://labs.api.listenbrainz.org/similar-recordings/json" +
                "?recording_mbids=${URLEncoder.encode(mbid, "UTF-8")}" +
                "&algorithm=${URLEncoder.encode(LB_ALGO, "UTF-8")}"
            val jsonStr = httpGet(url) ?: continue
            try {
                val arr = JSONArray(jsonStr)
                if (arr.length() == 0) continue
                var maxScore = 1.0
                for (i in 0 until arr.length()) {
                    val s = arr.optJSONObject(i)?.optDouble("score", 0.0) ?: 0.0
                    if (s > maxScore) maxScore = s
                }
                val out = mutableListOf<RadioCandidateTrack>()
                for (i in 0 until arr.length()) {
                    val item = arr.optJSONObject(i) ?: continue
                    val artist = item.optString("artist_credit_name").trim()
                    val title = item.optString("recording_name").trim()
                    if (artist.isBlank() || title.isBlank()) continue
                    val rawScore = item.optDouble("score", 0.0)
                    val normScore = 50.0 + (rawScore / maxScore) * 50.0
                    out.add(
                        RadioCandidateTrack(
                            artist = artist,
                            title = title,
                            score = normScore,
                            source = "ListenBrainz",
                            recordingMbid = item.optString("recording_mbid").takeIf { it.isNotBlank() },
                        )
                    )
                }
                if (out.isNotEmpty()) return out
            } catch (_: Exception) {
            }
        }
        return emptyList()
    }

    fun fetchDeezerCandidates(artistId: Long): List<RadioCandidateTrack> {
        val out = mutableListOf<RadioCandidateTrack>()
        // 1. Artist Radio
        httpGet("https://api.deezer.com/artist/$artistId/radio?limit=30")?.let { jsonStr ->
            try {
                val data = JSONObject(jsonStr).optJSONArray("data") ?: JSONArray()
                for (i in 0 until data.length()) {
                    val t = data.optJSONObject(i) ?: continue
                    val artist = t.optJSONObject("artist")?.optString("name")?.trim().orEmpty()
                    val title = t.optString("title_short").ifBlank { t.optString("title") }.trim()
                    if (artist.isBlank() || title.isBlank()) continue
                    out.add(
                        RadioCandidateTrack(
                            artist = artist,
                            title = title,
                            score = 78.0 - i * 0.6,
                            source = "DeezerRadio",
                            durationSec = t.optInt("duration", 0).takeIf { it > 0 },
                            thumbnailUrl = extractDeezerCoverUrl(t),
                        )
                    )
                }
            } catch (_: Exception) {
            }
        }

        // 2. Related Artists -> Top 2 lagu masing-masing
        httpGet("https://api.deezer.com/artist/$artistId/related?limit=8")?.let { relJson ->
            try {
                val relArr = JSONObject(relJson).optJSONArray("data") ?: JSONArray()
                for (rIdx in 0 until minOf(8, relArr.length())) {
                    val relId = relArr.optJSONObject(rIdx)?.optLong("id") ?: continue
                    val topJson = httpGet("https://api.deezer.com/artist/$relId/top?limit=2") ?: continue
                    val topArr = JSONObject(topJson).optJSONArray("data") ?: continue
                    for (tIdx in 0 until minOf(2, topArr.length())) {
                        val t = topArr.optJSONObject(tIdx) ?: continue
                        val artist = t.optJSONObject("artist")?.optString("name")?.trim().orEmpty()
                        val title = t.optString("title_short").ifBlank { t.optString("title") }.trim()
                        if (artist.isBlank() || title.isBlank()) continue
                        out.add(
                            RadioCandidateTrack(
                                artist = artist,
                                title = title,
                                score = 72.0 - rIdx * 1.5 - tIdx * 2.0,
                                source = "DeezerRelated",
                                durationSec = t.optInt("duration", 0).takeIf { it > 0 },
                                thumbnailUrl = extractDeezerCoverUrl(t),
                            )
                        )
                    }
                }
            } catch (_: Exception) {
            }
        }
        return out
    }

    private fun extractDeezerCoverUrl(trackObj: JSONObject): String? {
        val albumObj = trackObj.optJSONObject("album") ?: return null
        return albumObj.optString("cover_big")
            .ifBlank { albumObj.optString("cover_medium") }
            .takeIf { it.isNotBlank() }
    }

    private fun httpGet(url: String): String? {
        val (code, body) = httpGetWithCode(url)
        return if (code in 200..299) body else null
    }

    private fun httpGetWithCode(url: String): Pair<Int, String?> {
        return try {
            val req = Request.Builder()
                .url(url)
                .header("User-Agent", USER_AGENT)
                .header("Accept", "application/json")
                .build()
            client.newCall(req).execute().use { resp ->
                resp.code to resp.body?.string()
            }
        } catch (_: Exception) {
            -1 to null
        }
    }
}
