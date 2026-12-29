package com.suzu.downloader.downloader

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.util.concurrent.ConcurrentHashMap

/**
 * Snapshot metrik unduhan real-time ala Steam Downloads untuk satu tugas aktif.
 */
data class DownloadTelemetrySnapshot(
    val taskId: Long,
    val startedAtMs: Long = System.currentTimeMillis(),
    val sessionStartBytes: Long = 0L,
    val sampleCount: Int = 0,
    val currentSpeedBytesPerSec: Long = 0L,
    val peakSpeedBytesPerSec: Long = 0L,
    val avgSpeedBytesPerSec: Long = 0L,
    val speedHistory: List<Long> = emptyList(),
    val chunkProgress: List<Float> = emptyList(),
    val activeThreads: Int = 1,
    val isMultiThreaded: Boolean = false,
    val isResumable: Boolean = false,
    val isResumed: Boolean = false,
    val downloadedBytes: Long = 0L,
    val totalBytes: Long = 0L,
    val engineMode: String? = null,
)

/**
 * Pelacak telemetri in-memory yang ringan dan thread-safe untuk menghindari
 * batas ukuran 10 KB WorkManager Data serta menjaga pembaruan UI tetap mulus.
 */
object DownloadTelemetryTracker {
    private const val MAX_HISTORY_SAMPLES = 40
    private const val MIN_ELAPSED_FOR_PEAK_MS = 500L

    private val _snapshots = MutableStateFlow<Map<Long, DownloadTelemetrySnapshot>>(emptyMap())
    val snapshots: StateFlow<Map<Long, DownloadTelemetrySnapshot>> = _snapshots.asStateFlow()

    private val stateMap = ConcurrentHashMap<Long, DownloadTelemetrySnapshot>()

    fun start(
        taskId: Long,
        initialDownloaded: Long = 0L,
        totalBytes: Long = 0L,
        engineMode: String? = null,
    ) {
        if (taskId <= 0L) return
        val snapshot = DownloadTelemetrySnapshot(
            taskId = taskId,
            startedAtMs = System.currentTimeMillis(),
            sessionStartBytes = initialDownloaded.coerceAtLeast(0L),
            downloadedBytes = initialDownloaded.coerceAtLeast(0L),
            totalBytes = totalBytes.coerceAtLeast(0L),
            engineMode = engineMode,
        )
        stateMap[taskId] = snapshot
        emitState()
    }

    fun recordProgress(
        taskId: Long,
        downloadedBytes: Long,
        totalBytes: Long,
        speedBytesPerSec: Long,
        engineMode: String? = null,
    ) {
        if (taskId <= 0L) return
        val now = System.currentTimeMillis()
        val current = stateMap[taskId] ?: DownloadTelemetrySnapshot(
            taskId = taskId,
            startedAtMs = now,
            sessionStartBytes = downloadedBytes.coerceAtLeast(0L),
            engineMode = engineMode,
        )
        val safeSpeed = speedBytesPerSec.coerceAtLeast(0L)
        val nextSampleCount = current.sampleCount + 1
        val elapsedMs = (now - current.startedAtMs).coerceAtLeast(1L)
        val sessionBytes = (downloadedBytes - current.sessionStartBytes).coerceAtLeast(0L)
        val avgSpeed = if (elapsedMs >= MIN_ELAPSED_FOR_PEAK_MS && sessionBytes > 0L) {
            (sessionBytes * 1000L) / elapsedMs
        } else {
            if (current.avgSpeedBytesPerSec > 0L) current.avgSpeedBytesPerSec else safeSpeed
        }
        val nextPeak = if (nextSampleCount >= 2 || elapsedMs >= MIN_ELAPSED_FOR_PEAK_MS) {
            maxOf(current.peakSpeedBytesPerSec, safeSpeed)
        } else {
            current.peakSpeedBytesPerSec
        }
        val nextHistory = if (current.speedHistory.size >= MAX_HISTORY_SAMPLES) {
            current.speedHistory.drop(current.speedHistory.size - MAX_HISTORY_SAMPLES + 1) + safeSpeed
        } else {
            current.speedHistory + safeSpeed
        }

        stateMap[taskId] = current.copy(
            sampleCount = nextSampleCount,
            currentSpeedBytesPerSec = safeSpeed,
            peakSpeedBytesPerSec = nextPeak,
            avgSpeedBytesPerSec = avgSpeed,
            speedHistory = nextHistory,
            downloadedBytes = downloadedBytes.coerceAtLeast(0L),
            totalBytes = if (totalBytes > 0L) totalBytes else current.totalBytes,
            engineMode = engineMode ?: current.engineMode,
        )
        emitState()
    }

    fun recordChunks(
        taskId: Long,
        chunkProgress: List<Float>,
        isResumable: Boolean,
        isResumed: Boolean,
    ) {
        if (taskId <= 0L) return
        val current = stateMap[taskId] ?: return
        val clamped = chunkProgress.map { it.coerceIn(0f, 1f) }
        val activeCount = clamped.count { it < 1f }.coerceAtLeast(if (clamped.isNotEmpty()) 1 else 0)
        stateMap[taskId] = current.copy(
            chunkProgress = clamped,
            activeThreads = activeCount,
            isMultiThreaded = clamped.size > 1,
            isResumable = isResumable,
            isResumed = current.isResumed || isResumed,
        )
        emitState()
    }

    fun clear(taskId: Long) {
        if (taskId <= 0L) return
        if (stateMap.remove(taskId) != null) {
            emitState()
        }
    }

    fun get(taskId: Long): DownloadTelemetrySnapshot? = stateMap[taskId]

    private fun emitState() {
        _snapshots.update { stateMap.toMap() }
    }
}
