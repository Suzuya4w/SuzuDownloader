package com.suzu.downloader.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitVerticalTouchSlopOrCancellation
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.gestures.verticalDrag
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.PlaylistAdd
import androidx.compose.material.icons.automirrored.filled.PlaylistPlay
import androidx.compose.material.icons.filled.Album
import androidx.compose.material.icons.filled.Audiotrack
import androidx.compose.material.icons.filled.Backup
import androidx.compose.material.icons.filled.Bedtime
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.BookmarkAdd
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.CenterFocusStrong
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.DragHandle
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.FileOpen
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material.icons.filled.UploadFile
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Lyrics
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.OndemandVideo
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Radio
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Repeat
import androidx.compose.material.icons.filled.RepeatOne
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import com.suzu.downloader.util.BatteryOptimizationHelper
import androidx.compose.ui.res.painterResource
import androidx.compose.material.icons.filled.Warning
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.suzu.downloader.R
import com.suzu.downloader.data.local.entity.DownloadHistoryEntity
import com.suzu.downloader.data.model.AudioQueueItem
import com.suzu.downloader.data.model.AudioStreamStats
import com.suzu.downloader.data.model.DownloadHistoryItem
import com.suzu.downloader.data.model.MusicAlbumDetail
import com.suzu.downloader.data.model.MusicAlbumResult
import com.suzu.downloader.data.model.MusicArtistLink
import com.suzu.downloader.data.model.MusicArtistProfile
import com.suzu.downloader.data.model.MusicArtistResult
import com.suzu.downloader.data.model.MusicSearchResult
import com.suzu.downloader.data.model.RadioMood
import com.suzu.downloader.data.backup.MusicPlaylistBackupManager
import com.suzu.downloader.data.model.SavedMusicPlaylist
import com.suzu.downloader.data.model.SupportedPlatform
import com.suzu.downloader.data.model.stripLeadingArtistFromTitle
import com.suzu.downloader.data.preferences.MusicPlayerStyle
import com.suzu.downloader.data.preferences.MusicVisualPerformanceMode
import com.suzu.downloader.data.preferences.UserPreferencesRepository
import com.suzu.downloader.data.repository.MusicRadioRepository
import com.suzu.downloader.downloader.DownloadFormatUtils
import com.suzu.downloader.music.MusicSearchClient
import com.suzu.downloader.music.MusicSearchMode
import com.suzu.downloader.music.SmartRadioEngine
import com.suzu.downloader.scraper.PlatformDetector
import com.suzu.downloader.scraper.TikTokScraper
import com.suzu.downloader.scraper.YouTubeScraper
import com.suzu.downloader.service.AudioPlaybackState
import com.suzu.downloader.service.AudioEffectsController
import com.suzu.downloader.service.AudioRepeatMode
import com.suzu.downloader.service.PlaybackService
import com.suzu.downloader.ui.components.AudioEqualizerBottomSheet
import com.suzu.downloader.ui.components.AudioMixerBottomSheet
import com.suzu.downloader.ui.components.DynamicIslandPlayerContainer
import com.suzu.downloader.ui.components.MusicDrawableCache
import com.suzu.downloader.ui.components.MusicSearchHeadsetWarningDialog
import com.suzu.downloader.ui.components.MusicVisualPerformanceModeDialog
import com.suzu.downloader.ui.components.SleekMusicSeekBar
import com.suzu.downloader.ui.components.SleepTimerBottomSheet
import com.suzu.downloader.ui.components.TrackLyricsPanel
import com.suzu.downloader.ui.components.formatSleepTimerCountdown
import com.suzu.downloader.ui.components.musicVisualPerformanceModeLabel
import com.suzu.downloader.ui.components.rememberSynchronizedDiscAngle
import com.suzu.downloader.util.DevicePerformanceUtils
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.sin
import com.suzu.downloader.ui.screens.music.AlbumDetailSection
import com.suzu.downloader.ui.screens.music.ArtistProfileSection
import com.suzu.downloader.ui.screens.music.ArtistSearchResultRow
import com.suzu.downloader.ui.screens.music.LinkedLocalMusicFolderCard
import com.suzu.downloader.ui.screens.music.NowPlayingCard
import com.suzu.downloader.ui.screens.music.PlayerCustomizerSheet
import com.suzu.downloader.ui.screens.music.RepeatCountChipRow
import com.suzu.downloader.ui.screens.music.SavedCollectionDetailSection
import com.suzu.downloader.ui.screens.music.SearchResultRow
import com.suzu.downloader.ui.screens.music.SpotlightFocusOverlay
import com.suzu.downloader.ui.screens.music.UpNextQueueRow
import com.suzu.downloader.ui.screens.music.rememberSectionDragReorderState

private data class PendingBatchDownload(
    val titles: List<String>,
    val urls: List<String>,
    val skippedCount: Int,
)

