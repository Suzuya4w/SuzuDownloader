package com.suzu.downloader.data.preferences

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class UserPreferencesRepositoryTest {

    @Test
    fun getReadablePathFromTreeUri_nullOrBlank_returnsNull() {
        assertNull(UserPreferencesRepository.getReadablePathFromTreeUri(null))
        assertNull(UserPreferencesRepository.getReadablePathFromTreeUri(""))
        assertNull(UserPreferencesRepository.getReadablePathFromTreeUri("   "))
    }

    @Test
    fun getReadablePathFromTreeUri_primaryStorage_formatsInternalStoragePath() {
        val uri = "content://com.android.externalstorage.documents/tree/primary%3ADownload%2FSuzuCustom"
        val label = UserPreferencesRepository.getReadablePathFromTreeUri(uri)
        assertEquals("Internal: /Download/SuzuCustom", label)
    }

    @Test
    fun getReadablePathFromTreeUri_sdCardStorage_formatsSdCardPath() {
        val uri = "content://com.android.externalstorage.documents/tree/1234-5678%3AMedia%2FDownloads"
        val label = UserPreferencesRepository.getReadablePathFromTreeUri(uri)
        assertEquals("SD Card (1234-5678): /Media/Downloads", label)
    }

    @Test
    fun defaultFileNameTemplate_isSuzuPlatformTitleTimestamp() {
        assertEquals("Suzu_{platform}_{title}_{timestamp}", UserPreferencesRepository.DEFAULT_FILE_NAME_TEMPLATE)
    }

    @Test
    fun defaultPlayerSkipDurationMs_is10Seconds() {
        assertEquals(10000L, UserPreferencesRepository.DEFAULT_PLAYER_SKIP_DURATION_MS)
    }

    @Test
    fun clampSplitAudioVolume_clampsOutOfRangeAndHandlesNaN() {
        assertEquals(0f, UserPreferencesRepository.clampSplitAudioVolume(-0.5f), 0.0001f)
        assertEquals(0.45f, UserPreferencesRepository.clampSplitAudioVolume(0.45f), 0.0001f)
        assertEquals(1f, UserPreferencesRepository.clampSplitAudioVolume(1.8f), 0.0001f)
        assertEquals(
            UserPreferencesRepository.DEFAULT_SPLIT_VOLUME,
            UserPreferencesRepository.clampSplitAudioVolume(Float.NaN),
            0.0001f,
        )
    }
}
