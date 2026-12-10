package com.suzu.downloader.downloader

import com.suzu.downloader.R
import com.suzu.downloader.ui.util.AppStrings

import com.suzu.downloader.data.network.NetworkClientProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlin.coroutines.coroutineContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.jsoup.Jsoup
import org.jsoup.nodes.Element
import org.jsoup.parser.Parser
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.URI
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.ceil

/**
 * Mesin pengunduh dan remuxer native untuk streaming MPEG-DASH (.mpd).
 *
 * Menerapkan spesifikasi MPEG-DASH (ISO/IEC 23009-1):
 * 1. Mendukung parsing MPD XML: Period, AdaptationSet, Representation, BaseURL.
 * 2. Mendukung SegmentTemplate (dengan SegmentTimeline maupun duration/timescale) dan SegmentList.
 * 3. Menangani substitusi variabel dinamis: $RepresentationID$, $Number%0Nd$, $Time$, $Bandwidth$.
 * 4. Mendukung unduhan paralel terbatas via Semaphore(5) dan pembatasan bandwidth (BandwidthLimiter).
 * 5. Menggabungkan trek video dan audio terpisah via AudioExtractor.muxVideoAndAudio.
 * 6. Mendukung auto-refresh jika segmen mengembalikan kode HTTP 403 Forbidden atau 410 Gone.
 */
