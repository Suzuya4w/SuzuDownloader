package com.suzu.downloader.sniffer

import com.suzu.downloader.R
import com.suzu.downloader.ui.util.AppStrings

import android.content.Context
import com.suzu.downloader.data.media.MediaStoreManager
import com.suzu.downloader.data.network.NetworkClientProvider
import com.suzu.downloader.data.preferences.RarBufferingMode
import com.suzu.downloader.data.preferences.RarStreamStrategy
import com.suzu.downloader.data.preferences.UserPreferencesRepository
import com.suzu.downloader.downloader.DownloadFormatUtils
import com.suzu.downloader.scraper.FileHosterResolver
import com.suzu.downloader.scraper.MegaResolver
import com.suzu.downloader.scraper.RemoteRarReader
import com.suzu.downloader.scraper.RemoteZipReader
import okhttp3.Call
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.io.RandomAccessFile
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import java.util.zip.Inflater
import java.util.zip.InflaterInputStream
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Proxy HTTP lokal (`http://127.0.0.1:<port>/archive/<token>/<filename>`) untuk memutar
 * atau mengunduh berkas video/audio langsung dari dalam arsip `.zip` maupun `.rar`
 * (baik mode Store `-m0` via HTTP Range maupun mode terkompresi `-m1`–`-m5` / solid
 * melalui rolling cache `libarchive` JNI) tanpa perlu mengunduh/mengekstrak keseluruhan arsip.
 */
object LocalZipStreamServer {

    data class RemoteArchiveEntry(
        val fileName: String,
        val displayName: String,
        val dataOffset: Long,
        val compressedSize: Long,
        val uncompressedSize: Long,
        val isStoredUncompressed: Boolean,
        val isDeflated: Boolean = false,
        val requiresNativeDecompression: Boolean = false,
        val headerOffset: Long = dataOffset,
        val isSolid: Boolean = false,
    )

    data class RegisteredArchiveEntry(
        val token: String,
        val remoteUrl: String?,
        val localFile: File?,
        val headers: Map<String, String>,
        val entry: RemoteArchiveEntry,
    )

    data class RollingProgress(
        val token: String,
        val writtenBytes: Long,
        val totalBytes: Long,
        val downloadedBytes: Long,
        val errorMessage: String? = null,
        val isCompleted: Boolean = false,
        val isPcRelay: Boolean = false,
        val relayHostName: String? = null,
        val speedBytesPerSec: Long = 0L,
        val isSlowPcDetected: Boolean = false,
    )

    data class RegisteredMegaEntry(
        val token: String,
        val cdnUrl: String,
        val fileName: String,
        val fileSize: Long,
        val aesKey: ByteArray,
        val nonce: ByteArray,
    )

    private val entries = ConcurrentHashMap<String, RegisteredArchiveEntry>()
    private val megaEntries = ConcurrentHashMap<String, RegisteredMegaEntry>()
    private val rollingSessions = ConcurrentHashMap<String, RarStreamSessionHandle>()
    private val lastProgressByToken = ConcurrentHashMap<String, RollingProgress>()
    private val sessionCreateLock = Any()
    private val activeDirectCalls = ConcurrentHashMap.newKeySet<Call>()
    private val executor = java.util.concurrent.ThreadPoolExecutor(
        2,
        24,
        30L,
        TimeUnit.SECONDS,
        java.util.concurrent.LinkedBlockingQueue(64),
        java.util.concurrent.ThreadPoolExecutor.CallerRunsPolicy(),
    ).apply { allowCoreThreadTimeOut(true) }
    private val rollingProducerExecutor = java.util.concurrent.ThreadPoolExecutor(
        1,
        6,
        30L,
        TimeUnit.SECONDS,
        java.util.concurrent.LinkedBlockingQueue(16),
        java.util.concurrent.ThreadPoolExecutor.CallerRunsPolicy(),
    ).apply { allowCoreThreadTimeOut(true) }
    private val cleanupScheduler = Executors.newSingleThreadScheduledExecutor()

    private val _activeRollingProgress = MutableStateFlow<RollingProgress?>(null)
    val activeRollingProgress: StateFlow<RollingProgress?> = _activeRollingProgress.asStateFlow()

    @Volatile
    private var activePlaybackToken: String? = null

    @Volatile
    private var activePreloadToken: String? = null

    @Volatile
    private var deferredCleanupFuture: ScheduledFuture<*>? = null

    private val sessionLastTouchMs = ConcurrentHashMap<String, Long>()

    private const val MAX_RETAINED_ROLLING_SESSIONS = 2
    private const val MAX_MARATHON_ROLLING_SESSIONS = 3
    const val DEFAULT_ROLLING_GRACE_PERIOD_MS = 180_000L

    fun extractTokenFromLocalUri(uri: String?): String? {
        if (uri.isNullOrBlank()) return null
        val match = Regex("/(?:rar-cache|archive|zip)/([^/?#]+)").find(uri)
        return match?.groupValues?.getOrNull(1)?.takeIf { it.isNotBlank() }
    }

    /**
     * Menandai token episode RAR yang sedang benar-benar ditonton pengguna agar request preload
     * dari ExoPlayer ke episode berikutnya tidak membunuh & menghapus cache episode aktif.
     */
    fun setActivePlaybackToken(token: String?) {
        cancelDeferredRollingCleanup()
        val cleanToken = token?.takeIf { it.isNotBlank() }
        activePlaybackToken = cleanToken
        if (cleanToken != null) {
            sessionLastTouchMs[cleanToken] = System.currentTimeMillis()
            // Hentikan semua sesi episode lain yang belum 100% selesai agar 100% bandwidth fokus ke episode aktif
            // (sesi yang sudah selesai 100% tetap dipertahankan di cache agar pindah balik instan).
            for ((otherToken, otherSess) in rollingSessions.entries.toList()) {
                if (otherToken != cleanToken && !otherSess.isCompleted()) {
                    rollingSessions.remove(otherToken, otherSess)
                    lastProgressByToken.remove(otherToken)
                    sessionLastTouchMs.remove(otherToken)
                    try {
                        otherSess.cancel()
                    } catch (_: Exception) {}
                }
            }
            activePreloadToken = null

            val cachedProg = lastProgressByToken[cleanToken]
            if (cachedProg != null) {
                _activeRollingProgress.value = cachedProg
            } else {
                val curProgress = _activeRollingProgress.value
                if (curProgress != null && curProgress.token != cleanToken) {
                    _activeRollingProgress.value = null
                }
            }
        }
    }

