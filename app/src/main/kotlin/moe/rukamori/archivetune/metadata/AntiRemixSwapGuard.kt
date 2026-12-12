package moe.rukamori.archivetune.metadata

import java.text.Normalizer
import java.util.Locale

object AntiRemixSwapGuard {
    const val DURATION_TOLERANCE_MS = 2_000L

    data class Recording(val title: String, val artist: String, val durationMs: Long?)

    enum class Version(pattern: String) {
        ANTI_NIGHTCORE("anti\\s*nightcore"),
        NIGHTCORE("nightcore"),
        SPED_UP("(?:sped|speed)\\s*up"),
        SLOWED("slowed"),
        REVERB("reverb(?:ed)?"),
        REMIX("remix(?:ed|es)?"),
        RADIO_EDIT("radio\\s+edit"),
        EDIT("edit(?:ed|s)?"),
        VIP("v\\s*i\\s*p"),
        EXTENDED("extended"),
        PITCHED("pitched"),
        CHOPPED("chopped"),
        SCREWED("screwed"),
        MASHUP("mash\\s*up"),
        BOOTLEG("bootleg"),
        FLIP("flip"),
        EIGHT_D("8\\s*d"),
        LIVE("live"),
        ACOUSTIC("acoustic"),
        COVER("cover"),
        INSTRUMENTAL("instrumental"),
        KARAOKE("karaoke"),
        HARDSTYLE("hard\\s*style"),
        PHONK("phonk"),
        BASS_BOOSTED("bass\\s*boost(?:ed)?");

        // JavaScript's word boundaries in the desktop reference use ASCII word characters.
        internal val marker = Regex("(?<![a-z0-9_])(?:${pattern})(?![a-z0-9_])")
    }

    private val punctuation = Regex("[^\\p{L}\\p{N}]+")
    private val versionSeparator = Regex("""[()\[\]]|\s[-–—]\s""")
    private val namedMarker = Regex("""(?<![a-z0-9_])(?:remix|edit|live|bootleg|flip)(?![a-z0-9_])""")
    private val filler = Regex("""(?<![a-z0-9_])(?:radio edit|remix|edit|live|bootleg|flip|version|mix|by)(?![a-z0-9_])""")
    private val spaces = Regex("\\s+")
    private val isrcPattern = Regex("[A-Z]{2}[A-Z0-9]{3}[0-9]{7}")

    fun normalize(value: String): String =
        Normalizer.normalize(value, Normalizer.Form.NFKC).lowercase(Locale.ROOT).replace(punctuation, " ").trim()

    fun versionTokens(recording: Recording): Set<Version> {
        val text = normalize("${recording.title} ${recording.artist}")
        return Version.entries.filterTo(linkedSetOf()) { version ->
            val input = when (version) {
                Version.NIGHTCORE -> Version.ANTI_NIGHTCORE.marker.replace(text, "")
                Version.EDIT -> Version.RADIO_EDIT.marker.replaceFirst(text, "")
                else -> text
            }
            version.marker.containsMatchIn(input)
        }
    }

    private fun namedVersion(title: String): String =
        versionSeparator.split(Normalizer.normalize(title, Normalizer.Form.NFKC)).drop(1)
            .map(::normalize)
            .filter(namedMarker::containsMatchIn)
            .map { filler.replace(it, " ").replace(spaces, " ").trim() }
            .filter(String::isNotEmpty)
            .joinToString(" ")

    fun canSwap(requested: Recording, candidate: Recording): Boolean {
        val wanted = requested.durationMs?.takeIf { it > 0 } ?: return false
        val offered = candidate.durationMs?.takeIf { it > 0 } ?: return false
        return kotlin.math.abs(wanted - offered) <= DURATION_TOLERANCE_MS &&
            versionTokens(requested) == versionTokens(candidate) &&
            namedVersion(requested.title) == namedVersion(candidate.title)
    }

    fun normalizeIsrc(value: String?): String? =
        value?.filterNot { it == '-' || it.isWhitespace() || it == '\uFEFF' }
            ?.uppercase(Locale.ROOT)?.takeIf(isrcPattern::matches)

    fun exactIsrcMatches(requested: String?, candidate: String?): Boolean =
        normalizeIsrc(requested)?.let { it == normalizeIsrc(candidate) } == true
}
