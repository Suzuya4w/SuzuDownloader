package com.suzu.downloader.data.network

import com.suzu.downloader.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.IOException

data class UpdateInfo(
    val hasUpdate: Boolean,
    val latestVersion: String,
    val releaseNotes: String,
    val downloadUrl: String,
)

/**
 * Memeriksa ketersediaan versi rilis APK terbaru dari GitHub Releases API.
 */
class UpdateChecker(
    private val client: OkHttpClient = NetworkClientProvider.defaultClient,
    private val repoOwner: String = "alfin-suzu",
    private val repoName: String = "SuzuDownloader",
) {
    suspend fun checkForUpdates(): Result<UpdateInfo> = withContext(Dispatchers.IO) {
        runCatching {
            val url = "https://api.github.com/repos/$repoOwner/$repoName/releases/latest"
            val request = Request.Builder()
                .url(url)
                .header("Accept", "application/vnd.github.v3+json")
                .header("User-Agent", "SuzuDownloader/${BuildConfig.VERSION_NAME}")
                .build()

            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    if (response.code == 404) {
                        return@runCatching UpdateInfo(
                            hasUpdate = false,
                            latestVersion = BuildConfig.VERSION_NAME,
                            releaseNotes = "Belum ada rilis publik di repositori GitHub.",
                            downloadUrl = "https://github.com/$repoOwner/$repoName/releases",
                        )
                    }
                    throw IOException("HTTP ${response.code}: ${response.message}")
                }

                val body = response.body?.string().orEmpty()
                val json = JSONObject(body)

                val tagName = json.optString("tag_name", "").trim()
                val cleanLatest = tagName.removePrefix("v").trim()
                val currentVersion = BuildConfig.VERSION_NAME.removePrefix("v").trim()

                val releaseNotes = json.optString("body", "Pembaruan versi terbaru telah tersedia di GitHub Releases.")
                val htmlUrl = json.optString("html_url", "https://github.com/$repoOwner/$repoName/releases")

                var apkUrl = htmlUrl
                val assets = json.optJSONArray("assets")
                if (assets != null) {
                    for (i in 0 until assets.length()) {
                        val asset = assets.optJSONObject(i) ?: continue
                        val name = asset.optString("name", "")
                        if (name.endsWith(".apk", ignoreCase = true)) {
                            apkUrl = asset.optString("browser_download_url", htmlUrl)
                            break
                        }
                    }
                }

                val hasUpdate = isNewerVersion(cleanLatest, currentVersion)

                UpdateInfo(
                    hasUpdate = hasUpdate,
                    latestVersion = tagName.ifBlank { "v$cleanLatest" },
                    releaseNotes = releaseNotes,
                    downloadUrl = apkUrl,
                )
            }
        }
    }

    companion object {
        fun isNewerVersion(latest: String, current: String): Boolean {
            if (latest.isBlank() || current.isBlank()) return false
            val latestParts = latest.split(".").mapNotNull { it.toIntOrNull() }
            val currentParts = current.split(".").mapNotNull { it.toIntOrNull() }
            val maxLen = maxOf(latestParts.size, currentParts.size)

            for (i in 0 until maxLen) {
                val l = latestParts.getOrElse(i) { 0 }
                val c = currentParts.getOrElse(i) { 0 }
                if (l > c) return true
                if (l < c) return false
            }
            return false
        }
    }
}
