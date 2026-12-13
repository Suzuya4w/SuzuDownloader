package com.suzu.downloader.data.network

import android.content.Context
import android.net.Uri
import androidx.media3.common.C
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.HttpDataSource
import androidx.media3.datasource.TransferListener
import androidx.media3.datasource.okhttp.OkHttpDataSource
import com.suzu.downloader.data.preferences.UserPreferencesRepository
import okhttp3.OkHttpClient
import org.json.JSONObject
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

/**
 * DataSource.Factory kustom berbasis OkHttpClient dengan integrasi Dual-Network (Wi-Fi + Seluler).
 * Mengimplementasikan Smart Buffer Boost:
 * - Membaca sisa durasi buffer video dari AtomicLong (thread-safe, tanpa memanggil ExoPlayer di DataSource thread).
 * - Menggunakan cellularClient saat durasi buffer kritis (< 5000 ms) untuk mencegah video buffering.
 * - Mengirim header per-item (Referer, Cookie, User-Agent) untuk setiap episode playlist secara independen.
 * - Graceful Fallback: Jika seluler gagal/403 IP-lock, otomatis fallback ke Wi-Fi dan matikan boost untuk sesi tersebut.
 */
class DualNetworkDataSourceFactory(
    private val wifiClient: OkHttpClient,
    @Volatile var cellularClient: OkHttpClient? = null,
    val bufferedDurationMs: AtomicLong = AtomicLong(0L),
    initialHeadersMap: Map<String, Map<String, String>> = emptyMap(),
) : DataSource.Factory {

    private val perUrlHeaders = ConcurrentHashMap<String, Map<String, String>>(initialHeadersMap)
    private val lastActiveState = java.util.concurrent.atomic.AtomicReference<Pair<String, Map<String, String>>>("" to emptyMap())
    val isBoostDisabled = AtomicBoolean(false)

    // Client khusus proxy lokal (127.0.0.1) terisolasi penuh (tanpa Proxy/DoH/RetryInterceptor dari wifiClient)
    // dengan readTimeout panjang agar rolling cache RAR tidak putus di tengah dekompresi
    private val localProxyClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .proxy(java.net.Proxy.NO_PROXY)
            .connectTimeout(5L, TimeUnit.SECONDS)
            .readTimeout(15L, TimeUnit.MINUTES)
            .writeTimeout(60L, TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
            .build()
    }

    fun attachCellularClient(client: OkHttpClient?) {
        this.cellularClient = client
    }

    fun setHeadersForUrl(url: String, headers: Map<String, String>) {
        if (headers.isNotEmpty()) {
            perUrlHeaders[url] = headers
        }
    }

    fun addHeadersMap(map: Map<String, Map<String, String>>) {
        perUrlHeaders.putAll(map)
    }

    fun findHeadersForUrl(url: String): Map<String, String> = Companion.findHeadersForUrl(perUrlHeaders, url)

    internal fun resolvePlaybackHeaders(url: String): Map<String, String> {
        val targetHost = extractHost(url)
        val direct = findHeadersForUrl(url)
        if (direct.isNotEmpty()) {
            lastActiveState.set(targetHost to direct)
            return direct
        }
        // Fallback lintas-host untuk segmen HLS/DASH, AES key, dan redirect CDN (302 ke edge node lain)
        val (snapHost, snapHeaders) = lastActiveState.get()
        val fallback = snapHeaders.ifEmpty {
            perUrlHeaders.values.firstOrNull().orEmpty()
        }
        if (fallback.isEmpty()) return emptyMap()
        val effectiveLastHost = snapHost.ifBlank {
            perUrlHeaders.keys.firstOrNull()?.let { extractHost(it) }.orEmpty()
        }
        val sameSite = isSameSiteOrSubdomain(targetHost, effectiveLastHost)
        return if (sameSite) {
            fallback
        } else {
            // Jangan bocorkan Cookie ke domain yang benar-benar berbeda, namun pertahankan Referer, Origin, dan User-Agent
            fallback.filterKeys { !it.equals("Cookie", ignoreCase = true) }
        }
    }

    internal fun cacheRepairedHeaders(url: String, repaired: Map<String, String>) {
        if (repaired.isNotEmpty()) {
            perUrlHeaders[url] = repaired
            val host = extractHost(url)
            if (host.isNotBlank()) {
                lastActiveState.set(host to repaired)
            }
        }
    }

    override fun createDataSource(): DataSource {
        return DualNetworkDataSource(
            wifiClient = wifiClient,
            localProxyClient = localProxyClient,
            getCellularClient = { cellularClient },
            bufferedDurationMs = bufferedDurationMs,
            isBoostDisabled = isBoostDisabled,
            findHeaders = ::resolvePlaybackHeaders,
            onHeadersRepaired = ::cacheRepairedHeaders,
        )
    }

    companion object {
        fun findHeadersForUrl(
            perUrlHeaders: Map<String, Map<String, String>>,
            url: String,
        ): Map<String, String> {
            // 1. Pencocokan langsung (exact match)
            perUrlHeaders[url]?.let { return it }

            val cleanTargetUrl = url.substringBefore('?')

            // 2. Pencocokan prefiks direktori/base URL (untuk segmen HLS/DASH)
            for ((mediaUrl, headers) in perUrlHeaders) {
                val cleanMediaUrl = mediaUrl.substringBefore('?')
                val baseDir = cleanMediaUrl.substringBeforeLast('/')
                val afterScheme = baseDir.substringAfter("://", "")
                val hasSubPath = afterScheme.contains('/')
                if (hasSubPath && cleanTargetUrl.startsWith(baseDir)) {
                    return headers
                }
            }

            // 3. Pencocokan host fallback
            val host = extractHost(url)
            if (host.isNotBlank()) {
                for ((mediaUrl, headers) in perUrlHeaders) {
                    val mediaHost = extractHost(mediaUrl)
                    if (host.equals(mediaHost, ignoreCase = true)) {
                        return headers
                    }
                }
            }
            return emptyMap()
        }

        private fun extractHost(urlString: String): String {
            val afterScheme = urlString.substringAfter("://", "")
            if (afterScheme.isBlank()) return ""
            return afterScheme.substringBefore('/').substringBefore(':')
        }

        private fun isSameSiteOrSubdomain(hostA: String, hostB: String): Boolean {
            if (hostA.isBlank() || hostB.isBlank()) return false
            if (hostA.equals(hostB, ignoreCase = true)) return true
            val partsA = hostA.lowercase().split('.')
            val partsB = hostB.lowercase().split('.')
            if (partsA.size < 2 || partsB.size < 2) return false
            val baseA = "${partsA[partsA.size - 2]}.${partsA.last()}"
            val baseB = "${partsB[partsB.size - 2]}.${partsB.last()}"
            return baseA == baseB
        }

        fun parseHeadersJson(jsonStr: String?): Map<String, String> {
            if (jsonStr.isNullOrBlank() || jsonStr == "{}") return emptyMap()
            return try {
                val obj = JSONObject(jsonStr)
                val map = mutableMapOf<String, String>()
                val keys = obj.keys()
                while (keys.hasNext()) {
                    val key = keys.next()
                    map[key] = obj.optString(key)
                }
                map
            } catch (_: Exception) {
                emptyMap()
            }
        }

        /**
         * Membangun DualNetworkDataSourceFactory beserta akuisisi socket seluler secara aman.
         */
        suspend fun create(
            context: Context,
            bufferedDurationMs: AtomicLong = AtomicLong(0L),
            initialHeadersMap: Map<String, Map<String, String>> = emptyMap(),
        ): Pair<DualNetworkDataSourceFactory, BoundNetworks?> {
            val isDualEnabled = UserPreferencesRepository.isExperimentalDualNetworkSync(context)
            val boundNetworks = if (isDualEnabled) {
                DualNetworkBinder.acquireWifiAndCellular(context)
            } else null

            val wifiClient = NetworkClientProvider.defaultClient
            val cellularClient = boundNetworks?.let {
                NetworkClientProvider.buildBoundDownloadClient(it.cellularNetwork)
            }

            val factory = DualNetworkDataSourceFactory(
                wifiClient = wifiClient,
                cellularClient = cellularClient,
                bufferedDurationMs = bufferedDurationMs,
                initialHeadersMap = initialHeadersMap,
            )

            return Pair(factory, boundNetworks)
        }
    }
}

