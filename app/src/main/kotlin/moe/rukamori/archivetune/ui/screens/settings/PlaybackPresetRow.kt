/*
 * ArchiveTune (2026)
 * © Rukamori — github.com/rukamori
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package moe.rukamori.archivetune.ui.screens.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import kotlinx.coroutines.launch
import moe.rukamori.archivetune.constants.BitPerfectOutputKey
import moe.rukamori.archivetune.constants.UsbExclusiveAudioKey
import moe.rukamori.archivetune.utils.dataStore

@Composable
internal fun PlaybackPresetRow(
    preferences: Preferences?,
    profile: SettingsProfilePreset?,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val active = preferences?.let(SettingsPresetEngine::detect)
    var showProfiles by rememberSaveable { mutableStateOf(false) }
    Column(modifier) {
        Text("Playback presets · ${active?.label ?: "Custom"}", style = MaterialTheme.typography.titleSmall)
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(PlaybackPreset.entries) { preset ->
                FilterChip(
                    selected = active == preset,
                    enabled = preferences != null,
                    onClick = {
                        scope.launch {
                            context.dataStore.edit { current ->
                                SettingsPresetEngine.diff(current, preset).forEach { it.applyTo(current) }
                            }
                        }
                    },
                    label = { Text(preset.label) },
                )
            }
            item {
                TextButton(onClick = { showProfiles = !showProfiles }) {
                    Text(if (showProfiles) "Hide profile presets" else "Profile presets")
                }
            }
        }
        if (active == PlaybackPreset.DJ_MIX &&
            (preferences?.get(BitPerfectOutputKey) == true || preferences?.get(UsbExclusiveAudioKey) == true)
        ) {
            Text("Mixing is paused during bit-perfect or exclusive USB playback.", style = MaterialTheme.typography.bodySmall)
        }
        if (showProfiles) SettingsPresetsCard(activePreset = profile)
    }
}
