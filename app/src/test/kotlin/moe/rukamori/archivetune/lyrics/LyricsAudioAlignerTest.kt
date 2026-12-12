package moe.rukamori.archivetune.lyrics

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import moe.rukamori.archivetune.db.entities.LyricsEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.coroutines.cancellation.CancellationException

class LyricsAudioAlignerTest {

    private fun sampleEntries(): List<LyricsEntry> = listOf(
        LyricsEntry(
            time = 10_000L,
            text = "First line",
            words = listOf(
                WordTimestamp(text = "First", startTime = 10.0, endTime = 10.5),
                WordTimestamp(text = "line", startTime = 10.6, endTime = 11.2),
            ),
            durationMs = 2_000L,
        ),
        LyricsEntry(
            time = 14_000L,
            text = "Second line",
            words = listOf(
                WordTimestamp(text = "Second", startTime = 14.0, endTime = 14.7),
                WordTimestamp(text = "line", startTime = 14.8, endTime = 15.5),
            ),
            durationMs = 2_000L,
        ),
    )

    private fun dummyPcm(): DecodedPcmAudio = DecodedPcmAudio(
        samples = FloatArray(11_025) { 0.1f },
        sampleRate = 11_025,
    )

    @Test
    fun `disabled or manual override skips decoding and alignment`() = runBlocking {
        var decodeCalls = 0
        var alignCalls = 0
        val engine = LyricsAudioAlignEngine(
            alignDispatcher = Dispatchers.Unconfined,
            decodeAudio = {
                decodeCalls++
                dummyPcm()
            },
            alignNative = { _, _, _, _, _ ->
                alignCalls++
                LyricsAudioAlignment(tempoRatio = 1.25f, offsetMs = 300, confidence = 0.9f)
            },
        )

        val disabled = engine.resolveTiming(
            songId = "song-1",
            entries = sampleEntries(),
            songDurationMs = 120_000L,
            level1TempoRatio = 1.15f,
            audioAlignEnabled = false,
            manualTempoOverride = null,
            mediaUriString = "file:///tmp/song.mp3",
        )
        assertEquals(1.15f, disabled.tempoRatio, 1e-4f)
        assertEquals(0, disabled.offsetMs)
        assertFalse(disabled.isAudioAligned)

        val manual = engine.resolveTiming(
            songId = "song-1",
            entries = sampleEntries(),
            songDurationMs = 120_000L,
            level1TempoRatio = 1.10f,
            audioAlignEnabled = true,
            manualTempoOverride = 1.20f,
            mediaUriString = "file:///tmp/song.mp3",
        )
        assertEquals(1.10f, manual.tempoRatio, 1e-4f)
        assertEquals(0, manual.offsetMs)
        assertFalse(manual.isAudioAligned)
        assertEquals(0, decodeCalls)
        assertEquals(0, alignCalls)
    }

    @Test
    fun `confidence gating falls back to level 1 and caches low confidence result`() = runBlocking {
        var decodeCalls = 0
        var alignCalls = 0
        val engine = LyricsAudioAlignEngine(
            confidenceThreshold = 0.35f,
            alignDispatcher = Dispatchers.Unconfined,
            decodeAudio = {
                decodeCalls++
                dummyPcm()
            },
            alignNative = { _, _, _, _, _ ->
                alignCalls++
                LyricsAudioAlignment(tempoRatio = 1.28f, offsetMs = 450, confidence = 0.20f)
            },
        )

        val first = engine.resolveTiming(
            songId = "song-low-conf",
            entries = sampleEntries(),
            songDurationMs = 120_000L,
            level1TempoRatio = 1.12f,
            audioAlignEnabled = true,
            manualTempoOverride = null,
            mediaUriString = "file:///tmp/song.mp3",
        )
        assertEquals(1.12f, first.tempoRatio, 1e-4f)
        assertEquals(0, first.offsetMs)
        assertFalse(first.isAudioAligned)
        assertEquals(1, decodeCalls)
        assertEquals(1, alignCalls)

        // Second call with same songId & lyrics uses cached rejection without re-decoding
        val second = engine.resolveTiming(
            songId = "song-low-conf",
            entries = sampleEntries(),
            songDurationMs = 120_000L,
            level1TempoRatio = 1.12f,
            audioAlignEnabled = true,
            manualTempoOverride = null,
            mediaUriString = "file:///tmp/song.mp3",
        )
        assertFalse(second.isAudioAligned)
        assertEquals(1.12f, second.tempoRatio, 1e-4f)
        assertEquals(1, decodeCalls)
        assertEquals(1, alignCalls)
    }

