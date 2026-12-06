/*
 * ArchiveTune (2026)
 * © Rukamori — github.com/rukamori
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package moe.rukamori.archivetune.ui.components

import android.content.ClipboardManager
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonPrimitive
import moe.rukamori.archivetune.R
import moe.rukamori.archivetune.connect.CONNECT_DEFAULT_PORT
import moe.rukamori.archivetune.connect.ConnectConnectionStatus
import moe.rukamori.archivetune.connect.ConnectManager
import moe.rukamori.archivetune.connect.ConnectPairingUriData
import moe.rukamori.archivetune.connect.PlaybackState
import moe.rukamori.archivetune.connect.computeEffectivePositionMs
import moe.rukamori.archivetune.connect.parseConnectPairingInput
import moe.rukamori.archivetune.utils.makeTimeString

internal val ConnectAccentGreen = Color(0xFF1DB954)

/** Provides a sheet launcher callable from nested player/miniplayer/queue composables. */
val LocalOpenConnectSheet = staticCompositionLocalOf<(() -> Unit)?> { null }

@Composable
fun ConnectStatusIconButton(
    connectManager: ConnectManager,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    iconSize: Dp = 22.dp,
    inactiveTint: Color = MaterialTheme.colorScheme.onSurface,
) {
    val connectionStatus by connectManager.connectionStatus.collectAsStateWithLifecycle()
    val activeDeviceId by connectManager.activeDeviceId.collectAsStateWithLifecycle()
    val isConnected = connectionStatus == ConnectConnectionStatus.CONNECTED
    val isRemoteActive = isConnected && !connectManager.isLocalDeviceActive() && activeDeviceId != null

    IconButton(
        onClick = onClick,
        modifier = modifier,
    ) {
        Box(contentAlignment = Alignment.TopEnd) {
            Icon(
                painter =
                    painterResource(
                        if (isConnected) R.drawable.cast_connected else R.drawable.cast,
                    ),
                contentDescription = "ArchiveTune Connect",
                tint = if (isConnected) ConnectAccentGreen else inactiveTint,
                modifier = Modifier.size(iconSize),
            )
            if (isRemoteActive) {
                Box(
                    modifier =
                        Modifier
                            .size(7.dp)
                            .clip(CircleShape)
                            .background(ConnectAccentGreen),
                )
            }
        }
    }
}

