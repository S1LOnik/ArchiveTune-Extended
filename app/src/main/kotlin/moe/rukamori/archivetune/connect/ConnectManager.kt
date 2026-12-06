/*
 * ArchiveTune (2026)
 * © Rukamori — github.com/rukamori
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package moe.rukamori.archivetune.connect

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.os.Build
import android.provider.Settings
import android.util.Log
import androidx.datastore.preferences.core.edit
import dagger.hilt.android.qualifiers.ApplicationContext
import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.plugins.websocket.DefaultClientWebSocketSession
import io.ktor.client.plugins.websocket.WebSockets
import io.ktor.client.plugins.websocket.webSocket
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.http.isSuccess
import io.ktor.serialization.kotlinx.json.json
import io.ktor.websocket.Frame
import io.ktor.websocket.close
import io.ktor.websocket.readText
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.jsonPrimitive
import moe.rukamori.archivetune.constants.ConnectEnabledKey
import moe.rukamori.archivetune.constants.ConnectHostKey
import moe.rukamori.archivetune.constants.ConnectLocalDeviceIdKey
import moe.rukamori.archivetune.constants.ConnectPortKey
import moe.rukamori.archivetune.constants.ConnectServerDeviceIdKey
import moe.rukamori.archivetune.constants.ConnectServerNameKey
import moe.rukamori.archivetune.constants.ConnectStatsLastSyncAtKey
import moe.rukamori.archivetune.constants.ConnectTokenKey
import moe.rukamori.archivetune.db.MusicDatabase
import moe.rukamori.archivetune.utils.dataStore
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.roundToLong

interface ConnectPlaybackBridge {
    fun getCurrentPlaybackState(isActive: Boolean): PlaybackState

    fun onRemoteCommand(cmd: WsCommandMessage)

    fun onPauseForHandoff(msg: WsPauseForHandoffMessage)

    fun onAssumePlayback(msg: WsAssumePlaybackMessage)
}

@Singleton
class ConnectManager
    @Inject
    constructor(
        @ApplicationContext private val context: Context,
        private val database: MusicDatabase,
        private val statsSyncManager: ConnectStatsSyncManager,
    ) {
        companion object {
            private const val TAG = "ConnectManager"
            private val RECONNECT_BACKOFF_MS = longArrayOf(1_000L, 2_000L, 5_000L, 10_000L, 30_000L)
            private const val PING_INTERVAL_MS = 15_000L
            private const val STATE_THROTTLE_MS = 5_000L
            private const val SEEK_DEBOUNCE_MS = 120L
            private const val VOLUME_DEBOUNCE_MS = 80L
            private const val PERIODIC_STATS_SYNC_MS = 5 * 60 * 1_000L

            internal class ReconnectBackoffController(
                private val backoffScheduleMs: LongArray = RECONNECT_BACKOFF_MS,
            ) {
                @Volatile
                var attempt: Int = 0
                    private set

                fun nextDelayMs(): Long {
                    val delayMs = backoffScheduleMs[attempt.coerceIn(0, backoffScheduleMs.lastIndex)]
                    attempt++
                    return delayMs
                }

                fun reset() {
                    attempt = 0
                }
            }
        }

        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        private val json =
            Json {
                ignoreUnknownKeys = true
                encodeDefaults = true
            }

        private val httpClient =
            HttpClient(OkHttp) {
                install(WebSockets)
                install(ContentNegotiation) {
                    json(json)
                }
            }

        private val _connectionStatus = MutableStateFlow(ConnectConnectionStatus.DISCONNECTED)
        val connectionStatus: StateFlow<ConnectConnectionStatus> = _connectionStatus.asStateFlow()

        private val _statusError = MutableStateFlow<String?>(null)
        val statusError: StateFlow<String?> = _statusError.asStateFlow()

        private val _devices = MutableStateFlow<List<ConnectDeviceInfo>>(emptyList())
        val devices: StateFlow<List<ConnectDeviceInfo>> = _devices.asStateFlow()

        private val _activeDeviceId = MutableStateFlow<String?>(null)
        val activeDeviceId: StateFlow<String?> = _activeDeviceId.asStateFlow()

        private val _remoteStates = MutableStateFlow<Map<String, PlaybackState>>(emptyMap())
        val remoteStates: StateFlow<Map<String, PlaybackState>> = _remoteStates.asStateFlow()

        private val _clockOffsetMs = MutableStateFlow(0L)
        val clockOffsetMs: StateFlow<Long> = _clockOffsetMs.asStateFlow()

        private val _serverName = MutableStateFlow<String?>(null)
        val serverName: StateFlow<String?> = _serverName.asStateFlow()

        private val _serverDeviceId = MutableStateFlow<String?>(null)
        val serverDeviceId: StateFlow<String?> = _serverDeviceId.asStateFlow()

        private val _isPaired = MutableStateFlow(false)
        val isPaired: StateFlow<Boolean> = _isPaired.asStateFlow()

        private val _totalUnifiedEvents = MutableStateFlow(0)
        val totalUnifiedEvents: StateFlow<Int> = _totalUnifiedEvents.asStateFlow()

        private val _lastSyncAtMs = MutableStateFlow(0L)
        val lastSyncAtMs: StateFlow<Long> = _lastSyncAtMs.asStateFlow()

        private val _isSyncingStats = MutableStateFlow(false)
        val isSyncingStats: StateFlow<Boolean> = _isSyncingStats.asStateFlow()

        private val _errorMessages = MutableSharedFlow<String>(extraBufferCapacity = 8)
        val errorMessages: SharedFlow<String> = _errorMessages.asSharedFlow()

        @Volatile
        private var localDeviceIdCache: String? = null

        @Volatile
        private var playbackBridge: ConnectPlaybackBridge? = null

        @Volatile
        private var activeSession: DefaultClientWebSocketSession? = null

        private var connectionJob: Job? = null
        private var delayedStatsJob: Job? = null
        private var seekDebounceJob: Job? = null
        private var volumeDebounceJob: Job? = null
        private var lastStateSentAtMs: Long = 0L
        private var hasClockSample = false
        private val backoffController = ReconnectBackoffController()
        @Volatile
        private var lastNetworkId: String? = null

        val localDeviceName: String by lazy {
            runCatching {
                Settings.Global.getString(context.contentResolver, "device_name")
            }.getOrNull()?.takeIf { it.isNotBlank() }
                ?: Build.MODEL?.takeIf { it.isNotBlank() }
                ?: "Android"
        }

        init {
            scope.launch {
                runCatching { getOrCreateLocalDeviceId() }
                val prefs = context.dataStore.data.first()
                _serverName.value = prefs[ConnectServerNameKey]
                _serverDeviceId.value = prefs[ConnectServerDeviceIdKey]
                _lastSyncAtMs.value = prefs[ConnectStatsLastSyncAtKey] ?: 0L
                _totalUnifiedEvents.value = database.getEventCountSync()
                val token = prefs[ConnectTokenKey]
                val host = prefs[ConnectHostKey]
                _isPaired.value = !token.isNullOrBlank() && !host.isNullOrBlank()
                registerNetworkChangeObserver()
                if (_isPaired.value && (prefs[ConnectEnabledKey] != false)) {
                    connectIfPaired()
                }
            }
        }

        private fun registerNetworkChangeObserver() {
            runCatching {
                val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return
                cm.registerDefaultNetworkCallback(
                    object : ConnectivityManager.NetworkCallback() {
                        override fun onAvailable(network: Network) {
                            val networkKey = network.toString()
                            val prev = lastNetworkId
                            lastNetworkId = networkKey
                            if (prev != null && prev != networkKey && _isPaired.value) {
                                // Reset backoff and reconnect across LAN / Tailscale switches immediately.
                                reconnectNow(forceRestart = _connectionStatus.value != ConnectConnectionStatus.CONNECTED)
                            }
                        }

                        override fun onLost(network: Network) {
                            if (_isPaired.value && _connectionStatus.value == ConnectConnectionStatus.CONNECTED) {
                                reconnectNow(forceRestart = true)
                            }
                        }
                    },
                )
            }
        }

        fun setPlaybackBridge(bridge: ConnectPlaybackBridge?) {
            playbackBridge = bridge
            if (bridge != null && activeSession != null) {
                publishLocalState(bridge.getCurrentPlaybackState(isLocalDeviceActive()), immediate = true)
            }
        }

        suspend fun getOrCreateLocalDeviceId(): String {
            localDeviceIdCache?.let { return it }
            val prefs = context.dataStore.data.first()
            val existing = prefs[ConnectLocalDeviceIdKey]
            if (!existing.isNullOrBlank()) {
                localDeviceIdCache = existing
                return existing
            }
            val generated = UUID.randomUUID().toString()
            context.dataStore.edit { it[ConnectLocalDeviceIdKey] = generated }
            localDeviceIdCache = generated
            return generated
        }

        fun isLocalDeviceActive(): Boolean {
            val active = _activeDeviceId.value
            val local = localDeviceIdCache
            return active == null || (local != null && active == local)
        }

        fun getActiveRemoteState(): PlaybackState? {
            val activeId = _activeDeviceId.value ?: return null
            if (activeId == localDeviceIdCache) return null
            return _remoteStates.value[activeId]
        }

        fun getDesktopDevice(): ConnectDeviceInfo? {
            val serverId = _serverDeviceId.value
            return _devices.value.firstOrNull {
                (serverId != null && it.deviceId == serverId) || it.platform == "desktop"
            }
        }

        suspend fun fetchServerInfo(
            host: String,
            port: Int,
        ): Result<ConnectInfoResponse> =
            runCatching {
                val response = httpClient.get("http://$host:$port/api/connect/info")
                if (!response.status.isSuccess()) {
                    error("HTTP ${response.status.value}")
                }
                response.body<ConnectInfoResponse>()
            }

        suspend fun pairAndConnect(
            host: String,
            port: Int,
            pin: String?,
        ): Result<PairResponse> =
            runCatching {
                val cleanHost = host.trim()
                val deviceId = getOrCreateLocalDeviceId()
                val response =
                    httpClient.post("http://$cleanHost:$port/api/connect/pair") {
                        contentType(ContentType.Application.Json)
                        setBody(
                            PairRequest(
                                pin = pin?.trim()?.takeIf { it.isNotEmpty() },
                                deviceId = deviceId,
                                deviceName = localDeviceName,
                                platform = "android",
                            ),
                        )
                    }
                if (response.status == HttpStatusCode.Unauthorized) {
                    error("Неверный PIN-код")
                }
                if (!response.status.isSuccess()) {
                    error("Ошибка сопряжения: HTTP ${response.status.value}")
                }
                val pairResp = response.body<PairResponse>()
                context.dataStore.edit { prefs ->
                    prefs[ConnectEnabledKey] = true
                    prefs[ConnectHostKey] = cleanHost
                    prefs[ConnectPortKey] = port
                    prefs[ConnectTokenKey] = pairResp.authToken
                    prefs[ConnectServerDeviceIdKey] = pairResp.serverDeviceId
                    prefs[ConnectServerNameKey] = pairResp.serverDeviceName
                }
                _serverDeviceId.value = pairResp.serverDeviceId
                _serverName.value = pairResp.serverDeviceName
                _isPaired.value = true
                reconnectNow(forceRestart = true)
                pairResp
            }

        fun unpairAndDisconnect() {
            scope.launch {
                val prefs = context.dataStore.data.first()
                val host = prefs[ConnectHostKey]
                val port = prefs[ConnectPortKey] ?: CONNECT_DEFAULT_PORT
                val token = prefs[ConnectTokenKey]
                if (!host.isNullOrBlank() && !token.isNullOrBlank()) {
                    runCatching {
                        httpClient.post("http://$host:$port/api/connect/unpair") {
                            header(HttpHeaders.Authorization, "Bearer $token")
                        }
                    }
                }
                disconnect()
                context.dataStore.edit { mutablePrefs ->
                    mutablePrefs.remove(ConnectTokenKey)
                    mutablePrefs.remove(ConnectHostKey)
                    mutablePrefs.remove(ConnectServerDeviceIdKey)
                    mutablePrefs.remove(ConnectServerNameKey)
                }
                _isPaired.value = false
                _serverDeviceId.value = null
                _serverName.value = null
                _devices.value = emptyList()
                _remoteStates.value = emptyMap()
                _activeDeviceId.value = null
            }
        }

        fun reconnectNow(forceRestart: Boolean = false) {
            backoffController.reset()
            if (forceRestart || connectionJob?.isActive != true) {
                connectionJob?.cancel()
                connectionJob = null
                val staleSession = activeSession
                activeSession = null
                if (staleSession != null) {
                    scope.launch {
                        runCatching { staleSession.close() }
                    }
                }
                connectIfPaired()
            }
        }

        fun connectIfPaired() {
            if (connectionJob?.isActive == true) return
            backoffController.reset()
            connectionJob =
                scope.launch {
                    while (isActive) {
                        val prefs = context.dataStore.data.first()
                        val host = prefs[ConnectHostKey]
                        val port = prefs[ConnectPortKey] ?: CONNECT_DEFAULT_PORT
                        val token = prefs[ConnectTokenKey]
                        val enabled = prefs[ConnectEnabledKey] ?: true
                        if (!enabled || host.isNullOrBlank() || token.isNullOrBlank()) {
                            _connectionStatus.value = ConnectConnectionStatus.DISCONNECTED
                            break
                        }

                        _connectionStatus.value =
                            if (backoffController.attempt == 0) {
                                ConnectConnectionStatus.CONNECTING
                            } else {
                                ConnectConnectionStatus.RECONNECTING
                            }
                        _statusError.value = null

                        val result = runCatching { runWebSocketSession(host, port, token) }
                        if (!isActive) break

                        val err = result.exceptionOrNull()
                        if (err != null) {
                            Log.w(TAG, "WebSocket disconnected", err)
                            _statusError.value = err.message
                        }

                        val backoff = backoffController.nextDelayMs()
                        _connectionStatus.value = ConnectConnectionStatus.RECONNECTING
                        delay(backoff)
                    }
                }
        }

        fun disconnect() {
            connectionJob?.cancel()
            connectionJob = null
            scope.launch {
                runCatching { activeSession?.close() }
                activeSession = null
            }
            _connectionStatus.value = ConnectConnectionStatus.DISCONNECTED
        }

        private suspend fun runWebSocketSession(
            host: String,
            port: Int,
            token: String,
        ) {
            val localId = getOrCreateLocalDeviceId()
            httpClient.webSocket("ws://$host:$port/ws/connect?token=$token") {
                activeSession = this
                hasClockSample = false
                try {
                    val initialState =
                        playbackBridge?.getCurrentPlaybackState(isLocalDeviceActive())
                            ?: PlaybackState(
                                deviceId = localId,
                                deviceName = localDeviceName,
                                platform = "android",
                                isActive = false,
                                updatedAtMs = System.currentTimeMillis(),
                            )

                    sendJson(
                        WsHelloMessage(
                            deviceId = localId,
                            deviceName = localDeviceName,
                            platform = "android",
                            state = initialState,
                        ),
                    )

                    val pingJob =
                        launch {
                            while (isActive) {
                                delay(PING_INTERVAL_MS)
                                sendJson(WsPingMessage(clientSentAtMs = System.currentTimeMillis()))
                            }
                        }

                    val periodicStatsJob =
                        launch {
                            while (isActive) {
                                delay(PERIODIC_STATS_SYNC_MS)
                                syncStatsInternal(host, port, token, localId)
                            }
                        }

                    try {
                        for (frame in incoming) {
                            if (frame is Frame.Text) {
                                handleIncomingText(frame.readText(), host, port, token, localId)
                            }
                        }
                    } finally {
                        pingJob.cancel()
                        periodicStatsJob.cancel()
                    }
                } finally {
                    if (activeSession === this) {
                        activeSession = null
                    }
                }
            }
        }

        private suspend fun handleIncomingText(
            raw: String,
            host: String,
            port: Int,
            token: String,
            localId: String,
        ) {
            val obj =
                runCatching { json.decodeFromString<JsonObject>(raw) }.getOrNull() ?: return
            when (obj["type"]?.jsonPrimitive?.contentOrNull) {
                "welcome" -> {
                    backoffController.reset()
                    val msg = json.decodeFromJsonElement<WsWelcomeMessage>(obj)
                    _connectionStatus.value = ConnectConnectionStatus.CONNECTED
                    _statusError.value = null
                    _activeDeviceId.value = msg.activeDeviceId
                    _devices.value = msg.devices
                    _remoteStates.value = msg.states
                    val desktop = msg.devices.firstOrNull { it.platform == "desktop" }
                    if (desktop != null) {
                        _serverDeviceId.value = desktop.deviceId
                        _serverName.value = desktop.deviceName
                    }
                    scope.launch {
                        syncStatsInternal(host, port, token, localId)
                    }
                }

                "pong" -> {
                    val msg = json.decodeFromJsonElement<WsPongMessage>(obj)
                    val nowMs = System.currentTimeMillis()
                    val rttMs = (nowMs - msg.clientSentAtMs).coerceAtLeast(0L)
                    val estimatedServerNow = msg.serverTimeMs + rttMs / 2L
                    val sampleOffset = estimatedServerNow - nowMs
                    _clockOffsetMs.value =
                        if (!hasClockSample) {
                            hasClockSample = true
                            sampleOffset
                        } else {
                            ((0.75 * _clockOffsetMs.value) + (0.25 * sampleOffset)).roundToLong()
                        }
                }

                "state_update" -> {
                    val msg = json.decodeFromJsonElement<WsStateUpdateMessage>(obj)
                    val updated = _remoteStates.value.toMutableMap()
                    updated[msg.state.deviceId] = msg.state
                    _remoteStates.value = updated
                    if (msg.state.isActive) {
                        _activeDeviceId.value = msg.state.deviceId
                    }
                }

                "devices_update" -> {
                    val msg = json.decodeFromJsonElement<WsDevicesUpdateMessage>(obj)
                    _activeDeviceId.value = msg.activeDeviceId
                    _devices.value = msg.devices
                }

                "command" -> {
                    val msg = json.decodeFromJsonElement<WsCommandMessage>(obj)
                    if (msg.targetDeviceId == localId) {
                        playbackBridge?.onRemoteCommand(msg)
                    }
                }

                "pause_for_handoff" -> {
                    val msg = json.decodeFromJsonElement<WsPauseForHandoffMessage>(obj)
                    _activeDeviceId.value = msg.newActiveDeviceId
                    playbackBridge?.onPauseForHandoff(msg)
                }

                "assume_playback" -> {
                    val msg = json.decodeFromJsonElement<WsAssumePlaybackMessage>(obj)
                    _activeDeviceId.value = localId
                    playbackBridge?.onAssumePlayback(msg)
                }

                "stats_sync_hint" -> {
                    scope.launch {
                        syncStatsInternal(host, port, token, localId)
                    }
                }

                "error" -> {
                    val msg = json.decodeFromJsonElement<WsErrorMessage>(obj)
                    _errorMessages.tryEmit(msg.message)
                }
            }
        }

        fun publishLocalState(
            state: PlaybackState,
            immediate: Boolean = false,
        ) {
            val session = activeSession ?: return
            val now = System.currentTimeMillis()
            if (!immediate && (now - lastStateSentAtMs) < STATE_THROTTLE_MS) return
            lastStateSentAtMs = now
            scope.launch {
                runCatching {
                    session.sendJson(WsStateUpdateMessage(state = state))
                }
            }
        }

        fun sendCommand(
            action: String,
            value: JsonPrimitive? = null,
            track: ConnectTrack? = null,
        ) {
            scope.launch {
                val session = activeSession ?: return@launch
                val localId = getOrCreateLocalDeviceId()
                val targetId =
                    _activeDeviceId.value?.takeIf { it != localId }
                        ?: getDesktopDevice()?.deviceId
                        ?: _serverDeviceId.value
                        ?: return@launch

                runCatching {
                    session.sendJson(
                        WsCommandMessage(
                            commandId = UUID.randomUUID().toString(),
                            fromDeviceId = localId,
                            targetDeviceId = targetId,
                            action = action,
                            value = value,
                            track = track,
                        ),
                    )
                }
            }
        }

        fun sendDebouncedSeek(
            positionMs: Long,
            immediate: Boolean = false,
        ) {
            seekDebounceJob?.cancel()
            val clamped = positionMs.coerceAtLeast(0L)
            if (immediate) {
                sendCommand("seek", JsonPrimitive(clamped))
                return
            }
            seekDebounceJob =
                scope.launch {
                    delay(SEEK_DEBOUNCE_MS)
                    sendCommand("seek", JsonPrimitive(clamped))
                }
        }

        fun sendDebouncedVolume(
            volume: Float,
            immediate: Boolean = false,
        ) {
            volumeDebounceJob?.cancel()
            val clamped = volume.coerceIn(0f, 1f)
            if (immediate) {
                sendCommand("set_volume", JsonPrimitive(clamped))
                return
            }
            volumeDebounceJob =
                scope.launch {
                    delay(VOLUME_DEBOUNCE_MS)
                    sendCommand("set_volume", JsonPrimitive(clamped))
                }
        }

        fun transferToDesktop() {
            val isLocalActive = isLocalDeviceActive()
            val snapshot =
                if (isLocalActive) {
                    playbackBridge?.getCurrentPlaybackState(isActive = true)
                } else {
                    null
                }
            scope.launch {
                val session = activeSession ?: return@launch
                val localId = getOrCreateLocalDeviceId()
                val targetId = getDesktopDevice()?.deviceId ?: _serverDeviceId.value ?: return@launch
                val playImmediately = snapshot?.isPlaying ?: true
                if (isLocalActive && snapshot != null) {
                    playbackBridge?.onPauseForHandoff(
                        WsPauseForHandoffMessage(
                            transferId = "local-pre-handoff",
                            newActiveDeviceId = targetId,
                        ),
                    )
                }
                runCatching {
                    session.sendJson(
                        WsTransferRequestMessage(
                            transferId = UUID.randomUUID().toString(),
                            fromDeviceId = localId,
                            targetDeviceId = targetId,
                            snapshot = snapshot,
                            playImmediately = playImmediately,
                        ),
                    )
                }
            }
        }

        fun transferToPhone() {
            scope.launch {
                val session = activeSession ?: return@launch
                val localId = getOrCreateLocalDeviceId()
                runCatching {
                    session.sendJson(
                        WsTransferRequestMessage(
                            transferId = UUID.randomUUID().toString(),
                            fromDeviceId = localId,
                            targetDeviceId = localId,
                            snapshot = null,
                            playImmediately = true,
                        ),
                    )
                }
            }
        }

        fun onLocalPlaybackEventFinalized() {
            if (_connectionStatus.value != ConnectConnectionStatus.CONNECTED) return
            delayedStatsJob?.cancel()
            delayedStatsJob =
                scope.launch {
                    delay(5_000L)
                    syncStatsNow()
                }
        }

        fun syncStatsNow() {
            scope.launch {
                val prefs = context.dataStore.data.first()
                val host = prefs[ConnectHostKey] ?: return@launch
                val port = prefs[ConnectPortKey] ?: CONNECT_DEFAULT_PORT
                val token = prefs[ConnectTokenKey] ?: return@launch
                val localId = getOrCreateLocalDeviceId()
                syncStatsInternal(host, port, token, localId)
            }
        }

        private suspend fun syncStatsInternal(
            host: String,
            port: Int,
            token: String,
            localId: String,
        ) {
            if (_isSyncingStats.value) return
            _isSyncingStats.value = true
            try {
                statsSyncManager
                    .syncWithServer(
                        host = host,
                        port = port,
                        authToken = token,
                        localDeviceId = localId,
                        httpClient = httpClient,
                    ).onSuccess { total ->
                        _totalUnifiedEvents.value = total
                        _lastSyncAtMs.value = System.currentTimeMillis()
                    }.onFailure { err ->
                        Log.w(TAG, "Stats sync failed", err)
                    }
            } finally {
                _isSyncingStats.value = false
            }
        }

        private suspend inline fun <reified T> DefaultClientWebSocketSession.sendJson(payload: T) {
            send(Frame.Text(json.encodeToString(payload)))
        }
    }
