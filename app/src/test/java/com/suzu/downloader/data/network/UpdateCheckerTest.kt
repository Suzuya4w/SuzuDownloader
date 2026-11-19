package com.suzu.downloader.data.network

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UpdateCheckerTest {

    @Test
    fun isNewerVersion_detectsNewerMajorMinorPatch() {
        assertTrue(UpdateChecker.isNewerVersion("1.1.0", "1.0.0"))
        assertTrue(UpdateChecker.isNewerVersion("2.0.0", "1.9.9"))
        assertTrue(UpdateChecker.isNewerVersion("1.0.1", "1.0.0"))
        assertTrue(UpdateChecker.isNewerVersion("1.0.0.1", "1.0.0"))
    }

    @Test
    fun isNewerVersion_returnsFalseForOlderOrSame() {
        assertFalse(UpdateChecker.isNewerVersion("1.0.0", "1.0.0"))
        assertFalse(UpdateChecker.isNewerVersion("1.0", "1.0"))
        assertFalse(UpdateChecker.isNewerVersion("0.9.9", "1.0.0"))
        assertFalse(UpdateChecker.isNewerVersion("1.0.0", "1.1.0"))
        assertFalse(UpdateChecker.isNewerVersion("", "1.0.0"))
    }
}
