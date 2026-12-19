package com.suzu.downloader

import android.Manifest
import android.app.Activity
import android.app.LocaleManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.Rect
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.LocaleList
import android.util.Rational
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
import androidx.compose.foundation.background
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.suzu.downloader.data.backup.BrowserBookmarkBackupManager
import com.suzu.downloader.data.backup.MusicPlaylistBackupManager
import com.suzu.downloader.data.model.AppLanguage
import com.suzu.downloader.data.model.AppThemeMode
import com.suzu.downloader.data.model.DownloadHistoryItem
import com.suzu.downloader.data.model.MediaTypeCategory
import com.suzu.downloader.data.model.mediaTypeCategory
import com.suzu.downloader.data.network.DualNetworkDataSourceFactory
import com.suzu.downloader.data.preferences.UserPreferencesRepository
import com.suzu.downloader.data.repository.StreamPlaylistRepository
import com.suzu.downloader.downloader.DownloadFormatUtils
import com.suzu.downloader.sniffer.SniffedMediaItem
import com.suzu.downloader.ui.components.SignatureIntroOverlay
import com.suzu.downloader.ui.screens.HomeScreen
import com.suzu.downloader.ui.screens.HomeUiEvent
import com.suzu.downloader.ui.screens.HomeUiState
import com.suzu.downloader.ui.screens.HomeViewModel
import com.suzu.downloader.ui.screens.MusicHubScreen
import com.suzu.downloader.ui.screens.SettingsScreen
import com.suzu.downloader.ui.screens.SettingsUiEvent
import com.suzu.downloader.ui.screens.SettingsViewModel
import com.suzu.downloader.ui.theme.SuzuDownloaderTheme
import com.suzu.downloader.ui.util.LocaleHelper
import com.suzu.downloader.ui.viewer.MediaSlide
import com.suzu.downloader.ui.viewer.MediaViewerActivity
import com.suzu.downloader.ui.viewer.MediaViewerHelper
import com.suzu.downloader.ui.viewer.MediaViewerScreen
import com.suzu.downloader.ui.viewer.PiPResumeStore
import com.suzu.downloader.ui.viewer.ViewerSession
import com.suzu.downloader.ui.viewer.findMainActivity
import com.suzu.downloader.service.StandbyService
import com.suzu.downloader.util.StoragePermissionHelper
import kotlinx.coroutines.launch
import java.io.File

enum class Screen {
    HOME,
    MUSIC_HUB,
    SETTINGS,
}