    /**
     * Memicu pre-buffering otomatis di background untuk episode berikutnya ([nextToken]) saat
     * episode aktif ([expectedActiveToken]) sudah 100% selesai pada mode Maraton Pintar / PC Fast-Pull.
     */
    fun triggerMarathonPreload(nextToken: String?, expectedActiveToken: String?) {
        if (nextToken.isNullOrBlank() || nextToken == expectedActiveToken) return
        val appCtx = appContextRef ?: return
        val strategy = UserPreferencesRepository.getRarStreamStrategySync(appCtx)
        if (strategy == RarStreamStrategy.STREAMING) return
        if (!expectedActiveToken.isNullOrBlank() && activePlaybackToken != expectedActiveToken) return
        if (!expectedActiveToken.isNullOrBlank() && !isRollingSessionCompleted(expectedActiveToken)) return

        val nextReg = entries[nextToken] ?: return
        if (!nextReg.entry.requiresNativeDecompression) return
        val existing = rollingSessions[nextToken]
        if (existing != null && !existing.isCancelledOrFailed()) return

        activePreloadToken = nextToken
        rollingProducerExecutor.execute {
            try {
                if (activePlaybackToken != expectedActiveToken) return@execute
                getOrCreateRollingSession(nextReg)
            } catch (_: Exception) {
            }
        }
    }

    /**
     * Menyimpan episode RAR yang sudah 100% ter-buffer ke penyimpanan permanen perangkat
     * tanpa mengunduh ulang dari internet (0 detik dari cache lokal HP, atau transfer LAN cepat dari PC Relay).
     */
    fun saveRollingEpisodeToStorage(
        context: Context,
        token: String?,
        displayName: String,
        isVideo: Boolean,
    ): android.net.Uri? {
        if (token.isNullOrBlank()) return null
        val session = rollingSessions[token] ?: return null
        if (!session.isCompleted() || session.isCancelledOrFailed()) return null

        val customFolderUri = UserPreferencesRepository.getCustomDownloadFolderUriSync(context)
        val mediaStore = MediaStoreManager(context)

        val localReady = session.getCompletedLocalCacheFile()
        if (localReady != null && localReady.exists() && localReady.length() > 0L) {
            return mediaStore.saveDownloadedMedia(
                tempFile = localReady,
                displayName = displayName,
                isVideo = isVideo,
                customFolderUri = customFolderUri,
                platform = "RAR",
            )
        }

        // Fallback untuk PC Relay tanpa mirror lokal: tarik cepat via LAN ke file ekspor sementara lalu simpan
        val reg = entries[token]
        val totalSize = reg?.entry?.let { if (it.uncompressedSize > 0L) it.uncompressedSize else it.compressedSize }
            ?: session.expectedSize
        if (totalSize <= 0L) return null

        val exportDir = File(resolveCacheRootDir(), "rar_stream").apply { if (!exists()) mkdirs() }
        val exportFile = File(exportDir, "export_${token}.tmp")
        return try {
            java.io.BufferedOutputStream(java.io.FileOutputStream(exportFile), 128 * 1024).use { out ->
                session.streamSlice(0L, totalSize - 1L, out)
                out.flush()
            }
            if (!exportFile.exists() || exportFile.length() <= 0L) {
                null
            } else {
                mediaStore.saveDownloadedMedia(
                    tempFile = exportFile,
                    displayName = displayName,
                    isVideo = isVideo,
                    customFolderUri = customFolderUri,
                    platform = "RAR",
                )
            }
        } catch (_: Exception) {
            null
        } finally {
            try {
                if (exportFile.exists()) exportFile.delete()
            } catch (_: Exception) {}
        }
    }

    /**
     * Menyimpan episode RAR yang sedang/sudah di-buffer langsung ke folder permanen PC (`Downloads/SuzuDownloader`).
     * - Jika dibuffer di PC Relay: salin instan dari temp PC ke folder permanen (0 download ulang).
     * - Jika dibuffer lokal di HP & sudah selesai: streaming upload cepat via Wi-Fi LAN ke PC Relay.
     */
    fun saveRollingEpisodeToPc(
        context: Context,
        token: String?,
        displayName: String,
    ): RarRelayClient.PcTransferResult {
        if (token.isNullOrBlank()) {
            return RarRelayClient.PcTransferResult(ok = false, error = "Token sesi RAR tidak ditemukan.")
        }
        val session = rollingSessions[token]
            ?: return RarRelayClient.PcTransferResult(ok = false, error = "Sesi RAR tidak aktif.")
        if (session.isCancelledOrFailed()) {
            return RarRelayClient.PcTransferResult(ok = false, error = "Sesi RAR sudah berakhir atau gagal.")
        }

        if (session is PcRelayRollingSession) {
            val pair = session.getRelayAndSessionId()
                ?: return RarRelayClient.PcTransferResult(ok = false, error = "Sesi PC Relay belum siap.")
            return RarRelayClient.saveRarSessionToPc(
                relay = pair.first,
                sessionId = pair.second,
                filename = displayName,
            )
        }

        val localReady = session.getCompletedLocalCacheFile()
        if (localReady == null || !localReady.exists() || localReady.length() <= 0L) {
            return RarRelayClient.PcTransferResult(ok = false, error = "Tunggu buffering lokal mencapai 100% terlebih dahulu.")
        }
        val relay = RarRelayClient.resolveActiveRelayForContext(context)
            ?: return RarRelayClient.PcTransferResult(ok = false, error = "PC Relay tidak ditemukan di Wi-Fi lokal.")
        return localReady.inputStream().use { input ->
            RarRelayClient.uploadStreamToPc(
                relay = relay,
                filename = displayName.ifBlank { localReady.name },
                contentLength = localReady.length(),
                inputStream = input,
            )
        }
    }

    /**
     * Menjadwalkan pembersihan cache RAR dengan grace period (default 3 menit) saat pengguna
     * keluar dari layar pemutar—jika tidak sengaja ter-close lalu dibuka lagi, cache langsung lanjut!
     */
    @Synchronized
    fun scheduleDeferredRollingCleanup(gracePeriodMs: Long = DEFAULT_ROLLING_GRACE_PERIOD_MS) {
        deferredCleanupFuture?.cancel(false)
        activePlaybackToken = null
        deferredCleanupFuture = cleanupScheduler.schedule(
            { cancelAllRollingSessions() },
            gracePeriodMs.coerceAtLeast(1000L),
            TimeUnit.MILLISECONDS,
        )
    }

