package com.suzu.downloader.ui.viewer

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitHorizontalTouchSlopOrCancellation
import androidx.compose.foundation.gestures.horizontalDrag
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsIgnoringVisibility
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.FastForward
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.outlined.Bookmarks
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.suzu.downloader.R
import com.suzu.downloader.data.model.MediaChapter
import com.suzu.downloader.data.model.SponsorSegment
import com.suzu.downloader.downloader.DownloadFormatUtils
import com.suzu.downloader.ui.components.preventSheetBounceOnScroll
import kotlin.math.roundToLong

/**
 * Seekbar video kustom yang menampilkan:
 * 1. Titik & garis pembatas antar-Chapter MKV/MP4 (OP / Episode / ED / Preview).
 * 2. Blok warna segmen SponsorBlock (Sponsor, Intro, Outro, Non-Music, dll.).
 */
@Composable
internal fun ChapterSponsorVideoSeekBar(
    valueMs: Float,
    durationMs: Long,
    chapters: List<MediaChapter>,
    sponsorSegments: List<SponsorSegment>,
    onValueChange: (Float) -> Unit,
    onValueChangeFinished: () -> Unit,
    modifier: Modifier = Modifier,
    bufferedPositionMs: Long = 0L,
    touchHeight: Dp = 32.dp,
) {
    val safeDuration = durationMs.coerceAtLeast(1L)
    val canSeek = durationMs > 0L
    var isDragging by remember { mutableStateOf(false) }
    var dragPreviewMs by remember { mutableLongStateOf(0L) }

    val latestOnValueChange by rememberUpdatedState(onValueChange)
    val latestOnFinished by rememberUpdatedState(onValueChangeFinished)

    val trackHeight by animateDpAsState(
        targetValue = if (isDragging) 6.5.dp else 4.5.dp,
        animationSpec = tween(durationMillis = 120),
        label = "video_seekbar_height",
    )
    val thumbRadius by animateDpAsState(
        targetValue = if (isDragging) 8.5.dp else 6.5.dp,
        animationSpec = tween(durationMillis = 120),
        label = "video_seekbar_thumb",
    )

    val primaryColor = MaterialTheme.colorScheme.primary
    val inactiveColor = Color.White.copy(alpha = 0.22f)
    val bufferedColor = Color.White.copy(alpha = 0.45f)
    val displayMs = if (isDragging) {
        dragPreviewMs.toFloat()
    } else {
        valueMs.coerceIn(0f, safeDuration.toFloat())
    }
    val progressFraction = if (canSeek) {
        (displayMs / safeDuration.toFloat()).coerceIn(0f, 1f)
    } else {
        0f
    }
    val bufferedFraction = if (canSeek && bufferedPositionMs > 0L) {
        (bufferedPositionMs.toFloat() / safeDuration.toFloat()).coerceIn(progressFraction, 1f)
    } else {
        0f
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(touchHeight)
            .pointerInput(canSeek, safeDuration) {
                if (!canSeek) return@pointerInput
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    val widthPx = size.width.toFloat().coerceAtLeast(1f)
                    fun xToMs(x: Float): Long {
                        val frac = (x / widthPx).coerceIn(0f, 1f)
                        return (frac * safeDuration).roundToLong().coerceIn(0L, safeDuration)
                    }

                    var didDrag = false
                    val dragStart = awaitHorizontalTouchSlopOrCancellation(down.id) { change, _ ->
                        change.consume()
                        didDrag = true
                        isDragging = true
                        val ms = xToMs(change.position.x)
                        dragPreviewMs = ms
                        latestOnValueChange(ms.toFloat())
                    }

                    if (dragStart != null && didDrag) {
                        horizontalDrag(dragStart.id) { change ->
                            change.consume()
                            val ms = xToMs(change.position.x)
                            dragPreviewMs = ms
                            latestOnValueChange(ms.toFloat())
                        }
                        isDragging = false
                        latestOnFinished()
                    } else {
                        val up = currentEvent.changes.firstOrNull { it.id == down.id }
                        if (up != null && !up.pressed && !up.isConsumed) {
                            up.consume()
                            val ms = xToMs(up.position.x)
                            latestOnValueChange(ms.toFloat())
                            latestOnFinished()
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
            val inset = thumbR.coerceAtLeast(radius)
            val usableW = (size.width - inset * 2f).coerceAtLeast(1f)
            val centerY = size.height / 2f
            val trackTop = centerY - radius

            // 1. Track dasar
            drawRoundRect(
                color = inactiveColor,
                topLeft = Offset(inset, trackTop),
                size = Size(usableW, hPx),
                cornerRadius = CornerRadius(radius, radius),
            )

            // 1b. Buffer bar (progres jaringan yang sudah ter-buffer oleh ExoPlayer)
            val bufferedW = (usableW * bufferedFraction).coerceIn(0f, usableW)
            if (bufferedW > 0.5f) {
                drawRoundRect(
                    color = bufferedColor,
                    topLeft = Offset(inset, trackTop),
                    size = Size(bufferedW, hPx),
                    cornerRadius = CornerRadius(radius, radius),
                )
            }

            // 2. Track progres aktif
            val activeW = (usableW * progressFraction).coerceIn(0f, usableW)
            if (activeW > 0.5f) {
                drawRoundRect(
                    color = primaryColor,
                    topLeft = Offset(inset, trackTop),
                    size = Size(activeW, hPx),
                    cornerRadius = CornerRadius(radius, radius),
                )
            }

            // 3. Blok segmen SponsorBlock
            if (canSeek && sponsorSegments.isNotEmpty()) {
                for (seg in sponsorSegments) {
                    val startFrac = (seg.startMs.toFloat() / safeDuration.toFloat()).coerceIn(0f, 1f)
                    val endFrac = (seg.endMs.toFloat() / safeDuration.toFloat()).coerceIn(startFrac, 1f)
                    val segX = inset + usableW * startFrac
                    val segW = ((endFrac - startFrac) * usableW).coerceAtLeast(3.dp.toPx())
                    val clampedW = segW.coerceAtMost((inset + usableW) - segX)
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

            // 4. Pembatas Chapter MKV/MP4
            if (canSeek && chapters.size > 1) {
                val notchWidth = 2.2.dp.toPx()
                val notchHeight = hPx + 4.dp.toPx()
                val notchTop = centerY - notchHeight / 2f
                for (ch in chapters) {
                    if (ch.startMs <= 500L || ch.startMs >= safeDuration - 500L) continue
                    val frac = (ch.startMs.toFloat() / safeDuration.toFloat()).coerceIn(0f, 1f)
                    val tickX = inset + usableW * frac
                    // Gap gelap pemisah segmen
                    drawRect(
                        color = Color.Black.copy(alpha = 0.85f),
                        topLeft = Offset(tickX - notchWidth, trackTop - 1.dp.toPx()),
                        size = Size(notchWidth * 2f, hPx + 2.dp.toPx()),
                    )
                    // Penanda titik chapter
                    drawRoundRect(
                        color = Color.White.copy(alpha = 0.92f),
                        topLeft = Offset(tickX - notchWidth / 2f, notchTop),
                        size = Size(notchWidth, notchHeight),
                        cornerRadius = CornerRadius(1.dp.toPx(), 1.dp.toPx()),
                    )
                }
            }

            // 5. Thumb
            val thumbX = inset + activeW
            if (isDragging) {
                drawCircle(
                    color = primaryColor.copy(alpha = 0.30f),
                    radius = thumbR + 4.dp.toPx(),
                    center = Offset(thumbX, centerY),
                )
            }
            drawCircle(
                color = primaryColor,
                radius = thumbR,
                center = Offset(thumbX, centerY),
            )
            drawCircle(
                color = Color.White,
                radius = (thumbR * 0.36f).coerceAtLeast(1.5f),
                center = Offset(thumbX, centerY),
            )
        }
    }
}

/**
 * Bar navigasi chapter di area kontrol bawah pemutar video (Prev/Next Chapter + Pill Judul).
 */
@Composable
internal fun VideoChapterNavigationBar(
    chapters: List<MediaChapter>,
    activeChapter: MediaChapter?,
    onPreviousChapter: () -> Unit,
    onNextChapter: () -> Unit,
    onOpenChaptersSheet: () -> Unit,
    modifier: Modifier = Modifier,
) {
    if (chapters.isEmpty()) return
    val current = activeChapter ?: chapters.first()

    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Surface(
            onClick = onPreviousChapter,
            shape = RoundedCornerShape(50),
            color = Color.White.copy(alpha = 0.14f),
            border = BorderStroke(1.dp, Color.White.copy(alpha = 0.22f)),
            modifier = Modifier.size(30.dp),
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = Icons.Default.SkipPrevious,
                    contentDescription = stringResource(R.string.chapter_prev),
                    tint = Color.White,
                    modifier = Modifier.size(18.dp),
                )
            }
        }

        Surface(
            onClick = onOpenChaptersSheet,
            shape = RoundedCornerShape(50),
            color = Color.Black.copy(alpha = 0.52f),
            border = BorderStroke(1.dp, Color.White.copy(alpha = 0.22f)),
            modifier = Modifier.weight(1f),
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Icon(
                    imageVector = Icons.Outlined.Bookmarks,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(14.dp),
                )
                Text(
                    text = "${current.index + 1}/${chapters.size} · ${current.title}",
                    color = Color.White,
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.List,
                    contentDescription = null,
                    tint = Color.White.copy(alpha = 0.72f),
                    modifier = Modifier.size(14.dp),
                )
            }
        }

        Surface(
            onClick = onNextChapter,
            shape = RoundedCornerShape(50),
            color = Color.White.copy(alpha = 0.14f),
            border = BorderStroke(1.dp, Color.White.copy(alpha = 0.22f)),
            modifier = Modifier.size(30.dp),
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = Icons.Default.SkipNext,
                    contentDescription = stringResource(R.string.chapter_next),
                    tint = Color.White,
                    modifier = Modifier.size(18.dp),
                )
            }
        }
    }
}

