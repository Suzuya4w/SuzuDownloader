package com.suzu.downloader.sniffer

import android.content.Context
import com.suzu.downloader.data.network.NetworkClientProvider
import com.suzu.downloader.downloader.DownloadFormatUtils
import com.suzu.downloader.scraper.FileHosterResolver
import com.suzu.downloader.scraper.RemoteRarReader
import com.suzu.downloader.scraper.RemoteZipReader
import okhttp3.Call
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.io.RandomAccessFile
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import java.util.zip.Inflater
import java.util.zip.InflaterInputStream
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Proxy HTTP lokal (`http://127.0.0.1:<port>/archive/<token>/<filename>`) untuk memutar
 * atau mengunduh berkas video/audio langsung dari dalam arsip `.zip` maupun `.rar`
 * (baik mode Store `-m0` via HTTP Range maupun mode terkompresi `-m1`–`-m5` / solid
 * melalui rolling cache `libarchive` JNI) tanpa perlu mengunduh/mengekstrak keseluruhan arsip.
 */
object LocalZipStreamServer {

    data class RemoteArchiveEntry(
        val fileName: String,
        val displayName: String,
        val dataOffset: Long,
        val compressedSize: Long,
        val uncompressedSize: Long,
        val isStoredUncompressed: Boolean,
        val isDeflated: Boolean = false,
        val requiresNativeDecompression: Boolean = false,
        val headerOffset: Long = dataOffset,
    )

    data class RegisteredArchiveEntry(
        val token: String,
        val remoteUrl: String?,
        val localFile: File?,
        val headers: Map<String, String>,
        val entry: RemoteArchiveEntry,
    )

    data class RollingProgress(
        val token: String,
        val writtenBytes: Long,
        val totalBytes: Long,
        val downloadedBytes: Long,
        val errorMessage: String? = null,
    )

    private val entries = ConcurrentHashMap<String, RegisteredArchiveEntry>()
    private val rollingSessions = ConcurrentHashMap<String, RarRollingStreamSession>()
    private val activeDirectCalls = ConcurrentHashMap.newKeySet<Call>()
    private val executor = Executors.newCachedThreadPool()
    private val rollingProducerExecutor = Executors.newCachedThreadPool()

    private val _activeRollingProgress = MutableStateFlow<RollingProgress?>(null)
    val activeRollingProgress: StateFlow<RollingProgress?> = _activeRollingProgress.asStateFlow()

    @Volatile
    private var serverSocket: ServerSocket? = null

    @Volatile
    private var boundPort: Int = -1

    @Volatile
    private var appCacheDir: File? = null

    @Volatile
    private var dualCellularClient: OkHttpClient? = null

    @Volatile
    private var dualBufferedDurationMs: AtomicLong? = null

    private val isDualBoostDisabled = AtomicBoolean(false)

    private val client: OkHttpClient
        get() = NetworkClientProvider.defaultClient

    fun init(context: Context) {
        val dir = context.applicationContext.cacheDir
        appCacheDir = dir
        cleanupStaleRollingCache(dir)
    }

    fun attachDualNetwork(cellularClient: OkHttpClient?, bufferedDurationMs: AtomicLong?) {
        this.dualCellularClient = cellularClient
        this.dualBufferedDurationMs = bufferedDurationMs
        this.isDualBoostDisabled.set(false)
    }

    fun detachDualNetwork() {
        this.dualCellularClient = null
        this.dualBufferedDurationMs = null
        this.isDualBoostDisabled.set(false)
    }

    fun cancelAllRollingSessions() {
        _activeRollingProgress.value = null
        val sessions = rollingSessions.values.toList()
        rollingSessions.clear()
        sessions.forEach { session ->
            try {
                session.cancel()
            } catch (_: Exception) {}
        }
        val calls = activeDirectCalls.toList()
        activeDirectCalls.clear()
        calls.forEach { call ->
            try {
                call.cancel()
            } catch (_: Exception) {}
        }
        appCacheDir?.let { dir ->
            executor.execute {
                cleanupStaleRollingCache(dir)
            }
        }
    }

