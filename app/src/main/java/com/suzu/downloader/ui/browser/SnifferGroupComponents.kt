package com.suzu.downloader.ui.browser

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.FormatListBulleted
import androidx.compose.material.icons.automirrored.filled.MergeType
import androidx.compose.material.icons.automirrored.filled.PlaylistAdd
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.FolderSpecial
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.material.icons.filled.VideoLibrary
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.suzu.downloader.R
import com.suzu.downloader.sniffer.SniffedMediaItem
import com.suzu.downloader.sniffer.SnifferGroupMode
import com.suzu.downloader.sniffer.SnifferMediaGroup
import com.suzu.downloader.sniffer.SnifferMediaGrouper
import kotlin.math.roundToInt

internal sealed interface SnifferDropAction {
    data class AssignGroup(val groupTitle: String) : SnifferDropAction
    data object CreateNewGroup : SnifferDropAction
    data object ResetToAuto : SnifferDropAction
}

internal data class SnifferDropTargetEntry(
    val key: String,
    val label: String,
    val action: SnifferDropAction,
    val boundsInRoot: Rect,
    val priority: Int,
)

@Composable
internal fun SnifferGroupModeBar(
    selectedMode: SnifferGroupMode,
    onSelectMode: (SnifferGroupMode) -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val options = listOf(
            Triple(SnifferGroupMode.SERIES, R.string.sniffer_group_mode_series, Icons.Default.VideoLibrary),
            Triple(SnifferGroupMode.SOURCE, R.string.sniffer_group_mode_source, Icons.Default.Language),
            Triple(SnifferGroupMode.FLAT, R.string.sniffer_group_mode_flat, Icons.AutoMirrored.Filled.FormatListBulleted),
        )
        options.forEach { (mode, labelRes, icon) ->
            FilterChip(
                selected = selectedMode == mode,
                onClick = { onSelectMode(mode) },
                leadingIcon = {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        modifier = Modifier.size(15.dp),
                    )
                },
                label = {
                    Text(
                        text = stringResource(labelRes),
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontWeight = if (selectedMode == mode) FontWeight.Bold else FontWeight.Medium,
                        ),
                    )
                },
            )
        }
    }
}

