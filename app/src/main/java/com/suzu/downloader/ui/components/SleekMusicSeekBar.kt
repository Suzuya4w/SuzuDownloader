package com.suzu.downloader.ui.components

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitHorizontalTouchSlopOrCancellation
import androidx.compose.foundation.gestures.horizontalDrag
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.suzu.downloader.data.model.SponsorSegment
import kotlin.math.roundToLong

/**
 * Seekbar musik bergaya modern & tipis (capsule track + glowing gradient + tactile thumb)
 * yang tetap stabil di layar meskipun lagu berikutnya sedang resolving/buffering.
 */
@Composable
fun SleekMusicSeekBar(
    positionMs: Long,
    durationMs: Long,
    isPlaying: Boolean,
    isResolving: Boolean,
    lightOnDark: Boolean,
    onSeekPreview: (Long) -> Unit,
    onSeekCommit: (Long) -> Unit,
    onSeekCancel: () -> Unit = {},
    modifier: Modifier = Modifier,
    touchHeight: Dp = 28.dp,
    sponsorSegments: List<SponsorSegment> = emptyList(),
    accentColorOverride: Color? = null,
    contentColorOverride: Color? = null,
) {
    val canSeek = durationMs > 0L && !isResolving
    var isDragging by remember { mutableStateOf(false) }
    var dragPreviewMs by remember { mutableLongStateOf(0L) }

    val latestOnSeekPreview by rememberUpdatedState(onSeekPreview)
    val latestOnSeekCommit by rememberUpdatedState(onSeekCommit)
    val latestOnSeekCancel by rememberUpdatedState(onSeekCancel)

    val trackHeight by animateDpAsState(
        targetValue = if (isDragging) 6.5.dp else 4.dp,
        animationSpec = tween(durationMillis = 140),
        label = "seekbar_track_height",
    )
    val thumbRadius by animateDpAsState(
        targetValue = when {
            !canSeek -> 0.dp
            isDragging -> 7.dp
            else -> 4.5.dp
        },
        animationSpec = tween(durationMillis = 140),
        label = "seekbar_thumb_radius",
    )

    val displayMs = if (isDragging) dragPreviewMs else positionMs
    val progressFraction = if (durationMs > 0L) {
        (displayMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
    } else {
        0f
    }

    val primaryColor = accentColorOverride ?: MaterialTheme.colorScheme.primary
    val accentTipColor = if (lightOnDark) Color(0xFFFFE0B5) else MaterialTheme.colorScheme.tertiary
    val inactiveTrackColor = when {
        contentColorOverride != null -> contentColorOverride.copy(alpha = 0.18f)
        lightOnDark -> Color.White.copy(alpha = 0.20f)
        else -> MaterialTheme.colorScheme.onSurface.copy(alpha = 0.14f)
    }
    val thumbColor = if (lightOnDark) Color.White else primaryColor

    // Shimmer ringan saat resolving / menunggu durasi stream.
    // Simpan State<Float> tanpa membaca .value di fase komposisi agar tidak recompose 60 FPS.
    val shimmerProgressState = if (isResolving || durationMs <= 0L) {
        val transition = rememberInfiniteTransition(label = "seekbar_resolving_shimmer")
        transition.animateFloat(
            initialValue = -0.35f,
            targetValue = 1.35f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 1150, easing = LinearEasing),
                repeatMode = RepeatMode.Restart,
            ),
            label = "seekbar_shimmer_x",
        )
    } else {
        null
    }
    val shimmerColors = remember(primaryColor, accentTipColor) {
        listOf(
            primaryColor.copy(alpha = 0f),
            primaryColor.copy(alpha = 0.72f),
            accentTipColor.copy(alpha = 0.85f),
            primaryColor.copy(alpha = 0f),
        )
    }
    val activeTrackColors = remember(primaryColor, accentTipColor) {
        listOf(primaryColor, accentTipColor)
    }
    val activeTrackBrush = remember(activeTrackColors) {
        Brush.horizontalGradient(colors = activeTrackColors)
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(touchHeight)
            .pointerInput(canSeek, durationMs) {
                if (!canSeek) return@pointerInput
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    val widthPx = size.width.toFloat().coerceAtLeast(1f)
                    fun xToMs(x: Float): Long {
                        val fraction = (x / widthPx).coerceIn(0f, 1f)
                        return (fraction * durationMs).roundToLong().coerceIn(0L, durationMs)
                    }

                    var didDrag = false
                    val dragStart = awaitHorizontalTouchSlopOrCancellation(down.id) { change, _ ->
                        change.consume()
                        didDrag = true
                        isDragging = true
                        val ms = xToMs(change.position.x)
                        dragPreviewMs = ms
                        latestOnSeekPreview(ms)
                    }

                    if (dragStart != null && didDrag) {
                        val completed = horizontalDrag(dragStart.id) { change ->
                            change.consume()
                            val ms = xToMs(change.position.x)
                            dragPreviewMs = ms
                            latestOnSeekPreview(ms)
                        }
                        isDragging = false
                        if (completed) {
                            latestOnSeekCommit(dragPreviewMs)
                        } else {
                            latestOnSeekCancel()
                        }
                    } else {
                        val up = currentEvent.changes.firstOrNull { it.id == down.id }
                        if (up != null && !up.pressed && !up.isConsumed) {
                            up.consume()
                            val ms = xToMs(up.position.x)
                            latestOnSeekCommit(ms)
                        }
                    }
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(touchHeight),
        ) {
            val hPx = trackHeight.toPx()
            val radius = hPx / 2f
            val thumbR = thumbRadius.toPx()
            val horizontalInset = thumbR.coerceAtLeast(radius)
            val usableWidth = (size.width - horizontalInset * 2f).coerceAtLeast(1f)
            val centerY = size.height / 2f
            val trackTop = centerY - radius

            // Track dasar (inactive)
            drawRoundRect(
                color = inactiveTrackColor,
                topLeft = Offset(horizontalInset, trackTop),
                size = Size(usableWidth, hPx),
                cornerRadius = CornerRadius(radius, radius),
            )

            if (isResolving || durationMs <= 0L) {
                val shimmerProgress = shimmerProgressState?.value ?: 0f
                val bandWidth = usableWidth * 0.34f
                val bandStart = (horizontalInset + usableWidth * shimmerProgress - bandWidth / 2f)
                    .coerceIn(horizontalInset, horizontalInset + usableWidth)
                val bandEnd = (bandStart + bandWidth)
                    .coerceIn(horizontalInset, horizontalInset + usableWidth)
                val visibleBandW = (bandEnd - bandStart).coerceAtLeast(0f)
                if (visibleBandW > 1f) {
                    drawRoundRect(
                        brush = Brush.horizontalGradient(
                            colors = shimmerColors,
                            startX = bandStart,
                            endX = bandEnd,
                        ),
                        topLeft = Offset(bandStart, trackTop),
                        size = Size(visibleBandW, hPx),
                        cornerRadius = CornerRadius(radius, radius),
                    )
                }
                return@Canvas
            }

            val activeWidth = (usableWidth * progressFraction).coerceIn(0f, usableWidth)
            val thumbX = horizontalInset + activeWidth

            // Glow halus di belakang track aktif saat memutar atau scrubbing
            if (activeWidth > 1f && (isPlaying || isDragging)) {
                val glowPad = 2.dp.toPx()
                drawRoundRect(
                    color = primaryColor.copy(alpha = if (isDragging) 0.30f else 0.18f),
                    topLeft = Offset(horizontalInset, trackTop - glowPad),
                    size = Size(activeWidth, hPx + glowPad * 2f),
                    cornerRadius = CornerRadius(radius + glowPad, radius + glowPad),
                )
            }

            // Track aktif bergradien (gunakan Brush pre-alokasi + clipRect agar bebas alokasi tiap draw)
            if (activeWidth > 0.5f) {
                clipRect(
                    left = horizontalInset,
                    top = trackTop,
                    right = horizontalInset + activeWidth,
                    bottom = trackTop + hPx,
                ) {
                    drawRoundRect(
                        brush = activeTrackBrush,
                        topLeft = Offset(horizontalInset, trackTop),
                        size = Size(usableWidth, hPx),
                        cornerRadius = CornerRadius(radius, radius),
                    )
                }
            }

            // Blok segmen SponsorBlock (Non-Music Section, Sponsor, Intro, Outro, dll.)
            if (durationMs > 0L && sponsorSegments.isNotEmpty()) {
                val safeDur = durationMs.toFloat()
                for (seg in sponsorSegments) {
                    val startFrac = (seg.startMs.toFloat() / safeDur).coerceIn(0f, 1f)
                    val endFrac = (seg.endMs.toFloat() / safeDur).coerceIn(startFrac, 1f)
                    val segX = horizontalInset + usableWidth * startFrac
                    val segW = ((endFrac - startFrac) * usableWidth).coerceAtLeast(3.dp.toPx())
                    val clampedW = segW.coerceAtMost((horizontalInset + usableWidth) - segX)
                    if (clampedW > 0.5f) {
                        drawRoundRect(
                            color = Color(seg.category.colorArgb).copy(alpha = 0.88f),
                            topLeft = Offset(segX, trackTop),
                            size = Size(clampedW, hPx),
                            cornerRadius = CornerRadius(radius * 0.6f, radius * 0.6f),
                        )
                    }
                }
            }

            // Thumb tactile + halo halus
            if (thumbR > 0.5f) {
                if (isDragging) {
                    drawCircle(
                        color = primaryColor.copy(alpha = 0.28f),
                        radius = thumbR + 4.dp.toPx(),
                        center = Offset(thumbX, centerY),
                    )
                }
                drawCircle(
                    color = thumbColor,
                    radius = thumbR,
                    center = Offset(thumbX, centerY),
                )
                if (lightOnDark) {
                    drawCircle(
                        color = primaryColor,
                        radius = (thumbR * 0.42f).coerceAtLeast(1.5f),
                        center = Offset(thumbX, centerY),
                    )
                }
            }
        }
    }
}
