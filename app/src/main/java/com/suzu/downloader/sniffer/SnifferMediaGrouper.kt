package com.suzu.downloader.sniffer

import java.net.URI
import java.net.URLDecoder
import java.util.Locale

enum class SnifferGroupMode {
    FLAT,
    SERIES,
    SOURCE,
}

data class EpisodeOrderKey(
    val season: Int,
    val episode: Double,
) : Comparable<EpisodeOrderKey> {
    override fun compareTo(other: EpisodeOrderKey): Int {
        val sCmp = season.compareTo(other.season)
        if (sCmp != 0) return sCmp
        return episode.compareTo(other.episode)
    }
}

data class SnifferMediaGroup(
    val key: String,
    val title: String,
    val isCustom: Boolean,
    val isFallbackOther: Boolean,
    val items: List<SniffedMediaItem>,
) {
    val latestTimestamp: Long
        get() = items.maxOfOrNull { it.timestamp } ?: 0L
}

/**
 * Pengelompokan hibrida untuk hasil Media Sniffer:
 * - Memprioritaskan `customGroup` buatan pengguna.
 * - Mode [SnifferGroupMode.SERIES]: mengekstrak nama seri/anime dari judul (atau fallback slug `pageUrl`)
 *   dan mengurutkan episode secara natural (Ep 1, Ep 2, ..., Ep 10).
 * - Mode [SnifferGroupMode.SOURCE]: mengelompokkan berdasarkan halaman/domain sumber (`pageUrl`).
 */
object SnifferMediaGrouper {

    private val FILE_EXT_REGEX = Regex(
        """\.(?:mp4|mkv|webm|m3u8|mpd|mov|avi|flv|ts|mp3|m4a|aac|ogg|flac|rar|zip|7z)(?:[?&#].*)?$""",
        RegexOption.IGNORE_CASE,
    )
    private val LEADING_BRACKET_REGEX = Regex("""^(?:\s*[\[(【][^\]）】]{1,40}[\])】]\s*)+""")
    private val ANY_BRACKET_TAG_REGEX = Regex("""[\[(【][^\]）】]{1,40}[\])】]""")
    private val SITE_SUFFIX_REGEX = Regex("""\s*(?:\||::|•|—|–)\s*.*$""")
    private val SITE_DASH_WATCH_REGEX = Regex(
        """\s+-\s+(?:nonton|streaming|watch|download|unduh|sub(?:title)?\s*indo|otakudesu|samehadaku|anoboy|kuronime|kusonime|bilibili|youtube).*$""",
        RegexOption.IGNORE_CASE,
    )
    private val SEASON_EPISODE_REGEX = Regex(
        """\bS(\d{1,2})\s*[.\-_ ]?\s*E(?:p(?:isode)?)?\.?\s*(\d{1,4}(?:\.\d+)?)\b""",
        RegexOption.IGNORE_CASE,
    )
    private val EXPLICIT_EPISODE_REGEX = Regex(
        """\b(?:Episode|Eps?\.?|Bagian|Part|Ch(?:apter)?\.?|#)\s*(\d{1,4}(?:\.\d+)?)\b""",
        RegexOption.IGNORE_CASE,
    )
    private val TRAILING_DASH_EPISODE_REGEX = Regex(
        """\s+[-–—]\s+(\d{1,4}(?:\.\d+)?)(?=\s|$|[\[(【])""",
    )
    private val SEASON_ONLY_REGEX = Regex(
        """\b(?:Season|S)\s*(\d{1,2})\b""",
        RegexOption.IGNORE_CASE,
    )
    private val EPISODE_CUT_PATTERNS = listOf(
        Regex("""\bS\d{1,2}\s*[.\-_ ]?\s*E(?:p(?:isode)?)?\.?\s*\d{1,4}(?:\.\d+)?\b.*$""", RegexOption.IGNORE_CASE),
        Regex("""\b(?:Episode|Eps?\.?|Bagian|Part|Ch(?:apter)?\.?)\s*\d{1,4}(?:\.\d+)?\b.*$""", RegexOption.IGNORE_CASE),
        Regex("""\s+[-–—]\s+\d{1,4}(?:\.\d+)?(?:\s|$|[\[(【]).*$"""),
        Regex("""\s+#\d{1,4}(?:\.\d+)?\b.*$"""),
    )
    private val NOISE_TAIL_REGEX = Regex(
        """\b(?:batch|complete|full(?:\s+eps?(?:isodes?)?)?|sub(?:title)?\s*indo(?:nesia)?|indo\s*sub|eng\s*sub|multi[\s-]*sub|dub(?:bed)?|raw|bd|bluray|blu[\s-]*ray|web[\s-]*dl|webrip|hdtv|hevc|x264|x265|h\.?264|h\.?265|10bit|aac|flac|2160p|1440p|1080p|720p|480p|360p|240p|4k|uhd|fhd|hd|sd|nonton\s+anime|streaming\s+anime|watch\s+online)\b.*$""",
        RegexOption.IGNORE_CASE,
    )
    private val GENERIC_TITLES = setOf(
        "video",
        "video stream",
        "audio",
        "audio stream",
        "stream",
        "master",
        "index",
        "playlist",
        "manifest",
        "media",
        "videoplayback",
        "playback",
        "watch",
        "player",
        "embed",
        "file",
        "clip",
        "episode",
        "ep",
        "untitled",
    )
    private val GENERIC_PATH_SEGMENTS = setOf(
        "watch",
        "video",
        "videos",
        "episode",
        "episodes",
        "anime",
        "nonton",
        "stream",
        "streaming",
        "play",
        "player",
        "embed",
        "e",
        "v",
        "d",
        "index.html",
        "index.php",
    )

