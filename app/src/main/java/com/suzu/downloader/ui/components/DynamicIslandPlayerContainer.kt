package com.suzu.downloader.ui.components

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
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
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Audiotrack
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.suzu.downloader.R
import com.suzu.downloader.data.model.MusicPlayerVisualConfig
import com.suzu.downloader.data.model.PlayerBackdropModule
import com.suzu.downloader.service.AudioPlaybackState
import com.suzu.downloader.service.PlaybackService
import com.suzu.downloader.util.DevicePerformanceUtils
import com.suzu.downloader.util.MusicVisualPerformanceProfile
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.math.exp

private enum class IslandVisualState {
    IDLE_PILL,
    ACTIVE_PILL,
    EXPANDED,
}

/**
 * Pembungkus animasi bergaya Dynamic Island untuk NowPlayingCard di MusicHubScreen.
 *
 * Selalu hadir dari awal dalam 3 fase:
 * 1. IDLE_PILL: kapsul rounded ringkas ketika belum ada musik yang diputar.
 * 2. ACTIVE_PILL: kapsul aktif/resolving atau mode ciut saat musik berjalan.
 * 3. EXPANDED: kartu pemutar penuh sesuai tema (Spotlight / Disc Case / Compact).
 *
 * Dioptimalkan untuk perangkat entry-level: menggunakan transformasi GPU (`graphicsLayer`)
 * dan durasi `SizeTransform` yang ringan tanpa re-measure lebar per-frame.
 */
