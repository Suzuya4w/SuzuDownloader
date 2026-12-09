package com.suzu.downloader.music

import com.suzu.downloader.data.model.stripLeadingArtistFromTitle
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.abs

enum class LyricsSyncWarning {
    REMIX_OR_ALTERNATE_VERSION,
    DURATION_MISMATCH,
}

data class LyricLine(
    val timeMs: Long,
    val text: String,
)

data class TrackLyrics(
    val lines: List<LyricLine>,
    val plainText: String,
    val isSynced: Boolean,
    val sourceLabel: String = "LRCLIB",
    val matchedTitle: String = "",
    val matchedArtist: String = "",
    val matchedAlbum: String = "",
    val matchedDurationSec: Int? = null,
    val syncWarning: LyricsSyncWarning? = null,
    val candidateId: String = "",
)

data class CleanedLyricsQuery(
    val title: String,
    val artist: String,
)

/**
 * Parser format LRC (`[mm:ss.xx]`, `[mm:ss.xxx]`, multi-timestamp per baris, serta tag `[offset:]`)
 * dan utilitas pembersihan judul/artis YouTube agar cocok dengan database lirik LRCLIB.
 */
object LrcParser {

    private val TIMESTAMP_TAG_REGEX = Regex("\\[(\\d{1,3}):(\\d{2})(?:[.:](\\d{1,3}))?\\]")
    private val OFFSET_TAG_REGEX = Regex("^\\[offset:\\s*([+-]?\\d+)\\s*]$", RegexOption.IGNORE_CASE)
    private val METADATA_TAG_REGEX = Regex("^\\[[a-zA-Z]{1,10}:.*]$")
    private val FILE_EXT_REGEX = Regex("\\.(?:mp3|m4a|flac|ogg|opus|wav|aac|mp4|webm|mkv)$", RegexOption.IGNORE_CASE)
    private val TOPIC_SUFFIX_REGEX = Regex("\\s*-\\s*Topic$", RegexOption.IGNORE_CASE)
    private val FEAT_TAIL_REGEX = Regex("\\s*[(\\[]?(?:feat\\.?|ft\\.?|featuring)\\b[^)\\]]*[)\\]]?", RegexOption.IGNORE_CASE)
    private val PAREN_NOISE_REGEX = Regex("\\((?:[^)]*(?:official|audio|video|lyric|visualizer|hd|4k|hq|remaster|version|live)[^)]*)\\)", RegexOption.IGNORE_CASE)
    private val BRACKET_NOISE_REGEX = Regex("\\[(?:[^\\]]*(?:official|audio|video|lyric|visualizer|hd|4k|hq|remaster|version|live)[^\\]]*)\\]", RegexOption.IGNORE_CASE)
    private val VARIANT_PREFIX_REGEX = Regex(
        "^(?:\\[[^\\]]+\\]\\s*|\\([^)]+\\)\\s*)*(?:nightcore|slowed(?:\\s*[+&]\\s*reverb)?|sped\\s*up|speed\\s*up|8d(?:\\s*audio)?|bass\\s*boosted|lo[-\\s]?fi|remix|mashup|cover|tiktok)\\s*(?:[-–—:|/]+\\s*)+",
        RegexOption.IGNORE_CASE,
    )
    private val VARIANT_TAG_IN_BRACKETS_REGEX = Regex(
        "[(\\[](?:[^)\\]]*(?:nightcore|slowed|sped\\s*up|speed\\s*up|reverb|8d|bass\\s*boosted|remix|mashup|cover|karaoke|tiktok|male|female|switched|pitched|edit|mix)[^)\\]]*)[)\\]]",
        RegexOption.IGNORE_CASE,
    )
    private val VARIANT_TAIL_REGEX = Regex(
        "\\s*(?:[-–—|/]\\s*)?(?:nightcore|slowed(?:\\s*[+&]\\s*reverb)?|sped\\s*up|speed\\s*up|reverb|8d\\s*audio|bass\\s*boosted|tiktok\\s*version)\\s*$",
        RegexOption.IGNORE_CASE,
    )
    private val REUPLOADER_ARTIST_KEYWORDS = listOf(
        "nightcore",
        "lyrics",
        "lyric",
        "slowed",
        "sped up",
        "speed up",
        "reverb",
        "7clouds",
        "vibe music",
        "syrebralvibes",
        "taj tracks",
        "unique vibes",
        "8d audio",
        "8d tunes",
        "bass boosted",
        "trap nation",
        "cloudkid",
        "xkite",
        "karaoke",
    )
    private val NON_OFFICIAL_VARIANT_KEYWORDS = listOf(
        "remix",
        "dubstep",
        "mashup",
        "nightcore",
        "slowed",
        "sped up",
        "speed up",
        "reverb",
        "bootleg",
        "phonk",
        "hardstyle",
        "8d audio",
        "8d",
        "lofi",
        "lo-fi",
        "vip mix",
        "cover",
        "karaoke",
        "instrumental",
        "live",
        "acoustic",
    )

