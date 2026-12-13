package moe.rukamori.archivetune.connect

import com.google.common.math.LongMath
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import java.text.Normalizer

@Serializable
enum class UnifiedHistorySource {
    @SerialName("local") LOCAL,
    @SerialName("youtube") YOUTUBE,
    @SerialName("spotify") SPOTIFY,
}

@Serializable
enum class UnifiedDeviceKind {
    @SerialName("desktop") DESKTOP,
    @SerialName("phone") PHONE,
    @SerialName("remote") REMOTE,
}

@Serializable
data class UnifiedPlayEvent(
    val id: String = "",
    val title: String = "",
    val artist: String = "",
    val album: String? = null,
    val thumbnailUrl: String? = null,
    val durationMs: Long = 0L,
    val playedAtMs: Long = 0L,
    val source: UnifiedHistorySource = UnifiedHistorySource.LOCAL,
    val deviceName: String? = null,
    val deviceKind: UnifiedDeviceKind = UnifiedDeviceKind.REMOTE,
    val sourceId: String = "",
)

@Serializable
data class UnifiedTopTrackStat(
    val canonicalKey: String,
    val title: String,
    val artist: String,
    val album: String? = null,
    val thumbnailUrl: String? = null,
    val playCount: Int,
    val totalListeningMs: Long,
    val lastPlayedAtMs: Long,
    val sources: List<UnifiedHistorySource>,
)

@Serializable
data class UnifiedTopArtistStat(
    val canonicalArtist: String,
    val artist: String,
    val playCount: Int,
    val totalListeningMs: Long,
    val lastPlayedAtMs: Long,
)

@Serializable
data class UnifiedStatsResult(
    val totalListeningMs: Long = 0L,
    val totalPlays: Int = 0,
    val desktopPlays: Int = 0,
    val phonePlays: Int = 0,
    val remotePlays: Int = 0,
    val spotifyPlays: Int = 0,
    val youtubePlays: Int = 0,
    val topTracks: List<UnifiedTopTrackStat> = emptyList(),
    val topArtists: List<UnifiedTopArtistStat> = emptyList(),
    val recentPlays: List<UnifiedPlayEvent> = emptyList(),
)

/**
 * Pure-Kotlin 1:1 mirror of `archivetune-core`'s `unified_history.rs` engine.
 * Ensures identical track-key normalization, ±120s remote merge, and ±180s
 * local-vs-remote deduplication across Desktop (N-API) and Android.
 */
object UnifiedHistoryCore {
    const val REMOTE_DEDUP_WINDOW_MS = 120_000L
    const val LOCAL_REMOTE_DEDUP_WINDOW_MS = 180_000L
    private const val MAX_TOP_ITEMS = 50
    private const val MAX_RECENT_PLAYS = 200

    private val noisyBracketSuffixRegex = Regex(
        """(?i)\s*[\[(]\s*(official\s+(music\s+|lyric\s+)?(video|audio)|lyric\s+video|lyrics|audio\s+only|official|hd|hq|4k|mv|m/v|explicit|clean|remaster(?:ed)?(?:\s+\d{4})?)\s*[\])]\s*$"""
    )
    private val noisyDashSuffixRegex = Regex(
        """(?i)\s*[-–—]\s*(official\s+(music\s+|lyric\s+)?(video|audio)|lyric\s+video|lyrics|audio|remaster(?:ed)?(?:\s+\d{4})?|explicit|clean)\s*$"""
    )
    private val artistTopicRegex = Regex("""(?i)\s*[-–—]\s*topic\s*$""")
    private val multiSpaceRegex = Regex("""\s+""")

    private fun isCombiningMark(code: Int): Boolean {
        return code in 0x0300..0x036F ||
            code in 0x1AB0..0x1AFF ||
            code in 0x1DC0..0x1DFF ||
            code in 0x20D0..0x20FF ||
            code in 0xFE20..0xFE2F
    }

