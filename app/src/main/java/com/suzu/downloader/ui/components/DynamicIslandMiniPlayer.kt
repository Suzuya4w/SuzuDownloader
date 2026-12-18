package com.suzu.downloader.ui.components

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Audiotrack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.OpenInFull
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.suzu.downloader.R
import com.suzu.downloader.data.model.MusicPlayerVisualConfig
import com.suzu.downloader.data.model.PlayerBackdropModule
import com.suzu.downloader.data.preferences.UserPreferencesRepository
import com.suzu.downloader.downloader.DownloadFormatUtils
import com.suzu.downloader.service.AudioPlaybackState
import com.suzu.downloader.service.PlaybackService
import com.suzu.downloader.util.DevicePerformanceUtils
import kotlinx.coroutines.delay

/**
 * Floating Dynamic Island Mini Player untuk HomeScreen.
 *
 * - Default tampil sebagai kapsul mengambang ringkas dengan cover bertema
 *   (Spotlight / CD berputar / Compact), live mini equalizer, dan progress bar tipis.
 * - Tombol panah atas memperluas kapsul menjadi mini-deck dengan seekbar + kontrol penuh.
 * - Tap pada cover/judul langsung membuka pemutar penuh.
 */
@Composable
fun DynamicIslandMiniPlayer(
    visible: Boolean,
    state: AudioPlaybackState,
    onTogglePlayPause: () -> Unit,
    onSkipPrevious: () -> Unit,
    onSkipNext: () -> Unit,
    onStop: () -> Unit,
    onOpenPlayer: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val dynamicIslandEnabled by remember {
        UserPreferencesRepository.observeMusicDynamicIslandEnabled(context)
    }.collectAsState()

    if (!dynamicIslandEnabled) {
        if (visible && state.isActive) {
            StaticMiniPlayerBar(
                state = state,
                onTogglePlayPause = onTogglePlayPause,
                onSkipPrevious = onSkipPrevious,
                onSkipNext = onSkipNext,
                onStop = onStop,
                onOpenPlayer = onOpenPlayer,
                modifier = modifier,
            )
        }
        return
    }

    var isExpanded by remember { mutableStateOf(false) }

    LaunchedEffect(visible, state.isActive) {
        if (!visible || !state.isActive) {
            isExpanded = false
        }
    }

    AnimatedVisibility(
        visible = visible && state.isActive,
        enter = slideInVertically(
            initialOffsetY = { it / 2 },
            animationSpec = tween(durationMillis = 210, easing = FastOutSlowInEasing),
        ) + fadeIn(tween(180)) + scaleIn(
            initialScale = 0.90f,
            transformOrigin = TransformOrigin(0.5f, 1f),
            animationSpec = tween(durationMillis = 210, easing = FastOutSlowInEasing),
        ),
        exit = slideOutVertically(
            targetOffsetY = { it / 2 },
            animationSpec = tween(durationMillis = 160, easing = FastOutSlowInEasing),
        ) + fadeOut(tween(140)) + scaleOut(
            targetScale = 0.92f,
            transformOrigin = TransformOrigin(0.5f, 1f),
            animationSpec = tween(durationMillis = 150),
        ),
        modifier = modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(horizontal = 12.dp, vertical = 8.dp),
    ) {
        val visualConfig by remember {
            UserPreferencesRepository.observeMusicPlayerVisualConfig(context)
        }.collectAsState()
        val spectrumEnabled = remember(state.isActive, isExpanded) {
            UserPreferencesRepository.isMusicSpectrumEnabledSync(context)
        }
        val visualPerfMode by remember {
            UserPreferencesRepository.observeMusicVisualPerformanceMode(context)
        }.collectAsState()
        val performanceProfile = remember(context, visualPerfMode) {
            DevicePerformanceUtils.resolveMusicVisualPerformanceProfile(context, visualPerfMode)
        }
        val coverPalette = rememberAdaptiveCoverPalette(
            thumbnailUrl = state.thumbnailUrl,
            enabled = visualConfig.needsAdaptiveCoverPalette(performanceProfile.enableRealtimeBlur),
        )
        val tokens = rememberResolvedPlayerVisualTokens(
            config = visualConfig,
            coverPalette = coverPalette,
        )

        val progressHolder = remember { MiniPlayerProgressHolder() }

        LaunchedEffect(state.isActive, state.isPlaying, state.currentIndex, state.mediaUri, state.isResolvingTrack, isExpanded) {
            progressHolder.durationMs = state.durationHintMs
            if (!progressHolder.isSeeking && state.isResolvingTrack) {
                progressHolder.positionMs = 0L
            }
            while (state.isActive) {
                val player = PlaybackService.activePlayer
                if (player != null) {
                    val dur = player.duration.takeIf { it > 0L } ?: state.durationHintMs
                    progressHolder.durationMs = dur
                    if (!progressHolder.isSeeking) {
                        progressHolder.positionMs = if (state.isResolvingTrack) 0L else player.currentPosition.coerceAtLeast(0L)
                    }
                }
                delay(if (isExpanded) 280L else 450L)
            }
        }

        val miniDiscAngleState = rememberSynchronizedDiscAngle(
            isActive = state.isActive,
            isPlaying = state.isPlaying,
            animate = state.isPlaying && visualConfig.usesSpinningDisc,
            minFrameIntervalNanos = performanceProfile.discRotationMinFrameIntervalNanos,
        )

        val isDarkStyle = tokens.lightOnDark
        val containerColor = tokens.islandContainerColor
        val contentColor = tokens.titleColor
        val subColor = tokens.subtitleColor
        val accentColor = tokens.accentColor
        val borderColor = if (state.isResolvingTrack) accentColor.copy(alpha = 0.55f) else tokens.borderColor

        val subtitle = when {
            state.isResolvingTrack -> stringResource(R.string.mini_player_resolving)
            state.isQueueMode -> {
                val pos = "${state.currentIndex + 1}/${state.queueSize}"
                if (state.artist.isNotBlank()) "${state.artist} • $pos" else pos
            }
            state.isPlaying -> stringResource(R.string.mini_player_playing)
            else -> stringResource(R.string.mini_player_paused)
        }

        Box(
            modifier = Modifier.fillMaxWidth(),
            contentAlignment = Alignment.BottomCenter,
        ) {
            AnimatedContent(
                targetState = isExpanded,
                contentAlignment = Alignment.BottomCenter,
                transitionSpec = {
                    val enter = fadeIn(tween(180, delayMillis = 25)) +
                        scaleIn(
                            initialScale = 0.92f,
                            transformOrigin = TransformOrigin(0.5f, 1f),
                            animationSpec = tween(210, easing = FastOutSlowInEasing),
                        )
                    val exit = fadeOut(tween(110)) +
                        scaleOut(
                            targetScale = 0.94f,
                            transformOrigin = TransformOrigin(0.5f, 1f),
                            animationSpec = tween(120),
                        )
                    (enter togetherWith exit).using(
                        SizeTransform(clip = false) { _, _ ->
                            tween(durationMillis = 220, easing = FastOutSlowInEasing)
                        }
                    )
                },
                label = "mini_island_expand_transition",
            ) { expanded ->
                if (!expanded) {
                    Surface(
                        shape = RoundedCornerShape(28.dp),
                        color = containerColor,
                        shadowElevation = 6.dp,
                        border = BorderStroke(1.dp, borderColor),
                        modifier = Modifier
                            .widthIn(min = 256.dp, max = 360.dp)
                            .fillMaxWidth(0.92f),
                    ) {
                        Box(modifier = Modifier.fillMaxWidth()) {
                            if (visualConfig.backdropModule == PlayerBackdropModule.BLURRED_COVER ||
                                visualConfig.backdropModule == PlayerBackdropModule.ADAPTIVE_TINT
                            ) {
                                Box(
                                    modifier = Modifier
                                        .matchParentSize()
                                        .background(
                                            Brush.horizontalGradient(
                                                colors = listOf(
                                                    accentColor.copy(alpha = 0.16f),
                                                    Color.Transparent,
                                                    accentColor.copy(alpha = 0.08f),
                                                )
                                            )
                                        ),
                                )
                            }

                            Column(modifier = Modifier.fillMaxWidth()) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable(onClick = onOpenPlayer)
                                        .padding(start = 8.dp, end = 6.dp, top = 7.dp, bottom = 7.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    MiniIslandCover(
                                        state = state,
                                        isDiscStyle = visualConfig.usesSpinningDisc,
                                        size = 36.dp,
                                        discAngleProvider = { miniDiscAngleState.floatValue },
                                        isDarkStyle = isDarkStyle,
                                    )

                                    Spacer(modifier = Modifier.width(10.dp))

                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = state.title.ifBlank { "Audio" },
                                            style = MaterialTheme.typography.bodySmall,
                                            fontWeight = FontWeight.SemiBold,
                                            color = contentColor,
                                            maxLines = 1,
                                            modifier = Modifier.basicMarquee(
                                                iterations = Int.MAX_VALUE,
                                                velocity = 32.dp,
                                            ),
                                        )
                                        Text(
                                            text = subtitle,
                                            style = MaterialTheme.typography.labelSmall,
                                            fontSize = 10.sp,
                                            color = if (state.isPlaying || state.isResolvingTrack) {
                                                accentColor
                                            } else {
                                                subColor
                                            },
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }

                                    if (spectrumEnabled && state.isPlaying && !state.isResolvingTrack) {
                                        Spacer(modifier = Modifier.width(6.dp))
                                        MiniIslandEqualizer(
                                            barColor = accentColor,
                                            peakColor = contentColor,
                                            isPlaying = state.isPlaying,
                                            minFrameIntervalNanos = performanceProfile.spectrumMinFrameIntervalNanos,
                                        )
                                    }

                                    Spacer(modifier = Modifier.width(2.dp))

                                    IconButton(
                                        onClick = onTogglePlayPause,
                                        enabled = !state.isResolvingTrack,
                                        modifier = Modifier.size(32.dp),
                                    ) {
                                        Icon(
                                            imageVector = if (state.isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                                            contentDescription = stringResource(
                                                if (state.isPlaying) R.string.action_pause else R.string.watch_queue_play
                                            ),
                                            tint = contentColor,
                                            modifier = Modifier.size(20.dp),
                                        )
                                    }

                                    if (state.isQueueMode && state.hasNext) {
                                        IconButton(
                                            onClick = onSkipNext,
                                            enabled = !state.isResolvingTrack,
                                            modifier = Modifier.size(28.dp),
                                        ) {
                                            Icon(
                                                imageVector = Icons.Default.SkipNext,
                                                contentDescription = stringResource(R.string.mini_player_next),
                                                tint = contentColor.copy(alpha = 0.85f),
                                                modifier = Modifier.size(18.dp),
                                            )
                                        }
                                    }

                                    IconButton(
                                        onClick = { isExpanded = true },
                                        modifier = Modifier.size(28.dp),
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.KeyboardArrowUp,
                                            contentDescription = stringResource(R.string.music_island_more_controls),
                                            tint = subColor,
                                            modifier = Modifier.size(18.dp),
                                        )
                                    }
                                }

                                IslandThinProgressBar(
                                    progressFractionProvider = {
                                        val dur = progressHolder.durationMs
                                        if (dur > 0L) {
                                            (progressHolder.positionMs.toFloat() / dur.toFloat()).coerceIn(0f, 1f)
                                        } else {
                                            0f
                                        }
                                    },
                                    trackColor = contentColor.copy(alpha = 0.08f),
                                    accentColor = accentColor,
                                )
                            }
                        }
                    }
                } else {
                    Surface(
                        shape = RoundedCornerShape(visualConfig.cornerStyle.radiusDp.dp),
                        color = containerColor,
                        shadowElevation = 8.dp,
                        border = BorderStroke(1.dp, borderColor),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Box(modifier = Modifier.fillMaxWidth()) {
                            if (visualConfig.backdropModule == PlayerBackdropModule.BLURRED_COVER ||
                                visualConfig.backdropModule == PlayerBackdropModule.ADAPTIVE_TINT
                            ) {
                                Box(
                                    modifier = Modifier
                                        .matchParentSize()
                                        .background(
                                            Brush.verticalGradient(
                                                colors = listOf(
                                                    accentColor.copy(alpha = 0.14f),
                                                    Color.Transparent,
                                                )
                                            )
                                        ),
                                )
                            }

                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Box(modifier = Modifier.clickable(onClick = onOpenPlayer)) {
                                        MiniIslandCover(
                                            state = state,
                                            isDiscStyle = visualConfig.usesSpinningDisc,
                                            size = 46.dp,
                                            discAngleProvider = { miniDiscAngleState.floatValue },
                                            isDarkStyle = isDarkStyle,
                                        )
                                    }

                                    Spacer(modifier = Modifier.width(10.dp))

                                    Column(
                                        modifier = Modifier
                                            .weight(1f)
                                            .clickable(onClick = onOpenPlayer),
                                    ) {
                                        Text(
                                            text = state.title.ifBlank { "Audio" },
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = FontWeight.Bold,
                                            color = contentColor,
                                            maxLines = 1,
                                            modifier = Modifier.basicMarquee(
                                                iterations = Int.MAX_VALUE,
                                                velocity = 34.dp,
                                            ),
                                        )
                                        Text(
                                            text = subtitle,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = if (state.isPlaying || state.isResolvingTrack) {
                                                accentColor
                                            } else {
                                                subColor
                                            },
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }

                                    IconButton(
                                        onClick = onOpenPlayer,
                                        modifier = Modifier.size(30.dp),
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.OpenInFull,
                                            contentDescription = stringResource(R.string.music_island_open_player),
                                            tint = contentColor.copy(alpha = 0.85f),
                                            modifier = Modifier.size(16.dp),
                                        )
                                    }

                                    IconButton(
                                        onClick = { isExpanded = false },
                                        modifier = Modifier.size(30.dp),
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.KeyboardArrowDown,
                                            contentDescription = stringResource(R.string.music_island_less_controls),
                                            tint = subColor,
                                            modifier = Modifier.size(18.dp),
                                        )
                                    }
                                }

                                MiniIslandExpandedSeekSection(
                                    state = state,
                                    progress = progressHolder,
                                    isDarkStyle = isDarkStyle,
                                    subColor = subColor,
                                    accentColor = accentColor,
                                    contentColor = contentColor,
                                )
                                Spacer(modifier = Modifier.height(4.dp))

                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    if (spectrumEnabled && state.isPlaying && !state.isResolvingTrack) {
                                        MiniIslandEqualizer(
                                            barColor = accentColor,
                                            peakColor = contentColor,
                                            isPlaying = state.isPlaying,
                                            minFrameIntervalNanos = performanceProfile.spectrumMinFrameIntervalNanos,
                                        )
                                    } else {
                                        Spacer(modifier = Modifier.width(18.dp))
                                    }

                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        if (state.isQueueMode) {
                                            IconButton(
                                                onClick = onSkipPrevious,
                                                enabled = state.hasPrevious,
                                                modifier = Modifier.size(36.dp),
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Default.SkipPrevious,
                                                    contentDescription = stringResource(R.string.mini_player_prev),
                                                    tint = if (state.hasPrevious) contentColor else subColor.copy(alpha = 0.35f),
                                                    modifier = Modifier.size(22.dp),
                                                )
                                            }
                                            Spacer(modifier = Modifier.width(6.dp))
                                        }

                                        FilledIconButton(
                                            onClick = onTogglePlayPause,
                                            enabled = !state.isResolvingTrack,
                                            colors = IconButtonDefaults.filledIconButtonColors(
                                                containerColor = accentColor,
                                                contentColor = tokens.onAccentColor,
                                            ),
                                            modifier = Modifier.size(40.dp),
                                        ) {
                                            Icon(
                                                imageVector = if (state.isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                                                contentDescription = stringResource(
                                                    if (state.isPlaying) R.string.action_pause else R.string.watch_queue_play
                                                ),
                                            )
                                        }

                                        if (state.isQueueMode) {
                                            Spacer(modifier = Modifier.width(6.dp))
                                            IconButton(
                                                onClick = onSkipNext,
                                                enabled = state.hasNext,
                                                modifier = Modifier.size(36.dp),
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Default.SkipNext,
                                                    contentDescription = stringResource(R.string.mini_player_next),
                                                    tint = if (state.hasNext) contentColor else subColor.copy(alpha = 0.35f),
                                                    modifier = Modifier.size(22.dp),
                                                )
                                            }
                                        }
                                    }

                                    IconButton(
                                        onClick = onStop,
                                        modifier = Modifier.size(32.dp),
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.Close,
                                            contentDescription = stringResource(R.string.mini_player_stop),
                                            tint = subColor,
                                            modifier = Modifier.size(18.dp),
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

private class MiniPlayerProgressHolder {
    var positionMs by mutableLongStateOf(0L)
    var durationMs by mutableLongStateOf(0L)
    var isSeeking by mutableStateOf(false)
    var seekPreviewMs by mutableLongStateOf(0L)
}

@Composable
private fun MiniIslandExpandedSeekSection(
    state: AudioPlaybackState,
    progress: MiniPlayerProgressHolder,
    isDarkStyle: Boolean,
    subColor: Color,
    accentColor: Color,
    contentColor: Color,
) {
    val safeDuration = progress.durationMs.coerceAtLeast(0L)
    val displayPos = if (progress.isSeeking) {
        progress.seekPreviewMs.coerceIn(0L, safeDuration.coerceAtLeast(0L))
    } else if (safeDuration > 0L) {
        progress.positionMs.coerceIn(0L, safeDuration)
    } else {
        0L
    }
    Spacer(modifier = Modifier.height(4.dp))
    SleekMusicSeekBar(
        positionMs = displayPos,
        durationMs = safeDuration,
        isPlaying = state.isPlaying,
        isResolving = state.isResolvingTrack,
        lightOnDark = isDarkStyle,
        touchHeight = 24.dp,
        accentColorOverride = accentColor,
        contentColorOverride = contentColor,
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
            fontSize = 10.sp,
            color = subColor,
        )
        Text(
            text = if (safeDuration > 0L) DownloadFormatUtils.formatDuration(safeDuration) else "--:--",
            style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
            fontSize = 10.sp,
            color = subColor,
        )
    }
}

@Composable
private fun MiniIslandCover(
    state: AudioPlaybackState,
    isDiscStyle: Boolean,
    size: Dp,
    discAngleProvider: () -> Float,
    isDarkStyle: Boolean,
) {
    val context = LocalContext.current
    val density = LocalDensity.current
    val coverPx = with(density) { size.roundToPx() }
    val coverShape = if (isDiscStyle) CircleShape else RoundedCornerShape(10.dp)
    Box(
        modifier = Modifier
            .size(size)
            .aspectRatio(1f)
            .clip(coverShape)
            .background(
                if (isDarkStyle) Color.White.copy(alpha = 0.12f)
                else MaterialTheme.colorScheme.primaryContainer
            ),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    if (isDiscStyle) rotationZ = discAngleProvider()
                },
            contentAlignment = Alignment.Center,
        ) {
            if (!state.thumbnailUrl.isNullOrBlank()) {
                val thumbRequest = remember(state.thumbnailUrl, coverPx) {
                    ImageRequest.Builder(context)
                        .data(state.thumbnailUrl)
                        .size(coverPx)
                        .crossfade(180)
                        .build()
                }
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
                    tint = if (isDarkStyle) Color.White else MaterialTheme.colorScheme.onPrimaryContainer,
                    modifier = Modifier.size(size * 0.48f),
                )
            }
        }

        if (isDiscStyle) {
            val sheenBitmap = rememberCachedDrawableImageBitmap(
                resId = R.drawable.cd_disc_sheen,
                reqWidthPx = coverPx,
                reqHeightPx = coverPx,
            )
            if (sheenBitmap != null) {
                Image(
                    bitmap = sheenBitmap,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.matchParentSize(),
                )
            }
            Box(
                modifier = Modifier
                    .size(size * 0.24f)
                    .clip(CircleShape)
                    .background(Color(0xFF10131C)),
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    modifier = Modifier
                        .size(size * 0.08f)
                        .clip(CircleShape)
                        .background(Color.White.copy(alpha = 0.85f)),
                )
            }
        }

        if (state.isResolvingTrack) {
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .background(Color.Black.copy(alpha = 0.52f)),
                contentAlignment = Alignment.Center,
            ) {
                CircularProgressIndicator(
                    modifier = Modifier.size(size * 0.44f),
                    strokeWidth = 2.dp,
                    color = Color.White,
                )
            }
        }
    }
}

