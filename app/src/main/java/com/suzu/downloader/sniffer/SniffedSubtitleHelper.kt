package com.suzu.downloader.sniffer

import android.content.Context
import android.util.Log
import com.suzu.downloader.data.network.NetworkClientProvider
import com.suzu.downloader.data.repository.VideoSubtitleRepository
import com.suzu.downloader.ui.viewer.MediaSlide
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Request
import java.io.ByteArrayOutputStream
import java.net.URI
import java.util.Locale
import java.util.concurrent.TimeUnit

/**
 * Helper modular untuk:
 * 1. Mendeteksi URL subtitle yang valid (`.vtt`, `.srt`, `.ass`, `.ssa`) sambil menyaring
 *    thumbnail/storyboard VTT dan fragmen segmen HLS VTT.
 * 2. Mengekstrak label bahasa subtitle dari atribut `<track>` HTML atau pola nama file/URL.
 * 3. Mencocokkan subtitle terbaik untuk video yang sedang di-stream dan memasangnya otomatis
 *    ke [VideoSubtitleRepository] agar langsung tampil di ExoPlayer.
 */
object SniffedSubtitleHelper {

    private const val TAG = "SniffedSubtitleHelper"
    private const val MAX_SUBTITLE_DOWNLOAD_BYTES = 2 * 1024 * 1024 // 2 MB

    private val SUBTITLE_EXT_REGEX = Regex(
        """\.(vtt|srt|ass|ssa)(?:[?&#].*)?$""",
        RegexOption.IGNORE_CASE,
    )

    private val NON_SUBTITLE_VTT_HINTS = listOf(
        "sprite",
        "thumb",
        "thumbnail",
        "storyboard",
        "trickplay",
        "preview",
        "seek",
        "chapter",
        "bif",
        "mosaic",
        "scrub",
    )

    // Fragmen segmen HLS WebVTT (mis. seg_001.vtt, chunk-12.vtt, part04.vtt, 00001.vtt, sub_00012.vtt)
    private val SEGMENTED_VTT_REGEX = Regex(
        """(?:^|/)(?:seg|segment|chunk|frag|part|seq)[-_]?\d+\.vtt$|/(?:vtt|sub|subs|caption|captions)?[-_]?\d{4,}\.vtt$|/\d+\.vtt$""",
        RegexOption.IGNORE_CASE,
    )

    private val AD_OR_TRACKING_HINTS = listOf(
        "googleads",
        "doubleclick",
        "googlesyndication",
        "analytics",
        "telemetry",
        "tracking",
    )

    private val LANGUAGE_CODE_MAP = mapOf(
        "id" to "Indonesian",
        "in" to "Indonesian",
        "ind" to "Indonesian",
        "indo" to "Indonesian",
        "indonesia" to "Indonesian",
        "indonesian" to "Indonesian",
        "bahasa" to "Indonesian",
        "en" to "English",
        "eng" to "English",
        "english" to "English",
        "ja" to "Japanese",
        "jp" to "Japanese",
        "jpn" to "Japanese",
        "japanese" to "Japanese",
        "ko" to "Korean",
        "kr" to "Korean",
        "kor" to "Korean",
        "korean" to "Korean",
        "zh" to "Chinese",
        "cn" to "Chinese",
        "chi" to "Chinese",
        "zho" to "Chinese",
        "chinese" to "Chinese",
        "ms" to "Malay",
        "my" to "Malay",
        "may" to "Malay",
        "malay" to "Malay",
        "ar" to "Arabic",
        "ara" to "Arabic",
        "arabic" to "Arabic",
        "es" to "Spanish",
        "spa" to "Spanish",
        "spanish" to "Spanish",
        "fr" to "French",
        "fra" to "French",
        "fre" to "French",
        "french" to "French",
        "de" to "German",
        "deu" to "German",
        "ger" to "German",
        "german" to "German",
        "th" to "Thai",
        "tha" to "Thai",
        "thai" to "Thai",
        "vi" to "Vietnamese",
        "vie" to "Vietnamese",
        "vietnamese" to "Vietnamese",
        "pt" to "Portuguese",
        "por" to "Portuguese",
        "portuguese" to "Portuguese",
        "ru" to "Russian",
        "rus" to "Russian",
        "russian" to "Russian",
    )

