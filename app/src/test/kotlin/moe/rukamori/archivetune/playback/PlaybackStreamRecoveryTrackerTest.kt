/*
 * ArchiveTune (2026)
 * © Rukamori — github.com/rukamori
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package moe.rukamori.archivetune.playback

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaybackStreamRecoveryTrackerTest {
    @Test
    fun `repeat resets retry budget for the same media item`() {
        val tracker = PlaybackStreamRecoveryTracker()

        assertTrue(tracker.registerRetryAttempt("track_1"))
        assertFalse(tracker.registerRetryAttempt("track_1"))

        tracker.onRepeat("track_1")
        assertTrue(tracker.registerRetryAttempt("track_1"))
    }

    @Test
    fun `recovery and media transition clear prior retry state`() {
        val tracker = PlaybackStreamRecoveryTracker()

        assertTrue(tracker.registerRetryAttempt("track_1"))
        tracker.onPlaybackRecovered("track_1")
        assertTrue(tracker.registerRetryAttempt("track_1"))

        tracker.onMediaItemChanged("track_2")
        assertTrue(tracker.registerRetryAttempt("track_2"))
    }
}
