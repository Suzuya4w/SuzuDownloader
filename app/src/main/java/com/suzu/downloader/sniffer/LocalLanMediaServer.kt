package com.suzu.downloader.sniffer

import android.content.Context
import android.net.Uri
import android.net.wifi.WifiManager
import android.os.Build
import android.os.PowerManager
import com.suzu.downloader.downloader.DownloadFormatUtils
import java.io.BufferedInputStream
import java.io.File
import java.io.FileInputStream
import java.io.InputStream
import java.io.OutputStream
import java.io.RandomAccessFile
import java.net.DatagramSocket
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.net.URL
import java.nio.charset.StandardCharsets
import java.security.SecureRandom
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors

/**
 * Server HTTP LAN sementara yang dibuka di HP hanya selama sesi Cast ke PC berlangsung
 * agar PC (`mpv` / `VLC` / Browser via `relay.py`) dapat memutar:
 * 1. File video lokal di HP (`content://` MediaStore/SAF atau `file://` Vault/publik)
 * 2. Stream loopback lokal (`http://127.0.0.1:<port>/...` seperti arsip ZIP/RAR lokal atau Mega)
 *
 * Dilindungi token acak 24 karakter per sesi dan langsung dimatikan saat Cast dihentikan.
 */
object LocalLanMediaServer {

    private val lock = Any()
    private val workerPool = java.util.concurrent.ThreadPoolExecutor(
        2,
        16,
        30L,
        java.util.concurrent.TimeUnit.SECONDS,
        java.util.concurrent.LinkedBlockingQueue(64),
        java.util.concurrent.ThreadPoolExecutor.CallerRunsPolicy(),
    ).apply { allowCoreThreadTimeOut(true) }
    private val random = SecureRandom()

    @Volatile
    private var lastActivityMs: Long = 0L

    @Volatile
    private var serverSocket: ServerSocket? = null

    @Volatile
    private var boundPort: Int = 0

    private data class ExposedLanItem(
        val mediaUri: String,
        val mimeType: String,
    )

    @Volatile
    private var activeToken: String = ""

    private val exposedItems = ConcurrentHashMap<Int, ExposedLanItem>()

    @Volatile
    private var appContext: Context? = null

    private var wakeLock: PowerManager.WakeLock? = null
    private var wifiLock: WifiManager.WifiLock? = null

