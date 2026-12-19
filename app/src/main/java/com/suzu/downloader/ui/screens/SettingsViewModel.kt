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
import com.suzu.downloader.data.model.DohMode
import com.suzu.downloader.data.model.NetworkConfig
import com.suzu.downloader.data.network.UpdateChecker
import com.suzu.downloader.data.network.UpdateInfo
import com.suzu.downloader.data.preferences.UserPreferencesRepository
import com.suzu.downloader.data.repository.CookieStorageRepository
import com.suzu.downloader.data.repository.DownloadRepository
import com.suzu.downloader.downloader.DownloadFormatUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class SettingsUiState(
    val themeMode: AppThemeMode = AppThemeMode.SYSTEM,
    val appLanguage: AppLanguage = AppLanguage.SYSTEM,
    val standbyNotificationEnabled: Boolean = true,
    val autoDetectClipboardEnabled: Boolean = true,
    val isCheckingUpdate: Boolean = false,
    val isDownloadingUpdate: Boolean = false,
    val updateDownloadProgress: Int = 0,
    val updateInfo: UpdateInfo? = null,
    val downloadOnlyWifi: Boolean = false,
    val stagingCacheBytes: Long = 0L,
    val customDownloadFolderUri: String? = null,
    val customDownloadFolderLabel: String? = null,
    val isInstagramLoggedIn: Boolean = false,
    val isYouTubeLoggedIn: Boolean = false,
    val isRedditLoggedIn: Boolean = false,
    val platformCookieStates: Map<String, Boolean> = emptyMap(),
    val networkConfig: NetworkConfig = NetworkConfig(),
    val maxConcurrentDownloads: Int = 2,
    val downloadThreads: Int = 4,
    val groupByPlatform: Boolean = false,
    val fileNameTemplate: String = com.suzu.downloader.util.FileNameFormatter.DEFAULT_TEMPLATE,
    val experimentalDualNetwork: Boolean = false,
    val isUpdatingAdblock: Boolean = false,
    val lastAdblockUpdateTimestamp: Long = 0L,
    val playerSkipDurationMs: Long = 10000L,
)

sealed interface SettingsUiEvent {
    data class ShowToast(val message: String) : SettingsUiEvent
    data class ShowToastRes(@param:StringRes val resId: Int, val formatArgs: List<Any> = emptyList()) : SettingsUiEvent
    data class InstallUpdateApk(val apkPath: String) : SettingsUiEvent
    data class OpenExternalUrl(val url: String) : SettingsUiEvent
}

