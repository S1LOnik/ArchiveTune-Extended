package moe.rukamori.archivetune.lyrics

import org.junit.Assert.assertEquals
import org.junit.Test

class LrcDraftTest {
    @Test fun nudgesClampAndSerializeInTimeOrder() {
        val lines = listOf(LrcLine(59990, "Second").nudge(100), LrcLine(80, "First").nudge(-100), LrcLine(30, " "))
        assertEquals("[00:00.000]First\n[01:00.090]Second", lines.toLrc())
        val record = LyricsDbRecord(track = LyricsDbTrack("Song", "Artist", 95000, emptyList()), lrc = lines.toLrc())
        val encoded = LyricsDbJson.encode(record)
        assertEquals(1, encoded.lines().size)
        assertEquals(record, LyricsDbJson.decode(encoded.encodeToByteArray()))
    }
}
