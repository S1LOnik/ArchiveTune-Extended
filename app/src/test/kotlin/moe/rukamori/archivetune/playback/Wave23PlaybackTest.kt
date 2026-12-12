package moe.rukamori.archivetune.playback

import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlinx.serialization.json.Json
import moe.rukamori.archivetune.audiosource.ReplayGainTagParser
import moe.rukamori.archivetune.audiosource.ReplayGainTagParser.ReplayGain
import moe.rukamori.archivetune.connect.ConnectCapabilities
import moe.rukamori.archivetune.connect.WsHandoffMessage
import moe.rukamori.archivetune.constants.ReplayGainMode.*
import org.junit.Assert.*
import org.junit.Test

class Wave23PlaybackTest {
    private val tags = ReplayGain(6.0, -3.0, 1.0, 0.9)

    @Test fun truePeakLimitsPositiveTrackGain() {
        assertEquals(0.891251f, normalizationGain(TRACK, tags, null, null, false), 0.00001f)
        assertEquals(0.794328f, normalizationGain(TRACK, tags, null, 1.0, false), 0.00001f)
    }

    @Test fun lufsFallbackAndBitPerfect() {
        val missing = ReplayGain(null, null)
        assertEquals(1.995262f, normalizationGain(TRACK, missing, -24.0, -9.0, false), 0.00001f)
        assertEquals(1f, normalizationGain(TRACK, missing, Double.NaN, -9.0, false))
        assertEquals(1f, normalizationGain(TRACK, tags, -24.0, -9.0, true))
        assertEquals(1f, normalizationGain(OFF, tags, -24.0, -9.0, false))
    }

    @Test fun albumDynamicsUseOneGain() {
        val first = normalizationGain(ALBUM, tags, -10.0, -1.0, false)
        val second = normalizationGain(ALBUM, tags.copy(trackDb = -17.0), -25.0, -10.0, false)
        assertEquals(0.707946f, first, 0.00001f)
        assertEquals(first, second)
        assertEquals(1f, normalizationGain(ALBUM, tags.copy(albumDb = null), -10.0, 0.0, false))
    }

    @Test fun flacTagsIncludeAlbumPeakAndR128() {
        val fields = listOf("R128_TRACK_GAIN=-256", "R128_ALBUM_GAIN=-512",
            "REPLAYGAIN_TRACK_PEAK=0.8", "REPLAYGAIN_ALBUM_PEAK=0.92")
        val block = ByteBuffer.allocate(512).order(ByteOrder.LITTLE_ENDIAN).putInt(0).putInt(fields.size)
        fields.forEach { block.putInt(it.length).put(it.toByteArray()) }
        val bytes = "fLaC".toByteArray() + byteArrayOf(0x84.toByte(), 0, 0, block.position().toByte()) +
            block.array().copyOf(block.position())
        assertEquals(ReplayGain(4.0, 3.0, 0.8, 0.92), ReplayGainTagParser.parseBytes(bytes))
    }

    @Test fun albumIdsOverrideAmbiguousTitles() {
        assertTrue(sameAlbum("a", "a", null, null, null, null))
        assertFalse(sameAlbum("a", "b", "Live", "Live", "Band", "Band"))
        assertTrue(sameAlbum(null, null, "Live", "Live", "Band", "Band"))
        assertFalse(sameAlbum(null, null, "Live", "Live", null, null))
    }

    @Test fun splitPcmPreservesSamplesAndPositions() {
        val bytes = ByteArray(4096) { it.toByte() }
        val parts = bytes.toList().chunked(1024).map { ByteBuffer.wrap(it.toByteArray()) }
        parts.forEach { scalePcm(it, false, 1f, channels = 2) }
        assertEquals(4096, parts.sumOf { it.remaining() })
        assertArrayEquals(bytes, parts.flatMap { it.array().toList() }.toByteArray())
    }

    @Test fun stereoFadeIsIndependentOfBufferBoundaries() {
        fun render(start: Int, count: Int): ByteArray {
            val b = ByteBuffer.allocate(count * 8)
            repeat(count * 2) { b.putFloat(1f) }
            b.flip()
            scalePcm(b, true, 1f, PcmFade(0, 10, true), start * 1000000L / 48000, 48000, 2)
            return b.array()
        }
        val output = render(0, 481)
        assertArrayEquals(output, render(0, 173) + render(173, 308))
        val b = ByteBuffer.wrap(output)
        assertEquals(0f, b.getFloat(0))
        assertEquals(0.707107f, b.getFloat(240 * 8), 0.00001f)
        assertEquals(b.getFloat(240 * 8), b.getFloat(240 * 8 + 4))
        assertEquals(1f, b.getFloat(480 * 8))
    }

