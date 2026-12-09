package com.suzu.downloader.data.network

import com.suzu.downloader.data.model.AppProxyType
import com.suzu.downloader.data.model.DohMode
import com.suzu.downloader.data.model.NetworkConfig
import com.suzu.downloader.downloader.BandwidthLimiter
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import java.net.Authenticator
import java.net.InetAddress
import java.net.Proxy

class NetworkClientProviderTest {

    @Test
    fun createDohDns_systemMode_returnsNull() {
        val config = NetworkConfig(dohMode = DohMode.SYSTEM)
        val dns = NetworkClientProvider.createDohDns(config)
        assertNull("DoH harus null pada mode SYSTEM (standar OS)", dns)
    }

    @Test
    fun createDohDns_cloudflareMode_createsDnsOverHttpsWithBootstrapHosts() {
        val config = NetworkConfig(dohMode = DohMode.CLOUDFLARE)
        val dns = NetworkClientProvider.createDohDns(config)
        assertNotNull("DoH Cloudflare harus berhasil dibangun dengan bootstrap hosts", dns)
    }

    @Test
    fun createDohDns_googleMode_createsDnsOverHttpsWithBootstrapHosts() {
        val config = NetworkConfig(dohMode = DohMode.GOOGLE)
        val dns = NetworkClientProvider.createDohDns(config)
        assertNotNull("DoH Google harus berhasil dibangun dengan bootstrap hosts", dns)
    }

    @Test
    fun applyConfig_updatesClientsAndBandwidthLimiterGlobally() {
        val customLimit = 3 * 1024 * 1024L
        val config = NetworkConfig(
            dohMode = DohMode.CLOUDFLARE,
            proxyType = AppProxyType.SOCKS5,
            proxyHost = "127.0.0.1",
            proxyPort = 9050,
            speedLimitBytesPerSec = customLimit,
        )

        NetworkClientProvider.applyConfig(config)

        // Verifikasi BandwidthLimiter global terupdate
        assertEquals(customLimit, BandwidthLimiter.global.maxBytesPerSecond)
        assertEquals(config, NetworkClientProvider.currentConfig)

        // Verifikasi proxy terpasang pada client
        val proxy = NetworkClientProvider.defaultClient.proxy
        assertNotNull("Proxy SOCKS5 harus terpasang pada defaultClient", proxy)
        assertEquals(Proxy.Type.SOCKS, proxy?.type())

        // Verifikasi browserClient tidak memakai RetryInterceptor agar fallback WebView saat 503 tidak tertunda
        val hasRetryOnBrowser = NetworkClientProvider.browserClient.interceptors.any { it is RetryInterceptor }
        assertEquals(false, hasRetryOnBrowser)

        // Kembalikan ke default agar tidak mempengaruhi tes lain
        NetworkClientProvider.applyConfig(NetworkConfig())
        assertEquals(0L, BandwidthLimiter.global.maxBytesPerSecond)
    }

    @Test
    fun applyConfig_httpProxyAuthenticatorStopsAfterSingle407Attempt() {
        try {
            NetworkClientProvider.applyConfig(
                NetworkConfig(
                    proxyType = AppProxyType.HTTP,
                    proxyHost = "127.0.0.1",
                    proxyPort = 8080,
                    proxyAuthEnabled = true,
                    proxyUsername = "user",
                    proxyPassword = "wrong",
                )
            )
            val authenticator = NetworkClientProvider.defaultClient.proxyAuthenticator
            val initialRequest = Request.Builder().url("https://example.com").build()
            val first407 = Response.Builder()
                .request(initialRequest)
                .protocol(Protocol.HTTP_1_1)
                .code(407)
                .message("Proxy Authentication Required")
                .build()

            val authedRequest = authenticator.authenticate(null, first407)
            assertNotNull("Upaya pertama harus menambahkan header Proxy-Authorization", authedRequest)
            assertNotNull(authedRequest?.header("Proxy-Authorization"))

            val second407 = Response.Builder()
                .request(authedRequest!!)
                .protocol(Protocol.HTTP_1_1)
                .code(407)
                .message("Proxy Authentication Required")
                .build()
            assertNull("Upaya kedua dengan Proxy-Authorization harus berhenti (cegah loop 407)", authenticator.authenticate(null, second407))
        } finally {
            NetworkClientProvider.applyConfig(NetworkConfig())
        }
    }

    @Test
    fun applyConfig_socksAuthenticatorMatchesHostAndPortAndClearsOnDisable() {
        try {
            NetworkClientProvider.applyConfig(
                NetworkConfig(
                    proxyType = AppProxyType.SOCKS5,
                    proxyHost = "127.0.0.1",
                    proxyPort = 9050,
                    proxyAuthEnabled = true,
                    proxyUsername = "toruser",
                    proxyPassword = "secret",
                )
            )
            val matching = Authenticator.requestPasswordAuthentication(
                "127.0.0.1",
                InetAddress.getByName("127.0.0.1"),
                9050,
                "SOCKS5",
                "SOCKS",
                "SOCKS",
            )
            assertNotNull("Host & port cocok harus mengembalikan kredensial", matching)
            assertEquals("toruser", matching?.userName)

            val wrongHostAndIp = Authenticator.requestPasswordAuthentication(
                "evil.example.com",
                InetAddress.getByName("192.0.2.1"),
                9050,
                "SOCKS5",
                "SOCKS",
                "SOCKS",
            )
            assertNull("Host & IP berbeda pada port sama tidak boleh menerima kredensial SOCKS5", wrongHostAndIp)

            // Saat proxy dimatikan, Authenticator global harus dibersihkan
            NetworkClientProvider.applyConfig(NetworkConfig(proxyType = AppProxyType.NONE))
            val afterDisable = Authenticator.requestPasswordAuthentication(
                "127.0.0.1",
                InetAddress.getByName("127.0.0.1"),
                9050,
                "SOCKS5",
                "SOCKS",
                "SOCKS",
            )
            assertNull("Authenticator global harus null saat proxy dimatikan", afterDisable)
        } finally {
            NetworkClientProvider.applyConfig(NetworkConfig())
        }
    }
}
