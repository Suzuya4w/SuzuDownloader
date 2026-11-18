package com.suzu.downloader.ui.screens

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.suzu.downloader.SuzuApplication
import com.suzu.downloader.data.model.AppThemeMode
import com.suzu.downloader.data.preferences.UserPreferencesRepository
import com.suzu.downloader.data.repository.DownloadRepository
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class SettingsUiState(
    val themeMode: AppThemeMode = AppThemeMode.SYSTEM,
    val standbyNotificationEnabled: Boolean = true,
)

sealed interface SettingsUiEvent {
    data class ShowToast(val message: String) : SettingsUiEvent
}

class SettingsViewModel(
    private val preferencesRepository: UserPreferencesRepository,
    private val downloadRepository: DownloadRepository,
) : ViewModel() {

    val uiState: StateFlow<SettingsUiState> = combine(
        preferencesRepository.themeMode,
        preferencesRepository.standbyNotificationEnabled,
    ) { theme, standby ->
        SettingsUiState(
            themeMode = theme,
            standbyNotificationEnabled = standby,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = SettingsUiState(),
    )

    private val _uiEvent = MutableSharedFlow<SettingsUiEvent>()
    val uiEvent: SharedFlow<SettingsUiEvent> = _uiEvent.asSharedFlow()

    fun setThemeMode(mode: AppThemeMode) {
        viewModelScope.launch {
            preferencesRepository.setThemeMode(mode)
        }
    }

    fun setStandbyNotificationEnabled(enabled: Boolean) {
        viewModelScope.launch {
            preferencesRepository.setStandbyNotificationEnabled(enabled)
        }
    }

    fun clearAllHistory() {
        viewModelScope.launch {
            downloadRepository.clearAll()
            _uiEvent.emit(SettingsUiEvent.ShowToast("Semua riwayat berhasil dibersihkan"))
        }
    }

    companion object {
        val Factory: ViewModelProvider.Factory = viewModelFactory {
            initializer {
                val application = (this[ViewModelProvider.AndroidViewModelFactory.APPLICATION_KEY] as SuzuApplication)
                SettingsViewModel(
                    preferencesRepository = application.userPreferencesRepository,
                    downloadRepository = application.downloadRepository,
                )
            }
        }
    }
}
