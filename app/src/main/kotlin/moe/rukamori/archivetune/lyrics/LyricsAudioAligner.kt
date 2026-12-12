/*
 * ArchiveTune (2026)
 * © Rukamori — github.com/rukamori
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package moe.rukamori.archivetune.lyrics

import android.content.Context
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import androidx.annotation.Keep
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import moe.rukamori.archivetune.acoustics.AudioCoreBridge
import moe.rukamori.archivetune.connect.LiveLyricsTempoMode
import moe.rukamori.archivetune.connect.LiveLyricsTiming
import moe.rukamori.archivetune.connect.LocalLyricsControls
import moe.rukamori.archivetune.playback.PlayerConnection
import java.nio.ByteOrder
import java.util.Locale
import kotlin.math.min
import kotlin.math.roundToInt

/** Raw audio-to-lyrics alignment output returned by the native Rust aligner. */
data class LyricsAudioAlignment(
    val tempoRatio: Float,
    val offsetMs: Int,
    val confidence: Float,
)

/** Effective lyric timing resolved from Level 2 audio alignment or Level 1 fallback. */
data class ResolvedLyricsTiming(
    val tempoRatio: Float,
    val offsetMs: Int = 0,
    val confidence: Float = 0f,
    val isAudioAligned: Boolean = false,
)

internal data class AudioSourceRequest(
    val songId: String,
    val mediaUriString: String?,
)

internal class DecodedPcmAudio(
    val samples: FloatArray,
    val sampleRate: Int,
)

@Keep
internal object LyricsAudioAlignerNative {
    private val fallbackAvailable by lazy {
        runCatching { System.loadLibrary("archivetune_automix") }.isSuccess
    }

    fun alignLyricsToAudio(
        samples: FloatArray,
        sampleRate: Int,
        startTimesMs: LongArray,
        endTimesMs: LongArray,
        trackDurationMs: Long,
        initialTempoRatio: Double,
    ): LyricsAudioAlignment? {
        if (
            samples.isEmpty() ||
            sampleRate <= 0 ||
            startTimesMs.isEmpty() ||
            startTimesMs.size != endTimesMs.size
        ) {
            return null
        }
        val coreResult = AudioCoreBridge.alignLyrics(
            samples,
            sampleRate,
            startTimesMs,
            endTimesMs,
            trackDurationMs,
            initialTempoRatio,
        )
        if (coreResult != null && coreResult.tempoRatio.isFinite() && coreResult.confidence.isFinite()) {
            return LyricsAudioAlignment(
                tempoRatio = coreResult.tempoRatio.toFloat(),
                offsetMs = coreResult.offsetMs,
                confidence = coreResult.confidence.toFloat(),
            )
        }
        if (!fallbackAvailable) return null
        val raw =
            runCatching {
                nativeAlignLyricsToAudio(
                    samples = samples,
                    sampleRate = sampleRate,
                    startTimesMs = startTimesMs,
                    endTimesMs = endTimesMs,
                    trackDurationMs = trackDurationMs,
                    initialTempoRatio = initialTempoRatio,
                )
            }.getOrNull() ?: return null
        if (raw.size < 3) return null
        val tempoRatio = raw[0]
        val offsetRaw = raw[1]
        val confidence = raw[2]
        if (!tempoRatio.isFinite() || !offsetRaw.isFinite() || !confidence.isFinite()) return null
        return LyricsAudioAlignment(
            tempoRatio = tempoRatio,
            offsetMs = offsetRaw.roundToInt(),
            confidence = confidence,
        )
    }

    @JvmStatic
    private external fun nativeAlignLyricsToAudio(
        samples: FloatArray,
        sampleRate: Int,
        startTimesMs: LongArray,
        endTimesMs: LongArray,
        trackDurationMs: Long,
        initialTempoRatio: Double,
    ): FloatArray?
}

