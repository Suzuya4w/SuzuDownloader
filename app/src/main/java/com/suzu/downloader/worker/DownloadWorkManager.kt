package com.suzu.downloader.worker

import android.content.Context
import androidx.work.WorkInfo
import androidx.work.WorkManager
import com.suzu.downloader.orchestrator.QueueOrchestrator
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch
import java.util.Collections
import java.util.UUID

/**
 * Helper orchestrator untuk mengantrekan pekerjaan pengunduhan ke QueueOrchestrator
 * dengan batasan konkurensi, Just-in-Time scraping, dan penjadwalan terpadu.
 */
object DownloadWorkManager {

    private val pausedWorkIds = Collections.synchronizedSet(mutableSetOf<String>())
    private val scope = CoroutineScope(Dispatchers.IO)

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
     * Memasukkan pekerjaan pengunduhan ke QueueOrchestrator (Room single source of truth).
     */
    fun enqueue(
        context: Context,
        url: String,
        isAudioOnly: Boolean = false,
        customTitle: String? = null,
        directMediaUrl: String? = null,
        thumbnailUri: String? = null,
        audioUrl: String? = null,
        scheduledTime: Long? = null,
        networkRequirement: String = "ANY",
    ): UUID {
        val workId = UUID.randomUUID()
        scope.launch {
            QueueOrchestrator.enqueue(
                context = context,
                url = url,
                isAudioOnly = isAudioOnly,
                customTitle = customTitle,
                directMediaUrl = directMediaUrl,
                thumbnailUri = thumbnailUri,
                audioUrl = audioUrl,
                scheduledTime = scheduledTime,
                networkRequirement = networkRequirement,
            )
        }
        return workId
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
