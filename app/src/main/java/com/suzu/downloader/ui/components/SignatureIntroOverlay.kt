package com.suzu.downloader.ui.components

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlin.math.PI
import kotlin.math.sin

// Viewport desain: 400 x 155
// Gaya Hybrid (Opsi C): kaligrafi French Signature miring (~17°) "suzuya4w" dengan underline flourish halus
private val SUZUYA4W_FRENCH_CONTOURS = listOf(
    // Kontur 1: "suzuya" (tulisan sambung kaligrafi miring dengan loop pembuka 's' & ekor bawah 'y')
    "M 18,86 C 30,72 44,50 53,37 C 58,31 49,31 48,39 C 46,49 61,61 57,75 C 54,85 38,86 36,78 C 35,72 48,73 66,68 " +
        "C 72,62 75,54 77,52 C 74,64 69,82 77,83 C 83,84 89,64 92,52 C 89,64 85,82 93,83 C 99,83 104,75 109,67 " +
        "C 112,60 115,53 118,52 C 123,51 129,51 134,52 C 126,62 117,73 110,83 C 118,82 127,82 138,70 " +
        "C 142,62 145,54 147,52 C 144,64 140,82 148,83 C 154,84 159,64 163,52 C 160,64 156,82 164,83 C 169,83 173,75 177,68 " +
        "C 180,61 183,54 185,52 C 182,64 179,82 187,83 C 193,83 198,64 202,52 C 197,78 188,108 176,121 C 169,129 160,124 163,113 C 166,102 184,88 207,70 " +
        "C 214,61 221,52 228,52 C 232,52 233,55 231,57 C 225,50 210,55 207,70 C 205,81 213,85 221,82 C 227,79 231,64 234,53 C 231,66 229,82 238,83 C 243,83 248,76 254,68",
    // Kontur 2: "4" (puncak bersudut & palang miring)
    "M 285,30 C 275,45 264,58 256,69 C 268,68 282,67 295,66",
    // Kontur 3: "4" (tiang miring)
    "M 287,42 C 284,58 281,74 278,90",
    // Kontur 4: "w" (ekor kaligrafi melayang ke kanan)
    "M 303,54 C 306,52 308,52 307,58 C 305,69 304,82 312,83 C 319,83 324,66 328,54 " +
        "C 326,66 324,82 332,83 C 339,83 345,66 349,53 C 351,49 354,50 353,55 C 352,61 362,62 378,52",
    // Kontur 5: garis bawah signature melengkung bersih di bawah loop 'y'
    "M 48,130 C 145,140 262,118 372,88",
)

private class ContourSegment(
    val path: Path,
    val measure: PathMeasure,
    val length: Float,
)

private data class StarGlintSpec(
    val center: Offset,
    val phaseOffset: Float,
    val maxRadius: Float,
)

private val SIGNATURE_SPARKLES = listOf(
    StarGlintSpec(Offset(53f, 34f), phaseOffset = 0.05f, maxRadius = 11f),
    StarGlintSpec(Offset(286f, 28f), phaseOffset = 0.36f, maxRadius = 12.5f),
    StarGlintSpec(Offset(374f, 86f), phaseOffset = 0.62f, maxRadius = 10f),
)

/**
 * Overlay animasi tanda tangan pena sekali tampil saat aplikasi pertama kali dijalankan.
 * Menggabungkan goresan kaligrafi French Signature dengan sapuan cahaya shimmer dan kilau bintang.
 */
