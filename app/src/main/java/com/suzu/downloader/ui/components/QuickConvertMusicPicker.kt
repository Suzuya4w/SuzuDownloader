package com.suzu.downloader.ui.components

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Audiotrack
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.media3.common.AudioAttributes
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.suzu.downloader.R
import com.suzu.downloader.data.model.MusicSearchResult
import com.suzu.downloader.downloader.DownloadFormatUtils
import com.suzu.downloader.downloader.QuickMediaConverter
import com.suzu.downloader.downloader.SavedAudioPickItem
import com.suzu.downloader.music.MusicSearchClient
import com.suzu.downloader.music.MusicSearchMode
import com.suzu.downloader.ui.util.LocaleHelper
import com.suzu.downloader.ui.viewer.PlayerTrackHelper
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.roundToInt
import kotlin.math.roundToLong

private enum class MusicSourceTab {
    SEARCH_ONLINE,
    SAVED_AUDIO,
    DEVICE_FILE,
}

@Composable
internal fun QuickConvertAudioLoopPreviewBar(
    audioUri: String,
    title: String,
    totalDurationMs: Long,
    startMs: Long,
    durationMs: Long,
    pausePreview: Boolean,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    var isPlaying by remember(audioUri) { mutableStateOf(false) }
    var loopFraction by remember { mutableFloatStateOf(0f) }

    val audioPlayer = remember(context, audioUri) {
        ExoPlayer.Builder(context)
            .setAudioAttributes(AudioAttributes.DEFAULT, true)
            .build()
            .apply {
                repeatMode = Player.REPEAT_MODE_ONE
                setMediaItem(MediaItem.fromUri(Uri.parse(audioUri)))
                prepare()
            }
    }

    DisposableEffect(audioPlayer) {
        onDispose {
            audioPlayer.release()
        }
    }

    LaunchedEffect(pausePreview) {
        if (pausePreview) isPlaying = false
    }

    LaunchedEffect(audioPlayer, isPlaying, pausePreview) {
        audioPlayer.playWhenReady = isPlaying && !pausePreview
    }

    val effectiveEndMs = remember(totalDurationMs, startMs, durationMs) {
        val rawEnd = startMs + durationMs
        if (totalDurationMs > 0L) minOf(rawEnd, totalDurationMs) else rawEnd
    }

    // Lompat ke startMs segera saat slider digeser agar pengguna bisa langsung dengar titik mulai
    LaunchedEffect(audioPlayer, startMs, durationMs) {
        audioPlayer.seekTo(startMs.coerceAtLeast(0L))
        loopFraction = 0f
    }

    LaunchedEffect(audioPlayer, startMs, effectiveEndMs, isPlaying, pausePreview) {
        if (!isPlaying || pausePreview) return@LaunchedEffect
        val span = (effectiveEndMs - startMs).coerceAtLeast(500L)
        while (true) {
            val pos = audioPlayer.currentPosition.coerceAtLeast(0L)
            if (effectiveEndMs > startMs + 300L && pos >= effectiveEndMs) {
                audioPlayer.seekTo(startMs)
                loopFraction = 0f
            } else {
                loopFraction = ((pos - startMs).toFloat() / span.toFloat()).coerceIn(0f, 1f)
            }
            delay(80L)
        }
    }

    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.28f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)),
        modifier = modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Surface(
                    onClick = { if (!pausePreview) isPlaying = !isPlaying },
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(36.dp),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onPrimary,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }
                Spacer(modifier = Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = "${stringResource(R.string.convert_preview_badge)} · ${
                            DownloadFormatUtils.formatDuration(startMs)
                        } – ${DownloadFormatUtils.formatDuration(effectiveEndMs)}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
            }
            LinearProgressIndicator(
                progress = { loopFraction },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(3.dp)
                    .clip(RoundedCornerShape(2.dp)),
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun QuickConvertPhotoMusicPanel(
    selectedAudio: SavedAudioPickItem?,
    audioStartMs: Long,
    audioDurationSec: Int,
    useFullAudio: Boolean,
    enabled: Boolean,
    pausePreview: Boolean,
    onAudioSelected: (SavedAudioPickItem) -> Unit,
    onClearAudio: () -> Unit,
    onStartMsChanged: (Long) -> Unit,
    onDurationSecChanged: (Int, Boolean) -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val focusManager = LocalFocusManager.current
    val searchClient = remember { MusicSearchClient() }

    var activeTab by remember { mutableStateOf(MusicSourceTab.SEARCH_ONLINE) }
    var savedItems by remember { mutableStateOf<List<SavedAudioPickItem>>(emptyList()) }
    var searchQuery by remember { mutableStateOf("") }
    var searchResults by remember { mutableStateOf<List<MusicSearchResult>>(emptyList()) }
    var isSearching by remember { mutableStateOf(false) }
    var downloadingVideoId by remember { mutableStateOf<String?>(null) }
    var downloadProgress by remember { mutableFloatStateOf(0f) }
    var pickerError by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(Unit) {
        savedItems = QuickMediaConverter.loadSavedAudioItems(context)
    }

    val audioFilePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        runCatching {
            context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        scope.launch {
            val name = PlayerTrackHelper.resolveDisplayName(context, uri)
                ?.substringBeforeLast('.')
                ?.ifBlank { null }
                ?: "Audio"
            val durMs = QuickMediaConverter.probeAudioDurationMs(context, uri.toString())
            onAudioSelected(
                SavedAudioPickItem(
                    mediaUri = uri.toString(),
                    title = name,
                    durationMs = durMs,
                )
            )
        }
    }

    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (selectedAudio != null) {
                val totalDurMs = selectedAudio.durationMs
                val effectiveDurMs = if (useFullAudio && totalDurMs > 0L) {
                    minOf(totalDurMs, 180_000L)
                } else {
                    val requested = audioDurationSec * 1000L
                    if (totalDurMs > 0L) minOf(requested, totalDurMs) else requested
                }
                val maxStartMs = (totalDurMs - effectiveDurMs).coerceAtLeast(0L)
                val safeStartMs = audioStartMs.coerceIn(0L, maxStartMs)
                if (safeStartMs != audioStartMs) {
                    onStartMsChanged(safeStartMs)
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = stringResource(R.string.convert_music_selected_label),
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                    )
                    TextButton(
                        enabled = enabled,
                        onClick = onClearAudio,
                    ) {
                        Text(stringResource(R.string.convert_music_change))
                    }
                }

                QuickConvertAudioLoopPreviewBar(
                    audioUri = selectedAudio.mediaUri,
                    title = selectedAudio.title,
                    totalDurationMs = totalDurMs,
                    startMs = safeStartMs,
                    durationMs = effectiveDurMs,
                    pausePreview = pausePreview,
                )

                Text(
                    text = stringResource(R.string.convert_clip_duration_label),
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Medium,
                )
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(10, 15, 30, 60).forEach { sec ->
                        val fits = totalDurMs <= 0L || totalDurMs >= (sec * 1000L - 1000L)
                        if (fits || sec == 10) {
                            FilterChip(
                                selected = !useFullAudio && audioDurationSec == sec,
                                enabled = enabled,
                                onClick = { onDurationSecChanged(sec, false) },
                                label = { Text("${sec}s") },
                            )
                        }
                    }
                    if (totalDurMs in 2_000L..180_000L) {
                        FilterChip(
                            selected = useFullAudio,
                            enabled = enabled,
                            onClick = { onDurationSecChanged((totalDurMs / 1000L).toInt().coerceAtLeast(2), true) },
                            label = {
                                Text(
                                    "${stringResource(R.string.convert_duration_full)} (${
                                        DownloadFormatUtils.formatDuration(totalDurMs)
                                    })"
                                )
                            },
                        )
                    }
                }

                if (!useFullAudio && totalDurMs > effectiveDurMs + 500L) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            text = stringResource(R.string.convert_audio_start_label),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Text(
                            text = "${DownloadFormatUtils.formatDuration(safeStartMs)} – ${
                                DownloadFormatUtils.formatDuration(minOf(totalDurMs, safeStartMs + effectiveDurMs))
                            }",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                    Slider(
                        value = safeStartMs.toFloat(),
                        onValueChange = { onStartMsChanged(it.roundToLong()) },
                        valueRange = 0f..maxStartMs.toFloat().coerceAtLeast(1f),
                        enabled = enabled,
                    )
                }
            } else {
                Text(
                    text = stringResource(R.string.convert_music_pick_title),
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                )

                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = activeTab == MusicSourceTab.SEARCH_ONLINE,
                        enabled = enabled && downloadingVideoId == null,
                        onClick = { activeTab = MusicSourceTab.SEARCH_ONLINE },
                        leadingIcon = { Icon(Icons.Default.Search, null, Modifier.size(16.dp)) },
                        label = { Text(stringResource(R.string.convert_music_tab_search)) },
                    )
                    FilterChip(
                        selected = activeTab == MusicSourceTab.SAVED_AUDIO,
                        enabled = enabled && downloadingVideoId == null,
                        onClick = { activeTab = MusicSourceTab.SAVED_AUDIO },
                        leadingIcon = { Icon(Icons.Default.History, null, Modifier.size(16.dp)) },
                        label = { Text(stringResource(R.string.convert_music_tab_saved)) },
                    )
                    FilterChip(
                        selected = activeTab == MusicSourceTab.DEVICE_FILE,
                        enabled = enabled && downloadingVideoId == null,
                        onClick = { activeTab = MusicSourceTab.DEVICE_FILE },
                        leadingIcon = { Icon(Icons.Default.FolderOpen, null, Modifier.size(16.dp)) },
                        label = { Text(stringResource(R.string.convert_music_tab_device)) },
                    )
                }

                when (activeTab) {
                    MusicSourceTab.SEARCH_ONLINE -> {
                        val triggerSearch = {
                            val q = searchQuery.trim()
                            if (q.isNotBlank() && !isSearching) {
                                focusManager.clearFocus()
                                isSearching = true
                                pickerError = null
                                scope.launch {
                                    try {
                                        searchResults = searchClient.searchSongs(
                                            query = q,
                                            limit = 8,
                                            mode = MusicSearchMode.YOUTUBE_MUSIC,
                                        )
                                        if (searchResults.isEmpty()) {
                                            pickerError = LocaleHelper.getLocalizedContext(context)
                                                .getString(R.string.convert_music_search_empty)
                                        }
                                    } catch (e: Exception) {
                                        pickerError = e.localizedMessage
                                            ?: LocaleHelper.getLocalizedContext(context)
                                                .getString(R.string.convert_music_search_empty)
                                    } finally {
                                        isSearching = false
                                    }
                                }
                            }
                        }

                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            OutlinedTextField(
                                value = searchQuery,
                                onValueChange = { searchQuery = it },
                                placeholder = { Text(stringResource(R.string.convert_music_search_hint)) },
                                singleLine = true,
                                enabled = enabled && downloadingVideoId == null,
                                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                                keyboardActions = KeyboardActions(onSearch = { triggerSearch() }),
                                modifier = Modifier.weight(1f),
                            )
                            IconButton(
                                onClick = { triggerSearch() },
                                enabled = enabled && !isSearching && downloadingVideoId == null && searchQuery.isNotBlank(),
                            ) {
                                if (isSearching) {
                                    CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                                } else {
                                    Icon(Icons.Default.Search, contentDescription = null)
                                }
                            }
                        }

                        if (downloadingVideoId != null) {
                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                LinearProgressIndicator(
                                    progress = { downloadProgress.coerceIn(0f, 1f) },
                                    modifier = Modifier.fillMaxWidth(),
                                )
                                Text(
                                    text = stringResource(
                                        R.string.convert_music_downloading,
                                        (downloadProgress * 100f).roundToInt(),
                                    ),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.primary,
                                )
                            }
                        }

                        searchResults.forEach { track ->
                            val offlineMatch = savedItems.firstOrNull {
                                track.videoId.isNotBlank() &&
                                    it.sourceUrl?.contains(track.videoId, ignoreCase = true) == true
                            }
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = MaterialTheme.colorScheme.surface.copy(alpha = 0.7f),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Row(
                                    modifier = Modifier.padding(8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    AsyncImage(
                                        model = ImageRequest.Builder(context)
                                            .data(track.thumbnailUrl)
                                            .crossfade(true)
                                            .build(),
                                        contentDescription = null,
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier
                                            .size(42.dp)
                                            .clip(RoundedCornerShape(8.dp)),
                                    )
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = track.title,
                                            style = MaterialTheme.typography.bodySmall,
                                            fontWeight = FontWeight.SemiBold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        val sub = buildList {
                                            if (track.artist.isNotBlank()) add(track.artist)
                                            track.durationSec?.takeIf { it > 0 }?.let {
                                                add(DownloadFormatUtils.formatDuration(it * 1000L))
                                            }
                                        }.joinToString(" · ")
                                        if (sub.isNotBlank()) {
                                            Text(
                                                text = sub,
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                        }
                                    }
                                    FilledTonalButton(
                                        enabled = enabled && downloadingVideoId == null,
                                        onClick = {
                                            pickerError = null
                                            if (offlineMatch != null) {
                                                scope.launch {
                                                    val dur = QuickMediaConverter.probeAudioDurationMs(context, offlineMatch.mediaUri)
                                                    onAudioSelected(offlineMatch.copy(durationMs = dur))
                                                }
                                            } else {
                                                downloadingVideoId = track.videoId
                                                downloadProgress = 0.05f
                                                scope.launch {
                                                    val dlRes = QuickMediaConverter.downloadOnlineTrackForConvert(
                                                        context = context,
                                                        track = track,
                                                        onProgress = { p -> downloadProgress = p },
                                                    )
                                                    downloadingVideoId = null
                                                    if (dlRes.isSuccess) {
                                                        val picked = dlRes.getOrThrow()
                                                        savedItems = listOf(picked) + savedItems.filterNot { it.mediaUri == picked.mediaUri }
                                                        onAudioSelected(picked)
                                                    } else {
                                                        pickerError = dlRes.exceptionOrNull()?.localizedMessage
                                                            ?: LocaleHelper.getLocalizedContext(context)
                                                                .getString(R.string.convert_music_download_failed)
                                                    }
                                                }
                                            }
                                        },
                                        contentPadding = androidx.compose.foundation.layout.PaddingValues(
                                            horizontal = 10.dp,
                                            vertical = 6.dp,
                                        ),
                                    ) {
                                        Icon(
                                            imageVector = if (offlineMatch != null) Icons.Default.CheckCircle else Icons.Default.Download,
                                            contentDescription = null,
                                            modifier = Modifier.size(15.dp),
                                        )
                                        Spacer(modifier = Modifier.width(4.dp))
                                        Text(
                                            text = stringResource(
                                                if (offlineMatch != null) R.string.convert_music_use_offline
                                                else R.string.convert_music_download_and_use
                                            ),
                                            style = MaterialTheme.typography.labelSmall,
                                        )
                                    }
                                }
                            }
                        }
                    }

                    MusicSourceTab.SAVED_AUDIO -> {
                        if (savedItems.isEmpty()) {
                            Text(
                                text = stringResource(R.string.convert_music_saved_empty),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        } else {
                            savedItems.take(10).forEach { item ->
                                Surface(
                                    shape = RoundedCornerShape(10.dp),
                                    color = MaterialTheme.colorScheme.surface.copy(alpha = 0.7f),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable(enabled = enabled) {
                                            scope.launch {
                                                val dur = QuickMediaConverter.probeAudioDurationMs(context, item.mediaUri)
                                                onAudioSelected(item.copy(durationMs = dur))
                                            }
                                        },
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.Audiotrack,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.size(20.dp),
                                        )
                                        Text(
                                            text = item.title,
                                            style = MaterialTheme.typography.bodySmall,
                                            fontWeight = FontWeight.Medium,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f),
                                        )
                                    }
                                }
                            }
                        }
                    }

                    MusicSourceTab.DEVICE_FILE -> {
                        OutlinedButton(
                            enabled = enabled,
                            onClick = { audioFilePicker.launch(arrayOf("audio/*")) },
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Icon(Icons.Default.FolderOpen, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(stringResource(R.string.convert_music_pick_device_button))
                        }
                    }
                }

                if (!pickerError.isNullOrBlank()) {
                    Text(
                        text = pickerError!!,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun QuickConvertAudioTrimPanel(
    audioUri: String,
    fileName: String,
    totalDurationMs: Long,
    startMs: Long,
    durationSec: Int,
    enabled: Boolean,
    pausePreview: Boolean,
    onStartMsChanged: (Long) -> Unit,
    onDurationSecChanged: (Int) -> Unit,
) {
    val maxClipSec = if (totalDurationMs > 0L) {
        (totalDurationMs / 1000L).toInt().coerceIn(3, 180)
    } else {
        60
    }
    val safeDurSec = durationSec.coerceIn(3, maxClipSec)
    if (safeDurSec != durationSec) {
        onDurationSecChanged(safeDurSec)
    }
    val clipDurMs = safeDurSec * 1000L
    val maxStartMs = (totalDurationMs - clipDurMs).coerceAtLeast(0L)
    val safeStartMs = startMs.coerceIn(0L, maxStartMs)
    if (safeStartMs != startMs) {
        onStartMsChanged(safeStartMs)
    }

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        QuickConvertAudioLoopPreviewBar(
            audioUri = audioUri,
            title = fileName.substringBeforeLast('.').ifBlank { fileName },
            totalDurationMs = totalDurationMs,
            startMs = safeStartMs,
            durationMs = clipDurMs,
            pausePreview = pausePreview,
        )

        Surface(
            shape = RoundedCornerShape(12.dp),
            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier.padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = stringResource(R.string.convert_clip_duration_label),
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Medium,
                )
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(10, 15, 30, 45, 60).forEach { sec ->
                        if (sec <= maxClipSec || sec == 10) {
                            FilterChip(
                                selected = safeDurSec == sec,
                                enabled = enabled,
                                onClick = { onDurationSecChanged(sec.coerceAtMost(maxClipSec)) },
                                label = { Text("${sec}s") },
                            )
                        }
                    }
                }

                if (maxClipSec > 5) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            text = stringResource(R.string.convert_trim_custom_duration),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Text(
                            text = DownloadFormatUtils.formatDuration(clipDurMs),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                    Slider(
                        value = safeDurSec.toFloat(),
                        onValueChange = { onDurationSecChanged(it.roundToInt().coerceIn(3, maxClipSec)) },
                        valueRange = 3f..maxClipSec.toFloat(),
                        enabled = enabled,
                    )
                }

                if (totalDurationMs > clipDurMs + 500L) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            text = stringResource(R.string.convert_audio_start_label),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Text(
                            text = "${DownloadFormatUtils.formatDuration(safeStartMs)} – ${
                                DownloadFormatUtils.formatDuration(minOf(totalDurationMs, safeStartMs + clipDurMs))
                            }",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                    Slider(
                        value = safeStartMs.toFloat(),
                        onValueChange = { onStartMsChanged(it.roundToLong()) },
                        valueRange = 0f..maxStartMs.toFloat().coerceAtLeast(1f),
                        enabled = enabled,
                    )
                }
            }
        }
    }
}
