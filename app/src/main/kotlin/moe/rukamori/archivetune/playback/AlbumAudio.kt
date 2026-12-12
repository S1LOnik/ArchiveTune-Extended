package moe.rukamori.archivetune.playback

import java.nio.ByteBuffer
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.roundToInt
import moe.rukamori.archivetune.audiosource.ReplayGainTagParser.ReplayGain
import moe.rukamori.archivetune.constants.ReplayGainMode

internal fun normalizationGain(
    mode: ReplayGainMode,
    tags: ReplayGain,
    lufs: Double?,
    truePeakDb: Double?,
    bypass: Boolean,
): Float {
    if (bypass || mode == ReplayGainMode.OFF) return 1f
    val album = mode == ReplayGainMode.ALBUM
    val requested = if (album) tags.albumDb else tags.trackDb ?: lufs?.let { -18.0 - it }
    if (requested == null || !requested.isFinite()) return 1f
    val peak = (if (album) tags.albumPeak else tags.trackPeak)?.takeIf { it.isFinite() && it > 0 }
        ?.let { 20 * log10(it) }
    // Never use a track-specific ceiling in album mode.
    val ceiling = if (album) peak else truePeakDb?.takeIf { it.isFinite() } ?: peak
    return 10.0.pow(minOf(requested, -1.0 - (ceiling ?: 0.0), 24.0) / 20).toFloat()
}

internal fun sameAlbum(id: String?, nextId: String?, title: String?, nextTitle: String?,
                       artist: String?, nextArtist: String?): Boolean {
    if (!id.isNullOrBlank() && !nextId.isNullOrBlank()) return id == nextId
    return !title.isNullOrBlank() && title == nextTitle && !artist.isNullOrBlank() && artist == nextArtist
}

internal class FadeClock(startMs: Long, endMs: Long, rate: Int) {
    private val hz = rate.takeIf { it > 0 } ?: 48000
    private fun frames(ms: Long) = ms * hz / 1000
    private val start = frames(startMs)
    private val length = (frames(endMs) - start).coerceAtLeast(1)
    private var frame = 0L

    fun progress(positionMs: Long): Float {
        frame = maxOf(frame, frames(positionMs) - start).coerceAtMost(length)
        return frame.toFloat() / length
    }
}

internal class PcmFade(val startMs: Long, val endMs: Long, val incoming: Boolean) {
    fun gain(frame: Long, rate: Int): Float {
        val start = startMs * rate / 1000
        val length = (endMs * rate / 1000 - start).coerceAtLeast(1)
        val fraction = (frame - start).coerceIn(0, length).toDouble() / length
        return kotlin.math.sin((if (incoming) fraction else 1 - fraction) * Math.PI / 2).toFloat()
    }
}

// Buffer timestamps are in the media timeline. Both channels use the same frame.
internal fun scalePcm(
    buffer: ByteBuffer, floating: Boolean, gain: Float, fade: PcmFade? = null,
    timestampUs: Long = 0, rate: Int = 48000, channels: Int = 1,
) {
    if (gain == 1f && fade == null) return
    val width = if (floating) 4 else 2
    var frame = (timestampUs * rate + 500000) / 1000000
    var i = buffer.position()
    while (i + width * channels <= buffer.limit()) {
        val factor = gain * (fade?.gain(frame, rate) ?: 1f)
        repeat(channels) {
            if (floating) buffer.putFloat(i, (buffer.getFloat(i) * factor).coerceIn(-1f, 1f))
            else buffer.putShort(i, (buffer.getShort(i) * factor).roundToInt().coerceIn(-32768, 32767).toShort())
            i += width
        }
        frame++
    }
}
