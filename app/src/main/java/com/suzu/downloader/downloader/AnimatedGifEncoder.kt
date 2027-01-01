package com.suzu.downloader.downloader

import java.io.BufferedOutputStream
import java.io.OutputStream
import java.util.Arrays
import kotlin.math.roundToInt

/**
 * Encoder Animated **GIF89a** murni Kotlin tanpa dependensi eksternal (0 KB bloat).
 *
 * Menggunakan:
 * - Global Color Table 256 warna (kubus RGB 6×6×6 = 216 warna + 40 tingkat abu-abu halus)
 * - Error-diffusion dithering Floyd-Steinberg untuk gradasi warna mulus tanpa banding kasar
 * - Kompresi LZW 8-bit standar dengan reset tabel otomatis (`clearCode = 256`, maks 4095)
 * - Ekstensi `NETSCAPE2.0` untuk loop tak terbatas.
 */
class AnimatedGifEncoder(
    private val width: Int,
    private val height: Int,
    rawOut: OutputStream,
) {
    private val out = BufferedOutputStream(rawOut, 32 * 1024)
    private var headerWritten = false
    private var finished = false

    private val paletteR = IntArray(256)
    private val paletteG = IntArray(256)
    private val paletteB = IntArray(256)
    private var paletteSize = 256

    // Buffer reusable (hindari alokasi ~11 MB/frame di resolusi besar)
    private val errR = FloatArray(width * height)
    private val errG = FloatArray(width * height)
    private val errB = FloatArray(width * height)
    private val indexedBuf = ByteArray(width * height)
    private val colorCache = IntArray(32768)
    private val samplesBuf = IntArray(16384)

    // Buffer LZW reusable
    private val hashSize = 5003
    private val hashKeys = IntArray(hashSize)
    private val hashCodes = IntArray(hashSize)
    private val subBlock = ByteArray(256)

    private class ColorBox(val start: Int, val end: Int)

    init {
        require(width in 1..65535) { "Invalid GIF width: $width" }
        require(height in 1..65535) { "Invalid GIF height: $height" }
        buildGlobalPalette()
    }

    private fun buildGlobalPalette() {
        var idx = 0
        // 0..215: kubus RGB 6×6×6 seragam (0, 51, 102, 153, 204, 255)
        for (r in 0..5) {
            for (g in 0..5) {
                for (b in 0..5) {
                    paletteR[idx] = r * 51
                    paletteG[idx] = g * 51
                    paletteB[idx] = b * 51
                    idx++
                }
            }
        }
        // 216..255: 40 tingkat grayscale tambahan untuk detail bayangan & teks halus
        for (k in 0 until 40) {
            val v = ((k + 1) * 255.0 / 41.0).roundToInt().coerceIn(0, 255)
            paletteR[idx] = v
            paletteG[idx] = v
            paletteB[idx] = v
            idx++
        }
    }

    private fun writeHeaderIfNeeded() {
        if (headerWritten) return
        headerWritten = true

        // Header: "GIF89a"
        out.write('G'.code)
        out.write('I'.code)
        out.write('F'.code)
        out.write('8'.code)
        out.write('9'.code)
        out.write('a'.code)

        // Logical Screen Descriptor
        writeShortLE(width)
        writeShortLE(height)
        // Global Color Table Flag (1) | Color Res (7) | Sort (0) | GCT Size (7 -> 2^(7+1) = 256)
        out.write(0xF7)
        out.write(0) // Background color index
        out.write(0) // Pixel aspect ratio

        // Global Color Table (256 * 3 bytes)
        for (i in 0 until 256) {
            out.write(paletteR[i])
            out.write(paletteG[i])
            out.write(paletteB[i])
        }

        // Netscape 2.0 Application Extension (infinite loop)
        out.write(0x21)
        out.write(0xFF)
        out.write(11)
        out.write("NETSCAPE2.0".toByteArray(Charsets.US_ASCII))
        out.write(3)
        out.write(1)
        writeShortLE(0) // 0 = loop forever
        out.write(0)
    }

    /**
     * Menambahkan satu frame ARGB (`IntArray` berukuran `width * height`) dengan durasi [delayMs].
     */
    fun addFrame(argbPixels: IntArray, delayMs: Int) {
        require(!finished) { "GIF encoder already finished" }
        require(argbPixels.size >= width * height) { "Pixel buffer smaller than width*height" }
        writeHeaderIfNeeded()

        val delayCs = (delayMs / 10.0).roundToInt().coerceIn(2, 65535)
        buildAdaptiveLocalPalette(argbPixels)

        // Graphic Control Extension
        out.write(0x21)
        out.write(0xF9)
        out.write(4)
        out.write(0x04) // disposal = do not dispose (prevents flicker)
        writeShortLE(delayCs)
        out.write(0) // transparent index (unused)
        out.write(0)

        // Image Descriptor + Local Color Table 256 warna (0x87)
        out.write(0x2C)
        writeShortLE(0) // left
        writeShortLE(0) // top
        writeShortLE(width)
        writeShortLE(height)
        out.write(0x87) // Local Color Table Flag (1) | Size (7 -> 256 warna)
        for (i in 0 until 256) {
            out.write(paletteR[i])
            out.write(paletteG[i])
            out.write(paletteB[i])
        }

        val indexed = quantizeWithFloydSteinberg(argbPixels)
        encodeLzw(indexed)
    }

    fun finish() {
        if (finished) return
        writeHeaderIfNeeded()
        out.write(0x3B) // GIF Trailer
        out.flush()
        finished = true
    }

private fun buildAdaptiveLocalPalette(argb: IntArray) {
        val pixelCount = width * height
        // Sampling maksimal 16.384 piksel merata di seluruh frame
        val step = (pixelCount + 16383) / 16384
        var count = 0
        var i = 0
        while (i < pixelCount && count < samplesBuf.size) {
            samplesBuf[count++] = argb[i] and 0x00FFFFFF
            i += step
        }

        val boxes = ArrayList<ColorBox>(256)
        boxes.add(ColorBox(0, count))

        while (boxes.size < 256) {
            var bestBoxIdx = -1
            var bestScore = -1
            var bestCh = 0

            for (bi in boxes.indices) {
                val b = boxes[bi]
                if (b.end - b.start < 2) continue
                var minR = 255; var maxR = 0
                var minG = 255; var maxG = 0
                var minB = 255; var maxB = 0
                for (j in b.start until b.end) {
                    val c = samplesBuf[j]
                    val r = (c ushr 16) and 0xFF
                    val g = (c ushr 8) and 0xFF
                    val bl = c and 0xFF
                    if (r < minR) minR = r; if (r > maxR) maxR = r
                    if (g < minG) minG = g; if (g > maxG) maxG = g
                    if (bl < minB) minB = bl; if (bl > maxB) maxB = bl
                }
                val rangeR = maxR - minR
                val rangeG = maxG - minG
                val rangeB = maxB - minB
                val maxRange = maxOf(rangeR, rangeG, rangeB)
                if (maxRange == 0) continue

                val score = maxRange * (b.end - b.start)
                if (score > bestScore) {
                    bestScore = score
                    bestBoxIdx = bi
                    bestCh = when {
                        rangeG >= rangeR && rangeG >= rangeB -> 1
                        rangeR >= rangeB -> 0
                        else -> 2
                    }
                }
            }
            if (bestBoxIdx == -1) break

            val target = boxes.removeAt(bestBoxIdx)
            // Tukar channel dominan ke byte teratas agar Arrays.sort mengurutkan langsung tanpa boxing
            when (bestCh) {
                1 -> for (j in target.start until target.end) {
                    val c = samplesBuf[j]
                    samplesBuf[j] = ((c and 0x00FF00) shl 8) or ((c and 0xFF0000) ushr 8) or (c and 0x0000FF)
                }
                2 -> for (j in target.start until target.end) {
                    val c = samplesBuf[j]
                    samplesBuf[j] = ((c and 0x0000FF) shl 16) or (c and 0x00FF00) or ((c and 0xFF0000) ushr 16)
                }
            }
            Arrays.sort(samplesBuf, target.start, target.end)
            when (bestCh) {
                1 -> for (j in target.start until target.end) {
                    val c = samplesBuf[j]
                    samplesBuf[j] = ((c and 0x00FF00) shl 8) or ((c and 0xFF0000) ushr 8) or (c and 0x0000FF)
                }
                2 -> for (j in target.start until target.end) {
                    val c = samplesBuf[j]
                    samplesBuf[j] = ((c and 0x0000FF) shl 16) or (c and 0x00FF00) or ((c and 0xFF0000) ushr 16)
                }
            }

            val mid = (target.start + target.end) ushr 1
            boxes.add(ColorBox(target.start, mid))
            boxes.add(ColorBox(mid, target.end))
        }

        var idx = 0
        for (b in boxes) {
            var sr = 0L; var sg = 0L; var sb = 0L
            val n = b.end - b.start
            for (j in b.start until b.end) {
                val c = samplesBuf[j]
                sr += (c ushr 16) and 0xFF
                sg += (c ushr 8) and 0xFF
                sb += c and 0xFF
            }
            paletteR[idx] = (sr / n).toInt().coerceIn(0, 255)
            paletteG[idx] = (sg / n).toInt().coerceIn(0, 255)
            paletteB[idx] = (sb / n).toInt().coerceIn(0, 255)
            idx++
        }
        paletteSize = idx.coerceAtLeast(1)
        for (p in paletteSize until 256) {
            paletteR[p] = 0
            paletteG[p] = 0
            paletteB[p] = 0
        }
        colorCache.fill(-1)
    }

    private fun quantizeWithFloydSteinberg(argb: IntArray): ByteArray {
        val total = width * height
        for (i in 0 until total) {
            val px = argb[i]
            errR[i] = ((px ushr 16) and 0xFF).toFloat()
            errG[i] = ((px ushr 8) and 0xFF).toFloat()
            errB[i] = (px and 0xFF).toFloat()
        }

        // Serpentine Floyd-Steinberg (kiri->kanan, lalu kanan->kiri) untuk hilangkan garis diagonal
        for (y in 0 until height) {
            val leftToRight = (y and 1) == 0
            val startX = if (leftToRight) 0 else width - 1
            val endX = if (leftToRight) width else -1
            val dir = if (leftToRight) 1 else -1
            val rowBase = y * width

            var x = startX
            while (x != endX) {
                val pos = rowBase + x
                val r = errR[pos].roundToInt().coerceIn(0, 255)
                val g = errG[pos].roundToInt().coerceIn(0, 255)
                val b = errB[pos].roundToInt().coerceIn(0, 255)

                val bestIdx = nearestPaletteIndex(r, g, b)
                indexedBuf[pos] = bestIdx.toByte()

                val dr = (r - paletteR[bestIdx]).toFloat()
                val dg = (g - paletteG[bestIdx]).toFloat()
                val db = (b - paletteB[bestIdx]).toFloat()

                val xAhead = x + dir
                if (xAhead in 0 until width) {
                    val i1 = rowBase + xAhead
                    errR[i1] += dr * (7f / 16f)
                    errG[i1] += dg * (7f / 16f)
                    errB[i1] += db * (7f / 16f)
                }
                if (y + 1 < height) {
                    val nextRow = rowBase + width
                    val xBehind = x - dir
                    if (xBehind in 0 until width) {
                        val i2 = nextRow + xBehind
                        errR[i2] += dr * (3f / 16f)
                        errG[i2] += dg * (3f / 16f)
                        errB[i2] += db * (3f / 16f)
                    }
                    val i3 = nextRow + x
                    errR[i3] += dr * (5f / 16f)
                    errG[i3] += dg * (5f / 16f)
                    errB[i3] += db * (5f / 16f)
                    if (xAhead in 0 until width) {
                        val i4 = nextRow + xAhead
                        errR[i4] += dr * (1f / 16f)
                        errG[i4] += dg * (1f / 16f)
                        errB[i4] += db * (1f / 16f)
                    }
                }
                x += dir
            }
        }
        return indexedBuf
    }

    private fun nearestPaletteIndex(r: Int, g: Int, b: Int): Int {
        // Cache RGB 5-5-5 agar lookup palet adaptif mendekati O(1)
        val cacheKey = ((r and 0xF8) shl 7) or ((g and 0xF8) shl 2) or (b ushr 3)
        val cached = colorCache[cacheKey]
        if (cached != -1) return cached

        var bestIdx = 0
        var bestDist = Int.MAX_VALUE
        for (i in 0 until paletteSize) {
            val dr = r - paletteR[i]
            val dg = g - paletteG[i]
            val db = b - paletteB[i]
            // Bobot perseptual (mata paling sensitif ke hijau)
            val dist = 2 * dr * dr + 4 * dg * dg + 3 * db * db
            if (dist < bestDist) {
                bestDist = dist
                bestIdx = i
                if (dist == 0) break
            }
        }
        colorCache[cacheKey] = bestIdx
        return bestIdx
    }

    private fun encodeLzw(pixels: ByteArray) {
        val minCodeSize = 8
        out.write(minCodeSize)

        val clearCode = 1 shl minCodeSize // 256
        val eoiCode = clearCode + 1       // 257
        hashKeys.fill(-1)

        var codeSize = minCodeSize + 1
        var nextCode = eoiCode + 1
        var maxCodeForSize = (1 shl codeSize) - 1
        var subBlockCount = 0
        var bitBuf = 0
        var bitCount = 0

        fun flushSubBlock() {
            if (subBlockCount > 0) {
                out.write(subBlockCount)
                out.write(subBlock, 0, subBlockCount)
                subBlockCount = 0
            }
        }

        fun emitCode(code: Int) {
            bitBuf = bitBuf or (code shl bitCount)
            bitCount += codeSize
            while (bitCount >= 8) {
                subBlock[subBlockCount++] = (bitBuf and 0xFF).toByte()
                if (subBlockCount == 255) flushSubBlock()
                bitBuf = bitBuf ushr 8
                bitCount -= 8
            }
        }

        fun resetTable() {
            hashKeys.fill(-1)
            nextCode = eoiCode + 1
            codeSize = minCodeSize + 1
            maxCodeForSize = (1 shl codeSize) - 1
        }

        emitCode(clearCode)
        if (pixels.isNotEmpty()) {
            var prefix = pixels[0].toInt() and 0xFF
            for (i in 1 until pixels.size) {
                val c = pixels[i].toInt() and 0xFF
                val key = (prefix shl 8) or c
                var slot = ((c shl 4) xor prefix) % hashSize
                if (slot < 0) slot += hashSize
                val step = if (slot == 0) 1 else hashSize - slot

                var foundCode = -1
                while (hashKeys[slot] != -1) {
                    if (hashKeys[slot] == key) {
                        foundCode = hashCodes[slot]
                        break
                    }
                    slot -= step
                    if (slot < 0) slot += hashSize
                }

                if (foundCode != -1) {
                    prefix = foundCode
                } else {
                    emitCode(prefix)
                    if (nextCode <= 4095) {
                        hashKeys[slot] = key
                        hashCodes[slot] = nextCode
                        if (nextCode > maxCodeForSize && codeSize < 12) {
                            codeSize++
                            maxCodeForSize = (1 shl codeSize) - 1
                        }
                        nextCode++
                    } else {
                        emitCode(clearCode)
                        resetTable()
                    }
                    prefix = c
                }
            }
            emitCode(prefix)
        }
        emitCode(eoiCode)

        if (bitCount > 0) {
            subBlock[subBlockCount++] = (bitBuf and 0xFF).toByte()
            bitCount = 0
        }
        flushSubBlock()
        out.write(0) // Block Terminator
    }

    private fun writeShortLE(value: Int) {
        out.write(value and 0xFF)
        out.write((value ushr 8) and 0xFF)
    }
}
