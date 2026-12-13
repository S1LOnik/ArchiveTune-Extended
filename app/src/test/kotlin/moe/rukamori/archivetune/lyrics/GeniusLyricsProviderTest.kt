package moe.rukamori.archivetune.lyrics

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class GeniusLyricsProviderTest {
    private fun hit(title: String?, artist: String?) = buildJsonObject {
        if (title != null) put("title", title)
        if (artist != null) put("artist_names", artist)
    }

    @Test
    fun rejectsSoloTuEvenWithMatchingOrMissingArtist() {
        for (artist in listOf("Otro", "scary vamp", "Vamp", "", null)) {
            assertNull(GeniusLyricsProvider.bestMatch(listOf(hit("Solo Tu", artist)), "[NIGHTCORE] 21", "scary vamp"))
        }
    }

    @Test
    fun requiresBothFieldsAndWholeShortTitles() {
        val hits = listOf(
            hit("21", "Millionaires"), hit("21", "scary"), hit("21", null),
            hit(null, "scary vamp"), hit("121", "scary vamp"), hit("21 Guns", "scary vamp"),
        )
        assertNull(GeniusLyricsProvider.bestMatch(hits, "[NIGHTCORE] 21", "scary vamp"))
        assertNull(GeniusLyricsProvider.bestMatch(hits, "21", ""))
        assertNull(GeniusLyricsProvider.bestMatch(hits, "[nightcore]", "scary vamp"))
    }

    @Test
    fun acceptsNumericSongWithMatchingArtistAcrossTempoLabels() {
        val genuine = hit("21", "Millionaires")
        for (title in listOf("21", "[NIGHTCORE] 21", "nightcore - 21", "21 (sped up)", "21 [slowed + reverb]")) {
            val hits = listOf(hit("Solo Tu", "Millionaires"), genuine)
            assertEquals(title, genuine, GeniusLyricsProvider.bestMatch(hits, title, "millionaires - Topic"))
        }
    }

    @Test
    fun acceptsPrimaryArtistAndIgnoresPresentationNoise() {
        val genuine = buildJsonObject {
            put("title", "Moonlight Shadow (Official Video)")
            put("artist_names", "Mike Oldfield & Maggie Reilly")
            putJsonObject("primary_artist") { put("name", "Mike Oldfield") }
        }
        val hits = listOf(hit("Moonlight Shadow", "Mike"), hit("Moonlight", "Mike Oldfield"), genuine)
        assertEquals(genuine, GeniusLyricsProvider.bestMatch(hits, "Moonlight Shadow", "Mike Oldfield"))
    }

    @Test
    fun ranksExactMatchAboveCloseTokenMatch() {
        val exact = hit("The Sound of Silence", "Simon & Garfunkel")
        val close = hit("Sound of Silence", "Simon Garfunkel")
        val wrong = hit("The Sound of Music", "Simon Garfunkel")
        fun best(vararg hits: JsonObject) =
            GeniusLyricsProvider.bestMatch(hits.toList(), "The Sound of Silence", "Simon & Garfunkel")

        assertNull(best(wrong))
        assertEquals(close, best(wrong, close))
        assertEquals(exact, best(close, exact))
    }
}
