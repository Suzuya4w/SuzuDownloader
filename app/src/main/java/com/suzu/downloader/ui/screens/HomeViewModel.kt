package com.suzu.downloader.ui.screens

import android.app.Application
import android.content.IntentSender
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.suzu.downloader.R
import com.suzu.downloader.SuzuApplication
import com.suzu.downloader.data.media.BulkDeleteResult
import com.suzu.downloader.data.media.DeleteResult
import com.suzu.downloader.data.media.MediaStoreManager
import com.suzu.downloader.data.model.DownloadHistoryItem
import com.suzu.downloader.data.model.MediaFormatOption
import com.suzu.downloader.data.model.MediaItem
import com.suzu.downloader.data.model.toHistoryItem
import com.suzu.downloader.data.preferences.HistorySortMode
import com.suzu.downloader.data.preferences.HistoryViewMode
import com.suzu.downloader.data.preferences.UserPreferencesRepository
import com.suzu.downloader.data.repository.DownloadRepository
import com.suzu.downloader.scraper.ScraperFactory
import com.suzu.downloader.ui.util.LocaleHelper
import com.suzu.downloader.worker.DownloadWorkManager
import kotlinx.coroutines.Dispatchers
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
}

data class ActiveDownloadTask(
    val id: String,
    val title: String,
    val progress: Int,
    val status: String,
    val speed: String? = null,
    val isIndeterminate: Boolean = progress <= 5,
    val isPaused: Boolean = false,
    val targetUrl: String? = null,
    val isAudioOnly: Boolean = false,
    val platform: String? = null,
    val downloadedBytes: Long = 0L,
    val totalBytes: Long = 0L,
)

