/*
 * ArchiveTune (2026)
 * © Rukamori — github.com/rukamori
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package moe.rukamori.archivetune.viewmodels

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import moe.rukamori.archivetune.connect.MergedRemoteEntry
import moe.rukamori.archivetune.connect.RemoteHistorySnapshot
import moe.rukamori.archivetune.connect.UnifiedDeviceKind
import moe.rukamori.archivetune.connect.UnifiedHistorySource
import moe.rukamori.archivetune.connect.UnifiedPlayEvent
import moe.rukamori.archivetune.db.entities.Event
import moe.rukamori.archivetune.db.entities.EventWithSong
import moe.rukamori.archivetune.db.entities.Song
import moe.rukamori.archivetune.db.entities.SongEntity
import moe.rukamori.archivetune.innertube.models.Artist
import moe.rukamori.archivetune.innertube.models.SongItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime

class HistorySpinnerStateTest {
    @Test
    fun localHistoryLoader_emptyResult_clearsLoadingAndMarksLoaded() =
        runBlocking {
            val loader =
                LocalHistoryLoader(
                    pageSize = 2,
                    pageTimeoutMs = 500L,
                    fetchPage = { _, _ -> emptyList() },
                    groupEvents = { emptyMap() },
                )

            assertFalse(loader.hasLoadedLocalHistory.value)
            assertFalse(loader.isLoadingMoreEvents.value)

            loader.loadNextPage()

            assertTrue(loader.hasLoadedLocalHistory.value)
            assertFalse(loader.isLoadingMoreEvents.value)
            assertFalse(loader.canLoadMoreEvents.value)
            assertTrue(loader.events.value.isEmpty())
        }

    @Test
    fun localHistoryLoader_populatedPages_groupAndPaginateCleanly() =
        runBlocking {
            val pages =
                listOf(
                    listOf(sampleLocalEvent("s1", 1L), sampleLocalEvent("s2", 2L)),
                    listOf(sampleLocalEvent("s3", 3L)),
                )
            val loader =
                LocalHistoryLoader(
                    pageSize = 2,
                    pageTimeoutMs = 500L,
                    fetchPage = { offset, _ ->
                        when (offset) {
                            0 -> pages[0]
                            2 -> pages[1]
                            else -> emptyList()
                        }
                    },
                    groupEvents = { list -> mapOf(DateAgo.Today to list) },
                )

            loader.loadNextPage()
            assertTrue(loader.hasLoadedLocalHistory.value)
            assertFalse(loader.isLoadingMoreEvents.value)
            assertTrue(loader.canLoadMoreEvents.value)
            assertEquals(2, loader.events.value[DateAgo.Today]?.size)

            loader.loadNextPage()
            assertFalse(loader.isLoadingMoreEvents.value)
            assertFalse(loader.canLoadMoreEvents.value)
            assertEquals(3, loader.events.value[DateAgo.Today]?.size)
        }

    @Test
    fun localHistoryLoader_timeoutOrException_clearsLoadingAndStopsPagination() =
        runBlocking {
            val errors = mutableListOf<Throwable>()
            val timedOutLoader =
                LocalHistoryLoader(
                    pageSize = 10,
                    pageTimeoutMs = 50L,
                    fetchPage = { _, _ ->
                        delay(5_000L)
                        emptyList()
                    },
                    groupEvents = { mapOf(DateAgo.Today to it) },
                    onError = { errors += it },
                )

            timedOutLoader.loadNextPage()

            assertTrue(timedOutLoader.hasLoadedLocalHistory.value)
            assertFalse(timedOutLoader.isLoadingMoreEvents.value)
            assertFalse(timedOutLoader.canLoadMoreEvents.value)
            assertEquals(1, errors.size)

            val failingLoader =
                LocalHistoryLoader(
                    pageSize = 10,
                    pageTimeoutMs = 500L,
                    fetchPage = { _, _ -> throw IllegalStateException("db broken") },
                    groupEvents = { mapOf(DateAgo.Today to it) },
                    onError = { errors += it },
                )

            failingLoader.loadNextPage()

            assertTrue(failingLoader.hasLoadedLocalHistory.value)
            assertFalse(failingLoader.isLoadingMoreEvents.value)
            assertFalse(failingLoader.canLoadMoreEvents.value)
            assertEquals(2, errors.size)
        }

    @Test
    fun localHistoryLoader_resetSupersedesStaleInFlightLoad() =
        runBlocking {
            val gate = CompletableDeferred<Unit>()
            var callCount = 0
            val loader =
                LocalHistoryLoader(
                    pageSize = 10,
                    pageTimeoutMs = 5_000L,
                    fetchPage = { _, _ ->
                        callCount++
                        if (callCount == 1) {
                            gate.await()
                            listOf(sampleLocalEvent("stale", 1L))
                        } else {
                            listOf(sampleLocalEvent("fresh", 2L))
                        }
                    },
                    groupEvents = { list ->
                        if (list.isEmpty()) emptyMap() else mapOf(DateAgo.Today to list)
                    },
                )

            val firstJob = async(Dispatchers.Default) { loader.loadNextPage() }
            while (!loader.isLoadingMoreEvents.value) {
                delay(5L)
            }

            loader.loadNextPage(reset = true)
            gate.complete(Unit)
            firstJob.await()

            assertTrue(loader.hasLoadedLocalHistory.value)
            assertFalse(loader.isLoadingMoreEvents.value)
            assertEquals(listOf("fresh"), loader.events.value[DateAgo.Today]?.map { it.song.song.id })
        }

    @Test
    fun remoteHistoryCoordinator_transitionsLoadingToEmptyAndSuccess() =
        runBlocking {
            val emptyCoordinator =
                RemoteHistoryCoordinator(
                    timeoutMs = 500L,
                    fetchRemote = { RemoteHistorySnapshot(youtubeOk = true, spotifyOk = false) },
                )
            assertEquals(RemoteHistoryUiState.Loading, emptyCoordinator.state.value)

            emptyCoordinator.fetchExplicit()
            assertEquals(RemoteHistoryUiState.Empty, emptyCoordinator.state.value)

            val populatedCoordinator =
                RemoteHistoryCoordinator(
                    timeoutMs = 500L,
                    fetchRemote = {
                        RemoteHistorySnapshot(
                            entries = listOf(sampleRemoteEntry("yt1")),
                            youtubeOk = true,
                            spotifyOk = true,
                        )
                    },
                )

            populatedCoordinator.fetchExplicit()
            val state = populatedCoordinator.state.value as RemoteHistoryUiState.Success
            assertEquals(1, state.page.sections?.size)
            assertEquals(UnifiedHistorySource.YOUTUBE, state.sourceMap["yt1"])
        }

    @Test
    fun remoteHistoryCoordinator_timeoutAndFailureClearLoadingState() =
        runBlocking {
            val timedOutCoordinator =
                RemoteHistoryCoordinator(
                    timeoutMs = 50L,
                    fetchRemote = {
                        delay(5_000L)
                        RemoteHistorySnapshot(youtubeOk = true)
                    },
                )

            timedOutCoordinator.fetchExplicit()
            assertEquals(RemoteHistoryUiState.Error, timedOutCoordinator.state.value)

            val silentFromLoadingCoordinator =
                RemoteHistoryCoordinator(
                    timeoutMs = 50L,
                    fetchRemote = { throw IllegalStateException("network down") },
                )
            assertEquals(RemoteHistoryUiState.Loading, silentFromLoadingCoordinator.state.value)

            silentFromLoadingCoordinator.fetchSilent()
            assertEquals(RemoteHistoryUiState.Error, silentFromLoadingCoordinator.state.value)

            val allSourcesFailedSnapshot =
                RemoteHistorySnapshot(entries = emptyList(), youtubeOk = false, spotifyOk = false)
            assertEquals(RemoteHistoryUiState.Error, allSourcesFailedSnapshot.toRemoteUiState())
        }

    @Test
    fun remoteHistoryCoordinator_silentFailurePreservesCachedSuccess() =
        runBlocking {
            var shouldFail = false
            val coordinator =
                RemoteHistoryCoordinator(
                    timeoutMs = 500L,
                    fetchRemote = {
                        if (shouldFail) throw IllegalStateException("temporary failure")
                        RemoteHistorySnapshot(
                            entries = listOf(sampleRemoteEntry("sp1")),
                            spotifyOk = true,
                        )
                    },
                )

            coordinator.fetchExplicit()
            assertTrue(coordinator.state.value is RemoteHistoryUiState.Success)

            shouldFail = true
            coordinator.fetchSilent()
            assertTrue(coordinator.state.value is RemoteHistoryUiState.Success)
        }

    @Test(expected = CancellationException::class)
    fun remoteHistoryCoordinator_externalCancellationRethrowsAndClearsLoading() {
        runBlocking {
            val started = CompletableDeferred<Unit>()
            val coordinator =
                RemoteHistoryCoordinator(
                    timeoutMs = 5_000L,
                    fetchRemote = {
                        started.complete(Unit)
                        delay(5_000L)
                        RemoteHistorySnapshot(youtubeOk = true)
                    },
                )

            val job = async(Dispatchers.Default) { coordinator.fetchExplicit() }
            started.await()
            job.cancel()
            try {
                job.await()
            } finally {
                assertEquals(RemoteHistoryUiState.Error, coordinator.state.value)
            }
        }
    }

    private fun sampleLocalEvent(
        songId: String,
        eventId: Long,
    ): EventWithSong =
        EventWithSong(
            event =
                Event(
                    id = eventId,
                    songId = songId,
                    timestamp = LocalDateTime.of(2026, 4, 10, 12, 0),
                    playTime = 30_000L,
                ),
            song =
                Song(
                    song = SongEntity(id = songId, title = "Song $songId"),
                    artists = emptyList(),
                ),
        )

    private fun sampleRemoteEntry(id: String): MergedRemoteEntry =
        MergedRemoteEntry(
            event =
                UnifiedPlayEvent(
                    id = "ev-$id",
                    title = "Track $id",
                    artist = "Artist",
                    playedAtMs = 1_000L,
                    source = UnifiedHistorySource.YOUTUBE,
                    deviceKind = UnifiedDeviceKind.REMOTE,
                    sourceId = id,
                ),
            songItem =
                SongItem(
                    id = id,
                    title = "Track $id",
                    artists = listOf(Artist(name = "Artist", id = null)),
                    thumbnail = "",
                ),
            sectionTitle = "Today",
        )
}
