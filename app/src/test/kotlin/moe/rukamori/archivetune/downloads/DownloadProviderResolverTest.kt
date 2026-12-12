/*
 * ArchiveTune (2026)
 * © Rukamori — github.com/rukamori
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package moe.rukamori.archivetune.downloads

import moe.rukamori.archivetune.constants.DownloadSource
import moe.rukamori.archivetune.constants.TargetQualityCeiling
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DownloadProviderResolverTest {
    @Test
    fun `default priority is Qobuz Tidal Deezer YouTube Music`() {
        assertEquals(
            listOf(
                DownloadSource.QOBUZ,
                DownloadSource.TIDAL,
                DownloadSource.DEEZER,
                DownloadSource.YOUTUBE_MUSIC,
            ),
            DownloadProviderResolver.buildPriorityOrder(null),
        )
    }

    @Test
    fun `exact lossless follows configured order and rejects unverified quality`() {
        val visited = mutableListOf<DownloadSource>()
        val order = DownloadProviderResolver.buildPriorityOrder(null)
        val ceiling = TargetQualityCeiling.CD_FLAC_16
        val result = DownloadProviderResolver.selectExactLossless(order, ceiling) { source ->
            visited += source
            val codec = if (source == DownloadSource.QOBUZ) "mp3" else "flac"
            DownloadProviderResolver.classifyStream(
                sourceProvider = source.name,
                targetCeiling = ceiling,
                uri = "https://example.invalid/audio.$codec",
                mimeType = if (codec == "flac") "audio/flac" else "audio/mpeg",
                codecs = codec,
                bitrateBps = 900_000,
                sampleRate = if (source == DownloadSource.TIDAL) 96_000 else 44_100,
                bitDepth = 16,
                contentLength = 12_000_000L,
            )
        }

        assertEquals(DownloadSource.DEEZER.name, result?.sourceProvider)
        assertEquals(listOf(DownloadSource.QOBUZ, DownloadSource.TIDAL, DownloadSource.DEEZER), visited)
    }

    @Test
    fun `exact lossless respects custom order and leaves other providers to fallback`() {
        val visited = mutableListOf<DownloadSource>()
        val order = listOf(DownloadSource.TIDAL, DownloadSource.YOUTUBE_MUSIC, DownloadSource.QOBUZ)
        val result = DownloadProviderResolver.selectExactLossless(order, TargetQualityCeiling.HI_RES_24) {
            visited += it
            null
        }
        assertNull(result)
        assertEquals(listOf(DownloadSource.TIDAL, DownloadSource.QOBUZ), visited)
        assertNull(DownloadProviderResolver.selectExactLossless(order, TargetQualityCeiling.LOSSY) {
            error("Lossy ceiling should not attempt a lossless lookup")
        })
    }

    @Test
    fun `quality ceiling and downgrade distinguish measured and unknown bit depth`() {
        val cd = TargetQualityCeiling.CD_FLAC_16
        val hiRes = TargetQualityCeiling.HI_RES_24

        assertTrue(DownloadProviderResolver.exceedsCeiling(cd, true, 48_000, 16))
        assertTrue(DownloadProviderResolver.exceedsCeiling(cd, true, 44_100, 24))
        assertTrue(DownloadProviderResolver.exceedsCeiling(hiRes, true, 96_000, 32))
        assertTrue(DownloadProviderResolver.exceedsCeiling(TargetQualityCeiling.LOSSY, true, 44_100, 16))
        assertFalse(DownloadProviderResolver.exceedsCeiling(cd, true, 44_100, null))
        assertTrue(DownloadProviderResolver.isDowngrade(hiRes, true, 44_100, 16))
        assertFalse(DownloadProviderResolver.isDowngrade(hiRes, true, 96_000, 24))
    }

    @Test
    fun `classifyStream detects fMP4 DASH FLAC and Native FLAC cleanly without downgrade`() {
        val dashFlac =
            DownloadProviderResolver.classifyStream(
                sourceProvider = "Tidal",
                targetCeiling = TargetQualityCeiling.HI_RES_24,
                uri = "https://example.invalid/audio.mp4",
                mimeType = "audio/mp4",
                codecs = "mp41dashcmfc.flac",
                bitrateBps = 2_400_000,
                sampleRate = 96_000,
                bitDepth = 24,
                contentLength = 42_000_000L,
            )

        assertEquals("fMP4/DASH", dashFlac.container)
        assertEquals("FLAC", dashFlac.normalizedCodec)
        assertTrue(dashFlac.isLossless)
        assertFalse(dashFlac.isDowngraded)
        assertNull(dashFlac.downgradeReason)
        assertEquals(24, dashFlac.bitDepth)
        assertEquals(96_000, dashFlac.sampleRate)

        val nativeFlac =
            DownloadProviderResolver.classifyStream(
                sourceProvider = "Qobuz",
                targetCeiling = TargetQualityCeiling.CD_FLAC_16,
                uri = "https://example.invalid/track.flac",
                mimeType = "audio/flac",
                codecs = "flac",
                bitrateBps = 900_000,
                sampleRate = 44_100,
                bitDepth = 16,
                contentLength = 25_000_000L,
            )

        assertEquals("Native FLAC", nativeFlac.container)
        assertTrue(nativeFlac.isLossless)
        assertFalse(nativeFlac.isDowngraded)
    }

    @Test
    fun `classifyStream forbids silent downgrade when lossless ceiling resolves lossy`() {
        val lossyUnderFlacCeiling =
            DownloadProviderResolver.classifyStream(
                sourceProvider = "YouTube Music",
                targetCeiling = TargetQualityCeiling.CD_FLAC_16,
                uri = "https://example.invalid/audio.webm",
                mimeType = "audio/webm",
                codecs = "opus",
                bitrateBps = 135_000,
                sampleRate = 48_000,
                bitDepth = null,
                contentLength = 4_200_000L,
            )

        assertEquals("Opus", lossyUnderFlacCeiling.container)
        assertEquals("OPUS", lossyUnderFlacCeiling.normalizedCodec)
        assertFalse(lossyUnderFlacCeiling.isLossless)
        assertTrue(lossyUnderFlacCeiling.isDowngraded)
        assertNotNull(lossyUnderFlacCeiling.downgradeReason)
        assertTrue(lossyUnderFlacCeiling.downgradeReason!!.contains("CD FLAC 16/44.1"))
        assertTrue(lossyUnderFlacCeiling.downgradeReason!!.contains("YouTube Music"))

        val intentionalLossy =
            DownloadProviderResolver.classifyStream(
                sourceProvider = "YouTube Music",
                targetCeiling = TargetQualityCeiling.LOSSY,
                uri = "https://example.invalid/audio.webm",
                mimeType = "audio/webm",
                codecs = "opus",
                bitrateBps = 135_000,
                sampleRate = 48_000,
                bitDepth = null,
                contentLength = 4_200_000L,
            )

        assertFalse(intentionalLossy.isLossless)
        assertFalse(intentionalLossy.isDowngraded)
        assertNull(intentionalLossy.downgradeReason)
    }

    @Test
    fun `resolveFromPriorityOrder prefers later lossless provider over earlier lossy fallback`() {
        val visited = mutableListOf<DownloadSource>()
        val result =
            DownloadProviderResolver.resolveFromPriorityOrder(
                priorityOrder =
                    listOf(
                        DownloadSource.QOBUZ,
                        DownloadSource.TIDAL,
                        DownloadSource.DEEZER,
                        DownloadSource.YOUTUBE_MUSIC,
                    ),
                targetCeiling = TargetQualityCeiling.CD_FLAC_16,
                resolveCandidate = { source, ceiling ->
                    visited += source
                    when (source) {
                        DownloadSource.QOBUZ ->
                            DownloadProviderResolver.classifyStream(
                                sourceProvider = "Qobuz",
                                targetCeiling = ceiling,
                                uri = "https://example.invalid/qobuz.m4a",
                                mimeType = "audio/mp4",
                                codecs = "mp4a.40.2",
                                bitrateBps = 320_000,
                                sampleRate = 44_100,
                                bitDepth = null,
                                contentLength = 8_000_000L,
                            )

                        DownloadSource.TIDAL ->
                            DownloadProviderResolver.classifyStream(
                                sourceProvider = "Tidal",
                                targetCeiling = ceiling,
                                uri = "https://example.invalid/tidal.flac",
                                mimeType = "audio/flac",
                                codecs = "flac",
                                bitrateBps = 960_000,
                                sampleRate = 44_100,
                                bitDepth = 16,
                                contentLength = 28_000_000L,
                            )

                        else -> null
                    }
                },
                resolveYtmFallback = { error("Should not fall back when Tidal succeeded") },
            )

        assertNotNull(result)
        assertEquals("Tidal", result!!.sourceProvider)
        assertTrue(result.isLossless)
        assertFalse(result.isDowngraded)
        assertEquals(listOf(DownloadSource.QOBUZ, DownloadSource.TIDAL), visited)
    }

    @Test
    fun `resolveFromPriorityOrder returns flagged lossy candidate when no provider supplies FLAC`() {
        val result =
            DownloadProviderResolver.resolveFromPriorityOrder(
                priorityOrder = listOf(DownloadSource.QOBUZ, DownloadSource.TIDAL, DownloadSource.YOUTUBE_MUSIC),
                targetCeiling = TargetQualityCeiling.HI_RES_24,
                resolveCandidate = { source, ceiling ->
                    if (source == DownloadSource.QOBUZ) {
                        DownloadProviderResolver.classifyStream(
                            sourceProvider = "Qobuz",
                            targetCeiling = ceiling,
                            uri = "https://example.invalid/qobuz.mp3",
                            mimeType = "audio/mpeg",
                            codecs = "mp3",
                            bitrateBps = 320_000,
                            sampleRate = 44_100,
                            bitDepth = null,
                            contentLength = 7_500_000L,
                        )
                    } else {
                        null
                    }
                },
                resolveYtmFallback = { null },
            )

        assertNotNull(result)
        assertEquals("Qobuz", result!!.sourceProvider)
        assertEquals("MP3", result.normalizedCodec)
        assertFalse(result.isLossless)
        assertTrue(result.isDowngraded)
    }
}
