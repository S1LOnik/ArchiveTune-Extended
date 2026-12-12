/*
 * ArchiveTune (2026)
 * © Rukamori — github.com/rukamori
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package moe.rukamori.archivetune.ui.screens.settings

import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import moe.rukamori.archivetune.LocalPlayerAwareWindowInsets
import moe.rukamori.archivetune.R
import moe.rukamori.archivetune.connect.CONNECT_DEFAULT_PORT
import moe.rukamori.archivetune.connect.CONNECT_LOCAL_NETWORK_PERMISSION_MESSAGE
import moe.rukamori.archivetune.connect.ConnectConnectionStatus
import moe.rukamori.archivetune.connect.ConnectDiscovery
import moe.rukamori.archivetune.connect.ConnectManager
import moe.rukamori.archivetune.connect.missingConnectLocalNetworkPermission
import moe.rukamori.archivetune.ui.components.ConnectConnectionHint
import moe.rukamori.archivetune.ui.components.ConnectPeerList
import moe.rukamori.archivetune.ui.components.rememberConnectLocalNetworkAction
import moe.rukamori.archivetune.connect.parseConnectPairingInput
import androidx.compose.ui.res.stringResource
import moe.rukamori.archivetune.constants.ConnectHostKey
import moe.rukamori.archivetune.constants.ConnectPortKey
import moe.rukamori.archivetune.constants.ShowConnectInPlayerKey
import moe.rukamori.archivetune.constants.ConnectLiveSyncKey
import moe.rukamori.archivetune.ui.component.SwitchPreference
import moe.rukamori.archivetune.utils.rememberPreference
import moe.rukamori.archivetune.ui.component.IconButton
import moe.rukamori.archivetune.ui.utils.backToMain
import moe.rukamori.archivetune.utils.dataStore
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import javax.inject.Inject

@HiltViewModel
class ConnectSettingsViewModel
    @Inject
    constructor(
        val connectManager: ConnectManager,
        val discovery: ConnectDiscovery,
        @ApplicationContext private val context: Context,
    ) : ViewModel() {
        suspend fun loadSavedEndpoint(): Pair<String, Int> {
            val prefs = context.dataStore.data.first()
            val host = prefs[ConnectHostKey] ?: ""
            val port = prefs[ConnectPortKey] ?: CONNECT_DEFAULT_PORT
            return host to port
        }
    }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ConnectSettingsScreen(
    navController: NavController,
    viewModel: ConnectSettingsViewModel = hiltViewModel(),
) {
    val connectManager = viewModel.connectManager
    val discovery = viewModel.discovery
    val scope = rememberCoroutineScope()
    val context = LocalContext.current

    val connectionStatus by connectManager.connectionStatus.collectAsStateWithLifecycle()
    val statusError by connectManager.statusError.collectAsStateWithLifecycle()
    val serverName by connectManager.serverName.collectAsStateWithLifecycle()
    val isPaired by connectManager.isPaired.collectAsStateWithLifecycle()
    val liveSyncActive by connectManager.liveSyncActive.collectAsStateWithLifecycle()
    val (liveSyncEnabled, setLiveSyncEnabled) = rememberPreference(ConnectLiveSyncKey, false)
    val discoveredHosts by discovery.discoveredHosts.collectAsStateWithLifecycle()
    val totalEvents by connectManager.totalUnifiedEvents.collectAsStateWithLifecycle()
    val lastSyncAtMs by connectManager.lastSyncAtMs.collectAsStateWithLifecycle()
    val isSyncingStats by connectManager.isSyncingStats.collectAsStateWithLifecycle()

    var hostInput by remember { mutableStateOf("") }
    var portInput by remember { mutableStateOf(CONNECT_DEFAULT_PORT.toString()) }
    var pinInput by remember { mutableStateOf("") }
    var endpointWithoutPin by remember { mutableStateOf<Pair<String, Int>?>(null) }
    val requiresPin = endpointWithoutPin != (hostInput to portInput.toIntOrNull())
    var isPairing by remember { mutableStateOf(false) }
    var feedbackMessage by remember { mutableStateOf<String?>(null) }
    var pairingSucceeded by remember { mutableStateOf(false) }
    var canDiscover by remember { mutableStateOf(context.missingConnectLocalNetworkPermission() == null) }
    val withLocalNetworkPermission = rememberConnectLocalNetworkAction {
        feedbackMessage = CONNECT_LOCAL_NETWORK_PERMISSION_MESSAGE
    }

    fun withConnectPermission(host: String?, action: () -> Unit) {
        withLocalNetworkPermission(host) {
            canDiscover = context.missingConnectLocalNetworkPermission() == null
            action()
        }
    }

    fun pair(host: String, port: Int, pin: String) {
        if (isPairing) return
        pairingSucceeded = false
        if (host.isBlank() || port !in 1..65535) {
            feedbackMessage = "Enter a valid desktop host and port (1–65535)"
            return
        }
        feedbackMessage = null
        withConnectPermission(host) {
            isPairing = true
            scope.launch {
                try {
                    connectManager.pairAndConnect(host, port, pin)
                        .onSuccess {
                            pairingSucceeded = true
                            feedbackMessage = "Paired successfully"
                        }.onFailure { err ->
                            feedbackMessage = err.message ?: "Failed to connect"
                        }
                } finally {
                    isPairing = false
                }
            }
        }
    }

    LaunchedEffect(Unit) {
        val (savedHost, savedPort) = viewModel.loadSavedEndpoint()
        if (savedHost.isNotBlank()) hostInput = savedHost
        portInput = savedPort.toString()
    }

    DisposableEffect(canDiscover) {
        if (canDiscover) discovery.startDiscovery()
        onDispose {
            if (canDiscover) discovery.stopDiscovery()
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("ArchiveTune Connect") },
                navigationIcon = {
                    IconButton(
                        onClick = navController::navigateUp,
                        onLongClick = navController::backToMain,
                    ) {
                        Icon(
                            painterResource(R.drawable.arrow_back),
                            contentDescription = null,
                        )
                    }
                },
            )
        },
    ) { innerPadding ->
        Column(
            modifier =
                Modifier
                    .padding(top = innerPadding.calculateTopPadding())
                    .windowInsetsPadding(
                        LocalPlayerAwareWindowInsets.current.only(
                            WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom,
                        ),
                    ).verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 12.dp)
                    .padding(bottom = SettingsDimensions.ScreenBottomPadding),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            // Connection Status Card
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    val statusLabel =
                        when (connectionStatus) {
                            ConnectConnectionStatus.CONNECTED -> "Connected to ${serverName ?: "Desktop"}"
                            ConnectConnectionStatus.CONNECTING -> "Connecting..."
                            ConnectConnectionStatus.RECONNECTING -> "Reconnecting..."
                            ConnectConnectionStatus.ERROR -> "Connection error"
                            ConnectConnectionStatus.DISCONNECTED ->
                                if (isPaired) "Disconnected" else "Not paired"
                        }
                    Text(
                        text = statusLabel,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        color =
                            if (connectionStatus == ConnectConnectionStatus.CONNECTED) {
                                Color(0xFF1DB954)
                            } else {
                                MaterialTheme.colorScheme.onSurface
                            },
                    )
                    if (connectionStatus != ConnectConnectionStatus.CONNECTED) {
                        statusError?.let { ConnectConnectionHint(it) }
                    }
                    if (isPaired) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            if (connectionStatus != ConnectConnectionStatus.CONNECTED) {
                                Button(
                                    onClick = {
                                        scope.launch {
                                            withConnectPermission(connectManager.savedHost(), connectManager::reconnectNow)
                                        }
                                    },
                                    enabled = !isPairing,
                                ) {
                                    Text(if (connectionStatus == ConnectConnectionStatus.DISCONNECTED) "Connect" else "Retry")
                                }
                            }
                            if (connectionStatus != ConnectConnectionStatus.DISCONNECTED) {
                                OutlinedButton(onClick = { connectManager.disconnect() }) {
                                    Text("Disconnect")
                                }
                            }
                        }
                        Row {
                            OutlinedButton(onClick = connectManager::unpairAndDisconnect, enabled = !isPairing) {
                                Text("Unpair Desktop")
                            }
                        }
                    }
                }
            }

            Surface(
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f),
                modifier = Modifier.fillMaxWidth(),
            ) {
                SwitchPreference(
                    title = { Text(stringResource(R.string.connect_live_sync)) },
                    description = stringResource(
                        when {
                            !liveSyncEnabled -> R.string.connect_live_sync_description
                            liveSyncActive -> R.string.connect_live_sync_active
                            connectionStatus == ConnectConnectionStatus.CONNECTED -> R.string.connect_live_sync_legacy
                            else -> R.string.connect_live_sync_waiting
                        },
                    ),
                    checked = liveSyncEnabled,
                    onCheckedChange = setLiveSyncEnabled,
                )
            }

            ConnectPeerList(connectManager)

            val (showConnectInPlayer, setShowConnectInPlayer) = rememberPreference(ShowConnectInPlayerKey, true)
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f),
                modifier = Modifier.fillMaxWidth(),
            ) {
                SwitchPreference(
                    title = { Text(stringResource(R.string.show_connect_in_player)) },
                    description = stringResource(R.string.show_connect_in_player_desc),
                    checked = showConnectInPlayer,
                    onCheckedChange = setShowConnectInPlayer,
                )
            }

            // Discovered Hosts (mDNS + UDP)
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "Discovered devices on local network",
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.primary,
                )
                if (!canDiscover) {
                    OutlinedButton(onClick = { withConnectPermission(null) {} }) {
                        Text("Allow local network access")
                    }
                } else if (discoveredHosts.isEmpty()) {
                    Text(
                        text = "Searching via mDNS and UDP...",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    discoveredHosts.forEach { item ->
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f),
                            modifier =
                                Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .clickable(enabled = !isPairing) {
                                        hostInput = item.host
                                        portInput = item.port.toString()
                                        pinInput = ""
                                        feedbackMessage = null
                                        endpointWithoutPin = null
                                        scope.launch {
                                            connectManager
                                                .fetchServerInfo(item.host, item.port)
                                                .onSuccess { info ->
                                                    if (!info.requiresPin && hostInput == item.host && portInput == item.port.toString()) {
                                                        endpointWithoutPin = item.host to item.port
                                                    }
                                                }
                                        }
                                    },
                        ) {
                            Row(
                                modifier = Modifier.padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                Icon(painterResource(R.drawable.cast), contentDescription = null)
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = item.deviceName,
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.Medium,
                                    )
                                    Text(
                                        text = "${item.host}:${item.port} (${if (item.viaMdns) "mDNS" else "UDP"})",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Manual / Tailscale / URI / QR Pairing
            var pairingUriInput by remember { mutableStateOf("") }
            fun applyPairingUri(raw: String, autoSubmit: Boolean = false) {
                val parsed = parseConnectPairingInput(raw)
                if (parsed == null) {
                    feedbackMessage = "Invalid pairing link or QR format"
                    return
                }
                hostInput = parsed.host
                portInput = parsed.port.toString()
                pinInput = parsed.pin.take(6)
                pairingUriInput = raw.trim()
                feedbackMessage = null
                if (autoSubmit) {
                    pair(parsed.host, parsed.port, pinInput)
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "Connect via Wi-Fi / Tailscale / USB",
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    TextButton(
                        enabled = !isPairing,
                        onClick = {
                            val clipboard = context.getSystemService(ClipboardManager::class.java)
                            val clipText =
                                clipboard?.primaryClip?.takeIf { it.itemCount > 0 }
                                    ?.getItemAt(0)
                                    ?.coerceToText(context)
                                    ?.toString()
                                    .orEmpty()
                            if (clipText.isBlank()) {
                                feedbackMessage = "Clipboard is empty"
                            } else {
                                applyPairingUri(clipText, autoSubmit = true)
                            }
                        },
                    ) {
                        Text("Paste QR / URI")
                    }
                }
                OutlinedTextField(
                    value = pairingUriInput,
                    onValueChange = { raw ->
                        pairingUriInput = raw
                        val parsed = parseConnectPairingInput(raw)
                        if (parsed != null) {
                            hostInput = parsed.host
                            portInput = parsed.port.toString()
                            pinInput = parsed.pin.take(6)
                            feedbackMessage = null
                        }
                    },
                    label = { Text("Pairing link / QR JSON (optional)") },
                    placeholder = { Text("archivetune-connect://pair?host=...&port=27481&pin=...") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = hostInput,
                    onValueChange = { hostInput = it },
                    label = { Text("Desktop host") },
                    placeholder = { Text("127.0.0.1 for USB") },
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
                        label = { Text("Port") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                    )
                    OutlinedTextField(
                        value = pinInput,
                        onValueChange = { if (it.length <= 6) pinInput = it.filter { ch -> ch.isDigit() } },
                        label = { Text(if (requiresPin) "PIN (6 digits)" else "PIN (optional)") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        modifier = Modifier.weight(1.4f),
                    )
                }

                feedbackMessage?.let { msg ->
                    Text(
                        text = msg,
                        style = MaterialTheme.typography.bodySmall,
                        color = if (pairingSucceeded) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
                    )
                }

                Button(
                    onClick = { pair(hostInput, portInput.toIntOrNull() ?: 0, pinInput) },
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
                    Text("Connect")
                }
            }

            // Unified Stats Section
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = "Unified Listening Stats",
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    val formattedSyncTime =
                        remember(lastSyncAtMs) {
                            if (lastSyncAtMs <= 0L) {
                                "Not synced yet"
                            } else {
                                SimpleDateFormat("dd.MM HH:mm", Locale.getDefault()).format(Date(lastSyncAtMs))
                            }
                        }
                    Text(
                        text = "Events in database: $totalEvents",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    Text(
                        text = "Last sync: $formattedSyncTime",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    OutlinedButton(
                        onClick = { connectManager.syncStatsNow() },
                        enabled = isPaired && !isSyncingStats,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        if (isSyncingStats) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(16.dp),
                                strokeWidth = 2.dp,
                            )
                            Spacer(Modifier.width(8.dp))
                        } else {
                            Icon(
                                painter = painterResource(R.drawable.sync),
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(Modifier.width(8.dp))
                        }
                        Text("Sync stats now")
                    }
                }
            }
        }
    }
}
