package moe.rukamori.archivetune.stats

import kotlinx.serialization.Serializable
import moe.rukamori.archivetune.db.MusicDatabase
import moe.rukamori.archivetune.db.entities.*
import java.time.LocalDateTime

data class WrappedPlay(
    val songId: String,
    val title: String,
    val timestamp: LocalDateTime,
    val playTime: Long,
    val artist: String?,
)

internal data class Wrapped(
    val totalMs: Long,
    val hours: List<Long>,
    val weekdays: List<Long>,
    val months: List<Long>,
    val tracks: List<String>,
    val artists: List<String>,
)

internal fun aggregate(plays: List<WrappedPlay>): Wrapped {
    val hours = LongArray(24)
    val days = LongArray(7)
    val months = LongArray(12)
    val tracks = mutableMapOf<String, Long>()
    val titles = mutableMapOf<String, String>()
    val artists = mutableMapOf<String, Long>()
    // Playback stores LocalDateTime.now(). Keep its wall-clock fields intact.
    for ((id, title, time, ms, artist) in plays) {
        if (ms <= 0) continue
        hours[time.hour] += ms
        days[time.dayOfWeek.ordinal] += ms
        months[time.month.ordinal] += ms
        titles[id] = title
        tracks[id] = tracks.getOrDefault(id, 0L) + ms
        if (!artist.isNullOrBlank()) artists[artist] = artists.getOrDefault(artist, 0L) + ms
    }
    fun top(values: Map<String, Long>) = values.entries.sortedByDescending { it.value }.take(3).map { it.key }
    return Wrapped(hours.sum(), hours.toList(), days.toList(), months.toList(),
        top(tracks).map { titles.getValue(it) }, top(artists))
}

@Serializable
internal data class HistoryTrack(val title: String, val duration: Int, val artists: Map<String, String>)

@Serializable
internal data class HistoryPlay(
    val songId: String,
    val timestamp: String,
    val playTime: Long,
    val uuid: String?,
    val device: String?,
    val updatedAtMs: Long,
) {
    fun event(): Event {
        require(songId.isNotBlank() && playTime >= 0 && (uuid == null || uuid.isNotBlank()))
        return Event(songId = songId, timestamp = LocalDateTime.parse(timestamp), playTime = playTime,
            eventUuid = uuid, sourceDeviceId = device, updatedAtMs = updatedAtMs)
    }
}

@Serializable
internal data class HistoryBackup(val version: Int, val tracks: Map<String, HistoryTrack>, val plays: List<HistoryPlay>)

internal suspend fun MusicDatabase.backupHistory() = withTransaction {
    val events = historySnapshot()
    val tracks = events.map { it.songId }.distinct().associateWith { id ->
        val song = checkNotNull(getSongByIdBlocking(id))
        HistoryTrack(song.title, song.song.duration, song.artists.associate { it.id to it.name })
    }
    HistoryBackup(1, tracks, events.map {
        HistoryPlay(it.songId, it.timestamp.toString(), it.playTime, it.eventUuid, it.sourceDeviceId, it.updatedAtMs)
    })
}

internal suspend fun MusicDatabase.restoreHistory(backup: HistoryBackup): Int = withTransaction {
    require(backup.version == 1)
    // Legacy events have no UUID. Match their multiplicity so a second import is idempotent.
    val legacy = historySnapshot().groupingBy { Triple(it.songId, it.timestamp, it.playTime) }.eachCount().toMutableMap()
    val seen = mutableSetOf<String>()
    var added = 0
    for (play in backup.plays) {
        val event = play.event()
        val id = event.songId
        val time = event.timestamp
        val track = backup.tracks.getValue(id)
        if (event.eventUuid == null) {
            val key = Triple(id, time, event.playTime)
            val remaining = legacy[key] ?: 0
            if (remaining > 0) {
                legacy[key] = remaining - 1
                continue
            }
        } else if (eventByUuid(event.eventUuid) != null) continue
        if (seen.add(id) && insert(SongEntity(id, track.title, duration = track.duration, dateDownload = null)) > 0) {
            track.artists.entries.forEachIndexed { index, (artistId, name) ->
                require(artistId.isNotBlank())
                insertArtistEntity(ArtistEntity(artistId, name))
                insert(SongArtistMap(id, artistId, index))
            }
        }
        check(insert(event) > 0)
        incrementTotalPlayTime(id, event.playTime)
        insert(PlayCountEntity(id, time.year, time.monthValue, 0))
        incrementPlayCount(id, time.year, time.monthValue)
        added++
    }
    added
}
