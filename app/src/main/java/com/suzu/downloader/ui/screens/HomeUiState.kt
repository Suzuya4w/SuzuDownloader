package com.suzu.downloader.ui.screens

import com.suzu.downloader.data.model.DownloadHistoryItem

sealed interface HomeUiState {
    data object Loading : HomeUiState
    data object Empty : HomeUiState
    data class Success(val history: List<DownloadHistoryItem>) : HomeUiState
}
