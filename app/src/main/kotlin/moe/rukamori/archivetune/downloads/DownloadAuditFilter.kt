/*
 * ArchiveTune (2026)
 * © Rukamori — github.com/rukamori
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package moe.rukamori.archivetune.downloads

import moe.rukamori.archivetune.db.entities.TrackAuditEntity
import java.util.Locale

enum class DownloadAuditFilter {
    All, Verified, Suspected, Lossy;

    companion object {
        fun classify(audit: TrackAuditEntity?): DownloadAuditFilter? {
            audit ?: return null
            if (audit.isDowngraded || audit.isFlacVerified == false ||
                audit.integrityStatus?.startsWith("FAILED:", ignoreCase = true) == true
            ) return Suspected
            val codec = audit.codec.orEmpty().uppercase(Locale.ROOT)
            val container = audit.container.orEmpty().uppercase(Locale.ROOT)
            val isLossless = losslessCodecs.any { it in codec } || (codec.isBlank() && "FLAC" in container)
            val verdict = audit.verdict?.uppercase(Locale.ROOT)
            if (lossyCodecs.any { it in codec }) return Lossy
            return when (verdict) {
                "SUSPECTED_FAKE", "SUSPECTED_TRANSCODE", "UPSCALED_LOSSY" -> Suspected
                "TRUE_LOSSLESS" -> Verified
                "HIGH_QUALITY_LOSSY" -> if (isLossless) Suspected else Lossy
                null -> if (audit.isFlacVerified == true) Verified else null
                else -> null
            }
        }

        private val losslessCodecs = listOf("FLAC", "ALAC", "PCM", "WAV", "WAVPACK")
        private val lossyCodecs = listOf("AAC", "MP4A", "MP3", "MPEG", "OPUS", "VORBIS", "WMA")
    }
}

internal fun List<DownloadSectionUiModel>.filterAudits(filter: DownloadAuditFilter): List<DownloadSectionUiModel> {
    if (filter == DownloadAuditFilter.All) return this
    fun DownloadEntryUiModel.match(): DownloadEntryUiModel? {
        if (children.isEmpty()) return takeIf { DownloadAuditFilter.classify(audit) == filter }
        val filtered = children.mapNotNull { it.match() }
        if (filtered.isEmpty()) return null
        val ids = filtered.flatMap(DownloadEntryUiModel::songIds).distinct()
        return copy(children = filtered, songIds = ids, totalCount = ids.size)
    }
    return mapNotNull { section ->
        val entries = section.entries.mapNotNull { it.match() }
        entries.takeIf { it.isNotEmpty() }?.let { section.copy(entries = it) }
    }
}
