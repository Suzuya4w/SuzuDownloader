package com.suzu.downloader.ui.viewer

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.graphics.Rect
import android.media.AudioManager
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.util.Rational
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.StringRes
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.navigationBarsIgnoringVisibility
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.automirrored.filled.PlaylistPlay
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.Audiotrack
import androidx.compose.material.icons.filled.Bedtime
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.BrightnessMedium
import androidx.compose.material.icons.filled.Cast
import androidx.compose.material.icons.filled.CastConnected
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.FastForward
import androidx.compose.material.icons.filled.Forward10
import androidx.compose.material.icons.filled.Forward5
import androidx.compose.material.icons.filled.Forward30
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.FullscreenExit
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.Lyrics
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PictureInPictureAlt
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Repeat
import androidx.compose.material.icons.filled.RepeatOne
import androidx.compose.material.icons.filled.Replay
import androidx.compose.material.icons.filled.Replay10
import androidx.compose.material.icons.filled.Replay5
import androidx.compose.material.icons.filled.Replay30
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material.icons.outlined.AspectRatio
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Speed
import androidx.compose.material.icons.outlined.Subtitles
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.ui.text.input.KeyboardType
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.PlaybackException
import androidx.media3.common.Tracks
import androidx.media3.common.VideoSize
import androidx.media3.datasource.HttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.SeekParameters
import androidx.compose.foundation.horizontalScroll
import androidx.compose.material3.FilterChip
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.CaptionStyleCompat
import androidx.media3.ui.PlayerView
import com.suzu.downloader.data.preferences.SubtitleSizePreset
import com.suzu.downloader.data.preferences.SubtitleStylePreset
import com.suzu.downloader.service.AudioRepeatMode
import com.suzu.downloader.service.PlaybackService
import com.suzu.downloader.ui.components.AudioMixerBottomSheet
import com.suzu.downloader.ui.components.MiniIslandEqualizer
import com.suzu.downloader.ui.components.SleekMusicSeekBar
import com.suzu.downloader.ui.components.SleepTimerBottomSheet
import com.suzu.downloader.ui.components.TrackLyricsBottomSheet
import com.suzu.downloader.ui.components.formatSleepTimerCountdown
import com.suzu.downloader.ui.components.preventSheetBounceOnScroll
import com.suzu.downloader.ui.browser.BrowserActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.media3.common.MimeTypes
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.extractor.DefaultExtractorsFactory
import androidx.media3.extractor.ExtractorsFactory
import androidx.media3.extractor.mkv.MatroskaExtractor
import com.suzu.downloader.data.network.BoundNetworks
import com.suzu.downloader.data.network.DualNetworkBinder
import com.suzu.downloader.data.network.DualNetworkDataSourceFactory
import com.suzu.downloader.data.network.NetworkClientProvider
import com.suzu.downloader.data.preferences.UserPreferencesRepository
import com.suzu.downloader.data.preferences.VideoResumeMode
import com.suzu.downloader.data.repository.VideoPlaybackPositionRepository
import java.util.concurrent.atomic.AtomicLong
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.suzu.downloader.R
import com.suzu.downloader.downloader.DownloadFormatUtils
import com.suzu.downloader.sniffer.LocalLanMediaServer
import com.suzu.downloader.sniffer.RarRelayClient
import com.suzu.downloader.ui.components.FileInfoBottomSheet
import com.suzu.downloader.ui.components.PcCastPickerBottomSheet
import com.suzu.downloader.ui.components.PcCastRemoteOverlay
import com.suzu.downloader.ui.components.launchPlaylistCastToPc
import com.suzu.downloader.ui.components.rememberSynchronizedDiscAngle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale
import kotlin.math.roundToInt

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

    LaunchedEffect(isStreaming) {
        if (isStreaming) {
            val isDualEnabled = UserPreferencesRepository.isExperimentalDualNetworkSync(context)
            if (isDualEnabled) {
                val networks = DualNetworkBinder.acquireWifiAndCellular(context)
                if (networks != null) {
                    boundNetworks = networks
                    val cellularClient = NetworkClientProvider.buildBoundDownloadClient(networks.cellularNetwork)
                    dataSourceFactory?.attachCellularClient(cellularClient)
                    com.suzu.downloader.sniffer.LocalZipStreamServer.attachDualNetwork(
                        cellularClient = cellularClient,
                        bufferedDurationMs = bufferedDurationMs,
                    )
                }
            }
        }
    }

    DisposableEffect(boundNetworks) {
        onDispose {
            com.suzu.downloader.sniffer.LocalZipStreamServer.detachDualNetwork()
            try {
                boundNetworks?.cleanup?.invoke()
            } catch (_: Exception) {}
        }
    }

    if (isStreaming || (slides.size > 1 && slides.all { it.isVideo })) {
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
                .background(Color.Black),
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
            .background(Color.Black),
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
            // Image Slideshow (Carousel)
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
) {
    val context = LocalContext.current
    val configuration = LocalConfiguration.current
    val isLandscape = configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
    val activity = remember(context) { context.findActivity() }
    var isLandscapeVideo by remember { mutableStateOf(false) }

    val safeInitialIndex = initialIndex.coerceIn(0, (slides.size - 1).coerceAtLeast(0))
    var currentSlideIndex by remember { mutableIntStateOf(safeInitialIndex) }
    val currentSlide = slides.getOrElse(currentSlideIndex) { slides[0] }

    LaunchedEffect(currentSlideIndex) {
        onSlideChanged(currentSlide)
    }

    fun toggleFullscreenOrientation() {
        if (activity != null) {
            activity.requestedOrientation = if (isLandscape) {
                ActivityInfo.SCREEN_ORIENTATION_USER_PORTRAIT
            } else {
                ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            }
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
            activity?.window?.let { win ->
                val lp = win.attributes
                if (lp.screenBrightness >= 0f) {
                    lp.screenBrightness = android.view.WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
                    win.attributes = lp
                }
            }
        }
    }

    var isPlaying by remember { mutableStateOf(false) }
    var videoAspectRational by remember { mutableStateOf(Rational(16, 9)) }
    var videoSourceRect by remember { mutableStateOf<Rect?>(null) }
    var isBuffering by remember { mutableStateOf(true) }
    var hasRenderedFirstFrame by remember { mutableStateOf(false) }
    var currentPositionMs by remember { mutableLongStateOf(0L) }
    var durationMs by remember { mutableLongStateOf(0L) }
    var isControlsVisible by remember { mutableStateOf(true) }
    val controlsVisibleState = remember { MutableTransitionState(true) }
    LaunchedEffect(isControlsVisible) {
        controlsVisibleState.targetState = isControlsVisible
    }
    var isDraggingSlider by remember { mutableStateOf(false) }
    var sliderPositionMs by remember { mutableFloatStateOf(0f) }

    var aspectRatioMode by remember { mutableStateOf(VideoAspectRatio.FIT) }
    var playbackSpeed by remember { mutableFloatStateOf(1.0f) }
    var showSpeedDialog by remember { mutableStateOf(false) }
    var showDualBoostDialog by remember { mutableStateOf(false) }
    var showEpisodeListSheet by remember { mutableStateOf(false) }
    var showOverflowMenu by remember { mutableStateOf(false) }
    var showSkipDurationDialog by remember { mutableStateOf(false) }
    var showTracksSheet by remember { mutableStateOf(false) }
    var showAudioMixerSheet by remember { mutableStateOf(false) }
    var showCastSheet by remember { mutableStateOf(false) }
    var showSleepTimerSheet by remember { mutableStateOf(false) }
    var sleepTimerDeadlineElapsedMs by rememberSaveable { mutableStateOf<Long?>(null) }
    var sleepTimerRemainingMs by remember { mutableLongStateOf(0L) }
    var sleepTimerEndOfEpisode by rememberSaveable { mutableStateOf(false) }
    var isCastBusy by remember { mutableStateOf(false) }
    var activeCastRelay by remember { mutableStateOf<RarRelayClient.DiscoveredRelay?>(null) }
    var activeCastPlayerPref by remember { mutableStateOf(UserPreferencesRepository.getPcCastPlayerSync(context)) }
    var castStatus by remember { mutableStateOf<RarRelayClient.CastStatus?>(null) }
    var savedCastHostPort by rememberSaveable { mutableStateOf<String?>(null) }
    var savedCastId by rememberSaveable { mutableStateOf<String?>(null) }
    var castResumeSyncSeq by remember { mutableIntStateOf(0) }
    val castScope = rememberCoroutineScope()
    val streamVolume by remember { UserPreferencesRepository.observeStreamVolume(context) }.collectAsState()
    val musicVolume by remember { UserPreferencesRepository.observeMusicVolume(context) }.collectAsState()
    val backgroundMusicState by PlaybackService.playbackState.collectAsState()
    var currentTracks by remember { mutableStateOf(Tracks.EMPTY) }
    val unknownTrackLabel = stringResource(R.string.player_track_unknown)
    val audioTracks = remember(currentTracks, unknownTrackLabel) {
        PlayerTrackHelper.extractTrackOptions(currentTracks, C.TRACK_TYPE_AUDIO, unknownTrackLabel)
    }
    val subtitleTracks = remember(currentTracks, unknownTrackLabel) {
        PlayerTrackHelper.extractTrackOptions(currentTracks, C.TRACK_TYPE_TEXT, unknownTrackLabel)
    }
    val hasSelectableAudioTracks = audioTracks.size > 1
    val hasSubtitleTracks = subtitleTracks.isNotEmpty()
    val hasActiveSubtitle = subtitleTracks.any { it.isSelected }
    val externalSubtitles = remember { mutableStateMapOf<String, MediaItem.SubtitleConfiguration>() }

    var brightnessOverlay by remember { mutableStateOf<Int?>(null) }
    var brightnessOverlaySeq by remember { mutableIntStateOf(0) }
    var volumeOverlay by remember { mutableStateOf<Int?>(null) }
    var volumeOverlaySeq by remember { mutableIntStateOf(0) }
    var doubleTapSeekForwardSec by remember { mutableIntStateOf(0) }
    var doubleTapSeekForwardSeq by remember { mutableIntStateOf(0) }
    var doubleTapSeekBackwardSec by remember { mutableIntStateOf(0) }
    var doubleTapSeekBackwardSeq by remember { mutableIntStateOf(0) }
    var rarSeekNoticeMessage by remember { mutableStateOf<String?>(null) }
    var rarSeekNoticeSeq by remember { mutableIntStateOf(0) }
    var controlsInteractionSeq by remember { mutableIntStateOf(0) }
    var lastBurstSeekElapsedMs by remember { mutableLongStateOf(0L) }
    var lastBurstSeekTargetMs by remember { mutableLongStateOf(0L) }
    var dragStartX by remember { mutableFloatStateOf(0f) }
    var isDragInSystemEdgeZone by remember { mutableStateOf(false) }
    var volumeAccumulator by remember { mutableFloatStateOf(0f) }

    var videoScale by remember { mutableFloatStateOf(1f) }
    var videoOffset by remember { mutableStateOf(Offset.Zero) }

    val videoTransformState = rememberTransformableState { zoomChange, panChange, _ ->
        val newScale = (videoScale * zoomChange).coerceIn(1f, 4f)
        videoScale = newScale
        videoOffset = if (newScale > 1.05f) {
            val maxOffsetX = 800f * (newScale - 1f)
            val maxOffsetY = 800f * (newScale - 1f)
            Offset(
                x = (videoOffset.x + panChange.x).coerceIn(-maxOffsetX, maxOffsetX),
                y = (videoOffset.y + panChange.y).coerceIn(-maxOffsetY, maxOffsetY),
            )
        } else {
            Offset.Zero
        }
    }

    LaunchedEffect(currentSlide.mediaUri) {
        videoScale = 1f
        videoOffset = Offset.Zero
        doubleTapSeekForwardSec = 0
        doubleTapSeekBackwardSec = 0
        brightnessOverlay = null
        volumeOverlay = null
        lastBurstSeekElapsedMs = 0L
    }

    LaunchedEffect(brightnessOverlaySeq) {
        if (brightnessOverlaySeq > 0 && brightnessOverlay != null) {
            delay(1500L)
            brightnessOverlay = null
        }
    }

    LaunchedEffect(volumeOverlaySeq) {
        if (volumeOverlaySeq > 0 && volumeOverlay != null) {
            delay(1500L)
            volumeOverlay = null
        }
    }

    LaunchedEffect(doubleTapSeekForwardSeq) {
        if (doubleTapSeekForwardSeq > 0 && doubleTapSeekForwardSec > 0) {
            delay(800L)
            doubleTapSeekForwardSec = 0
        }
    }

    LaunchedEffect(doubleTapSeekBackwardSeq) {
        if (doubleTapSeekBackwardSeq > 0 && doubleTapSeekBackwardSec > 0) {
            delay(800L)
            doubleTapSeekBackwardSec = 0
        }
    }

    LaunchedEffect(rarSeekNoticeSeq) {
        if (rarSeekNoticeSeq > 0 && rarSeekNoticeMessage != null) {
            delay(2200L)
            rarSeekNoticeMessage = null
        }
    }

    var skipDurationMs by remember {
        mutableLongStateOf(UserPreferencesRepository.getPlayerSkipDurationMsSync(context))
    }
    val resumeMode = remember { UserPreferencesRepository.getVideoResumeModeSync(context) }
    val initialSavedResumePosMs = remember(slides, safeInitialIndex, isStreaming, initialPositionMs, resumeMode) {
        if (initialPositionMs <= 0L && resumeMode != VideoResumeMode.OFF && safeInitialIndex in slides.indices) {
            VideoPlaybackPositionRepository.getSavedPositionMs(context, slides[safeInitialIndex], isStreaming)
        } else {
            0L
        }
    }
    var resumePromptPosMs by remember { mutableStateOf<Long?>(null) }
    var autoResumedFromMs by remember { mutableStateOf<Long?>(null) }
    var autoNextCancelledForSlide by remember(currentSlideIndex, currentSlide.mediaUri) { mutableStateOf(false) }
    val skipSeconds = (skipDurationMs / 1000).toInt().coerceAtLeast(1)
    var playbackErrorMessage by remember { mutableStateOf<String?>(null) }
    var preferSoftwareDecoder by remember(slides) { mutableStateOf(false) }
    var resumeSlideIndexOnDecoderSwitch by remember(slides) { mutableIntStateOf(safeInitialIndex) }
    var resumePositionMsOnDecoderSwitch by remember(slides) { mutableLongStateOf(initialPositionMs.coerceAtLeast(0L)) }
    val rollingProgress by com.suzu.downloader.sniffer.LocalZipStreamServer.activeRollingProgress.collectAsState()
    val isCurrentRarRolling = currentSlide.mediaUri.contains("/rar-cache/")
    val currentRarToken = remember(currentSlide.mediaUri) {
        com.suzu.downloader.sniffer.LocalZipStreamServer.extractTokenFromLocalUri(currentSlide.mediaUri)
    }
    var subtitleStylePreset by remember {
        mutableStateOf(UserPreferencesRepository.getSubtitleStylePresetSync(context))
    }
    var subtitleSizePreset by remember {
        mutableStateOf(UserPreferencesRepository.getSubtitleSizePresetSync(context))
    }

    LaunchedEffect(currentRarToken, isCurrentRarRolling) {
        com.suzu.downloader.sniffer.LocalZipStreamServer.setActivePlaybackToken(
            if (isCurrentRarRolling) currentRarToken else null
        )
    }

    LaunchedEffect(rollingProgress, isCurrentRarRolling, currentRarToken) {
        val progress = rollingProgress
        val matchesCurrent = currentRarToken == null || progress?.token == currentRarToken
        val err = if (matchesCurrent) progress?.errorMessage else null
        if (isCurrentRarRolling && !err.isNullOrBlank() && playbackErrorMessage == null && err != "Dibatalkan") {
            playbackErrorMessage = err
            isBuffering = false
        }
    }

    val streamDataSaverEnabled = remember {
        UserPreferencesRepository.isStreamDataSaverEnabledSync(context)
    }
    val rarInstantStartMkvEnabled = remember {
        UserPreferencesRepository.isRarInstantStartMkvEnabledSync(context)
    }
    val unlockedRarSeekTokens = remember(slides) { mutableSetOf<String>() }

    val exoPlayer = remember(preferSoftwareDecoder, streamDataSaverEnabled, rarInstantStartMkvEnabled) {
        val loadControlBuilder = DefaultLoadControl.Builder()
        if (isStreaming && streamDataSaverEnabled) {
            loadControlBuilder
                .setBufferDurationsMs(
                    /* minBufferMs = */ 10_000,
                    /* maxBufferMs = */ 25_000,
                    /* bufferForPlaybackMs = */ 1_500,
                    /* bufferForPlaybackAfterRebufferMs = */ 3_000,
                )
                .setBackBuffer(
                    /* backBufferDurationMs = */ 10_000,
                    /* retainBackBufferFromKeyframe = */ true,
                )
        } else {
            loadControlBuilder.setBackBuffer(
                /* backBufferDurationMs = */ 30_000,
                /* retainBackBufferFromKeyframe = */ true,
            )
        }
        val loadControl = loadControlBuilder.build()
        val extensionMode = if (preferSoftwareDecoder) {
            androidx.media3.exoplayer.DefaultRenderersFactory.EXTENSION_RENDERER_MODE_PREFER
        } else {
            androidx.media3.exoplayer.DefaultRenderersFactory.EXTENSION_RENDERER_MODE_ON
        }
        val renderersFactory = io.github.anilbeesetti.nextlib.media3ext.ffdecoder.NextRenderersFactory(context)
            .setExtensionRendererMode(extensionMode)
            .setEnableDecoderFallback(true)
        val builder = ExoPlayer.Builder(context, renderersFactory)
            .setLoadControl(loadControl)
            .setSeekParameters(SeekParameters.CLOSEST_SYNC)
            .setSeekBackIncrementMs(skipDurationMs)
            .setSeekForwardIncrementMs(skipDurationMs)
        val safeSubtitleFactory = com.suzu.downloader.sniffer.SafeSubtitleParserFactory()
        if (isStreaming && dataSourceFactory != null) {
            val defaultExtractors = DefaultExtractorsFactory()
                .setSubtitleParserFactory(safeSubtitleFactory)
            val instantStartExtractors = DefaultExtractorsFactory()
                .setSubtitleParserFactory(safeSubtitleFactory)
                .setMatroskaExtractorFlags(MatroskaExtractor.FLAG_DISABLE_SEEK_FOR_CUES)
            val smartExtractorsFactory = object : ExtractorsFactory {
                override fun createExtractors() = defaultExtractors.createExtractors()
                override fun createExtractors(
                    uri: android.net.Uri,
                    responseHeaders: MutableMap<String, MutableList<String>>,
                ): Array<androidx.media3.extractor.Extractor> {
                    val uriStr = uri.toString()
                    val token = com.suzu.downloader.sniffer.LocalZipStreamServer.extractTokenFromLocalUri(uriStr)
                    val useInstantStart = rarInstantStartMkvEnabled &&
                        uriStr.contains("/rar-cache/") &&
                        (token == null || !com.suzu.downloader.sniffer.LocalZipStreamServer.isRollingSessionCompleted(token))
                    return if (useInstantStart) {
                        instantStartExtractors.createExtractors(uri, responseHeaders).map { ext ->
                            if (ext is MatroskaExtractor) {
                                com.suzu.downloader.sniffer.ProgressiveMkvExtractor(ext, token)
                            } else {
                                ext
                            }
                        }.toTypedArray()
                    } else {
                        defaultExtractors.createExtractors(uri, responseHeaders)
                    }
                }
            }
            val mediaSourceFactory = DefaultMediaSourceFactory(context, smartExtractorsFactory)
                .setSubtitleParserFactory(safeSubtitleFactory)
                .setDataSourceFactory(DefaultDataSource.Factory(context, dataSourceFactory))
            builder.setMediaSourceFactory(mediaSourceFactory)
        } else {
            val localSafeExtractors = DefaultExtractorsFactory()
                .setSubtitleParserFactory(safeSubtitleFactory)
            val localMediaSourceFactory = DefaultMediaSourceFactory(context, localSafeExtractors)
                .setSubtitleParserFactory(safeSubtitleFactory)
            builder.setMediaSourceFactory(localMediaSourceFactory)
        }
        val startIdx = if (preferSoftwareDecoder) resumeSlideIndexOnDecoderSwitch else safeInitialIndex
        val startPos = when {
            preferSoftwareDecoder -> resumePositionMsOnDecoderSwitch
            initialPositionMs > 0L -> initialPositionMs.coerceAtLeast(0L)
            resumeMode == VideoResumeMode.AUTO_RESUME && initialSavedResumePosMs > 0L -> initialSavedResumePosMs
            else -> 0L
        }
        builder.build().apply {
            volume = streamVolume
            setSeekParameters(SeekParameters.CLOSEST_SYNC)
            if (slides.isNotEmpty()) {
                val mediaItems = slides.map { s ->
                    PlayerTrackHelper.buildMediaItem(s, externalSubtitles[s.mediaUri])
                }
                setMediaItems(mediaItems, startIdx.coerceIn(0, slides.lastIndex), startPos)
                repeatMode = if (mediaItems.size > 1) Player.REPEAT_MODE_OFF else Player.REPEAT_MODE_ONE
            }
        }
    }

    val subtitlePickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { subUri ->
        if (subUri == null) return@rememberLauncherForActivityResult
        try {
            context.contentResolver.takePersistableUriPermission(subUri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        } catch (_: Exception) {}

        val displayName = PlayerTrackHelper.resolveDisplayName(context, subUri)
        val subConfig = PlayerTrackHelper.buildSubtitleConfiguration(
            uri = subUri,
            displayName = displayName,
            fallbackLabel = context.getString(R.string.player_subtitle_tracks_section),
        )
        externalSubtitles[currentSlide.mediaUri] = subConfig

        val idx = exoPlayer.currentMediaItemIndex.coerceIn(0, (slides.size - 1).coerceAtLeast(0))
        val resumePos = exoPlayer.currentPosition.coerceAtLeast(0L)
        val wasPlaying = exoPlayer.playWhenReady
        val updatedItems = slides.mapIndexed { i, s ->
            val sub = if (i == idx) subConfig else externalSubtitles[s.mediaUri]
            PlayerTrackHelper.buildMediaItem(s, sub)
        }
        exoPlayer.setMediaItems(updatedItems, idx, resumePos)
        exoPlayer.trackSelectionParameters = exoPlayer.trackSelectionParameters.buildUpon()
            .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
            .clearOverridesOfType(C.TRACK_TYPE_TEXT)
            .build()
        exoPlayer.prepare()
        exoPlayer.playWhenReady = wasPlaying
        showTracksSheet = false
    }

    var isBoostDisabledState by remember { mutableStateOf(false) }

        // Thread-Safe Buffer Tracking: update AtomicLong setiap 500ms dari Main Thread
    LaunchedEffect(exoPlayer) {
        while (true) {
            val buf = exoPlayer.totalBufferedDuration.coerceAtLeast(0L)
            bufferedDurationMs.set(buf)
            if (isBuffering && (exoPlayer.isPlaying || exoPlayer.playbackState == Player.STATE_READY)) {
                isBuffering = false
            }
            if (dataSourceFactory?.isBoostDisabled?.get() == true && !isBoostDisabledState) {
                isBoostDisabledState = true
            }
            delay(500)
        }
    }

    // Auto-unlock full Cues seeking begitu background buffering RAR mencapai 100% pada mode Instant-Start MKV
    // serta pemicu Maraton Pintar untuk menyiapkan episode berikutnya di background!
    LaunchedEffect(rollingProgress?.isCompleted, currentRarToken, isCurrentRarRolling, rarInstantStartMkvEnabled, currentSlideIndex, slides) {
        val tok = currentRarToken ?: return@LaunchedEffect
        val prog = rollingProgress
        val isDone = (prog != null && prog.token == tok && prog.isCompleted) ||
            com.suzu.downloader.sniffer.LocalZipStreamServer.isRollingSessionCompleted(tok)
        if (isCurrentRarRolling && isDone) {
            val nextSlideUri = slides.getOrNull(currentSlideIndex + 1)?.mediaUri
            if (nextSlideUri != null && nextSlideUri.contains("/rar-cache/")) {
                val nextTok = com.suzu.downloader.sniffer.LocalZipStreamServer.extractTokenFromLocalUri(nextSlideUri)
                com.suzu.downloader.sniffer.LocalZipStreamServer.triggerMarathonPreload(
                    nextToken = nextTok,
                    expectedActiveToken = tok,
                )
            }
        }
        if (isCurrentRarRolling &&
            rarInstantStartMkvEnabled &&
            isDone &&
            !exoPlayer.isCurrentMediaItemSeekable &&
            unlockedRarSeekTokens.add(tok)
        ) {
            val idx = exoPlayer.currentMediaItemIndex.coerceIn(0, (slides.size - 1).coerceAtLeast(0))
            val pos = exoPlayer.currentPosition.coerceAtLeast(0L)
            val wasPlaying = exoPlayer.playWhenReady
            val updatedItems = slides.map { s ->
                PlayerTrackHelper.buildMediaItem(s, externalSubtitles[s.mediaUri])
            }
            exoPlayer.setMediaItems(updatedItems, idx, pos)
            exoPlayer.prepare()
            exoPlayer.playWhenReady = wasPlaying
            rarSeekNoticeMessage = "Buffering RAR selesai 100% · Seek penuh aktif"
            rarSeekNoticeSeq++
        }
    }

    LaunchedEffect(forcePause) {
        if (forcePause) {
            exoPlayer.pause()
        }
    }

    var hasPrevious by remember { mutableStateOf(false) }
    var hasNext by remember { mutableStateOf(false) }

    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner, exoPlayer) {
        var rarTransientRetries = 0
        var lastRarRetryUri: String? = null
        val listener = object : Player.Listener {
            override fun onIsPlayingChanged(playing: Boolean) {
                isPlaying = playing
                if (playing) {
                    playbackErrorMessage = null
                    isBuffering = false
                    rarTransientRetries = 0
                } else if (exoPlayer.playbackState == Player.STATE_BUFFERING) {
                    isBuffering = true
                }
            }
            override fun onPlaybackStateChanged(state: Int) {
                isPlaying = exoPlayer.isPlaying
                isBuffering = !isPlaying && (state == Player.STATE_BUFFERING || (state == Player.STATE_IDLE && exoPlayer.playWhenReady))
                if (state == Player.STATE_READY) {
                    durationMs = exoPlayer.duration.coerceAtLeast(0L)
                    currentTracks = exoPlayer.currentTracks
                    playbackErrorMessage = null
                    isBuffering = false
                } else if (state == Player.STATE_ENDED) {
                    isBuffering = false
                    if (sleepTimerEndOfEpisode) {
                        sleepTimerEndOfEpisode = false
                        sleepTimerDeadlineElapsedMs = null
                        sleepTimerRemainingMs = 0L
                        exoPlayer.pause()
                        Toast.makeText(
                            context,
                            context.getString(R.string.sleep_timer_triggered),
                            Toast.LENGTH_SHORT,
                        ).show()
                    }
                }
                hasPrevious = exoPlayer.hasPreviousMediaItem()
                hasNext = exoPlayer.hasNextMediaItem()
            }
            override fun onTracksChanged(tracks: Tracks) {
                currentTracks = tracks
            }
            override fun onRenderedFirstFrame() {
                hasRenderedFirstFrame = true
                isBuffering = false
            }
            override fun onPlayerError(error: PlaybackException) {
                val activeUri = exoPlayer.currentMediaItem?.localConfiguration?.uri?.toString().orEmpty()
                val activeIsRar = activeUri.contains("/rar-cache/") || isCurrentRarRolling
                val activeToken = com.suzu.downloader.sniffer.LocalZipStreamServer.extractTokenFromLocalUri(activeUri)
                    ?: currentRarToken
                val rollingErr = if (activeIsRar) {
                    com.suzu.downloader.sniffer.LocalZipStreamServer.activeRollingProgress.value
                        ?.takeIf { activeToken == null || it.token == activeToken }
                        ?.errorMessage
                        ?.takeIf { it.isNotBlank() && it != "Dibatalkan" }
                } else null

                val isDecoderFailure = error.errorCode == PlaybackException.ERROR_CODE_DECODING_FAILED ||
                    error.errorCode == PlaybackException.ERROR_CODE_DECODER_INIT_FAILED
                if (rollingErr == null && isDecoderFailure && !preferSoftwareDecoder) {
                    resumeSlideIndexOnDecoderSwitch = exoPlayer.currentMediaItemIndex.coerceIn(0, (slides.size - 1).coerceAtLeast(0))
                    resumePositionMsOnDecoderSwitch = exoPlayer.currentPosition.coerceAtLeast(0L)
                    playbackErrorMessage = null
                    isBuffering = true
                    preferSoftwareDecoder = true
                    return
                }

                // Auto-recovery diam-diam untuk putus koneksi lokal/LAN sementara pada streaming RAR
                val isTransientLocalIo = activeIsRar && rollingErr == null && (
                    error.errorCode == PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED ||
                        error.errorCode == PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT ||
                        error.errorCode == PlaybackException.ERROR_CODE_IO_READ_POSITION_OUT_OF_RANGE ||
                        error.errorCode == PlaybackException.ERROR_CODE_IO_UNSPECIFIED
                    )
                if (lastRarRetryUri != activeUri) {
                    lastRarRetryUri = activeUri
                    rarTransientRetries = 0
                }
                if (isTransientLocalIo && rarTransientRetries < 2) {
                    rarTransientRetries++
                    val resumePos = exoPlayer.currentPosition.coerceAtLeast(0L)
                    com.suzu.downloader.sniffer.LocalZipStreamServer.resetRollingSessionIfFailed(activeToken)
                    playbackErrorMessage = null
                    isBuffering = true
                    if (resumePos > 0L && exoPlayer.isCurrentMediaItemSeekable) {
                        exoPlayer.seekTo(resumePos)
                    }
                    exoPlayer.prepare()
                    exoPlayer.play()
                    return
                }

                isBuffering = false
                val msg = error.message.orEmpty()
                val cause = error.cause

                val isHttpTokenError = error.errorCode == PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS
                    || (cause is HttpDataSource.InvalidResponseCodeException && (cause.responseCode == 403 || cause.responseCode == 410))
                    || msg.contains("403") || msg.contains("410")

                playbackErrorMessage = when {
                    rollingErr != null -> rollingErr
                    isHttpTokenError -> context.getString(R.string.player_error_token_expired)
                    else -> {
                        val detail = (cause?.localizedMessage ?: msg).take(140)
                        if (detail.isNotBlank()) {
                            "${context.getString(R.string.player_error_playback_failed)}\n(${error.errorCodeName}: $detail)"
                        } else {
                            context.getString(R.string.player_error_playback_failed)
                        }
                    }
                }
            }
            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                if (reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO && sleepTimerEndOfEpisode) {
                    sleepTimerEndOfEpisode = false
                    sleepTimerDeadlineElapsedMs = null
                    sleepTimerRemainingMs = 0L
                    exoPlayer.pause()
                    Toast.makeText(
                        context,
                        context.getString(R.string.sleep_timer_triggered),
                        Toast.LENGTH_SHORT,
                    ).show()
                }
                hasRenderedFirstFrame = false
                val state = exoPlayer.playbackState
                val playingNow = exoPlayer.isPlaying
                isPlaying = playingNow
                isBuffering = !playingNow && (state == Player.STATE_BUFFERING || (state == Player.STATE_IDLE && exoPlayer.playWhenReady))
                if (state == Player.STATE_READY) {
                    playbackErrorMessage = null
                }
                val newIndex = exoPlayer.currentMediaItemIndex
                if (newIndex in slides.indices) {
                    currentSlideIndex = newIndex
                    durationMs = exoPlayer.duration.coerceAtLeast(0L)
                }
                hasPrevious = exoPlayer.hasPreviousMediaItem()
                hasNext = exoPlayer.hasNextMediaItem()
            }
            override fun onVideoSizeChanged(videoSize: VideoSize) {
                if (videoSize.width > 0 && videoSize.height > 0) {
                    isLandscapeVideo = videoSize.width > videoSize.height
                    videoAspectRational = MediaViewerHelper.clampPiPRational(videoSize.width, videoSize.height)
                }
            }
        }
        exoPlayer.addListener(listener)
        exoPlayer.prepare()
        exoPlayer.playWhenReady = initialPlayWhenReady

        val observer = LifecycleEventObserver { _, event ->
            val isActivityInPiP = activity?.isInPictureInPictureMode == true || isInPiP
            if (event == Lifecycle.Event.ON_RESUME) {
                // Segera sinkronkan status Cast dari PC begitu layar HP dibuka kembali dari sleep
                if (activeCastRelay != null || !savedCastHostPort.isNullOrBlank()) {
                    castResumeSyncSeq += 1
                }
            }
            val isCastingNow = activeCastRelay != null
            val curPos = if (isCastingNow) {
                ((castStatus?.positionSec ?: 0.0) * 1000.0).toLong().coerceAtLeast(0L)
            } else {
                exoPlayer.currentPosition.coerceAtLeast(0L)
            }
            val curDur = if (isCastingNow) {
                ((castStatus?.durationSec ?: 0.0) * 1000.0).toLong().coerceAtLeast(0L)
            } else {
                exoPlayer.duration.coerceAtLeast(0L)
            }
            val activeIdx = if (isCastingNow) {
                currentSlideIndex.coerceIn(0, (slides.size - 1).coerceAtLeast(0))
            } else {
                exoPlayer.currentMediaItemIndex.coerceIn(0, (slides.size - 1).coerceAtLeast(0))
            }
            onPlaybackSnapshot(activeIdx, curPos)
            if ((event == Lifecycle.Event.ON_PAUSE || event == Lifecycle.Event.ON_STOP) &&
                resumeMode != VideoResumeMode.OFF && curDur > 0L
            ) {
                slides.getOrNull(activeIdx)?.let { activeSlide ->
                    VideoPlaybackPositionRepository.recordPosition(context, activeSlide, isStreaming, curPos, curDur)
                }
            }
            if (event == Lifecycle.Event.ON_STOP && !isActivityInPiP) {
                exoPlayer.pause()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)

        onDispose {
            if (resumeMode != VideoResumeMode.OFF) {
                val curPos = exoPlayer.currentPosition.coerceAtLeast(0L)
                val curDur = exoPlayer.duration.coerceAtLeast(0L)
                val activeIdx = exoPlayer.currentMediaItemIndex.coerceIn(0, (slides.size - 1).coerceAtLeast(0))
                if (curDur > 0L) {
                    slides.getOrNull(activeIdx)?.let { activeSlide ->
                        VideoPlaybackPositionRepository.recordPosition(context, activeSlide, isStreaming, curPos, curDur)
                    }
                }
            }
            lifecycleOwner.lifecycle.removeObserver(observer)
            exoPlayer.removeListener(listener)
            exoPlayer.release()
        }
    }

    // Sinkronkan konfigurasi PiP (termasuk autoEnterEnabled Android 12+ & sourceRectHint)
    LaunchedEffect(isPlaying, currentSlide.isVideo, isStreaming, videoAspectRational, videoSourceRect, isInPiP) {
        val allowAutoPiP = (currentSlide.isVideo || isStreaming) && isPlaying && !isInPiP
        onPiPConfigChanged(allowAutoPiP, videoAspectRational, videoSourceRect)
    }

    // Jadwalkan pembersihan cache RAR dengan grace period 3 menit saat user keluar dari VideoPlayerSlide
    // agar jika tidak sengaja ter-close lalu dibuka ulang, progres buffering tidak mengulang dari 0%.
    DisposableEffect(Unit) {
        com.suzu.downloader.sniffer.LocalZipStreamServer.cancelDeferredRollingCleanup()
        onDispose {
            onPiPConfigChanged(false, Rational(16, 9), null)
            com.suzu.downloader.sniffer.LocalZipStreamServer.scheduleDeferredRollingCleanup()
        }
    }

    // Pastikan playback ikut terjeda jika PiP ditutup dari layar Home meski urutan callback OS berbeda
    LaunchedEffect(isInPiP, lifecycleOwner) {
        if (!isInPiP && !lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) {
            exoPlayer.pause()
        }
    }

    // Pemulihan otomatis jika frame pertama tertahan di 00:00 (misal offset PTS awal / keyframe gap)
    LaunchedEffect(exoPlayer, currentSlideIndex, isBuffering, hasRenderedFirstFrame, playbackErrorMessage) {
        if (!isBuffering && !hasRenderedFirstFrame && playbackErrorMessage == null &&
            exoPlayer.playbackState == Player.STATE_READY && exoPlayer.playWhenReady
        ) {
            delay(900)
            if (exoPlayer.playbackState == Player.STATE_READY && exoPlayer.playWhenReady &&
                !hasRenderedFirstFrame && exoPlayer.currentPosition <= 50L
            ) {
                exoPlayer.setSeekParameters(SeekParameters.NEXT_SYNC)
                exoPlayer.seekTo(1L)
                exoPlayer.play()
                delay(500)
                exoPlayer.setSeekParameters(SeekParameters.CLOSEST_SYNC)
            }
        }
    }

    val showRarSeekBufferingNotice: (Long) -> Unit = { maxAvailMs ->
        val prog = rollingProgress
        val relayTag = if (prog?.isPcRelay == true) " (PC)" else ""
        val pctPart = if (prog != null && prog.totalBytes > 0L && prog.writtenBytes > 0L) {
            val pct = ((prog.writtenBytes * 100L) / prog.totalBytes).coerceIn(0L, 99L)
            " $pct%"
        } else {
            ""
        }
        rarSeekNoticeMessage = if (maxAvailMs > 0L) {
            "Buffering RAR$relayTag$pctPart · skip tersedia s/d ${DownloadFormatUtils.formatDuration(maxAvailMs)}"
        } else {
            "Buffering RAR$relayTag$pctPart · tunggu progres bertambah untuk skip"
        }
        rarSeekNoticeSeq++
    }

    // Pengaman seek saat buffering RAR belum 100%:
    // 1. Jika stream benar-benar Unseekable (!isCurrentMediaItemSeekable), JANGAN pernah memanggil
    //    exoPlayer.seekTo() karena Media3 ProgressiveMediaPeriod.seekToUs() langsung memaksa
    //    positionUs = 0L (mental kembali ke 00:00).
    // 2. Jika ProgressiveClusterSeekMap aktif (isCurrentMediaItemSeekable == true), izinkan skip
    //    maju/mundur bebas hingga batas waktu Cluster MKV yang sudah terekstrak di disk/PC Relay!
    val safeSeekTo: (Long, SeekParameters) -> Boolean = { requestedPosMs, seekParams ->
        val clampedReq = requestedPosMs.coerceAtLeast(0L)
        val isRollingDone = !isCurrentRarRolling ||
            com.suzu.downloader.sniffer.LocalZipStreamServer.isRollingSessionCompleted(currentRarToken) ||
            (rollingProgress?.token == currentRarToken && rollingProgress?.isCompleted == true)

        if (isCurrentRarRolling && !isRollingDone) {
            val curPos = exoPlayer.currentPosition.coerceAtLeast(0L)
            if (!exoPlayer.isCurrentMediaItemSeekable) {
                showRarSeekBufferingNotice(-1L)
                lastBurstSeekElapsedMs = 0L
                currentPositionMs = curPos
                false
            } else {
                val maxIndexedMs = com.suzu.downloader.sniffer.LocalZipStreamServer.getMaxIndexedTimeMs(currentRarToken)
                val bufPos = exoPlayer.bufferedPosition.coerceAtLeast(curPos)
                val maxSafeForward = if (maxIndexedMs > 0L) {
                    maxOf(bufPos, (maxIndexedMs - 2_000L).coerceAtLeast(0L))
                } else {
                    (bufPos - 2_000L).coerceAtLeast(curPos)
                }

                if (clampedReq > maxSafeForward) {
                    showRarSeekBufferingNotice(if (maxIndexedMs > 0L) maxIndexedMs else -1L)
                    lastBurstSeekElapsedMs = 0L
                    if (maxIndexedMs > 0L && maxSafeForward > curPos + 2_000L) {
                        exoPlayer.setSeekParameters(seekParams)
                        exoPlayer.seekTo(maxSafeForward)
                        currentPositionMs = maxSafeForward
                        true
                    } else {
                        currentPositionMs = curPos
                        false
                    }
                } else if (maxIndexedMs <= 0L && clampedReq < curPos) {
                    // Belum ada cluster terindeks (detik pertama): hindari seek mundur melampaui back-buffer
                    val backWindowMs = if (streamDataSaverEnabled) 8_000L else 25_000L
                    val safeMinBackward = (curPos - backWindowMs).coerceAtLeast(0L)
                    if (clampedReq < safeMinBackward) {
                        showRarSeekBufferingNotice(-1L)
                        lastBurstSeekElapsedMs = 0L
                        currentPositionMs = curPos
                        false
                    } else {
                        exoPlayer.setSeekParameters(seekParams)
                        exoPlayer.seekTo(clampedReq)
                        currentPositionMs = clampedReq
                        true
                    }
                } else {
                    exoPlayer.setSeekParameters(seekParams)
                    exoPlayer.seekTo(clampedReq)
                    currentPositionMs = clampedReq
                    true
                }
            }
        } else {
            exoPlayer.setSeekParameters(seekParams)
            exoPlayer.seekTo(clampedReq)
            currentPositionMs = clampedReq
            true
        }
    }

    val seekByDelta: (Long) -> Boolean = { deltaMs ->
        val nowElapsed = android.os.SystemClock.elapsedRealtime()
        val maxPos = if (durationMs > 0) durationMs else exoPlayer.duration
        val basePos = if (nowElapsed - lastBurstSeekElapsedMs <= 900L) {
            lastBurstSeekTargetMs
        } else {
            exoPlayer.currentPosition
        }
        val rawTarget = basePos + deltaMs
        val targetPos = if (deltaMs < 0L) {
            rawTarget.coerceAtLeast(0L)
        } else if (maxPos > 0L) {
            rawTarget.coerceAtMost(maxPos)
        } else {
            rawTarget.coerceAtLeast(0L)
        }
        lastBurstSeekElapsedMs = nowElapsed
        lastBurstSeekTargetMs = targetPos
        safeSeekTo(targetPos, SeekParameters.EXACT)
    }

    LaunchedEffect(exoPlayer, streamVolume) {
        exoPlayer.volume = streamVolume
    }

    val hasOpenPlayerModal = showSpeedDialog ||
        showDualBoostDialog ||
        showEpisodeListSheet ||
        showOverflowMenu ||
        showSkipDurationDialog ||
        showTracksSheet ||
        showAudioMixerSheet ||
        showSleepTimerSheet ||
        showCastSheet ||
        activeCastRelay != null

    LaunchedEffect(sleepTimerDeadlineElapsedMs, activeCastRelay) {
        val deadline = sleepTimerDeadlineElapsedMs ?: run {
            sleepTimerRemainingMs = 0L
            return@LaunchedEffect
        }
        while (true) {
            val rem = (deadline - android.os.SystemClock.elapsedRealtime()).coerceAtLeast(0L)
            sleepTimerRemainingMs = rem
            if (rem <= 0L) {
                sleepTimerDeadlineElapsedMs = null
                sleepTimerEndOfEpisode = false
                val relay = activeCastRelay
                if (relay != null) {
                    val updated = withContext(Dispatchers.IO) {
                        RarRelayClient.sendPcCastCommand(relay, "pause")
                    }
                    if (updated != null) castStatus = updated
                } else {
                    val baseVol = streamVolume
                    if (exoPlayer.isPlaying && baseVol > 0.05f) {
                        for (step in 8 downTo 1) {
                            exoPlayer.volume = baseVol * (step.toFloat() / 8f)
                            delay(200L)
                        }
                    }
                    exoPlayer.pause()
                    exoPlayer.volume = baseVol
                }
                Toast.makeText(
                    context,
                    context.getString(R.string.sleep_timer_triggered),
                    Toast.LENGTH_SHORT,
                ).show()
                break
            }
            delay(minOf(1000L, rem))
        }
    }

    fun startCastForSlide(
        relay: RarRelayClient.DiscoveredRelay,
        pref: com.suzu.downloader.data.preferences.PcCastPlayerPreference,
        targetIndex: Int,
        startPosMs: Long,
    ) {
        exoPlayer.pause()
        isCastBusy = true
        castScope.launch {
            val outcome = launchPlaylistCastToPc(
                context = context,
                relay = relay,
                slides = slides,
                initialIndex = targetIndex,
                headersMap = headersMap,
                positionMs = startPosMs,
                playerPref = pref,
            )
            isCastBusy = false
            if (outcome.status != null && outcome.status.active && outcome.errorMessage == null) {
                activeCastRelay = outcome.relay
                activeCastPlayerPref = pref
                castStatus = outcome.status
                savedCastHostPort = outcome.relay.addressLabel
                savedCastId = outcome.status.castId.takeIf { it.isNotBlank() }
            } else {
                Toast.makeText(
                    context,
                    outcome.errorMessage ?: context.getString(R.string.cast_pc_start_failed),
                    Toast.LENGTH_SHORT,
                ).show()
            }
        }
    }

    fun persistCastProgressToPhone(polled: RarRelayClient.CastStatus) {
        val targetIdx = if (polled.totalItems == slides.size && polled.currentIndex in slides.indices) {
            polled.currentIndex
        } else {
            currentSlideIndex.coerceIn(0, slides.lastIndex)
        }
        val posMs = (polled.positionSec * 1000.0).toLong().coerceAtLeast(0L)
        val durMs = (polled.durationSec * 1000.0).toLong().coerceAtLeast(0L)
        if (targetIdx != currentSlideIndex) {
            currentSlideIndex = targetIdx
        }
        onPlaybackSnapshot(targetIdx, posMs)
        if (resumeMode != VideoResumeMode.OFF && durMs > 0L) {
            slides.getOrNull(targetIdx)?.let { slide ->
                VideoPlaybackPositionRepository.recordPosition(context, slide, isStreaming, posMs, durMs)
            }
        }
    }

    fun applyCastEndedOnPhone(polled: RarRelayClient.CastStatus) {
        val resumeMs = (polled.positionSec * 1000.0).toLong().coerceAtLeast(0L)
        val targetIdx = if (polled.totalItems == slides.size && polled.currentIndex in slides.indices) {
            polled.currentIndex
        } else {
            currentSlideIndex.coerceIn(0, slides.lastIndex)
        }
        persistCastProgressToPhone(polled)
        activeCastRelay = null
        castStatus = null
        savedCastHostPort = null
        savedCastId = null
        currentSlideIndex = targetIdx
        if (exoPlayer.currentMediaItemIndex != targetIdx) {
            exoPlayer.seekTo(targetIdx, resumeMs)
        } else if (resumeMs > 0L) {
            safeSeekTo(resumeMs, SeekParameters.EXACT)
        }
    }

    fun stopActiveCast(resumeOnPhone: Boolean) {
        val relay = activeCastRelay
        val fallbackPosSec = castStatus?.positionSec ?: (currentPositionMs / 1000.0)
        val fallbackIdx = castStatus?.let { st ->
            if (st.totalItems == slides.size && st.currentIndex in slides.indices) st.currentIndex else currentSlideIndex
        } ?: currentSlideIndex
        activeCastRelay = null
        castStatus = null
        savedCastHostPort = null
        savedCastId = null
        castScope.launch {
            val finalStatus = withContext(Dispatchers.IO) {
                val res = relay?.let { RarRelayClient.stopPcCast(it) }
                LocalLanMediaServer.stop()
                res
            }
            if (finalStatus != null) {
                persistCastProgressToPhone(finalStatus)
            }
            if (resumeOnPhone) {
                val resumeSec = finalStatus?.positionSec?.takeIf { it > 0.5 } ?: fallbackPosSec
                val targetMs = (resumeSec * 1000.0).toLong().coerceAtLeast(0L)
                val targetIdx = if (finalStatus != null &&
                    finalStatus.totalItems == slides.size &&
                    finalStatus.currentIndex in slides.indices
                ) {
                    finalStatus.currentIndex
                } else {
                    fallbackIdx.coerceIn(0, slides.lastIndex)
                }
                currentSlideIndex = targetIdx
                if (exoPlayer.currentMediaItemIndex != targetIdx) {
                    exoPlayer.seekTo(targetIdx, targetMs)
                } else if (targetMs > 0L) {
                    safeSeekTo(targetMs, SeekParameters.EXACT)
                }
                exoPlayer.play()
            }
        }
    }

    // Sinkronisasi instan begitu HP bangun dari sleep (ON_RESUME) atau jika Activity dibuat ulang oleh OS
    LaunchedEffect(castResumeSyncSeq) {
        val knownHostPort = activeCastRelay?.addressLabel ?: savedCastHostPort ?: return@LaunchedEffect
        val parsed = RarRelayClient.parseHostAndPort(knownHostPort) ?: return@LaunchedEffect
        val retryDelays = longArrayOf(0L, 800L, 1800L)
        for (waitMs in retryDelays) {
            if (waitMs > 0L) delay(waitMs)
            val relay = activeCastRelay ?: withContext(Dispatchers.IO) {
                RarRelayClient.pingRelay(parsed.first, parsed.second, timeoutMs = 1500)
            } ?: continue
            val polled = withContext(Dispatchers.IO) { RarRelayClient.getPcCastStatus(relay) } ?: continue
            val matchesThisPlaylist = polled.totalItems == slides.size &&
                polled.currentIndex in slides.indices &&
                (savedCastId.isNullOrBlank() || polled.castId == savedCastId || slides[polled.currentIndex].fileName == polled.title)
            if (polled.active && (activeCastRelay != null || matchesThisPlaylist)) {
                activeCastRelay = relay
                castStatus = polled
                if (polled.castId.isNotBlank()) savedCastId = polled.castId
                persistCastProgressToPhone(polled)
                break
            } else if (!polled.active && (activeCastRelay != null || matchesThisPlaylist)) {
                withContext(Dispatchers.IO) { LocalLanMediaServer.stop() }
                applyCastEndedOnPhone(polled)
                break
            }
            break
        }
    }

    LaunchedEffect(activeCastRelay) {
        val relay = activeCastRelay ?: return@LaunchedEffect
        var observedActiveOnce = castStatus?.active == true
        var lastPersistCastMs = 0L
        while (activeCastRelay == relay) {
            delay(1000L)
            val polled = withContext(Dispatchers.IO) { RarRelayClient.getPcCastStatus(relay) }
            if (polled != null) {
                if (polled.active) {
                    observedActiveOnce = true
                    castStatus = polled
                    if (polled.castId.isNotBlank()) savedCastId = polled.castId
                    val idxChanged = polled.totalItems == slides.size &&
                        polled.currentIndex in slides.indices &&
                        polled.currentIndex != currentSlideIndex
                    if (sleepTimerEndOfEpisode && (polled.ended || (idxChanged && polled.currentIndex == currentSlideIndex + 1))) {
                        sleepTimerEndOfEpisode = false
                        sleepTimerDeadlineElapsedMs = null
                        sleepTimerRemainingMs = 0L
                        val pausedStatus = withContext(Dispatchers.IO) {
                            RarRelayClient.sendPcCastCommand(relay, "pause")
                        }
                        if (pausedStatus != null) castStatus = pausedStatus
                        Toast.makeText(
                            context,
                            context.getString(R.string.sleep_timer_triggered),
                            Toast.LENGTH_SHORT,
                        ).show()
                    }
                    val nowEl = android.os.SystemClock.elapsedRealtime()
                    if (idxChanged || nowEl - lastPersistCastMs >= 5000L) {
                        lastPersistCastMs = nowEl
                        persistCastProgressToPhone(polled)
                    }
                } else if (observedActiveOnce) {
                    // Pemutar di PC ditutup oleh pengguna: kembali ke pemutar HP di episode & posisi terakhir
                    withContext(Dispatchers.IO) { LocalLanMediaServer.stop() }
                    applyCastEndedOnPhone(polled)
                    break
                }
            }
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            // Jangan hentikan Cast di PC apabila Activity hanya sedang dibuat ulang sementara oleh sistem
            if (activity?.isChangingConfigurations == true) return@onDispose
            val relay = activeCastRelay
            kotlinx.coroutines.CoroutineScope(Dispatchers.IO).launch {
                if (relay != null) {
                    try {
                        RarRelayClient.stopPcCast(relay)
                    } catch (_: Exception) {}
                }
                LocalLanMediaServer.stop()
            }
        }
    }

    LaunchedEffect(
        isControlsVisible,
        controlsInteractionSeq,
        isPlaying,
        isBuffering,
        isDraggingSlider,
        isInPiP,
        hasOpenPlayerModal,
    ) {
        if (isControlsVisible && isPlaying && !isBuffering && !isDraggingSlider && !isInPiP && !hasOpenPlayerModal) {
            delay(3500L)
            isControlsVisible = false
        }
    }

    LaunchedEffect(currentSlide.mediaUri, isStreaming, resumeMode, initialPositionMs) {
        exoPlayer.pauseAtEndOfMediaItems = false
        resumePromptPosMs = null
        autoResumedFromMs = null
        if (initialPositionMs > 0L || resumeMode == VideoResumeMode.OFF) return@LaunchedEffect

        val saved = VideoPlaybackPositionRepository.getSavedPositionMs(context, currentSlide, isStreaming)
        if (saved <= 0L) return@LaunchedEffect

        if (resumeMode == VideoResumeMode.ASK_PILL) {
            resumePromptPosMs = saved
            delay(6500L)
            resumePromptPosMs = null
        } else if (resumeMode == VideoResumeMode.AUTO_RESUME) {
            if (currentSlideIndex != safeInitialIndex && exoPlayer.currentPosition < 4_000L && exoPlayer.isCurrentMediaItemSeekable) {
                exoPlayer.setSeekParameters(SeekParameters.CLOSEST_SYNC)
                exoPlayer.seekTo(saved)
            }
            autoResumedFromMs = saved
            delay(5000L)
            autoResumedFromMs = null
        }
    }

    LaunchedEffect(isPlaying, isDraggingSlider) {
        var lastPersistElapsedMs = 0L
        while (isPlaying && !isDraggingSlider) {
            val pos = exoPlayer.currentPosition.coerceAtLeast(0L)
            currentPositionMs = pos
            onPlaybackSnapshot(currentSlideIndex, pos)
            if (durationMs <= 0L && exoPlayer.duration > 0) {
                durationMs = exoPlayer.duration
            }
            val nowElapsed = android.os.SystemClock.elapsedRealtime()
            val effectiveDur = if (durationMs > 0L) durationMs else exoPlayer.duration
            if (resumeMode != VideoResumeMode.OFF &&
                effectiveDur > 0L &&
                nowElapsed - lastPersistElapsedMs >= 5000L
            ) {
                lastPersistElapsedMs = nowElapsed
                VideoPlaybackPositionRepository.recordPosition(context, currentSlide, isStreaming, pos, effectiveDur)
            }
            delay(250)
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .clipToBounds(),
        contentAlignment = Alignment.Center,
    ) {
        AndroidView(
            modifier = Modifier
                .fillMaxSize()
                .onGloballyPositioned { coords ->
                    if (!isInPiP) {
                        val b = coords.boundsInWindow()
                        val w = (b.right - b.left).roundToInt()
                        val h = (b.bottom - b.top).roundToInt()
                        if (w > 0 && h > 0) {
                            videoSourceRect = Rect(
                                b.left.roundToInt(),
                                b.top.roundToInt(),
                                b.right.roundToInt(),
                                b.bottom.roundToInt(),
                            )
                        }
                    }
                }
                .graphicsLayer(
                    scaleX = videoScale,
                    scaleY = videoScale,
                    translationX = videoOffset.x,
                    translationY = videoOffset.y,
                ),
            factory = { ctx ->
                PlayerView(ctx).apply {
                    useController = false
                    resizeMode = aspectRatioMode.resizeMode
                    player = exoPlayer
                    applyPlayerSubtitleAppearance(this, subtitleStylePreset, subtitleSizePreset)
                }
            },
            update = { pv ->
                pv.player = exoPlayer
                pv.resizeMode = aspectRatioMode.resizeMode
                applyPlayerSubtitleAppearance(pv, subtitleStylePreset, subtitleSizePreset)
            },
        )

        if (!currentSlide.isVideo) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier.padding(horizontal = 32.dp),
            ) {
                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.25f),
                    modifier = Modifier.size(110.dp),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Default.Audiotrack,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(54.dp),
                        )
                    }
                }
                Spacer(modifier = Modifier.height(14.dp))
                Text(
                    text = currentSlide.fileName,
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                    color = Color.White,
                    textAlign = TextAlign.Center,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }

        // Gesture detector overlay
        Box(
            modifier = Modifier
                .fillMaxSize()
                .transformable(
                    state = videoTransformState,
                    canPan = { videoScale > 1.05f },
                )
                .pointerInput(isInPiP, videoScale) {
                    if (isInPiP) return@pointerInput
                    detectTapGestures(
                        onTap = {
                            isControlsVisible = !isControlsVisible
                            if (isControlsVisible) {
                                controlsInteractionSeq++
                            }
                        },
                        onDoubleTap = { offset ->
                            if (videoScale > 1.05f) {
                                videoScale = 1f
                                videoOffset = Offset.Zero
                            } else {
                                val isLeft = offset.x < size.width / 2
                                val stepSec = (skipDurationMs / 1000L).toInt().coerceAtLeast(1)
                                if (isLeft) {
                                    if (seekByDelta(-skipDurationMs)) {
                                        doubleTapSeekForwardSec = 0
                                        doubleTapSeekBackwardSec += stepSec
                                        doubleTapSeekBackwardSeq++
                                    }
                                } else {
                                    if (seekByDelta(skipDurationMs)) {
                                        doubleTapSeekBackwardSec = 0
                                        doubleTapSeekForwardSec += stepSec
                                        doubleTapSeekForwardSeq++
                                    }
                                }
                                if (isControlsVisible) {
                                    controlsInteractionSeq++
                                }
                            }
                        }
                    )
                }
                .pointerInput(isInPiP, videoScale) {
                    if (isInPiP || videoScale > 1.05f) return@pointerInput
                    val edgeExclusionPx = 56.dp.toPx()
                    detectVerticalDragGestures(
                        onDragStart = { offset ->
                            dragStartX = offset.x
                            volumeAccumulator = 0f
                            // Abaikan drag yang dimulai di tepi atas/bawah agar tidak bentrok dengan gestur sistem
                            isDragInSystemEdgeZone =
                                offset.y < edgeExclusionPx || offset.y > (size.height - edgeExclusionPx)
                        },
                        onDragEnd = {
                            volumeAccumulator = 0f
                            isDragInSystemEdgeZone = false
                        },
                        onDragCancel = {
                            volumeAccumulator = 0f
                            isDragInSystemEdgeZone = false
                        },
                        onVerticalDrag = { change, dragAmount ->
                            if (isDragInSystemEdgeZone) return@detectVerticalDragGestures
                            change.consume()
                            val isLeft = dragStartX < size.width / 2
                            if (isLeft) {
                                val window = activity?.window
                                if (window != null) {
                                    val lp = window.attributes
                                    val currentB = if (lp.screenBrightness < 0f) {
                                        readSystemBrightnessNormalized(context)
                                    } else {
                                        lp.screenBrightness
                                    }
                                    // Damping factor 0.65f: membutuhkan sapuan jari yang terukur dan tidak licin
                                    val delta = (-dragAmount / size.height.toFloat()) * 0.65f
                                    val newB = (currentB + delta).coerceIn(0.01f, 1.0f)
                                    lp.screenBrightness = newB
                                    window.attributes = lp
                                    volumeOverlay = null
                                    brightnessOverlay = (newB * 100).toInt()
                                    brightnessOverlaySeq++
                                }
                            } else {
                                val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
                                if (audioManager != null) {
                                    val maxV = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
                                    val currentV = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC)
                                    volumeAccumulator += -dragAmount
                                    // Ambang batas akumulasi: membutuhkan pergeseran ~30-60px per tingkat volume
                                    val stepThreshold = (size.height / (maxOf(maxV, 1) * 1.6f)).coerceIn(28f, 70f)
                                    var updatedV = currentV
                                    while (volumeAccumulator >= stepThreshold) {
                                        volumeAccumulator -= stepThreshold
                                        updatedV = (updatedV + 1).coerceAtMost(maxV)
                                    }
                                    while (volumeAccumulator <= -stepThreshold) {
                                        volumeAccumulator += stepThreshold
                                        updatedV = (updatedV - 1).coerceAtLeast(0)
                                    }
                                    if (updatedV != currentV) {
                                        audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, updatedV, 0)
                                    }
                                    brightnessOverlay = null
                                    volumeOverlay = (updatedV * 100 / maxOf(maxV, 1))
                                    volumeOverlaySeq++
                                }
                            }
                        }
                    )
                }
        )

        // Brightness indicator overlay
        if (brightnessOverlay != null && !isInPiP) {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = Color.Black.copy(alpha = 0.75f),
                modifier = Modifier.align(Alignment.Center)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp)
                ) {
                    Icon(
                        imageVector = Icons.Filled.BrightnessMedium,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(24.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = stringResource(R.string.player_brightness, brightnessOverlay!!),
                        color = Color.White,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }
        }

        // Volume indicator overlay
        if (volumeOverlay != null && !isInPiP) {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = Color.Black.copy(alpha = 0.75f),
                modifier = Modifier.align(Alignment.Center)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp)
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.VolumeUp,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(24.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = stringResource(R.string.player_volume, volumeOverlay!!),
                        color = Color.White,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }
        }

        // Double Tap Feedback Left
        if (doubleTapSeekBackwardSec > 0 && !isInPiP) {
            Box(
                modifier = Modifier
                    .fillMaxWidth(0.4f)
                    .fillMaxSize(0.6f)
                    .align(Alignment.CenterStart)
                    .clip(CircleShape)
                    .background(Color.White.copy(alpha = 0.15f)),
                contentAlignment = Alignment.Center
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    SkipSeekIcon(
                        seconds = skipSeconds,
                        isForward = false,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(36.dp),
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("-${doubleTapSeekBackwardSec}s", color = Color.White, fontWeight = FontWeight.Bold)
                }
            }
        }

        // Double Tap Feedback Right
        if (doubleTapSeekForwardSec > 0 && !isInPiP) {
            Box(
                modifier = Modifier
                    .fillMaxWidth(0.4f)
                    .fillMaxSize(0.6f)
                    .align(Alignment.CenterEnd)
                    .clip(CircleShape)
                    .background(Color.White.copy(alpha = 0.15f)),
                contentAlignment = Alignment.Center
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("+${doubleTapSeekForwardSec}s", color = Color.White, fontWeight = FontWeight.Bold)
                    Spacer(modifier = Modifier.width(4.dp))
                    SkipSeekIcon(
                        seconds = skipSeconds,
                        isForward = true,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(36.dp),
                    )
                }
            }
        }

        // Indikator progres background RAR (tetap terlihat saat menonton dengan kontrol tersembunyi,
        // dan otomatis hilang begitu mencapai 100%!)
        val liveRarProg = rollingProgress?.takeIf { p ->
            isCurrentRarRolling &&
                playbackErrorMessage == null &&
                (currentRarToken == null || p.token == currentRarToken) &&
                !p.isCompleted &&
                !com.suzu.downloader.sniffer.LocalZipStreamServer.isRollingSessionCompleted(currentRarToken)
        }
        val liveRarFraction = if (liveRarProg != null && liveRarProg.totalBytes > 0L) {
            (liveRarProg.writtenBytes.toFloat() / liveRarProg.totalBytes.toFloat()).coerceIn(0f, 1f)
        } else {
            0f
        }
        val liveRarPct = if (liveRarProg != null && liveRarProg.totalBytes > 0L) {
            ((liveRarProg.writtenBytes * 100L) / liveRarProg.totalBytes).coerceIn(0L, 99L)
        } else {
            0L
        }
        val liveRarRelayTag = if (liveRarProg?.isPcRelay == true) " (PC)" else ""

        if (liveRarProg != null && !isBuffering && !isInPiP && !controlsVisibleState.targetState) {
            Surface(
                shape = RoundedCornerShape(50),
                color = Color.Black.copy(alpha = 0.58f),
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .windowInsetsPadding(
                        WindowInsets.displayCutout.only(
                            WindowInsetsSides.Top + WindowInsetsSides.End
                        )
                    )
                    .padding(top = 14.dp, end = 14.dp),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    if (liveRarProg.totalBytes > 0L && liveRarProg.writtenBytes > 0L) {
                        CircularProgressIndicator(
                            progress = { liveRarFraction },
                            color = MaterialTheme.colorScheme.primary,
                            trackColor = Color.White.copy(alpha = 0.22f),
                            strokeWidth = 2.dp,
                            modifier = Modifier.size(13.dp),
                        )
                    } else {
                        CircularProgressIndicator(
                            color = MaterialTheme.colorScheme.primary,
                            strokeWidth = 2.dp,
                            modifier = Modifier.size(13.dp),
                        )
                    }
                    val compactLabel = when {
                        liveRarProg.writtenBytes > 0L && liveRarProg.totalBytes > 0L ->
                            "RAR$liveRarRelayTag $liveRarPct%"
                        liveRarProg.downloadedBytes > 0L -> {
                            val dlMb = String.format(Locale.US, "%.0f", liveRarProg.downloadedBytes / (1024f * 1024f))
                            "RAR$liveRarRelayTag ${dlMb}MB"
                        }
                        else -> "RAR$liveRarRelayTag…"
                    }
                    Text(
                        text = compactLabel,
                        color = Color.White.copy(alpha = 0.92f),
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }
        }

        // Notifikasi singkat saat user mencoba skip melampaui buffer pada mode Instant-Start MKV
        val noticeMsg = rarSeekNoticeMessage
        if (!noticeMsg.isNullOrBlank() && !isInPiP) {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = Color.Black.copy(alpha = 0.78f),
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = 64.dp, start = 16.dp, end = 16.dp),
            ) {
                Text(
                    text = noticeMsg,
                    color = Color.White,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp),
                )
            }
        }

        // Buffering Indicator (hanya tampil setelah kontrol benar-benar selesai fade-out agar tidak double spinner)
        val isControlsFullyHidden = !controlsVisibleState.currentState && !controlsVisibleState.targetState
        if (isBuffering && playbackErrorMessage == null && !isInPiP) {
            Column(
                modifier = Modifier.align(Alignment.Center),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                if (isControlsFullyHidden) {
                    Box(
                        modifier = Modifier
                            .size(64.dp)
                            .background(Color.Black.copy(alpha = 0.55f), CircleShape),
                        contentAlignment = Alignment.Center,
                    ) {
                        CircularProgressIndicator(
                            color = MaterialTheme.colorScheme.primary,
                            strokeWidth = 3.dp,
                            modifier = Modifier.size(34.dp),
                        )
                    }
                } else {
                    Spacer(modifier = Modifier.size(64.dp))
                }
                if (isCurrentRarRolling) {
                    Spacer(modifier = Modifier.height(26.dp))
                    val prog = rollingProgress
                    val relayTag = if (prog?.isPcRelay == true) {
                        val hostLabel = prog.relayHostName?.takeIf { it.isNotBlank() }?.take(18)
                        if (hostLabel != null) " (PC: $hostLabel)" else " (PC)"
                    } else {
                        ""
                    }
                    val statusText = when {
                        prog == null || (prog.writtenBytes <= 0L && prog.downloadedBytes <= 0L) -> {
                            "Menyiapkan streaming arsip RAR$relayTag…"
                        }
                        prog.writtenBytes <= 0L && prog.downloadedBytes > 0L -> {
                            val dlMb = String.format(Locale.US, "%.1f", prog.downloadedBytes / (1024f * 1024f))
                            "Mengunduh RAR$relayTag ($dlMb MB)…"
                        }
                        prog.isCompleted -> {
                            val totalMb = String.format(Locale.US, "%.1f", maxOf(prog.writtenBytes, prog.totalBytes) / (1024f * 1024f))
                            "Memuat stream RAR$relayTag… ($totalMb MB · 100%)"
                        }
                        prog.totalBytes > 0L -> {
                            val writtenMb = String.format(Locale.US, "%.1f", prog.writtenBytes / (1024f * 1024f))
                            val totalMb = String.format(Locale.US, "%.1f", prog.totalBytes / (1024f * 1024f))
                            val pct = ((prog.writtenBytes * 100L) / prog.totalBytes).coerceIn(0L, 100L)
                            "Buffering RAR$relayTag… $writtenMb / $totalMb MB ($pct%)"
                        }
                        else -> {
                            val writtenMb = String.format(Locale.US, "%.1f", prog.writtenBytes / (1024f * 1024f))
                            "Buffering RAR$relayTag… $writtenMb MB"
                        }
                    }
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = Color.Black.copy(alpha = 0.72f),
                    ) {
                        Text(
                            text = statusText,
                            color = Color.White,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                        )
                    }
                }
            }
        }

        // Overlay controls
        if (!isInPiP) {
            AnimatedVisibility(
                visibleState = controlsVisibleState,
                enter = fadeIn(),
                exit = fadeOut(),
                modifier = Modifier.fillMaxSize(),
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Brush.verticalGradient(
                                colors = listOf(
                                    Color.Black.copy(alpha = 0.7f),
                                    Color.Transparent,
                                    Color.Black.copy(alpha = 0.8f),
                                ),
                            )
                        ),
                ) {
                    // Top App Bar
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .align(Alignment.TopCenter)
                            .windowInsetsPadding(
                                WindowInsets.displayCutout.only(
                                    WindowInsetsSides.Top + WindowInsetsSides.Horizontal
                                )
                            )
                            .padding(horizontal = 8.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        IconButton(onClick = onBackPressed) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                contentDescription = stringResource(R.string.action_back),
                                tint = Color.White,
                            )
                        }

                        val titleText = if (slides.size > 1) {
                            "(${currentSlideIndex + 1}/${slides.size}) ${currentSlide.fileName}"
                        } else {
                            currentSlide.fileName
                        }

                        Text(
                            text = titleText,
                            color = Color.White,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 15.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier
                                .weight(1f)
                                .then(
                                    if (slides.size > 1) {
                                        Modifier
                                            .clip(RoundedCornerShape(8.dp))
                                            .clickable { showEpisodeListSheet = true }
                                    } else {
                                        Modifier
                                    }
                                )
                                .padding(horizontal = 8.dp, vertical = 4.dp),
                        )

                        if (slides.size > 1) {
                            IconButton(onClick = { showEpisodeListSheet = true }) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Filled.PlaylistPlay,
                                    contentDescription = stringResource(R.string.player_episode_list_title, slides.size),
                                    tint = Color.White,
                                    modifier = Modifier.size(26.dp),
                                )
                            }
                        }

                        if (isDualBoostActive && !isBoostDisabledState && dataSourceFactory?.isBoostDisabled?.get() == false) {
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = MaterialTheme.colorScheme.primaryContainer,
                                modifier = Modifier
                                    .padding(end = 4.dp)
                                    .clip(RoundedCornerShape(8.dp))
                                    .clickable { showDualBoostDialog = true },
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Bolt,
                                        contentDescription = "Smart Buffer Boost",
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(14.dp),
                                    )
                                    Spacer(modifier = Modifier.width(2.dp))
                                    Text(
                                        text = "Dual-Boost",
                                        fontSize = 10.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.primary,
                                    )
                                }
                            }
                        }

                        if (hasSubtitleTracks) {
                            IconButton(onClick = { showTracksSheet = true }) {
                                Icon(
                                    imageVector = Icons.Outlined.Subtitles,
                                    contentDescription = stringResource(R.string.player_tracks_title),
                                    tint = if (hasActiveSubtitle) MaterialTheme.colorScheme.primary else Color.White,
                                )
                            }
                        }

                        // Cast ke PC Companion (mpv / VLC / Browser)
                        IconButton(onClick = { showCastSheet = true }) {
                            Icon(
                                imageVector = if (activeCastRelay != null) Icons.Default.CastConnected else Icons.Default.Cast,
                                contentDescription = stringResource(R.string.cast_pc_title),
                                tint = if (activeCastRelay != null) MaterialTheme.colorScheme.primary else Color.White,
                            )
                        }

                        // Aspect Ratio Toggle
                        IconButton(onClick = {
                            aspectRatioMode = when (aspectRatioMode) {
                                VideoAspectRatio.FIT -> VideoAspectRatio.STRETCH
                                VideoAspectRatio.STRETCH -> VideoAspectRatio.ZOOM
                                VideoAspectRatio.ZOOM -> VideoAspectRatio.FIT
                            }
                            videoScale = 1f
                            videoOffset = Offset.Zero
                        }) {
                            Icon(
                                imageVector = Icons.Outlined.AspectRatio,
                                contentDescription = stringResource(aspectRatioMode.labelRes),
                                tint = if (aspectRatioMode != VideoAspectRatio.FIT) MaterialTheme.colorScheme.primary else Color.White,
                            )
                        }

                        // Fullscreen / Rotate Screen Toggle
                        IconButton(onClick = { toggleFullscreenOrientation() }) {
                            Icon(
                                imageVector = if (isLandscape) Icons.Default.FullscreenExit else Icons.Default.Fullscreen,
                                contentDescription = stringResource(
                                    if (isLandscape) R.string.player_exit_fullscreen else R.string.player_fullscreen
                                ),
                                tint = if (isLandscapeVideo || isLandscape) MaterialTheme.colorScheme.primary else Color.White,
                            )
                        }

                        // Menu Titik Tiga (Overflow Menu) untuk opsi sekunder agar rapi dan tidak terhimpit
                        Box {
                            IconButton(onClick = { showOverflowMenu = true }) {
                                Icon(
                                    imageVector = Icons.Default.MoreVert,
                                    contentDescription = stringResource(R.string.more_options),
                                    tint = Color.White,
                                )
                            }

                            DropdownMenu(
                                expanded = showOverflowMenu,
                                onDismissRequest = { showOverflowMenu = false },
                            ) {
                                if (currentSlide.isVideo || hasSelectableAudioTracks || hasSubtitleTracks) {
                                    DropdownMenuItem(
                                        text = { Text(stringResource(R.string.player_tracks_title)) },
                                        leadingIcon = {
                                            Icon(
                                                imageVector = Icons.Outlined.Subtitles,
                                                contentDescription = null,
                                                tint = if (hasActiveSubtitle) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                                            )
                                        },
                                        onClick = {
                                            showOverflowMenu = false
                                            showTracksSheet = true
                                        },
                                    )
                                }

                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.audio_mixer_title)) },
                                    leadingIcon = {
                                        Icon(
                                            imageVector = Icons.Default.Tune,
                                            contentDescription = null,
                                            tint = if (backgroundMusicState.isActive || streamVolume < 0.99f || musicVolume < 0.99f) {
                                                MaterialTheme.colorScheme.primary
                                            } else {
                                                MaterialTheme.colorScheme.onSurface
                                            },
                                        )
                                    },
                                    onClick = {
                                        showOverflowMenu = false
                                        showAudioMixerSheet = true
                                    },
                                )

                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.player_speed_label, playbackSpeed)) },
                                    leadingIcon = {
                                        Icon(
                                            imageVector = Icons.Outlined.Speed,
                                            contentDescription = null,
                                            tint = if (playbackSpeed != 1.0f) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                                        )
                                    },
                                    onClick = {
                                        showOverflowMenu = false
                                        showSpeedDialog = true
                                    },
                                )

                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.player_skip_duration_title) + " (${skipDurationMs / 1000}s)") },
                                    leadingIcon = {
                                        Icon(
                                            imageVector = Icons.Default.FastForward,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.primary,
                                        )
                                    },
                                    onClick = {
                                        showOverflowMenu = false
                                        showSkipDurationDialog = true
                                    },
                                )

                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.cast_pc_title)) },
                                    leadingIcon = {
                                        Icon(
                                            imageVector = if (activeCastRelay != null) Icons.Default.CastConnected else Icons.Default.Cast,
                                            contentDescription = null,
                                            tint = if (activeCastRelay != null) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                                        )
                                    },
                                    onClick = {
                                        showOverflowMenu = false
                                        showCastSheet = true
                                    },
                                )

                                DropdownMenuItem(
                                    text = {
                                        val baseLabel = stringResource(R.string.sleep_timer_title)
                                        Text(
                                            text = when {
                                                sleepTimerDeadlineElapsedMs != null ->
                                                    "$baseLabel (${formatSleepTimerCountdown(sleepTimerRemainingMs)})"
                                                sleepTimerEndOfEpisode -> "$baseLabel (1)"
                                                else -> baseLabel
                                            },
                                        )
                                    },
                                    leadingIcon = {
                                        val isTimerArmed = sleepTimerDeadlineElapsedMs != null || sleepTimerEndOfEpisode
                                        Icon(
                                            imageVector = Icons.Default.Bedtime,
                                            contentDescription = null,
                                            tint = if (isTimerArmed) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                                        )
                                    },
                                    onClick = {
                                        showOverflowMenu = false
                                        showSleepTimerSheet = true
                                    },
                                )

                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.action_pip)) },
                                    leadingIcon = {
                                        Icon(
                                            imageVector = Icons.Default.PictureInPictureAlt,
                                            contentDescription = null,
                                        )
                                    },
                                    onClick = {
                                        showOverflowMenu = false
                                        onPipRequested()
                                    },
                                )

                                val isCurrentRarSaveReady = isCurrentRarRolling &&
                                    currentRarToken != null &&
                                    com.suzu.downloader.sniffer.LocalZipStreamServer.isRollingSessionCompleted(currentRarToken)
                                if (isCurrentRarSaveReady) {
                                    val saveScope = androidx.compose.runtime.rememberCoroutineScope()
                                    DropdownMenuItem(
                                        text = { Text(stringResource(R.string.player_save_rar_episode)) },
                                        leadingIcon = {
                                            Icon(
                                                imageVector = Icons.Default.Download,
                                                contentDescription = null,
                                                tint = MaterialTheme.colorScheme.primary,
                                            )
                                        },
                                        onClick = {
                                            showOverflowMenu = false
                                            val tok = currentRarToken
                                            val name = currentSlide.fileName
                                            val isVid = currentSlide.isVideo
                                            val savingMsg = context.getString(R.string.player_save_rar_episode_saving)
                                            val savedFmt = context.getString(R.string.player_save_rar_episode_saved, name)
                                            val failedMsg = context.getString(R.string.player_save_rar_episode_failed)
                                            android.widget.Toast.makeText(context, savingMsg, android.widget.Toast.LENGTH_SHORT).show()
                                            saveScope.launch(kotlinx.coroutines.Dispatchers.IO) {
                                                val savedUri = com.suzu.downloader.sniffer.LocalZipStreamServer
                                                    .saveRollingEpisodeToStorage(context, tok, name, isVid)
                                                kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) {
                                                    android.widget.Toast.makeText(
                                                        context,
                                                        if (savedUri != null) savedFmt else failedMsg,
                                                        android.widget.Toast.LENGTH_SHORT,
                                                    ).show()
                                                }
                                            }
                                        },
                                    )
                                }

                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.action_file_info)) },
                                    leadingIcon = {
                                        Icon(
                                            imageVector = Icons.Outlined.Info,
                                            contentDescription = null,
                                        )
                                    },
                                    onClick = {
                                        showOverflowMenu = false
                                        onInfoRequested(currentSlide)
                                    },
                                )

                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.action_share)) },
                                    leadingIcon = {
                                        Icon(
                                            imageVector = Icons.Default.Share,
                                            contentDescription = null,
                                        )
                                    },
                                    onClick = {
                                        showOverflowMenu = false
                                        onShare(currentSlide)
                                    },
                                )

                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.action_open_external)) },
                                    leadingIcon = {
                                        Icon(
                                            imageVector = Icons.AutoMirrored.Filled.OpenInNew,
                                            contentDescription = null,
                                        )
                                    },
                                    onClick = {
                                        showOverflowMenu = false
                                        onOpenExternal(currentSlide)
                                    },
                                )
                            }
                        }
                    }

                    // Zoom indicator badge
                    if (videoScale > 1.05f) {
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = Color.Black.copy(alpha = 0.75f),
                            modifier = Modifier
                                .align(Alignment.TopCenter)
                                .windowInsetsPadding(WindowInsets.displayCutout.only(WindowInsetsSides.Top))
                                .padding(top = 58.dp)
                                .clickable {
                                    videoScale = 1f
                                    videoOffset = Offset.Zero
                                }
                        ) {
                            Text(
                                text = "Zoom: ${String.format(Locale.US, "%.1f", videoScale)}x (Ketuk untuk reset)",
                                color = Color.White,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                            )
                        }
                    }

                    // Center Play / Pause / Replay / Forward / Next / Previous Controls
                    Row(
                        modifier = Modifier.align(Alignment.Center),
                        horizontalArrangement = Arrangement.spacedBy(18.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (slides.size > 1) {
                            IconButton(
                                onClick = {
                                    controlsInteractionSeq++
                                    if (exoPlayer.hasPreviousMediaItem()) {
                                        exoPlayer.seekToPreviousMediaItem()
                                    }
                                },
                                enabled = hasPrevious,
                                modifier = Modifier
                                    .size(48.dp)
                                    .background(Color.Black.copy(alpha = 0.45f), CircleShape),
                            ) {
                                Icon(
                                    imageVector = Icons.Default.SkipPrevious,
                                    contentDescription = stringResource(R.string.player_previous_episode),
                                    tint = if (hasPrevious) Color.White else Color.White.copy(alpha = 0.35f),
                                    modifier = Modifier.size(28.dp),
                                )
                            }
                        }

                        IconButton(
                            onClick = {
                                controlsInteractionSeq++
                                seekByDelta(-skipDurationMs)
                            },
                            modifier = Modifier
                                .size(48.dp)
                                .background(Color.Black.copy(alpha = 0.45f), CircleShape),
                        ) {
                            SkipSeekIcon(
                                seconds = skipSeconds,
                                isForward = false,
                                contentDescription = stringResource(R.string.player_rewind_seconds, skipSeconds),
                                tint = Color.White,
                                modifier = Modifier.size(28.dp),
                            )
                        }

                        IconButton(
                            onClick = {
                                controlsInteractionSeq++
                                if (exoPlayer.isPlaying) {
                                    exoPlayer.pause()
                                } else {
                                    onPlayRequested()
                                    exoPlayer.play()
                                }
                            },
                            modifier = Modifier
                                .size(64.dp)
                                .background(MaterialTheme.colorScheme.primary, CircleShape),
                        ) {
                            if (isBuffering && playbackErrorMessage == null && !isPlaying) {
                                CircularProgressIndicator(
                                    color = MaterialTheme.colorScheme.onPrimary,
                                    strokeWidth = 3.dp,
                                    modifier = Modifier.size(30.dp),
                                )
                            } else {
                                Icon(
                                    imageVector = if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                                    contentDescription = stringResource(
                                        if (isPlaying) R.string.action_pause else R.string.watch_queue_play
                                    ),
                                    tint = MaterialTheme.colorScheme.onPrimary,
                                    modifier = Modifier.size(36.dp),
                                )
                            }
                        }

                        IconButton(
                            onClick = {
                                controlsInteractionSeq++
                                seekByDelta(skipDurationMs)
                            },
                            modifier = Modifier
                                .size(48.dp)
                                .background(Color.Black.copy(alpha = 0.45f), CircleShape),
                        ) {
                            SkipSeekIcon(
                                seconds = skipSeconds,
                                isForward = true,
                                contentDescription = stringResource(R.string.player_forward_seconds, skipSeconds),
                                tint = Color.White,
                                modifier = Modifier.size(28.dp),
                            )
                        }

                        if (slides.size > 1) {
                            IconButton(
                                onClick = {
                                    controlsInteractionSeq++
                                    if (exoPlayer.hasNextMediaItem()) {
                                        exoPlayer.seekToNextMediaItem()
                                    }
                                },
                                enabled = hasNext,
                                modifier = Modifier
                                    .size(48.dp)
                                    .background(Color.Black.copy(alpha = 0.45f), CircleShape),
                            ) {
                                Icon(
                                    imageVector = Icons.Default.SkipNext,
                                    contentDescription = stringResource(R.string.player_next_episode),
                                    tint = if (hasNext) Color.White else Color.White.copy(alpha = 0.35f),
                                    modifier = Modifier.size(28.dp),
                                )
                            }
                        }
                    }

                    // Bottom Seekbar & Timer Controls
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .align(Alignment.BottomCenter)
                            .windowInsetsPadding(
                                WindowInsets.displayCutout.only(
                                    WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal
                                )
                            )
                            .padding(horizontal = 16.dp, vertical = 16.dp),
                    ) {
                        if (liveRarProg != null) {
                            val writtenMb = String.format(Locale.US, "%.1f", liveRarProg.writtenBytes / (1024f * 1024f))
                            val totalMb = String.format(Locale.US, "%.1f", liveRarProg.totalBytes / (1024f * 1024f))
                            val detailText = when {
                                liveRarProg.writtenBytes > 0L && liveRarProg.totalBytes > 0L ->
                                    "Buffering RAR$liveRarRelayTag… $writtenMb / $totalMb MB ($liveRarPct%)"
                                liveRarProg.downloadedBytes > 0L -> {
                                    val dlMb = String.format(Locale.US, "%.1f", liveRarProg.downloadedBytes / (1024f * 1024f))
                                    "Mengunduh RAR$liveRarRelayTag ($dlMb MB)…"
                                }
                                else -> "Menyiapkan buffering RAR$liveRarRelayTag…"
                            }
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(bottom = 4.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = detailText,
                                    color = MaterialTheme.colorScheme.primary,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.SemiBold,
                                )
                                val maxSeekAvailMs = com.suzu.downloader.sniffer.LocalZipStreamServer.getMaxIndexedTimeMs(currentRarToken)
                                val seekHintLabel = when {
                                    exoPlayer.isCurrentMediaItemSeekable && maxSeekAvailMs > 0L ->
                                        "Skip s/d ${DownloadFormatUtils.formatDuration(maxSeekAvailMs)}"
                                    !exoPlayer.isCurrentMediaItemSeekable ->
                                        "Seek penuh di 100%"
                                    else -> null
                                }
                                if (seekHintLabel != null) {
                                    Text(
                                        text = seekHintLabel,
                                        color = Color.White.copy(alpha = 0.68f),
                                        fontSize = 11.sp,
                                    )
                                }
                            }
                            if (liveRarProg.totalBytes > 0L && liveRarProg.writtenBytes > 0L) {
                                LinearProgressIndicator(
                                    progress = { liveRarFraction },
                                    color = MaterialTheme.colorScheme.primary.copy(alpha = 0.85f),
                                    trackColor = Color.White.copy(alpha = 0.2f),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(3.dp)
                                        .clip(RoundedCornerShape(2.dp)),
                                )
                            } else {
                                LinearProgressIndicator(
                                    color = MaterialTheme.colorScheme.primary.copy(alpha = 0.85f),
                                    trackColor = Color.White.copy(alpha = 0.2f),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(3.dp)
                                        .clip(RoundedCornerShape(2.dp)),
                                )
                            }
                            Spacer(modifier = Modifier.height(6.dp))
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = DownloadFormatUtils.formatDuration(
                                    if (isDraggingSlider) sliderPositionMs.toLong() else currentPositionMs
                                ),
                                color = Color.White.copy(alpha = 0.85f),
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Medium,
                            )

                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    text = DownloadFormatUtils.formatDuration(durationMs),
                                    color = Color.White.copy(alpha = 0.85f),
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Medium,
                                )

                                Spacer(modifier = Modifier.width(8.dp))

                                if (durationMs >= 120_000L) {
                                    Surface(
                                        onClick = {
                                            controlsInteractionSeq++
                                            if (seekByDelta(85_000L)) {
                                                doubleTapSeekBackwardSec = 0
                                                doubleTapSeekForwardSec = 85
                                                doubleTapSeekForwardSeq++
                                            }
                                        },
                                        shape = RoundedCornerShape(50),
                                        color = Color.White.copy(alpha = 0.16f),
                                        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.25f)),
                                    ) {
                                        Text(
                                            text = stringResource(R.string.player_skip_intro_short),
                                            color = Color.White,
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.Bold,
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                                        )
                                    }

                                    Spacer(modifier = Modifier.width(8.dp))
                                }

                                IconButton(
                                    onClick = { showAudioMixerSheet = true },
                                    modifier = Modifier.size(28.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Tune,
                                        contentDescription = stringResource(R.string.audio_mixer_title),
                                        tint = if (backgroundMusicState.isActive || streamVolume < 0.99f || musicVolume < 0.99f) {
                                            MaterialTheme.colorScheme.primary
                                        } else {
                                            Color.White
                                        },
                                        modifier = Modifier.size(20.dp),
                                    )
                                }

                                Spacer(modifier = Modifier.width(6.dp))

                                IconButton(
                                    onClick = { toggleFullscreenOrientation() },
                                    modifier = Modifier.size(28.dp),
                                ) {
                                    Icon(
                                        imageVector = if (isLandscape) Icons.Default.FullscreenExit else Icons.Default.Fullscreen,
                                        contentDescription = stringResource(
                                            if (isLandscape) R.string.player_exit_fullscreen else R.string.player_fullscreen
                                        ),
                                        tint = if (isLandscapeVideo || isLandscape) MaterialTheme.colorScheme.primary else Color.White,
                                        modifier = Modifier.size(20.dp),
                                    )
                                }
                            }
                        }

                        Slider(
                            value = if (isDraggingSlider) sliderPositionMs else currentPositionMs.toFloat(),
                            onValueChange = { newVal ->
                                isDraggingSlider = true
                                sliderPositionMs = newVal
                            },
                            onValueChangeFinished = {
                                lastBurstSeekElapsedMs = 0L
                                safeSeekTo(sliderPositionMs.toLong(), SeekParameters.CLOSEST_SYNC)
                                isDraggingSlider = false
                                controlsInteractionSeq++
                            },
                            valueRange = 0f..maxOf(durationMs.toFloat(), 1f),
                            colors = SliderDefaults.colors(
                                thumbColor = MaterialTheme.colorScheme.primary,
                                activeTrackColor = MaterialTheme.colorScheme.primary,
                                inactiveTrackColor = Color.White.copy(alpha = 0.3f),
                            ),
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
            }
        }

        // Pill "Lanjutkan dari MM:SS" / "Mulai dari Awal" (opsional & tidak mengganggu kontrol tengah)
        val activeResumeTarget = resumePromptPosMs
        val activeRestartPos = autoResumedFromMs
        val showResumeBanner = !isInPiP && playbackErrorMessage == null &&
            (activeResumeTarget != null || activeRestartPos != null)
        val pillBottomOffset by animateDpAsState(
            targetValue = if (controlsVisibleState.targetState) 118.dp else 28.dp,
            animationSpec = tween(durationMillis = 200),
            label = "resume_pill_bottom_offset",
        )
        AnimatedVisibility(
            visible = showResumeBanner,
            enter = slideInVertically(initialOffsetY = { it / 2 }) + fadeIn(tween(180)),
            exit = slideOutVertically(targetOffsetY = { it / 2 }) + fadeOut(tween(150)),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = pillBottomOffset, start = 16.dp, end = 16.dp),
        ) {
            Surface(
                shape = RoundedCornerShape(50),
                color = Color(0xDE0E1018),
                shadowElevation = 6.dp,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)),
            ) {
                Row(
                    modifier = Modifier.padding(start = 14.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (activeResumeTarget != null) {
                        Row(
                            modifier = Modifier
                                .clip(RoundedCornerShape(50))
                                .clickable {
                                    if (safeSeekTo(activeResumeTarget, SeekParameters.CLOSEST_SYNC)) {
                                        exoPlayer.play()
                                        resumePromptPosMs = null
                                    }
                                }
                                .padding(horizontal = 4.dp, vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(
                                imageVector = Icons.Default.History,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = stringResource(
                                    R.string.player_resume_pill_action,
                                    DownloadFormatUtils.formatDuration(activeResumeTarget),
                                ),
                                color = Color.White,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                        Spacer(modifier = Modifier.width(6.dp))
                        IconButton(
                            onClick = { resumePromptPosMs = null },
                            modifier = Modifier.size(24.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Default.Close,
                                contentDescription = stringResource(R.string.cancel),
                                tint = Color.White.copy(alpha = 0.7f),
                                modifier = Modifier.size(15.dp),
                            )
                        }
                    } else if (activeRestartPos != null) {
                        Row(
                            modifier = Modifier
                                .clip(RoundedCornerShape(50))
                                .clickable {
                                    exoPlayer.setSeekParameters(SeekParameters.CLOSEST_SYNC)
                                    exoPlayer.seekTo(0L)
                                    currentPositionMs = 0L
                                    VideoPlaybackPositionRepository.clearPosition(context, currentSlide, isStreaming)
                                    autoResumedFromMs = null
                                }
                                .padding(horizontal = 4.dp, vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(
                                imageVector = Icons.Default.Replay,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = stringResource(R.string.player_restart_pill_action),
                                color = Color.White,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                        Spacer(modifier = Modifier.width(6.dp))
                        IconButton(
                            onClick = { autoResumedFromMs = null },
                            modifier = Modifier.size(24.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Default.Close,
                                contentDescription = stringResource(R.string.cancel),
                                tint = Color.White.copy(alpha = 0.7f),
                                modifier = Modifier.size(15.dp),
                            )
                        }
                    }
                }
            }
        }

        // Pill Countdown Auto-Next Episode (5 detik terakhir video agar tidak memotong post-credits scene)
        val remainingMs = (durationMs - currentPositionMs).coerceAtLeast(0L)
        val nextSlide = slides.getOrNull(currentSlideIndex + 1)
        val showAutoNextCountdown = !isInPiP &&
            playbackErrorMessage == null &&
            !showResumeBanner &&
            !autoNextCancelledForSlide &&
            hasNext &&
            nextSlide != null &&
            isPlaying &&
            durationMs >= 30_000L &&
            remainingMs in 1L..5_500L
        val autoNextSeconds = ((remainingMs + 999L) / 1000L).toInt().coerceIn(1, 5)
        AnimatedVisibility(
            visible = showAutoNextCountdown,
            enter = slideInVertically(initialOffsetY = { it / 2 }) + fadeIn(tween(180)),
            exit = slideOutVertically(targetOffsetY = { it / 2 }) + fadeOut(tween(150)),
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(bottom = pillBottomOffset, start = 16.dp, end = 16.dp),
        ) {
            if (nextSlide != null) {
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = Color(0xDE0E1018),
                    shadowElevation = 6.dp,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.5f)),
                ) {
                    Row(
                        modifier = Modifier.padding(start = 12.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.widthIn(max = 180.dp)) {
                            Text(
                                text = stringResource(R.string.player_auto_next_countdown, autoNextSeconds),
                                color = MaterialTheme.colorScheme.primary,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                            )
                            Text(
                                text = nextSlide.fileName.substringBeforeLast('.'),
                                color = Color.White,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        Spacer(modifier = Modifier.width(8.dp))
                        Surface(
                            onClick = {
                                exoPlayer.pauseAtEndOfMediaItems = false
                                if (exoPlayer.hasNextMediaItem()) {
                                    exoPlayer.seekToNextMediaItem()
                                }
                            },
                            shape = RoundedCornerShape(50),
                            color = MaterialTheme.colorScheme.primary,
                        ) {
                            Text(
                                text = stringResource(R.string.player_auto_next_play_now),
                                color = MaterialTheme.colorScheme.onPrimary,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                            )
                        }
                        Spacer(modifier = Modifier.width(4.dp))
                        IconButton(
                            onClick = {
                                autoNextCancelledForSlide = true
                                exoPlayer.pauseAtEndOfMediaItems = true
                            },
                            modifier = Modifier.size(26.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Default.Close,
                                contentDescription = stringResource(R.string.cancel),
                                tint = Color.White.copy(alpha = 0.75f),
                                modifier = Modifier.size(16.dp),
                            )
                        }
                    }
                }
            }
        }

        // Error Playback / Token Expired Overlay
        if (playbackErrorMessage != null && !isInPiP) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.85f)),
                contentAlignment = Alignment.Center,
            ) {
                Card(
                    modifier = Modifier
                        .padding(24.dp)
                        .fillMaxWidth(0.88f),
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceVariant,
                    ),
                ) {
                    Column(
                        modifier = Modifier.padding(20.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Icon(
                            imageVector = Icons.Default.Warning,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.error,
                            modifier = Modifier.size(44.dp),
                        )
                        Spacer(modifier = Modifier.height(12.dp))
                        Text(
                            text = playbackErrorMessage ?: "",
                            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                            textAlign = TextAlign.Center,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Spacer(modifier = Modifier.height(20.dp))
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            val sourcePage = currentSlide.sourceUrl
                            if (!sourcePage.isNullOrBlank()) {
                                Button(
                                    onClick = {
                                        if (onOpenSourceUrl != null) {
                                            onOpenSourceUrl(sourcePage)
                                        } else {
                                            val mainAct = context.findMainActivity()
                                            if (mainAct != null) {
                                                MediaViewerHelper.openSourceUrl(mainAct, sourcePage) {
                                                    mainAct.isNavigatingAwayFromViewer = it
                                                }
                                            } else {
                                                val intent = BrowserActivity.createIntent(context, sourcePage).apply {
                                                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                                }
                                                context.startActivity(intent)
                                            }
                                        }
                                    },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(44.dp),
                                    shape = RoundedCornerShape(10.dp),
                                ) {
                                    Icon(Icons.Default.Language, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(
                                        text = stringResource(R.string.player_open_source_page),
                                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                                        maxLines = 1,
                                        softWrap = false,
                                    )
                                }
                            }
                            OutlinedButton(
                                onClick = {
                                    if (isCurrentRarRolling) {
                                        com.suzu.downloader.sniffer.LocalZipStreamServer.resetRollingSessionIfFailed(currentRarToken)
                                    }
                                    playbackErrorMessage = null
                                    exoPlayer.prepare()
                                    exoPlayer.play()
                                },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(44.dp),
                                shape = RoundedCornerShape(10.dp),
                            ) {
                                Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = stringResource(R.string.action_retry),
                                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                    maxLines = 1,
                                    softWrap = false,
                                )
                            }
                        }
                    }
                }
            }
        }

        // Cast Remote Control Overlay saat sedang memutar di PC
        val currentRelayForUi = activeCastRelay
        val currentCastStatusForUi = castStatus
        if (currentRelayForUi != null && currentCastStatusForUi != null && !isInPiP) {
            PcCastRemoteOverlay(
                relay = currentRelayForUi,
                status = currentCastStatusForUi,
                slideTitle = currentSlide.fileName,
                episodeIndex = currentSlideIndex,
                totalEpisodes = slides.size,
                onTogglePlayPause = {
                    castScope.launch {
                        val updated = withContext(Dispatchers.IO) {
                            RarRelayClient.sendPcCastCommand(currentRelayForUi, "toggle")
                        }
                        if (updated != null) castStatus = updated
                    }
                },
                onSeekToSec = { targetSec ->
                    castScope.launch {
                        val updated = withContext(Dispatchers.IO) {
                            RarRelayClient.sendPcCastCommand(currentRelayForUi, "seek", targetSec)
                        }
                        if (updated != null) castStatus = updated
                    }
                },
                onSeekDeltaSec = { deltaSec ->
                    castScope.launch {
                        val updated = withContext(Dispatchers.IO) {
                            RarRelayClient.sendPcCastCommand(currentRelayForUi, "seek_delta", deltaSec)
                        }
                        if (updated != null) castStatus = updated
                    }
                },
                onPreviousEpisode = if (currentSlideIndex > 0) {
                    {
                        val prevIdx = currentSlideIndex - 1
                        currentSlideIndex = prevIdx
                        if (currentCastStatusForUi.totalItems > 1) {
                            castScope.launch {
                                val updated = withContext(Dispatchers.IO) {
                                    RarRelayClient.sendPcCastCommand(currentRelayForUi, "prev")
                                }
                                if (updated != null) castStatus = updated
                            }
                        } else {
                            startCastForSlide(currentRelayForUi, activeCastPlayerPref, prevIdx, 0L)
                        }
                    }
                } else null,
                onNextEpisode = if (currentSlideIndex < slides.lastIndex) {
                    {
                        val nextIdx = currentSlideIndex + 1
                        currentSlideIndex = nextIdx
                        if (currentCastStatusForUi.totalItems > 1) {
                            castScope.launch {
                                val updated = withContext(Dispatchers.IO) {
                                    RarRelayClient.sendPcCastCommand(currentRelayForUi, "next")
                                }
                                if (updated != null) castStatus = updated
                            }
                        } else {
                            startCastForSlide(currentRelayForUi, activeCastPlayerPref, nextIdx, 0L)
                        }
                    }
                } else null,
                onVolumeChange = { vol ->
                    castScope.launch {
                        val updated = withContext(Dispatchers.IO) {
                            RarRelayClient.sendPcCastCommand(currentRelayForUi, "volume", vol)
                        }
                        if (updated != null) castStatus = updated
                    }
                },
                onToggleMute = {
                    castScope.launch {
                        val updated = withContext(Dispatchers.IO) {
                            RarRelayClient.sendPcCastCommand(currentRelayForUi, "mute")
                        }
                        if (updated != null) castStatus = updated
                    }
                },
                onTogglePcFullscreen = {
                    castScope.launch {
                        withContext(Dispatchers.IO) {
                            RarRelayClient.sendPcCastCommand(currentRelayForUi, "fullscreen")
                        }
                    }
                },
                onSetSpeed = { spd ->
                    castScope.launch {
                        val updated = withContext(Dispatchers.IO) {
                            RarRelayClient.sendPcCastCommand(currentRelayForUi, "speed", spd)
                        }
                        if (updated != null) castStatus = updated
                    }
                },
                onSelectSubTrack = { sid ->
                    castScope.launch {
                        val updated = withContext(Dispatchers.IO) {
                            RarRelayClient.sendPcCastCommand(currentRelayForUi, "sub_track", sid)
                        }
                        if (updated != null) castStatus = updated
                    }
                },
                onSelectAudioTrack = { aid ->
                    castScope.launch {
                        val updated = withContext(Dispatchers.IO) {
                            RarRelayClient.sendPcCastCommand(currentRelayForUi, "audio_track", aid)
                        }
                        if (updated != null) castStatus = updated
                    }
                },
                onOpenCastPicker = { showCastSheet = true },
                onDisconnect = { stopActiveCast(resumeOnPhone = true) },
            )
        }

        if (showCastSheet) {
            PcCastPickerBottomSheet(
                activeRelay = activeCastRelay,
                activePlayer = castStatus?.player,
                isBusy = isCastBusy,
                onDismiss = { showCastSheet = false },
                onStartCast = { relay, pref ->
                    val resumeFromMs = if (activeCastRelay != null && castStatus != null) {
                        ((castStatus?.positionSec ?: 0.0) * 1000.0).toLong()
                    } else {
                        exoPlayer.currentPosition.coerceAtLeast(0L)
                    }
                    startCastForSlide(relay, pref, currentSlideIndex, resumeFromMs)
                },
                onStopCast = { stopActiveCast(resumeOnPhone = true) },
            )
        }

        // Speed Selection Dialog
        if (showSpeedDialog) {
            PlaybackSpeedDialog(
                playbackSpeed = playbackSpeed,
                onSpeedSelected = { spd ->
                    playbackSpeed = spd
                    exoPlayer.setPlaybackSpeed(spd)
                },
                onDismissRequest = { showSpeedDialog = false },
            )
        }

        // Audio & Subtitle Track Selection Sheet (untuk stream HLS/DASH, MKV/MP4, & subtitle manual)
        if (showAudioMixerSheet) {
            AudioMixerBottomSheet(
                onDismiss = { showAudioMixerSheet = false },
                onStreamVolumeChanged = { vol -> exoPlayer.volume = vol },
            )
        }

        if (showTracksSheet) {
            val tracksSheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
            val tracksScrollState = rememberScrollState()
            val maxSheetHeight = (LocalConfiguration.current.screenHeightDp * 0.85f).dp
            @OptIn(ExperimentalLayoutApi::class)
            ModalBottomSheet(
                onDismissRequest = { showTracksSheet = false },
                sheetState = tracksSheetState,
                containerColor = MaterialTheme.colorScheme.surface,
                contentWindowInsets = { WindowInsets.navigationBarsIgnoringVisibility.only(WindowInsetsSides.Bottom) },
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = maxSheetHeight)
                        .preventSheetBounceOnScroll { tracksScrollState.canScrollBackward }
                        .verticalScroll(
                            state = tracksScrollState,
                            overscrollEffect = null,
                        )
                        .padding(horizontal = 20.dp)
                        .padding(bottom = 28.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(bottom = 14.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Subtitles,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(24.dp),
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Text(
                            text = stringResource(R.string.player_tracks_title),
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                    }

                    if (audioTracks.size > 1) {
                        Text(
                            text = stringResource(R.string.player_audio_tracks_section),
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.padding(bottom = 6.dp),
                        )
                        audioTracks.forEach { track ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .clickable {
                                        PlayerTrackHelper.applyTrackSelection(
                                            player = exoPlayer,
                                            tracks = currentTracks,
                                            trackType = C.TRACK_TYPE_AUDIO,
                                            option = track,
                                        )
                                        showTracksSheet = false
                                    }
                                    .padding(vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                RadioButton(
                                    selected = track.isSelected,
                                    onClick = {
                                        PlayerTrackHelper.applyTrackSelection(
                                            player = exoPlayer,
                                            tracks = currentTracks,
                                            trackType = C.TRACK_TYPE_AUDIO,
                                            option = track,
                                        )
                                        showTracksSheet = false
                                    },
                                )
                                Text(
                                    text = track.label,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.padding(start = 6.dp),
                                )
                            }
                        }
                    }

                    if (audioTracks.size > 1 && subtitleTracks.isNotEmpty()) {
                        HorizontalDivider(modifier = Modifier.padding(vertical = 12.dp))
                    }

                    if (subtitleTracks.isNotEmpty()) {
                        Text(
                            text = stringResource(R.string.player_subtitle_tracks_section),
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.padding(bottom = 6.dp),
                        )
                        val isSubOff = !hasActiveSubtitle
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .clickable {
                                    PlayerTrackHelper.applyTrackSelection(
                                        player = exoPlayer,
                                        tracks = currentTracks,
                                        trackType = C.TRACK_TYPE_TEXT,
                                        option = null,
                                    )
                                    showTracksSheet = false
                                }
                                .padding(vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            RadioButton(
                                selected = isSubOff,
                                onClick = {
                                    PlayerTrackHelper.applyTrackSelection(
                                        player = exoPlayer,
                                        tracks = currentTracks,
                                        trackType = C.TRACK_TYPE_TEXT,
                                        option = null,
                                    )
                                    showTracksSheet = false
                                },
                            )
                            Text(
                                text = stringResource(R.string.player_subtitle_off),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.padding(start = 6.dp),
                            )
                        }
                        subtitleTracks.forEach { track ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .clickable {
                                        PlayerTrackHelper.applyTrackSelection(
                                            player = exoPlayer,
                                            tracks = currentTracks,
                                            trackType = C.TRACK_TYPE_TEXT,
                                            option = track,
                                        )
                                        showTracksSheet = false
                                    }
                                    .padding(vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                RadioButton(
                                    selected = track.isSelected,
                                    onClick = {
                                        PlayerTrackHelper.applyTrackSelection(
                                            player = exoPlayer,
                                            tracks = currentTracks,
                                            trackType = C.TRACK_TYPE_TEXT,
                                            option = track,
                                        )
                                        showTracksSheet = false
                                    },
                                )
                                Text(
                                    text = track.label,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.padding(start = 6.dp),
                                )
                            }
                        }
                    }

                    if (currentSlide.isVideo) {
                        HorizontalDivider(modifier = Modifier.padding(vertical = 12.dp))
                        Text(
                            text = stringResource(R.string.player_subtitle_appearance_section),
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.padding(bottom = 6.dp),
                        )
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            val styleOptions = listOf(
                                SubtitleStylePreset.OUTLINE to R.string.player_subtitle_style_outline,
                                SubtitleStylePreset.DROP_SHADOW to R.string.player_subtitle_style_shadow,
                                SubtitleStylePreset.SEMI_TRANSPARENT to R.string.player_subtitle_style_semi,
                                SubtitleStylePreset.BLACK_BOX to R.string.player_subtitle_style_box,
                            )
                            styleOptions.forEach { (preset, labelRes) ->
                                FilterChip(
                                    selected = subtitleStylePreset == preset,
                                    onClick = {
                                        subtitleStylePreset = preset
                                        UserPreferencesRepository.saveSubtitleStylePresetSync(context, preset)
                                    },
                                    label = { Text(stringResource(labelRes), maxLines = 1) },
                                )
                            }
                        }
                        Spacer(modifier = Modifier.height(6.dp))
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            val sizeOptions = listOf(
                                SubtitleSizePreset.SMALL to R.string.player_subtitle_size_small,
                                SubtitleSizePreset.MEDIUM to R.string.player_subtitle_size_medium,
                                SubtitleSizePreset.LARGE to R.string.player_subtitle_size_large,
                                SubtitleSizePreset.EXTRA_LARGE to R.string.player_subtitle_size_xl,
                            )
                            sizeOptions.forEach { (preset, labelRes) ->
                                FilterChip(
                                    selected = subtitleSizePreset == preset,
                                    onClick = {
                                        subtitleSizePreset = preset
                                        UserPreferencesRepository.saveSubtitleSizePresetSync(context, preset)
                                    },
                                    label = { Text(stringResource(labelRes), maxLines = 1) },
                                )
                            }
                        }
                        HorizontalDivider(modifier = Modifier.padding(vertical = 12.dp))
                        OutlinedButton(
                            onClick = {
                                subtitlePickerLauncher.launch(
                                    arrayOf(
                                        "application/x-subrip",
                                        "text/vtt",
                                        "text/plain",
                                        "application/octet-stream",
                                        "*/*",
                                    )
                                )
                            },
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Subtitles,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(text = stringResource(R.string.player_load_external_subtitle))
                        }
                    }
                }
            }
        }

        // Episode / Playlist Jump Sheet (untuk Nonton 1 Folder, ZIP, & Daftar Streaming)
        if (showEpisodeListSheet && slides.size > 1) {
            val episodeSheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
            val listState = rememberLazyListState(initialFirstVisibleItemIndex = currentSlideIndex.coerceAtLeast(0))
            val screenHeightDp = LocalConfiguration.current.screenHeightDp
            val maxSheetHeight = (screenHeightDp * 0.85f).dp
            val maxEpisodeListHeight = minOf(420.dp, (screenHeightDp * 0.62f).dp)
            @OptIn(ExperimentalLayoutApi::class)
            ModalBottomSheet(
                onDismissRequest = { showEpisodeListSheet = false },
                sheetState = episodeSheetState,
                containerColor = MaterialTheme.colorScheme.surface,
                contentWindowInsets = { WindowInsets.navigationBarsIgnoringVisibility.only(WindowInsetsSides.Bottom) },
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = maxSheetHeight)
                        .padding(horizontal = 20.dp)
                        .padding(bottom = 28.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(bottom = 14.dp),
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.PlaylistPlay,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(26.dp),
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Column {
                            Text(
                                text = stringResource(R.string.player_episode_list_title, slides.size),
                                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            Text(
                                text = "${stringResource(R.string.player_now_playing)}: #${currentSlideIndex + 1}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }

                    LazyColumn(
                        state = listState,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = maxEpisodeListHeight)
                            .preventSheetBounceOnScroll { listState.canScrollBackward },
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        contentPadding = PaddingValues(bottom = 8.dp),
                    ) {
                        itemsIndexed(slides) { idx, epSlide ->
                            val isCurrent = idx == currentSlideIndex
                            Card(
                                onClick = {
                                    exoPlayer.seekTo(idx, 0L)
                                    exoPlayer.prepare()
                                    exoPlayer.play()
                                    currentSlideIndex = idx
                                    playbackErrorMessage = null
                                    showEpisodeListSheet = false
                                },
                                shape = RoundedCornerShape(12.dp),
                                colors = CardDefaults.cardColors(
                                    containerColor = if (isCurrent) {
                                        MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f)
                                    } else {
                                        MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
                                    },
                                ),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(width = 64.dp, height = 44.dp)
                                            .clip(RoundedCornerShape(8.dp))
                                            .background(MaterialTheme.colorScheme.surfaceVariant),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Icon(
                                            imageVector = if (epSlide.isVideo) Icons.Default.Videocam else Icons.Default.Audiotrack,
                                            contentDescription = null,
                                            tint = if (isCurrent) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.size(22.dp),
                                        )
                                        if (!epSlide.thumbnailUri.isNullOrBlank()) {
                                            AsyncImage(
                                                model = ImageRequest.Builder(context)
                                                    .data(epSlide.thumbnailUri)
                                                    .crossfade(true)
                                                    .build(),
                                                contentDescription = null,
                                                modifier = Modifier.fillMaxSize(),
                                                contentScale = ContentScale.Crop,
                                            )
                                        }
                                    }

                                    Spacer(modifier = Modifier.width(12.dp))

                                    Column(modifier = Modifier.weight(1f)) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                                        ) {
                                            Surface(
                                                shape = RoundedCornerShape(6.dp),
                                                color = if (isCurrent) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.secondaryContainer,
                                            ) {
                                                Text(
                                                    text = "#${idx + 1}",
                                                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                                    color = if (isCurrent) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSecondaryContainer,
                                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                                )
                                            }
                                            if (isCurrent) {
                                                Text(
                                                    text = stringResource(R.string.player_now_playing),
                                                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                                    color = MaterialTheme.colorScheme.primary,
                                                )
                                            }
                                            if (epSlide.fileSize > 0L) {
                                                Text(
                                                    text = DownloadFormatUtils.formatBytes(epSlide.fileSize),
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                )
                                            }
                                        }
                                        Spacer(modifier = Modifier.height(3.dp))
                                        Text(
                                            text = epSlide.fileName,
                                            style = MaterialTheme.typography.bodyMedium.copy(
                                                fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.Medium,
                                            ),
                                            color = MaterialTheme.colorScheme.onSurface,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }

                                    if (isCurrent) {
                                        Icon(
                                            imageVector = Icons.Default.PlayArrow,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.size(22.dp),
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // Dual-Boost Information Dialog (muncul saat badge Dual-Boost ditekan)
        if (showDualBoostDialog) {
            AlertDialog(
                onDismissRequest = { showDualBoostDialog = false },
                icon = {
                    Icon(
                        imageVector = Icons.Default.Bolt,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(32.dp),
                    )
                },
                title = {
                    Text(
                        text = stringResource(R.string.dual_boost_dialog_title),
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                    )
                },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = MaterialTheme.colorScheme.primaryContainer,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(8.dp)
                                        .background(MaterialTheme.colorScheme.primary, CircleShape),
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = stringResource(R.string.dual_boost_dialog_status_active),
                                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                                )
                            }
                        }
                        Text(
                            text = stringResource(R.string.dual_boost_dialog_desc),
                            style = MaterialTheme.typography.bodyMedium,
                            lineHeight = 20.sp,
                        )
                    }
                },
                confirmButton = {
                    Button(
                        onClick = { showDualBoostDialog = false },
                        shape = RoundedCornerShape(10.dp),
                    ) {
                        Text(stringResource(R.string.dual_boost_dialog_btn))
                    }
                },
            )
        }

        if (showSleepTimerSheet) {
            val isTimerArmed = sleepTimerDeadlineElapsedMs != null || sleepTimerEndOfEpisode
            SleepTimerBottomSheet(
                isActive = isTimerArmed,
                remainingMs = sleepTimerRemainingMs,
                endOfCurrentItem = sleepTimerEndOfEpisode,
                endOfItemLabel = stringResource(R.string.sleep_timer_end_of_episode),
                onSelectMinutes = { minutes ->
                    sleepTimerEndOfEpisode = false
                    val durMs = minutes.coerceIn(1, 720) * 60_000L
                    sleepTimerDeadlineElapsedMs = android.os.SystemClock.elapsedRealtime() + durMs
                    sleepTimerRemainingMs = durMs
                },
                onExtend5Minutes = {
                    val now = android.os.SystemClock.elapsedRealtime()
                    val base = maxOf(now, sleepTimerDeadlineElapsedMs ?: now)
                    val nextDeadline = base + 5 * 60_000L
                    sleepTimerEndOfEpisode = false
                    sleepTimerDeadlineElapsedMs = nextDeadline
                    sleepTimerRemainingMs = (nextDeadline - now).coerceAtLeast(0L)
                },
                onSelectEndOfItem = {
                    sleepTimerDeadlineElapsedMs = null
                    sleepTimerRemainingMs = 0L
                    sleepTimerEndOfEpisode = true
                },
                onCancelTimer = {
                    sleepTimerDeadlineElapsedMs = null
                    sleepTimerRemainingMs = 0L
                    sleepTimerEndOfEpisode = false
                },
                onDismiss = { showSleepTimerSheet = false },
            )
        }

        // Dialog Pemilihan Durasi Lewati (Skip Duration)
        if (showSkipDurationDialog) {
            PlayerSkipDurationDialog(
                currentSkipDurationMs = skipDurationMs,
                onSkipDurationSelected = { durationMs ->
                    skipDurationMs = durationMs
                    UserPreferencesRepository.savePlayerSkipDurationMsSync(context, durationMs)
                },
                onDismissRequest = { showSkipDurationDialog = false },
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ImageCarouselSlide(
    slides: List<MediaSlide>,
    pagerState: androidx.compose.foundation.pager.PagerState,
    onBackPressed: () -> Unit,
    onOpenExternal: () -> Unit,
    onShare: () -> Unit,
    onInfoRequested: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    var showControls by remember { mutableStateOf(true) }
    val currentSlide = slides[pagerState.currentPage]

    Box(
        modifier = modifier.fillMaxSize(),
    ) {
        HorizontalPager(
            state = pagerState,
            modifier = Modifier.fillMaxSize(),
        ) { page ->
            val slide = slides[page]
            ZoomableImage(
                mediaUri = slide.mediaUri,
                onTap = { showControls = !showControls },
            )
        }

        // Top App Bar
        AnimatedVisibility(
            visible = showControls,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.align(Alignment.TopCenter),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(Color.Black.copy(alpha = 0.75f), Color.Transparent),
                        )
                    )
                    .windowInsetsPadding(
                        WindowInsets.safeDrawing.only(
                            WindowInsetsSides.Top + WindowInsetsSides.Horizontal
                        )
                    )
                    .padding(horizontal = 8.dp, vertical = 12.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(onClick = onBackPressed) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.action_back),
                            tint = Color.White,
                        )
                    }

                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .padding(horizontal = 8.dp),
                    ) {
                        Text(
                            text = currentSlide.fileName,
                            color = Color.White,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 15.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )

                        if (slides.size > 1) {
                            Text(
                                text = stringResource(
                                    R.string.carousel_slide_indicator,
                                    pagerState.currentPage + 1,
                                    slides.size,
                                ),
                                color = MaterialTheme.colorScheme.primary,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Medium,
                            )
                        }
                    }

                    IconButton(onClick = onShare) {
                        Icon(
                            imageVector = Icons.Default.Share,
                            contentDescription = stringResource(R.string.action_share),
                            tint = Color.White,
                        )
                    }

                    IconButton(onClick = onInfoRequested) {
                        Icon(
                            imageVector = Icons.Outlined.Info,
                            contentDescription = stringResource(R.string.action_file_info),
                            tint = Color.White,
                        )
                    }

                    IconButton(onClick = onOpenExternal) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.OpenInNew,
                            contentDescription = stringResource(R.string.action_open_external),
                            tint = Color.White,
                        )
                    }
                }
            }
        }

        // Bottom Dots Indicator (Jika terdapat lebih dari 1 slide carousel)
        if (slides.size > 1 && showControls) {
            Row(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .windowInsetsPadding(
                        WindowInsets.safeDrawing.only(
                            WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal
                        )
                    )
                    .padding(bottom = 24.dp)
                    .background(Color.Black.copy(alpha = 0.5f), RoundedCornerShape(16.dp))
                    .padding(horizontal = 12.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                repeat(slides.size) { index ->
                    val isSelected = pagerState.currentPage == index
                    Box(
                        modifier = Modifier
                            .size(if (isSelected) 8.dp else 6.dp)
                            .clip(CircleShape)
                            .background(
                                if (isSelected) MaterialTheme.colorScheme.primary
                                else Color.White.copy(alpha = 0.4f)
                            ),
                    )
                }
            }
        }
    }
}

