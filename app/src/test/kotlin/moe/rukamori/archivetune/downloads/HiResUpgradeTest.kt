package moe.rukamori.archivetune.downloads

import kotlinx.coroutines.runBlocking
import moe.rukamori.archivetune.acoustics.CoreAuditReport
import moe.rukamori.archivetune.db.entities.TrackAuditEntity
import moe.rukamori.archivetune.metadata.AntiRemixSwapGuard.Recording
import org.junit.Assert.*
import org.junit.Test
import java.nio.file.Files

class HiResUpgradeTest {
    private val song = Recording("Northern Lights", "Example", 180000)
    private val old = TrackAuditEntity("id", codec = "FLAC", sampleRate = 44100, bitDepth = 16, verdict = "SUSPECTED_FAKE")
    private val candidate = CoreAuditReport("TRUE_LOSSLESS", 0f, 0f, 0f, 0.0, 96000, 24, 2000, "FLAC", "FLAC", true, 1f, "", "")

    @Test fun exactRecordingAndNativePassRequired() {
        assertTrue(improves(old, candidate, song, song))
        assertFalse(improves(old, candidate, song, song.copy(title = "Northern Lights (Remix)")))
        assertFalse(improves(old, candidate, song, song.copy(durationMs = 190000)))
        assertFalse(improves(old, candidate.copy(isTrueLossless = false), song, song))
        assertFalse(improves(old, candidate.copy(verdict = "SUSPECTED_FAKE"), song, song))
    }

    @Test fun refusesSidegradesAndRegressions() {
        val real = old.copy(verdict = "TRUE_LOSSLESS", isDowngraded = true, bitDepth = 24, sampleRate = 96000)
        assertFalse(improves(real, candidate, song, song))
        assertFalse(improves(real, candidate.copy(sampleRate = 48000), song, song))
        assertFalse(improves(old, candidate.copy(bitDepth = 16), song, song))
        assertTrue(improves(real, candidate.copy(sampleRate = 192000), song, song))
    }

    @Test fun atomicSwapKeepsOpenReadersAndRollsBackOnCacheFailure() = runBlocking {
        val dir = Files.createTempDirectory("publish").toFile()
        try {
            val current = dir.resolve("track").apply { writeText("original") }
            val temp = dir.resolve("temp").apply { writeText("replacement") }
            current.inputStream().use { reader ->
                atomicPublish(temp, current) { assertEquals("replacement", current.readText()) }
                assertEquals("original", reader.readBytes().decodeToString())
            }
            temp.writeText("broken")
            val result = runCatching { atomicPublish(temp, current) { error("Room failure") } }
            assertTrue(result.isFailure)
            assertEquals("replacement", current.readText())
            assertEquals(listOf("track"), dir.list()!!.toList())
        } finally {
            dir.deleteRecursively()
        }
    }
}
