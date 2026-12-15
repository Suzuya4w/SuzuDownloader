package com.suzu.downloader.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.InsertDriveFile
import androidx.compose.material.icons.automirrored.filled.PlaylistAdd
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Audiotrack
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.DynamicFeed
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SheetState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.suzu.downloader.R
import com.suzu.downloader.data.model.MediaFormatOption
import com.suzu.downloader.data.model.PreviewItemState
import com.suzu.downloader.data.model.UnifiedPreviewSheetState
import com.suzu.downloader.downloader.DownloadFormatUtils

/**
 * Lembar Pratinjau Terpadu (Unified Preview Bottom Sheet)
 * Menampilkan seluruh media yang diekstrak (baik single maupun batch multi-URL),
 * memungkinkan pengguna memilih opsi resolusi/kualitas per item, dan
 * menyediakan tombol untuk langsung Mengunduh Sekarang atau Menjadwalkan.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun UnifiedPreviewBottomSheet(
    state: UnifiedPreviewSheetState,
    onDismissRequest: () -> Unit,
    onDownloadNowClick: () -> Unit,
    onScheduleClick: () -> Unit,
    onToggleSelect: (itemId: String) -> Unit,
    onSelectFormat: (itemId: String, format: MediaFormatOption) -> Unit,
    onToggleSaveToVault: (Boolean) -> Unit = {},
    onWatchNowClick: () -> Unit = {},
    onAddToWatchQueueClick: () -> Unit = {},
    onPreviewItemClick: ((PreviewItemState) -> Unit)? = null,
    sheetState: SheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
) {
    ModalBottomSheet(
        onDismissRequest = onDismissRequest,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface,
        tonalElevation = 8.dp,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
        ) {
            // Header: Judul & Ikon
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.primaryContainer,
                    modifier = Modifier.size(40.dp),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = if (state.items.size > 1) Icons.Default.DynamicFeed else Icons.Default.Download,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.size(22.dp),
                        )
                    }
                }
                Spacer(modifier = Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = if (state.items.size > 1) {
                            stringResource(R.string.unified_preview_title_count, state.items.size)
                        } else {
                            stringResource(R.string.unified_preview_title)
                        },
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        text = stringResource(
                            R.string.unified_preview_summary,
                            state.selectedCount,
                            state.items.size,
                            if (state.totalEstimatedBytes > 0L) DownloadFormatUtils.formatBytes(state.totalEstimatedBytes) else "—"
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            // Daftar item media yang dipratinjau
            val listState = rememberLazyListState()
            LazyColumn(
                state = listState,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 400.dp)
                    .preventSheetBounceOnScroll { listState.canScrollBackward },
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                items(state.items, key = { it.id }) { item ->
                    UnifiedPreviewItemCard(
                        item = item,
                        onToggleSelect = { onToggleSelect(item.id) },
                        onSelectFormat = { opt -> onSelectFormat(item.id, opt) },
                        onPreviewClick = if (onPreviewItemClick != null && item.isStreamable) {
                            { onPreviewItemClick(item) }
                        } else null,
                    )
                }
            }

            Spacer(modifier = Modifier.height(14.dp))
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
            Spacer(modifier = Modifier.height(10.dp))

            // Toggle Simpan ke Brankas Pribadi (Private Vault)
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = if (state.isSaveToVault) MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.5f) else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f),
                border = BorderStroke(
                    width = 1.dp,
                    color = if (state.isSaveToVault) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onToggleSaveToVault(!state.isSaveToVault) },
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        imageVector = if (state.isSaveToVault) Icons.Default.Lock else Icons.Default.LockOpen,
                        contentDescription = null,
                        tint = if (state.isSaveToVault) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(20.dp),
                    )
                    Spacer(modifier = Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = stringResource(R.string.vault_toggle_label),
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Text(
                            text = stringResource(R.string.vault_toggle_desc),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Switch(
                        checked = state.isSaveToVault,
                        onCheckedChange = { onToggleSaveToVault(it) },
                    )
                }
            }

            Spacer(modifier = Modifier.height(14.dp))

            val hasStreamableSelected = state.items.any { it.isSelected && it.isStreamable }
            if (hasStreamableSelected) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    FilledTonalButton(
                        onClick = onWatchNowClick,
                        modifier = Modifier
                            .weight(1f)
                            .height(44.dp),
                        shape = RoundedCornerShape(12.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Default.PlayArrow,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = stringResource(R.string.unified_preview_action_watch_now),
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                        )
                    }

                    OutlinedButton(
                        onClick = onAddToWatchQueueClick,
                        modifier = Modifier
                            .weight(1f)
                            .height(44.dp),
                        shape = RoundedCornerShape(12.dp),
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.PlaylistAdd,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = stringResource(R.string.unified_preview_action_add_queue),
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                        )
                    }
                }
                Spacer(modifier = Modifier.height(10.dp))
            }

            // Baris Tombol Aksi: Jadwalkan vs Unduh Sekarang
            // Sesuai standar UI/UX Material 3: Aksi sekunder di sebelah kiri, aksi utama/primer di sebelah kanan
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                if (state.isScheduleMode) {
                    // Mode Jadwal: Tombol Aksi Sekunder (Unduh Langsung) di Kiri
                    OutlinedButton(
                        onClick = onDownloadNowClick,
                        enabled = state.selectedCount > 0,
                        modifier = Modifier
                            .weight(0.9f)
                            .height(48.dp),
                        shape = RoundedCornerShape(14.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Default.Download,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = stringResource(R.string.unified_preview_action_download),
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                        )
                    }

                    // Mode Jadwal: Tombol Aksi Utama (Lanjut Jadwalkan) di Kanan (Highlighted)
                    Button(
                        onClick = onScheduleClick,
                        enabled = state.selectedCount > 0,
                        modifier = Modifier
                            .weight(1.1f)
                            .height(48.dp),
                        shape = RoundedCornerShape(14.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Default.Schedule,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = stringResource(R.string.unified_preview_action_schedule),
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                        )
                    }
                } else {
                    // Mode Standar: Tombol Aksi Sekunder (Jadwalkan) di Kiri
                    OutlinedButton(
                        onClick = onScheduleClick,
                        enabled = state.selectedCount > 0,
                        modifier = Modifier
                            .weight(0.9f)
                            .height(48.dp),
                        shape = RoundedCornerShape(14.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Default.Schedule,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = stringResource(R.string.action_schedule),
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                        )
                    }

                    // Mode Standar: Tombol Aksi Utama (Unduh Sekarang) di Kanan (Highlighted)
                    Button(
                        onClick = onDownloadNowClick,
                        enabled = state.selectedCount > 0,
                        modifier = Modifier
                            .weight(1.1f)
                            .height(48.dp),
                        shape = RoundedCornerShape(14.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Default.Download,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = stringResource(R.string.unified_preview_action_download),
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun UnifiedPreviewItemCard(
    item: PreviewItemState,
    onToggleSelect: () -> Unit,
    onSelectFormat: (MediaFormatOption) -> Unit,
    onPreviewClick: (() -> Unit)? = null,
) {
    var expandedDropdown by remember { mutableStateOf(false) }

    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(
            containerColor = if (item.isSelected) {
                MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)
            } else {
                MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.2f)
            },
        ),
        border = if (item.isSelected) {
            BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.25f))
        } else {
            BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.3f))
        },
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
        ) {
            // Header Baris: Checkbox + Thumbnail + Info
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Checkbox(
                    checked = item.isSelected,
                    onCheckedChange = { onToggleSelect() },
                    colors = CheckboxDefaults.colors(
                        checkedColor = MaterialTheme.colorScheme.primary,
                    ),
                    modifier = Modifier.size(24.dp),
                )

                Spacer(modifier = Modifier.width(10.dp))

                // Thumbnail / Icon Placeholder
                if (!item.thumbnailUri.isNullOrBlank()) {
                    AsyncImage(
                        model = item.thumbnailUri,
                        contentDescription = null,
                        modifier = Modifier
                            .size(54.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(MaterialTheme.colorScheme.surfaceVariant),
                        contentScale = ContentScale.Crop,
                    )
                } else {
                    Surface(
                        modifier = Modifier.size(54.dp),
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant,
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = when {
                                    item.isAudioOnly -> Icons.Default.Audiotrack
                                    item.isCarousel -> Icons.Default.PhotoLibrary
                                    item.isVideo -> Icons.Default.Videocam
                                    else -> Icons.AutoMirrored.Filled.InsertDriveFile
                                },
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(24.dp),
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.width(12.dp))

                // Judul & Badge
                Column(modifier = Modifier.weight(1f)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        PlatformBadge(platform = item.platform)
                        if (item.isCarousel) {
                            Surface(
                                shape = RoundedCornerShape(6.dp),
                                color = MaterialTheme.colorScheme.secondaryContainer,
                            ) {
                                Text(
                                    text = stringResource(R.string.unified_preview_carousel_badge, item.carouselCount),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                )
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(3.dp))

                    Text(
                        text = item.title,
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )

                    if (item.errorMessage != null) {
                        Text(
                            text = stringResource(R.string.unified_preview_offline_hint),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }

                if (onPreviewClick != null) {
                    Spacer(modifier = Modifier.width(6.dp))
                    IconButton(
                        onClick = onPreviewClick,
                        modifier = Modifier.size(34.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Default.PlayArrow,
                            contentDescription = stringResource(R.string.unified_preview_preview_item),
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(22.dp),
                        )
                    }
                }
            }

            // Format / Quality Selector Dropdown
            if (item.formatOptions.isNotEmpty()) {
                Spacer(modifier = Modifier.height(10.dp))

                val currentOpt = item.selectedFormat ?: item.formatOptions.first()
                val currentExt = currentOpt.ext?.lowercase().orEmpty()
                val currentUrlClean = currentOpt.downloadUrl.substringBefore('?').lowercase()
                val isPhoto = !currentOpt.isVideo && (
                    currentExt in listOf("jpg", "jpeg", "png", "webp", "gif") ||
                        currentUrlClean.endsWith(".jpg") ||
                        currentUrlClean.endsWith(".jpeg") ||
                        currentUrlClean.endsWith(".webp") ||
                        currentUrlClean.endsWith(".png") ||
                        currentOpt.id.contains("photo", ignoreCase = true)
                    )
                val isAudio = !currentOpt.isVideo && !isPhoto

                Box(modifier = Modifier.fillMaxWidth()) {
                    Surface(
                        onClick = { expandedDropdown = true },
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.surface,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(
                                imageVector = when {
                                    isPhoto -> Icons.Default.PhotoLibrary
                                    isAudio -> Icons.Default.Audiotrack
                                    else -> Icons.Default.Videocam
                                },
                                contentDescription = null,
                                tint = when {
                                    isPhoto -> MaterialTheme.colorScheme.secondary
                                    isAudio -> MaterialTheme.colorScheme.tertiary
                                    else -> MaterialTheme.colorScheme.primary
                                },
                                modifier = Modifier.size(18.dp),
                            )

                            Spacer(modifier = Modifier.width(8.dp))

                            Text(
                                text = currentOpt.label,
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Medium,
                                color = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.weight(1f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )

                            if (currentOpt.fileSizeEstimate != null && currentOpt.fileSizeEstimate > 0L) {
                                Surface(
                                    shape = RoundedCornerShape(6.dp),
                                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f),
                                    modifier = Modifier.padding(end = 6.dp),
                                ) {
                                    Text(
                                        text = DownloadFormatUtils.formatBytes(currentOpt.fileSizeEstimate),
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                    )
                                }
                            }

                            Icon(
                                imageVector = Icons.Default.ArrowDropDown,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(20.dp),
                            )
                        }
                    }

                    DropdownMenu(
                        expanded = expandedDropdown,
                        onDismissRequest = { expandedDropdown = false },
                        modifier = Modifier.background(MaterialTheme.colorScheme.surface),
                    ) {
                        for (opt in item.formatOptions) {
                            val optExt = opt.ext?.lowercase().orEmpty()
                            val optUrlClean = opt.downloadUrl.substringBefore('?').lowercase()
                            val optIsPhoto = !opt.isVideo && (
                                optExt in listOf("jpg", "jpeg", "png", "webp", "gif") ||
                                    optUrlClean.endsWith(".jpg") ||
                                    optUrlClean.endsWith(".jpeg") ||
                                    optUrlClean.endsWith(".webp") ||
                                    optUrlClean.endsWith(".png") ||
                                    opt.id.contains("photo", ignoreCase = true)
                                )
                            val optIsAudio = !opt.isVideo && !optIsPhoto
                            val isSelectedOption = opt.id == currentOpt.id

                            DropdownMenuItem(
                                text = {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                    ) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            modifier = Modifier.weight(1f, fill = false),
                                        ) {
                                            Icon(
                                                imageVector = when {
                                                    optIsPhoto -> Icons.Default.PhotoLibrary
                                                    optIsAudio -> Icons.Default.Audiotrack
                                                    else -> Icons.Default.Videocam
                                                },
                                                contentDescription = null,
                                                tint = when {
                                                    optIsPhoto -> MaterialTheme.colorScheme.secondary
                                                    optIsAudio -> MaterialTheme.colorScheme.tertiary
                                                    else -> MaterialTheme.colorScheme.primary
                                                },
                                                modifier = Modifier.size(16.dp),
                                            )
                                            Spacer(modifier = Modifier.width(8.dp))
                                            Text(
                                                text = opt.label,
                                                style = MaterialTheme.typography.bodyMedium,
                                                fontWeight = if (isSelectedOption) FontWeight.Bold else FontWeight.Normal,
                                                color = if (isSelectedOption) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                                            )
                                        }

                                        if (opt.fileSizeEstimate != null && opt.fileSizeEstimate > 0L) {
                                            Spacer(modifier = Modifier.width(12.dp))
                                            Text(
                                                text = DownloadFormatUtils.formatBytes(opt.fileSizeEstimate),
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                fontWeight = FontWeight.SemiBold,
                                            )
                                        }
                                    }
                                },
                                onClick = {
                                    onSelectFormat(opt)
                                    expandedDropdown = false
                                },
                            )
                        }
                    }
                }
            }
        }
    }
}
