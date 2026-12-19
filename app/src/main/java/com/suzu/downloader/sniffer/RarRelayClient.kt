package com.suzu.downloader.sniffer

import com.suzu.downloader.R
import com.suzu.downloader.ui.util.AppStrings

import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.io.RandomAccessFile
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.Socket
import java.nio.charset.StandardCharsets
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ExecutorService
import java.util.concurrent.Future
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock

/**
 * Klien auto-discovery (UDP broadcast) & HTTP LAN ringan untuk terhubung ke
 * Suzu PC/Laptop RAR Relay (`suzu-rar-relay/relay.py`) di jaringan Wi-Fi lokal.
 *
 * Menggunakan raw TCP Socket khusus alamat jaringan privat (RFC-1918 / loopback / Tailscale)
 * agar tidak perlu membuka izin cleartext HTTP global pada `network_security_config.xml`.
 */
object RarRelayClient {

    const val DISCOVERY_UDP_PORT = 48765
    const val DEFAULT_HTTP_PORT = 8765
    const val DISCOVERY_MAGIC = "SUZU_RAR_RELAY_DISCOVER_V1"
    private const val CACHE_TTL_MS = 60_000L

    data class DiscoveredRelay(
        val host: String,
        val port: Int,
        val hostName: String,
        val extractor: String = "",
        val freeMb: Long = -1L,
        val castSupported: Boolean = false,
        val pcTransferSupported: Boolean = false,
        val availablePlayers: List<String> = emptyList(),
        val authRequired: Boolean = false,
        val discoveredAtMs: Long = System.currentTimeMillis(),
    ) {
        val addressLabel: String
            get() = "$host:$port"
    }

    data class PcTransferResult(
        val ok: Boolean,
        val taskId: String = "",
        val filename: String = "",
        val saveDir: String = "",
        val hostName: String = "",
        val immediate: Boolean = false,
        val error: String? = null,
    )

    data class RelayArchiveEntry(
        val entryName: String,
        val displayName: String,
        val size: Long,
    )

    data class CastTrackInfo(
        val id: String,
        val label: String,
        val lang: String = "",
        val selected: Boolean = false,
    )

    data class CastStatus(
        val active: Boolean,
        val castId: String = "",
        val player: String = "",
        val availablePlayers: List<String> = emptyList(),
        val title: String = "",
        val currentIndex: Int = 0,
        val totalItems: Int = 0,
        val positionSec: Double = 0.0,
        val durationSec: Double = 0.0,
        val paused: Boolean = false,
        val speed: Double = 1.0,
        val volume: Int = 100,
        val muted: Boolean = false,
        val ended: Boolean = false,
        val subTracks: List<CastTrackInfo> = emptyList(),
        val audioTracks: List<CastTrackInfo> = emptyList(),
        val error: String? = null,
    )

    data class CastPlaylistItem(
        val title: String,
        val url: String = "",
        val headers: Map<String, String> = emptyMap(),
        val isHls: Boolean = false,
        val mimeType: String = "video/mp4",
        val relaySessionId: String? = null,
        val sliceOffset: Long = 0L,
        val sliceLength: Long = 0L,
        val rarMeta: JSONObject? = null,
        val externalSubFileName: String? = null,
        val externalSubContent: String? = null,
        val subtitleDelayMs: Long = 0L,
    )

    @Volatile
    private var cachedRelay: DiscoveredRelay? = null

    @Volatile
    private var lastKnownRelay: DiscoveredRelay? = null

    @Volatile
    private var activeAuthPin: String = ""

    private data class PooledLanSocket(
        val socket: Socket,
        val input: BufferedInputStream,
        val output: OutputStream,
        var lastUsedMs: Long,
    )

    private val keepAlivePoolLock = ReentrantLock()
    private val keepAlivePool = HashMap<String, ArrayDeque<PooledLanSocket>>()
    private const val KEEP_ALIVE_MAX_IDLE_MS = 12_000L
    private const val KEEP_ALIVE_MAX_PER_HOST = 3

    fun setAuthPin(pin: String) {
        activeAuthPin = pin.trim()
    }

    fun getAuthPin(): String = activeAuthPin

    internal fun clearKeepAlivePool() {
        keepAlivePoolLock.withLock {
            keepAlivePool.values.forEach { q ->
                while (q.isNotEmpty()) {
                    runCatching { q.removeFirst().socket.close() }
                }
            }
            keepAlivePool.clear()
        }
    }

    fun getCachedRelay(): DiscoveredRelay? {
        val c = cachedRelay ?: return null
        return if (System.currentTimeMillis() - c.discoveredAtMs <= CACHE_TTL_MS) c else null
    }

    fun invalidateCache() {
        cachedRelay = null
    }

    private fun recordDiscoveredRelay(relay: DiscoveredRelay) {
        cachedRelay = relay
        lastKnownRelay = relay
    }

    fun parseHostAndPort(raw: String): Pair<String, Int>? {
        val trimmed = raw.trim()
            .removePrefix("http://")
            .removePrefix("https://")
            .substringBefore('/')
            .trim()
        if (trimmed.isBlank()) return null
        val colonIdx = trimmed.lastIndexOf(':')
        return if (colonIdx > 0 && colonIdx < trimmed.lastIndex) {
            val host = trimmed.substring(0, colonIdx).trim()
            val port = trimmed.substring(colonIdx + 1).trim().toIntOrNull() ?: return null
            if (host.isBlank() || port !in 1..65535) null else host to port
        } else {
            trimmed to DEFAULT_HTTP_PORT
        }
    }

    fun isPrivateLanHost(host: String): Boolean {
        val clean = host.trim()
        if (clean.isBlank()) return false
        return try {
            val addr = InetAddress.getByName(clean)
            if (addr.isSiteLocalAddress || addr.isLoopbackAddress || addr.isLinkLocalAddress) {
                return true
            }
            // Dukung juga IP Tailscale CGNAT (100.64.0.0/10)
            val bytes = addr.address
            if (bytes.size == 4) {
                val b0 = bytes[0].toInt() and 0xFF
                val b1 = bytes[1].toInt() and 0xFF
                if (b0 == 100 && b1 in 64..127) return true
            }
            false
        } catch (_: Exception) {
            false
        }
    }

    internal fun JSONObject.optNonNullString(key: String): String? {
        if (isNull(key)) return null
        return optString(key).takeIf { it.isNotBlank() && !it.equals("null", ignoreCase = true) }
    }

    internal fun parsePlayersArray(obj: JSONObject): List<String> {
        val arr = obj.optJSONArray("availablePlayers") ?: return emptyList()
        val result = mutableListOf<String>()
        for (i in 0 until arr.length()) {
            val p = arr.optString(i).trim().lowercase()
            if (p.isNotBlank() && p !in result) result.add(p)
        }
        return result
    }

    fun parseDiscoveryPayload(payload: String, senderIp: String): DiscoveredRelay? {
        return try {
            val obj = JSONObject(payload)
            if (obj.optNonNullString("app") != "suzu-rar-relay") return null
            val port = obj.optInt("port", DEFAULT_HTTP_PORT)
            if (port !in 1..65535) return null
            val hostName = obj.optNonNullString("host") ?: senderIp
            val extractor = obj.optNonNullString("extractor").orEmpty()
            val freeMb = obj.optLong("freeMb", -1L)
            val castSupported = obj.optBoolean("castSupported", false)
            val pcTransferSupported = obj.optBoolean("pcTransferSupported", false)
            val availablePlayers = parsePlayersArray(obj)
            val authRequired = obj.optBoolean("authRequired", false)
            DiscoveredRelay(
                host = senderIp,
                port = port,
                hostName = hostName,
                extractor = extractor,
                freeMb = freeMb,
                castSupported = castSupported,
                pcTransferSupported = pcTransferSupported,
                availablePlayers = availablePlayers,
                authRequired = authRequired,
            )
        } catch (_: Exception) {
            null
        }
    }

    /**
     * Memindai SEMUA PC/Laptop Relay yang aktif di Wi-Fi lokal melalui UDP broadcast.
     * Berguna saat ada lebih dari 1 PC di Wi-Fi yang sama agar pengguna bisa memilih PC tertentu.
     */
    fun discoverAllOnLan(timeoutMs: Int = 700): List<DiscoveredRelay> {
        val targets = collectBroadcastAddresses()
        val payloadBytes = DISCOVERY_MAGIC.toByteArray(StandardCharsets.UTF_8)
        val foundByKey = linkedMapOf<String, DiscoveredRelay>()
        var socket: DatagramSocket? = null
        try {
            socket = DatagramSocket().apply {
                broadcast = true
                soTimeout = timeoutMs.coerceIn(200, 2500)
            }
            for (addr in targets) {
                try {
                    val pkt = DatagramPacket(payloadBytes, payloadBytes.size, addr, DISCOVERY_UDP_PORT)
                    socket.send(pkt)
                } catch (_: Exception) {}
            }
            val recvBuf = ByteArray(2048)
            val deadline = System.currentTimeMillis() + timeoutMs
            while (System.currentTimeMillis() < deadline) {
                val remaining = (deadline - System.currentTimeMillis()).toInt().coerceAtLeast(50)
                socket.soTimeout = remaining
                val recvPkt = DatagramPacket(recvBuf, recvBuf.size)
                socket.receive(recvPkt)
                val senderIp = recvPkt.address?.hostAddress?.takeIf { it.isNotBlank() } ?: continue
                if (!isPrivateLanHost(senderIp)) continue
                val text = String(recvPkt.data, 0, recvPkt.length, StandardCharsets.UTF_8)
                val parsed = parseDiscoveryPayload(text, senderIp)
                if (parsed != null) {
                    foundByKey[parsed.addressLabel] = parsed
                }
            }
        } catch (_: Exception) {
            // Timeout normal saat selesai mengumpulkan semua balasan UDP
        } finally {
            try {
                socket?.close()
            } catch (_: Exception) {}
        }
        val list = foundByKey.values.sortedBy { it.hostName.lowercase() }
        if (list.isNotEmpty() && cachedRelay == null) {
            recordDiscoveredRelay(list.first())
        }
        return list
    }