    @Synchronized
    fun cancelDeferredRollingCleanup() {
        deferredCleanupFuture?.cancel(false)
        deferredCleanupFuture = null
    }

    @Volatile
    private var serverSocket: ServerSocket? = null

    @Volatile
    private var boundPort: Int = -1

    @Volatile
    private var appCacheDir: File? = null

    @Volatile
    private var appContextRef: Context? = null

    @Volatile
    private var dualCellularClient: OkHttpClient? = null

    @Volatile
    private var dualBufferedDurationMs: AtomicLong? = null

    private val isDualBoostDisabled = AtomicBoolean(false)

    private val client: OkHttpClient
        get() = NetworkClientProvider.defaultClient

    fun init(context: Context) {
        val appCtx = context.applicationContext
        appContextRef = appCtx
        val dir = appCtx.cacheDir
        appCacheDir = dir
        cleanupStaleRollingCache(dir)
    }

    fun isRollingSessionCompleted(token: String?): Boolean {
        if (token.isNullOrBlank()) return false
        return rollingSessions[token]?.isCompleted() == true
    }

    fun getReservedRollingBytes(excludeToken: String? = null): Long {
        var totalReserved = 0L
        for ((tok, session) in rollingSessions) {
            if (tok == excludeToken) continue
            if (!session.isCompleted() && !session.isCancelledOrFailed() && session.expectedSize > 0L) {
                totalReserved += session.expectedSize
            }
        }
        return totalReserved
    }

    fun getActivePcRelaySessionInfo(token: String?): Pair<RarRelayClient.DiscoveredRelay, String>? {
        if (token.isNullOrBlank()) return null
        val pcSession = rollingSessions[token] as? PcRelayRollingSession ?: return null
        return pcSession.getActiveRemoteSessionInfo()
    }

    fun getRegisteredArchiveEntry(token: String?): RegisteredArchiveEntry? {
        if (token.isNullOrBlank()) return null
        return entries[token]
    }

    fun supportsProgressiveClusterSeek(token: String?): Boolean {
        if (token.isNullOrBlank()) return false
        return rollingSessions[token]?.supportsProgressiveClusterSeek() == true
    }

    fun getMaxIndexedTimeMs(token: String?): Long {
        if (token.isNullOrBlank()) return -1L
        val us = rollingSessions[token]?.getMaxIndexedTimeUs() ?: -1L
        return if (us >= 0L) us / 1000L else -1L
    }

    fun findClusterSeekPoints(
        token: String?,
        targetTimeUs: Long,
    ): Pair<MkvProgressiveClusterIndex.ClusterPoint, MkvProgressiveClusterIndex.ClusterPoint>? {
        if (token.isNullOrBlank()) return null
        return rollingSessions[token]?.findClusterSeekPoints(targetTimeUs)
    }

    /**
     * Menghapus sesi rolling yang error/kedaluwarsa agar tombol "Coba Lagi" membangun sesi baru.
     */
    fun resetRollingSessionIfFailed(token: String?) {
        if (token.isNullOrBlank()) return
        val existing = rollingSessions[token] ?: return
        if (existing.isCancelledOrFailed()) {
            rollingSessions.remove(token, existing)
            lastProgressByToken.remove(token)
            try {
                existing.cancel()
            } catch (_: Exception) {}
            if (_activeRollingProgress.value?.token == token) {
                _activeRollingProgress.value = null
            }
        }
    }

    fun attachDualNetwork(cellularClient: OkHttpClient?, bufferedDurationMs: AtomicLong?) {
        this.dualCellularClient = cellularClient
        this.dualBufferedDurationMs = bufferedDurationMs
        this.isDualBoostDisabled.set(false)
    }

    fun detachDualNetwork() {
        this.dualCellularClient = null
        this.dualBufferedDurationMs = null
        this.isDualBoostDisabled.set(false)
    }

    fun cancelAllRollingSessions() {
        cancelDeferredRollingCleanup()
        activePlaybackToken = null
        activePreloadToken = null
        _activeRollingProgress.value = null
        lastProgressByToken.clear()
        sessionLastTouchMs.clear()
        val sessions = rollingSessions.values.toList()
        rollingSessions.clear()
        sessions.forEach { session ->
            try {
                session.cancel()
            } catch (_: Exception) {}
        }
        val calls = activeDirectCalls.toList()
        activeDirectCalls.clear()
        calls.forEach { call ->
            try {
                call.cancel()
            } catch (_: Exception) {}
        }
        appCacheDir?.let { dir ->
            executor.execute {
                cleanupStaleRollingCache(dir)
            }
        }
    }

    private fun cleanupStaleRollingCache(cacheRoot: File) {
        try {
            val dir = File(cacheRoot, "rar_stream")
            if (dir.exists() && dir.isDirectory) {
                dir.listFiles()?.forEach { file ->
                    try {
                        file.delete()
                    } catch (_: Exception) {}
                }
            }
        } catch (_: Exception) {}
    }

    private fun resolveCacheRootDir(): File {
        return appCacheDir ?: File(System.getProperty("java.io.tmpdir") ?: ".", "suzu_rar_cache")
    }

    @Synchronized
    fun ensureStarted(): Int {
        val current = serverSocket
        if (current != null && !current.isClosed && boundPort > 0) {
            return boundPort
        }
        val sock = ServerSocket(0, 16, InetAddress.getByName("127.0.0.1"))
        serverSocket = sock
        boundPort = sock.localPort
        executor.execute { acceptLoop(sock) }
        return boundPort
    }

    fun registerRemoteEntry(
        zipUrl: String,
        headers: Map<String, String> = emptyMap(),
        entry: RemoteZipReader.RemoteZipEntry,
    ): String {
        return registerRemoteArchiveEntry(
            archiveUrl = zipUrl,
            headers = headers,
            entry = entry.toArchiveEntry(),
            pathPrefix = "zip",
        )
    }

    fun registerRemoteRarEntry(
        rarUrl: String,
        headers: Map<String, String> = emptyMap(),
        entry: RemoteRarReader.RemoteRarEntry,
    ): String {
        val archiveEntry = entry.toArchiveEntry()
        val prefix = if (archiveEntry.requiresNativeDecompression) "rar-cache" else "archive"
        return registerRemoteArchiveEntry(
            archiveUrl = rarUrl,
            headers = headers,
            entry = archiveEntry,
            pathPrefix = prefix,
        )
    }