@Composable
internal fun SnifferGroupDropZoneBar(
    visible: Boolean,
    draggedItem: SniffedMediaItem?,
    sourceGroupKey: String?,
    availableGroupTitles: List<String>,
    hoveredTargetKey: String?,
    onRegisterDropTarget: (key: String, entry: SnifferDropTargetEntry) -> Unit,
    onUnregisterDropTarget: (key: String) -> Unit,
    modifier: Modifier = Modifier,
) {
    AnimatedVisibility(
        visible = visible && draggedItem != null,
        enter = fadeIn() + expandVertically(animationSpec = spring(stiffness = Spring.StiffnessMedium)),
        exit = fadeOut() + shrinkVertically(animationSpec = spring(stiffness = Spring.StiffnessMedium)),
        modifier = modifier.fillMaxWidth(),
    ) {
        Surface(
            shape = RoundedCornerShape(14.dp),
            color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f),
            border = BorderStroke(1.2.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)),
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 8.dp),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 10.dp),
            ) {
                Text(
                    text = stringResource(R.string.sniffer_drop_zone_hint),
                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                    color = MaterialTheme.colorScheme.primary,
                )
                Spacer(modifier = Modifier.height(8.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    val newGroupKey = "drop_chip_new_group"
                    val newGroupLabel = stringResource(R.string.sniffer_drop_new_group)
                    SnifferDropTargetChip(
                        targetKey = newGroupKey,
                        label = newGroupLabel,
                        icon = Icons.Default.Add,
                        isHovered = hoveredTargetKey == newGroupKey,
                        isAccent = true,
                        action = SnifferDropAction.CreateNewGroup,
                        onRegister = onRegisterDropTarget,
                        onUnregister = onUnregisterDropTarget,
                    )

                    if (!draggedItem?.customGroup.isNullOrBlank()) {
                        val resetKey = "drop_chip_reset_auto"
                        val resetLabel = stringResource(R.string.sniffer_drop_reset_auto)
                        SnifferDropTargetChip(
                            targetKey = resetKey,
                            label = resetLabel,
                            icon = Icons.Default.AutoAwesome,
                            isHovered = hoveredTargetKey == resetKey,
                            isAccent = false,
                            action = SnifferDropAction.ResetToAuto,
                            onRegister = onRegisterDropTarget,
                            onUnregister = onUnregisterDropTarget,
                        )
                    }

                    availableGroupTitles.forEach { title ->
                        val normKey = SnifferMediaGrouper.normalizeGroupKey(title)
                        val isSameAsSource = sourceGroupKey != null &&
                            (sourceGroupKey == "custom:$normKey" || sourceGroupKey == "series:$normKey" || sourceGroupKey == "source:$normKey")
                        if (!isSameAsSource) {
                            val chipKey = "drop_chip_$normKey"
                            SnifferDropTargetChip(
                                targetKey = chipKey,
                                label = title,
                                icon = Icons.Default.Folder,
                                isHovered = hoveredTargetKey == chipKey,
                                isAccent = false,
                                action = SnifferDropAction.AssignGroup(title),
                                onRegister = onRegisterDropTarget,
                                onUnregister = onUnregisterDropTarget,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SnifferDropTargetChip(
    targetKey: String,
    label: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    isHovered: Boolean,
    isAccent: Boolean,
    action: SnifferDropAction,
    onRegister: (key: String, entry: SnifferDropTargetEntry) -> Unit,
    onUnregister: (key: String) -> Unit,
) {
    DisposableEffect(targetKey) {
        onDispose { onUnregister(targetKey) }
    }

    val scale by animateFloatAsState(
        targetValue = if (isHovered) 1.09f else 1f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessMedium,
        ),
        label = "drop_chip_scale",
    )
    val bgColor by animateColorAsState(
        targetValue = when {
            isHovered -> MaterialTheme.colorScheme.primary
            isAccent -> MaterialTheme.colorScheme.secondaryContainer
            else -> MaterialTheme.colorScheme.surface
        },
        label = "drop_chip_bg",
    )
    val contentColor by animateColorAsState(
        targetValue = when {
            isHovered -> MaterialTheme.colorScheme.onPrimary
            isAccent -> MaterialTheme.colorScheme.onSecondaryContainer
            else -> MaterialTheme.colorScheme.onSurface
        },
        label = "drop_chip_fg",
    )

    Surface(
        shape = RoundedCornerShape(10.dp),
        color = bgColor,
        border = BorderStroke(
            width = if (isHovered) 2.dp else 1.dp,
            color = if (isHovered) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
        ),
        shadowElevation = if (isHovered) 6.dp else 0.dp,
        modifier = Modifier
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .onGloballyPositioned { coords ->
                onRegister(
                    targetKey,
                    SnifferDropTargetEntry(
                        key = targetKey,
                        label = label,
                        action = action,
                        boundsInRoot = coords.boundsInRoot(),
                        priority = 2,
                    ),
                )
            },
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = contentColor,
                modifier = Modifier.size(14.dp),
            )
            Spacer(modifier = Modifier.width(5.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                color = contentColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.widthIn(max = 150.dp),
            )
        }
    }
}

@Composable
internal fun SnifferGroupHeaderRow(
    group: SnifferMediaGroup,
    isExpanded: Boolean,
    isSelectionMode: Boolean,
    isDraggingAnyItem: Boolean,
    isDropHovered: Boolean,
    canAcceptDrop: Boolean,
    hasOtherGroupsToMerge: Boolean,
    onToggleExpand: () -> Unit,
    onPlayGroup: (() -> Unit)?,
    onAddGroupToQueue: (() -> Unit)?,
    onDownloadGroup: (() -> Unit)?,
    onRenameGroup: (() -> Unit)?,
    onMergeGroup: (() -> Unit)?,
    onResetGroupToAuto: (() -> Unit)?,
    onRegisterHeaderDropTarget: (key: String, entry: SnifferDropTargetEntry) -> Unit,
    onUnregisterHeaderDropTarget: (key: String) -> Unit,
    modifier: Modifier = Modifier,
    canMoveGroupUp: Boolean = false,
    canMoveGroupDown: Boolean = false,
    onMoveGroupUp: (() -> Unit)? = null,
    onMoveGroupDown: (() -> Unit)? = null,
    onDeleteGroup: (() -> Unit)? = null,
) {
    val dropKey = "drop_header_${group.key}"
    var showMenu by remember { mutableStateOf(false) }
    var latestBoundsInRoot by remember { mutableStateOf<Rect?>(null) }

    LaunchedEffect(dropKey, canAcceptDrop, latestBoundsInRoot, group.title, group.isFallbackOther) {
        val bounds = latestBoundsInRoot
        if (canAcceptDrop && !group.isFallbackOther && bounds != null) {
            onRegisterHeaderDropTarget(
                dropKey,
                SnifferDropTargetEntry(
                    key = dropKey,
                    label = group.title,
                    action = SnifferDropAction.AssignGroup(group.title),
                    boundsInRoot = bounds,
                    priority = 1,
                ),
            )
        } else {
            onUnregisterHeaderDropTarget(dropKey)
        }
    }

    DisposableEffect(dropKey) {
        onDispose { onUnregisterHeaderDropTarget(dropKey) }
    }

    val chevronRotation by animateFloatAsState(
        targetValue = if (isExpanded) 0f else -90f,
        animationSpec = spring(stiffness = Spring.StiffnessMedium),
        label = "group_chevron_rot",
    )
    val headerScale by animateFloatAsState(
        targetValue = if (isDropHovered) 1.025f else 1f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessMedium,
        ),
        label = "group_header_scale",
    )
    val containerColor by animateColorAsState(
        targetValue = when {
            isDropHovered -> MaterialTheme.colorScheme.primaryContainer
            isDraggingAnyItem && canAcceptDrop -> MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.55f)
            group.isCustom -> MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.34f)
            else -> MaterialTheme.colorScheme.surfaceContainerHigh
        },
        label = "group_header_bg",
    )
    val borderColor by animateColorAsState(
        targetValue = when {
            isDropHovered -> MaterialTheme.colorScheme.primary
            isDraggingAnyItem && canAcceptDrop -> MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)
            else -> MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)
        },
        label = "group_header_border",
    )

    val streamableCount = remember(group.items) { group.items.count { !isSniffedArchive(it) } }
    val hasCustomMembers = remember(group.items) { group.items.any { !it.customGroup.isNullOrBlank() } }

    Surface(
        shape = RoundedCornerShape(14.dp),
        color = containerColor,
        border = BorderStroke(if (isDropHovered) 2.dp else 1.dp, borderColor),
        tonalElevation = if (isDropHovered) 4.dp else 1.dp,
        modifier = modifier
            .fillMaxWidth()
            .graphicsLayer {
                scaleX = headerScale
                scaleY = headerScale
            }
            .onGloballyPositioned { coords ->
                latestBoundsInRoot = coords.boundsInRoot()
            }
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onToggleExpand),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier = Modifier
                        .size(30.dp)
                        .clip(CircleShape)
                        .background(
                            if (group.isCustom) {
                                MaterialTheme.colorScheme.primary.copy(alpha = 0.16f)
                            } else {
                                MaterialTheme.colorScheme.secondary.copy(alpha = 0.14f)
                            }
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = if (group.isCustom) Icons.Default.FolderSpecial else Icons.Default.Folder,
                        contentDescription = null,
                        tint = if (group.isCustom) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.secondary,
                        modifier = Modifier.size(16.dp),
                    )
                }
                Spacer(modifier = Modifier.width(10.dp))
                Text(
                    text = group.title,
                    style = MaterialTheme.typography.titleSmall.copy(
                        fontWeight = FontWeight.Bold,
                        lineHeight = 19.sp,
                    ),
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .weight(1f)
                        .padding(end = 10.dp),
                )
                Icon(
                    imageVector = Icons.Default.ExpandMore,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier
                        .size(20.dp)
                        .rotate(chevronRotation),
                )
            }

            Spacer(modifier = Modifier.height(8.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier
                        .weight(1f)
                        .padding(start = 2.dp, end = 12.dp),
                ) {
                    Surface(
                        shape = RoundedCornerShape(6.dp),
                        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.65f),
                    ) {
                        Text(
                            text = stringResource(R.string.sniffer_group_item_count, group.items.size),
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Medium),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                        )
                    }
                    if (group.isCustom) {
                        Surface(
                            shape = RoundedCornerShape(6.dp),
                            color = MaterialTheme.colorScheme.primary.copy(alpha = 0.14f),
                        ) {
                            Text(
                                text = stringResource(R.string.sniffer_group_custom_badge),
                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp, fontWeight = FontWeight.Bold),
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp),
                            )
                        }
                    }
                }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (!isSelectionMode && (onMoveGroupUp != null || onMoveGroupDown != null)) {
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = MaterialTheme.colorScheme.surface.copy(alpha = 0.65f),
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                IconButton(
                                    onClick = { onMoveGroupUp?.invoke() },
                                    enabled = canMoveGroupUp && onMoveGroupUp != null,
                                    modifier = Modifier.size(30.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.KeyboardArrowUp,
                                        contentDescription = stringResource(R.string.watch_queue_move_group_up),
                                        tint = if (canMoveGroupUp && onMoveGroupUp != null) {
                                            MaterialTheme.colorScheme.primary
                                        } else {
                                            MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.28f)
                                        },
                                        modifier = Modifier.size(18.dp),
                                    )
                                }
                                IconButton(
                                    onClick = { onMoveGroupDown?.invoke() },
                                    enabled = canMoveGroupDown && onMoveGroupDown != null,
                                    modifier = Modifier.size(30.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.KeyboardArrowDown,
                                        contentDescription = stringResource(R.string.watch_queue_move_group_down),
                                        tint = if (canMoveGroupDown && onMoveGroupDown != null) {
                                            MaterialTheme.colorScheme.primary
                                        } else {
                                            MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.28f)
                                        },
                                        modifier = Modifier.size(18.dp),
                                    )
                                }
                            }
                        }
                        Spacer(modifier = Modifier.width(6.dp))
                    }

                    if (!isSelectionMode && streamableCount > 0 && onPlayGroup != null) {
                        Button(
                            onClick = onPlayGroup,
                            shape = RoundedCornerShape(10.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.primary,
                                contentColor = MaterialTheme.colorScheme.onPrimary,
                            ),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                            modifier = Modifier.height(32.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Default.PlayArrow,
                                contentDescription = null,
                                modifier = Modifier.size(15.dp),
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(
                                text = stringResource(R.string.sniffer_group_play_now),
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                            )
                        }
                    }

                    if (!isSelectionMode && (onRenameGroup != null || onAddGroupToQueue != null || onDownloadGroup != null || onDeleteGroup != null)) {
                        Spacer(modifier = Modifier.width(4.dp))
                        Box {
                            IconButton(
                                onClick = { showMenu = true },
                                modifier = Modifier.size(32.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Default.MoreVert,
                                    contentDescription = stringResource(R.string.more_options),
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                            DropdownMenu(
                                expanded = showMenu,
                                onDismissRequest = { showMenu = false },
                            ) {
                                if (streamableCount > 0 && onPlayGroup != null) {
                                    DropdownMenuItem(
                                        text = { Text(stringResource(R.string.sniffer_group_play_action)) },
                                        leadingIcon = { Icon(Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp)) },
                                        onClick = {
                                            showMenu = false
                                            onPlayGroup()
                                        },
                                    )
                                }
                                if (streamableCount > 0 && onAddGroupToQueue != null) {
                                    DropdownMenuItem(
                                        text = { Text(stringResource(R.string.sniffer_group_add_queue_action)) },
                                        leadingIcon = { Icon(Icons.AutoMirrored.Filled.PlaylistAdd, contentDescription = null, modifier = Modifier.size(18.dp)) },
                                        onClick = {
                                            showMenu = false
                                            onAddGroupToQueue()
                                        },
                                    )
                                }
                                if (onDownloadGroup != null) {
                                    DropdownMenuItem(
                                        text = { Text(stringResource(R.string.sniffer_group_download_action, group.items.size)) },
                                        leadingIcon = { Icon(Icons.Default.Download, contentDescription = null, modifier = Modifier.size(18.dp)) },
                                        onClick = {
                                            showMenu = false
                                            onDownloadGroup()
                                        },
                                    )
                                }
                                if (onRenameGroup != null || (hasOtherGroupsToMerge && onMergeGroup != null) || (hasCustomMembers && onResetGroupToAuto != null)) {
                                    HorizontalDivider()
                                }
                                if (onRenameGroup != null) {
                                    DropdownMenuItem(
                                        text = { Text(stringResource(R.string.sniffer_group_rename_action)) },
                                        leadingIcon = { Icon(Icons.Default.Edit, contentDescription = null, modifier = Modifier.size(18.dp)) },
                                        onClick = {
                                            showMenu = false
                                            onRenameGroup()
                                        },
                                    )
                                }
                                if (hasOtherGroupsToMerge && onMergeGroup != null) {
                                    DropdownMenuItem(
                                        text = { Text(stringResource(R.string.sniffer_group_merge_action)) },
                                        leadingIcon = { Icon(Icons.AutoMirrored.Filled.MergeType, contentDescription = null, modifier = Modifier.size(18.dp)) },
                                        onClick = {
                                            showMenu = false
                                            onMergeGroup()
                                        },
                                    )
                                }
                                if (hasCustomMembers && onResetGroupToAuto != null) {
                                    DropdownMenuItem(
                                        text = { Text(stringResource(R.string.sniffer_group_reset_auto)) },
                                        leadingIcon = { Icon(Icons.Default.RestartAlt, contentDescription = null, modifier = Modifier.size(18.dp)) },
                                        onClick = {
                                            showMenu = false
                                            onResetGroupToAuto()
                                        },
                                    )
                                }
                                if (onDeleteGroup != null) {
                                    HorizontalDivider()
                                    DropdownMenuItem(
                                        text = {
                                            Text(
                                                text = stringResource(R.string.watch_queue_delete_group, group.items.size),
                                                color = MaterialTheme.colorScheme.error,
                                            )
                                        },
                                        leadingIcon = {
                                            Icon(
                                                imageVector = Icons.Default.Delete,
                                                contentDescription = null,
                                                tint = MaterialTheme.colorScheme.error,
                                                modifier = Modifier.size(18.dp),
                                            )
                                        },
                                        onClick = {
                                            showMenu = false
                                            onDeleteGroup()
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

@Composable
internal fun SnifferFloatingDragGhost(
    item: SniffedMediaItem,
    pointerInRoot: Offset,
    sheetRootInRoot: Offset,
    hoveredTargetLabel: String?,
) {
    val localX = (pointerInRoot.x - sheetRootInRoot.x).roundToInt()
    val localY = (pointerInRoot.y - sheetRootInRoot.y).roundToInt()

    Surface(
        shape = RoundedCornerShape(14.dp),
        color = if (hoveredTargetLabel != null) {
            MaterialTheme.colorScheme.primary
        } else {
            MaterialTheme.colorScheme.inverseSurface
        },
        shadowElevation = 10.dp,
        modifier = Modifier
            .offset { IntOffset(x = (localX - 110).coerceAtLeast(12), y = (localY - 96).coerceAtLeast(8)) }
            .widthIn(max = 260.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
        ) {
            Icon(
                imageVector = Icons.Default.Folder,
                contentDescription = null,
                tint = if (hoveredTargetLabel != null) {
                    MaterialTheme.colorScheme.onPrimary
                } else {
                    MaterialTheme.colorScheme.inverseOnSurface
                },
                modifier = Modifier.size(16.dp),
            )
            Spacer(modifier = Modifier.width(6.dp))
            Column {
                Text(
                    text = item.title,
                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                    color = if (hoveredTargetLabel != null) {
                        MaterialTheme.colorScheme.onPrimary
                    } else {
                        MaterialTheme.colorScheme.inverseOnSurface
                    },
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (!hoveredTargetLabel.isNullOrBlank()) {
                    Text(
                        text = "→ $hoveredTargetLabel",
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                        color = MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.9f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

@Composable
internal fun AssignSnifferGroupDialog(
    targetCount: Int,
    existingGroups: List<String>,
    hasCustomAssigned: Boolean,
    focusNewGroupOnly: Boolean = false,
    onSelectGroup: (String) -> Unit,
    onResetToAuto: (() -> Unit)? = null,
    onDismiss: () -> Unit,
) {
    var newGroupName by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = stringResource(R.string.sniffer_group_dialog_title),
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
            )
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = stringResource(R.string.sniffer_group_dialog_subtitle, targetCount),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )

                if (!focusNewGroupOnly && existingGroups.isNotEmpty()) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 220.dp)
                            .verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        existingGroups.forEach { groupName ->
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .clickable { onSelectGroup(groupName) },
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Folder,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(18.dp),
                                    )
                                    Spacer(modifier = Modifier.width(10.dp))
                                    Text(
                                        text = groupName,
                                        style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                        }
                    }
                    HorizontalDivider(modifier = Modifier.padding(vertical = 2.dp))
                }

                OutlinedTextField(
                    value = newGroupName,
                    onValueChange = { newGroupName = it },
                    label = { Text(stringResource(R.string.sniffer_group_new_name_label)) },
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth(),
                )

                if (hasCustomAssigned && onResetToAuto != null) {
                    TextButton(
                        onClick = onResetToAuto,
                        contentPadding = PaddingValues(horizontal = 4.dp, vertical = 2.dp),
                    ) {
                        Icon(Icons.Default.RestartAlt, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(stringResource(R.string.sniffer_group_reset_auto))
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val clean = newGroupName.trim()
                    if (clean.isNotEmpty()) onSelectGroup(clean)
                },
                enabled = newGroupName.trim().isNotEmpty(),
                shape = RoundedCornerShape(10.dp),
            ) {
                Text(stringResource(R.string.sniffer_group_create_and_move))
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
internal fun RenameSnifferGroupDialog(
    initialGroupName: String,
    onConfirm: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    var text by remember(initialGroupName) { mutableStateOf(initialGroupName) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = stringResource(R.string.sniffer_group_rename_title),
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
            )
        },
        text = {
            OutlinedTextField(
                value = text,
                onValueChange = { text = it },
                label = { Text(stringResource(R.string.sniffer_group_rename_label)) },
                singleLine = true,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth(),
            )
        },
        confirmButton = {
            Button(
                onClick = {
                    val clean = text.trim()
                    if (clean.isNotEmpty()) onConfirm(clean)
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

@Composable
internal fun MergeSnifferGroupDialog(
    sourceGroupTitle: String,
    targetGroupTitles: List<String>,
    onConfirmMerge: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = stringResource(R.string.sniffer_group_merge_title, sourceGroupTitle),
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
            )
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 260.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                targetGroupTitles.forEach { target ->
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .clickable { onConfirmMerge(target) },
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.MergeType,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(modifier = Modifier.width(10.dp))
                            Text(
                                text = target,
                                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.cancel))
            }
        },
    )
}
