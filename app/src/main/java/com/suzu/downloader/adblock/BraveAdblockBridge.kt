package com.suzu.downloader.adblock

class BraveAdblockBridge {

    companion object {
        private var isLibraryLoaded = false

        init {
            try {
                System.loadLibrary("suzu_adblock_jni")
                isLibraryLoaded = true
            } catch (t: Throwable) {
                android.util.Log.e("BraveAdblockBridge", "Gagal memuat native library suzu_adblock_jni", t)
                isLibraryLoaded = false
            }
        }

        fun isAvailable(): Boolean = isLibraryLoaded

        @JvmStatic
        external fun createEngineFromRules(rules: String, resourcesJson: String): Long

        @JvmStatic
        external fun createEngineFromSerialized(serialized: ByteArray, resourcesJson: String): Long

        @JvmStatic
        external fun serializeEngine(enginePtr: Long): ByteArray?

        @JvmStatic
        external fun shouldBlock(
            enginePtr: Long,
            url: String,
            sourceUrl: String,
            requestType: String,
            method: String,
        ): Boolean

        @JvmStatic
        external fun getCosmeticResources(enginePtr: Long, url: String): String?

        @JvmStatic
        external fun destroyEngine(enginePtr: Long)
    }
}
