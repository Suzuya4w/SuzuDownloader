package com.suzu.downloader.ui.screens

import android.content.Intent
import android.net.Uri
import android.os.Build
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsIgnoringVisibility
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.outlined.BugReport
import androidx.compose.material.icons.outlined.Code
import androidx.compose.material.icons.outlined.DeleteForever
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.LocalCafe
import androidx.compose.material.icons.outlined.NewReleases
import androidx.compose.material.icons.outlined.Security
import androidx.compose.material.icons.outlined.StarOutline
import androidx.compose.material.icons.outlined.VolunteerActivism
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.IntOffset
import kotlin.math.roundToInt
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.suzu.downloader.BuildConfig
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

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
internal fun AboutAppBottomSheet(
    onDismiss: () -> Unit,
    onCheckForUpdates: () -> Unit,
    onOpenSupport: (() -> Unit)? = null,
) {
    val context = LocalContext.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scrollState = rememberScrollState()
    val maxSheetHeight = (LocalConfiguration.current.screenHeightDp * 0.85f).dp

    fun openUrl(url: String) {
        try {
            context.startActivity(
                Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
            )
        } catch (_: Exception) {
        }
    }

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
                .verticalScroll(scrollState)
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.primaryContainer,
                    modifier = Modifier.size(48.dp),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Info,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.padding(12.dp),
                    )
                }
                Spacer(modifier = Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.app_name),
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        text = stringResource(R.string.about_tagline),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            Surface(
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    AboutMetaRow(
                        label = stringResource(R.string.app_version),
                        value = "v${BuildConfig.VERSION_NAME} (Build ${BuildConfig.VERSION_CODE})",
                    )
                    AboutMetaRow(
                        label = stringResource(R.string.about_developer_label),
                        value = "Suzuya4w",
                    )
                    AboutMetaRow(
                        label = stringResource(R.string.about_license_label),
                        value = stringResource(R.string.about_license_value),
                    )
                    AboutMetaRow(
                        label = stringResource(R.string.about_abi_label),
                        value = Build.SUPPORTED_ABIS.joinToString(", "),
                    )
                }
            }

            Surface(
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.25f)),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier.padding(14.dp),
                    verticalAlignment = Alignment.Top,
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Security,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(20.dp),
                    )
                    Spacer(modifier = Modifier.width(10.dp))
                    Column {
                        Text(
                            text = stringResource(R.string.about_privacy_title),
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.primary,
                        )
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = stringResource(R.string.about_privacy_desc),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            Surface(
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column {
                    ListItem(
                        headlineContent = { Text(stringResource(R.string.about_github_repo)) },
                        supportingContent = { Text("https://github.com/Suzuya4w/SuzuDownloader") },
                        leadingContent = {
                            Icon(Icons.Outlined.Code, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        },
                        trailingContent = {
                            Icon(Icons.AutoMirrored.Filled.OpenInNew, contentDescription = null, modifier = Modifier.size(18.dp))
                        },
                        modifier = Modifier.clickable {
                            openUrl("https://github.com/Suzuya4w/SuzuDownloader")
                        },
                    )
                    HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
                    ListItem(
                        headlineContent = { Text(stringResource(R.string.about_github_releases)) },
                        supportingContent = { Text("https://github.com/Suzuya4w/SuzuDownloader/releases") },
                        leadingContent = {
                            Icon(Icons.Outlined.NewReleases, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        },
                        trailingContent = {
                            Icon(Icons.AutoMirrored.Filled.OpenInNew, contentDescription = null, modifier = Modifier.size(18.dp))
                        },
                        modifier = Modifier.clickable {
                            openUrl("https://github.com/Suzuya4w/SuzuDownloader/releases")
                        },
                    )
                    if (onOpenSupport != null) {
                        HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
                        ListItem(
                            headlineContent = { Text(stringResource(R.string.support_dev_item)) },
                            supportingContent = { Text(stringResource(R.string.support_dev_item_desc)) },
                            leadingContent = {
                                Icon(Icons.Outlined.FavoriteBorder, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                            },
                            modifier = Modifier.clickable {
                                onDismiss()
                                onOpenSupport()
                            },
                        )
                    }
                }
            }

            Text(
                text = stringResource(R.string.about_tech_stack_title),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary,
                fontWeight = FontWeight.SemiBold,
            )
            val credits = listOf(
                "Jetpack Compose",
                "Media3 ExoPlayer",
                "NextLib FFmpeg",
                "NewPipeExtractor",
                "adblock-rust",
                "libarchive",
                "OkHttp & Jsoup",
                "LRCLIB",
                "MusicBrainz & ListenBrainz",
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                credits.forEach { lib ->
                    AssistChip(
                        onClick = {},
                        label = { Text(lib, style = MaterialTheme.typography.labelSmall) },
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                OutlinedButton(
                    onClick = {
                        onDismiss()
                        onCheckForUpdates()
                    },
                    modifier = Modifier.weight(1f),
                ) {
                    Text(stringResource(R.string.check_updates), maxLines = 1)
                }
                Button(
                    onClick = onDismiss,
                    modifier = Modifier.weight(1f),
                ) {
                    Text(stringResource(R.string.close), maxLines = 1)
                }
            }
        }
    }
}

@Composable
private fun AboutMetaRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(modifier = Modifier.width(12.dp))
        Text(
            text = value,
            style = MaterialTheme.typography.bodySmall,
            fontWeight = FontWeight.Medium,
        )
    }
}

private const val KOFI_SUPPORT_URL = "https://ko-fi.com/sulthanmarzuq"
private const val SAWERIA_SUPPORT_URL = "https://saweria.co/sulthanmarzuq"
private const val GITHUB_REPO_URL = "https://github.com/Suzuya4w/SuzuDownloader"
private const val GITHUB_ISSUES_URL = "https://github.com/Suzuya4w/SuzuDownloader/issues"

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
internal fun SupportDevelopmentBottomSheet(
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scrollState = rememberScrollState()
    val maxSheetHeight = (LocalConfiguration.current.screenHeightDp * 0.85f).dp

    fun openExternalUrl(url: String) {
        try {
            context.startActivity(
                Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
            )
        } catch (_: Exception) {
        }
    }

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
                .verticalScroll(scrollState)
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.primaryContainer,
                    modifier = Modifier.size(48.dp),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.FavoriteBorder,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.padding(12.dp),
                    )
                }
                Spacer(modifier = Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.support_dev_sheet_title),
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        text = stringResource(R.string.support_dev_sheet_tagline),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            Surface(
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.25f)),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    text = stringResource(R.string.support_dev_sheet_message),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(14.dp),
                )
            }

            Text(
                text = stringResource(R.string.support_dev_donate_section),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary,
                fontWeight = FontWeight.SemiBold,
            )

            Surface(
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column {
                    ListItem(
                        headlineContent = {
                            Text(
                                text = stringResource(R.string.support_dev_kofi_title),
                                fontWeight = FontWeight.SemiBold,
                            )
                        },
                        supportingContent = { Text(stringResource(R.string.support_dev_kofi_desc)) },
                        leadingContent = {
                            Icon(
                                imageVector = Icons.Outlined.LocalCafe,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                            )
                        },
                        trailingContent = {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.OpenInNew,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                            )
                        },
                        modifier = Modifier.clickable { openExternalUrl(KOFI_SUPPORT_URL) },
                    )
                    HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
                    ListItem(
                        headlineContent = {
                            Text(
                                text = stringResource(R.string.support_dev_saweria_title),
                                fontWeight = FontWeight.SemiBold,
                            )
                        },
                        supportingContent = { Text(stringResource(R.string.support_dev_saweria_desc)) },
                        leadingContent = {
                            Icon(
                                imageVector = Icons.Outlined.VolunteerActivism,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                            )
                        },
                        trailingContent = {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.OpenInNew,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                            )
                        },
                        modifier = Modifier.clickable { openExternalUrl(SAWERIA_SUPPORT_URL) },
                    )
                }
            }

            Text(
                text = stringResource(R.string.support_dev_free_section),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary,
                fontWeight = FontWeight.SemiBold,
            )

            Surface(
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column {
                    ListItem(
                        headlineContent = { Text(stringResource(R.string.support_dev_github_star_title)) },
                        supportingContent = { Text(stringResource(R.string.support_dev_github_star_desc)) },
                        leadingContent = {
                            Icon(
                                imageVector = Icons.Outlined.StarOutline,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                            )
                        },
                        trailingContent = {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.OpenInNew,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                            )
                        },
                        modifier = Modifier.clickable { openExternalUrl(GITHUB_REPO_URL) },
                    )
                    HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
                    ListItem(
                        headlineContent = { Text(stringResource(R.string.support_dev_report_issue_title)) },
                        supportingContent = { Text(stringResource(R.string.support_dev_report_issue_desc)) },
                        leadingContent = {
                            Icon(
                                imageVector = Icons.Outlined.BugReport,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                            )
                        },
                        trailingContent = {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.OpenInNew,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                            )
                        },
                        modifier = Modifier.clickable { openExternalUrl(GITHUB_ISSUES_URL) },
                    )
                }
            }

            Button(
                onClick = onDismiss,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(stringResource(R.string.close), maxLines = 1)
            }
        }
    }
}

