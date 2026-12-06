/*
 * ArchiveTune (2026)
 * © Rukamori — github.com/rukamori
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package moe.rukamori.archivetune.playback.fallback

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FallbackAttemptTrackerTest {
    private val tracker = FallbackAttemptTracker()
    private val firstSlot = FallbackAttemptTracker.Slot(Any(), 0, "spotify:track:synthetic-duplicate")
    private val duplicateSlot = firstSlot.copy(windowUid = Any(), index = 1)
    private val youtubeReplacement = FallbackAttemptTracker.Slot(Any(), 0, "youtube-synthetic")
    private val soundCloudReplacement = FallbackAttemptTracker.Slot(Any(), 0, "soundcloud:tracks:synthetic")

    @Test
    fun `duplicate slot starts with its own attempt history`() {
        val firstAttempt = tracker.beginAttempt(captureFailure(firstSlot))
        tracker.recordReplacement(youtubeReplacement, firstAttempt, AudioSourceKind.YOUTUBE)
        tracker.onPlaybackChanged(duplicateSlot)

        val secondAttempt = tracker.beginAttempt(captureFailure(duplicateSlot))
        assertEquals(setOf(AudioSourceKind.SPOTIFY), secondAttempt.excludedSources)
        assertEquals(setOf(duplicateSlot.mediaId), secondAttempt.excludedMediaIds)
    }

    @Test
    fun `late result cannot replace another slot with the same media ID and error`() {
        val failure = captureFailure(firstSlot)
        assertTrue(tracker.isCurrentFailure(failure, firstSlot, errorStillActive = true))
        tracker.onPlaybackChanged(duplicateSlot)

        assertFalse(tracker.isCurrentFailure(failure, duplicateSlot, errorStillActive = true))
    }

    @Test
    fun `a different window at the same index and media ID is rejected`() {
        val failure = captureFailure(firstSlot)

        assertFalse(tracker.isCurrentFailure(failure, duplicateSlot.copy(index = 0), errorStillActive = true))
        assertFalse(tracker.isCurrentFailure(failure, null, errorStillActive = true))
    }

    @Test
    fun `transition away and back invalidates a late result`() {
        val failure = captureFailure(firstSlot)
        tracker.onPlaybackChanged(duplicateSlot)
        tracker.onPlaybackChanged(firstSlot)

        assertFalse(tracker.isCurrentFailure(failure, firstSlot, errorStillActive = true))
    }

    @Test
    fun `moving a slot invalidates the search and keeps its history with the window`() {
        val attempt = tracker.beginAttempt(captureFailure(firstSlot))
        tracker.recordReplacement(youtubeReplacement, attempt, AudioSourceKind.YOUTUBE)
        val pending = captureFailure(youtubeReplacement)
        val moved = youtubeReplacement.copy(index = 1)
        tracker.onPlaybackChanged(moved)

        assertFalse(tracker.isCurrentFailure(pending, moved, errorStillActive = true))
        val next = tracker.beginAttempt(captureFailure(moved))
        assertEquals(setOf(AudioSourceKind.SPOTIFY, AudioSourceKind.YOUTUBE), next.excludedSources)
    }

    @Test
    fun `playlist edit or seek invalidates the search even if the current slot stays put`() {
        val failure = captureFailure(firstSlot)
        tracker.onPlaybackChanged(firstSlot)

        assertFalse(tracker.isCurrentFailure(failure, firstSlot, errorStillActive = true))
    }

    @Test
    fun `cleared or newer error invalidates the search in the same slot`() {
        val previous = captureFailure(firstSlot)
        assertFalse(tracker.isCurrentFailure(previous, firstSlot, errorStillActive = false))

        val latest = captureFailure(firstSlot)
        assertFalse(tracker.isCurrentFailure(previous, firstSlot, errorStillActive = true))
        assertTrue(tracker.isCurrentFailure(latest, firstSlot, errorStillActive = true))
    }

    @Test
    fun `replacement in the same slot exhausts sources even across playlist callbacks`() {
        val first = tracker.beginAttempt(captureFailure(firstSlot))
        assertEquals(
            listOf(AudioSourceKind.YOUTUBE, AudioSourceKind.SOUNDCLOUD),
            UniversalFallbackMatrix.fallbackSources(AudioSourceKind.SPOTIFY, true, first.excludedSources),
        )

        // Replace may temporarily select an adjacent window. The subsequent seek selects the replacement.
        tracker.onPlaybackChanged(duplicateSlot)
        tracker.onPlaybackChanged(youtubeReplacement)
        tracker.recordReplacement(youtubeReplacement, first, AudioSourceKind.YOUTUBE)
        val second = tracker.beginAttempt(captureFailure(youtubeReplacement))
        assertEquals(
            listOf(AudioSourceKind.SOUNDCLOUD),
            UniversalFallbackMatrix.fallbackSources(AudioSourceKind.YOUTUBE, true, second.excludedSources),
        )

        tracker.onPlaybackChanged(soundCloudReplacement)
        tracker.recordReplacement(soundCloudReplacement, second, AudioSourceKind.SOUNDCLOUD)
        val third = tracker.beginAttempt(captureFailure(soundCloudReplacement))
        assertTrue(UniversalFallbackMatrix.fallbackSources(AudioSourceKind.SOUNDCLOUD, true, third.excludedSources).isEmpty())
        assertEquals(
            setOf(firstSlot.mediaId, youtubeReplacement.mediaId, soundCloudReplacement.mediaId),
            third.excludedMediaIds,
        )
    }

    private fun captureFailure(slot: FallbackAttemptTracker.Slot): FallbackAttemptTracker.Failure =
        checkNotNull(tracker.captureFailure(slot))
}
