package com.suzu.downloader.ui.components

import android.content.Context
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsIgnoringVisibility
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.Audiotrack
import androidx.compose.material.icons.filled.Cast
import androidx.compose.material.icons.filled.CastConnected
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Computer
import androidx.compose.material.icons.filled.Forward10
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Replay10
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material.icons.outlined.Speed
import androidx.compose.material.icons.outlined.Subtitles
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.suzu.downloader.R
import com.suzu.downloader.data.preferences.PcCastPlayerPreference
import com.suzu.downloader.data.preferences.UserPreferencesRepository
import com.suzu.downloader.data.repository.VideoSubtitleRepository
import com.suzu.downloader.downloader.DownloadFormatUtils
import com.suzu.downloader.sniffer.LocalLanMediaServer
import com.suzu.downloader.sniffer.LocalZipStreamServer
import com.suzu.downloader.sniffer.RarRelayClient
import com.suzu.downloader.ui.viewer.MediaSlide
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.util.Locale

data class PcCastStartOutcome(
    val relay: RarRelayClient.DiscoveredRelay,
    val status: RarRelayClient.CastStatus?,
    val errorMessage: String? = null,
)

/**
 * Menjalankan Cast sebuah [MediaSlide] tunggal ke PC Companion (`relay.py`).
 */
suspend fun launchSlideCastToPc(
    context: Context,
    relay: RarRelayClient.DiscoveredRelay,
    slide: MediaSlide,
    headers: Map<String, String>,
    positionMs: Long,
    playerPref: PcCastPlayerPreference,
): PcCastStartOutcome = launchPlaylistCastToPc(
    context = context,
    relay = relay,
    slides = listOf(slide),
    initialIndex = 0,
    headersMap = if (headers.isNotEmpty()) mapOf(slide.mediaUri to headers) else emptyMap(),
    positionMs = positionMs,
    playerPref = playerPref,
)

/**
 * Menjalankan Cast seluruh daftar episode [slides] ke PC Companion (`relay.py`) sebagai playlist native:
 * - Tombol Next (`>|`) & Prev (`|<`) serta Auto-Next langsung aktif di mpv, VLC, dan Browser PC!
 * - Arsip remote ZIP/RAR Store (`-m0`) & RAR terkompresi diunduh/ekstrak langsung oleh PC (ZERO hop lewat HP).
 * - Untuk RAR terkompresi episode selain episode awal, metadata `rarMeta` dikirim agar PC mengekstrak secara lazy
 *   tepat saat pengguna menekan Next/Prev di PC.
 * - File lokal HP / Vault / arsip lokal diekspos sekaligus lewat `LocalLanMediaServer.exposePlaylistForLan`.
 */
