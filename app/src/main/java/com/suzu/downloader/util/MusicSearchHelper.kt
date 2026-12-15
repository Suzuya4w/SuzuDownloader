package com.suzu.downloader.util

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.media.AudioAttributes as PlatformAudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.media.AudioRecordingConfiguration
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.widget.Toast
import com.suzu.downloader.R
import com.suzu.downloader.ui.util.LocaleHelper
import com.suzu.downloader.ui.viewer.findActivity

enum class MusicSearchLaunchOutcome {
    LAUNCHED_GOOGLE,
    LAUNCHED_SHAZAM,
    BLOCKED_HEADSET,
    UNAVAILABLE,
}

/**
 * State machine deterministik untuk mendeteksi saat sesi pendengaran mikrofon berakhir:
 * hanya memicu [onMicReleased] setelah perekaman aktif (`count > 0`) pernah teramati lalu
 * turun ke `0` secara stabil selama [debounceMs] (menghindari false-pause saat mic re-init).
 */
internal class MicReleaseDetector(
    private val debounceMs: Long = MusicSearchHelper.MIC_RELEASE_DEBOUNCE_MS,
    private val onMicReleased: () -> Unit,
    private val scheduleDebounce: (delayMs: Long, action: () -> Unit) -> Unit,
    private val cancelDebounce: () -> Unit,
) {
    var hasObservedMicCapture: Boolean = false
        private set

    private var isStopped: Boolean = false

    fun onActiveRecordingCountChanged(activeCount: Int) {
        if (isStopped) return
        if (activeCount > 0) {
            hasObservedMicCapture = true
            cancelDebounce()
        } else if (hasObservedMicCapture) {
            cancelDebounce()
            scheduleDebounce(debounceMs) {
                if (!isStopped) {
                    isStopped = true
                    onMicReleased()
                }
            }
        }
    }

    fun stop() {
        isStopped = true
        cancelDebounce()
    }
}

/**
 * Helper delegasi pengenalan lagu ("Kenali Lagu" / Google Sound Search) tanpa API key eksternal
 * dan tanpa izin `RECORD_AUDIO` di aplikasi kita.
 *
 * Fitur pengaman:
 * - Memakai `Activity` aktif TANPA `FLAG_ACTIVITY_NEW_TASK` agar layar Sound Search menumpuk
 *   langsung di atas task aplikasi kita dan kembali saat Back.
 * - Mengecek rute output audio aktif (`USAGE_MEDIA` di Android 13+, fallback `GET_DEVICES_OUTPUTS`)
 *   untuk mendeteksi earphone kabel, dongle USB-C/DAC, Bluetooth A2DP/SCO, BLE Headset, atau Hearing Aid.
 * - Memantau pelepasan mikrofon via `AudioManager.AudioRecordingCallback` (tanpa izin `RECORD_AUDIO`)
 *   untuk mem-pause pemutar otomatis begitu Google Sound Search / Shazam selesai mendengarkan
 *   (lagu sudah ketemu), lengkap dengan timeout cadangan jika ROM membatasi callback lintas aplikasi.
 * - Fallback otomatis ke Shazam (`com.shazam.android`) jika Google App tidak terpasang/dinonaktifkan,
 *   tanpa memulihkan state/audio focus terlalu cepat sebelum fallback dicoba.
 */
object MusicSearchHelper {

    const val GOOGLE_APP_PACKAGE = "com.google.android.googlequicksearchbox"
    const val ACTION_GOOGLE_MUSIC_SEARCH = "com.google.android.googlequicksearchbox.MUSIC_SEARCH"
    const val SHAZAM_PACKAGE = "com.shazam.android"

    const val MIC_RELEASE_DEBOUNCE_MS = 500L
    const val GOOGLE_NO_MIC_SIGNAL_TIMEOUT_MS = 15_000L
    const val SHAZAM_NO_MIC_SIGNAL_TIMEOUT_MS = 25_000L
    const val MAX_SEARCH_SESSION_TIMEOUT_MS = 35_000L

    private class ActiveMonitorSession(
        val audioManager: AudioManager?,
        val mainHandler: Handler,
        val detector: MicReleaseDetector,
        var recordingCallback: AudioManager.AudioRecordingCallback? = null,
        var debounceRunnable: Runnable? = null,
        var fallbackTimeoutRunnable: Runnable? = null,
        var maxTimeoutRunnable: Runnable? = null,
    ) {
        fun cleanup() {
            detector.stop()
            debounceRunnable?.let { mainHandler.removeCallbacks(it) }
            debounceRunnable = null
            fallbackTimeoutRunnable?.let { mainHandler.removeCallbacks(it) }
            fallbackTimeoutRunnable = null
            maxTimeoutRunnable?.let { mainHandler.removeCallbacks(it) }
            maxTimeoutRunnable = null
            recordingCallback?.let { cb ->
                runCatching { audioManager?.unregisterAudioRecordingCallback(cb) }
            }
            recordingCallback = null
        }
    }

    private var activeSession: ActiveMonitorSession? = null

