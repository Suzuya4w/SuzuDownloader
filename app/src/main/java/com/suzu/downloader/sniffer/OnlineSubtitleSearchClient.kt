package com.suzu.downloader.sniffer

import android.util.Log
import com.suzu.downloader.data.network.NetworkClientProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.net.URLEncoder
import java.util.Locale
import java.util.concurrent.TimeUnit
import java.util.zip.GZIPInputStream
import java.util.zip.ZipInputStream

data class ParsedMediaQuery(
    val title: String,
    val year: Int? = null,
    val season: Int? = null,
    val episode: Int? = null,
    val isSeries: Boolean = false,
)

data class SubtitleLanguageOption(
    val code: String, // "" = all, "id", "en", "ms", "ja", "ko", "zh"
    val iso3Codes: Set<String>,
)

data class OnlineSubtitleCandidate(
    val id: String,
    val fileName: String,
    val languageCode: String,
    val languageLabel: String,
    val format: String,
    val downloadUrl: String,
    val provider: String,
    val isHearingImpaired: Boolean = false,
    val matchScore: Int = 0,
)

data class OnlineSubtitleSearchResponse(
    val matchedTitle: String? = null,
    val imdbId: String? = null,
    val results: List<OnlineSubtitleCandidate> = emptyList(),
    val errorMessage: String? = null,
)

/**
 * Mesin pencari subtitle online tanpa API key:
 * 1. Membersihkan nama file video menjadi judul, tahun, season, dan episode.
 * 2. Mencocokkan IMDb ID melalui Cinemeta (Stremio public catalog).
 * 3. Mencari subtitle secara paralel dari Wyzie Subs (aggregator SubDL/Subsource/OpenSubtitles)
 *    dan OpenSubtitles v3 Stremio addon.
 * 4. Mengunduh file subtitle (otomatis ekstrak jika .gz / .zip) siap dinormalisasi ke UTF-8.
 */
object OnlineSubtitleSearchClient {

    private const val TAG = "OnlineSubSearch"
    private const val USER_AGENT = "SuzuDownloader/2.0"

    val SUPPORTED_LANGUAGES: List<SubtitleLanguageOption> = listOf(
        SubtitleLanguageOption("", emptySet()),
        SubtitleLanguageOption("id", setOf("ind", "id")),
        SubtitleLanguageOption("en", setOf("eng", "en")),
        SubtitleLanguageOption("ms", setOf("msa", "may", "ms")),
        SubtitleLanguageOption("ja", setOf("jpn", "ja")),
        SubtitleLanguageOption("ko", setOf("kor", "ko")),
        SubtitleLanguageOption("zh", setOf("zho", "chi", "zh", "zht", "zhs")),
    )

    private val ISO3_TO_ISO2: Map<String, String> = mapOf(
        "ind" to "id",
        "eng" to "en",
        "msa" to "ms",
        "may" to "ms",
        "jpn" to "ja",
        "kor" to "ko",
        "zho" to "zh",
        "chi" to "zh",
        "zht" to "zh",
        "zhs" to "zh",
        "ara" to "ar",
        "spa" to "es",
        "fra" to "fr",
        "fre" to "fr",
        "deu" to "de",
        "ger" to "de",
        "por" to "pt",
        "rus" to "ru",
        "tha" to "th",
        "vie" to "vi",
        "ita" to "it",
        "nld" to "nl",
        "dut" to "nl",
        "tur" to "tr",
    )

    private val NOISE_TOKENS = setOf(
        "1080p", "720p", "480p", "360p", "2160p", "4k", "uhd", "hd", "sd",
        "bluray", "bdrip", "brrip", "webrip", "webdl", "web", "hdtv", "dvdrip", "cam", "hdrip",
        "x264", "x265", "h264", "h265", "hevc", "av1", "avc", "10bit", "8bit", "hdr", "hdr10", "dv",
        "aac", "ac3", "eac3", "dts", "flac", "opus", "ddp5", "ddp", "dd5", "atmos",
        "dual", "audio", "multi", "sub", "indo", "subindo", "softsub", "hardsub", "raw", "uncensored",
        "repack", "proper", "extended", "remastered", "directors", "cut", "unrated", "yify", "yts",
        "rarbg", "evo", "nf", "amzn", "dsnp", "hmax", "atvp", "batch", "complete",
    )

