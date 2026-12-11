package com.suzu.downloader.ui.browser

import androidx.compose.foundation.clickable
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
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Tab
import androidx.compose.material.icons.outlined.Security
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.suzu.downloader.R

internal data class WebViewLinkContextTarget(
    val linkUrl: String? = null,
    val imageUrl: String? = null,
    val title: String? = null,
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun WebViewLinkContextSheet(
    target: WebViewLinkContextTarget,
    onOpenInNewTab: (url: String) -> Unit,
    onOpenInBackgroundTab: (url: String) -> Unit,
    onCopyUrl: (url: String) -> Unit,
    onDownloadUrl: (url: String, suggestedTitle: String?) -> Unit,
    onSaveHtmlUrl: (url: String, suggestedTitle: String?) -> Unit,
    onDismiss: () -> Unit,
) {
    val primaryUrl = target.linkUrl ?: target.imageUrl ?: return
    val isLink = !target.linkUrl.isNullOrBlank()
    val hasSeparateImage = !target.imageUrl.isNullOrBlank() && target.imageUrl != target.linkUrl

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 24.dp),
        ) {
            Surface(
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 4.dp),
            ) {
                Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
                    Text(
                        text = target.title?.takeIf { it.isNotBlank() } ?: stringResource(
                            if (isLink) R.string.browser_context_link_title else R.string.browser_context_image_title
                        ),
                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = primaryUrl,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            Spacer(modifier = Modifier.height(8.dp))

            if (isLink) {
                ContextMenuActionRow(
                    icon = Icons.AutoMirrored.Filled.OpenInNew,
                    label = stringResource(R.string.browser_open_in_new_tab),
                    onClick = {
                        onOpenInNewTab(primaryUrl)
                        onDismiss()
                    },
                )
                ContextMenuActionRow(
                    icon = Icons.Default.Tab,
                    label = stringResource(R.string.browser_open_in_bg_tab),
                    onClick = {
                        onOpenInBackgroundTab(primaryUrl)
                        onDismiss()
                    },
                )
                ContextMenuActionRow(
                    icon = Icons.Default.ContentCopy,
                    label = stringResource(R.string.browser_copy_link),
                    onClick = {
                        onCopyUrl(primaryUrl)
                        onDismiss()
                    },
                )
                ContextMenuActionRow(
                    icon = Icons.Default.Download,
                    label = stringResource(R.string.browser_download_link),
                    onClick = {
                        onDownloadUrl(primaryUrl, target.title)
                        onDismiss()
                    },
                )
                ContextMenuActionRow(
                    icon = Icons.Default.Description,
                    label = stringResource(R.string.browser_save_html_page),
                    onClick = {
                        onSaveHtmlUrl(primaryUrl, target.title)
                        onDismiss()
                    },
                )
            } else {
                ContextMenuActionRow(
                    icon = Icons.Default.Image,
                    label = stringResource(R.string.browser_open_image_new_tab),
                    onClick = {
                        onOpenInNewTab(primaryUrl)
                        onDismiss()
                    },
                )
                ContextMenuActionRow(
                    icon = Icons.Default.ContentCopy,
                    label = stringResource(R.string.browser_copy_link),
                    onClick = {
                        onCopyUrl(primaryUrl)
                        onDismiss()
                    },
                )
                ContextMenuActionRow(
                    icon = Icons.Default.Download,
                    label = stringResource(R.string.browser_download_image),
                    onClick = {
                        onDownloadUrl(primaryUrl, target.title)
                        onDismiss()
                    },
                )
            }

            if (hasSeparateImage) {
                val imgUrl = target.imageUrl!!
                HorizontalDivider(modifier = Modifier.padding(vertical = 6.dp, horizontal = 20.dp))
                ContextMenuActionRow(
                    icon = Icons.Default.Image,
                    label = stringResource(R.string.browser_open_image_new_tab),
                    onClick = {
                        onOpenInNewTab(imgUrl)
                        onDismiss()
                    },
                )
                ContextMenuActionRow(
                    icon = Icons.Default.Download,
                    label = stringResource(R.string.browser_download_image),
                    onClick = {
                        onDownloadUrl(imgUrl, null)
                        onDismiss()
                    },
                )
            }
        }
    }
}

@Composable
private fun ContextMenuActionRow(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 24.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(20.dp),
        )
        Spacer(modifier = Modifier.width(16.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurface,
        )
    }
}

@Composable
internal fun BraveShieldsDialog(
    blockedCount: Int,
    shieldsEnabled: Boolean,
    onToggleShields: (Boolean) -> Unit,
    lastUpdatedTimestamp: Long,
    isUpdating: Boolean,
    onUpdateFilters: () -> Unit,
    onDismiss: () -> Unit,
) {
    val lastUpdatedLabel = if (lastUpdatedTimestamp > 0L) {
        val formatted = java.text.SimpleDateFormat("dd/MM/yyyy HH:mm", java.util.Locale.getDefault())
            .format(java.util.Date(lastUpdatedTimestamp))
        stringResource(R.string.adblock_filter_last_updated, formatted)
    } else {
        stringResource(R.string.adblock_filter_never_updated)
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        icon = {
            Icon(
                imageVector = Icons.Outlined.Security,
                contentDescription = null,
                tint = if (shieldsEnabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(30.dp),
            )
        },
        title = {
            Text(
                text = stringResource(R.string.brave_shields_title),
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
            )
        },
        text = {
            Column {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = stringResource(R.string.brave_shields_toggle_label),
                        style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                        modifier = Modifier.weight(1f),
                    )
                    Switch(
                        checked = shieldsEnabled,
                        onCheckedChange = onToggleShields,
                    )
                }
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = if (shieldsEnabled) {
                        stringResource(R.string.brave_shields_status, blockedCount)
                    } else {
                        stringResource(R.string.brave_shields_paused)
                    },
                    style = MaterialTheme.typography.bodyMedium,
                )
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = stringResource(R.string.adblock_filter_desc, lastUpdatedLabel),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        confirmButton = {
            Button(
                onClick = onUpdateFilters,
                enabled = !isUpdating,
                shape = RoundedCornerShape(10.dp),
            ) {
                if (isUpdating) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        strokeWidth = 2.dp,
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(stringResource(R.string.adblock_filter_updating))
                } else {
                    Icon(
                        imageVector = Icons.Default.Refresh,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(stringResource(R.string.adblock_filter_update_btn))
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.close))
            }
        },
    )
}

@Composable
internal fun SslErrorWarningDialog(
    host: String,
    onProceed: () -> Unit,
    onCancel: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onCancel,
        title = { Text(stringResource(R.string.ssl_error_dialog_title)) },
        text = { Text(stringResource(R.string.ssl_error_dialog_message, host)) },
        confirmButton = {
            TextButton(onClick = onProceed) {
                Text(
                    text = stringResource(R.string.ssl_error_proceed),
                    color = MaterialTheme.colorScheme.error,
                )
            }
        },
        dismissButton = {
            TextButton(onClick = onCancel) {
                Text(stringResource(R.string.cancel))
            }
        },
    )
}
