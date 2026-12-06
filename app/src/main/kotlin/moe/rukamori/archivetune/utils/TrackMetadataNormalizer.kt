/*
 * ArchiveTune (2026)
 * © Rukamori — github.com/rukamori
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package moe.rukamori.archivetune.utils

import moe.rukamori.archivetune.db.entities.Artist
import moe.rukamori.archivetune.db.entities.SongWithStats
import java.text.Normalizer

data class CleanedTrackMetadata(
    val title: String,
    val artistDisplay: String,
    val artists: List<String>,
)

object TrackMetadataNormalizer {
    private val UNKNOWN_ARTIST_TOKENS =
        setOf(
            "unknown",
            "unknown artist",
            "<unknown>",
            "various",
            "various artists",
            "none",
            "null",
            "n/a",
            "-",
            "va",
        )

    private val TOPIC_SUFFIX_REGEX =
        Regex("""(?i)\s*[-–—]\s*topic\s*$""")

    private val OFFICIAL_CHANNEL_REGEX =
        Regex("""(?i)\s*(?:[-–—]\s*)?(?:official\s+artist\s+channel|official\s+channel|official\s+music)\s*$""")

    private val VEVO_SUFFIX_REGEX =
        Regex("""(?i)(?:\s*[-–—]?\s*)?vevo\s*$""")

    private val OFFICIAL_DASH_SUFFIX_REGEX =
        Regex("""(?i)\s+[-–—]\s+official\s*$""")

    private val YOUTUBE_TITLE_NOISE_REGEX =
        Regex(
            """(?i)\s*(?:\(|\[)\s*(?:official(?:\s+(?:music|audio|lyric|lyrics))?\s*(?:video|audio|visualizer|mv)|lyrics?(?:\s+video)?|audio\s+only|hd|4k)\s*(?:\)|\])\s*$""",
        )

    private val ARTIST_SPLIT_REGEX =
        Regex("""(?i)\s*(?:,|;|\s+&\s+|\s+(?:feat\.?|ft\.?|featuring)\s+|\s+[×]\s+)\s*""")

    private val COMBINING_MARKS_REGEX = Regex("""\p{M}+""")
    private val WHITESPACE_REGEX = Regex("""\s+""")
    private val DASH_TITLE_SPLIT_REGEX = Regex("""\s+[-–—]\s+""")

    fun isUnknownArtist(raw: String?): Boolean {
        val cleaned = raw?.trim()?.replace(WHITESPACE_REGEX, " ").orEmpty()
        if (cleaned.isBlank()) return true
        return cleaned.lowercase() in UNKNOWN_ARTIST_TOKENS
    }

    fun cleanArtistName(raw: String?): String {
        if (raw.isNullOrBlank()) return ""
        var current = raw.trim().replace(WHITESPACE_REGEX, " ")
        repeat(2) {
            current = current.replace(TOPIC_SUFFIX_REGEX, "").trim()
            current = current.replace(OFFICIAL_CHANNEL_REGEX, "").trim()
            current = current.replace(OFFICIAL_DASH_SUFFIX_REGEX, "").trim()
            val withoutVevo = current.replace(VEVO_SUFFIX_REGEX, "").trim()
            if (withoutVevo.isNotBlank()) {
                current = withoutVevo
            }
        }
        return current.replace(WHITESPACE_REGEX, " ").trim()
    }

    fun normalizeArtistKey(raw: String?): String {
        val cleaned = cleanArtistName(raw)
        if (cleaned.isBlank() || isUnknownArtist(cleaned)) return ""
        val decomposed = Normalizer.normalize(cleaned, Normalizer.Form.NFKD)
        return COMBINING_MARKS_REGEX
            .replace(decomposed, "")
            .replace(WHITESPACE_REGEX, " ")
            .trim()
            .lowercase()
    }

    fun splitArtists(rawArtist: String?): List<String> {
        if (rawArtist.isNullOrBlank()) return emptyList()
        val seen = LinkedHashMap<String, String>()
        rawArtist
            .split(ARTIST_SPLIT_REGEX)
            .forEach { part ->
                val cleaned = cleanArtistName(part)
                if (!isUnknownArtist(cleaned)) {
                    val key = normalizeArtistKey(cleaned)
                    if (key.isNotEmpty()) {
                        val existing = seen[key]
                        seen[key] = if (existing == null) cleaned else preferDisplayCase(existing, cleaned)
                    }
                }
            }
        return seen.values.toList()
    }

    fun preferDisplayCase(
        first: String,
        second: String,
    ): String {
        val a = cleanArtistName(first)
        val b = cleanArtistName(second)
        if (a.isBlank()) return b
        if (b.isBlank()) return a

        fun score(value: String): Int {
            val hasUpper = value.any { it.isUpperCase() }
            val hasLower = value.any { it.isLowerCase() }
            val mixedBonus = if (hasUpper && hasLower) 100 else 0
            val allCapsPenalty = if (value.length > 2 && value == value.uppercase()) -20 else 0
            val allLowerPenalty = if (value == value.lowercase()) -10 else 0
            return mixedBonus + allCapsPenalty + allLowerPenalty + value.length
        }

        return if (score(b) > score(a)) b else a
    }

    fun cleanTrackTitle(rawTitle: String?): String {
        var cleaned = rawTitle?.trim()?.replace(WHITESPACE_REGEX, " ").orEmpty()
        if (cleaned.isBlank()) return ""
        repeat(2) {
            val next = cleaned.replace(YOUTUBE_TITLE_NOISE_REGEX, "").trim()
            if (next.isNotBlank()) cleaned = next
        }
        return cleaned
    }

    fun cleanTrackTitleAndArtist(
        rawTitle: String?,
        rawArtist: String?,
        fallbackId: String? = null,
    ): CleanedTrackMetadata {
        var title = cleanTrackTitle(rawTitle)
        var artists = splitArtists(rawArtist)

        val dashMatch = DASH_TITLE_SPLIT_REGEX.find(title)
        if (dashMatch != null) {
            val leftArtist = title.substring(0, dashMatch.range.first).trim()
            val rightTitle = title.substring(dashMatch.range.last + 1).trim()
            if (rightTitle.isNotBlank() && !isUnknownArtist(leftArtist)) {
                val parsedArtists = splitArtists(leftArtist)
                if (artists.isEmpty()) {
                    artists = parsedArtists
                    title = cleanTrackTitle(rightTitle)
                } else {
                    val primaryKeys = artists.map(::normalizeArtistKey).toSet()
                    if (parsedArtists.isNotEmpty() && parsedArtists.any { normalizeArtistKey(it) in primaryKeys }) {
                        // Title starts with "Artist - Track" redundantly; strip leading artist prefix.
                        title = cleanTrackTitle(rightTitle)
                    }
                }
            }
        }

        if (title.isBlank() && !fallbackId.isNullOrBlank()) {
            title = fallbackId
        }
        val artistDisplay = artists.joinToString(", ")
        return CleanedTrackMetadata(
            title = title,
            artistDisplay = artistDisplay,
            artists = artists,
        )
    }

    fun deduplicateArtists(artists: List<Artist>): List<Artist> {
        if (artists.isEmpty()) return emptyList()
        val grouped = LinkedHashMap<String, MutableList<Artist>>()
        for (artist in artists) {
            val cleanedName = cleanArtistName(artist.artist.name)
            if (isUnknownArtist(cleanedName)) continue
            val key = normalizeArtistKey(cleanedName).ifEmpty { artist.artist.id }
            grouped.getOrPut(key) { mutableListOf() }.add(artist)
        }

        return grouped.values
            .map { group ->
                val best =
                    group.sortedWith(
                        compareByDescending<Artist> { it.artist.isYouTubeArtist && !it.artist.thumbnailUrl.isNullOrBlank() }
                            .thenByDescending { !it.artist.thumbnailUrl.isNullOrBlank() }
                            .thenByDescending { it.artist.isYouTubeArtist }
                            .thenByDescending { it.timeListened ?: 0 }
                            .thenByDescending { it.songCount },
                    ).first()
                val preferredName =
                    group
                        .map { cleanArtistName(it.artist.name) }
                        .filter { it.isNotBlank() }
                        .reduceOrNull(::preferDisplayCase)
                        ?: best.artist.name
                val mergedSongCount = group.sumOf { it.songCount }
                val mergedTimeListened = group.sumOf { it.timeListened ?: 0 }
                val bestThumbnail = group.firstNotNullOfOrNull { it.artist.thumbnailUrl?.takeIf(String::isNotBlank) }
                best.copy(
                    artist =
                        best.artist.copy(
                            name = preferredName,
                            thumbnailUrl = bestThumbnail ?: best.artist.thumbnailUrl,
                        ),
                    songCount = mergedSongCount,
                    timeListened = mergedTimeListened,
                )
            }.sortedWith(
                compareByDescending<Artist> { it.timeListened ?: 0 }
                    .thenByDescending { it.songCount }
                    .thenBy { it.artist.name.lowercase() },
            )
    }

    fun normalizeSongWithStats(
        songWithStats: SongWithStats,
        artistNames: List<String>,
    ): Pair<SongWithStats, String> {
        val rawArtists = artistNames.joinToString(", ")
        val cleaned = cleanTrackTitleAndArtist(songWithStats.title, rawArtists, songWithStats.id)
        return songWithStats.copy(title = cleaned.title) to cleaned.artistDisplay
    }
}