    private val VIDEO_EXT_REGEX = Regex("""\.(mkv|mp4|avi|mov|webm|m4v|ts|m2ts|flv|wmv|mpg|mpeg|m3u8)$""", RegexOption.IGNORE_CASE)
    private val BRACKET_TAG_REGEX = Regex("""\[[^\]]*]|\([^)]*\)|\{[^}]*}""")
    private val SXX_EXX_REGEX = Regex("""(?i)(?:^|[\s._-])S(\d{1,2})\s*[._-]?\s*E(\d{1,3})(?:$|[\s._-])""")
    private val X_EP_REGEX = Regex("""(?i)(?:^|[\s._-])(\d{1,2})x(\d{1,3})(?:$|[\s._-])""")
    private val SEASON_EP_WORDS_REGEX = Regex("""(?i)Season\s*(\d{1,2})\s*[-._\s]*(?:Episode|Ep)\s*(\d{1,3})""")
    private val EP_ONLY_REGEX = Regex("""(?i)(?:^|[\s._-])(?:Episode|Ep|E)\s*[-._]?(\d{1,3})(?:$|[\s._-]|v\d)""")
    private val ANIME_DASH_EP_REGEX = Regex("""\s[-–—]\s(\d{1,3})(?:v\d)?(?:\s|$)""")
    private val YEAR_REGEX = Regex("""(?<!\d)(19[2-9]\d|20[0-3]\d)(?!\d)""")
    private val IMDB_ID_REGEX = Regex("""^tt\d{6,10}$""", RegexOption.IGNORE_CASE)

    private val searchHttpClient by lazy {
        NetworkClientProvider.defaultClient.newBuilder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .followRedirects(true)
            .build()
    }

    /**
     * Mengekstrak judul bersih, tahun, season, dan episode dari nama file video / anime / film.
     */
    fun parseMediaQueryFromFileName(rawFileName: String): ParsedMediaQuery {
        val base = rawFileName
            .substringAfterLast('/')
            .substringAfterLast('\\')
            .replace(VIDEO_EXT_REGEX, "")
            .trim()
        if (base.isBlank()) return ParsedMediaQuery(title = "")

        // Cek tahun sebelum menghapus tanda kurung seperti (2023)
        var detectedYear: Int? = null
        val parenYear = Regex("""\((\d{4})\)""").find(base)?.groupValues?.getOrNull(1)?.toIntOrNull()
        if (parenYear != null && parenYear in 1920..2035) {
            detectedYear = parenYear
        }

        // Hapus tag fansub/rilisan di dalam [], (), {}
        var cleaned = base.replace(BRACKET_TAG_REGEX, " ")
        cleaned = cleaned.replace('_', ' ').replace('.', ' ')

        var season: Int? = null
        var episode: Int? = null
        var cutIdx = cleaned.length

        SXX_EXX_REGEX.find(cleaned)?.let { m ->
            season = m.groupValues[1].toIntOrNull()
            episode = m.groupValues[2].toIntOrNull()
            cutIdx = minOf(cutIdx, m.range.first)
        }
        if (episode == null) {
            SEASON_EP_WORDS_REGEX.find(cleaned)?.let { m ->
                season = m.groupValues[1].toIntOrNull()
                episode = m.groupValues[2].toIntOrNull()
                cutIdx = minOf(cutIdx, m.range.first)
            }
        }
        if (episode == null) {
            X_EP_REGEX.find(cleaned)?.let { m ->
                season = m.groupValues[1].toIntOrNull()
                episode = m.groupValues[2].toIntOrNull()
                cutIdx = minOf(cutIdx, m.range.first)
            }
        }
        if (episode == null) {
            EP_ONLY_REGEX.find(cleaned)?.let { m ->
                season = 1
                episode = m.groupValues[1].toIntOrNull()
                cutIdx = minOf(cutIdx, m.range.first)
            }
        }
        if (episode == null) {
            ANIME_DASH_EP_REGEX.find(cleaned)?.let { m ->
                season = 1
                episode = m.groupValues[1].toIntOrNull()
                cutIdx = minOf(cutIdx, m.range.first)
            }
        }

        var titlePart = cleaned.substring(0, cutIdx).trim()

        // Deteksi tahun di dalam titlePart (bukan di awal judul seperti "2001 A Space Odyssey")
        if (detectedYear == null) {
            val yearMatches = YEAR_REGEX.findAll(titlePart).toList()
            val candidateYear = yearMatches.lastOrNull { it.range.first > 0 }
            if (candidateYear != null) {
                detectedYear = candidateYear.groupValues[1].toIntOrNull()
                titlePart = titlePart.substring(0, candidateYear.range.first).trim()
            }
        } else {
            titlePart = titlePart.replace(detectedYear.toString(), " ")
        }

        // Hapus token kualitas/codec di bagian akhir judul
        val tokens = titlePart.split(Regex("""[\s-]+""")).filter { it.isNotBlank() }
        val kept = mutableListOf<String>()
        for (tok in tokens) {
            val lower = tok.lowercase(Locale.US)
            if (kept.isNotEmpty() && (lower in NOISE_TOKENS || Regex("""^\d{3,4}p$""").matches(lower))) {
                break
            }
            if (lower !in NOISE_TOKENS) {
                kept.add(tok)
            }
        }
        val finalTitle = kept.joinToString(" ").trim().ifBlank {
            base.replace(BRACKET_TAG_REGEX, " ").replace('_', ' ').replace('.', ' ')
                .replace(Regex("""\s+"""), " ").trim()
        }

        return ParsedMediaQuery(
            title = finalTitle,
            year = detectedYear,
            season = season,
            episode = episode,
            isSeries = episode != null,
        )
    }

