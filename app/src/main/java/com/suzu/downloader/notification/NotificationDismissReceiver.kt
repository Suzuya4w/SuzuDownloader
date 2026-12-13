package com.suzu.downloader.notification

import android.app.NotificationManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.suzu.downloader.data.preferences.UserPreferencesRepository
import com.suzu.downloader.service.PlaybackService

/**
 * BroadcastReceiver yang terpanggil ketika pengguna melakukan swipe/hapus
 * pada notifikasi anak (ACTIVE / COMPLETED) atau menekan tombol "Jangan Ingatkan"
 * pada notifikasi peringatan pengoptimalan baterai.
 */
class NotificationDismissReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == PlaybackService.ACTION_DISMISS_BATTERY_WARNING) {
            UserPreferencesRepository.saveBatteryScreenOffNotifDismissedSync(context, true)
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
            nm?.cancel(PlaybackService.BATTERY_WARNING_NOTIFICATION_ID)
            return
        }
        DownloadNotificationManager.checkAndCleanSummaryIfEmpty(context)
    }
}
