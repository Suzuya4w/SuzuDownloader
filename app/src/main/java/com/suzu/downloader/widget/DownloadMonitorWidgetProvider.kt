package com.suzu.downloader.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.view.View
import android.widget.RemoteViews
import com.suzu.downloader.MainActivity
import com.suzu.downloader.R
import com.suzu.downloader.ui.QuickTileHandlerActivity

/**
 * AppWidget Monitor Unduhan Real-Time untuk Home Screen.
 * Menampilkan progres dan kecepatan unduhan aktif, dilengkapi tombol 1-ketuk "Tempel" instan.
 * Mematuhi pembatasan Binder IPC dengan throttling 1.5 detik agar performa launcher tetap lancar 60 FPS.
 */
class DownloadMonitorWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        for (appWidgetId in appWidgetIds) {
            updateAppWidget(
                context = context,
                appWidgetManager = appWidgetManager,
                appWidgetId = appWidgetId,
                title = lastTitle,
                progress = lastProgress,
                speed = lastSpeed,
                isRunning = lastIsRunning,
            )
        }
    }

    companion object {
        private var lastUpdateTimestamp = 0L
        private const val MIN_UPDATE_INTERVAL_MS = 1500L // Throttling 1.5 detik untuk Binder IPC

        @Volatile
        private var lastTitle: String? = null
        @Volatile
        private var lastProgress: Int = 0
        @Volatile
        private var lastSpeed: String? = null
        @Volatile
        private var lastIsRunning: Boolean = false

        /**
         * Memperbarui widget secara ter-throttle (maksimal 1x per 1.5 detik) untuk mencegah banjir Binder IPC
         * ke SystemUI / Android Launcher saat unduhan aktif mengirimkan tick progres berkecepatan tinggi.
         * Otomatis dilewati (*skipped*) jika pengguna tidak memasang widget di Layar Utama.
         */
        fun updateThrottled(
            context: Context,
            title: String,
            progress: Int,
            speed: String?,
        ) {
            val now = System.currentTimeMillis()
            if (now - lastUpdateTimestamp < MIN_UPDATE_INTERVAL_MS) return

            val appWidgetManager = AppWidgetManager.getInstance(context) ?: return
            val componentName = ComponentName(context, DownloadMonitorWidgetProvider::class.java)
            val appWidgetIds = appWidgetManager.getAppWidgetIds(componentName)
            if (appWidgetIds == null || appWidgetIds.isEmpty()) return // Zero IPC overhead jika widget tidak aktif di layar utama

            lastUpdateTimestamp = now
            lastTitle = title
            lastProgress = progress
            lastSpeed = speed
            lastIsRunning = true

            for (widgetId in appWidgetIds) {
                updateAppWidget(context, appWidgetManager, widgetId, title, progress, speed, isRunning = true)
            }
        }

        /**
         * Pembaruan langsung tanpa throttle saat terjadi transisi status penting
         * (misal: unduhan dimulai, selesai 100%, atau gagal).
         */
        fun updateImmediate(
            context: Context,
            title: String?,
            progress: Int,
            speed: String?,
            isRunning: Boolean,
        ) {
            val appWidgetManager = AppWidgetManager.getInstance(context) ?: return
            val componentName = ComponentName(context, DownloadMonitorWidgetProvider::class.java)
            val appWidgetIds = appWidgetManager.getAppWidgetIds(componentName)
            if (appWidgetIds == null || appWidgetIds.isEmpty()) return

            lastUpdateTimestamp = System.currentTimeMillis()
            lastTitle = title
            lastProgress = progress
            lastSpeed = speed
            lastIsRunning = isRunning

            for (widgetId in appWidgetIds) {
                updateAppWidget(context, appWidgetManager, widgetId, title, progress, speed, isRunning)
            }
        }

        fun updateAppWidget(
            context: Context,
            appWidgetManager: AppWidgetManager,
            appWidgetId: Int,
            title: String?,
            progress: Int,
            speed: String?,
            isRunning: Boolean,
        ) {
            val views = RemoteViews(context.packageName, R.layout.widget_download_monitor)

            // Intent membuka MainActivity saat area widget diketuk
            val openAppIntent = Intent(context, MainActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            val openAppPendingIntent = PendingIntent.getActivity(
                context,
                2001,
                openAppIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            views.setOnClickPendingIntent(R.id.widget_monitor_root, openAppPendingIntent)

            // Intent 1-Ketuk Tempel dari Papan Klip
            val pasteIntent = Intent(context, QuickTileHandlerActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
            }
            val pastePendingIntent = PendingIntent.getActivity(
                context,
                2002,
                pasteIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            views.setOnClickPendingIntent(R.id.widget_btn_paste, pastePendingIntent)

            if (isRunning && !title.isNullOrBlank()) {
                views.setViewVisibility(R.id.widget_active_container, View.VISIBLE)
                views.setViewVisibility(R.id.widget_idle_container, View.GONE)

                views.setTextViewText(R.id.widget_download_title, title)
                views.setProgressBar(R.id.widget_download_progress, 100, progress.coerceIn(0, 100), progress <= 5)
                views.setTextViewText(R.id.widget_download_percent, "$progress%")
                views.setTextViewText(R.id.widget_download_speed, speed.orEmpty())
            } else {
                views.setViewVisibility(R.id.widget_active_container, View.GONE)
                views.setViewVisibility(R.id.widget_idle_container, View.VISIBLE)
            }

            appWidgetManager.updateAppWidget(appWidgetId, views)
        }
    }
}
