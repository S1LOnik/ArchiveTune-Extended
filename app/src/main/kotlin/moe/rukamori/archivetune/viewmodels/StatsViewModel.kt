/*
 * ArchiveTune (2026)
 * © Rukamori — github.com/rukamori
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package moe.rukamori.archivetune.viewmodels

import androidx.annotation.StringRes
import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import moe.rukamori.archivetune.R
import moe.rukamori.archivetune.connect.RemoteHistoryRepository
import moe.rukamori.archivetune.connect.RemoteHistorySnapshot
import moe.rukamori.archivetune.connect.UnifiedDeviceKind
import moe.rukamori.archivetune.connect.UnifiedHistoryCore
import moe.rukamori.archivetune.connect.UnifiedHistorySource
import moe.rukamori.archivetune.connect.UnifiedPlayEvent
import moe.rukamori.archivetune.constants.statToPeriod
import moe.rukamori.archivetune.db.MusicDatabase
import moe.rukamori.archivetune.db.entities.Album
import moe.rukamori.archivetune.db.entities.Artist
import moe.rukamori.archivetune.db.entities.ArtistEntity
import moe.rukamori.archivetune.db.entities.ListeningBySlot
import moe.rukamori.archivetune.db.entities.ListeningSummary
import moe.rukamori.archivetune.db.entities.ListeningTotals
import moe.rukamori.archivetune.db.entities.Song
import moe.rukamori.archivetune.db.entities.SongArtistTuple
import moe.rukamori.archivetune.db.entities.SongWithStats
import moe.rukamori.archivetune.innertube.YouTube
import moe.rukamori.archivetune.ui.screens.OptionStats
import moe.rukamori.archivetune.utils.TrackMetadataNormalizer
import moe.rukamori.archivetune.utils.reportException
import java.time.Duration
import java.time.LocalDateTime
import java.time.ZoneOffset
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject

sealed interface StatsScreenState {
    data object Loading : StatsScreenState

    data class Success(
        val data: StatsUiData,
    ) : StatsScreenState

    data object Empty : StatsScreenState

    data class Error(
        @StringRes val messageResId: Int,
    ) : StatsScreenState
}

@Immutable
data class StatsUiData(
    val selectedOption: OptionStats,
    val selectedPeriodIndex: Int,
    val visibleRankedSongs: List<SongWithStats>,
    val songArtistsById: Map<String, String>,
    val rankedSongCount: Int,
    val mostPlayedArtists: List<Artist>,
    val mostPlayedAlbums: List<Album>,
    val listeningByHour: List<ListeningBySlot>,
    val listeningByDayOfWeek: List<ListeningBySlot>,
    val listeningSummary: ListeningSummary,
    val firstEventTimestamp: LocalDateTime?,
    val isSongListExpanded: Boolean,
    val canExpandSongList: Boolean,
)

internal data class ProcessedRankedSongs(
    val rankedSongs: List<SongWithStats>,
    val songArtistsById: Map<String, String>,
)

internal object StatsDataProcessor {
    const val COLLAPSED_SONG_COUNT = 5
    const val MAX_METADATA_REFRESH_BATCH = 15

    /**
     * Groups ordered `(songId, artistName)` tuples into a compact display map without
     * loading full `Song` `@Relation` graphs into memory.
     */
    fun groupArtistNames(tuples: List<SongArtistTuple>): Map<String, String> {
        if (tuples.isEmpty()) return emptyMap()
        val builders = LinkedHashMap<String, StringBuilder>()
        for (tuple in tuples) {
            val cleanName = tuple.artistName.trim()
            if (cleanName.isEmpty()) continue
            val existing = builders[tuple.songId]
            if (existing == null) {
                builders[tuple.songId] = StringBuilder(cleanName)
            } else {
                existing.append(", ").append(cleanName)
            }
        }
        val result = LinkedHashMap<String, String>(builders.size)
        for ((songId, builder) in builders) {
            result[songId] = builder.toString()
        }
        return result
    }

    /**
     * Normalizes ranked song titles and artist displays in a single pass.
     */
    fun processRankedSongs(
        rankedSongs: List<SongWithStats>,
        rawArtistsById: Map<String, String>,
    ): ProcessedRankedSongs {
        if (rankedSongs.isEmpty()) {
            return ProcessedRankedSongs(rankedSongs = emptyList(), songArtistsById = emptyMap())
        }
        val songArtistsById = LinkedHashMap<String, String>(rankedSongs.size)
        val normalizedRankedSongs =
            rankedSongs.map { songWithStats ->
                val cleaned =
                    TrackMetadataNormalizer.cleanTrackTitleAndArtist(
                        rawTitle = songWithStats.title,
                        rawArtist = rawArtistsById[songWithStats.id],
                        fallbackId = songWithStats.id,
                    )
                if (cleaned.artistDisplay.isNotBlank()) {
                    songArtistsById[songWithStats.id] = cleaned.artistDisplay
                }
                if (cleaned.title == songWithStats.title) {
                    songWithStats
                } else {
                    songWithStats.copy(title = cleaned.title)
                }
            }
        return ProcessedRankedSongs(
            rankedSongs = normalizedRankedSongs,
            songArtistsById = songArtistsById,
        )
    }

    fun selectVisibleRankedSongs(
        rankedSongs: List<SongWithStats>,
        expanded: Boolean,
        collapsedCount: Int = COLLAPSED_SONG_COUNT,
    ): List<SongWithStats> =
        if (expanded || rankedSongs.size <= collapsedCount) {
            rankedSongs
        } else {
            rankedSongs.subList(0, collapsedCount)
        }

    fun selectArtistRefreshCandidates(
        artists: List<Artist>,
        alreadyAttemptedIds: Set<String>,
        now: LocalDateTime = LocalDateTime.now(),
        maxBatchSize: Int = MAX_METADATA_REFRESH_BATCH,
    ): List<ArtistEntity> =
        artists
            .asSequence()
            .map { it.artist }
            .filter { artist ->
                artist.id !in alreadyAttemptedIds &&
                    artist.isYouTubeArtist &&
                    (artist.thumbnailUrl == null || Duration.between(artist.lastUpdateTime, now) > Duration.ofDays(10))
            }.take(maxBatchSize)
            .toList()

    fun selectAlbumRefreshCandidates(
        albums: List<Album>,
        alreadyAttemptedIds: Set<String>,
        maxBatchSize: Int = MAX_METADATA_REFRESH_BATCH,
    ): List<Album> =
        albums
            .asSequence()
            .filter { album ->
                album.id !in alreadyAttemptedIds && album.album.songCount == 0
            }.take(maxBatchSize)
            .toList()
}

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class StatsViewModel
    @Inject
    constructor(
        private val database: MusicDatabase,
        private val remoteHistoryRepository: RemoteHistoryRepository,
    ) : ViewModel() {
        private val selectedOption = MutableStateFlow(OptionStats.CONTINUOUS)
        private val indexChips = MutableStateFlow(0)
        private val isSongListExpanded = MutableStateFlow(false)
        private val isYearPickerOpen = MutableStateFlow(false)
        private val refreshRequest = MutableStateFlow(0L)

        val yearPickerOpen: StateFlow<Boolean> = isYearPickerOpen

        fun onOptionSelected(option: OptionStats) {
            if (selectedOption.value == option) return
            selectedOption.value = option
            indexChips.value = 0
            isSongListExpanded.value = false
        }

        fun onChipIndexChanged(index: Int) {
            if (indexChips.value == index) return
            indexChips.value = index
            isSongListExpanded.value = false
        }

        fun toggleSongListExpanded() {
            isSongListExpanded.value = !isSongListExpanded.value
        }

        fun showYearPicker() {
            isYearPickerOpen.value = true
        }

        fun dismissYearPicker() {
            isYearPickerOpen.value = false
        }

        fun retry() {
            refreshRequest.value += 1L
        }

        private val attemptedArtistRefreshIds = ConcurrentHashMap.newKeySet<String>()
        private val attemptedAlbumRefreshIds = ConcurrentHashMap.newKeySet<String>()

        suspend fun resolveSong(songId: String): Song? =
            withContext(Dispatchers.IO) {
                database.getSongById(songId)
            }

        suspend fun loadShuffledSongs(): List<Song> =
            withContext(Dispatchers.IO) {
                val selection = selectedOption.value
                val periodIndex = indexChips.value
                database
                    .mostPlayedSongs(
                        fromTimeStamp = statToPeriod(selection, periodIndex),
                        limit = -1,
                        toTimeStamp = toTimestamp(selection, periodIndex),
                    ).first()
                    .filter { song -> song.artists.none { it.blockedAt != null } }
                    .shuffled()
            }

        private fun periodPair() =
            combine(selectedOption, indexChips) { opt, idx -> Pair(opt, idx) }
                .distinctUntilChanged()

        private fun toTimestamp(
            selection: OptionStats,
            t: Int,
        ): Long =
            if (selection == OptionStats.CONTINUOUS || t == 0) {
                LocalDateTime.now().toInstant(ZoneOffset.UTC).toEpochMilli()
            } else {
                statToPeriod(selection, t - 1)
            }

        private val mostPlayedSongsStats =
            periodPair()
                .flatMapLatest { (selection, t) ->
                    database.mostPlayedSongsStats(
                        fromTimeStamp = statToPeriod(selection, t),
                        limit = -1,
                        toTimeStamp = toTimestamp(selection, t),
                    )
                }

        private val mostPlayedSongArtistNames =
            periodPair()
                .flatMapLatest { (selection, t) ->
                    database.mostPlayedSongArtistNames(
                        fromTimeStamp = statToPeriod(selection, t),
                        toTimeStamp = toTimestamp(selection, t),
                    )
                }

        private val mostPlayedArtists =
            periodPair()
                .flatMapLatest { (selection, t) ->
                    database
                        .mostPlayedArtists(
                            statToPeriod(selection, t),
                            limit = -1,
                            toTimeStamp = toTimestamp(selection, t),
                        ).map { artists ->
                            TrackMetadataNormalizer.deduplicateArtists(
                                artists.filter { it.artist.blockedAt == null },
                            )
                        }
                }

        private val mostPlayedAlbums =
            periodPair()
                .flatMapLatest { (selection, t) ->
                    database
                        .mostPlayedAlbums(
                            statToPeriod(selection, t),
                            limit = -1,
                            toTimeStamp = toTimestamp(selection, t),
                        ).map { albums -> albums.filter { album -> album.artists.none { it.blockedAt != null } } }
                }

        private val listeningByHour =
            periodPair()
                .flatMapLatest { (selection, t) ->
                    database.listeningByHour(
                        fromTimestamp = statToPeriod(selection, t),
                        toTimestamp = toTimestamp(selection, t),
                    )
                }

        private val listeningByDayOfWeek =
            periodPair()
                .flatMapLatest { (selection, t) ->
                    database.listeningByDayOfWeek(
                        fromTimestamp = statToPeriod(selection, t),
                        toTimestamp = toTimestamp(selection, t),
                    )
                }

        private val listeningTotals =
            periodPair()
                .flatMapLatest { (selection, t) ->
                    database.listeningTotals(
                        fromTimestamp = statToPeriod(selection, t),
                        toTimestamp = toTimestamp(selection, t),
                    )
                }

        private val firstEventTimestamp =
            database
                .firstEventTimestamp()
                .distinctUntilChanged()

        private val primaryStats =
            combine(
                mostPlayedSongsStats,
                mostPlayedSongArtistNames,
                mostPlayedArtists,
                mostPlayedAlbums,
            ) { rankedSongs, artistTuples, artists, albums ->
                val rawArtistsById = StatsDataProcessor.groupArtistNames(artistTuples)
                val processedSongs =
                    StatsDataProcessor.processRankedSongs(
                        rankedSongs = rankedSongs,
                        rawArtistsById = rawArtistsById,
                    )
                PrimaryStats(
                    rankedSongs = processedSongs.rankedSongs,
                    songArtistsById = processedSongs.songArtistsById,
                    artists = artists,
                    albums = albums,
                )
            }.flowOn(Dispatchers.Default)

        private val listeningStats =
            combine(
                listeningByHour,
                listeningByDayOfWeek,
                listeningTotals,
                firstEventTimestamp,
            ) { byHour, byDay, totals, firstTimestamp ->
                ListeningStats(
                    byHour = byHour,
                    byDay = byDay,
                    totals = totals,
                    firstEventTimestamp = firstTimestamp,
                )
            }.flowOn(Dispatchers.Default)

        private val remoteAndLocalUnifiedInputs =
            refreshRequest
                .flatMapLatest {
                    flow {
                        val remote =
                            runCatching { remoteHistoryRepository.getMergedRemoteHistory() }
                                .getOrElse {
                                    RemoteHistorySnapshot(
                                        items = emptyList(),
                                        entries = emptyList(),
                                        youtubeOk = false,
                                        spotifyOk = false,
                                    )
                                }
                        val localEvents =
                            runCatching {
                                database.events(limit = 5_000, offset = 0).map { row ->
                                    val playedAtMs = row.event.timestamp.toInstant(ZoneOffset.UTC).toEpochMilli()
                                    val durationMs =
                                        row.event.playTime.takeIf { it > 0L }
                                            ?: (row.song.song.duration.toLong().coerceAtLeast(0L) * 1000L)
                                    val isDesktop = !row.event.sourceDeviceId.isNullOrBlank()
                                    UnifiedPlayEvent(
                                        id = row.event.eventUuid ?: "local:${row.event.id}",
                                        title = row.song.song.title,
                                        artist = row.song.artists.joinToString(", ") { it.name },
                                        thumbnailUrl = row.song.song.thumbnailUrl,
                                        durationMs = durationMs,
                                        playedAtMs = playedAtMs,
                                        source = UnifiedHistorySource.LOCAL,
                                        deviceName = row.event.sourceDeviceId,
                                        deviceKind =
                                            if (isDesktop) {
                                                UnifiedDeviceKind.DESKTOP
                                            } else {
                                                UnifiedDeviceKind.PHONE
                                            },
                                        sourceId = row.song.song.id,
                                    )
                                }
                            }.getOrElse { emptyList() }
                        emit(Pair(remote, localEvents))
                    }.flowOn(Dispatchers.IO)
                }

        val screenState: StateFlow<StatsScreenState> =
            refreshRequest
                .flatMapLatest {
                    combine(
                        primaryStats,
                        listeningStats,
                        selectedOption,
                        indexChips,
                        isSongListExpanded,
                        remoteAndLocalUnifiedInputs,
                    ) { args ->
                        @Suppress("UNCHECKED_CAST")
                        val primary = args[0] as PrimaryStats
                        val listening = args[1] as ListeningStats
                        val option = args[2] as OptionStats
                        val periodIndex = args[3] as Int
                        val expanded = args[4] as Boolean
                        @Suppress("UNCHECKED_CAST")
                        val unifiedInputs = args[5] as Pair<RemoteHistorySnapshot, List<UnifiedPlayEvent>>

                        val windowStartMs = statToPeriod(option, periodIndex)
                        val windowEndMs = toTimestamp(option, periodIndex)
                        val localInWindow =
                            unifiedInputs.second.filter { ev ->
                                ev.playedAtMs in windowStartMs..windowEndMs
                            }
                        val localWindowListeningMs = localInWindow.sumOf { it.durationMs.coerceAtLeast(0L) }
                        val unifiedStats =
                            UnifiedHistoryCore.aggregateUnifiedStats(
                                localEvents = localInWindow,
                                remoteItems = unifiedInputs.first.items,
                                windowStartMs = windowStartMs,
                                windowEndMs = windowEndMs,
                            )
                        val addedRemoteListeningMs =
                            (unifiedStats.totalListeningMs - localWindowListeningMs).coerceAtLeast(0L)

                        val summary =
                            ListeningSummary(
                                totalPlayCount = listening.totals.totalPlayCount + unifiedStats.remotePlays,
                                totalTimeListened = listening.totals.totalTimeListened + addedRemoteListeningMs,
                                uniqueSongsCount = primary.rankedSongs.size,
                                uniqueArtistsCount = primary.artists.size,
                                uniqueAlbumsCount = primary.albums.size,
                                remotePlayCount = unifiedStats.remotePlays,
                                spotifyPlayCount = unifiedStats.spotifyPlays,
                                youtubePlayCount = unifiedStats.youtubePlays,
                            )
                        if (summary.totalPlayCount == 0 && primary.rankedSongs.isEmpty()) {
                            StatsScreenState.Empty
                        } else {
                            StatsScreenState.Success(
                                StatsUiData(
                                    selectedOption = option,
                                    selectedPeriodIndex = periodIndex,
                                    visibleRankedSongs =
                                        StatsDataProcessor.selectVisibleRankedSongs(
                                            rankedSongs = primary.rankedSongs,
                                            expanded = expanded,
                                        ),
                                    songArtistsById = primary.songArtistsById,
                                    rankedSongCount = primary.rankedSongs.size,
                                    mostPlayedArtists = primary.artists,
                                    mostPlayedAlbums = primary.albums,
                                    listeningByHour = listening.byHour,
                                    listeningByDayOfWeek = listening.byDay,
                                    listeningSummary = summary,
                                    firstEventTimestamp = listening.firstEventTimestamp,
                                    isSongListExpanded = expanded,
                                    canExpandSongList = primary.rankedSongs.size > StatsDataProcessor.COLLAPSED_SONG_COUNT,
                                ),
                            )
                        }
                    }.flowOn(Dispatchers.Default)
                        .catch { throwable ->
                            if (throwable is CancellationException) throw throwable
                            reportException(throwable)
                            emit(StatsScreenState.Error(R.string.error_unknown))
                        }
                }.stateIn(
                    scope = viewModelScope,
                    started = SharingStarted.WhileSubscribed(5_000),
                    initialValue = StatsScreenState.Loading,
                )

        init {
            viewModelScope.launch(Dispatchers.IO) {
                mostPlayedArtists.collect { artists ->
                    val candidates =
                        StatsDataProcessor.selectArtistRefreshCandidates(
                            artists = artists,
                            alreadyAttemptedIds = attemptedArtistRefreshIds,
                        )
                    candidates.forEach { artist ->
                        attemptedArtistRefreshIds.add(artist.id)
                        YouTube.artist(artist.id).onSuccess { artistPage ->
                            database.query {
                                update(artist, artistPage)
                            }
                        }
                    }
                }
            }
            viewModelScope.launch(Dispatchers.IO) {
                mostPlayedAlbums.collect { albums ->
                    val candidates =
                        StatsDataProcessor.selectAlbumRefreshCandidates(
                            albums = albums,
                            alreadyAttemptedIds = attemptedAlbumRefreshIds,
                        )
                    candidates.forEach { album ->
                        attemptedAlbumRefreshIds.add(album.id)
                        YouTube
                            .album(album.id)
                            .onSuccess { albumPage ->
                                database.query {
                                    update(album.album, albumPage, album.artists)
                                }
                            }.onFailure {
                                reportException(it)
                                if (it.message?.contains("NOT_FOUND") == true) {
                                    database.query {
                                        delete(album.album)
                                    }
                                }
                            }
                    }
                }
            }
        }

        private data class PrimaryStats(
            val rankedSongs: List<SongWithStats>,
            val songArtistsById: Map<String, String>,
            val artists: List<Artist>,
            val albums: List<Album>,
        )

        private data class ListeningStats(
            val byHour: List<ListeningBySlot>,
            val byDay: List<ListeningBySlot>,
            val totals: ListeningTotals,
            val firstEventTimestamp: LocalDateTime?,
        )
    }
