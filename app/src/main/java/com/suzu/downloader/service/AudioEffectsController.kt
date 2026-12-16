package com.suzu.downloader.service

import android.content.Context
import android.media.audiofx.BassBoost
import android.media.audiofx.Equalizer
import android.media.audiofx.LoudnessEnhancer
import android.util.Log
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.io.OutputStreamWriter
import kotlin.math.roundToInt

enum class AudioEqPreset {
    FLAT,
    BASS_BOOST,
    ROCK,
    VOCAL,
    TREBLE,
    NIGHT,
    CUSTOM;

    companion object {
        fun fromName(name: String?): AudioEqPreset {
            return entries.firstOrNull { it.name.equals(name, ignoreCase = true) } ?: FLAT
        }
    }
}

data class AudioEffectsState(
    val enabled: Boolean = false,
    val preset: AudioEqPreset = AudioEqPreset.FLAT,
    val bandLevelsMb: List<Int> = listOf(0, 0, 0, 0, 0),
    val bandCenterHz: List<Int> = listOf(60, 230, 910, 3600, 14000),
    val minBandLevelMb: Int = -1200,
    val maxBandLevelMb: Int = 1200,
    val bassBoostStrength: Int = 0,
    val loudnessGainMb: Int = 0,
    val isAttached: Boolean = false,
) {
    val isActiveAny: Boolean
        get() = enabled && (
            bandLevelsMb.any { it != 0 } ||
                bassBoostStrength > 0 ||
                loudnessGainMb > 0
            )
}

/**
 * Pengelola efek audio native Android (`Equalizer`, `BassBoost`, `LoudnessEnhancer`)
 * yang terhubung langsung ke `audioSessionId` ExoPlayer pada [PlaybackService] (0 KB library eksternal).
 * Menyimpan konfigurasi secara persisten di `filesDir/suzu_audio_effects.json`.
 */
object AudioEffectsController {

    private const val TAG = "AudioEffectsCtrl"
    internal const val EFFECTS_FILE_NAME = "suzu_audio_effects.json"
    const val MAX_BASS_STRENGTH = 1000
    const val MAX_LOUDNESS_GAIN_MB = 1000 // +10.0 dB batas aman anti-clipping

    private var appContext: Context? = null
    private var attachedSessionId: Int = 0
    private var equalizer: Equalizer? = null
    private var bassBoost: BassBoost? = null
    private var loudnessEnhancer: LoudnessEnhancer? = null

    private val _state = MutableStateFlow(AudioEffectsState())
    val state: StateFlow<AudioEffectsState> = _state.asStateFlow()

    @Synchronized
    fun init(context: Context) {
        if (appContext == null) {
            appContext = context.applicationContext
            loadFromDisk()
        }
    }

    @Synchronized
    fun reloadFromDisk(context: Context? = null) {
        if (context != null) {
            appContext = context.applicationContext
        }
        loadFromDisk()
        syncNativeEffectsForState(_state.value)
    }

    @Synchronized
    fun attachToAudioSession(audioSessionId: Int) {
        if (audioSessionId <= 0) return
        val sessionChanged = attachedSessionId != audioSessionId
        if (sessionChanged) {
            releaseNativeOnly()
            attachedSessionId = audioSessionId
        }
        val current = _state.value
        if (!current.enabled) {
            // Lazy-attach: jangan tempel native Equalizer/BassBoost/LoudnessEnhancer saat EQ nonaktif
            // agar AudioFlinger tetap memakai jalur hardware/Dolby Atmos penuh tanpa atenuasi headroom 3-6 dB.
            releaseNativeOnly()
            if (!current.isAttached) {
                _state.value = current.copy(isAttached = true)
            }
            return
        }
        syncNativeEffectsForState(current)
    }

