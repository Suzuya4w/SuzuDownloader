package com.suzu.downloader.ui.screens

import android.content.ClipboardManager
import android.content.Context
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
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
import androidx.compose.material.icons.automirrored.filled.PlaylistAdd
import androidx.compose.material.icons.automirrored.filled.PlaylistPlay
import androidx.compose.material.icons.filled.Audiotrack
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.BookmarkAdd
import androidx.compose.material.icons.filled.CenterFocusStrong
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.DragHandle
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Lyrics
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.OndemandVideo
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Radio
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Repeat
import androidx.compose.material.icons.filled.RepeatOne
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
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
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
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
import com.suzu.downloader.data.model.DownloadHistoryItem
import com.suzu.downloader.data.model.MusicSearchResult
import com.suzu.downloader.data.model.SavedMusicPlaylist
import com.suzu.downloader.data.model.stripLeadingArtistFromTitle
import com.suzu.downloader.data.preferences.MusicPlayerStyle
import com.suzu.downloader.data.preferences.UserPreferencesRepository
import com.suzu.downloader.data.repository.MusicRadioRepository
import com.suzu.downloader.downloader.DownloadFormatUtils
import com.suzu.downloader.music.MusicSearchClient
import com.suzu.downloader.music.MusicSearchMode
import com.suzu.downloader.music.SmartRadioEngine
import com.suzu.downloader.scraper.YouTubeScraper
import com.suzu.downloader.service.AudioPlaybackState
import com.suzu.downloader.service.AudioRepeatMode
import com.suzu.downloader.service.PlaybackService
import com.suzu.downloader.ui.components.AudioMixerBottomSheet
import com.suzu.downloader.ui.components.DynamicIslandPlayerContainer
import com.suzu.downloader.ui.components.SleekMusicSeekBar
import com.suzu.downloader.ui.components.TrackLyricsPanel
import com.suzu.downloader.ui.components.rememberSynchronizedDiscAngle
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.sin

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
    val dislikedArtists by MusicRadioRepository.dislikedArtists.collectAsState()

    val searchClient = remember { MusicSearchClient() }
    val youTubeScraper = remember { YouTubeScraper() }
    val radioEngine = remember { SmartRadioEngine(searchClient = searchClient, youTubeScraper = youTubeScraper) }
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
    var searchMode by remember { mutableStateOf(MusicSearchMode.YOUTUBE_MUSIC) }
    var loadedCollectionTitle by remember { mutableStateOf<String?>(null) }
    var hasSearchedOnce by remember { mutableStateOf(false) }
    var showSavePlaylistDialog by remember { mutableStateOf(false) }
    var newPlaylistName by remember { mutableStateOf("") }
    var showClearQueueConfirm by remember { mutableStateOf(false) }
    var showRepeatPickerDialog by remember { mutableStateOf(false) }
    var playlistPendingDelete by remember { mutableStateOf<SavedMusicPlaylist?>(null) }
    var pendingBatchDownload by remember { mutableStateOf<PendingBatchDownload?>(null) }
    var pendingBulkQueueReplace by remember { mutableStateOf<PendingBulkQueueReplace?>(null) }
    var playerStyle by remember {
        mutableStateOf(UserPreferencesRepository.getMusicPlayerStyleSync(context))
    }
    var animatedBorderEnabled by remember {
        mutableStateOf(UserPreferencesRepository.isMusicAnimatedBorderSync(context))
    }
    var spectrumEnabled by remember {
        mutableStateOf(UserPreferencesRepository.isMusicSpectrumEnabledSync(context))
    }
    val dynamicIslandEnabled by remember {
        UserPreferencesRepository.observeMusicDynamicIslandEnabled(context)
    }.collectAsState()
    var showStyleMenu by remember { mutableStateOf(false) }
    var showSpotlightFocus by remember { mutableStateOf(false) }
    var spotlightInitialLyrics by remember { mutableStateOf(false) }
    var showAudioMixerSheet by remember { mutableStateOf(false) }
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
        val fallbackLabel = sourceLabelOverride ?: when (searchMode) {
            MusicSearchMode.YOUTUBE_GENERAL -> "YouTube"
            MusicSearchMode.YOUTUBE_MUSIC -> "YouTube Music"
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

    fun runSearch(overrideMode: MusicSearchMode = searchMode, forceStudioBias: Boolean = false) {
        val q = searchQuery.trim()
        if (q.isBlank()) return
        scope.launch {
            isSearching = true
            hasSearchedOnce = true
            loadedCollectionTitle = null
            try {
                if (YouTubeScraper.isCollectionUrl(q)) {
                    val expanded = youTubeScraper.expandCollection(
                        url = q,
                        maxItems = YouTubeScraper.DEFAULT_COLLECTION_ITEM_LIMIT,
                    ).getOrNull()
                    if (expanded != null && expanded.entries.isNotEmpty()) {
                        loadedCollectionTitle = expanded.collectionTitle.ifBlank { "YouTube Playlist" }
                        searchResults = expanded.entries.mapIndexedNotNull { idx, entry ->
                            val videoId = YouTubeScraper.extractVideoId(entry.url) ?: "pl_$idx"
                            val artist = entry.uploader?.removeSuffix(" - Topic")?.trim().orEmpty()
                            val cleanTitle = stripLeadingArtistFromTitle(artist, entry.title)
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

                if ((q.startsWith("http://", ignoreCase = true) || q.startsWith("https://", ignoreCase = true)) &&
                    YouTubeScraper.extractVideoId(q) != null
                ) {
                    val meta = searchClient.fetchYouTubeVideoMetadata(q)
                    searchResults = if (meta != null) {
                        val localHit = radioEngine.findLocalHistoryMatchByUrl(meta.watchUrl, localEntities)
                            ?: if (meta.artist.isNotBlank()) {
                                radioEngine.findLocalHistoryMatch(meta.artist, meta.title, localEntities)
                            } else null
                        listOf(if (localHit != null) meta.copy(localMediaUri = localHit.mediaUri) else meta)
                    } else emptyList()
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
                val remote = searchClient.searchSongs(effectiveQuery, limit = 15, mode = overrideMode).map { item ->
                    val localHit = radioEngine.findLocalHistoryMatchByUrl(item.watchUrl, localEntities)
                        ?: radioEngine.findLocalHistoryMatch(item.artist, item.title, localEntities)
                    if (localHit != null) item.copy(localMediaUri = localHit.mediaUri) else item
                }
                searchResults = remote
            } finally {
                isSearching = false
            }
        }
    }

    Scaffold(
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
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
                actions = {
                    if (playbackState.isActive) {
                        IconButton(
                            onClick = {
                                spotlightInitialLyrics = true
                                showSpotlightFocus = true
                            }
                        ) {
                            Icon(
                                imageVector = Icons.Default.Lyrics,
                                contentDescription = stringResource(R.string.lyrics_tab_lyrics),
                            )
                        }
                        IconButton(
                            onClick = {
                                spotlightInitialLyrics = false
                                showSpotlightFocus = true
                            }
                        ) {
                            Icon(
                                imageVector = Icons.Default.CenterFocusStrong,
                                contentDescription = stringResource(R.string.music_spotlight_focus),
                            )
                        }
                    }
                    IconButton(onClick = { showAudioMixerSheet = true }) {
                        Icon(
                            imageVector = Icons.Default.Tune,
                            contentDescription = stringResource(R.string.audio_mixer_title),
                            tint = if (musicVolume < 0.99f || streamVolume < 0.99f) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                androidx.compose.material3.LocalContentColor.current
                            },
                        )
                    }
                    Box {
                        IconButton(onClick = { showStyleMenu = true }) {
                            Icon(
                                imageVector = Icons.Default.Palette,
                                contentDescription = stringResource(R.string.music_player_style),
                            )
                        }
                        DropdownMenu(
                            expanded = showStyleMenu,
                            onDismissRequest = { showStyleMenu = false },
                        ) {
                            val styleOptions = listOf(
                                MusicPlayerStyle.SPOTLIGHT to R.string.music_style_spotlight,
                                MusicPlayerStyle.DISC_CASE to R.string.music_style_disc,
                                MusicPlayerStyle.COMPACT to R.string.music_style_compact,
                            )
                            styleOptions.forEach { (style, labelRes) ->
                                DropdownMenuItem(
                                    text = { Text(stringResource(labelRes)) },
                                    trailingIcon = if (playerStyle == style) {
                                        { Icon(Icons.Default.Check, contentDescription = null) }
                                    } else null,
                                    onClick = {
                                        playerStyle = style
                                        UserPreferencesRepository.saveMusicPlayerStyleSync(context, style)
                                        showStyleMenu = false
                                    },
                                )
                            }
                            HorizontalDivider()
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.music_animated_border)) },
                                trailingIcon = if (animatedBorderEnabled) {
                                    { Icon(Icons.Default.Check, contentDescription = null) }
                                } else null,
                                onClick = {
                                    animatedBorderEnabled = !animatedBorderEnabled
                                    UserPreferencesRepository.saveMusicAnimatedBorderSync(context, animatedBorderEnabled)
                                },
                            )
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.music_spectrum_bars)) },
                                trailingIcon = if (spectrumEnabled) {
                                    { Icon(Icons.Default.Check, contentDescription = null) }
                                } else null,
                                onClick = {
                                    spectrumEnabled = !spectrumEnabled
                                    UserPreferencesRepository.saveMusicSpectrumEnabledSync(context, spectrumEnabled)
                                },
                            )
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.music_dynamic_island_toggle)) },
                                trailingIcon = if (dynamicIslandEnabled) {
                                    { Icon(Icons.Default.Check, contentDescription = null) }
                                } else null,
                                onClick = {
                                    val next = !dynamicIslandEnabled
                                    if (!next) isIslandCollapsed = false
                                    UserPreferencesRepository.saveMusicDynamicIslandEnabledSync(context, next)
                                },
                            )
                            HorizontalDivider()
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.audio_mixer_title)) },
                                leadingIcon = {
                                    Icon(imageVector = Icons.Default.Tune, contentDescription = null)
                                },
                                onClick = {
                                    showStyleMenu = false
                                    showAudioMixerSheet = true
                                },
                            )
                        }
                    }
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
            if (dynamicIslandEnabled || playbackState.isActive) {
                NowPlayingCard(
                    state = playbackState,
                    style = playerStyle,
                    showSpectrum = spectrumEnabled,
                    dynamicIslandEnabled = dynamicIslandEnabled,
                    idleQueueCount = audioQueue.size,
                    isCollapsed = isIslandCollapsed,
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
                            Text("Bulk", style = MaterialTheme.typography.labelMedium)
                        }
                    }

                    Spacer(modifier = Modifier.height(6.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        FilterChip(
                            selected = searchMode == MusicSearchMode.YOUTUBE_MUSIC,
                            onClick = {
                                if (searchMode != MusicSearchMode.YOUTUBE_MUSIC) {
                                    searchMode = MusicSearchMode.YOUTUBE_MUSIC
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
                        Spacer(modifier = Modifier.weight(1f))
                        if (hasSearchedOnce && searchQuery.isNotBlank() && !isSearching) {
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
                            items(searchResults, key = { it.videoId }) { result ->
                                SearchResultRow(
                                    result = result,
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
                                    UpNextQueueRow(
                                        index = idx,
                                        item = item,
                                        isCurrent = isCurrent,
                                        isPlaying = isCurrent && playbackState.isPlaying,
                                        isBeingDragged = isDragging,
                                        isRepeatMarked = playbackState.repeatMode == AudioRepeatMode.SELECTED &&
                                            item.id in playbackState.repeatTargetIds,
                                        animatedBorderEnabled = animatedBorderEnabled,
                                        shadowElevation = dragElevation,
                                        showDragHandle = canReorder,
                                        dragHandleModifier = dragHandleModifier,
                                        onPlay = {
                                            PlaybackService.jumpToIndex(context, idx, toggleIfCurrent = true)
                                        },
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
                                        IconButton(onClick = { playlistPendingDelete = pl }) {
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

    if (showAudioMixerSheet) {
        AudioMixerBottomSheet(onDismiss = { showAudioMixerSheet = false })
    }

    if (showSpotlightFocus && playbackState.isActive) {
        BackHandler { showSpotlightFocus = false }
        SpotlightFocusOverlay(
            state = playbackState,
            style = playerStyle,
            showSpectrum = spectrumEnabled,
            initialShowLyrics = spotlightInitialLyrics,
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
}

@Composable
private fun NowPlayingCard(
    state: AudioPlaybackState,
    style: MusicPlayerStyle,
    showSpectrum: Boolean,
    dynamicIslandEnabled: Boolean,
    idleQueueCount: Int,
    isCollapsed: Boolean,
    onCollapsedChange: (Boolean) -> Unit,
    onIdleClick: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onSkipPrevious: () -> Unit,
    onSkipNext: () -> Unit,
    onSelectRepeatMode: (AudioRepeatMode, Int?) -> Unit,
    onOpenRepeatPicker: () -> Unit,
    onShuffleQueue: () -> Unit,
    onOpenSpotlightFocus: () -> Unit,
) {
    val progress = rememberPlaybackProgressState(state)
    val progressFraction = if (progress.durationMs > 0L) {
        (progress.positionMs.toFloat() / progress.durationMs.toFloat()).coerceIn(0f, 1f)
    } else {
        0f
    }

    val renderStyleCard: @Composable (Boolean) -> Unit = { allowCollapse ->
        val collapseAction: (() -> Unit)? = if (allowCollapse) {
            { onCollapsedChange(true) }
        } else {
            null
        }
        when (style) {
            MusicPlayerStyle.SPOTLIGHT -> SpotlightNowPlayingCard(
                state = state,
                progress = progress,
                showSpectrum = showSpectrum,
                isModalFocus = false,
                onTogglePlayPause = onTogglePlayPause,
                onSkipPrevious = onSkipPrevious,
                onSkipNext = onSkipNext,
                onSelectRepeatMode = onSelectRepeatMode,
                onOpenRepeatPicker = onOpenRepeatPicker,
                onShuffleQueue = onShuffleQueue,
                onCardClick = onOpenSpotlightFocus,
                onCollapseToIsland = collapseAction,
            )

            MusicPlayerStyle.DISC_CASE -> DiscCaseNowPlayingCard(
                state = state,
                progress = progress,
                showSpectrum = showSpectrum,
                isModalFocus = false,
                onTogglePlayPause = onTogglePlayPause,
                onSkipPrevious = onSkipPrevious,
                onSkipNext = onSkipNext,
                onSelectRepeatMode = onSelectRepeatMode,
                onOpenRepeatPicker = onOpenRepeatPicker,
                onShuffleQueue = onShuffleQueue,
                onCardClick = onOpenSpotlightFocus,
                onCollapseToIsland = collapseAction,
            )

            MusicPlayerStyle.COMPACT -> CompactNowPlayingCard(
                state = state,
                progress = progress,
                showSpectrum = showSpectrum,
                isModalFocus = false,
                onTogglePlayPause = onTogglePlayPause,
                onSkipPrevious = onSkipPrevious,
                onSkipNext = onSkipNext,
                onSelectRepeatMode = onSelectRepeatMode,
                onOpenRepeatPicker = onOpenRepeatPicker,
                onShuffleQueue = onShuffleQueue,
                onCollapseToIsland = collapseAction,
            )
        }
    }

    if (!dynamicIslandEnabled) {
        if (state.isActive) {
            renderStyleCard(false)
        }
        return
    }

    DynamicIslandPlayerContainer(
        state = state,
        style = style,
        showSpectrum = showSpectrum,
        progressFraction = progressFraction,
        idleQueueCount = idleQueueCount,
        isCollapsedByUser = isCollapsed,
        onCollapsedChange = onCollapsedChange,
        onIdleClick = onIdleClick,
        onTogglePlayPause = onTogglePlayPause,
        onSkipNext = onSkipNext,
    ) {
        renderStyleCard(true)
    }
}

@Composable
private fun AudioSpectrumStrip(
    isPlaying: Boolean,
    lightOnDark: Boolean,
    barHeight: Dp = 32.dp,
    topSpacing: Dp = 6.dp,
    modifier: Modifier = Modifier,
) {
    val barCount = PlaybackService.SPECTRUM_BAND_COUNT
    val baseColor = MaterialTheme.colorScheme.primary
    val midColor = if (lightOnDark) Color(0xFFFFE0B5) else MaterialTheme.colorScheme.tertiary
    val peakAccent = if (lightOnDark) Color.White else MaterialTheme.colorScheme.tertiary
    val targetLevels = remember(barCount) { FloatArray(barCount) }
    val displayLevels = remember(barCount) { FloatArray(barCount) }
    val peakLevels = remember(barCount) { FloatArray(barCount) }
    val peakHoldTimers = remember(barCount) { FloatArray(barCount) }
    var drawTick by remember { mutableLongStateOf(0L) }

    LaunchedEffect(isPlaying, barCount) {
        if (!isPlaying) {
            targetLevels.fill(0f)
            peakHoldTimers.fill(0f)
            var lastNanos = 0L
            while (isActive) {
                var anyActive = false
                withFrameNanos { frameNanos ->
                    val dt = if (lastNanos == 0L) (1f / 60f) else ((frameNanos - lastNanos) / 1_000_000_000f).coerceIn(0.001f, 0.05f)
                    lastNanos = frameNanos
                    val decayFactor = 1f - exp(-22f * dt)
                    val peakDrop = 1.6f * dt
                    for (i in 0 until barCount) {
                        val next = displayLevels[i] * (1f - decayFactor)
                        displayLevels[i] = if (next < 0.004f) 0f else {
                            anyActive = true
                            next
                        }
                        val nextPeak = (peakLevels[i] - peakDrop).coerceAtLeast(displayLevels[i])
                        peakLevels[i] = if (nextPeak < 0.004f) 0f else {
                            anyActive = true
                            nextPeak
                        }
                    }
                    drawTick = frameNanos
                }
                if (!anyActive) break
            }
            return@LaunchedEffect
        }

        val collectorJob = launch {
            PlaybackService.spectrumBands.collect { latest ->
                for (i in 0 until barCount) {
                    targetLevels[i] = latest.getOrElse(i) { 0f }.coerceIn(0f, 1f)
                }
            }
        }
        try {
            var lastNanos = 0L
            while (isActive) {
                withFrameNanos { frameNanos ->
                    val dt = if (lastNanos == 0L) (1f / 60f) else ((frameNanos - lastNanos) / 1_000_000_000f).coerceIn(0.001f, 0.05f)
                    lastNanos = frameNanos
                    val attackFactor = 1f - exp(-110f * dt)
                    val decayFactor = 1f - exp(-16f * dt)
                    val peakDrop = 1.35f * dt
                    for (i in 0 until barCount) {
                        val target = targetLevels[i]
                        val cur = displayLevels[i]
                        val factor = if (target > cur) attackFactor else decayFactor
                        val next = cur + (target - cur) * factor
                        displayLevels[i] = if (next < 0.004f && target == 0f) 0f else next
                        if (displayLevels[i] >= peakLevels[i]) {
                            peakLevels[i] = displayLevels[i]
                            peakHoldTimers[i] = 0.09f
                        } else {
                            val hold = peakHoldTimers[i] - dt
                            if (hold > 0f) {
                                peakHoldTimers[i] = hold
                            } else {
                                peakHoldTimers[i] = 0f
                                peakLevels[i] = (peakLevels[i] - peakDrop).coerceAtLeast(displayLevels[i])
                            }
                        }
                    }
                    drawTick = frameNanos
                }
            }
        } finally {
            collectorJob.cancel()
        }
    }

    if (topSpacing > 0.dp) {
        Spacer(modifier = Modifier.height(topSpacing))
    }
    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .height(barHeight),
    ) {
        // Baca drawTick hanya di dalam fase Draw agar animasi 60/120fps tidak memicu recomposition.
        @Suppress("UNUSED_VARIABLE")
        val tick = drawTick
        val gap = 2.dp.toPx()
        val barWidth = ((size.width - gap * (barCount - 1)) / barCount).coerceAtLeast(2f)
        val minBarHeight = 2.dp.toPx()
        val capHeight = 2.dp.toPx()
        val corner = (barWidth / 2f).coerceAtMost(2.5.dp.toPx())
        val usableHeight = (size.height - capHeight - 1.5.dp.toPx()).coerceAtLeast(minBarHeight)

        for (i in 0 until barCount) {
            val raw = displayLevels[i].coerceIn(0f, 1f)
            val active = raw > 0.004f
            val h = minBarHeight + (usableHeight - minBarHeight) * raw
            val x = i * (barWidth + gap)
            val y = size.height - h
            val t = i.toFloat() / (barCount - 1).coerceAtLeast(1)

            val lowTint = Color(
                red = baseColor.red * (1f - t * 0.45f) + midColor.red * (t * 0.45f),
                green = baseColor.green * (1f - t * 0.45f) + midColor.green * (t * 0.45f),
                blue = baseColor.blue * (1f - t * 0.45f) + midColor.blue * (t * 0.45f),
                alpha = if (isPlaying || active) (0.48f + 0.42f * raw) else 0.18f,
            )
            val topTint = Color(
                red = peakAccent.red * 0.65f + baseColor.red * 0.35f,
                green = peakAccent.green * 0.65f + baseColor.green * 0.35f,
                blue = peakAccent.blue * 0.65f + baseColor.blue * 0.35f,
                alpha = if (isPlaying || active) (0.65f + 0.35f * raw) else 0.22f,
            )

            // Soft glow di belakang bar aktif yang tinggi
            if (raw > 0.16f) {
                val glowAlpha = ((raw - 0.16f) * 0.30f).coerceAtMost(0.26f)
                drawRoundRect(
                    color = baseColor.copy(alpha = glowAlpha),
                    topLeft = Offset(x - 0.8.dp.toPx(), (y - 1.dp.toPx()).coerceAtLeast(0f)),
                    size = Size(barWidth + 1.6.dp.toPx(), h + 1.dp.toPx()),
                    cornerRadius = CornerRadius(corner + 1f, corner + 1f),
                )
            }

            drawRoundRect(
                brush = Brush.verticalGradient(
                    colors = listOf(topTint, lowTint),
                    startY = y,
                    endY = size.height,
                ),
                topLeft = Offset(x, y),
                size = Size(barWidth, h),
                cornerRadius = CornerRadius(corner, corner),
            )

            // Peak-hold cap di atas puncak bar
            val peak = peakLevels[i].coerceIn(0f, 1f)
            if (peak > 0.04f) {
                val peakBarTop = size.height - (minBarHeight + (usableHeight - minBarHeight) * peak)
                val capY = (peakBarTop - capHeight - 1.dp.toPx()).coerceAtLeast(0f)
                drawRoundRect(
                    color = peakAccent.copy(alpha = (0.45f + 0.55f * peak).coerceIn(0f, 1f)),
                    topLeft = Offset(x, capY),
                    size = Size(barWidth, capHeight),
                    cornerRadius = CornerRadius(corner, corner),
                )
            }
        }
    }
}

private class PlaybackProgressHolder {
    var positionMs by mutableLongStateOf(0L)
    var durationMs by mutableLongStateOf(0L)
    var isSeeking by mutableStateOf(false)
    var seekPreviewMs by mutableLongStateOf(0L)
}

@Composable
private fun rememberPlaybackProgressState(state: AudioPlaybackState): PlaybackProgressHolder {
    val holder = remember { PlaybackProgressHolder() }
    LaunchedEffect(state.isActive, state.isPlaying, state.currentIndex, state.mediaUri, state.isResolvingTrack) {
        holder.durationMs = state.durationHintMs
        if (!holder.isSeeking && state.isResolvingTrack) {
            holder.positionMs = 0L
        }
        while (state.isActive) {
            val player = PlaybackService.activePlayer
            if (player != null) {
                val dur = player.duration.takeIf { it > 0L } ?: state.durationHintMs
                holder.durationMs = dur
                if (!holder.isSeeking) {
                    holder.positionMs = if (state.isResolvingTrack) 0L else player.currentPosition.coerceAtLeast(0L)
                }
            }
            delay(300L)
        }
    }
    return holder
}

@Composable
private fun formatPlaybackSubtitle(state: AudioPlaybackState): String {
    return buildList {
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
}

@Composable
private fun NowPlayingSeekSection(
    state: AudioPlaybackState,
    progress: PlaybackProgressHolder,
    lightOnDark: Boolean,
) {
    val safeDuration = progress.durationMs.coerceAtLeast(0L)
    val displayPos = if (progress.isSeeking) {
        progress.seekPreviewMs.coerceIn(0L, safeDuration.coerceAtLeast(0L))
    } else if (safeDuration > 0L) {
        progress.positionMs.coerceIn(0L, safeDuration)
    } else {
        0L
    }
    val labelColor = if (lightOnDark) Color.White.copy(alpha = 0.78f) else MaterialTheme.colorScheme.onSurfaceVariant

    Spacer(modifier = Modifier.height(6.dp))
    SleekMusicSeekBar(
        positionMs = displayPos,
        durationMs = safeDuration,
        isPlaying = state.isPlaying,
        isResolving = state.isResolvingTrack,
        lightOnDark = lightOnDark,
        onSeekPreview = { ms ->
            progress.isSeeking = true
            progress.seekPreviewMs = ms
        },
        onSeekCommit = { ms ->
            PlaybackService.activePlayer?.seekTo(ms)
            progress.positionMs = ms
            progress.isSeeking = false
        },
        onSeekCancel = {
            progress.isSeeking = false
        },
    )
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(
            text = DownloadFormatUtils.formatDuration(displayPos),
            style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
            color = labelColor,
        )
        Text(
            text = if (safeDuration > 0L) DownloadFormatUtils.formatDuration(safeDuration) else "--:--",
            style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
            color = labelColor,
        )
    }
}

@Composable
private fun RepeatCountChipRow(
    selectedLimit: Int?,
    onSelectLimit: (Int?) -> Unit,
) {
    val options: List<Pair<Int?, String>> = listOf(
        1 to stringResource(R.string.music_repeat_times, 1),
        2 to stringResource(R.string.music_repeat_times, 2),
        3 to stringResource(R.string.music_repeat_times, 3),
        null to stringResource(R.string.music_repeat_count_infinite),
    )
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        options.forEach { (limitVal, label) ->
            val selected = selectedLimit == limitVal
            Surface(
                shape = RoundedCornerShape(8.dp),
                color = if (selected) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.surfaceContainerHigh
                },
                modifier = Modifier
                    .weight(if (limitVal == null) 1.35f else 1f)
                    .clip(RoundedCornerShape(8.dp))
                    .clickable { onSelectLimit(limitVal) },
            ) {
                Box(
                    modifier = Modifier.padding(vertical = 6.dp, horizontal = 4.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = label,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                        color = if (selected) {
                            MaterialTheme.colorScheme.onPrimary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        maxLines = 1,
                    )
                }
            }
        }
    }
}

@Composable
private fun NowPlayingTransportRow(
    state: AudioPlaybackState,
    lightOnDark: Boolean,
    onTogglePlayPause: () -> Unit,
    onSkipPrevious: () -> Unit,
    onSkipNext: () -> Unit,
    onSelectRepeatMode: (AudioRepeatMode, Int?) -> Unit,
    onOpenRepeatPicker: () -> Unit,
    onShuffleQueue: () -> Unit,
) {
    val iconTint = if (lightOnDark) Color.White else MaterialTheme.colorScheme.onSurface
    val mutedTint = iconTint.copy(alpha = 0.55f)
    val disabledTint = iconTint.copy(alpha = 0.28f)
    val activeAccent = MaterialTheme.colorScheme.primary
    var showRepeatMenu by remember { mutableStateOf(false) }
    var repeatLimitDraft by remember(state.remainingRepeats, state.repeatMode) {
        mutableStateOf(
            if (state.repeatMode != AudioRepeatMode.OFF) state.remainingRepeats else null
        )
    }

    val repeatDesc = when (state.repeatMode) {
        AudioRepeatMode.OFF -> stringResource(R.string.music_repeat_off)
        AudioRepeatMode.ALL -> stringResource(R.string.music_repeat_all)
        AudioRepeatMode.ONE -> stringResource(R.string.music_repeat_one)
        AudioRepeatMode.SELECTED -> stringResource(R.string.music_repeat_selected_count, state.repeatTargetIds.size)
    }

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (state.isQueueMode) {
            IconButton(
                onClick = onShuffleQueue,
                enabled = state.queueSize > 1,
                modifier = Modifier.size(40.dp),
            ) {
                Icon(
                    imageVector = Icons.Default.Shuffle,
                    contentDescription = stringResource(R.string.music_shuffle_queue),
                    tint = if (state.queueSize > 1) mutedTint else disabledTint,
                    modifier = Modifier.size(20.dp),
                )
            }
            Spacer(modifier = Modifier.width(6.dp))
            IconButton(
                onClick = onSkipPrevious,
                enabled = state.hasPrevious,
            ) {
                Icon(
                    imageVector = Icons.Default.SkipPrevious,
                    contentDescription = stringResource(R.string.mini_player_prev),
                    tint = if (state.hasPrevious) iconTint else disabledTint,
                )
            }
            Spacer(modifier = Modifier.width(10.dp))
        } else {
            Spacer(modifier = Modifier.size(40.dp))
            Spacer(modifier = Modifier.width(12.dp))
        }

        FilledIconButton(
            onClick = onTogglePlayPause,
            enabled = !state.isResolvingTrack,
            modifier = Modifier.size(48.dp),
        ) {
            Icon(
                imageVector = if (state.isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                contentDescription = stringResource(
                    if (state.isPlaying) R.string.action_pause else R.string.watch_queue_play
                ),
            )
        }

        if (state.isQueueMode) {
            Spacer(modifier = Modifier.width(10.dp))
            IconButton(
                onClick = onSkipNext,
                enabled = state.hasNext,
            ) {
                Icon(
                    imageVector = Icons.Default.SkipNext,
                    contentDescription = stringResource(R.string.mini_player_next),
                    tint = if (state.hasNext) iconTint else disabledTint,
                )
            }
            Spacer(modifier = Modifier.width(6.dp))
        } else {
            Spacer(modifier = Modifier.width(12.dp))
        }

        Box {
            IconButton(
                onClick = { showRepeatMenu = true },
                modifier = Modifier.size(44.dp),
            ) {
                val isRepeatActive = state.repeatMode != AudioRepeatMode.OFF
                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = if (state.repeatMode == AudioRepeatMode.ONE) {
                            Icons.Default.RepeatOne
                        } else {
                            Icons.Default.Repeat
                        },
                        contentDescription = repeatDesc,
                        tint = if (isRepeatActive) activeAccent else mutedTint,
                        modifier = Modifier.size(21.dp),
                    )
                    if (isRepeatActive && state.remainingRepeats != null) {
                        val badgeText = if (state.remainingRepeats > 0) {
                            "${state.remainingRepeats}×"
                        } else {
                            stringResource(R.string.music_repeat_final_pass)
                        }
                        Surface(
                            shape = RoundedCornerShape(6.dp),
                            color = activeAccent,
                            modifier = Modifier
                                .align(Alignment.TopEnd)
                                .padding(top = 2.dp, end = 1.dp),
                        ) {
                            Text(
                                text = badgeText,
                                color = MaterialTheme.colorScheme.onPrimary,
                                fontSize = 8.sp,
                                fontWeight = FontWeight.Bold,
                                lineHeight = 10.sp,
                                modifier = Modifier.padding(horizontal = 3.dp, vertical = 0.5.dp),
                            )
                        }
                    } else if (state.repeatMode == AudioRepeatMode.SELECTED && state.repeatTargetIds.isNotEmpty()) {
                        Box(
                            modifier = Modifier
                                .align(Alignment.BottomEnd)
                                .padding(bottom = 8.dp, end = 8.dp)
                                .size(7.dp)
                                .clip(CircleShape)
                                .background(activeAccent),
                        )
                    }
                }
            }

            DropdownMenu(
                expanded = showRepeatMenu,
                onDismissRequest = { showRepeatMenu = false },
            ) {
                Column(
                    modifier = Modifier
                        .widthIn(min = 230.dp)
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                ) {
                    Text(
                        text = stringResource(R.string.music_repeat_count_label),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(bottom = 6.dp),
                    )
                    RepeatCountChipRow(
                        selectedLimit = repeatLimitDraft,
                        onSelectLimit = { limit ->
                            repeatLimitDraft = limit
                            if (state.repeatMode != AudioRepeatMode.OFF) {
                                PlaybackService.setRepeatLimit(limit)
                            }
                        },
                    )
                }
                HorizontalDivider()
                DropdownMenuItem(
                    text = {
                        Column {
                            Text(stringResource(R.string.music_repeat_off), fontWeight = FontWeight.Medium)
                            Text(
                                text = stringResource(R.string.music_repeat_off_desc),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    },
                    trailingIcon = if (state.repeatMode == AudioRepeatMode.OFF) {
                        { Icon(Icons.Default.Check, contentDescription = null, tint = activeAccent) }
                    } else null,
                    onClick = {
                        showRepeatMenu = false
                        onSelectRepeatMode(AudioRepeatMode.OFF, null)
                    },
                )
                if (state.isQueueMode) {
                    DropdownMenuItem(
                        text = {
                            Column {
                                Text(stringResource(R.string.music_repeat_all), fontWeight = FontWeight.Medium)
                                Text(
                                    text = stringResource(R.string.music_repeat_all_desc),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        },
                        trailingIcon = if (state.repeatMode == AudioRepeatMode.ALL) {
                            { Icon(Icons.Default.Check, contentDescription = null, tint = activeAccent) }
                        } else null,
                        onClick = {
                            showRepeatMenu = false
                            onSelectRepeatMode(AudioRepeatMode.ALL, repeatLimitDraft)
                        },
                    )
                }
                DropdownMenuItem(
                    text = {
                        Column {
                            Text(stringResource(R.string.music_repeat_one), fontWeight = FontWeight.Medium)
                            Text(
                                text = stringResource(R.string.music_repeat_one_desc),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    },
                    trailingIcon = if (state.repeatMode == AudioRepeatMode.ONE) {
                        { Icon(Icons.Default.Check, contentDescription = null, tint = activeAccent) }
                    } else null,
                    onClick = {
                        showRepeatMenu = false
                        onSelectRepeatMode(AudioRepeatMode.ONE, repeatLimitDraft)
                    },
                )
                if (state.isQueueMode && state.queueSize > 1) {
                    HorizontalDivider()
                    DropdownMenuItem(
                        text = {
                            Column {
                                Text(stringResource(R.string.music_repeat_selected), fontWeight = FontWeight.Medium)
                                Text(
                                    text = if (state.repeatMode == AudioRepeatMode.SELECTED) {
                                        stringResource(R.string.music_repeat_selected_count, state.repeatTargetIds.size)
                                    } else {
                                        stringResource(R.string.music_repeat_selected_desc)
                                    },
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (state.repeatMode == AudioRepeatMode.SELECTED) {
                                        activeAccent
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    },
                                )
                            }
                        },
                        trailingIcon = if (state.repeatMode == AudioRepeatMode.SELECTED) {
                            { Icon(Icons.Default.Check, contentDescription = null, tint = activeAccent) }
                        } else null,
                        onClick = {
                            showRepeatMenu = false
                            onOpenRepeatPicker()
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun SpotlightNowPlayingCard(
    state: AudioPlaybackState,
    progress: PlaybackProgressHolder,
    showSpectrum: Boolean,
    isModalFocus: Boolean,
    onTogglePlayPause: () -> Unit,
    onSkipPrevious: () -> Unit,
    onSkipNext: () -> Unit,
    onSelectRepeatMode: (AudioRepeatMode, Int?) -> Unit,
    onOpenRepeatPicker: () -> Unit,
    onShuffleQueue: () -> Unit,
    onCardClick: () -> Unit,
    onCollapseToIsland: (() -> Unit)? = null,
) {
    val shape = RoundedCornerShape(22.dp)
    val context = LocalContext.current
    val blurMod = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) Modifier.blur(16.dp) else Modifier
    val thumbSize = if (isModalFocus) 78.dp else 76.dp

    Surface(
        shape = shape,
        shadowElevation = if (isModalFocus) 16.dp else 4.dp,
        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.16f)),
        color = Color(0xFF151821),
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .then(if (!isModalFocus) Modifier.clickable(onClick = onCardClick) else Modifier),
    ) {
        Box(modifier = Modifier.fillMaxWidth()) {
            if (!state.thumbnailUrl.isNullOrBlank()) {
                AsyncImage(
                    model = state.thumbnailUrl,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .matchParentSize()
                        .then(blurMod),
                )
            }
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(
                                Color(0xB810131C),
                                Color(0xDF131722),
                            )
                        )
                    ),
            )

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(if (isModalFocus) 18.dp else 14.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        modifier = Modifier
                            .size(thumbSize)
                            .aspectRatio(1f)
                            .clip(RoundedCornerShape(12.dp))
                            .background(Color.White.copy(alpha = 0.12f)),
                        contentAlignment = Alignment.Center,
                    ) {
                        if (!state.thumbnailUrl.isNullOrBlank()) {
                            AsyncImage(
                                model = ImageRequest.Builder(context)
                                    .data(state.thumbnailUrl)
                                    .crossfade(180)
                                    .build(),
                                contentDescription = state.title,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize(),
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Default.Audiotrack,
                                contentDescription = null,
                                tint = Color.White,
                                modifier = Modifier.size(28.dp),
                            )
                        }
                        if (state.isResolvingTrack) {
                            Box(
                                modifier = Modifier
                                    .matchParentSize()
                                    .background(Color.Black.copy(alpha = 0.55f)),
                                contentAlignment = Alignment.Center,
                            ) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(22.dp),
                                    strokeWidth = 2.5.dp,
                                    color = Color.White,
                                )
                            }
                        }
                    }

                    Spacer(modifier = Modifier.width(12.dp))

                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .then(if (!isModalFocus && showSpectrum) Modifier.heightIn(min = thumbSize) else Modifier),
                        verticalArrangement = if (!isModalFocus && showSpectrum) Arrangement.SpaceBetween else Arrangement.Center,
                    ) {
                        Column {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = state.title.ifBlank { "Audio" },
                                    style = if (isModalFocus) MaterialTheme.typography.titleMedium else MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = Color.White,
                                    maxLines = 1,
                                    modifier = Modifier
                                        .weight(1f)
                                        .basicMarquee(iterations = Int.MAX_VALUE, velocity = 36.dp),
                                )
                                if (!isModalFocus && onCollapseToIsland != null) {
                                    Spacer(modifier = Modifier.width(6.dp))
                                    IslandCollapseButton(
                                        lightOnDark = true,
                                        onClick = onCollapseToIsland,
                                    )
                                }
                            }
                            Spacer(modifier = Modifier.height(2.dp))
                            Text(
                                text = formatPlaybackSubtitle(state),
                                style = MaterialTheme.typography.bodySmall,
                                color = Color.White.copy(alpha = 0.78f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        if (!isModalFocus && showSpectrum) {
                            AudioSpectrumStrip(
                                isPlaying = state.isPlaying,
                                lightOnDark = true,
                                barHeight = 30.dp,
                                topSpacing = 6.dp,
                            )
                        }
                    }
                }

                if (isModalFocus && showSpectrum) {
                    AudioSpectrumStrip(
                        isPlaying = state.isPlaying,
                        lightOnDark = true,
                        barHeight = 38.dp,
                        topSpacing = 10.dp,
                    )
                }
                NowPlayingSeekSection(state = state, progress = progress, lightOnDark = true)
                NowPlayingTransportRow(
                    state = state,
                    lightOnDark = true,
                    onTogglePlayPause = onTogglePlayPause,
                    onSkipPrevious = onSkipPrevious,
                    onSkipNext = onSkipNext,
                    onSelectRepeatMode = onSelectRepeatMode,
                    onOpenRepeatPicker = onOpenRepeatPicker,
                    onShuffleQueue = onShuffleQueue,
                )
            }
        }
    }
}

@Composable
private fun DiscCaseNowPlayingCard(
    state: AudioPlaybackState,
    progress: PlaybackProgressHolder,
    showSpectrum: Boolean,
    isModalFocus: Boolean,
    onTogglePlayPause: () -> Unit,
    onSkipPrevious: () -> Unit,
    onSkipNext: () -> Unit,
    onSelectRepeatMode: (AudioRepeatMode, Int?) -> Unit,
    onOpenRepeatPicker: () -> Unit,
    onShuffleQueue: () -> Unit,
    onCardClick: () -> Unit,
    onCollapseToIsland: (() -> Unit)? = null,
) {
    val discAngleState = rememberSynchronizedDiscAngle(
        isActive = state.isActive,
        isPlaying = state.isPlaying,
    )

    val shape = RoundedCornerShape(22.dp)
    val caseSize = if (isModalFocus) 148.dp else 96.dp
    val caseWidth = caseSize * 1.145f
    val context = LocalContext.current
    val discSize = caseSize * 0.878f
    val discOffsetX = caseWidth * 0.0339f
    val discOffsetY = -caseSize * 0.0072f

    Surface(
        shape = shape,
        shadowElevation = if (isModalFocus) 16.dp else 4.dp,
        color = Color(0xFF14171F),
        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.2f)),
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .then(if (!isModalFocus) Modifier.clickable(onClick = onCardClick) else Modifier),
    ) {
        Box(modifier = Modifier.fillMaxWidth()) {
            Image(
                painter = painterResource(id = R.drawable.cd_deck_bg),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.matchParentSize(),
            )
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(
                                Color(0x550C0E14),
                                Color(0xA60E1118),
                            )
                        )
                    ),
            )

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(if (isModalFocus) 18.dp else 14.dp),
            ) {
                if (isModalFocus) {
                    Box(
                        modifier = Modifier.fillMaxWidth(),
                        contentAlignment = Alignment.Center,
                    ) {
                        JewelCaseDiscGraphic(
                            state = state,
                            caseSize = caseSize,
                            discSize = discSize,
                            discOffsetX = discOffsetX,
                            discOffsetY = discOffsetY,
                            discAngleProvider = { discAngleState.floatValue },
                        )
                    }
                    Spacer(modifier = Modifier.height(12.dp))
                    Text(
                        text = state.title.ifBlank { "Audio" },
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = Color.White,
                        maxLines = 1,
                        modifier = Modifier.basicMarquee(iterations = Int.MAX_VALUE, velocity = 36.dp),
                    )
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = formatPlaybackSubtitle(state),
                        style = MaterialTheme.typography.bodySmall,
                        color = Color.White.copy(alpha = 0.78f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                } else {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        JewelCaseDiscGraphic(
                            state = state,
                            caseSize = caseSize,
                            discSize = discSize,
                            discOffsetX = discOffsetX,
                            discOffsetY = discOffsetY,
                            discAngleProvider = { discAngleState.floatValue },
                        )

                        Spacer(modifier = Modifier.width(14.dp))

                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .then(if (showSpectrum) Modifier.heightIn(min = caseSize) else Modifier),
                            verticalArrangement = if (showSpectrum) Arrangement.SpaceBetween else Arrangement.Center,
                        ) {
                            Column {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(
                                        text = state.title.ifBlank { "Audio" },
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.Bold,
                                        color = Color.White,
                                        maxLines = 1,
                                        modifier = Modifier
                                            .weight(1f)
                                            .basicMarquee(iterations = Int.MAX_VALUE, velocity = 36.dp),
                                    )
                                    if (onCollapseToIsland != null) {
                                        Spacer(modifier = Modifier.width(6.dp))
                                        IslandCollapseButton(
                                            lightOnDark = true,
                                            onClick = onCollapseToIsland,
                                        )
                                    }
                                }
                                Spacer(modifier = Modifier.height(2.dp))
                                Text(
                                    text = formatPlaybackSubtitle(state),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = Color.White.copy(alpha = 0.78f),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            if (showSpectrum) {
                                AudioSpectrumStrip(
                                    isPlaying = state.isPlaying,
                                    lightOnDark = true,
                                    barHeight = 34.dp,
                                    topSpacing = 6.dp,
                                )
                            }
                        }
                    }
                }

                if (isModalFocus && showSpectrum) {
                    AudioSpectrumStrip(
                        isPlaying = state.isPlaying,
                        lightOnDark = true,
                        barHeight = 38.dp,
                        topSpacing = 10.dp,
                    )
                }
                NowPlayingSeekSection(state = state, progress = progress, lightOnDark = true)
                NowPlayingTransportRow(
                    state = state,
                    lightOnDark = true,
                    onTogglePlayPause = onTogglePlayPause,
                    onSkipPrevious = onSkipPrevious,
                    onSkipNext = onSkipNext,
                    onSelectRepeatMode = onSelectRepeatMode,
                    onOpenRepeatPicker = onOpenRepeatPicker,
                    onShuffleQueue = onShuffleQueue,
                )
            }
        }
    }
}

@Composable
private fun JewelCaseDiscGraphic(
    state: AudioPlaybackState,
    caseSize: Dp,
    discSize: Dp,
    discOffsetX: Dp,
    discOffsetY: Dp,
    discAngleProvider: () -> Float,
) {
    val caseWidth = caseSize * 1.145f
    val context = LocalContext.current
    Box(
        modifier = Modifier
            .width(caseWidth)
            .height(caseSize),
        contentAlignment = Alignment.Center,
    ) {
        // Disc container inside the jewel case circular tray
        Box(
            modifier = Modifier
                .offset(x = discOffsetX, y = discOffsetY)
                .size(discSize)
                .clip(CircleShape)
                .background(Color(0xFF0D0F14)),
            contentAlignment = Alignment.Center,
        ) {
            // Spinning artwork layer (GPU-only rotation via graphicsLayer)
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer { rotationZ = discAngleProvider() },
                contentAlignment = Alignment.Center,
            ) {
                if (!state.thumbnailUrl.isNullOrBlank()) {
                    AsyncImage(
                        model = ImageRequest.Builder(context)
                            .data(state.thumbnailUrl)
                            .crossfade(180)
                            .build(),
                        contentDescription = state.title,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                } else {
                    Icon(
                        imageVector = Icons.Default.Audiotrack,
                        contentDescription = null,
                        tint = Color.White.copy(alpha = 0.85f),
                        modifier = Modifier.size(discSize * 0.38f),
                    )
                }
            }
            // Static specular CD sheen so light reflection stays natural while disc spins
            Image(
                painter = painterResource(id = R.drawable.cd_disc_sheen),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.matchParentSize(),
            )
            // Center star spindle hub rotating in sync with the disc
            Surface(
                shape = CircleShape,
                color = Color(0xFF10131C),
                border = BorderStroke(1.2.dp, Color(0xFFEAF0FA).copy(alpha = 0.9f)),
                modifier = Modifier
                    .size(discSize * 0.165f)
                    .graphicsLayer { rotationZ = discAngleProvider() },
            ) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val cx = size.width / 2f
                    val cy = size.height / 2f
                    val outerR = size.minDimension * 0.32f
                    val innerR = outerR * 0.43f
                    val starPath = Path()
                    for (i in 0 until 10) {
                        val angleRad = Math.toRadians((-90.0 + i * 36.0))
                        val r = if (i % 2 == 0) outerR else innerR
                        val px = cx + (r * cos(angleRad)).toFloat()
                        val py = cy + (r * sin(angleRad)).toFloat()
                        if (i == 0) starPath.moveTo(px, py) else starPath.lineTo(px, py)
                    }
                    starPath.close()
                    drawPath(starPath, color = Color.White)
                }
            }
        }

        // Translucent acrylic CD Jewel Case overlay
        Image(
            painter = painterResource(id = R.drawable.cd_jewel_case_overlay),
            contentDescription = null,
            contentScale = ContentScale.FillBounds,
            modifier = Modifier.matchParentSize(),
        )

        if (state.isResolvingTrack) {
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .clip(RoundedCornerShape(8.dp))
                    .background(Color.Black.copy(alpha = 0.55f)),
                contentAlignment = Alignment.Center,
            ) {
                CircularProgressIndicator(
                    modifier = Modifier.size(22.dp),
                    strokeWidth = 2.dp,
                    color = Color.White,
                )
            }
        }
    }
}

@Composable
private fun CompactNowPlayingCard(
    state: AudioPlaybackState,
    progress: PlaybackProgressHolder,
    showSpectrum: Boolean,
    isModalFocus: Boolean,
    onTogglePlayPause: () -> Unit,
    onSkipPrevious: () -> Unit,
    onSkipNext: () -> Unit,
    onSelectRepeatMode: (AudioRepeatMode, Int?) -> Unit,
    onOpenRepeatPicker: () -> Unit,
    onShuffleQueue: () -> Unit,
    onCollapseToIsland: (() -> Unit)? = null,
) {
    Surface(
        shape = RoundedCornerShape(18.dp),
        shadowElevation = if (isModalFocus) 14.dp else 0.dp,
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
                val context = LocalContext.current
                val thumbSize = if (isModalFocus) 78.dp else 74.dp
                Box(
                    modifier = Modifier
                        .size(thumbSize)
                        .aspectRatio(1f)
                        .clip(RoundedCornerShape(12.dp))
                        .background(MaterialTheme.colorScheme.primaryContainer),
                    contentAlignment = Alignment.Center,
                ) {
                    if (!state.thumbnailUrl.isNullOrBlank()) {
                        AsyncImage(
                            model = ImageRequest.Builder(context)
                                .data(state.thumbnailUrl)
                                .crossfade(180)
                                .build(),
                            contentDescription = state.title,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize(),
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Default.Audiotrack,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.size(30.dp),
                        )
                    }
                    if (state.isResolvingTrack) {
                        Box(
                            modifier = Modifier
                                .matchParentSize()
                                .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.65f)),
                            contentAlignment = Alignment.Center,
                        ) {
                            CircularProgressIndicator(modifier = Modifier.size(22.dp), strokeWidth = 2.5.dp)
                        }
                    }
                }

                Spacer(modifier = Modifier.width(12.dp))

                Column(
                    modifier = Modifier
                        .weight(1f)
                        .then(if (!isModalFocus && showSpectrum) Modifier.heightIn(min = thumbSize) else Modifier),
                    verticalArrangement = if (!isModalFocus && showSpectrum) Arrangement.SpaceBetween else Arrangement.Center,
                ) {
                    Column {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = state.title.ifBlank { "Audio" },
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                modifier = Modifier
                                    .weight(1f)
                                    .basicMarquee(iterations = Int.MAX_VALUE, velocity = 36.dp),
                            )
                            if (!isModalFocus && onCollapseToIsland != null) {
                                Spacer(modifier = Modifier.width(6.dp))
                                IslandCollapseButton(
                                    lightOnDark = false,
                                    onClick = onCollapseToIsland,
                                )
                            }
                        }
                        Text(
                            text = formatPlaybackSubtitle(state),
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
                    if (!isModalFocus && showSpectrum) {
                        AudioSpectrumStrip(
                            isPlaying = state.isPlaying,
                            lightOnDark = false,
                            barHeight = 28.dp,
                            topSpacing = 6.dp,
                        )
                    }
                }
            }

            if (isModalFocus && showSpectrum) {
                AudioSpectrumStrip(
                    isPlaying = state.isPlaying,
                    lightOnDark = false,
                    barHeight = 36.dp,
                    topSpacing = 10.dp,
                )
            }
            NowPlayingSeekSection(state = state, progress = progress, lightOnDark = false)
            NowPlayingTransportRow(
                state = state,
                lightOnDark = false,
                onTogglePlayPause = onTogglePlayPause,
                onSkipPrevious = onSkipPrevious,
                onSkipNext = onSkipNext,
                onSelectRepeatMode = onSelectRepeatMode,
                onOpenRepeatPicker = onOpenRepeatPicker,
                onShuffleQueue = onShuffleQueue,
            )
        }
    }
}

