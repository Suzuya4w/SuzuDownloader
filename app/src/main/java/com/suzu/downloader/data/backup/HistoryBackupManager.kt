package com.suzu.downloader.data.backup

import android.content.Context
import android.net.Uri
import com.suzu.downloader.data.local.dao.DownloadHistoryDao
import com.suzu.downloader.data.local.entity.DownloadHistoryEntity
import com.suzu.downloader.data.media.MediaStoreManager
import com.suzu.downloader.data.vault.VaultManager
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

    /**
     * Mengekspor seluruh riwayat unduhan yang tersimpan di Room Database ke berkas JSON.
     */
    suspend fun exportHistoryToJson(
        context: Context,
        destinationUri: Uri,
        historyList: List<DownloadHistoryEntity>,
    ): Result<Int> = withContext(Dispatchers.IO) {
        try {
            val rootArray = serializeHistoryToJsonArray(historyList)
            val jsonString = rootArray.toString(2)
            context.contentResolver.openOutputStream(destinationUri)?.use { outputStream ->
                OutputStreamWriter(outputStream, Charsets.UTF_8).use { writer ->
                    writer.write(jsonString)
                    writer.flush()
                }
            } ?: return@withContext Result.failure(Exception("Gagal membuka OutputStream untuk $destinationUri"))

            Result.success(historyList.size)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    /**
     * Mengimpor riwayat unduhan dari berkas JSON ke Room Database.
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
            val jsonString = context.contentResolver.openInputStream(sourceUri)?.use { inputStream ->
                BufferedReader(InputStreamReader(inputStream, Charsets.UTF_8)).use { reader ->
                    reader.readText()
                }
            } ?: return@withContext Result.failure(Exception("Gagal membuka InputStream dari $sourceUri"))

            val rootArray = JSONArray(jsonString)
            val vaultDir = VaultManager.getVaultDir(context)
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

            Result.success(entitiesToInsert.size)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }
}
