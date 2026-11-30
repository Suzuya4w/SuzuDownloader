package com.suzu.downloader.ui.browser

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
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
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitVerticalTouchSlopOrCancellation
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.verticalDrag
import androidx.compose.foundation.rememberScrollState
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.PlaylistAdd
import androidx.compose.material.icons.automirrored.filled.PlaylistAddCheck
import androidx.compose.material.icons.filled.Audiotrack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.DragHandle
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.PlayCircleOutline
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SheetState
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import coil.compose.AsyncImage
import com.suzu.downloader.R
import com.suzu.downloader.data.repository.StreamPlaylistRepository
import com.suzu.downloader.sniffer.SniffedMediaItem
import com.suzu.downloader.ui.viewer.MediaViewerActivity
import kotlinx.coroutines.launch

private enum class SnifferFilter {
    ALL,
    CURRENT,
    SAVED,
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SnifferBottomSheet(
    items: List<SniffedMediaItem>,
    savedItems: List<SniffedMediaItem> = emptyList(),
    onDismiss: () -> Unit,
    onDownload: (item: SniffedMediaItem, saveToVault: Boolean) -> Unit,
    onClearAll: () -> Unit,
    onClearSaved: () -> Unit = {},
    onDeleteItem: (item: SniffedMediaItem) -> Unit = {},
    onDeleteSavedItem: (item: SniffedMediaItem) -> Unit = {},
    onRestoreItem: ((index: Int, item: SniffedMediaItem) -> Unit)? = null,
    onRestoreSavedItem: ((item: SniffedMediaItem) -> Unit)? = null,
    onMoveItem: ((fromIndex: Int, toIndex: Int) -> Unit)? = null,
    sheetState: SheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
) {
    val context = LocalContext.current
    val queuedItems by StreamPlaylistRepository.playlist.collectAsState()
    var showClearConfirmDialog by remember { mutableStateOf(false) }
    var selectedFilter by remember { mutableStateOf(SnifferFilter.ALL) }
    val snackbarHostState = remember { SnackbarHostState() }
    val coroutineScope = rememberCoroutineScope()
    val haptic = LocalHapticFeedback.current
    var undoJob by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }
    var deletingIds by remember { mutableStateOf(setOf<String>()) }
    val totalCount = items.size + savedItems.size

    LaunchedEffect(savedItems.isEmpty(), items.isEmpty()) {
        if (savedItems.isEmpty() && selectedFilter == SnifferFilter.SAVED) {
            selectedFilter = SnifferFilter.ALL
        } else if (items.isEmpty() && selectedFilter == SnifferFilter.CURRENT) {
            selectedFilter = SnifferFilter.ALL
        }
    }

    fun performDeleteItem(
        index: Int,
        item: SniffedMediaItem,
        isFromSaved: Boolean,
        withExitAnim: Boolean = false,
    ) {
        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
        val deleteAction = {
            if (isFromSaved) onDeleteSavedItem(item) else onDeleteItem(item)
        }
        if (withExitAnim) {
            if (item.id in deletingIds) return
            deletingIds = deletingIds + item.id
            coroutineScope.launch {
                kotlinx.coroutines.delay(220L)
                deleteAction()
                deletingIds = deletingIds - item.id
            }
        } else {
            deleteAction()
        }
        val canUndo = if (isFromSaved) onRestoreSavedItem != null else onRestoreItem != null
        if (canUndo) {
            undoJob?.cancel()
            undoJob = coroutineScope.launch {
                snackbarHostState.currentSnackbarData?.dismiss()
                val snackbarTask = launch {
                    val result = snackbarHostState.showSnackbar(
                        message = context.getString(R.string.sniffer_item_deleted),
                        actionLabel = context.getString(R.string.undo),
                        duration = SnackbarDuration.Short,
                    )
                    if (result == SnackbarResult.ActionPerformed) {
                        if (isFromSaved) {
                            onRestoreSavedItem?.invoke(item)
                        } else {
                            onRestoreItem?.invoke(index, item)
                        }
                    }
                }
                // Otomatis hilang cepat dalam 3 detik agar tidak mengganggu tampilan
                kotlinx.coroutines.delay(3000L)
                snackbarHostState.currentSnackbarData?.dismiss()
                snackbarTask.cancel()
            }
        }
    }

