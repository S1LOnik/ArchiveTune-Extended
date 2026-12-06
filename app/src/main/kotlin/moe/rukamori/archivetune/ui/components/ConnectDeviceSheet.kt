/*
 * ArchiveTune (2026)
 * © Rukamori — github.com/rukamori
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package moe.rukamori.archivetune.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.delay
import kotlinx.serialization.json.JsonPrimitive
import moe.rukamori.archivetune.R
import moe.rukamori.archivetune.connect.ConnectConnectionStatus
import moe.rukamori.archivetune.connect.ConnectManager
import moe.rukamori.archivetune.connect.computeEffectivePositionMs

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ConnectDeviceSheet(
    connectManager: ConnectManager,
    onDismiss: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val connectionStatus by connectManager.connectionStatus.collectAsStateWithLifecycle()
    val devices by connectManager.devices.collectAsStateWithLifecycle()
    val activeDeviceId by connectManager.activeDeviceId.collectAsStateWithLifecycle()
    val remoteStates by connectManager.remoteStates.collectAsStateWithLifecycle()
    val clockOffsetMs by connectManager.clockOffsetMs.collectAsStateWithLifecycle()
    val serverName by connectManager.serverName.collectAsStateWithLifecycle()
    val isPaired by connectManager.isPaired.collectAsStateWithLifecycle()

    val isLocalActive = connectManager.isLocalDeviceActive()
    val desktopDevice =
        remember(devices) {
            devices.firstOrNull { it.platform == "desktop" }
        }
    val desktopOnline = desktopDevice?.isOnline == true && connectionStatus == ConnectConnectionStatus.CONNECTED
    val activeRemoteState =
        remember(activeDeviceId, remoteStates, isLocalActive) {
            if (isLocalActive) null else activeDeviceId?.let { remoteStates[it] }
        }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
    ) {
        Column(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Icon(
                        painter =
                            painterResource(
                                if (connectionStatus == ConnectConnectionStatus.CONNECTED) {
                                    R.drawable.cast_connected
                                } else {
                                    R.drawable.cast
                                },
                            ),
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                    )
                    Text(
                        text = "ArchiveTune Connect",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.SemiBold,
                    )
                }

                val statusText =
                    when (connectionStatus) {
                        ConnectConnectionStatus.CONNECTED -> "Онлайн"
                        ConnectConnectionStatus.CONNECTING -> "Подключение..."
                        ConnectConnectionStatus.RECONNECTING -> "Переподключение..."
                        ConnectConnectionStatus.ERROR -> "Ошибка"
                        ConnectConnectionStatus.DISCONNECTED -> if (isPaired) "Офлайн" else "Не настроено"
                    }
                val statusColor =
                    if (connectionStatus == ConnectConnectionStatus.CONNECTED) {
                        Color(0xFF1DB954)
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Box(
                        modifier =
                            Modifier
                                .size(8.dp)
                                .clip(CircleShape)
                                .background(statusColor),
                    )
                    Text(
                        text = statusText,
                        style = MaterialTheme.typography.labelMedium,
                        color = statusColor,
                    )
                }
            }

            // Current Phone Card
            ConnectDeviceRow(
                title = "${connectManager.localDeviceName} (Этот телефон)",
                subtitle = if (isLocalActive) "Активное устройство" else "Готов к воспроизведению",
                iconRes = R.drawable.phone,
                isActive = isLocalActive,
                isOnline = true,
                onClick = {
                    if (!isLocalActive && desktopOnline) {
                        connectManager.transferToPhone()
                        onDismiss()
                    }
                },
            )

            // Desktop Card
            val desktopTitle = desktopDevice?.deviceName ?: serverName ?: "ПК (Desktop)"
            val desktopSubtitle =
                when {
                    !isPaired -> "Нажмите «Настроить подключение»"
                    !desktopOnline -> "ПК не в сети"
                    !isLocalActive -> "Воспроизводится сейчас"
                    else -> "В сети • Готов к переключению"
                }
            ConnectDeviceRow(
                title = desktopTitle,
                subtitle = desktopSubtitle,
                iconRes = R.drawable.cast,
                isActive = !isLocalActive && desktopOnline,
                isOnline = desktopOnline,
                onClick = {
                    if (desktopOnline && isLocalActive) {
                        connectManager.transferToDesktop()
                        onDismiss()
                    }
                },
            )

            if (desktopOnline) {
                if (isLocalActive) {
                    Button(
                        onClick = {
                            connectManager.transferToDesktop()
                            onDismiss()
                        },
                        modifier = Modifier.fillMaxWidth(),
                        colors =
                            ButtonDefaults.buttonColors(
                                containerColor = Color(0xFF1DB954),
                                contentColor = Color.Black,
                            ),
                    ) {
                        Text("Слушать на ПК", fontWeight = FontWeight.SemiBold)
                    }
                } else {
                    Button(
                        onClick = {
                            connectManager.transferToPhone()
                            onDismiss()
                        },
                        modifier = Modifier.fillMaxWidth(),
                        colors =
                            ButtonDefaults.buttonColors(
                                containerColor = Color(0xFF1DB954),
                                contentColor = Color.Black,
                            ),
                    ) {
                        Text("Слушать на телефоне", fontWeight = FontWeight.SemiBold)
                    }
                }
            }

            if (activeRemoteState != null && desktopOnline) {
                HorizontalDivider()
                RemoteControlCard(
                    connectManager = connectManager,
                    desktopName = desktopTitle,
                    remoteState = activeRemoteState,
                    clockOffsetMs = clockOffsetMs,
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
            ) {
                TextButton(
                    onClick = {
                        onDismiss()
                        onOpenSettings()
                    },
                ) {
                    Icon(
                        painter = painterResource(R.drawable.settings),
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(Modifier.width(6.dp))
                    Text("Настроить подключение")
                }
            }
        }
    }
}

@Composable
private fun ConnectDeviceRow(
    title: String,
    subtitle: String,
    iconRes: Int,
    isActive: Boolean,
    isOnline: Boolean,
    onClick: () -> Unit,
) {
    val activeGreen = Color(0xFF1DB954)
    Surface(
        shape = RoundedCornerShape(14.dp),
        color =
            if (isActive) {
                activeGreen.copy(alpha = 0.14f)
            } else {
                MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)
            },
        modifier =
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .clickable(enabled = isOnline, onClick = onClick),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Icon(
                painter = painterResource(iconRes),
                contentDescription = null,
                tint = if (isActive) activeGreen else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(24.dp),
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = if (isActive) FontWeight.SemiBold else FontWeight.Medium,
                    color = if (isActive) activeGreen else MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun RemoteControlCard(
    connectManager: ConnectManager,
    desktopName: String,
    remoteState: moe.rukamori.archivetune.connect.PlaybackState,
    clockOffsetMs: Long,
) {
    var effectivePosMs by remember(remoteState) {
        mutableLongStateOf(
            computeEffectivePositionMs(remoteState, System.currentTimeMillis(), clockOffsetMs),
        )
    }
    LaunchedEffect(remoteState, clockOffsetMs) {
        while (true) {
            effectivePosMs =
                computeEffectivePositionMs(remoteState, System.currentTimeMillis(), clockOffsetMs)
            if (!remoteState.isPlaying) break
            delay(250L)
        }
    }

    var sliderVolume by remember(remoteState.volume) { mutableFloatStateOf(remoteState.volume) }
    val track = remoteState.currentTrack
    val durationMs = (track?.durationMs ?: 0L).coerceAtLeast(1L)

    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(
            text = "Управление: $desktopName",
            style = MaterialTheme.typography.labelMedium,
            color = Color(0xFF1DB954),
        )
        if (track != null) {
            Text(
                text = "${track.title} — ${track.artist}",
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (track != null && track.durationMs > 0L) {
            Slider(
                value = (effectivePosMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f),
                onValueChange = { fraction ->
                    val targetMs = (fraction * durationMs).toLong()
                    effectivePosMs = targetMs
                    connectManager.sendCommand("seek", JsonPrimitive(targetMs))
                },
            )
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = { connectManager.sendCommand("previous") }) {
                Icon(painterResource(R.drawable.player_skip_previous), contentDescription = "Previous")
            }
            FilledTonalButton(onClick = { connectManager.sendCommand("toggle_play") }) {
                Icon(
                    painterResource(
                        if (remoteState.isPlaying) R.drawable.player_pause else R.drawable.player_play,
                    ),
                    contentDescription = if (remoteState.isPlaying) "Pause" else "Play",
                )
            }
            IconButton(onClick = { connectManager.sendCommand("next") }) {
                Icon(painterResource(R.drawable.player_skip_next), contentDescription = "Next")
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = "Громкость",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Slider(
                value = sliderVolume,
                onValueChange = { sliderVolume = it },
                onValueChangeFinished = {
                    connectManager.sendCommand("set_volume", JsonPrimitive(sliderVolume))
                },
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
fun ConnectRemoteControlBanner(
    connectManager: ConnectManager,
    modifier: Modifier = Modifier,
    onOpenSheet: () -> Unit = {},
) {
    val connectionStatus by connectManager.connectionStatus.collectAsStateWithLifecycle()
    val activeDeviceId by connectManager.activeDeviceId.collectAsStateWithLifecycle()
    val remoteStates by connectManager.remoteStates.collectAsStateWithLifecycle()
    val devices by connectManager.devices.collectAsStateWithLifecycle()
    val serverName by connectManager.serverName.collectAsStateWithLifecycle()

    if (connectionStatus != ConnectConnectionStatus.CONNECTED) return
    if (connectManager.isLocalDeviceActive()) return

    val activeState = activeDeviceId?.let { remoteStates[it] } ?: return
    val desktopName =
        devices.firstOrNull { it.deviceId == activeDeviceId }?.deviceName
            ?: serverName
            ?: activeState.deviceName

    Surface(
        modifier =
            modifier
                .fillMaxWidth()
                .clickable(onClick = onOpenSheet),
        color = Color(0xFF1DB954).copy(alpha = 0.16f),
        shape = RoundedCornerShape(12.dp),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(
                painter = painterResource(R.drawable.cast_connected),
                contentDescription = null,
                tint = Color(0xFF1DB954),
                modifier = Modifier.size(18.dp),
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Играет на ПК ($desktopName)",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = Color(0xFF1DB954),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                activeState.currentTrack?.let { track ->
                    Text(
                        text = "${track.title} — ${track.artist}",
                        style = MaterialTheme.typography.bodySmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            IconButton(
                onClick = { connectManager.sendCommand("previous") },
                modifier = Modifier.size(32.dp),
            ) {
                Icon(
                    painter = painterResource(R.drawable.player_skip_previous),
                    contentDescription = "Previous",
                    modifier = Modifier.size(18.dp),
                )
            }
            IconButton(
                onClick = { connectManager.sendCommand("toggle_play") },
                modifier = Modifier.size(32.dp),
            ) {
                Icon(
                    painter =
                        painterResource(
                            if (activeState.isPlaying) R.drawable.player_pause else R.drawable.player_play,
                        ),
                    contentDescription = "Play/Pause",
                    modifier = Modifier.size(18.dp),
                )
            }
            IconButton(
                onClick = { connectManager.sendCommand("next") },
                modifier = Modifier.size(32.dp),
            ) {
                Icon(
                    painter = painterResource(R.drawable.player_skip_next),
                    contentDescription = "Next",
                    modifier = Modifier.size(18.dp),
                )
            }
            OutlinedButton(
                onClick = { connectManager.transferToPhone() },
                modifier = Modifier.height(30.dp),
                contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 10.dp, vertical = 0.dp),
            ) {
                Text("Сюда", style = MaterialTheme.typography.labelSmall)
            }
        }
    }
}
