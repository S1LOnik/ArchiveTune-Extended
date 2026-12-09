package moe.rukamori.archivetune.connect

import org.junit.Assert.assertEquals
import org.junit.Test

class UnifiedHistoryCoreTest {
    @Test
    fun `normalizeHistoryTrackKey strips suffixes and topic while preserving cyrillic`() {
        val a = UnifiedHistoryCore.normalizeHistoryTrackKey("Ночной Город (Official Video)", "Кино - Topic")
        val b = UnifiedHistoryCore.normalizeHistoryTrackKey("ночной город [Explicit]", "Кино")
        assertEquals(a, b)
    }

    @Test
    fun `mergeRemoteHistory deduplicates spotify and youtube within 120s`() {
        val base = 1_700_000_000_000L
        val merged =
            UnifiedHistoryCore.mergeRemoteHistory(
                spotifyItems =
                    listOf(
                        UnifiedPlayEvent(
                            id = "sp1",
                            source = UnifiedHistorySource.SPOTIFY,
                            deviceKind = UnifiedDeviceKind.REMOTE,
                            title = "Blinding Lights",
                            artist = "The Weeknd",
                            durationMs = 200_000L,
                            playedAtMs = base,
                            sourceId = "spotify:track:1",
                        ),
                    ),
                youtubeItems =
                    listOf(
                        UnifiedPlayEvent(
                            id = "yt1",
                            source = UnifiedHistorySource.YOUTUBE,
                            deviceKind = UnifiedDeviceKind.REMOTE,
                            title = "Blinding Lights (Official Audio)",
                            artist = "The Weeknd",
                            thumbnailUrl = "https://img.example/yt1.jpg",
                            durationMs = 200_000L,
                            playedAtMs = base + 60_000L,
                            sourceId = "yt-1",
                        ),
                        UnifiedPlayEvent(
                            id = "yt2",
                            source = UnifiedHistorySource.YOUTUBE,
                            deviceKind = UnifiedDeviceKind.REMOTE,
                            title = "Another Track",
                            artist = "Artist B",
                            durationMs = 180_000L,
                            playedAtMs = base - 500_000L,
                            sourceId = "yt-2",
                        ),
                    ),
            )
        assertEquals(2, merged.size)
        assertEquals(UnifiedHistorySource.YOUTUBE, merged[0].source)
        assertEquals("yt-1", merged[0].sourceId)
        assertEquals(UnifiedHistorySource.YOUTUBE, merged[1].source)
    }

    @Test
    fun `aggregateUnifiedStats deduplicates remote plays against local within 180s`() {
        val base = 1_700_000_000_000L
        val local =
            listOf(
                UnifiedPlayEvent(
                    id = "loc1",
                    source = UnifiedHistorySource.LOCAL,
                    deviceKind = UnifiedDeviceKind.PHONE,
                    title = "Song A",
                    artist = "Artist A",
                    durationMs = 180_000L,
                    playedAtMs = base,
                ),
            )
        val remote =
            listOf(
                UnifiedPlayEvent(
                    id = "sp1",
                    source = UnifiedHistorySource.SPOTIFY,
                    deviceKind = UnifiedDeviceKind.REMOTE,
                    title = "Song A (Remastered)",
                    artist = "Artist A",
                    durationMs = 200_000L,
                    playedAtMs = base + 90_000L,
                ),
                UnifiedPlayEvent(
                    id = "yt1",
                    source = UnifiedHistorySource.YOUTUBE,
                    deviceKind = UnifiedDeviceKind.REMOTE,
                    title = "Song B",
                    artist = "Artist B",
                    durationMs = 150_000L,
                    playedAtMs = base + 400_000L,
                ),
            )
        val stats = UnifiedHistoryCore.aggregateUnifiedStats(local, remote)
        assertEquals(2, stats.totalPlays)
        assertEquals(1, stats.phonePlays)
        assertEquals(1, stats.remotePlays)
        assertEquals(0, stats.spotifyPlays)
        assertEquals(1, stats.youtubePlays)
        assertEquals(330_000L, stats.totalListeningMs)
    }
}
