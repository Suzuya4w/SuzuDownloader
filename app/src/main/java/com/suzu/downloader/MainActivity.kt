package com.suzu.downloader

import android.Manifest
import android.app.Activity
import android.app.LocaleManager
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.AssetManager
import android.content.res.Configuration
import android.content.res.Resources
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.LocaleList
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.fragment.app.FragmentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivityResultRegistryOwner
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.ActivityResultRegistryOwner
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.viewmodel.compose.viewModel
import com.suzu.downloader.data.model.AppLanguage
import com.suzu.downloader.data.model.AppThemeMode
import com.suzu.downloader.data.model.DownloadHistoryItem
import com.suzu.downloader.data.model.MediaTypeCategory
import com.suzu.downloader.data.model.mediaTypeCategory
import com.suzu.downloader.data.preferences.UserPreferencesRepository
import com.suzu.downloader.downloader.DownloadFormatUtils
import com.suzu.downloader.ui.screens.HomeScreen
import com.suzu.downloader.ui.screens.HomeUiEvent
import com.suzu.downloader.ui.screens.HomeViewModel
import com.suzu.downloader.ui.screens.SettingsScreen
import com.suzu.downloader.ui.screens.SettingsUiEvent
import com.suzu.downloader.ui.screens.SettingsViewModel
import com.suzu.downloader.ui.theme.SuzuDownloaderTheme
import com.suzu.downloader.ui.util.LocaleHelper
import com.suzu.downloader.ui.viewer.MediaViewerActivity
import com.suzu.downloader.service.StandbyService
import java.io.File

enum class Screen {
    HOME,
    SETTINGS,
}

class MainActivity : FragmentActivity() {

    override fun attachBaseContext(newBase: Context) {
        val appLanguage = UserPreferencesRepository.getAppLanguageSync(newBase)
        val context = LocaleHelper.applyLocale(newBase, appLanguage)
        super.attachBaseContext(context)
    }

    override fun applyOverrideConfiguration(overrideConfiguration: Configuration?) {
        if (overrideConfiguration != null) {
            val appLanguage = UserPreferencesRepository.getAppLanguageSync(this)
            if (appLanguage != AppLanguage.SYSTEM) {
                val locale = LocaleHelper.getLocale(appLanguage)
                overrideConfiguration.setLocale(locale)
                overrideConfiguration.setLayoutDirection(locale)
            }
        }
        super.applyOverrideConfiguration(overrideConfiguration)
    }

    private var lastCheckedClipboardText: String? = null
    private val _clipboardDetectedUrl = kotlinx.coroutines.flow.MutableStateFlow<String?>(null)
    val clipboardDetectedUrl: kotlinx.coroutines.flow.StateFlow<String?> = _clipboardDetectedUrl

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) {
            checkClipboardForUrl()
        }
    }

    private fun checkClipboardForUrl() {
        if (!UserPreferencesRepository.isAutoDetectClipboardSync(this)) return
        try {
            val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as? android.content.ClipboardManager ?: return
            if (!clipboard.hasPrimaryClip()) return
            val clipData = clipboard.primaryClip ?: return
            if (clipData.itemCount > 0) {
                val text = clipData.getItemAt(0).coerceToText(this)?.toString()?.trim()
                if (!text.isNullOrBlank() && text != lastCheckedClipboardText) {
                    val extracted = com.suzu.downloader.util.UrlExtractor.extractUrls(text)
                    if (extracted.isNotEmpty()) {
                        lastCheckedClipboardText = text
                        _clipboardDetectedUrl.value = extracted.first()
                    }
                }
            }
        } catch (_: Exception) {}
    }

    fun clearClipboardDetectedUrl() {
        _clipboardDetectedUrl.value = null
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            MainApp()
        }
    }
}

