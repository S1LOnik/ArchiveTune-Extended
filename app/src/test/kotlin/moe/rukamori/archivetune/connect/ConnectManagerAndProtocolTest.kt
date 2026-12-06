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
