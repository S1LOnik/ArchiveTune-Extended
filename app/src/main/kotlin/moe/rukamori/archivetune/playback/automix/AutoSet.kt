package moe.rukamori.archivetune.playback.automix

import androidx.datastore.preferences.core.booleanPreferencesKey
import kotlin.math.abs
import kotlin.math.pow

internal val AutoLufsKey = booleanPreferencesKey("smartDjAutoLufs")

internal fun lufsGain(lufs: Double?, peak: Double?): Float? {
    if (lufs == null || !lufs.isFinite() || lufs !in -70.0..0.0) return null
    val gain = minOf(-14.0 - lufs, peak?.takeIf { it.isFinite() }?.let { -1.0 - it } ?: 0.0)
    return 10.0.pow(gain.coerceIn(-24.0, 6.0) / 20).toFloat()
}

internal enum class AutoSet(val title: String, val bpm: Int) {
    FOCUS("Focus", 85),
    DRIVE("Night Drive", 110),
    WORKOUT("Workout", 135),
    NIGHTCORE("Nightcore Energy", 175);

    fun order(tracks: Map<String, AutoMixAnalysis>): List<String> {
        val pool = tracks.filterValues { it.isUsable && abs(it.bpm - bpm) <= 20 }.toMutableMap()
        val result = mutableListOf<String>()
        while (pool.isNotEmpty() && result.size < 30) {
            val previous = tracks[result.lastOrNull()]
            val next = pool.minByOrNull { (_, track) ->
                val mood = abs(track.bpm - bpm)
                if (previous == null) mood else {
                    val harmonic = when {
                        previous.outroKey == null || track.introKey == null -> 6
                        previous.outroKey.isCompatibleWith(track.introKey) -> 0
                        else -> 15
                    }
                    val cues = if (previous.mixOutCandidatesMs.isNotEmpty() && track.mixInCandidatesMs.isNotEmpty()) 0 else 4
                    mood * 0.5 + abs(previous.bpm - track.bpm) + harmonic + cues
                }
            } ?: break
            result.add(next.key)
            pool.remove(next.key)
        }
        return result
    }
}