@Composable
fun DynamicIslandPlayerContainer(
    state: AudioPlaybackState,
    visualConfig: MusicPlayerVisualConfig,
    showSpectrum: Boolean,
    progressFractionProvider: () -> Float,
    idleQueueCount: Int,
    isCollapsedByUser: Boolean,
    isActiveSurface: Boolean = true,
    performanceProfile: MusicVisualPerformanceProfile? = null,
    onCollapsedChange: (Boolean) -> Unit,
    onIdleClick: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onSkipNext: () -> Unit,
    modifier: Modifier = Modifier,
    expandedContent: @Composable (MusicPlayerVisualConfig) -> Unit,
) {
    val context = LocalContext.current
    val resolvedProfile = performanceProfile ?: remember(context) {
        DevicePerformanceUtils.resolveMusicVisualPerformanceProfile(context)
    }
    val coverPalette = rememberAdaptiveCoverPalette(
        thumbnailUrl = state.thumbnailUrl,
        enabled = visualConfig.needsAdaptiveCoverPalette(resolvedProfile.enableRealtimeBlur),
    )
    val tokens = rememberResolvedPlayerVisualTokens(
        config = visualConfig,
        coverPalette = coverPalette,
    )
    var previousIsActive by remember { mutableStateOf(state.isActive) }
    var autoEntrancePending by remember { mutableStateOf(false) }

    LaunchedEffect(state.isActive, state.isResolvingTrack) {
        if (!state.isActive) {
            previousIsActive = false
            autoEntrancePending = false
        } else {
            if (!previousIsActive) {
                previousIsActive = true
                autoEntrancePending = true
            }
            if (autoEntrancePending && !state.isResolvingTrack) {
                delay(190L)
                autoEntrancePending = false
            }
        }
    }

    val visualState = when {
        !state.isActive -> IslandVisualState.IDLE_PILL
        isCollapsedByUser || autoEntrancePending -> IslandVisualState.ACTIVE_PILL
        else -> IslandVisualState.EXPANDED
    }

    // Micro-pulse halus saat ganti lagu (GPU-only, tanpa mengubah ukuran layout)
    val trackPulseScale = remember { Animatable(1f) }
    var lastObservedTrackKey by remember { mutableStateOf("${state.currentIndex}|${state.mediaUri}") }
    LaunchedEffect(state.currentIndex, state.mediaUri) {
        val currentKey = "${state.currentIndex}|${state.mediaUri}"
        if (currentKey != lastObservedTrackKey) {
            lastObservedTrackKey = currentKey
            if (state.isActive) {
                trackPulseScale.animateTo(0.98f, animationSpec = tween(durationMillis = 75))
                trackPulseScale.animateTo(
                    targetValue = 1f,
                    animationSpec = spring(
                        dampingRatio = 0.75f,
                        stiffness = Spring.StiffnessMedium,
                    ),
                )
            }
        }
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .graphicsLayer {
                scaleX = trackPulseScale.value
                scaleY = trackPulseScale.value
                transformOrigin = TransformOrigin(0.5f, 0f)
            },
        contentAlignment = Alignment.TopCenter,
    ) {
        AnimatedContent(
            targetState = visualState,
            contentAlignment = Alignment.TopCenter,
            transitionSpec = {
                if (resolvedProfile.enableStyleMorphSizeTransform) {
                    val enter = fadeIn(animationSpec = tween(durationMillis = 175, delayMillis = 25)) +
                        scaleIn(
                            initialScale = 0.90f,
                            transformOrigin = TransformOrigin(0.5f, 0f),
                            animationSpec = tween(durationMillis = 210, easing = FastOutSlowInEasing),
                        )
                    val exit = fadeOut(animationSpec = tween(durationMillis = 105)) +
                        scaleOut(
                            targetScale = 0.92f,
                            transformOrigin = TransformOrigin(0.5f, 0f),
                            animationSpec = tween(durationMillis = 120, easing = FastOutSlowInEasing),
                        )
                    (enter togetherWith exit).using(
                        SizeTransform(clip = false) { _, _ ->
                            tween(durationMillis = 220, easing = FastOutSlowInEasing)
                        }
                    )
                } else {
                    fadeIn(animationSpec = tween(durationMillis = 140)) togetherWith
                        fadeOut(animationSpec = tween(durationMillis = 90))
                }
            },
            label = "island_visual_state_transition",
        ) { target ->
            when (target) {
                IslandVisualState.IDLE_PILL -> {
                    Box(
                        modifier = Modifier.fillMaxWidth(),
                        contentAlignment = Alignment.TopCenter,
                    ) {
                        IdleDynamicIslandPill(
                            visualConfig = visualConfig,
                            tokens = tokens,
                            idleQueueCount = idleQueueCount,
                            animate = isActiveSurface,
                            onClick = onIdleClick,
                        )
                    }
                }

                IslandVisualState.ACTIVE_PILL -> {
                    Box(
                        modifier = Modifier.fillMaxWidth(),
                        contentAlignment = Alignment.TopCenter,
                    ) {
                        ActiveDynamicIslandPill(
                            state = state,
                            visualConfig = visualConfig,
                            tokens = tokens,
                            showSpectrum = showSpectrum && isActiveSurface,
                            isActiveSurface = isActiveSurface,
                            performanceProfile = resolvedProfile,
                            progressFractionProvider = progressFractionProvider,
                            onExpand = {
                                autoEntrancePending = false
                                onCollapsedChange(false)
                            },
                            onTogglePlayPause = onTogglePlayPause,
                            onSkipNext = onSkipNext,
                        )
                    }
                }

                IslandVisualState.EXPANDED -> {
                    AnimatedContent(
                        targetState = visualConfig,
                        transitionSpec = {
                            if (resolvedProfile.enableStyleMorphSizeTransform) {
                                val enter = fadeIn(tween(180, delayMillis = 30)) +
                                    scaleIn(
                                        initialScale = 0.96f,
                                        animationSpec = tween(200, easing = FastOutSlowInEasing),
                                    )
                                val exit = fadeOut(tween(110)) + scaleOut(targetScale = 0.97f, animationSpec = tween(110))
                                (enter togetherWith exit).using(
                                    SizeTransform(clip = false) { _, _ ->
                                        tween(durationMillis = 210, easing = FastOutSlowInEasing)
                                    }
                                )
                            } else {
                                fadeIn(tween(130)) togetherWith fadeOut(tween(85))
                            }
                        },
                        label = "island_theme_morph",
                    ) { animatedConfig ->
                        expandedContent(animatedConfig)
                    }
                }
            }
        }
    }
}

