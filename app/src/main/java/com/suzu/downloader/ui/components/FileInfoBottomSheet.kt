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
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.Audiotrack
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SheetState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import kotlinx.coroutines.Dispatchers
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
    )
}

@OptIn(ExperimentalMaterial3Api::class)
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
    onDismiss: () -> Unit,
    sheetState: SheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    onOpenUrl: ((String) -> Unit)? = null,
) {
    val context = LocalContext.current
    var fileInfo by remember(fileName, mediaUri) { mutableStateOf<MediaFileInfo?>(null) }
    var isLoading by remember(fileName, mediaUri) { mutableStateOf(true) }

    LaunchedEffect(fileName, mediaUri) {
        isLoading = true
        fileInfo = extractMediaFileInfo(
            context = context,
            fileName = fileName,
            mediaUri = mediaUri,
            isVideo = isVideo,
            timestamp = timestamp,
            totalBytes = totalBytes,
        )
        isLoading = false
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface,
        tonalElevation = 8.dp,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 32.dp)
                .verticalScroll(rememberScrollState()),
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
                        if (fileInfo != null) {
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = fileInfo!!.formattedSize,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.primary,
                                fontWeight = FontWeight.Bold,
                            )
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(16.dp))
            HorizontalDivider()
            Spacer(modifier = Modifier.height(16.dp))

            if (isLoading) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 24.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    CircularProgressIndicator(modifier = Modifier.size(32.dp))
                }
            } else if (fileInfo != null) {
                val info = fileInfo!!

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
                }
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
