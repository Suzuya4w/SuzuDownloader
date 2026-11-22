package com.suzu.downloader.notification

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.RemoteInput
import com.suzu.downloader.R
import com.suzu.downloader.orchestrator.QueueOrchestrator
import com.suzu.downloader.ui.util.LocaleHelper
import com.suzu.downloader.util.UrlExtractor
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * BroadcastReceiver untuk menangani input Direct Reply dari Notifikasi Induk (Standby).
 * Pengguna dapat menempelkan satu atau kumpulan banyak tautan (Batch) langsung dari panel notifikasi Android.
 */
class DirectReplyReceiver : BroadcastReceiver() {

    companion object {
        const val ACTION_DOWNLOAD_VIDEO = "com.suzu.downloader.notification.ACTION_DOWNLOAD_VIDEO"
        const val ACTION_DOWNLOAD_AUDIO = "com.suzu.downloader.notification.ACTION_DOWNLOAD_AUDIO"
        const val EXTRA_AUDIO_ONLY = "extra_audio_only"
    }

    override fun onReceive(context: Context, intent: Intent) {
        val remoteInput = RemoteInput.getResultsFromIntent(intent)
        val rawInput = remoteInput?.getCharSequence(DownloadNotificationManager.KEY_REPLY_URL)?.toString()
            ?: intent.getStringExtra(DownloadNotificationManager.KEY_REPLY_URL)

        val trimmed = rawInput?.trim().orEmpty()
        val isAudioOnly = intent.getBooleanExtra(EXTRA_AUDIO_ONLY, false) ||
                intent.action == ACTION_DOWNLOAD_AUDIO

        val extractedUrls = UrlExtractor.extractUrls(trimmed)

        if (extractedUrls.isNotEmpty()) {
            val localizedContext = LocaleHelper.getLocalizedContext(context)
            val pendingResult = goAsync()

            CoroutineScope(Dispatchers.IO).launch {
                try {
                    QueueOrchestrator.enqueueBatch(
                        context = context,
                        urls = extractedUrls,
                        isAudioOnly = isAudioOnly,
                    )
                    withContext(Dispatchers.Main) {
                        val toastMsg = if (extractedUrls.size > 1) {
                            localizedContext.getString(R.string.batch_download_enqueued, extractedUrls.size)
                        } else if (isAudioOnly) {
                            localizedContext.getString(R.string.status_extracting_audio)
                        } else {
                            localizedContext.getString(R.string.processing_download)
                        }
                        Toast.makeText(context, toastMsg, Toast.LENGTH_SHORT).show()
                    }
                } finally {
                    pendingResult.finish()
                }
            }
        } else {
            val localizedContext = LocaleHelper.getLocalizedContext(context)
            Toast.makeText(context, localizedContext.getString(R.string.link_not_found), Toast.LENGTH_SHORT).show()
        }

        // Perbarui Notifikasi Induk agar status input pada sistem OS Android kembali normal
        try {
            val standbyNotification = DownloadNotificationManager.buildStandbyNotification(context)
            NotificationManagerCompat.from(context).notify(
                DownloadNotificationManager.STANDBY_NOTIFICATION_ID,
                standbyNotification
            )
        } catch (_: SecurityException) {
            // Android 13+ permission check jika belum diberikan
        }
    }
}
