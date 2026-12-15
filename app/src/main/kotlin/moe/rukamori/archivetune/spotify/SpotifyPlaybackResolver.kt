/*
 * ArchiveTune (2026)
 * © Rukamori — github.com/rukamori
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package moe.rukamori.archivetune.spotify

import androidx.media3.common.MediaItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import moe.rukamori.archivetune.deezer.DeezerAudioProvider
import moe.rukamori.archivetune.extensions.toMediaItem
import moe.rukamori.archivetune.innertube.YouTube
import moe.rukamori.archivetune.innertube.models.SongItem
import moe.rukamori.archivetune.metadata.AntiRemixSwapGuard
import moe.rukamori.archivetune.metadata.IsrcResolver
import moe.rukamori.archivetune.models.MediaMetadata
import moe.rukamori.archivetune.spotify.datasource.LibrespotDataSource
import moe.rukamori.archivetune.spotify.models.SpotifyTrack

object SpotifyPlaybackResolver {
    private val idPattern = Regex("[A-Za-z0-9]{22}")
    private val isrcCache = object : LinkedHashMap<String, Pair<String?, Long>>(128, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Pair<String?, Long>>?) = size > 128
    }

    fun spotifyTrackId(id: String?): String? {
        if (id.isNullOrBlank()) return null
        val canonical = LibrespotDataSource.parseCanonicalSpotifyUri(id) ?: return null
        return canonical.takeIf { it.startsWith("spotify:track:") }
            ?.removePrefix("spotify:track:")
            ?.takeIf(idPattern::matches)
    }

    /**
     * Extracts the canonical 22-character Spotify track ID when recognizable (including short
     * 2-part URIs such as `spotify:<id>`), falling back to stripping legacy prefixes/query params.
     */
    fun extractTrackIdOrRaw(id: String): String =
        spotifyTrackId(id)
            ?: id.trim()
                .removePrefix("spotify:track:")
                .removePrefix("spotify://track/")
                .removePrefix("spotify//track/")
                .removePrefix("spotify://")
                .removePrefix("spotify//")
                .removePrefix("spotify:")
                .substringBefore("?")
                .substringBefore("#")
                .trimEnd('/')

    suspend fun resolveToMediaItem(track: SpotifyTrack): MediaItem? = resolveToMetadata(track)?.toMediaItem()

    suspend fun resolveToMetadata(track: SpotifyTrack): MediaMetadata? {
        val id = track.id.takeIf(idPattern::matches) ?: spotifyTrackId(track.id)
            ?: track.uri?.let(::spotifyTrackId) ?: return null
        return MediaMetadata(
            id = "spotify:track:$id",
            title = track.name,
            artists = track.artists.map { MediaMetadata.Artist(id = it.id, name = it.name) },
            duration = if (track.durationMs > 0) track.durationMs / 1000 else -1,
            recordingDurationMs = track.durationMs.toLong().takeIf { it > 0 },
            thumbnailUrl = SpotifyMapper.getTrackThumbnail(track),
            album = track.album?.let { MediaMetadata.Album(id = it.id, title = it.name) },
            spotifyTrackId = id,
            isrc = AntiRemixSwapGuard.normalizeIsrc(track.externalIds?.isrc),
            explicit = track.explicit,
        )
    }

    suspend fun resolveIsrc(
        spotifyId: String?,
        suppliedIsrc: String?,
        recording: AntiRemixSwapGuard.Recording,
    ): String? {
        AntiRemixSwapGuard.normalizeIsrc(suppliedIsrc)?.let { return it }
        val id = spotifyId?.takeIf(idPattern::matches) ?: return null
        val cacheKey = "$id:${recording.title}:${recording.artist}:${recording.durationMs}"
        val now = System.currentTimeMillis()
        synchronized(isrcCache) {
            isrcCache[cacheKey]?.takeIf { now < it.second }?.let { return it.first }
        }
        val rest = withTimeoutOrNull(5_000) { Spotify.trackIsrc(id) }
        val isrc = AntiRemixSwapGuard.normalizeIsrc(rest) ?: withContext(Dispatchers.IO) {
            val linked = IsrcResolver.resolve("https://open.spotify.com/track/$id")
            linked?.isrc ?: linked?.deezerTrackId?.let { DeezerAudioProvider.isrcForLinkedTrack(it, recording) }
        }
        synchronized(isrcCache) { isrcCache[cacheKey] = isrc to (now + if (isrc == null) 60_000L else 86_400_000L) }
        return isrc
    }

    suspend fun findYouTubeMatch(title: String, artists: List<String>, durationMs: Long?): String? {
        if (title.isBlank() || durationMs == null || durationMs !in 1..Int.MAX_VALUE.toLong()) return null
        val recording = AntiRemixSwapGuard.Recording(title, artists.joinToString(" "), durationMs)
        val query = (listOf(title) + artists).joinToString(" ")
        val matching = SpotifyMapper.precompute(title, artists.joinToString(" "), durationMs.toInt())
        val result = YouTube.search(query, filter = YouTube.SearchFilter.FILTER_SONG).getOrNull() ?: return null
        return result.items.filterIsInstance<SongItem>()
            .filter { AntiRemixSwapGuard.canSwap(recording, AntiRemixSwapGuard.Recording(it.title, it.artists.joinToString(" ") { artist -> artist.name }, it.duration?.times(1000L))) }
            .map { candidate ->
                candidate.id to SpotifyMapper.matchScorePrecomputed(
                    matching, candidate.title, candidate.artists.joinToString(" ") { it.name }, candidate.duration,
                )
            }
            .maxByOrNull { it.second }?.takeIf { it.second >= 0.65 }?.first
    }

    fun clearCache() = synchronized(isrcCache) { isrcCache.clear() }
}
