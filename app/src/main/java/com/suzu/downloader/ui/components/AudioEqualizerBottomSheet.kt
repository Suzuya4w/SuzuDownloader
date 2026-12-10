package com.suzu.downloader.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.material.icons.rounded.Speaker
import androidx.compose.material.icons.rounded.VolumeUp
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.suzu.downloader.R
import com.suzu.downloader.service.AudioEffectsController
import com.suzu.downloader.service.AudioEqPreset
import java.util.Locale
import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AudioEqualizerBottomSheet(
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    LaunchedEffect(Unit) {
        AudioEffectsController.init(context.applicationContext)
    }
    val eqState by AudioEffectsController.state.collectAsState()
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    val presets = listOf(
        AudioEqPreset.FLAT to stringResource(R.string.audio_eq_preset_flat),
        AudioEqPreset.BASS_BOOST to stringResource(R.string.audio_eq_preset_bass),
        AudioEqPreset.ROCK to stringResource(R.string.audio_eq_preset_rock),
        AudioEqPreset.VOCAL to stringResource(R.string.audio_eq_preset_vocal),
        AudioEqPreset.TREBLE to stringResource(R.string.audio_eq_preset_treble),
        AudioEqPreset.NIGHT to stringResource(R.string.audio_eq_preset_night),
    )

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface,
        contentWindowInsets = { WindowInsets(0, 0, 0, 0) },
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // Header + Master Toggle
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    Icon(
                        imageVector = Icons.Default.GraphicEq,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                    )
                    Column {
                        Text(
                            text = stringResource(R.string.audio_eq_title),
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                        )
                        Text(
                            text = stringResource(R.string.audio_eq_subtitle),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                Switch(
                    checked = eqState.enabled,
                    onCheckedChange = { AudioEffectsController.setEnabled(it) },
                )
            }

            // Preset Chips
            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                contentPadding = PaddingValues(vertical = 2.dp),
            ) {
                items(presets) { (preset, label) ->
                    FilterChip(
                        selected = eqState.enabled && eqState.preset == preset,
                        onClick = { AudioEffectsController.applyPreset(preset) },
                        label = { Text(label) },
                    )
                }
            }

            // Interactive Frequency Response Curve Graph (ala aplikasi kontrol DAC/PEQ)
            EqualizerFrequencyCurveCard(
                bandLevelsMb = eqState.bandLevelsMb,
                bandCenterHz = eqState.bandCenterHz,
                minBandLevelMb = eqState.minBandLevelMb,
                maxBandLevelMb = eqState.maxBandLevelMb,
                enabled = eqState.enabled,
                onBandLevelChange = { idx, levelMb ->
                    AudioEffectsController.setBandLevel(idx, levelMb)
                },
            )

            // Band Equalizer Sliders
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.42f),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    eqState.bandLevelsMb.forEachIndexed { idx, levelMb ->
                        val hz = eqState.bandCenterHz.getOrElse(idx) { 1000 }
                        val freqLabel = AudioEffectsController.formatFrequencyLabel(hz)
                        val dbVal = levelMb / 100f
                        val dbLabel = if (dbVal >= 0f) {
                            String.format(Locale.US, "+%.1f dB", dbVal)
                        } else {
                            String.format(Locale.US, "%.1f dB", dbVal)
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = freqLabel,
                                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                color = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.width(56.dp),
                            )
                            Slider(
                                value = levelMb.toFloat(),
                                onValueChange = { raw ->
                                    AudioEffectsController.setBandLevel(idx, raw.roundToInt())
                                },
                                valueRange = eqState.minBandLevelMb.toFloat()..eqState.maxBandLevelMb.toFloat(),
                                enabled = eqState.enabled,
                                modifier = Modifier.weight(1f),
                            )
                            Text(
                                text = dbLabel,
                                style = MaterialTheme.typography.labelSmall,
                                color = if (eqState.enabled && levelMb != 0) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                                modifier = Modifier.width(56.dp),
                            )
                        }
                    }
                }
            }

            // Bass Boost & Loudness Booster
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.42f),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    val bassPct = ((eqState.bassBoostStrength / AudioEffectsController.MAX_BASS_STRENGTH.toFloat()) * 100f).roundToInt()
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Icon(
                                imageVector = Icons.Rounded.Speaker,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(18.dp),
                            )
                            Text(
                                text = stringResource(R.string.audio_eq_bass_boost),
                                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                            )
                        }
                        Text(
                            text = "$bassPct%",
                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                    Slider(
                        value = eqState.bassBoostStrength.toFloat(),
                        onValueChange = { AudioEffectsController.setBassBoost(it.roundToInt()) },
                        valueRange = 0f..AudioEffectsController.MAX_BASS_STRENGTH.toFloat(),
                        enabled = eqState.enabled,
                    )

                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))

                    val loudnessDb = eqState.loudnessGainMb / 100f
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Icon(
                                imageVector = Icons.Rounded.VolumeUp,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.secondary,
                                modifier = Modifier.size(18.dp),
                            )
                            Text(
                                text = stringResource(R.string.audio_eq_loudness_boost),
                                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                            )
                        }
                        Text(
                            text = String.format(Locale.US, "+%.1f dB", loudnessDb),
                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                            color = MaterialTheme.colorScheme.secondary,
                        )
                    }
                    Slider(
                        value = eqState.loudnessGainMb.toFloat(),
                        onValueChange = { AudioEffectsController.setLoudnessGain(it.roundToInt()) },
                        valueRange = 0f..AudioEffectsController.MAX_LOUDNESS_GAIN_MB.toFloat(),
                        enabled = eqState.enabled,
                    )
                }
            }

            // Reset button
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
            ) {
                TextButton(onClick = { AudioEffectsController.reset() }) {
                    Icon(
                        imageVector = Icons.Default.RestartAlt,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(stringResource(R.string.audio_eq_reset))
                }
            }

            Spacer(modifier = Modifier.height(4.dp))
        }
    }
}