    fun parse(rawLrc: String): List<LyricLine> {
        if (rawLrc.isBlank()) return emptyList()
        var globalOffsetMs = 0L
        val parsed = mutableListOf<LyricLine>()

        for (rawLine in rawLrc.lineSequence()) {
            val trimmed = rawLine.trim()
            if (trimmed.isEmpty()) continue

            val offsetMatch = OFFSET_TAG_REGEX.matchEntire(trimmed)
            if (offsetMatch != null) {
                globalOffsetMs = offsetMatch.groupValues[1].toLongOrNull() ?: 0L
                continue
            }

            val timestampMatches = TIMESTAMP_TAG_REGEX.findAll(trimmed).toList()
            if (timestampMatches.isEmpty()) {
                if (METADATA_TAG_REGEX.matches(trimmed)) continue
                continue
            }

            val lyricText = TIMESTAMP_TAG_REGEX.replace(trimmed, "").trim()
            if (lyricText.isBlank()) continue

            for (match in timestampMatches) {
                val minutes = match.groupValues[1].toLongOrNull() ?: continue
                val seconds = match.groupValues[2].toLongOrNull() ?: continue
                val fracRaw = match.groupValues[3]
                val millis = when (fracRaw.length) {
                    0 -> 0L
                    1 -> (fracRaw.toLongOrNull() ?: 0L) * 100L
                    2 -> (fracRaw.toLongOrNull() ?: 0L) * 10L
                    else -> fracRaw.take(3).toLongOrNull() ?: 0L
                }
                // Standar LRC: [offset:+500] memajukan lirik 500ms lebih awal (mengurangi timestamp baris)
                val timeMs = (minutes * 60_000L + seconds * 1_000L + millis - globalOffsetMs).coerceAtLeast(0L)
                parsed.add(LyricLine(timeMs = timeMs, text = lyricText))
            }
        }

        return parsed.sortedBy { it.timeMs }
    }

    fun parsePlainText(rawPlain: String): List<LyricLine> {
        if (rawPlain.isBlank()) return emptyList()
        return rawPlain.lineSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .map { LyricLine(timeMs = 0L, text = it) }
            .toList()
    }

    /**
     * Mengembalikan indeks baris lirik yang sedang aktif untuk [positionMs] + [offsetMs],
     * atau `-1` jika pemutaran masih sebelum baris pertama.
     */
    fun findActiveLineIndex(
        lines: List<LyricLine>,
        positionMs: Long,
        offsetMs: Long = 0L,
    ): Int {
        if (lines.isEmpty()) return -1
        val target = (positionMs + offsetMs).coerceAtLeast(0L)
        if (target < lines[0].timeMs) return -1

        var low = 0
        var high = lines.lastIndex
        var ans = 0
        while (low <= high) {
            val mid = (low + high) ushr 1
            if (lines[mid].timeMs <= target) {
                ans = mid
                low = mid + 1
            } else {
                high = mid - 1
            }
        }
        return ans
    }

    fun cleanTrackQuery(rawTitle: String, rawArtist: String): CleanedLyricsQuery {
        var artist = rawArtist
            .replace(TOPIC_SUFFIX_REGEX, "")
            .replace("VEVO", "", ignoreCase = false)
            .trim()

        var title = SmartRadioEngine.normalizeText(rawTitle.replace(FILE_EXT_REGEX, ""))
            .replace(PAREN_NOISE_REGEX, "")
            .replace(BRACKET_NOISE_REGEX, "")
            .replace(Regex("\\s+"), " ")
            .trim()

        if (artist.isBlank()) {
            val seed = SmartRadioEngine.parseSeedText(title)
            if (seed.artist.isNotBlank() && seed.title.isNotBlank()) {
                artist = seed.artist.replace(TOPIC_SUFFIX_REGEX, "").trim()
                title = seed.title
            }
        } else {
            title = stripLeadingArtistFromTitle(artist, title)
        }

        title = title.replace(FEAT_TAIL_REGEX, "").replace(Regex("\\s+"), " ").trim(' ', '-', '–', '—')
        artist = artist.replace(FEAT_TAIL_REGEX, "").replace(Regex("\\s+"), " ").trim(' ', '-', '–', '—')

        return CleanedLyricsQuery(title = title, artist = artist)
    }