    fun extractEpisodeOrder(title: String, pageUrl: String = ""): EpisodeOrderKey? {
        return extractEpisodeOrderFromText(title)
            ?: extractSlugTextFromPageUrl(pageUrl)?.let { extractEpisodeOrderFromText(it) }
    }

    private fun extractEpisodeOrderFromText(raw: String): EpisodeOrderKey? {
        if (raw.isBlank()) return null
        val normalized = raw
            .replace(FILE_EXT_REGEX, "")
            .replace('_', ' ')
            .replace('.', ' ')

        SEASON_EPISODE_REGEX.find(normalized)?.let { m ->
            val season = m.groupValues[1].toIntOrNull() ?: 1
            val ep = m.groupValues[2].toDoubleOrNull()
            if (ep != null) return EpisodeOrderKey(season = season, episode = ep)
        }

        val seasonHint = SEASON_ONLY_REGEX.find(normalized)?.groupValues?.getOrNull(1)?.toIntOrNull() ?: 1

        EXPLICIT_EPISODE_REGEX.find(normalized)?.let { m ->
            val ep = m.groupValues[1].toDoubleOrNull()
            if (ep != null) return EpisodeOrderKey(season = seasonHint, episode = ep)
        }

        TRAILING_DASH_EPISODE_REGEX.find(raw.replace(FILE_EXT_REGEX, ""))?.let { m ->
            val ep = m.groupValues[1].toDoubleOrNull()
            if (ep != null) return EpisodeOrderKey(season = seasonHint, episode = ep)
        }

        return null
    }

    fun extractSeriesTitle(item: SniffedMediaItem): String? {
        val fromTitle = cleanSeriesCandidate(item.title)
        if (fromTitle != null) return fromTitle
        val slug = extractSlugTextFromPageUrl(item.pageUrl)
        if (!slug.isNullOrBlank()) {
            val fromUrl = cleanSeriesCandidate(slug)
            if (fromUrl != null) return toTitleCaseIfLower(fromUrl)
        }
        return null
    }

    internal fun cleanSeriesCandidate(raw: String): String? {
        val trimmed = raw.trim()
        if (trimmed.isBlank()) return null
        if (trimmed.startsWith("http://", ignoreCase = true) || trimmed.startsWith("https://", ignoreCase = true)) {
            return null
        }

        var text = trimmed
            .replace(FILE_EXT_REGEX, "")
            .replace(LEADING_BRACKET_REGEX, "")
            .replace(SITE_SUFFIX_REGEX, "")
            .replace(SITE_DASH_WATCH_REGEX, "")

        // Jika nama dipisahkan titik/underscore tanpa spasi (mis. Frieren.S01E01.1080p)
        if (!text.contains(' ') && (text.contains('.') || text.contains('_') || text.contains('-'))) {
            text = text.replace('_', ' ').replace('.', ' ')
        } else {
            text = text.replace('_', ' ')
        }

        for (pattern in EPISODE_CUT_PATTERNS) {
            text = text.replace(pattern, "")
        }

        text = text
            .replace(ANY_BRACKET_TAG_REGEX, " ")
            .replace(NOISE_TAIL_REGEX, "")
            .replace(Regex("""\s+"""), " ")
            .trim(' ', '-', '–', '—', ':', '|', '.', ',', '_', '/')

        if (text.length < 2) return null
        val lower = text.lowercase(Locale.ROOT)
        if (lower in GENERIC_TITLES) return null
        if (lower.startsWith("media_") || lower.startsWith("media ")) {
            val rest = lower.removePrefix("media_").removePrefix("media ").trim()
            if (rest.all { it.isDigit() }) return null
        }
        if (text.all { it.isDigit() || it == '-' || it == '_' }) return null
        return text
    }

