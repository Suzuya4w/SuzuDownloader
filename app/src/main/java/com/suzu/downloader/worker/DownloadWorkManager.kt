package com.suzu.downloader.worker

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.workDataOf
import kotlinx.coroutines.flow.Flow
import java.util.UUID
import java.util.concurrent.TimeUnit

/**
 * Helper orchestrator untuk mengantrekan pekerjaan pengunduhan ke WorkManager
 * dengan batasan jaringan (NetworkType.CONNECTED) dan kebijakan retry otomatis (Seksi 5.2).
 */
object DownloadWorkManager {

    /**
     * Memasukkan pekerjaan pengunduhan ke antrean WorkManager.
     */
    fun enqueue(context: Context, url: String, isAudioOnly: Boolean = false): UUID {
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.CONNECTED)
            .build()

        val inputData = workDataOf(
            DownloadWorker.KEY_URL to url.trim(),
            DownloadWorker.KEY_AUDIO_ONLY to isAudioOnly,
        )

        val workRequest = OneTimeWorkRequestBuilder<DownloadWorker>()
            .setConstraints(constraints)
            .setInputData(inputData)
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
