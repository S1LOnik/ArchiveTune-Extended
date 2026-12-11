/*
 * ArchiveTune (2026)
 * © Rukamori — github.com/rukamori
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package moe.rukamori.archivetune.downloads

import androidx.media3.exoplayer.offline.Download
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import moe.rukamori.archivetune.acoustics.AudioCoreBridge
import moe.rukamori.archivetune.constants.DownloadSourceConfig
import moe.rukamori.archivetune.db.MusicDatabase
import moe.rukamori.archivetune.db.entities.TrackAuditEntity
import moe.rukamori.archivetune.playback.DownloadUtil
import javax.inject.Inject

enum class AuditScanPhase { Idle, Running, Finished, Cancelled }

data class AuditScanState(
    val phase: AuditScanPhase = AuditScanPhase.Idle,
    val completed: Int = 0,
    val total: Int = 0,
    val failed: Int = 0,
)

internal suspend fun <T> runAuditScan(
    files: List<T>,
    update: (AuditScanState) -> Unit,
    audit: suspend (T) -> Boolean,
) {
    var state = AuditScanState(AuditScanPhase.Running, total = files.size)
    update(state)
    try {
        for (file in files) {
            currentCoroutineContext().ensureActive()
            val passed = audit(file)
            currentCoroutineContext().ensureActive()
            state = state.copy(completed = state.completed + 1, failed = state.failed + if (passed) 0 else 1)
            update(state)
        }
        update(state.copy(phase = AuditScanPhase.Finished))
    } catch (cancelled: CancellationException) {
        update(state.copy(phase = AuditScanPhase.Cancelled))
        throw cancelled
    }
}

class BatchAcousticAuditor @Inject constructor(
    private val downloadUtil: DownloadUtil,
    private val localAudio: LocalAudioFiles,
    private val database: MusicDatabase,
) {
    suspend fun scan(update: (AuditScanState) -> Unit) = withContext(Dispatchers.IO) {
        val files = downloadUtil.downloads.value.values.filter { it.state == Download.STATE_COMPLETED }
            .sortedBy { it.request.id }
        val saved = mutableMapOf<String, DownloadAuditFilter>()
        runAuditScan(files, update) { download ->
            try {
                val audio = localAudio.download(download) ?: return@runAuditScan false
                val result = localAudio.read(audio) { file -> AudioCoreBridge.auditFile(file.absolutePath) }
                    ?: return@runAuditScan false
                currentCoroutineContext().ensureActive()
                val current = downloadUtil.downloads.value[download.request.id]
                if (current?.let(localAudio::download)?.fingerprint != audio.fingerprint) return@runAuditScan false
                val songId = DownloadSourceConfig.downloadIdToSongId(download.request.id)
                database.withTransaction {
                    val previous = database.getTrackAuditBlocking(songId) ?: TrackAuditEntity(songId)
                    val now = System.currentTimeMillis()
                    val row = previous.copy(
                        codec = result.codec,
                        container = result.container,
                        sampleRate = result.sampleRate.takeIf { it > 0 },
                        bitDepth = result.bitDepth.takeIf { it > 0 },
                        bitrateKbps = result.bitrateKbps.takeIf { it > 0 },
                        fileSizeBytes = audio.length,
                        verdict = result.verdict,
                        cutoffHz = result.cutoffHz.toDouble(),
                        rollOffHz = result.rollOffHz.toDouble(),
                        nyquistHz = result.nyquistHz.toDouble(),
                        highBandEnergyRatio = result.highBandEnergyRatio,
                        confidence = result.confidence.toDouble(),
                        reason = result.reason,
                        summary = result.summary,
                        auditedAt = now,
                        updatedAt = now,
                    )
                    val category = DownloadAuditFilter.classify(row)
                    if (saved[songId] != DownloadAuditFilter.Suspected || category == DownloadAuditFilter.Suspected) {
                        database.upsert(row)
                        if (category != null) saved[songId] = category
                    }
                }
                true
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                false
            }
        }
    }
}
