/*
 * ArchiveTune (2026)
 * © Rukamori — github.com/rukamori
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package moe.rukamori.archivetune.playback.fallback

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

// [FIX-ZCODE] Wave 9: unit tests for the fallback matrix routing rules.
class UniversalFallbackMatrixTest {
    @Test
    fun `detectSourceOf routes spotify media ids to SPOTIFY`() {
        assertEquals(AudioSourceKind.SPOTIFY, UniversalFallbackMatrix.detectSourceOf("spotify:track:abc123"))
        assertEquals(AudioSourceKind.SPOTIFY, UniversalFallbackMatrix.detectSourceOf("spotify//track/abc123"))
    }

    @Test
    fun `detectSourceOf routes soundcloud media ids to SOUNDCLOUD`() {
        assertEquals(AudioSourceKind.SOUNDCLOUD, UniversalFallbackMatrix.detectSourceOf("soundcloud:tracks:12345"))
        assertEquals(AudioSourceKind.SOUNDCLOUD, UniversalFallbackMatrix.detectSourceOf("soundcloud:tracks:12345?query=1"))
        assertEquals(AudioSourceKind.SOUNDCLOUD, UniversalFallbackMatrix.detectSourceOf("soundcloud-hls:AbCdEf"))
        assertEquals(
            AudioSourceKind.SOUNDCLOUD,
            UniversalFallbackMatrix.detectSourceOf("https://cf-media.sndcdn.com/stream/abc?_archivetune_soundcloud=1"),
        )
        assertEquals(
            AudioSourceKind.SOUNDCLOUD,
            UniversalFallbackMatrix.detectSourceOf("https://soundcloud.com/artist/track"),
        )
    }

    @Test
    fun `detectSourceOf routes everything else to YOUTUBE`() {
        assertEquals(AudioSourceKind.YOUTUBE, UniversalFallbackMatrix.detectSourceOf("dQw4w9WgXcQ"))
        assertEquals(AudioSourceKind.YOUTUBE, UniversalFallbackMatrix.detectSourceOf(""))
        assertEquals(AudioSourceKind.YOUTUBE, UniversalFallbackMatrix.detectSourceOf("local:song123"))
    }

    @Test
    fun `soundcloud ids are not misclassified as spotify`() {
        assertEquals(AudioSourceKind.SOUNDCLOUD, UniversalFallbackMatrix.detectSourceOf("soundcloud:tracks:1"))
    }

    @Test
    fun `fallback preserves source preference when Spotify is available`() {
        assertEquals(
            listOf(AudioSourceKind.YOUTUBE, AudioSourceKind.SOUNDCLOUD),
            UniversalFallbackMatrix.fallbackSources(AudioSourceKind.SPOTIFY, true),
        )
        assertEquals(
            listOf(AudioSourceKind.SPOTIFY, AudioSourceKind.SOUNDCLOUD),
            UniversalFallbackMatrix.fallbackSources(AudioSourceKind.YOUTUBE, true),
        )
        assertEquals(
            listOf(AudioSourceKind.SPOTIFY, AudioSourceKind.YOUTUBE),
            UniversalFallbackMatrix.fallbackSources(AudioSourceKind.SOUNDCLOUD, true),
        )
    }

    @Test
    fun `fallback skips Spotify without an active session`() {
        assertEquals(
            listOf(AudioSourceKind.SOUNDCLOUD),
            UniversalFallbackMatrix.fallbackSources(AudioSourceKind.YOUTUBE, false),
        )
        assertEquals(
            listOf(AudioSourceKind.YOUTUBE),
            UniversalFallbackMatrix.fallbackSources(AudioSourceKind.SOUNDCLOUD, false),
        )
    }

    @Test
    fun `fallbackSources excludes already failed sources and terminates without ping-pong loop`() {
        // Spotify fails -> tries YouTube, SoundCloud
        val afterSpotify = UniversalFallbackMatrix.fallbackSources(
            failedSource = AudioSourceKind.SPOTIFY,
            spotifyAvailable = true,
            excludedSources = setOf(AudioSourceKind.SPOTIFY),
        )
        assertEquals(listOf(AudioSourceKind.YOUTUBE, AudioSourceKind.SOUNDCLOUD), afterSpotify)

        // YouTube replacement also fails -> must NOT loop back to Spotify; only SoundCloud remains
        val afterYoutube = UniversalFallbackMatrix.fallbackSources(
            failedSource = AudioSourceKind.YOUTUBE,
            spotifyAvailable = true,
            excludedSources = setOf(AudioSourceKind.SPOTIFY, AudioSourceKind.YOUTUBE),
        )
        assertEquals(listOf(AudioSourceKind.SOUNDCLOUD), afterYoutube)

        // SoundCloud replacement also fails -> exhausted, empty list terminates fallback
        val afterSoundCloud = UniversalFallbackMatrix.fallbackSources(
            failedSource = AudioSourceKind.SOUNDCLOUD,
            spotifyAvailable = true,
            excludedSources = setOf(AudioSourceKind.SPOTIFY, AudioSourceKind.YOUTUBE, AudioSourceKind.SOUNDCLOUD),
        )
        assertTrue(afterSoundCloud.isEmpty())
    }

    @Test
    fun `FallbackAttemptTracker prevents Spotify-YouTube-SoundCloud ping-pong across transitions`() {
        val tracker = FallbackAttemptTracker()

        val first = tracker.beginAttempt("spotify:track:abc")
        assertEquals(setOf(AudioSourceKind.SPOTIFY), first.excludedSources)
        assertEquals(setOf("spotify:track:abc"), first.excludedMediaIds)

        tracker.recordReplacement("spotify:track:abc", "yt123", AudioSourceKind.YOUTUBE)
        // MediaItem transition caused by replaceMediaItem keeps the active chain
        tracker.onMediaItemChanged("yt123")

        val second = tracker.beginAttempt("yt123")
        assertEquals(setOf(AudioSourceKind.SPOTIFY, AudioSourceKind.YOUTUBE), second.excludedSources)
        assertEquals(setOf("spotify:track:abc", "yt123"), second.excludedMediaIds)

        val scUri = "https://cf-media.sndcdn.com/stream/audio?_archivetune_soundcloud=1"
        tracker.recordReplacement("yt123", scUri, AudioSourceKind.SOUNDCLOUD)
        tracker.onMediaItemChanged(scUri)

        val third = tracker.beginAttempt(scUri)
        assertEquals(
            setOf(AudioSourceKind.SPOTIFY, AudioSourceKind.YOUTUBE, AudioSourceKind.SOUNDCLOUD),
            third.excludedSources,
        )
        assertEquals(setOf("spotify:track:abc", "yt123", scUri), third.excludedMediaIds)

        // Advancing to a completely different user-selected track resets the tracker
        tracker.onMediaItemChanged("ytNextTrack")
        val fresh = tracker.beginAttempt("ytNextTrack")
        assertEquals(setOf(AudioSourceKind.YOUTUBE), fresh.excludedSources)
        assertEquals(setOf("ytNextTrack"), fresh.excludedMediaIds)
    }

    @Test
    fun `canApplyReplacement rejects stale fallback when track or error changed`() {
        assertTrue(
            FallbackAttemptTracker.canApplyReplacement(
                currentMediaId = "spotify:track:abc",
                failedMediaId = "spotify:track:abc",
                currentIndex = 1,
                mediaItemCount = 3,
                mediaIdAtCurrentIndex = "spotify:track:abc",
                errorStillActive = true,
            ),
        )
        // User skipped to another track while fallback network search was in flight
        assertFalse(
            FallbackAttemptTracker.canApplyReplacement(
                currentMediaId = "ytOther",
                failedMediaId = "spotify:track:abc",
                currentIndex = 2,
                mediaItemCount = 3,
                mediaIdAtCurrentIndex = "ytOther",
                errorStillActive = true,
            ),
        )
        // Error was already cleared / recovered
        assertFalse(
            FallbackAttemptTracker.canApplyReplacement(
                currentMediaId = "spotify:track:abc",
                failedMediaId = "spotify:track:abc",
                currentIndex = 1,
                mediaItemCount = 3,
                mediaIdAtCurrentIndex = "spotify:track:abc",
                errorStillActive = false,
            ),
        )
        // Index out of bounds (queue cleared)
        assertFalse(
            FallbackAttemptTracker.canApplyReplacement(
                currentMediaId = null,
                failedMediaId = "spotify:track:abc",
                currentIndex = -1,
                mediaItemCount = 0,
                mediaIdAtCurrentIndex = null,
                errorStillActive = true,
            ),
        )
    }

    @Test
    fun `fallback result carries source and metadata`() {
        val result =
            FallbackResult(
                newMediaId = "spotify:track:abc",
                source = AudioSourceKind.SPOTIFY,
                preservedMetadata = buildPreservedMetadata(),
                statusMessage = "Стрим переключен на Spotify",
            )
        assertEquals(AudioSourceKind.SPOTIFY, result.source)
        assertEquals("spotify:track:abc", result.newMediaId)
        assertEquals("Test Song", result.preservedMetadata.title)
        assertFalse(result.statusMessage.isBlank())
    }

    @Test
    fun `isCandidateAcceptable rejects original mix when youtube track is hardstyle`() {
        val original = buildPreservedMetadata().copy(title = "Denzel Curry - Ultimate (Hardstyle Remix)", duration = 180)
        val spotifyOrig = moe.rukamori.archivetune.spotify.models.SpotifyTrack(
            id = "123",
            name = "Ultimate - Original Mix",
            artists = listOf(moe.rukamori.archivetune.spotify.models.SpotifySimpleArtist("a1", "Denzel Curry")),
            album = moe.rukamori.archivetune.spotify.models.SpotifySimpleAlbum("alb1", "Imperial"),
            durationMs = 180_000,
        )
        assertFalse(UniversalFallbackMatrix.isCandidateAcceptable(original, spotifyOrig, isMaxQuality = true))
        assertFalse(UniversalFallbackMatrix.isCandidateAcceptable(original, spotifyOrig, isMaxQuality = false))
    }

    @Test
    fun `isCandidateAcceptable accepts candidate when both are hardstyle`() {
        val original = buildPreservedMetadata().copy(title = "Showtek - FTS (Hardstyle Edit)", duration = 180)
        val spotifyHardstyle = moe.rukamori.archivetune.spotify.models.SpotifyTrack(
            id = "124",
            name = "FTS (Hardstyle Edit)",
            artists = listOf(moe.rukamori.archivetune.spotify.models.SpotifySimpleArtist("a2", "Showtek")),
            album = moe.rukamori.archivetune.spotify.models.SpotifySimpleAlbum("alb2", "Hardstyle"),
            durationMs = 182_000,
        )
        assertTrue(UniversalFallbackMatrix.isCandidateAcceptable(original, spotifyHardstyle, isMaxQuality = true))
        assertTrue(UniversalFallbackMatrix.isCandidateAcceptable(original, spotifyHardstyle, isMaxQuality = false))
    }

    @Test
    fun `isCandidateAcceptable rejects remix candidate when original is clean standard track`() {
        val original = buildPreservedMetadata().copy(title = "The Weeknd - Blinding Lights", duration = 200)
        val spotifyRemix = moe.rukamori.archivetune.spotify.models.SpotifyTrack(
            id = "125",
            name = "Blinding Lights (Major Lazer Remix)",
            artists = listOf(moe.rukamori.archivetune.spotify.models.SpotifySimpleArtist("a3", "The Weeknd")),
            album = moe.rukamori.archivetune.spotify.models.SpotifySimpleAlbum("alb3", "After Hours"),
            durationMs = 200_000,
        )
        assertFalse(UniversalFallbackMatrix.isCandidateAcceptable(original, spotifyRemix, isMaxQuality = true))
        assertFalse(UniversalFallbackMatrix.isCandidateAcceptable(original, spotifyRemix, isMaxQuality = false))
    }

    @Test
    fun `isCandidateAcceptable rejects candidate when duration diverges significantly`() {
        val original = buildPreservedMetadata().copy(title = "Standard Track", duration = 200)
        val spotifyTooLong = moe.rukamori.archivetune.spotify.models.SpotifyTrack(
            id = "126",
            name = "Standard Track",
            artists = listOf(moe.rukamori.archivetune.spotify.models.SpotifySimpleArtist("a4", "Artist")),
            album = moe.rukamori.archivetune.spotify.models.SpotifySimpleAlbum("alb4", "Album"),
            durationMs = 260_000, // 60s diff
        )
        assertFalse(UniversalFallbackMatrix.isCandidateAcceptable(original, spotifyTooLong, isMaxQuality = true))
        assertFalse(UniversalFallbackMatrix.isCandidateAcceptable(original, spotifyTooLong, isMaxQuality = false))
    }

    private fun buildPreservedMetadata() =
        moe.rukamori.archivetune.models.MediaMetadata(
            id = "spotify:track:abc",
            title = "Test Song",
            artists = listOf(moe.rukamori.archivetune.models.MediaMetadata.Artist(id = null, name = "Test Artist")),
            duration = 180,
        )
}
