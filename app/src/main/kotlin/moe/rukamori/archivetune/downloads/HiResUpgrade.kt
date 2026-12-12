package moe.rukamori.archivetune.downloads

import android.content.Context
import android.net.ConnectivityManager
import moe.rukamori.archivetune.constants.AudioQualityKey
import moe.rukamori.archivetune.constants.AudioQuality
import moe.rukamori.archivetune.playback.AdaptiveQuality
import moe.rukamori.archivetune.utils.dataStore
import moe.rukamori.archivetune.utils.get
import moe.rukamori.archivetune.utils.isLowDataModeActive
import androidx.media3.exoplayer.offline.Download
import kotlinx.coroutines.*
import moe.rukamori.archivetune.acoustics.AudioCoreBridge
import moe.rukamori.archivetune.acoustics.CoreAuditReport
import moe.rukamori.archivetune.constants.DownloadSource
import moe.rukamori.archivetune.constants.DownloadSourceConfig
import moe.rukamori.archivetune.constants.TargetQualityCeiling
import moe.rukamori.archivetune.db.MusicDatabase
import moe.rukamori.archivetune.db.entities.TrackAuditEntity
import moe.rukamori.archivetune.metadata.AntiRemixSwapGuard
import moe.rukamori.archivetune.metadata.AntiRemixSwapGuard.Recording
import moe.rukamori.archivetune.playback.DownloadUtil
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption.*
import java.util.UUID
import javax.inject.Inject

internal fun Context.upgradeFile(id: String) =
    File(filesDir, "upgrades/${UUID.nameUUIDFromBytes(id.encodeToByteArray())}.flac")

internal fun Context.upgradedSong(songId: String): File? =
    DownloadSourceConfig.songIdToDownloadIds(songId).asSequence().map { upgradeFile(it) }.firstOrNull { it.isFile }

internal fun TrackAuditEntity.upgradeable() =
    DownloadAuditFilter.classify(this) in setOf(DownloadAuditFilter.Suspected, DownloadAuditFilter.Lossy)

internal fun improves(old: TrackAuditEntity, report: CoreAuditReport, wanted: Recording, offered: Recording): Boolean {
    if (!old.upgradeable() || !AntiRemixSwapGuard.canSwap(wanted, offered) ||
        !report.codec.equals("FLAC", true) || !report.isTrueLossless ||
        !report.verdict.equals("TRUE_LOSSLESS", true) || report.bitDepth < 24 || report.sampleRate < 44100
    ) return false
    val previousRate = old.sampleRate ?: 0
    val previousDepth = old.bitDepth ?: 0
    return report.sampleRate >= previousRate && report.bitDepth >= previousDepth &&
        (report.sampleRate > previousRate || report.bitDepth > previousDepth ||
            old.verdict?.uppercase() in setOf("FAKE_FLAC", "UPSAMPLED", "LOSSY", "SUSPECTED_FAKE", "UPSCALED_LOSSY", "HIGH_QUALITY_LOSSY", "SUSPECTED_TRANSCODE") ||
            DownloadAuditFilter.classify(old.copy(isDowngraded = false)) == DownloadAuditFilter.Lossy)
}

// Keep the previous inode available until the Room transaction has committed.
internal suspend fun atomicPublish(candidate: File, target: File, persist: suspend () -> Unit) {
    require(candidate.parentFile == target.parentFile && candidate.length() > 0)
    val backup = File(candidate.path + ".previous")
    if (target.exists()) Files.createLink(backup.toPath(), target.toPath())
    try {
        Files.move(candidate.toPath(), target.toPath(), ATOMIC_MOVE, REPLACE_EXISTING)
        try {
            persist()
        } catch (failure: Throwable) {
            if (backup.exists()) Files.move(backup.toPath(), target.toPath(), ATOMIC_MOVE, REPLACE_EXISTING)
            else Files.delete(target.toPath())
            throw failure
        }
    } finally {
        backup.delete()
    }
}

class HiResUpgrade @Inject constructor(
    @dagger.hilt.android.qualifiers.ApplicationContext private val context: Context,
    private val downloads: DownloadUtil,
    private val database: MusicDatabase,
    private val files: LocalAudioFiles,
    private val exports: TrackExportManager,
) {
    suspend fun run(onlySong: String?, update: (AuditScanState) -> Unit) = withContext(Dispatchers.IO) {
        val targets = downloads.downloads.value.values.filter {
            val song = DownloadSourceConfig.downloadIdToSongId(it.request.id)
            it.state == Download.STATE_COMPLETED && (onlySong == null || onlySong == song) &&
                database.getTrackAuditBlocking(song)?.upgradeable() == true
        }
        runAuditScan(targets, update) { download ->
            val id = download.request.id
            val songId = DownloadSourceConfig.downloadIdToSongId(id)
            val old = database.getTrackAuditBlocking(songId) ?: return@runAuditScan false
            val audio = files.download(download) ?: return@runAuditScan false
            // A song's summary may describe another provider. Compare the exact bytes being replaced.
            val baseline = try {
                cachedAudit(id, audio, database.downloadAudit(id)) {
                    files.read(audio) { AudioCoreBridge.auditFile(it.path) }
                }?.report ?: return@runAuditScan false
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                return@runAuditScan false
            }
            val source = old.copy(
                codec = baseline.codec, container = baseline.container, verdict = baseline.verdict,
                bitDepth = baseline.bitDepth, sampleRate = baseline.sampleRate,
                isFlacVerified = null, integrityStatus = null,
            )
            if (!source.upgradeable()) return@runAuditScan false
            val song = database.getSongByIdBlocking(songId) ?: return@runAuditScan false
            val code = AntiRemixSwapGuard.normalizeIsrc(song.song.isrc ?: old.isrc) ?: return@runAuditScan false
            if (old.isrc != null && !AntiRemixSwapGuard.exactIsrcMatches(old.isrc, code)) return@runAuditScan false
            val artists = song.artists.map { it.name }
            val wanted = Recording(song.title, artists.joinToString(" "), song.song.duration * 1000L)
            for (provider in listOf(DownloadSource.QOBUZ, DownloadSource.TIDAL, DownloadSource.DEEZER)) {
                currentCoroutineContext().ensureActive()
                // A single inspected recording is an explicit override. Bulk scans recheck before each provider.
                if (onlySong == null && (context.isLowDataModeActive() || !AdaptiveQuality.refresh(context).permitsUpgrade(
                        context.getSystemService(ConnectivityManager::class.java)?.isActiveNetworkMetered != false,
                        context.dataStore.get(AudioQualityKey, AudioQuality.AUTO.name) == AudioQuality.AUTO.name,
                        manual = false,
                    ))) return@runAuditScan false
                try {
                    val stream = DownloadProviderResolver.resolveExactLossless(
                        songId, song.title, artists, song.song.albumName, code, wanted.durationMs,
                        listOf(provider), TargetQualityCeiling.HI_RES_24, downloads.upgradeCacheDir,
                    ) ?: continue
                    if (exports.installUpgrade(id, old, source, audio, wanted, code, stream, downloads)) return@runAuditScan true
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    // A provider or audit failure leaves the existing file in place.
                }
            }
            false
        }
    }
}
