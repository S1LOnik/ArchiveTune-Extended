/*
 * ArchiveTune (2026)
 * © Rukamori — github.com/rukamori
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package moe.rukamori.archivetune.spotify.datasource

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Test
import java.io.InterruptedIOException

class LibrespotReaderLeaseTest {
    private class Stream {
        var closes = 0
    }

    private val cache = SpotifyStreamCache<String, Stream>(
        maxEntries = 2,
        isClosed = { it.closes > 0 },
        closeStream = { it.closes++ },
    )

    @Test
    fun `eviction stays bounded with a leased eldest entry`() {
        val first = Stream()
        val firstReader = cache.insert("first", first, cache.generation())
        cache.insert("second", Stream(), cache.generation()).close()
        cache.insert("third", Stream(), cache.generation()).close()

        assertEquals(0, first.closes)
        assertNotNull(cache.acquire("second")?.also { it.close() })
        assertNotNull(cache.acquire("third")?.also { it.close() })

        firstReader.close()
        firstReader.close()
        assertEquals(1, first.closes)
        assertNull(cache.acquire("first"))
    }

    @Test
    fun `failed open or read discards only the stream used by that reader`() {
        val first = Stream()
        val firstReader = cache.insert("track", first, cache.generation())
        assertNull(cache.acquire("track"))

        val replacement = Stream()
        cache.insert("track", replacement, cache.generation()).close()
        firstReader.discard()
        firstReader.close()
        assertEquals(1, first.closes)
        assertEquals(0, replacement.closes)

        val replacementReader = checkNotNull(cache.acquire("track"))
        replacementReader.discard()
        replacementReader.close()
        assertEquals(1, replacement.closes)
        assertNull(cache.acquire("track"))
    }

    @Test
    fun `a load started before clearing can finish without repopulating the cache`() {
        val generation = cache.generation()
        val active = Stream()
        val activeReader = cache.insert("active", active, generation)

        cache.clear()
        val stale = Stream()
        val staleReader = cache.insert("stale", stale, generation)

        assertNull(cache.acquire("active"))
        assertNull(cache.acquire("stale"))
        assertEquals(0, active.closes)
        assertEquals(0, stale.closes)

        activeReader.close()
        staleReader.close()
        assertEquals(1, active.closes)
        assertEquals(1, stale.closes)
    }

    @Test
    fun `track invalidation retires its active reader and keeps unrelated streams`() {
        val active = Stream()
        val reader = cache.insert("track", active, cache.generation())
        val unrelated = Stream()
        cache.insert("other", unrelated, cache.generation()).close()

        cache.removeMatching { it == "track" }

        assertNull(cache.acquire("track"))
        assertEquals(0, active.closes)
        assertNotNull(cache.acquire("other")?.also { it.close() })
        assertEquals(0, unrelated.closes)

        reader.close()
        assertEquals(1, active.closes)
    }

    @Test
    fun `interrupted chunk read reports the IO failure and discards the stream`() {
        val stream = Stream()
        val reader = cache.insert("track", stream, cache.generation())
        val interrupted = InterruptedIOException("Read cancelled")

        val thrown = assertThrows(InterruptedIOException::class.java) {
            reader.read { throw interrupted }
        }

        assertSame(interrupted, thrown)
        assertEquals(1, stream.closes)
        assertNull(cache.acquire("track"))
    }
}
