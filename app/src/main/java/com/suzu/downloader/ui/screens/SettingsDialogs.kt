package com.suzu.downloader.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.suzu.downloader.R
import com.suzu.downloader.downloader.BandwidthLimiter
import com.suzu.downloader.scraper.YouTubeScraper
import com.suzu.downloader.util.FileNameFormatter
import java.util.Locale

@Composable
internal fun SpeedLimitDialog(
    currentSpeedLimitBytesPerSec: Long,
    onDismiss: () -> Unit,
    onConfirm: (Long) -> Unit,
) {
    val speedPresets = listOf(
        0L to stringResource(R.string.speed_unlimited),
        BandwidthLimiter.LIMIT_512_KB to "512 KB/s",
        BandwidthLimiter.LIMIT_1_MB to "1 MB/s",
        BandwidthLimiter.LIMIT_2_MB to "2 MB/s",
        BandwidthLimiter.LIMIT_5_MB to "5 MB/s",
        BandwidthLimiter.LIMIT_10_MB to "10 MB/s",
    )
    val initialIsPreset = speedPresets.any { it.first == currentSpeedLimitBytesPerSec }
    var isCustomMode by remember { mutableStateOf(!initialIsPreset && currentSpeedLimitBytesPerSec > 0L) }
    var selectedSpeed by remember { mutableStateOf(currentSpeedLimitBytesPerSec) }

    var customInputValue by remember {
        mutableStateOf(
            if (!initialIsPreset && currentSpeedLimitBytesPerSec > 0L) {
                val bytes = currentSpeedLimitBytesPerSec
                if (bytes % (1024L * 1024L) == 0L) {
                    (bytes / (1024L * 1024L)).toString()
                } else if (bytes >= 1024L * 1024L) {
                    String.format(Locale.US, "%.1f", bytes / (1024.0 * 1024.0))
                } else {
                    (bytes / 1024L).toString()
                }
            } else ""
        )
    }
    var customUnitMb by remember {
        mutableStateOf(
            if (!initialIsPreset && currentSpeedLimitBytesPerSec > 0L) {
                currentSpeedLimitBytesPerSec >= 1024L * 1024L
            } else true
        )
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.speed_limiter_title)) },
        text = {
            Column {
                Text(
                    text = stringResource(R.string.speed_limiter_desc),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(modifier = Modifier.height(12.dp))
                speedPresets.forEach { (bytes, label) ->
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                isCustomMode = false
                                selectedSpeed = bytes
                            }
                            .padding(vertical = 4.dp),
                    ) {
                        RadioButton(
                            selected = !isCustomMode && selectedSpeed == bytes,
                            onClick = {
                                isCustomMode = false
                                selectedSpeed = bytes
                            },
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(text = label, style = MaterialTheme.typography.bodyMedium)
                    }
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { isCustomMode = true }
                        .padding(vertical = 4.dp),
                ) {
                    RadioButton(
                        selected = isCustomMode,
                        onClick = { isCustomMode = true },
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(text = stringResource(R.string.speed_custom), style = MaterialTheme.typography.bodyMedium)
                }

                if (isCustomMode) {
                    Spacer(modifier = Modifier.height(8.dp))
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 32.dp),
                    ) {
                        OutlinedTextField(
                            value = customInputValue,
                            onValueChange = { input ->
                                customInputValue = input.filter { it.isDigit() || it == '.' }
                            },
                            label = { Text(stringResource(R.string.speed_custom_label)) },
                            placeholder = { Text(stringResource(R.string.speed_custom_hint)) },
                            modifier = Modifier.fillMaxWidth(),
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            trailingIcon = {
                                Text(
                                    text = if (customUnitMb) "MB/s" else "KB/s",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.padding(end = 12.dp),
                                )
                            },
                        )

                        Spacer(modifier = Modifier.height(8.dp))

                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Text(
                                text = stringResource(R.string.speed_unit_label),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            FilterChip(
                                selected = !customUnitMb,
                                onClick = { customUnitMb = false },
                                label = { Text(stringResource(R.string.speed_unit_kb)) },
                            )
                            FilterChip(
                                selected = customUnitMb,
                                onClick = { customUnitMb = true },
                                label = { Text(stringResource(R.string.speed_unit_mb)) },
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            val isCustomValid = if (isCustomMode) {
                val num = customInputValue.toDoubleOrNull()
                num != null && num > 0.0
            } else true

            TextButton(
                enabled = isCustomValid,
                onClick = {
                    val finalSpeedBytes = if (isCustomMode) {
                        val num = customInputValue.toDoubleOrNull() ?: 0.0
                        val multiplier = if (customUnitMb) 1024L * 1024L else 1024L
                        (num * multiplier).toLong().coerceAtLeast(1024L)
                    } else {
                        selectedSpeed
                    }
                    onConfirm(finalSpeedBytes)
                },
            ) {
                Text(stringResource(R.string.action_save))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.cancel))
            }
        },
    )
}

