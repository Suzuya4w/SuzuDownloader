package com.suzu.downloader.data.backup

import com.suzu.downloader.R
import com.suzu.downloader.ui.util.AppStrings

import android.content.Context
import android.net.Uri
import com.suzu.downloader.data.local.dao.DownloadHistoryDao
import com.suzu.downloader.data.local.entity.DownloadHistoryEntity
import com.suzu.downloader.data.media.MediaStoreManager
import com.suzu.downloader.data.repository.BrowserBookmarkRepository
import com.suzu.downloader.data.repository.MusicRadioRepository
import com.suzu.downloader.data.repository.StreamPlaylistRepository
import com.suzu.downloader.data.repository.VideoPlaybackPositionRepository
import com.suzu.downloader.data.vault.VaultManager
import com.suzu.downloader.music.LyricsClient
import com.suzu.downloader.service.AudioEffectsController
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.File
import java.io.InputStreamReader
import java.io.OutputStreamWriter

object HistoryBackupManager {

    private val sensitiveHeaderNames = setOf(
        "cookie",
        "authorization",
        "proxy-authorization",
        "x-csrf-token",
    )

    /**
     * Menghapus header sensitif (mis. Cookie, Authorization) sebelum mengekspor headersJson ke berkas backup plaintext.
     */
    internal fun sanitizeHeadersJsonForBackup(headersJson: String?): String? {
        if (headersJson.isNullOrBlank()) return null
        return try {
            val source = JSONObject(headersJson)
            val sanitized = JSONObject()
            val keys = source.keys()
            while (keys.hasNext()) {
                val key = keys.next()
                if (key.lowercase() !in sensitiveHeaderNames) {
                    val value = source.optString(key, "")
                    if (value.isNotBlank()) {
                        sanitized.put(key, value)
                    }
                }
            }
            if (sanitized.length() > 0) sanitized.toString() else null
        } catch (_: Exception) {
            null
        }
    }

    internal fun serializeHistoryToJsonArray(historyList: List<DownloadHistoryEntity>): JSONArray {
        val rootArray = JSONArray()
        for (item in historyList) {
            val sanitizedHeaders = sanitizeHeadersJsonForBackup(item.headersJson)
            val jsonObject = JSONObject().apply {
                put("id", item.id)
                put("fileName", item.fileName)
                put("platform", item.platform)
                put("thumbnailUri", item.thumbnailUri ?: "")
                put("mediaUri", item.mediaUri)
                put("isVideo", item.isVideo)
                put("timestamp", item.timestamp)
                put("downloadedBytes", item.downloadedBytes)
                put("totalBytes", item.totalBytes)
                put("status", item.status)
                put("sourceUrl", item.sourceUrl ?: "")
                put("isAudioOnly", item.isAudioOnly)
                put("errorMessage", item.errorMessage ?: "")
                put("scheduledTime", item.scheduledTime ?: 0L)
                put("networkRequirement", item.networkRequirement)
                put("directMediaUrl", item.directMediaUrl ?: "")
                put("customTitle", item.customTitle ?: "")
                put("audioUrl", item.audioUrl ?: "")
                put("parentTaskId", item.parentTaskId ?: 0L)
                put("preferredQuality", item.preferredQuality ?: "")
                put("isVault", item.isVault)
                put("headersJson", sanitizedHeaders ?: "")
            }
            rootArray.put(jsonObject)
        }
        return rootArray
    }

