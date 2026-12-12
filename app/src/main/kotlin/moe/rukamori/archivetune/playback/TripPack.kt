package moe.rukamori.archivetune.playback

import kotlinx.serialization.Serializable

@Serializable
data class TripTrack(val id: String, val quality: String, val durationMs: Long, val bytes: Long) {
    fun key(pinned: Boolean) = (if (pinned) "mix:" else "trip:") + "${quality.uppercase()}:$bytes:$id"
}

@Serializable
data class TripDecision(val track: TripTrack, val reason: String)

@Serializable
data class TripPack(
    val version: Int,
    val targetMinutes: Int,
    val byteCap: Long,
    val decisions: List<TripDecision>,
    val pinned: Boolean = false,
) {
    // Core already sorted the candidates. Recheck the envelope before touching storage.
    fun selected(quality: String): List<TripTrack> {
        require(version == 1 && targetMinutes >= 0 && byteCap >= 0 && decisions.size <= 2000)
        var remaining = byteCap
        var duration = 0L
        val ids = mutableSetOf<String>()
        return decisions.mapNotNull { (track, reason) ->
            if (reason !in setOf("reuse", "pending", "download")) return@mapNotNull null
            require(track.id.isNotBlank() && ids.add(track.id) && track.quality.equals(quality, true))
            require(track.id.matches(Regex("[A-Za-z0-9_.:-]{1,256}")) && !packKey(track.id))
            require(track.durationMs in 1..86_400_000L && duration < targetMinutes * 60_000L)
            require(track.bytes in 1..remaining)
            remaining -= track.bytes
            duration += track.durationMs
            track
        }
    }
}

internal fun packKey(key: String) = key.startsWith("trip:") || key.startsWith("mix:")
internal fun packSource(key: String) = if (packKey(key)) key.split(':', limit = 4).getOrElse(3) { key } else key
internal fun canQueuePack(bytes: Long, usable: Long, reserved: Long) =
    bytes > 0 && reserved >= 0 && reserved <= usable && bytes <= usable - reserved
