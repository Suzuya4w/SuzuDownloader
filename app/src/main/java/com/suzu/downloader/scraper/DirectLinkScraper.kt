package com.suzu.downloader.scraper

import com.suzu.downloader.data.model.MediaItem
import com.suzu.downloader.data.network.NetworkClientProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.jsoup.Jsoup
import java.net.URI
import java.net.URLDecoder

/**
 * Scraper untuk tautan langsung (Direct Link file download).
 * Mengekstrak nama file dan menentukan tipe konten (video/dokumen/arsip).
 *
 * Menerapkan:
 * 1. Deteksi ekstensi file langsung & streaming HLS (.m3u8) / DASH (.mpd).
 * 2. Deteksi nama berkas dan ekstensi akurat via HTTP HEAD ringan (Content-Disposition & Content-Type)
 *    untuk tautan dinamis tanpa ekstensi (misal download.php?id=..., Google Drive uc?export=..., GitHub Release).
 * 3. Fallback ekstraksi HTML5 / OpenGraph video jika tautan mengarah ke laman web pemutar video.
 */
class DirectLinkScraper(
    private val client: OkHttpClient = NetworkClientProvider.defaultClient,
) : MediaScraper {

    companion object {
        private val KNOWN_EXTENSIONS = setOf(
            "mp4", "mkv", "webm", "mov", "avi", "3gp", "flv", "m4v",
            "mp3", "wav", "m4a", "aac", "ogg", "flac",
            "jpg", "jpeg", "png", "webp", "gif", "svg",
            "pdf", "zip", "rar", "7z", "tar", "gz", "apk", "exe", "iso", "bin",
            "m3u8", "mpd"
        )

        private val VIDEO_EXTENSIONS = setOf(
            "mp4", "mkv", "webm", "mov", "avi", "3gp", "flv", "m4v"
        )

        private val SCRIPT_EXTENSIONS = setOf(
            "php", "aspx", "asp", "jsp", "cgi", "pl", "action", "do"
        )

        /**
         * Mengurai header Content-Disposition (RFC 6266 / RFC 5987) untuk mendapatkan nama berkas.
         * Mendukung format filename*=UTF-8''... dan filename="...".
         */
        fun parseContentDisposition(contentDisposition: String?): String? {
            if (contentDisposition.isNullOrBlank()) return null
            val cd = contentDisposition.trim()

            // 1. Prioritaskan filename*= (RFC 5987 / RFC 6266 encoded UTF-8)
            val extFilenameRegex = Regex("filename\\*\\s*=\\s*([^;]+)", RegexOption.IGNORE_CASE)
            val extMatch = extFilenameRegex.find(cd)
            if (extMatch != null) {
                val rawValue = extMatch.groupValues[1].trim().trim('"', '\'')
                val parts = rawValue.split("'", limit = 3)
                val charset = if (parts.size == 3 && parts[0].isNotBlank()) parts[0] else "UTF-8"
                val encodedText = if (parts.size == 3) parts[2] else rawValue
                try {
                    val decoded = URLDecoder.decode(encodedText, charset)
                    val sanitized = sanitizeFileName(decoded)
                    if (sanitized.isNotBlank()) return sanitized
                } catch (_: Exception) {}
            }

            // 2. Format standar filename="..." atau filename=...
            val normalRegex = Regex("filename\\s*=\\s*(\"([^\"]+)\"|([^;\\s]+))", RegexOption.IGNORE_CASE)
            val normalMatch = normalRegex.find(cd)
            if (normalMatch != null) {
                val rawValue = (normalMatch.groupValues[2].takeIf { it.isNotBlank() }
                    ?: normalMatch.groupValues[3]).trim().trim('"', '\'')
                val sanitized = sanitizeFileName(rawValue)
                if (sanitized.isNotBlank()) return sanitized
            }

            return null
        }

        /**
         * Membersihkan karakter tidak aman, path traversal (/ \), null bytes, dan petik ganda.
         */
        fun sanitizeFileName(name: String): String {
            return name
                .replace('\\', '/')
                .substringAfterLast('/')
                .replace(Regex("[\\x00-\\x1F\\x7F\"*:<>?\\|]"), "_")
                .trim()
                .trim('.', '_', ' ')
        }

        /**
         * Memetakan header Content-Type ke ekstensi berkas yang sesuai.
         */
        fun detectExtensionFromContentType(contentType: String?): String? {
            val ct = contentType?.substringBefore(';')?.trim()?.lowercase() ?: return null
            return when (ct) {
                "video/mp4" -> "mp4"
                "video/webm" -> "webm"
                "video/x-matroska" -> "mkv"
                "video/quicktime" -> "mov"
                "video/x-msvideo" -> "avi"
                "video/3gpp" -> "3gp"
                "video/x-flv" -> "flv"
                "audio/mpeg", "audio/mp3" -> "mp3"
                "audio/mp4", "audio/m4a", "audio/x-m4a", "audio/aac" -> "m4a"
                "audio/ogg", "application/ogg" -> "ogg"
                "audio/flac", "audio/x-flac" -> "flac"
                "audio/wav", "audio/x-wav" -> "wav"
                "image/jpeg" -> "jpg"
                "image/png" -> "png"
                "image/webp" -> "webp"
                "image/gif" -> "gif"
                "image/svg+xml" -> "svg"
                "application/pdf" -> "pdf"
                "application/zip" -> "zip"
                "application/x-rar-compressed", "application/vnd.rar" -> "rar"
                "application/x-7z-compressed" -> "7z"
                "application/x-tar" -> "tar"
                "application/gzip" -> "gz"
                "application/vnd.android.package-archive" -> "apk"
                "application/dash+xml" -> "mpd"
                "application/vnd.apple.mpegurl", "application/x-mpegurl" -> "m3u8"
                else -> null
            }
        }
    }

    override suspend fun extract(url: String): Result<MediaItem> = withContext(Dispatchers.IO) {
        val trimmed = url.trim()
        if (FileHosterResolver.isSupportedFileHoster(trimmed)) {
            val hosterResult = FileHosterResolver(client).resolveSingleFile(trimmed)
            if (hosterResult.isSuccess || hosterResult.exceptionOrNull() is FileHosterResolver.PrivateOrQuotaException) {
                return@withContext hosterResult
            }
        }

        runCatching {
            val uri = try { URI(trimmed) } catch (_: Exception) { null }
            val path = uri?.path.orEmpty()
            val rawFileName = path.substringAfterLast('/').takeIf { it.isNotBlank() }
                ?: "download_${System.currentTimeMillis()}"

            val cleanFileName = rawFileName.substringBefore('?')
            val extension = cleanFileName.substringAfterLast('.', "").lowercase()

            val isHls = extension == "m3u8" || trimmed.contains(".m3u8", ignoreCase = true)
            val isDash = extension == "mpd" || trimmed.contains(".mpd", ignoreCase = true)
            val hasDirectExtension = (KNOWN_EXTENSIONS.contains(extension) && !SCRIPT_EXTENSIONS.contains(extension)) || isHls || isDash

            // Jika URL adalah tautan direct ke file yang jelas ekstensinya atau stream HLS/DASH
            if (hasDirectExtension) {
                val isVideo = isHls || isDash || extension in VIDEO_EXTENSIONS
                val finalName = if (isHls || isDash) {
                    cleanFileName.substringBeforeLast('.') + ".mp4"
                } else cleanFileName
                return@runCatching MediaItem(
                    title = finalName,
                    downloadUrls = listOf(trimmed),
                    isVideo = isVideo,
                    sourcePlatform = "DirectLink",
                    thumbnailUri = null,
                )
            }

            // Jika URL dinamis tanpa ekstensi langsung, periksa via request HEAD ringan (Content-Disposition & Content-Type)
            var cdFileName: String? = null
            var responseContentType: String? = null
            var redirectedUrl: String = trimmed

            try {
                val headRequest = Request.Builder()
                    .url(trimmed)
                    .head()
                    .header("Accept", "*/*")
                    .build()

                client.newCall(headRequest).execute().use { response ->
                    if (response.isSuccessful || response.code in 200..399) {
                        redirectedUrl = response.request.url.toString()
                        val disposition = response.header("Content-Disposition")
                        if (!disposition.isNullOrBlank()) {
                            cdFileName = parseContentDisposition(disposition)
                        }
                        responseContentType = response.header("Content-Type")?.lowercase()
                    }
                }
            } catch (_: Exception) {
                // Abaikan jika server menolak method HEAD
            }

            // Jika Content-Disposition ditemukan pada request HEAD
            if (!cdFileName.isNullOrBlank()) {
                var resolvedName = cdFileName!!
                val extFromMime = detectExtensionFromContentType(responseContentType)
                if (!resolvedName.contains('.') && !extFromMime.isNullOrBlank()) {
                    resolvedName = "$resolvedName.$extFromMime"
                }
                val finalExt = resolvedName.substringAfterLast('.', "").lowercase()
                val isVideo = finalExt in VIDEO_EXTENSIONS ||
                    finalExt == "m3u8" || finalExt == "mpd" ||
                    responseContentType?.startsWith("video/") == true
                return@runCatching MediaItem(
                    title = resolvedName,
                    downloadUrls = listOf(redirectedUrl),
                    isVideo = isVideo,
                    sourcePlatform = "DirectLink",
                    thumbnailUri = null,
                )
            }

            // Jika redirectedUrl memiliki ekstensi berkas yang dikenal di jalurnya
            val redirectedPath = try { URI(redirectedUrl).path.orEmpty() } catch (_: Exception) { "" }
            val redirectedRawName = redirectedPath.substringAfterLast('/').substringBefore('?')
            val redirectedExt = redirectedRawName.substringAfterLast('.', "").lowercase()
            if (KNOWN_EXTENSIONS.contains(redirectedExt) && !SCRIPT_EXTENSIONS.contains(redirectedExt)) {
                val isVideo = redirectedExt in VIDEO_EXTENSIONS || redirectedExt == "m3u8" || redirectedExt == "mpd" || responseContentType?.startsWith("video/") == true
                val finalName = if (redirectedExt == "m3u8" || redirectedExt == "mpd") {
                    redirectedRawName.substringBeforeLast('.') + ".mp4"
                } else redirectedRawName
                return@runCatching MediaItem(
                    title = finalName,
                    downloadUrls = listOf(redirectedUrl),
                    isVideo = isVideo,
                    sourcePlatform = "DirectLink",
                    thumbnailUri = null,
                )
            }

            // Jika responseContentType bukan HTML (misal aplikasi binary atau video tanpa Content-Disposition)
            val mimeExtension = detectExtensionFromContentType(responseContentType)
            if (!responseContentType.isNullOrBlank() && !responseContentType!!.contains("text/html") && !mimeExtension.isNullOrBlank()) {
                val baseClean = if (SCRIPT_EXTENSIONS.contains(extension)) {
                    cleanFileName.substringBeforeLast('.')
                } else {
                    cleanFileName
                }
                val resolvedName = if (baseClean.contains('.')) {
                    baseClean.substringBeforeLast('.') + ".$mimeExtension"
                } else {
                    "$baseClean.$mimeExtension"
                }
                val isVideo = mimeExtension in VIDEO_EXTENSIONS || mimeExtension == "mpd" || mimeExtension == "m3u8" || responseContentType!!.startsWith("video/")
                return@runCatching MediaItem(
                    title = resolvedName,
                    downloadUrls = listOf(redirectedUrl),
                    isVideo = isVideo,
                    sourcePlatform = "DirectLink",
                    thumbnailUri = null,
                )
            }

            // Jika URL mengarah ke laman web HTML, periksa OpenGraph / HTML5 video
            var extractedVideoUrl: String? = null
            var ogTitle: String? = null
            var ogImage: String? = null

            try {
                val request = Request.Builder()
                    .url(trimmed)
                    .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
                    .build()

                client.newCall(request).execute().use { response ->
                    val contentType = response.header("Content-Type")?.lowercase().orEmpty()
                    val disposition = response.header("Content-Disposition")
                    val getCdName = parseContentDisposition(disposition)

                    if (!getCdName.isNullOrBlank()) {
                        cdFileName = getCdName
                        redirectedUrl = response.request.url.toString()
                    }

                    if (response.isSuccessful && contentType.contains("text/html")) {
                        val html = response.body?.string().orEmpty()
                        val doc = Jsoup.parse(html)

                        extractedVideoUrl = doc.selectFirst("meta[property=og:video]")?.attr("content")?.takeIf { it.isNotBlank() }
                            ?: doc.selectFirst("meta[property=og:video:url]")?.attr("content")?.takeIf { it.isNotBlank() }
                            ?: doc.selectFirst("meta[property=og:video:secure_url]")?.attr("content")?.takeIf { it.isNotBlank() }
                            ?: doc.selectFirst("meta[property=twitter:player:stream]")?.attr("content")?.takeIf { it.isNotBlank() }
                            ?: doc.selectFirst("video source")?.attr("src")?.takeIf { it.isNotBlank() }
                            ?: doc.selectFirst("video")?.attr("src")?.takeIf { it.isNotBlank() }

                        ogTitle = doc.selectFirst("meta[property=og:title]")?.attr("content")
                            ?: doc.title()
                        ogImage = doc.selectFirst("meta[property=og:image]")?.attr("content")
                    }
                }
            } catch (_: Exception) {
                // Abaikan jika bukan laman web HTML atau koneksi gagal
            }

            if (!cdFileName.isNullOrBlank()) {
                val finalExt = cdFileName!!.substringAfterLast('.', "").lowercase()
                val isVideo = finalExt in VIDEO_EXTENSIONS || finalExt == "m3u8" || finalExt == "mpd"
                return@runCatching MediaItem(
                    title = cdFileName!!,
                    downloadUrls = listOf(redirectedUrl),
                    isVideo = isVideo,
                    sourcePlatform = "DirectLink",
                    thumbnailUri = null,
                )
            }

            if (!extractedVideoUrl.isNullOrBlank()) {
                val safeTitle = (ogTitle ?: "Video")
                    .replace(Regex("[^a-zA-Z0-9]"), "_")
                    .trim('_')
                    .take(30)
                    .ifBlank { "Direct_Video" }
                val title = "Suzu_${safeTitle}_${System.currentTimeMillis()}.mp4"

                return@runCatching MediaItem(
                    title = title,
                    downloadUrls = listOf(extractedVideoUrl!!),
                    isVideo = true,
                    sourcePlatform = "DirectLink",
                    thumbnailUri = ogImage,
                )
            }

            // Fallback untuk direct file tanpa ekstensi yang dikenal
            val fallbackTitle = if (cleanFileName.contains('.')) {
                cleanFileName
            } else {
                "${cleanFileName}_${System.currentTimeMillis()}"
            }

            MediaItem(
                title = fallbackTitle,
                downloadUrls = listOf(trimmed),
                isVideo = false,
                sourcePlatform = "DirectLink",
                thumbnailUri = null,
            )
        }
    }
}