    /**
     * Memindai 1 PC/Laptop Relay tercepat di Wi-Fi lokal melalui UDP broadcast (2 burst).
     * Langsung kembali dalam ~5–20 ms begitu PC membalas; burst ke-2 mencegah paket UDP hilang di Wi-Fi.
     */
    fun discoverOnLan(timeoutMs: Int = 850): DiscoveredRelay? {
        val targets = collectBroadcastAddresses()
        val payloadBytes = DISCOVERY_MAGIC.toByteArray(StandardCharsets.UTF_8)
        var socket: DatagramSocket? = null
        return try {
            val effectiveTimeout = timeoutMs.coerceIn(200, 2500)
            socket = DatagramSocket().apply {
                broadcast = true
                soTimeout = effectiveTimeout
            }
            fun sendBurst() {
                for (addr in targets) {
                    try {
                        val pkt = DatagramPacket(payloadBytes, payloadBytes.size, addr, DISCOVERY_UDP_PORT)
                        socket.send(pkt)
                    } catch (_: Exception) {}
                }
            }
            sendBurst()
            val recvBuf = ByteArray(2048)
            val startMs = System.currentTimeMillis()
            val deadline = startMs + effectiveTimeout
            val retryBurstAt = startMs + minOf(300L, effectiveTimeout / 2L)
            var sentSecondBurst = false

            while (System.currentTimeMillis() < deadline) {
                val now = System.currentTimeMillis()
                if (!sentSecondBurst && now >= retryBurstAt) {
                    sendBurst()
                    sentSecondBurst = true
                }
                val sliceEnd = if (!sentSecondBurst) retryBurstAt else deadline
                val remaining = (sliceEnd - now).toInt().coerceIn(40, effectiveTimeout)
                socket.soTimeout = remaining
                val recvPkt = DatagramPacket(recvBuf, recvBuf.size)
                try {
                    socket.receive(recvPkt)
                } catch (_: java.net.SocketTimeoutException) {
                    continue
                }
                val senderIp = recvPkt.address?.hostAddress?.takeIf { it.isNotBlank() } ?: continue
                if (!isPrivateLanHost(senderIp)) continue
                val text = String(recvPkt.data, 0, recvPkt.length, StandardCharsets.UTF_8)
                val parsed = parseDiscoveryPayload(text, senderIp)
                if (parsed != null) {
                    recordDiscoveredRelay(parsed)
                    return parsed
                }
            }
            null
        } catch (_: Exception) {
            null
        } finally {
            try {
                socket?.close()
            } catch (_: Exception) {}
        }
    }

    fun pingRelay(host: String, port: Int, timeoutMs: Int = 1200): DiscoveredRelay? {
        if (!isPrivateLanHost(host)) return null
        val resp = executeLanHttpRequest(
            host = host,
            port = port,
            method = "GET",
            path = "/health",
            connectTimeoutMs = timeoutMs,
            readTimeoutMs = timeoutMs,
        ) ?: return null
        if (resp.statusCode != 200) return null
        return try {
            val obj = JSONObject(resp.bodyText)
            if (!obj.optBoolean("ok", false)) return null
            val relay = DiscoveredRelay(
                host = host,
                port = port,
                hostName = obj.optNonNullString("host") ?: host,
                extractor = obj.optNonNullString("extractor").orEmpty(),
                freeMb = obj.optLong("freeMb", -1L),
                castSupported = obj.optBoolean("castSupported", false),
                pcTransferSupported = obj.optBoolean("pcTransferSupported", false),
                availablePlayers = parsePlayersArray(obj),
                authRequired = obj.optBoolean("authRequired", false),
            )
            recordDiscoveredRelay(relay)
            relay
        } catch (_: Exception) {
            null
        }
    }

    /**
     * Menyelesaikan alamat PC Relay aktif:
     * 1. Cache (bila masih sangat baru <= 15 dtk, atau diverifikasi cepat via `/health` bila 15–60 dtk)
     * 2. Jika pengguna memilih/pin PC tertentu ([manualHostInput]), prioritaskan ping PC tersebut dulu
     * 3. Auto-discovery UDP broadcast 2-burst di Wi-Fi lokal (langsung selesai begitu PC membalas)
     * 4. Fallback TCP ping ke [lastKnownRelay] bila UDP broadcast sempat terblokir di Wi-Fi
     */
    fun resolveActiveRelay(
        manualHostInput: String = "",
        forceRefresh: Boolean = false,
    ): DiscoveredRelay? {
        val manual = parseHostAndPort(manualHostInput)
        if (!forceRefresh) {
            val cached = getCachedRelay()
            if (cached != null) {
                val matchesManual = manual == null || (cached.host == manual.first && cached.port == manual.second)
                if (matchesManual) {
                    val ageMs = System.currentTimeMillis() - cached.discoveredAtMs
                    if (ageMs <= 15_000L) {
                        return cached
                    }
                    // Cache agak lama (15–60 dtk): verifikasi ringan agar mode AUTO tidak gagal bila PC baru dimatikan
                    val verified = pingRelay(cached.host, cached.port, timeoutMs = 400)
                    if (verified != null) return verified
                    invalidateCache()
                }
            }
        }

        if (manual != null) {
            val pinged = pingRelay(manual.first, manual.second, timeoutMs = if (forceRefresh) 1200 else 650)
            if (pinged != null) return pinged
        }

        val discovered = discoverOnLan(timeoutMs = if (forceRefresh) 950 else 850)
        if (discovered != null) return discovered

        val prev = lastKnownRelay
        if (prev != null && (manual == null || prev.host != manual.first || prev.port != manual.second)) {
            val pingedPrev = pingRelay(prev.host, prev.port, timeoutMs = 450)
            if (pingedPrev != null) return pingedPrev
        }

        return null
    }

    private fun collectBroadcastAddresses(): List<InetAddress> {
        val result = linkedSetOf<InetAddress>()
        try {
            result.add(InetAddress.getByName("255.255.255.255"))
        } catch (_: Exception) {}
        try {
            val ifaces = NetworkInterface.getNetworkInterfaces()
            while (ifaces != null && ifaces.hasMoreElements()) {
                val nif = ifaces.nextElement()
                if (!nif.isUp || nif.isLoopback) continue
                for (ifAddr in nif.interfaceAddresses) {
                    val bcast = ifAddr.broadcast
                    if (bcast is Inet4Address) {
                        result.add(bcast)
                    }
                }
            }
        } catch (_: Exception) {}
        return result.toList()
    }

    internal fun parseTrackArray(arr: JSONArray?): List<CastTrackInfo> {
        if (arr == null) return emptyList()
        val result = mutableListOf<CastTrackInfo>()
        for (i in 0 until arr.length()) {
            val item = arr.optJSONObject(i) ?: continue
            val id = item.optNonNullString("id") ?: continue
            val label = item.optNonNullString("label") ?: "Track $id"
            val lang = item.optNonNullString("lang").orEmpty()
            val selected = item.optBoolean("selected", false)
            result.add(CastTrackInfo(id = id, label = label, lang = lang, selected = selected))
        }
        return result
    }

    internal fun parseCastStatus(bodyText: String): CastStatus? {
        return try {
            val obj = JSONObject(bodyText)
            CastStatus(
                active = obj.optBoolean("active", false),
                castId = obj.optNonNullString("castId").orEmpty(),
                player = obj.optNonNullString("player").orEmpty(),
                availablePlayers = parsePlayersArray(obj),
                title = obj.optNonNullString("title").orEmpty(),
                currentIndex = obj.optInt("currentIndex", 0).coerceAtLeast(0),
                totalItems = obj.optInt("totalItems", 0).coerceAtLeast(0),
                positionSec = obj.optDouble("positionSec", 0.0).takeIf { it.isFinite() && it >= 0.0 } ?: 0.0,
                durationSec = obj.optDouble("durationSec", 0.0).takeIf { it.isFinite() && it >= 0.0 } ?: 0.0,
                paused = obj.optBoolean("paused", false),
                speed = obj.optDouble("speed", 1.0).takeIf { it.isFinite() && it in 0.25..4.0 } ?: 1.0,
                volume = obj.optInt("volume", 100).coerceIn(0, 100),
                muted = obj.optBoolean("muted", false),
                ended = obj.optBoolean("ended", false),
                subTracks = parseTrackArray(obj.optJSONArray("subTracks")),
                audioTracks = parseTrackArray(obj.optJSONArray("audioTracks")),
                error = obj.optNonNullString("error"),
            )
        } catch (_: Exception) {
            null
        }
    }

