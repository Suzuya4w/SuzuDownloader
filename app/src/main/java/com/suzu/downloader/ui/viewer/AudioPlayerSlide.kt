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
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.Lyrics
import androidx.compose.material.icons.filled.Mic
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
import com.suzu.downloader.data.model.SponsorSegment
import com.suzu.downloader.downloader.DownloadFormatUtils
import com.suzu.downloader.service.AudioEffectsController
import com.suzu.downloader.sniffer.LocalLanMediaServer
import com.suzu.downloader.sniffer.RarRelayClient
import com.suzu.downloader.ui.components.AudioEqualizerBottomSheet
import com.suzu.downloader.ui.components.AudioMixerBottomSheet
import com.suzu.downloader.ui.components.FileInfoBottomSheet
import com.suzu.downloader.ui.components.MusicSearchHeadsetWarningDialog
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
    val progressHolder = remember(slide.mediaUri) {
        AudioSlideProgressHolder(
            initialPositionMs = existingSameTrackPlayer?.currentPosition?.coerceAtLeast(0L) ?: 0L,
            initialDurationMs = existingSameTrackPlayer?.duration?.takeIf { it > 0L } ?: 0L,
        )
    }
    var isPlaying by remember(slide.mediaUri) {
        mutableStateOf(existingSameTrackPlayer?.isPlaying == true)
    }
    var playbackSpeed by remember(slide.mediaUri) {
        mutableFloatStateOf(existingSameTrackPlayer?.playbackParameters?.speed ?: 1.0f)
    }
    var showSpeedDialog by remember { mutableStateOf(false) }
    var showLyricsSheet by remember { mutableStateOf(false) }
    var showSleepTimerSheet by remember { mutableStateOf(false) }
    var showEqualizerSheet by remember { mutableStateOf(false) }
    var showAudioMixerSheet by remember { mutableStateOf(false) }
    var showOverflowMenu by remember { mutableStateOf(false) }
    var showMusicSearchHeadsetDialog by remember { mutableStateOf(false) }
    val repeatMode by PlaybackService.repeatMode.collectAsState()
    val lifecycleOwner = LocalLifecycleOwner.current

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME && PlaybackService.isSearchingMusic.value) {
                MusicSearchHelper.stopActiveSession()
                PlaybackService.setSearchingMusicMode(false)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    fun triggerIdentifySong(bypassHeadsetCheck: Boolean = false) {
        val player = PlaybackService.activePlayer
        if (player == null || !player.isPlaying) {
            MusicSearchHelper.showLocalizedToast(context, R.string.music_search_paused_notice)
            return
        }
        if (player.volume <= 0.01f) {
            MusicSearchHelper.showLocalizedToast(context, R.string.music_search_muted_notice)
            return
        }
        MusicSearchHelper.launchMusicSearch(
            context = context,
            bypassHeadsetCheck = bypassHeadsetCheck,
            onBeforeLaunch = {
                PlaybackService.setSearchingMusicMode(true)
            },
            onSearchFinished = {
                PlaybackService.setSearchingMusicMode(false)
                if (!lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) {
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
                sourceUrl = slide.sourceUrl,
            )
        }
        onDispose {
            // Biarkan service tetap memutar di latar belakang jika sedang berjalan
        }
    }

    LaunchedEffect(slide.mediaUri) {
        while (true) {
            val player = PlaybackService.activePlayer
            if (player != null) {
                val nowPlaying = player.isPlaying
                if (isPlaying != nowPlaying) {
                    isPlaying = nowPlaying
                }
                if (!progressHolder.isDraggingSlider) {
                    progressHolder.currentPositionMs = player.currentPosition.coerceAtLeast(0L)
                }
                if (player.duration > 0) {
                    progressHolder.durationMs = player.duration
                }
            }
            delay(250)
        }
    }

    val snackbarHostState = remember { androidx.compose.material3.SnackbarHostState() }
    var hasShownBatterySnackbar by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(isPlaying) {
        if (isPlaying && !hasShownBatterySnackbar &&
            com.suzu.downloader.util.BatteryOptimizationHelper.isBatteryOptimized(context)
        ) {
            hasShownBatterySnackbar = true
            val result = snackbarHostState.showSnackbar(
                message = context.getString(R.string.audio_player_battery_snackbar),
                actionLabel = context.getString(R.string.schedule_battery_action_allow),
                duration = androidx.compose.material3.SnackbarDuration.Long,
            )
            if (result == androidx.compose.material3.SnackbarResult.ActionPerformed) {
                com.suzu.downloader.util.BatteryOptimizationHelper
                    .requestIgnoreBatteryOptimization(context)
            }
        }
    }

    Box(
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
            // Pasang node pointerInput tanpa consume() agar touch tidak tembus ke sibling di belakang
            // tanpa membatalkan drag Slider seekbar di dalam pemutar audio.
            .pointerInput(Unit) {}
            .safeDrawingPadding(),
    ) {
    Column(
        modifier = Modifier.fillMaxSize(),
    ) {
        // Top App Bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 4.dp, vertical = 8.dp),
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
                style = MaterialTheme.typography.titleMedium.copy(
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 17.sp,
                ),
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .weight(1f)
                    .padding(horizontal = 6.dp),
            )

            // Lyrics Sheet Toggle
            IconButton(onClick = { showLyricsSheet = true }) {
                Icon(
                    imageVector = Icons.Default.Lyrics,
                    contentDescription = stringResource(R.string.lyrics_tab_lyrics),
                    tint = Color.White,
                )
            }

            // Sleep Timer Toggle (terisolasi dalam leaf composable agar tick 1 detik tidak me-recompose AudioPlayerSlide)
            AudioSlideSleepTimerButton(onClick = { showSleepTimerSheet = true })

            // Overflow Menu untuk opsi sekunder agar judul tidak terhimpit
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
                    val audioEqState by AudioEffectsController.state.collectAsState()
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
                        text = { Text(stringResource(R.string.audio_eq_title)) },
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Default.GraphicEq,
                                contentDescription = null,
                                tint = if (audioEqState.isActiveAny) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                            )
                        },
                        onClick = {
                            showOverflowMenu = false
                            showEqualizerSheet = true
                        },
                    )

                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.audio_mixer_title)) },
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Default.Tune,
                                contentDescription = null,
                            )
                        },
                        onClick = {
                            showOverflowMenu = false
                            showAudioMixerSheet = true
                        },
                    )

                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.action_identify_song)) },
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Default.Mic,
                                contentDescription = null,
                            )
                        },
                        onClick = {
                            showOverflowMenu = false
                            triggerIdentifySong(bypassHeadsetCheck = false)
                        },
                    )

                    HorizontalDivider()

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
                        text = { Text(stringResource(R.string.action_share)) },
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Default.Share,
                                contentDescription = null,
                            )
                        },
                        onClick = {
                            showOverflowMenu = false
                            onShare()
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

        // Seekbar & Durations (terisolasi agar polling 250ms hanya me-recompose blok seekbar)
        AudioSlideSeekSection(
            progress = progressHolder,
            isPlaying = isPlaying,
        )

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
                        progressHolder.currentPositionMs = newPos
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
                            sourceUrl = slide.sourceUrl,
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
                        val maxPos = if (progressHolder.durationMs > 0) progressHolder.durationMs else player.duration
                        val rawTarget = player.currentPosition + audioSkipMs
                        val newPos = if (maxPos > 0L) rawTarget.coerceAtMost(maxPos) else rawTarget.coerceAtLeast(0L)
                        player.seekTo(newPos)
                        progressHolder.currentPositionMs = newPos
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
                durationSec = progressHolder.durationMs.takeIf { it > 0L }?.let { (it / 1000L).toInt() },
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

        if (showEqualizerSheet) {
            AudioEqualizerBottomSheet(onDismiss = { showEqualizerSheet = false })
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
    }

    androidx.compose.material3.SnackbarHost(
        hostState = snackbarHostState,
        modifier = Modifier.align(Alignment.BottomCenter),
    )
    }
}