    private fun normalizeUnicodeAlnum(raw: String): String {
        val lower = raw.trim().lowercase()
        val nfd = Normalizer.normalize(lower, Normalizer.Form.NFD)
        val out = StringBuilder(nfd.length)
        var prevSpace = true
        var index = 0
        while (index < nfd.length) {
            val c = nfd.codePointAt(index)
            index += Character.charCount(c)
            if (isCombiningMark(c)) continue
            if (Character.isLetterOrDigit(c)) {
                out.appendCodePoint(c)
                prevSpace = false
            } else if (!prevSpace) {
                out.append(' ')
                prevSpace = true
            }
        }
        if (out.isNotEmpty() && out[out.length - 1] == ' ') {
            out.setLength(out.length - 1)
        }
        return out.toString()
    }

    fun normalizeHistoryTitle(title: String): String {
        var cleaned = title.trim()
        repeat(4) {
            val next = noisyDashSuffixRegex.replace(
                noisyBracketSuffixRegex.replace(cleaned, ""),
                ""
            ).trim()
            if (next == cleaned) return@repeat
            cleaned = next
        }
        val collapsed = multiSpaceRegex.replace(cleaned, " ").trim()
        return normalizeUnicodeAlnum(collapsed)
    }

    fun normalizeHistoryArtist(artist: String): String {
        val stripped = artistTopicRegex.replace(artist.trim(), "")
        val collapsed = multiSpaceRegex.replace(stripped.trim(), " ").trim()
        return normalizeUnicodeAlnum(collapsed)
    }

    fun normalizeHistoryTrackKey(title: String, artist: String): String {
        if (ConnectCoreBridge.isNativeLoaded) {
            runCatching { return uniffi.archivetune_core.normalizeHistoryTrackKey(title, artist) }
        }
        return "${normalizeHistoryTitle(title)}::${normalizeHistoryArtist(artist)}"
    }

    private fun cleanOptStr(value: String?): String? {
        val trimmed = value?.trim() ?: return null
        return trimmed.ifEmpty { null }
    }

    private fun metadataRichnessScore(item: UnifiedPlayEvent): Int {
        var score = 0
        if (cleanOptStr(item.thumbnailUrl) != null) score += 4
        if (item.durationMs > 0L) score += 2
        if (cleanOptStr(item.album) != null) score += 2
        if (cleanOptStr(item.deviceName) != null) score += 1
        if (item.sourceId.isNotBlank()) score += 1
        return score
    }

    fun itemsMatchForDedup(
        a: UnifiedPlayEvent,
        b: UnifiedPlayEvent,
        windowMs: Long,
    ): Boolean {
        val earlier = minOf(a.playedAtMs, b.playedAtMs)
        val later = maxOf(a.playedAtMs, b.playedAtMs)
        if (windowMs < 0 || later > LongMath.saturatedAdd(earlier, windowMs)) {
            return false
        }
        if (a.source == b.source && a.sourceId.isNotBlank() && a.sourceId.trim() == b.sourceId.trim()) {
            return true
        }
        val titleA = normalizeHistoryTitle(a.title)
        val titleB = normalizeHistoryTitle(b.title)
        if (titleA.isEmpty() || titleB.isEmpty() || titleA != titleB) {
            return false
        }
        val artistA = normalizeHistoryArtist(a.artist)
        val artistB = normalizeHistoryArtist(b.artist)
        if (artistA.isEmpty() || artistB.isEmpty()) {
            return artistA == artistB
        }
        return artistA == artistB || artistA.contains(artistB) || artistB.contains(artistA)
    }

    private fun mergeTwoRemoteItems(
        existing: UnifiedPlayEvent,
        incoming: UnifiedPlayEvent,
    ): UnifiedPlayEvent {
        val existingScore = metadataRichnessScore(existing)
        val incomingScore = metadataRichnessScore(incoming)
        val (primary, secondary) = if (
            incomingScore > existingScore ||
            (incomingScore == existingScore && incoming.playedAtMs > existing.playedAtMs)
        ) {
            incoming to existing
        } else {
            existing to incoming
        }

        return primary.copy(
            album = cleanOptStr(primary.album) ?: cleanOptStr(secondary.album),
            thumbnailUrl = cleanOptStr(primary.thumbnailUrl) ?: cleanOptStr(secondary.thumbnailUrl),
            durationMs = if (primary.durationMs > 0L) primary.durationMs else secondary.durationMs,
            deviceName = cleanOptStr(primary.deviceName) ?: cleanOptStr(secondary.deviceName),
        )
    }