    @Test
    fun `out of range tempo ratio falls back and failed decode does not cache`() = runBlocking {
        var shouldFailDecode = true
        var decodeCalls = 0
        val engine = LyricsAudioAlignEngine(
            alignDispatcher = Dispatchers.Unconfined,
            decodeAudio = {
                decodeCalls++
                if (shouldFailDecode) null else dummyPcm()
            },
            alignNative = { _, _, _, _, _ ->
                LyricsAudioAlignment(tempoRatio = 2.50f, offsetMs = 100, confidence = 0.95f)
            },
        )

        val decodeFailed = engine.resolveTiming(
            songId = "song-retry",
            entries = sampleEntries(),
            songDurationMs = 120_000L,
            level1TempoRatio = 1.05f,
            audioAlignEnabled = true,
            manualTempoOverride = null,
            mediaUriString = "file:///tmp/song.mp3",
        )
        assertFalse(decodeFailed.isAudioAligned)
        assertEquals(1.05f, decodeFailed.tempoRatio, 1e-4f)
        assertEquals(1, decodeCalls)

        // Because decode failed, subsequent call retries decode; native returns out-of-range tempo so it falls back.
        shouldFailDecode = false
        val outOfRange = engine.resolveTiming(
            songId = "song-retry",
            entries = sampleEntries(),
            songDurationMs = 120_000L,
            level1TempoRatio = 1.05f,
            audioAlignEnabled = true,
            manualTempoOverride = null,
            mediaUriString = "file:///tmp/song.mp3",
        )
        assertEquals(2, decodeCalls)
        assertFalse(outOfRange.isAudioAligned)
        assertEquals(1.05f, outOfRange.tempoRatio, 1e-4f)
    }

    @Test
    fun `cache hit returns aligned result and invalidates when lyrics change`() = runBlocking {
        var decodeCalls = 0
        var alignCalls = 0
        val engine = LyricsAudioAlignEngine(
            alignDispatcher = Dispatchers.Unconfined,
            decodeAudio = {
                decodeCalls++
                dummyPcm()
            },
            alignNative = { _, _, _, _, _ ->
                alignCalls++
                LyricsAudioAlignment(tempoRatio = 1.25f, offsetMs = -250, confidence = 0.82f)
            },
        )

        val entries = sampleEntries()
        assertNull(
            engine.peekCachedTiming(
                songId = "song-hit",
                entries = entries,
                level1TempoRatio = 1.10f,
                audioAlignEnabled = true,
                manualTempoOverride = null,
            ),
        )

        val first = engine.resolveTiming(
            songId = "song-hit",
            entries = entries,
            songDurationMs = 120_000L,
            level1TempoRatio = 1.10f,
            audioAlignEnabled = true,
            manualTempoOverride = null,
            mediaUriString = "file:///tmp/song.mp3",
        )
        assertTrue(first.isAudioAligned)
        assertEquals(1.25f, first.tempoRatio, 1e-4f)
        assertEquals(-250, first.offsetMs)
        assertEquals(0.82f, first.confidence, 1e-4f)
        assertEquals(1, decodeCalls)
        assertEquals(1, alignCalls)

        val peeked = engine.peekCachedTiming(
            songId = "song-hit",
            entries = entries,
            level1TempoRatio = 1.10f,
            audioAlignEnabled = true,
            manualTempoOverride = null,
        )
        assertNotNull(peeked)
        assertEquals(first, peeked)

        val second = engine.resolveTiming(
            songId = "song-hit",
            entries = entries,
            songDurationMs = 120_000L,
            level1TempoRatio = 1.10f,
            audioAlignEnabled = true,
            manualTempoOverride = null,
            mediaUriString = "file:///tmp/song.mp3",
        )
        assertEquals(first, second)
        assertEquals(1, decodeCalls)
        assertEquals(1, alignCalls)

        // Modified lyrics must miss the cache
        val modifiedEntries = entries.mapIndexed { index, entry ->
            if (index == 0) entry.copy(text = "Changed line") else entry
        }
        assertNull(
            engine.peekCachedTiming(
                songId = "song-hit",
                entries = modifiedEntries,
                level1TempoRatio = 1.10f,
                audioAlignEnabled = true,
                manualTempoOverride = null,
            ),
        )
        engine.resolveTiming(
            songId = "song-hit",
            entries = modifiedEntries,
            songDurationMs = 120_000L,
            level1TempoRatio = 1.10f,
            audioAlignEnabled = true,
            manualTempoOverride = null,
            mediaUriString = "file:///tmp/song.mp3",
        )
        assertEquals(2, decodeCalls)
        assertEquals(2, alignCalls)
    }