@Composable
fun ZoomableImage(
    mediaUri: String,
    onTap: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var scale by remember { mutableFloatStateOf(1f) }
    var offset by remember { mutableStateOf(Offset.Zero) }

    val transformState = rememberTransformableState { zoomChange, panChange, _ ->
        scale = (scale * zoomChange).coerceIn(1f, 5f)
        offset = if (scale > 1f) offset + panChange else Offset.Zero
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .pointerInput(Unit) {
                detectTapGestures(
                    onDoubleTap = {
                        if (scale > 1f) {
                            scale = 1f
                            offset = Offset.Zero
                        } else {
                            scale = 2.5f
                        }
                    },
                    onTap = { onTap() },
                )
            }
            .graphicsLayer(
                scaleX = scale,
                scaleY = scale,
                translationX = offset.x,
                translationY = offset.y,
            )
            .transformable(
                state = transformState,
                canPan = { scale > 1.05f },
            ),
        contentAlignment = Alignment.Center,
    ) {
        AsyncImage(
            model = ImageRequest.Builder(LocalContext.current)
                .data(mediaUri)
                .crossfade(true)
                .build(),
            contentDescription = null,
            contentScale = ContentScale.Fit,
            modifier = Modifier.fillMaxSize(),
        )
    }
}

private val AUDIO_YT_ID_REGEX = Regex(
    "(?:youtube\\.com/(?:watch\\?v=|shorts/|live/|embed/)|youtu\\.be/)([A-Za-z0-9_-]{11})"
)

