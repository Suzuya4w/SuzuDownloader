package com.suzu.downloader.ui.components

import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.view.LayoutInflater
import android.view.ViewGroup
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.AddPhotoAlternate
import androidx.compose.material.icons.filled.Audiotrack
import androidx.compose.material.icons.filled.ChevronLeft
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Compress
import androidx.compose.material.icons.filled.ContentCut
import androidx.compose.material.icons.filled.Gif
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.LibraryMusic
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PauseCircle
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.SlowMotionVideo
import androidx.compose.material.icons.filled.ZoomIn
import androidx.compose.material.icons.filled.Transform
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.suzu.downloader.R
import com.suzu.downloader.downloader.CoverSharpenLevel
import com.suzu.downloader.downloader.DownloadFormatUtils
import com.suzu.downloader.downloader.LivePhotoTransitionPreset
import com.suzu.downloader.downloader.LivePhotoTransitionStyle
import com.suzu.downloader.downloader.MotionAudioMode
import com.suzu.downloader.downloader.MotionCoverSource
import com.suzu.downloader.downloader.MotionKeyPhotoPosition
import com.suzu.downloader.downloader.MotionPhotoMuxer
import com.suzu.downloader.downloader.QuickConvertAction
import com.suzu.downloader.downloader.QuickConvertMediaProbe
import com.suzu.downloader.downloader.QuickConvertOptions
import com.suzu.downloader.downloader.QuickConvertResult
import com.suzu.downloader.downloader.QuickMediaConverter
import com.suzu.downloader.downloader.SavedAudioPickItem
import com.suzu.downloader.downloader.SlideshowAspectMode
import com.suzu.downloader.downloader.SlideshowTransition
import com.suzu.downloader.downloader.VideoCompressPreset
import com.suzu.downloader.downloader.VideoTrimMode
import com.suzu.downloader.ui.util.LocaleHelper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.roundToInt
import kotlin.math.roundToLong

