/*
 * ArchiveTune (2026)
 * © Rukamori — github.com/rukamori
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package moe.rukamori.archivetune.ui.components

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.delay
import moe.rukamori.archivetune.connect.ConnectConnectionStatus
import moe.rukamori.archivetune.connect.ConnectManager
import moe.rukamori.archivetune.connect.ConnectTrack
import moe.rukamori.archivetune.connect.PlaybackState
import moe.rukamori.archivetune.connect.computeEffectivePositionMs
import moe.rukamori.archivetune.connect.toMediaMetadata
import moe.rukamori.archivetune.models.MediaMetadata

data class ConnectMirrorState(
    val isMirroring: Boolean = false,
    val remoteDeviceId: String? = null,
    val remoteDeviceName: String = "",
    val remoteState: PlaybackState? = null,
    val remoteTrack: ConnectTrack? = null,
    val remoteMetadata: MediaMetadata? = null,
    val isRemotePlaying: Boolean = false,
    val remoteDurationMs: Long = 0L,
    val remotePositionMs: Long = 0L,
)

val LocalConnectMirrorState = compositionLocalOf { ConnectMirrorState() }

@Composable
fun rememberConnectMirrorState(
    connectManager: ConnectManager,
    localIsPlaying: Boolean,
    enabled: Boolean,
): ConnectMirrorState {
    val connectionStatus by connectManager.connectionStatus.collectAsStateWithLifecycle()
    val peers by connectManager.peers.collectAsStateWithLifecycle()
    val clockOffsetMs by connectManager.clockOffsetMs.collectAsStateWithLifecycle()

    var latchedRemoteDeviceId by remember { mutableStateOf<String?>(null) }

    val activeDeviceId = peers.activeDeviceId
    val isRemoteActive =
        enabled &&
            connectionStatus == ConnectConnectionStatus.CONNECTED &&
            activeDeviceId != null &&
            activeDeviceId != connectManager.localDeviceId
    val remoteDevice = if (isRemoteActive) peers.devices.firstOrNull { it.deviceId == activeDeviceId } else null
    val remoteState = if (isRemoteActive) peers.states[activeDeviceId] else null
    val remoteTrack = remoteState?.currentTrack

    val canMirror =
        isRemoteActive &&
            !localIsPlaying &&
            remoteState != null &&
            remoteTrack != null &&
            (remoteState.isPlaying || latchedRemoteDeviceId == activeDeviceId)

    LaunchedEffect(canMirror, activeDeviceId, localIsPlaying, isRemoteActive, remoteTrack) {
        latchedRemoteDeviceId =
            if (canMirror) {
                activeDeviceId
            } else {
                null
            }
    }

    val remoteDurationMs =
        remember(canMirror, remoteTrack?.durationMs) {
            if (canMirror) {
                (remoteTrack?.durationMs ?: 0L).coerceAtLeast(0L)
            } else {
                0L
            }
        }

    var remotePositionMs by remember { mutableLongStateOf(0L) }

    LaunchedEffect(
        canMirror,
        remoteState?.isPlaying,
        remoteState?.positionMs,
        remoteState?.updatedAtMs,
        remoteDurationMs,
        clockOffsetMs,
    ) {
        if (!canMirror || remoteState == null) {
            remotePositionMs = 0L
            return@LaunchedEffect
        }
        if (!remoteState.isPlaying) {
            remotePositionMs =
                if (remoteDurationMs > 0L) {
                    remoteState.positionMs.coerceIn(0L, remoteDurationMs)
                } else {
                    remoteState.positionMs.coerceAtLeast(0L)
                }
            return@LaunchedEffect
        }
        while (true) {
            val effective = computeEffectivePositionMs(remoteState, System.currentTimeMillis(), clockOffsetMs)
            remotePositionMs =
                if (remoteDurationMs > 0L) {
                    effective.coerceIn(0L, remoteDurationMs)
                } else {
                    effective.coerceAtLeast(0L)
                }
            delay(200L)
        }
    }

    val remoteMetadata =
        remember(canMirror, remoteTrack) {
            if (canMirror) remoteTrack?.toMediaMetadata() else null
        }

    return ConnectMirrorState(
        isMirroring = canMirror,
        remoteDeviceId = if (canMirror) activeDeviceId else null,
        remoteDeviceName = remoteDevice?.deviceName ?: remoteState?.deviceName ?: "PC",
        remoteState = if (canMirror) remoteState else null,
        remoteTrack = if (canMirror) remoteTrack else null,
        remoteMetadata = remoteMetadata,
        isRemotePlaying = canMirror && (remoteState?.isPlaying == true),
        remoteDurationMs = remoteDurationMs,
        remotePositionMs = remotePositionMs,
    )
}

@Composable
fun ConnectRemoteStatusChip(
    connectManager: ConnectManager,
    mirrorState: ConnectMirrorState,
    onOpenSheet: () -> Unit,
    modifier: Modifier = Modifier,
    containerColor: Color = Color.White.copy(alpha = 0.14f),
    contentColor: Color = Color.White,
    accentColor: Color = ConnectAccentGreen,
    compact: Boolean = false,
) {
    if (!mirrorState.isMirroring) return

    val pulseAlpha =
        if (mirrorState.isRemotePlaying) {
            val transition = rememberInfiniteTransition(label = "connect_pulse")
            val animated by transition.animateFloat(
                initialValue = 1f,
                targetValue = 0.35f,
                animationSpec =
                    infiniteRepeatable(
                        animation = tween(durationMillis = 850),
                        repeatMode = RepeatMode.Reverse,
                    ),
                label = "connect_pulse_alpha",
            )
            animated
        } else {
            0.55f
        }

    val statusText =
        if (mirrorState.isRemotePlaying) {
            "Playing on ${mirrorState.remoteDeviceName}"
        } else {
            "Paused • ${mirrorState.remoteDeviceName}"
        }

    Surface(
        modifier =
            modifier
                .clip(RoundedCornerShape(999.dp))
                .clickable(onClick = onOpenSheet),
        shape = RoundedCornerShape(999.dp),
        color = containerColor,
        border = BorderStroke(1.dp, accentColor.copy(alpha = 0.32f)),
    ) {
        Row(
            modifier =
                Modifier.padding(
                    start = if (compact) 10.dp else 12.dp,
                    end = if (compact) 6.dp else 8.dp,
                    top = if (compact) 4.dp else 6.dp,
                    bottom = if (compact) 4.dp else 6.dp,
                ),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Box(
                modifier =
                    Modifier
                        .size(if (compact) 7.dp else 8.dp)
                        .alpha(pulseAlpha)
                        .clip(CircleShape)
                        .background(accentColor),
            )
            Text(
                text = statusText,
                style = if (compact) MaterialTheme.typography.labelSmall else MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Medium,
                color = contentColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false),
            )
            Surface(
                modifier =
                    Modifier
                        .clip(RoundedCornerShape(999.dp))
                        .clickable { connectManager.transferToPhone() },
                shape = RoundedCornerShape(999.dp),
                color = accentColor.copy(alpha = 0.20f),
                border = BorderStroke(1.dp, accentColor.copy(alpha = 0.50f)),
            ) {
                Text(
                    text = "Play here",
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = accentColor,
                    maxLines = 1,
                    softWrap = false,
                    modifier =
                        Modifier.padding(
                            horizontal = if (compact) 8.dp else 10.dp,
                            vertical = if (compact) 2.dp else 4.dp,
                        ),
                )
            }
        }
    }
}
