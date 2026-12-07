/*
 * ArchiveTune (2026)
 * © Rukamori — github.com/rukamori
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package moe.rukamori.archivetune.viewmodels

import moe.rukamori.archivetune.db.entities.Album
import moe.rukamori.archivetune.db.entities.AlbumEntity
import moe.rukamori.archivetune.db.entities.Artist
import moe.rukamori.archivetune.db.entities.ArtistEntity
import moe.rukamori.archivetune.db.entities.SongArtistTuple
import moe.rukamori.archivetune.db.entities.SongWithStats
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime

class StatsOptimizationTest {
    @Test
    fun `groupArtistNames aggregates ordered multi-artist tuples and skips blanks`() {
        val tuples =
            listOf(
                SongArtistTuple(songId = "s1", artistName = "  Daft Punk "),
                SongArtistTuple(songId = "s1", artistName = "Pharrell Williams"),
                SongArtistTuple(songId = "s2", artistName = "   "),
                SongArtistTuple(songId = "s2", artistName = "Kino"),
                SongArtistTuple(songId = "s3", artistName = ""),
            )

        val grouped = StatsDataProcessor.groupArtistNames(tuples)

        assertEquals(2, grouped.size)
        assertEquals("Daft Punk, Pharrell Williams", grouped["s1"])
        assertEquals("Kino", grouped["s2"])
        assertFalse(grouped.containsKey("s3"))
    }

    @Test
    fun `processRankedSongs normalizes titles and extracts missing artist once per track`() {
        val ranked =
            listOf(
                SongWithStats(
                    id = "trk_1",
                    title = "Кино - Группа крови (Official Video)",
                    thumbnailUrl = "https://img.example/1.jpg",
                    songCountListened = 12,
                    timeListened = 240_000L,
                ),
                SongWithStats(
                    id = "trk_2",
                    title = "Instant Crush (Official Audio)",
                    thumbnailUrl = null,
                    songCountListened = 8,
                    timeListened = 190_000L,
                ),
            )
        val rawArtists =
            mapOf(
                "trk_1" to "Unknown Artist",
                "trk_2" to "Daft Punk - Topic",
            )

        val processed = StatsDataProcessor.processRankedSongs(ranked, rawArtists)

        assertEquals(2, processed.rankedSongs.size)
        assertEquals("Группа крови", processed.rankedSongs[0].title)
        assertEquals("Кино", processed.songArtistsById["trk_1"])
        assertEquals("Instant Crush", processed.rankedSongs[1].title)
        assertEquals("Daft Punk", processed.songArtistsById["trk_2"])
    }

    @Test
    fun `selectVisibleRankedSongs bounds collapsed state to 5 and returns full list when expanded`() {
        val allSongs =
            (1..420).map { index ->
                SongWithStats(
                    id = "song_$index",
                    title = "Song $index",
                    thumbnailUrl = null,
                    songCountListened = 500 - index,
                    timeListened = (500 - index) * 180_000L,
                )
            }

        val collapsed = StatsDataProcessor.selectVisibleRankedSongs(allSongs, expanded = false)
        val expanded = StatsDataProcessor.selectVisibleRankedSongs(allSongs, expanded = true)

        assertEquals(StatsDataProcessor.COLLAPSED_SONG_COUNT, collapsed.size)
        assertEquals("song_1", collapsed.first().id)
        assertEquals("song_5", collapsed.last().id)
        assertEquals(420, expanded.size)
        assertEquals("song_420", expanded.last().id)
    }

    @Test
    fun `selectArtistRefreshCandidates skips attempted fresh local artists and enforces batch cap`() {
        val now = LocalDateTime.of(2026, 12, 7, 12, 0)
        val staleTime = now.minusDays(15)
        val freshTime = now.minusDays(2)

        val candidatesInput =
            buildList {
                add(
                    Artist(
                        artist =
                            ArtistEntity(
                                id = "UC_attempted",
                                name = "Attempted",
                                thumbnailUrl = null,
                                lastUpdateTime = staleTime,
                            ),
                        songCount = 5,
                    ),
                )
                add(
                    Artist(
                        artist =
                            ArtistEntity(
                                id = "local_artist",
                                name = "Local",
                                thumbnailUrl = null,
                                lastUpdateTime = staleTime,
                                isLocal = true,
                            ),
                        songCount = 5,
                    ),
                )
                add(
                    Artist(
                        artist =
                            ArtistEntity(
                                id = "UC_fresh",
                                name = "Fresh",
                                thumbnailUrl = "https://img.example/a.jpg",
                                lastUpdateTime = freshTime,
                            ),
                        songCount = 5,
                    ),
                )
                repeat(25) { i ->
                    add(
                        Artist(
                            artist =
                                ArtistEntity(
                                    id = "UC_stale_$i",
                                    name = "Artist $i",
                                    thumbnailUrl = "https://img.example/$i.jpg",
                                    lastUpdateTime = staleTime,
                                ),
                            songCount = 10,
                        ),
                    )
                }
            }

        val selected =
            StatsDataProcessor.selectArtistRefreshCandidates(
                artists = candidatesInput,
                alreadyAttemptedIds = setOf("UC_attempted"),
                now = now,
            )

        assertEquals(StatsDataProcessor.MAX_METADATA_REFRESH_BATCH, selected.size)
        assertTrue(selected.none { it.id == "UC_attempted" || it.id == "local_artist" || it.id == "UC_fresh" })
        assertEquals("UC_stale_0", selected.first().id)
    }

    @Test
    fun `selectAlbumRefreshCandidates filters zero songCount skips attempted and caps batch`() {
        val albumsInput =
            buildList {
                add(
                    Album(
                        album = AlbumEntity(id = "MPRE_done", title = "Done", songCount = 12, duration = 2000),
                    ),
                )
                add(
                    Album(
                        album = AlbumEntity(id = "MPRE_attempted", title = "Attempted", songCount = 0, duration = 0),
                    ),
                )
                repeat(20) { i ->
                    add(
                        Album(
                            album = AlbumEntity(id = "MPRE_need_$i", title = "Album $i", songCount = 0, duration = 0),
                        ),
                    )
                }
            }

        val selected =
            StatsDataProcessor.selectAlbumRefreshCandidates(
                albums = albumsInput,
                alreadyAttemptedIds = setOf("MPRE_attempted"),
            )

        assertEquals(StatsDataProcessor.MAX_METADATA_REFRESH_BATCH, selected.size)
        assertTrue(selected.none { it.id == "MPRE_done" || it.id == "MPRE_attempted" })
        assertEquals("MPRE_need_0", selected.first().id)
    }

    @Test
    fun `processing 1000 ranked songs and 1500 artist tuples preserves ranking and mappings`() {
        val tuples =
            ArrayList<SongArtistTuple>(1500).apply {
                for (i in 0 until 1000) {
                    val id = "id_$i"
                    add(SongArtistTuple(songId = id, artistName = "Artist $i - Topic"))
                    if (i % 2 == 0) {
                        add(SongArtistTuple(songId = id, artistName = "Featured $i"))
                    }
                }
            }
        val rankedSongs =
            (0 until 1000).map { i ->
                SongWithStats(
                    id = "id_$i",
                    title = "Track Title $i (Official Audio)",
                    thumbnailUrl = "https://lh3.googleusercontent.com/thumb_$i",
                    songCountListened = 1000 - i,
                    timeListened = (1000L - i) * 60_000L,
                )
            }

        val grouped = StatsDataProcessor.groupArtistNames(tuples)
        val processed = StatsDataProcessor.processRankedSongs(rankedSongs, grouped)

        assertEquals(1000, processed.rankedSongs.size)
        assertEquals(1000, processed.songArtistsById.size)
        assertEquals("Track Title 0", processed.rankedSongs[0].title)
        assertEquals("Artist 0, Featured 0", processed.songArtistsById["id_0"])
        assertEquals("Artist 1", processed.songArtistsById["id_1"])
    }
}
