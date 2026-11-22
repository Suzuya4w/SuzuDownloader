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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Downloading
import androidx.compose.material.icons.filled.HourglassTop
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PauseCircle
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.suzu.downloader.R
import com.suzu.downloader.downloader.DownloadFormatUtils
import com.suzu.downloader.ui.screens.ActiveDownloadTask

@Composable
fun ActiveDownloadCard(
    task: ActiveDownloadTask,
    onPause: (ActiveDownloadTask) -> Unit = {},
    onResume: (ActiveDownloadTask) -> Unit = {},
    onCancel: (ActiveDownloadTask) -> Unit = {},
    modifier: Modifier = Modifier,
) {
    Card(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 4.dp),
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

                    val statusText = when {
                        task.isScheduled -> task.status
                        task.isQueued -> task.status
                        task.isPaused -> if (sizeText != null) "${task.status} • $sizeText" else task.status
                        sizeText != null -> "${stringResource(R.string.notification_downloading)} $sizeText"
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
                } else if (!task.isQueued) {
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
                    onClick = { onCancel(task) },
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
                            color = if (task.isPaused) MaterialTheme.colorScheme.outline else MaterialTheme.colorScheme.primary,
                        )
                        Text(
                            text = if (!task.speed.isNullOrBlank()) "${task.progress}% • ${task.speed}" else "${task.progress}%",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = if (task.isPaused) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.primary,
                        )
                    }
                }
            }
        }
    }
}
