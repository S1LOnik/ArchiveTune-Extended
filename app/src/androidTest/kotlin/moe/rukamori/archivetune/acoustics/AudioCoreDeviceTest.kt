/*
 * ArchiveTune (2026)
 * © Rukamori — github.com/rukamori
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package moe.rukamori.archivetune.acoustics

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import kotlin.io.path.createTempDirectory

@RunWith(AndroidJUnit4::class)
class AudioCoreDeviceTest {
    @Test
    fun packagedCoreRemuxesAndAnalyzesFragmentedFlac() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val directory = createTempDirectory(instrumentation.targetContext.cacheDir.toPath(), "audio-core-test").toFile()
        try {
            val input = File(directory, "two-tone.mp4")
            val output = File(directory, "two-tone.flac")
            // One second of 440 Hz and 15 kHz tones, encoded as mono 16-bit FLAC.
            instrumentation.context.assets.open("acoustics/two-tone-fmp4.mp4").use { asset ->
                input.outputStream().use { asset.copyTo(it) }
            }

            val remux = requireNotNull(AudioCoreBridge.remuxFmp4ToFlac(input.path, output.path))
            assertFalse(remux.wasAlreadyFlac)
            assertEquals(48_000L, remux.totalSamples)
            assertTrue(remux.frameCount > 1)

            val integrity = requireNotNull(AudioCoreBridge.verifyFlacIntegrity(output.path))
            assertTrue(integrity.errorMessage, integrity.valid)
            assertEquals(48_000L, integrity.decodedTotalSamples)
            assertEquals(0, integrity.crcMismatches)

            val audit = requireNotNull(AudioCoreBridge.auditFile(output.path))
            assertEquals(48_000, audit.sampleRate)
            assertEquals(16, audit.bitDepth)
            assertTrue(audit.verdict.isNotBlank())

            val full = requireNotNull(AudioCoreBridge.generateSpectrogram(output.path, width = 64, height = 40))
            val zoom = requireNotNull(
                AudioCoreBridge.generateSpectrogram(output.path, width = 64, height = 40, zoomHighBand = true),
            )
            assertEquals(0f, full.minFreqHz, 0.1f)
            assertEquals(24_000f, full.maxFreqHz, 0.1f)
            assertEquals(10_000f, zoom.minFreqHz, 0.1f)
            assertEquals(22_050f, zoom.maxFreqHz, 0.1f)
            for (spectrogram in listOf(full, zoom)) {
                assertEquals(64, spectrogram.width)
                assertEquals(40, spectrogram.height)
                assertEquals(64 * 40, spectrogram.pixels.size)
                assertTrue(spectrogram.pixels.any { it != spectrogram.pixels.first() })
            }
        } finally {
            directory.deleteRecursively()
        }
    }
}