    private fun cleanupStaleRollingCache(cacheRoot: File) {
        try {
            val dir = File(cacheRoot, "rar_stream")
            if (dir.exists() && dir.isDirectory) {
                dir.listFiles()?.forEach { file ->
                    try {
                        file.delete()
                    } catch (_: Exception) {}
                }
            }
        } catch (_: Exception) {}
    }

    private fun resolveCacheRootDir(): File {
        return appCacheDir ?: File(System.getProperty("java.io.tmpdir") ?: ".", "suzu_rar_cache")
    }

    @Synchronized
    fun ensureStarted(): Int {
        val current = serverSocket
        if (current != null && !current.isClosed && boundPort > 0) {
            return boundPort
        }
        val sock = ServerSocket(0, 16, InetAddress.getByName("127.0.0.1"))
        serverSocket = sock
        boundPort = sock.localPort
        executor.execute { acceptLoop(sock) }
        return boundPort
    }

    fun registerRemoteEntry(
        zipUrl: String,
        headers: Map<String, String> = emptyMap(),
        entry: RemoteZipReader.RemoteZipEntry,
    ): String {
        return registerRemoteArchiveEntry(
            archiveUrl = zipUrl,
            headers = headers,
            entry = entry.toArchiveEntry(),
            pathPrefix = "zip",
        )
    }

    fun registerRemoteRarEntry(
        rarUrl: String,
        headers: Map<String, String> = emptyMap(),
        entry: RemoteRarReader.RemoteRarEntry,
    ): String {
        val archiveEntry = entry.toArchiveEntry()
        val prefix = if (archiveEntry.requiresNativeDecompression) "rar-cache" else "archive"
        return registerRemoteArchiveEntry(
            archiveUrl = rarUrl,
            headers = headers,
            entry = archiveEntry,
            pathPrefix = prefix,
        )
    }

    fun registerRemoteArchiveEntry(
        archiveUrl: String,
        headers: Map<String, String> = emptyMap(),
        entry: RemoteArchiveEntry,
        pathPrefix: String = "archive",
    ): String {
        val port = ensureStarted()
        val key = "$archiveUrl|${entry.fileName}|${entry.headerOffset}|${entry.dataOffset}"
        val existing = entries.values.firstOrNull {
            "${it.remoteUrl}|${it.entry.fileName}|${it.entry.headerOffset}|${it.entry.dataOffset}" == key
        }
        val token = existing?.token ?: UUID.randomUUID().toString().replace("-", "").take(16)
        if (existing == null || existing.headers != headers) {
            entries[token] = RegisteredArchiveEntry(
                token = token,
                remoteUrl = archiveUrl,
                localFile = null,
                headers = headers,
                entry = entry,
            )
        }
        val encodedName = URLEncoder.encode(entry.displayName, "UTF-8").replace("+", "%20")
        return "http://127.0.0.1:$port/$pathPrefix/$token/$encodedName"
    }

    fun registerLocalFileEntry(
        file: File,
        entry: RemoteZipReader.RemoteZipEntry,
    ): String {
        return registerLocalArchiveEntry(
            file = file,
            entry = entry.toArchiveEntry(),
            pathPrefix = "zip",
        )
    }

    fun registerLocalRarEntry(
        file: File,
        entry: RemoteRarReader.RemoteRarEntry,
    ): String {
        val archiveEntry = entry.toArchiveEntry()
        val prefix = if (archiveEntry.requiresNativeDecompression) "rar-cache" else "archive"
        return registerLocalArchiveEntry(
            file = file,
            entry = archiveEntry,
            pathPrefix = prefix,
        )
    }

