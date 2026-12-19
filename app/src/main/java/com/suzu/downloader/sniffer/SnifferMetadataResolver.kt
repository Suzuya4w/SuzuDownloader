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
        val httpStatusCode: Int? = null,
    )

    suspend fun resolveMetadata(
        context: Context,
        item: SniffedMediaItem,
        forceRefresh: Boolean = false,
        extractVideoFrame: Boolean = true,
    ): SniffedMediaItem = withContext(Dispatchers.IO) {
        if (item.isSubtitle) {
            val probe = if (forceRefresh || item.sizeBytes == null || item.sizeBytes <= 0L) {
                probeContentLengthAndType(item)
            } else {
                null
            }
            val resolvedSize = probe?.sizeBytes?.takeIf { it > 0L } ?: item.sizeBytes
            return@withContext item.copy(
                sizeBytes = resolvedSize,
                httpStatusCode = probe?.httpStatusCode ?: item.httpStatusCode,
                isResolvingMetadata = false,
            )
        }

        var title = item.title
        var sizeBytes = item.sizeBytes
        var mimeType = item.mimeType
        var isHls = item.isHls
        var isDash = item.isDash
        var isVideo = item.isVideo
        var quality = item.quality ?: extractQualityFromText("${item.title} ${item.url}")
        var durationMs = item.durationMs
        var thumbnailUri = item.thumbnailUri
        var hlsVariants = item.hlsVariants
        var selectedVariantUrl = item.selectedVariantUrl
        var httpStatusCode = if (forceRefresh) null else item.httpStatusCode

        // 1. Ekstrak Ukuran File (Content-Length), Content-Disposition, & Content-Type sebenarnya
        // Lewati probe HTTP ekstra untuk manifest HLS/DASH yang sudah dikenali (kecuali forceRefresh)
        // dan untuk file yang ukuran serta MIME-nya sudah diketahui agar tidak memicu koneksi ganda ke server video.
        val needsNameFix = title.endsWith(".bin", ignoreCase = true) || !title.contains('.')
        val needsHttpProbe = forceRefresh ||
            mimeType.isNullOrBlank() ||
            needsNameFix ||
            (!isHls && !isDash && (sizeBytes == null || sizeBytes <= 0))
        if (needsHttpProbe) {
            val probe = probeContentLengthAndType(item)
            httpStatusCode = probe.httpStatusCode
            if ((sizeBytes == null || sizeBytes <= 0 || forceRefresh) && probe.sizeBytes != null && probe.sizeBytes > 0) {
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

        // 2. Jika HLS (.m3u8), periksa Master Playlist untuk resolusi & daftar varian stream
        if (isHls && (quality == null || hlsVariants.isEmpty() || forceRefresh)) {
            val (bestQuality, variants, statusCode) = probeHlsMasterPlaylist(item)
            if (statusCode != null && httpStatusCode == null) {
                httpStatusCode = statusCode
            }
            if (bestQuality != null && (quality == null || forceRefresh)) {
                quality = bestQuality
            }
            if (variants.isNotEmpty()) {
                hlsVariants = variants
                if (selectedVariantUrl != null && variants.none { it.url == selectedVariantUrl }) {
                    selectedVariantUrl = null
                }
            }
        }

        // 3. Jika berkas video biner langsung (.mp4, .mkv, .webm), gunakan MediaMetadataRetriever berbatas waktu
        val hasLocalThumbnail = !thumbnailUri.isNullOrBlank() &&
                !thumbnailUri.startsWith("http://", ignoreCase = true) &&
                !thumbnailUri.startsWith("https://", ignoreCase = true)

        if (extractVideoFrame &&
            isVideo && !isHls && !isDash &&
            !FileHosterResolver.isArchiveNameOrUrl(title) &&
            !FileHosterResolver.isArchiveNameOrUrl(item.url) &&
            (quality == null || !hasLocalThumbnail || durationMs == null)
        ) {
            val probed = probeMediaMetadataRetriever(context, item.copy(sizeBytes = sizeBytes))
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
            hlsVariants = hlsVariants,
            selectedVariantUrl = selectedVariantUrl,
            httpStatusCode = httpStatusCode,
        )
    }

private fun probeContentLengthAndType(item: SniffedMediaItem): HttpProbeResult {
        var discoveredMime: String? = null
        var discoveredName: String? = null
        var lastStatusCode: Int? = null
        return try {
            val cleanHeaders = item.headers.filterKeys {
                !it.equals("Range", ignoreCase = true) &&
                !it.equals("Accept-Encoding", ignoreCase = true) &&
                !it.equals("If-None-Match", ignoreCase = true)
            }

            val probeClient = client.newBuilder()
                .callTimeout(5, java.util.concurrent.TimeUnit.SECONDS)
                .build()

            // Langsung gunakan GET Range: bytes=0-0 (1x RTT, menghindari penolakan HEAD di CDN video)
            val rangeReq = Request.Builder().url(item.url).get().header("Range", "bytes=0-0")
            cleanHeaders.forEach { (k, v) -> rangeReq.header(k, v) }
            val call = probeClient.newCall(rangeReq.build())
            call.execute().use { resp ->
                lastStatusCode = resp.code
                discoveredMime = resp.header("Content-Type") ?: discoveredMime
                discoveredName = DirectLinkScraper.parseContentDisposition(resp.header("Content-Disposition")) ?: discoveredName
                val contentRange = resp.header("Content-Range")
                if (!contentRange.isNullOrBlank()) {
                    val total = contentRange.substringAfterLast('/').toLongOrNull()
                    if (total != null && total > 0) {
                        return HttpProbeResult(sizeBytes = total, contentType = discoveredMime, fileName = discoveredName, httpStatusCode = resp.code)
                    }
                }
                val len = resp.header("Content-Length")?.toLongOrNull()
                if (resp.code == 200 && (len == null || len > 4096L)) {
                    call.cancel()
                }
                if (len != null && (resp.code == 200 || len > 1)) {
                    return HttpProbeResult(sizeBytes = len, contentType = discoveredMime, fileName = discoveredName, httpStatusCode = resp.code)
                }
            }
            HttpProbeResult(sizeBytes = null, contentType = discoveredMime, fileName = discoveredName, httpStatusCode = lastStatusCode)
        } catch (_: Exception) {
            HttpProbeResult(sizeBytes = null, contentType = discoveredMime, fileName = discoveredName, httpStatusCode = lastStatusCode)
        }
    }

    private data class HlsProbeResult(
        val bestQuality: String? = null,
        val variants: List<HlsVariantOption> = emptyList(),
        val httpStatusCode: Int? = null,
    )

    internal fun parseHlsMasterVariants(masterUrl: String, playlistBody: String): Pair<String?, List<HlsVariantOption>> {
        if (!playlistBody.contains("#EXT-X-STREAM-INF")) return null to emptyList()
        val lines = playlistBody.lines()
        val parsed = mutableListOf<Triple<Int, HlsVariantOption, Long>>()
        var pendingAttrLine: String? = null

        for (rawLine in lines) {
            val line = rawLine.trim()
            if (line.isEmpty()) continue
            if (line.startsWith("#EXT-X-STREAM-INF:", ignoreCase = true)) {
                pendingAttrLine = line
                continue
            }
            if (line.startsWith("#")) continue
            val attrs = pendingAttrLine ?: continue
            pendingAttrLine = null

            val resolvedUrl = com.suzu.downloader.downloader.HlsDownloadEngine.resolveUrl(masterUrl, line)
            val resMatch = Regex("""RESOLUTION=(\d+)x(\d+)""", RegexOption.IGNORE_CASE).find(attrs)
            val height = resMatch?.groupValues?.getOrNull(2)?.toIntOrNull() ?: 0
            val bwMatch = Regex("""BANDWIDTH=(\d+)""", RegexOption.IGNORE_CASE).find(attrs)
            val bandwidth = bwMatch?.groupValues?.getOrNull(1)?.toLongOrNull() ?: 0L

            val label = when {
                height > 0 -> formatHeightToQuality(height)
                bandwidth > 0L -> "${(bandwidth / 1000L).coerceAtLeast(1L)} kbps"
                else -> "Stream"
            }
            parsed.add(Triple(height, HlsVariantOption(label = label, url = resolvedUrl, bandwidth = bandwidth), bandwidth))
        }

        if (parsed.isEmpty()) return null to emptyList()

        val deduped = parsed
            .groupBy { it.second.label }
            .mapValues { (_, group) -> group.maxBy { it.third } }
            .values
            .sortedWith(compareByDescending<Triple<Int, HlsVariantOption, Long>> { it.first }.thenByDescending { it.third })

        val variants = deduped.map { it.second }
        val bestQuality = deduped.firstOrNull { it.first > 0 }?.second?.label
        return bestQuality to variants
    }

    private fun probeHlsMasterPlaylist(item: SniffedMediaItem): HlsProbeResult {
        return try {
            val probeClient = client.newBuilder()
                .callTimeout(5, java.util.concurrent.TimeUnit.SECONDS)
                .build()
            val req = Request.Builder().url(item.url).get()
            item.headers.forEach { (k, v) ->
                if (!k.equals("Range", ignoreCase = true)) req.header(k, v)
            }
            probeClient.newCall(req.build()).execute().use { resp ->
                if (!resp.isSuccessful) {
                    return HlsProbeResult(httpStatusCode = resp.code)
                }
                // Batasi pembacaan maksimum 512 KB untuk mencegah OOM jika URL mengalihkan ke file video besar
                val body = resp.peekBody(512L * 1024L).string()
                if (!body.trimStart('\uFEFF').startsWith("#EXTM3U", ignoreCase = true)) {
                    return HlsProbeResult(httpStatusCode = resp.code)
                }
                val (bestQuality, variants) = parseHlsMasterVariants(item.url, body)
                HlsProbeResult(bestQuality = bestQuality, variants = variants, httpStatusCode = resp.code)
            }
        } catch (_: Exception) {
            HlsProbeResult()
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
    ): RetrieverResult? = withTimeoutOrNull(5000L) {
        val retriever = MediaMetadataRetriever()
        var bitmap: Bitmap? = null
        try {
            retriever.setDataSource(item.url, item.headers)

            val height = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull()
            val dur = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull()
            val quality = if (height != null && height > 0) formatHeightToQuality(height) else null

            var thumbPath: String? = null
            bitmap = try {
                retriever.getFrameAtTime(1_000_000L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                    ?: retriever.getFrameAtTime(0L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                    ?: retriever.getFrameAtTime()
            } catch (_: Throwable) {
                null
            }
            if (bitmap != null) {
                val stagingDir = File(context.externalCacheDir ?: context.cacheDir, "staging").apply {
                    if (!exists()) mkdirs()
                }
                val thumbFile = File(stagingDir, "sniff_thumb_${item.id}.jpg")
                FileOutputStream(thumbFile).use { out ->
                    bitmap!!.compress(Bitmap.CompressFormat.JPEG, 80, out)
                }
                thumbPath = thumbFile.absolutePath
            }

            if (quality == null && dur == null && thumbPath == null) null
            else RetrieverResult(quality = quality, durationMs = dur, thumbnailUri = thumbPath)
        } catch (_: Exception) {
            null
        } finally {
            try {
                bitmap?.recycle()
            } catch (_: Throwable) {}
            try {
                retriever.release()
            } catch (_: Exception) {}
        }
    }
}