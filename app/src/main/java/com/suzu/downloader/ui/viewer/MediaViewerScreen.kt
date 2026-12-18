package com.suzu.downloader.ui.viewer

import android.content.Intent
import android.content.res.Configuration
import android.graphics.Rect
import android.net.Uri
import android.util.Rational
import android.widget.Toast
import androidx.annotation.StringRes
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.media3.common.C
import androidx.media3.exoplayer.SeekParameters
import androidx.media3.ui.AspectRatioFrameLayout
import com.suzu.downloader.R
import com.suzu.downloader.data.network.BoundNetworks
import com.suzu.downloader.data.network.DualNetworkBinder
import com.suzu.downloader.data.network.DualNetworkDataSourceFactory
import com.suzu.downloader.data.network.NetworkClientProvider
import com.suzu.downloader.data.preferences.UserPreferencesRepository
import com.suzu.downloader.data.preferences.VideoResumeMode
import com.suzu.downloader.data.repository.VideoPlaybackPositionRepository
import com.suzu.downloader.downloader.DownloadFormatUtils
import com.suzu.downloader.service.PlaybackService
import com.suzu.downloader.sniffer.LocalZipStreamServer
import com.suzu.downloader.ui.components.FileInfoBottomSheet
import java.util.concurrent.atomic.AtomicLong

