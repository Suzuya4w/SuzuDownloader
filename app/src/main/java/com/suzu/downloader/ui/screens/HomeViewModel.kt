package com.suzu.downloader.ui.screens

import android.Manifest
import android.app.Application
import android.content.IntentSender
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.core.content.ContextCompat
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.suzu.downloader.R
import com.suzu.downloader.SuzuApplication
import com.suzu.downloader.data.local.PersistentHistoryIndex
import com.suzu.downloader.data.media.BulkDeleteResult
import com.suzu.downloader.data.media.DeleteResult
import com.suzu.downloader.data.media.MediaStoreManager
import com.suzu.downloader.data.media.RenameResult
import com.suzu.downloader.data.media.SafHistoryHelper
import com.suzu.downloader.data.vault.VaultManager
import com.suzu.downloader.data.model.DownloadHistoryItem
import com.suzu.downloader.data.model.MediaFormatOption
import com.suzu.downloader.data.model.MediaItem
import com.suzu.downloader.data.model.PreviewItemState
import com.suzu.downloader.data.model.SupportedPlatform
import com.suzu.downloader.data.model.UnifiedPreviewSheetState
import com.suzu.downloader.data.model.toEntity
import com.suzu.downloader.data.model.toHistoryItem
import com.suzu.downloader.data.preferences.HistorySortMode
import com.suzu.downloader.data.preferences.HistoryViewMode
import com.suzu.downloader.data.preferences.UserPreferencesRepository
import com.suzu.downloader.data.repository.DownloadRepository
import com.suzu.downloader.downloader.DownloadFormatUtils
import com.suzu.downloader.scraper.DirectLinkScraper
import com.suzu.downloader.scraper.FileHosterResolver
import com.suzu.downloader.scraper.PlatformDetector
import com.suzu.downloader.scraper.RemoteRarReader
import com.suzu.downloader.scraper.RemoteZipReader
import com.suzu.downloader.scraper.ScraperFactory
import com.suzu.downloader.scraper.YouTubeScraper
import com.suzu.downloader.sniffer.LocalZipStreamServer
import com.suzu.downloader.ui.util.AppStrings
import com.suzu.downloader.ui.util.LocaleHelper
import com.suzu.downloader.util.UrlExtractor
import com.suzu.downloader.orchestrator.QueueOrchestrator
import com.suzu.downloader.worker.DownloadWorkManager
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

sealed interface HomeUiEvent {
    data class ShowToast(val message: String) : HomeUiEvent
    data class OpenMedia(val item: DownloadHistoryItem) : HomeUiEvent
    data class MediaFileNotFound(val item: DownloadHistoryItem) : HomeUiEvent
    data class RequestDeletePermission(val intentSender: IntentSender, val itemIds: List<Long>, val isMultiple: Boolean) : HomeUiEvent
    data class RequestRenamePermission(val intentSender: IntentSender, val itemId: Long, val newFileName: String) : HomeUiEvent
    data class MediaRenamed(val itemId: Long, val newFileName: String, val newMediaUri: String) : HomeUiEvent
}

data class ActiveDownloadTask(
    val id: String,
    val title: String,
    val progress: Int,
    val status: String,
    val speed: String? = null,
    val isIndeterminate: Boolean = progress <= 5,
    val isPaused: Boolean = false,
    val isQueued: Boolean = false,
    val isScheduled: Boolean = false,
    val scheduledTime: Long? = null,
    val targetUrl: String? = null,
    val isAudioOnly: Boolean = false,
    val platform: String? = null,
    val downloadedBytes: Long = 0L,
    val totalBytes: Long = 0L,
    val queuePosition: Int = 0,
    val totalQueued: Int = 0,
)

/**
 * Menggabungkan permintaan sinkronisasi penyimpanan yang masuk bersamaan agar panggilan
 * `forceRestore = true` (misalnya saat pengguna langsung menekan Izinkan) tidak terbuang.
 */
internal class HistorySyncCoordinator(
    initialHasPermission: Boolean = false,
) {
    private val lock = Any()
    private var running = false
    private var pendingRequested = false
    private var pendingForceRestore = false
    private var lastKnownPermission = initialHasPermission
    private var restoredAfterGrant = initialHasPermission

    fun enqueueSync(forceRestore: Boolean): Boolean = synchronized(lock) {
        if (forceRestore) {
            pendingForceRestore = true
        }
        pendingRequested = true
        if (running) {
            false
        } else {
            running = true
            true
        }
    }

    fun nextPassOrFinish(): Boolean? = synchronized(lock) {
        if (!pendingRequested && !pendingForceRestore) {
            running = false
            return null
        }
        val force = pendingForceRestore
        pendingRequested = false
        pendingForceRestore = false
        force
    }

    fun abortIfRunning() = synchronized(lock) {
        pendingRequested = false
        pendingForceRestore = false
        running = false
    }

    fun evaluatePermissionUpdate(
        hasPermission: Boolean,
        forceRestoreIfGranted: Boolean,
    ): Pair<Boolean, Boolean>? = synchronized(lock) {
        val transitionedToGranted = hasPermission && !lastKnownPermission
        lastKnownPermission = hasPermission

        if (!hasPermission) return null

        if (transitionedToGranted || (forceRestoreIfGranted && !restoredAfterGrant)) {
            restoredAfterGrant = true
            true to true
        } else if (!forceRestoreIfGranted) {
            false to false
        } else {
            null
        }
    }
}

