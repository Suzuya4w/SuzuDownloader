package com.suzu.downloader.sniffer

import android.webkit.CookieManager
import android.webkit.WebResourceRequest
import com.suzu.downloader.data.network.NetworkClientProvider
import okhttp3.Request
import java.net.URI
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.TimeUnit

class WebMediaSniffer(
    private val onMediaDetected: (SniffedMediaItem) -> Unit = {},
) {
    private val detectedItems = CopyOnWriteArrayList<SniffedMediaItem>()
    private val seenUrlKeys = java.util.Collections.synchronizedSet(mutableSetOf<String>())
    private val probedUrlKeys = java.util.Collections.synchronizedSet(mutableSetOf<String>())
    private val deletedUrlTombstones = ConcurrentHashMap<String, Long>()

    companion object {
        internal const val DELETED_COOLDOWN_MS = 5_000L
        private val SPAM_SEGMENT_REGEX = Regex(
            """(?:\.ts|\.m4s|\.m4f|\.key|\.enc)(?:[?&#].*)?$""",
            RegexOption.IGNORE_CASE,
        )

        private val INIT_SEGMENT_REGEX = Regex(
            """(?:init.*\.mp4|chunk[-_]\d+|seg[-_]\d+|frag[-_]\d+|segment[-_]\d+)""",
            RegexOption.IGNORE_CASE,
        )

        private val NON_MEDIA_EXT_REGEX = Regex(
            """\.(?:jpg|jpeg|png|webp|gif|svg|ico|css|js|json|html|htm|xml|woff|woff2|ttf|otf|txt|map|php|asp|aspx)(?:[?&#].*)?$""",
            RegexOption.IGNORE_CASE,
        )

        private val NON_STREAM_BINARY_EXT_REGEX = Regex(
            """\.(?:pdf|zip|rar|7z|apk|exe|dmg|tar|gz|bin|iso)(?:[?&#].*)?$""",
            RegexOption.IGNORE_CASE,
        )

        private val VOLATILE_QUERY_PARAM_REGEX = Regex(
            """(?:^|&)(?:_t|t|ts|timestamp|token|tok|sig|signature|sign|hash|h|exp|expires|expire|hdnts|auth|key|k|rand|r|wmsAuthSign)=[^&]*""",
            RegexOption.IGNORE_CASE,
        )

        private fun buildMediaDedupKey(url: String): String {
            val trimmed = url.trim().substringBefore('#')
            val qIdx = trimmed.indexOf('?')
            if (qIdx == -1) return trimmed
            val base = trimmed.substring(0, qIdx)
            val rawQuery = trimmed.substring(qIdx + 1)
            val stableQuery = VOLATILE_QUERY_PARAM_REGEX.replace(rawQuery, "").trim('&')
            return if (stableQuery.isEmpty()) base else "$base?$stableQuery"
        }

        private val AD_DOMAIN_KEYWORDS = listOf(
            "googleads",
            "doubleclick",
            "googlesyndication",
            "scorecardresearch",
            "adnxs",
            "adsystem",
            "adservice",
            "facebook.net",
            "analytics",
            "telemetry",
            "tracking",
        )

        private val STRIPPED_CAPTURE_HEADERS = setOf(
            "range",
            "if-range",
            "if-none-match",
            "if-modified-since",
            "accept-encoding",
            "host",
            "connection",
            "content-length",
            "upgrade-insecure-requests",
            "sec-fetch-dest",
            "sec-fetch-mode",
            "sec-fetch-site",
            "sec-fetch-user",
        )

        private fun hasHeaderIgnoreCase(headers: Map<String, String>, name: String): Boolean =
            headers.keys.any { it.equals(name, ignoreCase = true) }

        private fun getHeaderIgnoreCase(headers: Map<String, String>, name: String): String? =
            headers.entries.firstOrNull { it.key.equals(name, ignoreCase = true) }?.value

        private fun collectCleanMediaHeaders(
            rawHeaders: Map<String, String>?,
            targetUrl: String,
            pageUrl: String,
            requestReferer: String?,
            customUserAgent: String?,
            includeOriginFallback: Boolean,
        ): Map<String, String> {
            val headersMap = linkedMapOf<String, String>()
            rawHeaders?.forEach { (k, v) ->
                val cleanVal = v.trim()
                if (cleanVal.isNotEmpty() && k.lowercase() !in STRIPPED_CAPTURE_HEADERS) {
                    val canonicalKey = when {
                        k.equals("user-agent", ignoreCase = true) -> "User-Agent"
                        k.equals("referer", ignoreCase = true) -> "Referer"
                        k.equals("origin", ignoreCase = true) -> "Origin"
                        k.equals("cookie", ignoreCase = true) -> "Cookie"
                        else -> k
                    }
                    headersMap[canonicalKey] = cleanVal
                }
            }

            if (!hasHeaderIgnoreCase(headersMap, "User-Agent") && !customUserAgent.isNullOrBlank()) {
                headersMap["User-Agent"] = customUserAgent
            }

            val effectiveReferer = getHeaderIgnoreCase(headersMap, "Referer")
                ?.takeIf { it.isNotBlank() }
                ?: requestReferer?.takeIf { it.isNotBlank() }
                ?: pageUrl.takeIf { it.isNotBlank() }
            if (!hasHeaderIgnoreCase(headersMap, "Referer") && !effectiveReferer.isNullOrBlank()) {
                headersMap["Referer"] = effectiveReferer
            }

            // Hanya tambahkan Origin fallback untuk manifest HLS/DASH (XHR CORS) dan turunkan dari Referer asli (iframe),
            // bukan dari halaman luar agar tidak ditolak CDN (403 Origin mismatch).
            if (includeOriginFallback && !hasHeaderIgnoreCase(headersMap, "Origin") && !effectiveReferer.isNullOrBlank()) {
                try {
                    val uri = URI(effectiveReferer)
                    if (!uri.scheme.isNullOrBlank() && !uri.host.isNullOrBlank()) {
                        val portStr = if (uri.port != -1 && uri.port != 80 && uri.port != 443) ":${uri.port}" else ""
                        headersMap["Origin"] = "${uri.scheme}://${uri.host}$portStr"
                    }
                } catch (_: Exception) {}
            }

            if (!hasHeaderIgnoreCase(headersMap, "Cookie")) {
                try {
                    val cookieManager = CookieManager.getInstance()
                    val cookies = cookieManager.getCookie(targetUrl)
                        ?: effectiveReferer?.let { cookieManager.getCookie(it) }
                        ?: pageUrl.takeIf { it.isNotBlank() }?.let { cookieManager.getCookie(it) }
                    if (!cookies.isNullOrBlank()) {
                        headersMap["Cookie"] = cookies
                    }
                } catch (_: Exception) {}
            }

            return headersMap
        }

        /**
         * Memeriksa apakah URL merupakan berkas media yang valid dan bukan fragmen/iklan.
         * Mendukung deteksi stream tanpa ekstensi (seperti PlayMogo) melalui header Sec-Fetch-Dest atau Accept.
         */
        fun isCandidateMediaUrl(
            url: String,
            secFetchDest: String? = null,
            acceptHeader: String? = null,
        ): Boolean {
            val trimmed = url.trim()
            if (trimmed.isBlank()) return false
            if (trimmed.startsWith("blob:", ignoreCase = true) ||
                trimmed.startsWith("data:", ignoreCase = true) ||
                trimmed.startsWith("javascript:", ignoreCase = true)
            ) {
                return false
            }

            // Abaikan domain iklan & analitik
            val lower = trimmed.lowercase()
            if (AD_DOMAIN_KEYWORDS.any { lower.contains(it) }) {
                return false
            }

            // Abaikan aset statis non-media
            if (NON_MEDIA_EXT_REGEX.containsMatchIn(lower) || NON_STREAM_BINARY_EXT_REGEX.containsMatchIn(lower)) {
                return false
            }

            // Abaikan segment spam HLS/DASH dan file inisialisasi
            if (SPAM_SEGMENT_REGEX.containsMatchIn(lower) || INIT_SEGMENT_REGEX.containsMatchIn(lower)) {
                return false
            }

            // Tangkap berkas subtitle utuh (.vtt / .srt / .ass / .ssa), sambil menyaring storyboard & fragmen HLS VTT
            if (SniffedSubtitleHelper.isCandidateSubtitleUrl(trimmed, acceptHeader)) {
                return true
            }
            if (lower.substringBefore('?').substringBefore('#').endsWith(".vtt")) {
                return false
            }

            // Tangkap stream video/audio tanpa ekstensi lewat header Sec-Fetch-Dest atau Accept dari Chromium
            if (secFetchDest.equals("video", ignoreCase = true) ||
                secFetchDest.equals("audio", ignoreCase = true)
            ) {
                return true
            }

            val lowerAccept = acceptHeader.orEmpty().lowercase()
            if (lowerAccept.contains("video/") ||
                lowerAccept.contains("audio/") ||
                lowerAccept.contains("mpegurl") ||
                lowerAccept.contains("dash+xml")
            ) {
                return true
            }

            // Cek apakah ekstensi atau pola merupakan stream/file media
            return isMediaStreamOrFile(lower)
        }

        /**
         * Menentukan apakah request tanpa ekstensi layak di-probe Content-Type-nya di background
         * (misalnya URL CDN video/HLS tersembunyi seperti cloudatacdn / PlayMogo yang memuat via Range atau XHR).
         */
        fun shouldProbeForMediaContentType(
            url: String,
            method: String,
            isForMainFrame: Boolean,
            secFetchDest: String?,
            acceptHeader: String?,
            hasRangeHeader: Boolean,
        ): Boolean {
            if (!method.equals("GET", ignoreCase = true) || isForMainFrame) return false
            val trimmed = url.trim()
            if (!trimmed.startsWith("http://", ignoreCase = true) &&
                !trimmed.startsWith("https://", ignoreCase = true)
            ) {
                return false
            }
            val lower = trimmed.lowercase()
            if (AD_DOMAIN_KEYWORDS.any { lower.contains(it) } ||
                NON_MEDIA_EXT_REGEX.containsMatchIn(lower) ||
                NON_STREAM_BINARY_EXT_REGEX.containsMatchIn(lower) ||
                SPAM_SEGMENT_REGEX.containsMatchIn(lower) ||
                INIT_SEGMENT_REGEX.containsMatchIn(lower) ||
                SniffedSubtitleHelper.isCandidateSubtitleUrl(trimmed, acceptHeader) ||
                lower.substringBefore('?').substringBefore('#').endsWith(".vtt") ||
                lower.contains("/cdn-cgi/") ||
                lower.contains("challenges.cloudflare.com") ||
                lower.contains("/.well-known/ddos-guard")
            ) {
                return false
            }

            // Request dengan header Range (bytes=0-...) hampir selalu berasal dari pemutar <video>/<audio>
            if (hasRangeHeader) return true

            // Abaikan sub_frame, script, style, image, font, dan request JSON/HTML eksplisit
            val dest = secFetchDest.orEmpty().lowercase()
            if (dest in setOf("document", "iframe", "frame", "script", "style", "image", "font", "manifest", "worker")) {
                return false
            }
            val accept = acceptHeader.orEmpty().lowercase()
            if (accept.contains("text/html") ||
                accept.contains("text/css") ||
                accept.contains("image/") ||
                accept.contains("application/json") ||
                accept.contains("javascript")
            ) {
                return false
            }
            // Hanya probe XHR/fetch jika URL benar-benar tanpa ekstensi (misal /stream/12345 atau /master)
            val cleanPath = lower.substringBefore('?').substringBefore('#')
            val lastSegment = cleanPath.substringAfterLast('/')
            if (lastSegment.contains('.')) return false
            return dest == "empty" || dest == "object" || dest.isBlank()
        }

        fun isMediaStreamOrFile(lowerUrl: String): Boolean {
            val cleanUrl = lowerUrl.substringBefore('?').substringBefore('#')
            return cleanUrl.endsWith(".m3u8") ||
                    cleanUrl.endsWith(".mpd") ||
                    cleanUrl.endsWith(".mp4") ||
                    cleanUrl.endsWith(".mkv") ||
                    cleanUrl.endsWith(".webm") ||
                    cleanUrl.endsWith(".mov") ||
                    cleanUrl.endsWith(".flv") ||
                    cleanUrl.endsWith(".3gp") ||
                    cleanUrl.endsWith(".mp3") ||
                    cleanUrl.endsWith(".m4a") ||
                    cleanUrl.endsWith(".aac") ||
                    cleanUrl.endsWith(".wav") ||
                    cleanUrl.endsWith(".ogg") ||
                    cleanUrl.endsWith(".flac") ||
                    cleanUrl.endsWith(".opus") ||
                    lowerUrl.contains(".m3u8") ||
                    lowerUrl.contains(".mpd") ||
                    lowerUrl.contains(".mp4?") ||
                    lowerUrl.contains(".mp4&")
        }

        fun deriveTitleFromUrl(url: String, pageTitle: String?): String {
            val pathPart = url.substringBefore('?').substringBefore('#').substringAfterLast('/')
            val hasMeaningfulPath = pathPart.isNotBlank() && pathPart.length >= 5 && pathPart.contains('.') && !pathPart.equals("video.mp4", ignoreCase = true)

            if (!pageTitle.isNullOrBlank() && pageTitle != "about:blank") {
                val clean = pageTitle.trim()
                    .replace(Regex("""[\\/:*?"<>|]"""), "_")
                    .take(80)
                val low = clean.lowercase()
                val isGenericSiteTitle = low.contains("mp4upload") ||
                        low.contains("easy way to backup") ||
                        low.contains("streamtape") ||
                        low.contains("doodstream") ||
                        low.contains("cloud storage") ||
                        low.contains("file host")

                if (clean.isNotBlank() && (!isGenericSiteTitle || !hasMeaningfulPath)) {
                    return clean
                }
            }
            return if (pathPart.isNotBlank() && pathPart.length >= 3) {
                pathPart.replace(Regex("""[\\/:*?"<>|]"""), "_")
            } else {
                "Media_${System.currentTimeMillis()}"
            }
        }
    }

    private fun appendDetectedItem(item: SniffedMediaItem) {
        while (detectedItems.size >= 100) {
            val oldest = detectedItems.firstOrNull() ?: break
            removeItem(oldest)
        }
        detectedItems.add(item)
        onMediaDetected(item)
    }

    fun clear(nowMs: Long = System.currentTimeMillis()) {
        val snapshot = detectedItems.toList()
        snapshot.forEach { recordDeletedTombstone(it.url, nowMs) }
        detectedItems.clear()
        seenUrlKeys.clear()
        probedUrlKeys.clear()
    }

    fun removeItem(item: SniffedMediaItem, nowMs: Long = System.currentTimeMillis()) {
        detectedItems.removeAll { it.id == item.id || it.url == item.url }
        val dedupKey = buildMediaDedupKey(item.url)
        val exactKey = item.url.trim().substringBefore('#')
        seenUrlKeys.remove(dedupKey)
        seenUrlKeys.remove(exactKey)
        seenUrlKeys.remove(item.url)
        probedUrlKeys.remove(exactKey)
        probedUrlKeys.remove(dedupKey)
        recordDeletedTombstone(item.url, nowMs)
    }

    fun unmarkDeleted(url: String) {
        val trimmed = url.trim()
        if (trimmed.isBlank()) return
        deletedUrlTombstones.remove(buildMediaDedupKey(trimmed))
        deletedUrlTombstones.remove(trimmed.substringBefore('#'))
        deletedUrlTombstones.remove(trimmed)
    }

    fun clearDeletedCooldown() {
        deletedUrlTombstones.clear()
    }

    private fun recordDeletedTombstone(url: String, nowMs: Long) {
        val trimmed = url.trim()
        if (trimmed.isBlank()) return
        val exactKey = trimmed.substringBefore('#')
        val dedupKey = buildMediaDedupKey(trimmed)
        deletedUrlTombstones[dedupKey] = nowMs
        deletedUrlTombstones[exactKey] = nowMs
        if (deletedUrlTombstones.size > 200) {
            deletedUrlTombstones.entries.removeIf { nowMs - it.value >= DELETED_COOLDOWN_MS }
        }
    }

    internal fun isRecentlyDeleted(url: String, nowMs: Long = System.currentTimeMillis()): Boolean {
        val trimmed = url.trim()
        if (trimmed.isBlank()) return false
        val exactKey = trimmed.substringBefore('#')
        val dedupKey = buildMediaDedupKey(trimmed)
        val keys = listOf(dedupKey, exactKey, trimmed)
        var suppressed = false
        for (key in keys) {
            val ts = deletedUrlTombstones[key] ?: continue
            if (nowMs - ts in 0L until DELETED_COOLDOWN_MS) {
                suppressed = true
            } else {
                deletedUrlTombstones.remove(key, ts)
            }
        }
        return suppressed
    }

    fun getDetectedItems(): List<SniffedMediaItem> = detectedItems.toList()

    fun isAlreadyTrackedOrProbed(url: String): Boolean {
        val trimmed = url.trim()
        if (trimmed.isBlank()) return true
        val exactKey = trimmed.substringBefore('#')
        val dedupKey = buildMediaDedupKey(trimmed)
        return isRecentlyDeleted(trimmed) ||
            probedUrlKeys.contains(exactKey) ||
            probedUrlKeys.contains(dedupKey) ||
            seenUrlKeys.contains(exactKey) ||
            seenUrlKeys.contains(dedupKey)
    }

    fun interceptRequest(
        request: WebResourceRequest?,
        pageUrl: String,
        pageTitle: String?,
        customUserAgent: String? = null,
        initialThumbnailUri: String? = null,
    ): SniffedMediaItem? {
        if (request == null) return null
        val url = request.url?.toString()?.trim().orEmpty()
        val headers = request.requestHeaders.orEmpty()
        val secFetchDest = headers.entries
            .firstOrNull { it.key.equals("Sec-Fetch-Dest", ignoreCase = true) }
            ?.value
        val acceptHeader = headers.entries
            .firstOrNull { it.key.equals("Accept", ignoreCase = true) }
            ?.value
        if (!isCandidateMediaUrl(url, secFetchDest, acceptHeader)) return null
        if (isRecentlyDeleted(url)) return null

        val dedupKey = buildMediaDedupKey(url)
        if (!seenUrlKeys.add(dedupKey)) {
            return null
        }
        seenUrlKeys.add(url.substringBefore('#'))

        val lower = url.lowercase()
        val isSubtitle = SniffedSubtitleHelper.isCandidateSubtitleUrl(url, acceptHeader)
        val isHls = !isSubtitle && lower.contains(".m3u8")
        val isDash = !isSubtitle && lower.contains(".mpd")
        val isAudioOnly = !isSubtitle && (
            secFetchDest.equals("audio", ignoreCase = true) ||
                lower.contains(".mp3") || lower.contains(".m4a") ||
                lower.contains(".aac") || lower.contains(".wav") ||
                lower.contains(".flac") || lower.contains(".ogg")
            )

        val requestReferer = getHeaderIgnoreCase(headers, "Referer")
        val headersMap = collectCleanMediaHeaders(
            rawHeaders = request.requestHeaders,
            targetUrl = url,
            pageUrl = pageUrl,
            requestReferer = requestReferer,
            customUserAgent = customUserAgent,
            includeOriginFallback = isHls || isDash || isSubtitle,
        )

        val subLang = if (isSubtitle) SniffedSubtitleHelper.extractLanguageLabel(url) else null
        val title = if (isSubtitle) {
            SniffedSubtitleHelper.buildSubtitleDisplayTitle(url, pageTitle, subLang)
        } else {
            deriveTitleFromUrl(url, pageTitle)
        }
        val quality = if (isSubtitle) null else SnifferMetadataResolver.extractQualityFromText("$title $url")

        val item = SniffedMediaItem(
            url = url,
            mimeType = when {
                isSubtitle -> SniffedSubtitleHelper.resolveSubtitleMimeType(url)
                isHls -> "application/x-mpegURL"
                isDash -> "application/dash+xml"
                isAudioOnly -> "audio/*"
                else -> "video/mp4"
            },
            title = title,
            pageUrl = pageUrl,
            headers = headersMap,
            isHls = isHls,
            isDash = isDash,
            isVideo = !isAudioOnly && !isSubtitle,
            isSubtitle = isSubtitle,
            subtitleLanguage = subLang,
            quality = quality,
            thumbnailUri = if (isSubtitle) null else initialThumbnailUri,
        )

appendDetectedItem(item)
        return item
    }

    fun interceptResponse(
        finalUrl: String,
        contentType: String,
        rawHeaders: Map<String, String>?,
        pageUrl: String,
        pageTitle: String?,
        customUserAgent: String? = null,
        initialThumbnailUri: String? = null,
        initialSizeBytes: Long? = null,
    ): SniffedMediaItem? {
        val trimmed = finalUrl.trim()
        if (trimmed.isBlank()) return null
        if (trimmed.startsWith("blob:", ignoreCase = true) ||
            trimmed.startsWith("data:", ignoreCase = true) ||
            trimmed.startsWith("javascript:", ignoreCase = true)
        ) {
            return null
        }

        val lowerUrl = trimmed.lowercase()
        if (AD_DOMAIN_KEYWORDS.any { lowerUrl.contains(it) }) {
            return null
        }
        if (SPAM_SEGMENT_REGEX.containsMatchIn(lowerUrl) || INIT_SEGMENT_REGEX.containsMatchIn(lowerUrl)) {
            return null
        }
        if (isRecentlyDeleted(trimmed)) {
            return null
        }

        val dedupKey = buildMediaDedupKey(trimmed)
        val exactKey = trimmed.substringBefore('#')
        if (!seenUrlKeys.add(dedupKey)) {
            return null
        }
        seenUrlKeys.add(exactKey)
        seenUrlKeys.add(trimmed)

        val lowerContent = contentType.lowercase()
        val isHls = lowerContent.contains("mpegurl") || lowerUrl.contains(".m3u8")
        val isDash = lowerContent.contains("dash+xml") || lowerUrl.contains(".mpd")
        val isAudioOnly = (lowerContent.startsWith("audio/") && !lowerContent.contains("mpegurl")) ||
                (!isHls && !isDash && (lowerUrl.contains(".mp3") || lowerUrl.contains(".m4a") || lowerUrl.contains(".aac") || lowerUrl.contains(".wav") || lowerUrl.contains(".flac") || lowerUrl.contains(".ogg")))
        val isVideo = !isAudioOnly

        val requestReferer = rawHeaders?.let { getHeaderIgnoreCase(it, "Referer") }
        val headersMap = collectCleanMediaHeaders(
            rawHeaders = rawHeaders,
            targetUrl = trimmed,
            pageUrl = pageUrl,
            requestReferer = requestReferer,
            customUserAgent = customUserAgent,
            includeOriginFallback = isHls || isDash,
        )

        val resolvedMimeType = when {
            isHls -> "application/x-mpegURL"
            isDash -> "application/dash+xml"
            lowerContent.startsWith("video/") -> lowerContent.substringBefore(';').trim()
            lowerContent.startsWith("audio/") -> lowerContent.substringBefore(';').trim()
            isAudioOnly -> "audio/*"
            else -> "video/mp4"
        }

        val title = deriveTitleFromUrl(trimmed, pageTitle)
        val quality = SnifferMetadataResolver.extractQualityFromText("$title $trimmed")

        val item = SniffedMediaItem(
            url = trimmed,
            mimeType = resolvedMimeType,
            title = title,
            pageUrl = pageUrl,
            headers = headersMap,
            isHls = isHls,
            isDash = isDash,
            isVideo = isVideo,
            sizeBytes = initialSizeBytes,
            quality = quality,
            thumbnailUri = initialThumbnailUri,
        )

appendDetectedItem(item)
        return item
    }

    private fun detectBinaryContainerMime(buf: ByteArray, length: Int): String? {
        if (length >= 8 &&
            buf[4] == 'f'.code.toByte() &&
            buf[5] == 't'.code.toByte() &&
            buf[6] == 'y'.code.toByte() &&
            buf[7] == 'p'.code.toByte()
        ) {
            return "video/mp4"
        }
        if (length >= 4 &&
            buf[0] == 0x1A.toByte() &&
            buf[1] == 0x45.toByte() &&
            buf[2] == 0xDF.toByte() &&
            buf[3] == 0xA3.toByte()
        ) {
            return "video/x-matroska"
        }
        return null
    }

    fun probeCandidateInBackground(
        url: String,
        method: String,
        isForMainFrame: Boolean,
        rawHeaders: Map<String, String>,
        pageUrl: String,
        pageTitle: String?,
        customUserAgent: String? = null,
        initialThumbnailUri: String? = null,
    ): SniffedMediaItem? {
        val trimmedUrl = url.trim()
        val secFetchDest = rawHeaders.entries.firstOrNull { it.key.equals("Sec-Fetch-Dest", ignoreCase = true) }?.value
        val acceptHeader = rawHeaders.entries.firstOrNull { it.key.equals("Accept", ignoreCase = true) }?.value
        val hasRangeHeader = rawHeaders.keys.any { it.equals("Range", ignoreCase = true) }

        if (!shouldProbeForMediaContentType(
                url = trimmedUrl,
                method = method,
                isForMainFrame = isForMainFrame,
                secFetchDest = secFetchDest,
                acceptHeader = acceptHeader,
                hasRangeHeader = hasRangeHeader,
            )
        ) {
            return null
        }

        val exactKey = trimmedUrl.substringBefore('#')
        val dedupKey = buildMediaDedupKey(trimmedUrl)
        if (isRecentlyDeleted(trimmedUrl)) return null
        if (!probedUrlKeys.add(dedupKey)) return null
        probedUrlKeys.add(exactKey)
        if (seenUrlKeys.contains(exactKey) || seenUrlKeys.contains(dedupKey)) return null

        return try {
            val probeClient = NetworkClientProvider.browserClient.newBuilder()
                .callTimeout(3, TimeUnit.SECONDS)
                .build()

            val requestReferer = getHeaderIgnoreCase(rawHeaders, "Referer")
            val headersMap = collectCleanMediaHeaders(
                rawHeaders = rawHeaders,
                targetUrl = trimmedUrl,
                pageUrl = pageUrl,
                requestReferer = requestReferer,
                customUserAgent = customUserAgent,
                includeOriginFallback = false,
            )

            var detectedMime: String? = null
            var detectedSize: Long? = null
            var finalUrl = trimmedUrl
            var sniffedPrefix = ""
            var binaryContainerMime: String? = null

            if (hasRangeHeader) {
                val rangeBuilder = Request.Builder().url(trimmedUrl).get().header("Range", "bytes=0-31")
                headersMap.forEach { (k, v) -> rangeBuilder.header(k, v) }
                probeClient.newCall(rangeBuilder.build()).execute().use { resp ->
                    if (resp.isSuccessful || resp.code == 206) {
                        finalUrl = resp.request.url.toString()
                        detectedMime = resp.header("Content-Type")
                        val cr = resp.header("Content-Range")
                        val totalFromRange = cr?.substringAfterLast('/')?.toLongOrNull()?.takeIf { it > 0L }
                        detectedSize = totalFromRange ?: resp.header("Content-Length")?.toLongOrNull()?.takeIf { it > 32L }
                        val stream = resp.body?.byteStream()
                        if (stream != null) {
                            val buf = ByteArray(32)
                            val read = stream.read(buf)
                            if (read > 0) {
                                binaryContainerMime = detectBinaryContainerMime(buf, read)
                                sniffedPrefix = String(buf, 0, read, Charsets.UTF_8).trimStart('\uFEFF', ' ', '\t', '\r', '\n')
                            }
                        }
                    }
                }
            } else {
                val headBuilder = Request.Builder().url(trimmedUrl).head()
                headersMap.forEach { (k, v) -> headBuilder.header(k, v) }
                probeClient.newCall(headBuilder.build()).execute().use { resp ->
                    if (resp.isSuccessful) {
                        finalUrl = resp.request.url.toString()
                        detectedMime = resp.header("Content-Type")
                        detectedSize = resp.header("Content-Length")?.toLongOrNull()?.takeIf { it > 0L }
                    }
                }
            }

            probedUrlKeys.add(finalUrl.substringBefore('#'))
            probedUrlKeys.add(buildMediaDedupKey(finalUrl))

            val rawMime = detectedMime?.substringBefore(';')?.trim()?.lowercase().orEmpty()
            val resolvedMime = when {
                sniffedPrefix.startsWith("#EXTM3U", ignoreCase = true) -> "application/x-mpegURL"
                sniffedPrefix.startsWith("<MPD", ignoreCase = true) ||
                    (sniffedPrefix.startsWith("<?xml", ignoreCase = true) && sniffedPrefix.contains("MPD", ignoreCase = true)) -> "application/dash+xml"
                rawMime.startsWith("video/") ||
                    rawMime.startsWith("audio/") ||
                    rawMime.contains("mpegurl") ||
                    rawMime.contains("dash+xml") -> rawMime
                (rawMime.isBlank() || rawMime == "application/octet-stream" || rawMime == "binary/octet-stream") &&
                    binaryContainerMime != null -> binaryContainerMime!!
                else -> ""
            }
            if (resolvedMime.isBlank()) return null
            if (isRecentlyDeleted(trimmedUrl) || isRecentlyDeleted(finalUrl)) return null

            return interceptResponse(
                finalUrl = finalUrl,
                contentType = resolvedMime,
                rawHeaders = rawHeaders,
                pageUrl = pageUrl,
                pageTitle = pageTitle,
                customUserAgent = customUserAgent,
                initialThumbnailUri = initialThumbnailUri,
                initialSizeBytes = detectedSize,
            )
        } catch (_: Throwable) {
            null
        }
    }

    fun reportDirectMediaUrl(
        url: String,
        pageUrl: String,
        pageTitle: String?,
        customUserAgent: String? = null,
        initialThumbnailUri: String? = null,
    ): SniffedMediaItem? {
        val trimmed = url.trim()
        if (!trimmed.startsWith("http://", ignoreCase = true) &&
            !trimmed.startsWith("https://", ignoreCase = true)
        ) {
            return null
        }
        val lower = trimmed.lowercase()
        if (AD_DOMAIN_KEYWORDS.any { lower.contains(it) } ||
            NON_MEDIA_EXT_REGEX.containsMatchIn(lower) ||
            SPAM_SEGMENT_REGEX.containsMatchIn(lower) ||
            INIT_SEGMENT_REGEX.containsMatchIn(lower)
        ) {
            return null
        }
        val dedupKey = buildMediaDedupKey(trimmed)
        if (isRecentlyDeleted(trimmed)) return null
        if (!seenUrlKeys.add(dedupKey)) return null
        seenUrlKeys.add(trimmed.substringBefore('#'))

        val headersMap = mutableMapOf<String, String>()
        if (!customUserAgent.isNullOrBlank()) headersMap["User-Agent"] = customUserAgent
        if (pageUrl.isNotBlank()) headersMap["Referer"] = pageUrl
        try {
            val cookies = CookieManager.getInstance().getCookie(trimmed) ?: CookieManager.getInstance().getCookie(pageUrl)
            if (!cookies.isNullOrBlank()) headersMap["Cookie"] = cookies
        } catch (_: Exception) {}

        val isHls = lower.contains(".m3u8")
        val isDash = lower.contains(".mpd")
        val isAudio = lower.contains(".mp3") || lower.contains(".m4a") || lower.contains(".aac") || lower.contains(".ogg")
        val title = deriveTitleFromUrl(trimmed, pageTitle)
        val item = SniffedMediaItem(
            url = trimmed,
            mimeType = if (isHls) "application/x-mpegURL" else if (isDash) "application/dash+xml" else if (isAudio) "audio/*" else "video/mp4",
            title = title,
            pageUrl = pageUrl,
            headers = headersMap,
            isHls = isHls,
            isDash = isDash,
            isVideo = !isAudio,
            quality = SnifferMetadataResolver.extractQualityFromText("$title $trimmed"),
            thumbnailUri = initialThumbnailUri,
        )
        appendDetectedItem(item)
        return item
    }

    /**
     * Melaporkan URL subtitle yang ditemukan langsung dari DOM (`<track src="...">` atau `<a href="...">`).
     */
    fun reportDirectSubtitleUrl(
        url: String,
        pageUrl: String,
        pageTitle: String?,
        htmlLabel: String? = null,
        htmlSrcLang: String? = null,
        customUserAgent: String? = null,
    ): SniffedMediaItem? {
        val trimmed = url.trim()
        if (!SniffedSubtitleHelper.isCandidateSubtitleUrl(trimmed)) return null
        if (isRecentlyDeleted(trimmed)) return null

        val dedupKey = buildMediaDedupKey(trimmed)
        if (!seenUrlKeys.add(dedupKey)) return null
        seenUrlKeys.add(trimmed.substringBefore('#'))

        val headersMap = collectCleanMediaHeaders(
            rawHeaders = null,
            targetUrl = trimmed,
            pageUrl = pageUrl,
            requestReferer = pageUrl,
            customUserAgent = customUserAgent,
            includeOriginFallback = true,
        )
        val langLabel = SniffedSubtitleHelper.extractLanguageLabel(
            url = trimmed,
            htmlLabel = htmlLabel,
            htmlSrcLang = htmlSrcLang,
        )
        val title = SniffedSubtitleHelper.buildSubtitleDisplayTitle(
            url = trimmed,
            pageTitle = pageTitle,
            languageLabel = langLabel,
        )
        val item = SniffedMediaItem(
            url = trimmed,
            mimeType = SniffedSubtitleHelper.resolveSubtitleMimeType(trimmed),
            title = title,
            pageUrl = pageUrl,
            headers = headersMap,
            isHls = false,
            isDash = false,
            isVideo = false,
            isSubtitle = true,
            subtitleLanguage = langLabel,
            quality = null,
            thumbnailUri = null,
        )
        appendDetectedItem(item)
        return item
    }
}