    // Dialog Konfirmasi Bersihkan Semua Media (Double Confirm)
    if (showClearConfirmDialog) {
        AlertDialog(
            onDismissRequest = { showClearConfirmDialog = false },
            title = {
                Text(
                    text = stringResource(R.string.sniffer_confirm_clear_title),
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                )
            },
            text = {
                Text(
                    text = stringResource(R.string.sniffer_confirm_clear_message, totalCount),
                    style = MaterialTheme.typography.bodyMedium,
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        onClearAll()
                        showClearConfirmDialog = false
                        Toast.makeText(context, context.getString(R.string.sniffer_clear), Toast.LENGTH_SHORT).show()
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError,
                    ),
                    shape = RoundedCornerShape(10.dp),
                ) {
                    Text(stringResource(R.string.sniffer_confirm_clear_btn))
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

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface,
    ) {
        Box(modifier = Modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 32.dp),
            ) {
                // Header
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
                                .size(36.dp)
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.primaryContainer),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = Icons.Default.Download,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.size(20.dp),
                            )
                        }
                        Spacer(modifier = Modifier.width(12.dp))
                        Column {
                            Text(
                                text = stringResource(R.string.sniffer_title),
                                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            Text(
                                text = stringResource(R.string.sniffer_detected_count, totalCount),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }

                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (queuedItems.isNotEmpty()) {
                            Button(
                                onClick = {
                                    MediaViewerActivity.startPlaylist(context)
                                },
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = MaterialTheme.colorScheme.primary,
                                ),
                                shape = RoundedCornerShape(12.dp),
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                                modifier = Modifier.height(34.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Default.PlayArrow,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp),
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                                Text(
                                    text = stringResource(R.string.sniffer_play_queue, queuedItems.size),
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold,
                                )
                            }
                            Spacer(modifier = Modifier.width(4.dp))
                        }

                        if (totalCount > 0) {
                            IconButton(onClick = { showClearConfirmDialog = true }) {
                                Icon(
                                    imageVector = Icons.Default.DeleteSweep,
                                    contentDescription = stringResource(R.string.sniffer_clear),
                                    tint = MaterialTheme.colorScheme.error,
                                )
                            }
                        }
                    }
                }

                if (savedItems.isNotEmpty() && totalCount > 0) {
                    Spacer(modifier = Modifier.height(10.dp))
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        FilterChip(
                            selected = selectedFilter == SnifferFilter.ALL,
                            onClick = { selectedFilter = SnifferFilter.ALL },
                            label = {
                                Text(
                                    text = stringResource(R.string.sniffer_filter_all, totalCount),
                                    style = MaterialTheme.typography.labelMedium,
                                )
                            },
                        )
                        if (items.isNotEmpty()) {
                            FilterChip(
                                selected = selectedFilter == SnifferFilter.CURRENT,
                                onClick = { selectedFilter = SnifferFilter.CURRENT },
                                label = {
                                    Text(
                                        text = stringResource(R.string.sniffer_filter_current, items.size),
                                        style = MaterialTheme.typography.labelMedium,
                                    )
                                },
                            )
                        }
                        FilterChip(
                            selected = selectedFilter == SnifferFilter.SAVED,
                            onClick = { selectedFilter = SnifferFilter.SAVED },
                            label = {
                                Text(
                                    text = stringResource(R.string.sniffer_filter_saved, savedItems.size),
                                    style = MaterialTheme.typography.labelMedium,
                                )
                            },
                        )
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))

                if (totalCount == 0) {
                    // Empty state
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 36.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Icon(
                            imageVector = Icons.Default.PlayCircleOutline,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f),
                            modifier = Modifier.size(56.dp),
                        )
                        Spacer(modifier = Modifier.height(12.dp))
                        Text(
                            text = stringResource(R.string.sniffer_empty_title),
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = stringResource(R.string.sniffer_empty_desc),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 24.dp),
                        )
                    }
                } else {
                    val listState = rememberLazyListState()
                    var draggedItemKey by remember { mutableStateOf<String?>(null) }
                    var draggingOffsetY by remember { mutableFloatStateOf(0f) }
                    val currentOnMoveItem by rememberUpdatedState(onMoveItem)
                    val canReorderCurrent = onMoveItem != null && items.size > 1
                    val showSectionHeaders = savedItems.isNotEmpty()
                    val showCurrentSection = (selectedFilter == SnifferFilter.ALL || selectedFilter == SnifferFilter.CURRENT) && items.isNotEmpty()
                    val showSavedSection = (selectedFilter == SnifferFilter.ALL || selectedFilter == SnifferFilter.SAVED) && savedItems.isNotEmpty()

                    LazyColumn(
                        state = listState,
                        userScrollEnabled = draggedItemKey == null,
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        if (showCurrentSection) {
                            if (showSectionHeaders) {
                                item(key = "header_current_session") {
                                    Text(
                                        text = stringResource(R.string.sniffer_section_current),
                                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                                        color = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.padding(top = 2.dp),
                                    )
                                }
                            }
                            itemsIndexed(items, key = { _, item -> "cur_${item.id}" }) { index, item ->
                                val itemKey = "cur_${item.id}"
                                val isQueued = queuedItems.any { it.url == item.url }
                                SnifferDismissibleItemRow(
                                    item = item,
                                    itemKey = itemKey,
                                    listState = listState,
                                    isQueued = isQueued,
                                    canReorder = canReorderCurrent,
                                    showSessionTag = showSectionHeaders,
                                    isFromSavedSession = false,
                                    draggedItemKey = draggedItemKey,
                                    draggingOffsetY = draggingOffsetY,
                                    isDeleting = item.id in deletingIds,
                                    onDragStart = { key ->
                                        draggedItemKey = key
                                        draggingOffsetY = 0f
                                    },
                                    onDragDelta = { deltaY -> draggingOffsetY += deltaY },
                                    onDragOffsetAdjust = { adj -> draggingOffsetY -= adj },
                                    onDragEnd = {
                                        draggedItemKey = null
                                        draggingOffsetY = 0f
                                    },
                                    onMoveByKeys = { fromKey, toKey ->
                                        val fromIdx = items.indexOfFirst { "cur_${it.id}" == fromKey }
                                        val toIdx = items.indexOfFirst { "cur_${it.id}" == toKey }
                                        if (fromIdx >= 0 && toIdx >= 0 && fromIdx != toIdx) {
                                            currentOnMoveItem?.invoke(fromIdx, toIdx)
                                            true
                                        } else {
                                            false
                                        }
                                    },
                                    onDeleteSwipe = {
                                        performDeleteItem(index, item, isFromSaved = false, withExitAnim = false)
                                    },
                                    onDeleteButton = {
                                        performDeleteItem(index, item, isFromSaved = false, withExitAnim = true)
                                    },
                                    onDownload = { saveToVault -> onDownload(item, saveToVault) },
                                    onCopyUrl = {
                                        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                        clipboard.setPrimaryClip(ClipData.newPlainText("Media URL", item.url))
                                        Toast.makeText(context, context.getString(R.string.sniffer_url_copied), Toast.LENGTH_SHORT).show()
                                    },
                                )
                            }
                        }

                        if (showSavedSection) {
                            item(key = "header_saved_session") {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(top = if (showCurrentSection) 6.dp else 2.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                ) {
                                    Text(
                                        text = stringResource(R.string.sniffer_section_saved),
                                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                    TextButton(
                                        onClick = onClearSaved,
                                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                                        modifier = Modifier.height(28.dp),
                                    ) {
                                        Text(
                                            text = stringResource(R.string.sniffer_clear_saved),
                                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                            color = MaterialTheme.colorScheme.error,
                                        )
                                    }
                                }
                            }
                            itemsIndexed(savedItems, key = { _, item -> "sav_${item.id}" }) { index, item ->
                                val itemKey = "sav_${item.id}"
                                val isQueued = queuedItems.any { it.url == item.url }
                                SnifferDismissibleItemRow(
                                    item = item,
                                    itemKey = itemKey,
                                    listState = listState,
                                    isQueued = isQueued,
                                    canReorder = false,
                                    showSessionTag = true,
                                    isFromSavedSession = true,
                                    draggedItemKey = draggedItemKey,
                                    draggingOffsetY = draggingOffsetY,
                                    isDeleting = item.id in deletingIds,
                                    onDragStart = {},
                                    onDragDelta = {},
                                    onDragOffsetAdjust = {},
                                    onDragEnd = {},
                                    onMoveByKeys = { _, _ -> false },
                                    onDeleteSwipe = {
                                        performDeleteItem(index, item, isFromSaved = true, withExitAnim = false)
                                    },
                                    onDeleteButton = {
                                        performDeleteItem(index, item, isFromSaved = true, withExitAnim = true)
                                    },
                                    onDownload = { saveToVault -> onDownload(item, saveToVault) },
                                    onCopyUrl = {
                                        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                        clipboard.setPrimaryClip(ClipData.newPlainText("Media URL", item.url))
                                        Toast.makeText(context, context.getString(R.string.sniffer_url_copied), Toast.LENGTH_SHORT).show()
                                    },
                                )
                            }
                        }
                    }
                }
            }

            // Snackbar Host ditempatkan mengambang di bawah bottom sheet (dapat di-swipe untuk langsung dibuang)
            SnackbarHost(
                hostState = snackbarHostState,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 12.dp, start = 16.dp, end = 16.dp),
                snackbar = { data ->
                    @Suppress("DEPRECATION")
                    SwipeToDismissBox(
                        state = rememberSwipeToDismissBoxState(
                            confirmValueChange = { value ->
                                if (value != SwipeToDismissBoxValue.Settled) {
                                    data.dismiss()
                                    true
                                } else false
                            }
                        ),
                        backgroundContent = {},
                    ) {
                        Snackbar(
                            snackbarData = data,
                            shape = RoundedCornerShape(12.dp),
                        )
                    }
                },
            )
        }
    }
}

