package moe.rukamori.archivetune.metadata

import moe.rukamori.archivetune.db.entities.FormatEntity
import moe.rukamori.archivetune.db.entities.isLossless
import moe.rukamori.archivetune.db.entities.resolvedCodecLabel
import moe.rukamori.archivetune.db.entities.sourceLabel
import moe.rukamori.archivetune.qobuz.QobuzAudioProvider
import moe.rukamori.archivetune.tidal.TidalAudioProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ExactIsrcLosslessRoutingTest {
    private val qobuzQuery =
        QobuzAudioProvider.Query(
            mediaId = "sp-track-1",
            title = "Midnight City",
            artists = listOf("M83"),
            album = "Hurry Up, We're Dreaming",
            durationMs = 243_000L,
            isrc = "FR-50W-11-00210",
            exactIsrcOnly = true,
        )

    @Test
    fun `qobuz exact isrc rejects missing or mismatched isrc and enforces remix and duration guards`() {
        val wrongIsrc =
            QobuzAudioProvider.CandidateTrack(
                id = "1",
                title = "Midnight City",
                artist = "M83",
                durationMs = 243_000L,
                isrc = "FR50W1199999",
            )
        val exactIsrcRemix =
            QobuzAudioProvider.CandidateTrack(
                id = "2",
                title = "Midnight City (Nightcore Remix)",
                artist = "M83",
                durationMs = 243_000L,
                isrc = "FR50W1100210",
            )
        val exactIsrcOutOfWindow =
            QobuzAudioProvider.CandidateTrack(
                id = "3",
                title = "Midnight City",
                artist = "M83",
                durationMs = 246_000L,
                isrc = "FR50W1100210",
            )
        val exactIsrcWithinBoundary =
            QobuzAudioProvider.CandidateTrack(
                id = "4",
                title = "Midnight City",
                artist = "M83",
                durationMs = 245_000L,
                isrc = "fr50w1100210",
            )

        assertNull(
            QobuzAudioProvider.selectCandidate(
                listOf(wrongIsrc, exactIsrcRemix, exactIsrcOutOfWindow),
                qobuzQuery,
            ),
        )
        assertEquals(
            "4",
            QobuzAudioProvider.selectCandidate(
                listOf(wrongIsrc, exactIsrcRemix, exactIsrcOutOfWindow, exactIsrcWithinBoundary),
                qobuzQuery,
            )?.id,
        )
        assertNull(
            QobuzAudioProvider.selectCandidate(
                listOf(exactIsrcWithinBoundary),
                qobuzQuery.copy(isrc = null),
            ),
        )
    }

    @Test
    fun `qobuz cache key isolates exact isrc mode and normalizes isrc`() {
        val normalizedKey = with(QobuzAudioProvider) { qobuzQuery.cacheKey() }
        val compactIsrcKey = with(QobuzAudioProvider) { qobuzQuery.copy(isrc = "FR50W1100210").cacheKey() }
        val nonExactKey = with(QobuzAudioProvider) { qobuzQuery.copy(exactIsrcOnly = false).cacheKey() }

        assertEquals(normalizedKey, compactIsrcKey)
        assertNotEquals(normalizedKey, nonExactKey)
    }

    @Test
    fun `tidal exact isrc enforces version tokens and 2 second inclusive window even on exact isrc`() {
        val query =
            TidalAudioProvider.Query(
                mediaId = "sp-track-1",
                title = "Midnight City",
                artists = listOf("M83"),
                album = "Hurry Up, We're Dreaming",
                durationMs = 243_000L,
                isrc = "FR50W1100210",
                exactIsrcOnly = true,
            )

        assertFalse(
            TidalAudioProvider.acceptsCandidate(
                query = query,
                title = "Midnight City",
                artists = listOf("M83"),
                durationMs = 243_000L,
                isrc = "FR50W1100999",
                exactIsrcOnly = true,
            ),
        )
        assertFalse(
            TidalAudioProvider.acceptsCandidate(
                query = query,
                title = "Midnight City (Slowed + Reverb)",
                artists = listOf("M83"),
                durationMs = 243_000L,
                isrc = "FR50W1100210",
                exactIsrcOnly = true,
            ),
        )
        assertFalse(
            TidalAudioProvider.acceptsCandidate(
                query = query,
                title = "Midnight City",
                artists = listOf("M83"),
                durationMs = 245_001L,
                isrc = "FR50W1100210",
                exactIsrcOnly = true,
            ),
        )
        assertTrue(
            TidalAudioProvider.acceptsCandidate(
                query = query,
                title = "Midnight City",
                artists = listOf("M83"),
                durationMs = 245_000L,
                isrc = "fr-50w-11-00210",
                exactIsrcOnly = true,
            ),
        )
    }

    @Test
    fun `format entity reports honest source codec and lossless badge state`() {
        val unknownFormat =
            FormatEntity(
                id = "t1",
                itag = 0,
                mimeType = "application/octet-stream",
                codecs = "",
                bitrate = 0,
                sampleRate = null,
                contentLength = 0L,
                loudnessDb = null,
                playbackUrl = null,
                sourceProvider = null,
            )
        assertNull(unknownFormat.sourceLabel())
        assertNull(unknownFormat.resolvedCodecLabel())
        assertFalse(unknownFormat.isLossless())

        val qobuzFlac =
            unknownFormat.copy(
                mimeType = "audio/flac",
                codecs = "flac",
                bitrate = 921_000,
                sampleRate = 44_100,
                sourceProvider = "QOBUZ",
            )
        assertEquals("Qobuz", qobuzFlac.sourceLabel())
        assertEquals("FLAC", qobuzFlac.resolvedCodecLabel())
        assertTrue(qobuzFlac.isLossless())

        val tidalLossless = qobuzFlac.copy(sourceProvider = "TIDAL")
        assertEquals("TIDAL", tidalLossless.sourceLabel())

        val deezerFlac = qobuzFlac.copy(sourceProvider = "DEEZER")
        assertEquals("Deezer", deezerFlac.sourceLabel())

        val youtubeOpus =
            unknownFormat.copy(
                mimeType = "audio/webm",
                codecs = "opus",
                bitrate = 128_000,
                sampleRate = 48_000,
                sourceProvider = "YOUTUBE_MUSIC",
            )
        assertEquals("YouTube Music", youtubeOpus.sourceLabel())
        assertEquals("OPUS", youtubeOpus.resolvedCodecLabel())
        assertFalse(youtubeOpus.isLossless())
    }
}