data class QuickConvertTarget(
    val mediaUri: String,
    val fileName: String,
    val isVideo: Boolean,
    val platform: String? = null,
    val sourceUrl: String? = null,
)

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun QuickConvertBottomSheet(
    target: QuickConvertTarget,
    onDismiss: () -> Unit,
    onConverted: (QuickConvertResult) -> Unit = {},
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    var probe by remember(target.mediaUri) { mutableStateOf<QuickConvertMediaProbe?>(null) }
    var selectedAction by remember(target.mediaUri) { mutableStateOf<QuickConvertAction?>(null) }
    var startMs by remember(target.mediaUri) { mutableLongStateOf(0L) }
    var livePreviewPosMs by remember(target.mediaUri) { mutableLongStateOf(0L) }
    var clipDurationSec by remember(target.mediaUri) { mutableIntStateOf(3) }
    var videoTrimStartMs by remember(target.mediaUri) { mutableLongStateOf(0L) }
    var videoTrimEndMs by remember(target.mediaUri) { mutableLongStateOf(0L) }
    var videoTrimMode by remember(target.mediaUri) { mutableStateOf(VideoTrimMode.FAST_LOSSLESS) }
    var videoCompressPreset by remember(target.mediaUri) { mutableStateOf(VideoCompressPreset.BALANCED_720P) }
    var stripVideoAudio by remember(target.mediaUri) { mutableStateOf(false) }
    var motionCoverSource by remember(target.mediaUri) { mutableStateOf(MotionCoverSource.AUTO_SHARPEST) }
    var coverSharpenLevel by remember(target.mediaUri) { mutableStateOf(CoverSharpenLevel.OFF) }
    var customGalleryCoverUri by remember(target.mediaUri) { mutableStateOf<String?>(null) }
    var customGalleryCoverPreview by remember(target.mediaUri) { mutableStateOf<Bitmap?>(null) }
    var enableLivePhotoTransition by remember(target.mediaUri) { mutableStateOf(true) }
    var liveTransitionStyle by remember(target.mediaUri) { mutableStateOf(LivePhotoTransitionStyle.CRISP_SETTLE) }
    var liveTransitionPreset by remember(target.mediaUri) { mutableStateOf(LivePhotoTransitionPreset.NORMAL) }
    var motionAudioMode by remember(target.mediaUri) { mutableStateOf(MotionAudioMode.ORIGINAL) }
    var motionKeyPhotoFraction by remember(target.mediaUri) { mutableFloatStateOf(1f) }
    var customCoverPreview by remember(target.mediaUri) { mutableStateOf<Bitmap?>(null) }
    var sharpenedVideoCoverPreview by remember(target.mediaUri) { mutableStateOf<Bitmap?>(null) }
    var sharpenedGalleryCoverPreview by remember(target.mediaUri) { mutableStateOf<Bitmap?>(null) }
    var showCoverPreviewDialog by remember(target.mediaUri) { mutableStateOf(false) }
    var gifTargetShortSide by remember(target.mediaUri) { mutableIntStateOf(480) }
    var gifTargetFps by remember(target.mediaUri) { mutableIntStateOf(15) }

    val frameScrubber = remember(target.mediaUri) {
        QuickMediaConverter.PersistentVideoFrameScrubber(context, target.mediaUri)
    }
    DisposableEffect(frameScrubber) {
        onDispose { frameScrubber.close() }
    }

    val pickCustomCoverLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        runCatching {
            context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        customGalleryCoverUri = uri.toString()
        motionCoverSource = MotionCoverSource.CUSTOM_GALLERY_IMAGE
    }

    LaunchedEffect(customGalleryCoverUri) {
        val uriStr = customGalleryCoverUri
        customGalleryCoverPreview = if (!uriStr.isNullOrBlank()) {
            QuickMediaConverter.decodeCustomCoverBitmap(context, uriStr, maxDim = 960)
        } else {
            null
        }
    }

    LaunchedEffect(customCoverPreview, coverSharpenLevel) {
        val raw = customCoverPreview
        sharpenedVideoCoverPreview = when {
            raw == null -> null
            coverSharpenLevel == CoverSharpenLevel.OFF -> raw
            else -> QuickMediaConverter.sharpenCoverBitmap(raw, coverSharpenLevel)
        }
    }

    LaunchedEffect(customGalleryCoverPreview, coverSharpenLevel) {
        val raw = customGalleryCoverPreview
        sharpenedGalleryCoverPreview = when {
            raw == null -> null
            coverSharpenLevel == CoverSharpenLevel.OFF -> raw
            else -> QuickMediaConverter.sharpenCoverBitmap(raw, coverSharpenLevel)
        }
    }
    var selectedAudio by remember(target.mediaUri) { mutableStateOf<SavedAudioPickItem?>(null) }
    var audioStartMs by remember(target.mediaUri) { mutableLongStateOf(0L) }
    var audioDurationSec by remember(target.mediaUri) { mutableIntStateOf(15) }
    var useFullAudio by remember(target.mediaUri) { mutableStateOf(false) }
    var audioTrimDurationSec by remember(target.mediaUri) { mutableIntStateOf(15) }
    var slideshowPhotoUris by remember(target.mediaUri) { mutableStateOf(listOf(target.mediaUri)) }
    var slideshowAspectMode by remember(target.mediaUri) { mutableStateOf(SlideshowAspectMode.AUTO) }
    var slideshowTransition by remember(target.mediaUri) { mutableStateOf(SlideshowTransition.CROSSFADE) }

    val addSlideshowPhotosLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments(),
    ) { uris ->
        if (uris.isEmpty()) return@rememberLauncherForActivityResult
        uris.forEach { uri ->
            runCatching {
                context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
        }
        val added = uris.map { it.toString() }
        slideshowPhotoUris = (slideshowPhotoUris + added).distinct().take(25)
    }

    var isConverting by remember { mutableStateOf(false) }
    var progress by remember { mutableFloatStateOf(0f) }
    var errorMsg by remember { mutableStateOf<String?>(null) }
    var activeJob by remember { mutableStateOf<Job?>(null) }

    DisposableEffect(Unit) {
        onDispose {
            activeJob?.cancel()
        }
    }

    LaunchedEffect(target.mediaUri) {
        val result = QuickMediaConverter.probeMedia(
            context = context,
            mediaUri = target.mediaUri,
            fileName = target.fileName,
            isVideoHint = target.isVideo,
        )
        probe = result
        if (result.isVideo && result.durationMs > 0L) {
            videoTrimStartMs = 0L
            videoTrimEndMs = result.durationMs
        }
        selectedAction = when {
            result.isVideo -> QuickConvertAction.VIDEO_TRIM
            result.isAudio -> QuickConvertAction.AUDIO_TRIM
            result.isMotionPhoto -> QuickConvertAction.MOTION_PHOTO_TO_MP4
            result.isImage -> QuickConvertAction.IMAGE_WITH_MUSIC_TO_MP4
            else -> null
        }
    }

    ModalBottomSheet(
        onDismissRequest = {
            if (!isConverting) onDismiss()
        },
        sheetState = sheetState,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // Header
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Icon(
                    imageVector = Icons.Default.Transform,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.convert_sheet_title),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        text = target.fileName,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            val currentProbe = probe
            if (currentProbe == null) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 28.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    CircularProgressIndicator(modifier = Modifier.size(28.dp))
                }
            } else if (!currentProbe.isVideo && !currentProbe.isImage && !currentProbe.isAudio) {
                Text(
                    text = stringResource(R.string.convert_unsupported_media),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(vertical = 12.dp),
                )
            } else {
                // Metadata pill
                val metaParts = buildList {
                    if (currentProbe.isVideo) {
                        add("Video")
                        if (currentProbe.durationMs > 0L) {
                            add(DownloadFormatUtils.formatDuration(currentProbe.durationMs))
                        }
                    } else if (currentProbe.isAudio) {
                        add("Audio")
                        if (currentProbe.durationMs > 0L) {
                            add(DownloadFormatUtils.formatDuration(currentProbe.durationMs))
                        }
                    } else if (currentProbe.isMotionPhoto) {
                        add(stringResource(R.string.convert_badge_motion_photo))
                    } else {
                        add(stringResource(R.string.convert_badge_image))
                    }
                    if (currentProbe.width > 0 && currentProbe.height > 0) {
                        add("${currentProbe.width}×${currentProbe.height}")
                    }
                    if (currentProbe.fileSizeBytes > 0L) {
                        add(DownloadFormatUtils.formatBytes(currentProbe.fileSizeBytes))
                    }
                }
                if (metaParts.isNotEmpty()) {
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.6f),
                    ) {
                        Text(
                            text = metaParts.joinToString(" · "),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                        )
                    }
                }

                // Live Preview Box (video segmen berulang saat trim Video/Motion/GIF, atau foto/Motion Photo)
                if (currentProbe.isVideo) {
                    val isVideoTrimAction = selectedAction == QuickConvertAction.VIDEO_TRIM
                    val isRangeMode = isVideoTrimAction ||
                        selectedAction == QuickConvertAction.VIDEO_TO_MOTION_PHOTO ||
                        selectedAction == QuickConvertAction.VIDEO_TO_GIF
                    val previewStartMs = when {
                        isVideoTrimAction -> videoTrimStartMs
                        isRangeMode -> startMs
                        else -> 0L
                    }
                    val previewClipDurMs = when {
                        isVideoTrimAction -> {
                            val resolvedEnd = if (videoTrimEndMs > videoTrimStartMs) {
                                videoTrimEndMs
                            } else {
                                currentProbe.durationMs
                            }
                            (resolvedEnd - videoTrimStartMs).coerceAtLeast(1_000L)
                        }
                        isRangeMode -> clipDurationSec * 1000L
                        else -> currentProbe.durationMs
                    }
                    val previewMuted = selectedAction == QuickConvertAction.VIDEO_TO_GIF ||
                        (selectedAction == QuickConvertAction.VIDEO_TO_MOTION_PHOTO &&
                            motionAudioMode != MotionAudioMode.ORIGINAL) ||
                        (stripVideoAudio && (isVideoTrimAction || selectedAction == QuickConvertAction.VIDEO_COMPRESS))
                    QuickConvertVideoPreviewBox(
                        mediaUri = target.mediaUri,
                        totalDurationMs = currentProbe.durationMs,
                        startMs = previewStartMs,
                        clipDurationMs = previewClipDurMs,
                        loopSegment = isRangeMode,
                        defaultMuted = previewMuted,
                        pausePreview = isConverting,
                        onPreviewPositionChanged = { pos -> livePreviewPosMs = pos },
                    )
                } else if (currentProbe.isImage) {
                    QuickConvertImagePreviewBox(
                        mediaUri = target.mediaUri,
                        slideshowUris = if (selectedAction == QuickConvertAction.IMAGE_WITH_MUSIC_TO_MP4) {
                            slideshowPhotoUris
                        } else {
                            emptyList()
                        },
                        isMotionPhoto = currentProbe.isMotionPhoto,
                        pausePreview = isConverting,
                    )
                }

                // Opsi konversi sesuai tipe media
                if (currentProbe.isVideo) {
                    ConvertOptionCard(
                        title = stringResource(R.string.convert_video_trim_title),
                        subtitle = stringResource(R.string.convert_video_trim_desc),
                        icon = Icons.Default.ContentCut,
                        selected = selectedAction == QuickConvertAction.VIDEO_TRIM,
                        enabled = !isConverting,
                        onClick = {
                            selectedAction = QuickConvertAction.VIDEO_TRIM
                            if (videoTrimEndMs <= videoTrimStartMs && currentProbe.durationMs > 0L) {
                                videoTrimStartMs = 0L
                                videoTrimEndMs = currentProbe.durationMs
                            }
                            errorMsg = null
                        },
                    )
                    ConvertOptionCard(
                        title = stringResource(R.string.convert_video_compress_title),
                        subtitle = stringResource(R.string.convert_video_compress_desc),
                        icon = Icons.Default.Compress,
                        selected = selectedAction == QuickConvertAction.VIDEO_COMPRESS,
                        enabled = !isConverting,
                        onClick = {
                            selectedAction = QuickConvertAction.VIDEO_COMPRESS
                            errorMsg = null
                        },
                    )
                    ConvertOptionCard(
                        title = stringResource(R.string.convert_video_to_motion_title),
                        subtitle = stringResource(R.string.convert_video_to_motion_desc),
                        icon = Icons.Default.SlowMotionVideo,
                        selected = selectedAction == QuickConvertAction.VIDEO_TO_MOTION_PHOTO,
                        enabled = !isConverting,
                        onClick = {
                            selectedAction = QuickConvertAction.VIDEO_TO_MOTION_PHOTO
                            clipDurationSec = clipDurationSec.coerceIn(2, 60)
                            errorMsg = null
                        },
                    )
                    ConvertOptionCard(
                        title = stringResource(R.string.convert_video_to_gif_title),
                        subtitle = stringResource(R.string.convert_video_to_gif_desc),
                        icon = Icons.Default.Gif,
                        selected = selectedAction == QuickConvertAction.VIDEO_TO_GIF,
                        enabled = !isConverting,
                        onClick = {
                            selectedAction = QuickConvertAction.VIDEO_TO_GIF
                            clipDurationSec = clipDurationSec.coerceIn(2, 10)
                            errorMsg = null
                        },
                    )
                    ConvertOptionCard(
                        title = stringResource(R.string.convert_video_to_audio_title),
                        subtitle = stringResource(R.string.convert_video_to_audio_desc),
                        icon = Icons.Default.Audiotrack,
                        selected = selectedAction == QuickConvertAction.VIDEO_TO_AUDIO,
                        enabled = !isConverting,
                        onClick = {
                            selectedAction = QuickConvertAction.VIDEO_TO_AUDIO
                            errorMsg = null
                        },
                    )

                    if (selectedAction == QuickConvertAction.VIDEO_TRIM) {
                        QuickConvertVideoTrimPanel(
                            totalDurationMs = currentProbe.durationMs,
                            trimStartMs = videoTrimStartMs,
                            trimEndMs = if (videoTrimEndMs > 0L) videoTrimEndMs else currentProbe.durationMs,
                            livePreviewPosMs = livePreviewPosMs,
                            trimMode = videoTrimMode,
                            stripAudio = stripVideoAudio,
                            enabled = !isConverting,
                            onRangeChanged = { s, e ->
                                videoTrimStartMs = s
                                videoTrimEndMs = e
                            },
                            onTrimModeChanged = { videoTrimMode = it },
                            onStripAudioChanged = { stripVideoAudio = it },
                        )
                    }

                    if (selectedAction == QuickConvertAction.VIDEO_COMPRESS) {
                        QuickConvertVideoCompressPanel(
                            probe = currentProbe,
                            selectedPreset = videoCompressPreset,
                            stripAudio = stripVideoAudio,
                            enabled = !isConverting,
                            onPresetChanged = { videoCompressPreset = it },
                            onStripAudioChanged = { stripVideoAudio = it },
                        )
                    }

                    // Pengaturan potong durasi untuk Motion Photo & GIF
                    val needsClipRange = selectedAction == QuickConvertAction.VIDEO_TO_MOTION_PHOTO ||
                        selectedAction == QuickConvertAction.VIDEO_TO_GIF
                    if (needsClipRange) {
                        val isGif = selectedAction == QuickConvertAction.VIDEO_TO_GIF
                        val totalDurMs = currentProbe.durationMs
                        val capSec = if (isGif) 10 else 60
                        val maxAllowedSec = if (totalDurMs > 0L) {
                            ((totalDurMs + 500L) / 1000L).toInt().coerceIn(2, capSec)
                        } else {
                            capSec
                        }
                        val effectiveClipDurSec = clipDurationSec.coerceIn(2, maxAllowedSec)
                        val maxStartMs = (totalDurMs - effectiveClipDurSec * 1000L).coerceAtLeast(0L)
                        LaunchedEffect(maxAllowedSec, maxStartMs) {
                            if (clipDurationSec > maxAllowedSec) clipDurationSec = maxAllowedSec
                            if (clipDurationSec < 2) clipDurationSec = 2
                            if (startMs > maxStartMs) startMs = maxStartMs
                        }

                        val durationChoices = if (isGif) listOf(2, 4, 6, 8) else listOf(3, 5, 10, 15, 30)
                        val maxFullMotionSec = if (!isGif && totalDurMs in 2_000L..60_000L) {
                            ((totalDurMs + 500L) / 1000L).toInt().coerceIn(2, 60)
                        } else null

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
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    durationChoices.forEach { sec ->
                                        val fits = totalDurMs <= 0L || totalDurMs >= (sec * 1000L - 800L)
                                        if (fits || sec == durationChoices.first()) {
                                            FilterChip(
                                                selected = clipDurationSec == sec,
                                                enabled = !isConverting,
                                                onClick = { clipDurationSec = sec.coerceAtMost(maxAllowedSec) },
                                                label = { Text("${sec}s") },
                                            )
                                        }
                                    }
                                    if (maxFullMotionSec != null && maxFullMotionSec !in durationChoices) {
                                        FilterChip(
                                            selected = clipDurationSec == maxFullMotionSec,
                                            enabled = !isConverting,
                                            onClick = {
                                                clipDurationSec = maxFullMotionSec
                                                startMs = 0L
                                            },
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

                                if (maxAllowedSec > 2) {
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
                                            text = DownloadFormatUtils.formatDuration(clipDurationSec * 1000L),
                                            style = MaterialTheme.typography.labelMedium,
                                            color = MaterialTheme.colorScheme.primary,
                                            fontWeight = FontWeight.SemiBold,
                                        )
                                    }
                                    Slider(
                                        value = clipDurationSec.toFloat(),
                                        onValueChange = { clipDurationSec = it.roundToInt().coerceIn(2, maxAllowedSec) },
                                        valueRange = 2f..maxAllowedSec.toFloat(),
                                        enabled = !isConverting,
                                    )
                                    TimePrecisionControlBar(
                                        currentMs = clipDurationSec * 1000L,
                                        minMs = 2_000L,
                                        maxMs = maxAllowedSec * 1000L,
                                        enabled = !isConverting,
                                        dialogTitle = stringResource(R.string.convert_set_duration_title),
                                        buttonPrefix = stringResource(R.string.convert_set_duration_short),
                                        onValueMsChanged = { ms ->
                                            clipDurationSec = (ms / 1000L).toInt().coerceIn(2, maxAllowedSec)
                                        },
                                    )
                                }

                                if (totalDurMs > clipDurationSec * 1000L + 500L) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                    ) {
                                        Text(
                                            text = stringResource(R.string.convert_clip_start_label),
                                            style = MaterialTheme.typography.labelMedium,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                        Text(
                                            text = "${DownloadFormatUtils.formatDuration(startMs)} – ${
                                                DownloadFormatUtils.formatDuration(
                                                    minOf(totalDurMs, startMs + clipDurationSec * 1000L)
                                                )
                                            }",
                                            style = MaterialTheme.typography.labelMedium,
                                            color = MaterialTheme.colorScheme.primary,
                                            fontWeight = FontWeight.SemiBold,
                                        )
                                    }
                                    Slider(
                                        value = startMs.toFloat(),
                                        onValueChange = { startMs = it.roundToLong() },
                                        valueRange = 0f..maxStartMs.toFloat().coerceAtLeast(1f),
                                        enabled = !isConverting,
                                    )
                                    TimePrecisionControlBar(
                                        currentMs = startMs,
                                        minMs = 0L,
                                        maxMs = maxStartMs,
                                        enabled = !isConverting,
                                        dialogTitle = stringResource(R.string.convert_jump_to_time_title),
                                        buttonPrefix = stringResource(R.string.convert_jump_to_time_short),
                                        stepSmallMs = 100L,
                                        stepLargeMs = 500L,
                                        showSubSecond = true,
                                        onValueMsChanged = { ms -> startMs = ms.coerceIn(0L, maxStartMs) },
                                    )
                                    OutlinedButton(
                                        onClick = {
                                            startMs = livePreviewPosMs.coerceIn(0L, maxStartMs)
                                        },
                                        enabled = !isConverting,
                                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                                        modifier = Modifier.fillMaxWidth(),
                                    ) {
                                        Text(
                                            text = stringResource(
                                                R.string.convert_use_preview_start_pos,
                                                String.format(java.util.Locale.US, "%.1fs", livePreviewPosMs / 1000.0),
                                            ),
                                            style = MaterialTheme.typography.labelMedium,
                                        )
                                    }
                                }

                                if (!isGif) {
                                    val clipSpanMs = if (totalDurMs > 0L) {
                                        minOf(clipDurationSec * 1000L, (totalDurMs - startMs).coerceAtLeast(500L))
                                    } else {
                                        clipDurationSec * 1000L
                                    }
                                    val customCoverOffsetMs = (motionKeyPhotoFraction.coerceIn(0f, 1f) * clipSpanMs).roundToLong()

                                    // Live micro-scrubbing tanpa debounce blocking: pakai conflate() + PersistentVideoFrameScrubber
                                    // sehingga geser mikro langsung menampilkan frame real-time (~15-30 ms per frame)!
                                    LaunchedEffect(target.mediaUri, motionCoverSource, showCoverPreviewDialog) {
                                        if (motionCoverSource != MotionCoverSource.VIDEO_FRAME) return@LaunchedEffect
                                        val targetDim = if (showCoverPreviewDialog) 760 else 320
                                        snapshotFlow {
                                            val span = if (totalDurMs > 0L) {
                                                minOf(clipDurationSec * 1000L, (totalDurMs - startMs).coerceAtLeast(500L))
                                            } else {
                                                clipDurationSec * 1000L
                                            }
                                            startMs + (motionKeyPhotoFraction.coerceIn(0f, 1f) * span).roundToLong()
                                        }
                                            .conflate()
                                            .collect { absTimeMs ->
                                                val bmp = frameScrubber.extractFrame(absTimeMs, maxDim = targetDim)
                                                if (bmp != null) {
                                                    customCoverPreview = bmp
                                                }
                                            }
                                    }

                                    Text(
                                        text = stringResource(R.string.convert_motion_cover_source_title),
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = FontWeight.Medium,
                                    )
                                    FlowRow(
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        FilterChip(
                                            selected = motionCoverSource == MotionCoverSource.AUTO_SHARPEST,
                                            enabled = !isConverting,
                                            onClick = { motionCoverSource = MotionCoverSource.AUTO_SHARPEST },
                                            label = { Text(stringResource(R.string.convert_motion_cover_auto_sharp)) },
                                        )
                                        FilterChip(
                                            selected = motionCoverSource == MotionCoverSource.VIDEO_FRAME,
                                            enabled = !isConverting,
                                            onClick = { motionCoverSource = MotionCoverSource.VIDEO_FRAME },
                                            label = { Text(stringResource(R.string.convert_motion_cover_pick_frame)) },
                                        )
                                        FilterChip(
                                            selected = motionCoverSource == MotionCoverSource.CUSTOM_GALLERY_IMAGE,
                                            enabled = !isConverting,
                                            onClick = {
                                                if (customGalleryCoverUri == null) {
                                                    pickCustomCoverLauncher.launch(arrayOf("image/*"))
                                                } else {
                                                    motionCoverSource = MotionCoverSource.CUSTOM_GALLERY_IMAGE
                                                }
                                            },
                                            label = { Text(stringResource(R.string.convert_motion_cover_gallery)) },
                                        )
                                    }
                                    if (motionCoverSource == MotionCoverSource.AUTO_SHARPEST) {
                                        Text(
                                            text = stringResource(R.string.convert_motion_cover_auto_sharp_desc),
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }

                                    AnimatedVisibility(visible = motionCoverSource == MotionCoverSource.CUSTOM_GALLERY_IMAGE) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                                        ) {
                                            Surface(
                                                shape = RoundedCornerShape(10.dp),
                                                color = Color.Black,
                                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.6f)),
                                                modifier = Modifier
                                                    .size(76.dp)
                                                    .clickable(enabled = customGalleryCoverPreview != null) {
                                                        showCoverPreviewDialog = true
                                                    },
                                            ) {
                                                Box(contentAlignment = Alignment.Center) {
                                                    val gBmp = sharpenedGalleryCoverPreview ?: customGalleryCoverPreview
                                                    if (gBmp != null) {
                                                        Image(
                                                            bitmap = gBmp.asImageBitmap(),
                                                            contentDescription = null,
                                                            contentScale = ContentScale.Crop,
                                                            modifier = Modifier.fillMaxSize(),
                                                        )
                                                        Surface(
                                                            shape = CircleShape,
                                                            color = Color.Black.copy(alpha = 0.6f),
                                                            modifier = Modifier
                                                                .align(Alignment.BottomEnd)
                                                                .padding(4.dp),
                                                        ) {
                                                            Icon(
                                                                imageVector = Icons.Default.ZoomIn,
                                                                contentDescription = null,
                                                                tint = Color.White,
                                                                modifier = Modifier
                                                                    .padding(3.dp)
                                                                    .size(14.dp),
                                                            )
                                                        }
                                                    } else {
                                                        Icon(
                                                            imageVector = Icons.Default.Image,
                                                            contentDescription = null,
                                                            tint = Color.White.copy(alpha = 0.6f),
                                                            modifier = Modifier.size(26.dp),
                                                        )
                                                    }
                                                }
                                            }
                                            Column(
                                                modifier = Modifier.weight(1f),
                                                verticalArrangement = Arrangement.spacedBy(6.dp),
                                            ) {
                                                Text(
                                                    text = stringResource(R.string.convert_motion_cover_gallery_desc),
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                )
                                                OutlinedButton(
                                                    onClick = { pickCustomCoverLauncher.launch(arrayOf("image/*")) },
                                                    enabled = !isConverting,
                                                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                                                ) {
                                                    Text(
                                                        text = stringResource(
                                                            if (customGalleryCoverUri == null) R.string.convert_motion_cover_pick_image_btn
                                                            else R.string.convert_motion_cover_change_image_btn
                                                        ),
                                                        style = MaterialTheme.typography.labelMedium,
                                                    )
                                                }
                                            }
                                        }
                                    }

                                    AnimatedVisibility(visible = motionCoverSource == MotionCoverSource.VIDEO_FRAME) {
                                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                            FlowRow(
                                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                            ) {
                                                FilterChip(
                                                    selected = motionKeyPhotoFraction <= 0.02f,
                                                    enabled = !isConverting,
                                                    onClick = { motionKeyPhotoFraction = 0f },
                                                    label = { Text(stringResource(R.string.convert_motion_key_start)) },
                                                )
                                                FilterChip(
                                                    selected = kotlin.math.abs(motionKeyPhotoFraction - 0.5f) <= 0.03f,
                                                    enabled = !isConverting,
                                                    onClick = { motionKeyPhotoFraction = 0.5f },
                                                    label = { Text(stringResource(R.string.convert_motion_key_middle)) },
                                                )
                                                FilterChip(
                                                    selected = motionKeyPhotoFraction >= 0.98f,
                                                    enabled = !isConverting,
                                                    onClick = { motionKeyPhotoFraction = 1f },
                                                    label = { Text(stringResource(R.string.convert_motion_key_end)) },
                                                )
                                                FilterChip(
                                                    selected = false,
                                                    enabled = !isConverting && clipSpanMs > 0L,
                                                    onClick = {
                                                        val offsetInClip = (livePreviewPosMs - startMs).coerceIn(0L, clipSpanMs)
                                                        motionKeyPhotoFraction = (offsetInClip.toFloat() / clipSpanMs.toFloat()).coerceIn(0f, 1f)
                                                    },
                                                    label = { Text(stringResource(R.string.convert_motion_key_capture_preview)) },
                                                )
                                            }
                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                            ) {
                                                Surface(
                                                    shape = RoundedCornerShape(10.dp),
                                                    color = Color.Black,
                                                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.6f)),
                                                    modifier = Modifier
                                                        .size(76.dp)
                                                        .clickable(enabled = customCoverPreview != null) {
                                                            showCoverPreviewDialog = true
                                                        },
                                                ) {
                                                    Box(contentAlignment = Alignment.Center) {
                                                        val previewBmp = sharpenedVideoCoverPreview ?: customCoverPreview
                                                        if (previewBmp != null) {
                                                            Image(
                                                                bitmap = previewBmp.asImageBitmap(),
                                                                contentDescription = stringResource(R.string.convert_motion_cover_zoom_hint),
                                                                contentScale = ContentScale.Crop,
                                                                modifier = Modifier.fillMaxSize(),
                                                            )
                                                            Surface(
                                                                shape = CircleShape,
                                                                color = Color.Black.copy(alpha = 0.6f),
                                                                modifier = Modifier
                                                                    .align(Alignment.BottomEnd)
                                                                    .padding(4.dp),
                                                            ) {
                                                                Icon(
                                                                    imageVector = Icons.Default.ZoomIn,
                                                                    contentDescription = null,
                                                                    tint = Color.White,
                                                                    modifier = Modifier
                                                                        .padding(3.dp)
                                                                        .size(14.dp),
                                                                )
                                                            }
                                                        } else {
                                                            Icon(
                                                                imageVector = Icons.Default.Image,
                                                                contentDescription = null,
                                                                tint = Color.White.copy(alpha = 0.6f),
                                                                modifier = Modifier.size(26.dp),
                                                            )
                                                        }
                                                    }
                                                }
                                                Column(modifier = Modifier.weight(1f)) {
                                                    Row(
                                                        modifier = Modifier.fillMaxWidth(),
                                                        horizontalArrangement = Arrangement.SpaceBetween,
                                                    ) {
                                                        Text(
                                                            text = stringResource(R.string.convert_motion_key_custom_frame),
                                                            style = MaterialTheme.typography.labelMedium,
                                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                        )
                                                        Text(
                                                            text = String.format(
                                                                java.util.Locale.US,
                                                                "%.2fs",
                                                                customCoverOffsetMs / 1000.0,
                                                            ),
                                                            style = MaterialTheme.typography.labelMedium,
                                                            color = MaterialTheme.colorScheme.primary,
                                                            fontWeight = FontWeight.SemiBold,
                                                        )
                                                    }
                                                    Slider(
                                                        value = motionKeyPhotoFraction,
                                                        onValueChange = { motionKeyPhotoFraction = it.coerceIn(0f, 1f) },
                                                        valueRange = 0f..1f,
                                                        enabled = !isConverting,
                                                    )
                                                    Text(
                                                        text = stringResource(R.string.convert_motion_cover_zoom_hint),
                                                        style = MaterialTheme.typography.labelSmall,
                                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                    )
                                                }
                                            }
                                            // Tombol geser mikro per-frame (~33 ms) & sub-detik
                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                            ) {
                                                listOf(
                                                    -100L to "-0.1s",
                                                    -33L to "-1f",
                                                    33L to "+1f",
                                                    100L to "+0.1s",
                                                ).forEach { (deltaMs, lbl) ->
                                                    OutlinedButton(
                                                        onClick = {
                                                            val nextMs = (customCoverOffsetMs + deltaMs).coerceIn(0L, clipSpanMs)
                                                            motionKeyPhotoFraction = if (clipSpanMs > 0L) {
                                                                (nextMs.toFloat() / clipSpanMs.toFloat()).coerceIn(0f, 1f)
                                                            } else 0f
                                                        },
                                                        enabled = !isConverting && clipSpanMs > 0L,
                                                        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 4.dp),
                                                        modifier = Modifier.weight(1f),
                                                    ) {
                                                        Text(lbl, style = MaterialTheme.typography.labelSmall, maxLines = 1)
                                                    }
                                                }
                                            }
                                            TimePrecisionControlBar(
                                                currentMs = customCoverOffsetMs,
                                                minMs = 0L,
                                                maxMs = clipSpanMs,
                                                enabled = !isConverting,
                                                dialogTitle = stringResource(R.string.convert_jump_cover_title),
                                                buttonPrefix = stringResource(R.string.convert_jump_to_time_short),
                                                stepSmallMs = 100L,
                                                stepLargeMs = 500L,
                                                showSubSecond = true,
                                                onValueMsChanged = { ms ->
                                                    motionKeyPhotoFraction = if (clipSpanMs > 0L) {
                                                        (ms.toFloat() / clipSpanMs.toFloat()).coerceIn(0f, 1f)
                                                    } else 0f
                                                },
                                            )
                                        }
                                    }

                                    // Opsi Pertajam Foto Sampul (Adaptive Unsharp Mask — berlaku pada cover.jpg & target akhir MP4)
                                    Text(
                                        text = stringResource(R.string.convert_motion_cover_sharpen_label),
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                    FlowRow(
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        val sharpenOptions = listOf(
                                            CoverSharpenLevel.OFF to R.string.convert_motion_sharpen_off,
                                            CoverSharpenLevel.LIGHT to R.string.convert_motion_sharpen_light,
                                            CoverSharpenLevel.MEDIUM to R.string.convert_motion_sharpen_medium,
                                            CoverSharpenLevel.STRONG to R.string.convert_motion_sharpen_strong,
                                        )
                                        sharpenOptions.forEach { (lvl, labelRes) ->
                                            FilterChip(
                                                selected = coverSharpenLevel == lvl,
                                                enabled = !isConverting,
                                                onClick = { coverSharpenLevel = lvl },
                                                label = { Text(stringResource(labelRes)) },
                                            )
                                        }
                                    }

                                    // Lightbox Preview Besar untuk memeriksa ketajaman foto sampul & geser mikro live
                                    if (showCoverPreviewDialog) {
                                        val isVideoFrameMode = motionCoverSource == MotionCoverSource.VIDEO_FRAME
                                        val activePreviewBmp = if (isVideoFrameMode) {
                                            sharpenedVideoCoverPreview ?: customCoverPreview
                                        } else {
                                            sharpenedGalleryCoverPreview ?: customGalleryCoverPreview
                                        }
                                        Dialog(
                                            onDismissRequest = { showCoverPreviewDialog = false },
                                            properties = DialogProperties(usePlatformDefaultWidth = false),
                                        ) {
                                            Surface(
                                                shape = RoundedCornerShape(18.dp),
                                                color = MaterialTheme.colorScheme.surface,
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .padding(horizontal = 16.dp),
                                            ) {
                                                Column(
                                                    modifier = Modifier.padding(16.dp),
                                                    verticalArrangement = Arrangement.spacedBy(10.dp),
                                                ) {
                                                    Row(
                                                        modifier = Modifier.fillMaxWidth(),
                                                        verticalAlignment = Alignment.CenterVertically,
                                                        horizontalArrangement = Arrangement.SpaceBetween,
                                                    ) {
                                                        Text(
                                                            text = if (isVideoFrameMode) {
                                                                "${stringResource(R.string.convert_motion_cover_lightbox_title)} · ${
                                                                    String.format(java.util.Locale.US, "%.2fs", customCoverOffsetMs / 1000.0)
                                                                }"
                                                            } else {
                                                                stringResource(R.string.convert_motion_cover_lightbox_title)
                                                            },
                                                            style = MaterialTheme.typography.titleSmall,
                                                            fontWeight = FontWeight.Bold,
                                                        )
                                                        IconButton(onClick = { showCoverPreviewDialog = false }) {
                                                            Icon(Icons.Default.Close, contentDescription = stringResource(R.string.close))
                                                        }
                                                    }
                                                    Box(
                                                        modifier = Modifier
                                                            .fillMaxWidth()
                                                            .height(340.dp)
                                                            .clip(RoundedCornerShape(12.dp))
                                                            .background(Color.Black),
                                                        contentAlignment = Alignment.Center,
                                                    ) {
                                                        if (activePreviewBmp != null) {
                                                            Image(
                                                                bitmap = activePreviewBmp.asImageBitmap(),
                                                                contentDescription = null,
                                                                contentScale = ContentScale.Fit,
                                                                modifier = Modifier.fillMaxSize(),
                                                            )
                                                        } else {
                                                            CircularProgressIndicator(modifier = Modifier.size(28.dp))
                                                        }
                                                    }
                                                    if (isVideoFrameMode) {
                                                        Slider(
                                                            value = motionKeyPhotoFraction,
                                                            onValueChange = { motionKeyPhotoFraction = it.coerceIn(0f, 1f) },
                                                            valueRange = 0f..1f,
                                                        )
                                                        Row(
                                                            modifier = Modifier.fillMaxWidth(),
                                                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                                                        ) {
                                                            listOf(
                                                                -500L to "-0.5s",
                                                                -100L to "-0.1s",
                                                                -33L to "-1f",
                                                                33L to "+1f",
                                                                100L to "+0.1s",
                                                                500L to "+0.5s",
                                                            ).forEach { (deltaMs, lbl) ->
                                                                OutlinedButton(
                                                                    onClick = {
                                                                        val nextMs = (customCoverOffsetMs + deltaMs).coerceIn(0L, clipSpanMs)
                                                                        motionKeyPhotoFraction = if (clipSpanMs > 0L) {
                                                                            (nextMs.toFloat() / clipSpanMs.toFloat()).coerceIn(0f, 1f)
                                                                        } else 0f
                                                                    },
                                                                    contentPadding = PaddingValues(horizontal = 4.dp, vertical = 4.dp),
                                                                    modifier = Modifier.weight(1f),
                                                                ) {
                                                                    Text(lbl, fontSize = 11.sp, maxLines = 1)
                                                                }
                                                            }
                                                        }
                                                    }
                                                    FlowRow(
                                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                                    ) {
                                                        listOf(
                                                            CoverSharpenLevel.OFF to R.string.convert_motion_sharpen_off,
                                                            CoverSharpenLevel.LIGHT to R.string.convert_motion_sharpen_light,
                                                            CoverSharpenLevel.MEDIUM to R.string.convert_motion_sharpen_medium,
                                                            CoverSharpenLevel.STRONG to R.string.convert_motion_sharpen_strong,
                                                        ).forEach { (lvl, labelRes) ->
                                                            FilterChip(
                                                                selected = coverSharpenLevel == lvl,
                                                                onClick = { coverSharpenLevel = lvl },
                                                                label = { Text(stringResource(labelRes), fontSize = 11.sp) },
                                                            )
                                                        }
                                                    }
                                                    Button(
                                                        onClick = { showCoverPreviewDialog = false },
                                                        modifier = Modifier.fillMaxWidth(),
                                                    ) {
                                                        Text(stringResource(R.string.convert_motion_cover_lightbox_done))
                                                    }
                                                }
                                            }
                                        }
                                    }

                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                                    ) {
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = stringResource(R.string.convert_motion_live_transition_title),
                                                style = MaterialTheme.typography.labelLarge,
                                                fontWeight = FontWeight.Medium,
                                            )
                                            Text(
                                                text = stringResource(R.string.convert_motion_live_transition_desc),
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            )
                                        }
                                        Switch(
                                            checked = enableLivePhotoTransition,
                                            enabled = !isConverting,
                                            onCheckedChange = { enableLivePhotoTransition = it },
                                        )
                                    }
                                    AnimatedVisibility(visible = enableLivePhotoTransition) {
                                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                            Text(
                                                text = stringResource(R.string.convert_motion_live_style_label),
                                                style = MaterialTheme.typography.labelMedium,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            )
                                            FlowRow(
                                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                            ) {
                                                val styleOptions = listOf(
                                                    LivePhotoTransitionStyle.CRISP_SETTLE to R.string.convert_motion_style_crisp,
                                                    LivePhotoTransitionStyle.SHUTTER_FLASH to R.string.convert_motion_style_shutter,
                                                    LivePhotoTransitionStyle.ZOOM_SNAP to R.string.convert_motion_style_zoom,
                                                    LivePhotoTransitionStyle.SOFT_FOCUS to R.string.convert_motion_style_soft_blur,
                                                )
                                                styleOptions.forEach { (style, labelRes) ->
                                                    FilterChip(
                                                        selected = liveTransitionStyle == style,
                                                        enabled = !isConverting,
                                                        onClick = { liveTransitionStyle = style },
                                                        label = { Text(stringResource(labelRes)) },
                                                    )
                                                }
                                            }
                                            Text(
                                                text = stringResource(R.string.convert_motion_live_duration_label),
                                                style = MaterialTheme.typography.labelMedium,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            )
                                            FlowRow(
                                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                            ) {
                                                val speedPresets = listOf(
                                                    LivePhotoTransitionPreset.FAST to R.string.convert_motion_live_speed_fast,
                                                    LivePhotoTransitionPreset.NORMAL to R.string.convert_motion_live_speed_normal,
                                                    LivePhotoTransitionPreset.CINEMATIC to R.string.convert_motion_live_speed_cinematic,
                                                    LivePhotoTransitionPreset.EXTRA_SLOW to R.string.convert_motion_live_speed_extra_slow,
                                                )
                                                speedPresets.forEach { (preset, labelRes) ->
                                                    FilterChip(
                                                        selected = liveTransitionPreset == preset,
                                                        enabled = !isConverting,
                                                        onClick = { liveTransitionPreset = preset },
                                                        label = { Text(stringResource(labelRes)) },
                                                    )
                                                }
                                            }
                                        }
                                    }

                                    Text(
                                        text = "Audio Motion Photo",
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = FontWeight.Medium,
                                        modifier = Modifier.padding(top = 4.dp),
                                    )
                                    FlowRow(
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        FilterChip(
                                            selected = motionAudioMode == MotionAudioMode.ORIGINAL,
                                            enabled = !isConverting,
                                            onClick = {
                                                motionAudioMode = MotionAudioMode.ORIGINAL
                                                errorMsg = null
                                            },
                                            label = { Text("Audio Asli") },
                                        )
                                        FilterChip(
                                            selected = motionAudioMode == MotionAudioMode.MUTE,
                                            enabled = !isConverting,
                                            onClick = {
                                                motionAudioMode = MotionAudioMode.MUTE
                                                errorMsg = null
                                            },
                                            label = { Text("Bisukan") },
                                        )
                                        FilterChip(
                                            selected = motionAudioMode == MotionAudioMode.CUSTOM_MUSIC,
                                            enabled = !isConverting,
                                            onClick = {
                                                motionAudioMode = MotionAudioMode.CUSTOM_MUSIC
                                                errorMsg = null
                                            },
                                            label = { Text("Musik Kustom") },
                                        )
                                    }
                                    if (motionAudioMode == MotionAudioMode.ORIGINAL && currentProbe.hasAudio == false) {
                                        Text(
                                            text = "Video sumber tidak memiliki trek audio; hasil akan bisu kecuali Anda memilih Musik Kustom.",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                    AnimatedVisibility(visible = motionAudioMode == MotionAudioMode.CUSTOM_MUSIC) {
                                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                            Text(
                                                text = "Durasi lagu otomatis mengikuti durasi gerak klip (${effectiveClipDurSec}s).",
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            )
                                            QuickConvertPhotoMusicPanel(
                                                selectedAudio = selectedAudio,
                                                audioStartMs = audioStartMs,
                                                audioDurationSec = effectiveClipDurSec,
                                                useFullAudio = false,
                                                enabled = !isConverting,
                                                pausePreview = isConverting,
                                                showDurationControls = false,
                                                onAudioSelected = { picked ->
                                                    selectedAudio = picked
                                                    audioStartMs = 0L
                                                    errorMsg = null
                                                },
                                                onClearAudio = {
                                                    selectedAudio = null
                                                    audioStartMs = 0L
                                                },
                                                onStartMsChanged = { audioStartMs = it },
                                                onDurationSecChanged = { _, _ -> },
                                            )
                                        }
                                    }
                                }

                                if (isGif) {
                                    Text(
                                        text = stringResource(R.string.convert_gif_quality_label),
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = FontWeight.Medium,
                                    )
                                    FlowRow(
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        listOf(
                                            360 to "360p",
                                            480 to "480p",
                                            720 to "720p",
                                        ).forEach { (res, label) ->
                                            FilterChip(
                                                selected = gifTargetShortSide == res,
                                                enabled = !isConverting,
                                                onClick = { gifTargetShortSide = res },
                                                label = { Text(label) },
                                            )
                                        }
                                    }
                                    Text(
                                        text = "Frame Rate (FPS)",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                    FlowRow(
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        listOf(10, 12, 15, 20).forEach { fpsOpt ->
                                            FilterChip(
                                                selected = gifTargetFps == fpsOpt,
                                                enabled = !isConverting,
                                                onClick = { gifTargetFps = fpsOpt },
                                                label = { Text("$fpsOpt fps") },
                                            )
                                        }
                                    }
                                    if (gifTargetShortSide >= 720 || gifTargetFps >= 20) {
                                        Text(
                                            text = "Catatan: 720p / 20 fps menghasilkan file lebih besar dan waktu encode CPU lebih lama.",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                }
                            }
                        }
                    }
                } else if (currentProbe.isAudio) {
                    // Potong Audio (.m4a)
                    ConvertOptionCard(
                        title = stringResource(R.string.convert_audio_trim_title),
                        subtitle = stringResource(R.string.convert_audio_trim_desc),
                        icon = Icons.Default.Audiotrack,
                        selected = selectedAction == QuickConvertAction.AUDIO_TRIM,
                        enabled = !isConverting,
                        onClick = {
                            selectedAction = QuickConvertAction.AUDIO_TRIM
                            errorMsg = null
                        },
                    )
                    QuickConvertAudioTrimPanel(
                        audioUri = target.mediaUri,
                        fileName = target.fileName,
                        totalDurationMs = currentProbe.durationMs,
                        startMs = startMs,
                        durationSec = audioTrimDurationSec,
                        enabled = !isConverting,
                        pausePreview = isConverting,
                        onStartMsChanged = { startMs = it },
                        onDurationSecChanged = { audioTrimDurationSec = it },
                    )
                } else {
                    // Foto (Motion Photo maupun foto statis)
                    ConvertOptionCard(
                        title = stringResource(R.string.convert_photo_music_title),
                        subtitle = stringResource(R.string.convert_photo_music_desc),
                        icon = Icons.Default.LibraryMusic,
                        selected = selectedAction == QuickConvertAction.IMAGE_WITH_MUSIC_TO_MP4,
                        enabled = !isConverting,
                        onClick = {
                            selectedAction = QuickConvertAction.IMAGE_WITH_MUSIC_TO_MP4
                            errorMsg = null
                        },
                    )

                    if (selectedAction == QuickConvertAction.IMAGE_WITH_MUSIC_TO_MP4) {
                        // Kartu Foto Slideshow (1 foto standar atau tambah hingga 25 foto untuk Slideshow + Musik)
                        val estTotalAudioSec = if (useFullAudio && (selectedAudio?.durationMs ?: 0L) > 0L) {
                            (minOf(selectedAudio!!.durationMs, 180_000L) / 1000.0)
                        } else {
                            audioDurationSec.toDouble()
                        }
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column(
                                modifier = Modifier.padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = if (slideshowPhotoUris.size >= 2) {
                                                stringResource(
                                                    R.string.convert_slideshow_photos_count,
                                                    slideshowPhotoUris.size,
                                                )
                                            } else {
                                                stringResource(R.string.convert_slideshow_single_header)
                                            },
                                            style = MaterialTheme.typography.labelLarge,
                                            fontWeight = FontWeight.SemiBold,
                                        )
                                        Text(
                                            text = if (slideshowPhotoUris.size >= 2) {
                                                val perSlideSec = estTotalAudioSec / slideshowPhotoUris.size.toDouble()
                                                stringResource(
                                                    R.string.convert_slideshow_per_photo_hint,
                                                    String.format(java.util.Locale.US, "%.1f", perSlideSec),
                                                )
                                            } else {
                                                stringResource(R.string.convert_slideshow_add_hint)
                                            },
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                    FilledTonalButton(
                                        enabled = !isConverting && slideshowPhotoUris.size < 25,
                                        onClick = { addSlideshowPhotosLauncher.launch(arrayOf("image/*")) },
                                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.AddPhotoAlternate,
                                            contentDescription = null,
                                            modifier = Modifier.size(16.dp),
                                        )
                                        Spacer(modifier = Modifier.width(5.dp))
                                        Text(
                                            text = stringResource(R.string.convert_slideshow_add_button),
                                            style = MaterialTheme.typography.labelSmall,
                                        )
                                    }
                                }

                                if (slideshowPhotoUris.size >= 2) {
                                    LazyRow(
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        itemsIndexed(slideshowPhotoUris, key = { idx, uri -> "${idx}_$uri" }) { idx, uriStr ->
                                            Column(
                                                horizontalAlignment = Alignment.CenterHorizontally,
                                                verticalArrangement = Arrangement.spacedBy(3.dp),
                                            ) {
                                                Box(
                                                    modifier = Modifier
                                                        .size(62.dp)
                                                        .clip(RoundedCornerShape(8.dp))
                                                        .background(Color.Black),
                                                ) {
                                                    AsyncImage(
                                                        model = ImageRequest.Builder(context)
                                                            .data(uriStr)
                                                            .crossfade(true)
                                                            .build(),
                                                        contentDescription = null,
                                                        contentScale = ContentScale.Crop,
                                                        modifier = Modifier.fillMaxSize(),
                                                    )
                                                    Surface(
                                                        shape = RoundedCornerShape(4.dp),
                                                        color = Color.Black.copy(alpha = 0.7f),
                                                        modifier = Modifier
                                                            .align(Alignment.TopStart)
                                                            .padding(3.dp),
                                                    ) {
                                                        Text(
                                                            text = "${idx + 1}",
                                                            color = Color.White,
                                                            fontSize = 10.sp,
                                                            fontWeight = FontWeight.Bold,
                                                            modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp),
                                                        )
                                                    }
                                                    if (!isConverting) {
                                                        Surface(
                                                            onClick = {
                                                                if (slideshowPhotoUris.size > 1) {
                                                                    slideshowPhotoUris = slideshowPhotoUris.toMutableList().apply {
                                                                        removeAt(idx)
                                                                    }
                                                                }
                                                            },
                                                            shape = CircleShape,
                                                            color = Color.Black.copy(alpha = 0.72f),
                                                            modifier = Modifier
                                                                .align(Alignment.TopEnd)
                                                                .padding(3.dp)
                                                                .size(18.dp),
                                                        ) {
                                                            Box(contentAlignment = Alignment.Center) {
                                                                Icon(
                                                                    imageVector = Icons.Default.Close,
                                                                    contentDescription = null,
                                                                    tint = Color.White,
                                                                    modifier = Modifier.size(12.dp),
                                                                )
                                                            }
                                                        }
                                                    }
                                                }
                                                Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                                                    Surface(
                                                        onClick = {
                                                            if (!isConverting && idx > 0) {
                                                                slideshowPhotoUris = slideshowPhotoUris.toMutableList().apply {
                                                                    val tmp = this[idx - 1]
                                                                    this[idx - 1] = this[idx]
                                                                    this[idx] = tmp
                                                                }
                                                            }
                                                        },
                                                        shape = CircleShape,
                                                        color = MaterialTheme.colorScheme.surface.copy(alpha = if (idx > 0) 0.85f else 0.25f),
                                                        modifier = Modifier.size(22.dp),
                                                    ) {
                                                        Box(contentAlignment = Alignment.Center) {
                                                            Icon(
                                                                imageVector = Icons.Default.ChevronLeft,
                                                                contentDescription = null,
                                                                modifier = Modifier.size(14.dp),
                                                            )
                                                        }
                                                    }
                                                    Surface(
                                                        onClick = {
                                                            if (!isConverting && idx < slideshowPhotoUris.lastIndex) {
                                                                slideshowPhotoUris = slideshowPhotoUris.toMutableList().apply {
                                                                    val tmp = this[idx + 1]
                                                                    this[idx + 1] = this[idx]
                                                                    this[idx] = tmp
                                                                }
                                                            }
                                                        },
                                                        shape = CircleShape,
                                                        color = MaterialTheme.colorScheme.surface.copy(
                                                            alpha = if (idx < slideshowPhotoUris.lastIndex) 0.85f else 0.25f
                                                        ),
                                                        modifier = Modifier.size(22.dp),
                                                    ) {
                                                        Box(contentAlignment = Alignment.Center) {
                                                            Icon(
                                                                imageVector = Icons.Default.ChevronRight,
                                                                contentDescription = null,
                                                                modifier = Modifier.size(14.dp),
                                                            )
                                                        }
                                                    }
                                                }
                                            }
                                        }
                                    }

                                    Text(
                                        text = stringResource(R.string.convert_slideshow_transition_label),
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        FilterChip(
                                            selected = slideshowTransition == SlideshowTransition.CROSSFADE,
                                            enabled = !isConverting,
                                            onClick = { slideshowTransition = SlideshowTransition.CROSSFADE },
                                            label = { Text(stringResource(R.string.convert_slideshow_transition_crossfade)) },
                                        )
                                        FilterChip(
                                            selected = slideshowTransition == SlideshowTransition.NONE,
                                            enabled = !isConverting,
                                            onClick = { slideshowTransition = SlideshowTransition.NONE },
                                            label = { Text(stringResource(R.string.convert_slideshow_transition_none)) },
                                        )
                                    }

                                    Text(
                                        text = stringResource(R.string.convert_slideshow_aspect_label),
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        FilterChip(
                                            selected = slideshowAspectMode == SlideshowAspectMode.AUTO,
                                            enabled = !isConverting,
                                            onClick = { slideshowAspectMode = SlideshowAspectMode.AUTO },
                                            label = { Text(stringResource(R.string.convert_slideshow_aspect_auto)) },
                                        )
                                        FilterChip(
                                            selected = slideshowAspectMode == SlideshowAspectMode.PORTRAIT_9_16,
                                            enabled = !isConverting,
                                            onClick = { slideshowAspectMode = SlideshowAspectMode.PORTRAIT_9_16 },
                                            label = { Text("9:16") },
                                        )
                                        FilterChip(
                                            selected = slideshowAspectMode == SlideshowAspectMode.SQUARE_1_1,
                                            enabled = !isConverting,
                                            onClick = { slideshowAspectMode = SlideshowAspectMode.SQUARE_1_1 },
                                            label = { Text("1:1") },
                                        )
                                        FilterChip(
                                            selected = slideshowAspectMode == SlideshowAspectMode.LANDSCAPE_16_9,
                                            enabled = !isConverting,
                                            onClick = { slideshowAspectMode = SlideshowAspectMode.LANDSCAPE_16_9 },
                                            label = { Text("16:9") },
                                        )
                                    }
                                }
                            }
                        }

                        QuickConvertPhotoMusicPanel(
                            selectedAudio = selectedAudio,
                            audioStartMs = audioStartMs,
                            audioDurationSec = audioDurationSec,
                            useFullAudio = useFullAudio,
                            enabled = !isConverting,
                            pausePreview = isConverting,
                            onAudioSelected = { picked ->
                                selectedAudio = picked
                                audioStartMs = 0L
                                useFullAudio = false
                                errorMsg = null
                            },
                            onClearAudio = {
                                selectedAudio = null
                                audioStartMs = 0L
                            },
                            onStartMsChanged = { audioStartMs = it },
                            onDurationSecChanged = { sec, full ->
                                audioDurationSec = sec
                                useFullAudio = full
                            },
                        )
                    }

                    if (currentProbe.isMotionPhoto) {
                        ConvertOptionCard(
                            title = stringResource(R.string.convert_motion_to_mp4_title),
                            subtitle = stringResource(R.string.convert_motion_to_mp4_desc),
                            icon = Icons.Default.Movie,
                            selected = selectedAction == QuickConvertAction.MOTION_PHOTO_TO_MP4,
                            enabled = !isConverting,
                            onClick = {
                                selectedAction = QuickConvertAction.MOTION_PHOTO_TO_MP4
                                errorMsg = null
                            },
                        )
                        ConvertOptionCard(
                            title = stringResource(R.string.convert_motion_to_still_title),
                            subtitle = stringResource(R.string.convert_motion_to_still_desc),
                            icon = Icons.Default.Image,
                            selected = selectedAction == QuickConvertAction.MOTION_PHOTO_TO_STILL_JPG,
                            enabled = !isConverting,
                            onClick = {
                                selectedAction = QuickConvertAction.MOTION_PHOTO_TO_STILL_JPG
                                errorMsg = null
                            },
                        )
                    }

                    Text(
                        text = stringResource(R.string.convert_image_format_section),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        FilterChip(
                            selected = selectedAction == QuickConvertAction.IMAGE_TO_JPG,
                            enabled = !isConverting,
                            onClick = {
                                selectedAction = QuickConvertAction.IMAGE_TO_JPG
                                errorMsg = null
                            },
                            label = { Text("JPG") },
                        )
                        FilterChip(
                            selected = selectedAction == QuickConvertAction.IMAGE_TO_PNG,
                            enabled = !isConverting,
                            onClick = {
                                selectedAction = QuickConvertAction.IMAGE_TO_PNG
                                errorMsg = null
                            },
                            label = { Text("PNG") },
                        )
                        FilterChip(
                            selected = selectedAction == QuickConvertAction.IMAGE_TO_WEBP,
                            enabled = !isConverting,
                            onClick = {
                                selectedAction = QuickConvertAction.IMAGE_TO_WEBP
                                errorMsg = null
                            },
                            label = { Text("WebP") },
                        )
                    }
                }

                if (isConverting) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        LinearProgressIndicator(
                            progress = { progress.coerceIn(0f, 1f) },
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Text(
                            text = stringResource(R.string.convert_in_progress, (progress * 100f).roundToInt()),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                }

                if (!errorMsg.isNullOrBlank()) {
                    Text(
                        text = errorMsg!!,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }

                Spacer(modifier = Modifier.height(4.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    OutlinedButton(
                        onClick = {
                            if (isConverting) {
                                activeJob?.cancel()
                                isConverting = false
                            } else {
                                onDismiss()
                            }
                        },
                        modifier = Modifier.weight(1f),
                    ) {
                        Text(stringResource(R.string.cancel))
                    }
                    val needsCustomAudio = selectedAction == QuickConvertAction.IMAGE_WITH_MUSIC_TO_MP4 ||
                        (selectedAction == QuickConvertAction.VIDEO_TO_MOTION_PHOTO &&
                            motionAudioMode == MotionAudioMode.CUSTOM_MUSIC)
                    val canStartConvert = !isConverting &&
                        selectedAction != null &&
                        (!needsCustomAudio || selectedAudio != null)
                    Button(
                        enabled = canStartConvert,
                        onClick = {
                            val act = selectedAction ?: return@Button
                            isConverting = true
                            progress = 0.05f
                            errorMsg = null
                            val resolvedAudioDurMs = when {
                                act == QuickConvertAction.IMAGE_WITH_MUSIC_TO_MP4 -> {
                                    val tot = selectedAudio?.durationMs ?: 0L
                                    if (useFullAudio && tot > 0L) minOf(tot, 180_000L)
                                    else audioDurationSec * 1000L
                                }
                                else -> clipDurationSec * 1000L
                            }
                            val resolvedClipDurMs = when (act) {
                                QuickConvertAction.AUDIO_TRIM -> audioTrimDurationSec * 1000L
                                QuickConvertAction.VIDEO_TRIM -> {
                                    val end = if (videoTrimEndMs > videoTrimStartMs) {
                                        videoTrimEndMs
                                    } else {
                                        currentProbe.durationMs
                                    }
                                    (end - videoTrimStartMs).coerceAtLeast(1_000L)
                                }
                                else -> clipDurationSec * 1000L
                            }
                            activeJob = scope.launch {
                                val res = QuickMediaConverter.convertAndSave(
                                    context = context,
                                    sourceUri = target.mediaUri,
                                    sourceFileName = target.fileName,
                                    sourceUrl = target.sourceUrl,
                                    platform = target.platform,
                                    action = act,
                                    options = QuickConvertOptions(
                                        startMs = if (act == QuickConvertAction.VIDEO_TRIM) videoTrimStartMs else startMs,
                                        durationMs = resolvedClipDurMs,
                                        gifMaxDimension = gifTargetShortSide,
                                        gifFps = gifTargetFps,
                                        audioUri = if (needsCustomAudio) selectedAudio?.mediaUri else null,
                                        audioStartMs = audioStartMs,
                                        audioDurationMs = resolvedAudioDurMs,
                                        motionKeyPhotoPosition = if (enableLivePhotoTransition) {
                                            MotionKeyPhotoPosition.END
                                        } else {
                                            MotionKeyPhotoPosition.MIDDLE
                                        },
                                        motionKeyPhotoOffsetMs = if (motionCoverSource == MotionCoverSource.VIDEO_FRAME) {
                                            val totalDur = currentProbe.durationMs
                                            val effSpan = if (totalDur > 0L) {
                                                minOf(resolvedClipDurMs, (totalDur - startMs).coerceAtLeast(500L))
                                            } else {
                                                resolvedClipDurMs
                                            }
                                            (motionKeyPhotoFraction.coerceIn(0f, 1f) * effSpan).roundToLong()
                                        } else {
                                            null
                                        },
                                        motionCoverSource = motionCoverSource,
                                        customCoverImageUri = if (motionCoverSource == MotionCoverSource.CUSTOM_GALLERY_IMAGE) {
                                            customGalleryCoverUri
                                        } else {
                                            null
                                        },
                                        coverSharpenLevel = coverSharpenLevel,
                                        enableLivePhotoTransition = enableLivePhotoTransition,
                                        livePhotoTransitionPreset = liveTransitionPreset,
                                        livePhotoTransitionStyle = liveTransitionStyle,
                                        motionAudioMode = if (act == QuickConvertAction.VIDEO_TO_MOTION_PHOTO) {
                                            motionAudioMode
                                        } else {
                                            MotionAudioMode.ORIGINAL
                                        },
                                        slideshowImageUris = if (act == QuickConvertAction.IMAGE_WITH_MUSIC_TO_MP4) {
                                            slideshowPhotoUris
                                        } else {
                                            emptyList()
                                        },
                                        slideshowAspectMode = slideshowAspectMode,
                                        slideshowTransition = slideshowTransition,
                                        videoTrimEndMs = if (act == QuickConvertAction.VIDEO_TRIM) {
                                            if (videoTrimEndMs > videoTrimStartMs) videoTrimEndMs else currentProbe.durationMs
                                        } else {
                                            null
                                        },
                                        videoTrimMode = videoTrimMode,
                                        videoCompressPreset = videoCompressPreset,
                                        stripAudio = stripVideoAudio &&
                                            (act == QuickConvertAction.VIDEO_TRIM || act == QuickConvertAction.VIDEO_COMPRESS),
                                        sourceBitrateBps = currentProbe.bitrateBps,
                                    ),
                                    onProgress = { p -> progress = p },
                                )
                                isConverting = false
                                if (res.isSuccess) {
                                    val saved = res.getOrThrow()
                                    val locCtx = LocaleHelper.getLocalizedContext(context)
                                    Toast.makeText(
                                        context,
                                        locCtx.getString(R.string.convert_success_toast, saved.fileName),
                                        Toast.LENGTH_LONG,
                                    ).show()
                                    onConverted(saved)
                                    onDismiss()
                                } else {
                                    val locCtx = LocaleHelper.getLocalizedContext(context)
                                    errorMsg = res.exceptionOrNull()?.localizedMessage
                                        ?: locCtx.getString(R.string.convert_error_generic)
                                }
                            }
                        },
                        modifier = Modifier.weight(1.4f),
                    ) {
                        Text(stringResource(R.string.convert_start_action))
                    }
                }
            }
        }
    }
}

