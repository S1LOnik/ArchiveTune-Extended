/*
 * ArchiveTune (2026)
 * © Rukamori — github.com/rukamori
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package moe.rukamori.archivetune.connect

import androidx.media3.common.Player
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import moe.rukamori.archivetune.models.MediaMetadata
import moe.rukamori.archivetune.utils.isLocalMediaId
import java.net.URLDecoder
import kotlin.math.max
import kotlin.math.min

const val CONNECT_DEFAULT_PORT = 27481
const val CONNECT_BEACON_PORT = 27482
const val CONNECT_PROTOCOL_VERSION = 1

@Serializable
data class ConnectInfoResponse(
    val protocolVersion: Int = CONNECT_PROTOCOL_VERSION,
    val deviceId: String,
    val deviceName: String,
    val platform: String = "desktop",
    val port: Int = CONNECT_DEFAULT_PORT,
    val autoTrustLocalNetwork: Boolean = false,
    val requiresPin: Boolean = true,
)

@Serializable
data class PairRequest(
    val pin: String? = null,
    val deviceId: String,
    val deviceName: String,
    val platform: String = "android",
)

@Serializable
data class PairResponse(
    val authToken: String,
    val serverDeviceId: String,
    val serverDeviceName: String,
    val protocolVersion: Int = CONNECT_PROTOCOL_VERSION,
)

@Serializable
data class ConnectStateResponse(
    val activeDeviceId: String? = null,
    val devices: List<ConnectDeviceInfo> = emptyList(),
)

@Serializable
data class ConnectTrack(
    val id: String,
    val title: String,
    val artist: String,
    val album: String? = null,
    val thumbnailUrl: String? = null,
    val durationMs: Long = 0L,
    val source: String = "youtube",
)

@Serializable
data class PlaybackState(
    val deviceId: String,
    val deviceName: String,
    val platform: String = "android",
    val isActive: Boolean = false,
    val currentTrack: ConnectTrack? = null,
    val positionMs: Long = 0L,
    val updatedAtMs: Long = 0L,
    val isPlaying: Boolean = false,
    val queue: List<ConnectTrack> = emptyList(),
    val currentIndex: Int = -1,
    val volume: Float = 1f,
    val repeatMode: String = "off",
    val shuffle: Boolean = false,
)

@Serializable
data class ConnectDeviceInfo(
    val deviceId: String,
    val deviceName: String,
    val platform: String,
    val isOnline: Boolean = false,
    val isActive: Boolean = false,
    val lastSeenAtMs: Long = 0L,
)

@Serializable
data class WsHelloMessage(
    val type: String = "hello",
    val protocolVersion: Int = CONNECT_PROTOCOL_VERSION,
    val deviceId: String,
    val deviceName: String,
    val platform: String = "android",
    val state: PlaybackState,
)

@Serializable
data class WsWelcomeMessage(
    val type: String = "welcome",
    val protocolVersion: Int = CONNECT_PROTOCOL_VERSION,
    val serverTimeMs: Long = 0L,
    val activeDeviceId: String? = null,
    val devices: List<ConnectDeviceInfo> = emptyList(),
    val states: Map<String, PlaybackState> = emptyMap(),
)

@Serializable
data class WsPingMessage(
    val type: String = "ping",
    val clientSentAtMs: Long,
)

@Serializable
data class WsPongMessage(
    val type: String = "pong",
    val clientSentAtMs: Long,
    val serverTimeMs: Long,
)

@Serializable
data class WsStateUpdateMessage(
    val type: String = "state_update",
    val state: PlaybackState,
)

@Serializable
data class WsDevicesUpdateMessage(
    val type: String = "devices_update",
    val activeDeviceId: String? = null,
    val devices: List<ConnectDeviceInfo> = emptyList(),
)

@Serializable
data class WsCommandMessage(
    val type: String = "command",
    val commandId: String,
    val fromDeviceId: String,
    val targetDeviceId: String,
    val action: String,
    val value: JsonPrimitive? = null,
    val track: ConnectTrack? = null,
)

@Serializable
data class WsTransferRequestMessage(
    val type: String = "transfer_request",
    val transferId: String,
    val fromDeviceId: String,
    val targetDeviceId: String,
    val snapshot: PlaybackState? = null,
    val playImmediately: Boolean = true,
)

internal fun createPlaybackTransfer(
    transferId: String,
    localDeviceId: String,
    targetDeviceId: String,
    activeDeviceId: String?,
    devices: List<ConnectDeviceInfo>,
    localSnapshot: PlaybackState?,
): WsTransferRequestMessage? {
    if (targetDeviceId == activeDeviceId || devices.none { it.deviceId == targetDeviceId && it.isOnline }) {
        return null
    }
    val snapshot = localSnapshot?.takeIf { activeDeviceId == localDeviceId && it.currentTrack != null }
    return WsTransferRequestMessage(
        transferId = transferId,
        fromDeviceId = localDeviceId,
        targetDeviceId = targetDeviceId,
        snapshot = snapshot,
        playImmediately = snapshot?.isPlaying ?: true,
    )
}

@Serializable
data class WsPauseForHandoffMessage(
    val type: String = "pause_for_handoff",
    val transferId: String,
    val newActiveDeviceId: String,
)

@Serializable
data class WsAssumePlaybackMessage(
    val type: String = "assume_playback",
    val transferId: String,
    val sourceDeviceId: String,
    val snapshot: PlaybackState,
    val playImmediately: Boolean = true,
)

@Serializable
data class WsErrorMessage(
    val type: String = "error",
    val code: String,
    val message: String,
    val refId: String? = null,
)

@Serializable
data class ConnectStatsSongMeta(
    val title: String,
    val artist: String,
    val album: String? = null,
    val thumbnailUrl: String? = null,
    val durationMs: Long = 0L,
    val source: String = "youtube",
)

@Serializable
data class ConnectStatsEvent(
    val eventUuid: String,
    val sourceDeviceId: String,
    val songId: String,
    val timestampMs: Long,
    val playTimeMs: Long,
    val updatedAtMs: Long,
    val songMeta: ConnectStatsSongMeta,
)

@Serializable
data class StatsSyncRequest(
    val deviceId: String,
    val sinceServerCursorMs: Long,
    val limit: Int = 500,
    val events: List<ConnectStatsEvent> = emptyList(),
)

@Serializable
data class StatsSyncResponse(
    val acceptedCount: Int = 0,
    val updatedCount: Int = 0,
    val skippedCount: Int = 0,
    val serverCursorMs: Long = 0L,
    val hasMore: Boolean = false,
    val events: List<ConnectStatsEvent> = emptyList(),
    val totalUnifiedEvents: Int = 0,
)

@Serializable
data class UdpBeaconPayload(
    val type: String = "",
    val v: Int = 1,
    val deviceId: String = "",
    val deviceName: String = "",
    val port: Int = CONNECT_DEFAULT_PORT,
)

enum class ConnectConnectionStatus {
    DISCONNECTED,
    CONNECTING,
    CONNECTED,
    RECONNECTING,
    ERROR,
}

fun computeEffectivePositionMs(
    state: PlaybackState,
    nowLocalMs: Long,
    clockOffsetMs: Long,
): Long {
    if (!state.isPlaying) return state.positionMs.coerceAtLeast(0L)
    val nowInSenderClock = nowLocalMs + clockOffsetMs
    val elapsed = max(0L, nowInSenderClock - state.updatedAtMs)
    val maxDur = state.currentTrack?.durationMs?.takeIf { it > 0L } ?: Long.MAX_VALUE
    return min(maxDur, max(0L, state.positionMs) + elapsed)
}

fun mapRepeatModeToWire(repeatMode: Int): String =
    when (repeatMode) {
        Player.REPEAT_MODE_ONE -> "one"
        Player.REPEAT_MODE_ALL -> "all"
        else -> "off"
    }

fun mapWireToRepeatMode(repeatMode: String): Int =
    when (repeatMode.lowercase()) {
        "one" -> Player.REPEAT_MODE_ONE
        "all" -> Player.REPEAT_MODE_ALL
        else -> Player.REPEAT_MODE_OFF
    }

fun MediaMetadata.toConnectTrack(): ConnectTrack {
    val source =
        when {
            id.startsWith("spotify:") -> "spotify"
            id.isLocalMediaId() || id.startsWith("local:") -> "local"
            else -> "youtube"
        }
    return ConnectTrack(
        id = id,
        title = title,
        artist = artists.joinToString(", ") { it.name }.ifBlank { "Unknown Artist" },
        album = album?.title,
        thumbnailUrl = thumbnailUrl,
        durationMs = max(0L, duration.toLong()) * 1000L,
        source = source,
    )
}

fun ConnectTrack.toMediaMetadata(): MediaMetadata {
    val artistList =
        artist
            .split(",")
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .ifEmpty { listOf("Unknown Artist") }
            .map { MediaMetadata.Artist(id = null, name = it) }

    return MediaMetadata(
        id = id,
        title = title,
        artists = artistList,
        duration = (max(0L, durationMs) / 1000L).toInt(),
        thumbnailUrl = thumbnailUrl,
        album = album?.takeIf { it.isNotBlank() }?.let { MediaMetadata.Album(id = "", title = it) },
    )
}

data class ConnectPairingUriData(
    val host: String,
    val port: Int = CONNECT_DEFAULT_PORT,
    val pin: String = "",
)

fun parseConnectPairingInput(rawInput: String): ConnectPairingUriData? {
    val trimmed = rawInput.trim()
    if (trimmed.isEmpty()) return null

    if (trimmed.startsWith("{")) {
        return runCatching {
            val obj = Json.parseToJsonElement(trimmed).jsonObject
            val host = obj["host"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
            if (host.isBlank()) return@runCatching null
            val port = obj["port"]?.jsonPrimitive?.intOrNull?.takeIf { it in 1..65535 } ?: CONNECT_DEFAULT_PORT
            val pin = obj["pin"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
            ConnectPairingUriData(host = host, port = port, pin = pin)
        }.getOrNull()
    }

    val normalizedUri =
        when {
            trimmed.startsWith("archivetune-connect://", ignoreCase = true) -> trimmed
            trimmed.contains("://") -> trimmed
            else -> return null
        }

    val schemeSplit = normalizedUri.split("://", limit = 2)
    if (schemeSplit.size != 2 || !schemeSplit[0].equals("archivetune-connect", ignoreCase = true)) {
        return null
    }

    val rest = schemeSplit[1]
    val queryIdx = rest.indexOf('?')
    val authorityPath = (if (queryIdx >= 0) rest.substring(0, queryIdx) else rest).trim('/')
    if (authorityPath.isNotEmpty() && !authorityPath.startsWith("pair", ignoreCase = true)) {
        return null
    }

    val query = if (queryIdx >= 0) rest.substring(queryIdx + 1) else return null
    val params =
        query
            .split('&')
            .mapNotNull { part ->
                val eq = part.indexOf('=')
                if (eq <= 0) return@mapNotNull null
                val key = URLDecoder.decode(part.substring(0, eq), "UTF-8").lowercase()
                val value = URLDecoder.decode(part.substring(eq + 1), "UTF-8").trim()
                key to value
            }.toMap()

    val rawHost = params["host"].orEmpty().trim()
    if (rawHost.isBlank()) return null

    val port = params["port"]?.toIntOrNull()?.takeIf { it in 1..65535 } ?: CONNECT_DEFAULT_PORT
    val pin = params["pin"].orEmpty().trim()
    return ConnectPairingUriData(host = rawHost, port = port, pin = pin)
}