@Composable
private fun androidx.compose.foundation.lazy.LazyItemScope.SnifferDismissibleItemRow(
    item: SniffedMediaItem,
    itemKey: String,
    listState: androidx.compose.foundation.lazy.LazyListState,
    isQueued: Boolean,
    canReorder: Boolean,
    showSessionTag: Boolean,
    isFromSavedSession: Boolean,
    draggedItemKey: String?,
    draggingOffsetY: Float,
    isDeleting: Boolean,
    onDragStart: (String) -> Unit,
    onDragDelta: (Float) -> Unit,
    onDragOffsetAdjust: (Float) -> Unit,
    onDragEnd: () -> Unit,
    onMoveByKeys: (fromKey: String, toKey: String) -> Boolean,
    onDeleteSwipe: () -> Unit,
    onDeleteButton: () -> Unit,
    onDownload: (saveToVault: Boolean) -> Unit,
    onCopyUrl: () -> Unit,
) {
    val haptic = LocalHapticFeedback.current
    val isDragging = draggedItemKey == itemKey
    val currentDraggingOffsetY by rememberUpdatedState(draggingOffsetY)

    fun handleVerticalDragStep(dragAmount: Float) {
        onDragDelta(dragAmount)
        val totalOffsetY = currentDraggingOffsetY + dragAmount
        val visibleItems = listState.layoutInfo.visibleItemsInfo
        val currentInfo = visibleItems.firstOrNull { it.key == itemKey } ?: return
        val currentIdx = currentInfo.index
        val draggedCenterY = currentInfo.offset + totalOffsetY + currentInfo.size / 2f

        val targetInfo = if (totalOffsetY > 0f) {
            visibleItems.firstOrNull { info ->
                info.index == currentIdx + 1 &&
                    draggedCenterY > info.offset + info.size / 2f
            }
        } else if (totalOffsetY < 0f) {
            visibleItems.firstOrNull { info ->
                info.index == currentIdx - 1 &&
                    draggedCenterY < info.offset + info.size / 2f
            }
        } else null

        if (targetInfo != null) {
            val targetKey = targetInfo.key as? String ?: return
            if (onMoveByKeys(itemKey, targetKey)) {
                val targetIdx = targetInfo.index
                val stepDelta = if (targetIdx > currentIdx) {
                    (targetInfo.offset + targetInfo.size) - (currentInfo.offset + currentInfo.size)
                } else {
                    targetInfo.offset - currentInfo.offset
                }
                onDragOffsetAdjust(stepDelta.toFloat())
                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            }
        }
    }

    @Suppress("DEPRECATION")
    val dismissState = rememberSwipeToDismissBoxState(
        confirmValueChange = { value ->
            if (value == SwipeToDismissBoxValue.EndToStart) {
                onDeleteSwipe()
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
        label = "sniffer_trash_scale",
    )
    val iconRotation by animateFloatAsState(
        targetValue = if (isPastThreshold) -12f else 0f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessMedium,
        ),
        label = "sniffer_trash_rot",
    )
    val iconAlpha by animateFloatAsState(
        targetValue = if (isSwiping) 1f else 0f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioNoBouncy,
            stiffness = Spring.StiffnessMedium,
        ),
        label = "sniffer_trash_alpha",
    )

    val cardScale by animateFloatAsState(
        targetValue = when {
            isDragging -> 1.02f
            isPastThreshold -> 0.90f
            isSwiping -> 0.96f
            else -> 1f
        },
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessMediumLow,
        ),
        label = "sniffer_card_scale",
    )
    val cardCornerRadius by animateDpAsState(
        targetValue = if (isSwiping) 20.dp else 16.dp,
        animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy),
        label = "sniffer_card_corner",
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

    val dragHandleModifier = if (canReorder) {
        Modifier.pointerInput(itemKey) {
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false)
                down.consume()
                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                onDragStart(itemKey)

                val drag = awaitVerticalTouchSlopOrCancellation(down.id) { change, overSlop ->
                    change.consume()
                    handleVerticalDragStep(overSlop)
                }
                if (drag != null) {
                    verticalDrag(drag.id) { change ->
                        val dragAmount = change.positionChange().y
                        change.consume()
                        handleVerticalDragStep(dragAmount)
                    }
                }
                onDragEnd()
            }
        }
    } else {
        Modifier
    }

    val longPressCardDragModifier = if (canReorder) {
        Modifier.pointerInput(itemKey) {
            detectDragGesturesAfterLongPress(
                onDragStart = {
                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                    onDragStart(itemKey)
                },
                onDragEnd = onDragEnd,
                onDragCancel = onDragEnd,
                onDrag = { change, dragAmount ->
                    change.consume()
                    handleVerticalDragStep(dragAmount.y)
                },
            )
        }
    } else {
        Modifier
    }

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
            enableDismissFromEndToStart = draggedItemKey == null,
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
                        .clip(RoundedCornerShape(16.dp))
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
                    clip = true
                    shape = RoundedCornerShape(cardCornerRadius)
                }
            ) {
                SniffedItemCard(
                    item = item,
                    isQueued = isQueued,
                    showDragHandle = canReorder,
                    dragHandleModifier = dragHandleModifier,
                    showSessionTag = showSessionTag,
                    isFromSavedSession = isFromSavedSession,
                    onDownload = onDownload,
                    onCopyUrl = onCopyUrl,
                    onDelete = onDeleteButton,
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SniffedItemCard(
    item: SniffedMediaItem,
    isQueued: Boolean = false,
    showDragHandle: Boolean = false,
    dragHandleModifier: Modifier = Modifier,
    showSessionTag: Boolean = false,
    isFromSavedSession: Boolean = false,
    onDownload: (saveToVault: Boolean) -> Unit,
    onCopyUrl: () -> Unit,
    onDelete: () -> Unit = {},
) {
    val context = LocalContext.current
    var saveToVault by remember { mutableStateOf(false) }
    var isSubmitting by remember { mutableStateOf(false) }

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
        ),
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                // Visual Preview: Box thumbnail dengan fallback icon dan duration badge
                val previewWidth = if (item.isVideo) 68.dp else 48.dp
                Box(
                    modifier = Modifier
                        .size(width = previewWidth, height = 48.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(
                            if (item.isVideo) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.4f)
                            else MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.4f)
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = if (item.isVideo) Icons.Default.Videocam else Icons.Default.Audiotrack,
                        contentDescription = null,
                        tint = if (item.isVideo) MaterialTheme.colorScheme.primary.copy(alpha = 0.7f)
                               else MaterialTheme.colorScheme.secondary.copy(alpha = 0.7f),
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

                    if (item.isResolvingMetadata) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(Color.Black.copy(alpha = 0.35f)),
                            contentAlignment = Alignment.Center,
                        ) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                strokeWidth = 2.dp,
                                color = Color.White,
                            )
                        }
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

                Spacer(modifier = Modifier.width(12.dp))

                Column(modifier = Modifier.weight(1f)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.Top,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                            modifier = Modifier
                                .weight(1f)
                                .padding(end = 6.dp),
                        ) {
                            // Badge 1: Tipe Format
                            Surface(
                                shape = RoundedCornerShape(6.dp),
                                color = MaterialTheme.colorScheme.primary.copy(alpha = 0.12f),
                            ) {
                                Text(
                                    text = item.displayExt,
                                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                    color = MaterialTheme.colorScheme.primary,
                                    maxLines = 1,
                                    softWrap = false,
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                )
                            }

                            // Badge 2: Kualitas / Resolusi (1080p FHD, 720p HD, dll)
                            if (!item.quality.isNullOrBlank()) {
                                Surface(
                                    shape = RoundedCornerShape(6.dp),
                                    color = MaterialTheme.colorScheme.tertiary.copy(alpha = 0.15f),
                                ) {
                                    Text(
                                        text = item.quality!!,
                                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                        color = MaterialTheme.colorScheme.tertiary,
                                        maxLines = 1,
                                        softWrap = false,
                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                    )
                                }
                            }

                            // Badge 3: Ukuran Berkas (Content-Length)
                            if (!item.formattedSize.isNullOrBlank()) {
                                Surface(
                                    shape = RoundedCornerShape(6.dp),
                                    color = MaterialTheme.colorScheme.secondary.copy(alpha = 0.15f),
                                ) {
                                    Text(
                                        text = item.formattedSize!!,
                                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                        color = MaterialTheme.colorScheme.secondary,
                                        maxLines = 1,
                                        softWrap = false,
                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                    )
                                }
                            }

                            // Badge 4: Penanda Sesi (Baru vs Tersimpan + umur)
                            if (isFromSavedSession) {
                                val ageMinutes = ((System.currentTimeMillis() - item.timestamp).coerceAtLeast(0L) / 60_000L).toInt()
                                val ageLabel = when {
                                    ageMinutes < 1 -> stringResource(R.string.sniffer_badge_saved_just_now)
                                    ageMinutes < 60 -> stringResource(R.string.sniffer_badge_saved_minutes, ageMinutes)
                                    else -> stringResource(R.string.sniffer_badge_saved_hours, (ageMinutes / 60).coerceAtLeast(1))
                                }
                                Surface(
                                    shape = RoundedCornerShape(6.dp),
                                    color = MaterialTheme.colorScheme.surfaceVariant,
                                ) {
                                    Text(
                                        text = ageLabel,
                                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Medium),
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        softWrap = false,
                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                    )
                                }
                            } else if (showSessionTag) {
                                Surface(
                                    shape = RoundedCornerShape(6.dp),
                                    color = MaterialTheme.colorScheme.primaryContainer,
                                ) {
                                    Text(
                                        text = stringResource(R.string.sniffer_badge_new),
                                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                                        maxLines = 1,
                                        softWrap = false,
                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                    )
                                }
                            }

                            // Badge 5: Status Memindai Metadata
                            if (item.isResolvingMetadata) {
                                Surface(
                                    shape = RoundedCornerShape(6.dp),
                                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f),
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                    ) {
                                        CircularProgressIndicator(
                                            modifier = Modifier.size(10.dp),
                                            strokeWidth = 1.5.dp,
                                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                                        )
                                        Spacer(modifier = Modifier.width(4.dp))
                                        Text(
                                            text = stringResource(R.string.sniffer_scanning),
                                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Medium),
                                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                                            maxLines = 1,
                                            softWrap = false,
                                        )
                                    }
                                }
                            }
                        }

                        Row(verticalAlignment = Alignment.CenterVertically) {
                            if (showDragHandle) {
                                Box(
                                    modifier = dragHandleModifier
                                        .size(width = 38.dp, height = 30.dp)
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f)),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.DragHandle,
                                        contentDescription = stringResource(R.string.sniffer_drag_reorder),
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.85f),
                                        modifier = Modifier.size(18.dp),
                                    )
                                }
                                Spacer(modifier = Modifier.width(4.dp))
                            }

                            IconButton(
                                onClick = onDelete,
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
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = item.title,
                        style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = item.url,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (item.pageUrl.isNotBlank()) {
                        Spacer(modifier = Modifier.height(2.dp))
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .clickable {
                                    val intent = BrowserActivity.createIntent(context, item.pageUrl).apply {
                                        addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
                                    }
                                    context.startActivity(intent)
                                }
                                .padding(vertical = 2.dp, horizontal = 4.dp),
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
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            // Switch Simpan ke Brankas
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.7f))
                    .padding(horizontal = 12.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Default.Lock,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                        tint = if (saveToVault) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = stringResource(R.string.sniffer_save_to_vault),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }
                Switch(
                    checked = saveToVault,
                    onCheckedChange = { saveToVault = it },
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = MaterialTheme.colorScheme.primary,
                        checkedTrackColor = MaterialTheme.colorScheme.primaryContainer,
                    ),
                    modifier = Modifier.size(width = 44.dp, height = 24.dp),
                )
            }

            Spacer(modifier = Modifier.height(10.dp))

            // Streaming / Watch Playlist Actions (sembunyikan untuk berkas arsip/dokumen non-media)
            val isArchiveItem = com.suzu.downloader.scraper.FileHosterResolver.isArchiveNameOrUrl(item.title) ||
                com.suzu.downloader.scraper.FileHosterResolver.isArchiveNameOrUrl(item.url) ||
                item.displayExt in setOf("RAR", "ZIP", "7Z", "File")
            if (!isArchiveItem) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                Button(
                    onClick = {
                        MediaViewerActivity.startOnlineStream(context, item)
                    },
                    modifier = Modifier.weight(1.1f),
                    shape = RoundedCornerShape(10.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.secondary,
                    ),
                ) {
                    Icon(
                        imageVector = Icons.Default.PlayArrow,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = stringResource(R.string.sniffer_stream_now),
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                        maxLines = 1,
                    )
                }

                val isQueueLocked = item.isResolvingMetadata && !isQueued
                OutlinedButton(
                    onClick = {
                        if (isQueued) {
                            StreamPlaylistRepository.removeItem(item.id)
                            Toast.makeText(context, context.getString(R.string.sniffer_queue_removed), Toast.LENGTH_SHORT).show()
                        } else {
                            StreamPlaylistRepository.addItem(item)
                            Toast.makeText(context, context.getString(R.string.sniffer_queue_added), Toast.LENGTH_SHORT).show()
                        }
                    },
                    enabled = !isQueueLocked,
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(10.dp),
                ) {
                    if (isQueueLocked) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(14.dp),
                            strokeWidth = 2.dp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = stringResource(R.string.sniffer_scanning_btn),
                            style = MaterialTheme.typography.labelMedium,
                            maxLines = 1,
                        )
                    } else {
                        Icon(
                            imageVector = if (isQueued) Icons.AutoMirrored.Filled.PlaylistAddCheck else Icons.AutoMirrored.Filled.PlaylistAdd,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                            tint = if (isQueued) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = stringResource(if (isQueued) R.string.sniffer_in_queue else R.string.sniffer_add_to_queue),
                            style = MaterialTheme.typography.labelMedium,
                            maxLines = 1,
                        )
                    }
                }
                }
                Spacer(modifier = Modifier.height(8.dp))
            }

            // Download & Copy URL Actions
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedButton(
                    onClick = onCopyUrl,
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(10.dp),
                ) {
                    Icon(
                        imageVector = Icons.Default.ContentCopy,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = stringResource(R.string.sniffer_copy_url),
                        style = MaterialTheme.typography.labelMedium,
                    )
                }

                Button(
                    onClick = {
                        if (!isSubmitting) {
                            isSubmitting = true
                            onDownload(saveToVault)
                        }
                    },
                    enabled = !isSubmitting,
                    modifier = Modifier.weight(1.1f),
                    shape = RoundedCornerShape(10.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.primary,
                    ),
                ) {
                    Icon(
                        imageVector = Icons.Default.Download,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = stringResource(R.string.sniffer_download_now),
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                    )
                }
            }
        }
    }
}