private fun extractAudioYouTubeThumbUrl(sourceUrl: String?): String? {
    val raw = sourceUrl?.trim().orEmpty()
    if (raw.isEmpty()) return null
    val videoId = AUDIO_YT_ID_REGEX.find(raw)?.groupValues?.getOrNull(1) ?: return null
    return "https://i.ytimg.com/vi/$videoId/hqdefault.jpg"
}

@Composable
fun AudioPlayerSlide(
    slide: MediaSlide,
    onBackPressed: () -> Unit,
    onOpenExternal: () -> Unit,
    onShare: () -> Unit,
    onInfoRequested: () -> Unit = {},
    headers: Map<String, String>? = null,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val headersJson = remember(headers) {
        if (!headers.isNullOrEmpty()) {
            org.json.JSONObject(headers).toString()
        } else null
    }
    val existingSameTrackPlayer = remember(slide.mediaUri) {
        val player = PlaybackService.activePlayer
        val activeUri = player?.currentMediaItem?.localConfiguration?.uri?.toString()
        if (player != null && activeUri == slide.mediaUri && player.playbackState != Player.STATE_IDLE) {
            player
        } else {
            null
        }
    }
    var isPlaying by remember(slide.mediaUri) {
        mutableStateOf(existingSameTrackPlayer?.isPlaying == true)
    }
    var currentPositionMs by remember(slide.mediaUri) {
        mutableLongStateOf(existingSameTrackPlayer?.currentPosition?.coerceAtLeast(0L) ?: 0L)
    }
    var durationMs by remember(slide.mediaUri) {
        mutableLongStateOf(existingSameTrackPlayer?.duration?.takeIf { it > 0L } ?: 0L)
    }
    var isDraggingSlider by remember { mutableStateOf(false) }
    var sliderPositionMs by remember { mutableLongStateOf(0L) }
    var playbackSpeed by remember(slide.mediaUri) {
        mutableFloatStateOf(existingSameTrackPlayer?.playbackParameters?.speed ?: 1.0f)
    }
    var showSpeedDialog by remember { mutableStateOf(false) }
    var showLyricsSheet by remember { mutableStateOf(false) }
    var showSleepTimerSheet by remember { mutableStateOf(false) }
    val repeatMode by PlaybackService.repeatMode.collectAsState()
    val sleepTimerState by PlaybackService.sleepTimerState.collectAsState()

    val initialArtworkUrl = remember(slide.thumbnailUri, slide.sourceUrl) {
        val candidate = slide.thumbnailUri?.takeIf { uri ->
            uri.isNotBlank() &&
                !uri.startsWith("content://media/external/audio") &&
                !uri.endsWith(".mp3", ignoreCase = true) &&
                !uri.endsWith(".m4a", ignoreCase = true) &&
                !uri.endsWith(".opus", ignoreCase = true) &&
                !uri.endsWith(".ogg", ignoreCase = true) &&
                !uri.endsWith(".wav", ignoreCase = true) &&
                !uri.endsWith(".flac", ignoreCase = true)
        }
        candidate ?: extractAudioYouTubeThumbUrl(slide.sourceUrl)
    }
    var embeddedArtworkBytes by remember(slide.mediaUri) { mutableStateOf<ByteArray?>(null) }
    var artworkLoadFailed by remember(slide.mediaUri, initialArtworkUrl) { mutableStateOf(false) }

    LaunchedEffect(slide.mediaUri, initialArtworkUrl, artworkLoadFailed) {
        if (initialArtworkUrl == null || artworkLoadFailed) {
            embeddedArtworkBytes = withContext(Dispatchers.IO) {
                val retriever = MediaMetadataRetriever()
                try {
                    retriever.setDataSource(context, Uri.parse(slide.mediaUri))
                    retriever.embeddedPicture
                } catch (_: Exception) {
                    null
                } finally {
                    try {
                        retriever.release()
                    } catch (_: Exception) {
                    }
                }
            }
        }
    }

    val dynamicIslandEnabled by remember {
        UserPreferencesRepository.observeMusicDynamicIslandEnabled(context)
    }.collectAsState()

    val discAngleState = rememberSynchronizedDiscAngle(
        isActive = true,
        isPlaying = isPlaying,
    )

    val discEntryScale = remember(slide.mediaUri) {
        Animatable(if (dynamicIslandEnabled) 0.76f else 1f)
    }
    val discEntryAlpha = remember(slide.mediaUri) {
        Animatable(if (dynamicIslandEnabled) 0f else 1f)
    }
    LaunchedEffect(slide.mediaUri, dynamicIslandEnabled) {
        if (!dynamicIslandEnabled) {
            discEntryScale.snapTo(1f)
            discEntryAlpha.snapTo(1f)
            return@LaunchedEffect
        }
        launch {
            discEntryAlpha.animateTo(1f, animationSpec = tween(durationMillis = 200))
        }
        launch {
            discEntryScale.animateTo(
                targetValue = 1f,
                animationSpec = spring(
                    dampingRatio = 0.78f,
                    stiffness = Spring.StiffnessMediumLow,
                ),
            )
        }
    }

    DisposableEffect(slide.mediaUri, headersJson) {
        val player = PlaybackService.activePlayer
        val activeUri = player?.currentMediaItem?.localConfiguration?.uri?.toString()
        val isSameActiveTrack = player != null &&
            activeUri == slide.mediaUri &&
            player.playbackState != Player.STATE_IDLE
        if (!isSameActiveTrack) {
            PlaybackService.startAudioPlayback(
                context = context,
                uri = Uri.parse(slide.mediaUri),
                title = slide.fileName,
                headersJson = headersJson,
                thumbnailUri = slide.thumbnailUri ?: initialArtworkUrl,
            )
        }
        onDispose {
            // Biarkan service tetap memutar di latar belakang jika sedang berjalan
        }
    }

    LaunchedEffect(Unit) {
        while (true) {
            val player = PlaybackService.activePlayer
            if (player != null) {
                isPlaying = player.isPlaying
                if (!isDraggingSlider) {
                    currentPositionMs = player.currentPosition.coerceAtLeast(0L)
                }
                if (player.duration > 0) {
                    durationMs = player.duration
                }
            }
            delay(250)
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    colors = listOf(
                        Color(0xFF1E1E2E),
                        Color(0xFF0F0F17),
                    )
                )
            )
            .safeDrawingPadding(),
    ) {
        // Top App Bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onBackPressed) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = stringResource(R.string.action_back),
                    tint = Color.White,
                )
            }

            Text(
                text = stringResource(R.string.audio_player_title),
                color = Color.White,
                fontWeight = FontWeight.SemiBold,
                fontSize = 16.sp,
                modifier = Modifier
                    .weight(1f)
                    .padding(horizontal = 8.dp),
            )

            // Lyrics Sheet Toggle
            IconButton(onClick = { showLyricsSheet = true }) {
                Icon(
                    imageVector = Icons.Default.Lyrics,
                    contentDescription = stringResource(R.string.lyrics_tab_lyrics),
                    tint = Color.White,
                )
            }

            // Sleep Timer Toggle
            IconButton(onClick = { showSleepTimerSheet = true }) {
                Icon(
                    imageVector = Icons.Default.Bedtime,
                    contentDescription = stringResource(R.string.sleep_timer_title),
                    tint = if (sleepTimerState.isActive) MaterialTheme.colorScheme.primary else Color.White,
                )
            }

            // Playback Speed Toggle
            IconButton(onClick = { showSpeedDialog = true }) {
                Text(
                    text = "${playbackSpeed}x",
                    color = if (playbackSpeed != 1.0f) MaterialTheme.colorScheme.primary else Color.White,
                    fontWeight = FontWeight.Bold,
                    fontSize = 12.sp,
                )
            }

            IconButton(onClick = onShare) {
                Icon(
                    imageVector = Icons.Default.Share,
                    contentDescription = stringResource(R.string.action_share),
                    tint = Color.White,
                )
            }

            IconButton(onClick = onInfoRequested) {
                Icon(
                    imageVector = Icons.Outlined.Info,
                    contentDescription = stringResource(R.string.action_file_info),
                    tint = Color.White,
                )
            }

            IconButton(onClick = onOpenExternal) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.OpenInNew,
                    contentDescription = stringResource(R.string.action_open_external),
                    tint = Color.White,
                )
            }
        }

        Spacer(modifier = Modifier.weight(1f))

        if (dynamicIslandEnabled) {
            // Compact Dynamic Island Status Pill
            Surface(
                shape = RoundedCornerShape(50),
                color = Color(0xFF0E1018),
                border = BorderStroke(
                    1.dp,
                    if (isPlaying) MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)
                    else Color.White.copy(alpha = 0.14f),
                ),
                modifier = Modifier
                    .align(Alignment.CenterHorizontally)
                    .clickable { showSpeedDialog = true },
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (isPlaying) {
                        MiniIslandEqualizer(
                            barColor = MaterialTheme.colorScheme.primary,
                            peakColor = Color.White,
                            isPlaying = isPlaying,
                        )
                    } else {
                        Box(
                            modifier = Modifier
                                .size(7.dp)
                                .clip(CircleShape)
                                .background(Color.White.copy(alpha = 0.45f)),
                        )
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = stringResource(
                            if (isPlaying) R.string.mini_player_playing else R.string.mini_player_paused
                        ),
                        color = Color.White.copy(alpha = 0.9f),
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "• ${playbackSpeed}x",
                        color = if (playbackSpeed != 1.0f) MaterialTheme.colorScheme.primary else Color.White.copy(alpha = 0.65f),
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }

            Spacer(modifier = Modifier.height(22.dp))
        }

        // Center Rotating Vinyl / Music Disc with lightweight radial glow & spring bloom
        val artworkData: Any? = when {
            !artworkLoadFailed && initialArtworkUrl != null -> initialArtworkUrl
            embeddedArtworkBytes != null -> embeddedArtworkBytes
            else -> null
        }
        val glowColor = MaterialTheme.colorScheme.primary
        Box(
            modifier = Modifier
                .size(if (dynamicIslandEnabled) 252.dp else 220.dp)
                .align(Alignment.CenterHorizontally)
                .graphicsLayer {
                    scaleX = discEntryScale.value
                    scaleY = discEntryScale.value
                    alpha = discEntryAlpha.value
                }
                .then(
                    if (dynamicIslandEnabled) {
                        Modifier.background(
                            brush = Brush.radialGradient(
                                colors = listOf(
                                    glowColor.copy(alpha = if (isPlaying) 0.24f else 0.10f),
                                    Color.Transparent,
                                )
                            ),
                            shape = CircleShape,
                        )
                    } else {
                        Modifier
                    }
                ),
            contentAlignment = Alignment.Center,
        ) {
            Box(
                modifier = Modifier
                    .size(220.dp)
                    .clip(CircleShape)
                    .background(Color(0xFF262638), CircleShape)
                    .padding(8.dp),
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .clip(CircleShape)
                        .background(Color(0xFF151520), CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    if (artworkData != null) {
                        AsyncImage(
                            model = ImageRequest.Builder(context)
                                .data(artworkData)
                                .crossfade(true)
                                .build(),
                            contentDescription = slide.fileName,
                            contentScale = ContentScale.Crop,
                            onError = {
                                if (artworkData === initialArtworkUrl) {
                                    artworkLoadFailed = true
                                } else {
                                    embeddedArtworkBytes = null
                                }
                            },
                            modifier = Modifier
                                .fillMaxSize()
                                .graphicsLayer { rotationZ = discAngleState.floatValue },
                        )
                        Image(
                            painter = painterResource(id = R.drawable.cd_disc_sheen),
                            contentDescription = null,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize(),
                        )
                        Box(
                            modifier = Modifier
                                .size(34.dp)
                                .clip(CircleShape)
                                .background(Color(0xCC0F0F17)),
                            contentAlignment = Alignment.Center,
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(14.dp)
                                    .clip(CircleShape)
                                    .background(Color(0xFF0A0A10)),
                            )
                        }
                    } else {
                        Icon(
                            imageVector = Icons.Default.Audiotrack,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(64.dp),
                        )
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(32.dp))

        // Track Title & Platform Info
        Text(
            text = slide.fileName,
            color = Color.White,
            fontWeight = FontWeight.Bold,
            fontSize = 18.sp,
            textAlign = TextAlign.Center,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp),
        )

        Spacer(modifier = Modifier.weight(1f))

        // Seekbar & Durations
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp),
        ) {
            val displayPos = if (isDraggingSlider) {
                sliderPositionMs.coerceIn(0L, durationMs.coerceAtLeast(0L))
            } else if (durationMs > 0L) {
                currentPositionMs.coerceIn(0L, durationMs)
            } else {
                0L
            }
            SleekMusicSeekBar(
                positionMs = displayPos,
                durationMs = durationMs,
                isPlaying = isPlaying,
                isResolving = durationMs <= 0L,
                lightOnDark = true,
                onSeekPreview = { ms ->
                    isDraggingSlider = true
                    sliderPositionMs = ms
                },
                onSeekCommit = { ms ->
                    PlaybackService.activePlayer?.seekTo(ms)
                    currentPositionMs = ms
                    isDraggingSlider = false
                },
                onSeekCancel = {
                    isDraggingSlider = false
                },
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = DownloadFormatUtils.formatDuration(displayPos),
                    style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                    color = Color.White.copy(alpha = 0.72f),
                    fontSize = 12.sp,
                )
                Text(
                    text = if (durationMs > 0L) DownloadFormatUtils.formatDuration(durationMs) else "--:--",
                    style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                    color = Color.White.copy(alpha = 0.72f),
                    fontSize = 12.sp,
                )
            }
        }

        Spacer(modifier = Modifier.height(16.dp))

        // Playback Controls
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 36.dp),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val audioSkipMs = remember { UserPreferencesRepository.getPlayerSkipDurationMsSync(context) }
            val audioSkipSec = (audioSkipMs / 1000).toInt().coerceAtLeast(1)
            val isRepeatOne = repeatMode == AudioRepeatMode.ONE

            Spacer(modifier = Modifier.size(40.dp))
            Spacer(modifier = Modifier.width(12.dp))

            IconButton(
                onClick = {
                    PlaybackService.activePlayer?.let { player ->
                        val newPos = (player.currentPosition - audioSkipMs).coerceAtLeast(0L)
                        player.seekTo(newPos)
                        currentPositionMs = newPos
                    }
                },
                modifier = Modifier
                    .size(48.dp)
                    .background(Color.White.copy(alpha = 0.1f), CircleShape),
            ) {
                SkipSeekIcon(
                    seconds = audioSkipSec,
                    isForward = false,
                    contentDescription = stringResource(R.string.player_rewind_seconds, audioSkipSec),
                    tint = Color.White,
                    modifier = Modifier.size(24.dp),
                )
            }

            Spacer(modifier = Modifier.width(24.dp))

            IconButton(
                onClick = {
                    val player = PlaybackService.activePlayer
                    if (player != null) {
                        if (player.isPlaying) {
                            player.pause()
                            isPlaying = false
                        } else {
                            if (player.playbackState == androidx.media3.common.Player.STATE_ENDED) {
                                player.seekTo(0L)
                            }
                            player.play()
                            isPlaying = true
                        }
                    } else {
                        PlaybackService.startAudioPlayback(
                            context = context,
                            uri = Uri.parse(slide.mediaUri),
                            title = slide.fileName,
                            headersJson = headersJson,
                            thumbnailUri = slide.thumbnailUri ?: initialArtworkUrl,
                        )
                    }
                },
                modifier = Modifier
                    .size(64.dp)
                    .background(MaterialTheme.colorScheme.primary, CircleShape),
            ) {
                Icon(
                    imageVector = if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                    contentDescription = stringResource(
                        if (isPlaying) R.string.action_pause else R.string.watch_queue_play
                    ),
                    tint = MaterialTheme.colorScheme.onPrimary,
                    modifier = Modifier.size(36.dp),
                )
            }

            Spacer(modifier = Modifier.width(24.dp))

            IconButton(
                onClick = {
                    PlaybackService.activePlayer?.let { player ->
                        val maxPos = if (durationMs > 0) durationMs else player.duration
                        val rawTarget = player.currentPosition + audioSkipMs
                        val newPos = if (maxPos > 0L) rawTarget.coerceAtMost(maxPos) else rawTarget.coerceAtLeast(0L)
                        player.seekTo(newPos)
                        currentPositionMs = newPos
                    }
                },
                modifier = Modifier
                    .size(48.dp)
                    .background(Color.White.copy(alpha = 0.1f), CircleShape),
            ) {
                SkipSeekIcon(
                    seconds = audioSkipSec,
                    isForward = true,
                    contentDescription = stringResource(R.string.player_forward_seconds, audioSkipSec),
                    tint = Color.White,
                    modifier = Modifier.size(24.dp),
                )
            }

            Spacer(modifier = Modifier.width(12.dp))

            IconButton(
                onClick = {
                    val nextMode = PlaybackService.cycleRepeatMode(singleTrackOnly = true)
                    val msgRes = if (nextMode == AudioRepeatMode.ONE) {
                        R.string.music_repeat_one
                    } else {
                        R.string.music_repeat_off
                    }
                    android.widget.Toast.makeText(
                        context,
                        context.getString(msgRes),
                        android.widget.Toast.LENGTH_SHORT,
                    ).show()
                },
                modifier = Modifier
                    .size(40.dp)
                    .background(
                        if (isRepeatOne) MaterialTheme.colorScheme.primary.copy(alpha = 0.24f) else Color.White.copy(alpha = 0.08f),
                        CircleShape,
                    ),
            ) {
                Icon(
                    imageVector = if (isRepeatOne) Icons.Default.RepeatOne else Icons.Default.Repeat,
                    contentDescription = stringResource(
                        if (isRepeatOne) R.string.music_repeat_one else R.string.music_repeat_off
                    ),
                    tint = if (isRepeatOne) MaterialTheme.colorScheme.primary else Color.White.copy(alpha = 0.72f),
                    modifier = Modifier.size(20.dp),
                )
            }
        }

        if (showLyricsSheet) {
            var resolvedLyricsTitle by remember(slide.mediaUri, slide.fileName) { mutableStateOf(slide.fileName) }
            var resolvedLyricsArtist by remember(slide.mediaUri, slide.fileName) { mutableStateOf("") }
            LaunchedEffect(slide.mediaUri) {
                val extracted = withContext(Dispatchers.IO) {
                    val retriever = android.media.MediaMetadataRetriever()
                    try {
                        val parsedUri = Uri.parse(slide.mediaUri)
                        if (parsedUri.scheme == "content" || parsedUri.scheme == "file") {
                            retriever.setDataSource(context, parsedUri)
                        } else if (!slide.mediaUri.startsWith("http", ignoreCase = true)) {
                            retriever.setDataSource(slide.mediaUri)
                        } else {
                            return@withContext null
                        }
                        val metaTitle = retriever.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_TITLE)?.trim()
                        val metaArtist = retriever.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_ARTIST)?.trim()
                            ?: retriever.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_ALBUMARTIST)?.trim()
                        metaTitle to metaArtist
                    } catch (_: Exception) {
                        null
                    } finally {
                        runCatching { retriever.release() }
                    }
                }
                if (extracted != null) {
                    extracted.first?.takeIf { it.isNotBlank() }?.let { resolvedLyricsTitle = it }
                    extracted.second?.takeIf { it.isNotBlank() }?.let { resolvedLyricsArtist = it }
                }
            }
            TrackLyricsBottomSheet(
                trackTitle = resolvedLyricsTitle,
                trackArtist = resolvedLyricsArtist,
                durationSec = durationMs.takeIf { it > 0L }?.let { (it / 1000L).toInt() },
                isPlaying = isPlaying,
                onDismiss = { showLyricsSheet = false },
            )
        }

        // Speed Selection Dialog
        if (showSpeedDialog) {
            PlaybackSpeedDialog(
                playbackSpeed = playbackSpeed,
                onSpeedSelected = { spd ->
                    playbackSpeed = spd
                    PlaybackService.activePlayer?.setPlaybackSpeed(spd)
                },
                onDismissRequest = { showSpeedDialog = false },
            )
        }

        if (showSleepTimerSheet) {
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
    }
}

