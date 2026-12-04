package com.suzu.downloader.ui.screens

import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitVerticalTouchSlopOrCancellation
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.PlaylistAdd
import androidx.compose.material.icons.automirrored.filled.PlaylistPlay
import androidx.compose.material.icons.filled.Audiotrack
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.BookmarkAdd
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.DragHandle
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Radio
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import kotlin.math.abs
import coil.compose.AsyncImage
import com.suzu.downloader.R
import com.suzu.downloader.data.local.entity.DownloadHistoryEntity
import com.suzu.downloader.data.model.AudioQueueItem
import com.suzu.downloader.data.model.DownloadHistoryItem
import com.suzu.downloader.data.model.MusicSearchResult
import com.suzu.downloader.data.repository.MusicRadioRepository
import com.suzu.downloader.downloader.DownloadFormatUtils
import com.suzu.downloader.music.MusicSearchClient
import com.suzu.downloader.music.SmartRadioEngine
import com.suzu.downloader.service.AudioPlaybackState
import com.suzu.downloader.service.PlaybackService
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MusicHubScreen(
    localHistory: List<DownloadHistoryItem>,
    initialTab: Int = 0,
    initialRadioSeed: String? = null,
    onConsumeInitialSeed: () -> Unit = {},
    onDownloadSingleAudio: (url: String, customTitle: String?) -> Unit,
    onDownloadBatchAudio: (urls: List<String>) -> Unit,
    onNavigateBack: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val haptic = LocalHapticFeedback.current

    val audioQueue by PlaybackService.audioQueue.collectAsState()
    val currentQueueIndex by PlaybackService.currentQueueIndex.collectAsState()
    val playbackState by PlaybackService.playbackState.collectAsState()
    val savedPlaylists by MusicRadioRepository.savedPlaylists.collectAsState()
    val dislikedArtists by MusicRadioRepository.dislikedArtists.collectAsState()

    val searchClient = remember { MusicSearchClient() }
    val radioEngine = remember { SmartRadioEngine(searchClient = searchClient) }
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
    var hasSearchedOnce by remember { mutableStateOf(false) }
    var showSavePlaylistDialog by remember { mutableStateOf(false) }
    var newPlaylistName by remember { mutableStateOf("") }

    val searchListState = rememberLazyListState()
    val upNextListState = rememberLazyListState()
    val savedListState = rememberLazyListState()

    fun toQueueItem(result: MusicSearchResult): AudioQueueItem {
        val localHit = radioEngine.findLocalHistoryMatch(result.artist, result.title, localEntities)
        val effectiveLocal = result.localMediaUri ?: localHit?.mediaUri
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
                "YouTube Music"
            },
        )
    }

    fun launchRadioFromSeeds(seeds: List<String>, appendExistingItems: List<AudioQueueItem> = emptyList()) {
        if (seeds.isEmpty() && appendExistingItems.isEmpty()) return
        scope.launch {
            busyMessage = context.getString(R.string.music_generating_radio)
            try {
                val excludeKeys = appendExistingItems.map {
                    SmartRadioEngine.normalizeForDedupe(it.artist, it.title)
                }.toSet()
                val generated = radioEngine.generateRadio(
                    rawSeeds = seeds,
                    localHistory = localEntities,
                    excludeTrackKeys = excludeKeys,
                    dislikedArtists = dislikedArtists,
                    limit = 15,
                    resolveYouTubeLinks = true,
                )
                val finalQueue = (appendExistingItems + generated).distinctBy {
                    it.sourceUrl.ifBlank { it.displayTitle }
                }
                if (finalQueue.isNotEmpty()) {
                    seeds.firstOrNull()?.let { MusicRadioRepository.recordLikedSeed(it) }
                    PlaybackService.setInfiniteRadioEnabled(true)
                    PlaybackService.playQueue(context, finalQueue, 0)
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

    fun runSearch() {
        val q = searchQuery.trim()
        if (q.isBlank()) return
        scope.launch {
            isSearching = true
            hasSearchedOnce = true
            try {
                val remote = searchClient.searchSongs(q, limit = 15).map { item ->
                    val localHit = radioEngine.findLocalHistoryMatch(item.artist, item.title, localEntities)
                    if (localHit != null) item.copy(localMediaUri = localHit.mediaUri) else item
                }
                searchResults = remote
            } finally {
                isSearching = false
            }
        }
    }

    Scaffold(
        topBar = {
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
            )
        },
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .navigationBarsPadding()
                .padding(horizontal = 16.dp),
        ) {
            if (playbackState.isActive) {
                NowPlayingCard(
                    state = playbackState,
                    onTogglePlayPause = { PlaybackService.togglePlayPause() },
                    onSkipPrevious = { PlaybackService.skipToPrevious(context) },
                    onSkipNext = { PlaybackService.skipToNext(context) },
                    onStop = { PlaybackService.stopPlayback(context) },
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
                            Text("Bulk", style = MaterialTheme.typography.labelMedium)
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
                                                    val items = radioEngine.resolveBulkQueries(bulkText, localEntities)
                                                    if (items.isNotEmpty()) {
                                                        PlaybackService.playQueue(context, items, 0)
                                                        selectedTab = 1
                                                    } else {
                                                        Toast.makeText(context, context.getString(R.string.music_no_results), Toast.LENGTH_SHORT).show()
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
                                                    val resolved = radioEngine.resolveBulkQueries(bulkText, localEntities)
                                                    val seeds = resolved.take(5).map { it.displayTitle }.ifEmpty {
                                                        SmartRadioEngine.parseBulkInput(bulkText).take(5)
                                                    }
                                                    launchRadioFromSeeds(seeds, appendExistingItems = resolved)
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
                                                    val items = radioEngine.resolveBulkQueries(bulkText, localEntities)
                                                    val urls = items.map { it.sourceUrl }
                                                        .filter { it.startsWith("http", ignoreCase = true) }
                                                    if (urls.isNotEmpty()) {
                                                        onDownloadBatchAudio(urls)
                                                        onNavigateBack()
                                                    } else {
                                                        Toast.makeText(context, context.getString(R.string.music_no_results), Toast.LENGTH_SHORT).show()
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

                    if (isSearching) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .weight(1f),
                            contentAlignment = Alignment.Center,
                        ) {
                            CircularProgressIndicator()
                        }
                    } else if (searchResults.isEmpty() && hasSearchedOnce) {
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
                        LazyColumn(
                            state = searchListState,
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                            contentPadding = PaddingValues(bottom = 20.dp),
                        ) {
                            items(searchResults, key = { it.videoId }) { result ->
                                SearchResultRow(
                                    result = result,
                                    onPlayNow = {
                                        PlaybackService.playNow(context, toQueueItem(result))
                                        selectedTab = 1
                                    },
                                    onPlayNext = {
                                        PlaybackService.playNext(context, toQueueItem(result))
                                        Toast.makeText(context, context.getString(R.string.music_play_next), Toast.LENGTH_SHORT).show()
                                    },
                                    onAddQueue = {
                                        PlaybackService.enqueue(context, toQueueItem(result))
                                        Toast.makeText(context, context.getString(R.string.music_add_queue), Toast.LENGTH_SHORT).show()
                                    },
                                    onStartRadio = {
                                        val item = toQueueItem(result)
                                        launchRadioFromSeeds(listOf(result.displayTitle), appendExistingItems = listOf(item))
                                    },
                                    onDownload = {
                                        onDownloadSingleAudio(result.watchUrl, result.displayTitle)
                                    },
                                )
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
                                    val urls = audioQueue.filter { !it.isLocalAvailable && it.sourceUrl.startsWith("http") }
                                        .map { it.sourceUrl }
                                    if (urls.isNotEmpty()) {
                                        onDownloadBatchAudio(urls)
                                        onNavigateBack()
                                    }
                                },
                                modifier = Modifier.weight(1f),
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                            ) {
                                Icon(Icons.Default.Download, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text(stringResource(R.string.music_bulk_download), maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            IconButton(onClick = { PlaybackService.stopPlayback(context) }) {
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
                                val dragScale by animateFloatAsState(
                                    targetValue = if (isDragging) 1.025f else 1f,
                                    animationSpec = spring(
                                        dampingRatio = Spring.DampingRatioLowBouncy,
                                        stiffness = Spring.StiffnessMedium,
                                    ),
                                    label = "up_next_drag_scale",
                                )
                                val dragElevation by animateDpAsState(
                                    targetValue = if (isDragging) 8.dp else 0.dp,
                                    animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
                                    label = "up_next_drag_elevation",
                                )

                                fun handleVerticalDragStep(dragAmount: Float) {
                                    draggingOffsetY += dragAmount
                                    val visibleItems = upNextListState.layoutInfo.visibleItemsInfo
                                    val currentInfo = visibleItems.firstOrNull { it.key == item.id } ?: return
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

                                    if (targetInfo != null) {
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
                                        }
                                    }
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
                                    modifier = itemContainerModifier.then(longPressDragModifier),
                                ) {
                                    UpNextQueueRow(
                                        index = idx,
                                        item = item,
                                        isCurrent = isCurrent,
                                        isPlaying = isCurrent && playbackState.isPlaying,
                                        shadowElevation = dragElevation,
                                        showDragHandle = canReorder,
                                        dragHandleModifier = dragHandleModifier,
                                        onPlay = {
                                            PlaybackService.jumpToIndex(context, idx, toggleIfCurrent = true)
                                        },
                                        onBlockArtist = {
                                            PlaybackService.blockArtistAndSkip(context, item.artist)
                                            Toast.makeText(
                                                context,
                                                context.getString(R.string.music_artist_blocked, item.artist),
                                                Toast.LENGTH_SHORT,
                                            ).show()
                                        },
                                        onRemove = { PlaybackService.removeQueueItem(context, idx) },
                                    )
                                }
                            }
                        }
                    }
                }

                2 -> {
                    LazyColumn(
                        state = savedListState,
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        contentPadding = PaddingValues(bottom = 24.dp),
                    ) {
                        item {
                            Text(
                                text = stringResource(R.string.music_saved_playlists),
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                            )
                        }
                        if (savedPlaylists.isEmpty()) {
                            item {
                                Text(
                                    text = stringResource(R.string.music_empty_saved),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        } else {
                            items(savedPlaylists, key = { it.id }) { pl ->
                                Surface(
                                    shape = RoundedCornerShape(12.dp),
                                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 12.dp, vertical = 10.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(pl.name, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                            Text(
                                                "${pl.items.size} lagu",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            )
                                        }
                                        IconButton(onClick = {
                                            PlaybackService.playQueue(context, pl.items, 0)
                                            selectedTab = 1
                                        }) {
                                            Icon(Icons.Default.PlayArrow, contentDescription = stringResource(R.string.music_play_now))
                                        }
                                        IconButton(onClick = {
                                            PlaybackService.enqueueAll(context, pl.items)
                                            selectedTab = 1
                                        }) {
                                            Icon(Icons.AutoMirrored.Filled.PlaylistPlay, contentDescription = stringResource(R.string.music_add_queue))
                                        }
                                        IconButton(onClick = { MusicRadioRepository.deletePlaylist(pl.id) }) {
                                            Icon(Icons.Default.Delete, contentDescription = stringResource(R.string.delete_history_item))
                                        }
                                    }
                                }
                            }
                        }

                        item {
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
                            item {
                                Text(
                                    text = stringResource(R.string.music_empty_blocked),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        } else {
                            items(dislikedArtists.toList(), key = { it }) { artist ->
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
                    }
                }
            }
        }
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
}

@Composable
private fun NowPlayingCard(
    state: AudioPlaybackState,
    onTogglePlayPause: () -> Unit,
    onSkipPrevious: () -> Unit,
    onSkipNext: () -> Unit,
    onStop: () -> Unit,
) {
    var positionMs by remember { mutableLongStateOf(0L) }
    var durationMs by remember { mutableLongStateOf(0L) }
    var isSeeking by remember { mutableStateOf(false) }
    var seekPreviewMs by remember { mutableFloatStateOf(0f) }

    LaunchedEffect(state.isActive, state.isPlaying, state.currentIndex, state.mediaUri) {
        while (state.isActive) {
            val player = PlaybackService.activePlayer
            if (player != null) {
                val dur = player.duration.takeIf { it > 0L } ?: 0L
                durationMs = dur
                if (!isSeeking) {
                    positionMs = player.currentPosition.coerceAtLeast(0L)
                }
            }
            delay(400L)
        }
    }

    Surface(
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.2f)),
        tonalElevation = 2.dp,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier = Modifier
                        .size(72.dp)
                        .aspectRatio(1f)
                        .clip(RoundedCornerShape(12.dp))
                        .background(MaterialTheme.colorScheme.primaryContainer),
                    contentAlignment = Alignment.Center,
                ) {
                    if (!state.thumbnailUrl.isNullOrBlank()) {
                        AsyncImage(
                            model = state.thumbnailUrl,
                            contentDescription = state.title,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.matchParentSize(),
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Default.Audiotrack,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.size(32.dp),
                        )
                    }
                    if (state.isResolvingTrack) {
                        Box(
                            modifier = Modifier
                                .matchParentSize()
                                .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.65f)),
                            contentAlignment = Alignment.Center,
                        ) {
                            CircularProgressIndicator(modifier = Modifier.size(24.dp), strokeWidth = 2.5.dp)
                        }
                    }
                }

                Spacer(modifier = Modifier.width(12.dp))

                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = state.title.ifBlank { "Audio" },
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    val subtitle = buildList {
                        if (state.artist.isNotBlank()) add(state.artist)
                        if (state.isQueueMode && state.queueSize > 0) {
                            add("${state.currentIndex + 1}/${state.queueSize}")
                        }
                    }.joinToString(" • ").ifBlank {
                        stringResource(
                            if (state.isResolvingTrack) R.string.mini_player_resolving
                            else if (state.isPlaying) R.string.mini_player_playing
                            else R.string.mini_player_paused
                        )
                    }
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = if (state.isResolvingTrack || state.isPlaying) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                IconButton(onClick = onStop) {
                    Icon(
                        imageVector = Icons.Default.Close,
                        contentDescription = stringResource(R.string.mini_player_stop),
                    )
                }
            }

            if (durationMs > 0L) {
                val displayPos = if (isSeeking) seekPreviewMs.toLong() else positionMs.coerceIn(0L, durationMs)
                Spacer(modifier = Modifier.height(6.dp))
                Slider(
                    value = if (isSeeking) seekPreviewMs else positionMs.coerceIn(0L, durationMs).toFloat(),
                    onValueChange = {
                        isSeeking = true
                        seekPreviewMs = it
                    },
                    onValueChangeFinished = {
                        PlaybackService.activePlayer?.seekTo(seekPreviewMs.toLong())
                        positionMs = seekPreviewMs.toLong()
                        isSeeking = false
                    },
                    valueRange = 0f..durationMs.toFloat().coerceAtLeast(1f),
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = DownloadFormatUtils.formatDuration(displayPos),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        text = DownloadFormatUtils.formatDuration(durationMs),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            } else {
                Spacer(modifier = Modifier.height(10.dp))
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (state.isQueueMode) {
                    IconButton(
                        onClick = onSkipPrevious,
                        enabled = state.hasPrevious,
                    ) {
                        Icon(
                            imageVector = Icons.Default.SkipPrevious,
                            contentDescription = stringResource(R.string.mini_player_prev),
                        )
                    }
                    Spacer(modifier = Modifier.width(12.dp))
                }

                FilledIconButton(
                    onClick = onTogglePlayPause,
                    enabled = !state.isResolvingTrack,
                    modifier = Modifier.size(46.dp),
                ) {
                    Icon(
                        imageVector = if (state.isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                        contentDescription = stringResource(
                            if (state.isPlaying) R.string.action_pause else R.string.watch_queue_play
                        ),
                    )
                }

                if (state.isQueueMode) {
                    Spacer(modifier = Modifier.width(12.dp))
                    IconButton(
                        onClick = onSkipNext,
                        enabled = state.hasNext,
                    ) {
                        Icon(
                            imageVector = Icons.Default.SkipNext,
                            contentDescription = stringResource(R.string.mini_player_next),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SearchResultRow(
    result: MusicSearchResult,
    onPlayNow: () -> Unit,
    onPlayNext: () -> Unit,
    onAddQueue: () -> Unit,
    onStartRadio: () -> Unit,
    onDownload: () -> Unit,
) {
    var showMenu by remember { mutableStateOf(false) }

    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onPlayNow),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(46.dp)
                    .aspectRatio(1f)
                    .clip(RoundedCornerShape(8.dp))
                    .background(MaterialTheme.colorScheme.primaryContainer),
                contentAlignment = Alignment.Center,
            ) {
                if (!result.thumbnailUrl.isNullOrBlank()) {
                    AsyncImage(
                        model = result.thumbnailUrl,
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.matchParentSize(),
                    )
                } else {
                    Icon(Icons.Default.Audiotrack, contentDescription = null)
                }
            }
            Spacer(modifier = Modifier.width(10.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = result.title,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                val durStr = result.durationSec?.let { DownloadFormatUtils.formatDuration(it * 1000L) }.orEmpty()
                val sub = listOfNotNull(
                    result.artist.takeIf { it.isNotBlank() },
                    result.album.takeIf { it.isNotBlank() },
                    durStr.takeIf { it.isNotBlank() },
                ).joinToString(" • ")
                Text(
                    text = sub,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (!result.localMediaUri.isNullOrBlank()) {
                    Text(
                        text = stringResource(R.string.music_local_badge),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                        fontWeight = FontWeight.Bold,
                    )
                }
            }
            IconButton(onClick = onStartRadio) {
                Icon(
                    imageVector = Icons.Default.Radio,
                    contentDescription = stringResource(R.string.music_start_radio),
                    tint = MaterialTheme.colorScheme.primary,
                )
            }
            Box {
                IconButton(onClick = { showMenu = true }) {
                    Icon(Icons.Default.MoreVert, contentDescription = null)
                }
                DropdownMenu(expanded = showMenu, onDismissRequest = { showMenu = false }) {
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.music_play_now)) },
                        leadingIcon = { Icon(Icons.Default.PlayArrow, contentDescription = null) },
                        onClick = { showMenu = false; onPlayNow() },
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.music_play_next)) },
                        leadingIcon = { Icon(Icons.AutoMirrored.Filled.PlaylistPlay, contentDescription = null) },
                        onClick = { showMenu = false; onPlayNext() },
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.music_add_queue)) },
                        leadingIcon = { Icon(Icons.AutoMirrored.Filled.PlaylistAdd, contentDescription = null) },
                        onClick = { showMenu = false; onAddQueue() },
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.music_start_radio)) },
                        leadingIcon = { Icon(Icons.Default.Radio, contentDescription = null) },
                        onClick = { showMenu = false; onStartRadio() },
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.download)) },
                        leadingIcon = { Icon(Icons.Default.Download, contentDescription = null) },
                        onClick = { showMenu = false; onDownload() },
                    )
                }
            }
        }
    }
}