    private val QUERY_LANG_REGEX = Regex(
        """(?:^|[?&])(?:lang|language|srclang|sub_lang|subtitle_lang|l)=([a-zA-Z]{2,12}(?:[-_][a-zA-Z]{2,4})?)""",
        RegexOption.IGNORE_CASE,
    )

    /**
     * Memeriksa apakah [url] merupakan berkas subtitle utuh (`.vtt`, `.srt`, `.ass`, `.ssa`)
     * dan bukan thumbnail storyboard VTT atau potongan fragmen segmen HLS.
     */
    fun isCandidateSubtitleUrl(
        url: String,
        acceptHeader: String? = null,
    ): Boolean {
        val trimmed = url.trim()
        if (!trimmed.startsWith("http://", ignoreCase = true) &&
            !trimmed.startsWith("https://", ignoreCase = true)
        ) {
            return false
        }
        val lower = trimmed.lowercase(Locale.ROOT)
        if (AD_OR_TRACKING_HINTS.any { lower.contains(it) }) {
            return false
        }

        val cleanPath = lower.substringBefore('?').substringBefore('#')
        val hasSubExt = SUBTITLE_EXT_REGEX.containsMatchIn(lower)
        val hasSubAccept = acceptHeader.orEmpty().lowercase(Locale.ROOT).let {
            it.contains("text/vtt") || it.contains("subrip")
        }
        if (!hasSubExt && !hasSubAccept) {
            return false
        }

        // Saring thumbnail sprite / storyboard / preview VTT agar tidak nyampah di daftar sniffer
        if (cleanPath.endsWith(".vtt") || lower.contains(".vtt")) {
            val fileNameAndDir = cleanPath.substringAfter("://").substringAfter('/', "")
            if (NON_SUBTITLE_VTT_HINTS.any { hint -> fileNameAndDir.contains(hint) }) {
                return false
            }
            if (SEGMENTED_VTT_REGEX.containsMatchIn(cleanPath)) {
                return false
            }
        }
        return true
    }

    fun resolveSubtitleExtension(url: String, mimeType: String? = null): String {
        val cleanPath = url.trim().lowercase(Locale.ROOT).substringBefore('?').substringBefore('#')
        return when {
            cleanPath.endsWith(".srt") -> "srt"
            cleanPath.endsWith(".ass") -> "ass"
            cleanPath.endsWith(".ssa") -> "ssa"
            cleanPath.endsWith(".vtt") -> "vtt"
            mimeType?.contains("subrip", ignoreCase = true) == true -> "srt"
            mimeType?.contains("ssa", ignoreCase = true) == true -> "ass"
            else -> "vtt"
        }
    }

    fun resolveSubtitleMimeType(url: String): String {
        return when (resolveSubtitleExtension(url)) {
            "srt" -> "application/x-subrip"
            "ass", "ssa" -> "text/x-ssa"
            else -> "text/vtt"
        }
    }

    /**
     * Mengekstrak label bahasa manusiawi (mis. `"Indonesian"`, `"English"`) dari atribut HTML `<track>`
     * atau pola nama berkas / query string URL.
     */
    fun extractLanguageLabel(
        url: String,
        htmlLabel: String? = null,
        htmlSrcLang: String? = null,
    ): String? {
        val cleanHtmlLabel = htmlLabel?.trim()?.takeIf { it.isNotBlank() && it.length <= 40 }
        if (cleanHtmlLabel != null) {
            val mapped = mapLanguageToken(cleanHtmlLabel)
            return mapped ?: cleanHtmlLabel
        }

        val cleanSrcLang = htmlSrcLang?.trim()?.takeIf { it.isNotBlank() }
        if (cleanSrcLang != null) {
            val baseCode = cleanSrcLang.substringBefore('-').substringBefore('_')
            mapLanguageToken(baseCode)?.let { return it }
            return cleanSrcLang.uppercase(Locale.ROOT)
        }

        // Cek query parameter (?lang=id, ?srclang=en, dll)
        QUERY_LANG_REGEX.find(url)?.groupValues?.getOrNull(1)?.let { raw ->
            val base = raw.substringBefore('-').substringBefore('_')
            mapLanguageToken(base)?.let { return it }
        }

        // Cek token pada nama berkas & folder terakhir URL (mis. /subs/en.vtt, movie_indonesian.srt, ep01.id.ass)
        val cleanPath = url.trim().substringBefore('?').substringBefore('#')
        val lastSegments = cleanPath.split('/').takeLast(2).joinToString(" ")
        val withoutExt = lastSegments.replace(Regex("""\.(vtt|srt|ass|ssa)$""", RegexOption.IGNORE_CASE), "")
        val tokens = withoutExt.split(Regex("""[^a-zA-Z]+""")).filter { it.isNotBlank() }
        for (token in tokens.asReversed()) {
            mapLanguageToken(token)?.let { return it }
        }
        return null
    }

