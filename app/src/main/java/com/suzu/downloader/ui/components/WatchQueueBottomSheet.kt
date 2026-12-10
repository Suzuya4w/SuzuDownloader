package com.suzu.downloader.ui.components

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitVerticalTouchSlopOrCancellation
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.gestures.verticalDrag
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.FormatListBulleted
import androidx.compose.material.icons.automirrored.filled.PlaylistPlay
import androidx.compose.material.icons.filled.Audiotrack
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.DragHandle
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.Lightbulb
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.PlayCircleOutline
import androidx.compose.material.icons.filled.VideoLibrary
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SheetState
import androidx.compose.material3.Surface
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import coil.compose.AsyncImage
import com.suzu.downloader.R
import com.suzu.downloader.data.preferences.UserPreferencesRepository
import com.suzu.downloader.data.repository.StreamPlaylistRepository
import com.suzu.downloader.orchestrator.QueueOrchestrator
import com.suzu.downloader.sniffer.SniffedMediaItem
import com.suzu.downloader.sniffer.SnifferGroupMode
import com.suzu.downloader.sniffer.SnifferMediaGroup
import com.suzu.downloader.sniffer.SnifferMediaGrouper
import com.suzu.downloader.sniffer.StreamUrlResolver
import com.suzu.downloader.ui.browser.AssignSnifferGroupDialog
import com.suzu.downloader.ui.browser.BrowserActivity
import com.suzu.downloader.ui.browser.MergeSnifferGroupDialog
import com.suzu.downloader.ui.browser.RenameSnifferGroupDialog
import com.suzu.downloader.ui.browser.SnifferDropAction
import com.suzu.downloader.ui.browser.SnifferDropTargetEntry
import com.suzu.downloader.ui.browser.SnifferFloatingDragGhost
import com.suzu.downloader.ui.browser.SnifferGroupDropZoneBar
import com.suzu.downloader.ui.browser.SnifferGroupHeaderRow
import com.suzu.downloader.ui.viewer.MediaViewerActivity
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WatchQueueBottomSheet(
    onDismissRequest: () -> Unit,
    sheetState: SheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
) {
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    val focusManager = LocalFocusManager.current
    val keyboardController = LocalSoftwareKeyboardController.current

    val queuedItems by StreamPlaylistRepository.playlist.collectAsState()
    var inputUrlText by remember { mutableStateOf("") }
    var isResolving by remember { mutableStateOf(false) }
    var showClearConfirmDialog by remember { mutableStateOf(false) }
    var showTipBanner by remember { mutableStateOf(true) }

    // Mode tampilan Daftar Streaming (Per Seri vs Daftar) + state grouping interaktif
    var isGroupedView by remember {
        mutableStateOf(UserPreferencesRepository.isWatchQueueGroupedSync(context))
    }
    var collapsedGroupKeys by remember { mutableStateOf<Set<String>>(emptySet()) }
    var hasInitializedCollapse by remember { mutableStateOf(false) }

    // Dialog & Drag-to-Group state
    var assignGroupTargets by remember { mutableStateOf<Pair<List<SniffedMediaItem>, Boolean>?>(null) }
    var renamingGroupTarget by remember { mutableStateOf<SnifferMediaGroup?>(null) }
    var mergingGroupTarget by remember { mutableStateOf<SnifferMediaGroup?>(null) }
    var draggingGroupItem by remember { mutableStateOf<SniffedMediaItem?>(null) }
    var draggingSourceGroupKey by remember { mutableStateOf<String?>(null) }
    var dragPointerInRoot by remember { mutableStateOf(Offset.Zero) }
    var sheetRootInRoot by remember { mutableStateOf(Offset.Zero) }
    var hoveredDropTarget by remember { mutableStateOf<SnifferDropTargetEntry?>(null) }
    val dropTargetsMap = remember { mutableStateMapOf<String, SnifferDropTargetEntry>() }
    val haptic = LocalHapticFeedback.current

    val otherGroupLabel = stringResource(R.string.sniffer_group_other)
    val queueGroups = remember(queuedItems, otherGroupLabel) {
        SnifferMediaGrouper.groupItems(
            items = queuedItems,
            mode = SnifferGroupMode.SERIES,
            otherGroupLabel = otherGroupLabel,
            naturalSortEpisodes = false,
            preserveGroupOrder = true,
        )
    }
    val availableGroupTitles = remember(queueGroups) {
        queueGroups
            .filter { !it.isFallbackOther }
            .map { it.title }
            .distinctBy { SnifferMediaGrouper.normalizeGroupKey(it) }
    }
    val itemGlobalIndexMap = remember(queuedItems) {
        queuedItems.mapIndexed { idx, item -> item.id to idx }.toMap()
    }

    // Smart initial collapse: jika antrian panjang (> 8) & punya beberapa grup, lipat folder besar
    // agar user langsung melihat seluruh urutan seri (misal Konosuba -> Sakurasou -> Nisekoi).
    LaunchedEffect(isGroupedView, queueGroups.size, queuedItems.size) {
        if (!hasInitializedCollapse && isGroupedView && queuedItems.size > 8 && queueGroups.size > 1) {
            val largeGroupKeys = queueGroups.filter { it.items.size >= 3 }.map { it.key }.toSet()
            if (largeGroupKeys.isNotEmpty()) {
                collapsedGroupKeys = largeGroupKeys
            }
            hasInitializedCollapse = true
        }
    }

    fun applyQueueGroupChange(
        targets: List<SniffedMediaItem>,
        newGroupName: String?,
        preserveInPlace: Boolean = false,
        toastMessage: String? = null,
    ) {
        if (targets.isEmpty()) return
        val cleanGroup = newGroupName?.trim()?.takeIf { it.isNotEmpty() }
        val targetIds = targets.map { it.id }.toSet()

        if (preserveInPlace && cleanGroup != null) {
            StreamPlaylistRepository.updateCustomGroups(targetIds.associateWith { cleanGroup })
        } else if (cleanGroup != null) {
            val targetNormKey = SnifferMediaGrouper.normalizeGroupKey(cleanGroup)
            val sourceGroupIndex = queueGroups.indexOfFirst { grp -> grp.items.any { it.id in targetIds } }
            val movedItems = queuedItems
                .filter { it.id in targetIds }
                .map { it.copy(customGroup = cleanGroup) }
            val hadTargetGroup = queueGroups.any { grp ->
                !grp.isFallbackOther && SnifferMediaGrouper.normalizeGroupKey(grp.title) == targetNormKey
            }
            val reordered = buildList {
                queueGroups.forEachIndexed { grpIdx, grp ->
                    val remaining = grp.items.filter { it.id !in targetIds }
                    val isTargetGroup = !grp.isFallbackOther &&
                        SnifferMediaGrouper.normalizeGroupKey(grp.title) == targetNormKey
                    addAll(remaining)
                    if (isTargetGroup) {
                        addAll(movedItems)
                    } else if (!hadTargetGroup && grpIdx == sourceGroupIndex) {
                        addAll(movedItems)
                    }
                }
                if (!hadTargetGroup && sourceGroupIndex !in queueGroups.indices) {
                    addAll(movedItems)
                }
            }
            StreamPlaylistRepository.setPlaylist(reordered)
        } else {
            val updatedList = queuedItems.map { item ->
                if (item.id in targetIds) item.copy(customGroup = null) else item
            }
            val regrouped = SnifferMediaGrouper.groupItems(
                items = updatedList,
                mode = SnifferGroupMode.SERIES,
                otherGroupLabel = otherGroupLabel,
                naturalSortEpisodes = false,
                preserveGroupOrder = true,
            )
            StreamPlaylistRepository.setPlaylist(regrouped.flatMap { it.items })
        }

        if (!toastMessage.isNullOrBlank()) {
            Toast.makeText(context, toastMessage, Toast.LENGTH_SHORT).show()
        }
    }

    fun resolveHoveredDropTarget(pointerInRoot: Offset): SnifferDropTargetEntry? {
        return dropTargetsMap.values
            .filter { entry ->
                val expanded = entry.boundsInRoot.inflate(14f)
                expanded.contains(pointerInRoot)
            }
            .maxByOrNull { it.priority }
    }

    fun finishGroupDrag(commitDrop: Boolean) {
        val dragged = draggingGroupItem
        val target = hoveredDropTarget
        draggingGroupItem = null
        draggingSourceGroupKey = null
        hoveredDropTarget = null
        if (!commitDrop || dragged == null || target == null) return

        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
        when (val action = target.action) {
            is SnifferDropAction.AssignGroup -> {
                applyQueueGroupChange(
                    targets = listOf(dragged),
                    newGroupName = action.groupTitle,
                    toastMessage = context.getString(R.string.sniffer_group_moved_snackbar, action.groupTitle),
                )
            }
            SnifferDropAction.CreateNewGroup -> {
                assignGroupTargets = listOf(dragged) to true
            }
            SnifferDropAction.ResetToAuto -> {
                applyQueueGroupChange(
                    targets = listOf(dragged),
                    newGroupName = null,
                    toastMessage = context.getString(R.string.sniffer_group_reset_snackbar),
                )
            }
        }
    }

    fun enqueueDownloadItems(itemsToDownload: List<SniffedMediaItem>) {
        if (itemsToDownload.isEmpty()) return
        coroutineScope.launch {
            var successCount = 0
            itemsToDownload.forEach { target ->
                try {
                    QueueOrchestrator.enqueue(
                        context = context,
                        url = target.pageUrl.ifBlank { target.url },
                        isAudioOnly = !target.isVideo,
                        customTitle = target.title,
                        directMediaUrl = target.url,
                        thumbnailUri = target.thumbnailUri,
                        preferredQuality = target.quality,
                        headersJson = target.headersJson,
                    )
                    successCount++
                } catch (_: Exception) {
                }
            }
            if (successCount > 0) {
                Toast.makeText(
                    context,
                    context.getString(R.string.sniffer_download_enqueued),
                    Toast.LENGTH_SHORT,
                ).show()
            }
        }
    }

    fun addUrlToQueue() {
        val raw = inputUrlText.trim()
        if (raw.isBlank()) return
        focusManager.clearFocus()
        keyboardController?.hide()

        coroutineScope.launch {
            isResolving = true
            when (val result = StreamUrlResolver.resolveStreamItems(context, raw)) {
                is StreamUrlResolver.BatchResolveResult.Success -> {
                    val items = result.sniffedItems
                    if (items.size == 1) {
                        val added = StreamPlaylistRepository.addItem(items.first())
                        if (added) {
                            Toast.makeText(context, context.getString(R.string.watch_queue_item_added), Toast.LENGTH_SHORT).show()
                            inputUrlText = ""
                        } else {
                            Toast.makeText(context, context.getString(R.string.watch_queue_item_exists), Toast.LENGTH_SHORT).show()
                        }
                    } else {
                        val beforeCount = StreamPlaylistRepository.size()
                        StreamPlaylistRepository.addItems(items)
                        val addedCount = (StreamPlaylistRepository.size() - beforeCount).coerceAtLeast(0)
                        val msg = if (addedCount > 0) {
                            context.getString(R.string.watch_queue_items_added, addedCount)
                        } else {
                            context.getString(R.string.watch_queue_all_items_exist)
                        }
                        Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                        inputUrlText = ""
                    }
                }
                is StreamUrlResolver.BatchResolveResult.Error -> {
                    Toast.makeText(context, result.message, Toast.LENGTH_LONG).show()
                }
            }
            isResolving = false
        }
    }

    // Dialog Konfirmasi Hapus Semua Antrian (Double Confirm)
    if (showClearConfirmDialog) {
        AlertDialog(
            onDismissRequest = { showClearConfirmDialog = false },
            title = {
                Text(
                    text = stringResource(R.string.watch_queue_confirm_clear_title),
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                )
            },
            text = {
                Text(
                    text = stringResource(R.string.watch_queue_confirm_clear_message, queuedItems.size),
                    style = MaterialTheme.typography.bodyMedium,
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        StreamPlaylistRepository.clearPlaylist()
                        showClearConfirmDialog = false
                        Toast.makeText(context, context.getString(R.string.watch_queue_clear), Toast.LENGTH_SHORT).show()
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError,
                    ),
                    shape = RoundedCornerShape(10.dp),
                ) {
                    Text(stringResource(R.string.watch_queue_confirm_clear_btn))
                }
            },
            dismissButton = {
                OutlinedButton(
                    onClick = { showClearConfirmDialog = false },
                    shape = RoundedCornerShape(10.dp),
                ) {
                    Text(stringResource(R.string.cancel))
                }
            },
        )
    }

    // Dialog Pindah / Buat Grup Kustom untuk Item Antrian
    assignGroupTargets?.let { (targets, focusNewOnly) ->
        AssignSnifferGroupDialog(
            targetCount = targets.size,
            existingGroups = availableGroupTitles,
            hasCustomAssigned = targets.any { !it.customGroup.isNullOrBlank() },
            focusNewGroupOnly = focusNewOnly,
            onSelectGroup = { groupName ->
                applyQueueGroupChange(
                    targets = targets,
                    newGroupName = groupName,
                    toastMessage = context.getString(R.string.sniffer_group_moved_snackbar, groupName),
                )
                assignGroupTargets = null
            },
            onResetToAuto = {
                applyQueueGroupChange(
                    targets = targets,
                    newGroupName = null,
                    toastMessage = context.getString(R.string.sniffer_group_reset_snackbar),
                )
                assignGroupTargets = null
            },
            onDismiss = { assignGroupTargets = null },
        )
    }

    // Dialog Ganti Nama Grup Antrian (posisi grup tetap di tempatnya)
    renamingGroupTarget?.let { group ->
        RenameSnifferGroupDialog(
            initialGroupName = group.title,
            onConfirm = { newName ->
                applyQueueGroupChange(
                    targets = group.items,
                    newGroupName = newName,
                    preserveInPlace = true,
                    toastMessage = context.getString(R.string.sniffer_group_moved_snackbar, newName),
                )
                renamingGroupTarget = null
            },
            onDismiss = { renamingGroupTarget = null },
        )
    }

    // Dialog Gabungkan Grup Antrian ke Grup Lain
    mergingGroupTarget?.let { sourceGroup ->
        val otherTargets = availableGroupTitles.filter {
            SnifferMediaGrouper.normalizeGroupKey(it) != SnifferMediaGrouper.normalizeGroupKey(sourceGroup.title)
        }
        MergeSnifferGroupDialog(
            sourceGroupTitle = sourceGroup.title,
            targetGroupTitles = otherTargets,
            onConfirmMerge = { targetTitle ->
                applyQueueGroupChange(
                    targets = sourceGroup.items,
                    newGroupName = targetTitle,
                    toastMessage = context.getString(R.string.sniffer_group_merged_snackbar, targetTitle),
                )
                mergingGroupTarget = null
            },
            onDismiss = { mergingGroupTarget = null },
        )
    }

    ModalBottomSheet(
        onDismissRequest = onDismissRequest,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface,
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .onGloballyPositioned { coords -> sheetRootInRoot = coords.positionInRoot() },
        ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 32.dp),
        ) {
            // Header: Title & Actions
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.weight(1f, fill = false),
                ) {
                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.primaryContainer),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.PlaylistPlay,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.size(24.dp),
                        )
                    }
                    Spacer(modifier = Modifier.width(12.dp))
                    Column {
                        Text(
                            text = stringResource(R.string.watch_queue_sheet_title),
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Text(
                            text = stringResource(R.string.watch_queue_sheet_subtitle, queuedItems.size),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (queuedItems.isNotEmpty()) {
                        Button(
                            onClick = {
                                MediaViewerActivity.startPlaylist(context, 0)
                                onDismissRequest()
                            },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.primary,
                            ),
                            shape = RoundedCornerShape(12.dp),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                            modifier = Modifier.height(34.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Default.PlayArrow,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(
                                text = stringResource(R.string.watch_queue_play_all),
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                            )
                        }

                        Spacer(modifier = Modifier.width(6.dp))

                        IconButton(
                            onClick = { showClearConfirmDialog = true },
                        ) {
                            Icon(
                                imageVector = Icons.Default.DeleteSweep,
                                contentDescription = stringResource(R.string.watch_queue_clear),
                                tint = MaterialTheme.colorScheme.error,
                            )
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(14.dp))

            // Catatan / Tips Banner Edukasi Sesi Token
            if (showTipBanner) {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f),
                    ),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(10.dp),
                        verticalAlignment = Alignment.Top,
                    ) {
                        Icon(
                            imageVector = Icons.Default.Lightbulb,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier
                                .size(20.dp)
                                .padding(top = 2.dp),
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = stringResource(R.string.watch_queue_tip_title),
                                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            Spacer(modifier = Modifier.height(2.dp))
                            Text(
                                text = stringResource(R.string.watch_queue_tip_desc),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                lineHeight = 16.sp,
                            )
                        }
                        IconButton(
                            onClick = { showTipBanner = false },
                            modifier = Modifier.size(24.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Default.Close,
                                contentDescription = stringResource(R.string.clear),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                                modifier = Modifier.size(16.dp),
                            )
                        }
                    }
                }
                Spacer(modifier = Modifier.height(12.dp))
            }

            // Kolom "+ Tambah Tautan Stream Langsung"
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                OutlinedTextField(
                    value = inputUrlText,
                    onValueChange = { inputUrlText = it },
                    modifier = Modifier.weight(1f),
                    placeholder = {
                        Text(
                            text = stringResource(R.string.watch_queue_add_input_hint),
                            style = MaterialTheme.typography.bodySmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    },
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Default.Link,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(18.dp),
                        )
                    },
                    trailingIcon = {
                        if (inputUrlText.isNotEmpty()) {
                            IconButton(onClick = { inputUrlText = "" }) {
                                Icon(
                                    imageVector = Icons.Default.Clear,
                                    contentDescription = stringResource(R.string.clear),
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                        } else {
                            IconButton(
                                onClick = {
                                    val cb = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                                    val text = cb?.primaryClip?.getItemAt(0)?.coerceToText(context)?.toString()?.trim()
                                    if (!text.isNullOrBlank()) {
                                        inputUrlText = text
                                    }
                                },
                            ) {
                                Icon(
                                    imageVector = Icons.Default.ContentPaste,
                                    contentDescription = stringResource(R.string.paste),
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                        }
                    },
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Uri,
                        imeAction = ImeAction.Done,
                    ),
                    keyboardActions = KeyboardActions(
                        onDone = { addUrlToQueue() },
                    ),
                )

                Spacer(modifier = Modifier.width(8.dp))

                Button(
                    onClick = { addUrlToQueue() },
                    enabled = inputUrlText.isNotBlank() && !isResolving,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.primary,
                        contentColor = MaterialTheme.colorScheme.onPrimary,
                        disabledContainerColor = if (isResolving) {
                            MaterialTheme.colorScheme.primary.copy(alpha = 0.9f)
                        } else {
                            MaterialTheme.colorScheme.onSurface.copy(alpha = 0.12f)
                        },
                        disabledContentColor = if (isResolving) {
                            MaterialTheme.colorScheme.onPrimary
                        } else {
                            MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f)
                        },
                    ),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.height(52.dp),
                ) {
                    if (isResolving) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(20.dp),
                            strokeWidth = 2.5.dp,
                            color = MaterialTheme.colorScheme.onPrimary,
                        )
                    } else {
                        Text(
                            text = stringResource(R.string.watch_queue_add_btn),
                            fontWeight = FontWeight.Bold,
                        )
                    }
                }
            }

            if (isResolving) {
                Spacer(modifier = Modifier.height(10.dp))
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f),
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(16.dp),
                                strokeWidth = 2.2.dp,
                                color = MaterialTheme.colorScheme.primary,
                            )
                            Spacer(modifier = Modifier.width(10.dp))
                            Text(
                                text = stringResource(R.string.watch_queue_resolving_detail),
                                style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold),
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                            )
                        }
                        Spacer(modifier = Modifier.height(8.dp))
                        LinearProgressIndicator(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(3.dp)
                                .clip(RoundedCornerShape(2.dp)),
                            color = MaterialTheme.colorScheme.primary,
                            trackColor = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.18f),
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            // Mode Toggle Bar (Per Seri vs Daftar) + Drop Zone Bar saat dragging ke grup
            if (queuedItems.size > 1) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    FilterChip(
                        selected = isGroupedView,
                        onClick = {
                            if (!isGroupedView) {
                                isGroupedView = true
                                UserPreferencesRepository.saveWatchQueueGroupedSync(context, true)
                            }
                        },
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Default.VideoLibrary,
                                contentDescription = null,
                                modifier = Modifier.size(15.dp),
                            )
                        },
                        label = {
                            Text(
                                text = stringResource(R.string.sniffer_group_mode_series),
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontWeight = if (isGroupedView) FontWeight.Bold else FontWeight.Medium,
                                ),
                            )
                        },
                    )

                    FilterChip(
                        selected = !isGroupedView,
                        onClick = {
                            if (isGroupedView) {
                                isGroupedView = false
                                draggingGroupItem = null
                                draggingSourceGroupKey = null
                                hoveredDropTarget = null
                                UserPreferencesRepository.saveWatchQueueGroupedSync(context, false)
                            }
                        },
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.FormatListBulleted,
                                contentDescription = null,
                                modifier = Modifier.size(15.dp),
                            )
                        },
                        label = {
                            Text(
                                text = stringResource(R.string.sniffer_group_mode_flat),
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontWeight = if (!isGroupedView) FontWeight.Bold else FontWeight.Medium,
                                ),
                            )
                        },
                    )
                }

                if (isGroupedView) {
                    SnifferGroupDropZoneBar(
                        visible = draggingGroupItem != null,
                        draggedItem = draggingGroupItem,
                        sourceGroupKey = draggingSourceGroupKey,
                        availableGroupTitles = availableGroupTitles,
                        hoveredTargetKey = hoveredDropTarget?.key,
                        onRegisterDropTarget = { key, entry -> dropTargetsMap[key] = entry },
                        onUnregisterDropTarget = { key -> dropTargetsMap.remove(key) },
                    )
                    if (draggingGroupItem == null && queueGroups.size > 1) {
                        Text(
                            text = stringResource(R.string.watch_queue_group_mode_hint),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.78f),
                            modifier = Modifier.padding(top = 2.dp),
                        )
                    }
                }

                Spacer(modifier = Modifier.height(8.dp))
            } else {
                Spacer(modifier = Modifier.height(4.dp))
            }

            // Body: Empty State vs Playlist Items
            if (queuedItems.isEmpty()) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 40.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Icon(
                        imageVector = Icons.Default.PlayCircleOutline,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f),
                        modifier = Modifier.size(56.dp),
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                    Text(
                        text = stringResource(R.string.watch_queue_empty_title),
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = stringResource(R.string.watch_queue_empty_desc),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                        modifier = Modifier.padding(horizontal = 24.dp),
                    )
                }
            } else {
                val listState = rememberLazyListState()
                var draggedItemKey by remember { mutableStateOf<String?>(null) }
                var draggingOffsetY by remember { mutableFloatStateOf(0f) }
                var deletingIds by remember { mutableStateOf(setOf<String>()) }
                val effectiveGrouped = isGroupedView && queuedItems.size > 1
                val canFlatReorder = !effectiveGrouped && queuedItems.size > 1

                LazyColumn(
                    state = listState,
                    userScrollEnabled = draggedItemKey == null && draggingGroupItem == null,
                    modifier = Modifier
                        .fillMaxWidth()
                        .preventSheetBounceOnScroll { listState.canScrollBackward },
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    if (effectiveGrouped) {
                        queueGroups.forEachIndexed { groupIndex, group ->
                            val isExpanded = group.key !in collapsedGroupKeys
                            val isSameSourceGroup = draggingSourceGroupKey == group.key
                            val dropHeaderKey = "drop_header_${group.key}"
                            val canAcceptHeaderDrop = draggingGroupItem != null && !isSameSourceGroup && !group.isFallbackOther
                            val otherGroupsCount = availableGroupTitles.count {
                                SnifferMediaGrouper.normalizeGroupKey(it) != SnifferMediaGrouper.normalizeGroupKey(group.title)
                            }

                            item(key = "wq_grp_hdr_${group.key}") {
                                SnifferGroupHeaderRow(
                                    group = group,
                                    isExpanded = isExpanded,
                                    isSelectionMode = false,
                                    isDraggingAnyItem = draggingGroupItem != null,
                                    isDropHovered = hoveredDropTarget?.key == dropHeaderKey,
                                    canAcceptDrop = canAcceptHeaderDrop,
                                    hasOtherGroupsToMerge = otherGroupsCount > 0,
                                    canMoveGroupUp = groupIndex > 0,
                                    canMoveGroupDown = groupIndex < queueGroups.lastIndex,
                                    onMoveGroupUp = if (queueGroups.size > 1) {
                                        {
                                            if (groupIndex > 0) {
                                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                val reordered = SnifferMediaGrouper.reorderGroupBlocks(
                                                    groups = queueGroups,
                                                    fromGroupIndex = groupIndex,
                                                    toGroupIndex = groupIndex - 1,
                                                )
                                                StreamPlaylistRepository.setPlaylist(reordered)
                                            }
                                        }
                                    } else null,
                                    onMoveGroupDown = if (queueGroups.size > 1) {
                                        {
                                            if (groupIndex < queueGroups.lastIndex) {
                                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                val reordered = SnifferMediaGrouper.reorderGroupBlocks(
                                                    groups = queueGroups,
                                                    fromGroupIndex = groupIndex,
                                                    toGroupIndex = groupIndex + 1,
                                                )
                                                StreamPlaylistRepository.setPlaylist(reordered)
                                            }
                                        }
                                    } else null,
                                    onToggleExpand = {
                                        collapsedGroupKeys = if (isExpanded) {
                                            collapsedGroupKeys + group.key
                                        } else {
                                            collapsedGroupKeys - group.key
                                        }
                                    },
                                    onPlayGroup = {
                                        MediaViewerActivity.startOnlineStreamPlaylist(context, group.items, 0)
                                        onDismissRequest()
                                    },
                                    onAddGroupToQueue = null,
                                    onDownloadGroup = {
                                        enqueueDownloadItems(group.items)
                                    },
                                    onRenameGroup = if (!group.isFallbackOther) {
                                        { renamingGroupTarget = group }
                                    } else null,
                                    onMergeGroup = if (otherGroupsCount > 0) {
                                        { mergingGroupTarget = group }
                                    } else null,
                                    onResetGroupToAuto = {
                                        applyQueueGroupChange(
                                            targets = group.items,
                                            newGroupName = null,
                                            toastMessage = context.getString(R.string.sniffer_group_reset_snackbar),
                                        )
                                    },
                                    onDeleteGroup = {
                                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                        val removed = StreamPlaylistRepository.removeItems(group.items.map { it.id }.toSet())
                                        if (removed > 0) {
                                            Toast.makeText(
                                                context,
                                                context.getString(R.string.watch_queue_group_removed, removed),
                                                Toast.LENGTH_SHORT,
                                            ).show()
                                        }
                                    },
                                    onRegisterHeaderDropTarget = { k, entry -> dropTargetsMap[k] = entry },
                                    onUnregisterHeaderDropTarget = { k -> dropTargetsMap.remove(k) },
                                )
                            }

                            if (isExpanded) {
                                itemsIndexed(
                                    items = group.items,
                                    key = { _, item -> "wq_grp_${group.key}_${item.id}" },
                                ) { _, item ->
                                    val globalIdx = itemGlobalIndexMap[item.id] ?: 0
                                    val rowKey = "wq_grp_${group.key}_${item.id}"
                                    WatchQueueDismissibleRow(
                                        item = item,
                                        itemKey = rowKey,
                                        globalIndex = globalIdx,
                                        totalCount = queuedItems.size,
                                        listState = listState,
                                        canReorder = false,
                                        canDragToGroup = true,
                                        isDragging = false,
                                        isGroupDragged = draggingGroupItem?.id == item.id,
                                        isAnyDragActive = draggingGroupItem != null,
                                        draggingOffsetY = 0f,
                                        isDeleting = item.id in deletingIds,
                                        onFlatDragStart = {},
                                        onFlatDragDelta = {},
                                        onFlatDragEnd = {},
                                        onGroupDragStart = { pointer ->
                                            draggingGroupItem = item
                                            draggingSourceGroupKey = group.key
                                            dragPointerInRoot = pointer
                                            hoveredDropTarget = resolveHoveredDropTarget(pointer)
                                        },
                                        onGroupDragMove = { pointer ->
                                            dragPointerInRoot = pointer
                                            val nextTarget = resolveHoveredDropTarget(pointer)
                                            if (nextTarget?.key != hoveredDropTarget?.key && nextTarget != null) {
                                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                            }
                                            hoveredDropTarget = nextTarget
                                        },
                                        onGroupDragEnd = { finishGroupDrag(commitDrop = true) },
                                        onGroupDragCancel = { finishGroupDrag(commitDrop = false) },
                                        onPlayItem = {
                                            MediaViewerActivity.startPlaylist(context, initialIndex = globalIdx)
                                            onDismissRequest()
                                        },
                                        onRemoveSwipe = {
                                            StreamPlaylistRepository.removeItem(item.id)
                                            Toast.makeText(context, context.getString(R.string.watch_queue_item_swiped), Toast.LENGTH_SHORT).show()
                                        },
                                        onRemoveButton = {
                                            if (item.id !in deletingIds) {
                                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                                deletingIds = deletingIds + item.id
                                                coroutineScope.launch {
                                                    kotlinx.coroutines.delay(220L)
                                                    StreamPlaylistRepository.removeItem(item.id)
                                                    deletingIds = deletingIds - item.id
                                                    Toast.makeText(context, context.getString(R.string.sniffer_queue_removed), Toast.LENGTH_SHORT).show()
                                                }
                                            }
                                        },
                                        onMoveUp = { StreamPlaylistRepository.moveUp(globalIdx) },
                                        onMoveDown = { StreamPlaylistRepository.moveDown(globalIdx) },
                                        onMoveToGroup = { assignGroupTargets = listOf(item) to false },
                                        onDownloadItem = { enqueueDownloadItems(listOf(item)) },
                                        onOpenSourcePage = {
                                            if (item.pageUrl.isNotBlank()) {
                                                val intent = BrowserActivity.createIntent(context, item.pageUrl).apply {
                                                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                                }
                                                context.startActivity(intent)
                                            }
                                        },
                                        onCopyUrl = {
                                            val cb = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                                            cb?.setPrimaryClip(ClipData.newPlainText("Stream URL", item.url))
                                            Toast.makeText(context, context.getString(R.string.sniffer_url_copied), Toast.LENGTH_SHORT).show()
                                        },
                                    )
                                }
                            }
                        }
                    } else {
                        itemsIndexed(
                            items = queuedItems,
                            key = { _, item -> item.id },
                        ) { index, item ->
                            val isDragging = draggedItemKey == item.id
                            fun handleVerticalDragStep(dragAmount: Float) {
                                draggingOffsetY += dragAmount
                                val visibleItems = listState.layoutInfo.visibleItemsInfo
                                val currentInfo = visibleItems.firstOrNull { it.key == item.id } ?: return
                                val currentIdx = currentInfo.index
                                val draggedCenterY = currentInfo.offset + draggingOffsetY + currentInfo.size / 2f

                                val targetInfo = if (draggingOffsetY > 0f) {
                                    visibleItems.firstOrNull { info ->
                                        info.index == currentIdx + 1 &&
                                            draggedCenterY > info.offset + info.size / 2f
                                    }
                                } else if (draggingOffsetY < 0f) {
                                    visibleItems.firstOrNull { info ->
                                        info.index == currentIdx - 1 &&
                                            draggedCenterY < info.offset + info.size / 2f
                                    }
                                } else null

                                if (targetInfo != null) {
                                    val targetIdx = targetInfo.index
                                    val stepDelta = if (targetIdx > currentIdx) {
                                        (targetInfo.offset + targetInfo.size) - (currentInfo.offset + currentInfo.size)
                                    } else {
                                        targetInfo.offset - currentInfo.offset
                                    }
                                    if (StreamPlaylistRepository.moveItem(currentIdx, targetIdx)) {
                                        draggingOffsetY -= stepDelta
                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    }
                                }
                            }

                            WatchQueueDismissibleRow(
                                item = item,
                                itemKey = item.id,
                                globalIndex = index,
                                totalCount = queuedItems.size,
                                listState = listState,
                                canReorder = canFlatReorder,
                                canDragToGroup = false,
                                isDragging = isDragging,
                                isGroupDragged = false,
                                isAnyDragActive = draggedItemKey != null,
                                draggingOffsetY = draggingOffsetY,
                                isDeleting = item.id in deletingIds,
                                onFlatDragStart = {
                                    draggedItemKey = item.id
                                    draggingOffsetY = 0f
                                },
                                onFlatDragDelta = { deltaY -> handleVerticalDragStep(deltaY) },
                                onFlatDragEnd = {
                                    draggedItemKey = null
                                    draggingOffsetY = 0f
                                },
                                onGroupDragStart = {},
                                onGroupDragMove = {},
                                onGroupDragEnd = {},
                                onGroupDragCancel = {},
                                onPlayItem = {
                                    MediaViewerActivity.startPlaylist(context, initialIndex = index)
                                    onDismissRequest()
                                },
                                onRemoveSwipe = {
                                    StreamPlaylistRepository.removeItem(item.id)
                                    Toast.makeText(context, context.getString(R.string.watch_queue_item_swiped), Toast.LENGTH_SHORT).show()
                                },
                                onRemoveButton = {
                                    if (item.id !in deletingIds) {
                                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                        deletingIds = deletingIds + item.id
                                        coroutineScope.launch {
                                            kotlinx.coroutines.delay(220L)
                                            StreamPlaylistRepository.removeItem(item.id)
                                            deletingIds = deletingIds - item.id
                                            Toast.makeText(context, context.getString(R.string.sniffer_queue_removed), Toast.LENGTH_SHORT).show()
                                        }
                                    }
                                },
                                onMoveUp = { StreamPlaylistRepository.moveUp(index) },
                                onMoveDown = { StreamPlaylistRepository.moveDown(index) },
                                onMoveToGroup = null,
                                onDownloadItem = { enqueueDownloadItems(listOf(item)) },
                                onOpenSourcePage = {
                                    if (item.pageUrl.isNotBlank()) {
                                        val intent = BrowserActivity.createIntent(context, item.pageUrl).apply {
                                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                        }
                                        context.startActivity(intent)
                                    }
                                },
                                onCopyUrl = {
                                    val cb = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                                    cb?.setPrimaryClip(ClipData.newPlainText("Stream URL", item.url))
                                    Toast.makeText(context, context.getString(R.string.sniffer_url_copied), Toast.LENGTH_SHORT).show()
                                },
                            )
                        }
                    }
                }
            }
        }

        // Floating Drag Ghost saat menyeret item ke Drop Zone / Header Grup
        draggingGroupItem?.let { dragged ->
            SnifferFloatingDragGhost(
                item = dragged,
                pointerInRoot = dragPointerInRoot,
                sheetRootInRoot = sheetRootInRoot,
                hoveredTargetLabel = hoveredDropTarget?.label,
            )
        }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun androidx.compose.foundation.lazy.LazyItemScope.WatchQueueDismissibleRow(
    item: SniffedMediaItem,
    itemKey: String,
    globalIndex: Int,
    totalCount: Int,
    listState: androidx.compose.foundation.lazy.LazyListState,
    canReorder: Boolean,
    canDragToGroup: Boolean,
    isDragging: Boolean,
    isGroupDragged: Boolean,
    isAnyDragActive: Boolean,
    draggingOffsetY: Float,
    isDeleting: Boolean,
    onFlatDragStart: () -> Unit,
    onFlatDragDelta: (Float) -> Unit,
    onFlatDragEnd: () -> Unit,
    onGroupDragStart: (Offset) -> Unit,
    onGroupDragMove: (Offset) -> Unit,
    onGroupDragEnd: () -> Unit,
    onGroupDragCancel: () -> Unit,
    onPlayItem: () -> Unit,
    onRemoveSwipe: () -> Unit,
    onRemoveButton: () -> Unit,
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit,
    onMoveToGroup: (() -> Unit)?,
    onDownloadItem: () -> Unit,
    onOpenSourcePage: () -> Unit,
    onCopyUrl: () -> Unit,
) {
    val haptic = LocalHapticFeedback.current
    var handlePosInRoot by remember { mutableStateOf(Offset.Zero) }
    var cardPosInRoot by remember { mutableStateOf(Offset.Zero) }

    val currentOnFlatDragStart by rememberUpdatedState(onFlatDragStart)
    val currentOnFlatDragDelta by rememberUpdatedState(onFlatDragDelta)
    val currentOnFlatDragEnd by rememberUpdatedState(onFlatDragEnd)
    val currentOnGroupDragStart by rememberUpdatedState(onGroupDragStart)
    val currentOnGroupDragMove by rememberUpdatedState(onGroupDragMove)
    val currentOnGroupDragEnd by rememberUpdatedState(onGroupDragEnd)
    val currentOnGroupDragCancel by rememberUpdatedState(onGroupDragCancel)

    @Suppress("DEPRECATION")
    val dismissState = rememberSwipeToDismissBoxState(
        confirmValueChange = { value ->
            if (value == SwipeToDismissBoxValue.EndToStart) {
                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                onRemoveSwipe()
                true
            } else false
        },
        positionalThreshold = { totalDistance -> totalDistance * 0.65f },
    )

    val isPastThreshold = dismissState.targetValue == SwipeToDismissBoxValue.EndToStart
    val isSwiping = isPastThreshold || dismissState.dismissDirection == SwipeToDismissBoxValue.EndToStart

    LaunchedEffect(isPastThreshold) {
        if (isPastThreshold) {
            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
        }
    }

    val iconScale by animateFloatAsState(
        targetValue = if (isPastThreshold) 1.25f else if (isSwiping) 0.95f else 0.4f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessLow,
        ),
        label = "trash_scale",
    )
    val iconRotation by animateFloatAsState(
        targetValue = if (isPastThreshold) -12f else 0f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessMedium,
        ),
        label = "trash_rot",
    )
    val iconAlpha by animateFloatAsState(
        targetValue = if (isSwiping) 1f else 0f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioNoBouncy,
            stiffness = Spring.StiffnessMedium,
        ),
        label = "trash_alpha",
    )

    val cardScale by animateFloatAsState(
        targetValue = when {
            isDragging -> 1.02f
            isGroupDragged -> 0.95f
            isPastThreshold -> 0.90f
            isSwiping -> 0.96f
            else -> 1f
        },
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessMediumLow,
        ),
        label = "card_predictive_scale",
    )
    val cardAlpha by animateFloatAsState(
        targetValue = if (isGroupDragged) 0.35f else 1f,
        animationSpec = tween(durationMillis = 150),
        label = "card_drag_alpha",
    )
    val cardCornerRadius by animateDpAsState(
        targetValue = if (isSwiping) 20.dp else 12.dp,
        animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy),
        label = "card_corner",
    )

    val itemModifier = if (isDragging) {
        Modifier.zIndex(1f)
    } else {
        Modifier.animateItem(
            fadeInSpec = spring(stiffness = Spring.StiffnessMediumLow),
            fadeOutSpec = tween(220),
            placementSpec = spring(
                dampingRatio = Spring.DampingRatioLowBouncy,
                stiffness = Spring.StiffnessMediumLow,
            ),
        )
    }

    val dragHandleModifier = when {
        canDragToGroup -> {
            Modifier
                .onGloballyPositioned { coords -> handlePosInRoot = coords.positionInRoot() }
                .pointerInput(itemKey, canDragToGroup) {
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        down.consume()
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        currentOnGroupDragStart(handlePosInRoot + down.position)
                        val finishedNormally = drag(down.id) { change ->
                            change.consume()
                            currentOnGroupDragMove(handlePosInRoot + change.position)
                        }
                        if (finishedNormally) {
                            currentOnGroupDragEnd()
                        } else {
                            currentOnGroupDragCancel()
                        }
                    }
                }
        }
        canReorder -> {
            Modifier.pointerInput(itemKey, canReorder) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    down.consume()
                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                    currentOnFlatDragStart()

                    val dragEvent = awaitVerticalTouchSlopOrCancellation(down.id) { change, overSlop ->
                        change.consume()
                        currentOnFlatDragDelta(overSlop)
                    }
                    if (dragEvent != null) {
                        verticalDrag(dragEvent.id) { change ->
                            val dragAmount = change.positionChange().y
                            change.consume()
                            currentOnFlatDragDelta(dragAmount)
                        }
                    }
                    currentOnFlatDragEnd()
                }
            }
        }
        else -> Modifier
    }

    val longPressCardDragModifier = when {
        canDragToGroup -> {
            Modifier
                .onGloballyPositioned { coords -> cardPosInRoot = coords.positionInRoot() }
                .pointerInput(itemKey, canDragToGroup) {
                    detectDragGesturesAfterLongPress(
                        onDragStart = { localOffset ->
                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                            currentOnGroupDragStart(cardPosInRoot + localOffset)
                        },
                        onDragEnd = { currentOnGroupDragEnd() },
                        onDragCancel = { currentOnGroupDragCancel() },
                        onDrag = { change, _ ->
                            change.consume()
                            currentOnGroupDragMove(cardPosInRoot + change.position)
                        },
                    )
                }
        }
        canReorder -> {
            Modifier.pointerInput(itemKey, canReorder) {
                detectDragGesturesAfterLongPress(
                    onDragStart = {
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        currentOnFlatDragStart()
                    },
                    onDragEnd = { currentOnFlatDragEnd() },
                    onDragCancel = { currentOnFlatDragEnd() },
                    onDrag = { change, dragAmount ->
                        change.consume()
                        currentOnFlatDragDelta(dragAmount.y)
                    },
                )
            }
        }
        else -> Modifier
    }

    // Keep listState referenced cleanly for potential future auto-scroll hooks
    @Suppress("UNUSED_EXPRESSION")
    listState

    AnimatedVisibility(
        visible = !isDeleting,
        modifier = itemModifier,
        exit = shrinkVertically(
            animationSpec = spring(stiffness = Spring.StiffnessMediumLow)
        ) + fadeOut(animationSpec = tween(220)) + slideOutHorizontally(
            targetOffsetX = { -it / 2 },
            animationSpec = tween(220),
        ),
    ) {
        SwipeToDismissBox(
            state = dismissState,
            enableDismissFromStartToEnd = false,
            enableDismissFromEndToStart = !isAnyDragActive,
            backgroundContent = {
                val color = if (isPastThreshold) {
                    MaterialTheme.colorScheme.errorContainer
                } else if (isSwiping) {
                    MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.55f)
                } else {
                    Color.Transparent
                }
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .clip(RoundedCornerShape(12.dp))
                        .background(color)
                        .padding(horizontal = 20.dp),
                    contentAlignment = Alignment.CenterEnd,
                ) {
                    if (isSwiping) {
                        Icon(
                            imageVector = Icons.Default.Delete,
                            contentDescription = stringResource(R.string.delete_history_item),
                            tint = MaterialTheme.colorScheme.onErrorContainer.copy(alpha = iconAlpha),
                            modifier = Modifier.graphicsLayer {
                                scaleX = iconScale
                                scaleY = iconScale
                                rotationZ = iconRotation
                            },
                        )
                    }
                }
            },
        ) {
            Box(
                modifier = longPressCardDragModifier.graphicsLayer {
                    translationY = if (isDragging) draggingOffsetY else 0f
                    scaleX = cardScale
                    scaleY = cardScale
                    alpha = cardAlpha
                    clip = true
                    shape = RoundedCornerShape(cardCornerRadius)
                }
            ) {
                WatchQueueItemCard(
                    index = globalIndex,
                    totalCount = totalCount,
                    item = item,
                    showDragHandle = canReorder || canDragToGroup,
                    dragHandleModifier = dragHandleModifier,
                    onPlayItem = onPlayItem,
                    onRemoveItem = onRemoveButton,
                    onMoveUp = onMoveUp,
                    onMoveDown = onMoveDown,
                    onMoveToGroup = onMoveToGroup,
                    onDownloadItem = onDownloadItem,
                    onOpenSourcePage = onOpenSourcePage,
                    onCopyUrl = onCopyUrl,
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun WatchQueueItemCard(
    index: Int,
    totalCount: Int,
    item: SniffedMediaItem,
    showDragHandle: Boolean = false,
    dragHandleModifier: Modifier = Modifier,
    onPlayItem: () -> Unit,
    onRemoveItem: () -> Unit,
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit,
    onMoveToGroup: (() -> Unit)? = null,
    onDownloadItem: () -> Unit,
    onOpenSourcePage: () -> Unit,
    onCopyUrl: () -> Unit,
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant,
        ),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
        ) {
            // Baris Atas: Thumbnail + Metadata (Index, Format, Kualitas, Ukuran File, Reorder & Close)
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.Top,
            ) {
                // Visual Thumbnail Box
                Box(
                    modifier = Modifier
                        .size(width = 80.dp, height = 54.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(
                            if (item.isVideo) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
                            else MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.45f)
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = if (item.isVideo) Icons.Default.Videocam else Icons.Default.Audiotrack,
                        contentDescription = null,
                        tint = if (item.isVideo) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.secondary,
                        modifier = Modifier.size(24.dp),
                    )

                    if (!item.thumbnailUri.isNullOrBlank()) {
                        AsyncImage(
                            model = item.thumbnailUri,
                            contentDescription = null,
                            modifier = Modifier.fillMaxSize(),
                            contentScale = ContentScale.Crop,
                        )
                    }

                    if (!item.formattedDuration.isNullOrBlank()) {
                        Surface(
                            shape = RoundedCornerShape(4.dp),
                            color = Color.Black.copy(alpha = 0.75f),
                            modifier = Modifier
                                .align(Alignment.BottomEnd)
                                .padding(2.dp),
                        ) {
                            Text(
                                text = item.formattedDuration!!,
                                fontSize = 9.sp,
                                fontWeight = FontWeight.Bold,
                                color = Color.White,
                                modifier = Modifier.padding(horizontal = 3.dp, vertical = 1.dp),
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.width(10.dp))

                // Metadata Informasi & Aksi Urutan
                Column(modifier = Modifier.weight(1f)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.Top,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        // Badges: Index+Ext, Quality, File Size (FlowRow agar badge tidak terjepit vertikal)
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                            modifier = Modifier
                                .weight(1f)
                                .padding(end = 6.dp),
                        ) {
                            Surface(
                                shape = RoundedCornerShape(6.dp),
                                color = MaterialTheme.colorScheme.primaryContainer,
                            ) {
                                Text(
                                    text = "#${index + 1} ${item.displayExt}",
                                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                                    maxLines = 1,
                                    softWrap = false,
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                )
                            }

                            if (!item.quality.isNullOrBlank()) {
                                Surface(
                                    shape = RoundedCornerShape(6.dp),
                                    color = MaterialTheme.colorScheme.secondaryContainer,
                                ) {
                                    Text(
                                        text = item.quality,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                                        maxLines = 1,
                                        softWrap = false,
                                        modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp),
                                    )
                                }
                            }

                            if (!item.formattedSize.isNullOrBlank()) {
                                Surface(
                                    shape = RoundedCornerShape(6.dp),
                                    color = MaterialTheme.colorScheme.tertiaryContainer,
                                ) {
                                    Text(
                                        text = item.formattedSize!!,
                                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Medium),
                                        color = MaterialTheme.colorScheme.onTertiaryContainer,
                                        maxLines = 1,
                                        softWrap = false,
                                        modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp),
                                    )
                                }
                            }
                        }

                        // Tombol Reorder Urutan (Drag Handle, Atas / Bawah) & Hapus
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            if (showDragHandle) {
                                Box(
                                    modifier = dragHandleModifier
                                        .size(width = 34.dp, height = 26.dp)
                                        .clip(RoundedCornerShape(6.dp))
                                        .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.6f)),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.DragHandle,
                                        contentDescription = stringResource(R.string.sniffer_drag_reorder),
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.85f),
                                        modifier = Modifier.size(16.dp),
                                    )
                                }
                                Spacer(modifier = Modifier.width(2.dp))
                            }

                            if (onMoveToGroup != null) {
                                IconButton(
                                    onClick = onMoveToGroup,
                                    modifier = Modifier.size(24.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Folder,
                                        contentDescription = stringResource(R.string.sniffer_move_to_group),
                                        tint = MaterialTheme.colorScheme.secondary,
                                        modifier = Modifier.size(16.dp),
                                    )
                                }
                            }

                            IconButton(
                                onClick = onMoveUp,
                                enabled = index > 0,
                                modifier = Modifier.size(24.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Default.KeyboardArrowUp,
                                    contentDescription = stringResource(R.string.watch_queue_move_up),
                                    tint = if (index > 0) MaterialTheme.colorScheme.primary
                                    else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.25f),
                                    modifier = Modifier.size(18.dp),
                                )
                            }

                            IconButton(
                                onClick = onMoveDown,
                                enabled = index < totalCount - 1,
                                modifier = Modifier.size(24.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Default.KeyboardArrowDown,
                                    contentDescription = stringResource(R.string.watch_queue_move_down),
                                    tint = if (index < totalCount - 1) MaterialTheme.colorScheme.primary
                                    else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.25f),
                                    modifier = Modifier.size(18.dp),
                                )
                            }

                            Spacer(modifier = Modifier.width(4.dp))

                            IconButton(
                                onClick = onRemoveItem,
                                modifier = Modifier.size(24.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Close,
                                    contentDescription = stringResource(R.string.delete_history_item),
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
                                    modifier = Modifier.size(16.dp),
                                )
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(4.dp))

                    Text(
                        text = item.title,
                        style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            Spacer(modifier = Modifier.height(6.dp))

            Text(
                text = item.url,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )

            // Tombol Buka Halaman Asal jika pageUrl tersedia
            if (item.pageUrl.isNotBlank() && item.pageUrl != item.url) {
                Spacer(modifier = Modifier.height(2.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .clickable { onOpenSourcePage() }
                        .padding(vertical = 2.dp, horizontal = 2.dp),
                ) {
                    Icon(
                        imageVector = Icons.Default.Language,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(13.dp),
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        text = stringResource(R.string.sniffer_open_source_page),
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            // Action Buttons: Putar Episode Ini, Unduh, & Salin URL
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                FilledTonalButton(
                    onClick = onPlayItem,
                    modifier = Modifier.weight(1.2f),
                    shape = RoundedCornerShape(10.dp),
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
                ) {
                    Icon(
                        imageVector = Icons.Default.PlayArrow,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        text = stringResource(R.string.action_play),
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                        maxLines = 1,
                    )
                }

                OutlinedButton(
                    onClick = onDownloadItem,
                    modifier = Modifier.weight(1.1f),
                    shape = RoundedCornerShape(10.dp),
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
                ) {
                    Icon(
                        imageVector = Icons.Default.Download,
                        contentDescription = null,
                        modifier = Modifier.size(15.dp),
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        text = stringResource(R.string.watch_queue_download),
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                        maxLines = 1,
                    )
                }

                OutlinedButton(
                    onClick = onCopyUrl,
                    modifier = Modifier.weight(0.9f),
                    shape = RoundedCornerShape(10.dp),
                    contentPadding = PaddingValues(horizontal = 6.dp, vertical = 6.dp),
                ) {
                    Icon(
                        imageVector = Icons.Default.ContentCopy,
                        contentDescription = null,
                        modifier = Modifier.size(14.dp),
                    )
                    Spacer(modifier = Modifier.width(3.dp))
                    Text(
                        text = stringResource(R.string.sniffer_copy_url),
                        style = MaterialTheme.typography.labelSmall,
                        maxLines = 1,
                    )
                }
            }
        }
    }
}
