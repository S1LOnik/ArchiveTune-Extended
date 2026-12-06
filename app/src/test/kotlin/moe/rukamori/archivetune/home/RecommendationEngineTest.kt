/*
 * ArchiveTune (2026)
 * © Rukamori — github.com/rukamori
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package moe.rukamori.archivetune.home

import moe.rukamori.archivetune.constants.RecommendationMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RecommendationEngineTest {
    private fun candidate(
        index: Int,
        artist: String = "Artist $index",
        source: MixSourceKind = MixSourceKind.YOUTUBE,
        idPrefix: String =
            when (source) {
                MixSourceKind.SPOTIFY -> "spotify:track:"
                MixSourceKind.YOUTUBE -> "yt_"
                MixSourceKind.OTHER -> "soundcloud:tracks:"
            },
    ): MixCandidate<String> =
        MixCandidate(
            id = "${idPrefix}$index",
            title = "Song $index",
            artistKey = artist.lowercase(),
            source = source,
            item = "${idPrefix}$index",
        )

    @Test
    fun `fresh 30 selects 9 diverse tracks from last 30 items`() {
        val recent =
            (1..45).map { i ->
                // Repeat artist names every 15 tracks so diversity check has to spread picks
                candidate(index = i, artist = "Artist ${(i - 1) % 15}")
            }

        val result =
            RecommendationEngine.buildPersonalMix(
                recentTracks = recent,
                likedTracks = emptyList(),
                mode = RecommendationMode.FRESH_30,
                spotifyBlendRatio = 50,
                seed = 42L,
            )

        assertEquals(30, result.poolSize)
        assertEquals(9, result.items.size)
        assertEquals(9, result.items.distinct().size)
        // Must come strictly from the first 30 entries
        val first30Ids = (1..30).map { "yt_$it" }.toSet()
        assertTrue(result.items.all { it in first30Ids })
    }

    @Test
    fun `deep 60 skips 10 newest tracks for rediscovery when pool exceeds 18`() {
        val recent = (1..50).map { candidate(index = it) }

        val result =
            RecommendationEngine.buildPersonalMix(
                recentTracks = recent,
                likedTracks = emptyList(),
                mode = RecommendationMode.DEEP_60,
                spotifyBlendRatio = 50,
                seed = 7L,
            )

        assertEquals(50, result.poolSize)
        assertEquals(9, result.items.size)
        val newest10 = (1..10).map { "yt_$it" }.toSet()
        assertTrue(result.items.none { it in newest10 })
    }

    @Test
    fun `spotify youtube blend respects target ratio when both sources exist`() {
        val spotify = (1..20).map { candidate(index = it, artist = "SpArtist $it", source = MixSourceKind.SPOTIFY) }
        val youtube = (101..120).map { candidate(index = it, artist = "YtArtist $it", source = MixSourceKind.YOUTUBE) }

        val spotifyHeavy =
            RecommendationEngine.buildPersonalMix(
                recentTracks = spotify + youtube,
                likedTracks = emptyList(),
                mode = RecommendationMode.DEEP_60,
                spotifyBlendRatio = 78, // ~7 of 9
                seed = 123L,
            )

        assertTrue(spotifyHeavy.hasMixedBlendSources)
        assertEquals(9, spotifyHeavy.items.size)
        val spotifyCount = spotifyHeavy.items.count { it.startsWith("spotify:track:") }
        assertEquals(7, spotifyCount)

        val youtubeHeavy =
            RecommendationEngine.buildPersonalMix(
                recentTracks = spotify + youtube,
                likedTracks = emptyList(),
                mode = RecommendationMode.DEEP_60,
                spotifyBlendRatio = 22, // ~2 of 9
                seed = 123L,
            )
        assertEquals(2, youtubeHeavy.items.count { it.startsWith("spotify:track:") })
    }

    @Test
    fun `different seeds shuffle mix deterministically`() {
        val recent = (1..30).map { candidate(index = it) }

        val firstRunA =
            RecommendationEngine.buildPersonalMix(
                recentTracks = recent,
                likedTracks = emptyList(),
                mode = RecommendationMode.FRESH_30,
                spotifyBlendRatio = 50,
                seed = 100L,
            )
        val firstRunB =
            RecommendationEngine.buildPersonalMix(
                recentTracks = recent,
                likedTracks = emptyList(),
                mode = RecommendationMode.FRESH_30,
                spotifyBlendRatio = 50,
                seed = 100L,
            )
        val secondSeed =
            RecommendationEngine.buildPersonalMix(
                recentTracks = recent,
                likedTracks = emptyList(),
                mode = RecommendationMode.FRESH_30,
                spotifyBlendRatio = 50,
                seed = 999L,
            )

        assertEquals(firstRunA.items, firstRunB.items)
        assertNotEquals(firstRunA.items, secondSeed.items)
        assertFalse(firstRunA.hasMixedBlendSources)
    }
}