    private fun extractSlugTextFromPageUrl(pageUrl: String): String? {
        if (pageUrl.isBlank()) return null
        return try {
            val uri = URI(pageUrl)
            val segments = uri.rawPath
                .orEmpty()
                .split('/')
                .mapNotNull { seg ->
                    val decoded = runCatching { URLDecoder.decode(seg, "UTF-8") }.getOrDefault(seg).trim()
                    decoded.takeIf { it.isNotBlank() }
                }
            val meaningful = segments.asReversed().firstOrNull { seg ->
                val cleanSeg = seg.replace(FILE_EXT_REGEX, "").lowercase(Locale.ROOT)
                cleanSeg.length >= 3 &&
                    cleanSeg !in GENERIC_PATH_SEGMENTS &&
                    !cleanSeg.all { it.isDigit() }
            } ?: return null
            meaningful
                .replace(Regex("""\.(?:html|htm|php|aspx?)$""", RegexOption.IGNORE_CASE), "")
                .replace('-', ' ')
                .replace('_', ' ')
                .replace(Regex("""\s+"""), " ")
                .trim()
        } catch (_: Exception) {
            null
        }
    }

    private fun toTitleCaseIfLower(text: String): String {
        if (text.any { it.isUpperCase() }) return text
        return text.split(' ')
            .filter { it.isNotBlank() }
            .joinToString(" ") { word ->
                word.replaceFirstChar { ch ->
                    if (ch.isLowerCase()) ch.titlecase(Locale.ROOT) else ch.toString()
                }
            }
    }

    fun extractSourceGroupLabel(pageUrl: String, fallbackUrl: String): String? {
        val raw = pageUrl.ifBlank { fallbackUrl }
        if (raw.isBlank()) return null
        return try {
            val uri = URI(raw)
            val host = uri.host?.removePrefix("www.")?.takeIf { it.isNotBlank() } ?: return null
            val slug = extractSlugTextFromPageUrl(pageUrl)?.let { rawSlug ->
                cleanSeriesCandidate(rawSlug)?.let { toTitleCaseIfLower(it) }
            }
            if (!slug.isNullOrBlank()) {
                "$host · $slug"
            } else {
                host
            }
        } catch (_: Exception) {
            null
        }
    }

    fun cleanArchiveGroupTitle(rawArchiveTitle: String, fallbackUrl: String = ""): String? {
        val candidate = cleanSeriesCandidate(rawArchiveTitle)
        if (!candidate.isNullOrBlank()) return candidate
        val fromUrl = extractSlugTextFromPageUrl(fallbackUrl)?.let { cleanSeriesCandidate(it) }
        return fromUrl?.let { toTitleCaseIfLower(it) }
    }

