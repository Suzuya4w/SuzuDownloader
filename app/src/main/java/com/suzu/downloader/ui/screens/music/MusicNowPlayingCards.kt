package com.suzu.downloader.ui.screens.music

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.BackHandler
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
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Lyrics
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
import androidx.compose.ui.res.painterResource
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
import com.suzu.downloader.data.model.SavedMusicPlaylist
import com.suzu.downloader.data.model.SupportedPlatform
import com.suzu.downloader.data.model.stripLeadingArtistFromTitle
import com.suzu.downloader.data.preferences.MusicPlayerStyle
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
import com.suzu.downloader.ui.components.SleekMusicSeekBar
import com.suzu.downloader.ui.components.SleepTimerBottomSheet
import com.suzu.downloader.ui.components.TrackLyricsPanel
import com.suzu.downloader.ui.components.formatSleepTimerCountdown
import com.suzu.downloader.ui.components.rememberCachedDrawableImageBitmap
import com.suzu.downloader.ui.components.rememberSynchronizedDiscAngle
import com.suzu.downloader.util.DevicePerformanceUtils
import com.suzu.downloader.util.MusicVisualPerformanceProfile
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.sin

@Composable
internal fun NowPlayingCard(
    state: AudioPlaybackState,
    style: MusicPlayerStyle,
    showSpectrum: Boolean,
    dynamicIslandEnabled: Boolean,
    idleQueueCount: Int,
    isCollapsed: Boolean,
    isActiveSurface: Boolean = true,
    performanceProfile: MusicVisualPerformanceProfile? = null,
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
    val context = LocalContext.current
    val resolvedProfile = performanceProfile ?: remember(context) {
        DevicePerformanceUtils.resolveMusicVisualPerformanceProfile(context)
    }
    val progress = rememberPlaybackProgressState(state, active = isActiveSurface)
    val effectiveSpectrum = showSpectrum && isActiveSurface

    val renderStyleCard: @Composable (MusicPlayerStyle, Boolean) -> Unit = { targetStyle, allowCollapse ->
        val collapseAction: (() -> Unit)? = if (allowCollapse) {
            { onCollapsedChange(true) }
        } else {
            null
        }
        when (targetStyle) {
            MusicPlayerStyle.SPOTLIGHT -> SpotlightNowPlayingCard(
                state = state,
                progress = progress,
                showSpectrum = effectiveSpectrum,
                isModalFocus = false,
                isActiveSurface = isActiveSurface,
                performanceProfile = resolvedProfile,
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
                showSpectrum = effectiveSpectrum,
                isModalFocus = false,
                isActiveSurface = isActiveSurface,
                performanceProfile = resolvedProfile,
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
                showSpectrum = effectiveSpectrum,
                isModalFocus = false,
                isActiveSurface = isActiveSurface,
                performanceProfile = resolvedProfile,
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
            renderStyleCard(style, false)
        }
        return
    }

    DynamicIslandPlayerContainer(
        state = state,
        style = style,
        showSpectrum = effectiveSpectrum,
        progressFractionProvider = {
            val dur = progress.durationMs
            if (dur > 0L) (progress.positionMs.toFloat() / dur.toFloat()).coerceIn(0f, 1f) else 0f
        },
        idleQueueCount = idleQueueCount,
        isCollapsedByUser = isCollapsed,
        isActiveSurface = isActiveSurface,
        performanceProfile = resolvedProfile,
        onCollapsedChange = onCollapsedChange,
        onIdleClick = onIdleClick,
        onTogglePlayPause = onTogglePlayPause,
        onSkipNext = onSkipNext,
    ) { animatedStyle ->
        renderStyleCard(animatedStyle, true)
    }
}

@Composable
internal fun AudioSpectrumStrip(
    isPlaying: Boolean,
    lightOnDark: Boolean,
    barHeight: Dp = 32.dp,
    topSpacing: Dp = 6.dp,
    minFrameIntervalNanos: Long? = null,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val resolvedFrameIntervalNanos = minFrameIntervalNanos ?: remember(context) {
        DevicePerformanceUtils.spectrumMinFrameIntervalNanos(context)
    }
    val barCount = PlaybackService.SPECTRUM_BAND_COUNT
    val baseColor = MaterialTheme.colorScheme.primary
    val midColor = if (lightOnDark) Color(0xFFFFE0B5) else MaterialTheme.colorScheme.tertiary
    val peakAccent = if (lightOnDark) Color.White else MaterialTheme.colorScheme.tertiary
    // Pre-alokasi Brush gradien per-bar sekali saja agar tidak memicu alokasi 24 Brush/List tiap frame
    val barBrushes = remember(baseColor, midColor, peakAccent, barCount) {
        val topTint = Color(
            red = peakAccent.red * 0.65f + baseColor.red * 0.35f,
            green = peakAccent.green * 0.65f + baseColor.green * 0.35f,
            blue = peakAccent.blue * 0.65f + baseColor.blue * 0.35f,
            alpha = 1f,
        )
        Array(barCount) { i ->
            val t = i.toFloat() / (barCount - 1).coerceAtLeast(1)
            val lowTint = Color(
                red = baseColor.red * (1f - t * 0.45f) + midColor.red * (t * 0.45f),
                green = baseColor.green * (1f - t * 0.45f) + midColor.green * (t * 0.45f),
                blue = baseColor.blue * (1f - t * 0.45f) + midColor.blue * (t * 0.45f),
                alpha = 0.85f,
            )
            Brush.verticalGradient(colors = listOf(topTint, lowTint))
        }
    }
    val targetLevels = remember(barCount) { FloatArray(barCount) }
    val displayLevels = remember(barCount) { FloatArray(barCount) }
    val peakLevels = remember(barCount) { FloatArray(barCount) }
    val peakHoldTimers = remember(barCount) { FloatArray(barCount) }
    var drawTick by remember { mutableLongStateOf(0L) }

    LaunchedEffect(isPlaying, barCount, resolvedFrameIntervalNanos) {
        if (!isPlaying) {
            targetLevels.fill(0f)
            peakHoldTimers.fill(0f)
            var lastNanos = 0L
            while (isActive) {
                var anyActive = false
                withFrameNanos { frameNanos ->
                    if (lastNanos != 0L && (frameNanos - lastNanos) < resolvedFrameIntervalNanos) {
                        anyActive = true
                        return@withFrameNanos
                    }
                    val dt = if (lastNanos == 0L) (1f / 60f) else ((frameNanos - lastNanos) / 1_000_000_000f).coerceIn(0.001f, 0.06f)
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
                    if (lastNanos != 0L && (frameNanos - lastNanos) < resolvedFrameIntervalNanos) {
                        return@withFrameNanos
                    }
                    val dt = if (lastNanos == 0L) (1f / 60f) else ((frameNanos - lastNanos) / 1_000_000_000f).coerceIn(0.001f, 0.06f)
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
        // Baca drawTick hanya di dalam fase Draw agar animasi tidak memicu recomposition.
        @Suppress("UNUSED_VARIABLE")
        val tick = drawTick
        val gap = 2.dp.toPx()
        val barWidth = ((size.width - gap * (barCount - 1)) / barCount).coerceAtLeast(2f)
        val minBarHeight = 2.dp.toPx()
        val capHeight = 2.dp.toPx()
        val corner = (barWidth / 2f).coerceAtMost(2.5.dp.toPx())
        val barCornerRadius = CornerRadius(corner, corner)
        val glowCornerRadius = CornerRadius(corner + 1f, corner + 1f)
        val glowPadX = 0.8.dp.toPx()
        val glowPadY = 1.dp.toPx()
        val usableHeight = (size.height - capHeight - 1.5.dp.toPx()).coerceAtLeast(minBarHeight)

        for (i in 0 until barCount) {
            val raw = displayLevels[i].coerceIn(0f, 1f)
            val active = raw > 0.004f
            val h = minBarHeight + (usableHeight - minBarHeight) * raw
            val x = i * (barWidth + gap)
            val y = size.height - h

            // Soft glow di belakang bar aktif yang tinggi
            if (raw > 0.16f) {
                val glowAlpha = ((raw - 0.16f) * 0.30f).coerceAtMost(0.26f)
                drawRoundRect(
                    color = baseColor,
                    alpha = glowAlpha,
                    topLeft = Offset(x - glowPadX, (y - glowPadY).coerceAtLeast(0f)),
                    size = Size(barWidth + glowPadX * 2f, h + glowPadY),
                    cornerRadius = glowCornerRadius,
                )
            }

            val barAlpha = if (isPlaying || active) (0.58f + 0.42f * raw) else 0.20f
            drawRoundRect(
                brush = barBrushes[i],
                alpha = barAlpha,
                topLeft = Offset(x, y),
                size = Size(barWidth, h),
                cornerRadius = barCornerRadius,
            )

            // Peak-hold cap di atas puncak bar
            val peak = peakLevels[i].coerceIn(0f, 1f)
            if (peak > 0.04f) {
                val peakBarTop = size.height - (minBarHeight + (usableHeight - minBarHeight) * peak)
                val capY = (peakBarTop - capHeight - glowPadY).coerceAtLeast(0f)
                drawRoundRect(
                    color = peakAccent,
                    alpha = (0.45f + 0.55f * peak).coerceIn(0f, 1f),
                    topLeft = Offset(x, capY),
                    size = Size(barWidth, capHeight),
                    cornerRadius = barCornerRadius,
                )
            }
        }
    }
}

internal class PlaybackProgressHolder {
    var positionMs by mutableLongStateOf(0L)
    var durationMs by mutableLongStateOf(0L)
    var isSeeking by mutableStateOf(false)
    var seekPreviewMs by mutableLongStateOf(0L)
}

@Composable
internal fun rememberPlaybackProgressState(
    state: AudioPlaybackState,
    active: Boolean = true,
): PlaybackProgressHolder {
    val holder = remember { PlaybackProgressHolder() }
    LaunchedEffect(active, state.isActive, state.isPlaying, state.currentIndex, state.mediaUri, state.isResolvingTrack) {
        if (!active) return@LaunchedEffect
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
internal fun NowPlayingSeekSection(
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
internal fun RepeatCountChipRow(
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
internal fun NowPlayingTransportRow(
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
    isActiveSurface: Boolean = true,
    performanceProfile: MusicVisualPerformanceProfile,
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
    val density = LocalDensity.current
    val blurMod = remember(performanceProfile.enableRealtimeBlur) {
        if (performanceProfile.enableRealtimeBlur) Modifier.blur(16.dp) else Modifier
    }
    val thumbSize = if (isModalFocus) 78.dp else 76.dp
    val thumbPx = with(density) { thumbSize.roundToPx() }
    val bgImageRequest = remember(state.thumbnailUrl) {
        state.thumbnailUrl?.takeIf { it.isNotBlank() }?.let { url ->
            ImageRequest.Builder(context)
                .data(url)
                .size(256)
                .build()
        }
    }
    val thumbImageRequest = remember(state.thumbnailUrl, thumbPx) {
        state.thumbnailUrl?.takeIf { it.isNotBlank() }?.let { url ->
            ImageRequest.Builder(context)
                .data(url)
                .size(thumbPx)
                .crossfade(180)
                .build()
        }
    }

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
            if (bgImageRequest != null) {
                AsyncImage(
                    model = bgImageRequest,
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
                        if (thumbImageRequest != null) {
                            AsyncImage(
                                model = thumbImageRequest,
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
                                    overflow = if (isActiveSurface) TextOverflow.Clip else TextOverflow.Ellipsis,
                                    modifier = Modifier
                                        .weight(1f)
                                        .then(
                                            if (isActiveSurface) {
                                                Modifier.basicMarquee(iterations = Int.MAX_VALUE, velocity = 36.dp)
                                            } else {
                                                Modifier
                                            }
                                        ),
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
                                minFrameIntervalNanos = performanceProfile.spectrumMinFrameIntervalNanos,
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
                        minFrameIntervalNanos = performanceProfile.spectrumMinFrameIntervalNanos,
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
    isActiveSurface: Boolean = true,
    performanceProfile: MusicVisualPerformanceProfile,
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
        animate = isActiveSurface && state.isPlaying,
        minFrameIntervalNanos = performanceProfile.discRotationMinFrameIntervalNanos,
    )

    val shape = RoundedCornerShape(22.dp)
    val caseSize = if (isModalFocus) 148.dp else 96.dp
    val caseWidth = caseSize * 1.145f
    val density = LocalDensity.current
    val discSize = caseSize * 0.878f
    val discOffsetX = caseWidth * 0.0339f
    val discOffsetY = -caseSize * 0.0072f
    val deckW = with(density) { (if (isModalFocus) 380.dp else 360.dp).roundToPx().coerceIn(320, 640) }
    val deckH = with(density) { (if (isModalFocus) 320.dp else 210.dp).roundToPx().coerceIn(180, 480) }
    val deckBgBitmap = rememberCachedDrawableImageBitmap(
        resId = R.drawable.cd_deck_bg,
        reqWidthPx = deckW,
        reqHeightPx = deckH,
    )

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
            if (deckBgBitmap != null) {
                Image(
                    bitmap = deckBgBitmap,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.matchParentSize(),
                )
            }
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
                                        overflow = if (isActiveSurface) TextOverflow.Clip else TextOverflow.Ellipsis,
                                        modifier = Modifier
                                            .weight(1f)
                                            .then(
                                                if (isActiveSurface) {
                                                    Modifier.basicMarquee(iterations = Int.MAX_VALUE, velocity = 36.dp)
                                                } else {
                                                    Modifier
                                                }
                                            ),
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
                                    minFrameIntervalNanos = performanceProfile.spectrumMinFrameIntervalNanos,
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
                        minFrameIntervalNanos = performanceProfile.spectrumMinFrameIntervalNanos,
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
    val density = LocalDensity.current
    val caseHeightPx = with(density) { caseSize.roundToPx() }
    val caseWidthPx = with(density) { caseWidth.roundToPx() }
    val discPx = with(density) { discSize.roundToPx() }

    val discArtRequest = remember(state.thumbnailUrl, discPx) {
        state.thumbnailUrl?.takeIf { it.isNotBlank() }?.let { url ->
            ImageRequest.Builder(context)
                .data(url)
                .size(discPx)
                .crossfade(180)
                .build()
        }
    }
    val sheenBitmap = rememberCachedDrawableImageBitmap(
        resId = R.drawable.cd_disc_sheen,
        reqWidthPx = discPx,
        reqHeightPx = discPx,
    )
    val jewelCaseBitmap = rememberCachedDrawableImageBitmap(
        resId = R.drawable.cd_jewel_case_overlay,
        reqWidthPx = caseWidthPx,
        reqHeightPx = caseHeightPx,
    )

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
                if (discArtRequest != null) {
                    AsyncImage(
                        model = discArtRequest,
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
            if (sheenBitmap != null) {
                Image(
                    bitmap = sheenBitmap,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.matchParentSize(),
                )
            }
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
        if (jewelCaseBitmap != null) {
            Image(
                bitmap = jewelCaseBitmap,
                contentDescription = null,
                contentScale = ContentScale.FillBounds,
                modifier = Modifier.matchParentSize(),
            )
        }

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
    isActiveSurface: Boolean = true,
    performanceProfile: MusicVisualPerformanceProfile,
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
                val density = LocalDensity.current
                val thumbSize = if (isModalFocus) 78.dp else 74.dp
                val thumbPx = with(density) { thumbSize.roundToPx() }
                val thumbRequest = remember(state.thumbnailUrl, thumbPx) {
                    state.thumbnailUrl?.takeIf { it.isNotBlank() }?.let { url ->
                        ImageRequest.Builder(context)
                            .data(url)
                            .size(thumbPx)
                            .crossfade(180)
                            .build()
                    }
                }
                Box(
                    modifier = Modifier
                        .size(thumbSize)
                        .aspectRatio(1f)
                        .clip(RoundedCornerShape(12.dp))
                        .background(MaterialTheme.colorScheme.primaryContainer),
                    contentAlignment = Alignment.Center,
                ) {
                    if (thumbRequest != null) {
                        AsyncImage(
                            model = thumbRequest,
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
                                overflow = if (isActiveSurface) TextOverflow.Clip else TextOverflow.Ellipsis,
                                modifier = Modifier
                                    .weight(1f)
                                    .then(
                                        if (isActiveSurface) {
                                            Modifier.basicMarquee(iterations = Int.MAX_VALUE, velocity = 36.dp)
                                        } else {
                                            Modifier
                                        }
                                    ),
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
                            minFrameIntervalNanos = performanceProfile.spectrumMinFrameIntervalNanos,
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
                    minFrameIntervalNanos = performanceProfile.spectrumMinFrameIntervalNanos,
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
internal fun SpotlightFocusOverlay(
    state: AudioPlaybackState,
    style: MusicPlayerStyle,
    showSpectrum: Boolean,
    initialShowLyrics: Boolean = false,
    performanceProfile: MusicVisualPerformanceProfile? = null,
    cardModifier: Modifier = Modifier,
    onTogglePlayPause: () -> Unit,
    onSkipPrevious: () -> Unit,
    onSkipNext: () -> Unit,
    onSelectRepeatMode: (AudioRepeatMode, Int?) -> Unit,
    onOpenRepeatPicker: () -> Unit,
    onShuffleQueue: () -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val resolvedProfile = performanceProfile ?: remember(context) {
        DevicePerformanceUtils.resolveMusicVisualPerformanceProfile(context)
    }
    val progress = rememberPlaybackProgressState(state)
    var showLyricsTab by remember(initialShowLyrics) { mutableStateOf(initialShowLyrics) }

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
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = cardModifier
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
                    val blurMod = remember(resolvedProfile.enableRealtimeBlur) {
                        if (resolvedProfile.enableRealtimeBlur) Modifier.blur(18.dp) else Modifier
                    }
                    val lyricsBgRequest = remember(state.thumbnailUrl) {
                        state.thumbnailUrl?.takeIf { it.isNotBlank() }?.let { url ->
                            ImageRequest.Builder(context)
                                .data(url)
                                .size(256)
                                .build()
                        }
                    }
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
                            if (lyricsBgRequest != null) {
                                AsyncImage(
                                    model = lyricsBgRequest,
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
                            isActiveSurface = true,
                            performanceProfile = resolvedProfile,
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
                            isActiveSurface = true,
                            performanceProfile = resolvedProfile,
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
                            isActiveSurface = true,
                            performanceProfile = resolvedProfile,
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

