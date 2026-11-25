package com.suzu.downloader.sniffer

import android.content.Context
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import com.suzu.downloader.data.network.NetworkClientProvider
import com.suzu.downloader.scraper.DirectLinkScraper
import com.suzu.downloader.scraper.FileHosterResolver
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream

/**
 * Utilitas untuk mengekstrak metadata mendalam dari media yang dicegat sniffer:
 * - Ukuran file (Content-Length / Content-Range via HTTP HEAD/Probe)
 * - Kualitas / Resolusi (1080p FHD, 720p HD, 4K, Audio bitrate)
 * - Durasi waktu
 * - Frame thumbnail visual cuplikan video
 */
object SnifferMetadataResolver {

    private val client: OkHttpClient
        get() = NetworkClientProvider.defaultClient

    private val QUALITY_REGEX = Regex(
        """(?i)(?:^|[\W_])(2160p|4k|1440p|2k|1080p|1080|720p|720|480p|480|360p|360|320k|256k|192k|128k)(?:[\W_]|$)"""
    )

    private val RESOLUTION_DIMENSION_REGEX = Regex(
        """(?i)(?:^|[\W_])(\d{3,4})x(\d{3,4})(?:[\W_]|$)"""
    )

    /**
     * Mengekstrak label kualitas (misal: "1080p FHD", "720p HD") dari teks URL atau judul.
     */
    fun extractQualityFromText(text: String): String? {
        val lower = text.lowercase()
        val matchDim = RESOLUTION_DIMENSION_REGEX.find(lower)
        if (matchDim != null) {
            val h = matchDim.groupValues[2].toIntOrNull() ?: matchDim.groupValues[1].toIntOrNull()
            if (h != null) {
                return formatHeightToQuality(h)
            }
        }

        val match = QUALITY_REGEX.find(lower) ?: return null
        val token = match.groupValues[1].lowercase()
        return when {
            token == "2160p" || token == "4k" -> "4K UHD"
            token == "1440p" || token == "2k" -> "2K QHD"
            token == "1080p" || token == "1080" -> "1080p FHD"
            token == "720p" || token == "720" -> "720p HD"
            token == "480p" || token == "480" -> "480p SD"
            token == "360p" || token == "360" -> "360p"
            token.endsWith("k") -> "$token"
            else -> token.uppercase()
        }
    }

    private fun formatHeightToQuality(height: Int): String {
        return when {
            height >= 2160 -> "4K UHD"
            height >= 1440 -> "2K QHD"
            height >= 1080 -> "1080p FHD"
            height >= 720 -> "720p HD"
            height >= 480 -> "480p SD"
            height >= 360 -> "360p"
            else -> "${height}p"
        }
    }

    /**
     * Memperkaya SniffedMediaItem dengan ukuran file, resolusi, durasi, dan thumbnail secara asinkron.
     */
    private data class HttpProbeResult(
        val sizeBytes: Long? = null,
        val contentType: String? = null,
        val fileName: String? = null,
    )

