package com.suzu.downloader.ui.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CalendarToday
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TriStateCheckbox
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.suzu.downloader.R

@Composable
fun DateGroupHeader(
    title: String,
    count: Int,
    modifier: Modifier = Modifier,
    icon: ImageVector = Icons.Default.CalendarToday,
    isSelectionMode: Boolean = false,
    isGroupSelected: Boolean = false,
    isGroupPartial: Boolean = false,
    onToggleGroupSelect: (() -> Unit)? = null,
) {
    val clickableModifier = if (isSelectionMode && onToggleGroupSelect != null) {
        Modifier
            .clip(RoundedCornerShape(8.dp))
            .clickable(onClick = onToggleGroupSelect)
            .padding(vertical = 4.dp, horizontal = 4.dp)
    } else {
        Modifier.padding(top = 16.dp, bottom = 4.dp)
    }

    Row(
        modifier = modifier
            .fillMaxWidth()
            .then(clickableModifier),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (isSelectionMode && onToggleGroupSelect != null) {
                TriStateCheckbox(
                    state = if (isGroupSelected) {
                        ToggleableState.On
                    } else if (isGroupPartial) {
                        ToggleableState.Indeterminate
                    } else {
                        ToggleableState.Off
                    },
                    onClick = onToggleGroupSelect,
                    modifier = Modifier.size(24.dp),
                )
            } else {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(16.dp),
                )
            }
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface,
            )
        }
        Text(
            text = stringResource(R.string.item_count_label, count),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
