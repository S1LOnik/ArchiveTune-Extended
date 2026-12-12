/*
 * ArchiveTune (2026)
 * © Rukamori — github.com/rukamori
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package moe.rukamori.archivetune.playback.automix

import kotlinx.serialization.Serializable
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.log2
import kotlin.math.roundToInt
import kotlin.math.sqrt

@Serializable
data class AutoMixKey(val tonic: Int, val minor: Boolean) {
    init {
        require(tonic in 0..11)
    }

    val camelot: Int get() = (if (minor) minorWheel else majorWheel)[tonic]
    val label: String get() = "$camelot${if (minor) "A" else "B"}"

    fun isCompatibleWith(other: AutoMixKey): Boolean {
        val distance = abs(camelot - other.camelot)
        return distance == 0 || (minor == other.minor && (distance == 1 || distance == 11))
    }

    private companion object {
        val majorWheel = intArrayOf(8, 3, 10, 5, 12, 7, 2, 9, 4, 11, 6, 1)
        val minorWheel = intArrayOf(5, 12, 7, 2, 9, 4, 11, 6, 1, 8, 3, 10)
    }
}

internal fun estimateAutoMixKey(chroma: DoubleArray): AutoMixKey? {
    if (chroma.size != 12 || chroma.any { !it.isFinite() || it < 0 } || chroma.sum() <= 0 ||
        chroma.count { it > chroma.max() * 0.14 } < 3
    ) return null
    val major = doubleArrayOf(6.35, 2.23, 3.48, 2.33, 4.38, 4.09, 2.52, 5.19, 2.39, 3.66, 2.29, 2.88)
    val minor = doubleArrayOf(6.33, 2.68, 3.52, 5.38, 2.60, 3.53, 2.54, 4.75, 3.98, 2.69, 3.34, 3.17)
    val mean = chroma.average()
    val variance = chroma.sumOf { (it - mean) * (it - mean) }
    val scores = listOf(major, minor).flatMapIndexed { mode, profile ->
        val profileMean = profile.average()
        val denominator = sqrt(variance * profile.sumOf { (it - profileMean) * (it - profileMean) })
        (0..11).map { tonic ->
            val numerator = (0..11).sumOf { note ->
                (chroma[(tonic + note) % 12] - mean) * (profile[note] - profileMean)
            }
            AutoMixKey(tonic, mode == 1) to numerator / denominator
        }
    }.sortedByDescending { it.second }
    return scores[0].first.takeIf { scores[0].second >= 0.65 && scores[0].second - scores[1].second >= 0.06 }
}

/** Low-frequency chroma for the actual intro and outro, independent of the beat FFT. */
internal class AutoMixChroma(sampleRate: Int) : AutoCloseable {
    private val decimation = sampleRate / 2_756
    private val binHz = sampleRate.toDouble() / decimation / 1024
    private val fft = AutoMixSpectrum(1024)
    private val frame = FloatArray(1024)
    private val window = FloatArray(1024) { (0.5 - 0.5 * cos(2 * Math.PI * it / 1023)).toFloat() }
    private val magnitude = FloatArray(512)
    private val intro = DoubleArray(12)
    private val outro = DoubleArray(12)
    private val notes = DoubleArray(12)
    private var introFrames = 0
    private var outroFrames = 0
    private var count = 0
    private var sum = 0f
    private var fill = 0
    private var section = 0

    fun push(sample: Float, inIntro: Boolean, inOutro: Boolean) {
        val nextSection = (if (inIntro) 1 else 0) + (if (inOutro) 2 else 0)
        if (section != nextSection) reset()
        section = nextSection
        if (section == 0) return
        sum += sample
        if (++count < decimation) return
        frame[fill] = sum / decimation * window[fill]
        count = 0
        sum = 0f
        if (++fill < frame.size) return
        fill = 0
        fft.magnitudeSpectrum(frame, magnitude)

        val firstBin = (100 / binHz).toInt()
        val lastBin = (900 / binHz).toInt()
        val peak = (firstBin..lastBin).maxOf { magnitude[it] }
        if (peak < 1e-4f) return
        notes.fill(0.0)
        for (bin in firstBin..lastBin) {
            val center = magnitude[bin]
            val left = magnitude[bin - 1]
            val right = magnitude[bin + 1]
            if (center <= left || center <= right || center < peak * 0.10f) continue
            val offset = 0.5 * (left - right) / (left - 2 * center + right)
            val note = 69 + 12 * log2((bin + offset) * binHz / 440)
            val nearest = note.roundToInt()
            if (abs(note - nearest) <= 0.35) {
                notes[nearest % 12] += center / peak * (1 - abs(note - nearest))
            }
        }
        val total = notes.sum()
        if (total <= 0) return
        if (inIntro) {
            intro.indices.forEach { intro[it] += notes[it] / total }
            introFrames++
        }
        if (inOutro) {
            outro.indices.forEach { outro[it] += notes[it] / total }
            outroFrames++
        }
    }

    fun reset() {
        fill = 0
        count = 0
        sum = 0f
    }

    fun introKey(): AutoMixKey? = if (introFrames >= 6) estimateAutoMixKey(intro) else null
    fun outroKey(): AutoMixKey? = if (outroFrames >= 6) estimateAutoMixKey(outro) else null

    override fun close() = fft.close()
}