    private fun syncNativeEffectsForState(st: AudioEffectsState) {
        val sessionId = attachedSessionId
        if (sessionId <= 0) return
        if (!st.enabled) {
            releaseNativeOnly()
            return
        }

        val needsEq = st.bandLevelsMb.any { it != 0 } || st.preset != AudioEqPreset.FLAT
        val needsBass = st.bassBoostStrength > 0
        val needsLoudness = st.loudnessGainMb > 0

        var bandCount = st.bandLevelsMb.size.coerceAtLeast(5)
        var minMb = st.minBandLevelMb
        var maxMb = st.maxBandLevelMb
        var centerHz = st.bandCenterHz

        if (needsEq) {
            if (equalizer == null) {
                try {
                    val eq = Equalizer(0, sessionId)
                    equalizer = eq
                    val numBands = eq.numberOfBands.toInt().coerceIn(1, 16)
                    val range = eq.bandLevelRange
                    if (range != null && range.size >= 2) {
                        minMb = range[0].toInt()
                        maxMb = range[1].toInt()
                    }
                    bandCount = numBands
                    centerHz = List(numBands) { idx ->
                        try {
                            (eq.getCenterFreq(idx.toShort()) / 1000).coerceAtLeast(20)
                        } catch (_: Throwable) {
                            defaultFrequencyForIndex(idx, numBands)
                        }
                    }
                } catch (t: Throwable) {
                    Log.w(TAG, "Equalizer native tidak tersedia: ${t.message}")
                    equalizer = null
                }
            }
        } else if (equalizer != null) {
            try { equalizer?.release() } catch (_: Throwable) {}
            equalizer = null
        }

        if (needsBass) {
            if (bassBoost == null) {
                try {
                    bassBoost = BassBoost(0, sessionId)
                } catch (t: Throwable) {
                    Log.w(TAG, "BassBoost native tidak tersedia: ${t.message}")
                    bassBoost = null
                }
            }
        } else if (bassBoost != null) {
            try { bassBoost?.release() } catch (_: Throwable) {}
            bassBoost = null
        }

        if (needsLoudness) {
            if (loudnessEnhancer == null) {
                try {
                    loudnessEnhancer = LoudnessEnhancer(sessionId)
                } catch (t: Throwable) {
                    Log.w(TAG, "LoudnessEnhancer native tidak tersedia: ${t.message}")
                    loudnessEnhancer = null
                }
            }
        } else if (loudnessEnhancer != null) {
            try { loudnessEnhancer?.release() } catch (_: Throwable) {}
            loudnessEnhancer = null
        }

        val resizedBands = if (st.bandLevelsMb.size == bandCount) {
            st.bandLevelsMb.map { it.coerceIn(minMb, maxMb) }
        } else if (st.preset != AudioEqPreset.CUSTOM) {
            presetCurveForBands(st.preset, bandCount, minMb, maxMb)
        } else {
            resampleCurve(st.bandLevelsMb, bandCount, minMb, maxMb)
        }

        val updated = st.copy(
            bandLevelsMb = resizedBands,
            bandCenterHz = centerHz,
            minBandLevelMb = minMb,
            maxBandLevelMb = maxMb,
            isAttached = true,
        )
        if (updated != _state.value) {
            _state.value = updated
        }
        applyToNativeEffects(updated)
    }

    @Synchronized
    fun setEnabled(enabled: Boolean) {
        val updated = _state.value.copy(enabled = enabled)
        _state.value = updated
        syncNativeEffectsForState(updated)
        saveToDisk(updated)
    }

    @Synchronized
    fun applyPreset(preset: AudioEqPreset) {
        val current = _state.value
        val count = current.bandLevelsMb.size.coerceAtLeast(5)
        val levels = presetCurveForBands(preset, count, current.minBandLevelMb, current.maxBandLevelMb)
        val recommendedBass = when (preset) {
            AudioEqPreset.BASS_BOOST -> 450
            AudioEqPreset.ROCK -> 250
            AudioEqPreset.FLAT -> 0
            AudioEqPreset.VOCAL -> 0
            AudioEqPreset.TREBLE -> 0
            AudioEqPreset.NIGHT -> 100
            AudioEqPreset.CUSTOM -> current.bassBoostStrength
        }
        val updated = current.copy(
            enabled = true,
            preset = preset,
            bandLevelsMb = levels,
            bassBoostStrength = recommendedBass,
        )
        _state.value = updated
        syncNativeEffectsForState(updated)
        saveToDisk(updated)
    }

    @Synchronized
    fun setBandLevel(bandIndex: Int, levelMb: Int) {
        val current = _state.value
        if (bandIndex !in current.bandLevelsMb.indices) return
        val clamped = levelMb.coerceIn(current.minBandLevelMb, current.maxBandLevelMb)
        val newBands = current.bandLevelsMb.toMutableList().apply {
            this[bandIndex] = clamped
        }
        val updated = current.copy(
            enabled = true,
            preset = AudioEqPreset.CUSTOM,
            bandLevelsMb = newBands,
        )
        _state.value = updated
        syncNativeEffectsForState(updated)
        saveToDisk(updated)
    }

