/*
 * ArchiveTune (2026)
 * © Rukamori — github.com/rukamori
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package moe.rukamori.archivetune.home

import moe.rukamori.archivetune.utils.TrackMetadataNormalizer
import kotlin.math.pow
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

data class HistoryMixPageResult<T>(
    val windowSize: Int,
    val items: List<T>,
)

data class SpeedDialCandidate<T>(
    val id: String,
    val title: String,
    val artistKey: String,
    val source: MixSourceKind,
    val weight: Double = 1.0,
    val isPinned: Boolean = false,
    val item: T,
    val hasArtwork: Boolean = true,
)

object RecommendationEngine {
    const val DEFAULT_MIX_COUNT = 9
    const val DEFAULT_SPEED_DIAL_PAGES = 3
    val HISTORY_MIX_WINDOWS = listOf(30, 60, 90)

    fun classifySource(mediaId: String): MixSourceKind =
        when {
            mediaId.startsWith("spotify:track:") ||
                mediaId.startsWith("spotify:playlist:") ||
                mediaId.startsWith("spotify://") -> MixSourceKind.SPOTIFY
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

    /**
     * Builds up to 3 swipeable history mix pages for "Mixes for you":
     * - Page 1: up to [pageSize] (9) diverse tracks from the last 30 history items.
     * - Page 2: up to [pageSize] (9) diverse tracks from the last 60 history items (no dupes from Page 1).
     * - Page 3: up to [pageSize] (9) diverse tracks from the last 90 history items (no dupes from Pages 1-2).
     *
     * Runs in O(N) time over at most `windows.max()` history entries.
     */
    fun <T> buildHistoryMixPages(
        historyTracks: List<MixCandidate<T>>,
        seed: Long,
        windows: List<Int> = HISTORY_MIX_WINDOWS,
        pageSize: Int = DEFAULT_MIX_COUNT,
    ): List<HistoryMixPageResult<T>> {
        if (historyTracks.isEmpty() || windows.isEmpty() || pageSize <= 0) return emptyList()

        val sortedWindows = windows.filter { it > 0 }.sorted()
        val maxWindow = sortedWindows.lastOrNull() ?: return emptyList()

        // Single O(N) pass deduplicating in recency order (newest first).
        val deduped = ArrayList<IndexedCandidate<T>>(minOf(historyTracks.size, maxWindow))
        val seenIds = HashSet<String>(maxWindow * 2)
        val seenKeys = HashSet<String>(maxWindow * 2)
        for (candidate in historyTracks) {
            if (deduped.size >= maxWindow) break
            val key = normalizeTrackKey(candidate.title, candidate.artistKey)
            if (!seenIds.add(candidate.id)) continue
            if (key.isNotEmpty() && !seenKeys.add(key)) continue
            deduped.add(IndexedCandidate(candidate = candidate, trackKey = key))
        }
        if (deduped.isEmpty()) return emptyList()

        val usedIds = HashSet<String>(sortedWindows.size * pageSize * 2)
        val usedTrackKeys = HashSet<String>(sortedWindows.size * pageSize * 2)
        val pages = ArrayList<HistoryMixPageResult<T>>(sortedWindows.size)
        var prevWindow = 0

        for ((pageIndex, windowSize) in sortedWindows.withIndex()) {
            val upperBound = minOf(windowSize, deduped.size)
            val freshStart = minOf(prevWindow, upperBound)
            val freshBand = ArrayList<IndexedCandidate<T>>(upperBound - freshStart)
            val carryBand = ArrayList<IndexedCandidate<T>>(freshStart)

            for (i in 0 until upperBound) {
                val entry = deduped[i]
                if (entry.candidate.id in usedIds) continue
                if (entry.trackKey.isNotEmpty() && entry.trackKey in usedTrackKeys) continue
                if (i >= freshStart) {
                    freshBand.add(entry)
                } else {
                    carryBand.add(entry)
                }
            }

            if (freshBand.isEmpty() && carryBand.isEmpty()) {
                prevWindow = windowSize
                continue
            }

            val pageRng = Random(seed xor ((pageIndex + 1).toLong() * -0x61C8864680B583EBL) xor windowSize.toLong())
            freshBand.shuffle(pageRng)
            carryBand.shuffle(pageRng)

            val selected = ArrayList<IndexedCandidate<T>>(pageSize)
            val pageArtists = HashSet<String>(pageSize * 2)
            val pageIds = HashSet<String>(pageSize * 2)

            fun tryPick(
                band: List<IndexedCandidate<T>>,
                enforceUniqueArtist: Boolean,
            ) {
                for (entry in band) {
                    if (selected.size >= pageSize) return
                    if (entry.candidate.id in pageIds) continue
                    val artist = entry.candidate.artistKey.lowercase().trim()
                    if (enforceUniqueArtist && artist.isNotEmpty() && artist in pageArtists) continue
                    pageIds.add(entry.candidate.id)
                    if (artist.isNotEmpty()) pageArtists.add(artist)
                    selected.add(entry)
                }
            }

            // Pass 1: prioritize fresh window band with unique artists, then carry-over band with unique artists.
            tryPick(freshBand, enforceUniqueArtist = true)
            tryPick(carryBand, enforceUniqueArtist = true)
            // Pass 2: if unique artists are fewer than pageSize, top up from remaining unused tracks.
            if (selected.size < pageSize) {
                tryPick(freshBand, enforceUniqueArtist = false)
                tryPick(carryBand, enforceUniqueArtist = false)
            }

            if (selected.isNotEmpty()) {
                selected.forEach { entry ->
                    usedIds.add(entry.candidate.id)
                    if (entry.trackKey.isNotEmpty()) usedTrackKeys.add(entry.trackKey)
                }
                pages.add(
                    HistoryMixPageResult(
                        windowSize = windowSize,
                        items = selected.map { it.candidate.item },
                    ),
                )
            }

            prevWindow = windowSize
        }

        return pages
    }

    /**
     * Builds up to [pageCount] (3) swipeable pages of [pageSize] (9) tiles for YouTube Music-style
     * "Speed dial" discovery, combining YTM items (Speed dial, Quick picks, playlists/mixes, library)
     * with semi-random Spotify tracks & playlists via Efraimidis-Spirakis weighted random sampling.
     */
    fun <T> buildSpeedDialPages(
        candidates: List<SpeedDialCandidate<T>>,
        seed: Long,
        pageCount: Int = DEFAULT_SPEED_DIAL_PAGES,
        pageSize: Int = DEFAULT_MIX_COUNT,
    ): List<List<T>> {
        if (candidates.isEmpty() || pageCount <= 0 || pageSize <= 0) return emptyList()

        val totalSlots = pageCount * pageSize
        val candidatePriority = compareBy<SpeedDialCandidate<T>>({ it.isPinned }, { it.hasArtwork }, { it.weight })
        val dedupedById = LinkedHashMap<String, SpeedDialCandidate<T>>(candidates.size)
        for (candidate in candidates) {
            val existing = dedupedById[candidate.id]
            if (existing == null || candidatePriority.compare(candidate, existing) > 0) {
                dedupedById[candidate.id] = candidate
            }
        }

        val dedupedByKey = LinkedHashMap<String, SpeedDialCandidate<T>>(dedupedById.size)
        for (candidate in dedupedById.values) {
            val key = speedDialDedupeKey(candidate)
            val existing = dedupedByKey[key]
            if (existing == null || candidatePriority.compare(candidate, existing) > 0) {
                dedupedByKey[key] = candidate
            }
        }

        val pinned = ArrayDeque<SpeedDialCandidate<T>>()
        val unpinned = ArrayList<SpeedDialCandidate<T>>(dedupedByKey.size)
        for (candidate in dedupedByKey.values) {
            if (candidate.isPinned) {
                if (pinned.size < totalSlots) pinned.addLast(candidate)
            } else {
                unpinned.add(candidate)
            }
        }

        val rng = Random(seed)
        val ytmPool = ArrayList<ScoredCandidate<T>>()
        val spotifyPool = ArrayList<ScoredCandidate<T>>()
        val fallbackPool = ArrayList<ScoredCandidate<T>>()

        for (candidate in unpinned) {
            val w = candidate.weight.coerceAtLeast(0.05)
            // Efraimidis-Spirakis weighted sampling key: u^(1/w)
            val u = rng.nextDouble(1e-9, 1.0)
            val score = u.pow(1.0 / w)
            val scored = ScoredCandidate(candidate = candidate, score = score)
            when {
                !candidate.hasArtwork -> fallbackPool.add(scored)
                candidate.source == MixSourceKind.SPOTIFY -> spotifyPool.add(scored)
                else -> ytmPool.add(scored)
            }
        }
        ytmPool.sortByDescending { it.score }
        spotifyPool.sortByDescending { it.score }
        fallbackPool.sortByDescending { it.score }

        val usedIds = HashSet<String>(totalSlots * 2)
        val globalArtistCounts = HashMap<String, Int>(totalSlots * 2)
        val pages = ArrayList<List<T>>(pageCount)

        fun pickFromPool(
            pool: List<ScoredCandidate<T>>,
            quota: Int,
            pageArtists: MutableSet<String>,
            out: MutableList<SpeedDialCandidate<T>>,
        ) {
            if (quota <= 0) return
            var picked = 0

            // Pass 1: artist not on this page AND used < 2 times globally.
            for (entry in pool) {
                if (picked >= quota) return
                val c = entry.candidate
                if (c.id in usedIds) continue
                val artist = c.artistKey.lowercase().trim()
                if (artist.isNotEmpty() && (artist in pageArtists || (globalArtistCounts[artist] ?: 0) >= 2)) continue
                usedIds.add(c.id)
                if (artist.isNotEmpty()) {
                    pageArtists.add(artist)
                    globalArtistCounts[artist] = (globalArtistCounts[artist] ?: 0) + 1
                }
                out.add(c)
                picked++
            }

            // Pass 2: artist not on this page (ignoring global count).
            if (picked < quota) {
                for (entry in pool) {
                    if (picked >= quota) return
                    val c = entry.candidate
                    if (c.id in usedIds) continue
                    val artist = c.artistKey.lowercase().trim()
                    if (artist.isNotEmpty() && artist in pageArtists) continue
                    usedIds.add(c.id)
                    if (artist.isNotEmpty()) {
                        pageArtists.add(artist)
                        globalArtistCounts[artist] = (globalArtistCounts[artist] ?: 0) + 1
                    }
                    out.add(c)
                    picked++
                }
            }

            // Pass 3: fill remaining quota with any unused candidate from this pool.
            if (picked < quota) {
                for (entry in pool) {
                    if (picked >= quota) return
                    val c = entry.candidate
                    if (c.id in usedIds) continue
                    usedIds.add(c.id)
                    val artist = c.artistKey.lowercase().trim()
                    if (artist.isNotEmpty()) {
                        pageArtists.add(artist)
                        globalArtistCounts[artist] = (globalArtistCounts[artist] ?: 0) + 1
                    }
                    out.add(c)
                    picked++
                }
            }
        }

        val flipBias = rng.nextBoolean()
        for (pageIndex in 0 until pageCount) {
            val pagePinned = ArrayList<SpeedDialCandidate<T>>(pageSize)
            val pageArtists = HashSet<String>(pageSize * 2)
            while (pagePinned.size < pageSize && pinned.isNotEmpty()) {
                val p = pinned.removeFirst()
                if (usedIds.add(p.id)) {
                    pagePinned.add(p)
                    val artist = p.artistKey.lowercase().trim()
                    if (artist.isNotEmpty()) {
                        pageArtists.add(artist)
                        globalArtistCounts[artist] = (globalArtistCounts[artist] ?: 0) + 1
                    }
                }
            }

            val remainingSlots = pageSize - pagePinned.size
            val pageDiscovery = ArrayList<SpeedDialCandidate<T>>(remainingSlots)

            if (remainingSlots > 0) {
                val ytmAvail = ytmPool.count { it.candidate.id !in usedIds }
                val spotifyAvail = spotifyPool.count { it.candidate.id !in usedIds }

                if (ytmAvail > 0 && spotifyAvail > 0) {
                    // Roughly 50/50 split per page with alternating/seeded bias so both sources shine.
                    val preferYtm = ((pageIndex % 2 == 0) == flipBias)
                    var ytmQuota =
                        if (preferYtm) {
                            (remainingSlots + 1) / 2
                        } else {
                            remainingSlots / 2
                        }.coerceAtMost(ytmAvail)
                    var spotifyQuota = (remainingSlots - ytmQuota).coerceAtMost(spotifyAvail)
                    val shortfall = remainingSlots - ytmQuota - spotifyQuota
                    if (shortfall > 0) {
                        if (ytmAvail - ytmQuota > 0) {
                            ytmQuota += minOf(shortfall, ytmAvail - ytmQuota)
                        } else if (spotifyAvail - spotifyQuota > 0) {
                            spotifyQuota += minOf(shortfall, spotifyAvail - spotifyQuota)
                        }
                    }

                    pickFromPool(ytmPool, ytmQuota, pageArtists, pageDiscovery)
                    pickFromPool(spotifyPool, spotifyQuota, pageArtists, pageDiscovery)
                } else if (ytmAvail > 0) {
                    pickFromPool(ytmPool, remainingSlots, pageArtists, pageDiscovery)
                } else if (spotifyAvail > 0) {
                    pickFromPool(spotifyPool, remainingSlots, pageArtists, pageDiscovery)
                }

                // Top up from whichever pool still has candidates if needed.
                val stillNeeded = remainingSlots - pageDiscovery.size
                if (stillNeeded > 0) {
                    pickFromPool(ytmPool, stillNeeded, pageArtists, pageDiscovery)
                    val afterYtm = remainingSlots - pageDiscovery.size
                    if (afterYtm > 0) {
                        pickFromPool(spotifyPool, afterYtm, pageArtists, pageDiscovery)
                    }
                }

                val artworkShortfall = remainingSlots - pageDiscovery.size
                pickFromPool(fallbackPool, artworkShortfall, pageArtists, pageDiscovery)

                // Interleave YTM + Spotify tiles naturally across the 3x3 page.
                pageDiscovery.shuffle(rng)
            }

            val pageItems = (pagePinned + pageDiscovery).map { it.item }
            if (pageItems.isNotEmpty()) {
                pages.add(pageItems)
            } else {
                break
            }
        }

        return pages
    }

    private fun <T> speedDialDedupeKey(candidate: SpeedDialCandidate<T>): String {
        val base = normalizeTrackKey(candidate.title, candidate.artistKey)
        if (base.isEmpty()) return candidate.id
        return if (candidate.artistKey.isBlank()) {
            "${candidate.source.name}::$base"
        } else {
            base
        }
    }

    private data class IndexedCandidate<T>(
        val candidate: MixCandidate<T>,
        val trackKey: String,
    )

    private data class ScoredCandidate<T>(
        val candidate: SpeedDialCandidate<T>,
        val score: Double,
    )
}
