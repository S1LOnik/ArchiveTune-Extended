/*
 * ArchiveTune (2026)
 * © Rukamori — github.com/rukamori
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package moe.rukamori.archivetune.lyrics

import kotlinx.serialization.Required
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import moe.rukamori.archivetune.metadata.AntiRemixSwapGuard
import moe.rukamori.archivetune.metadata.AntiRemixSwapGuard.Recording
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.nio.ByteBuffer
import java.security.MessageDigest
import java.text.Normalizer
import java.util.Locale

@Serializable
internal data class LyricsDbTrack(
    val title: String,
    val artist: String,
    @SerialName("duration_ms") val durationMs: Long,
    val keys: List<String>,
) {
    fun signature(bucket: Long = durationMs / 2_000): String =
        "norm:" + lyricsDigest("${normalizeLyricsIdentity(title)}\u0000${normalizeLyricsIdentity(artist)}\u0000$bucket".encodeToByteArray())

    fun indexKeys(): List<String> = orderedExactKeys() + if (hasSignature()) listOf(signature()) else emptyList()

    fun lookupKeys(): List<String> {
        val bucket = durationMs / 2_000
        return indexKeys() + if (hasSignature()) listOf(signature(bucket - 1), signature(bucket + 1)) else emptyList()
    }

    fun accepts(key: String, candidate: LyricsDbTrack): Boolean {
        if (key !in candidate.indexKeys()) return false
        if (key.startsWith("yt:") || key.startsWith("sp:")) return key in keys
        if (!AntiRemixSwapGuard.canSwap(Recording(title, artist, durationMs), Recording(candidate.title, candidate.artist, candidate.durationMs))) {
            return false
        }
        return if (key.startsWith("isrc:")) key in keys else
            normalizeLyricsIdentity(title) == normalizeLyricsIdentity(candidate.title) &&
                normalizeLyricsIdentity(artist) == normalizeLyricsIdentity(candidate.artist)
    }

    private fun hasSignature(): Boolean = durationMs > 0 && title.isNotBlank() && artist.isNotBlank()

    private fun orderedExactKeys(): List<String> = keys.sortedBy {
        when (it.substringBefore(':')) {
            "yt" -> 0
            "sp" -> 1
            else -> 2
        }
    }
}

@Serializable
internal data class LyricsDbWord(
    @SerialName("start_ms") val startMs: Long,
    @SerialName("end_ms") val endMs: Long,
    val text: String,
)

@Serializable
internal data class LyricsDbRecord(
    @Required @SerialName("schema_version") val schemaVersion: Int = 1,
    @SerialName("hq_version") val hqVersion: Int? = null,
    val track: LyricsDbTrack,
    val lrc: String,
    val words: List<LyricsDbWord> = emptyList(),
) {
    val resolvedHqVersion: Int
        get() = (hqVersion ?: 0).coerceAtLeast(0)
}

@Serializable
internal data class LyricsDbIndex(
    @SerialName("schema_version") val schemaVersion: Int,
    val keys: Map<String, String>,
)

internal const val LYRICS_RECORD_LIMIT = 256 * 1024
internal const val LYRICS_INDEX_LIMIT = 32 * 1024 * 1024
internal const val LYRICS_LIBRARY_LIMIT = 128L * 1024 * 1024
internal const val DEFAULT_LYRICS_REPOSITORY = "S1LOnik/archivetune-lyrics-db"
private val whitespace = Regex("[\\p{Z}\\u0009-\\u000d\\u0085]+")
private val timestamp = Regex("""^\[([0-9]{2,3}):([0-9]{2})\.([0-9]{2,3})](.+)$""", RegexOption.DOT_MATCHES_ALL)
private val youtubeId = Regex("[A-Za-z0-9_-]{11}")
private val spotifyId = Regex("[A-Za-z0-9]{22}")
private val isrcId = Regex("[A-Z]{2}[A-Z0-9]{3}[0-9]{7}")
private val repositoryName = Regex("[A-Za-z0-9-]+/[A-Za-z0-9_.-]+")

internal fun validLyricsRepository(value: String): Boolean =
    value.length <= 140 && repositoryName.matches(value) && value.substringAfter('/') !in setOf(".", "..")

private fun normalizeLyricsIdentity(value: String): String = buildString {
    val normalized = Normalizer.normalize(value, Normalizer.Form.NFKC)
    var offset = 0
    while (offset < normalized.length) {
        val codePoint = normalized.codePointAt(offset)
        append(String(Character.toChars(codePoint)).lowercase(Locale.ROOT))
        offset += Character.charCount(codePoint)
    }
}.replace(whitespace, " ").trim(' ')

internal fun lyricsDigest(bytes: ByteArray): String =
    MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(Locale.ROOT, it) }

internal fun lyricsBucket(bytes: ByteArray): String {
    val digest = lyricsDigest(bytes)
    return "tracks/${digest.take(2)}/$digest.json"
}

internal fun lyricsExactKey(provider: String, id: String): String? {
    val canonical = when (provider) {
        "yt" -> id.takeIf(youtubeId::matches)
        "sp" -> id.takeIf(spotifyId::matches)
        "isrc" -> id.filterNot { it == '-' }.map { if (it in 'a'..'z') it.uppercaseChar() else it }
            .joinToString("").takeIf(isrcId::matches)
        else -> null
    }
    return canonical?.let { "$provider:$it" }
}

internal object LyricsDbJson {
    private val json = Json { ignoreUnknownKeys = true }

    fun encode(record: LyricsDbRecord): String {
        validate(record)
        return json.encodeToString(LyricsDbRecord.serializer(), record).also {
            require(it.encodeToByteArray().size <= LYRICS_RECORD_LIMIT)
        }
    }

    fun decode(bytes: ByteArray): LyricsDbRecord {
        require(bytes.size <= LYRICS_RECORD_LIMIT)
        return json.decodeFromString(LyricsDbRecord.serializer(), strictUtf8(bytes)).also { encode(it) }
    }

    fun index(bytes: ByteArray): LyricsDbIndex {
        require(bytes.size <= LYRICS_INDEX_LIMIT)
        return json.decodeFromString(LyricsDbIndex.serializer(), strictUtf8(bytes)).also {
            require(it.schemaVersion == 1)
        }
    }

    private fun strictUtf8(bytes: ByteArray): String = Charsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes)).toString()

    private fun validate(record: LyricsDbRecord) {
        val track = record.track
        require(record.schemaVersion == 1)
        record.hqVersion?.let { require(it >= 0) }
        require(validText(track.title, 1024) && validText(track.artist, 1024))
        require(track.durationMs in 1..14_400_000)
        require(track.keys.size <= 64 && track.keys.zipWithNext().all { (left, right) -> left < right })
        require(track.keys.all { lyricsExactKey(it.substringBefore(':'), it.substringAfter(':')) == it })
        require(record.lrc.encodeToByteArray().size <= 64 * 1024)
        val maxTime = track.durationMs + 2_000
        var previous = 0L
        val lines = record.lrc.removeSuffix("\r\n").let { if (it == record.lrc) it.removeSuffix("\n") else it }
        for (line in lines.splitToSequence("\r\n", "\n")) {
            val match = requireNotNull(timestamp.matchEntire(line))
            val (_, minutes, seconds, fraction, text) = match.groupValues
            require(seconds.toInt() < 60 && validText(text, 64 * 1024))
            val time = minutes.toLong() * 60_000 + seconds.toLong() * 1_000 +
                fraction.toLong() * if (fraction.length == 2) 10 else 1
            require(time in previous..maxTime)
            previous = time
        }
        previous = 0
        for (word in record.words) {
            require(word.startMs in previous..maxTime && word.endMs in word.startMs..maxTime && validText(word.text, 256))
            previous = word.startMs
        }
    }

    private fun validText(text: String, maxBytes: Int): Boolean =
        text.replace(whitespace, " ").trim(' ').isNotEmpty() &&
            text.none(Char::isISOControl) && text.encodeToByteArray().size <= maxBytes

    suspend fun readJsonLines(input: InputStream, onRecord: suspend (LyricsDbRecord) -> Unit): Int {
        val source = input.buffered()
        val line = ByteArrayOutputStream()
        var bytes = 0L
        var count = 0
        while (true) {
            val value = source.read()
            if (value == -1 || value == '\n'.code) {
                if (line.size() > 0) {
                    val record = line.toByteArray()
                    if (record.any { it !in JSON_WHITESPACE }) {
                        onRecord(decode(record))
                        count++
                    }
                    line.reset()
                }
                if (value == -1) return count
            } else {
                require(line.size() < LYRICS_RECORD_LIMIT + 1)
                line.write(value)
            }
            require(++bytes <= LYRICS_LIBRARY_LIMIT)
        }
    }

    private val JSON_WHITESPACE = setOf(' '.code.toByte(), '\t'.code.toByte(), '\r'.code.toByte())
}

internal suspend fun lookupGithubLyrics(
    index: LyricsDbIndex,
    keys: List<String>,
    accept: (String, LyricsDbTrack) -> Boolean = { key, track -> key in track.indexKeys() },
    onMatched: ((key: String, path: String) -> Unit)? = null,
    readBucket: suspend (String) -> ByteArray?,
): LyricsDbRecord? {
    val paths = mutableMapOf<String, LyricsDbRecord?>()
    for (key in keys) {
        val path = index.keys[key] ?: continue
        if (!BUCKET_PATH.matches(path) || path.substring(7, 9) != path.substring(10, 12)) continue
        if (path !in paths) {
            val bytes = readBucket(path)
            paths[path] = bytes?.takeIf { lyricsBucket(it) == path }
                ?.let { runCatching { LyricsDbJson.decode(it) }.getOrNull() }
        }
        val record = paths[path] ?: continue
        if (accept(key, record.track)) {
            onMatched?.invoke(key, path)
            return record
        }
    }
    return null
}

internal fun resolveGithubBucketMatch(index: LyricsDbIndex, keys: List<String>): Pair<String, String>? {
    for (key in keys) {
        val path = index.keys[key] ?: continue
        if (BUCKET_PATH.matches(path) && path.substring(7, 9) == path.substring(10, 12)) {
            return key to path
        }
    }
    return null
}

private val BUCKET_PATH = Regex("tracks/[0-9a-f]{2}/[0-9a-f]{64}\\.json")
