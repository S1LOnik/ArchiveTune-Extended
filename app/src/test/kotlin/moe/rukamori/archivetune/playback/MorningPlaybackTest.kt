package moe.rukamori.archivetune.playback

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MorningPlaybackTest {
    @Test
    fun replacingQueueLetsNewPageLoadBeforeOldResponseArrives() = runBlocking {
        val startup = QueueStartup()
        val oldResponse = CompletableDeferred<String>()
        val visible = mutableListOf<String>()
        startup.loadNextPage(this) { visible.add(oldResponse.await()) }
        yield()
        startup.launch(this) { visible.add("B") }.join()
        startup.loadNextPage(this) { visible.add("B2") }
        yield()
        oldResponse.complete("A2")
        yield()
        assertEquals("Stale page must neither replace nor block the new queue", listOf("B", "B2"), visible)
    }

    @Test
    fun staleRecoveryAfterSkipCannotUnlockRetryLoopOnRepeat() {
        val tracker = PlaybackStreamRecoveryTracker()
        assertTrue(tracker.registerRetryAttempt("A"))
        tracker.onMediaItemChanged("B")
        assertTrue(tracker.registerRetryAttempt("B"))
        tracker.onPlaybackRecovered("A")
        tracker.onRepeat("A")
        assertFalse("Late A events must not unlock an infinite B retry loop", tracker.registerRetryAttempt("B"))
        tracker.onRepeat("B")
        assertTrue("A new play of B needs its own recovery attempt", tracker.registerRetryAttempt("B"))
    }

    @Test
    fun boundedSeekAtCacheTail() {
        for (size in listOf(1L, 4097L, Int.MAX_VALUE + 2048L)) {
            assertEquals(1L, resolveStreamChunkLength(4096, size - 1, size, 8192, "Audio/MP4; codecs=aac"))
            assertNull(resolveStreamChunkLength(4096, size, size, 8192))
            assertNull(resolveStreamChunkLength(-1, size - 1, size, 8192, "Audio/MP4; codecs=aac"))
        }
    }
}
