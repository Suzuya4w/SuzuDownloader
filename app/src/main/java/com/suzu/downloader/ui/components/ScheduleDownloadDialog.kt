package com.suzu.downloader.ui.components

import android.app.DatePickerDialog
import android.app.TimePickerDialog
import android.text.format.DateFormat
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Alarm
import androidx.compose.material.icons.filled.BatteryAlert
import androidx.compose.material.icons.filled.CalendarToday
import androidx.compose.material.icons.filled.CellTower
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.suzu.downloader.R
import com.suzu.downloader.util.BatteryOptimizationHelper
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

enum class SchedulePreset {
    ONE_AM,
    TWO_AM,
    PLUS_ONE_HOUR,
    PLUS_THREE_HOURS,
    CUSTOM,
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ScheduleDownloadDialog(
    itemCount: Int,
    onDismiss: () -> Unit,
    onConfirmSchedule: (targetTimestamp: Long, networkRequirement: String) -> Unit,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    // Cek status penghemat baterai sistem (Doze mode) secara dinamis
    var isBatteryOptimized by remember {
        mutableStateOf(BatteryOptimizationHelper.isBatteryOptimized(context))
    }
    var showBatteryConfirmDialog by remember { mutableStateOf(false) }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                isBatteryOptimized = BatteryOptimizationHelper.isBatteryOptimized(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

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
            SchedulePreset.CUSTOM -> System.currentTimeMillis()
        }
    }

    var selectedPreset by remember { mutableStateOf(SchedulePreset.ONE_AM) }
    var selectedTimestamp by remember { mutableLongStateOf(calculatePresetTimestamp(SchedulePreset.ONE_AM)) }
    var networkRequirement by remember { mutableStateOf("WIFI_ONLY") } // "ANY" atau "WIFI_ONLY"

    val timeFormatter = remember { SimpleDateFormat("EEEE, dd MMM • HH:mm", Locale.getDefault()) }
    val hourMinuteFormatter = remember { SimpleDateFormat("HH:mm", Locale.getDefault()) }

    val formattedTargetTime = remember(selectedTimestamp) {
        timeFormatter.format(Date(selectedTimestamp))
    }
    val customTimeFormatted = remember(selectedTimestamp) {
        val nowCal = Calendar.getInstance()
        val targetCal = Calendar.getInstance().apply { timeInMillis = selectedTimestamp }
        val isToday = nowCal.get(Calendar.YEAR) == targetCal.get(Calendar.YEAR) &&
                nowCal.get(Calendar.DAY_OF_YEAR) == targetCal.get(Calendar.DAY_OF_YEAR)
        nowCal.add(Calendar.DAY_OF_YEAR, 1)
        val isTomorrow = nowCal.get(Calendar.YEAR) == targetCal.get(Calendar.YEAR) &&
                nowCal.get(Calendar.DAY_OF_YEAR) == targetCal.get(Calendar.DAY_OF_YEAR)

        val timeStr = hourMinuteFormatter.format(Date(selectedTimestamp))
        when {
            isToday -> timeStr
            isTomorrow -> "$timeStr (+1h)"
            else -> SimpleDateFormat("dd MMM, HH:mm", Locale.getDefault()).format(Date(selectedTimestamp))
        }
    }

    fun showCustomDateTimePicker() {
        val initialCal = Calendar.getInstance().apply { timeInMillis = selectedTimestamp }
        val is24Hour = DateFormat.is24HourFormat(context)

        // 1. Munculkan DatePickerDialog (bebas pilih tanggal hari ini, esok, minggu depan, dll.)
        val datePickerDialog = DatePickerDialog(
            context,
            { _, year, month, dayOfMonth ->
                // 2. Begitu tanggal dipilih, langsung buka TimePickerDialog untuk menentukan jam & menit
                val timePickerDialog = TimePickerDialog(
                    context,
                    { _, hourOfDay, minute ->
                        val targetCal = Calendar.getInstance().apply {
                            set(Calendar.YEAR, year)
                            set(Calendar.MONTH, month)
                            set(Calendar.DAY_OF_MONTH, dayOfMonth)
                            set(Calendar.HOUR_OF_DAY, hourOfDay)
                            set(Calendar.MINUTE, minute)
                            set(Calendar.SECOND, 0)
                            set(Calendar.MILLISECOND, 0)
                        }
                        if (targetCal.timeInMillis <= System.currentTimeMillis()) {
                            targetCal.timeInMillis = System.currentTimeMillis() + 60 * 1000L
                        }
                        selectedTimestamp = targetCal.timeInMillis
                        selectedPreset = SchedulePreset.CUSTOM
                    },
                    initialCal.get(Calendar.HOUR_OF_DAY),
                    initialCal.get(Calendar.MINUTE),
                    is24Hour,
                )
                timePickerDialog.show()
            },
            initialCal.get(Calendar.YEAR),
            initialCal.get(Calendar.MONTH),
            initialCal.get(Calendar.DAY_OF_MONTH),
        )
        // Batasi tanggal minimal adalah hari ini agar tidak memilih masa lalu
        datePickerDialog.datePicker.minDate = System.currentTimeMillis() - 1000L
        datePickerDialog.show()
    }

