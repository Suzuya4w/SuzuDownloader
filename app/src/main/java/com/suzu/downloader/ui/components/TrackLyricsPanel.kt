package com.suzu.downloader.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Lyrics
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.suzu.downloader.R
import com.suzu.downloader.music.LrcParser
import com.suzu.downloader.music.LyricsClient
import com.suzu.downloader.music.LyricsLookupResult
import com.suzu.downloader.music.TrackLyrics
import com.suzu.downloader.service.PlaybackService
import kotlinx.coroutines.delay
import java.util.Locale

private sealed interface LyricsUiState {
    data object Loading : LyricsUiState
    data class Loaded(val lyrics: TrackLyrics) : LyricsUiState
    data object NotFound : LyricsUiState
    data class Error(val message: String) : LyricsUiState
}

/**
 * Panel lirik lagu sinkron (LRC) & teks biasa dari LRCLIB.
 * Mendukung auto-scroll mengikuti posisi playback, tap baris untuk seek,
 * penyesuaian offset timing (-0.5s / +0.5s), serta pencarian ulang judul/artis manual.
 */
@Composable
fun TrackLyricsPanel(
    trackTitle: String,
    trackArtist: String,
    durationSec: Int?,
    isPlaying: Boolean,
    modifier: Modifier = Modifier,
    lightOnDark: Boolean = true,
) {
    val context = LocalContext.current
    val initialCleaned = remember(trackTitle, trackArtist) {
        LrcParser.cleanTrackQuery(rawTitle = trackTitle, rawArtist = trackArtist)
    }

    var activeQueryTitle by remember(trackTitle, trackArtist) { mutableStateOf(initialCleaned.title) }
    var activeQueryArtist by remember(trackTitle, trackArtist) { mutableStateOf(initialCleaned.artist) }
    var draftTitle by remember(trackTitle, trackArtist) { mutableStateOf(initialCleaned.title) }
    var draftArtist by remember(trackTitle, trackArtist) { mutableStateOf(initialCleaned.artist) }
    var showQueryEditor by remember(trackTitle, trackArtist) { mutableStateOf(false) }
    var reloadNonce by remember(trackTitle, trackArtist) { mutableIntStateOf(0) }
    var forceRefreshNext by remember { mutableStateOf(false) }
    var lyricsState by remember(trackTitle, trackArtist) { mutableStateOf<LyricsUiState>(LyricsUiState.Loading) }
    var offsetMs by remember(trackTitle, trackArtist) { mutableLongStateOf(0L) }
    var positionMs by remember {
        mutableLongStateOf(PlaybackService.activePlayer?.currentPosition?.coerceAtLeast(0L) ?: 0L)
    }

    LaunchedEffect(isPlaying, trackTitle, trackArtist) {
        while (true) {
            PlaybackService.activePlayer?.let { player ->
                positionMs = player.currentPosition.coerceAtLeast(0L)
            }
            if (!isPlaying) break
            delay(120L)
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

    Column(modifier = modifier.fillMaxWidth()) {
        // Header info + edit query + refresh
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
            Column(modifier = Modifier.weight(1f)) {
                val loaded = (lyricsState as? LyricsUiState.Loaded)?.lyrics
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
                                if (loaded.isSynced) R.string.lyrics_badge_synced else R.string.lyrics_badge_plain
                            )
                        )
                    }
                }
                if (metaLine.isNotBlank()) {
                    Text(
                        text = metaLine,
                        style = MaterialTheme.typography.labelSmall,
                        color = if (loaded?.isSynced == true) accentColor else subColor,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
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

        Spacer(modifier = Modifier.height(8.dp))

        when (val current = lyricsState) {
            LyricsUiState.Loading -> {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(220.dp),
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
                        .height(210.dp),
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
                        .height(210.dp),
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
                val listState = rememberLazyListState()
                val activeIndex = if (lyrics.isSynced) {
                    LrcParser.findActiveLineIndex(
                        lines = lyrics.lines,
                        positionMs = positionMs,
                        offsetMs = offsetMs,
                    )
                } else {
                    -1
                }

                var autoScrollPaused by remember(lyrics) { mutableStateOf(false) }
                LaunchedEffect(listState.isScrollInProgress) {
                    if (listState.isScrollInProgress) {
                        autoScrollPaused = true
                    } else if (autoScrollPaused) {
                        delay(3000L)
                        autoScrollPaused = false
                    }
                }

                LaunchedEffect(activeIndex, lyrics.isSynced, autoScrollPaused) {
                    if (lyrics.isSynced && !autoScrollPaused && activeIndex >= 0) {
                        val targetIndex = (activeIndex - 2).coerceAtLeast(0)
                        listState.animateScrollToItem(targetIndex)
                    }
                }

                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 210.dp, max = 310.dp),
                ) {
                    LazyColumn(
                        state = listState,
                        contentPadding = PaddingValues(vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxSize(),
                    ) {
                        itemsIndexed(lyrics.lines) { index, line ->
                            val isActiveLine = lyrics.isSynced && index == activeIndex
                            val isPastLine = lyrics.isSynced && activeIndex >= 0 && index < activeIndex
                            val lineColor = when {
                                isActiveLine -> if (lightOnDark) Color.White else accentColor
                                isPastLine -> textColor.copy(alpha = 0.42f)
                                lyrics.isSynced -> textColor.copy(alpha = 0.68f)
                                else -> textColor.copy(alpha = 0.90f)
                            }
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(
                                        if (isActiveLine) {
                                            accentColor.copy(alpha = if (lightOnDark) 0.18f else 0.10f)
                                        } else {
                                            Color.Transparent
                                        }
                                    )
                                    .then(
                                        if (lyrics.isSynced) {
                                            Modifier.clickable {
                                                val seekMs = (line.timeMs - offsetMs).coerceAtLeast(0L)
                                                PlaybackService.activePlayer?.seekTo(seekMs)
                                                positionMs = seekMs
                                                autoScrollPaused = false
                                            }
                                        } else {
                                            Modifier
                                        }
                                    )
                                    .padding(horizontal = 10.dp, vertical = 6.dp),
                            ) {
                                Text(
                                    text = line.text,
                                    style = MaterialTheme.typography.bodyMedium.copy(
                                        fontSize = if (isActiveLine) 17.sp else 14.5.sp,
                                        lineHeight = if (isActiveLine) 23.sp else 20.sp,
                                        fontWeight = if (isActiveLine) FontWeight.Bold else FontWeight.Medium,
                                    ),
                                    color = lineColor,
                                )
                            }
                        }
                    }

                    androidx.compose.animation.AnimatedVisibility(
                        visible = lyrics.isSynced && autoScrollPaused && activeIndex >= 0,
                        enter = fadeIn(),
                        exit = fadeOut(),
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .padding(bottom = 6.dp),
                    ) {
                        Surface(
                            shape = RoundedCornerShape(50),
                            color = if (lightOnDark) Color(0xCC141824) else MaterialTheme.colorScheme.secondaryContainer,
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

                if (lyrics.isSynced) {
                    Spacer(modifier = Modifier.height(6.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = stringResource(R.string.lyrics_tap_line_hint),
                            style = MaterialTheme.typography.labelSmall,
                            color = subColor,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            TextButton(
                                onClick = { offsetMs = (offsetMs - 500L).coerceAtLeast(-15_000L) },
                                contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp),
                            ) {
                                Text("-0.5s", fontSize = 11.sp, color = textColor)
                            }
                            val offsetSec = offsetMs / 1000.0
                            Text(
                                text = String.format(Locale.US, "%+.1fs", offsetSec),
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = if (offsetMs != 0L) accentColor else subColor,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(6.dp))
                                    .clickable { offsetMs = 0L }
                                    .padding(horizontal = 4.dp, vertical = 2.dp),
                            )
                            TextButton(
                                onClick = { offsetMs = (offsetMs + 500L).coerceAtMost(15_000L) },
                                contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp),
                            ) {
                                Text("+0.5s", fontSize = 11.sp, color = textColor)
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
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
        )
    }
}
