package moe.rukamori.archivetune.playback.automix

import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import moe.rukamori.archivetune.db.entities.SmartDjAnalysisEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SmartDjCacheTest {
    @Test
    fun coverageUsesDistinctLikesAndOnlyRestorableLocalRows() = runBlocking {
        val analysis = AutoMixAnalysis(
            10000, 120.0, 500.0, 0.9, 0.0, 0, 1000, 9000, 10000,
            mixInCandidatesMs = emptyList(), mixOutCandidatesMs = emptyList(),
            energyCurve = listOf(0.5f), vocalActivity = emptyList(),
        )
        val payload = Json.encodeToString(AutoMixAnalysis.serializer(), analysis)
        val rows = listOf(
            SmartDjAnalysisEntity("ok", "current", payload),
            SmartDjAnalysisEntity("changed", "old", payload),
            SmartDjAnalysisEntity("evicted", "current", payload),
            SmartDjAnalysisEntity("bad", "current", "{"),
            SmartDjAnalysisEntity("empty", "current", null),
        )
        val likes = rows.map { it.trackId } + listOf("ok", " ") + (1..40).map { it.toString() }
        val pages = mutableListOf<Int>()
        val coverage = smartDjCoverage(likes, { ids ->
            pages += ids.size
            rows.filter { it.trackId in ids }
        }) { if (it == "evicted") null else "current" }
        assertEquals(listOf(32, 13), pages)
        assertEquals(SmartDjCacheCoverage(45, 1, 4, 40), coverage)
        assertEquals(SmartDjCacheCoverage(0, 0, 0, 0), smartDjCoverage(emptyList(), { error("read") }) { null })
    }

    @Test
    fun onlyLocalStaleAndMissingTracksEnterTheQueue() = runBlocking {
        val pending = mutableListOf<String>()
        val coverage = smartDjCoverage(
            listOf("evicted", "stale", "offline", "missing", "stale"),
            load = { listOf(SmartDjAnalysisEntity("evicted", "old", null), SmartDjAnalysisEntity("stale", "old", null)) },
            onPending = { pending += it },
        ) { if (it == "evicted" || it == "offline") null else "current" }
        assertEquals(SmartDjCacheCoverage(4, 0, 2, 2), coverage)
        assertEquals(listOf("stale", "missing"), pending)
    }

    @Test
    fun capsWorkAndSkipsPausedConditions() {
        val idle = SmartDjConditions(false, false, false, false, true)
        val ids = listOf(" ", "a", "a", "b") + (1..50).map { it.toString() }
        assertEquals(listOf("a", "b"), smartDjBatch(ids, idle, 2))
        assertEquals(8, smartDjBatch(ids, idle, Int.MAX_VALUE).size)
        assertTrue(smartDjBatch(ids, idle, -1).isEmpty())
        for (paused in listOf(
            idle.copy(playing = true), idle.copy(low = true), idle.copy(saver = true),
            idle.copy(foreground = false), idle.copy(charging = true, deviceIdle = true),
        )) assertTrue(smartDjBatch(ids, paused).isEmpty())
    }
}