/**
 * Grafik kurva respon frekuensi (Frequency Response Curve) interaktif bergaya kontrol DAC/DSP.
 * Hanya menggambar ulang saat titik digeser atau preset berubah (tanpa animasi 60 FPS) agar ringan di perangkat low-end.
 */
@Composable
private fun EqualizerFrequencyCurveCard(
    bandLevelsMb: List<Int>,
    bandCenterHz: List<Int>,
    minBandLevelMb: Int,
    maxBandLevelMb: Int,
    enabled: Boolean,
    onBandLevelChange: (bandIndex: Int, levelMb: Int) -> Unit,
) {
    if (bandLevelsMb.isEmpty()) return

    val density = LocalDensity.current
    var activeBandIndex by remember { mutableStateOf<Int?>(null) }
    val latestOnBandLevelChange by rememberUpdatedState(onBandLevelChange)
    val latestLevels by rememberUpdatedState(bandLevelsMb)

    val primaryColor = MaterialTheme.colorScheme.primary
    val tertiaryColor = MaterialTheme.colorScheme.tertiary
    val surfaceColor = MaterialTheme.colorScheme.surface
    val onSurfaceVariant = MaterialTheme.colorScheme.onSurfaceVariant
    val gridColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)
    val zeroLineColor = MaterialTheme.colorScheme.outline.copy(alpha = 0.65f)
    val activeStrokeColor = if (enabled) primaryColor else onSurfaceVariant.copy(alpha = 0.5f)
    val activeAccentColor = if (enabled) tertiaryColor else onSurfaceVariant.copy(alpha = 0.4f)
    val dashEffect = remember { PathEffect.dashPathEffect(floatArrayOf(8f, 6f), 0f) }

    // Normalisasi posisi X logaritmik agar jarak antar-oktaf proporsional seperti grafik PEQ/DAC
    val normalizedXs = remember(bandCenterHz, bandLevelsMb.size) {
        val count = bandLevelsMb.size
        if (count <= 1) {
            listOf(0.5f)
        } else {
            val freqs = List(count) { idx ->
                bandCenterHz.getOrElse(idx) { 60 * (idx + 1) }.coerceAtLeast(20)
            }
            val logMin = ln(freqs.first().toDouble())
            val logMax = ln(freqs.last().toDouble())
            val logSpan = (logMax - logMin)
            if (logSpan <= 0.05) {
                List(count) { idx -> idx.toFloat() / (count - 1).toFloat() }
            } else {
                List(count) { idx ->
                    ((ln(freqs[idx].toDouble()) - logMin) / logSpan).toFloat().coerceIn(0f, 1f)
                }
            }
        }
    }

    val maxDbInt = (maxBandLevelMb / 100f).roundToInt()
    val minDbInt = (minBandLevelMb / 100f).roundToInt()
    val padHpx = with(density) { 14.dp.toPx() }
    val padVpx = with(density) { 12.dp.toPx() }

    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.42f),
        border = BorderStroke(
            width = 1.dp,
            color = if (enabled) primaryColor.copy(alpha = 0.28f) else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f),
        ),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
        ) {
            // Header strip: info titik aktif saat digeser atau petunjuk singkat
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                val activeIdx = activeBandIndex
                val headerText = if (activeIdx != null && activeIdx in bandLevelsMb.indices) {
                    val hz = bandCenterHz.getOrElse(activeIdx) { 1000 }
                    val db = bandLevelsMb[activeIdx] / 100f
                    val dbStr = if (db >= 0f) String.format(Locale.US, "+%.1f dB", db) else String.format(Locale.US, "%.1f dB", db)
                    "${AudioEffectsController.formatFrequencyLabel(hz)}  •  $dbStr"
                } else {
                    stringResource(R.string.audio_eq_curve_hint)
                }
                Text(
                    text = headerText,
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontWeight = if (activeIdx != null) FontWeight.Bold else FontWeight.Medium,
                    ),
                    color = if (activeIdx != null) primaryColor else onSurfaceVariant,
                )
                Text(
                    text = "±${maxOf(abs(maxDbInt), abs(minDbInt))} dB",
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                    color = onSurfaceVariant.copy(alpha = 0.85f),
                )
            }

            Spacer(modifier = Modifier.height(6.dp))

            // Plot area: sumbu dB di kiri + Canvas kurva interaktif
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(144.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(
                    modifier = Modifier
                        .width(30.dp)
                        .fillMaxHeight()
                        .padding(vertical = 4.dp),
                    verticalArrangement = Arrangement.SpaceBetween,
                    horizontalAlignment = Alignment.End,
                ) {
                    Text(
                        text = "+$maxDbInt",
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp, fontFeatureSettings = "tnum"),
                        color = onSurfaceVariant.copy(alpha = 0.8f),
                    )
                    Text(
                        text = "0",
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp, fontWeight = FontWeight.SemiBold),
                        color = onSurfaceVariant,
                    )
                    Text(
                        text = "$minDbInt",
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp, fontFeatureSettings = "tnum"),
                        color = onSurfaceVariant.copy(alpha = 0.8f),
                    )
                }

                Spacer(modifier = Modifier.width(6.dp))

                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight(),
                ) {
                    Canvas(
                        modifier = Modifier
                            .fillMaxSize()
                            .pointerInput(normalizedXs, minBandLevelMb, maxBandLevelMb) {
                                val spanMb = (maxBandLevelMb - minBandLevelMb).coerceAtLeast(1)
                                fun yToLevelMb(yPx: Float): Int {
                                    val plotH = (size.height - padVpx * 2f).coerceAtLeast(1f)
                                    val fraction = (1f - ((yPx - padVpx) / plotH)).coerceIn(0f, 1f)
                                    val rawMb = (minBandLevelMb + fraction * spanMb).roundToInt()
                                    // Snap lembut ke 0 dB agar mudah mengembalikan band ke posisi flat
                                    return if (abs(rawMb) <= 35 && 0 in minBandLevelMb..maxBandLevelMb) 0 else rawMb
                                }

                                fun nearestBandForX(xPx: Float): Int {
                                    val plotW = (size.width - padHpx * 2f).coerceAtLeast(1f)
                                    var bestIdx = 0
                                    var bestDist = Float.MAX_VALUE
                                    for (i in normalizedXs.indices) {
                                        val bx = padHpx + normalizedXs[i] * plotW
                                        val d = abs(xPx - bx)
                                        if (d < bestDist) {
                                            bestDist = d
                                            bestIdx = i
                                        }
                                    }
                                    return bestIdx
                                }

                                awaitEachGesture {
                                    val down = awaitFirstDown(requireUnconsumed = false)
                                    val bandIdx = nearestBandForX(down.position.x)
                                    if (bandIdx !in latestLevels.indices) return@awaitEachGesture
                                    activeBandIndex = bandIdx
                                    down.consume()
                                    latestOnBandLevelChange(bandIdx, yToLevelMb(down.position.y))
                                    try {
                                        drag(down.id) { change ->
                                            change.consume()
                                            latestOnBandLevelChange(bandIdx, yToLevelMb(change.position.y))
                                        }
                                    } finally {
                                        activeBandIndex = null
                                    }
                                }
                            },
                    ) {
                        val w = size.width
                        val h = size.height
                        val plotW = (w - padHpx * 2f).coerceAtLeast(1f)
                        val plotH = (h - padVpx * 2f).coerceAtLeast(1f)
                        val spanMb = (maxBandLevelMb - minBandLevelMb).coerceAtLeast(1)

                        fun yForMb(mb: Int): Float {
                            val frac = ((mb - minBandLevelMb).toFloat() / spanMb.toFloat()).coerceIn(0f, 1f)
                            return padVpx + plotH * (1f - frac)
                        }

                        val zeroY = yForMb(0)

                        // Garis grid horizontal (+max, +half, 0 dB, -half, -min)
                        val gridMbs = listOf(
                            maxBandLevelMb,
                            maxBandLevelMb / 2,
                            0,
                            minBandLevelMb / 2,
                            minBandLevelMb,
                        )
                        gridMbs.forEach { mb ->
                            val gy = yForMb(mb)
                            val isZero = mb == 0
                            drawLine(
                                color = if (isZero) zeroLineColor else gridColor,
                                start = Offset(0f, gy),
                                end = Offset(w, gy),
                                strokeWidth = if (isZero) 1.3.dp.toPx() else 0.8.dp.toPx(),
                                pathEffect = if (isZero) null else dashEffect,
                            )
                        }

                        // Titik kontrol setiap band
                        val points = List(bandLevelsMb.size) { i ->
                            val x = padHpx + normalizedXs[i] * plotW
                            val y = yForMb(bandLevelsMb[i])
                            Offset(x, y)
                        }

                        // Garis grid vertikal per band
                        points.forEach { pt ->
                            drawLine(
                                color = gridColor,
                                start = Offset(pt.x, padVpx),
                                end = Offset(pt.x, h - padVpx),
                                strokeWidth = 0.8.dp.toPx(),
                                pathEffect = dashEffect,
                            )
                        }

                        // Bangun kurva halus (Catmull-Rom cubic Bezier) dari tepi kiri ke tepi kanan
                        val curvePath = Path()
                        val firstPt = points.first()
                        val lastPt = points.last()
                        curvePath.moveTo(0f, firstPt.y)
                        curvePath.lineTo(firstPt.x, firstPt.y)

                        for (i in 0 until points.lastIndex) {
                            val p0 = points.getOrElse(i - 1) { points[i] }
                            val p1 = points[i]
                            val p2 = points[i + 1]
                            val p3 = points.getOrElse(i + 2) { points[i + 1] }

                            val c1x = p1.x + (p2.x - p0.x) * 0.16f
                            val c1y = (p1.y + (p2.y - p0.y) * 0.16f).coerceIn(padVpx, h - padVpx)
                            val c2x = p2.x - (p3.x - p1.x) * 0.16f
                            val c2y = (p2.y - (p3.y - p1.y) * 0.16f).coerceIn(padVpx, h - padVpx)
                            curvePath.cubicTo(c1x, c1y, c2x, c2y, p2.x, p2.y)
                        }
                        curvePath.lineTo(w, lastPt.y)

                        // Area fill transparan menuju garis 0 dB
                        val fillPath = Path().apply {
                            addPath(curvePath)
                            lineTo(w, zeroY)
                            lineTo(0f, zeroY)
                            close()
                        }
                        drawPath(
                            path = fillPath,
                            brush = Brush.verticalGradient(
                                colors = listOf(
                                    activeStrokeColor.copy(alpha = if (enabled) 0.28f else 0.10f),
                                    activeStrokeColor.copy(alpha = 0.03f),
                                    activeAccentColor.copy(alpha = if (enabled) 0.18f else 0.06f),
                                ),
                                startY = padVpx,
                                endY = h - padVpx,
                            ),
                        )

                        // Garis kurva utama
                        drawPath(
                            path = curvePath,
                            brush = Brush.horizontalGradient(
                                colors = listOf(activeStrokeColor, activeAccentColor),
                            ),
                            style = Stroke(
                                width = 2.6.dp.toPx(),
                                cap = StrokeCap.Round,
                                join = StrokeJoin.Round,
                            ),
                        )

                        // Titik node tiap band
                        val baseDotR = 4.8.dp.toPx()
                        val activeDotR = 6.5.dp.toPx()
                        val haloR = 12.dp.toPx()
                        points.forEachIndexed { idx, pt ->
                            val isDragged = activeBandIndex == idx
                            if (isDragged) {
                                drawCircle(
                                    color = primaryColor.copy(alpha = 0.24f),
                                    radius = haloR,
                                    center = pt,
                                )
                            }
                            drawCircle(
                                color = if (isDragged) primaryColor else activeStrokeColor,
                                radius = if (isDragged) activeDotR else baseDotR,
                                center = pt,
                            )
                            drawCircle(
                                color = surfaceColor,
                                radius = if (isDragged) 2.5.dp.toPx() else 2.dp.toPx(),
                                center = pt,
                            )
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(4.dp))

            // Label frekuensi di bawah grafik (sejajar dengan area plot)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 36.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                bandLevelsMb.indices.forEach { idx ->
                    val hz = bandCenterHz.getOrElse(idx) { 1000 }
                    val isDragged = activeBandIndex == idx
                    Text(
                        text = AudioEffectsController.formatFrequencyLabel(hz),
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontSize = 9.5.sp,
                            fontWeight = if (isDragged) FontWeight.Bold else FontWeight.Normal,
                        ),
                        color = if (isDragged) primaryColor else onSurfaceVariant.copy(alpha = 0.85f),
                        textAlign = TextAlign.Center,
                    )
                }
            }
        }
    }
}
