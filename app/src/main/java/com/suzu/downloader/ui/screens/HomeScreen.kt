package com.suzu.downloader.ui.screens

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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.PlaylistPlay
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material.icons.automirrored.filled.Sort
import androidx.compose.material.icons.automirrored.filled.ViewList
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Audiotrack
import androidx.compose.material.icons.filled.CalendarToday
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.Category
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Deselect
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.PlaylistPlay
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SelectAll
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.VideoLibrary
import androidx.compose.material.icons.filled.ViewAgenda
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material.icons.outlined.SearchOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import android.widget.Toast
import coil.compose.AsyncImage
import com.suzu.downloader.R
import com.suzu.downloader.data.model.DownloadHistoryItem
import com.suzu.downloader.data.model.MediaFormatOption
import com.suzu.downloader.data.model.MediaItem
import com.suzu.downloader.data.model.MediaTypeCategory
import com.suzu.downloader.data.model.SupportedPlatform
import com.suzu.downloader.data.model.UnifiedPreviewSheetState
import com.suzu.downloader.data.model.getFileSizeBytes
import com.suzu.downloader.data.model.mediaTypeCategory
import com.suzu.downloader.data.preferences.HistorySortMode
import com.suzu.downloader.data.preferences.HistoryViewMode
import com.suzu.downloader.data.repository.StreamPlaylistRepository
import com.suzu.downloader.downloader.DownloadFormatUtils
import com.suzu.downloader.scraper.PlatformDetector
import com.suzu.downloader.service.AudioPlaybackState
import com.suzu.downloader.service.PlaybackService
import com.suzu.downloader.sniffer.SniffedMediaItem
import com.suzu.downloader.sniffer.StreamUrlResolver
import com.suzu.downloader.sniffer.WebMediaSniffer
import com.suzu.downloader.ui.browser.BrowserActivity
import com.suzu.downloader.ui.components.ActiveDownloadCard
import com.suzu.downloader.ui.components.BatchDownloadDialog
import com.suzu.downloader.ui.components.DateGroupHeader
import com.suzu.downloader.ui.components.DownloadHistoryCard
import com.suzu.downloader.ui.components.DownloadHistoryListItem
import com.suzu.downloader.ui.components.DynamicIslandMiniPlayer
import com.suzu.downloader.ui.components.EmptyHistoryState
import com.suzu.downloader.ui.components.FileInfoBottomSheet
import com.suzu.downloader.ui.components.QuickConvertBottomSheet
import com.suzu.downloader.ui.components.QuickConvertTarget
import com.suzu.downloader.ui.components.RenameFileDialog
import com.suzu.downloader.ui.components.MediaPreviewBottomSheet
import com.suzu.downloader.ui.components.PrivateVaultBottomSheet
import com.suzu.downloader.ui.components.ScheduleDownloadDialog
import com.suzu.downloader.ui.components.SpotlightHistoryItemDialog
import com.suzu.downloader.ui.components.UnifiedPreviewBottomSheet
import com.suzu.downloader.ui.components.UrlInputSection
import com.suzu.downloader.ui.components.WatchQueueBottomSheet
import com.suzu.downloader.ui.viewer.MediaViewerActivity
import com.suzu.downloader.util.BiometricHelper
import androidx.fragment.app.FragmentActivity
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import com.suzu.downloader.ui.theme.SuzuDownloaderTheme
import com.suzu.downloader.ui.util.DateFormatter
import kotlinx.coroutines.launch

