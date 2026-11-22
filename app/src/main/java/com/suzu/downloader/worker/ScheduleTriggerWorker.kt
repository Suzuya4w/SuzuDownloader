package com.suzu.downloader.worker

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.suzu.downloader.data.local.AppDatabase
import com.suzu.downloader.orchestrator.QueueOrchestrator

/**
 * Worker pemicu penjadwalan unduhan.
 * Dieksekusi otomatis oleh WorkManager pada waktu target (misal pukul 01:00 dini hari)
 * dengan setInitialDelay tanpa memerlukan izin khusus SCHEDULE_EXACT_ALARM.
 * Mengubah status entri SCHEDULED yang sudah jatuh tempo menjadi QUEUED dan memicu QueueOrchestrator.
 */
class ScheduleTriggerWorker(
    appContext: Context,
    workerParams: WorkerParameters,
) : CoroutineWorker(appContext, workerParams) {

    override suspend fun doWork(): Result {
        val database = AppDatabase.getInstance(applicationContext)
        val dao = database.downloadHistoryDao()
        val now = System.currentTimeMillis()

        // 1. Ubah status seluruh tugas SCHEDULED yang jatuh tempo menjadi QUEUED
        dao.activateScheduledTasks(now)

        // 2. Minta QueueOrchestrator memeriksa slot unduhan simultan dan mendispatch tugas
        QueueOrchestrator.dispatchNext(applicationContext)

        return Result.success()
    }
}
