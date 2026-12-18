package com.suzu.downloader.data.network

import com.suzu.downloader.R
import com.suzu.downloader.ui.util.AppStrings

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
                            releaseNotes = AppStrings.get(
                                R.string.update_no_public_release,
                                "No public release is available on GitHub Releases yet.",
                            ),
                            downloadUrl = "https://github.com/$repoOwner/$repoName/releases",
                        )
                    }
                    throw IOException("HTTP ${response.code}: ${response.message}")
                }

                val body = response.body?.string().orEmpty()
                parseReleaseResponse(
                    body = body,
                    currentVersion = BuildConfig.VERSION_NAME,
                    repoOwner = repoOwner,
                    repoName = repoName,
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

        internal fun parseReleaseResponse(
            body: String,
            currentVersion: String,
            repoOwner: String = "Suzuya4w",
            repoName: String = "SuzuDownloader",
        ): UpdateInfo {
            val json = JSONObject(body)
            val tagName = json.optString("tag_name", "").trim()
            val cleanLatest = tagName.removePrefix("v").removePrefix("V").trim()
            val cleanCurrent = currentVersion.removePrefix("v").removePrefix("V").trim()

            val releaseNotes = json.optString("body", "").ifBlank {
                AppStrings.get(R.string.update_default_release_notes, "A newer version is available on GitHub Releases.")
            }
            val htmlUrl = json.optString("html_url", "https://github.com/$repoOwner/$repoName/releases")

            data class ApkCandidate(val name: String, val url: String, val size: Long, val score: Int)

            val apkCandidates = mutableListOf<ApkCandidate>()
            val shaByName = mutableMapOf<String, String>()
            var fallbackShaUrl: String? = null
            var checksumsTxtUrl: String? = null

            val assets = json.optJSONArray("assets")
            if (assets != null) {
                for (i in 0 until assets.length()) {
                    val asset = assets.optJSONObject(i) ?: continue
                    val name = asset.optString("name", "").trim()
                    val dlUrl = asset.optString("browser_download_url", "").trim()
                    if (name.isEmpty() || dlUrl.isEmpty()) continue

                    when {
                        name.endsWith(".apk", ignoreCase = true) -> {
                            val lower = name.lowercase()
                            var score = 0
                            if (!lower.contains("unsigned")) score += 100
                            if (lower.contains("release")) score += 20
                            if (!lower.contains("debug")) score += 10
                            apkCandidates.add(
                                ApkCandidate(
                                    name = name,
                                    url = dlUrl,
                                    size = asset.optLong("size", 0L),
                                    score = score,
                                )
                            )
                        }
                        name.equals("checksums.txt", ignoreCase = true) -> {
                            checksumsTxtUrl = dlUrl
                        }
                        name.endsWith(".apk.sha256", ignoreCase = true) -> {
                            shaByName[name.lowercase()] = dlUrl
                            if (fallbackShaUrl == null) fallbackShaUrl = dlUrl
                        }
                    }
                }
            }

            val bestApk = apkCandidates.maxByOrNull { it.score }
            val matchedSha = bestApk?.let { shaByName["${it.name.lowercase()}.sha256"] }
                ?: fallbackShaUrl
                ?: checksumsTxtUrl

            return UpdateInfo(
                hasUpdate = isNewerVersion(cleanLatest, cleanCurrent),
                latestVersion = tagName.ifBlank { "v$cleanLatest" },
                releaseNotes = releaseNotes,
                downloadUrl = bestApk?.url ?: htmlUrl,
                checksumUrl = matchedSha,
                apkFileName = bestApk?.name,
                apkSizeBytes = bestApk?.size ?: 0L,
            )
        }

        private fun parseVersionCoreAndPreRelease(raw: String): Pair<List<Int>, String?> {
            val withoutBuild = raw.trim().removePrefix("v").removePrefix("V").substringBefore('+').trim()
            if (withoutBuild.isBlank()) return emptyList<Int>() to null
            val coreStr = withoutBuild.substringBefore('-')
            val preRelease = if ('-' in withoutBuild) {
                withoutBuild.substringAfter('-').trim().ifBlank { null }
            } else null
            val parts = coreStr.split(".")
                .mapNotNull { seg ->
                    val digits = seg.takeWhile { it.isDigit() }
                    digits.toIntOrNull()
                }
            return parts to preRelease
        }

        fun isNewerVersion(latest: String, current: String): Boolean {
            val (latestParts, latestPre) = parseVersionCoreAndPreRelease(latest)
            val (currentParts, currentPre) = parseVersionCoreAndPreRelease(current)
            if (latestParts.isEmpty() || currentParts.isEmpty()) return false
            val maxLen = maxOf(latestParts.size, currentParts.size)

            for (i in 0 until maxLen) {
                val l = latestParts.getOrElse(i) { 0 }
                val c = currentParts.getOrElse(i) { 0 }
                if (l > c) return true
                if (l < c) return false
            }
            // Core numerik sama: versi stabil (tanpa pre-release) lebih baru daripada pre-release
            if (latestPre == null && currentPre != null) return true
            if (latestPre != null && currentPre == null) return false
            if (latestPre != null && currentPre != null) {
                return latestPre.compareTo(currentPre, ignoreCase = true) > 0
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