@Composable
fun MainApp(
    homeViewModel: HomeViewModel = viewModel(factory = HomeViewModel.Factory),
    settingsViewModel: SettingsViewModel = viewModel(factory = SettingsViewModel.Factory),
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var currentScreen by rememberSaveable { mutableStateOf(Screen.HOME) }

    val homeUiState by homeViewModel.uiState.collectAsState()
    val settingsUiState by settingsViewModel.uiState.collectAsState()

    // 1. Permintaan Izin Runtime Storage & Notifikasi agar file unduhan lama
    //    dari instalasi sebelumnya (sebelum uninstall) terbaca kembali secara otomatis.
    val permissionsToRequest = remember {
        val perms = mutableListOf<String>()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            perms.add(Manifest.permission.READ_MEDIA_VIDEO)
            perms.add(Manifest.permission.READ_MEDIA_IMAGES)
            perms.add(Manifest.permission.READ_MEDIA_AUDIO)
            perms.add(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            perms.add(Manifest.permission.READ_EXTERNAL_STORAGE)
        }
        perms.toTypedArray()
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { permissions ->
        // Segera pulihkan dan sinkronkan riwayat dengan penyimpanan saat izin telah diberikan
        val storageGranted = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            permissions[Manifest.permission.READ_MEDIA_VIDEO] == true ||
            permissions[Manifest.permission.READ_MEDIA_IMAGES] == true ||
            permissions[Manifest.permission.READ_MEDIA_AUDIO] == true ||
            permissions[Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED] == true
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            permissions[Manifest.permission.READ_MEDIA_VIDEO] == true ||
            permissions[Manifest.permission.READ_MEDIA_IMAGES] == true ||
            permissions[Manifest.permission.READ_MEDIA_AUDIO] == true
        } else {
            permissions[Manifest.permission.READ_EXTERNAL_STORAGE] == true
        }
        homeViewModel.onStoragePermissionStateChanged(
            forceRestoreIfGranted = storageGranted || permissions.values.any { it }
        )
    }

    val openFolderLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree()
    ) { uri ->
        if (uri != null) {
            val takeFlags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
            try {
                context.contentResolver.takePersistableUriPermission(uri, takeFlags)
            } catch (_: Exception) {}
            settingsViewModel.setCustomDownloadFolder(uri.toString())
        }
    }

    val instagramLoginLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            val cookies = result.data?.getStringExtra(com.suzu.downloader.ui.auth.LoginActivity.EXTRA_COOKIES)
            val platform = result.data?.getStringExtra(com.suzu.downloader.ui.auth.LoginActivity.EXTRA_PLATFORM) ?: "Instagram"
            if (!cookies.isNullOrBlank()) {
                settingsViewModel.onCookiesReceived(platform, cookies)
            }
        }
    }

    val importCookiesLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            try {
                context.contentResolver.openInputStream(uri)?.use { stream ->
                    val content = stream.bufferedReader().readText()
                    settingsViewModel.importCookiesFromContent(content, "Instagram")
                }
            } catch (e: Exception) {
                Toast.makeText(context, "Gagal membaca file: ${e.message}", Toast.LENGTH_SHORT).show()
            }
        }
    }

    val backupLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        uri?.let { settingsViewModel.backupHistory(it) }
    }

    val restoreLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        uri?.let { settingsViewModel.restoreHistory(it) }
    }

    var pendingDeleteIds by remember { mutableStateOf<List<Long>>(emptyList()) }
    var pendingDeleteIsMultiple by remember { mutableStateOf(false) }

    val deletePermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartIntentSenderForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            val ids = pendingDeleteIds
            val isMult = pendingDeleteIsMultiple
            pendingDeleteIds = emptyList()
            pendingDeleteIsMultiple = false
            homeViewModel.confirmDeleteAfterPermission(ids, isMult)
        } else {
            pendingDeleteIds = emptyList()
            pendingDeleteIsMultiple = false
            val locContext = LocaleHelper.getLocalizedContext(context)
            Toast.makeText(context, locContext.getString(R.string.delete_permission_denied), Toast.LENGTH_SHORT).show()
        }
    }

    LaunchedEffect(Unit) {
        val hasMissingPermission = permissionsToRequest.any { perm ->
            ContextCompat.checkSelfPermission(context, perm) != PackageManager.PERMISSION_GRANTED
        }
        if (hasMissingPermission) {
            permissionLauncher.launch(permissionsToRequest)
        } else {
            homeViewModel.onStoragePermissionStateChanged(forceRestoreIfGranted = false)
        }
    }

    // Selalu sinkronkan riwayat setiap kali aplikasi kembali aktif ke layar depan (ON_RESUME)
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                homeViewModel.onStoragePermissionStateChanged(forceRestoreIfGranted = false)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    // Handle one-shot events from HomeViewModel
    LaunchedEffect(homeViewModel) {
        homeViewModel.uiEvent.collect { event ->
            when (event) {
                is HomeUiEvent.ShowToast -> {
                    Toast.makeText(context, event.message, Toast.LENGTH_SHORT).show()
                }
                is HomeUiEvent.OpenMedia -> {
                    openMediaItem(context, event.item)
                }
                is HomeUiEvent.RequestDeletePermission -> {
                    pendingDeleteIds = event.itemIds
                    pendingDeleteIsMultiple = event.isMultiple
                    try {
                        val request = IntentSenderRequest.Builder(event.intentSender).build()
                        deletePermissionLauncher.launch(request)
                    } catch (_: Exception) {
                        pendingDeleteIds = emptyList()
                    }
                }
                else -> {}
            }
        }
    }

    // Handle one-shot events from SettingsViewModel
    LaunchedEffect(settingsViewModel) {
        settingsViewModel.uiEvent.collect { event ->
            when (event) {
                is SettingsUiEvent.ShowToast -> {
                    Toast.makeText(context, event.message, Toast.LENGTH_SHORT).show()
                }
                is SettingsUiEvent.ShowToastRes -> {
                    val locContext = LocaleHelper.getLocalizedContext(context)
                    val msg = if (event.formatArgs.isEmpty()) {
                        locContext.getString(event.resId)
                    } else {
                        locContext.getString(event.resId, *event.formatArgs.toTypedArray())
                    }
                    Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    // Mengaktifkan atau menonaktifkan StandbyService sesuai preferensi pengguna
    LaunchedEffect(settingsUiState.standbyNotificationEnabled) {
        if (settingsUiState.standbyNotificationEnabled) {
            StandbyService.start(context)
        } else {
            StandbyService.stop(context)
        }
    }

    LaunchedEffect(currentScreen) {
        if (currentScreen == Screen.SETTINGS) {
            settingsViewModel.refreshCacheSize()
        }
    }

    val currentLocale = remember(settingsUiState.appLanguage) {
        LocaleHelper.getLocale(settingsUiState.appLanguage)
    }

    val currentConfig = LocalConfiguration.current
    val localizedConfiguration = remember(currentConfig, currentLocale) {
        Configuration(currentConfig).apply {
            setLocale(currentLocale)
            setLayoutDirection(currentLocale)
        }
    }

    val localizedContext = remember(context, currentLocale) {
        val config = Configuration(context.resources.configuration).apply {
            setLocale(currentLocale)
            setLayoutDirection(currentLocale)
        }
        val configContext = context.createConfigurationContext(config)
        object : ContextWrapper(context) {
            override fun getResources(): Resources = configContext.resources
            override fun getAssets(): AssetManager = configContext.assets
        }
    }

    val activityResultRegistryOwner = LocalActivityResultRegistryOwner.current
        ?: (context as? ActivityResultRegistryOwner)

    val isDark = when (settingsUiState.themeMode) {
        AppThemeMode.SYSTEM -> isSystemInDarkTheme()
        AppThemeMode.LIGHT -> false
        AppThemeMode.DARK -> true
    }

    val localProviders = remember(localizedConfiguration, localizedContext, activityResultRegistryOwner) {
        buildList {
            add(LocalConfiguration provides localizedConfiguration)
            add(LocalContext provides localizedContext)
            if (activityResultRegistryOwner != null) {
                add(LocalActivityResultRegistryOwner provides activityResultRegistryOwner)
            }
        }.toTypedArray()
    }

    CompositionLocalProvider(*localProviders) {
        SuzuDownloaderTheme(darkTheme = isDark) {
            val backgroundColor = MaterialTheme.colorScheme.background
            val view = LocalView.current
            if (!view.isInEditMode) {
                SideEffect {
                    val window = (view.context as? Activity)?.window
                    window?.decorView?.setBackgroundColor(backgroundColor.toArgb())
                }
            }

            Box(
                modifier = Modifier.fillMaxSize(),
            ) {
                val activeDownloads by homeViewModel.activeDownloads.collectAsState()
                val homeViewMode by homeViewModel.viewMode.collectAsState()
                val homeSortMode by homeViewModel.sortMode.collectAsState()
                val previewMediaItem by homeViewModel.previewMediaItem.collectAsState()
                val unifiedPreviewState by homeViewModel.unifiedPreviewState.collectAsState()
                val isExtracting by homeViewModel.isExtracting.collectAsState()
                val vaultItems by homeViewModel.vaultItems.collectAsState()
                val storagePermissionEpoch by homeViewModel.storagePermissionEpoch.collectAsState()

                HomeScreen(
                    modifier = Modifier.fillMaxSize(),
                    uiState = homeUiState,
                    activeDownloads = activeDownloads,
                    viewMode = homeViewMode,
                    sortMode = homeSortMode,
                    thumbnailReloadKey = storagePermissionEpoch,
                    previewMediaItem = previewMediaItem,
                    isExtracting = isExtracting,
                    vaultItems = vaultItems,
                    onToggleSaveToVault = homeViewModel::toggleSaveToVault,
                    onExportFromVault = homeViewModel::exportFromVaultToGallery,
                    onMoveToVault = homeViewModel::moveToVault,
                    onDeleteVaultItem = homeViewModel::deleteVaultItem,
                    onDismissPreview = homeViewModel::dismissPreview,
                    onFormatSelected = { media, option ->
                        homeViewModel.confirmFormatDownload(media, option)
                    },
                    onDownloadAllCarousel = { media ->
                        homeViewModel.confirmDownloadAllCarousel(media)
                    },
                    unifiedPreviewState = unifiedPreviewState,
                    onDismissUnifiedPreview = homeViewModel::dismissUnifiedPreview,
                    onConfirmUnifiedDownload = homeViewModel::confirmUnifiedDownloadNow,
                    onConfirmUnifiedSchedule = homeViewModel::confirmUnifiedSchedule,
                    onTogglePreviewSelect = homeViewModel::togglePreviewItemSelection,
                    onSelectPreviewFormat = homeViewModel::selectPreviewItemFormat,
                    onPreparePreview = homeViewModel::preparePreview,
                    onToggleViewMode = homeViewModel::toggleViewMode,
                    onSortModeChange = homeViewModel::setSortMode,
                    onNavigateToSettings = { currentScreen = Screen.SETTINGS },
                    onDownloadUrl = homeViewModel::downloadUrl,
                    onDownloadBatch = homeViewModel::downloadBatchUrls,
                    onScheduleDownload = homeViewModel::scheduleDownload,
                    onPauseDownload = homeViewModel::pauseDownload,
                    onResumeDownload = homeViewModel::resumeDownload,
                    onCancelDownload = homeViewModel::cancelActiveTask,
                    onMoveQueueUp = homeViewModel::moveQueuedTaskUp,
                    onMoveQueueDown = homeViewModel::moveQueuedTaskDown,
                    onSetQueuePosition = homeViewModel::moveQueuedTaskToPosition,
                    onRetryDownload = homeViewModel::retryDownload,
                    onHistoryItemClick = homeViewModel::onHistoryItemClick,
                    onDeleteItem = { item, deletePhysical ->
                        homeViewModel.deleteHistory(item.id, deletePhysical, item.mediaUri, item.fileName)
                    },
                    onBulkDelete = { items, deletePhysical ->
                        homeViewModel.deleteMultipleHistory(items, deletePhysical)
                    },
                    onShareItem = { item ->
                        shareMediaItem(context, item)
                    },
                    onOpenExternal = { item ->
                        openInExternalApp(context, item)
                    },
                )

                AnimatedVisibility(
                    visible = currentScreen == Screen.SETTINGS,
                    enter = slideInHorizontally(
                        initialOffsetX = { fullWidth -> fullWidth },
                        animationSpec = tween(durationMillis = 280, easing = FastOutSlowInEasing),
                    ),
                    exit = slideOutHorizontally(
                        targetOffsetX = { fullWidth -> fullWidth },
                        animationSpec = tween(durationMillis = 250, easing = FastOutSlowInEasing),
                    ),
                ) {
                    BackHandler {
                        currentScreen = Screen.HOME
                    }

                    Surface(
                        modifier = Modifier.fillMaxSize(),
                        shadowElevation = 8.dp,
                        color = backgroundColor,
                    ) {
                        SettingsScreen(
                            modifier = Modifier.fillMaxSize(),
                            standbyNotificationEnabled = settingsUiState.standbyNotificationEnabled,
                            autoDetectClipboardEnabled = settingsUiState.autoDetectClipboardEnabled,
                            downloadOnlyWifi = settingsUiState.downloadOnlyWifi,
                            maxConcurrentDownloads = settingsUiState.maxConcurrentDownloads,
                            downloadThreads = settingsUiState.downloadThreads,
                            currentTheme = settingsUiState.themeMode,
                            currentLanguage = settingsUiState.appLanguage,
                            customDownloadFolderUri = settingsUiState.customDownloadFolderUri,
                            customDownloadFolderLabel = settingsUiState.customDownloadFolderLabel,
                            isCheckingUpdate = settingsUiState.isCheckingUpdate,
                            updateInfo = settingsUiState.updateInfo,
                            onNavigateBack = { currentScreen = Screen.HOME },
                            onStandbyNotificationToggle = settingsViewModel::setStandbyNotificationEnabled,
                            onAutoDetectClipboardToggle = settingsViewModel::setAutoDetectClipboardEnabled,
                            onDownloadOnlyWifiToggle = settingsViewModel::setDownloadOnlyWifi,
                            onMaxConcurrentSelected = settingsViewModel::setMaxConcurrentDownloads,
                            onDownloadThreadsSelected = settingsViewModel::setDownloadThreads,
                            onRequestSelectFolder = {
                                openFolderLauncher.launch(null)
                            },
                            onResetCustomFolder = {
                                settingsUiState.customDownloadFolderUri?.let { oldUriStr ->
                                    try {
                                        val oldUri = Uri.parse(oldUriStr)
                                        val takeFlags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                                        context.contentResolver.releasePersistableUriPermission(oldUri, takeFlags)
                                    } catch (_: Exception) {}
                                }
                                settingsViewModel.setCustomDownloadFolder(null)
                            },
                            onThemeSelected = settingsViewModel::setThemeMode,
                            onLanguageSelected = { lang ->
                                // 1. Simpan segera secara sinkron sebelum proses recreate
                                UserPreferencesRepository.saveAppLanguageSync(context, lang)
                                settingsViewModel.setAppLanguage(lang)
                                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                    val localeManager = context.getSystemService(Context.LOCALE_SERVICE) as? LocaleManager
                                    val targetLocales = if (lang == AppLanguage.SYSTEM) {
                                        LocaleList.getEmptyLocaleList()
                                    } else {
                                        LocaleList.forLanguageTags(lang.code)
                                    }
                                    localeManager?.applicationLocales = targetLocales
                                }
                                if (settingsUiState.standbyNotificationEnabled) {
                                    StandbyService.start(context)
                                }
                                (context as? android.app.Activity)?.recreate()
                            },
                            onCheckForUpdates = settingsViewModel::checkForUpdates,
                            onDismissUpdateDialog = settingsViewModel::dismissUpdateDialog,
                            stagingCacheBytes = settingsUiState.stagingCacheBytes,
                            onClearStagingCache = settingsViewModel::clearStagingCache,
                            onScanAndRestoreDownloads = settingsViewModel::scanAndRestoreDownloads,
                            onClearAllHistory = settingsViewModel::clearAllHistory,
                            isInstagramLoggedIn = settingsUiState.isInstagramLoggedIn,
                            onInstagramLoginClick = {
                                instagramLoginLauncher.launch(
                                    com.suzu.downloader.ui.auth.LoginActivity.createIntent(context, "Instagram")
                                )
                            },
                            onImportCookiesClick = {
                                importCookiesLauncher.launch(arrayOf("text/plain", "*/*"))
                            },
                            onInstagramLogoutClick = settingsViewModel::logoutInstagram,
                            networkConfig = settingsUiState.networkConfig,
                            onUpdateNetworkConfig = settingsViewModel::setNetworkConfig,
                            onSpeedLimitSelected = settingsViewModel::setSpeedLimit,
                            groupByPlatform = settingsUiState.groupByPlatform,
                            onGroupByPlatformToggle = settingsViewModel::setGroupByPlatform,
                            fileNameTemplate = settingsUiState.fileNameTemplate,
                            onFileNameTemplateSelected = settingsViewModel::setFileNameTemplate,
                            experimentalDualNetwork = settingsUiState.experimentalDualNetwork,
                            onExperimentalDualNetworkToggle = settingsViewModel::setExperimentalDualNetwork,
                            isUpdatingAdblock = settingsUiState.isUpdatingAdblock,
                            lastAdblockUpdateTimestamp = settingsUiState.lastAdblockUpdateTimestamp,
                            onUpdateAdblockFilters = settingsViewModel::updateAdblockFilters,
                            playerSkipDurationMs = settingsUiState.playerSkipDurationMs,
                            onPlayerSkipDurationChange = settingsViewModel::setPlayerSkipDurationMs,
                            onBackupHistory = {
                                val timeStamp = java.text.SimpleDateFormat("yyyyMMdd_HHmmss", java.util.Locale.US).format(java.util.Date())
                                backupLauncher.launch("SuzuDownloader_Backup_$timeStamp.json")
                            },
                            onRestoreHistory = {
                                restoreLauncher.launch(arrayOf("application/json", "text/*", "*/*"))
                            },
                            onOpenUpdateUrl = { url ->
                                try {
                                    val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url))
                                    intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                    context.startActivity(intent)
                                } catch (_: Exception) {
                                    val locContext = LocaleHelper.getLocalizedContext(context)
                                    Toast.makeText(
                                        context,
                                        locContext.getString(R.string.opening_update_url, url),
                                        Toast.LENGTH_SHORT
                                    ).show()
                                }
                            },
                        )
                    }
                }

                // Smart Clipboard Prompt (Section 5.3)
                val activity = context as? MainActivity
                val detectedClipboardUrl by activity?.clipboardDetectedUrl?.collectAsState() ?: remember { mutableStateOf(null) }

                if (!detectedClipboardUrl.isNullOrBlank()) {
                    val detectedUrl = detectedClipboardUrl!!
                    val platformName = remember(detectedUrl) {
                        com.suzu.downloader.scraper.PlatformDetector.detectPlatform(detectedUrl).displayName
                    }
                    androidx.compose.material3.AlertDialog(
                        onDismissRequest = { activity?.clearClipboardDetectedUrl() },
                        title = { androidx.compose.material3.Text(stringResource(R.string.smart_clipboard_title)) },
                        text = { androidx.compose.material3.Text(stringResource(R.string.smart_clipboard_desc, platformName)) },
                        confirmButton = {
                            androidx.compose.material3.TextButton(
                                onClick = {
                                    activity?.clearClipboardDetectedUrl()
                                    homeViewModel.downloadUrl(detectedUrl)
                                }
                            ) {
                                androidx.compose.material3.Text(stringResource(R.string.smart_clipboard_download))
                            }
                        },
                        dismissButton = {
                            androidx.compose.material3.TextButton(
                                onClick = { activity?.clearClipboardDetectedUrl() }
                            ) {
                                androidx.compose.material3.Text(stringResource(R.string.smart_clipboard_ignore))
                            }
                        }
                    )
                }
            }
        }
    }
}

