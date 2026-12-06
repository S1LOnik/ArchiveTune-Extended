/*
 * ArchiveTune (2026)
 * © Rukamori — github.com/rukamori
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package moe.rukamori.archivetune.home

import androidx.datastore.preferences.core.preferencesOf
import moe.rukamori.archivetune.constants.DisabledHomeSectionsKey
import moe.rukamori.archivetune.constants.HomeFeedStyleKey
import moe.rukamori.archivetune.constants.HomeHiddenSectionsKey
import moe.rukamori.archivetune.constants.HomeSectionOrderKey
import moe.rukamori.archivetune.spotify.models.SpotifyImage
import moe.rukamori.archivetune.spotify.models.SpotifyPlaylist
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RecommendationEngineTest {
    private data class TestTrack(
        val id: String,
        val title: String,
        val artist: String,
        val source: MixSourceKind,
    )

    private fun historyCandidate(
        index: Int,
        artist: String = "Artist $index",
        title: String = "Song $index",
        source: MixSourceKind =
            when (index % 3) {
                0 -> MixSourceKind.SPOTIFY
                1 -> MixSourceKind.YOUTUBE
                else -> MixSourceKind.OTHER
            },
    ): MixCandidate<TestTrack> {
        val id =
            when (source) {
                MixSourceKind.SPOTIFY -> "spotify:track:sp_$index"
                MixSourceKind.YOUTUBE -> "yt_$index"
                MixSourceKind.OTHER -> "local:$index"
            }
        val track = TestTrack(id = id, title = title, artist = artist, source = source)
        return MixCandidate(
            id = id,
            title = title,
            artistKey = artist.lowercase(),
            source = source,
            item = track,
        )
    }

    private fun speedDialCandidate(
        index: Int,
        source: MixSourceKind,
        artist: String = "${source.name} Artist $index",
        title: String = "${source.name} Title $index",
        weight: Double = 1.0,
        isPinned: Boolean = false,
    ): SpeedDialCandidate<TestTrack> {
        val id =
            when (source) {
                MixSourceKind.SPOTIFY -> "spotify:track:sd_$index"
                MixSourceKind.YOUTUBE -> "yt_sd_$index"
                MixSourceKind.OTHER -> "local:sd_$index"
            }
        val track = TestTrack(id = id, title = title, artist = artist, source = source)
        return SpeedDialCandidate(
            id = id,
            title = title,
            artistKey = artist.lowercase(),
            source = source,
            weight = weight,
            isPinned = isPinned,
            item = track,
        )
    }

    // --- Section 1: Mixes for you (History 30 / 60 / 90) ---

    @Test
    fun `history mixes 30 60 90 builds 3 pages strictly within windows with no cross-page duplicates`() {
        val history = (1..110).map { i -> historyCandidate(index = i) }

        val pages = RecommendationEngine.buildHistoryMixPages(historyTracks = history, seed = 42L)

        assertEquals(3, pages.size)
        assertEquals(listOf(30, 60, 90), pages.map { it.windowSize })
        pages.forEach { page ->
            assertEquals(9, page.items.size)
        }

        val first30Ids = history.take(30).map { it.id }.toSet()
        val first60Ids = history.take(60).map { it.id }.toSet()
        val first90Ids = history.take(90).map { it.id }.toSet()

        assertTrue(pages[0].items.all { it.id in first30Ids })
        assertTrue(pages[1].items.all { it.id in first60Ids })
        assertTrue(pages[2].items.all { it.id in first90Ids })

        val allIds = pages.flatMap { page -> page.items.map { it.id } }
        assertEquals(27, allIds.size)
        assertEquals(27, allIds.distinct().size)
    }

    @Test
    fun `history mixes deduplicates identical tracks across YTM and Spotify sources`() {
        val history =
            buildList {
                for (i in 1..45) {
                    add(
                        historyCandidate(
                            index = i,
                            title = "Shared Track $i",
                            artist = "Shared Artist $i",
                            source = MixSourceKind.SPOTIFY,
                        ),
                    )
                    add(
                        historyCandidate(
                            index = i + 1000,
                            title = "Shared Track $i (Official Video)",
                            artist = "Shared Artist $i",
                            source = MixSourceKind.YOUTUBE,
                        ),
                    )
                }
            }

        val pages = RecommendationEngine.buildHistoryMixPages(historyTracks = history, seed = 99L)
        val allKeys =
            pages.flatMap { page ->
                page.items.map { RecommendationEngine.normalizeTrackKey(it.title, it.artist) }
            }

        assertTrue(allKeys.isNotEmpty())
        assertEquals(allKeys.size, allKeys.distinct().size)
    }

    @Test
    fun `history mixes enforces artist diversity per page when enough distinct artists exist`() {
        val history =
            (1..90).map { i ->
                historyCandidate(index = i, artist = "Artist ${(i - 1) % 15}")
            }

        val pages = RecommendationEngine.buildHistoryMixPages(historyTracks = history, seed = 7L)

        assertEquals(3, pages.size)
        pages.forEach { page ->
            assertEquals(9, page.items.size)
            val distinctArtists = page.items.map { it.artist.lowercase() }.distinct()
            assertEquals(9, distinctArtists.size)
        }
    }

    @Test
    fun `history mixes handles short and empty histories cleanly`() {
        assertTrue(RecommendationEngine.buildHistoryMixPages<TestTrack>(emptyList(), seed = 1L).isEmpty())

        val fiveTracks = (1..5).map { historyCandidate(index = it) }
        val fivePages = RecommendationEngine.buildHistoryMixPages(fiveTracks, seed = 1L)
        assertEquals(1, fivePages.size)
        assertEquals(30, fivePages[0].windowSize)
        assertEquals(5, fivePages[0].items.size)

        val twelveTracks = (1..12).map { historyCandidate(index = it) }
        val twelvePages = RecommendationEngine.buildHistoryMixPages(twelveTracks, seed = 1L)
        assertEquals(2, twelvePages.size)
        assertEquals(9, twelvePages[0].items.size)
        assertEquals(3, twelvePages[1].items.size)
        assertEquals(12, twelvePages.flatMap { it.items }.map { it.id }.distinct().size)
    }

    @Test
    fun `history mixes is deterministic per seed varies across seeds and runs fast`() {
        val history = (1..90).map { historyCandidate(index = it) }

        val runA = RecommendationEngine.buildHistoryMixPages(history, seed = 100L)
        val runB = RecommendationEngine.buildHistoryMixPages(history, seed = 100L)
        val runOther = RecommendationEngine.buildHistoryMixPages(history, seed = 2026L)

        assertEquals(runA, runB)
        assertNotEquals(runA, runOther)

        val startNanos = System.nanoTime()
        repeat(100) { i ->
            val pages = RecommendationEngine.buildHistoryMixPages(history, seed = i.toLong())
            assertEquals(3, pages.size)
        }
        val elapsedMs = (System.nanoTime() - startNanos) / 1_000_000L
        assertTrue("Expected 100 O(N) mix builds to finish under 500ms, took ${elapsedMs}ms", elapsedMs < 500L)
    }

    // --- Section 2: Speed dial (YTM + Spotify semi-random 3x3 x 3 pages) ---

    @Test
    fun `speed dial builds 3 pages of 9 unique tiles blending YTM and Spotify`() {
        val ytm = (1..30).map { i -> speedDialCandidate(index = i, source = MixSourceKind.YOUTUBE, weight = 1.6) }
        val spotify = (1..30).map { i -> speedDialCandidate(index = i, source = MixSourceKind.SPOTIFY, weight = 1.4) }

        val pages = RecommendationEngine.buildSpeedDialPages(candidates = ytm + spotify, seed = 55L)

        assertEquals(3, pages.size)
        pages.forEach { page ->
            assertEquals(9, page.size)
            assertTrue("Each page should contain YTM tiles", page.any { it.source == MixSourceKind.YOUTUBE })
            assertTrue("Each page should contain Spotify tiles", page.any { it.source == MixSourceKind.SPOTIFY })
        }

        val allIds = pages.flatten().map { it.id }
        assertEquals(27, allIds.size)
        assertEquals(27, allIds.distinct().size)
    }

    @Test
    fun `speed dial varies across seeds and is deterministic for the same seed`() {
        val candidates =
            (1..25).map { speedDialCandidate(index = it, source = MixSourceKind.YOUTUBE) } +
                (1..25).map { speedDialCandidate(index = it, source = MixSourceKind.SPOTIFY) }

        val runA = RecommendationEngine.buildSpeedDialPages(candidates, seed = 1234L)
        val runB = RecommendationEngine.buildSpeedDialPages(candidates, seed = 1234L)
        val runC = RecommendationEngine.buildSpeedDialPages(candidates, seed = 9876L)

        assertEquals(runA, runB)
        assertNotEquals(runA, runC)
    }

    @Test
    fun `speed dial places pinned items first and deduplicates overlapping tracks`() {
        val pinned =
            (1..3).map { i ->
                speedDialCandidate(
                    index = i,
                    source = MixSourceKind.YOUTUBE,
                    title = "Pinned $i",
                    artist = "Pinned Artist $i",
                    weight = 3.0,
                    isPinned = true,
                )
            }
        val overlappingYtm =
            (10..30).map { i ->
                speedDialCandidate(
                    index = i,
                    source = MixSourceKind.YOUTUBE,
                    title = "Overlap Song $i",
                    artist = "Overlap Artist $i",
                    weight = 1.5,
                )
            }
        val overlappingSpotify =
            (10..30).map { i ->
                speedDialCandidate(
                    index = i,
                    source = MixSourceKind.SPOTIFY,
                    title = "Overlap Song $i (Official Audio)",
                    artist = "Overlap Artist $i",
                    weight = 1.4,
                )
            }
        val extraSpotify =
            (50..70).map { i ->
                speedDialCandidate(
                    index = i,
                    source = MixSourceKind.SPOTIFY,
                    title = "Spotify Only $i",
                    artist = "Spotify Artist $i",
                    weight = 1.4,
                )
            }

        val pages =
            RecommendationEngine.buildSpeedDialPages(
                candidates = pinned + overlappingYtm + overlappingSpotify + extraSpotify,
                seed = 77L,
            )

        assertEquals(3, pages.size)
        assertEquals(pinned.map { it.id }, pages[0].take(3).map { it.id })

        val allItems = pages.flatten()
        assertEquals(27, allItems.size)
        assertEquals(27, allItems.map { it.id }.distinct().size)
        val normalizedKeys = allItems.map { RecommendationEngine.normalizeTrackKey(it.title, it.artist) }
        assertEquals(27, normalizedKeys.distinct().size)
    }

    @Test
    fun `speed dial falls back cleanly when only one source or no items exist`() {
        assertTrue(RecommendationEngine.buildSpeedDialPages<TestTrack>(emptyList(), seed = 1L).isEmpty())

        val ytmOnly = (1..30).map { speedDialCandidate(index = it, source = MixSourceKind.YOUTUBE) }
        val ytmPages = RecommendationEngine.buildSpeedDialPages(ytmOnly, seed = 11L)
        assertEquals(3, ytmPages.size)
        assertEquals(27, ytmPages.flatten().map { it.id }.distinct().size)
        assertTrue(ytmPages.flatten().all { it.source == MixSourceKind.YOUTUBE })

        val spotifyOnly = (1..30).map { speedDialCandidate(index = it, source = MixSourceKind.SPOTIFY) }
        val spotifyPages = RecommendationEngine.buildSpeedDialPages(spotifyOnly, seed = 11L)
        assertEquals(3, spotifyPages.size)
        assertEquals(27, spotifyPages.flatten().map { it.id }.distinct().size)
        assertTrue(spotifyPages.flatten().all { it.source == MixSourceKind.SPOTIFY })
    }

    @Test
    fun `speed dial weighted sampling favors higher weight items over repeated seeds`() {
        val highWeight =
            (1..15).map { i ->
                speedDialCandidate(index = i, source = MixSourceKind.YOUTUBE, weight = 4.0)
            }
        val lowWeight =
            (16..60).map { i ->
                speedDialCandidate(index = i, source = MixSourceKind.YOUTUBE, weight = 0.25)
            }
        val highIds = highWeight.map { it.id }.toSet()
        val lowIds = lowWeight.map { it.id }.toSet()

        var highHits = 0
        var lowHits = 0
        for (seed in 1L..25L) {
            val firstPage = RecommendationEngine.buildSpeedDialPages(highWeight + lowWeight, seed = seed, pageCount = 1).first()
            highHits += firstPage.count { it.id in highIds }
            lowHits += firstPage.count { it.id in lowIds }
        }

        assertTrue("Expected high-weight candidates ($highHits) to be sampled more than low-weight ($lowHits)", highHits > lowHits)
    }

    // --- Customize Home section config ---

    @Test
    fun `speed dial uses artwork before filling remaining slots with fallback tiles`() {
        val artless = speedDialCandidate(1, MixSourceKind.SPOTIFY, weight = 100.0).copy(hasArtwork = false)
        val withArtwork = speedDialCandidate(2, MixSourceKind.YOUTUBE)
        val duplicate =
            speedDialCandidate(4, MixSourceKind.SPOTIFY, title = withArtwork.title, artist = withArtwork.item.artist, weight = 100.0)
                .copy(hasArtwork = false)
        val pinned = speedDialCandidate(3, MixSourceKind.SPOTIFY, isPinned = true).copy(hasArtwork = false)

        assertEquals(
            listOf(listOf(pinned.item, withArtwork.item), listOf(artless.item)),
            RecommendationEngine.buildSpeedDialPages(listOf(duplicate, withArtwork, pinned, artless), seed = 12L, pageSize = 2),
        )
    }

    @Test
    fun `speed dial playlist uses the first valid Spotify image`() {
        val imageId = "a".repeat(40)
        val images = listOf(SpotifyImage(""), SpotifyImage("spotify:image:invalid"), SpotifyImage("spotify:image:$imageId"))
        val tile = HomeSpeedDialItem.SpotifyPlaylistTile(SpotifyPlaylist(images = images))

        assertEquals("https://i.scdn.co/image/$imageId", tile.artworkUrl)
        assertEquals("https://i.scdn.co/image/$imageId", normalizeSpeedDialArtworkUrl("//i.scdn.co/image/$imageId"))
    }

    @Test
    fun `legacy order and visibility apply across layouts and explicit visibility overrides legacy hidden sections`() {
        val order = HomeSectionOrderKey to "speed_dial,quick_picks,mix_pages,unknown"
        val hidden = HomeHiddenSectionsKey to setOf("speed_dial")
        val style = HomeFeedStyleKey to "COVERS"
        val legacy = preferencesOf(order, hidden, style).readHomeSectionsConfig()
        val reenabled = preferencesOf(order, hidden, style, DisabledHomeSectionsKey to "").readHomeSectionsConfig()

        assertEquals(listOf(HomeSection.SPEED_DIAL, HomeSection.QUICK_PICKS, HomeSection.MIXES_FOR_YOU), legacy.order.take(3))
        assertEquals(HomeSection.entries.size, legacy.order.size)
        assertFalse(legacy.isEnabled(HomeSection.SPEED_DIAL))
        assertTrue(legacy.isEnabled(HomeSection.MIXES_FOR_YOU))
        assertTrue(reenabled.isEnabled(HomeSection.SPEED_DIAL))
        assertEquals(HomeSection.QUICK_PICKS, preferencesOf(style).readHomeSectionsConfig().order.first())
    }

    @Test
    fun `home sections config enables both Mixes for you and Speed dial by default`() {
        val defaults = HomeSectionsConfig()

        assertTrue(defaults.isEnabled(HomeSection.MIXES_FOR_YOU))
        assertTrue(defaults.isEnabled(HomeSection.SPEED_DIAL))
        assertEquals(HomeSection.MIXES_FOR_YOU, defaults.enabledOrder[0])
        assertEquals(HomeSection.SPEED_DIAL, defaults.enabledOrder[1])
    }

    @Test
    fun `home sections config round-trips custom order and independent toggles`() {
        val customOrder =
            listOf(
                HomeSection.SPEED_DIAL,
                HomeSection.QUICK_PICKS,
                HomeSection.MIXES_FOR_YOU,
            )
        val serializedOrder = serializeHomeSectionOrder(customOrder)
        val parsedOrder = parseHomeSectionOrder(serializedOrder)
        assertEquals(HomeSection.SPEED_DIAL, parsedOrder[0])
        assertEquals(HomeSection.QUICK_PICKS, parsedOrder[1])
        assertEquals(HomeSection.MIXES_FOR_YOU, parsedOrder[2])
        assertEquals(HomeSection.entries.size, parsedOrder.size)

        val disabled = setOf(HomeSection.MIXES_FOR_YOU, HomeSection.COMMUNITY)
        val parsedDisabled = parseDisabledHomeSections(serializeDisabledHomeSections(disabled))
        assertEquals(disabled, parsedDisabled)

        val config = HomeSectionsConfig(order = parsedOrder, disabled = parsedDisabled)
        assertFalse(config.isEnabled(HomeSection.MIXES_FOR_YOU))
        assertTrue(config.isEnabled(HomeSection.SPEED_DIAL))
        assertFalse(HomeSection.MIXES_FOR_YOU in config.enabledOrder)
        assertTrue(HomeSection.SPEED_DIAL in config.enabledOrder)
    }
}
