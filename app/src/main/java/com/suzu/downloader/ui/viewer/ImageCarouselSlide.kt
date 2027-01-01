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
import android.view.LayoutInflater
import android.view.ViewGroup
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
import androidx.compose.animation.core.animateFloatAsState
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
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Lyrics
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PauseCircle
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
import androidx.compose.material.icons.filled.Slideshow
import androidx.compose.material.icons.filled.SlowMotionVideo
import androidx.compose.material.icons.filled.Transform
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
import androidx.compose.runtime.rememberUpdatedState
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
import com.suzu.downloader.downloader.MotionPhotoMuxer
import java.io.File
import com.suzu.downloader.sniffer.LocalLanMediaServer
import com.suzu.downloader.sniffer.RarRelayClient
import com.suzu.downloader.ui.components.FileInfoBottomSheet
import com.suzu.downloader.ui.components.QuickConvertBottomSheet
import com.suzu.downloader.ui.components.QuickConvertTarget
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
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
    var showControls by remember { mutableStateOf(true) }
    var showOverflowMenu by remember { mutableStateOf(false) }
    var isSlideshowActive by remember { mutableStateOf(false) }
    var isCurrentImageZoomed by remember { mutableStateOf(false) }
    var isSavingToVault by remember { mutableStateOf(false) }
    var showQuickConvertSheet by remember { mutableStateOf(false) }
    var motionVideoFile by remember { mutableStateOf<File?>(null) }
    var isPlayingMotion by remember { mutableStateOf(false) }
    var isMotionLoopEnabled by remember {
        mutableStateOf(UserPreferencesRepository.isMotionPhotoLoopEnabledSync(context))
    }
    var hasRenderedMotionFrame by remember { mutableStateOf(false) }
    var isMotionFadingOut by remember { mutableStateOf(false) }
    val showMotionVideo = isPlayingMotion && hasRenderedMotionFrame && !isMotionFadingOut
    val motionOverlayAlpha by animateFloatAsState(
        targetValue = if (showMotionVideo) 1f else 0f,
        animationSpec = tween(durationMillis = if (showMotionVideo) 220 else 420),
        label = "viewer_motion_photo_alpha",
    )
    val motionOverlayScale by animateFloatAsState(
        targetValue = if (showMotionVideo) 1.015f else 1f,
        animationSpec = tween(durationMillis = if (showMotionVideo) 260 else 420),
        label = "viewer_motion_photo_scale",
    )
    val currentSlide = slides[pagerState.currentPage.coerceIn(0, slides.lastIndex)]
    val canCopyToVault = !currentSlide.isVault &&
        (currentSlide.mediaUri.startsWith("content://", ignoreCase = true) ||
            currentSlide.mediaUri.startsWith("file://", ignoreCase = true))

    val motionAttrs = remember {
        androidx.media3.common.AudioAttributes.Builder()
            .setUsage(C.USAGE_MEDIA)
            .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
            .build()
    }

    // ExoPlayer ringan khusus pratinjau Motion Photo (audio focus hanya diambil jika klip punya audio)
    val motionExoPlayer = remember(context, motionAttrs) {
        ExoPlayer.Builder(context)
            .setAudioAttributes(motionAttrs, false)
            .build()
            .apply {
                repeatMode = if (isMotionLoopEnabled) Player.REPEAT_MODE_ONE else Player.REPEAT_MODE_OFF
            }
    }

    // Deteksi otomatis berkas Android Motion Photo (*_MP.jpg / Google / Samsung / Xiaomi)
    LaunchedEffect(currentSlide.mediaUri) {
        isPlayingMotion = false
        hasRenderedMotionFrame = false
        isMotionFadingOut = false
        motionVideoFile = null
        val (extracted, hasMotionAudio) = withContext(Dispatchers.IO) {
            val file = MotionPhotoMuxer.extractMotionVideoToCache(context, currentSlide.mediaUri)
            val hasAudio = file != null &&
                com.suzu.downloader.downloader.AudioExtractor.getAudioTrackInfo(file).first >= 0
            file to hasAudio
        }
        motionExoPlayer.setAudioAttributes(motionAttrs, hasMotionAudio)
        motionVideoFile = extracted
        if (extracted != null && isMotionLoopEnabled && !isCurrentImageZoomed && !isSlideshowActive) {
            isPlayingMotion = true
        }
    }

    LaunchedEffect(isMotionLoopEnabled) {
        motionExoPlayer.repeatMode = if (isMotionLoopEnabled) {
            Player.REPEAT_MODE_ONE
        } else {
            Player.REPEAT_MODE_OFF
        }
        if (isMotionLoopEnabled) {
            isMotionFadingOut = false
        }
    }

    DisposableEffect(motionExoPlayer) {
        val listener = object : Player.Listener {
            override fun onRenderedFirstFrame() {
                hasRenderedMotionFrame = true
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                if (playbackState == Player.STATE_ENDED && !isMotionLoopEnabled) {
                    isPlayingMotion = false
                }
            }

            override fun onPlayerError(error: PlaybackException) {
                isPlayingMotion = false
                isMotionFadingOut = false
                hasRenderedMotionFrame = false
            }
        }
        motionExoPlayer.addListener(listener)
        onDispose {
            motionExoPlayer.removeListener(listener)
            motionExoPlayer.release()
        }
    }

    // Jeda pemutaran Motion Photo saat aplikasi ke latar belakang agar suara tidak bocor saat mode Putar Terus aktif
    DisposableEffect(lifecycleOwner, motionExoPlayer) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_PAUSE -> {
                    motionExoPlayer.pause()
                }
                Lifecycle.Event.ON_RESUME -> {
                    if (isPlayingMotion && motionVideoFile != null && !isCurrentImageZoomed) {
                        motionExoPlayer.play()
                    }
                }
                else -> {}
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    // Mulai crossfade halus kembali ke Key Photo pada ~420 ms terakhir (hanya untuk mode putar sekali)
    LaunchedEffect(isPlayingMotion, hasRenderedMotionFrame, isMotionLoopEnabled) {
        if (isMotionLoopEnabled) {
            isMotionFadingOut = false
            return@LaunchedEffect
        }
        if (!isPlayingMotion || !hasRenderedMotionFrame) return@LaunchedEffect
        while (isPlayingMotion && !isMotionLoopEnabled) {
            val dur = motionExoPlayer.duration
            val pos = motionExoPlayer.currentPosition
            if (dur > 300L) {
                val fadeLeadMs = minOf(420L, (dur / 3L).coerceAtLeast(150L))
                if (pos >= dur - fadeLeadMs) {
                    isMotionFadingOut = true
                    break
                }
            }
            delay(30L)
        }
    }

    LaunchedEffect(isPlayingMotion, motionVideoFile) {
        val file = motionVideoFile
        if (isPlayingMotion && file != null && file.exists()) {
            hasRenderedMotionFrame = false
            isMotionFadingOut = false
            motionExoPlayer.stop()
            motionExoPlayer.setMediaItem(MediaItem.fromUri(Uri.fromFile(file)))
            motionExoPlayer.prepare()
            motionExoPlayer.seekTo(0L)
            motionExoPlayer.playWhenReady = true
        } else {
            motionExoPlayer.pause()
            delay(450L)
            if (!isPlayingMotion) {
                motionExoPlayer.stop()
                hasRenderedMotionFrame = false
                isMotionFadingOut = false
            }
        }
    }

    // Reset status zoom & hentikan pratinjau Motion setiap kali halaman berganti
    LaunchedEffect(pagerState.currentPage) {
        isCurrentImageZoomed = false
        isPlayingMotion = false
    }

    // Hentikan slideshow & pratinjau Motion otomatis jika user zoom gambar
    LaunchedEffect(isCurrentImageZoomed) {
        if (isCurrentImageZoomed) {
            if (isSlideshowActive) isSlideshowActive = false
            if (isPlayingMotion) isPlayingMotion = false
        }
    }

    // Mode Slideshow foto (4 detik per slide, bisa berjalan bersamaan dengan musik latar PlaybackService)
    LaunchedEffect(isSlideshowActive, slides.size) {
        if (!isSlideshowActive || slides.size <= 1) return@LaunchedEffect
        isPlayingMotion = false
        while (isSlideshowActive) {
            delay(4_000L)
            if (!isSlideshowActive || isCurrentImageZoomed || pagerState.isScrollInProgress) continue
            val nextPage = (pagerState.currentPage + 1) % slides.size
            pagerState.animateScrollToPage(nextPage)
        }
    }

    Box(
        modifier = modifier.fillMaxSize(),
    ) {
        HorizontalPager(
            state = pagerState,
            userScrollEnabled = !isCurrentImageZoomed,
            modifier = Modifier.fillMaxSize(),
        ) { page ->
            val slide = slides[page]
            Box(modifier = Modifier.fillMaxSize()) {
                ZoomableImage(
                    mediaUri = slide.mediaUri,
                    onTap = {
                        if (isPlayingMotion && !isMotionLoopEnabled) {
                            isPlayingMotion = false
                        } else if (isSlideshowActive) {
                            isSlideshowActive = false
                            showControls = true
                        } else {
                            showControls = !showControls
                        }
                    },
                    onLongPress = {
                        if (page == pagerState.currentPage && motionVideoFile != null && !isCurrentImageZoomed) {
                            isSlideshowActive = false
                            isPlayingMotion = true
                        }
                    },
                    onZoomChanged = { zoomed ->
                        if (page == pagerState.currentPage) {
                            isCurrentImageZoomed = zoomed
                        }
                    },
                )

                // Lapisan video Motion Photo berbasis TextureView dengan native alpha & RenderEffect blur (tanpa kedip hitam)
                if (page == pagerState.currentPage && (isPlayingMotion || motionOverlayAlpha > 0.01f) && motionVideoFile != null) {
                    AndroidView(
                        modifier = Modifier.fillMaxSize(),
                        factory = { ctx ->
                            (LayoutInflater.from(ctx).inflate(R.layout.view_motion_texture_player, null) as PlayerView).apply {
                                layoutParams = ViewGroup.LayoutParams(
                                    ViewGroup.LayoutParams.MATCH_PARENT,
                                    ViewGroup.LayoutParams.MATCH_PARENT,
                                )
                                isClickable = false
                                isFocusable = false
                                alpha = motionOverlayAlpha
                                scaleX = motionOverlayScale
                                scaleY = motionOverlayScale
                                player = motionExoPlayer
                            }
                        },
                        update = { pv ->
                            pv.player = motionExoPlayer
                            pv.alpha = motionOverlayAlpha
                            pv.scaleX = motionOverlayScale
                            pv.scaleY = motionOverlayScale
                        },
                        onRelease = { pv ->
                            pv.player = null
                        },
                    )
                }
            }
        }

        // Pill "Motion" & "Putar Terus" (Loop) untuk memutar/menghentikan atau meloop foto bergerak
        AnimatedVisibility(
            visible = motionVideoFile != null && (showControls || (isPlayingMotion && !isMotionLoopEnabled)) && !isCurrentImageZoomed,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier
                .align(Alignment.BottomStart)
                .windowInsetsPadding(
                    WindowInsets.safeDrawing.only(
                        WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal
                    )
                )
                .padding(start = 16.dp, bottom = if (slides.size > 1 && showControls) 64.dp else 24.dp),
        ) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Surface(
                    onClick = {
                        if (isPlayingMotion) {
                            isPlayingMotion = false
                        } else {
                            isSlideshowActive = false
                            isPlayingMotion = true
                        }
                    },
                    shape = RoundedCornerShape(50),
                    color = if (isPlayingMotion) {
                        MaterialTheme.colorScheme.primary.copy(alpha = 0.9f)
                    } else {
                        Color.Black.copy(alpha = 0.65f)
                    },
                    border = BorderStroke(
                        width = 1.dp,
                        color = if (isPlayingMotion) {
                            Color.White.copy(alpha = 0.6f)
                        } else {
                            Color.White.copy(alpha = 0.25f)
                        },
                    ),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Icon(
                            imageVector = if (isPlayingMotion) Icons.Default.PauseCircle else Icons.Default.SlowMotionVideo,
                            contentDescription = stringResource(
                                if (isPlayingMotion) R.string.photo_motion_stop else R.string.photo_motion_play
                            ),
                            tint = if (isPlayingMotion) MaterialTheme.colorScheme.onPrimary else Color.White,
                            modifier = Modifier.size(16.dp),
                        )
                        Text(
                            text = stringResource(R.string.photo_motion_badge),
                            color = if (isPlayingMotion) MaterialTheme.colorScheme.onPrimary else Color.White,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                }

                Surface(
                    onClick = {
                        val nextLoop = !isMotionLoopEnabled
                        isMotionLoopEnabled = nextLoop
                        UserPreferencesRepository.saveMotionPhotoLoopEnabledSync(context, nextLoop)
                        if (nextLoop && !isPlayingMotion) {
                            isSlideshowActive = false
                            isPlayingMotion = true
                        }
                        val locCtx = com.suzu.downloader.ui.util.LocaleHelper.getLocalizedContext(context)
                        Toast.makeText(
                            context,
                            locCtx.getString(
                                if (nextLoop) R.string.photo_motion_loop_on else R.string.photo_motion_loop_off
                            ),
                            Toast.LENGTH_SHORT,
                        ).show()
                    },
                    shape = RoundedCornerShape(50),
                    color = if (isMotionLoopEnabled) {
                        MaterialTheme.colorScheme.primary.copy(alpha = 0.9f)
                    } else {
                        Color.Black.copy(alpha = 0.65f)
                    },
                    border = BorderStroke(
                        width = 1.dp,
                        color = if (isMotionLoopEnabled) {
                            Color.White.copy(alpha = 0.6f)
                        } else {
                            Color.White.copy(alpha = 0.25f)
                        },
                    ),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 11.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        Icon(
                            imageVector = if (isMotionLoopEnabled) Icons.Default.RepeatOne else Icons.Default.Repeat,
                            contentDescription = stringResource(R.string.photo_motion_loop),
                            tint = if (isMotionLoopEnabled) MaterialTheme.colorScheme.onPrimary else Color.White,
                            modifier = Modifier.size(16.dp),
                        )
                        Text(
                            text = stringResource(R.string.photo_motion_loop),
                            color = if (isMotionLoopEnabled) MaterialTheme.colorScheme.onPrimary else Color.White,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                }
            }
        }

        // Badge ringkas saat Slideshow aktif dan kontrol sedang tersembunyi
        AnimatedVisibility(
            visible = isSlideshowActive && !showControls,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier
                .align(Alignment.TopEnd)
                .windowInsetsPadding(
                    WindowInsets.safeDrawing.only(
                        WindowInsetsSides.Top + WindowInsetsSides.Horizontal
                    )
                )
                .padding(top = 12.dp, end = 12.dp),
        ) {
            Surface(
                onClick = {
                    isSlideshowActive = false
                    showControls = true
                },
                shape = RoundedCornerShape(50),
                color = Color.Black.copy(alpha = 0.6f),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    Icon(
                        imageVector = Icons.Default.Slideshow,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(14.dp),
                    )
                    Text(
                        text = stringResource(R.string.photo_slideshow_active),
                        color = Color.White,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Medium,
                    )
                }
            }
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

                    if (motionVideoFile != null) {
                        IconButton(
                            onClick = {
                                if (isPlayingMotion) {
                                    isPlayingMotion = false
                                } else {
                                    isSlideshowActive = false
                                    isPlayingMotion = true
                                }
                            },
                        ) {
                            Icon(
                                imageVector = if (isPlayingMotion) Icons.Default.PauseCircle else Icons.Default.SlowMotionVideo,
                                contentDescription = stringResource(
                                    if (isPlayingMotion) R.string.photo_motion_stop else R.string.photo_motion_play
                                ),
                                tint = if (isPlayingMotion) MaterialTheme.colorScheme.primary else Color.White,
                            )
                        }
                    }

                    if (slides.size > 1) {
                        IconButton(
                            onClick = {
                                val next = !isSlideshowActive
                                isSlideshowActive = next
                                if (next) showControls = false
                            },
                        ) {
                            Icon(
                                imageVector = if (isSlideshowActive) Icons.Default.PauseCircle else Icons.Default.Slideshow,
                                contentDescription = stringResource(
                                    if (isSlideshowActive) R.string.photo_slideshow_stop else R.string.photo_slideshow_start
                                ),
                                tint = if (isSlideshowActive) MaterialTheme.colorScheme.primary else Color.White,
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
                            if (canCopyToVault) {
                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.photo_copy_to_vault)) },
                                    leadingIcon = {
                                        Icon(
                                            imageVector = Icons.Default.Lock,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.primary,
                                        )
                                    },
                                    enabled = !isSavingToVault,
                                    onClick = {
                                        showOverflowMenu = false
                                        isSavingToVault = true
                                        val targetSlide = currentSlide
                                        scope.launch {
                                            val savedFile = withContext(Dispatchers.IO) {
                                                val copied = com.suzu.downloader.data.vault.VaultManager.copyUriToVault(
                                                    context = context,
                                                    sourceUri = Uri.parse(targetSlide.mediaUri),
                                                    desiredName = targetSlide.fileName,
                                                )
                                                if (copied != null) {
                                                    val vaultUri = Uri.fromFile(copied).toString()
                                                    val entity = com.suzu.downloader.data.local.entity.DownloadHistoryEntity(
                                                        fileName = copied.name,
                                                        platform = targetSlide.platform?.takeIf { it.isNotBlank() } ?: "Lokal",
                                                        thumbnailUri = vaultUri,
                                                        mediaUri = vaultUri,
                                                        isVideo = false,
                                                        timestamp = System.currentTimeMillis(),
                                                        status = "COMPLETED",
                                                        sourceUrl = targetSlide.sourceUrl,
                                                        totalBytes = copied.length(),
                                                        downloadedBytes = copied.length(),
                                                        isVault = true,
                                                    )
                                                    runCatching {
                                                        com.suzu.downloader.data.local.AppDatabase
                                                            .getInstance(context)
                                                            .downloadHistoryDao()
                                                            .insert(entity)
                                                    }
                                                }
                                                copied
                                            }
                                            isSavingToVault = false
                                            val locCtx = com.suzu.downloader.ui.util.LocaleHelper.getLocalizedContext(context)
                                            Toast.makeText(
                                                context,
                                                locCtx.getString(
                                                    if (savedFile != null) R.string.photo_copy_to_vault_success
                                                    else R.string.photo_copy_to_vault_failed
                                                ),
                                                Toast.LENGTH_SHORT,
                                            ).show()
                                        }
                                    },
                                )
                            }

                            if (canCopyToVault || currentSlide.isVault) {
                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.action_quick_convert)) },
                                    leadingIcon = {
                                        Icon(
                                            imageVector = Icons.Default.Transform,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.primary,
                                        )
                                    },
                                    onClick = {
                                        showOverflowMenu = false
                                        isPlayingMotion = false
                                        isSlideshowActive = false
                                        showQuickConvertSheet = true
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
                                    onInfoRequested()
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
                                    onOpenExternal()
                                },
                            )
                        }
                    }
                }
            }
        }

        // Bottom Indicator (Dots untuk <= 12 slide, pill angka ringkas untuk > 12 slide agar tidak meluber)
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
                    .background(Color.Black.copy(alpha = 0.55f), RoundedCornerShape(16.dp))
                    .padding(horizontal = 12.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (slides.size <= 12) {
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
                } else {
                    Text(
                        text = "${pagerState.currentPage + 1} / ${slides.size}",
                        color = Color.White,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }
        }

        if (showQuickConvertSheet) {
            QuickConvertBottomSheet(
                target = QuickConvertTarget(
                    mediaUri = currentSlide.mediaUri,
                    fileName = currentSlide.fileName,
                    isVideo = false,
                    platform = currentSlide.platform,
                    sourceUrl = currentSlide.sourceUrl,
                ),
                onDismiss = { showQuickConvertSheet = false },
            )
        }
    }
}

@Composable
fun ZoomableImage(
    mediaUri: String,
    onTap: () -> Unit,
    onLongPress: () -> Unit = {},
    onZoomChanged: (Boolean) -> Unit = {},
    modifier: Modifier = Modifier,
) {
    var scale by remember(mediaUri) { mutableFloatStateOf(1f) }
    var offset by remember(mediaUri) { mutableStateOf(Offset.Zero) }
    val latestOnTap by rememberUpdatedState(onTap)
    val latestOnLongPress by rememberUpdatedState(onLongPress)

    LaunchedEffect(scale) {
        onZoomChanged(scale > 1.05f)
    }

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
                    onLongPress = { latestOnLongPress() },
                    onTap = { latestOnTap() },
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

