/*
 * ArchiveTune (2026)
 * © Rukamori — github.com/rukamori
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package moe.rukamori.archivetune.acoustics

import kotlinx.coroutines.CancellationException
import timber.log.Timber
import uniffi.archivetune_core.AcousticAuditResult
import uniffi.archivetune_core.FlacIntegrityResult
import uniffi.archivetune_core.FlacMetadataWriteInput
import uniffi.archivetune_core.FlacRemuxResult
import uniffi.archivetune_core.LyricIntervalMs
import uniffi.archivetune_core.LyricsAlignResult
import uniffi.archivetune_core.RichAudioMetadata
import uniffi.archivetune_core.SpectrogramData
import uniffi.archivetune_core.SpectrogramRange
import uniffi.archivetune_core.auditAudioFile
import uniffi.archivetune_core.generateSpectrogram
import uniffi.archivetune_core.generateSpectrogramFromPcm
import uniffi.archivetune_core.readAudioMetadata
import uniffi.archivetune_core.remuxFmp4ToFlac
import uniffi.archivetune_core.verifyFlacIntegrity
import uniffi.archivetune_core.writeFlacMetadata

data class CoreAuditReport(
    val verdict: String,
    val cutoffHz: Float,
    val rollOffHz: Float,
    val nyquistHz: Float,
    val highBandEnergyRatio: Double,
    val sampleRate: Int,
    val bitDepth: Int,
    val bitrateKbps: Int,
    val codec: String,
    val container: String,
    val isTrueLossless: Boolean,
    val confidence: Float,
    val reason: String,
    val summary: String,
)

data class CoreSpectrogram(
    val width: Int,
    val height: Int,
    val minFreqHz: Float,
    val maxFreqHz: Float,
    val minDb: Float,
    val maxDb: Float,
    val durationMs: Long,
    val layout: String,
    val pixels: ByteArray,
)

data class CoreRichAudioMetadata(
    val container: String,
    val codec: String,
    val sampleRate: Int,
    val bitDepth: Int,
    val channels: Int,
    val averageBitrateKbps: Int,
    val durationMs: Long,
    val fileSizeBytes: Long,
    val title: String?,
    val artist: String?,
    val albumArtist: String?,
    val album: String?,
    val genre: String?,
    val trackNumber: Int?,
    val discNumber: Int?,
    val year: Int?,
    val isrc: String?,
    val replaygainTrackGain: String?,
    val replaygainTrackPeak: String?,
    val replaygainAlbumGain: String?,
    val replaygainAlbumPeak: String?,
    val integratedLufs: Float?,
    val truePeakDb: Float?,
    val hasCoverArt: Boolean,
    val coverArtWidth: Int?,
    val coverArtHeight: Int?,
    val coverArtMime: String?,
    val hasSyncedLyrics: Boolean,
    val hasPlainLyrics: Boolean,
    val syncedLyrics: String?,
    val plainLyrics: String?,
)

data class CoreFlacMetadataInput(
    val title: String? = null,
    val artist: String? = null,
    val albumArtist: String? = null,
    val album: String? = null,
    val genre: String? = null,
    val trackNumber: Int? = null,
    val discNumber: Int? = null,
    val year: Int? = null,
    val isrc: String? = null,
    val replaygainTrackGain: String? = null,
    val replaygainTrackPeak: String? = null,
    val replaygainAlbumGain: String? = null,
    val replaygainAlbumPeak: String? = null,
    val lufs: String? = null,
    val truePeak: String? = null,
    val syncedLyrics: String? = null,
    val plainLyrics: String? = null,
    val coverArtBytes: ByteArray? = null,
    val coverArtMime: String? = null,
    val clearCoverArt: Boolean = false,
    val preserveExistingComments: Boolean = true,
)

data class CoreFlacRemuxResult(
    val inputContainer: String,
    val wasAlreadyFlac: Boolean,
    val sampleRate: Int,
    val channels: Int,
    val bitsPerSample: Int,
    val totalSamples: Long,
    val frameCount: Long,
    val durationMs: Long,
    val seekpointCount: Int,
    val md5Present: Boolean,
    val outputSizeBytes: Long,
)

data class CoreFlacIntegrityResult(
    val valid: Boolean,
    val sampleRate: Int,
    val channels: Int,
    val bitsPerSample: Int,
    val streaminfoTotalSamples: Long,
    val decodedTotalSamples: Long,
    val frameCount: Long,
    val crcMismatches: Int,
    val hasSeektable: Boolean,
    val md5Present: Boolean,
    val errorMessage: String?,
)

/**
 * Thread-safe Kotlin wrapper over the ArchiveTune Core UniFFI bindings.
 * Gracefully degrades to null/unavailable when running in host JVM unit tests where
 * `libat_uniffi.so` is not present.
 */
