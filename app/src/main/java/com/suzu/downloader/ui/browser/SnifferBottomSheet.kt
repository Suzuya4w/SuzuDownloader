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
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitVerticalTouchSlopOrCancellation
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.drag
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
import androidx.compose.material.icons.automirrored.filled.PlaylistPlay
import androidx.compose.material.icons.automirrored.filled.Sort
import androidx.compose.material.icons.filled.Audiotrack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Checklist
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Computer
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.DragHandle
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.PlayCircleOutline
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Subtitles
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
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
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import coil.compose.AsyncImage
import com.suzu.downloader.R
import com.suzu.downloader.data.preferences.UserPreferencesRepository
import com.suzu.downloader.data.repository.StreamPlaylistRepository
import com.suzu.downloader.scraper.FileHosterResolver
import com.suzu.downloader.sniffer.SniffedMediaItem
import com.suzu.downloader.sniffer.SniffedSubtitleHelper
import com.suzu.downloader.sniffer.SnifferGroupMode
import com.suzu.downloader.sniffer.SnifferMediaGroup
import com.suzu.downloader.sniffer.SnifferMediaGrouper
import com.suzu.downloader.sniffer.StreamUrlResolver
import com.suzu.downloader.ui.components.ScheduleDownloadDialog
import com.suzu.downloader.ui.components.preventSheetBounceOnScroll
import com.suzu.downloader.ui.viewer.MediaViewerActivity
import kotlinx.coroutines.launch

private enum class SnifferFilter {
    ALL,
    CURRENT,
    SAVED,
}

internal enum class SnifferMediaTypeFilter {
    ALL,
    VIDEO,
    AUDIO,
    STREAM,
    SUBTITLE,
    ARCHIVE,
}

internal enum class SnifferSortOrder {
    DEFAULT,
    NEWEST,
    LARGEST,
    DURATION,
    NAME,
}

internal fun isSniffedArchive(item: SniffedMediaItem): Boolean {
    if (item.isSubtitle) return false
    return FileHosterResolver.isArchiveNameOrUrl(item.title) ||
        FileHosterResolver.isArchiveNameOrUrl(item.url) ||
        item.displayExt in setOf("RAR", "ZIP", "7Z", "File")
}

private val STREAMABLE_ARCHIVE_REGEX = Regex("(?i)\\.(zip|rar)(\\?.*|#.*)?$")

internal fun isStreamableSniffedArchive(item: SniffedMediaItem): Boolean {
    if (item.isSubtitle) return false
    if (item.displayExt in setOf("ZIP", "RAR")) return true
    val cleanTitle = item.title.trim()
    val cleanUrl = item.url.trim()
    return STREAMABLE_ARCHIVE_REGEX.containsMatchIn(cleanTitle) ||
        STREAMABLE_ARCHIVE_REGEX.containsMatchIn(cleanUrl)
}

internal fun matchesSnifferTypeFilter(
    item: SniffedMediaItem,
    typeFilter: SnifferMediaTypeFilter,
): Boolean {
    return when (typeFilter) {
        SnifferMediaTypeFilter.ALL -> true
        SnifferMediaTypeFilter.SUBTITLE -> item.isSubtitle
        SnifferMediaTypeFilter.ARCHIVE -> isSniffedArchive(item)
        SnifferMediaTypeFilter.STREAM -> !item.isSubtitle && (item.isHls || item.isDash)
        SnifferMediaTypeFilter.AUDIO -> !item.isVideo && !item.isSubtitle && !isSniffedArchive(item)
        SnifferMediaTypeFilter.VIDEO -> item.isVideo && !item.isSubtitle && !isSniffedArchive(item)
    }
}

