package com.suzu.downloader.worker

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.suzu.downloader.adblock.BraveAdblockManager
import com.suzu.downloader.data.preferences.UserPreferencesRepository
import java.util.concurrent.TimeUnit

/**
 * Worker berkala untuk memperbarui filter rules Brave Adblock dari remote (EasyList, uBlock, ABPindo)
 * setiap 3 hari dengan constraint jaringan CONNECTED, serta pembaruan langsung bila belum pernah diperbarui.
 */
class AdblockUpdateWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val result = BraveAdblockManager.getInstance(applicationContext).updateFilterLists(applicationContext)
        return if (result.isSuccess) {
            Result.success()
        } else {
            Result.retry()
        }
    }

    companion object {
        const val WORK_NAME = "adblock_filter_update_periodic"
        const val IMMEDIATE_WORK_NAME = "adblock_filter_update_immediate"
        private const val STALE_THRESHOLD_MS = 3L * 24L * 60L * 60L * 1000L

        fun schedulePeriodic(context: Context) {
            val constraints = Constraints.Builder()
                .setRequiredNetworkType(NetworkType.CONNECTED)
                .build()

            val request = PeriodicWorkRequestBuilder<AdblockUpdateWorker>(3, TimeUnit.DAYS)
                .setConstraints(constraints)
                .build()

            WorkManager.getInstance(context).enqueueUniquePeriodicWork(
                WORK_NAME,
                ExistingPeriodicWorkPolicy.UPDATE,
                request,
            )
        }

        /**
         * Memicu pembaruan filter Adblock satu kali di background jika pengguna belum pernah
         * memperbarui filter atau pembaruan terakhir sudah lebih dari 3 hari.
         */
        fun triggerImmediateIfStale(
            context: Context,
            nowMs: Long = System.currentTimeMillis(),
        ) {
            val lastUpdated = UserPreferencesRepository.getLastAdblockUpdateTimestampSync(context)
            val isStale = lastUpdated <= 0L || (nowMs - lastUpdated) > STALE_THRESHOLD_MS
            if (!isStale) return

            val constraints = Constraints.Builder()
                .setRequiredNetworkType(NetworkType.CONNECTED)
                .build()

            val oneTimeRequest = OneTimeWorkRequestBuilder<AdblockUpdateWorker>()
                .setConstraints(constraints)
                .build()

            WorkManager.getInstance(context).enqueueUniqueWork(
                IMMEDIATE_WORK_NAME,
                ExistingWorkPolicy.KEEP,
                oneTimeRequest,
            )
        }
    }
}
