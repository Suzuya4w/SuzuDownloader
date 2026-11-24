package com.suzu.downloader.ui.components

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Downloading
import androidx.compose.material.icons.filled.HourglassTop
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PauseCircle
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.SwapVert
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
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
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.suzu.downloader.R
import com.suzu.downloader.downloader.DownloadFormatUtils
import com.suzu.downloader.ui.screens.ActiveDownloadTask

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ActiveDownloadCard(
    task: ActiveDownloadTask,
    onPause: (ActiveDownloadTask) -> Unit = {},
    onResume: (ActiveDownloadTask) -> Unit = {},
    onCancel: (ActiveDownloadTask) -> Unit = {},
    onMoveUp: ((ActiveDownloadTask) -> Unit)? = null,
    onMoveDown: ((ActiveDownloadTask) -> Unit)? = null,
    onSetPosition: ((ActiveDownloadTask, Int) -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val haptic = LocalHapticFeedback.current
    var showPositionDialog by remember { mutableStateOf(false) }
    var showSpotlight by remember { mutableStateOf(false) }
    var showCancelConfirmDialog by remember { mutableStateOf(false) }

    if (showSpotlight) {
        SpotlightActiveDownloadDialog(
            task = task,
            onDismiss = { showSpotlight = false },
            onPause = onPause,
            onResume = onResume,
            onCancel = {
                showSpotlight = false
                showCancelConfirmDialog = true
            },
            onSetPosition = onSetPosition,
        )
    }

    if (showCancelConfirmDialog) {
        AlertDialog(
            onDismissRequest = { showCancelConfirmDialog = false },
            icon = {
                Icon(
                    imageVector = Icons.Default.Close,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.error,
                )
            },
            title = {
                Text(
                    text = stringResource(R.string.confirm_cancel_download_title),
                    fontWeight = FontWeight.SemiBold,
                )
            },
            text = {
                Text(
                    text = if (task.isQueued || task.isScheduled) {
                        stringResource(R.string.confirm_cancel_queued_download_msg, task.title)
                    } else {
                        stringResource(R.string.confirm_cancel_download_msg, task.title, task.progress)
                    },
                    style = MaterialTheme.typography.bodyMedium,
                )
            },
            dismissButton = {
                TextButton(onClick = { showCancelConfirmDialog = false }) {
                    Text(stringResource(R.string.confirm_cancel_keep_downloading))
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        showCancelConfirmDialog = false
                        onCancel(task)
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError,
                    ),
                ) {
                    Text(stringResource(R.string.confirm_cancel_action))
                }
            },
        )
    }

    // Dialog Pemilihan Posisi Antrean (Bisa nomor 1, 2, 3, dst.)
    if (showPositionDialog && task.totalQueued > 1 && onSetPosition != null) {
        AlertDialog(
            onDismissRequest = { showPositionDialog = false },
            title = {
                Text(
                    text = stringResource(R.string.dialog_change_queue_position_title),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                )
            },
            text = {
                Column(modifier = Modifier.fillMaxWidth()) {
                    Text(
                        text = task.title,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(bottom = 10.dp),
                    )
                    (1..task.totalQueued).forEach { pos ->
                        val isCurrent = pos == task.queuePosition
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .clickable {
                                    onSetPosition(task, pos)
                                    showPositionDialog = false
                                }
                                .padding(vertical = 4.dp, horizontal = 4.dp),
                        ) {
                            RadioButton(
                                selected = isCurrent,
                                onClick = {
                                    onSetPosition(task, pos)
                                    showPositionDialog = false
                                },
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            val label = if (pos == 1) {
                                stringResource(R.string.queue_position_first)
                            } else {
                                stringResource(R.string.queue_position_item, pos)
                            }
                            Text(
                                text = label,
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.Normal,
                                color = if (isCurrent) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                            )
                        }
                    }
                }
            },
            confirmButton = {},
            dismissButton = {
                TextButton(onClick = { showPositionDialog = false }) {
                    Text(stringResource(R.string.cancel))
                }
            },
        )
    }

    Card(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 4.dp)
            .clip(RoundedCornerShape(16.dp))
            .combinedClickable(
                onClick = {},
                onLongClick = {
                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                    showSpotlight = true
                },
            ),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(
            containerColor = when {
                task.isPaused -> MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f)
                task.isScheduled -> MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.35f)
                task.isQueued -> MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f)
                else -> MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.4f)
            },
        ),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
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
                    modifier = Modifier.size(24.dp),
                )
                Spacer(modifier = Modifier.width(10.dp))
                Column(
                    modifier = Modifier.weight(1f),
                ) {
                    Text(
                        text = task.title,
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )

                    val sizeText = when {
                        task.totalBytes > 0L -> "${DownloadFormatUtils.formatBytes(task.downloadedBytes)} / ${DownloadFormatUtils.formatBytes(task.totalBytes)}"
                        task.downloadedBytes > 0L -> DownloadFormatUtils.formatBytes(task.downloadedBytes)
                        else -> null
                    }

                    val speedText = task.speed?.takeIf { it.isNotBlank() }
                    val statusText = when {
                        task.isScheduled -> task.status
                        task.isQueued -> task.status
                        task.isPaused -> if (sizeText != null) "${task.status} • $sizeText" else task.status
                        sizeText != null -> {
                            val base = "${stringResource(R.string.notification_downloading)} $sizeText"
                            if (speedText != null) "$base • $speedText" else base
                        }
                        speedText != null -> "${task.status} • $speedText"
                        else -> task.status
                    }

                    Text(
                        text = statusText,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                if (task.isPaused) {
                    IconButton(
                        onClick = { onResume(task) },
                        modifier = Modifier.size(32.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Default.PlayArrow,
                            contentDescription = stringResource(R.string.action_resume),
                            modifier = Modifier.size(20.dp),
                            tint = MaterialTheme.colorScheme.primary,
                        )
                    }
                } else if (task.isScheduled) {
                    IconButton(
                        onClick = { onResume(task) },
                        modifier = Modifier.size(32.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Default.PlayArrow,
                            contentDescription = stringResource(R.string.action_start_now),
                            modifier = Modifier.size(20.dp),
                            tint = MaterialTheme.colorScheme.primary,
                        )
                    }
                } else if (task.isQueued) {
                    // Kontrol Prioritas & Urutan Antrean
                    if (task.totalQueued > 1) {
                        // Tombol Naikkan (Move Up) jika bukan posisi 1
                        if (task.queuePosition > 1 && onMoveUp != null) {
                            IconButton(
                                onClick = { onMoveUp(task) },
                                modifier = Modifier.size(32.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Default.ArrowUpward,
                                    contentDescription = stringResource(R.string.action_move_queue_up),
                                    modifier = Modifier.size(18.dp),
                                    tint = MaterialTheme.colorScheme.primary,
                                )
                            }
                        }

                        // Tombol Turunkan (Move Down) jika bukan posisi terakhir
                        if (task.queuePosition < task.totalQueued && onMoveDown != null) {
                            IconButton(
                                onClick = { onMoveDown(task) },
                                modifier = Modifier.size(32.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Default.ArrowDownward,
                                    contentDescription = stringResource(R.string.action_move_queue_down),
                                    modifier = Modifier.size(18.dp),
                                    tint = MaterialTheme.colorScheme.primary,
                                )
                            }
                        }

                        // Tombol Pilih Posisi Langsung (1, 2, 3, dst.)
                        if (onSetPosition != null) {
                            IconButton(
                                onClick = { showPositionDialog = true },
                                modifier = Modifier.size(32.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Default.SwapVert,
                                    contentDescription = stringResource(R.string.action_change_queue_position),
                                    modifier = Modifier.size(18.dp),
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                } else {
                    IconButton(
                        onClick = { onPause(task) },
                        modifier = Modifier.size(32.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Default.Pause,
                            contentDescription = stringResource(R.string.action_pause),
                            modifier = Modifier.size(20.dp),
                            tint = MaterialTheme.colorScheme.primary,
                        )
                    }
                }

                Spacer(modifier = Modifier.width(4.dp))

                IconButton(
                    onClick = { showCancelConfirmDialog = true },
                    modifier = Modifier.size(32.dp),
                ) {
                    Icon(
                        imageVector = Icons.Default.Close,
                        contentDescription = stringResource(R.string.notification_action_cancel),
                        modifier = Modifier.size(18.dp),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            if (!task.isScheduled) {
                Spacer(modifier = Modifier.height(8.dp))

                if (task.isIndeterminate || task.isQueued) {
                    LinearProgressIndicator(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(6.dp),
                    )
                } else {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        LinearProgressIndicator(
                            progress = { task.progress / 100f },
                            modifier = Modifier
                                .weight(1f)
                                .height(6.dp),
                        )
                        Text(
                            text = "${task.progress}%",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}