class SettingsViewModel(
    private val preferencesRepository: UserPreferencesRepository,
    private val downloadRepository: DownloadRepository,
    private val cookieStorageRepository: CookieStorageRepository? = null,
    private val updateChecker: UpdateChecker = UpdateChecker(),
    private val application: Application? = null,
) : ViewModel() {

    private val _isCheckingUpdate = MutableStateFlow(false)
    private val _isDownloadingUpdate = MutableStateFlow(false)
    private val _updateDownloadProgress = MutableStateFlow(0)
    private val _updateInfo = MutableStateFlow<UpdateInfo?>(null)
    private val _stagingCacheBytes = MutableStateFlow(0L)
    private val _isUpdatingAdblock = MutableStateFlow(false)
    private val lastAdblockUpdateFlow: StateFlow<Long> = application?.let {
        UserPreferencesRepository.observeLastAdblockUpdateTimestamp(it)
    } ?: MutableStateFlow(0L)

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

    private val initialNetworkConfig = if (application != null) {
        UserPreferencesRepository.getNetworkConfigSync(application)
    } else NetworkConfig()

    private val cookieStatesFlow: Flow<Map<String, Boolean>> =
        cookieStorageRepository?.platformLoginStatesFlow ?: flowOf(emptyMap())

    private val updateDownloadStateFlow: Flow<Pair<Boolean, Int>> = combine(
        _isDownloadingUpdate,
        _updateDownloadProgress,
    ) { downloading, progress -> downloading to progress }

    val uiState: StateFlow<SettingsUiState> = combine(
        preferencesRepository.themeMode,
        preferencesRepository.appLanguage,
        preferencesRepository.standbyNotificationEnabled,
        preferencesRepository.downloadOnlyWifi,
        preferencesRepository.customDownloadFolderUri,
        _isCheckingUpdate,
        _updateInfo,
        _stagingCacheBytes,
        cookieStatesFlow,
        preferencesRepository.networkConfig,
        preferencesRepository.maxConcurrentDownloads,
        preferencesRepository.groupByPlatform,
        preferencesRepository.downloadThreads,
        preferencesRepository.fileNameTemplate,
        preferencesRepository.autoDetectClipboardEnabled,
        preferencesRepository.experimentalDualNetwork,
        _isUpdatingAdblock,
        lastAdblockUpdateFlow,
        preferencesRepository.playerSkipDurationMs,
        updateDownloadStateFlow,
    ) { args: Array<Any?> ->
        val customUri = args[4] as? String
        @Suppress("UNCHECKED_CAST")
        val cookieStatesMap = args[8] as? Map<String, Boolean> ?: emptyMap()
        val netCfg = args[9] as? NetworkConfig ?: NetworkConfig()
        val maxConcurrent = args[10] as? Int ?: 2
        val groupByPlat = args[11] as? Boolean ?: false
        val threads = args[12] as? Int ?: 4
        val namingTmpl = args[13] as? String ?: com.suzu.downloader.util.FileNameFormatter.DEFAULT_TEMPLATE
        val autoDetect = args[14] as? Boolean ?: true
        val dualNet = args[15] as? Boolean ?: false
        val isUpdatingAdblock = args[16] as? Boolean ?: false
        val lastAdblockUpdate = args[17] as? Long ?: 0L
        val skipMs = args[18] as? Long ?: 10000L
        @Suppress("UNCHECKED_CAST")
        val updateDlPair = args[19] as? Pair<Boolean, Int> ?: (false to 0)
        SettingsUiState(
            themeMode = args[0] as AppThemeMode,
            appLanguage = args[1] as AppLanguage,
            standbyNotificationEnabled = args[2] as Boolean,
            autoDetectClipboardEnabled = autoDetect,
            downloadOnlyWifi = args[3] as Boolean,
            customDownloadFolderUri = customUri,
            customDownloadFolderLabel = UserPreferencesRepository.getReadablePathFromTreeUri(customUri),
            isCheckingUpdate = args[5] as Boolean,
            isDownloadingUpdate = updateDlPair.first,
            updateDownloadProgress = updateDlPair.second,
            updateInfo = args[6] as? UpdateInfo,
            stagingCacheBytes = args[7] as Long,
            isInstagramLoggedIn = cookieStatesMap[CookieStorageRepository.PLATFORM_INSTAGRAM] == true,
            isYouTubeLoggedIn = cookieStatesMap[CookieStorageRepository.PLATFORM_YOUTUBE] == true,
            isRedditLoggedIn = cookieStatesMap[CookieStorageRepository.PLATFORM_REDDIT] == true,
            platformCookieStates = cookieStatesMap,
            networkConfig = netCfg,
            maxConcurrentDownloads = maxConcurrent,
            groupByPlatform = groupByPlat,
            downloadThreads = threads,
            fileNameTemplate = namingTmpl,
            experimentalDualNetwork = dualNet,
            isUpdatingAdblock = isUpdatingAdblock,
            lastAdblockUpdateTimestamp = lastAdblockUpdate,
            playerSkipDurationMs = skipMs,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = SettingsUiState(
            appLanguage = initialLanguage,
            customDownloadFolderUri = initialFolderUri,
            customDownloadFolderLabel = UserPreferencesRepository.getReadablePathFromTreeUri(initialFolderUri),
            isInstagramLoggedIn = cookieStorageRepository?.hasCookie(CookieStorageRepository.PLATFORM_INSTAGRAM) == true,
            isYouTubeLoggedIn = cookieStorageRepository?.hasCookie(CookieStorageRepository.PLATFORM_YOUTUBE) == true,
            isRedditLoggedIn = cookieStorageRepository?.hasCookie(CookieStorageRepository.PLATFORM_REDDIT) == true,
            platformCookieStates = CookieStorageRepository.SUPPORTED_PLATFORMS.associate {
                it.id to (cookieStorageRepository?.hasCookie(it.id) == true)
            },
            networkConfig = initialNetworkConfig,
            maxConcurrentDownloads = application?.let { UserPreferencesRepository.getMaxConcurrentDownloadsSync(it) } ?: 2,
            groupByPlatform = application?.let { UserPreferencesRepository.isGroupByPlatformSync(it) } ?: false,
            downloadThreads = application?.let { UserPreferencesRepository.getDownloadThreadsSync(it) } ?: 4,
            fileNameTemplate = application?.let { UserPreferencesRepository.getFileNameTemplateSync(it) } ?: com.suzu.downloader.util.FileNameFormatter.DEFAULT_TEMPLATE,
            autoDetectClipboardEnabled = application?.let { UserPreferencesRepository.isAutoDetectClipboardSync(it) } ?: true,
            experimentalDualNetwork = application?.let { UserPreferencesRepository.isExperimentalDualNetworkSync(it) } ?: false,
            isUpdatingAdblock = false,
            lastAdblockUpdateTimestamp = application?.let { UserPreferencesRepository.getLastAdblockUpdateTimestampSync(it) } ?: 0L,
            playerSkipDurationMs = application?.let { UserPreferencesRepository.getPlayerSkipDurationMsSync(it) } ?: 10000L,
        ),
    )

    private val _uiEvent = MutableSharedFlow<SettingsUiEvent>()
    val uiEvent: SharedFlow<SettingsUiEvent> = _uiEvent.asSharedFlow()

    fun setMaxConcurrentDownloads(limit: Int) {
        viewModelScope.launch {
            preferencesRepository.setMaxConcurrentDownloads(limit)
            if (application != null) {
                com.suzu.downloader.orchestrator.QueueOrchestrator.dispatchNext(application)
            }
        }
    }

    fun setDownloadThreads(threads: Int) {
        viewModelScope.launch {
            preferencesRepository.setDownloadThreads(threads)
        }
    }

    fun setFileNameTemplate(template: String) {
        viewModelScope.launch {
            preferencesRepository.setFileNameTemplate(template)
        }
    }

    fun setAutoDetectClipboardEnabled(enabled: Boolean) {
        viewModelScope.launch {
            preferencesRepository.setAutoDetectClipboardEnabled(enabled)
        }
    }

    fun setExperimentalDualNetwork(enabled: Boolean) {
        viewModelScope.launch {
            preferencesRepository.setExperimentalDualNetwork(enabled)
        }
    }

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

    fun updateAdblockFilters() {
        viewModelScope.launch {
            if (_isUpdatingAdblock.value) return@launch
            _isUpdatingAdblock.value = true
            try {
                val app = application ?: return@launch
                val result = com.suzu.downloader.adblock.BraveAdblockManager.getInstance(app).updateFilterLists(app)
                if (result.isSuccess) {
                    val count = result.getOrNull() ?: 0
                    _uiEvent.emit(SettingsUiEvent.ShowToastRes(R.string.adblock_update_success, listOf(count)))
                } else {
                    val errMsg = result.exceptionOrNull()?.message
                    if (errMsg.isNullOrBlank()) {
                        _uiEvent.emit(SettingsUiEvent.ShowToastRes(R.string.adblock_update_failed_generic))
                    } else {
                        _uiEvent.emit(SettingsUiEvent.ShowToastRes(R.string.adblock_update_failed, listOf(errMsg)))
                    }
                }
            } finally {
                _isUpdatingAdblock.value = false
            }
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
                .sortedByDescending { it.timestamp }
            val itemsToInsert = mutableListOf<com.suzu.downloader.data.local.entity.DownloadHistoryEntity>()
            for (file in existingOnDisk) {
                if (!downloadRepository.existsByFileName(file.fileName)) {
                    val restoredUrl = DownloadFormatUtils.resolveUrlFromFileName(file.fileName)
                        ?: com.suzu.downloader.data.local.PersistentHistoryIndex.lookupSourceUrl(file.fileName)
                    val fileToInsert = if (restoredUrl != null) file.copy(sourceUrl = restoredUrl) else file
                    itemsToInsert.add(fileToInsert)
                }
            }
            if (itemsToInsert.isNotEmpty()) {
                downloadRepository.insertAll(itemsToInsert)
            }
            val restoredCount = itemsToInsert.size
            UserPreferencesRepository.setInitialScanDoneSync(application, true)
            UserPreferencesRepository.setHistoryExplicitlyClearedSync(application, false)
            if (restoredCount > 0) {
                _uiEvent.emit(SettingsUiEvent.ShowToastRes(R.string.scan_restore_success, listOf(restoredCount)))
            } else {
                _uiEvent.emit(SettingsUiEvent.ShowToastRes(R.string.scan_restore_up_to_date))
            }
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
        if (!_isDownloadingUpdate.value) {
            _updateInfo.value = null
        }
    }

    fun downloadAndInstallUpdate(info: UpdateInfo) {
        val app = application
        if (app == null || (!UpdateChecker.isDirectApkUrl(info.downloadUrl) && info.apkFileName.isNullOrBlank())) {
            viewModelScope.launch {
                _uiEvent.emit(SettingsUiEvent.OpenExternalUrl(info.downloadUrl))
                _updateInfo.value = null
            }
            return
        }
        if (_isDownloadingUpdate.value) return
        viewModelScope.launch {
            _isDownloadingUpdate.value = true
            _updateDownloadProgress.value = 0
            try {
                val result = updateChecker.downloadAndVerifyApk(
                    context = app,
                    updateInfo = info,
                    onProgress = { pct -> _updateDownloadProgress.value = pct },
                )
                result.onSuccess { apkFile ->
                    _updateInfo.value = null
                    _uiEvent.emit(SettingsUiEvent.InstallUpdateApk(apkFile.absolutePath))
                }.onFailure { err ->
                    if (err is SecurityException) {
                        _uiEvent.emit(SettingsUiEvent.ShowToastRes(R.string.update_checksum_failed))
                    } else {
                        _uiEvent.emit(
                            SettingsUiEvent.ShowToastRes(
                                R.string.update_download_failed,
                                listOf(err.localizedMessage ?: ""),
                            )
                        )
                    }
                }
            } finally {
                _isDownloadingUpdate.value = false
                _updateDownloadProgress.value = 0
            }
        }
    }

    fun onCookiesReceived(platform: String, cookieHeader: String) {
        viewModelScope.launch {
            cookieStorageRepository?.saveCookie(platform, cookieHeader)
            val paramCount = cookieHeader.split(";").size
            _uiEvent.emit(
                SettingsUiEvent.ShowToastRes(
                    R.string.cookies_import_success,
                    listOf(platform, paramCount),
                )
            )
        }
    }

    fun importCookiesFromContent(content: String, platform: String = CookieStorageRepository.PLATFORM_INSTAGRAM) {
        viewModelScope.launch {
            val filterDomain = CookieStorageRepository.getNetscapeDomainFilter(platform)
            val parsed = CookieStorageRepository.parseNetscapeCookies(content, filterDomain)
            val isValidSession = CookieStorageRepository.isValidImportedSession(platform, parsed)
            if (isValidSession) {
                cookieStorageRepository?.saveCookie(platform, parsed)
                val paramCount = parsed.split(";").size
                _uiEvent.emit(
                    SettingsUiEvent.ShowToastRes(
                        R.string.cookies_import_success,
                        listOf(platform, paramCount),
                    )
                )
            } else {
                _uiEvent.emit(
                    SettingsUiEvent.ShowToastRes(
                        R.string.cookies_import_failed,
                        listOf(platform),
                    )
                )
            }
        }
    }

    fun logoutPlatform(platform: String) {
        viewModelScope.launch {
            cookieStorageRepository?.clearCookie(platform)
            _uiEvent.emit(
                SettingsUiEvent.ShowToastRes(
                    R.string.cookies_session_cleared,
                    listOf(platform),
                )
            )
        }
    }

    fun logoutInstagram() {
        logoutPlatform(CookieStorageRepository.PLATFORM_INSTAGRAM)
    }

    fun setNetworkConfig(config: NetworkConfig) {
        viewModelScope.launch {
            preferencesRepository.setNetworkConfig(config)
            _uiEvent.emit(SettingsUiEvent.ShowToastRes(R.string.network_settings_saved))
        }
    }

    fun setDohMode(mode: DohMode, customUrl: String = "") {
        val current = uiState.value.networkConfig
        setNetworkConfig(current.copy(dohMode = mode, customDohUrl = customUrl))
    }

    fun setSpeedLimit(bytesPerSec: Long) {
        val current = uiState.value.networkConfig
        setNetworkConfig(current.copy(speedLimitBytesPerSec = bytesPerSec))
    }

    fun setGroupByPlatform(enabled: Boolean) {
        viewModelScope.launch {
            preferencesRepository.setGroupByPlatform(enabled)
        }
    }

    fun backupHistory(
        uri: android.net.Uri,
        selection: com.suzu.downloader.data.backup.HistoryBackupManager.BackupSelection =
            com.suzu.downloader.data.backup.HistoryBackupManager.BackupSelection(),
    ) {
        val app = application ?: return
        viewModelScope.launch {
            val list = if (selection.includeHistory) downloadRepository.getAllHistoryList() else emptyList()
            val result = com.suzu.downloader.data.backup.HistoryBackupManager.exportUnifiedBackupToJson(
                context = app,
                destinationUri = uri,
                historyList = list,
                preferencesRepository = preferencesRepository,
                selection = selection,
            )
            result.onSuccess { summary ->
                val detail = formatUnifiedBackupSummary(app, summary)
                _uiEvent.emit(SettingsUiEvent.ShowToastRes(R.string.unified_backup_success_detail, listOf(detail)))
            }.onFailure { e ->
                _uiEvent.emit(SettingsUiEvent.ShowToastRes(R.string.backup_failed, listOf(e.message ?: "Unknown error")))
            }
        }
    }

    fun restoreHistory(
        uri: android.net.Uri,
        selection: com.suzu.downloader.data.backup.HistoryBackupManager.BackupSelection =
            com.suzu.downloader.data.backup.HistoryBackupManager.BackupSelection(),
    ) {
        val app = application ?: return
        viewModelScope.launch {
            val result = com.suzu.downloader.data.backup.HistoryBackupManager.importUnifiedBackupFromJson(
                context = app,
                sourceUri = uri,
                dao = downloadRepository.getDao(),
                preferencesRepository = preferencesRepository,
                selection = selection,
            )
            result.onSuccess { summary ->
                val detail = formatUnifiedBackupSummary(app, summary)
                _uiEvent.emit(SettingsUiEvent.ShowToastRes(R.string.unified_restore_success_detail, listOf(detail)))
            }.onFailure {
                _uiEvent.emit(SettingsUiEvent.ShowToastRes(R.string.restore_failed))
            }
        }
    }

    private fun formatUnifiedBackupSummary(
        context: android.content.Context,
        summary: com.suzu.downloader.data.backup.HistoryBackupManager.UnifiedBackupSummary,
    ): String {
        val locCtx = com.suzu.downloader.ui.util.LocaleHelper.getLocalizedContext(context)
        val parts = buildList {
            if (summary.historyCount > 0) {
                add(locCtx.getString(R.string.unified_summary_history, summary.historyCount))
            }
            if (summary.musicPlaylistsCount > 0) {
                add(locCtx.getString(R.string.unified_summary_music, summary.musicPlaylistsCount))
            }
            if (summary.bookmarksCount > 0) {
                add(locCtx.getString(R.string.unified_summary_bookmarks, summary.bookmarksCount))
            }
            if (summary.settingsIncluded) {
                add(locCtx.getString(R.string.unified_summary_settings))
            }
        }
        return if (parts.isNotEmpty()) {
            parts.joinToString(", ")
        } else {
            locCtx.getString(R.string.unified_summary_items_generic, summary.totalItems)
        }
    }

    fun setPlayerSkipDurationMs(durationMs: Long) {
        viewModelScope.launch {
            preferencesRepository.setPlayerSkipDurationMs(durationMs)
        }
    }

    fun applyOrbotPreset() {
        val current = uiState.value.networkConfig
        setNetworkConfig(
            current.copy(
                proxyType = com.suzu.downloader.data.model.AppProxyType.SOCKS5,
                proxyHost = "127.0.0.1",
                proxyPort = 9050,
                proxyAuthEnabled = false,
            )
        )
    }

    companion object {
        val Factory: ViewModelProvider.Factory = viewModelFactory {
            initializer {
                val application = (this[ViewModelProvider.AndroidViewModelFactory.APPLICATION_KEY] as SuzuApplication)
                val container = application.container
                SettingsViewModel(
                    preferencesRepository = container.userPreferencesRepository,
                    downloadRepository = container.downloadRepository,
                    cookieStorageRepository = container.cookieStorageRepository,
                    application = application,
                )
            }
        }
    }
}
