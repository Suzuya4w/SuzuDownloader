package com.suzu.downloader.ui.components

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Audiotrack
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.Movie
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import coil.request.videoFrameMicros
import com.suzu.downloader.R
import com.suzu.downloader.data.model.DownloadHistoryItem
import com.suzu.downloader.data.model.MediaTypeCategory
import com.suzu.downloader.data.model.mediaTypeCategory
import com.suzu.downloader.ui.util.DateFormatter

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun DownloadHistoryListItem(
    item: DownloadHistoryItem,
    isSelected: Boolean,
    isSelectionMode: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onDeleteClick: () -> Unit,
    onShareClick: () -> Unit,
    thumbnailReloadKey: Int = 0,
    onRetryClick: (() -> Unit)? = null,
    onInfoClick: (() -> Unit)? = null,
    onRenameClick: (() -> Unit)? = null,
    onConvertClick: (() -> Unit)? = null,
    onSendToPcClick: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    var showMenu by remember { mutableStateOf(false) }

    Card(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .combinedClickable(
                onClick = {
                    if ((item.status == "FAILED" || item.isMissingPhysicalFile) && onRetryClick != null && !isSelectionMode) {
                        onRetryClick()
                    } else {
                        onClick()
                    }
                },
                onLongClick = onLongClick,
            ),
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(
            containerColor = if (isSelected) {
                MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f)
            } else {
                MaterialTheme.colorScheme.surfaceVariant
            },
        ),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (isSelectionMode) {
                Checkbox(
                    checked = isSelected,
                    onCheckedChange = { onClick() },
                    modifier = Modifier.padding(end = 4.dp),
                )
            }

            // Thumbnail kotak (64dp)
            val isFailed = item.status == "FAILED"
            Box(
                modifier = Modifier
                    .size(64.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(
                        if (isFailed) MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.5f)
                        else MaterialTheme.colorScheme.surfaceContainerHighest
                    ),
            ) {
                val thumbnailSource = item.thumbnailUri?.takeIf { it.isNotBlank() } ?: item.mediaUri?.takeIf { it.isNotBlank() }
                var imageLoadFailed by remember(thumbnailSource, thumbnailReloadKey) { mutableStateOf(false) }
                if (isFailed) {
                    Box(
                        modifier = Modifier.fillMaxSize(),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Default.ErrorOutline,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.error,
                            modifier = Modifier.size(32.dp),
                        )
                    }
                } else if (thumbnailSource != null && !imageLoadFailed) {
                    AsyncImage(
                        model = ImageRequest.Builder(context)
                            .data(thumbnailSource)
                            .setParameter("perm_epoch", thumbnailReloadKey)
                            .apply {
                                if (item.isVideo) {
                                    videoFrameMicros(1_000_000L)
                                }
                            }
                            .crossfade(true)
                            .build(),
                        contentDescription = item.fileName,
                        contentScale = ContentScale.Crop,
                        onError = { imageLoadFailed = true },
                        onSuccess = { imageLoadFailed = false },
                        modifier = Modifier.fillMaxSize(),
                    )
                } else {
                    Box(
                        modifier = Modifier.fillMaxSize(),
                        contentAlignment = Alignment.Center,
                    ) {
                        val iconVector = when (item.mediaTypeCategory) {
                            MediaTypeCategory.AUDIO -> Icons.Default.Audiotrack
                            MediaTypeCategory.VIDEO -> Icons.Outlined.Movie
                            MediaTypeCategory.DOCUMENT -> Icons.Default.Description
                            MediaTypeCategory.IMAGE -> Icons.Outlined.Movie
                        }
                        Icon(
                            imageVector = iconVector,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
                            modifier = Modifier.size(32.dp),
                        )
                    }
                }

                if (!isFailed && item.isVideo) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.BottomStart)
                            .padding(4.dp)
                            .clip(CircleShape)
                            .background(Color.Black.copy(alpha = 0.6f))
                            .padding(2.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Default.PlayArrow,
                            contentDescription = stringResource(R.string.filter_video),
                            tint = Color.White,
                            modifier = Modifier.size(12.dp),
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.width(12.dp))

            // Kolom Informasi File
            Column(
                modifier = Modifier.weight(1f),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    PlatformBadge(
                        platform = item.platform,
                        modifier = Modifier.padding(end = 6.dp),
                    )
                    Text(
                        text = item.fileName,
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                }

                if (isFailed) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(bottom = 2.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Default.ErrorOutline,
                            contentDescription = null,
                            modifier = Modifier.size(13.dp),
                            tint = MaterialTheme.colorScheme.error,
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = item.errorMessage ?: stringResource(R.string.download_failed),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.error,
                            fontSize = 11.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                } else if (item.isMissingPhysicalFile) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(bottom = 2.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Default.Refresh,
                            contentDescription = null,
                            modifier = Modifier.size(13.dp),
                            tint = MaterialTheme.colorScheme.tertiary,
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = stringResource(R.string.action_redownload),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.tertiary,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 11.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                } else {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(bottom = 2.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Folder,
                            contentDescription = null,
                            modifier = Modifier.size(13.dp),
                            tint = MaterialTheme.colorScheme.primary,
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = item.relativeStoragePath,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary,
                            fontSize = 11.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }

                Spacer(modifier = Modifier.height(2.dp))
                val timeFormatted = DateFormatter.formatTime(item.timestamp)
                val timeSpan = DateFormatter.formatRelativeTime(context, item.timestamp)
                Text(
                    text = "$timeFormatted • $timeSpan",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontSize = 11.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            // Menu aksi lebih lanjut (jika tidak dalam mode seleksi)
            if (!isSelectionMode) {
                if (isFailed && onRetryClick != null) {
                    IconButton(
                        onClick = onRetryClick,
                        modifier = Modifier.size(36.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Default.Refresh,
                            contentDescription = stringResource(R.string.action_retry),
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }

                Box {
                    IconButton(
                        onClick = { showMenu = true },
                        modifier = Modifier.size(36.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Default.MoreVert,
                            contentDescription = stringResource(R.string.more_options),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                    DropdownMenu(
                        expanded = showMenu,
                        onDismissRequest = { showMenu = false },
                    ) {
                        if (isFailed || item.isMissingPhysicalFile) {
                            onRetryClick?.let { onRetry ->
                                DropdownMenuItem(
                                    leadingIcon = {
                                        Icon(
                                            imageVector = Icons.Default.Refresh,
                                            contentDescription = null,
                                        )
                                    },
                                    text = { Text(stringResource(if (item.isMissingPhysicalFile) R.string.action_redownload else R.string.action_retry)) },
                                    onClick = {
                                        showMenu = false
                                        onRetry()
                                    },
                                )
                            }
                        } else {
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.open_media)) },
                                onClick = {
                                    showMenu = false
                                    onClick()
                                },
                            )
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.share_media)) },
                                onClick = {
                                    showMenu = false
                                    onShareClick()
                                },
                            )
                            onInfoClick?.let { onInfo ->
                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.action_file_info)) },
                                    onClick = {
                                        showMenu = false
                                        onInfo()
                                    },
                                )
                            }
                            onConvertClick?.let { onConvert ->
                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.action_quick_convert)) },
                                    onClick = {
                                        showMenu = false
                                        onConvert()
                                    },
                                )
                            }
                            onSendToPcClick?.let { onSendToPc ->
                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.action_send_to_pc)) },
                                    onClick = {
                                        showMenu = false
                                        onSendToPc()
                                    },
                                )
                            }
                            onRenameClick?.let { onRename ->
                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.action_rename_file)) },
                                    onClick = {
                                        showMenu = false
                                        onRename()
                                    },
                                )
                            }
                        }
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.delete_history_item)) },
                            onClick = {
                                showMenu = false
                                onDeleteClick()
                            },
                        )
                    }
                }
            }
        }
    }
}
