/*
 * ArchiveTune (2026)
 * © Rukamori — github.com/rukamori
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package moe.rukamori.archivetune.ui.component

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import android.widget.Toast
import androidx.compose.ui.platform.LocalContext
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.launch
import moe.rukamori.archivetune.LocalPlayerConnection
import moe.rukamori.archivetune.playback.automix.AutoSet
import moe.rukamori.archivetune.playback.automix.AutoLufsKey
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import moe.rukamori.archivetune.R
import moe.rukamori.archivetune.constants.AudioOffload
import moe.rukamori.archivetune.constants.AutoMixModeKey
import moe.rukamori.archivetune.constants.BitPerfectOutputKey
import moe.rukamori.archivetune.constants.SmartDjAutomixEnabledKey
import moe.rukamori.archivetune.constants.UsbExclusiveAudioKey
import moe.rukamori.archivetune.playback.automix.AutoMixAnalysis
import moe.rukamori.archivetune.playback.automix.AutoMixAnalysisState
import moe.rukamori.archivetune.playback.automix.AutoMixUiState
import moe.rukamori.archivetune.utils.rememberPreference
import kotlin.math.roundToInt

@Composable
fun SmartDjSwitch(
    enabled: Boolean,
    outputBlocked: Boolean,
    onToggle: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    SwitchPreference(
        modifier = modifier,
        title = { Text(stringResource(R.string.smart_dj_automix_title)) },
        description = stringResource(
            if (outputBlocked) R.string.smart_dj_output_guard else R.string.smart_dj_automix_desc,
        ),
        icon = { Icon(painterResource(R.drawable.tune), null) },
        checked = enabled,
        onCheckedChange = onToggle,
        isEnabled = enabled || !outputBlocked,
    )
}

@Composable
fun SmartDjStyle(
    selected: String,
    onSelect: (String) -> Unit,
    modifier: Modifier = Modifier,
    showIcon: Boolean = true,
) {
    ListPreference(
        modifier = modifier,
        title = { Text("Crossfade curve") },
        icon = if (showIcon) ({ Icon(painterResource(R.drawable.tune), null) }) else null,
        selectedValue = selected,
        values = listOf("auto", "dj_blend", "filter_ride", "equal_power", "gapless"),
        valueText = { mode ->
            when (mode) {
                "dj_blend" -> "EQ Bass-Swap"
                "filter_ride" -> "Filter-Ride"
                "equal_power" -> "Smooth Blend"
                "gapless" -> "Gapless"
                else -> "Auto"
            }
        },
        valueDescription = { mode ->
            stringResource(
                when (mode) {
                    "dj_blend" -> R.string.smart_dj_automix_mode_dj_blend_desc
                    "filter_ride" -> R.string.smart_dj_automix_mode_filter_ride_desc
                    "equal_power" -> R.string.smart_dj_automix_mode_equal_power_desc
                    "gapless" -> R.string.smart_dj_automix_mode_gapless_desc
                    else -> R.string.smart_dj_automix_mode_auto_desc
                },
            )
        },
        onValueSelected = onSelect,
    )
    val (lufs, setLufs) = rememberPreference(AutoLufsKey, false)
    SwitchPreference(
        title = { Text("Auto-LUFS · −14 LUFS") },
        description = "Balance analyzed tracks and leave headroom for peaks.",
        checked = lufs,
        onCheckedChange = setLufs,
    )
    val service = LocalPlayerConnection.current?.service
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    ListPreference(
        title = { Text("Play an Auto-Set") },
        description = "Replace the queue with up to 30 pre-analyzed tracks matched by tempo, key and phrase.",
        selectedValue = "",
        values = AutoSet.entries.map { it.title },
        valueText = { it.ifEmpty { "Choose mood" } },
        isEnabled = service != null,
        onValueSelected = { name ->
            scope.launch {
                val count = service?.playAutoSet(AutoSet.entries.first { it.title == name })
                if (count == 0) Toast.makeText(context, "No matching tracks. Pre-analyze more music in Smart DJ.", Toast.LENGTH_LONG).show()
            }
        },
    )
}

@Composable
fun SmartDjControlsDialog(onDismiss: () -> Unit) {
    val (enabled, setEnabled) = rememberPreference(SmartDjAutomixEnabledKey, false)
    val (mode, setMode) = rememberPreference(AutoMixModeKey, "auto")
    val (_, setOffload) = rememberPreference(AudioOffload, false)
    val (bitPerfect, _) = rememberPreference(BitPerfectOutputKey, false)
    val (exclusiveUsb, _) = rememberPreference(UsbExclusiveAudioKey, false)
    val states by AutoMixUiState.analysis.collectAsStateWithLifecycle()
    val mixing by AutoMixUiState.mixing.collectAsStateWithLifecycle()
    val outputBlocked = bitPerfect || exclusiveUsb
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.smart_dj_automix_title)) },
        text = {
            Column(
                Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        stringResource(if (outputBlocked) R.string.smart_dj_output_guard else R.string.smart_dj_automix_desc),
                        Modifier.weight(1f),
                    )
                    Switch(
                        checked = enabled,
                        enabled = enabled || !outputBlocked,
                        onCheckedChange = {
                            if (it) setOffload(false)
                            setEnabled(it)
                        },
                    )
                }
                if (enabled) {
                    SmartDjStyle(mode, setMode, showIcon = false)
                    Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                        Text(stringResource(R.string.smart_dj_current_analysis, analysisText(states.current, states.currentAnalysis, outgoing = true)))
                        Text(stringResource(R.string.smart_dj_next_analysis, analysisText(states.next, states.nextAnalysis, outgoing = false)))
                        if (mixing) Text(stringResource(R.string.smart_dj_mixing))
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.close)) } },
    )
}

@Composable
private fun analysisText(state: AutoMixAnalysisState, analysis: AutoMixAnalysis?, outgoing: Boolean): String {
    val key = if (outgoing) analysis?.outroKey else analysis?.introKey
    val bpm = analysis?.bpm?.takeIf { it.isFinite() && it > 0 && analysis.beatConfidence >= 0.45 }?.roundToInt()
    return when {
        bpm != null && key != null -> stringResource(R.string.smart_dj_tempo_key, bpm, key.label)
        bpm != null -> stringResource(R.string.smart_dj_tempo, bpm)
        key != null -> key.label
        else -> stringResource(
            when (state) {
                AutoMixAnalysisState.WAITING -> R.string.automix_state_waiting
                AutoMixAnalysisState.ANALYSING -> R.string.automix_state_analysing
                AutoMixAnalysisState.ANALYSED -> R.string.automix_state_analysed
                AutoMixAnalysisState.FAILED -> R.string.automix_state_failed
            },
        )
    }
}