@Composable
internal fun MaxConcurrentDownloadsDialog(
    currentMaxConcurrent: Int,
    onDismiss: () -> Unit,
    onConfirm: (Int) -> Unit,
) {
    val options = listOf(
        1 to R.string.max_concurrent_option_1,
        2 to R.string.max_concurrent_option_2,
        3 to R.string.max_concurrent_option_3,
        4 to R.string.max_concurrent_option_4,
        5 to R.string.max_concurrent_option_5,
    )
    var selectedConcurrent by remember { mutableStateOf(currentMaxConcurrent) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.max_concurrent_dialog_title)) },
        text = {
            Column {
                options.forEach { (count, stringRes) ->
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { selectedConcurrent = count }
                            .padding(vertical = 4.dp),
                    ) {
                        RadioButton(
                            selected = selectedConcurrent == count,
                            onClick = { selectedConcurrent = count },
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = stringResource(stringRes),
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(selectedConcurrent) }) {
                Text(stringResource(R.string.action_save))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.cancel))
            }
        },
    )
}

@Composable
internal fun DownloadThreadsDialog(
    currentThreads: Int,
    onDismiss: () -> Unit,
    onConfirm: (Int) -> Unit,
) {
    val threadOptions = listOf(
        Triple(1, R.string.threads_option_1_title, R.string.threads_option_1_desc),
        Triple(4, R.string.threads_option_4_title, R.string.threads_option_4_desc),
        Triple(8, R.string.threads_option_8_title, R.string.threads_option_8_desc),
        Triple(16, R.string.threads_option_16_title, R.string.threads_option_16_desc),
    )
    var selectedThreads by remember { mutableStateOf(currentThreads) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = stringResource(R.string.download_threads_dialog_title),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
            )
        },
        text = {
            Column(modifier = Modifier.fillMaxWidth()) {
                threadOptions.forEach { (count, titleRes, descRes) ->
                    val isSelected = selectedThreads == count
                    Row(
                        verticalAlignment = Alignment.Top,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .clickable { selectedThreads = count }
                            .padding(vertical = 8.dp, horizontal = 4.dp),
                    ) {
                        RadioButton(
                            selected = isSelected,
                            onClick = { selectedThreads = count },
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = stringResource(titleRes),
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.SemiBold,
                                color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                            )
                            Spacer(modifier = Modifier.height(2.dp))
                            Text(
                                text = stringResource(descRes),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(selectedThreads) }) {
                Text(stringResource(R.string.action_save))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.cancel))
            }
        },
    )
}

