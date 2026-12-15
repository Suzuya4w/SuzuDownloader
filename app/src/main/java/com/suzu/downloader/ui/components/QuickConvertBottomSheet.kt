package com.suzu.downloader.ui.components

import android.widget.Toast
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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Audiotrack
import androidx.compose.material.icons.filled.Gif
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.SlowMotionVideo
import androidx.compose.material.icons.filled.Transform
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.suzu.downloader.R
import com.suzu.downloader.downloader.DownloadFormatUtils
import com.suzu.downloader.downloader.QuickConvertAction
import com.suzu.downloader.downloader.QuickConvertMediaProbe
import com.suzu.downloader.downloader.QuickConvertOptions
import com.suzu.downloader.downloader.QuickConvertResult
import com.suzu.downloader.downloader.QuickMediaConverter
import com.suzu.downloader.ui.util.LocaleHelper
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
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
    var clipDurationSec by remember(target.mediaUri) { mutableIntStateOf(3) }
    var gifHighQuality by remember(target.mediaUri) { mutableStateOf(false) }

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
        selectedAction = when {
            result.isVideo -> QuickConvertAction.VIDEO_TO_MOTION_PHOTO
            result.isMotionPhoto -> QuickConvertAction.MOTION_PHOTO_TO_MP4
            result.isImage -> QuickConvertAction.IMAGE_TO_JPG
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
            } else if (!currentProbe.isVideo && !currentProbe.isImage) {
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
                    } else if (currentProbe.isMotionPhoto) {
                        add(stringResource(R.string.convert_badge_motion_photo))
                    } else {
                        add(stringResource(R.string.convert_badge_image))
                    }
                    if (currentProbe.width > 0 && currentProbe.height > 0) {
                        add("${currentProbe.width}×${currentProbe.height}")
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

                // Opsi konversi sesuai tipe media
                if (currentProbe.isVideo) {
                    ConvertOptionCard(
                        title = stringResource(R.string.convert_video_to_motion_title),
                        subtitle = stringResource(R.string.convert_video_to_motion_desc),
                        icon = Icons.Default.SlowMotionVideo,
                        selected = selectedAction == QuickConvertAction.VIDEO_TO_MOTION_PHOTO,
                        enabled = !isConverting,
                        onClick = {
                            selectedAction = QuickConvertAction.VIDEO_TO_MOTION_PHOTO
                            clipDurationSec = clipDurationSec.coerceIn(2, 5)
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
                            clipDurationSec = clipDurationSec.coerceIn(2, 8)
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

                    // Pengaturan potong durasi untuk Motion Photo & GIF
                    val needsClipRange = selectedAction == QuickConvertAction.VIDEO_TO_MOTION_PHOTO ||
                        selectedAction == QuickConvertAction.VIDEO_TO_GIF
                    if (needsClipRange) {
                        val isGif = selectedAction == QuickConvertAction.VIDEO_TO_GIF
                        val durationChoices = if (isGif) listOf(2, 4, 6, 8) else listOf(2, 3, 4, 5)
                        val totalDurMs = currentProbe.durationMs
                        val maxStartMs = (totalDurMs - clipDurationSec * 1000L).coerceAtLeast(0L)
                        if (startMs > maxStartMs) startMs = maxStartMs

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
                                        FilterChip(
                                            selected = clipDurationSec == sec,
                                            enabled = !isConverting,
                                            onClick = { clipDurationSec = sec },
                                            label = { Text("${sec}s") },
                                        )
                                    }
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
                                        FilterChip(
                                            selected = !gifHighQuality,
                                            enabled = !isConverting,
                                            onClick = { gifHighQuality = false },
                                            label = { Text(stringResource(R.string.convert_gif_quality_compact)) },
                                        )
                                        FilterChip(
                                            selected = gifHighQuality,
                                            enabled = !isConverting,
                                            onClick = { gifHighQuality = true },
                                            label = { Text(stringResource(R.string.convert_gif_quality_sharp)) },
                                        )
                                    }
                                }
                            }
                        }
                    }
                } else {
                    // Foto (Motion Photo maupun foto statis)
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
                    Button(
                        enabled = !isConverting && selectedAction != null,
                        onClick = {
                            val act = selectedAction ?: return@Button
                            isConverting = true
                            progress = 0.05f
                            errorMsg = null
                            activeJob = scope.launch {
                                val res = QuickMediaConverter.convertAndSave(
                                    context = context,
                                    sourceUri = target.mediaUri,
                                    sourceFileName = target.fileName,
                                    sourceUrl = target.sourceUrl,
                                    platform = target.platform,
                                    action = act,
                                    options = QuickConvertOptions(
                                        startMs = startMs,
                                        durationMs = clipDurationSec * 1000L,
                                        gifMaxDimension = if (gifHighQuality) 480 else 360,
                                        gifFps = if (gifHighQuality) 12 else 10,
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