    /**
     * Menghasilkan query fallback untuk lagu varian/re-uploader (mis. `Nightcore - Phoenix (Lyrics)`
     * oleh channel `Nightcore Zodiac`) dengan mengupas label varian & nama channel re-uploader
     * agar lirik lagu aslinya tetap bisa ditemukan di LRCLIB.
     */
    fun extractVariantFallbackQuery(rawTitle: String, rawArtist: String): CleanedLyricsQuery? {
        val baseCleaned = cleanTrackQuery(rawTitle = rawTitle, rawArtist = rawArtist)
        val artistLower = rawArtist.lowercase()
        val isReuploaderArtist = REUPLOADER_ARTIST_KEYWORDS.any { artistLower.contains(it) }

        var strippedTitle = baseCleaned.title
            .replace(VARIANT_TAG_IN_BRACKETS_REGEX, " ")
            .replace(VARIANT_PREFIX_REGEX, "")
            .replace(VARIANT_TAIL_REGEX, "")
            .replace(Regex("\\s+"), " ")
            .trim(' ', '-', '–', '—', '|', ':')

        var extractedArtist = if (isReuploaderArtist) "" else baseCleaned.artist
        if (extractedArtist.isBlank()) {
            val seed = SmartRadioEngine.parseSeedText(strippedTitle)
            if (seed.artist.isNotBlank() && seed.title.isNotBlank()) {
                val seedArtistLower = seed.artist.lowercase()
                if (REUPLOADER_ARTIST_KEYWORDS.none { seedArtistLower.contains(it) }) {
                    extractedArtist = seed.artist.replace(TOPIC_SUFFIX_REGEX, "").trim()
                    strippedTitle = seed.title
                } else {
                    strippedTitle = seed.title
                }
            }
        }

        strippedTitle = strippedTitle
            .replace(FEAT_TAIL_REGEX, "")
            .replace(Regex("\\s+"), " ")
            .trim(' ', '-', '–', '—', '|', ':')

        if (strippedTitle.isBlank()) return null
        val fallback = CleanedLyricsQuery(title = strippedTitle, artist = extractedArtist)
        return if (fallback.title != baseCleaned.title || fallback.artist != baseCleaned.artist) {
            fallback
        } else {
            null
        }
    }

    fun isSpeedAlteredVariant(rawTitle: String, rawArtist: String): Boolean {
        val combined = "$rawTitle $rawArtist".lowercase()
        return listOf("nightcore", "slowed", "sped up", "speed up", "remix", "mashup")
            .any { Regex("\\b${Regex.escape(it)}\\b").containsMatchIn(combined) }
    }

    internal fun parseSingleLrclibJson(jsonObject: JSONObject): TrackLyrics? {
        if (jsonObject.optBoolean("instrumental", false)) return null
        val syncedRaw = jsonObject.optString("syncedLyrics", "").takeIf { it.isNotBlank() && it != "null" }
        val plainRaw = jsonObject.optString("plainLyrics", "").takeIf { it.isNotBlank() && it != "null" }

        val syncedLines = syncedRaw?.let { parse(it) }.orEmpty()
        val matchedTitle = jsonObject.optString("trackName", "").ifBlank { jsonObject.optString("name", "") }
        val matchedArtist = jsonObject.optString("artistName", "")
        val matchedAlbum = jsonObject.optString("albumName", "")
        val candidateId = jsonObject.opt("id")?.toString()?.takeIf { it.isNotBlank() && it != "null" }.orEmpty()
        val matchedDurationSec = jsonObject.optDouble("duration", -1.0)
            .takeIf { it > 0.0 }
            ?.toInt()

        return when {
            syncedLines.isNotEmpty() -> TrackLyrics(
                lines = syncedLines,
                plainText = plainRaw ?: syncedLines.joinToString("\n") { it.text },
                isSynced = true,
                sourceLabel = "LRCLIB",
                matchedTitle = matchedTitle,
                matchedArtist = matchedArtist,
                matchedAlbum = matchedAlbum,
                matchedDurationSec = matchedDurationSec,
                candidateId = candidateId,
            )
            !plainRaw.isNullOrBlank() -> {
                val plainLines = parsePlainText(plainRaw)
                if (plainLines.isEmpty()) return null
                TrackLyrics(
                    lines = plainLines,
                    plainText = plainRaw.trim(),
                    isSynced = false,
                    sourceLabel = "LRCLIB",
                    matchedTitle = matchedTitle,
                    matchedArtist = matchedArtist,
                    matchedAlbum = matchedAlbum,
                    matchedDurationSec = matchedDurationSec,
                    candidateId = candidateId,
                )
            }
            else -> null
        }
    }

