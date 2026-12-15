package com.suzu.downloader.orchestrator

import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.workDataOf
import com.suzu.downloader.data.local.AppDatabase
import com.suzu.downloader.data.local.entity.DownloadHistoryEntity
import com.suzu.downloader.data.model.MediaItem
import com.suzu.downloader.data.preferences.UserPreferencesRepository
import com.suzu.downloader.scraper.PlatformDetector
import com.suzu.downloader.worker.DownloadWorker
import com.suzu.downloader.worker.ScheduleTriggerWorker
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.UUID
import java.util.concurrent.TimeUnit

/**
 * Single source of truth orchestrator yang mengelola antrean pengunduhan (QUEUED -> RUNNING).
 * Menjamin maksimal N tugas (Max Concurrent) yang berjalan serentak ke WorkManager.
 * Menghindari ExistingWorkPolicy.APPEND untuk mencegah rantai macet (head-of-line blocking).
 */
object QueueOrchestrator {

    private val mutex = Mutex()
    private val orchestratorScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /**
     * Meminta orchestrator memeriksa antrean di latar belakang dan mendispatch tugas jika slot tersedia.
     */
    fun dispatchNext(context: Context) {
        val appContext = context.applicationContext
        orchestratorScope.launch {
            checkAndDispatch(appContext)
        }
    }

    /**
     * Memasukkan tugas unduhan tunggal ke antrean Room Database.
     * Menggunakan Just-in-Time Scraping: menyimpan URL asli jika directMediaUrl belum ada.
     */
    suspend fun enqueue(
        context: Context,
        url: String,
        isAudioOnly: Boolean = false,
        customTitle: String? = null,
        directMediaUrl: String? = null,
        thumbnailUri: String? = null,
        audioUrl: String? = null,
        scheduledTime: Long? = null,
        networkRequirement: String = "ANY",
        preferredQuality: String? = null,
        isVault: Boolean = false,
        headersJson: String? = null,
    ): Long = mutex.withLock {
        val database = AppDatabase.getInstance(context)
        val dao = database.downloadHistoryDao()
        val trimmedUrl = url.trim()
        val trimmedDirect = directMediaUrl?.trim()

        // Cegah duplikasi jika tugas dengan URL media/sumber yang sama sedang QUEUED atau RUNNING
        val activeTasks = dao.getTasksByStatus("QUEUED") + dao.getTasksByStatus("RUNNING")
        val existing = activeTasks.firstOrNull { task ->
            (!trimmedDirect.isNullOrBlank() && !task.directMediaUrl.isNullOrBlank() &&
                task.directMediaUrl!!.substringBefore('?') == trimmedDirect.substringBefore('?')) ||
            (trimmedDirect.isNullOrBlank() && task.sourceUrl == trimmedUrl && task.isAudioOnly == isAudioOnly) ||
            (!trimmedDirect.isNullOrBlank() && task.sourceUrl == trimmedUrl && task.isAudioOnly == isAudioOnly)
        }

        if (existing != null) {
            // Jika tugas sebelumnya belum memiliki directMediaUrl, perbarui dengan URL langsung yang baru
            if (existing.directMediaUrl.isNullOrBlank() && !trimmedDirect.isNullOrBlank()) {
                dao.updateDirectMediaUrl(existing.id, trimmedDirect)
            }
            dispatchNext(context)
            return@withLock existing.id
        }

        val platform = PlatformDetector.detectPlatform(trimmedUrl).displayName

        val isScheduled = scheduledTime != null && scheduledTime > System.currentTimeMillis()
        val initialStatus = if (isScheduled) "SCHEDULED" else "QUEUED"

        val title = customTitle?.takeIf { it.isNotBlank() }
            ?: (trimmedUrl.substringAfterLast('/').substringBefore('?').takeIf { it.isNotBlank() } ?: "Download")

        val lowerTitle = title.substringBefore('?').lowercase()
        val lowerDirect = trimmedDirect?.substringBefore('?')?.lowercase().orEmpty()
        val isExplicitImage = lowerTitle.endsWith(".jpg") || lowerTitle.endsWith(".jpeg") ||
            lowerTitle.endsWith(".png") || lowerTitle.endsWith(".webp") || lowerTitle.endsWith(".gif") ||
            lowerDirect.endsWith(".jpg") || lowerDirect.endsWith(".jpeg") ||
            lowerDirect.endsWith(".png") || lowerDirect.endsWith(".webp") || lowerDirect.endsWith(".gif")

        val entity = DownloadHistoryEntity(
            fileName = title,
            platform = platform,
            thumbnailUri = thumbnailUri,
            mediaUri = "",
            isVideo = !isAudioOnly && !isExplicitImage,
            timestamp = System.currentTimeMillis(),
            status = initialStatus,
            sourceUrl = trimmedUrl,
            isAudioOnly = isAudioOnly,
            scheduledTime = if (isScheduled) scheduledTime else null,
            networkRequirement = networkRequirement,
            directMediaUrl = trimmedDirect,
            customTitle = customTitle,
            audioUrl = audioUrl,
            preferredQuality = preferredQuality,
            isVault = isVault,
            headersJson = headersJson,
        )

        val insertedId = dao.insert(entity)

        if (isScheduled) {
            scheduledTime?.let { scheduleTrigger(context, it) }
        } else {
            dispatchNext(context)
        }

        return@withLock insertedId
    }

