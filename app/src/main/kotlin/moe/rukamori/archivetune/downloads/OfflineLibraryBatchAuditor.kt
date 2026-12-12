/*
 * ArchiveTune (2026)
 * © Rukamori — github.com/rukamori
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package moe.rukamori.archivetune.downloads

import androidx.media3.exoplayer.offline.Download
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import moe.rukamori.archivetune.acoustics.AcousticAuditReport
import moe.rukamori.archivetune.acoustics.AcousticQualityAuditor
import moe.rukamori.archivetune.acoustics.AcousticVerdict
import moe.rukamori.archivetune.acoustics.AudioCoreBridge
import moe.rukamori.archivetune.acoustics.CoreAuditReport
import moe.rukamori.archivetune.constants.DownloadSourceConfig
import moe.rukamori.archivetune.db.MusicDatabase
import moe.rukamori.archivetune.db.entities.DownloadAuditEntity
import moe.rukamori.archivetune.db.entities.TrackAuditEntity
import moe.rukamori.archivetune.playback.DownloadUtil
import java.io.File
import java.util.Locale
import javax.inject.Inject

enum class BatchAuditVerdict {
    GENUINE_HI_RES,
    GENUINE_CD,
    UPSCALED_LOSSY,
    TRANSCODED,
    HIGH_QUALITY_LOSSY,
    ERROR,
}

data class BatchAuditInput(
    val downloadId: String,
    val songId: String,
    val title: String,
    val artist: String = "",
    val sampleRateHint: Int = 0,
    val bitDepthHint: Int = 0,
)

data class BatchTrackAuditResult(
    val downloadId: String,
    val songId: String,
    val title: String,
    val artist: String = "",
    val verdict: BatchAuditVerdict,
    val rawVerdict: String? = null,
    val codec: String? = null,
    val container: String? = null,
    val sampleRate: Int = 0,
    val bitDepth: Int = 0,
    val bitrateKbps: Int = 0,
    val cutoffHz: Float = 0f,
    val reason: String? = null,
    val errorMessage: String? = null,
) {
    val isFlagged: Boolean
        get() =
            verdict == BatchAuditVerdict.UPSCALED_LOSSY ||
                verdict == BatchAuditVerdict.TRANSCODED ||
                verdict == BatchAuditVerdict.ERROR
}

data class BatchAuditCounts(
    val genuineHiRes: Int = 0,
    val genuineCd: Int = 0,
    val upscaledLossy: Int = 0,
    val transcoded: Int = 0,
    val highQualityLossy: Int = 0,
    val errors: Int = 0,
) {
    val total: Int
        get() = genuineHiRes + genuineCd + upscaledLossy + transcoded + highQualityLossy + errors

    val flaggedCount: Int
        get() = upscaledLossy + transcoded + errors
}

data class BatchAuditProgress(
    val completed: Int = 0,
    val total: Int = 0,
    val currentTitle: String? = null,
    val phase: AuditScanPhase = AuditScanPhase.Idle,
)

data class OfflineLibraryBatchAuditSummary(
    val results: List<BatchTrackAuditResult> = emptyList(),
    val counts: BatchAuditCounts = BatchAuditCounts(),
    val flaggedTracks: List<BatchTrackAuditResult> = emptyList(),
    val cancelled: Boolean = false,
)

/**
 * Bounded-concurrency offline library acoustic auditor.
 *
 * Audits completed downloads on a background [CoroutineDispatcher] without acquiring any wakelocks,
 * isolating per-track failures while propagating [CancellationException] immediately.
 */