    fun registerRemoteArchiveEntry(
        archiveUrl: String,
        headers: Map<String, String> = emptyMap(),
        entry: RemoteArchiveEntry,
        pathPrefix: String = "archive",
    ): String {
        val port = ensureStarted()
        val key = "$archiveUrl|${entry.fileName}|${entry.headerOffset}|${entry.dataOffset}"
        val existing = entries.values.firstOrNull {
            "${it.remoteUrl}|${it.entry.fileName}|${it.entry.headerOffset}|${it.entry.dataOffset}" == key
        }
        val token = existing?.token ?: UUID.randomUUID().toString().replace("-", "").take(16)
        if (existing == null || existing.headers != headers) {
            entries[token] = RegisteredArchiveEntry(
                token = token,
                remoteUrl = archiveUrl,
                localFile = null,
                headers = headers,
                entry = entry,
            )
        }
        val encodedName = URLEncoder.encode(entry.displayName, "UTF-8").replace("+", "%20")
        return "http://127.0.0.1:$port/$pathPrefix/$token/$encodedName"
    }

    /**
     * Mendaftarkan berkas publik MEGA untuk dekripsi AES-128-CTR on-the-fly pada endpoint lokal
     * `http://127.0.0.1:<port>/mega/<token>/<filename>` dengan dukungan penuh HTTP Range seek.
     */
    fun registerRemoteMegaEntry(
        megaCdnUrl: String,
        fileName: String,
        fileSize: Long,
        aesKey: ByteArray,
        nonce: ByteArray,
    ): String {
        val port = ensureStarted()
        val existing = megaEntries.values.firstOrNull {
            it.cdnUrl == megaCdnUrl && it.fileName == fileName && it.fileSize == fileSize
        }
        val token = existing?.token ?: UUID.randomUUID().toString().replace("-", "").take(16)
        megaEntries[token] = RegisteredMegaEntry(
            token = token,
            cdnUrl = megaCdnUrl,
            fileName = fileName,
            fileSize = fileSize,
            aesKey = aesKey.copyOf(),
            nonce = nonce.copyOf(),
        )
        val encodedName = URLEncoder.encode(fileName, "UTF-8").replace("+", "%20")
        return "http://127.0.0.1:$port/mega/$token/$encodedName"
    }

    fun registerLocalFileEntry(
        file: File,
        entry: RemoteZipReader.RemoteZipEntry,
    ): String {
        return registerLocalArchiveEntry(
            file = file,
            entry = entry.toArchiveEntry(),
            pathPrefix = "zip",
        )
    }

    fun registerLocalRarEntry(
        file: File,
        entry: RemoteRarReader.RemoteRarEntry,
    ): String {
        val archiveEntry = entry.toArchiveEntry()
        val prefix = if (archiveEntry.requiresNativeDecompression) "rar-cache" else "archive"
        return registerLocalArchiveEntry(
            file = file,
            entry = archiveEntry,
            pathPrefix = prefix,
        )
    }

    fun registerLocalArchiveEntry(
        file: File,
        entry: RemoteArchiveEntry,
        pathPrefix: String = "archive",
    ): String {
        val port = ensureStarted()
        val key = "${file.absolutePath}|${entry.fileName}|${entry.headerOffset}|${entry.dataOffset}"
        val existing = entries.values.firstOrNull {
            "${it.localFile?.absolutePath}|${it.entry.fileName}|${it.entry.headerOffset}|${it.entry.dataOffset}" == key
        }
        val token = existing?.token ?: UUID.randomUUID().toString().replace("-", "").take(16)
        if (existing == null) {
            entries[token] = RegisteredArchiveEntry(
                token = token,
                remoteUrl = null,
                localFile = file,
                headers = emptyMap(),
                entry = entry,
            )
        }
        val encodedName = URLEncoder.encode(entry.displayName, "UTF-8").replace("+", "%20")
        return "http://127.0.0.1:$port/$pathPrefix/$token/$encodedName"
    }

    private fun RemoteZipReader.RemoteZipEntry.toArchiveEntry(): RemoteArchiveEntry {
        return RemoteArchiveEntry(
            fileName = fileName,
            displayName = displayName,
            dataOffset = dataOffset,
            compressedSize = compressedSize,
            uncompressedSize = uncompressedSize,
            isStoredUncompressed = isStoredUncompressed,
            isDeflated = isDeflated,
            requiresNativeDecompression = false,
            headerOffset = localHeaderOffset,
        )
    }

    private fun RemoteRarReader.RemoteRarEntry.toArchiveEntry(): RemoteArchiveEntry {
        val useNative = requiresNativeDecompression && !isStreamable
        return RemoteArchiveEntry(
            fileName = fileName,
            displayName = displayName,
            dataOffset = dataOffset,
            compressedSize = packedSize,
            uncompressedSize = unpackedSize,
            isStoredUncompressed = isStreamable,
            isDeflated = false,
            requiresNativeDecompression = useNative,
            headerOffset = headerOffset,
            isSolid = isSolid,
        )
    }

    private fun acceptLoop(sock: ServerSocket) {
        while (!sock.isClosed) {
            try {
                val clientSocket = sock.accept()
                executor.execute { handleConnection(clientSocket) }
            } catch (_: Throwable) {
                if (sock.isClosed) break
            }
        }
    }

