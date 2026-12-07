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
    val matchedDurationSec: Int? = null,
    val syncWarning: LyricsSyncWarning? = null,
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
    private val TOPIC_SUFFIX_REGEX = Regex("\\s*-\\s*Topic$", RegexOption.IGNORE_CASE)
    private val FEAT_TAIL_REGEX = Regex("\\s*[(\\[]?(?:feat\\.?|ft\\.?|featuring)\\b[^)\\]]*[)\\]]?", RegexOption.IGNORE_CASE)
    private val PAREN_NOISE_REGEX = Regex("\\((?:[^)]*(?:official|audio|video|lyric|visualizer|hd|4k|hq|remaster|version|live)[^)]*)\\)", RegexOption.IGNORE_CASE)
    private val BRACKET_NOISE_REGEX = Regex("\\[(?:[^\\]]*(?:official|audio|video|lyric|visualizer|hd|4k|hq|remaster|version|live)[^\\]]*)\\]", RegexOption.IGNORE_CASE)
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
                val timeMs = (minutes * 60_000L + seconds * 1_000L + millis + globalOffsetMs).coerceAtLeast(0L)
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

        var title = SmartRadioEngine.normalizeText(rawTitle)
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

    internal fun parseSingleLrclibJson(jsonObject: JSONObject): TrackLyrics? {
        if (jsonObject.optBoolean("instrumental", false)) return null
        val syncedRaw = jsonObject.optString("syncedLyrics", "").takeIf { it.isNotBlank() && it != "null" }
        val plainRaw = jsonObject.optString("plainLyrics", "").takeIf { it.isNotBlank() && it != "null" }

        val syncedLines = syncedRaw?.let { parse(it) }.orEmpty()
        val matchedTitle = jsonObject.optString("trackName", "").ifBlank { jsonObject.optString("name", "") }
        val matchedArtist = jsonObject.optString("artistName", "")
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
                matchedDurationSec = matchedDurationSec,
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
                    matchedDurationSec = matchedDurationSec,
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
            if (abs(trackDurationSec - matchedDur) >= 25) {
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
        if (jsonArray.length() == 0) return null
        val targetTitleTokens = tokenize(queryTitle)
        val targetArtistTokens = tokenize(queryArtist)

        var bestScore = Int.MIN_VALUE
        var bestLyrics: TrackLyrics? = null

        for (i in 0 until jsonArray.length()) {
            val obj = jsonArray.optJSONObject(i) ?: continue
            val candidateLyrics = parseSingleLrclibJson(obj) ?: continue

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
                    diff <= 3.0 -> 50
                    diff <= 8.0 -> 25
                    diff <= 15.0 -> 0
                    diff <= 30.0 -> -40
                    else -> -110
                }
            }

            if (score > bestScore) {
                bestScore = score
                bestLyrics = candidateLyrics
            }
        }

        return if (bestScore > -50) bestLyrics else null
    }

    private fun tokenize(text: String): List<String> {
        return text.lowercase()
            .split(Regex("[^a-z0-9]+"))
            .filter { it.length >= 2 }
    }
}
