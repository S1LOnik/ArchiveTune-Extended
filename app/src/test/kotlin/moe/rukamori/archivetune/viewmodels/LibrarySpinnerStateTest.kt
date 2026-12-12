/*
 * ArchiveTune (2026)
 * © Rukamori — github.com/rukamori
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package moe.rukamori.archivetune.viewmodels

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import moe.rukamori.archivetune.library.LibrarySyncFailure
import moe.rukamori.archivetune.library.LibrarySyncTarget
import moe.rukamori.archivetune.library.RefreshLibraryResult
import moe.rukamori.archivetune.library.RefreshLibraryTopMixesResult
import moe.rukamori.archivetune.library.TopMixGenerationFailure
import moe.rukamori.archivetune.utils.runWithBoundedTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class LibrarySpinnerStateTest {
    @Test
    fun libraryRefreshCoordinator_successAndFailureStatesClearLoading() =
        runBlocking {
            var nextResult: RefreshLibraryResult = RefreshLibraryResult.Success
            val coordinator =
                LibraryRefreshCoordinator(
                    timeoutMs = 500L,
                    refreshBlock = { nextResult },
                )

            assertEquals(LibraryRefreshState.Empty, coordinator.refreshState.value)

            coordinator.refresh(this, Dispatchers.Unconfined, LibrarySyncTarget.All)?.join()
            assertEquals(LibraryRefreshState.Success, coordinator.refreshState.value)

            nextResult = RefreshLibraryResult.Failure(LibrarySyncFailure.LoginRequired)
            coordinator.refresh(this, Dispatchers.Unconfined, LibrarySyncTarget.LikedSongs)?.join()
            assertEquals(
                LibraryRefreshState.Error(LibrarySyncFailure.LoginRequired),
                coordinator.refreshState.value,
            )

            nextResult = RefreshLibraryResult.Failure(LibrarySyncFailure.SyncDisabled)
            coordinator.refresh(this, Dispatchers.Unconfined, LibrarySyncTarget.Playlists)?.join()
            assertEquals(
                LibraryRefreshState.Error(LibrarySyncFailure.SyncDisabled),
                coordinator.refreshState.value,
            )

            coordinator.onRefreshErrorShown()
            assertEquals(LibraryRefreshState.Empty, coordinator.refreshState.value)
        }

    @Test
    fun libraryRefreshCoordinator_exceptionAndTimeoutResetLoadingToError() =
        runBlocking {
            val recordedErrors = mutableListOf<Throwable>()
            val throwingCoordinator =
                LibraryRefreshCoordinator(
                    timeoutMs = 500L,
                    onError = { recordedErrors += it },
                    refreshBlock = { throw IllegalStateException("sync crashed") },
                )

            throwingCoordinator.refresh(this, Dispatchers.Unconfined, LibrarySyncTarget.Artists)?.join()
            assertEquals(
                LibraryRefreshState.Error(LibrarySyncFailure.RequestFailed),
                throwingCoordinator.refreshState.value,
            )
            assertEquals(1, recordedErrors.size)

            val timedOutCoordinator =
                LibraryRefreshCoordinator(
                    timeoutMs = 50L,
                    onError = { recordedErrors += it },
                    refreshBlock = {
                        delay(5_000L)
                        RefreshLibraryResult.Success
                    },
                )

            timedOutCoordinator.refresh(this, Dispatchers.Default, LibrarySyncTarget.Albums)?.join()
            assertEquals(
                LibraryRefreshState.Error(LibrarySyncFailure.RequestFailed),
                timedOutCoordinator.refreshState.value,
            )
            assertEquals(2, recordedErrors.size)
            assertTrue(recordedErrors.last() is TimeoutCancellationException)
        }

    @Test
    fun libraryRefreshCoordinator_duplicateTargetDedupAndExternalCancellation() =
        runBlocking {
            val gate = CompletableDeferred<Unit>()
            val entered = CompletableDeferred<Unit>()
            var calls = 0
            val coordinator =
                LibraryRefreshCoordinator(
                    timeoutMs = 5_000L,
                    refreshBlock = {
                        calls++
                        entered.complete(Unit)
                        gate.await()
                        RefreshLibraryResult.Success
                    },
                )

            val first = coordinator.refresh(this, Dispatchers.Default, LibrarySyncTarget.All)
            val duplicate = coordinator.refresh(this, Dispatchers.Default, LibrarySyncTarget.All)
            assertSame(first, duplicate)
            assertEquals(LibraryRefreshState.Loading, coordinator.refreshState.value)

            entered.await()
            first?.cancel()
            first?.join()
            assertEquals(1, calls)
            assertEquals(LibraryRefreshState.Empty, coordinator.refreshState.value)
        }

    @Test
    fun cancelledScopeClearsLibraryAndTopMixSpinnersBeforeRefreshStarts() =
        runBlocking {
            val cancelledScope = CoroutineScope(coroutineContext + Job().apply { cancel() })
            val library = LibraryRefreshCoordinator(refreshBlock = { error("Unexpected library refresh") })
            val mixes =
                TopMixesRefreshCoordinator(
                    refreshBlock = { error("Unexpected mixes refresh") },
                    formatMessage = { reason, _ -> reason.name },
                )

            library.refresh(cancelledScope, Dispatchers.Default, LibrarySyncTarget.All)?.join()
            mixes.refresh(cancelledScope, Dispatchers.Default, isInitialGeneration = true) { false }?.join()

            assertEquals(LibraryRefreshState.Empty, library.refreshState.value)
            assertFalse(mixes.isRefreshing.value)
        }

    @Test
    fun topMixesCoordinator_alwaysResetsRefreshingOnFailureTimeoutException() =
        runBlocking {
            var mode = "success"
            val errors = mutableListOf<Throwable>()
            val coordinator =
                TopMixesRefreshCoordinator(
                    timeoutMs = 50L,
                    refreshBlock = {
                        when (mode) {
                            "success" -> RefreshLibraryTopMixesResult.Success
                            "failure" ->
                                RefreshLibraryTopMixesResult.Failure(
                                    reason = TopMixGenerationFailure.AI_NOT_CONFIGURED,
                                )
                            "throw" -> throw RuntimeException("unexpected error")
                            else -> {
                                delay(5_000L)
                                RefreshLibraryTopMixesResult.Success
                            }
                        }
                    },
                    formatMessage = { failure, cause ->
                        if (cause == null) failure.name else "${failure.name}:${cause.message}"
                    },
                    onError = { errors += it },
                )

            coordinator.refresh(this, Dispatchers.Unconfined, isInitialGeneration = true) { false }?.join()
            assertFalse(coordinator.isRefreshing.value)
            assertNull(coordinator.initialError.value)

            mode = "failure"
            coordinator.refresh(this, Dispatchers.Unconfined, isInitialGeneration = true) { false }?.join()
            assertFalse(coordinator.isRefreshing.value)
            assertEquals("AI_NOT_CONFIGURED", coordinator.initialError.value)

            mode = "throw"
            coordinator.refresh(this, Dispatchers.Unconfined, isInitialGeneration = true) { false }?.join()
            assertFalse(coordinator.isRefreshing.value)
            assertEquals("AI_REQUEST_FAILED:unexpected error", coordinator.initialError.value)
            assertEquals(1, errors.size)

            mode = "timeout"
            coordinator.refresh(this, Dispatchers.Default, isInitialGeneration = true) { false }?.join()
            assertFalse(coordinator.isRefreshing.value)
            assertTrue(coordinator.initialError.value?.startsWith("AI_REQUEST_FAILED:") == true)
            assertEquals(2, errors.size)
        }

    @Test
    fun topMixesCoordinator_emitsEventForVisibleMixesAndDropsOverlap() =
        runBlocking {
            val gate = CompletableDeferred<Unit>()
            val coordinator =
                TopMixesRefreshCoordinator(
                    timeoutMs = 500L,
                    refreshBlock = {
                        gate.await()
                        RefreshLibraryTopMixesResult.Failure(TopMixGenerationFailure.NO_VALID_MIXES)
                    },
                    formatMessage = { failure, _ -> failure.name },
                )

            val job = coordinator.refresh(this, Dispatchers.Default, isInitialGeneration = false) { true }
            assertTrue(coordinator.isRefreshing.value)
            val overlapping = coordinator.refresh(this, Dispatchers.Default, isInitialGeneration = false) { true }
            assertNull(overlapping)

            gate.complete(Unit)
            job?.join()

            assertFalse(coordinator.isRefreshing.value)
            assertNull(coordinator.initialError.value)
        }

    @Test
    fun topMixesCoordinator_clearsLoadingWhileSnackbarCollectorIsBusy() =
        runBlocking {
            val firstMessageShown = CompletableDeferred<Unit>()
            val dismissFirstMessage = CompletableDeferred<Unit>()
            val latestMessageShown = CompletableDeferred<String>()
            var failure = TopMixGenerationFailure.NO_VALID_MIXES
            val coordinator =
                TopMixesRefreshCoordinator(
                    refreshBlock = { RefreshLibraryTopMixesResult.Failure(failure) },
                    formatMessage = { reason, _ -> reason.name },
                )
            val collector = launch(start = CoroutineStart.UNDISPATCHED) {
                coordinator.events.collect { message ->
                    if (firstMessageShown.complete(Unit)) {
                        dismissFirstMessage.await()
                    } else {
                        latestMessageShown.complete(message)
                    }
                }
            }

            try {
                withTimeout(1_000L) {
                    coordinator.refresh(this, Dispatchers.Unconfined, isInitialGeneration = false) { true }?.join()
                    firstMessageShown.await()
                    coordinator.refresh(this, Dispatchers.Unconfined, isInitialGeneration = false) { true }?.join()

                    failure = TopMixGenerationFailure.AI_NOT_CONFIGURED
                    coordinator.refresh(this, Dispatchers.Unconfined, isInitialGeneration = false) { true }?.join()

                    assertFalse(coordinator.isRefreshing.value)
                    dismissFirstMessage.complete(Unit)
                    assertEquals(failure.name, latestMessageShown.await())
                }
            } finally {
                collector.cancel()
            }
        }

    @Test
    fun runWithBoundedTimeout_handlesTimeoutFailureAndExternalCancellation() =
        runBlocking {
            val ok = runWithBoundedTimeout(500L) { 42 }
            assertEquals(42, ok.getOrNull())

            val failed = runWithBoundedTimeout<Int>(500L) { throw IllegalArgumentException("bad input") }
            assertTrue(failed.isFailure)
            assertTrue(failed.exceptionOrNull() is IllegalArgumentException)

            val timedOut =
                runWithBoundedTimeout(50L) {
                    delay(5_000L)
                    42
                }
            assertTrue(timedOut.isFailure)
            assertTrue(timedOut.exceptionOrNull() is TimeoutCancellationException)

            val started = CompletableDeferred<Unit>()
            val job: Job =
                async(Dispatchers.Default) {
                    runWithBoundedTimeout(5_000L) {
                        started.complete(Unit)
                        delay(5_000L)
                        42
                    }
                }
            started.await()
            job.cancel()
            job.join()
            assertTrue(job.isCancelled)
        }
}
