package moe.rukamori.archivetune.stats

import java.time.LocalDateTime
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Test

class WrappedTest {
    @Test fun aggregatesByLocalListeningTimeAcrossYearBoundary() {
        val first = WrappedPlay("a", "One", LocalDateTime.parse("2023-12-31T23:59"), 1000, "Artist")
        val second = WrappedPlay("b", "Two", first.timestamp.plusMinutes(1), 3000, "Guest")
        val stats = aggregate(listOf(first, first, second))
        assertEquals(5000L, stats.totalMs)
        assertEquals(2000L, stats.hours[23])
        assertEquals(3000L, stats.hours[0])
        assertEquals(3000L, stats.weekdays[0])
        assertEquals(2000L, stats.weekdays[6])
        assertEquals(2000L, stats.months[11])
        assertEquals(3000L, stats.months[0])
        assertEquals(listOf("Two", "One"), stats.tracks)
        assertEquals(listOf("Guest", "Artist"), stats.artists)
    }

    @Test fun jsonRoundTripPreservesLegacyAndSyncedEvents() {
        val play = HistoryPlay("a", "2026-03-04T20:01:02.123", 4321, "uuid", "device", 1234567)
        val backup = HistoryBackup(1, mapOf("a" to HistoryTrack("夜", 120, mapOf("b" to "Artist"))),
            listOf(play, play.copy(uuid = null, device = null)))
        val restored = Json.decodeFromString<HistoryBackup>(Json.encodeToString(backup))
        assertEquals(backup, restored)
        assertEquals(play.event(), restored.plays.first().event())
    }
}