    @Synchronized
    fun setBassBoost(strength: Int) {
        val clamped = strength.coerceIn(0, MAX_BASS_STRENGTH)
        val current = _state.value
        val updated = current.copy(
            enabled = if (clamped > 0) true else current.enabled,
            bassBoostStrength = clamped,
        )
        _state.value = updated
        syncNativeEffectsForState(updated)
        saveToDisk(updated)
    }

    @Synchronized
    fun setLoudnessGain(gainMb: Int) {
        val clamped = gainMb.coerceIn(0, MAX_LOUDNESS_GAIN_MB)
        val current = _state.value
        val updated = current.copy(
            enabled = if (clamped > 0) true else current.enabled,
            loudnessGainMb = clamped,
        )
        _state.value = updated
        syncNativeEffectsForState(updated)
        saveToDisk(updated)
    }

    @Synchronized
    fun reset() {
        val current = _state.value
        val updated = current.copy(
            enabled = false,
            preset = AudioEqPreset.FLAT,
            bandLevelsMb = List(current.bandLevelsMb.size.coerceAtLeast(5)) { 0 },
            bassBoostStrength = 0,
            loudnessGainMb = 0,
        )
        _state.value = updated
        syncNativeEffectsForState(updated)
        saveToDisk(updated)
    }

    @Synchronized
    fun release() {
        releaseNativeOnly()
        attachedSessionId = 0
        _state.value = _state.value.copy(isAttached = false)
    }

    private fun releaseNativeOnly() {
        try { equalizer?.release() } catch (_: Throwable) {}
        try { bassBoost?.release() } catch (_: Throwable) {}
        try { loudnessEnhancer?.release() } catch (_: Throwable) {}
        equalizer = null
        bassBoost = null
        loudnessEnhancer = null
    }

    private fun applyToNativeEffects(st: AudioEffectsState) {
        try {
            equalizer?.let { eq ->
                eq.enabled = st.enabled
                if (st.enabled) {
                    val bands = eq.numberOfBands.toInt()
                    for (i in 0 until bands) {
                        val target = st.bandLevelsMb.getOrElse(i) { 0 }
                            .coerceIn(st.minBandLevelMb, st.maxBandLevelMb)
                        eq.setBandLevel(i.toShort(), target.toShort())
                    }
                }
            }
        } catch (t: Throwable) {
            Log.w(TAG, "Gagal menerapkan Equalizer: ${t.message}")
        }

        try {
            bassBoost?.let { bb ->
                val active = st.enabled && st.bassBoostStrength > 0
                bb.enabled = active
                if (active && bb.strengthSupported) {
                    bb.setStrength(st.bassBoostStrength.coerceIn(0, MAX_BASS_STRENGTH).toShort())
                }
            }
        } catch (t: Throwable) {
            Log.w(TAG, "Gagal menerapkan BassBoost: ${t.message}")
        }

        try {
            loudnessEnhancer?.let { le ->
                val active = st.enabled && st.loudnessGainMb > 0
                le.enabled = active
                if (active) {
                    le.setTargetGain(st.loudnessGainMb.coerceIn(0, MAX_LOUDNESS_GAIN_MB))
                }
            }
        } catch (t: Throwable) {
            Log.w(TAG, "Gagal menerapkan LoudnessEnhancer: ${t.message}")
        }
    }

    /**
     * Menghasilkan kurva EQ (dalam millibel) yang beradaptasi terhadap jumlah band perangkat.
     */
    internal fun presetCurveForBands(
        preset: AudioEqPreset,
        bandCount: Int,
        minMb: Int = -1200,
        maxMb: Int = 1200,
    ): List<Int> {
        // Basis 5-band (60Hz, 230Hz, 910Hz, 3.6kHz, 14kHz) dalam millibel (100 mB = 1 dB)
        val base5 = when (preset) {
            AudioEqPreset.FLAT -> listOf(0, 0, 0, 0, 0)
            AudioEqPreset.BASS_BOOST -> listOf(550, 350, 0, 100, 150)
            AudioEqPreset.ROCK -> listOf(450, 200, -100, 300, 450)
            AudioEqPreset.VOCAL -> listOf(-150, 100, 450, 350, 100)
            AudioEqPreset.TREBLE -> listOf(-100, 0, 150, 400, 550)
            AudioEqPreset.NIGHT -> listOf(200, 100, 250, 0, -250)
            AudioEqPreset.CUSTOM -> listOf(0, 0, 0, 0, 0)
        }
        return resampleCurve(base5, bandCount.coerceAtLeast(1), minMb, maxMb)
    }