    fun ensureRemoteRarSessionOnRelay(
        relay: DiscoveredRelay,
        token: String,
        entryName: String,
        remoteUrl: String,
        headers: Map<String, String>,
        headerOffset: Long,
        dataOffset: Long,
        compressedSize: Long,
        expectedSize: Long,
        isSolid: Boolean,
        password: String? = null,
        partUrls: List<String>? = null,
    ): String? {
        val payload = JSONObject().apply {
            put("token", token)
            put("entryName", entryName)
            put("remoteUrl", remoteUrl)
            put("headerOffset", headerOffset)
            put("dataOffset", dataOffset)
            put("compressedSize", compressedSize)
            put("expectedSize", expectedSize)
            put("isSolid", isSolid)
            if (!password.isNullOrEmpty()) put("password", password)
            if (!partUrls.isNullOrEmpty()) {
                val arr = JSONArray()
                partUrls.forEach { arr.put(it) }
                put("partUrls", arr)
            }
            if (headers.isNotEmpty()) {
                val hObj = JSONObject()
                headers.forEach { (k, v) -> hObj.put(k, v) }
                put("headers", hObj)
            }
        }
        val resp = executeLanHttpRequest(
            host = relay.host,
            port = relay.port,
            method = "POST",
            path = "/api/session",
            jsonBody = payload.toString(),
            connectTimeoutMs = 2500,
            readTimeoutMs = 10_000,
        ) ?: return null
        if (resp.statusCode != 200) return null
        return try {
            JSONObject(resp.bodyText).optNonNullString("sessionId")
        } catch (_: Exception) {
            null
        }
    }

    /**
     * Menyelaraskan PIN + Manual Host dari preferensi lalu menemukan PC Relay aktif di Wi-Fi lokal.
     */
    fun resolveActiveRelayForContext(
        context: android.content.Context,
        forceRefresh: Boolean = false,
    ): DiscoveredRelay? {
        val pin = com.suzu.downloader.data.preferences.UserPreferencesRepository.getRarRelayPinSync(context)
        setAuthPin(pin)
        val manualHost = com.suzu.downloader.data.preferences.UserPreferencesRepository.getRarRelayManualHostSync(context)
        return resolveActiveRelay(manualHostInput = manualHost, forceRefresh = forceRefresh)
    }

    internal fun parsePcTransferResult(
        statusCode: Int,
        bodyText: String,
        hostName: String = "",
    ): PcTransferResult {
        return try {
            val obj = JSONObject(bodyText)
            val ok = statusCode in 200..299 && obj.optBoolean("ok", false)
            val taskObj = obj.optJSONObject("task")
            val taskId = taskObj?.optNonNullString("taskId").orEmpty()
            val filename = taskObj?.optNonNullString("filename").orEmpty()
            val saveDir = obj.optNonNullString("saveDir").orEmpty()
            val immediate = obj.optBoolean("immediate", false)
            val err = obj.optNonNullString("error")
                ?: taskObj?.optNonNullString("error")
                ?: if (!ok) "HTTP $statusCode" else null
            PcTransferResult(
                ok = ok,
                taskId = taskId,
                filename = filename,
                saveDir = saveDir,
                hostName = hostName,
                immediate = immediate,
                error = err,
            )
        } catch (_: Exception) {
            if (statusCode == 401 || statusCode == 403) {
                PcTransferResult(ok = false, hostName = hostName, error = "PIN PC Relay salah atau diperlukan.")
            } else if (statusCode == 404) {
                PcTransferResult(ok = false, hostName = hostName, error = "PC Relay perlu diperbarui ke versi v5.")
            } else {
                PcTransferResult(ok = false, hostName = hostName, error = "Respons PC tidak valid (HTTP $statusCode).")
            }
        }
    }

    /**
     * Menyimpan file RAR yang sudah/sedang di-buffer di temp PC langsung ke folder simpan permanen PC
     * tanpa mengunduh ulang dari internet.
     */
    fun saveRarSessionToPc(
        relay: DiscoveredRelay,
        sessionId: String,
        filename: String = "",
    ): PcTransferResult {
        if (sessionId.isBlank()) {
            return PcTransferResult(ok = false, hostName = relay.hostName, error = "Sesi RAR tidak valid.")
        }
        val payload = JSONObject().apply {
            if (filename.isNotBlank()) put("filename", filename)
        }
        val resp = executeLanHttpRequest(
            host = relay.host,
            port = relay.port,
            method = "POST",
            path = "/api/session/$sessionId/save-to-pc",
            jsonBody = payload.toString(),
            connectTimeoutMs = 3000,
            readTimeoutMs = 60_000,
        ) ?: return PcTransferResult(
            ok = false,
            hostName = relay.hostName,
            error = "Gagal terhubung ke PC Relay (${relay.hostName}).",
        )
        return parsePcTransferResult(resp.statusCode, resp.bodyText, relay.hostName)
    }

    /**
     * Memerintahkan PC Relay untuk mengunduh URL langsung dari PC ke folder simpan permanen PC
     * (menghemat baterai & storage HP, mendukung Headers/Cookies & HLS).
     */
    fun startDirectDownloadOnPc(
        relay: DiscoveredRelay,
        url: String,
        filename: String = "",
        headers: Map<String, String> = emptyMap(),
        isHls: Boolean = false,
    ): PcTransferResult {
        val cleanUrl = url.trim()
        if (cleanUrl.isBlank()) {
            return PcTransferResult(ok = false, hostName = relay.hostName, error = "URL kosong.")
        }
        val payload = JSONObject().apply {
            put("url", cleanUrl)
            if (filename.isNotBlank()) put("filename", filename)
            put("isHls", isHls)
            if (headers.isNotEmpty()) {
                val hObj = JSONObject()
                headers.forEach { (k, v) -> hObj.put(k, v) }
                put("headers", hObj)
            }
        }
        val resp = executeLanHttpRequest(
            host = relay.host,
            port = relay.port,
            method = "POST",
            path = "/api/pc/download",
            jsonBody = payload.toString(),
            connectTimeoutMs = 3000,
            readTimeoutMs = 15_000,
        ) ?: return PcTransferResult(
            ok = false,
            hostName = relay.hostName,
            error = "Gagal terhubung ke PC Relay (${relay.hostName}).",
        )
        return parsePcTransferResult(resp.statusCode, resp.bodyText, relay.hostName)
    }

    /**
     * Mengirim file biner secara streaming (chunk 128 KB, RAM konstan) dari HP Android ke PC Relay.
     */
    fun uploadStreamToPc(
        relay: DiscoveredRelay,
        filename: String,
        contentLength: Long,
        inputStream: InputStream,
        onProgress: (Long, Long) -> Unit = { _, _ -> },
    ): PcTransferResult {
        if (!isPrivateLanHost(relay.host)) {
            return PcTransferResult(ok = false, hostName = relay.hostName, error = "Host PC bukan alamat LAN privat.")
        }
        if (contentLength <= 0L) {
            return PcTransferResult(ok = false, hostName = relay.hostName, error = "Ukuran file kosong atau tidak valid.")
        }
        val encodedName = java.net.URLEncoder.encode(filename.ifBlank { "suzu_upload.bin" }, "UTF-8")
            .replace("+", "%20")
        var sock: Socket? = null
        return try {
            sock = Socket().apply {
                tcpNoDelay = true
                keepAlive = true
                connect(InetSocketAddress(relay.host, relay.port), 4000)
                soTimeout = 10 * 60 * 1000
            }
            val out = java.io.BufferedOutputStream(sock.getOutputStream(), 128 * 1024)
            val header = buildString {
                append("POST /api/pc/upload?filename=$encodedName HTTP/1.1\r\n")
                append("Host: ${relay.host}:${relay.port}\r\n")
                val pin = getAuthPin()
                if (pin.isNotEmpty()) append("X-Suzu-Pin: $pin\r\n")
                append("X-Suzu-Filename: $encodedName\r\n")
                append("Content-Type: application/octet-stream\r\n")
                append("Content-Length: $contentLength\r\n")
                append("Connection: close\r\n\r\n")
            }
            out.write(header.toByteArray(StandardCharsets.US_ASCII))

            val buf = ByteArray(128 * 1024)
            var sent = 0L
            while (sent < contentLength) {
                val toRead = minOf(buf.size.toLong(), contentLength - sent).toInt()
                val n = inputStream.read(buf, 0, toRead)
                if (n <= 0) break
                out.write(buf, 0, n)
                sent += n
                onProgress(sent, contentLength)
            }
            out.flush()

            val respIn = BufferedInputStream(sock.getInputStream(), 16 * 1024)
            val statusLine = readAsciiLine(respIn) ?: return PcTransferResult(
                ok = false,
                hostName = relay.hostName,
                error = "Tidak ada respons dari PC Relay.",
            )
            val statusCode = statusLine.split(' ').getOrNull(1)?.toIntOrNull() ?: -1
            var respLen = -1L
            while (true) {
                val line = readAsciiLine(respIn) ?: break
                if (line.isEmpty()) break
                val colon = line.indexOf(':')
                if (colon > 0 && line.substring(0, colon).trim().equals("Content-Length", ignoreCase = true)) {
                    respLen = line.substring(colon + 1).trim().toLongOrNull() ?: -1L
                }
            }
            val bodyBuf = ByteArrayOutputStream()
            val readBuf = ByteArray(4096)
            if (respLen > 0L) {
                var rem = respLen
                while (rem > 0L) {
                    val n = respIn.read(readBuf, 0, minOf(readBuf.size.toLong(), rem).toInt())
                    if (n <= 0) break
                    bodyBuf.write(readBuf, 0, n)
                    rem -= n
                }
            } else if (respLen < 0L) {
                while (true) {
                    val n = respIn.read(readBuf)
                    if (n <= 0) break
                    bodyBuf.write(readBuf, 0, n)
                }
            }
            val bodyText = bodyBuf.toString(StandardCharsets.UTF_8.name())
            parsePcTransferResult(statusCode, bodyText, relay.hostName)
        } catch (e: Exception) {
            PcTransferResult(ok = false, hostName = relay.hostName, error = e.message ?: "Gagal mengirim file ke PC.")
        } finally {
            try {
                sock?.close()
            } catch (_: Exception) {}
        }
    }

