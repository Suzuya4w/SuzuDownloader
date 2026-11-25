package com.suzu.downloader.data.backup

import android.content.Context
import android.net.Uri
import com.suzu.downloader.data.local.dao.DownloadHistoryDao
import com.suzu.downloader.data.local.entity.DownloadHistoryEntity
import com.suzu.downloader.data.media.MediaStoreManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.OutputStreamWriter

object HistoryBackupManager {

    /**
     * Mengekspor seluruh riwayat unduhan yang tersimpan di Room Database ke berkas JSON.
     */
    suspend fun exportHistoryToJson(
        context: Context,
        destinationUri: Uri,
        historyList: List<DownloadHistoryEntity>,
    ): Result<Int> = withContext(Dispatchers.IO) {
        try {
            val rootArray = JSONArray()

            for (item in historyList) {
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
                }
                rootArray.put(jsonObject)
            }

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
            val entitiesToInsert = mutableListOf<DownloadHistoryEntity>()

            for (i in 0 until rootArray.length()) {
                val obj = rootArray.optJSONObject(i) ?: continue

                val fileName = obj.optString("fileName", "")
                if (fileName.isBlank()) continue

                val originalMediaUri = obj.optString("mediaUri", "")
                val sourceUrl = obj.optString("sourceUrl", "").ifBlank { null }

                // Cek apakah file fisik masih ada di storage HP saat ini (via URI atau nama file)
                val resolvedUri = mediaStoreManager.findMediaStoreUri(originalMediaUri, fileName)
                val finalMediaUri = resolvedUri?.toString() ?: ""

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
                )

                entitiesToInsert.add(entity)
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
