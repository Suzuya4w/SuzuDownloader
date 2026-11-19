package com.suzu.downloader.ui.screens

import android.app.Application
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.suzu.downloader.SuzuApplication
import com.suzu.downloader.data.media.MediaStoreManager
import com.suzu.downloader.data.model.DownloadHistoryItem
import com.suzu.downloader.data.model.toHistoryItem
import com.suzu.downloader.data.repository.DownloadRepository
import com.suzu.downloader.worker.DownloadWorkManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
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

class HomeViewModel(
    private val downloadRepository: DownloadRepository,
    private val application: Application? = null,
) : ViewModel() {

    init {
        syncHistoryWithStorage()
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

    fun downloadUrl(url: String) {
        val trimmed = url.trim()
        if (trimmed.isBlank()) {
            viewModelScope.launch {
                _uiEvent.emit(HomeUiEvent.ShowToast("URL tidak boleh kosong"))
            }
            return
        }

        viewModelScope.launch {
            if (application != null) {
                DownloadWorkManager.enqueue(application, trimmed)
                _uiEvent.emit(HomeUiEvent.ShowToast("Memulai pengunduhan di latar belakang..."))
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
                )
            }
        }
    }
}