    private fun mapLanguageToken(token: String): String? {
        val lower = token.trim().lowercase(Locale.ROOT)
        if (lower.isEmpty()) return null
        LANGUAGE_CODE_MAP[lower]?.let { return it }
        // Cocokkan label lengkap seperti "Indonesian (CC)" atau "English [Forced]"
        val firstWord = lower.split(Regex("""[^a-z]+""")).firstOrNull().orEmpty()
        return LANGUAGE_CODE_MAP[firstWord]
    }

    fun buildSubtitleDisplayTitle(
        url: String,
        pageTitle: String?,
        languageLabel: String?,
    ): String {
        val ext = resolveSubtitleExtension(url)
        val langSuffix = languageLabel?.takeIf { it.isNotBlank() }?.let { " [$it]" }.orEmpty()
        val pathFile = url.substringBefore('?').substringBefore('#').substringAfterLast('/')
            .replace(Regex("""[\\/:*?"<>|]"""), "_")
        val cleanPage = pageTitle?.trim()
            ?.takeIf { it.isNotBlank() && it != "about:blank" }
            ?.replace(Regex("""[\\/:*?"<>|]"""), "_")
            ?.take(64)

        val base = when {
            !cleanPage.isNullOrBlank() -> cleanPage
            pathFile.isNotBlank() -> pathFile.substringBeforeLast('.')
            else -> "Subtitle"
        }
        return "${base}${langSuffix}.$ext"
    }

    internal fun normalizePageKey(url: String): String {
        val trimmed = url.trim().substringBefore('#').trimEnd('/')
        return trimmed.lowercase(Locale.ROOT)
    }

    private fun extractHost(url: String): String? {
        return runCatching { URI(url.trim()).host?.lowercase(Locale.ROOT) }.getOrNull()
    }

    /**
     * Memilih satu subtitle terbaik yang cocok untuk [videoItem] dari daftar [allItems].
     * Hanya mencocokkan subtitle yang berasal dari halaman atau host yang sama agar tidak
     * salah menempelkan subtitle dari situs/tab lain.
     */
    fun pickBestSubtitleForVideo(
        videoItem: SniffedMediaItem,
        allItems: List<SniffedMediaItem>,
        preferredLanguageLabels: List<String> = listOf("Indonesian", "English"),
    ): SniffedMediaItem? {
        if (videoItem.isSubtitle) return null
        val subtitles = allItems.filter { it.isSubtitle && it.url.isNotBlank() }
        if (subtitles.isEmpty()) return null

        val videoPage = normalizePageKey(videoItem.pageUrl)
        val videoHost = extractHost(videoItem.pageUrl)
        val videoTokens = videoItem.title.lowercase(Locale.ROOT)
            .split(Regex("""[^a-z0-9]+"""))
            .filter { it.length >= 3 }
            .toSet()

        var bestItem: SniffedMediaItem? = null
        var bestScore = Int.MIN_VALUE

        for (sub in subtitles) {
            val subPage = normalizePageKey(sub.pageUrl)
            val subHost = extractHost(sub.pageUrl)
            val samePage = videoPage.isNotBlank() && videoPage == subPage
            val sameHost = !samePage && videoHost != null && videoHost == subHost
            if (!samePage && !sameHost) continue

            var score = if (samePage) 100 else 20

            val subLang = sub.subtitleLanguage ?: extractLanguageLabel(sub.url)
            if (!subLang.isNullOrBlank()) {
                val prefIdx = preferredLanguageLabels.indexOfFirst { it.equals(subLang, ignoreCase = true) }
                score += when (prefIdx) {
                    0 -> 40
                    1 -> 25
                    else -> if (prefIdx > 1) 15 else 5
                }
            }

            if (videoTokens.isNotEmpty()) {
                val subLower = "${sub.title} ${sub.url}".lowercase(Locale.ROOT)
                val overlap = videoTokens.count { subLower.contains(it) }
                score += (overlap * 5).coerceAtMost(20)
            }

            val ext = resolveSubtitleExtension(sub.url, sub.mimeType)
            score += when (ext) {
                "srt", "ass" -> 4
                "vtt" -> 2
                else -> 1
            }

            if (score > bestScore || (score == bestScore && bestItem != null && sub.timestamp > bestItem.timestamp)) {
                bestScore = score
                bestItem = sub
            }
        }

        return bestItem
    }

