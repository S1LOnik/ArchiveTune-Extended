package moe.rukamori.archivetune.connect

import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonDecoder
import kotlinx.serialization.json.JsonEncoder
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.encodeToJsonElement

private const val MAX_SAFE_INTEGER = 9_007_199_254_740_991L
private val trackSources = setOf("youtube", "spotify", "local", "soundcloud", "tidal", "qobuz", "deezer", "jiosaavn", "apple")
internal const val LIVE_SYNC_DEBOUNCE_MS = 80L

@Serializable
data class LiveQueue(val tracks: List<ConnectTrack>, val currentIndex: Int)

@Serializable
enum class LiveLyricsTempoMode {
    @SerialName("none") NONE,
    @SerialName("level1") LEVEL1,
    @SerialName("level2") LEVEL2,
    @SerialName("manual") MANUAL,
}

@Serializable
data class LiveLyricsTiming(
    val trackId: String,
    val offsetMs: Double,
    val tempoRatio: Double,
    val tempoMode: LiveLyricsTempoMode,
)

@Serializable(with = LivePlaybackPatchSerializer::class)
data class LivePlaybackPatch(
    val queue: LiveQueue? = null,
    val lyrics: LiveLyricsTiming? = null,
    val volume: Float? = null,
) {
    internal fun mergedWith(update: LivePlaybackPatch) =
        LivePlaybackPatch(update.queue ?: queue, update.lyrics ?: lyrics, update.volume ?: volume)

    internal fun withoutFieldsIn(update: LivePlaybackPatch) =
        LivePlaybackPatch(
            queue.takeIf { update.queue == null },
            lyrics.takeIf { update.lyrics == null },
            volume.takeIf { update.volume == null },
        )
}

private val emptyPatch = LivePlaybackPatch()

@Serializable
data class LiveSyncSnapshot(val revision: Long, val patch: LivePlaybackPatch)

@Serializable
internal data class WsLiveSyncMessage(
    val type: String = "live_sync",
    val sequence: Long,
    val patch: LivePlaybackPatch,
)

@Serializable
internal data class WsLiveSyncUpdateMessage(
    val type: String = "live_sync_update",
    val revision: Long,
    val originPeerId: String,
    val patch: LivePlaybackPatch,
)

private object LivePlaybackPatchSerializer : KSerializer<LivePlaybackPatch> {
    override val descriptor: SerialDescriptor = JsonObject.serializer().descriptor

    override fun deserialize(decoder: Decoder): LivePlaybackPatch {
        val input = decoder as JsonDecoder
        val obj = input.decodeJsonElement() as? JsonObject ?: return emptyPatch
        return LivePlaybackPatch(
            queue = input.json.readField<LiveQueue>(obj, "queue")?.validated(),
            lyrics = input.json.readField<LiveLyricsTiming>(obj, "lyrics")?.validated(),
            volume = input.json.readField<Float>(obj, "volume")?.takeIf { it in 0f..1f },
        )
    }

    override fun serialize(encoder: Encoder, value: LivePlaybackPatch) {
        val output = encoder as JsonEncoder
        output.encodeJsonElement(
            buildJsonObject {
                value.queue?.validated()?.let { put("queue", output.json.encodeToJsonElement(it)) }
                value.lyrics?.validated()?.let { put("lyrics", output.json.encodeToJsonElement(it)) }
                value.volume?.takeIf { it in 0f..1f }?.let { put("volume", JsonPrimitive(it)) }
            },
        )
    }

    private inline fun <reified T> Json.readField(obj: JsonObject, key: String): T? =
        obj[key]?.let { runCatching { decodeFromJsonElement<T>(it) }.getOrNull() }
}

private fun LiveQueue.validated(): LiveQueue? {
    if (tracks.size > 200 || currentIndex !in -1..tracks.lastIndex) return null
    val cleanTracks = tracks.map { track ->
        if (track.id.isEmpty() || track.id.length > 1024 || track.title.length > 1024 ||
            track.artist.length > 1024 || track.source !in trackSources || track.durationMs !in 0..MAX_SAFE_INTEGER
        ) return null
        track.copy(
            album = track.album?.takeIf { it.length <= 1024 },
            thumbnailUrl = track.thumbnailUrl?.takeIf { it.length <= 8192 },
        )
    }
    return copy(tracks = cleanTracks)
}

