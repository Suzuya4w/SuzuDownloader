package com.suzu.downloader.ui.components

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.Checklist
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Downloading
import androidx.compose.material.icons.filled.HourglassTop
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PauseCircle
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.PlayCircle
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.suzu.downloader.R
import com.suzu.downloader.data.model.DownloadHistoryItem
import com.suzu.downloader.downloader.DownloadFormatUtils
import com.suzu.downloader.ui.screens.ActiveDownloadTask

/**
 * Dialog Spotlight Focus & Context Menu ala TikTok / iOS Peek & Pop
 * untuk kartu tugas unduhan yang sedang berjalan atau dalam antrean.
 */
@Composable
fun SpotlightActiveDownloadDialog(
    task: ActiveDownloadTask,
    onDismiss: () -> Unit,
    onPause: (ActiveDownloadTask) -> Unit = {},
    onResume: (ActiveDownloadTask) -> Unit = {},
    onCancel: (ActiveDownloadTask) -> Unit = {},
    onSetPosition: ((ActiveDownloadTask, Int) -> Unit)? = null,
) {
    val context = LocalContext.current

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false,
        ),
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.72f))
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = onDismiss,
                ),
            contentAlignment = Alignment.Center,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp)
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = {}, // cegah dismiss saat menyentuh card
                    ),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                // Badge Spotlight Header
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.primaryContainer,
                    modifier = Modifier.padding(bottom = 12.dp),
                ) {
                    Text(
                        text = "✦ " + stringResource(R.string.spotlight_active_title),
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
                    )
                }

                // Spotlight Elevated Card
                Card(
                    shape = RoundedCornerShape(20.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surface,
                    ),
                    elevation = CardDefaults.cardElevation(defaultElevation = 16.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(
                            width = 1.5.dp,
                            color = MaterialTheme.colorScheme.primary.copy(alpha = 0.6f),
                            shape = RoundedCornerShape(20.dp),
                        ),
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            val icon = when {
                                task.isPaused -> Icons.Default.PauseCircle
                                task.isScheduled -> Icons.Default.Schedule
                                task.isQueued -> Icons.Default.HourglassTop
                                else -> Icons.Default.Downloading
                            }
                            val iconTint = when {
                                task.isPaused -> MaterialTheme.colorScheme.tertiary
                                task.isScheduled -> MaterialTheme.colorScheme.tertiary
                                task.isQueued -> MaterialTheme.colorScheme.outline
                                else -> MaterialTheme.colorScheme.primary
                            }
                            Icon(
                                imageVector = icon,
                                contentDescription = null,
                                tint = iconTint,
                                modifier = Modifier.size(28.dp),
                            )
                            Spacer(modifier = Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = task.title,
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Spacer(modifier = Modifier.height(2.dp))
                                Text(
                                    text = task.status,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }

                        if (!task.isPaused && !task.isQueued && !task.isScheduled) {
                            Spacer(modifier = Modifier.height(14.dp))
                            if (task.progress in 0..100) {
                                LinearProgressIndicator(
                                    progress = { task.progress / 100f },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(8.dp)
                                        .clip(RoundedCornerShape(4.dp)),
                                )
                            } else {
                                LinearProgressIndicator(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(8.dp)
                                        .clip(RoundedCornerShape(4.dp)),
                                )
                            }
                            Spacer(modifier = Modifier.height(8.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Text(
                                    text = "${task.progress}%",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.primary,
                                )
                                if (!task.speed.isNullOrBlank()) {
                                    Text(
                                        text = task.speed,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(16.dp))

                // Context Menu Card (Floating Actions ala TikTok)
                Card(
                    shape = RoundedCornerShape(20.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                    ),
                    elevation = CardDefaults.cardElevation(defaultElevation = 12.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(modifier = Modifier.padding(vertical = 4.dp)) {
                        // Opsi 1: Prioritas Utama (#1) jika dalam antrean
                        if (task.isQueued && task.queuePosition > 1 && onSetPosition != null) {
                            SpotlightMenuItem(
                                icon = Icons.Default.Bolt,
                                label = stringResource(R.string.action_priority_boost),
                                tint = MaterialTheme.colorScheme.primary,
                                onClick = {
                                    onSetPosition(task, 1)
                                    onDismiss()
                                },
                            )
                            HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
                        }

                        // Opsi 2: Jeda / Lanjutkan
                        if (task.isPaused) {
                            SpotlightMenuItem(
                                icon = Icons.Default.PlayArrow,
                                label = stringResource(R.string.action_resume),
                                tint = MaterialTheme.colorScheme.primary,
                                onClick = {
                                    onResume(task)
                                    onDismiss()
                                },
                            )
                        } else if (!task.isQueued && !task.isScheduled) {
                            SpotlightMenuItem(
                                icon = Icons.Default.Pause,
                                label = stringResource(R.string.action_pause),
                                tint = MaterialTheme.colorScheme.tertiary,
                                onClick = {
                                    onPause(task)
                                    onDismiss()
                                },
                            )
                        }
                        HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))

                        // Opsi 3: Salin Tautan Sumber
                        val sourceUrl: String? = task.targetUrl?.takeIf { it.isNotBlank() }
                        if (sourceUrl != null) {
                            SpotlightMenuItem(
                                icon = Icons.Outlined.ContentCopy,
                                label = stringResource(R.string.action_copy_url),
                                onClick = {
                                    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                                    clipboard?.setPrimaryClip(ClipData.newPlainText("URL", sourceUrl))
                                    Toast.makeText(context, context.getString(R.string.copied_to_clipboard), Toast.LENGTH_SHORT).show()
                                    onDismiss()
                                },
                            )
                            HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))

                            // Opsi 4: Buka di Browser
                            SpotlightMenuItem(
                                icon = Icons.AutoMirrored.Filled.OpenInNew,
                                label = stringResource(R.string.action_open_in_browser),
                                onClick = {
                                    try {
                                        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(sourceUrl)).apply {
                                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                        }
                                        context.startActivity(intent)
                                    } catch (_: Exception) {
                                        Toast.makeText(context, context.getString(R.string.error_invalid_url), Toast.LENGTH_SHORT).show()
                                    }
                                    onDismiss()
                                },
                            )
                            HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
                        }

                        // Opsi 5: Batalkan Unduhan
                        SpotlightMenuItem(
                            icon = Icons.Default.Close,
                            label = stringResource(R.string.cancel),
                            tint = MaterialTheme.colorScheme.error,
                            onClick = {
                                onCancel(task)
                                onDismiss()
                            },
                        )
                    }
                }
            }
        }
    }
}

