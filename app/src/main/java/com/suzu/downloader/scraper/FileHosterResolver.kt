package com.suzu.downloader.scraper

import com.suzu.downloader.R
import com.suzu.downloader.ui.util.AppStrings

import android.util.Base64
import com.suzu.downloader.data.model.MediaFormatOption
import com.suzu.downloader.data.model.MediaItem
import com.suzu.downloader.data.network.NetworkClientProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import org.jsoup.Jsoup
import java.net.URI
import java.net.URLEncoder
import java.nio.charset.StandardCharsets

/**
 * Resolver khusus untuk tautan file-hoster populer tanpa memerlukan login:
 * - MediaFire (file tunggal & folder batch publik)
 * - Google Drive (file publik dengan bypass virus-scan warning & folder publik)
 * - PixelDrain (file tunggal & album/list)
 * - Gofile (file tunggal & folder publik dengan guest accountToken otomatis)
 * - Buzzheavier (file tunggal via HX-Redirect)
 * - MEGA (file publik anonim dengan dekripsi AES-128-CTR on-the-fly)
 */
class FileHosterResolver(
    private val client: OkHttpClient = NetworkClientProvider.defaultClient,
) {

    data class ExpandedFolderEntry(
        val url: String,
        val title: String,
        val sizeBytes: Long? = null,
        val headers: Map<String, String> = emptyMap(),
    )

    class PrivateOrQuotaException(message: String) : Exception(message)

    companion object {
        private val VIDEO_EXTS = setOf("mp4", "mkv", "webm", "mov", "avi", "3gp", "flv", "m4v", "ts")
        private val AUDIO_EXTS = setOf("mp3", "m4a", "aac", "wav", "ogg", "flac", "opus")
        private val ARCHIVE_EXTS = setOf("zip", "rar", "7z", "tar", "gz", "iso")

        private val MEDIAFIRE_FILE_REGEX = Regex(
            """https?://(?:www\.)?mediafire\.com/(?:file|file_premium|download|\?)[a-zA-Z0-9_/?=&.%-]+""",
            RegexOption.IGNORE_CASE,
        )
        private val MEDIAFIRE_FOLDER_REGEX = Regex(
            """https?://(?:www\.)?mediafire\.com/folder/([a-zA-Z0-9]+)""",
            RegexOption.IGNORE_CASE,
        )
        private val MEDIAFIRE_DIRECT_REGEX = Regex(
            """https?://download\d*\.mediafire\.com/[^\s"'<>]+""",
            RegexOption.IGNORE_CASE,
        )

        private val GDRIVE_FOLDER_REGEX = Regex(
            """https?://drive\.google\.com/drive/(?:u/\d+/)?folders/([a-zA-Z0-9_-]+)""",
            RegexOption.IGNORE_CASE,
        )
        private val GDRIVE_FILE_D_REGEX = Regex(
            """https?://(?:drive|docs)\.google\.com/(?:file/d/|uc\b[^#]*?[?&]id=|open\b[^#]*?[?&]id=)([a-zA-Z0-9_-]{10,})""",
            RegexOption.IGNORE_CASE,
        )

        private val PIXELDRAIN_FILE_REGEX = Regex(
            """https?://(?:www\.)?pixeldrain\.com/u/([a-zA-Z0-9_-]+)""",
            RegexOption.IGNORE_CASE,
        )
        private val PIXELDRAIN_LIST_REGEX = Regex(
            """https?://(?:www\.)?pixeldrain\.com/l/([a-zA-Z0-9_-]+)""",
            RegexOption.IGNORE_CASE,
        )
        private val GOFILE_FOLDER_REGEX = Regex(
            """https?://(?:www\.)?gofile\.io/d/([a-zA-Z0-9_-]+)""",
            RegexOption.IGNORE_CASE,
        )
        private val BUZZHEAVIER_FILE_REGEX = Regex(
            """https?://(?:www\.)?(?:buzzheavier\.com|bzzhr\.co)/([a-zA-Z0-9_-]{6,})(?:/.*)?$""",
            RegexOption.IGNORE_CASE,
        )

        private const val GOFILE_DEFAULT_WT = "4fd6sg89d7s6"
        private const val GOFILE_TOKEN_TTL_MS = 25 * 60 * 1000L
        @Volatile
        private var cachedGofileToken: String? = null
        @Volatile
        private var cachedGofileTokenTs: Long = 0L

        const val DESKTOP_UA =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"

        fun isSupportedFileHoster(url: String): Boolean {
            val lower = url.trim().lowercase()
            return lower.contains("mediafire.com/") ||
                lower.contains("drive.google.com/") ||
                lower.contains("drive.usercontent.google.com/") ||
                lower.contains("pixeldrain.com/") ||
                lower.contains("gofile.io/d/") ||
                BUZZHEAVIER_FILE_REGEX.containsMatchIn(url.trim()) ||
                MegaResolver.isMegaFileUrl(url)
        }

        fun isFolderUrl(url: String): Boolean {
            val trimmed = url.trim()
            return MEDIAFIRE_FOLDER_REGEX.containsMatchIn(trimmed) ||
                GDRIVE_FOLDER_REGEX.containsMatchIn(trimmed) ||
                PIXELDRAIN_LIST_REGEX.containsMatchIn(trimmed) ||
                GOFILE_FOLDER_REGEX.containsMatchIn(trimmed)
        }

        fun isArchiveNameOrUrl(nameOrUrl: String): Boolean {
            val clean = nameOrUrl.substringBefore('?').substringBefore('#').lowercase()
            val ext = clean.substringAfterLast('.', "")
            return ext in ARCHIVE_EXTS
        }

        fun inferIsVideo(fileName: String, contentType: String? = null): Boolean {
            val ext = fileName.substringBefore('?').substringAfterLast('.', "").lowercase()
            if (ext in ARCHIVE_EXTS || ext in AUDIO_EXTS) return false
            if (ext in VIDEO_EXTS || ext == "m3u8" || ext == "mpd") return true
            val ct = contentType?.lowercase().orEmpty()
            return ct.startsWith("video/") || ct.contains("mpegurl") || ct.contains("dash+xml")
        }

        fun inferExtension(fileName: String, contentType: String? = null, fallbackIsVideo: Boolean = true): String {
            val ext = fileName.substringBefore('?').substringAfterLast('.', "").lowercase()
            if (ext.isNotBlank() && ext.length <= 5 && ext.all { it.isLetterOrDigit() }) {
                return ext
            }
            val fromMime = DirectLinkScraper.detectExtensionFromContentType(contentType)
            if (!fromMime.isNullOrBlank()) return fromMime
            return if (fallbackIsVideo) "mp4" else "bin"
        }

        fun extractGoogleDriveFileId(url: String): String? {
            val m = GDRIVE_FILE_D_REGEX.find(url)
            if (m != null) return m.groupValues[1]
            return try {
                val query = URI(url).rawQuery ?: return null
                query.split('&').firstNotNullOfOrNull { param ->
                    val parts = param.split('=', limit = 2)
                    if (parts.size == 2 && parts[0] == "id") parts[1].takeIf { it.length >= 10 } else null
                }
            } catch (_: Exception) {
                null
            }
        }

        fun isGoogleDriveQuotaHtml(html: String): Boolean {
            if (html.isBlank()) return false
            return html.contains("Quota exceeded", ignoreCase = true) ||
                html.contains("Too many users have viewed or downloaded", ignoreCase = true) ||
                html.contains("can't view or download this file at this time", ignoreCase = true) ||
                html.contains("can&#39;t view or download this file at this time", ignoreCase = true) ||
                html.contains("kuota unduhan", ignoreCase = true) ||
                html.contains("terlalu banyak pengguna yang melihat atau mengunduh", ignoreCase = true)
        }

        fun isGoogleDrivePrivateOrLoginHtml(html: String, finalUrl: String = ""): Boolean {
            if (finalUrl.contains("accounts.google.com", ignoreCase = true)) return true
            if (html.isBlank()) return false
            return html.contains("You need access", ignoreCase = true) ||
                html.contains("Request access", ignoreCase = true) ||
                html.contains("Anda perlu akses", ignoreCase = true)
        }

        fun isGoogleDriveRateLimitHtml(html: String, finalUrl: String = ""): Boolean {
            if (finalUrl.contains("/sorry/", ignoreCase = true)) return true
            if (html.isBlank()) return false
            return html.contains("unusual traffic", ignoreCase = true) ||
                html.contains("automated queries", ignoreCase = true)
        }
    }

    /**
     * Memecah tautan folder (MediaFire folder, Google Drive public folder, PixelDrain album)
     * menjadi daftar tautan file individual agar bisa dipratinjau / diputar berurutan.
     */
    suspend fun expandFolderIfNeeded(url: String): List<ExpandedFolderEntry>? = withContext(Dispatchers.IO) {
        val trimmed = url.trim()
        MEDIAFIRE_FOLDER_REGEX.find(trimmed)?.let { match ->
            return@withContext expandMediaFireFolder(match.groupValues[1])
        }
        GDRIVE_FOLDER_REGEX.find(trimmed)?.let { match ->
            return@withContext expandGoogleDriveFolder(match.groupValues[1])
        }
        PIXELDRAIN_LIST_REGEX.find(trimmed)?.let { match ->
            return@withContext expandPixelDrainList(match.groupValues[1])
        }
        GOFILE_FOLDER_REGEX.find(trimmed)?.let { match ->
            return@withContext expandGofileFolder(match.groupValues[1])
        }
        null
    }

    suspend fun resolveSingleFile(url: String): Result<MediaItem> = withContext(Dispatchers.IO) {
        runCatching {
            val trimmed = url.trim()
            when {
                trimmed.contains("mediafire.com/", ignoreCase = true) -> {
                    if (MEDIAFIRE_FOLDER_REGEX.containsMatchIn(trimmed)) {
                        val entries = expandMediaFireFolder(MEDIAFIRE_FOLDER_REGEX.find(trimmed)!!.groupValues[1])
                        buildFolderSummaryItem(trimmed, "MediaFire Folder", entries)
                    } else {
                        resolveMediaFireFile(trimmed)
                    }
                }
                trimmed.contains("drive.google.com/", ignoreCase = true) ||
                    trimmed.contains("drive.usercontent.google.com/", ignoreCase = true) -> {
                    if (GDRIVE_FOLDER_REGEX.containsMatchIn(trimmed)) {
                        val entries = expandGoogleDriveFolder(GDRIVE_FOLDER_REGEX.find(trimmed)!!.groupValues[1])
                        buildFolderSummaryItem(trimmed, "Google Drive Folder", entries)
                    } else {
                        resolveGoogleDriveFile(trimmed)
                    }
                }
                trimmed.contains("pixeldrain.com/", ignoreCase = true) -> {
                    val listMatch = PIXELDRAIN_LIST_REGEX.find(trimmed)
                    if (listMatch != null) {
                        val entries = expandPixelDrainList(listMatch.groupValues[1])
                        buildFolderSummaryItem(trimmed, "PixelDrain Album", entries)
                    } else {
                        resolvePixelDrainFile(trimmed)
                    }
                }
                GOFILE_FOLDER_REGEX.containsMatchIn(trimmed) -> {
                    resolveGofileContent(trimmed, GOFILE_FOLDER_REGEX.find(trimmed)!!.groupValues[1])
                }
                BUZZHEAVIER_FILE_REGEX.containsMatchIn(trimmed) -> {
                    resolveBuzzheavierFile(trimmed, BUZZHEAVIER_FILE_REGEX.find(trimmed)!!.groupValues[1])
                }
                MegaResolver.isMegaFileUrl(trimmed) -> {
                    MegaResolver(client).resolveAsMediaItem(trimmed)
                }
                else -> throw IllegalArgumentException("Unsupported file hoster URL")
            }
        }
    }

    private fun buildFolderSummaryItem(
        sourceUrl: String,
        title: String,
        entries: List<ExpandedFolderEntry>,
    ): MediaItem {
        if (entries.isEmpty()) {
            throw IllegalStateException(AppStrings.get(R.string.err_hoster_folder_empty_or_private, "Folder is empty or private"))
        }
        val first = entries.first()
        val isVid = inferIsVideo(first.title)
        val options = entries.mapIndexed { idx, entry ->
            val ext = inferExtension(entry.title, fallbackIsVideo = inferIsVideo(entry.title))
            MediaFormatOption(
                id = "folder_item_$idx",
                label = entry.title,
                downloadUrl = entry.url,
                isVideo = inferIsVideo(entry.title),
                fileSizeEstimate = entry.sizeBytes,
                ext = ext,
            )
        }
        return MediaItem(
            title = title,
            downloadUrls = entries.map { it.url },
            isVideo = isVid,
            sourcePlatform = "DirectLink",
            formatOptions = options,
            isCarousel = entries.size > 1,
            sourceUrl = sourceUrl,
            customHeaders = first.headers,
        )
    }

    private fun resolveMediaFireFile(url: String): MediaItem {
        // Jika sudah berupa URL download langsung downloadXXXX.mediafire.com
        if (MEDIAFIRE_DIRECT_REGEX.containsMatchIn(url)) {
            val fileName = DirectLinkScraper.sanitizeFileName(
                url.substringBefore('?').substringAfterLast('/').ifBlank { "mediafire_video.mp4" }
            )
            val isVid = inferIsVideo(fileName)
            val ext = inferExtension(fileName, fallbackIsVideo = isVid)
            return MediaItem(
                title = fileName,
                downloadUrls = listOf(url),
                isVideo = isVid,
                sourcePlatform = "DirectLink",
                formatOptions = listOf(
                    MediaFormatOption(
                        id = "mediafire_direct",
                        label = if (isVid) "Video ($ext)" else AppStrings.get(R.string.format_file_ext, "File (%s)", ext),
                        downloadUrl = url,
                        isVideo = isVid,
                        ext = ext,
                    )
                ),
                sourceUrl = url,
            )
        }

        val req = Request.Builder()
            .url(url)
            .header("User-Agent", DESKTOP_UA)
            .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
            .build()

        val html = client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) {
                throw IllegalStateException("MediaFire HTTP ${resp.code}")
            }
            val ct = resp.header("Content-Type")?.lowercase().orEmpty()
            // Jika langsung redirect ke binary file
            if (!ct.contains("text/html")) {
                val cdName = DirectLinkScraper.parseContentDisposition(resp.header("Content-Disposition"))
                val finalUrl = resp.request.url.toString()
                val name = cdName ?: finalUrl.substringBefore('?').substringAfterLast('/').ifBlank { "mediafire_file" }
                val isVid = inferIsVideo(name, ct)
                val ext = inferExtension(name, ct, isVid)
                val size = resp.header("Content-Length")?.toLongOrNull()
                return MediaItem(
                    title = name,
                    downloadUrls = listOf(finalUrl),
                    isVideo = isVid,
                    sourcePlatform = "DirectLink",
                    formatOptions = listOf(
                        MediaFormatOption(
                            id = "mediafire_direct",
                            label = if (isVid) "Video ($ext)" else AppStrings.get(R.string.format_file_ext, "File (%s)", ext),
                            downloadUrl = finalUrl,
                            isVideo = isVid,
                            fileSizeEstimate = size,
                            ext = ext,
                        )
                    ),
                    sourceUrl = url,
                )
            }
            resp.body?.string().orEmpty()
        }

        val doc = Jsoup.parse(html, url)
        val dlBtn = doc.selectFirst("a#downloadButton") ?: doc.selectFirst("a.input.popsok")
        var directUrl = dlBtn?.attr("href")?.takeIf { it.startsWith("http", ignoreCase = true) }

        if (directUrl == null) {
            val scrambled = dlBtn?.attr("data-scrambled-url")?.trim()
            if (!scrambled.isNullOrBlank()) {
                directUrl = try {
                    String(Base64.decode(scrambled, Base64.DEFAULT), StandardCharsets.UTF_8)
                        .takeIf { it.startsWith("http", ignoreCase = true) }
                } catch (_: Exception) {
                    null
                }
            }
        }

        if (directUrl == null) {
            directUrl = MEDIAFIRE_DIRECT_REGEX.find(html)?.value
        }

        if (directUrl.isNullOrBlank()) {
            throw IllegalStateException(AppStrings.get(R.string.err_hoster_mediafire_not_found, "MediaFire download link not found (file may be deleted or require captcha)"))
        }

        val rawTitle = doc.selectFirst(".dl-btn-label")?.attr("title")?.takeIf { it.isNotBlank() }
            ?: doc.selectFirst(".dl-btn-label")?.text()?.takeIf { it.isNotBlank() }
            ?: doc.selectFirst("div.filename")?.text()?.takeIf { it.isNotBlank() }
            ?: doc.selectFirst("meta[property=og:title]")?.attr("content")?.takeIf { it.isNotBlank() }
            ?: directUrl.substringBefore('?').substringAfterLast('/')

        val fileName = DirectLinkScraper.sanitizeFileName(rawTitle).ifBlank { "mediafire_file" }
        val isVid = inferIsVideo(fileName)
        val ext = inferExtension(fileName, fallbackIsVideo = isVid)

        return MediaItem(
            title = fileName,
            downloadUrls = listOf(directUrl),
            isVideo = isVid,
            sourcePlatform = "DirectLink",
            formatOptions = listOf(
                MediaFormatOption(
                    id = "mediafire_direct",
                    label = if (isVid) "Video ($ext)" else AppStrings.get(R.string.format_file_ext, "File (%s)", ext),
                    downloadUrl = directUrl,
                    isVideo = isVid,
                    ext = ext,
                )
            ),
            sourceUrl = url,
        )
    }

    private fun expandMediaFireFolder(folderKey: String): List<ExpandedFolderEntry> {
        val apiUrl =
            "https://www.mediafire.com/api/1.5/folder/get_content.php?content_type=files&filter=all&order_by=name&order_direction=asc&chunk=1&folder_key=$folderKey&response_format=json"
        val req = Request.Builder()
            .url(apiUrl)
            .header("User-Agent", DESKTOP_UA)
            .header("Accept", "application/json")
            .build()

        val jsonStr = client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) throw IllegalStateException("MediaFire folder HTTP ${resp.code}")
            resp.body?.string().orEmpty()
        }

        val root = JSONObject(jsonStr)
        val responseObj = root.optJSONObject("response") ?: return emptyList()
        val folderContent = responseObj.optJSONObject("folder_content") ?: return emptyList()
        val filesArr = folderContent.optJSONArray("files") ?: return emptyList()

        val entries = mutableListOf<ExpandedFolderEntry>()
        for (i in 0 until filesArr.length()) {
            val fileObj = filesArr.optJSONObject(i) ?: continue
            val quickKey = fileObj.optString("quickkey").trim()
            val fileName = fileObj.optString("filename").trim()
            val size = fileObj.optString("size").toLongOrNull()
            val normalDownload = fileObj.optJSONObject("links")?.optString("normal_download")?.trim()
            val fileUrl = normalDownload?.takeIf { it.startsWith("http") }
                ?: if (quickKey.isNotBlank()) {
                    val encodedName = URLEncoder.encode(fileName.ifBlank { "file" }, "UTF-8")
                    "https://www.mediafire.com/file/$quickKey/$encodedName/file"
                } else {
                    continue
                }

            entries.add(
                ExpandedFolderEntry(
                    url = fileUrl,
                    title = fileName.ifBlank { quickKey },
                    sizeBytes = size,
                )
            )
        }
        return entries
    }

    private fun resolveGoogleDriveFile(url: String): MediaItem {
        val fileId = extractGoogleDriveFileId(url)
            ?: throw IllegalArgumentException(AppStrings.get(R.string.err_hoster_gdrive_invalid_id, "Invalid Google Drive file ID"))

        var fileName: String? = null
        val viewUrl = "https://drive.google.com/file/d/$fileId/view"
        try {
            val viewReq = Request.Builder()
                .url(viewUrl)
                .header("User-Agent", DESKTOP_UA)
                .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
                .build()
            client.newCall(viewReq).execute().use { resp ->
                val finalUrl = resp.request.url.toString()
                if (finalUrl.contains("accounts.google.com", ignoreCase = true)) {
                    throw PrivateOrQuotaException("Google Drive file requires login (private)")
                }
                val html = resp.body?.string().orEmpty()
                if (html.contains("You need access", ignoreCase = true) ||
                    html.contains("Request access", ignoreCase = true)
                ) {
                    throw PrivateOrQuotaException("Google Drive file is private")
                }
                val doc = Jsoup.parse(html)
                val rawOg = doc.selectFirst("meta[property=og:title]")?.attr("content")
                    ?: doc.title()
                val cleaned = rawOg
                    .removeSuffix(" - Google Drive")
                    .removeSuffix(" - Google Docs")
                    .trim()
                if (cleaned.isNotBlank() && !cleaned.equals("Google Drive", ignoreCase = true)) {
                    fileName = DirectLinkScraper.sanitizeFileName(cleaned)
                }
            }
        } catch (e: PrivateOrQuotaException) {
            throw e
        } catch (_: Exception) {
            // Lanjutkan dengan probe direct download
        }

        val initialDownloadUrl = "https://drive.usercontent.google.com/download?id=$fileId&export=download&confirm=t"
        var resolvedUrl = initialDownloadUrl
        var detectedMime: String? = null
        var detectedSize: Long? = null

        // Gunakan open-ended Range ("bytes=0-") alih-alih "bytes=0-0":
        // Google Drive masih meloloskan range kecil terbatas (bytes=0-0 / 64 KB) dengan HTTP 206
        // meski kuota unduhan 24 jam berkas sudah habis, dan baru mengembalikan HTML "Quota exceeded"
        // pada permintaan unduhan penuh / range terbuka. Call langsung dibatalkan setelah membaca header
        // bila respons biner agar tidak mengunduh body berkas.
        val probeReq = Request.Builder()
            .url(initialDownloadUrl)
            .header("User-Agent", DESKTOP_UA)
            .header("Range", "bytes=0-")
            .build()

        val probeCall = client.newCall(probeReq)
        probeCall.execute().use { resp ->
            val finalRespUrl = resp.request.url.toString()
            if (finalRespUrl.contains("accounts.google.com", ignoreCase = true)) {
                probeCall.cancel()
                throw PrivateOrQuotaException("Google Drive file requires login (private)")
            }
            val ct = resp.header("Content-Type")?.substringBefore(';')?.trim()?.lowercase().orEmpty()
            val cdName = DirectLinkScraper.parseContentDisposition(resp.header("Content-Disposition"))
            if (!cdName.isNullOrBlank()) {
                fileName = cdName
            }

            if (ct.contains("text/html") || ct.contains("application/xhtml")) {
                val html = resp.body?.string().orEmpty()
                if (isGoogleDriveQuotaHtml(html)) {
                    throw PrivateOrQuotaException("Google Drive download quota exceeded")
                }
                if (isGoogleDrivePrivateOrLoginHtml(html, finalRespUrl)) {
                    throw PrivateOrQuotaException("Google Drive file is private")
                }
                if (isGoogleDriveRateLimitHtml(html, finalRespUrl)) {
                    throw PrivateOrQuotaException("Google Drive rate limit exceeded")
                }
                val doc = Jsoup.parse(html, finalRespUrl)
                val form = doc.selectFirst("form#download-form")
                if (form != null) {
                    val action = form.attr("action").ifBlank { "https://drive.usercontent.google.com/download" }
                    val params = form.select("input[type=hidden]").mapNotNull { inp ->
                        val k = inp.attr("name").trim()
                        val v = inp.attr("value").trim()
                        if (k.isNotBlank()) {
                            "${URLEncoder.encode(k, "UTF-8")}=${URLEncoder.encode(v, "UTF-8")}"
                        } else null
                    }
                    if (params.isNotEmpty()) {
                        val sep = if (action.contains('?')) "&" else "?"
                        resolvedUrl = action + sep + params.joinToString("&")
                    }
                } else {
                    throw PrivateOrQuotaException("Google Drive file cannot be accessed publicly")
                }
            } else {
                resolvedUrl = finalRespUrl
                detectedMime = ct
                val cr = resp.header("Content-Range")
                detectedSize = cr?.substringAfterLast('/')?.toLongOrNull()?.takeIf { it > 0L }
                    ?: resp.header("Content-Length")?.toLongOrNull()?.takeIf { it > 1L }
                // Batalkan stream biner segera setelah metadata header dibaca
                probeCall.cancel()
            }
        }

        val finalTitle = fileName?.takeIf { it.isNotBlank() } ?: "gdrive_$fileId.mp4"
        val isVid = inferIsVideo(finalTitle, detectedMime)
        val ext = inferExtension(finalTitle, detectedMime, isVid)
        val thumb = if (isVid) "https://drive.google.com/thumbnail?id=$fileId&sz=w640" else null

        return MediaItem(
            title = finalTitle,
            downloadUrls = listOf(resolvedUrl),
            isVideo = isVid,
            sourcePlatform = "DirectLink",
            thumbnailUri = thumb,
            formatOptions = listOf(
                MediaFormatOption(
                    id = "gdrive_direct",
                    label = if (isVid) "Video ($ext)" else AppStrings.get(R.string.format_file_ext, "File (%s)", ext),
                    downloadUrl = resolvedUrl,
                    isVideo = isVid,
                    fileSizeEstimate = detectedSize,
                    ext = ext,
                )
            ),
            sourceUrl = viewUrl,
        )
    }

    private fun expandGoogleDriveFolder(folderId: String): List<ExpandedFolderEntry> {
        val embedUrl = "https://drive.google.com/embeddedfolderview?id=$folderId#list"
        val req = Request.Builder()
            .url(embedUrl)
            .header("User-Agent", DESKTOP_UA)
            .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
            .build()

        val html = client.newCall(req).execute().use { resp ->
            val finalUrl = resp.request.url.toString()
            if (finalUrl.contains("accounts.google.com", ignoreCase = true)) {
                throw PrivateOrQuotaException("Google Drive folder is private")
            }
            if (!resp.isSuccessful) {
                throw IllegalStateException("Google Drive folder HTTP ${resp.code}")
            }
            resp.body?.string().orEmpty()
        }

        val doc = Jsoup.parse(html, embedUrl)
        val entries = mutableListOf<ExpandedFolderEntry>()
        val seenIds = mutableSetOf<String>()

        doc.select("div.flip-entry").forEach { entry ->
            val rawId = entry.id()
            val fileId = rawId.removePrefix("entry-").trim()
            if (fileId.length >= 10 && seenIds.add(fileId)) {
                val title = entry.selectFirst(".flip-entry-title")?.text()?.trim()
                    ?: "gdrive_$fileId"
                entries.add(
                    ExpandedFolderEntry(
                        url = "https://drive.google.com/file/d/$fileId/view",
                        title = title,
                    )
                )
            }
        }

        // Fallback link parsing jika struktur flip-entry berbeda
        if (entries.isEmpty()) {
            doc.select("a[href*=/file/d/]").forEach { link ->
                val href = link.attr("href")
                val id = extractGoogleDriveFileId(href)
                if (!id.isNullOrBlank() && seenIds.add(id)) {
                    val title = link.text().trim().ifBlank { "gdrive_$id" }
                    entries.add(
                        ExpandedFolderEntry(
                            url = "https://drive.google.com/file/d/$id/view",
                            title = title,
                        )
                    )
                }
            }
        }

        return entries.sortedBy { it.title }
    }

    private fun resolvePixelDrainFile(url: String): MediaItem {
        val match = PIXELDRAIN_FILE_REGEX.find(url)
            ?: throw IllegalArgumentException(AppStrings.get(R.string.err_hoster_pixeldrain_invalid_url, "Invalid PixelDrain URL"))
        val fileId = match.groupValues[1]
        val infoUrl = "https://pixeldrain.com/api/file/$fileId/info"
        val req = Request.Builder()
            .url(infoUrl)
            .header("User-Agent", DESKTOP_UA)
            .header("Accept", "application/json")
            .build()

        val json = client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) throw IllegalStateException("PixelDrain HTTP ${resp.code}")
            JSONObject(resp.body?.string().orEmpty())
        }

        if (!json.optBoolean("success", true)) {
            throw IllegalStateException(json.optString("message", AppStrings.get(R.string.err_hoster_pixeldrain_read_failed, "Failed to read PixelDrain file")))
        }

        val name = DirectLinkScraper.sanitizeFileName(
            json.optString("name").ifBlank { "pixeldrain_$fileId.mp4" }
        )
        val size = json.optLong("size").takeIf { it > 0L }
        val mime = json.optString("mime_type").takeIf { it.isNotBlank() }
        val isVid = inferIsVideo(name, mime)
        val ext = inferExtension(name, mime, isVid)
        val directUrl = "https://pixeldrain.com/api/file/$fileId"
        val thumbUrl = if (isVid) "https://pixeldrain.com/api/file/$fileId/thumbnail" else null

        return MediaItem(
            title = name,
            downloadUrls = listOf(directUrl),
            isVideo = isVid,
            sourcePlatform = "DirectLink",
            thumbnailUri = thumbUrl,
            formatOptions = listOf(
                MediaFormatOption(
                    id = "pixeldrain_direct",
                    label = if (isVid) "Video ($ext)" else AppStrings.get(R.string.format_file_ext, "File (%s)", ext),
                    downloadUrl = directUrl,
                    isVideo = isVid,
                    fileSizeEstimate = size,
                    ext = ext,
                )
            ),
            sourceUrl = url,
        )
    }

    private fun expandPixelDrainList(listId: String): List<ExpandedFolderEntry> {
        val apiUrl = "https://pixeldrain.com/api/list/$listId"
        val req = Request.Builder()
            .url(apiUrl)
            .header("User-Agent", DESKTOP_UA)
            .header("Accept", "application/json")
            .build()

        val json = client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) throw IllegalStateException("PixelDrain album HTTP ${resp.code}")
            JSONObject(resp.body?.string().orEmpty())
        }

        val filesArr = json.optJSONArray("files") ?: return emptyList()
        val entries = mutableListOf<ExpandedFolderEntry>()
        for (i in 0 until filesArr.length()) {
            val fileObj = filesArr.optJSONObject(i) ?: continue
            val id = fileObj.optString("id").trim()
            if (id.isBlank()) continue
            val name = fileObj.optString("name").trim().ifBlank { "pixeldrain_$id" }
            val size = fileObj.optLong("size").takeIf { it > 0L }
            entries.add(
                ExpandedFolderEntry(
                    url = "https://pixeldrain.com/u/$id",
                    title = name,
                    sizeBytes = size,
                )
            )
        }
        return entries
    }

    private fun obtainGofileGuestToken(): String {
        val now = System.currentTimeMillis()
        val cached = cachedGofileToken
        if (!cached.isNullOrBlank() && (now - cachedGofileTokenTs) < GOFILE_TOKEN_TTL_MS) {
            return cached
        }
        val req = Request.Builder()
            .url("https://api.gofile.io/accounts")
            .post("{}".toRequestBody("application/json; charset=utf-8".toMediaType()))
            .header("User-Agent", DESKTOP_UA)
            .header("Accept", "application/json")
            .build()

        val token = client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) throw IllegalStateException("Gofile auth HTTP ${resp.code}")
            val json = JSONObject(resp.body?.string().orEmpty())
            json.optJSONObject("data")?.optString("token")?.takeIf { it.isNotBlank() }
                ?: throw IllegalStateException(AppStrings.get(R.string.err_hoster_gofile_guest_failed, "Failed to create Gofile guest session"))
        }
        cachedGofileToken = token
        cachedGofileTokenTs = now
        return token
    }

    private fun expandGofileFolder(contentId: String): List<ExpandedFolderEntry> {
        val token = obtainGofileGuestToken()
        val apiUrl = "https://api.gofile.io/contents/$contentId?wt=$GOFILE_DEFAULT_WT"
        val req = Request.Builder()
            .url(apiUrl)
            .header("User-Agent", DESKTOP_UA)
            .header("Accept", "application/json")
            .header("Authorization", "Bearer $token")
            .header("Origin", "https://gofile.io")
            .header("Referer", "https://gofile.io/")
            .build()

        val json = client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) throw IllegalStateException("Gofile HTTP ${resp.code}")
            JSONObject(resp.body?.string().orEmpty())
        }

        val status = json.optString("status")
        if (!status.equals("ok", ignoreCase = true)) {
            throw IllegalStateException("Gofile mengembalikan status: ${status.ifBlank { "error" }}")
        }

        val data = json.optJSONObject("data") ?: return emptyList()
        val children = data.optJSONObject("children") ?: return emptyList()
        val headers = mapOf(
            "Cookie" to "accountToken=$token",
            "Referer" to "https://gofile.io/",
            "User-Agent" to DESKTOP_UA,
        )
        val entries = mutableListOf<ExpandedFolderEntry>()
        val keys = children.keys()
        while (keys.hasNext()) {
            val childObj = children.optJSONObject(keys.next()) ?: continue
            if (!childObj.optString("type").equals("file", ignoreCase = true)) continue
            val link = childObj.optString("link").trim()
            if (link.isBlank()) continue
            val name = DirectLinkScraper.sanitizeFileName(
                childObj.optString("name").ifBlank { link.substringAfterLast('/') }
            ).ifBlank { "gofile_file" }
            val size = childObj.optLong("size").takeIf { it > 0L }
            entries.add(
                ExpandedFolderEntry(
                    url = link,
                    title = name,
                    sizeBytes = size,
                    headers = headers,
                )
            )
        }
        return entries.sortedBy { it.title.lowercase() }
    }

    private fun resolveGofileContent(sourceUrl: String, contentId: String): MediaItem {
        val entries = expandGofileFolder(contentId)
        if (entries.isEmpty()) {
            throw IllegalStateException(AppStrings.get(R.string.err_hoster_gofile_empty_or_protected, "Gofile folder is empty or password-protected"))
        }
        if (entries.size == 1) {
            val single = entries.first()
            val isVid = inferIsVideo(single.title)
            val ext = inferExtension(single.title, fallbackIsVideo = isVid)
            return MediaItem(
                title = single.title,
                downloadUrls = listOf(single.url),
                isVideo = isVid,
                sourcePlatform = "DirectLink",
                formatOptions = listOf(
                    MediaFormatOption(
                        id = "gofile_direct",
                        label = if (isVid) "Video ($ext)" else AppStrings.get(R.string.format_file_ext, "File (%s)", ext),
                        downloadUrl = single.url,
                        isVideo = isVid,
                        fileSizeEstimate = single.sizeBytes,
                        ext = ext,
                    )
                ),
                sourceUrl = sourceUrl,
                customHeaders = single.headers,
            )
        }
        return buildFolderSummaryItem(sourceUrl, "Gofile Folder", entries)
    }

    private fun resolveBuzzheavierFile(url: String, fileId: String): MediaItem {
        val baseHost = try {
            val uri = URI(url)
            "${uri.scheme ?: "https"}://${uri.host ?: "buzzheavier.com"}"
        } catch (_: Exception) {
            "https://buzzheavier.com"
        }
        val pageUrl = "$baseHost/$fileId"

        val pageReq = Request.Builder()
            .url(pageUrl)
            .header("User-Agent", DESKTOP_UA)
            .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
            .build()

        var titleHint: String? = null
        client.newCall(pageReq).execute().use { resp ->
            if (resp.isSuccessful) {
                val html = resp.body?.string().orEmpty()
                val doc = Jsoup.parse(html, pageUrl)
                titleHint = doc.selectFirst("span.text-2xl")?.text()?.takeIf { it.isNotBlank() }
                    ?: doc.selectFirst("meta[property=og:title]")?.attr("content")?.takeIf { it.isNotBlank() }
                    ?: doc.title().substringBefore(" - Buzzheavier").trim().takeIf { it.isNotBlank() }
            }
        }

        val noRedirectClient = client.newBuilder()
            .followRedirects(false)
            .followSslRedirects(false)
            .build()

        val dlReq = Request.Builder()
            .url("$pageUrl/download")
            .header("User-Agent", DESKTOP_UA)
            .header("HX-Current-URL", pageUrl)
            .header("HX-Request", "true")
            .header("Referer", pageUrl)
            .build()

        val rawRedirect = noRedirectClient.newCall(dlReq).execute().use { resp ->
            resp.header("HX-Redirect")?.takeIf { it.isNotBlank() }
                ?: resp.header("Location")?.takeIf { it.isNotBlank() }
        } ?: throw IllegalStateException(AppStrings.get(R.string.err_hoster_buzzheavier_not_found, "Buzzheavier download link not found"))

        val directUrl = if (rawRedirect.startsWith("http://", ignoreCase = true) ||
            rawRedirect.startsWith("https://", ignoreCase = true)
        ) {
            rawRedirect
        } else {
            URI(pageUrl).resolve(rawRedirect).toString()
        }

        val rawName = titleHint?.takeIf { it.isNotBlank() }
            ?: directUrl.substringBefore('?').substringAfterLast('/').ifBlank { "buzzheavier_$fileId" }
        val fileName = DirectLinkScraper.sanitizeFileName(rawName).ifBlank { "buzzheavier_$fileId" }
        val isVid = inferIsVideo(fileName)
        val ext = inferExtension(fileName, fallbackIsVideo = isVid)
        val headers = mapOf(
            "Referer" to pageUrl,
            "User-Agent" to DESKTOP_UA,
        )

        return MediaItem(
            title = fileName,
            downloadUrls = listOf(directUrl),
            isVideo = isVid,
            sourcePlatform = "DirectLink",
            formatOptions = listOf(
                MediaFormatOption(
                    id = "buzzheavier_direct",
                    label = if (isVid) "Video ($ext)" else AppStrings.get(R.string.format_file_ext, "File (%s)", ext),
                    downloadUrl = directUrl,
                    isVideo = isVid,
                    ext = ext,
                )
            ),
            sourceUrl = pageUrl,
            customHeaders = headers,
        )
    }
}
