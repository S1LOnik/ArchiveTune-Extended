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
import io.ktor.websocket.readText
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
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
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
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
import java.util.concurrent.TimeUnit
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
            private const val WELCOME_TIMEOUT_MS = 10_000L
            private const val STATE_THROTTLE_MS = 5_000L
            private const val SEEK_DEBOUNCE_MS = 120L
            private const val VOLUME_DEBOUNCE_MS = 80L
            private const val PERIODIC_STATS_SYNC_MS = 5 * 60 * 1_000L

            internal class ReconnectBackoffController(
                private val backoffScheduleMs: LongArray = RECONNECT_BACKOFF_MS,
            ) {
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

            internal fun usesDefaultNetwork(host: String?): Boolean =
                host != null && host.lowercase() !in setOf("127.0.0.1", "localhost", "::1", "[::1]")

            internal fun endpointFailureMessage(host: String, port: Int): String =
                if (usesDefaultNetwork(host)) {
                    "ПК недоступен. Проверьте адрес, общую подсеть Wi-Fi и входящий TCP-порт $port в брандмауэре ПК."
                } else {
                    "ПК недоступен по USB. Проверьте кабель, отладку по USB и переадресацию adb reverse для порта $port."
                }
        }

        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        private val pairingMutex = Mutex()
        private val json =
            Json {
                ignoreUnknownKeys = true
                encodeDefaults = true
            }

        private val httpClient =
            HttpClient(OkHttp) {
                engine {
                    config { pingInterval(PING_INTERVAL_MS, TimeUnit.MILLISECONDS) }
                }
                install(WebSockets)
                install(ContentNegotiation) {
                    json(json)
                }
            }

        private val _connectionStatus = MutableStateFlow(ConnectConnectionStatus.DISCONNECTED)
        val connectionStatus: StateFlow<ConnectConnectionStatus> = _connectionStatus.asStateFlow()

        private val _statusError = MutableStateFlow<String?>(null)
        val statusError: StateFlow<String?> = _statusError.asStateFlow()

        private val _peers = MutableStateFlow(ConnectPeerSnapshot())
        internal val peers: StateFlow<ConnectPeerSnapshot> = _peers.asStateFlow()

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
        private var connectionHost: String? = null
        private var connectionPort = CONNECT_DEFAULT_PORT
        private var defaultNetwork: Network? = null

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
                registerNetworkChangeObserver()
                pairingMutex.withLock {
                    val prefs = context.dataStore.data.first()
                    _serverName.value = prefs[ConnectServerNameKey]
                    _serverDeviceId.value = prefs[ConnectServerDeviceIdKey]
                    _lastSyncAtMs.value = prefs[ConnectStatsLastSyncAtKey] ?: 0L
                    val token = prefs[ConnectTokenKey]
                    val host = prefs[ConnectHostKey]
                    _isPaired.value = !token.isNullOrBlank() && !host.isNullOrBlank()
                    if (_isPaired.value && (prefs[ConnectEnabledKey] != false)) {
                        connectIfPaired()
                    }
                }
                _totalUnifiedEvents.value = database.getEventCountSync()
            }
        }

        private fun registerNetworkChangeObserver() {
            runCatching {
                val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return
                cm.registerDefaultNetworkCallback(
                    object : ConnectivityManager.NetworkCallback() {
                        override fun onAvailable(network: Network) = synchronized(this@ConnectManager) {
                            if (defaultNetwork == network) return@synchronized
                            defaultNetwork = network
                            if (connectionJob?.isActive == true && usesDefaultNetwork(connectionHost)) {
                                startConnection(preserveError = true)
                            }
                        }

                        override fun onLost(network: Network) = synchronized(this@ConnectManager) {
                            if (defaultNetwork != network) return@synchronized
                            defaultNetwork = null
                            if (connectionJob?.isActive == true && usesDefaultNetwork(connectionHost)) {
                                _statusError.value = connectionHost?.let { endpointFailureMessage(it, connectionPort) }
                                startConnection(preserveError = true)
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
            val id =
                context.dataStore.edit { prefs ->
                    if (prefs[ConnectLocalDeviceIdKey].isNullOrBlank()) {
                        prefs[ConnectLocalDeviceIdKey] = UUID.randomUUID().toString()
                    }
                }[ConnectLocalDeviceIdKey]!!
            localDeviceIdCache = id
            return id
        }

        fun isLocalDeviceActive(): Boolean {
            val active = _peers.value.activeDeviceId
            val local = localDeviceIdCache
            return active == null || (local != null && active == local)
        }

        fun getActiveRemoteState(): PlaybackState? {
            val peers = _peers.value
            val activeId = peers.activeDeviceId ?: return null
            if (activeId == localDeviceIdCache) return null
            return peers.states[activeId]
        }

        fun getDesktopDevice(): ConnectDeviceInfo? {
            val serverId = _serverDeviceId.value
            return _peers.value.devices.firstOrNull {
                it.isOnline && (it.deviceId == serverId || it.platform == "desktop")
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
        ): Result<PairResponse> {
            val cleanHost = host.trim()
            return try {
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
                    return Result.failure(IllegalStateException("Неверный PIN-код"))
                }
                if (!response.status.isSuccess()) {
                    return Result.failure(IllegalStateException("Ошибка сопряжения: HTTP ${response.status.value}"))
                }
                val pairResp = response.body<PairResponse>()
                pairingMutex.withLock {
                    withContext(NonCancellable) {
                        context.dataStore.edit { prefs ->
                            prefs[ConnectEnabledKey] = true
                            prefs[ConnectHostKey] = cleanHost
                            prefs[ConnectPortKey] = port
                            prefs[ConnectTokenKey] = pairResp.authToken
                            prefs[ConnectServerDeviceIdKey] = pairResp.serverDeviceId
                            prefs[ConnectServerNameKey] = pairResp.serverDeviceName
                        }
                        synchronized(this@ConnectManager) {
                            _serverDeviceId.value = pairResp.serverDeviceId
                            _serverName.value = pairResp.serverDeviceName
                            _isPaired.value = true
                            startConnection(clearPeers = true)
                        }
                    }
                }
                Result.success(pairResp)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                Result.failure(IllegalStateException(endpointFailureMessage(cleanHost, port)))
            }
        }

        fun unpairAndDisconnect() {
            scope.launch {
                val prefs = pairingMutex.withLock {
                    val previous = context.dataStore.data.first()
                    context.dataStore.edit { mutablePrefs ->
                        mutablePrefs.remove(ConnectTokenKey)
                        mutablePrefs.remove(ConnectHostKey)
                        mutablePrefs.remove(ConnectServerDeviceIdKey)
                        mutablePrefs.remove(ConnectServerNameKey)
                    }
                    synchronized(this@ConnectManager) {
                        disconnect()
                        _isPaired.value = false
                        _serverDeviceId.value = null
                        _serverName.value = null
                        _peers.value = ConnectPeerSnapshot()
                    }
                    previous
                }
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
            }
        }

        @Synchronized
        fun reconnectNow() {
            if (_isPaired.value) startConnection()
        }

        @Synchronized
        fun connectIfPaired() {
            if (_isPaired.value && connectionJob?.isActive != true) startConnection()
        }

        // All session changes take this monitor so an old socket cannot publish after a restart.
        private fun startConnection(preserveError: Boolean = false, clearPeers: Boolean = false) {
            connectionJob?.cancel()
            connectionHost = null
            _connectionStatus.value =
                if (preserveError) ConnectConnectionStatus.RECONNECTING else ConnectConnectionStatus.CONNECTING
            clearSession()
            if (clearPeers) _peers.value = ConnectPeerSnapshot()
            if (!preserveError) _statusError.value = null
            connectionJob =
                scope.launch(start = CoroutineStart.LAZY) {
                    val owner = coroutineContext.job
                    val backoffController = ReconnectBackoffController()
                    while (isActive) {
                        val prefs = context.dataStore.data.first()
                        val host = prefs[ConnectHostKey]
                        val port = prefs[ConnectPortKey] ?: CONNECT_DEFAULT_PORT
                        val token = prefs[ConnectTokenKey]
                        val enabled = prefs[ConnectEnabledKey] ?: true
                        synchronized(this@ConnectManager) {
                            if (connectionJob !== owner) return@launch
                            if (!enabled || host.isNullOrBlank() || token.isNullOrBlank()) {
                                _connectionStatus.value = ConnectConnectionStatus.DISCONNECTED
                                _statusError.value = null
                                return@launch
                            }
                            connectionHost = host
                            connectionPort = port
                        }

                        try {
                            runWebSocketSession(checkNotNull(host), port, checkNotNull(token), owner, backoffController)
                        } catch (cancelled: CancellationException) {
                            if (!isActive) throw cancelled
                        } catch (err: Exception) {
                            Log.w(TAG, "Connect session ended (${err.javaClass.simpleName})")
                        }

                        val backoff = synchronized(this@ConnectManager) {
                            if (connectionJob !== owner) return@launch
                            _connectionStatus.value = ConnectConnectionStatus.RECONNECTING
                            clearSession()
                            _statusError.value = endpointFailureMessage(checkNotNull(host), port)
                            backoffController.nextDelayMs()
                        }
                        delay(backoff)
                    }
                }
            connectionJob?.start()
        }

        @Synchronized
        fun disconnect() {
            connectionJob?.cancel()
            connectionJob = null
            connectionHost = null
            _connectionStatus.value = ConnectConnectionStatus.DISCONNECTED
            _statusError.value = null
            clearSession()
        }

        private fun clearSession() {
            activeSession = null
            seekDebounceJob?.cancel()
            volumeDebounceJob?.cancel()
            _peers.value = _peers.value.offline()
            _clockOffsetMs.value = 0L
            hasClockSample = false
        }

        private suspend fun runWebSocketSession(
            host: String,
            port: Int,
            token: String,
            owner: Job,
            backoffController: ReconnectBackoffController,
        ) {
            val localId = getOrCreateLocalDeviceId()
            httpClient.webSocket("ws://$host:$port/ws/connect?token=$token") {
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

                val welcome = withTimeoutOrNull(WELCOME_TIMEOUT_MS) {
                    var message: WsWelcomeMessage? = null
                    while (message == null) {
                        val frame = incoming.receiveCatching().getOrThrow()
                        if (frame is Frame.Text) {
                            val obj = json.decodeFromString<JsonObject>(frame.readText())
                            if (obj["type"]?.jsonPrimitive?.contentOrNull == "welcome") {
                                message = json.decodeFromJsonElement<WsWelcomeMessage>(obj)
                            }
                        }
                    }
                    message
                } ?: error("Connect welcome timed out")
                synchronized(this@ConnectManager) {
                    if (connectionJob !== owner) return@webSocket
                    activeSession = this
                    backoffController.reset()
                    updateFromWelcome(welcome)
                }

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
                            syncStatsInternal(host, port, token, localId)
                            delay(PERIODIC_STATS_SYNC_MS)
                        }
                    }

                try {
                    for (frame in incoming) {
                        if (frame is Frame.Text) {
                            synchronized(this@ConnectManager) {
                                if (connectionJob !== owner) return@webSocket
                                handleIncomingText(frame.readText(), host, port, token, localId)
                            }
                        }
                    }
                } finally {
                    pingJob.cancel()
                    periodicStatsJob.cancel()
                }
            }
        }

        private fun updateFromWelcome(msg: WsWelcomeMessage) {
            _peers.value = ConnectPeerSnapshot(states = msg.states).withDevices(msg.devices, msg.activeDeviceId)
            msg.devices.firstOrNull { it.platform == "desktop" }?.let { desktop ->
                _serverDeviceId.value = desktop.deviceId
                _serverName.value = desktop.deviceName
            }
            _statusError.value = null
            _connectionStatus.value = ConnectConnectionStatus.CONNECTED
        }

        private fun handleIncomingText(
            raw: String,
            host: String,
            port: Int,
            token: String,
            localId: String,
        ) {
            val obj =
                runCatching { json.decodeFromString<JsonObject>(raw) }.getOrNull() ?: return
            when (obj["type"]?.jsonPrimitive?.contentOrNull) {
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
                    _peers.value = _peers.value.withState(msg.state)
                }

                "devices_update" -> {
                    val msg = json.decodeFromJsonElement<WsDevicesUpdateMessage>(obj)
                    _peers.value = _peers.value.withDevices(msg.devices, msg.activeDeviceId)
                }

                "command" -> {
                    val msg = json.decodeFromJsonElement<WsCommandMessage>(obj)
                    if (msg.targetDeviceId == localId) {
                        playbackBridge?.onRemoteCommand(msg)
                    }
                }

                "pause_for_handoff" -> {
                    val msg = json.decodeFromJsonElement<WsPauseForHandoffMessage>(obj)
                    _peers.value = _peers.value.copy(activeDeviceId = msg.newActiveDeviceId)
                    playbackBridge?.onPauseForHandoff(msg)
                }

                "assume_playback" -> {
                    val msg = json.decodeFromJsonElement<WsAssumePlaybackMessage>(obj)
                    _peers.value = _peers.value.copy(activeDeviceId = localId)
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
                val peers = _peers.value
                val serverId = _serverDeviceId.value
                val targetId =
                    peers.activeDeviceId?.takeIf { activeId ->
                        activeId != localId && peers.devices.any { it.deviceId == activeId && it.isOnline }
                    }
                        ?: peers.devices.firstOrNull {
                            it.isOnline && it.deviceId != localId && (it.deviceId == serverId || it.platform == "desktop")
                        }?.deviceId
                        ?: serverId?.takeIf { peers.devices.isEmpty() }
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

        val localDeviceId: String?
            get() = localDeviceIdCache

        fun transferToDevice(targetDeviceId: String) {
            scope.launch {
                val session = activeSession ?: return@launch
                if (_connectionStatus.value != ConnectConnectionStatus.CONNECTED) return@launch
                val localId = getOrCreateLocalDeviceId()
                val snapshot =
                    if (isLocalDeviceActive()) {
                        playbackBridge?.getCurrentPlaybackState(isActive = true)
                    } else {
                        null
                    }
                val peers = _peers.value
                val request =
                    createPlaybackTransfer(
                        transferId = UUID.randomUUID().toString(),
                        localDeviceId = localId,
                        targetDeviceId = targetDeviceId,
                        activeDeviceId = peers.activeDeviceId,
                        devices = peers.devices,
                        localSnapshot = snapshot,
                    ) ?: return@launch
                runCatching { session.sendJson(request) }
            }
        }

        fun transferToPhone() {
            localDeviceId?.let(::transferToDevice)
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
                        Log.w(TAG, "Stats sync failed (${err.javaClass.simpleName})")
                    }
            } finally {
                _isSyncingStats.value = false
            }
        }

        private suspend inline fun <reified T> DefaultClientWebSocketSession.sendJson(payload: T) {
            send(Frame.Text(json.encodeToString(payload)))
        }
    }
