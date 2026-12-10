/*
 * ArchiveTune (2026)
 * © Rukamori — github.com/rukamori
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package moe.rukamori.archivetune.ui.screens.settings

import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import kotlinx.coroutines.launch
import moe.rukamori.archivetune.R
import moe.rukamori.archivetune.constants.ArchiveTuneCanvasKey
import moe.rukamori.archivetune.constants.AudioNormalizationKey
import moe.rukamori.archivetune.constants.BackdropEnabledKey
import moe.rukamori.archivetune.constants.CrossfadeEnabledKey
import moe.rukamori.archivetune.constants.DisableAnimationsKey
import moe.rukamori.archivetune.constants.DisableBlurKey
import moe.rukamori.archivetune.constants.FloatDspEnabledKey
import moe.rukamori.archivetune.constants.HomeFeedStyle
import moe.rukamori.archivetune.constants.HomeFeedStyleKey
import moe.rukamori.archivetune.constants.LiquidGlassEnabledKey
import moe.rukamori.archivetune.constants.MinimalHomeModeKey
import moe.rukamori.archivetune.constants.PlayerDesignStyle
import moe.rukamori.archivetune.constants.PlayerDesignStyleKey
import moe.rukamori.archivetune.constants.ShowHomeCategoryChipsKey
import moe.rukamori.archivetune.constants.SmartDjAutomixEnabledKey
import moe.rukamori.archivetune.constants.SpotifyCanvasKey
import moe.rukamori.archivetune.utils.dataStore

enum class SettingsProfilePreset {
    MINIMAL,
    BALANCED,
    MAX_FEATURES,
}

private data class SettingsPresetSpec(
    val playerDesignStyle: PlayerDesignStyle,
    val disableAnimations: Boolean,
    val disableBlur: Boolean,
    val backdropEnabled: Boolean,
    val liquidGlassEnabled: Boolean,
    val audioNormalization: Boolean,
    val floatDspEnabled: Boolean,
    val crossfadeEnabled: Boolean,
    val smartDjAutomixEnabled: Boolean,
    val minimalHomeMode: Boolean,
    val showHomeCategoryChips: Boolean,
    val homeFeedStyle: HomeFeedStyle,
    val archiveTuneCanvas: Boolean,
    val spotifyCanvas: Boolean,
)

private val PRESET_SPECS: Map<SettingsProfilePreset, SettingsPresetSpec> =
    mapOf(
        SettingsProfilePreset.MINIMAL to
            SettingsPresetSpec(
                playerDesignStyle = PlayerDesignStyle.SIMPMUSIC,
                disableAnimations = true,
                disableBlur = true,
                backdropEnabled = false,
                liquidGlassEnabled = false,
                audioNormalization = false,
                floatDspEnabled = false,
                crossfadeEnabled = false,
                smartDjAutomixEnabled = false,
                minimalHomeMode = true,
                showHomeCategoryChips = false,
                homeFeedStyle = HomeFeedStyle.COMPACT,
                archiveTuneCanvas = false,
                spotifyCanvas = false,
            ),
        SettingsProfilePreset.BALANCED to
            SettingsPresetSpec(
                playerDesignStyle = PlayerDesignStyle.APPLE_MUSIC,
                disableAnimations = false,
                disableBlur = false,
                backdropEnabled = true,
                liquidGlassEnabled = true,
                audioNormalization = true,
                floatDspEnabled = false,
                crossfadeEnabled = false,
                smartDjAutomixEnabled = false,
                minimalHomeMode = false,
                showHomeCategoryChips = true,
                homeFeedStyle = HomeFeedStyle.STANDARD,
                archiveTuneCanvas = true,
                spotifyCanvas = false,
            ),
        SettingsProfilePreset.MAX_FEATURES to
            SettingsPresetSpec(
                playerDesignStyle = PlayerDesignStyle.SPATIALFLOW,
                disableAnimations = false,
                disableBlur = false,
                backdropEnabled = true,
                liquidGlassEnabled = true,
                audioNormalization = true,
                floatDspEnabled = true,
                crossfadeEnabled = true,
                smartDjAutomixEnabled = true,
                minimalHomeMode = false,
                showHomeCategoryChips = true,
                homeFeedStyle = HomeFeedStyle.NOW,
                archiveTuneCanvas = true,
                spotifyCanvas = true,
            ),
    )

/**
 * Detects which profile preset currently matches the user's existing saved preferences,
 * or returns null when individual toggles have been customized ("Custom" / "Свой").
 * Never mutates DataStore.
 */