    @Test
    fun `cancelling while decoding rethrows CancellationException and leaves cache empty`() = runBlocking {
        val decodeStarted = CompletableDeferred<Unit>()
        val releaseDecode = CompletableDeferred<Unit>()
        var cancelledCorrectly = false

        val engine = LyricsAudioAlignEngine(
            alignDispatcher = Dispatchers.Unconfined,
            decodeAudio = {
                decodeStarted.complete(Unit)
                releaseDecode.await()
                dummyPcm()
            },
            alignNative = { _, _, _, _, _ ->
                LyricsAudioAlignment(tempoRatio = 1.2f, offsetMs = 100, confidence = 0.9f)
            },
        )

        val job = launch {
            try {
                engine.resolveTiming(
                    songId = "song-cancel",
                    entries = sampleEntries(),
                    songDurationMs = 120_000L,
                    level1TempoRatio = 1.10f,
                    audioAlignEnabled = true,
                    manualTempoOverride = null,
                    mediaUriString = "file:///tmp/song.mp3",
                )
            } catch (_: CancellationException) {
                cancelledCorrectly = true
            }
        }

        decodeStarted.await()
        job.cancel()
        job.join()

        assertTrue(cancelledCorrectly)
        assertNull(
            engine.peekCachedTiming(
                songId = "song-cancel",
                entries = sampleEntries(),
                level1TempoRatio = 1.10f,
                audioAlignEnabled = true,
                manualTempoOverride = null,
            ),
        )
    }

    @Test
    fun `scaleEntries applies positive and negative offsetMs with zero clamping`() {
        val entries = listOf(
            LyricsEntry(
                time = 1_000L,
                text = "Early",
                words = listOf(
                    WordTimestamp(text = "Early", startTime = 1.0, endTime = 1.4),
                ),
            ),
            LyricsEntry(
                time = 10_000L,
                text = "Middle",
                words = listOf(
                    WordTimestamp(text = "Mid", startTime = 10.0, endTime = 10.6),
                ),
            ),
        )

        val shiftedForward = LyricsTempoScaler.scaleEntries(
            entries = entries,
            tempoRatio = 1.25f,
            offsetMs = 500,
        )
        assertEquals(1_300L, shiftedForward[0].time)
        assertEquals(8_500L, shiftedForward[1].time)
        assertEquals(8.5, shiftedForward[1].words!![0].startTime, 1e-4)
        assertEquals(8.98, shiftedForward[1].words!![0].endTime, 1e-4)

        val shiftedBackwardClamped = LyricsTempoScaler.scaleEntries(
            entries = entries,
            tempoRatio = 1.0f,
            offsetMs = -1_500,
        )
        assertEquals(0L, shiftedBackwardClamped[0].time)
        assertEquals(0.0, shiftedBackwardClamped[0].words!![0].startTime, 1e-4)
        assertEquals(0.0, shiftedBackwardClamped[0].words!![0].endTime, 1e-4)
        assertEquals(8_500L, shiftedBackwardClamped[1].time)
    }

    private fun moonlightShadowEntries(): List<LyricsEntry> {
        val timestampsMs = listOf(
            11_780L, 20_400L, 28_500L, 36_800L, 45_200L,
            54_100L, 63_000L, 73_400L, 84_100L, 94_500L, 104_760L,
        )
        return timestampsMs.mapIndexed { idx, timeMs ->
            LyricsEntry(time = timeMs, text = "Line ${idx + 1}")
        }
    }

    @Test
    fun `github lyrics and local db bypass both level 1 and level 2 on nightcore track`() = runBlocking {
        val entries = moonlightShadowEntries()
        val songDurationMs = 161_000L
        val songTitle = "nightcore-moonlight shadow"
        var decodeCalls = 0
        var alignCalls = 0
        val engine = LyricsAudioAlignEngine(
            alignDispatcher = Dispatchers.Unconfined,
            decodeAudio = {
                decodeCalls++
                dummyPcm()
            },
            alignNative = { _, _, _, _, _ ->
                alignCalls++
                LyricsAudioAlignment(tempoRatio = 0.711f, offsetMs = -4580, confidence = 0.354f)
            },
        )

        for (provider in listOf("GitHub Lyrics", "Local Lyrics DB")) {
            val level1 = LyricsTempoScaler.resolveTempoRatio(
                entries = entries,
                songDurationMs = songDurationMs,
                songTitle = songTitle,
                manualOverride = null,
                autoTempoEnabled = true,
                lyricsSource = LyricsEntity.Source.REMOTE.value,
                providerName = provider,
            )
            assertEquals(1.0f, level1, 1e-4f)

            val timing = engine.resolveTiming(
                songId = "DJ2amY652G8-$provider",
                entries = entries,
                songDurationMs = songDurationMs,
                level1TempoRatio = level1,
                audioAlignEnabled = true,
                manualTempoOverride = null,
                mediaUriString = "https://example.invalid/stream",
                lyricsSource = LyricsEntity.Source.REMOTE.value,
                providerName = provider,
            )
            assertEquals(1.0f, timing.tempoRatio, 1e-4f)
            assertEquals(0, timing.offsetMs)
            assertFalse(timing.isAudioAligned)
            assertNull(
                engine.peekCachedTiming(
                    songId = "DJ2amY652G8-$provider",
                    entries = entries,
                    level1TempoRatio = level1,
                    audioAlignEnabled = true,
                    manualTempoOverride = null,
                    lyricsSource = LyricsEntity.Source.REMOTE.value,
                    providerName = provider,
                ),
            )
        }

        assertEquals(0, decodeCalls)
        assertEquals(0, alignCalls)
    }