@Composable
private fun PlaybackSpeedDialog(
    playbackSpeed: Float,
    onSpeedSelected: (Float) -> Unit,
    onDismissRequest: () -> Unit,
    speedOptions: List<Float> = listOf(0.5f, 0.75f, 1.0f, 1.25f, 1.5f, 2.0f),
) {
    val configuration = LocalConfiguration.current
    val isLandscape = configuration.orientation == Configuration.ORIENTATION_LANDSCAPE

    AlertDialog(
        onDismissRequest = onDismissRequest,
        title = {
            Text(
                text = stringResource(R.string.player_speed_title),
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
            )
        },
        text = {
            if (isLandscape) {
                val half = (speedOptions.size + 1) / 2
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        speedOptions.take(half).forEach { spd ->
                            SpeedOptionItem(
                                speed = spd,
                                isSelected = playbackSpeed == spd,
                                onClick = {
                                    onSpeedSelected(spd)
                                    onDismissRequest()
                                },
                            )
                        }
                    }
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        speedOptions.drop(half).forEach { spd ->
                            SpeedOptionItem(
                                speed = spd,
                                isSelected = playbackSpeed == spd,
                                onClick = {
                                    onSpeedSelected(spd)
                                    onDismissRequest()
                                },
                            )
                        }
                    }
                }
            } else {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    speedOptions.forEach { spd ->
                        SpeedOptionItem(
                            speed = spd,
                            isSelected = playbackSpeed == spd,
                            onClick = {
                                onSpeedSelected(spd)
                                onDismissRequest()
                            },
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismissRequest) {
                Text(stringResource(R.string.cancel))
            }
        },
    )
}