    internal fun isHeadsetOrExternalAudioDevice(
        deviceType: Int,
        sdkInt: Int = Build.VERSION.SDK_INT,
    ): Boolean {
        return when (deviceType) {
            AudioDeviceInfo.TYPE_WIRED_HEADSET,
            AudioDeviceInfo.TYPE_WIRED_HEADPHONES,
            AudioDeviceInfo.TYPE_USB_HEADSET,
            AudioDeviceInfo.TYPE_USB_DEVICE,
            AudioDeviceInfo.TYPE_BLUETOOTH_A2DP,
            AudioDeviceInfo.TYPE_BLUETOOTH_SCO -> true
            else -> {
                val isHearingAid = sdkInt >= Build.VERSION_CODES.P &&
                    deviceType == AudioDeviceInfo.TYPE_HEARING_AID
                val isBleHeadset = sdkInt >= Build.VERSION_CODES.S &&
                    deviceType == AudioDeviceInfo.TYPE_BLE_HEADSET
                isHearingAid || isBleHeadset
            }
        }
    }

    internal fun shouldBlockForOutputDeviceTypes(
        sinkDeviceTypes: Iterable<Int>,
        sdkInt: Int = Build.VERSION.SDK_INT,
    ): Boolean = sinkDeviceTypes.any { type -> isHeadsetOrExternalAudioDevice(type, sdkInt) }