    fun normalizeLanguageCode(raw: String?): String {
        val clean = raw?.trim()?.lowercase(Locale.US)?.substringBefore('-')?.substringBefore('_').orEmpty()
        if (clean.isBlank()) return "und"
        return ISO3_TO_ISO2[clean] ?: clean
    }

    fun formatLanguageLabel(code: String, fallbackDisplay: String? = null): String {
        val norm = normalizeLanguageCode(code)
        return when (norm) {
            "id" -> "Indonesia"
            "en" -> "English"
            "ms" -> "Melayu"
            "ja" -> "Japanese"
            "ko" -> "Korean"
            "zh" -> "Chinese"
            "ar" -> "Arabic"
            "es" -> "Spanish"
            "fr" -> "French"
            "de" -> "German"
            "pt" -> "Portuguese"
            "ru" -> "Russian"
            "th" -> "Thai"
            "vi" -> "Vietnamese"
            else -> fallbackDisplay?.takeIf { it.isNotBlank() }
                ?: runCatching {
                    Locale.forLanguageTag(norm).getDisplayLanguage(Locale.getDefault())
                        .takeIf { it.isNotBlank() && !it.equals(norm, ignoreCase = true) }
                }.getOrNull()
                ?: norm.uppercase(Locale.US)
        }
    }

    suspend fun searchSubtitles(
        query: String,
        season: Int? = null,
        episode: Int? = null,
        year: Int? = null,
        languageFilter: String = "", // "" = semua, atau "id", "en", dll.
        referenceFileName: String = "",
    ): OnlineSubtitleSearchResponse = withContext(Dispatchers.IO) {
        val trimmed = query.trim()
        if (trimmed.isBlank()) {
            return@withContext OnlineSubtitleSearchResponse(errorMessage = "Query kosong")
        }

        val isSeries = episode != null && episode > 0
        val effectiveSeason = if (isSeries) (season ?: 1).coerceAtLeast(1) else null
        val effectiveEpisode = if (isSeries) episode else null

        // 1. Resolusi IMDb ID via Cinemeta (kecuali user langsung memasukkan tt1234567)
        val resolvedTargets: List<CinemetaMatch> = if (IMDB_ID_REGEX.matches(trimmed)) {
            listOf(
                CinemetaMatch(
                    imdbId = trimmed.lowercase(Locale.US),
                    name = trimmed.uppercase(Locale.US),
                    isSeries = isSeries,
                    year = year,
                )
            )
        } else {
            resolveCinemetaMatches(trimmed, isSeries, year)
        }

        if (resolvedTargets.isEmpty()) {
            return@withContext OnlineSubtitleSearchResponse(results = emptyList())
        }

        val primary = resolvedTargets.first()
        val effectiveIsSeries = isSeries || (primary.isSeries && effectiveEpisode != null)

        // 2. Cari secara paralel ke Wyzie Subs & OpenSubtitles v3 Stremio
        val rawResults = coroutineScope {
            val wyzieDeferred = async {
                fetchFromWyzie(
                    imdbId = primary.imdbId,
                    season = effectiveSeason,
                    episode = effectiveEpisode,
                    languageFilter = languageFilter,
                )
            }
            val osV3Deferred = async {
                fetchFromOpenSubtitlesV3(
                    imdbId = primary.imdbId,
                    isSeries = effectiveIsSeries,
                    season = effectiveSeason,
                    episode = effectiveEpisode,
                    languageFilter = languageFilter,
                )
            }
            val combined = wyzieDeferred.await() + osV3Deferred.await()
            if (combined.isNotEmpty() || resolvedTargets.size <= 1) {
                combined
            } else {
                // Fallback ke kandidat IMDb kedua jika kandidat pertama belum ada subtitle
                val secondary = resolvedTargets[1]
                val w2 = async {
                    fetchFromWyzie(secondary.imdbId, effectiveSeason, effectiveEpisode, languageFilter)
                }
                val o2 = async {
                    fetchFromOpenSubtitlesV3(
                        secondary.imdbId,
                        isSeries || (secondary.isSeries && effectiveEpisode != null),
                        effectiveSeason,
                        effectiveEpisode,
                        languageFilter,
                    )
                }
                w2.await() + o2.await()
            }
        }

        val ranked = rankAndDeduplicate(
            candidates = rawResults,
            languageFilter = languageFilter,
            referenceFileName = referenceFileName.ifBlank { trimmed },
        )

        OnlineSubtitleSearchResponse(
            matchedTitle = primary.name,
            imdbId = primary.imdbId,
            results = ranked,
        )
    }