    /**
     * Mengirim file lokal (content:// atau file://) ke PC Relay aktif secara otomatis.
     */
    fun uploadUriToPc(
        context: android.content.Context,
        mediaUri: String,
        filename: String,
        relayOverride: DiscoveredRelay? = null,
        onProgress: (Long, Long) -> Unit = { _, _ -> },
    ): PcTransferResult {
        val relay = relayOverride ?: resolveActiveRelayForContext(context)
            ?: return PcTransferResult(ok = false, error = "PC Relay tidak ditemukan di Wi-Fi lokal.")
        val parsedUri = android.net.Uri.parse(mediaUri)
        return try {
            if (parsedUri.scheme.equals("file", ignoreCase = true)) {
                val file = File(parsedUri.path.orEmpty())
                if (!file.exists() || file.length() <= 0L) {
                    return PcTransferResult(ok = false, hostName = relay.hostName, error = "File lokal tidak ditemukan.")
                }
                file.inputStream().use { input ->
                    uploadStreamToPc(
                        relay = relay,
                        filename = filename.ifBlank { file.name },
                        contentLength = file.length(),
                        inputStream = input,
                        onProgress = onProgress,
                    )
                }
            } else {
                var sizeBytes = -1L
                runCatching {
                    context.contentResolver.openAssetFileDescriptor(parsedUri, "r")?.use { afd ->
                        if (afd.length > 0L) sizeBytes = afd.length
                    }
                }
                if (sizeBytes <= 0L) {
                    runCatching {
                        context.contentResolver.query(
                            parsedUri,
                            arrayOf(android.provider.OpenableColumns.SIZE),
                            null,
                            null,
                            null,
                        )?.use { cursor ->
                            if (cursor.moveToFirst()) {
                                val idx = cursor.getColumnIndex(android.provider.OpenableColumns.SIZE)
                                if (idx >= 0 && !cursor.isNull(idx)) {
                                    sizeBytes = cursor.getLong(idx)
                                }
                            }
                        }
                    }
                }
                if (sizeBytes <= 0L) {
                    return PcTransferResult(ok = false, hostName = relay.hostName, error = "Gagal membaca ukuran file.")
                }
                val stream = context.contentResolver.openInputStream(parsedUri)
                    ?: return PcTransferResult(ok = false, hostName = relay.hostName, error = "Gagal membuka file lokal.")
                stream.use { input ->
                    uploadStreamToPc(
                        relay = relay,
                        filename = filename,
                        contentLength = sizeBytes,
                        inputStream = input,
                        onProgress = onProgress,
                    )
                }
            }
        } catch (e: Exception) {
            PcTransferResult(ok = false, hostName = relay.hostName, error = e.message ?: "Gagal mengirim file ke PC.")
        }
    }

    fun refreshSessionUpstreamUrl(
        relay: DiscoveredRelay,
        sessionId: String,
        newRemoteUrl: String,
        newHeaders: Map<String, String> = emptyMap(),
    ): Boolean {
        if (sessionId.isBlank() || newRemoteUrl.isBlank()) return false
        val payload = JSONObject().apply {
            put("remoteUrl", newRemoteUrl)
            if (newHeaders.isNotEmpty()) {
                val hObj = JSONObject()
                newHeaders.forEach { (k, v) -> hObj.put(k, v) }
                put("headers", hObj)
            }
        }
        val resp = executeLanHttpRequest(
            host = relay.host,
            port = relay.port,
            method = "POST",
            path = "/api/session/$sessionId/refresh-url",
            jsonBody = payload.toString(),
            connectTimeoutMs = 2500,
            readTimeoutMs = 6000,
        ) ?: return false
        return resp.statusCode == 200
    }

