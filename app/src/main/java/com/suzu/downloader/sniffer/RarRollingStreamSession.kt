package com.suzu.downloader.sniffer

import com.suzu.downloader.R
import com.suzu.downloader.ui.util.AppStrings

import androidx.annotation.Keep
import com.suzu.downloader.data.network.NetworkClientProvider
import com.suzu.downloader.scraper.FileHosterResolver
import com.suzu.downloader.scraper.RarArchiveBridge
import okhttp3.Call
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.BufferedInputStream
import java.io.File
import java.io.OutputStream
import java.io.RandomAccessFile
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.Future
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock

interface RarStreamSessionHandle {
    val token: String
    val expectedSize: Long
    fun ensureStarted()
    fun streamSlice(start: Long, endInclusive: Long, output: OutputStream)
    fun cancel()
    fun isCompleted(): Boolean
    fun isCancelledOrFailed(): Boolean
    fun getCompletedLocalCacheFile(): File? = null
    fun findClusterSeekPoints(
        targetTimeUs: Long,
    ): Pair<MkvProgressiveClusterIndex.ClusterPoint, MkvProgressiveClusterIndex.ClusterPoint>? = null
    fun getMaxIndexedTimeUs(): Long = -1L
    fun supportsProgressiveClusterSeek(): Boolean = false
}

/**
 * Mengelola sesi streaming & rolling cache di `cacheDir/rar_stream/` untuk arsip `.rar`
 * terkompresi (`-m1`–`-m5`) atau solid melalui [RarArchiveBridge] (libarchive JNI).
 *
 * Fitur & optimasi:
 * - Memeriksa sisa kapasitas penyimpanan (`usableSpace`) sebelum memulai sesi agar tidak ENOSPC.
 * - Memakai aliran HTTP berkesinambungan (`byteStream()`) tanpa memecah koneksi Wi-Fi utama,
 *   dilengkapi ring-buffer mundur 128 KB agar `seek()` mundur pendek dari `libarchive`
 *   disajikan langsung dari RAM tanpa memutus koneksi Google Drive.
 * - Pembatalan instan ([cancel]): memutus OkHttp [Call], menghentikan loop JNI libarchive,
 *   dan menghapus file sementara di `cacheDir`.
 */
