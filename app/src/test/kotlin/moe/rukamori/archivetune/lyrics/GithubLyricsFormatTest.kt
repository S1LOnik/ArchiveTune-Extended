/*
 * ArchiveTune (2026)
 * © Rukamori — github.com/rukamori
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package moe.rukamori.archivetune.lyrics

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class GithubLyricsFormatTest {
    private val youtube = "yt:dQw4w9WgXcQ"
    private val spotify = "sp:0123456789ABCDEFGHIJKL"
    private val isrc = "isrc:USRC17607839"
    private val record = LyricsDbRecord(
        track = LyricsDbTrack("Ｓong Name", "Beyoncé", 201_999, listOf(isrc, spotify, youtube)),
        lrc = "[00:01.20]First line\r\n[00:03.456]Second line\n",
        words = listOf(LyricsDbWord(1_200, 1_500, "First")),
    )

    @Test
    fun exactKeysAndNormalizedBucketsFollowPipeline() {
        assertEquals(youtube, lyricsExactKey("yt", "dQw4w9WgXcQ"))
        assertEquals(spotify, lyricsExactKey("sp", "0123456789ABCDEFGHIJKL"))
        assertEquals(isrc, lyricsExactKey("isrc", "us-rc1-76-07839"))
        assertNull(lyricsExactKey("yt", "invalid"))
        assertNull(lyricsExactKey("sp", "0123456789ABCDE-GHIJKL"))
        assertNull(lyricsExactKey("isrc", "000000000000"))
        val normalized = LyricsDbTrack(" song\u00A0  NAME ", "BEYONCE\u0301", 200_001, emptyList())
        assertEquals(record.track.signature(), normalized.signature())
        assertFalse(record.track.signature() == normalized.copy(durationMs = 202_000).signature())
        assertEquals(listOf(youtube, spotify, isrc, normalized.signature()), record.track.indexKeys())
        assertEquals("tracks/ba/ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad.json", lyricsBucket("abc".encodeToByteArray()))
    }

    @Test
    fun loadsExactSpotifyIdentityAfterMissingYouTubeBucket() = runBlocking {
        val bytes = LyricsDbJson.encode(record).encodeToByteArray()
        val path = lyricsBucket(bytes)
        val missing = lyricsBucket("missing".encodeToByteArray())
        val index = LyricsDbJson.index("""{"schema_version":1,"keys":{"$youtube":"$missing","$spotify":"$path"}}""".encodeToByteArray())
        val requests = mutableListOf<String>()
        val result = lookupGithubLyrics(index, record.track.lookupKeys()) {
            requests += it
            if (it == path) bytes else null
        }
        assertEquals(listOf(missing, path), requests)
        assertEquals(record, result)
    }

    @Test
    fun fallsBackToSignatureAfterUnsafeWrongHashAndWrongIdentityBuckets() = runBlocking {
        val norm = record.track.signature()
        val bytes = LyricsDbJson.encode(record).encodeToByteArray()
        val path = lyricsBucket(bytes)
        val wrongBytes = LyricsDbJson.encode(record.copy(track = record.track.copy(keys = emptyList()))).encodeToByteArray()
        val wrongIdentity = lyricsBucket(wrongBytes)
        val wrongHash = lyricsBucket("wrong hash".encodeToByteArray())
        val index = LyricsDbIndex(1, linkedMapOf(
            youtube to "tracks/00/../index.json",
            spotify to wrongHash,
            isrc to wrongIdentity,
            norm to path,
        ))
        val requests = mutableListOf<String>()
        assertEquals(record, lookupGithubLyrics(index, record.track.lookupKeys()) {
            requests += it
            if (it == wrongIdentity) wrongBytes else bytes
        })
        assertEquals(listOf(wrongHash, wrongIdentity, path), requests)
        assertNull(lookupGithubLyrics(index, listOf(youtube, isrc)) { wrongBytes })
    }

    @Test
    fun cacheHitsExactIdBeforeFallbackAndSkipsMismatchedIsrc() = runBlocking {
        val wanted = record.track.copy(title = "Song Name (Nightcore)")
        val variant = record.copy(track = wanted.copy(keys = emptyList()), lrc = "[00:01.00]Variant")
        val reads = mutableListOf<String>()
        val stored = mapOf(isrc to record, variant.track.signature() to variant)
        val result = lookupCachedLyrics(wanted.lookupKeys(), wanted::accepts) { key ->
            reads += key
            stored[key]?.let { "GitHub Lyrics" to it }
        }
        assertEquals(variant.lrc, result?.lyrics)
        assertEquals(listOf(youtube, spotify, isrc, variant.track.signature()), reads)
        assertEquals(record.lrc, lookupCachedLyrics(wanted.lookupKeys(), wanted::accepts) { key ->
            if (key == youtube) "Local Lyrics DB" to record else error("Exact hit should stop disk lookup")
        }?.lyrics)
    }

    @Test
    fun githubFallsBackToAdjacentBucketAndValidatesActualDuration() = runBlocking {
        val wanted = record.track.copy(durationMs = 201_999, keys = listOf(isrc))
        val wrongVersion = record.copy(track = wanted.copy(title = "Song Name (Remix)"))
        val close = record.copy(track = wanted.copy(durationMs = 203_999, keys = emptyList()))
        val tooFar = close.copy(track = close.track.copy(durationMs = 204_000))
        val entries = listOf(wrongVersion, close, tooFar).associateWith { LyricsDbJson.encode(it).encodeToByteArray() }
        val payloads = entries.values.associateBy(::lyricsBucket)
        val index = LyricsDbIndex(1, mapOf(
            isrc to lyricsBucket(entries.getValue(wrongVersion)),
            close.track.signature() to lyricsBucket(entries.getValue(close)),
            tooFar.track.signature() to lyricsBucket(entries.getValue(tooFar)),
        ))
        assertEquals(close, lookupGithubLyrics(index, wanted.lookupKeys(), wanted::accepts) { payloads[it] })
        val adjacentButTooFar = close.track.copy(durationMs = 203_999)
        val shorter = wanted.copy(durationMs = 201_998)
        assertTrue(adjacentButTooFar.signature() in shorter.lookupKeys())
        assertFalse(shorter.accepts(adjacentButTooFar.signature(), adjacentButTooFar))
        assertFalse(wanted.accepts(isrc, wrongVersion.track))
    }

    @Test
    fun roundTripsPipelineJsonLinesWithAndWithoutWordTimings() = runBlocking {
        val pipelineLine = """{"schema_version":1,"track":{"title":"Night","artist":"Example","duration_ms":10000,"keys":["yt:dQw4w9WgXcQ"]},"lrc":"[00:01.20]First line","words":[{"start_ms":1200,"end_ms":1500,"text":"First"}]}"""
        val plain = record.copy(lrc = "[00:01.20]First\u2028line\r\n[00:03.456]Second line\n", words = emptyList())
        val input = "$pipelineLine\r\n \n${LyricsDbJson.encode(plain)}"
        val rows = mutableListOf<LyricsDbRecord>()
        assertEquals(2, LyricsDbJson.readJsonLines(input.byteInputStream()) { rows += it })
        assertEquals(listOf(LyricsDbWord(1_200, 1_500, "First")), rows.first().words)
        assertEquals(plain, rows.last())
        val exported = rows.joinToString("\n", postfix = "\n", transform = LyricsDbJson::encode)
        assertEquals(pipelineLine, exported.lineSequence().first())
        assertFalse(exported.lines()[1].contains("\"words\""))
        val imported = mutableListOf<LyricsDbRecord>()
        assertEquals(2, LyricsDbJson.readJsonLines(exported.byteInputStream()) { imported += it })
        assertEquals(rows, imported)
    }

    @Test
    fun rejectsInvalidSchemaAndOutOfOrderTimestamps() {
        assertThrows(IllegalArgumentException::class.java) {
            LyricsDbJson.index("""{"schema_version":2,"keys":{}}""".encodeToByteArray())
        }
        assertThrows(IllegalArgumentException::class.java) { LyricsDbJson.encode(record.copy(schemaVersion = 2)) }
        assertThrows(IllegalArgumentException::class.java) {
            LyricsDbJson.encode(record.copy(lrc = "[00:03.00]Later\n[00:01.00]Earlier"))
        }
        assertThrows(IllegalArgumentException::class.java) {
            LyricsDbJson.encode(record.copy(lrc = "[00:01.20]First line\r"))
        }
        assertThrows(IllegalArgumentException::class.java) {
            LyricsDbJson.encode(record.copy(track = record.track.copy(keys = listOf(youtube, isrc))))
        }
        assertThrows(IllegalArgumentException::class.java) {
            runBlocking { LyricsDbJson.readJsonLines(ByteArray(LYRICS_RECORD_LIMIT + 2) { 'x'.code.toByte() }.inputStream()) {} }
        }
    }
}