    /**
     * Memeriksa apakah isi teks mentah adalah subtitle valid (bukan halaman error HTML 403/404).
     */
    internal fun isLikelyValidSubtitlePayload(bytes: ByteArray): Boolean {
        if (bytes.size < 8) return false
        val head = String(bytes, 0, minOf(bytes.size, 512), Charsets.UTF_8)
            .trimStart('\uFEFF', ' ', '\t', '\r', '\n')
        val lower = head.lowercase(Locale.ROOT)
        if (lower.startsWith("<!doctype html") ||
            lower.startsWith("<html") ||
            lower.startsWith("<head") ||
            lower.startsWith("{")
        ) {
            return false
        }
        return lower.startsWith("webvtt") ||
            lower.contains("-->") ||
            lower.contains("[script info]") ||
            lower.contains("dialogue:")
    }

    /**
     * Mengunduh subtitle yang tertangkap sniffer (dengan headers/cookies asli) dan menyimpannya ke
     * [VideoSubtitleRepository] untuk [videoItem] jika video tersebut belum memiliki subtitle manual.
     */
    suspend fun prefetchAndAttachSubtitleIfUnset(
        context: Context,
        videoItem: SniffedMediaItem,
        subtitleItem: SniffedMediaItem,
    ): Boolean = withContext(Dispatchers.IO) {
        try {
            val platformTag = when {
                videoItem.isHls -> "HLS"
                videoItem.isDash -> "DASH"
                else -> videoItem.displayExt
            }
            val slide = MediaSlide(
                id = videoItem.id.hashCode().toLong(),
                fileName = videoItem.title,
                mediaUri = videoItem.effectiveMediaUrl,
                isVideo = videoItem.isVideo,
                thumbnailUri = videoItem.thumbnailUri,
                platform = platformTag,
                sourceUrl = videoItem.pageUrl,
                timestamp = videoItem.timestamp,
                fileSize = videoItem.sizeBytes ?: 0L,
            )

            // Hormati subtitle manual yang sudah dipasang user sebelumnya
            val existing = VideoSubtitleRepository.getSavedSubtitle(context, slide, isStreaming = true)
            if (existing != null && !existing.localFilePath.isNullOrBlank()) {
                return@withContext false
            }

            val client = NetworkClientProvider.browserClient.newBuilder()
                .callTimeout(2500, TimeUnit.MILLISECONDS)
                .build()
            val reqBuilder = Request.Builder().url(subtitleItem.effectiveMediaUrl).get()
            subtitleItem.headers.forEach { (k, v) ->
                if (k.isNotBlank() && v.isNotBlank()) {
                    reqBuilder.header(k, v)
                }
            }

            val rawBytes = client.newCall(reqBuilder.build()).execute().use { resp ->
                if (!resp.isSuccessful) return@withContext false
                val stream = resp.body?.byteStream() ?: return@withContext false
                val baos = ByteArrayOutputStream()
                val buf = ByteArray(8192)
                var total = 0
                while (true) {
                    val read = stream.read(buf)
                    if (read <= 0) break
                    total += read
                    if (total > MAX_SUBTITLE_DOWNLOAD_BYTES) return@withContext false
                    baos.write(buf, 0, read)
                }
                baos.toByteArray()
            }

            if (!isLikelyValidSubtitlePayload(rawBytes)) {
                return@withContext false
            }

            val outcome = VideoSubtitleRepository.saveNormalizedExternalSubtitleBytes(
                context = context,
                slide = slide,
                isStreaming = true,
                rawBytes = rawBytes,
                displayName = subtitleItem.title,
            )
            outcome != null
        } catch (e: Exception) {
            Log.w(TAG, "Auto-attach sniffed subtitle failed: ${e.message}")
            false
        }
    }
}
