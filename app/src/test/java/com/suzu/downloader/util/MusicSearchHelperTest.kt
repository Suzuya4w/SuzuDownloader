package com.suzu.downloader.util

import android.media.AudioDeviceInfo
import android.os.Build
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MusicSearchHelperTest {

    @Test
    fun wiredAndUsbHeadsets_areDetectedAcrossApiLevels() {
        val blockedTypes = listOf(
            AudioDeviceInfo.TYPE_WIRED_HEADSET,
            AudioDeviceInfo.TYPE_WIRED_HEADPHONES,
            AudioDeviceInfo.TYPE_USB_HEADSET,
            AudioDeviceInfo.TYPE_USB_DEVICE,
            AudioDeviceInfo.TYPE_BLUETOOTH_A2DP,
            AudioDeviceInfo.TYPE_BLUETOOTH_SCO,
        )
        for (type in blockedTypes) {
            assertTrue(
                "Expected device type $type to be flagged as headset/BT output",
                MusicSearchHelper.isHeadsetOrExternalAudioDevice(type, sdkInt = Build.VERSION_CODES.O),
            )
        }
    }

    @Test
    fun bleHeadsetAndHearingAid_respectApiGuards() {
        assertFalse(
            MusicSearchHelper.isHeadsetOrExternalAudioDevice(
                AudioDeviceInfo.TYPE_BLE_HEADSET,
                sdkInt = Build.VERSION_CODES.R,
            )
        )
        assertTrue(
            MusicSearchHelper.isHeadsetOrExternalAudioDevice(
                AudioDeviceInfo.TYPE_BLE_HEADSET,
                sdkInt = Build.VERSION_CODES.S,
            )
        )

        assertFalse(
            MusicSearchHelper.isHeadsetOrExternalAudioDevice(
                AudioDeviceInfo.TYPE_HEARING_AID,
                sdkInt = Build.VERSION_CODES.O_MR1,
            )
        )
        assertTrue(
            MusicSearchHelper.isHeadsetOrExternalAudioDevice(
                AudioDeviceInfo.TYPE_HEARING_AID,
                sdkInt = Build.VERSION_CODES.P,
            )
        )
    }

    @Test
    fun builtInSpeakerOnly_isNotBlocked() {
        assertFalse(
            MusicSearchHelper.shouldBlockForOutputDeviceTypes(
                listOf(AudioDeviceInfo.TYPE_BUILTIN_SPEAKER, AudioDeviceInfo.TYPE_BUILTIN_EARPIECE),
                sdkInt = Build.VERSION_CODES.TIRAMISU,
            )
        )
        assertFalse(
            MusicSearchHelper.shouldBlockForOutputDeviceTypes(
                emptyList(),
                sdkInt = Build.VERSION_CODES.TIRAMISU,
            )
        )
        assertTrue(
            MusicSearchHelper.shouldBlockForOutputDeviceTypes(
                listOf(AudioDeviceInfo.TYPE_BUILTIN_SPEAKER, AudioDeviceInfo.TYPE_BLUETOOTH_A2DP),
                sdkInt = Build.VERSION_CODES.TIRAMISU,
            )
        )
    }

    @Test
    fun micReleaseDetector_ignoresInitialZero_andTriggersAfterCaptureEnds() {
        var releaseCount = 0
        var pendingDebounce: (() -> Unit)? = null
        val detector = MicReleaseDetector(
            debounceMs = 500L,
            onMicReleased = { releaseCount++ },
            scheduleDebounce = { _, action -> pendingDebounce = action },
            cancelDebounce = { pendingDebounce = null },
        )

        // Sebelum Google App mulai merekam (count = 0) -> tidak boleh langsung pause
        detector.onActiveRecordingCountChanged(0)
        assertFalse(detector.hasObservedMicCapture)
        assertEquals(null, pendingDebounce)
        assertEquals(0, releaseCount)

        // Google Sound Search mulai mendengar (count = 1)
        detector.onActiveRecordingCountChanged(1)
        assertTrue(detector.hasObservedMicCapture)
        assertEquals(null, pendingDebounce)

        // Lagu ketemu -> mic dilepas (count = 0) -> debounce dijadwalkan
        detector.onActiveRecordingCountChanged(0)
        assertTrue(pendingDebounce != null)
        assertEquals(0, releaseCount)

        // Debounce selesai -> onMicReleased terpanggil tepat 1 kali
        pendingDebounce?.invoke()
        assertEquals(1, releaseCount)

        // Event susulan setelah selesai diabaikan
        detector.onActiveRecordingCountChanged(1)
        detector.onActiveRecordingCountChanged(0)
        assertEquals(1, releaseCount)
    }

    @Test
    fun micReleaseDetector_cancelsDebounceOnMicFlicker_andOnStop() {
        var releaseCount = 0
        var pendingDebounce: (() -> Unit)? = null
        val detector = MicReleaseDetector(
            debounceMs = 500L,
            onMicReleased = { releaseCount++ },
            scheduleDebounce = { _, action -> pendingDebounce = action },
            cancelDebounce = { pendingDebounce = null },
        )

        detector.onActiveRecordingCountChanged(1)
        detector.onActiveRecordingCountChanged(0)
        assertTrue(pendingDebounce != null)

        // Mic sempat re-init lagi sebelum 500ms -> debounce dibatalkan
        detector.onActiveRecordingCountChanged(1)
        assertEquals(null, pendingDebounce)
        assertEquals(0, releaseCount)

        // Lepas mic lagi, lalu user tekan Back (stop) sebelum debounce habis -> tidak pause
        detector.onActiveRecordingCountChanged(0)
        val staleAction = pendingDebounce
        detector.stop()
        staleAction?.invoke()
        assertEquals(0, releaseCount)
    }
}
