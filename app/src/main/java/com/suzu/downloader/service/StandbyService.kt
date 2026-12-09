package com.suzu.downloader.service

import android.Manifest
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.suzu.downloader.notification.DownloadNotificationManager

/**
 * Pengelola Notifikasi Siaga (Induk) di status bar Android ketika fitur diaktifkan pada Pengaturan.
 *
 * Menampilkan notifikasi ongoing secara langsung melalui [NotificationManagerCompat] tanpa menjalankan
 * Foreground Service `dataSync` terus-menerus agar tidak menghabiskan kuota 6 jam/24 jam Android 15+
 * yang dibutuhkan oleh `DownloadWorker` dan menjaga jejak RAM tetap nol saat idle.
 */
class StandbyService : Service() {

    companion object {
        const val ACTION_START = "com.suzu.downloader.service.ACTION_START"
        const val ACTION_STOP = "com.suzu.downloader.service.ACTION_STOP"

        fun start(context: Context) {
            val appContext = context.applicationContext
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                ContextCompat.checkSelfPermission(appContext, Manifest.permission.POST_NOTIFICATIONS) !=
                PackageManager.PERMISSION_GRANTED
            ) {
                return
            }
            try {
                // Pastikan service legacy (jika masih berjalan dari versi lama) dihentikan agar tidak memakan kuota dataSync
                appContext.stopService(Intent(appContext, StandbyService::class.java))
            } catch (_: Exception) {
            }
            try {
                val notification = DownloadNotificationManager.buildStandbyNotification(appContext)
                NotificationManagerCompat.from(appContext).notify(
                    DownloadNotificationManager.STANDBY_NOTIFICATION_ID,
                    notification,
                )
            } catch (_: SecurityException) {
            } catch (_: Exception) {
            }
        }

        fun stop(context: Context) {
            val appContext = context.applicationContext
            try {
                appContext.stopService(Intent(appContext, StandbyService::class.java))
            } catch (_: Exception) {
            }
            DownloadNotificationManager.cancelNotification(
                appContext,
                DownloadNotificationManager.STANDBY_NOTIFICATION_ID,
            )
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopStandbyForeground(removeNotification = true)
            return START_NOT_STICKY
        }

        // Jika service pernah dipicu lewat startForegroundService (kompatibilitas upgrade),
        // penuhi kontrak startForeground lalu langsung lepas foreground & pertahankan notifikasi.
        val notification = DownloadNotificationManager.buildStandbyNotification(this)
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(
                    DownloadNotificationManager.STANDBY_NOTIFICATION_ID,
                    notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC,
                )
            } else {
                startForeground(
                    DownloadNotificationManager.STANDBY_NOTIFICATION_ID,
                    notification,
                )
            }
        } catch (_: Exception) {
        }
        stopStandbyForeground(removeNotification = false)
        return START_NOT_STICKY
    }

    override fun onTimeout(startId: Int) {
        stopStandbyForeground(removeNotification = false)
        super.onTimeout(startId)
    }

    override fun onTimeout(startId: Int, fgsType: Int) {
        stopStandbyForeground(removeNotification = false)
        super.onTimeout(startId, fgsType)
    }

    private fun stopStandbyForeground(removeNotification: Boolean) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            stopForeground(if (removeNotification) STOP_FOREGROUND_REMOVE else STOP_FOREGROUND_DETACH)
        } else {
            @Suppress("DEPRECATION")
            stopForeground(removeNotification)
        }
        stopSelf()
    }
}