    fun listArchiveViaRelay(
        relay: DiscoveredRelay,
        remoteUrl: String,
        headers: Map<String, String> = emptyMap(),
        password: String? = null,
        partUrls: List<String>? = null,
    ): List<RelayArchiveEntry> {
        val payload = JSONObject().apply {
            if (remoteUrl.isNotBlank()) put("remoteUrl", remoteUrl)
            if (!password.isNullOrEmpty()) put("password", password)
            if (!partUrls.isNullOrEmpty()) {
                val arr = JSONArray()
                partUrls.forEach { arr.put(it) }
                put("partUrls", arr)
            }
            if (headers.isNotEmpty()) {
                val hObj = JSONObject()
                headers.forEach { (k, v) -> hObj.put(k, v) }
                put("headers", hObj)
            }
        }
        val resp = executeLanHttpRequest(
            host = relay.host,
            port = relay.port,
            method = "POST",
            path = "/api/archive/list",
            jsonBody = payload.toString(),
            connectTimeoutMs = 2500,
            readTimeoutMs = 25_000,
        ) ?: return emptyList()
        if (resp.statusCode != 200) return emptyList()
        return try {
            val arr = JSONObject(resp.bodyText).optJSONArray("entries") ?: return emptyList()
            val out = mutableListOf<RelayArchiveEntry>()
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val entryName = obj.optString("entryName").trim()
                val displayName = obj.optString("displayName").trim().ifBlank { entryName.substringAfterLast('/') }
                val size = obj.optLong("size", 0L).coerceAtLeast(0L)
                if (entryName.isNotBlank()) {
                    out.add(RelayArchiveEntry(entryName = entryName, displayName = displayName, size = size))
                }
            }
            out
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun startPcCast(
        relay: DiscoveredRelay,
        url: String,
        title: String,
        headers: Map<String, String> = emptyMap(),
        positionSec: Double = 0.0,
        player: String = "auto",
        relaySessionId: String? = null,
        isHls: Boolean = false,
        mimeType: String = "video/mp4",
        fullscreen: Boolean = false,
        sliceOffset: Long = 0L,
        sliceLength: Long = 0L,
        items: List<CastPlaylistItem> = emptyList(),
        initialIndex: Int = 0,
        externalSubFileName: String? = null,
        externalSubContent: String? = null,
        subtitleDelayMs: Long = 0L,
    ): CastStatus? {
        val payload = JSONObject().apply {
            put("url", url)
            put("title", title)
            put("positionSec", positionSec.coerceAtLeast(0.0))
            put("player", player)
            if (!relaySessionId.isNullOrBlank()) put("relaySessionId", relaySessionId)
            put("isHls", isHls)
            put("mimeType", mimeType)
            put("fullscreen", fullscreen)
            if (sliceLength > 0L) {
                put("sliceOffset", sliceOffset.coerceAtLeast(0L))
                put("sliceLength", sliceLength)
            }
            if (!externalSubContent.isNullOrBlank()) {
                put(
                    "externalSub",
                    JSONObject().apply {
                        put("filename", externalSubFileName?.takeIf { it.isNotBlank() } ?: "external.srt")
                        put("content", externalSubContent)
                    },
                )
            }
            if (subtitleDelayMs != 0L) {
                put("subtitleDelayMs", subtitleDelayMs)
            }
            if (headers.isNotEmpty()) {
                val hObj = JSONObject()
                headers.forEach { (k, v) -> hObj.put(k, v) }
                put("headers", hObj)
            }
            if (items.isNotEmpty()) {
                val arr = JSONArray()
                items.forEach { itItem ->
                    val itemObj = JSONObject().apply {
                        put("title", itItem.title)
                        if (itItem.url.isNotBlank()) put("url", itItem.url)
                        put("isHls", itItem.isHls)
                        put("mimeType", itItem.mimeType)
                        if (!itItem.relaySessionId.isNullOrBlank()) put("relaySessionId", itItem.relaySessionId)
                        if (itItem.sliceLength > 0L) {
                            put("sliceOffset", itItem.sliceOffset.coerceAtLeast(0L))
                            put("sliceLength", itItem.sliceLength)
                        }
                        if (itItem.headers.isNotEmpty()) {
                            val ih = JSONObject()
                            itItem.headers.forEach { (k, v) -> ih.put(k, v) }
                            put("headers", ih)
                        }
                        if (itItem.rarMeta != null) {
                            put("rarMeta", itItem.rarMeta)
                        }
                        if (!itItem.externalSubContent.isNullOrBlank()) {
                            put(
                                "externalSub",
                                JSONObject().apply {
                                    put("filename", itItem.externalSubFileName?.takeIf { it.isNotBlank() } ?: "external.srt")
                                    put("content", itItem.externalSubContent)
                                },
                            )
                        }
                        if (itItem.subtitleDelayMs != 0L) {
                            put("subtitleDelayMs", itItem.subtitleDelayMs)
                        }
                    }
                    arr.put(itemObj)
                }
                put("items", arr)
                put("initialIndex", initialIndex.coerceIn(0, items.lastIndex))
            }
        }
        val resp = executeLanHttpRequest(
            host = relay.host,
            port = relay.port,
            method = "POST",
            path = "/api/cast/start",
            jsonBody = payload.toString(),
            connectTimeoutMs = 2500,
            readTimeoutMs = 8000,
        ) ?: return null
        return parseCastStatus(resp.bodyText)
    }

    fun getPcCastStatus(relay: DiscoveredRelay): CastStatus? {
        val resp = executeLanHttpRequest(
            host = relay.host,
            port = relay.port,
            method = "GET",
            path = "/api/cast/status",
            connectTimeoutMs = 1500,
            readTimeoutMs = 2500,
        ) ?: return null
        if (resp.statusCode != 200) return null
        return parseCastStatus(resp.bodyText)
    }

    fun sendPcCastCommand(
        relay: DiscoveredRelay,
        action: String,
        value: Any? = null,
    ): CastStatus? {
        val payload = JSONObject().apply {
            put("action", action)
            if (value != null) put("value", value)
        }
        val resp = executeLanHttpRequest(
            host = relay.host,
            port = relay.port,
            method = "POST",
            path = "/api/cast/command",
            jsonBody = payload.toString(),
            connectTimeoutMs = 1500,
            readTimeoutMs = 4000,
        ) ?: return null
        return parseCastStatus(resp.bodyText)
    }

    fun uploadCastSubtitle(
        relay: DiscoveredRelay,
        fileName: String,
        utf8Content: String,
        itemIndex: Int? = null,
        delayMs: Long? = null,
    ): CastStatus? {
        val payload = JSONObject().apply {
            put("filename", fileName.ifBlank { "external.srt" })
            put("content", utf8Content)
            if (itemIndex != null) put("index", itemIndex)
            if (delayMs != null) put("delayMs", delayMs)
        }
        val resp = executeLanHttpRequest(
            host = relay.host,
            port = relay.port,
            method = "POST",
            path = "/api/cast/subtitle",
            jsonBody = payload.toString(),
            connectTimeoutMs = 2000,
            readTimeoutMs = 6000,
        ) ?: return null
        return parseCastStatus(resp.bodyText)
    }

    fun stopPcCast(relay: DiscoveredRelay): CastStatus? {
        val resp = executeLanHttpRequest(
            host = relay.host,
            port = relay.port,
            method = "DELETE",
            path = "/api/cast",
            connectTimeoutMs = 1500,
            readTimeoutMs = 3500,
        ) ?: return null
        return parseCastStatus(resp.bodyText)
    }

    internal data class LanHttpResponse(
        val statusCode: Int,
        val headers: Map<String, String>,
        val bodyText: String,
    )

    private fun borrowKeepAliveSocket(host: String, port: Int): PooledLanSocket? {
        val key = "$host:$port"
        val now = System.currentTimeMillis()
        return keepAlivePoolLock.withLock {
            val q = keepAlivePool[key] ?: return@withLock null
            while (q.isNotEmpty()) {
                val cand = q.removeFirst()
                val stale = (now - cand.lastUsedMs) > KEEP_ALIVE_MAX_IDLE_MS
                if (!stale && !cand.socket.isClosed && cand.socket.isConnected && !cand.socket.isInputShutdown && !cand.socket.isOutputShutdown) {
                    return@withLock cand
                }
                runCatching { cand.socket.close() }
            }
            null
        }
    }

    private fun returnKeepAliveSocket(host: String, port: Int, pooled: PooledLanSocket) {
        val key = "$host:$port"
        pooled.lastUsedMs = System.currentTimeMillis()
        var evicted: PooledLanSocket? = null
        keepAlivePoolLock.withLock {
            val q = keepAlivePool.getOrPut(key) { ArrayDeque() }
            if (q.size >= KEEP_ALIVE_MAX_PER_HOST) {
                evicted = q.removeFirst()
            }
            q.addLast(pooled)
        }
        evicted?.let { runCatching { it.socket.close() } }
    }

    internal fun executeLanHttpRequest(
        host: String,
        port: Int,
        method: String,
        path: String,
        jsonBody: String? = null,
        connectTimeoutMs: Int = 2500,
        readTimeoutMs: Int = 10_000,
    ): LanHttpResponse? {
        if (!isPrivateLanHost(host)) return null
        val bodyBytes = jsonBody?.toByteArray(StandardCharsets.UTF_8) ?: ByteArray(0)
        val pin = activeAuthPin
        val reqHeadBytes = buildString {
            append("$method $path HTTP/1.1\r\n")
            append("Host: $host:$port\r\n")
            if (pin.isNotEmpty()) {
                append("X-Suzu-Pin: $pin\r\n")
            }
            if (jsonBody != null) {
                append("Content-Type: application/json; charset=utf-8\r\n")
                append("Content-Length: ${bodyBytes.size}\r\n")
            }
            append("Connection: keep-alive\r\n\r\n")
        }.toByteArray(StandardCharsets.US_ASCII)

        // Coba 1x memakai socket Keep-Alive yang sudah terbuka, lalu fallback socket baru bila server sudah menutup
        for (attempt in 0..1) {
            val reused = if (attempt == 0) borrowKeepAliveSocket(host, port) else null
            var pooled: PooledLanSocket? = reused
            var shouldReturn = false
            try {
                if (pooled == null) {
                    val sock = Socket().apply {
                        tcpNoDelay = true
                        keepAlive = true
                    }
                    sock.connect(InetSocketAddress(host, port), connectTimeoutMs)
                    pooled = PooledLanSocket(
                        socket = sock,
                        input = BufferedInputStream(sock.getInputStream()),
                        output = sock.getOutputStream(),
                        lastUsedMs = System.currentTimeMillis(),
                    )
                }
                pooled.socket.soTimeout = readTimeoutMs
                pooled.output.write(reqHeadBytes)
                if (bodyBytes.isNotEmpty()) {
                    pooled.output.write(bodyBytes)
                }
                pooled.output.flush()

                val statusLine = readAsciiLine(pooled.input)
                if (statusLine == null) {
                    runCatching { pooled.socket.close() }
                    if (reused != null) continue
                    return null
                }
                val statusCode = statusLine.split(' ').getOrNull(1)?.toIntOrNull() ?: return null
                val headers = linkedMapOf<String, String>()
                while (true) {
                    val line = readAsciiLine(pooled.input) ?: break
                    if (line.isEmpty()) break
                    val colon = line.indexOf(':')
                    if (colon > 0) {
                        headers[line.substring(0, colon).trim().lowercase()] = line.substring(colon + 1).trim()
                    }
                }
                val contentLen = headers["content-length"]?.toIntOrNull()
                val bodyOut = ByteArrayOutputStream()
                val buf = ByteArray(8192)
                var remaining = contentLen ?: Int.MAX_VALUE
                while (remaining > 0) {
                    val toRead = minOf(buf.size, remaining)
                    val n = pooled.input.read(buf, 0, toRead)
                    if (n <= 0) break
                    bodyOut.write(buf, 0, n)
                    if (contentLen != null) remaining -= n
                }
                val connHdr = headers["connection"]?.lowercase().orEmpty()
                shouldReturn = (contentLen != null && remaining == 0 && !connHdr.contains("close"))
                if (shouldReturn) {
                    returnKeepAliveSocket(host, port, pooled)
                } else {
                    runCatching { pooled.socket.close() }
                }
                return LanHttpResponse(
                    statusCode = statusCode,
                    headers = headers,
                    bodyText = bodyOut.toString("UTF-8"),
                )
            } catch (_: Exception) {
                pooled?.let { runCatching { it.socket.close() } }
                if (reused != null && attempt == 0) continue
                return null
            }
        }
        return null
    }

    internal fun readAsciiLine(input: InputStream): String? {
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
}

/**
 * Memantau kecepatan unduh upstream PC Relay dan mendeteksi bila internet PC terlalu lambat
 * setelah masa warmup awal, sehingga UI dapat menawarkan peralihan cepat ke buffering HP.
 */
internal class SlowRelaySpeedMonitor(
    private val warmupMs: Long = 6_000L,
    private val windowMs: Long = 8_000L,
    private val slowThresholdBytesPerSec: Long = 150L * 1024L,
    private val recoveryThresholdBytesPerSec: Long = 300L * 1024L,
    startNowMs: Long = System.currentTimeMillis(),
) {
    data class SpeedSample(val speedBytesPerSec: Long, val isSlow: Boolean)

    private val createdAtMs: Long = startNowMs
    private var windowStartMs: Long = startNowMs
    private var windowStartBytes: Long = 0L
    private var lastSpeedBytesPerSec: Long = 0L
    private var isSlow: Boolean = false

    @Synchronized
    fun record(totalBytesProgress: Long, isCompleted: Boolean, nowMs: Long = System.currentTimeMillis()): SpeedSample {
        if (isCompleted) {
            isSlow = false
            return SpeedSample(speedBytesPerSec = lastSpeedBytesPerSec, isSlow = false)
        }
        val elapsedSinceStart = nowMs - createdAtMs
        if (elapsedSinceStart < warmupMs) {
            windowStartMs = nowMs
            windowStartBytes = totalBytesProgress
            return SpeedSample(speedBytesPerSec = 0L, isSlow = false)
        }
        val dt = nowMs - windowStartMs
        if (dt >= 1_500L) {
            val deltaBytes = (totalBytesProgress - windowStartBytes).coerceAtLeast(0L)
            lastSpeedBytesPerSec = (deltaBytes * 1000L) / dt
            if (dt >= windowMs) {
                isSlow = when {
                    lastSpeedBytesPerSec < slowThresholdBytesPerSec -> true
                    lastSpeedBytesPerSec >= recoveryThresholdBytesPerSec -> false
                    else -> isSlow
                }
                windowStartMs = nowMs
                windowStartBytes = totalBytesProgress
            }
        }
        return SpeedSample(speedBytesPerSec = lastSpeedBytesPerSec, isSlow = isSlow)
    }
}

/**
 * Sesi streaming RAR yang mengalihkan unduhan multi-thread & ekstraksi ke
 * PC/Laptop Companion Relay di Wi-Fi lokal, lalu mengalirkan potongan video ke
 * [LocalZipStreamServer] secara transparan untuk ExoPlayer.
 */
class PcRelayRollingSession(
    override val token: String,
    private val relay: RarRelayClient.DiscoveredRelay,
    private val entryName: String,
    override val expectedSize: Long,
    private val remoteUrl: String,
    private val headers: Map<String, String>,
    private val headerOffset: Long,
    private val dataOffset: Long,
    private val compressedSize: Long,
    private val isSolidArchive: Boolean,
    private val producerExecutor: ExecutorService,
    private val localMirrorCacheDir: File? = null,
    private val onProgressUpdate: (writtenBytes: Long, totalBytes: Long, downloadedBytes: Long, error: String?) -> Unit,
    private val onSpeedUpdate: ((speedBytesPerSec: Long, isSlowPc: Boolean) -> Unit)? = null,
) : RarStreamSessionHandle {

    private val lock = ReentrantLock()
    private val readyCondition = lock.newCondition()
    private val mirrorCondition = lock.newCondition()
    private val started = AtomicBoolean(false)
    private val cancelled = AtomicBoolean(false)
    private val activeSockets = ConcurrentHashMap.newKeySet<Socket>()
    private val clusterIndex = MkvProgressiveClusterIndex()
    private val speedMonitor = SlowRelaySpeedMonitor()

    private val mirrorFile: File? = localMirrorCacheDir?.let { root ->
        val dir = File(root, "rar_stream")
        if (!dir.exists()) dir.mkdirs()
        val safetyMargin = 96L * 1024L * 1024L
        val hasSpace = expectedSize <= 0L || dir.usableSpace <= 0L || dir.usableSpace >= expectedSize + safetyMargin
        if (hasSpace) File(dir, "pc_${token}.tmp") else null
    }

    @Volatile
    private var localMirroredBytes: Long = 0L

    @Volatile
    private var localMirrorCompleted: Boolean = false

    @Volatile
    private var localMirrorFailed: Boolean = false

    @Volatile
    private var mirrorPullFuture: Future<*>? = null

    @Volatile
    private var remoteTotalBytes: Long = expectedSize

    @Volatile
    private var fetchedClusterCount: Int = 0

    @Volatile
    private var remoteSessionId: String? = null

    @Volatile
    private var completed: Boolean = false

    @Volatile
    private var errorMessage: String? = null

    @Volatile
    private var pollFuture: Future<*>? = null

    fun isLocalMirrorCompleted(): Boolean = localMirrorCompleted

    fun getLocalMirroredBytes(): Long = localMirroredBytes

    override fun getCompletedLocalCacheFile(): File? {
        val f = mirrorFile ?: return null
        return if (localMirrorCompleted && !cancelled.get() && f.exists() && f.length() > 0L) f else null
    }

    private fun buildCreateSessionPayload(): String {
        return JSONObject().apply {
            put("token", token)
            put("remoteUrl", remoteUrl)
            put("entryName", entryName)
            put("expectedSize", expectedSize)
            put("headerOffset", headerOffset)
            put("dataOffset", dataOffset)
            put("compressedSize", compressedSize)
            put("isSolid", isSolidArchive)
            val hObj = JSONObject()
            headers.forEach { (k, v) -> hObj.put(k, v) }
            put("headers", hObj)
        }.toString()
    }

    private fun ingestClusterUpdate(pObj: JSONObject) {
        if (pObj.has("clusterIndexSupported")) {
            clusterIndex.markRemoteSupported(pObj.optBoolean("clusterIndexSupported", false))
        }
        val arr = pObj.optJSONArray("clusters") ?: return
        if (arr.length() <= 0) return
        val pairs = ArrayList<Pair<Long, Long>>(arr.length())
        for (i in 0 until arr.length()) {
            val item = arr.optJSONArray(i) ?: continue
            if (item.length() >= 2) {
                val timeMs = item.optLong(0, -1L)
                val offset = item.optLong(1, -1L)
                if (timeMs >= 0L && offset >= 0L) {
                    pairs.add(timeMs to offset)
                }
            }
        }
        if (pairs.isNotEmpty()) {
            clusterIndex.appendClustersMs(pairs)
            fetchedClusterCount += pairs.size
        }
    }

    override fun ensureStarted() {
        if (!started.compareAndSet(false, true)) return
        if (cancelled.get()) return
        onProgressUpdate(0L, expectedSize, 0L, null)
        pollFuture = producerExecutor.submit { runRelayLifecycle() }
    }

    fun getRelayAndSessionId(): Pair<RarRelayClient.DiscoveredRelay, String>? {
        val sid = lock.withLock { remoteSessionId } ?: awaitSessionId()
        if (sid.isNullOrBlank()) return null
        return relay to sid
    }

    private fun runRelayLifecycle() {
        try {
            val payload = buildCreateSessionPayload()
            val createResp = RarRelayClient.executeLanHttpRequest(
                host = relay.host,
                port = relay.port,
                method = "POST",
                path = "/api/session",
                jsonBody = payload,
                connectTimeoutMs = 3000,
                readTimeoutMs = 15_000,
            )
            if (createResp == null || createResp.statusCode !in 200..299) {
                RarRelayClient.invalidateCache()
                val msg = AppStrings.get(R.string.err_rar_relay_connect_failed, "Failed to connect to PC Relay (%s)", relay.hostName)
                failSession(msg)
                return
            }

            val obj = JSONObject(createResp.bodyText)
            val sid = with(RarRelayClient) { obj.optNonNullString("sessionId") }
            if (sid == null) {
                val createErr = with(RarRelayClient) { obj.optNonNullString("error") }
                failSession(createErr ?: AppStrings.get(R.string.err_rar_relay_invalid_session, "PC Relay returned an invalid session"))
                return
            }
            ingestClusterUpdate(obj)

            lock.withLock {
                remoteSessionId = sid
                readyCondition.signalAll()
            }

            if (mirrorFile != null && !cancelled.get()) {
                mirrorPullFuture = producerExecutor.submit { runLocalMirrorPull(sid, mirrorFile) }
            }

            var consecutivePollFailures = 0
            var reportedCompleted = false
            while (!cancelled.get()) {
                val activeSid = remoteSessionId ?: sid
                val querySuffix = if (!reportedCompleted || clusterIndex.isSupported()) {
                    "?fromCluster=$fetchedClusterCount"
                } else {
                    ""
                }
                val progResp = RarRelayClient.executeLanHttpRequest(
                    host = relay.host,
                    port = relay.port,
                    method = "GET",
                    path = "/api/progress/$activeSid$querySuffix",
                    connectTimeoutMs = 2500,
                    readTimeoutMs = 5000,
                )
                if (progResp == null || progResp.statusCode !in 200..299) {
                    if (localMirrorCompleted) {
                        // File 100% sudah tertarik ke cache lokal HP -> kebal putus Wi-Fi / PC mati!
                        return
                    }
                    if (progResp?.statusCode == 404) {
                        // Sesi di PC hilang (misal PC restart / relay di-restart): tandai gagal agar retry membuat sesi baru
                        RarRelayClient.invalidateCache()
                        failSession(AppStrings.get(R.string.err_rar_relay_session_expired, "Session on PC Relay (%s) ended, tap Retry", relay.hostName))
                        return
                    }
                    consecutivePollFailures++
                    if (consecutivePollFailures >= 20) {
                        RarRelayClient.invalidateCache()
                        failSession(AppStrings.get(R.string.err_rar_relay_disconnected, "Connection to PC Relay (%s) was lost", relay.hostName))
                        return
                    }
                    val backoffMs = if (reportedCompleted) 5_000L else minOf(2_000L, 500L + consecutivePollFailures * 100L)
                    Thread.sleep(backoffMs)
                    continue
                }
                consecutivePollFailures = 0

                val pObj = JSONObject(progResp.bodyText)
                ingestClusterUpdate(pObj)
                val written = pObj.optLong("writtenBytes", 0L)
                val total = pObj.optLong("totalBytes", expectedSize).coerceAtLeast(expectedSize)
                remoteTotalBytes = maxOf(remoteTotalBytes, total)
                val downloaded = pObj.optLong("downloadedBytes", 0L)
                val isDone = pObj.optBoolean("completed", false)
                val err = with(RarRelayClient) { pObj.optNonNullString("error") }

                if (err != null) {
                    failSession(err)
                    return
                }

                if (isDone) {
                    if (!reportedCompleted) {
                        reportedCompleted = true
                        val finalTotal = maxOf(total, written)
                        remoteTotalBytes = finalTotal
                        lock.withLock {
                            completed = true
                            readyCondition.signalAll()
                            mirrorCondition.signalAll()
                        }
                        val sample = speedMonitor.record(maxOf(downloaded, written), isCompleted = true)
                        onSpeedUpdate?.invoke(sample.speedBytesPerSec, false)
                        onProgressUpdate(written, finalTotal, downloaded, null)
                    }
                    if (localMirrorCompleted) {
                        // PC sudah 100% dan cache lokal HP juga sudah 100% -> tidak perlu heartbeat LAN lagi!
                        return
                    }
                    // Tetap kirim heartbeat ringan setiap 45 dtk setelah 100% agar PC Relay
                    // (termasuk versi lama) tidak menghapus sesi saat pengguna menonton/jeda lama.
                    Thread.sleep(45_000L)
                    continue
                }
                val sample = speedMonitor.record(maxOf(downloaded, written), isCompleted = false)
                onSpeedUpdate?.invoke(sample.speedBytesPerSec, sample.isSlow)
                onProgressUpdate(written, total, downloaded, null)
                Thread.sleep(350L)
            }
        } catch (_: InterruptedException) {
            // Dibatalkan
        } catch (t: Throwable) {
            if (!cancelled.get()) {
                failSession(t.message ?: "Error pada PC Relay (${relay.hostName})")
            }
        }
    }

    private fun runLocalMirrorPull(initialSid: String, targetFile: File) {
        var activeSid = initialSid
        var pos = 0L
        var retryAttempt = 0
        val maxRetries = 10
        val buf = ByteArray(128 * 1024)
        var raf: RandomAccessFile? = null
        try {
            targetFile.parentFile?.let { if (!it.exists()) it.mkdirs() }
            raf = RandomAccessFile(targetFile, "rw")
            raf.setLength(0L)

            while (!cancelled.get()) {
                val targetTotal = maxOf(remoteTotalBytes, expectedSize)
                if (targetTotal > 0L && pos >= targetTotal && completed) {
                    break
                }
                val endByte = if (targetTotal > 0L) targetTotal - 1L else Long.MAX_VALUE
                if (pos > endByte) break

                var sock: Socket? = null
                var bytesThisRound = 0L
                var statusCode = -1
                try {
                    sock = Socket().apply {
                        keepAlive = true
                        tcpNoDelay = true
                    }
                    activeSockets.add(sock)
                    sock.connect(InetSocketAddress(relay.host, relay.port), 5000)
                    sock.soTimeout = 15 * 60 * 1000

                    val rangeHeaderVal = if (endByte < Long.MAX_VALUE) "bytes=$pos-$endByte" else "bytes=$pos-"
                    val reqHead = buildString {
                        append("GET /api/stream/$activeSid HTTP/1.1\r\n")
                        append("Host: ${relay.host}:${relay.port}\r\n")
                        val pin = RarRelayClient.getAuthPin()
                        if (pin.isNotEmpty()) append("X-Suzu-Pin: $pin\r\n")
                        append("Range: $rangeHeaderVal\r\n")
                        append("Connection: close\r\n\r\n")
                    }
                    val sockOut = sock.getOutputStream()
                    sockOut.write(reqHead.toByteArray(StandardCharsets.US_ASCII))
                    sockOut.flush()

                    val input = BufferedInputStream(sock.getInputStream(), 256 * 1024)
                    val statusLine = RarRelayClient.readAsciiLine(input)
                    statusCode = statusLine?.split(' ')?.getOrNull(1)?.toIntOrNull() ?: -1
                    var contentLength = if (endByte < Long.MAX_VALUE) endByte - pos + 1L else Long.MAX_VALUE
                    if (statusLine != null) {
                        while (true) {
                            val line = RarRelayClient.readAsciiLine(input) ?: break
                            if (line.isEmpty()) break
                            val colon = line.indexOf(':')
                            if (colon > 0 && line.substring(0, colon).trim().equals("Content-Length", ignoreCase = true)) {
                                line.substring(colon + 1).trim().toLongOrNull()?.let { contentLength = it }
                            }
                        }
                    }

                    if (statusCode == 206 || statusCode == 200) {
                        var remaining = contentLength
                        raf.seek(pos)
                        while (remaining > 0L && !cancelled.get()) {
                            val toRead = minOf(buf.size.toLong(), remaining).toInt()
                            val n = input.read(buf, 0, toRead)
                            if (n <= 0) break
                            raf.write(buf, 0, n)
                            pos += n
                            remaining -= n
                            bytesThisRound += n
                            lock.withLock {
                                localMirroredBytes = pos
                                mirrorCondition.signalAll()
                            }
                        }
                    }
                } catch (_: Exception) {
                    // Koneksi LAN terputus sesaat saat fast-pull -> lanjutkan dari pos
                } finally {
                    sock?.let {
                        activeSockets.remove(it)
                        try {
                            it.close()
                        } catch (_: Exception) {}
                    }
                }

                if (cancelled.get()) break
                val latestTotal = maxOf(remoteTotalBytes, expectedSize)
                if (completed && (latestTotal <= 0L || pos >= latestTotal)) {
                    break
                }
                activeSid = remoteSessionId ?: activeSid
                if (bytesThisRound > 0L) {
                    retryAttempt = 0
                } else {
                    retryAttempt++
                    if (retryAttempt > maxRetries) {
                        localMirrorFailed = true
                        break
                    }
                    Thread.sleep(minOf(2500L, 400L * retryAttempt))
                }
            }

            if (!cancelled.get() && !localMirrorFailed && pos > 0L) {
                lock.withLock {
                    localMirroredBytes = pos
                    localMirrorCompleted = true
                    mirrorCondition.signalAll()
                }
                if (clusterIndex.clusterCount() == 0) {
                    clusterIndex.scanFileUpTo(targetFile, pos)
                }
            } else {
                lock.withLock {
                    localMirrorFailed = true
                    mirrorCondition.signalAll()
                }
            }
        } catch (_: InterruptedException) {
            // Dibatalkan
        } catch (_: Throwable) {
            lock.withLock {
                localMirrorFailed = true
                mirrorCondition.signalAll()
            }
        } finally {
            try {
                raf?.close()
            } catch (_: Exception) {}
            if (cancelled.get() || localMirrorFailed) {
                try {
                    if (targetFile.exists()) targetFile.delete()
                } catch (_: Exception) {}
            }
        }
    }

    private fun failSession(message: String) {
        lock.withLock {
            errorMessage = message
            readyCondition.signalAll()
            mirrorCondition.signalAll()
        }
        if (!cancelled.get()) {
            onProgressUpdate(0L, expectedSize, 0L, message)
        }
    }

    fun getActiveRemoteSessionInfo(): Pair<RarRelayClient.DiscoveredRelay, String>? {
        val sid = lock.withLock { remoteSessionId } ?: return null
        return relay to sid
    }

    private fun awaitSessionId(): String? {
        lock.withLock {
            while (!cancelled.get()) {
                val sid = remoteSessionId
                if (sid != null) return sid
                if (errorMessage != null) return null
                readyCondition.await(200, TimeUnit.MILLISECONDS)
            }
            return null
        }
    }

    override fun streamSlice(start: Long, endInclusive: Long, output: OutputStream) {
        ensureStarted()
        if (cancelled.get() || start > endInclusive) return

        // Mode PC Fast-Pull: jika data sudah tertarik ke cache lokal HP, layani langsung dari storage HP!
        var currentPos = start
        val localMirror = mirrorFile
        if (localMirror != null && !localMirrorFailed) {
            val bufLocal = ByteArray(64 * 1024)
            var readerRaf: RandomAccessFile? = null
            try {
                while (currentPos <= endInclusive && !cancelled.get()) {
                    val avail = lock.withLock {
                        // Jika mirror lokal sudah selesai atau sedang menyusul dekat dengan currentPos (<= 4 MB), tunggu mirror lokal
                        while (!cancelled.get() && !localMirrorFailed && !localMirrorCompleted &&
                            localMirroredBytes <= currentPos &&
                            (currentPos - localMirroredBytes) <= 4L * 1024L * 1024L
                        ) {
                            mirrorCondition.await(150, TimeUnit.MILLISECONDS)
                        }
                        if (localMirrorCompleted || localMirroredBytes > currentPos) {
                            localMirroredBytes - 1L
                        } else {
                            -1L
                        }
                    }
                    if (avail < currentPos) {
                        // User seek jauh melampaui progres mirror lokal, atau mirror gagal -> lanjut via PC Relay LAN
                        break
                    }
                    if (readerRaf == null) {
                        if (!localMirror.exists()) break
                        readerRaf = RandomAccessFile(localMirror, "r")
                    }
                    readerRaf.seek(currentPos)
                    var rem = minOf(endInclusive, avail) - currentPos + 1L
                    var writeErr = false
                    while (rem > 0L && !cancelled.get()) {
                        val toRead = minOf(bufLocal.size.toLong(), rem).toInt()
                        val n = readerRaf.read(bufLocal, 0, toRead)
                        if (n <= 0) break
                        try {
                            output.write(bufLocal, 0, n)
                        } catch (_: Exception) {
                            writeErr = true
                            break
                        }
                        currentPos += n
                        rem -= n
                    }
                    if (writeErr) return
                    try {
                        output.flush()
                    } catch (_: Exception) {
                        return
                    }
                    if (localMirrorCompleted && currentPos > avail) {
                        return
                    }
                }
            } finally {
                try {
                    readerRaf?.close()
                } catch (_: Exception) {}
            }
            if (currentPos > endInclusive || cancelled.get()) return
        }

        var sid = awaitSessionId() ?: return
        if (cancelled.get() || currentPos > endInclusive) return

        var retryAttempt = 0
        val maxRetries = 10
        var recoveredFrom404 = false
        var activeHost = relay.host
        var activePort = relay.port
        val buf = ByteArray(64 * 1024)

        while (currentPos <= endInclusive && !cancelled.get()) {
            var sock: Socket? = null
            var bytesSentThisAttempt = 0L
            var statusCode = -1
            var downstreamClosed = false
            var upstreamErr: Exception? = null

            try {
                sock = Socket().apply {
                    keepAlive = true
                    tcpNoDelay = true
                }
                activeSockets.add(sock)
                sock.connect(InetSocketAddress(activeHost, activePort), 5000)
                sock.soTimeout = 15 * 60 * 1000 // 15 menit mengikuti localProxyClient

                val reqHead = buildString {
                    append("GET /api/stream/$sid HTTP/1.1\r\n")
                    append("Host: $activeHost:$activePort\r\n")
                    val pin = RarRelayClient.getAuthPin()
                    if (pin.isNotEmpty()) append("X-Suzu-Pin: $pin\r\n")
                    append("Range: bytes=$currentPos-$endInclusive\r\n")
                    append("Connection: close\r\n\r\n")
                }
                val sockOut = sock.getOutputStream()
                sockOut.write(reqHead.toByteArray(StandardCharsets.US_ASCII))
                sockOut.flush()

                val input = BufferedInputStream(sock.getInputStream(), 128 * 1024)
                val statusLine = RarRelayClient.readAsciiLine(input)
                statusCode = statusLine?.split(' ')?.getOrNull(1)?.toIntOrNull() ?: -1
                var contentLength = endInclusive - currentPos + 1L
                if (statusLine != null) {
                    while (true) {
                        val line = RarRelayClient.readAsciiLine(input) ?: break
                        if (line.isEmpty()) break
                        val colon = line.indexOf(':')
                        if (colon > 0 && line.substring(0, colon).trim().equals("Content-Length", ignoreCase = true)) {
                            line.substring(colon + 1).trim().toLongOrNull()?.let { contentLength = it }
                        }
                    }
                }

                if (statusCode == 206 || statusCode == 200) {
                    var remaining = minOf(contentLength, endInclusive - currentPos + 1L)
                    while (remaining > 0L && !cancelled.get()) {
                        val toRead = minOf(buf.size.toLong(), remaining).toInt()
                        val n = input.read(buf, 0, toRead)
                        if (n <= 0) break
                        try {
                            output.write(buf, 0, n)
                        } catch (_: Exception) {
                            downstreamClosed = true
                            break
                        }
                        currentPos += n
                        remaining -= n
                        bytesSentThisAttempt += n
                    }
                    if (!downstreamClosed && bytesSentThisAttempt > 0L) {
                        try {
                            output.flush()
                        } catch (_: Exception) {
                            downstreamClosed = true
                        }
                    }
                }
            } catch (e: Exception) {
                upstreamErr = e
            } finally {
                sock?.let {
                    activeSockets.remove(it)
                    try {
                        it.close()
                    } catch (_: Exception) {}
                }
            }

            if (downstreamClosed || cancelled.get() || currentPos > endInclusive) {
                break
            }

            if (statusCode == 404 && !recoveredFrom404) {
                recoveredFrom404 = true
                // Sesi di PC hilang (misal idle/restart): coba buat ulang sesi secara transparan
                val recreate = RarRelayClient.executeLanHttpRequest(
                    host = activeHost,
                    port = activePort,
                    method = "POST",
                    path = "/api/session",
                    jsonBody = buildCreateSessionPayload(),
                    connectTimeoutMs = 3000,
                    readTimeoutMs = 10_000,
                )
                val newSid = recreate?.takeIf { it.statusCode in 200..299 }?.let { resp ->
                    try {
                        val obj = JSONObject(resp.bodyText)
                        with(RarRelayClient) { obj.optNonNullString("sessionId") }
                    } catch (_: Exception) {
                        null
                    }
                }
                if (newSid != null) {
                    lock.withLock { remoteSessionId = newSid }
                    sid = newSid
                    retryAttempt = 0
                    continue
                } else {
                    RarRelayClient.invalidateCache()
                    failSession("Sesi PC Relay (${relay.hostName}) berakhir")
                    break
                }
            }

            if (bytesSentThisAttempt > 0L) {
                retryAttempt = 0
            } else {
                retryAttempt++
            }
            if (retryAttempt == 2) {
                // Jika koneksi gagal 2x berturut-turut, cek ulang UDP LAN barangkali IP PC berubah
                RarRelayClient.discoverOnLan(timeoutMs = 600)?.let { fresh ->
                    activeHost = fresh.host
                    activePort = fresh.port
                }
            }
            if (retryAttempt > maxRetries) {
                try {
                    android.util.Log.w(
                        "RarRelay",
                        "streamSlice exhausted retries at pos=$currentPos/$endInclusive status=$statusCode err=${upstreamErr?.message}",
                    )
                } catch (_: Throwable) {}
                break
            }
            try {
                val delayMs = minOf(3000L, 400L * (retryAttempt + 1))
                Thread.sleep(delayMs)
            } catch (_: InterruptedException) {
                break
            }
        }
    }

    override fun findClusterSeekPoints(
        targetTimeUs: Long,
    ): Pair<MkvProgressiveClusterIndex.ClusterPoint, MkvProgressiveClusterIndex.ClusterPoint>? {
        return clusterIndex.findSeekPoints(targetTimeUs)
    }

    override fun getMaxIndexedTimeUs(): Long = clusterIndex.maxIndexedTimeUs()

    override fun supportsProgressiveClusterSeek(): Boolean = clusterIndex.isSupported()

    override fun cancel() {
        if (!cancelled.compareAndSet(false, true)) return
        val sid = remoteSessionId
        lock.withLock {
            errorMessage = AppStrings.get(R.string.err_status_cancelled, "Cancelled")
            readyCondition.signalAll()
            mirrorCondition.signalAll()
        }
        pollFuture?.cancel(true)
        mirrorPullFuture?.cancel(true)
        activeSockets.toList().forEach { sock ->
            try {
                sock.close()
            } catch (_: Exception) {}
        }
        activeSockets.clear()
        mirrorFile?.let { f ->
            try {
                if (f.exists()) f.delete()
            } catch (_: Exception) {}
        }
        if (sid != null) {
            producerExecutor.execute {
                RarRelayClient.executeLanHttpRequest(
                    host = relay.host,
                    port = relay.port,
                    method = "DELETE",
                    path = "/api/session/$sid",
                    connectTimeoutMs = 1500,
                    readTimeoutMs = 2000,
                )
            }
        }
    }

    override fun isCompleted(): Boolean = completed || localMirrorCompleted

    override fun isCancelledOrFailed(): Boolean = cancelled.get() || (errorMessage != null && !localMirrorCompleted)
}