@Composable
internal fun FileNamingDialog(
    currentTemplate: String,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit,
) {
    var selectedTemplate by remember { mutableStateOf(currentTemplate) }
    var isCustom by remember {
        mutableStateOf(!FileNameFormatter.AVAILABLE_PRESETS.contains(currentTemplate))
    }

    val presets = listOf(
        FileNameFormatter.DEFAULT_TEMPLATE to stringResource(R.string.file_naming_preset_default),
        FileNameFormatter.PRESET_CLEAN to stringResource(R.string.file_naming_preset_clean),
        FileNameFormatter.PRESET_PLATFORM_TITLE to stringResource(R.string.file_naming_preset_platform_title),
        FileNameFormatter.PRESET_AUTHOR_TITLE to stringResource(R.string.file_naming_preset_author_title),
        FileNameFormatter.PRESET_TITLE_QUALITY to stringResource(R.string.file_naming_preset_title_quality),
        FileNameFormatter.PRESET_DETAILED to stringResource(R.string.file_naming_preset_detailed),
    )

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(text = stringResource(R.string.file_naming_dialog_title)) },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
            ) {
                presets.forEach { (preset, label) ->
                    val isSelected = !isCustom && selectedTemplate == preset
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .clickable {
                                isCustom = false
                                selectedTemplate = preset
                            }
                            .padding(vertical = 4.dp, horizontal = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(
                            selected = isSelected,
                            onClick = {
                                isCustom = false
                                selectedTemplate = preset
                            },
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Column {
                            Text(
                                text = label,
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                            )
                            Text(
                                text = preset,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .clickable { isCustom = true }
                        .padding(vertical = 4.dp, horizontal = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    RadioButton(
                        selected = isCustom,
                        onClick = { isCustom = true },
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = stringResource(R.string.file_naming_preset_custom),
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = if (isCustom) FontWeight.Bold else FontWeight.Medium,
                        color = if (isCustom) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                    )
                }

                if (isCustom) {
                    Spacer(modifier = Modifier.height(6.dp))
                    OutlinedTextField(
                        value = selectedTemplate,
                        onValueChange = { selectedTemplate = it },
                        modifier = Modifier.fillMaxWidth(),
                        placeholder = { Text(stringResource(R.string.file_naming_custom_hint), fontSize = 12.sp) },
                        singleLine = true,
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = stringResource(R.string.file_naming_tokens_help),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                Spacer(modifier = Modifier.height(14.dp))
                HorizontalDivider()
                Spacer(modifier = Modifier.height(10.dp))

                Text(
                    text = stringResource(R.string.file_naming_live_preview),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                    fontWeight = FontWeight.Bold,
                )
                Spacer(modifier = Modifier.height(4.dp))

                val samplePreview = FileNameFormatter.format(
                    template = selectedTemplate,
                    title = "Lofi Hip Hop Beat",
                    platform = "YouTube",
                    author = "LofiGirl",
                    quality = "1080p",
                    ext = "mp4",
                )

                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                    shape = RoundedCornerShape(8.dp),
                ) {
                    Text(
                        text = samplePreview,
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.SemiBold,
                        fontFamily = FontFamily.Monospace,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.padding(10.dp),
                    )
                }
            }
        },
        confirmButton = {
            Button(onClick = { onConfirm(selectedTemplate) }) {
                Text(text = stringResource(android.R.string.ok))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(text = stringResource(android.R.string.cancel))
            }
        },
    )
}

@Composable
internal fun YouTubeFallbackDialog(
    currentCobaltUrl: String,
    currentCobaltApiKey: String,
    currentInvidiousUrl: String,
    onDismiss: () -> Unit,
    onConfirm: (cobaltUrl: String, cobaltApiKey: String, invidiousUrl: String) -> Unit,
) {
    var cobaltUrlInput by remember { mutableStateOf(currentCobaltUrl) }
    var cobaltApiKeyInput by remember { mutableStateOf(currentCobaltApiKey) }
    var invidiousUrlInput by remember { mutableStateOf(currentInvidiousUrl) }

    val isCobaltValid = cobaltUrlInput.isBlank() || YouTubeScraper.normalizeInstanceBaseUrl(cobaltUrlInput) != null
    val isInvidiousValid = invidiousUrlInput.isBlank() || YouTubeScraper.normalizeInstanceBaseUrl(invidiousUrlInput) != null
    val isAllValid = isCobaltValid && isInvidiousValid

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.youtube_fallback_title)) },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
            ) {
                Text(
                    text = stringResource(R.string.youtube_fallback_dialog_desc),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(modifier = Modifier.height(12.dp))
                OutlinedTextField(
                    value = cobaltUrlInput,
                    onValueChange = { cobaltUrlInput = it },
                    label = { Text(stringResource(R.string.youtube_fallback_cobalt_url_label)) },
                    placeholder = { Text(stringResource(R.string.youtube_fallback_cobalt_url_hint)) },
                    isError = !isCobaltValid,
                    supportingText = if (!isCobaltValid) {
                        { Text(stringResource(R.string.youtube_fallback_invalid_url)) }
                    } else null,
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(modifier = Modifier.height(8.dp))
                OutlinedTextField(
                    value = cobaltApiKeyInput,
                    onValueChange = { cobaltApiKeyInput = it },
                    label = { Text(stringResource(R.string.youtube_fallback_cobalt_key_label)) },
                    placeholder = { Text(stringResource(R.string.youtube_fallback_cobalt_key_hint)) },
                    visualTransformation = PasswordVisualTransformation(),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(modifier = Modifier.height(10.dp))
                OutlinedTextField(
                    value = invidiousUrlInput,
                    onValueChange = { invidiousUrlInput = it },
                    label = { Text(stringResource(R.string.youtube_fallback_invidious_url_label)) },
                    placeholder = { Text(stringResource(R.string.youtube_fallback_invidious_url_hint)) },
                    isError = !isInvidiousValid,
                    supportingText = if (!isInvidiousValid) {
                        { Text(stringResource(R.string.youtube_fallback_invalid_url)) }
                    } else null,
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            TextButton(
                enabled = isAllValid,
                onClick = {
                    val normalizedCobalt = YouTubeScraper.normalizeInstanceBaseUrl(cobaltUrlInput).orEmpty()
                    val normalizedInvidious = YouTubeScraper.normalizeInstanceBaseUrl(invidiousUrlInput).orEmpty()
                    onConfirm(normalizedCobalt, cobaltApiKeyInput.trim(), normalizedInvidious)
                },
            ) {
                Text(stringResource(R.string.action_save))
            }
        },
        dismissButton = {
            Row {
                if (cobaltUrlInput.isNotBlank() || cobaltApiKeyInput.isNotBlank() || invidiousUrlInput.isNotBlank()) {
                    TextButton(
                        onClick = {
                            cobaltUrlInput = ""
                            cobaltApiKeyInput = ""
                            invidiousUrlInput = ""
                        },
                    ) {
                        Text(stringResource(R.string.youtube_fallback_reset))
                    }
                }
                TextButton(onClick = onDismiss) {
                    Text(stringResource(R.string.cancel))
                }
            }
        },
    )
}