    fun groupItems(
        items: List<SniffedMediaItem>,
        mode: SnifferGroupMode,
        otherGroupLabel: String,
        naturalSortEpisodes: Boolean = true,
        preserveGroupOrder: Boolean = false,
    ): List<SnifferMediaGroup> {
        if (items.isEmpty() || mode == SnifferGroupMode.FLAT) return emptyList()

        data class Bucket(
            val key: String,
            var displayTitle: String,
            val isCustom: Boolean,
            val isFallbackOther: Boolean,
            val members: MutableList<SniffedMediaItem> = mutableListOf(),
        )

        val buckets = linkedMapOf<String, Bucket>()

        items.forEach { item ->
            val custom = item.customGroup?.trim()?.takeIf { it.isNotBlank() }
            val (key, label, isCustom, isOther) = when {
                custom != null -> {
                    Quad("custom:${normalizeGroupKey(custom)}", custom, true, false)
                }
                mode == SnifferGroupMode.SERIES -> {
                    val series = extractSeriesTitle(item)
                    if (series != null) {
                        Quad("series:${normalizeGroupKey(series)}", series, false, false)
                    } else {
                        Quad("other", otherGroupLabel, false, true)
                    }
                }
                else -> {
                    val sourceLabel = extractSourceGroupLabel(item.pageUrl, item.url)
                    if (sourceLabel != null) {
                        Quad("source:${normalizeGroupKey(sourceLabel)}", sourceLabel, false, false)
                    } else {
                        Quad("other", otherGroupLabel, false, true)
                    }
                }
            }

            val existing = buckets[key]
            if (existing != null) {
                existing.members.add(item)
                // Pilih label yang lebih rapi (mis. yang punya kapitalisasi lebih baik)
                if (!existing.isCustom && label.any { it.isUpperCase() } && existing.displayTitle.none { it.isUpperCase() }) {
                    existing.displayTitle = label
                }
            } else {
                buckets[key] = Bucket(
                    key = key,
                    displayTitle = label,
                    isCustom = isCustom,
                    isFallbackOther = isOther,
                    members = mutableListOf(item),
                )
            }
        }

        val groups = buckets.values.map { bucket ->
            val orderedMembers = if (naturalSortEpisodes && mode == SnifferGroupMode.SERIES && bucket.members.size > 1) {
                sortEpisodesNaturally(bucket.members)
            } else {
                bucket.members.toList()
            }
            SnifferMediaGroup(
                key = bucket.key,
                title = bucket.displayTitle,
                isCustom = bucket.isCustom,
                isFallbackOther = bucket.isFallbackOther,
                items = orderedMembers,
            )
        }

        // Jika preserveGroupOrder = true (mis. Daftar Streaming / Watch Queue), pertahankan urutan
        // kemunculan grup sesuai urutan putar antrean agar item tunggal (mis. Sakurasou) bisa diselipkan
        // bebas di antara folder anime lain (mis. Konosuba -> Sakurasou -> Nisekoi).
        if (preserveGroupOrder) {
            return groups
        }

        // Urutkan grup: grup custom dulu, lalu grup auto dengan >=2 item / terbaru, lalu "Lainnya" di paling bawah
        return groups.sortedWith(
            compareBy<SnifferMediaGroup>(
                { it.isFallbackOther },
                { !it.isCustom },
                { it.items.size <= 1 },
            ).thenByDescending { it.latestTimestamp }
        )
    }

    /**
     * Memindahkan seluruh blok grup (baik 1 episode maupun 20 episode sekaligus) dari [fromGroupIndex]
     * ke [toGroupIndex] dan meratakannya kembali menjadi daftar putar baru.
     */
    fun reorderGroupBlocks(
        groups: List<SnifferMediaGroup>,
        fromGroupIndex: Int,
        toGroupIndex: Int,
    ): List<SniffedMediaItem> {
        if (fromGroupIndex !in groups.indices || toGroupIndex !in groups.indices || fromGroupIndex == toGroupIndex) {
            return groups.flatMap { it.items }
        }
        val mutable = groups.toMutableList()
        val moved = mutable.removeAt(fromGroupIndex)
        mutable.add(toGroupIndex, moved)
        return mutable.flatMap { it.items }
    }

    internal fun sortEpisodesNaturally(items: List<SniffedMediaItem>): List<SniffedMediaItem> {
        val indexed = items.mapIndexed { idx, item ->
            Triple(idx, item, extractEpisodeOrder(item.title, item.pageUrl))
        }
        val anyEpisode = indexed.any { it.third != null }
        if (!anyEpisode) return items

        return indexed.sortedWith { a, b ->
            val epA = a.third
            val epB = b.third
            when {
                epA != null && epB != null -> {
                    val cmp = epA.compareTo(epB)
                    if (cmp != 0) cmp else a.first.compareTo(b.first)
                }
                epA != null -> -1
                epB != null -> 1
                else -> a.first.compareTo(b.first)
            }
        }.map { it.second }
    }

    fun collectAvailableGroupTitles(
        allItems: List<SniffedMediaItem>,
        mode: SnifferGroupMode,
        otherGroupLabel: String,
    ): List<String> {
        val effectiveMode = if (mode == SnifferGroupMode.FLAT) SnifferGroupMode.SERIES else mode
        return groupItems(
            items = allItems,
            mode = effectiveMode,
            otherGroupLabel = otherGroupLabel,
            naturalSortEpisodes = false,
        )
            .filterNot { it.isFallbackOther }
            .map { it.title }
            .distinctBy { normalizeGroupKey(it) }
    }

    fun normalizeGroupKey(label: String): String {
        return label
            .lowercase(Locale.ROOT)
            .replace(Regex("""[^a-z0-9]+"""), " ")
            .trim()
    }

    private data class Quad<A, B, C, D>(
        val first: A,
        val second: B,
        val third: C,
        val fourth: D,
    )
}