@Composable
internal fun UnifiedBackupRestoreDialog(
    isRestore: Boolean,
    onDismiss: () -> Unit,
    onConfirm: (com.suzu.downloader.data.backup.HistoryBackupManager.BackupSelection) -> Unit,
) {
    var includeHistory by remember { mutableStateOf(true) }
    var includeMusic by remember { mutableStateOf(true) }
    var includeBookmarks by remember { mutableStateOf(true) }
    var includeSettings by remember { mutableStateOf(true) }
    val selection = com.suzu.downloader.data.backup.HistoryBackupManager.BackupSelection(
        includeHistory = includeHistory,
        includeMusic = includeMusic,
        includeBookmarks = includeBookmarks,
        includeSettings = includeSettings,
    )

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                stringResource(
                    if (isRestore) R.string.unified_restore_dialog_title
                    else R.string.unified_backup_dialog_title
                )
            )
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    text = stringResource(
                        if (isRestore) R.string.unified_restore_dialog_desc
                        else R.string.unified_backup_dialog_desc
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(modifier = Modifier.height(6.dp))

                @Composable
                fun CategoryRow(
                    checked: Boolean,
                    titleRes: Int,
                    descRes: Int,
                    onToggle: (Boolean) -> Unit,
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .clickable { onToggle(!checked) }
                            .padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Checkbox(
                            checked = checked,
                            onCheckedChange = onToggle,
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = stringResource(titleRes),
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.SemiBold,
                            )
                            Text(
                                text = stringResource(descRes),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }

                CategoryRow(
                    checked = includeHistory,
                    titleRes = R.string.unified_backup_cat_history,
                    descRes = R.string.unified_backup_cat_history_desc,
                    onToggle = { includeHistory = it },
                )
                CategoryRow(
                    checked = includeMusic,
                    titleRes = R.string.unified_backup_cat_music,
                    descRes = R.string.unified_backup_cat_music_desc,
                    onToggle = { includeMusic = it },
                )
                CategoryRow(
                    checked = includeBookmarks,
                    titleRes = R.string.unified_backup_cat_bookmarks,
                    descRes = R.string.unified_backup_cat_bookmarks_desc,
                    onToggle = { includeBookmarks = it },
                )
                CategoryRow(
                    checked = includeSettings,
                    titleRes = R.string.unified_backup_cat_settings,
                    descRes = R.string.unified_backup_cat_settings_desc,
                    onToggle = { includeSettings = it },
                )

                Spacer(modifier = Modifier.height(6.dp))
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.5f),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = stringResource(R.string.unified_backup_privacy_note),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = selection.hasAnySelected,
                onClick = { onConfirm(selection) },
            ) {
                Text(
                    stringResource(
                        if (isRestore) R.string.unified_restore_confirm_btn
                        else R.string.unified_backup_confirm_btn
                    )
                )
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
internal fun ClearHistorySwipeConfirmDialog(
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = {
            Icon(
                imageVector = Icons.Outlined.DeleteForever,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.error,
                modifier = Modifier.size(28.dp),
            )
        },
        title = { Text(stringResource(R.string.clear_history_dialog_title)) },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Text(
                    text = stringResource(R.string.clear_history_dialog_msg),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                SwipeToConfirmDangerSlider(
                    hintText = stringResource(R.string.clear_history_swipe_hint),
                    releaseText = stringResource(R.string.clear_history_swipe_release),
                    onConfirmed = onConfirm,
                )
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.cancel))
            }
        },
    )
}

