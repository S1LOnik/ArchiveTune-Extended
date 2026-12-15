package moe.rukamori.archivetune.connect

import kotlinx.coroutines.runBlocking
import moe.rukamori.archivetune.innertube.models.Artist
import moe.rukamori.archivetune.innertube.models.SongItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ConnectTrackResolverTest {
    private fun songItem(
        id: String,
        title: String,
        artist: String,
        durationSec: Int? = 213,
    ) = SongItem(
        id = id,
        title = title,
        artists = listOf(Artist(name = artist, id = "UC123")),
        duration = durationSec,
        thumbnail = "https://i.ytimg.com/vi/$id/hqdefault.jpg",
    )

    @Test
    fun `detects spotify and non-11-char IDs as needing resolution`() {
        assertTrue(ConnectTrackResolver.isSpotifyTrack(ConnectTrack(id = "spotify:track:4cOdK2wGLETKBW3PvgPWqT", title = "A", artist = "B", source = "spotify")))
        assertTrue(ConnectTrackResolver.isSpotifyTrack(ConnectTrack(id = "spotify:5GftUIGcWfSieZiDO17lel", title = "A", artist = "B", source = "youtube")))
        assertTrue(ConnectTrackResolver.isSpotifyTrack(ConnectTrack(id = "spotify://5GftUIGcWfSieZiDO17lel", title = "A", artist = "B", source = "youtube")))
        assertTrue(ConnectTrackResolver.isSpotifyTrack(ConnectTrack(id = "sp:abc123", title = "A", artist = "B", source = "youtube")))
        assertTrue(ConnectTrackResolver.isSpotifyTrack(ConnectTrack(id = "4cOdK2wGLETKBW3PvgPWqT", title = "A", artist = "B", source = "spotify")))
        assertTrue(ConnectTrackResolver.needsYouTubeResolution(ConnectTrack(id = "spotify:track:4cOdK2wGLETKBW3PvgPWqT", title = "A", artist = "B", source = "spotify")))
        assertTrue(ConnectTrackResolver.needsYouTubeResolution(ConnectTrack(id = "spotify:5GftUIGcWfSieZiDO17lel", title = "A", artist = "B", source = "youtube")))
        assertTrue(ConnectTrackResolver.needsYouTubeResolution(ConnectTrack(id = "too_short", title = "A", artist = "B", source = "youtube")))
        assertFalse(ConnectTrackResolver.isValidYouTubeVideoId("spotify:track:4cOdK2wGLETKBW3PvgPWqT"))
        assertEquals(
            "spotify:track:5GftUIGcWfSieZiDO17lel",
            ConnectTrack(id = "spotify:5GftUIGcWfSieZiDO17lel", title = "A", artist = "B", source = "spotify").toMediaMetadata().id
        )
    }

    @Test
    fun `preserves valid 11-char youtube videoId without searching`() =
        runBlocking {
            var searchCalled = false
            val resolver =
                ConnectTrackResolver(
                    searchSongs = {
                        searchCalled = true
                        Result.success(emptyList())
                    },
                    searchFallback = {
                        searchCalled = true
                        Result.success(emptyList())
                    },
                )
            val track =
                ConnectTrack(
                    id = "dQw4w9WgXcQ",
                    title = "Never Gonna Give You Up",
                    artist = "Rick Astley",
                    durationMs = 213_000L,
                    source = "spotify",
                )
            val resolved = resolver.resolveToMediaMetadata(track)
            assertNotNull(resolved)
            assertEquals("dQw4w9WgXcQ", resolved!!.id)
            assertFalse(searchCalled)
        }

    @Test
    fun `scores and selects best matching song candidate including unicode titles`() =
        runBlocking {
            val wrong = songItem(id = "WrongId1234", title = "Another Track", artist = "Someone Else", durationSec = 120)
            val right = songItem(id = "RightId1234", title = "Кино - Группа крови", artist = "Кино", durationSec = 285)
            val resolver =
                ConnectTrackResolver(
                    searchSongs = { Result.success(listOf(wrong, right)) },
                    searchFallback = { Result.success(emptyList()) },
                )
            val track =
                ConnectTrack(
                    id = "spotify:track:4cOdK2wGLETKBW3PvgPWqT",
                    title = "Группа крови",
                    artist = "Кино",
                    durationMs = 284_000L,
                    source = "spotify",
                )
            val resolved = resolver.resolveToMediaMetadata(track)
            assertNotNull(resolved)
            assertEquals("RightId1234", resolved!!.id)
        }

    @Test
    fun `falls back to video search when FILTER_SONG returns nothing`() =
        runBlocking {
            val fallbackQueries = mutableListOf<String>()
            val fallbackSong = songItem(id = "Fallback123", title = "Midnight City", artist = "M83", durationSec = 243)
            val resolver =
                ConnectTrackResolver(
                    searchSongs = { Result.success(emptyList()) },
                    searchFallback = { query ->
                        fallbackQueries += query
                        Result.success(listOf(fallbackSong))
                    },
                )
            val track =
                ConnectTrack(
                    id = "sp:midnightcity",
                    title = "Midnight City",
                    artist = "M83",
                    durationMs = 244_000L,
                    source = "spotify",
                )
            val resolved = resolver.resolveToMediaMetadata(track)
            assertNotNull(resolved)
            assertEquals("Fallback123", resolved!!.id)
            assertEquals(listOf("Midnight City M83"), fallbackQueries)
        }

    @Test
    fun `returns null instead of raw spotify id when no candidate matches`() =
        runBlocking {
            val unrelated = songItem(id = "Unrelated11", title = "Completely Different Song", artist = "Unknown Artist", durationSec = 90)
            val resolver =
                ConnectTrackResolver(
                    searchSongs = { Result.success(listOf(unrelated)) },
                    searchFallback = { Result.success(emptyList()) },
                )
            val track =
                ConnectTrack(
                    id = "spotify:track:4cOdK2wGLETKBW3PvgPWqT",
                    title = "Specific Track Title",
                    artist = "Specific Artist Name",
                    durationMs = 210_000L,
                    source = "spotify",
                )
            val resolved = resolver.resolveToMediaMetadata(track)
            assertNull(resolved)
        }
}