internal class LyricsAudioAlignEngine(
    private val confidenceThreshold: Float = DEFAULT_CONFIDENCE_THRESHOLD,
    private val maxCacheEntries: Int = DEFAULT_MAX_CACHE_ENTRIES,
    private val alignDispatcher: CoroutineDispatcher = Dispatchers.Default,
    private val decodeAudio: suspend (AudioSourceRequest) -> DecodedPcmAudio? = { null },
    private val alignNative: (DecodedPcmAudio, LongArray, LongArray, Long, Double) -> LyricsAudioAlignment? =
        { pcm, startTimesMs, endTimesMs, trackDurationMs, initialTempoRatio ->
            LyricsAudioAlignerNative.alignLyricsToAudio(
                samples = pcm.samples,
                sampleRate = pcm.sampleRate,
                startTimesMs = startTimesMs,
                endTimesMs = endTimesMs,
                trackDurationMs = trackDurationMs,
                initialTempoRatio = initialTempoRatio,
            )
        },
) {
    private data class CacheKey(
        val songId: String,
        val lyricsHash: Long,
    )

    private sealed interface CachedOutcome {
        data class Accepted(
            val alignment: LyricsAudioAlignment,
        ) : CachedOutcome

        data object RejectedLowConfidence : CachedOutcome
    }

    private val cacheLock = Any()
    private val cache =
        object : LinkedHashMap<CacheKey, CachedOutcome>(maxCacheEntries, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<CacheKey, CachedOutcome>?): Boolean =
                size > maxCacheEntries
        }

    private fun isAutoAlignEffective(
        audioAlignEnabled: Boolean,
        lyricsSource: String?,
        providerName: String?,
    ): Boolean =
        audioAlignEnabled &&
            !LyricsTempoScaler.isNativeAudioSyncedLyrics(
                lyricsSource = lyricsSource,
                providerName = providerName,
            )

    fun peekCachedTiming(
        songId: String?,
        entries: List<LyricsEntry>,
        level1TempoRatio: Float,
        audioAlignEnabled: Boolean,
        manualTempoOverride: Float?,
        lyricsSource: String? = null,
        providerName: String? = null,
    ): ResolvedLyricsTiming? {
        if (
            !isAutoAlignEffective(audioAlignEnabled, lyricsSource, providerName) ||
            manualTempoOverride != null ||
            songId.isNullOrBlank() ||
            entries.isEmpty()
        ) {
            return null
        }
        val key = CacheKey(songId = songId, lyricsHash = computeLyricsHash(entries))
        val cached = synchronized(cacheLock) { cache[key] } ?: return null
        return when (cached) {
            is CachedOutcome.Accepted ->
                ResolvedLyricsTiming(
                    tempoRatio = cached.alignment.tempoRatio,
                    offsetMs = cached.alignment.offsetMs,
                    confidence = cached.alignment.confidence,
                    isAudioAligned = true,
                )
            CachedOutcome.RejectedLowConfidence ->
                ResolvedLyricsTiming(
                    tempoRatio = level1TempoRatio,
                    offsetMs = 0,
                    confidence = 0f,
                    isAudioAligned = false,
                )
        }
    }

    suspend fun resolveTiming(
        songId: String?,
        entries: List<LyricsEntry>,
        songDurationMs: Long,
        level1TempoRatio: Float,
        audioAlignEnabled: Boolean,
        manualTempoOverride: Float?,
        mediaUriString: String?,
        lyricsSource: String? = null,
        providerName: String? = null,
        decodeOverride: (suspend (AudioSourceRequest) -> DecodedPcmAudio?)? = null,
    ): ResolvedLyricsTiming {
        val fallback =
            ResolvedLyricsTiming(
                tempoRatio = level1TempoRatio,
                offsetMs = 0,
                confidence = 0f,
                isAudioAligned = false,
            )

        if (
            !isAutoAlignEffective(audioAlignEnabled, lyricsSource, providerName) ||
            manualTempoOverride != null ||
            songId.isNullOrBlank() ||
            songDurationMs <= 0L
        ) {
            return fallback
        }

        val intervals = buildLyricIntervals(entries) ?: return fallback
        val cacheKey = CacheKey(songId = songId, lyricsHash = computeLyricsHash(entries))

        synchronized(cacheLock) {
            when (val cached = cache[cacheKey]) {
                is CachedOutcome.Accepted -> {
                    return ResolvedLyricsTiming(
                        tempoRatio = cached.alignment.tempoRatio,
                        offsetMs = cached.alignment.offsetMs,
                        confidence = cached.alignment.confidence,
                        isAudioAligned = true,
                    )
                }
                CachedOutcome.RejectedLowConfidence -> return fallback
                null -> Unit
            }
        }

        currentCoroutineContext().ensureActive()
        val activeDecoder = decodeOverride ?: decodeAudio
        val pcm =
            try {
                activeDecoder(AudioSourceRequest(songId = songId, mediaUriString = mediaUriString))
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
                null
            } ?: return fallback

        if (pcm.samples.isEmpty() || pcm.sampleRate <= 0) {
            return fallback
        }

        currentCoroutineContext().ensureActive()
        val rawAlignment =
            withContext(alignDispatcher) {
                currentCoroutineContext().ensureActive()
                try {
                    alignNative(
                        pcm,
                        intervals.startTimesMs,
                        intervals.endTimesMs,
                        songDurationMs,
                        level1TempoRatio.toDouble(),
                    )
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Throwable) {
                    null
                }
            } ?: return fallback

        currentCoroutineContext().ensureActive()
        val sanitized = sanitizeAlignment(rawAlignment)
        if (sanitized == null || sanitized.confidence < confidenceThreshold) {
            synchronized(cacheLock) {
                cache[cacheKey] = CachedOutcome.RejectedLowConfidence
            }
            return fallback
        }

        synchronized(cacheLock) {
            cache[cacheKey] = CachedOutcome.Accepted(sanitized)
        }
        return ResolvedLyricsTiming(
            tempoRatio = sanitized.tempoRatio,
            offsetMs = sanitized.offsetMs,
            confidence = sanitized.confidence,
            isAudioAligned = true,
        )
    }

    private fun sanitizeAlignment(alignment: LyricsAudioAlignment): LyricsAudioAlignment? {
        val ratio = alignment.tempoRatio
        val confidence = alignment.confidence
        if (!ratio.isFinite() || !confidence.isFinite()) return null
        if (ratio !in LyricsTempoScaler.MIN_TEMPO_RATIO..LyricsTempoScaler.MAX_TEMPO_RATIO) return null
        return LyricsAudioAlignment(
            tempoRatio = ratio,
            offsetMs = alignment.offsetMs.coerceIn(-MAX_ABS_OFFSET_MS, MAX_ABS_OFFSET_MS),
            confidence = confidence.coerceIn(0f, 1f),
        )
    }

    internal data class LyricIntervals(
        val startTimesMs: LongArray,
        val endTimesMs: LongArray,
    )

    companion object {
        const val DEFAULT_CONFIDENCE_THRESHOLD = 0.35f
        const val DEFAULT_MAX_CACHE_ENTRIES = 32
        private const val MIN_ALIGN_INTERVALS = 2
        private const val DEFAULT_LAST_LINE_DURATION_MS = 4_000L
        private const val MAX_INFERRED_LINE_DURATION_MS = 10_000L
        private const val MAX_ABS_OFFSET_MS = 15_000

        internal fun buildLyricIntervals(entries: List<LyricsEntry>): LyricIntervals? {
            val validEntries = entries.filter { it.time >= 0L && it.text.isNotBlank() }
            if (validEntries.size < MIN_ALIGN_INTERVALS) return null

            val starts = LongArray(validEntries.size)
            val ends = LongArray(validEntries.size)
            for (i in validEntries.indices) {
                val entry = validEntries[i]
                val next = validEntries.getOrNull(i + 1)
                val startMs = entry.time
                val endMs =
                    when {
                        entry.durationMs > 0L -> startMs + entry.durationMs
                        next != null && next.time > startMs ->
                            minOf(next.time, startMs + MAX_INFERRED_LINE_DURATION_MS)
                        else -> startMs + DEFAULT_LAST_LINE_DURATION_MS
                    }
                starts[i] = startMs
                ends[i] = endMs.coerceAtLeast(startMs + 100L)
            }
            return LyricIntervals(starts, ends)
        }

        internal fun computeLyricsHash(entries: List<LyricsEntry>): Long {
            var hash = -0x340d631b7bdddcdbL // FNV-1a 64-bit offset basis
            val prime = 0x100000001b3L
            for (entry in entries) {
                if (entry.time < 0L || entry.text.isBlank()) continue
                hash = (hash xor entry.time) * prime
                hash = (hash xor entry.durationMs) * prime
                val text = entry.text
                for (i in text.indices) {
                    hash = (hash xor text[i].code.toLong()) * prime
                }
                hash = (hash xor 0xffL) * prime
            }
            return hash
        }
    }
}

