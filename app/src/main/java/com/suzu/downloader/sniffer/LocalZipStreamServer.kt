package com.suzu.downloader.sniffer

import com.suzu.downloader.data.network.NetworkClientProvider
import com.suzu.downloader.downloader.DownloadFormatUtils
import com.suzu.downloader.scraper.RemoteZipReader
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
import java.util.zip.Inflater
import java.util.zip.InflaterInputStream

/**
 * Proxy HTTP lokal (`http://127.0.0.1:<port>/zip/<token>/<filename>`) untuk memutar
 * atau mengunduh berkas video/audio langsung dari dalam arsip `.zip` jarak jauh (via HTTP Range)
 * maupun `.zip` lokal tanpa perlu mengunduh/mengekstrak keseluruhan arsip terlebih dahulu.
 */
object LocalZipStreamServer {

    data class RegisteredZipEntry(
        val token: String,
        val remoteUrl: String?,
        val localFile: File?,
        val headers: Map<String, String>,
        val entry: RemoteZipReader.RemoteZipEntry,
    )

    private val entries = ConcurrentHashMap<String, RegisteredZipEntry>()
    private val executor = Executors.newCachedThreadPool()

    @Volatile
    private var serverSocket: ServerSocket? = null

    @Volatile
    private var boundPort: Int = -1

    private val client: OkHttpClient
        get() = NetworkClientProvider.defaultClient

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
        val port = ensureStarted()
        val key = "${zipUrl}|${entry.fileName}|${entry.localHeaderOffset}"
        val existing = entries.values.firstOrNull {
            "${it.remoteUrl}|${it.entry.fileName}|${it.entry.localHeaderOffset}" == key
        }
        val token = existing?.token ?: UUID.randomUUID().toString().replace("-", "").take(16)
        if (existing == null) {
            entries[token] = RegisteredZipEntry(
                token = token,
                remoteUrl = zipUrl,
                localFile = null,
                headers = headers,
                entry = entry,
            )
        }
        val encodedName = URLEncoder.encode(entry.displayName, "UTF-8").replace("+", "%20")
        return "http://127.0.0.1:$port/zip/$token/$encodedName"
    }

    fun registerLocalFileEntry(
        file: File,
        entry: RemoteZipReader.RemoteZipEntry,
    ): String {
        val port = ensureStarted()
        val key = "${file.absolutePath}|${entry.fileName}|${entry.localHeaderOffset}"
        val existing = entries.values.firstOrNull {
            "${it.localFile?.absolutePath}|${it.entry.fileName}|${it.entry.localHeaderOffset}" == key
        }
        val token = existing?.token ?: UUID.randomUUID().toString().replace("-", "").take(16)
        if (existing == null) {
            entries[token] = RegisteredZipEntry(
                token = token,
                remoteUrl = null,
                localFile = file,
                headers = emptyMap(),
                entry = entry,
            )
        }
        val encodedName = URLEncoder.encode(entry.displayName, "UTF-8").replace("+", "%20")
        return "http://127.0.0.1:$port/zip/$token/$encodedName"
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

                if (!rawPath.startsWith("/zip/")) {
                    writeSimpleResponse(output, 404, "Not Found")
                    return
                }

                val token = rawPath.removePrefix("/zip/").substringBefore('/')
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

    private fun serveEntry(
        method: String,
        rangeHeader: String?,
        reg: RegisteredZipEntry,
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
            com.suzu.downloader.scraper.FileHosterResolver.inferIsVideo(entry.displayName),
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

        if (entry.isStoredUncompressed) {
            streamStoredSlice(reg, start, end, output)
        } else if (entry.isDeflated) {
            streamDeflatedSlice(reg, start, contentLength, output)
        }
    }

    private fun streamStoredSlice(
        reg: RegisteredZipEntry,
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
        reg.headers.forEach { (k, v) ->
            if (!k.equals("Range", ignoreCase = true) && !k.equals("Accept-Encoding", ignoreCase = true)) {
                reqBuilder.header(k, v)
            }
        }
        client.newCall(reqBuilder.build()).execute().use { resp ->
            val stream = resp.body?.byteStream() ?: return
            copyExactly(stream, output, expectedBytes)
        }
    }

    private fun streamDeflatedSlice(
        reg: RegisteredZipEntry,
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
            reg.headers.forEach { (k, v) ->
                if (!k.equals("Range", ignoreCase = true) && !k.equals("Accept-Encoding", ignoreCase = true)) {
                    reqBuilder.header(k, v)
                }
            }
            val resp = client.newCall(reqBuilder.build()).execute()
            val bodyStream = resp.body?.byteStream()
            if (bodyStream == null) {
                resp.close()
                return
            }
            object : InputStream() {
                override fun read(): Int = bodyStream.read()
                override fun read(b: ByteArray, off: Int, len: Int): Int = bodyStream.read(b, off, len)
                override fun close() {
                    resp.close()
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