    internal fun parseHistoryFromJsonArray(
        rootArray: JSONArray,
        resolveMediaUri: (fileName: String, originalMediaUri: String, isVault: Boolean) -> String,
    ): List<DownloadHistoryEntity> {
        val entitiesToInsert = mutableListOf<DownloadHistoryEntity>()
        for (i in 0 until rootArray.length()) {
            val obj = rootArray.optJSONObject(i) ?: continue

            val fileName = obj.optString("fileName", "")
            if (fileName.isBlank()) continue

            val originalMediaUri = obj.optString("mediaUri", "")
            val sourceUrl = obj.optString("sourceUrl", "").ifBlank { null }
            val isVaultItem = obj.optBoolean("isVault", false)
            val finalMediaUri = resolveMediaUri(fileName, originalMediaUri, isVaultItem)

            val entity = DownloadHistoryEntity(
                id = 0L, // Auto-generate ID baru di database lokal untuk mencegah bentrok
                fileName = fileName,
                platform = obj.optString("platform", "Unknown"),
                thumbnailUri = obj.optString("thumbnailUri", "").ifBlank { null },
                mediaUri = finalMediaUri,
                isVideo = obj.optBoolean("isVideo", true),
                timestamp = obj.optLong("timestamp", System.currentTimeMillis()),
                downloadedBytes = obj.optLong("downloadedBytes", 0L),
                totalBytes = obj.optLong("totalBytes", 0L),
                status = obj.optString("status", "COMPLETED"),
                sourceUrl = sourceUrl,
                isAudioOnly = obj.optBoolean("isAudioOnly", false),
                errorMessage = obj.optString("errorMessage", "").ifBlank { null },
                scheduledTime = obj.optLong("scheduledTime", 0L).takeIf { it > 0L },
                networkRequirement = obj.optString("networkRequirement", "ANY"),
                directMediaUrl = obj.optString("directMediaUrl", "").ifBlank { null },
                customTitle = obj.optString("customTitle", "").ifBlank { null },
                audioUrl = obj.optString("audioUrl", "").ifBlank { null },
                parentTaskId = obj.optLong("parentTaskId", 0L).takeIf { it > 0L },
                preferredQuality = obj.optString("preferredQuality", "").ifBlank { null },
                isVault = isVaultItem,
                headersJson = obj.optString("headersJson", "").ifBlank { null },
            )

            entitiesToInsert.add(entity)
        }
        return entitiesToInsert
    }

    private const val BACKUP_FORMAT_ID = "suzu_full_backup"
    private const val BACKUP_VERSION = 2
    private const val FILE_MUSIC_RADIO = "suzu_music_radio.json"
    private const val FILE_LYRICS_OFFSETS = "lyrics_offsets_v1.json"
    private const val FILE_WATCH_QUEUE = "stream_watch_queue.json"
    private const val FILE_BROWSER_BOOKMARKS = "browser_bookmarks.json"
    private const val FILE_AUDIO_EFFECTS = "suzu_audio_effects.json"
    private const val FILE_VIDEO_RESUME = "video_resume_positions.json"

    internal data class FullBackupExtras(
        val musicRadio: JSONObject? = null,
        val lyricsOffsets: JSONObject? = null,
        val watchQueue: JSONArray? = null,
        val browserBookmarks: JSONArray? = null,
        val audioEffects: JSONObject? = null,
        val videoResumePositions: JSONArray? = null,
    )

    internal fun buildFullBackupEnvelope(
        historyList: List<DownloadHistoryEntity>,
        extras: FullBackupExtras = FullBackupExtras(),
        exportedAt: Long = System.currentTimeMillis(),
    ): JSONObject {
        return JSONObject().apply {
            put("format", BACKUP_FORMAT_ID)
            put("version", BACKUP_VERSION)
            put("exportedAt", exportedAt)
            put("history", serializeHistoryToJsonArray(historyList))
            extras.musicRadio?.let { put("musicRadio", it) }
            extras.lyricsOffsets?.let { put("lyricsOffsets", it) }
            extras.watchQueue?.let { put("watchQueue", sanitizeWatchQueueArray(it)) }
            extras.browserBookmarks?.let { put("browserBookmarks", it) }
            extras.audioEffects?.let { put("audioEffects", it) }
            extras.videoResumePositions?.let { put("videoResumePositions", it) }
        }
    }

    internal fun sanitizeWatchQueueArray(source: JSONArray): JSONArray {
        val result = JSONArray()
        for (i in 0 until source.length()) {
            val obj = source.optJSONObject(i) ?: continue
            val copy = JSONObject(obj.toString())
            val sanitized = sanitizeHeadersJsonForBackup(copy.optString("headersJson", ""))
            copy.put("headersJson", sanitized ?: "")
            result.put(copy)
        }
        return result
    }