object LyricsAudioAligner {
    private const val ANALYSIS_SAMPLE_RATE = 11_025
    private const val MAX_DECODE_SECONDS = 480
    private const val MAX_DECODE_SAMPLES = ANALYSIS_SAMPLE_RATE * MAX_DECODE_SECONDS
    private const val MAX_IDLE_SPINS = 200

    private val sharedEngine = LyricsAudioAlignEngine()

    internal fun peekCachedTiming(
        songId: String?,
        entries: List<LyricsEntry>,
        level1TempoRatio: Float,
        audioAlignEnabled: Boolean,
        manualTempoOverride: Float?,
        lyricsSource: String? = null,
        providerName: String? = null,
    ): ResolvedLyricsTiming? =
        sharedEngine.peekCachedTiming(
            songId = songId,
            entries = entries,
            level1TempoRatio = level1TempoRatio,
            audioAlignEnabled = audioAlignEnabled,
            manualTempoOverride = manualTempoOverride,
            lyricsSource = lyricsSource,
            providerName = providerName,
        )

    suspend fun alignIfEnabled(
        context: Context,
        songId: String?,
        entries: List<LyricsEntry>,
        songDurationMs: Long,
        level1TempoRatio: Float,
        audioAlignEnabled: Boolean,
        manualTempoOverride: Float?,
        mediaUriString: String?,
        resolveStreamUrl: suspend (String) -> String?,
        lyricsSource: String? = null,
        providerName: String? = null,
    ): ResolvedLyricsTiming {
        val fallback = ResolvedLyricsTiming(tempoRatio = level1TempoRatio)
        if (
            !audioAlignEnabled ||
            LyricsTempoScaler.isNativeAudioSyncedLyrics(lyricsSource, providerName) ||
            manualTempoOverride != null ||
            songId.isNullOrBlank() ||
            songDurationMs <= 0L
        ) {
            return fallback
        }

        val appContext = context.applicationContext
        return sharedEngine.resolveTiming(
            songId = songId,
            entries = entries,
            songDurationMs = songDurationMs,
            level1TempoRatio = level1TempoRatio,
            audioAlignEnabled = audioAlignEnabled,
            manualTempoOverride = manualTempoOverride,
            mediaUriString = mediaUriString,
            lyricsSource = lyricsSource,
            providerName = providerName,
            decodeOverride = { req ->
                decodeMonoPcm(
                    appContext = appContext,
                    songId = req.songId,
                    mediaUriString = req.mediaUriString,
                    resolveStreamUrl = resolveStreamUrl,
                )
            },
        )
    }

