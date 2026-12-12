/*
 * ArchiveTune (2026)
 * © Rukamori — github.com/rukamori
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package moe.rukamori.archivetune.acoustics

import moe.rukamori.archivetune.db.entities.TrackAuditEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AuditBadgeAndSpectrogramTest {
    @Test
    fun `badge formatter renders verified FLAC badge`() {
        val badge =
            AuditBadgeFormatter.format(
                TrackAuditEntity(
                    songId = "song-1",
                    container = "Native FLAC",
                    codec = "FLAC",
                    bitDepth = 16,
                    sampleRate = 44_100,
                    verdict = "TRUE_LOSSLESS",
                    isFlacVerified = true,
                ),
            )

        assertNotNull(badge)
        assertEquals("FLAC 16/44.1 · Verified", badge!!.label)
        assertEquals(AuditBadgeTone.VERIFIED, badge.tone)
    }

    @Test
    fun `badge formatter renders cutoff warning for upscaled lossy track`() {
        val badge =
            AuditBadgeFormatter.format(
                TrackAuditEntity(
                    songId = "song-2",
                    container = "Native FLAC",
                    codec = "FLAC",
                    bitDepth = 16,
                    sampleRate = 44_100,
                    verdict = "UPSCALED_LOSSY",
                    cutoffHz = 16_000.0,
                    reason = "Sharp spectral shelf near 16 kHz",
                ),
            )

        assertNotNull(badge)
        assertEquals("FLAC · Cutoff 16 kHz", badge!!.label)
        assertEquals(AuditBadgeTone.WARNING, badge.tone)
    }

    @Test
    fun `failed FLAC integrity outranks a previously cached acoustic verdict`() {
        val badge = AuditBadgeFormatter.format(
            TrackAuditEntity(
                songId = "damaged",
                container = "Native FLAC",
                verdict = "TRUE_LOSSLESS",
                isFlacVerified = false,
                integrityStatus = "FAILED: Duration mismatch",
            ),
        )!!

        assertEquals("FLAC · Verification failed", badge.label)
        assertEquals("Duration mismatch", badge.shortDetail)
        assertEquals(AuditBadgeTone.WARNING, badge.tone)
    }

    @Test
    fun `badge formatter prioritizes downgrade badge over codec defaults`() {
        val downgraded =
            AuditBadgeFormatter.format(
                TrackAuditEntity(
                    songId = "song-3",
                    container = "Opus",
                    codec = "OPUS",
                    bitrateKbps = 132,
                    isDowngraded = true,
                    downgradeReason = "Requested CD FLAC 16/44.1",
                    verdict = "HIGH_QUALITY_LOSSY",
                ),
            )

        assertNotNull(downgraded)
        assertEquals("OPUS · Downgraded", downgraded!!.label)
        assertEquals(AuditBadgeTone.DOWNGRADED, downgraded.tone)
        assertEquals("132 kbps", downgraded.shortDetail)

        val intentionalLossy =
            AuditBadgeFormatter.format(
                TrackAuditEntity(
                    songId = "song-4",
                    container = "Opus",
                    codec = "OPUS",
                    bitrateKbps = 132,
                    isDowngraded = false,
                    verdict = "HIGH_QUALITY_LOSSY",
                ),
            )

        assertNotNull(intentionalLossy)
        assertEquals("Lossy · Opus", intentionalLossy!!.label)
        assertEquals(AuditBadgeTone.LOSSY, intentionalLossy.tone)
    }

    @Test
    fun `badge formatter returns null when entity is null or unpopulated`() {
        assertNull(AuditBadgeFormatter.format(null))
        assertNull(AuditBadgeFormatter.format(TrackAuditEntity(songId = "empty")))
    }

    @Test
    fun `spectrogram colormap maps silence to near-black and peak to bright cream`() {
        val silenceArgb = SpectrogramRenderer.argbForIntensity(0)
        val peakArgb = SpectrogramRenderer.argbForIntensity(255)
        val midArgb = SpectrogramRenderer.argbForIntensity(128)

        assertEquals(0xFF000004.toInt(), silenceArgb)
        assertEquals(0xFFFCFDBF.toInt(), peakArgb)
        assertEquals(silenceArgb, SpectrogramRenderer.argbForIntensity(-10))
        assertEquals(peakArgb, SpectrogramRenderer.argbForIntensity(400))

        // Mid-intensity should sit in the crimson/magenta transition band with non-zero luminance.
        val midRed = (midArgb ushr 16) and 0xFF
        val midBlue = midArgb and 0xFF
        assertTrue(midRed > 0x40 && midBlue > 0x40)
    }

    @Test
    fun `renderArgbPixels pads short arrays and colorbar puts max energy at top`() {
        val pixels = SpectrogramRenderer.renderArgbPixels(2, 2, byteArrayOf(0, 255.toByte()))
        assertEquals(4, pixels.size)
        assertEquals(SpectrogramRenderer.argbForIntensity(0), pixels[0])
        assertEquals(SpectrogramRenderer.argbForIntensity(255), pixels[1])
        assertEquals(SpectrogramRenderer.argbForIntensity(0), pixels[2])
        assertEquals(SpectrogramRenderer.argbForIntensity(0), pixels[3])

        val bar = SpectrogramRenderer.colorbarArgbPixels(height = 64)
        assertEquals(64, bar.size)
        assertEquals(SpectrogramRenderer.argbForIntensity(255), bar.first())
        assertEquals(SpectrogramRenderer.argbForIntensity(0), bar.last())

        val ticks = SpectrogramRenderer.frequencyTicks(10_000f, 22_000f, tickCount = 5)
        assertEquals(5, ticks.size)
        assertEquals("22.0 kHz", ticks.first().second)
        assertEquals("10.0 kHz", ticks.last().second)
    }
}
