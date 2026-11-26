package com.suzu.downloader.data.model

import java.net.InetAddress

/**
 * Pilihan penyedia DNS-over-HTTPS (DoH).
 * Wajib memuat alamat IP bootstrap mentah untuk mencegah "chicken-and-egg" problem
 * di mana OkHttp harus menanyakan IP domain DoH ke DNS ISP lokal.
 */
enum class DohMode(
    val displayName: String,
    val url: String?,
    val bootstrapIps: List<String>,
) {
    SYSTEM("Standar Sistem (Mati)", null, emptyList()),
    CLOUDFLARE(
        "Cloudflare (1.1.1.1)",
        "https://cloudflare-dns.com/dns-query",
        listOf("1.1.1.1", "1.0.0.1"),
    ),
    GOOGLE(
        "Google (8.8.8.8)",
        "https://dns.google/dns-query",
        listOf("8.8.8.8", "8.8.4.4"),
    ),
    QUAD9(
        "Quad9 (9.9.9.9)",
        "https://dns.quad9.net/dns-query",
        listOf("9.9.9.9", "149.112.112.112"),
    ),
    CUSTOM("Custom DoH URL", null, emptyList());

    companion object {
        fun fromName(name: String?): DohMode {
            return entries.firstOrNull { it.name.equals(name, ignoreCase = true) } ?: SYSTEM
        }
    }
}

/**
 * Tipe proxy yang didukung: Direct (None), HTTP, atau SOCKS5.
 */
enum class AppProxyType(val displayName: String) {
    NONE("Nonaktif"),
    HTTP("HTTP / HTTPS"),
    SOCKS5("SOCKS5 (Tor / Orbot)");

    companion object {
        fun fromName(name: String?): AppProxyType {
            return entries.firstOrNull { it.name.equals(name, ignoreCase = true) } ?: NONE
        }
    }
}

/**
 * Model konfigurasi jaringan tersentralisasi (DoH, Proxy, Speed Limiter).
 */
data class NetworkConfig(
    val dohMode: DohMode = DohMode.CLOUDFLARE,
    val customDohUrl: String = "",
    val proxyType: AppProxyType = AppProxyType.NONE,
    val proxyHost: String = "127.0.0.1",
    val proxyPort: Int = 9050,
    val proxyAuthEnabled: Boolean = false,
    val proxyUsername: String = "",
    val proxyPassword: String = "",
    val speedLimitBytesPerSec: Long = 0L,
    val customCobaltUrl: String = "",
    val customCobaltApiKey: String = "",
    val customInvidiousUrl: String = "",
)
