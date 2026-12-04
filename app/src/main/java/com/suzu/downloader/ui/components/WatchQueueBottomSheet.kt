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
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.Lightbulb
import androidx.compose.material.icons.filled.Link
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
import androidx.compose.material3.FilledTonalButton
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.layout.ContentScale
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
import com.suzu.downloader.data.repository.StreamPlaylistRepository
import com.suzu.downloader.orchestrator.QueueOrchestrator
import com.suzu.downloader.sniffer.SniffedMediaItem
import com.suzu.downloader.sniffer.StreamUrlResolver
import com.suzu.downloader.ui.browser.BrowserActivity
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

    ModalBottomSheet(
        onDismissRequest = onDismissRequest,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface,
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

            Spacer(modifier = Modifier.height(16.dp))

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
                val canReorder = queuedItems.size > 1
                val haptic = LocalHapticFeedback.current

                LazyColumn(
                    state = listState,
                    userScrollEnabled = draggedItemKey == null,
                    modifier = Modifier
                        .fillMaxWidth()
                        .preventSheetBounceOnScroll { listState.canScrollBackward },
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    itemsIndexed(
                        items = queuedItems,
                        key = { _, item -> item.id },
                    ) { index, item ->
                        val isDragging = draggedItemKey == item.id
                        val isDeleting = item.id in deletingIds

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

                        @Suppress("DEPRECATION")
                        val dismissState = rememberSwipeToDismissBoxState(
                            confirmValueChange = { value ->
                                if (value == SwipeToDismissBoxValue.EndToStart) {
                                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                    StreamPlaylistRepository.removeItem(item.id)
                                    Toast.makeText(context, context.getString(R.string.watch_queue_item_swiped), Toast.LENGTH_SHORT).show()
                                    true
                                } else false
                            },
                            positionalThreshold = { totalDistance -> totalDistance * 0.65f },
                        )

                        val isPastThreshold = dismissState.targetValue == SwipeToDismissBoxValue.EndToStart
                        val isSwiping = isPastThreshold || dismissState.dismissDirection == SwipeToDismissBoxValue.EndToStart

                        // Haptic feedback saat swipe melewati threshold batas hapus
                        LaunchedEffect(isPastThreshold) {
                            if (isPastThreshold) {
                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                            }
                        }

                        // Animasi pegas (Spring Physics Animation) bouncer pada ikon tempat sampah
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

                        // Predictive Back gesture animation (sensasi ketarik / elastis dengan spring physics)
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
                            label = "card_predictive_scale",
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

                        val dragHandleModifier = if (canReorder) {
                            Modifier.pointerInput(item.id) {
                                awaitEachGesture {
                                    val down = awaitFirstDown(requireUnconsumed = false)
                                    down.consume()
                                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                    draggedItemKey = item.id
                                    draggingOffsetY = 0f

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
                                    draggedItemKey = null
                                    draggingOffsetY = 0f
                                }
                            }
                        } else {
                            Modifier
                        }

                        val longPressCardDragModifier = if (canReorder) {
                            Modifier.pointerInput(item.id) {
                                detectDragGesturesAfterLongPress(
                                    onDragStart = {
                                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                        draggedItemKey = item.id
                                        draggingOffsetY = 0f
                                    },
                                    onDragEnd = {
                                        draggedItemKey = null
                                        draggingOffsetY = 0f
                                    },
                                    onDragCancel = {
                                        draggedItemKey = null
                                        draggingOffsetY = 0f
                                    },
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
                                        clip = true
                                        shape = RoundedCornerShape(cardCornerRadius)
                                    }
                                ) {
                                    WatchQueueItemCard(
                                        index = index,
                                        totalCount = queuedItems.size,
                                        item = item,
                                        showDragHandle = canReorder,
                                        dragHandleModifier = dragHandleModifier,
                                        onPlayItem = {
                                            MediaViewerActivity.startPlaylist(context, initialIndex = index)
                                            onDismissRequest()
                                        },
                                        onRemoveItem = {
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
                                        onMoveUp = {
                                            StreamPlaylistRepository.moveUp(index)
                                        },
                                        onMoveDown = {
                                            StreamPlaylistRepository.moveDown(index)
                                        },
                                        onDownloadItem = {
                                            coroutineScope.launch {
                                                try {
                                                    QueueOrchestrator.enqueue(
                                                        context = context,
                                                        url = item.pageUrl.ifBlank { item.url },
                                                        isAudioOnly = !item.isVideo,
                                                        customTitle = item.title,
                                                        directMediaUrl = item.url,
                                                        thumbnailUri = item.thumbnailUri,
                                                        preferredQuality = item.quality,
                                                        headersJson = item.headersJson,
                                                    )
                                                    Toast.makeText(context, context.getString(R.string.sniffer_download_enqueued), Toast.LENGTH_SHORT).show()
                                                } catch (e: Exception) {
                                                    Toast.makeText(
                                                        context,
                                                        context.getString(R.string.error_download_prefix, e.message ?: ""),
                                                        Toast.LENGTH_SHORT,
                                                    ).show()
                                                }
                                            }
                                        },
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
                        text = "Putar",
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