    suspend fun resolveMetadata(
        context: Context,
        item: SniffedMediaItem,
    ): SniffedMediaItem = withContext(Dispatchers.IO) {
        var title = item.title
        var sizeBytes = item.sizeBytes
        var mimeType = item.mimeType
        var isHls = item.isHls
        var isDash = item.isDash
        var isVideo = item.isVideo
        var quality = item.quality ?: extractQualityFromText("${item.title} ${item.url}")
        var durationMs = item.durationMs
        var thumbnailUri = item.thumbnailUri

        // 1. Ekstrak Ukuran File (Content-Length), Content-Disposition, & Content-Type sebenarnya
        val needsNameFix = title.endsWith(".bin", ignoreCase = true) || !title.contains('.')
        if (sizeBytes == null || sizeBytes <= 0 || mimeType.isNullOrBlank() || (!isHls && !isDash) || needsNameFix) {
            val probe = probeContentLengthAndType(item)
            if ((sizeBytes == null || sizeBytes <= 0) && probe.sizeBytes != null && probe.sizeBytes > 0) {
                sizeBytes = probe.sizeBytes
            }
            if (needsNameFix && !probe.fileName.isNullOrBlank() && !probe.fileName.endsWith(".bin", ignoreCase = true)) {
                title = probe.fileName
            }
            val probedMime = probe.contentType?.substringBefore(';')?.trim()?.lowercase()
            if (!probedMime.isNullOrBlank()) {
                when {
                    probedMime.contains("mpegurl") -> {
                        mimeType = probedMime
                        isHls = true
                        isVideo = true
                    }
                    probedMime.contains("dash+xml") -> {
                        mimeType = probedMime
                        isDash = true
                        isVideo = true
                    }
                    probedMime.startsWith("audio/") -> {
                        mimeType = probedMime
                        isVideo = false
                    }
                    probedMime.startsWith("video/") -> {
                        mimeType = probedMime
                        isVideo = true
                    }
                }
            }
            if (FileHosterResolver.isArchiveNameOrUrl(title) || FileHosterResolver.isArchiveNameOrUrl(item.url) ||
                title.endsWith(".bin", ignoreCase = true)
            ) {
                isVideo = false
                quality = null
            }
        }

        // 2. Jika HLS (.m3u8), periksa Master Playlist untuk resolusi varian stream
        if (isHls && quality == null) {
            quality = probeHlsMasterPlaylist(item)
        }

        // 3. Jika berkas video biner langsung (.mp4, .mkv, .webm), gunakan MediaMetadataRetriever berbatas waktu
        val hasLocalThumbnail = !thumbnailUri.isNullOrBlank() &&
                !thumbnailUri.startsWith("http://", ignoreCase = true) &&
                !thumbnailUri.startsWith("https://", ignoreCase = true)

        if (isVideo && !isHls && !isDash &&
            !FileHosterResolver.isArchiveNameOrUrl(title) &&
            !FileHosterResolver.isArchiveNameOrUrl(item.url) &&
            (quality == null || !hasLocalThumbnail || durationMs == null)
        ) {
            val probed = probeMediaMetadataRetriever(context, item)
            if (probed != null) {
                if (quality == null && probed.quality != null) quality = probed.quality
                if (durationMs == null && probed.durationMs != null) durationMs = probed.durationMs
                if (probed.thumbnailUri != null) thumbnailUri = probed.thumbnailUri
            }
        }

        item.copy(
            title = title,
            mimeType = mimeType,
            isHls = isHls,
            isDash = isDash,
            isVideo = isVideo,
            sizeBytes = sizeBytes,
            quality = quality,
            durationMs = durationMs,
            thumbnailUri = thumbnailUri,
        )
    }

