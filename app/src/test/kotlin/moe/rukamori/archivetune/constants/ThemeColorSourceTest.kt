/*
 * ArchiveTune (2026)
 * © Rukamori — github.com/rukamori
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package moe.rukamori.archivetune.constants

import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.mutablePreferencesOf
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import moe.rukamori.archivetune.ui.screens.settings.studio.AppearanceProfileSnapshot
import moe.rukamori.archivetune.ui.screens.settings.studio.ColorProfile
import moe.rukamori.archivetune.utils.ThemeColorSourceMigration
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ThemeColorSourceTest {
    @get:Rule val folder = TemporaryFolder()

    @Test
    fun legacySettingsMigrateOnDiskAndWallpaperSurvivesRestart() = runBlocking {
        for ((legacy, expected) in listOf(true to ThemeColorSource.SONG, false to ThemeColorSource.MANUAL)) {
            val file = folder.root.resolve("$legacy.preferences_pb")
            suspend fun reopen(change: (MutablePreferences) -> Unit = {}): Preferences {
                val job = Job()
                try {
                    val store = PreferenceDataStoreFactory.create(
                        migrations = listOf(ThemeColorSourceMigration),
                        scope = CoroutineScope(Dispatchers.IO + job),
                        produceFile = { file },
                    )
                    val before = store.data.first()
                    store.edit { change(it) }
                    return before
                } finally {
                    job.cancelAndJoin()
                }
            }

            reopen { it[DynamicThemeKey] = legacy }
            assertEquals(expected.name, reopen()[ThemeColorSourceKey])
            val migrated = reopen { it.writeThemeColorSource(ThemeColorSource.WALLPAPER) }
            assertEquals(expected, migrated.resolveThemeColorSource())
            val restored = reopen()
            assertEquals(ThemeColorSource.WALLPAPER, restored.resolveThemeColorSource())
            assertEquals(true, restored[DynamicThemeKey])
        }
    }

    private val customColorArgb = 0xFF1E88E5.toInt()
    private val defaultColorArgb = 0xFFED5564.toInt()
    private val wallpaperColorArgb = 0xFF43A047.toInt()
    private val songColorArgb = 0xFFE53935.toInt()

    @Test
    fun parseThemeColorSource_handlesExactCaseInsensitiveTrimmedAndInvalidValues() {
        assertEquals(ThemeColorSource.WALLPAPER, parseThemeColorSource("WALLPAPER"))
        assertEquals(ThemeColorSource.SONG, parseThemeColorSource("SONG"))
        assertEquals(ThemeColorSource.MANUAL, parseThemeColorSource("MANUAL"))

        assertEquals(ThemeColorSource.WALLPAPER, parseThemeColorSource("wallpaper"))
        assertEquals(ThemeColorSource.SONG, parseThemeColorSource("  Song  "))
        assertEquals(ThemeColorSource.MANUAL, parseThemeColorSource("\tmanual\n"))

        assertNull(parseThemeColorSource(null))
        assertNull(parseThemeColorSource(""))
        assertNull(parseThemeColorSource("   "))
        assertNull(parseThemeColorSource("DYNAMIC"))
    }

    @Test
    fun resolveThemeColorSource_migratesLegacyDynamicThemeWhenUnsetOrInvalid() {
        assertEquals(ThemeColorSource.SONG, resolveThemeColorSource(rawSource = null, legacyDynamicTheme = true))
        assertEquals(ThemeColorSource.MANUAL, resolveThemeColorSource(rawSource = null, legacyDynamicTheme = false))
        assertEquals(ThemeColorSource.SONG, resolveThemeColorSource(rawSource = null, legacyDynamicTheme = null))

        assertEquals(ThemeColorSource.MANUAL, resolveThemeColorSource(rawSource = " ", legacyDynamicTheme = false))
        assertEquals(ThemeColorSource.SONG, resolveThemeColorSource(rawSource = "unknown", legacyDynamicTheme = true))
    }

    @Test
    fun preferencesResolveAndWrite_syncsLegacyDynamicThemeKey() {
        val prefs = mutablePreferencesOf()
        assertEquals(ThemeColorSource.SONG, prefs.resolveThemeColorSource())

        prefs[DynamicThemeKey] = false
        assertEquals(ThemeColorSource.MANUAL, prefs.resolveThemeColorSource())

        prefs[DynamicThemeKey] = true
        assertEquals(ThemeColorSource.SONG, prefs.resolveThemeColorSource())

        // Explicit ThemeColorSourceKey takes precedence over legacy boolean
        prefs[ThemeColorSourceKey] = "WALLPAPER"
        prefs[DynamicThemeKey] = false
        assertEquals(ThemeColorSource.WALLPAPER, prefs.resolveThemeColorSource())

        prefs.writeThemeColorSource(ThemeColorSource.WALLPAPER)
        assertEquals("WALLPAPER", prefs[ThemeColorSourceKey])
        assertEquals(true, prefs[DynamicThemeKey])
        assertEquals(ThemeColorSource.WALLPAPER, prefs.resolveThemeColorSource())

        prefs.writeThemeColorSource(ThemeColorSource.MANUAL)
        assertEquals("MANUAL", prefs[ThemeColorSourceKey])
        assertEquals(false, prefs[DynamicThemeKey])
        assertEquals(ThemeColorSource.MANUAL, prefs.resolveThemeColorSource())

        prefs.writeThemeColorSource(ThemeColorSource.SONG)
        assertEquals("SONG", prefs[ThemeColorSourceKey])
        assertEquals(true, prefs[DynamicThemeKey])
        assertEquals(ThemeColorSource.SONG, prefs.resolveThemeColorSource())
    }

    @Test
    fun toLegacyDynamicTheme_mapsWallpaperAndSongToTrueAndManualToFalse() {
        assertTrue(ThemeColorSource.WALLPAPER.toLegacyDynamicTheme())
        assertTrue(ThemeColorSource.SONG.toLegacyDynamicTheme())
        assertFalse(ThemeColorSource.MANUAL.toLegacyDynamicTheme())
    }

    @Test
    fun resolveThemeColorDecision_manualAlwaysUsesCustomPalette() {
        val resolution =
            resolveThemeColorDecision(
                source = ThemeColorSource.MANUAL,
                isAndroidSOrNewer = true,
                hasPlayingSong = true,
                extractedSongColorArgb = songColorArgb,
                wallpaperColorArgb = wallpaperColorArgb,
                customColorArgb = customColorArgb,
                defaultColorArgb = defaultColorArgb,
            )

        assertEquals(ThemeColorAction.USE_MANUAL_PALETTE, resolution.action)
        assertTrue(resolution.useCustomSeedPalette)
        assertFalse(resolution.useWallpaperFallbackWhenSongIdle)
        assertEquals(customColorArgb, resolution.resolvedColorArgb)
    }

    @Test
    fun resolveThemeColorDecision_wallpaperIgnoresSongArtworkOnAllAndroidVersions() {
        val androidSPlus =
            resolveThemeColorDecision(
                source = ThemeColorSource.WALLPAPER,
                isAndroidSOrNewer = true,
                hasPlayingSong = true,
                extractedSongColorArgb = songColorArgb,
                wallpaperColorArgb = wallpaperColorArgb,
                customColorArgb = customColorArgb,
                defaultColorArgb = defaultColorArgb,
            )
        assertEquals(ThemeColorAction.USE_WALLPAPER, androidSPlus.action)
        assertFalse(androidSPlus.useCustomSeedPalette)
        assertFalse(androidSPlus.useWallpaperFallbackWhenSongIdle)
        assertEquals(defaultColorArgb, androidSPlus.resolvedColorArgb)

        val preAndroidSWithWallpaper =
            resolveThemeColorDecision(
                source = ThemeColorSource.WALLPAPER,
                isAndroidSOrNewer = false,
                hasPlayingSong = true,
                extractedSongColorArgb = songColorArgb,
                wallpaperColorArgb = wallpaperColorArgb,
                customColorArgb = customColorArgb,
                defaultColorArgb = defaultColorArgb,
            )
        assertEquals(ThemeColorAction.USE_WALLPAPER, preAndroidSWithWallpaper.action)
        assertFalse(preAndroidSWithWallpaper.useCustomSeedPalette)
        assertEquals(wallpaperColorArgb, preAndroidSWithWallpaper.resolvedColorArgb)

        val preAndroidSWithoutWallpaper =
            resolveThemeColorDecision(
                source = ThemeColorSource.WALLPAPER,
                isAndroidSOrNewer = false,
                hasPlayingSong = true,
                extractedSongColorArgb = songColorArgb,
                wallpaperColorArgb = null,
                customColorArgb = customColorArgb,
                defaultColorArgb = defaultColorArgb,
            )
        assertEquals(customColorArgb, preAndroidSWithoutWallpaper.resolvedColorArgb)
    }

    @Test
    fun resolveThemeColorDecision_songUsesArtworkWhenPlayingAndWallpaperFallbackWhenIdle() {
        val playing =
            resolveThemeColorDecision(
                source = ThemeColorSource.SONG,
                isAndroidSOrNewer = true,
                hasPlayingSong = true,
                extractedSongColorArgb = songColorArgb,
                wallpaperColorArgb = wallpaperColorArgb,
                customColorArgb = customColorArgb,
                defaultColorArgb = defaultColorArgb,
            )
        assertEquals(ThemeColorAction.USE_SONG_ARTWORK_OR_FALLBACK, playing.action)
        assertFalse(playing.useCustomSeedPalette)
        assertTrue(playing.useWallpaperFallbackWhenSongIdle)
        assertEquals(songColorArgb, playing.resolvedColorArgb)

        val playingExtractionFailed =
            resolveThemeColorDecision(
                source = ThemeColorSource.SONG,
                isAndroidSOrNewer = true,
                hasPlayingSong = true,
                extractedSongColorArgb = null,
                wallpaperColorArgb = wallpaperColorArgb,
                customColorArgb = customColorArgb,
                defaultColorArgb = defaultColorArgb,
            )
        assertEquals(defaultColorArgb, playingExtractionFailed.resolvedColorArgb)

        val idleAndroidSPlus =
            resolveThemeColorDecision(
                source = ThemeColorSource.SONG,
                isAndroidSOrNewer = true,
                hasPlayingSong = false,
                extractedSongColorArgb = songColorArgb,
                wallpaperColorArgb = wallpaperColorArgb,
                customColorArgb = customColorArgb,
                defaultColorArgb = defaultColorArgb,
            )
        assertEquals(defaultColorArgb, idleAndroidSPlus.resolvedColorArgb)

        val idlePreAndroidS =
            resolveThemeColorDecision(
                source = ThemeColorSource.SONG,
                isAndroidSOrNewer = false,
                hasPlayingSong = false,
                extractedSongColorArgb = songColorArgb,
                wallpaperColorArgb = wallpaperColorArgb,
                customColorArgb = customColorArgb,
                defaultColorArgb = defaultColorArgb,
            )
        assertEquals(wallpaperColorArgb, idlePreAndroidS.resolvedColorArgb)

        val idlePreAndroidSFallback =
            resolveThemeColorDecision(
                source = ThemeColorSource.SONG,
                isAndroidSOrNewer = false,
                hasPlayingSong = false,
                extractedSongColorArgb = songColorArgb,
                wallpaperColorArgb = null,
                customColorArgb = customColorArgb,
                defaultColorArgb = defaultColorArgb,
            )
        assertEquals(customColorArgb, idlePreAndroidSFallback.resolvedColorArgb)
    }

    @Test
    fun appearanceProfileSnapshot_preservesAndSyncsThemeColorSource() {
        assertEquals(ThemeColorSource.SONG, ColorProfile(dynamicTheme = true).resolvedThemeColorSource())
        assertEquals(ThemeColorSource.MANUAL, ColorProfile(dynamicTheme = false).resolvedThemeColorSource())
        assertEquals(
            ThemeColorSource.WALLPAPER,
            ColorProfile(dynamicTheme = true, themeColorSource = ThemeColorSource.WALLPAPER).resolvedThemeColorSource(),
        )

        val prefs = mutablePreferencesOf()
        val wallpaperSnapshot =
            AppearanceProfileSnapshot(
                color = ColorProfile(themeColorSource = ThemeColorSource.WALLPAPER),
            )
        wallpaperSnapshot.writeToPreferences(prefs)

        assertEquals("WALLPAPER", prefs[ThemeColorSourceKey])
        assertEquals(true, prefs[DynamicThemeKey])
        val restored = AppearanceProfileSnapshot.fromPreferences(prefs, isLowRamDevice = false)
        assertEquals(ThemeColorSource.WALLPAPER, restored.color.resolvedThemeColorSource())
        assertTrue(restored.color.dynamicTheme)
    }
}
