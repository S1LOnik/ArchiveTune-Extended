/*
 * ArchiveTune (2026)
 * © Rukamori — github.com/rukamori
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package moe.rukamori.archivetune.ui.screens.settings

import androidx.datastore.preferences.core.mutablePreferencesOf
import moe.rukamori.archivetune.constants.AccountNameKey
import moe.rukamori.archivetune.constants.AudioNormalizationKey
import moe.rukamori.archivetune.constants.AudioQualityKey
import moe.rukamori.archivetune.constants.CrossfadeEnabledKey
import moe.rukamori.archivetune.constants.CrossfadeGaplessKey
import moe.rukamori.archivetune.constants.DynamicThemeKey
import moe.rukamori.archivetune.constants.GithubLyricsRepositoryKey
import moe.rukamori.archivetune.constants.LowDataModeKey
import moe.rukamori.archivetune.constants.MaxSongCacheSizeKey
import moe.rukamori.archivetune.constants.PreloadNextSongKey
import moe.rukamori.archivetune.constants.SmartDjAutomixEnabledKey
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SettingsPresetEngineTest {
    private val current = mutablePreferencesOf()

    private fun apply(preset: PlaybackPreset) {
        SettingsPresetEngine.diff(current, preset).forEach { it.applyTo(current) }
    }

    @Test
    fun defaultsAreCustomAndDiffDoesNotMutateOrMaterializeDefaults() {
        assertNull(SettingsPresetEngine.detect(current))
        val diff = SettingsPresetEngine.diff(current, PlaybackPreset.SMART_AUTO)
        assertEquals(listOf(PreloadNextSongKey), diff.map { it.key })
        assertTrue(current.asMap().isEmpty())
    }

    @Test
    fun everyTransitionIsDetectableAndIdempotent() {
        for (from in PlaybackPreset.entries) {
            for (to in PlaybackPreset.entries) {
                apply(from)
                apply(to)
                assertEquals(to, SettingsPresetEngine.detect(current))
                assertTrue(SettingsPresetEngine.diff(current, to).isEmpty())
            }
        }
    }

    @Test
    fun autoRestoresQualityCacheAndPreloading() {
        current[MaxSongCacheSizeKey] = 4096
        apply(PlaybackPreset.DATA_SAVER)
        assertEquals(4096, current[MaxSongCacheSizeKey])
        apply(PlaybackPreset.SMART_AUTO)
        assertEquals("AUTO", current[AudioQualityKey])
        assertEquals(1024, current[MaxSongCacheSizeKey])
        assertEquals(true, current[PreloadNextSongKey])
        assertEquals(false, current[LowDataModeKey])
    }

    @Test
    fun audiophileRestoresGaplessAlbumsAndDisablesMixingAndNormalization() {
        apply(PlaybackPreset.DJ_MIX)
        assertEquals("HIGH", current[AudioQualityKey])
        assertEquals(true, current[SmartDjAutomixEnabledKey])
        assertEquals(true, current[CrossfadeEnabledKey])
        assertEquals(false, current[CrossfadeGaplessKey])
        apply(PlaybackPreset.AUDIOPHILE)
        assertEquals("HIGHEST", current[AudioQualityKey])
        assertEquals(false, current[SmartDjAutomixEnabledKey])
        assertEquals(false, current[CrossfadeEnabledKey])
        assertEquals(true, current[CrossfadeGaplessKey])
        assertEquals(false, current[AudioNormalizationKey])
    }

    @Test
    fun saverDisablesPreloadingAndManualChangesAreCustom() {
        apply(PlaybackPreset.SMART_AUTO)
        apply(PlaybackPreset.DATA_SAVER)
        assertEquals("LOW", current[AudioQualityKey])
        assertEquals(true, current[LowDataModeKey])
        assertEquals(false, current[PreloadNextSongKey])
        current[PreloadNextSongKey] = true
        assertNull(SettingsPresetEngine.detect(current))
        assertEquals(listOf(PreloadNextSongKey), SettingsPresetEngine.diff(current, PlaybackPreset.DATA_SAVER).map { it.key })
    }

    @Test
    fun unrelatedValuesSurviveAllPresetsAndDoNotAffectDetection() {
        current[AccountNameKey] = "Example"
        current[GithubLyricsRepositoryKey] = "example/lyrics"
        current[DynamicThemeKey] = false
        for (preset in PlaybackPreset.entries) {
            apply(preset)
            assertEquals("Example", current[AccountNameKey])
            assertEquals("example/lyrics", current[GithubLyricsRepositoryKey])
            assertEquals(false, current[DynamicThemeKey])
            assertEquals(preset, SettingsPresetEngine.detect(current))
        }
    }
}
