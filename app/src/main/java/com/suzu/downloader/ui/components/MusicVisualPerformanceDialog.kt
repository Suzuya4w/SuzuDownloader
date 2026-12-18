package com.suzu.downloader.ui.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.suzu.downloader.R
import com.suzu.downloader.data.preferences.MusicVisualPerformanceMode
import com.suzu.downloader.util.DevicePerformanceUtils
import com.suzu.downloader.util.MusicVisualPerformanceTier

@Composable
fun musicVisualPerformanceModeLabel(
    mode: MusicVisualPerformanceMode,
    includeAutoTierHint: Boolean = false,
): String {
    val context = LocalContext.current
    return when (mode) {
        MusicVisualPerformanceMode.AUTO -> {
            val base = stringResource(R.string.music_visual_perf_auto)
            if (!includeAutoTierHint) {
                base
            } else {
                val detected = remember(context) { DevicePerformanceUtils.detectAutoTier(context) }
                val tierLabel = when (detected) {
                    MusicVisualPerformanceTier.HIGH -> stringResource(R.string.music_visual_perf_high)
                    MusicVisualPerformanceTier.BALANCED -> stringResource(R.string.music_visual_perf_balanced)
                    MusicVisualPerformanceTier.LOW_END -> stringResource(R.string.music_visual_perf_low_end)
                }
                "$base ($tierLabel)"
            }
        }
        MusicVisualPerformanceMode.HIGH -> stringResource(R.string.music_visual_perf_high)
        MusicVisualPerformanceMode.BALANCED -> stringResource(R.string.music_visual_perf_balanced)
        MusicVisualPerformanceMode.LOW_END -> stringResource(R.string.music_visual_perf_low_end)
    }
}

@Composable
fun MusicVisualPerformanceModeDialog(
    currentMode: MusicVisualPerformanceMode,
    onSelectMode: (MusicVisualPerformanceMode) -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val autoDetectedTier = remember(context) { DevicePerformanceUtils.detectAutoTier(context) }
    val detectedTierLabel = when (autoDetectedTier) {
        MusicVisualPerformanceTier.HIGH -> stringResource(R.string.music_visual_perf_high)
        MusicVisualPerformanceTier.BALANCED -> stringResource(R.string.music_visual_perf_balanced)
        MusicVisualPerformanceTier.LOW_END -> stringResource(R.string.music_visual_perf_low_end)
    }

    val options = listOf(
        Triple(
            MusicVisualPerformanceMode.AUTO,
            stringResource(R.string.music_visual_perf_auto),
            stringResource(R.string.music_visual_perf_auto_desc, detectedTierLabel),
        ),
        Triple(
            MusicVisualPerformanceMode.HIGH,
            stringResource(R.string.music_visual_perf_high),
            stringResource(R.string.music_visual_perf_high_desc),
        ),
        Triple(
            MusicVisualPerformanceMode.BALANCED,
            stringResource(R.string.music_visual_perf_balanced),
            stringResource(R.string.music_visual_perf_balanced_desc),
        ),
        Triple(
            MusicVisualPerformanceMode.LOW_END,
            stringResource(R.string.music_visual_perf_low_end),
            stringResource(R.string.music_visual_perf_low_end_desc),
        ),
    )

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = stringResource(R.string.music_visual_perf_title),
                fontWeight = FontWeight.Bold,
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = stringResource(R.string.music_visual_perf_dialog_subtitle),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(modifier = Modifier.height(4.dp))
                options.forEach { (mode, title, desc) ->
                    val selected = mode == currentMode
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = if (selected) {
                            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
                        } else {
                            MaterialTheme.colorScheme.surfaceContainerLow
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .clickable { onSelectMode(mode) },
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 10.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            RadioButton(
                                selected = selected,
                                onClick = { onSelectMode(mode) },
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = title,
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                )
                                Text(
                                    text = desc,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.close))
            }
        },
    )
}
