/*
 * ArchiveTune (2026)
 * © Rukamori — github.com/rukamori
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package moe.rukamori.archivetune.playback.automix

import kotlin.math.PI
import kotlin.math.sin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AutoMixTransitionTest {
    private val current = AutoMixAnalysis(
        durationMs = 60_000,
        bpm = 120.0,
        beatIntervalMs = 500.0,
        beatConfidence = 0.9,
        downbeatPhaseMs = 100.0,
        audibleStartMs = 1_000,
        introEndMs = 3_000,
        outroStartMs = 42_000,
        contentEndMs = 59_000,
        finalFadeOnsetMs = 49_125,
        mixInCandidatesMs = listOf(700, 3_000),
        mixOutCandidatesMs = listOf(49_125),
        energyCurve = List(240) { if (it == 218) 0.0f else 0.4f },
        vocalActivity = List(240) { 0.1f },
        introKey = AutoMixKey(0, false),
        outroKey = AutoMixKey(0, false),
    )
    private val next = current.copy(
        downbeatPhaseMs = 50.0,
        audibleStartMs = 1_120,
        introEndMs = 1_120,
        mixInCandidatesMs = listOf(700, 1_120),
        introKey = AutoMixKey(9, true),
    )

    @Test
    fun camelotWheelAcceptsRelativeAndAdjacentKeys() {
        val c = AutoMixKey(0, false)
        val aMinor = AutoMixKey(9, true)
        assertEquals("8B", c.label)
        assertEquals("8A", aMinor.label)
        assertTrue(c.isCompatibleWith(c))
        assertTrue(c.isCompatibleWith(aMinor))
        assertTrue(c.isCompatibleWith(AutoMixKey(7, false)))
        assertTrue(AutoMixKey(4, false).isCompatibleWith(AutoMixKey(11, false)))
        assertFalse(c.isCompatibleWith(AutoMixKey(6, false)))
        assertFalse(c.isCompatibleWith(AutoMixKey(4, true)))
    }

    @Test
    fun detectsSeparateKeysFromPcmAndRejectsAmbiguousChroma() {
        assertNull(estimateAutoMixKey(DoubleArray(12) { 1.0 }))
        assertNull(estimateAutoMixKey(DoubleArray(12) { if (it == 0) 1.0 else 0.0 }))
        val rate = 11_025
        AutoMixChroma(rate).use { chroma ->
            for (note in listOf(60, 67, 64, 81, 60, 67)) {
                for (i in 0 until rate) {
                    val frequency = 440 * Math.pow(2.0, (note - 69) / 12.0)
                    val phase = 2 * PI * frequency * i / rate
                    chroma.push((0.42 * sin(phase) + 0.24 * sin(phase * 2) + 0.18 * sin(phase * 3)).toFloat(), true, false)
                }
            }
            assertEquals(AutoMixKey(0, false), chroma.introKey())
            assertNull(chroma.outroKey())
        }
    }

    @Test
    fun tempoMatchesDirectAndHalfDoubleReadsWithinBounds() {
        fun match(outgoing: Double, incoming: Double) = AutoMixTransition.matchingRate(
            current.copy(bpm = outgoing),
            next.copy(bpm = incoming),
        )
        assertEquals(0.88, match(88.0, 100.0)!!, 1e-9)
        assertEquals(1.12, match(112.0, 100.0)!!, 1e-9)
        assertEquals(1.0, match(120.0, 60.0)!!, 1e-9)
        assertEquals(1.0, match(90.0, 180.0)!!, 1e-9)
        assertNull(match(87.9, 100.0))
        assertNull(match(112.1, 100.0))
        assertNull(match(Double.NaN, 100.0))
        assertNull(AutoMixTransition.matchingRate(current.copy(beatConfidence = 0.44), next))
    }

    @Test
    fun cuesFollowBeatGridPhraseAndAudibleBounds() {
        val plan = AutoMixTransition.beatBlend(current, next, 60_000, 60_000, 10_000, 2_000)!!
        assertEquals(49_600L, plan.transitionStartMs)
        assertEquals(8_000L, plan.fadeMs)
        assertEquals(2_050L, plan.incomingCueMs)
        assertEquals(57_600L, plan.transitionEndMs)
        assertEquals(0.625, plan.bassSwapFraction, 1e-9)
        assertTrue(plan.transitionEndMs <= current.contentEndMs)
        assertTrue(plan.incomingCueMs >= next.audibleStartMs)

        val tight = AutoMixTransition.beatBlend(current, next, 58_000, 10_100, 10_000, 2_000)
        assertNotNull(tight)
        assertTrue(tight!!.incomingCueMs + tight.fadeMs <= 10_100 - AutoMixTransition.END_GUARD_MS)
    }

    @Test
    fun skipsBeatBlendForLateSeekMissingOutroShortTrackClashingKeysAndVocals() {
        fun blend(outgoing: AutoMixAnalysis = current, incoming: AutoMixAnalysis = next, position: Long = 10_000, duration: Long = 60_000) =
            AutoMixTransition.beatBlend(outgoing, incoming, 60_000, duration, position, 2_000)
        assertNull(blend(position = 53_000))
        assertNull(blend(outgoing = current.copy(outroAnalyzed = false)))
        assertNull(blend(duration = 1_800))
        assertNull(blend(incoming = next.copy(introKey = AutoMixKey(6, false))))
        assertNotNull(blend(incoming = next.copy(introKey = null)))
        assertNull(blend(current.copy(vocalActivity = List(240) { 0.95f }), next.copy(vocalActivity = List(240) { 0.95f })))
    }

    @Test
    fun transitionCurvesStayBoundedAndContinuous() {
        val rate = 1.10
        assertEquals(rate, AutoMixTransition.tempoRate(rate, 0.72), 1e-9)
        assertEquals(1.05, AutoMixTransition.tempoRate(rate, 0.86), 1e-9)
        assertEquals(1.0, AutoMixTransition.tempoRate(rate, 1.1), 1e-9)

        val (bassOutStart, bassInStart) = AutoMixTransition.bassCutoffs(0.0, 0.6)
        val (bassOutEnd, bassInEnd) = AutoMixTransition.bassCutoffs(1.0, 0.6)
        assertEquals(10.0, bassOutStart, 1e-9)
        assertEquals(220.0, bassInStart, 1e-9)
        assertEquals(bassInStart, bassOutEnd, 1e-9)
        assertEquals(bassOutStart, bassInEnd, 1e-9)
        val middle = AutoMixTransition.bassCutoffs(0.6, 0.6)
        assertEquals(middle.first, middle.second, 1e-9)
        assertTrue(AutoMixTransition.bassCutoffs(0.601, 0.6).first - middle.first < 3.0)
        val (lowPass, highPass) = AutoMixTransition.filterCutoffs(0.5)
        assertTrue(lowPass in 1_500.0..24_000.0)
        assertTrue(highPass in 10.0..600.0)
        assertEquals(1_500.0, AutoMixTransition.filterCutoffs(1.0).first, 1e-9)
        assertEquals(10.0, AutoMixTransition.filterCutoffs(1.0).second, 1e-9)
    }
}
