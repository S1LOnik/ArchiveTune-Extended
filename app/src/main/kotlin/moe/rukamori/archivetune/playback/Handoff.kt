package moe.rukamori.archivetune.playback

import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import moe.rukamori.archivetune.connect.ConnectTrackResolver
import moe.rukamori.archivetune.connect.toMediaMetadata
import moe.rukamori.archivetune.extensions.toMediaItem
import moe.rukamori.archivetune.connect.WsHandoffMessage
import moe.rukamori.archivetune.connect.computeEffectivePositionMs

internal class HandoffLease(val request: WsHandoffMessage, val target: Boolean) {
    var phase = "prepare"
        private set
    var resumePosition: Long? = null
        private set

    fun saveSourcePosition(position: Long) {
        if (!target && phase == "commit") resumePosition = position
    }

    fun rollback(userPaused: Boolean = false): Long? {
        val restore = resumePosition.takeUnless { userPaused || phase == "started" }
        resumePosition = null
        phase = "rollback"
        return restore
    }

    fun matches(m: WsHandoffMessage) = m.transferId == request.transferId &&
        m.fromDeviceId == request.fromDeviceId && m.targetDeviceId == request.targetDeviceId &&
        m.startAtMs == request.startAtMs && m.expiresAtMs == request.expiresAtMs

    fun expired(now: Long) = now >= request.expiresAtMs ||
        (phase in listOf("prepare", "ready") && now >= request.startAtMs)

    fun advance(event: String, now: Long): Boolean {
        if (expired(now)) return false
        val valid = when (phase) {
            "prepare" -> event == "ready"
            "ready" -> event == "commit"
            "commit" -> event == "started" && now >= request.startAtMs
            else -> false
        }
        if (valid) phase = event
        return valid
    }

    companion object {
        fun accept(m: WsHandoffMessage, id: String, now: Long): HandoffLease? {
            if (m.phase != "prepare" || m.transferId.isBlank() || id.isBlank() ||
                m.fromDeviceId.isBlank() || m.targetDeviceId.isBlank() || m.fromDeviceId == m.targetDeviceId || id !in listOf(m.fromDeviceId, m.targetDeviceId) ||
                now >= m.startAtMs || m.startAtMs >= m.expiresAtMs || m.expiresAtMs - now > 10_000
            ) return null
            return HandoffLease(m, id == m.targetDeviceId)
        }
    }
}

// Confined to the player's application thread. The target holds a provisional
// lease until the coordinator echoes the renderer's started notification.
internal class Handoff(
    private val scope: CoroutineScope,
    private val player: ExoPlayer,
    private val now: () -> Long,
    private val send: (WsHandoffMessage) -> Unit,
    private val resolve: suspend (WsHandoffMessage) -> MediaItem?,
) {
    private var active: HandoffLease? = null
    private val seen = mutableMapOf<String, Long>()
    private var restore: (() -> Unit)? = null
    private var switched = false
    private var reported = false

    fun receive(m: WsHandoffMessage, id: String) {
        val time = now()
        seen.entries.removeAll { it.value <= time }
        if (m.phase == "prepare") {
            if (active != null || m.transferId in seen) return
            val lease = HandoffLease.accept(m, id, time) ?: return
            seen[m.transferId] = m.expiresAtMs
            active = lease
            switched = false
            reported = false
            scope.launch(Dispatchers.Main.immediate) {
                delay(m.startAtMs - time)
                if (active === lease && lease.phase != "commit") abort()
                delay(m.expiresAtMs - now())
                if (active === lease) abort()
            }
            if (lease.target) prepare(lease)
            else if (!player.isPlaying || player.currentMediaItem?.mediaId != m.snapshot?.currentTrack?.id) abort()
            return
        }
        val lease = active?.takeIf { it.matches(m) } ?: return
        if (lease.expired(time) || m.phase == "rollback") {
            abort(m.phase != "rollback")
            return
        }
        if (lease.target && m.phase == "ready") return
        if (m.phase == "started" && (!switched || (lease.target && !reported))) return
        if (!lease.advance(m.phase, time)) return
        when (m.phase) {
            "commit" -> scope.launch(Dispatchers.Main.immediate) {
                delay(m.startAtMs - now())
                if (active !== lease) return@launch
                if (lease.expired(now())) return@launch abort()
                switched = true
                if (lease.target) {
                    if (player.playbackState != Player.STATE_READY) return@launch abort()
                    player.play()
                } else {
                    if (!player.isPlaying || player.currentMediaItem?.mediaId != lease.request.snapshot?.currentTrack?.id)
                        return@launch abort()
                    lease.saveSourcePosition(player.currentPosition)
                    player.pause()
                }
            }
            "started" -> {
                active = null
                restore = null
            }
        }
    }

    private fun prepare(lease: HandoffLease) {
        val m = lease.request
        val state = m.snapshot ?: return abort()
        if (player.playWhenReady) return abort()
        scope.launch(Dispatchers.Main.immediate) {
            val item = runCatching { withContext(Dispatchers.IO) { resolve(m) } }.getOrNull()
            if (active !== lease) return@launch
            if (item == null || player.playWhenReady || lease.expired(now())) return@launch abort()
            val old = List(player.mediaItemCount, player::getMediaItemAt)
            val index = player.currentMediaItemIndex
            val position = player.currentPosition
            restore = {
                player.pause()
                if (old.isEmpty()) player.clearMediaItems()
                else player.setMediaItems(old, index, position)
            }
            val queue = mutableListOf<MediaItem>()
            var current = 0
            if (state.queue.getOrNull(state.currentIndex)?.id == state.currentTrack?.id && state.currentTrack != null) {
                for ((i, track) in state.queue.withIndex()) {
                    if (i == state.currentIndex) {
                        current = queue.size
                        queue.add(item)
                    } else if (track.source == "youtube" && ConnectTrackResolver.isValidYouTubeVideoId(track.id)) {
                        queue.add(track.toMediaMetadata().toMediaItem())
                    }
                }
            }
            if (queue.isEmpty()) queue.add(item)
            player.setMediaItems(queue, current, computeEffectivePositionMs(state, m.startAtMs, 0L))
            player.prepare()
            while (active === lease && player.playbackState != Player.STATE_READY) {
                if (player.playerError != null || lease.expired(now())) return@launch abort()
                delay(10)
            }
            if (active === lease && lease.advance("ready", now())) send(m.copy(phase = "ready", snapshot = null))
        }
    }

    fun advancing() {
        val lease = active ?: return
        if (lease.target && switched && !reported && !lease.expired(now()) && player.isPlaying) {
            reported = true
            send(lease.request.copy(phase = "started", snapshot = null))
        }
    }

    fun decoderFailed(): Boolean {
        if (active?.target != true) return false
        abort()
        return true
    }

    fun pausedByPlayer() {
        val lease = active ?: return
        if (lease.resumePosition == null && (!lease.target || switched)) userPaused()
    }

    fun userPaused() = abort(userPaused = true)

    fun rejected(id: String) {
        if (active?.request?.transferId == id) abort(false)
    }

    fun abort(notify: Boolean = true, userPaused: Boolean = false) {
        val lease = active ?: return
        active = null
        restore?.invoke()
        restore = null
        lease.rollback(userPaused)?.let {
            if (player.currentMediaItem?.mediaId == lease.request.snapshot?.currentTrack?.id) {
                player.seekTo(it)
                player.play()
            }
        }
        if (notify) send(lease.request.copy(phase = "rollback", snapshot = null))
    }
}