    private suspend fun decodeMonoPcm(
        appContext: Context,
        songId: String,
        mediaUriString: String?,
        resolveStreamUrl: suspend (String) -> String?,
    ): DecodedPcmAudio? =
        withContext(Dispatchers.IO) {
            var extractor: MediaExtractor? = null
            var codec: MediaCodec? = null
            try {
                currentCoroutineContext().ensureActive()
                extractor = MediaExtractor()
                if (!openDataSource(appContext, songId, mediaUriString, extractor, resolveStreamUrl)) {
                    return@withContext null
                }
                currentCoroutineContext().ensureActive()

                val trackIndex = selectAudioTrack(extractor) ?: return@withContext null
                extractor.selectTrack(trackIndex)
                val format = extractor.getTrackFormat(trackIndex)
                val mime = format.getString(MediaFormat.KEY_MIME) ?: return@withContext null
                var sourceRate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE).coerceAtLeast(1)
                var sourceChannels = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT).coerceAtLeast(1)

                codec = MediaCodec.createDecoderByType(mime)
                codec.configure(format, null, null, 0)
                codec.start()

                val outputSamples = FloatArrayList(initialCapacity = 65_536)
                var resamplePos = 0.0
                var lastSample = 0f

                val bufferInfo = MediaCodec.BufferInfo()
                val shortChunk = ShortArray(4096)
                var inputDone = false
                var outputDone = false
                var idleSpins = 0