private data class PendingBulkQueueReplace(
    val resolvedItems: List<AudioQueueItem>,
    val radioSeeds: List<String>?,
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MusicHubScreen(
    localHistory: List<DownloadHistoryItem>,
    isForegroundScreen: Boolean = true,
    initialTab: Int = 0,
    initialRadioSeed: String? = null,
    onConsumeInitialSeed: () -> Unit = {},
    onDownloadSingleAudio: (url: String, customTitle: String?) -> Unit,
    onDownloadBatchAudio: (urls: List<String>) -> Unit,
    onNavigateBack: () -> Unit,
) {
    val context = LocalContext.current
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    val haptic = LocalHapticFeedback.current

    val audioQueue by PlaybackService.audioQueue.collectAsState()
    val currentQueueIndex by PlaybackService.currentQueueIndex.collectAsState()
    val playbackState by PlaybackService.playbackState.collectAsState()
    val savedPlaylists by MusicRadioRepository.savedPlaylists.collectAsState()
    val likedSongs by MusicRadioRepository.likedSongs.collectAsState()
    val linkedLocalFolders by MusicRadioRepository.linkedLocalFolders.collectAsState()
    val dislikedArtists by MusicRadioRepository.dislikedArtists.collectAsState()
    val radioMood by MusicRadioRepository.radioMood.collectAsState()

    val searchClient = remember { MusicSearchClient() }
    val youTubeScraper = remember { YouTubeScraper() }
    val tikTokScraper = remember { TikTokScraper() }
    val radioEngine = remember {
        SmartRadioEngine(
            searchClient = searchClient,
            youTubeScraper = youTubeScraper,
            tikTokScraper = tikTokScraper,
        )
    }
    val localEntities = remember(localHistory) {
        localHistory.filter { it.status == "COMPLETED" && !it.isVideo && !it.mediaUri.isNullOrBlank() }
            .map {
                DownloadHistoryEntity(
                    id = it.id,
                    fileName = it.fileName,
                    platform = it.platform.displayName,
                    thumbnailUri = it.thumbnailUri,
                    mediaUri = it.mediaUri.orEmpty(),
                    isVideo = false,
                    timestamp = it.timestamp,
                    status = it.status,
                    sourceUrl = it.sourceUrl,
                    isAudioOnly = true,
                    totalBytes = it.totalBytes,
                )
            }
    }

    var selectedTab by remember(initialTab) { mutableIntStateOf(initialTab.coerceIn(0, 2)) }
    var searchQuery by remember { mutableStateOf("") }
    var showBulkInput by remember { mutableStateOf(false) }
    var bulkText by remember { mutableStateOf("") }
    var isSearching by remember { mutableStateOf(false) }
    var busyMessage by remember { mutableStateOf<String?>(null) }
    var searchResults by remember { mutableStateOf<List<MusicSearchResult>>(emptyList()) }
    var artistResults by remember { mutableStateOf<List<MusicArtistResult>>(emptyList()) }
    var inlineArtistMatch by remember { mutableStateOf<Pair<List<MusicArtistResult>, Boolean>?>(null) }
    var activeArtistProfile by remember { mutableStateOf<MusicArtistProfile?>(null) }
    var artistHistoryStack by remember { mutableStateOf<List<MusicArtistProfile>>(emptyList()) }
    var activeAlbumDetail by remember { mutableStateOf<MusicAlbumDetail?>(null) }
    var isLoadingDetail by remember { mutableStateOf(false) }
    var searchMode by remember { mutableStateOf(MusicSearchMode.YOUTUBE_MUSIC) }
    var loadedCollectionTitle by remember { mutableStateOf<String?>(null) }
    var hasSearchedOnce by remember { mutableStateOf(false) }
    var showSavePlaylistDialog by remember { mutableStateOf(false) }
    var newPlaylistName by remember { mutableStateOf("") }
    var trackPendingSaveToPlaylist by remember { mutableStateOf<AudioQueueItem?>(null) }
    var playlistPendingRename by remember { mutableStateOf<SavedMusicPlaylist?>(null) }
    var renamePlaylistText by remember { mutableStateOf("") }
    var activeSavedPlaylistId by remember { mutableStateOf<String?>(null) }
    var viewingLikedSongs by remember { mutableStateOf(false) }
    var showStatsForNerdsDialog by remember { mutableStateOf(false) }
    var showClearQueueConfirm by remember { mutableStateOf(false) }
    var showRepeatPickerDialog by remember { mutableStateOf(false) }
    var playlistPendingDelete by remember { mutableStateOf<SavedMusicPlaylist?>(null) }
    var pendingBatchDownload by remember { mutableStateOf<PendingBatchDownload?>(null) }
    var pendingBulkQueueReplace by remember { mutableStateOf<PendingBulkQueueReplace?>(null) }
    var pendingExportPlaylist by remember { mutableStateOf<SavedMusicPlaylist?>(null) }
    var pendingExportLikedOnly by remember { mutableStateOf(false) }
    var pendingM3u8Export by remember { mutableStateOf<Pair<String, List<AudioQueueItem>>?>(null) }
    var pendingImportPayload by remember { mutableStateOf<MusicPlaylistBackupManager.MusicBackupPayload?>(null) }
    var pendingTextTracklist by remember { mutableStateOf<MusicPlaylistBackupManager.ParsedImportFile.PlainTextTracklist?>(null) }
    var textImportPlaylistName by remember { mutableStateOf("") }
    var isResolvingTextImport by remember { mutableStateOf(false) }
    var autoBackupEnabled by remember {
        mutableStateOf(UserPreferencesRepository.isMusicPlaylistAutoBackupEnabledSync(context))
    }
    var autoRestoreEnabled by remember {
        mutableStateOf(UserPreferencesRepository.isMusicPlaylistAutoRestoreEnabledSync(context))
    }
    var lastAutoBackupTs by remember {
        mutableLongStateOf(UserPreferencesRepository.getMusicPlaylistAutoBackupTsSync(context))
    }
    var detectedAutoBackupSnapshot by remember {
        mutableStateOf<MusicPlaylistBackupManager.AutoBackupSnapshot?>(null)
    }
    var isAutoBackupBusy by remember { mutableStateOf(false) }
    var hasAllFilesAccess by remember {
        mutableStateOf(com.suzu.downloader.util.StoragePermissionHelper.hasAllFilesAccess())
    }
    var isLocalMusicBusy by remember { mutableStateOf(false) }

    var showBatteryWarningBanner by remember { mutableStateOf(false) }
    var batteryWarningDismissed by androidx.compose.runtime.saveable.rememberSaveable {
        mutableStateOf(false)
    }

    LaunchedEffect(isForegroundScreen, batteryWarningDismissed) {
        if (isForegroundScreen && !batteryWarningDismissed) {
            showBatteryWarningBanner = BatteryOptimizationHelper.isBatteryOptimized(context)
        }
    }

    val lifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner, batteryWarningDismissed) {
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            if (event == androidx.lifecycle.Lifecycle.Event.ON_RESUME) {
                if (PlaybackService.isSearchingMusic.value) {
                    com.suzu.downloader.util.MusicSearchHelper.stopActiveSession()
                    PlaybackService.setSearchingMusicMode(false)
                }
                if (!batteryWarningDismissed) {
                    showBatteryWarningBanner = BatteryOptimizationHelper.isBatteryOptimized(context)
                }
                val granted = com.suzu.downloader.util.StoragePermissionHelper.hasAllFilesAccess()
                hasAllFilesAccess = granted
                scope.launch {
                    if (granted) {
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
                    }
                    lastAutoBackupTs = UserPreferencesRepository.getMusicPlaylistAutoBackupTsSync(context)
                    detectedAutoBackupSnapshot = MusicPlaylistBackupManager.findLatestAutoBackupSnapshot(context)
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    // Sinkronkan localUri playlist & lagu disukai otomatis saat riwayat unduhan berubah
    LaunchedEffect(localEntities) {
        withContext(Dispatchers.IO) {
            MusicRadioRepository.syncLocalUrisWithHistory(
                localHistory = localEntities,
                isUriReachable = { uriStr -> MusicPlaylistBackupManager.isAndroidUriReachable(context, uriStr) },
            )
        }
    }

    LaunchedEffect(selectedTab, savedPlaylists.size, likedSongs.size) {
        if (selectedTab == 2) {
            lastAutoBackupTs = UserPreferencesRepository.getMusicPlaylistAutoBackupTsSync(context)
            detectedAutoBackupSnapshot = MusicPlaylistBackupManager.findLatestAutoBackupSnapshot(context)
        }
    }

    val exportM3u8Launcher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("audio/x-mpegurl"),
    ) { uri ->
        val exportTarget = pendingM3u8Export
        pendingM3u8Export = null
        if (uri == null || exportTarget == null) return@rememberLauncherForActivityResult
        scope.launch {
            val (plName, tracks) = exportTarget
            val result = MusicPlaylistBackupManager.exportPlaylistToM3u8(context, uri, plName, tracks)
            if (result.isSuccess) {
                Toast.makeText(
                    context,
                    context.getString(R.string.music_backup_export_m3u8_success, plName, tracks.size),
                    Toast.LENGTH_SHORT,
                ).show()
            } else {
                val err = result.exceptionOrNull()?.localizedMessage ?: ""
                Toast.makeText(context, context.getString(R.string.music_backup_export_failed, err), Toast.LENGTH_LONG).show()
            }
        }
    }

    val exportMusicBackupLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json"),
    ) { uri ->
        val singlePl = pendingExportPlaylist
        val likedOnly = pendingExportLikedOnly
        pendingExportPlaylist = null
        pendingExportLikedOnly = false
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val result = when {
                singlePl != null -> MusicPlaylistBackupManager.exportSinglePlaylistToJson(context, uri, singlePl)
                likedOnly -> MusicPlaylistBackupManager.exportLikedSongsToJson(context, uri, likedSongs)
                else -> MusicPlaylistBackupManager.exportAllMusicToJson(context, uri)
            }
            if (result.isSuccess) {
                val msg = when {
                    singlePl != null -> context.getString(R.string.music_backup_export_playlist_success, singlePl.name, singlePl.items.size)
                    likedOnly -> context.getString(R.string.music_backup_export_playlist_success, context.getString(R.string.music_liked_songs), likedSongs.size)
                    else -> context.getString(R.string.music_backup_export_success)
                }
                Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
            } else {
                val err = result.exceptionOrNull()?.localizedMessage ?: ""
                Toast.makeText(context, context.getString(R.string.music_backup_export_failed, err), Toast.LENGTH_LONG).show()
            }
        }
    }

    val importMusicBackupLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val parsed = MusicPlaylistBackupManager.readAndClassifyImportUri(context, uri)
            if (parsed.isSuccess) {
                when (val classified = parsed.getOrNull()!!) {
                    is MusicPlaylistBackupManager.ParsedImportFile.Structured -> {
                        pendingImportPayload = classified.payload
                    }
                    is MusicPlaylistBackupManager.ParsedImportFile.PlainTextTracklist -> {
                        textImportPlaylistName = classified.suggestedPlaylistName
                        pendingTextTracklist = classified
                    }
                }
            } else {
                val err = parsed.exceptionOrNull()?.localizedMessage ?: ""
                Toast.makeText(context, context.getString(R.string.music_backup_import_failed, err), Toast.LENGTH_LONG).show()
            }
        }
    }

    val pickLocalAudioFilesLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments(),
    ) { uris ->
        if (uris.isEmpty()) return@rememberLauncherForActivityResult
        scope.launch {
            isLocalMusicBusy = true
            val items = com.suzu.downloader.util.LocalMediaScanner.buildLocalAudioQueueFromUris(
                context = context,
                uris = uris,
            )
            isLocalMusicBusy = false
            if (items.isEmpty()) {
                Toast.makeText(context, context.getString(R.string.music_local_empty_folder), Toast.LENGTH_SHORT).show()
                return@launch
            }
            PlaybackService.playQueue(context, items, 0)
            selectedTab = 1
            val enriched = com.suzu.downloader.util.LocalMediaScanner.enrichLocalAudioMetadata(context, items)
            PlaybackService.updateQueueItemsMetadata(enriched)
        }
    }

    val linkLocalMusicFolderLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree(),
    ) { treeUri ->
        if (treeUri == null) return@rememberLauncherForActivityResult
        com.suzu.downloader.util.LocalMediaScanner.tryTakePersistableReadPermission(context, treeUri)
        scope.launch {
            isLocalMusicBusy = true
            val scan = com.suzu.downloader.util.LocalMediaScanner.scanLocalAudioFolder(context, treeUri)
            isLocalMusicBusy = false
            if (scan.isAccessDenied) {
                Toast.makeText(context, context.getString(R.string.music_local_folder_access_lost), Toast.LENGTH_LONG).show()
                return@launch
            }
            if (scan.items.isEmpty()) {
                Toast.makeText(context, context.getString(R.string.music_local_empty_folder), Toast.LENGTH_SHORT).show()
                return@launch
            }
            MusicRadioRepository.linkLocalFolder(
                treeUri = treeUri.toString(),
                displayName = scan.folderName,
                trackCount = scan.items.size,
            )
            Toast.makeText(
                context,
                context.getString(R.string.music_local_folder_linked, scan.folderName, scan.items.size),
                Toast.LENGTH_SHORT,
            ).show()
        }
    }

    val visualConfig by remember {
        UserPreferencesRepository.observeMusicPlayerVisualConfig(context)
    }.collectAsState()
    var animatedBorderEnabled by remember {
        mutableStateOf(UserPreferencesRepository.isMusicAnimatedBorderSync(context))
    }
    var spectrumEnabled by remember {
        mutableStateOf(UserPreferencesRepository.isMusicSpectrumEnabledSync(context))
    }
    val dynamicIslandEnabled by remember {
        UserPreferencesRepository.observeMusicDynamicIslandEnabled(context)
    }.collectAsState()
    val visualPerformanceMode by remember {
        UserPreferencesRepository.observeMusicVisualPerformanceMode(context)
    }.collectAsState()
    val performanceProfile = remember(context, visualPerformanceMode) {
        DevicePerformanceUtils.resolveMusicVisualPerformanceProfile(context, visualPerformanceMode)
    }
    var isOverflowMenuOpen by remember { mutableStateOf(false) }
    var showCustomizerSheet by remember { mutableStateOf(false) }
    var showVisualPerfDialog by remember { mutableStateOf(false) }
    var showSpotlightFocus by remember { mutableStateOf(false) }
    var spotlightInitialLyrics by remember { mutableStateOf(false) }
    var showAudioMixerSheet by remember { mutableStateOf(false) }
    var showAudioEqSheet by remember { mutableStateOf(false) }
    var showSleepTimerSheet by remember { mutableStateOf(false) }
    var showMusicSearchHeadsetDialog by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        MusicDrawableCache.prewarmCdAssets(context, density.density)
    }

    fun triggerIdentifySong(bypassHeadsetCheck: Boolean = false) {
        val player = PlaybackService.activePlayer
        if (player == null || !player.isPlaying) {
            com.suzu.downloader.util.MusicSearchHelper.showLocalizedToast(
                context,
                R.string.music_search_paused_notice,
            )
            return
        }
        if (player.volume <= 0.01f) {
            com.suzu.downloader.util.MusicSearchHelper.showLocalizedToast(
                context,
                R.string.music_search_muted_notice,
            )
            return
        }
        com.suzu.downloader.util.MusicSearchHelper.launchMusicSearch(
            context = context,
            bypassHeadsetCheck = bypassHeadsetCheck,
            onBeforeLaunch = {
                PlaybackService.setSearchingMusicMode(true)
            },
            onSearchFinished = {
                PlaybackService.setSearchingMusicMode(false)
                if (!lifecycleOwner.lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.STARTED)) {
                    PlaybackService.activePlayer?.pause()
                }
            },
            onLaunchFailed = {
                PlaybackService.setSearchingMusicMode(false)
            },
            onHeadsetBlocked = {
                showMusicSearchHeadsetDialog = true
            },
        )
    }
    val audioEqState by AudioEffectsController.state.collectAsState()
    val musicVolume by remember { UserPreferencesRepository.observeMusicVolume(context) }.collectAsState()
    val streamVolume by remember { UserPreferencesRepository.observeStreamVolume(context) }.collectAsState()
    var isIslandCollapsed by remember { mutableStateOf(false) }

    LaunchedEffect(playbackState.isActive) {
        if (!playbackState.isActive) {
            isIslandCollapsed = false
        }
    }

    val searchListState = rememberLazyListState()
    val upNextListState = rememberLazyListState()
    val savedListState = rememberLazyListState()
    val snackbarHostState = remember { SnackbarHostState() }

    fun toQueueItem(result: MusicSearchResult, sourceLabelOverride: String? = null): AudioQueueItem {
        val localHit = radioEngine.findLocalHistoryMatchByUrl(result.watchUrl, localEntities)
            ?: radioEngine.findLocalHistoryMatch(result.artist, result.title, localEntities)
        val effectiveLocal = result.localMediaUri ?: localHit?.mediaUri
        val fallbackLabel = sourceLabelOverride ?: when {
            result.isTikTok -> context.getString(R.string.music_tiktok_badge)
            searchMode == MusicSearchMode.YOUTUBE_GENERAL -> "YouTube"
            else -> "YouTube Music"
        }
        return AudioQueueItem(
            title = result.title,
            artist = result.artist,
            sourceUrl = result.watchUrl.ifBlank { effectiveLocal.orEmpty() },
            localUri = effectiveLocal,
            durationSec = result.durationSec,
            thumbnailUrl = result.thumbnailUrl ?: localHit?.thumbnailUri,
            reasonLabel = if (!effectiveLocal.isNullOrBlank()) {
                context.getString(R.string.music_local_badge)
            } else {
                fallbackLabel
            },
            album = result.album,
            albumBrowseId = result.albumBrowseId,
            artistLinks = result.resolvedArtistLinks(),
        )
    }

    fun shareAudioTrack(title: String, artist: String, sourceUrl: String) {
        val display = com.suzu.downloader.data.model.formatUniqueTrackDisplayTitle(artist, title)
        val shareText = if (sourceUrl.startsWith("http", ignoreCase = true)) {
            "$display\n$sourceUrl"
        } else {
            display
        }
        try {
            val sendIntent = Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_SUBJECT, display)
                putExtra(Intent.EXTRA_TEXT, shareText)
            }
            context.startActivity(Intent.createChooser(sendIntent, context.getString(R.string.music_share_track)))
        } catch (_: Exception) {
            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
            cm?.setPrimaryClip(ClipData.newPlainText(display, shareText))
            Toast.makeText(context, display, Toast.LENGTH_SHORT).show()
        }
    }

    fun isLikedTrackState(sourceUrl: String, artist: String, title: String): Boolean {
        // Baca `likedSongs` StateFlow agar Compose selalu recompose instan saat tombol hati diketuk
        return likedSongs.isNotEmpty() && MusicRadioRepository.isTrackLiked(sourceUrl, artist, title)
    }

    fun toggleLikeAndToast(item: AudioQueueItem) {
        val nowLiked = MusicRadioRepository.toggleLikeTrack(item)
        Toast.makeText(
            context,
            context.getString(if (nowLiked) R.string.music_track_liked else R.string.music_track_unliked),
            Toast.LENGTH_SHORT,
        ).show()
    }

    fun launchRadioFromSeeds(seeds: List<String>, appendExistingItems: List<AudioQueueItem> = emptyList()) {
        if (seeds.isEmpty() && appendExistingItems.isEmpty()) return
        scope.launch {
            busyMessage = context.getString(R.string.music_generating_radio)
            try {
                val excludeKeys = appendExistingItems.map {
                    SmartRadioEngine.normalizeForDedupe(it.artist, it.title)
                }.toSet()
                val seedVideoIds = appendExistingItems.mapNotNull { item ->
                    YouTubeScraper.extractVideoId(item.sourceUrl)
                }.distinct()
                val initialRecent = appendExistingItems.takeLast(3).map { it.artist }.filter { it.isNotBlank() }
                val radioResult = radioEngine.generateRadioWithSession(
                    rawSeeds = seeds,
                    localHistory = localEntities,
                    excludeTrackKeys = excludeKeys,
                    dislikedArtists = dislikedArtists,
                    limit = 15,
                    resolveYouTubeLinks = true,
                    seedVideoIds = seedVideoIds,
                    excludeVideoIds = seedVideoIds.toSet(),
                    mood = radioMood,
                    initialRecentArtists = initialRecent,
                )
                val seenUrls = mutableSetOf<String>()
                val seenKeys = mutableSetOf<Pair<String, String>>()
                val finalQueue = buildList {
                    for (track in appendExistingItems + radioResult.tracks) {
                        val urlKey = track.sourceUrl.trim()
                        val dedupeKey = SmartRadioEngine.normalizeForDedupe(track.artist, track.title)
                        val urlDup = urlKey.isNotBlank() && urlKey in seenUrls
                        val keyDup = dedupeKey.first.isNotBlank() && dedupeKey.second.isNotBlank() && dedupeKey in seenKeys
                        if (urlDup || keyDup) continue
                        if (urlKey.isNotBlank()) seenUrls.add(urlKey)
                        if (dedupeKey.first.isNotBlank() && dedupeKey.second.isNotBlank()) seenKeys.add(dedupeKey)
                        add(track)
                    }
                }
                if (finalQueue.isNotEmpty()) {
                    seeds.firstOrNull()?.let { MusicRadioRepository.recordLikedSeed(it) }
                    PlaybackService.updateRadioSession(
                        anchorSeeds = seeds,
                        anchorVideoIds = seedVideoIds,
                        continuationToken = radioResult.continuationToken,
                        playlistId = radioResult.playlistId,
                        visitorData = radioResult.visitorData,
                        relatedBrowseId = radioResult.relatedBrowseId,
                    )
                    PlaybackService.setInfiniteRadioEnabled(true)
                    PlaybackService.playQueue(context, finalQueue, 0, preserveRadioSession = true)
                    selectedTab = 1
                } else {
                    Toast.makeText(context, context.getString(R.string.music_no_results), Toast.LENGTH_SHORT).show()
                }
            } finally {
                busyMessage = null
            }
        }
    }

    LaunchedEffect(initialRadioSeed) {
        val seed = initialRadioSeed?.trim()
        if (!seed.isNullOrBlank()) {
            onConsumeInitialSeed()
            launchRadioFromSeeds(listOf(seed))
        }
    }

    fun openArtistProfile(artist: MusicArtistResult, pushCurrentToStack: Boolean = false) {
        scope.launch {
            isLoadingDetail = true
            try {
                val loaded = searchClient.fetchArtistProfile(
                    browseId = artist.browseId,
                    fallbackName = artist.name,
                    fallbackThumb = artist.thumbnailUrl,
                )
                if (loaded != null) {
                    if (pushCurrentToStack) {
                        activeArtistProfile?.let { cur ->
                            artistHistoryStack = artistHistoryStack + cur
                        }
                    } else {
                        artistHistoryStack = emptyList()
                    }
                    val enrichedSongs = loaded.topSongs.map { item ->
                        val localHit = radioEngine.findLocalHistoryMatchByUrl(item.watchUrl, localEntities)
                            ?: radioEngine.findLocalHistoryMatch(item.artist, item.title, localEntities)
                        if (localHit != null) item.copy(localMediaUri = localHit.mediaUri) else item
                    }
                    activeAlbumDetail = null
                    activeArtistProfile = loaded.copy(topSongs = enrichedSongs)
                } else {
                    Toast.makeText(context, context.getString(R.string.music_no_results), Toast.LENGTH_SHORT).show()
                }
            } finally {
                isLoadingDetail = false
            }
        }
    }

    fun openArtistLink(link: MusicArtistLink) {
        val directBrowseId = link.browseId?.takeIf { it.isNotBlank() }
        if (directBrowseId != null) {
            openArtistProfile(
                MusicArtistResult(
                    browseId = directBrowseId,
                    name = link.name,
                ),
                pushCurrentToStack = activeArtistProfile != null,
            )
            return
        }
        val artistName = link.name.trim()
        if (artistName.isBlank()) return
        scope.launch {
            isLoadingDetail = true
            try {
                val found = searchClient.searchArtists(artistName, limit = 1).firstOrNull()
                if (found != null) {
                    isLoadingDetail = false
                    openArtistProfile(found, pushCurrentToStack = activeArtistProfile != null)
                } else {
                    Toast.makeText(context, context.getString(R.string.music_no_results), Toast.LENGTH_SHORT).show()
                }
            } finally {
                if (activeArtistProfile == null) {
                    isLoadingDetail = false
                }
            }
        }
    }

    fun openAlbumDetail(album: MusicAlbumResult) {
        scope.launch {
            isLoadingDetail = true
            try {
                val loaded = searchClient.fetchAlbumDetail(
                    browseId = album.browseId,
                    fallbackTitle = album.title,
                    fallbackArtist = album.artist,
                    fallbackThumb = album.thumbnailUrl,
                )
                if (loaded != null) {
                    val enrichedTracks = loaded.tracks.map { item ->
                        val localHit = radioEngine.findLocalHistoryMatchByUrl(item.watchUrl, localEntities)
                            ?: radioEngine.findLocalHistoryMatch(item.artist, item.title, localEntities)
                        if (localHit != null) item.copy(localMediaUri = localHit.mediaUri) else item
                    }
                    activeAlbumDetail = loaded.copy(tracks = enrichedTracks)
                } else {
                    Toast.makeText(context, context.getString(R.string.music_no_results), Toast.LENGTH_SHORT).show()
                }
            } finally {
                isLoadingDetail = false
            }
        }
    }

    fun openAlbumFromTrack(
        albumTitle: String,
        albumBrowseId: String?,
        artist: String,
        title: String,
        thumbnailUrl: String?,
    ) {
        selectedTab = 0
        if (!albumBrowseId.isNullOrBlank()) {
            openAlbumDetail(
                MusicAlbumResult(
                    browseId = albumBrowseId,
                    title = albumTitle.ifBlank { title },
                    artist = artist,
                    thumbnailUrl = thumbnailUrl,
                )
            )
            return
        }
        val query = listOf(artist, albumTitle.ifBlank { title })
            .filter { it.isNotBlank() }
            .joinToString(" ")
        if (query.isBlank()) return
        scope.launch {
            isLoadingDetail = true
            try {
                val found = searchClient.searchAlbums(query, limit = 1).firstOrNull()
                if (found != null) {
                    isLoadingDetail = false
                    openAlbumDetail(found)
                } else {
                    Toast.makeText(context, context.getString(R.string.music_no_results), Toast.LENGTH_SHORT).show()
                }
            } finally {
                if (activeAlbumDetail == null) {
                    isLoadingDetail = false
                }
            }
        }
    }

    BackHandler(
        enabled = (selectedTab == 0 && (activeAlbumDetail != null || activeArtistProfile != null)) ||
            (selectedTab == 2 && (viewingLikedSongs || activeSavedPlaylistId != null))
    ) {
        if (selectedTab == 2) {
            viewingLikedSongs = false
            activeSavedPlaylistId = null
        } else if (activeAlbumDetail != null) {
            activeAlbumDetail = null
        } else if (artistHistoryStack.isNotEmpty()) {
            activeArtistProfile = artistHistoryStack.last()
            artistHistoryStack = artistHistoryStack.dropLast(1)
        } else {
            activeArtistProfile = null
        }
    }

    fun runSearch(overrideMode: MusicSearchMode = searchMode, forceStudioBias: Boolean = false) {
        val q = searchQuery.trim()
        if (q.isBlank()) return
        scope.launch {
            isSearching = true
            hasSearchedOnce = true
            loadedCollectionTitle = null
            inlineArtistMatch = null
            activeAlbumDetail = null
            activeArtistProfile = null
            artistHistoryStack = emptyList()
            try {
                val extractedUrl = SmartRadioEngine.extractSupportedMediaUrl(q)
                val targetUrl = extractedUrl ?: q
                if (YouTubeScraper.isCollectionUrl(targetUrl)) {
                    val expanded = youTubeScraper.expandCollection(
                        url = targetUrl,
                        maxItems = YouTubeScraper.DEFAULT_COLLECTION_ITEM_LIMIT,
                    ).getOrNull()
                    if (expanded != null && expanded.entries.isNotEmpty()) {
                        loadedCollectionTitle = expanded.collectionTitle.ifBlank { "YouTube Playlist" }
                        searchResults = expanded.entries.mapIndexedNotNull { idx, entry ->
                            val videoId = YouTubeScraper.extractVideoId(entry.url) ?: "pl_$idx"
                            val rawArtist = entry.uploader?.removeSuffix(" - Topic")?.trim().orEmpty()
                            val (artist, cleanTitle) = SmartRadioEngine.cleanLabelArtistAndTitle(
                                artist = rawArtist,
                                title = stripLeadingArtistFromTitle(rawArtist, entry.title),
                            )
                            val localHit = radioEngine.findLocalHistoryMatchByUrl(entry.url, localEntities)
                                ?: if (artist.isNotBlank()) {
                                    radioEngine.findLocalHistoryMatch(artist, cleanTitle, localEntities)
                                } else null
                            MusicSearchResult(
                                videoId = videoId,
                                title = cleanTitle,
                                artist = artist,
                                durationSec = entry.durationSeconds.takeIf { it > 0L }?.toInt(),
                                thumbnailUrl = entry.thumbnailUrl ?: localHit?.thumbnailUri,
                                watchUrl = entry.url,
                                localMediaUri = localHit?.mediaUri,
                            )
                        }.distinctBy { it.videoId }
                        return@launch
                    }
                }

                if (PlatformDetector.detectPlatform(targetUrl) == SupportedPlatform.TIKTOK) {
                    val meta = tikTokScraper.extractAudioMetadata(targetUrl).getOrNull()
                    if (meta != null) {
                        val localHit = radioEngine.findLocalHistoryMatchByUrl(targetUrl, localEntities)
                            ?: if (meta.artist.isNotBlank()) {
                                radioEngine.findLocalHistoryMatch(meta.artist, meta.title, localEntities)
                            } else null
                        searchResults = listOf(
                            MusicSearchResult(
                                videoId = "tt_${meta.soundId ?: targetUrl.hashCode()}",
                                title = meta.title,
                                artist = meta.artist,
                                album = meta.album,
                                durationSec = meta.durationSec,
                                thumbnailUrl = meta.thumbnailUrl ?: localHit?.thumbnailUri,
                                watchUrl = targetUrl,
                                localMediaUri = localHit?.mediaUri,
                                sourcePlatform = "TikTok",
                                fullTrackSearchQuery = meta.fullTrackQuery,
                            )
                        )
                    } else {
                        searchResults = emptyList()
                    }
                    return@launch
                }

                if ((targetUrl.startsWith("http://", ignoreCase = true) || targetUrl.startsWith("https://", ignoreCase = true)) &&
                    YouTubeScraper.extractVideoId(targetUrl) != null
                ) {
                    val meta = searchClient.fetchYouTubeVideoMetadata(targetUrl)
                    searchResults = if (meta != null) {
                        val localHit = radioEngine.findLocalHistoryMatchByUrl(meta.watchUrl, localEntities)
                            ?: if (meta.artist.isNotBlank()) {
                                radioEngine.findLocalHistoryMatch(meta.artist, meta.title, localEntities)
                            } else null
                        listOf(if (localHit != null) meta.copy(localMediaUri = localHit.mediaUri) else meta)
                    } else emptyList()
                    return@launch
                }

                if (overrideMode == MusicSearchMode.ARTISTS) {
                    artistResults = searchClient.searchArtists(q, limit = 15)
                    searchResults = emptyList()
                    return@launch
                }

                val effectiveQuery = if (forceStudioBias &&
                    !q.contains("official", ignoreCase = true) &&
                    !q.contains("audio", ignoreCase = true) &&
                    !q.contains("live", ignoreCase = true)
                ) {
                    "$q official audio"
                } else {
                    q
                }
                val (remoteRaw, inlineArtists) = if (overrideMode == MusicSearchMode.YOUTUBE_MUSIC) {
                    coroutineScope {
                        val songsDef = async { searchClient.searchSongs(effectiveQuery, limit = 15, mode = overrideMode) }
                        val artistsDef = async {
                            try {
                                searchClient.searchArtists(q, limit = 3)
                            } catch (_: Exception) {
                                emptyList()
                            }
                        }
                        songsDef.await() to artistsDef.await()
                    }
                } else {
                    searchClient.searchSongs(effectiveQuery, limit = 15, mode = overrideMode) to emptyList()
                }
                val remote = remoteRaw.map { item ->
                    val localHit = radioEngine.findLocalHistoryMatchByUrl(item.watchUrl, localEntities)
                        ?: radioEngine.findLocalHistoryMatch(item.artist, item.title, localEntities)
                    if (localHit != null) item.copy(localMediaUri = localHit.mediaUri) else item
                }
                artistResults = emptyList()
                inlineArtistMatch = if (overrideMode == MusicSearchMode.YOUTUBE_MUSIC) {
                    MusicSearchClient.selectInlineArtistsForSongQuery(q, remote, inlineArtists, maxCount = 2)
                } else {
                    null
                }
                searchResults = remote
            } finally {
                isSearching = false
            }
        }
    }

    val hasBlockingOverlay = isOverflowMenuOpen ||
        showCustomizerSheet ||
        showVisualPerfDialog ||
        showAudioEqSheet ||
        showAudioMixerSheet ||
        showSleepTimerSheet ||
        showRepeatPickerDialog ||
        showStatsForNerdsDialog
    val isNowPlayingSurfaceActive = isForegroundScreen &&
        !(showSpotlightFocus && playbackState.isActive) &&
        !(performanceProfile.pauseBackgroundAnimationsOnOverlay && hasBlockingOverlay)

    Scaffold(
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
        topBar = {
            MusicHubTopBar(
                isPlaybackActive = playbackState.isActive,
                isEqActive = audioEqState.isActiveAny,
                isMixerModified = musicVolume < 0.99f || streamVolume < 0.99f,
                visualPerformanceMode = visualPerformanceMode,
                notifyMenuOpenState = performanceProfile.pauseBackgroundAnimationsOnOverlay,
                onMenuOpenStateChanged = { open -> isOverflowMenuOpen = open },
                onNavigateBack = onNavigateBack,
                onOpenLyricsFocus = {
                    spotlightInitialLyrics = true
                    showSpotlightFocus = true
                },
                onOpenSpotlightFocus = {
                    spotlightInitialLyrics = false
                    showSpotlightFocus = true
                },
                onOpenEqSheet = { showAudioEqSheet = true },
                onOpenMixerSheet = { showAudioMixerSheet = true },
                onOpenCustomizerSheet = { showCustomizerSheet = true },
                onOpenVisualPerfDialog = { showVisualPerfDialog = true },
                onIdentifySong = { triggerIdentifySong(bypassHeadsetCheck = false) },
                onOpenSleepTimerSheet = { showSleepTimerSheet = true },
                onOpenStatsDialog = { showStatsForNerdsDialog = true },
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .navigationBarsPadding()
                .padding(horizontal = 16.dp),
        ) {
            if (showBatteryWarningBanner) {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.85f),
                    contentColor = MaterialTheme.colorScheme.onErrorContainer,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 10.dp),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 12.dp, top = 10.dp, bottom = 10.dp, end = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            imageVector = Icons.Default.Warning,
                            contentDescription = null,
                            modifier = Modifier.size(20.dp),
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = stringResource(R.string.battery_optimization_music_warning),
                                style = MaterialTheme.typography.bodySmall,
                            )
                            Text(
                                text = stringResource(R.string.battery_optimization_music_action),
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier
                                    .padding(top = 4.dp)
                                    .clickable {
                                        BatteryOptimizationHelper.requestIgnoreBatteryOptimization(context)
                                    },
                            )
                        }
                        IconButton(
                            onClick = {
                                showBatteryWarningBanner = false
                                batteryWarningDismissed = true
                            },
                        ) {
                            Icon(
                                imageVector = Icons.Default.Close,
                                contentDescription = stringResource(R.string.close),
                            )
                        }
                    }
                }
            }
            MusicSleepTimerStatusPill(
                onClick = { showSleepTimerSheet = true },
                modifier = Modifier.align(Alignment.CenterHorizontally),
            )
            MusicSponsorBlockStatusPill(
                isActivePlayback = playbackState.isActive,
                modifier = Modifier.align(Alignment.CenterHorizontally),
            )
            if (dynamicIslandEnabled || playbackState.isActive) {
                NowPlayingCard(
                    state = playbackState,
                    visualConfig = visualConfig,
                    showSpectrum = spectrumEnabled,
                    dynamicIslandEnabled = dynamicIslandEnabled,
                    idleQueueCount = audioQueue.size,
                    isCollapsed = isIslandCollapsed,
                    isActiveSurface = isNowPlayingSurfaceActive,
                    performanceProfile = performanceProfile,
                    onCollapsedChange = { isIslandCollapsed = it },
                    onIdleClick = {
                        if (audioQueue.isNotEmpty()) {
                            selectedTab = 1
                            PlaybackService.playQueue(
                                context,
                                audioQueue,
                                currentQueueIndex.coerceIn(0, audioQueue.lastIndex),
                            )
                        } else {
                            selectedTab = 0
                        }
                    },
                    onTogglePlayPause = { PlaybackService.togglePlayPause() },
                    onSkipPrevious = { PlaybackService.skipToPrevious(context) },
                    onSkipNext = { PlaybackService.skipToNext(context) },
                    onSelectRepeatMode = { mode, limit ->
                        PlaybackService.setRepeatMode(mode, limit)
                        val msgRes = when (mode) {
                            AudioRepeatMode.OFF -> R.string.music_repeat_off
                            AudioRepeatMode.ALL -> R.string.music_repeat_all
                            AudioRepeatMode.ONE -> R.string.music_repeat_one
                            AudioRepeatMode.SELECTED -> R.string.music_repeat_selected
                        }
                        val baseText = context.getString(msgRes)
                        val suffix = if (mode != AudioRepeatMode.OFF) {
                            " (${limit?.let { context.getString(R.string.music_repeat_times, it) } ?: context.getString(R.string.music_repeat_count_infinite)})"
                        } else ""
                        Toast.makeText(context, baseText + suffix, Toast.LENGTH_SHORT).show()
                    },
                    onOpenRepeatPicker = { showRepeatPickerDialog = true },
                    onShuffleQueue = {
                        if (PlaybackService.shuffleQueue()) {
                            Toast.makeText(context, context.getString(R.string.music_queue_shuffled), Toast.LENGTH_SHORT).show()
                        }
                    },
                    onOpenSpotlightFocus = {
                        spotlightInitialLyrics = false
                        showSpotlightFocus = true
                    },
                )
                Spacer(modifier = Modifier.height(10.dp))
            }

            if (busyMessage != null) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 8.dp),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                        Spacer(modifier = Modifier.width(10.dp))
                        Text(
                            text = busyMessage.orEmpty(),
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.Medium,
                        )
                    }
                }
            }

            PrimaryTabRow(selectedTabIndex = selectedTab) {
                Tab(
                    selected = selectedTab == 0,
                    onClick = { selectedTab = 0 },
                    text = { Text(stringResource(R.string.music_tab_search), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                )
                Tab(
                    selected = selectedTab == 1,
                    onClick = { selectedTab = 1 },
                    text = {
                        Text(
                            stringResource(R.string.music_tab_up_next, audioQueue.size),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    },
                )
                Tab(
                    selected = selectedTab == 2,
                    onClick = { selectedTab = 2 },
                    text = { Text(stringResource(R.string.music_tab_saved), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                )
            }

            Spacer(modifier = Modifier.height(10.dp))

            when (selectedTab) {
                0 -> {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        OutlinedTextField(
                            value = searchQuery,
                            onValueChange = { searchQuery = it },
                            placeholder = { Text(stringResource(R.string.music_search_hint), maxLines = 1) },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                            keyboardActions = KeyboardActions(onSearch = { runSearch() }),
                            trailingIcon = {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    if (searchQuery.isNotEmpty()) {
                                        IconButton(onClick = { searchQuery = "" }) {
                                            Icon(Icons.Default.Clear, contentDescription = stringResource(R.string.clear))
                                        }
                                    }
                                    IconButton(onClick = { runSearch() }) {
                                        Icon(Icons.Default.Search, contentDescription = stringResource(R.string.music_tab_search))
                                    }
                                }
                            },
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(14.dp),
                        )

                        FilledTonalButton(
                            onClick = { showBulkInput = !showBulkInput },
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 14.dp),
                            shape = RoundedCornerShape(14.dp),
                        ) {
                            Icon(Icons.AutoMirrored.Filled.PlaylistAdd, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(stringResource(R.string.music_bulk_button), style = MaterialTheme.typography.labelMedium)
                        }
                    }

                    Spacer(modifier = Modifier.height(6.dp))
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        FilterChip(
                            selected = searchMode == MusicSearchMode.YOUTUBE_MUSIC,
                            onClick = {
                                if (searchMode != MusicSearchMode.YOUTUBE_MUSIC) {
                                    searchMode = MusicSearchMode.YOUTUBE_MUSIC
                                    activeAlbumDetail = null
                                    activeArtistProfile = null
                                    artistHistoryStack = emptyList()
                                    if (searchQuery.isNotBlank() && hasSearchedOnce && loadedCollectionTitle == null) {
                                        runSearch(MusicSearchMode.YOUTUBE_MUSIC)
                                    }
                                }
                            },
                            label = { Text(stringResource(R.string.music_search_mode_ytm), maxLines = 1) },
                            leadingIcon = {
                                Icon(
                                    imageVector = Icons.Default.Audiotrack,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp),
                                )
                            },
                        )
                        FilterChip(
                            selected = searchMode == MusicSearchMode.YOUTUBE_GENERAL,
                            onClick = {
                                if (searchMode != MusicSearchMode.YOUTUBE_GENERAL) {
                                    searchMode = MusicSearchMode.YOUTUBE_GENERAL
                                    activeAlbumDetail = null
                                    activeArtistProfile = null
                                    artistHistoryStack = emptyList()
                                    if (searchQuery.isNotBlank() && hasSearchedOnce && loadedCollectionTitle == null) {
                                        runSearch(MusicSearchMode.YOUTUBE_GENERAL)
                                    }
                                }
                            },
                            label = { Text(stringResource(R.string.music_search_mode_yt_general), maxLines = 1) },
                            leadingIcon = {
                                Icon(
                                    imageVector = Icons.Default.OndemandVideo,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp),
                                )
                            },
                        )
                        FilterChip(
                            selected = searchMode == MusicSearchMode.ARTISTS,
                            onClick = {
                                if (searchMode != MusicSearchMode.ARTISTS) {
                                    searchMode = MusicSearchMode.ARTISTS
                                    if (searchQuery.isNotBlank() && hasSearchedOnce && loadedCollectionTitle == null) {
                                        runSearch(MusicSearchMode.ARTISTS)
                                    }
                                }
                            },
                            label = { Text(stringResource(R.string.music_search_mode_artists), maxLines = 1) },
                            leadingIcon = {
                                Icon(
                                    imageVector = Icons.Default.Person,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp),
                                )
                            },
                        )
                        if (hasSearchedOnce && searchQuery.isNotBlank() && !isSearching && searchMode != MusicSearchMode.ARTISTS) {
                            IconButton(
                                onClick = { runSearch(searchMode, forceStudioBias = true) },
                                modifier = Modifier.size(34.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Refresh,
                                    contentDescription = stringResource(R.string.music_search_refresh),
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(20.dp),
                                )
                            }
                        }
                    }

                    if (showBulkInput) {
                        Spacer(modifier = Modifier.height(8.dp))
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerLow,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column(modifier = Modifier.padding(12.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(
                                        text = stringResource(R.string.music_bulk_toggle),
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = FontWeight.Bold,
                                    )
                                    TextButton(
                                        onClick = {
                                            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                                            val clip = cm?.primaryClip?.getItemAt(0)?.coerceToText(context)?.toString().orEmpty()
                                            if (clip.isNotBlank()) bulkText = clip
                                        },
                                    ) {
                                        Icon(Icons.Default.ContentPaste, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(modifier = Modifier.width(4.dp))
                                        Text(stringResource(R.string.paste))
                                    }
                                }
                                OutlinedTextField(
                                    value = bulkText,
                                    onValueChange = { bulkText = it },
                                    placeholder = { Text(stringResource(R.string.music_bulk_hint)) },
                                    minLines = 3,
                                    maxLines = 6,
                                    modifier = Modifier.fillMaxWidth(),
                                    shape = RoundedCornerShape(12.dp),
                                )
                                Spacer(modifier = Modifier.height(8.dp))
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Button(
                                        onClick = {
                                            if (bulkText.isBlank()) return@Button
                                            scope.launch {
                                                busyMessage = context.getString(R.string.music_resolving_bulk)
                                                try {
                                                    val items = radioEngine.resolveBulkQueries(
                                                        rawBulkInput = bulkText,
                                                        localHistory = localEntities,
                                                        searchMode = searchMode,
                                                    )
                                                    if (items.isEmpty()) {
                                                        Toast.makeText(context, context.getString(R.string.music_no_results), Toast.LENGTH_SHORT).show()
                                                    } else if (audioQueue.isNotEmpty()) {
                                                        pendingBulkQueueReplace = PendingBulkQueueReplace(
                                                            resolvedItems = items,
                                                            radioSeeds = null,
                                                        )
                                                    } else {
                                                        PlaybackService.playQueue(context, items, 0)
                                                        selectedTab = 1
                                                    }
                                                } finally {
                                                    busyMessage = null
                                                }
                                            }
                                        },
                                        enabled = bulkText.isNotBlank() && busyMessage == null,
                                        modifier = Modifier.weight(1f),
                                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 10.dp),
                                    ) {
                                        Text(stringResource(R.string.music_bulk_play), maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    }
                                    FilledTonalButton(
                                        onClick = {
                                            if (bulkText.isBlank()) return@FilledTonalButton
                                            scope.launch {
                                                busyMessage = context.getString(R.string.music_resolving_bulk)
                                                try {
                                                    val resolved = radioEngine.resolveBulkQueries(
                                                        rawBulkInput = bulkText,
                                                        localHistory = localEntities,
                                                        searchMode = searchMode,
                                                    )
                                                    val seeds = resolved.take(5).map { it.displayTitle }.ifEmpty {
                                                        SmartRadioEngine.parseBulkInput(bulkText).take(5)
                                                    }
                                                    if (audioQueue.isNotEmpty()) {
                                                        pendingBulkQueueReplace = PendingBulkQueueReplace(
                                                            resolvedItems = resolved,
                                                            radioSeeds = seeds,
                                                        )
                                                    } else {
                                                        launchRadioFromSeeds(seeds, appendExistingItems = resolved)
                                                    }
                                                } finally {
                                                    busyMessage = null
                                                }
                                            }
                                        },
                                        enabled = bulkText.isNotBlank() && busyMessage == null,
                                        modifier = Modifier.weight(1f),
                                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 10.dp),
                                    ) {
                                        Text(stringResource(R.string.music_bulk_radio), maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    }
                                    OutlinedButton(
                                        onClick = {
                                            if (bulkText.isBlank()) return@OutlinedButton
                                            scope.launch {
                                                busyMessage = context.getString(R.string.music_resolving_bulk)
                                                try {
                                                    val items = radioEngine.resolveBulkQueries(
                                                        rawBulkInput = bulkText,
                                                        localHistory = localEntities,
                                                        searchMode = searchMode,
                                                    )
                                                    if (items.isEmpty()) {
                                                        Toast.makeText(context, context.getString(R.string.music_no_results), Toast.LENGTH_SHORT).show()
                                                    } else {
                                                        val downloadable = items.filter {
                                                            !it.isLocalAvailable && it.sourceUrl.startsWith("http", ignoreCase = true)
                                                        }
                                                        if (downloadable.isEmpty()) {
                                                            Toast.makeText(
                                                                context,
                                                                context.getString(R.string.music_no_downloadable_tracks),
                                                                Toast.LENGTH_SHORT,
                                                            ).show()
                                                        } else {
                                                            pendingBatchDownload = PendingBatchDownload(
                                                                titles = downloadable.map { it.displayTitle },
                                                                urls = downloadable.map { it.sourceUrl },
                                                                skippedCount = items.size - downloadable.size,
                                                            )
                                                        }
                                                    }
                                                } finally {
                                                    busyMessage = null
                                                }
                                            }
                                        },
                                        enabled = bulkText.isNotBlank() && busyMessage == null,
                                        modifier = Modifier.weight(1f),
                                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 10.dp),
                                    ) {
                                        Text(stringResource(R.string.music_bulk_download), maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    }
                                }
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(10.dp))

                    if (isSearching || isLoadingDetail) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .weight(1f),
                            contentAlignment = Alignment.Center,
                        ) {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                CircularProgressIndicator()
                                if (isLoadingDetail) {
                                    Text(
                                        text = stringResource(R.string.music_artist_loading),
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                    } else if (activeAlbumDetail != null) {
                        val album = activeAlbumDetail!!
                        AlbumDetailSection(
                            album = album,
                            modifier = Modifier.weight(1f),
                            onBack = { activeAlbumDetail = null },
                            onPlayAll = {
                                val items = album.tracks.map { toQueueItem(it, album.title) }
                                if (items.isNotEmpty()) {
                                    if (audioQueue.isNotEmpty()) {
                                        pendingBulkQueueReplace = PendingBulkQueueReplace(
                                            resolvedItems = items,
                                            radioSeeds = null,
                                        )
                                    } else {
                                        PlaybackService.playQueue(context, items, 0)
                                        selectedTab = 1
                                    }
                                }
                            },
                            onEnqueueAll = {
                                val items = album.tracks.map { toQueueItem(it, album.title) }
                                if (items.isNotEmpty()) {
                                    PlaybackService.enqueueAll(context, items)
                                    Toast.makeText(context, context.getString(R.string.music_add_queue), Toast.LENGTH_SHORT).show()
                                    selectedTab = 1
                                }
                            },
                            onDownloadAll = {
                                val items = album.tracks.map { toQueueItem(it, album.title) }
                                val downloadable = items.filter {
                                    !it.isLocalAvailable && it.sourceUrl.startsWith("http", ignoreCase = true)
                                }
                                if (downloadable.isEmpty()) {
                                    Toast.makeText(context, context.getString(R.string.music_no_downloadable_tracks), Toast.LENGTH_SHORT).show()
                                } else {
                                    pendingBatchDownload = PendingBatchDownload(
                                        titles = downloadable.map { it.displayTitle },
                                        urls = downloadable.map { it.sourceUrl },
                                        skippedCount = items.size - downloadable.size,
                                    )
                                }
                            },
                            onPlayTrack = { track ->
                                PlaybackService.playNow(context, toQueueItem(track, album.title))
                                selectedTab = 1
                            },
                            onPlayNextTrack = { track ->
                                PlaybackService.playNext(context, toQueueItem(track, album.title))
                                Toast.makeText(context, context.getString(R.string.music_play_next), Toast.LENGTH_SHORT).show()
                            },
                            onEnqueueTrack = { track ->
                                PlaybackService.enqueue(context, toQueueItem(track, album.title))
                                Toast.makeText(context, context.getString(R.string.music_add_queue), Toast.LENGTH_SHORT).show()
                            },
                            onStartTrackRadio = { track ->
                                val item = toQueueItem(track, album.title)
                                launchRadioFromSeeds(listOf(track.displayTitle), appendExistingItems = listOf(item))
                            },
                            isTrackLiked = { track ->
                                isLikedTrackState(track.watchUrl, track.artist, track.title)
                            },
                            onToggleLikeTrack = { track ->
                                toggleLikeAndToast(toQueueItem(track, album.title))
                            },
                            onSaveTrackToPlaylist = { track ->
                                trackPendingSaveToPlaylist = toQueueItem(track, album.title)
                            },
                            onViewArtistLink = { link ->
                                selectedTab = 0
                                openArtistLink(link)
                            },
                            onShareTrack = { track ->
                                shareAudioTrack(track.title, track.artist, track.watchUrl)
                            },
                            onDownloadTrack = { track ->
                                onDownloadSingleAudio(track.watchUrl, track.displayTitle)
                            },
                        )
                    } else if (activeArtistProfile != null) {
                        val profile = activeArtistProfile!!
                        ArtistProfileSection(
                            profile = profile,
                            modifier = Modifier.weight(1f),
                            onBack = {
                                if (artistHistoryStack.isNotEmpty()) {
                                    activeArtistProfile = artistHistoryStack.last()
                                    artistHistoryStack = artistHistoryStack.dropLast(1)
                                } else {
                                    activeArtistProfile = null
                                }
                            },
                            onStartArtistRadio = {
                                val topSeedTrack = profile.topSongs.firstOrNull()
                                if (topSeedTrack != null) {
                                    val seedItems = profile.topSongs.take(2).map { toQueueItem(it, "YouTube Music") }
                                    launchRadioFromSeeds(
                                        seeds = seedItems.map { it.displayTitle },
                                        appendExistingItems = listOf(seedItems.first()),
                                    )
                                } else {
                                    launchRadioFromSeeds(listOf(profile.name))
                                }
                            },
                            onPlayAllTopSongs = {
                                val items = profile.topSongs.map { toQueueItem(it, "YouTube Music") }
                                if (items.isNotEmpty()) {
                                    if (audioQueue.isNotEmpty()) {
                                        pendingBulkQueueReplace = PendingBulkQueueReplace(
                                            resolvedItems = items,
                                            radioSeeds = null,
                                        )
                                    } else {
                                        PlaybackService.playQueue(context, items, 0)
                                        selectedTab = 1
                                    }
                                }
                            },
                            onEnqueueAllTopSongs = {
                                val items = profile.topSongs.map { toQueueItem(it, "YouTube Music") }
                                if (items.isNotEmpty()) {
                                    PlaybackService.enqueueAll(context, items)
                                    Toast.makeText(context, context.getString(R.string.music_add_queue), Toast.LENGTH_SHORT).show()
                                    selectedTab = 1
                                }
                            },
                            onDownloadAllTopSongs = {
                                val items = profile.topSongs.map { toQueueItem(it, "YouTube Music") }
                                val downloadable = items.filter {
                                    !it.isLocalAvailable && it.sourceUrl.startsWith("http", ignoreCase = true)
                                }
                                if (downloadable.isEmpty()) {
                                    Toast.makeText(context, context.getString(R.string.music_no_downloadable_tracks), Toast.LENGTH_SHORT).show()
                                } else {
                                    pendingBatchDownload = PendingBatchDownload(
                                        titles = downloadable.map { it.displayTitle },
                                        urls = downloadable.map { it.sourceUrl },
                                        skippedCount = items.size - downloadable.size,
                                    )
                                }
                            },
                            onPlayTrack = { track ->
                                PlaybackService.playNow(context, toQueueItem(track, "YouTube Music"))
                                selectedTab = 1
                            },
                            onPlayNextTrack = { track ->
                                PlaybackService.playNext(context, toQueueItem(track, "YouTube Music"))
                                Toast.makeText(context, context.getString(R.string.music_play_next), Toast.LENGTH_SHORT).show()
                            },
                            onEnqueueTrack = { track ->
                                PlaybackService.enqueue(context, toQueueItem(track, "YouTube Music"))
                                Toast.makeText(context, context.getString(R.string.music_add_queue), Toast.LENGTH_SHORT).show()
                            },
                            onStartTrackRadio = { track ->
                                val item = toQueueItem(track, "YouTube Music")
                                launchRadioFromSeeds(listOf(track.displayTitle), appendExistingItems = listOf(item))
                            },
                            isTrackLiked = { track ->
                                isLikedTrackState(track.watchUrl, track.artist, track.title)
                            },
                            onToggleLikeTrack = { track ->
                                toggleLikeAndToast(toQueueItem(track, "YouTube Music"))
                            },
                            onSaveTrackToPlaylist = { track ->
                                trackPendingSaveToPlaylist = toQueueItem(track, "YouTube Music")
                            },
                            onViewArtistLink = { link ->
                                selectedTab = 0
                                openArtistLink(link)
                            },
                            onGoToAlbum = { track ->
                                openAlbumFromTrack(
                                    albumTitle = track.album,
                                    albumBrowseId = track.albumBrowseId,
                                    artist = track.artist,
                                    title = track.title,
                                    thumbnailUrl = track.thumbnailUrl,
                                )
                            },
                            onShareTrack = { track ->
                                shareAudioTrack(track.title, track.artist, track.watchUrl)
                            },
                            onDownloadTrack = { track ->
                                onDownloadSingleAudio(track.watchUrl, track.displayTitle)
                            },
                            onOpenAlbum = { album -> openAlbumDetail(album) },
                            onOpenRelatedArtist = { rel -> openArtistProfile(rel, pushCurrentToStack = true) },
                        )
                    } else if (searchMode == MusicSearchMode.ARTISTS && artistResults.isNotEmpty()) {
                        LazyColumn(
                            state = searchListState,
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                            contentPadding = PaddingValues(bottom = 20.dp),
                        ) {
                            items(artistResults, key = { it.browseId }) { artist ->
                                ArtistSearchResultRow(
                                    artist = artist,
                                    onClick = { openArtistProfile(artist) },
                                )
                            }
                        }
                    } else if (searchResults.isEmpty() && artistResults.isEmpty() && hasSearchedOnce) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .weight(1f),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = stringResource(R.string.music_no_results),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    } else {
                        val collectionTitle = loadedCollectionTitle
                        if (!collectionTitle.isNullOrBlank() && searchResults.isNotEmpty()) {
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.55f),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(bottom = 8.dp),
                            ) {
                                Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
                                    Text(
                                        text = collectionTitle,
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.Bold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        text = stringResource(R.string.music_playlist_loaded_tracks, searchResults.size),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                    Spacer(modifier = Modifier.height(8.dp))
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        Button(
                                            onClick = {
                                                val items = searchResults.map { toQueueItem(it, "YouTube Playlist") }
                                                if (audioQueue.isNotEmpty()) {
                                                    pendingBulkQueueReplace = PendingBulkQueueReplace(
                                                        resolvedItems = items,
                                                        radioSeeds = null,
                                                    )
                                                } else {
                                                    PlaybackService.playQueue(context, items, 0)
                                                    selectedTab = 1
                                                }
                                            },
                                            modifier = Modifier.weight(1f),
                                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp),
                                        ) {
                                            Text(stringResource(R.string.music_playlist_play_all), maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        }
                                        FilledTonalButton(
                                            onClick = {
                                                val items = searchResults.map { toQueueItem(it, "YouTube Playlist") }
                                                PlaybackService.enqueueAll(context, items)
                                                Toast.makeText(context, context.getString(R.string.music_add_queue), Toast.LENGTH_SHORT).show()
                                                selectedTab = 1
                                            },
                                            modifier = Modifier.weight(1f),
                                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp),
                                        ) {
                                            Text(stringResource(R.string.music_playlist_add_all), maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        }
                                        OutlinedButton(
                                            onClick = {
                                                val items = searchResults.map { toQueueItem(it, "YouTube Playlist") }
                                                val downloadable = items.filter {
                                                    !it.isLocalAvailable && it.sourceUrl.startsWith("http", ignoreCase = true)
                                                }
                                                if (downloadable.isEmpty()) {
                                                    Toast.makeText(context, context.getString(R.string.music_no_downloadable_tracks), Toast.LENGTH_SHORT).show()
                                                } else {
                                                    pendingBatchDownload = PendingBatchDownload(
                                                        titles = downloadable.map { it.displayTitle },
                                                        urls = downloadable.map { it.sourceUrl },
                                                        skippedCount = items.size - downloadable.size,
                                                    )
                                                }
                                            },
                                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                                        ) {
                                            Icon(Icons.Default.Download, contentDescription = stringResource(R.string.music_bulk_download), modifier = Modifier.size(18.dp))
                                        }
                                    }
                                }
                            }
                        }

                        LazyColumn(
                            state = searchListState,
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                            contentPadding = PaddingValues(bottom = 20.dp),
                        ) {
                            val labelOverride = if (!collectionTitle.isNullOrBlank()) "YouTube Playlist" else null
                            val inlineArt = if (collectionTitle.isNullOrBlank()) inlineArtistMatch else null
                            val inlineArtistList = inlineArt?.first.orEmpty()
                            val insertArtistAtTop = inlineArt?.second == true
                            val insertArtistAfterFirst = inlineArtistList.isNotEmpty() && !insertArtistAtTop

                            if (inlineArtistList.isNotEmpty() && insertArtistAtTop) {
                                items(inlineArtistList, key = { "inline_artist_top_${it.browseId}" }) { art ->
                                    ArtistSearchResultRow(
                                        artist = art,
                                        showArtistTypePrefix = true,
                                        onClick = { openArtistProfile(art) },
                                    )
                                }
                            }

                            itemsIndexed(searchResults, key = { _, it -> it.videoId }) { idx, result ->
                                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    SearchResultRow(
                                        result = result,
                                        isLiked = isLikedTrackState(result.watchUrl, result.artist, result.title),
                                        onPlayNow = {
                                            PlaybackService.playNow(context, toQueueItem(result, labelOverride))
                                            selectedTab = 1
                                        },
                                        onPlayNext = {
                                            PlaybackService.playNext(context, toQueueItem(result, labelOverride))
                                            Toast.makeText(context, context.getString(R.string.music_play_next), Toast.LENGTH_SHORT).show()
                                        },
                                        onAddQueue = {
                                            PlaybackService.enqueue(context, toQueueItem(result, labelOverride))
                                            Toast.makeText(context, context.getString(R.string.music_add_queue), Toast.LENGTH_SHORT).show()
                                        },
                                        onStartRadio = {
                                            val item = toQueueItem(result, labelOverride)
                                            val seedText = result.fullTrackSearchQuery?.takeIf { it.isNotBlank() }
                                                ?: result.displayTitle
                                            launchRadioFromSeeds(listOf(seedText), appendExistingItems = listOf(item))
                                        },
                                        onToggleLike = {
                                            toggleLikeAndToast(toQueueItem(result, labelOverride))
                                        },
                                        onSaveToPlaylist = {
                                            trackPendingSaveToPlaylist = toQueueItem(result, labelOverride)
                                        },
                                        onViewArtistLink = if (!result.isTikTok) {
                                            { link -> openArtistLink(link) }
                                        } else null,
                                        onGoToAlbum = if (!result.isTikTok && (result.albumBrowseId != null || result.album.isNotBlank())) {
                                            {
                                                openAlbumFromTrack(
                                                    albumTitle = result.album,
                                                    albumBrowseId = result.albumBrowseId,
                                                    artist = result.artist,
                                                    title = result.title,
                                                    thumbnailUrl = result.thumbnailUrl,
                                                )
                                            }
                                        } else null,
                                        onShare = {
                                            shareAudioTrack(result.title, result.artist, result.watchUrl)
                                        },
                                        onFindFullOnYtm = result.fullTrackSearchQuery?.takeIf { result.isTikTok && it.isNotBlank() }?.let { fullQuery ->
                                            {
                                                searchQuery = fullQuery
                                                searchMode = MusicSearchMode.YOUTUBE_MUSIC
                                                runSearch(MusicSearchMode.YOUTUBE_MUSIC)
                                            }
                                        },
                                        onDownload = {
                                            onDownloadSingleAudio(result.watchUrl, result.displayTitle)
                                        },
                                    )
                                    if (idx == 0 && insertArtistAfterFirst) {
                                        inlineArtistList.forEach { art ->
                                            ArtistSearchResultRow(
                                                artist = art,
                                                showArtistTypePrefix = true,
                                                onClick = { openArtistProfile(art) },
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                1 -> {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = stringResource(R.string.music_infinite_radio),
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.SemiBold,
                                )
                                Text(
                                    text = stringResource(R.string.music_infinite_radio_desc),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                if (playbackState.isRefillingRadio) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(18.dp),
                                        strokeWidth = 2.dp,
                                    )
                                    Spacer(modifier = Modifier.width(10.dp))
                                }
                                Switch(
                                    checked = playbackState.infiniteRadioEnabled,
                                    onCheckedChange = { PlaybackService.setInfiniteRadioEnabled(it) },
                                )
                            }
                        }
                    }

                    if (playbackState.infiniteRadioEnabled) {
                        Spacer(modifier = Modifier.height(6.dp))
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            val moodItems = listOf(
                                RadioMood.NORMAL to R.string.music_radio_mood_normal,
                                RadioMood.FAMILIAR to R.string.music_radio_mood_familiar,
                                RadioMood.DISCOVER to R.string.music_radio_mood_discover,
                                RadioMood.POPULAR to R.string.music_radio_mood_popular,
                                RadioMood.DEEP_CUTS to R.string.music_radio_mood_deep_cuts,
                            )
                            moodItems.forEach { (mood, labelRes) ->
                                FilterChip(
                                    selected = radioMood == mood,
                                    onClick = {
                                        if (radioMood != mood) {
                                            MusicRadioRepository.setRadioMood(mood)
                                            PlaybackService.clearRadioSessionContinuation()
                                        }
                                    },
                                    label = {
                                        Text(
                                            text = stringResource(labelRes),
                                            style = MaterialTheme.typography.labelSmall,
                                            maxLines = 1,
                                        )
                                    },
                                )
                            }
                        }
                    }

                    if (audioQueue.isNotEmpty()) {
                        Spacer(modifier = Modifier.height(8.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            FilledTonalButton(
                                onClick = {
                                    newPlaylistName = audioQueue.firstOrNull()?.displayTitle?.take(30).orEmpty()
                                    showSavePlaylistDialog = true
                                },
                                modifier = Modifier.weight(1f),
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                            ) {
                                Icon(Icons.Default.BookmarkAdd, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text(stringResource(R.string.music_save_playlist), maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            OutlinedButton(
                                onClick = {
                                    val downloadable = audioQueue.filter {
                                        !it.isLocalAvailable && it.sourceUrl.startsWith("http", ignoreCase = true)
                                    }
                                    if (downloadable.isEmpty()) {
                                        Toast.makeText(
                                            context,
                                            context.getString(R.string.music_no_downloadable_tracks),
                                            Toast.LENGTH_SHORT,
                                        ).show()
                                    } else {
                                        pendingBatchDownload = PendingBatchDownload(
                                            titles = downloadable.map { it.displayTitle },
                                            urls = downloadable.map { it.sourceUrl },
                                            skippedCount = audioQueue.size - downloadable.size,
                                        )
                                    }
                                },
                                modifier = Modifier.weight(1f),
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                            ) {
                                Icon(Icons.Default.Download, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text(stringResource(R.string.music_bulk_download), maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            IconButton(onClick = { showClearQueueConfirm = true }) {
                                Icon(Icons.Default.Delete, contentDescription = stringResource(R.string.mini_player_stop))
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(8.dp))

                    if (audioQueue.isEmpty()) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .weight(1f),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = stringResource(R.string.music_empty_queue),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    } else {
                        var draggedItemKey by remember { mutableStateOf<String?>(null) }
                        var draggingOffsetY by remember { mutableFloatStateOf(0f) }
                        var settlingItemKey by remember { mutableStateOf<String?>(null) }
                        val settlingOffsetY = remember { Animatable(0f) }
                        val canReorder = audioQueue.size > 1

                        fun evaluateDragSwaps(key: String) {
                            repeat(4) {
                                val visibleItems = upNextListState.layoutInfo.visibleItemsInfo
                                val currentInfo = visibleItems.firstOrNull { it.key == key } ?: return
                                val currentIdx = currentInfo.index
                                val draggedCenterY = currentInfo.offset + draggingOffsetY + currentInfo.size / 2f

                                val targetInfo = if (draggingOffsetY > 0f) {
                                    visibleItems.firstOrNull { info ->
                                        info.index == currentIdx + 1 &&
                                            draggedCenterY > info.offset + info.size / 2f
                                    }
                                } else if (draggingOffsetY < 0f) {
                                    visibleItems.firstOrNull { info ->
                                        info.index == currentIdx - 1 &&
                                            draggedCenterY < info.offset + info.size / 2f
                                    }
                                } else null

                                if (targetInfo == null) return
                                val targetIdx = targetInfo.index
                                val stepDelta = if (targetIdx > currentIdx) {
                                    (targetInfo.offset + targetInfo.size) - (currentInfo.offset + currentInfo.size)
                                } else {
                                    targetInfo.offset - currentInfo.offset
                                }
                                val anchorIdx = upNextListState.firstVisibleItemIndex
                                val anchorOffset = upNextListState.firstVisibleItemScrollOffset
                                if (PlaybackService.moveQueueItem(currentIdx, targetIdx)) {
                                    if (currentIdx == anchorIdx || targetIdx == anchorIdx) {
                                        upNextListState.requestScrollToItem(anchorIdx, anchorOffset)
                                    }
                                    draggingOffsetY -= stepDelta
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                } else {
                                    return
                                }
                            }
                        }

                        // Auto-focus: gulir otomatis mengikuti lagu yang sedang diputar saat berganti/masuk tab Up Next
                        LaunchedEffect(currentQueueIndex, selectedTab) {
                            if (selectedTab != 1 ||
                                currentQueueIndex !in audioQueue.indices ||
                                draggedItemKey != null ||
                                settlingItemKey != null
                            ) {
                                return@LaunchedEffect
                            }
                            val layoutInfo = upNextListState.layoutInfo
                            val activeItem = layoutInfo.visibleItemsInfo.firstOrNull { it.index == currentQueueIndex }
                            val isComfortablyVisible = activeItem != null &&
                                activeItem.offset >= layoutInfo.viewportStartOffset &&
                                (activeItem.offset + activeItem.size) <= layoutInfo.viewportEndOffset - activeItem.size * 0.25f
                            if (!isComfortablyVisible || layoutInfo.visibleItemsInfo.isEmpty()) {
                                upNextListState.animateScrollToItem((currentQueueIndex - 1).coerceAtLeast(0))
                            }
                        }

                        // Auto-scroll ke atas/bawah saat item sedang di-drag ke tepi viewport
                        LaunchedEffect(draggedItemKey) {
                            val key = draggedItemKey ?: return@LaunchedEffect
                            val edgeZonePx = with(density) { 58.dp.toPx() }
                            val maxStepPx = with(density) { 14.dp.toPx() }
                            while (draggedItemKey == key) {
                                val layoutInfo = upNextListState.layoutInfo
                                val currentInfo = layoutInfo.visibleItemsInfo.firstOrNull { it.key == key }
                                if (currentInfo != null) {
                                    val dragTop = currentInfo.offset + draggingOffsetY
                                    val dragBottom = dragTop + currentInfo.size
                                    val topTrigger = layoutInfo.viewportStartOffset + edgeZonePx
                                    val bottomTrigger = layoutInfo.viewportEndOffset - edgeZonePx
                                    val desiredScroll = when {
                                        dragBottom > bottomTrigger && upNextListState.canScrollForward -> {
                                            val ratio = ((dragBottom - bottomTrigger) / edgeZonePx).coerceIn(0.18f, 1.5f)
                                            maxStepPx * ratio
                                        }
                                        dragTop < topTrigger && upNextListState.canScrollBackward -> {
                                            val ratio = ((topTrigger - dragTop) / edgeZonePx).coerceIn(0.18f, 1.5f)
                                            -maxStepPx * ratio
                                        }
                                        else -> 0f
                                    }
                                    if (abs(desiredScroll) > 0.5f) {
                                        val scrolled = upNextListState.scrollBy(desiredScroll)
                                        if (abs(scrolled) > 0.1f) {
                                            draggingOffsetY += scrolled
                                            evaluateDragSwaps(key)
                                        }
                                    }
                                }
                                delay(16L)
                            }
                        }

                        fun finishDrag(key: String) {
                            if (draggedItemKey != key) return
                            val releaseOffset = draggingOffsetY
                            draggedItemKey = null
                            draggingOffsetY = 0f
                            if (abs(releaseOffset) > 0.5f) {
                                settlingItemKey = key
                                scope.launch(start = CoroutineStart.UNDISPATCHED) {
                                    settlingOffsetY.snapTo(releaseOffset)
                                    settlingOffsetY.animateTo(
                                        targetValue = 0f,
                                        animationSpec = spring(
                                            dampingRatio = Spring.DampingRatioLowBouncy,
                                            stiffness = Spring.StiffnessMedium,
                                        ),
                                    )
                                    if (settlingItemKey == key) {
                                        settlingItemKey = null
                                    }
                                }
                            }
                        }

                        LazyColumn(
                            state = upNextListState,
                            userScrollEnabled = draggedItemKey == null,
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                            contentPadding = PaddingValues(bottom = 20.dp),
                        ) {
                            itemsIndexed(audioQueue, key = { _, item -> item.id }) { idx, item ->
                                val isCurrent = idx == currentQueueIndex
                                val isDragging = draggedItemKey == item.id
                                val isSettling = settlingItemKey == item.id
                                val isDimmedByOtherDrag = draggedItemKey != null && !isDragging
                                val dragScale by animateFloatAsState(
                                    targetValue = if (isDragging) 1.03f else 1f,
                                    animationSpec = spring(
                                        dampingRatio = Spring.DampingRatioLowBouncy,
                                        stiffness = Spring.StiffnessMedium,
                                    ),
                                    label = "up_next_drag_scale",
                                )
                                val dragElevation by animateDpAsState(
                                    targetValue = if (isDragging) 12.dp else 0.dp,
                                    animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
                                    label = "up_next_drag_elevation",
                                )
                                val rowFocusAlpha by animateFloatAsState(
                                    targetValue = if (isDimmedByOtherDrag) 0.56f else 1f,
                                    animationSpec = tween(durationMillis = 160),
                                    label = "up_next_drag_focus_alpha",
                                )

                                fun handleVerticalDragStep(dragAmount: Float) {
                                    draggingOffsetY += dragAmount
                                    evaluateDragSwaps(item.id)
                                }

                                val dragHandleModifier = if (canReorder) {
                                    Modifier.pointerInput(item.id) {
                                        awaitEachGesture {
                                            val down = awaitFirstDown(requireUnconsumed = false)
                                            down.consume()
                                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                            if (settlingItemKey == item.id) {
                                                settlingItemKey = null
                                            }
                                            draggedItemKey = item.id
                                            draggingOffsetY = 0f
                                            try {
                                                val drag = awaitVerticalTouchSlopOrCancellation(down.id) { change, overSlop ->
                                                    change.consume()
                                                    handleVerticalDragStep(overSlop)
                                                }
                                                if (drag != null) {
                                                    verticalDrag(drag.id) { change ->
                                                        val dragAmount = change.positionChange().y
                                                        change.consume()
                                                        handleVerticalDragStep(dragAmount)
                                                    }
                                                }
                                            } finally {
                                                finishDrag(item.id)
                                            }
                                        }
                                    }
                                } else {
                                    Modifier
                                }

                                val longPressDragModifier = if (canReorder) {
                                    Modifier.pointerInput(item.id) {
                                        detectDragGesturesAfterLongPress(
                                            onDragStart = {
                                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                                if (settlingItemKey == item.id) {
                                                    settlingItemKey = null
                                                }
                                                draggedItemKey = item.id
                                                draggingOffsetY = 0f
                                            },
                                            onDragEnd = { finishDrag(item.id) },
                                            onDragCancel = { finishDrag(item.id) },
                                            onDrag = { change, dragAmount ->
                                                change.consume()
                                                handleVerticalDragStep(dragAmount.y)
                                            },
                                        )
                                    }
                                } else {
                                    Modifier
                                }

                                val activeTranslationY = when {
                                    isDragging -> draggingOffsetY
                                    isSettling -> settlingOffsetY.value
                                    else -> 0f
                                }

                                val itemContainerModifier = if (isDragging || isSettling) {
                                    Modifier
                                        .zIndex(1f)
                                        .graphicsLayer {
                                            translationY = activeTranslationY
                                            scaleX = dragScale
                                            scaleY = dragScale
                                        }
                                } else {
                                    Modifier.animateItem(
                                        placementSpec = spring(
                                            dampingRatio = Spring.DampingRatioNoBouncy,
                                            stiffness = Spring.StiffnessMediumLow,
                                        ),
                                    )
                                }

                                Box(
                                    modifier = itemContainerModifier
                                        .graphicsLayer { alpha = rowFocusAlpha }
                                        .then(longPressDragModifier),
                                ) {
                                    val itemIsLiked = isLikedTrackState(item.sourceUrl, item.artist, item.title)
                                    UpNextQueueRow(
                                        index = idx,
                                        item = item,
                                        isCurrent = isCurrent,
                                        isPlaying = isCurrent && playbackState.isPlaying,
                                        isLiked = itemIsLiked,
                                        isBeingDragged = isDragging,
                                        isRepeatMarked = playbackState.repeatMode == AudioRepeatMode.SELECTED &&
                                            item.id in playbackState.repeatTargetIds,
                                        animatedBorderEnabled = animatedBorderEnabled,
                                        isActiveSurface = isNowPlayingSurfaceActive,
                                        performanceProfile = performanceProfile,
                                        shadowElevation = dragElevation,
                                        showDragHandle = canReorder,
                                        dragHandleModifier = dragHandleModifier,
                                        onPlay = {
                                            PlaybackService.jumpToIndex(context, idx, toggleIfCurrent = true)
                                        },
                                        onToggleLike = {
                                            toggleLikeAndToast(item)
                                        },
                                        onSaveToPlaylist = {
                                            trackPendingSaveToPlaylist = item
                                        },
                                        onStartRadioFromItem = {
                                            launchRadioFromSeeds(listOf(item.displayTitle), appendExistingItems = listOf(item))
                                        },
                                        onViewArtistLink = if (PlatformDetector.detectPlatform(item.sourceUrl) != SupportedPlatform.TIKTOK) {
                                            { link ->
                                                selectedTab = 0
                                                openArtistLink(link)
                                            }
                                        } else null,
                                        onGoToAlbum = if (PlatformDetector.detectPlatform(item.sourceUrl) != SupportedPlatform.TIKTOK) {
                                            {
                                                openAlbumFromTrack(
                                                    albumTitle = item.album,
                                                    albumBrowseId = item.albumBrowseId,
                                                    artist = item.artist,
                                                    title = item.title,
                                                    thumbnailUrl = item.thumbnailUrl,
                                                )
                                            }
                                        } else null,
                                        onDownload = if (!item.isLocalAvailable && item.sourceUrl.startsWith("http", ignoreCase = true)) {
                                            { onDownloadSingleAudio(item.sourceUrl, item.displayTitle) }
                                        } else null,
                                        onShare = {
                                            shareAudioTrack(item.title, item.artist, item.sourceUrl)
                                        },
                                        onShowStats = if (isCurrent && playbackState.isActive) {
                                            { showStatsForNerdsDialog = true }
                                        } else null,
                                        onBlockArtist = {
                                            val currentTrackArtist = audioQueue.getOrNull(currentQueueIndex)?.artist.orEmpty()
                                            val currentAffected = SmartRadioEngine.primaryArtistKey(currentTrackArtist) ==
                                                SmartRadioEngine.primaryArtistKey(item.artist)
                                            val snapshot = PlaybackService.captureQueueSnapshot(
                                                wasCurrentTrackReplaced = currentAffected || audioQueue.size <= 1,
                                            )
                                            PlaybackService.blockArtistAndSkip(context, item.artist)
                                            scope.launch {
                                                snackbarHostState.currentSnackbarData?.dismiss()
                                                val result = snackbarHostState.showSnackbar(
                                                    message = context.getString(R.string.music_artist_blocked, item.artist),
                                                    actionLabel = context.getString(R.string.undo),
                                                    duration = SnackbarDuration.Long,
                                                )
                                                if (result == SnackbarResult.ActionPerformed) {
                                                    PlaybackService.restoreQueueSnapshot(
                                                        context = context,
                                                        snapshot = snapshot,
                                                        unblockArtist = item.artist,
                                                    )
                                                }
                                            }
                                        },
                                        onRemove = {
                                            val snapshot = PlaybackService.captureQueueSnapshot(
                                                wasCurrentTrackReplaced = isCurrent || audioQueue.size <= 1,
                                            )
                                            PlaybackService.removeQueueItem(context, idx)
                                            scope.launch {
                                                snackbarHostState.currentSnackbarData?.dismiss()
                                                val result = snackbarHostState.showSnackbar(
                                                    message = context.getString(R.string.music_queue_item_removed, item.displayTitle),
                                                    actionLabel = context.getString(R.string.undo),
                                                    duration = SnackbarDuration.Short,
                                                )
                                                if (result == SnackbarResult.ActionPerformed) {
                                                    PlaybackService.restoreQueueSnapshot(
                                                        context = context,
                                                        snapshot = snapshot,
                                                    )
                                                }
                                            }
                                        },
                                    )
                                }
                            }
                        }
                    }
                }

                2 -> {
                    val openedCustomPlaylist = activeSavedPlaylistId?.let { id ->
                        savedPlaylists.firstOrNull { it.id == id }
                    }
                    if (viewingLikedSongs || openedCustomPlaylist != null) {
                        val isLikedView = viewingLikedSongs
                        val detailTitle = if (isLikedView) {
                            stringResource(R.string.music_liked_songs)
                        } else {
                            openedCustomPlaylist?.name.orEmpty()
                        }
                        val detailItems = if (isLikedView) likedSongs else openedCustomPlaylist?.items.orEmpty()
                        SavedCollectionDetailSection(
                            title = detailTitle,
                            isLikedCollection = isLikedView,
                            items = detailItems,
                            modifier = Modifier.weight(1f),
                            onBack = {
                                viewingLikedSongs = false
                                activeSavedPlaylistId = null
                            },
                            onRename = openedCustomPlaylist?.let { pl ->
                                {
                                    playlistPendingRename = pl
                                    renamePlaylistText = pl.name
                                }
                            },
                            onExportJson = {
                                if (isLikedView) {
                                    pendingExportPlaylist = null
                                    pendingExportLikedOnly = true
                                    exportMusicBackupLauncher.launch(
                                        MusicPlaylistBackupManager.buildSuggestedFileName(isLikedOnly = true)
                                    )
                                } else if (openedCustomPlaylist != null) {
                                    pendingExportPlaylist = openedCustomPlaylist
                                    pendingExportLikedOnly = false
                                    exportMusicBackupLauncher.launch(
                                        MusicPlaylistBackupManager.buildSuggestedFileName(singlePlaylistName = openedCustomPlaylist.name)
                                    )
                                }
                            },
                            onExportM3u8 = {
                                if (detailItems.isNotEmpty()) {
                                    pendingM3u8Export = detailTitle to detailItems
                                    exportM3u8Launcher.launch(
                                        MusicPlaylistBackupManager.buildSuggestedFileName(
                                            singlePlaylistName = if (isLikedView) null else openedCustomPlaylist?.name,
                                            isLikedOnly = isLikedView,
                                            extension = "m3u8",
                                        )
                                    )
                                }
                            },
                            onShareText = {
                                if (detailItems.isNotEmpty()) {
                                    val shareBody = MusicPlaylistBackupManager.buildShareText(detailTitle, detailItems)
                                    val intent = Intent(Intent.ACTION_SEND).apply {
                                        type = "text/plain"
                                        putExtra(Intent.EXTRA_SUBJECT, detailTitle)
                                        putExtra(Intent.EXTRA_TEXT, shareBody)
                                    }
                                    context.startActivity(
                                        Intent.createChooser(intent, context.getString(R.string.music_backup_share_text_option))
                                    )
                                }
                            },
                            onCopyText = {
                                if (detailItems.isNotEmpty()) {
                                    val copied = MusicPlaylistBackupManager.buildCopyTracklistText(detailItems)
                                    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                                    cm?.setPrimaryClip(ClipData.newPlainText(detailTitle, copied))
                                    Toast.makeText(
                                        context,
                                        context.getString(R.string.music_backup_copied_toast),
                                        Toast.LENGTH_SHORT,
                                    ).show()
                                }
                            },
                            onPlayAll = {
                                if (detailItems.isNotEmpty()) {
                                    PlaybackService.playQueue(context, detailItems, 0)
                                    selectedTab = 1
                                }
                            },
                            onEnqueueAll = {
                                if (detailItems.isNotEmpty()) {
                                    PlaybackService.enqueueAll(context, detailItems)
                                    Toast.makeText(context, context.getString(R.string.music_add_queue), Toast.LENGTH_SHORT).show()
                                    selectedTab = 1
                                }
                            },
                            onStartRadio = {
                                if (detailItems.isNotEmpty()) {
                                    val seeds = detailItems.take(3).map { it.displayTitle }
                                    launchRadioFromSeeds(seeds, appendExistingItems = listOf(detailItems.first()))
                                }
                            },
                            onDownloadAll = {
                                val downloadable = detailItems.filter {
                                    !it.isLocalAvailable && it.sourceUrl.startsWith("http", ignoreCase = true)
                                }
                                if (downloadable.isEmpty()) {
                                    Toast.makeText(context, context.getString(R.string.music_no_downloadable_tracks), Toast.LENGTH_SHORT).show()
                                } else {
                                    pendingBatchDownload = PendingBatchDownload(
                                        titles = downloadable.map { it.displayTitle },
                                        urls = downloadable.map { it.sourceUrl },
                                        skippedCount = detailItems.size - downloadable.size,
                                    )
                                }
                            },
                            onPlayTrack = { trackIdx ->
                                if (detailItems.isNotEmpty()) {
                                    PlaybackService.playQueue(context, detailItems, trackIdx)
                                    selectedTab = 1
                                }
                            },
                            onPlayNextTrack = { track ->
                                PlaybackService.playNext(context, track)
                                Toast.makeText(context, context.getString(R.string.music_play_next), Toast.LENGTH_SHORT).show()
                            },
                            onEnqueueTrack = { track ->
                                PlaybackService.enqueue(context, track)
                                Toast.makeText(context, context.getString(R.string.music_add_queue), Toast.LENGTH_SHORT).show()
                            },
                            onSaveTrackToPlaylist = { track ->
                                trackPendingSaveToPlaylist = track
                            },
                            onRemoveTrack = { track ->
                                if (isLikedView) {
                                    toggleLikeAndToast(track)
                                } else if (openedCustomPlaylist != null) {
                                    MusicRadioRepository.removeTrackFromPlaylist(openedCustomPlaylist.id, track.id)
                                }
                            },
                            onViewArtistLink = { link ->
                                selectedTab = 0
                                openArtistLink(link)
                            },
                            onGoToAlbum = { track ->
                                openAlbumFromTrack(
                                    albumTitle = track.album,
                                    albumBrowseId = track.albumBrowseId,
                                    artist = track.artist,
                                    title = track.title,
                                    thumbnailUrl = track.thumbnailUrl,
                                )
                            },
                            onDownloadTrack = { track ->
                                onDownloadSingleAudio(track.sourceUrl, track.displayTitle)
                            },
                            onShareTrack = { track ->
                                shareAudioTrack(track.title, track.artist, track.sourceUrl)
                            },
                            onMoveTrack = { fromIndex, toIndex ->
                                if (isLikedView) {
                                    MusicRadioRepository.moveLikedSong(fromIndex, toIndex, persist = false)
                                } else {
                                    val targetPlaylistId = openedCustomPlaylist?.id
                                    if (targetPlaylistId != null) {
                                        MusicRadioRepository.moveTrackInPlaylist(
                                            playlistId = targetPlaylistId,
                                            fromIndex = fromIndex,
                                            toIndex = toIndex,
                                            persist = false,
                                        )
                                    } else {
                                        false
                                    }
                                }
                            },
                            onCommitReorder = {
                                MusicRadioRepository.persistChanges()
                            },
                        )
                    } else {
                        val hasAutoRestoreBanner = savedPlaylists.isEmpty() && likedSongs.isEmpty() && detectedAutoBackupSnapshot != null
                        val showAllFilesRestorePrompt = savedPlaylists.isEmpty() &&
                            likedSongs.isEmpty() &&
                            detectedAutoBackupSnapshot == null &&
                            com.suzu.downloader.util.StoragePermissionHelper.needsAllFilesAccessPrompt() &&
                            !hasAllFilesAccess
                        val canReorderPlaylists = savedPlaylists.size > 1
                        val playlistDragState = rememberSectionDragReorderState(
                            listState = savedListState,
                            sectionStartIndex = if (hasAutoRestoreBanner || showAllFilesRestorePrompt) 3 else 2,
                            itemCount = savedPlaylists.size,
                            onMove = { fromIndex, toIndex ->
                                MusicRadioRepository.moveSavedPlaylist(fromIndex, toIndex, persist = false)
                            },
                            onCommit = {
                                MusicRadioRepository.persistChanges()
                            },
                        )
                        LazyColumn(
                            state = savedListState,
                            userScrollEnabled = playlistDragState.draggedItemKey == null,
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                            contentPadding = PaddingValues(bottom = 24.dp),
                        ) {
                            if (hasAutoRestoreBanner) {
                                val snap = detectedAutoBackupSnapshot!!
                                item(key = "auto_backup_restore_banner") {
                                    Surface(
                                        shape = RoundedCornerShape(14.dp),
                                        color = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.72f),
                                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.tertiary.copy(alpha = 0.45f)),
                                        modifier = Modifier.fillMaxWidth(),
                                    ) {
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(horizontal = 12.dp, vertical = 12.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                                        ) {
                                            Icon(
                                                imageVector = Icons.Default.Restore,
                                                contentDescription = null,
                                                tint = MaterialTheme.colorScheme.onTertiaryContainer,
                                                modifier = Modifier.size(24.dp),
                                            )
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text(
                                                    text = stringResource(R.string.music_auto_backup_found_title),
                                                    style = MaterialTheme.typography.titleSmall,
                                                    fontWeight = FontWeight.Bold,
                                                    color = MaterialTheme.colorScheme.onTertiaryContainer,
                                                )
                                                Text(
                                                    text = stringResource(
                                                        R.string.music_auto_backup_found_desc,
                                                        snap.payload.savedPlaylists.size,
                                                        snap.payload.totalPlaylistTracks,
                                                        snap.payload.likedSongs.size,
                                                    ),
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = MaterialTheme.colorScheme.onTertiaryContainer.copy(alpha = 0.85f),
                                                )
                                            }
                                            Button(
                                                enabled = !isAutoBackupBusy,
                                                onClick = {
                                                    isAutoBackupBusy = true
                                                    scope.launch {
                                                        val res = MusicPlaylistBackupManager.applyImportedPayload(
                                                            context = context,
                                                            payload = snap.payload,
                                                            mergeExisting = true,
                                                        )
                                                        isAutoBackupBusy = false
                                                        if (res.isSuccess) {
                                                            val summary = res.getOrNull()!!
                                                            val msg = if (summary.relinkedLocalTracks > 0) {
                                                                context.getString(
                                                                    R.string.music_backup_import_success_relinked,
                                                                    summary.playlistsImported,
                                                                    summary.tracksAdded,
                                                                    summary.likedSongsAdded,
                                                                    summary.relinkedLocalTracks,
                                                                )
                                                            } else {
                                                                context.getString(
                                                                    R.string.music_backup_import_success,
                                                                    summary.playlistsImported,
                                                                    summary.tracksAdded,
                                                                    summary.likedSongsAdded,
                                                                )
                                                            }
                                                            Toast.makeText(context, msg, Toast.LENGTH_LONG).show()
                                                        } else {
                                                            val err = res.exceptionOrNull()?.localizedMessage ?: ""
                                                            Toast.makeText(
                                                                context,
                                                                context.getString(R.string.music_backup_import_failed, err),
                                                                Toast.LENGTH_LONG,
                                                            ).show()
                                                        }
                                                    }
                                                },
                                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                                                shape = RoundedCornerShape(10.dp),
                                            ) {
                                                Text(
                                                    text = stringResource(R.string.music_auto_backup_restore_now),
                                                    style = MaterialTheme.typography.labelSmall,
                                                    fontWeight = FontWeight.Bold,
                                                    maxLines = 1,
                                                )
                                            }
                                        }
                                    }
                                }
                            } else if (showAllFilesRestorePrompt) {
                                item(key = "all_files_restore_prompt_banner") {
                                    Surface(
                                        shape = RoundedCornerShape(14.dp),
                                        color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.65f),
                                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.secondary.copy(alpha = 0.35f)),
                                        modifier = Modifier.fillMaxWidth(),
                                    ) {
                                        Column(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(horizontal = 12.dp, vertical = 12.dp),
                                            verticalArrangement = Arrangement.spacedBy(8.dp),
                                        ) {
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Default.Restore,
                                                    contentDescription = null,
                                                    tint = MaterialTheme.colorScheme.onSecondaryContainer,
                                                    modifier = Modifier.size(22.dp),
                                                )
                                                Column(modifier = Modifier.weight(1f)) {
                                                    Text(
                                                        text = stringResource(R.string.music_auto_restore_all_files_title),
                                                        style = MaterialTheme.typography.titleSmall,
                                                        fontWeight = FontWeight.Bold,
                                                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                                                    )
                                                    Text(
                                                        text = stringResource(R.string.music_auto_restore_all_files_desc),
                                                        style = MaterialTheme.typography.labelSmall,
                                                        color = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.85f),
                                                    )
                                                }
                                            }
                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                            ) {
                                                Button(
                                                    onClick = {
                                                        com.suzu.downloader.util.StoragePermissionHelper.openAllFilesAccessSettings(context)
                                                    },
                                                    modifier = Modifier.weight(1f),
                                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                                                    shape = RoundedCornerShape(10.dp),
                                                ) {
                                                    Text(
                                                        text = stringResource(R.string.music_auto_restore_grant_access),
                                                        style = MaterialTheme.typography.labelSmall,
                                                        fontWeight = FontWeight.Bold,
                                                        maxLines = 1,
                                                    )
                                                }
                                                OutlinedButton(
                                                    onClick = {
                                                        importMusicBackupLauncher.launch(
                                                            arrayOf("application/json", "*/*")
                                                        )
                                                    },
                                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                                                    shape = RoundedCornerShape(10.dp),
                                                ) {
                                                    Text(
                                                        text = stringResource(R.string.music_auto_restore_pick_file),
                                                        style = MaterialTheme.typography.labelSmall,
                                                        maxLines = 1,
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                            // Kartu khusus Lagu Disukai (Liked Songs)
                            item(key = "liked_songs_card") {
                                Surface(
                                    shape = RoundedCornerShape(14.dp),
                                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable { viewingLikedSongs = true },
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 12.dp, vertical = 12.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .size(44.dp)
                                                .clip(RoundedCornerShape(10.dp))
                                                .background(MaterialTheme.colorScheme.primary),
                                            contentAlignment = Alignment.Center,
                                        ) {
                                            Icon(
                                                imageVector = Icons.Default.Favorite,
                                                contentDescription = null,
                                                tint = MaterialTheme.colorScheme.onPrimary,
                                                modifier = Modifier.size(22.dp),
                                            )
                                        }
                                        Spacer(modifier = Modifier.width(12.dp))
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = stringResource(R.string.music_liked_songs),
                                                style = MaterialTheme.typography.titleSmall,
                                                fontWeight = FontWeight.Bold,
                                            )
                                            Text(
                                                text = stringResource(R.string.music_tracks_count, likedSongs.size),
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            )
                                        }
                                        if (likedSongs.isNotEmpty()) {
                                            IconButton(onClick = {
                                                PlaybackService.playQueue(context, likedSongs, 0)
                                                selectedTab = 1
                                            }) {
                                                Icon(Icons.Default.PlayArrow, contentDescription = stringResource(R.string.music_play_now))
                                            }
                                            IconButton(onClick = {
                                                val seeds = likedSongs.take(3).map { it.displayTitle }
                                                launchRadioFromSeeds(seeds, appendExistingItems = listOf(likedSongs.first()))
                                            }) {
                                                Icon(Icons.Default.Radio, contentDescription = stringResource(R.string.music_start_radio))
                                            }
                                        }
                                        Icon(
                                            imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                }
                            }

                            item(key = "saved_playlists_header") {
                                Spacer(modifier = Modifier.height(4.dp))
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    Text(
                                        text = stringResource(R.string.music_saved_playlists),
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.Bold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f),
                                    )
                                    FilledTonalButton(
                                        onClick = {
                                            importMusicBackupLauncher.launch(
                                                arrayOf(
                                                    "application/json",
                                                    "audio/x-mpegurl",
                                                    "application/vnd.apple.mpegurl",
                                                    "text/plain",
                                                    "*/*",
                                                )
                                            )
                                        },
                                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                        shape = RoundedCornerShape(10.dp),
                                        modifier = Modifier.height(32.dp),
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.FileOpen,
                                            contentDescription = null,
                                            modifier = Modifier.size(15.dp),
                                        )
                                        Spacer(modifier = Modifier.width(4.dp))
                                        Text(
                                            text = stringResource(R.string.music_backup_import),
                                            style = MaterialTheme.typography.labelSmall,
                                            maxLines = 1,
                                        )
                                    }
                                    FilledTonalButton(
                                        onClick = {
                                            if (savedPlaylists.isEmpty() && likedSongs.isEmpty()) {
                                                Toast.makeText(
                                                    context,
                                                    context.getString(R.string.music_backup_export_empty),
                                                    Toast.LENGTH_SHORT,
                                                ).show()
                                            } else {
                                                pendingExportPlaylist = null
                                                pendingExportLikedOnly = false
                                                exportMusicBackupLauncher.launch(
                                                    MusicPlaylistBackupManager.buildSuggestedFileName()
                                                )
                                            }
                                        },
                                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                        shape = RoundedCornerShape(10.dp),
                                        modifier = Modifier.height(32.dp),
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.UploadFile,
                                            contentDescription = null,
                                            modifier = Modifier.size(15.dp),
                                        )
                                        Spacer(modifier = Modifier.width(4.dp))
                                        Text(
                                            text = stringResource(R.string.music_backup_export),
                                            style = MaterialTheme.typography.labelSmall,
                                            maxLines = 1,
                                        )
                                    }
                                }
                            }
                            if (savedPlaylists.isEmpty()) {
                                item(key = "saved_playlists_empty") {
                                    Text(
                                        text = stringResource(R.string.music_empty_saved),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            } else {
                                items(savedPlaylists, key = { it.id }) { pl ->
                                    val isDragging = playlistDragState.draggedItemKey == pl.id
                                    val isSettling = playlistDragState.settlingItemKey == pl.id
                                    val isDimmedByOtherDrag = playlistDragState.draggedItemKey != null && !isDragging
                                    val dragScale by animateFloatAsState(
                                        targetValue = if (isDragging) 1.03f else 1f,
                                        animationSpec = spring(
                                            dampingRatio = Spring.DampingRatioLowBouncy,
                                            stiffness = Spring.StiffnessMedium,
                                        ),
                                        label = "saved_playlist_drag_scale",
                                    )
                                    val dragElevation by animateDpAsState(
                                        targetValue = if (isDragging) 12.dp else 0.dp,
                                        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
                                        label = "saved_playlist_drag_elevation",
                                    )
                                    val rowFocusAlpha by animateFloatAsState(
                                        targetValue = if (isDimmedByOtherDrag) 0.56f else 1f,
                                        animationSpec = tween(durationMillis = 160),
                                        label = "saved_playlist_drag_focus_alpha",
                                    )
                                    val activeTranslationY = when {
                                        isDragging -> playlistDragState.draggingOffsetY
                                        isSettling -> playlistDragState.settlingOffsetY.value
                                        else -> 0f
                                    }
                                    val itemContainerModifier = if (isDragging || isSettling) {
                                        Modifier
                                            .zIndex(1f)
                                            .graphicsLayer {
                                                translationY = activeTranslationY
                                                scaleX = dragScale
                                                scaleY = dragScale
                                            }
                                    } else {
                                        Modifier.animateItem(
                                            placementSpec = spring(
                                                dampingRatio = Spring.DampingRatioNoBouncy,
                                                stiffness = Spring.StiffnessMediumLow,
                                            ),
                                        )
                                    }

                                    Box(
                                        modifier = itemContainerModifier
                                            .graphicsLayer { alpha = rowFocusAlpha }
                                            .then(playlistDragState.longPressDragModifier(pl.id, canReorderPlaylists)),
                                    ) {
                                        Surface(
                                            shape = RoundedCornerShape(12.dp),
                                            shadowElevation = dragElevation,
                                            color = if (isDragging) {
                                                MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.72f)
                                            } else {
                                                MaterialTheme.colorScheme.surfaceContainerLow
                                            },
                                            border = if (isDragging) {
                                                BorderStroke(1.8.dp, MaterialTheme.colorScheme.primary)
                                            } else {
                                                null
                                            },
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .clickable(enabled = playlistDragState.draggedItemKey == null) {
                                                    activeSavedPlaylistId = pl.id
                                                },
                                        ) {
                                            Row(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                            ) {
                                                Column(modifier = Modifier.weight(1f)) {
                                                    Text(
                                                        text = pl.name,
                                                        fontWeight = if (isDragging) FontWeight.Bold else FontWeight.SemiBold,
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis,
                                                    )
                                                    val plOfflineCount = pl.items.count { it.isLocalAvailable }
                                                    val plSubLabel = when {
                                                        pl.items.isEmpty() || plOfflineCount == 0 ->
                                                            stringResource(R.string.music_tracks_count, pl.items.size)
                                                        plOfflineCount == pl.items.size ->
                                                            "${stringResource(R.string.music_tracks_count, pl.items.size)} • ${stringResource(R.string.music_playlist_all_offline)}"
                                                        else ->
                                                            "${stringResource(R.string.music_tracks_count, pl.items.size)} • ${stringResource(R.string.music_playlist_offline_count, plOfflineCount, pl.items.size)}"
                                                    }
                                                    Text(
                                                        text = plSubLabel,
                                                        style = MaterialTheme.typography.labelSmall,
                                                        color = if (plOfflineCount > 0) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis,
                                                    )
                                                }
                                                IconButton(
                                                    onClick = {
                                                        if (pl.items.isNotEmpty()) {
                                                            PlaybackService.playQueue(context, pl.items, 0)
                                                            selectedTab = 1
                                                        }
                                                    },
                                                    modifier = Modifier.size(34.dp),
                                                ) {
                                                    Icon(
                                                        Icons.Default.PlayArrow,
                                                        contentDescription = stringResource(R.string.music_play_now),
                                                        modifier = Modifier.size(20.dp),
                                                    )
                                                }
                                                IconButton(
                                                    onClick = {
                                                        if (pl.items.isNotEmpty()) {
                                                            PlaybackService.enqueueAll(context, pl.items)
                                                            selectedTab = 1
                                                        }
                                                    },
                                                    modifier = Modifier.size(34.dp),
                                                ) {
                                                    Icon(
                                                        Icons.AutoMirrored.Filled.PlaylistPlay,
                                                        contentDescription = stringResource(R.string.music_add_queue),
                                                        modifier = Modifier.size(20.dp),
                                                    )
                                                }
                                                IconButton(
                                                    onClick = {
                                                        playlistPendingRename = pl
                                                        renamePlaylistText = pl.name
                                                    },
                                                    modifier = Modifier.size(34.dp),
                                                ) {
                                                    Icon(
                                                        Icons.Default.Edit,
                                                        contentDescription = stringResource(R.string.music_rename_playlist),
                                                        modifier = Modifier.size(18.dp),
                                                    )
                                                }
                                                IconButton(
                                                    onClick = { playlistPendingDelete = pl },
                                                    modifier = Modifier.size(34.dp),
                                                ) {
                                                    Icon(
                                                        Icons.Default.Delete,
                                                        contentDescription = stringResource(R.string.delete_history_item),
                                                        modifier = Modifier.size(18.dp),
                                                    )
                                                }
                                                if (canReorderPlaylists) {
                                                    Box(
                                                        modifier = playlistDragState
                                                            .dragHandleModifier(pl.id, enabled = true)
                                                            .size(30.dp),
                                                        contentAlignment = Alignment.Center,
                                                    ) {
                                                        Icon(
                                                            imageVector = Icons.Default.DragHandle,
                                                            contentDescription = stringResource(R.string.sniffer_drag_reorder),
                                                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                                            modifier = Modifier.size(18.dp),
                                                        )
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                            }

                            item(key = "local_music_folders_header") {
                                Spacer(modifier = Modifier.height(8.dp))
                                HorizontalDivider()
                                Spacer(modifier = Modifier.height(8.dp))
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    Text(
                                        text = stringResource(R.string.music_local_section_title),
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.Bold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f),
                                    )
                                    FilledTonalButton(
                                        enabled = !isLocalMusicBusy,
                                        onClick = {
                                            pickLocalAudioFilesLauncher.launch(arrayOf("audio/*"))
                                        },
                                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                        shape = RoundedCornerShape(10.dp),
                                        modifier = Modifier.height(32.dp),
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.Audiotrack,
                                            contentDescription = null,
                                            modifier = Modifier.size(15.dp),
                                        )
                                        Spacer(modifier = Modifier.width(4.dp))
                                        Text(
                                            text = stringResource(R.string.music_local_pick_files),
                                            style = MaterialTheme.typography.labelSmall,
                                            maxLines = 1,
                                        )
                                    }
                                    FilledTonalButton(
                                        enabled = !isLocalMusicBusy,
                                        onClick = {
                                            linkLocalMusicFolderLauncher.launch(null)
                                        },
                                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                        shape = RoundedCornerShape(10.dp),
                                        modifier = Modifier.height(32.dp),
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.FolderOpen,
                                            contentDescription = null,
                                            modifier = Modifier.size(15.dp),
                                        )
                                        Spacer(modifier = Modifier.width(4.dp))
                                        Text(
                                            text = stringResource(R.string.music_local_link_folder),
                                            style = MaterialTheme.typography.labelSmall,
                                            maxLines = 1,
                                        )
                                    }
                                }
                            }

                            if (linkedLocalFolders.isEmpty()) {
                                item(key = "local_music_folders_empty") {
                                    Text(
                                        text = stringResource(R.string.music_local_empty_hint),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            } else {
                                items(linkedLocalFolders, key = { "local_folder_${it.id}" }) { folder ->
                                    LinkedLocalMusicFolderCard(
                                        folder = folder,
                                        isBusy = isLocalMusicBusy,
                                        onPlayFolder = {
                                            scope.launch {
                                                isLocalMusicBusy = true
                                                val scan = com.suzu.downloader.util.LocalMediaScanner.scanLocalAudioFolder(
                                                    context = context,
                                                    treeUri = android.net.Uri.parse(folder.treeUri),
                                                )
                                                isLocalMusicBusy = false
                                                when {
                                                    scan.isAccessDenied -> {
                                                        Toast.makeText(
                                                            context,
                                                            context.getString(R.string.music_local_folder_access_lost),
                                                            Toast.LENGTH_LONG,
                                                        ).show()
                                                    }
                                                    scan.items.isEmpty() -> {
                                                        MusicRadioRepository.updateLinkedFolderTrackCount(folder.id, 0, scan.folderName)
                                                        Toast.makeText(
                                                            context,
                                                            context.getString(R.string.music_local_empty_folder),
                                                            Toast.LENGTH_SHORT,
                                                        ).show()
                                                    }
                                                    else -> {
                                                        MusicRadioRepository.updateLinkedFolderTrackCount(
                                                            folder.id,
                                                            scan.items.size,
                                                            scan.folderName,
                                                        )
                                                        PlaybackService.playQueue(context, scan.items, 0)
                                                        Toast.makeText(
                                                            context,
                                                            context.getString(
                                                                R.string.music_local_playing_folder,
                                                                scan.folderName,
                                                                scan.items.size,
                                                            ),
                                                            Toast.LENGTH_SHORT,
                                                        ).show()
                                                        selectedTab = 1
                                                        val enriched = com.suzu.downloader.util.LocalMediaScanner
                                                            .enrichLocalAudioMetadata(context, scan.items)
                                                        PlaybackService.updateQueueItemsMetadata(enriched)
                                                    }
                                                }
                                            }
                                        },
                                        onStartRadioFromFolder = {
                                            scope.launch {
                                                isLocalMusicBusy = true
                                                val scan = com.suzu.downloader.util.LocalMediaScanner.scanLocalAudioFolder(
                                                    context = context,
                                                    treeUri = android.net.Uri.parse(folder.treeUri),
                                                )
                                                if (scan.isAccessDenied) {
                                                    isLocalMusicBusy = false
                                                    Toast.makeText(
                                                        context,
                                                        context.getString(R.string.music_local_folder_access_lost),
                                                        Toast.LENGTH_LONG,
                                                    ).show()
                                                    return@launch
                                                }
                                                if (scan.items.isEmpty()) {
                                                    isLocalMusicBusy = false
                                                    Toast.makeText(
                                                        context,
                                                        context.getString(R.string.music_local_empty_folder),
                                                        Toast.LENGTH_SHORT,
                                                    ).show()
                                                    return@launch
                                                }
                                                val sample = scan.items.take(5)
                                                val enrichedMap = com.suzu.downloader.util.LocalMediaScanner
                                                    .enrichLocalAudioMetadata(context, sample, maxItems = 5)
                                                val enrichedSample = sample.map { enrichedMap[it.localUri] ?: it }
                                                isLocalMusicBusy = false
                                                val seeds = enrichedSample.take(3).map { it.displayTitle }
                                                launchRadioFromSeeds(
                                                    seeds = seeds,
                                                    appendExistingItems = enrichedSample.take(3),
                                                )
                                            }
                                        },
                                        onSaveFolderAsPlaylist = {
                                            scope.launch {
                                                isLocalMusicBusy = true
                                                val scan = com.suzu.downloader.util.LocalMediaScanner.scanLocalAudioFolder(
                                                    context = context,
                                                    treeUri = android.net.Uri.parse(folder.treeUri),
                                                )
                                                if (scan.isAccessDenied) {
                                                    isLocalMusicBusy = false
                                                    Toast.makeText(
                                                        context,
                                                        context.getString(R.string.music_local_folder_access_lost),
                                                        Toast.LENGTH_LONG,
                                                    ).show()
                                                    return@launch
                                                }
                                                if (scan.items.isEmpty()) {
                                                    isLocalMusicBusy = false
                                                    Toast.makeText(
                                                        context,
                                                        context.getString(R.string.music_local_empty_folder),
                                                        Toast.LENGTH_SHORT,
                                                    ).show()
                                                    return@launch
                                                }
                                                val enrichedMap = com.suzu.downloader.util.LocalMediaScanner
                                                    .enrichLocalAudioMetadata(context, scan.items)
                                                val finalItems = scan.items.map { enrichedMap[it.localUri] ?: it }
                                                MusicRadioRepository.savePlaylist(scan.folderName, finalItems)
                                                MusicRadioRepository.updateLinkedFolderTrackCount(
                                                    folder.id,
                                                    finalItems.size,
                                                    scan.folderName,
                                                )
                                                isLocalMusicBusy = false
                                                Toast.makeText(
                                                    context,
                                                    context.getString(
                                                        R.string.music_local_folder_saved_playlist,
                                                        scan.folderName,
                                                        finalItems.size,
                                                    ),
                                                    Toast.LENGTH_SHORT,
                                                ).show()
                                            }
                                        },
                                        onRefreshFolder = {
                                            scope.launch {
                                                isLocalMusicBusy = true
                                                val scan = com.suzu.downloader.util.LocalMediaScanner.scanLocalAudioFolder(
                                                    context = context,
                                                    treeUri = android.net.Uri.parse(folder.treeUri),
                                                )
                                                isLocalMusicBusy = false
                                                if (scan.isAccessDenied) {
                                                    Toast.makeText(
                                                        context,
                                                        context.getString(R.string.music_local_folder_access_lost),
                                                        Toast.LENGTH_LONG,
                                                    ).show()
                                                } else {
                                                    MusicRadioRepository.updateLinkedFolderTrackCount(
                                                        folder.id,
                                                        scan.items.size,
                                                        scan.folderName,
                                                    )
                                                    Toast.makeText(
                                                        context,
                                                        context.getString(
                                                            R.string.music_local_folder_refreshed,
                                                            scan.folderName,
                                                            scan.items.size,
                                                        ),
                                                        Toast.LENGTH_SHORT,
                                                    ).show()
                                                }
                                            }
                                        },
                                        onUnlinkFolder = {
                                            MusicRadioRepository.removeLinkedLocalFolder(folder.id)
                                            Toast.makeText(
                                                context,
                                                context.getString(R.string.music_local_folder_unlinked, folder.displayName),
                                                Toast.LENGTH_SHORT,
                                            ).show()
                                        },
                                    )
                                }
                            }

                            item(key = "blocked_artists_header") {
                                Spacer(modifier = Modifier.height(8.dp))
                                HorizontalDivider()
                                Spacer(modifier = Modifier.height(8.dp))
                                Text(
                                    text = stringResource(R.string.music_blocked_artists),
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                )
                            }
                            if (dislikedArtists.isEmpty()) {
                                item(key = "blocked_artists_empty") {
                                    Text(
                                        text = stringResource(R.string.music_empty_blocked),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            } else {
                                items(dislikedArtists.toList(), key = { "blocked_$it" }) { artist ->
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(vertical = 4.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                    ) {
                                        Text(artist, style = MaterialTheme.typography.bodyMedium)
                                        TextButton(onClick = { MusicRadioRepository.unblockArtist(artist) }) {
                                            Text(stringResource(R.string.music_unblock))
                                        }
                                    }
                                }
                            }

                            item(key = "music_auto_backup_card") {
                                Spacer(modifier = Modifier.height(10.dp))
                                HorizontalDivider()
                                Spacer(modifier = Modifier.height(10.dp))
                                Surface(
                                    shape = RoundedCornerShape(14.dp),
                                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Column(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(12.dp),
                                        verticalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                                        ) {
                                            Icon(
                                                imageVector = Icons.Default.Backup,
                                                contentDescription = null,
                                                tint = MaterialTheme.colorScheme.primary,
                                                modifier = Modifier.size(20.dp),
                                            )
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text(
                                                    text = stringResource(R.string.music_auto_backup_title),
                                                    style = MaterialTheme.typography.titleSmall,
                                                    fontWeight = FontWeight.SemiBold,
                                                )
                                                Text(
                                                    text = stringResource(R.string.music_auto_backup_desc),
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                )
                                            }
                                            Switch(
                                                checked = autoBackupEnabled,
                                                onCheckedChange = { enabled ->
                                                    autoBackupEnabled = enabled
                                                    UserPreferencesRepository.saveMusicPlaylistAutoBackupEnabledSync(context, enabled)
                                                    if (enabled && (savedPlaylists.isNotEmpty() || likedSongs.isNotEmpty())) {
                                                        MusicPlaylistBackupManager.scheduleAutoBackup(context)
                                                    }
                                                },
                                            )
                                        }

                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                                        ) {
                                            Icon(
                                                imageVector = Icons.Default.Restore,
                                                contentDescription = null,
                                                tint = MaterialTheme.colorScheme.primary,
                                                modifier = Modifier.size(20.dp),
                                            )
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text(
                                                    text = stringResource(R.string.music_auto_restore_title),
                                                    style = MaterialTheme.typography.titleSmall,
                                                    fontWeight = FontWeight.SemiBold,
                                                )
                                                Text(
                                                    text = stringResource(R.string.music_auto_restore_desc),
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                )
                                            }
                                            Switch(
                                                checked = autoRestoreEnabled,
                                                onCheckedChange = { enabled ->
                                                    autoRestoreEnabled = enabled
                                                    UserPreferencesRepository.saveMusicPlaylistAutoRestoreEnabledSync(context, enabled)
                                                },
                                            )
                                        }

                                        if (com.suzu.downloader.util.StoragePermissionHelper.needsAllFilesAccessPrompt() && !hasAllFilesAccess) {
                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                            ) {
                                                Text(
                                                    text = stringResource(R.string.music_auto_restore_all_files_hint),
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = MaterialTheme.colorScheme.tertiary,
                                                    modifier = Modifier.weight(1f),
                                                )
                                                TextButton(
                                                    onClick = {
                                                        com.suzu.downloader.util.StoragePermissionHelper.openAllFilesAccessSettings(context)
                                                    },
                                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                                                ) {
                                                    Text(
                                                        text = stringResource(R.string.music_auto_restore_grant_access),
                                                        style = MaterialTheme.typography.labelSmall,
                                                        fontWeight = FontWeight.SemiBold,
                                                        maxLines = 1,
                                                    )
                                                }
                                            }
                                        }

                                        val effectiveTs = maxOf(lastAutoBackupTs, detectedAutoBackupSnapshot?.exportedAtMs ?: 0L)
                                        val statusLabel = if (effectiveTs > 0L) {
                                            val fmt = remember { java.text.SimpleDateFormat("dd MMM, HH:mm", java.util.Locale.getDefault()) }
                                            stringResource(R.string.music_auto_backup_last, fmt.format(java.util.Date(effectiveTs)))
                                        } else {
                                            stringResource(R.string.music_auto_backup_not_yet)
                                        }
                                        Text(
                                            text = statusLabel,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )

                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        ) {
                                            FilledTonalButton(
                                                enabled = !isAutoBackupBusy && (savedPlaylists.isNotEmpty() || likedSongs.isNotEmpty()),
                                                onClick = {
                                                    isAutoBackupBusy = true
                                                    scope.launch {
                                                        val res = MusicPlaylistBackupManager.writeAutoBackupSnapshotNow(context)
                                                        isAutoBackupBusy = false
                                                        if (res.isSuccess) {
                                                            val snap = res.getOrNull()!!
                                                            detectedAutoBackupSnapshot = snap
                                                            lastAutoBackupTs = snap.exportedAtMs
                                                            Toast.makeText(
                                                                context,
                                                                context.getString(R.string.music_auto_backup_saved_toast),
                                                                Toast.LENGTH_SHORT,
                                                            ).show()
                                                        } else {
                                                            val err = res.exceptionOrNull()?.localizedMessage ?: ""
                                                            Toast.makeText(
                                                                context,
                                                                context.getString(R.string.music_backup_export_failed, err),
                                                                Toast.LENGTH_LONG,
                                                            ).show()
                                                        }
                                                    }
                                                },
                                                modifier = Modifier.weight(1f),
                                                shape = RoundedCornerShape(10.dp),
                                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                                            ) {
                                                Icon(Icons.Default.Backup, contentDescription = null, modifier = Modifier.size(16.dp))
                                                Spacer(modifier = Modifier.width(6.dp))
                                                Text(
                                                    text = stringResource(R.string.music_auto_backup_now),
                                                    style = MaterialTheme.typography.labelSmall,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                )
                                            }

                                            OutlinedButton(
                                                enabled = !isAutoBackupBusy && detectedAutoBackupSnapshot != null,
                                                onClick = {
                                                    detectedAutoBackupSnapshot?.let { snap ->
                                                        pendingImportPayload = snap.payload
                                                    }
                                                },
                                                modifier = Modifier.weight(1f),
                                                shape = RoundedCornerShape(10.dp),
                                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                                            ) {
                                                Icon(Icons.Default.Restore, contentDescription = null, modifier = Modifier.size(16.dp))
                                                Spacer(modifier = Modifier.width(6.dp))
                                                Text(
                                                    text = stringResource(R.string.music_auto_backup_restore),
                                                    style = MaterialTheme.typography.labelSmall,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showCustomizerSheet) {
        PlayerCustomizerSheet(
            playbackState = playbackState,
            visualConfig = visualConfig,
            spectrumEnabled = spectrumEnabled,
            dynamicIslandEnabled = dynamicIslandEnabled,
            animatedBorderEnabled = animatedBorderEnabled,
            visualPerformanceMode = visualPerformanceMode,
            performanceProfile = performanceProfile,
            onConfigChange = { nextConfig ->
                UserPreferencesRepository.saveMusicPlayerVisualConfigSync(context, nextConfig)
            },
            onToggleSpectrum = { enabled ->
                spectrumEnabled = enabled
                UserPreferencesRepository.saveMusicSpectrumEnabledSync(context, enabled)
            },
            onToggleDynamicIsland = { enabled ->
                if (!enabled) isIslandCollapsed = false
                UserPreferencesRepository.saveMusicDynamicIslandEnabledSync(context, enabled)
            },
            onToggleAnimatedBorder = { enabled ->
                animatedBorderEnabled = enabled
                UserPreferencesRepository.saveMusicAnimatedBorderSync(context, enabled)
            },
            onOpenVisualPerfDialog = {
                showCustomizerSheet = false
                showVisualPerfDialog = true
            },
            onDismiss = { showCustomizerSheet = false },
        )
    }

    if (showVisualPerfDialog) {
        MusicVisualPerformanceModeDialog(
            currentMode = visualPerformanceMode,
            onSelectMode = { mode ->
                UserPreferencesRepository.saveMusicVisualPerformanceModeSync(context, mode)
                showVisualPerfDialog = false
            },
            onDismiss = { showVisualPerfDialog = false },
        )
    }

    if (showAudioEqSheet) {
        AudioEqualizerBottomSheet(onDismiss = { showAudioEqSheet = false })
    }

    if (showAudioMixerSheet) {
        AudioMixerBottomSheet(onDismiss = { showAudioMixerSheet = false })
    }

    if (showMusicSearchHeadsetDialog) {
        MusicSearchHeadsetWarningDialog(
            onDismiss = { showMusicSearchHeadsetDialog = false },
            onContinueAnyway = {
                showMusicSearchHeadsetDialog = false
                triggerIdentifySong(bypassHeadsetCheck = true)
            },
        )
    }

    if (showSleepTimerSheet) {
        val sleepTimerState by PlaybackService.sleepTimerState.collectAsState()
        SleepTimerBottomSheet(
            isActive = sleepTimerState.isActive,
            remainingMs = sleepTimerState.remainingMs,
            endOfCurrentItem = sleepTimerState.endOfTrack,
            endOfItemLabel = stringResource(R.string.sleep_timer_end_of_track),
            onSelectMinutes = { minutes -> PlaybackService.startSleepTimerMinutes(minutes) },
            onExtend5Minutes = { PlaybackService.extendSleepTimerMinutes(5) },
            onSelectEndOfItem = { PlaybackService.startSleepTimerEndOfTrack() },
            onCancelTimer = { PlaybackService.cancelSleepTimer() },
            onDismiss = { showSleepTimerSheet = false },
        )
    }

    var lastSpotlightState by remember { mutableStateOf(playbackState) }
    if (playbackState.isActive) {
        lastSpotlightState = playbackState
    }
    LaunchedEffect(playbackState.isActive) {
        if (!playbackState.isActive && showSpotlightFocus) {
            showSpotlightFocus = false
        }
    }
    val isSpotlightVisible = showSpotlightFocus && playbackState.isActive
    BackHandler(enabled = isSpotlightVisible) { showSpotlightFocus = false }
    AnimatedVisibility(
        visible = isSpotlightVisible,
        enter = fadeIn(animationSpec = tween(durationMillis = 200, easing = LinearOutSlowInEasing)),
        exit = fadeOut(animationSpec = tween(durationMillis = 175, easing = FastOutLinearInEasing)),
    ) {
        SpotlightFocusOverlay(
            state = if (playbackState.isActive) playbackState else lastSpotlightState,
            visualConfig = visualConfig,
            showSpectrum = spectrumEnabled,
            initialShowLyrics = spotlightInitialLyrics,
            performanceProfile = performanceProfile,
            cardModifier = Modifier.animateEnterExit(
                enter = scaleIn(
                    initialScale = 0.90f,
                    animationSpec = spring(
                        dampingRatio = 0.78f,
                        stiffness = 420f,
                    ),
                ),
                exit = scaleOut(
                    targetScale = 0.90f,
                    animationSpec = tween(durationMillis = 175, easing = FastOutLinearInEasing),
                ),
            ),
            onTogglePlayPause = { PlaybackService.togglePlayPause() },
            onSkipPrevious = { PlaybackService.skipToPrevious(context) },
            onSkipNext = { PlaybackService.skipToNext(context) },
            onSelectRepeatMode = { mode, limit ->
                PlaybackService.setRepeatMode(mode, limit)
                val msgRes = when (mode) {
                    AudioRepeatMode.OFF -> R.string.music_repeat_off
                    AudioRepeatMode.ALL -> R.string.music_repeat_all
                    AudioRepeatMode.ONE -> R.string.music_repeat_one
                    AudioRepeatMode.SELECTED -> R.string.music_repeat_selected
                }
                val baseText = context.getString(msgRes)
                val suffix = if (mode != AudioRepeatMode.OFF) {
                    " (${limit?.let { context.getString(R.string.music_repeat_times, it) } ?: context.getString(R.string.music_repeat_count_infinite)})"
                } else ""
                Toast.makeText(context, baseText + suffix, Toast.LENGTH_SHORT).show()
            },
            onOpenRepeatPicker = { showRepeatPickerDialog = true },
            onShuffleQueue = {
                if (PlaybackService.shuffleQueue()) {
                    Toast.makeText(context, context.getString(R.string.music_queue_shuffled), Toast.LENGTH_SHORT).show()
                }
            },
            onDismiss = { showSpotlightFocus = false },
        )
    }

    if (showClearQueueConfirm) {
        AlertDialog(
            onDismissRequest = { showClearQueueConfirm = false },
            title = { Text(stringResource(R.string.music_clear_queue_confirm_title)) },
            text = {
                Text(stringResource(R.string.music_clear_queue_confirm_msg, audioQueue.size))
            },
            confirmButton = {
                Button(
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError,
                    ),
                    onClick = {
                        showClearQueueConfirm = false
                        showSpotlightFocus = false
                        PlaybackService.stopPlayback(context)
                    },
                ) {
                    Text(stringResource(R.string.music_clear_queue_confirm_btn))
                }
            },
            dismissButton = {
                TextButton(onClick = { showClearQueueConfirm = false }) {
                    Text(stringResource(R.string.cancel))
                }
            },
        )
    }

    playlistPendingDelete?.let { pl ->
        AlertDialog(
            onDismissRequest = { playlistPendingDelete = null },
            title = { Text(stringResource(R.string.music_delete_playlist_confirm_title)) },
            text = {
                Text(stringResource(R.string.music_delete_playlist_confirm_msg, pl.name, pl.items.size))
            },
            confirmButton = {
                Button(
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError,
                    ),
                    onClick = {
                        MusicRadioRepository.deletePlaylist(pl.id)
                        playlistPendingDelete = null
                    },
                ) {
                    Text(stringResource(R.string.delete_history_item))
                }
            },
            dismissButton = {
                TextButton(onClick = { playlistPendingDelete = null }) {
                    Text(stringResource(R.string.cancel))
                }
            },
        )
    }

    pendingBatchDownload?.let { batch ->
        AlertDialog(
            onDismissRequest = { pendingBatchDownload = null },
            title = { Text(stringResource(R.string.music_batch_download_confirm_title, batch.urls.size)) },
            text = {
                Column(modifier = Modifier.fillMaxWidth()) {
                    if (batch.skippedCount > 0) {
                        Text(
                            text = stringResource(R.string.music_batch_download_skipped, batch.skippedCount),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(bottom = 8.dp),
                        )
                    }
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 220.dp),
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .verticalScroll(rememberScrollState())
                                .padding(horizontal = 10.dp, vertical = 8.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            batch.titles.forEachIndexed { idx, trackTitle ->
                                Text(
                                    text = "${idx + 1}. $trackTitle",
                                    style = MaterialTheme.typography.bodySmall,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val urls = batch.urls
                        pendingBatchDownload = null
                        onDownloadBatchAudio(urls)
                        onNavigateBack()
                    },
                ) {
                    Text(stringResource(R.string.music_batch_download_confirm_btn, batch.urls.size))
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingBatchDownload = null }) {
                    Text(stringResource(R.string.cancel))
                }
            },
        )
    }

    pendingBulkQueueReplace?.let { pending ->
        val incomingCount = pending.resolvedItems.size.coerceAtLeast(pending.radioSeeds?.size ?: 0)
        AlertDialog(
            onDismissRequest = { pendingBulkQueueReplace = null },
            title = { Text(stringResource(R.string.music_bulk_replace_confirm_title)) },
            text = {
                Text(
                    stringResource(
                        R.string.music_bulk_replace_confirm_msg,
                        audioQueue.size,
                        incomingCount,
                    )
                )
            },
            confirmButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (pending.resolvedItems.isNotEmpty()) {
                        FilledTonalButton(
                            onClick = {
                                pendingBulkQueueReplace = null
                                PlaybackService.enqueueAll(context, pending.resolvedItems)
                                if (!pending.radioSeeds.isNullOrEmpty()) {
                                    PlaybackService.setInfiniteRadioEnabled(true)
                                }
                                Toast.makeText(context, context.getString(R.string.music_add_queue), Toast.LENGTH_SHORT).show()
                                selectedTab = 1
                            },
                        ) {
                            Text(stringResource(R.string.music_bulk_add_to_queue_btn))
                        }
                    }
                    Button(
                        onClick = {
                            pendingBulkQueueReplace = null
                            val seeds = pending.radioSeeds
                            if (!seeds.isNullOrEmpty()) {
                                launchRadioFromSeeds(seeds, appendExistingItems = pending.resolvedItems)
                            } else if (pending.resolvedItems.isNotEmpty()) {
                                PlaybackService.playQueue(context, pending.resolvedItems, 0)
                                selectedTab = 1
                            }
                        },
                    ) {
                        Text(stringResource(R.string.music_bulk_replace_confirm_btn))
                    }
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingBulkQueueReplace = null }) {
                    Text(stringResource(R.string.cancel))
                }
            },
        )
    }

    if (showSavePlaylistDialog) {
        AlertDialog(
            onDismissRequest = { showSavePlaylistDialog = false },
            title = { Text(stringResource(R.string.music_save_playlist)) },
            text = {
                OutlinedTextField(
                    value = newPlaylistName,
                    onValueChange = { newPlaylistName = it },
                    placeholder = { Text(stringResource(R.string.music_playlist_name_hint)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        if (newPlaylistName.isNotBlank()) {
                            MusicRadioRepository.savePlaylist(newPlaylistName, audioQueue)
                            Toast.makeText(context, context.getString(R.string.music_playlist_saved), Toast.LENGTH_SHORT).show()
                            showSavePlaylistDialog = false
                        }
                    },
                ) {
                    Text(stringResource(R.string.sniffer_rename_save))
                }
            },
            dismissButton = {
                TextButton(onClick = { showSavePlaylistDialog = false }) {
                    Text(stringResource(R.string.cancel))
                }
            },
        )
    }

    trackPendingSaveToPlaylist?.let { trackToSave ->
        var inlineNewPlaylistName by remember(trackToSave.id) { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { trackPendingSaveToPlaylist = null },
            title = { Text(stringResource(R.string.music_save_to_playlist)) },
            text = {
                Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = trackToSave.displayTitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (savedPlaylists.isNotEmpty()) {
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerLow,
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(max = 200.dp),
                        ) {
                            Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                                savedPlaylists.forEach { pl ->
                                    val alreadyIn = MusicRadioRepository.isTrackInPlaylist(pl.id, trackToSave)
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clickable {
                                                val added = MusicRadioRepository.addTrackToPlaylist(pl.id, trackToSave)
                                                Toast.makeText(
                                                    context,
                                                    context.getString(
                                                        if (added) R.string.music_added_to_playlist else R.string.music_already_in_playlist,
                                                        pl.name,
                                                    ),
                                                    Toast.LENGTH_SHORT,
                                                ).show()
                                                trackPendingSaveToPlaylist = null
                                            }
                                            .padding(horizontal = 12.dp, vertical = 10.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(pl.name, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                            Text(
                                                stringResource(R.string.music_tracks_count, pl.items.size),
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            )
                                        }
                                        if (alreadyIn) {
                                            Icon(Icons.Default.Check, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
                                        }
                                    }
                                }
                            }
                        }
                    }
                    HorizontalDivider()
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        OutlinedTextField(
                            value = inlineNewPlaylistName,
                            onValueChange = { inlineNewPlaylistName = it },
                            placeholder = { Text(stringResource(R.string.music_create_new_playlist), maxLines = 1) },
                            singleLine = true,
                            modifier = Modifier.weight(1f),
                        )
                        FilledTonalButton(
                            enabled = inlineNewPlaylistName.isNotBlank(),
                            onClick = {
                                val created = MusicRadioRepository.createPlaylistWithTrack(inlineNewPlaylistName, trackToSave)
                                if (created != null) {
                                    Toast.makeText(
                                        context,
                                        context.getString(R.string.music_added_to_playlist, created.name),
                                        Toast.LENGTH_SHORT,
                                    ).show()
                                    trackPendingSaveToPlaylist = null
                                }
                            },
                        ) {
                            Text(stringResource(R.string.sniffer_rename_save))
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { trackPendingSaveToPlaylist = null }) {
                    Text(stringResource(R.string.cancel))
                }
            },
        )
    }

    playlistPendingRename?.let { pl ->
        AlertDialog(
            onDismissRequest = { playlistPendingRename = null },
            title = { Text(stringResource(R.string.music_rename_playlist)) },
            text = {
                OutlinedTextField(
                    value = renamePlaylistText,
                    onValueChange = { renamePlaylistText = it },
                    placeholder = { Text(stringResource(R.string.music_playlist_name_hint)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            },
            confirmButton = {
                Button(
                    enabled = renamePlaylistText.isNotBlank(),
                    onClick = {
                        MusicRadioRepository.renamePlaylist(pl.id, renamePlaylistText)
                        playlistPendingRename = null
                    },
                ) {
                    Text(stringResource(R.string.sniffer_rename_save))
                }
            },
            dismissButton = {
                TextButton(onClick = { playlistPendingRename = null }) {
                    Text(stringResource(R.string.cancel))
                }
            },
        )
    }

    if (showStatsForNerdsDialog) {
        var liveStats by remember { mutableStateOf(PlaybackService.getActiveAudioStats()) }
        LaunchedEffect(showStatsForNerdsDialog) {
            while (isActive) {
                liveStats = PlaybackService.getActiveAudioStats()
                delay(1000L)
            }
        }
        val st = liveStats
        AlertDialog(
            onDismissRequest = { showStatsForNerdsDialog = false },
            title = { Text(stringResource(R.string.music_stats_for_nerds)) },
            text = {
                if (st == null) {
                    Text(
                        text = stringResource(R.string.music_empty_queue),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    val channelLabel = when (st.channelCount) {
                        1 -> "Mono (1ch)"
                        2 -> "Stereo (2ch)"
                        null -> "--"
                        else -> "${st.channelCount}ch"
                    }
                    val rows = listOf(
                        stringResource(R.string.music_stats_source) to if (st.isOffline) stringResource(R.string.music_local_badge) else "Stream",
                        stringResource(R.string.music_stats_codec) to "${st.codecLabel} (${st.mimeType})",
                        stringResource(R.string.music_stats_bitrate) to (st.bitrateKbps?.let { "$it kbps" } ?: "--"),
                        stringResource(R.string.music_stats_sample_rate) to (st.sampleRateHz?.let { "$it Hz" } ?: "--"),
                        stringResource(R.string.music_stats_channels) to channelLabel,
                        stringResource(R.string.music_stats_buffer) to "${st.bufferedMs / 1000.0}s",
                        stringResource(R.string.music_stats_latency) to "${st.outputLatencyMs} ms",
                        stringResource(R.string.music_stats_host) to st.streamHost,
                    )
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            text = com.suzu.downloader.data.model.formatUniqueTrackDisplayTitle(st.artist, st.title),
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                        HorizontalDivider()
                        rows.forEach { (label, value) ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Text(
                                    text = label,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                Text(
                                    text = value,
                                    style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                                    fontWeight = FontWeight.Medium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }
            },
            confirmButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (st != null) {
                        TextButton(
                            onClick = {
                                val summary = buildString {
                                    appendLine("Track: ${st.artist} - ${st.title}")
                                    appendLine("Source: ${if (st.isOffline) "Offline" else "Stream"} (${st.streamHost})")
                                    appendLine("Codec: ${st.codecLabel} (${st.mimeType})")
                                    appendLine("Bitrate: ${st.bitrateKbps?.let { "$it kbps" } ?: "--"}")
                                    appendLine("Sample Rate: ${st.sampleRateHz?.let { "$it Hz" } ?: "--"}")
                                    appendLine("Channels: ${st.channelCount ?: "--"}")
                                    appendLine("Buffer: ${st.bufferedMs} ms | Latency: ${st.outputLatencyMs} ms")
                                }
                                val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                                cm?.setPrimaryClip(ClipData.newPlainText("Audio Stats", summary))
                                Toast.makeText(context, context.getString(R.string.music_stats_copied), Toast.LENGTH_SHORT).show()
                            },
                        ) {
                            Text(stringResource(R.string.music_stats_copy))
                        }
                    }
                    Button(onClick = { showStatsForNerdsDialog = false }) {
                        Text(stringResource(android.R.string.ok))
                    }
                }
            },
        )
    }

    if (showRepeatPickerDialog && audioQueue.isNotEmpty()) {
        val initialSelection = remember(showRepeatPickerDialog, playbackState.repeatMode, playbackState.repeatTargetIds, currentQueueIndex) {
            when {
                playbackState.repeatMode == AudioRepeatMode.SELECTED && playbackState.repeatTargetIds.isNotEmpty() -> {
                    playbackState.repeatTargetIds
                }
                currentQueueIndex in audioQueue.indices -> setOf(audioQueue[currentQueueIndex].id)
                else -> emptySet()
            }
        }
        var selectedIds by remember(showRepeatPickerDialog) { mutableStateOf(initialSelection) }
        var pickerRepeatLimit by remember(showRepeatPickerDialog) {
            mutableStateOf(playbackState.remainingRepeats)
        }

        AlertDialog(
            onDismissRequest = { showRepeatPickerDialog = false },
            title = { Text(stringResource(R.string.music_repeat_picker_title)) },
            text = {
                Column(modifier = Modifier.fillMaxWidth()) {
                    Text(
                        text = stringResource(R.string.music_repeat_picker_hint),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(bottom = 8.dp),
                    )
                    Text(
                        text = stringResource(R.string.music_repeat_count_label),
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(bottom = 6.dp),
                    )
                    RepeatCountChipRow(
                        selectedLimit = pickerRepeatLimit,
                        onSelectLimit = { pickerRepeatLimit = it },
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 280.dp),
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .verticalScroll(rememberScrollState())
                                .padding(vertical = 4.dp),
                        ) {
                            audioQueue.forEachIndexed { idx, track ->
                                val isChecked = track.id in selectedIds
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable {
                                            selectedIds = if (isChecked) {
                                                selectedIds - track.id
                                            } else {
                                                selectedIds + track.id
                                            }
                                        }
                                        .padding(horizontal = 10.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Checkbox(
                                        checked = isChecked,
                                        onCheckedChange = { checked ->
                                            selectedIds = if (checked) {
                                                selectedIds + track.id
                                            } else {
                                                selectedIds - track.id
                                            }
                                        },
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = "${idx + 1}. ${track.displayTitle}",
                                            style = MaterialTheme.typography.bodyMedium,
                                            fontWeight = if (isChecked) FontWeight.SemiBold else FontWeight.Normal,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                Button(
                    enabled = selectedIds.isNotEmpty(),
                    onClick = {
                        showRepeatPickerDialog = false
                        PlaybackService.setRepeatSelectedTracks(context, selectedIds, pickerRepeatLimit)
                        val countLabel = context.getString(R.string.music_repeat_selected_count, selectedIds.size)
                        val timesLabel = pickerRepeatLimit?.let { context.getString(R.string.music_repeat_times, it) }
                            ?: context.getString(R.string.music_repeat_count_infinite)
                        Toast.makeText(
                            context,
                            "$countLabel ($timesLabel)",
                            Toast.LENGTH_SHORT,
                        ).show()
                    },
                ) {
                    Text(stringResource(R.string.music_repeat_picker_apply, selectedIds.size))
                }
            },
            dismissButton = {
                TextButton(onClick = { showRepeatPickerDialog = false }) {
                    Text(stringResource(R.string.cancel))
                }
            },
        )
    }

    pendingImportPayload?.let { payload ->
        val runImport: (Boolean) -> Unit = { merge ->
            pendingImportPayload = null
            scope.launch {
                val res = MusicPlaylistBackupManager.applyImportedPayload(
                    context = context,
                    payload = payload,
                    mergeExisting = merge,
                )
                if (res.isSuccess) {
                    val summary = res.getOrNull()!!
                    val msg = when {
                        summary.playlistsImported == 0 && summary.tracksAdded == 0 && summary.likedSongsAdded == 0 ->
                            context.getString(R.string.music_backup_import_no_changes)
                        summary.relinkedLocalTracks > 0 ->
                            context.getString(
                                R.string.music_backup_import_success_relinked,
                                summary.playlistsImported,
                                summary.tracksAdded,
                                summary.likedSongsAdded,
                                summary.relinkedLocalTracks,
                            )
                        else ->
                            context.getString(
                                R.string.music_backup_import_success,
                                summary.playlistsImported,
                                summary.tracksAdded,
                                summary.likedSongsAdded,
                            )
                    }
                    Toast.makeText(context, msg, Toast.LENGTH_LONG).show()
                } else {
                    val err = res.exceptionOrNull()?.localizedMessage ?: ""
                    Toast.makeText(context, context.getString(R.string.music_backup_import_failed, err), Toast.LENGTH_LONG).show()
                }
            }
        }
        AlertDialog(
            onDismissRequest = { pendingImportPayload = null },
            title = { Text(stringResource(R.string.music_backup_import_dialog_title)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = stringResource(
                            R.string.music_backup_import_dialog_summary,
                            payload.savedPlaylists.size,
                            payload.totalPlaylistTracks,
                            payload.likedSongs.size,
                        ),
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        text = stringResource(R.string.music_backup_import_dialog_hint),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            },
            confirmButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { runImport(false) }) {
                        Text(stringResource(R.string.music_backup_import_replace))
                    }
                    Button(onClick = { runImport(true) }) {
                        Text(stringResource(R.string.music_backup_import_merge))
                    }
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingImportPayload = null }) {
                    Text(stringResource(R.string.cancel))
                }
            },
        )
    }

    pendingTextTracklist?.let { txtImport ->
        AlertDialog(
            onDismissRequest = {
                if (!isResolvingTextImport) pendingTextTracklist = null
            },
            title = { Text(stringResource(R.string.music_txt_import_title)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = stringResource(R.string.music_txt_import_summary, txtImport.queryCount),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    OutlinedTextField(
                        value = textImportPlaylistName,
                        onValueChange = { textImportPlaylistName = it },
                        enabled = !isResolvingTextImport,
                        singleLine = true,
                        label = { Text(stringResource(R.string.music_playlist_name_hint)) },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    if (isResolvingTextImport) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                            Text(
                                text = stringResource(R.string.music_txt_import_resolving, txtImport.queryCount),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.primary,
                            )
                        }
                    }
                }
            },
            confirmButton = {
                Button(
                    enabled = !isResolvingTextImport && textImportPlaylistName.isNotBlank(),
                    onClick = {
                        val finalName = textImportPlaylistName.trim()
                        isResolvingTextImport = true
                        scope.launch {
                            try {
                                val resolved = radioEngine.resolveBulkQueries(
                                    rawBulkInput = txtImport.rawText,
                                    localHistory = localEntities,
                                    searchMode = searchMode,
                                )
                                isResolvingTextImport = false
                                pendingTextTracklist = null
                                if (resolved.isEmpty()) {
                                    Toast.makeText(
                                        context,
                                        context.getString(R.string.music_txt_import_none_matched),
                                        Toast.LENGTH_LONG,
                                    ).show()
                                } else {
                                    MusicRadioRepository.savePlaylist(finalName, resolved)
                                    Toast.makeText(
                                        context,
                                        context.getString(R.string.music_txt_import_success, finalName, resolved.size),
                                        Toast.LENGTH_LONG,
                                    ).show()
                                }
                            } catch (e: Exception) {
                                isResolvingTextImport = false
                                val err = e.localizedMessage ?: ""
                                Toast.makeText(
                                    context,
                                    context.getString(R.string.music_backup_import_failed, err),
                                    Toast.LENGTH_LONG,
                                ).show()
                            }
                        }
                    },
                ) {
                    Text(stringResource(R.string.music_txt_import_action))
                }
            },
            dismissButton = {
                TextButton(
                    enabled = !isResolvingTextImport,
                    onClick = { pendingTextTracklist = null },
                ) {
                    Text(stringResource(R.string.cancel))
                }
            },
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MusicHubTopBar(
    isPlaybackActive: Boolean,
    isEqActive: Boolean,
    isMixerModified: Boolean,
    visualPerformanceMode: MusicVisualPerformanceMode,
    notifyMenuOpenState: Boolean,
    onMenuOpenStateChanged: (Boolean) -> Unit,
    onNavigateBack: () -> Unit,
    onOpenLyricsFocus: () -> Unit,
    onOpenSpotlightFocus: () -> Unit,
    onOpenEqSheet: () -> Unit,
    onOpenMixerSheet: () -> Unit,
    onOpenCustomizerSheet: () -> Unit,
    onOpenVisualPerfDialog: () -> Unit,
    onIdentifySong: () -> Unit,
    onOpenSleepTimerSheet: () -> Unit,
    onOpenStatsDialog: () -> Unit,
) {
    var showOverflowMenu by remember { mutableStateOf(false) }

    fun setMenuOpen(open: Boolean) {
        showOverflowMenu = open
        if (notifyMenuOpenState) {
            onMenuOpenStateChanged(open)
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            onMenuOpenStateChanged(false)
        }
    }

    TopAppBar(
        navigationIcon = {
            IconButton(onClick = onNavigateBack) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = stringResource(R.string.action_back),
                )
            }
        },
        title = {
            Text(
                text = stringResource(R.string.music_hub_title),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        },
        actions = {
            if (isPlaybackActive) {
                IconButton(onClick = onOpenLyricsFocus) {
                    Icon(
                        imageVector = Icons.Default.Lyrics,
                        contentDescription = stringResource(R.string.lyrics_tab_lyrics),
                    )
                }
                IconButton(onClick = onOpenSpotlightFocus) {
                    Icon(
                        imageVector = Icons.Default.CenterFocusStrong,
                        contentDescription = stringResource(R.string.music_spotlight_focus),
                    )
                }
            }
            IconButton(onClick = onOpenEqSheet) {
                Icon(
                    imageVector = Icons.Default.GraphicEq,
                    contentDescription = stringResource(R.string.audio_eq_title),
                    tint = if (isEqActive) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        androidx.compose.material3.LocalContentColor.current
                    },
                )
            }
            IconButton(onClick = onOpenMixerSheet) {
                Icon(
                    imageVector = Icons.Default.Tune,
                    contentDescription = stringResource(R.string.audio_mixer_title),
                    tint = if (isMixerModified) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        androidx.compose.material3.LocalContentColor.current
                    },
                )
            }
            IconButton(onClick = onOpenCustomizerSheet) {
                Icon(
                    imageVector = Icons.Default.Palette,
                    contentDescription = stringResource(R.string.music_customizer_title),
                )
            }
            Box {
                IconButton(onClick = { setMenuOpen(true) }) {
                    Icon(
                        imageVector = Icons.Default.MoreVert,
                        contentDescription = null,
                    )
                }
                DropdownMenu(
                    expanded = showOverflowMenu,
                    onDismissRequest = { setMenuOpen(false) },
                ) {
                    DropdownMenuItem(
                        text = {
                            Column {
                                Text(stringResource(R.string.music_visual_perf_title))
                                Text(
                                    text = musicVisualPerformanceModeLabel(
                                        mode = visualPerformanceMode,
                                        includeAutoTierHint = true,
                                    ),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.primary,
                                )
                            }
                        },
                        leadingIcon = {
                            Icon(imageVector = Icons.Default.Speed, contentDescription = null)
                        },
                        onClick = {
                            setMenuOpen(false)
                            onOpenVisualPerfDialog()
                        },
                    )
                    if (isPlaybackActive) {
                        HorizontalDivider()
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.action_identify_song)) },
                            leadingIcon = {
                                Icon(imageVector = Icons.Default.Mic, contentDescription = null)
                            },
                            onClick = {
                                setMenuOpen(false)
                                onIdentifySong()
                            },
                        )
                        MusicSleepTimerMenuItem(
                            onClick = {
                                setMenuOpen(false)
                                onOpenSleepTimerSheet()
                            },
                        )
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.music_stats_for_nerds)) },
                            leadingIcon = {
                                Icon(imageVector = Icons.Default.Info, contentDescription = null)
                            },
                            onClick = {
                                setMenuOpen(false)
                                onOpenStatsDialog()
                            },
                        )
                    }
                }
            }
        },
    )
}