private class AudioSlideProgressHolder(
    initialPositionMs: Long = 0L,
    initialDurationMs: Long = 0L,
) {
    var currentPositionMs by mutableLongStateOf(initialPositionMs)
    var durationMs by mutableLongStateOf(initialDurationMs)
    var isDraggingSlider by mutableStateOf(false)
    var sliderPositionMs by mutableLongStateOf(0L)
}

@Composable
private fun AudioSlideSleepTimerButton(
    onClick: () -> Unit,
) {
    val sleepTimerState by PlaybackService.sleepTimerState.collectAsState()
    IconButton(onClick = onClick) {
        Icon(
            imageVector = Icons.Default.Bedtime,
            contentDescription = stringResource(R.string.sleep_timer_title),
            tint = if (sleepTimerState.isActive) MaterialTheme.colorScheme.primary else Color.White,
        )
    }
}

@Composable
private fun AudioSlideSeekSection(
    progress: AudioSlideProgressHolder,
    isPlaying: Boolean,
) {
    val context = LocalContext.current
    val sponsorSegments by PlaybackService.sponsorSegments.collectAsState()
    val autoSkippedBanner by PlaybackService.activeAutoSkippedSegment.collectAsState()
    val sbEnabled by remember {
        UserPreferencesRepository.observeSponsorBlockEnabled(context)
    }.collectAsState()
    val sbAutoSkip by remember {
        UserPreferencesRepository.observeSponsorBlockAutoSkip(context)
    }.collectAsState()

    val durationMs = progress.durationMs
    val displayPos = if (progress.isDraggingSlider) {
        progress.sliderPositionMs.coerceIn(0L, durationMs.coerceAtLeast(0L))
    } else if (durationMs > 0L) {
        progress.currentPositionMs.coerceIn(0L, durationMs)
    } else {
        0L
    }
    val activeManualSegment: SponsorSegment? = if (!sbEnabled || sponsorSegments.isEmpty() || progress.isDraggingSlider) {
        null
    } else {
        sponsorSegments.firstOrNull { seg ->
            val needsManual = !sbAutoSkip || PlaybackService.isSponsorSegmentHandled(seg.uuid)
            needsManual && displayPos >= seg.startMs && displayPos < (seg.endMs - 300L)
        }
    }
    val bannerSegment = activeManualSegment ?: autoSkippedBanner

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 24.dp),
    ) {
        if (bannerSegment != null) {
            val isManual = activeManualSegment != null
            val catColor = Color(bannerSegment.category.colorArgb)
            val catLabel = stringResource(bannerSegment.category.labelRes)
            Surface(
                shape = RoundedCornerShape(50),
                color = Color(0xCC0E1018),
                border = BorderStroke(1.dp, catColor.copy(alpha = 0.65f)),
                modifier = Modifier
                    .align(Alignment.End)
                    .padding(bottom = 8.dp),
            ) {
                Row(
                    modifier = Modifier.padding(start = 12.dp, end = 8.dp, top = 5.dp, bottom = 5.dp),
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
                        color = Color.White,
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Surface(
                        onClick = {
                            if (isManual) {
                                PlaybackService.skipSponsorSegmentNow(bannerSegment)
                                progress.currentPositionMs = bannerSegment.endMs
                            } else {
                                PlaybackService.undoAutoSkipSponsorSegment(bannerSegment)
                                progress.currentPositionMs = bannerSegment.startMs
                            }
                        },
                        shape = RoundedCornerShape(50),
                        color = if (isManual) catColor else Color.White.copy(alpha = 0.16f),
                    ) {
                        Text(
                            text = if (isManual) "Skip" else stringResource(R.string.undo),
                            color = if (isManual) Color.Black else catColor,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 9.dp, vertical = 3.dp),
                        )
                    }
                }
            }
        }

        SleekMusicSeekBar(
            positionMs = displayPos,
            durationMs = durationMs,
            isPlaying = isPlaying,
            isResolving = durationMs <= 0L,
            lightOnDark = true,
            sponsorSegments = if (sbEnabled) sponsorSegments else emptyList(),
            onSeekPreview = { ms ->
                progress.isDraggingSlider = true
                progress.sliderPositionMs = ms
            },
            onSeekCommit = { ms ->
                PlaybackService.activePlayer?.seekTo(ms)
                progress.currentPositionMs = ms
                progress.isDraggingSlider = false
            },
            onSeekCancel = {
                progress.isDraggingSlider = false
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
}

