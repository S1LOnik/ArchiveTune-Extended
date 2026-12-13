package moe.rukamori.archivetune.downloads

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MorningDownloadTest {
    @Test
    fun shortOfflineExportCannotLoseAlmostEntireTrack() {
        assertTrue(matchesTrackDuration(2990, 3000))
        assertFalse("A 100 ms export of a 3 s track must not pass duration validation",
            matchesTrackDuration(100, 3000))
    }

    @Test
    fun resumedCacheRejectsMissingTailAndOverflow() {
        val first = AudioCacheSpan(0, 4096, 4096)
        val tail = AudioCacheSpan(4096, 1, 1)
        assertTrue(isCompleteAudioCache(4097, listOf(first, tail)))
        assertFalse(isCompleteAudioCache(4097, listOf(first, tail.copy(fileLength = null))))
        assertFalse(isCompleteAudioCache(-1, listOf(first, tail.copy(
            length = Long.MAX_VALUE, fileLength = Long.MAX_VALUE))))
    }
}