    fun registerLocalArchiveEntry(
        file: File,
        entry: RemoteArchiveEntry,
        pathPrefix: String = "archive",
    ): String {
        val port = ensureStarted()
        val key = "${file.absolutePath}|${entry.fileName}|${entry.headerOffset}|${entry.dataOffset}"
        val existing = entries.values.firstOrNull {
            "${it.localFile?.absolutePath}|${it.entry.fileName}|${it.entry.headerOffset}|${it.entry.dataOffset}" == key
        }
        val token = existing?.token ?: UUID.randomUUID().toString().replace("-", "").take(16)
        if (existing == null) {
            entries[token] = RegisteredArchiveEntry(
                token = token,
                remoteUrl = null,
                localFile = file,
                headers = emptyMap(),
                entry = entry,
            )
        }
        val encodedName = URLEncoder.encode(entry.displayName, "UTF-8").replace("+", "%20")
        return "http://127.0.0.1:$port/$pathPrefix/$token/$encodedName"
    }

    private fun RemoteZipReader.RemoteZipEntry.toArchiveEntry(): RemoteArchiveEntry {
        return RemoteArchiveEntry(
            fileName = fileName,
            displayName = displayName,
            dataOffset = dataOffset,
            compressedSize = compressedSize,
            uncompressedSize = uncompressedSize,
            isStoredUncompressed = isStoredUncompressed,
            isDeflated = isDeflated,
            requiresNativeDecompression = false,
            headerOffset = localHeaderOffset,
        )
    }

    private fun RemoteRarReader.RemoteRarEntry.toArchiveEntry(): RemoteArchiveEntry {
        val useNative = requiresNativeDecompression && !isStreamable
        return RemoteArchiveEntry(
            fileName = fileName,
            displayName = displayName,
            dataOffset = dataOffset,
            compressedSize = packedSize,
            uncompressedSize = unpackedSize,
            isStoredUncompressed = isStreamable,
            isDeflated = false,
            requiresNativeDecompression = useNative,
            headerOffset = headerOffset,
        )
    }

    private fun acceptLoop(sock: ServerSocket) {
        while (!sock.isClosed) {
            try {
                val clientSocket = sock.accept()
                executor.execute { handleConnection(clientSocket) }
            } catch (_: Throwable) {
                if (sock.isClosed) break
            }
        }
    }

    private fun handleConnection(socket: Socket) {
        socket.use { sock ->
            try {
                sock.soTimeout = 30_000
                val input = BufferedInputStream(sock.getInputStream())
                val output = BufferedOutputStream(sock.getOutputStream())

                val requestLines = mutableListOf<String>()
                while (true) {
                    val line = readAsciiLine(input) ?: break
                    if (line.isEmpty()) break
                    requestLines.add(line)
                    if (requestLines.size > 64) break
                }
                if (requestLines.isEmpty()) return

                val firstParts = requestLines[0].split(' ')
                if (firstParts.size < 2) return
                val method = firstParts[0].uppercase()
                val rawPath = firstParts[1].substringBefore('?')

                val token = when {
                    rawPath.startsWith("/zip/") -> rawPath.removePrefix("/zip/").substringBefore('/')
                    rawPath.startsWith("/archive/") -> rawPath.removePrefix("/archive/").substringBefore('/')
                    rawPath.startsWith("/rar-cache/") -> rawPath.removePrefix("/rar-cache/").substringBefore('/')
                    else -> {
                        writeSimpleResponse(output, 404, "Not Found")
                        return
                    }
                }

                val reg = entries[token]
                if (reg == null) {
                    writeSimpleResponse(output, 404, "Not Found")
                    return
                }

                var rangeHeader: String? = null
                for (i in 1 until requestLines.size) {
                    val line = requestLines[i]
                    val colon = line.indexOf(':')
                    if (colon > 0 && line.substring(0, colon).trim().equals("Range", ignoreCase = true)) {
                        rangeHeader = line.substring(colon + 1).trim()
                        break
                    }
                }

                serveEntry(method, rangeHeader, reg, output)
            } catch (_: Throwable) {
                // Koneksi ditutup oleh ExoPlayer saat seek/close
            }
        }
    }

