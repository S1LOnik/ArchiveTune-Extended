/*
 * ArchiveTune (2026)
 * © Rukamori — github.com/rukamori
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package moe.rukamori.archivetune.connect

import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.intOrNull
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class ConnectManagerAndProtocolTest {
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
    fun `ReconnectBackoffController escalates exponentially and resets cleanly on welcome`() {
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
        val fromUri = parseConnectPairingInput("archivetune-connect://pair?host=100.80.12.5&port=27481&pin=482910")
        assertNotNull(fromUri)
        assertEquals("100.80.12.5", fromUri?.host)
        assertEquals(27481, fromUri?.port)
        assertEquals("482910", fromUri?.pin)

        val defaultPortUri = parseConnectPairingInput("archivetune-connect://pair?host=192.168.1.44")
        assertEquals(CONNECT_DEFAULT_PORT, defaultPortUri?.port)
        assertEquals("", defaultPortUri?.pin)

        val fromJson = parseConnectPairingInput("""{"host":"100.90.1.2","port":28000,"pin":"123456"}""")
        assertNotNull(fromJson)
        assertEquals("100.90.1.2", fromJson?.host)
        assertEquals(28000, fromJson?.port)
        assertEquals("123456", fromJson?.pin)

        assertNull(parseConnectPairingInput("not-a-pairing-link"))
        assertNull(parseConnectPairingInput("archivetune-connect://pair?pin=123456"))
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
}
