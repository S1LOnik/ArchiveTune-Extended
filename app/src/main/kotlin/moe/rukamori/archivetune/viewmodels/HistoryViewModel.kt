/*
 * ArchiveTune (2026)
 * © Rukamori — github.com/rukamori
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package moe.rukamori.archivetune.viewmodels

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import moe.rukamori.archivetune.constants.HistorySource
import moe.rukamori.archivetune.db.MusicDatabase
import moe.rukamori.archivetune.db.entities.EventWithSong
import moe.rukamori.archivetune.innertube.YouTube
import moe.rukamori.archivetune.innertube.pages.HistoryPage
import moe.rukamori.archivetune.utils.reportException
import moe.rukamori.archivetune.connect.RemoteHistoryRepository
import moe.rukamori.archivetune.connect.RemoteHistorySnapshot
import moe.rukamori.archivetune.connect.UnifiedHistorySource
import timber.log.Timber
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import javax.inject.Inject

@HiltViewModel
class HistoryViewModel
    @Inject
    constructor(
        val database: MusicDatabase,
        private val remoteHistoryRepository: RemoteHistoryRepository,
    ) : ViewModel() {
        var historySource = MutableStateFlow(HistorySource.LOCAL)

        private val today = LocalDate.now()
        private val thisMonday = today.with(DayOfWeek.MONDAY)
        private val lastMonday = thisMonday.minusDays(7)

        private val localHistoryLoader =
            LocalHistoryLoader(
                pageSize = HISTORY_PAGE_SIZE,
                pageTimeoutMs = LOCAL_HISTORY_PAGE_TIMEOUT_MS,
                fetchPage = { offset, limit -> database.events(limit = limit, offset = offset) },
                groupEvents = { list -> list.groupEventsByDate() },
                onError = ::reportException,
            )

        private val remoteHistoryCoordinator =
            RemoteHistoryCoordinator(
                timeoutMs = REMOTE_HISTORY_FETCH_TIMEOUT_MS,
                fetchRemote = { forceRefresh -> remoteHistoryRepository.getMergedRemoteHistory(forceRefresh = forceRefresh) },
                onFailure = { error, silent ->
                    if (silent) {
                        Timber.tag("History").w(error, "Silent remote history fetch failed")
                    } else {
                        reportException(error)
                    }
                },
            )

        val remoteHistoryState: StateFlow<RemoteHistoryUiState> = remoteHistoryCoordinator.state
        val events: StateFlow<Map<DateAgo, List<EventWithSong>>> = localHistoryLoader.events
        val isLoadingMoreEvents: StateFlow<Boolean> = localHistoryLoader.isLoadingMoreEvents
        val canLoadMoreEvents: StateFlow<Boolean> = localHistoryLoader.canLoadMoreEvents
        val hasLoadedLocalHistory: StateFlow<Boolean> = localHistoryLoader.hasLoadedLocalHistory

        private var localLoadJob: Job? = null
        private var remoteFetchJob: Job? = null

        init {
            loadMoreEvents()
        }

        fun loadMoreEvents() {
            if (isLoadingMoreEvents.value || !canLoadMoreEvents.value) return

            localLoadJob =
                viewModelScope.launch(Dispatchers.IO) {
                    localHistoryLoader.loadNextPage(reset = false)
                }
        }

        fun fetchRemoteHistory() {
            remoteFetchJob?.cancel()
            remoteFetchJob =
                viewModelScope.launch(Dispatchers.IO) {
                    remoteHistoryCoordinator.fetchExplicit()
                }
        }

        /**
         * Fetches remote history without transitioning the UI to a Loading state.
         *
         * - [RemoteHistoryUiState.Error]   → delegates to [fetchRemoteHistory] (user sees spinner)
         * - [RemoteHistoryUiState.Loading] → fetches silently; transitions to Error on failure/timeout
         * - [RemoteHistoryUiState.Empty]   → fetches silently; transitions to Error on failure/timeout
         * - [RemoteHistoryUiState.Success] → fetches silently; keeps cached data + logs warning on failure
         *
         * Call from a coroutine context (e.g. LaunchedEffect or viewModelScope.launch).
         */
        suspend fun fetchRemoteHistorySilent() {
            if (_remoteHistoryStateOrCurrent() is RemoteHistoryUiState.Error) {
                fetchRemoteHistory()
                return
            }

            withContext(Dispatchers.IO) {
                remoteHistoryCoordinator.fetchSilent()
            }
        }

        private fun _remoteHistoryStateOrCurrent(): RemoteHistoryUiState = remoteHistoryState.value

        /**
         * Non-suspend wrapper for call sites that are not already in a coroutine
         * (e.g. click handlers in Compose).
         */
        fun enqueueSilentFetch() {
            if (remoteFetchJob?.isActive == true && remoteHistoryState.value !is RemoteHistoryUiState.Error) {
                return
            }
            remoteFetchJob =
                viewModelScope.launch(Dispatchers.IO) {
                    fetchRemoteHistorySilent()
                }
        }

        fun removeEventsFromHistory(eventIds: List<Long>) {
            val uniqueEventIds = eventIds.distinct()
            if (uniqueEventIds.isEmpty()) return

            viewModelScope.launch(Dispatchers.IO) {
                try {
                    database.deleteEventsByIds(uniqueEventIds)
                    localLoadJob?.cancel()
                    localLoadJob = coroutineContext[Job]
                    localHistoryLoader.loadNextPage(reset = true)
                } catch (exception: CancellationException) {
                    throw exception
                } catch (exception: Throwable) {
                    reportException(exception)
                }
            }
        }

        private fun List<EventWithSong>.groupEventsByDate(): Map<DateAgo, List<EventWithSong>> =
            groupBy {
                val date = it.event.timestamp.toLocalDate()
                val daysAgo = ChronoUnit.DAYS.between(date, today).toInt()
                when {
                    daysAgo == 0 -> DateAgo.Today
                    daysAgo == 1 -> DateAgo.Yesterday
                    date >= thisMonday -> DateAgo.ThisWeek
                    date >= lastMonday -> DateAgo.LastWeek
                    else -> DateAgo.Other(date.withDayOfMonth(1))
                }
            }.toSortedMap(
                compareBy { dateAgo ->
                    when (dateAgo) {
                        DateAgo.Today -> 0L
                        DateAgo.Yesterday -> 1L
                        DateAgo.ThisWeek -> 2L
                        DateAgo.LastWeek -> 3L
                        is DateAgo.Other -> ChronoUnit.DAYS.between(dateAgo.date, today)
                    }
                },
            ).mapValues { entry ->
                entry.value.distinctBy { it.song.id }
            }
    }

