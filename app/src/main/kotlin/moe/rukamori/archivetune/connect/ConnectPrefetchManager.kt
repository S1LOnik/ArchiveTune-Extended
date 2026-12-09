package moe.rukamori.archivetune.connect

import android.util.Log
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import moe.rukamori.archivetune.constants.AudioQuality
import moe.rukamori.archivetune.innertube.YouTube
import moe.rukamori.archivetune.models.MediaMetadata
import moe.rukamori.archivetune.playback.stream.AudioStreamRequest
import moe.rukamori.archivetune.playback.stream.ResolveAudioStreamUseCase
import moe.rukamori.archivetune.playback.stream.StreamPurpose

/**
 * Battery-friendly background pre-warmer for ArchiveTune Connect.
 *
 * When a remote peer (e.g. PC) is actively playing while the local phone player is paused/stopped,
 * this manager debounces track changes, resolves non-YouTube tracks (such as Spotify tracks) to
 * playable YouTube Music [MediaMetadata], and preloads stream metadata into [ResolveAudioStreamUseCase]
 * without downloading audio bytes or waking ExoPlayer.
 */
@Singleton
class ConnectPrefetchManager
    internal constructor(
        private val trackResolver: ConnectTrackResolver,
        private val preloadStream: suspend (String) -> Result<Unit>,
        private val nowMs: () -> Long,
        private val scope: CoroutineScope,
        private val debounceMs: Long = DEFAULT_DEBOUNCE_MS,
        private val cacheTtlMs: Long = DEFAULT_CACHE_TTL_MS,
        private val maxCacheEntries: Int = DEFAULT_MAX_CACHE_ENTRIES,
        private val isNetworkEligible: () -> Boolean = { true },
    ) {
        @Inject
        constructor(
            resolveAudioStream: ResolveAudioStreamUseCase,
        ) : this(
            trackResolver = ConnectTrackResolver(),
            preloadStream = { videoId ->
                runCatching {
                    resolveAudioStream.preload(
                        AudioStreamRequest(
                            mediaId = videoId,
                            quality = AudioQuality.AUTO,
                            networkMetered = false,
                            purpose = StreamPurpose.PLAYBACK,
                            authState = YouTube.currentPlaybackAuthState(),
                        ),
                    )
                    Unit
                }
            },
            nowMs = System::currentTimeMillis,
            scope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
        )

        data class PrefetchCacheEntry(
            val resolvedMetadata: MediaMetadata,
            val streamPrewarmed: Boolean,
            val cachedAtMs: Long,
        )

        private val cacheLock = Any()
        private val lruCache =
            object : LinkedHashMap<String, PrefetchCacheEntry>(maxCacheEntries, 0.75f, true) {
                override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, PrefetchCacheEntry>?): Boolean =
                    size > maxCacheEntries
            }

        private val stateLock = Any()
        private var prefetchJob: Job? = null
        private var activePrefetchKey: String? = null
        private var consecutiveFailures: Int = 0
        private var backoffUntilMs: Long = 0L

        /**
         * Updates prefetch state from Connect peer state & local player state.
         * Cancels stale in-flight work immediately when ineligible or when remote track changes.
         */
        fun onStateChanged(
            activePeer: PlaybackState?,
            connectionStatus: ConnectConnectionStatus,
            localIsPlaying: Boolean,
            showConnectInPlayer: Boolean,
        ) {
            val track = activePeer?.currentTrack
            val eligible =
                showConnectInPlayer &&
                    !localIsPlaying &&
                    connectionStatus == ConnectConnectionStatus.CONNECTED &&
                    activePeer != null &&
                    activePeer.isPlaying &&
                    track != null &&
                    isNetworkEligible()

            if (!eligible || track == null) {
                cancelActivePrefetch()
                return
            }

            val key = cacheKey(track)
            val freshEntry = getFreshEntry(key)
            if (freshEntry != null && freshEntry.streamPrewarmed) {
                cancelActivePrefetchIfDifferent(key)
                return
            }

            synchronized(stateLock) {
                if (activePrefetchKey == key && prefetchJob?.isActive == true) {
                    return
                }
                prefetchJob?.cancel()
                activePrefetchKey = key
                prefetchJob =
                    scope.launch {
                        try {
                            delay(debounceMs)
                            val now = nowMs()
                            val blockedUntil = synchronized(stateLock) { backoffUntilMs }
                            if (now < blockedUntil) {
                                return@launch
                            }

                            val existingMetadata = getFreshEntry(key)?.resolvedMetadata
                            val resolved = existingMetadata ?: trackResolver.resolveToMediaMetadata(track)
                            if (resolved == null || !ConnectTrackResolver.isValidYouTubeVideoId(resolved.id)) {
                                recordFailure(isRateLimited = false)
                                return@launch
                            }

                            val preloadResult = preloadStream(resolved.id)
                            if (preloadResult.isSuccess) {
                                resetBackoff()
                                putCacheEntry(
                                    key = key,
                                    entry =
                                        PrefetchCacheEntry(
                                            resolvedMetadata = resolved,
                                            streamPrewarmed = true,
                                            cachedAtMs = nowMs(),
                                        ),
                                )
                            } else {
                                val err = preloadResult.exceptionOrNull()
                                val rateLimited = err?.message?.contains("429") == true
                                recordFailure(isRateLimited = rateLimited)
                                // Still cache the resolved MediaMetadata so handoff skips search latency.
                                putCacheEntry(
                                    key = key,
                                    entry =
                                        PrefetchCacheEntry(
                                            resolvedMetadata = resolved,
                                            streamPrewarmed = false,
                                            cachedAtMs = nowMs(),
                                        ),
                                )
                                Log.w(TAG, "Stream pre-warm failed for ${resolved.id}", err)
                            }
                        } catch (ce: CancellationException) {
                            throw ce
                        } catch (t: Throwable) {
                            val rateLimited = t.message?.contains("429") == true
                            recordFailure(isRateLimited = rateLimited)
                            Log.w(TAG, "Prefetch failed for ${track.id}", t)
                        } finally {
                            synchronized(stateLock) {
                                if (activePrefetchKey == key) {
                                    activePrefetchKey = null
                                }
                            }
                        }
                    }
            }
        }

        /**
         * Resolves a remote [ConnectTrack] for immediate local playback.
         * Consumes pre-warmed cache entries first; falls back to live resolution when needed.
         * Returns `null` if a non-YouTube track (e.g. Spotify) cannot be resolved — never returns
         * a raw `spotify:track:...` ID.
         */
        suspend fun resolveTrackForPlayback(track: ConnectTrack): MediaMetadata? {
            val key = cacheKey(track)
            getFreshEntry(key)?.let { cached ->
                if (ConnectTrackResolver.isValidYouTubeVideoId(cached.resolvedMetadata.id)) {
                    return cached.resolvedMetadata
                }
            }

            if (ConnectTrackResolver.hasValidYouTubeId(track)) {
                return track.toMediaMetadata()
            }

            val resolved = trackResolver.resolveToMediaMetadata(track) ?: return null
            if (!ConnectTrackResolver.isValidYouTubeVideoId(resolved.id)) return null

            putCacheEntry(
                key = key,
                entry =
                    PrefetchCacheEntry(
                        resolvedMetadata = resolved,
                        streamPrewarmed = false,
                        cachedAtMs = nowMs(),
                    ),
            )
            return resolved
        }

        fun getCachedMetadata(track: ConnectTrack): MediaMetadata? = getFreshEntry(cacheKey(track))?.resolvedMetadata

        fun cacheSize(): Int = synchronized(cacheLock) { lruCache.size }

        fun clear() {
            cancelActivePrefetch()
            synchronized(cacheLock) {
                lruCache.clear()
            }
            resetBackoff()
        }

        fun cancelActivePrefetch() {
            synchronized(stateLock) {
                prefetchJob?.cancel()
                prefetchJob = null
                activePrefetchKey = null
            }
        }

        private fun cancelActivePrefetchIfDifferent(targetKey: String) {
            synchronized(stateLock) {
                if (activePrefetchKey != targetKey) {
                    prefetchJob?.cancel()
                    prefetchJob = null
                    activePrefetchKey = null
                }
            }
        }

        private fun getFreshEntry(key: String): PrefetchCacheEntry? {
            val now = nowMs()
            synchronized(cacheLock) {
                val entry = lruCache[key] ?: return null
                if (now - entry.cachedAtMs >= cacheTtlMs) {
                    lruCache.remove(key)
                    return null
                }
                return entry
            }
        }

        private fun putCacheEntry(
            key: String,
            entry: PrefetchCacheEntry,
        ) {
            synchronized(cacheLock) {
                lruCache[key] = entry
            }
        }

        private fun recordFailure(isRateLimited: Boolean) {
            val now = nowMs()
            synchronized(stateLock) {
                consecutiveFailures = (consecutiveFailures + 1).coerceAtMost(6)
                val baseMs = if (isRateLimited) RATE_LIMIT_BACKOFF_MS else ERROR_BASE_BACKOFF_MS
                val multiplier = 1L shl (consecutiveFailures - 1).coerceAtMost(4)
                val delayMs = (baseMs * multiplier).coerceAtMost(MAX_BACKOFF_MS)
                backoffUntilMs = now + delayMs
            }
        }

        private fun resetBackoff() {
            synchronized(stateLock) {
                consecutiveFailures = 0
                backoffUntilMs = 0L
            }
        }

        companion object {
            private const val TAG = "ConnectPrefetchManager"
            const val DEFAULT_DEBOUNCE_MS = 1200L
            const val DEFAULT_CACHE_TTL_MS = 15 * 60 * 1000L
            const val DEFAULT_MAX_CACHE_ENTRIES = 64
            private const val ERROR_BASE_BACKOFF_MS = 5_000L
            private const val RATE_LIMIT_BACKOFF_MS = 30_000L
            private const val MAX_BACKOFF_MS = 2 * 60_000L

            internal fun cacheKey(track: ConnectTrack): String =
                "${track.source.trim().lowercase(Locale.ROOT)}|${track.id.trim()}"
        }
    }
