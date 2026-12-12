/*
 * ArchiveTune (2026)
 * © Rukamori — github.com/rukamori
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package moe.rukamori.archivetune.downloads

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import moe.rukamori.archivetune.acoustics.AuditBadgeFormatter
import moe.rukamori.archivetune.acoustics.AuditBadgeTone
import moe.rukamori.archivetune.acoustics.CoreAuditReport
import moe.rukamori.archivetune.db.entities.TrackAuditEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BatchAcousticAuditorTest {
    @Test
    fun reusesPersistedReportOnlyForUnchangedSpans() = runBlocking {
        val audio = LocalAudioFile("provider:span", 1234L, 456L, emptyList())
        val report = CoreAuditReport(
            "TRUE_LOSSLESS", 21000f, 22000f, 24000f, 0.1, 48000, 24, 1100,
            "FLAC", "FLAC", true, 0.95f, "Full spectrum", "Verified",
        )
        val saved = checkNotNull(cachedAudit("id", audio, null) { report })
        assertEquals(report, saved.report)
        assertEquals(audio.length, saved.fileSize)
        assertEquals(audio.lastModified, saved.lastModified)
        assertEquals(saved, cachedAudit("id", audio, saved.copy()) { error("Repeated native audit") })
        for (changed in listOf(
            audio.copy(length = 1235L),
            audio.copy(lastModified = 457L),
            audio.copy(fingerprint = "provider:replacement"),
        )) {
            val updated = cachedAudit("id", changed, saved) { report.copy(verdict = "SUSPECTED_FAKE") }
            assertEquals("SUSPECTED_FAKE", updated?.report?.verdict)
        }
        assertNull(cachedAudit("other", audio, saved) { null })
    }

    @Test
    fun validFlacHeaderAloneDoesNotProveLosslessness() {
        val header = TrackAuditEntity("song", container = "FLAC", isFlacVerified = true)
        assertNull(DownloadAuditFilter.classify(header))
        assertEquals(DownloadAuditFilter.Suspected, DownloadAuditFilter.classify(header.copy(verdict = "high_quality_lossy")))
        assertEquals(DownloadAuditFilter.Suspected, DownloadAuditFilter.classify(header.copy(verdict = "TRUE_LOSSLESS", isDowngraded = true)))
    }

    @Test
    fun categorizesNativeVerdictsAndDownloadMetadata() {
        val flac = TrackAuditEntity("flac", codec = "FLAC", isFlacVerified = true)
        val opus = TrackAuditEntity("opus", codec = "opus")
        assertEquals(DownloadAuditFilter.Verified, DownloadAuditFilter.classify(flac.copy(verdict = "TRUE_LOSSLESS")))
        assertEquals(DownloadAuditFilter.Suspected, DownloadAuditFilter.classify(flac.copy(verdict = "UPSCALED_LOSSY")))
        assertEquals(DownloadAuditFilter.Suspected, DownloadAuditFilter.classify(flac.copy(verdict = "SUSPECTED_FAKE")))
        assertEquals(DownloadAuditFilter.Suspected, DownloadAuditFilter.classify(flac.copy(verdict = "HIGH_QUALITY_LOSSY")))
        assertEquals(DownloadAuditFilter.Suspected, DownloadAuditFilter.classify(flac.copy(integrityStatus = "FAILED: checksum")))
        assertEquals(DownloadAuditFilter.Suspected, DownloadAuditFilter.classify(opus.copy(isDowngraded = true)))
        assertEquals(DownloadAuditFilter.Lossy, DownloadAuditFilter.classify(opus.copy(verdict = "SUSPECTED_FAKE")))
        assertEquals(DownloadAuditFilter.Lossy, DownloadAuditFilter.classify(TrackAuditEntity("lossy", verdict = "HIGH_QUALITY_LOSSY")))
        assertNull(DownloadAuditFilter.classify(TrackAuditEntity("pending")))
        assertNull(DownloadAuditFilter.classify(null))
        assertEquals(AuditBadgeTone.WARNING, AuditBadgeFormatter.format(flac.copy(verdict = "SUSPECTED_FAKE"))?.tone)
        assertEquals(AuditBadgeTone.VERIFIED, AuditBadgeFormatter.format(flac.copy(verdict = "TRUE_LOSSLESS", isFlacVerified = null))?.tone)
    }

    @Test
    fun filtersNestedTracksAndPrunesEmptySections() {
        val good = entry("good", TrackAuditEntity("good", codec = "FLAC", verdict = "TRUE_LOSSLESS"))
        val bad = entry("bad", TrackAuditEntity("bad", codec = "FLAC", verdict = "SUSPECTED_FAKE"))
        val lossy = entry("lossy", TrackAuditEntity("lossy", codec = "AAC"))
        val unknown = entry("unknown")
        val album = entry("album", children = listOf(good, bad, unknown))
        val playlist = entry("playlist", children = listOf(album, lossy))
        val sections = listOf(
            DownloadSectionUiModel(DownloadMediaType.PLAYLIST, listOf(playlist)),
            DownloadSectionUiModel(DownloadMediaType.SONG, listOf(unknown)),
        )

        assertEquals(sections, sections.filterAudits(DownloadAuditFilter.All))
        val result = sections.filterAudits(DownloadAuditFilter.Suspected).single()
        assertEquals(listOf("bad"), result.songIds)
        assertEquals(listOf("bad"), result.entries.single().songIds)
        val filteredAlbum = result.entries.single().children.single()
        assertEquals(1, filteredAlbum.totalCount)
        assertEquals(listOf(bad), filteredAlbum.children)
        assertEquals(listOf("lossy"), sections.filterAudits(DownloadAuditFilter.Lossy).single().songIds)
        assertEquals(listOf("good"), sections.filterAudits(DownloadAuditFilter.Verified).single().songIds)
    }

    @Test
    fun countsProgressFailuresAndEmptyScans() = runBlocking {
        val progress = mutableListOf<AuditScanState>()
        runAuditScan(listOf("good", "broken", "last"), { progress += it }) { it != "broken" }
        assertEquals(
            listOf(
                AuditScanState(AuditScanPhase.Running, 0, 3),
                AuditScanState(AuditScanPhase.Running, 1, 3),
                AuditScanState(AuditScanPhase.Running, 2, 3, 1),
                AuditScanState(AuditScanPhase.Running, 3, 3, 1),
                AuditScanState(AuditScanPhase.Finished, 3, 3, 1),
            ),
            progress,
        )
        progress.clear()
        runAuditScan(emptyList<String>(), { progress += it }) { error("Empty scan should never audit") }
        assertEquals(listOf(AuditScanState(AuditScanPhase.Running), AuditScanState(AuditScanPhase.Finished)), progress)
    }

    @Test
    fun cancellationPreservesCompletedCountAndStopsRemainingTracks() = runBlocking {
        val progress = mutableListOf<AuditScanState>()
        val reachedSecond = CompletableDeferred<Unit>()
        val visited = mutableListOf<Int>()
        val job = launch {
            runAuditScan(listOf(1, 2, 3), { progress += it }) { track ->
                visited += track
                if (track == 2) {
                    reachedSecond.complete(Unit)
                    awaitCancellation()
                }
                true
            }
        }
        reachedSecond.await()
        job.cancelAndJoin()
        assertEquals(listOf(1, 2), visited)
        assertEquals(AuditScanState(AuditScanPhase.Cancelled, 1, 3), progress.last())
    }

    private fun entry(id: String, audit: TrackAuditEntity? = null, children: List<DownloadEntryUiModel> = emptyList()): DownloadEntryUiModel {
        val ids = if (children.isEmpty()) listOf(id) else children.flatMap(DownloadEntryUiModel::songIds)
        return DownloadEntryUiModel(id, id, null, null, null, null, null, ids, ids.size, 1f, 100, 0, false, false, children, audit)
    }
}
