package moe.rukamori.archivetune.lyrics

import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import moe.rukamori.archivetune.db.entities.LyricsEntity
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.roundToLong

/**
 * Level 1 pure-Kotlin lyrics tempo scaler (<1 ms, 0% CPU).
 *
 * Compensates for sped-up / nightcore / slowed+reverb tracks whose playback duration
 * differs from the canonical lyrics timeline returned by lyrics providers.
 */
object LyricsTempoScaler {
    const val MIN_TEMPO_RATIO: Float = 0.65f
    const val MAX_TEMPO_RATIO: Float = 1.60f
    const val DEFAULT_TEMPO_RATIO: Float = 1.0f

    private const val MIN_SONG_DURATION_UNTAGGED_MS = 45_000L
    private const val MIN_SONG_DURATION_TAGGED_MS = 30_000L
    private const val MIN_VOCAL_LINES_UNTAGGED = 6
    private const val MIN_VOCAL_LINES_TAGGED = 4
    private const val MIN_LYRICS_END_UNTAGGED_MS = 30_000L
    private const val MIN_LYRICS_END_TAGGED_MS = 20_000L
    private const val MIN_SPAN_UNTAGGED_MS = 45_000L
    private const val MIN_SPAN_TAGGED_MS = 20_000L
    private const val MIN_DIFF_UNTAGGED = 0.05f
    private const val MAX_DIFF_UNTAGGED = 0.40f
    private const val MIN_DIFF_TAGGED = 0.03f
    private const val MAX_DIFF_TAGGED = 0.55f

    private val TEMPO_TAG_REGEX =
        Regex(
            pattern = """\b(sped[\s-]*up|speed[\s-]*up|nightcore|daycore|slowed|slow\s*[+&/]\s*reverb)\b""",
            options = setOf(RegexOption.IGNORE_CASE),
        )

    private val bracketedTag = Regex("""\([^()]*\)|\[[^\[\]]*\]""")
    private val artistSeparator = Regex("""\s+[-–—]\s+""")
    private val tempoModifier = Regex(
        TEMPO_TAG_REGEX.pattern + """(?:\s*[-+&/]?\s*(?:and\s+)?reverb\b)?""",
        RegexOption.IGNORE_CASE,
    )
    private val repeatedSpaces = Regex("""\s+""")

    internal data class OriginalLyricsQuery(val title: String, val artist: String)

    internal fun originalLyricsQueries(title: String, artist: String): List<OriginalLyricsQuery> {
        if (!hasTempoVariantTitleTag(title)) return emptyList()
        val withoutBrackets = bracketedTag.replace(title) { group ->
            if (hasTempoVariantTitleTag(group.value)) " " else group.value
        }
        val cleanTitle = tempoModifier.replace(withoutBrackets, " ")
            .replace(repeatedSpaces, " ")
            .trim { it.isWhitespace() || it in ":|+&/·–—-" }
        if (cleanTitle.isBlank()) return emptyList()

        val parts = artistSeparator.split(cleanTitle, limit = 2)
        return buildList {
            if (parts.size == 2) add(OriginalLyricsQuery(parts[1], parts[0]))
            if (artist.isNotBlank()) {
                if (parts.size == 2) add(OriginalLyricsQuery(parts[1], artist))
                add(OriginalLyricsQuery(cleanTitle, artist))
            }
        }.distinct()
    }

    /**
     * Returns true when [providerName] is a native audio-synced provider (GitHub Lyrics or
     * Local Lyrics DB) whose timestamps are already matched to the exact track audio.
     */
    fun isNativeAudioSyncedProvider(providerName: String?): Boolean {
        val normalized = providerName?.trim().orEmpty()
        return normalized.equals(GITHUB_PROVIDER, ignoreCase = true) ||
            normalized.startsWith("$GITHUB_PROVIDER|", ignoreCase = true) ||
            normalized.equals(LOCAL_PROVIDER, ignoreCase = true)
    }