class OfflineLibraryBatchAuditor @Inject constructor(
    private val downloadUtil: DownloadUtil,
    private val localAudio: LocalAudioFiles,
    private val database: MusicDatabase,
) {
    suspend fun auditOfflineLibrary(
        maxParallel: Int = DEFAULT_MAX_PARALLEL,
        ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
        onProgress: (BatchAuditProgress) -> Unit = {},
    ): OfflineLibraryBatchAuditSummary {
        val downloads = withContext(ioDispatcher) {
            downloadUtil.downloads.value.values
                .asSequence()
                .filter { it.state == Download.STATE_COMPLETED }
                .sortedBy { it.request.id }
                .map { download ->
                    val downloadId = download.request.id
                    val songId = DownloadSourceConfig.downloadIdToSongId(downloadId)
                    val song = runCatching { database.getSongByIdBlocking(songId) }.getOrNull()
                    download to BatchAuditInput(
                        downloadId = downloadId,
                        songId = songId,
                        title = song?.title?.takeIf { it.isNotBlank() } ?: songId,
                        artist = song?.artists?.joinToString(", ") { it.name }.orEmpty(),
                        sampleRateHint = song?.format?.sampleRate ?: 0,
                    )
                }
                .toList()
        }

        val downloadById = downloads.associate { (download, input) -> input.downloadId to download }
        val inputs = downloads.map { (_, input) -> input }

        return auditBatch(
            items = inputs,
            maxParallel = maxParallel,
            ioDispatcher = ioDispatcher,
            onProgress = onProgress,
        ) { input ->
            val download = downloadById[input.downloadId]
                ?: error("Downloaded track entry missing for ${input.downloadId}")
            auditDownloadedTrack(download = download, input = input)
        }
    }

    private suspend fun auditDownloadedTrack(
        download: Download,
        input: BatchAuditInput,
    ): CoreAuditReport {
        val audio = localAudio.download(download)
            ?: error("Local audio file is unavailable")
        val cached = database.downloadAudit(input.downloadId)
        val entry = cachedAudit(input.downloadId, audio, cached) {
            localAudio.read(audio) { file ->
                auditFileWithFallback(
                    file = file,
                    nativeAudit = { AudioCoreBridge.auditFile(it.absolutePath) },
                    fallbackAudit = { AcousticQualityAuditor.audit(it) },
                )
            }
        } ?: error("Acoustic analyzer could not decode audio stream")

        currentCoroutineContext().ensureActive()
        val latest = downloadUtil.downloads.value[input.downloadId]
        if (latest != null && latest.let(localAudio::download)?.fingerprint != audio.fingerprint) {
            error("Audio file changed while auditing")
        }

        val report = entry.report
        database.withTransaction {
            if (entry !== cached) {
                database.upsertDownloadAudit(entry)
            }
            val previous = database.getTrackAuditBlocking(input.songId) ?: TrackAuditEntity(input.songId)
            val updated = previous.copy(
                codec = report.codec,
                container = report.container,
                sampleRate = report.sampleRate.takeIf { it > 0 },
                bitDepth = report.bitDepth.takeIf { it > 0 },
                bitrateKbps = report.bitrateKbps.takeIf { it > 0 },
                fileSizeBytes = audio.length,
                verdict = report.verdict,
                cutoffHz = report.cutoffHz.toDouble(),
                rollOffHz = report.rollOffHz.toDouble(),
                nyquistHz = report.nyquistHz.toDouble(),
                highBandEnergyRatio = report.highBandEnergyRatio,
                confidence = report.confidence.toDouble(),
                reason = report.reason,
                summary = report.summary,
                auditedAt = entry.auditedAt,
                updatedAt = System.currentTimeMillis(),
            )
            database.upsert(updated)
        }

        return report
    }

    companion object {
        const val MIN_MAX_PARALLEL = 2
        const val MAX_MAX_PARALLEL = 4
        const val DEFAULT_MAX_PARALLEL = 3

        private val LOSSY_CODECS = setOf(
            "MP3",
            "AAC",
            "MP4A",
            "OPUS",
            "VORBIS",
            "OGG",
            "AC3",
            "EAC3",
            "WMA",
        )

        fun clampParallelism(requested: Int): Int =
            requested.coerceIn(MIN_MAX_PARALLEL, MAX_MAX_PARALLEL)

        suspend fun auditFileWithFallback(
            file: File,
            nativeAudit: suspend (File) -> CoreAuditReport?,
            fallbackAudit: suspend (File) -> AcousticAuditReport?,
        ): CoreAuditReport? {
            currentCoroutineContext().ensureActive()
            val nativeReport = try {
                nativeAudit(file)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Throwable) {
                null
            }
            if (nativeReport != null) {
                return nativeReport
            }

            currentCoroutineContext().ensureActive()
            val fallbackReport = try {
                fallbackAudit(file)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Throwable) {
                null
            }
            return fallbackReport?.toCoreAuditReport(file.extension)
        }

        fun AcousticAuditReport.toCoreAuditReport(extension: String = ""): CoreAuditReport {
            val verdictName = when (verdict) {
                AcousticVerdict.TRUE_LOSSLESS -> "TRUE_LOSSLESS"
                AcousticVerdict.UPSCALED_LOSSY -> "UPSCALED_LOSSY"
                AcousticVerdict.SUSPECTED_FAKE -> "SUSPECTED_TRANSCODE"
            }
            val extUpper = extension.trim().uppercase(Locale.US)
            val codec = when (extUpper) {
                "FLAC" -> "FLAC"
                "M4A", "MP4" -> "M4A"
                "OPUS", "WEBM" -> "OPUS"
                "MP3" -> "MP3"
                "OGG" -> "VORBIS"
                else -> extUpper.ifBlank { "PCM" }
            }
            val reason = when (verdict) {
                AcousticVerdict.TRUE_LOSSLESS ->
                    "Full-spectrum frequency content verified (${cutoffHz.toInt()} Hz cutoff)"
                AcousticVerdict.UPSCALED_LOSSY ->
                    "High-frequency shelf detected around ${cutoffHz.toInt()} Hz"
                AcousticVerdict.SUSPECTED_FAKE ->
                    "Lossy transcode characteristics detected (${cutoffHz.toInt()} Hz cutoff)"
            }
            return CoreAuditReport(
                verdict = verdictName,
                cutoffHz = cutoffHz,
                rollOffHz = rollOffHz,
                nyquistHz = nyquistHz,
                highBandEnergyRatio = highBandEnergyRatio,
                sampleRate = sampleRate,
                bitDepth = 0,
                bitrateKbps = 0,
                codec = codec,
                container = extUpper.ifBlank { codec },
                isTrueLossless = isTrueLossless,
                confidence = 0.75f,
                reason = reason,
                summary = "$verdictName ($sampleRate Hz, cutoff ${cutoffHz.toInt()} Hz)",
            )
        }

        fun classifyVerdict(
            report: CoreAuditReport,
            sampleRateHint: Int = 0,
            bitDepthHint: Int = 0,
        ): BatchAuditVerdict {
            val raw = report.verdict.trim().uppercase(Locale.US)
            val codec = report.codec.trim().uppercase(Locale.US)
            val effectiveSampleRate = report.sampleRate.takeIf { it > 0 } ?: sampleRateHint
            val effectiveBitDepth = report.bitDepth.takeIf { it > 0 } ?: bitDepthHint
            val isHiRes = effectiveSampleRate > 48_000 || effectiveBitDepth > 16
            val isExplicitLossyCodec = LOSSY_CODECS.any { token -> codec == token || codec.contains(token) }

            return when (raw) {
                "UPSCALED_LOSSY", "UPSAMPLED" -> BatchAuditVerdict.UPSCALED_LOSSY
                "TRANSCODED", "SUSPECTED_TRANSCODE", "SUSPECTED_FAKE", "FAKE_FLAC" -> BatchAuditVerdict.TRANSCODED
                "HIGH_QUALITY_LOSSY", "LOSSY" -> BatchAuditVerdict.HIGH_QUALITY_LOSSY
                "GENUINE_HI_RES" -> BatchAuditVerdict.GENUINE_HI_RES
                "GENUINE_CD" -> BatchAuditVerdict.GENUINE_CD
                "TRUE_LOSSLESS" -> when {
                    isExplicitLossyCodec -> BatchAuditVerdict.HIGH_QUALITY_LOSSY
                    isHiRes -> BatchAuditVerdict.GENUINE_HI_RES
                    else -> BatchAuditVerdict.GENUINE_CD
                }
                else -> when {
                    isExplicitLossyCodec -> BatchAuditVerdict.HIGH_QUALITY_LOSSY
                    !report.isTrueLossless -> BatchAuditVerdict.TRANSCODED
                    isHiRes -> BatchAuditVerdict.GENUINE_HI_RES
                    else -> BatchAuditVerdict.GENUINE_CD
                }
            }
        }

        fun summarize(
            results: List<BatchTrackAuditResult>,
            cancelled: Boolean = false,
        ): OfflineLibraryBatchAuditSummary {
            var genuineHiRes = 0
            var genuineCd = 0
            var upscaledLossy = 0
            var transcoded = 0
            var highQualityLossy = 0
            var errors = 0

            for (result in results) {
                when (result.verdict) {
                    BatchAuditVerdict.GENUINE_HI_RES -> genuineHiRes++
                    BatchAuditVerdict.GENUINE_CD -> genuineCd++
                    BatchAuditVerdict.UPSCALED_LOSSY -> upscaledLossy++
                    BatchAuditVerdict.TRANSCODED -> transcoded++
                    BatchAuditVerdict.HIGH_QUALITY_LOSSY -> highQualityLossy++
                    BatchAuditVerdict.ERROR -> errors++
                }
            }

            return OfflineLibraryBatchAuditSummary(
                results = results,
                counts = BatchAuditCounts(
                    genuineHiRes = genuineHiRes,
                    genuineCd = genuineCd,
                    upscaledLossy = upscaledLossy,
                    transcoded = transcoded,
                    highQualityLossy = highQualityLossy,
                    errors = errors,
                ),
                flaggedTracks = results.filter { it.isFlagged },
                cancelled = cancelled,
            )
        }

        /**
         * Pure bounded-concurrency batch audit runner.
         *
         * Clamps [maxParallel] into `2..4`, executes all per-item work on [ioDispatcher],
         * preserves the exact order of [items] in the summary, isolates non-cancellation errors
         * per track, and immediately propagates [CancellationException].
         */
        suspend fun auditBatch(
            items: List<BatchAuditInput>,
            maxParallel: Int = DEFAULT_MAX_PARALLEL,
            ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
            onProgress: (BatchAuditProgress) -> Unit = {},
            auditor: suspend (BatchAuditInput) -> CoreAuditReport,
        ): OfflineLibraryBatchAuditSummary {
            if (items.isEmpty()) {
                val summary = summarize(emptyList())
                onProgress(
                    BatchAuditProgress(
                        completed = 0,
                        total = 0,
                        currentTitle = null,
                        phase = AuditScanPhase.Finished,
                    ),
                )
                return summary
            }

            val boundedParallelism = clampParallelism(maxParallel)
            val semaphore = Semaphore(boundedParallelism)
            val progressLock = Any()
            var completedCount = 0
            val total = items.size

            onProgress(
                BatchAuditProgress(
                    completed = 0,
                    total = total,
                    currentTitle = items.first().title,
                    phase = AuditScanPhase.Running,
                ),
            )

            return withContext(ioDispatcher) {
                val results = coroutineScope {
                    items.map { input ->
                        async(ioDispatcher) {
                            semaphore.withPermit {
                                currentCoroutineContext().ensureActive()
                                val result = try {
                                    val report = auditor(input)
                                    val verdict = classifyVerdict(
                                        report = report,
                                        sampleRateHint = input.sampleRateHint,
                                        bitDepthHint = input.bitDepthHint,
                                    )
                                    BatchTrackAuditResult(
                                        downloadId = input.downloadId,
                                        songId = input.songId,
                                        title = input.title,
                                        artist = input.artist,
                                        verdict = verdict,
                                        rawVerdict = report.verdict,
                                        codec = report.codec,
                                        container = report.container,
                                        sampleRate = report.sampleRate.takeIf { it > 0 } ?: input.sampleRateHint,
                                        bitDepth = report.bitDepth.takeIf { it > 0 } ?: input.bitDepthHint,
                                        bitrateKbps = report.bitrateKbps,
                                        cutoffHz = report.cutoffHz,
                                        reason = report.reason,
                                    )
                                } catch (cancelled: CancellationException) {
                                    throw cancelled
                                } catch (failure: Throwable) {
                                    BatchTrackAuditResult(
                                        downloadId = input.downloadId,
                                        songId = input.songId,
                                        title = input.title,
                                        artist = input.artist,
                                        verdict = BatchAuditVerdict.ERROR,
                                        errorMessage = failure.message ?: failure::class.simpleName ?: "Audit failed",
                                    )
                                }
                                synchronized(progressLock) {
                                    completedCount++
                                    val done = completedCount
                                    onProgress(
                                        BatchAuditProgress(
                                            completed = done,
                                            total = total,
                                            currentTitle = input.title,
                                            phase = if (done >= total) AuditScanPhase.Finished else AuditScanPhase.Running,
                                        ),
                                    )
                                }
                                result
                            }
                        }
                    }.awaitAll()
                }
                summarize(results = results, cancelled = false)
            }
        }
    }
}
