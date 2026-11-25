package com.suzu.downloader.data.network

import com.suzu.downloader.data.model.AppProxyType
import com.suzu.downloader.data.model.DohMode
import com.suzu.downloader.data.model.NetworkConfig
import com.suzu.downloader.downloader.BandwidthLimiter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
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
}
