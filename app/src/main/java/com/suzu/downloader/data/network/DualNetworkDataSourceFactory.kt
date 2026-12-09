package com.suzu.downloader.data.network

import android.content.Context
import android.net.Uri
import androidx.media3.common.C
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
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

    override fun createDataSource(): DataSource {
        return DualNetworkDataSource(
            wifiClient = wifiClient,
            localProxyClient = localProxyClient,
            getCellularClient = { cellularClient },
            bufferedDurationMs = bufferedDurationMs,
            isBoostDisabled = isBoostDisabled,
            findHeaders = ::findHeadersForUrl,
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

        val customHeaders = findHeaders(url)

        val effectiveDataSpec = if (customHeaders.isNotEmpty()) {
            val mergedHeaders = HashMap(dataSpec.httpRequestHeaders)
            customHeaders.forEach { (k, v) ->
                if (!mergedHeaders.containsKey(k)) {
                    mergedHeaders[k] = v
                }
            }
            dataSpec.buildUpon().setHttpRequestHeaders(mergedHeaders).build()
        } else {
            dataSpec
        }

        val buffer = bufferedDurationMs.get()
        val cellClient = getCellularClient()
        val canBoost = cellClient != null && !isBoostDisabled.get() && buffer < 5000L

        if (canBoost) {
            val nonNullCellClient = cellClient!!
            val cellSource = OkHttpDataSource.Factory(nonNullCellClient)
                .createDataSource()
            transferListeners.forEach { cellSource.addTransferListener(it) }

            try {
                val bytes = cellSource.open(effectiveDataSpec)
                activeDelegate = cellSource
                isUsingCellular = true
                return bytes
            } catch (_: Exception) {
                // Graceful Fallback: Jika seluler gagal atau HTTP 403 (CDN IP-lock), matikan boost & fallback ke Wi-Fi
                isBoostDisabled.set(true)
                try {
                    cellSource.close()
                } catch (_: Exception) {}
            }
        }

        val wifiSource = OkHttpDataSource.Factory(wifiClient)
            .createDataSource()
        transferListeners.forEach { wifiSource.addTransferListener(it) }
        val bytes = wifiSource.open(effectiveDataSpec)
        activeDelegate = wifiSource
        isUsingCellular = false
        return bytes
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
