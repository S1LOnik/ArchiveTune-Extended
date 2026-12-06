/*
 * ArchiveTune (2026)
 * © Rukamori — github.com/rukamori
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package moe.rukamori.archivetune.playback

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class QueueStartupTest {
    @Test
    fun `slow restore cannot replace a newer playback request`() = runBlocking {
        val startup = QueueStartup()
        val restoreStarted = CompletableDeferred<Unit>()
        val finishRestore = CompletableDeferred<Unit>()
        var queue = ""
        val restore = startup.launch(this) {
            withContext(NonCancellable + Dispatchers.Default) {
                restoreStarted.complete(Unit)
                finishRestore.await()
            }
            queue = "restored queue"
        }

        restoreStarted.await()
        startup.launch(this) { queue = "selected queue" }.join()
        finishRestore.complete(Unit)
        restore.join()

        assertTrue(restore.isCancelled)
        assertEquals("selected queue", queue)
    }

    @Test
    fun `clearing playback cancels pending initial queue load`() = runBlocking {
        val startup = QueueStartup()
        val loading = CompletableDeferred<Unit>()
        val result = CompletableDeferred<Unit>()
        var applied = false
        val job = startup.launch(this) {
            loading.complete(Unit)
            result.await()
            applied = true
        }

        loading.await()
        startup.cancel()
        result.complete(Unit)
        job.join()

        assertTrue(job.isCancelled)
        assertEquals(false, applied)
    }

    @Test
    fun `rapid transitions share one page load and replacing the queue cancels it`() = runBlocking {
        val startup = QueueStartup()
        val loading = CompletableDeferred<Unit>()
        val response = CompletableDeferred<Unit>()
        var appended = false
        var duplicateStarted = false
        startup.loadNextPage(this) {
            loading.complete(Unit)
            response.await()
            appended = true
        }
        loading.await()

        startup.loadNextPage(this) { duplicateStarted = true }
        yield()
        assertEquals(false, duplicateStarted)

        startup.launch(this) {}.join()
        response.complete(Unit)
        yield()
        assertEquals(false, appended)
    }
}
