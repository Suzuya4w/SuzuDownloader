package com.suzu.downloader.adblock

import org.junit.Assert.assertTrue
import org.junit.Test

class BraveAdblockManagerTest {

    @Test
    fun generateCosmeticScript_containsSelectorsAndDefuser() {
        val cosmetic = CosmeticResources(
            hideSelectors = listOf(".ad-banner", "#sponsor-box"),
            injectedScript = "console.log('defuser');",
            genericHide = false,
        )

        val script = BraveAdblockManager.generateCosmeticScript(cosmetic)

        assertTrue(script.contains(".ad-banner, #sponsor-box"))
        assertTrue(script.contains("display: none !important"))
        assertTrue(script.contains("canRunAds = true"))
        assertTrue(script.contains("window.fuckadblock = undefined"))
        assertTrue(script.contains("console.log('defuser')"))
    }
}