class RarRollingStreamSession(
    override val token: String,
    private val entryName: String,
    override val expectedSize: Long,
    private val remoteUrl: String?,
    private val localFile: File?,
    private val headers: Map<String, String>,
    private val cacheRootDir: File,
    private val getWifiClient: () -> OkHttpClient = { NetworkClientProvider.downloadClient },
    private val getCellularClient: () -> OkHttpClient? = { null },
    private val getBufferedDurationMs: () -> Long = { Long.MAX_VALUE },
    private val isBoostDisabled: AtomicBoolean = AtomicBoolean(false),
    private val producerExecutor: ExecutorService,
    private val targetHeaderOffset: Long = 0L,
    private val targetDataEndOffset: Long = -1L,
    private val isSolidArchive: Boolean = false,
    private val onProgressUpdate: (writtenBytes: Long, totalBytes: Long, downloadedBytes: Long, error: String?) -> Unit = { _, _, _, _ -> },
) : RarStreamSessionHandle {
    private val cacheFile: File = File(File(cacheRootDir, "rar_stream"), "$token.tmp")
    private val lock = ReentrantLock()
    private val dataAvailable = lock.newCondition()
    private val clusterIndex = MkvProgressiveClusterIndex()
    private var lastClusterScanBytes: Long = 0L

    @Volatile
    private var writtenBytes: Long = 0L

    private val downloadedBytes = AtomicLong(0L)

    @Volatile
    private var isCompleted: Boolean = false

    @Volatile
    private var errorMessage: String? = null

    private val started = AtomicBoolean(false)
    private val cancelled = AtomicBoolean(false)
    private val activeCalls = ConcurrentHashMap.newKeySet<Call>()

    @Volatile
    private var producerFuture: Future<*>? = null

    @Volatile
    private var currentSource: StreamingSeekableHttpSource? = null

    override fun ensureStarted() {
        if (!started.compareAndSet(false, true)) return
        if (cancelled.get()) return

        cacheFile.parentFile?.let { parent ->
            if (!parent.exists()) parent.mkdirs()
        }

        val checkDir = cacheFile.parentFile ?: cacheRootDir
        val safetyMarginBytes = 64L * 1024L * 1024L
        val reservedByOtherSessions = LocalZipStreamServer.getReservedRollingBytes(excludeToken = token)
        val totalRequiredBytes = expectedSize + reservedByOtherSessions + safetyMarginBytes
        if (expectedSize > 0L && checkDir.usableSpace > 0L && checkDir.usableSpace < totalRequiredBytes) {
            val needMb = (totalRequiredBytes / (1024L * 1024L)).coerceAtLeast(1L)
            val availMb = (checkDir.usableSpace / (1024L * 1024L)).coerceAtLeast(0L)
            val msg = AppStrings.get(
                R.string.err_rar_cache_insufficient,
                "Insufficient cache storage space (need ~%d MB, available %d MB)",
                needMb,
                availMb,
            )
            lock.withLock {
                errorMessage = msg
                dataAvailable.signalAll()
            }
            onProgressUpdate(0L, expectedSize, 0L, msg)
            return
        }

        onProgressUpdate(0L, expectedSize, 0L, null)
        producerFuture = producerExecutor.submit {
            runProducer()
        }
    }

    private fun runProducer() {
        var raf: RandomAccessFile? = null
        try {
            val callback = if (localFile != null && localFile.exists()) {
                raf = RandomAccessFile(localFile, "r")
                LocalFileCallback(raf)
            } else {
                val url = remoteUrl ?: throw IllegalStateException(AppStrings.get(R.string.err_rar_url_empty, "RAR URL is empty"))
                val source = StreamingSeekableHttpSource(url)
                currentSource = source
                RemoteCallback(source)
            }

            val res = RarArchiveBridge.streamEntryToFile(
                callback = callback,
                targetEntryName = entryName,
                outputFile = cacheFile,
            )

            lock.withLock {
                when (res) {
                    RarArchiveBridge.StreamResult.OK -> {
                        val finalLen = if (cacheFile.exists()) cacheFile.length() else writtenBytes
                        writtenBytes = maxOf(writtenBytes, finalLen)
                        isCompleted = true
                        refreshClusterIndexIfNeeded(writtenBytes, force = true)
                        onProgressUpdate(writtenBytes, maxOf(expectedSize, writtenBytes), downloadedBytes.get(), null)
                    }
                    RarArchiveBridge.StreamResult.CANCELLED -> {
                        errorMessage = if (cancelled.get()) {
                            AppStrings.get(R.string.err_status_cancelled, "Cancelled")
                        } else {
                            currentSource?.lastUpstreamError ?: AppStrings.get(R.string.err_rar_stream_disconnected, "RAR streaming connection lost")
                        }
                    }
                    RarArchiveBridge.StreamResult.ENCRYPTED -> {
                        errorMessage = AppStrings.get(R.string.err_rar_encrypted_short, "Encrypted RAR archive")
                    }
                    RarArchiveBridge.StreamResult.NOT_FOUND -> {
                        errorMessage = AppStrings.get(R.string.err_rar_no_video_entry, "No video file found inside RAR archive")
                    }
                    else -> {
                        errorMessage = currentSource?.lastUpstreamError
                            ?: AppStrings.get(R.string.err_rar_decode_failed, "Failed to decode RAR archive (%s)", res.name)
                    }
                }
                if (errorMessage != null && !cancelled.get()) {
                    onProgressUpdate(writtenBytes, expectedSize, downloadedBytes.get(), errorMessage)
                }
                dataAvailable.signalAll()
            }
        } catch (t: Throwable) {
            lock.withLock {
                if (!cancelled.get()) {
                    errorMessage = t.message ?: "Error streaming RAR"
                    onProgressUpdate(writtenBytes, expectedSize, downloadedBytes.get(), errorMessage)
                }
                dataAvailable.signalAll()
            }
        } finally {
            try {
                raf?.close()
            } catch (_: Exception) {}
            currentSource?.close()
            currentSource = null
            cancelActiveCalls()
            if (cancelled.get()) {
                deleteCacheFileQuietly()
            }
        }
    }

    override fun streamSlice(start: Long, endInclusive: Long, output: OutputStream) {
        ensureStarted()
        var pos = start
        val buf = ByteArray(64 * 1024)
        var readerRaf: RandomAccessFile? = null

        try {
            while (pos <= endInclusive) {
                val availableUntil = waitForBytes(pos)
                if (availableUntil < pos) {
                    break
                }

                if (readerRaf == null) {
                    if (!cacheFile.exists()) break
                    readerRaf = RandomAccessFile(cacheFile, "r")
                }

                readerRaf.seek(pos)
                var remainingInWindow = minOf(endInclusive, availableUntil) - pos + 1L
                while (remainingInWindow > 0L && !cancelled.get()) {
                    val toRead = minOf(buf.size.toLong(), remainingInWindow).toInt()
                    val n = readerRaf.read(buf, 0, toRead)
                    if (n <= 0) break
                    output.write(buf, 0, n)
                    pos += n
                    remainingInWindow -= n
                }
                output.flush()
            }
        } finally {
            try {
                readerRaf?.close()
            } catch (_: Exception) {}
        }
    }

    private fun waitForBytes(targetOffset: Long): Long {
        lock.withLock {
            while (!cancelled.get()) {
                if (writtenBytes > targetOffset) {
                    return writtenBytes - 1L
                }
                if (isCompleted) {
                    return writtenBytes - 1L
                }
                if (errorMessage != null) {
                    return -1L
                }
                dataAvailable.await(200, TimeUnit.MILLISECONDS)
            }
            return -1L
        }
    }

    override fun cancel() {
        if (!cancelled.compareAndSet(false, true)) return
        cancelActiveCalls()
        currentSource?.close()
        lock.withLock {
            errorMessage = AppStrings.get(R.string.err_status_cancelled, "Cancelled")
            dataAvailable.signalAll()
        }
        producerFuture?.cancel(true)
        deleteCacheFileQuietly()
    }

    override fun isCompleted(): Boolean = isCompleted

    override fun isCancelledOrFailed(): Boolean {
        return cancelled.get() || errorMessage != null
    }

    override fun getCompletedLocalCacheFile(): File? {
        return if (isCompleted && !cancelled.get() && cacheFile.exists() && cacheFile.length() > 0L) {
            cacheFile
        } else {
            null
        }
    }

    private fun refreshClusterIndexIfNeeded(availBytes: Long = writtenBytes, force: Boolean = false) {
        if (availBytes < 64L || cancelled.get()) return
        if (!force && availBytes - lastClusterScanBytes < 512 * 1024L && clusterIndex.clusterCount() > 0) {
            return
        }
        lastClusterScanBytes = availBytes
        clusterIndex.scanFileUpTo(cacheFile, availBytes)
    }

    override fun findClusterSeekPoints(
        targetTimeUs: Long,
    ): Pair<MkvProgressiveClusterIndex.ClusterPoint, MkvProgressiveClusterIndex.ClusterPoint>? {
        refreshClusterIndexIfNeeded(writtenBytes, force = true)
        return clusterIndex.findSeekPoints(targetTimeUs)
    }

    override fun getMaxIndexedTimeUs(): Long {
        refreshClusterIndexIfNeeded(writtenBytes, force = false)
        return clusterIndex.maxIndexedTimeUs()
    }

    override fun supportsProgressiveClusterSeek(): Boolean {
        refreshClusterIndexIfNeeded(writtenBytes, force = clusterIndex.clusterCount() == 0)
        return clusterIndex.isSupported()
    }

    private fun cancelActiveCalls() {
        val calls = activeCalls.toList()
        calls.forEach { call ->
            try {
                call.cancel()
            } catch (_: Exception) {}
        }
        activeCalls.clear()
    }

    private fun deleteCacheFileQuietly() {
        try {
            if (cacheFile.exists()) {
                cacheFile.delete()
            }
        } catch (_: Exception) {}
    }

    @Keep
    private inner class LocalFileCallback(
        private val raf: RandomAccessFile,
    ) : RarArchiveBridge.RarStreamCallback {
        private val totalLen: Long = raf.length()
        private var lastReported = 0L

        @Keep
        override fun read(buffer: ByteArray): Int {
            if (cancelled.get()) return -1
            val n = raf.read(buffer)
            return if (n < 0) 0 else n
        }

        @Keep
        override fun seek(offset: Long, whence: Int): Long {
            if (cancelled.get()) return -1L
            val target = when (whence) {
                0 -> offset
                1 -> raf.filePointer + offset
                2 -> totalLen + offset
                else -> return -1L
            }
            if (target < 0L || target > totalLen) return -1L
            raf.seek(target)
            return target
        }

        @Keep
        override fun onBytesWritten(totalWritten: Long): Boolean {
            if (cancelled.get()) return false
            lock.withLock {
                writtenBytes = totalWritten
                dataAvailable.signalAll()
            }
            if (totalWritten - lastReported >= 256 * 1024L) {
                lastReported = totalWritten
                refreshClusterIndexIfNeeded(totalWritten, force = false)
                onProgressUpdate(totalWritten, expectedSize, totalWritten, null)
            }
            return !cancelled.get()
        }
    }

    @Keep
    private inner class RemoteCallback(
        private val source: StreamingSeekableHttpSource,
    ) : RarArchiveBridge.RarStreamCallback {
        private var lastReported = 0L

        @Keep
        override fun read(buffer: ByteArray): Int {
            if (cancelled.get()) return -1
            return source.read(buffer)
        }

        @Keep
        override fun seek(offset: Long, whence: Int): Long {
            if (cancelled.get()) return -1L
            return source.seek(offset, whence)
        }

        @Keep
        override fun onBytesWritten(totalWritten: Long): Boolean {
            if (cancelled.get()) return false
            lock.withLock {
                writtenBytes = totalWritten
                dataAvailable.signalAll()
            }
            if (totalWritten - lastReported >= 256 * 1024L) {
                lastReported = totalWritten
                refreshClusterIndexIfNeeded(totalWritten, force = false)
                onProgressUpdate(totalWritten, expectedSize, downloadedBytes.get(), null)
            }
            return !cancelled.get()
        }
    }

    internal companion object {
        /**
         * Memvalidasi apakah respons HTTP aman untuk posisi byte [requestedStart]:
         * - Menolak halaman HTML (membedakan kuota Google Drive habis, akses privat, rate-limit, vs tautan kedaluwarsa).
         * - Untuk `requestedStart > 0`, WAJIB HTTP 206 dengan awal `Content-Range` cocok (tidak pernah
         *   menerima HTTP 200 dari byte 0 lalu menyamar sebagai offset jauh yang memicu ARCHIVE_ERROR).
         */
        fun validateRangeHttpResponse(
            code: Int,
            requestedStart: Long,
            contentType: String?,
            contentRangeHeader: String?,
            htmlBodySnippet: String? = null,
            finalUrl: String? = null,
        ): String? {
            val ct = contentType?.lowercase().orEmpty()
            if (ct.contains("text/html") || ct.contains("application/xhtml")) {
                val snippet = htmlBodySnippet.orEmpty()
                val urlStr = finalUrl.orEmpty()
                return when {
                    FileHosterResolver.isGoogleDriveQuotaHtml(snippet) ->
                        AppStrings.get(R.string.err_rar_gdrive_quota, "Google Drive download quota exceeded. Try another mirror or wait up to 24 hours.")
                    FileHosterResolver.isGoogleDrivePrivateOrLoginHtml(snippet, urlStr) ->
                        AppStrings.get(R.string.err_rar_gdrive_private, "Google Drive file is private or requires login.")
                    FileHosterResolver.isGoogleDriveRateLimitHtml(snippet, urlStr) ->
                        AppStrings.get(R.string.err_rar_gdrive_rate_limit, "Google Drive temporarily rate-limited the request. Try again shortly.")
                    else ->
                        AppStrings.get(R.string.err_rar_link_expired_html, "RAR link expired or server returned an HTML page")
                }
            }
            if (requestedStart > 0L) {
                if (code == 200) {
                    return "Server mengabaikan HTTP Range saat melompat ke episode ini (HTTP 200)"
                }
                if (code != 206) {
                    return AppStrings.get(R.string.err_rar_chunk_http_failed, "Failed to read RAR chunk (HTTP %d)", code)
                }
                if (!contentRangeHeader.isNullOrBlank()) {
                    val rangeStart = Regex("bytes\\s+(\\d+)-", RegexOption.IGNORE_CASE)
                        .find(contentRangeHeader)
                        ?.groupValues?.getOrNull(1)
                        ?.toLongOrNull()
                    if (rangeStart != null && rangeStart != requestedStart) {
                        return AppStrings.get(R.string.err_rar_range_mismatch, "HTTP Range offset mismatch (%d != %d)", rangeStart, requestedStart)
                    }
                }
            } else if (code != 200 && code != 206) {
                return AppStrings.get(R.string.err_rar_open_http_failed, "Failed to open RAR archive (HTTP %d)", code)
            }
            return null
        }

        private fun readHtmlSnippetQuietly(body: okhttp3.ResponseBody?, maxBytes: Int = 16 * 1024): String {
            if (body == null) return ""
            return try {
                val stream = body.byteStream()
                val buf = ByteArray(maxBytes)
                var totalRead = 0
                while (totalRead < maxBytes) {
                    val n = stream.read(buf, totalRead, maxBytes - totalRead)
                    if (n <= 0) break
                    totalRead += n
                }
                String(buf, 0, totalRead, Charsets.UTF_8)
            } catch (_: Exception) {
                ""
            }
        }
    }

    /**
     * Seekable HTTP stream dengan:
     * - Bounded Header-Walk (16 KB) saat `libarchive` melompati header episode sebelum [targetHeaderOffset]
     *   agar pindah ke episode 2..N tidak membuka belasan koneksi penuh ke Google Drive.
     * - Multi-Thread Sliding-Window Prefetch (3 worker × 2 MB chunk, maks 4 chunk = 8 MB RAM)
     *   sehingga unduhan jaringan berjalan paralel sambil `libarchive` mendekompresi RAR5 di CPU.
     * - Ring-buffer mundur 128 KB di RAM untuk backward seek pendek `libarchive`.
     * - Fallback otomatis ke single-stream bila server menolak HTTP 206 Range.
     */
    private inner class StreamingSeekableHttpSource(
        private val url: String,
    ) {
        private val firstPrefetchChunkSize = 512L * 1024L
        private val prefetchChunkSize = 2L * 1024L * 1024L
        private val prefetchWorkerCount = 3
        private val prefetchWindowChunks = 4
        private val headerWalkChunkSize = 16 * 1024L

        private fun chunkIndexForRelOffset(relOffset: Long): Long {
            if (relOffset < firstPrefetchChunkSize) return 0L
            return 1L + (relOffset - firstPrefetchChunkSize) / prefetchChunkSize
        }

        private fun chunkStartForIndex(chunkIdx: Long): Long {
            if (chunkIdx <= 0L) return prefetchBaseOffset
            return prefetchBaseOffset + firstPrefetchChunkSize + (chunkIdx - 1L) * prefetchChunkSize
        }

        private var position: Long = 0L
        private var totalSize: Long = -1L

        @Volatile
        var lastUpstreamError: String? = null
            private set

        @Volatile
        private var fatalUpstreamError: Boolean = false

        @Volatile
        private var rangePrefetchSupported: Boolean = true

        private var activeCall: Call? = null
        private var activeResponseBody: okhttp3.ResponseBody? = null
        private var activeStream: BufferedInputStream? = null
        private var streamOffset: Long = -1L

        // Bounded header-walk cache (digunakan hanya saat melompati header episode sebelum targetHeaderOffset)
        private var headerBufStart: Long = -1L
        private var headerBufData: ByteArray = ByteArray(0)
        private var consecutivePreHeaderBytes: Long = 0L

        // Sliding-window multi-thread prefetch state
        private var prefetchExecutor: ExecutorService? = null
        private var prefetchBaseOffset: Long = -1L
        private var prefetchUpperBound: Long = -1L
        private val prefetchFutures = ConcurrentHashMap<Long, Future<PrefetchChunkResult>>()
        private var currentChunkIdx: Long = -1L
        private var currentChunkData: ByteArray? = null

        // Ring buffer 128 KB menyimpan byte terakhir yang terbaca dari jaringan untuk backward seek pendek
        private val ringCapacity = 128 * 1024
        private val ringBuffer = ByteArray(ringCapacity)
        private var ringTotalWritten: Long = 0L // total offset ujung akhir data yang ada di ring

        private fun recordIntoRing(data: ByteArray, offset: Int, len: Int, startFileOffset: Long) {
            if (len <= 0) return
            if (startFileOffset != ringTotalWritten) {
                ringTotalWritten = startFileOffset
            }
            if (len >= ringCapacity) {
                val tailStart = offset + (len - ringCapacity)
                System.arraycopy(data, tailStart, ringBuffer, 0, ringCapacity)
                ringTotalWritten = startFileOffset + len
                return
            }
            var srcPos = offset
            var remaining = len
            var curOffset = startFileOffset
            while (remaining > 0) {
                val ringIdx = (curOffset % ringCapacity).toInt()
                val spaceToEnd = ringCapacity - ringIdx
                val chunk = minOf(remaining, spaceToEnd)
                System.arraycopy(data, srcPos, ringBuffer, ringIdx, chunk)
                srcPos += chunk
                remaining -= chunk
                curOffset += chunk
            }
            ringTotalWritten = startFileOffset + len
        }

        private fun readFromRingIfAvailable(pos: Long, out: ByteArray): Int {
            val ringStart = (ringTotalWritten - ringCapacity).coerceAtLeast(0L)
            if (ringTotalWritten <= 0L || pos < ringStart || pos >= ringTotalWritten) {
                return 0
            }
            val available = (ringTotalWritten - pos).toInt()
            val toCopy = minOf(out.size, available)
            var dstPos = 0
            var remaining = toCopy
            var curPos = pos
            while (remaining > 0) {
                val ringIdx = (curPos % ringCapacity).toInt()
                val chunk = minOf(remaining, ringCapacity - ringIdx)
                System.arraycopy(ringBuffer, ringIdx, out, dstPos, chunk)
                dstPos += chunk
                remaining -= chunk
                curPos += chunk
            }
            return toCopy
        }

        private fun ensureTotalSize(): Long {
            if (totalSize > 0L) return totalSize
            if (targetHeaderOffset > 0L && !isSolidArchive) {
                // Probe 16 KB pertama untuk header RAR + totalSize tanpa membuka koneksi penuh
                if (fetchHeaderWalkChunk(0L) && totalSize > 0L) {
                    return totalSize
                }
                if (fatalUpstreamError) return -1L
            }
            openStreamAt(0L)
            return totalSize
        }

        private fun fetchHeaderWalkChunk(startPos: Long): Boolean {
            val endInclusive = if (totalSize > 0L) {
                minOf(totalSize - 1L, startPos + headerWalkChunkSize - 1L)
            } else {
                startPos + headerWalkChunkSize - 1L
            }
            val req = buildRequest(url, "bytes=$startPos-$endInclusive")
            val call = getWifiClient().newCall(req)
            activeCalls.add(call)
            return try {
                call.execute().use { resp ->
                    val code = resp.code
                    val contentType = resp.header("Content-Type")
                    val contentRange = resp.header("Content-Range")
                    val isHtml = contentType?.contains("html", ignoreCase = true) == true
                    val htmlSnippet = if (isHtml) readHtmlSnippetQuietly(resp.body) else null
                    val finalRespUrl = resp.request.url.toString()
                    val validationErr = validateRangeHttpResponse(
                        code = code,
                        requestedStart = startPos,
                        contentType = contentType,
                        contentRangeHeader = contentRange,
                        htmlBodySnippet = htmlSnippet,
                        finalUrl = finalRespUrl,
                    )
                    if (validationErr != null) {
                        lastUpstreamError = validationErr
                        if (isHtml || (code in 400..499 && code != 408 && code != 429)) {
                            fatalUpstreamError = true
                            call.cancel()
                        }
                        return false
                    }
                    if (code != 206) {
                        rangePrefetchSupported = false
                        call.cancel()
                        return false
                    }
                    if (totalSize <= 0L) {
                        val parsedTotal = contentRange?.substringAfterLast('/')?.toLongOrNull() ?: -1L
                        if (parsedTotal > 0L) totalSize = parsedTotal
                    }
                    val bytes = resp.body?.bytes() ?: ByteArray(0)
                    if (bytes.isEmpty()) return false
                    headerBufStart = startPos
                    headerBufData = bytes
                    downloadedBytes.addAndGet(bytes.size.toLong())
                    true
                }
            } catch (_: Exception) {
                false
            } finally {
                activeCalls.remove(call)
            }
        }

        private fun readFromHeaderWalk(pos: Long, out: ByteArray): Int {
            val bufEnd = headerBufStart + headerBufData.size
            if (headerBufStart < 0L || pos < headerBufStart || pos >= bufEnd) {
                if (!fetchHeaderWalkChunk(pos)) return -1
            }
            val startIdx = (pos - headerBufStart).toInt()
            val avail = headerBufData.size - startIdx
            if (avail <= 0) return -1
            val toCopy = minOf(out.size, avail)
            System.arraycopy(headerBufData, startIdx, out, 0, toCopy)
            recordIntoRing(out, 0, toCopy, pos)
            return toCopy
        }

        private fun resetPrefetcher() {
            prefetchFutures.values.forEach { future ->
                try {
                    future.cancel(true)
                } catch (_: Exception) {}
            }
            prefetchFutures.clear()
            prefetchBaseOffset = -1L
            prefetchUpperBound = -1L
            currentChunkIdx = -1L
            currentChunkData = null
        }

        private fun getOrCreatePrefetchExecutor(): ExecutorService {
            val existing = prefetchExecutor
            if (existing != null && !existing.isShutdown) return existing
            val created = Executors.newFixedThreadPool(prefetchWorkerCount) { r ->
                Thread(r, "rar-prefetch-${token.take(6)}").apply { isDaemon = true }
            }
            prefetchExecutor = created
            return created
        }

        private fun ensurePrefetchWindow(pos: Long) {
            val upper = if (!isSolidArchive && targetDataEndOffset > 0L && pos >= targetHeaderOffset) {
                minOf(totalSize, targetDataEndOffset + 64 * 1024L).coerceAtLeast(pos + 1L)
            } else {
                totalSize
            }
            if (prefetchBaseOffset < 0L || pos < prefetchBaseOffset || pos >= upper) {
                resetPrefetcher()
                prefetchBaseOffset = pos
                prefetchUpperBound = upper
            } else if (upper > prefetchUpperBound) {
                prefetchUpperBound = upper
            }

            val curIdx = chunkIndexForRelOffset(pos - prefetchBaseOffset)
            // Hapus chunk lama yang sudah terlewati
            val staleKeys = prefetchFutures.keys.filter { it < curIdx }
            staleKeys.forEach { k ->
                prefetchFutures.remove(k)?.cancel(true)
            }

            val exec = getOrCreatePrefetchExecutor()
            for (offsetIdx in 0 until prefetchWindowChunks) {
                val idx = curIdx + offsetIdx
                val chunkStart = chunkStartForIndex(idx)
                if (chunkStart >= prefetchUpperBound) break
                if (!prefetchFutures.containsKey(idx)) {
                    val thisChunkSize = if (idx == 0L) firstPrefetchChunkSize else prefetchChunkSize
                    val chunkEnd = minOf(prefetchUpperBound - 1L, chunkStart + thisChunkSize - 1L)
                    prefetchFutures[idx] = exec.submit<PrefetchChunkResult> {
                        downloadPrefetchChunk(idx, chunkStart, chunkEnd)
                    }
                }
            }
        }

        private fun downloadPrefetchChunk(
            chunkIdx: Long,
            chunkStart: Long,
            chunkEnd: Long,
        ): PrefetchChunkResult {
            var attempt = 0
            val maxAttempts = 4
            val preferCellular = chunkIdx % 3L == 2L && !isBoostDisabled.get() && getCellularClient() != null
            while (attempt < maxAttempts && !cancelled.get() && !fatalUpstreamError) {
                val useCell = (preferCellular && attempt == 0) ||
                    (attempt == maxAttempts - 1 && !isBoostDisabled.get() && getCellularClient() != null)
                val clientToUse = if (useCell) getCellularClient() ?: getWifiClient() else getWifiClient()
                val req = buildRequest(url, "bytes=$chunkStart-$chunkEnd")
                val call = clientToUse.newCall(req)
                activeCalls.add(call)
                try {
                    call.execute().use { resp ->
                        val code = resp.code
                        val contentType = resp.header("Content-Type")
                        val contentRange = resp.header("Content-Range")
                        val isHtml = contentType?.contains("html", ignoreCase = true) == true
                        val htmlSnippet = if (isHtml) readHtmlSnippetQuietly(resp.body) else null
                        val finalRespUrl = resp.request.url.toString()

                        if (useCell && (code == 401 || code == 403)) {
                            isBoostDisabled.set(true)
                            attempt++
                            continue
                        }

                        val validationErr = validateRangeHttpResponse(
                            code = code,
                            requestedStart = chunkStart,
                            contentType = contentType,
                            contentRangeHeader = contentRange,
                            htmlBodySnippet = htmlSnippet,
                            finalUrl = finalRespUrl,
                        )
                        if (validationErr != null) {
                            if (code == 200 && chunkStart > 0L && !isHtml) {
                                call.cancel()
                                return PrefetchChunkResult(rangeRejected = true, error = validationErr)
                            }
                            if (isHtml || (code in 400..499 && code != 408 && code != 429)) {
                                call.cancel()
                                return PrefetchChunkResult(fatal = true, error = validationErr)
                            }
                            lastUpstreamError = validationErr
                        } else if (code != 206) {
                            call.cancel()
                            return PrefetchChunkResult(rangeRejected = true)
                        } else {
                            val expectedLen = (chunkEnd - chunkStart + 1L).toInt()
                            val bytes = resp.body?.bytes() ?: ByteArray(0)
                            if (bytes.isNotEmpty()) {
                                val totalDl = downloadedBytes.addAndGet(bytes.size.toLong())
                                onProgressUpdate(writtenBytes, expectedSize, totalDl, null)
                                // Pastikan tidak terpotong di tengah koneksi
                                if (bytes.size >= expectedLen || chunkStart + bytes.size >= totalSize) {
                                    return PrefetchChunkResult(data = bytes)
                                }
                            }
                        }
                    }
                } catch (_: Exception) {
                    if (useCell) {
                        isBoostDisabled.set(true)
                    }
                } finally {
                    activeCalls.remove(call)
                }
                attempt++
                if (attempt < maxAttempts && !cancelled.get() && !fatalUpstreamError) {
                    try {
                        Thread.sleep(350L * attempt)
                    } catch (_: InterruptedException) {
                        return PrefetchChunkResult(error = AppStrings.get(R.string.err_status_cancelled, "Cancelled"))
                    }
                }
            }
            return PrefetchChunkResult(error = lastUpstreamError ?: AppStrings.get(R.string.err_rar_chunk_download_failed, "Failed to download RAR chunk"))
        }

        private fun readFromPrefetcher(pos: Long, out: ByteArray): Int {
            ensurePrefetchWindow(pos)
            val curIdx = chunkIndexForRelOffset(pos - prefetchBaseOffset)
            val chunkData = if (currentChunkIdx == curIdx && currentChunkData != null) {
                currentChunkData!!
            } else {
                val future = prefetchFutures[curIdx] ?: return -1
                val res = try {
                    future.get()
                } catch (_: Exception) {
                    return -1
                }
                if (res.fatal) {
                    lastUpstreamError = res.error
                    fatalUpstreamError = true
                    resetPrefetcher()
                    return -1
                }
                if (res.rangeRejected) {
                    rangePrefetchSupported = false
                    resetPrefetcher()
                    return Int.MIN_VALUE // sinyal fallback ke single stream
                }
                val loaded = res.data
                if (loaded == null || loaded.isEmpty()) {
                    if (res.error != null) lastUpstreamError = res.error
                    return -1
                }
                currentChunkIdx = curIdx
                currentChunkData = loaded
                prefetchFutures.remove(curIdx)
                loaded
            }

            val chunkStart = chunkStartForIndex(curIdx)
            val offsetInChunk = (pos - chunkStart).toInt()
            if (offsetInChunk < 0 || offsetInChunk >= chunkData.size) {
                currentChunkIdx = -1L
                currentChunkData = null
                return -1
            }
            val toCopy = minOf(out.size, chunkData.size - offsetInChunk)
            System.arraycopy(chunkData, offsetInChunk, out, 0, toCopy)
            recordIntoRing(out, 0, toCopy, pos)
            if (offsetInChunk + toCopy >= chunkData.size) {
                currentChunkIdx = -1L
                currentChunkData = null
            }
            return toCopy
        }

        private fun openStreamAt(startPos: Long, maxAttempts: Int = 4): Boolean {
            var attempt = 0
            while (attempt < maxAttempts && !cancelled.get()) {
                val clientToUse = if (attempt == maxAttempts - 1 && !isBoostDisabled.get()) {
                    getCellularClient() ?: getWifiClient()
                } else {
                    getWifiClient()
                }
                closeActiveStreamOnly()
                val req = buildRequest(url, "bytes=$startPos-")
                val call = clientToUse.newCall(req)
                activeCalls.add(call)
                activeCall = call
                try {
                    val resp = call.execute()
                    val code = resp.code
                    val contentType = resp.header("Content-Type")
                    val contentRange = resp.header("Content-Range")
                    val isHtml = contentType?.contains("html", ignoreCase = true) == true
                    val htmlSnippet = if (isHtml) readHtmlSnippetQuietly(resp.body) else null
                    val finalRespUrl = resp.request.url.toString()
                    val validationErr = validateRangeHttpResponse(
                        code = code,
                        requestedStart = startPos,
                        contentType = contentType,
                        contentRangeHeader = contentRange,
                        htmlBodySnippet = htmlSnippet,
                        finalUrl = finalRespUrl,
                    )
                    if (validationErr == null) {
                        lastUpstreamError = null
                        if (totalSize <= 0L) {
                            val parsedTotal = contentRange?.substringAfterLast('/')?.toLongOrNull()
                                ?: resp.header("Content-Length")?.toLongOrNull()?.let { startPos + it }
                                ?: -1L
                            if (parsedTotal > 0L) {
                                totalSize = parsedTotal
                            }
                        }
                        val body = resp.body
                        if (body != null) {
                            activeResponseBody = body
                            activeStream = BufferedInputStream(body.byteStream(), 256 * 1024)
                            streamOffset = startPos
                            return true
                        }
                        resp.close()
                    } else {
                        lastUpstreamError = validationErr
                        if (isHtml) {
                            call.cancel()
                        }
                        resp.close()
                        val isFatalClientOrHtml = isHtml ||
                            (code in 400..499 && code != 408 && code != 429)
                        if (isFatalClientOrHtml) {
                            fatalUpstreamError = true
                            return false
                        }
                    }
                } catch (_: Exception) {
                    closeActiveStreamOnly()
                }
                attempt++
                if (attempt < maxAttempts && !cancelled.get()) {
                    try {
                        Thread.sleep(400L * attempt)
                    } catch (_: InterruptedException) {
                        return false
                    }
                }
            }
            return false
        }

        fun seek(offset: Long, whence: Int): Long {
            if (cancelled.get()) return -1L
            val total = ensureTotalSize()
            if (total <= 0L) return -1L
            val target = when (whence) {
                0 -> offset
                1 -> position + offset
                2 -> total + offset
                else -> return -1L
            }
            if (target < 0L || target > total) return -1L

            if (target != position) {
                consecutivePreHeaderBytes = 0L
            }

            val ringStart = (ringTotalWritten - ringCapacity).coerceAtLeast(0L)
            if (target >= ringStart && target <= ringTotalWritten) {
                position = target
                return target
            }

            // Jika seek jauh ke luar jendela prefetch aktif, reset jendela agar tidak membuang bandwidth
            if (prefetchBaseOffset >= 0L) {
                val windowMax = chunkStartForIndex(currentChunkIdx.coerceAtLeast(0L) + prefetchWindowChunks)
                if (target < prefetchBaseOffset || target >= windowMax) {
                    resetPrefetcher()
                }
            }

            // Jika seek maju kecil (< 512 KB) di stream aktif yang sinkron, skip sambil mengisi ring buffer
            if (activeStream != null && streamOffset == position && target > position && target - position <= 512 * 1024L) {
                var rem = target - position
                val skipBuf = ByteArray(16 * 1024)
                while (rem > 0L && !cancelled.get()) {
                    val n = activeStream?.read(skipBuf, 0, minOf(skipBuf.size.toLong(), rem).toInt()) ?: -1
                    if (n <= 0) break
                    recordIntoRing(skipBuf, 0, n, streamOffset)
                    rem -= n
                    position += n
                    streamOffset += n
                }
                if (rem == 0L) return position
            }

            position = target
            return target
        }

        fun read(out: ByteArray): Int {
            if (cancelled.get() || fatalUpstreamError) return -1
            val total = ensureTotalSize()
            if (total == 0L || (total < 0L && position > 0L)) return -1
            if (total > 0L && position >= total) return 0

            // 1. Layani dari ring buffer bila posisi berada di dalam 128 KB terakhir yang sudah terbaca
            val fromRing = readFromRingIfAvailable(position, out)
            if (fromRing > 0) {
                position += fromRing
                return fromRing
            }

            // 2. Bounded Header-Walk saat libarchive melewati header episode sebelum targetHeaderOffset
            if (rangePrefetchSupported && !isSolidArchive && targetHeaderOffset > 0L &&
                position < targetHeaderOffset && consecutivePreHeaderBytes < 64 * 1024L
            ) {
                val n = readFromHeaderWalk(position, out)
                if (n > 0) {
                    position += n
                    consecutivePreHeaderBytes += n
                    return n
                }
                if (fatalUpstreamError) return -1
            }

            // 3. Multi-Thread Sliding-Window Prefetch (3 koneksi paralel × 2 MB)
            if (rangePrefetchSupported && total > prefetchChunkSize / 2) {
                val prefetched = readFromPrefetcher(position, out)
                if (prefetched > 0) {
                    position += prefetched
                    return prefetched
                }
                if (fatalUpstreamError || cancelled.get()) return -1
                if (prefetched != Int.MIN_VALUE) {
                    // Jika prefetcher gagal non-fatal, coba fallback ke single stream di bawah
                    resetPrefetcher()
                }
            }

            // 4. Fallback single-stream sekuensial
            if (activeStream == null || streamOffset != position) {
                if (!openStreamAt(position)) return -1
            }

            var attempts = 0
            while (attempts < 4 && !cancelled.get()) {
                val stream = activeStream
                val n = if (stream != null) {
                    try {
                        stream.read(out, 0, out.size)
                    } catch (_: Exception) {
                        -1
                    }
                } else {
                    -1
                }

                if (n > 0) {
                    recordIntoRing(out, 0, n, streamOffset)
                    position += n
                    streamOffset += n
                    val totalDl = downloadedBytes.addAndGet(n.toLong())
                    if (totalDl % (512 * 1024L) < n) {
                        onProgressUpdate(writtenBytes, expectedSize, totalDl, null)
                    }
                    return n
                }

                if (total > 0L && position >= total) return 0

                attempts++
                if (attempts < 4 && !cancelled.get()) {
                    try {
                        Thread.sleep(400L * attempts)
                    } catch (_: InterruptedException) {
                        return -1
                    }
                    if (!openStreamAt(position)) {
                        return -1
                    }
                }
            }
            return if (total > 0L && position >= total) 0 else -1
        }

        private fun closeActiveStreamOnly() {
            activeCall?.let {
                activeCalls.remove(it)
                try {
                    it.cancel()
                } catch (_: Exception) {}
            }
            activeCall = null
            try {
                activeStream?.close()
            } catch (_: Exception) {}
            activeStream = null
            try {
                activeResponseBody?.close()
            } catch (_: Exception) {}
            activeResponseBody = null
            streamOffset = -1L
        }

        private fun buildRequest(targetUrl: String, rangeHeader: String): Request {
            val builder = Request.Builder()
                .url(targetUrl)
                .get()
                .header("Range", rangeHeader)
            var hasUa = false
            headers.forEach { (k, v) ->
                if (!k.equals("Range", ignoreCase = true) && !k.equals("Accept-Encoding", ignoreCase = true)) {
                    if (k.equals("User-Agent", ignoreCase = true)) hasUa = true
                    builder.header(k, v)
                }
            }
            if (!hasUa) {
                builder.header("User-Agent", FileHosterResolver.DESKTOP_UA)
            }
            return builder.build()
        }

        fun close() {
            resetPrefetcher()
            cancelActiveCalls()
            try {
                prefetchExecutor?.shutdownNow()
            } catch (_: Exception) {}
            prefetchExecutor = null
            closeActiveStreamOnly()
        }
    }

    private data class PrefetchChunkResult(
        val data: ByteArray? = null,
        val fatal: Boolean = false,
        val rangeRejected: Boolean = false,
        val error: String? = null,
    )
}
