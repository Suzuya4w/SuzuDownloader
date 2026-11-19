package com.suzu.downloader.ui.screens

import android.app.Application
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.suzu.downloader.R
import com.suzu.downloader.SuzuApplication
import com.suzu.downloader.data.media.MediaStoreManager
import com.suzu.downloader.data.model.DownloadHistoryItem
import com.suzu.downloader.data.model.toHistoryItem
import com.suzu.downloader.data.preferences.HistorySortMode
import com.suzu.downloader.data.preferences.HistoryViewMode
import com.suzu.downloader.data.preferences.UserPreferencesRepository
import com.suzu.downloader.data.repository.DownloadRepository
import com.suzu.downloader.ui.util.LocaleHelper
import com.suzu.downloader.worker.DownloadWorkManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

sealed interface HomeUiEvent {
    data class ShowToast(val message: String) : HomeUiEvent
    data class OpenMedia(val item: DownloadHistoryItem) : HomeUiEvent
    data class MediaFileNotFound(val item: DownloadHistoryItem) : HomeUiEvent
}

data class ActiveDownloadTask(
    val id: String,
    val title: String,
    val progress: Int,
    val status: String,
    val speed: String? = null,
    val isIndeterminate: Boolean = progress <= 5,
)

class HomeViewModel(
    private val downloadRepository: DownloadRepository,
    private val application: Application? = null,
    private val preferencesRepository: UserPreferencesRepository? = null,
) : ViewModel() {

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
        DownloadWorkManager.getDownloadTasksFlow(application)
            .map { workInfos ->
                workInfos.filter {
                    it.state == androidx.work.WorkInfo.State.RUNNING || it.state == androidx.work.WorkInfo.State.ENQUEUED
                }.map { info ->
                    val locContext = application?.let { LocaleHelper.getLocalizedContext(it) }
                    val title = info.progress.getString(com.suzu.downloader.worker.DownloadWorker.KEY_TITLE)
                        ?: (locContext?.getString(R.string.status_extracting_media) ?: "Mengunduh media...")
                    val progress = info.progress.getInt(com.suzu.downloader.worker.DownloadWorker.KEY_PROGRESS, 0)
                    val speed = info.progress.getString(com.suzu.downloader.worker.DownloadWorker.KEY_SPEED)
                    val status = info.progress.getString(com.suzu.downloader.worker.DownloadWorker.KEY_STATUS)
                        ?: if (info.state == androidx.work.WorkInfo.State.ENQUEUED) {
                            locContext?.getString(R.string.status_queued) ?: "Dalam antrean…"
                        } else {
                            locContext?.getString(R.string.status_processing) ?: "Memproses…"
                        }
                    ActiveDownloadTask(
                        id = info.id.toString(),
                        title = title,
                        progress = progress,
                        status = status,
                        speed = speed,
                        isIndeterminate = progress <= 5,
                    )
                }
            }
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(5_000),
                initialValue = emptyList(),
            )
    } else {
        kotlinx.coroutines.flow.MutableStateFlow(emptyList())
    }

    fun cancelDownload(workId: String) {
        if (application != null) {
            try {
                DownloadWorkManager.cancelDownload(application, java.util.UUID.fromString(workId))
                viewModelScope.launch {
                    _uiEvent.emit(HomeUiEvent.ShowToast("Pengunduhan dibatalkan"))
                }
            } catch (_: Exception) {}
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
     * 1. Auto-Prune: Membersihkan riwayat yang file fisiknya telah dihapus dari luar (Google Foto/ZArchiver)
     * 2. Auto-Restore: Memulihkan entri jika pengguna pernah mengunduh file sebelumnya (misal pasca reinstall)
     */
    fun syncHistoryWithStorage() {
        viewModelScope.launch(Dispatchers.IO) {
            if (application == null) return@launch
            val mediaStoreManager = MediaStoreManager(application)

            // 1. Auto-Prune (Bersihkan riwayat yatim/hantu)
            val currentList = downloadRepository.getAllHistoryList()
            for (item in currentList) {
                if (!mediaStoreManager.checkMediaExists(item.mediaUri)) {
                    downloadRepository.deleteById(item.id)
                }
            }

            // 2. Auto-Restore (Pulihkan file lama di folder SuzuDownloader jika ada)
            val existingOnDisk = mediaStoreManager.scanAndRestoreExistingDownloads()
            for (file in existingOnDisk) {
                if (!downloadRepository.existsByFileName(file.fileName)) {
                    downloadRepository.insert(file)
                }
            }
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
            if (application != null) {
                DownloadWorkManager.enqueue(application, trimmed, isAudioOnly = isAudioOnly)
                val msg = if (isAudioOnly) "Memulai unduhan audio di latar belakang..." else "Memulai pengunduhan di latar belakang..."
                _uiEvent.emit(HomeUiEvent.ShowToast(msg))
            } else {
                _uiEvent.emit(HomeUiEvent.ShowToast("Memproses: $trimmed"))
            }
        }
    }

    fun onHistoryItemClick(item: DownloadHistoryItem) {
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

    fun deleteHistory(id: Long, deletePhysicalFile: Boolean = false, mediaUri: String? = null) {
        viewModelScope.launch {
            if (deletePhysicalFile && application != null && !mediaUri.isNullOrBlank()) {
                val deleted = MediaStoreManager(application).deletePhysicalMedia(mediaUri)
                downloadRepository.deleteById(id)
                val msg = if (deleted) "File dan riwayat berhasil dihapus" else "Riwayat dihapus (file fisik sudah tidak ada)"
                _uiEvent.emit(HomeUiEvent.ShowToast(msg))
            } else {
                downloadRepository.deleteById(id)
                _uiEvent.emit(HomeUiEvent.ShowToast("Riwayat berhasil dihapus"))
            }
        }
    }

    fun deleteMultipleHistory(items: List<DownloadHistoryItem>, deletePhysicalFiles: Boolean = false) {
        viewModelScope.launch(Dispatchers.IO) {
            val mediaStoreManager = application?.let { MediaStoreManager(it) }
            for (item in items) {
                if (deletePhysicalFiles && mediaStoreManager != null && !item.mediaUri.isNullOrBlank()) {
                    mediaStoreManager.deletePhysicalMedia(item.mediaUri)
                }
                downloadRepository.deleteById(item.id)
            }
            val count = items.size
            val msg = if (deletePhysicalFiles) {
                "$count file dan riwayat berhasil dihapus"
            } else {
                "$count riwayat berhasil dihapus"
            }
            _uiEvent.emit(HomeUiEvent.ShowToast(msg))
        }
    }

    fun clearAllHistory() {
        viewModelScope.launch {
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