@OptIn(ExperimentalFoundationApi::class, ExperimentalMaterial3Api::class)
@Composable
fun MediaViewerScreen(
    slides: List<MediaSlide>,
    initialIndex: Int,
    isInPiP: Boolean,
    onBackPressed: () -> Unit,
    onPipRequested: () -> Unit,
    onOpenExternal: (MediaSlide) -> Unit,
    onShare: (MediaSlide) -> Unit,
    modifier: Modifier = Modifier,
    onOpenSourceUrl: ((String) -> Unit)? = null,
    onOpenExternalUrl: ((String) -> Unit)? = null,
    onRenameSlide: ((MediaSlide, String) -> Unit)? = null,
    isStreaming: Boolean = false,
    headersMap: Map<String, Map<String, String>> = emptyMap(),
    initialPositionMs: Long = 0L,
    initialPlayWhenReady: Boolean = true,
    onPlaybackSnapshot: (Int, Long) -> Unit = { _, _ -> },
    onActiveSlideIsVideoChanged: (Boolean) -> Unit = {},
    onPiPConfigChanged: (autoEnter: Boolean, aspectRatio: Rational, sourceRect: Rect?) -> Unit = { _, _, _ -> },
    onNavigatingAway: (Boolean) -> Unit = {},
) {
    if (slides.isEmpty()) {
        Box(
            modifier = modifier
                .fillMaxSize()
                .background(Color.Black),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = stringResource(R.string.viewer_error_load),
                color = Color.White,
            )
        }
        return
    }

    val context = LocalContext.current
    val bufferedDurationMs = remember { AtomicLong(0L) }
    var boundNetworks by remember { mutableStateOf<BoundNetworks?>(null) }
    val dataSourceFactory = remember(isStreaming) {
        if (isStreaming) {
            DualNetworkDataSourceFactory(
                wifiClient = NetworkClientProvider.defaultClient,
                cellularClient = null,
                bufferedDurationMs = bufferedDurationMs,
                initialHeadersMap = headersMap,
            )
        } else null
    }
    androidx.compose.runtime.SideEffect {
        if (isStreaming && headersMap.isNotEmpty()) {
            dataSourceFactory?.addHeadersMap(headersMap)
        }
    }

    LaunchedEffect(isStreaming) {
        if (isStreaming) {
            val isDualEnabled = UserPreferencesRepository.isExperimentalDualNetworkSync(context)
            if (isDualEnabled) {
                val networks = DualNetworkBinder.acquireWifiAndCellular(
                    context = context,
                    onCellularLost = {
                        dataSourceFactory?.attachCellularClient(null)
                        LocalZipStreamServer.attachDualNetwork(
                            cellularClient = null,
                            bufferedDurationMs = bufferedDurationMs,
                        )
                    },
                )
                if (networks != null) {
                    boundNetworks = networks
                    val cellularClient = NetworkClientProvider.buildBoundDownloadClient(networks.cellularNetwork)
                    dataSourceFactory?.attachCellularClient(cellularClient)
                    LocalZipStreamServer.attachDualNetwork(
                        cellularClient = cellularClient,
                        bufferedDurationMs = bufferedDurationMs,
                    )
                }
            }
        }
    }

    DisposableEffect(boundNetworks) {
        onDispose {
            LocalZipStreamServer.detachDualNetwork()
            try {
                boundNetworks?.cleanup?.invoke()
            } catch (_: Exception) {}
        }
    }

    val isImageOnlySlides = slides.none { it.isVideo } && slides.none {
        DownloadFormatUtils.resolveMimeType(it.fileName, it.isVideo).startsWith("audio")
    }

    if (!isImageOnlySlides && (isStreaming || (slides.size > 1 && slides.all { it.isVideo }))) {
        var showFileInfo by remember { mutableStateOf(false) }
        var forcePauseVideo by remember { mutableStateOf(false) }
        val safeInitialIndex = initialIndex.coerceIn(0, (slides.size - 1).coerceAtLeast(0))
        var activeSlide by remember { mutableStateOf(slides.getOrElse(safeInitialIndex) { slides[0] }) }
        val resolvedActiveSlide = remember(slides, activeSlide) {
            if (activeSlide.id > 0L) {
                slides.firstOrNull { it.id == activeSlide.id } ?: activeSlide
            } else {
                activeSlide
            }
        }

        Box(
            modifier = modifier
                .fillMaxSize()
                .background(Color.Black)
                .pointerInput(Unit) {},
        ) {
            VideoPlayerSlide(
                slides = slides,
                initialIndex = safeInitialIndex,
                isInPiP = isInPiP,
                onBackPressed = onBackPressed,
                onPipRequested = onPipRequested,
                onOpenExternal = { s ->
                    forcePauseVideo = true
                    onOpenExternal(s)
                },
                onShare = { s ->
                    forcePauseVideo = true
                    onShare(s)
                },
                onInfoRequested = { s ->
                    activeSlide = s
                    showFileInfo = true
                },
                onOpenSourceUrl = onOpenSourceUrl,
                forcePause = forcePauseVideo,
                onPlayRequested = { forcePauseVideo = false },
                isStreaming = isStreaming,
                headersMap = headersMap,
                dataSourceFactory = if (isStreaming) dataSourceFactory else null,
                bufferedDurationMs = bufferedDurationMs,
                isDualBoostActive = isStreaming && boundNetworks != null,
                onSlideChanged = { s ->
                    activeSlide = s
                    forcePauseVideo = false
                    onActiveSlideIsVideoChanged(s.isVideo || isStreaming)
                },
                initialPositionMs = initialPositionMs,
                initialPlayWhenReady = initialPlayWhenReady,
                onPlaybackSnapshot = onPlaybackSnapshot,
                onPiPConfigChanged = onPiPConfigChanged,
                onNavigatingAway = onNavigatingAway,
            )

            if (showFileInfo) {
                FileInfoBottomSheet(
                    slide = resolvedActiveSlide,
                    onDismiss = { showFileInfo = false },
                    onRename = if (!isStreaming && resolvedActiveSlide.id > 0L && onRenameSlide != null) {
                        { newName -> onRenameSlide(resolvedActiveSlide, newName) }
                    } else null,
                    onOpenUrl = { url ->
                        forcePauseVideo = true
                        if (isStreaming) {
                            onOpenSourceUrl?.invoke(url)
                        } else if (onOpenExternalUrl != null) {
                            onOpenExternalUrl(url)
                        } else {
                            try {
                                val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
                                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                }
                                context.startActivity(intent)
                            } catch (_: Exception) {
                                Toast.makeText(context, context.getString(R.string.error_invalid_url), Toast.LENGTH_SHORT).show()
                            }
                        }
                    },
                )
            }
        }
        return
    }

    val safeInitialIndex = initialIndex.coerceIn(0, (slides.size - 1).coerceAtLeast(0))
    val pagerState = rememberPagerState(
        initialPage = safeInitialIndex,
        pageCount = { slides.size },
    )

    LaunchedEffect(initialIndex, slides) {
        val targetPage = initialIndex.coerceIn(0, (slides.size - 1).coerceAtLeast(0))
        if (slides.isNotEmpty() && pagerState.currentPage != targetPage) {
            pagerState.scrollToPage(targetPage)
        }
    }

    val currentSlide = slides[pagerState.currentPage]
    val mimeType = DownloadFormatUtils.resolveMimeType(currentSlide.fileName, currentSlide.isVideo)
    val isAudio = !currentSlide.isVideo && mimeType.startsWith("audio")
    var showFileInfo by remember { mutableStateOf(false) }
    var forcePauseVideo by remember { mutableStateOf(false) }

    LaunchedEffect(currentSlide.isVideo) {
        onActiveSlideIsVideoChanged(currentSlide.isVideo)
    }

    LaunchedEffect(pagerState.currentPage) {
        forcePauseVideo = false
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(Color.Black)
            .pointerInput(Unit) {},
    ) {
        if (currentSlide.isVideo) {
            VideoPlayerSlide(
                slide = currentSlide,
                isInPiP = isInPiP,
                onBackPressed = onBackPressed,
                onPipRequested = onPipRequested,
                onOpenExternal = {
                    forcePauseVideo = true
                    onOpenExternal(currentSlide)
                },
                onShare = {
                    forcePauseVideo = true
                    onShare(currentSlide)
                },
                onInfoRequested = { showFileInfo = true },
                onOpenSourceUrl = onOpenSourceUrl,
                headersMap = headersMap,
                forcePause = forcePauseVideo,
                onPlayRequested = { forcePauseVideo = false },
                initialPositionMs = initialPositionMs,
                initialPlayWhenReady = initialPlayWhenReady,
                onPlaybackSnapshot = { _, pos -> onPlaybackSnapshot(pagerState.currentPage, pos) },
                onPiPConfigChanged = onPiPConfigChanged,
                onNavigatingAway = onNavigatingAway,
            )
        } else if (isAudio) {
            AudioPlayerSlide(
                slide = currentSlide,
                onBackPressed = onBackPressed,
                onOpenExternal = {
                    PlaybackService.activePlayer?.pause()
                    onOpenExternal(currentSlide)
                },
                onShare = {
                    PlaybackService.activePlayer?.pause()
                    onShare(currentSlide)
                },
                onInfoRequested = { showFileInfo = true },
                headers = headersMap[currentSlide.mediaUri],
            )
        } else {
            ImageCarouselSlide(
                slides = slides,
                pagerState = pagerState,
                onBackPressed = onBackPressed,
                onOpenExternal = { onOpenExternal(slides[pagerState.currentPage]) },
                onShare = { onShare(slides[pagerState.currentPage]) },
                onInfoRequested = { showFileInfo = true },
            )
        }

        if (showFileInfo) {
            FileInfoBottomSheet(
                slide = currentSlide,
                onDismiss = { showFileInfo = false },
                onRename = if (!isStreaming && currentSlide.id > 0L && onRenameSlide != null) {
                    { newName -> onRenameSlide(currentSlide, newName) }
                } else null,
                onOpenUrl = { url ->
                    forcePauseVideo = true
                    if (isAudio) {
                        PlaybackService.activePlayer?.pause()
                    }
                    if (isStreaming) {
                        onOpenSourceUrl?.invoke(url)
                    } else if (onOpenExternalUrl != null) {
                        onOpenExternalUrl(url)
                    } else {
                        try {
                            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
                                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            }
                            context.startActivity(intent)
                        } catch (_: Exception) {
                            Toast.makeText(context, context.getString(R.string.error_invalid_url), Toast.LENGTH_SHORT).show()
                        }
                    }
                },
            )
        }
    }
}

