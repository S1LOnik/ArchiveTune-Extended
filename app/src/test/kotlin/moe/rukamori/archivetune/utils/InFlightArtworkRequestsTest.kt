/*
 * ArchiveTune (2026)
 * © Rukamori — github.com/rukamori
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package moe.rukamori.archivetune.utils

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.coroutines.EmptyCoroutineContext

class InFlightArtworkRequestsTest {
    @Test
    fun `cancelling one caller keeps a shared fetch alive until the last caller leaves`() = runBlocking {
        val requests = InFlightArtworkRequests<String, String>(this, EmptyCoroutineContext)
        val fetchStarted = CompletableDeferred<Unit>()
        val fetchFinished = CompletableDeferred<Unit>()
        val networkResponse = CompletableDeferred<String>()

        val first = async {
            requests.load("artwork") {
                fetchStarted.complete(Unit)
                try {
                    networkResponse.await()
                } finally {
                    fetchFinished.complete(Unit)
                }
            }
        }
        fetchStarted.await()

        val second = async(start = CoroutineStart.UNDISPATCHED) {
            requests.load("artwork") { error("The existing request should be shared") }
        }
        first.cancelAndJoin()
        assertFalse(fetchFinished.isCompleted)
        assertFalse(second.isCompleted)

        second.cancelAndJoin()
        withTimeout(1_000) { fetchFinished.await() }
        assertTrue(second.isCancelled)
        assertEquals("fresh", requests.load("artwork") { "fresh" })
    }

    @Test
    fun `shared fetch delivers its result to a caller after another caller cancels`() = runBlocking {
        val requests = InFlightArtworkRequests<String, String>(this, EmptyCoroutineContext)
        val fetchStarted = CompletableDeferred<Unit>()
        val networkResponse = CompletableDeferred<String>()

        val first = async {
            requests.load("artwork") {
                fetchStarted.complete(Unit)
                networkResponse.await()
            }
        }
        fetchStarted.await()
        val second = async(start = CoroutineStart.UNDISPATCHED) {
            requests.load("artwork") { error("The existing request should be shared") }
        }

        first.cancelAndJoin()
        networkResponse.complete("bitmap")
        assertEquals("bitmap", second.await())
    }
}
