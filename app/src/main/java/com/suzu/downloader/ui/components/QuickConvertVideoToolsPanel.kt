package com.suzu.downloader.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RangeSlider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.suzu.downloader.R
import com.suzu.downloader.downloader.DownloadFormatUtils
import com.suzu.downloader.downloader.QuickConvertMediaProbe
import com.suzu.downloader.downloader.VideoCompressPreset
import com.suzu.downloader.downloader.VideoTranscoder
import com.suzu.downloader.downloader.VideoTrimMode
import java.util.Locale
import kotlin.math.roundToInt
import kotlin.math.roundToLong

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun QuickConvertVideoTrimPanel(
    totalDurationMs: Long,
    trimStartMs: Long,
    trimEndMs: Long,
    livePreviewPosMs: Long,
    trimMode: VideoTrimMode,
    stripAudio: Boolean,
    enabled: Boolean,
    onRangeChanged: (startMs: Long, endMs: Long) -> Unit,
    onTrimModeChanged: (VideoTrimMode) -> Unit,
    onStripAudioChanged: (Boolean) -> Unit,
) {
    val safeTotalMs = totalDurationMs.coerceAtLeast(1_000L)
    val minClipMs = minOf(1_000L, safeTotalMs)
    val (normStart, normEnd) = VideoTranscoder.normalizeTrimRange(
        startMs = trimStartMs,
        endMs = trimEndMs,
        totalDurationMs = safeTotalMs,
        minDurationMs = minClipMs,
    )
    val selectedSpanMs = (normEnd - normStart).coerceAtLeast(minClipMs)
    val isTrimmedFromFull = normStart > 100L || (safeTotalMs - normEnd) > 100L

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
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.convert_video_trim_range_label),
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Medium,
                    )
                    Text(
                        text = "${DownloadFormatUtils.formatDuration(normStart)} – ${
                            DownloadFormatUtils.formatDuration(normEnd)
                        } · ${stringResource(R.string.convert_video_trim_result_duration, DownloadFormatUtils.formatDuration(selectedSpanMs))}",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
                if (isTrimmedFromFull) {
                    TextButton(
                        enabled = enabled,
                        onClick = { onRangeChanged(0L, safeTotalMs) },
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                    ) {
                        Text(
                            text = stringResource(R.string.convert_video_trim_reset_full),
                            style = MaterialTheme.typography.labelSmall,
                        )
                    }
                }
            }

            if (safeTotalMs > minClipMs) {
                RangeSlider(
                    value = normStart.toFloat()..normEnd.toFloat(),
                    onValueChange = { range ->
                        val newStart = range.start.roundToLong().coerceIn(0L, (safeTotalMs - minClipMs).coerceAtLeast(0L))
                        val newEnd = range.endInclusive.roundToLong().coerceIn(newStart + minClipMs, safeTotalMs)
                        onRangeChanged(newStart, newEnd)
                    },
                    valueRange = 0f..safeTotalMs.toFloat(),
                    enabled = enabled,
                )

                // Kontrol presisi Awal
                Text(
                    text = stringResource(R.string.convert_video_trim_start_point),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                TimePrecisionControlBar(
                    currentMs = normStart,
                    minMs = 0L,
                    maxMs = (normEnd - minClipMs).coerceAtLeast(0L),
                    enabled = enabled,
                    dialogTitle = stringResource(R.string.convert_jump_to_time_title),
                    buttonPrefix = stringResource(R.string.convert_video_trim_start_short),
                    stepSmallMs = 100L,
                    stepLargeMs = 1_000L,
                    showSubSecond = true,
                    onValueMsChanged = { newStart ->
                        val clamped = newStart.coerceIn(0L, (normEnd - minClipMs).coerceAtLeast(0L))
                        onRangeChanged(clamped, normEnd)
                    },
                )

                // Kontrol presisi Akhir
                Text(
                    text = stringResource(R.string.convert_video_trim_end_point),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                TimePrecisionControlBar(
                    currentMs = normEnd,
                    minMs = (normStart + minClipMs).coerceAtMost(safeTotalMs),
                    maxMs = safeTotalMs,
                    enabled = enabled,
                    dialogTitle = stringResource(R.string.convert_video_trim_end_dialog_title),
                    buttonPrefix = stringResource(R.string.convert_video_trim_end_short),
                    stepSmallMs = 100L,
                    stepLargeMs = 1_000L,
                    showSubSecond = true,
                    onValueMsChanged = { newEnd ->
                        val clamped = newEnd.coerceIn((normStart + minClipMs).coerceAtMost(safeTotalMs), safeTotalMs)
                        onRangeChanged(normStart, clamped)
                    },
                )

                // Tombol cepat ambil posisi preview sebagai Awal / Akhir
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    val previewSecText = String.format(Locale.US, "%.1fs", livePreviewPosMs / 1000.0)
                    OutlinedButton(
                        enabled = enabled && livePreviewPosMs < normEnd - minClipMs,
                        onClick = {
                            val clamped = livePreviewPosMs.coerceIn(0L, (normEnd - minClipMs).coerceAtLeast(0L))
                            onRangeChanged(clamped, normEnd)
                        },
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
                        modifier = Modifier.weight(1f),
                    ) {
                        Text(
                            text = stringResource(R.string.convert_video_trim_set_start_preview, previewSecText),
                            style = MaterialTheme.typography.labelSmall,
                            maxLines = 1,
                        )
                    }
                    OutlinedButton(
                        enabled = enabled && livePreviewPosMs > normStart + minClipMs,
                        onClick = {
                            val clamped = livePreviewPosMs.coerceIn((normStart + minClipMs).coerceAtMost(safeTotalMs), safeTotalMs)
                            onRangeChanged(normStart, clamped)
                        },
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
                        modifier = Modifier.weight(1f),
                    ) {
                        Text(
                            text = stringResource(R.string.convert_video_trim_set_end_preview, previewSecText),
                            style = MaterialTheme.typography.labelSmall,
                            maxLines = 1,
                        )
                    }
                }
            }

            HorizontalDivider(modifier = Modifier.padding(vertical = 2.dp))

            // Mode potong: Lossless Cepat vs Exact Re-encode
            Text(
                text = stringResource(R.string.convert_video_trim_mode_label),
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.Medium,
            )
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(
                    selected = trimMode == VideoTrimMode.FAST_LOSSLESS,
                    enabled = enabled,
                    onClick = { onTrimModeChanged(VideoTrimMode.FAST_LOSSLESS) },
                    label = { Text(stringResource(R.string.convert_video_trim_mode_fast)) },
                )
                FilterChip(
                    selected = trimMode == VideoTrimMode.EXACT_REENCODE,
                    enabled = enabled,
                    onClick = { onTrimModeChanged(VideoTrimMode.EXACT_REENCODE) },
                    label = { Text(stringResource(R.string.convert_video_trim_mode_exact)) },
                )
            }
            Text(
                text = stringResource(
                    if (trimMode == VideoTrimMode.FAST_LOSSLESS) {
                        R.string.convert_video_trim_mode_fast_desc
                    } else {
                        R.string.convert_video_trim_mode_exact_desc
                    }
                ),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            // Opsi Hapus Audio (Mute Video)
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                    Text(
                        text = stringResource(R.string.convert_video_strip_audio_title),
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Medium,
                    )
                    Text(
                        text = stringResource(R.string.convert_video_strip_audio_desc),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(
                    checked = stripAudio,
                    enabled = enabled,
                    onCheckedChange = onStripAudioChanged,
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun QuickConvertVideoCompressPanel(
    probe: QuickConvertMediaProbe,
    selectedPreset: VideoCompressPreset,
    stripAudio: Boolean,
    enabled: Boolean,
    onPresetChanged: (VideoCompressPreset) -> Unit,
    onStripAudioChanged: (Boolean) -> Unit,
) {
    val hasDims = probe.width > 0 && probe.height > 0
    val (dstW, dstH) = if (hasDims) {
        VideoTranscoder.computeCompressedDimensions(probe.width, probe.height, selectedPreset.maxShortSide)
    } else {
        val longSide = (selectedPreset.maxShortSide * 16) / 9
        longSide to selectedPreset.maxShortSide
    }
    val estBytes = VideoTranscoder.estimateCompressedFileSizeBytes(
        durationMs = probe.durationMs,
        srcWidth = probe.width,
        srcHeight = probe.height,
        sourceBitrateBps = probe.bitrateBps,
        preset = selectedPreset,
        stripAudio = stripAudio,
    )
    val savingsPct = if (probe.fileSizeBytes > 0L && estBytes > 0L && estBytes < probe.fileSizeBytes) {
        (((probe.fileSizeBytes - estBytes).toDouble() / probe.fileSizeBytes.toDouble()) * 100.0).roundToInt()
    } else {
        0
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
            Text(
                text = stringResource(R.string.convert_video_compress_preset_label),
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.Medium,
            )

            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                val presets = listOf(
                    VideoCompressPreset.HIGH_1080P to R.string.convert_video_compress_1080p,
                    VideoCompressPreset.BALANCED_720P to R.string.convert_video_compress_720p,
                    VideoCompressPreset.SOCIAL_480P to R.string.convert_video_compress_480p,
                    VideoCompressPreset.COMPACT_360P to R.string.convert_video_compress_360p,
                )
                presets.forEach { (preset, labelRes) ->
                    FilterChip(
                        selected = selectedPreset == preset,
                        enabled = enabled,
                        onClick = { onPresetChanged(preset) },
                        label = { Text(stringResource(labelRes)) },
                    )
                }
            }

            val presetDescRes = when (selectedPreset) {
                VideoCompressPreset.HIGH_1080P -> R.string.convert_video_compress_1080p_desc
                VideoCompressPreset.BALANCED_720P -> R.string.convert_video_compress_720p_desc
                VideoCompressPreset.SOCIAL_480P -> R.string.convert_video_compress_480p_desc
                VideoCompressPreset.COMPACT_360P -> R.string.convert_video_compress_360p_desc
            }
            Text(
                text = stringResource(presetDescRes),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            // Kartu Estimasi Ukuran & Resolusi Output
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(3.dp),
                ) {
                    if (hasDims) {
                        Text(
                            text = stringResource(
                                R.string.convert_video_compress_resolution_preview,
                                "${probe.width}×${probe.height}",
                                "${dstW}×${dstH}",
                            ),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                        )
                    }
                    if (estBytes > 0L) {
                        val estFormatted = DownloadFormatUtils.formatBytes(estBytes)
                        val sizeText = if (probe.fileSizeBytes > 0L) {
                            val origFormatted = DownloadFormatUtils.formatBytes(probe.fileSizeBytes)
                            if (savingsPct > 0) {
                                stringResource(
                                    R.string.convert_video_compress_size_savings,
                                    origFormatted,
                                    estFormatted,
                                    savingsPct,
                                )
                            } else {
                                stringResource(
                                    R.string.convert_video_compress_size_compare,
                                    origFormatted,
                                    estFormatted,
                                )
                            }
                        } else {
                            stringResource(R.string.convert_video_compress_size_est_only, estFormatted)
                        }
                        Text(
                            text = sizeText,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                }
            }

            // Opsi Hapus Audio (Mute Video)
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                    Text(
                        text = stringResource(R.string.convert_video_strip_audio_title),
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Medium,
                    )
                    Text(
                        text = stringResource(R.string.convert_video_strip_audio_desc),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(
                    checked = stripAudio,
                    enabled = enabled,
                    onCheckedChange = onStripAudioChanged,
                )
            }
        }
    }
}