object AudioCoreBridge {
    private const val TAG = "AudioCoreBridge"

    @Volatile
    private var nativeBroken = false

    fun auditFile(path: String): CoreAuditReport? =
        guardedCall("auditAudioFile") {
            auditAudioFile(path).toModel()
        }

    fun generateSpectrogram(
        path: String,
        width: Int = 360,
        height: Int = 180,
        zoomHighBand: Boolean = false,
    ): CoreSpectrogram? =
        guardedCall("generateSpectrogram") {
            val range = if (zoomHighBand) SpectrogramRange.ZOOM else SpectrogramRange.FULL
            generateSpectrogram(
                path = path,
                width = width.coerceAtLeast(16).toUInt(),
                height = height.coerceAtLeast(16).toUInt(),
                range = range,
            ).toModel()
        }

    fun generateSpectrogramFromPcm(
        samples: FloatArray,
        sampleRate: Int,
        width: Int = 360,
        height: Int = 180,
        zoomHighBand: Boolean = false,
    ): CoreSpectrogram? =
        guardedCall("generateSpectrogramFromPcm") {
            val range = if (zoomHighBand) SpectrogramRange.ZOOM else SpectrogramRange.FULL
            generateSpectrogramFromPcm(
                samples = samples.asList(),
                sampleRate = sampleRate.coerceAtLeast(1).toUInt(),
                width = width.coerceAtLeast(16).toUInt(),
                height = height.coerceAtLeast(16).toUInt(),
                range = range,
            ).toModel()
        }

    internal fun alignLyrics(
        samples: FloatArray,
        sampleRate: Int,
        startTimesMs: LongArray,
        endTimesMs: LongArray,
        trackDurationMs: Long,
        initialTempoRatio: Double,
    ): LyricsAlignResult? {
        val validTime = 0L..UInt.MAX_VALUE.toLong()
        if (sampleRate <= 0 || startTimesMs.size != endTimesMs.size || trackDurationMs !in validTime) return null
        val intervals = startTimesMs.indices.map { index ->
            val start = startTimesMs[index]
            val end = endTimesMs[index]
            if (start !in validTime || end !in validTime) return null
            LyricIntervalMs(start.toUInt(), end.toUInt())
        }
        return guardedCall("alignLyricsToAudio") {
            uniffi.archivetune_core.alignLyricsToAudio(
                samples = samples.asList(),
                sampleRate = sampleRate.toUInt(),
                intervals = intervals,
                trackDurationMs = trackDurationMs.toUInt(),
                initialTempoRatio = initialTempoRatio.takeIf { it.isFinite() },
            )
        }
    }

    fun readMetadata(path: String): CoreRichAudioMetadata? =
        guardedCall("readAudioMetadata") {
            readAudioMetadata(path).toModel()
        }

    fun writeFlacMetadata(
        path: String,
        input: CoreFlacMetadataInput,
    ): CoreRichAudioMetadata? =
        guardedCall("writeFlacMetadata") {
            writeFlacMetadata(path, input.toUniffi()).toModel()
        }

    fun remuxFmp4ToFlac(
        inputPath: String,
        outputPath: String,
    ): CoreFlacRemuxResult? =
        guardedCall("remuxFmp4ToFlac") {
            uniffi.archivetune_core.remuxFmp4ToFlac(inputPath, outputPath).toModel()
        }

    fun verifyFlacIntegrity(path: String): CoreFlacIntegrityResult? =
        guardedCall("verifyFlacIntegrity") {
            uniffi.archivetune_core.verifyFlacIntegrity(path).toModel()
        }

    private inline fun <T> guardedCall(
        operation: String,
        block: () -> T,
    ): T? {
        if (nativeBroken) return null
        return try {
            block()
        } catch (e: CancellationException) {
            throw e
        } catch (e: UnsatisfiedLinkError) {
            nativeBroken = true
            logWarn(operation, e)
            null
        } catch (e: NoClassDefFoundError) {
            nativeBroken = true
            logWarn(operation, e)
            null
        } catch (e: ExceptionInInitializerError) {
            nativeBroken = true
            logWarn(operation, e)
            null
        } catch (t: Throwable) {
            logWarn(operation, t)
            null
        }
    }

    private fun logWarn(
        operation: String,
        t: Throwable,
    ) {
        runCatching {
            Timber.tag(TAG).w(t, "%s unavailable or failed", operation)
        }
    }

