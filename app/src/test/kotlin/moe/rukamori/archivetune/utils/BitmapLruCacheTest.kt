package moe.rukamori.archivetune.utils

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BitmapLruCacheTest {
    @Test
    fun evictsLeastRecentlyUsedEntriesToStayWithinByteBudget() {
        val cache = BitmapLruCache<String, Int>(10L) { it.toLong() }
        cache["a"] = 4
        cache["b"] = 4
        assertEquals(4, cache["a"])
        cache["c"] = 4

        assertEquals(4, cache["a"])
        assertNull(cache["b"])
        assertEquals(4, cache["c"])
    }

    @Test
    fun doesNotRetainSingleEntryLargerThanBudget() {
        val cache = BitmapLruCache<String, Int>(10L) { it.toLong() }
        cache["large"] = 11

        assertNull(cache["large"])
    }

    @Test
    fun replacingEntryAdjustsRetainedByteCount() {
        val cache = BitmapLruCache<String, Int>(10L) { it.toLong() }
        cache["a"] = 6
        cache["a"] = 3
        cache["b"] = 7

        assertEquals(3, cache["a"])
        assertEquals(7, cache["b"])
    }
}
