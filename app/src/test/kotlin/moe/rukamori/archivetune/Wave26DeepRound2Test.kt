package moe.rukamori.archivetune

import moe.rukamori.archivetune.ai.AiLyricsDocumentParser
import moe.rukamori.archivetune.downloads.ExportPathTemplate
import moe.rukamori.archivetune.downloads.TrackPathMetadata
import moe.rukamori.archivetune.lyrics.*
import moe.rukamori.archivetune.playback.*
import moe.rukamori.archivetune.spotify.datasource.LibrespotDataSource
import org.junit.Assert.*
import org.junit.Test

class Wave26DeepRound2Test {
    private val id = "4uLU6hMCjMI75M1A2tKUQC"
    private fun spotify(url: String) = LibrespotDataSource.parseCanonicalSpotifyUri(url)

    @Test fun shareQueryIsRemoved() {
        assertEquals("spotify:track:$id", spotify("https://open.spotify.com/track/$id?si=abc"))
    }

    @Test fun fragmentIsNotPartOfTrackId() {
        assertEquals("spotify:track:$id", spotify("https://open.spotify.com/track/$id#play"))
    }

    @Test fun unrelatedDomainIsNotSpotify() {
        assertNull(spotify("https://notspotify.com/track/$id"))
    }

    @Test fun emptyEpisodeHasNoCanonicalUri() {
        assertNull(spotify("https://open.spotify.com/episode/"))
    }

    @Test fun localizedTrackLinkResolves() {
        assertEquals("spotify:track:$id", spotify("https://open.spotify.com/intl-de/track/$id"))
    }

    @Test fun customEpisodeSchemeResolves() {
        assertEquals("spotify:episode:$id", spotify("spotify://episode/$id"))
    }

    private fun translationText(raw: String) = AiLyricsDocumentParser.parse(raw).segments.map { it.text }

    @Test fun lrcMetadataStaysOutOfTranslation() {
        assertEquals(listOf("Hello"), translationText("[ar:Artist]\n[00:01.00]Hello"))
    }

    @Test fun enhancedLrcMarkersStayOutOfTranslation() {
        assertEquals(listOf("Hello world"), translationText("[00:01.00]<00:01.00>Hello <00:02.00>world"))
    }

    @Test fun ttmlBreakSeparatesWords() {
        val raw = """<tt xmlns="http://www.w3.org/ns/ttml"><body><div><p begin="1s" end="3s">Hello<br/>world</p></div></body></tt>"""
        assertEquals(listOf("Hello world"), translationText(raw))
    }

    @Test fun forwardNudgeCannotRewindToZero() {
        assertTrue(LrcLine(Long.MAX_VALUE - 1, "end").nudge(10).time > 0)
    }

    @Test fun backwardNudgeStopsAtZero() {
        assertEquals(0L, LrcLine(50, "start").nudge(-100).time)
    }

    @Test fun clippedLinePreservesRemainingDuration() {
        val line = LyricsEntry(100, "Hello", durationMs = 500)
        val scaled = LyricsTempoScaler.scaleEntries(listOf(line), 1f, -250).single()
        assertEquals(0L, scaled.time)
        assertEquals(350L, scaled.durationMs)
    }

    @Test fun invalidTempoUpdateKeepsSavedValue() {
        val saved = LyricsTempoOverrideCodec.withOverride(null, id, 1.1f)
        assertEquals(saved, LyricsTempoOverrideCodec.withOverride(saved, id, Float.NaN))
    }

    @Test fun tempoRoundTrip() {
        val saved = LyricsTempoOverrideCodec.withOverride(null, id, 1.12f)
        assertEquals(1.12f, LyricsTempoOverrideCodec.getOverride(saved, id)!!, 0.001f)
    }

    @Test fun invalidProgressNeverGeneratesNonfiniteGains() {
        val gains = equalPowerGains(Float.NaN)
        assertTrue(gains.toString(), gains.incoming.isFinite() && gains.outgoing.isFinite())
    }

    @Test fun gainsConservePowerAcrossBounds() {
        for (progress in listOf(-1f, 0.25f, 0.75f, 2f)) {
            val (a, b) = equalPowerGains(progress)
            assertEquals(1f, a * a + b * b, 0.00001f)
        }
    }

    @Test fun equalizerRoundTripKeepsExplicitDisabledFlag() {
        val profile = EqProfile("a", "Flat", outputGainEnabled = false, outputGainMb = -200)
        val json = EqualizerJson.json
        assertEquals(profile, json.decodeFromString(EqProfile.serializer(), json.encodeToString(EqProfile.serializer(), profile)))
    }

    @Test fun artistIsLiteralEvenWhenNamedLikeToken() {
        val path = ExportPathTemplate.formatRelativePath("{Artist}/{Title}.{Ext}", TrackPathMetadata("Song", "{Title}"))
        assertEquals(listOf("{Title}"), path.directorySegments)
    }

    @Test fun extensionCannotInjectPathSeparators() {
        val path = ExportPathTemplate.formatRelativePath(null, TrackPathMetadata("Song", extension = "ogg/extra"))
        assertFalse(path.fileName, '/' in path.fileName)
    }

    @Test fun normalExtensionIsCanonicalized() {
        val path = ExportPathTemplate.formatRelativePath("{Title}.flac", TrackPathMetadata("Song", extension = ".MP3"))
        assertEquals("Song.mp3", path.fileName)
    }

    private fun correctedLookup(now: Long): Boolean {
        val index = GithubIndex("main", LyricsDbIndex(1, mapOf("fixed" to "record")), null)
        assertTrue(index.confirmedAbsent("song", listOf("old"), false, 0L))
        return index.confirmedAbsent("song", listOf("fixed"), false, now)
    }

    @Test fun updatedLookupKeysBypassCachedMiss() {
        assertFalse(correctedLookup(1L))
    }

    @Test fun expiredMissIsRechecked() {
        assertFalse(correctedLookup(60001L))
    }

    @Test fun distantTimestampsRemainOrdered() {
        assertTrue(LyricsEntry(1L shl 32, "later") > LyricsEntry(0L, "first"))
    }

    @Test fun normalizationPreservesSingerEmoji() {
        assertEquals("👩‍🎤", LyricsUtils.normalizeLyricsText("👩‍🎤"))
    }

    @Test fun smallTsuCannotSplitSurrogatePair() {
        val result = LyricsUtils.katakanaToRomaji("ッ🙂")
        assertTrue("Malformed UTF-16", Charsets.UTF_8.newEncoder().canEncode(result))
    }

    @Test fun smallTsuDoublesConsonant() {
        assertEquals("kakko", LyricsUtils.katakanaToRomaji("カッコ"))
    }

    @Test fun whitespaceOnlyTranslationDifferenceIsIgnored() {
        val entry = LyricsEntry(0L, "Hello  world", providerTranslationText = "Hello world")
        assertNull(LyricsUtils.providedTranslationTextForEntry(entry))
    }
}