    private fun handleConnection(socket: Socket) {
        socket.use { sock ->
            try {
                sock.soTimeout = 30_000
                val input = BufferedInputStream(sock.getInputStream())
                val output = BufferedOutputStream(sock.getOutputStream())

                val requestLines = mutableListOf<String>()
                while (true) {
                    val line = readAsciiLine(input) ?: break
                    if (line.isEmpty()) break
                    requestLines.add(line)
                    if (requestLines.size > 64) break
                }
                if (requestLines.isEmpty()) return

                val firstParts = requestLines[0].split(' ')
                if (firstParts.size < 2) return
                val method = firstParts[0].uppercase()
                val rawPath = firstParts[1].substringBefore('?')

                var rangeHeader: String? = null
                for (i in 1 until requestLines.size) {
                    val line = requestLines[i]
                    val colon = line.indexOf(':')
                    if (colon > 0 && line.substring(0, colon).trim().equals("Range", ignoreCase = true)) {
                        rangeHeader = line.substring(colon + 1).trim()
                        break
                    }
                }

                if (rawPath.startsWith("/mega/")) {
                    val megaToken = rawPath.removePrefix("/mega/").substringBefore('/')
                    val megaReg = megaEntries[megaToken]
                    if (megaReg == null) {
                        writeSimpleResponse(output, 404, "Not Found")
                        return
                    }
                    serveMegaEntry(method, rangeHeader, megaReg, output)
                    return
                }

                val token = when {
                    rawPath.startsWith("/zip/") -> rawPath.removePrefix("/zip/").substringBefore('/')
                    rawPath.startsWith("/archive/") -> rawPath.removePrefix("/archive/").substringBefore('/')
                    rawPath.startsWith("/rar-cache/") -> rawPath.removePrefix("/rar-cache/").substringBefore('/')
                    else -> {
                        writeSimpleResponse(output, 404, "Not Found")
                        return
                    }
                }

                val reg = entries[token]
                if (reg == null) {
                    writeSimpleResponse(output, 404, "Not Found")
                    return
                }

                serveEntry(method, rangeHeader, reg, output)
            } catch (_: Throwable) {
                // Koneksi ditutup oleh ExoPlayer saat seek/close
            }
        }
    }

    private fun publishRollingProgress(progress: RollingProgress) {
        lastProgressByToken[progress.token] = progress
        val curActive = activePlaybackToken
        if (curActive == null || curActive == progress.token) {
            _activeRollingProgress.value = progress
        }
    }

    private fun getOrCreateRollingSession(reg: RegisteredArchiveEntry): RarStreamSessionHandle {
        cancelDeferredRollingCleanup()
        sessionLastTouchMs[reg.token] = System.currentTimeMillis()
        val fastExisting = rollingSessions[reg.token]
        if (fastExisting != null && !fastExisting.isCancelledOrFailed()) {
            return fastExisting
        }

        return synchronized(sessionCreateLock) {
            val existing = rollingSessions[reg.token]
            if (existing != null && !existing.isCancelledOrFailed()) {
                return@synchronized existing
            }

            // Jangan bunuh sesi episode yang sedang ditonton; jendela 3 slot untuk mode Maraton / Fast-Pull
            val activeToken = activePlaybackToken
            val appCtx = appContextRef
            val streamStrategy = appCtx?.let { UserPreferencesRepository.getRarStreamStrategySync(it) }
                ?: RarStreamStrategy.STREAMING
            val maxRetained = if (streamStrategy == RarStreamStrategy.STREAMING) {
                MAX_RETAINED_ROLLING_SESSIONS
            } else {
                MAX_MARATHON_ROLLING_SESSIONS
            }
            if (rollingSessions.size >= maxRetained) {
                val evictCandidates = rollingSessions.keys
                    .filter { it != reg.token && it != activeToken }
                    .sortedBy { sessionLastTouchMs[it] ?: 0L }
                val toEvict = (rollingSessions.size - maxRetained + 1).coerceAtLeast(0)
                evictCandidates.take(toEvict).forEach { key ->
                    sessionLastTouchMs.remove(key)
                    lastProgressByToken.remove(key)
                    rollingSessions.remove(key)?.cancel()
                }
            }

            val expectedSize = if (reg.entry.uncompressedSize > 0L) {
                reg.entry.uncompressedSize
            } else {
                reg.entry.compressedSize
            }
            val bufferingMode = appCtx?.let { UserPreferencesRepository.getRarBufferingModeSync(it) } ?: RarBufferingMode.AUTO
            val manualHost = appCtx?.let { UserPreferencesRepository.getRarRelayManualHostSync(it) }.orEmpty()

            // Coba PC/Laptop Relay bila sumbernya remote dan mode AUTO atau PC_RELAY
            if (reg.remoteUrl != null && reg.localFile == null && bufferingMode != RarBufferingMode.DEVICE_ONLY) {
                val relay = RarRelayClient.resolveActiveRelay(manualHostInput = manualHost)
                if (relay != null) {
                    val mirrorDir = if (streamStrategy == RarStreamStrategy.PC_FAST_PULL) {
                        resolveCacheRootDir()
                    } else {
                        null
                    }
                    var latestPcSpeedBps = 0L
                    var latestPcSlow = false
                    val pcSession = PcRelayRollingSession(
                        token = reg.token,
                        relay = relay,
                        entryName = reg.entry.fileName,
                        expectedSize = expectedSize,
                        remoteUrl = reg.remoteUrl,
                        headers = reg.headers,
                        headerOffset = reg.entry.headerOffset,
                        dataOffset = reg.entry.dataOffset,
                        compressedSize = reg.entry.compressedSize,
                        isSolidArchive = reg.entry.isSolid,
                        producerExecutor = rollingProducerExecutor,
                        localMirrorCacheDir = mirrorDir,
                        onProgressUpdate = { written, total, downloaded, err ->
                            val sessionDone = rollingSessions[reg.token]?.isCompleted() == true
                            val done = err == null && (sessionDone || (total > 0L && written >= total))
                            publishRollingProgress(
                                RollingProgress(
                                    token = reg.token,
                                    writtenBytes = written,
                                    totalBytes = total,
                                    downloadedBytes = downloaded,
                                    errorMessage = err,
                                    isCompleted = done,
                                    isPcRelay = true,
                                    relayHostName = relay.hostName,
                                    speedBytesPerSec = if (done) 0L else latestPcSpeedBps,
                                    isSlowPcDetected = if (done) false else latestPcSlow,
                                ),
                            )
                        },
                        onSpeedUpdate = { speedBps, isSlow ->
                            latestPcSpeedBps = speedBps
                            latestPcSlow = isSlow
                        },
                    )
                    rollingSessions[reg.token] = pcSession
                    pcSession.ensureStarted()
                    return@synchronized pcSession
                } else if (bufferingMode == RarBufferingMode.PC_RELAY) {
                    val errMsg = AppStrings.get(R.string.err_rar_relay_not_found, "PC/Laptop Relay not found on local Wi-Fi. Run suzu-rar-relay on your PC or switch mode to Automatic.")
                    publishRollingProgress(
                        RollingProgress(
                            token = reg.token,
                            writtenBytes = 0L,
                            totalBytes = expectedSize,
                            downloadedBytes = 0L,
                            errorMessage = errMsg,
                            isCompleted = false,
                            isPcRelay = true,
                        ),
                    )
                    return@synchronized object : RarStreamSessionHandle {
                        override val token: String = reg.token
                        override val expectedSize: Long = expectedSize
                        override fun ensureStarted() = Unit
                        override fun streamSlice(start: Long, endInclusive: Long, output: OutputStream) = Unit
                        override fun cancel() = Unit
                        override fun isCompleted(): Boolean = false
                        override fun isCancelledOrFailed(): Boolean = true
                    }
                }
            }

            val session = createDeviceRollingSession(reg, expectedSize)
            rollingSessions[reg.token] = session
            session.ensureStarted()
            session
        }
    }