private fun openMediaItem(context: Context, item: DownloadHistoryItem) {
    val category = item.mediaTypeCategory
    if (item.isVideo || category == MediaTypeCategory.IMAGE || category == MediaTypeCategory.AUDIO) {
        MediaViewerActivity.start(context, item)
    } else {
        openInExternalApp(context, item)
    }
}

private fun openInExternalApp(context: Context, item: DownloadHistoryItem) {
    val locContext = LocaleHelper.getLocalizedContext(context)
    val uriString = item.mediaUri
    if (!uriString.isNullOrBlank()) {
        try {
            val rawUri = Uri.parse(uriString)
            val uri = if (rawUri.scheme.equals("file", ignoreCase = true)) {
                val file = File(rawUri.path.orEmpty())
                if (file.exists()) {
                    FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
                } else rawUri
            } else rawUri

            val mimeType = DownloadFormatUtils.resolveMimeType(item.fileName, item.isVideo)
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, mimeType)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
        } catch (e: Exception) {
            Toast.makeText(
                context,
                locContext.getString(R.string.opening_file, item.fileName),
                Toast.LENGTH_SHORT
            ).show()
        }
    } else {
        Toast.makeText(
            context,
            locContext.getString(R.string.opening_file, item.fileName),
            Toast.LENGTH_SHORT
        ).show()
    }
}

private fun shareMediaItem(context: Context, item: DownloadHistoryItem) {
    val uriString = item.mediaUri
    if (!uriString.isNullOrBlank()) {
        try {
            val rawUri = Uri.parse(uriString)
            val uri = if (rawUri.scheme.equals("file", ignoreCase = true)) {
                val file = File(rawUri.path.orEmpty())
                if (file.exists()) {
                    FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
                } else rawUri
            } else rawUri

            val mimeType = DownloadFormatUtils.resolveMimeType(item.fileName, item.isVideo)
            val intent = Intent(Intent.ACTION_SEND).apply {
                type = mimeType
                putExtra(Intent.EXTRA_STREAM, uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            val locContext = LocaleHelper.getLocalizedContext(context)
            context.startActivity(Intent.createChooser(intent, locContext.getString(R.string.share_media)).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            })
        } catch (_: Exception) {
        }
    }
}
