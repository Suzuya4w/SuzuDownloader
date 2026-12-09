package com.suzu.downloader.ui.components

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.MediaStore
import android.provider.OpenableColumns
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsIgnoringVisibility
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.Audiotrack
import androidx.compose.material.icons.filled.Cancel
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.DriveFileRenameOutline
import androidx.compose.material.icons.outlined.Fingerprint
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Security
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SheetState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.suzu.downloader.R
import com.suzu.downloader.data.media.MediaStoreManager
import com.suzu.downloader.data.model.DownloadHistoryItem
import com.suzu.downloader.data.model.SupportedPlatform
import com.suzu.downloader.data.preferences.UserPreferencesRepository
import com.suzu.downloader.downloader.DownloadFormatUtils
import com.suzu.downloader.ui.util.LocaleHelper
import com.suzu.downloader.ui.viewer.MediaSlide
import com.suzu.downloader.util.ChecksumResult
import com.suzu.downloader.util.ChecksumUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date

data class MediaFileInfo(
    val formattedSize: String,
    val mimeType: String,
    val resolution: String?,
    val duration: String?,
    val storagePath: String?,
    val formattedDate: String?,
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FileInfoBottomSheet(
    item: DownloadHistoryItem,
    onDismiss: () -> Unit,
    sheetState: SheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    onOpenUrl: ((String) -> Unit)? = null,
    onExportToGallery: (() -> Unit)? = null,
    onMoveToVault: (() -> Unit)? = null,
    onRename: ((String) -> Unit)? = null,
) {
    FileInfoBottomSheet(
        fileName = item.fileName,
        mediaUri = item.mediaUri.orEmpty(),
        isVideo = item.isVideo,
        platform = item.platform.displayName,
        sourceUrl = item.sourceUrl,
        timestamp = item.timestamp,
        totalBytes = item.totalBytes,
        thumbnailUri = item.thumbnailUri,
        isVault = item.isVault,
        onExportToGallery = onExportToGallery,
        onMoveToVault = onMoveToVault,
        onRename = onRename,
        onDismiss = onDismiss,
        sheetState = sheetState,
        onOpenUrl = onOpenUrl,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FileInfoBottomSheet(
    slide: MediaSlide,
    onDismiss: () -> Unit,
    sheetState: SheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    onOpenUrl: ((String) -> Unit)? = null,
    onExportToGallery: (() -> Unit)? = null,
    onMoveToVault: (() -> Unit)? = null,
    onRename: ((String) -> Unit)? = null,
) {
    FileInfoBottomSheet(
        fileName = slide.fileName,
        mediaUri = slide.mediaUri,
        isVideo = slide.isVideo,
        platform = slide.platform,
        sourceUrl = slide.sourceUrl,
        timestamp = slide.timestamp,
        totalBytes = slide.fileSize,
        thumbnailUri = slide.thumbnailUri,
        onDismiss = onDismiss,
        sheetState = sheetState,
        onOpenUrl = onOpenUrl,
        onExportToGallery = onExportToGallery,
        onMoveToVault = onMoveToVault,
        onRename = onRename,
    )
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun FileInfoBottomSheet(
    fileName: String,
    mediaUri: String,
    isVideo: Boolean,
    platform: String?,
    sourceUrl: String?,
    timestamp: Long,
    totalBytes: Long,
    thumbnailUri: String? = null,
    isVault: Boolean = false,
    onExportToGallery: (() -> Unit)? = null,
    onMoveToVault: (() -> Unit)? = null,
    onRename: ((String) -> Unit)? = null,
    onDismiss: () -> Unit,
    sheetState: SheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    onOpenUrl: ((String) -> Unit)? = null,
) {
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    var fileInfo by remember(fileName, mediaUri) {
        mutableStateOf(
            getInitialMediaFileInfo(
                context = context,
                fileName = fileName,
                mediaUri = mediaUri,
                isVideo = isVideo,
                timestamp = timestamp,
                totalBytes = totalBytes,
            )
        )
    }

    var checksumResult by remember(fileName, mediaUri) { mutableStateOf<ChecksumResult?>(null) }
    var isCalculatingChecksum by remember(fileName, mediaUri) { mutableStateOf(false) }
    var checksumError by remember(fileName, mediaUri) { mutableStateOf<String?>(null) }
    var comparisonInput by remember(fileName, mediaUri) { mutableStateOf("") }

    var showExportConfirmDialog by remember(fileName, mediaUri) { mutableStateOf(false) }
    var showMoveToVaultConfirmDialog by remember(fileName, mediaUri) { mutableStateOf(false) }
    var showRenameDialog by remember(fileName, mediaUri) { mutableStateOf(false) }

    LaunchedEffect(fileName, mediaUri) {
        val updated = extractMediaFileInfo(
            context = context,
            fileName = fileName,
            mediaUri = mediaUri,
            isVideo = isVideo,
            timestamp = timestamp,
            totalBytes = totalBytes,
        )
        fileInfo = updated
    }

    val maxSheetHeight = (LocalConfiguration.current.screenHeightDp * 0.85f).dp
    val scrollState = rememberScrollState()

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface,
        tonalElevation = 8.dp,
        contentWindowInsets = { WindowInsets.navigationBarsIgnoringVisibility.only(WindowInsetsSides.Bottom) },
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = maxSheetHeight)
                .preventSheetBounceOnScroll { scrollState.canScrollBackward }
                .verticalScroll(
                    state = scrollState,
                    overscrollEffect = null,
                )
                .padding(horizontal = 20.dp)
                .padding(bottom = 32.dp),
        ) {
            // Header Top Bar
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Outlined.Info,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(24.dp),
                    )
                    Spacer(modifier = Modifier.width(10.dp))
                    Text(
                        text = stringResource(R.string.file_info_title),
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                    )
                }

                if (!platform.isNullOrBlank()) {
                    PlatformBadge(platform = SupportedPlatform.fromString(platform))
                }
            }

            // Media Preview Card
            Surface(
                modifier = Modifier.fillMaxWidth(),
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                shape = RoundedCornerShape(12.dp),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    val thumbSource = thumbnailUri?.takeIf { it.isNotBlank() } ?: mediaUri.takeIf { it.isNotBlank() }
                    if (!thumbSource.isNullOrBlank()) {
                        AsyncImage(
                            model = thumbSource,
                            contentDescription = null,
                            modifier = Modifier
                                .size(64.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .background(MaterialTheme.colorScheme.surfaceVariant),
                            contentScale = ContentScale.Crop,
                        )
                    } else {
                        val iconVector = when {
                            isVideo -> Icons.Default.Movie
                            DownloadFormatUtils.resolveMimeType(fileName, isVideo).startsWith("audio") -> Icons.Default.Audiotrack
                            DownloadFormatUtils.resolveMimeType(fileName, isVideo).startsWith("image") -> Icons.Default.Image
                            else -> Icons.Default.Description
                        }
                        Box(
                            modifier = Modifier
                                .size(64.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .background(MaterialTheme.colorScheme.primaryContainer),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = iconVector,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.size(32.dp),
                            )
                        }
                    }

                    Spacer(modifier = Modifier.width(14.dp))

                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = fileName,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 3,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = fileInfo.formattedSize,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.primary,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                    if (onRename != null) {
                        IconButton(
                            onClick = { showRenameDialog = true },
                            modifier = Modifier.size(36.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.DriveFileRenameOutline,
                                contentDescription = stringResource(R.string.action_rename_file),
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(20.dp),
                            )
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(16.dp))
            HorizontalDivider()
            Spacer(modifier = Modifier.height(16.dp))

            val info = fileInfo

            // Details List
            Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    InfoItemRow(
                        label = stringResource(R.string.file_info_size),
                        value = info.formattedSize,
                    )

                    InfoItemRow(
                        label = stringResource(R.string.file_info_format),
                        value = info.mimeType,
                    )

                    if (!info.resolution.isNullOrBlank()) {
                        InfoItemRow(
                            label = stringResource(R.string.file_info_resolution),
                            value = info.resolution,
                        )
                    }

                    if (!info.duration.isNullOrBlank()) {
                        InfoItemRow(
                            label = stringResource(R.string.file_info_duration),
                            value = info.duration,
                        )
                    }

                    if (!info.formattedDate.isNullOrBlank()) {
                        InfoItemRow(
                            label = stringResource(R.string.file_info_date),
                            value = info.formattedDate,
                        )
                    }

                    if (!info.storagePath.isNullOrBlank()) {
                        InfoItemRow(
                            label = stringResource(R.string.file_info_storage_path),
                            value = info.storagePath,
                            isMonospace = true,
                        )
                    }

                    val effectiveSourceUrl = if (!sourceUrl.isNullOrBlank() &&
                            (sourceUrl.startsWith("http://", ignoreCase = true) || sourceUrl.startsWith("https://", ignoreCase = true))) {
                        sourceUrl
                    } else {
                        DownloadFormatUtils.resolveUrlFromFileName(fileName)
                            ?: com.suzu.downloader.data.local.PersistentHistoryIndex.lookupSourceUrl(fileName)
                    }

                    if (!effectiveSourceUrl.isNullOrBlank()) {
                        Column(modifier = Modifier.fillMaxWidth()) {
                            Text(
                                text = stringResource(R.string.file_info_source_url),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = effectiveSourceUrl,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Spacer(modifier = Modifier.height(8.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                OutlinedButton(
                                    onClick = {
                                        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                                        cm?.setPrimaryClip(ClipData.newPlainText("Source URL", effectiveSourceUrl))
                                        Toast.makeText(
                                            context,
                                            context.getString(R.string.copied_to_clipboard),
                                            Toast.LENGTH_SHORT
                                        ).show()
                                    },
                                    modifier = Modifier.weight(1f),
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.ContentCopy,
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp),
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(
                                        text = stringResource(R.string.action_copy_url),
                                        fontSize = 12.sp,
                                    )
                                }

                                OutlinedButton(
                                    onClick = {
                                        if (onOpenUrl != null) {
                                            onOpenUrl(effectiveSourceUrl)
                                        } else {
                                            try {
                                                val intent = Intent(Intent.ACTION_VIEW, Uri.parse(effectiveSourceUrl))
                                                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                                context.startActivity(intent)
                                            } catch (_: Exception) {
                                                Toast.makeText(
                                                    context,
                                                    context.getString(R.string.error_invalid_url),
                                                    Toast.LENGTH_SHORT
                                                ).show()
                                            }
                                        }
                                    },
                                    modifier = Modifier.weight(1f),
                                ) {
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Filled.OpenInNew,
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp),
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(
                                        text = stringResource(R.string.action_open_url),
                                        fontSize = 12.sp,
                                    )
                                }
                            }
                        }
                    } else {
                        InfoItemRow(
                            label = stringResource(R.string.file_info_source_url),
                            value = stringResource(R.string.file_info_source_not_available),
                        )
                    }

                    Spacer(modifier = Modifier.height(8.dp))
                    HorizontalDivider()
                    Spacer(modifier = Modifier.height(8.dp))

                    if (isVault && onExportToGallery != null) {
                        Button(
                            onClick = { showExportConfirmDialog = true },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(44.dp),
                            shape = RoundedCornerShape(12.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Default.CloudUpload,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = stringResource(R.string.vault_action_export_gallery),
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                        Spacer(modifier = Modifier.height(10.dp))
                        HorizontalDivider()
                        Spacer(modifier = Modifier.height(8.dp))
                    } else if (!isVault && onMoveToVault != null) {
                        OutlinedButton(
                            onClick = { showMoveToVaultConfirmDialog = true },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(44.dp),
                            shape = RoundedCornerShape(12.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Default.Lock,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = stringResource(R.string.vault_action_move_to_vault),
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                        Spacer(modifier = Modifier.height(10.dp))
                        HorizontalDivider()
                        Spacer(modifier = Modifier.height(8.dp))
                    }

                    // Section Verifikasi Integritas Berkas (Checksum SHA-256 / MD5)
                    ChecksumVerifierSection(
                        checksumResult = checksumResult,
                        isCalculating = isCalculatingChecksum,
                        errorMessage = checksumError,
                        comparisonInput = comparisonInput,
                        onComparisonInputChange = { comparisonInput = it },
                        onCalculate = {
                            coroutineScope.launch {
                                isCalculatingChecksum = true
                                checksumError = null
                                val res = ChecksumUtils.calculateChecksums(context, mediaUri, fileName)
                                res.fold(
                                    onSuccess = { checksumResult = it },
                                    onFailure = { checksumError = it.message ?: context.getString(R.string.checksum_calc_failed) }
                                )
                                isCalculatingChecksum = false
                            }
                        }
                    )
                }
            }
        }

    if (showExportConfirmDialog) {
        AlertDialog(
            onDismissRequest = { showExportConfirmDialog = false },
            icon = {
                Icon(
                    imageVector = Icons.Default.CloudUpload,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                )
            },
            title = {
                Text(
                    text = stringResource(R.string.vault_export_confirm_title),
                    fontWeight = FontWeight.SemiBold,
                )
            },
            text = {
                Text(
                    text = stringResource(R.string.vault_export_confirm_msg, fileName),
                    style = MaterialTheme.typography.bodyMedium,
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        showExportConfirmDialog = false
                        onExportToGallery?.invoke()
                        onDismiss()
                    }
                ) {
                    Text(stringResource(R.string.vault_action_export_gallery))
                }
            },
            dismissButton = {
                TextButton(onClick = { showExportConfirmDialog = false }) {
                    Text(stringResource(R.string.cancel))
                }
            }
        )
    }

    if (showMoveToVaultConfirmDialog) {
        AlertDialog(
            onDismissRequest = { showMoveToVaultConfirmDialog = false },
            icon = {
                Icon(
                    imageVector = Icons.Default.Lock,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                )
            },
            title = {
                Text(
                    text = stringResource(R.string.vault_move_confirm_title),
                    fontWeight = FontWeight.SemiBold,
                )
            },
            text = {
                Text(
                    text = stringResource(R.string.vault_move_confirm_msg, fileName),
                    style = MaterialTheme.typography.bodyMedium,
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        showMoveToVaultConfirmDialog = false
                        onMoveToVault?.invoke()
                        onDismiss()
                    }
                ) {
                    Text(stringResource(R.string.vault_action_move_to_vault))
                }
            },
            dismissButton = {
                TextButton(onClick = { showMoveToVaultConfirmDialog = false }) {
                    Text(stringResource(R.string.cancel))
                }
            }
        )
    }

    if (showRenameDialog && onRename != null) {
        RenameFileDialog(
            currentFileName = fileName,
            onDismiss = { showRenameDialog = false },
            onConfirm = { newBaseOrFullName ->
                showRenameDialog = false
                onRename(newBaseOrFullName)
            },
        )
    }
}

@Composable
fun RenameFileDialog(
    currentFileName: String,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit,
) {
    val dotIdx = currentFileName.lastIndexOf('.')
    val hasExt = dotIdx > 0 && dotIdx < currentFileName.lastIndex
    val initialBase = if (hasExt) currentFileName.substring(0, dotIdx) else currentFileName
    val extension = if (hasExt) currentFileName.substring(dotIdx) else ""

    var editedBase by remember(currentFileName) { mutableStateOf(initialBase) }
    val sanitizedPreview = remember(editedBase, currentFileName) {
        MediaStoreManager.sanitizeRenamedFileName(editedBase, currentFileName)
    }
    val canSave = sanitizedPreview != null && sanitizedPreview != currentFileName

    AlertDialog(
        onDismissRequest = onDismiss,
        icon = {
            Icon(
                imageVector = Icons.Outlined.DriveFileRenameOutline,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
            )
        },
        title = {
            Text(
                text = stringResource(R.string.rename_file_dialog_title),
                fontWeight = FontWeight.SemiBold,
            )
        },
        text = {
            Column(modifier = Modifier.fillMaxWidth()) {
                OutlinedTextField(
                    value = editedBase,
                    onValueChange = { editedBase = it },
                    label = { Text(stringResource(R.string.rename_file_label)) },
                    suffix = if (extension.isNotEmpty()) {
                        {
                            Text(
                                text = extension,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    } else null,
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = stringResource(R.string.rename_file_preserve_url_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { onConfirm(editedBase) },
                enabled = canSave,
            ) {
                Text(stringResource(R.string.rename_file_confirm))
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
private fun ChecksumVerifierSection(
    checksumResult: ChecksumResult?,
    isCalculating: Boolean,
    errorMessage: String?,
    comparisonInput: String,
    onComparisonInputChange: (String) -> Unit,
    onCalculate: () -> Unit,
) {
    val context = LocalContext.current

    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = Icons.Outlined.Security,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(20.dp),
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = stringResource(R.string.checksum_title),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
            )
        }

        Spacer(modifier = Modifier.height(4.dp))
        Text(
            text = stringResource(R.string.checksum_desc),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        Spacer(modifier = Modifier.height(12.dp))

        if (checksumResult == null) {
            if (isCalculating) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center,
                ) {
                    CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                    Spacer(modifier = Modifier.width(12.dp))
                    Text(
                        text = stringResource(R.string.checksum_calculating),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
            } else {
                OutlinedButton(
                    onClick = onCalculate,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Fingerprint,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(text = stringResource(R.string.checksum_calculate_btn))
                }
            }

            if (!errorMessage.isNullOrBlank()) {
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = errorMessage,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }
        } else {
            // Tampilan Hash SHA-256
            ChecksumValueCard(
                label = stringResource(R.string.checksum_sha256_label),
                hashValue = checksumResult.sha256,
                onCopy = {
                    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                    cm?.setPrimaryClip(ClipData.newPlainText("SHA-256", checksumResult.sha256))
                    Toast.makeText(
                        context,
                        context.getString(R.string.checksum_copied, "SHA-256"),
                        Toast.LENGTH_SHORT
                    ).show()
                }
            )

            Spacer(modifier = Modifier.height(8.dp))

            // Tampilan Hash MD5
            ChecksumValueCard(
                label = stringResource(R.string.checksum_md5_label),
                hashValue = checksumResult.md5,
                onCopy = {
                    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                    cm?.setPrimaryClip(ClipData.newPlainText("MD5", checksumResult.md5))
                    Toast.makeText(
                        context,
                        context.getString(R.string.checksum_copied, "MD5"),
                        Toast.LENGTH_SHORT
                    ).show()
                }
            )

            Spacer(modifier = Modifier.height(14.dp))

            // Input Verifikasi Pembanding
            val verificationStatus = ChecksumUtils.verify(comparisonInput, checksumResult)

            OutlinedTextField(
                value = comparisonInput,
                onValueChange = onComparisonInputChange,
                modifier = Modifier.fillMaxWidth(),
                label = { Text(stringResource(R.string.checksum_compare_label)) },
                placeholder = { Text(stringResource(R.string.checksum_compare_hint), fontSize = 12.sp) },
                singleLine = true,
                trailingIcon = {
                    when (verificationStatus) {
                        ChecksumUtils.VerificationStatus.MATCH_SHA256,
                        ChecksumUtils.VerificationStatus.MATCH_MD5 -> {
                            Icon(
                                imageVector = Icons.Default.CheckCircle,
                                contentDescription = null,
                                tint = Color(0xFF2E7D32),
                            )
                        }
                        ChecksumUtils.VerificationStatus.MISMATCH -> {
                            Icon(
                                imageVector = Icons.Default.Cancel,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.error,
                            )
                        }
                        ChecksumUtils.VerificationStatus.EMPTY -> {}
                    }
                }
            )

            if (verificationStatus != ChecksumUtils.VerificationStatus.EMPTY) {
                Spacer(modifier = Modifier.height(6.dp))
                when (verificationStatus) {
                    ChecksumUtils.VerificationStatus.MATCH_SHA256 -> {
                        Text(
                            text = stringResource(R.string.checksum_match_sha256),
                            style = MaterialTheme.typography.bodySmall,
                            color = Color(0xFF2E7D32),
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                    ChecksumUtils.VerificationStatus.MATCH_MD5 -> {
                        Text(
                            text = stringResource(R.string.checksum_match_md5),
                            style = MaterialTheme.typography.bodySmall,
                            color = Color(0xFF2E7D32),
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                    ChecksumUtils.VerificationStatus.MISMATCH -> {
                        Text(
                            text = stringResource(R.string.checksum_mismatch),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                            fontWeight = FontWeight.Medium,
                        )
                    }
                    else -> {}
                }
            }
        }
    }
}

@Composable
private fun ChecksumValueCard(
    label: String,
    hashValue: String,
    onCopy: () -> Unit,
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f),
        shape = RoundedCornerShape(8.dp),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontWeight = FontWeight.Bold,
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = hashValue,
                    style = MaterialTheme.typography.bodySmall,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            IconButton(
                onClick = onCopy,
                modifier = Modifier.size(32.dp),
            ) {
                Icon(
                    imageVector = Icons.Outlined.ContentCopy,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp),
                    tint = MaterialTheme.colorScheme.primary,
                )
            }
        }
    }
}

@Composable
private fun InfoItemRow(
    label: String,
    value: String,
    isMonospace: Boolean = false,
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(modifier = Modifier.height(2.dp))
        Text(
            text = value,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Medium,
            fontFamily = if (isMonospace) FontFamily.Monospace else FontFamily.Default,
            color = MaterialTheme.colorScheme.onSurface,
        )
    }
}

fun getInitialMediaFileInfo(
    context: Context,
    fileName: String,
    mediaUri: String,
    isVideo: Boolean,
    timestamp: Long,
    totalBytes: Long,
): MediaFileInfo {
    val mimeType = DownloadFormatUtils.resolveMimeType(fileName, isVideo)
    val formattedDate = if (timestamp > 0) {
        val locale = LocaleHelper.getLocale(UserPreferencesRepository.getAppLanguageSync(context))
        SimpleDateFormat("d MMMM yyyy, HH:mm", locale).format(Date(timestamp))
    } else null
    val storagePath = if (mediaUri.startsWith("content://com.android.externalstorage.documents/")) {
        UserPreferencesRepository.getReadablePathFromTreeUri(mediaUri)
    } else {
        MediaStoreManager.resolveRelativeSubDir(fileName, isVideo) + "/" + fileName
    }
    return MediaFileInfo(
        formattedSize = DownloadFormatUtils.formatBytes(totalBytes),
        mimeType = mimeType,
        resolution = null,
        duration = null,
        storagePath = storagePath,
        formattedDate = formattedDate,
    )
}

suspend fun extractMediaFileInfo(
    context: Context,
    fileName: String,
    mediaUri: String,
    isVideo: Boolean,
    timestamp: Long,
    totalBytes: Long,
): MediaFileInfo = withContext(Dispatchers.IO) {
    var sizeBytes = totalBytes
    var storagePath: String? = null
    var resolution: String? = null
    var duration: String? = null

    // 1. Hitung Ukuran File & Storage Path dari URI
    if (mediaUri.isNotBlank()) {
        try {
            val uri = Uri.parse(mediaUri)
            if (uri.scheme.equals("file", ignoreCase = true)) {
                val file = File(uri.path.orEmpty())
                if (file.exists()) {
                    sizeBytes = file.length()
                    storagePath = file.absolutePath
                }
            } else if (uri.scheme.equals("content", ignoreCase = true)) {
                try {
                    context.contentResolver.openFileDescriptor(uri, "r")?.use { pfd ->
                        if (pfd.statSize > 0) sizeBytes = pfd.statSize
                    }
                } catch (_: Exception) {}

                try {
                    context.contentResolver.query(
                        uri,
                        arrayOf(
                            MediaStore.MediaColumns.DATA,
                            MediaStore.MediaColumns.RELATIVE_PATH,
                            OpenableColumns.SIZE
                        ),
                        null, null, null
                    )?.use { c ->
                        if (c.moveToFirst()) {
                            val sizeIdx = c.getColumnIndex(OpenableColumns.SIZE)
                            if (sizeIdx != -1 && sizeBytes <= 0) {
                                sizeBytes = c.getLong(sizeIdx)
                            }
                            val dataIdx = c.getColumnIndex(MediaStore.MediaColumns.DATA)
                            if (dataIdx != -1) {
                                val d = c.getString(dataIdx)
                                if (!d.isNullOrBlank()) storagePath = d
                            }
                            if (storagePath == null) {
                                val relIdx = c.getColumnIndex(MediaStore.MediaColumns.RELATIVE_PATH)
                                if (relIdx != -1) {
                                    val r = c.getString(relIdx)
                                    if (!r.isNullOrBlank()) storagePath = "$r$fileName"
                                }
                            }
                        }
                    }
                } catch (_: Exception) {}
            }
        } catch (_: Exception) {}
    }

    if (storagePath == null) {
        if (mediaUri.startsWith("content://com.android.externalstorage.documents/")) {
            storagePath = UserPreferencesRepository.getReadablePathFromTreeUri(mediaUri)
        }
        if (storagePath == null) {
            storagePath = MediaStoreManager.resolveRelativeSubDir(fileName, isVideo) + "/" + fileName
        }
    }

    val mimeType = DownloadFormatUtils.resolveMimeType(fileName, isVideo)
    val isAudio = !isVideo && mimeType.startsWith("audio")

    // 2. Ekstraksi Durasi & Resolusi Media
    if (mediaUri.isNotBlank()) {
        val uri = Uri.parse(mediaUri)
        if (isVideo || isAudio) {
            val retriever = MediaMetadataRetriever()
            try {
                if (uri.scheme.equals("file", ignoreCase = true)) {
                    retriever.setDataSource(uri.path)
                } else {
                    retriever.setDataSource(context, uri)
                }
                val durMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull()
                if (durMs != null && durMs > 0) {
                    duration = DownloadFormatUtils.formatDuration(durMs)
                }
                if (isVideo) {
                    val w = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)
                    val h = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)
                    val rot = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)
                    if (!w.isNullOrBlank() && !h.isNullOrBlank()) {
                        resolution = if (rot == "90" || rot == "270") "$h × $w px" else "$w × $h px"
                    }
                }
            } catch (_: Exception) {
            } finally {
                try { retriever.release() } catch (_: Exception) {}
            }
        } else if (mimeType.startsWith("image")) {
            try {
                val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                context.contentResolver.openInputStream(uri)?.use { stream ->
                    BitmapFactory.decodeStream(stream, null, opts)
                }
                if (opts.outWidth > 0 && opts.outHeight > 0) {
                    resolution = "${opts.outWidth} × ${opts.outHeight} px"
                }
            } catch (_: Exception) {}
        }
    }

    // 3. Tanggal & Waktu Terformat
    val formattedDate = if (timestamp > 0) {
        val locale = LocaleHelper.getLocale(UserPreferencesRepository.getAppLanguageSync(context))
        SimpleDateFormat("d MMMM yyyy, HH:mm", locale).format(Date(timestamp))
    } else null

    MediaFileInfo(
        formattedSize = DownloadFormatUtils.formatBytes(sizeBytes),
        mimeType = mimeType,
        resolution = resolution,
        duration = duration,
        storagePath = storagePath,
        formattedDate = formattedDate,
    )
}
