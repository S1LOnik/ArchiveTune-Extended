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
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.os.Build
import android.provider.Settings
import android.util.Log
import androidx.datastore.preferences.core.edit
import dagger.hilt.android.qualifiers.ApplicationContext
import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.plugins.HttpRequestTimeoutException
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.plugins.websocket.DefaultClientWebSocketSession
import io.ktor.client.plugins.websocket.WebSocketException
import io.ktor.client.plugins.websocket.WebSockets
import io.ktor.client.plugins.websocket.webSocket
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.readBytes
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.http.isSuccess
import io.ktor.serialization.kotlinx.json.json
import io.ktor.websocket.Frame
import io.ktor.websocket.readText
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import moe.rukamori.archivetune.utils.isLocalMediaId
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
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
import moe.rukamori.archivetune.constants.ConnectLiveSyncKey
import moe.rukamori.archivetune.constants.ConnectLocalDeviceIdKey
import moe.rukamori.archivetune.constants.ConnectPortKey
import moe.rukamori.archivetune.constants.ConnectServerDeviceIdKey
import moe.rukamori.archivetune.constants.ConnectServerNameKey
import moe.rukamori.archivetune.constants.ConnectStatsLastSyncAtKey
import moe.rukamori.archivetune.constants.ConnectTokenKey
import moe.rukamori.archivetune.constants.ShowConnectInPlayerKey
import moe.rukamori.archivetune.db.MusicDatabase
import moe.rukamori.archivetune.utils.dataStore
import java.net.ConnectException
import java.net.NoRouteToHostException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.net.UnknownServiceException
import java.util.UUID
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import javax.inject.Inject
import javax.inject.Singleton

interface ConnectPlaybackBridge {
    fun getCurrentPlaybackState(isActive: Boolean): PlaybackState

    fun onRemoteCommand(cmd: WsCommandMessage)

    fun onHandoff(message: WsHandoffMessage) {}
    fun onHandoffDisconnect() {}
    fun onHandoffRejected(id: String) {}
    fun onTripPack(pack: moe.rukamori.archivetune.playback.TripPack) {}
    fun onPauseForHandoff(msg: WsPauseForHandoffMessage)

    fun onAssumePlayback(msg: WsAssumePlaybackMessage)

    fun onScheduledHandoff(msg: WsScheduledHandoffMessage) {}

    fun onLivePlayback(
        patch: LivePlaybackPatch,
        apply: (LivePlaybackPatch, () -> PlaybackState?) -> Unit,
    ) {}
}

private class ConnectResponseException(message: String) : IllegalStateException(message)