                while (!outputDone && outputSamples.size < MAX_DECODE_SAMPLES) {
                    currentCoroutineContext().ensureActive()

                    if (!inputDone) {
                        val inIndex = codec.dequeueInputBuffer(10_000)
                        if (inIndex >= 0) {
                            val inBuffer = codec.getInputBuffer(inIndex)!!
                            val size = extractor.readSampleData(inBuffer, 0)
                            if (size < 0) {
                                codec.queueInputBuffer(inIndex, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                                inputDone = true
                            } else {
                                val sampleTimeUs = extractor.sampleTime.coerceAtLeast(0L)
                                codec.queueInputBuffer(inIndex, 0, size, sampleTimeUs, 0)
                                extractor.advance()
                            }
                        }
                    }

                    val outIndex = codec.dequeueOutputBuffer(bufferInfo, 10_000)
                    when {
                        outIndex >= 0 -> {
                            idleSpins = 0
                            val outBuffer = codec.getOutputBuffer(outIndex)
                            if (outBuffer != null && bufferInfo.size > 0) {
                                outBuffer.position(bufferInfo.offset)
                                outBuffer.limit(bufferInfo.offset + bufferInfo.size)
                                val shortOut = outBuffer.order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
                                while (shortOut.remaining() >= sourceChannels && outputSamples.size < MAX_DECODE_SAMPLES) {
                                    val readable =
                                        min(
                                            shortOut.remaining() / sourceChannels,
                                            shortChunk.size / sourceChannels,
                                        )
                                    if (readable <= 0) break
                                    shortOut.get(shortChunk, 0, readable * sourceChannels)
                                    var frame = 0
                                    while (frame < readable && outputSamples.size < MAX_DECODE_SAMPLES) {
                                        var monoSum = 0
                                        val base = frame * sourceChannels
                                        for (ch in 0 until sourceChannels) {
                                            monoSum += shortChunk[base + ch]
                                        }
                                        val mono = monoSum.toFloat() / (32_768f * sourceChannels)
                                        val step = sourceRate.toDouble() / ANALYSIS_SAMPLE_RATE
                                        while (resamplePos <= 0.0 && outputSamples.size < MAX_DECODE_SAMPLES) {
                                            outputSamples.add(lastSample)
                                            resamplePos += step
                                        }
                                        resamplePos -= 1.0
                                        lastSample = mono
                                        frame++
                                    }
                                }
                            }
                            codec.releaseOutputBuffer(outIndex, false)
                            if (bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) {
                                outputDone = true
                            }
                        }

                        outIndex == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                            idleSpins = 0
                            val outFormat = codec.outputFormat
                            if (outFormat.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                                sourceRate = outFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE).coerceAtLeast(1)
                            }
                            if (outFormat.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                                sourceChannels = outFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT).coerceAtLeast(1)
                            }
                        }