@Composable
private fun IslandCollapseButton(
    lightOnDark: Boolean,
    onClick: () -> Unit,
) {
    Surface(
        shape = CircleShape,
        color = if (lightOnDark) {
            Color.White.copy(alpha = 0.12f)
        } else {
            MaterialTheme.colorScheme.surfaceContainerHighest
        },
        modifier = Modifier
            .size(26.dp)
            .clip(CircleShape)
            .clickable(onClick = onClick),
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(
                imageVector = Icons.Default.KeyboardArrowUp,
                contentDescription = stringResource(R.string.music_island_collapse),
                tint = if (lightOnDark) {
                    Color.White.copy(alpha = 0.85f)
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
                modifier = Modifier.size(18.dp),
            )
        }
    }
}

@Composable
private fun SpotlightFocusOverlay(
    state: AudioPlaybackState,
    style: MusicPlayerStyle,
    showSpectrum: Boolean,
    initialShowLyrics: Boolean = false,
    onTogglePlayPause: () -> Unit,
    onSkipPrevious: () -> Unit,
    onSkipNext: () -> Unit,
    onSelectRepeatMode: (AudioRepeatMode, Int?) -> Unit,
    onOpenRepeatPicker: () -> Unit,
    onShuffleQueue: () -> Unit,
    onDismiss: () -> Unit,
) {
    val progress = rememberPlaybackProgressState(state)
    var visible by remember { mutableStateOf(false) }
    var showLyricsTab by remember(initialShowLyrics) { mutableStateOf(initialShowLyrics) }
    LaunchedEffect(Unit) { visible = true }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.74f))
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onDismiss,
            )
            .padding(horizontal = 20.dp),
        contentAlignment = Alignment.Center,
    ) {
        AnimatedVisibility(
            visible = visible,
            enter = fadeIn(tween(180)) + scaleIn(initialScale = 0.92f, animationSpec = tween(220)),
            exit = fadeOut(tween(150)) + scaleOut(targetScale = 0.94f),
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier
                    .widthIn(max = 380.dp)
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = {},
                    ),
            ) {
                Surface(
                    shape = RoundedCornerShape(50),
                    color = Color(0xCC161A26),
                    border = BorderStroke(1.dp, Color.White.copy(alpha = 0.16f)),
                    modifier = Modifier.padding(bottom = 12.dp),
                ) {
                    Row(
                        modifier = Modifier.padding(4.dp),
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        val tabs = listOf(
                            false to R.string.lyrics_tab_player,
                            true to R.string.lyrics_tab_lyrics,
                        )
                        tabs.forEach { (isLyrics, labelRes) ->
                            val selected = showLyricsTab == isLyrics
                            Surface(
                                shape = RoundedCornerShape(50),
                                color = if (selected) MaterialTheme.colorScheme.primary else Color.Transparent,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(50))
                                    .clickable { showLyricsTab = isLyrics },
                            ) {
                                Text(
                                    text = stringResource(labelRes),
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                    color = if (selected) MaterialTheme.colorScheme.onPrimary else Color.White.copy(alpha = 0.8f),
                                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
                                )
                            }
                        }
                    }
                }

                if (showLyricsTab) {
                    val shape = RoundedCornerShape(22.dp)
                    val blurMod = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) Modifier.blur(18.dp) else Modifier
                    Surface(
                        shape = shape,
                        shadowElevation = 16.dp,
                        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.16f)),
                        color = Color(0xFF151821),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(shape),
                    ) {
                        Box(modifier = Modifier.fillMaxWidth()) {
                            if (!state.thumbnailUrl.isNullOrBlank()) {
                                AsyncImage(
                                    model = state.thumbnailUrl,
                                    contentDescription = null,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier
                                        .matchParentSize()
                                        .then(blurMod),
                                )
                            }
                            Box(
                                modifier = Modifier
                                    .matchParentSize()
                                    .background(
                                        Brush.verticalGradient(
                                            colors = listOf(
                                                Color(0xC810131C),
                                                Color(0xEB131722),
                                            )
                                        )
                                    ),
                            )
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(14.dp),
                            ) {
                                val resolvedDurationSec = (progress.durationMs.takeIf { it > 0L } ?: state.durationHintMs)
                                    .takeIf { it > 0L }
                                    ?.let { (it / 1000L).toInt() }
                                TrackLyricsPanel(
                                    trackTitle = state.title,
                                    trackArtist = state.artist,
                                    durationSec = resolvedDurationSec,
                                    isPlaying = state.isPlaying,
                                    lightOnDark = true,
                                    viewportMinHeight = 300.dp,
                                    viewportMaxHeight = 420.dp,
                                )
                                NowPlayingSeekSection(state = state, progress = progress, lightOnDark = true)
                                NowPlayingTransportRow(
                                    state = state,
                                    lightOnDark = true,
                                    onTogglePlayPause = onTogglePlayPause,
                                    onSkipPrevious = onSkipPrevious,
                                    onSkipNext = onSkipNext,
                                    onSelectRepeatMode = onSelectRepeatMode,
                                    onOpenRepeatPicker = onOpenRepeatPicker,
                                    onShuffleQueue = onShuffleQueue,
                                )
                            }
                        }
                    }
                } else {
                    when (style) {
                        MusicPlayerStyle.SPOTLIGHT -> SpotlightNowPlayingCard(
                            state = state,
                            progress = progress,
                            showSpectrum = showSpectrum,
                            isModalFocus = true,
                            onTogglePlayPause = onTogglePlayPause,
                            onSkipPrevious = onSkipPrevious,
                            onSkipNext = onSkipNext,
                            onSelectRepeatMode = onSelectRepeatMode,
                            onOpenRepeatPicker = onOpenRepeatPicker,
                            onShuffleQueue = onShuffleQueue,
                            onCardClick = {},
                        )

                        MusicPlayerStyle.DISC_CASE -> DiscCaseNowPlayingCard(
                            state = state,
                            progress = progress,
                            showSpectrum = showSpectrum,
                            isModalFocus = true,
                            onTogglePlayPause = onTogglePlayPause,
                            onSkipPrevious = onSkipPrevious,
                            onSkipNext = onSkipNext,
                            onSelectRepeatMode = onSelectRepeatMode,
                            onOpenRepeatPicker = onOpenRepeatPicker,
                            onShuffleQueue = onShuffleQueue,
                            onCardClick = {},
                        )

                        MusicPlayerStyle.COMPACT -> CompactNowPlayingCard(
                            state = state,
                            progress = progress,
                            showSpectrum = showSpectrum,
                            isModalFocus = true,
                            onTogglePlayPause = onTogglePlayPause,
                            onSkipPrevious = onSkipPrevious,
                            onSkipNext = onSkipNext,
                            onSelectRepeatMode = onSelectRepeatMode,
                            onOpenRepeatPicker = onOpenRepeatPicker,
                            onShuffleQueue = onShuffleQueue,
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
    isBeingDragged: Boolean,
    isRepeatMarked: Boolean,
    animatedBorderEnabled: Boolean,
    shadowElevation: Dp,
    showDragHandle: Boolean,
    dragHandleModifier: Modifier,
    onPlay: () -> Unit,
    onBlockArtist: () -> Unit,
    onRemove: () -> Unit,
) {
    val primaryColor = MaterialTheme.colorScheme.primary
    val tertiaryColor = MaterialTheme.colorScheme.tertiary
    val borderSweepAngle = if (isCurrent && animatedBorderEnabled && isPlaying) {
        val transition = rememberInfiniteTransition(label = "active_track_border")
        transition.animateFloat(
            initialValue = 0f,
            targetValue = 360f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 8000, easing = LinearEasing),
            ),
            label = "active_track_border_angle",
        ).value
    } else {
        45f
    }

    val animatedBorderModifier = if (isCurrent && animatedBorderEnabled) {
        Modifier.drawWithContent {
            drawContent()
            val rad = Math.toRadians(borderSweepAngle.toDouble())
            val center = Offset(size.width / 2f, size.height / 2f)
            val dx = (cos(rad) * size.width * 0.6f).toFloat()
            val dy = (sin(rad) * size.height * 0.6f).toFloat()
            val brush = Brush.linearGradient(
                colors = listOf(
                    primaryColor.copy(alpha = 0.14f),
                    primaryColor.copy(alpha = 0.85f),
                    tertiaryColor.copy(alpha = 0.85f),
                    primaryColor.copy(alpha = 0.14f),
                ),
                start = Offset(center.x - dx, center.y - dy),
                end = Offset(center.x + dx, center.y + dy),
            )
            drawRoundRect(
                brush = brush,
                cornerRadius = CornerRadius(12.dp.toPx()),
                style = Stroke(width = 1.75.dp.toPx()),
            )
        }
    } else {
        Modifier
    }

    Surface(
        shape = RoundedCornerShape(12.dp),
        shadowElevation = shadowElevation,
        color = when {
            isBeingDragged -> MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.72f)
            isCurrent -> MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
            else -> MaterialTheme.colorScheme.surfaceContainerLow
        },
        border = when {
            isBeingDragged -> BorderStroke(1.8.dp, MaterialTheme.colorScheme.primary)
            isCurrent && !animatedBorderEnabled -> BorderStroke(1.dp, MaterialTheme.colorScheme.primary)
            else -> null
        },
        modifier = Modifier
            .fillMaxWidth()
            .then(animatedBorderModifier)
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
                    fontWeight = if (isCurrent || isBeingDragged) FontWeight.Bold else FontWeight.Medium,
                    maxLines = 1,
                    overflow = if (isCurrent || isBeingDragged) TextOverflow.Clip else TextOverflow.Ellipsis,
                    modifier = if (isCurrent || isBeingDragged) {
                        Modifier.basicMarquee(iterations = Int.MAX_VALUE, velocity = 36.dp)
                    } else {
                        Modifier
                    },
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
            if (isRepeatMarked) {
                Icon(
                    imageVector = Icons.Default.Repeat,
                    contentDescription = stringResource(R.string.music_repeat_selected),
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier
                        .padding(end = 4.dp)
                        .size(16.dp),
                )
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
