package moe.rukamori.archivetune.playback

import androidx.datastore.preferences.core.intPreferencesKey
import androidx.media3.datasource.cache.ContentMetadata
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import moe.rukamori.archivetune.constants.AudioQuality
import moe.rukamori.archivetune.constants.MaxSongCacheSizeKey
import moe.rukamori.archivetune.db.entities.resolvedCodecLabel
import moe.rukamori.archivetune.extensions.metadata
import moe.rukamori.archivetune.utils.dataStore
import moe.rukamori.archivetune.utils.get
import moe.rukamori.archivetune.utils.isLocalMediaId

private val videoIdPattern = Regex("[A-Za-z0-9_-]{11}")
internal val CacheMinutesKey = intPreferencesKey("offlineCacheMinutes")

internal fun MusicService.cacheByteCap() =
    dataStore.get(MaxSongCacheSizeKey, 1024).takeIf { it >= 0 }?.times(1024L * 1024)

internal suspend fun MusicService.offlinePlan(includeNew: Boolean = true): OfflinePlan = withContext(Dispatchers.IO) {
    val minutes = dataStore.get(CacheMinutesKey, -1).takeIf { it >= 0 }
    val cap = cacheByteCap()
    val cached = playerCache.keys
    val downloads = downloadCache.keys
    val queue = withContext(Dispatchers.Main.immediate) {
        val start = (player.currentMediaItemIndex + 1).coerceAtLeast(0)
        (start until minOf(start + 100, player.mediaItemCount)).map {
            val item = player.getMediaItemAt(it)
            (item.localConfiguration?.customCacheKey ?: item.mediaId) to item.metadata?.duration
        }.distinctBy { it.first }
    }
    val upcoming = queue.toMap()
    val recent = database.recentCacheCandidates()
    val ids = if (includeNew) cached + upcoming.keys + recent + database.likedCacheCandidates() else cached
    val songs = ids.chunked(500).flatMap { database.getSongsByIds(it) }.associateBy { it.id }
    val candidates = ids.mapNotNull { id ->
        val song = songs[id]
        val format = song?.format
        val spans = if (id in cached) playerCache.getCachedSpans(id) else emptySet()
        val onDisk = spans.isNotEmpty()
        if (!onDisk && (id in downloads || id.isLocalMediaId() || song?.song?.isLocal == true ||
                !id.matches(videoIdPattern))
        ) return@mapNotNull null
        val actual = spans.sumOf { it.length }
        val rate = format?.bitrate?.takeIf { it > 0 } ?: when {
            format?.resolvedCodecLabel() != null -> 0
            cacheQuality == AudioQuality.LOW -> 64_000
            else -> 160_000
        }
        val codec = format?.resolvedCodecLabel() ?: "Opus"
        val duration = song?.song?.duration?.takeIf { it > 0 } ?: upcoming[id]?.takeIf { it > 0 }
            ?: if (onDisk) (actual / estimateAudioBytes(1, codec, rate)).toInt().coerceAtLeast(1) else 0
        val length = if (onDisk) ContentMetadata.getContentLength(playerCache.getContentMetadata(id)) else -1L
        val size = length.takeIf { it > 0 } ?: format?.contentLength?.takeIf { it > 0 }
        CacheCandidate(
            id, duration, if (onDisk) actual else size ?: estimateAudioBytes(duration, codec, rate),
            liked = song?.song?.liked == true,
            queueIndex = queue.indexOfFirst { it.first == id }.takeIf { it >= 0 },
            recentIndex = recent.indexOf(id).takeIf { it >= 0 },
            lastTouch = spans.maxOfOrNull { it.lastTouchTimestamp },
            protected = id in activeCacheKeys || id in downloads,
            complete = !onDisk || (size != null && playerCache.isCached(id, 0, size)),
        )
    }
    planOffline(candidates, minutes, cap)
}
