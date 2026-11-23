package com.suzu.downloader.adblock

import android.content.Context
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject
import java.io.File

data class CosmeticResources(
    val hideSelectors: List<String>,
    val injectedScript: String,
    val genericHide: Boolean,
)

class BraveAdblockManager private constructor(context: Context) {

    private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    @Volatile
    private var enginePtr: Long = 0L
    private val readySignal = CompletableDeferred<Boolean>()
    private val lock = Any()

    init {
        scope.launch {
            initEngine(context.applicationContext)
        }
    }

    companion object {
        private const val CACHE_FILE_NAME = "adblock_rules_v2.dat"
        private const val ASSETS_RULES_FILE = "adblock_rules.txt"
        private const val ASSETS_RESOURCES_FILE = "resources.json"

        const val DOCUMENT_START_BOOTSTRAP_JS = """
(function() {
    if (window.__suzu_doc_start_installed) return;
    window.__suzu_doc_start_installed = true;

    // 1. Suntikkan CSS hide & scriptlet domain sebelum DOM selesai diparsing
    try {
        if (window.SuzuShieldBridge && location.href && location.href.startsWith('http')) {
            var payload = window.SuzuShieldBridge.getCosmeticPayload(location.href);
            if (payload) {
                (new Function(payload))();
            }
        }
    } catch (e) {}

    // 2. Blokir window.open() ke domain eksternal / ad network
    var origOpen = window.open;
    window.open = function(url, target, features) {
        try {
            if (!url || url === 'about:blank') return null;
            var resolved = new URL(url, location.href);
            if (resolved.hostname !== location.hostname) {
                return null;
            }
        } catch (e) {
            return null;
        }
        return origOpen.apply(this, arguments);
    };
})();
"""

        @Volatile
        private var INSTANCE: BraveAdblockManager? = null

        fun getInstance(context: Context): BraveAdblockManager {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: BraveAdblockManager(context).also { INSTANCE = it }
            }
        }