@Composable
private fun SpeedOptionItem(
    speed: Float,
    isSelected: Boolean,
    onClick: () -> Unit,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 4.dp, vertical = 2.dp),
    ) {
        RadioButton(
            selected = isSelected,
            onClick = null,
        )
        Spacer(modifier = Modifier.width(6.dp))
        Text(
            text = "${speed}x" + if (speed == 1.0f) " (Normal)" else "",
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal,
            color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
        )
    }
}

@Composable
private fun PlayerSkipDurationDialog(
    currentSkipDurationMs: Long,
    onSkipDurationSelected: (Long) -> Unit,
    onDismissRequest: () -> Unit,
    skipOptions: List<Long> = listOf(5000L, 10000L, 15000L, 30000L),
) {
    val configuration = LocalConfiguration.current
    val isLandscape = configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
    val isCustomSelected = currentSkipDurationMs !in skipOptions
    var showCustomInput by remember { mutableStateOf(isCustomSelected) }
    var customInputText by remember {
        mutableStateOf(if (isCustomSelected) (currentSkipDurationMs / 1000).toString() else "")
    }

    AlertDialog(
        onDismissRequest = onDismissRequest,
        title = {
            Text(
                text = stringResource(R.string.player_skip_duration_dialog_title),
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
            )
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                if (isLandscape) {
                    val half = (skipOptions.size + 1) / 2
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            skipOptions.take(half).forEach { durationMs ->
                                SkipOptionItem(
                                    durationMs = durationMs,
                                    isSelected = currentSkipDurationMs == durationMs && !showCustomInput,
                                    onClick = {
                                        onSkipDurationSelected(durationMs)
                                        onDismissRequest()
                                    },
                                )
                            }
                        }
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            skipOptions.drop(half).forEach { durationMs ->
                                SkipOptionItem(
                                    durationMs = durationMs,
                                    isSelected = currentSkipDurationMs == durationMs && !showCustomInput,
                                    onClick = {
                                        onSkipDurationSelected(durationMs)
                                        onDismissRequest()
                                    },
                                )
                            }
                        }
                    }
                } else {
                    skipOptions.forEach { durationMs ->
                        SkipOptionItem(
                            durationMs = durationMs,
                            isSelected = currentSkipDurationMs == durationMs && !showCustomInput,
                            onClick = {
                                onSkipDurationSelected(durationMs)
                                onDismissRequest()
                            },
                        )
                    }
                }

                // Opsi Kustom
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .clickable {
                            showCustomInput = true
                            if (customInputText.isEmpty()) {
                                customInputText = (currentSkipDurationMs / 1000).toString()
                            }
                        }
                        .padding(horizontal = 4.dp, vertical = 2.dp),
                ) {
                    RadioButton(
                        selected = isCustomSelected || showCustomInput,
                        onClick = {
                            showCustomInput = true
                            if (customInputText.isEmpty()) {
                                customInputText = (currentSkipDurationMs / 1000).toString()
                            }
                        },
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = if (isCustomSelected && !showCustomInput) {
                            "${stringResource(R.string.player_skip_custom)} (${currentSkipDurationMs / 1000}s)"
                        } else {
                            stringResource(R.string.player_skip_custom)
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = if (isCustomSelected || showCustomInput) FontWeight.Bold else FontWeight.Normal,
                        color = if (isCustomSelected || showCustomInput) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                    )
                }

                if (showCustomInput) {
                    Spacer(modifier = Modifier.height(4.dp))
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
                                val finalMs = validSec * 1000L
                                onSkipDurationSelected(finalMs)
                                onDismissRequest()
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
            TextButton(onClick = onDismissRequest) {
                Text(stringResource(R.string.cancel))
            }
        },
    )
}