@Composable
private fun QuickConvertVideoPreviewBox(
    mediaUri: String,
    totalDurationMs: Long,
    startMs: Long,
    clipDurationMs: Long,
    loopSegment: Boolean,
    defaultMuted: Boolean,
    pausePreview: Boolean,
    onPreviewPositionChanged: (Long) -> Unit = {},
) {
    val context = LocalContext.current
    var isMuted by remember(mediaUri, defaultMuted) { mutableStateOf(defaultMuted) }
    var isPausedByUser by remember(mediaUri) { mutableStateOf(false) }
    var loopFraction by remember { mutableFloatStateOf(0f) }

    val previewPlayer = remember(context, mediaUri) {
        val videoAttrs = AudioAttributes.Builder()
            .setUsage(C.USAGE_MEDIA)
            .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
            .build()
        ExoPlayer.Builder(context)
            .setAudioAttributes(videoAttrs, false)
            .setSeekParameters(androidx.media3.exoplayer.SeekParameters.EXACT)
            .build()
            .apply {
                repeatMode = Player.REPEAT_MODE_ONE
                setMediaItem(MediaItem.fromUri(Uri.parse(mediaUri)))
                prepare()
            }
    }

    DisposableEffect(previewPlayer) {
        onDispose {
            previewPlayer.release()
        }
    }

    LaunchedEffect(previewPlayer, isMuted) {
        previewPlayer.volume = if (isMuted) 0f else 1f
    }

    LaunchedEffect(previewPlayer, pausePreview, isPausedByUser) {
        previewPlayer.playWhenReady = !pausePreview && !isPausedByUser
    }

    val effectiveEndMs = remember(totalDurationMs, startMs, clipDurationMs, loopSegment) {
        if (loopSegment && clipDurationMs > 0L) {
            val rawEnd = startMs + clipDurationMs
            if (totalDurationMs > 0L) minOf(rawEnd, totalDurationMs) else rawEnd
        } else {
            totalDurationMs
        }
    }

    // Loncat langsung ke posisi startMs begitu user menggeser slider / mengubah durasi
    LaunchedEffect(previewPlayer, startMs, clipDurationMs, loopSegment) {
        val safeStart = startMs.coerceAtLeast(0L)
        previewPlayer.seekTo(safeStart)
        onPreviewPositionChanged(safeStart)
        loopFraction = 0f
    }

    // Loop presisi di rentang [startMs .. effectiveEndMs] + progress bar mini + laporan posisi presisi
    LaunchedEffect(previewPlayer, startMs, effectiveEndMs, loopSegment, pausePreview, isPausedByUser) {
        if (pausePreview) return@LaunchedEffect
        val segSpan = (effectiveEndMs - startMs).coerceAtLeast(500L)
        while (true) {
            val pos = previewPlayer.currentPosition.coerceAtLeast(0L)
            onPreviewPositionChanged(pos)
            if (!isPausedByUser && loopSegment && effectiveEndMs > startMs + 300L && pos >= effectiveEndMs) {
                previewPlayer.seekTo(startMs)
                loopFraction = 0f
            } else {
                loopFraction = ((pos - startMs).toFloat() / segSpan.toFloat()).coerceIn(0f, 1f)
            }
            delay(60L)
        }
    }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(190.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(Color.Black)
            .clickable { isPausedByUser = !isPausedByUser },
        contentAlignment = Alignment.Center,
    ) {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { ctx ->
                PlayerView(ctx).apply {
                    useController = false
                    isClickable = false
                    isFocusable = false
                    resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                    player = previewPlayer
                }
            },
            update = { pv -> pv.player = previewPlayer },
            onRelease = { pv -> pv.player = null },
        )

        if (isPausedByUser) {
            Surface(
                shape = CircleShape,
                color = Color.Black.copy(alpha = 0.6f),
            ) {
                Icon(
                    imageVector = Icons.Default.PlayArrow,
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier
                        .padding(10.dp)
                        .size(28.dp),
                )
            }
        }

        // Badge rentang preview
        Surface(
            shape = RoundedCornerShape(50),
            color = Color.Black.copy(alpha = 0.65f),
            modifier = Modifier
                .align(Alignment.BottomStart)
                .padding(start = 10.dp, bottom = 10.dp),
        ) {
            val rangeText = if (loopSegment && effectiveEndMs > startMs) {
                "${stringResource(R.string.convert_preview_badge)} · ${DownloadFormatUtils.formatDuration(startMs)}–${
                    DownloadFormatUtils.formatDuration(effectiveEndMs)
                }"
            } else {
                stringResource(R.string.convert_preview_badge)
            }
            Text(
                text = rangeText,
                color = Color.White,
                fontSize = 11.sp,
                fontWeight = FontWeight.Medium,
                modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp),
            )
        }

        // Tombol Mute / Unmute
        Surface(
            shape = CircleShape,
            color = Color.Black.copy(alpha = 0.65f),
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(end = 8.dp, bottom = 8.dp),
        ) {
            IconButton(
                onClick = { isMuted = !isMuted },
                modifier = Modifier.size(32.dp),
            ) {
                Icon(
                    imageVector = if (isMuted) Icons.AutoMirrored.Filled.VolumeOff else Icons.AutoMirrored.Filled.VolumeUp,
                    contentDescription = stringResource(
                        if (isMuted) R.string.convert_preview_unmute else R.string.convert_preview_mute
                    ),
                    tint = Color.White,
                    modifier = Modifier.size(16.dp),
                )
            }
        }

        // Progress bar mini segmen di tepi bawah
        if (loopSegment) {
            LinearProgressIndicator(
                progress = { loopFraction },
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .height(2.5.dp),
                trackColor = Color.White.copy(alpha = 0.2f),
            )
        }
    }
}

