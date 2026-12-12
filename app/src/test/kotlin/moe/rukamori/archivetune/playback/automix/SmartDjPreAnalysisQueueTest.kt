/*
 * ArchiveTune (2026)
 * © Rukamori — github.com/rukamori
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package moe.rukamori.archivetune.playback.automix

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SmartDjPreAnalysisQueueTest {
    @Test
    fun prioritizesDownloadsAndDeduplicatesCachedTracks() {
        assertEquals(listOf("recent", "older", "cached"), smartDjQueue(
            listOf("recent", "older", "recent"),
            listOf("older", "", "cached", " "),
        ))
        assertEquals(emptyList<String>(), smartDjQueue(emptyList(), emptyList()))
    }

    @Test
    fun pausesDuringPlaybackOrBatteryConstraints() {
        val idle = SmartDjConditions(playing = false, saver = false, low = false, charging = false, foreground = true)
        val background = idle.copy(foreground = false)
        assertNull(idle.pause)
        assertEquals(SmartDjAnalysisPhase.Waiting, background.pause)
        assertNull(background.copy(charging = true).pause)
        assertEquals(SmartDjAnalysisPhase.Playback, background.copy(charging = true, playing = true).pause)
        assertEquals(SmartDjAnalysisPhase.Battery, idle.copy(saver = true, charging = true).pause)
        assertEquals(SmartDjAnalysisPhase.Battery, idle.copy(low = true).pause)
    }

    @Test
    fun throttlesBetweenCpuBoundAnalysesAndAdvancesProgressForSkippedTracks() = runBlocking {
        val events = mutableListOf<String>()
        runSmartDjQueue(
            tracks = listOf("already saved", "first decode", "skip", "last decode"),
            throttle = { events += "wait" },
            progress = { events += "progress $it" },
        ) { track ->
            events += track
            track.endsWith("decode")
        }
        assertEquals(
            listOf("already saved", "progress 1", "first decode", "progress 2", "wait", "skip", "progress 3", "last decode", "progress 4"),
            events,
        )
    }

    @Test
    fun cancellationDuringPlaybackPauseDoesNotStartAnotherDecode() = runBlocking {
        val throttling = CompletableDeferred<Unit>()
        val completed = mutableListOf<Int>()
        val visited = mutableListOf<String>()
        val job = launch {
            runSmartDjQueue(listOf("first", "next"), throttle = {
                throttling.complete(Unit)
                awaitCancellation()
            }, progress = { completed += it }) {
                visited += it
                true
            }
        }
        throttling.await()
        job.cancelAndJoin()
        assertEquals(listOf("first"), visited)
        assertEquals(listOf(1), completed)
    }
}