enum class VideoAspectRatio(val resizeMode: Int, @get:StringRes val labelRes: Int) {
    FIT(AspectRatioFrameLayout.RESIZE_MODE_FIT, R.string.player_aspect_fit),
    STRETCH(AspectRatioFrameLayout.RESIZE_MODE_FILL, R.string.player_aspect_stretch),
    ZOOM(AspectRatioFrameLayout.RESIZE_MODE_ZOOM, R.string.player_aspect_zoom),
}

@Composable
fun VideoPlayerSlide(
    slide: MediaSlide,
    isInPiP: Boolean,
    onBackPressed: () -> Unit,
    onPipRequested: () -> Unit,
    onOpenExternal: () -> Unit,
    onShare: () -> Unit,
    onInfoRequested: () -> Unit = {},
    onOpenSourceUrl: ((String) -> Unit)? = null,
    headersMap: Map<String, Map<String, String>> = emptyMap(),
    forcePause: Boolean = false,
    onPlayRequested: () -> Unit = {},
    modifier: Modifier = Modifier,
    initialPositionMs: Long = 0L,
    initialPlayWhenReady: Boolean = true,
    onPlaybackSnapshot: (Int, Long) -> Unit = { _, _ -> },
    onPiPConfigChanged: (autoEnter: Boolean, aspectRatio: Rational, sourceRect: Rect?) -> Unit = { _, _, _ -> },
    onNavigatingAway: (Boolean) -> Unit = {},
) {
    VideoPlayerSlide(
        slides = listOf(slide),
        initialIndex = 0,
        isInPiP = isInPiP,
        onBackPressed = onBackPressed,
        onPipRequested = onPipRequested,
        onOpenExternal = { onOpenExternal() },
        onShare = { onShare() },
        onInfoRequested = { onInfoRequested() },
        onOpenSourceUrl = onOpenSourceUrl,
        forcePause = forcePause,
        onPlayRequested = onPlayRequested,
        modifier = modifier,
        isStreaming = false,
        headersMap = headersMap,
        dataSourceFactory = null,
        initialPositionMs = initialPositionMs,
        initialPlayWhenReady = initialPlayWhenReady,
        onPlaybackSnapshot = onPlaybackSnapshot,
        onPiPConfigChanged = onPiPConfigChanged,
        onNavigatingAway = onNavigatingAway,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun VideoPlayerSlide(
    slides: List<MediaSlide>,
    initialIndex: Int = 0,
    isInPiP: Boolean,
    onBackPressed: () -> Unit,
    onPipRequested: () -> Unit,
    onOpenExternal: (MediaSlide) -> Unit,
    onShare: (MediaSlide) -> Unit,
    onInfoRequested: (MediaSlide) -> Unit = {},
    forcePause: Boolean = false,
    onPlayRequested: () -> Unit = {},
    modifier: Modifier = Modifier,
    isStreaming: Boolean = false,
    headersMap: Map<String, Map<String, String>> = emptyMap(),
    dataSourceFactory: DualNetworkDataSourceFactory? = null,
    bufferedDurationMs: AtomicLong = remember { AtomicLong(0L) },
    isDualBoostActive: Boolean = false,
    onSlideChanged: (MediaSlide) -> Unit = {},
    onOpenSourceUrl: ((String) -> Unit)? = null,
    initialPositionMs: Long = 0L,
    initialPlayWhenReady: Boolean = true,
    onPlaybackSnapshot: (Int, Long) -> Unit = { _, _ -> },
    onPiPConfigChanged: (autoEnter: Boolean, aspectRatio: Rational, sourceRect: Rect?) -> Unit = { _, _, _ -> },
    onNavigatingAway: (Boolean) -> Unit = {},
) {
    if (slides.isEmpty()) return

    val context = LocalContext.current
    val configuration = LocalConfiguration.current
    val isLandscape = configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
    val activity = remember(context) { context.findActivity() }
    val lifecycleOwner = LocalLifecycleOwner.current
    val castScope = rememberCoroutineScope()

    val safeInitialIndex = initialIndex.coerceIn(0, slides.lastIndex)
    val state = rememberVideoPlayerState(
        context = context,
        slides = slides,
        safeInitialIndex = safeInitialIndex,
        initialPositionMs = initialPositionMs,
        isStreaming = isStreaming,
    )
    val safeSlideIndex = state.currentSlideIndex.coerceIn(0, slides.lastIndex)
    val currentSlide = slides[safeSlideIndex]

    val streamVolume by remember { UserPreferencesRepository.observeStreamVolume(context) }.collectAsState()
    val musicVolume by remember { UserPreferencesRepository.observeMusicVolume(context) }.collectAsState()
    val backgroundMusicState by PlaybackService.playbackState.collectAsState()
    val chapterMarkersEnabled by remember { UserPreferencesRepository.observeChapterMarkersEnabled(context) }.collectAsState()
    val sponsorBlockEnabled by remember { UserPreferencesRepository.observeSponsorBlockEnabled(context) }.collectAsState()
    val sponsorBlockAutoSkip by remember { UserPreferencesRepository.observeSponsorBlockAutoSkip(context) }.collectAsState()
    val sponsorBlockCategories by remember { UserPreferencesRepository.observeSponsorBlockCategories(context) }.collectAsState()
    val rollingProgress by LocalZipStreamServer.activeRollingProgress.collectAsState()

    val unknownTrackLabel = stringResource(R.string.player_track_unknown)
    val audioTracks = remember(state.currentTracks, unknownTrackLabel) {
        PlayerTrackHelper.extractTrackOptions(state.currentTracks, C.TRACK_TYPE_AUDIO, unknownTrackLabel)
    }
    val subtitleTracks = remember(state.currentTracks, unknownTrackLabel) {
        PlayerTrackHelper.extractTrackOptions(state.currentTracks, C.TRACK_TYPE_TEXT, unknownTrackLabel)
    }
    val hasActiveSubtitle = subtitleTracks.any { it.isSelected }

    val resumeMode = remember { UserPreferencesRepository.getVideoResumeModeSync(context) }
    val initialSavedResumePosMs = remember(slides, safeInitialIndex, isStreaming, initialPositionMs, resumeMode) {
        if (initialPositionMs <= 0L && resumeMode != VideoResumeMode.OFF && safeInitialIndex in slides.indices) {
            VideoPlaybackPositionRepository.getSavedPositionMs(context, slides[safeInitialIndex], isStreaming)
        } else {
            0L
        }
    }
    val streamDataSaverEnabled = remember { UserPreferencesRepository.isStreamDataSaverEnabledSync(context) }
    val rarInstantStartMkvEnabled = remember { UserPreferencesRepository.isRarInstantStartMkvEnabledSync(context) }

    val isCurrentRarRolling = currentSlide.mediaUri.contains("/rar-cache/")
    val currentRarToken = remember(currentSlide.mediaUri) {
        LocalZipStreamServer.extractTokenFromLocalUri(currentSlide.mediaUri)
    }
    val isCurrentRarCompleted = isCurrentRarRolling &&
        (rollingProgress?.isCompleted == true || LocalZipStreamServer.isRollingSessionCompleted(currentRarToken))

    val exoPlayer = remember(state.preferSoftwareDecoder, streamDataSaverEnabled, rarInstantStartMkvEnabled) {
        buildVideoExoPlayer(
            context = context,
            slides = slides,
            safeInitialIndex = safeInitialIndex,
            initialPositionMs = initialPositionMs,
            initialSavedResumePosMs = initialSavedResumePosMs,
            resumeMode = resumeMode,
            isStreaming = isStreaming,
            dataSourceFactory = dataSourceFactory,
            streamDataSaverEnabled = streamDataSaverEnabled,
            rarInstantStartMkvEnabled = rarInstantStartMkvEnabled,
            streamVolume = streamVolume,
            state = state,
        )
    }

    VideoPlayerUiTimersEffects(
        context = context,
        state = state,
        currentSlide = currentSlide,
        safeSlideIndex = safeSlideIndex,
        headersMap = headersMap,
        chapterMarkersEnabled = chapterMarkersEnabled,
        sponsorBlockEnabled = sponsorBlockEnabled,
        sponsorBlockCategories = sponsorBlockCategories,
        isCurrentRarRolling = isCurrentRarRolling,
        currentRarToken = currentRarToken,
        isCurrentRarCompleted = isCurrentRarCompleted,
        rollingProgress = rollingProgress,
        onSlideChanged = onSlideChanged,
    )

    VideoPlayerPlaybackEffects(
        context = context,
        activity = activity,
        lifecycleOwner = lifecycleOwner,
        exoPlayer = exoPlayer,
        slides = slides,
        safeInitialIndex = safeInitialIndex,
        currentSlide = currentSlide,
        isInPiP = isInPiP,
        isStreaming = isStreaming,
        forcePause = forcePause,
        initialPositionMs = initialPositionMs,
        initialPlayWhenReady = initialPlayWhenReady,
        resumeMode = resumeMode,
        streamVolume = streamVolume,
        streamDataSaverEnabled = streamDataSaverEnabled,
        rarInstantStartMkvEnabled = rarInstantStartMkvEnabled,
        sponsorBlockEnabled = sponsorBlockEnabled,
        sponsorBlockAutoSkip = sponsorBlockAutoSkip,
        isCurrentRarRolling = isCurrentRarRolling,
        currentRarToken = currentRarToken,
        rollingProgress = rollingProgress,
        dataSourceFactory = dataSourceFactory,
        bufferedDurationMs = bufferedDurationMs,
        state = state,
        onPlaybackSnapshot = onPlaybackSnapshot,
        onPiPConfigChanged = onPiPConfigChanged,
        onNavigatingAway = onNavigatingAway,
    )

    VideoPlayerCastEffects(
        context = context,
        activity = activity,
        exoPlayer = exoPlayer,
        slides = slides,
        isStreaming = isStreaming,
        resumeMode = resumeMode,
        isCurrentRarRolling = isCurrentRarRolling,
        currentRarToken = currentRarToken,
        rollingProgress = rollingProgress,
        streamDataSaverEnabled = streamDataSaverEnabled,
        state = state,
        onPlaybackSnapshot = onPlaybackSnapshot,
    )

    val liveRarProg = rollingProgress?.takeIf { p ->
        isCurrentRarRolling &&
            state.playbackErrorMessage == null &&
            (currentRarToken == null || p.token == currentRarToken) &&
            !p.isCompleted &&
            !LocalZipStreamServer.isRollingSessionCompleted(currentRarToken)
    }
    val liveRarFraction = if (liveRarProg != null && liveRarProg.totalBytes > 0L) {
        (liveRarProg.writtenBytes.toFloat() / liveRarProg.totalBytes.toFloat()).coerceIn(0f, 1f)
    } else 0f
    val liveRarPct = if (liveRarProg != null && liveRarProg.totalBytes > 0L) {
        ((liveRarProg.writtenBytes * 100L) / liveRarProg.totalBytes).coerceIn(0L, 99L)
    } else 0L
    val liveRarRelayTag = if (liveRarProg?.isPcRelay == true) " (PC)" else ""

    val controlsCallbacks = remember(exoPlayer, currentSlide, isLandscape, isInPiP, isCurrentRarRolling, currentRarToken) {
        buildVideoControlsCallbacks(
            context = context,
            activity = activity,
            lifecycleOwner = lifecycleOwner,
            exoPlayer = exoPlayer,
            currentSlide = currentSlide,
            isLandscape = isLandscape,
            isInPiP = isInPiP,
            isCurrentRarRolling = isCurrentRarRolling,
            currentRarToken = currentRarToken,
            rollingProgressProvider = { LocalZipStreamServer.activeRollingProgress.value },
            streamDataSaverEnabled = streamDataSaverEnabled,
            state = state,
            onBackPressed = onBackPressed,
            onPipRequested = onPipRequested,
            onInfoRequested = onInfoRequested,
            onShare = onShare,
            onOpenExternal = onOpenExternal,
            onPlayRequested = onPlayRequested,
            onNavigatingAway = onNavigatingAway,
        )
    }

    val effectiveChapterPosMs = if (state.isDraggingSlider) state.sliderPositionMs.toLong() else state.currentPositionMs
    val activeChapter = remember(state.chapters, effectiveChapterPosMs) {
        if (state.chapters.isEmpty()) null
        else state.chapters.lastOrNull { effectiveChapterPosMs >= it.startMs } ?: state.chapters.first()
    }
    val activeManualSkipSegment = remember(
        sponsorBlockEnabled,
        sponsorBlockAutoSkip,
        state.sponsorSegments,
        state.currentPositionMs,
        state.isDraggingSlider,
    ) {
        if (!sponsorBlockEnabled || state.sponsorSegments.isEmpty() || state.isDraggingSlider) {
            null
        } else {
            state.sponsorSegments.firstOrNull { seg ->
                val needsManual = !sponsorBlockAutoSkip || seg.uuid in state.autoSkippedSegmentUuids
                needsManual && state.currentPositionMs >= seg.startMs && state.currentPositionMs < (seg.endMs - 300L)
            }
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .clipToBounds(),
        contentAlignment = Alignment.Center,
    ) {
        VideoPlayerSurfaceAndGestures(
            context = context,
            activity = activity,
            exoPlayer = exoPlayer,
            currentSlide = currentSlide,
            isInPiP = isInPiP,
            isCurrentRarRolling = isCurrentRarRolling,
            currentRarToken = currentRarToken,
            rollingProgress = rollingProgress,
            streamDataSaverEnabled = streamDataSaverEnabled,
            state = state,
        )

        VideoGestureFeedbackOverlays(
            isInPiP = isInPiP,
            brightnessOverlay = state.brightnessOverlay,
            volumeOverlay = state.volumeOverlay,
            doubleTapSeekBackwardSec = state.doubleTapSeekBackwardSec,
            doubleTapSeekForwardSec = state.doubleTapSeekForwardSec,
            skipSeconds = state.skipSeconds,
        )

        VideoRarStatusOverlays(
            isInPiP = isInPiP || state.activeCastRelay != null,
            isBuffering = state.isBuffering,
            isCurrentRarRolling = isCurrentRarRolling,
            playbackErrorMessage = state.playbackErrorMessage,
            controlsVisibleState = state.controlsVisibleState,
            rollingProgress = rollingProgress,
            liveRarProg = liveRarProg,
            liveRarFraction = liveRarFraction,
            liveRarPct = liveRarPct,
            liveRarRelayTag = liveRarRelayTag,
            rarSeekNoticeMessage = state.rarSeekNoticeMessage,
            isSwitchingRarToDevice = state.isSwitchingRarToDevice,
            onSwitchRarToPhone = {
                state.switchActiveRarToPhone(context, exoPlayer, castScope, slides.size, currentRarToken)
            },
        )

        if (!isInPiP && state.activeCastRelay == null && (state.controlsVisibleState.currentState || state.controlsVisibleState.targetState)) {
            VideoPlayerControlsOverlay(
                state = VideoPlayerControlsState(
                    controlsVisibleState = state.controlsVisibleState,
                    slidesCount = slides.size,
                    currentSlideIndex = state.currentSlideIndex,
                    currentSlide = currentSlide,
                    isDualBoostVisible = isDualBoostActive && !state.isBoostDisabledState && dataSourceFactory?.isBoostDisabled?.get() == false,
                    hasSelectableAudioTracks = audioTracks.size > 1,
                    hasSubtitleTracks = subtitleTracks.isNotEmpty(),
                    hasActiveSubtitle = hasActiveSubtitle,
                    isCastActive = state.activeCastRelay != null,
                    aspectRatioMode = state.aspectRatioMode,
                    isLandscape = isLandscape,
                    isLandscapeVideo = state.isLandscapeVideo,
                    showOverflowMenu = state.showOverflowMenu,
                    isMixerHighlighted = backgroundMusicState.isActive || streamVolume < 0.99f || musicVolume < 0.99f,
                    playbackSpeed = state.playbackSpeed,
                    skipDurationMs = state.skipDurationMs,
                    skipSeconds = state.skipSeconds,
                    sleepTimerDeadlineElapsedMs = state.sleepTimerDeadlineElapsedMs,
                    sleepTimerRemainingMs = state.sleepTimerRemainingMs,
                    sleepTimerEndOfEpisode = state.sleepTimerEndOfEpisode,
                    isCurrentRarRolling = isCurrentRarRolling,
                    currentRarToken = currentRarToken,
                    videoScale = state.videoScale,
                    hasPrevious = state.hasPrevious,
                    hasNext = state.hasNext,
                    isPlaying = state.isPlaying,
                    isBuffering = state.isBuffering,
                    playbackErrorMessage = state.playbackErrorMessage,
                    liveRarProg = liveRarProg,
                    liveRarFraction = liveRarFraction,
                    liveRarPct = liveRarPct,
                    liveRarRelayTag = liveRarRelayTag,
                    isCurrentMediaItemSeekable = exoPlayer.isCurrentMediaItemSeekable,
                    isDraggingSlider = state.isDraggingSlider,
                    sliderPositionMs = state.sliderPositionMs,
                    currentPositionMs = state.currentPositionMs,
                    bufferedPositionMs = state.bufferedPositionMs,
                    durationMs = state.durationMs,
                    chapters = state.chapters,
                    activeChapter = activeChapter,
                    sponsorSegments = state.sponsorSegments,
                ),
                callbacks = controlsCallbacks,
            )
        }

        VideoSponsorBlockOverlay(
            isInPiP = isInPiP,
            playbackErrorMessage = state.playbackErrorMessage,
            controlsVisibleState = state.controlsVisibleState,
            activeManualSkipSegment = activeManualSkipSegment,
            autoSkippedBannerSegment = state.lastSkippedSegmentBanner,
            onSkipSegmentNow = { seg ->
                state.autoSkippedSegmentUuids.add(seg.uuid)
                state.safeSeekTo(context, exoPlayer, seg.endMs, SeekParameters.CLOSEST_SYNC, isCurrentRarRolling, currentRarToken, rollingProgress, streamDataSaverEnabled)
                state.lastSkippedSegmentBanner = null
            },
            onUndoAutoSkip = { seg ->
                state.autoSkippedSegmentUuids.add(seg.uuid)
                state.safeSeekTo(context, exoPlayer, seg.startMs, SeekParameters.CLOSEST_SYNC, isCurrentRarRolling, currentRarToken, rollingProgress, streamDataSaverEnabled)
                state.lastSkippedSegmentBanner = null
            },
        )

        VideoResumeAndAutoNextOverlays(
            isInPiP = isInPiP,
            playbackErrorMessage = state.playbackErrorMessage,
            controlsVisibleState = state.controlsVisibleState,
            resumePromptPosMs = state.resumePromptPosMs,
            autoResumedFromMs = state.autoResumedFromMs,
            durationMs = state.durationMs,
            currentPositionMs = state.currentPositionMs,
            nextSlide = slides.getOrNull(state.currentSlideIndex + 1),
            autoNextCancelledForSlide = state.autoNextCancelledForSlide,
            hasNext = state.hasNext,
            isPlaying = state.isPlaying,
            onResumeFromSaved = { target ->
                if (state.safeSeekTo(context, exoPlayer, target, SeekParameters.CLOSEST_SYNC, isCurrentRarRolling, currentRarToken, rollingProgress, streamDataSaverEnabled)) {
                    exoPlayer.play()
                    state.resumePromptPosMs = null
                }
            },
            onDismissResumePrompt = { state.resumePromptPosMs = null },
            onRestartFromBeginning = {
                exoPlayer.setSeekParameters(SeekParameters.CLOSEST_SYNC)
                exoPlayer.seekTo(0L)
                state.currentPositionMs = 0L
                VideoPlaybackPositionRepository.clearPosition(context, currentSlide, isStreaming)
                state.autoResumedFromMs = null
            },
            onDismissRestartPrompt = { state.autoResumedFromMs = null },
            onPlayNextNow = {
                exoPlayer.pauseAtEndOfMediaItems = false
                if (exoPlayer.hasNextMediaItem()) {
                    exoPlayer.seekToNextMediaItem()
                }
            },
            onCancelAutoNext = {
                state.autoNextCancelledForSlide = true
                exoPlayer.pauseAtEndOfMediaItems = true
            },
        )

        val currentErrorMessage = state.playbackErrorMessage
        if (currentErrorMessage != null && !isInPiP) {
            VideoPlaybackErrorOverlay(
                errorMessage = currentErrorMessage,
                sourcePage = currentSlide.sourceUrl,
                onOpenSourceUrl = onOpenSourceUrl,
                onRetry = {
                    if (isCurrentRarRolling) {
                        LocalZipStreamServer.resetRollingSessionIfFailed(currentRarToken)
                    }
                    state.playbackErrorMessage = null
                    exoPlayer.prepare()
                    exoPlayer.play()
                },
            )
        }

        VideoPlayerModalsHost(
            context = context,
            activity = activity,
            lifecycleOwner = lifecycleOwner,
            exoPlayer = exoPlayer,
            castScope = castScope,
            slides = slides,
            currentSlide = currentSlide,
            headersMap = headersMap,
            isInPiP = isInPiP,
            isStreaming = isStreaming,
            resumeMode = resumeMode,
            isCurrentRarRolling = isCurrentRarRolling,
            currentRarToken = currentRarToken,
            rollingProgress = rollingProgress,
            streamDataSaverEnabled = streamDataSaverEnabled,
            audioTracks = audioTracks,
            subtitleTracks = subtitleTracks,
            hasActiveSubtitle = hasActiveSubtitle,
            activeChapter = activeChapter,
            state = state,
            onPlaybackSnapshot = onPlaybackSnapshot,
            onNavigatingAway = onNavigatingAway,
        )
    }
}