    private fun eventComparator(): Comparator<UnifiedPlayEvent> =
        Comparator { a, b ->
            val timeCmp = b.playedAtMs.compareTo(a.playedAtMs)
            if (timeCmp != 0) timeCmp else a.id.compareTo(b.id)
        }

    fun mergeRemoteHistory(
        youtubeItems: List<UnifiedPlayEvent>,
        spotifyItems: List<UnifiedPlayEvent>,
    ): List<UnifiedPlayEvent> {
        if (ConnectCoreBridge.isNativeLoaded) {
            runCatching {
                val json = ConnectCoreBridge.nativeJsonCodec()
                val eventListSerializer = ListSerializer(UnifiedPlayEvent.serializer())
                val ytJson = json.encodeToString(eventListSerializer, youtubeItems)
                val spJson = json.encodeToString(eventListSerializer, spotifyItems)
                val mergedJson = uniffi.archivetune_core.mergeRemoteHistoryJson(ytJson, spJson)
                return json.decodeFromString(eventListSerializer, mergedJson)
            }
        }
        return mergeRemoteHistoryFallback(youtubeItems, spotifyItems)
    }

    private fun mergeRemoteHistoryFallback(
        youtubeItems: List<UnifiedPlayEvent>,
        spotifyItems: List<UnifiedPlayEvent>,
    ): List<UnifiedPlayEvent> {
        val combined = ArrayList<UnifiedPlayEvent>(youtubeItems.size + spotifyItems.size)
        for (item in youtubeItems) {
            if (item.title.isBlank() && item.artist.isBlank()) continue
            combined.add(
                item.copy(
                    title = item.title.trim(),
                    artist = item.artist.trim(),
                    album = cleanOptStr(item.album),
                    thumbnailUrl = cleanOptStr(item.thumbnailUrl),
                    deviceName = cleanOptStr(item.deviceName),
                )
            )
        }
        for (item in spotifyItems) {
            if (item.title.isBlank() && item.artist.isBlank()) continue
            combined.add(
                item.copy(
                    title = item.title.trim(),
                    artist = item.artist.trim(),
                    album = cleanOptStr(item.album),
                    thumbnailUrl = cleanOptStr(item.thumbnailUrl),
                    deviceName = cleanOptStr(item.deviceName),
                )
            )
        }

        val cmp = eventComparator()
        combined.sortWith(cmp)

        val deduped = ArrayList<UnifiedPlayEvent>(combined.size)
        for (item in combined) {
            val pos = deduped.indexOfFirst { existing ->
                itemsMatchForDedup(existing, item, REMOTE_DEDUP_WINDOW_MS)
            }
            if (pos >= 0) {
                deduped[pos] = mergeTwoRemoteItems(deduped[pos], item)
            } else {
                deduped.add(item)
            }
        }
        deduped.sortWith(cmp)
        return deduped
    }

    private fun inTimeWindow(playedAtMs: Long, windowStartMs: Long, windowEndMs: Long): Boolean {
        return if (windowEndMs <= 0L) {
            playedAtMs >= windowStartMs
        } else if (windowStartMs > windowEndMs) {
            false
        } else {
            playedAtMs in windowStartMs..windowEndMs
        }
    }

