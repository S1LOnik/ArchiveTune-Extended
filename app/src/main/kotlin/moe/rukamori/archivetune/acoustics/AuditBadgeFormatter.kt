/*
 * ArchiveTune (2026)
 * © Rukamori — github.com/rukamori
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package moe.rukamori.archivetune.acoustics

import moe.rukamori.archivetune.db.entities.TrackAuditEntity
import moe.rukamori.archivetune.downloads.DownloadAuditFilter
import java.util.Locale
import kotlin.math.roundToInt

enum class AuditBadgeTone {
    VERIFIED,
    WARNING,
    DOWNGRADED,
    LOSSY,
    UNKNOWN,
}

data class AuditBadge(
    val label: String,
    val tone: AuditBadgeTone,
    val shortDetail: String? = null,
)

/**
 * Formats compact quality, downgrade, and acoustic-audit badges for track rows and detail sheets.
 */
object AuditBadgeFormatter {
    fun formatSampleRateKhz(sampleRate: Int?): String {
        val hz = sampleRate?.takeIf { it > 0 } ?: return ""
        val khz = hz / 1000.0
        val roundedInt = khz.roundToInt()
        return if (kotlin.math.abs(khz - roundedInt.toDouble()) < 0.05) {
            roundedInt.toString()
        } else {
            String.format(Locale.US, "%.1f", khz)
        }
    }

    fun formatCutoffKhz(cutoffHz: Double?): String? {
        val hz = cutoffHz?.takeIf { it > 0.0 } ?: return null
        val khz = hz / 1000.0
        val roundedInt = khz.roundToInt()
        return if (kotlin.math.abs(khz - roundedInt.toDouble()) < 0.05) {
            "$roundedInt kHz"
        } else {
            String.format(Locale.US, "%.1f kHz", khz)
        }
    }

    fun format(audit: TrackAuditEntity?): AuditBadge? {
        audit ?: return null
        val upperCodec = normalizeShortCodec(audit.codec, audit.container)

        if (audit.integrityStatus?.startsWith("FAILED:", ignoreCase = true) == true || audit.isFlacVerified == false) {
            return AuditBadge(
                label = "$upperCodec · Verification failed",
                tone = AuditBadgeTone.WARNING,
                shortDetail = audit.integrityStatus?.substringAfter("FAILED: "),
            )
        }

        if (audit.isDowngraded) {
            val detail = if (upperCodec == "FLAC") buildFlacSpec(audit.bitDepth, audit.sampleRate).ifEmpty { null }
            else audit.bitrateKbps?.takeIf { it > 0 }?.let { "${it} kbps" }
            val downgradeDetail = detail
                ?: audit.downgradeReason
            return AuditBadge(
                label = "$upperCodec · Downgraded",
                tone = AuditBadgeTone.DOWNGRADED,
                shortDetail = downgradeDetail,
            )
        }

        val category = DownloadAuditFilter.classify(audit)
        if (category == DownloadAuditFilter.Suspected) {
            val cutoffText = formatCutoffKhz(audit.cutoffHz)
            val label = if (cutoffText != null) {
                "$upperCodec · Cutoff $cutoffText"
            } else {
                "$upperCodec · Suspected transcode"
            }
            return AuditBadge(
                label = label,
                tone = AuditBadgeTone.WARNING,
                shortDetail = audit.reason,
            )
        }

        val isFlac = audit.codec.equals("FLAC", ignoreCase = true) ||
            audit.container?.contains("FLAC", ignoreCase = true) == true

        if (isFlac || category == DownloadAuditFilter.Verified) {
            val ratePart = if (isFlac) buildFlacSpec(audit.bitDepth, audit.sampleRate) else ""
            val isVerified = category == DownloadAuditFilter.Verified
            val label = buildString {
                append(if (isFlac) "FLAC" else upperCodec)
                if (ratePart.isNotEmpty()) {
                    append(' ')
                    append(ratePart)
                }
                if (isVerified) {
                    append(" · Verified")
                }
            }
            return AuditBadge(
                label = label,
                tone = if (isVerified) AuditBadgeTone.VERIFIED else AuditBadgeTone.UNKNOWN,
                shortDetail = audit.summary,
            )
        }

        if (category == DownloadAuditFilter.Lossy || !upperCodec.equals("AUDIO", ignoreCase = true)) {
            val displayCodec = when (upperCodec) {
                "OPUS" -> "Opus"
                "AAC", "M4A" -> if (audit.container?.contains("M4A", ignoreCase = true) == true) "M4A" else upperCodec
                "MP3" -> "MP3"
                "VORBIS" -> "Vorbis"
                else -> upperCodec
            }
            val detail = audit.bitrateKbps?.takeIf { it > 0 }?.let { "$it kbps" }
            return AuditBadge(
                label = "Lossy · $displayCodec",
                tone = AuditBadgeTone.LOSSY,
                shortDetail = detail,
            )
        }

        return null
    }

    private fun buildFlacSpec(
        bitDepth: Int?,
        sampleRate: Int?,
    ): String {
        val bits = bitDepth?.takeIf { it > 0 }
        val khz = formatSampleRateKhz(sampleRate).takeIf { it.isNotEmpty() }
        return when {
            bits != null && khz != null -> "$bits/$khz"
            khz != null -> "${khz}kHz"
            bits != null -> "${bits}-bit"
            else -> ""
        }
    }

    private fun normalizeShortCodec(
        codec: String?,
        container: String?,
    ): String {
        val c = codec?.trim().orEmpty().uppercase(Locale.US)
        val ctr = container?.trim().orEmpty().uppercase(Locale.US)
        return when {
            c.contains("OPUS") || ctr.contains("OPUS") -> "OPUS"
            c.contains("FLAC") || (c.isBlank() && ctr.contains("FLAC")) -> "FLAC"
            c.contains("MP4A") || c.contains("AAC") -> "M4A"
            c.contains("MP3") || c.contains("MPEG") -> "MP3"
            c.contains("VORBIS") -> "VORBIS"
            c.contains("WAV") || c.contains("PCM") -> "WAV"
            c.isNotBlank() -> c
            ctr.contains("M4A") || ctr.contains("MP4") -> "M4A"
            ctr.contains("WEBM") -> "OPUS"
            else -> "AUDIO"
        }
    }
}
