/*
 * ArchiveTune (2026)
 * © Rukamori — github.com/rukamori
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package moe.rukamori.archivetune.acoustics

import android.graphics.Bitmap
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import kotlin.math.roundToInt

/**
 * Pure Kotlin perceptual Inferno/Magma-style spectrogram colormap and pixel rasterizer.
 *
 * The rasterizer is intentionally free of Android framework calls so [renderArgbPixels]
 * can be verified directly under host JVM unit tests, while [toImageBitmap] adapts the
 * ARGB buffer for Compose Canvas rendering.
 */
object SpectrogramRenderer {
    private data class ColorStop(
        val t: Float,
        val r: Int,
        val g: Int,
        val b: Int,
    )

    // Magma/Inferno perceptual stops from silence (#000004) through deep violet,
    // crimson, warm orange, to hot cream-yellow (#FCFDBF).
    private val COLOR_STOPS =
        listOf(
            ColorStop(0.00f, 0x00, 0x00, 0x04),
            ColorStop(0.14f, 0x1B, 0x0C, 0x41),
            ColorStop(0.28f, 0x4A, 0x0C, 0x6B),
            ColorStop(0.43f, 0x78, 0x1C, 0x6D),
            ColorStop(0.57f, 0xA5, 0x2C, 0x60),
            ColorStop(0.71f, 0xCF, 0x44, 0x46),
            ColorStop(0.84f, 0xED, 0x69, 0x25),
            ColorStop(0.93f, 0xFB, 0x9B, 0x06),
            ColorStop(1.00f, 0xFC, 0xFD, 0xBF),
        )

    private val LUT: IntArray = buildLut()

    private fun buildLut(): IntArray =
        IntArray(256) { index ->
            val t = index / 255f
            var lower = COLOR_STOPS.first()
            var upper = COLOR_STOPS.last()
            for (i in 0 until COLOR_STOPS.lastIndex) {
                val a = COLOR_STOPS[i]
                val b = COLOR_STOPS[i + 1]
                if (t in a.t..b.t) {
                    lower = a
                    upper = b
                    break
                }
            }
            val span = (upper.t - lower.t).takeIf { it > 0f } ?: 1f
            val local = ((t - lower.t) / span).coerceIn(0f, 1f)
            val r = (lower.r + (upper.r - lower.r) * local).roundToInt().coerceIn(0, 255)
            val g = (lower.g + (upper.g - lower.g) * local).roundToInt().coerceIn(0, 255)
            val b = (lower.b + (upper.b - lower.b) * local).roundToInt().coerceIn(0, 255)
            (0xFF shl 24) or (r shl 16) or (g shl 8) or b
        }

    fun argbForIntensity(unsignedByte: Int): Int =
        LUT[unsignedByte.coerceIn(0, 255)]

    /**
     * Converts a row-major `width * height` intensity buffer (0..255 per byte)
     * into packed `ARGB_8888` integers.
     */
    fun renderArgbPixels(
        width: Int,
        height: Int,
        pixels: ByteArray,
    ): IntArray {
        if (width <= 0 || height <= 0) return IntArray(0)
        val total = width * height
        val out = IntArray(total)
        val available = minOf(total, pixels.size)
        for (i in 0 until available) {
            out[i] = LUT[pixels[i].toInt() and 0xFF]
        }
        if (available < total) {
            val zeroColor = LUT[0]
            for (i in available until total) {
                out[i] = zeroColor
            }
        }
        return out
    }

    /**
     * Builds a vertical colorbar (top = max dB / 255, bottom = min dB / 0).
     */
    fun colorbarArgbPixels(height: Int = 256): IntArray {
        if (height <= 0) return IntArray(0)
        val denom = (height - 1).coerceAtLeast(1)
        return IntArray(height) { y ->
            val intensity = (((height - 1 - y).toFloat() / denom) * 255f).roundToInt().coerceIn(0, 255)
            LUT[intensity]
        }
    }

    /**
     * Builds evenly spaced frequency labels from top (`maxFreqHz`) to bottom (`minFreqHz`).
     */
    fun frequencyTicks(
        minFreqHz: Float,
        maxFreqHz: Float,
        tickCount: Int = 5,
    ): List<Pair<Float, String>> {
        val count = tickCount.coerceAtLeast(2)
        return (0 until count).map { idx ->
            val fractionFromTop = idx.toFloat() / (count - 1).toFloat()
            val freqHz = maxFreqHz - (maxFreqHz - minFreqHz) * fractionFromTop
            val khz = freqHz / 1000f
            val label =
                if (khz >= 10f) {
                    "%.1f kHz".format(java.util.Locale.US, khz)
                } else if (khz >= 0.05f) {
                    "%.1f kHz".format(java.util.Locale.US, khz)
                } else {
                    "0 kHz"
                }
            fractionFromTop to label
        }
    }

    fun toImageBitmap(spectrogram: CoreSpectrogram): ImageBitmap? {
        val total = spectrogram.width.toLong() * spectrogram.height
        if (spectrogram.width <= 0 || spectrogram.height <= 0 || total != spectrogram.pixels.size.toLong()) return null
        if (spectrogram.layout != "row-major-top-to-bottom-high-to-low") return null
        val argb = renderArgbPixels(spectrogram.width, spectrogram.height, spectrogram.pixels)
        val bitmap =
            Bitmap.createBitmap(
                argb,
                spectrogram.width,
                spectrogram.height,
                Bitmap.Config.ARGB_8888,
            )
        return bitmap.asImageBitmap()
    }
}
