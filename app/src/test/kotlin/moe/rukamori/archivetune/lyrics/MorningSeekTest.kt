package moe.rukamori.archivetune.lyrics

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MorningSeekTest {
    // Diagnostic only. Exercise the real parser and locate strict guards in Compose
    // callbacks that cannot be invoked by the host JVM without a player session.
    @Test
    fun diagnosticZeroTimestampSeekGuards() {
        val lrc = "[00:00.00]Start\n[00:04.00]Next"
        assertTrue(LyricsUtils.isLineSyncedLrc(lrc))
        val first = LyricsUtils.parseLyrics(lrc).first { it.text == "Start" }
        assertEquals(0L, first.time)
        val root = listOf(File("src/main"), File("app/src/main")).first { it.isDirectory }
        val components = root.resolve("kotlin/moe/rukamori/archivetune/ui/component")
        val blocked = listOf("LyricsV2.kt", "LyricsEnhanced.kt").flatMap { name ->
            components.resolve(name).readLines().mapIndexedNotNull { i, line ->
                if ("lyricsClick" in line && ("item.time > 0" in line || "line.start > 0" in line))
                    "$name:${i + 1}" else null
            }
        }
        assertTrue("Synced first line at 0 ms excluded by seek guards $blocked", blocked.isEmpty())
    }

    @Test
    fun diagnosticBrowseAcrossTrackChange() {
        // A retained composable, a different track and an offscreen active line.
        // List every reset site for review instead of asserting source formatting.
        val root = listOf(File("src/main"), File("app/src/main")).first { it.isDirectory }
        val components = root.resolve("kotlin/moe/rukamori/archivetune/ui/component")
        for (name in listOf("Lyrics.kt", "LyricsV2.kt", "LyricsEnhanced.kt", "LyricsSpicyMobile.kt")) {
            val lines = components.resolve(name).readLines()
            lines.forEachIndexed { index, line ->
                if ("isManualScrolling = false" in line || "internalManualScrolling = false" in line ||
                    "externalManualScrolling = isManualScrolling" in line || "ManualScrolling by remember" in line) {
                    println("$name:${index + 1} " + lines.subList(maxOf(0, index - 3), index + 1)
                        .joinToString(" ") { it.trim() })
                }
            }
        }
        val resumed = moe.rukamori.archivetune.ui.component.shouldResumeLyricsAutoFollowAfterSettle(
            isManualBrowseMode = true,
            isAutoScrollEnabled = true,
            isScrollInProgress = false,
            isSelectionModeActive = false,
            isActiveLineInFollowZone = false,
        )
        println("Settle restored follow without an explicit track reset: $resumed")
        assertTrue("Ordinary out-of-zone browsing must remain manual until explicitly reset", !resumed)
    }
}
