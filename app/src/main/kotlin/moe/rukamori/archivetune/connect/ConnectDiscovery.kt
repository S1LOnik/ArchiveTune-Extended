/*
 * ArchiveTune (2026)
 * © Rukamori — github.com/rukamori
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package moe.rukamori.archivetune.connect

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.net.wifi.WifiManager
import android.util.Log
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.Inet4Address
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.atomic.AtomicBoolean
import javax.inject.Inject
import javax.inject.Singleton

data class DiscoveredConnectHost(
    val host: String,
    val port: Int,
    val deviceId: String? = null,
    val deviceName: String,
    val viaMdns: Boolean = true,
    val endpoints: List<ConnectEndpoint> = emptyList(),
)

@Singleton
class ConnectDiscovery
    @Inject
    constructor(
        @ApplicationContext private val context: Context,
    ) {
        companion object {
            private const val TAG = "ConnectDiscovery"
            private const val SERVICE_TYPE = "_archivetune._tcp."

            fun buildCandidateEndpoints(
                host: String,
                port: Int,
                extraEndpoints: List<ConnectEndpoint> = emptyList(),
                includeUsbAdb: Boolean = true,
            ): List<ConnectEndpoint> {
                val list = mutableListOf<ConnectEndpoint>()
                val trimmed = host.trim()
                if (trimmed.isNotEmpty()) {
                    list.add(
                        ConnectEndpoint(
                            url = "http://$trimmed:$port",
                            host = trimmed,
                            port = port,
                            kind = classifyEndpointKind(trimmed),
                        ),
                    )
                }
                if (includeUsbAdb) {
                    list.add(
                        ConnectEndpoint(
                            url = "http://$CONNECT_USB_ADB_HOST:$port",
                            host = CONNECT_USB_ADB_HOST,
                            port = port,
                            kind = EndpointKind.USB_ADB,
                            priority = 10,
                        ),
                    )
                }
                list.addAll(extraEndpoints)
                return rankConnectEndpoints(list)
            }

            fun resolveLocalEndpoints(port: Int = CONNECT_DEFAULT_PORT): List<ConnectEndpoint> {
                val endpoints = mutableListOf(
                    ConnectEndpoint(
                        url = "http://$CONNECT_USB_ADB_HOST:$port",
                        host = CONNECT_USB_ADB_HOST,
                        port = port,
                        kind = EndpointKind.USB_ADB,
                        priority = 10,
                    ),
                )
                runCatching {
                    val interfaces = NetworkInterface.getNetworkInterfaces() ?: return@runCatching
                    for (iface in interfaces.asSequence()) {
                        if (!iface.isUp || iface.isLoopback) continue
                        val ifaceName = iface.name
                        for (addr in iface.inetAddresses.asSequence()) {
                            if (addr is Inet4Address && !addr.isLoopbackAddress) {
                                val ip = addr.hostAddress ?: continue
                                endpoints.add(
                                    ConnectEndpoint(
                                        url = "http://$ip:$port",
                                        host = ip,
                                        port = port,
                                        kind = classifyEndpointKind(ip, ifaceName),
                                        iface = ifaceName,
                                    ),
                                )
                            }
                        }
                    }
                }
                return rankConnectEndpoints(endpoints)
            }
        }

        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        private val json = Json { ignoreUnknownKeys = true }

        private val _discoveredHosts = MutableStateFlow<List<DiscoveredConnectHost>>(emptyList())
        val discoveredHosts: StateFlow<List<DiscoveredConnectHost>> = _discoveredHosts.asStateFlow()

        private val _isScanning = MutableStateFlow(false)
        val isScanning: StateFlow<Boolean> = _isScanning.asStateFlow()

        private var nsdManager: NsdManager? = null
        private var discoveryListener: NsdManager.DiscoveryListener? = null
        private var multicastLock: WifiManager.MulticastLock? = null
        private var udpJob: Job? = null

        private val resolveQueue = ConcurrentLinkedQueue<NsdServiceInfo>()
        private val isResolving = AtomicBoolean(false)

        fun startDiscovery() {
            if (_isScanning.value) return
            _isScanning.value = true
            acquireMulticastLock()
            startNsdDiscovery()
            startUdpListener()
        }

        fun stopDiscovery() {
            _isScanning.value = false
            stopNsdDiscovery()
            udpJob?.cancel()
            udpJob = null
            releaseMulticastLock()
            resolveQueue.clear()
            isResolving.set(false)
        }

        private fun acquireMulticastLock() {
            runCatching {
                val wifiManager =
                    context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
                multicastLock =
                    wifiManager?.createMulticastLock("archivetune_connect_mdns")?.apply {
                        setReferenceCounted(false)
                        acquire()
                    }
            }
        }

        private fun releaseMulticastLock() {
            runCatching {
                multicastLock?.takeIf { it.isHeld }?.release()
            }
            multicastLock = null
        }

        private fun startNsdDiscovery() {
            val manager = context.getSystemService(Context.NSD_SERVICE) as? NsdManager ?: return
            nsdManager = manager

            val listener =
                object : NsdManager.DiscoveryListener {
                    override fun onDiscoveryStarted(regType: String) {
                        Log.d(TAG, "mDNS discovery started: $regType")
                    }

                    override fun onServiceFound(service: NsdServiceInfo) {
                        if (service.serviceType.contains("archivetune", ignoreCase = true)) {
                            resolveQueue.offer(service)
                            processNextResolve()
                        }
                    }

                    override fun onServiceLost(service: NsdServiceInfo) {
                        val name = service.serviceName
                        _discoveredHosts.value =
                            _discoveredHosts.value.filterNot {
                                it.viaMdns && it.deviceName == name
                            }
                    }

                    override fun onDiscoveryStopped(serviceType: String) {
                        Log.d(TAG, "mDNS discovery stopped")
                    }

                    override fun onStartDiscoveryFailed(
                        serviceType: String,
                        errorCode: Int,
                    ) {
                        Log.w(TAG, "mDNS start failed: $errorCode")
                    }

                    override fun onStopDiscoveryFailed(
                        serviceType: String,
                        errorCode: Int,
                    ) {
                        Log.w(TAG, "mDNS stop failed: $errorCode")
                    }
                }

            discoveryListener = listener
            runCatching {
                manager.discoverServices(SERVICE_TYPE, NsdManager.PROTOCOL_DNS_SD, listener)
            }.onFailure {
                Log.w(TAG, "discoverServices failed", it)
            }
        }

        private fun stopNsdDiscovery() {
            val manager = nsdManager
            val listener = discoveryListener
            if (manager != null && listener != null) {
                runCatching { manager.stopServiceDiscovery(listener) }
            }
            discoveryListener = null
        }

        @Suppress("DEPRECATION")
        private fun processNextResolve() {
            if (!isResolving.compareAndSet(false, true)) return
            val next = resolveQueue.poll()
            if (next == null) {
                isResolving.set(false)
                return
            }
            val manager = nsdManager
            if (manager == null) {
                isResolving.set(false)
                return
            }

            runCatching {
                manager.resolveService(
                    next,
                    object : NsdManager.ResolveListener {
                        override fun onResolveFailed(
                            serviceInfo: NsdServiceInfo,
                            errorCode: Int,
                        ) {
                            isResolving.set(false)
                            processNextResolve()
                        }

                        override fun onServiceResolved(serviceInfo: NsdServiceInfo) {
                            val host = serviceInfo.host?.hostAddress
                            val port = serviceInfo.port.takeIf { it > 0 } ?: CONNECT_DEFAULT_PORT
                            val attrs = serviceInfo.attributes
                            val deviceId = attrs["deviceId"]?.decodeToString()
                            val name =
                                attrs["name"]?.decodeToString()
                                    ?: serviceInfo.serviceName
                                    ?: host.orEmpty()

                            if (!host.isNullOrBlank()) {
                                upsertHost(
                                    DiscoveredConnectHost(
                                        host = host,
                                        port = port,
                                        deviceId = deviceId,
                                        deviceName = name,
                                        viaMdns = true,
                                    ),
                                )
                            }
                            isResolving.set(false)
                            processNextResolve()
                        }
                    },
                )
            }.onFailure {
                isResolving.set(false)
                processNextResolve()
            }
        }

        private fun startUdpListener() {
            udpJob?.cancel()
            udpJob =
                scope.launch {
                    var socket: DatagramSocket? = null
                    try {
                        socket =
                            DatagramSocket(null).apply {
                                reuseAddress = true
                                bind(InetSocketAddress(CONNECT_BEACON_PORT))
                                soTimeout = 1_500
                            }
                        val buffer = ByteArray(2048)
                        while (isActive && _isScanning.value) {
                            val packet = DatagramPacket(buffer, buffer.size)
                            try {
                                socket.receive(packet)
                                val raw = String(packet.data, 0, packet.length, Charsets.UTF_8)
                                val beacon = json.decodeFromString<UdpBeaconPayload>(raw)
                                if (beacon.type == "archivetune_beacon") {
                                    val host = packet.address?.hostAddress
                                    if (!host.isNullOrBlank()) {
                                        upsertHost(
                                            DiscoveredConnectHost(
                                                host = host,
                                                port = beacon.port.takeIf { it > 0 } ?: CONNECT_DEFAULT_PORT,
                                                deviceId = beacon.deviceId.takeIf { it.isNotBlank() },
                                                deviceName = beacon.deviceName.ifBlank { host },
                                                viaMdns = false,
                                            ),
                                        )
                                    }
                                }
                            } catch (_: java.net.SocketTimeoutException) {
                                // Expected timeout to check isActive
                            } catch (e: Exception) {
                                Log.d(TAG, "UDP beacon parse error", e)
                            }
                        }
                    } catch (e: Exception) {
                        Log.w(TAG, "UDP beacon listener error", e)
                    } finally {
                        runCatching { socket?.close() }
                    }
                }
        }

        private fun upsertHost(candidate: DiscoveredConnectHost) {
            val current = _discoveredHosts.value.toMutableList()
            val idx =
                current.indexOfFirst {
                    (candidate.deviceId != null && it.deviceId == candidate.deviceId) ||
                        (it.host == candidate.host && it.port == candidate.port)
                }
            val mergedEndpoints =
                buildCandidateEndpoints(
                    host = candidate.host,
                    port = candidate.port,
                    extraEndpoints =
                        (if (idx >= 0) current[idx].endpoints else emptyList()) + candidate.endpoints,
                )
            val normalized = candidate.copy(endpoints = mergedEndpoints)
            if (idx >= 0) {
                current[idx] = normalized
            } else {
                current.add(normalized)
            }
            _discoveredHosts.value = current
        }
    }
