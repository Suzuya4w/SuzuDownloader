package com.suzu.downloader.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Audiotrack
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.DynamicFeed
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.suzu.downloader.R
import com.suzu.downloader.ui.theme.SuzuDownloaderTheme
import com.suzu.downloader.util.UrlExtractor
import kotlinx.coroutines.launch

@Composable
fun UrlInputSection(
    urlText: String,
    onUrlChange: (String) -> Unit,
    onDownloadClick: (String, Boolean) -> Unit,
    onBatchDownloadClick: ((List<String>, Boolean) -> Unit)? = null,
    onScheduleClick: ((List<String>, Boolean) -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val clipboard = LocalClipboard.current
    val coroutineScope = rememberCoroutineScope()
    val keyboardController = LocalSoftwareKeyboardController.current
    val focusManager = LocalFocusManager.current
    var isAudioOnly by remember { mutableStateOf(false) }

    val validUrls = remember(urlText) {
        UrlExtractor.extractUrls(urlText)
    }

    fun triggerDownload() {
        if (urlText.isNotBlank()) {
            focusManager.clearFocus()
            keyboardController?.hide()
            if (validUrls.size > 1 && onBatchDownloadClick != null) {
                onBatchDownloadClick(validUrls, isAudioOnly)
            } else if (validUrls.isNotEmpty()) {
                onDownloadClick(validUrls.first(), isAudioOnly)
            } else {
                onDownloadClick(urlText.trim(), isAudioOnly)
            }
        }
    }

    fun triggerSchedule() {
        if (urlText.isNotBlank()) {
            focusManager.clearFocus()
            keyboardController?.hide()
            val targetUrls = if (validUrls.isNotEmpty()) validUrls else listOf(urlText.trim())
            onScheduleClick?.invoke(targetUrls, isAudioOnly)
        }
    }

    Column(modifier = modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            OutlinedTextField(
                value = urlText,
                onValueChange = onUrlChange,
                modifier = Modifier.weight(1f),
                placeholder = {
                    Text(
                        text = stringResource(R.string.search_hint),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                },
                leadingIcon = {
                    Icon(
                        imageVector = Icons.Default.Link,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                    )
                },
                trailingIcon = {
                    if (urlText.isNotEmpty()) {
                        IconButton(onClick = {
                            onUrlChange("")
                            focusManager.clearFocus()
                        }) {
                            Icon(
                                imageVector = Icons.Default.Clear,
                                contentDescription = stringResource(R.string.clear),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    } else {
                        IconButton(
                            onClick = {
                                coroutineScope.launch {
                                    val clipEntry = clipboard.getClipEntry()
                                    val clipItem = clipEntry?.clipData?.takeIf { it.itemCount > 0 }?.getItemAt(0)
                                    val text = clipItem?.coerceToText(context)?.toString()
                                    if (!text.isNullOrBlank()) {
                                        onUrlChange(text.trim())
                                        focusManager.clearFocus()
                                        keyboardController?.hide()
                                    }
                                }
                            },
                        ) {
                            Icon(
                                imageVector = Icons.Default.ContentPaste,
                                contentDescription = stringResource(R.string.paste),
                                tint = MaterialTheme.colorScheme.primary,
                            )
                        }
                    }
                },
                singleLine = false,
                maxLines = 4,
                shape = RoundedCornerShape(24.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedContainerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                    unfocusedContainerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.3f),
                    focusedBorderColor = MaterialTheme.colorScheme.primary,
                    unfocusedBorderColor = MaterialTheme.colorScheme.outlineVariant,
                ),
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.Uri,
                    imeAction = ImeAction.Go,
                ),
                keyboardActions = KeyboardActions(
                    onGo = { triggerDownload() },
                ),
            )

            Spacer(modifier = Modifier.width(8.dp))

            FilledIconButton(
                onClick = { triggerDownload() },
                enabled = urlText.isNotBlank(),
                modifier = Modifier.size(50.dp),
                shape = RoundedCornerShape(25.dp),
            ) {
                Icon(
                    imageVector = Icons.Default.Download,
                    contentDescription = stringResource(R.string.download),
                )
            }
        }

        // Indikator Pratinjau Tautan Terdeteksi (Batch Input)
        if (validUrls.size > 1) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                AssistChip(
                    onClick = {
                        if (onBatchDownloadClick != null) {
                            onBatchDownloadClick(validUrls, isAudioOnly)
                        }
                    },
                    label = {
                        Text(
                            text = stringResource(R.string.batch_urls_detected, validUrls.size),
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                        )
                    },
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Default.DynamicFeed,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                            tint = MaterialTheme.colorScheme.primary,
                        )
                    },
                    colors = AssistChipDefaults.assistChipColors(
                        containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f),
                        labelColor = MaterialTheme.colorScheme.onPrimaryContainer,
                    ),
                    shape = RoundedCornerShape(16.dp),
                )
            }
        }

        // Mode Selector (Video vs Audio) & Action Jadwalkan
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 2.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.Bottom,
        ) {
            Column {
                Text(
                    text = stringResource(R.string.download_format_label),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontWeight = FontWeight.SemiBold,
                )

                Spacer(modifier = Modifier.height(4.dp))

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    FilterChip(
                        selected = !isAudioOnly,
                        onClick = {
                            focusManager.clearFocus()
                            isAudioOnly = false
                        },
                        label = { Text(stringResource(R.string.download_mode_video)) },
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Default.Videocam,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                            )
                        },
                    )
                    FilterChip(
                        selected = isAudioOnly,
                        onClick = {
                            focusManager.clearFocus()
                            isAudioOnly = true
                        },
                        label = { Text(stringResource(R.string.download_mode_audio)) },
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Default.Audiotrack,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                            )
                        },
                    )
                }
            }

            if (onScheduleClick != null) {
                AssistChip(
                    onClick = { triggerSchedule() },
                    enabled = urlText.isNotBlank(),
                    label = {
                        Text(
                            text = stringResource(R.string.action_schedule),
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                        )
                    },
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Default.Schedule,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                        )
                    },
                    shape = RoundedCornerShape(12.dp),
                    colors = AssistChipDefaults.assistChipColors(
                        containerColor = MaterialTheme.colorScheme.secondaryContainer,
                        labelColor = MaterialTheme.colorScheme.onSecondaryContainer,
                        leadingIconContentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                        disabledContainerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                        disabledLabelColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.38f),
                        disabledLeadingIconContentColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.38f),
                    ),
                    border = AssistChipDefaults.assistChipBorder(
                        enabled = urlText.isNotBlank(),
                        borderColor = Color.Transparent,
                        disabledBorderColor = Color.Transparent,
                    ),
                )
            }
        }

        Spacer(modifier = Modifier.height(4.dp))

        Text(
            text = if (isAudioOnly) {
                stringResource(R.string.download_format_hint_audio)
            } else {
                stringResource(R.string.download_format_hint_video)
            },
            style = MaterialTheme.typography.bodySmall,
            color = if (isAudioOnly) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.75f),
            fontSize = 11.sp,
            modifier = Modifier.padding(horizontal = 16.dp),
        )
    }
}

@Preview(showBackground = true)
@Composable
private fun UrlInputSectionEmptyPreview() {
    SuzuDownloaderTheme {
        UrlInputSection(
            urlText = "",
            onUrlChange = {},
            onDownloadClick = { _, _ -> },
            onScheduleClick = { _, _ -> },
        )
    }
}

@Preview(showBackground = true)
@Composable
private fun UrlInputSectionFilledPreview() {
    SuzuDownloaderTheme {
        UrlInputSection(
            urlText = "https://www.instagram.com/reel/C8xyz123/",
            onUrlChange = {},
            onDownloadClick = { _, _ -> },
            onScheduleClick = { _, _ -> },
        )
    }
}
