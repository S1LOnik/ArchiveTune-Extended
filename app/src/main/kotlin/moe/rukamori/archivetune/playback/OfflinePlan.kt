package moe.rukamori.archivetune.playback

internal data class CacheCandidate(
    val id: String,
    val seconds: Int,
    val bytes: Long,
    val liked: Boolean = false,
    val queueIndex: Int? = null,
    val recentIndex: Int? = null,
    val lastTouch: Long? = null,
    val protected: Boolean = false,
    val complete: Boolean = true,
) {
    val score = (if (liked) 400 else 0) +
        (queueIndex?.let { 300 - it.coerceIn(0, 99) } ?: 0) +
        (recentIndex?.let { 100 - it.coerceIn(0, 99) } ?: 0)
}

internal fun estimateAudioBytes(seconds: Int, codec: String, bitrate: Int = 0): Long {
    val rate = when {
        bitrate > 0 -> if (bitrate < 10_000) bitrate * 1000 else bitrate
        codec.contains("flac", true) -> 1_000_000
        codec.contains("opus", true) -> 160_000
        codec.contains("mp3", true) -> 320_000
        else -> 256_000 // AAC
    }
    return (seconds.coerceAtLeast(0).toLong() * rate + 7) / 8
}

internal data class OfflinePlan(
    val count: Int,
    val seconds: Long,
    val bytes: Long,
    val fetch: List<CacheCandidate>,
    val evict: List<String>,
)

// Reserve protected copies first. Keep existing spans before spending spare space on new tracks.
internal fun planOffline(tracks: List<CacheCandidate>, minutes: Int?, byteCap: Long?): OfflinePlan {
    val ordered = tracks.sortedWith(
        compareByDescending<CacheCandidate> { it.protected }
            .thenByDescending { it.lastTouch != null }
            .thenByDescending { it.score }
            .thenByDescending { it.lastTouch }
            .thenBy { it.id },
    ).distinctBy { it.id }
    val fetch = mutableListOf<CacheCandidate>()
    val evict = mutableListOf<String>()
    var used = 0L
    var reserved = 0L
    var covered = 0L
    var count = 0
    for (track in ordered) {
        val cached = track.lastTouch != null
        if (track.id.isBlank() || track.bytes <= 0 || (!cached && (track.protected || track.seconds <= 0))) continue
        val duration = track.seconds.coerceAtLeast(1)
        if (!track.protected && (track.bytes > (byteCap ?: Long.MAX_VALUE) - used ||
                duration > (minutes?.times(60L) ?: Long.MAX_VALUE) - reserved)
        ) {
            if (cached) evict += track.id
            continue
        }
        used += track.bytes
        reserved += duration
        if (track.complete) {
            covered += track.seconds.coerceAtLeast(0)
            count++
        }
        if (!cached) fetch += track
    }
    return OfflinePlan(count, covered, used, fetch, evict)
}