        /**
         * Menghasilkan script JavaScript lengkap (CSS injection + anti-adblock defusers)
         * untuk disuntikkan sebelum DOM selesai dimuat (addDocumentStartJavaScript).
         */
        fun generateCosmeticScript(cosmetic: CosmeticResources?): String {
            val selectors = cosmetic?.hideSelectors.orEmpty()
            val scriptlet = cosmetic?.injectedScript.orEmpty()

            val cssBlock = if (selectors.isNotEmpty()) {
                val safeCssRule = JSONObject.quote(
                    "${selectors.joinToString(", ")} { display: none !important; visibility: hidden !important; height: 0 !important; width: 0 !important; }"
                )
                """
                (function() {
                    var style = document.createElement('style');
                    style.type = 'text/css';
                    style.textContent = $safeCssRule;
                    (document.head || document.documentElement).appendChild(style);
                })();
                """.trimIndent()
            } else ""

            val scriptletBlock = if (scriptlet.isNotBlank()) {
                """
                try {
                    $scriptlet
                } catch(e) {}
                """.trimIndent()
            } else ""

            // uBlock/Brave anti-adblock defuser stubs (melindungi pemutar video web dari freeze)
            val defuserBlock = """
            (function() {
                try {
                    window.fuckadblock = undefined;
                    window.BlockAdBlock = undefined;
                    window.canRunAds = true;
                    window.isAdBlocked = function() { return false; };
                } catch(e) {}
            })();
            """.trimIndent()

            return """
            (function() {
                if (window.__suzu_brave_shield_injected) return;
                window.__suzu_brave_shield_injected = true;
                $defuserBlock
                $cssBlock
                $scriptletBlock
            })();
            """.trimIndent()
        }
    }

    private fun initEngine(appContext: Context) {
        try {
            if (!BraveAdblockBridge.isAvailable()) return

            synchronized(lock) {
                if (enginePtr != 0L) return

                // Bersihkan cache lama (v1) bila ada
                val oldCache = File(appContext.filesDir, "adblock_rules.dat")
                if (oldCache.exists()) {
                    oldCache.delete()
                }

                val resourcesJson = try {
                    appContext.assets.open(ASSETS_RESOURCES_FILE)
                        .bufferedReader()
                        .use { it.readText() }
                } catch (_: Throwable) {
                    ""
                }

                val cacheFile = File(appContext.filesDir, CACHE_FILE_NAME)
                if (cacheFile.exists() && cacheFile.length() > 0) {
                    try {
                        val bytes = cacheFile.readBytes()
                        enginePtr = BraveAdblockBridge.createEngineFromSerialized(bytes, resourcesJson)
                    } catch (_: Throwable) {
                        enginePtr = 0L
                        cacheFile.delete()
                    }
                }

                if (enginePtr == 0L) {
                    try {
                        val rulesText = appContext.assets.open(ASSETS_RULES_FILE)
                            .bufferedReader()
                            .use { it.readText() }
                        val ptr = BraveAdblockBridge.createEngineFromRules(rulesText, resourcesJson)
                        enginePtr = ptr

                        if (ptr != 0L) {
                            val serialized = BraveAdblockBridge.serializeEngine(ptr)
                            if (serialized != null && serialized.isNotEmpty()) {
                                cacheFile.writeBytes(serialized)
                            }
                        }
                    } catch (_: Throwable) {}
                }
            }
        } finally {
            readySignal.complete(enginePtr != 0L)
        }
    }

    private fun ensureEngineReady() {
        if (enginePtr == 0L && !readySignal.isCompleted) {
            runBlocking {
                withTimeoutOrNull(5000L) {
                    readySignal.await()
                }
            }
        }
    }

    fun isEngineReady(): Boolean = enginePtr != 0L

    /**
     * Memeriksa apakah request jaringan harus diblokir oleh filter Brave adblock.
     */
    fun shouldBlockRequest(
        url: String,
        sourceUrl: String,
        requestType: String = "other",
        method: String = "GET",
    ): Boolean {
        if (url.isBlank()) return false
        ensureEngineReady()
        val safeSource = if (sourceUrl.isBlank()) url else sourceUrl
        return synchronized(lock) {
            if (enginePtr == 0L) return@synchronized false
            try {
                BraveAdblockBridge.shouldBlock(
                    enginePtr = enginePtr,
                    url = url,
                    sourceUrl = safeSource,
                    requestType = requestType.ifBlank { "other" },
                    method = method.ifBlank { "GET" },
                )
            } catch (_: Throwable) {
                false
            }
        }
    }

    /**
     * Mengambil sumber daya kosmetik (CSS selectors yang harus disembunyikan dan scriptlet defuser)
     * untuk halaman target.
     */
    fun getCosmeticResources(url: String): CosmeticResources? {
        if (url.isBlank()) return null
        ensureEngineReady()
        val jsonStr = synchronized(lock) {
            if (enginePtr == 0L) return@synchronized null
            try {
                BraveAdblockBridge.getCosmeticResources(enginePtr, url)
            } catch (_: Throwable) {
                null
            }
        } ?: return null

        return try {
            val json = JSONObject(jsonStr)
            val selectorsArray = json.optJSONArray("hide_selectors")
            val selectorsList = mutableListOf<String>()
            if (selectorsArray != null) {
                for (i in 0 until selectorsArray.length()) {
                    selectorsList.add(selectorsArray.getString(i))
                }
            }
            CosmeticResources(
                hideSelectors = selectorsList,
                injectedScript = json.optString("injected_script", ""),
                genericHide = json.optBoolean("generichide", false),
            )
        } catch (_: Exception) {
            null
        }
    }

    /**
     * Menghasilkan script JavaScript lengkap (CSS injection + anti-adblock defusers)
     * untuk disuntikkan sebelum DOM selesai dimuat (addDocumentStartJavaScript).
     */
    fun generateCosmeticScript(cosmetic: CosmeticResources?): String = Companion.generateCosmeticScript(cosmetic)
}
