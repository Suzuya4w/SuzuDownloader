package com.suzu.downloader.worker

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.workDataOf
import com.suzu.downloader.data.preferences.UserPreferencesRepository
import kotlinx.coroutines.flow.Flow
import java.util.Collections
import java.util.UUID
import java.util.concurrent.TimeUnit

/**
 * Helper orchestrator untuk mengantrekan pekerjaan pengunduhan ke WorkManager
 * dengan batasan jaringan dinamis (Wi-Fi Only / Connected) dan pelacakan jeda (Pause/Resume).
 */
object DownloadWorkManager {

    private val pausedWorkIds = Collections.synchronizedSet(mutableSetOf<String>())

    fun markAsPaused(workId: String) {
        pausedWorkIds.add(workId)
    }

    fun unmarkPaused(workId: String) {
        pausedWorkIds.remove(workId)
    }

    fun isPaused(workId: String): Boolean {
        return pausedWorkIds.contains(workId)
    }

    /**
     * Memasukkan pekerjaan pengunduhan ke antrean WorkManager.
     * Mendukung opsi customTitle dan directMediaUrl jika resolusi/format spesifik telah dipilih pengguna.
     */
    fun enqueue(
        context: Context,
        url: String,
        isAudioOnly: Boolean = false,
        customTitle: String? = null,
        directMediaUrl: String? = null,
        thumbnailUri: String? = null,
        audioUrl: String? = null,
    ): UUID {
        val isWifiOnly = UserPreferencesRepository.getDownloadOnlyWifiSync(context)
        val networkType = if (isWifiOnly) NetworkType.UNMETERED else NetworkType.CONNECTED

        val constraints = Constraints.Builder()
            .setRequiredNetworkType(networkType)
            .build()

        val inputBuilder = androidx.work.Data.Builder()
            .putString(DownloadWorker.KEY_URL, url.trim())
            .putBoolean(DownloadWorker.KEY_AUDIO_ONLY, isAudioOnly)

        if (!customTitle.isNullOrBlank()) {
            inputBuilder.putString(DownloadWorker.KEY_CUSTOM_TITLE, customTitle)
        }
        if (!directMediaUrl.isNullOrBlank()) {
            inputBuilder.putString(DownloadWorker.KEY_DIRECT_URL, directMediaUrl)
        }
        if (!thumbnailUri.isNullOrBlank()) {
            inputBuilder.putString(DownloadWorker.KEY_THUMBNAIL_URL, thumbnailUri)
        }
        if (!audioUrl.isNullOrBlank()) {
            inputBuilder.putString(DownloadWorker.KEY_AUDIO_URL, audioUrl)
        }

        val workRequest = OneTimeWorkRequestBuilder<DownloadWorker>()
            .setConstraints(constraints)
            .setInputData(inputBuilder.build())
            .setBackoffCriteria(
                BackoffPolicy.EXPONENTIAL,
                15,
                TimeUnit.SECONDS,
            )
            .addTag(DownloadWorker.TAG_DOWNLOAD)
            .addTag("url_${url.hashCode()}")
            .build()

        WorkManager.getInstance(context).enqueue(workRequest)
        return workRequest.id
    }

    /**
     * Mengamati seluruh tugas pengunduhan yang sedang berjalan atau selesai.
     */
    fun getDownloadTasksFlow(context: Context): Flow<List<WorkInfo>> {
        return WorkManager.getInstance(context)
            .getWorkInfosByTagFlow(DownloadWorker.TAG_DOWNLOAD)
    }

    /**
     * Membatalkan pengunduhan berdasarkan ID tugas WorkManager.
     */
    fun cancelDownload(context: Context, workId: UUID) {
        WorkManager.getInstance(context).cancelWorkById(workId)
    }
}
