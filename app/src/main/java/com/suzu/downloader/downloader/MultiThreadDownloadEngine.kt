package com.suzu.downloader.downloader

import com.suzu.downloader.R
import com.suzu.downloader.ui.util.AppStrings

import com.suzu.downloader.data.network.NetworkClientProvider
import com.suzu.downloader.scraper.PlatformDetector
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlin.coroutines.coroutineContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.RandomAccessFile
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.min

class SingleStreamResumeException(message: String) : Exception(message)

/**
 * Universal Multi-Threaded Segmented Download Engine (HTTP Range: bytes).
 *
 * Menerapkan:
 * - Chunking byte dinamis & penulisan paralel via RandomAccessFile di App Cache.
 * - Persistent Resume Checkpoints (.suzu_meta) untuk melanjutkan unduhan terputus (mirip FDM).
 * - Pemantauan kecepatan unduhan (Download Speed & ETA) dengan progress update yang ter-throttle.
 * - Pembatasan thread anti-rate-limit untuk CDN media sosial (1 thread) vs direct link (4 thread).
 * - Fallback dinamis ke single-thread streaming jika server tidak mendukung HTTP Range.
 */
class MultiThreadDownloadEngine(
    private val client: OkHttpClient = NetworkClientProvider.downloadClient,
) {
    companion object {
        const val MIN_CHUNK_SIZE = 1024 * 1024 * 2L // Ambang minimal 2 MB per chunk
        const val YOUTUBE_MIN_CHUNK_SIZE = 1024 * 256L // 256 KB agar audio/video pendek YouTube tetap multi-thread anti-throttling
        const val MAX_DIRECT_THREADS = 4            // 4 paralel threads untuk direct link umum
        const val MAX_SOCIAL_THREADS = 1            // 1 thread (single stream) untuk CDN sosmed anti HTTP 429
        const val BUFFER_SIZE = 65536               // 64 KB buffer untuk throughput tinggi (50+ Mbps) dan overhead I/O rendah
        const val META_EXT = ".suzu_meta"
        private const val PROGRESS_THROTTLE_MS = 500L

        /**
         * Membersihkan header yang berpotensi merusak atau bentrok dengan chunking Range HTTP.
         */
        fun sanitizeHeaders(headers: Map<String, String>?): Map<String, String> {
            if (headers.isNullOrEmpty()) return emptyMap()
            val stripped = setOf(
                "range",
                "if-range",
                "if-none-match",
                "if-modified-since",
                "content-length",
                "host",
                "connection",
                "accept-encoding"
            )
            return headers.filterKeys { it.lowercase() !in stripped }
        }

        /**
         * Mengembalikan file metadata checkpoint untuk file unduhan tertentu.
         */
        fun getMetaFile(destinationFile: File): File {
            return File(destinationFile.parentFile, destinationFile.name + META_EXT)
        }

        /**
         * Membersihkan file metadata dan file sementara (.tmp).
         */
        fun cleanupResumeMeta(destinationFile: File) {
            try {
                val metaFile = getMetaFile(destinationFile)
                if (metaFile.exists()) metaFile.delete()
                val tmpFile = File(metaFile.parentFile, metaFile.name + ".tmp")
                if (tmpFile.exists()) tmpFile.delete()
            } catch (_: Exception) {
            }
        }
    }

    data class DownloadResult(
        val success: Boolean,
        val totalBytes: Long,
        val outputFile: File,
        val isMultiThreaded: Boolean,
        val isResumed: Boolean = false,
    )

    data class ChunkRecord(
        val index: Int,
        val start: Long,
        val end: Long,
        @Volatile var downloaded: Long = 0L,
    )

    data class ResumeMetadata(
        val url: String,
        val totalBytes: Long,
        val chunks: List<ChunkRecord>,
    ) {
        fun toJson(): String {
            val root = JSONObject()
            root.put("url", url)
            root.put("totalBytes", totalBytes)
            val arr = JSONArray()
            for (chunk in chunks) {
                val obj = JSONObject()
                obj.put("index", chunk.index)
                obj.put("start", chunk.start)
                obj.put("end", chunk.end)
                obj.put("downloaded", chunk.downloaded)
                arr.put(obj)
            }
            root.put("chunks", arr)
            return root.toString()
        }

        fun saveToFile(targetFile: File) {
            try {
                val tmp = File(targetFile.parentFile, targetFile.name + ".tmp")
                tmp.writeText(toJson(), Charsets.UTF_8)
                tmp.renameTo(targetFile)
            } catch (_: Exception) {
            }
        }

        companion object {
            fun loadFromFile(file: File): ResumeMetadata? {
                if (!file.exists() || file.length() == 0L) return null
                return try {
                    val root = JSONObject(file.readText(Charsets.UTF_8))
                    val url = root.getString("url")
                    val totalBytes = root.getLong("totalBytes")
                    val arr = root.getJSONArray("chunks")
                    val list = mutableListOf<ChunkRecord>()
                    for (i in 0 until arr.length()) {
                        val item = arr.getJSONObject(i)
                        list.add(
                            ChunkRecord(
                                index = item.getInt("index"),
                                start = item.getLong("start"),
                                end = item.getLong("end"),
                                downloaded = item.optLong("downloaded", 0L),
                            )
                        )
                    }
                    ResumeMetadata(url, totalBytes, list)
                } catch (_: Exception) {
                    null
                }
            }
        }
    }

    /**
     * Menghitung pembagian range chunk byte (start-end) berdasarkan ukuran total dan budget thread.
     * Fungsi murni (pure function) untuk mempermudah unit testing.
     */
    fun calculateChunks(
        totalBytes: Long,
        threadBudget: Int,
        minChunkSize: Long = MIN_CHUNK_SIZE,
    ): List<Pair<Long, Long>> {
        if (totalBytes <= 0) return emptyList()
        if (threadBudget <= 1 || totalBytes < minChunkSize) {
            return listOf(Pair(0L, totalBytes - 1))
        }

        val eligibleThreads = min(
            threadBudget.toLong(),
            (totalBytes / minChunkSize).coerceAtLeast(1L)
        ).toInt()

        if (eligibleThreads <= 1) {
            return listOf(Pair(0L, totalBytes - 1))
        }

        val chunkSize = totalBytes / eligibleThreads
        val ranges = mutableListOf<Pair<Long, Long>>()

        for (i in 0 until eligibleThreads) {
            val start = i * chunkSize
            val end = if (i == eligibleThreads - 1) totalBytes - 1 else (start + chunkSize - 1)
            ranges.add(Pair(start, end))
        }

        return ranges
    }

    /**
     * Menentukan batas maksimum thread yang diizinkan untuk suatu URL berdasarkan Thread Budget Policy.
     */
    fun resolveThreadBudget(url: String, maxDirectThreads: Int = MAX_DIRECT_THREADS): Int {
        val lower = url.lowercase()
        val directThreads = maxDirectThreads.coerceIn(1, 16)
        val isStrictSingleConnHost = lower.contains("mp4upload.com") ||
            lower.contains(":183/") ||
            lower.contains(":8080/") ||
            lower.contains(":8443/") ||
            lower.contains("krakenfiles.com") ||
            lower.contains("buzzheavier.com") ||
            lower.contains("pixeldrain.com") ||
            lower.contains("gofile.io") ||
            lower.contains("mediafire.com")
        return when {
            lower.contains("googlevideo.com") -> directThreads // Thread paralel untuk YouTube agar tidak terkena throttling ~91 KB/s dari CDN Google Video
            isStrictSingleConnHost || PlatformDetector.isSocialCdn(url) -> MAX_SOCIAL_THREADS
            else -> directThreads
        }
    }

    /**
     * Menentukan ambang minimal ukuran chunk per thread.
     * CDN Google Video (googlevideo.com) men-throttle stream tunggal (~30-91 KB/s) bahkan pada audio/video < 4 MB,
     * sehingga menggunakan ambang 256 KB agar tetap diunduh secara paralel multi-thread.
     */
    fun resolveMinChunkSize(url: String): Long {
        return if (url.contains("googlevideo.com", ignoreCase = true)) {
            YOUTUBE_MIN_CHUNK_SIZE
        } else {
            MIN_CHUNK_SIZE
        }
    }

    /**
     * Menjalankan proses pengunduhan ke file tujuan di App Cache (Staging).
     * Mendukung pemulihan (Resume), auto-refresh token CDN kadaluwarsa (HTTP 403/410),
     * dan kalkulasi metrik kecepatan internet secara real-time.
     */
    suspend fun download(
        url: String,
        destinationFile: File,
        maxDirectThreads: Int = MAX_DIRECT_THREADS,
        onProgress: ((bytesDownloaded: Long, totalBytes: Long, speedBytesPerSec: Long) -> Unit)? = null,
        onRefreshUrl: (suspend (expiredUrl: String) -> String?)? = null,
        headers: Map<String, String>? = null,
        secondaryClient: OkHttpClient? = null,
        allowHtml: Boolean = false,
        onChunksUpdate: ((chunkProgress: List<Float>, isResumable: Boolean, isResumed: Boolean) -> Unit)? = null,
    ): DownloadResult = withContext(Dispatchers.IO) {
        var currentUrl = url
        var refreshAttempts = 0
        val maxRefreshAttempts = 3

        while (true) {
            try {
                return@withContext executeDownload(
                    url = currentUrl,
                    destinationFile = destinationFile,
                    maxDirectThreads = maxDirectThreads,
                    onProgress = onProgress,
                    headers = headers,
                    secondaryClient = secondaryClient,
                    allowHtml = allowHtml,
                    onChunksUpdate = onChunksUpdate,
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: ExpiredUrlException) {
                if (onRefreshUrl != null && refreshAttempts < maxRefreshAttempts) {
                    refreshAttempts++
                    val newUrl = onRefreshUrl(e.expiredUrl ?: currentUrl)
                    if (!newUrl.isNullOrBlank() && newUrl != currentUrl) {
                        currentUrl = newUrl
                        continue
                    }
                }
                throw e
            }
        }
        @Suppress("UNREACHABLE_CODE")
        error("Unreachable")
    }

    private suspend fun executeDownload(
        url: String,
        destinationFile: File,
        maxDirectThreads: Int = MAX_DIRECT_THREADS,
        onProgress: ((bytesDownloaded: Long, totalBytes: Long, speedBytesPerSec: Long) -> Unit)? = null,
        headers: Map<String, String>? = null,
        secondaryClient: OkHttpClient? = null,
        allowHtml: Boolean = false,
        onChunksUpdate: ((chunkProgress: List<Float>, isResumable: Boolean, isResumed: Boolean) -> Unit)? = null,
    ): DownloadResult {
        destinationFile.parentFile?.mkdirs()

        // 1. Periksa kapabilitas server via HTTP HEAD Request
        var contentLength = -1L
        var acceptRanges = false
        val cleanHeaders = sanitizeHeaders(headers)

        try {
            val headBuilder = Request.Builder().url(url).head()
            cleanHeaders.forEach { (k, v) -> headBuilder.header(k, v) }
            val headRequest = headBuilder.build()
            client.newCall(headRequest).execute().use { response ->
                if (response.code == 403 || response.code == 410) {
                    throw ExpiredUrlException(response.code, AppStrings.get(R.string.err_download_cdn_expired, "CDN link expired (HTTP %d)", response.code), url)
                }
                if (response.isSuccessful) {
                    contentLength = response.header("Content-Length")?.toLongOrNull() ?: -1L
                    val rangesHeader = response.header("Accept-Ranges")
                    acceptRanges = rangesHeader?.equals("bytes", ignoreCase = true) == true
                }
            }
        } catch (e: ExpiredUrlException) {
            throw e
        } catch (_: Exception) {
            // Jika HEAD gagal (misal server menolak method HEAD), biarkan lanjut ke fallback
        }

        // Probe cadangan via HTTP Range bytes=0-0 jika HEAD tidak mengembalikan panjang konten / Accept-Ranges
        if (contentLength <= 0 || !acceptRanges) {
            try {
                val probeBuilder = Request.Builder().url(url)
                cleanHeaders.forEach { (k, v) -> probeBuilder.header(k, v) }
                probeBuilder.header("Range", "bytes=0-0")
                val probeRequest = probeBuilder.build()
                client.newCall(probeRequest).execute().use { response ->
                    if (response.code == 403 || response.code == 410) {
                        throw ExpiredUrlException(response.code, AppStrings.get(R.string.err_download_cdn_expired, "CDN link expired (HTTP %d)", response.code), url)
                    }
                    if (response.code == 206) {
                        acceptRanges = true
                        val contentRange = response.header("Content-Range")
                        if (!contentRange.isNullOrBlank()) {
                            val total = contentRange.substringAfterLast('/').toLongOrNull()
                            if (total != null && total > 0) {
                                contentLength = total
                            }
                        }
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: ExpiredUrlException) {
                throw e
            } catch (_: Exception) {
            }
        }

        // 2. Evaluasi kebijakan batas thread (Thread Budget Policy)
        val threadBudget = resolveThreadBudget(url, maxDirectThreads)
        val effectiveMinChunkSize = resolveMinChunkSize(url)
        val chunks = if (acceptRanges && contentLength > 0) {
            calculateChunks(contentLength, threadBudget, effectiveMinChunkSize)
        } else {
            emptyList()
        }

        val useMultiThread = chunks.size > 1

        return if (useMultiThread) {
            try {
                val isResumed = downloadMultiThreaded(url, destinationFile, contentLength, chunks, onProgress, headers, secondaryClient, allowHtml, onChunksUpdate)
                DownloadResult(
                    success = true,
                    totalBytes = contentLength,
                    outputFile = destinationFile,
                    isMultiThreaded = true,
                    isResumed = isResumed,
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: ExpiredUrlException) {
                throw e
            } catch (e: NonRetryableDownloadException) {
                throw e
            } catch (e: SingleStreamResumeException) {
                // Melanjutkan unduhan single-stream yang sudah berjalan tanpa menghapus berkas parsial
                val (singleBytes, singleResumed) = downloadSingleStream(
                    url = url,
                    destinationFile = destinationFile,
                    knownLength = contentLength,
                    acceptRanges = acceptRanges,
                    onProgress = onProgress,
                    headers = headers,
                    allowHtml = allowHtml,
                    onChunksUpdate = onChunksUpdate,
                )
                DownloadResult(
                    success = true,
                    totalBytes = singleBytes,
                    outputFile = destinationFile,
                    isMultiThreaded = false,
                    isResumed = singleResumed,
                )
            } catch (e: Exception) {
                // Fallback otomatis ke single-thread stream jika server menolak koneksi chunk paralel (misal port custom atau limit_conn)
                cleanupResumeMeta(destinationFile)
                if (destinationFile.exists()) {
                    destinationFile.delete()
                }
                val (singleBytes, singleResumed) = downloadSingleStream(
                    url = url,
                    destinationFile = destinationFile,
                    knownLength = contentLength,
                    acceptRanges = acceptRanges,
                    onProgress = onProgress,
                    headers = headers,
                    allowHtml = allowHtml,
                    onChunksUpdate = onChunksUpdate,
                )
                DownloadResult(
                    success = true,
                    totalBytes = singleBytes,
                    outputFile = destinationFile,
                    isMultiThreaded = false,
                    isResumed = singleResumed,
                )
            }
        } else {
            val (totalBytes, isResumed) = downloadSingleStream(url, destinationFile, contentLength, acceptRanges, onProgress, headers, allowHtml, onChunksUpdate)
            DownloadResult(
                success = true,
                totalBytes = totalBytes,
                outputFile = destinationFile,
                isMultiThreaded = false,
                isResumed = isResumed,
            )
        }
    }

    private suspend fun downloadMultiThreaded(
        url: String,
        destinationFile: File,
        totalBytes: Long,
        chunks: List<Pair<Long, Long>>,
        onProgress: ((bytesDownloaded: Long, totalBytes: Long, speedBytesPerSec: Long) -> Unit)?,
        headers: Map<String, String>? = null,
        secondaryClient: OkHttpClient? = null,
        allowHtml: Boolean = false,
        onChunksUpdate: ((chunkProgress: List<Float>, isResumable: Boolean, isResumed: Boolean) -> Unit)? = null,
    ): Boolean = coroutineScope {
        val metaFile = getMetaFile(destinationFile)
        var metadata = ResumeMetadata.loadFromFile(metaFile)

        val canResume = metadata != null &&
            (metadata.url == url || (metadata.totalBytes == totalBytes && metadata.chunks.size == chunks.size)) &&
            metadata.totalBytes == totalBytes &&
            metadata.chunks.size == chunks.size &&
            destinationFile.exists() &&
            destinationFile.length() == totalBytes

        if (canResume && metadata!!.url != url) {
            metadata = metadata!!.copy(url = url)
            metadata!!.saveToFile(metaFile)
        }

        if (!canResume) {
            val existingPartial = destinationFile.exists() && destinationFile.length() > 0L && destinationFile.length() < totalBytes
            if (existingPartial && (metadata == null || metadata?.chunks?.size == 1)) {
                // Berkas sudah terunduh sebagian via single-stream, lanjutkan resume tanpa menghapus berkas parsial
                throw SingleStreamResumeException("Lanjutkan unduhan yang telah berjalan via single-stream resume")
            }

            cleanupResumeMeta(destinationFile)
            if (destinationFile.exists()) {
                destinationFile.delete()
            }
            RandomAccessFile(destinationFile, "rw").use { raf ->
                raf.setLength(totalBytes)
            }
            metadata = ResumeMetadata(
                url = url,
                totalBytes = totalBytes,
                chunks = chunks.mapIndexed { idx, (start, end) ->
                    ChunkRecord(index = idx, start = start, end = end, downloaded = 0L)
                }
            )
            metadata.saveToFile(metaFile)
        }

        val safeMetadata = metadata!!
        val initialDownloaded = safeMetadata.chunks.sumOf { it.downloaded }
        val totalDownloaded = AtomicLong(initialDownloaded)
        val lastProgressTime = AtomicLong(System.currentTimeMillis())
        val lastProgressBytes = AtomicLong(initialDownloaded)
        val smoothedSpeed = AtomicLong(0L)

        val notifyProgress = { currentTotal: Long, force: Boolean ->
            val now = System.currentTimeMillis()
            val lastTime = lastProgressTime.get()
            val elapsed = now - lastTime
            if (force || elapsed >= PROGRESS_THROTTLE_MS || currentTotal >= totalBytes) {
                if (lastProgressTime.compareAndSet(lastTime, now) || force) {
                    val prevBytes = lastProgressBytes.getAndSet(currentTotal)
                    val deltaBytes = (currentTotal - prevBytes).coerceAtLeast(0L)
                    val instantSpeed = if (elapsed > 0) (deltaBytes * 1000L) / elapsed else 0L
                    val currentSmooth = smoothedSpeed.get()
                    val nextSmooth = if (currentSmooth == 0L) instantSpeed else (currentSmooth * 3 + instantSpeed) / 4
                    smoothedSpeed.set(nextSmooth)
                    onChunksUpdate?.invoke(
                        safeMetadata.chunks.map { c ->
                            val cTotal = (c.end - c.start + 1L).coerceAtLeast(1L)
                            (c.downloaded.toFloat() / cTotal.toFloat()).coerceIn(0f, 1f)
                        },
                        true,
                        canResume,
                    )
                    onProgress?.invoke(currentTotal, totalBytes, nextSmooth)
                }
            }
        }

        // Tampilkan progres awal jika melanjutkan (Resume)
        if (canResume && initialDownloaded > 0) {
            notifyProgress(initialDownloaded, true)
        }

        val deferreds = safeMetadata.chunks.mapIndexed { index, chunk ->
            async(Dispatchers.IO) {
                val startByte = chunk.start + chunk.downloaded
                val endByte = chunk.end
                if (startByte <= endByte) {
                    val useSecondary = secondaryClient != null && index == safeMetadata.chunks.lastIndex
                    val chosenClient = if (useSecondary) secondaryClient else client

                    try {
                        downloadChunk(
                            activeClient = chosenClient,
                            url = url,
                            destinationFile = destinationFile,
                            chunk = chunk,
                            startByte = startByte,
                            endByte = endByte,
                            totalDownloaded = totalDownloaded,
                            totalBytes = totalBytes,
                            metaFile = metaFile,
                            metadata = safeMetadata,
                            onProgress = notifyProgress,
                            headers = headers,
                            allowHtml = allowHtml,
                        )
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: NonRetryableDownloadException) {
                        throw e
                    } catch (e: Exception) {
                        // Jika jalur seluler ditolak (403 IP-lock) atau putus, oper sisa byte ke Wi-Fi (client default)
                        if (useSecondary) {
                            val resumeStart = chunk.start + chunk.downloaded
                            if (resumeStart <= endByte) {
                                downloadChunk(
                                    activeClient = client,
                                    url = url,
                                    destinationFile = destinationFile,
                                    chunk = chunk,
                                    startByte = resumeStart,
                                    endByte = endByte,
                                    totalDownloaded = totalDownloaded,
                                    totalBytes = totalBytes,
                                    metaFile = metaFile,
                                    metadata = safeMetadata,
                                    onProgress = notifyProgress,
                                    headers = headers,
                                    allowHtml = allowHtml,
                                )
                            }
                        } else {
                            throw e
                        }
                    }
                }
            }
        }

        deferreds.awaitAll()

        // Hapus metadata saat unduhan telah selesai 100%
        cleanupResumeMeta(destinationFile)
        notifyProgress(totalBytes, true)
        canResume
    }

    private suspend fun downloadChunk(
        activeClient: OkHttpClient = client,
        url: String,
        destinationFile: File,
        chunk: ChunkRecord,
        startByte: Long,
        endByte: Long,
        totalDownloaded: AtomicLong,
        totalBytes: Long,
        metaFile: File,
        metadata: ResumeMetadata,
        onProgress: (currentTotal: Long, force: Boolean) -> Unit,
        headers: Map<String, String>? = null,
        allowHtml: Boolean = false,
    ) {
        val cleanHeaders = sanitizeHeaders(headers)
        val reqBuilder = Request.Builder().url(url)
        cleanHeaders.forEach { (k, v) -> reqBuilder.header(k, v) }
        reqBuilder.header("Range", "bytes=$startByte-$endByte")
        val request = reqBuilder.build()

        var lastSaveTime = System.currentTimeMillis()

        try {
            activeClient.newCall(request).execute().use { response ->
                if (response.code == 403 || response.code == 410) {
                    throw ExpiredUrlException(response.code, "Segmen CDN kadaluwarsa (HTTP ${response.code})", url)
                }
                if (response.code != 206) {
                    if (response.code in 400..499 && response.code != 408 && response.code != 429) {
                        throw NonRetryableDownloadException("Server menolak permintaan (HTTP ${response.code})")
                    }
                    throw IOException(AppStrings.get(R.string.err_download_range_not_206, "Server did not respond to Range with HTTP 206 Partial Content (code: %d)", response.code))
                }

                val contentType = response.header("Content-Type").orEmpty().lowercase()
                if (!allowHtml && contentType.contains("text/html")) {
                    throw NonRetryableDownloadException(
                        AppStrings.get(R.string.err_download_html_instead_of_media, "Server returned an HTML web page instead of binary media."),
                        isUnexpectedHtml = true,
                    )
                }

                val body = response.body ?: throw IOException("Empty response body for range $startByte-$endByte")
                body.byteStream().use { input ->
                    RandomAccessFile(destinationFile, "rw").use { raf ->
                        raf.seek(startByte)
                        val buffer = ByteArray(BUFFER_SIZE)
                        var bytesRead: Int
                        while (input.read(buffer).also { bytesRead = it } != -1) {
                            coroutineContext.ensureActive()
                            BandwidthLimiter.global.acquire(bytesRead)
                            raf.write(buffer, 0, bytesRead)
                            chunk.downloaded += bytesRead
                            val currentTotal = totalDownloaded.addAndGet(bytesRead.toLong())
                            onProgress(currentTotal, false)

                            // Simpan metadata ke disk berkala (setiap 2 detik) agar aman dari force close
                            val now = System.currentTimeMillis()
                            if (now - lastSaveTime >= 2000L) {
                                lastSaveTime = now
                                synchronized(metadata) {
                                    metadata.saveToFile(metaFile)
                                }
                            }
                        }
                    }
                }
            }
        } finally {
            // Pastikan checkpoint byte chunk tersimpan ke disk saat thread selesai atau koneksi drop
            synchronized(metadata) {
                metadata.saveToFile(metaFile)
            }
        }
    }

    private suspend fun downloadSingleStream(
        url: String,
        destinationFile: File,
        knownLength: Long,
        acceptRanges: Boolean,
        onProgress: ((bytesDownloaded: Long, totalBytes: Long, speedBytesPerSec: Long) -> Unit)?,
        headers: Map<String, String>? = null,
        allowHtml: Boolean = false,
        onChunksUpdate: ((chunkProgress: List<Float>, isResumable: Boolean, isResumed: Boolean) -> Unit)? = null,
    ): Pair<Long, Boolean> {
        val existingBytes = if (destinationFile.exists()) destinationFile.length() else 0L
        val canResume = acceptRanges && knownLength > 0 && existingBytes > 0 && existingBytes < knownLength

        val cleanHeaders = sanitizeHeaders(headers)
        val requestBuilder = Request.Builder().url(url)
        cleanHeaders.forEach { (k, v) -> requestBuilder.header(k, v) }
        if (canResume) {
            requestBuilder.header("Range", "bytes=$existingBytes-")
        }

        val request = requestBuilder.build()
        client.newCall(request).execute().use { response ->
            if (response.code == 403 || response.code == 410) {
                throw ExpiredUrlException(response.code, AppStrings.get(R.string.err_download_cdn_expired, "CDN link expired (HTTP %d)", response.code), url)
            }
            if (!response.isSuccessful) {
                if (response.code in 400..499 && response.code != 408 && response.code != 429) {
                    throw NonRetryableDownloadException(AppStrings.get(R.string.err_download_http_failed, "Failed to download file, HTTP code: %d", response.code))
                }
                throw IOException(AppStrings.get(R.string.err_download_http_failed, "Failed to download file, HTTP code: %d", response.code))
            }

            val contentType = response.header("Content-Type").orEmpty().lowercase()
            if (!allowHtml && contentType.contains("text/html")) {
                throw NonRetryableDownloadException(
                    AppStrings.get(R.string.err_download_html_instead_of_media, "Server returned an HTML web page instead of binary media."),
                    isUnexpectedHtml = true,
                )
            }

            val isPartial = response.code == 206
            val isResumed = canResume && isPartial
            val appendMode = isResumed
            val effectiveLength = if (knownLength > 0) knownLength else response.body?.contentLength() ?: -1L

            val body = response.body ?: throw IOException("Empty response body")
            var totalRead = if (appendMode) existingBytes else 0L

            var lastProgressTime = System.currentTimeMillis()
            var lastProgressBytes = totalRead
            var smoothedSpeed = 0L

            val notifyProgress = { currentTotal: Long, force: Boolean ->
                val now = System.currentTimeMillis()
                val elapsed = now - lastProgressTime
                if (force || elapsed >= PROGRESS_THROTTLE_MS || (effectiveLength > 0 && currentTotal >= effectiveLength)) {
                    val deltaBytes = (currentTotal - lastProgressBytes).coerceAtLeast(0L)
                    val instantSpeed = if (elapsed > 0) (deltaBytes * 1000L) / elapsed else 0L
                    smoothedSpeed = if (smoothedSpeed == 0L) instantSpeed else (smoothedSpeed * 3 + instantSpeed) / 4
                    lastProgressTime = now
                    lastProgressBytes = currentTotal
                    val ratio = if (effectiveLength > 0L) (currentTotal.toFloat() / effectiveLength.toFloat()).coerceIn(0f, 1f) else 0f
                    onChunksUpdate?.invoke(listOf(ratio), acceptRanges, isResumed)
                    onProgress?.invoke(currentTotal, effectiveLength, smoothedSpeed)
                }
            }

            if (isResumed && totalRead > 0) {
                notifyProgress(totalRead, true)
            }

            val metaFile = getMetaFile(destinationFile)
            var lastSaveMetaTime = System.currentTimeMillis()

            try {
                body.byteStream().use { input ->
                    FileOutputStream(destinationFile, appendMode).use { output ->
                        val buffer = ByteArray(BUFFER_SIZE)
                        var bytesRead: Int
                        while (input.read(buffer).also { bytesRead = it } != -1) {
                            coroutineContext.ensureActive()
                            BandwidthLimiter.global.acquire(bytesRead)
                            output.write(buffer, 0, bytesRead)
                            totalRead += bytesRead
                            notifyProgress(totalRead, false)

                            val now = System.currentTimeMillis()
                            if (now - lastSaveMetaTime >= 2000L && effectiveLength > 0L) {
                                lastSaveMetaTime = now
                                ResumeMetadata(url, effectiveLength, listOf(ChunkRecord(0, 0, effectiveLength - 1, totalRead))).saveToFile(metaFile)
                            }
                        }
                    }
                }
            } finally {
                if (effectiveLength > 0L) {
                    ResumeMetadata(url, effectiveLength, listOf(ChunkRecord(0, 0, effectiveLength - 1, totalRead))).saveToFile(metaFile)
                }
            }

            notifyProgress(totalRead, true)

            if (!allowHtml && totalRead <= 512) {
                val header = try {
                    val sample = ByteArray(minOf(128, totalRead.toInt()))
                    java.io.FileInputStream(destinationFile).use { it.read(sample) }
                    String(sample, Charsets.UTF_8)
                } catch (_: Exception) {
                    ""
                }
                if (header.contains("<html", ignoreCase = true) || header.contains("<!doctype", ignoreCase = true)) {
                    destinationFile.delete()
                    throw NonRetryableDownloadException(
                        AppStrings.get(R.string.err_download_aborted_html, "Download aborted: downloaded file is an HTML web page (%d bytes).", totalRead),
                        isUnexpectedHtml = true,
                    )
                }
            }

            return Pair(totalRead, isResumed)
        }
    }
}
