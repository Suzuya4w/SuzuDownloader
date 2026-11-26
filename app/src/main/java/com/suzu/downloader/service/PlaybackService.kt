package com.suzu.downloader.service

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.Uri
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.TransferListener
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import com.suzu.downloader.R
import com.suzu.downloader.data.network.DualNetworkDataSourceFactory
import com.suzu.downloader.data.network.NetworkClientProvider
import java.util.concurrent.ConcurrentHashMap

/**
 * Jetpack Media3 MediaSessionService untuk Background Audio Playback.
 * Otomatis terintegrasi dengan Media Notification Android, lockscreen controls,
 * dan Bluetooth controls tanpa memerlukan izin usang MediaSessionCompat.
 */
class PlaybackService : MediaSessionService() {

    private var mediaSession: MediaSession? = null
    private var exoPlayer: ExoPlayer? = null
    private val perUrlHeaders = ConcurrentHashMap<String, Map<String, String>>()

    companion object {
        const val CHANNEL_ID = "suzu_media_playback_channel"
        private const val FALLBACK_NOTIFICATION_ID = 3001
        const val EXTRA_HEADERS_JSON = "EXTRA_HEADERS_JSON"
        var activePlayer: ExoPlayer? = null
            private set

        fun startAudioPlayback(
            context: Context,
            uri: Uri,
            title: String,
            headersJson: String? = null,
        ) {
            val intent = Intent(context, PlaybackService::class.java).apply {
                action = "ACTION_PLAY_AUDIO"
                data = uri
                putExtra("EXTRA_TITLE", title)
                if (!headersJson.isNullOrBlank()) {
                    putExtra(EXTRA_HEADERS_JSON, headersJson)
                }
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }

        fun stopPlayback(context: Context) {
            val intent = Intent(context, PlaybackService::class.java).apply {
                action = "ACTION_STOP_AUDIO"
            }
            context.startService(intent)
        }
    }

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()

        val audioAttributes = AudioAttributes.Builder()
            .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
            .setUsage(C.USAGE_MEDIA)
            .build()

        // Gunakan NetworkClientProvider (DoH/Proxy) + header per-URL untuk stream HTTP(S),
        // dibungkus DefaultDataSource.Factory agar URI lokal (file://, content://) tetap berjalan normal.
        val httpDataSourceFactory = DynamicOkHttpDataSourceFactory(perUrlHeaders)
        val dataSourceFactory = DefaultDataSource.Factory(this, httpDataSourceFactory)
        val mediaSourceFactory = DefaultMediaSourceFactory(this)
            .setDataSourceFactory(dataSourceFactory)

        val player = ExoPlayer.Builder(this)
            .setMediaSourceFactory(mediaSourceFactory)
            .setAudioAttributes(audioAttributes, true)
            .setHandleAudioBecomingNoisy(true)
            .build()

        exoPlayer = player
        activePlayer = player

        mediaSession = MediaSession.Builder(this, player).build()
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? {
        return mediaSession
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val uri = intent?.data
        val title = intent?.getStringExtra("EXTRA_TITLE") ?: "Audio"

        if (intent?.action == "ACTION_STOP_AUDIO") {
            exoPlayer?.stop()
            stopSelf()
            return START_NOT_STICKY
        }

        if (uri == null) {
            // Penuhi kontrak startForegroundService() Android 12+ sebelum menghentikan service
            val fallbackNotification = NotificationCompat.Builder(this, CHANNEL_ID)
                .setSmallIcon(android.R.drawable.ic_media_play)
                .setContentTitle(title)
                .setPriority(NotificationCompat.PRIORITY_LOW)
                .build()
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(
                    FALLBACK_NOTIFICATION_ID,
                    fallbackNotification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK,
                )
            } else {
                startForeground(FALLBACK_NOTIFICATION_ID, fallbackNotification)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                stopForeground(STOP_FOREGROUND_REMOVE)
            } else {
                @Suppress("DEPRECATION")
                stopForeground(true)
            }
            stopSelf()
            return START_NOT_STICKY
        }

        val headersJson = intent.getStringExtra(EXTRA_HEADERS_JSON)
        val parsedHeaders = DualNetworkDataSourceFactory.parseHeadersJson(headersJson)
        if (parsedHeaders.isNotEmpty()) {
            perUrlHeaders[uri.toString()] = parsedHeaders
        } else {
            perUrlHeaders.remove(uri.toString())
        }

        val mediaItem = MediaItem.Builder()
            .setUri(uri)
            .setMediaMetadata(
                MediaMetadata.Builder()
                    .setTitle(title)
                    .setDisplayTitle(title)
                    .build()
            )
            .build()

        exoPlayer?.apply {
            setMediaItem(mediaItem)
            prepare()
            playWhenReady = true
        }

        return super.onStartCommand(intent, flags, startId)
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                getString(R.string.player_channel_name),
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = getString(R.string.player_channel_desc)
                setShowBadge(false)
            }
            val manager = getSystemService(NotificationManager::class.java)
            manager?.createNotificationChannel(channel)
        }
    }

    override fun onDestroy() {
        activePlayer = null
        mediaSession?.run {
            player.release()
            release()
            mediaSession = null
        }
        exoPlayer = null
        super.onDestroy()
    }
}

/**
 * DataSource.Factory berbasis OkHttp yang selalu membaca NetworkClientProvider.defaultClient terkini
 * (mendukung DoH/Proxy dan pembaruan konfigurasi tanpa restart service) serta menyuntikkan header per-URL.
 */
private class DynamicOkHttpDataSourceFactory(
    private val perUrlHeaders: Map<String, Map<String, String>>,
) : DataSource.Factory {

    override fun createDataSource(): DataSource {
        return DynamicHeaderOkHttpDataSource(perUrlHeaders)
    }
}

private class DynamicHeaderOkHttpDataSource(
    private val perUrlHeaders: Map<String, Map<String, String>>,
) : DataSource {

    private val transferListeners = mutableListOf<TransferListener>()
    private var delegate: DataSource? = null

    override fun addTransferListener(transferListener: TransferListener) {
        transferListeners.add(transferListener)
        delegate?.addTransferListener(transferListener)
    }

    override fun open(dataSpec: DataSpec): Long {
        val url = dataSpec.uri.toString()
        val customHeaders = DualNetworkDataSourceFactory.findHeadersForUrl(perUrlHeaders, url)
        val effectiveSpec = if (customHeaders.isNotEmpty()) {
            val mergedHeaders = HashMap(dataSpec.httpRequestHeaders)
            customHeaders.forEach { (k, v) ->
                if (!mergedHeaders.containsKey(k)) {
                    mergedHeaders[k] = v
                }
            }
            dataSpec.buildUpon().setHttpRequestHeaders(mergedHeaders).build()
        } else {
            dataSpec
        }

        val okHttpSource = OkHttpDataSource.Factory(NetworkClientProvider.defaultClient)
            .createDataSource()
        transferListeners.forEach { okHttpSource.addTransferListener(it) }
        delegate = okHttpSource
        return okHttpSource.open(effectiveSpec)
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        return delegate?.read(buffer, offset, length) ?: C.RESULT_END_OF_INPUT
    }

    override fun getUri(): Uri? = delegate?.uri

    override fun getResponseHeaders(): Map<String, List<String>> = delegate?.responseHeaders ?: emptyMap()

    override fun close() {
        try {
            delegate?.close()
        } finally {
            delegate = null
        }
    }
}