@Composable
private fun SwipeToConfirmDangerSlider(
    hintText: String,
    releaseText: String,
    onConfirmed: () -> Unit,
) {
    val haptic = LocalHapticFeedback.current
    val density = LocalDensity.current
    val thumbSizeDp = 46.dp
    val trackPaddingDp = 4.dp
    var dragFraction by remember { mutableFloatStateOf(0f) }
    var isDragging by remember { mutableStateOf(false) }
    var didTriggerThresholdHaptic by remember { mutableStateOf(false) }
    var isCompleted by remember { mutableStateOf(false) }

    val animatedFraction by animateFloatAsState(
        targetValue = dragFraction,
        animationSpec = spring(dampingRatio = 0.72f, stiffness = 420f),
        label = "swipe_confirm_fraction",
    )
    val effectiveFraction = if (isDragging) dragFraction else animatedFraction
    val reachedThreshold = effectiveFraction >= 0.90f

    Surface(
        shape = RoundedCornerShape(50),
        color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.55f),
        border = BorderStroke(
            width = 1.dp,
            color = MaterialTheme.colorScheme.error.copy(alpha = 0.45f),
        ),
        modifier = Modifier
            .fillMaxWidth()
            .height(thumbSizeDp + trackPaddingDp * 2),
    ) {
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxWidth()
                .padding(trackPaddingDp),
            contentAlignment = Alignment.CenterStart,
        ) {
            val maxDragPx = with(density) { (maxWidth - thumbSizeDp).toPx().coerceAtLeast(1f) }
            val thumbOffsetPx = (effectiveFraction.coerceIn(0f, 1f) * maxDragPx).roundToInt()

            // Dynamic fill track behind thumb
            Box(
                modifier = Modifier
                    .fillMaxHeight()
                    .width(thumbSizeDp + with(density) { thumbOffsetPx.toDp() })
                    .clip(RoundedCornerShape(50))
                    .background(
                        MaterialTheme.colorScheme.error.copy(
                            alpha = 0.16f + (effectiveFraction * 0.65f),
                        )
                    ),
            )

            // Centered hint / release label
            Text(
                text = if (reachedThreshold) releaseText else hintText,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                color = if (reachedThreshold) {
                    MaterialTheme.colorScheme.onError
                } else {
                    MaterialTheme.colorScheme.error
                },
                maxLines = 1,
                modifier = Modifier
                    .align(Alignment.Center)
                    .padding(start = if (reachedThreshold) 0.dp else 36.dp, end = 12.dp)
                    .alpha(
                        if (reachedThreshold) 1f else (1f - effectiveFraction * 1.15f).coerceIn(0.25f, 1f)
                    ),
            )

            // Draggable circular thumb
            Surface(
                shape = CircleShape,
                color = MaterialTheme.colorScheme.error,
                shadowElevation = 2.dp,
                modifier = Modifier
                    .offset { IntOffset(thumbOffsetPx, 0) }
                    .size(thumbSizeDp)
                    .pointerInput(maxDragPx, isCompleted) {
                        if (isCompleted) return@pointerInput
                        detectHorizontalDragGestures(
                            onDragStart = {
                                isDragging = true
                                didTriggerThresholdHaptic = false
                            },
                            onHorizontalDrag = { change, dragAmount ->
                                change.consume()
                                val next = (dragFraction + dragAmount / maxDragPx).coerceIn(0f, 1f)
                                dragFraction = next
                                if (next >= 0.90f && !didTriggerThresholdHaptic) {
                                    didTriggerThresholdHaptic = true
                                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                } else if (next < 0.85f) {
                                    didTriggerThresholdHaptic = false
                                }
                            },
                            onDragCancel = {
                                isDragging = false
                                dragFraction = 0f
                                didTriggerThresholdHaptic = false
                            },
                            onDragEnd = {
                                isDragging = false
                                if (dragFraction >= 0.90f) {
                                    dragFraction = 1f
                                    isCompleted = true
                                    onConfirmed()
                                } else {
                                    dragFraction = 0f
                                    didTriggerThresholdHaptic = false
                                }
                            },
                        )
                    },
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = if (reachedThreshold) {
                            Icons.Outlined.DeleteForever
                        } else {
                            Icons.AutoMirrored.Filled.KeyboardArrowRight
                        },
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onError,
                        modifier = Modifier.size(22.dp),
                    )
                }
            }
        }
    }
}
