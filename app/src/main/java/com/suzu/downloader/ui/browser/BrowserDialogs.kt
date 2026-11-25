package com.suzu.downloader.ui.browser

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.suzu.downloader.R

@Composable
internal fun SslErrorWarningDialog(
    host: String,
    onProceed: () -> Unit,
    onCancel: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onCancel,
        title = { Text(stringResource(R.string.ssl_error_dialog_title)) },
        text = { Text(stringResource(R.string.ssl_error_dialog_message, host)) },
        confirmButton = {
            TextButton(onClick = onProceed) {
                Text(
                    text = stringResource(R.string.ssl_error_proceed),
                    color = MaterialTheme.colorScheme.error,
                )
            }
        },
        dismissButton = {
            TextButton(onClick = onCancel) {
                Text(stringResource(R.string.cancel))
            }
        },
    )
}
