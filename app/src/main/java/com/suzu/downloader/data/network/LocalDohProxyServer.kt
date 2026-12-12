package com.suzu.downloader.data.network

import com.suzu.downloader.data.model.AppProxyType
import com.suzu.downloader.data.model.NetworkConfig
import okhttp3.Credentials
import okhttp3.Dns
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.ServerSocket
import java.net.Socket
import java.net.URI
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

/**
 * Proxy HTTP/CONNECT lokal ringan pada 127.0.0.1 untuk WebView.
 *
 * Memungkinkan Chromium WebView melakukan TLS handshake BoringSSL asli secara end-to-end
 * sambil tetap menggunakan resolusi DNS-over-HTTPS (DoH) dan/atau upstream Proxy (HTTP/SOCKS5)
 * dari NetworkConfig tanpa memecah TLS fingerprint antara request GET dan POST.
 *
 * Catatan: Pembacaan header HTTP dari client socket dilakukan byte-by-byte (tanpa BufferedReader)
 * agar byte awal TLS ClientHello setelah \r\n\r\n tidak ikut tersedot ke dalam buffer.
 */
class LocalDohProxyServer(
    private val config: NetworkConfig,
    private val dohDns: Dns? = NetworkClientProvider.createDohDns(config),
) {
    private val running = AtomicBoolean(false)
    private var serverSocket: ServerSocket? = null
    private var acceptExecutor: ExecutorService? = null
    private var workerExecutor: ExecutorService? = null
    private val activeSockets = ConcurrentHashMap.newKeySet<Socket>()
    private val inFlightDns = ConcurrentHashMap<String, CompletableFuture<List<InetAddress>>>()

    @Volatile
    var port: Int = -1
        private set

    fun start(): Int {
        if (running.get() && port > 0) return port
        val server = ServerSocket(0, 128, InetAddress.getByName("127.0.0.1"))
        serverSocket = server
        port = server.localPort
        running.set(true)

        acceptExecutor = Executors.newSingleThreadExecutor { r ->
            Thread(r, "LocalDohProxyAccept").apply { isDaemon = true }
        }
        workerExecutor = Executors.newCachedThreadPool { r ->
            Thread(r, "LocalDohProxyWorker").apply { isDaemon = true }
        }

        acceptExecutor?.execute {
            while (running.get() && !server.isClosed) {
                try {
                    val client = server.accept()
                    try { client.tcpNoDelay = true } catch (_: Exception) {}
                    activeSockets.add(client)
                    workerExecutor?.execute { handleClient(client) }
                } catch (_: IOException) {
                    if (!running.get()) break
                }
            }
        }
        return port
    }

    fun stop() {
        running.set(false)
        try {
            serverSocket?.close()
        } catch (_: Exception) {}
        serverSocket = null
        port = -1

        inFlightDns.values.forEach { fut ->
            try { fut.complete(emptyList()) } catch (_: Exception) {}
        }
        inFlightDns.clear()

        activeSockets.forEach { sock ->
            try {
                sock.close()
            } catch (_: Exception) {}
        }
        activeSockets.clear()

        try {
            acceptExecutor?.shutdownNow()
        } catch (_: Exception) {}
        try {
            workerExecutor?.shutdownNow()
        } catch (_: Exception) {}
        acceptExecutor = null
        workerExecutor = null
    }

    private fun handleClient(client: Socket) {
        var remote: Socket? = null
        try {
            client.soTimeout = 30_000
            val clientIn = java.io.BufferedInputStream(client.getInputStream(), 2048)
            val clientOut = client.getOutputStream()

            // Baca header HTTP dari BufferedInputStream yang sama agar sisa byte TLS ClientHello diteruskan ke pipe
            val headerBytes = readHttpHeaderBytes(clientIn) ?: return
            val headerText = String(headerBytes, Charsets.ISO_8859_1)
            val lines = headerText.split("\r\n")
            val requestLine = lines.firstOrNull()?.trim().orEmpty()
            val parts = requestLine.split(" ")
            if (parts.size < 3) return

            val method = parts[0].uppercase()
            val target = parts[1]
            val version = parts[2]

            if (method == "CONNECT") {
                val (host, targetPort) = parseHostPort(target, 443)
                if (host.isBlank()) {
                    sendErrorResponse(clientOut, 400, "Bad Request")
                    return
                }

                remote = openUpstreamSocket(host, targetPort)
                if (remote == null) {
                    sendErrorResponse(clientOut, 502, "Bad Gateway")
                    return
                }
                activeSockets.add(remote)

                clientOut.write("HTTP/1.1 200 Connection Established\r\n\r\n".toByteArray(Charsets.US_ASCII))
                clientOut.flush()

                client.soTimeout = IDLE_SOCKET_TIMEOUT_MS
                remote.soTimeout = IDLE_SOCKET_TIMEOUT_MS
                pipeBidirectional(client, clientIn, remote)
            } else {
                // Request HTTP cleartext biasa (GET http://host/path HTTP/1.1, POST, dll.)
                val parsed = parseHttpTarget(target, lines) ?: run {
                    sendErrorResponse(clientOut, 400, "Bad Request")
                    return
                }

                val (host, targetPort, originForm) = parsed
                val useUpstreamHttpProxy = config.proxyType == AppProxyType.HTTP && config.proxyHost.isNotBlank()

                if (useUpstreamHttpProxy) {
                    remote = Socket().apply {
                        tcpNoDelay = true
                        connect(InetSocketAddress(config.proxyHost, config.proxyPort), 15_000)
                    }
                    activeSockets.add(remote)
                    val remoteOut = remote.getOutputStream()
                    val rebuilt = buildString {
                        append(requestLine).append("\r\n")
                        for (i in 1 until lines.size) {
                            val line = lines[i]
                            if (line.isNotEmpty() &&
                                !line.startsWith("Proxy-Connection:", ignoreCase = true) &&
                                !line.startsWith("Connection:", ignoreCase = true)
                            ) {
                                append(line).append("\r\n")
                            }
                        }
                        if (config.proxyAuthEnabled && config.proxyUsername.isNotBlank()) {
                            val cred = Credentials.basic(config.proxyUsername, config.proxyPassword)
                            append("Proxy-Authorization: ").append(cred).append("\r\n")
                        }
                        append("Proxy-Connection: close\r\n")
                        append("Connection: close\r\n")
                        append("\r\n")
                    }
                    remoteOut.write(rebuilt.toByteArray(Charsets.ISO_8859_1))
                    remoteOut.flush()
                } else {
                    remote = openUpstreamSocket(host, targetPort)
                    if (remote == null) {
                        sendErrorResponse(clientOut, 502, "Bad Gateway")
                        return
                    }
                    activeSockets.add(remote)
                    val remoteOut = remote.getOutputStream()
                    val rebuilt = buildString {
                        append("$method $originForm $version\r\n")
                        for (i in 1 until lines.size) {
                            val line = lines[i]
                            if (line.isNotEmpty() &&
                                !line.startsWith("Proxy-Connection:", ignoreCase = true) &&
                                !line.startsWith("Proxy-Authorization:", ignoreCase = true) &&
                                !line.startsWith("Connection:", ignoreCase = true)
                            ) {
                                append(line).append("\r\n")
                            }
                        }
                        // Paksa Connection: close agar Chromium tidak memakai ulang socket cleartext ini untuk host lain
                        append("Connection: close\r\n")
                        append("\r\n")
                    }
                    remoteOut.write(rebuilt.toByteArray(Charsets.ISO_8859_1))
                    remoteOut.flush()
                }

                client.soTimeout = IDLE_SOCKET_TIMEOUT_MS
                remote.soTimeout = IDLE_SOCKET_TIMEOUT_MS
                pipeBidirectional(client, clientIn, remote)
            }
        } catch (_: Exception) {
            // Abaikan koneksi yang ditutup oleh browser/server
        } finally {
            activeSockets.remove(client)
            try { client.close() } catch (_: Exception) {}
            if (remote != null) {
                activeSockets.remove(remote)
                try { remote.close() } catch (_: Exception) {}
            }
        }
    }

    private fun openUpstreamSocket(host: String, targetPort: Int): Socket? {
        val hasUpstreamProxy = config.proxyType != AppProxyType.NONE && config.proxyHost.isNotBlank()
        if (hasUpstreamProxy) {
            return try {
                if (config.proxyType == AppProxyType.SOCKS5) {
                    val proxyAddr = resolveHost(config.proxyHost, allowSystemFallback = true).firstOrNull()
                        ?.let { InetSocketAddress(it, config.proxyPort) }
                        ?: InetSocketAddress(config.proxyHost, config.proxyPort)
                    val proxy = Proxy(Proxy.Type.SOCKS, proxyAddr)
                    Socket(proxy).apply {
                        tcpNoDelay = true
                        connect(InetSocketAddress.createUnresolved(host, targetPort), 15_000)
                    }
                } else {
                    val proxySock = Socket().apply {
                        tcpNoDelay = true
                        connect(InetSocketAddress(config.proxyHost, config.proxyPort), 15_000)
                        soTimeout = 15_000
                    }
                    val pOut = proxySock.getOutputStream()
                    val pIn = proxySock.getInputStream()
                    val connectReq = buildString {
                        append("CONNECT $host:$targetPort HTTP/1.1\r\n")
                        append("Host: $host:$targetPort\r\n")
                        if (config.proxyAuthEnabled && config.proxyUsername.isNotBlank()) {
                            append("Proxy-Authorization: ${Credentials.basic(config.proxyUsername, config.proxyPassword)}\r\n")
                        }
                        append("\r\n")
                    }
                    pOut.write(connectReq.toByteArray(Charsets.US_ASCII))
                    pOut.flush()
                    val respBytes = readHttpHeaderBytes(pIn)
                    val statusLine = respBytes?.let { String(it, Charsets.ISO_8859_1).substringBefore("\r\n") }.orEmpty()
                    if (!statusLine.contains(" 200 ")) {
                        proxySock.close()
                        null
                    } else {
                        proxySock
                    }
                }
            } catch (_: Exception) {
                null
            }
        }

        val addresses = resolveHost(host)
        if (addresses.isEmpty()) return null
        if (addresses.size == 1) {
            return connectSingleAddress(addresses[0], targetPort)
        }
        return connectHappyEyeballs(addresses.take(3), targetPort)
    }

    private fun connectSingleAddress(addr: InetAddress, targetPort: Int): Socket? {
        val sock = Socket()
        return try {
            sock.tcpNoDelay = true
            sock.connect(InetSocketAddress(addr, targetPort), CONNECT_TIMEOUT_MS)
            sock
        } catch (_: Exception) {
            try { sock.close() } catch (_: Exception) {}
            null
        }
    }

    /**
     * Koneksi paralel bertahap (Happy Eyeballs) untuk menghindari jeda 5-6 detik saat IP pertama mati/lambat.
     */
    private fun connectHappyEyeballs(addresses: List<InetAddress>, targetPort: Int): Socket? {
        val executor = workerExecutor ?: return addresses.firstNotNullOfOrNull { connectSingleAddress(it, targetPort) }
        val winner = AtomicReference<Socket?>(null)
        val abandoned = AtomicBoolean(false)
        val connectedLatch = CountDownLatch(1)
        val stepLock = Object()
        var failedCount = 0
        val pendingSockets = ConcurrentHashMap.newKeySet<Socket>()
        val remaining = java.util.concurrent.atomic.AtomicInteger(addresses.size)

        fun notifyStepFailure() {
            synchronized(stepLock) {
                failedCount++
                stepLock.notifyAll()
            }
        }

        fun launchAttempt(addr: InetAddress) {
            executor.execute {
                if (abandoned.get() || winner.get() != null || !running.get()) {
                    if (remaining.decrementAndGet() == 0) connectedLatch.countDown()
                    return@execute
                }
                val sock = Socket()
                pendingSockets.add(sock)
                try {
                    sock.tcpNoDelay = true
                    sock.connect(InetSocketAddress(addr, targetPort), CONNECT_TIMEOUT_MS)
                    if (!abandoned.get() && winner.compareAndSet(null, sock)) {
                        pendingSockets.remove(sock)
                        connectedLatch.countDown()
                        synchronized(stepLock) { stepLock.notifyAll() }
                    } else {
                        pendingSockets.remove(sock)
                        try { sock.close() } catch (_: Exception) {}
                        notifyStepFailure()
                    }
                } catch (_: Exception) {
                    pendingSockets.remove(sock)
                    try { sock.close() } catch (_: Exception) {}
                    notifyStepFailure()
                } finally {
                    if (remaining.decrementAndGet() == 0) {
                        connectedLatch.countDown()
                    }
                }
            }
        }

        // Mulai IP pertama langsung, lalu IP berikutnya segera bila gagal cepat atau setelah 250ms
        launchAttempt(addresses[0])
        for (i in 1 until addresses.size) {
            synchronized(stepLock) {
                if (winner.get() == null && failedCount < i && running.get()) {
                    try {
                        stepLock.wait(HAPPY_EYEBALLS_STAGGER_MS)
                    } catch (_: InterruptedException) {}
                }
            }
            if (winner.get() != null || !running.get()) break
            launchAttempt(addresses[i])
        }

        if (winner.get() == null) {
            connectedLatch.await(CONNECT_TIMEOUT_MS.toLong(), TimeUnit.MILLISECONDS)
        }

        abandoned.set(true)
        val chosen = winner.get()
        pendingSockets.forEach { loser ->
            if (loser !== chosen) {
                try { loser.close() } catch (_: Exception) {}
            }
        }
        pendingSockets.clear()
        return chosen
    }

    private fun resolveHost(host: String, allowSystemFallback: Boolean = dohDns == null): List<InetAddress> {
        if (host.equals("localhost", ignoreCase = true) || host == "127.0.0.1") {
            return listOf(InetAddress.getByName("127.0.0.1"))
        }
        if (isIpAddressLiteral(host)) {
            return try {
                listOf(InetAddress.getByName(host))
            } catch (_: Exception) {
                emptyList()
            }
        }

        val cacheKey = "${config.dohMode.name}|${config.customDohUrl}|${host.lowercase()}"
        val now = System.currentTimeMillis()
        val cached = dnsCache[cacheKey]
        if (cached != null && now - cached.timestampMs < DNS_CACHE_TTL_MS) {
            return cached.addresses
        }

        // Singleflight coalescing: cegah puluhan query DoH duplikat ke host yang sama pada halaman baru
        val existingFuture = inFlightDns[cacheKey]
        if (existingFuture != null) {
            return try {
                existingFuture.get(6, TimeUnit.SECONDS)
            } catch (_: Exception) {
                emptyList()
            }
        }

        val newFuture = CompletableFuture<List<InetAddress>>()
        val raced = inFlightDns.putIfAbsent(cacheKey, newFuture)
        if (raced != null) {
            return try {
                raced.get(6, TimeUnit.SECONDS)
            } catch (_: Exception) {
                emptyList()
            }
        }

        return try {
            val dnsResolved = try {
                dohDns?.lookup(host)
            } catch (_: Exception) {
                null
            }
            val result = if (!dnsResolved.isNullOrEmpty()) {
                cacheDnsEntry(cacheKey, dnsResolved, System.currentTimeMillis())
                dnsResolved
            } else if (allowSystemFallback) {
                try {
                    val systemAddrs = InetAddress.getAllByName(host).toList()
                    if (systemAddrs.isNotEmpty()) {
                        cacheDnsEntry(cacheKey, systemAddrs, System.currentTimeMillis())
                    }
                    systemAddrs
                } catch (_: Exception) {
                    emptyList()
                }
            } else {
                emptyList()
            }
            newFuture.complete(result)
            result
        } finally {
            inFlightDns.remove(cacheKey, newFuture)
            if (!newFuture.isDone) {
                newFuture.complete(emptyList())
            }
        }
    }

    private fun pipeBidirectional(client: Socket, clientIn: InputStream, remote: Socket) {
        val c2rDone = CountDownLatch(1)
        val executor = workerExecutor
        val c2rTask = Runnable {
            val cleanEof = copyStream(clientIn, remote.getOutputStream())
            try { remote.shutdownOutput() } catch (_: Exception) {}
            if (!cleanEof) {
                // Koneksi client terputus/timeout: segera tutup remote agar r2c tidak menggantung
                try { remote.close() } catch (_: Exception) {}
            } else {
                // Perpendek timeout arah balik saat client sudah menutup sisi upload (half-closed)
                try { remote.soTimeout = HALF_CLOSED_TIMEOUT_MS } catch (_: Exception) {}
            }
            c2rDone.countDown()
        }

        if (executor != null && !executor.isShutdown) {
            executor.execute(c2rTask)
        } else {
            Thread(c2rTask, "LocalDohProxyPipe").apply { isDaemon = true }.start()
        }

        val remoteCleanEof = copyStream(remote.getInputStream(), client.getOutputStream())
        try { client.shutdownOutput() } catch (_: Exception) {}
        if (!remoteCleanEof) {
            try { client.close() } catch (_: Exception) {}
        } else {
            try { client.soTimeout = HALF_CLOSED_TIMEOUT_MS } catch (_: Exception) {}
        }
        try {
            c2rDone.await(500, TimeUnit.MILLISECONDS)
        } catch (_: Exception) {}
    }

    private fun copyStream(input: InputStream, output: OutputStream): Boolean {
        val buffer = ByteArray(RELAY_BUFFER_BYTES)
        return try {
            while (running.get()) {
                val read = input.read(buffer)
                if (read == -1) return true
                output.write(buffer, 0, read)
            }
            false
        } catch (_: Exception) {
            false
        }
    }

    private fun sendErrorResponse(out: OutputStream, code: Int, message: String) {
            try {
                val body = """
                    <!doctype html><html><head><meta name="viewport" content="width=device-width,initial-scale=1">
                    <style>body{font-family:sans-serif;padding:24px;color:#222;background:#fafafa}
                    button{padding:10px 18px;border:none;border-radius:8px;background:#1a73e8;color:#fff;font-size:14px}</style>
                    </head><body><h3>Koneksi Proxy Gagal ($code $message)</h3>
                    <p>Domain tidak dapat di-resolve atau server tujuan menolak koneksi.</p>
                    <button onclick="location.reload()">Muat Ulang</button></body></html>
                """.trimIndent().toByteArray(Charsets.UTF_8)
                val header = "HTTP/1.1 $code $message\r\n" +
                    "Content-Type: text/html; charset=utf-8\r\n" +
                    "Content-Length: ${body.size}\r\n" +
                    "Connection: close\r\n\r\n"
                out.write(header.toByteArray(Charsets.US_ASCII))
                out.write(body)
                out.flush()
            } catch (_: Exception) {}
        }

    companion object {
        private const val MAX_HEADER_BYTES = 32 * 1024
        private const val RELAY_BUFFER_BYTES = 64 * 1024
        private const val CONNECT_TIMEOUT_MS = 5_000
        private const val HAPPY_EYEBALLS_STAGGER_MS = 250L
        private const val IDLE_SOCKET_TIMEOUT_MS = 90_000
        private const val HALF_CLOSED_TIMEOUT_MS = 5_000
        private const val DNS_CACHE_TTL_MS = 5 * 60_000L
        private const val DNS_CACHE_MAX_ENTRIES = 1024

        private data class CachedDnsEntry(
            val addresses: List<InetAddress>,
            val timestampMs: Long,
        )

        private val dnsCache = ConcurrentHashMap<String, CachedDnsEntry>()

        private fun cacheDnsEntry(key: String, addresses: List<InetAddress>, nowMs: Long) {
            if (dnsCache.size >= DNS_CACHE_MAX_ENTRIES) {
                val expiredKeys = dnsCache.entries
                    .filter { nowMs - it.value.timestampMs >= DNS_CACHE_TTL_MS }
                    .map { it.key }
                expiredKeys.forEach { dnsCache.remove(it) }
                if (dnsCache.size >= DNS_CACHE_MAX_ENTRIES) {
                    dnsCache.entries
                        .sortedBy { it.value.timestampMs }
                        .take(DNS_CACHE_MAX_ENTRIES / 4)
                        .forEach { dnsCache.remove(it.key) }
                }
            }
            dnsCache[key] = CachedDnsEntry(addresses, nowMs)
        }

        private fun isIpAddressLiteral(host: String): Boolean {
            if (host.contains(':')) return true // IPv6 literal
            val parts = host.split('.')
            if (parts.size != 4) return false
            return parts.all { part ->
                val n = part.toIntOrNull()
                n != null && n in 0..255
            }
        }

        /**
         * Membaca header HTTP mentah byte-by-byte sampai urutan `\r\n\r\n` ditemukan
         * tanpa membaca byte berlebih dari payload berikutnya (misal TLS ClientHello).
         */
        internal fun readHttpHeaderBytes(input: InputStream): ByteArray? {
            val out = ByteArrayOutputStream(512)
            var state = 0 // 0: normal, 1: \r, 2: \r\n, 3: \r\n\r
            while (out.size() < MAX_HEADER_BYTES) {
                val b = input.read()
                if (b == -1) return null
                out.write(b)
                when (b) {
                    '\r'.code -> state = if (state == 2) 3 else 1
                    '\n'.code -> {
                        if (state == 3) {
                            return out.toByteArray()
                        } else if (state == 1) {
                            state = 2
                        } else {
                            state = 0
                        }
                    }
                    else -> state = 0
                }
            }
            return null
        }

        internal fun parseHostPort(authority: String, defaultPort: Int): Pair<String, Int> {
            val trimmed = authority.trim()
            if (trimmed.startsWith("[")) {
                val endBracket = trimmed.indexOf(']')
                if (endBracket > 0) {
                    val host = trimmed.substring(1, endBracket)
                    val portStr = trimmed.substring(endBracket + 1).removePrefix(":")
                    return host to (portStr.toIntOrNull() ?: defaultPort)
                }
            }
            val colonIdx = trimmed.lastIndexOf(':')
            return if (colonIdx > 0) {
                val host = trimmed.substring(0, colonIdx)
                val port = trimmed.substring(colonIdx + 1).toIntOrNull() ?: defaultPort
                host to port
            } else {
                trimmed to defaultPort
            }
        }

        internal fun parseHttpTarget(target: String, headerLines: List<String>): Triple<String, Int, String>? {
            return try {
                if (target.startsWith("http://", ignoreCase = true) || target.startsWith("https://", ignoreCase = true)) {
                    val uri = URI(target)
                    val host = uri.host ?: return null
                    val port = if (uri.port > 0) uri.port else if (uri.scheme.equals("https", true)) 443 else 80
                    val path = uri.rawPath?.ifEmpty { "/" } ?: "/"
                    val query = uri.rawQuery?.let { "?$it" } ?: ""
                    Triple(host, port, "$path$query")
                } else {
                    val hostHeader = headerLines.firstOrNull { it.startsWith("Host:", ignoreCase = true) }
                        ?.substringAfter(":")?.trim().orEmpty()
                    if (hostHeader.isBlank()) return null
                    val (host, port) = parseHostPort(hostHeader, 80)
                    Triple(host, port, target.ifBlank { "/" })
                }
            } catch (_: Exception) {
                null
            }
        }
    }
}