/**
 * Pill mengambang SponsorBlock pada pemutar video:
 * - Tombol "Skip [Kategori]" saat berada di dalam segmen (mode manual atau setelah Undo).
 * - Notifikasi "Melewati [Kategori] • Urungkan" setelah Auto-Skip dijalankan.
 */
@Composable
internal fun BoxScope.VideoSponsorBlockOverlay(
    isInPiP: Boolean,
    playbackErrorMessage: String?,
    controlsVisibleState: MutableTransitionState<Boolean>,
    activeManualSkipSegment: SponsorSegment?,
    autoSkippedBannerSegment: SponsorSegment?,
    onSkipSegmentNow: (SponsorSegment) -> Unit,
    onUndoAutoSkip: (SponsorSegment) -> Unit,
) {
    if (isInPiP || playbackErrorMessage != null) return

    val pillBottomOffset by animateDpAsState(
        targetValue = if (controlsVisibleState.targetState) 144.dp else 28.dp,
        animationSpec = tween(durationMillis = 200),
        label = "sponsorblock_pill_bottom_offset",
    )

    val showManual = activeManualSkipSegment != null
    val showUndo = !showManual && autoSkippedBannerSegment != null

    AnimatedVisibility(
        visible = showManual || showUndo,
        enter = slideInVertically(initialOffsetY = { it / 2 }) + fadeIn(tween(180)),
        exit = slideOutVertically(targetOffsetY = { it / 2 }) + fadeOut(tween(150)),
        modifier = Modifier
            .align(Alignment.BottomEnd)
            .padding(bottom = pillBottomOffset, start = 16.dp, end = 16.dp),
    ) {
        val targetSeg = activeManualSkipSegment ?: autoSkippedBannerSegment
        if (targetSeg != null) {
            val catColor = Color(targetSeg.category.colorArgb)
            val catLabel = stringResource(targetSeg.category.labelRes)
            Surface(
                shape = RoundedCornerShape(50),
                color = Color(0xE60E1018),
                shadowElevation = 6.dp,
                border = BorderStroke(1.dp, catColor.copy(alpha = 0.72f)),
            ) {
                Row(
                    modifier = Modifier.padding(start = 12.dp, end = 8.dp, top = 7.dp, bottom = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(9.dp)
                            .clip(RoundedCornerShape(50))
                            .background(catColor),
                    )
                    if (showManual) {
                        Text(
                            text = stringResource(R.string.sponsorblock_skip_btn, catLabel),
                            color = Color.White,
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.widthIn(max = 180.dp),
                        )
                        Surface(
                            onClick = { onSkipSegmentNow(targetSeg) },
                            shape = RoundedCornerShape(50),
                            color = catColor,
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(3.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Default.FastForward,
                                    contentDescription = null,
                                    tint = Color.Black,
                                    modifier = Modifier.size(14.dp),
                                )
                                Text(
                                    text = "Skip",
                                    color = Color.Black,
                                    fontSize = 11.5.sp,
                                    fontWeight = FontWeight.ExtraBold,
                                )
                            }
                        }
                    } else {
                        Text(
                            text = stringResource(R.string.sponsorblock_autoskipped_msg, catLabel),
                            color = Color.White,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.widthIn(max = 185.dp),
                        )
                        Surface(
                            onClick = { onUndoAutoSkip(targetSeg) },
                            shape = RoundedCornerShape(50),
                            color = Color.White.copy(alpha = 0.16f),
                        ) {
                            Text(
                                text = stringResource(R.string.undo),
                                color = catColor,
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * BottomSheet daftar lengkap Chapter MKV/MP4 untuk lompat cepat ke bagian tertentu.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
internal fun VideoChaptersBottomSheet(
    chapters: List<MediaChapter>,
    activeChapterIndex: Int,
    onChapterSelected: (MediaChapter) -> Unit,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val listState = rememberLazyListState(initialFirstVisibleItemIndex = activeChapterIndex.coerceAtLeast(0))
    val screenHeightDp = LocalConfiguration.current.screenHeightDp
    val maxSheetHeight = (screenHeightDp * 0.80f).dp
    val maxListHeight = minOf(400.dp, (screenHeightDp * 0.58f).dp)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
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
                    imageVector = Icons.Outlined.Bookmarks,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(24.dp),
                )
                Spacer(modifier = Modifier.width(10.dp))
                Text(
                    text = stringResource(R.string.chapter_list_title, chapters.size),
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                    color = MaterialTheme.colorScheme.onSurface,
                )
            }

            LazyColumn(
                state = listState,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = maxListHeight)
                    .preventSheetBounceOnScroll { listState.canScrollBackward },
                verticalArrangement = Arrangement.spacedBy(8.dp),
                contentPadding = PaddingValues(bottom = 8.dp),
            ) {
                itemsIndexed(chapters) { idx, chapter ->
                    val isCurrent = idx == activeChapterIndex
                    Card(
                        onClick = { onChapterSelected(chapter) },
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
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = if (isCurrent) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.secondaryContainer,
                            ) {
                                Text(
                                    text = DownloadFormatUtils.formatDuration(chapter.startMs),
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        fontWeight = FontWeight.Bold,
                                        fontFeatureSettings = "tnum",
                                    ),
                                    color = if (isCurrent) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSecondaryContainer,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                )
                            }
                            Spacer(modifier = Modifier.width(12.dp))
                            Text(
                                text = chapter.title,
                                style = MaterialTheme.typography.bodyMedium.copy(
                                    fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.Medium,
                                ),
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                            if (isCurrent) {
                                Spacer(modifier = Modifier.width(8.dp))
                                Icon(
                                    imageVector = Icons.Default.PlayArrow,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(20.dp),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}