@Composable
fun MusicSleepTimerMenuItem(
    onClick: () -> Unit,
) {
    val sleepTimerState by PlaybackService.sleepTimerState.collectAsState()
    DropdownMenuItem(
        text = {
            val label = stringResource(R.string.sleep_timer_title)
            Text(
                text = when {
                    !sleepTimerState.isActive -> label
                    sleepTimerState.endOfTrack -> "$label (1)"
                    else -> "$label (${formatSleepTimerCountdown(sleepTimerState.remainingMs)})"
                },
            )
        },
        leadingIcon = {
            Icon(
                imageVector = Icons.Default.Bedtime,
                contentDescription = null,
                tint = if (sleepTimerState.isActive) {
                    MaterialTheme.colorScheme.primary
                } else {
                    androidx.compose.material3.LocalContentColor.current
                },
            )
        },
        onClick = onClick,
    )
}

@Composable
fun MusicSleepTimerStatusPill(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val sleepTimerState by PlaybackService.sleepTimerState.collectAsState()
    if (!sleepTimerState.isActive) return
    Surface(
        shape = RoundedCornerShape(999.dp),
        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.6f),
        modifier = modifier
            .padding(bottom = 6.dp)
            .clickable(onClick = onClick),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = Icons.Default.Bedtime,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(14.dp),
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text(
                text = if (sleepTimerState.endOfTrack) {
                    stringResource(R.string.sleep_timer_active_end_of_item)
                } else {
                    stringResource(
                        R.string.sleep_timer_active_remaining,
                        formatSleepTimerCountdown(sleepTimerState.remainingMs),
                    )
                },
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.primary,
            )
        }
    }
}