                        outIndex == MediaCodec.INFO_TRY_AGAIN_LATER -> {
                            idleSpins++
                            if (inputDone && idleSpins >= MAX_IDLE_SPINS) {
                                outputDone = true
                            }
                        }
                    }
                }

                if (outputSamples.size == 0) null else DecodedPcmAudio(outputSamples.toFloatArray(), ANALYSIS_SAMPLE_RATE)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
                null
            } finally {
                runCatching { codec?.stop() }
                runCatching { codec?.release() }
                runCatching { extractor?.release() }
            }
        }

    private suspend fun openDataSource(
        appContext: Context,
        songId: String,
        mediaUriString: String?,
        extractor: MediaExtractor,
        resolveStreamUrl: suspend (String) -> String?,
    ): Boolean {
        val parsedUri = mediaUriString?.let { runCatching { Uri.parse(it) }.getOrNull() }
        val scheme = parsedUri?.scheme?.lowercase(Locale.US).orEmpty()
        if ((scheme == "file" || scheme == "content") && parsedUri != null) {
            if (runCatching { extractor.setDataSource(appContext, parsedUri, null) }.isSuccess) {
                return true
            }
        }
        currentCoroutineContext().ensureActive()
        val resolvedUrl =
            try {
                resolveStreamUrl(songId)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
                null
            }?.takeIf { it.isNotBlank() }
                ?: if (scheme == "http" || scheme == "https") mediaUriString else null

        if (resolvedUrl.isNullOrBlank()) return false
        currentCoroutineContext().ensureActive()
        return runCatching { extractor.setDataSource(resolvedUrl) }.isSuccess
    }

    private fun selectAudioTrack(extractor: MediaExtractor): Int? {
        for (i in 0 until extractor.trackCount) {
            val mime = extractor.getTrackFormat(i).getString(MediaFormat.KEY_MIME) ?: continue
            if (mime.startsWith("audio/")) return i
        }
        return null
    }

    private class FloatArrayList(initialCapacity: Int) {
        private var data = FloatArray(initialCapacity.coerceAtLeast(16))
        var size: Int = 0
            private set

        fun add(value: Float) {
            if (size == data.size) {
                data = data.copyOf(data.size * 2)
            }
            data[size++] = value
        }

        fun toFloatArray(): FloatArray = data.copyOf(size)
    }
}

/**
 * Resolves automatic timing while the caller's Lyrics composable is visible.
 */
