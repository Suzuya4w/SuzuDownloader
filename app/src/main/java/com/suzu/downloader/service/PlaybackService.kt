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
import androidx.media3.common.ForwardingPlayer
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSourceBitmapLoader
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.TransferListener
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.exoplayer.audio.TeeAudioProcessor
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.session.CacheBitmapLoader
import androidx.media3.session.DefaultMediaNotificationProvider
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import com.suzu.downloader.MainActivity
import com.suzu.downloader.R
import com.suzu.downloader.SuzuApplication
import com.suzu.downloader.data.local.AppDatabase
import com.suzu.downloader.data.model.AudioQueueItem
import com.suzu.downloader.data.network.DualNetworkDataSourceFactory
import com.suzu.downloader.data.network.NetworkClientProvider
import com.suzu.downloader.data.repository.MusicRadioRepository
import com.suzu.downloader.music.SmartRadioEngine
import com.suzu.downloader.scraper.YouTubeScraper
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.sqrt

enum class AudioRepeatMode {
    OFF,
    ALL,
    ONE,
}

data class AudioPlaybackState(
    val isActive: Boolean = false,
    val isPlaying: Boolean = false,
    val title: String = "",
    val artist: String = "",
    val mediaUri: String = "",
    val thumbnailUrl: String? = null,
    val isQueueMode: Boolean = false,
    val currentIndex: Int = -1,
    val queueSize: Int = 0,
    val hasNext: Boolean = false,
    val hasPrevious: Boolean = false,
    val isResolvingTrack: Boolean = false,
    val infiniteRadioEnabled: Boolean = false,
    val isRefillingRadio: Boolean = false,
    val repeatMode: AudioRepeatMode = AudioRepeatMode.OFF,
)

/**
 * Jetpack Media3 MediaSessionService untuk Background Audio Playback.
 * Mendukung pemutaran file tunggal maupun antrean audio multi-track (Up Next, Play Next,
 * Auto-Next, Infinite Radio, serta lazy-resolve stream YouTube agar tidak kedaluwarsa).
 */
class PlaybackService : MediaSessionService() {

    private var mediaSession: MediaSession? = null
    private var exoPlayer: ExoPlayer? = null
    private val perUrlHeaders = ConcurrentHashMap<String, Map<String, String>>()
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var resolveJob: Job? = null
    private var refillJob: Job? = null