@Composable
private fun MusicSponsorBlockStatusPill(
    isActivePlayback: Boolean,
    modifier: Modifier = Modifier,
) {
    if (!isActivePlayback) return
    val context = LocalContext.current
    val sponsorSegments by PlaybackService.sponsorSegments.collectAsState()
    val autoSkippedBanner by PlaybackService.activeAutoSkippedSegment.collectAsState()
    val sbEnabled by remember {
        UserPreferencesRepository.observeSponsorBlockEnabled(context)
    }.collectAsState()
    val sbAutoSkip by remember {
        UserPreferencesRepository.observeSponsorBlockAutoSkip(context)
    }.collectAsState()

    var currentPosMs by remember { mutableLongStateOf(0L) }
    LaunchedEffect(isActivePlayback, sponsorSegments, sbEnabled, sbAutoSkip) {
        if (!sbEnabled || sponsorSegments.isEmpty() || sbAutoSkip) {
            currentPosMs = 0L
            return@LaunchedEffect
        }
        while (isActive) {
            currentPosMs = PlaybackService.activePlayer?.currentPosition?.coerceAtLeast(0L) ?: 0L
            delay(350L)
        }
    }

    val manualSegment = if (sbEnabled && !sbAutoSkip && sponsorSegments.isNotEmpty()) {
        sponsorSegments.firstOrNull { seg ->
            currentPosMs >= seg.startMs && currentPosMs < (seg.endMs - 300L)
        }
    } else {
        null
    }

    val targetSegment = manualSegment ?: autoSkippedBanner ?: return
    val isManual = manualSegment != null
    val catColor = Color(targetSegment.category.colorArgb)
    val catLabel = stringResource(targetSegment.category.labelRes)

    Surface(
        shape = RoundedCornerShape(999.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        border = BorderStroke(1.dp, catColor.copy(alpha = 0.65f)),
        modifier = modifier.padding(bottom = 6.dp),
    ) {
        Row(
            modifier = Modifier.padding(start = 12.dp, end = 6.dp, top = 4.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(8.dp)
                    .clip(CircleShape)
                    .background(catColor),
            )
            Text(
                text = stringResource(
                    if (isManual) R.string.sponsorblock_skip_btn else R.string.sponsorblock_autoskipped_msg,
                    catLabel,
                ),
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Surface(
                onClick = {
                    if (isManual) {
                        PlaybackService.skipSponsorSegmentNow(targetSegment)
                    } else {
                        PlaybackService.undoAutoSkipSponsorSegment(targetSegment)
                    }
                },
                shape = RoundedCornerShape(999.dp),
                color = if (isManual) catColor else MaterialTheme.colorScheme.secondaryContainer,
            ) {
                Text(
                    text = if (isManual) "Skip" else stringResource(R.string.undo),
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Bold,
                    color = if (isManual) Color.Black else MaterialTheme.colorScheme.onSecondaryContainer,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                )
            }
        }
    }
}

