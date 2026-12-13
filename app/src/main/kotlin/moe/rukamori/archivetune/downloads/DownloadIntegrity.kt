/*
 * ArchiveTune (2026)
 * © Rukamori — github.com/rukamori
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package moe.rukamori.archivetune.downloads

import kotlin.math.abs

internal data class AudioCacheSpan(val position: Long, val length: Long, val fileLength: Long?)

internal fun isCompleteAudioCache(expectedLength: Long, spans: List<AudioCacheSpan>): Boolean {
    var end = 0L
    for (span in spans) {
        if (span.position != end || span.length <= 0L || span.fileLength != span.length ||
            span.length > Long.MAX_VALUE - end
        ) return false
        end += span.length
    }
    return end > 0L && (expectedLength < 0L || end == expectedLength)
}

internal fun matchesTrackDuration(actualMs: Long, expectedMs: Long): Boolean {
    if (actualMs <= 0L) return false
    if (expectedMs <= 0L) return true
    // Cap the metadata rounding allowance at 10% for short tracks.
    val toleranceMs = maxOf(minOf(3_000L, expectedMs / 10), expectedMs / 50)
    return abs(actualMs - expectedMs) <= toleranceMs
}