    internal fun parseBackupEnvelope(rawJson: String): Pair<JSONArray, FullBackupExtras> {
        val trimmed = rawJson.trim()
        if (trimmed.startsWith("[")) {
            return JSONArray(trimmed) to FullBackupExtras()
        }
        val root = JSONObject(trimmed)
        val historyArr = root.optJSONArray("history") ?: JSONArray()
        val extras = FullBackupExtras(
            musicRadio = root.optJSONObject("musicRadio"),
            lyricsOffsets = root.optJSONObject("lyricsOffsets"),
            watchQueue = root.optJSONArray("watchQueue"),
            browserBookmarks = root.optJSONArray("browserBookmarks"),
            audioEffects = root.optJSONObject("audioEffects"),
            videoResumePositions = root.optJSONArray("videoResumePositions"),
        )
        return historyArr to extras
    }

    private fun readJsonObjectFile(filesDir: File, fileName: String): JSONObject? {
        val file = File(filesDir, fileName)
        if (!file.exists() || file.length() <= 0L) return null
        return try {
            JSONObject(file.readText(Charsets.UTF_8))
        } catch (_: Exception) {
            null
        }
    }

    private fun readJsonArrayFile(filesDir: File, fileName: String): JSONArray? {
        val file = File(filesDir, fileName)
        if (!file.exists() || file.length() <= 0L) return null
        return try {
            JSONArray(file.readText(Charsets.UTF_8))
        } catch (_: Exception) {
            null
        }
    }

    private fun writeFileAtomically(filesDir: File, fileName: String, content: String) {
        val target = File(filesDir, fileName)
        val tmp = File(filesDir, "$fileName.tmp")
        tmp.writeText(content, Charsets.UTF_8)
        if (target.exists()) target.delete()
        if (!tmp.renameTo(target)) {
            tmp.copyTo(target, overwrite = true)
            tmp.delete()
        }
    }

