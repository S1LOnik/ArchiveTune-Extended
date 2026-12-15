/*
 * ArchiveTune (2026)
 * © Rukamori — github.com/rukamori
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package moe.rukamori.archivetune.lyrics

import kotlinx.coroutines.runBlocking
import moe.rukamori.archivetune.db.entities.LyricsEntity
import moe.rukamori.archivetune.youlyplus.YouLyPlus
import moe.rukamori.archivetune.youlyplus.models.YouLyPlusLine
import moe.rukamori.archivetune.youlyplus.models.YouLyPlusLyricsResponse
import moe.rukamori.archivetune.youlyplus.models.YouLyPlusSyllable
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GithubLyricsWordSyncTest {
    private val sampleTrack = LyricsDbTrack(
        title = "Example Song",
        artist = "Test Artist",
        durationMs = 180_000,
        keys = listOf("yt:dQw4w9WgXcQ"),
    )

    @Test
    fun toRenderableLyricsEmitsEnhancedLrcAndParsesIntoWordEntries() {
        val record = LyricsDbRecord(
            track = sampleTrack,
            lrc = "[00:10.00]Hello world!\n[00:12.50]Rock-and-roll, О-о!\n",
            words = listOf(
                LyricsDbWord(startMs = 10_000L, endMs = 10_400L, text = "Hello"),
                LyricsDbWord(startMs = 10_600L, endMs = 11_200L, text = "world!"),
                // Simulates word starting slightly earlier than line timestamp + hyphenated tokens + zero-duration token.
                LyricsDbWord(startMs = 12_400L, endMs = 12_700L, text = "Rock"),
                LyricsDbWord(startMs = 12_700L, endMs = 12_950L, text = "-and"),
                LyricsDbWord(startMs = 12_950L, endMs = 13_400L, text = "-roll,"),
                LyricsDbWord(startMs = 13_400L, endMs = 13_400L, text = "О"),
                LyricsDbWord(startMs = 13_500L, endMs = 13_900L, text = "-о!"),
            ),
        )

        val rendered = record.toRenderableLyrics()
        assertTrue(LyricsUtils.isLineSyncedLrc(rendered))
        assertTrue(LyricsUtils.hasWordSyncedLyrics(rendered))

        val entries = LyricsUtils.parseLyrics(rendered)
        assertEquals(2, entries.size)

        val firstLine = entries[0]
        assertEquals(10_000L, firstLine.time)
        assertEquals("Hello world!", firstLine.text)
        val firstWords = firstLine.words
        assertNotNull(firstWords)
        assertEquals(2, firstWords!!.size)
        assertEquals("Hello ", firstWords[0].text)
        assertEquals(10.0, firstWords[0].startTime, 0.002)
        assertEquals(10.4, firstWords[0].endTime, 0.002)
        assertEquals("world!", firstWords[1].text)
        assertEquals(10.6, firstWords[1].startTime, 0.002)
        assertEquals(11.2, firstWords[1].endTime, 0.002)
        assertEquals("Hello world!", firstWords.joinToString("") { it.text })
        assertTrue(LyricsUtils.hasTrueWordSync(firstLine))

        val secondLine = entries[1]
        // Line start timestamp clamps to earliest word start (12_400 ms) so initial word isn't dropped.
        assertEquals(12_400L, secondLine.time)
        assertEquals("Rock-and-roll, О-о!", secondLine.text)
        val secondWords = secondLine.words
        assertNotNull(secondWords)
        assertEquals(5, secondWords!!.size)
        assertEquals(listOf("Rock", "-and", "-roll, ", "О", "-о!"), secondWords.map { it.text })
        assertEquals(12.4, secondWords.first().startTime, 0.002)
        assertEquals(13.9, secondWords.last().endTime, 0.002)
        assertTrue(LyricsUtils.hasTrueWordSync(secondLine))
    }

    @Test
    fun toRenderableLyricsFallsBackToPlainLrcWhenEmptyInlineOrMisaligned() {
        val emptyWords = LyricsDbRecord(
            track = sampleTrack,
            lrc = "[00:01.00]Plain line",
            words = emptyList(),
        )
        assertEquals(emptyWords.lrc, emptyWords.toRenderableLyrics())

        val alreadyInline = LyricsDbRecord(
            track = sampleTrack,
            lrc = "[00:01.00]<00:01.00>Plain <00:01.50>line",
            words = listOf(LyricsDbWord(1_000L, 1_500L, "Plain")),
        )
        assertEquals(alreadyInline.lrc, alreadyInline.toRenderableLyrics())

        val misaligned = LyricsDbRecord(
            track = sampleTrack,
            lrc = "[00:01.00]Different lyrics",
            words = listOf(
                LyricsDbWord(1_000L, 1_500L, "Other"),
                LyricsDbWord(1_500L, 2_000L, "words"),
            ),
        )
        assertEquals(misaligned.lrc, misaligned.toRenderableLyrics())
    }

    @Test
    fun lookupCachedLyricsReturnsEnhancedLrcWhenWordTimestampsExist() = runBlocking {
        val alignedRecord = LyricsDbRecord(
            track = sampleTrack,
            lrc = "[00:01.00]One two",
            words = listOf(
                LyricsDbWord(1_000L, 1_400L, "One"),
                LyricsDbWord(1_450L, 1_900L, "two"),
            ),
        )
        val result = lookupCachedLyrics(sampleTrack.lookupKeys(), sampleTrack::accepts) { key ->
            if (key == sampleTrack.keys.first()) GITHUB_PROVIDER to alignedRecord else null
        }

        assertNotNull(result)
        assertTrue(LyricsUtils.hasWordSyncedLyrics(result!!.lyrics))
        val parsed = LyricsUtils.parseLyrics(result.lyrics)
        assertEquals(1, parsed.size)
        assertEquals(2, parsed.first().words?.size)
    }

    @Test
    fun githubUpgradeAndHelperReplaceLineOnlyCacheAtSameHqVersionWhenWordSyncArrives() {
        val lineOnlyLyrics = "[00:01.00]Hello world"
        val wordSyncedLyrics = "[00:01.00]<00:01.000>Hello <00:01.500>world<00:02.000>"

        val cachedGithubLineOnly = LyricsEntity(
            id = "song_1",
            lyrics = lineOnlyLyrics,
            providerName = GITHUB_PROVIDER,
        )
        val wordSyncedGithubResult = LyricsResult(
            providerName = GITHUB_PROVIDER,
            lyrics = wordSyncedLyrics,
            hqVersion = 4,
        )
        assertTrue(cachedGithubLineOnly.canUpgradeToGithub(wordSyncedGithubResult, cachedHqVersion = 4))
        assertTrue(
            shouldReplaceCachedLyrics(
                row = cachedGithubLineOnly,
                result = wordSyncedGithubResult,
                cachedHqVersion = 4,
            )
        )

        // Do not overwrite existing word-synced cache with line-only GitHub lyrics at the same HQ version.
        val cachedGithubWordSynced = LyricsEntity(
            id = "song_1",
            lyrics = wordSyncedLyrics,
            providerName = GITHUB_PROVIDER,
        )
        val lineOnlyGithubResult = LyricsResult(
            providerName = GITHUB_PROVIDER,
            lyrics = lineOnlyLyrics,
            hqVersion = 4,
        )
        assertFalse(cachedGithubWordSynced.canUpgradeToGithub(lineOnlyGithubResult, cachedHqVersion = 4))
        assertFalse(
            shouldReplaceCachedLyrics(
                row = cachedGithubWordSynced,
                result = lineOnlyGithubResult,
                cachedHqVersion = 4,
            )
        )

        // Local user edits remain protected even when word-synced remote lyrics arrive at equal HQ version.
        val editedLineOnly = cachedGithubLineOnly.copy(source = LyricsEntity.Source.USER_EDIT.value)
        assertFalse(editedLineOnly.canUpgradeToGithub(wordSyncedGithubResult, cachedHqVersion = 4))
        assertFalse(
            shouldReplaceCachedLyrics(
                row = editedLineOnly,
                result = wordSyncedGithubResult,
                cachedHqVersion = 4,
            )
        )
    }

    @Test
    fun youLyPlusToLyricsTextPreservesSyllableDurationsAndWhitespaceTokens() {
        val response = YouLyPlusLyricsResponse(
            type = "Syllable",
            lyrics = listOf(
                YouLyPlusLine(
                    time = 5_000L,
                    duration = 2_400L,
                    text = "Hi there",
                    syllabus = listOf(
                        YouLyPlusSyllable(time = 5_000L, duration = 600L, text = "Hi"),
                        YouLyPlusSyllable(time = 5_600L, duration = 200L, text = " "),
                        YouLyPlusSyllable(time = 6_000L, duration = 1_400L, text = "there"),
                    ),
                ),
            ),
        )

        val lrc = YouLyPlus.toLyricsText(response)
        assertNotNull(lrc)
        assertTrue(LyricsUtils.hasWordSyncedLyrics(lrc!!))

        val entries = LyricsUtils.parseLyrics(lrc)
        assertEquals(1, entries.size)
        val words = entries.first().words
        assertNotNull(words)
        assertEquals(2, words!!.size)
        assertEquals("Hi ", words[0].text)
        assertEquals(5.0, words[0].startTime, 0.002)
        assertEquals(5.6, words[0].endTime, 0.002)
        assertEquals("there", words[1].text)
        assertEquals(6.0, words[1].startTime, 0.002)
        assertEquals(7.4, words[1].endTime, 0.002)
    }
}
