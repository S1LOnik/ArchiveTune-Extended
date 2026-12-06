/*
 * ArchiveTune (2026)
 * © Rukamori — github.com/rukamori
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package moe.rukamori.archivetune.home

import moe.rukamori.archivetune.constants.RecommendationMode
import moe.rukamori.archivetune.utils.TrackMetadataNormalizer
import kotlin.math.roundToInt
import kotlin.random.Random

enum class MixSourceKind {
    SPOTIFY,
    YOUTUBE,
    OTHER,
}

data class MixCandidate<T>(
    val id: String,
    val title: String,
    val artistKey: String,
    val source: MixSourceKind,
    val item: T,
)

data class SourceQuotas(
    val spotifyCount: Int,
    val youtubeCount: Int,
    val otherCount: Int,
)

data class PersonalMixResult<T>(
    val items: List<T>,
    val poolSize: Int,
    val hasMixedBlendSources: Boolean,
)

object RecommendationEngine {
    const val DEFAULT_MIX_COUNT = 9
    const val FRESH_POOL_LIMIT = 30
    const val DEEP_POOL_LIMIT = 60
    private const val DEEP_SKIP_RECENT_THRESHOLD = 18
    private const val DEEP_SKIP_RECENT_COUNT = 10

    fun classifySource(mediaId: String): MixSourceKind =
        when {
            mediaId.startsWith("spotify:track:") || mediaId.startsWith("spotify://") -> MixSourceKind.SPOTIFY
            mediaId.startsWith("soundcloud:") || mediaId.startsWith("local:") -> MixSourceKind.OTHER
            else -> MixSourceKind.YOUTUBE
        }

    fun normalizeTrackKey(
        title: String,
        artistKey: String,
    ): String {
        val cleanedTitle = TrackMetadataNormalizer.cleanTrackTitle(title).lowercase()
        val normalizedArtist = artistKey.lowercase().trim()
        return if (normalizedArtist.isNotEmpty()) "$cleanedTitle::$normalizedArtist" else cleanedTitle
    }

    fun allocateSourceQuotas(
        spotifyAvailable: Int,
        youtubeAvailable: Int,
        otherAvailable: Int,
        targetCount: Int,
        spotifyBlendRatio: Int,
    ): SourceQuotas {
        val totalAvailable = spotifyAvailable + youtubeAvailable + otherAvailable
        val goal = targetCount.coerceAtMost(totalAvailable).coerceAtLeast(0)
        if (goal == 0) return SourceQuotas(0, 0, 0)

        var spotifyTake: Int
        var youtubeTake: Int
        var otherTake = 0

        if (spotifyAvailable > 0 && youtubeAvailable > 0) {
            val clampedRatio = spotifyBlendRatio.coerceIn(0, 100)
            val desiredSpotify = ((goal * clampedRatio) / 100.0).roundToInt().coerceIn(0, goal)
            spotifyTake = desiredSpotify.coerceAtMost(spotifyAvailable)
            youtubeTake = (goal - spotifyTake).coerceAtMost(youtubeAvailable)

            var remaining = goal - spotifyTake - youtubeTake
            if (remaining > 0 && spotifyTake < spotifyAvailable) {
                val extraSpotify = remaining.coerceAtMost(spotifyAvailable - spotifyTake)
                spotifyTake += extraSpotify
                remaining -= extraSpotify
            }
            if (remaining > 0 && youtubeTake < youtubeAvailable) {
                val extraYoutube = remaining.coerceAtMost(youtubeAvailable - youtubeTake)
                youtubeTake += extraYoutube
                remaining -= extraYoutube
            }
            if (remaining > 0 && otherAvailable > 0) {
                otherTake = remaining.coerceAtMost(otherAvailable)
            }
        } else {
            spotifyTake = spotifyAvailable.coerceAtMost(goal)
            var remaining = goal - spotifyTake
            youtubeTake = remaining.coerceAtMost(youtubeAvailable)
            remaining -= youtubeTake
            if (remaining > 0) {
                otherTake = remaining.coerceAtMost(otherAvailable)
            }
        }

        return SourceQuotas(
            spotifyCount = spotifyTake,
            youtubeCount = youtubeTake,
            otherCount = otherTake,
        )
    }

    fun <T> pickDiverseTracks(
        pool: List<MixCandidate<T>>,
        count: Int,
        seed: Long,
        excludedTrackKeys: Set<String> = emptySet(),
        usedArtistKeys: MutableSet<String> = mutableSetOf(),
    ): List<MixCandidate<T>> {
        if (pool.isEmpty() || count <= 0) return emptyList()
        val shuffled = pool.shuffled(Random(seed))
        val selected = mutableListOf<MixCandidate<T>>()
        val seenIds = mutableSetOf<String>()
        val seenTrackKeys = excludedTrackKeys.toMutableSet()

        // First pass: at most one track per artist to maximize variety across the 9 picks.
        for (candidate in shuffled) {
            if (selected.size >= count) break
            val trackKey = normalizeTrackKey(candidate.title, candidate.artistKey)
            if (!seenIds.add(candidate.id) || (trackKey.isNotEmpty() && !seenTrackKeys.add(trackKey))) continue
            if (candidate.artistKey.isNotEmpty() && !usedArtistKeys.add(candidate.artistKey)) continue
            selected.add(candidate)
        }

        // Second pass: if unique artists are fewer than count, fill remaining slots cleanly.
        if (selected.size < count) {
            val selectedIds = selected.mapTo(mutableSetOf()) { it.id }
            for (candidate in shuffled) {
                if (selected.size >= count) break
                if (candidate.id in selectedIds) continue
                val trackKey = normalizeTrackKey(candidate.title, candidate.artistKey)
                if (trackKey.isNotEmpty() && !seenTrackKeys.add(trackKey)) continue
                selectedIds.add(candidate.id)
                selected.add(candidate)
            }
        }

        return selected
    }

    fun <T> buildPersonalMix(
        recentTracks: List<MixCandidate<T>>,
        likedTracks: List<MixCandidate<T>>,
        mode: RecommendationMode,
        spotifyBlendRatio: Int,
        seed: Long,
        targetCount: Int = DEFAULT_MIX_COUNT,
    ): PersonalMixResult<T> {
        val poolLimit =
            when (mode) {
                RecommendationMode.FRESH_30 -> FRESH_POOL_LIMIT
                RecommendationMode.DEEP_60 -> DEEP_POOL_LIMIT
                RecommendationMode.SMART -> FRESH_POOL_LIMIT
            }

        val combined = ArrayList<MixCandidate<T>>(poolLimit)
        val seenIds = HashSet<String>(poolLimit * 2)
        val seenKeys = HashSet<String>(poolLimit * 2)

        for (candidate in (recentTracks + likedTracks)) {
            if (combined.size >= poolLimit) break
            val key = normalizeTrackKey(candidate.title, candidate.artistKey)
            if (!seenIds.add(candidate.id)) continue
            if (key.isNotEmpty() && !seenKeys.add(key)) continue
            combined.add(candidate)
        }

        val hasMixedBlendSources =
            combined.any { it.source == MixSourceKind.SPOTIFY } &&
                combined.any { it.source == MixSourceKind.YOUTUBE }

        if (combined.isEmpty()) {
            return PersonalMixResult(
                items = emptyList(),
                poolSize = 0,
                hasMixedBlendSources = false,
            )
        }

        val activePool =
            if (mode == RecommendationMode.DEEP_60 && combined.size > DEEP_SKIP_RECENT_THRESHOLD) {
                val deepTail = combined.drop(DEEP_SKIP_RECENT_COUNT)
                if (deepTail.size >= targetCount) {
                    deepTail
                } else {
                    deepTail + combined.take(DEEP_SKIP_RECENT_COUNT)
                }
            } else {
                combined
            }

        val spotifyPool = activePool.filter { it.source == MixSourceKind.SPOTIFY }
        val youtubePool = activePool.filter { it.source == MixSourceKind.YOUTUBE }
        val otherPool = activePool.filter { it.source == MixSourceKind.OTHER }

        val quotas =
            allocateSourceQuotas(
                spotifyAvailable = spotifyPool.size,
                youtubeAvailable = youtubePool.size,
                otherAvailable = otherPool.size,
                targetCount = targetCount,
                spotifyBlendRatio = spotifyBlendRatio,
            )

        val usedArtistKeys = mutableSetOf<String>()
        val selectedTrackKeys = mutableSetOf<String>()
        val blendedPicks = mutableListOf<MixCandidate<T>>()

        if (quotas.spotifyCount > 0) {
            val spotifyPicked =
                pickDiverseTracks(
                    pool = spotifyPool,
                    count = quotas.spotifyCount,
                    seed = seed xor 0x51A7B3L,
                    excludedTrackKeys = selectedTrackKeys,
                    usedArtistKeys = usedArtistKeys,
                )
            spotifyPicked.forEach {
                blendedPicks.add(it)
                selectedTrackKeys.add(normalizeTrackKey(it.title, it.artistKey))
            }
        }
        if (quotas.youtubeCount > 0) {
            val youtubePicked =
                pickDiverseTracks(
                    pool = youtubePool,
                    count = quotas.youtubeCount,
                    seed = seed xor 0x9E3779B9L,
                    excludedTrackKeys = selectedTrackKeys,
                    usedArtistKeys = usedArtistKeys,
                )
            youtubePicked.forEach {
                blendedPicks.add(it)
                selectedTrackKeys.add(normalizeTrackKey(it.title, it.artistKey))
            }
        }
        if (quotas.otherCount > 0) {
            val otherPicked =
                pickDiverseTracks(
                    pool = otherPool,
                    count = quotas.otherCount,
                    seed = seed xor 0xC2B2AE35L,
                    excludedTrackKeys = selectedTrackKeys,
                    usedArtistKeys = usedArtistKeys,
                )
            otherPicked.forEach {
                blendedPicks.add(it)
                selectedTrackKeys.add(normalizeTrackKey(it.title, it.artistKey))
            }
        }

        // Top up from full activePool if artist deduplication or rounding left room below targetCount.
        if (blendedPicks.size < targetCount.coerceAtMost(activePool.size)) {
            val pickedIds = blendedPicks.mapTo(mutableSetOf()) { it.id }
            val fallbackPool = activePool.filter { it.id !in pickedIds }.shuffled(Random(seed + 17L))
            for (candidate in fallbackPool) {
                if (blendedPicks.size >= targetCount) break
                blendedPicks.add(candidate)
            }
        }

        val finalOrdered = blendedPicks.shuffled(Random(seed))
        return PersonalMixResult(
            items = finalOrdered.map { it.item },
            poolSize = combined.size,
            hasMixedBlendSources = hasMixedBlendSources,
        )
    }
}
