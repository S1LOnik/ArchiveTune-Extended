/*
 * ArchiveTune (2026)
 * © Rukamori — github.com/rukamori
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package moe.rukamori.archivetune.db.entities

import androidx.compose.runtime.Immutable
import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.PrimaryKey
import moe.rukamori.archivetune.acoustics.CoreAuditReport

/**
 * Persisted technical file metadata, export state, downgrade classification,
 * and acoustic lossless audit results for a track.
 */
@Immutable
@Entity(tableName = "track_audit")
data class TrackAuditEntity(
    @PrimaryKey val songId: String,
    val container: String? = null,
    val codec: String? = null,
    val sampleRate: Int? = null,
    val bitDepth: Int? = null,
    val bitrateKbps: Int? = null,
    val fileSizeBytes: Long? = null,
    val exportedUri: String? = null,
    val exportedPath: String? = null,
    val sourceProvider: String? = null,
    val targetQualityCeiling: String? = null,
    val isDowngraded: Boolean = false,
    val downgradeReason: String? = null,
    val isFlacVerified: Boolean? = null,
    val integrityStatus: String? = null,
    val lufs: Double? = null,
    val truePeakDb: Double? = null,
    val replayGainTrackGain: String? = null,
    val replayGainTrackPeak: String? = null,
    val coverArtWidth: Int? = null,
    val coverArtHeight: Int? = null,
    val hasCoverArt: Boolean = false,
    val hasSyncedLyrics: Boolean = false,
    val hasPlainLyrics: Boolean = false,
    val isrc: String? = null,
    val verdict: String? = null,
    val cutoffHz: Double? = null,
    val rollOffHz: Double? = null,
    val nyquistHz: Double? = null,
    val highBandEnergyRatio: Double? = null,
    val confidence: Double? = null,
    val reason: String? = null,
    val summary: String? = null,
    val auditedAt: Long? = null,
    val updatedAt: Long = 0L,
)

// A song may have several provider downloads. Keep each native result independent
// of the song-level projection, which export and metadata updates also write.
@Entity(tableName = "download_audit")
data class DownloadAuditEntity(
    @PrimaryKey val downloadId: String,
    val fingerprint: String,
    val fileSize: Long,
    val lastModified: Long,
    val auditedAt: Long,
    @Embedded val report: CoreAuditReport,
)
