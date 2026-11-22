package com.suzu.downloader.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Alarm
import androidx.compose.material.icons.filled.CellTower
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.suzu.downloader.R
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

enum class SchedulePreset {
    ONE_AM,
    TWO_AM,
    PLUS_ONE_HOUR,
    PLUS_THREE_HOURS,
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ScheduleDownloadDialog(
    itemCount: Int,
    onDismiss: () -> Unit,
    onConfirmSchedule: (targetTimestamp: Long, networkRequirement: String) -> Unit,
) {
    // Menghitung preset waktu
    fun calculatePresetTimestamp(preset: SchedulePreset): Long {
        val calendar = Calendar.getInstance()
        return when (preset) {
            SchedulePreset.PLUS_ONE_HOUR -> System.currentTimeMillis() + 60 * 60 * 1000L
            SchedulePreset.PLUS_THREE_HOURS -> System.currentTimeMillis() + 3 * 60 * 60 * 1000L
            SchedulePreset.ONE_AM -> {
                calendar.set(Calendar.HOUR_OF_DAY, 1)
                calendar.set(Calendar.MINUTE, 0)
                calendar.set(Calendar.SECOND, 0)
                calendar.set(Calendar.MILLISECOND, 0)
                if (calendar.timeInMillis <= System.currentTimeMillis()) {
                    calendar.add(Calendar.DAY_OF_YEAR, 1)
                }
                calendar.timeInMillis
            }
            SchedulePreset.TWO_AM -> {
                calendar.set(Calendar.HOUR_OF_DAY, 2)
                calendar.set(Calendar.MINUTE, 0)
                calendar.set(Calendar.SECOND, 0)
                calendar.set(Calendar.MILLISECOND, 0)
                if (calendar.timeInMillis <= System.currentTimeMillis()) {
                    calendar.add(Calendar.DAY_OF_YEAR, 1)
                }
                calendar.timeInMillis
            }
        }
    }

    var selectedPreset by remember { mutableStateOf(SchedulePreset.ONE_AM) }
    var selectedTimestamp by remember { mutableLongStateOf(calculatePresetTimestamp(SchedulePreset.ONE_AM)) }
    var networkRequirement by remember { mutableStateOf("WIFI_ONLY") } // "ANY" atau "WIFI_ONLY"

    val timeFormatter = remember { SimpleDateFormat("EEEE, dd MMM • HH:mm", Locale.getDefault()) }
    val formattedTargetTime = remember(selectedTimestamp) {
        timeFormatter.format(Date(selectedTimestamp))
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        icon = {
            Icon(
                imageVector = Icons.Default.Schedule,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(28.dp),
            )
        },
        title = {
            Text(
                text = stringResource(R.string.schedule_download_title),
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
            )
        },
        text = {
            Column(modifier = Modifier.fillMaxWidth()) {
                Text(
                    text = stringResource(R.string.schedule_download_desc),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )

                Spacer(modifier = Modifier.height(14.dp))

                Text(
                    text = stringResource(R.string.schedule_target_time),
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                )

                Spacer(modifier = Modifier.height(6.dp))

                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    FilterChip(
                        selected = selectedPreset == SchedulePreset.ONE_AM,
                        onClick = {
                            selectedPreset = SchedulePreset.ONE_AM
                            selectedTimestamp = calculatePresetTimestamp(SchedulePreset.ONE_AM)
                        },
                        label = { Text(stringResource(R.string.schedule_preset_1am)) },
                    )
                    FilterChip(
                        selected = selectedPreset == SchedulePreset.TWO_AM,
                        onClick = {
                            selectedPreset = SchedulePreset.TWO_AM
                            selectedTimestamp = calculatePresetTimestamp(SchedulePreset.TWO_AM)
                        },
                        label = { Text(stringResource(R.string.schedule_preset_2am)) },
                    )
                    FilterChip(
                        selected = selectedPreset == SchedulePreset.PLUS_ONE_HOUR,
                        onClick = {
                            selectedPreset = SchedulePreset.PLUS_ONE_HOUR
                            selectedTimestamp = calculatePresetTimestamp(SchedulePreset.PLUS_ONE_HOUR)
                        },
                        label = { Text(stringResource(R.string.schedule_preset_1h)) },
                    )
                    FilterChip(
                        selected = selectedPreset == SchedulePreset.PLUS_THREE_HOURS,
                        onClick = {
                            selectedPreset = SchedulePreset.PLUS_THREE_HOURS
                            selectedTimestamp = calculatePresetTimestamp(SchedulePreset.PLUS_THREE_HOURS)
                        },
                        label = { Text(stringResource(R.string.schedule_preset_3h)) },
                    )
                }

                Spacer(modifier = Modifier.height(8.dp))

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Icon(
                        imageVector = Icons.Default.Alarm,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                        tint = MaterialTheme.colorScheme.primary,
                    )
                    Spacer(modifier = Modifier.padding(horizontal = 4.dp))
                    Text(
                        text = formattedTargetTime,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary,
                        fontWeight = FontWeight.Bold,
                    )
                }

                Spacer(modifier = Modifier.height(14.dp))

                Text(
                    text = stringResource(R.string.schedule_network_label),
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                )

                Spacer(modifier = Modifier.height(6.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    FilterChip(
                        selected = networkRequirement == "WIFI_ONLY",
                        onClick = { networkRequirement = "WIFI_ONLY" },
                        label = { Text(stringResource(R.string.schedule_network_wifi)) },
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Default.Wifi,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                            )
                        },
                    )
                    FilterChip(
                        selected = networkRequirement == "ANY",
                        onClick = { networkRequirement = "ANY" },
                        label = { Text(stringResource(R.string.schedule_network_any)) },
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Default.CellTower,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                            )
                        },
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    onConfirmSchedule(selectedTimestamp, networkRequirement)
                },
                shape = RoundedCornerShape(12.dp),
            ) {
                Text(stringResource(R.string.schedule_action_confirm))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.cancel))
            }
        },
    )
}
