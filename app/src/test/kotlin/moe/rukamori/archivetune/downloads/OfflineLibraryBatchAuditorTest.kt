/*
 * ArchiveTune (2026)
 * © Rukamori — github.com/rukamori
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package moe.rukamori.archivetune.downloads

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import moe.rukamori.archivetune.acoustics.AcousticAuditReport
import moe.rukamori.archivetune.acoustics.AcousticVerdict
import moe.rukamori.archivetune.acoustics.CoreAuditReport
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

class OfflineLibraryBatchAuditorTest {

    private fun report(
        verdict: String = "TRUE_LOSSLESS",
        sampleRate: Int = 44_100,
        bitDepth: Int = 16,
        bitrateKbps: Int = 1000,
        codec: String = "FLAC",
        container: String = "FLAC",
        isTrueLossless: Boolean = true,
        cutoffHz: Float = 21_500f,
    ) = CoreAuditReport(
        verdict = verdict,
        cutoffHz = cutoffHz,
        rollOffHz = cutoffHz - 500f,
        nyquistHz = sampleRate / 2f,
        highBandEnergyRatio = 0.05,
        sampleRate = sampleRate,
        bitDepth = bitDepth,
        bitrateKbps = bitrateKbps,
        codec = codec,
        container = container,
        isTrueLossless = isTrueLossless,
        confidence = 0.95f,
        reason = "Test verdict $verdict",
        summary = verdict,
    )

    private fun input(index: Int, title: String = "Track $index") = BatchAuditInput(
        downloadId = "dl-$index",
        songId = "song-$index",
        title = title,
        artist = "Artist $index",
    )

    @Test
    fun `clampParallelism enforces 2 to 4 worker bounds`() {
        assertEquals(2, OfflineLibraryBatchAuditor.clampParallelism(0))
        assertEquals(2, OfflineLibraryBatchAuditor.clampParallelism(1))
        assertEquals(2, OfflineLibraryBatchAuditor.clampParallelism(2))
        assertEquals(3, OfflineLibraryBatchAuditor.clampParallelism(3))
        assertEquals(4, OfflineLibraryBatchAuditor.clampParallelism(4))
        assertEquals(4, OfflineLibraryBatchAuditor.clampParallelism(8))
    }

    @Test
    fun `auditBatch bounds max concurrency and runs workers concurrently on background dispatcher`() = runBlocking {
        val inputs = (1..8).map { input(it) }
        val active = AtomicInteger(0)
        val peak = AtomicInteger(0)
        val mainThread = Thread.currentThread().name
        val workerThreads = CopyOnWriteArrayList<String>()

        val summary = OfflineLibraryBatchAuditor.auditBatch(
            items = inputs,
            maxParallel = 3,
            ioDispatcher = Dispatchers.IO,
        ) { item ->
            workerThreads.add(Thread.currentThread().name)
            val now = active.incrementAndGet()
            peak.updateAndGet { prev -> maxOf(prev, now) }
            try {
                delay(40)
                report()
            } finally {
                active.decrementAndGet()
            }
        }

        assertEquals(8, summary.counts.total)
        assertTrue("Expected concurrent execution > 1, got ${peak.get()}", peak.get() >= 2)
        assertTrue("Expected peak concurrency <= 3, got ${peak.get()}", peak.get() <= 3)
        assertTrue("Expected execution off caller thread", workerThreads.all { it != mainThread })
    }

    @Test
    fun `auditBatch clamps excessive maxParallel down to 4`() = runBlocking {
        val inputs = (1..10).map { input(it) }
        val active = AtomicInteger(0)
        val peak = AtomicInteger(0)

        OfflineLibraryBatchAuditor.auditBatch(
            items = inputs,
            maxParallel = 16,
            ioDispatcher = Dispatchers.IO,
        ) {
            val now = active.incrementAndGet()
            peak.updateAndGet { prev -> maxOf(prev, now) }
            try {
                delay(35)
                report()
            } finally {
                active.decrementAndGet()
            }
        }

        assertTrue("Expected peak concurrency clamped to <= 4, got ${peak.get()}", peak.get() <= 4)
        assertTrue("Expected parallel workers >= 2, got ${peak.get()}", peak.get() >= 2)
    }

    @Test
    fun `auditBatch preserves input ordering despite staggered completion durations`() = runBlocking {
        val inputs = listOf(input(0), input(1), input(2), input(3))

        val summary = OfflineLibraryBatchAuditor.auditBatch(
            items = inputs,
            maxParallel = 4,
            ioDispatcher = Dispatchers.IO,
        ) { item ->
            when (item.songId) {
                "song-0" -> delay(80)
                "song-1" -> delay(10)
                "song-2" -> delay(40)
                else -> delay(5)
            }
            report()
        }

        assertEquals(listOf("song-0", "song-1", "song-2", "song-3"), summary.results.map { it.songId })
    }

    @Test
    fun `auditBatch isolates per-file errors and aggregates mixed verdicts accurately`() = runBlocking {
        val inputs = listOf(
            input(0, "HiRes Master"),
            input(1, "CD Master"),
            input(2, "Upscaled Rip"),
            input(3, "Corrupt Track"),
            input(4, "Fake FLAC"),
            input(5, "Opus Web"),
        )
        val progressEvents = CopyOnWriteArrayList<BatchAuditProgress>()

        val summary = OfflineLibraryBatchAuditor.auditBatch(
            items = inputs,
            maxParallel = 2,
            ioDispatcher = Dispatchers.IO,
            onProgress = { progressEvents.add(it) },
        ) { item ->
            when (item.songId) {
                "song-0" -> report(verdict = "TRUE_LOSSLESS", sampleRate = 96_000, bitDepth = 24, cutoffHz = 44_000f)
                "song-1" -> report(verdict = "TRUE_LOSSLESS", sampleRate = 44_100, bitDepth = 16, cutoffHz = 21_500f)
                "song-2" -> report(verdict = "UPSCALED_LOSSY", sampleRate = 96_000, bitDepth = 24, isTrueLossless = false, cutoffHz = 16_000f)
                "song-3" -> throw IllegalStateException("Corrupt FLAC frame header")
                "song-4" -> report(verdict = "SUSPECTED_TRANSCODE", sampleRate = 44_100, bitDepth = 16, isTrueLossless = false, cutoffHz = 15_800f)
                "song-5" -> report(verdict = "TRUE_LOSSLESS", sampleRate = 48_000, bitDepth = 0, bitrateKbps = 256, codec = "OPUS", container = "OPUS", isTrueLossless = false)
                else -> error("Unexpected item")
            }
        }

        assertEquals(1, summary.counts.genuineHiRes)
        assertEquals(1, summary.counts.genuineCd)
        assertEquals(1, summary.counts.upscaledLossy)
        assertEquals(1, summary.counts.transcoded)
        assertEquals(1, summary.counts.highQualityLossy)
        assertEquals(1, summary.counts.errors)
        assertEquals(6, summary.counts.total)
        assertEquals(3, summary.counts.flaggedCount)

        assertEquals(
            listOf(
                BatchAuditVerdict.GENUINE_HI_RES,
                BatchAuditVerdict.GENUINE_CD,
                BatchAuditVerdict.UPSCALED_LOSSY,
                BatchAuditVerdict.ERROR,
                BatchAuditVerdict.TRANSCODED,
                BatchAuditVerdict.HIGH_QUALITY_LOSSY,
            ),
            summary.results.map { it.verdict },
        )
        assertEquals("Corrupt FLAC frame header", summary.results[3].errorMessage)
        assertEquals(listOf("song-2", "song-3", "song-4"), summary.flaggedTracks.map { it.songId })

        val lastProgress = progressEvents.last()
        assertEquals(6, lastProgress.completed)
        assertEquals(6, lastProgress.total)
        assertEquals(AuditScanPhase.Finished, lastProgress.phase)
    }

    @Test
    fun `auditBatch propagates coroutine cancellation without swallowing it as error`() = runBlocking {
        val started = CompletableDeferred<Unit>()
        val swallowedAsError = AtomicBoolean(false)
        val inputs = listOf(input(0), input(1), input(2))

        val job = launch {
            val summary = OfflineLibraryBatchAuditor.auditBatch(
                items = inputs,
                maxParallel = 2,
                ioDispatcher = Dispatchers.IO,
            ) {
                started.complete(Unit)
                awaitCancellation()
            }
            if (summary.counts.errors > 0) {
                swallowedAsError.set(true)
            }
        }

        started.await()
        job.cancelAndJoin()

        assertEquals(false, swallowedAsError.get())
    }

    @Test
    fun `auditFileWithFallback uses native report first and falls back safely when native unavailable`() = runBlocking {
        val dummyFile = File("sample.flac")
        var fallbackCalled = false

        val nativeResult = OfflineLibraryBatchAuditor.auditFileWithFallback(
            file = dummyFile,
            nativeAudit = { report(verdict = "TRUE_LOSSLESS", sampleRate = 96_000, bitDepth = 24) },
            fallbackAudit = {
                fallbackCalled = true
                null
            },
        )
        assertNotNull(nativeResult)
        assertEquals(false, fallbackCalled)
        assertEquals(BatchAuditVerdict.GENUINE_HI_RES, OfflineLibraryBatchAuditor.classifyVerdict(nativeResult!!))

        val fallbackResult = OfflineLibraryBatchAuditor.auditFileWithFallback(
            file = dummyFile,
            nativeAudit = { throw UnsatisfiedLinkError("libat_uniffi.so missing") },
            fallbackAudit = {
                AcousticAuditReport(
                    verdict = AcousticVerdict.UPSCALED_LOSSY,
                    cutoffHz = 16_200f,
                    rollOffHz = 15_900f,
                    nyquistHz = 48_000f,
                    sampleRate = 96_000,
                    highBandEnergyRatio = 0.0001,
                    isTrueLossless = false,
                )
            },
        )
        assertNotNull(fallbackResult)
        assertEquals(BatchAuditVerdict.UPSCALED_LOSSY, OfflineLibraryBatchAuditor.classifyVerdict(fallbackResult!!))

        val bothFailed = OfflineLibraryBatchAuditor.auditFileWithFallback(
            file = dummyFile,
            nativeAudit = { null },
            fallbackAudit = { null },
        )
        assertNull(bothFailed)
    }

    @Test(expected = CancellationException::class)
    fun `auditFileWithFallback rethrows CancellationException immediately`() = runBlocking {
        OfflineLibraryBatchAuditor.auditFileWithFallback(
            file = File("cancel.flac"),
            nativeAudit = { throw CancellationException("cancelled during native audit") },
            fallbackAudit = { null },
        )
        Unit
    }

    @Test
    fun `auditBatch handles empty input list cleanly`() = runBlocking {
        val progressEvents = mutableListOf<BatchAuditProgress>()
        val summary = OfflineLibraryBatchAuditor.auditBatch(
            items = emptyList(),
            onProgress = { progressEvents.add(it) },
        ) { report() }

        assertEquals(0, summary.counts.total)
        assertTrue(summary.results.isEmpty())
        assertTrue(summary.flaggedTracks.isEmpty())
        assertEquals(AuditScanPhase.Finished, progressEvents.last().phase)
    }
}