    /** Native word timestamps already target the analysed audio and must not receive UI lead-ahead. */
    fun resolveFormatLeadMs(
        providerName: String?,
        hasWordSync: Boolean,
        isTtml: Boolean,
        lrcLeadMs: Long,
        ttmlLeadMs: Long = 0L,
    ): Long = when {
        isTtml -> ttmlLeadMs
        hasWordSync && isNativeAudioSyncedProvider(providerName) -> 0L
        else -> lrcLeadMs
    }

    /**
     * Returns true when lyrics come from an embedded tag or a native audio-synced provider and
     * must bypass automatic Level 1 tempo scaling and Level 2 audio alignment.
     */
    fun isNativeAudioSyncedLyrics(
        lyricsSource: String?,
        providerName: String?,
    ): Boolean =
        lyricsSource == LyricsEntity.Source.EMBEDDED.value ||
            isNativeAudioSyncedProvider(providerName)

    /** Returns true when a cached [LyricsEntity] comes from a native audio-synced source. */
    fun isNativeAudioSyncedLyrics(lyricsEntity: LyricsEntity?): Boolean =
        isNativeAudioSyncedLyrics(
            lyricsSource = lyricsEntity?.source,
            providerName = lyricsEntity?.providerName,
        )

    /** Returns true if [title] contains an explicit speed/slowed modifier tag. */
    fun hasTempoVariantTitleTag(title: String?): Boolean =
        !title.isNullOrBlank() && TEMPO_TAG_REGEX.containsMatchIn(title)

    /**
     * Resolves actual playback duration in milliseconds from player state (ms) and
     * fallback track metadata (seconds).
     */
    fun resolveSongDurationMs(
        playerDurationMs: Long,
        metadataDurationSec: Int?,
    ): Long =
        when {
            playerDurationMs > 0L -> playerDurationMs
            metadataDurationSec != null && metadataDurationSec > 0 -> metadataDurationSec * 1000L
            else -> 0L
        }

    /**
     * Extracts the end timestamp (ms) of the last non-instrumental lyric entry, or 0L if unavailable.
     */
    fun extractLyricsDurationMs(entries: List<LyricsEntry>): Long {
        var maxEndMs = 0L
        for (entry in entries) {
            if (entry.isInstrumental || entry.time < 0L || entry.text.isBlank()) continue
            val endMs = if (entry.durationMs > 0L) entry.time + entry.durationMs else entry.time
            if (endMs > maxEndMs) {
                maxEndMs = endMs
            }
        }
        return maxEndMs
    }

