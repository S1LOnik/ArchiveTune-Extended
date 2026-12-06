/*
 * ArchiveTune (2026)
 * © Rukamori — github.com/rukamori
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package moe.rukamori.archivetune.spotify.datasource

import java.util.concurrent.atomic.AtomicBoolean

/** Keeps an LRU of seekable streams, with exclusive ownership of each stream's read position. */
internal class SpotifyStreamCache<K, V>(
    private val maxEntries: Int,
    private val isClosed: (V) -> Boolean,
    private val closeStream: (V) -> Unit,
) {
    private class Entry<K, V>(val key: K, val stream: V, var leased: Boolean) {
        var retired = false
    }

    class Lease<V>(val stream: V, private val release: (Boolean) -> Unit) : AutoCloseable {
        private val released = AtomicBoolean()

        fun discard() = finish(discard = true)

        fun read(readStream: (V) -> Int): Int =
            try {
                readStream(stream)
            } catch (error: Exception) {
                discard()
                throw error
            }

        override fun close() = finish(discard = false)

        private fun finish(discard: Boolean) {
            if (released.compareAndSet(false, true)) release(discard)
        }
    }

    private val entries = LinkedHashMap<K, Entry<K, V>>(maxEntries, 0.75f, true)
    private var generation = 0L

    @Synchronized
    fun generation(): Long = generation

    @Synchronized
    fun acquire(key: K): Lease<V>? {
        val entry = entries[key] ?: return null
        if (entry.leased || isClosed(entry.stream)) return null
        entry.leased = true
        return lease(entry)
    }

    @Synchronized
    fun insert(key: K, stream: V, expectedGeneration: Long): Lease<V> {
        val entry = Entry(key, stream, leased = true)
        if (expectedGeneration == generation) {
            entries.put(key, entry)?.let(::retire)
            if (entries.size > maxEntries) {
                val eldest = entries.entries.iterator().next().value
                entries.remove(eldest.key)
                retire(eldest)
            }
        } else {
            // An in-flight open can finish after the cache is cleared.
            retire(entry)
        }
        return lease(entry)
    }

    @Synchronized
    fun clear() {
        generation++
        entries.values.forEach(::retire)
        entries.clear()
    }

    @Synchronized
    fun removeMatching(predicate: (K) -> Boolean) {
        val iterator = entries.entries.iterator()
        while (iterator.hasNext()) {
            val (key, entry) = iterator.next()
            if (predicate(key)) {
                iterator.remove()
                retire(entry)
            }
        }
    }

    private fun lease(entry: Entry<K, V>): Lease<V> =
        Lease(entry.stream) { discard ->
            synchronized(this) {
                entry.leased = false
                if (discard && entries.remove(entry.key, entry)) entry.retired = true
                if (entry.retired) closeStream(entry.stream)
            }
        }

    private fun retire(entry: Entry<K, V>) {
        entry.retired = true
        if (!entry.leased) closeStream(entry.stream)
    }
}
