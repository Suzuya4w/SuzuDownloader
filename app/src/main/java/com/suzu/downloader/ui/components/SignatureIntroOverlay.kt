package com.suzu.downloader.ui.components

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay

// Viewport desain: 360 x 120
// Kontur: "suzuya" (sambung), "4" (sudut & tiang), "w", dan garis bawah tanda tangan
private val SUZUYA4W_SIGNATURE_CONTOURS = listOf(
    // Kontur 1: "suzuya" (sambung)
    "M 20,72 C 28,60 36,46 40,44 C 44,44 47,56 44,66 C 41,74 31,76 28,72 C 27,69 36,68 48,66 " +
        "C 52,58 55,48 56,47 C 55,58 56,74 63,74 C 69,74 74,56 76,47 C 75,58 76,74 83,74 " +
        "C 88,64 92,48 96,47 C 102,46 108,46 111,47 C 105,56 96,67 91,74 C 98,73 106,75 116,68 " +
        "C 120,60 123,49 124,47 C 123,58 124,74 131,74 C 137,74 142,56 144,47 C 143,58 144,74 151,74 " +
        "C 155,64 158,49 159,47 C 158,58 160,73 166,73 C 172,73 176,56 178,47 " +
        "C 177,64 176,94 170,104 C 166,110 160,107 162,99 C 164,90 176,78 190,68 " +
        "C 198,60 207,47 214,47 C 218,47 220,50 218,53 C 212,46 198,48 195,62 " +
        "C 193,72 200,76 207,74 C 213,72 217,60 219,49 C 218,60 219,74 227,74 C 231,74 235,70 238,66",
    // Kontur 2: "4" (sudut)
    "M 266,34 C 260,45 252,56 247,63 C 256,63 268,63 277,63",
    // Kontur 3: "4" (tiang vertikal)
    "M 268,45 C 267,56 266,68 266,76",
    // Kontur 4: "w"
    "M 285,52 C 288,48 291,47 291,51 C 290,60 291,74 297,74 C 303,74 307,60 309,50 " +
        "C 308,60 309,74 316,74 C 322,74 327,60 329,49 C 331,45 334,47 332,52 C 330,57 334,59 340,56",
    // Kontur 5: garis bawah tanda tangan
    "M 42,96 C 115,112 225,110 328,92",
)

private class ContourSegment(
    val path: Path,
    val measure: PathMeasure,
    val length: Float,
)

/**
 * Overlay animasi tanda tangan pena sekali tampil saat aplikasi pertama kali dijalankan.
 * Menggunakan list kontur terpisah karena Compose `PathMeasure` memproses satu kontur per Path.
 */
@Composable
fun SignatureIntroOverlay(
    onFinished: () -> Unit,
    strokeDurationMs: Int = 2300,
) {
    val contours = remember {
        SUZUYA4W_SIGNATURE_CONTOURS.map { d ->
            val path = PathParser().parsePathString(d).toPath()
            val measure = PathMeasure().apply { setPath(path, forceClosed = false) }
            ContourSegment(path = path, measure = measure, length = measure.length)
        }
    }
    val totalLength = remember(contours) {
        contours.sumOf { it.length.toDouble() }.toFloat().coerceAtLeast(1f)
    }
    val partialPath = remember { Path() }

    val strokeProgress = remember { Animatable(0f) }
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
        delay(500L)
        overlayAlpha.animateTo(
            targetValue = 0f,
            animationSpec = tween(durationMillis = 400),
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
            .background(Color(0xFF0A0A0D))
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = { skipRequested = true },
            ),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(
            modifier = Modifier
                .fillMaxWidth(0.82f)
                .aspectRatio(3f)
                .padding(horizontal = 8.dp),
        ) {
            val scale = size.width / 360f
            var remaining = totalLength * strokeProgress.value
            var penTip: Offset? = null

            partialPath.reset()

            for (contour in contours) {
                val segLen = contour.length
                if (segLen <= 0f) continue
                if (remaining <= 0f) break
                val drawLen = remaining.coerceAtMost(segLen)
                contour.measure.getSegment(
                    startDistance = 0f,
                    stopDistance = drawLen,
                    destination = partialPath,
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
                drawPath(
                    path = partialPath,
                    color = Color.White,
                    style = Stroke(
                        width = 3.2.dp.toPx() / scale,
                        cap = StrokeCap.Round,
                        join = StrokeJoin.Round,
                    ),
                )

                if (strokeProgress.value in 0.01f..0.99f) {
                    penTip?.let { tip ->
                        drawCircle(
                            color = Color.White.copy(alpha = 0.25f),
                            radius = 5.dp.toPx() / scale,
                            center = tip,
                        )
                        drawCircle(
                            color = Color.White,
                            radius = 2.3.dp.toPx() / scale,
                            center = tip,
                        )
                    }
                }
            }
        }
    }
}