private const val HISTORY_PAGE_SIZE = 100
internal const val LOCAL_HISTORY_PAGE_TIMEOUT_MS = 10_000L
internal const val REMOTE_HISTORY_FETCH_TIMEOUT_MS = 20_000L

/**
 * Pure-Kotlin pagination controller for local history so initial loads, empty results,
 * deletions, failures, and timeouts always clear [isLoadingMoreEvents] and mark [hasLoadedLocalHistory].
 */
internal class LocalHistoryLoader(
    private val pageSize: Int = HISTORY_PAGE_SIZE,
    private val pageTimeoutMs: Long = LOCAL_HISTORY_PAGE_TIMEOUT_MS,
    private val fetchPage: suspend (offset: Int, limit: Int) -> List<EventWithSong>,
    private val groupEvents: (List<EventWithSong>) -> Map<DateAgo, List<EventWithSong>>,
    private val onError: (Throwable) -> Unit = {},
) {
    private val stateLock = Any()
    private val loadedEvents = mutableListOf<EventWithSong>()
    private var activeGeneration: Long = 0L

    val events = MutableStateFlow<Map<DateAgo, List<EventWithSong>>>(emptyMap())
    val isLoadingMoreEvents = MutableStateFlow(false)
    val canLoadMoreEvents = MutableStateFlow(true)
    val hasLoadedLocalHistory = MutableStateFlow(false)

    suspend fun loadNextPage(reset: Boolean = false) {
        val (generation, offset) =
            synchronized(stateLock) {
                if (reset) {
                    loadedEvents.clear()
                    events.value = emptyMap()
                    canLoadMoreEvents.value = true
                } else if (isLoadingMoreEvents.value || !canLoadMoreEvents.value) {
                    return
                }
                val nextGen = ++activeGeneration
                isLoadingMoreEvents.value = true
                nextGen to loadedEvents.size
            }

        try {
            val page = withTimeout(pageTimeoutMs) { fetchPage(offset, pageSize) }
            synchronized(stateLock) {
                if (generation == activeGeneration) {
                    loadedEvents += page
                    events.value = groupEvents(loadedEvents.toList())
                    canLoadMoreEvents.value = page.size == pageSize
                }
            }
        } catch (timeout: TimeoutCancellationException) {
            onError(timeout)
            synchronized(stateLock) {
                if (generation == activeGeneration) {
                    canLoadMoreEvents.value = false
                }
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (throwable: Throwable) {
            onError(throwable)
            synchronized(stateLock) {
                if (generation == activeGeneration) {
                    canLoadMoreEvents.value = false
                }
            }
        } finally {
            synchronized(stateLock) {
                if (generation == activeGeneration) {
                    isLoadingMoreEvents.value = false
                    hasLoadedLocalHistory.value = true
                }
            }
        }
    }
}

/**
 * Pure-Kotlin state coordinator for remote history fetches that guarantees [RemoteHistoryUiState.Loading]
 * resolves to [RemoteHistoryUiState.Success], [RemoteHistoryUiState.Empty], or [RemoteHistoryUiState.Error]
 * on success, empty response, failure, or timeout.
 */
internal class RemoteHistoryCoordinator(
    private val timeoutMs: Long = REMOTE_HISTORY_FETCH_TIMEOUT_MS,
    private val fetchRemote: suspend (forceRefresh: Boolean) -> RemoteHistorySnapshot,
    private val onFailure: (Throwable, silent: Boolean) -> Unit = { _, _ -> },
) {
    private val stateLock = Any()
    private var activeGeneration: Long = 0L
    private var inFlightSilent: Boolean = false

    private val _state = MutableStateFlow<RemoteHistoryUiState>(RemoteHistoryUiState.Loading)
    val state: StateFlow<RemoteHistoryUiState> = _state

    suspend fun fetchExplicit() {
        val generation =
            synchronized(stateLock) {
                inFlightSilent = false
                _state.value = RemoteHistoryUiState.Loading
                ++activeGeneration
            }
        runFetch(generation = generation, forceRefresh = true, silent = false)
    }

    suspend fun fetchSilent() {
        val generation =
            synchronized(stateLock) {
                if (_state.value is RemoteHistoryUiState.Error) {
                    inFlightSilent = false
                    _state.value = RemoteHistoryUiState.Loading
                    ++activeGeneration to true
                } else if (inFlightSilent) {
                    return
                } else {
                    inFlightSilent = true
                    ++activeGeneration to false
                }
            }
        val (gen, promotedToExplicit) = generation
        runFetch(
            generation = gen,
            forceRefresh = promotedToExplicit,
            silent = !promotedToExplicit,
        )
    }

    private suspend fun runFetch(
        generation: Long,
        forceRefresh: Boolean,
        silent: Boolean,
    ) {
        val initialState = _state.value
        try {
            val snapshot = withTimeout(timeoutMs) { fetchRemote(forceRefresh) }
            synchronized(stateLock) {
                if (generation == activeGeneration) {
                    _state.value = snapshot.toRemoteUiState()
                }
            }
        } catch (timeout: TimeoutCancellationException) {
            onFailure(timeout, silent)
            settleErrorState(generation, initialState, silent)
        } catch (cancelled: CancellationException) {
            synchronized(stateLock) {
                if (!silent && generation == activeGeneration && _state.value is RemoteHistoryUiState.Loading) {
                    _state.value = RemoteHistoryUiState.Error
                }
            }
            throw cancelled
        } catch (throwable: Throwable) {
            onFailure(throwable, silent)
            settleErrorState(generation, initialState, silent)
        } finally {
            synchronized(stateLock) {
                if (generation == activeGeneration) {
                    inFlightSilent = false
                }
            }
        }
    }

    private fun settleErrorState(
        generation: Long,
        initialState: RemoteHistoryUiState,
        silent: Boolean,
    ) {
        synchronized(stateLock) {
            if (generation != activeGeneration) return
            if (!silent || initialState !is RemoteHistoryUiState.Success) {
                _state.value = RemoteHistoryUiState.Error
            }
        }
    }
}

internal fun RemoteHistorySnapshot.toRemoteUiState(): RemoteHistoryUiState {
    if (entries.isEmpty()) {
        return if (youtubeOk || spotifyOk) RemoteHistoryUiState.Empty else RemoteHistoryUiState.Error
    }
    val sections =
        entries
            .groupBy { it.sectionTitle }
            .map { (title, grouped) ->
                HistoryPage.HistorySection(
                    title = title,
                    songs = grouped.map { it.songItem },
                )
            }
    val sourceMap = entries.associate { it.songItem.id to it.event.source }
    return RemoteHistoryUiState.Success(
        page = HistoryPage(sections = sections),
        sourceMap = sourceMap,
    )
}

sealed interface RemoteHistoryUiState {
    data object Loading : RemoteHistoryUiState

    data class Success(
        val page: HistoryPage,
        val sourceMap: Map<String, UnifiedHistorySource> = emptyMap(),
    ) : RemoteHistoryUiState

    data object Empty : RemoteHistoryUiState

    data object Error : RemoteHistoryUiState
}

sealed class DateAgo {
    data object Today : DateAgo()

    data object Yesterday : DateAgo()

    data object ThisWeek : DateAgo()

    data object LastWeek : DateAgo()

    class Other(
        val date: LocalDate,
    ) : DateAgo() {
        override fun equals(other: Any?): Boolean {
            if (other is Other) return date == other.date
            return super.equals(other)
        }

        override fun hashCode(): Int = date.hashCode()
    }
}
