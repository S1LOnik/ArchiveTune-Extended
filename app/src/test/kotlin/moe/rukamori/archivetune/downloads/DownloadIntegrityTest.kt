/*
 * ArchiveTune (2026)
 * © Rukamori — github.com/rukamori
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package moe.rukamori.archivetune.downloads

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DownloadIntegrityTest {
    @Test
    fun `cached bytes must cover the entire known length exactly once`() {
        val first = AudioCacheSpan(0, 100, 100)
        val second = AudioCacheSpan(100, 120, 120)

        assertTrue(isCompleteAudioCache(220, listOf(first, second)))
        assertTrue(isCompleteAudioCache(-1, listOf(first, second)))
        assertFalse(isCompleteAudioCache(221, listOf(first, second)))
        assertFalse(isCompleteAudioCache(219, listOf(first, second)))
        assertFalse(isCompleteAudioCache(220, listOf(first, second.copy(position = 101))))
        assertFalse(isCompleteAudioCache(220, listOf(first, second.copy(position = 99))))
        assertFalse(isCompleteAudioCache(220, listOf(first, second.copy(fileLength = 119))))
        assertFalse(isCompleteAudioCache(220, listOf(first, second.copy(fileLength = null))))
        assertFalse(isCompleteAudioCache(-1, emptyList()))
    }

    @Test
    fun `decoded duration allows metadata rounding and detects truncation`() {
        assertTrue(matchesTrackDuration(60_000, 61_000))
        assertTrue(matchesTrackDuration(980_000, 1_000_000))
        assertTrue(matchesTrackDuration(60_000, 0))
        assertFalse(matchesTrackDuration(0, 0))
        assertFalse(matchesTrackDuration(56_999, 60_000))
        assertFalse(matchesTrackDuration(979_999, 1_000_000))
    }
}
