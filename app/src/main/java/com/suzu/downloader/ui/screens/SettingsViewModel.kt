package com.suzu.downloader.ui.screens

import android.app.Application
import androidx.annotation.StringRes
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.suzu.downloader.BuildConfig
import com.suzu.downloader.R
import com.suzu.downloader.SuzuApplication
import com.suzu.downloader.data.media.MediaStoreManager
import com.suzu.downloader.data.model.AppLanguage
import com.suzu.downloader.data.model.AppThemeMode
import com.suzu.downloader.data.network.UpdateChecker
import com.suzu.downloader.data.network.UpdateInfo
import com.suzu.downloader.data.preferences.UserPreferencesRepository
import com.suzu.downloader.data.repository.DownloadRepository
import com.suzu.downloader.downloader.DownloadFormatUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class SettingsUiState(
    val themeMode: AppThemeMode = AppThemeMode.SYSTEM,
    val appLanguage: AppLanguage = AppLanguage.SYSTEM,
    val standbyNotificationEnabled: Boolean = true,
    val isCheckingUpdate: Boolean = false,
    val updateInfo: UpdateInfo? = null,
    val downloadOnlyWifi: Boolean = false,
    val stagingCacheBytes: Long = 0L,
    val customDownloadFolderUri: String? = null,
    val customDownloadFolderLabel: String? = null,
)

sealed interface SettingsUiEvent {
    data class ShowToast(val message: String) : SettingsUiEvent
    data class ShowToastRes(@param:StringRes val resId: Int, val formatArgs: List<Any> = emptyList()) : SettingsUiEvent
}