    /**
     * Computes the automatic playback tempo ratio (`lyricsDurationMs / songDurationMs`) when
     * lyrics appear time-stretched relative to the playing audio, or [DEFAULT_TEMPO_RATIO] (1.0f)
     * when normal/partial/already-synced.
     *
     * Ratios > 1.0f indicate sped-up audio (lyrics must compress toward earlier timestamps).
     * Ratios < 1.0f indicate slowed audio (lyrics must expand toward later timestamps).
     */
    fun computeAutoTempoRatio(
        entries: List<LyricsEntry>,
        songDurationMs: Long,
        songTitle: String? = null,
        lyricsSource: String? = null,
        providerName: String? = null,
    ): Float {
        if (isNativeAudioSyncedLyrics(lyricsSource, providerName)) return DEFAULT_TEMPO_RATIO
        if (entries.isEmpty() || songDurationMs <= 0L) return DEFAULT_TEMPO_RATIO

        val isTagged = hasTempoVariantTitleTag(songTitle)
        val minSongMs = if (isTagged) MIN_SONG_DURATION_TAGGED_MS else MIN_SONG_DURATION_UNTAGGED_MS
        if (songDurationMs < minSongMs) return DEFAULT_TEMPO_RATIO

        var vocalCount = 0
        var firstTimestampMs = Long.MAX_VALUE
        var lyricsLastTimestampMs = 0L
        for (entry in entries) {
            if (entry.isInstrumental || entry.time < 0L || entry.text.isBlank()) continue
            vocalCount++
            if (entry.time < firstTimestampMs) firstTimestampMs = entry.time
            val endMs = if (entry.durationMs > 0L) entry.time + entry.durationMs else entry.time
            if (endMs > lyricsLastTimestampMs) lyricsLastTimestampMs = endMs
        }

        val minLines = if (isTagged) MIN_VOCAL_LINES_TAGGED else MIN_VOCAL_LINES_UNTAGGED
        if (vocalCount < minLines || firstTimestampMs == Long.MAX_VALUE) return DEFAULT_TEMPO_RATIO

        val minEndMs = if (isTagged) MIN_LYRICS_END_TAGGED_MS else MIN_LYRICS_END_UNTAGGED_MS
        val minSpanMs = if (isTagged) MIN_SPAN_TAGGED_MS else MIN_SPAN_UNTAGGED_MS
        val spanMs = lyricsLastTimestampMs - firstTimestampMs
        if (lyricsLastTimestampMs < minEndMs || spanMs < minSpanMs) return DEFAULT_TEMPO_RATIO

        // Guard against long instrumental intros shifting timestamps without tempo change.
        val activeCoverageWithinLyrics = spanMs.toFloat() / lyricsLastTimestampMs.toFloat()
        if (!isTagged && activeCoverageWithinLyrics < 0.55f) return DEFAULT_TEMPO_RATIO

        val rawRatio = lyricsLastTimestampMs.toFloat() / songDurationMs.toFloat()

        // Guard against intro-heavy normal tracks looking slightly slower than song duration.
        if (!isTagged && rawRatio < 1.0f && firstTimestampMs.toFloat() >= songDurationMs * 0.25f) {
            return DEFAULT_TEMPO_RATIO
        }

        val diff = abs(1.0f - rawRatio)
        val minDiff = if (isTagged) MIN_DIFF_TAGGED else MIN_DIFF_UNTAGGED
        val maxDiff = if (isTagged) MAX_DIFF_TAGGED else MAX_DIFF_UNTAGGED
        if (diff < minDiff || diff > maxDiff) return DEFAULT_TEMPO_RATIO

        // Round to 3 decimal places for clean display and deterministic scaling, clamped cleanly.
        val clamped = rawRatio.coerceIn(MIN_TEMPO_RATIO, MAX_TEMPO_RATIO)
        return (clamped * 1000f).roundToInt() / 1000f
    }

    /**
     * Keeps timestamps authored for this audio unless a valid [manualOverride] is set.
     */
    fun resolveTempoRatio(
        entries: List<LyricsEntry>,
        songDurationMs: Long,
        songTitle: String? = null,
        manualOverride: Float? = null,
        autoTempoEnabled: Boolean = true,
        lyricsSource: String? = null,
        providerName: String? = null,
    ): Float {
        if (manualOverride != null && manualOverride.isFinite() && manualOverride > 0f) {
            return manualOverride.coerceIn(MIN_TEMPO_RATIO, MAX_TEMPO_RATIO)
        }
        if (!autoTempoEnabled || isNativeAudioSyncedLyrics(lyricsSource, providerName)) {
            return DEFAULT_TEMPO_RATIO
        }
        return computeAutoTempoRatio(
            entries = entries,
            songDurationMs = songDurationMs,
            songTitle = songTitle,
            lyricsSource = lyricsSource,
            providerName = providerName,
        )
    }

