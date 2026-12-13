package moe.rukamori.archivetune.lyrics

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import moe.rukamori.archivetune.ui.component.computeLyricsLineBlurRadius
import moe.rukamori.archivetune.ui.component.shouldResumeLyricsAutoFollowAfterSettle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MorningHuntTest {
    @Test
    fun seekExactlyToOverlappingLine() {
        val lines = listOf(LyricsEntry(1000, "A", durationMs = 3000), LyricsEntry(3000, "B"))
        assertEquals("A tap seeking to B must highlight B even while A tails off",
            1, LyricsUtils.findCurrentLineIndex(lines, 3000, 0))
    }

    @Test
    fun wordAfterNextLineCannotRunBackwards() {
        val entry = LyricsUtils.parseLyrics("[00:01.00]<00:01.00>One <00:07.00>Two\n[00:04.00]Next").first()
        entry.words.orEmpty().forEach {
            assertTrue("Karaoke must discard or repair a reversed sweep: $it", it.startTime <= it.endTime)
        }
    }

    @Test
    fun oneGoodWordCannotValidateReversedKaraoke() {
        val line = LyricsEntry(1000, "One Two", listOf(
            WordTimestamp("One ", 1.0, 7.0),
            WordTimestamp("Two", 7.0, 4.0),
        ))
        assertFalse("V2 and Enhanced must not enable karaoke for a word ending before it starts",
            LyricsUtils.hasTrueWordSync(line))
    }

    @Test
    fun repeatedChorusKeepsWordSpacing() {
        val chorus = LyricsUtils.parseLyrics("[00:01.00][00:11.00]<00:01.00>One <00:01.50>Two")
        val repeat = chorus.last().words.orEmpty()
        if (repeat.isNotEmpty()) {
            assertEquals("Second chorus should keep the half-second gap or fall back to line sync",
                0.5, repeat.last().startTime - repeat.first().startTime, 0.001)
        }
    }

    @Test
    fun danglingMarkerCannotWinKaraokePriority() = runBlocking {
        val candidates = listOf(
            LyricsResult("Genius", "[00:01.00]First line<00:03.00>"),
            LyricsResult("Kugou", "[00:01.00]<00:01.00>First <00:02.00>line"),
        )
        assertTrue(LyricsUtils.parseLyrics(candidates.first().lyrics).single().words.isNullOrEmpty())
        assertTrue(LyricsUtils.parseLyrics(candidates.last().lyrics).single().words.orEmpty().size == 2)
        assertEquals("A trailing marker with no words must not beat playable karaoke",
            "Kugou", chooseProvider(candidates.size, true) { candidates[it] }?.providerName)
    }

    @Test
    fun negativeOffsetClipsLineAndWordTogether() {
        val line = LyricsEntry(500, "A", listOf(WordTimestamp("A", 0.5, 2.5)), durationMs = 2000)
        val scaled = LyricsTempoScaler.scaleEntries(listOf(line), 1f, -1000).single()
        assertEquals("After clipping at zero the line must finish with its word",
            (scaled.words!!.single().endTime * 1000).toLong(), scaled.time + scaled.durationMs)
    }

    @Test
    fun rapidPauseResumeAndManualBrowse() {
        fun blur(playing: Boolean, manual: Boolean = false, dragging: Boolean = false) =
            computeLyricsLineBlurRadius(2, 1f, true, false, true, playing,
                isManualBrowseMode = manual, isUserScrolling = dragging)
        repeat(30) {
            assertEquals(0f, blur(false), 0f)
            assertTrue(blur(true) > 0f)
            assertEquals(0f, blur(true, dragging = true), 0f)
            assertEquals(0f, blur(true, manual = true), 0f)
        }
        for (inZone in listOf(false, true)) {
            assertEquals(inZone, shouldResumeLyricsAutoFollowAfterSettle(true, true, false, false, inZone))
        }
    }

    @Test
    fun skipCancelsPendingProviderWithoutPublishingOldFallback() = runBlocking {
        val waiting = CompletableDeferred<Unit>()
        val pending = CompletableDeferred<LyricsResult?>()
        val published = mutableListOf<String>()
        val previous = launch {
            chooseProvider(2, true) {
                if (it == 0) LyricsResult("Connect", "[00:01.00]Old")
                else {
                    waiting.complete(Unit)
                    pending.await()
                }
            }?.let { published.add(it.lyrics) }
        }
        waiting.await()
        previous.cancel()
        val candidates = listOf(
            null,
            LyricsResult("Genius", "New"),
            LyricsResult("Kugou", "[00:01.00]New"),
            LyricsResult("LRCLIB", "[00:01.00]New"),
            LyricsResult("Whisper", "[00:01.00]<00:01.00>New <00:02.00>song"),
        )
        val next = chooseProvider(candidates.size, true) { candidates[it] }
        next?.let { published.add(it.lyrics) }
        pending.complete(LyricsResult("Whisper", "[00:01.00]<00:01.00>Old"))
        previous.join()
        assertEquals("Stale fallback must not overwrite the next track", listOf(candidates.last()!!.lyrics), published)
        assertEquals("Genius", chooseProvider(candidates.size, false) { candidates[it] }?.providerName)
    }
}