suspend fun launchPlaylistCastToPc(
    context: Context,
    relay: RarRelayClient.DiscoveredRelay,
    slides: List<MediaSlide>,
    initialIndex: Int,
    headersMap: Map<String, Map<String, String>>,
    positionMs: Long,
    playerPref: PcCastPlayerPreference,
): PcCastStartOutcome = withContext(Dispatchers.IO) {
    if (slides.isEmpty()) {
        return@withContext PcCastStartOutcome(
            relay = relay,
            status = null,
            errorMessage = context.getString(R.string.cast_pc_start_failed),
        )
    }
    val safeInitialIndex = initialIndex.coerceIn(0, slides.lastIndex)
    val positionSec = (positionMs.coerceAtLeast(0L) / 1000.0)

    val resolvedItems = arrayOfNulls<RarRelayClient.CastPlaylistItem>(slides.size)
    val localEntriesToExpose = mutableListOf<Pair<Int, Pair<String, String>>>()

    slides.forEachIndexed { idx, slide ->
        val rawUri = slide.mediaUri.trim()
        val mimeType = DownloadFormatUtils.resolveMimeType(slide.fileName, slide.isVideo)
        val slideHeaders = headersMap[slide.mediaUri] ?: headersMap[rawUri] ?: emptyMap()

        // 1 & 2. Cek apakah episode ini berasal dari arsip remote (ZIP/RAR) di LocalZipStreamServer
        val localToken = LocalZipStreamServer.extractTokenFromLocalUri(rawUri)
        val activePcRar = LocalZipStreamServer.getActivePcRelaySessionInfo(localToken)
        val hasMatchingActivePcRar = activePcRar != null &&
            activePcRar.first.host == relay.host &&
            activePcRar.first.port == relay.port
        val registeredArchive = LocalZipStreamServer.getRegisteredArchiveEntry(localToken)

        if (registeredArchive != null && !registeredArchive.remoteUrl.isNullOrBlank() && registeredArchive.localFile == null) {
            val entry = registeredArchive.entry
            if (entry.requiresNativeDecompression) {
                val expectedSize = if (entry.uncompressedSize > 0L) entry.uncompressedSize else entry.compressedSize
                val rarMeta = JSONObject().apply {
                    put("token", registeredArchive.token)
                    put("entryName", entry.fileName)
                    put("remoteUrl", registeredArchive.remoteUrl)
                    put("headerOffset", entry.headerOffset)
                    put("dataOffset", entry.dataOffset)
                    put("compressedSize", entry.compressedSize)
                    put("expectedSize", expectedSize)
                    put("isSolid", entry.isSolid)
                    if (registeredArchive.headers.isNotEmpty()) {
                        val hObj = JSONObject()
                        registeredArchive.headers.forEach { (k, v) -> hObj.put(k, v) }
                        put("headers", hObj)
                    }
                }
                // Episode awal selalu dipastikan hidup di PC (idempotent jika sesi masih ada,
                // atau otomatis dibuat ulang bila relay.py baru di-restart/sesi idle terhapus).
                // Episode lain membawa rarMeta agar PC mengekstrak on-demand saat Next/Prev ditekan!
                val resolvedSid = if (idx == safeInitialIndex) {
                    RarRelayClient.ensureRemoteRarSessionOnRelay(
                        relay = relay,
                        token = registeredArchive.token,
                        entryName = entry.fileName,
                        remoteUrl = registeredArchive.remoteUrl,
                        headers = registeredArchive.headers,
                        headerOffset = entry.headerOffset,
                        dataOffset = entry.dataOffset,
                        compressedSize = entry.compressedSize,
                        expectedSize = expectedSize,
                        isSolid = entry.isSolid,
                    ) ?: if (hasMatchingActivePcRar) activePcRar?.second else null
                } else if (hasMatchingActivePcRar) {
                    activePcRar?.second
                } else {
                    null
                }
                resolvedItems[idx] = RarRelayClient.CastPlaylistItem(
                    title = slide.fileName,
                    mimeType = mimeType,
                    relaySessionId = resolvedSid,
                    rarMeta = rarMeta,
                )
                return@forEachIndexed
            } else if (entry.isStoredUncompressed) {
                val sliceLen = if (entry.uncompressedSize > 0L) entry.uncompressedSize else entry.compressedSize
                if (sliceLen > 0L) {
                    resolvedItems[idx] = RarRelayClient.CastPlaylistItem(
                        title = slide.fileName,
                        url = registeredArchive.remoteUrl,
                        headers = registeredArchive.headers,
                        isHls = false,
                        mimeType = mimeType,
                        sliceOffset = entry.dataOffset,
                        sliceLength = sliceLen,
                    )
                    return@forEachIndexed
                }
            }
        } else if (hasMatchingActivePcRar) {
            resolvedItems[idx] = RarRelayClient.CastPlaylistItem(
                title = slide.fileName,
                mimeType = mimeType,
                relaySessionId = activePcRar?.second,
            )
            return@forEachIndexed
        }

        // 3. URL HTTP/HTTPS publik langsung
        val isRemoteHttp = (rawUri.startsWith("http://", ignoreCase = true) ||
            rawUri.startsWith("https://", ignoreCase = true)) &&
            !rawUri.startsWith("http://127.0.0.1:", ignoreCase = true) &&
            !rawUri.startsWith("http://localhost:", ignoreCase = true)

        if (isRemoteHttp) {
            val isHls = rawUri.substringBefore('?').endsWith(".m3u8", ignoreCase = true) ||
                slide.fileName.endsWith(".m3u8", ignoreCase = true) ||
                mimeType.contains("mpegurl", ignoreCase = true)
            resolvedItems[idx] = RarRelayClient.CastPlaylistItem(
                title = slide.fileName,
                url = rawUri,
                headers = slideHeaders,
                isHls = isHls,
                mimeType = mimeType,
            )
            return@forEachIndexed
        }

        // 4. File lokal HP / Vault / arsip lokal -> kumpulkan untuk diekspos sekaligus via LocalLanMediaServer
        localEntriesToExpose.add(idx to (rawUri to slide.fileName))
    }

    val usedLocalLanServer = localEntriesToExpose.isNotEmpty()
    if (usedLocalLanServer) {
        val exposedUrls = LocalLanMediaServer.exposePlaylistForLan(
            context = context,
            indexedItems = localEntriesToExpose,
            targetRelayHost = relay.host,
            targetRelayPort = relay.port,
        )
        if (exposedUrls.isEmpty()) {
            return@withContext PcCastStartOutcome(
                relay = relay,
                status = null,
                errorMessage = context.getString(R.string.cast_pc_lan_ip_error),
            )
        }
        for ((idx, pair) in localEntriesToExpose) {
            val slide = slides[idx]
            val lanUrl = exposedUrls[idx].orEmpty()
            val mimeType = DownloadFormatUtils.resolveMimeType(slide.fileName, slide.isVideo)
            val isHls = lanUrl.substringBefore('?').endsWith(".m3u8", ignoreCase = true) ||
                slide.fileName.endsWith(".m3u8", ignoreCase = true) ||
                mimeType.contains("mpegurl", ignoreCase = true)
            resolvedItems[idx] = RarRelayClient.CastPlaylistItem(
                title = pair.second,
                url = lanUrl,
                isHls = isHls,
                mimeType = mimeType,
            )
        }
    } else {
        LocalLanMediaServer.stop()
    }

    val castItems = resolvedItems.mapIndexedNotNull { idx, item ->
        if (item == null) return@mapIndexedNotNull null
        val slide = slides.getOrNull(idx) ?: return@mapIndexedNotNull item
        val savedSub = VideoSubtitleRepository.getSavedSubtitle(context, slide, isStreaming = true)
            ?: VideoSubtitleRepository.getSavedSubtitle(context, slide, isStreaming = false)
        if (savedSub == null) return@mapIndexedNotNull item
        val subFile = savedSub.localFilePath?.let { File(it) }?.takeIf { it.exists() && it.length() in 1L..(4L * 1024L * 1024L) }
        val subText = subFile?.let { runCatching { it.readText(Charsets.UTF_8) }.getOrNull() }
        item.copy(
            externalSubFileName = savedSub.displayName ?: subFile?.name,
            externalSubContent = subText,
            subtitleDelayMs = savedSub.delayMs,
        )
    }
    if (castItems.isEmpty()) {
        if (usedLocalLanServer) LocalLanMediaServer.stop()
        return@withContext PcCastStartOutcome(
            relay = relay,
            status = null,
            errorMessage = context.getString(R.string.cast_pc_start_failed),
        )
    }

    val activeItem = castItems[safeInitialIndex.coerceIn(0, castItems.lastIndex)]
    val status = RarRelayClient.startPcCast(
        relay = relay,
        url = activeItem.url,
        title = activeItem.title,
        headers = activeItem.headers,
        positionSec = positionSec,
        player = playerPref.apiValue,
        relaySessionId = activeItem.relaySessionId,
        isHls = activeItem.isHls,
        mimeType = activeItem.mimeType,
        sliceOffset = activeItem.sliceOffset,
        sliceLength = activeItem.sliceLength,
        items = castItems,
        initialIndex = safeInitialIndex,
        externalSubFileName = activeItem.externalSubFileName,
        externalSubContent = activeItem.externalSubContent,
        subtitleDelayMs = activeItem.subtitleDelayMs,
    )
    if (status != null && status.active && status.error.isNullOrBlank()) {
        PcCastStartOutcome(relay = relay, status = status)
    } else {
        if (usedLocalLanServer) LocalLanMediaServer.stop()
        PcCastStartOutcome(
            relay = relay,
            status = status,
            errorMessage = status?.error ?: context.getString(R.string.cast_pc_start_failed),
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun PcCastPickerBottomSheet(
    activeRelay: RarRelayClient.DiscoveredRelay?,
    activePlayer: String?,
    isBusy: Boolean,
    onDismiss: () -> Unit,
    onStartCast: (RarRelayClient.DiscoveredRelay, PcCastPlayerPreference) -> Unit,
    onStopCast: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scrollState = rememberScrollState()
    val maxSheetHeight = (LocalConfiguration.current.screenHeightDp * 0.85f).dp

    var isScanning by remember { mutableStateOf(true) }
    var discoveredRelays by remember { mutableStateOf<List<RarRelayClient.DiscoveredRelay>>(emptyList()) }
    var selectedRelay by remember { mutableStateOf(activeRelay) }
    var selectedPlayer by remember { mutableStateOf(UserPreferencesRepository.getPcCastPlayerSync(context)) }
    var manualHostInput by remember { mutableStateOf(UserPreferencesRepository.getRarRelayManualHostSync(context)) }
    var relayPinInput by remember {
        val saved = UserPreferencesRepository.getRarRelayPinSync(context)
        if (saved.isNotEmpty()) RarRelayClient.setAuthPin(saved)
        mutableStateOf(saved)
    }
    var scanError by remember { mutableStateOf<String?>(null) }

    fun scanPcs() {
        scope.launch {
            isScanning = true
            scanError = null
            val list = withContext(Dispatchers.IO) {
                val found = linkedMapOf<String, RarRelayClient.DiscoveredRelay>()
                val manual = RarRelayClient.parseHostAndPort(manualHostInput)
                if (manual != null) {
                    RarRelayClient.pingRelay(manual.first, manual.second, timeoutMs = 1100)?.let {
                        found[it.addressLabel] = it
                    }
                }
                RarRelayClient.discoverAllOnLan(timeoutMs = 850).forEach { r ->
                    // Verifikasi cepat lewat /health untuk mendapatkan daftar availablePlayers terbaru
                    val detailed = RarRelayClient.pingRelay(r.host, r.port, timeoutMs = 800) ?: r
                    found[detailed.addressLabel] = detailed
                }
                if (activeRelay != null && !found.containsKey(activeRelay.addressLabel)) {
                    RarRelayClient.pingRelay(activeRelay.host, activeRelay.port, timeoutMs = 800)?.let {
                        found[it.addressLabel] = it
                    }
                }
                found.values.toList()
            }
            discoveredRelays = list
            if (selectedRelay == null || list.none { it.addressLabel == selectedRelay?.addressLabel }) {
                selectedRelay = list.firstOrNull()
            } else {
                selectedRelay = list.firstOrNull { it.addressLabel == selectedRelay?.addressLabel } ?: selectedRelay
            }
            isScanning = false
        }
    }

    LaunchedEffect(Unit) {
        scanPcs()
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface,
        contentWindowInsets = { WindowInsets.navigationBarsIgnoringVisibility.only(WindowInsetsSides.Bottom) },
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = maxSheetHeight)
                .preventSheetBounceOnScroll { scrollState.canScrollBackward }
                .verticalScroll(scrollState)
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = if (activeRelay != null) Icons.Default.CastConnected else Icons.Default.Cast,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(24.dp),
                    )
                    Spacer(modifier = Modifier.width(10.dp))
                    Text(
                        text = stringResource(R.string.cast_pc_title),
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                    )
                }
                IconButton(onClick = { scanPcs() }, enabled = !isScanning) {
                    if (isScanning) {
                        CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                    } else {
                        Icon(
                            imageVector = Icons.Default.Refresh,
                            contentDescription = stringResource(R.string.cast_pc_rescan),
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = stringResource(R.string.cast_pc_subtitle),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            Spacer(modifier = Modifier.height(14.dp))

            // Daftar PC terdeteksi di Wi-Fi
            if (isScanning && discoveredRelays.isEmpty()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 18.dp),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                    Spacer(modifier = Modifier.width(12.dp))
                    Text(
                        text = stringResource(R.string.cast_pc_scanning),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            } else if (discoveredRelays.isEmpty()) {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(
                            text = stringResource(R.string.cast_pc_not_found_title),
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            text = stringResource(R.string.cast_pc_not_found_desc),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            } else {
                Text(
                    text = stringResource(R.string.cast_pc_devices_header),
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.primary,
                )
                Spacer(modifier = Modifier.height(8.dp))
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    discoveredRelays.forEach { relay ->
                        val isSelected = selectedRelay?.addressLabel == relay.addressLabel
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = if (isSelected) {
                                MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
                            } else {
                                MaterialTheme.colorScheme.surfaceContainerLow
                            },
                            border = if (isSelected) {
                                BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary)
                            } else null,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { selectedRelay = relay },
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Computer,
                                    contentDescription = null,
                                    tint = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(24.dp),
                                )
                                Spacer(modifier = Modifier.width(12.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = relay.hostName,
                                        style = MaterialTheme.typography.bodyLarge,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    val playersSummary = if (relay.castSupported && relay.availablePlayers.isNotEmpty()) {
                                        relay.availablePlayers.joinToString(" • ") { formatCastPlayerLabel(it) }
                                    } else if (!relay.castSupported) {
                                        stringResource(R.string.cast_pc_relay_outdated)
                                    } else {
                                        relay.addressLabel
                                    }
                                    val lockSuffix = if (relay.authRequired) " · PIN" else ""
                                    Text(
                                        text = "${relay.addressLabel} · $playersSummary$lockSuffix",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (relay.castSupported) {
                                            MaterialTheme.colorScheme.onSurfaceVariant
                                        } else {
                                            MaterialTheme.colorScheme.error
                                        },
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                if (isSelected) {
                                    Icon(
                                        imageVector = Icons.Default.Check,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(20.dp),
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Input IP manual cepat (bila UDP broadcast diblokir router/AP isolation)
            Spacer(modifier = Modifier.height(12.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedTextField(
                    value = manualHostInput,
                    onValueChange = { manualHostInput = it },
                    label = { Text(stringResource(R.string.cast_pc_manual_ip_label), fontSize = 12.sp) },
                    placeholder = { Text("192.168.1.10:8765", fontSize = 12.sp) },
                    singleLine = true,
                    modifier = Modifier.weight(1f),
                )
                OutlinedButton(
                    onClick = {
                        val parsed = RarRelayClient.parseHostAndPort(manualHostInput)
                        if (parsed == null) {
                            scanError = context.getString(R.string.cast_pc_manual_ip_invalid)
                            return@OutlinedButton
                        }
                        UserPreferencesRepository.saveRarRelayManualHostSync(context, manualHostInput.trim())
                        scanPcs()
                    },
                    enabled = !isScanning && manualHostInput.isNotBlank(),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 12.dp),
                ) {
                    Text(stringResource(R.string.cast_pc_connect_ip))
                }
            }
            if (selectedRelay?.authRequired == true || relayPinInput.isNotEmpty()) {
                Spacer(modifier = Modifier.height(10.dp))
                OutlinedTextField(
                    value = relayPinInput,
                    onValueChange = { v ->
                        val cleaned = v.filter { !it.isWhitespace() }.take(16)
                        relayPinInput = cleaned
                        RarRelayClient.setAuthPin(cleaned)
                        UserPreferencesRepository.saveRarRelayPinSync(context, cleaned)
                    },
                    label = { Text(stringResource(R.string.cast_pc_pin_label), fontSize = 12.sp) },
                    placeholder = { Text(stringResource(R.string.cast_pc_pin_hint), fontSize = 12.sp) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            if (!scanError.isNullOrBlank()) {
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = scanError!!,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }

            // Pilihan Pemutar PC (Otomatis / mpv / VLC / Browser)
            val targetRelay = selectedRelay
            if (targetRelay != null && targetRelay.castSupported) {
                Spacer(modifier = Modifier.height(16.dp))
                HorizontalDivider()
                Spacer(modifier = Modifier.height(14.dp))

                Text(
                    text = stringResource(R.string.cast_pc_player_choice_title),
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.primary,
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = stringResource(R.string.cast_pc_player_auto_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(modifier = Modifier.height(10.dp))

                val avail = targetRelay.availablePlayers.map { it.lowercase() }.toSet()
                val options = listOf(
                    Triple(PcCastPlayerPreference.AUTO, stringResource(R.string.cast_pc_player_auto), true),
                    Triple(PcCastPlayerPreference.MPV, "mpv", "mpv" in avail),
                    Triple(PcCastPlayerPreference.VLC, "VLC", "vlc" in avail),
                    Triple(PcCastPlayerPreference.BROWSER, stringResource(R.string.cast_pc_player_browser), true),
                )
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    options.forEach { (pref, label, installed) ->
                        val isChosen = selectedPlayer == pref
                        FilterChip(
                            selected = isChosen,
                            enabled = installed,
                            onClick = {
                                selectedPlayer = pref
                                UserPreferencesRepository.savePcCastPlayerSync(context, pref)
                            },
                            label = {
                                Text(
                                    text = if (installed) label else "$label (${stringResource(R.string.cast_pc_player_missing)})",
                                    maxLines = 1,
                                )
                            },
                            leadingIcon = if (isChosen) {
                                { Icon(Icons.Default.Check, contentDescription = null, modifier = Modifier.size(16.dp)) }
                            } else null,
                        )
                    }
                }

                Spacer(modifier = Modifier.height(16.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    if (activeRelay != null) {
                        OutlinedButton(
                            onClick = {
                                onStopCast()
                                onDismiss()
                            },
                            enabled = !isBusy,
                            modifier = Modifier.weight(1f),
                        ) {
                            Icon(Icons.Default.Close, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(stringResource(R.string.cast_pc_disconnect), maxLines = 1)
                        }
                    }
                    Button(
                        onClick = {
                            UserPreferencesRepository.savePcCastPlayerSync(context, selectedPlayer)
                            onStartCast(targetRelay, selectedPlayer)
                            onDismiss()
                        },
                        enabled = !isBusy,
                        modifier = Modifier.weight(1f),
                    ) {
                        if (isBusy) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                strokeWidth = 2.dp,
                                color = MaterialTheme.colorScheme.onPrimary,
                            )
                        } else {
                            Icon(Icons.Default.CastConnected, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = stringResource(
                                    if (activeRelay != null) R.string.cast_pc_switch_apply else R.string.cast_pc_start_action
                                ),
                                maxLines = 1,
                            )
                        }
                    }
                }
            } else if (activeRelay != null) {
                Spacer(modifier = Modifier.height(16.dp))
                Button(
                    onClick = {
                        onStopCast()
                        onDismiss()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Icon(Icons.Default.Close, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(stringResource(R.string.cast_pc_disconnect))
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PcCastRemoteOverlay(
    relay: RarRelayClient.DiscoveredRelay,
    status: RarRelayClient.CastStatus,
    slideTitle: String,
    episodeIndex: Int,
    totalEpisodes: Int,
    onTogglePlayPause: () -> Unit,
    onSeekToSec: (Double) -> Unit,
    onSeekDeltaSec: (Double) -> Unit,
    onPreviousEpisode: (() -> Unit)?,
    onNextEpisode: (() -> Unit)?,
    onVolumeChange: (Int) -> Unit,
    onToggleMute: () -> Unit,
    onTogglePcFullscreen: () -> Unit,
    onSetSpeed: (Double) -> Unit,
    onSelectSubTrack: (String) -> Unit,
    onSelectAudioTrack: (String) -> Unit,
    onOpenCastPicker: () -> Unit,
    onDisconnect: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var isScrubbing by remember { mutableStateOf(false) }
    var scrubValueSec by remember { mutableFloatStateOf(0f) }
    var volumeSlider by remember(status.volume) { mutableFloatStateOf(status.volume.toFloat()) }
    var showSpeedPicker by remember { mutableStateOf(false) }
    var showSubPicker by remember { mutableStateOf(false) }
    var showAudioPicker by remember { mutableStateOf(false) }

    val durationSec = status.durationSec.coerceAtLeast(0.0)
    val displayPosSec = if (isScrubbing) scrubValueSec.toDouble() else status.positionSec

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    colors = listOf(
                        Color(0xF50B0E17),
                        Color(0xFA101625),
                        Color(0xF5090C14),
                    )
                )
            )
            .statusBarsPadding()
            .padding(horizontal = 20.dp, vertical = 16.dp),
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState()),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            // Header bar
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = MaterialTheme.colorScheme.primary.copy(alpha = 0.22f),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.55f)),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            imageVector = Icons.Default.CastConnected,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = "${relay.hostName} • ${formatCastPlayerLabel(status.player)}",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                            color = Color.White,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }

                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    IconButton(onClick = onOpenCastPicker) {
                        Icon(
                            imageVector = Icons.Default.SwapHoriz,
                            contentDescription = stringResource(R.string.cast_pc_switch_apply),
                            tint = Color.White,
                        )
                    }
                    IconButton(onClick = onDisconnect) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = stringResource(R.string.cast_pc_disconnect),
                            tint = Color.White,
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(16.dp))

            // Center title & status
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Box(
                    modifier = Modifier
                        .size(72.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.18f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Default.Computer,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(36.dp),
                    )
                }
                Spacer(modifier = Modifier.height(14.dp))
                Text(
                    text = slideTitle.ifBlank { status.title },
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = Color.White,
                    textAlign = TextAlign.Center,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                if (totalEpisodes > 1) {
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = stringResource(R.string.cast_pc_episode_counter, episodeIndex + 1, totalEpisodes),
                        style = MaterialTheme.typography.labelMedium,
                        color = Color.White.copy(alpha = 0.72f),
                    )
                }
            }

            Spacer(modifier = Modifier.height(20.dp))

            // Seek bar + Transport + Volume controls
            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                if (durationSec > 1.0) {
                    Slider(
                        value = displayPosSec.toFloat().coerceIn(0f, durationSec.toFloat()),
                        onValueChange = {
                            isScrubbing = true
                            scrubValueSec = it
                        },
                        onValueChangeFinished = {
                            isScrubbing = false
                            onSeekToSec(scrubValueSec.toDouble())
                        },
                        valueRange = 0f..durationSec.toFloat(),
                        colors = SliderDefaults.colors(
                            thumbColor = MaterialTheme.colorScheme.primary,
                            activeTrackColor = MaterialTheme.colorScheme.primary,
                            inactiveTrackColor = Color.White.copy(alpha = 0.24f),
                        ),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            text = formatCastTime(displayPosSec),
                            style = MaterialTheme.typography.labelSmall,
                            color = Color.White.copy(alpha = 0.85f),
                        )
                        Text(
                            text = formatCastTime(durationSec),
                            style = MaterialTheme.typography.labelSmall,
                            color = Color.White.copy(alpha = 0.65f),
                        )
                    }
                } else {
                    Text(
                        text = formatCastTime(displayPosSec),
                        style = MaterialTheme.typography.labelMedium,
                        color = Color.White.copy(alpha = 0.8f),
                    )
                }

                Spacer(modifier = Modifier.height(14.dp))

                // Transport buttons
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    if (onPreviousEpisode != null) {
                        IconButton(onClick = onPreviousEpisode) {
                            Icon(
                                imageVector = Icons.Default.SkipPrevious,
                                contentDescription = null,
                                tint = Color.White,
                                modifier = Modifier.size(28.dp),
                            )
                        }
                    }
                    IconButton(onClick = { onSeekDeltaSec(-10.0) }) {
                        Icon(
                            imageVector = Icons.Default.Replay10,
                            contentDescription = "-10s",
                            tint = Color.White,
                            modifier = Modifier.size(30.dp),
                        )
                    }
                    FilledIconButton(
                        onClick = onTogglePlayPause,
                        colors = IconButtonDefaults.filledIconButtonColors(
                            containerColor = MaterialTheme.colorScheme.primary,
                            contentColor = MaterialTheme.colorScheme.onPrimary,
                        ),
                        modifier = Modifier.size(62.dp),
                    ) {
                        Icon(
                            imageVector = if (status.paused) Icons.Default.PlayArrow else Icons.Default.Pause,
                            contentDescription = null,
                            modifier = Modifier.size(34.dp),
                        )
                    }
                    IconButton(onClick = { onSeekDeltaSec(10.0) }) {
                        Icon(
                            imageVector = Icons.Default.Forward10,
                            contentDescription = "+10s",
                            tint = Color.White,
                            modifier = Modifier.size(30.dp),
                        )
                    }
                    if (onNextEpisode != null) {
                        IconButton(onClick = onNextEpisode) {
                            Icon(
                                imageVector = Icons.Default.SkipNext,
                                contentDescription = null,
                                tint = Color.White,
                                modifier = Modifier.size(28.dp),
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(16.dp))

                // Volume + Fullscreen row
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(onClick = onToggleMute, modifier = Modifier.size(36.dp)) {
                        Icon(
                            imageVector = if (status.muted || status.volume == 0) {
                                Icons.AutoMirrored.Filled.VolumeOff
                            } else {
                                Icons.AutoMirrored.Filled.VolumeUp
                            },
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                    Slider(
                        value = volumeSlider.coerceIn(0f, 100f),
                        onValueChange = { volumeSlider = it },
                        onValueChangeFinished = { onVolumeChange(volumeSlider.toInt().coerceIn(0, 100)) },
                        valueRange = 0f..100f,
                        colors = SliderDefaults.colors(
                            thumbColor = Color.White,
                            activeTrackColor = Color.White.copy(alpha = 0.85f),
                            inactiveTrackColor = Color.White.copy(alpha = 0.24f),
                        ),
                        modifier = Modifier.weight(1f),
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    IconButton(onClick = onTogglePcFullscreen, modifier = Modifier.size(36.dp)) {
                        Icon(
                            imageVector = Icons.Default.Fullscreen,
                            contentDescription = stringResource(R.string.cast_pc_fullscreen),
                            tint = Color.White,
                            modifier = Modifier.size(22.dp),
                        )
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))

                // Speed, Subtitle & Audio Track quick controls
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    val speedActive = kotlin.math.abs(status.speed - 1.0) > 0.02
                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = if (speedActive) MaterialTheme.colorScheme.primary.copy(alpha = 0.22f) else Color.White.copy(alpha = 0.08f),
                        border = BorderStroke(
                            1.dp,
                            if (speedActive) MaterialTheme.colorScheme.primary.copy(alpha = 0.6f) else Color.White.copy(alpha = 0.2f),
                        ),
                        modifier = Modifier
                            .clip(RoundedCornerShape(999.dp))
                            .clickable { showSpeedPicker = true },
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Speed,
                                contentDescription = null,
                                tint = if (speedActive) MaterialTheme.colorScheme.primary else Color.White,
                                modifier = Modifier.size(16.dp),
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = "${formatCastSpeed(status.speed)}x",
                                style = MaterialTheme.typography.labelMedium,
                                color = Color.White,
                                maxLines = 1,
                            )
                        }
                    }

                    if (status.subTracks.isNotEmpty()) {
                        val activeSub = status.subTracks.firstOrNull { it.selected }
                        Surface(
                            shape = RoundedCornerShape(999.dp),
                            color = if (activeSub != null) MaterialTheme.colorScheme.primary.copy(alpha = 0.22f) else Color.White.copy(alpha = 0.08f),
                            border = BorderStroke(
                                1.dp,
                                if (activeSub != null) MaterialTheme.colorScheme.primary.copy(alpha = 0.6f) else Color.White.copy(alpha = 0.2f),
                            ),
                            modifier = Modifier
                                .clip(RoundedCornerShape(999.dp))
                                .clickable { showSubPicker = true },
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.Subtitles,
                                    contentDescription = null,
                                    tint = if (activeSub != null) MaterialTheme.colorScheme.primary else Color.White,
                                    modifier = Modifier.size(16.dp),
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = activeSub?.label?.take(18) ?: stringResource(R.string.cast_pc_subtitles),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = Color.White,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }

                    if (status.audioTracks.size > 1) {
                        val activeAudio = status.audioTracks.firstOrNull { it.selected }
                        Surface(
                            shape = RoundedCornerShape(999.dp),
                            color = Color.White.copy(alpha = 0.08f),
                            border = BorderStroke(1.dp, Color.White.copy(alpha = 0.2f)),
                            modifier = Modifier
                                .clip(RoundedCornerShape(999.dp))
                                .clickable { showAudioPicker = true },
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Audiotrack,
                                    contentDescription = null,
                                    tint = Color.White,
                                    modifier = Modifier.size(16.dp),
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = activeAudio?.label?.take(18) ?: stringResource(R.string.cast_pc_audio_tracks),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = Color.White,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(14.dp))

                OutlinedButton(
                    onClick = onDisconnect,
                    border = BorderStroke(1.dp, Color.White.copy(alpha = 0.35f)),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = Color.White),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Icon(Icons.Default.Close, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(stringResource(R.string.cast_pc_disconnect_resume_phone))
                }
            }
        }
    }

    if (showSpeedPicker) {
        val speeds = listOf(0.5, 0.75, 1.0, 1.25, 1.5, 1.75, 2.0)
        AlertDialog(
            onDismissRequest = { showSpeedPicker = false },
            title = { Text(stringResource(R.string.cast_pc_speed_title)) },
            text = {
                Column {
                    speeds.forEach { spd ->
                        val chosen = kotlin.math.abs(status.speed - spd) < 0.04
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .clickable {
                                    onSetSpeed(spd)
                                    showSpeedPicker = false
                                }
                                .padding(vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            RadioButton(
                                selected = chosen,
                                onClick = {
                                    onSetSpeed(spd)
                                    showSpeedPicker = false
                                },
                            )
                            Text("${formatCastSpeed(spd)}x", style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                }
            },
            confirmButton = {
                androidx.compose.material3.TextButton(onClick = { showSpeedPicker = false }) {
                    Text(stringResource(R.string.cancel))
                }
            },
        )
    }

    if (showSubPicker) {
        val anySelected = status.subTracks.any { it.selected }
        AlertDialog(
            onDismissRequest = { showSubPicker = false },
            title = { Text(stringResource(R.string.cast_pc_subtitles_title)) },
            text = {
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .clickable {
                                onSelectSubTrack("no")
                                showSubPicker = false
                            }
                            .padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(
                            selected = !anySelected,
                            onClick = {
                                onSelectSubTrack("no")
                                showSubPicker = false
                            },
                        )
                        Text(stringResource(R.string.cast_pc_subtitles_off), style = MaterialTheme.typography.bodyMedium)
                    }
                    status.subTracks.forEach { track ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .clickable {
                                    onSelectSubTrack(track.id)
                                    showSubPicker = false
                                }
                                .padding(vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            RadioButton(
                                selected = track.selected,
                                onClick = {
                                    onSelectSubTrack(track.id)
                                    showSubPicker = false
                                },
                            )
                            Text(track.label, style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                }
            },
            confirmButton = {
                androidx.compose.material3.TextButton(onClick = { showSubPicker = false }) {
                    Text(stringResource(R.string.cancel))
                }
            },
        )
    }

    if (showAudioPicker) {
        AlertDialog(
            onDismissRequest = { showAudioPicker = false },
            title = { Text(stringResource(R.string.cast_pc_audio_tracks_title)) },
            text = {
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    status.audioTracks.forEach { track ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .clickable {
                                    onSelectAudioTrack(track.id)
                                    showAudioPicker = false
                                }
                                .padding(vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            RadioButton(
                                selected = track.selected,
                                onClick = {
                                    onSelectAudioTrack(track.id)
                                    showAudioPicker = false
                                },
                            )
                            Text(track.label, style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                }
            },
            confirmButton = {
                androidx.compose.material3.TextButton(onClick = { showAudioPicker = false }) {
                    Text(stringResource(R.string.cancel))
                }
            },
        )
    }
}

private fun formatCastSpeed(speed: Double): String {
    val rounded = (speed * 100.0).toInt()
    return when {
        rounded % 100 == 0 -> (rounded / 100).toString()
        rounded % 10 == 0 -> String.format(Locale.US, "%.1f", speed)
        else -> String.format(Locale.US, "%.2f", speed)
    }
}

internal fun formatCastPlayerLabel(raw: String): String {
    return when (raw.trim().lowercase()) {
        "mpv" -> "mpv"
        "vlc" -> "VLC"
        "browser" -> "Browser"
        else -> raw.ifBlank { "Auto" }
    }
}

private fun formatCastTime(seconds: Double): String {
    val totalSec = seconds.coerceAtLeast(0.0).toLong()
    val h = totalSec / 3600L
    val m = (totalSec % 3600L) / 60L
    val s = totalSec % 60L
    return if (h > 0L) {
        String.format(Locale.US, "%d:%02d:%02d", h, m, s)
    } else {
        String.format(Locale.US, "%02d:%02d", m, s)
    }
}
