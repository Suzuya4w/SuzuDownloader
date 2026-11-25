package com.suzu.downloader.sniffer

import android.webkit.CookieManager
import android.webkit.WebResourceRequest
import java.net.URI
import java.util.concurrent.CopyOnWriteArrayList

class WebMediaSniffer(
    private val onMediaDetected: (SniffedMediaItem) -> Unit = {},
) {
    private val detectedItems = CopyOnWriteArrayList<SniffedMediaItem>()
    private val seenUrlKeys = java.util.Collections.synchronizedSet(mutableSetOf<String>())

    companion object {
        private val SPAM_SEGMENT_REGEX = Regex(
            """(?:\.ts|\.m4s|\.m4f|\.vtt|\.srt|\.key|\.enc)(?:[?&#].*)?$""",
            RegexOption.IGNORE_CASE,
        )

        private val INIT_SEGMENT_REGEX = Regex(
            """(?:init.*\.mp4|chunk[-_]\d+|seg[-_]\d+|frag[-_]\d+|segment[-_]\d+)""",
            RegexOption.IGNORE_CASE,
        )

        private val NON_MEDIA_EXT_REGEX = Regex(
            """\.(?:jpg|jpeg|png|webp|gif|svg|ico|css|js|json|html|xml|woff|woff2|ttf|otf|txt|map)(?:[?&#].*)?$""",
            RegexOption.IGNORE_CASE,
        )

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

        /**
         * Memeriksa apakah URL merupakan berkas media yang valid dan bukan fragmen/iklan.
         * Mendukung deteksi stream tanpa ekstensi (seperti PlayMogo) melalui header Sec-Fetch-Dest: video/audio.
         */
        fun isCandidateMediaUrl(url: String, secFetchDest: String? = null): Boolean {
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
            if (NON_MEDIA_EXT_REGEX.containsMatchIn(lower)) {
                return false
            }

            // Abaikan segment spam HLS/DASH dan file inisialisasi
            if (SPAM_SEGMENT_REGEX.containsMatchIn(lower) || INIT_SEGMENT_REGEX.containsMatchIn(lower)) {
                return false
            }

            // Tangkap stream video/audio tanpa ekstensi lewat header Sec-Fetch-Dest dari Chromium
            if (secFetchDest.equals("video", ignoreCase = true) ||
                secFetchDest.equals("audio", ignoreCase = true)
            ) {
                return true
            }

            // Cek apakah ekstensi atau pola merupakan stream/file media
            return isMediaStreamOrFile(lower)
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

    fun clear() {
        detectedItems.clear()
        seenUrlKeys.clear()
    }

    fun removeItem(item: SniffedMediaItem) {
        detectedItems.remove(item)
        val dedupKey = item.url.substringBefore("&_t=").substringBefore("?_t=").substringBefore("&timestamp=")
        seenUrlKeys.remove(dedupKey)
        seenUrlKeys.remove(item.url)
    }

    fun getDetectedItems(): List<SniffedMediaItem> = detectedItems.toList()

    /**
     * Dipanggil dari WebViewClient.shouldInterceptRequest.
     */
    fun interceptRequest(
        request: WebResourceRequest?,
        pageUrl: String,
        pageTitle: String?,
        customUserAgent: String? = null,
        initialThumbnailUri: String? = null,
    ): SniffedMediaItem? {
        if (request == null) return null
        val url = request.url?.toString()?.trim().orEmpty()
        val secFetchDest = request.requestHeaders?.entries
            ?.firstOrNull { it.key.equals("Sec-Fetch-Dest", ignoreCase = true) }
            ?.value
        if (!isCandidateMediaUrl(url, secFetchDest)) return null

        // Deduplikasi berdasarkan URL tanpa parameter timestamp acak jika memungkinkan
        val dedupKey = url.substringBefore("&_t=").substringBefore("?_t=").substringBefore("&timestamp=")
        if (!seenUrlKeys.add(dedupKey)) {
            return null
        }

        // Kumpulkan HTTP Request Headers dari WebView request (kecualikan Range)
        val headersMap = mutableMapOf<String, String>()
        request.requestHeaders?.forEach { (k, v) ->
            if (!v.isNullOrBlank() && !k.equals("Range", ignoreCase = true)) {
                headersMap[k] = v
            }
        }

        // Lengkapi User-Agent
        if (!headersMap.containsKey("User-Agent") && !customUserAgent.isNullOrBlank()) {
            headersMap["User-Agent"] = customUserAgent
        }

        // Lengkapi Referer & Origin jika belum ada
        if (!headersMap.containsKey("Referer") && pageUrl.isNotBlank()) {
            headersMap["Referer"] = pageUrl
        }
        if (!headersMap.containsKey("Origin") && pageUrl.isNotBlank()) {
            try {
                val uri = URI(pageUrl)
                val portStr = if (uri.port != -1 && uri.port != 80 && uri.port != 443) ":${uri.port}" else ""
                headersMap["Origin"] = "${uri.scheme}://${uri.host}$portStr"
            } catch (_: Exception) {}
        }

        // Ekstrak WebView session cookies
        try {
            val cookieManager = CookieManager.getInstance()
            val cookies = cookieManager.getCookie(url) ?: cookieManager.getCookie(pageUrl)
            if (!cookies.isNullOrBlank()) {
                headersMap["Cookie"] = cookies
            }
        } catch (_: Exception) {}

        val lower = url.lowercase()
        val isHls = lower.contains(".m3u8")
        val isDash = lower.contains(".mpd")
        val isAudioOnly = secFetchDest.equals("audio", ignoreCase = true) ||
                lower.contains(".mp3") || lower.contains(".m4a") ||
                lower.contains(".aac") || lower.contains(".wav") ||
                lower.contains(".flac") || lower.contains(".ogg")

        val title = deriveTitleFromUrl(url, pageTitle)

        val quality = SnifferMetadataResolver.extractQualityFromText("$title $url")

        val item = SniffedMediaItem(
            url = url,
            mimeType = if (isHls) "application/x-mpegURL" else if (isDash) "application/dash+xml" else if (isAudioOnly) "audio/*" else "video/mp4",
            title = title,
            pageUrl = pageUrl,
            headers = headersMap,
            isHls = isHls,
            isDash = isDash,
            isVideo = !isAudioOnly,
            quality = quality,
            thumbnailUri = initialThumbnailUri,
        )

        detectedItems.add(item)
        onMediaDetected(item)
        return item
    }

    /**
     * Dipanggil dari OkHttp executeWithOkHttp ketika respons jaringan terbukti merupakan berkas/stream media
     * berdasarkan header Content-Type, meskipun URL-nya tidak memiliki ekstensi eksplisit (misal PlayMogo / HLS embed).
     */
    fun interceptResponse(
        finalUrl: String,
        contentType: String,
        request: WebResourceRequest,
        pageUrl: String,
        pageTitle: String?,
        customUserAgent: String? = null,
        initialThumbnailUri: String? = null,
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
        // Abaikan domain iklan & analitik
        if (AD_DOMAIN_KEYWORDS.any { lowerUrl.contains(it) }) {
            return null
        }

        // Abaikan segment spam HLS/DASH dan file inisialisasi
        if (SPAM_SEGMENT_REGEX.containsMatchIn(lowerUrl) || INIT_SEGMENT_REGEX.containsMatchIn(lowerUrl)) {
            return null
        }

        // a. Deduplikasi seenUrlKeys berbasis URL tanpa query string (mencegah spam 206 Partial Content)
        val dedupKey = trimmed.substringBefore('?').substringBefore('#')
        if (!seenUrlKeys.add(dedupKey)) {
            return null
        }
        seenUrlKeys.add(trimmed)

        // b. Kumpulkan HTTP Request Headers dan KECUALIKAN header "Range"
        val headersMap = mutableMapOf<String, String>()
        request.requestHeaders?.forEach { (k, v) ->
            if (!v.isNullOrBlank() && !k.equals("Range", ignoreCase = true)) {
                headersMap[k] = v
            }
        }

        // Lengkapi User-Agent
        if (!headersMap.containsKey("User-Agent") && !customUserAgent.isNullOrBlank()) {
            headersMap["User-Agent"] = customUserAgent
        }

        // Lengkapi Referer & Origin jika belum ada
        if (!headersMap.containsKey("Referer") && pageUrl.isNotBlank()) {
            headersMap["Referer"] = pageUrl
        }
        if (!headersMap.containsKey("Origin") && pageUrl.isNotBlank()) {
            try {
                val uri = URI(pageUrl)
                val portStr = if (uri.port != -1 && uri.port != 80 && uri.port != 443) ":${uri.port}" else ""
                headersMap["Origin"] = "${uri.scheme}://${uri.host}$portStr"
            } catch (_: Exception) {}
        }

        // Ekstrak WebView session cookies
        try {
            val cookieManager = CookieManager.getInstance()
            val cookies = cookieManager.getCookie(trimmed) ?: cookieManager.getCookie(pageUrl)
            if (!cookies.isNullOrBlank()) {
                headersMap["Cookie"] = cookies
            }
        } catch (_: Exception) {}

        // c. Tentukan isHls, isDash, isVideo, dan displayExt berdasarkan contentType jika URL tidak memiliki ekstensi eksplisit
        val lowerContent = contentType.lowercase()
        val isHls = lowerContent.contains("mpegurl") || lowerUrl.contains(".m3u8")
        val isDash = lowerContent.contains("dash+xml") || lowerUrl.contains(".mpd")
        val isAudioOnly = (lowerContent.startsWith("audio/") && !lowerContent.contains("mpegurl")) ||
                (!isHls && !isDash && (lowerUrl.contains(".mp3") || lowerUrl.contains(".m4a") || lowerUrl.contains(".aac") || lowerUrl.contains(".wav") || lowerUrl.contains(".flac") || lowerUrl.contains(".ogg")))
        val isVideo = !isAudioOnly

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
            quality = quality,
            thumbnailUri = initialThumbnailUri,
        )

        detectedItems.add(item)
        onMediaDetected(item)
        return item
    }
}
