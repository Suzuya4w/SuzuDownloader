package com.suzu.downloader.service

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.os.SystemClock
import android.view.KeyEvent
import android.widget.Toast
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
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.exoplayer.audio.TeeAudioProcessor
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy
import androidx.media3.session.CacheBitmapLoader
import androidx.media3.session.DefaultMediaNotificationProvider
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import com.suzu.downloader.MainActivity
import com.suzu.downloader.R
import com.suzu.downloader.SuzuApplication
import com.suzu.downloader.data.local.AppDatabase
import com.suzu.downloader.data.model.AudioQueueItem
import com.suzu.downloader.data.model.AudioStreamStats
import com.suzu.downloader.data.model.RadioMood
import com.suzu.downloader.data.model.SponsorSegment
import com.suzu.downloader.data.model.SupportedPlatform
import com.suzu.downloader.music.SponsorBlockClient
import com.suzu.downloader.data.network.DualNetworkDataSourceFactory
import com.suzu.downloader.data.network.NetworkClientProvider
import com.suzu.downloader.data.preferences.UserPreferencesRepository
import com.suzu.downloader.data.repository.MusicRadioRepository
import com.suzu.downloader.music.SmartRadioEngine
import com.suzu.downloader.scraper.PlatformDetector
import com.suzu.downloader.notification.NotificationDismissReceiver
import com.suzu.downloader.scraper.TikTokScraper
import com.suzu.downloader.scraper.YouTubeScraper
import com.suzu.downloader.util.BatteryOptimizationHelper
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.sqrt

enum class AudioRepeatMode {
    OFF,
    ALL,
    ONE,
    SELECTED,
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
    val repeatTargetIds: Set<String> = emptySet(),
    val remainingRepeats: Int? = null,
    val durationHintMs: Long = 0L,
)

data class SleepTimerState(
    val isActive: Boolean = false,
    val remainingMs: Long = 0L,
    val endOfTrack: Boolean = false,
)