    @Test fun equalPowerAndMonotoneClock() {
        val clock = FadeClock(100, 200, 44100)
        assertEquals(0f, clock.progress(99))
        assertEquals(0.5f, clock.progress(150))
        assertEquals(0.5f, clock.progress(120))
        assertEquals(1f, clock.progress(300))
        val a = PcmFade(0, 100, true)
        val b = PcmFade(0, 100, false)
        for (frame in 0L..4410L) {
            val x = a.gain(frame, 44100)
            val y = b.gain(frame, 44100)
            assertEquals(1f, x*x + y*y, 0.000001f)
        }
    }

    private val request = WsHandoffMessage("id", "from", "to", "prepare", 100, 500)
    @Test fun oldPeersAndTransactionWireFormat() {
        assertFalse(Json.decodeFromString<ConnectCapabilities>("{}").transactionalHandoff)
        val json = Json { encodeDefaults = true }
        val encoded = json.encodeToString(WsHandoffMessage.serializer(), request)
        assertTrue(encoded.contains("\"transferId\":\"id\""))
        assertEquals(request, json.decodeFromString<WsHandoffMessage>(encoded))
    }

    @Test fun leaseRejectsMisroutingAndReplay() {
        assertNull(HandoffLease.accept(request, "third", 0))
        assertNull(HandoffLease.accept(request.copy(expiresAtMs = 10001), "from", 0))
        assertNull(HandoffLease.accept(request, "from", 100))
        val lease = HandoffLease.accept(request, "to", 0)!!
        assertFalse(lease.matches(request.copy(transferId = "late")))
        assertFalse(lease.matches(request.copy(startAtMs = 110)))
        assertFalse(lease.advance("commit", 1))
        assertTrue(lease.advance("ready", 2))
        assertFalse(lease.advance("ready", 3))
        assertTrue(lease.advance("commit", 4))
        assertFalse(lease.advance("started", 99))
        assertTrue(lease.advance("started", 100))
        assertFalse(lease.advance("started", 101))
    }

    @Test fun disconnectRestoresOnlyOnceAndHonorsUserPause() {
        fun switched(device: String): HandoffLease {
            val lease = HandoffLease.accept(request, device, 0)!!
            lease.advance("ready", 2)
            lease.advance("commit", 3)
            lease.saveSourcePosition(123)
            return lease
        }
        val source = switched("from")
        assertEquals(123L, source.rollback())
        assertNull(source.rollback())
        assertFalse(source.advance("started", 150))
        assertNull(switched("from").rollback(userPaused = true))
        assertNull(switched("to").rollback())
        assertNull(HandoffLease.accept(request, "from", 0)!!.rollback())
        val confirmed = switched("from")
        confirmed.advance("started", 150)
        assertNull(confirmed.rollback())
    }

    @Test fun lostStartedExpiresWithoutLateConfirmation() {
        val lease = HandoffLease.accept(request, "from", 0)!!
        assertTrue(lease.advance("ready", 2))
        assertTrue(lease.advance("commit", 3))
        assertFalse(lease.expired(499))
        assertTrue(lease.expired(500))
        assertFalse(lease.advance("started", 501))
    }

    private val track = TripTrack("soundcloud:123", "HIGH", 60000, 500)
    private val pack = TripPack(1, 1, 500, listOf(TripDecision(track, "download")))
    @Test fun copiesAreIsolatedByKindQualityAndSize() {
        assertEquals(track.id, packSource(track.key(true)))
        assertEquals(track.id, packSource(track.key(false)))
        assertEquals(track.id, packSource(track.id))
        assertNotEquals(track.key(false), track.key(true))
        assertNotEquals(track.key(true), track.copy(bytes = 501).key(true))
        assertNotEquals(track.key(true), track.copy(quality = "LOW").key(true))
    }

    @Test fun storageReservationAvoidsOverflow() {
        assertTrue(canQueuePack(500, 700, 200))
        assertFalse(canQueuePack(501, 700, 200))
        assertFalse(canQueuePack(1, Long.MAX_VALUE, Long.MAX_VALUE))
        assertFalse(canQueuePack(-1, 700, 0))
    }

    @Test fun invalidPlansFailBeforeQueueChanges() {
        for (invalid in listOf(pack.copy(version = 2), pack.copy(byteCap = 499), pack.copy(targetMinutes = 0),
            pack.copy(decisions = pack.decisions + pack.decisions, byteCap = 1000, targetMinutes = 2))) {
            assertTrue(runCatching { invalid.selected("HIGH") }.isFailure)
        }
        assertTrue(runCatching { pack.selected("LOW") }.isFailure)
    }

    @Test fun coreReasonsAndOrderAreRespected() {
        val decisions = listOf("download", "reuse", "byte_cap", "pending", "filtered").map {
            TripDecision(track.copy(id = it), it)
        }
        assertEquals(listOf("download", "reuse", "pending"),
            TripPack(1, 3, 1500, decisions).selected("high").map { it.id })
    }
}
