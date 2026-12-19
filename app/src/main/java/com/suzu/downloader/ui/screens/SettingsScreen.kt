package com.suzu.downloader.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.FastForward
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Backup
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.CleaningServices
import androidx.compose.material.icons.outlined.Storage
import androidx.compose.material.icons.outlined.Computer
import androidx.compose.material.icons.outlined.ContentPaste
import androidx.compose.material.icons.outlined.CreateNewFolder
import androidx.compose.material.icons.outlined.DarkMode
import androidx.compose.material.icons.outlined.DeleteForever
import androidx.compose.material.icons.outlined.Dns
import androidx.compose.material.icons.outlined.DriveFileRenameOutline
import androidx.compose.material.icons.outlined.ElectricBolt
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.outlined.FlashOn
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.GraphicEq
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Layers
import androidx.compose.material.icons.outlined.Bookmarks
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.NotificationsActive
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.RestartAlt
import androidx.compose.material.icons.outlined.Restore
import androidx.compose.material.icons.outlined.Security
import androidx.compose.material.icons.outlined.SkipNext
import androidx.compose.material.icons.outlined.Speed
import androidx.compose.material.icons.outlined.SystemUpdate
import androidx.compose.material.icons.outlined.Translate
import androidx.compose.material.icons.outlined.VpnLock
import androidx.compose.material.icons.outlined.Wifi
import com.suzu.downloader.data.model.SponsorCategory
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.suzu.downloader.BuildConfig
import com.suzu.downloader.R
import com.suzu.downloader.data.model.AppLanguage
import com.suzu.downloader.data.model.AppProxyType
import com.suzu.downloader.data.model.AppThemeMode
import com.suzu.downloader.data.model.DohMode
import com.suzu.downloader.data.model.NetworkConfig
import com.suzu.downloader.data.network.UpdateInfo
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SlowMotionVideo
import androidx.compose.material.icons.outlined.Speed
import com.suzu.downloader.data.preferences.BrowserSearchEngine
import com.suzu.downloader.data.preferences.LivePhotoDownloadMode
import com.suzu.downloader.data.preferences.RarBufferingMode
import com.suzu.downloader.data.preferences.RarStreamStrategy
import com.suzu.downloader.data.preferences.UserPreferencesRepository
import com.suzu.downloader.data.preferences.VideoResumeMode
import com.suzu.downloader.downloader.BandwidthLimiter
import com.suzu.downloader.downloader.DownloadFormatUtils
import com.suzu.downloader.sniffer.RarRelayClient
import com.suzu.downloader.ui.components.MusicVisualPerformanceModeDialog
import com.suzu.downloader.ui.components.musicVisualPerformanceModeLabel
import com.suzu.downloader.ui.theme.SuzuDownloaderTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale
import kotlin.math.roundToInt

@Composable
fun AppThemeMode.getLabel(): String = when (this) {
    AppThemeMode.SYSTEM -> stringResource(R.string.theme_system)
    AppThemeMode.LIGHT -> stringResource(R.string.theme_light)
    AppThemeMode.DARK -> stringResource(R.string.theme_dark)
}