private class DualNetworkDataSource(
    private val wifiClient: OkHttpClient,
    private val localProxyClient: OkHttpClient,
    private val getCellularClient: () -> OkHttpClient?,
    private val bufferedDurationMs: AtomicLong,
    private val isBoostDisabled: AtomicBoolean,
    private val findHeaders: (String) -> Map<String, String>,
    private val onHeadersRepaired: (String, Map<String, String>) -> Unit = { _, _ -> },
) : DataSource {

    private val transferListeners = mutableListOf<TransferListener>()
    private var activeDelegate: DataSource? = null
    private var isUsingCellular: Boolean = false

    override fun addTransferListener(transferListener: TransferListener) {
        transferListeners.add(transferListener)
        activeDelegate?.addTransferListener(transferListener)
    }

    override fun open(dataSpec: DataSpec): Long {
        val url = dataSpec.uri.toString()
        val host = dataSpec.uri.host.orEmpty()
        if (host == "127.0.0.1" || host.equals("localhost", ignoreCase = true)) {
            val localSource = OkHttpDataSource.Factory(localProxyClient).createDataSource()
            transferListeners.forEach { localSource.addTransferListener(it) }
            val bytes = localSource.open(dataSpec)
            activeDelegate = localSource
            isUsingCellular = false
            return bytes
        }

        val customHeaders = sanitizeStreamHeaders(findHeaders(url))
        val customUserAgent = customHeaders.entries
            .firstOrNull { it.key.equals("User-Agent", ignoreCase = true) }
            ?.value

        val effectiveDataSpec = buildDataSpecWithHeaders(dataSpec, customHeaders)

        val buffer = bufferedDurationMs.get()
        val cellClient = getCellularClient()
        val canBoost = cellClient != null && !isBoostDisabled.get() && buffer < 5000L
        var cellularFailedWith403 = false

        if (canBoost) {
            val nonNullCellClient = cellClient!!
            val cellSource = OkHttpDataSource.Factory(nonNullCellClient)
                .apply { if (!customUserAgent.isNullOrBlank()) setUserAgent(customUserAgent) }
                .createDataSource()
            transferListeners.forEach { cellSource.addTransferListener(it) }

            try {
                val bytes = cellSource.open(effectiveDataSpec)
                activeDelegate = cellSource
                isUsingCellular = true
                return bytes
            } catch (cellErr: Exception) {
                // Jangan langsung matikan boost jika 403 disebabkan header Origin/Referer yang juga ditolak Wi-Fi
                val isHttp403 = cellErr is HttpDataSource.InvalidResponseCodeException && cellErr.responseCode == 403
                if (isHttp403 && customHeaders.isNotEmpty()) {
                    cellularFailedWith403 = true
                } else {
                    isBoostDisabled.set(true)
                }
                try {
                    cellSource.close()
                } catch (_: Exception) {}
            }
        }

        val wifiFactory = OkHttpDataSource.Factory(wifiClient)
            .apply { if (!customUserAgent.isNullOrBlank()) setUserAgent(customUserAgent) }

        fun openWithWifi(spec: DataSpec): Long {
            val wifiSource = wifiFactory.createDataSource()
            transferListeners.forEach { wifiSource.addTransferListener(it) }
            return try {
                val bytes = wifiSource.open(spec)
                activeDelegate = wifiSource
                isUsingCellular = false
                bytes
            } catch (e: Exception) {
                try { wifiSource.close() } catch (_: Exception) {}
                throw e
            }
        }

        return try {
            val bytes = openWithWifi(effectiveDataSpec)
            if (cellularFailedWith403) {
                // Wi-Fi berhasil dengan header identik, artinya CDN mengunci token ke IP Wi-Fi
                isBoostDisabled.set(true)
            }
            bytes
        } catch (firstErr: HttpDataSource.InvalidResponseCodeException) {
            if (firstErr.responseCode != 403 || customHeaders.isEmpty()) {
                throw firstErr
            }
            // Retry 403 #1: hapus header Origin (banyak CDN video menolak Origin pada GET langsung / mismatch Origin)
            val withoutOrigin = customHeaders.filterKeys { !it.equals("Origin", ignoreCase = true) }
            val hadOrigin = withoutOrigin.size != customHeaders.size
            if (hadOrigin) {
                try {
                    val bytes = openWithWifi(buildDataSpecWithHeaders(dataSpec, withoutOrigin))
                    onHeadersRepaired(url, withoutOrigin)
                    return bytes
                } catch (_: HttpDataSource.InvalidResponseCodeException) {
                    // Lanjut ke retry #2
                }
            }
            // Retry 403 #2: sederhanakan Referer menjadi origin saja (https://host/) karena beberapa CDN menolak path panjang
            val rawReferer = withoutOrigin.entries.firstOrNull { it.key.equals("Referer", ignoreCase = true) }?.value
            val originOnlyReferer = extractOriginReferer(rawReferer)
            if (originOnlyReferer != null && !originOnlyReferer.equals(rawReferer, ignoreCase = true)) {
                val simplified = withoutOrigin.toMutableMap().apply {
                    keys.removeAll { it.equals("Referer", ignoreCase = true) }
                    put("Referer", originOnlyReferer)
                }
                val bytes = openWithWifi(buildDataSpecWithHeaders(dataSpec, simplified))
                onHeadersRepaired(url, simplified)
                return bytes
            }
            throw firstErr
        }
    }

    private fun buildDataSpecWithHeaders(base: DataSpec, headers: Map<String, String>): DataSpec {
        if (headers.isEmpty()) return base
        val mergedHeaders = HashMap(base.httpRequestHeaders)
        headers.forEach { (k, v) ->
            if (!k.equals("User-Agent", ignoreCase = true) &&
                mergedHeaders.keys.none { it.equals(k, ignoreCase = true) }
            ) {
                mergedHeaders[k] = v
            }
        }
        return base.buildUpon().setHttpRequestHeaders(mergedHeaders).build()
    }

    private fun sanitizeStreamHeaders(headers: Map<String, String>): Map<String, String> {
        if (headers.isEmpty()) return emptyMap()
        val blocked = setOf(
            "range",
            "if-range",
            "if-none-match",
            "if-modified-since",
            "accept-encoding",
            "host",
            "connection",
            "content-length",
            "upgrade-insecure-requests",
            "sec-fetch-dest",
            "sec-fetch-mode",
            "sec-fetch-site",
            "sec-fetch-user",
        )
        val out = linkedMapOf<String, String>()
        headers.forEach { (k, v) ->
            val trimmed = v.trim()
            if (trimmed.isNotEmpty() && k.lowercase() !in blocked) {
                out[k] = trimmed
            }
        }
        return out
    }

    private fun extractOriginReferer(referer: String?): String? {
        if (referer.isNullOrBlank()) return null
        return try {
            val uri = java.net.URI(referer)
            if (uri.scheme.isNullOrBlank() || uri.host.isNullOrBlank()) return null
            val portPart = if (uri.port != -1 && uri.port != 80 && uri.port != 443) ":${uri.port}" else ""
            "${uri.scheme}://${uri.host}$portPart/"
        } catch (_: Exception) {
            null
        }
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        val delegate = activeDelegate ?: return C.RESULT_END_OF_INPUT
        return try {
            delegate.read(buffer, offset, length)
        } catch (e: Exception) {
            if (isUsingCellular) {
                isBoostDisabled.set(true)
            }
            throw e
        }
    }

    override fun getUri(): Uri? {
        return activeDelegate?.uri
    }

    override fun getResponseHeaders(): Map<String, List<String>> {
        return activeDelegate?.responseHeaders ?: emptyMap()
    }

    override fun close() {
        try {
            activeDelegate?.close()
        } finally {
            activeDelegate = null
            isUsingCellular = false
        }
    }
}