    /**
     * Scales line timestamps (`time`, `durationMs`) and word-by-word [WordTimestamp] bounds
     * (`startTime`, `endTime`) by `t_scaled = t_orig / tempoRatio + offsetMs`.
     */
    fun scaleEntries(
        entries: List<LyricsEntry>,
        tempoRatio: Float,
        offsetMs: Int = 0,
    ): List<LyricsEntry> {
        if (entries.isEmpty() || !tempoRatio.isFinite() || tempoRatio <= 0f) return entries
        val clampedRatio = tempoRatio.coerceIn(MIN_TEMPO_RATIO, MAX_TEMPO_RATIO)
        if (abs(clampedRatio - DEFAULT_TEMPO_RATIO) < 0.005f && offsetMs == 0) return entries

        val ratioDouble = clampedRatio.toDouble()
        val offsetDoubleMs = offsetMs.toDouble()
        val offsetDoubleSec = offsetMs.toDouble() / 1000.0
        return entries.map { entry ->
            if (entry.time < 0L) {
                entry
            } else {
                val scaledTime =
                    ((entry.time.toDouble() / ratioDouble) + offsetDoubleMs)
                        .roundToLong()
                        .coerceAtLeast(0L)
                val scaledDurationMs =
                    if (entry.durationMs > 0L) {
                        (entry.durationMs.toDouble() / ratioDouble).roundToLong().coerceAtLeast(1L)
                    } else {
                        0L
                    }
                val scaledWords =
                    entry.words?.map { word ->
                        val scaledStart = ((word.startTime / ratioDouble) + offsetDoubleSec).coerceAtLeast(0.0)
                        val scaledEnd =
                            ((word.endTime / ratioDouble) + offsetDoubleSec).coerceAtLeast(scaledStart)
                        word.copy(
                            startTime = scaledStart,
                            endTime = scaledEnd,
                        )
                    }
                entry.copy(
                    time = scaledTime,
                    words = scaledWords,
                    durationMs = scaledDurationMs,
                )
            }
        }
    }
}

/**
 * Pure-Kotlin JSON codec and immutable map helpers for per-song manual lyrics tempo overrides.
 */
object LyricsTempoOverrideCodec {
    private const val MAX_STORED_OVERRIDES = 500
    private val json = Json { ignoreUnknownKeys = true }

    fun decode(rawJson: String?): Map<String, Float> {
        if (rawJson.isNullOrBlank()) return emptyMap()
        return runCatching {
            json
                .decodeFromString<Map<String, Float>>(rawJson)
                .mapNotNull { (songId, ratio) ->
                    if (songId.isBlank() || !ratio.isFinite() || ratio <= 0f) {
                        null
                    } else {
                        songId to ratio.coerceIn(LyricsTempoScaler.MIN_TEMPO_RATIO, LyricsTempoScaler.MAX_TEMPO_RATIO)
                    }
                }.toMap(LinkedHashMap())
        }.getOrDefault(emptyMap())
    }

    fun encode(overrides: Map<String, Float>): String {
        if (overrides.isEmpty()) return "{}"
        val trimmed =
            if (overrides.size > MAX_STORED_OVERRIDES) {
                overrides.entries.toList().takeLast(MAX_STORED_OVERRIDES).associate { it.key to it.value }
            } else {
                overrides
            }
        return json.encodeToString(trimmed)
    }

    fun getOverride(
        rawJson: String?,
        songId: String?,
    ): Float? {
        if (songId.isNullOrBlank()) return null
        return decode(rawJson)[songId]
    }

    fun withOverride(
        rawJson: String?,
        songId: String,
        ratio: Float,
    ): String {
        if (songId.isBlank()) return rawJson ?: "{}"
        val clamped =
            ((ratio.coerceIn(LyricsTempoScaler.MIN_TEMPO_RATIO, LyricsTempoScaler.MAX_TEMPO_RATIO)) * 100f)
                .roundToInt() / 100f
        val updated = LinkedHashMap(decode(rawJson))
        updated.remove(songId)
        updated[songId] = clamped
        return encode(updated)
    }

    fun withoutOverride(
        rawJson: String?,
        songId: String?,
    ): String {
        if (songId.isNullOrBlank()) return rawJson ?: "{}"
        val decoded = decode(rawJson)
        if (!decoded.containsKey(songId)) return rawJson ?: "{}"
        val updated = LinkedHashMap(decoded)
        updated.remove(songId)
        return encode(updated)
    }
}