@Composable
private fun UpNextQueueRow(
    index: Int,
    item: AudioQueueItem,
    isCurrent: Boolean,
    isPlaying: Boolean,
    shadowElevation: Dp,
    showDragHandle: Boolean,
    dragHandleModifier: Modifier,
    onPlay: () -> Unit,
    onBlockArtist: () -> Unit,
    onRemove: () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        shadowElevation = shadowElevation,
        color = if (isCurrent) {
            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
        } else {
            MaterialTheme.colorScheme.surfaceContainerLow
        },
        border = if (isCurrent) BorderStroke(1.dp, MaterialTheme.colorScheme.primary) else null,
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onPlay),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .aspectRatio(1f)
                    .clip(RoundedCornerShape(8.dp))
                    .background(
                        if (isCurrent) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerHigh,
                    ),
                contentAlignment = Alignment.Center,
            ) {
                if (!item.thumbnailUrl.isNullOrBlank()) {
                    AsyncImage(
                        model = item.thumbnailUrl,
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.matchParentSize(),
                    )
                    if (isCurrent) {
                        Box(
                            modifier = Modifier
                                .matchParentSize()
                                .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.55f)),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onPrimary,
                                modifier = Modifier.size(20.dp),
                            )
                        }
                    }
                } else if (isCurrent) {
                    Icon(
                        imageVector = if (isPlaying) Icons.Default.Pause else Icons.Default.Audiotrack,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onPrimary,
                        modifier = Modifier.size(20.dp),
                    )
                } else {
                    Text(
                        text = "${index + 1}",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                    )
                }
            }
            Spacer(modifier = Modifier.width(10.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = item.displayTitle,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                val durStr = item.durationSec?.let { DownloadFormatUtils.formatDuration(it * 1000L) }.orEmpty()
                val meta = listOfNotNull(
                    item.reasonLabel.takeIf { it.isNotBlank() },
                    durStr.takeIf { it.isNotBlank() },
                ).joinToString(" • ")
                if (meta.isNotBlank()) {
                    Text(
                        text = meta,
                        style = MaterialTheme.typography.labelSmall,
                        color = if (item.isLocalAvailable) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            if (item.artist.isNotBlank()) {
                IconButton(onClick = onBlockArtist, modifier = Modifier.size(30.dp)) {
                    Icon(
                        Icons.Default.Block,
                        contentDescription = stringResource(R.string.music_block_artist),
                        tint = MaterialTheme.colorScheme.error.copy(alpha = 0.8f),
                        modifier = Modifier.size(17.dp),
                    )
                }
            }
            IconButton(onClick = onRemove, modifier = Modifier.size(30.dp)) {
                Icon(Icons.Default.Close, contentDescription = stringResource(R.string.delete_history_item), modifier = Modifier.size(17.dp))
            }
            if (showDragHandle) {
                Box(
                    modifier = dragHandleModifier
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
