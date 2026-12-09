package moe.rukamori.archivetune.connect

import java.time.Instant
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import moe.rukamori.archivetune.innertube.YouTube
import moe.rukamori.archivetune.innertube.models.Album
import moe.rukamori.archivetune.innertube.models.Artist
import moe.rukamori.archivetune.innertube.models.SongItem
import moe.rukamori.archivetune.innertube.pages.HistoryPage
import moe.rukamori.archivetune.spotify.SpotifyLibraryRepository
import moe.rukamori.archivetune.spotify.SpotifyMapper
import moe.rukamori.archivetune.spotify.SpotifyPlayHistoryItem

data class MergedRemoteEntry(
    val event: UnifiedPlayEvent,
    val songItem: SongItem,
    val sectionTitle: String,
)

data class RemoteHistorySnapshot(
    val items: List<UnifiedPlayEvent> = emptyList(),
    val entries: List<MergedRemoteEntry> = emptyList(),
    val youtubeOk: Boolean = false,
    val spotifyOk: Boolean = false,
)

@Singleton
class RemoteHistoryRepository @Inject constructor(
    private val spotifyLibraryRepository: SpotifyLibraryRepository,
) {
    private val fetchMutex = Mutex()
    @Volatile
    private var cachedSnapshot: RemoteHistorySnapshot? = null
    @Volatile
    private var cachedAtMs: Long = 0L

    suspend fun getMergedRemoteHistory(forceRefresh: Boolean = false): RemoteHistorySnapshot =
        withContext(Dispatchers.IO) {
            val now = System.currentTimeMillis()
            val existing = cachedSnapshot
            if (!forceRefresh && existing != null && (now - cachedAtMs) < CACHE_TTL_MS) {
                return@withContext existing
            }

            fetchMutex.withLock {
                val nowLocked = System.currentTimeMillis()
                val existingLocked = cachedSnapshot
                if (!forceRefresh && existingLocked != null && (nowLocked - cachedAtMs) < CACHE_TTL_MS) {
                    return@withLock existingLocked
                }

                val snapshot = fetchFresh(nowLocked)
                if (snapshot.youtubeOk || snapshot.spotifyOk) {
                    cachedSnapshot = snapshot
                    cachedAtMs = System.currentTimeMillis()
                }
                snapshot
            }
        }

    fun getCachedRemoteEvents(): List<UnifiedPlayEvent> =
        cachedSnapshot?.items ?: emptyList()

    private suspend fun <T> fetchSourceWithTimeout(
        block: suspend () -> T,
    ): Result<T> =
        try {
            Result.success(withTimeout(SOURCE_FETCH_TIMEOUT_MS) { block() })
        } catch (e: TimeoutCancellationException) {
            Result.failure(e)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            Result.failure(e)
        }

    private suspend fun fetchFresh(nowMs: Long): RemoteHistorySnapshot =
        coroutineScope {
            val ytDeferred = async {
                fetchSourceWithTimeout { YouTube.musicHistory().getOrThrow() }
            }

            val spDeferred = async {
                fetchSourceWithTimeout { spotifyLibraryRepository.fetchRecentlyPlayed(limit = 50) }
            }

            val ytResult = ytDeferred.await()
            val spResult = spDeferred.await()

            val songItemByEventId = HashMap<String, SongItem>()
            val sectionByEventId = HashMap<String, String>()

            val ytEvents = ArrayList<UnifiedPlayEvent>()
            val ytPage = ytResult.getOrNull()
            if (ytPage != null) {
                var globalIndex = 0
                ytPage.sections.orEmpty().forEachIndexed { sectionIndex, section ->
                    val baseOffsetMs = estimateSectionOffsetMs(section.title, sectionIndex)
                    section.songs.forEach { song ->
                        val eventId = "yt:${song.id}:$globalIndex"
                        val approxPlayedAt = (nowMs - baseOffsetMs - globalIndex * 180_000L).coerceAtLeast(1_000L)
                        val artistText = song.artists.joinToString(", ") { it.name }.ifBlank { "YouTube Music" }
                        ytEvents.add(
                            UnifiedPlayEvent(
                                id = eventId,
                                title = song.title,
                                artist = artistText,
                                album = song.album?.name,
                                thumbnailUrl = song.thumbnail.takeIf { it.isNotBlank() },
                                durationMs = (song.duration?.toLong()?.coerceAtLeast(0L) ?: 0L) * 1000L,
                                playedAtMs = approxPlayedAt,
                                source = UnifiedHistorySource.YOUTUBE,
                                deviceName = "YouTube Music",
                                deviceKind = UnifiedDeviceKind.REMOTE,
                                sourceId = song.id,
                            )
                        )
                        songItemByEventId[eventId] = song
                        sectionByEventId[eventId] = section.title
                        globalIndex += 1
                    }
                }
            }

            val spEvents = ArrayList<UnifiedPlayEvent>()
            val spItems = spResult.getOrNull().orEmpty()
            spItems.forEachIndexed { index, item ->
                val track = item.track
                val cleanId = track.id
                    .removePrefix("spotify:track:")
                    .removePrefix("spotify://track/")
                    .removePrefix("spotify://")
                val playedAtMs = parseIsoInstantMs(item.playedAt)
                    ?: (nowMs - index * 180_000L).coerceAtLeast(1_000L)
                val eventId = "sp:$cleanId:$playedAtMs:$index"
                val artistText = track.artists.joinToString(", ") { it.name }.ifBlank { "Spotify" }
                val thumb = SpotifyMapper.getTrackThumbnail(track)
                val songItem = SongItem(
                    id = "spotify:track:$cleanId",
                    title = track.name,
                    artists = track.artists.map { Artist(name = it.name, id = it.id) },
                    album = track.album?.let { Album(name = it.name, id = it.id) },
                    duration = (track.durationMs / 1000).coerceAtLeast(0),
                    thumbnail = thumb.orEmpty(),
                    explicit = track.explicit,
                )
                spEvents.add(
                    UnifiedPlayEvent(
                        id = eventId,
                        title = track.name,
                        artist = artistText,
                        album = track.album?.name,
                        thumbnailUrl = thumb,
                        durationMs = track.durationMs.toLong().coerceAtLeast(0L),
                        playedAtMs = playedAtMs,
                        source = UnifiedHistorySource.SPOTIFY,
                        deviceName = "Spotify",
                        deviceKind = UnifiedDeviceKind.REMOTE,
                        sourceId = cleanId,
                    )
                )
                songItemByEventId[eventId] = songItem
                sectionByEventId[eventId] = formatBucketTitle(playedAtMs, nowMs)
            }

            val mergedEvents = UnifiedHistoryCore.mergeRemoteHistory(ytEvents, spEvents)
            val entries = mergedEvents.mapNotNull { ev ->
                val songItem = songItemByEventId[ev.id] ?: return@mapNotNull null
                val sectionTitle = sectionByEventId[ev.id] ?: formatBucketTitle(ev.playedAtMs, nowMs)
                MergedRemoteEntry(
                    event = ev,
                    songItem = songItem,
                    sectionTitle = sectionTitle,
                )
            }

            RemoteHistorySnapshot(
                items = mergedEvents,
                entries = entries,
                youtubeOk = ytResult.isSuccess,
                spotifyOk = spResult.isSuccess && (spItems.isNotEmpty() || ytResult.isSuccess),
            )
        }

    private fun parseIsoInstantMs(raw: String): Long? {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return null
        return runCatching { Instant.parse(trimmed).toEpochMilli() }.getOrNull()
    }

    private fun estimateSectionOffsetMs(title: String, sectionIndex: Int): Long {
        val lower = title.lowercase()
        return when {
            "today" in lower || "сегодня" in lower -> 0L
            "yesterday" in lower || "вчера" in lower -> 86_400_000L
            "this week" in lower || "на этой неделе" in lower -> 3L * 86_400_000L
            "last week" in lower || "на прошлой неделе" in lower -> 8L * 86_400_000L
            else -> (sectionIndex.coerceAtLeast(0) + 1) * 7L * 86_400_000L
        }
    }

    private fun formatBucketTitle(playedAtMs: Long, nowMs: Long): String {
        val ageMs = (nowMs - playedAtMs).coerceAtLeast(0L)
        return when {
            ageMs < 86_400_000L -> "Today"
            ageMs < 2L * 86_400_000L -> "Yesterday"
            ageMs < 7L * 86_400_000L -> "This week"
            ageMs < 14L * 86_400_000L -> "Last week"
            else -> "Earlier"
        }
    }

    companion object {
        private const val CACHE_TTL_MS = 3L * 60L * 1000L
        private const val SOURCE_FETCH_TIMEOUT_MS = 15_000L
    }
}