class DashDownloadEngine(
    private val client: OkHttpClient = NetworkClientProvider.downloadClient,
    private val cacheDir: File? = null,
) {

    data class DashSegment(
        val number: Long,
        val url: String,
        val durationSec: Double = 0.0,
        val byteRangeLength: Long? = null,
        val byteRangeOffset: Long? = null,
    )

    data class DashRepresentation(
        val id: String,
        val bandwidth: Long,
        val width: Int? = null,
        val height: Int? = null,
        val mimeType: String = "",
        val codecs: String = "",
        val isVideo: Boolean = true,
        val initSegmentUrl: String? = null,
        val initByteRangeLength: Long? = null,
        val initByteRangeOffset: Long? = null,
        val segments: List<DashSegment> = emptyList(),
    )

    data class DashManifest(
        val durationSec: Double,
        val videoRepresentations: List<DashRepresentation>,
        val audioRepresentations: List<DashRepresentation>,
    )

    companion object {
        const val DEFAULT_USER_AGENT =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Safari/537.36"

        /**
         * Mengurai durasi format ISO 8601 (misal PT1M30S, PT90.5S, PT0H1M30.00S) ke detik.
         */
        fun parseIsoDuration(durationStr: String?): Double {
            if (durationStr.isNullOrBlank()) return 0.0
            val trimmed = durationStr.trim()
            try {
                return java.time.Duration.parse(trimmed).toMillis() / 1000.0
            } catch (_: Exception) {}

            val regex = Regex("P(?:(\\d+)D)?T?(?:(\\d+(?:\\.\\d+)?)H)?(?:(\\d+(?:\\.\\d+)?)M)?(?:(\\d+(?:\\.\\d+)?)S)?", RegexOption.IGNORE_CASE)
            val match = regex.find(trimmed) ?: return 0.0
            val days = match.groupValues[1].toDoubleOrNull() ?: 0.0
            val hours = match.groupValues[2].toDoubleOrNull() ?: 0.0
            val minutes = match.groupValues[3].toDoubleOrNull() ?: 0.0
            val seconds = match.groupValues[4].toDoubleOrNull() ?: 0.0
            return (days * 86400.0) + (hours * 3600.0) + (minutes * 60.0) + seconds
        }

        /**
         * Menyelesaikan URL relatif terhadap URL dasar.
         */
        fun resolveUrl(baseUrl: String, pathOrUrl: String): String {
            val trimmed = pathOrUrl.trim()
            if (trimmed.isBlank()) return baseUrl
            if (trimmed.startsWith("http://", ignoreCase = true) || trimmed.startsWith("https://", ignoreCase = true)) {
                return trimmed
            }
            return try {
                URI(baseUrl).resolve(trimmed).toString()
            } catch (_: Exception) {
                val base = baseUrl.substringBeforeLast('/')
                "$base/$trimmed"
            }
        }

        /**
         * Memformat pola URL template DASH sesuai spesifikasi MPEG-DASH:
         * Mengganti $RepresentationID$, $Number%0Nd$, $Time%0Nd$, $Bandwidth$, dan $$ -> $.
         */
        fun formatTemplateUrl(
            template: String,
            representationId: String,
            number: Long? = null,
            time: Long? = null,
            bandwidth: Long? = null,
        ): String {
            var result = template.replace("$$", "\u0000")
            result = result.replace("\$RepresentationID\$", representationId)

            if (bandwidth != null) {
                result = result.replace("\$Bandwidth\$", bandwidth.toString())
            }

            // $Number%05d$ atau $Number$
            result = Regex("\\\$Number(?:%0?(\\d+)d)?\\\$").replace(result) { match ->
                val num = number ?: 1L
                val width = match.groupValues[1].toIntOrNull()
                if (width != null) {
                    "%0${width}d".format(num)
                } else {
                    num.toString()
                }
            }

            // $Time%05d$ atau $Time$
            result = Regex("\\\$Time(?:%0?(\\d+)d)?\\\$").replace(result) { match ->
                val t = time ?: 0L
                val width = match.groupValues[1].toIntOrNull()
                if (width != null) {
                    "%0${width}d".format(t)
                } else {
                    t.toString()
                }
            }

            return result.replace("\u0000", "$")
        }

        /**
         * Mengurai string byte range (misal "0-500", "501-1500") menjadi Pair(offset, length).
         */
        fun parseByteRange(rangeStr: String?): Pair<Long?, Long?> {
            if (rangeStr.isNullOrBlank()) return Pair(null, null)
            val parts = rangeStr.trim().split('-')
            if (parts.size == 2) {
                val start = parts[0].toLongOrNull() ?: 0L
                val end = parts[1].toLongOrNull()
                val length = if (end != null && end >= start) (end - start + 1L) else null
                return Pair(start, length)
            }
            return Pair(null, null)
        }

        fun cleanupStaging(destinationFile: File, cacheDir: File? = null) {
            SegmentCheckpointHelper.cleanupStagingDir(destinationFile, cacheDir, "dash")
        }
    }

    /**
     * Mengunduh konten manifest DASH (.mpd), mengambil trek audio & video terbaik,
     * serta menggabungkannya ke dalam berkas .mp4 tunggal.
     */
    suspend fun download(
        url: String,
        destinationFile: File,
        audioOnly: Boolean = false,
        onProgress: (bytesRead: Long, totalBytes: Long, speedBytesPerSec: Long) -> Unit = { _, _, _ -> },
        onRefreshUrl: (suspend (expiredUrl: String) -> String?)? = null,
    ): Result<File> = withContext(Dispatchers.IO) {
        val stagingDir = SegmentCheckpointHelper.resolveStagingDir(destinationFile, cacheDir, "dash").apply { mkdirs() }

        var currentMpdUrl = url
        var refreshAttempts = 0
        val maxRefreshAttempts = 3
        var shouldPreserveStaging = false

        try {
            while (true) {
                try {
                    // 1. Unduh teks MPD Manifest
                    val mpdXml = fetchText(currentMpdUrl)
                    val manifest = parseMpd(mpdXml, currentMpdUrl)

                    val selectedVideo = if (!audioOnly) selectBestRepresentation(manifest.videoRepresentations) else null
                    val selectedAudio = selectBestRepresentation(manifest.audioRepresentations)

                    if (selectedVideo == null && selectedAudio == null) {
                        throw IOException(AppStrings.get(R.string.err_dash_no_valid_rep, "No valid video or audio representation found in the DASH manifest."))
                    }

                    // 2. Unduh Video jika diperlukan
                    var rawVideoCombined: File? = null
                    if (selectedVideo != null) {
                        val videoDir = File(stagingDir, "video")
                        rawVideoCombined = downloadAndCombineSegments(
                            rep = selectedVideo,
                            targetDir = videoDir,
                            trackKey = "video_${selectedVideo.id}_${selectedVideo.segments.size}",
                            onProgress = { bytesRead, totalBytes, speed ->
                                val scaledTotal = if (selectedAudio != null) (totalBytes * 1.2).toLong() else totalBytes
                                onProgress(bytesRead, scaledTotal, speed)
                            },
                        )
                    }

                    // 3. Unduh Audio jika diperlukan
                    var rawAudioCombined: File? = null
                    if (selectedAudio != null && (audioOnly || selectedVideo != null)) {
                        val audioDir = File(stagingDir, "audio")
                        val videoDownloadedBytes = rawVideoCombined?.length() ?: 0L
                        rawAudioCombined = downloadAndCombineSegments(
                            rep = selectedAudio,
                            targetDir = audioDir,
                            trackKey = "audio_${selectedAudio.id}_${selectedAudio.segments.size}",
                            onProgress = { bytesRead, totalBytes, speed ->
                                val currentTotal = videoDownloadedBytes + bytesRead
                                val estimatedTotal = videoDownloadedBytes + totalBytes
                                onProgress(currentTotal, estimatedTotal, speed)
                            },
                        )
                    }

                    // 4. Finalisasi Berkas Tujuan
                    when {
                        audioOnly && rawAudioCombined != null && rawAudioCombined.exists() -> {
                            rawAudioCombined.copyTo(destinationFile, overwrite = true)
                            return@withContext Result.success(destinationFile)
                        }
                        rawVideoCombined != null && rawAudioCombined != null -> {
                            val muxResult = AudioExtractor.muxVideoAndAudio(
                                sourceVideo = rawVideoCombined,
                                sourceAudio = rawAudioCombined,
                                outputFile = destinationFile,
                            )
                            if (muxResult.isSuccess && destinationFile.exists() && destinationFile.length() > 0) {
                                return@withContext Result.success(destinationFile)
                            } else {
                                throw IOException(
                                    AppStrings.get(R.string.err_dash_mux_failed, "Failed to merge DASH video and audio tracks."),
                                    muxResult.exceptionOrNull(),
                                )
                            }
                        }
                        rawVideoCombined != null && rawVideoCombined.exists() -> {
                            rawVideoCombined.copyTo(destinationFile, overwrite = true)
                            return@withContext Result.success(destinationFile)
                        }
                        else -> {
                            throw IOException(AppStrings.get(R.string.err_dash_assemble_failed, "Failed to assemble media from DASH stream."))
                        }
                    }
                } catch (e: kotlinx.coroutines.CancellationException) {
                    shouldPreserveStaging = true
                    throw e
                } catch (e: ExpiredUrlException) {
                    if (onRefreshUrl != null && refreshAttempts < maxRefreshAttempts) {
                        refreshAttempts++
                        val newUrl = onRefreshUrl(e.expiredUrl ?: currentMpdUrl)
                        if (!newUrl.isNullOrBlank() && newUrl != currentMpdUrl) {
                            currentMpdUrl = newUrl
                            continue
                        }
                    }
                    destinationFile.delete()
                    return@withContext Result.failure(e)
                } catch (e: IOException) {
                    shouldPreserveStaging = true
                    return@withContext Result.failure(e)
                } catch (e: Exception) {
                    destinationFile.delete()
                    return@withContext Result.failure(e)
                }
            }
        } finally {
            if (!shouldPreserveStaging) {
                stagingDir.deleteRecursively()
            }
        }
        @Suppress("UNREACHABLE_CODE")
        error("Unreachable")
    }

    /**
     * Mem-parsing dokumen XML MPD menjadi struktur DashManifest.
     */
    fun parseMpd(mpdXml: String, mpdUrl: String): DashManifest {
        val doc = Jsoup.parse(mpdXml, mpdUrl, Parser.xmlParser())
        val mpdElement = doc.selectFirst("MPD")
            ?: throw IOException(AppStrings.get(R.string.err_dash_invalid_mpd, "Invalid MPD format: root <MPD> element not found."))

        val durationSec = parseIsoDuration(mpdElement.attr("mediaPresentationDuration"))
        val rootBaseUrl = resolveUrl(mpdUrl, mpdElement.selectFirst("> BaseURL")?.text().orEmpty())

        val videoReps = mutableListOf<DashRepresentation>()
        val audioReps = mutableListOf<DashRepresentation>()

        val periods = doc.select("Period")
        val periodElements = if (periods.isEmpty()) listOf(mpdElement) else periods

        for (period in periodElements) {
            val periodDuration = parseIsoDuration(period.attr("duration")).takeIf { it > 0 } ?: durationSec
            val periodBaseUrl = resolveUrl(rootBaseUrl, period.selectFirst("> BaseURL")?.text().orEmpty())

            val adaptationSets = period.select("AdaptationSet")
            for (adaptation in adaptationSets) {
                val adaptBaseUrl = resolveUrl(periodBaseUrl, adaptation.selectFirst("> BaseURL")?.text().orEmpty())
                val adaptMime = adaptation.attr("mimeType").lowercase()
                val adaptContentType = adaptation.attr("contentType").lowercase()

                val isVideo = adaptMime.startsWith("video") || adaptContentType == "video"
                val isAudio = adaptMime.startsWith("audio") || adaptContentType == "audio"

                val adaptTemplate = adaptation.selectFirst("> SegmentTemplate")
                val adaptSegmentList = adaptation.selectFirst("> SegmentList")

                val representations = adaptation.select("Representation")
                for (rep in representations) {
                    val repId = rep.attr("id").ifBlank { "rep_${System.currentTimeMillis()}" }
                    val bandwidth = rep.attr("bandwidth").toLongOrNull() ?: 0L
                    val width = rep.attr("width").toIntOrNull()
                    val height = rep.attr("height").toIntOrNull()
                    val repMime = rep.attr("mimeType").lowercase().ifBlank { adaptMime }
                    val codecs = rep.attr("codecs").ifBlank { adaptation.attr("codecs") }
                    val repBaseUrl = resolveUrl(adaptBaseUrl, rep.selectFirst("> BaseURL")?.text().orEmpty())

                    val template = rep.selectFirst("> SegmentTemplate") ?: adaptTemplate
                    val segList = rep.selectFirst("> SegmentList") ?: adaptSegmentList

                    var initUrl: String? = null
                    var initOffset: Long? = null
                    var initLength: Long? = null
                    val segments = mutableListOf<DashSegment>()

                    // 1. Ekstraksi dari SegmentTemplate
                    if (template != null) {
                        val initPattern = template.attr("initialization")
                        if (initPattern.isNotBlank()) {
                            val rawInit = formatTemplateUrl(initPattern, repId, bandwidth = bandwidth)
                            initUrl = resolveUrl(repBaseUrl, rawInit)
                        }

                        val mediaPattern = template.attr("media")
                        val timescale = template.attr("timescale").toDoubleOrNull() ?: 1.0
                        val startNumber = template.attr("startNumber").toLongOrNull() ?: 1L
                        val duration = template.attr("duration").toDoubleOrNull() ?: 0.0

                        val timeline = template.selectFirst("SegmentTimeline")
                        if (timeline != null) {
                            var currentTime = 0L
                            var segNum = startNumber
                            for (s in timeline.select("S")) {
                                val t = s.attr("t").toLongOrNull()
                                if (t != null) currentTime = t
                                val d = s.attr("d").toLongOrNull() ?: 0L
                                val r = s.attr("r").toIntOrNull() ?: 0
                                val repeat = if (r >= 0) r else 0

                                for (i in 0..repeat) {
                                    val segRaw = formatTemplateUrl(
                                        template = mediaPattern,
                                        representationId = repId,
                                        number = segNum,
                                        time = currentTime,
                                        bandwidth = bandwidth,
                                    )
                                    segments.add(
                                        DashSegment(
                                            number = segNum,
                                            url = resolveUrl(repBaseUrl, segRaw),
                                            durationSec = if (timescale > 0) d / timescale else 0.0,
                                        )
                                    )
                                    currentTime += d
                                    segNum++
                                }
                            }
                        } else if (duration > 0 && periodDuration > 0) {
                            val segDurationSec = duration / timescale
                            val count = ceil(periodDuration / segDurationSec).toLong().coerceAtLeast(1L)
                            for (i in 0 until count) {
                                val segNum = startNumber + i
                                val time = (i * duration).toLong()
                                val segRaw = formatTemplateUrl(
                                    template = mediaPattern,
                                    representationId = repId,
                                    number = segNum,
                                    time = time,
                                    bandwidth = bandwidth,
                                )
                                segments.add(
                                    DashSegment(
                                        number = segNum,
                                        url = resolveUrl(repBaseUrl, segRaw),
                                        durationSec = segDurationSec,
                                    )
                                )
                            }
                        }
                    }

                    // 2. Ekstraksi dari SegmentList
                    if (segList != null && segments.isEmpty()) {
                        val initElem = segList.selectFirst("Initialization")
                        if (initElem != null) {
                            val src = initElem.attr("sourceURL")
                            if (src.isNotBlank()) initUrl = resolveUrl(repBaseUrl, src)
                            val range = parseByteRange(initElem.attr("range"))
                            initOffset = range.first
                            initLength = range.second
                        }

                        var segNum = 1L
                        for (segUrl in segList.select("SegmentURL")) {
                            val media = segUrl.attr("media")
                            val mediaRange = parseByteRange(segUrl.attr("mediaRange"))
                            segments.add(
                                DashSegment(
                                    number = segNum++,
                                    url = resolveUrl(repBaseUrl, media),
                                    byteRangeOffset = mediaRange.first,
                                    byteRangeLength = mediaRange.second,
                                )
                            )
                        }
                    }

                    // 3. Fallback Single-File BaseURL
                    if (segments.isEmpty() && repBaseUrl.isNotBlank() && repBaseUrl != adaptBaseUrl) {
                        segments.add(DashSegment(number = 1L, url = repBaseUrl))
                    }

                    val repObj = DashRepresentation(
                        id = repId,
                        bandwidth = bandwidth,
                        width = width,
                        height = height,
                        mimeType = repMime,
                        codecs = codecs,
                        isVideo = isVideo || (!isAudio && repMime.startsWith("video")),
                        initSegmentUrl = initUrl,
                        initByteRangeOffset = initOffset,
                        initByteRangeLength = initLength,
                        segments = segments,
                    )

                    if (repObj.isVideo) {
                        videoReps.add(repObj)
                    } else if (isAudio || repMime.startsWith("audio")) {
                        audioReps.add(repObj)
                    } else {
                        // Jika tidak ada header spesifik, masukkan ke video jika ada resolusi atau default
                        if (width != null && width > 0) videoReps.add(repObj) else audioReps.add(repObj)
                    }
                }
            }
        }

        return DashManifest(
            durationSec = durationSec,
            videoRepresentations = videoReps,
            audioRepresentations = audioReps,
        )
    }

    /**
     * Memilih representasi dengan bandwidth tertinggi (kualitas visual/audio terbaik).
     */
    fun selectBestRepresentation(representations: List<DashRepresentation>): DashRepresentation? {
        if (representations.isEmpty()) return null
        return representations.maxByOrNull { it.bandwidth } ?: representations.first()
    }

    /**
     * Mengunduh segmen individual secara paralel terbatas (Semaphore = 5),
     * mempertahankan checkpoint segmen .tmp di disk, dan menggabungkannya ke berkas tunggal.
     */
    private suspend fun downloadAndCombineSegments(
        rep: DashRepresentation,
        targetDir: File,
        trackKey: String,
        onProgress: (bytesRead: Long, totalBytes: Long, speedBytesPerSec: Long) -> Unit,
    ): File = coroutineScope {
        SegmentCheckpointHelper.prepareTrackCheckpoint(targetDir, trackKey, rep.segments.size)
        // 1. Unduh berkas inisialisasi fMP4 jika ada
        var initBytes: ByteArray? = null
        if (!rep.initSegmentUrl.isNullOrBlank()) {
            initBytes = fetchBytesWithByteRange(
                url = rep.initSegmentUrl,
                length = rep.initByteRangeLength,
                offset = rep.initByteRangeOffset,
            )
        }

        // 2. Unduh potongan segmen secara paralel terbatas
        val semaphore = Semaphore(5)
        val downloadedCount = AtomicLong(0)
        val totalSegments = rep.segments.size
        val totalBytesDownloaded = AtomicLong(0)
        var lastTimeMs = System.currentTimeMillis()
        var lastBytesCount = 0L

        rep.segments.mapIndexed { index, seg ->
            async(Dispatchers.IO) {
                coroutineContext.ensureActive()
                val segFile = File(targetDir, "seg_%05d.tmp".format(index))
                // Jika segmen sudah terunduh pada iterasi checkpoint sebelumnya, lanjutkan tanpa re-download
                if (segFile.exists() && segFile.length() > 0) {
                    val existingBytes = segFile.length()
                    downloadedCount.incrementAndGet()
                    totalBytesDownloaded.addAndGet(existingBytes)
                    return@async
                }

                semaphore.withPermit {
                    val rawBytes = fetchBytesWithByteRange(
                        url = seg.url,
                        length = seg.byteRangeLength,
                        offset = seg.byteRangeOffset,
                    )
                    SegmentCheckpointHelper.writeBytesAtomically(segFile, rawBytes)

                    val count = downloadedCount.incrementAndGet()
                    val curBytes = totalBytesDownloaded.addAndGet(rawBytes.size.toLong())

                    val now = System.currentTimeMillis()
                    if (now - lastTimeMs >= 500L || count == totalSegments.toLong()) {
                        val diffTimeSec = maxOf(0.1, (now - lastTimeMs) / 1000.0)
                        val diffBytes = curBytes - lastBytesCount
                        val speed = (diffBytes / diffTimeSec).toLong()
                        lastTimeMs = now
                        lastBytesCount = curBytes

                        val estimatedTotalBytes = if (count > 0) (curBytes * totalSegments) / count else curBytes
                        onProgress(curBytes, estimatedTotalBytes, speed)
                    }
                }
            }
        }.awaitAll()

        // 3. Gabungkan seluruh segmen menjadi berkas gabungan
        val combinedFile = File(targetDir, "combined_stream.mp4")
        FileOutputStream(combinedFile).use { out ->
            if (initBytes != null && initBytes.isNotEmpty()) {
                out.write(initBytes)
            }
            for (i in 0 until totalSegments) {
                val segFile = File(targetDir, "seg_%05d.tmp".format(i))
                if (segFile.exists()) {
                    segFile.inputStream().use { input ->
                        input.copyTo(out)
                    }
                    segFile.delete()
                }
            }
            out.flush()
        }

        combinedFile
    }

    private fun fetchText(url: String): String {
        val req = Request.Builder()
            .url(url)
            .header("User-Agent", DEFAULT_USER_AGENT)
            .build()
        client.newCall(req).execute().use { resp ->
            if (resp.code == 403 || resp.code == 410) {
                throw ExpiredUrlException(resp.code, AppStrings.get(R.string.err_dash_manifest_expired, "DASH manifest link expired (HTTP %d)", resp.code), url)
            }
            if (!resp.isSuccessful) {
                throw IOException(AppStrings.get(R.string.err_dash_manifest_download_failed, "Failed to download DASH manifest (HTTP %d): %s", resp.code, url))
            }
            return resp.body?.string().orEmpty()
        }
    }

    private suspend fun fetchBytesWithByteRange(url: String, length: Long?, offset: Long?): ByteArray {
        val reqBuilder = Request.Builder().url(url)
        if (length != null && length > 0L) {
            val start = offset ?: 0L
            val end = start + length - 1L
            reqBuilder.header("Range", "bytes=$start-$end")
        }
        reqBuilder.header("User-Agent", DEFAULT_USER_AGENT)

        client.newCall(reqBuilder.build()).execute().use { resp ->
            if (resp.code == 403 || resp.code == 410) {
                throw ExpiredUrlException(resp.code, AppStrings.get(R.string.err_dash_segment_expired, "DASH segment link expired (HTTP %d)", resp.code), url)
            }
            if (!resp.isSuccessful) {
                throw IOException(AppStrings.get(R.string.err_dash_segment_download_failed, "Failed to download DASH segment (HTTP %d): %s", resp.code, url))
            }
            val body = resp.body ?: throw IOException(AppStrings.get(R.string.err_dash_segment_empty, "Empty DASH segment: %s", url))
            val output = java.io.ByteArrayOutputStream(length?.toInt()?.coerceAtLeast(1024) ?: 65536)
            body.byteStream().use { input ->
                val buffer = ByteArray(16384)
                var bytesRead: Int
                while (input.read(buffer).also { bytesRead = it } != -1) {
                    coroutineContext.ensureActive()
                    BandwidthLimiter.global.acquire(bytesRead)
                    output.write(buffer, 0, bytesRead)
                }
            }
            return output.toByteArray()
        }
    }
}
