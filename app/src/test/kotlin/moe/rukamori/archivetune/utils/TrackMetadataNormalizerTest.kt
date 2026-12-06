/*
 * ArchiveTune (2026)
 * © Rukamori — github.com/rukamori
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package moe.rukamori.archivetune.utils

import moe.rukamori.archivetune.db.entities.Artist
import moe.rukamori.archivetune.db.entities.ArtistEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TrackMetadataNormalizerTest {
    @Test
    fun `cleanArtistName strips topic vevo and official channel suffixes`() {
        assertEquals("Daft Punk", TrackMetadataNormalizer.cleanArtistName("Daft Punk - Topic"))
        assertEquals("TheWeeknd", TrackMetadataNormalizer.cleanArtistName("TheWeekndVEVO"))
        assertEquals("Taylor Swift", TrackMetadataNormalizer.cleanArtistName("Taylor Swift Official Artist Channel"))
        assertEquals("AURORA", TrackMetadataNormalizer.cleanArtistName("AURORA - Official"))
    }

    @Test
    fun `isUnknownArtist identifies placeholders cleanly`() {
        assertTrue(TrackMetadataNormalizer.isUnknownArtist(null))
        assertTrue(TrackMetadataNormalizer.isUnknownArtist(""))
        assertTrue(TrackMetadataNormalizer.isUnknownArtist("Unknown Artist"))
        assertTrue(TrackMetadataNormalizer.isUnknownArtist("Various Artists"))
        assertFalse(TrackMetadataNormalizer.isUnknownArtist("Kino"))
    }

    @Test
    fun `cleanTrackTitleAndArtist parses dash title when artist missing and strips noise`() {
        val parsed =
            TrackMetadataNormalizer.cleanTrackTitleAndArtist(
                rawTitle = "Кино - Группа крови (Official Video)",
                rawArtist = "Unknown Artist",
            )

        assertEquals("Группа крови", parsed.title)
        assertEquals("Кино", parsed.artistDisplay)
        assertEquals(listOf("Кино"), parsed.artists)

        val redundant =
            TrackMetadataNormalizer.cleanTrackTitleAndArtist(
                rawTitle = "Linkin Park - Numb [Lyrics]",
                rawArtist = "Linkin Park - Topic",
            )
        assertEquals("Numb", redundant.title)
        assertEquals("Linkin Park", redundant.artistDisplay)
    }

    @Test
    fun `deduplicateArtists merges case topic and diacritic duplicates`() {
        val artists =
            listOf(
                Artist(
                    artist = ArtistEntity(id = "UC123", name = "Daft Punk - Topic", thumbnailUrl = "https://img/dp.jpg"),
                    songCount = 5,
                    timeListened = 1200,
                ),
                Artist(
                    artist = ArtistEntity(id = "sp:artist:daft", name = "daft punk", thumbnailUrl = null),
                    songCount = 3,
                    timeListened = 800,
                ),
                Artist(
                    artist = ArtistEntity(id = "unknown", name = "Unknown Artist"),
                    songCount = 2,
                    timeListened = 500,
                ),
                Artist(
                    artist = ArtistEntity(id = "sp:artist:justice", name = "Justice", thumbnailUrl = null),
                    songCount = 2,
                    timeListened = 400,
                ),
            )

        val deduped = TrackMetadataNormalizer.deduplicateArtists(artists)

        assertEquals(2, deduped.size)
        val first = deduped.first()
        assertEquals("Daft Punk", first.artist.name)
        assertEquals(8, first.songCount)
        assertEquals(2000, first.timeListened)
        assertEquals("Justice", deduped[1].artist.name)
    }
}