    internal fun resampleCurve(
        source: List<Int>,
        targetCount: Int,
        minMb: Int,
        maxMb: Int,
    ): List<Int> {
        if (source.isEmpty()) return List(targetCount) { 0 }
        if (source.size == targetCount) return source.map { it.coerceIn(minMb, maxMb) }
        if (targetCount == 1) return listOf(source.first().coerceIn(minMb, maxMb))
        return List(targetCount) { i ->
            val pos = i.toFloat() * (source.size - 1) / (targetCount - 1)
            val lo = pos.toInt().coerceIn(0, source.lastIndex)
            val hi = (lo + 1).coerceIn(0, source.lastIndex)
            val frac = pos - lo
            val interpolated = (source[lo] + (source[hi] - source[lo]) * frac).roundToInt()
            interpolated.coerceIn(minMb, maxMb)
        }
    }

    internal fun formatFrequencyLabel(hz: Int): String {
        return if (hz >= 1000) {
            val khz = hz / 1000f
            if (hz % 1000 == 0) "${hz / 1000}kHz" else String.format(java.util.Locale.US, "%.1fkHz", khz)
        } else {
            "${hz}Hz"
        }
    }

    private fun defaultFrequencyForIndex(index: Int, total: Int): Int {
        val base = listOf(60, 230, 910, 3600, 14000)
        if (total == 5 && index in base.indices) return base[index]
        val ratio = if (total <= 1) 0.5 else index.toDouble() / (total - 1)
        return (60.0 * Math.pow(14000.0 / 60.0, ratio)).roundToInt()
    }

    internal fun serializeState(st: AudioEffectsState): String {
        return JSONObject().apply {
            put("enabled", st.enabled)
            put("preset", st.preset.name)
            put("bandLevelsMb", JSONArray(st.bandLevelsMb))
            put("bassBoostStrength", st.bassBoostStrength)
            put("loudnessGainMb", st.loudnessGainMb)
        }.toString(2)
    }

    internal fun parseState(rawJson: String, base: AudioEffectsState = AudioEffectsState()): AudioEffectsState {
        if (rawJson.isBlank()) return base
        val obj = JSONObject(rawJson)
        val arr = obj.optJSONArray("bandLevelsMb")
        val bands = if (arr != null && arr.length() > 0) {
            List(arr.length()) { i -> arr.optInt(i, 0).coerceIn(base.minBandLevelMb, base.maxBandLevelMb) }
        } else {
            base.bandLevelsMb
        }
        return base.copy(
            enabled = obj.optBoolean("enabled", false),
            preset = AudioEqPreset.fromName(obj.optString("preset", AudioEqPreset.FLAT.name)),
            bandLevelsMb = bands,
            bassBoostStrength = obj.optInt("bassBoostStrength", 0).coerceIn(0, MAX_BASS_STRENGTH),
            loudnessGainMb = obj.optInt("loudnessGainMb", 0).coerceIn(0, MAX_LOUDNESS_GAIN_MB),
        )
    }

    private fun getFile(): File? {
        val ctx = appContext ?: return null
        return File(ctx.filesDir, EFFECTS_FILE_NAME)
    }

    private fun loadFromDisk() {
        val file = getFile() ?: return
        if (!file.exists() || file.length() <= 0L) return
        try {
            val raw = file.readText(Charsets.UTF_8)
            _state.value = parseState(raw, _state.value)
        } catch (e: Exception) {
            Log.w(TAG, "Gagal memuat konfigurasi EQ: ${e.message}")
        }
    }

    private fun saveToDisk(st: AudioEffectsState) {
        val file = getFile() ?: return
        try {
            val tmp = File(file.parentFile, "$EFFECTS_FILE_NAME.tmp")
            FileOutputStream(tmp).use { fos ->
                OutputStreamWriter(fos, Charsets.UTF_8).use { writer ->
                    writer.write(serializeState(st))
                    writer.flush()
                }
            }
            if (file.exists()) file.delete()
            if (!tmp.renameTo(file)) {
                tmp.copyTo(file, overwrite = true)
                tmp.delete()
            }
        } catch (e: Exception) {
            Log.w(TAG, "Gagal menyimpan konfigurasi EQ: ${e.message}")
        }
    }

    @Synchronized
    internal fun resetForTest() {
        releaseNativeOnly()
        attachedSessionId = 0
        appContext = null
        _state.value = AudioEffectsState()
    }
}
