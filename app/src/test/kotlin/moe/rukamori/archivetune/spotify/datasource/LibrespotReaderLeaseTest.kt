/*
 * ArchiveTune (2026)
 * © Rukamori — github.com/rukamori
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package moe.rukamori.archivetune.spotify.datasource

import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.concurrent.atomic.AtomicInteger

class LibrespotReaderLeaseTest {
    @Test
    fun `failed open cleanup releases reader lease even when close is repeated`() {
        val activeReaders = AtomicInteger(1)
        val lease = LibrespotDataSource.createReaderLease { activeReaders.decrementAndGet() }

        // open() may fail after taking the stream lease but before marking itself opened.
        lease.close()
        lease.close()

        assertEquals(0, activeReaders.get())
    }

    @Test
    fun `failed seek after acquire releases reader lease`() {
        val activeReaders = AtomicInteger(1)
        val lease = LibrespotDataSource.createReaderLease { activeReaders.decrementAndGet() }

        try {
            throw IllegalStateException("synthetic seek failure")
        } catch (_: IllegalStateException) {
            lease.close()
        }

        assertEquals(0, activeReaders.get())
    }
}
