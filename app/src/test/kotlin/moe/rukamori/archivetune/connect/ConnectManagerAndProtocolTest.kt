/*
 * ArchiveTune (2026)
 * © Rukamori — github.com/rukamori
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package moe.rukamori.archivetune.connect

import kotlinx.coroutines.runBlocking
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.intOrNull
import okhttp3.Request
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.ConnectException
import java.net.UnknownServiceException

class ConnectManagerAndProtocolTest {
    @Test
    fun malformedFramesDoNotPreventSubsequentDecoding() {
        var failures = 0
        fun read(raw: String) = decodeConnectFrame({ failures++ }) { Json.decodeFromString<WsErrorMessage>(raw) }
        assertNull(read("{"))
        assertNull(read("""{"type":"error","message":[]}"""))
        assertEquals(2, failures)
        assertNotNull(read(Json.encodeToString(WsErrorMessage(code = "bad", message = "ok"))))
    }

    @Test
    fun `peer updates decode the hub and every paired phone`() {
        val update =
            Json.decodeFromString<WsDevicesUpdateMessage>(
                """
                {
                  "activeDeviceId": "phone-b",
                  "devices": [
                    {"deviceId":"hub","deviceName":"Desktop","platform":"desktop","isOnline":true},
                    {"deviceId":"phone-a","deviceName":"Phone A","platform":"android","isOnline":true},
                    {"deviceId":"phone-b","deviceName":"Phone B","platform":"android","isOnline":true,"isActive":true},
                    {"deviceId":"phone-c","deviceName":"Phone C","platform":"android","lastSeenAtMs":123}
                  ]
                }
                """.trimIndent(),
            )

        assertEquals(listOf("hub", "phone-a", "phone-b", "phone-c"), update.devices.map { it.deviceId })
        assertEquals(update.activeDeviceId, update.devices.single { it.isActive }.deviceId)
        assertEquals("phone-c", update.devices.single { !it.isOnline }.deviceId)
        assertEquals(123L, update.devices.last().lastSeenAtMs)
    }

    @Test
    fun `handoff targets online phones and desktop by id`() {
        val devices =
            listOf(
                ConnectDeviceInfo("hub", "Desktop", "desktop", isOnline = true),
                ConnectDeviceInfo("phone-a", "Phone A", "android", isOnline = true),
                ConnectDeviceInfo("phone-b", "Phone B", "android", isOnline = true),
                ConnectDeviceInfo("phone-c", "Phone C", "android"),
            )
        val snapshot = PlaybackState("phone-a", "Phone A", currentTrack = ConnectTrack("track", "Track", "Artist"))
        fun request(target: String, active: String) =
            createPlaybackTransfer("transfer", "phone-a", target, active, devices, snapshot)

        val toPhone = requireNotNull(request("phone-b", "phone-a"))
        val wire = Json { encodeDefaults = true }.encodeToString(toPhone)
        assertEquals(toPhone, Json.decodeFromString<WsTransferRequestMessage>(wire))
        assertEquals("transfer_request", toPhone.type)
        assertEquals("phone-a", toPhone.fromDeviceId)
        assertEquals("phone-b", toPhone.targetDeviceId)
        assertEquals(snapshot, toPhone.snapshot)
        assertEquals(false, toPhone.playImmediately)
        assertEquals("hub", request("hub", "phone-a")?.targetDeviceId)
        assertEquals("phone-a", request("phone-a", "hub")?.targetDeviceId)
        assertNull(request("hub", "phone-b")?.snapshot)
        assertNull(request("phone-c", "phone-a"))
        assertNull(request("phone-a", "phone-a"))
    }

    @Test
    fun `reconnect backoff reaches its cap and returns to the first delay after welcome`() {
        val controller = ConnectManager.Companion.ReconnectBackoffController()

        assertEquals(0, controller.attempt)
        assertEquals(1_000L, controller.nextDelayMs())
        assertEquals(2_000L, controller.nextDelayMs())
        assertEquals(5_000L, controller.nextDelayMs())
        assertEquals(10_000L, controller.nextDelayMs())
        assertEquals(30_000L, controller.nextDelayMs())
        assertEquals(30_000L, controller.nextDelayMs()) // saturates at max backoff
        assertEquals(6, controller.attempt)

        // Successful handshake resets attempt counter immediately
        controller.reset()
        assertEquals(0, controller.attempt)
        assertEquals(1_000L, controller.nextDelayMs())
        assertEquals(1, controller.attempt)
    }

    @Test
    fun `offline or removed peers lose playback state and cannot receive a handoff`() {
        val hub = ConnectDeviceInfo("hub", "Desktop", "desktop", isOnline = true)
        val phone = ConnectDeviceInfo("phone", "Phone", "android", isOnline = true)
        val phoneState = PlaybackState("phone", "Phone", isActive = true)
        val connected = ConnectPeerSnapshot().withDevices(listOf(hub, phone), phone.deviceId).withState(phoneState)

        assertEquals(phoneState, connected.states[phone.deviceId])
        val offline = connected.withDevices(listOf(hub, phone.copy(isOnline = false)), phone.deviceId)
        assertNull(offline.activeDeviceId)
        assertTrue(offline.states.isEmpty())
        assertEquals(offline, offline.withState(phoneState))
        assertNull(createPlaybackTransfer("transfer", hub.deviceId, phone.deviceId, hub.deviceId, offline.devices, null))

        val removed = connected.withDevices(listOf(hub), hub.deviceId)
        assertEquals(listOf(hub), removed.devices)
        assertTrue(removed.states.isEmpty())
    }

    @Test
    fun `peer reconnect restores handoff eligibility and uses fresh playback state`() {
        val hub = ConnectDeviceInfo("hub", "Desktop", "desktop", isOnline = true)
        val phone = ConnectDeviceInfo("phone", "Phone", "android", isOnline = true)
        val previousState = PlaybackState(phone.deviceId, phone.deviceName, positionMs = 100L)
        val disconnected =
            ConnectPeerSnapshot().withDevices(listOf(hub, phone), phone.deviceId).withState(previousState).offline()
        assertTrue(disconnected.devices.none { it.isOnline })
        assertNull(disconnected.activeDeviceId)

        val recovered = disconnected.withDevices(listOf(hub, phone), hub.deviceId)
        assertTrue(recovered.states.isEmpty())
        assertNotNull(createPlaybackTransfer("transfer", hub.deviceId, phone.deviceId, hub.deviceId, recovered.devices, null))
        val freshState = previousState.copy(positionMs = 300L, isActive = true)
        val updated = recovered.withState(freshState)
        assertEquals(freshState, updated.states[phone.deviceId])
        assertEquals(phone.deviceId, updated.activeDeviceId)
    }

    @Test
    fun `default network recovery applies to LAN and USB gets a separate generic hint`() {
        val lanHost = "192.0.2.10"
        assertTrue(ConnectManager.usesDefaultNetwork(lanHost))
        for (host in listOf(null, "127.0.0.1", "localhost", "::1", "[::1]")) {
            assertFalse(ConnectManager.usesDefaultNetwork(host))
        }

        val lanHint = ConnectManager.endpointFailureMessage(lanHost, CONNECT_DEFAULT_PORT)
        assertTrue(lanHint.contains("27481") && lanHint.contains("Wi-Fi") && lanHint.contains("TCP"))
        assertFalse(lanHint.contains(lanHost))
        val usbHint = ConnectManager.endpointFailureMessage("127.0.0.1", CONNECT_DEFAULT_PORT)
        assertTrue(usbHint.contains("27481") && usbHint.contains("adb reverse"))
        assertFalse(usbHint.contains("127.0.0.1"))
    }

    @Test
    fun `only network reachability failures suggest checking the firewall`() {
        fun message(error: Exception) = ConnectManager.connectFailureMessage("192.0.2.10", CONNECT_DEFAULT_PORT, error)

        assertTrue(message(ConnectException()).contains("firewall"))
        assertTrue(message(IllegalStateException(UnknownServiceException("CLEARTEXT blocked"))).contains("CLEARTEXT"))
        assertTrue(message(UnknownServiceException()).contains("UnknownServiceException"))
        assertTrue(message(IllegalArgumentException()).contains("IllegalArgumentException"))
        assertFalse(message(IllegalArgumentException()).contains("unreachable"))
    }

    @Test
    fun `computeEffectivePositionMs compensates clock skew when playing and freezes when paused`() {
        val playingState =
            PlaybackState(
                deviceId = "pc-1",
                deviceName = "Workstation",
                platform = "desktop",
                isActive = true,
                currentTrack =
                    ConnectTrack(
                        id = "yt-123",
                        title = "Night Drive",
                        artist = "Artist",
                        durationMs = 180_000L,
                    ),
                positionMs = 40_000L,
                updatedAtMs = 1_000_000L,
                isPlaying = true,
            )

        // PC clock is +5000ms ahead of local phone clock; 2000ms after PC snapshot, local clock is 997_000L
        val compensated =
            computeEffectivePositionMs(
                state = playingState,
                nowLocalMs = 997_000L,
                clockOffsetMs = 5_000L,
            )
        assertEquals(42_000L, compensated)

        // Clamps to duration if elapsed time exceeds track duration
        val clamped =
            computeEffectivePositionMs(
                state = playingState,
                nowLocalMs = 1_500_000L,
                clockOffsetMs = 0L,
            )
        assertEquals(180_000L, clamped)

        // Paused state never advances even when time passes
        val pausedState = playingState.copy(isPlaying = false, positionMs = 42_500L)
        val pausedPos =
            computeEffectivePositionMs(
                state = pausedState,
                nowLocalMs = 1_200_000L,
                clockOffsetMs = 10_000L,
            )
        assertEquals(42_500L, pausedPos)
    }

    @Test
    fun `parseConnectPairingInput parses deep link URI and JSON QR formats`() {
        val fromUri =
            parseConnectPairingInput(
                "archivetune-connect://pair?host=100.64.0.5&port=27481&pin=123456&deviceId=dev-1234&name=Desktop",
            )
        assertNotNull(fromUri)
        assertEquals("100.64.0.5", fromUri?.host)
        assertEquals(27481, fromUri?.port)
        assertEquals("123456", fromUri?.pin)

        val defaultPortUri = parseConnectPairingInput("archivetune-connect://pair?host=127.0.0.1")
        assertEquals(CONNECT_DEFAULT_PORT, defaultPortUri?.port)
        assertEquals("", defaultPortUri?.pin)

        val fromJson = parseConnectPairingInput("""{"host":"198.51.100.2","port":28000,"pin":"123456"}""")
        assertNotNull(fromJson)
        assertEquals("198.51.100.2", fromJson?.host)
        assertEquals(28000, fromJson?.port)
        assertEquals("123456", fromJson?.pin)

        assertNull(parseConnectPairingInput("not-a-pairing-link"))
        assertNull(parseConnectPairingInput("archivetune-connect://pair?pin=123456"))
        assertNull(parseConnectPairingInput("archivetune-connect://pair?host=%ZZ&port=27481&pin=123456"))
    }

    @Test
    fun `WsCommandMessage serializes command target and payload cleanly`() {
        val cmd =
            WsCommandMessage(
                commandId = "cmd-1",
                fromDeviceId = "phone-1",
                targetDeviceId = "pc-1",
                action = "jump_to_index",
                value = JsonPrimitive(3),
            )
        val encoded = Json.encodeToString(cmd)
        val decoded = Json.decodeFromString<WsCommandMessage>(encoded)
        assertEquals("cmd-1", decoded.commandId)
        assertEquals("phone-1", decoded.fromDeviceId)
        assertEquals("pc-1", decoded.targetDeviceId)
        assertEquals("jump_to_index", decoded.action)
        assertEquals(3, decoded.value?.intOrNull)
    }

    @Test
    fun `rankConnectEndpoints prioritizes usb_adb, physical lan, virtual lan, tailscale, and relay`() {
        val relay = ConnectEndpoint(host = "relay.example.com", port = 27481, kind = EndpointKind.RELAY, latencyMs = 20L)
        val tailscale = ConnectEndpoint(host = "100.64.12.5", port = 27481, kind = EndpointKind.TAILSCALE, latencyMs = 15L)
        val docker = ConnectEndpoint(host = "172.17.0.1", port = 27481, kind = EndpointKind.LAN, iface = "docker0", latencyMs = 1L)
        val lanSlow = ConnectEndpoint(host = "192.168.1.50", port = 27481, kind = EndpointKind.LAN, iface = "wlan0", latencyMs = 12L)
        val lanFast = ConnectEndpoint(host = "192.168.1.51", port = 27481, kind = EndpointKind.LAN, iface = "eth0", latencyMs = 3L)
        val usb = ConnectEndpoint(host = "127.0.0.1", port = 27481, kind = EndpointKind.USB_ADB, latencyMs = 50L)

        val ranked = rankConnectEndpoints(listOf(relay, tailscale, docker, lanSlow, lanFast, usb))
        assertEquals(
            listOf(
                "127.0.0.1",
                "192.168.1.51",
                "192.168.1.50",
                "172.17.0.1",
                "100.64.12.5",
                "relay.example.com",
            ),
            ranked.map { it.host },
        )
    }

    @Test
    fun `ConnectAuthHelper formats and extracts Bearer Authorization header`() {
        val req =
            ConnectAuthHelper
                .applyBearerAuth(Request.Builder().url("http://192.168.1.10:27481/api/connect/v2/cache/track1"), "  secret-tok-123  ")
                .build()
        val authHeader = req.header(ConnectAuthHelper.HEADER_AUTHORIZATION)
        assertEquals("Bearer secret-tok-123", authHeader)
        assertEquals("secret-tok-123", ConnectAuthHelper.extractBearerToken(authHeader))
        assertEquals("secret-tok-123", ConnectAuthHelper.extractBearerToken("bearer secret-tok-123"))
        assertNull(ConnectAuthHelper.extractBearerToken("Basic abc"))
        assertNull(ConnectAuthHelper.extractBearerToken("Bearer "))
    }

    @Test
    fun `ConnectPairingCrypto verifies SPAKE2 confirmation MACs`() {
        val keypair = ConnectPairingCrypto.generateNoiseKeypair()
        assertEquals(64, keypair.fingerprint.length)
        val shared = ConnectPairingCrypto.deriveSpake2ConfirmationKey("123456", "aabb", "ccdd")
        val transcript = "dev1|sess1|msg1|msg2".toByteArray(Charsets.UTF_8)
        val mac = ConnectPairingCrypto.computeConfirmMacHex(shared, transcript)
        assertTrue(ConnectPairingCrypto.verifyConfirmMacHex(shared, transcript, mac))
        assertFalse(ConnectPairingCrypto.verifyConfirmMacHex(shared, "tampered".toByteArray(Charsets.UTF_8), mac))
    }

    @Test
    fun `NtpClockSync picks minimum-RTT offset and schedules handoff with RTT margin`() {
        val sync = NtpClockSync(maxSamples = 8)
        // High-RTT noisy sample: server is +500ms ahead, RTT = 200ms
        val noisy = sync.recordPingPong(t1ClientSendMs = 1_000L, t2ServerRecvMs = 1_600L, t3ServerSendMs = 1_600L, t4ClientRecvMs = 1_200L)
        assertEquals(200L, noisy.rttMs)
        assertEquals(500L, noisy.offsetMs)

        // Low-RTT clean sample: server is +250ms ahead, RTT = 10ms
        val clean = sync.recordPingPong(t1ClientSendMs = 2_000L, t2ServerRecvMs = 2_255L, t3ServerSendMs = 2_255L, t4ClientRecvMs = 2_010L)
        assertEquals(10L, clean.rttMs)
        assertEquals(250L, clean.offsetMs)
        assertEquals(250L, sync.estimatedOffsetMs())
        assertEquals(10L, sync.bestRttMs())
        assertEquals(10_250L, sync.localToServerMs(10_000L))
        assertEquals(10_000L, sync.serverToLocalMs(10_250L))

        val plan = scheduleHandoff(nowLocalMs = 10_000L, clockSync = sync, minLeadMs = 100L)
        // rttMargin = bestRtt(10) + 50 = 60, max(100, 60) = 100
        assertEquals(100L, plan.leadMs)
        assertEquals(10_100L, plan.targetSenderLocalTimeMs)
        assertEquals(10_350L, plan.targetServerTimeMs)
        assertEquals(DEFAULT_HANDOFF_TOLERANCE_MS, plan.toleranceMs)
    }

    @Test
    fun `LAN cache URL builder and HTTP Range header parser handle open, bounded, and suffix ranges`() {
        assertEquals(
            "http://192.168.1.40:27481/api/connect/v2/cache/yt%3AdQw4w9WgXcQ",
            ConnectLanCacheHelper.buildCacheTrackUrl("192.168.1.40", 27481, "yt:dQw4w9WgXcQ"),
        )
        assertEquals("bytes=0-1023", CacheRangeRequest(0L, 1023L).toHttpRangeHeader())
        assertEquals("bytes=4096-", CacheRangeRequest(4096L).toHttpRangeHeader())

        assertEquals(0L..1023L, ConnectLanCacheHelper.parseHttpRangeHeader("bytes=0-1023", 10_000L))
        assertEquals(4096L..9999L, ConnectLanCacheHelper.parseHttpRangeHeader("bytes=4096-", 10_000L))
        assertEquals(9500L..9999L, ConnectLanCacheHelper.parseHttpRangeHeader("bytes=-500", 10_000L))
        assertNull(ConnectLanCacheHelper.parseHttpRangeHeader("bytes=10000-", 10_000L))
        assertNull(ConnectLanCacheHelper.parseHttpRangeHeader("bytes=500-100", 10_000L))
    }

    @Test
    fun `deduplicateIncomingEvents merges duplicate eventUuids idempotently matching at-cache`() {
        val meta = ConnectStatsSongMeta(title = "Track", artist = "Artist", durationMs = 180_000L)
        val e1Older = ConnectStatsEvent("uuid-1", "desktop", "song-1", 1000L, 20_000L, 5000L, meta)
        val e1Newer = ConnectStatsEvent("uuid-1", "desktop", "song-1", 1000L, 45_000L, 6000L, meta)
        val e1SameTsSmaller = ConnectStatsEvent("uuid-1", "desktop", "song-1", 1000L, 30_000L, 6000L, meta)
        val e2 = ConnectStatsEvent("uuid-2", "android", "song-2", 2000L, 15_000L, 7000L, meta)

        val merged = ConnectStatsSyncManager.deduplicateIncomingEvents(listOf(e1Older, e1Newer, e1SameTsSmaller, e2))
        assertEquals(2, merged.size)
        val u1 = merged.first { it.eventUuid == "uuid-1" }
        assertEquals(45_000L, u1.playTimeMs)
        assertEquals(6000L, u1.updatedAtMs)
    }

    @Test
    fun `Connect v1 payloads decode cleanly with v2 protocol extensions`() {
        val v1InfoJson = """{"protocolVersion":1,"deviceId":"d1","deviceName":"PC","port":27481}"""
        val info = Json { ignoreUnknownKeys = true }.decodeFromString<ConnectInfoResponse>(v1InfoJson)
        assertEquals(1, info.protocolVersion)
        assertTrue(info.capabilities.audioHandoff)
        assertTrue(info.endpoints.isEmpty())

        val v1PongJson = """{"type":"pong","clientSentAtMs":1000,"serverTimeMs":1200}"""
        val pong = Json { ignoreUnknownKeys = true }.decodeFromString<WsPongMessage>(v1PongJson)
        assertEquals(1200L, pong.serverTimeMs)
        assertNull(pong.serverRecvAtMs)
        assertNull(pong.serverSentAtMs)
    }

    @Test
    fun `ConnectDiscovery buildCandidateEndpoints includes usb_adb alongside host endpoint`() = runBlocking {
        val candidates = ConnectDiscovery.buildCandidateEndpoints(host = "100.64.0.8", port = 27481)
        assertEquals(EndpointKind.USB_ADB, candidates.first().kind)
        assertEquals("127.0.0.1", candidates.first().host)
        assertTrue(candidates.any { it.host == "100.64.0.8" && it.kind == EndpointKind.TAILSCALE })
        assertTrue(ConnectCoreBridge.coreVersion().isNotBlank())
    }
}