@Singleton
class ConnectManager
    @Inject
    constructor(
        @ApplicationContext private val context: Context,
        private val database: MusicDatabase,
        private val statsSyncManager: ConnectStatsSyncManager,
        val prefetchManager: ConnectPrefetchManager,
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
                    "The PC is unreachable. Check its address, the Wi-Fi subnet, and inbound TCP port $port in the PC firewall."
                } else {
                    "The PC is unreachable over USB. Check the cable, USB debugging, and adb reverse for port $port."
                }

            internal fun connectFailureMessage(host: String, port: Int, error: Exception): String {
                val causes = generateSequence<Throwable>(error) { it.cause }.toList()
                return when {
                    causes.any { it.message?.contains("cleartext", ignoreCase = true) == true } ->
                        "App policy blocks the unencrypted connection to the PC (HTTP/WS, CLEARTEXT)."
                    causes.any { it is UnknownServiceException } ->
                        "The network client does not support Connect (UnknownServiceException)."
                    error is ConnectResponseException -> error.message.orEmpty()
                    causes.any { it is UnknownHostException } ->
                        "Could not resolve the PC address. Check the host name."
                    causes.any { it is SocketTimeoutException || it is HttpRequestTimeoutException } ->
                        "The PC did not respond on port $port in time."
                    causes.any { it is ConnectException || it is NoRouteToHostException } ->
                        endpointFailureMessage(host, port)
                    causes.any { it is WebSocketException } ->
                        "Could not open the Connect WebSocket. Check the ArchiveTune version on the PC."
                    else -> "Unexpected Connect error (${causes.last().javaClass.simpleName})."
                }
            }
        }

        private fun reportConnectFailure(operation: String, host: String, port: Int, error: Exception): String {
            val message = connectFailureMessage(host, port, error)
            // Exception messages can contain response bodies or the WebSocket URL with its token.
            val types = generateSequence<Throwable>(error) { it.cause }.joinToString(" -> ") { it.javaClass.simpleName }
            Log.w(TAG, "$operation at $host:$port failed ($types): $message")
            return message
        }

        private fun checkLocalNetworkPermission(host: String) {
            if (context.missingConnectLocalNetworkPermission(host) != null) {
                throw ConnectResponseException(CONNECT_LOCAL_NETWORK_PERMISSION_MESSAGE)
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

        private val _localIsPlaying = MutableStateFlow(false)

        val remoteVolumeController = ConnectRemoteVolumeController()
        val remoteVolumeHudState: StateFlow<ConnectRemoteVolumeController.RemoteVolumeHudState?> =
            remoteVolumeController.hudState

        @Volatile
        private var localDeviceIdCache: String? = null

        @Volatile
        private var playbackBridge: ConnectPlaybackBridge? = null

        @Volatile
        private var activeSession: DefaultClientWebSocketSession? = null
        private var liveSync: ConnectLiveSync? = null
        private var liveSyncSender: Channel<Unit>? = null
        private var requestedLiveSync: Boolean? = null
        private var lastLivePatch = LivePlaybackPatch()
        private val _liveSyncActive = MutableStateFlow(false)
        val liveSyncActive: StateFlow<Boolean> = _liveSyncActive.asStateFlow()
        private val _remoteLyrics = MutableStateFlow<LiveLyricsTiming?>(null)
        val remoteLyrics: StateFlow<LiveLyricsTiming?> = _remoteLyrics.asStateFlow()

        private var connectionJob: Job? = null
        private var delayedStatsJob: Job? = null
        private var seekDebounceJob: Job? = null
        private var volumeDebounceJob: Job? = null
        private var lastStateSentAtMs: Long = 0L
        private val networkWakeupChannel = Channel<Unit>(Channel.CONFLATED)
        private val clockSync = NtpClockSync()
        @Volatile private var transactional = false

        fun replyHandoff(message: WsHandoffMessage) {
            val session = activeSession ?: return
            if (transactional) scope.launch { runCatching { session.sendJson(message) } }
        }

        private val localCapabilities =
            ConnectCapabilities(
                audioHandoff = true,
                cacheTransfer = true,
                spake2Pairing = true,
                scheduledHandoff = true,
                transactionalHandoff = true,
            )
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
            Log.i(
                TAG,
                "Rust Connect core loaded=${ConnectCoreBridge.isNativeLoaded} version=${ConnectCoreBridge.coreVersion()}",
            )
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
            scope.launch {
                context.dataStore.data.map { it[ConnectLiveSyncKey] == true }.distinctUntilChanged().collect { enabled ->
                    synchronized(this@ConnectManager) {
                        if (connectionJob?.isActive == true && requestedLiveSync?.let { it != enabled } == true) {
                            startConnection()
                        }
                    }
                }
            }
            scope.launch {
                val showConnectFlow =
                    context.dataStore.data
                        .map { prefs -> prefs[ShowConnectInPlayerKey] ?: true }
                        .distinctUntilChanged()
                combine(
                    _peers,
                    _connectionStatus,
                    _localIsPlaying,
                    showConnectFlow,
                ) { peerSnapshot, status, localPlaying, showInPlayer ->
                    val localId = localDeviceIdCache
                    val activeId = peerSnapshot.activeDeviceId
                    val activePeer =
                        if (activeId != null && activeId != localId) {
                            peerSnapshot.states[activeId]
                        } else {
                            null
                        }
                    Triple(activePeer, status, localPlaying to showInPlayer)
                }.collect { (activePeer, status, flags) ->
                    val (localPlaying, showInPlayer) = flags
                    activePeer?.volume?.let { remoteVolumeController.onRemoteVolumeObserved(it) }
                    val localNetworkOk = hasLanTransport() || !usesDefaultNetwork(connectionHost)
                    prefetchManager.onStateChanged(
                        activePeer = if (localNetworkOk) activePeer else null,
                        connectionStatus = status,
                        localIsPlaying = localPlaying,
                        showConnectInPlayer = showInPlayer,
                    )
                }
            }
        }

        private fun hasLanTransport(): Boolean {
            val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return true
            return cm.allNetworks.any { net ->
                val caps = cm.getNetworkCapabilities(net) ?: return@any false
                caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
                    caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)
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
                            networkWakeupChannel.trySend(Unit)
                            if (connectionJob?.isActive == true && usesDefaultNetwork(connectionHost)) {
                                startConnection(preserveError = true)
                            } else if (_isPaired.value && connectionJob?.isActive != true) {
                                scope.launch {
                                    if (context.dataStore.data.first()[ConnectEnabledKey] != false) {
                                        connectIfPaired()
                                    }
                                }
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
                val lanRequest =
                    NetworkRequest.Builder()
                        .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
                        .addTransportType(NetworkCapabilities.TRANSPORT_ETHERNET)
                        .build()
                cm.registerNetworkCallback(
                    lanRequest,
                    object : ConnectivityManager.NetworkCallback() {
                        override fun onAvailable(network: Network) = synchronized(this@ConnectManager) {
                            networkWakeupChannel.trySend(Unit)
                            if (_isPaired.value && connectionJob?.isActive != true) {
                                scope.launch {
                                    if (context.dataStore.data.first()[ConnectEnabledKey] != false) {
                                        connectIfPaired()
                                    }
                                }
                            }
                        }

                        override fun onLost(network: Network) {
                            synchronized(this@ConnectManager) {
                                networkWakeupChannel.trySend(Unit)
                            }
                        }
                    },
                )
            }
        }

        fun setPlaybackBridge(bridge: ConnectPlaybackBridge?) {
            synchronized(this) {
                playbackBridge = bridge
                liveSync?.let { dispatchLivePlayback(it, lastLivePatch) }
            }
            if (bridge != null && activeSession != null) {
                publishLocalState(
                    bridge.getCurrentPlaybackState(isLocalDeviceActive()),
                    immediate = true,
                    observeLive = false,
                )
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
            try {
                checkLocalNetworkPermission(host)
                val response = httpClient.get("http://$host:$port/api/connect/info")
                if (!response.status.isSuccess()) {
                    throw ConnectResponseException("Connect check failed with HTTP ${response.status.value}")
                }
                Result.success(response.body<ConnectInfoResponse>())
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                Result.failure(IllegalStateException(reportConnectFailure("HTTP discovery", host, port, error), error))
            }

        internal suspend fun raceBestEndpoint(
            candidates: List<ConnectEndpoint>,
            staggerMs: Long = 150L,
            probe: suspend (ConnectEndpoint) -> Boolean,
        ): ConnectEndpoint? {
            val ranked = rankConnectEndpoints(candidates)
            if (ranked.isEmpty()) return null
            if (ranked.size == 1) {
                return if (runCatching { probe(ranked[0]) }.getOrDefault(false)) ranked[0] else null
            }
            return coroutineScope {
                val winner = CompletableDeferred<ConnectEndpoint?>()
                val remaining = AtomicInteger(ranked.size)
                val jobs =
                    ranked.mapIndexed { index, endpoint ->
                        launch {
                            if (index > 0 && staggerMs > 0L) {
                                delay(index * staggerMs)
                            }
                            if (winner.isCompleted) return@launch
                            val ok = runCatching { probe(endpoint) }.getOrDefault(false)
                            if (ok) {
                                winner.complete(endpoint)
                            } else if (remaining.decrementAndGet() == 0) {
                                winner.complete(null)
                            }
                        }
                    }
                try {
                    winner.await()
                } finally {
                    jobs.forEach { it.cancel() }
                }
            }
        }

        suspend fun fetchServerInfoAuto(
            candidates: List<ConnectEndpoint>,
        ): Result<Pair<ConnectEndpoint, ConnectInfoResponse>> =
            runCatching {
                var resolvedInfo: ConnectInfoResponse? = null
                val winner =
                    raceBestEndpoint(candidates) { endpoint ->
                        val info = fetchServerInfo(endpoint.host, endpoint.port).getOrNull() ?: return@raceBestEndpoint false
                        resolvedInfo = info
                        true
                    } ?: error("No reachable Connect endpoints")
                winner to (resolvedInfo ?: fetchServerInfo(winner.host, winner.port).getOrThrow())
            }

        suspend fun pairWithSpake2(host: String, port: Int, pin: String?): Result<PairResponse> {
            val cleanHost = host.trim()
            val cleanPin = pin?.trim()?.takeIf { it.isNotEmpty() } ?: return pairAndConnect(cleanHost, port, null)
            return try {
                val request = PairRequest(deviceId = getOrCreateLocalDeviceId(), deviceName = localDeviceName)
                val response = pairWithSpake2("http://$cleanHost:$port/api/connect", request, cleanPin)
                    ?: return pairAndConnect(cleanHost, port, cleanPin)
                savePairingAndConnect(cleanHost, port, response)
                Result.success(response)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                Result.failure(IllegalStateException(reportConnectFailure("SPAKE2 pairing", cleanHost, port, error), error))
            }
        }

        private suspend fun pairWithSpake2(baseUrl: String, request: PairRequest, pin: String): PairResponse? {
            val keypair = ConnectPairingCrypto.generateNoiseKeypair()
            val clientNonce = ConnectPairingCrypto.randomNonceHex()
            val startResponse = httpClient.post("$baseUrl/v2/pair/spake2/start") {
                contentType(ContentType.Application.Json)
                setBody(
                    Spake2PairStartRequest(
                        deviceId = request.deviceId,
                        deviceName = request.deviceName,
                        platform = request.platform,
                        spakeMessageHex = keypair.publicKeyHex,
                        clientNonceHex = clientNonce,
                    ),
                )
            }
            if (startResponse.status == HttpStatusCode.NotFound) return null
            val startBody = startResponse.requirePairingSuccess("Start SPAKE2 pairing").body<Spake2PairStartResponse>()
            val sharedKey =
                ConnectPairingCrypto.deriveSpake2ConfirmationKey(
                    pinOrSecret = pin,
                    clientNonceHex = clientNonce,
                    serverNonceHex = startBody.serverNonceHex,
                )
            val transcript =
                "${request.deviceId}|${startBody.sessionId}|${keypair.publicKeyHex}|${startBody.spakeMessageHex}".toByteArray(Charsets.UTF_8)
            val clientMac = ConnectPairingCrypto.computeConfirmMacHex(sharedKey, transcript)
            val finishBody =
                httpClient.post("$baseUrl/v2/pair/spake2/finish") {
                    contentType(ContentType.Application.Json)
                    setBody(
                        Spake2PairFinishRequest(
                            sessionId = startBody.sessionId,
                            confirmMacHex = clientMac,
                            clientPublicKeyHex = keypair.publicKeyHex,
                        ),
                    )
                }.requirePairingSuccess("Finish SPAKE2 pairing", checksPin = true).body<Spake2PairFinishResponse>()
            return PairResponse(
                authToken = finishBody.authToken,
                serverDeviceId = finishBody.serverDeviceId,
                serverDeviceName = finishBody.serverDeviceName,
                protocolVersion = finishBody.protocolVersion,
                serverPublicKeyFingerprint = startBody.serverPublicKeyFingerprint,
            )
        }

        private suspend fun pairWithV2(baseUrl: String, request: PairRequest): PairResponse {
            val start = httpClient.post("$baseUrl/v2/pair/start") {
                contentType(ContentType.Application.Json)
                setBody(PairV2StartRequest(request.deviceId, request.deviceName, request.platform))
            }.requirePairingSuccess("Start v2 pairing").body<PairV2StartResponse>()
            return httpClient.post("$baseUrl/v2/pair/finish") {
                contentType(ContentType.Application.Json)
                setBody(PairV2FinishRequest(sessionId = start.sessionId, pin = request.pin))
            }.requirePairingSuccess("Finish v2 pairing", checksPin = true).body<PairV2FinishResponse>().toPairResponse()
        }

        private fun HttpResponse.requirePairingSuccess(step: String, checksPin: Boolean = false): HttpResponse {
            if (checksPin && status == HttpStatusCode.Unauthorized) {
                throw ConnectResponseException("Incorrect PIN")
            }
            if (!status.isSuccess()) {
                throw ConnectResponseException("$step: HTTP ${status.value}")
            }
            return this
        }

        private suspend fun savePairingAndConnect(
            cleanHost: String,
            port: Int,
            pairResp: PairResponse,
        ) {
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
        }

        fun scheduleHandoffPlan(minLeadMs: Long = 150L): ScheduledHandoffPlan =
            scheduleHandoff(System.currentTimeMillis(), clockSync, minLeadMs)

        suspend fun lookupPeerCacheMeta(
            host: String,
            port: Int,
            authToken: String,
            atid: String,
        ): Result<CacheObjectMeta> =
            runCatching {
                val url = "${ConnectLanCacheHelper.buildCacheTrackUrl(host, port, atid)}/meta"
                val response =
                    httpClient.get(url) {
                        header(HttpHeaders.Authorization, ConnectAuthHelper.bearerHeaderValue(authToken))
                    }
                if (!response.status.isSuccess()) {
                    error("HTTP ${response.status.value}")
                }
                response.body<CacheObjectMeta>()
            }

        suspend fun fetchLanCacheTrack(
            host: String,
            port: Int,
            authToken: String,
            atid: String,
            range: CacheRangeRequest? = null,
        ): Result<ByteArray> =
            runCatching {
                val url = ConnectLanCacheHelper.buildCacheTrackUrl(host, port, atid)
                val response =
                    httpClient.get(url) {
                        header(HttpHeaders.Authorization, ConnectAuthHelper.bearerHeaderValue(authToken))
                        if (range != null) {
                            header(HttpHeaders.Range, range.toHttpRangeHeader())
                        }
                    }
                if (!response.status.isSuccess()) {
                    error("HTTP ${response.status.value}")
                }
                response.readBytes()
            }

        suspend fun pairAndConnect(
            host: String,
            port: Int,
            pin: String?,
        ): Result<PairResponse> {
            val cleanHost = host.trim()
            return try {
                checkLocalNetworkPermission(cleanHost)
                val request = PairRequest(
                    pin = pin?.trim()?.takeIf { it.isNotEmpty() },
                    deviceId = getOrCreateLocalDeviceId(),
                    deviceName = localDeviceName,
                )
                val baseUrl = "http://$cleanHost:$port/api/connect"
                val v2Info = httpClient.get("$baseUrl/v2/info")
                val pairResp =
                    when (v2Info.status) {
                        // Desktop v1 sends unknown HTTP routes through bearer authentication.
                        HttpStatusCode.Unauthorized, HttpStatusCode.NotFound ->
                            httpClient.post("$baseUrl/pair") {
                                contentType(ContentType.Application.Json)
                                setBody(request)
                            }.requirePairingSuccess("v1 pairing", checksPin = true).body<PairResponse>()
                        else -> {
                            v2Info.requirePairingSuccess("Check v2 protocol").body<ConnectInfoResponse>()
                            pairWithV2(baseUrl, request)
                        }
                    }
                savePairingAndConnect(cleanHost, port, pairResp)
                Log.i(TAG, "HTTP pairing v${pairResp.protocolVersion} succeeded at $cleanHost:$port")
                Result.success(pairResp)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                Result.failure(IllegalStateException(reportConnectFailure("HTTP pairing", cleanHost, port, error), error))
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
                            header(HttpHeaders.Authorization, ConnectAuthHelper.bearerHeaderValue(token))
                        }
                    }
                }
            }
        }

        @Synchronized
        fun reconnectNow() {
            networkWakeupChannel.trySend(Unit)
            if (_isPaired.value) startConnection()
        }

        suspend fun savedHost(): String? = context.dataStore.data.first()[ConnectHostKey]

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
                        val enableLiveSync = prefs[ConnectLiveSyncKey] == true
                        synchronized(this@ConnectManager) {
                            if (connectionJob !== owner) return@launch
                            if (!enabled || host.isNullOrBlank() || token.isNullOrBlank()) {
                                _connectionStatus.value = ConnectConnectionStatus.DISCONNECTED
                                _statusError.value = null
                                return@launch
                            }
                            connectionHost = host
                            connectionPort = port
                            requestedLiveSync = enableLiveSync
                        }

                        // Wait passively with 0% battery drain when on mobile data and target is a LAN host.
                        if (usesDefaultNetwork(host) && !hasLanTransport()) {
                            synchronized(this@ConnectManager) {
                                if (connectionJob !== owner) return@launch
                                _connectionStatus.value = ConnectConnectionStatus.DISCONNECTED
                                _statusError.value = null
                                clearSession()
                            }
                            networkWakeupChannel.receive()
                            backoffController.reset()
                            continue
                        }

                        val resolved =
                            raceBestEndpoint(
                                ConnectDiscovery.buildCandidateEndpoints(
                                    host = checkNotNull(host),
                                    port = port,
                                ),
                            ) { candidate ->
                                fetchServerInfo(candidate.host, candidate.port).isSuccess
                            }
                        val targetHost = resolved?.host ?: checkNotNull(host)
                        val targetPort = resolved?.port ?: port

                        val sessionError = try {
                            checkLocalNetworkPermission(targetHost)
                            runWebSocketSession(targetHost, targetPort, checkNotNull(token), owner, backoffController, enableLiveSync)
                            "The WebSocket connection to the PC closed."
                        } catch (cancelled: CancellationException) {
                            if (!isActive) throw cancelled
                            "The WebSocket connection to the PC closed."
                        } catch (error: Exception) {
                            reportConnectFailure("WebSocket", targetHost, targetPort, error)
                        }

                        val backoff = synchronized(this@ConnectManager) {
                            if (connectionJob !== owner) return@launch
                            _connectionStatus.value = ConnectConnectionStatus.RECONNECTING
                            clearSession()
                            _statusError.value = sessionError
                            backoffController.nextDelayMs()
                        }
                        withTimeoutOrNull(backoff) {
                            networkWakeupChannel.receive()
                            backoffController.reset()
                        }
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
            if (transactional) playbackBridge?.onHandoffDisconnect()
            transactional = false
            activeSession = null
            liveSync = null
            liveSyncSender?.close()
            liveSyncSender = null
            lastLivePatch = LivePlaybackPatch()
            _liveSyncActive.value = false
            _remoteLyrics.value = null
            seekDebounceJob?.cancel()
            volumeDebounceJob?.cancel()
            _peers.value = _peers.value.offline()
            _clockOffsetMs.value = 0L
            clockSync.clear()
        }

        private suspend fun runWebSocketSession(
            host: String,
            port: Int,
            token: String,
            owner: Job,
            backoffController: ReconnectBackoffController,
            enableLiveSync: Boolean,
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
                        protocolVersion = CONNECT_PROTOCOL_VERSION_V2,
                        deviceId = localId,
                        deviceName = localDeviceName,
                        platform = "android",
                        state = initialState,
                        capabilities = localCapabilities.copy(liveSync = enableLiveSync),
                        endpoints = ConnectDiscovery.resolveLocalEndpoints(),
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
                } ?: throw ConnectResponseException("Timed out waiting for the PC to send its Connect greeting.")
                val sender = Channel<Unit>(Channel.CONFLATED)
                val negotiated = ConnectLiveSync.negotiate(enableLiveSync, welcome.liveSync, initialState)
                synchronized(this@ConnectManager) {
                    if (connectionJob !== owner) return@webSocket
                    activeSession = this
                    transactional = welcome.capabilities.transactionalHandoff
                    liveSync = negotiated
                    liveSyncSender = sender
                    backoffController.reset()
                    updateFromWelcome(welcome)
                    if (negotiated != null) {
                        applyLivePatch(negotiated, checkNotNull(welcome.liveSync).patch)
                        _liveSyncActive.value = true
                    }
                }
                Log.i(TAG, "WebSocket connected to $host:$port (welcome v${welcome.protocolVersion}, live sync=${negotiated != null})")
                playbackBridge?.getCurrentPlaybackState(isLocalDeviceActive())?.let { liveState ->
                    if (liveState.currentTrack != null && liveState.isPlaying) {
                        publishLocalState(liveState.copy(isActive = true), immediate = true, observeLive = negotiated == null)
                    }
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

                val liveSyncJob = launch {
                    if (negotiated == null) return@launch
                    for (signal in sender) {
                        delay(LIVE_SYNC_DEBOUNCE_MS)
                        val message = synchronized(this@ConnectManager) {
                            if (liveSync !== negotiated) return@launch
                            negotiated.takePending()?.also { lastLivePatch = lastLivePatch.mergedWith(it.patch) }
                        }
                        if (message != null) sendJson(message)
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
                    liveSyncJob.cancel()
                    sender.close()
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
                decodeConnectFrame { json.decodeFromString<JsonObject>(raw) } ?: return
            when (decodeConnectFrame { obj["type"]?.jsonPrimitive?.contentOrNull }) {
                "pong" -> {
                    val msg = decodeConnectFrame { json.decodeFromJsonElement<WsPongMessage>(obj) } ?: return
                    val nowMs = System.currentTimeMillis()
                    if (msg.serverRecvAtMs != null && msg.serverSentAtMs != null) {
                        clockSync.recordPingPong(
                            t1ClientSendMs = msg.clientSentAtMs,
                            t2ServerRecvMs = msg.serverRecvAtMs,
                            t3ServerSendMs = msg.serverSentAtMs,
                            t4ClientRecvMs = nowMs,
                        )
                    } else {
                        clockSync.recordWsPong(
                            clientSentMs = msg.clientSentAtMs,
                            serverTimeMs = msg.serverTimeMs,
                            clientRecvMs = nowMs,
                        )
                    }
                    _clockOffsetMs.value = clockSync.estimatedOffsetMs()
                }

                "handoff" -> if (transactional) playbackBridge?.onHandoff(decodeConnectFrame { json.decodeFromJsonElement<WsHandoffMessage>(obj) } ?: return)
                "offline_plan" -> playbackBridge?.onTripPack(
                    decodeConnectFrame { json.decodeFromJsonElement<moe.rukamori.archivetune.playback.TripPack>(obj) } ?: return,
                )
                "scheduled_handoff" -> {
                    val msg = decodeConnectFrame { json.decodeFromJsonElement<WsScheduledHandoffMessage>(obj) } ?: return
                    if (msg.targetDeviceId == localId) {
                        playbackBridge?.onScheduledHandoff(msg)
                    }
                }

                "state_update" -> {
                    val msg = decodeConnectFrame { json.decodeFromJsonElement<WsStateUpdateMessage>(obj) } ?: return
                    _peers.value = _peers.value.withState(liveSync?.project(msg.state) ?: msg.state)
                }

                "live_sync_update" -> {
                    val sync = liveSync ?: return
                    val message = decodeConnectFrame { json.decodeFromJsonElement<WsLiveSyncUpdateMessage>(obj) } ?: return
                    sync.accept(message)?.let { applyLivePatch(sync, it) }
                }

                "devices_update" -> {
                    val msg = decodeConnectFrame { json.decodeFromJsonElement<WsDevicesUpdateMessage>(obj) } ?: return
                    _peers.value = _peers.value.withDevices(msg.devices, msg.activeDeviceId)
                }

                "command" -> {
                    val msg = decodeConnectFrame { json.decodeFromJsonElement<WsCommandMessage>(obj) } ?: return
                    if (msg.targetDeviceId == localId) {
                        playbackBridge?.onRemoteCommand(msg)
                    }
                }

                "pause_for_handoff" -> {
                    val msg = decodeConnectFrame { json.decodeFromJsonElement<WsPauseForHandoffMessage>(obj) } ?: return
                    _peers.value = _peers.value.copy(activeDeviceId = msg.newActiveDeviceId)
                    playbackBridge?.onPauseForHandoff(msg)
                }

                "assume_playback" -> {
                    val msg = decodeConnectFrame { json.decodeFromJsonElement<WsAssumePlaybackMessage>(obj) } ?: return
                    _peers.value = _peers.value.copy(activeDeviceId = localId)
                    playbackBridge?.onAssumePlayback(msg)
                }

                "stats_sync_hint" -> {
                    scope.launch {
                        syncStatsInternal(host, port, token, localId)
                    }
                }

                "error" -> {
                    val msg = decodeConnectFrame { json.decodeFromJsonElement<WsErrorMessage>(obj) } ?: return
                    if (transactional) msg.refId?.let { playbackBridge?.onHandoffRejected(it) }
                    _errorMessages.tryEmit(msg.message)
                }
            }
        }

        fun setLocalPlaying(isPlaying: Boolean) {
            _localIsPlaying.value = isPlaying
        }

        private fun applyLivePatch(sync: ConnectLiveSync, patch: LivePlaybackPatch) {
            lastLivePatch = lastLivePatch.mergedWith(patch)
            patch.lyrics?.let { _remoteLyrics.value = it }
            if (patch.queue != null || patch.volume != null) {
                val peers = _peers.value
                _peers.value = peers.copy(states = peers.states.mapValues { sync.project(it.value) })
                dispatchLivePlayback(sync, patch)
            }
        }

        private fun dispatchLivePlayback(sync: ConnectLiveSync, patch: LivePlaybackPatch) {
            if (patch.queue == null && patch.volume == null) return
            val bridge = playbackBridge ?: return
            bridge.onLivePlayback(patch) { applied, apply ->
                synchronized(this) {
                    if (liveSync === sync && playbackBridge === bridge) {
                        apply()?.let { sync.observePlayback(it, applied) }
                    }
                }
            }
        }

        internal fun publishLocalLyrics(timing: LiveLyricsTiming, controls: LocalLyricsControls) {
            synchronized(this) {
                val sync = liveSync ?: return
                if (!isLocalDeviceActive()) return
                if (sync.observeLyrics(timing, controls, _remoteLyrics.value)) _remoteLyrics.value = null
                if (sync.hasPending) liveSyncSender?.trySend(Unit)
            }
        }

        fun publishLocalState(
            state: PlaybackState,
            immediate: Boolean = false,
            observeLive: Boolean = true,
        ) {
            _localIsPlaying.value = state.isPlaying
            val session = synchronized(this) {
                liveSync?.takeIf { observeLive }?.let {
                    it.observePlayback(state)
                    if (it.hasPending) liveSyncSender?.trySend(Unit)
                }
                activeSession
            } ?: return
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

        fun stepRemoteVolume(
            delta: Float,
            targetDeviceName: String,
            remoteVolume: Float,
        ): Float =
            remoteVolumeController.stepVolume(
                delta = delta,
                targetDeviceName = targetDeviceName,
                remoteVolume = remoteVolume,
            ) { clamped ->
                sendDebouncedVolume(clamped)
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
                fun current() = if (isLocalDeviceActive()) playbackBridge?.getCurrentPlaybackState(isActive = true) else null
                val initial = withContext(Dispatchers.Main.immediate) { current() }
                val id = initial?.currentTrack?.id
                val hash = if (transactional && id != null && id.isLocalMediaId()) {
                    runCatching { localContentHash(context.contentResolver, id) }.getOrNull() ?: return@launch
                } else null
                val snapshot = if (hash == null) initial else withContext(Dispatchers.Main.immediate) { current() }
                if (session !== activeSession || snapshot?.currentTrack?.id != id) return@launch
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
                runCatching { session.sendJson(request.copy(
                    contentHash = hash,
                    snapshot = if (!transactional) snapshot else snapshot?.copy(updatedAtMs = snapshot.updatedAtMs + clockOffsetMs.value),
                )) }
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

internal inline fun <T> decodeConnectFrame(
    onMalformed: (Throwable) -> Unit = { Log.w("ConnectManager", "Ignoring malformed WebSocket frame (${it.javaClass.simpleName})") },
    decode: () -> T,
): T? = runCatching(decode).onFailure(onMalformed).getOrNull()
