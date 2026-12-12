package moe.rukamori.archivetune.playback.automix

import org.junit.Assert.*
import org.junit.Test

class AutoSetTest {
    private fun track(bpm: Int, tonic: Int, cue: Boolean = true) = AutoMixAnalysis.unusable(180000).copy(
        bpm = bpm.toDouble(), energyCurve = listOf(0.7f),
        introKey = AutoMixKey(tonic, false), outroKey = AutoMixKey(tonic, false),
        mixInCandidatesMs = if (cue) listOf(1000L) else emptyList(), mixOutCandidatesMs = listOf(170000L),
    )

    @Test fun moodHarmonicsAndCues() {
        val pool = linkedMapOf(
            "focus" to track(85, 0), "clash" to track(86, 1),
            "no cue" to track(86, 0, false), "neighbor" to track(87, 7),
            "drive" to track(110, 0), "gym" to track(135, 0), "fast" to track(175, 0),
        )
        assertEquals(listOf("focus", "neighbor"), AutoSet.FOCUS.order(pool).take(2))
        assertFalse("fast" in AutoSet.FOCUS.order(pool))
        assertEquals("drive", AutoSet.DRIVE.order(pool).first())
        assertEquals("gym", AutoSet.WORKOUT.order(pool).first())
        assertEquals("fast", AutoSet.NIGHTCORE.order(pool).first())
        assertTrue(AutoSet.FOCUS.order(mapOf("unknown" to track(0, 0))).isEmpty())
    }

    @Test fun gainRespectsTruePeak() {
        assertEquals(0.501f, lufsGain(-8.0, -0.5)!!, 0.001f)
        assertEquals(1f, lufsGain(-24.0, -1.0)!!, 0.001f)
        assertNull(lufsGain(Double.NaN, null))
    }
}
