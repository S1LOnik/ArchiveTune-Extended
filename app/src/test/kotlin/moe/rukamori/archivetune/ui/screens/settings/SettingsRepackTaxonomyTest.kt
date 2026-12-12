/*
 * ArchiveTune (2026)
 * © Rukamori — github.com/rukamori
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package moe.rukamori.archivetune.ui.screens.settings

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SettingsRepackTaxonomyTest {
    @Test
    fun `root taxonomy contains exactly 7 sections in order`() {
        val sections = SettingsRepackTaxonomy.rootSections
        assertEquals(7, sections.size)
        assertEquals(
            listOf(
                RootSettingsSectionId.ACCOUNTS_SOURCES,
                RootSettingsSectionId.PLAYBACK_AUDIO,
                RootSettingsSectionId.LYRICS,
                RootSettingsSectionId.DOWNLOADS_STORAGE,
                RootSettingsSectionId.APPEARANCE,
                RootSettingsSectionId.CONNECT_INTEGRATIONS,
                RootSettingsSectionId.SYSTEM,
            ),
            sections.map { it.id },
        )
        assertEquals(
            listOf(
                "Accounts & Sources",
                "Playback & Audio",
                "Lyrics",
                "Downloads & Storage",
                "Appearance",
                "Connect & Integrations",
                "System",
            ),
            sections.map { it.title },
        )
    }

    @Test
    fun `debug settings and logcat live under system developer submenu not root`() {
        val systemSection =
            SettingsRepackTaxonomy.rootSections.first { it.id == RootSettingsSectionId.SYSTEM }

        assertTrue("system_developer" in systemSection.rootVisibleKeys)
        assertFalse("developer_options" in systemSection.rootVisibleKeys)
        assertFalse("logcat" in systemSection.rootVisibleKeys)

        val developerSubmenu =
            systemSection.submenus[SettingsRepackTaxonomy.DEVELOPER_SUBMENU_ROUTE].orEmpty()
        assertEquals(
            listOf("developer_options", "logcat"),
            developerSubmenu.map { it.key },
        )
        assertEquals(
            listOf(
                SettingsRepackTaxonomy.DEBUG_SETTINGS_ROUTE,
                SettingsRepackTaxonomy.LOGCAT_ROUTE,
            ),
            developerSubmenu.map { it.route },
        )
        assertTrue(SettingsRepackTaxonomy.DEVELOPER_SUBMENU_ROUTE in systemSection.reachableRoutes)
        assertTrue(SettingsRepackTaxonomy.DEBUG_SETTINGS_ROUTE in systemSection.reachableRoutes)
        assertTrue(SettingsRepackTaxonomy.LOGCAT_ROUTE in systemSection.reachableRoutes)
    }

    @Test
    fun `unified lyrics tabs cover all 4 screens and preserve deep link resolution`() {
        val lyricsSection =
            SettingsRepackTaxonomy.rootSections.first { it.id == RootSettingsSectionId.LYRICS }

        assertEquals(4, LyricsSettingsTab.entries.size)
        assertEquals(
            listOf(
                "settings/lyrics",
                "settings/lyrics/providers",
                "settings/appearance/lyrics_animations",
                "settings/lyrics/romanisation",
            ),
            LyricsSettingsTab.entries.map { it.route },
        )
        assertEquals(
            LyricsSettingsTab.entries.map { it.route },
            lyricsSection.reachableRoutes,
        )

        assertEquals(
            LyricsSettingsTab.GENERAL,
            LyricsSettingsTab.fromRoute("settings/lyrics?scrollTo=lyrics_audio_align"),
        )
        assertEquals(
            LyricsSettingsTab.PROVIDERS,
            LyricsSettingsTab.fromRoute("settings/lyrics/providers"),
        )
        assertEquals(
            LyricsSettingsTab.ANIMATIONS,
            LyricsSettingsTab.fromRoute("settings/appearance/lyrics_animations"),
        )
        assertEquals(
            LyricsSettingsTab.ROMANIZATION,
            LyricsSettingsTab.fromRoute("settings/lyrics/romanisation"),
        )

        assertEquals(LyricsSettingsTab.PROVIDERS, LyricsSettingsTab.fromScrollKey("lyrics_order"))
        assertEquals(LyricsSettingsTab.PROVIDERS, LyricsSettingsTab.fromScrollKey("enable_musixmatch"))
        assertEquals(LyricsSettingsTab.ROMANIZATION, LyricsSettingsTab.fromScrollKey("romanize_japanese"))
        assertEquals(LyricsSettingsTab.ANIMATIONS, LyricsSettingsTab.fromScrollKey("lyrics_blur_effect"))
        assertEquals(LyricsSettingsTab.GENERAL, LyricsSettingsTab.fromScrollKey("lyrics_audio_align"))
    }

    @Test
    fun `every core settings destination is reachable across the 7 sections`() {
        val allReachableRoutes =
            SettingsRepackTaxonomy.rootSections.flatMap { it.reachableRoutes }.toSet()

        val expectedRoutes =
            listOf(
                "settings/account",
                "settings/sources",
                "settings/tidal",
                "settings/qobuz",
                "settings/deezer",
                "settings/jiosaavn",
                PO_TOKEN_ROUTE,
                "settings/player",
                "settings/player?scrollTo=pro_audiophile",
                "settings/android_auto",
                "settings/lyrics",
                "settings/lyrics/providers",
                "settings/appearance/lyrics_animations",
                "settings/lyrics/romanisation",
                "settings/downloads",
                "settings/storage/export_songs",
                "settings/storage",
                "settings/appearance_studio",
                "settings/appearance/palette_picker",
                "settings/appearance/icon",
                "settings/appearance/navigation_bar",
                "customize_background",
                "settings/canvas",
                "settings/appearance/aod_customized",
                "settings/mascot",
                "settings/connect",
                "settings/music_together",
                "settings/integration",
                "settings/discord",
                "settings/lastfm",
                "settings/telegram",
                "settings/ai_integration",
                "settings/backup_restore",
                "settings/privacy",
                "settings/internet",
                "settings/update",
                "settings/about",
                "settings/system/developer",
                "settings/misc",
                "settings/logcat",
            )

        expectedRoutes.forEach { route ->
            assertTrue("Missing reachable route: $route", route in allReachableRoutes)
        }
    }

    @Test
    fun `preset labels map strictly to Fast, Default, Full DSP`() {
        assertEquals("Fast", SettingsRepackTaxonomy.presetLabel(SettingsProfilePreset.MINIMAL))
        assertEquals("Default", SettingsRepackTaxonomy.presetLabel(SettingsProfilePreset.BALANCED))
        assertEquals("Full DSP", SettingsRepackTaxonomy.presetLabel(SettingsProfilePreset.MAX_FEATURES))
    }

    @Test
    fun `quick chips include live modified count and clamp negative counts`() {
        val chips = SettingsRepackTaxonomy.buildQuickChips(modifiedCount = 7)
        assertEquals(
            listOf("Modified (7)", "Downloads", "Connect", "Backup"),
            chips.map { it.label },
        )
        assertEquals(
            listOf(
                "settings/modified",
                "settings/downloads",
                "settings/connect",
                "settings/backup_restore",
            ),
            chips.map { it.route },
        )
        assertEquals(7, chips.first().count)

        val negativeChips = SettingsRepackTaxonomy.buildQuickChips(modifiedCount = -3)
        assertEquals("Modified (0)", negativeChips.first().label)
        assertEquals(0, negativeChips.first().count)
    }

    @Test
    fun `live status summary formatters stay concise and accurate`() {
        assertEquals(
            "YTM · Tidal · Qobuz",
            SettingsRepackTaxonomy.formatAccountsSummary(
                activeSources = listOf("YTM", "Tidal", "Qobuz"),
                ytmSignedIn = true,
            ),
        )
        assertEquals(
            "YTM · Tidal · Qobuz +1",
            SettingsRepackTaxonomy.formatAccountsSummary(
                activeSources = listOf("YTM", "Tidal", "Qobuz", "Deezer"),
                ytmSignedIn = true,
            ),
        )
        assertEquals(
            "YTM · Signed in",
            SettingsRepackTaxonomy.formatAccountsSummary(activeSources = emptyList(), ytmSignedIn = true),
        )
        assertEquals(
            "Not signed in",
            SettingsRepackTaxonomy.formatAccountsSummary(activeSources = emptyList(), ytmSignedIn = false),
        )
        assertEquals("Signed in", SettingsRepackTaxonomy.formatSignedInBadge(1))
        assertNull(SettingsRepackTaxonomy.formatSignedInBadge(0))

        assertEquals(
            "Balanced · Dynamic",
            SettingsRepackTaxonomy.formatPlaybackSummary(
                activePreset = SettingsProfilePreset.BALANCED,
                smartDjEnabled = true,
                bitPerfectEnabled = false,
                equalizerEnabled = false,
                crossfadeEnabled = false,
            ),
        )
        assertEquals(
            "Full DSP · Bit-Perfect",
            SettingsRepackTaxonomy.formatPlaybackSummary(
                activePreset = SettingsProfilePreset.MAX_FEATURES,
                smartDjEnabled = true,
                bitPerfectEnabled = true,
                equalizerEnabled = true,
                crossfadeEnabled = true,
            ),
        )

        assertEquals(
            "Tempo Sync · Romanization",
            SettingsRepackTaxonomy.formatLyricsSummary(
                romanizationEnabled = true,
                translationEnabled = true,
                tempoSyncEnabled = true,
                providerCount = 4,
            ),
        )
        assertEquals(
            "Offline · 0 queued",
            SettingsRepackTaxonomy.formatDownloadsSummary(downloadedCount = 0, queuedCount = 0),
        )
        assertEquals(
            "42 tracks · 2 queued",
            SettingsRepackTaxonomy.formatDownloadsSummary(downloadedCount = 42, queuedCount = 2),
        )
        assertEquals(
            "1.2 GB · Auto-trim",
            SettingsRepackTaxonomy.formatStorageSummary(usedLabel = "1.2 GB", smartTrimmerEnabled = true),
        )
        assertEquals(
            "Pure Black · Custom Palette",
            SettingsRepackTaxonomy.formatAppearanceSummary(
                activePreset = SettingsProfilePreset.MINIMAL,
                dynamicColors = false,
                amoledDark = true,
            ),
        )
        assertEquals(
            "Connected · Arch PC",
            SettingsRepackTaxonomy.formatConnectSummary(
                isConnected = true,
                isPaired = true,
                peerName = "Arch PC",
                serverName = null,
            ),
        )
        assertEquals(
            "v1.5.0 · 3 modified",
            SettingsRepackTaxonomy.formatSystemSummary(
                versionName = "v1.5.0",
                hasUpdate = false,
                modifiedCount = 3,
            ),
        )
    }
}
