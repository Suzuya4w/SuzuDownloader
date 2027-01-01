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
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.LibraryMusic
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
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
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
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
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.suzu.downloader.R
import com.suzu.downloader.data.model.AudioQueueItem
import com.suzu.downloader.data.model.MusicSearchResult
import com.suzu.downloader.data.network.NetworkClientProvider
import com.suzu.downloader.data.repository.MusicRadioRepository
import com.suzu.downloader.downloader.DownloadFormatUtils
import com.suzu.downloader.downloader.QuickMediaConverter
import com.suzu.downloader.downloader.SavedAudioPickItem
import com.suzu.downloader.music.MusicSearchClient
import com.suzu.downloader.music.MusicSearchMode
import com.suzu.downloader.scraper.TikTokScraper
import com.suzu.downloader.ui.util.LocaleHelper
import com.suzu.downloader.ui.viewer.PlayerTrackHelper
import com.suzu.downloader.util.LocalMediaScanner
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.roundToInt
import kotlin.math.roundToLong

private enum class MusicSourceTab {
    SEARCH_ONLINE,
    SMART_RADIO,
    SAVED_AUDIO,
    DEVICE_FILE,
}

private enum class OnlineMusicSearchScope {
    YOUTUBE_MUSIC,
    YOUTUBE_GENERAL,
    TIKTOK_SOUND,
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
        val mediaAttrs = AudioAttributes.Builder()
            .setUsage(C.USAGE_MEDIA)
            .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
            .build()
        ExoPlayer.Builder(context)
            .setAudioAttributes(mediaAttrs, true)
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

/**
 * Kontrol presisi waktu serbaguna untuk seluruh slider konversi (titik mulai, durasi kustom,
 * maupun posisi frame sampul): menyediakan tombol geser cepat (`-5s`/`-1s`/`+1s`/`+5s` atau
 * `-0.5s`/`-0.1s`/`+0.1s`/`+0.5s`) serta tombol nilai yang dapat ditekan untuk langsung mengetik
 * detik / stempel waktu (`mm:ss` atau angka detik).
 */
@Composable
internal fun TimePrecisionControlBar(
    currentMs: Long,
    minMs: Long,
    maxMs: Long,
    enabled: Boolean,
    dialogTitle: String,
    buttonPrefix: String,
    stepSmallMs: Long = 1_000L,
    stepLargeMs: Long = 5_000L,
    showSubSecond: Boolean = false,
    onValueMsChanged: (Long) -> Unit,
) {
    var showJumpDialog by remember { mutableStateOf(false) }
    var jumpInput by remember { mutableStateOf("") }
    var jumpInvalid by remember { mutableStateOf(false) }

    val safeMin = minMs.coerceAtLeast(0L)
    val safeMax = maxMs.coerceAtLeast(safeMin)
    val clamped = currentMs.coerceIn(safeMin, safeMax)
    val span = safeMax - safeMin
    val showLargeSteps = stepLargeMs > stepSmallMs && span >= stepLargeMs * 2L

    fun formatValue(ms: Long): String {
        return if (showSubSecond) {
            String.format(java.util.Locale.US, "%.1fs", ms / 1000.0)
        } else {
            DownloadFormatUtils.formatDuration(ms)
        }
    }

    fun formatStepLabel(deltaMs: Long): String {
        val sign = if (deltaMs < 0L) "-" else "+"
        val absMs = kotlin.math.abs(deltaMs)
        return if (absMs % 1000L == 0L) {
            "${sign}${absMs / 1000L}s"
        } else {
            String.format(java.util.Locale.US, "%s%.1fs", sign, absMs / 1000.0)
        }
    }

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val leftSteps = buildList {
            if (showLargeSteps) add(-stepLargeMs)
            add(-stepSmallMs)
        }
        leftSteps.forEach { delta ->
            Surface(
                onClick = {
                    if (enabled) onValueMsChanged((clamped + delta).coerceIn(safeMin, safeMax))
                },
                shape = RoundedCornerShape(8.dp),
                color = MaterialTheme.colorScheme.surface.copy(alpha = 0.85f),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)),
            ) {
                Text(
                    text = formatStepLabel(delta),
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
                )
            }
        }

        Surface(
            onClick = {
                if (enabled) {
                    jumpInput = if (showSubSecond) {
                        String.format(java.util.Locale.US, "%.1f", clamped / 1000.0)
                    } else {
                        DownloadFormatUtils.formatDuration(clamped)
                    }
                    jumpInvalid = false
                    showJumpDialog = true
                }
            },
            shape = RoundedCornerShape(8.dp),
            color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)),
            modifier = Modifier.weight(1f),
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    imageVector = Icons.Default.Edit,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(13.dp),
                )
                Spacer(modifier = Modifier.width(5.dp))
                Text(
                    text = "$buttonPrefix ${formatValue(clamped)}",
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.primary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }

        val rightSteps = buildList {
            add(stepSmallMs)
            if (showLargeSteps) add(stepLargeMs)
        }
        rightSteps.forEach { delta ->
            Surface(
                onClick = {
                    if (enabled) onValueMsChanged((clamped + delta).coerceIn(safeMin, safeMax))
                },
                shape = RoundedCornerShape(8.dp),
                color = MaterialTheme.colorScheme.surface.copy(alpha = 0.85f),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)),
            ) {
                Text(
                    text = formatStepLabel(delta),
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
                )
            }
        }
    }

    if (showJumpDialog) {
        val confirmJump = {
            val parsed = QuickMediaConverter.parseTimestampInputToMs(jumpInput)
            if (parsed == null) {
                jumpInvalid = true
            } else {
                onValueMsChanged(parsed.coerceIn(safeMin, safeMax))
                showJumpDialog = false
            }
        }
        AlertDialog(
            onDismissRequest = { showJumpDialog = false },
            title = { Text(dialogTitle) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = stringResource(
                            R.string.convert_jump_to_range_desc,
                            formatValue(safeMin),
                            formatValue(safeMax),
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    OutlinedTextField(
                        value = jumpInput,
                        onValueChange = {
                            jumpInput = it
                            jumpInvalid = false
                        },
                        placeholder = { Text(stringResource(R.string.convert_jump_to_time_hint)) },
                        singleLine = true,
                        isError = jumpInvalid,
                        keyboardOptions = KeyboardOptions(
                            keyboardType = KeyboardType.Text,
                            imeAction = ImeAction.Done,
                        ),
                        keyboardActions = KeyboardActions(onDone = { confirmJump() }),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    if (jumpInvalid) {
                        Text(
                            text = stringResource(R.string.convert_jump_to_time_invalid),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = confirmJump) {
                    Text(stringResource(R.string.convert_jump_to_time_action))
                }
            },
            dismissButton = {
                TextButton(onClick = { showJumpDialog = false }) {
                    Text(stringResource(R.string.cancel))
                }
            },
        )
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
    showDurationControls: Boolean = true,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val focusManager = LocalFocusManager.current
    val searchClient = remember { MusicSearchClient() }

    LaunchedEffect(context) {
        MusicRadioRepository.init(context)
    }
    val likedSongs by MusicRadioRepository.likedSongs.collectAsState()
    val savedPlaylists by MusicRadioRepository.savedPlaylists.collectAsState()
    val linkedLocalFolders by MusicRadioRepository.linkedLocalFolders.collectAsState()

    var activeTab by remember { mutableStateOf(MusicSourceTab.SEARCH_ONLINE) }
    var searchScope by remember { mutableStateOf(OnlineMusicSearchScope.YOUTUBE_MUSIC) }
    var selectedSmartRadioCollectionId by remember { mutableStateOf("LIKED") }
    var smartRadioFilter by remember { mutableStateOf("") }
    val scannedLocalFolderCache = remember { mutableMapOf<String, List<AudioQueueItem>>() }
    var isScanningLocalFolder by remember { mutableStateOf(false) }
    var activeLocalFolderTracks by remember { mutableStateOf<List<AudioQueueItem>>(emptyList()) }

    var savedItems by remember { mutableStateOf<List<SavedAudioPickItem>>(emptyList()) }
    var searchQuery by remember { mutableStateOf("") }
    var searchResults by remember { mutableStateOf<List<MusicSearchResult>>(emptyList()) }
    var tiktokSoundResult by remember { mutableStateOf<TikTokScraper.TikTokAudioMetadata?>(null) }
    var isSearching by remember { mutableStateOf(false) }
    var downloadingKey by remember { mutableStateOf<String?>(null) }
    var downloadProgress by remember { mutableFloatStateOf(0f) }
    var pickerError by remember { mutableStateOf<String?>(null) }

    // Pemutar pratinjau dengar cepat (sebelum unduh) untuk hasil cari YT, Sound TikTok, Smart Radio, & Riwayat
    var previewingKey by remember { mutableStateOf<String?>(null) }
    var previewLoadingKey by remember { mutableStateOf<String?>(null) }
    val resolvedStreamCache = remember { mutableMapOf<String, Pair<String, Map<String, String>>>() }
    val previewHttpFactory = remember {
        OkHttpDataSource.Factory(NetworkClientProvider.defaultClient)
    }
    val listPreviewPlayer = remember(context) {
        val mediaAttrs = AudioAttributes.Builder()
            .setUsage(C.USAGE_MEDIA)
            .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
            .build()
        val dataSourceFactory = DefaultDataSource.Factory(context, previewHttpFactory)
        ExoPlayer.Builder(context)
            .setAudioAttributes(mediaAttrs, true)
            .setMediaSourceFactory(DefaultMediaSourceFactory(dataSourceFactory))
            .build()
            .apply {
                repeatMode = Player.REPEAT_MODE_OFF
            }
    }

    DisposableEffect(listPreviewPlayer) {
        val listener = object : Player.Listener {
            override fun onPlaybackStateChanged(playbackState: Int) {
                if (playbackState == Player.STATE_ENDED) {
                    previewingKey = null
                }
            }

            override fun onPlayerError(error: PlaybackException) {
                previewingKey = null
                previewLoadingKey = null
                pickerError = LocaleHelper.getLocalizedContext(context)
                    .getString(R.string.convert_music_preview_failed)
            }
        }
        listPreviewPlayer.addListener(listener)
        onDispose {
            listPreviewPlayer.removeListener(listener)
            listPreviewPlayer.release()
        }
    }

    val stopListPreview = {
        previewingKey = null
        previewLoadingKey = null
        listPreviewPlayer.stop()
        listPreviewPlayer.clearMediaItems()
    }

    LaunchedEffect(pausePreview, selectedAudio) {
        if (pausePreview || selectedAudio != null) {
            stopListPreview()
        }
    }

    fun toggleListPreview(
        itemKey: String,
        directUri: String? = null,
        directHeaders: Map<String, String> = emptyMap(),
        resolveOnlineUrl: String? = null,
        isTikTok: Boolean = false,
    ) {
        if (previewingKey == itemKey || previewLoadingKey == itemKey) {
            stopListPreview()
            return
        }
        pickerError = null
        listPreviewPlayer.stop()
        previewingKey = null

        fun startPlayback(uri: String, headers: Map<String, String>) {
            previewHttpFactory.setDefaultRequestProperties(headers)
            listPreviewPlayer.setMediaItem(MediaItem.fromUri(Uri.parse(uri)))
            listPreviewPlayer.prepare()
            listPreviewPlayer.playWhenReady = true
            previewLoadingKey = null
            previewingKey = itemKey
        }

        if (!directUri.isNullOrBlank()) {
            startPlayback(directUri, directHeaders)
            return
        }

        val cached = resolvedStreamCache[itemKey]
        if (cached != null) {
            startPlayback(cached.first, cached.second)
            return
        }

        val targetUrl = resolveOnlineUrl?.takeIf { it.isNotBlank() } ?: return
        previewLoadingKey = itemKey
        scope.launch {
            val res = QuickMediaConverter.resolveOnlineAudioStreamUrl(targetUrl, isTikTok = isTikTok)
            if (previewLoadingKey != itemKey) return@launch
            if (res.isSuccess) {
                val pair = res.getOrThrow()
                resolvedStreamCache[itemKey] = pair
                startPlayback(pair.first, pair.second)
            } else {
                previewLoadingKey = null
                pickerError = LocaleHelper.getLocalizedContext(context)
                    .getString(R.string.convert_music_preview_failed)
            }
        }
    }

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
                val maxClipSec = if (totalDurMs > 0L) {
                    (totalDurMs / 1000L).toInt().coerceIn(2, 180)
                } else {
                    60
                }
                val safeDurSec = audioDurationSec.coerceIn(2, maxClipSec)
                val effectiveDurMs = if (useFullAudio && totalDurMs > 0L) {
                    minOf(totalDurMs, 180_000L)
                } else {
                    val requested = safeDurSec * 1000L
                    if (totalDurMs > 0L) minOf(requested, totalDurMs) else requested
                }
                val maxStartMs = (totalDurMs - effectiveDurMs).coerceAtLeast(0L)
                val safeStartMs = audioStartMs.coerceIn(0L, maxStartMs)

                LaunchedEffect(showDurationControls, useFullAudio, safeDurSec, audioDurationSec) {
                    if (showDurationControls && !useFullAudio && safeDurSec != audioDurationSec) {
                        onDurationSecChanged(safeDurSec, false)
                    }
                }
                LaunchedEffect(safeStartMs, audioStartMs) {
                    if (safeStartMs != audioStartMs) {
                        onStartMsChanged(safeStartMs)
                    }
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

                if (showDurationControls) {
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
                                    selected = !useFullAudio && safeDurSec == sec,
                                    enabled = enabled,
                                    onClick = { onDurationSecChanged(sec.coerceAtMost(maxClipSec), false) },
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

                    // Slider durasi kustom (2s .. maxClipSec)
                    if (maxClipSec > 2) {
                        val displayedDurMs = if (useFullAudio) effectiveDurMs else safeDurSec * 1000L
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
                                text = DownloadFormatUtils.formatDuration(displayedDurMs),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.primary,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                        Slider(
                            value = (displayedDurMs / 1000L).toFloat().coerceIn(2f, maxClipSec.toFloat()),
                            onValueChange = { onDurationSecChanged(it.roundToInt().coerceIn(2, maxClipSec), false) },
                            valueRange = 2f..maxClipSec.toFloat(),
                            enabled = enabled,
                        )
                        TimePrecisionControlBar(
                            currentMs = displayedDurMs,
                            minMs = 2_000L,
                            maxMs = maxClipSec * 1000L,
                            enabled = enabled,
                            dialogTitle = stringResource(R.string.convert_set_duration_title),
                            buttonPrefix = stringResource(R.string.convert_set_duration_short),
                            onValueMsChanged = { ms ->
                                onDurationSecChanged((ms / 1000L).toInt().coerceIn(2, maxClipSec), false)
                            },
                        )
                    }
                } else if (totalDurMs > 0L && totalDurMs < audioDurationSec * 1000L - 300L) {
                    Text(
                        text = "Durasi lagu (${DownloadFormatUtils.formatDuration(totalDurMs)}) lebih pendek dari klip (${audioDurationSec}s); sisa akhir klip akan bisu.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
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
                    TimePrecisionControlBar(
                        currentMs = safeStartMs,
                        minMs = 0L,
                        maxMs = maxStartMs,
                        enabled = enabled,
                        dialogTitle = stringResource(R.string.convert_jump_to_time_title),
                        buttonPrefix = stringResource(R.string.convert_jump_to_time_short),
                        onValueMsChanged = onStartMsChanged,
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
                        enabled = enabled && downloadingKey == null,
                        onClick = { activeTab = MusicSourceTab.SEARCH_ONLINE },
                        leadingIcon = { Icon(Icons.Default.Search, null, Modifier.size(16.dp)) },
                        label = { Text(stringResource(R.string.convert_music_tab_search)) },
                    )
                    FilterChip(
                        selected = activeTab == MusicSourceTab.SMART_RADIO,
                        enabled = enabled && downloadingKey == null,
                        onClick = { activeTab = MusicSourceTab.SMART_RADIO },
                        leadingIcon = { Icon(Icons.Default.Favorite, null, Modifier.size(16.dp)) },
                        label = { Text(stringResource(R.string.convert_music_tab_smart_radio)) },
                    )
                    FilterChip(
                        selected = activeTab == MusicSourceTab.SAVED_AUDIO,
                        enabled = enabled && downloadingKey == null,
                        onClick = { activeTab = MusicSourceTab.SAVED_AUDIO },
                        leadingIcon = { Icon(Icons.Default.History, null, Modifier.size(16.dp)) },
                        label = { Text(stringResource(R.string.convert_music_tab_saved)) },
                    )
                    FilterChip(
                        selected = activeTab == MusicSourceTab.DEVICE_FILE,
                        enabled = enabled && downloadingKey == null,
                        onClick = { activeTab = MusicSourceTab.DEVICE_FILE },
                        leadingIcon = { Icon(Icons.Default.FolderOpen, null, Modifier.size(16.dp)) },
                        label = { Text(stringResource(R.string.convert_music_tab_device)) },
                    )
                }

                if (downloadingKey != null) {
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

                when (activeTab) {
                    MusicSourceTab.SEARCH_ONLINE -> {
                        // Sub-mode pencarian: YT Music, YouTube Umum, atau Sound TikTok
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            FilterChip(
                                selected = searchScope == OnlineMusicSearchScope.YOUTUBE_MUSIC,
                                enabled = enabled && downloadingKey == null,
                                onClick = { searchScope = OnlineMusicSearchScope.YOUTUBE_MUSIC },
                                label = { Text(stringResource(R.string.convert_music_scope_ytm)) },
                            )
                            FilterChip(
                                selected = searchScope == OnlineMusicSearchScope.YOUTUBE_GENERAL,
                                enabled = enabled && downloadingKey == null,
                                onClick = { searchScope = OnlineMusicSearchScope.YOUTUBE_GENERAL },
                                label = { Text(stringResource(R.string.convert_music_scope_yt_general)) },
                            )
                            FilterChip(
                                selected = searchScope == OnlineMusicSearchScope.TIKTOK_SOUND,
                                enabled = enabled && downloadingKey == null,
                                onClick = { searchScope = OnlineMusicSearchScope.TIKTOK_SOUND },
                                leadingIcon = { Icon(Icons.Default.MusicNote, null, Modifier.size(14.dp)) },
                                label = { Text(stringResource(R.string.convert_music_scope_tiktok)) },
                            )
                        }

                        val triggerSearch: (String?, OnlineMusicSearchScope?) -> Unit = { overrideQuery, overrideScope ->
                            val q = (overrideQuery ?: searchQuery).trim()
                            val activeScope = overrideScope ?: searchScope
                            if (q.isNotBlank() && !isSearching) {
                                focusManager.clearFocus()
                                isSearching = true
                                pickerError = null
                                tiktokSoundResult = null
                                scope.launch {
                                    try {
                                        val tikTokUrl = QuickMediaConverter.extractFirstTikTokUrl(q)
                                        if (tikTokUrl != null) {
                                            searchResults = emptyList()
                                            val metaRes = TikTokScraper().extractAudioMetadata(tikTokUrl)
                                            if (metaRes.isSuccess) {
                                                tiktokSoundResult = metaRes.getOrThrow()
                                            } else {
                                                pickerError = metaRes.exceptionOrNull()?.localizedMessage
                                                    ?: LocaleHelper.getLocalizedContext(context)
                                                        .getString(R.string.convert_music_tiktok_extract_failed)
                                            }
                                        } else {
                                            val (effectiveQuery, ytMode) = when (activeScope) {
                                                OnlineMusicSearchScope.YOUTUBE_MUSIC -> q to MusicSearchMode.YOUTUBE_MUSIC
                                                OnlineMusicSearchScope.YOUTUBE_GENERAL -> q to MusicSearchMode.YOUTUBE_GENERAL
                                                OnlineMusicSearchScope.TIKTOK_SOUND -> {
                                                    val withSuffix = if (q.contains("tiktok", ignoreCase = true)) {
                                                        q
                                                    } else {
                                                        "$q tiktok sound"
                                                    }
                                                    withSuffix to MusicSearchMode.YOUTUBE_GENERAL
                                                }
                                            }
                                            searchResults = searchClient.searchSongs(
                                                query = effectiveQuery,
                                                limit = 8,
                                                mode = ytMode,
                                            )
                                            if (searchResults.isEmpty()) {
                                                pickerError = LocaleHelper.getLocalizedContext(context)
                                                    .getString(R.string.convert_music_search_empty)
                                            }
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

                        val searchPlaceholderRes = when (searchScope) {
                            OnlineMusicSearchScope.TIKTOK_SOUND -> R.string.convert_music_search_hint_tiktok
                            OnlineMusicSearchScope.YOUTUBE_GENERAL -> R.string.convert_music_search_hint_yt_general
                            OnlineMusicSearchScope.YOUTUBE_MUSIC -> R.string.convert_music_search_hint
                        }

                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            OutlinedTextField(
                                value = searchQuery,
                                onValueChange = { searchQuery = it },
                                placeholder = { Text(stringResource(searchPlaceholderRes)) },
                                singleLine = true,
                                enabled = enabled && downloadingKey == null,
                                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                                keyboardActions = KeyboardActions(onSearch = { triggerSearch(null, null) }),
                                modifier = Modifier.weight(1f),
                            )
                            IconButton(
                                onClick = { triggerSearch(null, null) },
                                enabled = enabled && !isSearching && downloadingKey == null && searchQuery.isNotBlank(),
                            ) {
                                if (isSearching) {
                                    CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                                } else {
                                    Icon(Icons.Default.Search, contentDescription = null)
                                }
                            }
                        }

                        // Kartu hasil ekstraksi Sound TikTok langsung dari tautan
                        val ttMeta = tiktokSoundResult
                        if (ttMeta != null) {
                            val offlineTtMatch = savedItems.firstOrNull { item ->
                                val u = item.sourceUrl.orEmpty()
                                u.equals(ttMeta.sourceUrl, ignoreCase = true) ||
                                    (!ttMeta.soundId.isNullOrBlank() && u.contains(ttMeta.soundId, ignoreCase = true))
                            }
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.55f),
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Column(
                                    modifier = Modifier.padding(10.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    ) {
                                        if (!ttMeta.thumbnailUrl.isNullOrBlank()) {
                                            AsyncImage(
                                                model = ImageRequest.Builder(context)
                                                    .data(ttMeta.thumbnailUrl)
                                                    .crossfade(true)
                                                    .build(),
                                                contentDescription = null,
                                                contentScale = ContentScale.Crop,
                                                modifier = Modifier
                                                    .size(44.dp)
                                                    .clip(RoundedCornerShape(8.dp)),
                                            )
                                        } else {
                                            Box(
                                                modifier = Modifier.size(44.dp),
                                                contentAlignment = Alignment.Center,
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Default.MusicNote,
                                                    contentDescription = null,
                                                    tint = MaterialTheme.colorScheme.primary,
                                                )
                                            }
                                        }
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = ttMeta.title,
                                                style = MaterialTheme.typography.bodySmall,
                                                fontWeight = FontWeight.SemiBold,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                            val sub = buildList {
                                                add("TikTok Sound")
                                                if (ttMeta.artist.isNotBlank() && !ttMeta.artist.equals("TikTok", ignoreCase = true)) {
                                                    add(ttMeta.artist)
                                                }
                                                ttMeta.durationSec?.takeIf { it > 0 }?.let {
                                                    add(DownloadFormatUtils.formatDuration(it * 1000L))
                                                }
                                            }.joinToString(" · ")
                                            Text(
                                                text = sub,
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                        }
                                        PreviewStreamPlayButton(
                                            isPlaying = previewingKey == "tt:${ttMeta.sourceUrl}",
                                            isLoading = previewLoadingKey == "tt:${ttMeta.sourceUrl}",
                                            enabled = enabled && downloadingKey == null,
                                            onClick = {
                                                toggleListPreview(
                                                    itemKey = "tt:${ttMeta.sourceUrl}",
                                                    directUri = offlineTtMatch?.mediaUri ?: ttMeta.audioStreamUrl,
                                                    directHeaders = if (offlineTtMatch != null) {
                                                        emptyMap()
                                                    } else {
                                                        mapOf(
                                                            "Referer" to "https://www.tiktok.com/",
                                                            "User-Agent" to "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36",
                                                        )
                                                    },
                                                    resolveOnlineUrl = ttMeta.sourceUrl,
                                                    isTikTok = true,
                                                )
                                            },
                                        )
                                        FilledTonalButton(
                                            enabled = enabled && downloadingKey == null,
                                            onClick = {
                                                stopListPreview()
                                                pickerError = null
                                                if (offlineTtMatch != null) {
                                                    scope.launch {
                                                        val dur = QuickMediaConverter.probeAudioDurationMs(context, offlineTtMatch.mediaUri)
                                                        onAudioSelected(offlineTtMatch.copy(durationMs = dur))
                                                    }
                                                } else {
                                                    downloadingKey = ttMeta.sourceUrl
                                                    downloadProgress = 0.05f
                                                    scope.launch {
                                                        val dlRes = QuickMediaConverter.downloadTikTokAudioForConvert(
                                                            context = context,
                                                            meta = ttMeta,
                                                            onProgress = { p -> downloadProgress = p },
                                                        )
                                                        downloadingKey = null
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
                                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                                        ) {
                                            Icon(
                                                imageVector = if (offlineTtMatch != null) Icons.Default.CheckCircle else Icons.Default.Download,
                                                contentDescription = null,
                                                modifier = Modifier.size(15.dp),
                                            )
                                            Spacer(modifier = Modifier.width(4.dp))
                                            Text(
                                                text = stringResource(
                                                    if (offlineTtMatch != null) R.string.convert_music_use_offline
                                                    else R.string.convert_music_download_and_use
                                                ),
                                                style = MaterialTheme.typography.labelSmall,
                                            )
                                        }
                                    }

                                    val fullQuery = ttMeta.fullTrackQuery
                                    if (!fullQuery.isNullOrBlank()) {
                                        TextButton(
                                            enabled = enabled && downloadingKey == null && !isSearching,
                                            onClick = {
                                                searchQuery = fullQuery
                                                searchScope = OnlineMusicSearchScope.YOUTUBE_MUSIC
                                                triggerSearch(fullQuery, OnlineMusicSearchScope.YOUTUBE_MUSIC)
                                            },
                                            contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp),
                                        ) {
                                            Icon(Icons.Default.Search, null, Modifier.size(14.dp))
                                            Spacer(modifier = Modifier.width(4.dp))
                                            Text(
                                                text = stringResource(R.string.convert_music_tiktok_search_full, fullQuery),
                                                style = MaterialTheme.typography.labelSmall,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                        }
                                    }
                                }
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
                                    val trackPreviewKey = "yt:${track.videoId.ifBlank { track.watchUrl }}"
                                    PreviewStreamPlayButton(
                                        isPlaying = previewingKey == trackPreviewKey,
                                        isLoading = previewLoadingKey == trackPreviewKey,
                                        enabled = enabled && downloadingKey == null,
                                        onClick = {
                                            val watchUrl = track.watchUrl.ifBlank {
                                                "https://music.youtube.com/watch?v=${track.videoId}"
                                            }
                                            toggleListPreview(
                                                itemKey = trackPreviewKey,
                                                directUri = offlineMatch?.mediaUri,
                                                resolveOnlineUrl = watchUrl,
                                                isTikTok = false,
                                            )
                                        },
                                    )
                                    FilledTonalButton(
                                        enabled = enabled && downloadingKey == null,
                                        onClick = {
                                            stopListPreview()
                                            pickerError = null
                                            if (offlineMatch != null) {
                                                scope.launch {
                                                    val dur = QuickMediaConverter.probeAudioDurationMs(context, offlineMatch.mediaUri)
                                                    onAudioSelected(offlineMatch.copy(durationMs = dur))
                                                }
                                            } else {
                                                downloadingKey = track.videoId
                                                downloadProgress = 0.05f
                                                scope.launch {
                                                    val dlRes = QuickMediaConverter.downloadOnlineTrackForConvert(
                                                        context = context,
                                                        track = track,
                                                        onProgress = { p -> downloadProgress = p },
                                                    )
                                                    downloadingKey = null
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
                                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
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

                    MusicSourceTab.SMART_RADIO -> {
                        val validSelectedId = if (selectedSmartRadioCollectionId == "LIKED" ||
                            savedPlaylists.any { it.id == selectedSmartRadioCollectionId } ||
                            linkedLocalFolders.any { "folder:${it.id}" == selectedSmartRadioCollectionId }
                        ) {
                            selectedSmartRadioCollectionId
                        } else {
                            "LIKED"
                        }

                        LaunchedEffect(validSelectedId, linkedLocalFolders) {
                            if (validSelectedId.startsWith("folder:")) {
                                val folderId = validSelectedId.removePrefix("folder:")
                                val folder = linkedLocalFolders.firstOrNull { it.id == folderId }
                                if (folder != null) {
                                    val cached = scannedLocalFolderCache[folder.treeUri]
                                    if (cached != null) {
                                        activeLocalFolderTracks = cached
                                    } else {
                                        isScanningLocalFolder = true
                                        val scan = LocalMediaScanner.scanLocalAudioFolder(
                                            context = context,
                                            treeUri = Uri.parse(folder.treeUri),
                                        )
                                        scannedLocalFolderCache[folder.treeUri] = scan.items
                                        activeLocalFolderTracks = scan.items
                                        isScanningLocalFolder = false
                                    }
                                } else {
                                    activeLocalFolderTracks = emptyList()
                                }
                            }
                        }

                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            FilterChip(
                                selected = validSelectedId == "LIKED",
                                enabled = enabled && downloadingKey == null,
                                onClick = { selectedSmartRadioCollectionId = "LIKED" },
                                leadingIcon = { Icon(Icons.Default.Favorite, null, Modifier.size(14.dp)) },
                                label = {
                                    Text("${stringResource(R.string.convert_music_liked_chip)} (${likedSongs.size})")
                                },
                            )
                            savedPlaylists.forEach { pl ->
                                FilterChip(
                                    selected = validSelectedId == pl.id,
                                    enabled = enabled && downloadingKey == null,
                                    onClick = { selectedSmartRadioCollectionId = pl.id },
                                    leadingIcon = { Icon(Icons.Default.LibraryMusic, null, Modifier.size(14.dp)) },
                                    label = { Text("${pl.name} (${pl.items.size})") },
                                )
                            }
                            linkedLocalFolders.forEach { folder ->
                                val key = "folder:${folder.id}"
                                FilterChip(
                                    selected = validSelectedId == key,
                                    enabled = enabled && downloadingKey == null,
                                    onClick = { selectedSmartRadioCollectionId = key },
                                    leadingIcon = { Icon(Icons.Default.FolderOpen, null, Modifier.size(14.dp)) },
                                    label = { Text("${folder.displayName} (${folder.trackCount})") },
                                )
                            }
                        }

                        val rawTracks: List<AudioQueueItem> = when {
                            validSelectedId == "LIKED" -> likedSongs
                            validSelectedId.startsWith("folder:") -> activeLocalFolderTracks
                            else -> savedPlaylists.firstOrNull { it.id == validSelectedId }?.items.orEmpty()
                        }

                        if (isScanningLocalFolder && validSelectedId.startsWith("folder:")) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 12.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                CircularProgressIndicator(modifier = Modifier.size(22.dp), strokeWidth = 2.dp)
                            }
                        } else {
                        if (rawTracks.size > 6) {
                            OutlinedTextField(
                                value = smartRadioFilter,
                                onValueChange = { smartRadioFilter = it },
                                placeholder = { Text(stringResource(R.string.convert_music_filter_library_hint)) },
                                singleLine = true,
                                enabled = enabled && downloadingKey == null,
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }

                        val filteredTracks = remember(rawTracks, smartRadioFilter) {
                            val q = smartRadioFilter.trim()
                            if (q.isEmpty()) rawTracks else rawTracks.filter {
                                it.title.contains(q, ignoreCase = true) ||
                                    it.artist.contains(q, ignoreCase = true)
                            }
                        }

                        if (filteredTracks.isEmpty()) {
                            Text(
                                text = stringResource(R.string.convert_music_smart_radio_empty),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        } else {
                            filteredTracks.take(15).forEach { queueItem ->
                                val ytId = QuickMediaConverter.extractYouTubeVideoId(queueItem.sourceUrl)
                                val offlineMatch = if (queueItem.isLocalAvailable) {
                                    SavedAudioPickItem(
                                        mediaUri = queueItem.localUri!!,
                                        title = queueItem.displayTitle,
                                        durationMs = (queueItem.durationSec ?: 0) * 1000L,
                                        sourceUrl = queueItem.sourceUrl,
                                        thumbnailUri = queueItem.thumbnailUrl,
                                    )
                                } else {
                                    savedItems.firstOrNull { saved ->
                                        val sUrl = saved.sourceUrl.orEmpty()
                                        (ytId != null && sUrl.contains(ytId, ignoreCase = true)) ||
                                            (queueItem.sourceUrl.isNotBlank() && sUrl.equals(queueItem.sourceUrl, ignoreCase = true))
                                    }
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
                                        if (!queueItem.thumbnailUrl.isNullOrBlank()) {
                                            AsyncImage(
                                                model = ImageRequest.Builder(context)
                                                    .data(queueItem.thumbnailUrl)
                                                    .crossfade(true)
                                                    .build(),
                                                contentDescription = null,
                                                contentScale = ContentScale.Crop,
                                                modifier = Modifier
                                                    .size(42.dp)
                                                    .clip(RoundedCornerShape(8.dp)),
                                            )
                                        } else {
                                            Icon(
                                                imageVector = Icons.Default.Audiotrack,
                                                contentDescription = null,
                                                tint = MaterialTheme.colorScheme.primary,
                                                modifier = Modifier.size(28.dp),
                                            )
                                        }
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = queueItem.title,
                                                style = MaterialTheme.typography.bodySmall,
                                                fontWeight = FontWeight.SemiBold,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                            val sub = buildList {
                                                if (queueItem.artist.isNotBlank()) add(queueItem.artist)
                                                queueItem.durationSec?.takeIf { it > 0 }?.let {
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
                                        val radioPreviewKey = "sr:${queueItem.id}"
                                        PreviewStreamPlayButton(
                                            isPlaying = previewingKey == radioPreviewKey,
                                            isLoading = previewLoadingKey == radioPreviewKey,
                                            enabled = enabled && downloadingKey == null,
                                            onClick = {
                                                toggleListPreview(
                                                    itemKey = radioPreviewKey,
                                                    directUri = offlineMatch?.mediaUri,
                                                    resolveOnlineUrl = queueItem.sourceUrl,
                                                    isTikTok = QuickMediaConverter.extractFirstTikTokUrl(queueItem.sourceUrl) != null,
                                                )
                                            },
                                        )
                                        FilledTonalButton(
                                            enabled = enabled && downloadingKey == null,
                                            onClick = {
                                                stopListPreview()
                                                pickerError = null
                                                downloadingKey = queueItem.id
                                                downloadProgress = 0.05f
                                                scope.launch {
                                                    val res = if (offlineMatch != null && !queueItem.isLocalAvailable) {
                                                        val dur = QuickMediaConverter.probeAudioDurationMs(context, offlineMatch.mediaUri)
                                                        Result.success(offlineMatch.copy(durationMs = dur))
                                                    } else {
                                                        QuickMediaConverter.downloadAudioQueueItemForConvert(
                                                            context = context,
                                                            item = queueItem,
                                                            onProgress = { p -> downloadProgress = p },
                                                        )
                                                    }
                                                    downloadingKey = null
                                                    if (res.isSuccess) {
                                                        val picked = res.getOrThrow()
                                                        savedItems = listOf(picked) + savedItems.filterNot { it.mediaUri == picked.mediaUri }
                                                        onAudioSelected(picked)
                                                    } else {
                                                        pickerError = res.exceptionOrNull()?.localizedMessage
                                                            ?: LocaleHelper.getLocalizedContext(context)
                                                                .getString(R.string.convert_music_download_failed)
                                                    }
                                                }
                                            },
                                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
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
                            savedItems.take(12).forEach { item ->
                                Surface(
                                    shape = RoundedCornerShape(10.dp),
                                    color = MaterialTheme.colorScheme.surface.copy(alpha = 0.7f),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable(enabled = enabled) {
                                            stopListPreview()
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
                                        PreviewStreamPlayButton(
                                            isPlaying = previewingKey == "saved:${item.mediaUri}",
                                            isLoading = previewLoadingKey == "saved:${item.mediaUri}",
                                            enabled = enabled && downloadingKey == null,
                                            onClick = {
                                                toggleListPreview(
                                                    itemKey = "saved:${item.mediaUri}",
                                                    directUri = item.mediaUri,
                                                )
                                            },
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
    val clipDurMs = safeDurSec * 1000L
    val maxStartMs = (totalDurationMs - clipDurMs).coerceAtLeast(0L)
    val safeStartMs = startMs.coerceIn(0L, maxStartMs)

    LaunchedEffect(safeDurSec, durationSec) {
        if (safeDurSec != durationSec) {
            onDurationSecChanged(safeDurSec)
        }
    }
    LaunchedEffect(safeStartMs, startMs) {
        if (safeStartMs != startMs) {
            onStartMsChanged(safeStartMs)
        }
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

                if (maxClipSec > 3) {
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
                    TimePrecisionControlBar(
                        currentMs = clipDurMs,
                        minMs = 3_000L,
                        maxMs = maxClipSec * 1000L,
                        enabled = enabled,
                        dialogTitle = stringResource(R.string.convert_set_duration_title),
                        buttonPrefix = stringResource(R.string.convert_set_duration_short),
                        onValueMsChanged = { ms ->
                            onDurationSecChanged((ms / 1000L).toInt().coerceIn(3, maxClipSec))
                        },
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
                    TimePrecisionControlBar(
                        currentMs = safeStartMs,
                        minMs = 0L,
                        maxMs = maxStartMs,
                        enabled = enabled,
                        dialogTitle = stringResource(R.string.convert_jump_to_time_title),
                        buttonPrefix = stringResource(R.string.convert_jump_to_time_short),
                        onValueMsChanged = onStartMsChanged,
                    )
                }
            }
        }
    }
}

@Composable
private fun PreviewStreamPlayButton(
    isPlaying: Boolean,
    isLoading: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    Surface(
        onClick = { if (enabled) onClick() },
        shape = CircleShape,
        color = if (isPlaying) {
            MaterialTheme.colorScheme.primary
        } else {
            MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.85f)
        },
        modifier = Modifier.size(34.dp),
    ) {
        Box(contentAlignment = Alignment.Center) {
            when {
                isLoading -> CircularProgressIndicator(
                    modifier = Modifier.size(16.dp),
                    strokeWidth = 2.dp,
                    color = MaterialTheme.colorScheme.primary,
                )
                isPlaying -> Icon(
                    imageVector = Icons.Default.Pause,
                    contentDescription = stringResource(R.string.convert_music_preview_stop),
                    tint = MaterialTheme.colorScheme.onPrimary,
                    modifier = Modifier.size(18.dp),
                )
                else -> Icon(
                    imageVector = Icons.Default.PlayArrow,
                    contentDescription = stringResource(R.string.convert_music_preview_play),
                    tint = MaterialTheme.colorScheme.onSecondaryContainer,
                    modifier = Modifier.size(18.dp),
                )
            }
        }
    }
}