class MainActivity : FragmentActivity() {

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(LocaleHelper.wrapBaseContext(newBase))
    }

    override fun applyOverrideConfiguration(overrideConfiguration: Configuration?) {
        LocaleHelper.applyOverrideLocale(this, overrideConfiguration)
        super.applyOverrideConfiguration(overrideConfiguration)
    }

    private var lastCheckedClipboardText: String? = null
    private val _clipboardDetectedUrl = kotlinx.coroutines.flow.MutableStateFlow<String?>(null)
    val clipboardDetectedUrl: kotlinx.coroutines.flow.StateFlow<String?> = _clipboardDetectedUrl

    var activeViewerSession by mutableStateOf<ViewerSession?>(null)
        private set
    var isInPiPMode by mutableStateOf(false)
        private set
    var isViewerVideoSlide by mutableStateOf(false)
        private set
    private var allowAutoEnterPiP by mutableStateOf(false)
    private var pipAspectRatio by mutableStateOf(Rational(16, 9))
    private var pipSourceRect by mutableStateOf<Rect?>(null)
    var isVaultSheetVisible by mutableStateOf(false)
    var isNavigatingAwayFromViewer = false
    var pendingBatteryOptimizationPrompt by mutableStateOf(false)

    private fun handleBatteryOptimizationIntent(incomingIntent: Intent?) {
        if (incomingIntent?.getBooleanExtra(
                com.suzu.downloader.service.PlaybackService.EXTRA_REQUEST_BATTERY_OPTIMIZATION,
                false,
            ) == true
        ) {
            incomingIntent.removeExtra(
                com.suzu.downloader.service.PlaybackService.EXTRA_REQUEST_BATTERY_OPTIMIZATION
            )
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as? android.app.NotificationManager
            nm?.cancel(com.suzu.downloader.service.PlaybackService.BATTERY_WARNING_NOTIFICATION_ID)
            pendingBatteryOptimizationPrompt = true
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleBatteryOptimizationIntent(intent)
    }
    private var wasInPiP = false
    private var latestViewerSlideIndex = 0
    private var latestViewerPositionMs = 0L

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) {
            if (activeViewerSession == null) {
                checkClipboardForUrl()
            } else if (isViewerVideoSlide && !isInPiPMode) {
                MediaViewerHelper.applyImmersiveSystemBars(this, immersive = true)
            }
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

    fun openHistoryItemInViewer(item: DownloadHistoryItem) {
        val itemIsVault = item.isVault || MediaViewerHelper.isVaultUri(this, item.mediaUri)
        val baseSlide = MediaSlide(
            id = item.id,
            fileName = item.fileName,
            mediaUri = item.mediaUri.orEmpty(),
            isVideo = item.isVideo,
            thumbnailUri = item.thumbnailUri,
            platform = item.platform.displayName,
            sourceUrl = item.sourceUrl,
            timestamp = item.timestamp,
            fileSize = item.totalBytes,
            isVault = itemIsVault,
        )
        startInAppViewerSession(
            ViewerSession(
                slides = listOf(baseSlide),
                initialIndex = 0,
                isStreaming = false,
                isVault = itemIsVault,
            )
        )
        lifecycleScope.launch {
            val resolved = MediaViewerHelper.resolveSiblingSlidesForHistoryItem(
                appContext = applicationContext,
                itemId = item.id,
                fileName = item.fileName,
                isVideo = item.isVideo,
                sourceUrl = item.sourceUrl,
                isVault = itemIsVault,
            )
            val current = activeViewerSession
            if (resolved != null && current != null && current.slides.size == 1 && current.slides.first().id == item.id) {
                activeViewerSession = current.copy(
                    slides = resolved.first,
                    initialIndex = resolved.second,
                )
            }
        }
    }

    fun openOnlineStreamInViewer(item: SniffedMediaItem) {
        val streamUrl = item.effectiveMediaUrl
        val hMap = DualNetworkDataSourceFactory.parseHeadersJson(item.headersJson)
        val headersMap = if (hMap.isNotEmpty()) mapOf(streamUrl to hMap) else emptyMap()
        val slide = MediaSlide(
            id = item.id.hashCode().toLong(),
            fileName = item.title,
            mediaUri = streamUrl,
            isVideo = item.isVideo,
            thumbnailUri = item.thumbnailUri,
            platform = item.displayExt,
            sourceUrl = item.pageUrl,
            timestamp = item.timestamp,
            fileSize = item.sizeBytes ?: 0L,
        )
        startInAppViewerSession(
            ViewerSession(
                slides = listOf(slide),
                initialIndex = 0,
                isStreaming = true,
                headersMap = headersMap,
            )
        )
    }

    fun openPlaylistInViewer(initialIndex: Int = 0) {
        val playlist = StreamPlaylistRepository.getPlaylist()
        openOnlineStreamPlaylistInViewer(playlist, initialIndex)
    }

    fun openOnlineStreamPlaylistInViewer(
        items: List<SniffedMediaItem>,
        initialIndex: Int = 0,
    ) {
        if (items.isEmpty()) return
        val headersMap = mutableMapOf<String, Map<String, String>>()
        val slideList = items.map { sniffed ->
            val streamUrl = sniffed.effectiveMediaUrl
            val hMap = DualNetworkDataSourceFactory.parseHeadersJson(sniffed.headersJson)
            if (hMap.isNotEmpty()) {
                headersMap[streamUrl] = hMap
            }
            MediaSlide(
                id = sniffed.id.hashCode().toLong(),
                fileName = sniffed.title,
                mediaUri = streamUrl,
                isVideo = sniffed.isVideo,
                thumbnailUri = sniffed.thumbnailUri,
                platform = sniffed.displayExt,
                sourceUrl = sniffed.pageUrl,
                timestamp = sniffed.timestamp,
                fileSize = sniffed.sizeBytes ?: 0L,
            )
        }
        startInAppViewerSession(
            ViewerSession(
                slides = slideList,
                initialIndex = initialIndex.coerceIn(0, (slideList.size - 1).coerceAtLeast(0)),
                isStreaming = true,
                headersMap = headersMap,
            )
        )
    }

    fun openLocalPlaylistInViewer(slides: List<MediaSlide>, initialIndex: Int = 0) {
        if (slides.isEmpty()) return
        val safeIdx = initialIndex.coerceIn(0, slides.lastIndex)
        startInAppViewerSession(
            ViewerSession(
                slides = slides,
                initialIndex = safeIdx,
                isStreaming = false,
                isVault = slides.any { it.isVault },
            )
        )
    }

    fun openExternalInViewer(uri: Uri) {
        val (slide, isStreaming) = MediaViewerHelper.buildExternalSlide(this, uri)
        val uriIsVault = MediaViewerHelper.isVaultUri(this, uri.toString())
        startInAppViewerSession(
            ViewerSession(
                slides = listOf(slide.copy(isVault = uriIsVault)),
                initialIndex = 0,
                isStreaming = isStreaming,
                isVault = uriIsVault,
            )
        )
    }

    private fun startInAppViewerSession(session: ViewerSession) {
        PiPResumeStore.pendingRestoreSession = null
        wasInPiP = false
        isNavigatingAwayFromViewer = false
        latestViewerSlideIndex = session.initialIndex
        latestViewerPositionMs = session.initialPositionMs
        isViewerVideoSlide = session.activeSlide?.isVideo == true
        activeViewerSession = session
    }

    fun updateViewerPlaybackSnapshot(slideIndex: Int, positionMs: Long) {
        latestViewerSlideIndex = slideIndex
        latestViewerPositionMs = positionMs
    }

    fun updateViewerActiveSlideIsVideo(isVideo: Boolean) {
        isViewerVideoSlide = isVideo
    }

    fun updateViewerPiPConfig(autoEnter: Boolean, aspectRatio: Rational, sourceRect: Rect?) {
        allowAutoEnterPiP = autoEnter
        pipAspectRatio = aspectRatio
        pipSourceRect = sourceRect
        MediaViewerHelper.updatePiPParams(
            activity = this,
            autoEnterEnabled = autoEnter && !isInPiPMode,
            aspectRatio = aspectRatio,
            sourceRectHint = sourceRect,
        )
    }

    fun requestViewerPiP() {
        if (isViewerVideoSlide) {
            MediaViewerHelper.enterPiP(
                activity = this,
                aspectRatio = pipAspectRatio,
                sourceRectHint = pipSourceRect,
                autoEnterEnabled = allowAutoEnterPiP,
            )
        }
    }

    fun updateViewerSlideAfterRename(itemId: Long, newFileName: String, newMediaUri: String) {
        val currentSession = activeViewerSession ?: return
        if (currentSession.slides.none { it.id == itemId }) return
        activeViewerSession = currentSession.copy(
            slides = currentSession.slides.map { slide ->
                if (slide.id == itemId) {
                    val updatedThumb = if (!slide.thumbnailUri.isNullOrBlank() &&
                        !slide.thumbnailUri.startsWith("http://", ignoreCase = true) &&
                        !slide.thumbnailUri.startsWith("https://", ignoreCase = true)
                    ) {
                        newMediaUri
                    } else {
                        slide.thumbnailUri
                    }
                    slide.copy(
                        fileName = newFileName,
                        mediaUri = newMediaUri,
                        thumbnailUri = updatedThumb,
                    )
                } else {
                    slide
                }
            }
        )
    }

    fun closeInAppViewer() {
        PiPResumeStore.pendingRestoreSession = null
        wasInPiP = false
        isNavigatingAwayFromViewer = false
        isViewerVideoSlide = false
        allowAutoEnterPiP = false
        pipSourceRect = null
        MediaViewerHelper.updatePiPParams(this, autoEnterEnabled = false)
        activeViewerSession = null
    }

    private fun buildPiPSnapshotSession(): ViewerSession? {
        val current = activeViewerSession ?: return null
        return current.copy(
            initialIndex = latestViewerSlideIndex.coerceIn(0, (current.slides.size - 1).coerceAtLeast(0)),
            initialPositionMs = latestViewerPositionMs.coerceAtLeast(0L),
            initialPlayWhenReady = false,
        )
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        MediaViewerHelper.configureDisplayCutout(this)
        handleBatteryOptimizationIntent(intent)

        // Pulihkan sesi tontonan jika OS menghancurkan Activity saat jendela PiP ditutup
        val pendingRestore = PiPResumeStore.pendingRestoreSession
        if (savedInstanceState == null && pendingRestore != null) {
            PiPResumeStore.pendingRestoreSession = null
            startInAppViewerSession(pendingRestore)
        }

        setContent {
            MainApp()
        }
    }

    override fun onResume() {
        super.onResume()
        isNavigatingAwayFromViewer = false
        com.suzu.downloader.util.MusicSearchHelper.stopActiveSession()
        com.suzu.downloader.service.PlaybackService.setSearchingMusicMode(false)
        wasInPiP = false
        if (activeViewerSession != null) {
            PiPResumeStore.pendingRestoreSession = null
            if (isViewerVideoSlide && !isInPiPMode) {
                MediaViewerHelper.applyImmersiveSystemBars(this, immersive = true)
            }
        } else {
            val pendingRestore = PiPResumeStore.pendingRestoreSession
            if (pendingRestore != null) {
                PiPResumeStore.pendingRestoreSession = null
                startInAppViewerSession(pendingRestore)
            }
        }
    }

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        if (activeViewerSession != null && isViewerVideoSlide && allowAutoEnterPiP && !isNavigatingAwayFromViewer &&
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
        ) {
            wasInPiP = true
            PiPResumeStore.pendingRestoreSession = buildPiPSnapshotSession()
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) {
                MediaViewerHelper.enterPiP(this, pipAspectRatio, pipSourceRect)
            }
        }
    }

    override fun onPictureInPictureModeChanged(
        isInPictureInPictureMode: Boolean,
        newConfig: Configuration
    ) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        isInPiPMode = isInPictureInPictureMode
        if (isInPictureInPictureMode) {
            wasInPiP = true
        }
        MediaViewerHelper.updatePiPParams(
            activity = this,
            autoEnterEnabled = activeViewerSession != null && allowAutoEnterPiP && !isInPictureInPictureMode,
            aspectRatio = pipAspectRatio,
            sourceRectHint = pipSourceRect,
        )
        if (activeViewerSession != null) {
            MediaViewerHelper.applyImmersiveSystemBars(
                activity = this,
                immersive = isViewerVideoSlide && !isInPictureInPictureMode,
            )
        }
    }

    override fun onDestroy() {
        if (!isChangingConfigurations) {
            if (isFinishing) {
                com.suzu.downloader.service.PlaybackService.stopPlayback(this)
            }
            if (activeViewerSession != null && wasInPiP) {
                PiPResumeStore.pendingRestoreSession = buildPiPSnapshotSession()
            } else {
                PiPResumeStore.pendingRestoreSession = null
            }
        }
        super.onDestroy()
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
    var musicHubInitialTab by rememberSaveable { mutableStateOf(0) }
    var musicHubInitialSeed by rememberSaveable { mutableStateOf<String?>(null) }

    val homeUiState by homeViewModel.uiState.collectAsState()
    val settingsUiState by settingsViewModel.uiState.collectAsState()

    val activity = context.findMainActivity()
    val viewerSession = activity?.activeViewerSession
    val launchAction = activity?.intent?.action
    val isNormalMainLaunch = launchAction == null || launchAction == Intent.ACTION_MAIN
    var showSignatureIntro by rememberSaveable {
        mutableStateOf(
            isNormalMainLaunch &&
                viewerSession == null &&
                !UserPreferencesRepository.hasSeenSignatureIntroSync(context)
        )
    }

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

    fun triggerMusicAutoRestoreIfEligible() {
        lifecycleOwner.lifecycleScope.launch {
            val summary = MusicPlaylistBackupManager.autoRestoreOnFreshInstallIfEnabled(context)
            if (summary != null && (summary.playlistsImported > 0 || summary.likedSongsAdded > 0)) {
                Toast.makeText(
                    context,
                    context.getString(
                        R.string.music_auto_restore_success_toast,
                        summary.playlistsImported,
                        summary.likedSongsAdded,
                    ),
                    Toast.LENGTH_LONG,
                ).show()
            }
            val restoredBookmarks = BrowserBookmarkBackupManager.autoRestoreOnFreshInstallIfEnabled(context)
            if (restoredBookmarks > 0) {
                Toast.makeText(
                    context,
                    context.getString(
                        R.string.browser_bookmark_auto_restore_success_toast,
                        restoredBookmarks,
                    ),
                    Toast.LENGTH_SHORT,
                ).show()
            }
        }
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
        if (storageGranted) {
            triggerMusicAutoRestoreIfEligible()
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            permissions[Manifest.permission.POST_NOTIFICATIONS] == true &&
            settingsUiState.standbyNotificationEnabled
        ) {
            StandbyService.start(context)
        }
    }

    val openFolderLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree()
    ) { uri ->
        if (uri != null) {
            val takeFlags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
            try {
                context.contentResolver.takePersistableUriPermission(uri, takeFlags)
            } catch (_: Exception) {}
            UserPreferencesRepository.saveCustomDownloadFolderUriSync(context, uri.toString())
            settingsViewModel.setCustomDownloadFolder(uri.toString())
            triggerMusicAutoRestoreIfEligible()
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

    var pendingCookieImportPlatform by remember {
        mutableStateOf(com.suzu.downloader.data.repository.CookieStorageRepository.PLATFORM_INSTAGRAM)
    }

    val importCookiesLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            try {
                context.contentResolver.openInputStream(uri)?.use { stream ->
                    val content = stream.bufferedReader().readText()
                    settingsViewModel.importCookiesFromContent(content, pendingCookieImportPlatform)
                }
            } catch (e: Exception) {
                val locContext = LocaleHelper.getLocalizedContext(context)
                Toast.makeText(
                    context,
                    locContext.getString(R.string.error_read_file, e.message ?: ""),
                    Toast.LENGTH_SHORT,
                ).show()
            }
        }
    }

    var pendingBackupSelection by remember {
        mutableStateOf(com.suzu.downloader.data.backup.HistoryBackupManager.BackupSelection())
    }
    var pendingRestoreSelection by remember {
        mutableStateOf(com.suzu.downloader.data.backup.HistoryBackupManager.BackupSelection())
    }

    val backupLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        uri?.let { settingsViewModel.backupHistory(it, pendingBackupSelection) }
    }

    val restoreLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        uri?.let { settingsViewModel.restoreHistory(it, pendingRestoreSelection) }
    }

    var pendingDeleteIds by remember { mutableStateOf<List<Long>>(emptyList()) }
    var pendingDeleteIsMultiple by remember { mutableStateOf(false) }

    var pendingRenameItemId by remember { mutableStateOf<Long?>(null) }
    var pendingRenameFileName by remember { mutableStateOf<String?>(null) }
    var pendingUpdateApkPath by rememberSaveable { mutableStateOf<String?>(null) }
    var showBatteryKilledDialog by rememberSaveable { mutableStateOf(false) }

    val hasPendingBatteryPrompt = activity?.pendingBatteryOptimizationPrompt == true
    LaunchedEffect(hasPendingBatteryPrompt) {
        if (hasPendingBatteryPrompt) {
            activity?.pendingBatteryOptimizationPrompt = false
            com.suzu.downloader.util.BatteryOptimizationHelper.requestIgnoreBatteryOptimization(context)
        }
    }

    LaunchedEffect(showSignatureIntro) {
        if (showSignatureIntro) return@LaunchedEffect
        val wasInterrupted = UserPreferencesRepository.wasMusicPlayingUninterruptedSync(context)
        if (wasInterrupted) {
            UserPreferencesRepository.setMusicWasPlayingUninterruptedSync(context, false)
            val isStillPlaying = com.suzu.downloader.service.PlaybackService.activePlayer?.isPlaying == true
            if (!isStillPlaying &&
                com.suzu.downloader.util.BatteryOptimizationHelper.isBatteryOptimized(context)
            ) {
                showBatteryKilledDialog = true
            }
        }
    }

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

    val renamePermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartIntentSenderForResult()
    ) { result ->
        val targetId = pendingRenameItemId
        val targetName = pendingRenameFileName
        pendingRenameItemId = null
        pendingRenameFileName = null
        if (result.resultCode == Activity.RESULT_OK && targetId != null && !targetName.isNullOrBlank()) {
            homeViewModel.retryRenameAfterPermission(targetId, targetName)
        } else if (result.resultCode != Activity.RESULT_OK) {
            val locContext = LocaleHelper.getLocalizedContext(context)
            Toast.makeText(context, locContext.getString(R.string.rename_permission_denied), Toast.LENGTH_SHORT).show()
        }
    }

    LaunchedEffect(showSignatureIntro) {
        if (showSignatureIntro) return@LaunchedEffect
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
                if (StoragePermissionHelper.hasAllFilesAccess()) {
                    triggerMusicAutoRestoreIfEligible()
                }
                val queuedApkPath = pendingUpdateApkPath
                if (!queuedApkPath.isNullOrBlank()) {
                    val canInstall = Build.VERSION.SDK_INT < Build.VERSION_CODES.O ||
                        context.packageManager.canRequestPackageInstalls()
                    if (canInstall) {
                        pendingUpdateApkPath = null
                        val apkFile = File(queuedApkPath)
                        if (apkFile.exists()) {
                            com.suzu.downloader.data.network.UpdateChecker.installApk(context, apkFile)
                        }
                    }
                }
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
                is HomeUiEvent.RequestRenamePermission -> {
                    pendingRenameItemId = event.itemId
                    pendingRenameFileName = event.newFileName
                    try {
                        activity?.isNavigatingAwayFromViewer = true
                        val request = IntentSenderRequest.Builder(event.intentSender).build()
                        renamePermissionLauncher.launch(request)
                    } catch (_: Exception) {
                        activity?.isNavigatingAwayFromViewer = false
                        pendingRenameItemId = null
                        pendingRenameFileName = null
                    }
                }
                is HomeUiEvent.MediaRenamed -> {
                    activity?.updateViewerSlideAfterRename(
                        itemId = event.itemId,
                        newFileName = event.newFileName,
                        newMediaUri = event.newMediaUri,
                    )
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
                is SettingsUiEvent.InstallUpdateApk -> {
                    val installed = com.suzu.downloader.data.network.UpdateChecker.installApk(
                        context,
                        File(event.apkPath),
                    )
                    if (!installed) {
                        pendingUpdateApkPath = event.apkPath
                        val locContext = LocaleHelper.getLocalizedContext(context)
                        Toast.makeText(
                            context,
                            locContext.getString(R.string.update_install_permission_required),
                            Toast.LENGTH_LONG,
                        ).show()
                    } else {
                        pendingUpdateApkPath = null
                    }
                }
                is SettingsUiEvent.OpenExternalUrl -> {
                    try {
                        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(event.url))
                        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        context.startActivity(intent)
                    } catch (_: Exception) {
                        val locContext = LocaleHelper.getLocalizedContext(context)
                        Toast.makeText(
                            context,
                            locContext.getString(R.string.opening_update_url, event.url),
                            Toast.LENGTH_SHORT,
                        ).show()
                    }
                }
            }
        }
    }

    // Mengaktifkan atau menonaktifkan StandbyService sesuai preferensi pengguna dan izin notifikasi
    LaunchedEffect(settingsUiState.standbyNotificationEnabled) {
        val hasNotifPermission = Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
        if (settingsUiState.standbyNotificationEnabled && hasNotifPermission) {
            StandbyService.start(context)
        } else if (!settingsUiState.standbyNotificationEnabled) {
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
        LocaleHelper.createLocalizedContextWrapper(context, currentLocale)
    }

    val activityResultRegistryOwner = LocalActivityResultRegistryOwner.current
        ?: (context as? ActivityResultRegistryOwner)

    val isDark = when (settingsUiState.themeMode) {
        AppThemeMode.SYSTEM -> isSystemInDarkTheme()
        AppThemeMode.LIGHT -> false
        AppThemeMode.DARK -> true
    }

    LaunchedEffect(settingsUiState.themeMode) {
        UserPreferencesRepository.saveThemeModeSync(context, settingsUiState.themeMode)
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
            val isInPiPMode = activity?.isInPiPMode == true
            val isViewerVideoSlide = activity?.isViewerVideoSlide == true

            val backgroundColor = MaterialTheme.colorScheme.background
            val view = LocalView.current
            if (!view.isInEditMode) {
                SideEffect {
                    val window = (view.context as? Activity)?.window
                    window?.decorView?.setBackgroundColor(
                        if (viewerSession != null || showSignatureIntro) {
                            android.graphics.Color.BLACK
                        } else {
                            backgroundColor.toArgb()
                        }
                    )
                }
                LaunchedEffect(viewerSession, isViewerVideoSlide, isInPiPMode, isDark, showSignatureIntro) {
                    if (activity != null) {
                        val immersive = viewerSession != null && isViewerVideoSlide && !isInPiPMode
                        val lightSystemIcons = viewerSession == null && !isDark && !showSignatureIntro
                        MediaViewerHelper.applyImmersiveSystemBars(
                            activity = activity,
                            immersive = immersive,
                            lightSystemIconsWhenShown = lightSystemIcons,
                        )
                    }
                }
                val isVaultSheetVisible = activity?.isVaultSheetVisible == true
                LaunchedEffect(viewerSession, isVaultSheetVisible) {
                    if (activity != null) {
                        val shouldSecure = isVaultSheetVisible || (viewerSession?.isSecureSession == true)
                        MediaViewerHelper.setSecureWindow(activity.window, shouldSecure)
                    }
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
                    isForegroundScreen = currentScreen == Screen.HOME && viewerSession == null,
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
                    onOpenMusicHub = { initialTab, initialSeed ->
                        musicHubInitialTab = initialTab
                        musicHubInitialSeed = initialSeed
                        currentScreen = Screen.MUSIC_HUB
                    },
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
                    onRenameItem = { item, newName ->
                        homeViewModel.renameHistoryItem(item.id, newName)
                    },
                )

                AnimatedVisibility(
                    visible = currentScreen == Screen.MUSIC_HUB,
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
                        val historyForMusic = (homeUiState as? HomeUiState.Success)?.history.orEmpty()
                        MusicHubScreen(
                            localHistory = historyForMusic,
                            isForegroundScreen = currentScreen == Screen.MUSIC_HUB && viewerSession == null,
                            initialTab = musicHubInitialTab,
                            initialRadioSeed = musicHubInitialSeed,
                            onConsumeInitialSeed = { musicHubInitialSeed = null },
                            onDownloadSingleAudio = { audioUrl, _ ->
                                homeViewModel.downloadUrl(audioUrl, isAudioOnly = true)
                            },
                            onDownloadBatchAudio = { urls ->
                                homeViewModel.downloadBatchUrls(urls, isAudioOnly = true)
                            },
                            onNavigateBack = { currentScreen = Screen.HOME },
                        )
                    }
                }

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
                            isDownloadingUpdate = settingsUiState.isDownloadingUpdate,
                            updateDownloadProgress = settingsUiState.updateDownloadProgress,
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
                                val hasNotifPermission = Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
                                    ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
                                if (settingsUiState.standbyNotificationEnabled && hasNotifPermission) {
                                    StandbyService.start(context)
                                }
                                (context as? android.app.Activity)?.recreate()
                            },
                            onCheckForUpdates = settingsViewModel::checkForUpdates,
                            onDismissUpdateDialog = settingsViewModel::dismissUpdateDialog,
                            onDownloadAndInstallUpdate = settingsViewModel::downloadAndInstallUpdate,
                            stagingCacheBytes = settingsUiState.stagingCacheBytes,
                            onClearStagingCache = settingsViewModel::clearStagingCache,
                            onScanAndRestoreDownloads = settingsViewModel::scanAndRestoreDownloads,
                            onClearAllHistory = settingsViewModel::clearAllHistory,
                            isInstagramLoggedIn = settingsUiState.isInstagramLoggedIn,
                            isYouTubeLoggedIn = settingsUiState.isYouTubeLoggedIn,
                            isRedditLoggedIn = settingsUiState.isRedditLoggedIn,
                            platformCookieStates = settingsUiState.platformCookieStates,
                            onPlatformLoginClick = { platform, loginUrl ->
                                instagramLoginLauncher.launch(
                                    com.suzu.downloader.ui.auth.LoginActivity.createIntent(
                                        context = context,
                                        platform = platform,
                                        loginUrl = loginUrl,
                                        themeMode = settingsUiState.themeMode,
                                        appLanguage = settingsUiState.appLanguage,
                                    )
                                )
                            },
                            onImportCookiesClick = { platform ->
                                pendingCookieImportPlatform = platform
                                importCookiesLauncher.launch(arrayOf("text/plain", "*/*"))
                            },
                            onPlatformLogoutClick = settingsViewModel::logoutPlatform,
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
                            onBackupHistory = { selection ->
                                pendingBackupSelection = selection
                                val timeStamp = java.text.SimpleDateFormat("yyyyMMdd_HHmmss", java.util.Locale.US).format(java.util.Date())
                                backupLauncher.launch("SuzuDownloader_FullBackup_$timeStamp.json")
                            },
                            onRestoreHistory = { selection ->
                                pendingRestoreSelection = selection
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

                // In-App Media Viewer Overlay (menjalankan pemutar langsung di Root Activity agar PiP tidak memisah ke task baru)
                if (viewerSession != null) {
                    BackHandler {
                        activity.closeInAppViewer()
                    }
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(Color.Black)
                            // Pasang node pointerInput tanpa consume() agar touch tidak tembus ke layar di belakang
                            // tanpa membatalkan gesture drag/slop di dalam MediaViewerScreen.
                            .pointerInput(Unit) {},
                    ) {
                        MediaViewerScreen(
                            slides = viewerSession.slides,
                            initialIndex = viewerSession.initialIndex,
                            isInPiP = isInPiPMode,
                            onBackPressed = { activity.closeInAppViewer() },
                            onPipRequested = {
                                activity.requestViewerPiP()
                            },
                            onOpenExternal = { slide ->
                                MediaViewerHelper.openInExternalApp(
                                    activity = activity,
                                    slide = slide,
                                    isStreamingActive = viewerSession.isStreaming,
                                    streamHeadersMap = viewerSession.headersMap,
                                    onNavigatingAway = { activity.isNavigatingAwayFromViewer = it },
                                )
                            },
                            onShare = { slide ->
                                MediaViewerHelper.shareMedia(
                                    activity = activity,
                                    slide = slide,
                                    isStreamingActive = viewerSession.isStreaming,
                                    onNavigatingAway = { activity.isNavigatingAwayFromViewer = it },
                                )
                            },
                            onOpenSourceUrl = { url ->
                                MediaViewerHelper.openSourceUrl(activity, url) {
                                    activity.isNavigatingAwayFromViewer = it
                                }
                            },
                            onOpenExternalUrl = { url ->
                                MediaViewerHelper.openExternalUrl(activity, url) {
                                    activity.isNavigatingAwayFromViewer = it
                                }
                            },
                            onRenameSlide = { slide, newName ->
                                homeViewModel.renameHistoryItem(slide.id, newName)
                            },
                            isStreaming = viewerSession.isStreaming,
                            headersMap = viewerSession.headersMap,
                            initialPositionMs = viewerSession.initialPositionMs,
                            initialPlayWhenReady = viewerSession.initialPlayWhenReady,
                            onPlaybackSnapshot = { slideIdx, posMs ->
                                activity.updateViewerPlaybackSnapshot(slideIdx, posMs)
                            },
                            onActiveSlideIsVideoChanged = { isVideo ->
                                activity.updateViewerActiveSlideIsVideo(isVideo)
                            },
                            onPiPConfigChanged = { autoEnter, aspectRatio, sourceRect ->
                                activity.updateViewerPiPConfig(autoEnter, aspectRatio, sourceRect)
                            },
                            onNavigatingAway = { activity.isNavigatingAwayFromViewer = it },
                        )
                    }
                }

                // Smart Clipboard Prompt (Section 5.3)
                val detectedClipboardUrl by activity?.clipboardDetectedUrl?.collectAsState() ?: remember { mutableStateOf(null) }

                if (!detectedClipboardUrl.isNullOrBlank() && viewerSession == null && !showSignatureIntro) {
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

                if (showBatteryKilledDialog && viewerSession == null && !showSignatureIntro) {
                    androidx.compose.material3.AlertDialog(
                        onDismissRequest = { showBatteryKilledDialog = false },
                        title = { androidx.compose.material3.Text(stringResource(R.string.battery_killed_dialog_title)) },
                        text = { androidx.compose.material3.Text(stringResource(R.string.battery_killed_dialog_desc)) },
                        confirmButton = {
                            androidx.compose.material3.TextButton(
                                onClick = {
                                    showBatteryKilledDialog = false
                                    com.suzu.downloader.util.BatteryOptimizationHelper
                                        .requestIgnoreBatteryOptimization(context)
                                }
                            ) {
                                androidx.compose.material3.Text(stringResource(R.string.battery_optimization_music_action))
                            }
                        },
                        dismissButton = {
                            androidx.compose.material3.TextButton(
                                onClick = { showBatteryKilledDialog = false }
                            ) {
                                androidx.compose.material3.Text(stringResource(R.string.battery_killed_dialog_later))
                            }
                        }
                    )
                }

                if (showSignatureIntro && viewerSession == null) {
                    SignatureIntroOverlay(
                        onFinished = {
                            UserPreferencesRepository.markSignatureIntroSeenSync(context)
                            showSignatureIntro = false
                        },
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