class HomeViewModel(
    private val downloadRepository: DownloadRepository,
    private val application: Application? = null,
    private val preferencesRepository: UserPreferencesRepository? = null,
) : ViewModel() {

    private val syncCoordinator = HistorySyncCoordinator(
        initialHasPermission = hasStoragePermission(),
    )

    private val _storagePermissionEpoch = MutableStateFlow(0)
    val storagePermissionEpoch: StateFlow<Int> = _storagePermissionEpoch.asStateFlow()

    init {
        syncHistoryWithStorage()
        viewModelScope.launch {
            val app = application ?: return@launch
            try {
                val database = com.suzu.downloader.data.local.AppDatabase.getInstance(app)
                val dao = database.downloadHistoryDao()
                dao.activateScheduledTasks(System.currentTimeMillis())
                QueueOrchestrator.dispatchNext(app)
            } catch (_: Exception) {}
        }
    }

    private val _fallbackViewMode = MutableStateFlow(HistoryViewMode.GRID)
    val viewMode: StateFlow<HistoryViewMode> = preferencesRepository?.historyViewMode
        ?.stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = HistoryViewMode.GRID,
        ) ?: _fallbackViewMode

    fun toggleViewMode() {
        val nextMode = if (viewMode.value == HistoryViewMode.GRID) HistoryViewMode.LIST else HistoryViewMode.GRID
        viewModelScope.launch {
            if (preferencesRepository != null) {
                preferencesRepository.setHistoryViewMode(nextMode)
            } else {
                _fallbackViewMode.value = nextMode
            }
        }
    }

    private val _fallbackSortMode = MutableStateFlow(HistorySortMode.NEWEST)
    val sortMode: StateFlow<HistorySortMode> = preferencesRepository?.historySortMode
        ?.stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = HistorySortMode.NEWEST,
        ) ?: _fallbackSortMode

    fun setSortMode(mode: HistorySortMode) {
        viewModelScope.launch {
            if (preferencesRepository != null) {
                preferencesRepository.setHistorySortMode(mode)
            } else {
                _fallbackSortMode.value = mode
            }
        }
    }

    val activeDownloads: StateFlow<List<ActiveDownloadTask>> = if (application != null) {
        combine(
            DownloadWorkManager.getDownloadTasksFlow(application),
            downloadRepository.getActiveQueueFlow(),
        ) { workInfos, queueEntities ->
            val locContext = LocaleHelper.getLocalizedContext(application)
            val timeFormatter = SimpleDateFormat("HH:mm", Locale.getDefault())

            val queuedEntities = queueEntities.filter { it.status == "QUEUED" }
            val totalQueued = queuedEntities.size
            var hasFinishedRunningWork = false

            val activeTasks = queueEntities.mapNotNull { entity ->
                when (entity.status) {
                    "RUNNING" -> {
                        val matchingInfo = workInfos.firstOrNull { it.id.toString() == entity.workId }
                        if (matchingInfo != null && matchingInfo.state.isFinished) {
                            hasFinishedRunningWork = true
                            return@mapNotNull null
                        }
                        val title = matchingInfo?.progress?.getString(com.suzu.downloader.worker.DownloadWorker.KEY_TITLE)
                            ?: entity.customTitle
                            ?: entity.fileName
                        val progress = matchingInfo?.progress?.getInt(com.suzu.downloader.worker.DownloadWorker.KEY_PROGRESS, 10) ?: 10
                        val speed = matchingInfo?.progress?.getString(com.suzu.downloader.worker.DownloadWorker.KEY_SPEED)
                        val status = matchingInfo?.progress?.getString(com.suzu.downloader.worker.DownloadWorker.KEY_STATUS)
                            ?: locContext.getString(R.string.status_processing)
                        val downloadedBytes = matchingInfo?.progress?.getLong(com.suzu.downloader.worker.DownloadWorker.KEY_DOWNLOADED_BYTES, entity.downloadedBytes) ?: entity.downloadedBytes
                        val totalBytes = matchingInfo?.progress?.getLong(com.suzu.downloader.worker.DownloadWorker.KEY_TOTAL_BYTES, entity.totalBytes) ?: entity.totalBytes

                        ActiveDownloadTask(
                            id = entity.id.toString(),
                            title = title,
                            progress = progress,
                            status = status,
                            speed = speed,
                            isIndeterminate = progress <= 5,
                            isPaused = false,
                            isQueued = false,
                            isScheduled = false,
                            targetUrl = entity.sourceUrl,
                            isAudioOnly = entity.isAudioOnly,
                            platform = entity.platform,
                            downloadedBytes = downloadedBytes,
                            totalBytes = totalBytes,
                        )
                    }
                    "QUEUED" -> {
                        val position = queuedEntities.indexOfFirst { it.id == entity.id } + 1
                        val statusText = if (totalQueued > 1 && position > 0) {
                            locContext.getString(R.string.queue_position_format, position, totalQueued)
                        } else {
                            locContext.getString(R.string.status_in_queue)
                        }
                        ActiveDownloadTask(
                            id = entity.id.toString(),
                            title = entity.customTitle ?: entity.fileName,
                            progress = 0,
                            status = statusText,
                            speed = null,
                            isIndeterminate = true,
                            isPaused = false,
                            isQueued = true,
                            isScheduled = false,
                            targetUrl = entity.sourceUrl,
                            isAudioOnly = entity.isAudioOnly,
                            platform = entity.platform,
                            queuePosition = position,
                            totalQueued = totalQueued,
                        )
                    }
                    "SCHEDULED" -> {
                        val timeStr = if (entity.scheduledTime != null) timeFormatter.format(Date(entity.scheduledTime)) else "--:--"
                        val netStr = if (entity.networkRequirement == "WIFI_ONLY") {
                            locContext.getString(R.string.schedule_network_wifi)
                        } else {
                            locContext.getString(R.string.schedule_network_any)
                        }
                        val statusText = locContext.getString(R.string.status_scheduled_item, timeStr, netStr)

                        ActiveDownloadTask(
                            id = entity.id.toString(),
                            title = entity.customTitle ?: entity.fileName,
                            progress = 0,
                            status = statusText,
                            speed = null,
                            isIndeterminate = false,
                            isPaused = false,
                            isQueued = false,
                            isScheduled = true,
                            scheduledTime = entity.scheduledTime,
                            targetUrl = entity.sourceUrl,
                            isAudioOnly = entity.isAudioOnly,
                            platform = entity.platform,
                        )
                    }
                    "PAUSED" -> {
                        val progress = if (entity.totalBytes > 0) {
                            ((entity.downloadedBytes * 100) / entity.totalBytes).toInt().coerceIn(0, 99)
                        } else entity.downloadedBytes.toInt().coerceIn(0, 99)
                        val pausedLabel = locContext.getString(R.string.status_paused)
                        val status = if (progress > 0) "$pausedLabel ($progress%)" else pausedLabel

                        ActiveDownloadTask(
                            id = entity.id.toString(),
                            title = entity.customTitle ?: entity.fileName,
                            progress = progress,
                            status = status,
                            speed = null,
                            isIndeterminate = false,
                            isPaused = true,
                            isQueued = false,
                            isScheduled = false,
                            targetUrl = entity.sourceUrl,
                            isAudioOnly = entity.isAudioOnly,
                            platform = entity.platform,
                            downloadedBytes = entity.downloadedBytes,
                            totalBytes = entity.totalBytes,
                        )
                    }
                    else -> {
                        ActiveDownloadTask(
                            id = entity.id.toString(),
                            title = entity.fileName,
                            progress = 0,
                            status = entity.status,
                            targetUrl = entity.sourceUrl,
                            isAudioOnly = entity.isAudioOnly,
                            platform = entity.platform,
                        )
                    }
                }
            }
            if (hasFinishedRunningWork) {
                QueueOrchestrator.dispatchNext(application)
            }
            activeTasks
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = emptyList(),
        )
    } else {
        MutableStateFlow(emptyList())
    }

    fun pauseDownload(task: ActiveDownloadTask) {
        if (application == null) return
        val idLong = task.id.toLongOrNull() ?: return
        viewModelScope.launch {
            QueueOrchestrator.pauseTask(application, idLong)
            val locContext = LocaleHelper.getLocalizedContext(application)
            _uiEvent.emit(HomeUiEvent.ShowToast(locContext.getString(R.string.download_paused)))
        }
    }

    fun resumeDownload(task: ActiveDownloadTask) {
        if (application == null) return
        val idLong = task.id.toLongOrNull() ?: return
        viewModelScope.launch {
            QueueOrchestrator.resumeTask(application, idLong)
            val locContext = LocaleHelper.getLocalizedContext(application)
            val msg = if (task.isScheduled) {
                locContext.getString(R.string.status_starting_download)
            } else {
                locContext.getString(R.string.download_resumed)
            }
            _uiEvent.emit(HomeUiEvent.ShowToast(msg))
        }
    }

    fun cancelActiveTask(task: ActiveDownloadTask) {
        if (application == null) return
        val idLong = task.id.toLongOrNull() ?: return
        viewModelScope.launch {
            QueueOrchestrator.cancelTask(application, idLong)
            val locContext = LocaleHelper.getLocalizedContext(application)
            _uiEvent.emit(HomeUiEvent.ShowToast(locContext.getString(R.string.download_cancelled)))
        }
    }

    fun cancelDownload(workId: String) {
        val matchingTask = activeDownloads.value.firstOrNull { it.id == workId }
        if (matchingTask != null) {
            cancelActiveTask(matchingTask)
        } else if (application != null) {
            val idLong = workId.toLongOrNull()
            if (idLong != null) {
                viewModelScope.launch {
                    QueueOrchestrator.cancelTask(application, idLong)
                }
            }
        }
    }

    fun moveQueuedTaskUp(task: ActiveDownloadTask) {
        if (application == null) return
        val idLong = task.id.toLongOrNull() ?: return
        viewModelScope.launch {
            QueueOrchestrator.moveQueuedTaskUp(application, idLong)
        }
    }

    fun moveQueuedTaskDown(task: ActiveDownloadTask) {
        if (application == null) return
        val idLong = task.id.toLongOrNull() ?: return
        viewModelScope.launch {
            QueueOrchestrator.moveQueuedTaskDown(application, idLong)
        }
    }

    fun moveQueuedTaskToPosition(task: ActiveDownloadTask, targetPosition1Based: Int) {
        if (application == null) return
        val idLong = task.id.toLongOrNull() ?: return
        viewModelScope.launch {
            QueueOrchestrator.moveQueuedTaskToPosition(application, idLong, targetPosition1Based - 1)
        }
    }

    fun retryDownload(item: DownloadHistoryItem) {
        if (application == null || item.sourceUrl.isNullOrBlank()) return
        viewModelScope.launch {
            downloadRepository.deleteById(item.id)
            QueueOrchestrator.enqueue(application, item.sourceUrl, item.isAudioOnly)
            val locContext = LocaleHelper.getLocalizedContext(application)
            _uiEvent.emit(HomeUiEvent.ShowToast(locContext.getString(R.string.retrying_download)))
        }
    }

    fun downloadBatchUrls(urls: List<String>, isAudioOnly: Boolean = false) {
        if (application == null || urls.isEmpty()) return
        viewModelScope.launch {
            QueueOrchestrator.enqueueBatch(
                context = application,
                urls = urls,
                isAudioOnly = isAudioOnly,
            )
            val locContext = LocaleHelper.getLocalizedContext(application)
            _uiEvent.emit(HomeUiEvent.ShowToast(locContext.getString(R.string.batch_download_enqueued, urls.size)))
        }
    }

    fun scheduleDownload(urls: List<String>, targetTimestamp: Long, networkRequirement: String, isAudioOnly: Boolean = false) {
        if (application == null || urls.isEmpty()) return
        viewModelScope.launch {
            QueueOrchestrator.enqueueBatch(
                context = application,
                urls = urls,
                isAudioOnly = isAudioOnly,
                scheduledTime = targetTimestamp,
                networkRequirement = networkRequirement,
            )
            val locContext = LocaleHelper.getLocalizedContext(application)
            val timeStr = SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(targetTimestamp))
            val netStr = if (networkRequirement == "WIFI_ONLY") {
                locContext.getString(R.string.schedule_network_wifi)
            } else {
                locContext.getString(R.string.schedule_network_any)
            }
            _uiEvent.emit(HomeUiEvent.ShowToast(locContext.getString(R.string.schedule_success_toast, timeStr, netStr)))
        }
    }

    val uiState: StateFlow<HomeUiState> = downloadRepository.getAllHistory()
        .map { entities ->
            if (entities.isEmpty()) {
                HomeUiState.Empty
            } else {
                HomeUiState.Success(history = entities.map { it.toHistoryItem() })
            }
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = HomeUiState.Loading,
        )

    val vaultItems: StateFlow<List<DownloadHistoryItem>> = downloadRepository.getVaultHistory()
        .map { list -> list.map { it.toHistoryItem() } }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = emptyList(),
        )

    private val _uiEvent = MutableSharedFlow<HomeUiEvent>()
    val uiEvent: SharedFlow<HomeUiEvent> = _uiEvent.asSharedFlow()

    fun onStoragePermissionStateChanged(forceRestoreIfGranted: Boolean = false) {
        val decision = syncCoordinator.evaluatePermissionUpdate(
            hasPermission = hasStoragePermission(),
            forceRestoreIfGranted = forceRestoreIfGranted,
        ) ?: return

        val (shouldBumpEpoch, shouldForceRestore) = decision
        if (shouldBumpEpoch) {
            _storagePermissionEpoch.value = _storagePermissionEpoch.value + 1
        }
        syncHistoryWithStorage(forceRestore = shouldForceRestore)
    }

    /**
     * Penyelarasan Dua Arah (Two-Way Sync):
     * 1. Auto-Deduplicate: Membersihkan entri duplikat yang mungkin terjadi pasca install ulang
     * 2. Auto-Prune: Membersihkan riwayat yang file fisiknya telah dihapus dari luar (Google Foto/ZArchiver)
     * 3. Auto-Restore: Memulihkan entri jika pengguna pernah mengunduh file sebelumnya (hanya saat first install atau manual scan)
     */
    fun syncHistoryWithStorage(forceRestore: Boolean = false) {
        if (!syncCoordinator.enqueueSync(forceRestore)) return

        viewModelScope.launch(Dispatchers.IO) {
            var finishedCleanly = false
            var hasChangedMediaEntries = false
            try {
                while (true) {
                    val runForceRestore = syncCoordinator.nextPassOrFinish()
                    if (runForceRestore == null) {
                        finishedCleanly = true
                        break
                    }

                    if (performHistorySyncPass(runForceRestore)) {
                        hasChangedMediaEntries = true
                    }
                }
            } finally {
                if (!finishedCleanly) {
                    syncCoordinator.abortIfRunning()
                }
                if (hasChangedMediaEntries) {
                    _storagePermissionEpoch.value = _storagePermissionEpoch.value + 1
                }
            }
        }
    }

    private suspend fun performHistorySyncPass(forceRestore: Boolean): Boolean {
        val app = application ?: return false
        val mediaStoreManager = MediaStoreManager(app)
        var changedAnyEntry = false

        // 1. Auto-Deduplicate (Hapus duplikasi file dengan nama/URI identik di database)
        val currentList = downloadRepository.getAllHistoryList()
        val groupedByFile = currentList.groupBy { it.fileName.lowercase().trim() }
        val validList = mutableListOf<com.suzu.downloader.data.local.entity.DownloadHistoryEntity>()
        val seenFileNames = mutableSetOf<String>()

        for ((normKey, items) in groupedByFile) {
            seenFileNames.add(normKey)
            if (items.size == 1) {
                validList.add(items.first())
            } else {
                // Jika ada duplikat: Prioritaskan entri yang memiliki sourceUrl valid!
                val bestItem = items.maxByOrNull {
                    var score = 0
                    if (!it.sourceUrl.isNullOrBlank()) score += 10
                    if (it.totalBytes > 0) score += 2
                    score
                } ?: items.first()

                for (duplicate in items) {
                    if (duplicate.id != bestItem.id) {
                        downloadRepository.deleteById(duplicate.id)
                        changedAnyEntry = true
                    }
                }
                validList.add(bestItem)
            }
        }

        // Jangan lakukan Auto-Prune/MediaStore scan sebelum izin penyimpanan diberikan:
        // saat belum ada izin, MediaStore menyembunyikan file dari instalasi sebelumnya dan
        // loop query berisiko memblokir sinkronisasi tepat ketika pengguna menekan Izinkan.
        val hasPermission = hasStoragePermission()
        if (!hasPermission) {
            return changedAnyEntry
        }

        // 2. Auto-Prune & Auto-Heal (Sinkronkan status file fisik dan pulihkan URI yang hilang/kosong)
        for (item in validList) {
            val activeUri = mediaStoreManager.findMediaStoreUri(item.mediaUri, item.fileName)
            val mediaExists = activeUri != null

            if (item.status == "COMPLETED") {
                if (mediaExists) {
                    val activeUriStr = activeUri.toString()
                    val actualDisplayName = mediaStoreManager.queryDisplayName(activeUri)
                    val wasExternallyRenamed = !actualDisplayName.isNullOrBlank() &&
                        actualDisplayName != item.fileName
                    val resolvedFileName = if (wasExternallyRenamed) actualDisplayName!! else item.fileName
                    val isMediaUriMissing = item.mediaUri.isBlank()
                    val isThumbMissing = item.thumbnailUri.isNullOrBlank() ||
                            (!item.thumbnailUri.startsWith("http://", ignoreCase = true) &&
                             !item.thumbnailUri.startsWith("https://", ignoreCase = true) &&
                             item.thumbnailUri != activeUriStr)

                    if (wasExternallyRenamed || isMediaUriMissing || item.mediaUri != activeUriStr || isThumbMissing) {
                        val healedItem = item.copy(
                            fileName = resolvedFileName,
                            mediaUri = activeUriStr,
                            thumbnailUri = if (item.thumbnailUri.isNullOrBlank() ||
                                (!item.thumbnailUri.startsWith("http://", ignoreCase = true) && !item.thumbnailUri.startsWith("https://", ignoreCase = true))) {
                                activeUriStr
                            } else {
                                item.thumbnailUri
                            }
                        )
                        downloadRepository.insert(healedItem)
                        if (wasExternallyRenamed) {
                            seenFileNames.remove(item.fileName.lowercase().trim())
                            seenFileNames.add(resolvedFileName.lowercase().trim())
                            PersistentHistoryIndex.renameRecord(
                                oldFileName = item.fileName,
                                newFileName = resolvedFileName,
                                fallbackSourceUrl = item.sourceUrl,
                                fallbackPlatform = item.platform,
                                fallbackThumbnailUrl = item.thumbnailUri,
                                context = app,
                            )
                            val customFolderUri = UserPreferencesRepository.getCustomDownloadFolderUriSync(app)
                            if (!customFolderUri.isNullOrBlank()) {
                                SafHistoryHelper.renameSafDownloadHistory(
                                    context = app,
                                    treeUriString = customFolderUri,
                                    oldFileName = item.fileName,
                                    newFileName = resolvedFileName,
                                    fallbackSourceUrl = item.sourceUrl,
                                    fallbackPlatform = item.platform,
                                )
                            }
                        }
                        changedAnyEntry = true
                    }
                } else {
                    if (item.sourceUrl.isNullOrBlank()) {
                        downloadRepository.deleteById(item.id)
                        seenFileNames.remove(item.fileName.lowercase().trim())
                        changedAnyEntry = true
                    } else if (item.mediaUri.isNotBlank()) {
                        // Kosongkan mediaUri agar UI menampilkan status / tombol Unduh Ulang
                        downloadRepository.insert(item.copy(mediaUri = ""))
                        changedAnyEntry = true
                    }
                }
            }

            if (item.sourceUrl.isNullOrBlank()) {
                val restoredUrl = com.suzu.downloader.downloader.DownloadFormatUtils.resolveUrlFromFileName(item.fileName)
                    ?: com.suzu.downloader.data.local.PersistentHistoryIndex.lookupSourceUrl(item.fileName)
                if (restoredUrl != null) {
                    downloadRepository.insert(item.copy(sourceUrl = restoredUrl))
                }
            } else if (!item.sourceUrl.startsWith("http://", ignoreCase = true) && !item.sourceUrl.startsWith("https://", ignoreCase = true)) {
                val restoredUrl = com.suzu.downloader.downloader.DownloadFormatUtils.resolveUrlFromFileName(item.fileName)
                    ?: com.suzu.downloader.data.local.PersistentHistoryIndex.lookupSourceUrl(item.fileName)
                downloadRepository.insert(item.copy(sourceUrl = restoredUrl))
            }
        }

        // 3. Auto-Restore: Dilakukan jika:
        //    - Pengguna meminta manual / izin baru diberikan (forceRestore = true)
        //    - ATAU database masih kosong pasca install/reinstall (dan belum pernah dibersihkan sengaja)
        //    - ATAU belum pernah melakukan initial scan
        val isDbEmpty = validList.isEmpty()
        val isExplicitlyCleared = UserPreferencesRepository.isHistoryExplicitlyClearedSync(app)
        val shouldRestore = forceRestore ||
            (!UserPreferencesRepository.hasCompletedInitialScanSync(app) && !isExplicitlyCleared) ||
            (isDbEmpty && !isExplicitlyCleared)
        if (shouldRestore) {
            val existingOnDisk = mediaStoreManager.scanAndRestoreExistingDownloads()
                .sortedByDescending { it.timestamp }
            val itemsToInsert = mutableListOf<com.suzu.downloader.data.local.entity.DownloadHistoryEntity>()
            for (file in existingOnDisk) {
                val norm = file.fileName.lowercase().trim()
                if (!seenFileNames.contains(norm) && !downloadRepository.existsByFileName(file.fileName)) {
                    val restoredUrl = com.suzu.downloader.downloader.DownloadFormatUtils.resolveUrlFromFileName(file.fileName)
                        ?: com.suzu.downloader.data.local.PersistentHistoryIndex.lookupSourceUrl(file.fileName)
                    val fileToInsert = if (restoredUrl != null) file.copy(sourceUrl = restoredUrl) else file
                    seenFileNames.add(norm)
                    itemsToInsert.add(fileToInsert)
                }
            }
            if (itemsToInsert.isNotEmpty()) {
                downloadRepository.insertAll(itemsToInsert)
                changedAnyEntry = true
            }
            val restoredCount = itemsToInsert.size
            UserPreferencesRepository.setInitialScanDoneSync(app, true)
            UserPreferencesRepository.setHistoryExplicitlyClearedSync(app, false)
            if (forceRestore) {
                val msg = if (restoredCount > 0) {
                    "$restoredCount unduhan berhasil dipulihkan dari penyimpanan"
                } else {
                    "Penyimpanan sinkron (tidak ada unduhan baru yang ditemukan)"
                }
                _uiEvent.emit(HomeUiEvent.ShowToast(msg))
            }
        }
        return changedAnyEntry
    }

    private fun hasStoragePermission(): Boolean {
        val app = application ?: return false
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            ContextCompat.checkSelfPermission(app, Manifest.permission.READ_MEDIA_VIDEO) == PackageManager.PERMISSION_GRANTED ||
            ContextCompat.checkSelfPermission(app, Manifest.permission.READ_MEDIA_IMAGES) == PackageManager.PERMISSION_GRANTED ||
            ContextCompat.checkSelfPermission(app, Manifest.permission.READ_MEDIA_AUDIO) == PackageManager.PERMISSION_GRANTED ||
            ContextCompat.checkSelfPermission(app, Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED) == PackageManager.PERMISSION_GRANTED
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(app, Manifest.permission.READ_MEDIA_VIDEO) == PackageManager.PERMISSION_GRANTED ||
            ContextCompat.checkSelfPermission(app, Manifest.permission.READ_MEDIA_IMAGES) == PackageManager.PERMISSION_GRANTED ||
            ContextCompat.checkSelfPermission(app, Manifest.permission.READ_MEDIA_AUDIO) == PackageManager.PERMISSION_GRANTED
        } else {
            ContextCompat.checkSelfPermission(app, Manifest.permission.READ_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED
        }
    }

    private val _previewMediaItem = MutableStateFlow<MediaItem?>(null)
    val previewMediaItem: StateFlow<MediaItem?> = _previewMediaItem.asStateFlow()

    private val _unifiedPreviewState = MutableStateFlow<UnifiedPreviewSheetState?>(null)
    val unifiedPreviewState: StateFlow<UnifiedPreviewSheetState?> = _unifiedPreviewState.asStateFlow()

    private val _isExtracting = MutableStateFlow(false)
    val isExtracting: StateFlow<Boolean> = _isExtracting.asStateFlow()

    private var sizeProbeJob: kotlinx.coroutines.Job? = null
    private var unifiedProbeJob: kotlinx.coroutines.Job? = null

    fun preparePreview(urls: List<String>, isAudioOnly: Boolean = false, isScheduleMode: Boolean = false) {
        val validUrls = urls.map { it.trim() }.filter { it.isNotBlank() }
        if (validUrls.isEmpty()) return

        unifiedProbeJob?.cancel()
        _isExtracting.value = true

        viewModelScope.launch {
            val hosterResolver = FileHosterResolver()
            val youTubeScraper = YouTubeScraper()
            val deferredCollectionItems = mutableListOf<PreviewItemState>()
            val expandedUrls = withContext(Dispatchers.IO) {
                validUrls.flatMap { url ->
                    when {
                        FileHosterResolver.isFolderUrl(url) -> {
                            try {
                                val entries = hosterResolver.expandFolderIfNeeded(url).orEmpty()
                                if (entries.isNotEmpty()) entries.map { it.url } else listOf(url)
                            } catch (_: Exception) {
                                listOf(url)
                            }
                        }
                        YouTubeScraper.isCollectionUrl(url) -> {
                            val collectionRes = youTubeScraper.expandCollection(url)
                            if (collectionRes.isSuccess) {
                                val expanded = collectionRes.getOrThrow()
                                expanded.entries.forEach { entry ->
                                    deferredCollectionItems.add(
                                        buildDeferredYouTubePreviewItem(entry, isAudioOnly)
                                    )
                                }
                                emptyList()
                            } else {
                                deferredCollectionItems.add(
                                    PreviewItemState(
                                        sourceUrl = url,
                                        platform = SupportedPlatform.YOUTUBE,
                                        title = if (YouTubeScraper.isPlaylistUrl(url)) "YouTube Playlist" else "YouTube Channel",
                                        isVideo = !isAudioOnly,
                                        isAudioOnly = isAudioOnly,
                                        errorMessage = collectionRes.exceptionOrNull()?.message,
                                    )
                                )
                                emptyList()
                            }
                        }
                        else -> listOf(url)
                    }
                }.distinct()
            }

            val deferredItems = expandedUrls.map { targetUrl ->
                async(Dispatchers.IO) {
                    val platform = PlatformDetector.detectPlatform(targetUrl)
                    try {
                        val scraper = ScraperFactory.getScraper(platform)
                        val extractionResult = scraper.extract(targetUrl)
                        if (extractionResult.isSuccess) {
                            val rawMediaItem = extractionResult.getOrThrow()
                            val mediaItem = rawMediaItem.copy(sourceUrl = targetUrl)

                            val directArchiveUrl = mediaItem.downloadUrls.firstOrNull() ?: targetUrl
                            val isZipArchive = mediaItem.title.endsWith(".zip", ignoreCase = true) ||
                                directArchiveUrl.substringBefore('?').endsWith(".zip", ignoreCase = true)
                            val isRarArchive = mediaItem.title.endsWith(".rar", ignoreCase = true) ||
                                directArchiveUrl.substringBefore('?').endsWith(".rar", ignoreCase = true)
                            val archiveHeaders = mapOf("User-Agent" to FileHosterResolver.DESKTOP_UA)

                            val knownArchiveSize = mediaItem.formatOptions.firstOrNull()?.fileSizeEstimate ?: -1L
                            if (isZipArchive && !isAudioOnly) {
                                val zipEntries = try {
                                    RemoteZipReader.listRemoteMediaEntries(
                                        url = directArchiveUrl,
                                        headers = archiveHeaders,
                                        knownTotalSize = knownArchiveSize,
                                    )
                                } catch (_: Exception) {
                                    emptyList()
                                }
                                if (zipEntries.isNotEmpty()) {
                                    return@async zipEntries.map { entry ->
                                        val isEntryVideo = FileHosterResolver.inferIsVideo(entry.displayName)
                                        val ext = FileHosterResolver.inferExtension(entry.displayName, fallbackIsVideo = isEntryVideo)
                                        val streamUrl = LocalZipStreamServer.registerRemoteEntry(
                                            zipUrl = directArchiveUrl,
                                            headers = archiveHeaders,
                                            entry = entry,
                                        )
                                        val modeBadge = if (entry.isStoredUncompressed) "ZIP Store" else "ZIP Deflate"
                                        val opt = MediaFormatOption(
                                            id = "zip_entry_${entry.localHeaderOffset}",
                                            label = "${if (isEntryVideo) "Video" else "Audio"} ($ext • $modeBadge)",
                                            downloadUrl = streamUrl,
                                            isVideo = isEntryVideo,
                                            qualityLabel = modeBadge,
                                            fileSizeEstimate = entry.uncompressedSize.coerceAtLeast(entry.compressedSize),
                                            ext = ext,
                                        )
                                        PreviewItemState(
                                            sourceUrl = targetUrl,
                                            platform = platform,
                                            title = entry.displayName,
                                            thumbnailUri = mediaItem.thumbnailUri,
                                            isVideo = isEntryVideo,
                                            formatOptions = listOf(opt),
                                            selectedFormat = opt,
                                            isAudioOnly = !isEntryVideo,
                                            mediaItem = mediaItem.copy(
                                                title = entry.displayName,
                                                downloadUrls = listOf(streamUrl),
                                                isVideo = isEntryVideo,
                                                formatOptions = listOf(opt),
                                            ),
                                        )
                                    }
                                }
                            } else if (isRarArchive && !isAudioOnly) {
                                val rarEntries = try {
                                    RemoteRarReader.listRemotePlayableMediaEntries(
                                        url = directArchiveUrl,
                                        headers = archiveHeaders,
                                        knownTotalSize = knownArchiveSize,
                                    )
                                } catch (_: Exception) {
                                    emptyList()
                                }
                                if (rarEntries.isNotEmpty()) {
                                    return@async rarEntries.map { entry ->
                                        val isEntryVideo = FileHosterResolver.inferIsVideo(entry.displayName)
                                        val ext = FileHosterResolver.inferExtension(entry.displayName, fallbackIsVideo = isEntryVideo)
                                        val streamUrl = LocalZipStreamServer.registerRemoteRarEntry(
                                            rarUrl = directArchiveUrl,
                                            headers = archiveHeaders,
                                            entry = entry,
                                        )
                                        val modeBadge = if (entry.isStreamable) {
                                            "${entry.version.name} Store"
                                        } else {
                                            "${entry.version.name} Stream"
                                        }
                                        val opt = MediaFormatOption(
                                            id = "rar_entry_${entry.headerOffset}",
                                            label = "${if (isEntryVideo) "Video" else "Audio"} ($ext • $modeBadge)",
                                            downloadUrl = streamUrl,
                                            isVideo = isEntryVideo,
                                            qualityLabel = modeBadge,
                                            fileSizeEstimate = entry.unpackedSize.coerceAtLeast(entry.packedSize),
                                            ext = ext,
                                        )
                                        PreviewItemState(
                                            sourceUrl = targetUrl,
                                            platform = platform,
                                            title = entry.displayName,
                                            thumbnailUri = mediaItem.thumbnailUri,
                                            isVideo = isEntryVideo,
                                            formatOptions = listOf(opt),
                                            selectedFormat = opt,
                                            isAudioOnly = !isEntryVideo,
                                            mediaItem = mediaItem.copy(
                                                title = entry.displayName,
                                                downloadUrls = listOf(streamUrl),
                                                isVideo = isEntryVideo,
                                                formatOptions = listOf(opt),
                                            ),
                                        )
                                    }
                                }
                            }

                            val options = if (mediaItem.formatOptions.isNotEmpty()) {
                                mediaItem.formatOptions
                            } else {
                                val isVid = mediaItem.isVideo
                                val directUrl = mediaItem.downloadUrls.firstOrNull() ?: targetUrl
                                val inferredExt = inferPreservedExtension(mediaItem.title, directUrl)
                                val ext = if (isVid) {
                                    inferredExt ?: "mp4"
                                } else {
                                    inferredExt ?: "bin"
                                }
                                val fileLabel = if (isVid) {
                                    AppStrings.get(R.string.format_video_original_label, "Video (Original Quality)")
                                } else {
                                    val baseLabel = AppStrings.get(R.string.format_download_file, "Download File")
                                    if (ext != "bin") "$baseLabel (${ext.uppercase()})" else baseLabel
                                }
                                val opts = mutableListOf<MediaFormatOption>()
                                opts.add(
                                    MediaFormatOption(
                                        id = "default_media",
                                        label = fileLabel,
                                        downloadUrl = directUrl,
                                        isVideo = isVid,
                                        qualityLabel = if (!isVid && ext != "bin") ext.uppercase() else null,
                                        ext = ext,
                                    )
                                )
                                if (isVid) {
                                    val audioExt = if (!mediaItem.audioUrl.isNullOrBlank()) {
                                        com.suzu.downloader.worker.DownloadPostProcessor.resolveAudioExtension(
                                            audioUrl = mediaItem.audioUrl,
                                            formatOptions = mediaItem.formatOptions,
                                            defaultExt = "m4a",
                                        )
                                    } else {
                                        "m4a"
                                    }
                                    val audioLabel = if (audioExt.equals("mp3", ignoreCase = true)) {
                                        "Audio Saja (MP3)"
                                    } else {
                                        "Audio Saja (M4A)"
                                    }
                                    opts.add(
                                        MediaFormatOption(
                                            id = "default_audio",
                                            label = audioLabel,
                                            downloadUrl = mediaItem.audioUrl ?: directUrl,
                                            isVideo = false,
                                            ext = audioExt,
                                        )
                                    )
                                }
                                opts
                            }

                            val selectedOption = if (isAudioOnly) {
                                options.firstOrNull { isAudioFormatOption(it) } ?: options.firstOrNull()
                            } else {
                                val hasLivePhotoOptions = options.any {
                                    it.id == "tiktok_all_motion_photos" ||
                                        it.id == "tiktok_motion_photo_1" ||
                                        it.id == "tiktok_all_live_videos" ||
                                        it.id == "tiktok_live_video_1"
                                }
                                val ctx = application
                                if (hasLivePhotoOptions && ctx != null) {
                                    when (UserPreferencesRepository.getLivePhotoDownloadModeSync(ctx)) {
                                        com.suzu.downloader.data.preferences.LivePhotoDownloadMode.MOTION_PHOTO ->
                                            options.firstOrNull { it.id == "tiktok_all_motion_photos" || it.id == "tiktok_motion_photo_1" }
                                        com.suzu.downloader.data.preferences.LivePhotoDownloadMode.VIDEO_ONLY ->
                                            options.firstOrNull { it.id == "tiktok_all_live_videos" || it.id == "tiktok_live_video_1" }
                                        com.suzu.downloader.data.preferences.LivePhotoDownloadMode.VIDEO_WITH_MUSIC ->
                                            options.firstOrNull { it.id == "tiktok_all_live_videos_music" || it.id == "tiktok_live_video_music_single" }
                                                ?: options.firstOrNull { it.id == "tiktok_all_live_videos" || it.id == "tiktok_live_video_1" }
                                    } ?: options.firstOrNull()
                                } else {
                                    options.firstOrNull { it.isVideo } ?: options.firstOrNull()
                                }
                            }

                            listOf(
                                PreviewItemState(
                                    sourceUrl = targetUrl,
                                    platform = platform,
                                    title = mediaItem.title,
                                    thumbnailUri = mediaItem.thumbnailUri,
                                    isVideo = mediaItem.isVideo,
                                    isCarousel = mediaItem.isCarousel,
                                    carouselCount = mediaItem.downloadUrls.size,
                                    formatOptions = options,
                                    selectedFormat = selectedOption,
                                    isAudioOnly = isAudioOnly || isAudioFormatOption(selectedOption),
                                    mediaItem = mediaItem,
                                )
                            )
                        } else {
                            val fallbackTitle = targetUrl.substringAfterLast('/').substringBefore('?').takeIf { it.isNotBlank() } ?: "Download"
                            val fallbackOptions = listOf(
                                MediaFormatOption(id = "default_video", label = AppStrings.get(R.string.format_video_best, "Video (Best Quality)"), downloadUrl = targetUrl, isVideo = true, ext = "mp4"),
                                MediaFormatOption(id = "default_audio", label = AppStrings.get(R.string.format_audio_only_m4a, "Audio Only (M4A)"), downloadUrl = targetUrl, isVideo = false, ext = "m4a"),
                            )
                            val sel = if (isAudioOnly) fallbackOptions[1] else fallbackOptions[0]
                            listOf(
                                PreviewItemState(
                                    sourceUrl = targetUrl,
                                    platform = platform,
                                    title = fallbackTitle,
                                    thumbnailUri = null,
                                    isVideo = !isAudioOnly,
                                    formatOptions = fallbackOptions,
                                    selectedFormat = sel,
                                    isAudioOnly = isAudioOnly,
                                    errorMessage = extractionResult.exceptionOrNull()?.message,
                                )
                            )
                        }
                    } catch (e: Exception) {
                        val fallbackTitle = targetUrl.substringAfterLast('/').substringBefore('?').takeIf { it.isNotBlank() } ?: "Download"
                        val fallbackOptions = listOf(
                            MediaFormatOption(id = "default_video", label = AppStrings.get(R.string.format_video_best, "Video (Best Quality)"), downloadUrl = targetUrl, isVideo = true, ext = "mp4"),
                            MediaFormatOption(id = "default_audio", label = AppStrings.get(R.string.format_audio_only_m4a, "Audio Only (M4A)"), downloadUrl = targetUrl, isVideo = false, ext = "m4a"),
                        )
                        val sel = if (isAudioOnly) fallbackOptions[1] else fallbackOptions[0]
                        listOf(
                            PreviewItemState(
                                sourceUrl = targetUrl,
                                platform = platform,
                                title = fallbackTitle,
                                thumbnailUri = null,
                                isVideo = !isAudioOnly,
                                formatOptions = fallbackOptions,
                                selectedFormat = sel,
                                isAudioOnly = isAudioOnly,
                                errorMessage = e.message,
                            )
                        )
                    }
                }
            }

            val extractedItems = (deferredItems.awaitAll().flatten() + deferredCollectionItems)
                .distinctBy { it.sourceUrl }
            _isExtracting.value = false
            _unifiedPreviewState.value = UnifiedPreviewSheetState(
                items = extractedItems,
                isScheduleMode = isScheduleMode,
            )

            probeSizesForUnifiedPreview(extractedItems)
        }
    }

    private fun buildDeferredYouTubePreviewItem(
        entry: YouTubeScraper.ExpandedCollectionEntry,
        isAudioOnly: Boolean,
    ): PreviewItemState {
        val deferredOptions = listOf(
            MediaFormatOption(
                id = "deferred_auto",
                label = AppStrings.get(R.string.format_video_best_mp4, "Best Quality Video (MP4)"),
                downloadUrl = "",
                isVideo = true,
                qualityLabel = AppStrings.get(R.string.format_quality_best, "Best"),
                ext = "mp4",
            ),
            MediaFormatOption(
                id = "deferred_1080p",
                label = "1080p (MP4)",
                downloadUrl = "",
                isVideo = true,
                qualityLabel = "1080p",
                ext = "mp4",
            ),
            MediaFormatOption(
                id = "deferred_720p",
                label = "720p (MP4)",
                downloadUrl = "",
                isVideo = true,
                qualityLabel = "720p",
                ext = "mp4",
            ),
            MediaFormatOption(
                id = "deferred_360p",
                label = "360p (MP4)",
                downloadUrl = "",
                isVideo = true,
                qualityLabel = "360p",
                ext = "mp4",
            ),
            MediaFormatOption(
                id = "deferred_audio",
                label = AppStrings.get(R.string.format_audio_only_m4a, "Audio Only (M4A)"),
                downloadUrl = "",
                isVideo = false,
                qualityLabel = "Audio",
                ext = "m4a",
            ),
        )
        val selected = if (isAudioOnly) {
            deferredOptions.last()
        } else {
            deferredOptions.first()
        }
        return PreviewItemState(
            sourceUrl = entry.url,
            platform = SupportedPlatform.YOUTUBE,
            title = entry.title,
            thumbnailUri = entry.thumbnailUrl,
            isVideo = !isAudioOnly,
            formatOptions = deferredOptions,
            selectedFormat = selected,
            isAudioOnly = isAudioOnly,
            mediaItem = null,
        )
    }

    private fun probeSizesForUnifiedPreview(items: List<PreviewItemState>) {
        unifiedProbeJob?.cancel()
        unifiedProbeJob = viewModelScope.launch(Dispatchers.IO) {
            val probedCache = mutableMapOf<String, Long>()
            val updatedItems = items.toMutableList()

            for (itemIndex in updatedItems.indices) {
                val item = updatedItems[itemIndex]
                val updatedOptions = item.formatOptions.toMutableList()
                var optionsChanged = false

                for (optIndex in updatedOptions.indices) {
                    val opt = updatedOptions[optIndex]
                    if (opt.downloadUrl.isBlank() || opt.id.startsWith("deferred_")) continue
                    if (opt.fileSizeEstimate != null && opt.fileSizeEstimate > 0L) continue

                    val size = if (probedCache.containsKey(opt.downloadUrl)) {
                        probedCache[opt.downloadUrl]
                    } else {
                        val probed = DownloadFormatUtils.probeRemoteFileSize(opt.downloadUrl)
                        if (probed != null && probed > 0L) {
                            probedCache[opt.downloadUrl] = probed
                        }
                        probed
                    }

                    if (size != null && size > 0L) {
                        val isExtractedAudio = !opt.isVideo && (opt.ext in listOf("m4a", "mp3") || opt.id.contains("audio", ignoreCase = true))
                        val finalSize = if (isExtractedAudio) (size * 0.12).toLong().coerceAtLeast(300_000L) else size
                        updatedOptions[optIndex] = opt.copy(fileSizeEstimate = finalSize)
                        optionsChanged = true
                    }
                }

                if (optionsChanged) {
                    val currentSelected = item.selectedFormat
                    val newSelected = updatedOptions.firstOrNull { it.id == currentSelected?.id } ?: currentSelected
                    updatedItems[itemIndex] = item.copy(
                        formatOptions = updatedOptions,
                        selectedFormat = newSelected,
                    )

                    val currentState = _unifiedPreviewState.value
                    if (currentState != null) {
                        _unifiedPreviewState.value = currentState.copy(items = updatedItems.toList())
                    }
                }
            }
        }
    }

    fun dismissUnifiedPreview() {
        unifiedProbeJob?.cancel()
        _unifiedPreviewState.value = null
    }

    fun togglePreviewItemSelection(itemId: String) {
        val current = _unifiedPreviewState.value ?: return
        val updated = current.items.map {
            if (it.id == itemId) it.copy(isSelected = !it.isSelected) else it
        }
        _unifiedPreviewState.value = current.copy(items = updated)
    }

    fun selectPreviewItemFormat(itemId: String, format: MediaFormatOption) {
        val current = _unifiedPreviewState.value ?: return
        val isAudio = isAudioFormatOption(format)
        val updated = current.items.map {
            if (it.id == itemId) {
                it.copy(
                    selectedFormat = format,
                    isAudioOnly = isAudio,
                    isVideo = format.isVideo,
                )
            } else it
        }
        _unifiedPreviewState.value = current.copy(items = updated)
    }

    private fun inferPreservedExtension(title: String, directUrl: String): String? {
        val knownExts = setOf(
            "mp4", "mkv", "webm", "mov", "avi", "3gp", "flv", "m4v",
            "mp3", "wav", "m4a", "aac", "ogg", "opus", "flac",
            "jpg", "jpeg", "png", "webp", "gif", "svg", "avif", "heic", "bmp",
            "pdf", "doc", "docx", "xls", "xlsx", "ppt", "pptx", "txt", "csv", "json", "xml",
            "zip", "rar", "7z", "tar", "gz", "bz2", "xz", "tgz",
            "apk", "aab", "exe", "msi", "deb", "rpm", "dmg", "iso", "img", "bin", "torrent",
            "html", "htm", "xhtml", "epub", "srt", "vtt", "ass",
        )
        val candidates = listOf(
            title.substringBefore('?').substringBefore('#'),
            directUrl.substringBefore('?').substringBefore('#').substringAfterLast('/'),
        )
        for (candidate in candidates) {
            if (!candidate.contains('.')) continue
            val ext = candidate.substringAfterLast('.').lowercase()
            if (ext in knownExts) return ext
        }
        return null
    }

    private fun isAudioFormatOption(opt: MediaFormatOption?): Boolean {
        if (opt == null || opt.isVideo) return false
        val ext = opt.ext.lowercase()
        if (ext in setOf("mp3", "m4a", "ogg", "opus", "flac", "wav", "aac")) return true
        if (ext in setOf("jpg", "jpeg", "png", "webp", "gif", "bmp", "heic", "avif")) return false
        if (opt.id.contains("photo", ignoreCase = true) || opt.id.contains("image", ignoreCase = true)) return false
        return opt.id.contains("audio", ignoreCase = true) || opt.id.contains("music", ignoreCase = true)
    }

    private fun isBatchFormatOption(opt: MediaFormatOption?): Boolean {
        if (opt == null) return false
        return opt.batchUrls.isNotEmpty() ||
            opt.id == "tiktok_all_photos" ||
            opt.id == "instagram_all_photos" ||
            opt.id == "tiktok_all_live_videos" ||
            opt.id == "tiktok_all_live_videos_music" ||
            opt.id == "tiktok_all_motion_photos"
    }

    private fun buildBatchCarouselMediaItem(
        mediaItem: MediaItem,
        opt: MediaFormatOption,
    ): Pair<MediaItem, List<String?>> {
        val urls = opt.batchUrls.ifEmpty { mediaItem.downloadUrls }
        val baseTitle = mediaItem.title.substringBeforeLast('.')
        val ext = opt.ext.ifBlank { if (opt.isVideo) "mp4" else "jpg" }
        val batchTitle = when (opt.id) {
            "tiktok_all_motion_photos" -> "${baseTitle}_Motion.$ext"
            "tiktok_all_live_videos" -> "${baseTitle}_Live.$ext"
            "tiktok_all_live_videos_music" -> "${baseTitle}_LiveMusic.$ext"
            else -> "${baseTitle}.$ext"
        }
        val companions = if (opt.isVideo) {
            opt.batchCompanionUrls
        } else {
            opt.batchCompanionUrls.map {
                com.suzu.downloader.downloader.MotionPhotoMuxer.wrapMotionVideoUrl(it)
            }
        }
        val adjusted = mediaItem.copy(
            title = batchTitle,
            downloadUrls = urls,
            isVideo = opt.isVideo,
            isCarousel = urls.size > 1,
        )
        return adjusted to companions
    }

    fun toggleSaveToVault(isVault: Boolean) {
        val current = _unifiedPreviewState.value ?: return
        _unifiedPreviewState.value = current.copy(isSaveToVault = isVault)
    }

    private data class ResolvedEnqueueParams(
        val isAudio: Boolean,
        val customTitle: String,
        val directMediaUrl: String?,
        val audioUrl: String?,
        val preferredQuality: String?,
    )

    private fun resolveEnqueueParams(item: PreviewItemState): ResolvedEnqueueParams {
        val mediaItem = item.mediaItem
        val opt = item.selectedFormat
        val isAudio = if (opt != null) isAudioFormatOption(opt) else item.isAudioOnly

        val ext = if (opt != null && opt.ext.isNotBlank()) ".${opt.ext}" else if (isAudio) ".m4a" else ".mp4"
        val cleanTitle = DirectLinkScraper.sanitizeFileName(item.title).ifBlank { "Download" }
        val suffixAfterDot = cleanTitle.substringAfterLast('.', "")
        val hasKnownExt = cleanTitle.contains('.') && suffixAfterDot.length in 1..5 && suffixAfterDot.all { it.isLetterOrDigit() }
        val baseTitle = if (hasKnownExt) cleanTitle.substringBeforeLast('.') else cleanTitle

        val resolvedTitle = when {
            opt?.id == "tiktok_dynamic_video" -> "${baseTitle}_dynamic$ext"
            opt?.id?.startsWith("tiktok_live_video_") == true -> {
                val idx = opt.id.substringAfter("tiktok_live_video_")
                "${baseTitle}_live_$idx$ext"
            }
            opt?.id?.startsWith("tiktok_motion_photo_") == true -> {
                val idx = opt.id.substringAfter("tiktok_motion_photo_")
                "${baseTitle}_motion_${idx}_MP.jpg"
            }
            opt?.id?.startsWith("tiktok_photo_") == true -> {
                val idx = opt.id.substringAfter("tiktok_photo_")
                "${baseTitle}_slide_$idx$ext"
            }
            hasKnownExt -> "$baseTitle$ext"
            else -> "$cleanTitle$ext"
        }

        val isDeferredOrError = opt == null ||
            opt.id.startsWith("deferred_") ||
            opt.id.startsWith("default_") ||
            opt.downloadUrl.isBlank() ||
            item.errorMessage != null

        val directUrl = if (isDeferredOrError) null else opt?.downloadUrl
        val resolvedAudioUrl = when {
            !isDeferredOrError && !opt?.companionUrl.isNullOrBlank() -> {
                if (opt!!.isVideo) {
                    opt.companionUrl
                } else {
                    com.suzu.downloader.downloader.MotionPhotoMuxer.wrapMotionVideoUrl(opt.companionUrl!!)
                }
            }
            !isDeferredOrError && !isAudio && (opt?.id == "default_media" || opt?.requiresAudioMux == true) -> {
                mediaItem?.audioUrl
            }
            else -> null
        }
        val preferredQuality = when {
            opt == null || opt.id == "deferred_auto" || opt.id.startsWith("default_") -> null
            else -> opt.qualityLabel ?: opt.label
        }

        return ResolvedEnqueueParams(
            isAudio = isAudio,
            customTitle = resolvedTitle,
            directMediaUrl = directUrl,
            audioUrl = resolvedAudioUrl,
            preferredQuality = preferredQuality,
        )
    }

    fun confirmUnifiedDownloadNow() {
        val current = _unifiedPreviewState.value ?: return
        dismissUnifiedPreview()
        val app = application ?: return

        val selectedItems = current.items.filter { it.isSelected }
        if (selectedItems.isEmpty()) return

        viewModelScope.launch {
            for (item in selectedItems) {
                val mediaItem = item.mediaItem
                val opt = item.selectedFormat
                if (mediaItem != null && opt != null && isBatchFormatOption(opt)) {
                    val (batchItem, companions) = buildBatchCarouselMediaItem(mediaItem, opt)
                    QueueOrchestrator.enqueueCarousel(
                        context = app,
                        mediaItem = batchItem,
                        isVault = current.isSaveToVault,
                        companionAudioUrls = companions,
                    )
                    continue
                }

                val params = resolveEnqueueParams(item)
                val headersJson = mediaItem?.customHeaders
                    ?.takeIf { it.isNotEmpty() }
                    ?.let { org.json.JSONObject(it).toString() }
                QueueOrchestrator.enqueue(
                    context = app,
                    url = item.sourceUrl,
                    isAudioOnly = params.isAudio,
                    customTitle = params.customTitle,
                    directMediaUrl = params.directMediaUrl,
                    thumbnailUri = item.thumbnailUri,
                    audioUrl = params.audioUrl,
                    preferredQuality = params.preferredQuality,
                    isVault = current.isSaveToVault,
                    headersJson = headersJson,
                )
            }

            val locContext = LocaleHelper.getLocalizedContext(app)
            val msg = if (selectedItems.size > 1) {
                locContext.getString(R.string.batch_download_enqueued, selectedItems.size)
            } else {
                locContext.getString(R.string.status_starting_download)
            }
            _uiEvent.emit(HomeUiEvent.ShowToast(msg))
        }
    }

    fun confirmUnifiedSchedule(targetTimestamp: Long, networkRequirement: String) {
        val current = _unifiedPreviewState.value ?: return
        dismissUnifiedPreview()
        val app = application ?: return

        val selectedItems = current.items.filter { it.isSelected }
        if (selectedItems.isEmpty()) return

        viewModelScope.launch {
            for (item in selectedItems) {
                val params = resolveEnqueueParams(item)
                QueueOrchestrator.enqueue(
                    context = app,
                    url = item.sourceUrl,
                    isAudioOnly = params.isAudio,
                    customTitle = params.customTitle,
                    directMediaUrl = params.directMediaUrl,
                    thumbnailUri = item.thumbnailUri,
                    audioUrl = params.audioUrl,
                    scheduledTime = targetTimestamp,
                    networkRequirement = networkRequirement,
                    preferredQuality = params.preferredQuality,
                    isVault = current.isSaveToVault,
                )
            }

            val locContext = LocaleHelper.getLocalizedContext(app)
            val timeStr = SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(targetTimestamp))
            val netStr = if (networkRequirement == "WIFI_ONLY") {
                locContext.getString(R.string.schedule_network_wifi)
            } else {
                locContext.getString(R.string.schedule_network_any)
            }
            _uiEvent.emit(HomeUiEvent.ShowToast(locContext.getString(R.string.schedule_success_toast, timeStr, netStr)))
        }
    }

    fun exportFromVaultToGallery(item: DownloadHistoryItem) {
        val app = application ?: return
        viewModelScope.launch {
            val mediaStoreManager = MediaStoreManager(app)
            val newUri = withContext(Dispatchers.IO) {
                com.suzu.downloader.data.vault.VaultManager.exportToGallery(app, item, mediaStoreManager)
            }
            if (newUri != null) {
                downloadRepository.updateMediaUriAndVault(item.id, newUri.toString(), false)
                val locContext = LocaleHelper.getLocalizedContext(app)
                _uiEvent.emit(HomeUiEvent.ShowToast(locContext.getString(R.string.vault_export_success)))
            }
        }
    }

    fun moveToVault(item: DownloadHistoryItem) {
        val app = application ?: return
        viewModelScope.launch {
            val mediaStoreManager = MediaStoreManager(app)
            val targetFile = withContext(Dispatchers.IO) {
                com.suzu.downloader.data.vault.VaultManager.moveToVault(app, item, mediaStoreManager)
            }
            if (targetFile != null) {
                val newUri = android.net.Uri.fromFile(targetFile)
                downloadRepository.updateMediaUriAndVault(item.id, newUri.toString(), true)
                val locContext = LocaleHelper.getLocalizedContext(app)
                _uiEvent.emit(HomeUiEvent.ShowToast(locContext.getString(R.string.vault_move_success)))
            }
        }
    }

    fun deleteVaultItem(item: DownloadHistoryItem) {
        val app = application ?: return
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                com.suzu.downloader.data.vault.VaultManager.deleteVaultFile(app, item)
            }
            downloadRepository.deleteById(item.id)
            val locContext = LocaleHelper.getLocalizedContext(app)
            _uiEvent.emit(HomeUiEvent.ShowToast(locContext.getString(R.string.delete_file_success)))
        }
    }

    private fun resolveFormatSizes(mediaItem: MediaItem) {
        sizeProbeJob?.cancel()
        sizeProbeJob = viewModelScope.launch(Dispatchers.IO) {
            val updatedOptions = mediaItem.formatOptions.toMutableList()
            val probedCache = mutableMapOf<String, Long>()

            for (i in updatedOptions.indices) {
                val opt = updatedOptions[i]
                if (opt.fileSizeEstimate != null && opt.fileSizeEstimate > 0L) {
                    continue
                }

                val size = if (probedCache.containsKey(opt.downloadUrl)) {
                    probedCache[opt.downloadUrl]
                } else {
                    val probed = com.suzu.downloader.downloader.DownloadFormatUtils.probeRemoteFileSize(opt.downloadUrl)
                    if (probed != null && probed > 0L) {
                        probedCache[opt.downloadUrl] = probed
                    }
                    probed
                }

                if (size != null && size > 0L) {
                    val isExtractedAudio = !opt.isVideo && (opt.ext in listOf("m4a", "mp3") || opt.id.contains("audio", ignoreCase = true)) &&
                            (opt.downloadUrl == mediaItem.downloadUrls.firstOrNull() || opt.downloadUrl == mediaItem.sourceUrl)
                    val finalSize = if (isExtractedAudio) {
                        (size * 0.12).toLong().coerceAtLeast(300_000L)
                    } else {
                        size
                    }

                    updatedOptions[i] = opt.copy(fileSizeEstimate = finalSize)
                    val currentPreview = _previewMediaItem.value
                    if (currentPreview != null && currentPreview.title == mediaItem.title) {
                        _previewMediaItem.value = currentPreview.copy(formatOptions = updatedOptions.toList())
                    }
                }
            }
        }
    }

    fun dismissPreview() {
        sizeProbeJob?.cancel()
        _previewMediaItem.value = null
    }

    fun confirmFormatDownload(mediaItem: MediaItem, option: MediaFormatOption) {
        sizeProbeJob?.cancel()
        _previewMediaItem.value = null
        if (application == null) return
        if (isBatchFormatOption(option)) {
            viewModelScope.launch {
                val (batchItem, companions) = buildBatchCarouselMediaItem(mediaItem, option)
                QueueOrchestrator.enqueueCarousel(
                    context = application,
                    mediaItem = batchItem,
                    companionAudioUrls = companions,
                )
                val locContext = LocaleHelper.getLocalizedContext(application)
                _uiEvent.emit(HomeUiEvent.ShowToast(locContext.getString(R.string.batch_download_enqueued, batchItem.downloadUrls.size)))
            }
            return
        }
        viewModelScope.launch {
            val isAudio = isAudioFormatOption(option)
            val ext = if (option.ext.isNotBlank()) ".${option.ext}" else if (isAudio) ".m4a" else ".mp4"
            val base = mediaItem.title.substringBeforeLast('.')
            val title = when {
                option.id == "tiktok_dynamic_video" -> "${base}_dynamic$ext"
                option.id.startsWith("tiktok_live_video_") -> {
                    val idx = option.id.substringAfter("tiktok_live_video_")
                    "${base}_live_$idx$ext"
                }
                option.id.startsWith("tiktok_motion_photo_") -> {
                    val idx = option.id.substringAfter("tiktok_motion_photo_")
                    "${base}_motion_${idx}_MP.jpg"
                }
                option.id.startsWith("tiktok_photo_") -> {
                    val idx = option.id.substringAfter("tiktok_photo_")
                    "${base}_slide_$idx$ext"
                }
                mediaItem.title.contains('.') -> "$base$ext"
                else -> "${mediaItem.title}$ext"
            }
            val originalUrl = mediaItem.sourceUrl?.takeIf {
                it.startsWith("http://", ignoreCase = true) || it.startsWith("https://", ignoreCase = true)
            } ?: option.downloadUrl

            val resolvedAudioUrl = when {
                !option.companionUrl.isNullOrBlank() -> {
                    if (option.isVideo) {
                        option.companionUrl
                    } else {
                        com.suzu.downloader.downloader.MotionPhotoMuxer.wrapMotionVideoUrl(option.companionUrl)
                    }
                }
                !isAudio && (option.id == "default_media" || option.requiresAudioMux) -> {
                    mediaItem.audioUrl
                }
                else -> null
            }
            val headersJson = mediaItem.customHeaders
                .takeIf { it.isNotEmpty() }
                ?.let { org.json.JSONObject(it).toString() }

            QueueOrchestrator.enqueue(
                context = application,
                url = originalUrl,
                isAudioOnly = isAudio,
                customTitle = title,
                directMediaUrl = option.downloadUrl,
                thumbnailUri = mediaItem.thumbnailUri,
                audioUrl = resolvedAudioUrl,
                headersJson = headersJson,
            )
            val locContext = LocaleHelper.getLocalizedContext(application)
            _uiEvent.emit(HomeUiEvent.ShowToast(locContext.getString(R.string.status_starting_download)))
        }
    }

    fun confirmDownloadAllCarousel(mediaItem: MediaItem) {
        _previewMediaItem.value = null
        if (application == null) return
        viewModelScope.launch {
            QueueOrchestrator.enqueueCarousel(
                context = application,
                mediaItem = mediaItem,
            )
            val locContext = LocaleHelper.getLocalizedContext(application)
            _uiEvent.emit(HomeUiEvent.ShowToast(locContext.getString(R.string.batch_download_enqueued, mediaItem.downloadUrls.size)))
        }
    }

    fun downloadUrl(url: String, isAudioOnly: Boolean = false) {
        val trimmed = url.trim()
        if (trimmed.isBlank()) {
            viewModelScope.launch {
                val locContext = application?.let { LocaleHelper.getLocalizedContext(it) }
                val msg = locContext?.getString(R.string.error_empty_url) ?: "URL cannot be empty"
                _uiEvent.emit(HomeUiEvent.ShowToast(msg))
            }
            return
        }

        val extracted = UrlExtractor.extractUrls(trimmed)
        if (extracted.size > 1) {
            downloadBatchUrls(extracted, isAudioOnly)
            return
        }

        val targetUrl = extracted.firstOrNull() ?: trimmed

        viewModelScope.launch {
            if (application == null) {
                _uiEvent.emit(HomeUiEvent.ShowToast("Processing: $targetUrl"))
                return@launch
            }

            // Jika mode Audio Saja langsung aktif, bypass picker resolusi video
            if (isAudioOnly) {
                QueueOrchestrator.enqueue(application, targetUrl, isAudioOnly = true)
                val locContext = LocaleHelper.getLocalizedContext(application)
                _uiEvent.emit(HomeUiEvent.ShowToast(locContext.getString(R.string.status_extracting_audio)))
                return@launch
            }

            _isExtracting.value = true
            try {
                val scraper = ScraperFactory.getScraperForUrl(targetUrl)
                val extractionResult = withContext(Dispatchers.IO) { scraper.extract(targetUrl) }
                _isExtracting.value = false

                if (extractionResult.isSuccess) {
                    val rawMediaItem = extractionResult.getOrThrow()
                    val mediaItem = rawMediaItem.copy(sourceUrl = targetUrl)
                    // Jika ada beberapa opsi format/resolusi, atau merupakan carousel, tampilkan picker
                    if (mediaItem.formatOptions.size > 1 || mediaItem.isCarousel) {
                        _previewMediaItem.value = mediaItem
                        resolveFormatSizes(mediaItem)
                        return@launch
                    }
                }
            } catch (_: Exception) {
                _isExtracting.value = false
            }

            // Smart Fallback: Langsung daftarkan ke QueueOrchestrator
            QueueOrchestrator.enqueue(application, targetUrl, isAudioOnly = false)
            val locContext = LocaleHelper.getLocalizedContext(application)
            _uiEvent.emit(HomeUiEvent.ShowToast(locContext.getString(R.string.processing_download)))
        }
    }

    fun onHistoryItemClick(item: DownloadHistoryItem) {
        if (item.status == "FAILED") {
            retryDownload(item)
            return
        }
        viewModelScope.launch {
            val app = application
            val mediaStoreManager = if (app != null) MediaStoreManager(app) else null
            val activeUri = mediaStoreManager?.findMediaStoreUri(item.mediaUri, item.fileName)
            val exists = activeUri != null

            if (exists) {
                val activeUriStr = activeUri.toString()
                val updatedItem = if (item.mediaUri != activeUriStr) {
                    val newItem = item.copy(mediaUri = activeUriStr)
                    downloadRepository.insert(newItem.toEntity())
                    newItem
                } else item
                _uiEvent.emit(HomeUiEvent.OpenMedia(updatedItem))
            } else if (!item.sourceUrl.isNullOrBlank()) {
                // File fisik belum ada / dipulihkan dari cadangan -> unduh ulang!
                val locContext = application?.let { LocaleHelper.getLocalizedContext(it) }
                val msg = locContext?.getString(R.string.retrying_download) ?: "Mengunduh ulang berkas..."
                _uiEvent.emit(HomeUiEvent.ShowToast(msg))
                retryDownload(item)
            } else {
                // Auto-Prune instan saat diklik jika file fisik sudah hilang dan tidak ada tautan sumber
                downloadRepository.deleteById(item.id)
                val locContext = application?.let { LocaleHelper.getLocalizedContext(it) }
                val msg = locContext?.getString(R.string.error_file_missing_history_cleaned)
                    ?: "Physical file not found on device; history has been cleaned."
                _uiEvent.emit(HomeUiEvent.ShowToast(msg))
            }
        }
    }

    fun deleteHistory(id: Long, deletePhysicalFile: Boolean = false, mediaUri: String? = null, fileName: String? = null) {
        viewModelScope.launch(Dispatchers.IO) {
            if (!deletePhysicalFile || application == null) {
                downloadRepository.deleteById(id)
                if (application != null && downloadRepository.getAllHistoryList().isEmpty()) {
                    UserPreferencesRepository.setHistoryExplicitlyClearedSync(application, true)
                }
                val locContext = application?.let { LocaleHelper.getLocalizedContext(it) }
                val msg = locContext?.getString(R.string.delete_history_success) ?: "Riwayat berhasil dihapus"
                _uiEvent.emit(HomeUiEvent.ShowToast(msg))
                return@launch
            }

            val mediaStoreManager = MediaStoreManager(application)
            when (val result = mediaStoreManager.deletePhysicalMedia(mediaUri, fileName)) {
                is DeleteResult.Success -> {
                    downloadRepository.deleteById(id)
                    if (downloadRepository.getAllHistoryList().isEmpty()) {
                        UserPreferencesRepository.setHistoryExplicitlyClearedSync(application, true)
                    }
                    val locContext = LocaleHelper.getLocalizedContext(application)
                    val msg = locContext.getString(R.string.delete_file_success)
                    _uiEvent.emit(HomeUiEvent.ShowToast(msg))
                }
                is DeleteResult.RequiresPermission -> {
                    // Minta konfirmasi penghapusan sistem ke pengguna via Activity result
                    _uiEvent.emit(HomeUiEvent.RequestDeletePermission(result.intentSender, listOf(id), isMultiple = false))
                }
                is DeleteResult.Failed -> {
                    downloadRepository.deleteById(id)
                    val locContext = LocaleHelper.getLocalizedContext(application)
                    val msg = locContext.getString(R.string.delete_history_success)
                    _uiEvent.emit(HomeUiEvent.ShowToast(msg))
                }
            }
        }
    }

    fun deleteMultipleHistory(items: List<DownloadHistoryItem>, deletePhysicalFiles: Boolean = false) {
        if (items.isEmpty()) return
        viewModelScope.launch(Dispatchers.IO) {
            if (!deletePhysicalFiles || application == null) {
                for (item in items) {
                    downloadRepository.deleteById(item.id)
                }
                if (application != null && downloadRepository.getAllHistoryList().isEmpty()) {
                    UserPreferencesRepository.setHistoryExplicitlyClearedSync(application, true)
                }
                val count = items.size
                val locContext = application?.let { LocaleHelper.getLocalizedContext(it) }
                val msg = locContext?.getString(R.string.bulk_delete_history_success, count)
                    ?: "$count riwayat berhasil dihapus"
                _uiEvent.emit(HomeUiEvent.ShowToast(msg))
                return@launch
            }

            val mediaStoreManager = MediaStoreManager(application)
            when (val result = mediaStoreManager.deleteMultiplePhysicalMedia(items)) {
                is BulkDeleteResult.Completed -> {
                    for (item in items) {
                        downloadRepository.deleteById(item.id)
                    }
                    if (downloadRepository.getAllHistoryList().isEmpty()) {
                        UserPreferencesRepository.setHistoryExplicitlyClearedSync(application, true)
                    }
                    val count = items.size
                    val locContext = LocaleHelper.getLocalizedContext(application)
                    val msg = locContext.getString(R.string.bulk_delete_success, count)
                    _uiEvent.emit(HomeUiEvent.ShowToast(msg))
                }
                is BulkDeleteResult.RequiresPermission -> {
                    // Hapus item yang berhasil dihapus langsung dari database
                    for (id in result.directlyDeletedIds) {
                        downloadRepository.deleteById(id)
                    }
                    // Mintakan konfirmasi sistem untuk item yang tersisa
                    _uiEvent.emit(
                        HomeUiEvent.RequestDeletePermission(
                            intentSender = result.intentSender,
                            itemIds = result.idsNeedingPermission,
                            isMultiple = items.size > 1,
                        )
                    )
                }
            }
        }
    }

    fun confirmDeleteAfterPermission(ids: List<Long>, isMultiple: Boolean) {
        viewModelScope.launch(Dispatchers.IO) {
            for (id in ids) {
                downloadRepository.deleteById(id)
            }
            if (application != null && downloadRepository.getAllHistoryList().isEmpty()) {
                UserPreferencesRepository.setHistoryExplicitlyClearedSync(application, true)
            }
            val locContext = application?.let { LocaleHelper.getLocalizedContext(it) }
            val msg = if (isMultiple) {
                locContext?.getString(R.string.bulk_delete_success, ids.size)
                    ?: "${ids.size} file dan riwayat berhasil dihapus"
            } else {
                locContext?.getString(R.string.delete_file_success)
                    ?: "File dan riwayat berhasil dihapus"
            }
            _uiEvent.emit(HomeUiEvent.ShowToast(msg))
        }
    }

    fun renameHistoryItem(itemId: Long, rawNewName: String) {
        if (application == null || itemId <= 0L) return
        viewModelScope.launch(Dispatchers.IO) {
            val entity = downloadRepository.getById(itemId) ?: return@launch
            val locContext = LocaleHelper.getLocalizedContext(application)
            val targetName = MediaStoreManager.sanitizeRenamedFileName(rawNewName, entity.fileName)
            if (targetName.isNullOrBlank()) {
                _uiEvent.emit(HomeUiEvent.ShowToast(locContext.getString(R.string.rename_file_invalid)))
                return@launch
            }
            if (targetName == entity.fileName) return@launch

            if (entity.isVault) {
                val renamedFile = VaultManager.renameVaultFile(application, entity.toHistoryItem(), targetName)
                if (renamedFile == null) {
                    _uiEvent.emit(HomeUiEvent.ShowToast(locContext.getString(R.string.rename_file_failed)))
                    return@launch
                }
                val newUriStr = Uri.fromFile(renamedFile).toString()
                val updatedThumb = if (!entity.thumbnailUri.isNullOrBlank() &&
                    (entity.thumbnailUri == entity.mediaUri || entity.thumbnailUri.startsWith("file:", ignoreCase = true))
                ) {
                    newUriStr
                } else {
                    entity.thumbnailUri
                }
                downloadRepository.insert(
                    entity.copy(
                        fileName = renamedFile.name,
                        mediaUri = newUriStr,
                        thumbnailUri = updatedThumb,
                    )
                )
                PersistentHistoryIndex.renameRecord(
                    oldFileName = entity.fileName,
                    newFileName = renamedFile.name,
                    fallbackSourceUrl = entity.sourceUrl,
                    fallbackPlatform = entity.platform,
                    fallbackThumbnailUrl = updatedThumb,
                    context = application,
                )
                _uiEvent.emit(HomeUiEvent.MediaRenamed(entity.id, renamedFile.name, newUriStr))
                _uiEvent.emit(HomeUiEvent.ShowToast(locContext.getString(R.string.rename_file_success)))
                return@launch
            }

            executeMediaStoreRename(entity, targetName)
        }
    }

    fun retryRenameAfterPermission(itemId: Long, newFileName: String) {
        if (application == null || itemId <= 0L) return
        viewModelScope.launch(Dispatchers.IO) {
            val entity = downloadRepository.getById(itemId) ?: return@launch
            executeMediaStoreRename(entity, newFileName)
        }
    }

    private suspend fun executeMediaStoreRename(
        entity: com.suzu.downloader.data.local.entity.DownloadHistoryEntity,
        targetName: String,
    ) {
        val app = application ?: return
        val locContext = LocaleHelper.getLocalizedContext(app)
        val mediaStoreManager = MediaStoreManager(app)
        when (val result = mediaStoreManager.renamePhysicalMedia(entity.mediaUri, entity.fileName, targetName)) {
            is RenameResult.Success -> {
                val updatedThumb = if (!entity.thumbnailUri.isNullOrBlank() &&
                    !entity.thumbnailUri.startsWith("http://", ignoreCase = true) &&
                    !entity.thumbnailUri.startsWith("https://", ignoreCase = true)
                ) {
                    result.newMediaUri
                } else {
                    entity.thumbnailUri
                }
                downloadRepository.insert(
                    entity.copy(
                        fileName = result.newFileName,
                        mediaUri = result.newMediaUri,
                        thumbnailUri = updatedThumb,
                    )
                )
                PersistentHistoryIndex.renameRecord(
                    oldFileName = entity.fileName,
                    newFileName = result.newFileName,
                    fallbackSourceUrl = entity.sourceUrl,
                    fallbackPlatform = entity.platform,
                    fallbackThumbnailUrl = updatedThumb,
                    context = app,
                )
                val customFolderUri = UserPreferencesRepository.getCustomDownloadFolderUriSync(app)
                if (!customFolderUri.isNullOrBlank()) {
                    SafHistoryHelper.renameSafDownloadHistory(
                        context = app,
                        treeUriString = customFolderUri,
                        oldFileName = entity.fileName,
                        newFileName = result.newFileName,
                        fallbackSourceUrl = entity.sourceUrl,
                        fallbackPlatform = entity.platform,
                    )
                }
                _uiEvent.emit(HomeUiEvent.MediaRenamed(entity.id, result.newFileName, result.newMediaUri))
                _uiEvent.emit(HomeUiEvent.ShowToast(locContext.getString(R.string.rename_file_success)))
            }
            is RenameResult.RequiresPermission -> {
                _uiEvent.emit(HomeUiEvent.RequestRenamePermission(result.intentSender, entity.id, targetName))
            }
            is RenameResult.Failed -> {
                _uiEvent.emit(HomeUiEvent.ShowToast(locContext.getString(R.string.rename_file_failed)))
            }
        }
    }

    fun clearAllHistory() {
        viewModelScope.launch {
            if (application != null) {
                UserPreferencesRepository.setHistoryExplicitlyClearedSync(application, true)
            }
            downloadRepository.clearAll()
            val locContext = application?.let { LocaleHelper.getLocalizedContext(it) }
            val msg = locContext?.getString(R.string.all_history_cleared)
                ?: "All history cleared successfully"
            _uiEvent.emit(HomeUiEvent.ShowToast(msg))
        }
    }

    companion object {
        val Factory: ViewModelProvider.Factory = viewModelFactory {
            initializer {
                val application = (this[ViewModelProvider.AndroidViewModelFactory.APPLICATION_KEY] as SuzuApplication)
                val container = application.container
                HomeViewModel(
                    downloadRepository = container.downloadRepository,
                    application = application,
                    preferencesRepository = container.userPreferencesRepository,
                )
            }
        }
    }
}
