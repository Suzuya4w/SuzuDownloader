package com.suzu.downloader.ui.components

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Headphones
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.suzu.downloader.R

/**
 * Dialog peringatan singkat ketika pengguna memicu "Kenali Lagu" saat earphone/TWS/Bluetooth
 * terhubung, dengan opsi "Tetap Lanjutkan" untuk kasus speaker Bluetooth eksternal.
 */
@Composable
fun MusicSearchHeadsetWarningDialog(
    onDismiss: () -> Unit,
    onContinueAnyway: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = {
            Icon(
                imageVector = Icons.Default.Headphones,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
            )
        },
        title = {
            Text(text = stringResource(R.string.music_search_headset_title))
        },
        text = {
            Text(text = stringResource(R.string.music_search_headset_warning))
        },
        confirmButton = {
            TextButton(onClick = onContinueAnyway) {
                Text(text = stringResource(R.string.music_search_headset_continue))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(text = stringResource(R.string.close))
            }
        },
    )
}
