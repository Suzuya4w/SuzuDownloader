package com.suzu.downloader.ui.browser

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.webkit.CookieManager
import android.webkit.URLUtil
import android.widget.Toast
import androidx.browser.customtabs.CustomTabsClient
import androidx.browser.customtabs.CustomTabsIntent
import com.suzu.downloader.R
import com.suzu.downloader.adblock.BraveAdblockManager
import com.suzu.downloader.scraper.DirectLinkScraper
import org.json.JSONObject
import java.net.URI

internal object BrowserMediaUtils {

    fun collectSessionHeaders(
        targetUrl: String,
        pageUrl: String,
        userAgent: String?,
    ): Map<String, String> {
        val headersMap = mutableMapOf<String, String>()
        if (!userAgent.isNullOrBlank()) headersMap["User-Agent"] = userAgent
        if (pageUrl.isNotBlank()) headersMap["Referer"] = pageUrl
        try {
            val cm = CookieManager.getInstance()
            val cookies = cm.getCookie(targetUrl) ?: cm.getCookie(pageUrl)
            if (!cookies.isNullOrBlank()) {
                headersMap["Cookie"] = cookies
            }
        } catch (_: Exception) {}
        return headersMap
    }

    fun headersToJson(headers: Map<String, String>): String {
        if (headers.isEmpty()) return "{}"
        return JSONObject().apply {
            headers.forEach { (k, v) -> put(k, v) }
        }.toString()
    }

    fun openInCustomTabsOrExternal(context: Context, url: String) {
        try {
            val uri = Uri.parse(url)
            val preferredPackages = listOf(
                "com.brave.browser",
                "com.android.chrome",
                "com.chrome.beta",
                "org.mozilla.firefox",
            )
            val customTabsPackage = CustomTabsClient.getPackageName(context, preferredPackages, false)
            val customTabsIntent = CustomTabsIntent.Builder()
                .setShowTitle(true)
                .build()
            if (!customTabsPackage.isNullOrBlank()) {
                customTabsIntent.intent.setPackage(customTabsPackage)
            }
            customTabsIntent.launchUrl(context, uri)
        } catch (_: Exception) {
            try {
                val externalIntent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                context.startActivity(externalIntent)
            } catch (_: Exception) {
                Toast.makeText(context, context.getString(R.string.error_invalid_url), Toast.LENGTH_SHORT).show()
            }
        }
    }

    fun isWafChallengeUrl(url: String): Boolean = BraveAdblockManager.isChallengeUrl(url)

    fun isSameMediaUrl(url1: String, url2: String): Boolean {
        if (url1.equals(url2, ignoreCase = true)) return true

        val u1 = url1.substringBefore('?').substringBefore('#').trimEnd('/')
        val u2 = url2.substringBefore('?').substringBefore('#').trimEnd('/')
        if (u1.equals(u2, ignoreCase = true)) return true

        if (u1.contains("/d/") && u2.contains("/d/")) {
            val id1 = u1.substringAfter("/d/").substringBefore('/')
            val id2 = u2.substringAfter("/d/").substringBefore('/')
            if (id1.isNotBlank() && id2.isNotBlank() && id1.equals(id2, ignoreCase = true)) {
                return true
            }
        }

        // Hanya anggap identik lintas-subdomain CDN (misal cdn1.site.com vs cdn2.site.com) jika path lengkapnya sama persis
        try {
            val uri1 = URI(u1)
            val uri2 = URI(u2)
            val path1 = uri1.rawPath.orEmpty()
            val path2 = uri2.rawPath.orEmpty()
            val host1 = uri1.host?.lowercase()?.removePrefix("www.")
            val host2 = uri2.host?.lowercase()?.removePrefix("www.")
            if (path1.length > 1 && path1.equals(path2, ignoreCase = true) && host1 != null && host2 != null) {
                val stripEdgeNode = { h: String -> h.replaceFirst(Regex("""^(?:cdn|node|edge|srv|server|s|v)\d*\."""), "") }
                if (stripEdgeNode(host1) == stripEdgeNode(host2)) return true
            }
        } catch (_: Exception) {
        }
        return false
    }

    fun selectBetterMediaTitle(existingTitle: String, newTitle: String): String {
        val t1 = existingTitle.trim()
        val t2 = newTitle.trim()
        if (t1.isBlank()) return t2
        if (t2.isBlank()) return t1

        fun isGenericSiteTitle(t: String): Boolean {
            val low = t.lowercase()
            return low.contains("mp4upload") ||
                low.contains("easy way to backup") ||
                low.contains("streamtape") ||
                low.contains("doodstream") ||
                low.contains("watch video") ||
                low.contains("cloud storage") ||
                low.contains("file host") ||
                low.contains("download video") ||
                low.startsWith("http://") ||
                low.startsWith("https://") ||
                low.startsWith("media_")
        }

        val t1Generic = isGenericSiteTitle(t1)
        val t2Generic = isGenericSiteTitle(t2)

        if (t1Generic && !t2Generic) return t2
        if (!t1Generic && t2Generic) return t1

        val t1HasTags = t1.contains('[') || t1.contains(']') || t1.contains(".mp4", ignoreCase = true) || t1.contains(" - ")
        val t2HasTags = t2.contains('[') || t2.contains(']') || t2.contains(".mp4", ignoreCase = true) || t2.contains(" - ")
        if (t2HasTags && !t1HasTags) return t2
        if (t1HasTags && !t2HasTags) return t1

        return if (t2.length > t1.length) t2 else t1
    }

    fun resolveDownloadFileName(
        downloadUrl: String,
        contentDisposition: String?,
        mimeType: String?,
        pageTitle: String?,
    ): String {
        val parsedCd = DirectLinkScraper.parseContentDisposition(contentDisposition)
        val initialName = if (!parsedCd.isNullOrBlank()) {
            parsedCd
        } else {
            URLUtil.guessFileName(downloadUrl, contentDisposition, mimeType)
        }

        if (!initialName.endsWith(".bin", ignoreCase = true)) {
            return initialName
        }

        val knownRealExts = listOf("rar", "zip", "7z", "mkv", "mp4", "webm", "avi", "mov", "mp3", "m4a", "flac", "ogg", "pdf", "apk")
        val pageLow = pageTitle.orEmpty().lowercase()
        val urlLow = downloadUrl.lowercase()
        for (ext in knownRealExts) {
            if (Regex("""\.$ext(?:\b|$)""").containsMatchIn(pageLow) || urlLow.contains(".$ext")) {
                return initialName.substringBeforeLast('.') + ".$ext"
            }
        }
        return initialName
    }
}