    // Dialog Konfirmasi Khusus Baterai jika pengguna langsung menekan Konfirmasi tanpa mengecualikan baterai
    if (showBatteryConfirmDialog) {
        AlertDialog(
            onDismissRequest = { showBatteryConfirmDialog = false },
            icon = {
                Icon(
                    imageVector = Icons.Default.BatteryAlert,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.tertiary,
                    modifier = Modifier.size(32.dp),
                )
            },
            title = {
                Text(
                    text = stringResource(R.string.schedule_battery_dialog_title),
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                )
            },
            text = {
                Text(
                    text = stringResource(R.string.schedule_battery_dialog_desc, formattedTargetTime),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        showBatteryConfirmDialog = false
                        BatteryOptimizationHelper.requestIgnoreBatteryOptimization(context)
                        onConfirmSchedule(selectedTimestamp, networkRequirement)
                    },
                    shape = RoundedCornerShape(12.dp),
                ) {
                    Text(stringResource(R.string.schedule_battery_dialog_confirm))
                }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        showBatteryConfirmDialog = false
                        onConfirmSchedule(selectedTimestamp, networkRequirement)
                    },
                ) {
                    Text(stringResource(R.string.schedule_battery_dialog_skip))
                }
            },
        )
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
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
            ) {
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
                    FilterChip(
                        selected = selectedPreset == SchedulePreset.CUSTOM,
                        onClick = { showCustomDateTimePicker() },
                        label = {
                            Text(
                                if (selectedPreset == SchedulePreset.CUSTOM) {
                                    stringResource(R.string.schedule_preset_custom_val, customTimeFormatted)
                                } else {
                                    stringResource(R.string.schedule_preset_custom)
                                }
                            )
                        },
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Default.CalendarToday,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                            )
                        },
                    )
                }

                Spacer(modifier = Modifier.height(10.dp))

                // Kartu Ringkasan Target Waktu (Interaktif: bisa ditekan untuk langsung atur tanggal & jam)
                Surface(
                    onClick = { showCustomDateTimePicker() },
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.weight(1f, fill = false),
                        ) {
                            Icon(
                                imageVector = Icons.Default.Alarm,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                                tint = MaterialTheme.colorScheme.primary,
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = formattedTargetTime,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                fontWeight = FontWeight.Bold,
                            )
                        }
                        Text(
                            text = stringResource(R.string.schedule_change_time),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(start = 8.dp),
                        )
                    }
                }

                Spacer(modifier = Modifier.height(14.dp))

                Text(
                    text = stringResource(R.string.schedule_network_label),
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                )

                Spacer(modifier = Modifier.height(6.dp))

                // Tombol Syarat Jaringan: masing-masing 50% width sehingga teks tidak pernah tertekan vertikal
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    FilterChip(
                        selected = networkRequirement == "WIFI_ONLY",
                        onClick = { networkRequirement = "WIFI_ONLY" },
                        label = {
                            Text(
                                text = stringResource(R.string.schedule_network_wifi),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.fillMaxWidth(),
                                textAlign = TextAlign.Center,
                            )
                        },
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Default.Wifi,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                            )
                        },
                        modifier = Modifier.weight(1f),
                    )
                    FilterChip(
                        selected = networkRequirement == "ANY",
                        onClick = { networkRequirement = "ANY" },
                        label = {
                            Text(
                                text = stringResource(R.string.schedule_network_any),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.fillMaxWidth(),
                                textAlign = TextAlign.Center,
                            )
                        },
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Default.CellTower,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                            )
                        },
                        modifier = Modifier.weight(1f),
                    )
                }

                Spacer(modifier = Modifier.height(4.dp))

                Text(
                    text = if (networkRequirement == "WIFI_ONLY") {
                        stringResource(R.string.schedule_network_wifi_hint)
                    } else {
                        stringResource(R.string.schedule_network_any_hint)
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.75f),
                    fontSize = 11.sp,
                )

                // Kartu Peringatan Pengoptimalan Baterai Sistem (Tampil hanya jika aplikasi dibatasi oleh sistem)
                if (isBatteryOptimized) {
                    Spacer(modifier = Modifier.height(12.dp))
                    Surface(
                        onClick = { BatteryOptimizationHelper.requestIgnoreBatteryOptimization(context) },
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.45f),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.tertiary.copy(alpha = 0.35f)),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(
                                imageVector = Icons.Default.BatteryAlert,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.tertiary,
                                modifier = Modifier.size(20.dp),
                            )
                            Spacer(modifier = Modifier.width(10.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = stringResource(R.string.schedule_battery_warning_title),
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onTertiaryContainer,
                                )
                                Text(
                                    text = stringResource(R.string.schedule_battery_warning_desc),
                                    style = MaterialTheme.typography.bodySmall,
                                    fontSize = 11.sp,
                                    color = MaterialTheme.colorScheme.onTertiaryContainer.copy(alpha = 0.85f),
                                )
                            }
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = stringResource(R.string.schedule_battery_action_allow),
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.tertiary,
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    if (isBatteryOptimized) {
                        showBatteryConfirmDialog = true
                    } else {
                        onConfirmSchedule(selectedTimestamp, networkRequirement)
                    }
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
