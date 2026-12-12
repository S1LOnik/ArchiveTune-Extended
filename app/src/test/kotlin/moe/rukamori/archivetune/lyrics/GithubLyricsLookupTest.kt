package moe.rukamori.archivetune.lyrics

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GithubLyricsLookupTest {
    private val track = LyricsDbTrack("Посреди ночи (Nightcore)", "Луна FM", 201_999, emptyList())

    @Test
    fun equivalentVariantsResolveThroughPublishedIndexAndCache() = runBlocking {
        for ((request, published) in listOf(
            track.title to "Nightcore - ПОСРЕДИ ночи",
            "nightcore - I can’t stop" to "I can't stop (Nightcore)",
            "Ночь City [Sped-Up]" to "Ночь City (Sped Up)",
            "Ночь — slowed & reverb" to "Ночь (Slowed + Reverb)",
            "Ночь [Remix]" to "Ночь (Remix)",
            "Ночь [Reverb]" to "Ночь - Reverb",
        )) {
            val wanted = track.copy(title = request, artist = "ЛУНА  FM - Topic")
            val lookup = GithubLyricsLookup(wanted)
            assertEquals(wanted.signature(), lookup.keys.first())
            val stored = LyricsDbRecord(track = track.copy(title = published, durationMs = 203_999), lrc = "[00:01.00]Test")
            val bytes = LyricsDbJson.encode(stored).encodeToByteArray()
            val key = stored.track.signature()
            val index = LyricsDbIndex(1, mapOf(key to lyricsBucket(bytes)))
            assertEquals(request, stored, lookupGithubLyrics(index, lookup.keys, lookup::accepts) { bytes })
            assertEquals(stored.lrc, lookupCachedLyrics(lookup.keys, lookup::accepts) {
                if (it == key) GITHUB_PROVIDER to stored else null
            }?.lyrics)
        }
    }

    @Test
    fun aliasesCannotAuthorizeAnIsrcSwapOrOutrankOriginalKeys() {
        val isrc = "isrc:USRC17607839"
        val wanted = track.copy(keys = listOf(isrc))
        val lookup = GithubLyricsLookup(wanted)
        assertEquals(wanted.lookupKeys(), lookup.keys.take(wanted.lookupKeys().size))
        assertFalse(lookup.accepts(isrc, wanted.copy(title = "Посреди ночи")))
        val slowed = GithubLyricsLookup(track.copy(title = "City (Slowed + Reverb)"))
        val dry = track.copy(title = "City (Slowed)")
        assertFalse(slowed.accepts(dry.signature(), dry))
    }

    @Test
    fun cannotDropVersionArtistOrDurationEvidence() {
        val lookup = GithubLyricsLookup(track.copy(durationMs = 201_998))
        val alias = track.copy(title = "Nightcore - Посреди ночи")
        val distant = alias.copy(durationMs = 203_999)
        assertTrue(distant.signature() in lookup.keys)
        for (candidate in listOf(
            distant, alias.copy(artist = "Луна"), alias.copy(durationMs = 0),
            track.copy(title = "Посреди ночи"), track.copy(title = "Посреди ночи (Anti-Nightcore)"),
            track.copy(title = "Посреди ночи (Sped Up)"), track.copy(title = "Посреди ночи (Nightcore Remix)"),
            track.copy(title = "Пoсреди ночи (Nightcore)"), // Latin o
        )) assertFalse(lookup.accepts(candidate.signature(), candidate))
        val named = GithubLyricsLookup(track.copy(title = "City (Alice Remix)"))
        val other = track.copy(title = "City (Bob Remix)")
        assertFalse(named.accepts(other.signature(), other))
        val full = GithubLyricsLookup(track.copy(artist = "Луна FM, Remix"), track.artist)
        assertFalse(full.accepts(track.signature(), track))
    }
}
