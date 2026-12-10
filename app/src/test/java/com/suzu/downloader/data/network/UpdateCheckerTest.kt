package com.suzu.downloader.data.network

import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.IOException

class UpdateCheckerTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun isNewerVersion_detectsNewerMajorMinorPatch() {
        assertTrue(UpdateChecker.isNewerVersion("1.1.0", "1.0.0"))
        assertTrue(UpdateChecker.isNewerVersion("2.0.0", "1.9.9"))
        assertTrue(UpdateChecker.isNewerVersion("1.0.1", "1.0.0"))
        assertTrue(UpdateChecker.isNewerVersion("1.0.0.1", "1.0.0"))
        assertTrue(UpdateChecker.isNewerVersion("1.2.1-beta1", "1.2.0"))
        assertTrue(UpdateChecker.isNewerVersion("1.2.0", "1.2.0-beta1"))
    }

    @Test
    fun isNewerVersion_returnsFalseForOlderOrSame() {
        assertFalse(UpdateChecker.isNewerVersion("1.0.0", "1.0.0"))
        assertFalse(UpdateChecker.isNewerVersion("1.0.0", "1.0"))
        assertFalse(UpdateChecker.isNewerVersion("1.0", "1.0"))
        assertFalse(UpdateChecker.isNewerVersion("0.9.9", "1.0.0"))
        assertFalse(UpdateChecker.isNewerVersion("1.0.0", "1.1.0"))
        assertFalse(UpdateChecker.isNewerVersion("1.2.0-beta1", "1.2.0"))
        assertFalse(UpdateChecker.isNewerVersion("", "1.0.0"))
    }

    @Test
    fun parseReleaseResponse_prefersSignedReleaseApkAndMatchingSha() {
        val json = """
            {
              "tag_name": "v1.2.0",
              "body": "Release notes here",
              "html_url": "https://github.com/Suzuya4w/SuzuDownloader/releases/tag/v1.2.0",
              "assets": [
                {
                  "name": "app-release-unsigned.apk",
                  "size": 30000000,
                  "browser_download_url": "https://github.com/Suzuya4w/SuzuDownloader/releases/download/v1.2.0/app-release-unsigned.apk"
                },
                {
                  "name": "app-release.apk",
                  "size": 31000000,
                  "browser_download_url": "https://github.com/Suzuya4w/SuzuDownloader/releases/download/v1.2.0/app-release.apk"
                },
                {
                  "name": "app-release.apk.sha256",
                  "size": 90,
                  "browser_download_url": "https://github.com/Suzuya4w/SuzuDownloader/releases/download/v1.2.0/app-release.apk.sha256"
                },
                {
                  "name": "checksums.txt",
                  "size": 180,
                  "browser_download_url": "https://github.com/Suzuya4w/SuzuDownloader/releases/download/v1.2.0/checksums.txt"
                }
              ]
            }
        """.trimIndent()

        val info = UpdateChecker.parseReleaseResponse(json, currentVersion = "1.0")
        assertTrue(info.hasUpdate)
        assertEquals("v1.2.0", info.latestVersion)
        assertEquals("app-release.apk", info.apkFileName)
        assertEquals(31000000L, info.apkSizeBytes)
        assertTrue(info.downloadUrl.endsWith("/app-release.apk"))
        assertTrue(info.checksumUrl?.endsWith("/app-release.apk.sha256") == true)
    }

    @Test
    fun isDirectApkUrl_validatesExtensionIgnoringQuery() {
        assertTrue(UpdateChecker.isDirectApkUrl("https://github.com/org/repo/releases/download/v1.0/app-release.apk"))
        assertTrue(UpdateChecker.isDirectApkUrl("https://cdn.example.com/app.APK?token=abc"))
        assertFalse(UpdateChecker.isDirectApkUrl("https://github.com/org/repo/releases/tag/v1.0"))
    }

    @Test
    fun parseSha256FromChecksumText_matchesFilenameAndStandaloneHash() {
        val hashA = "a".repeat(64)
        val hashB = "b".repeat(64)
        val checksumsTxt = """
            $hashA  app-debug.apk
            $hashB  SuzuDownloader-v2.0-release.apk
        """.trimIndent()

        assertEquals(hashB, UpdateChecker.parseSha256FromChecksumText(checksumsTxt, "SuzuDownloader-v2.0-release.apk"))
        assertEquals(hashA, UpdateChecker.parseSha256FromChecksumText("$hashA\n", "SuzuDownloader-v2.0-release.apk"))
        assertNull(UpdateChecker.parseSha256FromChecksumText("not-a-valid-sha", "SuzuDownloader-v2.0-release.apk"))
    }

    @Test
    fun computeSha256_computesExpectedHexDigest() {
        val file = tempFolder.newFile("sample.bin")
        file.writeBytes("abc".toByteArray(Charsets.UTF_8))
        // SHA-256("abc") = ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad
        assertEquals(
            "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad",
            UpdateChecker.computeSha256(file),
        )
    }

    @Test
    fun fetchAndValidateChecksum_requiresChecksumAssetAndSuccessfulFetch() {
        val noChecksumChecker = UpdateChecker(client = OkHttpClient())
        val missingUrlInfo = UpdateInfo(
            hasUpdate = true,
            latestVersion = "v1.1.0",
            releaseNotes = "",
            downloadUrl = "https://example.com/Suzu.apk",
            checksumUrl = null,
            apkFileName = "Suzu.apk",
        )
        assertThrows(SecurityException::class.java) {
            noChecksumChecker.fetchAndValidateChecksum(missingUrlInfo)
        }

        val httpErrorClient = OkHttpClient.Builder()
            .addInterceptor(
                Interceptor { chain ->
                    Response.Builder()
                        .request(chain.request())
                        .protocol(Protocol.HTTP_1_1)
                        .code(503)
                        .message("Service Unavailable")
                        .body("".toResponseBody("text/plain".toMediaType()))
                        .build()
                }
            )
            .build()
        val failingFetchInfo = missingUrlInfo.copy(checksumUrl = "https://example.com/checksums.txt")
        assertThrows(IOException::class.java) {
            UpdateChecker(client = httpErrorClient).fetchAndValidateChecksum(failingFetchInfo)
        }

        val expectedHash = "c".repeat(64)
        val okClient = OkHttpClient.Builder()
            .addInterceptor(
                Interceptor { chain ->
                    Response.Builder()
                        .request(chain.request())
                        .protocol(Protocol.HTTP_1_1)
                        .code(200)
                        .message("OK")
                        .body("$expectedHash  Suzu.apk\n".toResponseBody("text/plain".toMediaType()))
                        .build()
                }
            )
            .build()
        assertEquals(expectedHash, UpdateChecker(client = okClient).fetchAndValidateChecksum(failingFetchInfo))
    }
}