@Composable
fun rememberAudioAlignedLyricsTiming(
    songId: String?,
    entries: List<LyricsEntry>,
    songDurationMs: Long,
    songTitle: String?,
    manualTempoOverride: Float?,
    autoTempoEnabled: Boolean,
    lyricsSource: String?,
    lyricsProviderName: String?,
    playerConnection: PlayerConnection?,
    lyricsSyncOffset: Int,
): ResolvedLyricsTiming {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val lifecycleState by lifecycle.currentStateFlow.collectAsState()
    if (!lifecycleState.isAtLeast(Lifecycle.State.STARTED)) {
        return ResolvedLyricsTiming(tempoRatio = 1f)
    }

    val nativeAudioSynced =
        remember(lyricsSource, lyricsProviderName) {
            LyricsTempoScaler.isNativeAudioSyncedLyrics(
                lyricsSource = lyricsSource,
                providerName = lyricsProviderName,
            )
        }
    val audioAlignEnabled = autoTempoEnabled && !nativeAudioSynced
    val level1Ratio =
        remember(
            entries,
            songDurationMs,
            songTitle,
            manualTempoOverride,
            audioAlignEnabled,
            lyricsSource,
            lyricsProviderName,
        ) {
            LyricsTempoScaler.resolveTempoRatio(
                entries = entries,
                songDurationMs = songDurationMs,
                songTitle = songTitle,
                manualOverride = manualTempoOverride,
                autoTempoEnabled = audioAlignEnabled,
                lyricsSource = lyricsSource,
                providerName = lyricsProviderName,
            )
        }

    if (!audioAlignEnabled || manualTempoOverride != null) {
        return rememberConnectLyricsTiming(
            playerConnection,
            songId,
            ResolvedLyricsTiming(tempoRatio = level1Ratio),
            LocalLyricsControls(lyricsSyncOffset, manualTempoOverride, audioAlignEnabled),
        )
    }

    val cachedTiming =
        remember(
            songId,
            entries,
            level1Ratio,
            audioAlignEnabled,
            manualTempoOverride,
            lyricsSource,
            lyricsProviderName,
        ) {
            LyricsAudioAligner.peekCachedTiming(
                songId = songId,
                entries = entries,
                level1TempoRatio = level1Ratio,
                audioAlignEnabled = audioAlignEnabled,
                manualTempoOverride = manualTempoOverride,
                lyricsSource = lyricsSource,
                providerName = lyricsProviderName,
            )
        }

    var asyncTiming by
        remember(
            songId,
            entries,
            songDurationMs,
            level1Ratio,
            audioAlignEnabled,
            manualTempoOverride,
            lyricsSource,
            lyricsProviderName,
        ) {
            mutableStateOf(cachedTiming)
        }

    val context = LocalContext.current.applicationContext
    LaunchedEffect(
        lifecycle,
        songId,
        entries,
        songDurationMs,
        level1Ratio,
        playerConnection,
        lyricsSource,
        lyricsProviderName,
    ) {
        if (songId.isNullOrBlank() || entries.isEmpty() || songDurationMs <= 0L || cachedTiming != null) {
            return@LaunchedEffect
        }

        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            val currentItem = playerConnection?.player?.currentMediaItem
            val mediaUriString =
                currentItem
                    ?.takeIf { it.mediaId == songId || it.localConfiguration?.customCacheKey == songId }
                    ?.localConfiguration?.uri?.toString()
            val musicService = playerConnection?.service
            asyncTiming =
                LyricsAudioAligner.alignIfEnabled(
                    context = context,
                    songId = songId,
                    entries = entries,
                    songDurationMs = songDurationMs,
                    level1TempoRatio = level1Ratio,
                    audioAlignEnabled = audioAlignEnabled,
                    manualTempoOverride = null,
                    mediaUriString = mediaUriString,
                    resolveStreamUrl = { id -> musicService?.resolveStreamUrlForMediaId(id) },
                    lyricsSource = lyricsSource,
                    providerName = lyricsProviderName,
                )
        }
    }

    return rememberConnectLyricsTiming(
        playerConnection, songId, asyncTiming ?: ResolvedLyricsTiming(tempoRatio = level1Ratio),
        LocalLyricsControls(lyricsSyncOffset, manualTempoOverride, audioAlignEnabled),
    )
}

@Composable
private fun rememberConnectLyricsTiming(
    playerConnection: PlayerConnection?,
    songId: String?,
    local: ResolvedLyricsTiming,
    controls: LocalLyricsControls,
): ResolvedLyricsTiming {
    val manager = playerConnection?.connectManager ?: return local
    val active by manager.liveSyncActive.collectAsState()
    if (!active || songId.isNullOrEmpty()) return local
    val remote by manager.remoteLyrics.collectAsState()
    val peers by manager.peers.collectAsState()
    LaunchedEffect(manager, peers.activeDeviceId, songId, local, controls) {
        val mode = when {
            controls.manualTempo != null -> LiveLyricsTempoMode.MANUAL
            local.isAudioAligned -> LiveLyricsTempoMode.LEVEL2
            controls.automaticTempo -> LiveLyricsTempoMode.LEVEL1
            else -> LiveLyricsTempoMode.NONE
        }
        manager.publishLocalLyrics(
            LiveLyricsTiming(
                trackId = songId,
                // The wire shifts lyric timestamps. Android's offset control shifts the playback clock.
                offsetMs = local.offsetMs.toDouble() - controls.clockOffsetMs,
                tempoRatio = local.tempoRatio.toDouble(),
                tempoMode = mode,
            ),
            controls,
        )
    }
    val timing = remote?.takeIf { it.trackId == songId } ?: return local
    return ResolvedLyricsTiming(
        tempoRatio = timing.tempoRatio.toFloat(),
        offsetMs = timing.offsetMs.roundToInt() + controls.clockOffsetMs,
        isAudioAligned = timing.tempoMode == LiveLyricsTempoMode.LEVEL2,
    )
}