    /**
     * Mengalihkan sesi buffering RAR yang sedang berjalan di PC Relay ke buffering langsung di HP
     * (misalnya saat internet PC terdeteksi jauh lebih lambat dari koneksi HP).
     */
    fun switchRollingSessionToDevice(token: String?): Boolean {
        if (token.isNullOrBlank()) return false
        val reg = entries[token] ?: return false
        if (!reg.entry.requiresNativeDecompression) return false
        val expectedSize = if (reg.entry.uncompressedSize > 0L) {
            reg.entry.uncompressedSize
        } else {
            reg.entry.compressedSize
        }
        synchronized(sessionCreateLock) {
            val existing = rollingSessions[token]
            if (existing != null && existing !is PcRelayRollingSession) {
                return false
            }
            if (existing != null) {
                rollingSessions.remove(token, existing)
                try {
                    existing.cancel()
                } catch (_: Exception) {}
            }
            lastProgressByToken.remove(token)
            val deviceSession = createDeviceRollingSession(reg, expectedSize)
            rollingSessions[token] = deviceSession
            sessionLastTouchMs[token] = System.currentTimeMillis()
            publishRollingProgress(
                RollingProgress(
                    token = token,
                    writtenBytes = 0L,
                    totalBytes = expectedSize,
                    downloadedBytes = 0L,
                    isPcRelay = false,
                ),
            )
            deviceSession.ensureStarted()
            return true
        }
    }

    private fun createDeviceRollingSession(
        reg: RegisteredArchiveEntry,
        expectedSize: Long,
    ): RarRollingStreamSession {
        val dataEndOffset = if (!reg.entry.isSolid && reg.entry.dataOffset > 0L && reg.entry.compressedSize > 0L) {
            reg.entry.dataOffset + reg.entry.compressedSize
        } else {
            -1L
        }
        return RarRollingStreamSession(
            token = reg.token,
            entryName = reg.entry.fileName,
            expectedSize = expectedSize,
            remoteUrl = reg.remoteUrl,
            localFile = reg.localFile,
            headers = reg.headers,
            cacheRootDir = resolveCacheRootDir(),
            getWifiClient = { NetworkClientProvider.downloadClient },
            getCellularClient = { dualCellularClient },
            getBufferedDurationMs = { dualBufferedDurationMs?.get() ?: Long.MAX_VALUE },
            isBoostDisabled = isDualBoostDisabled,
            producerExecutor = rollingProducerExecutor,
            targetHeaderOffset = reg.entry.headerOffset,
            targetDataEndOffset = dataEndOffset,
            isSolidArchive = reg.entry.isSolid,
            onProgressUpdate = { written, total, downloaded, err ->
                val sessionDone = rollingSessions[reg.token]?.isCompleted() == true
                val done = err == null && (sessionDone || (total > 0L && written >= total))
                publishRollingProgress(
                    RollingProgress(
                        token = reg.token,
                        writtenBytes = written,
                        totalBytes = total,
                        downloadedBytes = downloaded,
                        errorMessage = err,
                        isCompleted = done,
                        isPcRelay = false,
                        relayHostName = null,
                    ),
                )
            },
        )
    }

    private fun serveMegaEntry(
        method: String,
        rangeHeader: String?,
        reg: RegisteredMegaEntry,
        output: OutputStream,
    ) {
        val totalSize = reg.fileSize
        if (totalSize <= 0L) {
            writeSimpleResponse(output, 416, "Empty entry")
            return
        }

        val mime = DownloadFormatUtils.resolveMimeType(
            reg.fileName,
            FileHosterResolver.inferIsVideo(reg.fileName),
        )

        val parsedRange = parseByteRange(rangeHeader, totalSize)
        if (rangeHeader != null && parsedRange == null) {
            val headers = buildString {
                append("HTTP/1.1 416 Range Not Satisfiable\r\n")
                append("Content-Range: bytes */$totalSize\r\n")
                append("Connection: close\r\n\r\n")
            }
            output.write(headers.toByteArray(StandardCharsets.US_ASCII))
            output.flush()
            return
        }

        val start = parsedRange?.first ?: 0L
        val end = parsedRange?.second ?: (totalSize - 1L)
        val contentLength = end - start + 1L
        val isPartial = parsedRange != null

        val headerStr = buildString {
            append(if (isPartial) "HTTP/1.1 206 Partial Content\r\n" else "HTTP/1.1 200 OK\r\n")
            append("Content-Type: $mime\r\n")
            append("Accept-Ranges: bytes\r\n")
            append("Content-Length: $contentLength\r\n")
            if (isPartial) {
                append("Content-Range: bytes $start-$end/$totalSize\r\n")
            }
            append("Connection: close\r\n\r\n")
        }
        output.write(headerStr.toByteArray(StandardCharsets.US_ASCII))
        output.flush()

        if (method == "HEAD") return

        val alignedStart = (start / 16L) * 16L
        val req = Request.Builder()
            .url(reg.cdnUrl)
            .get()
            .header("Range", "bytes=$alignedStart-$end")
            .header("User-Agent", FileHosterResolver.DESKTOP_UA)
            .build()

        val call = client.newCall(req)
        activeDirectCalls.add(call)
        try {
            call.execute().use { resp ->
                if (!resp.isSuccessful) return
                val bodyStream = resp.body?.byteStream() ?: return
                decryptMegaSliceStream(
                    input = bodyStream,
                    output = output,
                    aesKey = reg.aesKey,
                    nonce = reg.nonce,
                    startOffset = start,
                    contentLength = contentLength,
                )
            }
        } finally {
            activeDirectCalls.remove(call)
        }
    }