private fun LiveLyricsTiming.validated(): LiveLyricsTiming? =
    takeIf { trackId.isNotEmpty() && trackId.length <= 1024 && offsetMs in -600_000.0..600_000.0 && tempoRatio in 0.25..4.0 }

/** One instance per negotiated socket. Calls are serialized by ConnectManager. */
internal class ConnectLiveSync private constructor(
    private val localPeerId: String,
    snapshot: LiveSyncSnapshot,
    initialState: PlaybackState,
) {
    private var revision = snapshot.revision
    private var sequence = 0L
    private var shared = snapshot.patch
    private var pending = emptyPatch
    private var observedQueue = initialState.liveQueue()
    private var observedVolume = initialState.volume
    private var observedLyrics: LiveLyricsTiming? = null
    private var lyricsControls: LocalLyricsControls? = null
    private var activeTrackId = initialState.currentTrack?.id

    val hasPending: Boolean get() = pending != emptyPatch

    fun observePlayback(state: PlaybackState, applied: LivePlaybackPatch = emptyPatch) {
        val queue = state.liveQueue()
        val trackId = state.currentTrack?.id
        if (trackId != activeTrackId) {
            activeTrackId = trackId
            observedLyrics = null
            lyricsControls = null
            pending = pending.copy(lyrics = null)
        }
        if (queue != observedQueue) {
            observedQueue = queue
            if (applied.queue == null) pending = pending.copy(queue = queue.validated()?.takeUnless { it == shared.queue })
        }
        if (state.volume != observedVolume) {
            observedVolume = state.volume
            if (applied.volume == null) pending = pending.copy(volume = state.volume.takeUnless { it == shared.volume })
        }
    }

    /** Returns true when an explicit local timing adjustment replaces the remote timing. */
    fun observeLyrics(timing: LiveLyricsTiming, controls: LocalLyricsControls, remote: LiveLyricsTiming?): Boolean {
        if (timing.trackId != activeTrackId || timing.validated() == null) return false
        val changedControls = lyricsControls?.let { it != controls } == true
        val changedTiming = observedLyrics != timing
        observedLyrics = timing
        lyricsControls = controls
        val hasRemote = remote?.trackId == timing.trackId
        if (hasRemote && !changedControls) return false
        if (changedTiming || changedControls) pending = pending.copy(lyrics = timing.takeUnless { it == shared.lyrics })
        return hasRemote && changedControls
    }

    fun accept(update: WsLiveSyncUpdateMessage): LivePlaybackPatch? {
        if (update.revision <= revision || update.revision > MAX_SAFE_INTEGER) return null
        revision = update.revision
        if (update.originPeerId == localPeerId || update.patch == emptyPatch) return null
        shared = shared.mergedWith(update.patch)
        pending = pending.withoutFieldsIn(update.patch)
        return update.patch
    }

    fun takePending(): WsLiveSyncMessage? {
        if (!hasPending) return null
        val patch = pending
        pending = emptyPatch
        shared = shared.mergedWith(patch)
        return WsLiveSyncMessage(sequence = ++sequence, patch = patch)
    }

    fun project(state: PlaybackState): PlaybackState =
        if (state.isActive) {
            state.copy(
                queue = shared.queue?.tracks ?: state.queue,
                currentIndex = shared.queue?.currentIndex ?: state.currentIndex,
                volume = shared.volume ?: state.volume,
            )
        } else {
            state
        }

    private fun PlaybackState.liveQueue() = LiveQueue(queue, currentIndex)

    companion object {
        fun negotiate(enabled: Boolean, snapshot: LiveSyncSnapshot?, initialState: PlaybackState): ConnectLiveSync? =
            snapshot?.takeIf { enabled && it.revision in 0..MAX_SAFE_INTEGER }
                ?.let { ConnectLiveSync(initialState.deviceId, it, initialState) }
    }
}

internal data class LocalLyricsControls(
    val clockOffsetMs: Int,
    val manualTempo: Float?,
    val automaticTempo: Boolean,
)