    @Test
    fun `external providers still trigger level 1 and level 2 audio alignment`() = runBlocking {
        val entries = moonlightShadowEntries()
        val songDurationMs = 161_000L
        val songTitle = "nightcore-moonlight shadow"
        var decodeCalls = 0
        var alignCalls = 0
        val engine = LyricsAudioAlignEngine(
            alignDispatcher = Dispatchers.Unconfined,
            decodeAudio = {
                decodeCalls++
                dummyPcm()
            },
            alignNative = { _, _, _, _, _ ->
                alignCalls++
                LyricsAudioAlignment(tempoRatio = 0.711f, offsetMs = -4580, confidence = 0.55f)
            },
        )

        for ((index, provider) in listOf("LRCLib", "Kugou").withIndex()) {
            val songId = "DJ2amY652G8-$provider"
            val level1 = LyricsTempoScaler.resolveTempoRatio(
                entries = entries,
                songDurationMs = songDurationMs,
                songTitle = songTitle,
                manualOverride = null,
                autoTempoEnabled = true,
                lyricsSource = LyricsEntity.Source.REMOTE.value,
                providerName = provider,
            )
            assertEquals(0.651f, level1, 0.002f)

            val timing = engine.resolveTiming(
                songId = songId,
                entries = entries,
                songDurationMs = songDurationMs,
                level1TempoRatio = level1,
                audioAlignEnabled = true,
                manualTempoOverride = null,
                mediaUriString = "https://example.invalid/stream",
                lyricsSource = LyricsEntity.Source.REMOTE.value,
                providerName = provider,
            )
            assertEquals(0.711f, timing.tempoRatio, 1e-4f)
            assertEquals(-4580, timing.offsetMs)
            assertTrue(timing.isAudioAligned)
            assertNotNull(
                engine.peekCachedTiming(
                    songId = songId,
                    entries = entries,
                    level1TempoRatio = level1,
                    audioAlignEnabled = true,
                    manualTempoOverride = null,
                    lyricsSource = LyricsEntity.Source.REMOTE.value,
                    providerName = provider,
                ),
            )
            assertEquals(index + 1, decodeCalls)
            assertEquals(index + 1, alignCalls)
        }
    }

    @Test
    fun `explicit manual tempo override still applies for github lyrics without level 2 alignment`() = runBlocking {
        val entries = moonlightShadowEntries()
        val songDurationMs = 161_000L
        val songTitle = "nightcore-moonlight shadow"
        var decodeCalls = 0
        var alignCalls = 0
        val engine = LyricsAudioAlignEngine(
            alignDispatcher = Dispatchers.Unconfined,
            decodeAudio = {
                decodeCalls++
                dummyPcm()
            },
            alignNative = { _, _, _, _, _ ->
                alignCalls++
                LyricsAudioAlignment(tempoRatio = 0.711f, offsetMs = -4580, confidence = 0.80f)
            },
        )

        val manualRatio = LyricsTempoScaler.resolveTempoRatio(
            entries = entries,
            songDurationMs = songDurationMs,
            songTitle = songTitle,
            manualOverride = 1.12f,
            autoTempoEnabled = true,
            lyricsSource = LyricsEntity.Source.REMOTE.value,
            providerName = "GitHub Lyrics",
        )
        assertEquals(1.12f, manualRatio, 1e-4f)

        val timing = engine.resolveTiming(
            songId = "DJ2amY652G8-manual",
            entries = entries,
            songDurationMs = songDurationMs,
            level1TempoRatio = manualRatio,
            audioAlignEnabled = true,
            manualTempoOverride = 1.12f,
            mediaUriString = "https://example.invalid/stream",
            lyricsSource = LyricsEntity.Source.REMOTE.value,
            providerName = "GitHub Lyrics",
        )
        assertEquals(1.12f, timing.tempoRatio, 1e-4f)
        assertEquals(0, timing.offsetMs)
        assertFalse(timing.isAudioAligned)
        assertEquals(0, decodeCalls)
        assertEquals(0, alignCalls)
    }
}