    /**
     * Mendekripsi potongan stream AES-128-CTR MEGA mulai dari [startOffset] sepanjang [contentLength]
     * dengan asumsi [input] sudah disejajarkan pada batas blok 16-byte `(startOffset / 16) * 16`.
     */
    internal fun decryptMegaSliceStream(
        input: InputStream,
        output: OutputStream,
        aesKey: ByteArray,
        nonce: ByteArray,
        startOffset: Long,
        contentLength: Long,
    ) {
        val blockIndex = startOffset / 16L
        var toSkip = (startOffset % 16L).toInt()
        val iv = MegaResolver.buildCtrIv(nonce, blockIndex)
        val cipher = Cipher.getInstance("AES/CTR/NoPadding").apply {
            init(Cipher.DECRYPT_MODE, SecretKeySpec(aesKey, "AES"), IvParameterSpec(iv))
        }

        val inBuf = ByteArray(64 * 1024)
        var remaining = contentLength
        while (remaining > 0L) {
            val read = input.read(inBuf)
            if (read <= 0) break
            val decrypted = cipher.update(inBuf, 0, read) ?: continue
            if (decrypted.isEmpty()) continue

            val offsetInDec = if (toSkip > 0) {
                if (decrypted.size <= toSkip) {
                    toSkip -= decrypted.size
                    continue
                }
                val skipNow = toSkip
                toSkip = 0
                skipNow
            } else {
                0
            }

            val available = decrypted.size - offsetInDec
            val toWrite = minOf(available.toLong(), remaining).toInt()
            if (toWrite > 0) {
                output.write(decrypted, offsetInDec, toWrite)
                remaining -= toWrite
            }
        }
        output.flush()
    }

    private fun serveEntry(
        method: String,
        rangeHeader: String?,
        reg: RegisteredArchiveEntry,
        output: OutputStream,
    ) {
        val entry = reg.entry
        val totalSize = if (entry.uncompressedSize > 0L) {
            entry.uncompressedSize
        } else {
            entry.compressedSize
        }
        if (totalSize <= 0L) {
            writeSimpleResponse(output, 416, "Empty entry")
            return
        }

        val mime = DownloadFormatUtils.resolveMimeType(
            entry.displayName,
            FileHosterResolver.inferIsVideo(entry.displayName),
        )

        val parsedRange = parseByteRange(rangeHeader, totalSize)
        if (rangeHeader != null && parsedRange == null) {
            val headers = buildString {
                append("HTTP/1.1 416 Range Not Satisfiable\r\n")
                append("Content-Range: bytes */$totalSize\r\n")
                append("Connection: close\r\n\r\n")
            }
            output.write(headers.toByteArray(StandardCharsets.US_ASCII))
            output.flush()
            return
        }

        val start = parsedRange?.first ?: 0L
        val end = parsedRange?.second ?: (totalSize - 1L)
        val contentLength = end - start + 1L
        val isPartial = parsedRange != null

        // Jika ExoPlayer sedang preload episode RAR lain saat episode aktif masih buffering,
        // tunda preload (503) agar bandwidth single-thread dan cache episode aktif tidak terganggu.
        if (entry.requiresNativeDecompression) {
            val activeToken = activePlaybackToken
            val activeSession = activeToken?.let { rollingSessions[it] }
            val isPreloadForOtherEpisode = activeToken != null &&
                activeToken != reg.token &&
                activeSession != null &&
                !activeSession.isCompleted() &&
                !activeSession.isCancelledOrFailed()
            if (isPreloadForOtherEpisode) {
                writeSimpleResponse(output, 503, "Service Unavailable")
                return
            }
        }

        val rollingSession = if (entry.requiresNativeDecompression && method != "HEAD") {
            getOrCreateRollingSession(reg)
        } else {
            null
        }
        if (rollingSession != null && rollingSession.isCancelledOrFailed()) {
            writeSimpleResponse(output, 502, "Bad Gateway")
            return
        }

        val headerStr = buildString {
            append(if (isPartial) "HTTP/1.1 206 Partial Content\r\n" else "HTTP/1.1 200 OK\r\n")
            append("Content-Type: $mime\r\n")
            append("Accept-Ranges: bytes\r\n")
            append("Content-Length: $contentLength\r\n")
            if (isPartial) {
                append("Content-Range: bytes $start-$end/$totalSize\r\n")
            }
            append("Connection: close\r\n\r\n")
        }
        output.write(headerStr.toByteArray(StandardCharsets.US_ASCII))
        output.flush()

        if (method == "HEAD") return

        when {
            rollingSession != null -> {
                rollingSession.streamSlice(start, end, output)
            }
            entry.isStoredUncompressed -> {
                streamStoredSlice(reg, start, end, output)
            }
            entry.isDeflated -> {
                streamDeflatedSlice(reg, start, contentLength, output)
            }
        }
    }

    private fun applyUpstreamHeaders(builder: Request.Builder, headers: Map<String, String>) {
        var hasUserAgent = false
        headers.forEach { (k, v) ->
            if (!k.equals("Range", ignoreCase = true) && !k.equals("Accept-Encoding", ignoreCase = true)) {
                if (k.equals("User-Agent", ignoreCase = true)) {
                    hasUserAgent = true
                }
                builder.header(k, v)
            }
        }
        if (!hasUserAgent) {
            builder.header("User-Agent", FileHosterResolver.DESKTOP_UA)
        }
    }

