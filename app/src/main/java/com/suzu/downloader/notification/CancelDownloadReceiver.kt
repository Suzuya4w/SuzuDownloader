package com.suzu.downloader.notification

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.core.app.NotificationManagerCompat
import com.suzu.downloader.R
import com.suzu.downloader.ui.util.LocaleHelper
import com.suzu.downloader.worker.DownloadWorkManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.util.UUID

/**
 * BroadcastReceiver untuk menangani tombol [ ⏹️ Batal ] pada Notifikasi Anak (ACTIVE).
 */
class CancelDownloadReceiver : BroadcastReceiver() {

    companion object {
        const val ACTION_CANCEL_DOWNLOAD = "com.suzu.downloader.ACTION_CANCEL_DOWNLOAD"
        const val EXTRA_WORK_ID = "extra_work_id"
        const val EXTRA_NOTIFICATION_ID = "extra_notification_id"
    }

    override fun onReceive(context: Context, intent: Intent) {
        val workIdStr = intent.getStringExtra(EXTRA_WORK_ID)
        val notificationId = intent.getIntExtra(EXTRA_NOTIFICATION_ID, -1)

        if (notificationId != -1) {
            NotificationManagerCompat.from(context).cancel(notificationId)
        }

        if (!workIdStr.isNullOrBlank()) {
            val pendingResult = goAsync()
            CoroutineScope(Dispatchers.IO).launch {
                try {
                    com.suzu.downloader.orchestrator.QueueOrchestrator.cancelByWorkId(context, workIdStr)
                } catch (_: Exception) {
                    try {
                        val workId = UUID.fromString(workIdStr)
                        DownloadWorkManager.cancelDownload(context, workId)
                    } catch (_: Exception) {}
                } finally {
                    pendingResult.finish()
                }
            }
        }

        val localizedContext = LocaleHelper.getLocalizedContext(context)
        Toast.makeText(context, localizedContext.getString(R.string.download_cancelled), Toast.LENGTH_SHORT).show()
    }
}