@Composable
private fun QuickConvertImagePreviewBox(
    mediaUri: String,
    slideshowUris: List<String> = emptyList(),
    isMotionPhoto: Boolean,
    pausePreview: Boolean,
) {
    val context = LocalContext.current
    var motionFile by remember(mediaUri) { mutableStateOf<File?>(null) }
    var isPlayingMotion by remember(mediaUri) { mutableStateOf(false) }
    var hasRenderedFrame by remember(mediaUri) { mutableStateOf(false) }
    var isFadingOut by remember(mediaUri) { mutableStateOf(false) }
    var slideshowPreviewIdx by remember(slideshowUris) { mutableIntStateOf(0) }

    LaunchedEffect(slideshowUris, pausePreview) {
        if (slideshowUris.size < 2 || pausePreview) return@LaunchedEffect
        while (true) {
            delay(2_200L)
            slideshowPreviewIdx = (slideshowPreviewIdx + 1) % slideshowUris.size
        }
    }
    val showMotionVideo = isPlayingMotion && hasRenderedFrame && !isFadingOut
    val motionOverlayAlpha by animateFloatAsState(
        targetValue = if (showMotionVideo) 1f else 0f,
        animationSpec = tween(durationMillis = if (showMotionVideo) 220 else 420),
        label = "quick_convert_motion_alpha",
    )
    val motionOverlayScale by animateFloatAsState(
        targetValue = if (showMotionVideo) 1.015f else 1f,
        animationSpec = tween(durationMillis = if (showMotionVideo) 260 else 420),
        label = "quick_convert_motion_scale",
    )

    LaunchedEffect(mediaUri, isMotionPhoto) {
        isPlayingMotion = false
        hasRenderedFrame = false
        isFadingOut = false
        motionFile = if (isMotionPhoto) {
            withContext(Dispatchers.IO) {
                MotionPhotoMuxer.extractMotionVideoToCache(context, mediaUri)
            }
        } else null
    }

    LaunchedEffect(pausePreview) {
        if (pausePreview) isPlayingMotion = false
    }

    val motionPlayer = remember(context, mediaUri) {
        if (isMotionPhoto) {
            val motionAttrs = AudioAttributes.Builder()
                .setUsage(C.USAGE_MEDIA)
                .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
                .build()
            ExoPlayer.Builder(context)
                .setAudioAttributes(motionAttrs, false)
                .build()
                .apply { repeatMode = Player.REPEAT_MODE_OFF }
        } else null
    }

    DisposableEffect(motionPlayer) {
        if (motionPlayer == null) return@DisposableEffect onDispose {}
        val listener = object : Player.Listener {
            override fun onRenderedFirstFrame() {
                hasRenderedFrame = true
            }
            override fun onPlaybackStateChanged(playbackState: Int) {
                if (playbackState == Player.STATE_ENDED) {
                    isPlayingMotion = false
                }
            }
            override fun onPlayerError(error: PlaybackException) {
                isPlayingMotion = false
                isFadingOut = false
                hasRenderedFrame = false
            }
        }
        motionPlayer.addListener(listener)
        onDispose {
            motionPlayer.removeListener(listener)
            motionPlayer.release()
        }
    }

    LaunchedEffect(isPlayingMotion, hasRenderedFrame, motionPlayer) {
        val player = motionPlayer ?: return@LaunchedEffect
        if (!isPlayingMotion || !hasRenderedFrame) return@LaunchedEffect
        while (isPlayingMotion) {
            val dur = player.duration
            val pos = player.currentPosition
            if (dur > 300L) {
                val fadeLeadMs = minOf(420L, (dur / 3L).coerceAtLeast(150L))
                if (pos >= dur - fadeLeadMs) {
                    isFadingOut = true
                    break
                }
            }
            delay(30L)
        }
    }

    LaunchedEffect(isPlayingMotion, motionFile, motionPlayer) {
        val player = motionPlayer ?: return@LaunchedEffect
        val file = motionFile
        if (isPlayingMotion && file != null && file.exists()) {
            hasRenderedFrame = false
            isFadingOut = false
            player.stop()
            player.setMediaItem(MediaItem.fromUri(Uri.fromFile(file)))
            player.prepare()
            player.seekTo(0L)
            player.playWhenReady = true
        } else {
            player.pause()
            delay(450L)
            if (!isPlayingMotion) {
                player.stop()
                hasRenderedFrame = false
                isFadingOut = false
            }
        }
    }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(190.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(Color.Black),
        contentAlignment = Alignment.Center,
    ) {
        if (slideshowUris.size >= 2) {
            val activeSlideUri = slideshowUris[slideshowPreviewIdx.coerceIn(0, slideshowUris.lastIndex)]
            Crossfade(
                targetState = activeSlideUri,
                animationSpec = tween(durationMillis = 450),
                label = "quick_convert_slideshow_preview",
            ) { slideUri ->
                AsyncImage(
                    model = ImageRequest.Builder(context)
                        .data(slideUri)
                        .build(),
                    contentDescription = null,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxSize(),
                )
            }
            Surface(
                shape = RoundedCornerShape(50),
                color = Color.Black.copy(alpha = 0.65f),
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(end = 10.dp, bottom = 10.dp),
            ) {
                Text(
                    text = "${slideshowPreviewIdx.coerceIn(0, slideshowUris.lastIndex) + 1} / ${slideshowUris.size}",
                    color = Color.White,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                )
            }
        } else {
            AsyncImage(
                model = ImageRequest.Builder(context)
                    .data(mediaUri)
                    .crossfade(true)
                    .build(),
                contentDescription = null,
                contentScale = ContentScale.Fit,
                modifier = Modifier.fillMaxSize(),
            )
        }

        if ((isPlayingMotion || motionOverlayAlpha > 0.01f) && motionPlayer != null && motionFile != null) {
            AndroidView(
                modifier = Modifier.fillMaxSize(),
                factory = { ctx ->
                    (LayoutInflater.from(ctx).inflate(R.layout.view_motion_texture_player, null) as PlayerView).apply {
                        layoutParams = ViewGroup.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.MATCH_PARENT,
                        )
                        isClickable = false
                        isFocusable = false
                        alpha = motionOverlayAlpha
                        scaleX = motionOverlayScale
                        scaleY = motionOverlayScale
                        player = motionPlayer
                    }
                },
                update = { pv ->
                    pv.player = motionPlayer
                    pv.alpha = motionOverlayAlpha
                    pv.scaleX = motionOverlayScale
                    pv.scaleY = motionOverlayScale
                },
                onRelease = { pv ->
                    pv.player = null
                },
            )
        }

        if (motionFile != null) {
            Surface(
                onClick = { isPlayingMotion = !isPlayingMotion },
                shape = RoundedCornerShape(50),
                color = if (isPlayingMotion) {
                    MaterialTheme.colorScheme.primary.copy(alpha = 0.9f)
                } else {
                    Color.Black.copy(alpha = 0.65f)
                },
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(start = 10.dp, bottom = 10.dp),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    Icon(
                        imageVector = if (isPlayingMotion) Icons.Default.PauseCircle else Icons.Default.SlowMotionVideo,
                        contentDescription = null,
                        tint = if (isPlayingMotion) MaterialTheme.colorScheme.onPrimary else Color.White,
                        modifier = Modifier.size(14.dp),
                    )
                    Text(
                        text = stringResource(R.string.photo_motion_badge),
                        color = if (isPlayingMotion) MaterialTheme.colorScheme.onPrimary else Color.White,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }
        }
    }
}

@Composable
private fun ConvertOptionCard(
    title: String,
    subtitle: String,
    icon: ImageVector,
    selected: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = if (selected) {
            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f)
        } else {
            MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.3f)
        },
        border = BorderStroke(
            width = if (selected) 1.5.dp else 1.dp,
            color = if (selected) {
                MaterialTheme.colorScheme.primary
            } else {
                MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
            },
        ),
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = enabled, onClick = onClick),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(22.dp),
            )
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            RadioButton(
                selected = selected,
                onClick = if (enabled) onClick else null,
            )
        }
    }
}
