package com.suzu.downloader.data.network

import com.suzu.downloader.data.model.AppProxyType
import com.suzu.downloader.data.model.DohMode
import com.suzu.downloader.data.model.NetworkConfig
import com.suzu.downloader.downloader.BandwidthLimiter
import okhttp3.Credentials
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.dnsoverhttps.DnsOverHttps
import java.net.Authenticator
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.PasswordAuthentication
import java.net.Proxy
import java.util.concurrent.TimeUnit

/**
 * Provider penyedia instance OkHttpClient tersentralisasi dengan konfigurasi interceptor,
 * timeout dinamis, penanganan sesi cookies, serta dukungan reaktif untuk:
 * 1. DNS-over-HTTPS (DoH) dengan bootstrap DNS hosts anti-ISP blocking.
 * 2. Proxy (HTTP / SOCKS5 / Tor / Orbot) dengan autentikasi ganda (OkHttp + java.net.Authenticator).
 * 3. Integrasi Global BandwidthLimiter (Speed Limiter).
 */
object NetworkClientProvider {

    val cookieJar = InMemoryCookieJar()

    @Volatile
    var currentConfig: NetworkConfig = NetworkConfig()
        private set

    @Volatile
    var defaultClient: OkHttpClient = buildClient(isDownload = false, currentConfig)
        private set

    @Volatile
    var browserClient: OkHttpClient = buildClient(isDownload = false, currentConfig, enableRetry = false, useCookieJar = false)
        private set

    @Volatile
    var downloadClient: OkHttpClient = buildClient(isDownload = true, currentConfig)
        private set

    /**
     * Memperbarui konfigurasi jaringan secara dinamis dari preferensi pengguna (DataStore).
     * Membangun ulang instance OkHttpClient dan memperbarui batas kecepatan secara instan.
     */
    fun applyConfig(config: NetworkConfig) {
        val oldClients = listOf(defaultClient, browserClient, downloadClient)
        currentConfig = config
        BandwidthLimiter.global.maxBytesPerSecond = config.speedLimitBytesPerSec
        configureGlobalSocksAuthenticator(config)
        defaultClient = buildClient(isDownload = false, config)
        browserClient = buildClient(isDownload = false, config, enableRetry = false, useCookieJar = false)
        downloadClient = buildClient(isDownload = true, config)

        oldClients.forEach { old ->
            try {
                old.connectionPool.evictAll()
                old.dispatcher.executorService.shutdown()
            } catch (_: Exception) {}
        }
    }

    private fun configureGlobalSocksAuthenticator(config: NetworkConfig) {
        val useSocksAuth = config.proxyType == AppProxyType.SOCKS5 &&
            config.proxyHost.isNotBlank() &&
            config.proxyAuthEnabled &&
            config.proxyUsername.isNotBlank()
        if (useSocksAuth) {
            Authenticator.setDefault(object : Authenticator() {
                override fun getPasswordAuthentication(): PasswordAuthentication? {
                    val hostMatches = requestingHost.equals(config.proxyHost, ignoreCase = true) ||
                        requestingSite?.hostAddress.equals(config.proxyHost, ignoreCase = true) ||
                        (requestingHost.isNullOrBlank() && requestingSite == null)
                    val portMatches = requestingPort == config.proxyPort
                    if (hostMatches && portMatches) {
                        return PasswordAuthentication(config.proxyUsername, config.proxyPassword.toCharArray())
                    }
                    return null
                }
            })
        } else {
            Authenticator.setDefault(null)
        }
    }