@Composable
private fun IdleDynamicIslandPill(
    visualConfig: MusicPlayerVisualConfig,
    tokens: ResolvedPlayerVisualTokens,
    idleQueueCount: Int,
    animate: Boolean,
    onClick: () -> Unit,
) {
    val isDarkStyle = tokens.lightOnDark
    val containerColor = tokens.islandContainerColor
    val contentColor = tokens.titleColor
    val subColor = tokens.subtitleColor
    val accentColor = tokens.accentColor
    val borderColor = tokens.borderColor

    val dotAlphaState = if (animate) {
        val breathingTransition = rememberInfiniteTransition(label = "idle_pill_breath")
        breathingTransition.animateFloat(
            initialValue = 0.45f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 1400, easing = FastOutSlowInEasing),
                repeatMode = RepeatMode.Reverse,
            ),
            label = "idle_dot_alpha",
        )
    } else {
        null
    }

    Surface(
        shape = RoundedCornerShape(26.dp),
        color = containerColor,
        shadowElevation = 3.dp,
        border = BorderStroke(1.dp, borderColor),
        modifier = Modifier
            .widthIn(min = 196.dp, max = 270.dp)
            .clickable(onClick = onClick),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
        ) {
            val isDiscStyle = visualConfig.usesSpinningDisc
            Box(
                modifier = Modifier
                    .size(26.dp)
                    .clip(if (isDiscStyle) CircleShape else RoundedCornerShape(8.dp))
                    .background(
                        if (isDarkStyle) Color.White.copy(alpha = 0.10f)
                        else MaterialTheme.colorScheme.primaryContainer
                    ),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Default.Audiotrack,
                    contentDescription = null,
                    tint = if (isDarkStyle) Color.White.copy(alpha = 0.9f) else MaterialTheme.colorScheme.onPrimaryContainer,
                    modifier = Modifier.size(14.dp),
                )
                if (isDiscStyle) {
                    val sheenPx = with(LocalDensity.current) { 26.dp.roundToPx() }
                    val sheenBitmap = rememberCachedDrawableImageBitmap(
                        resId = R.drawable.cd_disc_sheen,
                        reqWidthPx = sheenPx,
                        reqHeightPx = sheenPx,
                    )
                    if (sheenBitmap != null) {
                        Image(
                            bitmap = sheenBitmap,
                            contentDescription = null,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.matchParentSize(),
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.width(8.dp))

            Box(
                modifier = Modifier
                    .size(6.dp)
                    .graphicsLayer { alpha = dotAlphaState?.value ?: 0.72f }
                    .clip(CircleShape)
                    .background(accentColor),
            )

            Spacer(modifier = Modifier.width(7.dp))

            Text(
                text = if (idleQueueCount > 0) {
                    stringResource(R.string.music_island_queue_ready, idleQueueCount)
                } else {
                    stringResource(R.string.music_island_idle)
                },
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Medium,
                color = contentColor.copy(alpha = 0.92f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false),
            )

            Spacer(modifier = Modifier.width(8.dp))

            Icon(
                imageVector = if (idleQueueCount > 0) Icons.Default.PlayArrow else Icons.Default.Search,
                contentDescription = null,
                tint = subColor,
                modifier = Modifier.size(16.dp),
            )
        }
    }
}

