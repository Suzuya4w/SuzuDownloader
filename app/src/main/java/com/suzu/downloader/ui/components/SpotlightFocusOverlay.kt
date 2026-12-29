package com.suzu.downloader.ui.components

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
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
import androidx.compose.material.icons.automirrored.filled.InsertDriveFile
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.Album
import androidx.compose.material.icons.filled.Android
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.Checklist
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Downloading
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.FolderZip
import androidx.compose.material.icons.filled.HourglassTop
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PauseCircle
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.PlayCircle
import androidx.compose.material.icons.filled.Radio
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.DriveFileRenameOutline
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.graphicsLayer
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
import com.suzu.downloader.data.media.MediaStoreManager
import com.suzu.downloader.data.model.DownloadHistoryItem
import com.suzu.downloader.data.model.SupportedPlatform
import com.suzu.downloader.downloader.DownloadFormatUtils
import com.suzu.downloader.downloader.DownloadTelemetrySnapshot
import com.suzu.downloader.downloader.DownloadTelemetryTracker
import com.suzu.downloader.ui.screens.ActiveDownloadTask
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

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
    val coroutineScope = rememberCoroutineScope()
    val allTelemetry by DownloadTelemetryTracker.snapshots.collectAsState()
    val taskIdLong = remember(task.id) { task.id.toLongOrNull() }
    val telemetry = taskIdLong?.let { allTelemetry[it] }
    val isActivelyDownloading = !task.isPaused && !task.isQueued && !task.isScheduled
    val fileBadge = remember(task.title, task.isAudioOnly) { resolveActiveFileBadge(task) }
    var nowMs by remember { mutableLongStateOf(System.currentTimeMillis()) }

    LaunchedEffect(isActivelyDownloading, telemetry?.startedAtMs) {
        if (!isActivelyDownloading || telemetry == null) return@LaunchedEffect
        while (true) {
            nowMs = System.currentTimeMillis()
            delay(1000L)
        }
    }

    val backdropAlpha = remember { Animatable(0f) }
    val cardScale = remember { Animatable(0.80f) }
    val cardAlpha = remember { Animatable(0f) }
    val menuOffset = remember { Animatable(50f) }
    val menuAlpha = remember { Animatable(0f) }

    LaunchedEffect(Unit) {
        launch {
            backdropAlpha.animateTo(0.72f, tween(durationMillis = 220, easing = LinearOutSlowInEasing))
        }
        launch {
            cardAlpha.animateTo(1f, tween(durationMillis = 160, easing = LinearOutSlowInEasing))
        }
        launch {
            cardScale.animateTo(
                1f,
                spring(
                    dampingRatio = 0.72f,
                    stiffness = 380f,
                ),
            )
        }
        launch {
            delay(35)
            menuAlpha.animateTo(1f, tween(durationMillis = 180, easing = LinearOutSlowInEasing))
        }
        launch {
            delay(35)
            menuOffset.animateTo(
                0f,
                spring(
                    dampingRatio = 0.78f,
                    stiffness = 360f,
                ),
            )
        }
    }

    fun dismissWithAnim(action: (() -> Unit)? = null) {
        coroutineScope.launch {
            launch { backdropAlpha.animateTo(0f, tween(durationMillis = 120)) }
            launch { cardScale.animateTo(0.88f, tween(durationMillis = 120)) }
            launch { cardAlpha.animateTo(0f, tween(durationMillis = 120)) }
            launch { menuOffset.animateTo(25f, tween(durationMillis = 120)) }
            launch { menuAlpha.animateTo(0f, tween(durationMillis = 120)) }
            delay(120)
            action?.invoke()
            onDismiss()
        }
    }

    Dialog(
        onDismissRequest = { dismissWithAnim() },
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false,
        ),
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = backdropAlpha.value))
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = { dismissWithAnim() },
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
                    modifier = Modifier
                        .padding(bottom = 12.dp)
                        .graphicsLayer {
                            scaleX = cardScale.value
                            scaleY = cardScale.value
                            alpha = cardAlpha.value
                        },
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
                        .graphicsLayer {
                            scaleX = cardScale.value
                            scaleY = cardScale.value
                            alpha = cardAlpha.value
                        }
                        .border(
                            width = 1.5.dp,
                            color = MaterialTheme.colorScheme.primary.copy(alpha = 0.6f),
                            shape = RoundedCornerShape(20.dp),
                        ),
                ) {
                    Column(modifier = Modifier.padding(18.dp)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(46.dp)
                                    .background(
                                        color = when {
                                            task.isPaused -> MaterialTheme.colorScheme.tertiaryContainer
                                            task.isScheduled -> MaterialTheme.colorScheme.secondaryContainer
                                            task.isQueued -> MaterialTheme.colorScheme.surfaceVariant
                                            else -> MaterialTheme.colorScheme.primaryContainer
                                        },
                                        shape = CircleShape,
                                    ),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    imageVector = when {
                                        task.isPaused -> Icons.Default.PauseCircle
                                        task.isScheduled -> Icons.Default.Schedule
                                        task.isQueued -> Icons.Default.HourglassTop
                                        else -> fileBadge.icon
                                    },
                                    contentDescription = null,
                                    tint = when {
                                        task.isPaused -> MaterialTheme.colorScheme.tertiary
                                        task.isScheduled -> MaterialTheme.colorScheme.secondary
                                        task.isQueued -> MaterialTheme.colorScheme.onSurfaceVariant
                                        else -> MaterialTheme.colorScheme.onPrimaryContainer
                                    },
                                    modifier = Modifier.size(26.dp),
                                )
                            }
                            Spacer(modifier = Modifier.width(14.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    task.platform?.takeIf { it.isNotBlank() }?.let { plat ->
                                        PlatformBadge(platform = SupportedPlatform.fromString(plat))
                                    }
                                    Surface(
                                        shape = RoundedCornerShape(6.dp),
                                        color = MaterialTheme.colorScheme.secondaryContainer,
                                    ) {
                                        Text(
                                            text = fileBadge.label,
                                            fontSize = 10.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                        )
                                    }
                                    if (isActivelyDownloading && telemetry != null) {
                                        val modeBadge = when {
                                            telemetry.engineMode != null -> telemetry.engineMode
                                            telemetry.isMultiThreaded -> stringResource(R.string.spotlight_threads_active, telemetry.activeThreads)
                                            telemetry.isResumable -> stringResource(R.string.spotlight_resumable)
                                            else -> stringResource(R.string.spotlight_single_stream)
                                        }
                                        Surface(
                                            shape = RoundedCornerShape(6.dp),
                                            color = MaterialTheme.colorScheme.surfaceContainerHighest,
                                        ) {
                                            Text(
                                                text = modeBadge,
                                                fontSize = 10.sp,
                                                fontWeight = FontWeight.Medium,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                            )
                                        }
                                    }
                                }
                                Spacer(modifier = Modifier.height(4.dp))
                                Text(
                                    text = task.title,
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                                Spacer(modifier = Modifier.height(2.dp))
                                Text(
                                    text = if (task.isQueued && task.totalQueued > 0) {
                                        stringResource(R.string.queue_position_format, task.queuePosition, task.totalQueued)
                                    } else {
                                        task.status
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                val hostLabel = remember(task.targetUrl) {
                                    try {
                                        task.targetUrl?.let { java.net.URI(it).host?.removePrefix("www.") }
                                    } catch (_: Exception) {
                                        null
                                    }
                                }
                                val targetFolder = remember(task.title, task.isAudioOnly, fileBadge.isVideo) {
                                    if (task.isAudioOnly) {
                                        "Music/SuzuDownloader"
                                    } else {
                                        MediaStoreManager.resolveRelativeSubDir(
                                            displayName = task.title,
                                            isVideo = fileBadge.isVideo,
                                        )
                                    }
                                }
                                if (!hostLabel.isNullOrBlank() || targetFolder.isNotBlank()) {
                                    Spacer(modifier = Modifier.height(4.dp))
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        if (!hostLabel.isNullOrBlank()) {
                                            Row(verticalAlignment = Alignment.CenterVertically) {
                                                Icon(
                                                    imageVector = Icons.Default.Language,
                                                    contentDescription = null,
                                                    tint = MaterialTheme.colorScheme.primary,
                                                    modifier = Modifier.size(12.dp),
                                                )
                                                Spacer(modifier = Modifier.width(3.dp))
                                                Text(
                                                    text = hostLabel,
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = MaterialTheme.colorScheme.primary,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                )
                                            }
                                        }
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            modifier = Modifier.weight(1f, fill = false),
                                        ) {
                                            Icon(
                                                imageVector = Icons.Default.FolderOpen,
                                                contentDescription = null,
                                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                                modifier = Modifier.size(12.dp),
                                            )
                                            Spacer(modifier = Modifier.width(3.dp))
                                            Text(
                                                text = targetFolder,
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        Spacer(modifier = Modifier.height(14.dp))

                        // Steam-style Live Telemetry Panel (Sparkline + Current/Peak/Avg + Chunk Map)
                        if (isActivelyDownloading && telemetry != null) {
                            SteamTelemetryPanel(
                                telemetry = telemetry,
                                fallbackSpeedText = task.speed,
                            )
                            Spacer(modifier = Modifier.height(12.dp))
                        }

                        // Progress Section
                        val effectiveDownloaded = maxOf(task.downloadedBytes, telemetry?.downloadedBytes ?: 0L)
                        val effectiveTotal = if (task.totalBytes > 0L) task.totalBytes else (telemetry?.totalBytes ?: 0L)
                        val sizeSummary = when {
                            effectiveTotal > 0L -> "${DownloadFormatUtils.formatBytes(effectiveDownloaded)} / ${DownloadFormatUtils.formatBytes(effectiveTotal)}"
                            effectiveDownloaded > 0L -> DownloadFormatUtils.formatBytes(effectiveDownloaded)
                            else -> null
                        }
                        val etaText = remember(effectiveDownloaded, effectiveTotal, task.speed, telemetry?.avgSpeedBytesPerSec, telemetry?.currentSpeedBytesPerSec) {
                            val stableBps = when {
                                telemetry != null && telemetry.avgSpeedBytesPerSec > 0L -> telemetry.avgSpeedBytesPerSec
                                telemetry != null && telemetry.currentSpeedBytesPerSec > 0L -> telemetry.currentSpeedBytesPerSec
                                else -> 0L
                            }
                            if (stableBps > 0L && effectiveTotal > 0L && effectiveDownloaded < effectiveTotal) {
                                val remSec = ((effectiveTotal - effectiveDownloaded) / stableBps).coerceAtLeast(1L)
                                formatDurationCompact(remSec)
                            } else {
                                estimateRemainingTime(effectiveDownloaded, effectiveTotal, task.speed)
                            }
                        }
                        val elapsedLabel = if (isActivelyDownloading && telemetry != null) {
                            val elapsedSec = ((nowMs - telemetry.startedAtMs) / 1000L).coerceAtLeast(0L)
                            stringResource(R.string.spotlight_elapsed_format, formatDurationCompact(elapsedSec))
                        } else {
                            null
                        }

                        Column {
                            if (task.isIndeterminate) {
                                LinearProgressIndicator(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(8.dp)
                                        .clip(RoundedCornerShape(4.dp)),
                                    color = MaterialTheme.colorScheme.primary,
                                )
                            } else {
                                LinearProgressIndicator(
                                    progress = { task.progress / 100f },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(8.dp)
                                        .clip(RoundedCornerShape(4.dp)),
                                    color = MaterialTheme.colorScheme.primary,
                                )
                            }
                            Spacer(modifier = Modifier.height(8.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                val leftInfo = buildString {
                                    append("${task.progress}%")
                                    if (sizeSummary != null) {
                                        append(" • $sizeSummary")
                                    }
                                }
                                Text(
                                    text = leftInfo,
                                    style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.primary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f, fill = false),
                                )
                                val rightInfo = listOfNotNull(
                                    elapsedLabel,
                                    etaText?.let { stringResource(R.string.spotlight_eta_format, it) },
                                ).joinToString(" • ")
                                if (rightInfo.isNotBlank()) {
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text(
                                        text = rightInfo,
                                        style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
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
                    modifier = Modifier
                        .fillMaxWidth()
                        .graphicsLayer {
                            translationY = menuOffset.value
                            alpha = menuAlpha.value
                        },
                ) {
                    Column(modifier = Modifier.padding(vertical = 4.dp)) {
                        // Opsi 1: Prioritas Utama (#1) jika dalam antrean
                        if (task.isQueued && task.queuePosition > 1 && onSetPosition != null) {
                            SpotlightMenuItem(
                                icon = Icons.Default.Bolt,
                                label = stringResource(R.string.action_priority_boost),
                                onClick = {
                                    dismissWithAnim { onSetPosition(task, 1) }
                                },
                            )
                            HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
                        }

                        // Opsi 2: Lanjutkan / Jeda
                        if (task.isPaused) {
                            SpotlightMenuItem(
                                icon = Icons.Default.PlayArrow,
                                label = stringResource(R.string.action_resume),
                                tint = MaterialTheme.colorScheme.primary,
                                onClick = {
                                    dismissWithAnim { onResume(task) }
                                },
                            )
                        } else if (!task.isQueued && !task.isScheduled) {
                            SpotlightMenuItem(
                                icon = Icons.Default.Pause,
                                label = stringResource(R.string.action_pause),
                                tint = MaterialTheme.colorScheme.tertiary,
                                onClick = {
                                    dismissWithAnim { onPause(task) }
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
                                    dismissWithAnim()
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
                                    dismissWithAnim()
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
                                dismissWithAnim { onCancel(task) }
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
    onOpenExternal: (() -> Unit)? = null,
    onStartSmartRadio: (() -> Unit)? = null,
    onRename: (() -> Unit)? = null,
) {
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()

    val backdropAlpha = remember { Animatable(0f) }
    val cardScale = remember { Animatable(0.80f) }
    val cardAlpha = remember { Animatable(0f) }
    val menuOffset = remember { Animatable(50f) }
    val menuAlpha = remember { Animatable(0f) }

    LaunchedEffect(Unit) {
        launch {
            backdropAlpha.animateTo(0.72f, tween(durationMillis = 220, easing = LinearOutSlowInEasing))
        }
        launch {
            cardAlpha.animateTo(1f, tween(durationMillis = 160, easing = LinearOutSlowInEasing))
        }
        launch {
            cardScale.animateTo(
                1f,
                spring(
                    dampingRatio = 0.72f,
                    stiffness = 380f,
                ),
            )
        }
        launch {
            delay(35)
            menuAlpha.animateTo(1f, tween(durationMillis = 180, easing = LinearOutSlowInEasing))
        }
        launch {
            delay(35)
            menuOffset.animateTo(
                0f,
                spring(
                    dampingRatio = 0.78f,
                    stiffness = 360f,
                ),
            )
        }
    }

    fun dismissWithAnim(action: (() -> Unit)? = null) {
        coroutineScope.launch {
            launch { backdropAlpha.animateTo(0f, tween(durationMillis = 120)) }
            launch { cardScale.animateTo(0.88f, tween(durationMillis = 120)) }
            launch { cardAlpha.animateTo(0f, tween(durationMillis = 120)) }
            launch { menuOffset.animateTo(25f, tween(durationMillis = 120)) }
            launch { menuAlpha.animateTo(0f, tween(durationMillis = 120)) }
            delay(120)
            action?.invoke()
            onDismiss()
        }
    }

    Dialog(
        onDismissRequest = { dismissWithAnim() },
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false,
        ),
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = backdropAlpha.value))
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = { dismissWithAnim() },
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
                    modifier = Modifier
                        .padding(bottom = 12.dp)
                        .graphicsLayer {
                            scaleX = cardScale.value
                            scaleY = cardScale.value
                            alpha = cardAlpha.value
                        },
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
                        .graphicsLayer {
                            scaleX = cardScale.value
                            scaleY = cardScale.value
                            alpha = cardAlpha.value
                        }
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

                        // File Info Summary
                        Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
                            Text(
                                text = item.fileName,
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            Spacer(modifier = Modifier.height(2.dp))
                            Text(
                                text = item.platform.displayName,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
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
                    modifier = Modifier
                        .fillMaxWidth()
                        .graphicsLayer {
                            translationY = menuOffset.value
                            alpha = menuAlpha.value
                        },
                ) {
                    Column(modifier = Modifier.padding(vertical = 4.dp)) {
                        // 1. Putar Video / Media (Pemutar Internal SuzuDownloader)
                        SpotlightMenuItem(
                            icon = Icons.Default.PlayCircle,
                            label = stringResource(R.string.spotlight_action_play),
                            tint = MaterialTheme.colorScheme.primary,
                            onClick = {
                                dismissWithAnim { onPlay() }
                            },
                        )
                        HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))

                        if (onStartSmartRadio != null) {
                            SpotlightMenuItem(
                                icon = Icons.Default.Radio,
                                label = stringResource(R.string.music_spotlight_start_radio),
                                tint = MaterialTheme.colorScheme.primary,
                                onClick = {
                                    dismissWithAnim { onStartSmartRadio() }
                                },
                            )
                            HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
                        }

                        // 2. Buka di Aplikasi Lain (External App jika didukung)
                        if (onOpenExternal != null) {
                            SpotlightMenuItem(
                                icon = Icons.AutoMirrored.Filled.OpenInNew,
                                label = stringResource(R.string.action_open_external),
                                onClick = {
                                    dismissWithAnim { onOpenExternal() }
                                },
                            )
                            HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
                        }

                        // 3. Bagikan
                        SpotlightMenuItem(
                            icon = Icons.Default.Share,
                            label = stringResource(R.string.action_share),
                            onClick = {
                                dismissWithAnim { onShare() }
                            },
                        )
                        HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))

                        // 4. Detail File Info
                        SpotlightMenuItem(
                            icon = Icons.Outlined.Info,
                            label = stringResource(R.string.action_file_info),
                            onClick = {
                                dismissWithAnim { onInfo() }
                            },
                        )
                        HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))

                        if (onRename != null) {
                            SpotlightMenuItem(
                                icon = Icons.Outlined.DriveFileRenameOutline,
                                label = stringResource(R.string.action_rename_file),
                                onClick = {
                                    dismissWithAnim { onRename() }
                                },
                            )
                            HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
                        }

                        // 5. Salin Tautan & Buka di Browser jika tautan tersedia
                        val sourceUrl = item.sourceUrl?.takeIf { it.isNotBlank() }
                        if (sourceUrl != null) {
                            SpotlightMenuItem(
                                icon = Icons.Outlined.ContentCopy,
                                label = stringResource(R.string.action_copy_url),
                                onClick = {
                                    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                                    clipboard?.setPrimaryClip(ClipData.newPlainText("URL", sourceUrl))
                                    Toast.makeText(context, context.getString(R.string.copied_to_clipboard), Toast.LENGTH_SHORT).show()
                                    dismissWithAnim()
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
                                    dismissWithAnim()
                                },
                            )
                            HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
                        }

                        // 6. Mode Pilih Banyak
                        SpotlightMenuItem(
                            icon = Icons.Default.Checklist,
                            label = stringResource(R.string.action_multi_select),
                            onClick = {
                                dismissWithAnim { onMultiSelect() }
                            },
                        )
                        HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))

                        // 7. Hapus File
                        SpotlightMenuItem(
                            icon = Icons.Default.Delete,
                            label = stringResource(R.string.delete_history_item),
                            tint = MaterialTheme.colorScheme.error,
                            onClick = {
                                dismissWithAnim { onDelete() }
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

private data class ActiveFileBadge(
    val label: String,
    val icon: ImageVector,
    val isVideo: Boolean,
)

private fun resolveActiveFileBadge(task: ActiveDownloadTask): ActiveFileBadge {
    val ext = task.title.substringBefore('?').substringAfterLast('.', "").lowercase()
    return when {
        task.isAudioOnly || ext in setOf("mp3", "m4a", "aac", "wav", "ogg", "opus", "flac") ->
            ActiveFileBadge(label = if (ext.isNotBlank() && !task.isAudioOnly) ext.uppercase() else "Audio", icon = Icons.Default.MusicNote, isVideo = false)
        ext in setOf("iso", "img", "dmg") ->
            ActiveFileBadge(label = ext.uppercase(), icon = Icons.Default.Album, isVideo = false)
        ext in setOf("rar", "zip", "7z", "tar", "gz", "bz2", "xz", "tgz") ->
            ActiveFileBadge(label = ext.uppercase(), icon = Icons.Default.FolderZip, isVideo = false)
        ext in setOf("apk", "aab") ->
            ActiveFileBadge(label = ext.uppercase(), icon = Icons.Default.Android, isVideo = false)
        ext in setOf("exe", "msi", "deb", "rpm", "bin", "torrent") ->
            ActiveFileBadge(label = ext.uppercase(), icon = Icons.AutoMirrored.Filled.InsertDriveFile, isVideo = false)
        ext in setOf("pdf", "doc", "docx", "xls", "xlsx", "ppt", "pptx", "txt", "csv", "epub", "html", "htm") ->
            ActiveFileBadge(label = ext.uppercase(), icon = Icons.Default.Description, isVideo = false)
        ext in setOf("jpg", "jpeg", "png", "webp", "gif", "svg", "avif", "heic", "bmp") ->
            ActiveFileBadge(label = ext.uppercase(), icon = Icons.Default.Image, isVideo = false)
        ext in setOf("mp4", "mkv", "webm", "mov", "avi", "flv", "3gp", "m4v") ->
            ActiveFileBadge(label = "Video", icon = Icons.Default.Downloading, isVideo = true)
        else ->
            ActiveFileBadge(label = "File", icon = Icons.AutoMirrored.Filled.InsertDriveFile, isVideo = false)
    }
}

@Composable
private fun SteamTelemetryPanel(
    telemetry: DownloadTelemetrySnapshot,
    fallbackSpeedText: String?,
) {
    val primaryColor = MaterialTheme.colorScheme.primary
    val surfaceColor = MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.55f)
    val trackColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)
    val currentText = if (telemetry.currentSpeedBytesPerSec > 0L) {
        DownloadFormatUtils.formatSpeed(telemetry.currentSpeedBytesPerSec)
    } else {
        fallbackSpeedText?.takeIf { it.isNotBlank() } ?: "—"
    }
    val peakText = if (telemetry.peakSpeedBytesPerSec > 0L) {
        DownloadFormatUtils.formatSpeed(telemetry.peakSpeedBytesPerSec)
    } else {
        currentText
    }
    val avgText = if (telemetry.avgSpeedBytesPerSec > 0L) {
        DownloadFormatUtils.formatSpeed(telemetry.avgSpeedBytesPerSec)
    } else {
        currentText
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(surfaceColor)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        // 3-Column Metrics Row ala Steam Downloads
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            SteamMetricItem(
                label = stringResource(R.string.spotlight_metric_current),
                value = currentText,
                valueColor = primaryColor,
                modifier = Modifier.weight(1f),
            )
            SteamMetricItem(
                label = stringResource(R.string.spotlight_metric_peak),
                value = peakText,
                valueColor = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f),
            )
            SteamMetricItem(
                label = stringResource(R.string.spotlight_metric_average),
                value = avgText,
                valueColor = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f),
            )
        }

        // Real-time Speed Histogram (ala Steam)
        val history = telemetry.speedHistory
        if (history.isNotEmpty()) {
            val peakRef = maxOf(telemetry.peakSpeedBytesPerSec, history.maxOrNull() ?: 0L, 1L)
            Canvas(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(42.dp),
            ) {
                val maxBars = 40
                val barGap = 2.dp.toPx()
                val slotWidth = size.width / maxBars
                val barWidth = (slotWidth - barGap).coerceAtLeast(1.5f)
                val dashEffect = PathEffect.dashPathEffect(floatArrayOf(6f, 6f), 0f)

                // Subtle peak line
                drawLine(
                    color = primaryColor.copy(alpha = 0.25f),
                    start = Offset(0f, 2f),
                    end = Offset(size.width, 2f),
                    strokeWidth = 1.dp.toPx(),
                    pathEffect = dashEffect,
                )
                // Baseline
                drawLine(
                    color = trackColor,
                    start = Offset(0f, size.height - 1f),
                    end = Offset(size.width, size.height - 1f),
                    strokeWidth = 1.dp.toPx(),
                )

                val offsetSlots = (maxBars - history.size).coerceAtLeast(0)
                history.forEachIndexed { idx, speed ->
                    val ratio = (speed.toFloat() / peakRef.toFloat()).coerceIn(0.06f, 1f)
                    val barHeight = (size.height - 4f) * ratio
                    val x = (offsetSlots + idx) * slotWidth
                    val y = size.height - 2f - barHeight
                    val isLatest = idx == history.lastIndex
                    val barColor = if (isLatest) primaryColor else primaryColor.copy(alpha = 0.42f)
                    drawRoundRect(
                        color = barColor,
                        topLeft = Offset(x, y),
                        size = Size(barWidth, barHeight),
                        cornerRadius = CornerRadius(2.dp.toPx(), 2.dp.toPx()),
                    )
                }
            }
        }

        // Multi-Thread Chunk Segment Map
        if (telemetry.chunkProgress.size > 1) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Default.Speed,
                            contentDescription = null,
                            tint = primaryColor,
                            modifier = Modifier.size(12.dp),
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = stringResource(R.string.spotlight_threads_active, telemetry.chunkProgress.size),
                            fontSize = 10.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    if (telemetry.isResumed) {
                        Text(
                            text = stringResource(R.string.spotlight_resumed),
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Medium,
                            color = primaryColor,
                        )
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(3.dp),
                ) {
                    telemetry.chunkProgress.forEach { chunkRatio ->
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .height(5.dp)
                                .clip(RoundedCornerShape(3.dp))
                                .background(trackColor),
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth(chunkRatio.coerceIn(0f, 1f))
                                    .height(5.dp)
                                    .clip(RoundedCornerShape(3.dp))
                                    .background(
                                        Brush.horizontalGradient(
                                            listOf(primaryColor.copy(alpha = 0.78f), primaryColor),
                                        ),
                                    ),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SteamMetricItem(
    label: String,
    value: String,
    valueColor: Color,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier) {
        Text(
            text = label,
            fontSize = 10.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
        )
        Text(
            text = value,
            style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
            fontWeight = FontWeight.Bold,
            color = valueColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

private fun formatDurationCompact(totalSeconds: Long): String {
    val safe = totalSeconds.coerceAtLeast(0L)
    val hrs = safe / 3600L
    val mins = (safe % 3600L) / 60L
    val secs = safe % 60L
    return when {
        hrs > 0 -> "${hrs}j ${mins}m"
        mins > 0 -> "${mins}m ${secs}d"
        else -> "${secs}d"
    }
}

private fun estimateRemainingTime(
    downloadedBytes: Long,
    totalBytes: Long,
    speedText: String?,
): String? {
    if (totalBytes <= 0L || downloadedBytes >= totalBytes || speedText.isNullOrBlank()) return null
    val match = Regex("""([\d.,]+)\s*(B|KB|MB|GB)/s""", RegexOption.IGNORE_CASE).find(speedText) ?: return null
    val num = match.groupValues[1].replace(',', '.').toDoubleOrNull() ?: return null
    if (num <= 0.0) return null
    val unitMultiplier = when (match.groupValues[2].uppercase()) {
        "GB" -> 1024.0 * 1024.0 * 1024.0
        "MB" -> 1024.0 * 1024.0
        "KB" -> 1024.0
        else -> 1.0
    }
    val bytesPerSec = num * unitMultiplier
    val remainingSec = ((totalBytes - downloadedBytes) / bytesPerSec).toLong().coerceAtLeast(1L)
    return formatDurationCompact(remainingSec)
}