@Composable
private fun SkipSeekIcon(
    seconds: Int,
    isForward: Boolean,
    contentDescription: String?,
    tint: Color,
    modifier: Modifier = Modifier,
) {
    when (seconds) {
        5 -> Icon(
            imageVector = if (isForward) Icons.Default.Forward5 else Icons.Default.Replay5,
            contentDescription = contentDescription,
            tint = tint,
            modifier = modifier,
        )
        10 -> Icon(
            imageVector = if (isForward) Icons.Default.Forward10 else Icons.Default.Replay10,
            contentDescription = contentDescription,
            tint = tint,
            modifier = modifier,
        )
        30 -> Icon(
            imageVector = if (isForward) Icons.Default.Forward30 else Icons.Default.Replay30,
            contentDescription = contentDescription,
            tint = tint,
            modifier = modifier,
        )
        else -> Box(
            modifier = modifier,
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = Icons.Default.Replay,
                contentDescription = contentDescription,
                tint = tint,
                modifier = Modifier
                    .fillMaxSize()
                    .then(if (isForward) Modifier.graphicsLayer(scaleX = -1f) else Modifier),
            )
            Text(
                text = seconds.toString(),
                color = tint,
                fontSize = when {
                    seconds >= 100 -> 7.sp
                    seconds >= 10 -> 8.5.sp
                    else -> 9.5.sp
                },
                fontWeight = FontWeight.ExtraBold,
                maxLines = 1,
                softWrap = false,
                modifier = Modifier.padding(top = 3.dp),
            )
        }
    }
}

