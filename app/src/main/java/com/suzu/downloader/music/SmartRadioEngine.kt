package com.suzu.downloader.music

import com.suzu.downloader.R
import com.suzu.downloader.ui.util.AppStrings
import com.suzu.downloader.data.local.entity.DownloadHistoryEntity
import com.suzu.downloader.data.model.AudioQueueItem
import com.suzu.downloader.data.model.MusicSeed
import com.suzu.downloader.data.model.RadioCandidateTrack
import com.suzu.downloader.data.model.RadioGenerationResult
import com.suzu.downloader.data.model.RadioMood
import com.suzu.downloader.data.model.stripLeadingArtistFromTitle
import com.suzu.downloader.data.network.NetworkClientProvider
import com.suzu.downloader.data.repository.MusicRadioRepository
import com.suzu.downloader.scraper.TikTokScraper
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
    private val tikTokScraper: TikTokScraper = TikTokScraper(client),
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

        private val HARD_CATALOG_JUNK_KEYWORDS = listOf(
            "slowed",
            "sped up",
            "speed up",
            "nightcore",
            "1 hour",
            "10 hours",
            "karaoke",
            "vocals removed",
            "without vocals",
            "backing track",
            "reverb",
            "8d audio",
            "mashup",
            "tribute",
            "made famous",
            "originally performed",
        )

        private val LIVE_EVENT_KEYWORDS = listOf(
            "live at",
            "live in",
            "live from",
            "live on",
            "en vivo",
            "ao vivo",
            "in concert",
            "concert",
            "konser",
            "world tour",
            "tour",
            "festival",
            "coachella",
            "glastonbury",
            "lollapalooza",
            "summer sonic",
            "summersonic",
            "wembley",
            "tokyo dome",
            "budokan",
            "madison square garden",
            "o2 arena",
            "red rocks",
            "mtv unplugged",
            "unplugged",
            "tiny desk",
            "npr music",
            "live lounge",
            "bbc radio 1",
            "the first take",
            "first take",
            "colors show",
            "a colors show",
            "vevo dscvr",
            "jimmy fallon",
            "jimmy kimmel",
            "stephen colbert",
            "tonight show",
            "late show",
            "saturday night live",
            "snl",
            "inkigayo",
            "m countdown",
            "music bank",
            "music core",
            "fancam",
            "fan cam",
            "live session",
            "live performance",
            "acoustic session",
            "soundcheck",
            "rehearsal",
            "showcase",
            "encore",
            "kexp",
            "audiotree",
            "siriusxm",
            "rock am ring",
            "rock im park",
            "download festival",
            "hellfest",
            "knotfest",
            "reading festival",
            "leeds festival",
            "wacken",
            "aftershock",
            "louder than life",
            "sonic temple",
            "when we were young",
            "warped tour",
            "live @",
        )

        private val LIVE_BADGE_REGEX = Regex(
            "(?:\\(\\s*live[^)]*\\)|\\[\\s*live[^\\]]*\\]|\\blive\\s*!|\\blive\\s+(?:19|20)\\d{2}\\b)",
            RegexOption.IGNORE_CASE,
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
        private val TIKTOK_URL_REGEX = Regex("https?://(?:[a-zA-Z0-9_.-]+\\.)?(?:tiktok\\.com|douyin\\.com)/\\S+", RegexOption.IGNORE_CASE)

        /**
         * Mengekstrak URL YouTube atau TikTok dari teks mentah (termasuk teks share dengan caption),
         * sambil menjaga karakter underscore (`_`) tetap utuh dan membersihkan tanda baca di ujung URL.
         */
        fun extractSupportedMediaUrl(raw: String): String? {
            val match = YT_URL_REGEX.find(raw) ?: TIKTOK_URL_REGEX.find(raw) ?: return null
            return match.value.trimEnd('.', ',', ';', ')', ']', '>', '"', '\'')
                .takeIf { YT_URL_REGEX.matches(it) || TIKTOK_URL_REGEX.matches(it) }
        }

        private val RECORD_LABEL_EXACT = setOf(
            "sumerian",
            "sumerian records",
            "thriller records",
            "fearless records",
            "hopeless records",
            "rise records",
            "epitaph",
            "epitaph records",
            "sharptone",
            "sharptone records",
            "nuclear blast",
            "nuclear blast records",
            "roadrunner",
            "roadrunner records",
            "fueled by ramen",
            "atlantic records",
            "columbia records",
            "republic records",
            "interscope records",
            "warner records",
            "sony music",
            "universal music",
            "vevo",
            "spinnin records",
            "monstercat",
            "ncs",
            "nocopyrightsounds",
            "proximity",
            "trap nation",
            "mrsuicidesheep",
        )

        private val RECORD_LABEL_SUFFIX_REGEX = Regex(
            "(?:\\brecords\\b|\\brecordings\\b|\\bmusic\\s+group\\b|\\bentertainment\\b|\\bvevo\\b|\\bofficial\\s+channel\\b|\\btopic\\b)$",
            RegexOption.IGNORE_CASE,
        )

        private val NON_ARTIST_TITLE_PREFIXES = setOf(
            "nightcore",
            "slowed",
            "sped up",
            "speed up",
            "remix",
            "cover",
            "live",
            "acoustic",
            "karaoke",
            "instrumental",
            "mashup",
            "ost",
            "opening",
            "ending",
            "op",
            "ed",
            "amv",
            "mv",
            "lyrics",
            "lyric",
            "official",
        )

        fun isLikelyRecordLabel(name: String): Boolean {
            val clean = name.trim().lowercase().replace(Regex("\\s+"), " ")
            if (clean.isBlank()) return false
            if (clean in RECORD_LABEL_EXACT) return true
            return RECORD_LABEL_SUFFIX_REGEX.containsMatchIn(clean)
        }

        private fun stripLabelCollaborators(artist: String): String {
            val trimmed = artist.trim()
            if (trimmed.isBlank()) return ""
            val parts = trimmed.split(Regex("\\s*(?:,|&|\\band\\b)\\s*", RegexOption.IGNORE_CASE))
                .map { it.trim() }
                .filter { it.isNotBlank() }
            if (parts.size <= 1) return trimmed
            val nonLabels = parts.filterNot { isLikelyRecordLabel(it) }
            return if (nonLabels.isNotEmpty()) {
                nonLabels.joinToString(" & ")
            } else {
                trimmed
            }
        }

        /**
         * Membersihkan pasangan `(artist, title)` yang berasal dari channel label rekaman
         * (mis. `artist = "SUMERIAN"`, `title = "Bad Omens - Just Pretend"` -> `("Bad Omens", "Just Pretend")`)
         * maupun kolaborasi label terbalik (`"Thriller Records & Catch Your Breath"` -> `"Catch Your Breath"`),
         * sambil menjaga prefix varian seperti `"Nightcore - ..."` tetap utuh.
         */
        fun cleanLabelArtistAndTitle(artist: String, title: String): Pair<String, String> {
            val rawArtist = artist.trim()
            val rawTitle = title.trim()
            val cleanTitleNoNoise = normalizeText(rawTitle)
            val sep = SEPARATOR_REGEX.find(cleanTitleNoNoise)
            if (sep != null) {
                val left = cleanTitleNoNoise.substring(0, sep.range.first).trim()
                val right = cleanTitleNoNoise.substring(sep.range.last + 1).trim()
                val leftLower = left.lowercase()
                val leftIsRealArtist = left.length >= 2 &&
                    right.length >= 2 &&
                    leftLower !in NON_ARTIST_TITLE_PREFIXES &&
                    NON_ARTIST_TITLE_PREFIXES.none { leftLower.startsWith("$it ") }
                if (leftIsRealArtist && (rawArtist.isBlank() || isLikelyRecordLabel(rawArtist))) {
                    return left to right
                }
            }
            val cleanedArtist = stripLabelCollaborators(rawArtist)
            val strippedTitle = stripLeadingArtistFromTitle(cleanedArtist, rawTitle)
            return cleanedArtist to strippedTitle
        }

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
            var (effArtist, effTitle) = cleanLabelArtistAndTitle(artist, title)
            // Tangani juga kasus judul YouTube reguler "<Band> - <Judul>" dengan channel uploader
            // yang berbeda dari <Band> (walaupun channel bukan nama label generik)
            val cleanNormTitle = normalizeText(effTitle)
            val sep = SEPARATOR_REGEX.find(cleanNormTitle)
            if (sep != null) {
                val left = cleanNormTitle.substring(0, sep.range.first).trim()
                val right = cleanNormTitle.substring(sep.range.last + 1).trim()
                val leftLower = left.lowercase()
                val leftNorm = cleanPart(left)
                val artistNorm = cleanPart(effArtist)
                val isStylePrefix = leftLower in NON_ARTIST_TITLE_PREFIXES ||
                    NON_ARTIST_TITLE_PREFIXES.any { leftLower.startsWith("$it ") }
                if (!isStylePrefix && leftNorm.length >= 2 && right.length >= 2 &&
                    (artistNorm.isBlank() || (!artistNorm.contains(leftNorm) && !leftNorm.contains(artistNorm)))
                ) {
                    effArtist = left
                    effTitle = right
                }
            }
            return cleanPart(effArtist) to cleanPart(effTitle)
        }

        fun primaryArtistKey(artist: String): String {
            val withoutLabels = stripLabelCollaborators(artist)
            val parts = withoutLabels.split(Regex("\\s*(?:,|&|feat\\.?|ft\\.?|with)\\s*", RegexOption.IGNORE_CASE))
                .map { it.lowercase().replace(Regex("[^a-z0-9]+"), "") }
                .filter { it.isNotBlank() }
            return parts.firstOrNull().orEmpty()
        }

        fun effectiveArtistKey(artist: String, title: String): String {
            val (canonArtist, _) = cleanLabelArtistAndTitle(artist, title)
            return primaryArtistKey(canonArtist)
        }

        fun isLiveShowOrEvent(candidateText: String, seedContext: String = ""): Boolean {
            val lowerTitle = candidateText.lowercase()
            val lowerSeed = seedContext.lowercase()
            val userAskedLive = listOf("live", "concert", "konser", "tour", "unplugged", "session", "fancam", "festival")
                .any { lowerSeed.contains(it) }
            if (userAskedLive) return false

            if (LIVE_BADGE_REGEX.containsMatchIn(lowerTitle)) return true
            return LIVE_EVENT_KEYWORDS.any { kw ->
                Regex("\\b${Regex.escape(kw)}\\b").containsMatchIn(lowerTitle) && !lowerSeed.contains(kw)
            }
        }

        /**
         * Filter ketat khusus untuk membuang berkas non-lagu (karaoke, vocals removed, 1 hour loop, dll.)
         * tanpa menghapus lagu/album resmi yang kebetulan mengandung kata "live", "encore", atau "festival".
         */
        fun isHardCatalogJunk(candidateTitle: String, seedContext: String = ""): Boolean {
            val lowerTitle = candidateTitle.lowercase()
            val lowerSeed = seedContext.lowercase()
            return HARD_CATALOG_JUNK_KEYWORDS.any { kw ->
                Regex("\\b${Regex.escape(kw)}\\b").containsMatchIn(lowerTitle) && !lowerSeed.contains(kw)
            }
        }

        fun isJunkVersion(candidateTitle: String, seedContext: String = ""): Boolean {
            if (isLiveShowOrEvent(candidateTitle, seedContext)) return true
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

                if (YT_URL_REGEX.matches(cleanedChunk) || TIKTOK_URL_REGEX.matches(cleanedChunk)) {
                    result.add(cleanedChunk)
                    continue
                }

                if (cleanedChunk.contains(',')) {
                    val commaParts = cleanedChunk.split(',').map { it.replace(LEADING_BULLET_REGEX, "").trim() }
                        .filter { it.isNotBlank() }
                    val partsWithArtistTitleSep = commaParts.count { SEPARATOR_REGEX.containsMatchIn(it) }
                    val partsWithUrl = commaParts.count { extractSupportedMediaUrl(it) != null }
                    val shouldSplitComma = partsWithArtistTitleSep >= 2 ||
                        partsWithUrl >= 1 ||
                        (!hasSeparatorAnywhere && commaParts.size >= 2 && commaParts.all { it.length >= 3 })
                    if (shouldSplitComma) {
                        commaParts.forEach { part ->
                            val extractedUrl = extractSupportedMediaUrl(part)
                            if (extractedUrl != null) {
                                result.add(extractedUrl)
                            } else {
                                val norm = normalizeText(part)
                                if (norm.isNotBlank()) result.add(norm)
                            }
                        }
                        continue
                    }
                }

                val embeddedUrl = extractSupportedMediaUrl(cleanedChunk)
                if (embeddedUrl != null) {
                    result.add(embeddedUrl)
                    continue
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
         * sinyal selera implisit (boosted/penalized artists), batas per artis, dan artist cooldown
         * yang dapat dilanjutkan lintas refill melalui [initialRecentArtists].
         */
        fun curateCandidates(
            seeds: List<MusicSeed>,
            candidates: List<RadioCandidateTrack>,
            excludeKeys: Set<Pair<String, String>> = emptySet(),
            dislikedArtists: Set<String> = emptySet(),
            limit: Int = 20,
            artistCooldown: Int = 3,
            maxPerArtist: Int = 2,
            initialRecentArtists: List<String> = emptyList(),
            seedArtistMaxPerArtist: Int = maxPerArtist,
            boostedArtists: Set<String> = emptySet(),
            penalizedArtists: Set<String> = emptySet(),
            relaxedVariantFilter: Boolean = false,
        ): List<RadioCandidateTrack> {
            val blockedKeys = excludeKeys.toMutableSet()
            val seedArtistKeys = mutableSetOf<String>()
            seeds.forEach { seed ->
                if (seed.artist.isNotBlank() && seed.title.isNotBlank()) {
                    blockedKeys.add(normalizeForDedupe(seed.artist, seed.title))
                }
                val sKey = effectiveArtistKey(seed.artist, seed.title)
                if (sKey.isNotBlank()) seedArtistKeys.add(sKey)
            }
            val dislikedKeys = dislikedArtists.map { primaryArtistKey(it) }.filter { it.isNotBlank() }.toSet()
            val boostedKeys = boostedArtists.map { primaryArtistKey(it) }.filter { it.isNotBlank() }.toSet()
            val penalizedKeys = penalizedArtists.map { primaryArtistKey(it) }.filter { it.isNotBlank() }.toSet()
            val seedContext = seeds.joinToString(" ") { "${it.artist} ${it.title} ${it.originalQuery}" }

            val merged = LinkedHashMap<Pair<String, String>, RadioCandidateTrack>()
            for (cand in candidates) {
                val (cleanArtist, rawCleanTitle) = cleanLabelArtistAndTitle(cand.artist, cand.title)
                val cleanTitle = normalizeText(rawCleanTitle)
                if (cleanTitle.isBlank()) continue
                if (relaxedVariantFilter) {
                    if (isHardCatalogJunk(cleanTitle, seedContext) || isLiveShowOrEvent(cleanTitle, seedContext)) continue
                } else {
                    if (isJunkVersion(cleanTitle, seedContext)) continue
                }
                val aKey = primaryArtistKey(cleanArtist)
                if (aKey.isBlank() || aKey in dislikedKeys) continue
                val dedupeKey = normalizeForDedupe(cleanArtist, cleanTitle)
                if (dedupeKey.first.isBlank() || dedupeKey.second.isBlank() || dedupeKey in blockedKeys) continue

                var adjustedScore = cand.score
                if (aKey in boostedKeys) adjustedScore += 6.5
                if (aKey in penalizedKeys) adjustedScore -= 18.0
                if (relaxedVariantFilter && isJunkVersion(cleanTitle, seedContext)) {
                    adjustedScore -= 12.0
                }

                val existing = merged[dedupeKey]
                if (existing == null) {
                    merged[dedupeKey] = cand.copy(
                        artist = cleanArtist.ifBlank { cand.artist },
                        title = cleanTitle,
                        score = adjustedScore,
                    )
                } else {
                    val boostedScore = max(existing.score, adjustedScore) + 15.0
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
            val recentArtists = initialRecentArtists
                .map { primaryArtistKey(it) }
                .filter { it.isNotBlank() }
                .toMutableList()

            fun maxAllowedForArtist(aKey: String): Int {
                return if (aKey in seedArtistKeys) maxOf(maxPerArtist, seedArtistMaxPerArtist) else maxPerArtist
            }

            while (selected.size < limit && pool.isNotEmpty()) {
                var pickedIdx = -1
                for (i in pool.indices) {
                    val cand = pool[i]
                    val aKey = primaryArtistKey(cand.artist)
                    if ((artistCounts[aKey] ?: 0) >= maxAllowedForArtist(aKey)) continue
                    val inCooldown = artistCooldown > 0 && recentArtists.takeLast(artistCooldown).contains(aKey)
                    if (inCooldown) continue
                    pickedIdx = i
                    break
                }

                if (pickedIdx == -1) {
                    for (i in pool.indices) {
                        val aKey = primaryArtistKey(pool[i].artist)
                        if ((artistCounts[aKey] ?: 0) < maxAllowedForArtist(aKey)) {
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
     * Menghasilkan daftar rekomendasi radio/playlist beserta token sesi YouTube Music
     * (`continuationToken`, `playlistId`, `visitorData`, `relatedBrowseId`) agar refill
     * Infinite Radio tetap berada dalam satu sesi koheren tanpa drift.
     */
    suspend fun generateRadioWithSession(
        rawSeeds: List<String>,
        localHistory: List<DownloadHistoryEntity> = emptyList(),
        excludeTrackKeys: Set<Pair<String, String>> = emptySet(),
        dislikedArtists: Set<String> = emptySet(),
        limit: Int = 15,
        artistCooldown: Int = 3,
        maxPerArtist: Int = 2,
        resolveYouTubeLinks: Boolean = true,
        seedVideoIds: List<String> = emptyList(),
        excludeVideoIds: Set<String> = emptySet(),
        mood: RadioMood = RadioMood.NORMAL,
        continuationToken: String? = null,
        playlistId: String? = null,
        visitorData: String? = null,
        relatedBrowseId: String? = null,
        initialRecentArtists: List<String> = emptyList(),
        boostedArtists: Set<String> = emptySet(),
        penalizedArtists: Set<String> = emptySet(),
    ): RadioGenerationResult = withContext(Dispatchers.IO) {
        if (rawSeeds.isEmpty() && seedVideoIds.isEmpty() && continuationToken.isNullOrBlank()) {
            return@withContext RadioGenerationResult(emptyList())
        }

        val parsedSeeds = rawSeeds.map { parseSeedText(it) }
        val resolvedSeeds = mutableListOf<MusicSeed>()
        val candidates = mutableListOf<RadioCandidateTrack>()
        val blockedVideoIds = mutableSetOf<String>()
        excludeVideoIds.mapNotNull { normalizeVideoId(it) }.forEach { blockedVideoIds.add(it) }

        val targetSeedVideoIds = linkedSetOf<String>()
        seedVideoIds.mapNotNull { normalizeVideoId(it) }.forEach { vid ->
            targetSeedVideoIds.add(vid)
            blockedVideoIds.add(vid)
        }
        rawSeeds.forEach { raw ->
            YouTubeScraper.extractVideoId(raw)?.let { vid ->
                targetSeedVideoIds.add(vid)
                blockedVideoIds.add(vid)
            }
        }

        // Jika belum ada videoId (mis. input seed berupa teks bebas atau judul sound TikTok), cari 1 videoId utama
        if (targetSeedVideoIds.isEmpty() && continuationToken.isNullOrBlank() && parsedSeeds.isNotEmpty()) {
            val firstQuery = parsedSeeds.first().originalQuery
            val isVariantSeed = LrcParser.isSpeedAlteredVariant(firstQuery, "")
            val mode = if (isVariantSeed) MusicSearchMode.YOUTUBE_GENERAL else MusicSearchMode.YOUTUBE_MUSIC
            val ytHit = searchClient.searchSongs(firstQuery, limit = 1, mode = mode).firstOrNull()
            if (ytHit != null) {
                normalizeVideoId(ytHit.videoId)?.let { vid ->
                    targetSeedVideoIds.add(vid)
                    blockedVideoIds.add(vid)
                }
                resolvedSeeds.add(
                    MusicSeed(
                        artist = ytHit.artist.ifBlank { parsedSeeds.first().artist },
                        title = ytHit.title.ifBlank { parsedSeeds.first().title },
                        originalQuery = firstQuery,
                    )
                )
            }
        }

        if (resolvedSeeds.isEmpty()) {
            resolvedSeeds.addAll(parsedSeeds)
        }

        var nextContinuationToken: String? = null
        var activePlaylistId: String? = playlistId
        var activeVisitorData: String? = visitorData
        var activeRelatedBrowseId: String? = relatedBrowseId

        val radioFetchLimit = maxOf(limit * 2, 28)

        // Layer 1A: Lanjutkan sesi RDAMVM aktif via continuationToken (tanpa radio drift)
        if (!continuationToken.isNullOrBlank()) {
            val contPage = try {
                searchClient.fetchYouTubeMusicRadioPage(
                    videoId = targetSeedVideoIds.firstOrNull().orEmpty(),
                    limit = radioFetchLimit,
                    mood = mood,
                    continuationToken = continuationToken,
                    playlistId = playlistId,
                    visitorData = activeVisitorData,
                )
            } catch (_: Exception) {
                MusicSearchClient.YtMusicRadioPage(emptyList())
            }
            nextContinuationToken = contPage.continuationToken
            activePlaylistId = contPage.playlistId ?: activePlaylistId
            activeVisitorData = contPage.visitorData ?: activeVisitorData
            activeRelatedBrowseId = contPage.relatedBrowseId ?: activeRelatedBrowseId
            contPage.tracks.forEachIndexed { rankIdx, item ->
                if (item.videoId in blockedVideoIds) return@forEachIndexed
                val baseScore = (94.0 - rankIdx * 0.65).coerceAtLeast(48.0)
                candidates.add(
                    RadioCandidateTrack(
                        artist = item.artist.ifBlank { "YouTube" },
                        title = item.title,
                        score = baseScore,
                        source = "YouTube Radio",
                        durationSec = item.durationSec,
                        watchUrl = item.watchUrl,
                        thumbnailUrl = item.thumbnailUrl,
                    )
                )
            }
        }

        // Layer 1B: Native YouTube Music Radio / Automix (`RDAMVM` -> `RD` -> Related) berbasis seed videoId
        if (candidates.size < limit) {
            for ((seedIdx, vid) in targetSeedVideoIds.take(2).withIndex()) {
                val page = try {
                    searchClient.fetchYouTubeMusicRadioPage(
                        videoId = vid,
                        limit = radioFetchLimit,
                        mood = mood,
                        visitorData = activeVisitorData,
                    )
                } catch (_: Exception) {
                    MusicSearchClient.YtMusicRadioPage(emptyList())
                }
                if (seedIdx == 0) {
                    if (nextContinuationToken.isNullOrBlank()) nextContinuationToken = page.continuationToken
                    activePlaylistId = page.playlistId ?: activePlaylistId
                    activeVisitorData = page.visitorData ?: activeVisitorData
                    activeRelatedBrowseId = page.relatedBrowseId ?: activeRelatedBrowseId
                }
                page.tracks.forEachIndexed { rankIdx, item ->
                    if (item.videoId in blockedVideoIds) return@forEachIndexed
                    val baseScore = (92.0 - seedIdx * 4.0 - rankIdx * 0.65).coerceAtLeast(45.0)
                    candidates.add(
                        RadioCandidateTrack(
                            artist = item.artist.ifBlank { "YouTube" },
                            title = item.title,
                            score = baseScore,
                            source = "YouTube Radio",
                            durationSec = item.durationSec,
                            watchUrl = item.watchUrl,
                            thumbnailUrl = item.thumbnailUrl,
                        )
                    )
                }
            }
        }

        // Layer 1C: Tab "Related" YouTube Music (`MPTRt_...`) sebagai pengaya autentik untuk Discover/Deep Cuts atau jika kandidat masih tipis
        val wantRelatedBoost = !activeRelatedBrowseId.isNullOrBlank() &&
            (candidates.size < limit + 4 || mood == RadioMood.DISCOVER || mood == RadioMood.DEEP_CUTS)
        if (wantRelatedBoost) {
            val relatedTracks = try {
                searchClient.fetchYouTubeMusicRelated(
                    browseId = activeRelatedBrowseId.orEmpty(),
                    limit = maxOf(limit, 15),
                    visitorData = activeVisitorData,
                )
            } catch (_: Exception) {
                emptyList()
            }
            val relatedBase = if (mood == RadioMood.DISCOVER || mood == RadioMood.DEEP_CUTS) 90.0 else 84.0
            relatedTracks.forEachIndexed { rankIdx, item ->
                if (item.videoId in blockedVideoIds) return@forEachIndexed
                candidates.add(
                    RadioCandidateTrack(
                        artist = item.artist.ifBlank { "YouTube" },
                        title = item.title,
                        score = (relatedBase - rankIdx * 0.8).coerceAtLeast(46.0),
                        source = "YouTube Related",
                        durationSec = item.durationSec,
                        watchUrl = item.watchUrl,
                        thumbnailUrl = item.thumbnailUrl,
                    )
                )
            }
        }

        val effectiveBoosted = buildSet {
            addAll(boostedArtists)
            addAll(MusicRadioRepository.getLikedArtistKeys())
            addAll(MusicRadioRepository.sessionCompletedArtists.value)
            localHistory.asSequence()
                .filter { it.status == "COMPLETED" && !it.isVideo }
                .take(40)
                .map { parseSeedText(it.fileName).artist }
                .map { primaryArtistKey(it) }
                .filter { it.isNotBlank() }
                .forEach { add(it) }
        }
        val effectivePenalized = buildSet {
            addAll(penalizedArtists)
            addAll(MusicRadioRepository.sessionSkippedArtists.value)
        }
        val effectiveMaxPerArtist = when (mood) {
            RadioMood.FAMILIAR -> maxOf(maxPerArtist, 3)
            RadioMood.DISCOVER, RadioMood.DEEP_CUTS -> minOf(maxPerArtist, 2)
            else -> maxPerArtist
        }
        val seedArtistCap = when (mood) {
            RadioMood.FAMILIAR -> maxOf(effectiveMaxPerArtist, 4)
            RadioMood.NORMAL, RadioMood.POPULAR -> maxOf(effectiveMaxPerArtist, 3)
            RadioMood.DISCOVER, RadioMood.DEEP_CUTS -> maxPerArtist
        }
        val relaxedVariants = mood == RadioMood.DISCOVER || mood == RadioMood.DEEP_CUTS ||
            candidates.any { it.source.startsWith("YouTube") }

        var curated = curateCandidates(
            seeds = resolvedSeeds,
            candidates = candidates,
            excludeKeys = excludeTrackKeys,
            dislikedArtists = dislikedArtists,
            limit = limit,
            artistCooldown = artistCooldown,
            maxPerArtist = effectiveMaxPerArtist,
            initialRecentArtists = initialRecentArtists,
            seedArtistMaxPerArtist = seedArtistCap,
            boostedArtists = effectiveBoosted,
            penalizedArtists = effectivePenalized,
            relaxedVariantFilter = relaxedVariants,
        )

        // Layer 2 (Fallback / Pengaya): ListenBrainz + Deezer tervalidasi ketat jika Layer 1 masih kurang
        val combinedSeedText = resolvedSeeds.joinToString(" ") { "${it.artist} ${it.title} ${it.originalQuery}" }
        val isVariantMode = LrcParser.isSpeedAlteredVariant(combinedSeedText, "")
        if (curated.size < limit && !isVariantMode && parsedSeeds.isNotEmpty()) {
            val seenDeezerArtists = mutableSetOf<Long>()
            for ((idx, initialSeed) in parsedSeeds.take(2).withIndex()) {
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

            curated = curateCandidates(
                seeds = resolvedSeeds,
                candidates = candidates,
                excludeKeys = excludeTrackKeys,
                dislikedArtists = dislikedArtists,
                limit = limit,
                artistCooldown = artistCooldown,
                maxPerArtist = effectiveMaxPerArtist,
                initialRecentArtists = initialRecentArtists,
                seedArtistMaxPerArtist = seedArtistCap,
                boostedArtists = effectiveBoosted,
                penalizedArtists = effectivePenalized,
                relaxedVariantFilter = relaxedVariants,
            )
        }

        val items = curated.mapNotNull { track ->
            val localMatch = findLocalHistoryMatch(track.artist, track.title, localHistory)
            if (localMatch != null && !localMatch.mediaUri.isNullOrBlank()) {
                AudioQueueItem(
                    title = track.title,
                    artist = track.artist,
                    sourceUrl = localMatch.sourceUrl ?: localMatch.mediaUri,
                    localUri = localMatch.mediaUri,
                    durationSec = track.durationSec,
                    thumbnailUrl = localMatch.thumbnailUri ?: track.thumbnailUrl,
                    reasonLabel = AppStrings.get(R.string.music_source_local_origin, "Local • %s", track.source),
                )
            } else if (!track.watchUrl.isNullOrBlank()) {
                AudioQueueItem(
                    title = track.title,
                    artist = track.artist,
                    sourceUrl = track.watchUrl,
                    localUri = null,
                    durationSec = track.durationSec,
                    thumbnailUrl = track.thumbnailUrl,
                    reasonLabel = track.source,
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

        RadioGenerationResult(
            tracks = items,
            continuationToken = nextContinuationToken,
            playlistId = activePlaylistId,
            visitorData = activeVisitorData,
            relatedBrowseId = activeRelatedBrowseId,
        )
    }

    /**
     * Menghasilkan daftar rekomendasi radio/playlist dengan prioritas:
     * 1. Native YouTube Music Automix / YouTube Mix (`RDAMVM`/`RD` + Related) berbasis `videoId` asli.
     * 2. Pengaya/fallback ListenBrainz & Deezer dengan validasi ketat.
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
        seedVideoIds: List<String> = emptyList(),
        excludeVideoIds: Set<String> = emptySet(),
    ): List<AudioQueueItem> = generateRadioWithSession(
        rawSeeds = rawSeeds,
        localHistory = localHistory,
        excludeTrackKeys = excludeTrackKeys,
        dislikedArtists = dislikedArtists,
        limit = limit,
        artistCooldown = artistCooldown,
        maxPerArtist = maxPerArtist,
        resolveYouTubeLinks = resolveYouTubeLinks,
        seedVideoIds = seedVideoIds,
        excludeVideoIds = excludeVideoIds,
    ).tracks

    private fun normalizeVideoId(raw: String): String? {
        val trimmed = raw.trim()
        if (trimmed.length == 11 && trimmed.all { it.isLetterOrDigit() || it == '_' || it == '-' }) {
            return trimmed
        }
        return YouTubeScraper.extractVideoId(trimmed)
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
            if (TIKTOK_URL_REGEX.matches(query)) {
                val localByUrl = findLocalHistoryMatchByUrl(query, localHistory)
                val meta = tikTokScraper.extractAudioMetadata(query).getOrNull()
                if (meta != null || localByUrl != null) {
                    val artist = meta?.artist.orEmpty().ifBlank { "TikTok" }
                    val title = meta?.title.orEmpty().ifBlank { localByUrl?.fileName ?: query }
                    out.add(
                        AudioQueueItem(
                            title = title,
                            artist = artist,
                            sourceUrl = query,
                            localUri = localByUrl?.mediaUri,
                            durationSec = meta?.durationSec,
                            thumbnailUrl = meta?.thumbnailUrl ?: localByUrl?.thumbnailUri,
                            reasonLabel = if (localByUrl != null) AppStrings.get(R.string.music_source_local, "Local") else "TikTok Audio",
                        )
                    )
                }
                continue
            }

            if (YT_URL_REGEX.matches(query)) {
                if (YouTubeScraper.isCollectionUrl(query)) {
                    val expanded = youTubeScraper.expandCollection(
                        url = query,
                        maxItems = YouTubeScraper.DEFAULT_COLLECTION_ITEM_LIMIT,
                    ).getOrNull()
                    if (expanded != null && expanded.entries.isNotEmpty()) {
                        for (entry in expanded.entries) {
                            val localByUrl = findLocalHistoryMatchByUrl(entry.url, localHistory)
                            val rawUploader = entry.uploader?.removeSuffix(" - Topic")?.trim().orEmpty()
                            val (uploader, cleanTitle) = cleanLabelArtistAndTitle(
                                artist = rawUploader,
                                title = stripLeadingArtistFromTitle(rawUploader, entry.title),
                            )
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
                                    reasonLabel = if (localHit != null) AppStrings.get(R.string.music_source_local, "Local") else "YouTube Playlist",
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
                val rawArtist = meta?.artist.orEmpty()
                val rawTitle = meta?.title?.let { stripLeadingArtistFromTitle(rawArtist, it) } ?: query
                val (metaArtist, metaTitle) = if (meta != null) {
                    cleanLabelArtistAndTitle(rawArtist, rawTitle)
                } else {
                    rawArtist to rawTitle
                }
                out.add(
                    AudioQueueItem(
                        title = metaTitle,
                        artist = metaArtist,
                        sourceUrl = meta?.watchUrl ?: query,
                        localUri = localHit?.mediaUri,
                        thumbnailUrl = meta?.thumbnailUrl ?: localHit?.thumbnailUri,
                        reasonLabel = if (localHit != null) AppStrings.get(R.string.music_source_local, "Local") else "YouTube URL",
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
                        reasonLabel = AppStrings.get(R.string.music_source_local, "Local"),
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
                        localAfterYtm != null -> AppStrings.get(R.string.music_source_local, "Local")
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
            selectMatchingDeezerSeed(data, artist = artist, title = title)
        } catch (_: Exception) {
            null
        }
    }

    /**
     * Memilih kandidat Deezer yang benar-benar cocok dengan judul & artis seed.
     * Tidak pernah fallback ke `data[0]` secara membabi buta agar radio tidak kemasukan artis acak.
     */
    internal fun selectMatchingDeezerSeed(
        data: JSONArray,
        artist: String,
        title: String,
    ): DeezerSeedInfo? {
        if (data.length() == 0) return null
        val (targetArtistNorm, targetTitleNorm) = normalizeForDedupe(artist, title)
        if (targetTitleNorm.isBlank()) return null
        val targetArtistPrimary = primaryArtistKey(artist)
        val targetTitleTokens = normalizeText(title)
            .lowercase()
            .split(Regex("[^a-z0-9]+"))
            .filter { it.length >= 2 }

        var bestItem: JSONObject? = null
        var bestScore = Int.MIN_VALUE

        for (i in 0 until data.length()) {
            val item = data.optJSONObject(i) ?: continue
            val itemArtist = item.optJSONObject("artist")?.optString("name").orEmpty()
            val itemTitle = item.optString("title_short").ifBlank { item.optString("title") }
            val (candArtistNorm, candTitleNorm) = normalizeForDedupe(itemArtist, itemTitle)
            if (candTitleNorm.isBlank() || candArtistNorm.isBlank()) continue

            val titleExact = candTitleNorm == targetTitleNorm
            val titleContains = candTitleNorm.contains(targetTitleNorm) || targetTitleNorm.contains(candTitleNorm)
            val candTitleTokens = normalizeText(itemTitle)
                .lowercase()
                .split(Regex("[^a-z0-9]+"))
                .filter { it.length >= 2 }
            val tokenOverlap = if (targetTitleTokens.isNotEmpty() && candTitleTokens.isNotEmpty()) {
                val matched = targetTitleTokens.count { t -> candTitleTokens.any { it == t } }
                matched.toFloat() / targetTitleTokens.size.toFloat()
            } else 0f

            val titleOk = titleExact || titleContains || tokenOverlap >= 0.70f
            if (!titleOk) continue

            val candArtistPrimary = primaryArtistKey(itemArtist)
            val artistOk = if (targetArtistNorm.isBlank()) {
                titleExact || tokenOverlap >= 0.90f
            } else {
                candArtistNorm == targetArtistNorm ||
                    candArtistPrimary == targetArtistPrimary ||
                    (targetArtistPrimary.length >= 3 && (candArtistPrimary.contains(targetArtistPrimary) || targetArtistPrimary.contains(candArtistPrimary)))
            }
            if (!artistOk) continue

            var score = 0
            if (titleExact) score += 100
            else if (titleContains) score += 60
            else score += (tokenOverlap * 50).toInt()
            if (candArtistPrimary == targetArtistPrimary && targetArtistPrimary.isNotBlank()) score += 80
            else if (targetArtistNorm.isNotBlank()) score += 40
            score -= i * 2

            if (score > bestScore) {
                bestScore = score
                bestItem = item
            }
        }

        val chosen = bestItem ?: return null
        val artistObj = chosen.optJSONObject("artist") ?: return null
        return DeezerSeedInfo(
            trackId = chosen.optLong("id"),
            artistId = artistObj.optLong("id"),
            artist = artistObj.optString("name"),
            title = chosen.optString("title_short").ifBlank { chosen.optString("title") },
            durationSec = chosen.optInt("duration", 0).takeIf { it > 0 },
            isrc = chosen.optString("isrc").takeIf { it.isNotBlank() },
            thumbnailUrl = extractDeezerCoverUrl(chosen),
        )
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