    companion object {
        const val CHANNEL_ID = "suzu_media_playback_channel"
        private const val PLAYBACK_NOTIFICATION_ID = 1500
        private const val ACTION_PLAY_AUDIO = "ACTION_PLAY_AUDIO"
        private const val ACTION_PLAY_QUEUE_INDEX = "ACTION_PLAY_QUEUE_INDEX"
        private const val ACTION_STOP_AUDIO = "ACTION_STOP_AUDIO"
        private const val EXTRA_TITLE = "EXTRA_TITLE"
        private const val EXTRA_THUMBNAIL_URI = "EXTRA_THUMBNAIL_URI"
        private const val EXTRA_QUEUE_INDEX = "EXTRA_QUEUE_INDEX"
        const val EXTRA_HEADERS_JSON = "EXTRA_HEADERS_JSON"

        var activePlayer: ExoPlayer? = null
            private set

        @Volatile
        private var activeInstance: PlaybackService? = null

        private val _playbackState = MutableStateFlow(AudioPlaybackState())
        val playbackState: StateFlow<AudioPlaybackState> = _playbackState.asStateFlow()

        private val _audioQueue = MutableStateFlow<List<AudioQueueItem>>(emptyList())
        val audioQueue: StateFlow<List<AudioQueueItem>> = _audioQueue.asStateFlow()

        private val _currentQueueIndex = MutableStateFlow(-1)
        val currentQueueIndex: StateFlow<Int> = _currentQueueIndex.asStateFlow()

        private val _infiniteRadioEnabled = MutableStateFlow(false)
        val infiniteRadioEnabled: StateFlow<Boolean> = _infiniteRadioEnabled.asStateFlow()

        private val _repeatMode = MutableStateFlow(AudioRepeatMode.OFF)
        val repeatMode: StateFlow<AudioRepeatMode> = _repeatMode.asStateFlow()

        const val SPECTRUM_BAND_COUNT = 24

        private val _spectrumBands = MutableStateFlow(List(SPECTRUM_BAND_COUNT) { 0f })
        val spectrumBands: StateFlow<List<Float>> = _spectrumBands.asStateFlow()

        fun startAudioPlayback(
            context: Context,
            uri: Uri,
            title: String,
            headersJson: String? = null,
            thumbnailUri: String? = null,
        ) {
            _audioQueue.value = emptyList()
            _currentQueueIndex.value = -1
            val intent = Intent(context, PlaybackService::class.java).apply {
                action = ACTION_PLAY_AUDIO
                data = uri
                putExtra(EXTRA_TITLE, title)
                if (!headersJson.isNullOrBlank()) {
                    putExtra(EXTRA_HEADERS_JSON, headersJson)
                }
                if (!thumbnailUri.isNullOrBlank()) {
                    putExtra(EXTRA_THUMBNAIL_URI, thumbnailUri)
                }
            }
            startForegroundCompat(context, intent)
        }

        fun playQueue(
            context: Context,
            items: List<AudioQueueItem>,
            startIndex: Int = 0,
        ) {
            if (items.isEmpty()) return
            val safeIdx = startIndex.coerceIn(0, items.lastIndex)
            _audioQueue.value = items
            _currentQueueIndex.value = safeIdx
            dispatchPlayQueueIndex(context, safeIdx)
        }

        fun playNow(context: Context, item: AudioQueueItem) {
            val queue = _audioQueue.value
            val currentIdx = _currentQueueIndex.value
            if (queue.isEmpty() || currentIdx !in queue.indices) {
                playQueue(context, listOf(item), 0)
                return
            }
            val existingIdx = queue.indexOfFirst { it.id == item.id || it.sourceUrl == item.sourceUrl }
            if (existingIdx >= 0) {
                jumpToIndex(context, existingIdx)
                return
            }
            val mutable = queue.toMutableList()
            val insertIdx = (currentIdx + 1).coerceIn(0, mutable.size)
            mutable.add(insertIdx, item)
            _audioQueue.value = mutable
            _currentQueueIndex.value = insertIdx
            dispatchPlayQueueIndex(context, insertIdx)
        }

        fun playNext(context: Context, item: AudioQueueItem) {
            val queue = _audioQueue.value
            val currentIdx = _currentQueueIndex.value
            if (queue.isEmpty() || currentIdx !in queue.indices) {
                playQueue(context, listOf(item), 0)
                return
            }
            val mutable = queue.toMutableList()
            val insertIdx = (currentIdx + 1).coerceIn(0, mutable.size)
            mutable.add(insertIdx, item)
            _audioQueue.value = mutable
            refreshQueueStateMetadata()
        }

        fun enqueue(context: Context, item: AudioQueueItem) {
            enqueueAll(context, listOf(item))
        }

        fun enqueueAll(context: Context, items: List<AudioQueueItem>) {
            if (items.isEmpty()) return
            val queue = _audioQueue.value
            val currentIdx = _currentQueueIndex.value
            if (queue.isEmpty() || currentIdx !in queue.indices) {
                playQueue(context, items, 0)
                return
            }
            val existingUrls = queue.map { it.sourceUrl }.toSet()
            val uniqueNew = items.filter { it.sourceUrl.isBlank() || it.sourceUrl !in existingUrls }
            if (uniqueNew.isEmpty()) return
            _audioQueue.value = queue + uniqueNew
            refreshQueueStateMetadata()
        }

        fun jumpToIndex(
            context: Context,
            index: Int,
            toggleIfCurrent: Boolean = false,
        ) {
            val queue = _audioQueue.value
            if (index !in queue.indices) return
            if (index == _currentQueueIndex.value && _playbackState.value.isActive) {
                if (_playbackState.value.isResolvingTrack) return
                val player = activePlayer
                if (player != null && player.mediaItemCount > 0) {
                    when {
                        player.playbackState == Player.STATE_ENDED -> {
                            player.seekTo(0L)
                            player.play()
                        }
                        player.playbackState == Player.STATE_IDLE -> {
                            player.prepare()
                            player.play()
                        }
                        player.isPlaying -> {
                            if (toggleIfCurrent) player.pause()
                        }
                        else -> {
                            player.play()
                        }
                    }
                    return
                }
            }
            _currentQueueIndex.value = index
            dispatchPlayQueueIndex(context, index)
        }

        fun skipToNext(context: Context): Boolean {
            val queue = _audioQueue.value
            if (queue.isEmpty()) return false
            val nextIdx = _currentQueueIndex.value + 1
            val targetIdx = when {
                nextIdx in queue.indices -> nextIdx
                _repeatMode.value == AudioRepeatMode.ALL -> 0
                else -> return false
            }
            _currentQueueIndex.value = targetIdx
            dispatchPlayQueueIndex(context, targetIdx)
            return true
        }

        fun skipToPrevious(context: Context): Boolean {
            val player = activePlayer
            if (player != null && player.currentPosition > 3000L) {
                player.seekTo(0L)
                return true
            }
            val queue = _audioQueue.value
            if (queue.isEmpty()) return false
            val prevIdx = _currentQueueIndex.value - 1
            val targetIdx = when {
                prevIdx in queue.indices -> prevIdx
                _repeatMode.value == AudioRepeatMode.ALL -> queue.lastIndex
                else -> return false
            }
            _currentQueueIndex.value = targetIdx
            dispatchPlayQueueIndex(context, targetIdx)
            return true
        }

        fun removeQueueItem(context: Context, index: Int) {
            val queue = _audioQueue.value
            if (index !in queue.indices) return
            val currentIdx = _currentQueueIndex.value
            val mutable = queue.toMutableList()
            mutable.removeAt(index)
            if (mutable.isEmpty()) {
                _audioQueue.value = emptyList()
                _currentQueueIndex.value = -1
                stopPlayback(context)
                return
            }
            _audioQueue.value = mutable
            when {
                index < currentIdx -> {
                    _currentQueueIndex.value = currentIdx - 1
                    refreshQueueStateMetadata()
                }
                index == currentIdx -> {
                    val nextIdx = currentIdx.coerceIn(0, mutable.lastIndex)
                    _currentQueueIndex.value = nextIdx
                    dispatchPlayQueueIndex(context, nextIdx)
                }
                else -> refreshQueueStateMetadata()
            }
        }

        fun moveQueueItem(fromIndex: Int, toIndex: Int): Boolean {
            val queue = _audioQueue.value
            if (fromIndex !in queue.indices || toIndex !in queue.indices || fromIndex == toIndex) {
                return false
            }
            val currentIdx = _currentQueueIndex.value
            val mutable = queue.toMutableList()
            val moved = mutable.removeAt(fromIndex)
            mutable.add(toIndex, moved)
            _audioQueue.value = mutable
            _currentQueueIndex.value = when {
                currentIdx == fromIndex -> toIndex
                fromIndex < currentIdx && toIndex >= currentIdx -> currentIdx - 1
                fromIndex > currentIdx && toIndex <= currentIdx -> currentIdx + 1
                else -> currentIdx
            }
            refreshQueueStateMetadata()
            return true
        }

        fun setInfiniteRadioEnabled(enabled: Boolean) {
            _infiniteRadioEnabled.value = enabled
            if (!enabled) {
                activeInstance?.refillJob?.cancel()
            }
            _playbackState.value = _playbackState.value.copy(
                infiniteRadioEnabled = enabled,
                isRefillingRadio = if (enabled) _playbackState.value.isRefillingRadio else false,
            )
            if (enabled) {
                activeInstance?.triggerInfiniteRadioRefillIfNeeded()
            }
        }

        fun setRepeatMode(mode: AudioRepeatMode) {
            _repeatMode.value = mode
            activePlayer?.repeatMode = if (mode == AudioRepeatMode.ONE) {
                Player.REPEAT_MODE_ONE
            } else {
                Player.REPEAT_MODE_OFF
            }
            if (mode == AudioRepeatMode.ONE) {
                activeInstance?.refillJob?.cancel()
            } else {
                activeInstance?.triggerInfiniteRadioRefillIfNeeded()
            }
            _playbackState.value = _playbackState.value.copy(
                repeatMode = mode,
                isRefillingRadio = if (mode == AudioRepeatMode.ONE) false else _playbackState.value.isRefillingRadio,
            )
            refreshQueueStateMetadata()
        }

        fun cycleRepeatMode(singleTrackOnly: Boolean = false): AudioRepeatMode {
            val next = if (singleTrackOnly) {
                if (_repeatMode.value == AudioRepeatMode.ONE) AudioRepeatMode.OFF else AudioRepeatMode.ONE
            } else {
                when (_repeatMode.value) {
                    AudioRepeatMode.OFF -> AudioRepeatMode.ALL
                    AudioRepeatMode.ALL -> AudioRepeatMode.ONE
                    AudioRepeatMode.ONE -> AudioRepeatMode.OFF
                }
            }
            setRepeatMode(next)
            return next
        }

        fun shuffleQueue(): Boolean {
            val queue = _audioQueue.value
            val currentIdx = _currentQueueIndex.value
            if (queue.size <= 1 || currentIdx !in queue.indices) return false
            val current = queue[currentIdx]
            val others = queue.toMutableList().apply { removeAt(currentIdx) }.shuffled()
            val reordered = buildList(queue.size) {
                add(current)
                addAll(others)
            }
            _audioQueue.value = reordered
            _currentQueueIndex.value = 0
            refreshQueueStateMetadata()
            return true
        }

        fun blockArtistAndSkip(context: Context, artist: String) {
            if (artist.isNotBlank()) {
                MusicRadioRepository.blockArtist(artist)
            }
            val queue = _audioQueue.value
            val currentIdx = _currentQueueIndex.value
            if (queue.isEmpty() || currentIdx !in queue.indices) return

            val targetKey = SmartRadioEngine.primaryArtistKey(artist)
            val currentItem = queue[currentIdx]
            val currentMatches = targetKey.isNotBlank() &&
                SmartRadioEngine.primaryArtistKey(currentItem.artist) == targetKey

            val remaining = mutableListOf<AudioQueueItem>()
            var adjustedCurrentIdx = currentIdx
            for ((idx, item) in queue.withIndex()) {
                val matchesBlocked = targetKey.isNotBlank() &&
                    SmartRadioEngine.primaryArtistKey(item.artist) == targetKey
                if (matchesBlocked && idx != currentIdx) {
                    if (idx < currentIdx) adjustedCurrentIdx--
                } else {
                    remaining.add(item)
                }
            }
            _audioQueue.value = remaining
            _currentQueueIndex.value = adjustedCurrentIdx.coerceIn(-1, remaining.lastIndex)

            if (currentMatches) {
                removeQueueItem(context, _currentQueueIndex.value)
            } else {
                refreshQueueStateMetadata()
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
            _audioQueue.value = emptyList()
            _currentQueueIndex.value = -1
            _playbackState.value = AudioPlaybackState(
                infiniteRadioEnabled = _infiniteRadioEnabled.value,
                repeatMode = _repeatMode.value,
            )
            val intent = Intent(context, PlaybackService::class.java).apply {
                action = ACTION_STOP_AUDIO
            }
            try {
                context.startService(intent)
            } catch (_: Exception) {
                activePlayer?.stop()
            }
        }

        private fun dispatchPlayQueueIndex(context: Context, index: Int) {
            val intent = Intent(context, PlaybackService::class.java).apply {
                action = ACTION_PLAY_QUEUE_INDEX
                putExtra(EXTRA_QUEUE_INDEX, index)
            }
            startForegroundCompat(context, intent)
        }

        private fun startForegroundCompat(context: Context, intent: Intent) {
            try {
                ContextCompat.startForegroundService(context, intent)
            } catch (_: IllegalStateException) {
                // ForegroundServiceStartNotAllowedException pada Android 12+ jika dipicu dari background
            }
        }

        private fun refreshQueueStateMetadata() {
            val queue = _audioQueue.value
            val idx = _currentQueueIndex.value
            val inQueue = queue.isNotEmpty() && idx in queue.indices
            val cur = _playbackState.value
            if (!inQueue) return
            val repeatMode = _repeatMode.value
            val repeatAll = repeatMode == AudioRepeatMode.ALL
            _playbackState.value = cur.copy(
                isQueueMode = true,
                currentIndex = idx,
                queueSize = queue.size,
                hasNext = idx < queue.lastIndex || repeatAll,
                hasPrevious = idx > 0 || repeatAll,
                infiniteRadioEnabled = _infiniteRadioEnabled.value,
                isRefillingRadio = activeInstance?.refillJob?.isActive == true,
                repeatMode = repeatMode,
            )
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

        val spectrumSink = SpectrumAudioBufferSink(
            shouldAnalyze = { _spectrumBands.subscriptionCount.value > 0 },
            onBandsComputed = { bands -> _spectrumBands.value = bands },
        )
        val renderersFactory = object : DefaultRenderersFactory(this) {
            override fun buildAudioSink(
                context: Context,
                enableFloatOutput: Boolean,
                enableAudioTrackPlaybackParams: Boolean,
            ): AudioSink {
                return DefaultAudioSink.Builder(context)
                    .setEnableFloatOutput(enableFloatOutput)
                    .setEnableAudioTrackPlaybackParams(enableAudioTrackPlaybackParams)
                    .setAudioProcessors(arrayOf(TeeAudioProcessor(spectrumSink)))
                    .build()
            }
        }

        val player = ExoPlayer.Builder(this, renderersFactory)
            .setMediaSourceFactory(mediaSourceFactory)
            .setAudioAttributes(audioAttributes, true)
            .setHandleAudioBecomingNoisy(true)
            .build()
            .apply {
                repeatMode = if (_repeatMode.value == AudioRepeatMode.ONE) {
                    Player.REPEAT_MODE_ONE
                } else {
                    Player.REPEAT_MODE_OFF
                }
            }

        player.addListener(
            object : Player.Listener {
                override fun onIsPlayingChanged(isPlaying: Boolean) {
                    if (!isPlaying) {
                        _spectrumBands.value = List(SPECTRUM_BAND_COUNT) { 0f }
                    }
                    syncPlaybackState(player)
                }

                override fun onPlaybackStateChanged(playbackState: Int) {
                    syncPlaybackState(player)
                    if (playbackState == Player.STATE_ENDED) {
                        if (_repeatMode.value == AudioRepeatMode.ONE) {
                            player.seekTo(0L)
                            player.play()
                            return
                        }
                        if (isInQueueMode()) {
                            if (!advanceQueueOnEnded(wrapAround = _repeatMode.value == AudioRepeatMode.ALL)) {
                                // Antrean habis
                                stopForegroundCompat(removeNotification = false)
                            }
                        }
                    }
                }

                override fun onMediaMetadataChanged(mediaMetadata: MediaMetadata) {
                    syncPlaybackState(player)
                }

                override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                    syncPlaybackState(player)
                }

                override fun onPlayerError(error: PlaybackException) {
                    val canSkipOnError = isInQueueMode() &&
                        advanceQueueOnEnded(wrapAround = _repeatMode.value == AudioRepeatMode.ALL && _audioQueue.value.size > 1)
                    if (canSkipOnError) {
                        return
                    }
                    stopForegroundCompat(removeNotification = true)
                    _playbackState.value = AudioPlaybackState(
                        infiniteRadioEnabled = _infiniteRadioEnabled.value,
                        repeatMode = _repeatMode.value,
                    )
                }
            }
        )

        exoPlayer = player
        activePlayer = player
        activeInstance = this

        val launchIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val sessionActivity = PendingIntent.getActivity(
            this,
            0,
            launchIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val artworkDataSourceFactory = DefaultDataSource.Factory(
            this,
            DynamicOkHttpDataSourceFactory(emptyMap()),
        )
        val bitmapLoader = CacheBitmapLoader(
            DataSourceBitmapLoader(
                DataSourceBitmapLoader.DEFAULT_EXECUTOR_SERVICE.get(),
                artworkDataSourceFactory,
            )
        )

        val sessionPlayer = QueueForwardingPlayer(player)
        val session = MediaSession.Builder(this, sessionPlayer)
            .setSessionActivity(sessionActivity)
            .setBitmapLoader(bitmapLoader)
            .build()
        mediaSession = session
        addSession(session)
    }

    private fun isInQueueMode(): Boolean {
        val queue = _audioQueue.value
        val idx = _currentQueueIndex.value
        return queue.isNotEmpty() && idx in queue.indices
    }

    private fun advanceQueueOnEnded(wrapAround: Boolean = _repeatMode.value == AudioRepeatMode.ALL): Boolean {
        val queue = _audioQueue.value
        if (queue.isEmpty()) return false
        val nextIdx = _currentQueueIndex.value + 1
        val targetIdx = when {
            nextIdx in queue.indices -> nextIdx
            wrapAround -> 0
            else -> return false
        }
        _currentQueueIndex.value = targetIdx
        playQueueIndexInternal(targetIdx)
        return true
    }

    private fun syncPlaybackState(player: ExoPlayer, resolving: Boolean = false) {
        val queue = _audioQueue.value
        val idx = _currentQueueIndex.value
        val inQueue = queue.isNotEmpty() && idx in queue.indices
        val queueItem = if (inQueue) queue[idx] else null

        val state = player.playbackState
        val item = player.currentMediaItem
        val repeatMode = _repeatMode.value
        if (!resolving && (state == Player.STATE_IDLE || item == null) && !inQueue) {
            _playbackState.value = AudioPlaybackState(
                infiniteRadioEnabled = _infiniteRadioEnabled.value,
                repeatMode = repeatMode,
            )
            return
        }

        val title = queueItem?.title?.takeIf { it.isNotBlank() }
            ?: player.mediaMetadata.title?.toString()?.takeIf { it.isNotBlank() }
            ?: item?.mediaMetadata?.title?.toString()
            ?: "Audio"
        val artist = queueItem?.artist.orEmpty()
        val mediaUri = queueItem?.localUri
            ?: queueItem?.sourceUrl
            ?: item?.localConfiguration?.uri?.toString().orEmpty()
        val thumbnailUrl = queueItem?.thumbnailUrl?.takeIf { it.isNotBlank() }
            ?: item?.mediaMetadata?.artworkUri?.toString()?.takeIf { it.isNotBlank() }
        val repeatAll = repeatMode == AudioRepeatMode.ALL

        _playbackState.value = AudioPlaybackState(
            isActive = true,
            isPlaying = !resolving && (player.isPlaying || (player.playWhenReady && state == Player.STATE_BUFFERING)),
            title = title,
            artist = artist,
            mediaUri = mediaUri,
            thumbnailUrl = thumbnailUrl,
            isQueueMode = inQueue,
            currentIndex = if (inQueue) idx else -1,
            queueSize = if (inQueue) queue.size else 0,
            hasNext = inQueue && (idx < queue.lastIndex || repeatAll),
            hasPrevious = inQueue && (idx > 0 || repeatAll),
            isResolvingTrack = resolving,
            infiniteRadioEnabled = _infiniteRadioEnabled.value,
            isRefillingRadio = refillJob?.isActive == true,
            repeatMode = repeatMode,
        )
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? {
        return mediaSession
    }

    @OptIn(UnstableApi::class)
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent == null) {
            if (!isPlaybackOngoing) {
                _playbackState.value = AudioPlaybackState(
                    infiniteRadioEnabled = _infiniteRadioEnabled.value,
                    repeatMode = _repeatMode.value,
                )
                stopSelf()
            }
            return START_NOT_STICKY
        }

        when (intent.action) {
            ACTION_STOP_AUDIO -> {
                stopAndClearPlayback()
                return START_NOT_STICKY
            }

            ACTION_PLAY_QUEUE_INDEX -> {
                val requestedIdx = intent.getIntExtra(EXTRA_QUEUE_INDEX, _currentQueueIndex.value)
                val queue = _audioQueue.value
                val safeIdx = if (requestedIdx in queue.indices) requestedIdx else _currentQueueIndex.value
                val item = queue.getOrNull(safeIdx)
                ensureForegroundStarted(item?.displayTitle ?: "Audio")
                if (item == null) {
                    _playbackState.value = AudioPlaybackState(infiniteRadioEnabled = _infiniteRadioEnabled.value)
                    stopForegroundCompat(removeNotification = true)
                    stopSelf()
                    return START_NOT_STICKY
                }
                _currentQueueIndex.value = safeIdx
                playQueueIndexInternal(safeIdx)
                return START_NOT_STICKY
            }

            ACTION_PLAY_AUDIO -> {
                resolveJob?.cancel()
                val title = intent.getStringExtra(EXTRA_TITLE) ?: "Audio"
                // Penuhi kontrak startForegroundService() secara sinkron sebelum operasi playback
                // yang bisa lambat/gagal sebelum MediaNotificationManager sempat mempromosikan service.
                ensureForegroundStarted(title)

                val uri = intent.data
                if (uri == null) {
                    _playbackState.value = AudioPlaybackState(infiniteRadioEnabled = _infiniteRadioEnabled.value)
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

                val artworkUri = intent.getStringExtra(EXTRA_THUMBNAIL_URI)
                    ?.takeIf { it.isNotBlank() }
                    ?.let { runCatching { Uri.parse(it) }.getOrNull() }

                val mediaItem = MediaItem.Builder()
                    .setUri(uri)
                    .setMediaMetadata(
                        MediaMetadata.Builder()
                            .setTitle(title)
                            .setDisplayTitle(title)
                            .apply {
                                if (artworkUri != null) setArtworkUri(artworkUri)
                            }
                            .build()
                    )
                    .build()

                _playbackState.value = AudioPlaybackState(
                    isActive = true,
                    isPlaying = true,
                    title = title,
                    mediaUri = uri.toString(),
                    thumbnailUrl = artworkUri?.toString(),
                    infiniteRadioEnabled = _infiniteRadioEnabled.value,
                    repeatMode = _repeatMode.value,
                )

                player?.apply {
                    setMediaItem(mediaItem)
                    prepare()
                    playWhenReady = true
                }
                return START_NOT_STICKY
            }

            else -> {
                val hasMedia = (exoPlayer?.mediaItemCount ?: 0) > 0 || isInQueueMode()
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

    private fun playQueueIndexInternal(index: Int) {
        val queue = _audioQueue.value
        val item = queue.getOrNull(index) ?: return
        val player = exoPlayer ?: return

        resolveJob?.cancel()
        maybeRefillInfiniteRadio(index)

        val localUri = item.localUri?.takeIf { it.isNotBlank() }
        if (localUri != null) {
            playResolvedUri(player, Uri.parse(localUri), item)
            return
        }

        val sourceUrl = item.sourceUrl
        val isYouTube = sourceUrl.contains("youtube.com", ignoreCase = true) ||
            sourceUrl.contains("youtu.be", ignoreCase = true)

        if (!isYouTube) {
            playResolvedUri(player, Uri.parse(sourceUrl), item)
            return
        }

        syncPlaybackState(player, resolving = true)
        resolveJob = serviceScope.launch {
            val resolvedStreamUrl = withContext(Dispatchers.IO) {
                try {
                    val extracted = YouTubeScraper().extract(sourceUrl).getOrNull()
                    extracted?.audioUrl ?: extracted?.downloadUrls?.firstOrNull()
                } catch (_: Exception) {
                    null
                }
            }
            if (_currentQueueIndex.value != index || _audioQueue.value.getOrNull(index)?.id != item.id) {
                return@launch
            }
            if (!resolvedStreamUrl.isNullOrBlank()) {
                playResolvedUri(player, Uri.parse(resolvedStreamUrl), item)
            } else {
                // Lagu gagal di-resolve -> otomatis lanjut ke lagu berikutnya jika tersedia
                if (!advanceQueueOnEnded()) {
                    syncPlaybackState(player, resolving = false)
                    stopForegroundCompat(removeNotification = true)
                    _playbackState.value = AudioPlaybackState(
                        infiniteRadioEnabled = _infiniteRadioEnabled.value,
                    )
                }
            }
        }
    }

    private fun playResolvedUri(player: ExoPlayer, uri: Uri, item: AudioQueueItem) {
        val artworkUri = item.thumbnailUrl
            ?.takeIf { it.isNotBlank() }
            ?.let { runCatching { Uri.parse(it) }.getOrNull() }
        val mediaItem = MediaItem.Builder()
            .setUri(uri)
            .setMediaMetadata(
                MediaMetadata.Builder()
                    .setTitle(item.title)
                    .setDisplayTitle(item.displayTitle)
                    .setArtist(item.artist)
                    .apply {
                        if (artworkUri != null) setArtworkUri(artworkUri)
                    }
                    .build()
            )
            .build()

        player.setMediaItem(mediaItem)
        player.prepare()
        player.playWhenReady = true
        syncPlaybackState(player, resolving = false)
    }

    private fun triggerInfiniteRadioRefillIfNeeded() {
        val idx = _currentQueueIndex.value
        if (idx in _audioQueue.value.indices) {
            maybeRefillInfiniteRadio(idx)
        }
    }

    private fun maybeRefillInfiniteRadio(currentIndex: Int) {
        if (!_infiniteRadioEnabled.value || _repeatMode.value == AudioRepeatMode.ONE) return
        val queue = _audioQueue.value
        val remaining = queue.lastIndex - currentIndex
        if (remaining > 2 || refillJob?.isActive == true || queue.isEmpty()) return

        _playbackState.value = _playbackState.value.copy(isRefillingRadio = true)
        refillJob = serviceScope.launch {
            try {
                val seedPool = queue.takeLast(minOf(3, queue.size))
                    .map { it.displayTitle }
                    .filter { it.isNotBlank() }
                if (seedPool.isEmpty()) return@launch

                val newTracks = withContext(Dispatchers.IO) {
                    try {
                        val excludeKeys = _audioQueue.value.map {
                            SmartRadioEngine.normalizeForDedupe(it.artist, it.title)
                        }.toSet()
                        val repo = (applicationContext as? SuzuApplication)?.downloadRepository
                            ?: com.suzu.downloader.data.repository.DownloadRepository(
                                AppDatabase.getInstance(applicationContext).downloadHistoryDao()
                            )
                        val history = repo.getAllHistoryList()
                        val disliked = MusicRadioRepository.dislikedArtists.value
                        SmartRadioEngine().generateRadio(
                            rawSeeds = seedPool,
                            localHistory = history,
                            excludeTrackKeys = excludeKeys,
                            dislikedArtists = disliked,
                            limit = 8,
                            resolveYouTubeLinks = true,
                        )
                    } catch (_: Exception) {
                        emptyList()
                    }
                }
                if (_infiniteRadioEnabled.value && newTracks.isNotEmpty() && isInQueueMode()) {
                    enqueueAll(this@PlaybackService, newTracks)
                }
            } finally {
                _playbackState.value = _playbackState.value.copy(isRefillingRadio = false)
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

    private fun stopAndClearPlayback() {
        resolveJob?.cancel()
        refillJob?.cancel()
        _audioQueue.value = emptyList()
        _currentQueueIndex.value = -1
        _playbackState.value = AudioPlaybackState(
            infiniteRadioEnabled = _infiniteRadioEnabled.value,
            repeatMode = _repeatMode.value,
        )
        _spectrumBands.value = List(SPECTRUM_BAND_COUNT) { 0f }
        exoPlayer?.stop()
        stopForegroundCompat(removeNotification = true)
        stopSelf()
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        stopAndClearPlayback()
        super.onTaskRemoved(rootIntent)
    }

    override fun onDestroy() {
        resolveJob?.cancel()
        refillJob?.cancel()
        serviceScope.cancel()
        _playbackState.value = AudioPlaybackState(
            infiniteRadioEnabled = _infiniteRadioEnabled.value,
            repeatMode = _repeatMode.value,
        )
        _spectrumBands.value = List(SPECTRUM_BAND_COUNT) { 0f }
        stopForegroundCompat(removeNotification = true)
        activeInstance = null
        activePlayer = null
        mediaSession?.run {
            player.release()
            release()
            mediaSession = null
        }
        exoPlayer = null
        super.onDestroy()
    }

    @OptIn(UnstableApi::class)
    private inner class QueueForwardingPlayer(delegate: ExoPlayer) : ForwardingPlayer(delegate) {
        override fun getAvailableCommands(): Player.Commands {
            val builder = super.getAvailableCommands().buildUpon()
            if (isInQueueMode()) {
                if (hasNextMediaItem()) {
                    builder.add(COMMAND_SEEK_TO_NEXT)
                    builder.add(COMMAND_SEEK_TO_NEXT_MEDIA_ITEM)
                } else {
                    builder.remove(COMMAND_SEEK_TO_NEXT)
                    builder.remove(COMMAND_SEEK_TO_NEXT_MEDIA_ITEM)
                }
                if (hasPreviousMediaItem()) {
                    builder.add(COMMAND_SEEK_TO_PREVIOUS)
                    builder.add(COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM)
                }
            }
            return builder.build()
        }

        override fun isCommandAvailable(command: Int): Boolean {
            if (isInQueueMode()) {
                when (command) {
                    COMMAND_SEEK_TO_NEXT, COMMAND_SEEK_TO_NEXT_MEDIA_ITEM -> return hasNextMediaItem()
                    COMMAND_SEEK_TO_PREVIOUS, COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM -> return hasPreviousMediaItem()
                }
            }
            return super.isCommandAvailable(command)
        }

        override fun hasNextMediaItem(): Boolean {
            return if (isInQueueMode()) {
                _currentQueueIndex.value < _audioQueue.value.lastIndex ||
                    (_repeatMode.value == AudioRepeatMode.ALL && _audioQueue.value.isNotEmpty())
            } else {
                super.hasNextMediaItem()
            }
        }

        override fun hasPreviousMediaItem(): Boolean {
            return if (isInQueueMode()) {
                _currentQueueIndex.value > 0 ||
                    (_repeatMode.value == AudioRepeatMode.ALL && _audioQueue.value.isNotEmpty()) ||
                    currentPosition > 3000L
            } else {
                super.hasPreviousMediaItem()
            }
        }

        override fun seekToNext() {
            if (isInQueueMode()) {
                advanceQueueOnEnded()
            } else {
                super.seekToNext()
            }
        }

        override fun seekToNextMediaItem() {
            if (isInQueueMode()) {
                advanceQueueOnEnded()
            } else {
                super.seekToNextMediaItem()
            }
        }

        override fun seekToPrevious() {
            if (isInQueueMode()) {
                skipToPrevious(this@PlaybackService)
            } else {
                super.seekToPrevious()
            }
        }

        override fun seekToPreviousMediaItem() {
            if (isInQueueMode()) {
                skipToPrevious(this@PlaybackService)
            } else {
                super.seekToPreviousMediaItem()
            }
        }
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

/**
 * Menganalisis sampel PCM dari Media3 ExoPlayer secara real-time menjadi 24 pita spektrum
 * menggunakan Goertzel FFT ber-window tanpa subsampling/aliasing dan kompensasi treble-tilt
 * agar gerakan spektrum terasa responsif dari bass hingga frekuensi tinggi.
 */
@OptIn(UnstableApi::class)
private class SpectrumAudioBufferSink(
    private val shouldAnalyze: () -> Boolean,
    private val onBandsComputed: (List<Float>) -> Unit,
) : TeeAudioProcessor.AudioBufferSink {

    private var sampleRateHz: Int = 44100
    private var channelCount: Int = 2
    private var encoding: Int = C.ENCODING_PCM_16BIT
    private var lastEmitMs: Long = 0L
    private val smoothed = FloatArray(BAND_COUNT)
    private val monoRing = FloatArray(FFT_WINDOW)
    private val windowed = FloatArray(FFT_WINDOW)
    private var ringPos: Int = 0
    private var ringFilled: Int = 0
    private var adaptivePeak: Float = 0.30f

    private var coeffSampleRate: Int = -1
    private val goertzelCoeffs = FloatArray(BAND_COUNT)
    private val hannWindow = FloatArray(FFT_WINDOW) { i ->
        0.5f * (1f - cos(2.0 * PI * i / (FFT_WINDOW - 1)).toFloat())
    }

    init {
        recomputeCoeffs(sampleRateHz)
    }

    private fun recomputeCoeffs(rate: Int) {
        coeffSampleRate = rate
        for (b in 0 until BAND_COUNT) {
            val targetFreq = BAND_FREQS[b].coerceAtMost(rate * 0.46f)
            val omega = 2.0 * PI * targetFreq / rate
            goertzelCoeffs[b] = (2.0 * cos(omega)).toFloat()
        }
    }

    override fun flush(sampleRateHz: Int, channelCount: Int, encoding: Int) {
        this.sampleRateHz = sampleRateHz.coerceAtLeast(8000)
        this.channelCount = channelCount.coerceAtLeast(1)
        this.encoding = encoding
        if (coeffSampleRate != this.sampleRateHz) {
            recomputeCoeffs(this.sampleRateHz)
        }
        ringPos = 0
        ringFilled = 0
        adaptivePeak = 0.30f
        monoRing.fill(0f)
        smoothed.fill(0f)
    }

    override fun handleBuffer(buffer: ByteBuffer) {
        if (!shouldAnalyze()) return
        val bytesPerSample = when (encoding) {
            C.ENCODING_PCM_16BIT -> 2
            C.ENCODING_PCM_FLOAT -> 4
            else -> return
        }
        val frameBytes = bytesPerSample * channelCount
        val availableFrames = buffer.remaining() / frameBytes
        if (availableFrames <= 0) return

        val view = buffer.duplicate().order(ByteOrder.LITTLE_ENDIAN)
        val basePos = view.position()
        val framesToCopy = minOf(availableFrames, FFT_WINDOW)
        val startFrame = availableFrames - framesToCopy

        for (i in 0 until framesToCopy) {
            val frameOffset = basePos + (startFrame + i) * frameBytes
            var sum = 0f
            for (ch in 0 until channelCount) {
                val sampleOffset = frameOffset + ch * bytesPerSample
                val sample = if (encoding == C.ENCODING_PCM_16BIT) {
                    view.getShort(sampleOffset) / 32768f
                } else {
                    view.getFloat(sampleOffset).coerceIn(-1f, 1f)
                }
                sum += sample
            }
            monoRing[ringPos] = sum / channelCount
            ringPos = (ringPos + 1) % FFT_WINDOW
        }
        ringFilled = (ringFilled + framesToCopy).coerceAtMost(FFT_WINDOW)
        if (ringFilled < FFT_WINDOW) return

        val now = android.os.SystemClock.elapsedRealtime()
        if (now - lastEmitMs < EMIT_INTERVAL_MS) return
        lastEmitMs = now

        for (i in 0 until FFT_WINDOW) {
            val idx = (ringPos + i) % FFT_WINDOW
            windowed[i] = monoRing[idx] * hannWindow[i]
        }

        val normFactor = FFT_WINDOW * 0.25f
        val weighted = FloatArray(BAND_COUNT)
        var frameMax = 0f
        for (b in 0 until BAND_COUNT) {
            val coeff = goertzelCoeffs[b]
            var s1 = 0f
            var s2 = 0f
            for (i in 0 until FFT_WINDOW) {
                val s0 = windowed[i] + coeff * s1 - s2
                s2 = s1
                s1 = s0
            }
            val power = (s1 * s1 + s2 * s2 - coeff * s1 * s2).coerceAtLeast(0f)
            val mag = (sqrt(power) / normFactor) * BAND_GAINS[b]
            weighted[b] = mag
            if (mag > frameMax) frameMax = mag
        }

        // Pelacakan puncak adaptif supaya lagu pelan maupun keras tetap berayun penuh
        adaptivePeak = maxOf(
            0.22f,
            frameMax * 0.22f + adaptivePeak * 0.78f,
        )
        val logDenom = ln(1.0 + 1.45 * 4.2).toFloat()

        val out = ArrayList<Float>(BAND_COUNT)
        for (b in 0 until BAND_COUNT) {
            val rel = (weighted[b] / adaptivePeak).coerceIn(0f, 1.45f)
            val shaped = (ln(1.0 + rel * 4.2).toFloat() / logDenom)
                .let { if (it < 0.04f) 0f else it }
                .coerceIn(0f, 1f)
            val alpha = if (shaped > smoothed[b]) 0.74f else 0.28f
            smoothed[b] = (smoothed[b] * (1f - alpha) + shaped * alpha).coerceIn(0f, 1f)
            out.add(smoothed[b])
        }
        onBandsComputed(out)
    }

    private companion object {
        const val BAND_COUNT = PlaybackService.SPECTRUM_BAND_COUNT
        const val FFT_WINDOW = 512
        const val EMIT_INTERVAL_MS = 33L
        val BAND_FREQS = floatArrayOf(
            55f, 75f, 100f, 130f,
            170f, 220f, 290f, 380f,
            490f, 630f, 810f, 1050f,
            1350f, 1750f, 2250f, 2900f,
            3700f, 4700f, 5900f, 7300f,
            8800f, 10400f, 12000f, 14000f,
        )
        // Kompensasi peluruhan spektral musik alami (~3-5 dB/oktaf) agar mid-treble ikut aktif
        val BAND_GAINS = floatArrayOf(
            0.90f, 0.95f, 1.00f, 1.08f,
            1.18f, 1.30f, 1.45f, 1.62f,
            1.80f, 2.00f, 2.22f, 2.45f,
            2.70f, 2.95f, 3.20f, 3.45f,
            3.70f, 3.95f, 4.15f, 4.35f,
            4.55f, 4.75f, 4.95f, 5.15f,
        )
    }
}