class HomeViewModel(
    private val downloadRepository: DownloadRepository,
    private val application: Application? = null,
    private val preferencesRepository: UserPreferencesRepository? = null,
) : ViewModel() {

    private val isSyncing = java.util.concurrent.atomic.AtomicBoolean(false)

    init {
        syncHistoryWithStorage()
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
            downloadRepository.getPausedDownloads(),
        ) { workInfos, pausedEntities ->
            val locContext = LocaleHelper.getLocalizedContext(application)
            val activeList = workInfos.filter {
                it.state == androidx.work.WorkInfo.State.RUNNING || it.state == androidx.work.WorkInfo.State.ENQUEUED
            }.map { info ->
                val title = info.progress.getString(com.suzu.downloader.worker.DownloadWorker.KEY_TITLE)
                    ?: locContext.getString(R.string.status_extracting_media)
                val progress = info.progress.getInt(com.suzu.downloader.worker.DownloadWorker.KEY_PROGRESS, 0)
                val speed = info.progress.getString(com.suzu.downloader.worker.DownloadWorker.KEY_SPEED)
                val status = info.progress.getString(com.suzu.downloader.worker.DownloadWorker.KEY_STATUS)
                    ?: if (info.state == androidx.work.WorkInfo.State.ENQUEUED) {
                        locContext.getString(R.string.status_queued)
                    } else {
                        locContext.getString(R.string.status_processing)
                    }
                val targetUrl = info.progress.getString(com.suzu.downloader.worker.DownloadWorker.KEY_URL)
                val isAudioOnly = info.progress.getBoolean(com.suzu.downloader.worker.DownloadWorker.KEY_AUDIO_ONLY, false)
                val platform = info.progress.getString(com.suzu.downloader.worker.DownloadWorker.KEY_PLATFORM)
                val downloadedBytes = info.progress.getLong(com.suzu.downloader.worker.DownloadWorker.KEY_DOWNLOADED_BYTES, 0L)
                val totalBytes = info.progress.getLong(com.suzu.downloader.worker.DownloadWorker.KEY_TOTAL_BYTES, 0L)

                ActiveDownloadTask(
                    id = info.id.toString(),
                    title = title,
                    progress = progress,
                    status = status,
                    speed = speed,
                    isIndeterminate = progress <= 5,
                    isPaused = false,
                    targetUrl = targetUrl,
                    isAudioOnly = isAudioOnly,
                    platform = platform,
                    downloadedBytes = downloadedBytes,
                    totalBytes = totalBytes,
                )
            }

            val pausedList = pausedEntities.map { entity ->
                val progress = if (entity.totalBytes > 0) {
                    ((entity.downloadedBytes * 100) / entity.totalBytes).toInt().coerceIn(0, 99)
                } else entity.downloadedBytes.toInt().coerceIn(0, 99)
                val pausedLabel = locContext.getString(R.string.status_paused)
                val status = if (progress > 0) "$pausedLabel ($progress%)" else pausedLabel

                ActiveDownloadTask(
                    id = entity.id.toString(),
                    title = entity.fileName,
                    progress = progress,
                    status = status,
                    speed = null,
                    isIndeterminate = false,
                    isPaused = true,
                    targetUrl = entity.sourceUrl,
                    isAudioOnly = entity.isAudioOnly,
                    platform = entity.platform,
                    downloadedBytes = entity.downloadedBytes,
                    totalBytes = entity.totalBytes,
                )
            }

            activeList + pausedList
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = emptyList(),
        )
    } else {
        kotlinx.coroutines.flow.MutableStateFlow(emptyList())
    }

    fun pauseDownload(task: ActiveDownloadTask) {
        if (application == null) return
        viewModelScope.launch {
            DownloadWorkManager.markAsPaused(task.id)
            try {
                DownloadWorkManager.cancelDownload(application, java.util.UUID.fromString(task.id))
            } catch (_: Exception) {}

            val entity = com.suzu.downloader.data.local.entity.DownloadHistoryEntity(
                fileName = task.title,
                platform = task.platform ?: com.suzu.downloader.data.model.SupportedPlatform.UNKNOWN.displayName,
                thumbnailUri = null,
                mediaUri = "",
                isVideo = !task.isAudioOnly,
                timestamp = System.currentTimeMillis(),
                status = "PAUSED",
                sourceUrl = task.targetUrl,
                isAudioOnly = task.isAudioOnly,
                downloadedBytes = task.progress.toLong(),
                totalBytes = 100L,
            )
            downloadRepository.insert(entity)
            val locContext = LocaleHelper.getLocalizedContext(application)
            _uiEvent.emit(HomeUiEvent.ShowToast(locContext.getString(R.string.download_paused)))
        }
    }

    fun resumeDownload(task: ActiveDownloadTask) {
        if (application == null || task.targetUrl.isNullOrBlank()) return
        viewModelScope.launch {
            val idLong = task.id.toLongOrNull()
            if (idLong != null) {
                downloadRepository.deleteById(idLong)
            }
            DownloadWorkManager.enqueue(application, task.targetUrl, task.isAudioOnly)
            val locContext = LocaleHelper.getLocalizedContext(application)
            _uiEvent.emit(HomeUiEvent.ShowToast(locContext.getString(R.string.download_resumed)))
        }
    }

    fun cancelActiveTask(task: ActiveDownloadTask) {
        if (application == null) return
        viewModelScope.launch {
            if (task.isPaused) {
                val idLong = task.id.toLongOrNull()
                if (idLong != null) {
                    downloadRepository.deleteById(idLong)
                }
                val mediaStoreManager = MediaStoreManager(application)
                mediaStoreManager.cleanupStagingFile(task.title)
            } else {
                try {
                    DownloadWorkManager.cancelDownload(application, java.util.UUID.fromString(task.id))
                } catch (_: Exception) {}
            }
            val locContext = LocaleHelper.getLocalizedContext(application)
            _uiEvent.emit(HomeUiEvent.ShowToast(locContext.getString(R.string.download_cancelled)))
        }
    }

    fun cancelDownload(workId: String) {
        val matchingTask = activeDownloads.value.firstOrNull { it.id == workId }
        if (matchingTask != null) {
            cancelActiveTask(matchingTask)
        } else if (application != null) {
            try {
                DownloadWorkManager.cancelDownload(application, java.util.UUID.fromString(workId))
                viewModelScope.launch {
                    val locContext = LocaleHelper.getLocalizedContext(application)
                    _uiEvent.emit(HomeUiEvent.ShowToast(locContext.getString(R.string.download_cancelled)))
                }
            } catch (_: Exception) {}
        }
    }

    fun retryDownload(item: DownloadHistoryItem) {
        if (application == null || item.sourceUrl.isNullOrBlank()) return
        viewModelScope.launch {
            downloadRepository.deleteById(item.id)
            DownloadWorkManager.enqueue(application, item.sourceUrl, item.isAudioOnly)
            val locContext = LocaleHelper.getLocalizedContext(application)
            _uiEvent.emit(HomeUiEvent.ShowToast(locContext.getString(R.string.retrying_download)))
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

    private val _uiEvent = MutableSharedFlow<HomeUiEvent>()
    val uiEvent: SharedFlow<HomeUiEvent> = _uiEvent.asSharedFlow()

    /**
     * Penyelarasan Dua Arah (Two-Way Sync):
     * 1. Auto-Deduplicate: Membersihkan entri duplikat yang mungkin terjadi pasca install ulang
     * 2. Auto-Prune: Membersihkan riwayat yang file fisiknya telah dihapus dari luar (Google Foto/ZArchiver)
     * 3. Auto-Restore: Memulihkan entri jika pengguna pernah mengunduh file sebelumnya (hanya saat first install atau manual scan)
     */
    fun syncHistoryWithStorage(forceRestore: Boolean = false) {
        viewModelScope.launch(Dispatchers.IO) {
            if (application == null) return@launch
            if (!isSyncing.compareAndSet(false, true)) {
                // Hindari eksekusi ganda jika sync sedang berlangsung
                return@launch
            }
            try {
                val mediaStoreManager = MediaStoreManager(application)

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
                            }
                        }
                        validList.add(bestItem)
                    }
                }

                // 2. Auto-Prune (Bersihkan riwayat yatim/hantu hanya untuk status COMPLETED jika file fisik hilang)
                for (item in validList) {
                    if (item.status == "COMPLETED" && !mediaStoreManager.checkMediaExists(item.mediaUri)) {
                        downloadRepository.deleteById(item.id)
                        seenFileNames.remove(item.fileName.lowercase().trim())
                    } else if (item.sourceUrl.isNullOrBlank()) {
                        val restoredUrl = com.suzu.downloader.downloader.DownloadFormatUtils.resolveUrlFromFileName(item.fileName)
                        if (restoredUrl != null) {
                            downloadRepository.insert(item.copy(sourceUrl = restoredUrl))
                        }
                    } else if (!item.sourceUrl.startsWith("http://", ignoreCase = true) && !item.sourceUrl.startsWith("https://", ignoreCase = true)) {
                        val restoredUrl = com.suzu.downloader.downloader.DownloadFormatUtils.resolveUrlFromFileName(item.fileName)
                        downloadRepository.insert(item.copy(sourceUrl = restoredUrl))
                    }
                }

                // 3. Auto-Restore: Dilakukan jika:
                //    - Pengguna meminta manual (forceRestore = true)
                //    - ATAU database masih kosong pasca install/reinstall (dan belum pernah dibersihkan sengaja)
                //    - ATAU belum pernah melakukan initial scan
                val isDbEmpty = validList.isEmpty()
                val isExplicitlyCleared = UserPreferencesRepository.isHistoryExplicitlyClearedSync(application)
                val shouldRestore = forceRestore || (!UserPreferencesRepository.hasCompletedInitialScanSync(application) && !isExplicitlyCleared) || (isDbEmpty && !isExplicitlyCleared)
                if (shouldRestore) {
                    val existingOnDisk = mediaStoreManager.scanAndRestoreExistingDownloads()
                    var restoredCount = 0
                    for (file in existingOnDisk) {
                        val norm = file.fileName.lowercase().trim()
                        if (!seenFileNames.contains(norm) && !downloadRepository.existsByFileName(file.fileName)) {
                            val restoredUrl = com.suzu.downloader.downloader.DownloadFormatUtils.resolveUrlFromFileName(file.fileName)
                            val fileToInsert = if (restoredUrl != null) file.copy(sourceUrl = restoredUrl) else file
                            seenFileNames.add(norm)
                            downloadRepository.insert(fileToInsert)
                            restoredCount++
                        }
                    }
                    UserPreferencesRepository.setInitialScanDoneSync(application, true)
                    UserPreferencesRepository.setHistoryExplicitlyClearedSync(application, false)
                    if (forceRestore) {
                        val msg = if (restoredCount > 0) {
                            "$restoredCount unduhan berhasil dipulihkan dari penyimpanan"
                        } else {
                            "Penyimpanan sinkron (tidak ada unduhan baru yang ditemukan)"
                        }
                        _uiEvent.emit(HomeUiEvent.ShowToast(msg))
                    }
                }
            } finally {
                isSyncing.set(false)
            }
        }
    }

    private val _previewMediaItem = MutableStateFlow<MediaItem?>(null)
    val previewMediaItem: StateFlow<MediaItem?> = _previewMediaItem.asStateFlow()

    private val _isExtracting = MutableStateFlow(false)
    val isExtracting: StateFlow<Boolean> = _isExtracting.asStateFlow()

    private var sizeProbeJob: kotlinx.coroutines.Job? = null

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
        if (option.id == "tiktok_all_photos" || option.id == "instagram_all_photos") {
            confirmDownloadAllCarousel(mediaItem)
            return
        }
        viewModelScope.launch {
            val isAudio = option.ext in listOf("mp3", "m4a", "ogg") || !option.isVideo
            val ext = if (option.ext.isNotBlank()) ".${option.ext}" else if (isAudio) ".mp3" else ".mp4"
            val title = when {
                option.id == "tiktok_dynamic_video" -> {
                    val base = mediaItem.title.substringBeforeLast('.')
                    "${base}_dynamic$ext"
                }
                option.id.startsWith("tiktok_photo_") -> {
                    val idx = option.id.substringAfter("tiktok_photo_")
                    val base = mediaItem.title.substringBeforeLast('.')
                    "${base}_slide_$idx$ext"
                }
                mediaItem.title.contains('.') -> {
                    mediaItem.title.substringBeforeLast('.') + ext
                }
                else -> {
                    "${mediaItem.title}$ext"
                }
            }
            val originalUrl = mediaItem.sourceUrl?.takeIf {
                it.startsWith("http://", ignoreCase = true) || it.startsWith("https://", ignoreCase = true)
            } ?: option.downloadUrl

            DownloadWorkManager.enqueue(
                context = application,
                url = originalUrl,
                isAudioOnly = isAudio,
                customTitle = title,
                directMediaUrl = option.downloadUrl,
                thumbnailUri = mediaItem.thumbnailUri,
                audioUrl = if (!isAudio) mediaItem.audioUrl else null,
            )
            val locContext = LocaleHelper.getLocalizedContext(application)
            _uiEvent.emit(HomeUiEvent.ShowToast(locContext.getString(R.string.status_starting_download)))
        }
    }

    fun confirmDownloadAllCarousel(mediaItem: MediaItem) {
        _previewMediaItem.value = null
        if (application == null) return
        viewModelScope.launch {
            val originalUrl = mediaItem.sourceUrl?.takeIf {
                it.startsWith("http://", ignoreCase = true) || it.startsWith("https://", ignoreCase = true)
            } ?: mediaItem.downloadUrls.firstOrNull() ?: mediaItem.title

            DownloadWorkManager.enqueue(
                context = application,
                url = originalUrl,
                isAudioOnly = false,
                thumbnailUri = mediaItem.thumbnailUri,
            )
            val locContext = LocaleHelper.getLocalizedContext(application)
            _uiEvent.emit(HomeUiEvent.ShowToast(locContext.getString(R.string.status_starting_download)))
        }
    }

    fun downloadUrl(url: String, isAudioOnly: Boolean = false) {
        val trimmed = url.trim()
        if (trimmed.isBlank()) {
            viewModelScope.launch {
                _uiEvent.emit(HomeUiEvent.ShowToast("URL tidak boleh kosong"))
            }
            return
        }

        viewModelScope.launch {
            if (application == null) {
                _uiEvent.emit(HomeUiEvent.ShowToast("Memproses: $trimmed"))
                return@launch
            }

            // Jika mode Audio Saja langsung aktif, bypass picker resolusi video
            if (isAudioOnly) {
                DownloadWorkManager.enqueue(application, trimmed, isAudioOnly = true)
                _uiEvent.emit(HomeUiEvent.ShowToast("Memulai unduhan audio di latar belakang..."))
                return@launch
            }

            _isExtracting.value = true
            try {
                val scraper = ScraperFactory.getScraperForUrl(trimmed)
                val extractionResult = withContext(Dispatchers.IO) { scraper.extract(trimmed) }
                _isExtracting.value = false

                if (extractionResult.isSuccess) {
                    val rawMediaItem = extractionResult.getOrThrow()
                    val mediaItem = rawMediaItem.copy(sourceUrl = trimmed)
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

            // Smart Fallback: Langsung unduh kualitas terbaik jika hanya 1 opsi atau tidak perlu interaksi
            DownloadWorkManager.enqueue(application, trimmed, isAudioOnly = false)
            _uiEvent.emit(HomeUiEvent.ShowToast("Memulai pengunduhan di latar belakang..."))
        }
    }

    fun onHistoryItemClick(item: DownloadHistoryItem) {
        if (item.status == "FAILED") {
            retryDownload(item)
            return
        }
        viewModelScope.launch {
            val exists = if (application != null) {
                MediaStoreManager(application).checkMediaExists(item.mediaUri)
            } else true

            if (exists) {
                _uiEvent.emit(HomeUiEvent.OpenMedia(item))
            } else {
                // Auto-Prune instan saat diklik jika file fisik sudah hilang
                downloadRepository.deleteById(item.id)
                _uiEvent.emit(HomeUiEvent.ShowToast("File fisik tidak ditemukan di perangkat, riwayat telah dibersihkan."))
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

    fun clearAllHistory() {
        viewModelScope.launch {
            if (application != null) {
                UserPreferencesRepository.setHistoryExplicitlyClearedSync(application, true)
            }
            downloadRepository.clearAll()
            _uiEvent.emit(HomeUiEvent.ShowToast("Semua riwayat berhasil dibersihkan"))
        }
    }

    companion object {
        val Factory: ViewModelProvider.Factory = viewModelFactory {
            initializer {
                val application = (this[ViewModelProvider.AndroidViewModelFactory.APPLICATION_KEY] as SuzuApplication)
                HomeViewModel(
                    downloadRepository = application.downloadRepository,
                    application = application,
                    preferencesRepository = application.userPreferencesRepository,
                )
            }
        }
    }
}
