package moe.rukamori.archivetune.ui.component

import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import moe.rukamori.archivetune.constants.AudioQuality
import moe.rukamori.archivetune.constants.AudioQualityKey
import moe.rukamori.archivetune.playback.AdaptiveQuality
import moe.rukamori.archivetune.playback.LanMirror
import moe.rukamori.archivetune.utils.rememberEnumPreference
import moe.rukamori.archivetune.utils.rememberPreference
import java.util.Locale

@Composable
internal fun AutoQualityBadge(modifier: Modifier = Modifier, showDetails: Boolean = false) {
    val (quality) = rememberEnumPreference(AudioQualityKey, AudioQuality.AUTO)
    if (quality != AudioQuality.AUTO) return
    val context = LocalContext.current
    DisposableEffect(context) {
        val manager = context.getSystemService(ConnectivityManager::class.java)
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) {
                AdaptiveQuality.refresh(context)
            }
            override fun onLost(network: Network) {
                AdaptiveQuality.refresh(context)
            }
        }
        manager?.registerDefaultNetworkCallback(callback)
        AdaptiveQuality.refresh(context)
        onDispose { manager?.unregisterNetworkCallback(callback) }
    }
    val estimate by AdaptiveQuality.estimate.collectAsStateWithLifecycle()
    val rate = estimate.mbps?.let { String.format(Locale.US, "%.1f Mbps", it) } ?: "No estimate yet"
    val details = if (showDetails) "\n${estimate.network} · ${estimate.reason}" else ""
    Surface(
        modifier,
        shape = if (showDetails) MaterialTheme.shapes.medium else CircleShape,
        color = MaterialTheme.colorScheme.secondaryContainer,
        tonalElevation = 2.dp,
    ) {
        Text("Auto · ${estimate.tier.label} · $rate$details", Modifier.padding(horizontal = 12.dp, vertical = 5.dp),
            style = MaterialTheme.typography.labelMedium)
    }
}

@Composable
internal fun MirrorPreferences() {
    val (enabled, setEnabled) = rememberPreference(LanMirror.enabled, false)
    val (address, setAddress) = rememberPreference(LanMirror.address, LanMirror.DEFAULT)
    SwitchPreference(
        title = { Text("LAN mirror") },
        description = "Try your local FLAC and lyrics library first on Wi-Fi or Ethernet.",
        checked = enabled,
        onCheckedChange = setEnabled,
    )
    if (enabled) EditTextPreference(
        title = { Text("Mirror URL · private IPv4") },
        value = address,
        onValueChange = setAddress,
        isInputValid = { LanMirror.url(it, "lyrics-db", "index.json") != null },
    )
}
