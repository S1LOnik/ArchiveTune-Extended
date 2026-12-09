/*
 * ArchiveTune (2026)
 * © Rukamori — github.com/rukamori
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package moe.rukamori.archivetune.connect

import android.content.Context
import android.util.Log
import androidx.datastore.preferences.core.edit
import dagger.hilt.android.qualifiers.ApplicationContext
import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.contentType
import io.ktor.http.isSuccess
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import moe.rukamori.archivetune.constants.ConnectStatsLastSyncAtKey
import moe.rukamori.archivetune.constants.ConnectStatsLocalCursorIdKey
import moe.rukamori.archivetune.constants.ConnectStatsLocalCursorKey
import moe.rukamori.archivetune.constants.ConnectStatsServerCursorKey
import moe.rukamori.archivetune.db.MusicDatabase
import moe.rukamori.archivetune.db.entities.ArtistEntity
import moe.rukamori.archivetune.db.entities.Event
import moe.rukamori.archivetune.db.entities.PlayCountEntity
import moe.rukamori.archivetune.db.entities.SongArtistMap
import moe.rukamori.archivetune.db.entities.SongEntity
import moe.rukamori.archivetune.utils.TrackMetadataNormalizer
import moe.rukamori.archivetune.utils.dataStore
import moe.rukamori.archivetune.utils.isLocalMediaId
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.max

@Singleton
class ConnectStatsSyncManager
    @Inject
    constructor(
        @ApplicationContext private val context: Context,
        private val database: MusicDatabase,
    ) {
        internal data class CompositeCursor(
            val updatedAtMs: Long,
            val id: Long,
        )

        internal data class PlayTimeMergeDecision(
            val shouldUpdate: Boolean,
            val mergedPlayTimeMs: Long,
            val deltaPlayTimeMs: Long,
            val mergedUpdatedAtMs: Long,
        )

        companion object {
            private const val TAG = "ConnectStatsSync"
            private const val BATCH_SIZE = 500
            private const val MAX_SYNC_ROUNDS = 100

            internal fun filterOutboundEvents(
                candidates: List<Event>,
                localDeviceId: String,
            ): List<Event> =
                candidates.filter { event ->
                    !event.eventUuid.isNullOrBlank() && event.sourceDeviceId == localDeviceId
                }

            internal fun advanceCompositeCursor(
                current: CompositeCursor,
                exportedBatch: List<Event>,
            ): CompositeCursor {
                var next = current
                for (event in exportedBatch) {
                    if (
                        event.updatedAtMs > next.updatedAtMs ||
                        (event.updatedAtMs == next.updatedAtMs && event.id > next.id)
                    ) {
                        next = CompositeCursor(updatedAtMs = event.updatedAtMs, id = event.id)
                    }
                }
                return next
            }

            internal fun computeBackfillTimestamp(
                existingUpdatedAtMs: Long,
                batchBaseNowMs: Long,
                indexInBatch: Int,
            ): Long = max(existingUpdatedAtMs, batchBaseNowMs + indexInBatch.toLong())

            internal fun evaluatePlayTimeMerge(
                existingPlayTimeMs: Long,
                existingUpdatedAtMs: Long,
                incomingPlayTimeMs: Long,
                incomingUpdatedAtMs: Long,
            ): PlayTimeMergeDecision {
                if (incomingPlayTimeMs <= existingPlayTimeMs) {
                    return PlayTimeMergeDecision(
                        shouldUpdate = false,
                        mergedPlayTimeMs = existingPlayTimeMs,
                        deltaPlayTimeMs = 0L,
                        mergedUpdatedAtMs = existingUpdatedAtMs,
                    )
                }
                return PlayTimeMergeDecision(
                    shouldUpdate = true,
                    mergedPlayTimeMs = incomingPlayTimeMs,
                    deltaPlayTimeMs = incomingPlayTimeMs - existingPlayTimeMs,
                    mergedUpdatedAtMs = max(existingUpdatedAtMs, incomingUpdatedAtMs),
                )
            }

            /**
             * Deduplicates an incoming batch by `eventUuid` using `at-cache` LWW CRDT
             * semantics (`updatedAtMs` wins, tie-broken by larger `playTimeMs`, while
             * keeping monotonic max `playTimeMs`).
             */
            internal fun deduplicateIncomingEvents(events: List<ConnectStatsEvent>): List<ConnectStatsEvent> {
                if (events.size <= 1) return events.filter { it.eventUuid.isNotBlank() }
                val byUuid = LinkedHashMap<String, ConnectStatsEvent>(events.size)
                for (event in events) {
                    if (event.eventUuid.isBlank()) continue
                    val prev = byUuid[event.eventUuid]
                    if (prev == null) {
                        byUuid[event.eventUuid] = event
                    } else {
                        val incomingWins =
                            event.updatedAtMs > prev.updatedAtMs ||
                                (event.updatedAtMs == prev.updatedAtMs && event.playTimeMs > prev.playTimeMs)
                        val winner = if (incomingWins) event else prev
                        byUuid[event.eventUuid] =
                            winner.copy(
                                playTimeMs = max(prev.playTimeMs, event.playTimeMs),
                                updatedAtMs = max(prev.updatedAtMs, event.updatedAtMs),
                            )
                    }
                }
                return byUuid.values.toList()
            }
        }

        private val syncMutex = Mutex()

        suspend fun syncWithServer(
            host: String,
            port: Int,
            authToken: String,
            localDeviceId: String,
            httpClient: HttpClient,
        ): Result<Int> =
            syncMutex.withLock {
                withContext(Dispatchers.IO) {
                    runCatching {
                        backfillLegacyEvents(localDeviceId)

                        val prefs = context.dataStore.data.first()
                        var serverCursor = prefs[ConnectStatsServerCursorKey] ?: 0L
                        var localCursor =
                            CompositeCursor(
                                updatedAtMs = prefs[ConnectStatsLocalCursorKey] ?: 0L,
                                id = prefs[ConnectStatsLocalCursorIdKey] ?: 0L,
                            )
                        var totalUnifiedEvents = database.getEventCountSync()

                        var rounds = 0
                        while (rounds < MAX_SYNC_ROUNDS) {
                            rounds++
                            val rawBatch =
                                database.eventsUpdatedAfter(
                                    localDeviceId = localDeviceId,
                                    cursorMs = localCursor.updatedAtMs,
                                    cursorId = localCursor.id,
                                    limit = BATCH_SIZE,
                                )
                            val localBatch = filterOutboundEvents(rawBatch, localDeviceId)
                            val wireEvents =
                                localBatch.mapNotNull { event ->
                                    val uuid = event.eventUuid ?: return@mapNotNull null
                                    val songWithArtists = database.song(event.songId).first()
                                    val song = songWithArtists?.song
                                    val rawArtists =
                                        songWithArtists
                                            ?.artists
                                            ?.map { TrackMetadataNormalizer.cleanArtistName(it.name) }
                                            ?.filter { !TrackMetadataNormalizer.isUnknownArtist(it) }
                                            ?.joinToString(", ")
                                    val cleanedMeta =
                                        TrackMetadataNormalizer.cleanTrackTitleAndArtist(
                                            rawTitle = song?.title,
                                            rawArtist = rawArtists,
                                            fallbackId = event.songId,
                                        )
                                    val source =
                                        when {
                                            event.songId.startsWith("spotify:") -> "spotify"
                                            event.songId.isLocalMediaId() || song?.isLocal == true -> "local"
                                            else -> "youtube"
                                        }
                                    val utcMs =
                                        event.timestamp
                                            .atZone(ZoneId.systemDefault())
                                            .toInstant()
                                            .toEpochMilli()

                                    ConnectStatsEvent(
                                        eventUuid = uuid,
                                        sourceDeviceId = event.sourceDeviceId ?: localDeviceId,
                                        songId = event.songId,
                                        timestampMs = utcMs,
                                        playTimeMs = event.playTime,
                                        updatedAtMs = event.updatedAtMs,
                                        songMeta =
                                            ConnectStatsSongMeta(
                                                title = cleanedMeta.title,
                                                artist = cleanedMeta.artistDisplay,
                                                album = song?.albumName,
                                                thumbnailUrl = song?.thumbnailUrl,
                                                durationMs = max(0L, (song?.duration ?: 0).toLong()) * 1000L,
                                                source = source,
                                            ),
                                    )
                                }

                            val response =
                                httpClient.post("http://$host:$port/api/connect/stats/sync") {
                                    header(HttpHeaders.Authorization, "Bearer $authToken")
                                    contentType(ContentType.Application.Json)
                                    setBody(
                                        StatsSyncRequest(
                                            deviceId = localDeviceId,
                                            sinceServerCursorMs = serverCursor,
                                            limit = BATCH_SIZE,
                                            events = wireEvents,
                                        ),
                                    )
                                }

                            if (!response.status.isSuccess()) {
                                error("Stats sync failed with HTTP ${response.status.value}")
                            }

                            val syncResp = response.body<StatsSyncResponse>()
                            if (syncResp.events.isNotEmpty()) {
                                importEvents(syncResp.events)
                            }

                            if (rawBatch.isNotEmpty()) {
                                localCursor = advanceCompositeCursor(localCursor, rawBatch)
                            }
                            serverCursor = max(serverCursor, syncResp.serverCursorMs)
                            totalUnifiedEvents = syncResp.totalUnifiedEvents

                            context.dataStore.edit { mutablePrefs ->
                                mutablePrefs[ConnectStatsServerCursorKey] = serverCursor
                                mutablePrefs[ConnectStatsLocalCursorKey] = localCursor.updatedAtMs
                                mutablePrefs[ConnectStatsLocalCursorIdKey] = localCursor.id
                                mutablePrefs[ConnectStatsLastSyncAtKey] = System.currentTimeMillis()
                            }

                            val moreLocal = rawBatch.size >= BATCH_SIZE
                            if (!syncResp.hasMore && !moreLocal) {
                                break
                            }
                        }

                        totalUnifiedEvents
                    }.onFailure { e ->
                        Log.w(TAG, "Stats sync error", e)
                    }
                }
            }

        private suspend fun backfillLegacyEvents(localDeviceId: String) {
            var nextMinMs = 0L
            while (true) {
                val batch = database.eventsWithoutUuid(BATCH_SIZE)
                if (batch.isEmpty()) break
                val baseNowMs = max(System.currentTimeMillis(), nextMinMs)
                database.withTransaction {
                    batch.forEachIndexed { index, event ->
                        val utcMs =
                            event.timestamp
                                .atZone(ZoneId.systemDefault())
                                .toInstant()
                                .toEpochMilli()
                        val uuid = "legacy:$localDeviceId:${event.songId}:$utcMs:${event.id}"
                        val updatedAt = computeBackfillTimestamp(event.updatedAtMs, baseNowMs, index)
                        updateEventUuid(
                            id = event.id,
                            uuid = uuid,
                            deviceId = event.sourceDeviceId ?: localDeviceId,
                            updatedAtMs = updatedAt,
                        )
                    }
                }
                nextMinMs = baseNowMs + batch.size.toLong()
            }
        }

        private suspend fun importEvents(events: List<ConnectStatsEvent>) {
            val deduplicated = deduplicateIncomingEvents(events)
            if (deduplicated.isEmpty()) return
            database.withTransaction {
                val zoneId = ZoneId.systemDefault()
                for (wire in deduplicated) {
                    val existing = eventByUuid(wire.eventUuid)
                    if (existing == null) {
                        ensureSongExists(wire)
                        val localDt =
                            LocalDateTime.ofInstant(
                                Instant.ofEpochMilli(wire.timestampMs),
                                zoneId,
                            )
                        insert(
                            Event(
                                songId = wire.songId,
                                timestamp = localDt,
                                playTime = wire.playTimeMs,
                                eventUuid = wire.eventUuid,
                                sourceDeviceId = wire.sourceDeviceId,
                                updatedAtMs = wire.updatedAtMs,
                            ),
                        )
                        incrementTotalPlayTime(wire.songId, wire.playTimeMs)
                        val currentPlayCount = getPlayCountSync(wire.songId, localDt.year, localDt.monthValue)
                        if (currentPlayCount == null) {
                            insert(PlayCountEntity(wire.songId, localDt.year, localDt.monthValue, 1))
                        } else {
                            incrementPlayCountSync(wire.songId, localDt.year, localDt.monthValue)
                        }
                    } else {
                        val merge =
                            evaluatePlayTimeMerge(
                                existingPlayTimeMs = existing.playTime,
                                existingUpdatedAtMs = existing.updatedAtMs,
                                incomingPlayTimeMs = wire.playTimeMs,
                                incomingUpdatedAtMs = wire.updatedAtMs,
                            )
                        if (merge.shouldUpdate) {
                            updateEventPlayTimeAndTimestamp(
                                id = existing.id,
                                playTime = merge.mergedPlayTimeMs,
                                updatedAtMs = merge.mergedUpdatedAtMs,
                            )
                            incrementTotalPlayTime(wire.songId, merge.deltaPlayTimeMs)
                        }
                    }
                }
            }
        }

        private fun ensureSongExists(wire: ConnectStatsEvent) {
            val meta = wire.songMeta
            val cleaned =
                TrackMetadataNormalizer.cleanTrackTitleAndArtist(
                    rawTitle = meta.title,
                    rawArtist = meta.artist,
                    fallbackId = wire.songId,
                )
            val cleanedDuration = (max(0L, meta.durationMs) / 1000L).toInt()
            val cleanedThumb = meta.thumbnailUrl?.takeIf { it.isNotBlank() }
            val cleanedAlbum = meta.album?.takeIf { it.isNotBlank() }

            val existing = database.getSongEntity(wire.songId)
            if (existing == null) {
                val songEntity =
                    SongEntity(
                        id = wire.songId,
                        title = cleaned.title,
                        duration = cleanedDuration,
                        thumbnailUrl = cleanedThumb,
                        albumName = cleanedAlbum,
                        isLocal = meta.source == "local" || wire.songId.isLocalMediaId(),
                    )
                database.insert(songEntity)
            } else {
                val existingCleanedTitle = TrackMetadataNormalizer.cleanTrackTitle(existing.title)
                val shouldUpdateTitle =
                    (existingCleanedTitle.isBlank() ||
                        existingCleanedTitle == wire.songId ||
                        TrackMetadataNormalizer.isUnknownArtist(existingCleanedTitle)) &&
                        cleaned.title.isNotBlank() &&
                        cleaned.title != wire.songId
                val updatedTitle = if (shouldUpdateTitle) cleaned.title else existing.title
                val updatedThumb = existing.thumbnailUrl?.takeIf { it.isNotBlank() } ?: cleanedThumb
                val updatedAlbum = existing.albumName?.takeIf { it.isNotBlank() } ?: cleanedAlbum
                val updatedDuration = if (existing.duration <= 0 && cleanedDuration > 0) cleanedDuration else existing.duration
                if (updatedTitle != existing.title ||
                    updatedThumb != existing.thumbnailUrl ||
                    updatedAlbum != existing.albumName ||
                    updatedDuration != existing.duration
                ) {
                    database.update(
                        existing.copy(
                            title = updatedTitle,
                            thumbnailUrl = updatedThumb,
                            albumName = updatedAlbum,
                            duration = updatedDuration,
                        ),
                    )
                }
            }

            if (database.songArtistMap(wire.songId).isNotEmpty() || cleaned.artists.isEmpty()) return

            val allArtists by lazy { database.allArtistEntities() }
            cleaned.artists.forEachIndexed { index, artistName ->
                val normalizedKey = TrackMetadataNormalizer.normalizeArtistKey(artistName)
                val existingArtist =
                    database.artistByName(artistName)
                        ?: allArtists.firstOrNull {
                            TrackMetadataNormalizer.normalizeArtistKey(it.name) == normalizedKey
                        }
                val artistId =
                    existingArtist?.id
                        ?: ArtistEntity.generateArtistId().also { newId ->
                            database.insert(
                                ArtistEntity(
                                    id = newId,
                                    name = artistName,
                                ),
                            )
                        }
                database.insert(
                    SongArtistMap(
                        songId = wire.songId,
                        artistId = artistId,
                        position = index,
                    ),
                )
            }
        }
    }
