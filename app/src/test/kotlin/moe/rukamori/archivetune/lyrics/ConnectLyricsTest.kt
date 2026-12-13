package moe.rukamori.archivetune.lyrics

import kotlinx.coroutines.runBlocking
import moe.rukamori.archivetune.connect.ConnectTrack
import moe.rukamori.archivetune.connect.ConnectTrackResolver
import moe.rukamori.archivetune.connect.toMediaMetadata
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ConnectLyricsTest {
    private val video = "aB_4-6789Xy"
    private val track = ConnectTrack("yt:$video", "[NIGHTCORE] 21", "scary vamp", durationMs = 120000)

    @Test
    fun connectKeepsVideoAndMetadataWithoutSearching() = runBlocking {
        val resolver = ConnectTrackResolver(
            searchSongs = { error("Unexpected song search") },
            searchFallback = { error("Unexpected video search") },
        )
        val metadata = requireNotNull(resolver.resolveToMediaMetadata(track))
        assertEquals(video, metadata.id)
        assertEquals(track.title, metadata.title)
        assertEquals(track.artist, metadata.artists.single().name)
        val requested = identity(metadata, null)
        val lookup = GithubLyricsLookup(requested)
        assertEquals(track.id, lookup.keys.first())
        assertTrue(lookup.accepts(track.id, requested.copy(title = "21", artist = "Millionaires")))
    }

    @Test
    fun archiveCanonicalizesIdsEvenWhenMetadataBypassesResolver() {
        val metadata = track.toMediaMetadata()
        for (id in listOf(video, "yt:$video", " YT: $video ", "  $video ")) {
            assertEquals(id, listOf(track.id), identity(metadata.copy(id = id), null).keys)
        }
    }

    @Test
    fun archiveNeverTruncatesOrMislabelsOtherIds() {
        val metadata = track.toMediaMetadata()
        for (id in listOf("", "yt:", "yt:short", "yt:${video}x", "yt:yt:$video", "sp:$video", "aB_4/6789Xy")) {
            assertTrue(id, identity(metadata.copy(id = id), null).keys.isEmpty())
            assertTrue(id, ConnectTrackResolver.needsYouTubeResolution(track.copy(id = id)))
        }
        val spotify = "sp:4cOdK2wGLETKBW3PvgPWqT"
        assertEquals(listOf(spotify), identity(metadata.copy(id = spotify), null).keys)
    }
}