    private fun getOrCreateRollingSession(reg: RegisteredArchiveEntry): RarRollingStreamSession {
        val existing = rollingSessions[reg.token]
        if (existing != null && !existing.isCancelledOrFailed()) {
            return existing
        }

        // Jaga agar cacheDir hanya menyimpan 1 rolling cache aktif per sesi tontonan
        val staleKeys = rollingSessions.keys.filter { it != reg.token }
        staleKeys.forEach { key ->
            rollingSessions.remove(key)?.cancel()
        }

        val session = RarRollingStreamSession(
            token = reg.token,
            entryName = reg.entry.fileName,
            expectedSize = reg.entry.uncompressedSize.coerceAtLeast(reg.entry.compressedSize),
            remoteUrl = reg.remoteUrl,
            localFile = reg.localFile,
            headers = reg.headers,
            cacheRootDir = resolveCacheRootDir(),
            getWifiClient = { NetworkClientProvider.downloadClient },
            getCellularClient = { dualCellularClient },
            getBufferedDurationMs = { dualBufferedDurationMs?.get() ?: Long.MAX_VALUE },
            isBoostDisabled = isDualBoostDisabled,
            producerExecutor = rollingProducerExecutor,
            onProgressUpdate = { written, total, downloaded, err ->
                _activeRollingProgress.value = RollingProgress(
                    token = reg.token,
                    writtenBytes = written,
                    totalBytes = total,
                    downloadedBytes = downloaded,
                    errorMessage = err,
                )
            },
        )
        rollingSessions[reg.token] = session
        session.ensureStarted()
        return session
    }

    private fun serveEntry(
        method: String,
        rangeHeader: String?,
        reg: RegisteredArchiveEntry,
        output: OutputStream,
    ) {
        val entry = reg.entry
        val totalSize = entry.uncompressedSize.coerceAtLeast(entry.compressedSize)
        if (totalSize <= 0L) {
            writeSimpleResponse(output, 416, "Empty entry")
            return
        }

        val mime = DownloadFormatUtils.resolveMimeType(
            entry.displayName,
            FileHosterResolver.inferIsVideo(entry.displayName),
        )

        val parsedRange = parseByteRange(rangeHeader, totalSize)
        if (rangeHeader != null && parsedRange == null) {
            val headers = buildString {
                append("HTTP/1.1 416 Range Not Satisfiable\r\n")
                append("Content-Range: bytes */$totalSize\r\n")
                append("Connection: close\r\n\r\n")
            }
            output.write(headers.toByteArray(StandardCharsets.US_ASCII))
            output.flush()
            return
        }

        val start = parsedRange?.first ?: 0L
        val end = parsedRange?.second ?: (totalSize - 1L)
        val contentLength = end - start + 1L
        val isPartial = parsedRange != null

        val headerStr = buildString {
            append(if (isPartial) "HTTP/1.1 206 Partial Content\r\n" else "HTTP/1.1 200 OK\r\n")
            append("Content-Type: $mime\r\n")
            append("Accept-Ranges: bytes\r\n")
            append("Content-Length: $contentLength\r\n")
            if (isPartial) {
                append("Content-Range: bytes $start-$end/$totalSize\r\n")
            }
            append("Connection: close\r\n\r\n")
        }
        output.write(headerStr.toByteArray(StandardCharsets.US_ASCII))
        output.flush()

        if (method == "HEAD") return

        when {
            entry.requiresNativeDecompression -> {
                val session = getOrCreateRollingSession(reg)
                session.streamSlice(start, end, output)
            }
            entry.isStoredUncompressed -> {
                streamStoredSlice(reg, start, end, output)
            }
            entry.isDeflated -> {
                streamDeflatedSlice(reg, start, contentLength, output)
            }
        }
    }

