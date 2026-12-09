package com.suzu.downloader.ui.components

import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Lyrics
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.suzu.downloader.R
import com.suzu.downloader.music.LrcParser
import com.suzu.downloader.music.LyricsClient
import com.suzu.downloader.music.LyricsLookupResult
import com.suzu.downloader.music.LyricsSyncWarning
import com.suzu.downloader.music.TrackLyrics
import com.suzu.downloader.service.PlaybackService
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToLong

private sealed interface LyricsUiState {
    data object Loading : LyricsUiState
    data class Loaded(val lyrics: TrackLyrics) : LyricsUiState
    data object NotFound : LyricsUiState
    data class Error(val message: String) : LyricsUiState
}

/**
 * Panel lirik lagu sinkron (LRC) & teks biasa dari LRCLIB dengan tampilan center-focused:
 * baris aktif terkunci di tengah viewport dengan kontras tinggi, efek fade atas/bawah,
 * tap baris untuk seek, penyesuaian offset (-0.5s / +0.5s), serta deteksi otomatis versi remix.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun TrackLyricsPanel(
    trackTitle: String,
    trackArtist: String,
    durationSec: Int?,
    isPlaying: Boolean,
    modifier: Modifier = Modifier,
    lightOnDark: Boolean = true,
    viewportMinHeight: Dp = 240.dp,
    viewportMaxHeight: Dp = 360.dp,
) {
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val coroutineScope = rememberCoroutineScope()
    val initialCleaned = remember(trackTitle, trackArtist) {
        LrcParser.cleanTrackQuery(rawTitle = trackTitle, rawArtist = trackArtist)
    }

    var activeQueryTitle by remember(trackTitle, trackArtist) { mutableStateOf(initialCleaned.title) }
    var activeQueryArtist by remember(trackTitle, trackArtist) { mutableStateOf(initialCleaned.artist) }
    var draftTitle by remember(trackTitle, trackArtist) { mutableStateOf(initialCleaned.title) }
    var draftArtist by remember(trackTitle, trackArtist) { mutableStateOf(initialCleaned.artist) }
    var showQueryEditor by remember(trackTitle, trackArtist) { mutableStateOf(false) }
    var showVersionPicker by remember(trackTitle, trackArtist) { mutableStateOf(false) }
    var versionCandidates by remember(trackTitle, trackArtist) { mutableStateOf<List<TrackLyrics>>(emptyList()) }
    var isLoadingVersions by remember(trackTitle, trackArtist) { mutableStateOf(false) }
    var reloadNonce by remember(trackTitle, trackArtist) { mutableIntStateOf(0) }
    var forceRefreshNext by remember { mutableStateOf(false) }
    var lyricsState by remember(trackTitle, trackArtist) { mutableStateOf<LyricsUiState>(LyricsUiState.Loading) }
    var offsetMs by remember(trackTitle, trackArtist) {
        mutableLongStateOf(
            LyricsClient.getSavedOffsetMs(context, trackTitle, trackArtist, durationSec)
        )
    }
    var forceSyncOverride by remember(trackTitle, trackArtist) { mutableStateOf<Boolean?>(null) }
    var positionMs by remember {
        val rawPos = PlaybackService.activePlayer?.currentPosition?.coerceAtLeast(0L) ?: 0L
        val latency = PlaybackService.getCurrentOutputLatencyMs()
        mutableLongStateOf((rawPos - latency).coerceAtLeast(0L))
    }

    LaunchedEffect(trackTitle, trackArtist, durationSec) {
        offsetMs = LyricsClient.getSavedOffsetMs(context, trackTitle, trackArtist, durationSec)
    }

    fun updateAndPersistOffset(nextMs: Long) {
        val clamped = nextMs.coerceIn(LyricsClient.MIN_OFFSET_MS, LyricsClient.MAX_OFFSET_MS)
        offsetMs = clamped
        LyricsClient.saveOffsetMs(context, trackTitle, trackArtist, durationSec, clamped)
    }

    // Kompensasi otomatis latensi output audio (Bluetooth/TWS/Speaker) + polling halus 60ms saat diputar
    LaunchedEffect(isPlaying, trackTitle, trackArtist) {
        while (true) {
            PlaybackService.activePlayer?.let { player ->
                val rawPos = player.currentPosition.coerceAtLeast(0L)
                val latency = if (isPlaying) PlaybackService.getCurrentOutputLatencyMs() else 0L
                positionMs = (rawPos - latency).coerceAtLeast(0L)
            }
            delay(if (isPlaying) 60L else 250L)
        }
    }

    LaunchedEffect(showVersionPicker, activeQueryTitle, activeQueryArtist, durationSec) {
        if (showVersionPicker) {
            isLoadingVersions = true
            versionCandidates = LyricsClient.fetchAlternativeCandidates(
                rawTitle = activeQueryTitle,
                rawArtist = activeQueryArtist,
                durationSec = durationSec,
            )
            isLoadingVersions = false
        }
    }

    LaunchedEffect(activeQueryTitle, activeQueryArtist, durationSec, reloadNonce) {
        lyricsState = LyricsUiState.Loading
        val doRefresh = forceRefreshNext
        forceRefreshNext = false
        val result = LyricsClient.fetchLyrics(
            context = context,
            rawTitle = activeQueryTitle,
            rawArtist = activeQueryArtist,
            durationSec = durationSec,
            forceRefresh = doRefresh,
        )
        lyricsState = when (result) {
            is LyricsLookupResult.Found -> LyricsUiState.Loaded(result.lyrics)
            LyricsLookupResult.NotFound -> LyricsUiState.NotFound
            is LyricsLookupResult.Error -> LyricsUiState.Error(result.message)
        }
    }

    val textColor = if (lightOnDark) Color.White else MaterialTheme.colorScheme.onSurface
    val subColor = if (lightOnDark) Color.White.copy(alpha = 0.68f) else MaterialTheme.colorScheme.onSurfaceVariant
    val accentColor = MaterialTheme.colorScheme.primary

    if (showVersionPicker) {
        val currentLoaded = (lyricsState as? LyricsUiState.Loaded)?.lyrics
        LyricsVersionPickerDialog(
            isLoading = isLoadingVersions,
            candidates = versionCandidates,
            currentLyrics = currentLoaded,
            trackDurationSec = durationSec,
            onSelectCandidate = { picked ->
                showVersionPicker = false
                coroutineScope.launch {
                    val saved = LyricsClient.savePreferredLyrics(
                        context = context,
                        rawTitle = activeQueryTitle,
                        rawArtist = activeQueryArtist,
                        durationSec = durationSec,
                        selectedLyrics = picked,
                    )
                    forceSyncOverride = null
                    lyricsState = LyricsUiState.Loaded(saved)
                    Toast.makeText(
                        context,
                        context.getString(R.string.lyrics_versions_selected_toast),
                        Toast.LENGTH_SHORT,
                    ).show()
                }
            },
            onDismiss = { showVersionPicker = false },
        )
    }

    Column(modifier = modifier.fillMaxWidth()) {
        // Header info + switch version + edit query + refresh
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = Icons.Default.Lyrics,
                contentDescription = null,
                tint = accentColor,
                modifier = Modifier.size(18.dp),
            )
            Spacer(modifier = Modifier.width(8.dp))
            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(end = 6.dp),
            ) {
                val loaded = (lyricsState as? LyricsUiState.Loaded)?.lyrics
                val syncWarning = loaded?.let {
                    it.syncWarning ?: LrcParser.evaluateSyncWarning(
                        rawTrackTitle = trackTitle,
                        rawTrackArtist = trackArtist,
                        trackDurationSec = durationSec,
                        lyrics = it,
                    )
                }
                val effectiveSynced = loaded?.isSynced == true &&
                    (forceSyncOverride ?: (syncWarning == null))

                Text(
                    text = loaded?.matchedTitle?.takeIf { it.isNotBlank() } ?: activeQueryTitle.ifBlank { trackTitle },
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = textColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                val metaLine = buildString {
                    val artistPart = loaded?.matchedArtist?.takeIf { it.isNotBlank() } ?: activeQueryArtist
                    if (artistPart.isNotBlank()) append(artistPart)
                    if (loaded != null) {
                        if (isNotEmpty()) append(" • ")
                        append(
                            stringResource(
                                if (effectiveSynced) R.string.lyrics_badge_synced else R.string.lyrics_badge_plain
                            )
                        )
                    }
                }
                if (metaLine.isNotBlank()) {
                    Text(
                        text = metaLine,
                        style = MaterialTheme.typography.labelSmall,
                        color = if (effectiveSynced) accentColor else subColor,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            IconButton(
                onClick = { showVersionPicker = true },
                modifier = Modifier.size(32.dp),
            ) {
                Icon(
                    imageVector = Icons.Default.SwapHoriz,
                    contentDescription = stringResource(R.string.lyrics_versions_action),
                    tint = if (showVersionPicker) accentColor else subColor,
                    modifier = Modifier.size(18.dp),
                )
            }
            IconButton(
                onClick = { showQueryEditor = !showQueryEditor },
                modifier = Modifier.size(32.dp),
            ) {
                Icon(
                    imageVector = Icons.Default.Edit,
                    contentDescription = stringResource(R.string.lyrics_edit_query),
                    tint = if (showQueryEditor) accentColor else subColor,
                    modifier = Modifier.size(17.dp),
                )
            }
            IconButton(
                onClick = {
                    forceRefreshNext = true
                    reloadNonce++
                },
                modifier = Modifier.size(32.dp),
            ) {
                Icon(
                    imageVector = Icons.Default.Refresh,
                    contentDescription = stringResource(R.string.lyrics_retry),
                    tint = subColor,
                    modifier = Modifier.size(18.dp),
                )
            }
        }

        AnimatedVisibility(visible = showQueryEditor) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 8.dp, bottom = 6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                val fieldColors = if (lightOnDark) {
                    OutlinedTextFieldDefaults.colors(
                        focusedTextColor = Color.White,
                        unfocusedTextColor = Color.White,
                        focusedBorderColor = accentColor,
                        unfocusedBorderColor = Color.White.copy(alpha = 0.25f),
                        focusedLabelColor = accentColor,
                        unfocusedLabelColor = Color.White.copy(alpha = 0.65f),
                    )
                } else {
                    OutlinedTextFieldDefaults.colors()
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    OutlinedTextField(
                        value = draftTitle,
                        onValueChange = { draftTitle = it },
                        label = { Text(stringResource(R.string.lyrics_query_title_hint), fontSize = 11.sp) },
                        singleLine = true,
                        colors = fieldColors,
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                        modifier = Modifier.weight(1.2f),
                    )
                    OutlinedTextField(
                        value = draftArtist,
                        onValueChange = { draftArtist = it },
                        label = { Text(stringResource(R.string.lyrics_query_artist_hint), fontSize = 11.sp) },
                        singleLine = true,
                        colors = fieldColors,
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        keyboardActions = KeyboardActions(
                            onSearch = {
                                activeQueryTitle = draftTitle.trim()
                                activeQueryArtist = draftArtist.trim()
                                forceSyncOverride = null
                                showQueryEditor = false
                                reloadNonce++
                            }
                        ),
                        modifier = Modifier.weight(1f),
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                ) {
                    FilledTonalButton(
                        onClick = {
                            activeQueryTitle = draftTitle.trim()
                            activeQueryArtist = draftArtist.trim()
                            forceSyncOverride = null
                            showQueryEditor = false
                            reloadNonce++
                        },
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                    ) {
                        Icon(Icons.Default.Search, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(stringResource(R.string.lyrics_search_action))
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(6.dp))

        when (val current = lyricsState) {
            LyricsUiState.Loading -> {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(viewportMinHeight),
                    contentAlignment = Alignment.Center,
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(28.dp),
                            strokeWidth = 2.5.dp,
                            color = accentColor,
                        )
                        Spacer(modifier = Modifier.height(10.dp))
                        Text(
                            text = stringResource(R.string.lyrics_loading),
                            style = MaterialTheme.typography.bodySmall,
                            color = subColor,
                        )
                    }
                }
            }

            LyricsUiState.NotFound -> {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(viewportMinHeight),
                    contentAlignment = Alignment.Center,
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier.padding(horizontal = 16.dp),
                    ) {
                        Text(
                            text = stringResource(R.string.lyrics_not_found),
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Medium,
                            color = textColor,
                            textAlign = TextAlign.Center,
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = stringResource(R.string.lyrics_not_found_hint),
                            style = MaterialTheme.typography.bodySmall,
                            color = subColor,
                            textAlign = TextAlign.Center,
                        )
                        Spacer(modifier = Modifier.height(10.dp))
                        OutlinedButton(onClick = { showQueryEditor = true }) {
                            Icon(Icons.Default.Search, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(stringResource(R.string.lyrics_edit_query))
                        }
                    }
                }
            }

            is LyricsUiState.Error -> {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(viewportMinHeight),
                    contentAlignment = Alignment.Center,
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            text = current.message,
                            style = MaterialTheme.typography.bodySmall,
                            color = subColor,
                            textAlign = TextAlign.Center,
                        )
                        Spacer(modifier = Modifier.height(10.dp))
                        OutlinedButton(
                            onClick = {
                                forceRefreshNext = true
                                reloadNonce++
                            },
                        ) {
                            Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(stringResource(R.string.action_retry))
                        }
                    }
                }
            }

            is LyricsUiState.Loaded -> {
                val lyrics = current.lyrics
                val syncWarning = remember(lyrics, trackTitle, trackArtist, durationSec) {
                    lyrics.syncWarning ?: LrcParser.evaluateSyncWarning(
                        rawTrackTitle = trackTitle,
                        rawTrackArtist = trackArtist,
                        trackDurationSec = durationSec,
                        lyrics = lyrics,
                    )
                }
                val effectiveSynced = lyrics.isSynced && (forceSyncOverride ?: (syncWarning == null))

                if (lyrics.isSynced && syncWarning != null) {
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = if (lightOnDark) Color.White.copy(alpha = 0.08f) else MaterialTheme.colorScheme.surfaceContainerHigh,
                        border = BorderStroke(1.dp, accentColor.copy(alpha = 0.35f)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 6.dp),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(
                                imageVector = Icons.Default.Info,
                                contentDescription = null,
                                tint = accentColor,
                                modifier = Modifier.size(15.dp),
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = stringResource(
                                    if (syncWarning == LyricsSyncWarning.REMIX_OR_ALTERNATE_VERSION) {
                                        R.string.lyrics_warning_remix
                                    } else {
                                        R.string.lyrics_warning_duration
                                    }
                                ),
                                style = MaterialTheme.typography.labelSmall,
                                color = subColor,
                                modifier = Modifier.weight(1f),
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = stringResource(
                                    if (effectiveSynced) R.string.lyrics_use_plain else R.string.lyrics_force_sync
                                ),
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = accentColor,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(6.dp))
                                    .clickable { forceSyncOverride = !effectiveSynced }
                                    .padding(horizontal = 6.dp, vertical = 3.dp),
                            )
                        }
                    }
                }

                val listState = rememberLazyListState()
                val density = LocalDensity.current
                val activeIndex = if (effectiveSynced) {
                    LrcParser.findActiveLineIndex(
                        lines = lyrics.lines,
                        positionMs = positionMs,
                        offsetMs = offsetMs,
                    )
                } else {
                    -1
                }

                var autoScrollPaused by remember(lyrics, effectiveSynced) { mutableStateOf(false) }
                var userScrollSeq by remember(lyrics, effectiveSynced) { mutableIntStateOf(0) }
                // Deteksi HANYA gestur sentuhan pengguna agar animateScrollToItem() programatik
                // tidak membatalkan dirinya sendiri lewat listState.isScrollInProgress.
                val userScrollDetector = remember(lyrics, effectiveSynced) {
                    object : NestedScrollConnection {
                        override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                            if (source == NestedScrollSource.UserInput && kotlin.math.abs(available.y) > 0.5f) {
                                autoScrollPaused = true
                                userScrollSeq++
                            }
                            return Offset.Zero
                        }
                    }
                }

                LaunchedEffect(autoScrollPaused, userScrollSeq) {
                    if (autoScrollPaused) {
                        delay(3500L)
                        while (listState.isScrollInProgress) {
                            delay(250L)
                        }
                        autoScrollPaused = false
                    }
                }

                BoxWithConstraints(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = viewportMinHeight, max = viewportMaxHeight),
                ) {
                    val halfViewport = (maxHeight / 2).coerceAtLeast(24.dp)
                    val centerPad = if (effectiveSynced) halfViewport else 12.dp
                    val defaultItemHalfPx = with(density) { 18.dp.roundToPx() }
                    val edgeFadeTopStop = if (effectiveSynced) 0.24f else 0.08f
                    val edgeFadeBottomStop = if (effectiveSynced) 0.76f else 0.92f

                    LaunchedEffect(activeIndex, effectiveSynced, autoScrollPaused, maxHeight) {
                        if (effectiveSynced && !autoScrollPaused) {
                            val targetIdx = activeIndex.coerceAtLeast(0)
                            val itemSizePx = listState.layoutInfo.visibleItemsInfo
                                .firstOrNull { it.index == targetIdx }
                                ?.size
                            val centerOffsetPx = if (itemSizePx != null && itemSizePx > 0) {
                                itemSizePx / 2
                            } else {
                                defaultItemHalfPx
                            }
                            listState.animateScrollToItem(
                                index = targetIdx,
                                scrollOffset = centerOffsetPx,
                            )
                        }
                    }

                    LazyColumn(
                        state = listState,
                        contentPadding = PaddingValues(top = centerPad, bottom = centerPad),
                        verticalArrangement = Arrangement.spacedBy(if (effectiveSynced) 14.dp else 10.dp),
                        modifier = Modifier
                            .fillMaxSize()
                            .nestedScroll(userScrollDetector)
                            .graphicsLayer(compositingStrategy = CompositingStrategy.Offscreen)
                            .drawWithContent {
                                drawContent()
                                drawRect(
                                    brush = Brush.verticalGradient(
                                        0f to Color.Transparent,
                                        edgeFadeTopStop to Color.Black,
                                        edgeFadeBottomStop to Color.Black,
                                        1f to Color.Transparent,
                                    ),
                                    blendMode = BlendMode.DstIn,
                                )
                            },
                    ) {
                        itemsIndexed(lyrics.lines) { index, line ->
                            val isActiveLine = effectiveSynced && index == activeIndex
                            val isPastLine = effectiveSynced && activeIndex >= 0 && index < activeIndex

                            val targetAlpha = when {
                                isActiveLine -> 1.0f
                                isPastLine -> 0.22f
                                effectiveSynced -> 0.34f
                                else -> 0.92f
                            }
                            val animatedAlpha by animateFloatAsState(
                                targetValue = targetAlpha,
                                animationSpec = tween(durationMillis = 240, easing = FastOutSlowInEasing),
                                label = "lyric_line_alpha",
                            )
                            val targetScale = if (effectiveSynced && !isActiveLine) 0.90f else 1.0f
                            val animatedScale by animateFloatAsState(
                                targetValue = targetScale,
                                animationSpec = tween(durationMillis = 260, easing = FastOutSlowInEasing),
                                label = "lyric_line_scale",
                            )
                            val targetColor = if (isActiveLine) {
                                if (lightOnDark) Color.White else accentColor
                            } else {
                                textColor
                            }
                            val animatedColor by animateColorAsState(
                                targetValue = targetColor,
                                animationSpec = tween(durationMillis = 220),
                                label = "lyric_line_color",
                            )

                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(8.dp))
                                    .then(
                                        if (effectiveSynced) {
                                            Modifier.combinedClickable(
                                                onClick = {
                                                    val latency = PlaybackService.getCurrentOutputLatencyMs()
                                                    val seekMs = (line.timeMs - offsetMs + latency).coerceAtLeast(0L)
                                                    PlaybackService.activePlayer?.seekTo(seekMs)
                                                    positionMs = (seekMs - latency).coerceAtLeast(0L)
                                                    autoScrollPaused = false
                                                },
                                                onLongClick = {
                                                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                                    val rawDiff = line.timeMs - positionMs
                                                    val rounded = ((rawDiff / 50.0).roundToLong() * 50L)
                                                        .coerceIn(LyricsClient.MIN_OFFSET_MS, LyricsClient.MAX_OFFSET_MS)
                                                    updateAndPersistOffset(rounded)
                                                    autoScrollPaused = false
                                                    val formatted = String.format(Locale.US, "%+.1fs", rounded / 1000.0)
                                                    Toast.makeText(
                                                        context,
                                                        context.getString(R.string.lyrics_snapped_sync_toast, formatted),
                                                        Toast.LENGTH_SHORT,
                                                    ).show()
                                                },
                                            )
                                        } else {
                                            Modifier
                                        }
                                    )
                                    .padding(horizontal = 4.dp, vertical = 2.dp),
                            ) {
                                Text(
                                    text = line.text,
                                    style = MaterialTheme.typography.bodyLarge.copy(
                                        fontSize = if (effectiveSynced) 20.sp else 15.5.sp,
                                        lineHeight = if (effectiveSynced) 27.sp else 22.sp,
                                        fontWeight = if (isActiveLine || !effectiveSynced) FontWeight.Bold else FontWeight.SemiBold,
                                    ),
                                    color = animatedColor.copy(alpha = animatedAlpha),
                                    modifier = Modifier.graphicsLayer {
                                        scaleX = animatedScale
                                        scaleY = animatedScale
                                        transformOrigin = TransformOrigin(0f, 0.5f)
                                    },
                                )
                            }
                        }
                    }

                    androidx.compose.animation.AnimatedVisibility(
                        visible = effectiveSynced && autoScrollPaused && activeIndex >= 0,
                        enter = fadeIn(),
                        exit = fadeOut(),
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .padding(bottom = 8.dp),
                    ) {
                        Surface(
                            shape = RoundedCornerShape(50),
                            color = if (lightOnDark) Color(0xDE141824) else MaterialTheme.colorScheme.secondaryContainer,
                            border = BorderStroke(1.dp, accentColor.copy(alpha = 0.55f)),
                            modifier = Modifier.clickable { autoScrollPaused = false },
                        ) {
                            Text(
                                text = stringResource(R.string.lyrics_sync_resume_scroll),
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = if (lightOnDark) Color.White else MaterialTheme.colorScheme.onSecondaryContainer,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                            )
                        }
                    }
                }

                if (effectiveSynced) {
                    Spacer(modifier = Modifier.height(6.dp))
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Text(
                            text = stringResource(R.string.lyrics_tap_longpress_hint),
                            style = MaterialTheme.typography.labelSmall,
                            color = subColor,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(2.dp),
                            ) {
                                TextButton(
                                    onClick = { updateAndPersistOffset(offsetMs - 1_000L) },
                                    contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp),
                                ) {
                                    Text("-1s", fontSize = 11.sp, color = subColor)
                                }
                                TextButton(
                                    onClick = { updateAndPersistOffset(offsetMs - 200L) },
                                    contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp),
                                ) {
                                    Text("-0.2s", fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = textColor)
                                }
                            }
                            val offsetSec = offsetMs / 1000.0
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = if (offsetMs != 0L) {
                                    accentColor.copy(alpha = 0.16f)
                                } else if (lightOnDark) {
                                    Color.White.copy(alpha = 0.08f)
                                } else {
                                    MaterialTheme.colorScheme.surfaceContainerHigh
                                },
                                modifier = Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .clickable {
                                        if (offsetMs != 0L) {
                                            updateAndPersistOffset(0L)
                                            Toast.makeText(
                                                context,
                                                context.getString(R.string.lyrics_offset_reset_toast),
                                                Toast.LENGTH_SHORT,
                                            ).show()
                                        }
                                    },
                            ) {
                                Text(
                                    text = String.format(Locale.US, "%+.1fs", offsetSec),
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = if (offsetMs != 0L) accentColor else subColor,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                )
                            }
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(2.dp),
                            ) {
                                TextButton(
                                    onClick = { updateAndPersistOffset(offsetMs + 200L) },
                                    contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp),
                                ) {
                                    Text("+0.2s", fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = textColor)
                                }
                                TextButton(
                                    onClick = { updateAndPersistOffset(offsetMs + 1_000L) },
                                    contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp),
                                ) {
                                    Text("+1s", fontSize = 11.sp, color = subColor)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * Bottom sheet pembungkus [TrackLyricsPanel] untuk digunakan di `AudioPlayerSlide` (`MediaViewerScreen`).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TrackLyricsBottomSheet(
    trackTitle: String,
    trackArtist: String,
    durationSec: Int?,
    isPlaying: Boolean,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface,
    ) {
        TrackLyricsPanel(
            trackTitle = trackTitle,
            trackArtist = trackArtist,
            durationSec = durationSec,
            isPlaying = isPlaying,
            lightOnDark = false,
            viewportMinHeight = 280.dp,
            viewportMaxHeight = 410.dp,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
        )
    }
}

@Composable
private fun LyricsVersionPickerDialog(
    isLoading: Boolean,
    candidates: List<TrackLyrics>,
    currentLyrics: TrackLyrics?,
    trackDurationSec: Int?,
    onSelectCandidate: (TrackLyrics) -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = stringResource(R.string.lyrics_versions_title),
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
            )
        },
        text = {
            when {
                isLoading -> {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(120.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            CircularProgressIndicator(modifier = Modifier.size(26.dp), strokeWidth = 2.5.dp)
                            Spacer(modifier = Modifier.height(10.dp))
                            Text(
                                text = stringResource(R.string.lyrics_versions_loading),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
                candidates.isEmpty() -> {
                    Text(
                        text = stringResource(R.string.lyrics_versions_empty),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                else -> {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 320.dp)
                            .verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        candidates.forEach { cand ->
                            val isSelected = currentLyrics != null && (
                                (cand.candidateId.isNotBlank() && cand.candidateId == currentLyrics.candidateId) ||
                                    (cand.matchedTitle == currentLyrics.matchedTitle &&
                                        cand.matchedArtist == currentLyrics.matchedArtist &&
                                        cand.matchedDurationSec == currentLyrics.matchedDurationSec &&
                                        cand.isSynced == currentLyrics.isSynced)
                                )
                            val durText = cand.matchedDurationSec?.let { sec ->
                                String.format(Locale.US, "%d:%02d", sec / 60, sec % 60)
                            }
                            val deltaSec = if (trackDurationSec != null && trackDurationSec > 0 && cand.matchedDurationSec != null && cand.matchedDurationSec > 0) {
                                abs(trackDurationSec - cand.matchedDurationSec)
                            } else null

                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = if (isSelected) {
                                    MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
                                } else {
                                    MaterialTheme.colorScheme.surfaceContainerHigh
                                },
                                border = if (isSelected) {
                                    BorderStroke(1.2.dp, MaterialTheme.colorScheme.primary)
                                } else null,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .clickable { onSelectCandidate(cand) },
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 12.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Column(
                                        modifier = Modifier
                                            .weight(1f)
                                            .padding(end = 8.dp),
                                        verticalArrangement = Arrangement.spacedBy(2.dp),
                                    ) {
                                        Text(
                                            text = cand.matchedTitle.ifBlank { "Untitled" },
                                            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        val subLine = listOf(cand.matchedArtist, cand.matchedAlbum)
                                            .filter { it.isNotBlank() }
                                            .joinToString(" · ")
                                        if (subLine.isNotBlank()) {
                                            Text(
                                                text = subLine,
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                        }
                                        Row(
                                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            modifier = Modifier.padding(top = 3.dp),
                                        ) {
                                            Surface(
                                                shape = RoundedCornerShape(5.dp),
                                                color = if (cand.isSynced) {
                                                    MaterialTheme.colorScheme.primary.copy(alpha = 0.16f)
                                                } else {
                                                    MaterialTheme.colorScheme.surfaceVariant
                                                },
                                            ) {
                                                Text(
                                                    text = stringResource(
                                                        if (cand.isSynced) R.string.lyrics_badge_synced else R.string.lyrics_badge_plain
                                                    ),
                                                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp, fontWeight = FontWeight.Bold),
                                                    color = if (cand.isSynced) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                                )
                                            }
                                            if (durText != null) {
                                                Text(
                                                    text = durText,
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                )
                                            }
                                            if (deltaSec != null) {
                                                Text(
                                                    text = if (deltaSec <= 2) {
                                                        stringResource(R.string.lyrics_duration_delta_exact)
                                                    } else {
                                                        stringResource(R.string.lyrics_duration_delta_diff, deltaSec)
                                                    },
                                                    style = MaterialTheme.typography.labelSmall.copy(
                                                        fontWeight = if (deltaSec <= 2) FontWeight.Bold else FontWeight.Normal,
                                                    ),
                                                    color = if (deltaSec <= 2) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                                )
                                            }
                                        }
                                    }
                                    if (isSelected) {
                                        Icon(
                                            imageVector = Icons.Default.Check,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.size(18.dp),
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.close))
            }
        },
    )
}
