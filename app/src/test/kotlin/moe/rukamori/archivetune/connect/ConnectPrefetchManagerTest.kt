package moe.rukamori.archivetune.connect

import java.util.Collections
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import moe.rukamori.archivetune.innertube.models.Artist
import moe.rukamori.archivetune.innertube.models.SongItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class ConnectPrefetchManagerTest {
    private fun songItem(
        id: String,
        title: String,
        artist: String,
    ) = SongItem(
        id = id,
        title = title,
        artists = listOf(Artist(name = artist, id = "UC1")),
        duration = 200,
        thumbnail = "https://i.ytimg.com/vi/$id/hqdefault.jpg",
    )

    private fun remotePeer(
        track: ConnectTrack?,
        isPlaying: Boolean = true,
    ) = PlaybackState(
        deviceId = "pc-1",
        deviceName = "PC",
        isPlaying = isPlaying,
        currentTrack = track,
    )

    @Test
    fun `debounces rapid track changes and prewarms only final track`() =
        runBlocking {
            val preloadedIds = Collections.synchronizedList(mutableListOf<String>())
            val searchCount = AtomicInteger(0)
            val fakeNow = AtomicLong(10_000L)
            val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
            try {
                val resolver =
                    ConnectTrackResolver(
                        searchSongs = { q ->
                            searchCount.incrementAndGet()
                            val id = if (q.contains("Second")) "SecVideo123" else "FstVideo123"
                            val title = if (q.contains("Second")) "Second Song" else "First Song"
                            Result.success(listOf(songItem(id, title, "Artist")))
                        },
                        searchFallback = { Result.success(emptyList()) },
                    )
                val manager =
                    ConnectPrefetchManager(
                        trackResolver = resolver,
                        preloadStream = { videoId ->
                            preloadedIds += videoId
                            Result.success(Unit)
                        },
                        nowMs = { fakeNow.get() },
                        scope = scope,
                        debounceMs = 120L,
                    )

                val track1 = ConnectTrack(id = "spotify:track:first1111111111111111", title = "First Song", artist = "Artist", source = "spotify")
                val track2 = ConnectTrack(id = "spotify:track:second222222222222222", title = "Second Song", artist = "Artist", source = "spotify")

                manager.onStateChanged(remotePeer(track1), ConnectConnectionStatus.CONNECTED, localIsPlaying = false, showConnectInPlayer = true)
                delay(40L)
                // Rapidly skip to track2 before 120ms debounce expires
                manager.onStateChanged(remotePeer(track2), ConnectConnectionStatus.CONNECTED, localIsPlaying = false, showConnectInPlayer = true)
                delay(40L)
                assertEquals(0, preloadedIds.size)

                delay(150L)
                assertEquals(listOf("SecVideo123"), preloadedIds.toList())
                assertEquals(1, searchCount.get())

                // Handoff immediately consumes pre-warmed cache without another search
                val resolved = manager.resolveTrackForPlayback(track2)
                assertNotNull(resolved)
                assertEquals("SecVideo123", resolved!!.id)
                assertEquals(1, searchCount.get())
            } finally {
                scope.cancel()
            }
        }

    @Test
    fun `skips prefetch when local playing, disconnected, or feature disabled`() =
        runBlocking {
            val preloadedIds = Collections.synchronizedList(mutableListOf<String>())
            val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
            try {
                val manager =
                    ConnectPrefetchManager(
                        trackResolver = ConnectTrackResolver(searchSongs = { Result.success(emptyList()) }),
                        preloadStream = { id ->
                            preloadedIds += id
                            Result.success(Unit)
                        },
                        nowMs = { 10_000L },
                        scope = scope,
                        debounceMs = 30L,
                    )
                val ytTrack = ConnectTrack(id = "dQw4w9WgXcQ", title = "Song", artist = "Artist", source = "youtube")

                manager.onStateChanged(remotePeer(ytTrack), ConnectConnectionStatus.CONNECTED, localIsPlaying = true, showConnectInPlayer = true)
                manager.onStateChanged(remotePeer(ytTrack), ConnectConnectionStatus.DISCONNECTED, localIsPlaying = false, showConnectInPlayer = true)
                manager.onStateChanged(remotePeer(ytTrack), ConnectConnectionStatus.CONNECTED, localIsPlaying = false, showConnectInPlayer = false)
                manager.onStateChanged(remotePeer(ytTrack, isPlaying = false), ConnectConnectionStatus.CONNECTED, localIsPlaying = false, showConnectInPlayer = true)

                delay(100L)
                assertEquals(emptyList<String>(), preloadedIds.toList())
            } finally {
                scope.cancel()
            }
        }

    @Test
    fun `respects TTL expiry and LRU eviction of 64 entries`() =
        runBlocking {
            val fakeNow = AtomicLong(1_000L)
            val preloadedCount = AtomicInteger(0)
            val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
            try {
                val manager =
                    ConnectPrefetchManager(
                        trackResolver = ConnectTrackResolver(),
                        preloadStream = {
                            preloadedCount.incrementAndGet()
                            Result.success(Unit)
                        },
                        nowMs = { fakeNow.get() },
                        scope = scope,
                        debounceMs = 1L,
                        cacheTtlMs = 15 * 60 * 1000L,
                        maxCacheEntries = 64,
                    )

                for (i in 0 until 66) {
                    val id = "vid${i.toString().padStart(8, '0')}"
                    val track = ConnectTrack(id = id, title = "Song $i", artist = "Artist", source = "youtube")
                    manager.onStateChanged(remotePeer(track), ConnectConnectionStatus.CONNECTED, localIsPlaying = false, showConnectInPlayer = true)
                    val expected = i + 1
                    var waited = 0
                    while (preloadedCount.get() < expected && waited < 50) {
                        delay(5L)
                        waited++
                    }
                    assertEquals(expected, preloadedCount.get())
                }
                assertEquals(64, manager.cacheSize())

                val evictedTrack = ConnectTrack(id = "vid00000000", title = "Song 0", artist = "Artist", source = "youtube")
                assertNull(manager.getCachedMetadata(evictedTrack))

                val latestTrack = ConnectTrack(id = "vid00000065", title = "Song 65", artist = "Artist", source = "youtube")
                assertNotNull(manager.getCachedMetadata(latestTrack))

                // Advance past 15m TTL
                fakeNow.addAndGet(15 * 60 * 1000L + 1L)
                assertNull(manager.getCachedMetadata(latestTrack))

                // Re-preloads after TTL
                manager.onStateChanged(remotePeer(latestTrack), ConnectConnectionStatus.CONNECTED, localIsPlaying = false, showConnectInPlayer = true)
                var waited = 0
                while (preloadedCount.get() < 67 && waited < 50) {
                    delay(5L)
                    waited++
                }
                assertEquals(67, preloadedCount.get())

                // Re-triggering while fresh does NOT preload again
                manager.onStateChanged(remotePeer(latestTrack), ConnectConnectionStatus.CONNECTED, localIsPlaying = false, showConnectInPlayer = true)
                delay(40L)
                assertEquals(67, preloadedCount.get())
            } finally {
                scope.cancel()
            }
        }

    @Test
    fun `cancels in-flight prefetch when local playback resumes and backs off on 429`() =
        runBlocking {
            val fakeNow = AtomicLong(50_000L)
            val preloadCalls = AtomicInteger(0)
            val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
            try {
                val manager =
                    ConnectPrefetchManager(
                        trackResolver = ConnectTrackResolver(),
                        preloadStream = {
                            preloadCalls.incrementAndGet()
                            Result.failure(RuntimeException("HTTP 429 Too Many Requests"))
                        },
                        nowMs = { fakeNow.get() },
                        scope = scope,
                        debounceMs = 80L,
                    )

                val track = ConnectTrack(id = "dQw4w9WgXcQ", title = "Song", artist = "Artist", source = "youtube")
                manager.onStateChanged(remotePeer(track), ConnectConnectionStatus.CONNECTED, localIsPlaying = false, showConnectInPlayer = true)
                delay(30L)
                // Local playback starts -> cancels pending prefetch
                manager.onStateChanged(remotePeer(track), ConnectConnectionStatus.CONNECTED, localIsPlaying = true, showConnectInPlayer = true)
                delay(120L)
                assertEquals(0, preloadCalls.get())

                // Resume remote-only playback -> hits 429 once, enters 30s backoff
                manager.onStateChanged(remotePeer(track), ConnectConnectionStatus.CONNECTED, localIsPlaying = false, showConnectInPlayer = true)
                delay(150L)
                assertEquals(1, preloadCalls.get())

                // Retry 5s later (still inside 30s backoff) -> skipped
                fakeNow.addAndGet(5_000L)
                val track2 = ConnectTrack(id = "9bZkp7q19f0", title = "Other", artist = "Artist", source = "youtube")
                manager.onStateChanged(remotePeer(track2), ConnectConnectionStatus.CONNECTED, localIsPlaying = false, showConnectInPlayer = true)
                delay(150L)
                assertEquals(1, preloadCalls.get())
            } finally {
                scope.cancel()
            }
        }
}