    private fun applyUpstreamHeaders(builder: Request.Builder, headers: Map<String, String>) {
        var hasUserAgent = false
        headers.forEach { (k, v) ->
            if (!k.equals("Range", ignoreCase = true) && !k.equals("Accept-Encoding", ignoreCase = true)) {
                if (k.equals("User-Agent", ignoreCase = true)) {
                    hasUserAgent = true
                }
                builder.header(k, v)
            }
        }
        if (!hasUserAgent) {
            builder.header("User-Agent", FileHosterResolver.DESKTOP_UA)
        }
    }

    private fun streamStoredSlice(
        reg: RegisteredArchiveEntry,
        start: Long,
        end: Long,
        output: OutputStream,
    ) {
        val entry = reg.entry
        val absStart = entry.dataOffset + start
        val absEnd = entry.dataOffset + end
        val expectedBytes = absEnd - absStart + 1L

        val localFile = reg.localFile
        if (localFile != null && localFile.exists()) {
            RandomAccessFile(localFile, "r").use { raf ->
                raf.seek(absStart)
                val buf = ByteArray(64 * 1024)
                var remaining = expectedBytes
                while (remaining > 0L) {
                    val toRead = minOf(buf.size.toLong(), remaining).toInt()
                    val read = raf.read(buf, 0, toRead)
                    if (read <= 0) break
                    output.write(buf, 0, read)
                    remaining -= read
                }
                output.flush()
            }
            return
        }

        val remoteUrl = reg.remoteUrl ?: return
        val reqBuilder = Request.Builder()
            .url(remoteUrl)
            .get()
            .header("Range", "bytes=$absStart-$absEnd")
        applyUpstreamHeaders(reqBuilder, reg.headers)
        val request = reqBuilder.build()

        // Dual-Boost untuk mode Store (ZIP/RAR -m0) saat durasi buffer < 5 detik
        val cellClient = dualCellularClient
        val bufMs = dualBufferedDurationMs?.get() ?: Long.MAX_VALUE
        if (cellClient != null && !isDualBoostDisabled.get() && bufMs < 5000L) {
            val cellCall = cellClient.newCall(request)
            activeDirectCalls.add(cellCall)
            try {
                cellCall.execute().use { resp ->
                    if (resp.code == 206 || (resp.isSuccessful && absStart == 0L)) {
                        val stream = resp.body?.byteStream()
                        if (stream != null) {
                            copyExactly(stream, output, expectedBytes)
                            return
                        }
                    } else if (resp.code == 401 || resp.code == 403) {
                        isDualBoostDisabled.set(true)
                    }
                }
            } catch (_: Exception) {
                isDualBoostDisabled.set(true)
            } finally {
                activeDirectCalls.remove(cellCall)
            }
        }

        val wifiCall = client.newCall(request)
        activeDirectCalls.add(wifiCall)
        try {
            wifiCall.execute().use { resp ->
                if (resp.code != 206 && !(resp.isSuccessful && absStart == 0L)) {
                    return
                }
                val stream = resp.body?.byteStream() ?: return
                copyExactly(stream, output, expectedBytes)
            }
        } finally {
            activeDirectCalls.remove(wifiCall)
        }
    }

