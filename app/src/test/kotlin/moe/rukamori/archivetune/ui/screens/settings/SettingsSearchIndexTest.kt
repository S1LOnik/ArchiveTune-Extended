/*
 * ArchiveTune (2026)
 * © Rukamori — github.com/rukamori
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package moe.rukamori.archivetune.ui.screens.settings

import moe.rukamori.archivetune.ui.screens.settings.SettingsSearchIndex.Entry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SettingsSearchIndexTest {
    private val entries = listOf(
        Entry("Connect Last.fm", scrollKey = "lastfm_connect_button"),
        Entry("Spotify direct quality", listOf("bitrate", "lossless")),
        Entry("Audio quality", description = "Adapt to network conditions", scrollKey = "audio_quality"),
        Entry("Clear image cache", scrollKey = "clear_image_cache"),
        Entry("Song cache size", scrollKey = "song_cache_size"),
        Entry("ArchiveTune Connect", key = "connect_pc"),
        Entry("GitHub lyrics", scrollKey = "github_lyrics"),
        Entry("Tempo-synced lyrics", scrollKey = "lyrics_audio_align_enabled"),
        Entry("Smart DJ Automix", scrollKey = "smart_dj_automix"),
        Entry("Crossfade duration", scrollKey = "crossfade_duration"),
        Entry("Crossfade", scrollKey = "crossfade"),
        Entry("Audio normalization", scrollKey = "audio_normalization"),
        Entry("Skip silence", scrollKey = "skip_silence"),
        Entry("Discord rich presence", scrollKey = "discord_presence"),
        Entry("Dark theme", context = listOf("Appearance")),
    )
    private val index = SettingsSearchIndex.Index(entries)

    private fun results(query: String) = index.search(query).map(entries::get)

    @Test
    fun exactTitleOutranksLongerPrefixAndNormalizesSeparators() {
        assertEquals("Crossfade", results(" CROSSFADE ").first().title)
        assertEquals("skip_silence", results("Skip-silence!").first().key)
    }

    @Test
    fun partialDescriptionAndSynonymsMatch() {
        assertEquals("Crossfade duration", results("crossfa dur").first().title)
        assertEquals("Audio quality", results("network conditions").first().title)
        assertEquals("Dark theme", results("night mode").first().title)
    }

    @Test
    fun commonQueriesPrioritizeTheirPrimaryControl() {
        val expected = mapOf(
            "auto quality" to "audio_quality",
            "bitrate" to "audio_quality",
            "lossless" to "audio_quality",
            "nightcore" to "lyrics_audio_align_enabled",
            "github lyrics" to "github_lyrics",
            "smart dj" to "smart_dj_automix",
            "cache" to "song_cache_size",
            "discord" to "discord_presence",
            "connect" to "connect_pc",
            "normalize" to "audio_normalization",
        )
        expected.forEach { (query, key) -> assertEquals(query, key, results(query).first().key) }
    }

    @Test
    fun strictMatchesExcludePartialFallbackAndTiesKeepCatalogOrder() {
        assertEquals(listOf("GitHub lyrics"), results("github lyrics").map { it.title })
        val tied = SettingsSearchIndex.Index(listOf(Entry("Audio"), Entry("Audio")))
        assertEquals(listOf(0, 1), tied.search("audio"))
    }

    @Test
    fun blankPunctuationAndUnknownQueriesReturnNothing() {
        for (query in listOf("", "   ", "...!", "zzzqqqxxx")) assertTrue(results(query).isEmpty())
    }

    @Test
    fun nestedDestinationsAndScrollArgumentsUseRegisteredRoutes() {
        assertEquals("settings/discord", searchableSettingsRoute("integration", "discord_presence"))
        assertEquals("settings/lastfm", searchableSettingsRoute("integration", "lastfm_account"))
        assertEquals("settings/player?scrollTo=audio_quality", searchableSettingsRoute("playback", "audio_quality"))
        assertEquals("settings/lyrics/providers?scrollTo=github_lyrics", searchableSettingsRoute("lyrics_providers", "github_lyrics"))
        assertEquals("settings/storage", searchableSettingsRoute("storage", "song_cache_size"))
        assertEquals("settings/appearance/lyrics_animations", searchableSettingsRoute("lyrics", "lyrics_animations"))
    }
}
