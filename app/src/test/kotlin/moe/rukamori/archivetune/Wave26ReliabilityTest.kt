package moe.rukamori.archivetune

import java.util.concurrent.Executors
import moe.rukamori.archivetune.connect.*
import moe.rukamori.archivetune.downloads.ExportPathTemplate
import moe.rukamori.archivetune.lyrics.*
import moe.rukamori.archivetune.playback.*
import moe.rukamori.archivetune.playback.automix.*
import moe.rukamori.archivetune.ui.component.computeLyricsLineBlurRadius
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class Wave26ReliabilityTest {
    @get:Rule val folder = TemporaryFolder()
    private val pinned = CacheCandidate("pin", 60, 1, protected = true, lastTouch = 1)
    private val next = CacheCandidate("next", 60, 1)

    @Test fun negativeCapCannotCreateSpaceAfterReservation() {
        assertTrue(planOffline(listOf(pinned, next), null, Long.MIN_VALUE).fetch.isEmpty())
    }

    @Test fun protectedSumCannotWrap() {
        val plan = planOffline(listOf(pinned, pinned.copy(id = "big", bytes = Long.MAX_VALUE)), null, 0)
        assertTrue("Protected size must stay positive, got ${plan.bytes}", plan.bytes > 0)
    }

    @Test fun stalePinCannotHideCachedBytes() {
        val plan = planOffline(listOf(pinned.copy(lastTouch = null), pinned.copy(protected = false), next), 1, 1)
        assertEquals(emptyList<CacheCandidate>(), plan.fetch)
    }

    @Test fun concurrentQuotaSnapshotsStayIndependent() {
        val gb = 1L shl 30
        val tracks = listOf(pinned, next.copy(bytes = gb - 1))
        val pool = Executors.newFixedThreadPool(3)
        try {
            val runs = (0..32).map { pool.submit<OfflinePlan> { planOffline(tracks, it % 3, gb) } }
            runs.forEachIndexed { i, future ->
                assertEquals(if (i % 3 == 2) gb else 1L, future.get().bytes)
            }
        } finally {
            pool.shutdownNow()
        }
    }

    @Test fun likedSurvivesOlderThanPlain() {
        val liked = next.copy(liked = true, lastTouch = 2)
        val plain = next.copy(id = "plain", lastTouch = 3)
        assertEquals(listOf("plain"), planOffline(listOf(plain, liked, pinned), 2, null).evict)
    }

    @Test fun fallbackKeepsSupplementaryLettersDistinct() {
        assertNotEquals(UnifiedHistoryCore.normalizeHistoryTrackKey("A𠀀", "X"),
            UnifiedHistoryCore.normalizeHistoryTrackKey("A𠀁", "X"))
    }

    @Test fun corruptTimestampCannotMergeDistantPlays() {
        val event = UnifiedPlayEvent(sourceId = "song")
        assertFalse(UnifiedHistoryCore.itemsMatchForDedup(event, event.copy(playedAtMs = Long.MIN_VALUE), 120000))
    }

    @Test fun fallbackRankingAndCodec() {
        assertFalse(ConnectCoreBridge.isNativeLoaded)
        val endpoints = listOf(ConnectEndpoint(host = "10.0.0.1"), ConnectEndpoint(host = "127.0.0.1"))
        assertEquals(rankConnectEndpoints(endpoints), ConnectCoreBridge.rankEndpoints(endpoints))
        val json = ConnectCoreBridge.nativeJsonCodec()
        assertTrue(runCatching { json.decodeFromString(PlaybackState.serializer(), "{}") }.isFailure)
        val state = PlaybackState("a", "A", shuffle = true, repeatMode = "all",
            queue = listOf(ConnectTrack("id", "song", "band")), currentIndex = 0)
        assertEquals(state, json.decodeFromString(PlaybackState.serializer(),
            json.encodeToString(PlaybackState.serializer(), state)))
        for (mode in 0..2) assertEquals(mode, mapWireToRepeatMode(mapRepeatModeToWire(mode)))
    }

    @Test fun pairingRejectsBooleanHost() {
        assertNull(parseConnectPairingInput("""{"host":true}"""))
    }

    @Test fun malformedPairingAndIndexVersion() {
        assertNull(parseConnectPairingInput("{"))
        assertNull(parseConnectPairingInput("""{"pin":"1234"}"""))
        fun index(version: Int) = LyricsDbJson.index("""{"schema_version":$version,"keys":{}}""".encodeToByteArray())
        assertEquals(1, index(1).schemaVersion)
        assertTrue(runCatching { index(2) }.isFailure)
    }

    @Test fun elapsedTimeCannotWrapToNegative() {
        val state = PlaybackState("a", "A", positionMs = Long.MAX_VALUE, isPlaying = true,
            currentTrack = ConnectTrack("id", "song", "band", durationMs = 5000))
        assertEquals(5000L, computeEffectivePositionMs(state, 1, 0))
    }

    @Test fun exportPreservesWholeCodePoints() {
        val name = ExportPathTemplate.sanitizeSegment("a".repeat(119) + "🎵")
        assertTrue("Truncated export must encode as UTF-8", Charsets.UTF_8.newEncoder().canEncode(name))
    }

    @Test fun exportFitsFilesystemByteLimit() {
        val name = ExportPathTemplate.sanitizeSegment("歌".repeat(100))
        assertTrue("Segment uses ${name.encodeToByteArray().size} bytes", name.encodeToByteArray().size <= 255)
    }

    @Test fun corruptQueueAndLegacyStateRecover() {
        val dir = folder.newFolder()
        dir.resolve(PersistentPlaybackStore.QUEUE_FILE).writeText("broken")
        dir.resolve(PersistentPlaybackStore.LEGACY_PLAYER_STATE_FILE).writeBytes(byteArrayOf(1))
        val store = PersistentPlaybackStore(dir)
        assertEquals(null to null, store.read().get())
        store.clear().get()
        assertTrue(dir.listFiles()!!.isEmpty())
    }

    @Test fun harmonyAndInvalidSpectrum() {
        assertTrue(AutoMixKey(0, false).isCompatibleWith(AutoMixKey(9, true)))
        assertNull(estimateAutoMixKey(DoubleArray(12) { Double.NaN }))
    }

    @Test fun normalizedLookupAndDifferentArtist() {
        val song = LyricsDbTrack("Café", "Artist", 60000, emptyList())
        assertEquals(song.signature(), song.copy(title = "CAFE\u0301").signature())
        val other = song.copy(artist = "Other")
        assertFalse(song.accepts(other.signature(), other))
    }

    @Test fun sortedLyricsAndManualBrowse() {
        val lines = LyricsUtils.parseLyrics("[00:03.00]Last\n[00:01.00]First\n[00:01.00]Again")
        assertEquals(1000L, lines.first().time)
        assertEquals("Last", lines[LyricsUtils.findCurrentLineIndex(lines, 3100, 0)].text)
        assertEquals(0f, computeLyricsLineBlurRadius(2, 1f, true, false, true, true,
            isManualBrowseMode = true, isUserScrolling = true), 0f)
        assertEquals(0L, LrcLine(1, "First").nudge(-100).time)
    }

    @Test fun descendingWordMarkersNeverProduceNegativeIntervals() {
        val line = LyricsUtils.parseLyrics("[00:01.00]<00:03.00>One <00:02.00>Two").single()
        assertTrue("Invalid intervals: ${line.words}", line.words.orEmpty().all { it.startTime <= it.endTime })
    }

    @Test fun nonnegativeListeningTimesCannotProduceNegativeStats() {
        val track = UnifiedPlayEvent(title = "Song", artist = "Band", durationMs = Long.MAX_VALUE, playedAtMs = 1)
        val stats = UnifiedHistoryCore.aggregateUnifiedStats(
            listOf(track, track.copy(playedAtMs = 2, durationMs = 1)), emptyList())
        assertTrue("Listening time was ${stats.totalListeningMs}", stats.totalListeningMs >= 0)
    }

    @Test fun welcomeKeepsUnknownVersionAndRejectsBrokenState() {
        val json = ConnectCoreBridge.nativeJsonCodec()
        fun welcome(raw: String) = json.decodeFromString(WsWelcomeMessage.serializer(), raw)
        assertEquals(1, welcome("{}").protocolVersion)
        assertEquals(99, welcome("""{"protocolVersion":99,"future":true}""").protocolVersion)
        assertTrue(runCatching { welcome("""{"states":{"a":{}}}""") }.isFailure)
    }

    @Test fun cacheSuffixAndTempoBoundaries() {
        assertEquals(7L..9L, ConnectLanCacheHelper.parseHttpRangeHeader("bytes=-3", 10))
        assertNull(ConnectLanCacheHelper.parseHttpRangeHeader("bytes=10-", 10))
        assertEquals(1.09, AutoMixTransition.tempoRate(1.09, 0.0), 0.00001)
        assertEquals(1.0, AutoMixTransition.tempoRate(1.09, 1.0), 0.00001)
    }

    @Test fun signedRangeIsNotADecimalByteOffset() {
        assertNull(ConnectLanCacheHelper.parseHttpRangeHeader("bytes=+1-3", 10))
    }
}