internal fun filterAndSortSnifferItems(
    source: List<SniffedMediaItem>,
    query: String,
    typeFilter: SnifferMediaTypeFilter,
    sortOrder: SnifferSortOrder,
): List<SniffedMediaItem> {
    val cleanQuery = query.trim()
    val filtered = source.filter { item ->
        val matchesType = matchesSnifferTypeFilter(item, typeFilter)
        val matchesQuery = cleanQuery.isBlank() ||
            item.title.contains(cleanQuery, ignoreCase = true) ||
            item.url.contains(cleanQuery, ignoreCase = true) ||
            (item.effectiveQuality?.contains(cleanQuery, ignoreCase = true) == true)
        matchesType && matchesQuery
    }
    return when (sortOrder) {
        SnifferSortOrder.DEFAULT -> filtered
        SnifferSortOrder.NEWEST -> filtered.sortedByDescending { it.timestamp }
        SnifferSortOrder.LARGEST -> filtered.sortedByDescending { it.sizeBytes ?: -1L }
        SnifferSortOrder.DURATION -> filtered.sortedByDescending { it.durationMs ?: -1L }
        SnifferSortOrder.NAME -> filtered.sortedBy { it.title.lowercase() }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SnifferBottomSheet(
    items: List<SniffedMediaItem>,
    savedItems: List<SniffedMediaItem> = emptyList(),
    onDismiss: () -> Unit,
    onDownload: (item: SniffedMediaItem, saveToVault: Boolean) -> Unit,
    onDownloadToPc: ((item: SniffedMediaItem) -> Unit)? = null,
    onClearAll: () -> Unit,
    onClearSaved: () -> Unit = {},
    onDeleteItem: (item: SniffedMediaItem) -> Unit = {},
    onDeleteSavedItem: (item: SniffedMediaItem) -> Unit = {},
    onRestoreItem: ((index: Int, item: SniffedMediaItem) -> Unit)? = null,
    onRestoreSavedItem: ((item: SniffedMediaItem) -> Unit)? = null,
    onMoveItem: ((fromIndex: Int, toIndex: Int) -> Unit)? = null,
    onBatchDownload: ((items: List<SniffedMediaItem>, saveToVault: Boolean) -> Unit)? = null,
    onScheduleDownload: ((items: List<SniffedMediaItem>, saveToVault: Boolean, targetTimestamp: Long, networkRequirement: String) -> Unit)? = null,
    onUpdateItem: ((updated: SniffedMediaItem) -> Unit)? = null,
    onUpdateItemsCustomGroup: ((updatesById: Map<String, String?>) -> Unit)? = null,
    onRefreshItemMetadata: ((item: SniffedMediaItem) -> Unit)? = null,
    onRescanPage: (() -> Unit)? = null,
    onDeleteBatch: ((items: List<SniffedMediaItem>) -> Unit)? = null,
    onBeforeLaunchStream: (() -> Unit)? = null,
    sheetState: SheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
) {
    val context = LocalContext.current
    val queuedItems by StreamPlaylistRepository.playlist.collectAsState()
    var showClearConfirmDialog by remember { mutableStateOf(false) }
    var showClearSavedConfirmDialog by remember { mutableStateOf(false) }
    var showBatchDeleteConfirm by remember { mutableStateOf(false) }
    var selectedFilter by remember { mutableStateOf(SnifferFilter.ALL) }
    var selectedTypeFilter by remember { mutableStateOf(SnifferMediaTypeFilter.ALL) }
    var selectedSort by remember { mutableStateOf(SnifferSortOrder.DEFAULT) }
    var selectedGroupMode by remember {
        mutableStateOf(
            runCatching { SnifferGroupMode.valueOf(UserPreferencesRepository.getSnifferGroupModeSync(context)) }
                .getOrDefault(SnifferGroupMode.SERIES)
        )
    }
    var collapsedGroupKeys by remember { mutableStateOf(setOf<String>()) }
    var showSortMenu by remember { mutableStateOf(false) }
    var showSearchBar by remember { mutableStateOf(false) }
    var searchQuery by remember { mutableStateOf("") }

    var isSelectionMode by remember { mutableStateOf(false) }
    var selectedIds by remember { mutableStateOf(setOf<String>()) }
    var batchSaveToVault by remember { mutableStateOf(false) }

    var renamingItem by remember { mutableStateOf<SniffedMediaItem?>(null) }
    var pendingScheduleTarget by remember { mutableStateOf<Pair<List<SniffedMediaItem>, Boolean>?>(null) }
    var assignGroupTargets by remember { mutableStateOf<Pair<List<SniffedMediaItem>, Boolean>?>(null) }
    var renamingGroupTarget by remember { mutableStateOf<SnifferMediaGroup?>(null) }
    var mergingGroupTarget by remember { mutableStateOf<SnifferMediaGroup?>(null) }

    var sheetRootInRoot by remember { mutableStateOf(Offset.Zero) }
    var draggingGroupItem by remember { mutableStateOf<SniffedMediaItem?>(null) }
    var draggingSourceGroupKey by remember { mutableStateOf<String?>(null) }
    var dragPointerInRoot by remember { mutableStateOf(Offset.Zero) }
    var hoveredDropTarget by remember { mutableStateOf<SnifferDropTargetEntry?>(null) }
    val dropTargetsMap = remember { mutableStateMapOf<String, SnifferDropTargetEntry>() }

    val otherGroupLabel = stringResource(R.string.sniffer_group_other)

    val snackbarHostState = remember { SnackbarHostState() }
    val coroutineScope = rememberCoroutineScope()
    val haptic = LocalHapticFeedback.current
    var undoJob by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }
    var deletingIds by remember { mutableStateOf(setOf<String>()) }
    var lastStreamLaunchElapsedMs by remember { mutableStateOf(0L) }
    val mainHandler = remember { android.os.Handler(android.os.Looper.getMainLooper()) }
    val currentItemsSnapshot = items.toList()
    val savedItemsSnapshot = savedItems.toList()
    val totalCount = currentItemsSnapshot.size + savedItemsSnapshot.size
    val allCombined = remember(currentItemsSnapshot, savedItemsSnapshot) { currentItemsSnapshot + savedItemsSnapshot }

    LaunchedEffect(savedItemsSnapshot.isEmpty(), currentItemsSnapshot.isEmpty()) {
        if (savedItemsSnapshot.isEmpty() && selectedFilter == SnifferFilter.SAVED) {
            selectedFilter = SnifferFilter.ALL
        } else if (currentItemsSnapshot.isEmpty() && selectedFilter == SnifferFilter.CURRENT) {
            selectedFilter = SnifferFilter.ALL
        }
    }

    LaunchedEffect(totalCount) {
        if (totalCount == 0) {
            isSelectionMode = false
            selectedIds = emptySet()
            showSearchBar = false
            searchQuery = ""
        } else {
            val validIds = allCombined.map { it.id }.toSet()
            selectedIds = selectedIds.intersect(validIds)
        }
    }

    val filteredCurrentItems = remember(currentItemsSnapshot, searchQuery, selectedTypeFilter, selectedSort) {
        filterAndSortSnifferItems(currentItemsSnapshot, searchQuery, selectedTypeFilter, selectedSort)
    }
    val filteredSavedItems = remember(savedItemsSnapshot, searchQuery, selectedTypeFilter, selectedSort) {
        filterAndSortSnifferItems(savedItemsSnapshot, searchQuery, selectedTypeFilter, selectedSort)
    }

    val showCurrentSection = (selectedFilter == SnifferFilter.ALL || selectedFilter == SnifferFilter.CURRENT) && filteredCurrentItems.isNotEmpty()
    val showSavedSection = (selectedFilter == SnifferFilter.ALL || selectedFilter == SnifferFilter.SAVED) && filteredSavedItems.isNotEmpty()
    val visibleItems = remember(showCurrentSection, showSavedSection, filteredCurrentItems, filteredSavedItems) {
        buildList {
            if (showCurrentSection) addAll(filteredCurrentItems)
            if (showSavedSection) addAll(filteredSavedItems)
        }
    }
    val selectedItemsList = remember(allCombined, selectedIds) {
        allCombined.filter { it.id in selectedIds }
    }
    val currentItemIdSet = remember(currentItemsSnapshot) {
        currentItemsSnapshot.map { it.id }.toSet()
    }
    val isGroupedMode = selectedGroupMode != SnifferGroupMode.FLAT && totalCount > 1 && visibleItems.isNotEmpty()
    val mediaGroups = remember(visibleItems, selectedGroupMode, selectedSort, otherGroupLabel, isGroupedMode) {
        if (!isGroupedMode) {
            emptyList()
        } else {
            SnifferMediaGrouper.groupItems(
                items = visibleItems,
                mode = selectedGroupMode,
                otherGroupLabel = otherGroupLabel,
                naturalSortEpisodes = selectedSort == SnifferSortOrder.DEFAULT,
            )
        }
    }
    val availableGroupTitles = remember(allCombined, selectedGroupMode, otherGroupLabel) {
        SnifferMediaGrouper.collectAvailableGroupTitles(
            allItems = allCombined,
            mode = selectedGroupMode,
            otherGroupLabel = otherGroupLabel,
        )
    }
    val visibleStreamableItems = remember(visibleItems, mediaGroups, isGroupedMode) {
        val ordered = if (isGroupedMode) mediaGroups.flatMap { it.items } else visibleItems
        ordered.filter { !isSniffedArchive(it) }
    }

    fun selectGroupMode(mode: SnifferGroupMode) {
        selectedGroupMode = mode
        UserPreferencesRepository.saveSnifferGroupModeSync(context, mode.name)
    }

    fun applyCustomGroupUpdates(
        targets: List<SniffedMediaItem>,
        newGroupName: String?,
        snackbarMessage: String,
    ) {
        val handler = onUpdateItemsCustomGroup ?: return
        if (targets.isEmpty()) return
        val normalized = newGroupName?.trim()?.takeIf { it.isNotBlank() }
        val previousMap = targets.associate { it.id to it.customGroup }
        val nextMap = targets.associate { it.id to normalized }
        handler(nextMap)
        if (normalized != null && selectedGroupMode == SnifferGroupMode.FLAT && totalCount > 1) {
            selectGroupMode(SnifferGroupMode.SERIES)
        }
        undoJob?.cancel()
        undoJob = coroutineScope.launch {
            snackbarHostState.currentSnackbarData?.dismiss()
            val snackbarTask = launch {
                val result = snackbarHostState.showSnackbar(
                    message = snackbarMessage,
                    actionLabel = context.getString(R.string.undo),
                    duration = SnackbarDuration.Short,
                )
                if (result == SnackbarResult.ActionPerformed) {
                    handler(previousMap)
                }
            }
            kotlinx.coroutines.delay(3500L)
            snackbarHostState.currentSnackbarData?.dismiss()
            snackbarTask.cancel()
        }
    }

    fun resolveHoveredDropTarget(pointerInRoot: Offset): SnifferDropTargetEntry? {
        return dropTargetsMap.values
            .asSequence()
            .filter { entry ->
                val expanded = entry.boundsInRoot.inflate(14f)
                expanded.contains(pointerInRoot)
            }
            .sortedByDescending { it.priority }
            .firstOrNull()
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
                applyCustomGroupUpdates(
                    targets = listOf(dragged),
                    newGroupName = action.groupTitle,
                    snackbarMessage = context.getString(R.string.sniffer_group_moved_snackbar, action.groupTitle),
                )
            }
            SnifferDropAction.ResetToAuto -> {
                applyCustomGroupUpdates(
                    targets = listOf(dragged),
                    newGroupName = null,
                    snackbarMessage = context.getString(R.string.sniffer_group_reset_snackbar),
                )
            }
            SnifferDropAction.CreateNewGroup -> {
                assignGroupTargets = listOf(dragged) to true
            }
        }
    }

    fun launchStreamSafely(launchAction: () -> Unit) {
        val nowElapsed = android.os.SystemClock.elapsedRealtime()
        if (nowElapsed - lastStreamLaunchElapsedMs < 600L) return
        lastStreamLaunchElapsedMs = nowElapsed
        onBeforeLaunchStream?.invoke()
        onDismiss()
        mainHandler.post { launchAction() }
    }

    fun launchStreamWithAutoSubtitle(
        primaryVideo: SniffedMediaItem,
        launchAction: () -> Unit,
    ) {
        val matchedSub = if (primaryVideo.isVideo && !primaryVideo.isSubtitle) {
            SniffedSubtitleHelper.pickBestSubtitleForVideo(primaryVideo, allCombined)
        } else {
            null
        }
        if (matchedSub == null) {
            launchStreamSafely(launchAction)
            return
        }
        val nowElapsed = android.os.SystemClock.elapsedRealtime()
        if (nowElapsed - lastStreamLaunchElapsedMs < 600L) return
        lastStreamLaunchElapsedMs = nowElapsed
        onBeforeLaunchStream?.invoke()
        val appCtx = context.applicationContext
        val subLabel = matchedSub.subtitleLanguage ?: matchedSub.displayExt
        kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.Main.immediate).launch {
            val attached = kotlinx.coroutines.withTimeoutOrNull(1_800L) {
                SniffedSubtitleHelper.prefetchAndAttachSubtitleIfUnset(appCtx, primaryVideo, matchedSub)
            } == true
            if (attached) {
                Toast.makeText(
                    appCtx,
                    appCtx.getString(R.string.sniffer_subtitle_auto_attached, subLabel),
                    Toast.LENGTH_SHORT,
                ).show()
            }
            onDismiss()
            mainHandler.post { launchAction() }
        }
    }

    fun playStreamItemsNow(streamTargets: List<SniffedMediaItem>) {
        val streamable = streamTargets.filter { !isSniffedArchive(it) && !it.isSubtitle }
        if (streamable.isEmpty()) {
            Toast.makeText(context, context.getString(R.string.unified_preview_no_streamable), Toast.LENGTH_SHORT).show()
            return
        }
        launchStreamWithAutoSubtitle(streamable.first()) {
            MediaViewerActivity.startOnlineStreamPlaylist(context, streamable, 0)
        }
    }

    fun playSingleStreamNow(item: SniffedMediaItem) {
        launchStreamWithAutoSubtitle(item) {
            MediaViewerActivity.startOnlineStream(context, item)
        }
    }

    fun toggleSelection(id: String) {
        selectedIds = if (id in selectedIds) selectedIds - id else selectedIds + id
    }

    fun performDeleteItem(
        index: Int,
        item: SniffedMediaItem,
        isFromSaved: Boolean,
        withExitAnim: Boolean = false,
    ) {
        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
        selectedIds = selectedIds - item.id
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
                        selectedIds = emptySet()
                        isSelectionMode = false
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

    if (showClearSavedConfirmDialog) {
        AlertDialog(
            onDismissRequest = { showClearSavedConfirmDialog = false },
            title = {
                Text(
                    text = stringResource(R.string.sniffer_confirm_clear_saved_title),
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                )
            },
            text = {
                Text(
                    text = stringResource(R.string.sniffer_confirm_clear_saved_message, savedItemsSnapshot.size),
                    style = MaterialTheme.typography.bodyMedium,
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        val savedIds = savedItemsSnapshot.map { it.id }.toSet()
                        selectedIds = selectedIds - savedIds
                        onClearSaved()
                        showClearSavedConfirmDialog = false
                        Toast.makeText(context, context.getString(R.string.sniffer_saved_cleared), Toast.LENGTH_SHORT).show()
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError,
                    ),
                    shape = RoundedCornerShape(10.dp),
                ) {
                    Text(stringResource(R.string.sniffer_clear_saved))
                }
            },
            dismissButton = {
                OutlinedButton(
                    onClick = { showClearSavedConfirmDialog = false },
                    shape = RoundedCornerShape(10.dp),
                ) {
                    Text(stringResource(R.string.cancel))
                }
            },
        )
    }

    if (showBatchDeleteConfirm && selectedItemsList.isNotEmpty()) {
        AlertDialog(
            onDismissRequest = { showBatchDeleteConfirm = false },
            title = {
                Text(
                    text = stringResource(R.string.sniffer_confirm_delete_selected_title),
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                )
            },
            text = {
                Text(
                    text = stringResource(R.string.sniffer_confirm_delete_selected_msg, selectedItemsList.size),
                    style = MaterialTheme.typography.bodyMedium,
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        val toDelete = selectedItemsList.toList()
                        if (onDeleteBatch != null) {
                            onDeleteBatch(toDelete)
                        } else {
                            val currentIds = items.map { it.id }.toSet()
                            toDelete.forEach { target ->
                                if (target.id in currentIds) onDeleteItem(target) else onDeleteSavedItem(target)
                            }
                        }
                        selectedIds = emptySet()
                        isSelectionMode = false
                        showBatchDeleteConfirm = false
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError,
                    ),
                    shape = RoundedCornerShape(10.dp),
                ) {
                    Text(stringResource(R.string.sniffer_delete_confirm_btn))
                }
            },
            dismissButton = {
                OutlinedButton(
                    onClick = { showBatchDeleteConfirm = false },
                    shape = RoundedCornerShape(10.dp),
                ) {
                    Text(stringResource(R.string.cancel))
                }
            },
        )
    }

    renamingItem?.let { target ->
        RenameSnifferItemDialog(
            initialTitle = target.title,
            onConfirm = { newTitle ->
                onUpdateItem?.invoke(target.copy(title = newTitle))
                renamingItem = null
            },
            onDismiss = { renamingItem = null },
        )
    }

    pendingScheduleTarget?.let { (targetItems, saveToVault) ->
        ScheduleDownloadDialog(
            itemCount = targetItems.size,
            onDismiss = { pendingScheduleTarget = null },
            onConfirmSchedule = { timestamp, networkReq ->
                onScheduleDownload?.invoke(targetItems, saveToVault, timestamp, networkReq)
                pendingScheduleTarget = null
                if (isSelectionMode) {
                    selectedIds = emptySet()
                    isSelectionMode = false
                }
            },
        )
    }

    assignGroupTargets?.let { (targets, focusNewOnly) ->
        AssignSnifferGroupDialog(
            targetCount = targets.size,
            existingGroups = availableGroupTitles,
            hasCustomAssigned = targets.any { !it.customGroup.isNullOrBlank() },
            focusNewGroupOnly = focusNewOnly,
            onSelectGroup = { chosenGroup ->
                applyCustomGroupUpdates(
                    targets = targets,
                    newGroupName = chosenGroup,
                    snackbarMessage = context.getString(R.string.sniffer_group_moved_snackbar, chosenGroup),
                )
                assignGroupTargets = null
                if (isSelectionMode) {
                    selectedIds = emptySet()
                    isSelectionMode = false
                }
            },
            onResetToAuto = {
                applyCustomGroupUpdates(
                    targets = targets,
                    newGroupName = null,
                    snackbarMessage = context.getString(R.string.sniffer_group_reset_snackbar),
                )
                assignGroupTargets = null
                if (isSelectionMode) {
                    selectedIds = emptySet()
                    isSelectionMode = false
                }
            },
            onDismiss = { assignGroupTargets = null },
        )
    }

    renamingGroupTarget?.let { group ->
        RenameSnifferGroupDialog(
            initialGroupName = group.title,
            onConfirm = { newName ->
                applyCustomGroupUpdates(
                    targets = group.items,
                    newGroupName = newName,
                    snackbarMessage = context.getString(R.string.sniffer_group_moved_snackbar, newName),
                )
                renamingGroupTarget = null
            },
            onDismiss = { renamingGroupTarget = null },
        )
    }

    mergingGroupTarget?.let { sourceGroup ->
        val mergeCandidates = availableGroupTitles.filterNot {
            SnifferMediaGrouper.normalizeGroupKey(it) == SnifferMediaGrouper.normalizeGroupKey(sourceGroup.title)
        }
        MergeSnifferGroupDialog(
            sourceGroupTitle = sourceGroup.title,
            targetGroupTitles = mergeCandidates,
            onConfirmMerge = { targetTitle ->
                applyCustomGroupUpdates(
                    targets = sourceGroup.items,
                    newGroupName = targetTitle,
                    snackbarMessage = context.getString(R.string.sniffer_group_merged_snackbar, targetTitle),
                )
                mergingGroupTarget = null
            },
            onDismiss = { mergingGroupTarget = null },
        )
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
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
                    .padding(bottom = 24.dp),
            ) {
                // Header
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.weight(1f),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(36.dp)
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.primaryContainer),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = if (isSelectionMode) Icons.Default.Checklist else Icons.Default.Download,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.size(20.dp),
                            )
                        }
                        Spacer(modifier = Modifier.width(12.dp))
                        Column(modifier = Modifier.padding(end = 10.dp)) {
                            Text(
                                text = stringResource(R.string.sniffer_title),
                                style = MaterialTheme.typography.titleMedium.copy(
                                    fontWeight = FontWeight.Bold,
                                    lineHeight = 19.sp,
                                ),
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = if (isSelectionMode) {
                                    stringResource(R.string.sniffer_selected_count, selectedIds.size)
                                } else {
                                    stringResource(R.string.sniffer_detected_count, totalCount)
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = if (isSelectionMode) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        if (!isSelectionMode && onRescanPage != null) {
                            IconButton(
                                onClick = {
                                    onRescanPage()
                                    Toast.makeText(context, context.getString(R.string.sniffer_rescan_triggered), Toast.LENGTH_SHORT).show()
                                },
                                modifier = Modifier.size(32.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Refresh,
                                    contentDescription = stringResource(R.string.sniffer_rescan_page),
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(19.dp),
                                )
                            }
                        }

                        if (totalCount > 0) {
                            IconButton(
                                onClick = {
                                    showSearchBar = !showSearchBar
                                    if (!showSearchBar) searchQuery = ""
                                },
                                modifier = Modifier.size(32.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Search,
                                    contentDescription = stringResource(R.string.sniffer_search_hint),
                                    tint = if (showSearchBar || searchQuery.isNotBlank()) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(19.dp),
                                )
                            }
                        }

                        if (totalCount > 1) {
                            Box {
                                IconButton(
                                    onClick = { showSortMenu = true },
                                    modifier = Modifier.size(32.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Filled.Sort,
                                        contentDescription = stringResource(R.string.sniffer_sort_default),
                                        tint = if (selectedSort != SnifferSortOrder.DEFAULT) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(19.dp),
                                    )
                                }
                                DropdownMenu(
                                    expanded = showSortMenu,
                                    onDismissRequest = { showSortMenu = false },
                                ) {
                                    val sortOptions = listOf(
                                        SnifferSortOrder.DEFAULT to R.string.sniffer_sort_default,
                                        SnifferSortOrder.NEWEST to R.string.sniffer_sort_newest,
                                        SnifferSortOrder.LARGEST to R.string.sniffer_sort_largest,
                                        SnifferSortOrder.DURATION to R.string.sniffer_sort_duration,
                                        SnifferSortOrder.NAME to R.string.sniffer_sort_name,
                                    )
                                    sortOptions.forEach { (order, labelRes) ->
                                        DropdownMenuItem(
                                            text = { Text(stringResource(labelRes)) },
                                            trailingIcon = if (selectedSort == order) {
                                                { Icon(Icons.Default.Check, contentDescription = null, modifier = Modifier.size(16.dp)) }
                                            } else null,
                                            onClick = {
                                                selectedSort = order
                                                showSortMenu = false
                                            },
                                        )
                                    }
                                }
                            }
                        }

                        if (totalCount > 0) {
                            IconButton(
                                onClick = {
                                    if (isSelectionMode) {
                                        isSelectionMode = false
                                        selectedIds = emptySet()
                                    } else {
                                        isSelectionMode = true
                                    }
                                },
                                modifier = Modifier.size(32.dp),
                            ) {
                                Icon(
                                    imageVector = if (isSelectionMode) Icons.Default.Close else Icons.Default.Checklist,
                                    contentDescription = stringResource(R.string.sniffer_select_mode),
                                    tint = if (isSelectionMode) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(19.dp),
                                )
                            }
                        }

                        if (!isSelectionMode && totalCount > 0) {
                            IconButton(
                                onClick = { showClearConfirmDialog = true },
                                modifier = Modifier.size(32.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Default.DeleteSweep,
                                    contentDescription = stringResource(R.string.sniffer_clear),
                                    tint = MaterialTheme.colorScheme.error,
                                    modifier = Modifier.size(19.dp),
                                )
                            }
                        }
                    }
                }

                if (!isSelectionMode && (visibleStreamableItems.size > 1 || queuedItems.isNotEmpty())) {
                    Spacer(modifier = Modifier.height(10.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (visibleStreamableItems.size > 1) {
                            Button(
                                onClick = { playStreamItemsNow(visibleStreamableItems) },
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = MaterialTheme.colorScheme.primary,
                                    contentColor = MaterialTheme.colorScheme.onPrimary,
                                ),
                                shape = RoundedCornerShape(12.dp),
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .height(36.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Default.PlayArrow,
                                    contentDescription = null,
                                    modifier = Modifier.size(17.dp),
                                )
                                Spacer(modifier = Modifier.width(5.dp))
                                Text(
                                    text = stringResource(R.string.sniffer_play_visible_list, visibleStreamableItems.size),
                                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }

                        if (queuedItems.isNotEmpty()) {
                            FilledTonalButton(
                                onClick = {
                                    launchStreamSafely {
                                        MediaViewerActivity.startPlaylist(context)
                                    }
                                },
                                shape = RoundedCornerShape(12.dp),
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .height(36.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Filled.PlaylistPlay,
                                    contentDescription = null,
                                    modifier = Modifier.size(17.dp),
                                )
                                Spacer(modifier = Modifier.width(5.dp))
                                Text(
                                    text = stringResource(R.string.sniffer_play_queue, queuedItems.size),
                                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }

                if (showSearchBar && totalCount > 0) {
                    Spacer(modifier = Modifier.height(8.dp))
                    OutlinedTextField(
                        value = searchQuery,
                        onValueChange = { searchQuery = it },
                        placeholder = { Text(stringResource(R.string.sniffer_search_hint), style = MaterialTheme.typography.bodySmall) },
                        singleLine = true,
                        leadingIcon = {
                            Icon(Icons.Default.Search, contentDescription = null, modifier = Modifier.size(18.dp))
                        },
                        trailingIcon = {
                            if (searchQuery.isNotEmpty()) {
                                IconButton(onClick = { searchQuery = "" }) {
                                    Icon(Icons.Default.Close, contentDescription = stringResource(R.string.clear), modifier = Modifier.size(16.dp))
                                }
                            }
                        },
                        shape = RoundedCornerShape(12.dp),
                        textStyle = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }

                if (isSelectionMode && visibleItems.isNotEmpty()) {
                    Spacer(modifier = Modifier.height(8.dp))
                    val allVisibleSelected = visibleItems.all { it.id in selectedIds }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        TextButton(
                            onClick = {
                                val visibleIds = visibleItems.map { it.id }.toSet()
                                selectedIds = if (allVisibleSelected) {
                                    selectedIds - visibleIds
                                } else {
                                    selectedIds + visibleIds
                                }
                            },
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                        ) {
                            Text(
                                text = stringResource(
                                    if (allVisibleSelected) R.string.sniffer_deselect_all else R.string.sniffer_select_all
                                ),
                                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                            )
                        }
                        if (selectedIds.isNotEmpty()) {
                            TextButton(
                                onClick = { selectedIds = emptySet() },
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                            ) {
                                Text(
                                    text = stringResource(R.string.sniffer_deselect_all),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }

                if (savedItems.isNotEmpty() && totalCount > 0) {
                    Spacer(modifier = Modifier.height(8.dp))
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

                val availableTypeChips = remember(allCombined) {
                    val hasVideo = allCombined.any { matchesSnifferTypeFilter(it, SnifferMediaTypeFilter.VIDEO) }
                    val hasAudio = allCombined.any { matchesSnifferTypeFilter(it, SnifferMediaTypeFilter.AUDIO) }
                    val hasStream = allCombined.any { matchesSnifferTypeFilter(it, SnifferMediaTypeFilter.STREAM) }
                    val hasSubtitle = allCombined.any { matchesSnifferTypeFilter(it, SnifferMediaTypeFilter.SUBTITLE) }
                    val hasArchive = allCombined.any { matchesSnifferTypeFilter(it, SnifferMediaTypeFilter.ARCHIVE) }
                    buildList {
                        add(SnifferMediaTypeFilter.ALL to R.string.sniffer_type_all)
                        if (hasVideo) add(SnifferMediaTypeFilter.VIDEO to R.string.sniffer_type_video)
                        if (hasAudio) add(SnifferMediaTypeFilter.AUDIO to R.string.sniffer_type_audio)
                        if (hasStream) add(SnifferMediaTypeFilter.STREAM to R.string.sniffer_type_stream)
                        if (hasSubtitle) add(SnifferMediaTypeFilter.SUBTITLE to R.string.sniffer_type_subtitle)
                        if (hasArchive) add(SnifferMediaTypeFilter.ARCHIVE to R.string.sniffer_type_archive)
                    }
                }

                LaunchedEffect(totalCount, availableTypeChips) {
                    if ((totalCount <= 1 || availableTypeChips.size <= 2) &&
                        selectedTypeFilter != SnifferMediaTypeFilter.ALL
                    ) {
                        selectedTypeFilter = SnifferMediaTypeFilter.ALL
                    }
                }

                if (totalCount > 1 && availableTypeChips.size > 2) {
                    Spacer(modifier = Modifier.height(6.dp))
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        availableTypeChips.forEach { (typeFilter, labelRes) ->
                            FilterChip(
                                selected = selectedTypeFilter == typeFilter,
                                onClick = { selectedTypeFilter = typeFilter },
                                label = {
                                    Text(
                                        text = stringResource(labelRes),
                                        style = MaterialTheme.typography.labelSmall,
                                    )
                                },
                            )
                        }
                    }
                }

                if (totalCount > 1) {
                    Spacer(modifier = Modifier.height(6.dp))
                    SnifferGroupModeBar(
                        selectedMode = selectedGroupMode,
                        onSelectMode = { selectGroupMode(it) },
                    )
                }

                if (isGroupedMode && !isSelectionMode && onUpdateItemsCustomGroup != null) {
                    SnifferGroupDropZoneBar(
                        visible = draggingGroupItem != null,
                        draggedItem = draggingGroupItem,
                        sourceGroupKey = draggingSourceGroupKey,
                        availableGroupTitles = availableGroupTitles,
                        hoveredTargetKey = hoveredDropTarget?.key,
                        onRegisterDropTarget = { key, entry -> dropTargetsMap[key] = entry },
                        onUnregisterDropTarget = { key -> dropTargetsMap.remove(key) },
                    )
                    if (draggingGroupItem == null && mediaGroups.isNotEmpty()) {
                        Text(
                            text = stringResource(R.string.sniffer_group_drag_hint),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.78f),
                            modifier = Modifier.padding(top = 2.dp),
                        )
                    }
                }

                Spacer(modifier = Modifier.height(8.dp))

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
                } else if (visibleItems.isEmpty()) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 32.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Text(
                            text = stringResource(R.string.sniffer_no_filter_matches),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                } else {
                    val listState = rememberLazyListState()
                    var draggedItemKey by remember { mutableStateOf<String?>(null) }
                    var draggingOffsetY by remember { mutableFloatStateOf(0f) }
                    val currentOnMoveItem by rememberUpdatedState(onMoveItem)
                    val canReorderCurrent = !isGroupedMode &&
                        !isSelectionMode &&
                        onMoveItem != null &&
                        items.size > 1 &&
                        searchQuery.isBlank() &&
                        selectedTypeFilter == SnifferMediaTypeFilter.ALL &&
                        selectedSort == SnifferSortOrder.DEFAULT
                    val canDragToGroup = isGroupedMode &&
                        !isSelectionMode &&
                        onUpdateItemsCustomGroup != null
                    val showSectionHeaders = savedItems.isNotEmpty()

                    LazyColumn(
                        state = listState,
                        userScrollEnabled = draggedItemKey == null && draggingGroupItem == null,
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f, fill = false)
                            .preventSheetBounceOnScroll { listState.canScrollBackward },
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        if (isGroupedMode) {
                            mediaGroups.forEach { group ->
                                val isExpanded = group.key !in collapsedGroupKeys
                                val isSameSourceGroup = draggingSourceGroupKey == group.key
                                val dropHeaderKey = "drop_header_${group.key}"
                                val canAcceptHeaderDrop = draggingGroupItem != null && !isSameSourceGroup && !group.isFallbackOther
                                val otherGroupsCount = availableGroupTitles.count {
                                    SnifferMediaGrouper.normalizeGroupKey(it) != SnifferMediaGrouper.normalizeGroupKey(group.title)
                                }

                                item(key = "grp_hdr_${group.key}") {
                                    SnifferGroupHeaderRow(
                                        group = group,
                                        isExpanded = isExpanded,
                                        isSelectionMode = isSelectionMode,
                                        isDraggingAnyItem = draggingGroupItem != null,
                                        isDropHovered = hoveredDropTarget?.key == dropHeaderKey,
                                        canAcceptDrop = canAcceptHeaderDrop,
                                        hasOtherGroupsToMerge = otherGroupsCount > 0,
                                        onToggleExpand = {
                                            collapsedGroupKeys = if (isExpanded) {
                                                collapsedGroupKeys + group.key
                                            } else {
                                                collapsedGroupKeys - group.key
                                            }
                                        },
                                        onPlayGroup = {
                                            playStreamItemsNow(group.items)
                                        },
                                        onAddGroupToQueue = {
                                            val streamable = group.items.filter { !isSniffedArchive(it) }
                                            if (streamable.isEmpty()) {
                                                Toast.makeText(context, context.getString(R.string.unified_preview_no_streamable), Toast.LENGTH_SHORT).show()
                                            } else {
                                                val addedCount = StreamPlaylistRepository.addItems(streamable)
                                                val msg = if (addedCount > 0) {
                                                    context.getString(R.string.sniffer_batch_queue_added, addedCount)
                                                } else {
                                                    context.getString(R.string.sniffer_batch_queue_all_exist)
                                                }
                                                Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                                            }
                                        },
                                        onDownloadGroup = {
                                            val targets = group.items.toList()
                                            if (onBatchDownload != null) {
                                                onBatchDownload(targets, false)
                                            } else {
                                                targets.forEach { onDownload(it, false) }
                                            }
                                        },
                                        onRenameGroup = if (onUpdateItemsCustomGroup != null && !group.isFallbackOther) {
                                            { renamingGroupTarget = group }
                                        } else null,
                                        onMergeGroup = if (onUpdateItemsCustomGroup != null && otherGroupsCount > 0) {
                                            { mergingGroupTarget = group }
                                        } else null,
                                        onResetGroupToAuto = if (onUpdateItemsCustomGroup != null) {
                                            {
                                                applyCustomGroupUpdates(
                                                    targets = group.items,
                                                    newGroupName = null,
                                                    snackbarMessage = context.getString(R.string.sniffer_group_reset_snackbar),
                                                )
                                            }
                                        } else null,
                                        onRegisterHeaderDropTarget = { k, entry -> dropTargetsMap[k] = entry },
                                        onUnregisterHeaderDropTarget = { k -> dropTargetsMap.remove(k) },
                                    )
                                }

                                if (isExpanded) {
                                    itemsIndexed(
                                        items = group.items,
                                        key = { _, item -> "grp_${group.key}_${item.id}" },
                                    ) { idxInGroup, item ->
                                        val isFromSaved = item.id !in currentItemIdSet
                                        val itemKey = "grp_${group.key}_${item.id}"
                                        val isQueued = queuedItems.any { it.url == item.url || it.effectiveMediaUrl == item.effectiveMediaUrl }
                                        val isBeingGroupDragged = draggingGroupItem?.id == item.id
                                        SnifferDismissibleItemRow(
                                            item = item,
                                            matchedSubtitle = if (item.isVideo && !item.isSubtitle) {
                                                SniffedSubtitleHelper.pickBestSubtitleForVideo(item, allCombined)
                                            } else null,
                                            itemKey = itemKey,
                                            listState = listState,
                                            isQueued = isQueued,
                                            canReorder = false,
                                            canDragToGroup = canDragToGroup,
                                            isGroupDragged = isBeingGroupDragged,
                                            isAnyGroupDragActive = draggingGroupItem != null,
                                            showSessionTag = showSectionHeaders,
                                            isFromSavedSession = isFromSaved,
                                            isSelectionMode = isSelectionMode,
                                            isSelected = item.id in selectedIds,
                                            onToggleSelect = { toggleSelection(item.id) },
                                            draggedItemKey = draggedItemKey,
                                            draggingOffsetY = draggingOffsetY,
                                            isDeleting = item.id in deletingIds,
                                            
                                            onDragStart = {},
                                            onDragDelta = {},
                                            onDragOffsetAdjust = {},
                                            onDragEnd = {},
                                            onMoveByKeys = { _, _ -> false },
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
                                            onDismiss = onDismiss,
                                            onPlaySingleStream = { playSingleStreamNow(item) },
                                            onPlayResolvedStreamPlaylist = { resolvedItems ->
                                                launchStreamSafely {
                                                    MediaViewerActivity.startOnlineStreamPlaylist(
                                                        context = context,
                                                        items = resolvedItems,
                                                        initialIndex = 0,
                                                    )
                                                }
                                            },
                                            onDeleteSwipe = {
                                                val origIdx = if (isFromSaved) {
                                                    filteredSavedItems.indexOfFirst { it.id == item.id }.coerceAtLeast(0)
                                                } else {
                                                    filteredCurrentItems.indexOfFirst { it.id == item.id }.coerceAtLeast(0)
                                                }
                                                performDeleteItem(origIdx, item, isFromSaved = isFromSaved, withExitAnim = false)
                                            },
                                            onDeleteButton = {
                                                val origIdx = if (isFromSaved) {
                                                    filteredSavedItems.indexOfFirst { it.id == item.id }.coerceAtLeast(0)
                                                } else {
                                                    filteredCurrentItems.indexOfFirst { it.id == item.id }.coerceAtLeast(0)
                                                }
                                                performDeleteItem(origIdx, item, isFromSaved = isFromSaved, withExitAnim = true)
                                            },
                                            onDownload = { saveToVault -> onDownload(item, saveToVault) },
                                            onDownloadToPcClick = if (onDownloadToPc != null) {
                                                { onDownloadToPc(item) }
                                            } else null,
                                            onCopyUrl = {
                                                val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                                clipboard.setPrimaryClip(ClipData.newPlainText("Media URL", item.effectiveMediaUrl))
                                                Toast.makeText(context, context.getString(R.string.sniffer_url_copied), Toast.LENGTH_SHORT).show()
                                            },
                                            onRenameClick = if (onUpdateItem != null) {
                                                { renamingItem = item }
                                            } else null,
                                            onMoveToGroupClick = if (onUpdateItemsCustomGroup != null) {
                                                { assignGroupTargets = listOf(item) to false }
                                            } else null,
                                            onScheduleClick = if (onScheduleDownload != null) {
                                                { saveToVault -> pendingScheduleTarget = listOf(item) to saveToVault }
                                            } else null,
                                            onRefreshMetadataClick = if (onRefreshItemMetadata != null) {
                                                { onRefreshItemMetadata(item) }
                                            } else null,
                                            onSelectVariant = if (onUpdateItem != null) {
                                                { variantUrl -> onUpdateItem(item.copy(selectedVariantUrl = variantUrl)) }
                                            } else null,
                                        )
                                    }
                                }
                            }
                        } else {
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
                            itemsIndexed(filteredCurrentItems, key = { _, item -> "cur_${item.id}" }) { index, item ->
                                val itemKey = "cur_${item.id}"
                                val isQueued = queuedItems.any { it.url == item.url || it.effectiveMediaUrl == item.effectiveMediaUrl }
                                SnifferDismissibleItemRow(
                                    item = item,
                                    matchedSubtitle = if (item.isVideo && !item.isSubtitle) {
                                        SniffedSubtitleHelper.pickBestSubtitleForVideo(item, allCombined)
                                    } else null,
                                    itemKey = itemKey,
                                    listState = listState,
                                    isQueued = isQueued,
                                    canReorder = canReorderCurrent,
                                    showSessionTag = showSectionHeaders,
                                    isFromSavedSession = false,
                                    isSelectionMode = isSelectionMode,
                                    isSelected = item.id in selectedIds,
                                    onToggleSelect = { toggleSelection(item.id) },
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
                                    onDismiss = onDismiss,
                                    onPlaySingleStream = { playSingleStreamNow(item) },
                                    onPlayResolvedStreamPlaylist = { resolvedItems ->
                                        launchStreamSafely {
                                            MediaViewerActivity.startOnlineStreamPlaylist(
                                                context = context,
                                                items = resolvedItems,
                                                initialIndex = 0,
                                            )
                                        }
                                    },
                                    onDeleteSwipe = {
                                        performDeleteItem(index, item, isFromSaved = false, withExitAnim = false)
                                    },
                                    onDeleteButton = {
                                        performDeleteItem(index, item, isFromSaved = false, withExitAnim = true)
                                    },
                                    onDownload = { saveToVault -> onDownload(item, saveToVault) },
                                    onDownloadToPcClick = if (onDownloadToPc != null) {
                                        { onDownloadToPc(item) }
                                    } else null,
                                    onCopyUrl = {
                                        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                        clipboard.setPrimaryClip(ClipData.newPlainText("Media URL", item.effectiveMediaUrl))
                                        Toast.makeText(context, context.getString(R.string.sniffer_url_copied), Toast.LENGTH_SHORT).show()
                                    },
                                    onRenameClick = if (onUpdateItem != null) {
                                        { renamingItem = item }
                                    } else null,
                                    onMoveToGroupClick = if (onUpdateItemsCustomGroup != null) {
                                        { assignGroupTargets = listOf(item) to false }
                                    } else null,
                                    onScheduleClick = if (onScheduleDownload != null) {
                                        { saveToVault -> pendingScheduleTarget = listOf(item) to saveToVault }
                                    } else null,
                                    onRefreshMetadataClick = if (onRefreshItemMetadata != null) {
                                        { onRefreshItemMetadata(item) }
                                    } else null,
                                    onSelectVariant = if (onUpdateItem != null) {
                                        { variantUrl -> onUpdateItem(item.copy(selectedVariantUrl = variantUrl)) }
                                    } else null,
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
                                        onClick = { showClearSavedConfirmDialog = true },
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
                            itemsIndexed(filteredSavedItems, key = { _, item -> "sav_${item.id}" }) { index, item ->
                                val itemKey = "sav_${item.id}"
                                val isQueued = queuedItems.any { it.url == item.url || it.effectiveMediaUrl == item.effectiveMediaUrl }
                                SnifferDismissibleItemRow(
                                    item = item,
                                    matchedSubtitle = if (item.isVideo && !item.isSubtitle) {
                                        SniffedSubtitleHelper.pickBestSubtitleForVideo(item, allCombined)
                                    } else null,
                                    itemKey = itemKey,
                                    listState = listState,
                                    isQueued = isQueued,
                                    canReorder = false,
                                    showSessionTag = true,
                                    isFromSavedSession = true,
                                    isSelectionMode = isSelectionMode,
                                    isSelected = item.id in selectedIds,
                                    onToggleSelect = { toggleSelection(item.id) },
                                    draggedItemKey = draggedItemKey,
                                    draggingOffsetY = draggingOffsetY,
                                    isDeleting = item.id in deletingIds,
                                    onDragStart = {},
                                    onDragDelta = {},
                                    onDragOffsetAdjust = {},
                                    onDragEnd = {},
                                    onMoveByKeys = { _, _ -> false },
                                    onDismiss = onDismiss,
                                    onPlaySingleStream = { playSingleStreamNow(item) },
                                    onPlayResolvedStreamPlaylist = { resolvedItems ->
                                        launchStreamSafely {
                                            MediaViewerActivity.startOnlineStreamPlaylist(
                                                context = context,
                                                items = resolvedItems,
                                                initialIndex = 0,
                                            )
                                        }
                                    },
                                    onDeleteSwipe = {
                                        performDeleteItem(index, item, isFromSaved = true, withExitAnim = false)
                                    },
                                    onDeleteButton = {
                                        performDeleteItem(index, item, isFromSaved = true, withExitAnim = true)
                                    },
                                    onDownload = { saveToVault -> onDownload(item, saveToVault) },
                                    onDownloadToPcClick = if (onDownloadToPc != null) {
                                        { onDownloadToPc(item) }
                                    } else null,
                                    onCopyUrl = {
                                        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                        clipboard.setPrimaryClip(ClipData.newPlainText("Media URL", item.effectiveMediaUrl))
                                        Toast.makeText(context, context.getString(R.string.sniffer_url_copied), Toast.LENGTH_SHORT).show()
                                    },
                                    onRenameClick = if (onUpdateItem != null) {
                                        { renamingItem = item }
                                    } else null,
                                    onMoveToGroupClick = if (onUpdateItemsCustomGroup != null) {
                                        { assignGroupTargets = listOf(item) to false }
                                    } else null,
                                    onScheduleClick = if (onScheduleDownload != null) {
                                        { saveToVault -> pendingScheduleTarget = listOf(item) to saveToVault }
                                    } else null,
                                    onRefreshMetadataClick = if (onRefreshItemMetadata != null) {
                                        { onRefreshItemMetadata(item) }
                                    } else null,
                                    onSelectVariant = if (onUpdateItem != null) {
                                        { variantUrl -> onUpdateItem(item.copy(selectedVariantUrl = variantUrl)) }
                                    } else null,
                                )
                            }
                        }
                        }
                    }

                    // Batch Action Bar (saat Selection Mode aktif & ada item terpilih)
                    if (isSelectionMode && selectedItemsList.isNotEmpty()) {
                        Spacer(modifier = Modifier.height(10.dp))
                        SnifferBatchActionBar(
                            selectedItems = selectedItemsList,
                            saveToVault = batchSaveToVault,
                            onSaveToVaultChange = { batchSaveToVault = it },
                            onPlaySelected = {
                                val targets = selectedItemsList.toList()
                                playStreamItemsNow(targets)
                                selectedIds = emptySet()
                                isSelectionMode = false
                            },
                            onGroupSelected = if (onUpdateItemsCustomGroup != null) {
                                {
                                    assignGroupTargets = selectedItemsList.toList() to false
                                }
                            } else null,
                            onDownloadSelected = {
                                val targets = selectedItemsList.toList()
                                if (onBatchDownload != null) {
                                    onBatchDownload(targets, batchSaveToVault)
                                } else {
                                    targets.forEach { onDownload(it, batchSaveToVault) }
                                }
                                selectedIds = emptySet()
                                isSelectionMode = false
                            },
                            onQueueSelected = {
                                val streamable = selectedItemsList.filter { !isSniffedArchive(it) }
                                if (streamable.isEmpty()) {
                                    Toast.makeText(context, context.getString(R.string.unified_preview_no_streamable), Toast.LENGTH_SHORT).show()
                                } else {
                                    val addedCount = StreamPlaylistRepository.addItems(streamable)
                                    val msg = if (addedCount > 0) {
                                        context.getString(R.string.sniffer_batch_queue_added, addedCount)
                                    } else {
                                        context.getString(R.string.sniffer_batch_queue_all_exist)
                                    }
                                    Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                                }
                                selectedIds = emptySet()
                                isSelectionMode = false
                            },
                            onScheduleSelected = if (onScheduleDownload != null) {
                                {
                                    pendingScheduleTarget = selectedItemsList.toList() to batchSaveToVault
                                }
                            } else null,
                            onCopySelectedUrls = {
                                val urls = selectedItemsList.joinToString("\n") { it.effectiveMediaUrl }
                                val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                clipboard.setPrimaryClip(ClipData.newPlainText("Media URLs", urls))
                                Toast.makeText(
                                    context,
                                    context.getString(R.string.sniffer_batch_urls_copied, selectedItemsList.size),
                                    Toast.LENGTH_SHORT,
                                ).show()
                            },
                            onDeleteSelected = { showBatchDeleteConfirm = true },
                        )
                    }
                }
            }

            // Floating Drag Ghost saat menyeret item ke grup tujuan
            draggingGroupItem?.let { dragged ->
                SnifferFloatingDragGhost(
                    item = dragged,
                    pointerInRoot = dragPointerInRoot,
                    sheetRootInRoot = sheetRootInRoot,
                    hoveredTargetLabel = hoveredDropTarget?.label,
                )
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
    matchedSubtitle: SniffedMediaItem? = null,
    itemKey: String,
    listState: androidx.compose.foundation.lazy.LazyListState,
    isQueued: Boolean,
    canReorder: Boolean,
    canDragToGroup: Boolean = false,
    isGroupDragged: Boolean = false,
    isAnyGroupDragActive: Boolean = false,
    showSessionTag: Boolean,
    isFromSavedSession: Boolean,
    isSelectionMode: Boolean,
    isSelected: Boolean,
    onToggleSelect: () -> Unit,
    draggedItemKey: String?,
    draggingOffsetY: Float,
    isDeleting: Boolean,
    onDragStart: (String) -> Unit,
    onDragDelta: (Float) -> Unit,
    onDragOffsetAdjust: (Float) -> Unit,
    onDragEnd: () -> Unit,
    onMoveByKeys: (fromKey: String, toKey: String) -> Boolean,
    onGroupDragStart: ((pointerInRoot: Offset) -> Unit)? = null,
    onGroupDragMove: ((pointerInRoot: Offset) -> Unit)? = null,
    onGroupDragEnd: (() -> Unit)? = null,
    onGroupDragCancel: (() -> Unit)? = null,
    onDismiss: () -> Unit = {},
    onPlaySingleStream: () -> Unit = {},
    onPlayResolvedStreamPlaylist: (List<SniffedMediaItem>) -> Unit = {},
    onDeleteSwipe: () -> Unit,
    onDeleteButton: () -> Unit,
    onDownload: (saveToVault: Boolean) -> Unit,
    onDownloadToPcClick: (() -> Unit)? = null,
    onCopyUrl: () -> Unit,
    onRenameClick: (() -> Unit)? = null,
    onMoveToGroupClick: (() -> Unit)? = null,
    onScheduleClick: ((saveToVault: Boolean) -> Unit)? = null,
    onRefreshMetadataClick: (() -> Unit)? = null,
    onSelectVariant: ((variantUrl: String?) -> Unit)? = null,
) {
    val haptic = LocalHapticFeedback.current
    val isDragging = draggedItemKey == itemKey
    val currentDraggingOffsetY by rememberUpdatedState(draggingOffsetY)
    val currentOnDeleteSwipe by rememberUpdatedState(onDeleteSwipe)
    val currentOnGroupDragStart by rememberUpdatedState(onGroupDragStart)
    val currentOnGroupDragMove by rememberUpdatedState(onGroupDragMove)
    val currentOnGroupDragEnd by rememberUpdatedState(onGroupDragEnd)
    val currentOnGroupDragCancel by rememberUpdatedState(onGroupDragCancel)
    var cardPosInRoot by remember { mutableStateOf(Offset.Zero) }
    var handlePosInRoot by remember { mutableStateOf(Offset.Zero) }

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

    val dismissState = rememberSwipeToDismissBoxState(
        positionalThreshold = { totalDistance -> totalDistance * 0.65f },
    )

    LaunchedEffect(itemKey) {
        if (dismissState.currentValue != SwipeToDismissBoxValue.Settled) {
            dismissState.snapTo(SwipeToDismissBoxValue.Settled)
        }
    }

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
            isGroupDragged -> 0.96f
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
    val cardAlpha by animateFloatAsState(
        targetValue = if (isGroupDragged) 0.35f else 1f,
        animationSpec = tween(durationMillis = 150),
        label = "sniffer_card_alpha",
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

    val dragHandleModifier = when {
        canDragToGroup -> {
            Modifier
                .onGloballyPositioned { coords -> handlePosInRoot = coords.positionInRoot() }
                .pointerInput(itemKey, canDragToGroup) {
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        down.consume()
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        currentOnGroupDragStart?.invoke(handlePosInRoot + down.position)
                        val finishedNormally = drag(down.id) { change ->
                            change.consume()
                            currentOnGroupDragMove?.invoke(handlePosInRoot + change.position)
                        }
                        if (finishedNormally) {
                            currentOnGroupDragEnd?.invoke()
                        } else {
                            currentOnGroupDragCancel?.invoke()
                        }
                    }
                }
        }
        canReorder -> {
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
                            currentOnGroupDragStart?.invoke(cardPosInRoot + localOffset)
                        },
                        onDragEnd = { currentOnGroupDragEnd?.invoke() },
                        onDragCancel = { currentOnGroupDragCancel?.invoke() },
                        onDrag = { change, _ ->
                            change.consume()
                            currentOnGroupDragMove?.invoke(cardPosInRoot + change.position)
                        },
                    )
                }
        }
        canReorder -> {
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
        }
        else -> Modifier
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
            enableDismissFromEndToStart = draggedItemKey == null && !isAnyGroupDragActive && !isSelectionMode,
            onDismiss = { direction ->
                if (direction == SwipeToDismissBoxValue.EndToStart) {
                    currentOnDeleteSwipe()
                }
            },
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
                    alpha = cardAlpha
                    clip = true
                    shape = RoundedCornerShape(cardCornerRadius)
                }
            ) {
                SniffedItemCard(
                    item = item,
                    matchedSubtitle = matchedSubtitle,
                    isQueued = isQueued,
                    showDragHandle = canReorder || canDragToGroup,
                    dragHandleModifier = dragHandleModifier,
                    showSessionTag = showSessionTag,
                    isFromSavedSession = isFromSavedSession,
                    isSelectionMode = isSelectionMode,
                    isSelected = isSelected,
                    onToggleSelect = onToggleSelect,
                    onDownload = onDownload,
                    onDownloadToPcClick = onDownloadToPcClick,
                    onCopyUrl = onCopyUrl,
                    onDelete = onDeleteButton,
                    onRenameClick = onRenameClick,
                    onMoveToGroupClick = onMoveToGroupClick,
                    onScheduleClick = onScheduleClick,
                    onRefreshMetadataClick = onRefreshMetadataClick,
                    onSelectVariant = onSelectVariant,
                    onDismissSheet = onDismiss,
                    onPlaySingleStream = onPlaySingleStream,
                    onPlayResolvedStreamPlaylist = onPlayResolvedStreamPlaylist,
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SniffedItemCard(
    item: SniffedMediaItem,
    matchedSubtitle: SniffedMediaItem? = null,
    isQueued: Boolean = false,
    showDragHandle: Boolean = false,
    dragHandleModifier: Modifier = Modifier,
    showSessionTag: Boolean = false,
    isFromSavedSession: Boolean = false,
    isSelectionMode: Boolean = false,
    isSelected: Boolean = false,
    onToggleSelect: () -> Unit = {},
    onDownload: (saveToVault: Boolean) -> Unit,
    onDownloadToPcClick: (() -> Unit)? = null,
    onCopyUrl: () -> Unit,
    onDelete: () -> Unit = {},
    onRenameClick: (() -> Unit)? = null,
    onMoveToGroupClick: (() -> Unit)? = null,
    onScheduleClick: ((saveToVault: Boolean) -> Unit)? = null,
    onRefreshMetadataClick: (() -> Unit)? = null,
    onSelectVariant: ((variantUrl: String?) -> Unit)? = null,
    onDismissSheet: () -> Unit = {},
    onPlaySingleStream: () -> Unit = {},
    onPlayResolvedStreamPlaylist: (List<SniffedMediaItem>) -> Unit = {},
) {
    val context = LocalContext.current
    val cardScope = rememberCoroutineScope()
    var saveToVault by remember { mutableStateOf(false) }
    var isSubmitting by remember { mutableStateOf(false) }
    var archiveActionLoading by remember { mutableStateOf<String?>(null) }
    var showOverflowMenu by remember { mutableStateOf(false) }

    LaunchedEffect(isSubmitting) {
        if (isSubmitting) {
            kotlinx.coroutines.delay(1500L)
            isSubmitting = false
        }
    }

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .then(
                if (isSelectionMode) {
                    Modifier.clickable(onClick = onToggleSelect)
                } else {
                    Modifier
                }
            ),
        shape = RoundedCornerShape(16.dp),
        border = if (isSelectionMode && isSelected) {
            BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary)
        } else null,
        colors = CardDefaults.cardColors(
            containerColor = if (isSelectionMode && isSelected) {
                MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.25f)
            } else {
                MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
            },
        ),
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (isSelectionMode) {
                    Checkbox(
                        checked = isSelected,
                        onCheckedChange = { onToggleSelect() },
                        modifier = Modifier.padding(end = 6.dp),
                    )
                }

                // Visual Preview: Box thumbnail dengan fallback icon dan duration badge
                val previewWidth = if (item.isVideo && !item.isSubtitle) 68.dp else 48.dp
                Box(
                    modifier = Modifier
                        .size(width = previewWidth, height = 48.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(
                            when {
                                item.isSubtitle -> MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.6f)
                                item.isVideo -> MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.4f)
                                else -> MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.4f)
                            }
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = when {
                            item.isSubtitle -> Icons.Default.Subtitles
                            item.isVideo -> Icons.Default.Videocam
                            else -> Icons.Default.Audiotrack
                        },
                        contentDescription = null,
                        tint = when {
                            item.isSubtitle -> MaterialTheme.colorScheme.tertiary
                            item.isVideo -> MaterialTheme.colorScheme.primary.copy(alpha = 0.7f)
                            else -> MaterialTheme.colorScheme.secondary.copy(alpha = 0.7f)
                        },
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

                            // Badge 2: Kualitas / Resolusi (1080p FHD, 720p HD, dll) atau Bahasa Subtitle
                            val secondaryBadgeText = when {
                                item.isSubtitle && !item.subtitleLanguage.isNullOrBlank() -> item.subtitleLanguage
                                !item.effectiveQuality.isNullOrBlank() -> item.effectiveQuality
                                else -> null
                            }
                            if (!secondaryBadgeText.isNullOrBlank()) {
                                Surface(
                                    shape = RoundedCornerShape(6.dp),
                                    color = MaterialTheme.colorScheme.tertiary.copy(alpha = 0.15f),
                                ) {
                                    Text(
                                        text = secondaryBadgeText,
                                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                        color = MaterialTheme.colorScheme.tertiary,
                                        maxLines = 1,
                                        softWrap = false,
                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                    )
                                }
                            }

                            // Badge CC otomatis bila video ini memiliki subtitle yang terdeteksi di halaman yang sama
                            if (!item.isSubtitle && matchedSubtitle != null) {
                                val ccText = matchedSubtitle.subtitleLanguage?.takeIf { it.isNotBlank() }?.let {
                                    "CC · $it"
                                } ?: "CC"
                                Surface(
                                    shape = RoundedCornerShape(6.dp),
                                    color = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.85f),
                                ) {
                                    Text(
                                        text = ccText,
                                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                        color = MaterialTheme.colorScheme.onTertiaryContainer,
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

                            // Badge 5: Link Kedaluwarsa (HTTP 401/403/404/410)
                            if (item.isLinkExpired && item.httpStatusCode != null) {
                                Surface(
                                    shape = RoundedCornerShape(6.dp),
                                    color = MaterialTheme.colorScheme.errorContainer,
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.Warning,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.onErrorContainer,
                                            modifier = Modifier.size(11.dp),
                                        )
                                        Spacer(modifier = Modifier.width(3.dp))
                                        Text(
                                            text = stringResource(R.string.sniffer_link_expired_badge, item.httpStatusCode),
                                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                            color = MaterialTheme.colorScheme.onErrorContainer,
                                            maxLines = 1,
                                            softWrap = false,
                                        )
                                    }
                                }
                            }

                            // Badge 6: Status Memindai Metadata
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

                        if (!isSelectionMode) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                if (showDragHandle) {
                                    Box(
                                        modifier = dragHandleModifier
                                            .size(width = 36.dp, height = 28.dp)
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
                                    Spacer(modifier = Modifier.width(2.dp))
                                }

                                if (onRenameClick != null || onMoveToGroupClick != null || onScheduleClick != null || onRefreshMetadataClick != null || onDownloadToPcClick != null) {
                                    Box {
                                        IconButton(
                                            onClick = { showOverflowMenu = true },
                                            modifier = Modifier.size(26.dp),
                                        ) {
                                            Icon(
                                                imageVector = Icons.Default.MoreVert,
                                                contentDescription = stringResource(R.string.more_options),
                                                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f),
                                                modifier = Modifier.size(17.dp),
                                            )
                                        }
                                        DropdownMenu(
                                            expanded = showOverflowMenu,
                                            onDismissRequest = { showOverflowMenu = false },
                                        ) {
                                            if (onMoveToGroupClick != null) {
                                                DropdownMenuItem(
                                                    text = { Text(stringResource(R.string.sniffer_move_to_group)) },
                                                    leadingIcon = { Icon(Icons.Default.Folder, contentDescription = null, modifier = Modifier.size(18.dp)) },
                                                    onClick = {
                                                        showOverflowMenu = false
                                                        onMoveToGroupClick()
                                                    },
                                                )
                                            }
                                            if (onRenameClick != null) {
                                                DropdownMenuItem(
                                                    text = { Text(stringResource(R.string.sniffer_rename_title)) },
                                                    leadingIcon = { Icon(Icons.Default.Edit, contentDescription = null, modifier = Modifier.size(18.dp)) },
                                                    onClick = {
                                                        showOverflowMenu = false
                                                        onRenameClick()
                                                    },
                                                )
                                            }
                                            if (onDownloadToPcClick != null) {
                                                DropdownMenuItem(
                                                    text = { Text(stringResource(R.string.sniffer_download_to_pc)) },
                                                    leadingIcon = {
                                                        Icon(
                                                            Icons.Default.Computer,
                                                            contentDescription = null,
                                                            tint = MaterialTheme.colorScheme.primary,
                                                            modifier = Modifier.size(18.dp),
                                                        )
                                                    },
                                                    onClick = {
                                                        showOverflowMenu = false
                                                        onDownloadToPcClick()
                                                    },
                                                )
                                            }
                                            if (onScheduleClick != null) {
                                                DropdownMenuItem(
                                                    text = { Text(stringResource(R.string.sniffer_schedule_download)) },
                                                    leadingIcon = { Icon(Icons.Default.Schedule, contentDescription = null, modifier = Modifier.size(18.dp)) },
                                                    onClick = {
                                                        showOverflowMenu = false
                                                        onScheduleClick(saveToVault)
                                                    },
                                                )
                                            }
                                            if (onRefreshMetadataClick != null) {
                                                DropdownMenuItem(
                                                    text = { Text(stringResource(R.string.sniffer_refresh_metadata)) },
                                                    leadingIcon = { Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(18.dp)) },
                                                    onClick = {
                                                        showOverflowMenu = false
                                                        onRefreshMetadataClick()
                                                    },
                                                )
                                            }
                                            HorizontalDivider()
                                            DropdownMenuItem(
                                                text = {
                                                    Text(
                                                        stringResource(R.string.delete_history_item),
                                                        color = MaterialTheme.colorScheme.error,
                                                    )
                                                },
                                                leadingIcon = {
                                                    Icon(
                                                        Icons.Default.Delete,
                                                        contentDescription = null,
                                                        tint = MaterialTheme.colorScheme.error,
                                                        modifier = Modifier.size(18.dp),
                                                    )
                                                },
                                                onClick = {
                                                    showOverflowMenu = false
                                                    onDelete()
                                                },
                                            )
                                        }
                                    }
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
                        text = item.effectiveMediaUrl,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    val hasValidSourcePage = item.pageUrl.startsWith("http://", ignoreCase = true) ||
                        item.pageUrl.startsWith("https://", ignoreCase = true)
                    if (!isSelectionMode && hasValidSourcePage) {
                        Spacer(modifier = Modifier.height(2.dp))
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .clickable {
                                    onDismissSheet()
                                    runCatching {
                                        val intent = BrowserActivity.createIntent(context, item.pageUrl)
                                        if (context !is android.app.Activity) {
                                            intent.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
                                        }
                                        context.startActivity(intent)
                                    }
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

            if (!isSelectionMode) {
                // Pemilih Varian Resolusi HLS Master Playlist jika tersedia > 1 varian
                if (item.isHls && item.hlsVariants.size > 1 && onSelectVariant != null) {
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = stringResource(R.string.sniffer_hls_quality_label),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        val bestLabel = item.hlsVariants.firstOrNull()?.label ?: "Best"
                        FilterChip(
                            selected = item.selectedVariantUrl == null,
                            onClick = { onSelectVariant(null) },
                            label = {
                                Text(
                                    text = stringResource(R.string.sniffer_hls_quality_auto, bestLabel),
                                    style = MaterialTheme.typography.labelSmall,
                                )
                            },
                        )
                        item.hlsVariants.forEach { variant ->
                            FilterChip(
                                selected = item.selectedVariantUrl == variant.url,
                                onClick = { onSelectVariant(variant.url) },
                                label = {
                                    Text(
                                        text = variant.label,
                                        style = MaterialTheme.typography.labelSmall,
                                    )
                                },
                            )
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

                // Streaming / Watch Playlist Actions
                val isArchiveItem = isSniffedArchive(item)
                val isStreamableArchive = isArchiveItem && isStreamableSniffedArchive(item)
                if (!isArchiveItem && !item.isSubtitle) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Button(
                            onClick = {
                                onPlaySingleStream()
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
                } else if (isStreamableArchive) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Button(
                            onClick = {
                                if (archiveActionLoading != null) return@Button
                                archiveActionLoading = "stream"
                                cardScope.launch {
                                    when (val result = StreamUrlResolver.resolveSniffedArchiveItem(context, item)) {
                                        is StreamUrlResolver.BatchResolveResult.Success -> {
                                            onPlayResolvedStreamPlaylist(result.sniffedItems)
                                        }
                                        is StreamUrlResolver.BatchResolveResult.Error -> {
                                            Toast.makeText(context, result.message, Toast.LENGTH_LONG).show()
                                        }
                                    }
                                    archiveActionLoading = null
                                }
                            },
                            enabled = archiveActionLoading == null,
                            modifier = Modifier.weight(1.15f),
                            shape = RoundedCornerShape(10.dp),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.secondary,
                            ),
                        ) {
                            if (archiveActionLoading == "stream") {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(14.dp),
                                    strokeWidth = 2.dp,
                                    color = MaterialTheme.colorScheme.onSecondary,
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = stringResource(R.string.sniffer_archive_scanning),
                                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            } else {
                                Icon(
                                    imageVector = Icons.Default.PlayArrow,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp),
                                )
                                Spacer(modifier = Modifier.width(5.dp))
                                Text(
                                    text = stringResource(R.string.sniffer_stream_archive_now),
                                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }

                        OutlinedButton(
                            onClick = {
                                if (archiveActionLoading != null) return@OutlinedButton
                                archiveActionLoading = "queue"
                                cardScope.launch {
                                    when (val result = StreamUrlResolver.resolveSniffedArchiveItem(context, item)) {
                                        is StreamUrlResolver.BatchResolveResult.Success -> {
                                            val beforeCount = StreamPlaylistRepository.size()
                                            StreamPlaylistRepository.addItems(result.sniffedItems)
                                            val addedCount = (StreamPlaylistRepository.size() - beforeCount).coerceAtLeast(0)
                                            val msg = if (addedCount > 0) {
                                                context.getString(R.string.watch_queue_items_added, addedCount)
                                            } else {
                                                context.getString(R.string.watch_queue_all_items_exist)
                                            }
                                            Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                                        }
                                        is StreamUrlResolver.BatchResolveResult.Error -> {
                                            Toast.makeText(context, result.message, Toast.LENGTH_LONG).show()
                                        }
                                    }
                                    archiveActionLoading = null
                                }
                            },
                            enabled = archiveActionLoading == null,
                            modifier = Modifier.weight(0.95f),
                            shape = RoundedCornerShape(10.dp),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                        ) {
                            if (archiveActionLoading == "queue") {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(14.dp),
                                    strokeWidth = 2.dp,
                                    color = MaterialTheme.colorScheme.primary,
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = stringResource(R.string.sniffer_archive_scanning),
                                    style = MaterialTheme.typography.labelMedium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            } else {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Filled.PlaylistAdd,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp),
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                Spacer(modifier = Modifier.width(5.dp))
                                Text(
                                    text = stringResource(R.string.sniffer_add_to_queue),
                                    style = MaterialTheme.typography.labelMedium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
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
}

@Composable
private fun SnifferBatchActionBar(
    selectedItems: List<SniffedMediaItem>,
    saveToVault: Boolean,
    onSaveToVaultChange: (Boolean) -> Unit,
    onPlaySelected: (() -> Unit)? = null,
    onGroupSelected: (() -> Unit)? = null,
    onDownloadSelected: () -> Unit,
    onQueueSelected: () -> Unit,
    onScheduleSelected: (() -> Unit)?,
    onCopySelectedUrls: () -> Unit,
    onDeleteSelected: () -> Unit,
) {
    val count = selectedItems.size
    val streamableCount = selectedItems.count { !isSniffedArchive(it) }
    val hasStreamable = streamableCount > 0

    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        tonalElevation = 4.dp,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Default.Lock,
                        contentDescription = null,
                        modifier = Modifier.size(15.dp),
                        tint = if (saveToVault) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = stringResource(R.string.sniffer_save_to_vault),
                        style = MaterialTheme.typography.labelMedium,
                    )
                }
                Switch(
                    checked = saveToVault,
                    onCheckedChange = onSaveToVaultChange,
                    modifier = Modifier.size(width = 40.dp, height = 22.dp),
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (hasStreamable && onPlaySelected != null) {
                    Button(
                        onClick = onPlaySelected,
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(10.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.secondary,
                            contentColor = MaterialTheme.colorScheme.onSecondary,
                        ),
                    ) {
                        Icon(Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = stringResource(R.string.sniffer_play_selected, streamableCount),
                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                            maxLines = 1,
                        )
                    }
                }

                Button(
                    onClick = onDownloadSelected,
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(10.dp),
                ) {
                    Icon(Icons.Default.Download, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        text = stringResource(R.string.sniffer_download_selected, count),
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                        maxLines = 1,
                    )
                }
            }

            if (hasStreamable || onGroupSelected != null) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (hasStreamable) {
                        OutlinedButton(
                            onClick = onQueueSelected,
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(10.dp),
                        ) {
                            Icon(Icons.AutoMirrored.Filled.PlaylistAdd, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(
                                text = stringResource(R.string.sniffer_queue_selected, streamableCount),
                                style = MaterialTheme.typography.labelMedium,
                                maxLines = 1,
                            )
                        }
                    }

                    if (onGroupSelected != null) {
                        OutlinedButton(
                            onClick = onGroupSelected,
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(10.dp),
                        ) {
                            Icon(Icons.Default.Folder, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(
                                text = stringResource(R.string.sniffer_group_selected, count),
                                style = MaterialTheme.typography.labelMedium,
                                maxLines = 1,
                            )
                        }
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (onScheduleSelected != null) {
                    OutlinedButton(
                        onClick = onScheduleSelected,
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(10.dp),
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
                    ) {
                        Icon(Icons.Default.Schedule, contentDescription = null, modifier = Modifier.size(15.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = stringResource(R.string.sniffer_schedule_download),
                            style = MaterialTheme.typography.labelSmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }

                OutlinedButton(
                    onClick = onCopySelectedUrls,
                    shape = RoundedCornerShape(10.dp),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                ) {
                    Icon(Icons.Default.ContentCopy, contentDescription = null, modifier = Modifier.size(15.dp))
                }

                OutlinedButton(
                    onClick = onDeleteSelected,
                    shape = RoundedCornerShape(10.dp),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                    colors = ButtonDefaults.outlinedButtonColors(
                        contentColor = MaterialTheme.colorScheme.error,
                    ),
                ) {
                    Icon(Icons.Default.Delete, contentDescription = stringResource(R.string.sniffer_delete_selected, count), modifier = Modifier.size(15.dp))
                }
            }
        }
    }
}

@Composable
private fun RenameSnifferItemDialog(
    initialTitle: String,
    onConfirm: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    var text by remember(initialTitle) { mutableStateOf(initialTitle) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = stringResource(R.string.sniffer_rename_title),
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
            )
        },
        text = {
            OutlinedTextField(
                value = text,
                onValueChange = { text = it },
                label = { Text(stringResource(R.string.sniffer_rename_label)) },
                singleLine = true,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth(),
            )
        },
        confirmButton = {
            Button(
                onClick = {
                    val clean = text.trim()
                    if (clean.isNotEmpty()) {
                        onConfirm(clean)
                    }
                },
                enabled = text.trim().isNotEmpty(),
                shape = RoundedCornerShape(10.dp),
            ) {
                Text(stringResource(R.string.sniffer_rename_save))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.cancel))
            }
        },
    )
}