    fun evaluateSyncWarning(
        rawTrackTitle: String,
        rawTrackArtist: String,
        trackDurationSec: Int?,
        lyrics: TrackLyrics,
    ): LyricsSyncWarning? {
        if (!lyrics.isSynced) return null
        val sourceCombined = "$rawTrackTitle $rawTrackArtist".lowercase()
        val matchedCombined = "${lyrics.matchedTitle} ${lyrics.matchedArtist}".lowercase()

        val unmatchedVariant = NON_OFFICIAL_VARIANT_KEYWORDS.firstOrNull { kw ->
            val inSource = Regex("\\b${Regex.escape(kw)}\\b").containsMatchIn(sourceCombined)
            val inMatched = Regex("\\b${Regex.escape(kw)}\\b").containsMatchIn(matchedCombined)
            inSource && !inMatched
        }
        if (unmatchedVariant != null) {
            return LyricsSyncWarning.REMIX_OR_ALTERNATE_VERSION
        }

        val matchedDur = lyrics.matchedDurationSec
        if (trackDurationSec != null && trackDurationSec > 0 && matchedDur != null && matchedDur > 0) {
            if (abs(trackDurationSec - matchedDur) >= 12) {
                return LyricsSyncWarning.DURATION_MISMATCH
            }
        }
        return null
    }

    internal fun selectBestLrclibSearchResult(
        jsonArray: JSONArray,
        queryTitle: String,
        queryArtist: String,
        durationSec: Int?,
    ): TrackLyrics? {
        return rankLrclibSearchResults(
            jsonArray = jsonArray,
            queryTitle = queryTitle,
            queryArtist = queryArtist,
            durationSec = durationSec,
            limit = 1,
        ).firstOrNull()
    }

    internal fun rankLrclibSearchResults(
        jsonArray: JSONArray,
        queryTitle: String,
        queryArtist: String,
        durationSec: Int?,
        limit: Int = 8,
    ): List<TrackLyrics> {
        if (jsonArray.length() == 0) return emptyList()
        val targetTitleTokens = tokenize(queryTitle)
        val targetArtistTokens = tokenize(queryArtist)

        val scored = mutableListOf<Pair<Int, TrackLyrics>>()
        val seenKeys = mutableSetOf<String>()

        for (i in 0 until jsonArray.length()) {
            val obj = jsonArray.optJSONObject(i) ?: continue
            val candidateLyrics = parseSingleLrclibJson(obj) ?: continue

            val dedupeKey = candidateLyrics.candidateId.ifBlank {
                "${candidateLyrics.matchedArtist.lowercase()}|${candidateLyrics.matchedTitle.lowercase()}|${candidateLyrics.matchedDurationSec ?: 0}|${candidateLyrics.isSynced}|${candidateLyrics.lines.firstOrNull()?.timeMs ?: -1L}"
            }
            if (!seenKeys.add(dedupeKey)) continue

            var score = if (candidateLyrics.isSynced) 120 else 20
            val candTitleTokens = tokenize(candidateLyrics.matchedTitle)
            val candArtistTokens = tokenize(candidateLyrics.matchedArtist)

            if (targetTitleTokens.isNotEmpty() && candTitleTokens.isNotEmpty()) {
                val overlap = targetTitleTokens.count { t -> candTitleTokens.any { it == t || (t.length >= 4 && it.contains(t)) } }
                val ratio = overlap.toFloat() / targetTitleTokens.size.toFloat()
                score += when {
                    ratio >= 0.99f -> 90
                    ratio >= 0.60f -> 45
                    overlap > 0 -> 10
                    else -> -120
                }
            }

            if (targetArtistTokens.isNotEmpty() && candArtistTokens.isNotEmpty()) {
                val overlap = targetArtistTokens.count { a -> candArtistTokens.any { it == a || (a.length >= 4 && it.contains(a)) } }
                score += if (overlap > 0) 60 else -70
            }

            val candDuration = obj.optDouble("duration", -1.0)
            if (durationSec != null && durationSec > 0 && candDuration > 0.0) {
                val diff = abs(candDuration - durationSec.toDouble())
                score += when {
                    diff <= 2.0 -> 80
                    diff <= 4.0 -> 45
                    diff <= 8.0 -> 10
                    diff <= 15.0 -> -35
                    diff <= 30.0 -> -85
                    else -> -150
                }
            }

            if (score > -50) {
                scored.add(score to candidateLyrics)
            }
        }

        return scored
            .sortedByDescending { it.first }
            .take(limit)
            .map { it.second }
    }

    private fun tokenize(text: String): List<String> {
        return text.lowercase()
            .split(Regex("[^a-z0-9]+"))
            .filter { it.length >= 2 }
    }
}
