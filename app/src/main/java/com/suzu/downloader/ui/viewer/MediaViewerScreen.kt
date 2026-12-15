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
import com.suzu.downloader.ui.components.MusicSearchHeadsetWarningDialog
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
import com.suzu.downloader.data.model.MediaChapter
import com.suzu.downloader.data.model.SponsorSegment
import com.suzu.downloader.downloader.DownloadFormatUtils
import com.suzu.downloader.music.SponsorBlockClient
import com.suzu.downloader.sniffer.LocalLanMediaServer
import com.suzu.downloader.sniffer.MediaChapterParser
import com.suzu.downloader.sniffer.RarRelayClient
import com.suzu.downloader.ui.components.FileInfoBottomSheet
import com.suzu.downloader.ui.components.PcCastPickerBottomSheet
import com.suzu.downloader.ui.components.PcCastRemoteOverlay
import com.suzu.downloader.ui.components.launchPlaylistCastToPc
import com.suzu.downloader.ui.components.rememberSynchronizedDiscAngle
import com.suzu.downloader.util.MusicSearchHelper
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
                        com.suzu.downloader.sniffer.LocalZipStreamServer.attachDualNetwork(
                            cellularClient = null,
                            bufferedDurationMs = bufferedDurationMs,
                        )
                    },
                )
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
                // Pasang node pointerInput tanpa consume() agar tetap memblokir sibling di belakang
                // tanpa membatalkan gesture drag/slop child (swipe brightness/volume, zoom).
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
            // Pasang node pointerInput tanpa consume() agar tetap memblokir sibling di belakang
            // tanpa membatalkan gesture drag/slop child (swipe brightness/volume, zoom).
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
    var isLandscapeVideo by remember { mutableStateOf(false) }

    val safeInitialIndex = initialIndex.coerceIn(0, slides.lastIndex)
    var currentSlideIndex by remember { mutableIntStateOf(safeInitialIndex) }
    val safeSlideIndex = currentSlideIndex.coerceIn(0, slides.lastIndex)
    val currentSlide = slides[safeSlideIndex]

    LaunchedEffect(safeSlideIndex, currentSlide.mediaUri) {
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
    var bufferedPositionMs by remember { mutableLongStateOf(0L) }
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
    var isSearchingMusic by remember { mutableStateOf(false) }
    var showMusicSearchHeadsetDialog by remember { mutableStateOf(false) }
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
    val chapterMarkersEnabled by remember {
        UserPreferencesRepository.observeChapterMarkersEnabled(context)
    }.collectAsState()
    val sponsorBlockEnabled by remember {
        UserPreferencesRepository.observeSponsorBlockEnabled(context)
    }.collectAsState()
    val sponsorBlockAutoSkip by remember {
        UserPreferencesRepository.observeSponsorBlockAutoSkip(context)
    }.collectAsState()
    val sponsorBlockCategories by remember {
        UserPreferencesRepository.observeSponsorBlockCategories(context)
    }.collectAsState()

    var chapters by remember(currentSlide.mediaUri) { mutableStateOf<List<MediaChapter>>(emptyList()) }
    var showChaptersSheet by remember { mutableStateOf(false) }
    var sponsorSegments by remember(currentSlide.mediaUri) { mutableStateOf<List<SponsorSegment>>(emptyList()) }
    val autoSkippedSegmentUuids = remember(currentSlide.mediaUri) { mutableSetOf<String>() }
    var lastSkippedSegmentBanner by remember(currentSlide.mediaUri) { mutableStateOf<SponsorSegment?>(null) }
    var lastSkippedBannerSeq by remember { mutableIntStateOf(0) }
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

    LaunchedEffect(lastSkippedBannerSeq) {
        if (lastSkippedBannerSeq > 0 && lastSkippedSegmentBanner != null) {
            delay(4500L)
            lastSkippedSegmentBanner = null
        }
    }

    LaunchedEffect(currentSlide.mediaUri, currentSlide.sourceUrl, sponsorBlockEnabled, sponsorBlockCategories) {
        if (!sponsorBlockEnabled || sponsorBlockCategories.isEmpty()) {
            sponsorSegments = emptyList()
            return@LaunchedEffect
        }
        val videoId = SponsorBlockClient.extractYouTubeVideoId(currentSlide.sourceUrl, currentSlide.mediaUri)
        if (videoId == null) {
            sponsorSegments = emptyList()
            return@LaunchedEffect
        }
        sponsorSegments = SponsorBlockClient.fetchSegments(
            videoId = videoId,
            enabledCategories = sponsorBlockCategories,
        )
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
    var isSwitchingRarToDevice by remember { mutableStateOf(false) }
    var preferSoftwareDecoder by remember(slides) { mutableStateOf(false) }
    var resumeSlideIndexOnDecoderSwitch by remember(slides) { mutableIntStateOf(safeInitialIndex) }
    var resumePositionMsOnDecoderSwitch by remember(slides) { mutableLongStateOf(initialPositionMs.coerceAtLeast(0L)) }
    val rollingProgress by com.suzu.downloader.sniffer.LocalZipStreamServer.activeRollingProgress.collectAsState()
    val isCurrentRarRolling = currentSlide.mediaUri.contains("/rar-cache/")
    val currentRarToken = remember(currentSlide.mediaUri) {
        com.suzu.downloader.sniffer.LocalZipStreamServer.extractTokenFromLocalUri(currentSlide.mediaUri)
    }
    val isCurrentRarCompleted = isCurrentRarRolling &&
        (rollingProgress?.isCompleted == true ||
            com.suzu.downloader.sniffer.LocalZipStreamServer.isRollingSessionCompleted(currentRarToken))

    LaunchedEffect(currentSlide.mediaUri, chapterMarkersEnabled, durationMs, isCurrentRarCompleted) {
        if (!chapterMarkersEnabled || !currentSlide.isVideo) {
            chapters = emptyList()
            return@LaunchedEffect
        }
        val slideHeaders = headersMap[currentSlide.mediaUri].orEmpty()
        chapters = MediaChapterParser.extractChapters(
            context = context,
            mediaUri = currentSlide.mediaUri,
            headers = slideHeaders,
            durationHintMs = durationMs,
            forceRefresh = isCurrentRarCompleted,
        )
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
            rarSeekNoticeMessage = context.getString(R.string.player_rar_buffering_done)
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
                if (isSwitchingRarToDevice) return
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
                    try {
                        exoPlayer.stop()
                        exoPlayer.clearMediaItems()
                        exoPlayer.release()
                    } catch (_: Exception) {}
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
                    exoPlayer.prepare()
                    if (resumePos > 0L) {
                        exoPlayer.seekTo(resumePos)
                    }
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
        exoPlayer.playWhenReady = initialPlayWhenReady && activeCastRelay == null && savedCastHostPort.isNullOrBlank()

        val observer = LifecycleEventObserver { _, event ->
            val isActivityInPiP = activity?.isInPictureInPictureMode == true || isInPiP
            if (event == Lifecycle.Event.ON_RESUME) {
                if (isSearchingMusic) {
                    isSearchingMusic = false
                    MusicSearchHelper.stopActiveSession()
                    PlaybackService.setSearchingMusicMode(false)
                    onNavigatingAway(false)
                }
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
            if (event == Lifecycle.Event.ON_STOP && !isActivityInPiP && !isSearchingMusic) {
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
    LaunchedEffect(isPlaying, currentSlide.isVideo, isStreaming, videoAspectRational, videoSourceRect, isInPiP, isSearchingMusic) {
        val allowAutoPiP = (currentSlide.isVideo || isStreaming) && isPlaying && !isInPiP && !isSearchingMusic
        onPiPConfigChanged(allowAutoPiP, videoAspectRational, videoSourceRect)
    }

    // Jadwalkan pembersihan cache RAR dengan grace period 3 menit saat user keluar dari VideoPlayerSlide
    // agar jika tidak sengaja ter-close lalu dibuka ulang, progres buffering tidak mengulang dari 0%.
    DisposableEffect(Unit) {
        com.suzu.downloader.sniffer.LocalZipStreamServer.cancelDeferredRollingCleanup()
        onDispose {
            if (isSearchingMusic) {
                isSearchingMusic = false
                MusicSearchHelper.stopActiveSession()
                PlaybackService.setSearchingMusicMode(false)
                onNavigatingAway(false)
            }
            onPiPConfigChanged(false, Rational(16, 9), null)
            com.suzu.downloader.sniffer.LocalZipStreamServer.scheduleDeferredRollingCleanup()
        }
    }

    // Pastikan playback ikut terjeda jika PiP ditutup dari layar Home meski urutan callback OS berbeda
    LaunchedEffect(isInPiP, lifecycleOwner, isSearchingMusic) {
        if (!isInPiP && !isSearchingMusic && !lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) {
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
            context.getString(
                R.string.player_rar_buffering_seek_avail,
                relayTag,
                pctPart,
                DownloadFormatUtils.formatDuration(maxAvailMs),
            )
        } else {
            context.getString(R.string.player_rar_buffering_wait_seek, relayTag, pctPart)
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
                val maxSafeForward = if (maxIndexedMs > 2_000L) {
                    (maxIndexedMs - 1_500L).coerceAtLeast(0L)
                } else {
                    -1L
                }

                if (maxSafeForward < 0L || clampedReq > maxSafeForward) {
                    showRarSeekBufferingNotice(if (maxIndexedMs > 0L) maxIndexedMs else -1L)
                    lastBurstSeekElapsedMs = 0L
                    if (maxSafeForward > curPos + 2_000L) {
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
        showChaptersSheet ||
        showOverflowMenu ||
        showSkipDurationDialog ||
        showTracksSheet ||
        showAudioMixerSheet ||
        showSleepTimerSheet ||
        showCastSheet ||
        showMusicSearchHeadsetDialog ||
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
        if (slides.isEmpty()) return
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
        if (slides.isEmpty()) return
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
        var synced = false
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
                exoPlayer.pause()
                activeCastRelay = relay
                castStatus = polled
                if (polled.castId.isNotBlank()) savedCastId = polled.castId
                persistCastProgressToPhone(polled)
                synced = true
                break
            } else if (!polled.active && (activeCastRelay != null || matchesThisPlaylist)) {
                withContext(Dispatchers.IO) { LocalLanMediaServer.stop() }
                applyCastEndedOnPhone(polled)
                synced = true
                break
            }
        }
        if (!synced && activeCastRelay == null && !savedCastHostPort.isNullOrBlank()) {
            withContext(Dispatchers.IO) { LocalLanMediaServer.stop() }
            savedCastHostPort = null
            savedCastId = null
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
            bufferedPositionMs = exoPlayer.bufferedPosition.coerceAtLeast(pos)
            onPlaybackSnapshot(currentSlideIndex, pos)
            if (durationMs <= 0L && exoPlayer.duration > 0) {
                durationMs = exoPlayer.duration
            }
            if (sponsorBlockEnabled && sponsorBlockAutoSkip && sponsorSegments.isNotEmpty() && activeCastRelay == null) {
                val hitSegment = sponsorSegments.firstOrNull { seg ->
                    seg.uuid !in autoSkippedSegmentUuids &&
                        pos >= seg.startMs &&
                        pos < (seg.endMs - 300L)
                }
                if (hitSegment != null) {
                    autoSkippedSegmentUuids.add(hitSegment.uuid)
                    if (safeSeekTo(hitSegment.endMs, SeekParameters.CLOSEST_SYNC)) {
                        lastSkippedSegmentBanner = hitSegment
                        lastSkippedBannerSeq++
                    }
                }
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
            onRelease = { pv ->
                pv.player = null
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

        VideoGestureFeedbackOverlays(
            isInPiP = isInPiP,
            brightnessOverlay = brightnessOverlay,
            volumeOverlay = volumeOverlay,
            doubleTapSeekBackwardSec = doubleTapSeekBackwardSec,
            doubleTapSeekForwardSec = doubleTapSeekForwardSec,
            skipSeconds = skipSeconds,
        )

        // Indikator progres background RAR (tetap terlihat saat menonton dengan kontrol tersembunyi,
        // dan otomatis hilang begitu mencapai 100%!)
        val switchActiveRarToPhone: () -> Unit = {
            val tok = currentRarToken
            if (!isSwitchingRarToDevice && !tok.isNullOrBlank()) {
                isSwitchingRarToDevice = true
                val resumePosMs = exoPlayer.currentPosition.coerceAtLeast(0L)
                val slideIdx = currentSlideIndex.coerceIn(0, (slides.size - 1).coerceAtLeast(0))
                exoPlayer.pause()
                castScope.launch {
                    try {
                        val switched = withContext(Dispatchers.IO) {
                            com.suzu.downloader.sniffer.LocalZipStreamServer.switchRollingSessionToDevice(tok)
                        }
                        if (switched) {
                            playbackErrorMessage = null
                            isBuffering = true
                            exoPlayer.prepare()
                            exoPlayer.seekTo(slideIdx, resumePosMs)
                            exoPlayer.play()
                            Toast.makeText(
                                context,
                                context.getString(R.string.rar_switched_to_phone),
                                Toast.LENGTH_SHORT,
                            ).show()
                        }
                    } finally {
                        isSwitchingRarToDevice = false
                    }
                }
            }
        }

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

        VideoRarStatusOverlays(
            isInPiP = isInPiP || activeCastRelay != null,
            isBuffering = isBuffering,
            isCurrentRarRolling = isCurrentRarRolling,
            playbackErrorMessage = playbackErrorMessage,
            controlsVisibleState = controlsVisibleState,
            rollingProgress = rollingProgress,
            liveRarProg = liveRarProg,
            liveRarFraction = liveRarFraction,
            liveRarPct = liveRarPct,
            liveRarRelayTag = liveRarRelayTag,
            rarSeekNoticeMessage = rarSeekNoticeMessage,
            isSwitchingRarToDevice = isSwitchingRarToDevice,
            onSwitchRarToPhone = switchActiveRarToPhone,
        )

        fun triggerIdentifySong(bypassHeadsetCheck: Boolean = false) {
            val isCasting = activeCastRelay != null
            val videoWasPlaying = exoPlayer.isPlaying
            val bgMusicWasPlaying = PlaybackService.activePlayer?.isPlaying == true
            if (!isCasting) {
                if (!videoWasPlaying && !bgMusicWasPlaying) {
                    MusicSearchHelper.showLocalizedToast(context, R.string.music_search_paused_notice)
                    return
                }
                if (videoWasPlaying && exoPlayer.volume <= 0.01f && !bgMusicWasPlaying) {
                    MusicSearchHelper.showLocalizedToast(context, R.string.music_search_muted_notice)
                    return
                }
            }
            MusicSearchHelper.launchMusicSearch(
                context = context,
                bypassHeadsetCheck = bypassHeadsetCheck || isCasting,
                onBeforeLaunch = {
                    isSearchingMusic = true
                    onNavigatingAway(true)
                    exoPlayer.setAudioAttributes(exoPlayer.audioAttributes, false)
                    PlaybackService.setSearchingMusicMode(true)
                },
                onSearchFinished = {
                    isSearchingMusic = false
                    onNavigatingAway(false)
                    PlaybackService.setSearchingMusicMode(false)
                    val isAppInBackground = !lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)
                    if (isAppInBackground) {
                        if (videoWasPlaying && activity?.isInPictureInPictureMode != true && !isInPiP) {
                            exoPlayer.pause()
                        }
                        if (bgMusicWasPlaying) {
                            PlaybackService.activePlayer?.pause()
                        }
                    }
                },
                onLaunchFailed = {
                    isSearchingMusic = false
                    onNavigatingAway(false)
                    PlaybackService.setSearchingMusicMode(false)
                },
                onHeadsetBlocked = {
                    showMusicSearchHeadsetDialog = true
                },
            )
        }

        val controlsCallbacks = remember(
            exoPlayer,
            currentSlide,
            isLandscape,
            isCurrentRarRolling,
            currentRarToken,
        ) {
            VideoPlayerControlsCallbacks(
                onShowOverflowMenuChange = { showOverflowMenu = it },
                onBackPressed = onBackPressed,
                onOpenEpisodeList = { showEpisodeListSheet = true },
                onOpenDualBoostDialog = { showDualBoostDialog = true },
                onOpenTracksSheet = { showTracksSheet = true },
                onOpenCastSheet = { showCastSheet = true },
                onCycleAspectRatio = {
                    aspectRatioMode = when (aspectRatioMode) {
                        VideoAspectRatio.FIT -> VideoAspectRatio.STRETCH
                        VideoAspectRatio.STRETCH -> VideoAspectRatio.ZOOM
                        VideoAspectRatio.ZOOM -> VideoAspectRatio.FIT
                    }
                    videoScale = 1f
                    videoOffset = Offset.Zero
                },
                onToggleFullscreen = { toggleFullscreenOrientation() },
                onOpenAudioMixer = { showAudioMixerSheet = true },
                onIdentifySong = { triggerIdentifySong(bypassHeadsetCheck = false) },
                onOpenSpeedDialog = { showSpeedDialog = true },
                onOpenSkipDurationDialog = { showSkipDurationDialog = true },
                onOpenSleepTimer = { showSleepTimerSheet = true },
                onPipRequested = onPipRequested,
                onInfoRequested = { onInfoRequested(currentSlide) },
                onShare = { onShare(currentSlide) },
                onOpenExternal = { onOpenExternal(currentSlide) },
                onResetZoom = {
                    videoScale = 1f
                    videoOffset = Offset.Zero
                },
                onPreviousEpisode = {
                    controlsInteractionSeq++
                    if (exoPlayer.hasPreviousMediaItem()) {
                        exoPlayer.seekToPreviousMediaItem()
                    }
                },
                onNextEpisode = {
                    controlsInteractionSeq++
                    if (exoPlayer.hasNextMediaItem()) {
                        exoPlayer.seekToNextMediaItem()
                    }
                },
                onSeekDelta = { delta ->
                    controlsInteractionSeq++
                    seekByDelta(delta)
                },
                onTogglePlayPause = {
                    controlsInteractionSeq++
                    if (exoPlayer.isPlaying) {
                        exoPlayer.pause()
                    } else {
                        onPlayRequested()
                        exoPlayer.play()
                    }
                },
                onSkipIntro = {
                    controlsInteractionSeq++
                    if (seekByDelta(85_000L)) {
                        doubleTapSeekBackwardSec = 0
                        doubleTapSeekForwardSec = 85
                        doubleTapSeekForwardSeq++
                    }
                },
                onPreviousChapter = {
                    controlsInteractionSeq++
                    val curPos = exoPlayer.currentPosition.coerceAtLeast(0L)
                    val curIdx = chapters.indexOfLast { curPos >= it.startMs }
                    val targetMs = when {
                        curIdx >= 0 && curPos - chapters[curIdx].startMs > 3_000L -> chapters[curIdx].startMs
                        curIdx > 0 -> chapters[curIdx - 1].startMs
                        else -> 0L
                    }
                    safeSeekTo(targetMs, SeekParameters.CLOSEST_SYNC)
                },
                onNextChapter = {
                    controlsInteractionSeq++
                    val curPos = exoPlayer.currentPosition.coerceAtLeast(0L)
                    val nextCh = chapters.firstOrNull { it.startMs > curPos + 500L }
                    if (nextCh != null) {
                        safeSeekTo(nextCh.startMs, SeekParameters.CLOSEST_SYNC)
                    }
                },
                onOpenChaptersSheet = {
                    controlsInteractionSeq++
                    showChaptersSheet = true
                },
                onSliderChange = { newVal ->
                    isDraggingSlider = true
                    sliderPositionMs = newVal
                },
                onSliderChangeFinished = {
                    lastBurstSeekElapsedMs = 0L
                    safeSeekTo(sliderPositionMs.toLong(), SeekParameters.CLOSEST_SYNC)
                    isDraggingSlider = false
                    controlsInteractionSeq++
                },
            )
        }

        val effectiveChapterPosMs = if (isDraggingSlider) sliderPositionMs.toLong() else currentPositionMs
        val activeChapter = remember(chapters, effectiveChapterPosMs) {
            if (chapters.isEmpty()) null
            else chapters.lastOrNull { effectiveChapterPosMs >= it.startMs } ?: chapters.first()
        }

        if (!isInPiP && activeCastRelay == null && (controlsVisibleState.currentState || controlsVisibleState.targetState)) {
            VideoPlayerControlsOverlay(
                state = VideoPlayerControlsState(
                    controlsVisibleState = controlsVisibleState,
                    slidesCount = slides.size,
                    currentSlideIndex = currentSlideIndex,
                    currentSlide = currentSlide,
                    isDualBoostVisible = isDualBoostActive && !isBoostDisabledState && dataSourceFactory?.isBoostDisabled?.get() == false,
                    hasSelectableAudioTracks = hasSelectableAudioTracks,
                    hasSubtitleTracks = hasSubtitleTracks,
                    hasActiveSubtitle = hasActiveSubtitle,
                    isCastActive = activeCastRelay != null,
                    aspectRatioMode = aspectRatioMode,
                    isLandscape = isLandscape,
                    isLandscapeVideo = isLandscapeVideo,
                    showOverflowMenu = showOverflowMenu,
                    isMixerHighlighted = backgroundMusicState.isActive || streamVolume < 0.99f || musicVolume < 0.99f,
                    playbackSpeed = playbackSpeed,
                    skipDurationMs = skipDurationMs,
                    skipSeconds = skipSeconds,
                    sleepTimerDeadlineElapsedMs = sleepTimerDeadlineElapsedMs,
                    sleepTimerRemainingMs = sleepTimerRemainingMs,
                    sleepTimerEndOfEpisode = sleepTimerEndOfEpisode,
                    isCurrentRarRolling = isCurrentRarRolling,
                    currentRarToken = currentRarToken,
                    videoScale = videoScale,
                    hasPrevious = hasPrevious,
                    hasNext = hasNext,
                    isPlaying = isPlaying,
                    isBuffering = isBuffering,
                    playbackErrorMessage = playbackErrorMessage,
                    liveRarProg = liveRarProg,
                    liveRarFraction = liveRarFraction,
                    liveRarPct = liveRarPct,
                    liveRarRelayTag = liveRarRelayTag,
                    isCurrentMediaItemSeekable = exoPlayer.isCurrentMediaItemSeekable,
                    isDraggingSlider = isDraggingSlider,
                    sliderPositionMs = sliderPositionMs,
                    currentPositionMs = currentPositionMs,
                    bufferedPositionMs = bufferedPositionMs,
                    durationMs = durationMs,
                    chapters = chapters,
                    activeChapter = activeChapter,
                    sponsorSegments = sponsorSegments,
                ),
                callbacks = controlsCallbacks,
            )
        }

        val activeManualSkipSegment = remember(sponsorBlockEnabled, sponsorBlockAutoSkip, sponsorSegments, currentPositionMs, isDraggingSlider) {
            if (!sponsorBlockEnabled || sponsorSegments.isEmpty() || isDraggingSlider) {
                null
            } else {
                sponsorSegments.firstOrNull { seg ->
                    val needsManual = !sponsorBlockAutoSkip || seg.uuid in autoSkippedSegmentUuids
                    needsManual && currentPositionMs >= seg.startMs && currentPositionMs < (seg.endMs - 300L)
                }
            }
        }

        VideoSponsorBlockOverlay(
            isInPiP = isInPiP,
            playbackErrorMessage = playbackErrorMessage,
            controlsVisibleState = controlsVisibleState,
            activeManualSkipSegment = activeManualSkipSegment,
            autoSkippedBannerSegment = lastSkippedSegmentBanner,
            onSkipSegmentNow = { seg ->
                autoSkippedSegmentUuids.add(seg.uuid)
                safeSeekTo(seg.endMs, SeekParameters.CLOSEST_SYNC)
                lastSkippedSegmentBanner = null
            },
            onUndoAutoSkip = { seg ->
                autoSkippedSegmentUuids.add(seg.uuid)
                safeSeekTo(seg.startMs, SeekParameters.CLOSEST_SYNC)
                lastSkippedSegmentBanner = null
            },
        )

        VideoResumeAndAutoNextOverlays(
            isInPiP = isInPiP,
            playbackErrorMessage = playbackErrorMessage,
            controlsVisibleState = controlsVisibleState,
            resumePromptPosMs = resumePromptPosMs,
            autoResumedFromMs = autoResumedFromMs,
            durationMs = durationMs,
            currentPositionMs = currentPositionMs,
            nextSlide = slides.getOrNull(currentSlideIndex + 1),
            autoNextCancelledForSlide = autoNextCancelledForSlide,
            hasNext = hasNext,
            isPlaying = isPlaying,
            onResumeFromSaved = { target ->
                if (safeSeekTo(target, SeekParameters.CLOSEST_SYNC)) {
                    exoPlayer.play()
                    resumePromptPosMs = null
                }
            },
            onDismissResumePrompt = { resumePromptPosMs = null },
            onRestartFromBeginning = {
                exoPlayer.setSeekParameters(SeekParameters.CLOSEST_SYNC)
                exoPlayer.seekTo(0L)
                currentPositionMs = 0L
                VideoPlaybackPositionRepository.clearPosition(context, currentSlide, isStreaming)
                autoResumedFromMs = null
            },
            onDismissRestartPrompt = { autoResumedFromMs = null },
            onPlayNextNow = {
                exoPlayer.pauseAtEndOfMediaItems = false
                if (exoPlayer.hasNextMediaItem()) {
                    exoPlayer.seekToNextMediaItem()
                }
            },
            onCancelAutoNext = {
                autoNextCancelledForSlide = true
                exoPlayer.pauseAtEndOfMediaItems = true
            },
        )

        val currentErrorMessage = playbackErrorMessage
        if (currentErrorMessage != null && !isInPiP) {
            VideoPlaybackErrorOverlay(
                errorMessage = currentErrorMessage,
                sourcePage = currentSlide.sourceUrl,
                onOpenSourceUrl = onOpenSourceUrl,
                onRetry = {
                    if (isCurrentRarRolling) {
                        com.suzu.downloader.sniffer.LocalZipStreamServer.resetRollingSessionIfFailed(currentRarToken)
                    }
                    playbackErrorMessage = null
                    exoPlayer.prepare()
                    exoPlayer.play()
                },
            )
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
            VideoTracksSelectionSheet(
                exoPlayer = exoPlayer,
                currentTracks = currentTracks,
                audioTracks = audioTracks,
                subtitleTracks = subtitleTracks,
                hasActiveSubtitle = hasActiveSubtitle,
                isVideoSlide = currentSlide.isVideo,
                subtitleStylePreset = subtitleStylePreset,
                subtitleSizePreset = subtitleSizePreset,
                onSubtitleStyleSelected = { subtitleStylePreset = it },
                onSubtitleSizeSelected = { subtitleSizePreset = it },
                onPickExternalSubtitle = {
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
                onDismiss = { showTracksSheet = false },
            )
        }

        if (showChaptersSheet && chapters.isNotEmpty()) {
            VideoChaptersBottomSheet(
                chapters = chapters,
                activeChapterIndex = activeChapter?.index ?: 0,
                onChapterSelected = { selectedChapter ->
                    safeSeekTo(selectedChapter.startMs, SeekParameters.CLOSEST_SYNC)
                    showChaptersSheet = false
                },
                onDismiss = { showChaptersSheet = false },
            )
        }

        if (showEpisodeListSheet && slides.size > 1) {
            VideoEpisodeListSheet(
                slides = slides,
                currentSlideIndex = currentSlideIndex,
                onEpisodeSelected = { idx ->
                    exoPlayer.seekTo(idx, 0L)
                    exoPlayer.prepare()
                    exoPlayer.play()
                    currentSlideIndex = idx
                    playbackErrorMessage = null
                    showEpisodeListSheet = false
                },
                onDismiss = { showEpisodeListSheet = false },
            )
        }

        if (showDualBoostDialog) {
            DualBoostInfoDialog(
                onDismiss = { showDualBoostDialog = false },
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

        if (showMusicSearchHeadsetDialog) {
            MusicSearchHeadsetWarningDialog(
                onDismiss = { showMusicSearchHeadsetDialog = false },
                onContinueAnyway = {
                    showMusicSearchHeadsetDialog = false
                    triggerIdentifySong(bypassHeadsetCheck = true)
                },
            )
        }
    }
}

