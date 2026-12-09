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
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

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

    @Volatile
    var port: Int = -1
        private set

    fun start(): Int {
        if (running.get() && port > 0) return port
        val server = ServerSocket(0, 64, InetAddress.getByName("127.0.0.1"))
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
            val clientIn = client.getInputStream()
            val clientOut = client.getOutputStream()

            // Baca header HTTP byte-by-byte tanpa BufferedReader agar byte TLS ClientHello tidak ikut terbaca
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

                client.soTimeout = 0
                remote.soTimeout = 0
                pipeBidirectional(client, remote)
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
                        connect(InetSocketAddress(config.proxyHost, config.proxyPort), 15_000)
                    }
                    activeSockets.add(remote)
                    val remoteOut = remote.getOutputStream()
                    val rebuilt = buildString {
                        append(requestLine).append("\r\n")
                        for (i in 1 until lines.size) {
                            val line = lines[i]
                            if (line.isNotEmpty() && !line.startsWith("Proxy-Connection:", ignoreCase = true)) {
                                append(line).append("\r\n")
                            }
                        }
                        if (config.proxyAuthEnabled && config.proxyUsername.isNotBlank()) {
                            val cred = Credentials.basic(config.proxyUsername, config.proxyPassword)
                            append("Proxy-Authorization: ").append(cred).append("\r\n")
                        }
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
                                !line.startsWith("Proxy-Authorization:", ignoreCase = true)
                            ) {
                                append(line).append("\r\n")
                            }
                        }
                        append("\r\n")
                    }
                    remoteOut.write(rebuilt.toByteArray(Charsets.ISO_8859_1))
                    remoteOut.flush()
                }

                client.soTimeout = 0
                remote.soTimeout = 0
                pipeBidirectional(client, remote)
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
                    val proxy = Proxy(
                        Proxy.Type.SOCKS,
                        InetSocketAddress.createUnresolved(config.proxyHost, config.proxyPort),
                    )
                    Socket(proxy).apply {
                        connect(InetSocketAddress.createUnresolved(host, targetPort), 15_000)
                    }
                } else {
                    val proxySock = Socket().apply {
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
        for (addr in addresses) {
            val sock = Socket()
            try {
                sock.connect(InetSocketAddress(addr, targetPort), 6_000)
                return sock
            } catch (_: Exception) {
                try { sock.close() } catch (_: Exception) {}
            }
        }
        return null
    }

    private fun resolveHost(host: String): List<InetAddress> {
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

        val dnsResolved = try {
            dohDns?.lookup(host)
        } catch (_: Exception) {
            null
        }
        if (!dnsResolved.isNullOrEmpty()) {
            cacheDnsEntry(cacheKey, dnsResolved, now)
            return dnsResolved
        }

        return try {
            val systemAddrs = InetAddress.getAllByName(host).toList()
            if (systemAddrs.isNotEmpty()) {
                cacheDnsEntry(cacheKey, systemAddrs, now)
            }
            systemAddrs
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun pipeBidirectional(client: Socket, remote: Socket) {
        val c2r = Thread {
            copyStream(client.getInputStream(), remote.getOutputStream())
            try { remote.shutdownOutput() } catch (_: Exception) {}
        }.apply { isDaemon = true }

        c2r.start()
        copyStream(remote.getInputStream(), client.getOutputStream())
        try { client.shutdownOutput() } catch (_: Exception) {}
        try { c2r.join(2000) } catch (_: Exception) {}
    }

    private fun copyStream(input: InputStream, output: OutputStream) {
        val buffer = ByteArray(16 * 1024)
        try {
            while (running.get()) {
                val read = input.read(buffer)
                if (read == -1) break
                output.write(buffer, 0, read)
                output.flush()
            }
        } catch (_: Exception) {}
    }

    private fun sendErrorResponse(out: OutputStream, code: Int, message: String) {
        try {
            out.write("HTTP/1.1 $code $message\r\nConnection: close\r\n\r\n".toByteArray(Charsets.US_ASCII))
            out.flush()
        } catch (_: Exception) {}
    }

    companion object {
        private const val MAX_HEADER_BYTES = 32 * 1024
        private const val DNS_CACHE_TTL_MS = 60_000L
        private const val DNS_CACHE_MAX_ENTRIES = 256

        private data class CachedDnsEntry(
            val addresses: List<InetAddress>,
            val timestampMs: Long,
        )

        private val dnsCache = ConcurrentHashMap<String, CachedDnsEntry>()

        private fun cacheDnsEntry(key: String, addresses: List<InetAddress>, nowMs: Long) {
            if (dnsCache.size >= DNS_CACHE_MAX_ENTRIES) {
                dnsCache.clear()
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
