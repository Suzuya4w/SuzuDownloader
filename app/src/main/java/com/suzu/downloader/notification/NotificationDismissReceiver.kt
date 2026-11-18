package com.suzu.downloader.notification

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/**
 * BroadcastReceiver yang terpanggil ketika pengguna melakukan swipe/hapus
 * pada notifikasi anak (ACTIVE / COMPLETED).
 * Berfungsi membersihkan Notifikasi Summary (Induk Grup) jika sudah tidak ada lagi
 * notifikasi anak yang tersisa di panel notifikasi, mencegah munculnya "Notifikasi Hantu".
 */
class NotificationDismissReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        DownloadNotificationManager.checkAndCleanSummaryIfEmpty(context)
    }
}
