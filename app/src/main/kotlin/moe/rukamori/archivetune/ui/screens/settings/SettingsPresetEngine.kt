/*
 * ArchiveTune (2026)
 * © Rukamori — github.com/rukamori
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package moe.rukamori.archivetune.ui.screens.settings

import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import moe.rukamori.archivetune.constants.AudioNormalizationKey
import moe.rukamori.archivetune.constants.AudioQuality
import moe.rukamori.archivetune.constants.AudioQualityKey
import moe.rukamori.archivetune.constants.CrossfadeEnabledKey
import moe.rukamori.archivetune.constants.CrossfadeGaplessKey
import moe.rukamori.archivetune.constants.LowDataModeKey
import moe.rukamori.archivetune.constants.MaxSongCacheSizeKey
import moe.rukamori.archivetune.constants.PreloadNextSongKey
import moe.rukamori.archivetune.constants.SmartDjAutomixEnabledKey

internal enum class PlaybackPreset(val label: String, val quality: AudioQuality) {
    SMART_AUTO("Smart Auto", AudioQuality.AUTO),
    AUDIOPHILE("Audiophile", AudioQuality.HIGHEST),
    DATA_SAVER("Data Saver", AudioQuality.LOW),
    DJ_MIX("DJ Mix", AudioQuality.HIGH),
}

internal object SettingsPresetEngine {
    class Change<T : Any>(
        val key: Preferences.Key<T>,
        private val default: T,
        val value: T,
    ) {
        fun matches(current: Preferences) = (current[key] ?: default) == value

        fun applyTo(target: MutablePreferences) {
            target[key] = value
        }
    }

    // Only Smart Auto sets a cache budget. Other profiles preserve the user's limit.
    private val targets = PlaybackPreset.entries.associateWith { preset ->
        val saver = preset == PlaybackPreset.DATA_SAVER
        val mix = preset == PlaybackPreset.DJ_MIX
        buildList<Change<*>> {
            add(Change(AudioQualityKey, AudioQuality.AUTO.name, preset.quality.name))
            add(Change(LowDataModeKey, false, saver))
            add(Change(PreloadNextSongKey, false, !saver))
            add(Change(AudioNormalizationKey, true, preset != PlaybackPreset.AUDIOPHILE))
            add(Change(CrossfadeEnabledKey, false, mix))
            add(Change(SmartDjAutomixEnabledKey, false, mix))
            add(Change(CrossfadeGaplessKey, true, !mix))
            if (preset == PlaybackPreset.SMART_AUTO) add(Change(MaxSongCacheSizeKey, 1024, 1024))
        }
    }

    fun diff(current: Preferences, preset: PlaybackPreset): List<Change<*>> =
        targets.getValue(preset).filterNot { it.matches(current) }

    fun detect(current: Preferences): PlaybackPreset? =
        PlaybackPreset.entries.firstOrNull { preset -> targets.getValue(preset).all { it.matches(current) } }
}
