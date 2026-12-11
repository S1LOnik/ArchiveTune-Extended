/*
 * ArchiveTune (2026)
 * © Rukamori — github.com/rukamori
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package moe.rukamori.archivetune.playback.automix

import androidx.annotation.Keep

@Keep
object AutoMixPlanner {
    init {
        System.loadLibrary("archivetune_automix")
    }

    fun plan(
        current: AutoMixAnalysis?,
        next: AutoMixAnalysis?,
        currentTrack: AutoMixTrackInfo,
        nextTrack: AutoMixTrackInfo,
        positionMs: Long,
        fallbackFadeMs: Long,
        minFadeMs: Long,
        gaplessAlbum: Boolean,
        preferredStyle: String = "auto",
    ): AutoMixPlan {
        val canBlend = preferredStyle !in setOf("filter_ride", "equal_power", "gapless")
        if (!gaplessAlbum && canBlend && current?.isUsable == true && next?.isUsable == true) {
            AutoMixTransition.beatBlend(
                current, next, currentTrack.durationMs, nextTrack.durationMs, positionMs, minFadeMs,
            )?.let { return it }
        }
        val (curScalars, curMixIn, curMixOut, curEnergy, curVocal) = packAnalysis(current?.takeIf { it.outroAnalyzed })
        val (nxtScalars, nxtMixIn, nxtMixOut, nxtEnergy, nxtVocal) = packAnalysis(next)

        val raw = nativePlanWithStyle(
            curScalars = curScalars,
            curMixIn = curMixIn,
            curMixOut = curMixOut,
            curEnergy = curEnergy,
            curVocal = curVocal,
            nxtScalars = nxtScalars,
            nxtMixIn = nxtMixIn,
            nxtMixOut = nxtMixOut,
            nxtEnergy = nxtEnergy,
            nxtVocal = nxtVocal,
            currentDurationMs = currentTrack.durationMs,
            nextDurationMs = nextTrack.durationMs,
            positionMs = positionMs,
            fallbackFadeMs = fallbackFadeMs,
            minFadeMs = minFadeMs,
            gaplessAlbum = gaplessAlbum,
            preferredStyle = if (canBlend) "filter_ride" else preferredStyle,
        ) ?: return AutoMixPlan.fallback(
            minOf(fallbackFadeMs, currentTrack.durationMs).coerceAtLeast(0L),
            (currentTrack.durationMs - fallbackFadeMs).coerceAtLeast(0L),
            "native plan failed",
        )

        val nums = raw[0] as DoubleArray
        val reason = raw[1] as String

        val styleIndex = nums[0].toInt().coerceIn(0, AutoMixStyle.entries.size - 1)
        val style = AutoMixStyle.entries[styleIndex]

        val plan = AutoMixPlan(
            blocked = nums[11] > 0.5,
            reason = reason,
            style = style,
            transitionStartMs = nums[1].toLong(),
            transitionEndMs = nums[2].toLong(),
            fadeMs = nums[3].toLong(),
            incomingCueMs = nums[4].toLong(),
            incomingPlaybackRate = nums[5],
            bassSwap = nums[6] > 0.5,
            bassSwapFraction = nums[7],
            filterSweep = nums[8],
            vocalOverlap = nums[9],
            markerVisible = nums[10] > 0.5,
        )
        if (plan.style == AutoMixStyle.GAPLESS || plan.blocked) return plan
        val mediaEnd = (currentTrack.durationMs - AutoMixTransition.END_GUARD_MS).coerceAtLeast(0L)
        val currentEnd = current?.contentEndMs?.takeIf { it >= minFadeMs } ?: mediaEnd
        val end = minOf(plan.transitionEndMs, mediaEnd, currentEnd)
        val nextEnd = listOfNotNull(next?.contentEndMs, nextTrack.durationMs.takeIf { it > 0 })
            .filter { it > 0 }
            .minOrNull() ?: 0L
        val incomingRunway = if (nextEnd > 0) nextEnd - AutoMixTransition.END_GUARD_MS else Long.MAX_VALUE
        val confidence = maxOf(current?.beatConfidence ?: 0.0, next?.beatConfidence ?: 0.0)
        val guarded = if (canBlend && plan.style == AutoMixStyle.DJ_FILTER &&
            (confidence < 0.20 || plan.vocalOverlap > 0.65)
        ) {
            plan.copy(
                style = AutoMixStyle.EQUAL_POWER,
                reason = if (confidence < 0.20) "low beat confidence" else "vocal overlap",
                fadeMs = minOf(plan.fadeMs, fallbackFadeMs),
                filterSweep = 0.0,
            )
        } else {
            plan
        }
        val fade = minOf(guarded.fadeMs, end, incomingRunway).coerceAtLeast(0L)
        val maxCue = (incomingRunway - fade).coerceAtLeast(0L)
        val audibleStart = next?.audibleStartMs?.coerceAtLeast(0L) ?: 0L
        val cue = if (audibleStart <= maxCue && current?.outroAnalyzed != false) {
            guarded.incomingCueMs.coerceIn(audibleStart, maxCue)
        } else {
            0L
        }
        return guarded.copy(
            blocked = fade < minFadeMs,
            transitionStartMs = end - fade,
            transitionEndMs = end,
            fadeMs = fade,
            incomingCueMs = cue,
        )
    }

    private fun packAnalysis(analysis: AutoMixAnalysis?): PackedAnalysis {
        if (analysis == null) return PackedAnalysis(null, null, null, null, null)
        return PackedAnalysis(
            scalars = doubleArrayOf(
                analysis.durationMs.toDouble(),
                analysis.bpm,
                analysis.beatIntervalMs,
                analysis.beatConfidence,
                analysis.downbeatPhaseMs,
                analysis.audibleStartMs.toDouble(),
                analysis.introEndMs.toDouble(),
                analysis.outroStartMs.toDouble(),
                analysis.contentEndMs.toDouble(),
                analysis.finalFadeOnsetMs.toDouble(),
            ),
            mixIn = analysis.mixInCandidatesMs.toLongArray(),
            mixOut = analysis.mixOutCandidatesMs.toLongArray(),
            energy = analysis.energyCurve.toFloatArray(),
            vocal = analysis.vocalActivity.toFloatArray(),
        )
    }

    private class PackedAnalysis(
        val scalars: DoubleArray?,
        val mixIn: LongArray?,
        val mixOut: LongArray?,
        val energy: FloatArray?,
        val vocal: FloatArray?,
    ) {
        operator fun component1() = scalars
        operator fun component2() = mixIn
        operator fun component3() = mixOut
        operator fun component4() = energy
        operator fun component5() = vocal
    }

    @JvmStatic
    private external fun nativePlan(
        curScalars: DoubleArray?,
        curMixIn: LongArray?,
        curMixOut: LongArray?,
        curEnergy: FloatArray?,
        curVocal: FloatArray?,
        nxtScalars: DoubleArray?,
        nxtMixIn: LongArray?,
        nxtMixOut: LongArray?,
        nxtEnergy: FloatArray?,
        nxtVocal: FloatArray?,
        currentDurationMs: Long,
        nextDurationMs: Long,
        positionMs: Long,
        fallbackFadeMs: Long,
        minFadeMs: Long,
        gaplessAlbum: Boolean,
    ): Array<Any>?

    @JvmStatic
    private external fun nativePlanWithStyle(
        curScalars: DoubleArray?,
        curMixIn: LongArray?,
        curMixOut: LongArray?,
        curEnergy: FloatArray?,
        curVocal: FloatArray?,
        nxtScalars: DoubleArray?,
        nxtMixIn: LongArray?,
        nxtMixOut: LongArray?,
        nxtEnergy: FloatArray?,
        nxtVocal: FloatArray?,
        currentDurationMs: Long,
        nextDurationMs: Long,
        positionMs: Long,
        fallbackFadeMs: Long,
        minFadeMs: Long,
        gaplessAlbum: Boolean,
        preferredStyle: String,
    ): Array<Any>?
}
