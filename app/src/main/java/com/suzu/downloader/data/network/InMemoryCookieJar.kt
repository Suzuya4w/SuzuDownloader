package com.suzu.downloader.data.network

import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.HttpUrl
import java.util.concurrent.ConcurrentHashMap

/**
 * Pengelola sesi Cookie di memori untuk menyimpan cookie antar-request
 * seperti guest token platform media sosial.
 */
class InMemoryCookieJar : CookieJar {

    private val cookieStore = ConcurrentHashMap<String, MutableList<Cookie>>()

    override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) {
        val host = url.host
        val currentCookies = cookieStore.getOrPut(host) { mutableListOf() }
        synchronized(currentCookies) {
            // Perbarui cookie lama dengan nama yang sama, atau tambahkan jika baru
            for (newCookie in cookies) {
                currentCookies.removeAll { it.name == newCookie.name }
                currentCookies.add(newCookie)
            }
        }
    }

    override fun loadForRequest(url: HttpUrl): List<Cookie> {
        val host = url.host
        val matchingCookies = mutableListOf<Cookie>()
        val currentTime = System.currentTimeMillis()

        // Muat cookie untuk host spesifik maupun domain parent (misal: .instagram.com)
        cookieStore.forEach { (storedHost, cookies) ->
            if (host.endsWith(storedHost) || storedHost.endsWith(host)) {
                synchronized(cookies) {
                    val validCookies = cookies.filter { it.expiresAt > currentTime }
                    matchingCookies.addAll(validCookies)
                }
            }
        }

        return matchingCookies
    }

    fun clear() {
        cookieStore.clear()
    }
}
