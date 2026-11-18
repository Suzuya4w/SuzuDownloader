package com.suzu.downloader.worker

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.widget.Toast
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.suzu.downloader.data.local.AppDatabase
import com.suzu.downloader.data.local.entity.DownloadHistoryEntity
import com.suzu.downloader.data.media.MediaStoreManager
import com.suzu.downloader.data.model.SupportedPlatform
import com.suzu.downloader.data.repository.DownloadRepository
import com.suzu.downloader.downloader.MultiThreadDownloadEngine
import com.suzu.downloader.scraper.PlatformDetector
import com.suzu.downloader.scraper.ScraperFactory
import java.io.File
import java.io.IOException

/**
 * Background Worker yang mengorkestrasi seluruh alur pengunduhan:
 * 1. Menerima URL target
 * 2. Evaluasi platform via PlatformDetector
 * 3. Ekstraksi raw media via Scraper Engine
 * 4. Pengunduhan multi-thread / streaming ke Cache Staging
 * 5. Finalisasi & publish ke MediaStore publik (IS_PENDING = 0)
 * 6. Pembersihan temp file cache
 * 7. Penyimpanan riwayat ke Room Database
 */
class DownloadWorker(
    appContext: Context,
    workerParams: WorkerParameters,
) : CoroutineWorker(appContext, workerParams) {

    companion object {
        const val KEY_URL = "key_target_url"
        const val KEY_TITLE = "key_media_title"
        const val KEY_PROGRESS = "key_progress"
        const val KEY_STATUS = "key_status"
        const val KEY_MEDIA_URI = "key_media_uri"
        const val KEY_ERROR = "key_error"

        const val TAG_DOWNLOAD = "suzu_download_task"
    }

    override suspend fun doWork(): Result {
        val targetUrl = inputData.getString(KEY_URL)?.trim().orEmpty()

        if (targetUrl.isBlank()) {
            showToast("Gagal: URL tidak boleh kosong")
            return Result.failure(workDataOf(KEY_ERROR to "URL tidak boleh kosong"))
        }

        // 1. Evaluasi jenis platform
        val platform = PlatformDetector.detectPlatform(targetUrl)
        if (platform == SupportedPlatform.UNKNOWN) {
            showToast("Gagal: Tautan tidak valid")
            return Result.failure(workDataOf(KEY_ERROR to "Tautan tidak valid"))
        }

        setProgress(workDataOf(KEY_PROGRESS to 5, KEY_STATUS to "Mengekstrak informasi media..."))

        // Inisialisasi komponen data & engine
        val database = AppDatabase.getInstance(applicationContext)
        val repository = DownloadRepository(database.downloadHistoryDao())
        val mediaStoreManager = MediaStoreManager(applicationContext)
        val downloadEngine = MultiThreadDownloadEngine()

        // 2. Ekstraksi raw media via Scraper Engine
        val scraper = ScraperFactory.getScraper(platform)
        val extractionResult = scraper.extract(targetUrl)

        if (extractionResult.isFailure) {
            val exception = extractionResult.exceptionOrNull()
            val errorMsg = exception?.message ?: "Gagal mengekstrak media"
            // Skenario Edge Case: Akun private atau link kadaluarsa (Seksi 6)
            showToast("Gagal: Akun Private atau Tautan Tidak Valid")
            return Result.failure(workDataOf(KEY_ERROR to errorMsg))
        }

        val mediaItem = extractionResult.getOrThrow()
        if (mediaItem.downloadUrls.isEmpty()) {
            showToast("Gagal: Tidak ditemukan tautan unduhan media")
            return Result.failure(workDataOf(KEY_ERROR to "Daftar URL media kosong"))
        }

        setProgress(workDataOf(KEY_PROGRESS to 15, KEY_STATUS to "Memulai pengunduhan file..."))

        var lastSavedUri: String? = null

        // 3. Unduh setiap item media (mendukung single & batch/carousel)
        for ((index, directUrl) in mediaItem.downloadUrls.withIndex()) {
            val displayName = if (mediaItem.downloadUrls.size > 1) {
                val dotIndex = mediaItem.title.lastIndexOf('.')
                if (dotIndex != -1) {
                    val base = mediaItem.title.substring(0, dotIndex)
                    val ext = mediaItem.title.substring(dotIndex)
                    "${base}_${index + 1}$ext"
                } else {
                    "${mediaItem.title}_${index + 1}"
                }
            } else {
                mediaItem.title
            }

            // Staging di cache privat aplikasi (Seksi 9.2)
            val tempFile = mediaStoreManager.createStagingTempFile(displayName)

            try {
                // Jalankan Universal Multi-Threaded Engine
                downloadEngine.download(
                    url = directUrl,
                    destinationFile = tempFile,
                    onProgress = { bytesRead, totalBytes ->
                        if (totalBytes > 0) {
                            val percent = ((bytesRead * 100) / totalBytes).toInt().coerceIn(15, 90)
                            setProgressAsync(
                                workDataOf(
                                    KEY_PROGRESS to percent,
                                    KEY_STATUS to "Mengunduh: $percent%",
                                )
                            )
                        }
                    },
                )
            } catch (e: IOException) {
                // Jika koneksi terputus di tengah jalan, minta WorkManager untuk retry otomatis saat online
                tempFile.delete()
                return Result.retry()
            } catch (e: Exception) {
                tempFile.delete()
                showToast("Gagal mengunduh: ${e.localizedMessage}")
                return Result.failure(workDataOf(KEY_ERROR to (e.localizedMessage ?: "Download error")))
            }

            // 4. Finalisasi: Transfer stream ke MediaStore publik & bersihkan cache
            setProgress(workDataOf(KEY_PROGRESS to 92, KEY_STATUS to "Menyimpan ke galeri..."))
            val mediaStoreUri = mediaStoreManager.saveToMediaStore(
                tempFile = tempFile,
                displayName = displayName,
                isVideo = mediaItem.isVideo,
            )

            if (mediaStoreUri == null) {
                tempFile.delete()
                showToast("Gagal menyimpan file ke penyimpanan publik")
                return Result.failure(workDataOf(KEY_ERROR to "Gagal menulis ke MediaStore"))
            }

            lastSavedUri = mediaStoreUri.toString()

            // 5. Simpan catatan ke Room Database
            val historyEntity = DownloadHistoryEntity(
                fileName = displayName,
                platform = mediaItem.sourcePlatform,
                thumbnailUri = mediaItem.thumbnailUri,
                mediaUri = lastSavedUri,
                isVideo = mediaItem.isVideo,
                timestamp = System.currentTimeMillis(),
            )
            repository.insert(historyEntity)
        }

        setProgress(workDataOf(KEY_PROGRESS to 100, KEY_STATUS to "Unduhan selesai"))
        showToast("Unduhan selesai: ${mediaItem.title}")

        return Result.success(
            workDataOf(
                KEY_TITLE to mediaItem.title,
                KEY_MEDIA_URI to (lastSavedUri ?: ""),
            )
        )
    }

    private fun showToast(message: String) {
        Handler(Looper.getMainLooper()).post {
            Toast.makeText(applicationContext, message, Toast.LENGTH_SHORT).show()
        }
    }
}