    /**
     * Memasukkan sekumpulan URL sekaligus (Batch Download) ke antrean Room Database.
     * Tidak melakukan scraping di awal (mencegah lonjakan HTTP 429 dan URL CDN hangus).
     */
    suspend fun enqueueBatch(
        context: Context,
        urls: List<String>,
        isAudioOnly: Boolean = false,
        scheduledTime: Long? = null,
        networkRequirement: String = "ANY",
        preferredQuality: String? = null,
        isVault: Boolean = false,
    ): List<Long> = mutex.withLock {
        if (urls.isEmpty()) return@withLock emptyList()

        val database = AppDatabase.getInstance(context)
        val dao = database.downloadHistoryDao()
        val isScheduled = scheduledTime != null && scheduledTime > System.currentTimeMillis()
        val initialStatus = if (isScheduled) "SCHEDULED" else "QUEUED"
        val insertedIds = mutableListOf<Long>()
        val activeTasks = dao.getTasksByStatus("QUEUED") + dao.getTasksByStatus("RUNNING")

        for ((index, url) in urls.withIndex()) {
            val trimmedUrl = url.trim()
            if (trimmedUrl.isBlank()) continue

            // Hindari duplikasi tugas yang sudah aktif
            val existing = activeTasks.firstOrNull { task ->
                task.sourceUrl == trimmedUrl && task.isAudioOnly == isAudioOnly
            }
            if (existing != null) {
                insertedIds.add(existing.id)
                continue
            }

            val platform = PlatformDetector.detectPlatform(trimmedUrl).displayName
            val title = trimmedUrl.substringAfterLast('/').substringBefore('?').takeIf { it.isNotBlank() }
                ?: "Download_${System.currentTimeMillis()}_${index + 1}"

            val entity = DownloadHistoryEntity(
                fileName = title,
                platform = platform,
                thumbnailUri = null,
                mediaUri = "",
                isVideo = !isAudioOnly,
                timestamp = System.currentTimeMillis() + index, // jaminan urutan antrean stabil
                status = initialStatus,
                sourceUrl = trimmedUrl,
                isAudioOnly = isAudioOnly,
                scheduledTime = if (isScheduled) scheduledTime else null,
                networkRequirement = networkRequirement,
                preferredQuality = preferredQuality,
                isVault = isVault,
            )

            insertedIds.add(dao.insert(entity))
        }

        if (isScheduled) {
            scheduledTime?.let { scheduleTrigger(context, it) }
        } else {
            dispatchNext(context)
        }

        return@withLock insertedIds
    }

