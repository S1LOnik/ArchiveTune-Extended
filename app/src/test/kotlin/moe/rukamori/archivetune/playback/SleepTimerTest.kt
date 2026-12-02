/*
 * ArchiveTune (2026)
 * © Rukamori — github.com/rukamori
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package moe.rukamori.archivetune.playback

import androidx.media3.common.Player
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SleepTimerTest {
    @Test
    fun `switching modes cancels the previous trigger and expiry clears the timer`() = runBlocking {
        var pauses = 0
        var songEndArms = 0
        val timer = SleepTimer(this, { pauses++ }, { songEndArms++ })

        timer.start(0)
        timer.start(-1)
        yield()

        assertEquals(0, pauses)
        assertEquals(-1L, timer.triggerTime)
        assertTrue(timer.pauseWhenSongEnd)
        assertEquals(1, songEndArms)

        timer.start(0)
        assertFalse(timer.pauseWhenSongEnd)
        timer.onMediaItemTransition(null, Player.MEDIA_ITEM_TRANSITION_REASON_AUTO)
        assertEquals(0, pauses)
        yield()

        assertEquals(1, pauses)
        assertFalse(timer.isActive)
    }

    @Test
    fun `song end ignores seeks and queue edits and fires once at normal transitions`() = runBlocking {
        var pauses = 0
        val timer = SleepTimer(this, { pauses++ }, {})

        for (reason in listOf(Player.MEDIA_ITEM_TRANSITION_REASON_AUTO, Player.MEDIA_ITEM_TRANSITION_REASON_REPEAT)) {
            timer.start(-1)
            val previousPauses = pauses
            timer.onMediaItemTransition(null, Player.MEDIA_ITEM_TRANSITION_REASON_SEEK)
            timer.onMediaItemTransition(null, Player.MEDIA_ITEM_TRANSITION_REASON_PLAYLIST_CHANGED)
            assertTrue(timer.isActive)
            assertEquals(previousPauses, pauses)

            timer.onMediaItemTransition(null, reason)
            timer.onPlaybackStateChanged(Player.STATE_ENDED)
            assertEquals(previousPauses + 1, pauses)
            assertFalse(timer.isActive)
        }
    }

    @Test
    fun `song end expires when the final item ends and a cleared countdown cannot fire`() = runBlocking {
        var pauses = 0
        val timer = SleepTimer(this, { pauses++ }, {})

        timer.start(-1)
        timer.onPlaybackStateChanged(Player.STATE_ENDED)
        assertEquals(1, pauses)
        assertFalse(timer.isActive)

        timer.start(0)
        timer.clear()
        yield()
        assertEquals(1, pauses)
        assertFalse(timer.isActive)
    }
}
