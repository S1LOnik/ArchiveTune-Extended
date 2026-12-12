/*
 * ArchiveTune (2026)
 * © Rukamori — github.com/rukamori
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package moe.rukamori.archivetune.playback.automix

import android.content.Context
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import android.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

class AutoMixAnalyzer(
    context: Context,
    private val resolveStreamUrl: suspend (mediaId: String) -> String?,
    private val restorePreAnalysis: suspend (String) -> AutoMixAnalysis? = { null },
) : AutoCloseable {
    private val appContext = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val json = Json { ignoreUnknownKeys = true }

    private val analyses = ConcurrentHashMap<String, AutoMixAnalysis>()
    private val failed = ConcurrentHashMap.newKeySet<String>()
    private val inFlight = ConcurrentHashMap.newKeySet<String>()
    private val _analysisUpdates = MutableSharedFlow<String>(extraBufferCapacity = 64)
    val analysisUpdates: SharedFlow<String> = _analysisUpdates.asSharedFlow()
    private val persistenceMutex = Mutex()
    private val storeDir = File(appContext.filesDir, "automix_analysis")

    @Volatile
    var performanceMode: AutoMixPerformanceMode = AutoMixPerformanceMode.BALANCED

    fun request(
        trackId: String,
        uri: Uri,
        durationMs: Long,
    ) {
        if (durationMs <= 0L || trackId.isBlank()) return
        if (analyses.containsKey(trackId) || failed.contains(trackId)) return
        if (!inFlight.add(trackId)) return
        scope.launch {
            try {
                val analysis = analyze(trackId, uri, durationMs)
                if (analysis.isUsable) {
                    analyses[trackId] = analysis
                    persist(trackId, analysis)
                    Log.i(TAG, "analysed $trackId bpm=%.1f conf=%.2f".format(analysis.bpm, analysis.beatConfidence))
                } else {
                    failed.add(trackId)
                }
            } catch (t: Throwable) {
                if (t is kotlinx.coroutines.CancellationException) throw t
                failed.add(trackId)
                Log.w(TAG, "analysis failed for $trackId: ${t.message}")
            } finally {
                inFlight.remove(trackId)
                _analysisUpdates.tryEmit(trackId)
            }
        }
    }

    fun analysisFor(trackId: String): AutoMixAnalysis? = analyses[trackId]

    fun isAnalysed(trackId: String): Boolean = analyses.containsKey(trackId)

    fun isAnalysing(trackId: String): Boolean = inFlight.contains(trackId)

    fun stateFor(trackId: String?): AutoMixAnalysisState =
        when {
            trackId.isNullOrBlank() -> AutoMixAnalysisState.WAITING
            analyses.containsKey(trackId) -> AutoMixAnalysisState.ANALYSED
            failed.contains(trackId) -> AutoMixAnalysisState.FAILED
            inFlight.contains(trackId) -> AutoMixAnalysisState.ANALYSING
            else -> AutoMixAnalysisState.WAITING
        }

    fun reset(trackId: String) {
        failed.remove(trackId)
    }

    override fun close() {
        scope.cancel()
    }

    private suspend fun analyze(
        trackId: String,
        uri: Uri,
        durationMs: Long,
    ): AutoMixAnalysis {
        restorePreAnalysis(trackId)?.let { return it }
        restore(trackId)?.let { return it }
        return withContext(Dispatchers.Default) {
            val coroutine = currentCoroutineContext()
            val decoded = decodeAndExtract(trackId, uri, durationMs, allowRemote = true) { coroutine.ensureActive() }
                ?: return@withContext AutoMixAnalysis.unusable(durationMs)
            try {
                buildAnalysis(decoded, durationMs)
            } finally {
                decoded.release()
            }
        }
    }

    internal suspend fun analyzeLocal(trackId: String, file: File, durationMs: Long): AutoMixAnalysis? {
        val coroutine = currentCoroutineContext()
        val thread = android.os.Process.myTid()
        val priority = android.os.Process.getThreadPriority(thread)
        android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_BACKGROUND)
        try {
            val features = decodeAndExtract(trackId, Uri.fromFile(file), durationMs, allowRemote = false) {
                coroutine.ensureActive()
            } ?: return null
            return try {
                coroutine.ensureActive()
                buildAnalysis(features, durationMs).takeIf { it.isUsable }
            } finally {
                features.release()
            }
        } finally {
            android.os.Process.setThreadPriority(thread, priority)
        }
    }

    private class DecodedFeatures(
        val sampleRate: Int,
        val fftHop: Int,
        val flux: ArrayList<Float>,
        val energyCurve: ArrayList<Float>,
        val vocalCurve: ArrayList<Float>,
        val introKey: AutoMixKey?,
        val outroKey: AutoMixKey?,
        val outroAnalyzed: Boolean,
    ) {
        fun release() {}
    }

    private fun decodeAndExtract(
        trackId: String,
        uri: Uri,
        durationMs: Long,
        allowRemote: Boolean,
        checkCancelled: () -> Unit,
    ): DecodedFeatures? {
        val analysisRate = when (performanceMode) {
            AutoMixPerformanceMode.EFFICIENT -> 11_025
            else -> 22_050
        }
        val fftSize = when (performanceMode) {
            AutoMixPerformanceMode.EFFICIENT -> 512
            else -> 1024
        }
        val fftHop = fftSize / 2

        var extractor: MediaExtractor? = null
        var codec: MediaCodec? = null
        var spectrum: AutoMixSpectrum? = null
        var chroma: AutoMixChroma? = null
        try {
            extractor = MediaExtractor()
            val openedSource = openDataSource(trackId, uri, extractor, allowRemote) ?: return null
            val trackIndex = selectAudioTrack(extractor) ?: return null
            extractor.selectTrack(trackIndex)
            val format = extractor.getTrackFormat(trackIndex)
            val mime = format.getString(MediaFormat.KEY_MIME) ?: return null
            val sourceRate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            val sourceChannels = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT).coerceAtLeast(1)

            codec = MediaCodec.createDecoderByType(mime)
            codec.configure(format, null, null, 0)
            codec.start()

            val fft = AutoMixSpectrum(fftSize).also { spectrum = it }
            val keyAnalyzer = AutoMixChroma(analysisRate).also { chroma = it }
            val window = hannWindow(fftSize)
            val real = FloatArray(fftSize)
            val mag = FloatArray(fftSize / 2)
            val prevMag = FloatArray(fftSize / 2)
            val samples = FloatArray(fftSize)
            var windowFill = 0

            val flux = ArrayList<Float>(8192)
            val energyCurve = ArrayList<Float>(2048)
            val vocalCurve = ArrayList<Float>(2048)

            var resamplePos = 0.0
            var lastSample = 0f

            val curveWindowSamples =
                (analysisRate * AUTO_MIX_CURVE_STEP_MS / 1000L).toInt().coerceAtLeast(1)
            var curveSamples = 0
            var squareSum = 0.0
            var bandSum = 0.0
            var totalSum = 0.0
            val vocalLowBin = max(1, (300.0 * fftSize / analysisRate).toInt())
            val vocalHighBin = min(fftSize / 2 - 1, (3400.0 * fftSize / analysisRate).toInt())

            val windowedRemoteDecode = openedSource == SourceKind.REMOTE && durationMs > STREAM_FAST_WINDOW_MIN_MS
            val headLimitUs = STREAM_HEAD_US
            val tailTargetUs = ((durationMs - STREAM_TAIL_MS).coerceAtLeast(STREAM_HEAD_MS + 5_000L)) * 1_000L
            var decodingTail = false
            var recordFlux = true

            val bufferInfo = MediaCodec.BufferInfo()
            val chunk = ShortArray(4096)
            var inputDone = false
            var outputDone = false
            var idleSpins = 0

            fun resetDspWindowState() {
                windowFill = 0
                resamplePos = 0.0
                lastSample = 0f
                curveSamples = 0
                squareSum = 0.0
                bandSum = 0.0
                totalSum = 0.0
                java.util.Arrays.fill(prevMag, 0f)
                java.util.Arrays.fill(real, 0f)
                java.util.Arrays.fill(samples, 0f)
                keyAnalyzer.reset()
            }

            fun transitionToTailOrFinish(): Boolean {
                if (!windowedRemoteDecode || decodingTail) {
                    return false
                }
                decodingTail = true
                recordFlux = false
                extractor.seekTo(tailTargetUs, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
                val seekedUs = extractor.sampleTime
                if (seekedUs <= headLimitUs) {
                    return false
                }
                codec.flush()
                resetDspWindowState()
                val seekedMs = seekedUs / 1_000L
                val targetIndex = (seekedMs / AUTO_MIX_CURVE_STEP_MS).toInt()
                val bridgeEnergy = (energyCurve.lastOrNull() ?: 0.25f).coerceAtLeast(0.2f)
                val bridgeVocal = (vocalCurve.lastOrNull() ?: 0.2f).coerceAtMost(0.35f)
                while (energyCurve.size < targetIndex) {
                    energyCurve.add(bridgeEnergy)
                    vocalCurve.add(bridgeVocal)
                }
                inputDone = false
                outputDone = false
                idleSpins = 0
                return true
            }

            fun pushSample(mono: Float) {
                while (resamplePos <= 0.0) {
                    val out = lastSample + (mono - lastSample) * (1.0 + resamplePos).coerceIn(0.0, 1.0).toFloat()

                    val timelineMs = energyCurve.size * AUTO_MIX_CURVE_STEP_MS
                    if (timelineMs < STREAM_HEAD_MS || timelineMs >= durationMs - STREAM_TAIL_MS) {
                        keyAnalyzer.push(out, timelineMs < STREAM_HEAD_MS, timelineMs >= durationMs - STREAM_TAIL_MS)
                    }
                    samples[windowFill++] = out
                    if (windowFill == fftSize) {
                        for (i in real.indices) real[i] = samples[i] * window[i]
                        fft.magnitudeSpectrum(real, mag)
                        var fluxSum = 0f
                        var band = 0f
                        var total = 0f
                        for (bin in 0 until fftSize / 2) {
                            val m = mag[bin]
                            val d = m - prevMag[bin]
                            if (d > 0f) fluxSum += d
                            total += m
                            if (bin in vocalLowBin..vocalHighBin) band += m
                        }
                        System.arraycopy(mag, 0, prevMag, 0, mag.size)
                        if (recordFlux && timelineMs < STREAM_HEAD_MS) {
                            flux.add(if (flux.isEmpty()) 0f else fluxSum)
                        }
                        bandSum += band
                        totalSum += total
                        System.arraycopy(samples, fftHop, samples, 0, fftHop)
                        windowFill = fftHop
                    }

                    squareSum += out.toDouble() * out
                    curveSamples++
                    if (curveSamples >= curveWindowSamples) {
                        energyCurve.add(kotlin.math.sqrt(squareSum / curveSamples).toFloat())
                        val ratio = if (totalSum > 1e-6) (bandSum / totalSum).toFloat() else 0f
                        vocalCurve.add(ratio)
                        squareSum = 0.0
                        bandSum = 0.0
                        totalSum = 0.0
                        curveSamples = 0
                    }
                    resamplePos += sourceRate.toDouble() / analysisRate
                }
                resamplePos -= 1.0
                lastSample = mono
            }

            while (!outputDone && scope.isActive) {
                checkCancelled()
                if (!inputDone) {
                    val sampleTimeUs = extractor.sampleTime
                    if (windowedRemoteDecode && !decodingTail && sampleTimeUs >= headLimitUs) {
                        val index = codec.dequeueInputBuffer(10_000)
                        if (index >= 0) {
                            codec.queueInputBuffer(index, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputDone = true
                        }
                    } else {
                        val index = codec.dequeueInputBuffer(10_000)
                        if (index >= 0) {
                            val buffer = codec.getInputBuffer(index)!!
                            val size = extractor.readSampleData(buffer, 0)
                            if (size < 0) {
                                codec.queueInputBuffer(index, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                                inputDone = true
                            } else {
                                codec.queueInputBuffer(index, 0, size, sampleTimeUs.coerceAtLeast(0L), 0)
                                extractor.advance()
                            }
                        }
                    }
                }

                val outIndex = codec.dequeueOutputBuffer(bufferInfo, 10_000)
                when {
                    outIndex >= 0 -> {
                        val shortOut = codec.getOutputBuffer(outIndex)
                            ?.order(java.nio.ByteOrder.LITTLE_ENDIAN)?.asShortBuffer()
                        idleSpins = 0
                        while (shortOut != null && shortOut.remaining() >= sourceChannels) {
                            val readable = min(
                                shortOut.remaining() / sourceChannels,
                                chunk.size / sourceChannels,
                            )
                            shortOut.get(chunk, 0, readable * sourceChannels)
                            var f = 0
                            while (f < readable) {
                                if (f % 2048 == 0) checkCancelled()
                                var mono = 0
                                for (c in 0 until sourceChannels) {
                                    mono += chunk[f * sourceChannels + c]
                                }
                                pushSample(mono.toFloat() / (32768f * sourceChannels))
                                f++
                            }
                        }
                        codec.releaseOutputBuffer(outIndex, false)
                        if (bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) {
                            if (!transitionToTailOrFinish()) {
                                outputDone = true
                            }
                        }
                    }

                    outIndex == MediaCodec.INFO_TRY_AGAIN_LATER -> {
                        if (inputDone && ++idleSpins > 50) {
                            if (!transitionToTailOrFinish()) {
                                outputDone = true
                            }
                        }
                    }
                }
            }

            if (flux.isEmpty() || energyCurve.isEmpty()) return null
            return DecodedFeatures(
                sampleRate = analysisRate,
                fftHop = fftHop,
                flux = flux,
                energyCurve = energyCurve,
                vocalCurve = vocalCurve,
                introKey = keyAnalyzer.introKey(),
                outroKey = keyAnalyzer.outroKey(),
                outroAnalyzed = energyCurve.size * AUTO_MIX_CURVE_STEP_MS >= durationMs - 1_000L,
            )
        } catch (t: Throwable) {
            if (t is CancellationException) throw t
            Log.w(TAG, "decode failed: ${t.message}")
            return null
        } finally {
            spectrum?.close()
            chroma?.close()
            runCatching { codec?.stop() }
            runCatching { codec?.release() }
            runCatching { extractor?.release() }
        }
    }

    private fun buildAnalysis(
        features: DecodedFeatures,
        durationMs: Long,
    ): AutoMixAnalysis {
        val fluxRate = features.sampleRate.toDouble() / features.fftHop
        val fluxArray = features.flux.toFloatArray()
        val tempo = AutoMixTempo.estimate(fluxArray, fluxRate)
        val energy = features.energyCurve.toFloatArray()
        val vocalRaw = features.vocalCurve.toFloatArray()
        val summary = requireNotNull(AutoMixNativeDsp.analyzeCurves(energy, vocalRaw, durationMs))

        return AutoMixAnalysis(
            durationMs = durationMs,
            bpm = tempo?.bpm ?: 0.0,
            beatIntervalMs = tempo?.intervalMs ?: 0.0,
            beatConfidence = tempo?.confidence ?: 0.0,
            downbeatPhaseMs = tempo?.let { it.phaseMs + 1000.0 / fluxRate } ?: 0.0,
            audibleStartMs = summary.audibleStartMs,
            introEndMs = summary.introEndMs,
            outroStartMs = if (features.outroAnalyzed) summary.outroStartMs else durationMs,
            contentEndMs = if (features.outroAnalyzed) summary.contentEndMs else durationMs,
            finalFadeOnsetMs = if (features.outroAnalyzed) summary.finalFadeOnsetMs else durationMs,
            mixInCandidatesMs = summary.mixInCandidatesMs,
            mixOutCandidatesMs = if (features.outroAnalyzed) summary.mixOutCandidatesMs else emptyList(),
            energyCurve = energy.toList(),
            vocalActivity = summary.normalizedVocal,
            introKey = features.introKey,
            outroKey = features.outroKey.takeIf { features.outroAnalyzed },
            outroAnalyzed = features.outroAnalyzed,
        )
    }

    private fun cacheKey(trackId: String): String {
        val bytes = "v2:$trackId".toByteArray(Charsets.UTF_8)
        moe.rukamori.archivetune.utils.NativeMediaUtils.sha256Hex(bytes)
            ?.let { return it }
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(bytes)
        return digest.joinToString("") { "%02x".format(it) }
    }

    private suspend fun persist(
        trackId: String,
        analysis: AutoMixAnalysis,
    ) {
        persistenceMutex.withLock {
            runCatching {
                storeDir.mkdirs()
                File(storeDir, cacheKey(trackId)).writeText(json.encodeToString(analysis))
                pruneLocked()
            }.onFailure { Log.w(TAG, "persist failed: ${it.message}") }
        }
    }

    private suspend fun restore(trackId: String): AutoMixAnalysis? =
        withContext(Dispatchers.IO) {
            runCatching {
                val f = File(storeDir, cacheKey(trackId))
                if (f.isFile) json.decodeFromString<AutoMixAnalysis>(f.readText()) else null
            }.getOrNull()?.also { analyses[trackId] = it }
        }

    private fun pruneLocked() {
        val files = storeDir.listFiles()?.sortedBy { it.lastModified() } ?: return
        for (f in files.dropLast(MAX_PERSISTED_ANALYSES)) {
            runCatching { f.delete() }
        }
    }

    private fun selectAudioTrack(extractor: MediaExtractor): Int? {
        for (i in 0 until extractor.trackCount) {
            val format = extractor.getTrackFormat(i)
            val mime = format.getString(MediaFormat.KEY_MIME) ?: continue
            if (mime.startsWith("audio/")) return i
        }
        return null
    }

    private enum class SourceKind {
        LOCAL,
        REMOTE,
    }

    private fun openDataSource(
        trackId: String,
        uri: Uri,
        extractor: MediaExtractor,
        allowRemote: Boolean,
    ): SourceKind? {
        val scheme = uri.scheme?.lowercase(java.util.Locale.US).orEmpty()
        if (scheme == "file" || scheme == "content") {
            if (runCatching { extractor.setDataSource(appContext, uri, null) }.isSuccess) {
                return SourceKind.LOCAL
            }
        }
        if (!allowRemote) return null
        val remote = runBlocking { runCatching { resolveStreamUrl(trackId) }.getOrNull() }
            ?.takeIf { it.isNotBlank() }
            ?: if (scheme == "http" || scheme == "https") uri.toString() else null
        if (remote.isNullOrBlank()) return null
        return if (runCatching { extractor.setDataSource(remote) }.isSuccess) {
            SourceKind.REMOTE
        } else {
            null
        }
    }

    private companion object {
        private const val TAG = "AutoMix"
        private const val MAX_PERSISTED_ANALYSES = 600
        private const val STREAM_FAST_WINDOW_MIN_MS = 55_000L
        private const val STREAM_HEAD_MS = 35_000L
        private const val STREAM_HEAD_US = STREAM_HEAD_MS * 1_000L
        private const val STREAM_TAIL_MS = 15_000L
    }
}
