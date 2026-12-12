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

internal fun matchesTrackDuration(actualMs: Long, expectedMs: Long): Boolean =
    actualMs > 0L && (expectedMs <= 0L || abs(actualMs - expectedMs) <= maxOf(3_000L, expectedMs / 50))