data class QueueUndoSnapshot(
    val queue: List<AudioQueueItem>,
    val currentIndex: Int,
    val repeatMode: AudioRepeatMode,
    val repeatTargetIds: Set<String>,
    val remainingRepeats: Int?,
    val wasCurrentTrackReplaced: Boolean,
    val previousPositionMs: Long,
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
    private var retryJob: Job? = null
    private var sleepTimerJob: Job? = null
    private var sponsorFetchJob: Job? = null
    private var sponsorMonitorJob: Job? = null
    private var sponsorBannerClearJob: Job? = null
    private val autoSkippedSponsorUuids = ConcurrentHashMap.newKeySet<String>()
    private var currentTrackRetryKey: String? = null
    private var currentTrackRetryCount: Int = 0
    private val spectrumDelayQueue = SpectrumDelayQueue()
    private val spectrumWakeSignal = Channel<Unit>(Channel.CONFLATED)
    private val spectrumEmitLock = Any()
    private var spectrumEmitterJob: Job? = null
    private var audioDeviceManager: AudioManager? = null
    private var audioDeviceCallback: AudioDeviceCallback? = null
    @Volatile
    private var estimatedOutputLatencyMs: Long = SPEAKER_OUTPUT_LATENCY_MS
    @Volatile
    private var spectrumLatencyOffsetMs: Long = 0L
    @Volatile
    private var isAudioActivelyPlaying: Boolean = false
    private var mediaAudioAttributes: AudioAttributes? = null
    @Volatile
    private var currentAudioMixModeEnabled: Boolean = false
    @Volatile
    private var audioFocusBypassForMusicSearch: Boolean = false

    private var screenStateReceiver: BroadcastReceiver? = null

    companion object {
        const val CHANNEL_ID = "suzu_media_playback_channel"
        const val BATTERY_ALERT_CHANNEL_ID = "suzu_battery_alert_channel"
        private const val PLAYBACK_NOTIFICATION_ID = 1500
        const val BATTERY_WARNING_NOTIFICATION_ID = 1501
        const val ACTION_DISMISS_BATTERY_WARNING = "com.suzu.downloader.ACTION_DISMISS_BATTERY_WARNING"
        const val EXTRA_REQUEST_BATTERY_OPTIMIZATION = "EXTRA_REQUEST_BATTERY_OPTIMIZATION"
        private const val BATTERY_WARNING_COOLDOWN_MS = 24L * 60L * 60L * 1000L
        private const val ACTION_PLAY_AUDIO = "ACTION_PLAY_AUDIO"
        private const val ACTION_PLAY_QUEUE_INDEX = "ACTION_PLAY_QUEUE_INDEX"
        private const val ACTION_STOP_AUDIO = "ACTION_STOP_AUDIO"
        private const val EXTRA_TITLE = "EXTRA_TITLE"
        private const val EXTRA_THUMBNAIL_URI = "EXTRA_THUMBNAIL_URI"
        private const val EXTRA_SOURCE_URL = "EXTRA_SOURCE_URL"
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

        private val _repeatTargetIds = MutableStateFlow<Set<String>>(emptySet())
        val repeatTargetIds: StateFlow<Set<String>> = _repeatTargetIds.asStateFlow()

        private val _remainingRepeats = MutableStateFlow<Int?>(null)
        val remainingRepeats: StateFlow<Int?> = _remainingRepeats.asStateFlow()

        private val _sleepTimerState = MutableStateFlow(SleepTimerState())
        val sleepTimerState: StateFlow<SleepTimerState> = _sleepTimerState.asStateFlow()

        private val _sponsorSegments = MutableStateFlow<List<SponsorSegment>>(emptyList())
        val sponsorSegments: StateFlow<List<SponsorSegment>> = _sponsorSegments.asStateFlow()

        private val _activeAutoSkippedSegment = MutableStateFlow<SponsorSegment?>(null)
        val activeAutoSkippedSegment: StateFlow<SponsorSegment?> = _activeAutoSkippedSegment.asStateFlow()

        private val _isSearchingMusic = MutableStateFlow(false)
        val isSearchingMusic: StateFlow<Boolean> = _isSearchingMusic.asStateFlow()

        /**
         * Menonaktifkan penanganan Audio Focus otomatis secara sementara saat Google Sound Search /
         * Shazam dibuka, lalu mengembalikannya sesuai preferensi `AudioMixMode` pengguna.
         */
        fun setSearchingMusicMode(searching: Boolean) {
            _isSearchingMusic.value = searching
            activeInstance?.let { inst ->
                inst.audioFocusBypassForMusicSearch = searching
                inst.applyEffectiveAudioFocus()
            }
        }

        fun isSponsorSegmentHandled(uuid: String): Boolean {
            return activeInstance?.autoSkippedSponsorUuids?.contains(uuid) == true
        }

        fun skipSponsorSegmentNow(segment: SponsorSegment) {
            val inst = activeInstance ?: return
            inst.autoSkippedSponsorUuids.add(segment.uuid)
            activePlayer?.seekTo(segment.endMs)
            _activeAutoSkippedSegment.value = null
        }

        fun undoAutoSkipSponsorSegment(segment: SponsorSegment) {
            val inst = activeInstance ?: return
            inst.autoSkippedSponsorUuids.add(segment.uuid)
            activePlayer?.seekTo(segment.startMs)
            _activeAutoSkippedSegment.value = null
        }

        @Volatile
        private var sleepTimerDeadlineElapsedMs: Long = 0L

        data class RadioSessionContext(
            val anchorSeeds: List<String> = emptyList(),
            val anchorVideoIds: List<String> = emptyList(),
            val continuationToken: String? = null,
            val playlistId: String? = null,
            val visitorData: String? = null,
            val relatedBrowseId: String? = null,
        )

        @Volatile
        private var activeRadioSession: RadioSessionContext? = null

        fun updateRadioSession(
            anchorSeeds: List<String>,
            anchorVideoIds: List<String>,
            continuationToken: String?,
            playlistId: String?,
            visitorData: String?,
            relatedBrowseId: String?,
        ) {
            activeRadioSession = RadioSessionContext(
                anchorSeeds = anchorSeeds,
                anchorVideoIds = anchorVideoIds,
                continuationToken = continuationToken,
                playlistId = playlistId,
                visitorData = visitorData,
                relatedBrowseId = relatedBrowseId,
            )
        }

        fun clearRadioSessionContinuation() {
            activeRadioSession = activeRadioSession?.copy(continuationToken = null)
        }

        const val SPECTRUM_BAND_COUNT = 24
        private const val SPEAKER_OUTPUT_LATENCY_MS = 35L
        private const val WIRED_OUTPUT_LATENCY_MS = 25L
        private const val BLE_AUDIO_OUTPUT_LATENCY_MS = 140L
        private const val HEARING_AID_OUTPUT_LATENCY_MS = 160L
        private const val BLUETOOTH_A2DP_OUTPUT_LATENCY_MS = 180L

        internal fun resolveEffectiveLatencyMs(baseLatencyMs: Long, offsetMs: Long): Long =
            maxOf(0L, baseLatencyMs + offsetMs)

        fun getCurrentOutputLatencyMs(): Long {
            val inst = activeInstance ?: return SPEAKER_OUTPUT_LATENCY_MS
            return resolveEffectiveLatencyMs(inst.estimatedOutputLatencyMs, inst.spectrumLatencyOffsetMs)
        }

        /**
         * Membaca metrik teknis pemutaran audio terkini dari ExoPlayer untuk dialog "Stats for Nerds".
         */
        @OptIn(UnstableApi::class)
        fun getActiveAudioStats(): AudioStreamStats? {
            val player = activePlayer ?: return null
            val st = _playbackState.value
            if (!st.isActive) return null
            val fmt = player.audioFormat
            val mime = fmt?.sampleMimeType ?: fmt?.containerMimeType ?: "unknown"
            val codecLabel = when {
                mime.contains("opus", ignoreCase = true) -> "Opus"
                mime.contains("mp4a", ignoreCase = true) || mime.contains("aac", ignoreCase = true) -> "AAC"
                mime.contains("mpeg", ignoreCase = true) || mime.contains("mp3", ignoreCase = true) -> "MP3"
                mime.contains("flac", ignoreCase = true) -> "FLAC"
                mime.contains("vorbis", ignoreCase = true) -> "Vorbis"
                mime.contains("raw", ignoreCase = true) -> "PCM"
                else -> fmt?.codecs?.takeIf { it.isNotBlank() } ?: mime
            }
            val rawBitrate = fmt?.bitrate?.takeIf { it > 0 } ?: fmt?.averageBitrate?.takeIf { it > 0 }
            val bitrateKbps = rawBitrate?.let { (it / 1000).coerceAtLeast(1) }
            val sampleRateHz = fmt?.sampleRate?.takeIf { it > 0 }
            val channelCount = fmt?.channelCount?.takeIf { it > 0 }
            val bufferedMs = (player.bufferedPosition - player.currentPosition).coerceAtLeast(0L)
            val currentUri = player.currentMediaItem?.localConfiguration?.uri
            val scheme = currentUri?.scheme?.lowercase().orEmpty()
            val isOffline = scheme == "file" || scheme == "content"
            val host = if (isOffline) {
                "Local Storage"
            } else {
                currentUri?.host?.takeIf { it.isNotBlank() } ?: "Remote Stream"
            }
            return AudioStreamStats(
                title = st.title,
                artist = st.artist,
                isOffline = isOffline,
                codecLabel = codecLabel,
                mimeType = mime,
                bitrateKbps = bitrateKbps,
                sampleRateHz = sampleRateHz,
                channelCount = channelCount,
                bufferedMs = bufferedMs,
                outputLatencyMs = getCurrentOutputLatencyMs(),
                streamHost = host,
                audioSessionId = player.audioSessionId,
            )
        }

        internal fun estimateOutputLatencyMs(devices: List<AudioDeviceInfo>): Long {
            var hasBleAudio = false
            var hasHearingAid = false
            var hasWiredOrUsb = false
            for (device in devices) {
                if (!device.isSink) continue
                when (device.type) {
                    AudioDeviceInfo.TYPE_BLUETOOTH_A2DP -> return BLUETOOTH_A2DP_OUTPUT_LATENCY_MS
                    AudioDeviceInfo.TYPE_HEARING_AID -> hasHearingAid = true
                    AudioDeviceInfo.TYPE_WIRED_HEADSET,
                    AudioDeviceInfo.TYPE_WIRED_HEADPHONES,
                    AudioDeviceInfo.TYPE_USB_HEADSET,
                    AudioDeviceInfo.TYPE_USB_DEVICE -> hasWiredOrUsb = true
                    else -> {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                            (device.type == AudioDeviceInfo.TYPE_BLE_HEADSET ||
                                device.type == AudioDeviceInfo.TYPE_BLE_SPEAKER ||
                                (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                                    device.type == AudioDeviceInfo.TYPE_BLE_BROADCAST))
                        ) {
                            hasBleAudio = true
                        }
                    }
                }
            }
            return when {
                hasBleAudio -> BLE_AUDIO_OUTPUT_LATENCY_MS
                hasHearingAid -> HEARING_AID_OUTPUT_LATENCY_MS
                hasWiredOrUsb -> WIRED_OUTPUT_LATENCY_MS
                else -> SPEAKER_OUTPUT_LATENCY_MS
            }
        }

        private val _spectrumBands = MutableStateFlow(List(SPECTRUM_BAND_COUNT) { 0f })
        val spectrumBands: StateFlow<List<Float>> = _spectrumBands.asStateFlow()

        fun startAudioPlayback(
            context: Context,
            uri: Uri,
            title: String,
            headersJson: String? = null,
            thumbnailUri: String? = null,
            sourceUrl: String? = null,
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
                if (!sourceUrl.isNullOrBlank()) {
                    putExtra(EXTRA_SOURCE_URL, sourceUrl)
                }
            }
            startForegroundCompat(context, intent)
        }

        fun playQueue(
            context: Context,
            items: List<AudioQueueItem>,
            startIndex: Int = 0,
            preserveRadioSession: Boolean = false,
        ) {
            if (items.isEmpty()) return
            if (!preserveRadioSession) {
                activeRadioSession = null
            }
            val safeIdx = startIndex.coerceIn(0, items.lastIndex)
            if (_repeatMode.value == AudioRepeatMode.SELECTED) {
                val validIds = items.map { it.id }.toSet()
                val kept = _repeatTargetIds.value.intersect(validIds)
                if (kept.isEmpty()) {
                    _repeatTargetIds.value = emptySet()
                    _repeatMode.value = AudioRepeatMode.OFF
                } else {
                    _repeatTargetIds.value = kept
                }
            }
            _audioQueue.value = items
            _currentQueueIndex.value = safeIdx
            syncExoRepeatMode(activePlayer)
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
            val existingUrls = queue.map { it.sourceUrl }.filter { it.isNotBlank() }.toMutableSet()
            val existingVideoIds = queue.mapNotNull { YouTubeScraper.extractVideoId(it.sourceUrl) }.toMutableSet()
            val existingTrackKeys = queue.mapNotNull { track ->
                val key = SmartRadioEngine.normalizeForDedupe(track.artist, track.title)
                key.takeIf { it.first.isNotBlank() && it.second.isNotBlank() }
            }.toMutableSet()

            val uniqueNew = mutableListOf<AudioQueueItem>()
            for (cand in items) {
                val urlDup = cand.sourceUrl.isNotBlank() && cand.sourceUrl in existingUrls
                val vid = YouTubeScraper.extractVideoId(cand.sourceUrl)
                val vidDup = vid != null && vid in existingVideoIds
                val trackKey = SmartRadioEngine.normalizeForDedupe(cand.artist, cand.title)
                val keyDup = trackKey.first.isNotBlank() && trackKey.second.isNotBlank() && trackKey in existingTrackKeys
                if (urlDup || vidDup || keyDup) continue

                if (cand.sourceUrl.isNotBlank()) existingUrls.add(cand.sourceUrl)
                if (vid != null) existingVideoIds.add(vid)
                if (trackKey.first.isNotBlank() && trackKey.second.isNotBlank()) existingTrackKeys.add(trackKey)
                uniqueNew.add(cand)
            }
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
            syncExoRepeatMode(activePlayer)
            dispatchPlayQueueIndex(context, index)
        }

        private fun findNextSelectedQueueIndex(
            queue: List<AudioQueueItem>,
            currentIdx: Int,
            targetIds: Set<String>,
        ): Int? {
            if (queue.isEmpty() || targetIds.isEmpty()) return null
            for (offset in 1..queue.size) {
                val cand = (currentIdx + offset) % queue.size
                if (queue[cand].id in targetIds) return cand
            }
            return null
        }

        private fun findPrevSelectedQueueIndex(
            queue: List<AudioQueueItem>,
            currentIdx: Int,
            targetIds: Set<String>,
        ): Int? {
            if (queue.isEmpty() || targetIds.isEmpty()) return null
            for (offset in 1..queue.size) {
                val cand = ((currentIdx - offset) % queue.size + queue.size) % queue.size
                if (queue[cand].id in targetIds) return cand
            }
            return null
        }

        private fun recordManualSkipSignalIfApplicable() {
            val player = activePlayer ?: return
            val queue = _audioQueue.value
            val currentItem = queue.getOrNull(_currentQueueIndex.value) ?: return
            if (_playbackState.value.isResolvingTrack) return
            val posMs = player.currentPosition
            val durMs = player.duration.takeIf { it > 0L }
                ?: currentItem.durationSec?.takeIf { it > 0 }?.toLong()?.times(1000L)
                ?: 0L
            // Skip cepat (didengar 1.5–20 detik lalu di-skip) -> penalti sementara untuk artis tersebut di sesi radio
            if (posMs in 1_500L..20_000L && (durMs == 0L || posMs < durMs * 0.35)) {
                MusicRadioRepository.recordQuickSkip(currentItem.artist)
            } else if (durMs >= 45_000L && posMs >= durMs * 0.75) {
                MusicRadioRepository.recordFullPlay(currentItem.artist)
            }
        }

        fun skipToNext(context: Context): Boolean {
            val queue = _audioQueue.value
            if (queue.isEmpty()) return false
            recordManualSkipSignalIfApplicable()
            val currentIdx = _currentQueueIndex.value
            val targetIdx = if (_repeatMode.value == AudioRepeatMode.SELECTED) {
                val selectedNext = findNextSelectedQueueIndex(queue, currentIdx, _repeatTargetIds.value)
                selectedNext ?: run {
                    val nextIdx = currentIdx + 1
                    if (nextIdx in queue.indices) nextIdx else return false
                }
            } else {
                val nextIdx = currentIdx + 1
                when {
                    nextIdx in queue.indices -> nextIdx
                    _repeatMode.value == AudioRepeatMode.ALL -> 0
                    else -> return false
                }
            }
            _currentQueueIndex.value = targetIdx
            syncExoRepeatMode(activePlayer)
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
            val currentIdx = _currentQueueIndex.value
            val targetIdx = if (_repeatMode.value == AudioRepeatMode.SELECTED) {
                val selectedPrev = findPrevSelectedQueueIndex(queue, currentIdx, _repeatTargetIds.value)
                selectedPrev ?: run {
                    val prevIdx = currentIdx - 1
                    if (prevIdx in queue.indices) prevIdx else return false
                }
            } else {
                val prevIdx = currentIdx - 1
                when {
                    prevIdx in queue.indices -> prevIdx
                    _repeatMode.value == AudioRepeatMode.ALL -> queue.lastIndex
                    else -> return false
                }
            }
            _currentQueueIndex.value = targetIdx
            syncExoRepeatMode(activePlayer)
            dispatchPlayQueueIndex(context, targetIdx)
            return true
        }

        fun removeQueueItem(context: Context, index: Int) {
            val queue = _audioQueue.value
            if (index !in queue.indices) return
            val removedId = queue[index].id
            val currentIdx = _currentQueueIndex.value
            val mutable = queue.toMutableList()
            mutable.removeAt(index)
            if (mutable.isEmpty()) {
                _audioQueue.value = emptyList()
                _currentQueueIndex.value = -1
                stopPlayback(context)
                return
            }
            if (_repeatMode.value == AudioRepeatMode.SELECTED) {
                val updatedTargets = _repeatTargetIds.value - removedId
                _repeatTargetIds.value = updatedTargets
                if (updatedTargets.none { id -> mutable.any { it.id == id } }) {
                    _repeatTargetIds.value = emptySet()
                    _repeatMode.value = AudioRepeatMode.OFF
                }
            }
            _audioQueue.value = mutable
            when {
                index < currentIdx -> {
                    _currentQueueIndex.value = currentIdx - 1
                    syncExoRepeatMode(activePlayer)
                    refreshQueueStateMetadata()
                }
                index == currentIdx -> {
                    val nextIdx = currentIdx.coerceIn(0, mutable.lastIndex)
                    _currentQueueIndex.value = nextIdx
                    syncExoRepeatMode(activePlayer)
                    dispatchPlayQueueIndex(context, nextIdx)
                }
                else -> {
                    syncExoRepeatMode(activePlayer)
                    refreshQueueStateMetadata()
                }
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

        private fun syncExoRepeatMode(player: ExoPlayer?) {
            val mode = _repeatMode.value
            val isFinite = _remainingRepeats.value != null
            val queue = _audioQueue.value
            val targetIds = _repeatTargetIds.value
            val currentId = queue.getOrNull(_currentQueueIndex.value)?.id
            val isSingleSelectedActive = mode == AudioRepeatMode.SELECTED &&
                queue.count { it.id in targetIds } == 1 &&
                currentId != null &&
                currentId in targetIds
            player?.repeatMode = if (!isFinite && (mode == AudioRepeatMode.ONE || isSingleSelectedActive)) {
                Player.REPEAT_MODE_ONE
            } else {
                Player.REPEAT_MODE_OFF
            }
        }

        fun setRepeatMode(mode: AudioRepeatMode, repeatLimit: Int? = _remainingRepeats.value) {
            if (mode == AudioRepeatMode.OFF) {
                _repeatTargetIds.value = emptySet()
                _remainingRepeats.value = null
            } else {
                if (mode != AudioRepeatMode.SELECTED) {
                    _repeatTargetIds.value = emptySet()
                }
                _remainingRepeats.value = repeatLimit?.takeIf { it > 0 }
            }
            _repeatMode.value = mode
            syncExoRepeatMode(activePlayer)
            if (mode == AudioRepeatMode.ONE || mode == AudioRepeatMode.SELECTED) {
                activeInstance?.refillJob?.cancel()
            } else {
                activeInstance?.triggerInfiniteRadioRefillIfNeeded()
            }
            _playbackState.value = _playbackState.value.copy(
                repeatMode = mode,
                repeatTargetIds = _repeatTargetIds.value,
                remainingRepeats = _remainingRepeats.value,
                isRefillingRadio = if (mode == AudioRepeatMode.ONE || mode == AudioRepeatMode.SELECTED) {
                    false
                } else {
                    _playbackState.value.isRefillingRadio
                },
            )
            refreshQueueStateMetadata()
        }

        fun setRepeatLimit(limit: Int?) {
            if (_repeatMode.value == AudioRepeatMode.OFF) return
            _remainingRepeats.value = limit?.takeIf { it > 0 }
            syncExoRepeatMode(activePlayer)
            _playbackState.value = _playbackState.value.copy(remainingRepeats = _remainingRepeats.value)
            refreshQueueStateMetadata()
        }

        fun setRepeatSelectedTracks(
            context: Context,
            targetIds: Set<String>,
            repeatLimit: Int? = _remainingRepeats.value,
        ) {
            val queue = _audioQueue.value
            val validIds = queue.map { it.id }.filter { it in targetIds }.toSet()
            if (validIds.isEmpty()) {
                setRepeatMode(AudioRepeatMode.OFF)
                return
            }
            _repeatTargetIds.value = validIds
            _repeatMode.value = AudioRepeatMode.SELECTED
            _remainingRepeats.value = repeatLimit?.takeIf { it > 0 }
            activeInstance?.refillJob?.cancel()

            val currentIdx = _currentQueueIndex.value
            val currentId = queue.getOrNull(currentIdx)?.id
            if (currentId == null || currentId !in validIds) {
                val firstTargetIdx = queue.indexOfFirst { it.id in validIds }
                if (firstTargetIdx >= 0) {
                    _currentQueueIndex.value = firstTargetIdx
                    syncExoRepeatMode(activePlayer)
                    dispatchPlayQueueIndex(context, firstTargetIdx)
                    return
                }
            }
            syncExoRepeatMode(activePlayer)
            _playbackState.value = _playbackState.value.copy(
                repeatMode = AudioRepeatMode.SELECTED,
                repeatTargetIds = validIds,
                remainingRepeats = _remainingRepeats.value,
                isRefillingRadio = false,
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
                    AudioRepeatMode.ONE, AudioRepeatMode.SELECTED -> AudioRepeatMode.OFF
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

        fun captureQueueSnapshot(wasCurrentTrackReplaced: Boolean): QueueUndoSnapshot {
            return QueueUndoSnapshot(
                queue = _audioQueue.value,
                currentIndex = _currentQueueIndex.value,
                repeatMode = _repeatMode.value,
                repeatTargetIds = _repeatTargetIds.value,
                remainingRepeats = _remainingRepeats.value,
                wasCurrentTrackReplaced = wasCurrentTrackReplaced,
                previousPositionMs = activePlayer?.currentPosition?.coerceAtLeast(0L) ?: 0L,
            )
        }

        fun restoreQueueSnapshot(
            context: Context,
            snapshot: QueueUndoSnapshot,
            unblockArtist: String? = null,
        ) {
            if (!unblockArtist.isNullOrBlank()) {
                MusicRadioRepository.unblockArtist(unblockArtist)
            }
            if (snapshot.queue.isEmpty()) return

            val safeIdx = snapshot.currentIndex.coerceIn(0, snapshot.queue.lastIndex)
            _audioQueue.value = snapshot.queue
            _currentQueueIndex.value = safeIdx
            _repeatMode.value = snapshot.repeatMode
            _repeatTargetIds.value = snapshot.repeatTargetIds
            _remainingRepeats.value = snapshot.remainingRepeats
            syncExoRepeatMode(activePlayer)

            if (snapshot.wasCurrentTrackReplaced) {
                val instance = activeInstance
                if (instance != null && activePlayer != null) {
                    instance.playQueueIndexInternal(
                        index = safeIdx,
                        startPositionMs = snapshot.previousPositionMs,
                    )
                } else {
                    dispatchPlayQueueIndex(context, safeIdx)
                }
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
            cancelSleepTimer()
            activeRadioSession = null
            _audioQueue.value = emptyList()
            _currentQueueIndex.value = -1
            _repeatTargetIds.value = emptySet()
            _remainingRepeats.value = null
            if (_repeatMode.value == AudioRepeatMode.SELECTED) {
                _repeatMode.value = AudioRepeatMode.OFF
            }
            _playbackState.value = AudioPlaybackState(
                infiniteRadioEnabled = _infiniteRadioEnabled.value,
                repeatMode = _repeatMode.value,
                repeatTargetIds = emptySet(),
                remainingRepeats = null,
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

        fun startSleepTimerMinutes(minutes: Int) {
            val inst = activeInstance ?: return
            val clampedMinutes = minutes.coerceIn(1, 720)
            val durationMs = clampedMinutes * 60_000L
            sleepTimerDeadlineElapsedMs = SystemClock.elapsedRealtime() + durationMs
            _sleepTimerState.value = SleepTimerState(
                isActive = true,
                remainingMs = durationMs,
                endOfTrack = false,
            )
            inst.launchSleepTimerCountdown()
        }

        fun extendSleepTimerMinutes(extraMinutes: Int) {
            val inst = activeInstance ?: return
            val cur = _sleepTimerState.value
            if (!cur.isActive || cur.endOfTrack) {
                startSleepTimerMinutes(extraMinutes)
                return
            }
            val addedMs = extraMinutes.coerceIn(1, 360) * 60_000L
            val now = SystemClock.elapsedRealtime()
            val baseDeadline = maxOf(now, sleepTimerDeadlineElapsedMs)
            sleepTimerDeadlineElapsedMs = baseDeadline + addedMs
            _sleepTimerState.value = SleepTimerState(
                isActive = true,
                remainingMs = (sleepTimerDeadlineElapsedMs - now).coerceAtLeast(0L),
                endOfTrack = false,
            )
            inst.launchSleepTimerCountdown()
        }

        fun startSleepTimerEndOfTrack() {
            activeInstance?.sleepTimerJob?.cancel()
            activeInstance?.sleepTimerJob = null
            sleepTimerDeadlineElapsedMs = 0L
            _sleepTimerState.value = SleepTimerState(
                isActive = true,
                remainingMs = 0L,
                endOfTrack = true,
            )
        }

        fun cancelSleepTimer() {
            activeInstance?.sleepTimerJob?.cancel()
            activeInstance?.sleepTimerJob = null
            sleepTimerDeadlineElapsedMs = 0L
            _sleepTimerState.value = SleepTimerState()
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

        /**
         * Memperbarui metadata ID3 (judul, artis, album, durasi) pada antrean audio lokal yang sedang
         * aktif secara non-intrusif di background tanpa mengganggu pemutaran yang berjalan.
         */
        fun updateQueueItemsMetadata(enrichedByLocalUri: Map<String, AudioQueueItem>) {
            if (enrichedByLocalUri.isEmpty()) return
            val queue = _audioQueue.value
            if (queue.isEmpty()) return
            var changed = false
            val updatedQueue = queue.map { item ->
                val uriKey = item.localUri
                val enriched = if (!uriKey.isNullOrBlank()) enrichedByLocalUri[uriKey] else null
                if (enriched != null &&
                    (enriched.title != item.title ||
                        enriched.artist != item.artist ||
                        enriched.album != item.album ||
                        enriched.durationSec != item.durationSec)
                ) {
                    changed = true
                    item.copy(
                        title = enriched.title,
                        artist = enriched.artist,
                        album = enriched.album,
                        durationSec = enriched.durationSec,
                    )
                } else {
                    item
                }
            }
            if (!changed) return
            _audioQueue.value = updatedQueue
            val idx = _currentQueueIndex.value
            val currentItem = updatedQueue.getOrNull(idx)
            if (currentItem != null) {
                _playbackState.value = _playbackState.value.copy(
                    title = currentItem.title.ifBlank { _playbackState.value.title },
                    artist = currentItem.artist,
                    durationHintMs = currentItem.durationSec?.takeIf { it > 0 }?.toLong()?.times(1000L)
                        ?: _playbackState.value.durationHintMs,
                )
            }
        }

        private fun refreshQueueStateMetadata() {
            val queue = _audioQueue.value
            val idx = _currentQueueIndex.value
            val inQueue = queue.isNotEmpty() && idx in queue.indices
            val cur = _playbackState.value
            if (!inQueue) return
            val repeatMode = _repeatMode.value
            val targetIds = _repeatTargetIds.value
            val repeatAll = repeatMode == AudioRepeatMode.ALL
            val repeatSelected = repeatMode == AudioRepeatMode.SELECTED && queue.any { it.id in targetIds }
            _playbackState.value = cur.copy(
                isQueueMode = true,
                currentIndex = idx,
                queueSize = queue.size,
                hasNext = idx < queue.lastIndex || repeatAll || repeatSelected,
                hasPrevious = idx > 0 || repeatAll || repeatSelected,
                infiniteRadioEnabled = _infiniteRadioEnabled.value,
                isRefillingRadio = activeInstance?.refillJob?.isActive == true,
                repeatMode = repeatMode,
                repeatTargetIds = targetIds,
                remainingRepeats = _remainingRepeats.value,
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
        mediaAudioAttributes = audioAttributes

        // Gunakan NetworkClientProvider (DoH/Proxy) + header per-URL untuk stream HTTP(S),
        // dibungkus DefaultDataSource.Factory agar URI lokal (file://, content://) tetap berjalan normal.
        val httpDataSourceFactory = DynamicOkHttpDataSourceFactory(perUrlHeaders)
        val dataSourceFactory = DefaultDataSource.Factory(this, httpDataSourceFactory)
        val mediaSourceFactory = DefaultMediaSourceFactory(this)
            .setDataSourceFactory(dataSourceFactory)
            .setLoadErrorHandlingPolicy(DefaultLoadErrorHandlingPolicy(6))

        // Buffer lebih lega untuk pemutaran audio mobile / Bluetooth saat jaringan berpindah sel atau Wi-Fi <-> 4G
        val loadControl = DefaultLoadControl.Builder()
            .setBufferDurationsMs(
                20_000,
                120_000,
                2_000,
                3_500,
            )
            .setPrioritizeTimeOverSizeThresholds(true)
            .build()

        spectrumLatencyOffsetMs = UserPreferencesRepository.getSpectrumLatencyOffsetMsSync(this)
        serviceScope.launch {
            UserPreferencesRepository.observeSpectrumLatencyOffsetMs(this@PlaybackService).collect { offset ->
                spectrumLatencyOffsetMs = offset
            }
        }
        serviceScope.launch {
            _playbackState.collect { st ->
                SharedDiscRotation.updatePlayback(isActive = st.isActive, isPlaying = st.isPlaying)
            }
        }

        val spectrumSink = SpectrumAudioBufferSink(
            shouldAnalyze = { _spectrumBands.subscriptionCount.value > 0 },
            onBandsComputed = { bands ->
                val delayMs = resolveEffectiveLatencyMs(estimatedOutputLatencyMs, spectrumLatencyOffsetMs)
                if (delayMs == 0L) {
                    synchronized(spectrumEmitLock) {
                        if (isAudioActivelyPlaying) {
                            spectrumDelayQueue.clearAndBumpGeneration()
                            _spectrumBands.value = bands
                        }
                    }
                } else {
                    val now = android.os.SystemClock.elapsedRealtime()
                    spectrumDelayQueue.enqueue(bands, nowMs = now, delayMs = delayMs)
                    spectrumWakeSignal.trySend(Unit)
                }
            },
            onFlush = {
                flushSpectrumPipeline()
            },
        )
        setupAudioLatencyMonitoring()
        startSpectrumEmitterLoop()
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

        val initialMusicVolume = UserPreferencesRepository.getMusicVolumeSync(this)
        val initialMixMode = UserPreferencesRepository.isAudioMixModeEnabledSync(this)
        currentAudioMixModeEnabled = initialMixMode
        audioFocusBypassForMusicSearch = _isSearchingMusic.value
        AudioEffectsController.init(this)

        val player = ExoPlayer.Builder(this, renderersFactory)
            .setMediaSourceFactory(mediaSourceFactory)
            .setLoadControl(loadControl)
            .setAudioAttributes(audioAttributes, !initialMixMode && !audioFocusBypassForMusicSearch)
            .setHandleAudioBecomingNoisy(true)
            .setWakeMode(C.WAKE_MODE_NETWORK)
            .build()
            .apply {
                volume = initialMusicVolume
                syncExoRepeatMode(this)
            }
        AudioEffectsController.attachToAudioSession(player.audioSessionId)

        serviceScope.launch {
            UserPreferencesRepository.observeMusicVolume(this@PlaybackService).collect { vol ->
                exoPlayer?.volume = vol
            }
        }
        serviceScope.launch {
            UserPreferencesRepository.observeAudioMixModeEnabled(this@PlaybackService).collect { mixEnabled ->
                currentAudioMixModeEnabled = mixEnabled
                applyEffectiveAudioFocus()
            }
        }

        player.addListener(
            object : Player.Listener {
                override fun onAudioSessionIdChanged(audioSessionId: Int) {
                    AudioEffectsController.attachToAudioSession(audioSessionId)
                }

                override fun onIsPlayingChanged(isPlaying: Boolean) {
                    isAudioActivelyPlaying = isPlaying
                    if (isPlaying) {
                        startSponsorMonitorLoop()
                        UserPreferencesRepository.setMusicWasPlayingUninterruptedSync(
                            this@PlaybackService,
                            true,
                        )
                    } else {
                        sponsorMonitorJob?.cancel()
                        flushSpectrumPipeline()
                        if (!player.playWhenReady) {
                            UserPreferencesRepository.setMusicWasPlayingUninterruptedSync(
                                this@PlaybackService,
                                false,
                            )
                        }
                    }
                    syncPlaybackState(player)
                }

                override fun onPlaybackStateChanged(playbackState: Int) {
                    syncPlaybackState(player)
                    if (playbackState == Player.STATE_ENDED) {
                        if (_sleepTimerState.value.isActive && _sleepTimerState.value.endOfTrack) {
                            cancelSleepTimer()
                            player.pause()
                            player.seekTo(0L)
                            syncPlaybackState(player)
                            Toast.makeText(
                                this@PlaybackService,
                                getString(R.string.sleep_timer_triggered),
                                Toast.LENGTH_SHORT,
                            ).show()
                            return
                        }
                        if (isInQueueMode()) {
                            val finishedItem = _audioQueue.value.getOrNull(_currentQueueIndex.value)
                            val durMs = player.duration.takeIf { it > 0L }
                                ?: finishedItem?.durationSec?.takeIf { it > 0 }?.toLong()?.times(1000L)
                                ?: 0L
                            if (finishedItem != null && durMs >= 45_000L && finishedItem.artist.isNotBlank()) {
                                MusicRadioRepository.recordFullPlay(finishedItem.artist)
                                MusicRadioRepository.recordLikedSeed(finishedItem.displayTitle)
                            }
                        }
                        if (_repeatMode.value == AudioRepeatMode.ONE) {
                            val rem = _remainingRepeats.value
                            when {
                                rem == null -> {
                                    player.seekTo(0L)
                                    player.play()
                                    return
                                }
                                rem > 1 -> {
                                    _remainingRepeats.value = rem - 1
                                    syncPlaybackState(player)
                                    player.seekTo(0L)
                                    player.play()
                                    return
                                }
                                rem == 1 -> {
                                    _remainingRepeats.value = null
                                    _repeatMode.value = AudioRepeatMode.OFF
                                    syncExoRepeatMode(player)
                                    syncPlaybackState(player)
                                    player.seekTo(0L)
                                    player.play()
                                    return
                                }
                                else -> {
                                    _remainingRepeats.value = null
                                    _repeatMode.value = AudioRepeatMode.OFF
                                    syncExoRepeatMode(player)
                                }
                            }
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
                    if (reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO &&
                        _sleepTimerState.value.isActive &&
                        _sleepTimerState.value.endOfTrack
                    ) {
                        cancelSleepTimer()
                        player.pause()
                        Toast.makeText(
                            this@PlaybackService,
                            getString(R.string.sleep_timer_triggered),
                            Toast.LENGTH_SHORT,
                        ).show()
                    }
                    syncPlaybackState(player)
                }

                override fun onPlayerError(error: PlaybackException) {
                    val inQueue = isInQueueMode()
                    val queueIdx = _currentQueueIndex.value
                    val queueItem = if (inQueue) _audioQueue.value.getOrNull(queueIdx) else null
                    val singleUri = player.currentMediaItem?.localConfiguration?.uri?.toString()
                    val retryKey = queueItem?.id ?: singleUri

                    if (retryKey != null && retryKey != currentTrackRetryKey) {
                        currentTrackRetryKey = retryKey
                        currentTrackRetryCount = 0
                    }

                    val isRemoteTrack = if (queueItem != null) {
                        queueItem.localUri.isNullOrBlank() && queueItem.sourceUrl.startsWith("http", ignoreCase = true)
                    } else {
                        singleUri?.startsWith("http", ignoreCase = true) == true
                    }

                    if (isRemoteTrack && retryKey != null && currentTrackRetryCount < 2) {
                        currentTrackRetryCount++
                        val attempt = currentTrackRetryCount
                        val resumePositionMs = player.currentPosition.coerceAtLeast(0L)
                        retryJob?.cancel()
                        retryJob = serviceScope.launch {
                            syncPlaybackState(player, resolving = inQueue)
                            delay(1000L * attempt)
                            if (inQueue) {
                                if (_currentQueueIndex.value == queueIdx &&
                                    _audioQueue.value.getOrNull(queueIdx)?.id == queueItem?.id
                                ) {
                                    playQueueIndexInternal(
                                        index = queueIdx,
                                        startPositionMs = resumePositionMs,
                                        resetRetryCounter = false,
                                    )
                                }
                            } else if (player.currentMediaItem?.localConfiguration?.uri?.toString() == singleUri) {
                                if (resumePositionMs > 0L) {
                                    player.seekTo(resumePositionMs)
                                }
                                player.prepare()
                                player.playWhenReady = true
                                syncPlaybackState(player)
                            }
                        }
                        return
                    }

                    val canSkipOnError = inQueue &&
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
        registerScreenStateReceiver()
    }

    private fun isInQueueMode(): Boolean {
        val queue = _audioQueue.value
        val idx = _currentQueueIndex.value
        return queue.isNotEmpty() && idx in queue.indices
    }

    private fun advanceQueueOnEnded(wrapAround: Boolean = _repeatMode.value == AudioRepeatMode.ALL): Boolean {
        val queue = _audioQueue.value
        if (queue.isEmpty()) return false
        val currentIdx = _currentQueueIndex.value
        val rem = _remainingRepeats.value

        val targetIdx = if (_repeatMode.value == AudioRepeatMode.SELECTED) {
            val targetIds = _repeatTargetIds.value
            val selectedIndices = queue.indices.filter { queue[it].id in targetIds }
            if (selectedIndices.isEmpty()) {
                _repeatMode.value = AudioRepeatMode.OFF
                _remainingRepeats.value = null
                val nextIdx = currentIdx + 1
                if (nextIdx in queue.indices) nextIdx else return false
            } else if (selectedIndices.size == 1 && selectedIndices[0] == currentIdx) {
                when {
                    rem == null -> currentIdx
                    rem > 1 -> {
                        _remainingRepeats.value = rem - 1
                        currentIdx
                    }
                    rem == 1 -> {
                        _remainingRepeats.value = null
                        _repeatTargetIds.value = emptySet()
                        _repeatMode.value = AudioRepeatMode.OFF
                        currentIdx
                    }
                    else -> {
                        _remainingRepeats.value = null
                        _repeatTargetIds.value = emptySet()
                        _repeatMode.value = AudioRepeatMode.OFF
                        val nextIdx = currentIdx + 1
                        if (nextIdx in queue.indices) nextIdx else return false
                    }
                }
            } else {
                val nextInPass = selectedIndices.firstOrNull { it > currentIdx }
                if (nextInPass != null) {
                    nextInPass
                } else {
                    // Wrap ke awal subset pilihan -> hitung 1 putaran selesai
                    when {
                        rem == null -> selectedIndices.first()
                        rem >= 1 -> {
                            _remainingRepeats.value = rem - 1
                            selectedIndices.first()
                        }
                        else -> {
                            _remainingRepeats.value = null
                            _repeatTargetIds.value = emptySet()
                            _repeatMode.value = AudioRepeatMode.OFF
                            val nextAfterLast = currentIdx + 1
                            if (nextAfterLast in queue.indices) nextAfterLast else return false
                        }
                    }
                }
            }
        } else {
            val nextIdx = currentIdx + 1
            if (nextIdx in queue.indices) {
                nextIdx
            } else if (wrapAround) {
                when {
                    rem == null -> 0
                    rem >= 1 -> {
                        _remainingRepeats.value = rem - 1
                        0
                    }
                    else -> {
                        _remainingRepeats.value = null
                        _repeatMode.value = AudioRepeatMode.OFF
                        return false
                    }
                }
            } else {
                return false
            }
        }

        if (targetIdx == currentIdx) {
            exoPlayer?.let {
                syncExoRepeatMode(it)
                syncPlaybackState(it)
                it.seekTo(0L)
                it.play()
                return true
            }
        }
        _currentQueueIndex.value = targetIdx
        syncExoRepeatMode(exoPlayer)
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
        val targetIds = _repeatTargetIds.value
        if (!resolving && (state == Player.STATE_IDLE || item == null) && !inQueue) {
            _playbackState.value = AudioPlaybackState(
                infiniteRadioEnabled = _infiniteRadioEnabled.value,
                repeatMode = repeatMode,
                repeatTargetIds = targetIds,
                remainingRepeats = _remainingRepeats.value,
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
        val repeatSelected = repeatMode == AudioRepeatMode.SELECTED && queue.any { it.id in targetIds }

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
            hasNext = inQueue && (idx < queue.lastIndex || repeatAll || repeatSelected),
            hasPrevious = inQueue && (idx > 0 || repeatAll || repeatSelected),
            isResolvingTrack = resolving,
            infiniteRadioEnabled = _infiniteRadioEnabled.value,
            isRefillingRadio = refillJob?.isActive == true,
            repeatMode = repeatMode,
            repeatTargetIds = targetIds,
            remainingRepeats = _remainingRepeats.value,
            durationHintMs = queueItem?.durationSec?.takeIf { it > 0 }?.toLong()?.times(1000L) ?: 0L,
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
                retryJob?.cancel()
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

                currentTrackRetryKey = uri.toString()
                currentTrackRetryCount = 0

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

                loadSponsorSegmentsForTrack(
                    sourceUrl = intent.getStringExtra(EXTRA_SOURCE_URL),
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

    private fun playQueueIndexInternal(
        index: Int,
        startPositionMs: Long = 0L,
        resetRetryCounter: Boolean = true,
    ) {
        val queue = _audioQueue.value
        val item = queue.getOrNull(index) ?: return
        val player = exoPlayer ?: return

        resolveJob?.cancel()
        if (resetRetryCounter) {
            retryJob?.cancel()
            currentTrackRetryKey = item.id
            currentTrackRetryCount = 0
        }
        loadSponsorSegmentsForTrack(sourceUrl = item.sourceUrl, mediaUri = item.localUri)
        maybeRefillInfiniteRadio(index)

        val localUri = item.localUri?.takeIf { it.isNotBlank() }
        if (localUri != null) {
            playResolvedUri(player, Uri.parse(localUri), item, startPositionMs)
            return
        }

        val sourceUrl = item.sourceUrl
        val isYouTube = sourceUrl.contains("youtube.com", ignoreCase = true) ||
            sourceUrl.contains("youtu.be", ignoreCase = true)
        val isTikTok = PlatformDetector.detectPlatform(sourceUrl) == SupportedPlatform.TIKTOK

        if (!isYouTube && !isTikTok) {
            playResolvedUri(player, Uri.parse(sourceUrl), item, startPositionMs)
            return
        }

        syncPlaybackState(player, resolving = true)
        resolveJob = serviceScope.launch {
            val resolvedStreamUrl = withContext(Dispatchers.IO) {
                var urlResult: String? = null
                for (attempt in 0..1) {
                    urlResult = try {
                        if (isTikTok) {
                            val scraper = TikTokScraper()
                            val meta = scraper.extractAudioMetadata(sourceUrl).getOrNull()
                            meta?.audioStreamUrl ?: run {
                                val extracted = scraper.extract(sourceUrl).getOrNull()
                                extracted?.audioUrl ?: extracted?.downloadUrls?.firstOrNull()
                            }
                        } else {
                            val extracted = YouTubeScraper().extract(sourceUrl).getOrNull()
                            extracted?.audioUrl ?: extracted?.downloadUrls?.firstOrNull()
                        }
                    } catch (_: Exception) {
                        null
                    }
                    if (!urlResult.isNullOrBlank()) break
                    if (attempt == 0) delay(1200L)
                }
                urlResult
            }
            if (_currentQueueIndex.value != index || _audioQueue.value.getOrNull(index)?.id != item.id) {
                return@launch
            }
            if (!resolvedStreamUrl.isNullOrBlank()) {
                if (isTikTok) {
                    perUrlHeaders[resolvedStreamUrl] = mapOf(
                        "User-Agent" to "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Safari/537.36",
                        "Referer" to "https://www.tiktok.com/",
                    )
                }
                playResolvedUri(player, Uri.parse(resolvedStreamUrl), item, startPositionMs)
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

    private fun playResolvedUri(
        player: ExoPlayer,
        uri: Uri,
        item: AudioQueueItem,
        startPositionMs: Long = 0L,
    ) {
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

        if (startPositionMs > 0L) {
            player.setMediaItem(mediaItem, startPositionMs)
        } else {
            player.setMediaItem(mediaItem)
        }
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
        if (!_infiniteRadioEnabled.value ||
            _repeatMode.value == AudioRepeatMode.ONE ||
            _repeatMode.value == AudioRepeatMode.SELECTED
        ) return
        val queue = _audioQueue.value
        val remaining = queue.lastIndex - currentIndex
        if (remaining > 2 || refillJob?.isActive == true || queue.isEmpty()) return

        _playbackState.value = _playbackState.value.copy(isRefillingRadio = true)
        refillJob = serviceScope.launch {
            try {
                val session = activeRadioSession
                val recentQueueItems = queue.takeLast(minOf(4, queue.size))
                val anchorSeeds = session?.anchorSeeds.orEmpty().take(1)
                val recentSeeds = recentQueueItems
                    .asReversed()
                    .map { it.displayTitle }
                    .filter { it.isNotBlank() }
                val seedPool = (anchorSeeds + recentSeeds).distinct().take(3)

                val anchorVids = session?.anchorVideoIds.orEmpty().take(1)
                val recentVids = recentQueueItems
                    .asReversed()
                    .mapNotNull { YouTubeScraper.extractVideoId(it.sourceUrl) }
                val seedVideoIds = (anchorVids + recentVids).distinct().take(2)
                if (seedPool.isEmpty() && seedVideoIds.isEmpty() && session?.continuationToken.isNullOrBlank()) {
                    return@launch
                }

                val recentArtists = recentQueueItems.map { it.artist }.filter { it.isNotBlank() }
                val currentMood = MusicRadioRepository.radioMood.value

                val radioResult = withContext(Dispatchers.IO) {
                    try {
                        val excludeKeys = _audioQueue.value.map {
                            SmartRadioEngine.normalizeForDedupe(it.artist, it.title)
                        }.toSet()
                        val excludeVideoIds = _audioQueue.value
                            .mapNotNull { YouTubeScraper.extractVideoId(it.sourceUrl) }
                            .toSet()
                        val repo = (applicationContext as? SuzuApplication)?.downloadRepository
                            ?: com.suzu.downloader.data.repository.DownloadRepository(
                                AppDatabase.getInstance(applicationContext).downloadHistoryDao()
                            )
                        val history = repo.getAllHistoryList()
                        val disliked = MusicRadioRepository.dislikedArtists.value
                        SmartRadioEngine().generateRadioWithSession(
                            rawSeeds = seedPool,
                            localHistory = history,
                            excludeTrackKeys = excludeKeys,
                            dislikedArtists = disliked,
                            limit = 10,
                            resolveYouTubeLinks = true,
                            seedVideoIds = seedVideoIds,
                            excludeVideoIds = excludeVideoIds,
                            mood = currentMood,
                            continuationToken = session?.continuationToken,
                            playlistId = session?.playlistId,
                            visitorData = session?.visitorData,
                            relatedBrowseId = session?.relatedBrowseId,
                            initialRecentArtists = recentArtists,
                        )
                    } catch (_: Exception) {
                        com.suzu.downloader.data.model.RadioGenerationResult(emptyList())
                    }
                }
                if (_infiniteRadioEnabled.value && radioResult.tracks.isNotEmpty() && isInQueueMode()) {
                    activeRadioSession = RadioSessionContext(
                        anchorSeeds = session?.anchorSeeds?.ifEmpty { seedPool } ?: seedPool,
                        anchorVideoIds = session?.anchorVideoIds?.ifEmpty { seedVideoIds } ?: seedVideoIds,
                        continuationToken = radioResult.continuationToken,
                        playlistId = radioResult.playlistId ?: session?.playlistId,
                        visitorData = radioResult.visitorData ?: session?.visitorData,
                        relatedBrowseId = radioResult.relatedBrowseId ?: session?.relatedBrowseId,
                    )
                    enqueueAll(this@PlaybackService, radioResult.tracks)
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

    private fun launchSleepTimerCountdown() {
        sleepTimerJob?.cancel()
        sleepTimerJob = serviceScope.launch {
            while (isActive) {
                val now = SystemClock.elapsedRealtime()
                val remaining = (sleepTimerDeadlineElapsedMs - now).coerceAtLeast(0L)
                if (remaining <= 0L) {
                    sleepTimerDeadlineElapsedMs = 0L
                    _sleepTimerState.value = SleepTimerState()
                    val player = exoPlayer
                    if (player != null) {
                        val savedVol = UserPreferencesRepository.getMusicVolumeSync(this@PlaybackService)
                        if (player.isPlaying && savedVol > 0.05f) {
                            val steps = 8
                            for (step in steps downTo 1) {
                                player.volume = savedVol * (step.toFloat() / steps.toFloat())
                                delay(220L)
                            }
                        }
                        player.pause()
                        player.volume = savedVol
                        syncPlaybackState(player)
                    }
                    Toast.makeText(
                        this@PlaybackService,
                        getString(R.string.sleep_timer_triggered),
                        Toast.LENGTH_SHORT,
                    ).show()
                    break
                }
                _sleepTimerState.value = SleepTimerState(
                    isActive = true,
                    remainingMs = remaining,
                    endOfTrack = false,
                )
                delay(minOf(1000L, remaining))
            }
        }
    }

    private fun loadSponsorSegmentsForTrack(sourceUrl: String?, mediaUri: String?) {
        sponsorFetchJob?.cancel()
        sponsorBannerClearJob?.cancel()
        autoSkippedSponsorUuids.clear()
        _sponsorSegments.value = emptyList()
        _activeAutoSkippedSegment.value = null

        if (!UserPreferencesRepository.isSponsorBlockEnabledSync(this)) return
        val enabledCategories = UserPreferencesRepository.getSponsorBlockCategoriesSync(this)
        if (enabledCategories.isEmpty()) return

        val videoId = SponsorBlockClient.extractYouTubeVideoId(sourceUrl, mediaUri) ?: return
        sponsorFetchJob = serviceScope.launch {
            val segments = SponsorBlockClient.fetchSegments(
                videoId = videoId,
                enabledCategories = enabledCategories,
            )
            _sponsorSegments.value = segments
            if (segments.isNotEmpty() && exoPlayer?.isPlaying == true) {
                startSponsorMonitorLoop()
            }
        }
    }

    private fun startSponsorMonitorLoop() {
        sponsorMonitorJob?.cancel()
        sponsorMonitorJob = serviceScope.launch {
            while (isActive) {
                val player = exoPlayer
                val segments = _sponsorSegments.value
                if (player != null && player.isPlaying && segments.isNotEmpty() &&
                    UserPreferencesRepository.isSponsorBlockEnabledSync(this@PlaybackService) &&
                    UserPreferencesRepository.isSponsorBlockAutoSkipSync(this@PlaybackService)
                ) {
                    val pos = player.currentPosition.coerceAtLeast(0L)
                    val hit = segments.firstOrNull { seg ->
                        seg.uuid !in autoSkippedSponsorUuids &&
                            pos >= seg.startMs &&
                            pos < (seg.endMs - 300L)
                    }
                    if (hit != null) {
                        autoSkippedSponsorUuids.add(hit.uuid)
                        player.seekTo(hit.endMs)
                        _activeAutoSkippedSegment.value = hit
                        sponsorBannerClearJob?.cancel()
                        sponsorBannerClearJob = serviceScope.launch {
                            delay(4500L)
                            if (_activeAutoSkippedSegment.value?.uuid == hit.uuid) {
                                _activeAutoSkippedSegment.value = null
                            }
                        }
                    }
                }
                delay(250L)
            }
        }
    }

    private fun stopAndClearPlayback() {
        UserPreferencesRepository.setMusicWasPlayingUninterruptedSync(this, false)
        cancelSleepTimer()
        activeRadioSession = null
        resolveJob?.cancel()
        refillJob?.cancel()
        retryJob?.cancel()
        sleepTimerJob?.cancel()
        sponsorFetchJob?.cancel()
        sponsorMonitorJob?.cancel()
        sponsorBannerClearJob?.cancel()
        autoSkippedSponsorUuids.clear()
        _sponsorSegments.value = emptyList()
        _activeAutoSkippedSegment.value = null
        sleepTimerDeadlineElapsedMs = 0L
        _sleepTimerState.value = SleepTimerState()
        currentTrackRetryKey = null
        currentTrackRetryCount = 0
        _audioQueue.value = emptyList()
        _currentQueueIndex.value = -1
        _repeatTargetIds.value = emptySet()
        if (_repeatMode.value == AudioRepeatMode.SELECTED) {
            _repeatMode.value = AudioRepeatMode.OFF
        }
        _playbackState.value = AudioPlaybackState(
            infiniteRadioEnabled = _infiniteRadioEnabled.value,
            repeatMode = _repeatMode.value,
            repeatTargetIds = emptySet(),
        )
        isAudioActivelyPlaying = false
        audioFocusBypassForMusicSearch = false
        _isSearchingMusic.value = false
        flushSpectrumPipeline()
        exoPlayer?.stop()
        stopForegroundCompat(removeNotification = true)
        stopSelf()
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        stopAndClearPlayback()
        super.onTaskRemoved(rootIntent)
    }

    private fun registerScreenStateReceiver() {
        if (screenStateReceiver != null) return
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                when (intent.action) {
                    Intent.ACTION_SCREEN_OFF -> {
                        val playing = exoPlayer?.isPlaying == true
                        if (!playing) return
                        if (!BatteryOptimizationHelper.isBatteryOptimized(context)) return
                        if (UserPreferencesRepository.isBatteryScreenOffNotifDismissedSync(context)) return

                        val now = System.currentTimeMillis()
                        val lastShown = UserPreferencesRepository.getBatteryScreenOffLastShownTsSync(context)
                        if (now - lastShown < BATTERY_WARNING_COOLDOWN_MS) return

                        UserPreferencesRepository.saveBatteryScreenOffLastShownTsSync(context, now)
                        showScreenOffBatteryWarningNotification()
                    }
                    Intent.ACTION_USER_PRESENT -> {
                        if (!BatteryOptimizationHelper.isBatteryOptimized(context)) {
                            val nm = getSystemService(NotificationManager::class.java)
                            nm?.cancel(BATTERY_WARNING_NOTIFICATION_ID)
                        }
                    }
                }
            }
        }
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_USER_PRESENT)
        }
        ContextCompat.registerReceiver(
            this,
            receiver,
            filter,
            ContextCompat.RECEIVER_EXPORTED,
        )
        screenStateReceiver = receiver
    }

    private fun showScreenOffBatteryWarningNotification() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            return
        }
        val manager = getSystemService(NotificationManager::class.java) ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val alertChannel = NotificationChannel(
                BATTERY_ALERT_CHANNEL_ID,
                getString(R.string.battery_alert_channel_name),
                NotificationManager.IMPORTANCE_DEFAULT,
            ).apply {
                description = getString(R.string.battery_alert_channel_desc)
            }
            manager.createNotificationChannel(alertChannel)
        }

        val fixIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(EXTRA_REQUEST_BATTERY_OPTIMIZATION, true)
        }
        val fixPendingIntent = PendingIntent.getActivity(
            this,
            BATTERY_WARNING_NOTIFICATION_ID,
            fixIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val dismissIntent = Intent(this, NotificationDismissReceiver::class.java).apply {
            action = ACTION_DISMISS_BATTERY_WARNING
        }
        val dismissPendingIntent = PendingIntent.getBroadcast(
            this,
            BATTERY_WARNING_NOTIFICATION_ID + 1,
            dismissIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val notification = NotificationCompat.Builder(this, BATTERY_ALERT_CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_dialog_alert)
            .setContentTitle(getString(R.string.battery_notif_screen_off_title))
            .setContentText(getString(R.string.battery_notif_screen_off_desc))
            .setStyle(
                NotificationCompat.BigTextStyle()
                    .bigText(getString(R.string.battery_notif_screen_off_desc))
            )
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setAutoCancel(true)
            .setContentIntent(fixPendingIntent)
            .addAction(
                android.R.drawable.ic_menu_manage,
                getString(R.string.battery_optimization_music_action),
                fixPendingIntent,
            )
            .addAction(
                android.R.drawable.ic_menu_close_clear_cancel,
                getString(R.string.battery_notif_dont_remind),
                dismissPendingIntent,
            )
            .build()

        manager.notify(BATTERY_WARNING_NOTIFICATION_ID, notification)
    }

    override fun onDestroy() {
        UserPreferencesRepository.setMusicWasPlayingUninterruptedSync(this, false)
        screenStateReceiver?.let { receiver ->
            runCatching { unregisterReceiver(receiver) }
        }
        screenStateReceiver = null
        resolveJob?.cancel()
        refillJob?.cancel()
        retryJob?.cancel()
        sleepTimerJob?.cancel()
        sponsorFetchJob?.cancel()
        sponsorMonitorJob?.cancel()
        sponsorBannerClearJob?.cancel()
        autoSkippedSponsorUuids.clear()
        _sponsorSegments.value = emptyList()
        _activeAutoSkippedSegment.value = null
        sleepTimerDeadlineElapsedMs = 0L
        _sleepTimerState.value = SleepTimerState()
        spectrumEmitterJob?.cancel()
        spectrumEmitterJob = null
        audioDeviceCallback?.let { cb ->
            audioDeviceManager?.unregisterAudioDeviceCallback(cb)
        }
        audioDeviceCallback = null
        audioDeviceManager = null
        isAudioActivelyPlaying = false
        audioFocusBypassForMusicSearch = false
        _isSearchingMusic.value = false
        spectrumDelayQueue.clearAndBumpGeneration()
        spectrumWakeSignal.close()
        serviceScope.cancel()
        _playbackState.value = AudioPlaybackState(
            infiniteRadioEnabled = _infiniteRadioEnabled.value,
            repeatMode = _repeatMode.value,
        )
        SharedDiscRotation.updatePlayback(isActive = false, isPlaying = false)
        _spectrumBands.value = List(SPECTRUM_BAND_COUNT) { 0f }
        stopForegroundCompat(removeNotification = true)
        activeInstance = null
        activePlayer = null
        AudioEffectsController.release()
        mediaSession?.run {
            player.release()
            release()
            mediaSession = null
        }
        exoPlayer = null
        super.onDestroy()
    }

    private fun applyEffectiveAudioFocus() {
        val player = exoPlayer ?: return
        val attrs = mediaAudioAttributes ?: player.audioAttributes
        val shouldHandleFocus = !currentAudioMixModeEnabled && !audioFocusBypassForMusicSearch
        player.setAudioAttributes(attrs, shouldHandleFocus)
    }

    private fun setupAudioLatencyMonitoring() {
        val manager = getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return
        audioDeviceManager = manager
        val platformAttributes = android.media.AudioAttributes.Builder()
            .setUsage(android.media.AudioAttributes.USAGE_MEDIA)
            .setContentType(android.media.AudioAttributes.CONTENT_TYPE_MUSIC)
            .build()

        fun refreshLatency() {
            val activeDevices: List<AudioDeviceInfo>? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                runCatching { manager.getAudioDevicesForAttributes(platformAttributes) }.getOrNull()
                    ?.takeIf { it.isNotEmpty() }
            } else {
                null
            }
            val devices = activeDevices ?: manager.getDevices(AudioManager.GET_DEVICES_OUTPUTS).toList()
            estimatedOutputLatencyMs = estimateOutputLatencyMs(devices)
        }

        refreshLatency()
        val callback = object : AudioDeviceCallback() {
            override fun onAudioDevicesAdded(addedDevices: Array<out AudioDeviceInfo>?) {
                refreshLatency()
            }

            override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>?) {
                refreshLatency()
            }
        }
        audioDeviceCallback = callback
        manager.registerAudioDeviceCallback(callback, null)
    }

    private fun startSpectrumEmitterLoop() {
        spectrumEmitterJob?.cancel()
        spectrumEmitterJob = serviceScope.launch(Dispatchers.Default) {
            while (isActive) {
                val now = android.os.SystemClock.elapsedRealtime()
                val polled = spectrumDelayQueue.pollDue(now)
                if (polled.bands != null) {
                    synchronized(spectrumEmitLock) {
                        if (isAudioActivelyPlaying &&
                            polled.generation == spectrumDelayQueue.currentGeneration()
                        ) {
                            _spectrumBands.value = polled.bands
                        }
                    }
                }
                if (polled.nextWaitMs > 0L) {
                    withTimeoutOrNull(polled.nextWaitMs.coerceAtMost(40L)) {
                        spectrumWakeSignal.receiveCatching()
                    }
                } else {
                    val result = spectrumWakeSignal.receiveCatching()
                    if (result.isClosed) break
                }
            }
        }
    }

    private fun flushSpectrumPipeline() {
        synchronized(spectrumEmitLock) {
            spectrumDelayQueue.clearAndBumpGeneration()
            _spectrumBands.value = List(SPECTRUM_BAND_COUNT) { 0f }
        }
        spectrumWakeSignal.trySend(Unit)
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
                recordManualSkipSignalIfApplicable()
                advanceQueueOnEnded()
            } else {
                super.seekToNext()
            }
        }

        override fun seekToNextMediaItem() {
            if (isInQueueMode()) {
                recordManualSkipSignalIfApplicable()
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
 * Penganalisis spektrum audio real-time berbasis Goertzel multi-resolusi (dual-window) + skala dB:
 * - Dual-window Goertzel: window panjang 2048-sampel untuk band bass (< 200 Hz) agar sub-bass
 *   dan bass gitar terpisah tajam, serta window 1024-sampel untuk mid/high agar transient tetap gesit.
 * - Fixed-hop 512-sampel dengan peak-hold envelope agar transient drum singkat tidak terlewat
 *   saat ExoPlayer mengirim buffer PCM secara burst.
 * - Skala logaritmik (dB) + referensi puncak global lambat (slow AGC) + noise floor absolut
 *   supaya bagian pelan/build-up tetap tenang, grand pause langsung jatuh, dan beat drop meledak.
 * - Kompensasi pink-noise tilt terkalibrasi dB agar mid/high seimbang dengan bass di bawah satu referensi global.
 * - Deteksi transient spectral-flux (kick punch + snare snap) pada interval hop yang konsisten.
 */
internal class SpectrumAnalyzer(
    sampleRateHz: Int = 44100,
) {
    private var sampleRate: Int = sampleRateHz.coerceAtLeast(8000)
    private val monoRing = FloatArray(BASS_FFT_WINDOW)
    private val windowedShort = FloatArray(FFT_WINDOW)
    private val windowedBass = FloatArray(BASS_FFT_WINDOW)
    private var ringPos: Int = 0
    private var ringFilled: Int = 0
    private var samplesSinceLastHop: Int = 0

    private val prevWeighted = FloatArray(BAND_COUNT)
    private val pendingEnvelope = FloatArray(BAND_COUNT)
    private val smoothed = FloatArray(BAND_COUNT)
    private var hasPendingEnvelope: Boolean = false

    private var globalPeakDb: Float = INITIAL_GLOBAL_PEAK_DB
    private var kickFluxBaseline: Float = 0.015f
    private var snareFluxBaseline: Float = 0.015f

    private var coeffSampleRate: Int = -1
    private val goertzelCoeffs = FloatArray(BAND_COUNT)
    private val hannWindowShort = FloatArray(FFT_WINDOW) { i ->
        0.5f * (1f - cos(2.0 * PI * i / (FFT_WINDOW - 1)).toFloat())
    }
    private val hannWindowBass = FloatArray(BASS_FFT_WINDOW) { i ->
        0.5f * (1f - cos(2.0 * PI * i / (BASS_FFT_WINDOW - 1)).toFloat())
    }

    init {
        recomputeCoeffs(this.sampleRate)
    }

    fun reset(newSampleRateHz: Int = this.sampleRate) {
        this.sampleRate = newSampleRateHz.coerceAtLeast(8000)
        if (coeffSampleRate != this.sampleRate) {
            recomputeCoeffs(this.sampleRate)
        }
        ringPos = 0
        ringFilled = 0
        samplesSinceLastHop = 0
        hasPendingEnvelope = false
        globalPeakDb = INITIAL_GLOBAL_PEAK_DB
        kickFluxBaseline = 0.015f
        snareFluxBaseline = 0.015f
        monoRing.fill(0f)
        prevWeighted.fill(0f)
        pendingEnvelope.fill(0f)
        smoothed.fill(0f)
    }

    fun pushMonoSample(sample: Float) {
        monoRing[ringPos] = sample
        ringPos = (ringPos + 1) % BASS_FFT_WINDOW
        if (ringFilled < BASS_FFT_WINDOW) ringFilled++
        samplesSinceLastHop++
        if (ringFilled >= FFT_WINDOW && samplesSinceLastHop >= HOP_SIZE) {
            samplesSinceLastHop = 0
            analyzeHopIntoEnvelope()
        }
    }

    fun isReady(): Boolean = ringFilled >= FFT_WINDOW

    fun hasPendingEnvelope(): Boolean = hasPendingEnvelope

    fun computeBands(): List<Float> {
        if (!hasPendingEnvelope && ringFilled >= FFT_WINDOW) {
            analyzeHopIntoEnvelope()
        }

        val out = ArrayList<Float>(BAND_COUNT)
        for (b in 0 until BAND_COUNT) {
            val target = pendingEnvelope[b].coerceIn(0f, 1f)
            pendingEnvelope[b] = 0f
            val alpha = if (target > smoothed[b]) 0.96f else 0.45f
            smoothed[b] = (smoothed[b] * (1f - alpha) + target * alpha)
                .let { if (it < 0.008f && target == 0f) 0f else it }
                .coerceIn(0f, 1f)
            out.add(smoothed[b])
        }
        hasPendingEnvelope = false
        return out
    }

    private fun analyzeHopIntoEnvelope() {
        val shortStart = (ringPos - FFT_WINDOW + BASS_FFT_WINDOW) % BASS_FFT_WINDOW
        for (i in 0 until FFT_WINDOW) {
            val idx = (shortStart + i) % BASS_FFT_WINDOW
            windowedShort[i] = monoRing[idx] * hannWindowShort[i]
        }

        val useLongBass = ringFilled >= BASS_FFT_WINDOW
        if (useLongBass) {
            for (i in 0 until BASS_FFT_WINDOW) {
                val idx = (ringPos + i) % BASS_FFT_WINDOW
                windowedBass[i] = monoRing[idx] * hannWindowBass[i]
            }
        }

        val normShort = FFT_WINDOW * 0.25f
        val normBass = BASS_FFT_WINDOW * 0.25f
        val weighted = FloatArray(BAND_COUNT)
        var frameMaxDb = ABS_NOISE_FLOOR_DB
        var kickFluxSum = 0f
        var snareFluxSum = 0f

        for (b in 0 until BAND_COUNT) {
            val coeff = goertzelCoeffs[b]
            val useBassWin = useLongBass && b < BASS_BAND_COUNT
            val samples = if (useBassWin) windowedBass else windowedShort
            val winLen = if (useBassWin) BASS_FFT_WINDOW else FFT_WINDOW
            val normFactor = if (useBassWin) normBass else normShort

            var s1 = 0f
            var s2 = 0f
            for (i in 0 until winLen) {
                val s0 = samples[i] + coeff * s1 - s2
                s2 = s1
                s1 = s0
            }
            val power = (s1 * s1 + s2 * s2 - coeff * s1 * s2).coerceAtLeast(0f)
            val mag = (sqrt(power) / normFactor) * BAND_GAINS[b]
            weighted[b] = mag

            val db = 20f * log10(maxOf(mag, 1e-6f))
            if (db > frameMaxDb) frameMaxDb = db

            val positiveFlux = (mag - prevWeighted[b]).coerceAtLeast(0f)
            if (b in 0..3) kickFluxSum += positiveFlux
            if (b in 7..11 || b in 15..17) snareFluxSum += positiveFlux
            prevWeighted[b] = mag
        }

        // Referensi puncak global dengan attack cepat dan decay lambat (~2.15 dB/detik)
        // agar build-up pelan tetap rendah dan beat drop punya ruang lonjakan penuh.
        val clampedFrameDb = frameMaxDb.coerceIn(ABS_NOISE_FLOOR_DB, MAX_GLOBAL_PEAK_DB)
        globalPeakDb = if (clampedFrameDb > globalPeakDb) {
            (globalPeakDb + (clampedFrameDb - globalPeakDb) * 0.45f).coerceIn(MIN_GLOBAL_PEAK_DB, MAX_GLOBAL_PEAK_DB)
        } else {
            maxOf(MIN_GLOBAL_PEAK_DB, globalPeakDb - GLOBAL_PEAK_DECAY_DB_PER_HOP)
        }

        // Deteksi transient pukulan drum (spectral flux) pada hop seragam 512 sampel
        val kickFluxAvg = kickFluxSum / 4f
        kickFluxBaseline = maxOf(0.012f, kickFluxBaseline * 0.88f + kickFluxAvg * 0.12f)
        val kickPunch = ((kickFluxAvg / kickFluxBaseline) - 1.20f)
            .takeIf { it > 0f }
            ?.let { (it * 0.24f).coerceIn(0f, 0.36f) } ?: 0f

        val snareFluxAvg = snareFluxSum / 8f
        snareFluxBaseline = maxOf(0.012f, snareFluxBaseline * 0.88f + snareFluxAvg * 0.12f)
        val snarePunch = ((snareFluxAvg / snareFluxBaseline) - 1.22f)
            .takeIf { it > 0f }
            ?.let { (it * 0.18f).coerceIn(0f, 0.26f) } ?: 0f

        val floorDb = maxOf(ABS_NOISE_FLOOR_DB, globalPeakDb - DYNAMIC_RANGE_DB)
        val spanDb = (globalPeakDb - floorDb).coerceAtLeast(12f)

        for (b in 0 until BAND_COUNT) {
            val db = 20f * log10(maxOf(weighted[b], 1e-6f))
            val hopLevel = if (db <= ABS_NOISE_FLOOR_DB || db <= floorDb) {
                0f
            } else {
                val rel = ((db - floorDb) / spanDb).coerceIn(0f, 1f)
                val baseHeight = rel.pow(CONTRAST_GAMMA)
                val punchBoost = when {
                    b <= 4 -> kickPunch * (1f - b / 6f)
                    b in 7..12 -> snarePunch * 0.75f
                    b in 15..18 -> snarePunch * 0.55f
                    else -> 0f
                }
                (baseHeight + punchBoost).coerceIn(0f, 1f)
            }
            if (hopLevel > pendingEnvelope[b]) {
                pendingEnvelope[b] = hopLevel
            }
        }
        hasPendingEnvelope = true
    }

    private fun recomputeCoeffs(rate: Int) {
        coeffSampleRate = rate
        for (b in 0 until BAND_COUNT) {
            val targetFreq = BAND_FREQS[b].coerceAtMost(rate * 0.46f)
            val omega = 2.0 * PI * targetFreq / rate
            goertzelCoeffs[b] = (2.0 * cos(omega)).toFloat()
        }
    }

    companion object {
        const val BAND_COUNT = PlaybackService.SPECTRUM_BAND_COUNT
        const val FFT_WINDOW = 1024
        const val BASS_FFT_WINDOW = 2048
        const val BASS_BAND_COUNT = 6
        const val HOP_SIZE = 512

        private const val ABS_NOISE_FLOOR_DB = -58f
        private const val INITIAL_GLOBAL_PEAK_DB = -14f
        private const val MIN_GLOBAL_PEAK_DB = -22f
        private const val MAX_GLOBAL_PEAK_DB = 8f
        private const val DYNAMIC_RANGE_DB = 34f
        private const val CONTRAST_GAMMA = 1.55f
        private const val GLOBAL_PEAK_DECAY_DB_PER_HOP = 0.025f

        // 24 pita logaritmik 48 Hz - 11.2 kHz (pemisahan presisi untuk kick, bass, snare, gitar, vokal, cymbal)
        val BAND_FREQS = floatArrayOf(
            48f, 65f, 86f, 112f,
            145f, 188f, 240f, 305f,
            390f, 500f, 640f, 820f,
            1050f, 1340f, 1720f, 2200f,
            2800f, 3550f, 4450f, 5550f,
            6750f, 8000f, 9400f, 11200f,
        )

        // Kalibrasi pink-noise tilt (~2.45 dB/oktaf) untuk kompensasi lebar bin konstan
        // agar vokal, gitar distorsi, dan cymbal di sisi kanan tetap aktif seimbang dengan sub-bass.
        val BAND_GAINS = floatArrayOf(
            1.00f, 1.05f, 1.12f, 1.22f,
            1.35f, 1.52f, 1.72f, 1.96f,
            2.24f, 2.56f, 2.92f, 3.32f,
            3.78f, 4.28f, 4.84f, 5.44f,
            6.08f, 6.72f, 7.34f, 7.90f,
            8.38f, 8.76f, 9.02f, 9.20f,
        )
    }
}

/**
 * Antrean delay berbasis timestamp untuk menyelaraskan spektrum pra-AudioTrack
 * dengan estimasi latensi perangkat output aktif, disertai instant flush pada pause/seek.
 */
internal class SpectrumDelayQueue(
    private val maxCapacity: Int = 64,
) {
    private data class Entry(
        val releaseAtMs: Long,
        val generation: Long,
        val bands: List<Float>,
    )

    data class PollResult(
        val bands: List<Float>?,
        val generation: Long,
        val nextWaitMs: Long,
    )

    private val lock = Any()
    private val queue = ArrayDeque<Entry>(maxCapacity)

    @Volatile
    private var generation: Long = 0L

    fun currentGeneration(): Long = generation

    fun enqueue(bands: List<Float>, nowMs: Long, delayMs: Long): Long {
        val releaseAt = nowMs + delayMs.coerceAtLeast(0L)
        synchronized(lock) {
            val gen = generation
            while (queue.size >= maxCapacity) {
                queue.removeFirst()
            }
            queue.addLast(Entry(releaseAtMs = releaseAt, generation = gen, bands = bands))
            return gen
        }
    }

    fun pollDue(nowMs: Long): PollResult {
        synchronized(lock) {
            val gen = generation
            var latestBands: List<Float>? = null
            while (queue.isNotEmpty()) {
                val head = queue.first()
                if (head.generation != gen) {
                    queue.removeFirst()
                    continue
                }
                if (head.releaseAtMs <= nowMs) {
                    latestBands = queue.removeFirst().bands
                } else {
                    break
                }
            }
            val nextWaitMs = if (queue.isNotEmpty()) {
                (queue.first().releaseAtMs - nowMs).coerceAtLeast(1L)
            } else {
                -1L
            }
            return PollResult(
                bands = latestBands,
                generation = gen,
                nextWaitMs = nextWaitMs,
            )
        }
    }

    fun clearAndBumpGeneration(): Long {
        synchronized(lock) {
            queue.clear()
            generation++
            return generation
        }
    }
}

@OptIn(UnstableApi::class)
private class SpectrumAudioBufferSink(
    private val shouldAnalyze: () -> Boolean,
    private val onBandsComputed: (List<Float>) -> Unit,
    private val onFlush: () -> Unit,
) : TeeAudioProcessor.AudioBufferSink {

    private var channelCount: Int = 2
    private var encoding: Int = C.ENCODING_PCM_16BIT
    private var lastEmitMs: Long = 0L
    private val analyzer = SpectrumAnalyzer()

    override fun flush(sampleRateHz: Int, channelCount: Int, encoding: Int) {
        this.channelCount = channelCount.coerceAtLeast(1)
        this.encoding = encoding
        lastEmitMs = 0L
        analyzer.reset(sampleRateHz)
        onFlush()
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
        val maxFrames = minOf(availableFrames, SpectrumAnalyzer.FFT_WINDOW * 8)
        val startFrame = availableFrames - maxFrames

        for (i in 0 until maxFrames) {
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
            analyzer.pushMonoSample(sum / channelCount)
        }
        if (!analyzer.isReady() || !analyzer.hasPendingEnvelope()) return

        val now = android.os.SystemClock.elapsedRealtime()
        if (now - lastEmitMs < EMIT_INTERVAL_MS) return
        lastEmitMs = now

        onBandsComputed(analyzer.computeBands())
    }

    private companion object {
        const val EMIT_INTERVAL_MS = 24L
    }
}
