package com.suzu.downloader.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.OndemandVideo
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.suzu.downloader.R
import com.suzu.downloader.data.preferences.UserPreferencesRepository
import com.suzu.downloader.service.PlaybackService
import kotlin.math.abs
import kotlin.math.roundToInt

private data class MixerPreset(
    val labelRes: Int,
    val musicVolume: Float,
    val streamVolume: Float,
)

private val MIXER_PRESETS = listOf(
    MixerPreset(R.string.audio_mixer_preset_music_focus, 1.0f, 0.15f),
    MixerPreset(R.string.audio_mixer_preset_balanced, 0.75f, 0.55f),
    MixerPreset(R.string.audio_mixer_preset_mute_stream, 1.0f, 0.0f),
    MixerPreset(R.string.audio_mixer_preset_normal, 1.0f, 1.0f),
)

/**
 * Bottom sheet pengatur volume terpisah (Split Audio Mixer) antara pemutar musik latar
 * (`PlaybackService`) dan pemutar streaming/video (`MediaViewerScreen` & `BrowserActivity`).
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun AudioMixerBottomSheet(
    onDismiss: () -> Unit,
    onStreamVolumeChanged: ((Float) -> Unit)? = null,
) {
    val context = LocalContext.current
    val musicVolume by remember {
        UserPreferencesRepository.observeMusicVolume(context)
    }.collectAsState()
    val streamVolume by remember {
        UserPreferencesRepository.observeStreamVolume(context)
    }.collectAsState()
    val mixModeEnabled by remember {
        UserPreferencesRepository.observeAudioMixModeEnabled(context)
    }.collectAsState()
    val musicState by PlaybackService.playbackState.collectAsState()

    var lastNonZeroMusicVol by remember {
        mutableFloatStateOf(if (musicVolume > 0.02f) musicVolume else 1.0f)
    }
    var lastNonZeroStreamVol by remember {
        mutableFloatStateOf(if (streamVolume > 0.02f) streamVolume else 1.0f)
    }

    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scrollState = rememberScrollState()
    val maxSheetHeight = (LocalConfiguration.current.screenHeightDp * 0.85f).dp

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
                .preventSheetBounceOnScroll { scrollState.canScrollBackward }
                .verticalScroll(
                    state = scrollState,
                    overscrollEffect = null,
                )
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    imageVector = Icons.Default.Tune,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(24.dp),
                )
                Spacer(modifier = Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.audio_mixer_title),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        text = stringResource(R.string.audio_mixer_subtitle),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                TextButton(
                    onClick = {
                        lastNonZeroMusicVol = 1.0f
                        lastNonZeroStreamVol = 1.0f
                        UserPreferencesRepository.saveMusicVolumeSync(context, 1.0f)
                        UserPreferencesRepository.saveStreamVolumeSync(context, 1.0f)
                        onStreamVolumeChanged?.invoke(1.0f)
                    },
                    enabled = abs(musicVolume - 1.0f) > 0.01f || abs(streamVolume - 1.0f) > 0.01f,
                ) {
                    Text(stringResource(R.string.audio_mixer_reset))
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                MIXER_PRESETS.forEach { preset ->
                    val isSelected = abs(musicVolume - preset.musicVolume) < 0.03f &&
                        abs(streamVolume - preset.streamVolume) < 0.03f
                    FilterChip(
                        selected = isSelected,
                        onClick = {
                            if (preset.musicVolume > 0.02f) lastNonZeroMusicVol = preset.musicVolume
                            if (preset.streamVolume > 0.02f) lastNonZeroStreamVol = preset.streamVolume
                            UserPreferencesRepository.saveMusicVolumeSync(context, preset.musicVolume)
                            UserPreferencesRepository.saveStreamVolumeSync(context, preset.streamVolume)
                            onStreamVolumeChanged?.invoke(preset.streamVolume)
                        },
                        label = { Text(stringResource(preset.labelRes)) },
                    )
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            // Channel 1: Musik Latar
            MixerChannelCard(
                icon = Icons.Default.MusicNote,
                title = stringResource(R.string.audio_mixer_music_channel),
                subtitle = if (musicState.isActive) {
                    musicState.title.ifBlank { stringResource(R.string.mini_player_playing) }
                } else {
                    stringResource(R.string.audio_mixer_music_idle)
                },
                volume = musicVolume,
                onVolumeChange = { vol ->
                    if (vol > 0.02f) lastNonZeroMusicVol = vol
                    UserPreferencesRepository.saveMusicVolumeSync(context, vol)
                },
                onToggleMute = {
                    val next = if (musicVolume > 0.02f) {
                        lastNonZeroMusicVol = musicVolume
                        0f
                    } else {
                        lastNonZeroMusicVol.coerceAtLeast(0.2f)
                    }
                    UserPreferencesRepository.saveMusicVolumeSync(context, next)
                },
                trailingAction = if (musicState.isActive) {
                    {
                        IconButton(
                            onClick = { PlaybackService.togglePlayPause() },
                            modifier = Modifier.size(34.dp),
                        ) {
                            Icon(
                                imageVector = if (musicState.isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                                contentDescription = stringResource(
                                    if (musicState.isPlaying) R.string.action_pause else R.string.watch_queue_play
                                ),
                                tint = MaterialTheme.colorScheme.primary,
                            )
                        }
                    }
                } else null,
            )

            Spacer(modifier = Modifier.height(10.dp))

            // Channel 2: Streaming / Video
            MixerChannelCard(
                icon = Icons.Default.OndemandVideo,
                title = stringResource(R.string.audio_mixer_stream_channel),
                subtitle = stringResource(R.string.audio_mixer_stream_desc),
                volume = streamVolume,
                onVolumeChange = { vol ->
                    if (vol > 0.02f) lastNonZeroStreamVol = vol
                    UserPreferencesRepository.saveStreamVolumeSync(context, vol)
                    onStreamVolumeChanged?.invoke(vol)
                },
                onToggleMute = {
                    val next = if (streamVolume > 0.02f) {
                        lastNonZeroStreamVol = streamVolume
                        0f
                    } else {
                        lastNonZeroStreamVol.coerceAtLeast(0.2f)
                    }
                    UserPreferencesRepository.saveStreamVolumeSync(context, next)
                    onStreamVolumeChanged?.invoke(next)
                },
            )

            HorizontalDivider(modifier = Modifier.padding(vertical = 14.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.audio_mixer_mix_mode_title),
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        text = stringResource(R.string.audio_mixer_mix_mode_desc),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Spacer(modifier = Modifier.width(12.dp))
                Switch(
                    checked = mixModeEnabled,
                    onCheckedChange = { enabled ->
                        UserPreferencesRepository.saveAudioMixModeEnabledSync(context, enabled)
                    },
                )
            }
        }
    }
}

@Composable
private fun MixerChannelCard(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    subtitle: String,
    volume: Float,
    onVolumeChange: (Float) -> Unit,
    onToggleMute: () -> Unit,
    trailingAction: (@Composable () -> Unit)? = null,
) {
    val percent = (volume.coerceIn(0f, 1f) * 100f).roundToInt()
    val isMuted = percent == 0
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(20.dp),
                )
                Spacer(modifier = Modifier.width(8.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (trailingAction != null) {
                    trailingAction()
                }
                Text(
                    text = "$percent%",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Bold,
                    color = if (isMuted) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(start = 6.dp),
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(
                    onClick = onToggleMute,
                    modifier = Modifier.size(34.dp),
                ) {
                    Icon(
                        imageVector = if (isMuted) {
                            Icons.AutoMirrored.Filled.VolumeOff
                        } else {
                            Icons.AutoMirrored.Filled.VolumeUp
                        },
                        contentDescription = stringResource(
                            if (isMuted) R.string.audio_mixer_unmute else R.string.audio_mixer_mute
                        ),
                        tint = if (isMuted) {
                            MaterialTheme.colorScheme.error
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        modifier = Modifier.size(20.dp),
                    )
                }
                Slider(
                    value = volume.coerceIn(0f, 1f),
                    onValueChange = onVolumeChange,
                    valueRange = 0f..1f,
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}
