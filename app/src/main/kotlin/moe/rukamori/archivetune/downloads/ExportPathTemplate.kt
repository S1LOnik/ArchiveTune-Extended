/*
 * ArchiveTune (2026)
 * © Rukamori — github.com/rukamori
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package moe.rukamori.archivetune.downloads

data class TrackPathMetadata(
    val title: String,
    val artist: String? = null,
    val albumArtist: String? = null,
    val album: String? = null,
    val trackNumber: Int? = null,
    val discNumber: Int? = null,
    val year: Int? = null,
    val songId: String = "track",
    val extension: String = "flac",
)

data class FormattedExportPath(
    val fullRelativePath: String,
    val directorySegments: List<String>,
    val mediaStoreRelativeDirectory: String,
    val fileName: String,
    val extension: String,
)

/**
 * Formats and sanitizes configurable export path templates for MediaStore and SAF.
 */
object ExportPathTemplate {
    const val DEFAULT_TEMPLATE = "Music/ArchiveTune/{Artist}/{Album}/{TrackNumber} - {Title}.flac"
    private const val MAX_SEGMENT_CHARS = 120
    private val ILLEGAL_CHARS_REGEX = Regex("[\\\\/:*?\"<>|\\u0000-\\u001F]")
    private val WHITESPACE_RUN_REGEX = Regex("\\s+")
    private val KNOWN_AUDIO_EXTENSIONS = setOf("flac", "m4a", "mp4", "opus", "ogg", "mp3", "webm", "wav")

    fun formatRelativePath(
        template: String?,
        metadata: TrackPathMetadata,
    ): FormattedExportPath {
        val rawTemplate = template?.trim()?.takeIf { it.isNotEmpty() } ?: DEFAULT_TEMPLATE
        val normalizedExt =
            metadata.extension
                .trim()
                .trimStart('.')
                .lowercase()
                .ifEmpty { "flac" }

        val safeArtist = sanitizeSegment(metadata.artist, "Unknown Artist")
        val safeAlbumArtist = sanitizeSegment(metadata.albumArtist ?: metadata.artist, safeArtist)
        val safeAlbum = sanitizeSegment(metadata.album, "Unknown Album")
        val safeTitle = sanitizeSegment(metadata.title, sanitizeSegment(metadata.songId, "Unknown Track"))
        val trackFormatted =
            metadata.trackNumber
                ?.takeIf { it > 0 }
                ?.let { it.toString().padStart(2, '0') }
                ?: "00"
        val discFormatted =
            metadata.discNumber
                ?.takeIf { it > 0 }
                ?.toString()
                ?: "1"
        val yearFormatted =
            metadata.year
                ?.takeIf { it > 0 }
                ?.toString()
                ?: "Unknown Year"

        val expanded =
            rawTemplate
                .replace('\\', '/')
                .replaceToken("{Artist}", safeArtist)
                .replaceToken("{AlbumArtist}", safeAlbumArtist)
                .replaceToken("{Album}", safeAlbum)
                .replaceToken("{Title}", safeTitle)
                .replaceToken("{TrackNumber}", trackFormatted)
                .replaceToken("{DiscNumber}", discFormatted)
                .replaceToken("{Year}", yearFormatted)
                .replaceToken("{Ext}", normalizedExt)

        val rawParts = expanded.split('/').filter { it.isNotBlank() && it != "." && it != ".." }
        val filePartRaw = rawParts.lastOrNull() ?: "$trackFormatted - $safeTitle.$normalizedExt"
        val dirSegments =
            if (rawParts.size > 1) {
                rawParts.dropLast(1).map { sanitizeSegment(it, "ArchiveTune") }
            } else {
                listOf("Music", "ArchiveTune")
            }

        val finalFileName = normalizeFileExtension(filePartRaw, normalizedExt, safeTitle)
        val mediaStoreDir = ensureMediaStoreDirectory(dirSegments)
        val fullRelativePath =
            (dirSegments + finalFileName).joinToString("/")

        return FormattedExportPath(
            fullRelativePath = fullRelativePath,
            directorySegments = dirSegments,
            mediaStoreRelativeDirectory = mediaStoreDir,
            fileName = finalFileName,
            extension = normalizedExt,
        )
    }

    /**
     * Returns directory segments relative to a SAF tree root.
     * If the picked tree root is already `Music` or `ArchiveTune`, overlapping prefix segments
     * are stripped so files do not end up at `Music/Music/ArchiveTune/...`.
     */
    fun safDirectorySegments(
        formatted: FormattedExportPath,
        pickedTreeDisplayName: String? = null,
    ): List<String> {
        val segments = formatted.directorySegments.toMutableList()
        val picked = pickedTreeDisplayName?.trim()?.lowercase().orEmpty()
        if (segments.isNotEmpty() && picked == segments.first().lowercase()) {
            segments.removeAt(0)
        } else if (segments.size >= 2 && picked == "archivetune" && segments[0].equals("Music", ignoreCase = true) &&
            segments[1].equals("ArchiveTune", ignoreCase = true)
        ) {
            segments.removeAt(0)
            segments.removeAt(0)
        }
        return segments
    }

    fun sanitizeSegment(
        raw: String?,
        fallback: String = "Unknown",
    ): String {
        val sanitized =
            raw.orEmpty()
                .replace(ILLEGAL_CHARS_REGEX, "_")
                .replace(WHITESPACE_RUN_REGEX, " ")
                .trim(' ', '.')
        if (sanitized.isEmpty() || sanitized == "." || sanitized == "..") {
            return fallback
        }
        return if (sanitized.length > MAX_SEGMENT_CHARS) {
            sanitized.take(MAX_SEGMENT_CHARS).trim(' ', '.').ifEmpty { fallback }
        } else {
            sanitized
        }
    }

    private fun String.replaceToken(
        token: String,
        value: String,
    ): String {
        val regex = Regex(Regex.escape(token), RegexOption.IGNORE_CASE)
        return regex.replace(this, Regex.escapeReplacement(value))
    }

    private fun normalizeFileExtension(
        rawFileName: String,
        targetExtension: String,
        fallbackBase: String,
    ): String {
        val dotIndex = rawFileName.lastIndexOf('.')
        val existingExt =
            if (dotIndex > 0 && dotIndex < rawFileName.length - 1) {
                rawFileName.substring(dotIndex + 1).lowercase()
            } else {
                null
            }
        val baseRaw =
            if (existingExt != null && existingExt in KNOWN_AUDIO_EXTENSIONS) {
                rawFileName.substring(0, dotIndex)
            } else {
                rawFileName
            }
        val sanitizedBase = sanitizeSegment(baseRaw, fallbackBase)
        return "$sanitizedBase.$targetExtension"
    }

    private fun ensureMediaStoreDirectory(segments: List<String>): String {
        if (segments.isEmpty()) return "Music/ArchiveTune"
        val first = segments.first()
        return if (first.equals("Music", ignoreCase = true) ||
            first.equals("Downloads", ignoreCase = true) ||
            first.equals("Download", ignoreCase = true)
        ) {
            segments.joinToString("/")
        } else {
            (listOf("Music") + segments).joinToString("/")
        }
    }
}
