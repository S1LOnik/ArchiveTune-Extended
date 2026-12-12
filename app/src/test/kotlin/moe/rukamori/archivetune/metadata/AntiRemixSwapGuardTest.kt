package moe.rukamori.archivetune.metadata

import moe.rukamori.archivetune.metadata.AntiRemixSwapGuard.Recording
import moe.rukamori.archivetune.metadata.AntiRemixSwapGuard.Version
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AntiRemixSwapGuardTest {
    private val studio = Recording("A Song", "An Artist", 180_000)

    @Test
    fun recognizesAllVersionTokensAndSpeedAliases() {
        val variants = mapOf(
            "Nightcore" to Version.NIGHTCORE,
            "Sped Up" to Version.SPED_UP,
            "SPEED-UP" to Version.SPED_UP,
            "ＳＰＥＥＤ ＵＰ" to Version.SPED_UP,
            "Slowed" to Version.SLOWED,
            "Reverb" to Version.REVERB,
            "Remix" to Version.REMIX,
            "Edit" to Version.EDIT,
            "V.I.P" to Version.VIP,
            "Mash-Up" to Version.MASHUP,
            "Cover" to Version.COVER,
            "Live" to Version.LIVE,
            "Acoustic" to Version.ACOUSTIC,
            "Instrumental" to Version.INSTRUMENTAL,
            "8D" to Version.EIGHT_D,
            "Phonk" to Version.PHONK,
            "Bootleg" to Version.BOOTLEG,
            "Extended" to Version.EXTENDED,
            "Radio Edit" to Version.RADIO_EDIT,
            "Pitched" to Version.PITCHED,
            "Chopped" to Version.CHOPPED,
            "Screwed" to Version.SCREWED,
            "Flip" to Version.FLIP,
            "Anti Nightcore" to Version.ANTI_NIGHTCORE,
            "Karaoke" to Version.KARAOKE,
            "Hardstyle" to Version.HARDSTYLE,
            "Bass Boosted" to Version.BASS_BOOSTED,
        )
        for ((title, version) in variants) {
            val variant = studio.copy(title = "A Song ($title)")
            assertEquals(title, setOf(version), AntiRemixSwapGuard.versionTokens(variant))
            assertTrue(title, AntiRemixSwapGuard.canSwap(variant, variant))
            assertFalse(title, AntiRemixSwapGuard.canSwap(studio, variant))
            assertFalse(title, AntiRemixSwapGuard.canSwap(variant, studio))
        }
    }

    @Test
    fun requiresExactVersionSetsAndSameNamedMix() {
        fun track(title: String) = studio.copy(title = title)
        assertTrue(AntiRemixSwapGuard.canSwap(track("A Song [speed-up]"), track("A Song (Sped Up)")))
        assertFalse(AntiRemixSwapGuard.canSwap(track("A Song [Slowed + Reverb]"), track("A Song (Slowed)")))
        assertFalse(AntiRemixSwapGuard.canSwap(track("A Song [Artist A Remix]"), track("A Song - Artist B Remix")))
        assertTrue(AntiRemixSwapGuard.canSwap(track("A Song (Artist A Remix)"), track("A Song — ARTIST A remix")))
        assertFalse(AntiRemixSwapGuard.canSwap(track("A Song (Radio Edit)"), track("A Song (Extended Edit)")))
        assertFalse(AntiRemixSwapGuard.canSwap(studio.copy(artist = "An Artist Nightcore"), studio))
        assertTrue(AntiRemixSwapGuard.versionTokens(track("Livewire editor")).isEmpty())
    }

    @Test
    fun requiresKnownDurationWithinTwoSecondsEvenForExactIsrc() {
        assertTrue(AntiRemixSwapGuard.exactIsrcMatches("us-rc1-76-07839", " USRC17607839 "))
        assertFalse(AntiRemixSwapGuard.exactIsrcMatches(null, null))
        assertFalse(AntiRemixSwapGuard.exactIsrcMatches("USRC17607839", "USRC17607830"))
        for (delta in listOf(-2_000L, -1L, 0L, 1L, 2_000L)) {
            assertTrue("delta $delta", AntiRemixSwapGuard.canSwap(studio, studio.copy(durationMs = 180_000 + delta)))
        }
        for (duration in listOf(null, 0L, -1L, 177_999L, 182_001L)) {
            assertFalse("duration $duration", AntiRemixSwapGuard.canSwap(studio, studio.copy(durationMs = duration)))
        }
    }
}
