package com.suzu.downloader.ui.components

import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.PlaylistAdd
import androidx.compose.material.icons.automirrored.filled.PlaylistPlay
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material.icons.filled.Audiotrack
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.BookmarkAdd
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Radio
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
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
import com.suzu.downloader.service.PlaybackService
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SmartMusicHubSheet(
    localHistory: List<DownloadHistoryItem>,
    initialTab: Int = 0,
    initialRadioSeed: String? = null,
    onDownloadSingleAudio: (url: String, customTitle: String?) -> Unit,
    onDownloadBatchAudio: (urls: List<String>) -> Unit,
    onDismissRequest: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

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

    ModalBottomSheet(
        onDismissRequest = onDismissRequest,
        sheetState = sheetState,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.9f)
                .padding(horizontal = 16.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.QueueMusic,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = stringResource(R.string.music_hub_title),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                    )
                }
                IconButton(onClick = onDismissRequest) {
                    Icon(Icons.Default.Close, contentDescription = stringResource(R.string.close))
                }
            }

            if (busyMessage != null) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 6.dp),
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
                    // Tab 0: Search 1-baris + Bulk Paste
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
                                                        onDismissRequest()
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
                    // Tab 1: Up Next Queue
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
                            Switch(
                                checked = playbackState.infiniteRadioEnabled,
                                onCheckedChange = { PlaybackService.setInfiniteRadioEnabled(it) },
                            )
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
                                        onDismissRequest()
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
                        LazyColumn(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                            contentPadding = PaddingValues(bottom = 20.dp),
                        ) {
                            itemsIndexed(audioQueue, key = { _, item -> item.id }) { idx, item ->
                                val isCurrent = idx == currentQueueIndex
                                UpNextQueueRow(
                                    index = idx,
                                    item = item,
                                    isCurrent = isCurrent,
                                    canMoveUp = idx > 0,
                                    canMoveDown = idx < audioQueue.lastIndex,
                                    onPlay = { PlaybackService.jumpToIndex(context, idx) },
                                    onMoveUp = { PlaybackService.moveQueueItem(idx, idx - 1) },
                                    onMoveDown = { PlaybackService.moveQueueItem(idx, idx + 1) },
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

                2 -> {
                    // Tab 2: Saved Playlists & Blocked Artists
                    LazyColumn(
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
    canMoveUp: Boolean,
    canMoveDown: Boolean,
    onPlay: () -> Unit,
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit,
    onBlockArtist: () -> Unit,
    onRemove: () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(12.dp),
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
                    .size(28.dp)
                    .background(
                        if (isCurrent) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerHigh,
                        CircleShape,
                    ),
                contentAlignment = Alignment.Center,
            ) {
                if (isCurrent) {
                    Icon(
                        Icons.Default.Audiotrack,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onPrimary,
                        modifier = Modifier.size(16.dp),
                    )
                } else {
                    Text(
                        text = "${index + 1}",
                        style = MaterialTheme.typography.labelSmall,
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
            if (canMoveUp) {
                IconButton(onClick = onMoveUp, modifier = Modifier.size(30.dp)) {
                    Icon(Icons.Default.KeyboardArrowUp, contentDescription = null, modifier = Modifier.size(18.dp))
                }
            }
            if (canMoveDown) {
                IconButton(onClick = onMoveDown, modifier = Modifier.size(30.dp)) {
                    Icon(Icons.Default.KeyboardArrowDown, contentDescription = null, modifier = Modifier.size(18.dp))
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
        }
    }
}
