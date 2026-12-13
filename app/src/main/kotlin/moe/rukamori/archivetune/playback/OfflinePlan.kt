package moe.rukamori.archivetune.playback

import com.google.common.math.LongMath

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
    val limit = byteCap?.coerceAtLeast(0L) ?: Long.MAX_VALUE
    // Protection belongs to the ID, while the cached copy supplies its actual size.
    val protectedIds = tracks.filter { it.protected }.mapTo(hashSetOf()) { it.id }
    val ordered = tracks.sortedWith(
        compareByDescending<CacheCandidate> { it.id in protectedIds }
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
        val protected = track.id in protectedIds
        val cached = track.lastTouch != null
        if (track.id.isBlank() || track.bytes <= 0 || (!cached && (protected || track.seconds <= 0))) continue
        val duration = track.seconds.coerceAtLeast(1)
        if (!protected && (track.bytes > limit - used ||
                duration > (minutes?.times(60L) ?: Long.MAX_VALUE) - reserved)
        ) {
            if (cached) evict += track.id
            continue
        }
        used = LongMath.saturatedAdd(used, track.bytes)
        reserved += duration
        if (track.complete) {
            covered += track.seconds.coerceAtLeast(0)
            count++
        }
        if (!cached) fetch += track
    }
    return OfflinePlan(count, covered, used, fetch, evict)
}
