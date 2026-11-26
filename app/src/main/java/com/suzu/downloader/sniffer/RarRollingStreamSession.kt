package com.suzu.downloader.sniffer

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
import java.util.concurrent.Future
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock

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
    val token: String,
    private val entryName: String,
    val expectedSize: Long,
    private val remoteUrl: String?,
    private val localFile: File?,
    private val headers: Map<String, String>,
    private val cacheRootDir: File,
    private val getWifiClient: () -> OkHttpClient = { NetworkClientProvider.downloadClient },
    private val getCellularClient: () -> OkHttpClient? = { null },
    private val getBufferedDurationMs: () -> Long = { Long.MAX_VALUE },
    private val isBoostDisabled: AtomicBoolean = AtomicBoolean(false),
    private val producerExecutor: ExecutorService,
    private val onProgressUpdate: (writtenBytes: Long, totalBytes: Long, downloadedBytes: Long, error: String?) -> Unit = { _, _, _, _ -> },
) {
    private val cacheFile: File = File(File(cacheRootDir, "rar_stream"), "$token.tmp")
    private val lock = ReentrantLock()
    private val dataAvailable = lock.newCondition()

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

    fun ensureStarted() {
        if (!started.compareAndSet(false, true)) return
        if (cancelled.get()) return

        cacheFile.parentFile?.let { parent ->
            if (!parent.exists()) parent.mkdirs()
        }

        val checkDir = cacheFile.parentFile ?: cacheRootDir
        val safetyMarginBytes = 64L * 1024L * 1024L
        if (expectedSize > 0L && checkDir.usableSpace > 0L && checkDir.usableSpace < expectedSize + safetyMarginBytes) {
            val needMb = String.format(Locale.US, "%.0f", (expectedSize + safetyMarginBytes) / (1024f * 1024f))
            val availMb = String.format(Locale.US, "%.0f", checkDir.usableSpace / (1024f * 1024f))
            val msg = "Ruang penyimpanan cache tidak mencukupi (butuh ~${needMb} MB, tersisa ${availMb} MB)"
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
                val url = remoteUrl ?: throw IllegalStateException("URL RAR kosong")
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
                        onProgressUpdate(writtenBytes, maxOf(expectedSize, writtenBytes), downloadedBytes.get(), null)
                    }
                    RarArchiveBridge.StreamResult.CANCELLED -> {
                        errorMessage = "Dibatalkan"
                    }
                    RarArchiveBridge.StreamResult.ENCRYPTED -> {
                        errorMessage = "Arsip RAR terenkripsi"
                    }
                    RarArchiveBridge.StreamResult.NOT_FOUND -> {
                        errorMessage = "Berkas video tidak ditemukan di dalam RAR"
                    }
                    else -> {
                        errorMessage = "Gagal mendekode arsip RAR (${res.name})"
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

    fun streamSlice(start: Long, endInclusive: Long, output: OutputStream) {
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

    fun cancel() {
        if (!cancelled.compareAndSet(false, true)) return
        cancelActiveCalls()
        currentSource?.close()
        lock.withLock {
            errorMessage = "Dibatalkan"
            dataAvailable.signalAll()
        }
        producerFuture?.cancel(true)
        deleteCacheFileQuietly()
    }

    fun isCancelledOrFailed(): Boolean {
        return cancelled.get() || errorMessage != null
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
                onProgressUpdate(totalWritten, expectedSize, downloadedBytes.get(), null)
            }
            return !cancelled.get()
        }
    }

    /**
     * Seekable HTTP stream berkesinambungan dengan ring-buffer mundur 128 KB di RAM:
     * - Tidak memutus koneksi Wi-Fi utama selama `libarchive` membaca sekuensial.
     * - `seek()` mundur maupun maju di dalam jendela 128 KB terakhir disajikan langsung dari
     *   ring-buffer di RAM tanpa menutup socket Google Drive.
     * - Jika koneksi Wi-Fi utama gagal setelah retry dan jalur seluler tersedia, otomatis
     *   fallback ke `cellularClient`.
     */
    private inner class StreamingSeekableHttpSource(
        private val url: String,
    ) {
        private var position: Long = 0L
        private var totalSize: Long = -1L

        private var activeCall: Call? = null
        private var activeResponseBody: okhttp3.ResponseBody? = null
        private var activeStream: BufferedInputStream? = null
        private var streamOffset: Long = -1L

        // Ring buffer 128 KB menyimpan byte terakhir yang terbaca dari jaringan untuk backward seek pendek
        private val ringCapacity = 128 * 1024
        private val ringBuffer = ByteArray(ringCapacity)
        private var ringTotalWritten: Long = 0L // total offset ujung akhir data yang ada di ring

        private fun recordIntoRing(data: ByteArray, offset: Int, len: Int, startFileOffset: Long) {
            if (len <= 0) return
            if (startFileOffset != ringTotalWritten) {
                // Lompatan non-kontigu: reset ring ke blok baru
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
            openStreamAt(0L)
            return totalSize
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
                    if (resp.isSuccessful || resp.code == 206) {
                        if (totalSize <= 0L) {
                            val cr = resp.header("Content-Range")
                            val parsedTotal = cr?.substringAfterLast('/')?.toLongOrNull()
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
                        val code = resp.code
                        resp.close()
                        if (code in 400..499 && code != 408 && code != 429) {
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

            val ringStart = (ringTotalWritten - ringCapacity).coerceAtLeast(0L)
            if (target >= ringStart && target <= ringTotalWritten) {
                position = target
                return target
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
            if (cancelled.get()) return -1
            val total = ensureTotalSize()
            if (total <= 0L) return -1
            if (position >= total) return 0

            // Layani dari ring buffer bila posisi berada di dalam 128 KB terakhir yang sudah terbaca
            val fromRing = readFromRingIfAvailable(position, out)
            if (fromRing > 0) {
                position += fromRing
                return fromRing
            }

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

                if (position >= total) return 0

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
            return if (position >= total) 0 else -1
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
            closeActiveStreamOnly()
        }
    }
}