    private fun probeContentLengthAndType(item: SniffedMediaItem): HttpProbeResult {
        var discoveredMime: String? = null
        var discoveredName: String? = null
        return try {
            val cleanHeaders = item.headers.filterKeys {
                !it.equals("Range", ignoreCase = true) &&
                !it.equals("Accept-Encoding", ignoreCase = true) &&
                !it.equals("If-None-Match", ignoreCase = true)
            }

            // Coba HTTP HEAD terlebih dahulu
            val headReq = Request.Builder().url(item.url).head()
            cleanHeaders.forEach { (k, v) -> headReq.header(k, v) }
            val headResponse = client.newCall(headReq.build()).execute()
            headResponse.use { resp ->
                if (resp.isSuccessful) {
                    discoveredMime = resp.header("Content-Type") ?: discoveredMime
                    discoveredName = DirectLinkScraper.parseContentDisposition(resp.header("Content-Disposition")) ?: discoveredName
                    val len = resp.header("Content-Length")?.toLongOrNull()
                    if (len != null && len > 0) {
                        return HttpProbeResult(sizeBytes = len, contentType = discoveredMime, fileName = discoveredName)
                    }
                }
            }

            // Fallback: Range probe bytes=0-0
            val rangeReq = Request.Builder().url(item.url).get().header("Range", "bytes=0-0")
            cleanHeaders.forEach { (k, v) -> rangeReq.header(k, v) }
            client.newCall(rangeReq.build()).execute().use { resp ->
                discoveredMime = resp.header("Content-Type") ?: discoveredMime
                discoveredName = DirectLinkScraper.parseContentDisposition(resp.header("Content-Disposition")) ?: discoveredName
                val contentRange = resp.header("Content-Range")
                if (!contentRange.isNullOrBlank()) {
                    val total = contentRange.substringAfterLast('/').toLongOrNull()
                    if (total != null && total > 0) {
                        return HttpProbeResult(sizeBytes = total, contentType = discoveredMime, fileName = discoveredName)
                    }
                }
                val len = resp.header("Content-Length")?.toLongOrNull()
                if (len != null && len > 1) {
                    return HttpProbeResult(sizeBytes = len, contentType = discoveredMime, fileName = discoveredName)
                }
            }
            HttpProbeResult(sizeBytes = null, contentType = discoveredMime, fileName = discoveredName)
        } catch (_: Exception) {
            HttpProbeResult(sizeBytes = null, contentType = discoveredMime, fileName = discoveredName)
        }
    }

    private fun probeHlsMasterPlaylist(item: SniffedMediaItem): String? {
        return try {
            val req = Request.Builder().url(item.url).get()
            item.headers.forEach { (k, v) ->
                if (!k.equals("Range", ignoreCase = true)) req.header(k, v)
            }
            client.newCall(req.build()).execute().use { resp ->
                if (!resp.isSuccessful) return null
                val body = resp.body?.string() ?: return null
                if (body.contains("#EXT-X-STREAM-INF")) {
                    val resolutions = Regex("""RESOLUTION=(\d+x\d+)""").findAll(body)
                        .map { it.groupValues[1] }
                        .toList()
                    val highest = resolutions.maxByOrNull { res ->
                        val h = res.substringAfter('x').toIntOrNull() ?: 0
                        h
                    }
                    if (highest != null) {
                        val h = highest.substringAfter('x').toIntOrNull() ?: 0
                        return formatHeightToQuality(h)
                    }
                }
                null
            }
        } catch (_: Exception) {
            null
        }
    }

    private data class RetrieverResult(
        val quality: String?,
        val durationMs: Long?,
        val thumbnailUri: String?,
    )

    private suspend fun probeMediaMetadataRetriever(
        context: Context,
        item: SniffedMediaItem,
    ): RetrieverResult? = withTimeoutOrNull(4000L) {
        val retriever = MediaMetadataRetriever()
        try {
            retriever.setDataSource(item.url, item.headers)

            val width = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull()
            val height = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull()
            val dur = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull()

            val quality = if (height != null && height > 0) {
                formatHeightToQuality(height)
            } else null

            var thumbPath: String? = null
            val bitmap = try {
                retriever.getFrameAtTime(1000000L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                    ?: retriever.getFrameAtTime()
                    ?: retriever.getFrameAtTime(0L, MediaMetadataRetriever.OPTION_CLOSEST)
            } catch (_: Throwable) {
                null
            }
            if (bitmap != null) {
                val stagingDir = File(context.externalCacheDir ?: context.cacheDir, "staging").apply {
                    if (!exists()) mkdirs()
                }
                val thumbFile = File(stagingDir, "sniff_thumb_${item.id.take(8)}.jpg")
                FileOutputStream(thumbFile).use { out ->
                    bitmap.compress(Bitmap.CompressFormat.JPEG, 80, out)
                }
                thumbPath = thumbFile.absolutePath
            }

            RetrieverResult(
                quality = quality,
                durationMs = dur,
                thumbnailUri = thumbPath,
            )
        } catch (_: Exception) {
            null
        } finally {
            try {
                retriever.release()
            } catch (_: Exception) {}
        }
    }
}
