package moe.rukamori.archivetune.lyrics

import com.google.common.math.LongMath
import java.util.Locale

internal data class LrcLine(val time: Long, val text: String) {
    fun nudge(delta: Int) = copy(time = LongMath.saturatedAdd(time, delta.toLong()).coerceAtLeast(0))
    val timestamp get() = String.format(Locale.ROOT, "%02d:%02d.%03d", time / 60000, time / 1000 % 60, time % 1000)
}

internal fun List<LrcLine>.toLrc(): String =
    filter { it.text.isNotBlank() }.sortedBy { it.time }.joinToString("\n") {
        "[${it.timestamp}]${it.text.trim().replace(Regex("[\\r\\n]+"), " ")}"
    }

internal fun lrcDraft(raw: String): List<LrcLine> {
    val parsed = when {
        LyricsUtils.isTtml(raw) -> LyricsUtils.parseTtml(raw)
        LyricsUtils.isLineSyncedLrc(raw) -> LyricsUtils.parseLyrics(raw)
        else -> raw.lines().map { LyricsEntry(0, it) }
    }
    return parsed.filter { it.text.isNotBlank() }.map { LrcLine(it.time.coerceAtLeast(0), it.text) }
        .ifEmpty { listOf(LrcLine(0, "")) }
}