    /**
     * Mengunduh file subtitle dari [downloadUrl], otomatis mengekstrak jika berformat .gz / .zip.
     */
    suspend fun downloadSubtitleBytes(downloadUrl: String): ByteArray? = withContext(Dispatchers.IO) {
        val raw = httpGetBytes(downloadUrl, maxBytes = SubtitleEncodingNormalizer.MAX_SUBTITLE_BYTES)
            ?: return@withContext null
        if (raw.isEmpty()) return@withContext null
        unpackIfCompressed(raw)
    }

    internal fun unpackIfCompressed(raw: ByteArray): ByteArray {
        // GZIP magic: 1F 8B
        if (raw.size >= 2 && raw[0] == 0x1F.toByte() && raw[1] == 0x8B.toByte()) {
            return runCatching {
                GZIPInputStream(ByteArrayInputStream(raw)).use { it.readBytes() }
            }.getOrDefault(raw)
        }
        // ZIP magic: 50 4B 03 04
        if (raw.size >= 4 &&
            raw[0] == 0x50.toByte() && raw[1] == 0x4B.toByte() &&
            raw[2] == 0x03.toByte() && raw[3] == 0x04.toByte()
        ) {
            return runCatching {
                ZipInputStream(ByteArrayInputStream(raw)).use { zis ->
                    var bestBytes: ByteArray? = null
                    while (true) {
                        val entry = zis.nextEntry ?: break
                        if (!entry.isDirectory) {
                            val name = entry.name.lowercase(Locale.US)
                            val isSub = name.endsWith(".srt") || name.endsWith(".ass") ||
                                name.endsWith(".ssa") || name.endsWith(".vtt")
                            val content = zis.readBytes()
                            if (isSub && content.isNotEmpty()) {
                                return@use content
                            }
                            if (bestBytes == null && content.isNotEmpty()) {
                                bestBytes = content
                            }
                        }
                    }
                    bestBytes ?: raw
                }
            }.getOrDefault(raw)
        }
        return raw
    }

    private data class CinemetaMatch(
        val imdbId: String,
        val name: String,
        val isSeries: Boolean,
        val year: Int?,
        val score: Int = 0,
    )

    private suspend fun resolveCinemetaMatches(
        query: String,
        preferSeries: Boolean,
        targetYear: Int?,
    ): List<CinemetaMatch> = coroutineScope {
        val encoded = URLEncoder.encode(query, "UTF-8").replace("+", "%20")
        val seriesDeferred = async {
            fetchCinemetaCatalog("https://v3-cinemeta.strem.io/catalog/series/top/search=$encoded.json", isSeries = true)
        }
        val movieDeferred = async {
            if (preferSeries) emptyList()
            else fetchCinemetaCatalog("https://v3-cinemeta.strem.io/catalog/movie/top/search=$encoded.json", isSeries = false)
        }
        val all = (seriesDeferred.await() + movieDeferred.await())
            .distinctBy { it.imdbId }
            .map { m ->
                var score = 0
                if (m.name.equals(query, ignoreCase = true)) score += 60
                else if (m.name.contains(query, ignoreCase = true) || query.contains(m.name, ignoreCase = true)) score += 30
                if (preferSeries && m.isSeries) score += 25
                if (!preferSeries && !m.isSeries) score += 10
                if (targetYear != null && m.year == targetYear) score += 25
                m.copy(score = score)
            }
            .sortedByDescending { it.score }
        all.take(3)
    }