@Composable
private fun StaticMiniPlayerBar(
    state: AudioPlaybackState,
    onTogglePlayPause: () -> Unit,
    onSkipPrevious: () -> Unit,
    onSkipNext: () -> Unit,
    onStop: () -> Unit,
    onOpenPlayer: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(horizontal = 12.dp, vertical = 8.dp)
            .clickable(onClick = onOpenPlayer),
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        tonalElevation = 4.dp,
        shadowElevation = 4.dp,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.25f)),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .aspectRatio(1f)
                    .clip(RoundedCornerShape(10.dp))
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
                        modifier = Modifier.size(20.dp),
                    )
                }
                if (state.isResolvingTrack) {
                    Box(
                        modifier = Modifier
                            .matchParentSize()
                            .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.6f)),
                        contentAlignment = Alignment.Center,
                    ) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.width(10.dp))

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = state.title.ifBlank { "Audio" },
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                val subtitle = when {
                    state.isResolvingTrack -> stringResource(R.string.mini_player_resolving)
                    state.isQueueMode -> {
                        val pos = "${state.currentIndex + 1}/${state.queueSize}"
                        if (state.artist.isNotBlank()) "${state.artist} • $pos" else pos
                    }
                    state.isPlaying -> stringResource(R.string.mini_player_playing)
                    else -> stringResource(R.string.mini_player_paused)
                }
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.labelSmall,
                    color = if (state.isPlaying || state.isResolvingTrack) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            if (state.isQueueMode) {
                IconButton(
                    onClick = onSkipPrevious,
                    enabled = state.hasPrevious,
                    modifier = Modifier.size(34.dp),
                ) {
                    Icon(
                        imageVector = Icons.Default.SkipPrevious,
                        contentDescription = stringResource(R.string.mini_player_prev),
                        modifier = Modifier.size(20.dp),
                    )
                }
            }

            IconButton(
                onClick = onTogglePlayPause,
                enabled = !state.isResolvingTrack,
                modifier = Modifier.size(36.dp),
            ) {
                Icon(
                    imageVector = if (state.isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                    contentDescription = stringResource(
                        if (state.isPlaying) R.string.action_pause else R.string.watch_queue_play
                    ),
                    tint = MaterialTheme.colorScheme.primary,
                )
            }

            if (state.isQueueMode) {
                IconButton(
                    onClick = onSkipNext,
                    enabled = state.hasNext,
                    modifier = Modifier.size(34.dp),
                ) {
                    Icon(
                        imageVector = Icons.Default.SkipNext,
                        contentDescription = stringResource(R.string.mini_player_next),
                        modifier = Modifier.size(20.dp),
                    )
                }
            }

            IconButton(
                onClick = onStop,
                modifier = Modifier.size(34.dp),
            ) {
                Icon(
                    imageVector = Icons.Default.Close,
                    contentDescription = stringResource(R.string.mini_player_stop),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(18.dp),
                )
            }
        }
    }
}