    fun aggregateUnifiedStats(
        localEvents: List<UnifiedPlayEvent>,
        remoteItems: List<UnifiedPlayEvent>,
        windowStartMs: Long = 0L,
        windowEndMs: Long = 0L,
    ): UnifiedStatsResult {
        if (ConnectCoreBridge.isNativeLoaded) {
            runCatching {
                val json = ConnectCoreBridge.nativeJsonCodec()
                val eventListSerializer = ListSerializer(UnifiedPlayEvent.serializer())
                val localJson = json.encodeToString(eventListSerializer, localEvents)
                val remoteJson = json.encodeToString(eventListSerializer, remoteItems)
                val statsJson = uniffi.archivetune_core.aggregateUnifiedStatsJson(
                    localJson,
                    remoteJson,
                    windowStartMs.coerceAtLeast(0L).toULong(),
                    windowEndMs.coerceAtLeast(0L).toULong(),
                )
                return json.decodeFromString(UnifiedStatsResult.serializer(), statsJson)
            }
        }
        return aggregateUnifiedStatsFallback(localEvents, remoteItems, windowStartMs, windowEndMs)
    }

    private fun aggregateUnifiedStatsFallback(
        localEvents: List<UnifiedPlayEvent>,
        remoteItems: List<UnifiedPlayEvent>,
        windowStartMs: Long = 0L,
        windowEndMs: Long = 0L,
    ): UnifiedStatsResult {
        if (windowEndMs > 0L && windowStartMs > windowEndMs) {
            return UnifiedStatsResult()
        }

        val seenLocalIds = HashSet<String>()
        val acceptedLocals = ArrayList<UnifiedPlayEvent>(localEvents.size)
        for (ev in localEvents) {
            if (!inTimeWindow(ev.playedAtMs, windowStartMs, windowEndMs)) continue
            if (ev.title.isBlank() && ev.artist.isBlank()) continue
            if (ev.id.isNotBlank() && !seenLocalIds.add(ev.id)) continue
            acceptedLocals.add(ev)
        }

        val mergedRemotes = mergeRemoteHistoryFallback(remoteItems, emptyList())
        val acceptedEvents = ArrayList<UnifiedPlayEvent>(acceptedLocals.size + mergedRemotes.size)
        acceptedEvents.addAll(acceptedLocals)

        for (remote in mergedRemotes) {
            if (!inTimeWindow(remote.playedAtMs, windowStartMs, windowEndMs)) continue
            val overlapsLocal = acceptedLocals.any { local ->
                itemsMatchForDedup(local, remote, LOCAL_REMOTE_DEDUP_WINDOW_MS)
            }
            if (!overlapsLocal) {
                acceptedEvents.add(remote)
            }
        }

        acceptedEvents.sortWith(eventComparator())

        var totalListeningMs = 0L
        var totalPlays = 0
        var desktopPlays = 0
        var phonePlays = 0
        var remotePlays = 0
        var spotifyPlays = 0
        var youtubePlays = 0

        data class TrackAcc(
            val canonicalKey: String,
            val title: String,
            val artist: String,
            var album: String?,
            var thumbnailUrl: String?,
            var playCount: Int = 0,
            var totalListeningMs: Long = 0L,
            var lastPlayedAtMs: Long = 0L,
            val sources: MutableSet<UnifiedHistorySource> = sortedSetOf(),
        )

        data class ArtistAcc(
            val canonicalArtist: String,
            val artist: String,
            var playCount: Int = 0,
            var totalListeningMs: Long = 0L,
            var lastPlayedAtMs: Long = 0L,
        )

        val trackMap = HashMap<String, TrackAcc>()
        val artistMap = HashMap<String, ArtistAcc>()

        for (ev in acceptedEvents) {
            totalPlays += 1
            val duration = ev.durationMs.coerceAtLeast(0L)
            totalListeningMs = LongMath.saturatedAdd(totalListeningMs, duration)

            when (ev.deviceKind) {
                UnifiedDeviceKind.DESKTOP -> desktopPlays += 1
                UnifiedDeviceKind.PHONE -> phonePlays += 1
                UnifiedDeviceKind.REMOTE -> remotePlays += 1
            }

            when (ev.source) {
                UnifiedHistorySource.SPOTIFY -> spotifyPlays += 1
                UnifiedHistorySource.YOUTUBE -> youtubePlays += 1
                UnifiedHistorySource.LOCAL -> Unit
            }

            val tKey = normalizeHistoryTrackKey(ev.title, ev.artist)
            val tEntry = trackMap.getOrPut(tKey) {
                TrackAcc(
                    canonicalKey = tKey,
                    title = ev.title.trim(),
                    artist = ev.artist.trim(),
                    album = cleanOptStr(ev.album),
                    thumbnailUrl = cleanOptStr(ev.thumbnailUrl),
                    lastPlayedAtMs = ev.playedAtMs,
                )
            }
            tEntry.playCount += 1
            tEntry.totalListeningMs = LongMath.saturatedAdd(tEntry.totalListeningMs, duration)
            if (ev.playedAtMs > tEntry.lastPlayedAtMs) tEntry.lastPlayedAtMs = ev.playedAtMs
            tEntry.sources.add(ev.source)
            if (tEntry.album == null) tEntry.album = cleanOptStr(ev.album)
            if (tEntry.thumbnailUrl == null) tEntry.thumbnailUrl = cleanOptStr(ev.thumbnailUrl)

            val aKey = normalizeHistoryArtist(ev.artist)
            if (aKey.isNotEmpty()) {
                val cleanArtist = artistTopicRegex.replace(ev.artist.trim(), "").trim()
                val aEntry = artistMap.getOrPut(aKey) {
                    ArtistAcc(
                        canonicalArtist = aKey,
                        artist = cleanArtist.ifEmpty { ev.artist.trim() },
                        lastPlayedAtMs = ev.playedAtMs,
                    )
                }
                aEntry.playCount += 1
                aEntry.totalListeningMs = LongMath.saturatedAdd(aEntry.totalListeningMs, duration)
                if (ev.playedAtMs > aEntry.lastPlayedAtMs) aEntry.lastPlayedAtMs = ev.playedAtMs
            }
        }

        val topTracks = trackMap.values
            .map { acc ->
                UnifiedTopTrackStat(
                    canonicalKey = acc.canonicalKey,
                    title = acc.title,
                    artist = acc.artist,
                    album = acc.album,
                    thumbnailUrl = acc.thumbnailUrl,
                    playCount = acc.playCount,
                    totalListeningMs = acc.totalListeningMs,
                    lastPlayedAtMs = acc.lastPlayedAtMs,
                    sources = acc.sources.toList(),
                )
            }
            .sortedWith(
                Comparator { a, b ->
                    b.playCount.compareTo(a.playCount)
                        .takeIf { it != 0 }
                        ?: b.totalListeningMs.compareTo(a.totalListeningMs).takeIf { it != 0 }
                        ?: b.lastPlayedAtMs.compareTo(a.lastPlayedAtMs).takeIf { it != 0 }
                        ?: a.title.compareTo(b.title)
                }
            )
            .take(MAX_TOP_ITEMS)

        val topArtists = artistMap.values
            .map { acc ->
                UnifiedTopArtistStat(
                    canonicalArtist = acc.canonicalArtist,
                    artist = acc.artist,
                    playCount = acc.playCount,
                    totalListeningMs = acc.totalListeningMs,
                    lastPlayedAtMs = acc.lastPlayedAtMs,
                )
            }
            .sortedWith(
                Comparator { a, b ->
                    b.playCount.compareTo(a.playCount)
                        .takeIf { it != 0 }
                        ?: b.totalListeningMs.compareTo(a.totalListeningMs).takeIf { it != 0 }
                        ?: b.lastPlayedAtMs.compareTo(a.lastPlayedAtMs).takeIf { it != 0 }
                        ?: a.artist.compareTo(b.artist)
                }
            )
            .take(MAX_TOP_ITEMS)

        return UnifiedStatsResult(
            totalListeningMs = totalListeningMs,
            totalPlays = totalPlays,
            desktopPlays = desktopPlays,
            phonePlays = phonePlays,
            remotePlays = remotePlays,
            spotifyPlays = spotifyPlays,
            youtubePlays = youtubePlays,
            topTracks = topTracks,
            topArtists = topArtists,
            recentPlays = acceptedEvents.take(MAX_RECENT_PLAYS),
        )
    }
}
