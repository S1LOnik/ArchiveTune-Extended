/*
 * ArchiveTune (2026)
 * © Rukamori — github.com/rukamori
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package moe.rukamori.archivetune.spotify.security

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test
import java.util.concurrent.Executors

class SpotifyPlaybackPositionTest {
    @Test
    fun `service teardown detaches the callback without removing a replacement`() = runBlocking {
        val guard = SpotifyAntiFraudGuard()
        val oldService = guard.bindPlaybackPosition { 100L }
        assertEquals(100L, guard.playingPositionMs(Dispatchers.Unconfined))

        val newService = guard.bindPlaybackPosition { 200L }
        oldService.close()
        assertEquals(200L, guard.playingPositionMs(Dispatchers.Unconfined))

        newService.close()
        assertNull(guard.playingPositionMs(Dispatchers.Unconfined))
    }

    @Test
    fun `reads playback state on the player dispatcher`() = runBlocking {
        val guard = SpotifyAntiFraudGuard()
        val dispatcher = Executors.newSingleThreadExecutor { Thread(it, "test-player") }.asCoroutineDispatcher()
        dispatcher.use {
            val playerThread = withContext(dispatcher) { Thread.currentThread() }
            guard.bindPlaybackPosition {
                assertSame(playerThread, Thread.currentThread())
                300L
            }.use {
                assertEquals(300L, guard.playingPositionMs(dispatcher))
            }
        }
    }
}
