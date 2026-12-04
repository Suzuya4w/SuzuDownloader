package com.suzu.downloader.service

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.Uri
import android.os.Build
import android.view.KeyEvent
import androidx.annotation.OptIn
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.core.content.IntentCompat
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.TransferListener
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.session.DefaultMediaNotificationProvider
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import com.suzu.downloader.MainActivity
import com.suzu.downloader.R
import com.suzu.downloader.data.network.DualNetworkDataSourceFactory
import com.suzu.downloader.data.network.NetworkClientProvider
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.concurrent.ConcurrentHashMap

data class AudioPlaybackState(
    val isActive: Boolean = false,
    val isPlaying: Boolean = false,
    val title: String = "",
    val mediaUri: String = "",
)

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
        private const val PLAYBACK_NOTIFICATION_ID = 1500
        private const val ACTION_PLAY_AUDIO = "ACTION_PLAY_AUDIO"
        private const val ACTION_STOP_AUDIO = "ACTION_STOP_AUDIO"
        private const val EXTRA_TITLE = "EXTRA_TITLE"
        const val EXTRA_HEADERS_JSON = "EXTRA_HEADERS_JSON"
        var activePlayer: ExoPlayer? = null
            private set

        private val _playbackState = MutableStateFlow(AudioPlaybackState())
        val playbackState: StateFlow<AudioPlaybackState> = _playbackState.asStateFlow()

        fun startAudioPlayback(
            context: Context,
            uri: Uri,
            title: String,
            headersJson: String? = null,
        ) {
            val intent = Intent(context, PlaybackService::class.java).apply {
                action = ACTION_PLAY_AUDIO
                data = uri
                putExtra(EXTRA_TITLE, title)
                if (!headersJson.isNullOrBlank()) {
                    putExtra(EXTRA_HEADERS_JSON, headersJson)
                }
            }
            try {
                ContextCompat.startForegroundService(context, intent)
            } catch (_: IllegalStateException) {
                // ForegroundServiceStartNotAllowedException pada Android 12+ jika dipicu dari background
            }
        }

        fun togglePlayPause() {
            val player = activePlayer ?: return
            if (player.isPlaying) {
                player.pause()
            } else {
                if (player.playbackState == Player.STATE_ENDED) {
                    player.seekTo(0L)
                }
                if (player.playbackState == Player.STATE_IDLE && player.mediaItemCount > 0) {
                    player.prepare()
                }
                player.play()
            }
        }

        fun stopPlayback(context: Context) {
            _playbackState.value = AudioPlaybackState()
            val intent = Intent(context, PlaybackService::class.java).apply {
                action = ACTION_STOP_AUDIO
            }
            try {
                context.startService(intent)
            } catch (_: Exception) {
                activePlayer?.stop()
            }
        }
    }

    @OptIn(UnstableApi::class)
    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
        setMediaNotificationProvider(
            DefaultMediaNotificationProvider.Builder(this)
                .setNotificationId(PLAYBACK_NOTIFICATION_ID)
                .setChannelId(CHANNEL_ID)
                .setChannelName(R.string.player_channel_name)
                .build()
        )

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

        player.addListener(
            object : Player.Listener {
                override fun onIsPlayingChanged(isPlaying: Boolean) {
                    syncPlaybackState(player)
                }

                override fun onPlaybackStateChanged(playbackState: Int) {
                    syncPlaybackState(player)
                }

                override fun onMediaMetadataChanged(mediaMetadata: MediaMetadata) {
                    syncPlaybackState(player)
                }

                override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                    syncPlaybackState(player)
                }

                override fun onPlayerError(error: PlaybackException) {
                    stopForegroundCompat(removeNotification = true)
                    _playbackState.value = AudioPlaybackState()
                }
            }
        )

        exoPlayer = player
        activePlayer = player

        val launchIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val sessionActivity = PendingIntent.getActivity(
            this,
            0,
            launchIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val session = MediaSession.Builder(this, player)
            .setSessionActivity(sessionActivity)
            .build()
        mediaSession = session
        addSession(session)
    }

    private fun syncPlaybackState(player: ExoPlayer) {
        val state = player.playbackState
        val item = player.currentMediaItem
        if (state == Player.STATE_IDLE || item == null) {
            _playbackState.value = AudioPlaybackState()
            return
        }
        val title = player.mediaMetadata.title?.toString()
            ?.takeIf { it.isNotBlank() }
            ?: item.mediaMetadata.title?.toString()
            ?: "Audio"
        val mediaUri = item.localConfiguration?.uri?.toString().orEmpty()
        _playbackState.value = AudioPlaybackState(
            isActive = true,
            isPlaying = player.isPlaying || (player.playWhenReady && state == Player.STATE_BUFFERING),
            title = title,
            mediaUri = mediaUri,
        )
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? {
        return mediaSession
    }

    @OptIn(UnstableApi::class)
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent == null) {
            if (!isPlaybackOngoing) {
                _playbackState.value = AudioPlaybackState()
                stopSelf()
            }
            return START_NOT_STICKY
        }

        when (intent.action) {
            ACTION_STOP_AUDIO -> {
                _playbackState.value = AudioPlaybackState()
                exoPlayer?.stop()
                stopForegroundCompat(removeNotification = true)
                stopSelf()
                return START_NOT_STICKY
            }

            ACTION_PLAY_AUDIO -> {
                val title = intent.getStringExtra(EXTRA_TITLE) ?: "Audio"
                // Penuhi kontrak startForegroundService() secara sinkron sebelum operasi playback
                // yang bisa lambat/gagal sebelum MediaNotificationManager sempat mempromosikan service.
                ensureForegroundStarted(title)

                val uri = intent.data
                if (uri == null) {
                    _playbackState.value = AudioPlaybackState()
                    stopForegroundCompat(removeNotification = true)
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

                val player = exoPlayer
                val existingUri = player?.currentMediaItem?.localConfiguration?.uri?.toString()
                if (player != null && existingUri == uri.toString() && player.playbackState != Player.STATE_IDLE) {
                    if (player.playbackState == Player.STATE_ENDED) {
                        player.seekTo(0L)
                        player.playWhenReady = true
                    } else if (!player.playWhenReady && !isPlaybackOngoing) {
                        // Jika memang sengaja dijeda, jangan biarkan service terkunci di foreground placeholder
                        stopForegroundCompat(removeNotification = false)
                    }
                    syncPlaybackState(player)
                    return START_NOT_STICKY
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

                _playbackState.value = AudioPlaybackState(
                    isActive = true,
                    isPlaying = true,
                    title = title,
                    mediaUri = uri.toString(),
                )

                player?.apply {
                    setMediaItem(mediaItem)
                    prepare()
                    playWhenReady = true
                }
                return START_NOT_STICKY
            }

            else -> {
                val hasMedia = (exoPlayer?.mediaItemCount ?: 0) > 0
                if (!hasMedia && !isPlaybackOngoing) {
                    ensureForegroundStarted(getString(R.string.app_name))
                    stopForegroundCompat(removeNotification = true)
                    stopSelf()
                    return START_NOT_STICKY
                }

                if (intent.action == Intent.ACTION_MEDIA_BUTTON &&
                    !isPlaybackOngoing &&
                    exoPlayer?.playWhenReady == false
                ) {
                    val keyEvent = IntentCompat.getParcelableExtra(
                        intent,
                        Intent.EXTRA_KEY_EVENT,
                        KeyEvent::class.java,
                    )
                    if (keyEvent?.keyCode == KeyEvent.KEYCODE_MEDIA_PLAY ||
                        keyEvent?.keyCode == KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE
                    ) {
                        val currentTitle = exoPlayer?.mediaMetadata?.title?.toString()
                            ?.takeIf { it.isNotBlank() }
                            ?: getString(R.string.app_name)
                        ensureForegroundStarted(currentTitle)
                    }
                }
                return super.onStartCommand(intent, flags, startId)
            }
        }
    }

    @OptIn(UnstableApi::class)
    private fun ensureForegroundStarted(title: String) {
        if (isPlaybackOngoing) return
        val notification = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_media_play)
            .setContentTitle(title)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setOnlyAlertOnce(true)
            .apply {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
                }
            }
            .build()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                PLAYBACK_NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK,
            )
        } else {
            startForeground(PLAYBACK_NOTIFICATION_ID, notification)
        }
    }

    private fun stopForegroundCompat(removeNotification: Boolean) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            stopForeground(if (removeNotification) STOP_FOREGROUND_REMOVE else STOP_FOREGROUND_DETACH)
        } else {
            @Suppress("DEPRECATION")
            stopForeground(removeNotification)
        }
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
        _playbackState.value = AudioPlaybackState()
        stopForegroundCompat(removeNotification = true)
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
