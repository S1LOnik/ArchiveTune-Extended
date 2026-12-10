/*
 * ArchiveTune (2026)
 * © Rukamori — github.com/rukamori
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package moe.rukamori.archivetune.downloads

import org.junit.Assert.assertEquals
import org.junit.Test

class ExportPathTemplateTest {
    @Test
    fun `default template formats full path with zero-padded track number`() {
        val result =
            ExportPathTemplate.formatRelativePath(
                template = null,
                metadata =
                    TrackPathMetadata(
                        artist = "Pink Floyd",
                        album = "The Dark Side of the Moon",
                        title = "Time",
                        trackNumber = 4,
                        extension = "flac",
                    ),
            )

        assertEquals(
            "Music/ArchiveTune/Pink Floyd/The Dark Side of the Moon/04 - Time.flac",
            result.fullRelativePath,
        )
        assertEquals(
            listOf("Music", "ArchiveTune", "Pink Floyd", "The Dark Side of the Moon"),
            result.directorySegments,
        )
        assertEquals(
            "Music/ArchiveTune/Pink Floyd/The Dark Side of the Moon",
            result.mediaStoreRelativeDirectory,
        )
        assertEquals("04 - Time.flac", result.fileName)
        assertEquals("flac", result.extension)
    }

    @Test
    fun `sanitizes illegal filesystem characters and traversal dots`() {
        val result =
            ExportPathTemplate.formatRelativePath(
                template = ExportPathTemplate.DEFAULT_TEMPLATE,
                metadata =
                    TrackPathMetadata(
                        artist = "AC/DC: Live?",
                        album = "..\\Best*Of<2026>|\"Vol.1\"..",
                        title = "Thunder/Struck: Remix",
                        trackNumber = 12,
                        extension = ".FLAC",
                    ),
            )

        assertEquals(
            "Music/ArchiveTune/AC_DC_ Live_/_Best_Of_2026___Vol.1_/12 - Thunder_Struck_ Remix.flac",
            result.fullRelativePath,
        )
        assertEquals("flac", result.extension)
    }

    @Test
    fun `handles missing optional metadata with safe fallbacks`() {
        val result =
            ExportPathTemplate.formatRelativePath(
                template = "{AlbumArtist}/{Year}/{DiscNumber}-{TrackNumber} {Title}.{Ext}",
                metadata =
                    TrackPathMetadata(
                        title = "   ",
                        artist = null,
                        albumArtist = null,
                        album = null,
                        trackNumber = null,
                        discNumber = null,
                        year = null,
                        songId = "ytm:abc123",
                        extension = "opus",
                    ),
            )

        assertEquals("1-00 ytm_abc123.opus", result.fileName)
        assertEquals(listOf("Unknown Artist", "Unknown Year"), result.directorySegments)
        assertEquals("Music/Unknown Artist/Unknown Year", result.mediaStoreRelativeDirectory)
    }

    @Test
    fun `normalizes extension when template hardcodes flac for lossy track`() {
        val result =
            ExportPathTemplate.formatRelativePath(
                template = ExportPathTemplate.DEFAULT_TEMPLATE,
                metadata =
                    TrackPathMetadata(
                        artist = "Artist",
                        album = "Album",
                        title = "Track",
                        trackNumber = 1,
                        extension = "opus",
                    ),
            )

        assertEquals("01 - Track.opus", result.fileName)
        assertEquals("Music/ArchiveTune/Artist/Album/01 - Track.opus", result.fullRelativePath)
    }

    @Test
    fun `safDirectorySegments strips duplicate root folder names`() {
        val formatted =
            ExportPathTemplate.formatRelativePath(
                template = ExportPathTemplate.DEFAULT_TEMPLATE,
                metadata =
                    TrackPathMetadata(
                        artist = "Artist",
                        album = "Album",
                        title = "Track",
                        trackNumber = 3,
                    ),
            )

        assertEquals(
            listOf("ArchiveTune", "Artist", "Album"),
            ExportPathTemplate.safDirectorySegments(formatted, pickedTreeDisplayName = "Music"),
        )
        assertEquals(
            listOf("Artist", "Album"),
            ExportPathTemplate.safDirectorySegments(formatted, pickedTreeDisplayName = "ArchiveTune"),
        )
        assertEquals(
            listOf("Music", "ArchiveTune", "Artist", "Album"),
            ExportPathTemplate.safDirectorySegments(formatted, pickedTreeDisplayName = "SDCard"),
        )
    }
}