@Composable
fun ConnectIdleDockBar(
    connectManager: ConnectManager,
    onOpenSheet: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val connectionStatus by connectManager.connectionStatus.collectAsStateWithLifecycle()
    val serverName by connectManager.serverName.collectAsStateWithLifecycle()
    val isPaired by connectManager.isPaired.collectAsStateWithLifecycle()
    val isConnected = connectionStatus == ConnectConnectionStatus.CONNECTED
    val hasRemoteBanner = isConnected && !connectManager.isLocalDeviceActive() && connectManager.getActiveRemoteState() != null

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        horizontalAlignment = Alignment.End,
    ) {
        if (hasRemoteBanner) {
            ConnectRemoteControlBanner(
                connectManager = connectManager,
                onOpenSheet = onOpenSheet,
            )
        } else {
            Surface(
                onClick = onOpenSheet,
                shape = CircleShape,
                color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.94f),
                tonalElevation = 4.dp,
                shadowElevation = 4.dp,
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 9.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(
                        painter =
                            painterResource(
                                if (isConnected) R.drawable.cast_connected else R.drawable.cast,
                            ),
                        contentDescription = "ArchiveTune Connect",
                        tint = if (isConnected) ConnectAccentGreen else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp),
                    )
                    Text(
                        text =
                            when {
                                isConnected -> serverName ?: "ПК в сети"
                                isPaired -> serverName?.let { "$it (Офлайн)" } ?: "Connect: Офлайн"
                                else -> "Подключить ПК"
                            },
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Medium,
                        color = if (isConnected) ConnectAccentGreen else MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ConnectDeviceSheet(
    connectManager: ConnectManager,
    onDismiss: () -> Unit,
    onOpenSettings: () -> Unit,
    initialPairingUri: ConnectPairingUriData? = null,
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
    var showQuickPairing by remember(isPaired, desktopOnline, initialPairingUri) {
        mutableStateOf(!isPaired || initialPairingUri != null)
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
    ) {
        Column(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // Header + connection badge
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Row(
                    modifier = Modifier.weight(1f),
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
                        tint =
                            if (connectionStatus == ConnectConnectionStatus.CONNECTED) {
                                ConnectAccentGreen
                            } else {
                                MaterialTheme.colorScheme.primary
                            },
                    )
                    Text(
                        text = "ArchiveTune Connect",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                val statusText =
                    when (connectionStatus) {
                        ConnectConnectionStatus.CONNECTED -> "Онлайн"
                        ConnectConnectionStatus.CONNECTING -> "Подключение..."
                        ConnectConnectionStatus.RECONNECTING -> "Переподключение..."
                        ConnectConnectionStatus.ERROR -> "Ошибка"
                        ConnectConnectionStatus.DISCONNECTED -> if (isPaired) "Офлайн" else "Не подключено"
                    }
                val statusColor =
                    if (connectionStatus == ConnectConnectionStatus.CONNECTED) {
                        ConnectAccentGreen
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
                        maxLines = 1,
                        softWrap = false,
                    )
                }
            }

            // Current Phone Card
            val localState = connectManager.currentLocalDeviceIdForUi()?.let { remoteStates[it] }
            ConnectDeviceRow(
                title = "${connectManager.localDeviceName} (Этот телефон)",
                subtitle =
                    when {
                        isLocalActive && localState?.isPlaying == false -> "Активно • На паузе (доступен с ПК)"
                        isLocalActive -> "Активное устройство"
                        else -> "Готов к воспроизведению"
                    },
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
            val desktopRemoteState = desktopDevice?.deviceId?.let { remoteStates[it] }
            val desktopSubtitle =
                when {
                    !isPaired -> "Введите адрес или вставьте ссылку сопряжения"
                    !desktopOnline -> "ПК не в сети"
                    !isLocalActive && desktopRemoteState?.isPlaying == true -> "Играет сейчас"
                    !isLocalActive -> "Активно • На паузе"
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

            // Quick Transfer or Reconnect action
            if (desktopOnline) {
                Button(
                    onClick = {
                        if (isLocalActive) connectManager.transferToDesktop() else connectManager.transferToPhone()
                        onDismiss()
                    },
                    modifier = Modifier.fillMaxWidth(),
                    colors =
                        ButtonDefaults.buttonColors(
                            containerColor = ConnectAccentGreen,
                            contentColor = Color.Black,
                        ),
                ) {
                    Text(
                        text = if (isLocalActive) "Слушать на ПК" else "Переключить сюда (на телефон)",
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            } else if (isPaired && connectionStatus != ConnectConnectionStatus.CONNECTED) {
                OutlinedButton(
                    onClick = { connectManager.reconnectNow(forceRestart = true) },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text("Переподключиться к ${serverName ?: "ПК"}")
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

            if (showQuickPairing || initialPairingUri != null) {
                HorizontalDivider()
                ConnectQuickPairingSection(
                    connectManager = connectManager,
                    initialHost = initialPairingUri?.host,
                    initialPort = initialPairingUri?.port,
                    initialPin = initialPairingUri?.pin,
                    onPairedSuccess = { showQuickPairing = false },
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (isPaired && !showQuickPairing) {
                    TextButton(onClick = { showQuickPairing = true }) {
                        Text("Ссылка / IP вручную")
                    }
                } else {
                    Spacer(Modifier.width(1.dp))
                }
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
fun ConnectQuickPairingSection(
    connectManager: ConnectManager,
    modifier: Modifier = Modifier,
    initialHost: String? = null,
    initialPort: Int? = null,
    initialPin: String? = null,
    onPairedSuccess: () -> Unit = {},
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var pairLinkInput by remember { mutableStateOf("") }
    var hostInput by remember(initialHost) { mutableStateOf(initialHost.orEmpty()) }
    var portInput by remember(initialPort) { mutableStateOf((initialPort ?: CONNECT_DEFAULT_PORT).toString()) }
    var pinInput by remember(initialPin) { mutableStateOf(initialPin.orEmpty()) }
    var isPairing by remember { mutableStateOf(false) }
    var feedbackMessage by remember { mutableStateOf<String?>(null) }
    var isSuccessMessage by remember { mutableStateOf(false) }

    fun applyParsedInput(raw: String) {
        pairLinkInput = raw
        val parsed = parseConnectPairingInput(raw)
        if (parsed != null) {
            hostInput = parsed.host
            portInput = parsed.port.toString()
            if (parsed.pin.isNotBlank()) {
                pinInput = parsed.pin.take(6)
            }
            feedbackMessage = "Данные из ссылки применены"
            isSuccessMessage = true
        } else if (raw.isNotBlank()) {
            feedbackMessage = "Ожидается archivetune-connect://pair?host=...&port=...&pin=..."
            isSuccessMessage = false
        }
    }

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            text = "Быстрое сопряжение (ссылка / QR / IP / PIN)",
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.primary,
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            OutlinedTextField(
                value = pairLinkInput,
                onValueChange = { applyParsedInput(it) },
                label = { Text("Ссылка или QR-строка") },
                placeholder = { Text("archivetune-connect://pair?host=...") },
                singleLine = true,
                modifier = Modifier.weight(1f),
            )
            OutlinedButton(
                onClick = {
                    val clipboard = context.getSystemService(ClipboardManager::class.java)
                    val clipText = clipboard?.primaryClip?.getItemAt(0)?.coerceToText(context)?.toString().orEmpty()
                    if (clipText.isNotBlank()) {
                        applyParsedInput(clipText)
                    } else {
                        feedbackMessage = "Буфер обмена пуст"
                        isSuccessMessage = false
                    }
                },
            ) {
                Text("Вставить")
            }
        }

        OutlinedTextField(
            value = hostInput,
            onValueChange = { hostInput = it },
            label = { Text("IP или Tailscale адрес ПК") },
            placeholder = { Text("192.168.1.10 или 100.x.x.x") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            OutlinedTextField(
                value = portInput,
                onValueChange = { portInput = it.filter { ch -> ch.isDigit() } },
                label = { Text("Порт") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                singleLine = true,
                modifier = Modifier.weight(1f),
            )
            OutlinedTextField(
                value = pinInput,
                onValueChange = { if (it.length <= 6) pinInput = it.filter { ch -> ch.isDigit() } },
                label = { Text("PIN (6 цифр)") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                singleLine = true,
                modifier = Modifier.weight(1.4f),
            )
        }

        feedbackMessage?.let { msg ->
            Text(
                text = msg,
                style = MaterialTheme.typography.bodySmall,
                color = if (isSuccessMessage) ConnectAccentGreen else MaterialTheme.colorScheme.error,
            )
        }

        Button(
            onClick = {
                val parsedInline = parseConnectPairingInput(hostInput)
                if (parsedInline != null) {
                    applyParsedInput(hostInput)
                }
                val port = portInput.toIntOrNull() ?: CONNECT_DEFAULT_PORT
                if (hostInput.isBlank()) {
                    feedbackMessage = "Введите IP / Tailscale адрес или вставьте ссылку"
                    isSuccessMessage = false
                    return@Button
                }
                isPairing = true
                feedbackMessage = null
                scope.launch {
                    connectManager
                        .pairAndConnect(hostInput, port, pinInput)
                        .onSuccess { resp ->
                            isSuccessMessage = true
                            feedbackMessage = "Подключено к ${resp.serverDeviceName}"
                            onPairedSuccess()
                        }.onFailure { err ->
                            isSuccessMessage = false
                            feedbackMessage = err.message ?: "Не удалось подключиться"
                        }
                    isPairing = false
                }
            },
            enabled = !isPairing,
            modifier = Modifier.fillMaxWidth(),
        ) {
            if (isPairing) {
                CircularProgressIndicator(
                    modifier = Modifier.size(18.dp),
                    strokeWidth = 2.dp,
                )
                Spacer(Modifier.width(8.dp))
            }
            Text("Подключить ПК")
        }
    }
}

private fun ConnectManager.currentLocalDeviceIdForUi(): String? =
    devices.value.firstOrNull { it.platform == "android" }?.deviceId

@Composable
private fun ConnectDeviceRow(
    title: String,
    subtitle: String,
    iconRes: Int,
    isActive: Boolean,
    isOnline: Boolean,
    onClick: () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color =
            if (isActive) {
                ConnectAccentGreen.copy(alpha = 0.14f)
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
                tint = if (isActive) ConnectAccentGreen else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(24.dp),
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = if (isActive) FontWeight.SemiBold else FontWeight.Medium,
                    color = if (isActive) ConnectAccentGreen else MaterialTheme.colorScheme.onSurface,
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
private fun ConnectTrackArtwork(
    thumbnailUrl: String?,
    size: Dp,
    cornerRadius: Dp = 8.dp,
) {
    Box(
        modifier =
            Modifier
                .size(size)
                .clip(RoundedCornerShape(cornerRadius))
                .background(MaterialTheme.colorScheme.surfaceVariant),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            painter = painterResource(R.drawable.music_note),
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(size * 0.5f),
        )
        if (!thumbnailUrl.isNullOrBlank()) {
            AsyncImage(
                model = thumbnailUrl,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        }
    }
}

@Composable
private fun RemoteControlCard(
    connectManager: ConnectManager,
    desktopName: String,
    remoteState: PlaybackState,
    clockOffsetMs: Long,
) {
    var isUserSeeking by remember { mutableStateOf(false) }
    var effectivePosMs by remember(remoteState) {
        mutableLongStateOf(
            computeEffectivePositionMs(remoteState, System.currentTimeMillis(), clockOffsetMs),
        )
    }
    LaunchedEffect(remoteState, clockOffsetMs) {
        while (true) {
            if (!isUserSeeking) {
                effectivePosMs =
                    computeEffectivePositionMs(remoteState, System.currentTimeMillis(), clockOffsetMs)
            }
            if (!remoteState.isPlaying) break
            delay(250L)
        }
    }

    var sliderVolume by remember(remoteState.volume) { mutableFloatStateOf(remoteState.volume) }
    val track = remoteState.currentTrack
    val durationMs = (track?.durationMs ?: 0L).coerceAtLeast(1L)

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "Управление: $desktopName",
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                color = ConnectAccentGreen,
            )
            Surface(
                shape = CircleShape,
                color =
                    if (remoteState.isPlaying) {
                        ConnectAccentGreen.copy(alpha = 0.16f)
                    } else {
                        MaterialTheme.colorScheme.surfaceVariant
                    },
            ) {
                Text(
                    text = if (remoteState.isPlaying) "Играет" else "На паузе",
                    style = MaterialTheme.typography.labelSmall,
                    color =
                        if (remoteState.isPlaying) {
                            ConnectAccentGreen
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                )
            }
        }

        if (track != null) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                ConnectTrackArtwork(
                    thumbnailUrl = track.thumbnailUrl,
                    size = 52.dp,
                    cornerRadius = 10.dp,
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = track.title,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = track.artist,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }

        if (track != null && track.durationMs > 0L) {
            Column {
                Slider(
                    value = (effectivePosMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f),
                    onValueChange = { fraction ->
                        isUserSeeking = true
                        val targetMs = (fraction * durationMs).toLong()
                        effectivePosMs = targetMs
                        connectManager.sendDebouncedSeek(targetMs, immediate = false)
                    },
                    onValueChangeFinished = {
                        connectManager.sendDebouncedSeek(effectivePosMs, immediate = true)
                        isUserSeeking = false
                    },
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = makeTimeString(effectivePosMs),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        text = makeTimeString(durationMs),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(
                onClick = {
                    connectManager.sendCommand("set_shuffle", JsonPrimitive(!remoteState.shuffle))
                },
            ) {
                Icon(
                    painter = painterResource(R.drawable.player_shuffle),
                    contentDescription = "Shuffle",
                    tint = if (remoteState.shuffle) ConnectAccentGreen else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(20.dp),
                )
            }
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
            val nextRepeat =
                when (remoteState.repeatMode.lowercase()) {
                    "off" -> "all"
                    "all" -> "one"
                    else -> "off"
                }
            IconButton(
                onClick = {
                    connectManager.sendCommand("set_repeat", JsonPrimitive(nextRepeat))
                },
            ) {
                Icon(
                    painter =
                        painterResource(
                            if (remoteState.repeatMode.equals("one", ignoreCase = true)) {
                                R.drawable.player_repeat_one
                            } else {
                                R.drawable.player_repeat
                            },
                        ),
                    contentDescription = "Repeat",
                    tint =
                        if (remoteState.repeatMode.equals("off", ignoreCase = true)) {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        } else {
                            ConnectAccentGreen
                        },
                    modifier = Modifier.size(20.dp),
                )
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(
                painter =
                    painterResource(
                        if (sliderVolume <= 0.01f) R.drawable.player_volume_off else R.drawable.player_volume_up,
                    ),
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(18.dp),
            )
            Slider(
                value = sliderVolume,
                onValueChange = { value ->
                    sliderVolume = value
                    connectManager.sendDebouncedVolume(value, immediate = false)
                },
                onValueChangeFinished = {
                    connectManager.sendDebouncedVolume(sliderVolume, immediate = true)
                },
                modifier = Modifier.weight(1f),
            )
        }

        // Up Next remote queue preview (tap any track to jump)
        val queue = remoteState.queue
        if (queue.size > 1) {
            val startIdx = remoteState.currentIndex.coerceAtLeast(0)
            val sliceEnd = (startIdx + 5).coerceAtMost(queue.size)
            val previewIndices = (startIdx until sliceEnd)
            if (previewIndices.any()) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = "Очередь на ПК",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    previewIndices.forEach { idx ->
                        val item = queue[idx]
                        val isCurrent = idx == remoteState.currentIndex
                        Row(
                            modifier =
                                Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(
                                        if (isCurrent) {
                                            ConnectAccentGreen.copy(alpha = 0.12f)
                                        } else {
                                            Color.Transparent
                                        },
                                    ).clickable {
                                        connectManager.sendCommand("jump_to_index", JsonPrimitive(idx))
                                    }.padding(horizontal = 8.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            ConnectTrackArtwork(
                                thumbnailUrl = item.thumbnailUrl,
                                size = 34.dp,
                                cornerRadius = 6.dp,
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = item.title,
                                    style = MaterialTheme.typography.bodySmall,
                                    fontWeight = if (isCurrent) FontWeight.SemiBold else FontWeight.Normal,
                                    color = if (isCurrent) ConnectAccentGreen else MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = item.artist,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }
            }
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
        color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.96f),
        tonalElevation = 4.dp,
        shadowElevation = 4.dp,
        shape = RoundedCornerShape(16.dp),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            ConnectTrackArtwork(
                thumbnailUrl = activeState.currentTrack?.thumbnailUrl,
                size = 38.dp,
                cornerRadius = 8.dp,
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text =
                        if (activeState.isPlaying) {
                            "Играет на ПК • $desktopName"
                        } else {
                            "На паузе • $desktopName"
                        },
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = ConnectAccentGreen,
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
                modifier = Modifier.size(30.dp),
            ) {
                Icon(
                    painter = painterResource(R.drawable.player_skip_previous),
                    contentDescription = "Previous",
                    modifier = Modifier.size(18.dp),
                )
            }
            IconButton(
                onClick = { connectManager.sendCommand("toggle_play") },
                modifier = Modifier.size(30.dp),
            ) {
                Icon(
                    painter =
                        painterResource(
                            if (activeState.isPlaying) R.drawable.player_pause else R.drawable.player_play,
                        ),
                    contentDescription = "Play/Pause",
                    tint = ConnectAccentGreen,
                    modifier = Modifier.size(20.dp),
                )
            }
            IconButton(
                onClick = { connectManager.sendCommand("next") },
                modifier = Modifier.size(30.dp),
            ) {
                Icon(
                    painter = painterResource(R.drawable.player_skip_next),
                    contentDescription = "Next",
                    modifier = Modifier.size(18.dp),
                )
            }
            Surface(
                onClick = { connectManager.transferToPhone() },
                shape = CircleShape,
                color = ConnectAccentGreen.copy(alpha = 0.16f),
                border = androidx.compose.foundation.BorderStroke(1.dp, ConnectAccentGreen.copy(alpha = 0.45f)),
            ) {
                Text(
                    text = "Сюда",
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = ConnectAccentGreen,
                    maxLines = 1,
                    softWrap = false,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                )
            }
        }
    }
}
