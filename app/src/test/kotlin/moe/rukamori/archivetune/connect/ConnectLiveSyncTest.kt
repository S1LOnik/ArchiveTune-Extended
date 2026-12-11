package moe.rukamori.archivetune.connect

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ConnectLiveSyncTest {
    private val json = Json { encodeDefaults = true; ignoreUnknownKeys = true }
    private val first = ConnectTrack("dQw4w9WgXcQ", "First", "Artist", durationMs = 20_000)
    private val second = ConnectTrack("M7lc1UVf-VE", "Second", "Artist", source = "spotify")
    private val initial = PlaybackState("android", "Samsung", isActive = true, currentTrack = first, queue = listOf(first), currentIndex = 0)
    private val timing = LiveLyricsTiming(first.id, -125.5, 1.15, LiveLyricsTempoMode.LEVEL2)
    private val controls = LocalLyricsControls(0, null, true)

    @Test
    fun `desktop welcome and update decode with their wire field names`() {
        val welcome = json.decodeFromString<WsWelcomeMessage>(
            """
            {"type":"welcome","protocolVersion":1,"liveSync":{"revision":14,"patch":{
              "queue":{"tracks":[{"id":"dQw4w9WgXcQ","title":"First","artist":"Artist","source":"youtube","durationMs":20000}],"currentIndex":0},
              "lyrics":{"trackId":"dQw4w9WgXcQ","offsetMs":-125.5,"tempoRatio":1.15,"tempoMode":"level2"},
              "volume":0.4}}}
            """.trimIndent(),
        )
        assertEquals(LiveSyncSnapshot(14, LivePlaybackPatch(LiveQueue(listOf(first), 0), timing, .4f)), welcome.liveSync)
        val update = json.decodeFromString<WsLiveSyncUpdateMessage>(
            """{"type":"live_sync_update","revision":16,"originPeerId":"desktop","patch":{"volume":0}}""",
        )
        assertEquals(WsLiveSyncUpdateMessage(revision = 16, originPeerId = "desktop", patch = LivePlaybackPatch(volume = 0f)), update)
    }

    @Test
    fun `hello negotiates without raising the desktop protocol and patches omit absent fields and origin`() {
        val hello = json.parseToJsonElement(
            json.encodeToString(WsHelloMessage(deviceId = initial.deviceId, deviceName = initial.deviceName,
                state = initial, capabilities = ConnectCapabilities(liveSync = true))),
        ).jsonObject
        assertEquals("true", hello.getValue("capabilities").jsonObject.getValue("liveSync").toString())
        val wire = json.encodeToString(WsLiveSyncMessage(sequence = 1, patch = LivePlaybackPatch(lyrics = timing)))
        assertEquals(
            json.parseToJsonElement(
                """{"type":"live_sync","sequence":1,"patch":{"lyrics":{"trackId":"dQw4w9WgXcQ","offsetMs":-125.5,"tempoRatio":1.15,"tempoMode":"level2"}}}""",
            ),
            json.parseToJsonElement(wire),
        )
        assertEquals(timing, json.decodeFromString<WsLiveSyncMessage>(wire).patch.lyrics)
    }

    @Test
    fun `malformed fields do not discard valid siblings and wire values obey desktop limits`() {
        val patch = json.decodeFromString<LivePlaybackPatch>(
            """{"queue":{"tracks":[],"currentIndex":0},"lyrics":{"trackId":"track","offsetMs":5,"tempoRatio":1.2,"tempoMode":"invalid"},"volume":0.25}""",
        )
        assertEquals(LivePlaybackPatch(volume = .25f), patch)
        val invalid = LivePlaybackPatch(LiveQueue(List(201) { first }, 0), timing.copy(offsetMs = 600_001.0), 1.01f)
        assertEquals("{}", json.encodeToString(invalid))
        for (mode in LiveLyricsTempoMode.entries) {
            val valid = LivePlaybackPatch(LiveQueue(emptyList(), -1), timing.copy(tempoMode = mode, tempoRatio = .25), 0f)
            assertEquals(valid, json.decodeFromString<LivePlaybackPatch>(json.encodeToString(valid)))
        }
    }

    @Test
    fun `local queue lyrics and volume coalesce and sequences restart per socket`() {
        val sync = connect()
        sync.observePlayback(initial.copy(queue = listOf(first, second), volume = .7f))
        sync.observeLyrics(timing, controls, null)
        sync.observePlayback(initial.copy(queue = listOf(second, first), currentIndex = 1, volume = .5f))
        assertEquals(
            WsLiveSyncMessage(sequence = 1, patch = LivePlaybackPatch(LiveQueue(listOf(second, first), 1), timing, .5f)),
            sync.takePending(),
        )
        assertNull(sync.takePending())
        sync.observePlayback(initial.copy(queue = listOf(second, first), currentIndex = 1, volume = .6f))
        assertEquals(WsLiveSyncMessage(sequence = 2, patch = LivePlaybackPatch(volume = .6f)), sync.takePending())
        val reconnected = connect()
        reconnected.observePlayback(initial.copy(volume = .6f))
        assertEquals(1L, reconnected.takePending()?.sequence)
    }

    @Test
    fun `remote revision gaps are accepted and own duplicate and stale revisions are ignored`() {
        val sync = connect()
        val remote = LivePlaybackPatch(LiveQueue(listOf(second, first), 1), timing, .55f)
        assertEquals(remote, sync.accept(WsLiveSyncUpdateMessage(revision = 5, originPeerId = "desktop", patch = remote)))
        val projected = sync.project(initial)
        assertEquals(remote.queue?.tracks, projected.queue)
        assertEquals(1, projected.currentIndex)
        assertEquals(.55f, projected.volume)
        assertEquals(initial.copy(isActive = false), sync.project(initial.copy(isActive = false)))
        assertNull(sync.accept(WsLiveSyncUpdateMessage(revision = 7, originPeerId = "android", patch = LivePlaybackPatch(volume = .9f))))
        assertNull(sync.accept(WsLiveSyncUpdateMessage(revision = 6, originPeerId = "desktop", patch = LivePlaybackPatch(volume = .2f))))
        assertNull(sync.accept(WsLiveSyncUpdateMessage(revision = 5, originPeerId = "desktop", patch = remote)))
        assertEquals(.55f, sync.project(initial).volume)
    }

    @Test
    fun `applied queue rounded system volume and remote lyrics do not echo`() {
        val sync = connect()
        sync.observeLyrics(timing.copy(offsetMs = 20.0), controls, null)
        val remote = LivePlaybackPatch(LiveQueue(listOf(first, second), 0), timing, .52f)
        sync.accept(WsLiveSyncUpdateMessage(revision = 3, originPeerId = "desktop", patch = remote))
        val applied = initial.copy(queue = listOf(first, second), volume = .53333336f)
        sync.observePlayback(applied, remote)
        sync.observePlayback(applied)
        assertFalse(sync.observeLyrics(timing.copy(tempoRatio = 1.3), controls, timing))
        assertNull(sync.takePending())

        val manual = timing.copy(tempoMode = LiveLyricsTempoMode.MANUAL, tempoRatio = 1.2)
        assertTrue(sync.observeLyrics(manual, controls.copy(manualTempo = 1.2f), timing))
        assertEquals(LivePlaybackPatch(lyrics = manual), sync.takePending()?.patch)
        assertFalse(sync.observeLyrics(timing.copy(trackId = second.id), controls, null))
        assertNull(sync.takePending())
    }

    @Test
    fun `old desktop welcome and opt out retain standard Connect`() {
        val legacy = json.decodeFromString<WsWelcomeMessage>("""{"type":"welcome","protocolVersion":1}""")
        assertNull(ConnectLiveSync.negotiate(true, legacy.liveSync, initial))
        assertNull(ConnectLiveSync.negotiate(false, LiveSyncSnapshot(2, LivePlaybackPatch(volume = .4f)), initial))
        assertNull(ConnectLiveSync.negotiate(true, LiveSyncSnapshot(-1, LivePlaybackPatch()), initial))
        val hello = json.decodeFromString<WsHelloMessage>(
            """{"type":"hello","deviceId":"android","deviceName":"Samsung","state":{"deviceId":"android","deviceName":"Samsung"}}""",
        )
        assertFalse(hello.capabilities.liveSync)
    }

    private fun connect(): ConnectLiveSync =
        requireNotNull(ConnectLiveSync.negotiate(true, LiveSyncSnapshot(2, LivePlaybackPatch()), initial))
}
