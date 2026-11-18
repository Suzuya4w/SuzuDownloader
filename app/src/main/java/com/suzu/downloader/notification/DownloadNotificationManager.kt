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

/**
 * Pengelola arsitektur notifikasi aplikasi sesuai Seksi 4 arsitektur:
 * - Notifikasi Induk (IDLE): Persistent dengan aksi Direct Reply [ 📋 Tempel & Unduh ]
 * - Notifikasi Anak (ACTIVE): Progress bar berjalan dengan aksi [ ⏹️ Batal ]
 * - Notifikasi Sukses (COMPLETED): Swipeable dengan aksi [ ▶️ Buka ] dan [ 🔗 Bagikan ]
 */
object DownloadNotificationManager {

    const val CHANNEL_STANDBY_ID = "suzu_channel_standby"
    const val CHANNEL_ACTIVE_ID = "suzu_channel_active"
    const val CHANNEL_COMPLETED_ID = "suzu_channel_completed"

    const val NOTIFICATION_GROUP_KEY = "com.suzu.downloader.DOWNLOAD_GROUP"
    const val STANDBY_NOTIFICATION_ID = 1001

    const val KEY_REPLY_URL = "key_reply_url"

    fun createNotificationChannels(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val notificationManager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

            val standbyChannel = NotificationChannel(
                CHANNEL_STANDBY_ID,
                context.getString(R.string.notification_channel_standby),
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = context.getString(R.string.notification_channel_standby_desc)
                setShowBadge(false)
            }

            val activeChannel = NotificationChannel(
                CHANNEL_ACTIVE_ID,
                context.getString(R.string.notification_channel_active),
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = context.getString(R.string.notification_channel_active_desc)
                setShowBadge(false)
            }

            val completedChannel = NotificationChannel(
                CHANNEL_COMPLETED_ID,
                context.getString(R.string.notification_channel_completed),
                NotificationManager.IMPORTANCE_DEFAULT
            ).apply {
                description = context.getString(R.string.notification_channel_completed_desc)
                setShowBadge(true)
            }

            notificationManager.createNotificationChannels(listOf(standbyChannel, activeChannel, completedChannel))
        }
    }

    /**
     * Membangun Notifikasi Induk (IDLE / Standby) yang dilengkapi aksi Direct Reply (Seksi 4).
     */
    fun buildStandbyNotification(context: Context): Notification {
        createNotificationChannels(context)

        // PendingIntent untuk membuka MainActivity saat body notifikasi disentuh
        val openAppIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val openAppPendingIntent = PendingIntent.getActivity(
            context,
            0,
            openAppIntent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        // RemoteInput untuk Direct Reply di panel notifikasi
        val remoteInput = RemoteInput.Builder(KEY_REPLY_URL)
            .setLabel(context.getString(R.string.notification_direct_reply_hint))
            .build()

        val replyIntent = Intent(context, DirectReplyReceiver::class.java)
        val replyPendingIntent = PendingIntent.getBroadcast(
            context,
            1,
            replyIntent,
            PendingIntent.FLAG_MUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        val directReplyAction = NotificationCompat.Action.Builder(
            android.R.drawable.ic_input_add,
            context.getString(R.string.notification_action_paste_download),
            replyPendingIntent
        ).addRemoteInput(remoteInput).build()

        return NotificationCompat.Builder(context, CHANNEL_STANDBY_ID)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle(context.getString(R.string.notification_standby_title))
            .setContentText(context.getString(R.string.notification_standby_text))
            .setContentIntent(openAppPendingIntent)
            .addAction(directReplyAction)
            .setOngoing(true)
            .setGroup(NOTIFICATION_GROUP_KEY)
            .setGroupSummary(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()
    }

    /**
     * Menampilkan Notifikasi Anak (ACTIVE) dengan progress bar dan tombol [ ⏹️ Batal ].
     */
    fun showActiveNotification(
        context: Context,
        notificationId: Int,
        title: String,
        progress: Int,
        isIndeterminate: Boolean,
        cancelWorkId: String? = null,
    ) {
        createNotificationChannels(context)

        val builder = NotificationCompat.Builder(context, CHANNEL_ACTIVE_ID)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle(title)
            .setContentText(if (isIndeterminate) context.getString(R.string.processing_download) else "${context.getString(R.string.notification_downloading)} $progress%")
            .setProgress(100, progress, isIndeterminate)
            .setOngoing(true)
            .setGroup(NOTIFICATION_GROUP_KEY)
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
                context.getString(R.string.notification_action_cancel),
                cancelPendingIntent
            )
        }

        try {
            NotificationManagerCompat.from(context).notify(notificationId, builder.build())
        } catch (_: SecurityException) {
        }
    }

    /**
     * Menampilkan Notifikasi Sukses (COMPLETED) yang swipeable dengan tombol [ ▶️ Buka ] dan [ 🔗 Bagikan ].
     */
    fun showCompletedNotification(
        context: Context,
        notificationId: Int,
        title: String,
        mediaUri: String,
        isVideo: Boolean,
    ) {
        createNotificationChannels(context)

        val parsedUri = Uri.parse(mediaUri)
        val mimeType = if (isVideo) "video/*" else "image/*"

        // Action [ ▶️ Buka ]
        val openIntent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(parsedUri, mimeType)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        val openPendingIntent = PendingIntent.getActivity(
            context,
            notificationId + 10,
            openIntent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        // Action [ 🔗 Bagikan ]
        val shareIntent = Intent(Intent.ACTION_SEND).apply {
            type = mimeType
            putExtra(Intent.EXTRA_STREAM, parsedUri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        val sharePendingIntent = PendingIntent.getActivity(
            context,
            notificationId + 20,
            Intent.createChooser(shareIntent, context.getString(R.string.share_media)),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        val builder = NotificationCompat.Builder(context, CHANNEL_COMPLETED_ID)
            .setSmallIcon(android.R.drawable.stat_sys_download_done)
            .setContentTitle(context.getString(R.string.notification_download_complete))
            .setContentText(title)
            .setAutoCancel(true)
            .setOngoing(false)
            .setContentIntent(openPendingIntent)
            .addAction(android.R.drawable.ic_media_play, context.getString(R.string.open_media), openPendingIntent)
            .addAction(android.R.drawable.ic_menu_share, context.getString(R.string.share_media), sharePendingIntent)
            .setGroup(NOTIFICATION_GROUP_KEY)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)

        try {
            NotificationManagerCompat.from(context).notify(notificationId, builder.build())
        } catch (_: SecurityException) {
        }
    }

    fun cancelNotification(context: Context, notificationId: Int) {
        try {
            NotificationManagerCompat.from(context).cancel(notificationId)
        } catch (_: SecurityException) {
        }
    }
}
