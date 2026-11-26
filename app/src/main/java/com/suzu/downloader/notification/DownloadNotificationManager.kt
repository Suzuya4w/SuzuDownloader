package com.suzu.downloader.notification

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.RemoteInput
import com.suzu.downloader.MainActivity
import com.suzu.downloader.R
import com.suzu.downloader.downloader.DownloadFormatUtils
import com.suzu.downloader.ui.util.LocaleHelper
import java.util.concurrent.atomic.AtomicInteger

/**
 * Pengelola arsitektur notifikasi aplikasi dengan Notification Grouping dan ID terpisah:
 * - Notifikasi Siaga (Induk/Standby): ID tetap terpisah (1001), group khusus STANDBY_GROUP.
 * - Group Summary Unduhan: ID 1000, menggabungkan seluruh notifikasi aktif dan selesai agar layar rapi.
 * - Notifikasi Aktif (Anak/ACTIVE): ID unik aman berbasis WorkId (2000+), group DOWNLOADS_GROUP.
 * - Notifikasi Sukses (Anak/COMPLETED): ID unik berbasis auto-increment (20000+), group DOWNLOADS_GROUP.
 * - Anti "Ghost Notification": Dilengkapi NotificationDismissReceiver untuk menghapus summary saat semua anak di-swipe.
 */
object DownloadNotificationManager {

    const val CHANNEL_STANDBY_ID = "suzu_channel_standby"
    const val CHANNEL_ACTIVE_ID = "suzu_channel_active"
    const val CHANNEL_COMPLETED_ID = "suzu_channel_completed"

    // Group keys yang terpisah untuk menjaga kerapian layar
    const val GROUP_STANDBY_KEY = "com.suzu.downloader.STANDBY_GROUP"
    const val GROUP_DOWNLOADS_KEY = "com.suzu.downloader.DOWNLOADS_GROUP"

    // Alokasi ID notifikasi yang terpisah (tidak saling menimpa)
    const val STANDBY_NOTIFICATION_ID = 1001
    const val DOWNLOAD_SUMMARY_ID = 1000

    const val KEY_REPLY_URL = "key_reply_url"

    private val completedNotificationCounter = AtomicInteger(20000)

    /**
     * Menghasilkan ID unik untuk notifikasi aktif berdasarkan WorkManager Task ID.
     * Menggunakan bitwise (and 0x7FFFFFFF) untuk menjamin ID selalu bernilai positif non-overflow.
     */
    fun getActiveNotificationId(workId: String): Int {
        return 2000 + ((workId.hashCode() and 0x7FFFFFFF) % 10000)
    }

    /**
     * Menghasilkan ID unik untuk setiap notifikasi unduhan selesai
     * agar riwayat notifikasi tidak saling menimpa.
     */
    fun getNewCompletedNotificationId(): Int {
        return completedNotificationCounter.incrementAndGet()
    }

