/*
 * ArchiveTune (2026)
 * © Rukamori — github.com/rukamori
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package moe.rukamori.archivetune.playback.preload

import androidx.media3.datasource.cache.Cache
import androidx.media3.datasource.cache.ContentMetadata
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import moe.rukamori.archivetune.di.DownloadCache
import moe.rukamori.archivetune.di.PlayerCache
import moe.rukamori.archivetune.playback.stream.AudioStreamRequest
import moe.rukamori.archivetune.playback.stream.ResolveAudioStreamUseCase
import moe.rukamori.archivetune.playback.stream.ResolvedAudioStream
import timber.log.Timber
import java.util.concurrent.atomic.AtomicReference
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class NextStreamPreloader
    @Inject
    constructor(
        private val resolveAudioStream: ResolveAudioStreamUseCase,
        @PlayerCache private val playerCache: Cache,
        @DownloadCache private val downloadCache: Cache,
    ) {
        private data class TargetBatch(val requests: List<AudioStreamRequest>)

        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        private val lock = Any()

        private var targetBatch: TargetBatch? = null
        private var job: Job? = null

        fun updateTarget(request: AudioStreamRequest) {
            updateTargets(listOf(request))
        }

        fun updateTargets(
            requests: List<AudioStreamRequest>,
            prefetchAudioBytes: (suspend (AudioStreamRequest, ResolvedAudioStream) -> Unit)? = null,
        ) {
            val normalized =
                requests
                    .distinctBy { it.mediaId }
                    .take(MAX_PRELOAD_TRACKS)
            if (normalized.isEmpty()) {
                cancel()
                return
            }

            val nextBatch = TargetBatch(normalized)
            lateinit var preloadFailure: AtomicReference<Throwable?>
            val jobToStart =
                synchronized(lock) {
                    if (targetBatch == nextBatch) return

                    val previousJob = job
                    preloadFailure = AtomicReference()
                    val nextJob =
                        scope.launch(start = CoroutineStart.LAZY) {
                            try {
                                for (request in nextBatch.requests) {
                                    preloadSingle(request, prefetchAudioBytes)
                                }
                            } catch (cancellation: CancellationException) {
                                throw cancellation
                            } catch (throwable: Throwable) {
                                Timber.tag(LOG_TAG).w(
                                    throwable,
                                    "Failed to preload resolved stream batch (%d tracks)",
                                    nextBatch.requests.size,
                                )
                                preloadFailure.set(throwable)
                            }
                        }

                    targetBatch = nextBatch
                    job = nextJob
                    previousJob?.cancel()
                    nextJob
                }

            jobToStart.invokeOnCompletion { cause ->
                complete(nextBatch, jobToStart, preloadFailure.get() ?: cause)
            }
            jobToStart.start()
        }

        fun cancel() {
            val jobToCancel =
                synchronized(lock) {
                    targetBatch = null
                    job.also { job = null }
                }
            jobToCancel?.cancel()
        }

        private suspend fun preloadSingle(
            request: AudioStreamRequest,
            prefetchAudioBytes: (suspend (AudioStreamRequest, ResolvedAudioStream) -> Unit)?,
        ) {
            val mediaId = request.mediaId
            if (mediaId.startsWith("spotify:") || mediaId.startsWith("spotify//") || mediaId.startsWith("soundcloud:")) return

            val cacheKey = request.mediaId
            if (playerCache.isFullyCached(cacheKey) || downloadCache.isFullyCached(cacheKey)) return

            val resolved =
                resolveAudioStream.peek(request)
                    ?: run {
                        resolveAudioStream.preload(request)
                        resolveAudioStream.peek(request)
                    }

            if (resolved != null && prefetchAudioBytes != null) {
                runCatching {
                    prefetchAudioBytes(request, resolved)
                }.onFailure { error ->
                    if (error is CancellationException) throw error
                    Timber.tag(LOG_TAG).w(error, "Failed to prefetch audio chunk for %s", mediaId)
                }
            }
        }

        private fun complete(
            completedBatch: TargetBatch,
            completedJob: Job,
            cause: Throwable?,
        ) {
            synchronized(lock) {
                if (targetBatch != completedBatch || job !== completedJob) return

                job = null
                if (cause != null && cause !is CancellationException) {
                    targetBatch = null
                }
            }
        }

        private fun Cache.isFullyCached(key: String): Boolean {
            val contentLength = getContentMetadata(key).get(ContentMetadata.KEY_CONTENT_LENGTH, -1L)
            return contentLength > 0L && isCached(key, 0L, contentLength)
        }

        private companion object {
            const val LOG_TAG = "NextStreamPreloader"
            const val MAX_PRELOAD_TRACKS = 2
        }
    }