class SettingsViewModel(
    private val preferencesRepository: UserPreferencesRepository,
    private val downloadRepository: DownloadRepository,
    private val updateChecker: UpdateChecker = UpdateChecker(),
    private val application: Application? = null,
) : ViewModel() {

    private val _isCheckingUpdate = MutableStateFlow(false)
    private val _updateInfo = MutableStateFlow<UpdateInfo?>(null)
    private val _stagingCacheBytes = MutableStateFlow(0L)

    init {
        refreshCacheSize()
    }

    private val initialLanguage = if (application != null) {
        UserPreferencesRepository.getAppLanguageSync(application)
    } else {
        AppLanguage.SYSTEM
    }

    private val initialFolderUri = if (application != null) {
        UserPreferencesRepository.getCustomDownloadFolderUriSync(application)
    } else null

    val uiState: StateFlow<SettingsUiState> = combine(
        preferencesRepository.themeMode,
        preferencesRepository.appLanguage,
        preferencesRepository.standbyNotificationEnabled,
        preferencesRepository.downloadOnlyWifi,
        preferencesRepository.customDownloadFolderUri,
        _isCheckingUpdate,
        _updateInfo,
        _stagingCacheBytes,
    ) { args: Array<Any?> ->
        val customUri = args[4] as? String
        SettingsUiState(
            themeMode = args[0] as AppThemeMode,
            appLanguage = args[1] as AppLanguage,
            standbyNotificationEnabled = args[2] as Boolean,
            downloadOnlyWifi = args[3] as Boolean,
            customDownloadFolderUri = customUri,
            customDownloadFolderLabel = UserPreferencesRepository.getReadablePathFromTreeUri(customUri),
            isCheckingUpdate = args[5] as Boolean,
            updateInfo = args[6] as? UpdateInfo,
            stagingCacheBytes = args[7] as Long,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = SettingsUiState(
            appLanguage = initialLanguage,
            customDownloadFolderUri = initialFolderUri,
            customDownloadFolderLabel = UserPreferencesRepository.getReadablePathFromTreeUri(initialFolderUri),
        ),
    )

    private val _uiEvent = MutableSharedFlow<SettingsUiEvent>()
    val uiEvent: SharedFlow<SettingsUiEvent> = _uiEvent.asSharedFlow()

    fun refreshCacheSize() {
        if (application != null) {
            viewModelScope.launch(Dispatchers.IO) {
                val size = MediaStoreManager(application).getStagingCacheSizeBytes()
                _stagingCacheBytes.value = size
            }
        }
    }

    fun clearStagingCache() {
        if (application == null) return
        viewModelScope.launch(Dispatchers.IO) {
            val freed = MediaStoreManager(application).clearStagingCache()
            _stagingCacheBytes.value = MediaStoreManager(application).getStagingCacheSizeBytes()
            val formatted = DownloadFormatUtils.formatBytes(freed)
            _uiEvent.emit(SettingsUiEvent.ShowToastRes(R.string.cache_cleared, listOf(formatted)))
        }
    }

    fun setThemeMode(mode: AppThemeMode) {
        viewModelScope.launch {
            preferencesRepository.setThemeMode(mode)
        }
    }

    fun setAppLanguage(language: AppLanguage) {
        viewModelScope.launch {
            preferencesRepository.setAppLanguage(language)
        }
    }

    fun setStandbyNotificationEnabled(enabled: Boolean) {
        viewModelScope.launch {
            preferencesRepository.setStandbyNotificationEnabled(enabled)
        }
    }

    fun setDownloadOnlyWifi(enabled: Boolean) {
        viewModelScope.launch {
            preferencesRepository.setDownloadOnlyWifi(enabled)
        }
    }

    fun clearAllHistory() {
        viewModelScope.launch {
            if (application != null) {
                UserPreferencesRepository.setHistoryExplicitlyClearedSync(application, true)
            }
            downloadRepository.clearAll()
            _uiEvent.emit(SettingsUiEvent.ShowToastRes(R.string.history_cleared))
        }
    }

    fun scanAndRestoreDownloads() {
        viewModelScope.launch(Dispatchers.IO) {
            if (application == null) return@launch
            val mediaStoreManager = MediaStoreManager(application)
            val existingOnDisk = mediaStoreManager.scanAndRestoreExistingDownloads()
            var restoredCount = 0
            for (file in existingOnDisk) {
                if (!downloadRepository.existsByFileName(file.fileName)) {
                    val restoredUrl = DownloadFormatUtils.resolveUrlFromFileName(file.fileName)
                    val fileToInsert = if (restoredUrl != null) file.copy(sourceUrl = restoredUrl) else file
                    downloadRepository.insert(fileToInsert)
                    restoredCount++
                }
            }
            UserPreferencesRepository.setInitialScanDoneSync(application, true)
            UserPreferencesRepository.setHistoryExplicitlyClearedSync(application, false)
            val msg = if (restoredCount > 0) {
                "$restoredCount unduhan berhasil dipulihkan dari penyimpanan"
            } else {
                "Penyimpanan sinkron (tidak ada file unduhan baru yang ditemukan)"
            }
            _uiEvent.emit(SettingsUiEvent.ShowToast(msg))
        }
    }

    fun setCustomDownloadFolder(uriString: String?) {
        viewModelScope.launch {
            preferencesRepository.setCustomDownloadFolderUri(uriString)
            if (!uriString.isNullOrBlank()) {
                val label = UserPreferencesRepository.getReadablePathFromTreeUri(uriString) ?: uriString
                _uiEvent.emit(SettingsUiEvent.ShowToastRes(R.string.folder_permission_granted, listOf(label)))
            } else {
                _uiEvent.emit(SettingsUiEvent.ShowToastRes(R.string.folder_reset_success))
            }
        }
    }

    fun checkForUpdates() {
        viewModelScope.launch {
            _isCheckingUpdate.value = true
            val result = updateChecker.checkForUpdates()
            _isCheckingUpdate.value = false

            result.onSuccess { info ->
                if (info.hasUpdate) {
                    _updateInfo.value = info
                } else {
                    _uiEvent.emit(
                        SettingsUiEvent.ShowToastRes(
                            R.string.update_already_latest,
                            listOf(BuildConfig.VERSION_NAME),
                        )
                    )
                }
            }.onFailure { err ->
                _uiEvent.emit(
                    SettingsUiEvent.ShowToastRes(
                        R.string.update_check_failed,
                        listOf(err.localizedMessage ?: ""),
                    )
                )
            }
        }
    }

    fun dismissUpdateDialog() {
        _updateInfo.value = null
    }

    companion object {
        val Factory: ViewModelProvider.Factory = viewModelFactory {
            initializer {
                val application = (this[ViewModelProvider.AndroidViewModelFactory.APPLICATION_KEY] as SuzuApplication)
                SettingsViewModel(
                    preferencesRepository = application.userPreferencesRepository,
                    downloadRepository = application.downloadRepository,
                    application = application,
                )
            }
        }
    }
}