    private fun streamStoredSlice(
        reg: RegisteredArchiveEntry,
        start: Long,
        end: Long,
        output: OutputStream,
    ) {
        val entry = reg.entry
        val absStart = entry.dataOffset + start
        val absEnd = entry.dataOffset + end
        val expectedBytes = absEnd - absStart + 1L

        val localFile = reg.localFile
        if (localFile != null && localFile.exists()) {
            RandomAccessFile(localFile, "r").use { raf ->
                raf.seek(absStart)
                val buf = ByteArray(64 * 1024)
                var remaining = expectedBytes
                while (remaining > 0L) {
                    val toRead = minOf(buf.size.toLong(), remaining).toInt()
                    val read = raf.read(buf, 0, toRead)
                    if (read <= 0) break
                    output.write(buf, 0, read)
                    remaining -= read
                }
                output.flush()
            }
            return
        }

        val remoteUrl = reg.remoteUrl ?: return
        val reqBuilder = Request.Builder()
            .url(remoteUrl)
            .get()
            .header("Range", "bytes=$absStart-$absEnd")
        applyUpstreamHeaders(reqBuilder, reg.headers)
        val request = reqBuilder.build()

        // Dual-Boost untuk mode Store (ZIP/RAR -m0) saat durasi buffer < 5 detik
        val cellClient = dualCellularClient
        val bufMs = dualBufferedDurationMs?.get() ?: Long.MAX_VALUE
        if (cellClient != null && !isDualBoostDisabled.get() && bufMs < 5000L) {
            val cellCall = cellClient.newCall(request)
            activeDirectCalls.add(cellCall)
            try {
                cellCall.execute().use { resp ->
                    val ct = resp.header("Content-Type")?.lowercase().orEmpty()
                    val isHtml = ct.contains("text/html") || ct.contains("application/xhtml")
                    if (!isHtml && (resp.code == 206 || (resp.isSuccessful && absStart == 0L))) {
                        val stream = resp.body?.byteStream()
                        if (stream != null) {
                            copyExactly(stream, output, expectedBytes)
                            return
                        }
                    } else if (resp.code == 401 || resp.code == 403) {
                        isDualBoostDisabled.set(true)
                    }
                }
            } catch (_: Exception) {
                isDualBoostDisabled.set(true)
            } finally {
                activeDirectCalls.remove(cellCall)
            }
        }

        val wifiCall = client.newCall(request)
        activeDirectCalls.add(wifiCall)
        try {
            wifiCall.execute().use { resp ->
                val ct = resp.header("Content-Type")?.lowercase().orEmpty()
                if (ct.contains("text/html") || ct.contains("application/xhtml")) {
                    return
                }
                if (resp.code != 206 && !(resp.isSuccessful && absStart == 0L)) {
                    return
                }
                val stream = resp.body?.byteStream() ?: return
                copyExactly(stream, output, expectedBytes)
            }
        } finally {
            activeDirectCalls.remove(wifiCall)
        }
    }

    private fun streamDeflatedSlice(
        reg: RegisteredArchiveEntry,
        skipUncompressedBytes: Long,
        bytesToEmit: Long,
        output: OutputStream,
    ) {
        val entry = reg.entry
        val absStart = entry.dataOffset
        val absEnd = entry.dataOffset + entry.compressedSize - 1L

        val rawInput: InputStream = if (reg.localFile != null && reg.localFile.exists()) {
            val raf = RandomAccessFile(reg.localFile, "r")
            raf.seek(absStart)
            object : InputStream() {
                var remaining = entry.compressedSize
                override fun read(): Int {
                    if (remaining <= 0L) return -1
                    remaining--
                    return raf.read()
                }
                override fun read(b: ByteArray, off: Int, len: Int): Int {
                    if (remaining <= 0L) return -1
                    val toRead = minOf(len.toLong(), remaining).toInt()
                    val n = raf.read(b, off, toRead)
                    if (n > 0) remaining -= n
                    return n
                }
                override fun close() {
                    raf.close()
                }
            }
        } else {
            val remoteUrl = reg.remoteUrl ?: return
            val reqBuilder = Request.Builder()
                .url(remoteUrl)
                .get()
                .header("Range", "bytes=$absStart-$absEnd")
            applyUpstreamHeaders(reqBuilder, reg.headers)
            val call = client.newCall(reqBuilder.build())
            activeDirectCalls.add(call)
            val resp = try {
                call.execute()
            } catch (e: Exception) {
                activeDirectCalls.remove(call)
                throw e
            }
            val bodyStream = if (resp.code == 206 || (resp.isSuccessful && absStart == 0L)) {
                resp.body?.byteStream()
            } else {
                null
            }
            if (bodyStream == null) {
                resp.close()
                activeDirectCalls.remove(call)
                return
            }
            object : InputStream() {
                override fun read(): Int = bodyStream.read()
                override fun read(b: ByteArray, off: Int, len: Int): Int = bodyStream.read(b, off, len)
                override fun close() {
                    try {
                        resp.close()
                    } finally {
                        activeDirectCalls.remove(call)
                    }
                }
            }
        }

        val inflater = Inflater(true)
        InflaterInputStream(rawInput, inflater, 64 * 1024).use { infStream ->
            val buf = ByteArray(64 * 1024)
            var toSkip = skipUncompressedBytes
            while (toSkip > 0L) {
                val read = infStream.read(buf, 0, minOf(buf.size.toLong(), toSkip).toInt())
                if (read <= 0) return
                toSkip -= read
            }
            copyExactly(infStream, output, bytesToEmit)
        }
    }

    private fun copyExactly(input: InputStream, output: OutputStream, totalToCopy: Long) {
        val buf = ByteArray(64 * 1024)
        var remaining = totalToCopy
        while (remaining > 0L) {
            val toRead = minOf(buf.size.toLong(), remaining).toInt()
            val read = input.read(buf, 0, toRead)
            if (read <= 0) break
            output.write(buf, 0, read)
            remaining -= read
        }
        output.flush()
    }

    private fun parseByteRange(rangeHeader: String?, totalSize: Long): Pair<Long, Long>? {
        if (rangeHeader.isNullOrBlank()) return null
        if (!rangeHeader.startsWith("bytes=", ignoreCase = true)) return null
        val spec = rangeHeader.substringAfter('=').substringBefore(',').trim()
        val parts = spec.split('-', limit = 2)
        if (parts.size != 2) return null
        val startStr = parts[0].trim()
        val endStr = parts[1].trim()
        return if (startStr.isEmpty()) {
            val suffixLen = endStr.toLongOrNull() ?: return null
            if (suffixLen <= 0L) return null
            val start = (totalSize - suffixLen).coerceAtLeast(0L)
            start to (totalSize - 1L)
        } else {
            val start = startStr.toLongOrNull() ?: return null
            if (start < 0L || start >= totalSize) return null
            val end = if (endStr.isEmpty()) {
                totalSize - 1L
            } else {
                (endStr.toLongOrNull() ?: return null).coerceAtMost(totalSize - 1L)
            }
            if (end < start) return null
            start to end
        }
    }

    private fun readAsciiLine(input: InputStream): String? {
        val sb = StringBuilder()
        var b = input.read()
        if (b == -1) return null
        while (b != -1) {
            if (b == '\n'.code) break
            if (b != '\r'.code) sb.append(b.toChar())
            b = input.read()
        }
        return sb.toString()
    }

    private fun writeSimpleResponse(output: OutputStream, code: Int, reason: String) {
        val msg = "HTTP/1.1 $code $reason\r\nContent-Length: 0\r\nConnection: close\r\n\r\n"
        output.write(msg.toByteArray(StandardCharsets.US_ASCII))
        output.flush()
    }
}
