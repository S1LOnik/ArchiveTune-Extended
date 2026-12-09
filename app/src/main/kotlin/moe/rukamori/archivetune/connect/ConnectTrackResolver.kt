package moe.rukamori.archivetune.connect

import java.util.Locale
import kotlin.math.abs
import moe.rukamori.archivetune.innertube.YouTube
import moe.rukamori.archivetune.innertube.models.SongItem
import moe.rukamori.archivetune.models.MediaMetadata
import moe.rukamori.archivetune.models.toMediaMetadata

/**
 * Resolves remote [ConnectTrack] items (such as Spotify tracks received via Connect handoff)
 * into playable YouTube Music [MediaMetadata] items with valid 11-character YouTube video IDs.
 */
class ConnectTrackResolver(
    private val searchSongs: suspend (String) -> Result<List<SongItem>> = { query ->
        YouTube.search(
            query = query,
            filter = YouTube.SearchFilter.FILTER_SONG,
            useAccountContext = false,
        ).map { result -> result.items.filterIsInstance<SongItem>() }
    },
    private val searchFallback: suspend (String) -> Result<List<SongItem>> = { query ->
        YouTube.search(
            query = query,
            filter = YouTube.SearchFilter.FILTER_VIDEO,
            useAccountContext = false,
        ).map { result -> result.items.filterIsInstance<SongItem>() }
    },
) {
    suspend fun resolveToMediaMetadata(track: ConnectTrack): MediaMetadata? {
        if (hasValidYouTubeId(track)) {
            return track.toMediaMetadata()
        }

        val song = resolveToSongItem(track) ?: return null
        if (!isValidYouTubeVideoId(song.id)) return null

        val metadata = song.toMediaMetadata()
        return if (metadata.thumbnailUrl.isNullOrBlank() && !track.thumbnailUrl.isNullOrBlank()) {
            metadata.copy(thumbnailUrl = track.thumbnailUrl)
        } else {
            metadata
        }
    }

    suspend fun resolveToSongItem(track: ConnectTrack): SongItem? {
        val cleanTitle = track.title.trim()
        val cleanArtist = track.artist.trim()
        val primaryQuery = listOf(cleanTitle, cleanArtist).filter { it.isNotBlank() }.joinToString(" ")
        if (primaryQuery.isBlank()) return null

        val candidates = mutableListOf<SongItem>()
        val songResults = searchSongs(primaryQuery).getOrNull().orEmpty().filter { isValidYouTubeVideoId(it.id) }
        candidates.addAll(songResults)

        val bestFromPrimary = pickBestCandidate(track, candidates)
        if (bestFromPrimary != null) {
            return bestFromPrimary
        }

        if (cleanArtist.isNotBlank() && cleanTitle.isNotBlank() && cleanTitle != primaryQuery) {
            val titleOnlySongs = searchSongs(cleanTitle).getOrNull().orEmpty().filter { isValidYouTubeVideoId(it.id) }
            candidates.addAll(titleOnlySongs)
            val bestFromTitleOnly = pickBestCandidate(track, candidates)
            if (bestFromTitleOnly != null) {
                return bestFromTitleOnly
            }
        }

        val videoResults = searchFallback(primaryQuery).getOrNull().orEmpty().filter { isValidYouTubeVideoId(it.id) }
        candidates.addAll(videoResults)

        return pickBestCandidate(track, candidates)
    }

    internal fun pickBestCandidate(
        track: ConnectTrack,
        candidates: List<SongItem>,
    ): SongItem? {
        if (candidates.isEmpty()) return null
        val scored =
            candidates
                .distinctBy { it.id }
                .map { song -> song to scoreCandidate(track, song) }
                .maxByOrNull { it.second }
                ?: return null
        return scored.first.takeIf { scored.second >= MIN_MATCH_SCORE }
    }

    internal fun scoreCandidate(
        track: ConnectTrack,
        candidate: SongItem,
    ): Double {
        val targetTitle = normalizeText(track.title)
        val candTitle = normalizeText(candidate.title)
        val titleSim =
            maxOf(
                diceBigramSimilarity(targetTitle, candTitle),
                diceBigramSimilarity(stripParentheticals(targetTitle), stripParentheticals(candTitle)),
            )

        val targetArtist = normalizeText(track.artist)
        val candArtists = candidate.artists.map { normalizeText(it.name) }.filter { it.isNotBlank() }
        val candArtistJoined = candArtists.joinToString(" ")
        val artistSim =
            if (targetArtist.isBlank()) {
                0.5
            } else {
                val perArtistMax = candArtists.maxOfOrNull { diceBigramSimilarity(targetArtist, it) } ?: 0.0
                val joinedSim = diceBigramSimilarity(targetArtist, candArtistJoined)
                val containsBonus =
                    if (candArtists.any { targetArtist.contains(it) || it.contains(targetArtist) }) 0.85 else 0.0
                maxOf(perArtistMax, joinedSim, containsBonus)
            }

        val candDurationMs = (candidate.duration ?: 0) * 1000L
        val durationSim =
            if (track.durationMs > 0L && candDurationMs > 0L) {
                val diffSec = abs(track.durationMs - candDurationMs) / 1000.0
                (1.0 - (diffSec / 30.0)).coerceIn(0.0, 1.0)
            } else {
                0.5
            }

        return titleSim * TITLE_WEIGHT + artistSim * ARTIST_WEIGHT + durationSim * DURATION_WEIGHT
    }

    companion object {
        const val MIN_MATCH_SCORE = 0.35
        private const val TITLE_WEIGHT = 0.50
        private const val ARTIST_WEIGHT = 0.30
        private const val DURATION_WEIGHT = 0.20

        private val YOUTUBE_VIDEO_ID_REGEX = Regex("^[A-Za-z0-9_-]{11}$")
        private val NON_ALNUM_UNICODE_REGEX = Regex("[^\\p{L}\\p{N}\\s]")
        private val WHITESPACE_REGEX = Regex("\\s+")
        private val PARENTHETICAL_REGEX = Regex("\\s*[(\\[].*?[)\\]]")

        fun isValidYouTubeVideoId(id: String): Boolean = YOUTUBE_VIDEO_ID_REGEX.matches(id.trim())

        fun isSpotifyTrack(track: ConnectTrack): Boolean =
            track.source.equals("spotify", ignoreCase = true) ||
                track.id.startsWith("spotify:track:", ignoreCase = true) ||
                track.id.startsWith("sp:", ignoreCase = true)

        fun hasValidYouTubeId(track: ConnectTrack): Boolean {
            val trimmed = track.id.trim()
            return isValidYouTubeVideoId(trimmed) &&
                !trimmed.startsWith("spotify:", ignoreCase = true) &&
                !trimmed.startsWith("sp:", ignoreCase = true)
        }

        fun needsYouTubeResolution(track: ConnectTrack): Boolean = !hasValidYouTubeId(track)

        internal fun normalizeText(value: String): String =
            value
                .lowercase(Locale.ROOT)
                .replace(NON_ALNUM_UNICODE_REGEX, " ")
                .replace(WHITESPACE_REGEX, " ")
                .trim()

        internal fun stripParentheticals(value: String): String =
            value
                .replace(PARENTHETICAL_REGEX, " ")
                .replace(WHITESPACE_REGEX, " ")
                .trim()

        internal fun diceBigramSimilarity(
            a: String,
            b: String,
        ): Double {
            if (a.isEmpty() && b.isEmpty()) return 1.0
            if (a.isEmpty() || b.isEmpty()) return 0.0
            if (a == b) return 1.0
            if (a.length == 1 || b.length == 1) {
                return if (a.contains(b) || b.contains(a)) 0.8 else 0.0
            }
            val aBigrams = buildBigramCounts(a)
            val bBigrams = buildBigramCounts(b)
            var intersection = 0
            for ((bigram, countA) in aBigrams) {
                val countB = bBigrams[bigram] ?: 0
                intersection += minOf(countA, countB)
            }
            val total = (a.length - 1) + (b.length - 1)
            return if (total <= 0) 0.0 else (2.0 * intersection) / total
        }

        private fun buildBigramCounts(input: String): Map<String, Int> {
            val counts = HashMap<String, Int>(input.length)
            for (i in 0 until input.length - 1) {
                val bigram = input.substring(i, i + 2)
                counts[bigram] = (counts[bigram] ?: 0) + 1
            }
            return counts
        }
    }
}