@Composable
fun SignatureIntroOverlay(
    onFinished: () -> Unit,
    strokeDurationMs: Int = 2300,
) {
    val contours = remember {
        SUZUYA4W_FRENCH_CONTOURS.map { d ->
            val path = PathParser().parsePathString(d).toPath()
            val measure = PathMeasure().apply { setPath(path, forceClosed = false) }
            ContourSegment(path = path, measure = measure, length = measure.length)
        }
    }
    val totalLength = remember(contours) {
        contours.sumOf { it.length.toDouble() }.toFloat().coerceAtLeast(1f)
    }
    val mainInkPath = remember { Path() }
    val flourishPath = remember { Path() }
    val combinedDrawnPath = remember { Path() }

    val strokeProgress = remember { Animatable(0f) }
    val shimmerProgress = remember { Animatable(0f) }
    val overlayAlpha = remember { Animatable(1f) }
    var skipRequested by remember { mutableStateOf(false) }

    BackHandler {
        skipRequested = true
    }

    LaunchedEffect(Unit) {
        strokeProgress.animateTo(
            targetValue = 1f,
            animationSpec = tween(durationMillis = strokeDurationMs, easing = FastOutSlowInEasing),
        )
        shimmerProgress.animateTo(
            targetValue = 1f,
            animationSpec = tween(durationMillis = 820, easing = LinearEasing),
        )
        delay(260L)
        overlayAlpha.animateTo(
            targetValue = 0f,
            animationSpec = tween(durationMillis = 420),
        )
        onFinished()
    }

    LaunchedEffect(skipRequested) {
        if (skipRequested) {
            overlayAlpha.animateTo(
                targetValue = 0f,
                animationSpec = tween(durationMillis = 160),
            )
            onFinished()
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .graphicsLayer { alpha = overlayAlpha.value }
            .background(
                Brush.radialGradient(
                    colors = listOf(
                        Color(0xFF1A152C),
                        Color(0xFF0E0C18),
                        Color(0xFF08080D),
                    )
                )
            )
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = { skipRequested = true },
            ),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(
            modifier = Modifier
                .fillMaxWidth(0.86f)
                .aspectRatio(400f / 155f)
                .padding(horizontal = 6.dp),
        ) {
            val scale = size.width / 400f
            var remaining = totalLength * strokeProgress.value
            var penTip: Offset? = null

            mainInkPath.reset()
            flourishPath.reset()
            combinedDrawnPath.reset()

            contours.forEachIndexed { idx, contour ->
                val segLen = contour.length
                if (segLen <= 0f || remaining <= 0f) return@forEachIndexed
                val drawLen = remaining.coerceAtMost(segLen)
                val targetPath = if (idx == contours.lastIndex) flourishPath else mainInkPath
                contour.measure.getSegment(
                    startDistance = 0f,
                    stopDistance = drawLen,
                    destination = targetPath,
                    startWithMoveTo = true,
                )
                contour.measure.getSegment(
                    startDistance = 0f,
                    stopDistance = drawLen,
                    destination = combinedDrawnPath,
                    startWithMoveTo = true,
                )
                if (remaining <= segLen) {
                    penTip = contour.measure.getPosition(drawLen)
                }
                remaining -= segLen
            }

            withTransform({
                scale(scaleX = scale, scaleY = scale, pivot = Offset.Zero)
            }) {
                val baseInkBrush = Brush.linearGradient(
                    colors = listOf(
                        Color(0xFFFFF8EE),
                        Color(0xFFFFFFFF),
                        Color(0xFFEBD9FF),
                    ),
                    start = Offset(0f, 30f),
                    end = Offset(400f, 125f),
                )

                // 1. Soft bloom aura di balik tinta
                drawPath(
                    path = combinedDrawnPath,
                    color = Color(0xFFD2B2FF).copy(alpha = 0.22f),
                    style = Stroke(
                        width = 5.4.dp.toPx() / scale,
                        cap = StrokeCap.Round,
                        join = StrokeJoin.Round,
                    ),
                )

                // 2. Goresan tinta huruf utama "suzuya4w"
                drawPath(
                    path = mainInkPath,
                    brush = baseInkBrush,
                    style = Stroke(
                        width = 2.65.dp.toPx() / scale,
                        cap = StrokeCap.Round,
                        join = StrokeJoin.Round,
                    ),
                )

                // 3. Garis bawah flourish yang sedikit lebih ramping
                if (!flourishPath.isEmpty) {
                    drawPath(
                        path = flourishPath,
                        brush = baseInkBrush,
                        style = Stroke(
                            width = 1.85.dp.toPx() / scale,
                            cap = StrokeCap.Round,
                            join = StrokeJoin.Round,
                        ),
                    )
                }

                // 4. Sapuan cahaya shimmer diagonal & kilau bintang 4-arah setelah goresan selesai
                val shimmer = shimmerProgress.value
                if (shimmer > 0.005f && shimmer < 0.995f) {
                    val beamCenter = -80f + shimmer * 560f
                    val shimmerBrush = Brush.linearGradient(
                        colors = listOf(
                            Color.Transparent,
                            Color(0xFFD9B8FF).copy(alpha = 0.55f),
                            Color.White,
                            Color(0xFFFFF0D4).copy(alpha = 0.85f),
                            Color.Transparent,
                        ),
                        start = Offset(beamCenter - 65f, 0f),
                        end = Offset(beamCenter + 65f, 155f),
                    )
                    drawPath(
                        path = mainInkPath,
                        brush = shimmerBrush,
                        style = Stroke(
                            width = 3.2.dp.toPx() / scale,
                            cap = StrokeCap.Round,
                            join = StrokeJoin.Round,
                        ),
                    )
                    drawPath(
                        path = flourishPath,
                        brush = shimmerBrush,
                        style = Stroke(
                            width = 2.2.dp.toPx() / scale,
                            cap = StrokeCap.Round,
                            join = StrokeJoin.Round,
                        ),
                    )
                }

                if (shimmer > 0.01f) {
                    SIGNATURE_SPARKLES.forEach { glint ->
                        val localT = ((shimmer - glint.phaseOffset) / 0.36f).coerceIn(0f, 1f)
                        if (localT > 0f && localT < 1f) {
                            val pulse = sin(localT * PI).toFloat()
                            drawFourPointStar(
                                center = glint.center,
                                radius = glint.maxRadius * pulse,
                                alpha = pulse * 0.92f,
                                scaleFactor = scale,
                            )
                        }
                    }
                }

                // 5. Ujung pena menyala lembut saat sedang menulis
                if (strokeProgress.value in 0.01f..0.99f) {
                    penTip?.let { tip ->
                        drawCircle(
                            color = Color(0xFFDABFFF).copy(alpha = 0.34f),
                            radius = 5.5.dp.toPx() / scale,
                            center = tip,
                        )
                        drawFourPointStar(
                            center = tip,
                            radius = 7.5f,
                            alpha = 0.88f,
                            scaleFactor = scale,
                        )
                    }
                }
            }
        }
    }
}

private fun DrawScope.drawFourPointStar(
    center: Offset,
    radius: Float,
    alpha: Float,
    scaleFactor: Float,
) {
    if (radius <= 0.5f || alpha <= 0.01f) return
    val core = Color.White.copy(alpha = alpha)
    val glow = Color(0xFFDABFFF).copy(alpha = alpha * 0.45f)
    val rayStroke = (1.1.dp.toPx() / scaleFactor).coerceAtLeast(0.8f)

    drawCircle(color = glow, radius = radius * 0.42f, center = center)
    drawLine(
        color = core,
        start = Offset(center.x - radius, center.y),
        end = Offset(center.x + radius, center.y),
        strokeWidth = rayStroke,
        cap = StrokeCap.Round,
    )
    drawLine(
        color = core,
        start = Offset(center.x, center.y - radius * 1.15f),
        end = Offset(center.x, center.y + radius * 1.15f),
        strokeWidth = rayStroke,
        cap = StrokeCap.Round,
    )
    drawCircle(color = core, radius = radius * 0.18f, center = center)
}