    private fun fetchCinemetaCatalog(url: String, isSeries: Boolean): List<CinemetaMatch> {
        val body = httpGetText(url) ?: return emptyList()
        return try {
            val root = JSONObject(body)
            val metas = root.optJSONArray("metas") ?: return emptyList()
            val out = mutableListOf<CinemetaMatch>()
            for (i in 0 until minOf(metas.length(), 8)) {
                val obj = metas.optJSONObject(i) ?: continue
                val id = obj.optString("imdb_id").ifBlank { obj.optString("id") }.trim()
                val name = obj.optString("name").trim()
                if (id.startsWith("tt") && name.isNotBlank()) {
                    val releaseInfo = obj.optString("releaseInfo")
                    val parsedYear = YEAR_REGEX.find(releaseInfo)?.groupValues?.getOrNull(1)?.toIntOrNull()
                    out.add(CinemetaMatch(imdbId = id, name = name, isSeries = isSeries, year = parsedYear))
                }
            }
            out
        } catch (e: Exception) {
            Log.w(TAG, "Cinemeta parse error: ${e.message}")
            emptyList()
        }
    }

    private fun fetchFromWyzie(
        imdbId: String,
        season: Int?,
        episode: Int?,
        languageFilter: String,
    ): List<OnlineSubtitleCandidate> {
        val params = mutableListOf("id=${URLEncoder.encode(imdbId, "UTF-8")}")
        if (season != null && episode != null) {
            params.add("season=$season")
            params.add("episode=$episode")
        }
        if (languageFilter.isNotBlank()) {
            params.add("language=${URLEncoder.encode(languageFilter, "UTF-8")}")
        }
        val url = "https://sub.wyzie.ru/search?${params.joinToString("&")}"
        val body = httpGetText(url) ?: return emptyList()
        return parseWyzieJson(body)
    }

