package moe.rukamori.archivetune.playback

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class OfflinePlanTest {
    private val gb = 1024L * 1024 * 1024
    private val song = CacheCandidate("a", 180, gb / 2)
    private val songs = listOf(song, song.copy(id = "b"), song.copy(id = "c"))

    @Test fun independentAndCombinedLimits() {
        assertEquals(1, planOffline(songs, 5, null).count)
        assertEquals(2, planOffline(songs, null, gb).count)
        assertEquals(1, planOffline(songs, 3, gb).count)
        assertEquals(2, planOffline(songs, 10, gb).count)
        assertEquals(360L, planOffline(songs, 6, gb).seconds)
        assertEquals(gb, planOffline(songs, 6, gb).bytes)
        assertEquals(3, planOffline(songs, null, null).count)
    }

    @Test fun codecRatesAndExplicitBitrates() {
        assertEquals(7_500_000L, estimateAudioBytes(60, "FLAC"))
        assertEquals(1_200_000L, estimateAudioBytes(60, "opus"))
        assertEquals(1_920_000L, estimateAudioBytes(60, "AAC"))
        assertEquals(2_400_000L, estimateAudioBytes(60, "MP3"))
        assertEquals(960_000L, estimateAudioBytes(60, "opus", 128000))
        assertEquals(960_000L, estimateAudioBytes(60, "AAC", 128))
    }

    @Test fun rankingAndDuplicates() {
        val inputs = songs + listOf(song.copy(id = "b", liked = true), song.copy(id = "c", queueIndex = 0),
            song.copy(id = "d", recentIndex = 0), song.copy(id = "e"))
        for (tracks in listOf(inputs, inputs.reversed())) {
            assertEquals(listOf("b", "c", "d", "a", "e"), planOffline(tracks, null, null).fetch.map { it.id })
        }
    }

    @Test fun existingCopiesWinAndPartialSpansDoNotInflateCoverage() {
        val cached = song.copy(lastTouch = 1, bytes = 100)
        val plan = planOffline(songs + cached + cached.copy(id = "b", complete = false), 6, gb)
        assertEquals(200L, plan.bytes)
        assertEquals(180L, plan.seconds)
        assertEquals(1, plan.count)
        assertTrue(plan.fetch.isEmpty())
        assertTrue(plan.evict.isEmpty())
    }

    @Test fun priorityThenLruAndProtectedOverflow() {
        val cached = songs.mapIndexed { index, it -> it.copy(lastTouch = index.toLong(), liked = index == 0) }
        assertEquals(listOf("b"), planOffline(cached, 6, null).evict)
        val protected = cached + listOf("active", "download").map { song.copy(id = it, protected = true, lastTouch = 0) }
        val plan = planOffline(protected, 0, 0)
        assertEquals(setOf("a", "b", "c"), plan.evict.toSet())
        assertEquals(gb, plan.bytes)
        assertTrue(plan.fetch.isEmpty())
    }

    @Test fun emptyTinyAndOversized() {
        assertEquals(0, planOffline(emptyList(), 60, gb).count)
        assertEquals(0, planOffline(songs, null, 1).count)
        assertEquals(0, planOffline(songs, 0, null).count)
        assertEquals("z", planOffline(songs + song.copy(id = "z", seconds = 60), 1, null).fetch.single().id)
    }
}