    private fun acquireLocksLocked(context: Context) {
        try {
            if (wakeLock == null) {
                val pm = context.applicationContext.getSystemService(Context.POWER_SERVICE) as? PowerManager
                wakeLock = pm?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "SuzuDownloader:LanCastWakeLock")?.apply {
                    setReferenceCounted(false)
                }
            }
            if (wakeLock?.isHeld == false) {
                wakeLock?.acquire(4L * 60L * 60L * 1000L)
            }
        } catch (_: Exception) {}
        try {
            if (wifiLock == null) {
                val wm = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
                val mode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    WifiManager.WIFI_MODE_FULL_LOW_LATENCY
                } else {
                    @Suppress("DEPRECATION")
                    WifiManager.WIFI_MODE_FULL_HIGH_PERF
                }
                wifiLock = wm?.createWifiLock(mode, "SuzuDownloader:LanCastWifiLock")?.apply {
                    setReferenceCounted(false)
                }
            }
            if (wifiLock?.isHeld == false) {
                wifiLock?.acquire()
            }
        } catch (_: Exception) {}
    }

    private fun releaseLocksLocked() {
        try {
            if (wakeLock?.isHeld == true) wakeLock?.release()
        } catch (_: Exception) {}
        try {
            if (wifiLock?.isHeld == true) wifiLock?.release()
        } catch (_: Exception) {}
    }

    private fun generateToken(): String {
        val chars = "abcdefghijklmnopqrstuvwxyz0123456789"
        val sb = StringBuilder(24)
        repeat(24) { sb.append(chars[random.nextInt(chars.length)]) }
        return sb.toString()
    }

    /**
     * Menentukan IP LAN lokal HP pada antarmuka jaringan yang dapat menjangkau [targetHost]
     * (mendukung Wi-Fi, Hotspot, maupun Tailscale VPN tanpa mengirim paket apa pun).
     */
    fun findLocalLanIp(targetHost: String, targetPort: Int = RarRelayClient.DEFAULT_HTTP_PORT): String? {
        try {
            DatagramSocket().use { ds ->
                ds.connect(InetAddress.getByName(targetHost), targetPort)
                val localAddr = ds.localAddress
                if (localAddr is Inet4Address && !localAddr.isLoopbackAddress) {
                    val hostAddr = localAddr.hostAddress
                    if (!hostAddr.isNullOrBlank() && hostAddr != "0.0.0.0") {
                        return hostAddr
                    }
                }
            }
        } catch (_: Exception) {}

        return try {
            val ifaces = NetworkInterface.getNetworkInterfaces()
            while (ifaces != null && ifaces.hasMoreElements()) {
                val nif = ifaces.nextElement()
                if (!nif.isUp || nif.isLoopback) continue
                val addrs = nif.inetAddresses
                while (addrs.hasMoreElements()) {
                    val a = addrs.nextElement()
                    if (a is Inet4Address && !a.isLoopbackAddress && (a.isSiteLocalAddress || a.isLinkLocalAddress)) {
                        return a.hostAddress
                    }
                }
            }
            null
        } catch (_: Exception) {
            null
        }
    }

    private fun ensureServerStartedLocked(context: Context): Int {
        appContext = context.applicationContext
        lastActivityMs = System.currentTimeMillis()
        acquireLocksLocked(context)
        if (activeToken.isBlank()) {
            activeToken = generateToken()
        }
        val existing = serverSocket
        return if (existing != null && !existing.isClosed && boundPort > 0) {
            boundPort
        } else {
            val sock = ServerSocket()
            sock.reuseAddress = true
            sock.bind(InetSocketAddress("0.0.0.0", 0))
            serverSocket = sock
            boundPort = sock.localPort
            workerPool.execute { acceptLoop(sock) }
            workerPool.execute { idleWatchdogLoop(sock) }
            boundPort
        }
    }

    private fun idleWatchdogLoop(sock: ServerSocket) {
        val maxIdleMs = 4L * 60L * 60L * 1000L
        while (!sock.isClosed) {
            try {
                Thread.sleep(60_000L)
            } catch (_: InterruptedException) {
                break
            }
            if (sock.isClosed) break
            if (System.currentTimeMillis() - lastActivityMs > maxIdleMs) {
                stop()
                break
            }
        }
    }

    /**
     * Menyiapkan URL HTTP LAN sementara agar PC pada [targetRelayHost] bisa memutar [mediaUri].
     */
    fun exposeMediaForLan(
        context: Context,
        mediaUri: String,
        fileName: String,
        targetRelayHost: String,
        targetRelayPort: Int = RarRelayClient.DEFAULT_HTTP_PORT,
    ): String? {
        return exposePlaylistForLan(
            context = context,
            indexedItems = listOf(0 to (mediaUri to fileName)),
            targetRelayHost = targetRelayHost,
            targetRelayPort = targetRelayPort,
        )[0]
    }

    /**
     * Mengekspos banyak file/stream lokal sekaligus (untuk playlist episode Cast) dalam satu server LAN.
     * @param indexedItems daftar `(playlistIndex, (mediaUri, fileName))`
     * @return map `playlistIndex -> http://<lanIp>:<port>/lan/<token>/<playlistIndex>/<safeName>`
     */
    fun exposePlaylistForLan(
        context: Context,
        indexedItems: List<Pair<Int, Pair<String, String>>>,
        targetRelayHost: String,
        targetRelayPort: Int = RarRelayClient.DEFAULT_HTTP_PORT,
    ): Map<Int, String> {
        if (indexedItems.isEmpty()) return emptyMap()
        val lanIp = findLocalLanIp(targetRelayHost, targetRelayPort) ?: return emptyMap()
        val (port, token) = synchronized(lock) {
            val p = ensureServerStartedLocked(context)
            exposedItems.clear()
            for ((idx, pair) in indexedItems) {
                val (uri, name) = pair
                exposedItems[idx] = ExposedLanItem(
                    mediaUri = uri,
                    mimeType = DownloadFormatUtils.resolveMimeType(name, isVideo = true),
                )
            }
            p to activeToken
        }
        val urls = LinkedHashMap<Int, String>(indexedItems.size)
        for ((idx, pair) in indexedItems) {
            val safeName = Uri.encode(pair.second.ifBlank { "video.mp4" })
            urls[idx] = "http://$lanIp:$port/lan/$token/$idx/$safeName"
        }
        return urls
    }

    fun stop() {
        synchronized(lock) {
            activeToken = ""
            exposedItems.clear()
            try {
                serverSocket?.close()
            } catch (_: Exception) {}
            serverSocket = null
            boundPort = 0
            releaseLocksLocked()
        }
    }

    private fun acceptLoop(sock: ServerSocket) {
        while (!sock.isClosed) {
            try {
                val client = sock.accept()
                workerPool.execute { handleClient(client) }
            } catch (_: Exception) {
                if (sock.isClosed) break
            }
        }
    }

    private fun handleClient(socket: Socket) {
        lastActivityMs = System.currentTimeMillis()
        try {
            socket.tcpNoDelay = true
            socket.keepAlive = true
            socket.soTimeout = 15_000
            val input = BufferedInputStream(socket.getInputStream())
            val output = socket.getOutputStream()

            val requestLine = readAsciiLine(input) ?: return
            val parts = requestLine.split(" ")
            if (parts.size < 2) {
                writeSimpleResponse(output, 400, "Bad Request")
                return
            }
            val method = parts[0].uppercase()
            val rawPath = parts[1].substringBefore('?')

            var rangeHeader: String? = null
            while (true) {
                val line = readAsciiLine(input) ?: break
                if (line.isEmpty()) break
                val colon = line.indexOf(':')
                if (colon > 0 && line.substring(0, colon).trim().equals("Range", ignoreCase = true)) {
                    rangeHeader = line.substring(colon + 1).trim()
                }
            }
            // Setelah header HTTP selesai dibaca, matikan read timeout agar pause/cache penuh di mpv tidak memutus koneksi
            socket.soTimeout = 0

            if (method != "GET" && method != "HEAD") {
                writeSimpleResponse(output, 405, "Method Not Allowed")
                return
            }

            val tokenNow = activeToken
            val prefix = "/lan/$tokenNow/"
            if (tokenNow.isBlank() || !rawPath.startsWith(prefix)) {
                writeSimpleResponse(output, 403, "Forbidden")
                return
            }

            val tail = rawPath.removePrefix(prefix)
            val idxSegment = tail.substringBefore('/')
            val itemIndex = idxSegment.toIntOrNull() ?: 0
            val exposed = exposedItems[itemIndex] ?: exposedItems[0]
            val ctx = appContext
            if (exposed == null || exposed.mediaUri.isBlank() || ctx == null) {
                writeSimpleResponse(output, 404, "Not Found")
                return
            }
            val mediaUriStr = exposed.mediaUri
            val mimeType = exposed.mimeType

            if (mediaUriStr.startsWith("http://127.0.0.1:", ignoreCase = true) ||
                mediaUriStr.startsWith("http://localhost:", ignoreCase = true)
            ) {
                proxyLoopbackHttp(mediaUriStr, method, rangeHeader, output)
                return
            }

            serveLocalMediaUri(ctx, mediaUriStr, mimeType, method == "HEAD", rangeHeader, output)
        } catch (_: Exception) {
        } finally {
            try {
                socket.close()
            } catch (_: Exception) {}
        }
    }

    private fun serveLocalMediaUri(
        context: Context,
        mediaUriStr: String,
        mimeType: String,
        isHead: Boolean,
        rangeHeader: String?,
        output: OutputStream,
    ) {
        val uri = Uri.parse(mediaUriStr)
        if (uri.scheme.equals("file", ignoreCase = true)) {
            val file = File(uri.path.orEmpty())
            if (!file.exists() || !file.isFile) {
                writeSimpleResponse(output, 404, "Not Found")
                return
            }
            val totalSize = file.length()
            val range = parseByteRange(rangeHeader, totalSize)
            val start = range?.first ?: 0L
            val end = range?.second ?: (totalSize - 1L).coerceAtLeast(0L)
            val contentLen = if (totalSize > 0L) (end - start + 1L) else 0L
            writeMediaHeaders(output, range != null, mimeType, start, end, totalSize, contentLen)
            if (isHead || contentLen <= 0L) return

            RandomAccessFile(file, "r").use { raf ->
                raf.seek(start)
                val buf = ByteArray(65536)
                var rem = contentLen
                while (rem > 0L) {
                    val toRead = minOf(buf.size.toLong(), rem).toInt()
                    val n = raf.read(buf, 0, toRead)
                    if (n <= 0) break
                    output.write(buf, 0, n)
                    rem -= n
                }
                output.flush()
            }
            return
        }

        // content:// URI (MediaStore / SAF)
        val afd = try {
            context.contentResolver.openAssetFileDescriptor(uri, "r")
        } catch (_: Exception) {
            null
        }
        if (afd != null) {
            afd.use { fd ->
                val declaredLen = fd.length
                val totalSize = if (declaredLen > 0L) declaredLen else fd.parcelFileDescriptor.statSize
                if (totalSize > 0L) {
                    val range = parseByteRange(rangeHeader, totalSize)
                    val start = range?.first ?: 0L
                    val end = range?.second ?: (totalSize - 1L)
                    val contentLen = end - start + 1L
                    writeMediaHeaders(output, range != null, mimeType, start, end, totalSize, contentLen)
                    if (isHead) return
                    FileInputStream(fd.fileDescriptor).use { fis ->
                        if (start > 0L) {
                            try {
                                fis.channel.position(start)
                            } catch (_: Exception) {
                                skipExact(fis, start)
                            }
                        }
                        copyExact(fis, output, contentLen)
                    }
                    return
                }
            }
        }

        // Fallback streaming tanpa ukuran pasti
        val stream = try {
            context.contentResolver.openInputStream(uri)
        } catch (_: Exception) {
            null
        } ?: run {
            writeSimpleResponse(output, 404, "Not Found")
            return
        }
        stream.use { input ->
            val headers = buildString {
                append("HTTP/1.1 200 OK\r\n")
                append("Content-Type: $mimeType\r\n")
                append("Connection: close\r\n\r\n")
            }
            output.write(headers.toByteArray(StandardCharsets.US_ASCII))
            output.flush()
            if (isHead) return
            val buf = ByteArray(65536)
            while (true) {
                val n = input.read(buf)
                if (n <= 0) break
                output.write(buf, 0, n)
            }
            output.flush()
        }
    }

    private fun proxyLoopbackHttp(
        loopbackUrl: String,
        method: String,
        rangeHeader: String?,
        output: OutputStream,
    ) {
        val url = URL(loopbackUrl)
        val port = if (url.port > 0) url.port else 80
        val path = buildString {
            append(url.path.ifBlank { "/" })
            if (!url.query.isNullOrBlank()) append("?").append(url.query)
        }
        Socket("127.0.0.1", port).use { upstream ->
            upstream.tcpNoDelay = true
            upstream.keepAlive = true
            upstream.soTimeout = 180_000
            val req = buildString {
                append("$method $path HTTP/1.1\r\n")
                append("Host: 127.0.0.1:$port\r\n")
                if (!rangeHeader.isNullOrBlank()) {
                    append("Range: $rangeHeader\r\n")
                }
                append("Connection: close\r\n\r\n")
            }
            upstream.getOutputStream().write(req.toByteArray(StandardCharsets.US_ASCII))
            upstream.getOutputStream().flush()
            val upIn = upstream.getInputStream()
            val buf = ByteArray(65536)
            var sinceFlush = 0
            while (true) {
                val n = upIn.read(buf)
                if (n <= 0) break
                output.write(buf, 0, n)
                sinceFlush += n
                if (sinceFlush >= 262144) {
                    output.flush()
                    sinceFlush = 0
                }
            }
            output.flush()
        }
    }

    private fun writeMediaHeaders(
        output: OutputStream,
        isPartial: Boolean,
        mimeType: String,
        start: Long,
        end: Long,
        totalSize: Long,
        contentLen: Long,
    ) {
        val sb = StringBuilder()
        sb.append(if (isPartial) "HTTP/1.1 206 Partial Content\r\n" else "HTTP/1.1 200 OK\r\n")
        sb.append("Content-Type: $mimeType\r\n")
        sb.append("Accept-Ranges: bytes\r\n")
        sb.append("Content-Length: $contentLen\r\n")
        if (isPartial) {
            sb.append("Content-Range: bytes $start-$end/$totalSize\r\n")
        }
        sb.append("Connection: close\r\n\r\n")
        output.write(sb.toString().toByteArray(StandardCharsets.US_ASCII))
        output.flush()
    }

    private fun skipExact(input: InputStream, bytesToSkip: Long) {
        var remaining = bytesToSkip
        val scratch = ByteArray(16384)
        while (remaining > 0L) {
            val skipped = input.skip(remaining)
            if (skipped > 0L) {
                remaining -= skipped
            } else {
                val n = input.read(scratch, 0, minOf(scratch.size.toLong(), remaining).toInt())
                if (n <= 0) break
                remaining -= n
            }
        }
    }

    private fun copyExact(input: InputStream, output: OutputStream, totalBytes: Long) {
        val buf = ByteArray(65536)
        var rem = totalBytes
        while (rem > 0L) {
            val toRead = minOf(buf.size.toLong(), rem).toInt()
            val n = input.read(buf, 0, toRead)
            if (n <= 0) break
            output.write(buf, 0, n)
            rem -= n
        }
        output.flush()
    }

    internal fun parseByteRange(rangeHeader: String?, totalSize: Long): Pair<Long, Long>? {
        if (rangeHeader.isNullOrBlank() || totalSize <= 0L) return null
        val lower = rangeHeader.trim()
        if (!lower.startsWith("bytes=", ignoreCase = true)) return null
        val spec = lower.substring(6).substringBefore(',').trim()
        val dash = spec.indexOf('-')
        if (dash < 0) return null
        val startStr = spec.substring(0, dash).trim()
        val endStr = spec.substring(dash + 1).trim()
        return try {
            if (startStr.isEmpty()) {
                val suffix = endStr.toLong().coerceAtLeast(1L)
                val start = (totalSize - suffix).coerceAtLeast(0L)
                start to (totalSize - 1L)
            } else {
                val start = startStr.toLong()
                val end = if (endStr.isEmpty()) totalSize - 1L else endStr.toLong().coerceAtMost(totalSize - 1L)
                if (start < 0L || start >= totalSize || end < start) null else start to end
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun readAsciiLine(input: InputStream): String? {
        val sb = StringBuilder()
        while (true) {
            val b = input.read()
            if (b == -1) return if (sb.isEmpty()) null else sb.toString()
            if (b == '\n'.code) break
            if (b != '\r'.code) sb.append(b.toChar())
            if (sb.length > 8192) break
        }
        return sb.toString()
    }

    private fun writeSimpleResponse(output: OutputStream, code: Int, reason: String) {
        val msg = "HTTP/1.1 $code $reason\r\nContent-Length: 0\r\nConnection: close\r\n\r\n"
        output.write(msg.toByteArray(StandardCharsets.US_ASCII))
        output.flush()
    }
}