@Composable
fun AppLanguage.getLabel(): String = when (this) {
    AppLanguage.SYSTEM -> stringResource(R.string.language_system)
    AppLanguage.ENGLISH -> stringResource(R.string.language_en)
    AppLanguage.INDONESIAN -> stringResource(R.string.language_id)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    modifier: Modifier = Modifier,
    standbyNotificationEnabled: Boolean = true,
    autoDetectClipboardEnabled: Boolean = true,
    downloadOnlyWifi: Boolean = false,
    maxConcurrentDownloads: Int = 2,
    downloadThreads: Int = 4,
    currentTheme: AppThemeMode = AppThemeMode.SYSTEM,
    currentLanguage: AppLanguage = AppLanguage.SYSTEM,
    customDownloadFolderUri: String? = null,
    customDownloadFolderLabel: String? = null,
    isCheckingUpdate: Boolean = false,
    isDownloadingUpdate: Boolean = false,
    updateDownloadProgress: Int = 0,
    updateInfo: UpdateInfo? = null,
    onNavigateBack: () -> Unit = {},
    onStandbyNotificationToggle: (Boolean) -> Unit = {},
    onAutoDetectClipboardToggle: (Boolean) -> Unit = {},
    onDownloadOnlyWifiToggle: (Boolean) -> Unit = {},
    onMaxConcurrentSelected: (Int) -> Unit = {},
    onDownloadThreadsSelected: (Int) -> Unit = {},
    onRequestSelectFolder: () -> Unit = {},
    onResetCustomFolder: () -> Unit = {},
    onThemeSelected: (AppThemeMode) -> Unit = {},
    onLanguageSelected: (AppLanguage) -> Unit = {},
    onCheckForUpdates: () -> Unit = {},
    onDismissUpdateDialog: () -> Unit = {},
    onDownloadAndInstallUpdate: (UpdateInfo) -> Unit = {},
    onOpenUpdateUrl: (String) -> Unit = {},
    stagingCacheBytes: Long = 0L,
    onClearStagingCache: () -> Unit = {},
    onScanAndRestoreDownloads: () -> Unit = {},
    onClearAllHistory: () -> Unit = {},
    isInstagramLoggedIn: Boolean = false,
    isYouTubeLoggedIn: Boolean = false,
    isRedditLoggedIn: Boolean = false,
    platformCookieStates: Map<String, Boolean> = emptyMap(),
    onPlatformLoginClick: (platform: String, loginUrl: String) -> Unit = { _, _ -> },
    onImportCookiesClick: (platform: String) -> Unit = {},
    onPlatformLogoutClick: (platform: String) -> Unit = {},
    networkConfig: NetworkConfig = NetworkConfig(),
    onUpdateNetworkConfig: (NetworkConfig) -> Unit = {},
    onSpeedLimitSelected: (Long) -> Unit = {},
    groupByPlatform: Boolean = false,
    onGroupByPlatformToggle: (Boolean) -> Unit = {},
    fileNameTemplate: String = com.suzu.downloader.util.FileNameFormatter.DEFAULT_TEMPLATE,
    onFileNameTemplateSelected: (String) -> Unit = {},
    experimentalDualNetwork: Boolean = false,
    onExperimentalDualNetworkToggle: (Boolean) -> Unit = {},
    isUpdatingAdblock: Boolean = false,
    lastAdblockUpdateTimestamp: Long = 0L,
    onUpdateAdblockFilters: () -> Unit = {},
    playerSkipDurationMs: Long = 10000L,
    onPlayerSkipDurationChange: (Long) -> Unit = {},
    onBackupHistory: (com.suzu.downloader.data.backup.HistoryBackupManager.BackupSelection) -> Unit = {},
    onRestoreHistory: (com.suzu.downloader.data.backup.HistoryBackupManager.BackupSelection) -> Unit = {},
) {
    var showThemeDialog by remember { mutableStateOf(value = false) }
    var showLanguageDialog by remember { mutableStateOf(value = false) }
    var showClearHistoryDialog by remember { mutableStateOf(value = false) }
    var showDohDialog by remember { mutableStateOf(false) }
    var showProxyDialog by remember { mutableStateOf(false) }
    var showSpeedLimitDialog by remember { mutableStateOf(false) }
    var showMaxConcurrentDialog by remember { mutableStateOf(false) }
    var showDownloadThreadsDialog by remember { mutableStateOf(false) }
    var showFileNamingDialog by remember { mutableStateOf(false) }
    var showSkipDurationDialog by remember { mutableStateOf(false) }
    var showVideoResumeModeDialog by remember { mutableStateOf(false) }
    var showLivePhotoModeDialog by remember { mutableStateOf(false) }
    var showSearchEngineDialog by remember { mutableStateOf(false) }
    var showYoutubeFallbackDialog by remember { mutableStateOf(false) }
    var showAboutSheet by remember { mutableStateOf(false) }
    var showSupportSheet by remember { mutableStateOf(false) }
    var showUnifiedBackupDialog by remember { mutableStateOf(false) }
    var showUnifiedRestoreDialog by remember { mutableStateOf(false) }
    var isSearchActive by rememberSaveable { mutableStateOf(false) }
    var searchQuery by rememberSaveable { mutableStateOf("") }
    val listState = rememberLazyListState()
    val settingsContext = LocalContext.current
    val settingsLifecycleOwner = LocalLifecycleOwner.current
    var hasAllFilesAccess by remember {
        mutableStateOf(com.suzu.downloader.util.StoragePermissionHelper.hasAllFilesAccess())
    }
    DisposableEffect(settingsLifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                hasAllFilesAccess = com.suzu.downloader.util.StoragePermissionHelper.hasAllFilesAccess()
            }
        }
        settingsLifecycleOwner.lifecycle.addObserver(observer)
        onDispose { settingsLifecycleOwner.lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(searchQuery) {
        if (searchQuery.isNotBlank() && listState.firstVisibleItemIndex > 0) {
            listState.scrollToItem(0)
        }
    }

    val isFiltering = searchQuery.isNotBlank()
    fun matchesSetting(
        sectionTitle: String,
        title: String,
        desc: String = "",
        keywords: String = "",
    ): Boolean {
        if (!isFiltering) return true
        return SettingsSearchMatcher.matches(searchQuery, sectionTitle, title, desc, keywords)
    }

    // Section 1: Appearance
    val secAppearanceTitle = stringResource(R.string.section_appearance)
    val showThemeItem = matchesSetting(
        secAppearanceTitle,
        stringResource(R.string.theme_title),
        currentTheme.getLabel(),
        SettingsSearchKeywords.THEME,
    )
    val showLanguageItem = matchesSetting(
        secAppearanceTitle,
        stringResource(R.string.language_title),
        currentLanguage.getLabel(),
        SettingsSearchKeywords.LANGUAGE,
    )
    val showAppearanceSection = showThemeItem || showLanguageItem

    // Section 2: Background Service
    val secBackgroundTitle = stringResource(R.string.section_background_service)
    val showStandbyItem = matchesSetting(
        secBackgroundTitle,
        stringResource(R.string.standby_notification),
        stringResource(R.string.standby_notification_desc),
        SettingsSearchKeywords.STANDBY_NOTIFICATION,
    )
    val showClipboardItem = matchesSetting(
        secBackgroundTitle,
        stringResource(R.string.setting_auto_detect_clipboard),
        stringResource(R.string.setting_auto_detect_clipboard_desc),
        SettingsSearchKeywords.AUTO_DETECT_CLIPBOARD,
    )
    val showBatteryItem = matchesSetting(
        secBackgroundTitle,
        stringResource(R.string.battery_optimization_setting_title),
        "",
        SettingsSearchKeywords.BATTERY_OPTIMIZATION,
    )
    val showBackgroundSection = showStandbyItem || showClipboardItem || showBatteryItem

    // Section 3: Network & Data
    val secNetworkTitle = stringResource(R.string.section_network)
    val showWifiOnlyItem = matchesSetting(
        secNetworkTitle,
        stringResource(R.string.download_wifi_only),
        stringResource(R.string.download_wifi_only_desc),
        SettingsSearchKeywords.WIFI_ONLY,
    )
    val showMaxConcurrentItem = matchesSetting(
        secNetworkTitle,
        stringResource(R.string.max_concurrent_title),
        "",
        SettingsSearchKeywords.MAX_CONCURRENT,
    )
    val showDownloadThreadsItem = matchesSetting(
        secNetworkTitle,
        stringResource(R.string.download_threads_title),
        "",
        SettingsSearchKeywords.DOWNLOAD_THREADS,
    )
    val showDohItem = matchesSetting(
        secNetworkTitle,
        stringResource(R.string.doh_title),
        networkConfig.dohMode.displayName,
        SettingsSearchKeywords.DOH,
    )
    val showSearchEngineItem = matchesSetting(
        secNetworkTitle,
        stringResource(R.string.browser_search_engine_title),
        stringResource(R.string.browser_search_engine_desc),
        SettingsSearchKeywords.SEARCH_ENGINE,
    )
    val showProxyItem = matchesSetting(
        secNetworkTitle,
        stringResource(R.string.proxy_title),
        networkConfig.proxyType.displayName,
        SettingsSearchKeywords.PROXY,
    )
    val showSpeedLimitItem = matchesSetting(
        secNetworkTitle,
        stringResource(R.string.speed_limiter_title),
        "",
        SettingsSearchKeywords.SPEED_LIMIT,
    )
    val showYoutubeFallbackItem = matchesSetting(
        secNetworkTitle,
        stringResource(R.string.youtube_fallback_title),
        stringResource(R.string.youtube_fallback_desc),
        SettingsSearchKeywords.YOUTUBE_FALLBACK,
    )
    val showDualNetworkItem = matchesSetting(
        secNetworkTitle,
        stringResource(R.string.dual_network_title),
        stringResource(R.string.dual_network_desc),
        SettingsSearchKeywords.DUAL_NETWORK,
    )
    val showAdblockItem = matchesSetting(
        secNetworkTitle,
        stringResource(R.string.adblock_filter_title),
        "",
        SettingsSearchKeywords.ADBLOCK_FILTERS,
    )
    val showNetworkSection = showWifiOnlyItem || showMaxConcurrentItem || showDownloadThreadsItem ||
        showDohItem || showSearchEngineItem || showProxyItem || showSpeedLimitItem ||
        showYoutubeFallbackItem || showDualNetworkItem || showAdblockItem

    // Section 4: Storage
    val secStorageTitle = stringResource(R.string.section_storage)
    val showCustomStorageItem = matchesSetting(
        secStorageTitle,
        stringResource(R.string.custom_storage_title),
        customDownloadFolderLabel.orEmpty(),
        SettingsSearchKeywords.CUSTOM_STORAGE,
    )
    val showAllFilesAccessItem = com.suzu.downloader.util.StoragePermissionHelper.needsAllFilesAccessPrompt() &&
        matchesSetting(
            secStorageTitle,
            stringResource(R.string.all_files_access_title),
            "",
            SettingsSearchKeywords.ALL_FILES_ACCESS,
        )
    val showGroupByPlatformItem = matchesSetting(
        secStorageTitle,
        stringResource(R.string.group_by_platform_title),
        stringResource(R.string.group_by_platform_desc),
        SettingsSearchKeywords.GROUP_BY_PLATFORM,
    )
    val showFileNamingItem = matchesSetting(
        secStorageTitle,
        stringResource(R.string.file_naming_title),
        stringResource(R.string.file_naming_desc),
        SettingsSearchKeywords.FILE_NAMING,
    )
    val showLivePhotoModeItem = matchesSetting(
        secStorageTitle,
        stringResource(R.string.live_photo_mode_title),
        stringResource(R.string.live_photo_mode_desc),
        SettingsSearchKeywords.LIVE_PHOTO_MODE,
    )
    val showStorageLocationItem = matchesSetting(
        secStorageTitle,
        stringResource(R.string.storage_location),
        stringResource(R.string.storage_location_desc),
        SettingsSearchKeywords.STORAGE_LOCATION,
    )
    val showStorageSection = showCustomStorageItem || showAllFilesAccessItem || showGroupByPlatformItem ||
        showFileNamingItem || showLivePhotoModeItem || showStorageLocationItem

    // Section 5: Media Player
    val secMediaPlayerTitle = stringResource(R.string.section_media_player)
    val showPlayerSkipItem = matchesSetting(
        secMediaPlayerTitle,
        stringResource(R.string.player_skip_duration_title),
        "",
        SettingsSearchKeywords.PLAYER_SKIP_DURATION,
    )
    val showStreamDataSaverItem = matchesSetting(
        secMediaPlayerTitle,
        stringResource(R.string.stream_data_saver_title),
        stringResource(R.string.stream_data_saver_desc),
        SettingsSearchKeywords.STREAM_DATA_SAVER,
    )
    val showRarBufferingItem = matchesSetting(
        secMediaPlayerTitle,
        stringResource(R.string.rar_buffering_mode_title),
        "",
        SettingsSearchKeywords.RAR_BUFFERING_MODE,
    )
    val showRarInstantStartItem = matchesSetting(
        secMediaPlayerTitle,
        stringResource(R.string.rar_instant_start_title),
        stringResource(R.string.rar_instant_start_desc),
        SettingsSearchKeywords.RAR_INSTANT_START,
    )
    val showRarStreamStrategyItem = matchesSetting(
        secMediaPlayerTitle,
        stringResource(R.string.rar_stream_strategy_title),
        "",
        SettingsSearchKeywords.RAR_STREAM_STRATEGY,
    )
    val showMusicDynamicIslandItem = matchesSetting(
        secMediaPlayerTitle,
        stringResource(R.string.music_dynamic_island_toggle),
        stringResource(R.string.music_dynamic_island_toggle_desc),
        SettingsSearchKeywords.MUSIC_DYNAMIC_ISLAND,
    )
    val showMusicVisualPerfItem = matchesSetting(
        secMediaPlayerTitle,
        stringResource(R.string.music_visual_perf_title),
        "",
        SettingsSearchKeywords.MUSIC_VISUAL_PERF,
    )
    val showMusicSpectrumSyncItem = matchesSetting(
        secMediaPlayerTitle,
        stringResource(R.string.music_spectrum_sync_title),
        stringResource(R.string.music_spectrum_sync_desc),
        SettingsSearchKeywords.MUSIC_SPECTRUM_SYNC,
    )
    val showVideoResumeItem = matchesSetting(
        secMediaPlayerTitle,
        stringResource(R.string.player_resume_mode_title),
        "",
        SettingsSearchKeywords.VIDEO_RESUME_MODE,
    )
    val showChapterMarkersItem = matchesSetting(
        secMediaPlayerTitle,
        stringResource(R.string.chapter_markers_title),
        stringResource(R.string.chapter_markers_desc),
        SettingsSearchKeywords.CHAPTER_MARKERS,
    )
    val showSponsorBlockItem = matchesSetting(
        secMediaPlayerTitle,
        stringResource(R.string.sponsorblock_settings_title),
        stringResource(R.string.sponsorblock_settings_desc),
        SettingsSearchKeywords.SPONSORBLOCK,
    )
    val showMediaPlayerSection = showPlayerSkipItem || showStreamDataSaverItem || showRarBufferingItem ||
        showRarInstantStartItem || showRarStreamStrategyItem || showMusicDynamicIslandItem ||
        showMusicVisualPerfItem || showMusicSpectrumSyncItem || showVideoResumeItem ||
        showChapterMarkersItem || showSponsorBlockItem

    // Section 6: Accounts & Cookies
    val secAccountsTitle = stringResource(R.string.section_accounts)
    val allAccountRows = listOf(
        AccountCookieUiSpec(
            platformId = com.suzu.downloader.data.repository.CookieStorageRepository.PLATFORM_INSTAGRAM,
            titleRes = R.string.account_instagram,
            connectedRes = R.string.account_instagram_connected,
            disconnectedRes = R.string.account_instagram_not_connected,
            fallbackConnected = isInstagramLoggedIn,
        ),
        AccountCookieUiSpec(
            platformId = com.suzu.downloader.data.repository.CookieStorageRepository.PLATFORM_YOUTUBE,
            titleRes = R.string.account_youtube,
            connectedRes = R.string.account_youtube_connected,
            disconnectedRes = R.string.account_youtube_not_connected,
            fallbackConnected = isYouTubeLoggedIn,
        ),
        AccountCookieUiSpec(
            platformId = com.suzu.downloader.data.repository.CookieStorageRepository.PLATFORM_REDDIT,
            titleRes = R.string.account_reddit,
            connectedRes = R.string.account_reddit_connected,
            disconnectedRes = R.string.account_reddit_not_connected,
            fallbackConnected = isRedditLoggedIn,
        ),
        AccountCookieUiSpec(
            platformId = com.suzu.downloader.data.repository.CookieStorageRepository.PLATFORM_X,
            titleRes = R.string.account_x,
            connectedRes = R.string.account_x_connected,
            disconnectedRes = R.string.account_x_not_connected,
        ),
        AccountCookieUiSpec(
            platformId = com.suzu.downloader.data.repository.CookieStorageRepository.PLATFORM_FACEBOOK,
            titleRes = R.string.account_facebook,
            connectedRes = R.string.account_facebook_connected,
            disconnectedRes = R.string.account_facebook_not_connected,
        ),
        AccountCookieUiSpec(
            platformId = com.suzu.downloader.data.repository.CookieStorageRepository.PLATFORM_TIKTOK,
            titleRes = R.string.account_tiktok,
            connectedRes = R.string.account_tiktok_connected,
            disconnectedRes = R.string.account_tiktok_not_connected,
        ),
        AccountCookieUiSpec(
            platformId = com.suzu.downloader.data.repository.CookieStorageRepository.PLATFORM_THREADS,
            titleRes = R.string.account_threads,
            connectedRes = R.string.account_threads_connected,
            disconnectedRes = R.string.account_threads_not_connected,
        ),
    )
    val visibleAccountRows = allAccountRows.filter { spec ->
        matchesSetting(
            secAccountsTitle,
            stringResource(spec.titleRes),
            "",
            SettingsSearchKeywords.accountKeywords(spec.platformId),
        )
    }
    val showAccountsSection = visibleAccountRows.isNotEmpty()

    // Section 7: Data Management
    val secDataTitle = stringResource(R.string.section_data)
    val showClearCacheItem = matchesSetting(
        secDataTitle,
        stringResource(R.string.clear_cache),
        "",
        SettingsSearchKeywords.CLEAR_CACHE,
    )
    val showRestoreDownloadsItem = matchesSetting(
        secDataTitle,
        stringResource(R.string.restore_downloads),
        stringResource(R.string.restore_downloads_desc),
        SettingsSearchKeywords.RESTORE_DOWNLOADS,
    )
    val showBackupHistoryItem = matchesSetting(
        secDataTitle,
        stringResource(R.string.backup_history_title),
        stringResource(R.string.backup_history_desc),
        SettingsSearchKeywords.BACKUP_HISTORY,
    )
    val showRestoreHistoryItem = matchesSetting(
        secDataTitle,
        stringResource(R.string.restore_history_title),
        stringResource(R.string.restore_history_desc),
        SettingsSearchKeywords.RESTORE_HISTORY,
    )
    val showClearHistoryItem = matchesSetting(
        secDataTitle,
        stringResource(R.string.clear_history),
        stringResource(R.string.clear_history_desc),
        SettingsSearchKeywords.CLEAR_HISTORY,
    )
    val showDataSection = showClearCacheItem || showRestoreDownloadsItem || showBackupHistoryItem ||
        showRestoreHistoryItem || showClearHistoryItem

    // Section 8: About & Updates
    val secAboutTitle = stringResource(R.string.section_about)
    val showAppVersionItem = matchesSetting(
        secAboutTitle,
        stringResource(R.string.app_version),
        stringResource(R.string.check_updates),
        SettingsSearchKeywords.APP_VERSION,
    )
    val showAboutAppItem = matchesSetting(
        secAboutTitle,
        stringResource(R.string.about_app_item),
        stringResource(R.string.about_app_item_desc),
        SettingsSearchKeywords.ABOUT_APP,
    )
    val showSupportDevItem = matchesSetting(
        secAboutTitle,
        stringResource(R.string.support_dev_item),
        stringResource(R.string.support_dev_item_desc),
        SettingsSearchKeywords.SUPPORT_DEV,
    )
    val showAboutSection = showAppVersionItem || showAboutAppItem || showSupportDevItem

    val matchedSettingsCount = listOf(
        showThemeItem, showLanguageItem,
        showStandbyItem, showClipboardItem, showBatteryItem,
        showWifiOnlyItem, showMaxConcurrentItem, showDownloadThreadsItem,
        showDohItem, showSearchEngineItem, showProxyItem, showSpeedLimitItem,
        showYoutubeFallbackItem, showDualNetworkItem, showAdblockItem,
        showCustomStorageItem, showAllFilesAccessItem, showGroupByPlatformItem,
        showFileNamingItem, showLivePhotoModeItem, showStorageLocationItem,
        showPlayerSkipItem, showStreamDataSaverItem, showRarBufferingItem,
        showRarInstantStartItem, showRarStreamStrategyItem, showMusicDynamicIslandItem,
        showMusicVisualPerfItem, showMusicSpectrumSyncItem, showVideoResumeItem,
        showChapterMarkersItem, showSponsorBlockItem,
        showClearCacheItem, showRestoreDownloadsItem, showBackupHistoryItem,
        showRestoreHistoryItem, showClearHistoryItem,
        showAppVersionItem, showAboutAppItem, showSupportDevItem,
    ).count { it } + visibleAccountRows.size

    Scaffold(
        modifier = modifier,
        topBar = {
            Column {
                SettingsTopBar(
                    isSearchActive = isSearchActive,
                    searchQuery = searchQuery,
                    onSearchActiveChange = { isSearchActive = it },
                    onSearchQueryChange = { searchQuery = it },
                    onNavigateBack = onNavigateBack,
                )
                SettingsQuickSearchChips(
                    visible = isSearchActive && searchQuery.isBlank(),
                    onSuggestionClick = { suggestion -> searchQuery = suggestion },
                )
            }
        },
    ) { innerPadding ->
        LazyColumn(
            state = listState,
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
        ) {
            if (isFiltering && matchedSettingsCount == 0) {
                item(key = "settings_search_empty") {
                    SettingsSearchEmptyState(
                        query = searchQuery,
                        onResetSearch = { searchQuery = "" },
                    )
                }
            }
            if (isFiltering && matchedSettingsCount > 0) {
                item(key = "settings_search_count") {
                    Text(
                        text = stringResource(R.string.settings_search_results_count, matchedSettingsCount),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
                    )
                }
            }
            // Section 1: Appearance (Theme & Language)
            if (showAppearanceSection) {
                item(key = "header_appearance") {
                    SectionHeader(title = secAppearanceTitle)
                }
                if (showThemeItem) {
                    item(key = "setting_theme") {
                        ListItem(
                            headlineContent = {
                                Text(stringResource(R.string.theme_title))
                            },
                            supportingContent = {
                                Text(currentTheme.getLabel())
                            },
                            leadingContent = {
                                Icon(
                                    imageVector = Icons.Outlined.DarkMode,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                )
                            },
                            modifier = Modifier.clickable {
                                showThemeDialog = true
                            },
                        )
                    }
                }
                if (showLanguageItem) {
                    item(key = "setting_language") {
                        ListItem(
                            headlineContent = {
                                Text(stringResource(R.string.language_title))
                            },
                            supportingContent = {
                                Text(currentLanguage.getLabel())
                            },
                            leadingContent = {
                                Icon(
                                    imageVector = Icons.Outlined.Translate,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                )
                            },
                            modifier = Modifier.clickable {
                                showLanguageDialog = true
                            },
                        )
                    }
                }
                if (!isFiltering || showBackgroundSection || showNetworkSection || showStorageSection ||
                    showMediaPlayerSection || showAccountsSection || showDataSection || showAboutSection
                ) {
                    item(key = "divider_appearance") {
                        HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
                    }
                }
            }

            // Section 2: Background Service (Section 7.2)
            if (showBackgroundSection) {
                item(key = "header_background") {
                    SectionHeader(title = secBackgroundTitle)
                }
                if (showStandbyItem) {
                    item(key = "setting_standby") {
                        ListItem(
                            headlineContent = {
                                Text(stringResource(R.string.standby_notification))
                            },
                            supportingContent = {
                                Text(stringResource(R.string.standby_notification_desc))
                            },
                            leadingContent = {
                                Icon(
                                    imageVector = Icons.Outlined.NotificationsActive,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                )
                            },
                            trailingContent = {
                                Switch(
                                    checked = standbyNotificationEnabled,
                                    onCheckedChange = onStandbyNotificationToggle,
                                )
                            },
                            modifier = Modifier.clickable {
                                onStandbyNotificationToggle(!standbyNotificationEnabled)
                            },
                        )
                    }
                }
                if (showClipboardItem) {
                    item(key = "setting_clipboard") {
                        ListItem(
                            headlineContent = {
                                Text(stringResource(R.string.setting_auto_detect_clipboard))
                            },
                            supportingContent = {
                                Text(stringResource(R.string.setting_auto_detect_clipboard_desc))
                            },
                            leadingContent = {
                                Icon(
                                    imageVector = Icons.Outlined.ContentPaste,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                )
                            },
                            trailingContent = {
                                Switch(
                                    checked = autoDetectClipboardEnabled,
                                    onCheckedChange = onAutoDetectClipboardToggle,
                                )
                            },
                            modifier = Modifier.clickable {
                                onAutoDetectClipboardToggle(!autoDetectClipboardEnabled)
                            },
                        )
                    }
                }
                if (showBatteryItem) {
                    item(key = "setting_battery") {
                val context = LocalContext.current
                val lifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current
                var isBatteryOptimized by remember {
                    mutableStateOf(
                        com.suzu.downloader.util.BatteryOptimizationHelper.isBatteryOptimized(context)
                    )
                }

                androidx.compose.runtime.DisposableEffect(lifecycleOwner) {
                    val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
                        if (event == androidx.lifecycle.Lifecycle.Event.ON_RESUME) {
                            isBatteryOptimized =
                                com.suzu.downloader.util.BatteryOptimizationHelper.isBatteryOptimized(context)
                        }
                    }
                    lifecycleOwner.lifecycle.addObserver(observer)
                    onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
                }

                ListItem(
                    headlineContent = {
                        Text(stringResource(R.string.battery_optimization_setting_title))
                    },
                    supportingContent = {
                        Column {
                            Text(
                                text = stringResource(
                                    if (isBatteryOptimized) {
                                        R.string.battery_optimization_setting_restricted
                                    } else {
                                        R.string.battery_optimization_setting_unrestricted
                                    }
                                ),
                                color = if (isBatteryOptimized) {
                                    MaterialTheme.colorScheme.error
                                } else {
                                    MaterialTheme.colorScheme.primary
                                },
                            )
                            if (com.suzu.downloader.util.BatteryOptimizationHelper.hasOemBatterySettings(context)) {
                                Spacer(modifier = Modifier.height(6.dp))
                                OutlinedButton(
                                    onClick = {
                                        com.suzu.downloader.util.BatteryOptimizationHelper
                                            .openOemBatterySettings(context)
                                    },
                                ) {
                                    Text(stringResource(R.string.battery_optimization_oem_btn))
                                }
                            }
                        }
                    },
                    leadingContent = {
                        Icon(
                            imageVector = Icons.Outlined.ElectricBolt,
                            contentDescription = null,
                            tint = if (isBatteryOptimized) {
                                MaterialTheme.colorScheme.error
                            } else {
                                MaterialTheme.colorScheme.primary
                            },
                        )
                    },
                    trailingContent = {
                        if (isBatteryOptimized) {
                            FilledTonalButton(
                                onClick = {
                                    com.suzu.downloader.util.BatteryOptimizationHelper
                                        .requestIgnoreBatteryOptimization(context)
                                },
                            ) {
                                Text(stringResource(R.string.schedule_battery_action_allow))
                            }
                        }
                    },
                    modifier = Modifier.clickable {
                        com.suzu.downloader.util.BatteryOptimizationHelper
                            .requestIgnoreBatteryOptimization(context)
                    },
                )
                    }
                }
                if (!isFiltering || showNetworkSection || showStorageSection ||
                    showMediaPlayerSection || showAccountsSection || showDataSection || showAboutSection
                ) {
                    item(key = "divider_background") {
                        HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
                    }
                }
            }

            // Section: Network & Data
            if (showNetworkSection) {
                item(key = "header_network") {
                    SectionHeader(title = secNetworkTitle)
                }
                if (showWifiOnlyItem) {
                    item(key = "setting_wifi_only") {
                ListItem(
                    headlineContent = {
                        Text(stringResource(R.string.download_wifi_only))
                    },
                    supportingContent = {
                        Text(stringResource(R.string.download_wifi_only_desc))
                    },
                    leadingContent = {
                        Icon(
                            imageVector = Icons.Outlined.Wifi,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                        )
                    },
                    trailingContent = {
                        Switch(
                            checked = downloadOnlyWifi,
                            onCheckedChange = onDownloadOnlyWifiToggle,
                        )
                    },
                    modifier = Modifier.clickable {
                        onDownloadOnlyWifiToggle(!downloadOnlyWifi)
                    },
                )
                    }
                }
                if (showMaxConcurrentItem) {
                    item(key = "setting_max_concurrent") {
                ListItem(
                    headlineContent = {
                        Text(stringResource(R.string.max_concurrent_title))
                    },
                    supportingContent = {
                        Text(stringResource(R.string.max_concurrent_desc, maxConcurrentDownloads))
                    },
                    leadingContent = {
                        Icon(
                            imageVector = Icons.Outlined.Layers,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                        )
                    },
                    modifier = Modifier.clickable {
                        showMaxConcurrentDialog = true
                    },
                )
                    }
                }
                if (showDownloadThreadsItem) {
                    item(key = "setting_download_threads") {
                ListItem(
                    headlineContent = {
                        Text(stringResource(R.string.download_threads_title))
                    },
                    supportingContent = {
                        Text(stringResource(R.string.download_threads_desc, downloadThreads))
                    },
                    leadingContent = {
                        Icon(
                            imageVector = Icons.Outlined.Speed,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                        )
                    },
                    modifier = Modifier.clickable {
                        showDownloadThreadsDialog = true
                    },
                )
                    }
                }
                if (showDohItem) {
                    item(key = "setting_doh") {
                val dohCustomLabel = stringResource(R.string.doh_custom_label)
                val dohLabel = when (networkConfig.dohMode) {
                    DohMode.CUSTOM -> networkConfig.customDohUrl.ifBlank { dohCustomLabel }
                    else -> networkConfig.dohMode.displayName
                }
                ListItem(
                    headlineContent = {
                        Text(stringResource(R.string.doh_title))
                    },
                    supportingContent = {
                        Text(dohLabel)
                    },
                    leadingContent = {
                        Icon(
                            imageVector = Icons.Outlined.Dns,
                            contentDescription = null,
                            tint = if (networkConfig.dohMode != DohMode.SYSTEM) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    },
                    modifier = Modifier.clickable {
                        showDohDialog = true
                    },
                )
                    }
                }
                if (showSearchEngineItem) {
                    item(key = "setting_search_engine") {
                val context = LocalContext.current
                val searchEngine by remember {
                    UserPreferencesRepository.observeBrowserSearchEngine(context)
                }.collectAsState()
                ListItem(
                    headlineContent = {
                        Text(stringResource(R.string.browser_search_engine_title))
                    },
                    supportingContent = {
                        Column(modifier = Modifier.padding(top = 2.dp)) {
                            Text(
                                text = searchEngine.displayName,
                                color = MaterialTheme.colorScheme.primary,
                                fontWeight = FontWeight.Medium,
                            )
                            Spacer(modifier = Modifier.height(2.dp))
                            Text(
                                text = stringResource(R.string.browser_search_engine_desc),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f),
                            )
                        }
                    },
                    leadingContent = {
                        Icon(
                            imageVector = Icons.Default.Search,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                        )
                    },
                    modifier = Modifier.clickable {
                        showSearchEngineDialog = true
                    },
                )
                    }
                }
                if (showProxyItem) {
                    item(key = "setting_proxy") {
                val proxyLabel = when (networkConfig.proxyType) {
                    AppProxyType.NONE -> networkConfig.proxyType.displayName
                    else -> "${networkConfig.proxyType.displayName} (${networkConfig.proxyHost}:${networkConfig.proxyPort})"
                }
                ListItem(
                    headlineContent = {
                        Text(stringResource(R.string.proxy_title))
                    },
                    supportingContent = {
                        Text(proxyLabel)
                    },
                    leadingContent = {
                        Icon(
                            imageVector = Icons.Outlined.VpnLock,
                            contentDescription = null,
                            tint = if (networkConfig.proxyType != AppProxyType.NONE) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    },
                    modifier = Modifier.clickable {
                        showProxyDialog = true
                    },
                )
                    }
                }
                if (showSpeedLimitItem) {
                    item(key = "setting_speed_limit") {
                val speedLabel = if (networkConfig.speedLimitBytesPerSec <= 0L) {
                    stringResource(R.string.speed_unlimited)
                } else {
                    "${DownloadFormatUtils.formatBytes(networkConfig.speedLimitBytesPerSec)}/s"
                }
                ListItem(
                    headlineContent = {
                        Text(stringResource(R.string.speed_limiter_title))
                    },
                    supportingContent = {
                        Text(speedLabel)
                    },
                    leadingContent = {
                        Icon(
                            imageVector = Icons.Outlined.Speed,
                            contentDescription = null,
                            tint = if (networkConfig.speedLimitBytesPerSec > 0L) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    },
                    modifier = Modifier.clickable {
                        showSpeedLimitDialog = true
                    },
                )
                    }
                }
                if (showYoutubeFallbackItem) {
                    item(key = "setting_youtube_fallback") {
                val customTargets = listOfNotNull(
                    networkConfig.customCobaltUrl.takeIf { it.isNotBlank() }?.let { "Cobalt" },
                    networkConfig.customInvidiousUrl.takeIf { it.isNotBlank() }?.let { "Invidious" },
                )
                val fallbackSummary = if (customTargets.isNotEmpty()) {
                    stringResource(R.string.youtube_fallback_configured, customTargets.joinToString(", "))
                } else {
                    stringResource(R.string.youtube_fallback_default)
                }
                ListItem(
                    headlineContent = {
                        Text(stringResource(R.string.youtube_fallback_title))
                    },
                    supportingContent = {
                        Column(modifier = Modifier.padding(top = 2.dp)) {
                            Text(fallbackSummary)
                            Spacer(modifier = Modifier.height(2.dp))
                            Text(
                                text = stringResource(R.string.youtube_fallback_desc),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f),
                            )
                        }
                    },
                    leadingContent = {
                        Icon(
                            imageVector = Icons.Outlined.Dns,
                            contentDescription = null,
                            tint = if (customTargets.isNotEmpty()) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    },
                    modifier = Modifier.clickable {
                        showYoutubeFallbackDialog = true
                    },
                )
                    }
                }
                if (showDualNetworkItem) {
                    item(key = "setting_dual_network") {
                val dualNetworkDisabled = downloadOnlyWifi
                ListItem(
                    headlineContent = {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(stringResource(R.string.dual_network_title))
                            Spacer(modifier = Modifier.width(6.dp))
                            Surface(
                                color = MaterialTheme.colorScheme.primaryContainer,
                                shape = MaterialTheme.shapes.extraSmall,
                            ) {
                                Text(
                                    text = stringResource(R.string.badge_experimental),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                                    modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp)
                                )
                            }
                        }
                    },
                    supportingContent = {
                        Text(
                            text = stringResource(
                                if (dualNetworkDisabled) {
                                    R.string.dual_network_disabled_wifi_only
                                } else {
                                    R.string.dual_network_desc
                                }
                            ),
                            style = MaterialTheme.typography.bodySmall,
                        )
                    },
                    leadingContent = {
                        Icon(
                            imageVector = Icons.Outlined.ElectricBolt,
                            contentDescription = null,
                            tint = if (experimentalDualNetwork && !dualNetworkDisabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    },
                    trailingContent = {
                        Switch(
                            checked = experimentalDualNetwork && !dualNetworkDisabled,
                            onCheckedChange = onExperimentalDualNetworkToggle,
                            enabled = !dualNetworkDisabled,
                        )
                    },
                    modifier = Modifier.clickable(enabled = !dualNetworkDisabled) {
                        onExperimentalDualNetworkToggle(!experimentalDualNetwork)
                    },
                )
                    }
                }
                if (showAdblockItem) {
                    item(key = "setting_adblock") {
                val lastUpdatedText = if (lastAdblockUpdateTimestamp > 0L) {
                    val formattedDate = java.text.SimpleDateFormat("dd/MM/yyyy HH:mm", java.util.Locale.getDefault())
                        .format(java.util.Date(lastAdblockUpdateTimestamp))
                    stringResource(R.string.adblock_filter_last_updated, formattedDate)
                } else {
                    stringResource(R.string.adblock_filter_never_updated)
                }

                ListItem(
                    headlineContent = {
                        Text(stringResource(R.string.adblock_filter_title))
                    },
                    supportingContent = {
                        Text(stringResource(R.string.adblock_filter_desc, lastUpdatedText))
                    },
                    leadingContent = {
                        Icon(
                            imageVector = Icons.Outlined.Security,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                        )
                    },
                    trailingContent = {
                        if (isUpdatingAdblock) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(24.dp),
                                strokeWidth = 2.dp,
                            )
                        } else {
                            FilledTonalButton(
                                onClick = onUpdateAdblockFilters,
                            ) {
                                Text(stringResource(R.string.adblock_filter_update_btn))
                            }
                        }
                    },
                    modifier = Modifier.clickable(enabled = !isUpdatingAdblock) {
                        onUpdateAdblockFilters()
                    },
                )
                    }
                }
                if (!isFiltering || showStorageSection || showMediaPlayerSection ||
                    showAccountsSection || showDataSection || showAboutSection
                ) {
                    item(key = "divider_network") {
                        HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
                    }
                }
            }

            // Section 2: Storage Preferences (Section 7.2)
            if (showStorageSection) {
                item(key = "header_storage") {
                    SectionHeader(title = secStorageTitle)
                }
                if (showCustomStorageItem) {
                    item(key = "setting_custom_storage") {
                val hasCustomFolder = !customDownloadFolderLabel.isNullOrBlank()
                ListItem(
                    headlineContent = {
                        Text(stringResource(R.string.custom_storage_title))
                    },
                    supportingContent = {
                        Column(modifier = Modifier.padding(top = 4.dp)) {
                            Text(
                                text = if (hasCustomFolder) {
                                    stringResource(R.string.custom_storage_custom_prefix) + " " + customDownloadFolderLabel
                                } else {
                                    stringResource(R.string.custom_storage_default)
                                },
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = if (hasCustomFolder) FontWeight.SemiBold else FontWeight.Normal,
                                color = if (hasCustomFolder) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = stringResource(R.string.scoped_storage_note),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f),
                            )
                        }
                    },
                    leadingContent = {
                        Icon(
                            imageVector = Icons.Outlined.Folder,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                        )
                    },
                    trailingContent = {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            if (hasCustomFolder) {
                                IconButton(onClick = onResetCustomFolder) {
                                    Icon(
                                        imageVector = Icons.Outlined.RestartAlt,
                                        contentDescription = stringResource(R.string.action_reset_folder),
                                        tint = MaterialTheme.colorScheme.error,
                                    )
                                }
                            }
                            IconButton(onClick = onRequestSelectFolder) {
                                Icon(
                                    imageVector = Icons.Outlined.FolderOpen,
                                    contentDescription = stringResource(R.string.action_select_folder),
                                    tint = MaterialTheme.colorScheme.primary,
                                )
                            }
                        }
                    },
                    modifier = Modifier.clickable {
                        onRequestSelectFolder()
                    },
                )
                    }
                }
                if (showAllFilesAccessItem) {
                    item(key = "setting_all_files_access") {
                    ListItem(
                        headlineContent = {
                            Text(stringResource(R.string.all_files_access_title))
                        },
                        supportingContent = {
                            Text(
                                text = stringResource(
                                    if (hasAllFilesAccess) R.string.all_files_access_granted
                                    else R.string.all_files_access_missing
                                ),
                                color = if (hasAllFilesAccess) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                            )
                        },
                        leadingContent = {
                            Icon(
                                imageVector = if (hasAllFilesAccess) Icons.Outlined.CheckCircle else Icons.Outlined.Storage,
                                contentDescription = null,
                                tint = if (hasAllFilesAccess) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.tertiary,
                            )
                        },
                        trailingContent = {
                            if (!hasAllFilesAccess) {
                                FilledTonalButton(
                                    onClick = {
                                        com.suzu.downloader.util.StoragePermissionHelper.openAllFilesAccessSettings(settingsContext)
                                    },
                                ) {
                                    Text(stringResource(R.string.music_auto_restore_grant_access))
                                }
                            }
                        },
                        modifier = Modifier.clickable {
                            com.suzu.downloader.util.StoragePermissionHelper.openAllFilesAccessSettings(settingsContext)
                        },
                    )
                    }
                }
                if (showGroupByPlatformItem) {
                    item(key = "setting_group_by_platform") {
                ListItem(
                    headlineContent = {
                        Text(stringResource(R.string.group_by_platform_title))
                    },
                    supportingContent = {
                        Text(stringResource(R.string.group_by_platform_desc))
                    },
                    leadingContent = {
                        Icon(
                            imageVector = Icons.Outlined.CreateNewFolder,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                        )
                    },
                    trailingContent = {
                        Switch(
                            checked = groupByPlatform,
                            onCheckedChange = onGroupByPlatformToggle,
                        )
                    },
                    modifier = Modifier.clickable {
                        onGroupByPlatformToggle(!groupByPlatform)
                    },
                )
                    }
                }
                if (showFileNamingItem) {
                    item(key = "setting_file_naming") {
                ListItem(
                    headlineContent = {
                        Text(stringResource(R.string.file_naming_title))
                    },
                    supportingContent = {
                        Column(modifier = Modifier.padding(top = 4.dp)) {
                            Text(
                                text = fileNameTemplate,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.primary,
                                fontWeight = FontWeight.Medium,
                            )
                            Spacer(modifier = Modifier.height(2.dp))
                            Text(
                                text = stringResource(R.string.file_naming_desc),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f),
                            )
                        }
                    },
                    leadingContent = {
                        Icon(
                            imageVector = Icons.Outlined.DriveFileRenameOutline,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                        )
                    },
                    modifier = Modifier.clickable {
                        showFileNamingDialog = true
                    },
                )
                    }
                }
                if (showLivePhotoModeItem) {
                    item(key = "setting_live_photo_mode") {
                val context = LocalContext.current
                val livePhotoMode by remember {
                    UserPreferencesRepository.observeLivePhotoDownloadMode(context)
                }.collectAsState()
                val livePhotoModeLabel = when (livePhotoMode) {
                    LivePhotoDownloadMode.MOTION_PHOTO -> stringResource(R.string.live_photo_mode_motion)
                    LivePhotoDownloadMode.VIDEO_ONLY -> stringResource(R.string.live_photo_mode_video)
                    LivePhotoDownloadMode.VIDEO_WITH_MUSIC -> stringResource(R.string.live_photo_mode_video_music)
                }
                ListItem(
                    headlineContent = {
                        Text(stringResource(R.string.live_photo_mode_title))
                    },
                    supportingContent = {
                        Column(modifier = Modifier.padding(top = 2.dp)) {
                            Text(
                                text = livePhotoModeLabel,
                                color = MaterialTheme.colorScheme.primary,
                                fontWeight = FontWeight.Medium,
                            )
                            Spacer(modifier = Modifier.height(2.dp))
                            Text(
                                text = stringResource(R.string.live_photo_mode_desc),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f),
                            )
                        }
                    },
                    leadingContent = {
                        Icon(
                            imageVector = Icons.Default.SlowMotionVideo,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                        )
                    },
                    modifier = Modifier.clickable {
                        showLivePhotoModeDialog = true
                    },
                )
                    }
                }
                if (showStorageLocationItem) {
                    item(key = "setting_storage_location") {
                ListItem(
                    headlineContent = {
                        Text(stringResource(R.string.storage_location))
                    },
                    supportingContent = {
                        Column(modifier = Modifier.padding(top = 4.dp)) {
                            Text(
                                text = stringResource(R.string.storage_location_desc),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Spacer(modifier = Modifier.height(6.dp))
                            Text(
                                text = "• " + stringResource(R.string.storage_location_video),
                                style = MaterialTheme.typography.bodySmall,
                                fontWeight = FontWeight.Medium,
                                color = MaterialTheme.colorScheme.primary,
                            )
                            Spacer(modifier = Modifier.height(2.dp))
                            Text(
                                text = "• " + stringResource(R.string.storage_location_image),
                                style = MaterialTheme.typography.bodySmall,
                                fontWeight = FontWeight.Medium,
                                color = MaterialTheme.colorScheme.primary,
                            )
                            Spacer(modifier = Modifier.height(2.dp))
                            Text(
                                text = "• " + stringResource(R.string.storage_location_audio),
                                style = MaterialTheme.typography.bodySmall,
                                fontWeight = FontWeight.Medium,
                                color = MaterialTheme.colorScheme.primary,
                            )
                            Spacer(modifier = Modifier.height(2.dp))
                            Text(
                                text = "• " + stringResource(R.string.storage_location_other),
                                style = MaterialTheme.typography.bodySmall,
                                fontWeight = FontWeight.Medium,
                                color = MaterialTheme.colorScheme.primary,
                            )
                        }
                    },
                )
                    }
                }
                if (!isFiltering || showMediaPlayerSection || showAccountsSection ||
                    showDataSection || showAboutSection
                ) {
                    item(key = "divider_storage") {
                        HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
                    }
                }
            }

            // Section: Pemutar Media
            if (showMediaPlayerSection) {
                item(key = "header_media_player") {
                    SectionHeader(title = secMediaPlayerTitle)
                }
                if (showPlayerSkipItem) {
                    item(key = "setting_player_skip") {
                val skipSec = (playerSkipDurationMs / 1000).toInt()
                ListItem(
                    headlineContent = {
                        Text(stringResource(R.string.player_skip_duration_title))
                    },
                    supportingContent = {
                        Text(stringResource(R.string.player_skip_seconds_format, skipSec))
                    },
                    leadingContent = {
                        Icon(
                            imageVector = Icons.Default.FastForward,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                        )
                    },
                    modifier = Modifier.clickable {
                        showSkipDurationDialog = true
                    },
                )
                    }
                }
                if (showStreamDataSaverItem) {
                    item(key = "setting_stream_data_saver") {
                val context = LocalContext.current
                val streamDataSaverEnabled by remember {
                    UserPreferencesRepository.observeStreamDataSaverEnabled(context)
                }.collectAsState()
                ListItem(
                    headlineContent = {
                        Text(stringResource(R.string.stream_data_saver_title))
                    },
                    supportingContent = {
                        Text(stringResource(R.string.stream_data_saver_desc))
                    },
                    leadingContent = {
                        Icon(
                            imageVector = Icons.Outlined.Speed,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                        )
                    },
                    trailingContent = {
                        Switch(
                            checked = streamDataSaverEnabled,
                            onCheckedChange = { checked ->
                                UserPreferencesRepository.saveStreamDataSaverEnabledSync(context, checked)
                            },
                        )
                    },
                    modifier = Modifier.clickable {
                        UserPreferencesRepository.saveStreamDataSaverEnabledSync(
                            context,
                            !streamDataSaverEnabled,
                        )
                    },
                )
                    }
                }
                if (showRarBufferingItem) {
                    item(key = "setting_rar_buffering") {
                val context = LocalContext.current
                val rarMode by remember {
                    UserPreferencesRepository.observeRarBufferingMode(context)
                }.collectAsState()
                val manualHost by remember {
                    UserPreferencesRepository.observeRarRelayManualHost(context)
                }.collectAsState()
                var showRarRelayDialog by remember { mutableStateOf(false) }
                var liveRelay by remember { mutableStateOf<RarRelayClient.DiscoveredRelay?>(RarRelayClient.getCachedRelay()) }
                var isCheckingLiveRelay by remember { mutableStateOf(false) }

                LaunchedEffect(rarMode, manualHost) {
                    if (rarMode == RarBufferingMode.DEVICE_ONLY) {
                        liveRelay = null
                        isCheckingLiveRelay = false
                        return@LaunchedEffect
                    }
                    isCheckingLiveRelay = true
                    liveRelay = withContext(Dispatchers.IO) {
                        RarRelayClient.resolveActiveRelay(manualHostInput = manualHost, forceRefresh = false)
                    }
                    isCheckingLiveRelay = false
                }

                val modeSummary = when (rarMode) {
                    RarBufferingMode.AUTO -> stringResource(R.string.rar_buffering_mode_auto)
                    RarBufferingMode.DEVICE_ONLY -> stringResource(R.string.rar_buffering_mode_device)
                    RarBufferingMode.PC_RELAY -> stringResource(R.string.rar_buffering_mode_pc)
                }

                val liveStatusLine = when {
                    rarMode == RarBufferingMode.DEVICE_ONLY -> null
                    isCheckingLiveRelay -> stringResource(R.string.rar_relay_status_checking)
                    liveRelay != null -> {
                        val r = liveRelay!!
                        stringResource(R.string.rar_relay_status_connected, r.hostName, r.addressLabel)
                    }
                    rarMode == RarBufferingMode.PC_RELAY -> stringResource(R.string.rar_relay_status_offline_pc)
                    else -> stringResource(R.string.rar_relay_status_offline_auto)
                }

                ListItem(
                    headlineContent = {
                        Text(stringResource(R.string.rar_buffering_mode_title))
                    },
                    supportingContent = {
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(modeSummary)
                            if (liveStatusLine != null) {
                                Text(
                                    text = liveStatusLine,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = when {
                                        liveRelay != null -> MaterialTheme.colorScheme.primary
                                        rarMode == RarBufferingMode.PC_RELAY -> MaterialTheme.colorScheme.error
                                        else -> MaterialTheme.colorScheme.onSurfaceVariant
                                    },
                                    fontWeight = if (liveRelay != null) FontWeight.SemiBold else FontWeight.Normal,
                                )
                            }
                        }
                    },
                    leadingContent = {
                        Icon(
                            imageVector = Icons.Outlined.Computer,
                            contentDescription = null,
                            tint = if (liveRelay != null && rarMode != RarBufferingMode.DEVICE_ONLY) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                        )
                    },
                    trailingContent = {
                        if (rarMode != RarBufferingMode.DEVICE_ONLY) {
                            val refreshScope = rememberCoroutineScope()
                            IconButton(
                                onClick = {
                                    if (isCheckingLiveRelay) return@IconButton
                                    isCheckingLiveRelay = true
                                    refreshScope.launch {
                                        liveRelay = withContext(Dispatchers.IO) {
                                            RarRelayClient.resolveActiveRelay(
                                                manualHostInput = manualHost,
                                                forceRefresh = true,
                                            )
                                        }
                                        isCheckingLiveRelay = false
                                    }
                                },
                            ) {
                                if (isCheckingLiveRelay) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(18.dp),
                                        strokeWidth = 2.dp,
                                    )
                                } else {
                                    Icon(
                                        imageVector = Icons.Outlined.Refresh,
                                        contentDescription = stringResource(R.string.rar_relay_scan_btn),
                                    )
                                }
                            }
                        }
                    },
                    modifier = Modifier.clickable {
                        showRarRelayDialog = true
                    },
                )

                if (showRarRelayDialog) {
                    var selectedMode by remember { mutableStateOf(rarMode) }
                    var manualHostDraft by remember { mutableStateOf(manualHost) }
                    var isScanning by remember { mutableStateOf(false) }
                    var discoveredList by remember { mutableStateOf<List<RarRelayClient.DiscoveredRelay>>(emptyList()) }
                    var hasScannedOnce by remember { mutableStateOf(false) }
                    val scope = rememberCoroutineScope()

                    fun runFullScan() {
                        if (isScanning) return
                        isScanning = true
                        scope.launch {
                            val found = withContext(Dispatchers.IO) {
                                val list = RarRelayClient.discoverAllOnLan(timeoutMs = 750).toMutableList()
                                val manual = RarRelayClient.parseHostAndPort(manualHostDraft)
                                if (manual != null && list.none { it.host == manual.first && it.port == manual.second }) {
                                    RarRelayClient.pingRelay(manual.first, manual.second, timeoutMs = 1000)?.let {
                                        list.add(0, it)
                                    }
                                }
                                list.toList()
                            }
                            discoveredList = found
                            hasScannedOnce = true
                            isScanning = false
                        }
                    }

                    LaunchedEffect(selectedMode) {
                        if (selectedMode != RarBufferingMode.DEVICE_ONLY && !hasScannedOnce) {
                            runFullScan()
                        }
                    }

                    AlertDialog(
                        onDismissRequest = { showRarRelayDialog = false },
                        title = { Text(stringResource(R.string.rar_buffering_mode_title)) },
                        text = {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .verticalScroll(rememberScrollState()),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                val modeOptions = listOf(
                                    Triple(
                                        RarBufferingMode.AUTO,
                                        stringResource(R.string.rar_buffering_mode_auto),
                                        stringResource(R.string.rar_buffering_mode_auto_desc),
                                    ),
                                    Triple(
                                        RarBufferingMode.DEVICE_ONLY,
                                        stringResource(R.string.rar_buffering_mode_device),
                                        stringResource(R.string.rar_buffering_mode_device_desc),
                                    ),
                                    Triple(
                                        RarBufferingMode.PC_RELAY,
                                        stringResource(R.string.rar_buffering_mode_pc),
                                        stringResource(R.string.rar_buffering_mode_pc_desc),
                                    ),
                                )
                                modeOptions.forEach { (mode, title, desc) ->
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(10.dp))
                                            .clickable { selectedMode = mode }
                                            .padding(vertical = 4.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        RadioButton(
                                            selected = selectedMode == mode,
                                            onClick = { selectedMode = mode },
                                        )
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = title,
                                                style = MaterialTheme.typography.bodyMedium,
                                                fontWeight = FontWeight.SemiBold,
                                            )
                                            Text(
                                                text = desc,
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            )
                                        }
                                    }
                                }

                                if (selectedMode != RarBufferingMode.DEVICE_ONLY) {
                                    HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        FilledTonalButton(
                                            onClick = { runFullScan() },
                                            enabled = !isScanning,
                                        ) {
                                            if (isScanning) {
                                                CircularProgressIndicator(
                                                    modifier = Modifier.size(16.dp),
                                                    strokeWidth = 2.dp,
                                                )
                                                Spacer(modifier = Modifier.width(6.dp))
                                            }
                                            Text(stringResource(R.string.rar_relay_scan_btn))
                                        }
                                        if (manualHostDraft.isNotBlank()) {
                                            TextButton(onClick = { manualHostDraft = "" }) {
                                                Text(stringResource(R.string.rar_relay_any_pc))
                                            }
                                        }
                                    }

                                    if (isScanning) {
                                        Text(
                                            text = stringResource(R.string.rar_relay_scanning),
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    } else if (discoveredList.isNotEmpty()) {
                                        Text(
                                            text = stringResource(R.string.rar_relay_found_list_title, discoveredList.size),
                                            style = MaterialTheme.typography.labelMedium,
                                            fontWeight = FontWeight.SemiBold,
                                            color = MaterialTheme.colorScheme.primary,
                                        )
                                        discoveredList.forEach { pc ->
                                            val isSelectedPc = manualHostDraft.trim() == pc.addressLabel ||
                                                (manualHostDraft.isBlank() && discoveredList.firstOrNull()?.addressLabel == pc.addressLabel)
                                            val freeGbText = if (pc.freeMb >= 1024L) {
                                                String.format(Locale.US, "%.1f GB", pc.freeMb / 1024f)
                                            } else if (pc.freeMb > 0L) {
                                                "${pc.freeMb} MB"
                                            } else null
                                            val detailText = listOfNotNull(
                                                pc.addressLabel,
                                                pc.extractor.takeIf { it.isNotBlank() },
                                                freeGbText,
                                            ).joinToString(" · ")

                                            Surface(
                                                shape = RoundedCornerShape(10.dp),
                                                tonalElevation = if (isSelectedPc) 4.dp else 1.dp,
                                                color = if (isSelectedPc) {
                                                    MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
                                                } else {
                                                    MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
                                                },
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .clip(RoundedCornerShape(10.dp))
                                                    .clickable { manualHostDraft = pc.addressLabel },
                                            ) {
                                                Row(
                                                    modifier = Modifier
                                                        .fillMaxWidth()
                                                        .padding(horizontal = 12.dp, vertical = 8.dp),
                                                    verticalAlignment = Alignment.CenterVertically,
                                                ) {
                                                    Icon(
                                                        imageVector = if (isSelectedPc) Icons.Outlined.CheckCircle else Icons.Outlined.Computer,
                                                        contentDescription = null,
                                                        tint = if (isSelectedPc) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                                        modifier = Modifier.size(20.dp),
                                                    )
                                                    Spacer(modifier = Modifier.width(10.dp))
                                                    Column(modifier = Modifier.weight(1f)) {
                                                        Text(
                                                            text = pc.hostName,
                                                            style = MaterialTheme.typography.bodyMedium,
                                                            fontWeight = FontWeight.SemiBold,
                                                        )
                                                        Text(
                                                            text = detailText,
                                                            style = MaterialTheme.typography.bodySmall,
                                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                        )
                                                    }
                                                }
                                            }
                                        }
                                    } else if (hasScannedOnce) {
                                        Text(
                                            text = stringResource(R.string.rar_relay_not_found),
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.error,
                                        )
                                    }

                                    OutlinedTextField(
                                        value = manualHostDraft,
                                        onValueChange = { manualHostDraft = it },
                                        label = { Text(stringResource(R.string.rar_relay_manual_host_label)) },
                                        placeholder = { Text(stringResource(R.string.rar_relay_manual_host_hint)) },
                                        singleLine = true,
                                        modifier = Modifier.fillMaxWidth(),
                                    )
                                }
                            }
                        },
                        confirmButton = {
                            TextButton(
                                onClick = {
                                    UserPreferencesRepository.saveRarBufferingModeSync(context, selectedMode)
                                    UserPreferencesRepository.saveRarRelayManualHostSync(context, manualHostDraft)
                                    RarRelayClient.invalidateCache()
                                    showRarRelayDialog = false
                                },
                            ) {
                                Text(stringResource(R.string.action_save))
                            }
                        },
                        dismissButton = {
                            TextButton(onClick = { showRarRelayDialog = false }) {
                                Text(stringResource(R.string.cancel))
                            }
                        },
                    )
                }
                    }
                }
                if (showRarInstantStartItem) {
                    item(key = "setting_rar_instant_start") {
                val context = LocalContext.current
                val rarInstantStartEnabled by remember {
                    UserPreferencesRepository.observeRarInstantStartMkvEnabled(context)
                }.collectAsState()
                ListItem(
                    headlineContent = {
                        Text(stringResource(R.string.rar_instant_start_title))
                    },
                    supportingContent = {
                        Text(stringResource(R.string.rar_instant_start_desc))
                    },
                    leadingContent = {
                        Icon(
                            imageVector = Icons.Outlined.FlashOn,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                        )
                    },
                    trailingContent = {
                        Switch(
                            checked = rarInstantStartEnabled,
                            onCheckedChange = { checked ->
                                UserPreferencesRepository.saveRarInstantStartMkvEnabledSync(context, checked)
                            },
                        )
                    },
                    modifier = Modifier.clickable {
                        UserPreferencesRepository.saveRarInstantStartMkvEnabledSync(
                            context,
                            !rarInstantStartEnabled,
                        )
                    },
                )
                    }
                }
                if (showRarStreamStrategyItem) {
                    item(key = "setting_rar_stream_strategy") {
                val context = LocalContext.current
                val rarStrategy by remember {
                    UserPreferencesRepository.observeRarStreamStrategy(context)
                }.collectAsState()
                var showStrategyDialog by remember { mutableStateOf(false) }

                val strategySummary = when (rarStrategy) {
                    RarStreamStrategy.STREAMING -> stringResource(R.string.rar_stream_strategy_streaming)
                    RarStreamStrategy.MARATHON_PRELOAD -> stringResource(R.string.rar_stream_strategy_marathon)
                    RarStreamStrategy.PC_FAST_PULL -> stringResource(R.string.rar_stream_strategy_pc_fast_pull)
                }

                ListItem(
                    headlineContent = {
                        Text(stringResource(R.string.rar_stream_strategy_title))
                    },
                    supportingContent = {
                        Text(strategySummary)
                    },
                    leadingContent = {
                        Icon(
                            imageVector = Icons.Outlined.Storage,
                            contentDescription = null,
                            tint = if (rarStrategy != RarStreamStrategy.STREAMING) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                        )
                    },
                    modifier = Modifier.clickable {
                        showStrategyDialog = true
                    },
                )

                if (showStrategyDialog) {
                    var selectedStrategy by remember { mutableStateOf(rarStrategy) }
                    val options = listOf(
                        Triple(
                            RarStreamStrategy.STREAMING,
                            stringResource(R.string.rar_stream_strategy_streaming),
                            stringResource(R.string.rar_stream_strategy_streaming_desc),
                        ),
                        Triple(
                            RarStreamStrategy.MARATHON_PRELOAD,
                            stringResource(R.string.rar_stream_strategy_marathon),
                            stringResource(R.string.rar_stream_strategy_marathon_desc),
                        ),
                        Triple(
                            RarStreamStrategy.PC_FAST_PULL,
                            stringResource(R.string.rar_stream_strategy_pc_fast_pull),
                            stringResource(R.string.rar_stream_strategy_pc_fast_pull_desc),
                        ),
                    )
                    AlertDialog(
                        onDismissRequest = { showStrategyDialog = false },
                        title = { Text(stringResource(R.string.rar_stream_strategy_title)) },
                        text = {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .verticalScroll(rememberScrollState()),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                options.forEach { (mode, title, desc) ->
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(10.dp))
                                            .clickable { selectedStrategy = mode }
                                            .padding(vertical = 4.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        RadioButton(
                                            selected = selectedStrategy == mode,
                                            onClick = { selectedStrategy = mode },
                                        )
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = title,
                                                style = MaterialTheme.typography.bodyMedium,
                                                fontWeight = FontWeight.SemiBold,
                                            )
                                            Text(
                                                text = desc,
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            )
                                        }
                                    }
                                }
                            }
                        },
                        confirmButton = {
                            TextButton(
                                onClick = {
                                    UserPreferencesRepository.saveRarStreamStrategySync(context, selectedStrategy)
                                    showStrategyDialog = false
                                },
                            ) {
                                Text(stringResource(R.string.action_save))
                            }
                        },
                        dismissButton = {
                            TextButton(onClick = { showStrategyDialog = false }) {
                                Text(stringResource(R.string.cancel))
                            }
                        },
                    )
                }
                    }
                }
                if (showMusicDynamicIslandItem) {
                    item(key = "setting_music_dynamic_island") {
                val context = LocalContext.current
                val dynamicIslandEnabled by remember {
                    UserPreferencesRepository.observeMusicDynamicIslandEnabled(context)
                }.collectAsState()
                ListItem(
                    headlineContent = {
                        Text(stringResource(R.string.music_dynamic_island_toggle))
                    },
                    supportingContent = {
                        Text(stringResource(R.string.music_dynamic_island_toggle_desc))
                    },
                    leadingContent = {
                        Icon(
                            imageVector = Icons.Outlined.AutoAwesome,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                        )
                    },
                    trailingContent = {
                        Switch(
                            checked = dynamicIslandEnabled,
                            onCheckedChange = { checked ->
                                UserPreferencesRepository.saveMusicDynamicIslandEnabledSync(context, checked)
                            },
                        )
                    },
                    modifier = Modifier.clickable {
                        UserPreferencesRepository.saveMusicDynamicIslandEnabledSync(
                            context,
                            !dynamicIslandEnabled,
                        )
                    },
                )
                    }
                }
                if (showMusicVisualPerfItem) {
                    item(key = "setting_music_visual_perf") {
                val context = LocalContext.current
                val visualPerfMode by remember {
                    UserPreferencesRepository.observeMusicVisualPerformanceMode(context)
                }.collectAsState()
                var showVisualPerfDialog by remember { mutableStateOf(false) }

                ListItem(
                    headlineContent = {
                        Text(stringResource(R.string.music_visual_perf_title))
                    },
                    supportingContent = {
                        Text(
                            musicVisualPerformanceModeLabel(
                                mode = visualPerfMode,
                                includeAutoTierHint = true,
                            )
                        )
                    },
                    leadingContent = {
                        Icon(
                            imageVector = Icons.Outlined.Speed,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                        )
                    },
                    modifier = Modifier.clickable { showVisualPerfDialog = true },
                )

                if (showVisualPerfDialog) {
                    MusicVisualPerformanceModeDialog(
                        currentMode = visualPerfMode,
                        onSelectMode = { mode ->
                            UserPreferencesRepository.saveMusicVisualPerformanceModeSync(context, mode)
                            showVisualPerfDialog = false
                        },
                        onDismiss = { showVisualPerfDialog = false },
                    )
                }
                    }
                }
                if (showMusicSpectrumSyncItem) {
                    item(key = "setting_music_spectrum_sync") {
                val context = LocalContext.current
                val offsetMs by remember {
                    UserPreferencesRepository.observeSpectrumLatencyOffsetMs(context)
                }.collectAsState()
                val formattedValue = if (offsetMs == 0L) {
                    stringResource(R.string.music_spectrum_sync_auto)
                } else {
                    val sign = if (offsetMs > 0L) "+" else ""
                    stringResource(R.string.music_spectrum_sync_offset_fmt, "$sign$offsetMs")
                }
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.GraphicEq,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                        )
                        Spacer(modifier = Modifier.width(16.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = stringResource(R.string.music_spectrum_sync_title),
                                style = MaterialTheme.typography.bodyLarge,
                            )
                            Text(
                                text = stringResource(R.string.music_spectrum_sync_desc),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = formattedValue,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 40.dp, top = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Slider(
                            value = offsetMs.toFloat(),
                            onValueChange = { raw ->
                                val snapped = ((raw / 5f).roundToInt() * 5L).coerceIn(
                                    UserPreferencesRepository.MIN_SPECTRUM_LATENCY_OFFSET_MS,
                                    UserPreferencesRepository.MAX_SPECTRUM_LATENCY_OFFSET_MS,
                                )
                                UserPreferencesRepository.saveSpectrumLatencyOffsetMsSync(context, snapped)
                            },
                            valueRange = UserPreferencesRepository.MIN_SPECTRUM_LATENCY_OFFSET_MS.toFloat()..
                                UserPreferencesRepository.MAX_SPECTRUM_LATENCY_OFFSET_MS.toFloat(),
                            modifier = Modifier.weight(1f),
                        )
                        if (offsetMs != UserPreferencesRepository.DEFAULT_SPECTRUM_LATENCY_OFFSET_MS) {
                            TextButton(
                                onClick = {
                                    UserPreferencesRepository.saveSpectrumLatencyOffsetMsSync(
                                        context,
                                        UserPreferencesRepository.DEFAULT_SPECTRUM_LATENCY_OFFSET_MS,
                                    )
                                },
                            ) {
                                Text(stringResource(R.string.music_spectrum_sync_reset))
                            }
                        }
                    }
                }
                    }
                }
                if (showVideoResumeItem) {
                    item(key = "setting_video_resume") {
                val context = LocalContext.current
                val resumeMode by remember {
                    UserPreferencesRepository.observeVideoResumeMode(context)
                }.collectAsState()
                val modeLabel = when (resumeMode) {
                    VideoResumeMode.ASK_PILL -> stringResource(R.string.player_resume_mode_ask)
                    VideoResumeMode.AUTO_RESUME -> stringResource(R.string.player_resume_mode_auto)
                    VideoResumeMode.OFF -> stringResource(R.string.player_resume_mode_off)
                }
                ListItem(
                    headlineContent = {
                        Text(stringResource(R.string.player_resume_mode_title))
                    },
                    supportingContent = {
                        Text(modeLabel)
                    },
                    leadingContent = {
                        Icon(
                            imageVector = Icons.Outlined.History,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                        )
                    },
                    modifier = Modifier.clickable {
                        showVideoResumeModeDialog = true
                    },
                )
                    }
                }
                if (showChapterMarkersItem) {
                    item(key = "setting_chapter_markers") {
                val context = LocalContext.current
                val chaptersEnabled by remember {
                    UserPreferencesRepository.observeChapterMarkersEnabled(context)
                }.collectAsState()
                ListItem(
                    headlineContent = {
                        Text(stringResource(R.string.chapter_markers_title))
                    },
                    supportingContent = {
                        Text(stringResource(R.string.chapter_markers_desc))
                    },
                    leadingContent = {
                        Icon(
                            imageVector = Icons.Outlined.Bookmarks,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                        )
                    },
                    trailingContent = {
                        Switch(
                            checked = chaptersEnabled,
                            onCheckedChange = { checked ->
                                UserPreferencesRepository.saveChapterMarkersEnabledSync(context, checked)
                            },
                        )
                    },
                    modifier = Modifier.clickable {
                        UserPreferencesRepository.saveChapterMarkersEnabledSync(context, !chaptersEnabled)
                    },
                )
                    }
                }
                if (showSponsorBlockItem) {
                    item(key = "setting_sponsorblock") {
                val context = LocalContext.current
                val sbEnabled by remember {
                    UserPreferencesRepository.observeSponsorBlockEnabled(context)
                }.collectAsState()
                val sbAutoSkip by remember {
                    UserPreferencesRepository.observeSponsorBlockAutoSkip(context)
                }.collectAsState()
                val sbCategories by remember {
                    UserPreferencesRepository.observeSponsorBlockCategories(context)
                }.collectAsState()
                var showSponsorBlockDialog by remember { mutableStateOf(false) }

                val summaryText = if (!sbEnabled) {
                    stringResource(R.string.sponsorblock_status_off)
                } else {
                    val modeText = stringResource(
                        if (sbAutoSkip) R.string.sponsorblock_mode_autoskip else R.string.sponsorblock_mode_manual
                    )
                    stringResource(R.string.sponsorblock_status_summary, modeText, sbCategories.size)
                }

                ListItem(
                    headlineContent = {
                        Text(stringResource(R.string.sponsorblock_settings_title))
                    },
                    supportingContent = {
                        Text(summaryText)
                    },
                    leadingContent = {
                        Icon(
                            imageVector = Icons.Outlined.SkipNext,
                            contentDescription = null,
                            tint = if (sbEnabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    },
                    trailingContent = {
                        Switch(
                            checked = sbEnabled,
                            onCheckedChange = { checked ->
                                UserPreferencesRepository.saveSponsorBlockEnabledSync(context, checked)
                            },
                        )
                    },
                    modifier = Modifier.clickable {
                        showSponsorBlockDialog = true
                    },
                )

                if (showSponsorBlockDialog) {
                    var draftEnabled by remember { mutableStateOf(sbEnabled) }
                    var draftAutoSkip by remember { mutableStateOf(sbAutoSkip) }
                    var draftCats by remember { mutableStateOf(sbCategories) }

                    AlertDialog(
                        onDismissRequest = { showSponsorBlockDialog = false },
                        title = { Text(stringResource(R.string.sponsorblock_settings_title)) },
                        text = {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .verticalScroll(rememberScrollState()),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Text(
                                    text = stringResource(R.string.sponsorblock_settings_desc),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable { draftEnabled = !draftEnabled }
                                        .padding(vertical = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                ) {
                                    Text(
                                        text = stringResource(R.string.sponsorblock_enable_label),
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.SemiBold,
                                    )
                                    Switch(
                                        checked = draftEnabled,
                                        onCheckedChange = { draftEnabled = it },
                                    )
                                }
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable(enabled = draftEnabled) { draftAutoSkip = !draftAutoSkip }
                                        .padding(vertical = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                ) {
                                    Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                                        Text(
                                            text = stringResource(R.string.sponsorblock_autoskip_label),
                                            style = MaterialTheme.typography.bodyMedium,
                                            fontWeight = FontWeight.SemiBold,
                                        )
                                        Text(
                                            text = stringResource(R.string.sponsorblock_autoskip_desc),
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                    Switch(
                                        checked = draftAutoSkip,
                                        enabled = draftEnabled,
                                        onCheckedChange = { draftAutoSkip = it },
                                    )
                                }
                                HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
                                Text(
                                    text = stringResource(R.string.sponsorblock_categories_header),
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.primary,
                                )
                                SponsorCategory.entries.forEach { cat ->
                                    val checked = cat in draftCats
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clickable(enabled = draftEnabled) {
                                                draftCats = if (checked) draftCats - cat else draftCats + cat
                                            }
                                            .padding(vertical = 2.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Checkbox(
                                            checked = checked,
                                            enabled = draftEnabled,
                                            onCheckedChange = { isChecked ->
                                                draftCats = if (isChecked) draftCats + cat else draftCats - cat
                                            },
                                        )
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text(
                                            text = stringResource(cat.labelRes),
                                            style = MaterialTheme.typography.bodyMedium,
                                        )
                                    }
                                }
                            }
                        },
                        confirmButton = {
                            TextButton(
                                onClick = {
                                    UserPreferencesRepository.saveSponsorBlockEnabledSync(context, draftEnabled)
                                    UserPreferencesRepository.saveSponsorBlockAutoSkipSync(context, draftAutoSkip)
                                    UserPreferencesRepository.saveSponsorBlockCategoriesSync(context, draftCats)
                                    showSponsorBlockDialog = false
                                },
                            ) {
                                Text(stringResource(R.string.action_save))
                            }
                        },
                        dismissButton = {
                            TextButton(onClick = { showSponsorBlockDialog = false }) {
                                Text(stringResource(R.string.cancel))
                            }
                        },
                    )
                }
                    }
                }
                if (!isFiltering || showAccountsSection || showDataSection || showAboutSection) {
                    item(key = "divider_media_player") {
                        HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
                    }
                }
            }

            // Section: Akun & Sesi Privat (Cookies)
            if (showAccountsSection) {
                item(key = "header_accounts") {
                    SectionHeader(title = secAccountsTitle)
                }
                visibleAccountRows.forEach { spec ->
                    item(key = "cookie_account_${spec.platformId}") {
                        val loginUrl = com.suzu.downloader.data.repository.CookieStorageRepository
                            .findPlatformSpec(spec.platformId)?.loginUrl
                            ?: "https://www.instagram.com/"
                        val isConnected = platformCookieStates[spec.platformId] ?: spec.fallbackConnected
                        AccountCookieItem(
                            title = stringResource(spec.titleRes),
                            isConnected = isConnected,
                            connectedText = stringResource(spec.connectedRes),
                            disconnectedText = stringResource(spec.disconnectedRes),
                            onLoginClick = { onPlatformLoginClick(spec.platformId, loginUrl) },
                            onImportCookiesClick = { onImportCookiesClick(spec.platformId) },
                            onLogoutClick = { onPlatformLogoutClick(spec.platformId) },
                        )
                    }
                }
                if (!isFiltering || showDataSection || showAboutSection) {
                    item(key = "divider_accounts") {
                        HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
                    }
                }
            }

            // Section 4: Data Management (Cache & History)
            if (showDataSection) {
                item(key = "header_data") {
                    SectionHeader(title = secDataTitle)
                }
                if (showClearCacheItem) {
                    item(key = "setting_clear_cache") {
                val formattedCache = DownloadFormatUtils.formatBytes(stagingCacheBytes)
                ListItem(
                    headlineContent = {
                        Text(stringResource(R.string.clear_cache))
                    },
                    supportingContent = {
                        Text(stringResource(R.string.clear_cache_desc, formattedCache))
                    },
                    leadingContent = {
                        Icon(
                            imageVector = Icons.Outlined.CleaningServices,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                        )
                    },
                    trailingContent = {
                        FilledTonalButton(
                            onClick = onClearStagingCache,
                            enabled = stagingCacheBytes > 0L,
                        ) {
                            Text(stringResource(R.string.clear))
                        }
                    },
                    modifier = Modifier.clickable(enabled = stagingCacheBytes > 0L) {
                        onClearStagingCache()
                    },
                )
                    }
                }
                if (showRestoreDownloadsItem) {
                    item(key = "setting_restore_downloads") {
                ListItem(
                    headlineContent = {
                        Text(stringResource(R.string.restore_downloads))
                    },
                    supportingContent = {
                        Text(stringResource(R.string.restore_downloads_desc))
                    },
                    leadingContent = {
                        Icon(
                            imageVector = Icons.Outlined.FolderOpen,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                        )
                    },
                    trailingContent = {
                        FilledTonalButton(
                            onClick = onScanAndRestoreDownloads,
                        ) {
                            Text(stringResource(R.string.scan))
                        }
                    },
                    modifier = Modifier.clickable {
                        onScanAndRestoreDownloads()
                    },
                )
                    }
                }
                if (showBackupHistoryItem) {
                    item(key = "setting_backup_history") {
                        ListItem(
                            headlineContent = {
                                Text(stringResource(R.string.backup_history_title))
                            },
                            supportingContent = {
                                Text(stringResource(R.string.backup_history_desc))
                            },
                            leadingContent = {
                                Icon(
                                    imageVector = Icons.Outlined.Backup,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                )
                            },
                            trailingContent = {
                                FilledTonalButton(onClick = { showUnifiedBackupDialog = true }) {
                                    Text(stringResource(R.string.action_save))
                                }
                            },
                            modifier = Modifier.clickable { showUnifiedBackupDialog = true },
                        )
                    }
                }
                if (showRestoreHistoryItem) {
                    item(key = "setting_restore_history") {
                        ListItem(
                            headlineContent = {
                                Text(stringResource(R.string.restore_history_title))
                            },
                            supportingContent = {
                                Text(stringResource(R.string.restore_history_desc))
                            },
                            leadingContent = {
                                Icon(
                                    imageVector = Icons.Outlined.Restore,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                )
                            },
                            trailingContent = {
                                FilledTonalButton(onClick = { showUnifiedRestoreDialog = true }) {
                                    Text(stringResource(R.string.scan))
                                }
                            },
                            modifier = Modifier.clickable { showUnifiedRestoreDialog = true },
                        )
                    }
                }
                if (showClearHistoryItem) {
                    item(key = "setting_clear_history") {
                ListItem(
                    headlineContent = {
                        Text(
                            text = stringResource(R.string.clear_history),
                            color = MaterialTheme.colorScheme.error,
                        )
                    },
                    supportingContent = {
                        Text(stringResource(R.string.clear_history_desc))
                    },
                    leadingContent = {
                        Icon(
                            imageVector = Icons.Outlined.DeleteForever,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.error,
                        )
                    },
                    modifier = Modifier.clickable {
                        showClearHistoryDialog = true
                    },
                )
                    }
                }
                if (!isFiltering || showAboutSection) {
                    item(key = "divider_data") {
                        HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
                    }
                }
            }

            // Section 5: About & In-App Updates (Roadmap Fitur C)
            if (showAboutSection) {
                item(key = "header_about") {
                    SectionHeader(title = secAboutTitle)
                }
                if (showAppVersionItem) {
                    item(key = "setting_app_version") {
                ListItem(
                    headlineContent = {
                        Text(stringResource(R.string.app_version))
                    },
                    supportingContent = {
                        Text("v${BuildConfig.VERSION_NAME} (Build ${BuildConfig.VERSION_CODE})")
                    },
                    leadingContent = {
                        Icon(
                            imageVector = Icons.Outlined.Info,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                        )
                    },
                    trailingContent = {
                        FilledTonalButton(
                            onClick = onCheckForUpdates,
                            enabled = !isCheckingUpdate,
                        ) {
                            if (isCheckingUpdate) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(16.dp),
                                    strokeWidth = 2.dp,
                                )
                            } else {
                                Text(stringResource(R.string.check_updates))
                            }
                        }
                    },
                )
                    }
                }
                if (showAboutAppItem) {
                    item(key = "setting_about_app") {
                ListItem(
                    headlineContent = {
                        Text(stringResource(R.string.about_app_item))
                    },
                    supportingContent = {
                        Text(stringResource(R.string.about_app_item_desc))
                    },
                    leadingContent = {
                        Icon(
                            imageVector = Icons.Outlined.AutoAwesome,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                        )
                    },
                    modifier = Modifier.clickable { showAboutSheet = true },
                )
                    }
                }
                if (showSupportDevItem) {
                    item(key = "setting_support_dev") {
                ListItem(
                    headlineContent = {
                        Text(stringResource(R.string.support_dev_item))
                    },
                    supportingContent = {
                        Text(stringResource(R.string.support_dev_item_desc))
                    },
                    leadingContent = {
                        Icon(
                            imageVector = Icons.Outlined.FavoriteBorder,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                        )
                    },
                    modifier = Modifier.clickable { showSupportSheet = true },
                )
                    }
                }
                if (!isFiltering) {
                    item(key = "divider_about") {
                        HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
                    }
                }
            }
        }
    }

    if (showAboutSheet) {
        AboutAppBottomSheet(
            onDismiss = { showAboutSheet = false },
            onCheckForUpdates = onCheckForUpdates,
            onOpenSupport = { showSupportSheet = true },
        )
    }

    if (showSupportSheet) {
        SupportDevelopmentBottomSheet(
            onDismiss = { showSupportSheet = false },
        )
    }

    if (showUnifiedBackupDialog) {
        UnifiedBackupRestoreDialog(
            isRestore = false,
            onDismiss = { showUnifiedBackupDialog = false },
            onConfirm = { selection ->
                showUnifiedBackupDialog = false
                onBackupHistory(selection)
            },
        )
    }

    if (showUnifiedRestoreDialog) {
        UnifiedBackupRestoreDialog(
            isRestore = true,
            onDismiss = { showUnifiedRestoreDialog = false },
            onConfirm = { selection ->
                showUnifiedRestoreDialog = false
                onRestoreHistory(selection)
            },
        )
    }

    // Dialog Pembaruan Tersedia (Update Dialog)
    if (updateInfo != null) {
        val hasDirectApk = com.suzu.downloader.data.network.UpdateChecker.isDirectApkUrl(updateInfo.downloadUrl) ||
            !updateInfo.apkFileName.isNullOrBlank()
        val formattedSize = if (updateInfo.apkSizeBytes > 0L) {
            android.text.format.Formatter.formatShortFileSize(LocalContext.current, updateInfo.apkSizeBytes)
        } else null
        AlertDialog(
            onDismissRequest = { if (!isDownloadingUpdate) onDismissUpdateDialog() },
            title = {
                Text("${stringResource(R.string.update_available_title)} (${updateInfo.latestVersion})")
            },
            text = {
                Column(modifier = Modifier.fillMaxWidth()) {
                    if (formattedSize != null) {
                        Text(
                            text = stringResource(R.string.update_apk_size, formattedSize),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.padding(bottom = 8.dp),
                        )
                    }
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 260.dp)
                            .verticalScroll(rememberScrollState()),
                    ) {
                        Text(
                            text = updateInfo.releaseNotes,
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                    if (isDownloadingUpdate) {
                        Spacer(modifier = Modifier.height(12.dp))
                        Text(
                            text = if (updateDownloadProgress >= 100) {
                                stringResource(R.string.update_verifying_checksum)
                            } else {
                                stringResource(R.string.update_downloading_apk, updateDownloadProgress)
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary,
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        if (updateDownloadProgress in 1..99) {
                            LinearProgressIndicator(
                                progress = { updateDownloadProgress / 100f },
                                modifier = Modifier.fillMaxWidth(),
                            )
                        } else {
                            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                        }
                    }
                }
            },
            confirmButton = {
                if (hasDirectApk) {
                    TextButton(
                        enabled = !isDownloadingUpdate,
                        onClick = { onDownloadAndInstallUpdate(updateInfo) },
                    ) {
                        Text(stringResource(R.string.update_download_install))
                    }
                } else {
                    TextButton(
                        onClick = {
                            onOpenUpdateUrl(updateInfo.downloadUrl)
                            onDismissUpdateDialog()
                        },
                    ) {
                        Text(stringResource(R.string.download_apk))
                    }
                }
            },
            dismissButton = {
                Row {
                    if (hasDirectApk && !isDownloadingUpdate) {
                        TextButton(
                            onClick = {
                                onOpenUpdateUrl(updateInfo.downloadUrl)
                                onDismissUpdateDialog()
                            },
                        ) {
                            Text(stringResource(R.string.update_open_in_browser))
                        }
                    }
                    TextButton(
                        enabled = !isDownloadingUpdate,
                        onClick = onDismissUpdateDialog,
                    ) {
                        Text(stringResource(R.string.close))
                    }
                }
            },
        )
    }

    // Dialog Pemilihan Tema
    if (showThemeDialog) {
        AlertDialog(
            onDismissRequest = { showThemeDialog = false },
            title = { Text(stringResource(R.string.theme_title)) },
            text = {
                Column {
                    AppThemeMode.entries.forEach { mode ->
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    onThemeSelected(mode)
                                    showThemeDialog = false
                                }
                                .padding(vertical = 6.dp),
                        ) {
                            RadioButton(
                                selected = (currentTheme == mode),
                                onClick = {
                                    onThemeSelected(mode)
                                    showThemeDialog = false
                                },
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = mode.getLabel(),
                                style = MaterialTheme.typography.bodyLarge,
                            )
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showThemeDialog = false }) {
                    Text(stringResource(R.string.cancel))
                }
            },
        )
    }

    // Dialog Pemilihan Bahasa (Language Dialog)
    if (showLanguageDialog) {
        AlertDialog(
            onDismissRequest = { showLanguageDialog = false },
            title = { Text(stringResource(R.string.language_title)) },
            text = {
                Column {
                    AppLanguage.entries.forEach { lang ->
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    onLanguageSelected(lang)
                                    showLanguageDialog = false
                                }
                                .padding(vertical = 6.dp),
                        ) {
                            RadioButton(
                                selected = (currentLanguage == lang),
                                onClick = {
                                    onLanguageSelected(lang)
                                    showLanguageDialog = false
                                },
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = lang.getLabel(),
                                style = MaterialTheme.typography.bodyLarge,
                            )
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showLanguageDialog = false }) {
                    Text(stringResource(R.string.cancel))
                }
            },
        )
    }

    if (showSkipDurationDialog) {
        val standardOptions = listOf(5000L, 10000L, 15000L, 30000L)
        val isCustomSelected = playerSkipDurationMs !in standardOptions
        var showCustomInput by remember { mutableStateOf(isCustomSelected) }
        var customInputText by remember {
            mutableStateOf(if (isCustomSelected) (playerSkipDurationMs / 1000).toString() else "")
        }

        AlertDialog(
            onDismissRequest = { showSkipDurationDialog = false },
            title = { Text(stringResource(R.string.player_skip_duration_dialog_title)) },
            text = {
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    standardOptions.forEach { durationMs ->
                        val sec = (durationMs / 1000).toInt()
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    onPlayerSkipDurationChange(durationMs)
                                    showSkipDurationDialog = false
                                }
                                .padding(vertical = 6.dp),
                        ) {
                            RadioButton(
                                selected = (playerSkipDurationMs == durationMs && !showCustomInput),
                                onClick = {
                                    onPlayerSkipDurationChange(durationMs)
                                    showSkipDurationDialog = false
                                },
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = stringResource(R.string.player_skip_seconds_format, sec),
                                style = MaterialTheme.typography.bodyLarge,
                            )
                        }
                    }

                    // Opsi Kustom
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                showCustomInput = true
                                if (customInputText.isEmpty()) {
                                    customInputText = (playerSkipDurationMs / 1000).toString()
                                }
                            }
                            .padding(vertical = 6.dp),
                    ) {
                        RadioButton(
                            selected = isCustomSelected || showCustomInput,
                            onClick = {
                                showCustomInput = true
                                if (customInputText.isEmpty()) {
                                    customInputText = (playerSkipDurationMs / 1000).toString()
                                }
                            },
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = if (isCustomSelected && !showCustomInput) {
                                "${stringResource(R.string.player_skip_custom)} (${playerSkipDurationMs / 1000}s)"
                            } else {
                                stringResource(R.string.player_skip_custom)
                            },
                            style = MaterialTheme.typography.bodyLarge,
                        )
                    }

                    if (showCustomInput) {
                        Spacer(modifier = Modifier.height(8.dp))
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            OutlinedTextField(
                                value = customInputText,
                                onValueChange = { newText ->
                                    if (newText.all { it in '0'..'9' } && newText.length <= 3) {
                                        customInputText = newText
                                    }
                                },
                                label = { Text(stringResource(R.string.player_skip_custom_label)) },
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                modifier = Modifier.weight(1f),
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Button(
                                onClick = {
                                    val sec = customInputText.toLongOrNull() ?: 10L
                                    val validSec = sec.coerceIn(1L, 300L)
                                    onPlayerSkipDurationChange(validSec * 1000L)
                                    showSkipDurationDialog = false
                                },
                                enabled = customInputText.isNotBlank() && (customInputText.toLongOrNull() ?: 0L) > 0,
                            ) {
                                Text(stringResource(R.string.apply))
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showSkipDurationDialog = false }) {
                    Text(stringResource(R.string.cancel))
                }
            },
        )
    }

    if (showVideoResumeModeDialog) {
        val context = LocalContext.current
        val currentMode by remember {
            UserPreferencesRepository.observeVideoResumeMode(context)
        }.collectAsState()
        val modeOptions = listOf(
            Triple(VideoResumeMode.ASK_PILL, R.string.player_resume_mode_ask, R.string.player_resume_mode_ask_desc),
            Triple(VideoResumeMode.AUTO_RESUME, R.string.player_resume_mode_auto, R.string.player_resume_mode_auto_desc),
            Triple(VideoResumeMode.OFF, R.string.player_resume_mode_off, R.string.player_resume_mode_off_desc),
        )
        AlertDialog(
            onDismissRequest = { showVideoResumeModeDialog = false },
            title = { Text(stringResource(R.string.player_resume_mode_title)) },
            text = {
                Column(modifier = Modifier.fillMaxWidth()) {
                    modeOptions.forEach { (mode, titleRes, descRes) ->
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .clickable {
                                    UserPreferencesRepository.saveVideoResumeModeSync(context, mode)
                                    showVideoResumeModeDialog = false
                                }
                                .padding(vertical = 8.dp, horizontal = 4.dp),
                        ) {
                            RadioButton(
                                selected = currentMode == mode,
                                onClick = {
                                    UserPreferencesRepository.saveVideoResumeModeSync(context, mode)
                                    showVideoResumeModeDialog = false
                                },
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = stringResource(titleRes),
                                    style = MaterialTheme.typography.bodyLarge,
                                )
                                Text(
                                    text = stringResource(descRes),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showVideoResumeModeDialog = false }) {
                    Text(stringResource(R.string.cancel))
                }
            },
        )
    }

    if (showLivePhotoModeDialog) {
        val context = LocalContext.current
        val currentMode by remember {
            UserPreferencesRepository.observeLivePhotoDownloadMode(context)
        }.collectAsState()
        val modeOptions = listOf(
            Triple(LivePhotoDownloadMode.MOTION_PHOTO, R.string.live_photo_mode_motion, R.string.live_photo_mode_motion_desc),
            Triple(LivePhotoDownloadMode.VIDEO_ONLY, R.string.live_photo_mode_video, R.string.live_photo_mode_video_desc),
            Triple(LivePhotoDownloadMode.VIDEO_WITH_MUSIC, R.string.live_photo_mode_video_music, R.string.live_photo_mode_video_music_desc),
        )
        AlertDialog(
            onDismissRequest = { showLivePhotoModeDialog = false },
            title = { Text(stringResource(R.string.live_photo_mode_title)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    modeOptions.forEach { (mode, titleRes, descRes) ->
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .clickable {
                                    UserPreferencesRepository.saveLivePhotoDownloadModeSync(context, mode)
                                    showLivePhotoModeDialog = false
                                }
                                .padding(vertical = 8.dp, horizontal = 4.dp),
                        ) {
                            RadioButton(
                                selected = currentMode == mode,
                                onClick = {
                                    UserPreferencesRepository.saveLivePhotoDownloadModeSync(context, mode)
                                    showLivePhotoModeDialog = false
                                },
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = stringResource(titleRes),
                                    style = MaterialTheme.typography.bodyLarge,
                                )
                                Text(
                                    text = stringResource(descRes),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showLivePhotoModeDialog = false }) {
                    Text(stringResource(R.string.cancel))
                }
            },
        )
    }

    if (showSearchEngineDialog) {
        val context = LocalContext.current
        val currentEngine by remember {
            UserPreferencesRepository.observeBrowserSearchEngine(context)
        }.collectAsState()
        val engineDescriptions = mapOf(
            BrowserSearchEngine.DUCKDUCKGO to R.string.browser_search_engine_ddg_desc,
            BrowserSearchEngine.BRAVE to R.string.browser_search_engine_brave_desc,
            BrowserSearchEngine.STARTPAGE to R.string.browser_search_engine_startpage_desc,
            BrowserSearchEngine.BING to R.string.browser_search_engine_bing_desc,
            BrowserSearchEngine.GOOGLE to R.string.browser_search_engine_google_desc,
        )
        AlertDialog(
            onDismissRequest = { showSearchEngineDialog = false },
            title = { Text(stringResource(R.string.browser_search_engine_title)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    BrowserSearchEngine.entries.forEach { engine ->
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .clickable {
                                    UserPreferencesRepository.saveBrowserSearchEngineSync(context, engine)
                                    showSearchEngineDialog = false
                                }
                                .padding(vertical = 8.dp, horizontal = 4.dp),
                        ) {
                            RadioButton(
                                selected = currentEngine == engine,
                                onClick = {
                                    UserPreferencesRepository.saveBrowserSearchEngineSync(context, engine)
                                    showSearchEngineDialog = false
                                },
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = engine.displayName,
                                    style = MaterialTheme.typography.bodyLarge,
                                )
                                engineDescriptions[engine]?.let { descRes ->
                                    Text(
                                        text = stringResource(descRes),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showSearchEngineDialog = false }) {
                    Text(stringResource(R.string.cancel))
                }
            },
        )
    }

    // Dialog Konfirmasi Hapus Semua Riwayat
    if (showClearHistoryDialog) {
        AlertDialog(
            onDismissRequest = { showClearHistoryDialog = false },
            title = { Text(stringResource(R.string.clear_history_dialog_title)) },
            text = { Text(stringResource(R.string.clear_history_dialog_msg)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        onClearAllHistory()
                        showClearHistoryDialog = false
                    },
                ) {
                    Text(
                        text = stringResource(R.string.clear_history),
                        color = MaterialTheme.colorScheme.error,
                        fontWeight = FontWeight.Bold,
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = { showClearHistoryDialog = false }) {
                    Text(stringResource(R.string.cancel))
                }
            },
        )
    }

    // Dialog DNS-over-HTTPS (DoH)
    if (showDohDialog) {
        var selectedMode by remember { mutableStateOf(networkConfig.dohMode) }
        var customUrlInput by remember { mutableStateOf(networkConfig.customDohUrl) }

        AlertDialog(
            onDismissRequest = { showDohDialog = false },
            title = { Text(stringResource(R.string.doh_title)) },
            text = {
                Column {
                    Text(
                        text = stringResource(R.string.doh_desc),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                    DohMode.entries.forEach { mode ->
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { selectedMode = mode }
                                .padding(vertical = 4.dp),
                        ) {
                            RadioButton(
                                selected = selectedMode == mode,
                                onClick = { selectedMode = mode },
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            val modeLabel = if (mode == DohMode.CUSTOM) stringResource(R.string.doh_custom_label) else mode.displayName
                            Text(text = modeLabel, style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                    if (selectedMode == DohMode.CUSTOM) {
                        Spacer(modifier = Modifier.height(8.dp))
                        OutlinedTextField(
                            value = customUrlInput,
                            onValueChange = { customUrlInput = it },
                            label = { Text(stringResource(R.string.doh_custom_label)) },
                            placeholder = { Text(stringResource(R.string.custom_doh_hint)) },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        onUpdateNetworkConfig(
                            networkConfig.copy(
                                dohMode = selectedMode,
                                customDohUrl = customUrlInput.trim(),
                            )
                        )
                        showDohDialog = false
                    }
                ) {
                    Text(stringResource(R.string.action_save))
                }
            },
            dismissButton = {
                TextButton(onClick = { showDohDialog = false }) {
                    Text(stringResource(R.string.cancel))
                }
            }
        )
    }

    // Dialog Konfigurasi Proxy (HTTP / SOCKS5 / Tor / Orbot)
    if (showProxyDialog) {
        var selectedType by remember { mutableStateOf(networkConfig.proxyType) }
        var hostInput by remember { mutableStateOf(networkConfig.proxyHost) }
        var portInput by remember { mutableStateOf(networkConfig.proxyPort.toString()) }
        var authEnabled by remember { mutableStateOf(networkConfig.proxyAuthEnabled) }
        var usernameInput by remember { mutableStateOf(networkConfig.proxyUsername) }
        var passwordInput by remember { mutableStateOf(networkConfig.proxyPassword) }

        AlertDialog(
            onDismissRequest = { showProxyDialog = false },
            title = { Text(stringResource(R.string.proxy_title)) },
            text = {
                LazyColumn(modifier = Modifier.fillMaxWidth()) {
                    item {
                        Text(
                            text = stringResource(R.string.proxy_desc),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                    }
                    item {
                        AppProxyType.entries.forEach { type ->
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { selectedType = type }
                                    .padding(vertical = 4.dp),
                            ) {
                                RadioButton(
                                    selected = selectedType == type,
                                    onClick = { selectedType = type },
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(text = type.displayName, style = MaterialTheme.typography.bodyMedium)
                            }
                        }
                    }
                    item {
                        Spacer(modifier = Modifier.height(6.dp))
                        FilledTonalButton(
                            onClick = {
                                selectedType = AppProxyType.SOCKS5
                                hostInput = "127.0.0.1"
                                portInput = "9050"
                                authEnabled = false
                            },
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(stringResource(R.string.proxy_preset_orbot), style = MaterialTheme.typography.labelMedium)
                        }
                        Spacer(modifier = Modifier.height(10.dp))
                    }
                    if (selectedType != AppProxyType.NONE) {
                        item {
                            OutlinedTextField(
                                value = hostInput,
                                onValueChange = { hostInput = it },
                                label = { Text(stringResource(R.string.proxy_host_label)) },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth(),
                            )
                            Spacer(modifier = Modifier.height(8.dp))
                            OutlinedTextField(
                                value = portInput,
                                onValueChange = { portInput = it.filter { ch -> ch.isDigit() } },
                                label = { Text(stringResource(R.string.proxy_port_label)) },
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                modifier = Modifier.fillMaxWidth(),
                            )
                            Spacer(modifier = Modifier.height(8.dp))
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { authEnabled = !authEnabled },
                            ) {
                                Checkbox(checked = authEnabled, onCheckedChange = { authEnabled = it })
                                Spacer(modifier = Modifier.width(4.dp))
                                Text(text = stringResource(R.string.proxy_auth_label), style = MaterialTheme.typography.bodyMedium)
                            }
                        }
                        if (authEnabled) {
                            item {
                                Spacer(modifier = Modifier.height(4.dp))
                                OutlinedTextField(
                                    value = usernameInput,
                                    onValueChange = { usernameInput = it },
                                    label = { Text(stringResource(R.string.proxy_username_label)) },
                                    singleLine = true,
                                    modifier = Modifier.fillMaxWidth(),
                                )
                                Spacer(modifier = Modifier.height(8.dp))
                                OutlinedTextField(
                                    value = passwordInput,
                                    onValueChange = { passwordInput = it },
                                    label = { Text(stringResource(R.string.proxy_password_label)) },
                                    singleLine = true,
                                    visualTransformation = PasswordVisualTransformation(),
                                    modifier = Modifier.fillMaxWidth(),
                                )
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val portNum = portInput.toIntOrNull() ?: 9050
                        onUpdateNetworkConfig(
                            networkConfig.copy(
                                proxyType = selectedType,
                                proxyHost = hostInput.trim().ifBlank { "127.0.0.1" },
                                proxyPort = portNum,
                                proxyAuthEnabled = authEnabled,
                                proxyUsername = usernameInput.trim(),
                                proxyPassword = passwordInput,
                            )
                        )
                        showProxyDialog = false
                    }
                ) {
                    Text(stringResource(R.string.action_save))
                }
            },
            dismissButton = {
                TextButton(onClick = { showProxyDialog = false }) {
                    Text(stringResource(R.string.cancel))
                }
            }
        )
    }

    // Dialog Speed Limiter
    if (showSpeedLimitDialog) {
        SpeedLimitDialog(
            currentSpeedLimitBytesPerSec = networkConfig.speedLimitBytesPerSec,
            onDismiss = { showSpeedLimitDialog = false },
            onConfirm = { finalSpeedBytes ->
                onSpeedLimitSelected(finalSpeedBytes)
                showSpeedLimitDialog = false
            },
        )
    }

    // Dialog Batas Unduhan Simultan (Max Concurrent Downloads)
    if (showMaxConcurrentDialog) {
        MaxConcurrentDownloadsDialog(
            currentMaxConcurrent = maxConcurrentDownloads,
            onDismiss = { showMaxConcurrentDialog = false },
            onConfirm = { selectedConcurrent ->
                onMaxConcurrentSelected(selectedConcurrent)
                showMaxConcurrentDialog = false
            },
        )
    }

    // Dialog Pilihan Jumlah Koneksi Jalur Unduhan (Download Threads)
    if (showDownloadThreadsDialog) {
        DownloadThreadsDialog(
            currentThreads = downloadThreads,
            onDismiss = { showDownloadThreadsDialog = false },
            onConfirm = { selectedThreads ->
                onDownloadThreadsSelected(selectedThreads)
                showDownloadThreadsDialog = false
            },
        )
    }

    // Dialog Pemilihan Pola Penamaan Berkas
    if (showFileNamingDialog) {
        FileNamingDialog(
            currentTemplate = fileNameTemplate,
            onDismiss = { showFileNamingDialog = false },
            onConfirm = { selectedTemplate ->
                onFileNameTemplateSelected(selectedTemplate)
                showFileNamingDialog = false
            },
        )
    }

    // Dialog Konfigurasi Instance Fallback YouTube (Cobalt & Invidious)
    if (showYoutubeFallbackDialog) {
        YouTubeFallbackDialog(
            currentCobaltUrl = networkConfig.customCobaltUrl,
            currentCobaltApiKey = networkConfig.customCobaltApiKey,
            currentInvidiousUrl = networkConfig.customInvidiousUrl,
            onDismiss = { showYoutubeFallbackDialog = false },
            onConfirm = { cobaltUrl, cobaltApiKey, invidiousUrl ->
                onUpdateNetworkConfig(
                    networkConfig.copy(
                        customCobaltUrl = cobaltUrl,
                        customCobaltApiKey = cobaltApiKey,
                        customInvidiousUrl = invidiousUrl,
                    )
                )
                showYoutubeFallbackDialog = false
            },
        )
    }
}

@Composable
private fun SectionHeader(
    title: String,
    modifier: Modifier = Modifier,
) {
    Text(
        text = title,
        style = MaterialTheme.typography.titleSmall,
        fontWeight = FontWeight.Bold,
        color = MaterialTheme.colorScheme.primary,
        modifier = modifier.padding(horizontal = 16.dp, vertical = 8.dp),
    )
}

private data class AccountCookieUiSpec(
    val platformId: String,
    val titleRes: Int,
    val connectedRes: Int,
    val disconnectedRes: Int,
    val fallbackConnected: Boolean = false,
)

@Composable
private fun AccountCookieItem(
    title: String,
    isConnected: Boolean,
    connectedText: String,
    disconnectedText: String,
    onLoginClick: () -> Unit,
    onImportCookiesClick: () -> Unit,
    onLogoutClick: () -> Unit,
) {
    ListItem(
        headlineContent = { Text(title) },
        supportingContent = {
            Column(modifier = Modifier.padding(top = 4.dp)) {
                Text(
                    text = if (isConnected) connectedText else disconnectedText,
                    style = MaterialTheme.typography.bodyMedium,
                )
                Spacer(modifier = Modifier.height(10.dp))
                if (isConnected) {
                    TextButton(
                        onClick = onLogoutClick,
                        colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                    ) {
                        Text(stringResource(R.string.action_logout))
                    }
                } else {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        FilledTonalButton(onClick = onLoginClick) {
                            Text(stringResource(R.string.action_login_web))
                        }
                        OutlinedButton(onClick = onImportCookiesClick) {
                            Text(stringResource(R.string.action_import_cookies))
                        }
                    }
                }
            }
        },
        leadingContent = {
            Icon(
                imageVector = Icons.Outlined.Lock,
                contentDescription = null,
                tint = if (isConnected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
            )
        },
    )
}

@Preview(showBackground = true)
@Composable
private fun SettingsScreenPreview() {
    SuzuDownloaderTheme {
        SettingsScreen()
    }
}
