package com.suzu.downloader.downloader

import com.suzu.downloader.data.network.NetworkClientProvider
import com.suzu.downloader.scraper.PlatformDetector
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.RandomAccessFile
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.min

/**
 * Universal Multi-Threaded Segmented Download Engine (HTTP Range: bytes).
 *
 * Menerapkan chunking byte dinamis, penulisan aman via RandomAccessFile di App Cache,
 * pembatasan thread anti-rate-limit untuk CDN media sosial (1-2 thread) vs direct link (4-8 thread),
 * serta fallback otomatis ke single-thread streaming jika server tidak mendukung Range.
 */
class MultiThreadDownloadEngine(
    private val client: OkHttpClient = NetworkClientProvider.downloadClient,
) {
    companion object {
        const val MIN_CHUNK_SIZE = 1024 * 1024 * 2L // Ambang minimal 2 MB per chunk
        const val MAX_DIRECT_THREADS = 4            // 4 paralel threads untuk direct link umum
        const val MAX_SOCIAL_THREADS = 1            // 1 thread (single stream) untuk CDN sosmed anti HTTP 429
        const val BUFFER_SIZE = 8192
    }

    data class DownloadResult(
        val success: Boolean,
        val totalBytes: Long,
        val outputFile: File,
        val isMultiThreaded: Boolean,
    )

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
    fun resolveThreadBudget(url: String): Int {
        return if (PlatformDetector.isSocialCdn(url)) {
            MAX_SOCIAL_THREADS
        } else {
            MAX_DIRECT_THREADS
        }
    }

    /**
     * Menjalankan proses pengunduhan ke file tujuan di App Cache (Staging).
     */
    suspend fun download(
        url: String,
        destinationFile: File,
        onProgress: ((bytesDownloaded: Long, totalBytes: Long) -> Unit)? = null,
    ): DownloadResult = withContext(Dispatchers.IO) {
        destinationFile.parentFile?.mkdirs()
        if (destinationFile.exists()) {
            destinationFile.delete()
        }

        // 1. Periksa kapabilitas server via HTTP HEAD Request
        var contentLength = -1L
        var acceptRanges = false

        try {
            val headRequest = Request.Builder().url(url).head().build()
            client.newCall(headRequest).execute().use { response ->
                if (response.isSuccessful) {
                    contentLength = response.header("Content-Length")?.toLongOrNull() ?: -1L
                    val rangesHeader = response.header("Accept-Ranges")
                    acceptRanges = rangesHeader?.equals("bytes", ignoreCase = true) == true
                }
            }
        } catch (_: Exception) {
            // Jika HEAD gagal (misal server menolak method HEAD), biarkan lanjut ke fallback
        }

        // 2. Evaluasi kebijakan batas thread (Thread Budget Policy)
        val threadBudget = resolveThreadBudget(url)
        val chunks = if (acceptRanges && contentLength > 0) {
            calculateChunks(contentLength, threadBudget, MIN_CHUNK_SIZE)
        } else {
            emptyList()
        }

        val useMultiThread = chunks.size > 1

        if (useMultiThread) {
            // Mode Segmented Multi-Threaded Download
            downloadMultiThreaded(url, destinationFile, contentLength, chunks, onProgress)
            DownloadResult(
                success = true,
                totalBytes = contentLength,
                outputFile = destinationFile,
                isMultiThreaded = true,
            )
        } else {
            // Mode Single-Thread Streaming Fallback
            val totalBytes = downloadSingleStream(url, destinationFile, contentLength, onProgress)
            DownloadResult(
                success = true,
                totalBytes = totalBytes,
                outputFile = destinationFile,
                isMultiThreaded = false,
            )
        }
    }

    private suspend fun downloadMultiThreaded(
        url: String,
        destinationFile: File,
        totalBytes: Long,
        chunks: List<Pair<Long, Long>>,
        onProgress: ((bytesDownloaded: Long, totalBytes: Long) -> Unit)?,
    ) = coroutineScope {
        // Alokasikan ukuran file di awal agar penulisan paralel di App Cache aman
        RandomAccessFile(destinationFile, "rw").use { raf ->
            raf.setLength(totalBytes)
        }

        val totalDownloaded = AtomicLong(0L)

        val deferreds = chunks.map { (startByte, endByte) ->
            async(Dispatchers.IO) {
                downloadChunk(url, destinationFile, startByte, endByte, totalDownloaded, totalBytes, onProgress)
            }
        }

        deferreds.awaitAll()
    }

    private fun downloadChunk(
        url: String,
        destinationFile: File,
        startByte: Long,
        endByte: Long,
        totalDownloaded: AtomicLong,
        totalBytes: Long,
        onProgress: ((bytesDownloaded: Long, totalBytes: Long) -> Unit)?,
    ) {
        val request = Request.Builder()
            .url(url)
            .header("Range", "bytes=$startByte-$endByte")
            .build()

        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful && response.code != 206) {
                throw IOException("Gagal mengunduh segmen range $startByte-$endByte, HTTP kode: ${response.code}")
            }

            val contentType = response.header("Content-Type").orEmpty().lowercase()
            if (contentType.contains("text/html")) {
                throw IOException("Server mengembalikan halaman web HTML alih-alih media binary.")
            }

            val body = response.body ?: throw IOException("Empty response body for range $startByte-$endByte")
            body.byteStream().use { input ->
                RandomAccessFile(destinationFile, "rw").use { raf ->
                    raf.seek(startByte)
                    val buffer = ByteArray(BUFFER_SIZE)
                    var bytesRead: Int
                    while (input.read(buffer).also { bytesRead = it } != -1) {
                        raf.write(buffer, 0, bytesRead)
                        val currentTotal = totalDownloaded.addAndGet(bytesRead.toLong())
                        onProgress?.invoke(currentTotal, totalBytes)
                    }
                }
            }
        }
    }

    private fun downloadSingleStream(
        url: String,
        destinationFile: File,
        knownLength: Long,
        onProgress: ((bytesDownloaded: Long, totalBytes: Long) -> Unit)?,
    ): Long {
        val request = Request.Builder().url(url).build()
        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                throw IOException("Gagal mengunduh file, HTTP kode: ${response.code}")
            }

            val contentType = response.header("Content-Type").orEmpty().lowercase()
            if (contentType.contains("text/html")) {
                throw IOException("Server mengembalikan halaman web HTML alih-alih media biner.")
            }

            val body = response.body ?: throw IOException("Empty response body")
            val effectiveLength = if (knownLength > 0) knownLength else body.contentLength()

            body.byteStream().use { input ->
                FileOutputStream(destinationFile).use { output ->
                    val buffer = ByteArray(BUFFER_SIZE)
                    var bytesRead: Int
                    var totalRead = 0L
                    while (input.read(buffer).also { bytesRead = it } != -1) {
                        output.write(buffer, 0, bytesRead)
                        totalRead += bytesRead
                        onProgress?.invoke(totalRead, effectiveLength)
                    }
                    if (totalRead <= 512) {
                        val header = try {
                            val sample = ByteArray(minOf(128, totalRead.toInt()))
                            java.io.FileInputStream(destinationFile).use { it.read(sample) }
                            String(sample, Charsets.UTF_8)
                        } catch (_: Exception) {
                            ""
                        }
                        if (header.contains("<html", ignoreCase = true) || header.contains("<!doctype", ignoreCase = true)) {
                            destinationFile.delete()
                            throw IOException("Unduhan dibatalkan: File yang diunduh berupa halaman web HTML ($totalRead bytes).")
                        }
                    }
                    return totalRead
                }
            }
        }
    }
}