fun detectActiveSettingsPreset(
    prefs: Preferences?,
    defaultDisableAnimations: Boolean,
): SettingsProfilePreset? {
    if (prefs == null) return null
    val currentStyle = prefs[PlayerDesignStyleKey] ?: PlayerDesignStyle.APPLE_MUSIC.name
    val currentDisableAnimations = prefs[DisableAnimationsKey] ?: defaultDisableAnimations
    val currentDisableBlur = prefs[DisableBlurKey] ?: false
    val currentBackdrop = prefs[BackdropEnabledKey] ?: true
    val currentLiquidGlass = prefs[LiquidGlassEnabledKey] ?: true
    val currentNormalization = prefs[AudioNormalizationKey] ?: true
    val currentFloatDsp = prefs[FloatDspEnabledKey] ?: false
    val currentCrossfade = prefs[CrossfadeEnabledKey] ?: false
    val currentSmartDj = prefs[SmartDjAutomixEnabledKey] ?: false
    val currentMinimalHome = prefs[MinimalHomeModeKey] ?: false
    val currentHomeChips = prefs[ShowHomeCategoryChipsKey] ?: true
    val currentHomeStyle = prefs[HomeFeedStyleKey] ?: HomeFeedStyle.STANDARD.name
    val currentAtCanvas = prefs[ArchiveTuneCanvasKey] ?: true
    val currentSpotifyCanvas = prefs[SpotifyCanvasKey] ?: false

    return PRESET_SPECS.entries.firstOrNull { (_, spec) ->
        currentStyle == spec.playerDesignStyle.name &&
            currentDisableAnimations == spec.disableAnimations &&
            currentDisableBlur == spec.disableBlur &&
            currentBackdrop == spec.backdropEnabled &&
            currentLiquidGlass == spec.liquidGlassEnabled &&
            currentNormalization == spec.audioNormalization &&
            currentFloatDsp == spec.floatDspEnabled &&
            currentCrossfade == spec.crossfadeEnabled &&
            currentSmartDj == spec.smartDjAutomixEnabled &&
            currentMinimalHome == spec.minimalHomeMode &&
            currentHomeChips == spec.showHomeCategoryChips &&
            currentHomeStyle == spec.homeFeedStyle.name &&
            currentAtCanvas == spec.archiveTuneCanvas &&
            currentSpotifyCanvas == spec.spotifyCanvas
    }?.key
}

/**
 * Applies a profile preset to DataStore. Must only be called on explicit user tap.
 */
suspend fun applySettingsPreset(
    context: Context,
    preset: SettingsProfilePreset,
) {
    val spec = PRESET_SPECS.getValue(preset)
    context.dataStore.edit { prefs ->
        prefs[PlayerDesignStyleKey] = spec.playerDesignStyle.name
        prefs[DisableAnimationsKey] = spec.disableAnimations
        prefs[DisableBlurKey] = spec.disableBlur
        prefs[BackdropEnabledKey] = spec.backdropEnabled
        prefs[LiquidGlassEnabledKey] = spec.liquidGlassEnabled
        prefs[AudioNormalizationKey] = spec.audioNormalization
        prefs[FloatDspEnabledKey] = spec.floatDspEnabled
        prefs[CrossfadeEnabledKey] = spec.crossfadeEnabled
        prefs[SmartDjAutomixEnabledKey] = spec.smartDjAutomixEnabled
        prefs[MinimalHomeModeKey] = spec.minimalHomeMode
        prefs[ShowHomeCategoryChipsKey] = spec.showHomeCategoryChips
        prefs[HomeFeedStyleKey] = spec.homeFeedStyle.name
        prefs[ArchiveTuneCanvasKey] = spec.archiveTuneCanvas
        prefs[SpotifyCanvasKey] = spec.spotifyCanvas
    }
}