    private fun AcousticAuditResult.toModel(): CoreAuditReport =
        CoreAuditReport(
            verdict = verdict,
            cutoffHz = cutoffHz,
            rollOffHz = rollOffHz,
            nyquistHz = nyquistHz,
            highBandEnergyRatio = highBandEnergyRatio,
            sampleRate = sampleRate.toInt(),
            bitDepth = bitDepth.toInt(),
            bitrateKbps = bitrateKbps.toInt(),
            codec = codec,
            container = container,
            isTrueLossless = isTrueLossless,
            confidence = confidence,
            reason = reason,
            summary = summary,
        )

    private fun SpectrogramData.toModel(): CoreSpectrogram =
        CoreSpectrogram(
            width = width.toInt(),
            height = height.toInt(),
            minFreqHz = minFreqHz,
            maxFreqHz = maxFreqHz,
            minDb = minDb,
            maxDb = maxDb,
            durationMs = durationMs.toLong(),
            layout = layout,
            pixels = pixels,
        )

    private fun RichAudioMetadata.toModel(): CoreRichAudioMetadata =
        CoreRichAudioMetadata(
            container = container,
            codec = codec,
            sampleRate = sampleRate.toInt(),
            bitDepth = bitDepth.toInt(),
            channels = channels.toInt(),
            averageBitrateKbps = averageBitrateKbps.toInt(),
            durationMs = durationMs.toLong(),
            fileSizeBytes = fileSizeBytes.toLong(),
            title = title,
            artist = artist,
            albumArtist = albumArtist,
            album = album,
            genre = genre,
            trackNumber = trackNumber?.toInt(),
            discNumber = discNumber?.toInt(),
            year = year?.toInt(),
            isrc = isrc,
            replaygainTrackGain = replaygainTrackGain,
            replaygainTrackPeak = replaygainTrackPeak,
            replaygainAlbumGain = replaygainAlbumGain,
            replaygainAlbumPeak = replaygainAlbumPeak,
            integratedLufs = integratedLufs,
            truePeakDb = truePeakDb,
            hasCoverArt = hasCoverArt,
            coverArtWidth = coverArtWidth?.toInt(),
            coverArtHeight = coverArtHeight?.toInt(),
            coverArtMime = coverArtMime,
            hasSyncedLyrics = hasSyncedLyrics,
            hasPlainLyrics = hasPlainLyrics,
            syncedLyrics = syncedLyrics,
            plainLyrics = plainLyrics,
        )

    private fun CoreFlacMetadataInput.toUniffi(): FlacMetadataWriteInput =
        FlacMetadataWriteInput(
            title = title,
            artist = artist,
            albumArtist = albumArtist,
            album = album,
            genre = genre,
            trackNumber = trackNumber?.takeIf { it > 0 }?.toUInt(),
            discNumber = discNumber?.takeIf { it > 0 }?.toUInt(),
            year = year?.takeIf { it > 0 }?.toUInt(),
            isrc = isrc,
            replaygainTrackGain = replaygainTrackGain,
            replaygainTrackPeak = replaygainTrackPeak,
            replaygainAlbumGain = replaygainAlbumGain,
            replaygainAlbumPeak = replaygainAlbumPeak,
            lufs = lufs,
            truePeak = truePeak,
            syncedLyrics = syncedLyrics,
            plainLyrics = plainLyrics,
            coverArtBytes = coverArtBytes,
            coverArtMime = coverArtMime,
            clearCoverArt = clearCoverArt,
            preserveExistingComments = preserveExistingComments,
        )

    private fun FlacRemuxResult.toModel(): CoreFlacRemuxResult =
        CoreFlacRemuxResult(
            inputContainer = inputContainer,
            wasAlreadyFlac = wasAlreadyFlac,
            sampleRate = sampleRate.toInt(),
            channels = channels.toInt(),
            bitsPerSample = bitsPerSample.toInt(),
            totalSamples = totalSamples.toLong(),
            frameCount = frameCount.toLong(),
            durationMs = durationMs.toLong(),
            seekpointCount = seekpointCount.toInt(),
            md5Present = md5Present,
            outputSizeBytes = outputSizeBytes.toLong(),
        )

    private fun FlacIntegrityResult.toModel(): CoreFlacIntegrityResult =
        CoreFlacIntegrityResult(
            valid = valid,
            sampleRate = sampleRate.toInt(),
            channels = channels.toInt(),
            bitsPerSample = bitsPerSample.toInt(),
            streaminfoTotalSamples = streaminfoTotalSamples.toLong(),
            decodedTotalSamples = decodedTotalSamples.toLong(),
            frameCount = frameCount.toLong(),
            crcMismatches = crcMismatches.toInt(),
            hasSeektable = hasSeektable,
            md5Present = md5Present,
            errorMessage = errorMessage,
        )
}