    /**
     * Memecah unduhan carousel multi-item menjadi entri anak individual di Room.
     * Memastikan setiap item foto/video tetap tunduk pada batas maksimal koneksi simultan.
     */
    suspend fun enqueueCarousel(
        context: Context,
        mediaItem: MediaItem,
        isVault: Boolean = false,
        companionAudioUrls: List<String?> = emptyList(),
    ): List<Long> {
        val database = AppDatabase.getInstance(context)
        val dao = database.downloadHistoryDao()
        val insertedIds = mutableListOf<Long>()

        val baseTitle = mediaItem.title.substringBeforeLast('.')
        val ext = mediaItem.title.substringAfterLast('.', if (mediaItem.isVideo) "mp4" else "jpg")
        val headersJson = mediaItem.customHeaders
            .takeIf { it.isNotEmpty() }
            ?.let { org.json.JSONObject(it).toString() }

        for ((index, directUrl) in mediaItem.downloadUrls.withIndex()) {
            val slideTitle = "${baseTitle}_${index + 1}.$ext"
            val entity = DownloadHistoryEntity(
                fileName = slideTitle,
                platform = mediaItem.sourcePlatform,
                thumbnailUri = mediaItem.thumbnailUri,
                mediaUri = "",
                isVideo = mediaItem.isVideo,
                timestamp = System.currentTimeMillis() + index,
                status = "QUEUED",
                sourceUrl = mediaItem.sourceUrl ?: directUrl,
                isAudioOnly = false,
                directMediaUrl = directUrl,
                customTitle = slideTitle,
                audioUrl = companionAudioUrls.getOrNull(index),
                isVault = isVault,
                headersJson = headersJson,
            )
            insertedIds.add(dao.insert(entity))
        }

        dispatchNext(context)
        return insertedIds
    }