@Composable
private fun ActiveDynamicIslandPill(
    state: AudioPlaybackState,
    visualConfig: MusicPlayerVisualConfig,
    tokens: ResolvedPlayerVisualTokens,
    showSpectrum: Boolean,
    isActiveSurface: Boolean,
    performanceProfile: MusicVisualPerformanceProfile,
    progressFractionProvider: () -> Float,
    onExpand: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onSkipNext: () -> Unit,
) {
    val context = LocalContext.current
    val density = LocalDensity.current
    val isDarkStyle = tokens.lightOnDark
    val containerColor = tokens.islandContainerColor
    val contentColor = tokens.titleColor
    val subColor = tokens.subtitleColor
    val accentColor = tokens.accentColor
    val borderColor = if (state.isResolvingTrack) accentColor.copy(alpha = 0.6f) else tokens.borderColor

    val isDiscStyle = visualConfig.usesSpinningDisc
    val miniDiscAngleState = rememberSynchronizedDiscAngle(
        isActive = state.isActive,
        isPlaying = state.isPlaying,
        animate = isActiveSurface && state.isPlaying && isDiscStyle,
        minFrameIntervalNanos = performanceProfile.discRotationMinFrameIntervalNanos,
    )

    Surface(
        shape = RoundedCornerShape(28.dp),
        color = containerColor,
        shadowElevation = 4.dp,
        border = BorderStroke(1.dp, borderColor),
        modifier = Modifier
            .widthIn(min = 240.dp, max = 324.dp)
            .fillMaxWidth(0.86f)
            .clickable(onClick = onExpand),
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
                        .padding(start = 8.dp, end = 6.dp, top = 7.dp, bottom = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    val coverShape = if (isDiscStyle) CircleShape else RoundedCornerShape(10.dp)
                    Box(
                        modifier = Modifier
                            .size(36.dp)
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
                                    if (isDiscStyle) rotationZ = miniDiscAngleState.floatValue
                                },
                            contentAlignment = Alignment.Center,
                        ) {
                            if (!state.thumbnailUrl.isNullOrBlank()) {
                                val coverPx = with(density) { 36.dp.roundToPx() }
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
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                        }

                        if (isDiscStyle) {
                            val sheenPx = with(density) { 36.dp.roundToPx() }
                            val sheenBitmap = rememberCachedDrawableImageBitmap(
                                resId = R.drawable.cd_disc_sheen,
                                reqWidthPx = sheenPx,
                                reqHeightPx = sheenPx,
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
                                    .size(9.dp)
                                    .clip(CircleShape)
                                    .background(Color(0xFF10131C))
                                    .padding(2.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(3.dp)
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
                                    modifier = Modifier.size(16.dp),
                                    strokeWidth = 2.dp,
                                    color = Color.White,
                                )
                            }
                        }
                    }

                    Spacer(modifier = Modifier.width(10.dp))

                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.Center,
                    ) {
                        Text(
                            text = state.title.ifBlank { "Audio" },
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold,
                            color = contentColor,
                            maxLines = 1,
                            overflow = if (isActiveSurface) TextOverflow.Clip else TextOverflow.Ellipsis,
                            modifier = if (isActiveSurface) {
                                Modifier.basicMarquee(iterations = Int.MAX_VALUE, velocity = 34.dp)
                            } else {
                                Modifier
                            },
                        )
                        val statusText = when {
                            state.isResolvingTrack -> stringResource(R.string.mini_player_resolving)
                            state.artist.isNotBlank() -> state.artist
                            state.isPlaying -> stringResource(R.string.mini_player_playing)
                            else -> stringResource(R.string.mini_player_paused)
                        }
                        Text(
                            text = statusText,
                            style = MaterialTheme.typography.labelSmall,
                            fontSize = 10.sp,
                            color = if (state.isResolvingTrack) accentColor else subColor,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }

                    if (showSpectrum && state.isPlaying && !state.isResolvingTrack) {
                        Spacer(modifier = Modifier.width(6.dp))
                        MiniIslandEqualizer(
                            barColor = accentColor,
                            peakColor = contentColor,
                            isPlaying = state.isPlaying,
                            minFrameIntervalNanos = performanceProfile.spectrumMinFrameIntervalNanos,
                        )
                    }

                    Spacer(modifier = Modifier.width(4.dp))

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
                        onClick = onExpand,
                        modifier = Modifier.size(28.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Default.KeyboardArrowDown,
                            contentDescription = stringResource(R.string.music_island_expand),
                            tint = subColor,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }

                IslandThinProgressBar(
                    progressFractionProvider = progressFractionProvider,
                    trackColor = contentColor.copy(alpha = 0.08f),
                    accentColor = accentColor,
                )
            }
        }
    }
}