@Composable
private fun SkipOptionItem(
    durationMs: Long,
    isSelected: Boolean,
    onClick: () -> Unit,
) {
    val sec = (durationMs / 1000).toInt()
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 4.dp, vertical = 2.dp),
    ) {
        RadioButton(
            selected = isSelected,
            onClick = null,
        )
        Spacer(modifier = Modifier.width(6.dp))
        Text(
            text = stringResource(R.string.player_skip_seconds_format, sec),
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal,
            color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
        )
    }
}

private fun readSystemBrightnessNormalized(context: Context): Float {
    return try {
        val raw = android.provider.Settings.System.getInt(
            context.contentResolver,
            android.provider.Settings.System.SCREEN_BRIGHTNESS,
            128,
        )
        val maxResId = context.resources.getIdentifier(
            "config_screenBrightnessSettingMaximum",
            "integer",
            "android",
        )
        val maxSetting = if (maxResId != 0) {
            runCatching { context.resources.getInteger(maxResId) }.getOrDefault(255)
        } else {
            255
        }
        val effectiveMax = when {
            raw > maxSetting && raw <= 4095 -> 4095f
            raw > 4095 -> raw.toFloat()
            maxSetting > 0 -> maxSetting.toFloat()
            else -> 255f
        }
        (raw.toFloat() / effectiveMax).coerceIn(0.01f, 1.0f)
    } catch (_: Exception) {
        0.5f
    }
}

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
private fun applyPlayerSubtitleAppearance(
    playerView: PlayerView,
    stylePreset: SubtitleStylePreset,
    sizePreset: SubtitleSizePreset,
) {
    val subView = playerView.subtitleView ?: return
    val (bgColor, edgeType, edgeColor) = when (stylePreset) {
        SubtitleStylePreset.OUTLINE -> Triple(
            android.graphics.Color.TRANSPARENT,
            CaptionStyleCompat.EDGE_TYPE_OUTLINE,
            android.graphics.Color.BLACK,
        )
        SubtitleStylePreset.DROP_SHADOW -> Triple(
            android.graphics.Color.TRANSPARENT,
            CaptionStyleCompat.EDGE_TYPE_DROP_SHADOW,
            android.graphics.Color.BLACK,
        )
        SubtitleStylePreset.SEMI_TRANSPARENT -> Triple(
            android.graphics.Color.argb(150, 0, 0, 0),
            CaptionStyleCompat.EDGE_TYPE_DROP_SHADOW,
            android.graphics.Color.BLACK,
        )
        SubtitleStylePreset.BLACK_BOX -> Triple(
            android.graphics.Color.BLACK,
            CaptionStyleCompat.EDGE_TYPE_NONE,
            android.graphics.Color.TRANSPARENT,
        )
    }
    subView.setStyle(
        CaptionStyleCompat(
            android.graphics.Color.WHITE,
            bgColor,
            android.graphics.Color.TRANSPARENT,
            edgeType,
            edgeColor,
            android.graphics.Typeface.DEFAULT_BOLD,
        )
    )
    subView.setApplyEmbeddedStyles(true)
    subView.setApplyEmbeddedFontSizes(false)
    subView.setFractionalTextSize(sizePreset.fractionalTextSize)
}