    private fun streamDeflatedSlice(
        reg: RegisteredArchiveEntry,
        skipUncompressedBytes: Long,
        bytesToEmit: Long,
        output: OutputStream,
    ) {
        val entry = reg.entry
        val absStart = entry.dataOffset
        val absEnd = entry.dataOffset + entry.compressedSize - 1L

        val rawInput: InputStream = if (reg.localFile != null && reg.localFile.exists()) {
            val raf = RandomAccessFile(reg.localFile, "r")
            raf.seek(absStart)
            object : InputStream() {
                var remaining = entry.compressedSize
                override fun read(): Int {
                    if (remaining <= 0L) return -1
                    remaining--
                    return raf.read()
                }
                override fun read(b: ByteArray, off: Int, len: Int): Int {
                    if (remaining <= 0L) return -1
                    val toRead = minOf(len.toLong(), remaining).toInt()
                    val n = raf.read(b, off, toRead)
                    if (n > 0) remaining -= n
                    return n
                }
                override fun close() {
                    raf.close()
                }
            }
        } else {
            val remoteUrl = reg.remoteUrl ?: return
            val reqBuilder = Request.Builder()
                .url(remoteUrl)
                .get()
                .header("Range", "bytes=$absStart-$absEnd")
            applyUpstreamHeaders(reqBuilder, reg.headers)
            val call = client.newCall(reqBuilder.build())
            activeDirectCalls.add(call)
            val resp = try {
                call.execute()
            } catch (e: Exception) {
                activeDirectCalls.remove(call)
                throw e
            }
            val bodyStream = if (resp.code == 206 || (resp.isSuccessful && absStart == 0L)) {
                resp.body?.byteStream()
            } else {
                null
            }
            if (bodyStream == null) {
                resp.close()
                activeDirectCalls.remove(call)
                return
            }
            object : InputStream() {
                override fun read(): Int = bodyStream.read()
                override fun read(b: ByteArray, off: Int, len: Int): Int = bodyStream.read(b, off, len)
                override fun close() {
                    try {
                        resp.close()
                    } finally {
                        activeDirectCalls.remove(call)
                    }
                }
            }
        }

        val inflater = Inflater(true)
        InflaterInputStream(rawInput, inflater, 64 * 1024).use { infStream ->
            val buf = ByteArray(64 * 1024)
            var toSkip = skipUncompressedBytes
            while (toSkip > 0L) {
                val read = infStream.read(buf, 0, minOf(buf.size.toLong(), toSkip).toInt())
                if (read <= 0) return
                toSkip -= read
            }
            copyExactly(infStream, output, bytesToEmit)
        }
    }

    private fun copyExactly(input: InputStream, output: OutputStream, totalToCopy: Long) {
        val buf = ByteArray(64 * 1024)
        var remaining = totalToCopy
        while (remaining > 0L) {
            val toRead = minOf(buf.size.toLong(), remaining).toInt()
            val read = input.read(buf, 0, toRead)
            if (read <= 0) break
            output.write(buf, 0, read)
            remaining -= read
        }
        output.flush()
    }

    private fun parseByteRange(rangeHeader: String?, totalSize: Long): Pair<Long, Long>? {
        if (rangeHeader.isNullOrBlank()) return null
        if (!rangeHeader.startsWith("bytes=", ignoreCase = true)) return null
        val spec = rangeHeader.substringAfter('=').substringBefore(',').trim()
        val parts = spec.split('-', limit = 2)
        if (parts.size != 2) return null
        val startStr = parts[0].trim()
        val endStr = parts[1].trim()
        return if (startStr.isEmpty()) {
            val suffixLen = endStr.toLongOrNull() ?: return null
            if (suffixLen <= 0L) return null
            val start = (totalSize - suffixLen).coerceAtLeast(0L)
            start to (totalSize - 1L)
        } else {
            val start = startStr.toLongOrNull() ?: return null
            if (start < 0L || start >= totalSize) return null
            val end = if (endStr.isEmpty()) {
                totalSize - 1L
            } else {
                (endStr.toLongOrNull() ?: return null).coerceAtMost(totalSize - 1L)
            }
            if (end < start) return null
            start to end
        }
    }

    private fun readAsciiLine(input: InputStream): String? {
        val sb = StringBuilder()
        var b = input.read()
        if (b == -1) return null
        while (b != -1) {
            if (b == '\n'.code) break
            if (b != '\r'.code) sb.append(b.toChar())
            b = input.read()
        }
        return sb.toString()
    }

    private fun writeSimpleResponse(output: OutputStream, code: Int, reason: String) {
        val msg = "HTTP/1.1 $code $reason\r\nContent-Length: 0\r\nConnection: close\r\n\r\n"
        output.write(msg.toByteArray(StandardCharsets.US_ASCII))
        output.flush()
    }
}
