package com.suzu.downloader.data.network

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import com.suzu.downloader.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.security.MessageDigest

data class UpdateInfo(
    val hasUpdate: Boolean,
    val latestVersion: String,
    val releaseNotes: String,
    val downloadUrl: String,
    val checksumUrl: String? = null,
    val apkFileName: String? = null,
    val apkSizeBytes: Long = 0L,
)

/**
 * Memeriksa ketersediaan versi rilis APK terbaru dari GitHub Releases API,
 * mengunduh APK pembaruan, memverifikasi integritas SHA-256, dan memicu installer internal.
 */
class UpdateChecker(
    private val client: OkHttpClient? = null,
    private val repoOwner: String = "Suzuya4w",
    private val repoName: String = "SuzuDownloader",
) {
    private val activeClient: OkHttpClient
        get() = client ?: NetworkClientProvider.defaultClient
    suspend fun checkForUpdates(): Result<UpdateInfo> = withContext(Dispatchers.IO) {
        runCatching {
            val url = "https://api.github.com/repos/$repoOwner/$repoName/releases/latest"
            val request = Request.Builder()
                .url(url)
                .header("Accept", "application/vnd.github.v3+json")
                .header("User-Agent", "SuzuDownloader/${BuildConfig.VERSION_NAME}")
                .build()

            activeClient.newCall(request).execute().use { response ->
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
                var apkFileName: String? = null
                var apkSizeBytes = 0L
                var specificShaUrl: String? = null
                var checksumsTxtUrl: String? = null

                val assets = json.optJSONArray("assets")
                if (assets != null) {
                    for (i in 0 until assets.length()) {
                        val asset = assets.optJSONObject(i) ?: continue
                        val name = asset.optString("name", "")
                        val dlUrl = asset.optString("browser_download_url", "")
                        if (apkFileName == null && name.endsWith(".apk", ignoreCase = true) && dlUrl.isNotBlank()) {
                            apkUrl = dlUrl
                            apkFileName = name
                            apkSizeBytes = asset.optLong("size", 0L)
                        } else if (name.equals("checksums.txt", ignoreCase = true) && dlUrl.isNotBlank()) {
                            checksumsTxtUrl = dlUrl
                        } else if (name.endsWith(".apk.sha256", ignoreCase = true) && dlUrl.isNotBlank()) {
                            specificShaUrl = dlUrl
                        }
                    }
                }

                val hasUpdate = isNewerVersion(cleanLatest, currentVersion)

                UpdateInfo(
                    hasUpdate = hasUpdate,
                    latestVersion = tagName.ifBlank { "v$cleanLatest" },
                    releaseNotes = releaseNotes,
                    downloadUrl = apkUrl,
                    checksumUrl = specificShaUrl ?: checksumsTxtUrl,
                    apkFileName = apkFileName,
                    apkSizeBytes = apkSizeBytes,
                )
            }
        }
    }

    internal fun fetchAndValidateChecksum(updateInfo: UpdateInfo): String {
        val shaUrl = updateInfo.checksumUrl?.takeIf { it.isNotBlank() }
            ?: throw SecurityException("Release checksum asset is missing; cannot verify APK integrity.")

        val req = Request.Builder()
            .url(shaUrl)
            .header("User-Agent", "SuzuDownloader/${BuildConfig.VERSION_NAME}")
            .build()
        return activeClient.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) {
                throw IOException("Failed to download SHA-256 checksum: HTTP ${resp.code}")
            }
            parseSha256FromChecksumText(resp.body?.string().orEmpty(), updateInfo.apkFileName)
                ?.takeIf { it.isNotBlank() }
                ?: throw SecurityException("SHA-256 checksum entry not found for ${updateInfo.apkFileName ?: "APK"}")
        }
    }

    suspend fun downloadAndVerifyApk(
        context: Context,
        updateInfo: UpdateInfo,
        onProgress: (Int) -> Unit = {},
    ): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            val downloadUrl = updateInfo.downloadUrl
            if (!isDirectApkUrl(downloadUrl) && updateInfo.apkFileName.isNullOrBlank()) {
                throw IOException("Direct APK asset not found for this release.")
            }

            val expectedSha256 = fetchAndValidateChecksum(updateInfo)

            val updatesDir = File(context.cacheDir, "updates").apply { mkdirs() }
            updatesDir.listFiles()?.forEach { old ->
                if (old.name.endsWith(".apk") || old.name.endsWith(".part")) {
                    old.delete()
                }
            }

            val rawName = updateInfo.apkFileName?.takeIf { it.isNotBlank() }
                ?: "SuzuDownloader_${updateInfo.latestVersion.replace(Regex("[^a-zA-Z0-9._-]"), "_")}.apk"
            val safeName = rawName.replace(Regex("[^a-zA-Z0-9._-]"), "_")
            val targetApk = File(updatesDir, safeName)
            val partFile = File(updatesDir, "$safeName.part")

            val apkReq = Request.Builder()
                .url(downloadUrl)
                .header("User-Agent", "SuzuDownloader/${BuildConfig.VERSION_NAME}")
                .build()

            activeClient.newCall(apkReq).execute().use { resp ->
                if (!resp.isSuccessful) {
                    throw IOException("HTTP ${resp.code}: ${resp.message}")
                }
                val body = resp.body ?: throw IOException("Empty APK response body")
                val totalBytes = body.contentLength().takeIf { it > 0L } ?: updateInfo.apkSizeBytes

                FileOutputStream(partFile).use { out ->
                    body.byteStream().use { input ->
                        val buffer = ByteArray(16384)
                        var bytesReadTotal = 0L
                        var lastReported = -1
                        var read: Int
                        while (input.read(buffer).also { read = it } != -1) {
                            out.write(buffer, 0, read)
                            bytesReadTotal += read
                            if (totalBytes > 0L) {
                                val pct = ((bytesReadTotal * 100L) / totalBytes).toInt().coerceIn(0, 100)
                                if (pct != lastReported) {
                                    lastReported = pct
                                    onProgress(pct)
                                }
                            }
                        }
                    }
                    out.flush()
                }
            }

            if (targetApk.exists()) targetApk.delete()
            if (!partFile.renameTo(targetApk)) {
                partFile.copyTo(targetApk, overwrite = true)
                partFile.delete()
            }

            val actualSha256 = computeSha256(targetApk)
            if (!actualSha256.equals(expectedSha256, ignoreCase = true)) {
                targetApk.delete()
                throw SecurityException("SHA-256 mismatch: expected=$expectedSha256 actual=$actualSha256")
            }

            onProgress(100)
            targetApk
        }
    }

    companion object {
        private val SHA256_LINE_REGEX = Regex("^([a-fA-F0-9]{64})(?:\\s+\\*?(.+))?$")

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

        fun isDirectApkUrl(url: String): Boolean {
            val clean = url.substringBefore('?').trim()
            return clean.endsWith(".apk", ignoreCase = true)
        }

        fun parseSha256FromChecksumText(text: String, fileName: String?): String? {
            var fallbackHash: String? = null
            for (rawLine in text.lineSequence()) {
                val line = rawLine.trim()
                if (line.isEmpty()) continue
                val match = SHA256_LINE_REGEX.matchEntire(line) ?: continue
                val hash = match.groupValues[1].lowercase()
                val targetName = match.groupValues[2].trim().substringAfterLast('/')
                if (fileName.isNullOrBlank()) {
                    return hash
                }
                if (targetName.equals(fileName, ignoreCase = true)) {
                    return hash
                }
                if (targetName.isEmpty() && fallbackHash == null) {
                    fallbackHash = hash
                }
            }
            return fallbackHash
        }

        fun computeSha256(file: File): String {
            val digest = MessageDigest.getInstance("SHA-256")
            file.inputStream().use { input ->
                val buffer = ByteArray(16384)
                var read: Int
                while (input.read(buffer).also { read = it } != -1) {
                    digest.update(buffer, 0, read)
                }
            }
            return digest.digest().joinToString("") { "%02x".format(it) }
        }

        fun installApk(context: Context, apkFile: File): Boolean {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && !context.packageManager.canRequestPackageInstalls()) {
                val settingsIntent = Intent(
                    Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                    Uri.parse("package:${context.packageName}"),
                ).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                context.startActivity(settingsIntent)
                return false
            }

            val apkUri = FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                apkFile,
            )
            val installIntent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(apkUri, "application/vnd.android.package-archive")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(installIntent)
            return true
        }
    }
}