@Composable
fun SettingsPresetsCard(
    activePreset: SettingsProfilePreset?,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    val minimalLabel = stringResource(R.string.settings_preset_minimal)
    val balancedLabel = stringResource(R.string.settings_preset_balanced)
    val maxLabel = stringResource(R.string.settings_preset_max)
    val customLabel = stringResource(R.string.settings_preset_custom)

    val statusText =
        when (activePreset) {
            SettingsProfilePreset.MINIMAL -> minimalLabel
            SettingsProfilePreset.BALANCED -> balancedLabel
            SettingsProfilePreset.MAX_FEATURES -> maxLabel
            null -> customLabel
        }

    Card(
        shape = RoundedCornerShape(22.dp),
        colors =
            CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
            ),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
        modifier = modifier.fillMaxWidth(),
    ) {
        Column(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.settings_presets_title),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = stringResource(R.string.settings_presets_subtitle),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Spacer(Modifier.size(8.dp))
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color =
                        if (activePreset == null) {
                            MaterialTheme.colorScheme.tertiaryContainer
                        } else {
                            MaterialTheme.colorScheme.primaryContainer
                        },
                ) {
                    Text(
                        text = statusText,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color =
                            if (activePreset == null) {
                                MaterialTheme.colorScheme.onTertiaryContainer
                            } else {
                                MaterialTheme.colorScheme.onPrimaryContainer
                            },
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                    )
                }
            }

            Spacer(Modifier.height(12.dp))

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(IntrinsicSize.Max),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                PresetTile(
                    title = minimalLabel,
                    subtitle = stringResource(R.string.settings_preset_minimal_desc),
                    iconRes = R.drawable.bolt,
                    selected = activePreset == SettingsProfilePreset.MINIMAL,
                    onClick = {
                        scope.launch {
                            applySettingsPreset(context, SettingsProfilePreset.MINIMAL)
                            Toast.makeText(
                                context,
                                context.getString(R.string.settings_preset_applied, minimalLabel),
                                Toast.LENGTH_SHORT,
                            ).show()
                        }
                    },
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight(),
                )
                PresetTile(
                    title = balancedLabel,
                    subtitle = stringResource(R.string.settings_preset_balanced_desc),
                    iconRes = R.drawable.tune,
                    selected = activePreset == SettingsProfilePreset.BALANCED,
                    onClick = {
                        scope.launch {
                            applySettingsPreset(context, SettingsProfilePreset.BALANCED)
                            Toast.makeText(
                                context,
                                context.getString(R.string.settings_preset_applied, balancedLabel),
                                Toast.LENGTH_SHORT,
                            ).show()
                        }
                    },
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight(),
                )
                PresetTile(
                    title = maxLabel,
                    subtitle = stringResource(R.string.settings_preset_max_desc),
                    iconRes = R.drawable.auto_awesome,
                    selected = activePreset == SettingsProfilePreset.MAX_FEATURES,
                    onClick = {
                        scope.launch {
                            applySettingsPreset(context, SettingsProfilePreset.MAX_FEATURES)
                            Toast.makeText(
                                context,
                                context.getString(R.string.settings_preset_applied, maxLabel),
                                Toast.LENGTH_SHORT,
                            ).show()
                        }
                    },
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight(),
                )
            }
        }
    }
}

@Composable
private fun PresetTile(
    title: String,
    subtitle: String,
    iconRes: Int,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val shape = RoundedCornerShape(16.dp)
    val containerColor =
        if (selected) {
            MaterialTheme.colorScheme.primaryContainer
        } else {
            MaterialTheme.colorScheme.surfaceContainerHigh
        }
    val contentColor =
        if (selected) {
            MaterialTheme.colorScheme.onPrimaryContainer
        } else {
            MaterialTheme.colorScheme.onSurface
        }
    val subColor =
        if (selected) {
            MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.78f)
        } else {
            MaterialTheme.colorScheme.onSurfaceVariant
        }

    Surface(
        shape = shape,
        color = containerColor,
        border =
            if (selected) {
                BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary)
            } else {
                null
            },
        modifier =
            modifier
                .clip(shape)
                .clickable(onClick = onClick),
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier =
                        Modifier
                            .size(28.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(
                                if (selected) {
                                    MaterialTheme.colorScheme.primary.copy(alpha = 0.16f)
                                } else {
                                    MaterialTheme.colorScheme.surfaceContainerHighest
                                },
                            ),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        painter = painterResource(iconRes),
                        contentDescription = null,
                        tint = if (selected) MaterialTheme.colorScheme.primary else contentColor,
                        modifier = Modifier.size(16.dp),
                    )
                }
                if (selected) {
                    Icon(
                        painter = painterResource(R.drawable.check),
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(16.dp),
                    )
                }
            }
            Spacer(Modifier.height(2.dp))
            Text(
                text = title,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                color = contentColor,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.labelSmall,
                color = subColor,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}
