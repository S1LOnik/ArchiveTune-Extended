package moe.rukamori.archivetune.lyrics

import moe.rukamori.archivetune.db.entities.LyricsEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class LyricsTempoScalerTest {
    private fun assertNearMs(expectedMs: Long, actualMs: Long, toleranceMs: Long) {
        val diff = abs(expectedMs - actualMs)
        assertTrue(
            "Expected ~$expectedMs ms (±$toleranceMs ms) but got $actualMs ms (diff=$diff ms)",
            diff <= toleranceMs,
        )
    }
    private fun buildSampleEntries(
        endMs: Long,
        count: Int = 8,
        startMs: Long = 8_000L,
        lineDurationMs: Long = 4_000L,
    ): List<LyricsEntry> {
        val lastLineStart = (endMs - lineDurationMs).coerceAtLeast(startMs + 1_000L)
        val step = if (count > 1) (lastLineStart - startMs) / (count - 1) else 0L
        return (0 until count).map { idx ->
            val lineStart = startMs + idx * step
            val startSec = lineStart / 1000.0
            val midSec = startSec + 1.5
            val endSec = (lineStart + lineDurationMs) / 1000.0
            LyricsEntry(
                time = lineStart,
                text = "Line ${idx + 1}",
                words =
                    listOf(
                        WordTimestamp(text = "Line", startTime = startSec, endTime = midSec),
                        WordTimestamp(text = " ${idx + 1}", startTime = midSec, endTime = endSec),
                    ),
                durationMs = lineDurationMs,
            )
        }
    }

    @Test
    fun originalLyricsQueriesPreferEmbeddedArtistOverReuploader() {
        val expected = LyricsTempoScaler.OriginalLyricsQuery("The Song", "The Artist")
        for (title in listOf(
            "Nightcore - The Artist - The Song",
            "The Artist — The Song [sped-up]",
            "The Artist - The Song (Slowed + Reverb)",
            "The Artist - The Song - slowed and reverb",
        )) {
            val options = LyricsTempoScaler.originalLyricsQueries(title, "Speed Reuploads")
            assertEquals(title, expected, options.first())
            assertEquals("Speed Reuploads", options[1].artist)
        }
        assertEquals(emptyList<LyricsTempoScaler.OriginalLyricsQuery>(),
            LyricsTempoScaler.originalLyricsQueries("The Song (Live)", "The Artist"))
    }

    @Test
    fun `authored timestamps keep their timing through an instrumental outro`() {
        val entries = (0..8).map { LyricsEntry(time = it * 8_000L, text = "Line $it") }
        val songDurationMs = 72_000L

        assertEquals(0.889f, LyricsTempoScaler.resolveTempoRatio(entries, songDurationMs), 0.001f)
        val embeddedRatio = LyricsTempoScaler.resolveTempoRatio(entries, songDurationMs, autoTempoEnabled = false)
        assertEquals(entries, LyricsTempoScaler.scaleEntries(entries, embeddedRatio))
        assertEquals(
            1.25f,
            LyricsTempoScaler.resolveTempoRatio(entries, songDurationMs, manualOverride = 1.25f, autoTempoEnabled = false),
            0.001f,
        )
    }

    @Test
    fun `normal track keeps ratio 1_0 and leaves timestamps untouched`() {
        val entries = buildSampleEntries(endMs = 207_000L, count = 10)
        val songDurationMs = 210_000L // 3:30

        val ratio =
            LyricsTempoScaler.computeAutoTempoRatio(
                entries = entries,
                songDurationMs = songDurationMs,
                songTitle = "Libianca - People",
            )
        assertEquals(1.0f, ratio, 0.001f)

        val scaled = LyricsTempoScaler.scaleEntries(entries, ratio)
        assertEquals(entries, scaled)
    }

    @Test
    fun `sped up track Libianca People scales line and word timestamps by ~1_14x`() {
        // 3:30 canonical lyrics vs 3:05 sped-up audio -> 210_000 / 185_000 = 1.135f
        val entries = buildSampleEntries(endMs = 210_000L, count = 10, startMs = 11_350L, lineDurationMs = 4_000L)
        val songDurationMs = 185_000L // 3:05
        val title = "Libianca - People (sped up+reverb)"

        assertTrue(LyricsTempoScaler.hasTempoVariantTitleTag(title))

        val ratio = LyricsTempoScaler.computeAutoTempoRatio(entries, songDurationMs, title)
        assertEquals(1.135f, ratio, 0.01f)

        val scaled = LyricsTempoScaler.scaleEntries(entries, ratio)
        assertEquals(entries.size, scaled.size)

        // Check first line: 11_350 / 1.135 = 10_000 ms
        assertEquals(10_000L, scaled.first().time)
        // Check last line ends around 210_000 / 1.135 = 185_022 ms (~3:05)
        val lastScaledEnd = scaled.last().time + scaled.last().durationMs
        assertNearMs(185_000L, lastScaledEnd, 500L)

        // Check word-by-word timestamps scaled cleanly
        val origFirstWord = entries.first().words!!.first()
        val scaledFirstWord = scaled.first().words!!.first()
        assertEquals(origFirstWord.startTime / ratio.toDouble(), scaledFirstWord.startTime, 0.001)
        assertEquals(origFirstWord.endTime / ratio.toDouble(), scaledFirstWord.endTime, 0.001)
    }

    @Test
    fun `untagged sped up track auto scales when lyrics span differs by 5 to 40 percent`() {
        val entries = buildSampleEntries(endMs = 210_000L, count = 10)
        val ratio =
            LyricsTempoScaler.computeAutoTempoRatio(
                entries = entries,
                songDurationMs = 185_000L,
                songTitle = "People",
            )
        assertEquals(1.135f, ratio, 0.01f)
    }

    @Test
    fun `slowed and reverb track scales timestamps cleanly at 0_85x`() {
        // Canonical 3:00 (180_000 ms) lyrics vs ~3:32 slowed+reverb audio (211_765 ms) -> 0.85x
        val entries =
            listOf(
                LyricsEntry(
                    time = 8_500L,
                    text = "Slow start",
                    words = listOf(WordTimestamp("Slow", 8.5, 10.2), WordTimestamp(" start", 10.2, 11.9)),
                    durationMs = 3_400L,
                ),
                LyricsEntry(time = 34_000L, text = "Line two", durationMs = 4_250L),
                LyricsEntry(time = 68_000L, text = "Line three", durationMs = 4_250L),
                LyricsEntry(time = 102_000L, text = "Line four", durationMs = 4_250L),
                LyricsEntry(time = 136_000L, text = "Line five", durationMs = 4_250L),
                LyricsEntry(
                    time = 175_750L,
                    text = "Slow finale",
                    words = listOf(WordTimestamp("Slow", 175.75, 177.65), WordTimestamp(" finale", 177.65, 180.0)),
                    durationMs = 4_250L,
                ),
            )
        val title = "After Dark (slowed + reverb)"
        val songDurationMs = 211_765L

        assertTrue(LyricsTempoScaler.hasTempoVariantTitleTag(title))

        val ratio = LyricsTempoScaler.computeAutoTempoRatio(entries, songDurationMs, title)
        assertEquals(0.85f, ratio, 0.005f)

        val scaled = LyricsTempoScaler.scaleEntries(entries, ratio)
        assertNearMs(10_000L, scaled.first().time, 50L)
        assertEquals(10.0, scaled.first().words!!.first().startTime, 0.05)
        assertEquals(12.0, scaled.first().words!!.first().endTime, 0.05)
        assertNearMs(211_765L, scaled.last().time + scaled.last().durationMs, 100L)
    }

    @Test
    fun `already synced sped up lyrics do not get double scaled`() {
        // Lyrics fetched for the sped-up version already match the 3:05 audio
        val entries = buildSampleEntries(endMs = 183_000L, count = 10)
        val ratio =
            LyricsTempoScaler.computeAutoTempoRatio(
                entries = entries,
                songDurationMs = 185_000L,
                songTitle = "Libianca - People (sped up+reverb)",
            )
        assertEquals(1.0f, ratio, 0.001f)
    }

    @Test
    fun `guards prevent false scaling on partial lyrics short songs and long intros`() {
        // Partial lyrics (stops after first chorus at 75s of 210s -> >40% diff)
        val partialEntries = buildSampleEntries(endMs = 75_000L, count = 6, startMs = 5_000L)
        assertEquals(
            1.0f,
            LyricsTempoScaler.computeAutoTempoRatio(partialEntries, songDurationMs = 210_000L, songTitle = "Normal Song"),
            0.001f,
        )

        // Too few lines (snippet)
        val fewLines = buildSampleEntries(endMs = 175_000L, count = 3, startMs = 10_000L)
        assertEquals(
            1.0f,
            LyricsTempoScaler.computeAutoTempoRatio(fewLines, songDurationMs = 210_000L, songTitle = "Normal Song"),
            0.001f,
        )

        // Short audio (<45s)
        val shortEntries = buildSampleEntries(endMs = 28_000L, count = 6, startMs = 2_000L, lineDurationMs = 2_000L)
        assertEquals(
            1.0f,
            LyricsTempoScaler.computeAutoTempoRatio(shortEntries, songDurationMs = 22_000L, songTitle = "Short Track"),
            0.001f,
        )

        // Long instrumental intro (vocals 75s..165s on a 190s track -> firstTimestampMs > 25% of duration)
        val introHeavyEntries = buildSampleEntries(endMs = 165_000L, count = 7, startMs = 75_000L)
        assertEquals(
            1.0f,
            LyricsTempoScaler.computeAutoTempoRatio(introHeavyEntries, songDurationMs = 190_000L, songTitle = "Epic Intro"),
            0.001f,
        )
    }

    @Test
    fun `manual tempo override and reset work cleanly with per-song codec persistence`() {
        val entries = buildSampleEntries(endMs = 210_000L, count = 10)
        val songId = "song_123"
        val otherSongId = "song_456"

        // Manual override replaces auto-detected ratio and clamps cleanly
        val overrideRatio =
            LyricsTempoScaler.resolveTempoRatio(
                entries = entries,
                songDurationMs = 210_000L,
                songTitle = "Normal Track",
                manualOverride = 1.25f,
            )
        assertEquals(1.25f, overrideRatio, 0.001f)

        val scaledManual = LyricsTempoScaler.scaleEntries(entries, overrideRatio)
        assertNearMs((entries[2].time / 1.25).toLong(), scaledManual[2].time, 1L)

        // Unsynced sentinel (-1L) entries stay unchanged under scaling
        val withSentinel = listOf(LyricsEntry(time = -1L, text = "Header")) + entries
        assertEquals(-1L, LyricsTempoScaler.scaleEntries(withSentinel, 1.25f).first().time)

        // Persist per song in JSON codec and verify reset removes only that song
        var json = LyricsTempoOverrideCodec.withOverride("{}", songId, 1.15f)
        json = LyricsTempoOverrideCodec.withOverride(json, otherSongId, 0.85f)

        assertEquals(1.15f, LyricsTempoOverrideCodec.getOverride(json, songId)!!, 0.001f)
        assertEquals(0.85f, LyricsTempoOverrideCodec.getOverride(json, otherSongId)!!, 0.001f)

        // Reset song_123 override back to auto
        json = LyricsTempoOverrideCodec.withoutOverride(json, songId)
        assertNull(LyricsTempoOverrideCodec.getOverride(json, songId))
        assertEquals(0.85f, LyricsTempoOverrideCodec.getOverride(json, otherSongId)!!, 0.001f)

        val resetToAuto =
            LyricsTempoScaler.resolveTempoRatio(
                entries = entries,
                songDurationMs = 185_000L,
                songTitle = "Libianca - People (sped up+reverb)",
                manualOverride = LyricsTempoOverrideCodec.getOverride(json, songId),
            )
        assertEquals(1.135f, resetToAuto, 0.01f)

        // Corrupted JSON degrades safely
        assertTrue(LyricsTempoOverrideCodec.decode("not valid json").isEmpty())
    }

    @Test
    fun `title tag detector handles variants without false positives`() {
        assertTrue(LyricsTempoScaler.hasTempoVariantTitleTag("Track (Speed Up)"))
        assertTrue(LyricsTempoScaler.hasTempoVariantTitleTag("Track [Nightcore Remix]"))
        assertTrue(LyricsTempoScaler.hasTempoVariantTitleTag("Track - slow & reverb"))
        assertFalse(LyricsTempoScaler.hasTempoVariantTitleTag("Slow Dancing In A Burning Room"))
        assertFalse(LyricsTempoScaler.hasTempoVariantTitleTag("Normal Title"))
    }

    @Test
    fun `resolveSongDurationMs prefers positive player duration and falls back to metadata seconds`() {
        assertEquals(185_000L, LyricsTempoScaler.resolveSongDurationMs(185_000L, 210))
        assertEquals(210_000L, LyricsTempoScaler.resolveSongDurationMs(-9_223_372_036_854_775_807L, 210))
        assertEquals(0L, LyricsTempoScaler.resolveSongDurationMs(0L, null))
    }

    @Test
    fun `github lyrics and local db bypass level 1 tempo scaling on nightcore track`() {
        val songDurationMs = 161_000L
        val songTitle = "nightcore-moonlight shadow"
        val entries = buildSampleEntries(endMs = 104_760L, count = 11, startMs = 11_780L, lineDurationMs = 0L)

        for (provider in listOf("GitHub Lyrics", "Local Lyrics DB")) {
            val cachedEntity =
                LyricsEntity(
                    id = "DJ2amY652G8",
                    lyrics = "[01:44.76]Carried away by a moonlight shadow",
                    source = LyricsEntity.Source.REMOTE.value,
                    providerName = provider,
                )
            assertTrue(LyricsTempoScaler.isNativeAudioSyncedLyrics(cachedEntity))
            assertEquals(
                1.0f,
                LyricsTempoScaler.computeAutoTempoRatio(
                    entries = entries,
                    songDurationMs = songDurationMs,
                    songTitle = songTitle,
                    lyricsSource = cachedEntity.source,
                    providerName = cachedEntity.providerName,
                ),
                0.001f,
            )
            val resolved =
                LyricsTempoScaler.resolveTempoRatio(
                    entries = entries,
                    songDurationMs = songDurationMs,
                    songTitle = songTitle,
                    manualOverride = null,
                    autoTempoEnabled = true,
                    lyricsSource = cachedEntity.source,
                    providerName = cachedEntity.providerName,
                )
            assertEquals(1.0f, resolved, 0.001f)
            assertEquals(entries, LyricsTempoScaler.scaleEntries(entries, resolved))
        }
    }

    @Test
    fun nativeWordSyncedLyricsUseZeroLeadInBothRenderingModes() {
        assertEquals(0L, LyricsTempoScaler.resolveFormatLeadMs("GitHub Lyrics", true, false, 120L))
        assertEquals(0L, LyricsTempoScaler.resolveFormatLeadMs("GitHub Lyrics|7:abc123", true, false, 120L))
        assertEquals(0L, LyricsTempoScaler.resolveFormatLeadMs("Local Lyrics DB", true, false, 300L))
        assertEquals(120L, LyricsTempoScaler.resolveFormatLeadMs("LRCLib", true, false, 120L))
        assertEquals(120L, LyricsTempoScaler.resolveFormatLeadMs("GitHub Lyrics", false, false, 120L))
        assertEquals(0L, LyricsTempoScaler.resolveFormatLeadMs("GitHub Lyrics", true, true, 120L))
    }

    @Test
    fun `external providers still trigger level 1 tempo scaling on nightcore track`() {
        val songDurationMs = 161_000L
        val songTitle = "nightcore-moonlight shadow"
        val entries = buildSampleEntries(endMs = 104_760L, count = 11, startMs = 11_780L, lineDurationMs = 0L)

        for (provider in listOf("LRCLib", "Kugou", "BetterLyrics")) {
            assertFalse(LyricsTempoScaler.isNativeAudioSyncedLyrics(LyricsEntity.Source.REMOTE.value, provider))
            val autoRatio =
                LyricsTempoScaler.computeAutoTempoRatio(
                    entries = entries,
                    songDurationMs = songDurationMs,
                    songTitle = songTitle,
                    lyricsSource = LyricsEntity.Source.REMOTE.value,
                    providerName = provider,
                )
            assertEquals(0.651f, autoRatio, 0.002f)

            val resolved =
                LyricsTempoScaler.resolveTempoRatio(
                    entries = entries,
                    songDurationMs = songDurationMs,
                    songTitle = songTitle,
                    manualOverride = null,
                    autoTempoEnabled = true,
                    lyricsSource = LyricsEntity.Source.REMOTE.value,
                    providerName = provider,
                )
            assertEquals(0.651f, resolved, 0.002f)
        }
    }

    @Test
    fun `manual tempo override and manual offset still apply for github lyrics`() {
        val songDurationMs = 161_000L
        val songTitle = "nightcore-moonlight shadow"
        val entries = buildSampleEntries(endMs = 104_760L, count = 11, startMs = 11_780L, lineDurationMs = 0L)

        val manualTempo =
            LyricsTempoScaler.resolveTempoRatio(
                entries = entries,
                songDurationMs = songDurationMs,
                songTitle = songTitle,
                manualOverride = 1.15f,
                autoTempoEnabled = true,
                lyricsSource = LyricsEntity.Source.REMOTE.value,
                providerName = "GitHub Lyrics",
            )
        assertEquals(1.15f, manualTempo, 0.001f)

        val scaledWithManualTempo = LyricsTempoScaler.scaleEntries(entries, manualTempo)
        assertNearMs((entries.last().time / 1.15).toLong(), scaledWithManualTempo.last().time, 1L)

        val shiftedWithManualOffset =
            LyricsTempoScaler.scaleEntries(
                entries = entries,
                tempoRatio = 1.0f,
                offsetMs = 450,
            )
        assertEquals(entries.last().time + 450L, shiftedWithManualOffset.last().time)
    }
}