enum class HistoryGroupMode {
    DATE,
    MEDIA_TYPE,
    PLATFORM,
    NONE,
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    modifier: Modifier = Modifier,
    isForegroundScreen: Boolean = true,
    uiState: HomeUiState = HomeUiState.Empty,
    activeDownloads: List<ActiveDownloadTask> = emptyList(),
    viewMode: HistoryViewMode = HistoryViewMode.GRID,
    sortMode: HistorySortMode = HistorySortMode.NEWEST,
    thumbnailReloadKey: Int = 0,
    onToggleViewMode: () -> Unit = {},
    onSortModeChange: (HistorySortMode) -> Unit = {},
    onNavigateToSettings: () -> Unit = {},
    onOpenMusicHub: (Int, String?) -> Unit = { _, _ -> },
    onDownloadUrl: (String, Boolean) -> Unit = { _, _ -> },
    onPauseDownload: (ActiveDownloadTask) -> Unit = {},
    onResumeDownload: (ActiveDownloadTask) -> Unit = {},
    onCancelDownload: (ActiveDownloadTask) -> Unit = {},
    onMoveQueueUp: (ActiveDownloadTask) -> Unit = {},
    onMoveQueueDown: (ActiveDownloadTask) -> Unit = {},
    onSetQueuePosition: (ActiveDownloadTask, Int) -> Unit = { _, _ -> },
    onRetryDownload: (DownloadHistoryItem) -> Unit = {},
    onHistoryItemClick: (DownloadHistoryItem) -> Unit = {},
    onDeleteItem: (DownloadHistoryItem, Boolean) -> Unit = { _, _ -> },
    onBulkDelete: (List<DownloadHistoryItem>, Boolean) -> Unit = { _, _ -> },
    onShareItem: (DownloadHistoryItem) -> Unit = {},
    onOpenExternal: (DownloadHistoryItem) -> Unit = {},
    previewMediaItem: MediaItem? = null,
    isExtracting: Boolean = false,
    onDismissPreview: () -> Unit = {},
    onFormatSelected: (MediaItem, MediaFormatOption) -> Unit = { _, _ -> },
    onDownloadAllCarousel: (MediaItem) -> Unit = {},
    onDownloadBatch: (List<String>, Boolean) -> Unit = { _, _ -> },
    onScheduleDownload: (List<String>, Long, String, Boolean) -> Unit = { _, _, _, _ -> },
    unifiedPreviewState: UnifiedPreviewSheetState? = null,
    onDismissUnifiedPreview: () -> Unit = {},
    onConfirmUnifiedDownload: () -> Unit = {},
    onConfirmUnifiedSchedule: (Long, String) -> Unit = { _, _ -> },
    onTogglePreviewSelect: (String) -> Unit = {},
    onSelectPreviewFormat: (String, MediaFormatOption) -> Unit = { _, _ -> },
    onPreparePreview: (List<String>, Boolean, Boolean) -> Unit = { _, _, _ -> },
    vaultItems: List<DownloadHistoryItem> = emptyList(),
    onToggleSaveToVault: (Boolean) -> Unit = {},
    onExportFromVault: (DownloadHistoryItem) -> Unit = {},
    onMoveToVault: (DownloadHistoryItem) -> Unit = {},
    onDeleteVaultItem: (DownloadHistoryItem) -> Unit = {},
    onRenameItem: (DownloadHistoryItem, String) -> Unit = { _, _ -> },
) {
    val context = LocalContext.current
    val focusManager = LocalFocusManager.current
    val haptic = LocalHapticFeedback.current
    val gridState = rememberLazyGridState()

    val coroutineScope = rememberCoroutineScope()
    var showLocalMediaOptionsDialog by remember { mutableStateOf(false) }
    var isStreamResolving by remember { mutableStateOf(false) }

    val openLocalMediaLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments()
    ) { uris: List<Uri> ->
        if (uris.isEmpty()) return@rememberLauncherForActivityResult
        if (uris.size == 1) {
            val uri = uris.first()
            com.suzu.downloader.util.LocalMediaScanner.tryTakePersistableReadPermission(context, uri)
            val mime = runCatching { context.contentResolver.getType(uri) }.getOrNull().orEmpty().lowercase()
            val (displayName, _) = com.suzu.downloader.util.LocalMediaScanner.resolveDisplayNameAndSize(context, uri)
            val isZip = mime.contains("zip") || displayName.endsWith(".zip", ignoreCase = true)
            val isRar = mime.contains("rar") || displayName.endsWith(".rar", ignoreCase = true)
            if (isZip) {
                coroutineScope.launch {
                    isStreamResolving = true
                    val slides = try {
                        com.suzu.downloader.util.ZipExtractorHelper.openLocalZipSlides(context, uri, displayName)
                    } catch (_: Exception) {
                        emptyList()
                    }
                    isStreamResolving = false
                    if (slides.isNotEmpty()) {
                        MediaViewerActivity.startLocalPlaylist(context, slides, 0)
                    } else {
                        Toast.makeText(context, context.getString(R.string.local_zip_empty), Toast.LENGTH_SHORT).show()
                    }
                }
            } else if (isRar) {
                coroutineScope.launch {
                    isStreamResolving = true
                    var errorToast: String? = null
                    val slides = try {
                        com.suzu.downloader.util.ZipExtractorHelper.openLocalRarSlides(context, uri, displayName)
                    } catch (e: com.suzu.downloader.scraper.RemoteRarReader.UnsupportedRarException) {
                        errorToast = when (e.reason) {
                            com.suzu.downloader.scraper.RemoteRarReader.UnsupportedReason.ENCRYPTED_HEADERS,
                            com.suzu.downloader.scraper.RemoteRarReader.UnsupportedReason.ENCRYPTED_DATA -> {
                                context.getString(R.string.error_rar_encrypted_not_streamable)
                            }
                            com.suzu.downloader.scraper.RemoteRarReader.UnsupportedReason.SPLIT_ARCHIVE -> {
                                context.getString(R.string.error_rar_split_not_streamable)
                            }
                            com.suzu.downloader.scraper.RemoteRarReader.UnsupportedReason.COMPRESSED_UNSUPPORTED -> {
                                context.getString(R.string.error_rar_compressed_not_streamable)
                            }
                            else -> context.getString(R.string.local_rar_empty)
                        }
                        emptyList()
                    } catch (_: Exception) {
                        emptyList()
                    }
                    isStreamResolving = false
                    if (slides.isNotEmpty()) {
                        MediaViewerActivity.startLocalPlaylist(context, slides, 0)
                    } else {
                        Toast.makeText(
                            context,
                            errorToast ?: context.getString(R.string.local_rar_empty),
                            Toast.LENGTH_SHORT,
                        ).show()
                    }
                }
            } else if (com.suzu.downloader.util.LocalMediaScanner.classifyMediaKind(displayName, mime) ==
                com.suzu.downloader.util.LocalMediaKind.AUDIO
            ) {
                val item = com.suzu.downloader.util.LocalMediaScanner.buildLocalAudioQueueItemFast(uri, displayName)
                com.suzu.downloader.service.PlaybackService.playQueue(context, listOf(item), 0)
                onOpenMusicHub(1, null)
                coroutineScope.launch {
                    val enriched = com.suzu.downloader.util.LocalMediaScanner.enrichLocalAudioMetadata(context, listOf(item))
                    com.suzu.downloader.service.PlaybackService.updateQueueItemsMetadata(enriched)
                }
            } else {
                MediaViewerActivity.startExternal(context, uri)
            }
            return@rememberLauncherForActivityResult
        }

        // Multi-select: foto -> galeri carousel, audio -> playlist antrean Music Hub, video -> playlist video lokal
        coroutineScope.launch {
            isStreamResolving = true
            val audioItems = com.suzu.downloader.util.LocalMediaScanner.buildLocalAudioQueueFromUris(context, uris)
            val allSlides = com.suzu.downloader.util.LocalMediaScanner.buildLocalSlidesFromUris(context, uris)
            val videoSlides = allSlides.filter { it.isVideo }
            val imageSlides = allSlides.filter {
                !it.isVideo && com.suzu.downloader.util.LocalMediaScanner.classifyMediaKind(it.fileName) ==
                    com.suzu.downloader.util.LocalMediaKind.IMAGE
            }
            isStreamResolving = false

            when {
                videoSlides.isNotEmpty() -> {
                    MediaViewerActivity.startLocalPlaylist(context, videoSlides, 0)
                }
                audioItems.isNotEmpty() -> {
                    com.suzu.downloader.service.PlaybackService.playQueue(context, audioItems, 0)
                    onOpenMusicHub(1, null)
                    val enriched = com.suzu.downloader.util.LocalMediaScanner.enrichLocalAudioMetadata(context, audioItems)
                    com.suzu.downloader.service.PlaybackService.updateQueueItemsMetadata(enriched)
                }
                imageSlides.isNotEmpty() -> {
                    MediaViewerActivity.startLocalPlaylist(context, imageSlides, 0)
                }
                else -> {
                    Toast.makeText(context, context.getString(R.string.local_folder_empty), Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    val openLocalFolderLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree()
    ) { treeUri: Uri? ->
        if (treeUri != null) {
            com.suzu.downloader.util.LocalMediaScanner.tryTakePersistableReadPermission(context, treeUri)
            coroutineScope.launch {
                isStreamResolving = true
                val slides = try {
                    com.suzu.downloader.util.ZipExtractorHelper.scanLocalFolderSlides(context, treeUri)
                } catch (_: Exception) {
                    emptyList()
                }
                val isAudioFolder = slides.isNotEmpty() && slides.all {
                    !it.isVideo && com.suzu.downloader.util.LocalMediaScanner.classifyMediaKind(it.fileName) ==
                        com.suzu.downloader.util.LocalMediaKind.AUDIO
                }
                isStreamResolving = false
                if (isAudioFolder) {
                    val folderName = com.suzu.downloader.util.LocalMediaScanner.extractFolderDisplayName(context, treeUri)
                    val audioItems = slides.map { slide ->
                        com.suzu.downloader.util.LocalMediaScanner.buildLocalAudioQueueItemFast(
                            uri = Uri.parse(slide.mediaUri),
                            displayName = slide.fileName,
                            folderLabel = folderName,
                        )
                    }
                    com.suzu.downloader.service.PlaybackService.playQueue(context, audioItems, 0)
                    Toast.makeText(
                        context,
                        context.getString(R.string.music_local_playing_folder, folderName, audioItems.size),
                        Toast.LENGTH_SHORT,
                    ).show()
                    onOpenMusicHub(1, null)
                    val enriched = com.suzu.downloader.util.LocalMediaScanner.enrichLocalAudioMetadata(context, audioItems)
                    com.suzu.downloader.service.PlaybackService.updateQueueItemsMetadata(enriched)
                } else if (slides.isNotEmpty()) {
                    MediaViewerActivity.startLocalPlaylist(context, slides, 0)
                } else {
                    Toast.makeText(context, context.getString(R.string.local_folder_empty), Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    var isShowingVaultBottomSheet by remember { mutableStateOf(false) }
    var itemToDeleteFromVault by remember { mutableStateOf<DownloadHistoryItem?>(null) }
    var itemToExportFromVault by remember { mutableStateOf<DownloadHistoryItem?>(null) }

    LaunchedEffect(gridState.isScrollInProgress) {
        if (gridState.isScrollInProgress) {
            focusManager.clearFocus()
        }
    }
    var urlText by remember { mutableStateOf("") }
    var searchQuery by remember { mutableStateOf("") }
    var isSearchActive by remember { mutableStateOf(false) }
    var spotlightHistoryItem by remember { mutableStateOf<DownloadHistoryItem?>(null) }
    var isShowingWatchQueueSheet by remember { mutableStateOf(false) }
    var showClearWatchQueueConfirmDialog by remember { mutableStateOf(false) }
    var showTopBarMoreMenu by remember { mutableStateOf(false) }

    fun openPrivateVaultWithAuth() {
        val activity = context as? FragmentActivity
        if (activity != null && BiometricHelper.canAuthenticate(activity)) {
            BiometricHelper.authenticate(
                activity = activity,
                title = context.getString(R.string.vault_auth_prompt_title),
                subtitle = context.getString(R.string.vault_auth_prompt_subtitle),
                onSuccess = { isShowingVaultBottomSheet = true },
                onError = { _, err ->
                    Toast.makeText(context, err, Toast.LENGTH_SHORT).show()
                },
            )
        } else {
            Toast.makeText(
                context,
                context.getString(R.string.vault_no_lockscreen_warning),
                Toast.LENGTH_LONG,
            ).show()
            isShowingVaultBottomSheet = true
        }
    }

    var isShowingScheduleDialog by remember { mutableStateOf(false) }

    var batchUrlsToDownload by remember { mutableStateOf<List<String>?>(null) }
    var isBatchAudioOnly by remember { mutableStateOf(false) }
    var urlsToSchedule by remember { mutableStateOf<List<String>?>(null) }
    var isScheduleAudioOnly by remember { mutableStateOf(false) }

    var selectedFilterKey by rememberSaveable { mutableStateOf("ALL") }
    var groupMode by rememberSaveable { mutableStateOf(HistoryGroupMode.DATE) }
    var showGroupMenu by remember { mutableStateOf(false) }
    var showSortBottomSheet by remember { mutableStateOf(false) }

    // Multi-select & Bulk Delete state
    var isSelectionMode by rememberSaveable { mutableStateOf(false) }
    var selectedIds by rememberSaveable { mutableStateOf(setOf<Long>()) }
    var showGroupSelectMenu by remember { mutableStateOf(false) }
    var singleItemToDelete by remember { mutableStateOf<DownloadHistoryItem?>(null) }
    var itemForDoubleConfirmDelete by remember { mutableStateOf<DownloadHistoryItem?>(null) }
    var showBulkDeleteDialog by remember { mutableStateOf(false) }
    var itemsForDoubleConfirmBulkDelete by remember { mutableStateOf<List<DownloadHistoryItem>>(emptyList()) }
    var selectedItemForInfo by remember { mutableStateOf<DownloadHistoryItem?>(null) }
    var itemPendingRename by remember { mutableStateOf<DownloadHistoryItem?>(null) }
    var itemForQuickConvert by remember { mutableStateOf<QuickConvertTarget?>(null) }

    fun sendHistoryItemToPc(item: DownloadHistoryItem) {
        val uriStr = item.mediaUri
        if (uriStr.isNullOrBlank()) return
        Toast.makeText(context, context.getString(R.string.pc_transfer_sending), Toast.LENGTH_SHORT).show()
        coroutineScope.launch(kotlinx.coroutines.Dispatchers.IO) {
            val res = com.suzu.downloader.sniffer.RarRelayClient.uploadUriToPc(
                context = context,
                mediaUri = uriStr,
                filename = item.fileName,
            )
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) {
                val msg = if (res.ok) {
                    context.getString(
                        R.string.pc_transfer_sent,
                        res.hostName.ifBlank { "PC" },
                        res.filename.ifBlank { item.fileName },
                    )
                } else {
                    context.getString(R.string.pc_transfer_failed, res.error ?: "Error")
                }
                Toast.makeText(context, msg, Toast.LENGTH_LONG).show()
            }
        }
    }

    // Helper untuk mengekstrak list riwayat dari uiState
    val currentHistoryList = (uiState as? HomeUiState.Success)?.history.orEmpty()
    val audioPlaybackState by PlaybackService.playbackState.collectAsState()

    val filteredHistory = remember(currentHistoryList, selectedFilterKey, searchQuery) {
        currentHistoryList.filter { item ->
            val matchesFilter = when (selectedFilterKey) {
                "ALL" -> true
                "VIDEO" -> item.mediaTypeCategory == MediaTypeCategory.VIDEO
                "IMAGE" -> item.mediaTypeCategory == MediaTypeCategory.IMAGE
                "AUDIO" -> item.mediaTypeCategory == MediaTypeCategory.AUDIO
                "DOCUMENT" -> item.mediaTypeCategory == MediaTypeCategory.DOCUMENT
                "INSTAGRAM" -> item.platform == SupportedPlatform.INSTAGRAM
                "FACEBOOK" -> item.platform == SupportedPlatform.FACEBOOK
                "TIKTOK" -> item.platform == SupportedPlatform.TIKTOK
                "X" -> item.platform == SupportedPlatform.X
                "YOUTUBE" -> item.platform == SupportedPlatform.YOUTUBE
                "REDDIT" -> item.platform == SupportedPlatform.REDDIT
                "PINTEREST" -> item.platform == SupportedPlatform.PINTEREST
                "THREADS" -> item.platform == SupportedPlatform.THREADS
                "BLUESKY" -> item.platform == SupportedPlatform.BLUESKY
                "SOUNDCLOUD" -> item.platform == SupportedPlatform.SOUNDCLOUD
                "BANDCAMP" -> item.platform == SupportedPlatform.BANDCAMP
                "TWITCH" -> item.platform == SupportedPlatform.TWITCH
                "DAILYMOTION" -> item.platform == SupportedPlatform.DAILYMOTION
                "VIMEO" -> item.platform == SupportedPlatform.VIMEO
                "DIRECT" -> item.platform == SupportedPlatform.DIRECT_LINK
                else -> true
            }
            val matchesSearch = searchQuery.isBlank() ||
                item.fileName.contains(searchQuery.trim(), ignoreCase = true)
            matchesFilter && matchesSearch
        }
    }

    val sortedHistory = remember(filteredHistory, sortMode) {
        when (sortMode) {
            HistorySortMode.NEWEST -> filteredHistory.sortedByDescending { it.timestamp }
            HistorySortMode.OLDEST -> filteredHistory.sortedBy { it.timestamp }
            HistorySortMode.NAME_ASC -> filteredHistory.sortedBy { it.fileName.lowercase() }
            HistorySortMode.NAME_DESC -> filteredHistory.sortedByDescending { it.fileName.lowercase() }
            HistorySortMode.SIZE_DESC -> filteredHistory.sortedByDescending { it.getFileSizeBytes(context) }
            HistorySortMode.SIZE_ASC -> filteredHistory.sortedBy { it.getFileSizeBytes(context) }
            HistorySortMode.STATUS_ACTIVE_FIRST -> filteredHistory.sortedBy { if (it.status == "FAILED") 0 else 1 }
            HistorySortMode.STATUS_COMPLETED_FIRST -> filteredHistory.sortedBy { if (it.status == "COMPLETED") 0 else 1 }
        }
    }

    var userScrolledAwayFromTop by remember { mutableStateOf(false) }
    LaunchedEffect(gridState.isScrollInProgress, gridState.firstVisibleItemIndex) {
        if (gridState.firstVisibleItemIndex == 0 && gridState.firstVisibleItemScrollOffset == 0) {
            userScrolledAwayFromTop = false
        } else if (gridState.isScrollInProgress && gridState.firstVisibleItemIndex > 0) {
            userScrolledAwayFromTop = true
        }
    }

    LaunchedEffect(sortedHistory.firstOrNull()?.id, sortedHistory.size) {
        if (sortedHistory.isNotEmpty() && !userScrolledAwayFromTop && gridState.firstVisibleItemIndex > 0) {
            gridState.scrollToItem(0)
        }
    }
    LaunchedEffect(sortMode, groupMode, selectedFilterKey) {
        userScrolledAwayFromTop = false
        if (sortedHistory.isNotEmpty()) {
            gridState.scrollToItem(0)
        }
    }

    Scaffold(
        modifier = modifier,
        topBar = {
            if (isSelectionMode) {
                // Contextual Action Bar saat Multi-Select aktif
                TopAppBar(
                    title = {
                        Text(
                            text = stringResource(R.string.selection_count, selectedIds.size),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                        )
                    },
                    navigationIcon = {
                        IconButton(
                            onClick = {
                                isSelectionMode = false
                                selectedIds = emptySet()
                            },
                        ) {
                            Icon(
                                imageVector = Icons.Default.Close,
                                contentDescription = stringResource(R.string.cancel),
                            )
                        }
                    },
                    actions = {
                        val isAllSelected = filteredHistory.isNotEmpty() && selectedIds.size == filteredHistory.size

                        // Menu Seleksi Berdasarkan Grup (Video, Gambar, Audio, Hari Ini, Kemarin)
                        Box {
                            IconButton(onClick = { showGroupSelectMenu = true }) {
                                Icon(
                                    imageVector = Icons.Default.Category,
                                    contentDescription = stringResource(R.string.select_by_group),
                                )
                            }
                            DropdownMenu(
                                expanded = showGroupSelectMenu,
                                onDismissRequest = { showGroupSelectMenu = false },
                            ) {
                                val videoItems = remember(filteredHistory) {
                                    filteredHistory.filter { it.mediaTypeCategory == MediaTypeCategory.VIDEO }
                                }
                                val imageItems = remember(filteredHistory) {
                                    filteredHistory.filter { it.mediaTypeCategory == MediaTypeCategory.IMAGE }
                                }
                                val audioItems = remember(filteredHistory) {
                                    filteredHistory.filter { it.mediaTypeCategory == MediaTypeCategory.AUDIO }
                                }
                                val todayItems = remember(filteredHistory) {
                                    val todayHeader = DateFormatter.getDateGroupHeader(System.currentTimeMillis(), context)
                                    filteredHistory.filter { DateFormatter.getDateGroupHeader(it.timestamp, context) == todayHeader }
                                }
                                val yesterdayItems = remember(filteredHistory) {
                                    val yesterdayHeader = DateFormatter.getDateGroupHeader(System.currentTimeMillis() - 86400000L, context)
                                    filteredHistory.filter { DateFormatter.getDateGroupHeader(it.timestamp, context) == yesterdayHeader }
                                }

                                if (videoItems.isNotEmpty()) {
                                    val ids = videoItems.map { it.id }.toSet()
                                    val allSel = ids.all { selectedIds.contains(it) }
                                    DropdownMenuItem(
                                        text = { Text("${stringResource(R.string.filter_video)} (${videoItems.size})") },
                                        leadingIcon = {
                                            Icon(
                                                imageVector = Icons.Default.Movie,
                                                contentDescription = null,
                                                tint = MaterialTheme.colorScheme.primary,
                                            )
                                        },
                                        trailingIcon = {
                                            Checkbox(
                                                checked = allSel,
                                                onCheckedChange = null,
                                            )
                                        },
                                        onClick = {
                                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                            selectedIds = if (allSel) selectedIds - ids else selectedIds + ids
                                            if (selectedIds.isEmpty()) isSelectionMode = false
                                            showGroupSelectMenu = false
                                        },
                                    )
                                }
                                if (imageItems.isNotEmpty()) {
                                    val ids = imageItems.map { it.id }.toSet()
                                    val allSel = ids.all { selectedIds.contains(it) }
                                    DropdownMenuItem(
                                        text = { Text("${stringResource(R.string.filter_image)} (${imageItems.size})") },
                                        leadingIcon = {
                                            Icon(
                                                imageVector = Icons.Default.Image,
                                                contentDescription = null,
                                                tint = MaterialTheme.colorScheme.primary,
                                            )
                                        },
                                        trailingIcon = {
                                            Checkbox(
                                                checked = allSel,
                                                onCheckedChange = null,
                                            )
                                        },
                                        onClick = {
                                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                            selectedIds = if (allSel) selectedIds - ids else selectedIds + ids
                                            if (selectedIds.isEmpty()) isSelectionMode = false
                                            showGroupSelectMenu = false
                                        },
                                    )
                                }
                                if (audioItems.isNotEmpty()) {
                                    val ids = audioItems.map { it.id }.toSet()
                                    val allSel = ids.all { selectedIds.contains(it) }
                                    DropdownMenuItem(
                                        text = { Text("${stringResource(R.string.filter_audio)} (${audioItems.size})") },
                                        leadingIcon = {
                                            Icon(
                                                imageVector = Icons.Default.Audiotrack,
                                                contentDescription = null,
                                                tint = MaterialTheme.colorScheme.primary,
                                            )
                                        },
                                        trailingIcon = {
                                            Checkbox(
                                                checked = allSel,
                                                onCheckedChange = null,
                                            )
                                        },
                                        onClick = {
                                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                            selectedIds = if (allSel) selectedIds - ids else selectedIds + ids
                                            if (selectedIds.isEmpty()) isSelectionMode = false
                                            showGroupSelectMenu = false
                                        },
                                    )
                                }
                                if (todayItems.isNotEmpty()) {
                                    val ids = todayItems.map { it.id }.toSet()
                                    val allSel = ids.all { selectedIds.contains(it) }
                                    DropdownMenuItem(
                                        text = { Text("${DateFormatter.getDateGroupHeader(System.currentTimeMillis(), context)} (${todayItems.size})") },
                                        leadingIcon = {
                                            Icon(
                                                imageVector = Icons.Default.CalendarToday,
                                                contentDescription = null,
                                                tint = MaterialTheme.colorScheme.primary,
                                            )
                                        },
                                        trailingIcon = {
                                            Checkbox(
                                                checked = allSel,
                                                onCheckedChange = null,
                                            )
                                        },
                                        onClick = {
                                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                            selectedIds = if (allSel) selectedIds - ids else selectedIds + ids
                                            if (selectedIds.isEmpty()) isSelectionMode = false
                                            showGroupSelectMenu = false
                                        },
                                    )
                                }
                                if (yesterdayItems.isNotEmpty()) {
                                    val ids = yesterdayItems.map { it.id }.toSet()
                                    val allSel = ids.all { selectedIds.contains(it) }
                                    DropdownMenuItem(
                                        text = { Text("${DateFormatter.getDateGroupHeader(System.currentTimeMillis() - 86400000L, context)} (${yesterdayItems.size})") },
                                        leadingIcon = {
                                            Icon(
                                                imageVector = Icons.Default.CalendarToday,
                                                contentDescription = null,
                                                tint = MaterialTheme.colorScheme.primary,
                                            )
                                        },
                                        trailingIcon = {
                                            Checkbox(
                                                checked = allSel,
                                                onCheckedChange = null,
                                            )
                                        },
                                        onClick = {
                                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                            selectedIds = if (allSel) selectedIds - ids else selectedIds + ids
                                            if (selectedIds.isEmpty()) isSelectionMode = false
                                            showGroupSelectMenu = false
                                        },
                                    )
                                }
                            }
                        }

                        IconButton(
                            onClick = {
                                selectedIds = if (isAllSelected) {
                                    emptySet()
                                } else {
                                    filteredHistory.map { it.id }.toSet()
                                }
                            },
                        ) {
                            Icon(
                                imageVector = if (isAllSelected) Icons.Default.Deselect else Icons.Default.SelectAll,
                                contentDescription = if (isAllSelected) stringResource(R.string.deselect_all) else stringResource(R.string.select_all),
                            )
                        }
                        IconButton(
                            onClick = { showBulkDeleteDialog = true },
                            enabled = selectedIds.isNotEmpty(),
                        ) {
                            Icon(
                                imageVector = Icons.Default.Delete,
                                contentDescription = stringResource(R.string.delete_history_item),
                                tint = if (selectedIds.isNotEmpty()) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f),
                            )
                        }
                    },
                )
            } else if (isSearchActive) {
                TopAppBar(
                    title = {
                        TextField(
                            value = searchQuery,
                            onValueChange = { searchQuery = it },
                            placeholder = {
                                Text(
                                    text = stringResource(R.string.search_history_hint),
                                    style = MaterialTheme.typography.bodyLarge,
                                )
                            },
                            singleLine = true,
                            colors = TextFieldDefaults.colors(
                                focusedContainerColor = Color.Transparent,
                                unfocusedContainerColor = Color.Transparent,
                                focusedIndicatorColor = Color.Transparent,
                                unfocusedIndicatorColor = Color.Transparent,
                            ),
                            modifier = Modifier.fillMaxWidth(),
                        )
                    },
                    navigationIcon = {
                        IconButton(
                            onClick = {
                                isSearchActive = false
                                searchQuery = ""
                            },
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                contentDescription = stringResource(R.string.action_close_search),
                            )
                        }
                    },
                    actions = {
                        if (searchQuery.isNotEmpty()) {
                            IconButton(onClick = { searchQuery = "" }) {
                                Icon(
                                    imageVector = Icons.Default.Clear,
                                    contentDescription = stringResource(R.string.clear),
                                )
                            }
                        }
                    },
                )
            } else {
                TopAppBar(
                    title = {
                        Text(
                            text = stringResource(R.string.app_name),
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    },
                    actions = {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            IconButton(
                                onClick = {
                                    onOpenMusicHub(
                                        if (audioPlaybackState.isQueueMode) 1 else 0,
                                        null,
                                    )
                                },
                                modifier = Modifier.size(40.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Filled.QueueMusic,
                                    contentDescription = stringResource(R.string.music_hub_title),
                                    modifier = Modifier.size(22.dp),
                                )
                            }
                            IconButton(
                                onClick = {
                                    context.startActivity(BrowserActivity.createIntent(context, initialUrl = urlText.ifBlank { null }))
                                },
                                modifier = Modifier.size(40.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Public,
                                    contentDescription = stringResource(R.string.browser_title),
                                    modifier = Modifier.size(22.dp),
                                )
                            }
                            IconButton(
                                onClick = { isSearchActive = true },
                                modifier = Modifier.size(40.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Search,
                                    contentDescription = stringResource(R.string.search_history_hint),
                                    modifier = Modifier.size(22.dp),
                                )
                            }
                            Box {
                                IconButton(
                                    onClick = { showTopBarMoreMenu = true },
                                    modifier = Modifier.size(40.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.MoreVert,
                                        contentDescription = stringResource(R.string.more_options),
                                        modifier = Modifier.size(22.dp),
                                    )
                                }
                                DropdownMenu(
                                    expanded = showTopBarMoreMenu,
                                    onDismissRequest = { showTopBarMoreMenu = false },
                                ) {
                                    DropdownMenuItem(
                                        text = { Text(stringResource(R.string.open_local_video)) },
                                        leadingIcon = {
                                            Icon(
                                                imageVector = Icons.Default.VideoLibrary,
                                                contentDescription = null,
                                            )
                                        },
                                        onClick = {
                                            showTopBarMoreMenu = false
                                            showLocalMediaOptionsDialog = true
                                        },
                                    )
                                    DropdownMenuItem(
                                        text = { Text(stringResource(R.string.vault_title)) },
                                        leadingIcon = {
                                            Icon(
                                                imageVector = Icons.Default.Lock,
                                                contentDescription = null,
                                            )
                                        },
                                        onClick = {
                                            showTopBarMoreMenu = false
                                            openPrivateVaultWithAuth()
                                        },
                                    )
                                    DropdownMenuItem(
                                        text = {
                                            Text(
                                                stringResource(
                                                    if (viewMode == HistoryViewMode.GRID) {
                                                        R.string.view_mode_list
                                                    } else {
                                                        R.string.view_mode_grid
                                                    }
                                                )
                                            )
                                        },
                                        leadingIcon = {
                                            Icon(
                                                imageVector = if (viewMode == HistoryViewMode.GRID) {
                                                    Icons.AutoMirrored.Filled.ViewList
                                                } else {
                                                    Icons.Default.GridView
                                                },
                                                contentDescription = null,
                                            )
                                        },
                                        onClick = {
                                            showTopBarMoreMenu = false
                                            onToggleViewMode()
                                        },
                                    )
                                    HorizontalDivider()
                                    DropdownMenuItem(
                                        text = { Text(stringResource(R.string.settings)) },
                                        leadingIcon = {
                                            Icon(
                                                imageVector = Icons.Default.Settings,
                                                contentDescription = null,
                                            )
                                        },
                                        onClick = {
                                            showTopBarMoreMenu = false
                                            onNavigateToSettings()
                                        },
                                    )
                                }
                            }
                        }
                    },
                )
            }
        },
        bottomBar = {
            DynamicIslandMiniPlayer(
                visible = isForegroundScreen && audioPlaybackState.isActive && !isSelectionMode,
                state = audioPlaybackState,
                onTogglePlayPause = { PlaybackService.togglePlayPause() },
                onSkipPrevious = { PlaybackService.skipToPrevious(context) },
                onSkipNext = { PlaybackService.skipToNext(context) },
                onStop = { PlaybackService.stopPlayback(context) },
                onOpenPlayer = {
                    if (audioPlaybackState.isQueueMode) {
                        onOpenMusicHub(1, null)
                    } else {
                        val matched = currentHistoryList.firstOrNull {
                            !it.mediaUri.isNullOrBlank() && it.mediaUri == audioPlaybackState.mediaUri
                        }
                        if (matched != null) {
                            onHistoryItemClick(matched)
                        } else if (audioPlaybackState.mediaUri.isNotBlank()) {
                            runCatching {
                                MediaViewerActivity.startExternal(context, Uri.parse(audioPlaybackState.mediaUri))
                            }
                        }
                    }
                },
            )
        },
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
        ) {
            // Header: Input URL / Download Section (hanya tampil jika tidak dalam mode seleksi)
            if (!isSelectionMode) {
                UrlInputSection(
                    urlText = urlText,
                    onUrlChange = { urlText = it },
                    onOpenWatchQueue = { isShowingWatchQueueSheet = true },
                    onDownloadClick = { url, isAudioOnly ->
                        val urls = com.suzu.downloader.util.UrlExtractor.extractUrls(url).ifEmpty { listOf(url) }
                        if (urls.any { PlatformDetector.isLiveStreamUrl(it) }) {
                            Toast.makeText(context, context.getString(R.string.error_live_stream_not_supported), Toast.LENGTH_LONG).show()
                        } else {
                            onPreparePreview(urls, isAudioOnly, false)
                        }
                    },
                    onBatchDownloadClick = { urls, isAudioOnly ->
                        if (urls.any { PlatformDetector.isLiveStreamUrl(it) }) {
                            Toast.makeText(context, context.getString(R.string.error_live_stream_not_supported), Toast.LENGTH_LONG).show()
                        } else {
                            onPreparePreview(urls, isAudioOnly, false)
                        }
                    },
                    onScheduleClick = { urls, isAudioOnly ->
                        if (urls.any { PlatformDetector.isLiveStreamUrl(it) }) {
                            Toast.makeText(context, context.getString(R.string.error_live_stream_not_supported), Toast.LENGTH_LONG).show()
                        } else {
                            onPreparePreview(urls, isAudioOnly, true)
                        }
                    },
                    onStreamClick = { streamUrl ->
                        coroutineScope.launch {
                            isStreamResolving = true
                            when (val res = StreamUrlResolver.resolveStreamItems(context, streamUrl)) {
                                is StreamUrlResolver.BatchResolveResult.Success -> {
                                    val items = res.sniffedItems
                                    if (items.size == 1) {
                                        MediaViewerActivity.startOnlineStream(context, items.first())
                                    } else {
                                        StreamPlaylistRepository.addItems(items)
                                        Toast.makeText(
                                            context,
                                            context.getString(R.string.watch_queue_items_added, items.size),
                                            Toast.LENGTH_SHORT,
                                        ).show()
                                        MediaViewerActivity.startPlaylist(context, 0)
                                    }
                                }
                                is StreamUrlResolver.BatchResolveResult.Error -> {
                                    Toast.makeText(context, res.message, Toast.LENGTH_LONG).show()
                                }
                            }
                            isStreamResolving = false
                        }
                    },
                )

                val watchQueue by StreamPlaylistRepository.playlist.collectAsState()
                if (watchQueue.isNotEmpty()) {
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 4.dp)
                            .clickable { isShowingWatchQueueSheet = true },
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.7f),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.secondary.copy(alpha = 0.3f)),
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.weight(1f, fill = false),
                            ) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Filled.PlaylistPlay,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.secondary,
                                    modifier = Modifier.size(20.dp),
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = stringResource(R.string.watch_queue_indicator, watchQueue.size),
                                    style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                FilledTonalButton(
                                    onClick = {
                                        MediaViewerActivity.startPlaylist(context, 0)
                                    },
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                    shape = RoundedCornerShape(8.dp),
                                    modifier = Modifier.height(32.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.PlayArrow,
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp),
                                    )
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text(
                                        text = stringResource(R.string.watch_queue_play),
                                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                                    )
                                }
                                IconButton(
                                    onClick = {
                                        showClearWatchQueueConfirmDialog = true
                                    },
                                    modifier = Modifier.size(32.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Close,
                                        contentDescription = stringResource(R.string.watch_queue_clear),
                                        tint = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.7f),
                                        modifier = Modifier.size(18.dp),
                                    )
                                }
                            }
                        }
                    }
                }

                if (isExtracting || isStreamResolving) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 20.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center,
                    ) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp,
                            color = MaterialTheme.colorScheme.primary,
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Text(
                            text = if (isStreamResolving) {
                                stringResource(R.string.watch_queue_resolving)
                            } else {
                                stringResource(R.string.checking_media_info)
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                }

                // Active Downloads Progress Card Section
                if (activeDownloads.isNotEmpty()) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 6.dp),
                    ) {
                        activeDownloads.forEach { task ->
                            ActiveDownloadCard(
                                task = task,
                                onPause = onPauseDownload,
                                onResume = onResumeDownload,
                                onCancel = onCancelDownload,
                                onMoveUp = onMoveQueueUp,
                                onMoveDown = onMoveQueueDown,
                                onSetPosition = onSetQueuePosition,
                            )
                        }
                    }
                }
            }

            // Expanded Filter, Sort & Grouping Controls
            val filterOptions = listOf(
                "ALL" to stringResource(R.string.category_all),
                "VIDEO" to stringResource(R.string.filter_video),
                "IMAGE" to stringResource(R.string.filter_image),
                "AUDIO" to stringResource(R.string.filter_audio),
                "DOCUMENT" to stringResource(R.string.filter_document),
                "INSTAGRAM" to "Instagram",
                "FACEBOOK" to "Facebook",
                "TIKTOK" to "TikTok",
                "X" to "X",
                "YOUTUBE" to "YouTube",
                "REDDIT" to "Reddit",
                "PINTEREST" to "Pinterest",
                "THREADS" to "Threads",
                "BLUESKY" to "Bluesky",
                "SOUNDCLOUD" to "SoundCloud",
                "BANDCAMP" to "Bandcamp",
                "TWITCH" to "Twitch",
                "DAILYMOTION" to "Dailymotion",
                "VIMEO" to "Vimeo",
                "DIRECT" to stringResource(R.string.platform_direct),
            )

            if (isSelectionMode) {
                // Baris Seleksi Cepat per Grup saat mode multi-select aktif
                val videoItems = remember(filteredHistory) {
                    filteredHistory.filter { it.mediaTypeCategory == MediaTypeCategory.VIDEO }
                }
                val imageItems = remember(filteredHistory) {
                    filteredHistory.filter { it.mediaTypeCategory == MediaTypeCategory.IMAGE }
                }
                val audioItems = remember(filteredHistory) {
                    filteredHistory.filter { it.mediaTypeCategory == MediaTypeCategory.AUDIO }
                }
                val todayItems = remember(filteredHistory) {
                    val todayHeader = DateFormatter.getDateGroupHeader(System.currentTimeMillis(), context)
                    filteredHistory.filter { DateFormatter.getDateGroupHeader(it.timestamp, context) == todayHeader }
                }
                val yesterdayItems = remember(filteredHistory) {
                    val yesterdayHeader = DateFormatter.getDateGroupHeader(System.currentTimeMillis() - 86400000L, context)
                    filteredHistory.filter { DateFormatter.getDateGroupHeader(it.timestamp, context) == yesterdayHeader }
                }

                LazyRow(
                    contentPadding = PaddingValues(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 4.dp),
                ) {
                    if (videoItems.isNotEmpty()) {
                        val ids = videoItems.map { it.id }.toSet()
                        val allSel = ids.all { selectedIds.contains(it) }
                        item {
                            FilterChip(
                                selected = allSel,
                                onClick = {
                                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                    selectedIds = if (allSel) selectedIds - ids else selectedIds + ids
                                    if (selectedIds.isEmpty()) isSelectionMode = false
                                },
                                label = { Text("${stringResource(R.string.filter_video)} (${videoItems.size})") },
                                leadingIcon = {
                                    Icon(
                                        imageVector = Icons.Default.Movie,
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp),
                                    )
                                },
                            )
                        }
                    }
                    if (imageItems.isNotEmpty()) {
                        val ids = imageItems.map { it.id }.toSet()
                        val allSel = ids.all { selectedIds.contains(it) }
                        item {
                            FilterChip(
                                selected = allSel,
                                onClick = {
                                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                    selectedIds = if (allSel) selectedIds - ids else selectedIds + ids
                                    if (selectedIds.isEmpty()) isSelectionMode = false
                                },
                                label = { Text("${stringResource(R.string.filter_image)} (${imageItems.size})") },
                                leadingIcon = {
                                    Icon(
                                        imageVector = Icons.Default.Image,
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp),
                                    )
                                },
                            )
                        }
                    }
                    if (audioItems.isNotEmpty()) {
                        val ids = audioItems.map { it.id }.toSet()
                        val allSel = ids.all { selectedIds.contains(it) }
                        item {
                            FilterChip(
                                selected = allSel,
                                onClick = {
                                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                    selectedIds = if (allSel) selectedIds - ids else selectedIds + ids
                                    if (selectedIds.isEmpty()) isSelectionMode = false
                                },
                                label = { Text("${stringResource(R.string.filter_audio)} (${audioItems.size})") },
                                leadingIcon = {
                                    Icon(
                                        imageVector = Icons.Default.Audiotrack,
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp),
                                    )
                                },
                            )
                        }
                    }
                    if (todayItems.isNotEmpty()) {
                        val ids = todayItems.map { it.id }.toSet()
                        val allSel = ids.all { selectedIds.contains(it) }
                        item {
                            FilterChip(
                                selected = allSel,
                                onClick = {
                                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                    selectedIds = if (allSel) selectedIds - ids else selectedIds + ids
                                    if (selectedIds.isEmpty()) isSelectionMode = false
                                },
                                label = { Text("${DateFormatter.getDateGroupHeader(System.currentTimeMillis(), context)} (${todayItems.size})") },
                                leadingIcon = {
                                    Icon(
                                        imageVector = Icons.Default.CalendarToday,
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp),
                                    )
                                },
                            )
                        }
                    }
                    if (yesterdayItems.isNotEmpty()) {
                        val ids = yesterdayItems.map { it.id }.toSet()
                        val allSel = ids.all { selectedIds.contains(it) }
                        item {
                            FilterChip(
                                selected = allSel,
                                onClick = {
                                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                    selectedIds = if (allSel) selectedIds - ids else selectedIds + ids
                                    if (selectedIds.isEmpty()) isSelectionMode = false
                                },
                                label = { Text("${DateFormatter.getDateGroupHeader(System.currentTimeMillis() - 86400000L, context)} (${yesterdayItems.size})") },
                                leadingIcon = {
                                    Icon(
                                        imageVector = Icons.Default.CalendarToday,
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp),
                                    )
                                },
                            )
                        }
                    }
                }
            } else {
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 4.dp),
                ) {
                // Tombol "Urutkan" (FDM Style)
                item {
                    val sortLabel = when (sortMode) {
                        HistorySortMode.NEWEST -> stringResource(R.string.sort_newest)
                        HistorySortMode.OLDEST -> stringResource(R.string.sort_oldest)
                        HistorySortMode.NAME_ASC -> stringResource(R.string.sort_name_asc)
                        HistorySortMode.NAME_DESC -> stringResource(R.string.sort_name_desc)
                        HistorySortMode.SIZE_DESC -> stringResource(R.string.sort_size_desc)
                        HistorySortMode.SIZE_ASC -> stringResource(R.string.sort_size_asc)
                        HistorySortMode.STATUS_ACTIVE_FIRST -> stringResource(R.string.sort_status_active_first)
                        HistorySortMode.STATUS_COMPLETED_FIRST -> stringResource(R.string.sort_status_completed_first)
                    }
                    FilterChip(
                        selected = true,
                        onClick = { showSortBottomSheet = true },
                        label = { Text(sortLabel) },
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.Sort,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                            )
                        },
                        trailingIcon = {
                            Icon(
                                imageVector = Icons.Default.ArrowDropDown,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                            )
                        },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = MaterialTheme.colorScheme.secondaryContainer,
                            selectedLabelColor = MaterialTheme.colorScheme.onSecondaryContainer,
                        ),
                    )
                }

                // Grouping Mode Chip dengan Dropdown Menu
                item {
                    Box {
                        FilterChip(
                            selected = groupMode != HistoryGroupMode.NONE,
                            onClick = { showGroupMenu = true },
                            label = {
                                val groupLabel = when (groupMode) {
                                    HistoryGroupMode.DATE -> stringResource(R.string.group_by_date)
                                    HistoryGroupMode.MEDIA_TYPE -> stringResource(R.string.group_by_media_type)
                                    HistoryGroupMode.PLATFORM -> stringResource(R.string.group_by_platform)
                                    HistoryGroupMode.NONE -> stringResource(R.string.group_by_none)
                                }
                                Text("${stringResource(R.string.group_by)}: $groupLabel")
                            },
                            leadingIcon = {
                                Icon(
                                    imageVector = Icons.Default.Tune,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp),
                                )
                            },
                            trailingIcon = {
                                Icon(
                                    imageVector = Icons.Default.ArrowDropDown,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp),
                                )
                            },
                        )

                        DropdownMenu(
                            expanded = showGroupMenu,
                            onDismissRequest = { showGroupMenu = false },
                        ) {
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.group_by_date)) },
                                leadingIcon = {
                                    Icon(Icons.Default.CalendarToday, contentDescription = null, modifier = Modifier.size(20.dp))
                                },
                                onClick = {
                                    groupMode = HistoryGroupMode.DATE
                                    showGroupMenu = false
                                },
                            )
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.group_by_media_type)) },
                                leadingIcon = {
                                    Icon(Icons.Default.Category, contentDescription = null, modifier = Modifier.size(20.dp))
                                },
                                onClick = {
                                    groupMode = HistoryGroupMode.MEDIA_TYPE
                                    showGroupMenu = false
                                },
                            )
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.group_by_platform)) },
                                leadingIcon = {
                                    Icon(Icons.Default.Public, contentDescription = null, modifier = Modifier.size(20.dp))
                                },
                                onClick = {
                                    groupMode = HistoryGroupMode.PLATFORM
                                    showGroupMenu = false
                                },
                            )
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.group_by_none)) },
                                leadingIcon = {
                                    Icon(Icons.Default.ViewAgenda, contentDescription = null, modifier = Modifier.size(20.dp))
                                },
                                onClick = {
                                    groupMode = HistoryGroupMode.NONE
                                    showGroupMenu = false
                                },
                            )
                        }
                    }
                }

                // Filter Category Chips (Tanpa Emoji, Menggunakan Vector Icon)
                items(filterOptions) { (key, label) ->
                    val isSelected = selectedFilterKey == key
                    FilterChip(
                        selected = isSelected,
                        onClick = { selectedFilterKey = key },
                        label = { Text(label) },
                        leadingIcon = {
                            val chipIcon = when (key) {
                                "VIDEO" -> Icons.Default.Movie
                                "IMAGE" -> Icons.Default.Image
                                "AUDIO" -> Icons.Default.Audiotrack
                                "DOCUMENT" -> Icons.Default.Description
                                "INSTAGRAM" -> Icons.Default.CameraAlt
                                "DIRECT" -> Icons.Default.Link
                                else -> if (isSelected) Icons.Default.Check else null
                            }
                            if (chipIcon != null) {
                                Icon(
                                    imageVector = chipIcon,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp),
                                )
                            }
                        },
                    )
                }
            }
        }

            // Content Area: LazyVerticalGrid yang mendukung Mode Grid (2 kolom) & Mode List (1 kolom)
            when (uiState) {
                is HomeUiState.Loading -> {
                    Box(
                        modifier = Modifier.fillMaxSize(),
                        contentAlignment = Alignment.Center,
                    ) {
                        CircularProgressIndicator()
                    }
                }

                is HomeUiState.Empty -> {
                    EmptyHistoryState(
                        modifier = Modifier.fillMaxSize(),
                        onOpenLocalMedia = {
                            showLocalMediaOptionsDialog = true
                        },
                    )
                }

                is HomeUiState.Success -> {
                    if (uiState.history.isEmpty()) {
                        EmptyHistoryState(
                            modifier = Modifier.fillMaxSize(),
                            onOpenLocalMedia = {
                                showLocalMediaOptionsDialog = true
                            },
                        )
                    } else if (filteredHistory.isEmpty()) {
                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(horizontal = 32.dp, vertical = 48.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center,
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.SearchOff,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
                                modifier = Modifier.size(64.dp),
                            )
                            Spacer(modifier = Modifier.height(16.dp))
                            Text(
                                text = stringResource(R.string.no_search_results),
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurface,
                                textAlign = TextAlign.Center,
                            )
                            Spacer(modifier = Modifier.height(8.dp))
                            Text(
                                text = stringResource(R.string.no_search_results_desc),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                textAlign = TextAlign.Center,
                            )
                            Spacer(modifier = Modifier.height(16.dp))
                            TextButton(
                                onClick = {
                                    selectedFilterKey = "ALL"
                                    searchQuery = ""
                                },
                            ) {
                                Text(stringResource(R.string.reset_filters))
                            }
                        }
                    } else {
                        val groupedHistory = remember(sortedHistory, groupMode, context) {
                            when (groupMode) {
                                HistoryGroupMode.NONE -> emptyMap()
                                HistoryGroupMode.DATE -> {
                                    sortedHistory.groupBy { item ->
                                        DateFormatter.getDateGroupHeader(item.timestamp, context)
                                    }
                                }
                                HistoryGroupMode.MEDIA_TYPE -> {
                                    sortedHistory.groupBy { item ->
                                        when (item.mediaTypeCategory) {
                                            MediaTypeCategory.VIDEO -> context.getString(R.string.filter_video)
                                            MediaTypeCategory.IMAGE -> context.getString(R.string.filter_image)
                                            MediaTypeCategory.AUDIO -> context.getString(R.string.filter_audio)
                                            MediaTypeCategory.DOCUMENT -> context.getString(R.string.filter_document)
                                        }
                                    }
                                }
                                HistoryGroupMode.PLATFORM -> {
                                    sortedHistory.groupBy { item ->
                                        item.platform.displayName
                                    }
                                }
                            }
                        }

                        val columnCount = if (viewMode == HistoryViewMode.GRID) 2 else 1

                        LazyVerticalGrid(
                            state = gridState,
                            columns = GridCells.Fixed(columnCount),
                            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier.fillMaxSize(),
                        ) {
                            if (groupMode == HistoryGroupMode.NONE) {
                                items(
                                    items = sortedHistory,
                                    key = { it.id },
                                ) { item ->
                                    val isSelected = selectedIds.contains(item.id)
                                    if (viewMode == HistoryViewMode.GRID) {
                                        DownloadHistoryCard(
                                            item = item,
                                            isSelected = isSelected,
                                            isSelectionMode = isSelectionMode,
                                            thumbnailReloadKey = thumbnailReloadKey,
                                            onClick = {
                                                if (isSelectionMode) {
                                                    selectedIds = if (isSelected) selectedIds - item.id else selectedIds + item.id
                                                    if (selectedIds.isEmpty()) isSelectionMode = false
                                                } else {
                                                    onHistoryItemClick(item)
                                                }
                                            },
                                            onLongClick = {
                                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                                if (isSelectionMode) {
                                                    selectedIds = if (isSelected) selectedIds - item.id else selectedIds + item.id
                                                    if (selectedIds.isEmpty()) isSelectionMode = false
                                                } else {
                                                    spotlightHistoryItem = item
                                                }
                                            },
                                            onDeleteClick = {
                                                singleItemToDelete = item
                                            },
                                            onShareClick = {
                                                onShareItem(item)
                                            },
                                            onRetryClick = {
                                                onRetryDownload(item)
                                            },
                                            onInfoClick = {
                                                selectedItemForInfo = item
                                            },
                                            onRenameClick = {
                                                itemPendingRename = item
                                            },
                                            onConvertClick = if (!item.isMissingPhysicalFile &&
                                                item.status == "COMPLETED" &&
                                                !item.mediaUri.isNullOrBlank() &&
                                                item.mediaTypeCategory in setOf(MediaTypeCategory.VIDEO, MediaTypeCategory.IMAGE, MediaTypeCategory.AUDIO)
                                            ) {
                                                {
                                                    itemForQuickConvert = QuickConvertTarget(
                                                        mediaUri = item.mediaUri,
                                                        fileName = item.fileName,
                                                        isVideo = item.isVideo,
                                                        platform = item.platform.displayName,
                                                        sourceUrl = item.sourceUrl,
                                                    )
                                                }
                                            } else null,
                                            onSendToPcClick = if (!item.isMissingPhysicalFile &&
                                                item.status == "COMPLETED" &&
                                                !item.mediaUri.isNullOrBlank()
                                            ) {
                                                { sendHistoryItemToPc(item) }
                                            } else null,
                                        )
                                    } else {
                                        DownloadHistoryListItem(
                                            item = item,
                                            isSelected = isSelected,
                                            isSelectionMode = isSelectionMode,
                                            thumbnailReloadKey = thumbnailReloadKey,
                                            onClick = {
                                                if (isSelectionMode) {
                                                    selectedIds = if (isSelected) selectedIds - item.id else selectedIds + item.id
                                                    if (selectedIds.isEmpty()) isSelectionMode = false
                                                } else {
                                                    onHistoryItemClick(item)
                                                }
                                            },
                                            onLongClick = {
                                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                                if (isSelectionMode) {
                                                    selectedIds = if (isSelected) selectedIds - item.id else selectedIds + item.id
                                                    if (selectedIds.isEmpty()) isSelectionMode = false
                                                } else {
                                                    spotlightHistoryItem = item
                                                }
                                            },
                                            onDeleteClick = {
                                                singleItemToDelete = item
                                            },
                                            onShareClick = {
                                                onShareItem(item)
                                            },
                                            onRetryClick = {
                                                onRetryDownload(item)
                                            },
                                            onInfoClick = {
                                                selectedItemForInfo = item
                                            },
                                            onRenameClick = {
                                                itemPendingRename = item
                                            },
                                            onConvertClick = if (!item.isMissingPhysicalFile &&
                                                item.status == "COMPLETED" &&
                                                !item.mediaUri.isNullOrBlank() &&
                                                item.mediaTypeCategory in setOf(MediaTypeCategory.VIDEO, MediaTypeCategory.IMAGE, MediaTypeCategory.AUDIO)
                                            ) {
                                                {
                                                    itemForQuickConvert = QuickConvertTarget(
                                                        mediaUri = item.mediaUri,
                                                        fileName = item.fileName,
                                                        isVideo = item.isVideo,
                                                        platform = item.platform.displayName,
                                                        sourceUrl = item.sourceUrl,
                                                    )
                                                }
                                            } else null,
                                            onSendToPcClick = if (!item.isMissingPhysicalFile &&
                                                item.status == "COMPLETED" &&
                                                !item.mediaUri.isNullOrBlank()
                                            ) {
                                                { sendHistoryItemToPc(item) }
                                            } else null,
                                        )
                                    }
                                }
                            } else {
                                groupedHistory.forEach { (groupTitle, itemsInGroup) ->
                                    val headerIcon = when (groupMode) {
                                        HistoryGroupMode.DATE -> Icons.Default.CalendarToday
                                        HistoryGroupMode.MEDIA_TYPE -> when (groupTitle) {
                                            context.getString(R.string.filter_video) -> Icons.Default.Movie
                                            context.getString(R.string.filter_image) -> Icons.Default.Image
                                            context.getString(R.string.filter_audio) -> Icons.Default.Audiotrack
                                            else -> Icons.Default.Description
                                        }
                                        HistoryGroupMode.PLATFORM -> Icons.Default.Public
                                        HistoryGroupMode.NONE -> Icons.Default.CalendarToday
                                    }
                                    item(
                                        key = "header_$groupTitle",
                                        span = { GridItemSpan(maxLineSpan) },
                                    ) {
                                        val groupItemIds = remember(itemsInGroup) { itemsInGroup.map { it.id }.toSet() }
                                        val isGroupSelected = groupItemIds.isNotEmpty() && groupItemIds.all { selectedIds.contains(it) }
                                        val isGroupPartial = !isGroupSelected && groupItemIds.any { selectedIds.contains(it) }

                                        DateGroupHeader(
                                            title = groupTitle,
                                            count = itemsInGroup.size,
                                            icon = headerIcon,
                                            isSelectionMode = isSelectionMode,
                                            isGroupSelected = isGroupSelected,
                                            isGroupPartial = isGroupPartial,
                                            onToggleGroupSelect = {
                                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                                selectedIds = if (isGroupSelected) {
                                                    selectedIds - groupItemIds
                                                } else {
                                                    selectedIds + groupItemIds
                                                }
                                                if (selectedIds.isEmpty()) {
                                                    isSelectionMode = false
                                                }
                                            },
                                        )
                                    }

                                    items(
                                        items = itemsInGroup,
                                        key = { it.id },
                                    ) { item ->
                                        val isSelected = selectedIds.contains(item.id)

                                        if (viewMode == HistoryViewMode.GRID) {
                                            DownloadHistoryCard(
                                                item = item,
                                                isSelected = isSelected,
                                                isSelectionMode = isSelectionMode,
                                                thumbnailReloadKey = thumbnailReloadKey,
                                                onClick = {
                                                    if (isSelectionMode) {
                                                        selectedIds = if (isSelected) selectedIds - item.id else selectedIds + item.id
                                                        if (selectedIds.isEmpty()) isSelectionMode = false
                                                    } else {
                                                        onHistoryItemClick(item)
                                                    }
                                                },
                                                onLongClick = {
                                                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                                    if (isSelectionMode) {
                                                        selectedIds = if (isSelected) selectedIds - item.id else selectedIds + item.id
                                                        if (selectedIds.isEmpty()) isSelectionMode = false
                                                    } else {
                                                        spotlightHistoryItem = item
                                                    }
                                                },
                                                onDeleteClick = {
                                                    singleItemToDelete = item
                                                },
                                                onShareClick = {
                                                    onShareItem(item)
                                                },
                                                onRetryClick = {
                                                    onRetryDownload(item)
                                                },
                                                onInfoClick = {
                                                    selectedItemForInfo = item
                                                },
                                                onRenameClick = {
                                                    itemPendingRename = item
                                                },
                                                onConvertClick = if (!item.isMissingPhysicalFile &&
                                                    item.status == "COMPLETED" &&
                                                    !item.mediaUri.isNullOrBlank() &&
                                                    item.mediaTypeCategory in setOf(MediaTypeCategory.VIDEO, MediaTypeCategory.IMAGE, MediaTypeCategory.AUDIO)
                                                ) {
                                                    {
                                                        itemForQuickConvert = QuickConvertTarget(
                                                            mediaUri = item.mediaUri,
                                                            fileName = item.fileName,
                                                            isVideo = item.isVideo,
                                                            platform = item.platform.displayName,
                                                            sourceUrl = item.sourceUrl,
                                                        )
                                                    }
                                                } else null,
                                                onSendToPcClick = if (!item.isMissingPhysicalFile &&
                                                    item.status == "COMPLETED" &&
                                                    !item.mediaUri.isNullOrBlank()
                                                ) {
                                                    { sendHistoryItemToPc(item) }
                                                } else null,
                                            )
                                        } else {
                                            DownloadHistoryListItem(
                                                item = item,
                                                isSelected = isSelected,
                                                isSelectionMode = isSelectionMode,
                                                thumbnailReloadKey = thumbnailReloadKey,
                                                onClick = {
                                                    if (isSelectionMode) {
                                                        selectedIds = if (isSelected) selectedIds - item.id else selectedIds + item.id
                                                        if (selectedIds.isEmpty()) isSelectionMode = false
                                                    } else {
                                                        onHistoryItemClick(item)
                                                    }
                                                },
                                                onLongClick = {
                                                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                                    if (isSelectionMode) {
                                                        selectedIds = if (isSelected) selectedIds - item.id else selectedIds + item.id
                                                        if (selectedIds.isEmpty()) isSelectionMode = false
                                                    } else {
                                                        spotlightHistoryItem = item
                                                    }
                                                },
                                                onDeleteClick = {
                                                    singleItemToDelete = item
                                                },
                                                onShareClick = {
                                                    onShareItem(item)
                                                },
                                                onRetryClick = {
                                                    onRetryDownload(item)
                                                },
                                                onInfoClick = {
                                                    selectedItemForInfo = item
                                                },
                                                onRenameClick = {
                                                    itemPendingRename = item
                                                },
                                                onConvertClick = if (!item.isMissingPhysicalFile &&
                                                    item.status == "COMPLETED" &&
                                                    !item.mediaUri.isNullOrBlank() &&
                                                    item.mediaTypeCategory in setOf(MediaTypeCategory.VIDEO, MediaTypeCategory.IMAGE, MediaTypeCategory.AUDIO)
                                                ) {
                                                    {
                                                        itemForQuickConvert = QuickConvertTarget(
                                                            mediaUri = item.mediaUri,
                                                            fileName = item.fileName,
                                                            isVideo = item.isVideo,
                                                            platform = item.platform.displayName,
                                                            sourceUrl = item.sourceUrl,
                                                        )
                                                    }
                                                } else null,
                                                onSendToPcClick = if (!item.isMissingPhysicalFile &&
                                                    item.status == "COMPLETED" &&
                                                    !item.mediaUri.isNullOrBlank()
                                                ) {
                                                    { sendHistoryItemToPc(item) }
                                                } else null,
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

    // Single Item Delete Confirmation Dialog (Pilih mode hapus)
    singleItemToDelete?.let { item ->
        AlertDialog(
            onDismissRequest = { singleItemToDelete = null },
            title = { Text(stringResource(R.string.delete_dialog_title)) },
            text = { Text(stringResource(R.string.delete_dialog_msg) + "\n\n${item.fileName}") },
            dismissButton = {
                TextButton(onClick = { singleItemToDelete = null }) {
                    Text(stringResource(R.string.cancel))
                }
            },
            confirmButton = {
                Row {
                    TextButton(
                        onClick = {
                            val toDelete = item
                            singleItemToDelete = null
                            onDeleteItem(toDelete, false)
                        },
                    ) {
                        Text(stringResource(R.string.delete_history_only))
                    }
                    TextButton(
                        onClick = {
                            val toDelete = item
                            singleItemToDelete = null
                            itemForDoubleConfirmDelete = toDelete
                        },
                    ) {
                        Text(
                            stringResource(R.string.delete_history_and_file),
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                }
            },
        )
    }

    // Single Item Double Confirmation Dialog (Konfirmasi permanen hapus file fisik)
    itemForDoubleConfirmDelete?.let { item ->
        AlertDialog(
            onDismissRequest = { itemForDoubleConfirmDelete = null },
            icon = {
                Icon(
                    imageVector = Icons.Default.Warning,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.error,
                )
            },
            title = {
                Text(
                    text = stringResource(R.string.confirm_delete_file_title),
                    fontWeight = FontWeight.SemiBold,
                )
            },
            text = {
                Text(
                    text = stringResource(R.string.confirm_delete_file_msg, item.fileName),
                    style = MaterialTheme.typography.bodyMedium,
                )
            },
            dismissButton = {
                TextButton(onClick = { itemForDoubleConfirmDelete = null }) {
                    Text(stringResource(R.string.cancel))
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val toDelete = item
                        itemForDoubleConfirmDelete = null
                        onDeleteItem(toDelete, true)
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError,
                    ),
                ) {
                    Text(stringResource(R.string.action_delete_permanent))
                }
            },
        )
    }

    // Bulk Delete Confirmation Dialog (Pilih mode hapus massal)
    if (showBulkDeleteDialog && selectedIds.isNotEmpty()) {
        val itemsToDelete = filteredHistory.filter { selectedIds.contains(it.id) }
        AlertDialog(
            onDismissRequest = { showBulkDeleteDialog = false },
            title = { Text(stringResource(R.string.bulk_delete_title, itemsToDelete.size)) },
            text = { Text(stringResource(R.string.bulk_delete_msg)) },
            dismissButton = {
                TextButton(onClick = { showBulkDeleteDialog = false }) {
                    Text(stringResource(R.string.cancel))
                }
            },
            confirmButton = {
                Column(horizontalAlignment = Alignment.End) {
                    TextButton(
                        onClick = {
                            showBulkDeleteDialog = false
                            isSelectionMode = false
                            selectedIds = emptySet()
                            onBulkDelete(itemsToDelete, false)
                        },
                    ) {
                        Text(stringResource(R.string.bulk_delete_history_only, itemsToDelete.size))
                    }
                    TextButton(
                        onClick = {
                            showBulkDeleteDialog = false
                            itemsForDoubleConfirmBulkDelete = itemsToDelete
                        },
                    ) {
                        Text(
                            stringResource(R.string.bulk_delete_files_and_history, itemsToDelete.size),
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                }
            },
        )
    }

    // Bulk Delete Double Confirmation Dialog (Konfirmasi permanen hapus massal file fisik)
    if (itemsForDoubleConfirmBulkDelete.isNotEmpty()) {
        val count = itemsForDoubleConfirmBulkDelete.size
        AlertDialog(
            onDismissRequest = { itemsForDoubleConfirmBulkDelete = emptyList() },
            icon = {
                Icon(
                    imageVector = Icons.Default.Warning,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.error,
                )
            },
            title = {
                Text(
                    text = stringResource(R.string.confirm_delete_bulk_title, count),
                    fontWeight = FontWeight.SemiBold,
                )
            },
            text = {
                Text(
                    text = stringResource(R.string.confirm_delete_bulk_msg, count),
                    style = MaterialTheme.typography.bodyMedium,
                )
            },
            dismissButton = {
                TextButton(onClick = { itemsForDoubleConfirmBulkDelete = emptyList() }) {
                    Text(stringResource(R.string.cancel))
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val toDelete = itemsForDoubleConfirmBulkDelete
                        itemsForDoubleConfirmBulkDelete = emptyList()
                        isSelectionMode = false
                        selectedIds = emptySet()
                        onBulkDelete(toDelete, true)
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError,
                    ),
                ) {
                    Text(stringResource(R.string.action_delete_permanent))
                }
            },
        )
    }

    // Modal BottomSheet "Urutkan" (FDM Style)
    if (showSortBottomSheet) {
        ModalBottomSheet(
            onDismissRequest = { showSortBottomSheet = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 32.dp),
            ) {
                Text(
                    text = stringResource(R.string.sort_by),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp),
                )
                HorizontalDivider()

                val sortOptions = listOf(
                    HistorySortMode.NEWEST to R.string.sort_newest,
                    HistorySortMode.OLDEST to R.string.sort_oldest,
                    HistorySortMode.NAME_ASC to R.string.sort_name_asc,
                    HistorySortMode.NAME_DESC to R.string.sort_name_desc,
                    HistorySortMode.SIZE_DESC to R.string.sort_size_desc,
                    HistorySortMode.SIZE_ASC to R.string.sort_size_asc,
                    HistorySortMode.STATUS_ACTIVE_FIRST to R.string.sort_status_active_first,
                    HistorySortMode.STATUS_COMPLETED_FIRST to R.string.sort_status_completed_first,
                )

                sortOptions.forEach { (mode, textResId) ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                onSortModeChange(mode)
                                showSortBottomSheet = false
                            }
                            .padding(horizontal = 20.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(
                            selected = sortMode == mode,
                            onClick = {
                                onSortModeChange(mode)
                                showSortBottomSheet = false
                            },
                        )
                        Spacer(modifier = Modifier.width(12.dp))
                        Text(
                            text = stringResource(textResId),
                            style = MaterialTheme.typography.bodyLarge,
                            color = if (sortMode == mode) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                            fontWeight = if (sortMode == mode) FontWeight.SemiBold else FontWeight.Normal,
                        )
                    }
                }
            }
        }
    }

    if (unifiedPreviewState != null) {
        UnifiedPreviewBottomSheet(
            state = unifiedPreviewState,
            onDismissRequest = onDismissUnifiedPreview,
            onDownloadNowClick = {
                onConfirmUnifiedDownload()
                urlText = ""
            },
            onScheduleClick = {
                isShowingScheduleDialog = true
            },
            onToggleSelect = onTogglePreviewSelect,
            onSelectFormat = onSelectPreviewFormat,
            onToggleSaveToVault = onToggleSaveToVault,
            onWatchNowClick = {
                val selectedStreamable = unifiedPreviewState.items.filter { it.isSelected && it.isStreamable }
                if (selectedStreamable.isEmpty()) {
                    Toast.makeText(context, context.getString(R.string.unified_preview_no_streamable), Toast.LENGTH_SHORT).show()
                } else {
                    val immediateItems = selectedStreamable.mapNotNull { it.toSniffedMediaItem() }
                    if (immediateItems.size == selectedStreamable.size) {
                        if (immediateItems.size == 1) {
                            onDismissUnifiedPreview()
                            MediaViewerActivity.startOnlineStream(context, immediateItems.first())
                        } else {
                            StreamPlaylistRepository.addItems(immediateItems)
                            val firstUrl = immediateItems.first().url
                            val startIdx = StreamPlaylistRepository.getPlaylist().indexOfFirst { it.url == firstUrl }.coerceAtLeast(0)
                            onDismissUnifiedPreview()
                            MediaViewerActivity.startPlaylist(context, initialIndex = startIdx)
                        }
                    } else {
                        coroutineScope.launch {
                            isStreamResolving = true
                            val resolvedList = mutableListOf<com.suzu.downloader.sniffer.SniffedMediaItem>()
                            var lastErr: String? = null
                            for (item in selectedStreamable) {
                                val immediate = item.toSniffedMediaItem()
                                if (immediate != null) {
                                    resolvedList.add(immediate)
                                } else {
                                    when (val res = StreamUrlResolver.resolveStreamItem(context, item.sourceUrl, customTitle = item.title)) {
                                        is StreamUrlResolver.ResolveResult.Success -> resolvedList.add(res.sniffedItem)
                                        is StreamUrlResolver.ResolveResult.Error -> lastErr = res.message
                                        is StreamUrlResolver.ResolveResult.LiveNotSupported -> lastErr = res.message
                                        is StreamUrlResolver.ResolveResult.ImageContent -> lastErr = res.message
                                        else -> Unit
                                    }
                                }
                            }
                            isStreamResolving = false
                            if (resolvedList.isEmpty()) {
                                Toast.makeText(context, lastErr ?: context.getString(R.string.unified_preview_no_streamable), Toast.LENGTH_LONG).show()
                            } else if (resolvedList.size == 1) {
                                onDismissUnifiedPreview()
                                MediaViewerActivity.startOnlineStream(context, resolvedList.first())
                            } else {
                                StreamPlaylistRepository.addItems(resolvedList)
                                val firstUrl = resolvedList.first().url
                                val startIdx = StreamPlaylistRepository.getPlaylist().indexOfFirst { it.url == firstUrl }.coerceAtLeast(0)
                                onDismissUnifiedPreview()
                                MediaViewerActivity.startPlaylist(context, initialIndex = startIdx)
                            }
                        }
                    }
                }
            },
            onAddToWatchQueueClick = {
                val selectedStreamable = unifiedPreviewState.items.filter { it.isSelected && it.isStreamable }
                if (selectedStreamable.isEmpty()) {
                    Toast.makeText(context, context.getString(R.string.unified_preview_no_streamable), Toast.LENGTH_SHORT).show()
                } else {
                    val immediateItems = selectedStreamable.mapNotNull { it.toSniffedMediaItem() }
                    if (immediateItems.size == selectedStreamable.size) {
                        val before = StreamPlaylistRepository.size()
                        StreamPlaylistRepository.addItems(immediateItems)
                        val addedCount = (StreamPlaylistRepository.size() - before).coerceAtLeast(0)
                        val msg = if (addedCount > 0) {
                            context.getString(R.string.unified_preview_queue_added, addedCount)
                        } else {
                            context.getString(R.string.unified_preview_queue_all_exists)
                        }
                        Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                        onDismissUnifiedPreview()
                    } else {
                        coroutineScope.launch {
                            isStreamResolving = true
                            val resolvedList = mutableListOf<com.suzu.downloader.sniffer.SniffedMediaItem>()
                            var lastErr: String? = null
                            for (item in selectedStreamable) {
                                val immediate = item.toSniffedMediaItem()
                                if (immediate != null) {
                                    resolvedList.add(immediate)
                                } else {
                                    when (val res = StreamUrlResolver.resolveStreamItem(context, item.sourceUrl, customTitle = item.title)) {
                                        is StreamUrlResolver.ResolveResult.Success -> resolvedList.add(res.sniffedItem)
                                        is StreamUrlResolver.ResolveResult.Error -> lastErr = res.message
                                        is StreamUrlResolver.ResolveResult.LiveNotSupported -> lastErr = res.message
                                        is StreamUrlResolver.ResolveResult.ImageContent -> lastErr = res.message
                                        else -> Unit
                                    }
                                }
                            }
                            isStreamResolving = false
                            if (resolvedList.isEmpty()) {
                                Toast.makeText(context, lastErr ?: context.getString(R.string.unified_preview_no_streamable), Toast.LENGTH_LONG).show()
                            } else {
                                val before = StreamPlaylistRepository.size()
                                StreamPlaylistRepository.addItems(resolvedList)
                                val addedCount = (StreamPlaylistRepository.size() - before).coerceAtLeast(0)
                                val msg = if (addedCount > 0) {
                                    context.getString(R.string.unified_preview_queue_added, addedCount)
                                } else {
                                    context.getString(R.string.unified_preview_queue_all_exists)
                                }
                                Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                                onDismissUnifiedPreview()
                            }
                        }
                    }
                }
            },
            onPreviewItemClick = { item ->
                val sniffed = item.toSniffedMediaItem()
                if (sniffed != null) {
                    MediaViewerActivity.startOnlineStream(context, sniffed)
                } else if (item.isStreamable) {
                    coroutineScope.launch {
                        isStreamResolving = true
                        when (val res = StreamUrlResolver.resolveStreamItem(context, item.sourceUrl, customTitle = item.title)) {
                            is StreamUrlResolver.ResolveResult.Success -> {
                                isStreamResolving = false
                                MediaViewerActivity.startOnlineStream(context, res.sniffedItem)
                            }
                            is StreamUrlResolver.ResolveResult.Error -> {
                                isStreamResolving = false
                                Toast.makeText(context, res.message, Toast.LENGTH_LONG).show()
                            }
                            is StreamUrlResolver.ResolveResult.LiveNotSupported -> {
                                isStreamResolving = false
                                Toast.makeText(context, res.message, Toast.LENGTH_LONG).show()
                            }
                            is StreamUrlResolver.ResolveResult.ImageContent -> {
                                isStreamResolving = false
                                Toast.makeText(context, res.message, Toast.LENGTH_LONG).show()
                            }
                            else -> isStreamResolving = false
                        }
                    }
                } else {
                    Toast.makeText(context, context.getString(R.string.unified_preview_no_streamable), Toast.LENGTH_SHORT).show()
                }
            },
        )
    }

    if (isShowingScheduleDialog && unifiedPreviewState != null) {
        ScheduleDownloadDialog(
            itemCount = unifiedPreviewState.selectedCount,
            onDismiss = { isShowingScheduleDialog = false },
            onConfirmSchedule = { timestamp, netReq ->
                onConfirmUnifiedSchedule(timestamp, netReq)
                isShowingScheduleDialog = false
                urlText = ""
            },
        )
    }

    if (previewMediaItem != null) {
        MediaPreviewBottomSheet(
            mediaItem = previewMediaItem,
            onDismissRequest = onDismissPreview,
            onFormatSelected = { onFormatSelected(previewMediaItem, it) },
            onDownloadAllCarousel = { onDownloadAllCarousel(previewMediaItem) },
            onStreamPreview = { opt ->
                val lowerUrl = opt.downloadUrl.lowercase()
                val sniffed = com.suzu.downloader.sniffer.SniffedMediaItem(
                    url = opt.downloadUrl,
                    title = previewMediaItem.title,
                    pageUrl = previewMediaItem.sourceUrl ?: opt.downloadUrl,
                    thumbnailUri = previewMediaItem.thumbnailUri,
                    quality = opt.qualityLabel,
                    sizeBytes = opt.fileSizeEstimate,
                    isHls = lowerUrl.contains(".m3u8"),
                    isDash = lowerUrl.contains(".mpd"),
                    isVideo = opt.isVideo,
                )
                MediaViewerActivity.startOnlineStream(context, sniffed)
            },
        )
    }

    selectedItemForInfo?.let { target ->
        val historyList = (uiState as? HomeUiState.Success)?.history.orEmpty()
        val liveItem = historyList.firstOrNull { it.id == target.id }
            ?: vaultItems.firstOrNull { it.id == target.id }
            ?: target
        FileInfoBottomSheet(
            item = liveItem,
            onDismiss = { selectedItemForInfo = null },
            onExportToGallery = { onExportFromVault(liveItem) },
            onMoveToVault = { onMoveToVault(liveItem) },
            onRename = if (!liveItem.isMissingPhysicalFile && liveItem.status == "COMPLETED") {
                { newName -> onRenameItem(liveItem, newName) }
            } else null,
        )
    }

    itemPendingRename?.let { item ->
        RenameFileDialog(
            currentFileName = item.fileName,
            onDismiss = { itemPendingRename = null },
            onConfirm = { newName ->
                itemPendingRename = null
                onRenameItem(item, newName)
            },
        )
    }

    itemForQuickConvert?.let { convertTarget ->
        QuickConvertBottomSheet(
            target = convertTarget,
            onDismiss = { itemForQuickConvert = null },
        )
    }

    if (isShowingVaultBottomSheet) {
        PrivateVaultBottomSheet(
            vaultItems = vaultItems,
            onDismissRequest = { isShowingVaultBottomSheet = false },
            onOpenItem = { item -> onHistoryItemClick(item) },
            onItemInfo = { item -> selectedItemForInfo = item },
            onExportToGallery = { item -> itemToExportFromVault = item },
            onDeleteItem = { item -> itemToDeleteFromVault = item },
        )
    }

    itemToExportFromVault?.let { item ->
        VaultExportConfirmDialog(
            item = item,
            onDismiss = { itemToExportFromVault = null },
            onConfirm = { toExport ->
                itemToExportFromVault = null
                onExportFromVault(toExport)
            },
        )
    }

    itemToDeleteFromVault?.let { item ->
        VaultDeleteConfirmDialog(
            item = item,
            onDismiss = { itemToDeleteFromVault = null },
            onConfirm = { toDelete ->
                itemToDeleteFromVault = null
                onDeleteVaultItem(toDelete)
            },
        )
    }

    if (batchUrlsToDownload != null) {
        BatchDownloadDialog(
            urls = batchUrlsToDownload!!,
            initialIsAudioOnly = isBatchAudioOnly,
            onDismiss = { batchUrlsToDownload = null },
            onConfirmDownloadNow = { urls, isAudio ->
                onDownloadBatch(urls, isAudio)
                batchUrlsToDownload = null
                urlText = ""
            },
            onScheduleClick = { urls, isAudio ->
                urlsToSchedule = urls
                isScheduleAudioOnly = isAudio
                batchUrlsToDownload = null
            },
        )
    }

    if (urlsToSchedule != null) {
        ScheduleDownloadDialog(
            itemCount = urlsToSchedule!!.size,
            onDismiss = { urlsToSchedule = null },
            onConfirmSchedule = { timestamp, netReq ->
                onScheduleDownload(urlsToSchedule!!, timestamp, netReq, isScheduleAudioOnly)
                urlsToSchedule = null
                urlText = ""
            },
        )
    }

    if (showLocalMediaOptionsDialog) {
        LocalMediaPickerDialog(
            onDismiss = { showLocalMediaOptionsDialog = false },
            onPickFile = {
                showLocalMediaOptionsDialog = false
                openLocalMediaLauncher.launch(
                    arrayOf("video/*", "image/*", "audio/*", "application/zip", "application/x-zip-compressed")
                )
            },
            onPickFolder = {
                showLocalMediaOptionsDialog = false
                openLocalFolderLauncher.launch(null)
            },
        )
    }

    spotlightHistoryItem?.let { item ->
        SpotlightHistoryItemDialog(
            item = item,
            onDismiss = { spotlightHistoryItem = null },
            onPlay = {
                onHistoryItemClick(item)
                spotlightHistoryItem = null
            },
            onShare = {
                onShareItem(item)
                spotlightHistoryItem = null
            },
            onInfo = {
                selectedItemForInfo = item
                spotlightHistoryItem = null
            },
            onRename = if (!item.isMissingPhysicalFile && item.status == "COMPLETED") {
                {
                    itemPendingRename = item
                    spotlightHistoryItem = null
                }
            } else null,
            onMultiSelect = {
                isSelectionMode = true
                selectedIds = setOf(item.id)
                spotlightHistoryItem = null
            },
            onDelete = {
                singleItemToDelete = item
                spotlightHistoryItem = null
            },
            onOpenExternal = {
                onOpenExternal(item)
                spotlightHistoryItem = null
            },
            onStartSmartRadio = if (item.mediaTypeCategory == MediaTypeCategory.AUDIO) {
                {
                    onOpenMusicHub(1, item.fileName)
                    spotlightHistoryItem = null
                }
            } else null,
        )
    }

    if (isShowingWatchQueueSheet) {
        WatchQueueBottomSheet(
            onDismissRequest = { isShowingWatchQueueSheet = false },
        )
    }

    if (showClearWatchQueueConfirmDialog) {
        val queueCount = StreamPlaylistRepository.size()
        AlertDialog(
            onDismissRequest = { showClearWatchQueueConfirmDialog = false },
            title = {
                Text(
                    text = stringResource(R.string.watch_queue_confirm_clear_title),
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                )
            },
            text = {
                Text(
                    text = stringResource(R.string.watch_queue_confirm_clear_message, queueCount),
                    style = MaterialTheme.typography.bodyMedium,
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        StreamPlaylistRepository.clearPlaylist()
                        showClearWatchQueueConfirmDialog = false
                        Toast.makeText(
                            context,
                            context.getString(R.string.watch_queue_clear),
                            Toast.LENGTH_SHORT,
                        ).show()
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError,
                    ),
                    shape = RoundedCornerShape(10.dp),
                ) {
                    Text(stringResource(R.string.watch_queue_confirm_clear_btn))
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { showClearWatchQueueConfirmDialog = false },
                ) {
                    Text(stringResource(R.string.cancel))
                }
            },
        )
    }
}

@Preview(showBackground = true)
@Composable
private fun HomeScreenEmptyPreview() {
    SuzuDownloaderTheme {
        HomeScreen(
            uiState = HomeUiState.Empty,
        )
    }
}

@Preview(showBackground = true)
@Composable
private fun HomeScreenSuccessPreview() {
    val sampleList = listOf(
        DownloadHistoryItem(
            id = 1L,
            fileName = "Suzu_IG_reel_102.mp4",
            platform = SupportedPlatform.INSTAGRAM,
            thumbnailUri = null,
            isVideo = true,
            timestamp = System.currentTimeMillis() - 120_000,
        ),
        DownloadHistoryItem(
            id = 2L,
            fileName = "Suzu_TikTok_dance_99.mp4",
            platform = SupportedPlatform.TIKTOK,
            thumbnailUri = null,
            isVideo = true,
            timestamp = System.currentTimeMillis() - 3_600_000,
        ),
        DownloadHistoryItem(
            id = 3L,
            fileName = "Suzu_X_post_42.jpg",
            platform = SupportedPlatform.X,
            thumbnailUri = null,
            isVideo = false,
            timestamp = System.currentTimeMillis() - 86_400_000,
        ),
    )

    SuzuDownloaderTheme {
        HomeScreen(
            uiState = HomeUiState.Success(sampleList),
        )
    }
}