    /**
     * Mengatur trigger WorkManager & AlarmManager untuk penjadwalan unduhan.
     * Menggunakan dual-trigger: AlarmManager RTC_WAKEUP untuk membangunkan CPU dari Deep Doze,
     * serta WorkManager untuk persistensi antar-reboot dan manajemen batasan jaringan.
     */
    fun scheduleTrigger(context: Context, targetTimestamp: Long) {
        val delayMs = (targetTimestamp - System.currentTimeMillis()).coerceAtLeast(0L)
        val workRequest = OneTimeWorkRequestBuilder<ScheduleTriggerWorker>()
            .setInitialDelay(delayMs, TimeUnit.MILLISECONDS)
            .addTag("schedule_trigger")
            .build()

        WorkManager.getInstance(context).enqueueUniqueWork(
            "schedule_trigger_$targetTimestamp",
            ExistingWorkPolicy.REPLACE,
            workRequest,
        )

        // AlarmManager Wakeup Trigger (bangun tepat waktu bahkan dalam Deep Doze / layar mati)
        try {
            val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as? android.app.AlarmManager
            if (alarmManager != null && targetTimestamp > System.currentTimeMillis()) {
                val intent = Intent(context, com.suzu.downloader.receiver.ScheduleAlarmReceiver::class.java).apply {
                    action = "com.suzu.downloader.ACTION_TRIGGER_SCHEDULE"
                }
                val pendingIntent = android.app.PendingIntent.getBroadcast(
                    context,
                    targetTimestamp.hashCode(),
                    intent,
                    android.app.PendingIntent.FLAG_UPDATE_CURRENT or android.app.PendingIntent.FLAG_IMMUTABLE,
                )
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                    alarmManager.setAndAllowWhileIdle(android.app.AlarmManager.RTC_WAKEUP, targetTimestamp, pendingIntent)
                } else {
                    alarmManager.set(android.app.AlarmManager.RTC_WAKEUP, targetTimestamp, pendingIntent)
                }
            }
        } catch (_: Exception) {}
    }

    /**
     * Membatalkan tugas unduhan berdasarkan workId WorkManager (misal dari notifikasi).
     */
    suspend fun cancelByWorkId(context: Context, workId: String) {
        val database = AppDatabase.getInstance(context)
        val dao = database.downloadHistoryDao()
        val task = dao.getByWorkId(workId)
        if (task != null) {
            cancelTask(context, task.id)
        } else {
            try {
                WorkManager.getInstance(context).cancelWorkById(UUID.fromString(workId))
            } catch (_: Exception) {}
            dispatchNext(context)
        }
    }

    /**
     * Membatalkan tugas unduhan aktif atau terjadwal.
     */
    suspend fun cancelTask(context: Context, taskId: Long) {
        val database = AppDatabase.getInstance(context)
        val dao = database.downloadHistoryDao()
        val task = dao.getById(taskId) ?: return

        if (!task.workId.isNullOrBlank()) {
            try {
                WorkManager.getInstance(context).cancelWorkById(UUID.fromString(task.workId))
                val notifId = com.suzu.downloader.notification.DownloadNotificationManager.getActiveNotificationId(task.workId)
                com.suzu.downloader.notification.DownloadNotificationManager.cancelNotification(context, notifId)
            } catch (_: Exception) {}
        }

        if (task.scheduledTime != null) {
            try {
                val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as? android.app.AlarmManager
                val intent = Intent(context, com.suzu.downloader.receiver.ScheduleAlarmReceiver::class.java).apply {
                    action = "com.suzu.downloader.ACTION_TRIGGER_SCHEDULE"
                }
                val pendingIntent = android.app.PendingIntent.getBroadcast(
                    context,
                    task.scheduledTime.hashCode(),
                    intent,
                    android.app.PendingIntent.FLAG_NO_CREATE or android.app.PendingIntent.FLAG_IMMUTABLE,
                )
                if (pendingIntent != null && alarmManager != null) {
                    alarmManager.cancel(pendingIntent)
                    pendingIntent.cancel()
                }
            } catch (_: Exception) {}
        }

        dao.deleteById(taskId)
        dispatchNext(context)
    }

    /**
     * Menjeda tugas unduhan aktif.
     */
    suspend fun pauseTask(context: Context, taskId: Long) {
        val database = AppDatabase.getInstance(context)
        val dao = database.downloadHistoryDao()
        val task = dao.getById(taskId) ?: return

        var dlBytes = task.downloadedBytes
        var totBytes = task.totalBytes

        if (!task.workId.isNullOrBlank()) {
            com.suzu.downloader.worker.DownloadWorkManager.markAsPaused(task.workId)
            try {
                val workInfo = WorkManager.getInstance(context).getWorkInfoById(UUID.fromString(task.workId)).get()
                if (workInfo != null) {
                    val pDl = workInfo.progress.getLong(com.suzu.downloader.worker.DownloadWorker.KEY_DOWNLOADED_BYTES, 0L)
                    val pTot = workInfo.progress.getLong(com.suzu.downloader.worker.DownloadWorker.KEY_TOTAL_BYTES, 0L)
                    if (pDl > 0L) dlBytes = pDl
                    if (pTot > 0L) totBytes = pTot
                }
            } catch (_: Exception) {}

            try {
                WorkManager.getInstance(context).cancelWorkById(UUID.fromString(task.workId))
            } catch (_: Exception) {}
        }

        if (dlBytes > 0L) {
            dao.updateProgress(taskId, dlBytes, totBytes)
        }
        dao.updateStatus(taskId, "PAUSED")
        dispatchNext(context)
    }

    /**
     * Melanjutkan tugas unduhan yang dijeda.
     */
    suspend fun resumeTask(context: Context, taskId: Long) {
        val database = AppDatabase.getInstance(context)
        val dao = database.downloadHistoryDao()
        dao.updateStatus(taskId, "QUEUED")
        dispatchNext(context)
    }

    /**
     * Memeriksa kondisi antrean dan mendispatch tugas QUEUED sesuai slot kosong.
     * Menggunakan Mutex untuk mencegah perebutan race condition antar-thread.
     */
    suspend fun checkAndDispatch(context: Context) = mutex.withLock {
        val database = AppDatabase.getInstance(context)
        val dao = database.downloadHistoryDao()
        val workManager = WorkManager.getInstance(context)

        val maxConcurrent = UserPreferencesRepository.getMaxConcurrentDownloadsSync(context).coerceAtLeast(1)

        // 1. Rekonsiliasi status RUNNING di Room dengan WorkManager sesungguhnya
        val runningEntities = dao.getTasksByStatus("RUNNING")
        for (entity in runningEntities) {
            val workIdStr = entity.workId
            if (workIdStr.isNullOrBlank()) {
                dao.updateStatus(entity.id, "QUEUED")
                continue
            }
            try {
                val workInfo = workManager.getWorkInfoById(UUID.fromString(workIdStr)).get()
                if (workInfo == null || workInfo.state.isFinished) {
                    when (workInfo?.state) {
                        WorkInfo.State.SUCCEEDED -> dao.updateStatus(entity.id, "COMPLETED")
                        WorkInfo.State.FAILED, WorkInfo.State.CANCELLED -> {
                            val fallbackError = com.suzu.downloader.ui.util.LocaleHelper
                                .getLocalizedContext(context)
                                .getString(com.suzu.downloader.R.string.error_unexpected_download_failure)
                            val errorMsg = workInfo.outputData.getString(DownloadWorker.KEY_ERROR)
                                ?.takeIf { it.isNotBlank() }
                                ?: entity.errorMessage?.takeIf { it.isNotBlank() }
                                ?: fallbackError
                            dao.markFailed(entity.id, errorMsg)
                        }
                        else -> dao.updateStatus(entity.id, "QUEUED")
                    }
                }
            } catch (_: Exception) {
                // Biarkan jika gagal query sementara
            }
        }

        // 2. Hitung jumlah tugas yang benar-benar RUNNING
        val currentRunningCount = dao.countByStatus("RUNNING")
        val availableSlots = maxConcurrent - currentRunningCount
        if (availableSlots <= 0) {
            return@withLock
        }

        // 3. Ambil tugas QUEUED terlama sebanyak selisih slot kosong
        val queuedTasks = dao.getOldestQueuedTasks(limit = availableSlots)
        val isWifiOnlyGlobal = UserPreferencesRepository.getDownloadOnlyWifiSync(context)

        for (task in queuedTasks) {
            val workId = UUID.randomUUID()

            // Update status ke RUNNING di Room dalam single source of truth
            dao.updateRunning(task.id, workId.toString())

            // Tentukan constraint jaringan
            val requiresWifi = task.networkRequirement == "WIFI_ONLY" || isWifiOnlyGlobal
            val networkType = if (requiresWifi) NetworkType.UNMETERED else NetworkType.CONNECTED

            val constraints = Constraints.Builder()
                .setRequiredNetworkType(networkType)
                .build()

            val inputBuilder = androidx.work.Data.Builder()
                .putLong(DownloadWorker.KEY_TASK_ID, task.id)
                .putString(DownloadWorker.KEY_URL, task.sourceUrl.orEmpty())
                .putBoolean(DownloadWorker.KEY_AUDIO_ONLY, task.isAudioOnly)
                .putBoolean(DownloadWorker.KEY_IS_VAULT, task.isVault)

            if (task.fileName.isNotBlank()) {
                inputBuilder.putString(DownloadWorker.KEY_TITLE, task.fileName)
            }
            resolveInputCustomTitle(task)?.let { customTitle ->
                inputBuilder.putString(DownloadWorker.KEY_CUSTOM_TITLE, customTitle)
            }
            if (!task.directMediaUrl.isNullOrBlank()) {
                inputBuilder.putString(DownloadWorker.KEY_DIRECT_URL, task.directMediaUrl)
            }
            if (!task.thumbnailUri.isNullOrBlank()) {
                inputBuilder.putString(DownloadWorker.KEY_THUMBNAIL_URL, task.thumbnailUri)
            }
            if (!task.audioUrl.isNullOrBlank()) {
                inputBuilder.putString(DownloadWorker.KEY_AUDIO_URL, task.audioUrl)
            }
            if (!task.preferredQuality.isNullOrBlank()) {
                inputBuilder.putString(DownloadWorker.KEY_PREFERRED_QUALITY, task.preferredQuality)
            }
            if (!task.headersJson.isNullOrBlank()) {
                inputBuilder.putString(DownloadWorker.KEY_HEADERS_JSON, task.headersJson)
            }

            val workRequest = OneTimeWorkRequestBuilder<DownloadWorker>()
                .setId(workId)
                .setConstraints(constraints)
                .setInputData(inputBuilder.build())
                .setBackoffCriteria(
                    BackoffPolicy.EXPONENTIAL,
                    15,
                    TimeUnit.SECONDS,
                )
                .addTag(DownloadWorker.TAG_DOWNLOAD)
                .addTag("task_${task.id}")
                .addTag("url_${task.sourceUrl.hashCode()}")
                .build()

            workManager.enqueue(workRequest)
        }
    }

    /**
     * Memindahkan posisi tugas QUEUED ke posisi target tertentu (0-indexed).
     * Contoh: targetIndex = 0 (posisi 1), targetIndex = 1 (posisi 2), targetIndex = 2 (posisi 3).
     */
    suspend fun moveQueuedTaskToPosition(context: Context, taskId: Long, targetIndex: Int) {
        val database = AppDatabase.getInstance(context)
        reorderQueuedTasks(database.downloadHistoryDao(), taskId, targetIndex)
    }

    /**
     * Menaikkan posisi tugas QUEUED satu tingkat ke atas (Move Up).
     */
    suspend fun moveQueuedTaskUp(context: Context, taskId: Long) {
        val database = AppDatabase.getInstance(context)
        moveQueuedTaskUpInternal(database.downloadHistoryDao(), taskId)
    }

    /**
     * Menurunkan posisi tugas QUEUED satu tingkat ke bawah (Move Down).
     */
    suspend fun moveQueuedTaskDown(context: Context, taskId: Long) {
        val database = AppDatabase.getInstance(context)
        moveQueuedTaskDownInternal(database.downloadHistoryDao(), taskId)
    }

    internal fun resolveInputCustomTitle(task: DownloadHistoryEntity): String? {
        return task.customTitle?.trim()?.takeIf { it.isNotBlank() }
    }

    internal suspend fun reorderQueuedTasks(dao: com.suzu.downloader.data.local.dao.DownloadHistoryDao, taskId: Long, targetIndex: Int) {
        mutex.withLock {
            val queuedList = dao.getTasksByStatus("QUEUED").toMutableList()
            val currentIndex = queuedList.indexOfFirst { it.id == taskId }
            if (currentIndex != -1 && targetIndex in queuedList.indices && currentIndex != targetIndex) {
                val item = queuedList.removeAt(currentIndex)
                queuedList.add(targetIndex, item)

                val baseTime = queuedList.firstOrNull()?.timestamp ?: System.currentTimeMillis()
                queuedList.forEachIndexed { idx, entity ->
                    dao.updateTimestamp(entity.id, baseTime + (idx * 10L))
                }
            }
        }
    }

    internal suspend fun moveQueuedTaskUpInternal(dao: com.suzu.downloader.data.local.dao.DownloadHistoryDao, taskId: Long) {
        mutex.withLock {
            val queuedList = dao.getTasksByStatus("QUEUED").toMutableList()
            val currentIndex = queuedList.indexOfFirst { it.id == taskId }
            if (currentIndex > 0) {
                val item = queuedList.removeAt(currentIndex)
                queuedList.add(currentIndex - 1, item)

                val baseTime = queuedList.firstOrNull()?.timestamp ?: System.currentTimeMillis()
                queuedList.forEachIndexed { idx, entity ->
                    dao.updateTimestamp(entity.id, baseTime + (idx * 10L))
                }
            }
        }
    }

    internal suspend fun moveQueuedTaskDownInternal(dao: com.suzu.downloader.data.local.dao.DownloadHistoryDao, taskId: Long) {
        mutex.withLock {
            val queuedList = dao.getTasksByStatus("QUEUED").toMutableList()
            val currentIndex = queuedList.indexOfFirst { it.id == taskId }
            if (currentIndex != -1 && currentIndex < queuedList.size - 1) {
                val item = queuedList.removeAt(currentIndex)
                queuedList.add(currentIndex + 1, item)

                val baseTime = queuedList.firstOrNull()?.timestamp ?: System.currentTimeMillis()
                queuedList.forEachIndexed { idx, entity ->
                    dao.updateTimestamp(entity.id, baseTime + (idx * 10L))
                }
            }
        }
    }
}