/**
 * Dialog Spotlight Focus & Context Menu ala TikTok / Instagram Grid Preview
 * untuk item media yang sudah selesai diunduh.
 */
@Composable
fun SpotlightHistoryItemDialog(
    item: DownloadHistoryItem,
    onDismiss: () -> Unit,
    onPlay: () -> Unit,
    onShare: () -> Unit,
    onInfo: () -> Unit,
    onMultiSelect: () -> Unit,
    onDelete: () -> Unit,
) {
    val context = LocalContext.current

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false,
        ),
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.72f))
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = onDismiss,
                ),
            contentAlignment = Alignment.Center,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp)
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = {},
                    ),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                // Badge Spotlight Header
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.primaryContainer,
                    modifier = Modifier.padding(bottom = 12.dp),
                ) {
                    Text(
                        text = "✦ " + stringResource(R.string.spotlight_media_title),
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
                    )
                }

                // Spotlight Elevated Media Preview Card
                Card(
                    shape = RoundedCornerShape(20.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surface,
                    ),
                    elevation = CardDefaults.cardElevation(defaultElevation = 16.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(
                            width = 1.5.dp,
                            color = MaterialTheme.colorScheme.primary.copy(alpha = 0.6f),
                            shape = RoundedCornerShape(20.dp),
                        ),
                ) {
                    Column {
                        val thumbnailSource = item.thumbnailUri?.takeIf { it.isNotBlank() } ?: item.mediaUri?.takeIf { it.isNotBlank() }
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .aspectRatio(16f / 9f)
                                .background(MaterialTheme.colorScheme.surfaceContainerHighest),
                            contentAlignment = Alignment.Center,
                        ) {
                            if (thumbnailSource != null) {
                                AsyncImage(
                                    model = ImageRequest.Builder(context)
                                        .data(thumbnailSource)
                                        .crossfade(enable = true)
                                        .build(),
                                    contentDescription = item.fileName,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize(),
                                )
                            }
                            if (item.isVideo) {
                                Box(
                                    modifier = Modifier
                                        .size(48.dp)
                                        .background(Color.Black.copy(alpha = 0.55f), CircleShape),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.PlayArrow,
                                        contentDescription = null,
                                        tint = Color.White,
                                        modifier = Modifier.size(32.dp),
                                    )
                                }
                            } else if (!item.isVideo && DownloadFormatUtils.resolveMimeType(item.fileName, false).startsWith("audio")) {
                                Icon(
                                    imageVector = Icons.Default.MusicNote,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(48.dp),
                                )
                            }
                        }

                        Column(modifier = Modifier.padding(14.dp)) {
                            Text(
                                text = item.fileName,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Spacer(modifier = Modifier.height(2.dp))
                            val sizeText = if (item.totalBytes > 0) DownloadFormatUtils.formatBytes(item.totalBytes) else ""
                            val platformName = item.platform.displayName
                            val subtitle = listOf(platformName, sizeText).filter { it.isNotBlank() }.joinToString(" • ")
                            Text(
                                text = subtitle,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(16.dp))

                // Context Menu Card (Floating Actions)
                Card(
                    shape = RoundedCornerShape(20.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                    ),
                    elevation = CardDefaults.cardElevation(defaultElevation = 12.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(modifier = Modifier.padding(vertical = 4.dp)) {
                        // 1. Putar / Buka
                        SpotlightMenuItem(
                            icon = Icons.Default.PlayCircle,
                            label = stringResource(R.string.action_open_external),
                            tint = MaterialTheme.colorScheme.primary,
                            onClick = {
                                onPlay()
                                onDismiss()
                            },
                        )
                        HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))

                        // 2. Bagikan
                        SpotlightMenuItem(
                            icon = Icons.Default.Share,
                            label = stringResource(R.string.action_share),
                            onClick = {
                                onShare()
                                onDismiss()
                            },
                        )
                        HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))

                        // 3. Detail File Info
                        SpotlightMenuItem(
                            icon = Icons.Outlined.Info,
                            label = stringResource(R.string.action_file_info),
                            onClick = {
                                onInfo()
                                onDismiss()
                            },
                        )
                        HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))

                        // 4. Salin Tautan Sumber (jika ada)
                        val sourceUrl = item.sourceUrl?.takeIf { it.isNotBlank() }
                        if (sourceUrl != null) {
                            SpotlightMenuItem(
                                icon = Icons.Outlined.ContentCopy,
                                label = stringResource(R.string.action_copy_url),
                                onClick = {
                                    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                                    clipboard?.setPrimaryClip(ClipData.newPlainText("URL", sourceUrl))
                                    Toast.makeText(context, context.getString(R.string.copied_to_clipboard), Toast.LENGTH_SHORT).show()
                                    onDismiss()
                                },
                            )
                            HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))

                            SpotlightMenuItem(
                                icon = Icons.AutoMirrored.Filled.OpenInNew,
                                label = stringResource(R.string.action_open_in_browser),
                                onClick = {
                                    try {
                                        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(sourceUrl)).apply {
                                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                        }
                                        context.startActivity(intent)
                                    } catch (_: Exception) {
                                        Toast.makeText(context, context.getString(R.string.error_invalid_url), Toast.LENGTH_SHORT).show()
                                    }
                                    onDismiss()
                                },
                            )
                            HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
                        }

                        // 5. Mode Pilih Banyak
                        SpotlightMenuItem(
                            icon = Icons.Default.Checklist,
                            label = stringResource(R.string.action_multi_select),
                            onClick = {
                                onMultiSelect()
                                onDismiss()
                            },
                        )
                        HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))

                        // 6. Hapus File
                        SpotlightMenuItem(
                            icon = Icons.Default.Delete,
                            label = stringResource(R.string.delete_history_item),
                            tint = MaterialTheme.colorScheme.error,
                            onClick = {
                                onDelete()
                                onDismiss()
                            },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SpotlightMenuItem(
    icon: ImageVector,
    label: String,
    tint: Color = MaterialTheme.colorScheme.onSurface,
    onClick: () -> Unit,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 12.dp),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = tint,
            modifier = Modifier.size(22.dp),
        )
        Spacer(modifier = Modifier.width(14.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Medium,
            color = tint,
            fontSize = 15.sp,
        )
    }
}