    internal fun parseWyzieJson(jsonBody: String): List<OnlineSubtitleCandidate> {
        return try {
            val trimmed = jsonBody.trim()
            if (!trimmed.startsWith("[")) return emptyList()
            val arr = JSONArray(trimmed)
            val out = mutableListOf<OnlineSubtitleCandidate>()
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val dlUrl = obj.optString("url").trim()
                if (dlUrl.isBlank()) continue
                val rawLang = obj.optString("language").trim()
                val langCode = normalizeLanguageCode(rawLang)
                val display = obj.optString("display").trim()
                val format = obj.optString("format").trim().lowercase(Locale.US).ifBlank { "srt" }
                val fileName = obj.optString("filename").trim()
                    .ifBlank { obj.optString("release").trim() }
                    .ifBlank { "${formatLanguageLabel(langCode, display)} ($format).$format" }
                val source = obj.optString("source").trim().ifBlank { "wyzie" }
                val hi = obj.optBoolean("isHearingImpaired", false)
                val id = obj.optString("id").trim().ifBlank { "wyzie_${dlUrl.hashCode()}" }
                out.add(
                    OnlineSubtitleCandidate(
                        id = id,
                        fileName = fileName,
                        languageCode = langCode,
                        languageLabel = formatLanguageLabel(langCode, display),
                        format = format,
                        downloadUrl = dlUrl,
                        provider = "Wyzie ($source)",
                        isHearingImpaired = hi,
                    )
                )
            }
            out
        } catch (e: Exception) {
            Log.w(TAG, "Wyzie parse error: ${e.message}")
            emptyList()
        }
    }

    private fun fetchFromOpenSubtitlesV3(
        imdbId: String,
        isSeries: Boolean,
        season: Int?,
        episode: Int?,
        languageFilter: String,
    ): List<OnlineSubtitleCandidate> {
        val url = if (isSeries && season != null && episode != null) {
            "https://opensubtitles-v3.strem.io/subtitles/series/$imdbId:$season:$episode.json"
        } else {
            "https://opensubtitles-v3.strem.io/subtitles/movie/$imdbId.json"
        }
        val body = httpGetText(url) ?: return emptyList()
        return parseOpenSubtitlesV3Json(body, languageFilter)
    }

    internal fun parseOpenSubtitlesV3Json(
        jsonBody: String,
        languageFilter: String = "",
    ): List<OnlineSubtitleCandidate> {
        return try {
            val root = JSONObject(jsonBody)
            val arr = root.optJSONArray("subtitles") ?: return emptyList()
            val filterNorm = languageFilter.trim().lowercase(Locale.US)
            val out = mutableListOf<OnlineSubtitleCandidate>()
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val dlUrl = obj.optString("url").trim()
                if (dlUrl.isBlank()) continue
                val rawLang = obj.optString("lang").trim()
                val langCode = normalizeLanguageCode(rawLang)
                if (filterNorm.isNotBlank() && langCode != filterNorm) continue
                val format = obj.optString("format").trim().lowercase(Locale.US).ifBlank {
                    when {
                        dlUrl.contains(".vtt", ignoreCase = true) -> "vtt"
                        dlUrl.contains(".ass", ignoreCase = true) -> "ass"
                        else -> "srt"
                    }
                }
                val id = obj.optString("id").trim().ifBlank { "os3_${dlUrl.hashCode()}" }
                val fileName = obj.optString("filename").trim()
                    .ifBlank { "${formatLanguageLabel(langCode)} #$id.$format" }
                out.add(
                    OnlineSubtitleCandidate(
                        id = id,
                        fileName = fileName,
                        languageCode = langCode,
                        languageLabel = formatLanguageLabel(langCode),
                        format = format,
                        downloadUrl = dlUrl,
                        provider = "OpenSubtitles",
                        isHearingImpaired = fileName.contains(".hi.", ignoreCase = true) ||
                            fileName.contains("sdh", ignoreCase = true),
                    )
                )
            }
            out
        } catch (e: Exception) {
            Log.w(TAG, "OpenSubtitles v3 parse error: ${e.message}")
            emptyList()
        }
    }

    internal fun rankAndDeduplicate(
        candidates: List<OnlineSubtitleCandidate>,
        languageFilter: String,
        referenceFileName: String,
    ): List<OnlineSubtitleCandidate> {
        val refTokens = tokenizeForMatch(referenceFileName)
        val filterNorm = languageFilter.trim().lowercase(Locale.US)
        return candidates
            .distinctBy { it.downloadUrl }
            .filter { filterNorm.isBlank() || it.languageCode == filterNorm }
            .map { cand ->
                var score = 0
                when (cand.languageCode) {
                    "id" -> score += if (filterNorm.isBlank()) 40 else 30
                    "en" -> score += if (filterNorm.isBlank()) 25 else 20
                    "ms" -> score += 15
                }
                val candTokens = tokenizeForMatch(cand.fileName)
                val overlap = refTokens.intersect(candTokens).size
                score += overlap * 8
                if (!cand.isHearingImpaired) score += 4
                if (cand.format == "srt" || cand.format == "ass") score += 2
                cand.copy(matchScore = score)
            }
            .sortedByDescending { it.matchScore }
            .take(50)
    }

    private fun tokenizeForMatch(text: String): Set<String> {
        return text.lowercase(Locale.US)
            .split(Regex("""[^a-z0-9]+"""))
            .filter { it.length >= 2 }
            .toSet()
    }

    private fun httpGetText(url: String): String? {
        val bytes = httpGetBytes(url, maxBytes = 4 * 1024 * 1024) ?: return null
        return String(bytes, Charsets.UTF_8)
    }

    private fun httpGetBytes(url: String, maxBytes: Int): ByteArray? {
        return try {
            val req = Request.Builder()
                .url(url)
                .header("User-Agent", USER_AGENT)
                .header("Accept", "application/json, text/plain, */*")
                .build()
            searchHttpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return null
                val body = resp.body ?: return null
                body.byteStream().use { stream ->
                    val buffer = ByteArray(16 * 1024)
                    val out = ByteArrayOutputStream()
                    var total = 0
                    while (true) {
                        val n = stream.read(buffer)
                        if (n <= 0) break
                        total += n
                        if (total > maxBytes) return null
                        out.write(buffer, 0, n)
                    }
                    out.toByteArray()
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "HTTP GET gagal ($url): ${e.message}")
            null
        }
    }
}
