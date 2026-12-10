package com.suzu.downloader.data.backup

import com.suzu.downloader.data.local.entity.DownloadHistoryEntity
import com.suzu.downloader.data.vault.VaultManager
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class HistoryBackupJsonTest {

    @Test
    fun testBackupJsonSerializationAndDeserialization() {
        val rootArray = JSONArray()

        val jsonObject = JSONObject().apply {
            put("id", 42L)
            put("fileName", "test_video.mp4")
            put("platform", "TikTok")
            put("thumbnailUri", "https://example.com/thumb.jpg")
            put("mediaUri", "content://media/external/video/media/100")
            put("isVideo", true)
            put("timestamp", 1700000000000L)
            put("downloadedBytes", 1024L)
            put("totalBytes", 2048L)
            put("status", "COMPLETED")
            put("sourceUrl", "https://www.tiktok.com/@user/video/123")
            put("isAudioOnly", false)
            put("errorMessage", "")
            put("scheduledTime", 0L)
            put("networkRequirement", "ANY")
            put("directMediaUrl", "")
            put("customTitle", "Sample Video")
            put("audioUrl", "")
            put("parentTaskId", 0L)
        }
        rootArray.put(jsonObject)

        val jsonString = rootArray.toString()
        assertNotNull(jsonString)

        val parsedArray = JSONArray(jsonString)
        assertEquals(1, parsedArray.length())

        val parsedObj = parsedArray.getJSONObject(0)
        assertEquals("test_video.mp4", parsedObj.getString("fileName"))
        assertEquals("TikTok", parsedObj.getString("platform"))
        assertEquals("COMPLETED", parsedObj.getString("status"))
        assertEquals("https://www.tiktok.com/@user/video/123", parsedObj.getString("sourceUrl"))
        assertEquals("Sample Video", parsedObj.getString("customTitle"))
    }

    @Test
    fun historyBackupManager_preservesQualityVaultAndSanitizedHeaders() {
        val rawHeaders = JSONObject().apply {
            put("User-Agent", "SuzuTest/1.0")
            put("Referer", "https://example.com/watch")
            put("Cookie", "sessionid=secret_token")
            put("Authorization", "Bearer top_secret")
        }.toString()

        val entities = listOf(
            DownloadHistoryEntity(
                id = 10L,
                fileName = "secret_clip.mp4",
                platform = "Direct",
                mediaUri = "file:///data/user/0/com.suzu.downloader/files/vault/secret_clip.mp4",
                isVideo = true,
                timestamp = 1700000000123L,
                downloadedBytes = 4096L,
                totalBytes = 4096L,
                status = "COMPLETED",
                sourceUrl = "https://example.com/video",
                preferredQuality = "1080p",
                isVault = true,
                headersJson = rawHeaders,
            )
        )

        val exported = HistoryBackupManager.serializeHistoryToJsonArray(entities)
        assertEquals(1, exported.length())
        val obj = exported.getJSONObject(0)
        assertEquals("1080p", obj.getString("preferredQuality"))
        assertTrue(obj.getBoolean("isVault"))

        val exportedHeaders = JSONObject(obj.getString("headersJson"))
        assertEquals("SuzuTest/1.0", exportedHeaders.getString("User-Agent"))
        assertEquals("https://example.com/watch", exportedHeaders.getString("Referer"))
        assertFalse(exportedHeaders.has("Cookie"))
        assertFalse(exportedHeaders.has("Authorization"))

        val restored = HistoryBackupManager.parseHistoryFromJsonArray(exported) { fileName, originalUri, isVault ->
            if (isVault) originalUri else "content://resolved/$fileName"
        }
        assertEquals(1, restored.size)
        val restoredItem = restored[0]
        assertEquals("1080p", restoredItem.preferredQuality)
        assertTrue(restoredItem.isVault)
        assertNotNull(restoredItem.headersJson)
        assertFalse(restoredItem.headersJson!!.contains("secret_token"))
    }

    @Test
    fun sanitizeHeadersJsonForBackup_onlySensitiveHeaders_returnsNull() {
        val onlySecrets = JSONObject().apply {
            put("cookie", "abc=123")
            put("Authorization", "Bearer xyz")
        }.toString()

        assertNull(HistoryBackupManager.sanitizeHeadersJsonForBackup(onlySecrets))
    }

    @Test
    fun vaultPathTraversal_isBlockedBySanitizerAndCanonicalCheck() {
        val tempRoot = Files.createTempDirectory("vault_test").toFile()
        try {
            val vaultDir = File(tempRoot, "vault").apply { mkdirs() }

            assertNull(VaultManager.sanitizeVaultFileName("../secret.db"))
            assertNull(VaultManager.sanitizeVaultFileName("..\\shared_prefs\\cookies.xml"))
            assertNull(VaultManager.sanitizeVaultFileName(".."))
            assertNull(VaultManager.sanitizeVaultFileName("."))
            assertNull(VaultManager.sanitizeVaultFileName("   "))
            assertEquals("clip.mp4", VaultManager.sanitizeVaultFileName("nested/path/clip.mp4"))

            assertNull(VaultManager.resolveSafeVaultChild(vaultDir, "../outside.txt"))
            assertNull(VaultManager.resolveSafeVaultChild(vaultDir, "../../evil.xml"))
            val safeChild = VaultManager.resolveSafeVaultChild(vaultDir, "safe_video.mp4")
            assertNotNull(safeChild)
            assertTrue(safeChild!!.canonicalPath.startsWith("${vaultDir.canonicalPath}${File.separator}"))
        } finally {
            tempRoot.deleteRecursively()
        }
    }

    @Test
    fun fullBackupEnvelope_roundTripsV2AndSupportsLegacyV1Array() {
        val entities = listOf(
            DownloadHistoryEntity(
                id = 1L,
                fileName = "ep1.mp4",
                platform = "Direct",
                mediaUri = "content://media/1",
                isVideo = true,
                timestamp = 1700000000000L,
            )
        )
        val rawWatchQueue = JSONArray().put(
            JSONObject().apply {
                put("url", "https://cdn.example.com/ep1.m3u8")
                put("title", "Ep 1")
                put("headersJson", """{"Referer":"https://example.com","Cookie":"secret=123"}""")
            }
        )
        val extras = HistoryBackupManager.FullBackupExtras(
            musicRadio = JSONObject().put("dislikedArtists", JSONArray().put("Bad Artist")),
            lyricsOffsets = JSONObject().put("artist|song|180", -400L),
            watchQueue = rawWatchQueue,
            browserBookmarks = JSONArray().put(JSONObject().put("title", "Anime").put("url", "https://anime.test")),
            audioEffects = JSONObject().put("enabled", true).put("preset", "ROCK"),
            videoResumePositions = JSONArray().put(
                JSONObject().apply {
                    put("key", "stream:https://anime.test/ep1|ep1.mkv")
                    put("positionMs", 420_000L)
                    put("durationMs", 1_420_000L)
                    put("updatedAtMs", 1700000000000L)
                }
            ),
        )

        val envelope = HistoryBackupManager.buildFullBackupEnvelope(entities, extras, exportedAt = 12345L)
        assertEquals(2, envelope.getInt("version"))

        val (parsedHistory, parsedExtras) = HistoryBackupManager.parseBackupEnvelope(envelope.toString())
        assertEquals(1, parsedHistory.length())
        assertEquals("Bad Artist", parsedExtras.musicRadio?.getJSONArray("dislikedArtists")?.getString(0))
        assertEquals(-400L, parsedExtras.lyricsOffsets?.getLong("artist|song|180"))
        assertEquals("https://anime.test", parsedExtras.browserBookmarks?.getJSONObject(0)?.getString("url"))
        assertEquals("ROCK", parsedExtras.audioEffects?.getString("preset"))
        assertEquals(420_000L, parsedExtras.videoResumePositions?.getJSONObject(0)?.getLong("positionMs"))

        // Cookie pada Watch Queue juga harus disanitasi sebelum diekspor
        val sanitizedQueueHeaders = parsedExtras.watchQueue?.getJSONObject(0)?.getString("headersJson").orEmpty()
        assertTrue(sanitizedQueueHeaders.contains("Referer"))
        assertFalse(sanitizedQueueHeaders.contains("secret=123"))

        // Kompatibilitas balik format v1 (root JSONArray)
        val legacyRaw = HistoryBackupManager.serializeHistoryToJsonArray(entities).toString()
        val (legacyHistory, legacyExtras) = HistoryBackupManager.parseBackupEnvelope(legacyRaw)
        assertEquals(1, legacyHistory.length())
        assertNull(legacyExtras.musicRadio)
        assertNull(legacyExtras.watchQueue)
    }
}