    fun hasActiveHeadsetOrBluetoothOutput(context: Context): Boolean {
        val manager = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return false
        val activeDevices: List<AudioDeviceInfo>? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val mediaAttrs = PlatformAudioAttributes.Builder()
                .setUsage(PlatformAudioAttributes.USAGE_MEDIA)
                .setContentType(PlatformAudioAttributes.CONTENT_TYPE_MUSIC)
                .build()
            runCatching { manager.getAudioDevicesForAttributes(mediaAttrs) }
                .getOrNull()
                ?.takeIf { it.isNotEmpty() }
        } else {
            null
        }
        val outputDevices = activeDevices
            ?: runCatching { manager.getDevices(AudioManager.GET_DEVICES_OUTPUTS).toList() }
                .getOrDefault(emptyList())
        return shouldBlockForOutputDeviceTypes(
            sinkDeviceTypes = outputDevices.asSequence()
                .filter { it.isSink }
                .map { it.type }
                .asIterable(),
        )
    }

    fun buildGoogleMusicSearchIntent(): Intent {
        return Intent(ACTION_GOOGLE_MUSIC_SEARCH).apply {
            setPackage(GOOGLE_APP_PACKAGE)
        }
    }

    fun showLocalizedToast(context: Context, resId: Int, duration: Int = Toast.LENGTH_SHORT) {
        val locContext = LocaleHelper.getLocalizedContext(context)
        Toast.makeText(context, locContext.getString(resId), duration).show()
    }

    /**
     * Menghentikan pemantauan sesi pencarian lagu aktif (dipanggil saat pengguna kembali ke
     * aplikasi pada `ON_RESUME` atau saat komponen pemutar dilepas).
     */
    fun stopActiveSession() {
        val session = activeSession ?: return
        activeSession = null
        session.cleanup()
    }

    private fun startMonitorSession(
        context: Context,
        onSearchFinished: () -> Unit,
    ): ActiveMonitorSession {
        stopActiveSession()
        val audioManager = context.applicationContext
            .getSystemService(Context.AUDIO_SERVICE) as? AudioManager
        val mainHandler = Handler(Looper.getMainLooper())

        lateinit var session: ActiveMonitorSession
        fun completeSession() {
            if (activeSession !== session) return
            activeSession = null
            session.cleanup()
            onSearchFinished()
        }

        val detector = MicReleaseDetector(
            debounceMs = MIC_RELEASE_DEBOUNCE_MS,
            onMicReleased = { completeSession() },
            scheduleDebounce = { delayMs, action ->
                val runnable = Runnable { action() }
                session.debounceRunnable = runnable
                mainHandler.postDelayed(runnable, delayMs)
            },
            cancelDebounce = {
                session.debounceRunnable?.let { mainHandler.removeCallbacks(it) }
                session.debounceRunnable = null
            },
        )

        session = ActiveMonitorSession(
            audioManager = audioManager,
            mainHandler = mainHandler,
            detector = detector,
        )

        if (audioManager != null) {
            val callback = object : AudioManager.AudioRecordingCallback() {
                override fun onRecordingConfigChanged(configs: MutableList<AudioRecordingConfiguration>?) {
                    if (activeSession !== session) return
                    session.detector.onActiveRecordingCountChanged(configs?.size ?: 0)
                }
            }
            val registered = runCatching {
                audioManager.registerAudioRecordingCallback(callback, mainHandler)
                true
            }.getOrDefault(false)
            if (registered) {
                session.recordingCallback = callback
                val initialActive = runCatching {
                    audioManager.activeRecordingConfigurations.size
                }.getOrDefault(0)
                if (initialActive > 0) {
                    session.detector.onActiveRecordingCountChanged(initialActive)
                }
            }
        }

        activeSession = session
        return session
    }

    private fun armSessionTimeouts(
        session: ActiveMonitorSession,
        noMicSignalTimeoutMs: Long,
        onSearchFinished: () -> Unit,
    ) {
        fun completeSession() {
            if (activeSession !== session) return
            activeSession = null
            session.cleanup()
            onSearchFinished()
        }

        val fallbackRunnable = Runnable {
            if (activeSession === session && !session.detector.hasObservedMicCapture) {
                completeSession()
            }
        }
        val maxRunnable = Runnable {
            if (activeSession === session) {
                completeSession()
            }
        }
        session.fallbackTimeoutRunnable = fallbackRunnable
        session.maxTimeoutRunnable = maxRunnable
        session.mainHandler.postDelayed(fallbackRunnable, noMicSignalTimeoutMs)
        session.mainHandler.postDelayed(maxRunnable, MAX_SEARCH_SESSION_TIMEOUT_MS)
    }

    /**
     * Meluncurkan Google Sound Search (atau fallback Shazam).
     *
     * @param bypassHeadsetCheck lewati pengecekan earphone/Bluetooth (mis. pengguna memilih "Tetap Lanjutkan" saat memakai speaker Bluetooth).
     * @param onBeforeLaunch dipanggil tepat sebelum `startActivity` untuk menandai `isSearchingMusic = true`,
     *   menonaktifkan Audio Focus sementara, dan mencegah Auto-PiP.
     * @param onSearchFinished dipanggil di Main Thread ketika sesi pendengaran mikrofon berakhir
     *   (lagu sudah ketemu/berhenti mendengar) atau batas waktu cadangan tercapai saat aplikasi masih di background.
     * @param onLaunchFailed dipanggil HANYA jika Google App DAN Shazam sama-sama gagal diluncurkan,
     *   sehingga state & Audio Focus tidak pulih prematur saat fallback Shazam berhasil dibuka.
     * @param onHeadsetBlocked callback opsional untuk menampilkan dialog/snackbar peringatan headset;
     *   jika `null`, helper menampilkan Toast terlokalisasi.
     */
    fun launchMusicSearch(
        context: Context,
        bypassHeadsetCheck: Boolean = false,
        onBeforeLaunch: () -> Unit = {},
        onSearchFinished: () -> Unit = {},
        onLaunchFailed: () -> Unit = {},
        onHeadsetBlocked: (() -> Unit)? = null,
    ): MusicSearchLaunchOutcome {
        if (!bypassHeadsetCheck && hasActiveHeadsetOrBluetoothOutput(context)) {
            if (onHeadsetBlocked != null) {
                onHeadsetBlocked()
            } else {
                showLocalizedToast(context, R.string.music_search_headset_warning, Toast.LENGTH_LONG)
            }
            return MusicSearchLaunchOutcome.BLOCKED_HEADSET
        }

        val activity = context.findActivity()
        val monitorSession = startMonitorSession(context, onSearchFinished)
        onBeforeLaunch()

        val googleIntent = buildGoogleMusicSearchIntent()
        try {
            if (activity != null) {
                activity.startActivity(googleIntent)
            } else {
                googleIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                context.startActivity(googleIntent)
            }
            armSessionTimeouts(
                session = monitorSession,
                noMicSignalTimeoutMs = GOOGLE_NO_MIC_SIGNAL_TIMEOUT_MS,
                onSearchFinished = onSearchFinished,
            )
            return MusicSearchLaunchOutcome.LAUNCHED_GOOGLE
        } catch (_: ActivityNotFoundException) {
            // Lanjut ke fallback Shazam di bawah
        } catch (_: SecurityException) {
            // Lanjut ke fallback Shazam di bawah
        }

        val shazamIntent = runCatching {
            context.packageManager.getLaunchIntentForPackage(SHAZAM_PACKAGE)
        }.getOrNull()
        if (shazamIntent != null) {
            try {
                if (activity != null) {
                    activity.startActivity(shazamIntent)
                } else {
                    shazamIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    context.startActivity(shazamIntent)
                }
                armSessionTimeouts(
                    session = monitorSession,
                    noMicSignalTimeoutMs = SHAZAM_NO_MIC_SIGNAL_TIMEOUT_MS,
                    onSearchFinished = onSearchFinished,
                )
                showLocalizedToast(context, R.string.music_search_fallback_shazam, Toast.LENGTH_SHORT)
                return MusicSearchLaunchOutcome.LAUNCHED_SHAZAM
            } catch (_: ActivityNotFoundException) {
                // Jatuh ke error unavailable di bawah
            } catch (_: SecurityException) {
                // Jatuh ke error unavailable di bawah
            }
        }

        stopActiveSession()
        onLaunchFailed()
        showLocalizedToast(context, R.string.music_search_app_unavailable, Toast.LENGTH_LONG)
        return MusicSearchLaunchOutcome.UNAVAILABLE
    }
}