    /**
     * Mengekspor backup penuh aplikasi (riwayat unduhan, playlist/selera musik, offset lirik,
     * Watch Queue, bookmark browser, dan konfigurasi EQ) ke berkas JSON v2.
     */
    suspend fun exportHistoryToJson(
        context: Context,
        destinationUri: Uri,
        historyList: List<DownloadHistoryEntity>,
    ): Result<Int> = withContext(Dispatchers.IO) {
        try {
            val filesDir = context.applicationContext.filesDir
            val extras = FullBackupExtras(
                musicRadio = readJsonObjectFile(filesDir, FILE_MUSIC_RADIO),
                lyricsOffsets = readJsonObjectFile(filesDir, FILE_LYRICS_OFFSETS),
                watchQueue = readJsonArrayFile(filesDir, FILE_WATCH_QUEUE),
                browserBookmarks = readJsonArrayFile(filesDir, FILE_BROWSER_BOOKMARKS),
                audioEffects = readJsonObjectFile(filesDir, FILE_AUDIO_EFFECTS),
                videoResumePositions = readJsonArrayFile(filesDir, FILE_VIDEO_RESUME),
            )
            val envelope = buildFullBackupEnvelope(historyList, extras)
            val jsonString = envelope.toString(2)
            context.contentResolver.openOutputStream(destinationUri)?.use { outputStream ->
                OutputStreamWriter(outputStream, Charsets.UTF_8).use { writer ->
                    writer.write(jsonString)
                    writer.flush()
                }
            } ?: return@withContext Result.failure(Exception(AppStrings.get(R.string.err_backup_open_output, "Failed to open OutputStream for %s", destinationUri.toString())))

            val totalExported = historyList.size +
                (extras.watchQueue?.length() ?: 0) +
                (extras.browserBookmarks?.length() ?: 0) +
                (extras.musicRadio?.optJSONArray("savedPlaylists")?.length() ?: 0)
            Result.success(totalExported)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    /**
     * Mengimpor backup JSON (mendukung format lama v1 berupa JSONArray riwayat maupun format v2 Full Backup).
     * Memeriksa keberadaan file fisik di perangkat baru:
     * Jika file tidak ditemukan (URI MediaStore lama mati di perangkat baru),
     * mediaUri dikosongkan agar UI menampilkan tombol "Unduh Ulang".
     */
    suspend fun importHistoryFromJson(
        context: Context,
        sourceUri: Uri,
        dao: DownloadHistoryDao,
        mediaStoreManager: MediaStoreManager = MediaStoreManager(context),
    ): Result<Int> = withContext(Dispatchers.IO) {
        try {
            val appContext = context.applicationContext
            val jsonString = context.contentResolver.openInputStream(sourceUri)?.use { inputStream ->
                BufferedReader(InputStreamReader(inputStream, Charsets.UTF_8)).use { reader ->
                    reader.readText()
                }
            } ?: return@withContext Result.failure(Exception(AppStrings.get(R.string.err_backup_open_input, "Failed to open InputStream from %s", sourceUri.toString())))

            val (rootArray, extras) = parseBackupEnvelope(jsonString)
            val vaultDir = VaultManager.getVaultDir(appContext)
            val entitiesToInsert = parseHistoryFromJsonArray(rootArray) { fileName, originalMediaUri, isVault ->
                if (isVault) {
                    val candidate = VaultManager.resolveSafeVaultChild(vaultDir, fileName)
                    if (candidate != null && candidate.exists()) Uri.fromFile(candidate).toString() else ""
                } else {
                    mediaStoreManager.findMediaStoreUri(originalMediaUri, fileName)?.toString() ?: ""
                }
            }

            if (entitiesToInsert.isNotEmpty()) {
                dao.insertAll(entitiesToInsert.sortedByDescending { it.timestamp })
            }

            var extraRestoredCount = 0
            val filesDir = appContext.filesDir

            extras.musicRadio?.let { musicObj ->
                val parsedMusic = MusicPlaylistBackupManager.parsePayloadFromJsonObject(musicObj)
                val allLocalHistory = try {
                    dao.getAllHistoryList()
                } catch (_: Exception) {
                    entitiesToInsert
                }
                val summary = MusicPlaylistBackupManager.applyImportedPayload(
                    context = appContext,
                    payload = parsedMusic,
                    mergeExisting = true,
                    localHistoryOverride = allLocalHistory,
                ).getOrNull()
                extraRestoredCount += summary?.playlistsImported
                    ?: (musicObj.optJSONArray("savedPlaylists")?.length() ?: 0)
            }

            extras.lyricsOffsets?.let { offsetsObj ->
                writeFileAtomically(filesDir, FILE_LYRICS_OFFSETS, offsetsObj.toString(2))
                LyricsClient.reloadOffsetsFromDisk(appContext)
            }

            extras.watchQueue?.let { queueArr ->
                writeFileAtomically(filesDir, FILE_WATCH_QUEUE, sanitizeWatchQueueArray(queueArr).toString(2))
                StreamPlaylistRepository.reloadFromDisk(appContext)
                extraRestoredCount += queueArr.length()
            }

            extras.browserBookmarks?.let { bmArr ->
                BrowserBookmarkRepository.init(appContext)
                val parsed = BrowserBookmarkRepository.parseBookmarks(bmArr.toString())
                extraRestoredCount += BrowserBookmarkRepository.replaceAllForImport(parsed, mergeExisting = true)
            }

            extras.audioEffects?.let { eqObj ->
                writeFileAtomically(filesDir, FILE_AUDIO_EFFECTS, eqObj.toString(2))
                AudioEffectsController.reloadFromDisk(appContext)
            }

            extras.videoResumePositions?.let { resumeArr ->
                writeFileAtomically(filesDir, FILE_VIDEO_RESUME, resumeArr.toString())
                VideoPlaybackPositionRepository.reloadFromDisk(appContext)
            }

            Result.success(entitiesToInsert.size + extraRestoredCount)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }
}