    fun createNotificationChannels(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val localizedContext = LocaleHelper.getLocalizedContext(context)
            val notificationManager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

            val standbyChannel = NotificationChannel(
                CHANNEL_STANDBY_ID,
                localizedContext.getString(R.string.notification_channel_standby),
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = localizedContext.getString(R.string.notification_channel_standby_desc)
                setShowBadge(false)
            }

            val activeChannel = NotificationChannel(
                CHANNEL_ACTIVE_ID,
                localizedContext.getString(R.string.notification_channel_active),
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = localizedContext.getString(R.string.notification_channel_active_desc)
                setShowBadge(false)
            }

            val completedChannel = NotificationChannel(
                CHANNEL_COMPLETED_ID,
                localizedContext.getString(R.string.notification_channel_completed),
                NotificationManager.IMPORTANCE_DEFAULT
            ).apply {
                description = localizedContext.getString(R.string.notification_channel_completed_desc)
                setShowBadge(true)
            }

            notificationManager.createNotificationChannels(listOf(standbyChannel, activeChannel, completedChannel))
        }
    }

    /**
     * Membangun Notifikasi Siaga (Induk) yang dilengkapi aksi Direct Reply.
     * Menggunakan GROUP_STANDBY_KEY agar terpisah dari antrean unduhan.
     */
    fun buildStandbyNotification(context: Context): Notification {
        createNotificationChannels(context)
        val localizedContext = LocaleHelper.getLocalizedContext(context)

        val openAppIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val openAppPendingIntent = PendingIntent.getActivity(
            context,
            0,
            openAppIntent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        val remoteInput = RemoteInput.Builder(KEY_REPLY_URL)
            .setLabel(localizedContext.getString(R.string.notification_direct_reply_hint))
            .build()

        val replyIntent = Intent(context, DirectReplyReceiver::class.java).apply {
            action = DirectReplyReceiver.ACTION_DOWNLOAD_VIDEO
            putExtra(DirectReplyReceiver.EXTRA_AUDIO_ONLY, false)
        }
        val replyPendingIntent = PendingIntent.getBroadcast(
            context,
            1,
            replyIntent,
            PendingIntent.FLAG_MUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        val directReplyAction = NotificationCompat.Action.Builder(
            android.R.drawable.ic_input_add,
            localizedContext.getString(R.string.notification_action_paste_download),
            replyPendingIntent
        ).addRemoteInput(remoteInput).build()

        val remoteInputAudio = RemoteInput.Builder(KEY_REPLY_URL)
            .setLabel(localizedContext.getString(R.string.notification_direct_reply_audio_hint))
            .build()

        val replyAudioIntent = Intent(context, DirectReplyReceiver::class.java).apply {
            action = DirectReplyReceiver.ACTION_DOWNLOAD_AUDIO
            putExtra(DirectReplyReceiver.EXTRA_AUDIO_ONLY, true)
        }
        val replyAudioPendingIntent = PendingIntent.getBroadcast(
            context,
            2,
            replyAudioIntent,
            PendingIntent.FLAG_MUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        val directReplyAudioAction = NotificationCompat.Action.Builder(
            android.R.drawable.ic_media_play,
            localizedContext.getString(R.string.notification_action_audio_only),
            replyAudioPendingIntent
        ).addRemoteInput(remoteInputAudio).build()

        return NotificationCompat.Builder(context, CHANNEL_STANDBY_ID)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle(localizedContext.getString(R.string.notification_standby_title))
            .setContentText(localizedContext.getString(R.string.notification_standby_text))
            .setContentIntent(openAppPendingIntent)
            .addAction(directReplyAction)
            .addAction(directReplyAudioAction)
            .setOngoing(true)
            .setGroup(GROUP_STANDBY_KEY)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()
    }

    /**
     * Membangun Notifikasi Anak (ACTIVE) dengan progress bar dan tombol [ ⏹️ Batal ].
     * Digunakan baik untuk pembaruan notifikasi biasa maupun untuk getForegroundInfo() di WorkManager.
     */
    fun buildActiveNotification(
        context: Context,
        notificationId: Int,
        title: String,
        progress: Int,
        isIndeterminate: Boolean,
        cancelWorkId: String? = null,
        speed: String? = null,
        sizeText: String? = null,
    ): Notification {
        createNotificationChannels(context)
        val localizedContext = LocaleHelper.getLocalizedContext(context)

        // DeleteIntent untuk membersihkan Summary jika notifikasi di-swipe
        val deleteIntent = Intent(context, NotificationDismissReceiver::class.java)
        val deletePendingIntent = PendingIntent.getBroadcast(
            context,
            notificationId + 50,
            deleteIntent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        val contentText = when {
            isIndeterminate -> localizedContext.getString(R.string.processing_download)
            !sizeText.isNullOrBlank() && !speed.isNullOrBlank() ->
                "${localizedContext.getString(R.string.notification_downloading)} $progress% • $sizeText • $speed"
            !sizeText.isNullOrBlank() ->
                "${localizedContext.getString(R.string.notification_downloading)} $progress% • $sizeText"
            !speed.isNullOrBlank() ->
                "${localizedContext.getString(R.string.notification_downloading)} $progress% • $speed"
            else ->
                "${localizedContext.getString(R.string.notification_downloading)} $progress%"
        }

        val builder = NotificationCompat.Builder(context, CHANNEL_ACTIVE_ID)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle(title)
            .setContentText(contentText)
            .setProgress(100, progress, isIndeterminate)
            .setOngoing(true)
            .setGroup(GROUP_DOWNLOADS_KEY)
            .setGroupAlertBehavior(NotificationCompat.GROUP_ALERT_SUMMARY)
            .setDeleteIntent(deletePendingIntent)
            .setPriority(NotificationCompat.PRIORITY_LOW)

        if (!cancelWorkId.isNullOrBlank()) {
            val cancelIntent = Intent(context, CancelDownloadReceiver::class.java).apply {
                action = CancelDownloadReceiver.ACTION_CANCEL_DOWNLOAD
                putExtra(CancelDownloadReceiver.EXTRA_WORK_ID, cancelWorkId)
                putExtra(CancelDownloadReceiver.EXTRA_NOTIFICATION_ID, notificationId)
            }
            val cancelPendingIntent = PendingIntent.getBroadcast(
                context,
                notificationId,
                cancelIntent,
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            )
            builder.addAction(
                android.R.drawable.ic_delete,
                localizedContext.getString(R.string.notification_action_cancel),
                cancelPendingIntent
            )
        }

        return builder.build()
    }

    /**
     * Menampilkan Notifikasi Anak (ACTIVE) dengan progress bar dan tombol [ ⏹️ Batal ].
     * Dikaitkan dengan GROUP_DOWNLOADS_KEY untuk Notification Grouping.
     */
    fun showActiveNotification(
        context: Context,
        notificationId: Int,
        title: String,
        progress: Int,
        isIndeterminate: Boolean,
        cancelWorkId: String? = null,
        speed: String? = null,
        sizeText: String? = null,
    ) {
        val notification = buildActiveNotification(
            context = context,
            notificationId = notificationId,
            title = title,
            progress = progress,
            isIndeterminate = isIndeterminate,
            cancelWorkId = cancelWorkId,
            speed = speed,
            sizeText = sizeText,
        )

        try {
            NotificationManagerCompat.from(context).notify(notificationId, notification)
            updateGroupSummary(context)
        } catch (_: SecurityException) {
        }
    }

    /**
     * Menampilkan Notifikasi Sukses (COMPLETED) yang swipeable dengan tombol [ ▶️ Buka ] dan [ 🔗 Bagikan ].
     * Tergabung dalam GROUP_DOWNLOADS_KEY agar layar notifikasi tetap rapi dan terkelompok.
     */
    fun showCompletedNotification(
        context: Context,
        notificationId: Int,
        title: String,
        mediaUri: String,
        isVideo: Boolean,
        storagePath: String? = null,
    ) {
        createNotificationChannels(context)
        val localizedContext = LocaleHelper.getLocalizedContext(context)

        val hasValidUri = mediaUri.isNotBlank()
        val parsedUri = if (hasValidUri) Uri.parse(mediaUri) else Uri.EMPTY
        val mimeType = DownloadFormatUtils.resolveMimeType(title, isVideo)

        val contentPendingIntent = if (hasValidUri) {
            val openIntent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(parsedUri, mimeType)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            PendingIntent.getActivity(
                context,
                notificationId + 10,
                openIntent,
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            )
        } else {
            val openAppIntent = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            }
            PendingIntent.getActivity(
                context,
                notificationId + 10,
                openAppIntent,
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            )
        }

        // DeleteIntent saat notifikasi sukses di-swipe oleh pengguna
        val deleteIntent = Intent(context, NotificationDismissReceiver::class.java)
        val deletePendingIntent = PendingIntent.getBroadcast(
            context,
            notificationId + 50,
            deleteIntent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        val displayContent = if (!storagePath.isNullOrBlank()) {
            localizedContext.getString(R.string.notification_saved_to, storagePath)
        } else {
            title
        }

        val builder = NotificationCompat.Builder(context, CHANNEL_COMPLETED_ID)
            .setSmallIcon(android.R.drawable.stat_sys_download_done)
            .setContentTitle(localizedContext.getString(R.string.notification_download_complete))
            .setContentText(if (!storagePath.isNullOrBlank()) "$title • $displayContent" else title)
            .setStyle(
                NotificationCompat.BigTextStyle()
                    .bigText(if (!storagePath.isNullOrBlank()) "$title\n$displayContent" else title)
            )
            .setAutoCancel(true)
            .setOngoing(false)
            .setContentIntent(contentPendingIntent)
            .setGroup(GROUP_DOWNLOADS_KEY)
            .setGroupAlertBehavior(NotificationCompat.GROUP_ALERT_SUMMARY)
            .setDeleteIntent(deletePendingIntent)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)

        if (hasValidUri) {
            val shareIntent = Intent(Intent.ACTION_SEND).apply {
                type = mimeType
                putExtra(Intent.EXTRA_STREAM, parsedUri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            val sharePendingIntent = PendingIntent.getActivity(
                context,
                notificationId + 20,
                Intent.createChooser(shareIntent, localizedContext.getString(R.string.share_media)),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            )
            builder
                .addAction(android.R.drawable.ic_media_play, localizedContext.getString(R.string.open_media), contentPendingIntent)
                .addAction(android.R.drawable.ic_menu_share, localizedContext.getString(R.string.share_media), sharePendingIntent)
        }

        try {
            NotificationManagerCompat.from(context).notify(notificationId, builder.build())
            updateGroupSummary(context)
        } catch (_: SecurityException) {
        }
    }

    /**
     * Memperbarui Notifikasi Induk Ringkasan (Group Summary) untuk GROUP_DOWNLOADS_KEY.
     * Menggabungkan seluruh notifikasi unduhan ke dalam 1 bundel rapi di layar Android.
     */
    fun updateGroupSummary(context: Context) {
        createNotificationChannels(context)
        val localizedContext = LocaleHelper.getLocalizedContext(context)

        val openAppIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val openAppPendingIntent = PendingIntent.getActivity(
            context,
            0,
            openAppIntent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        // Bundled summary: jika ada antrean atau unduhan aktif, tampilkan status ringkasan antrean
        val summaryText = try {
            val db = com.suzu.downloader.data.local.AppDatabase.getInstance(context)
            val runningCount = db.openHelper.readableDatabase.compileStatement(
                "SELECT COUNT(*) FROM download_history WHERE status = 'RUNNING'"
            ).simpleQueryForLong().toInt()
            val queuedCount = db.openHelper.readableDatabase.compileStatement(
                "SELECT COUNT(*) FROM download_history WHERE status = 'QUEUED'"
            ).simpleQueryForLong().toInt()

            if (queuedCount > 0 && runningCount > 0) {
                localizedContext.getString(R.string.queue_summary_running, runningCount, queuedCount)
            } else if (queuedCount > 0) {
                localizedContext.getString(R.string.queue_summary_waiting, queuedCount)
            } else {
                localizedContext.getString(R.string.recent_downloads)
            }
        } catch (_: Exception) {
            localizedContext.getString(R.string.recent_downloads)
        }

        val summaryNotification = NotificationCompat.Builder(context, CHANNEL_COMPLETED_ID)
            .setSmallIcon(android.R.drawable.stat_sys_download_done)
            .setContentTitle(localizedContext.getString(R.string.app_name))
            .setContentText(summaryText)
            .setStyle(
                NotificationCompat.InboxStyle()
                    .setSummaryText(summaryText)
            )
            .setContentIntent(openAppPendingIntent)
            .setGroup(GROUP_DOWNLOADS_KEY)
            .setGroupSummary(true)
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .build()

        try {
            NotificationManagerCompat.from(context).notify(DOWNLOAD_SUMMARY_ID, summaryNotification)
        } catch (_: SecurityException) {
        }
    }

    /**
     * Memeriksa apakah masih terdapat notifikasi unduhan anak aktif di status bar.
     * Jika semua notifikasi anak sudah di-swipe atau dihapus oleh pengguna,
     * otomatis membatalkan Notification Summary (ID 1000) agar tidak tertinggal sebagai "Notifikasi Hantu".
     */
    fun checkAndCleanSummaryIfEmpty(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            val notificationManager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            try {
                val activeNotifications = notificationManager.activeNotifications
                val hasChildDownloads = activeNotifications.any { statusBarNotification ->
                    statusBarNotification.id != DOWNLOAD_SUMMARY_ID &&
                    statusBarNotification.id != STANDBY_NOTIFICATION_ID &&
                    statusBarNotification.notification.group == GROUP_DOWNLOADS_KEY
                }

                if (!hasChildDownloads) {
                    notificationManager.cancel(DOWNLOAD_SUMMARY_ID)
                }
            } catch (_: Exception) {
            }
        }
    }

    fun cancelNotification(context: Context, notificationId: Int) {
        try {
            NotificationManagerCompat.from(context).cancel(notificationId)
            checkAndCleanSummaryIfEmpty(context)
        } catch (_: SecurityException) {
        }
    }
}