@Composable
internal fun IslandThinProgressBar(
    progressFractionProvider: () -> Float,
    trackColor: Color,
    accentColor: Color,
    modifier: Modifier = Modifier,
) {
    val clampedProgress = progressFractionProvider().coerceIn(0f, 1f)
    val animatedProgressState = animateFloatAsState(
        targetValue = clampedProgress,
        animationSpec = tween(durationMillis = 220),
        label = "island_thin_progress",
    )
    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .height(2.dp),
    ) {
        drawRect(color = trackColor)
        val frac = animatedProgressState.value.coerceIn(0f, 1f)
        if (frac > 0f) {
            drawRect(
                color = accentColor,
                size = Size(size.width * frac, size.height),
            )
        }
    }
}

@Composable
fun MiniIslandEqualizer(
    barColor: Color,
    peakColor: Color,
    isPlaying: Boolean = true,
    minFrameIntervalNanos: Long? = null,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val resolvedFrameIntervalNanos = minFrameIntervalNanos ?: remember(context) {
        DevicePerformanceUtils.spectrumMinFrameIntervalNanos(context)
    }
    val barBrush = remember(peakColor, barColor) {
        Brush.verticalGradient(colors = listOf(peakColor.copy(alpha = 0.9f), barColor))
    }
    val sampleIndices = remember { intArrayOf(1, 5, 11, 18) }
    val barCount = sampleIndices.size
    val targetLevels = remember { FloatArray(barCount) }
    val displayLevels = remember { FloatArray(barCount) }
    var drawTick by remember { mutableLongStateOf(0L) }

    LaunchedEffect(isPlaying, resolvedFrameIntervalNanos) {
        if (!isPlaying) {
            targetLevels.fill(0f)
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
                    val decayFactor = 1f - exp(-20f * dt)
                    for (i in 0 until barCount) {
                        val next = displayLevels[i] * (1f - decayFactor)
                        if (next < 0.005f) {
                            displayLevels[i] = 0f
                        } else {
                            displayLevels[i] = next
                            anyActive = true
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
                    targetLevels[i] = latest.getOrElse(sampleIndices[i]) { 0f }.coerceIn(0f, 1f)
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
                    val decayFactor = 1f - exp(-18f * dt)
                    for (i in 0 until barCount) {
                        val target = targetLevels[i]
                        val cur = displayLevels[i]
                        val factor = if (target > cur) attackFactor else decayFactor
                        val next = cur + (target - cur) * factor
                        displayLevels[i] = if (next < 0.004f && target == 0f) 0f else next
                    }
                    drawTick = frameNanos
                }
            }
        } finally {
            collectorJob.cancel()
        }
    }

    Canvas(
        modifier = modifier
            .width(18.dp)
            .height(16.dp),
    ) {
        // Baca drawTick hanya di dalam fase Draw agar perubahan animasi tidak memicu recomposition.
        @Suppress("UNUSED_VARIABLE")
        val tick = drawTick
        val gap = 2.dp.toPx()
        val barWidth = ((size.width - gap * (barCount - 1)) / barCount).coerceAtLeast(2f)
        val minH = 3.dp.toPx()
        val cornerRadius = CornerRadius(barWidth / 2f, barWidth / 2f)

        for (i in 0 until barCount) {
            val raw = displayLevels[i].coerceIn(0f, 1f)
            val h = minH + (size.height - minH) * raw
            val x = i * (barWidth + gap)
            val y = size.height - h
            drawRoundRect(
                brush = barBrush,
                topLeft = Offset(x, y),
                size = Size(barWidth, h),
                cornerRadius = cornerRadius,
            )
        }
    }
}
