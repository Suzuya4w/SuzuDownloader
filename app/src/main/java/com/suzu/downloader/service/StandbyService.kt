package com.suzu.downloader.service

import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.content.ContextCompat
import com.suzu.downloader.notification.DownloadNotificationManager

/**
 * Foreground Service ringan untuk mempertahankan Notifikasi Siaga (Induk)
 * di status bar Android ketika fitur diaktifkan pada Pengaturan.
 */
class StandbyService : Service() {

    companion object {
        const val ACTION_START = "com.suzu.downloader.service.ACTION_START"
        const val ACTION_STOP = "com.suzu.downloader.service.ACTION_STOP"

        fun start(context: Context) {
            val intent = Intent(context, StandbyService::class.java).apply {
                action = ACTION_START
            }
            try {
                ContextCompat.startForegroundService(context, intent)
            } catch (_: Exception) {
            }
        }

        fun stop(context: Context) {
            val intent = Intent(context, StandbyService::class.java).apply {
                action = ACTION_STOP
            }
            try {
                context.startService(intent)
            } catch (_: Exception) {
            }
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                stopForeground(STOP_FOREGROUND_REMOVE)
            } else {
                @Suppress("DEPRECATION")
                stopForeground(true)
            }
            stopSelf()
            return START_NOT_STICKY
        }

        val notification = DownloadNotificationManager.buildStandbyNotification(this)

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

        return START_NOT_STICKY
    }

    override fun onTimeout(startId: Int) {
        stopStandbyForeground()
        super.onTimeout(startId)
    }

    override fun onTimeout(startId: Int, fgsType: Int) {
        stopStandbyForeground()
        super.onTimeout(startId, fgsType)
    }

    private fun stopStandbyForeground() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            stopForeground(STOP_FOREGROUND_REMOVE)
        } else {
            @Suppress("DEPRECATION")
            stopForeground(true)
        }
        stopSelf()
    }

    override fun onDestroy() {
        DownloadNotificationManager.cancelNotification(
            this,
            DownloadNotificationManager.STANDBY_NOTIFICATION_ID,
        )
        super.onDestroy()
    }
}