    private fun buildClient(isDownload: Boolean, config: NetworkConfig, enableRetry: Boolean = !isDownload, useCookieJar: Boolean = true): OkHttpClient {
        val connectTimeoutSec = if (isDownload) 20L else 15L
        val readTimeoutSec = if (isDownload) 60L else 30L
        val writeTimeoutSec = if (isDownload) 60L else 30L

        val builder = OkHttpClient.Builder()
            .connectTimeout(connectTimeoutSec, TimeUnit.SECONDS)
            .readTimeout(readTimeoutSec, TimeUnit.SECONDS)
            .writeTimeout(writeTimeoutSec, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .cookieJar(if (useCookieJar) cookieJar else okhttp3.CookieJar.NO_COOKIES)
            .addInterceptor(UserAgentInterceptor())

        if (enableRetry) {
            builder.addInterceptor(RetryInterceptor())
        }

        val isSocks5Proxy = config.proxyType == AppProxyType.SOCKS5 && config.proxyHost.isNotBlank()

        // 1. Konfigurasi DNS-over-HTTPS (DoH) — untuk SOCKS5 biarkan proxy me-resolve nama host tujuan secara remote
        if (!isSocks5Proxy) {
            val dohDns = createDohDns(config)
            if (dohDns != null) {
                builder.dns(dohDns)
            }
        }

        // 2. Konfigurasi Proxy (HTTP / SOCKS5 / Tor / Orbot)
        if (config.proxyType != AppProxyType.NONE && config.proxyHost.isNotBlank()) {
            val javaProxyType = if (config.proxyType == AppProxyType.SOCKS5) {
                Proxy.Type.SOCKS
            } else {
                Proxy.Type.HTTP
            }

            // Gunakan createUnresolved agar nama host tidak di-lookup ke DNS lokal (cegah DNS leak)
            val socketAddress = InetSocketAddress.createUnresolved(config.proxyHost, config.proxyPort)
            builder.proxy(Proxy(javaProxyType, socketAddress))

            // Penanganan Autentikasi HTTP Proxy (HTTP 407) — cegah loop 407 bila kredensial ditolak
            if (config.proxyType == AppProxyType.HTTP &&
                config.proxyAuthEnabled &&
                config.proxyUsername.isNotBlank()
            ) {
                builder.proxyAuthenticator { _, response ->
                    if (response.request.header("Proxy-Authorization") != null) {
                        return@proxyAuthenticator null
                    }
                    val credential = Credentials.basic(config.proxyUsername, config.proxyPassword)
                    response.request.newBuilder()
                        .header("Proxy-Authorization", credential)
                        .build()
                }
            }
        }

        return builder.build()
    }

    /**
     * Membangun DNS-over-HTTPS resolver dengan IP bootstrap mentah
     * untuk menghindari ketergantungan pada DNS ISP lokal.
     */
    fun createDohDns(config: NetworkConfig): DnsOverHttps? {
        val mode = config.dohMode
        if (mode == DohMode.SYSTEM) return null

        val urlStr = if (mode == DohMode.CUSTOM) config.customDohUrl.trim() else mode.url
        if (urlStr.isNullOrBlank()) return null
        val httpUrl = urlStr.toHttpUrlOrNull() ?: return null

        // Bootstrap Client mandiri berbobot ringan khusus resolusi query DoH (NO_PROXY agar tidak berputar ke proxy lokal)
        val bootstrapClient = OkHttpClient.Builder()
            .proxy(Proxy.NO_PROXY)
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(10, TimeUnit.SECONDS)
            .build()

        val dohBuilder = DnsOverHttps.Builder()
            .client(bootstrapClient)
            .url(httpUrl)
            .includeIPv6(false)

        val bootstrapIps = if (mode == DohMode.CUSTOM) {
            listOfNotNull(
                try {
                    val h = httpUrl.host
                    if (h.count { it == '.' } == 3 && h.split('.').all { it.toIntOrNull() in 0..255 } || h.contains(':')) {
                        InetAddress.getByName(h)
                    } else null
                } catch (_: Exception) {
                    null
                }
            )
        } else {
            mode.bootstrapIps.mapNotNull { ipStr ->
                try {
                    InetAddress.getByName(ipStr)
                } catch (_: Exception) {
                    null
                }
            }
        }

        if (bootstrapIps.isNotEmpty()) {
            dohBuilder.bootstrapDnsHosts(bootstrapIps)
        }

        return try {
            dohBuilder.build()
        } catch (_: Exception) {
            null
        }
    }

    /**
     * Membangun OkHttpClient yang terikat secara eksklusif ke suatu antarmuka jaringan fisik
     * (misal Wi-Fi atau Seluler) untuk mendukung Multi-Channel Bonding / Dual Network Acceleration.
     */
    fun buildBoundDownloadClient(network: android.net.Network): OkHttpClient {
        val builder = OkHttpClient.Builder()
            .connectTimeout(20L, TimeUnit.SECONDS)
            .readTimeout(60L, TimeUnit.SECONDS)
            .writeTimeout(60L, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .cookieJar(cookieJar)
            .socketFactory(network.socketFactory)
            .dns(object : okhttp3.Dns {
                override fun lookup(hostname: String): List<java.net.InetAddress> {
                    return network.getAllByName(hostname).toList()
                }
            })
            .addInterceptor(UserAgentInterceptor())

        return builder.build()
    }
}
