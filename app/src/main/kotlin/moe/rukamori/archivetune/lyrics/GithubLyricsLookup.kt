package moe.rukamori.archivetune.lyrics

import moe.rukamori.archivetune.metadata.AntiRemixSwapGuard
import moe.rukamori.archivetune.metadata.AntiRemixSwapGuard.Recording
import java.text.Normalizer

// Keep the published hashes intact. Only probe alternate spellings after both original artist forms.
internal class GithubLyricsLookup(private val requested: LyricsDbTrack, primary: String? = null) {
    private val originals = listOfNotNull(
        requested,
        primary?.takeIf { it.isNotBlank() && it != requested.artist }?.let { requested.copy(artist = it) },
    )
    private val byKey = buildMap {
        for (track in originals + originals.flatMap { it.aliases() }) {
            for (key in track.lookupKeys()) putIfAbsent(key, track)
        }
    }
    val keys = byKey.keys.toList()

    fun accepts(key: String, candidate: LyricsDbTrack): Boolean {
        val track = byKey[key] ?: return false
        if (!key.startsWith("norm:")) return requested.accepts(key, candidate)
        // Always check the full, unedited metadata, even when using a primary artist or alias.
        return AntiRemixSwapGuard.canSwap(requested.recording(), candidate.recording()) &&
            track.accepts(key, candidate)
    }
}

private fun LyricsDbTrack.recording() = Recording(title, artist, durationMs)

private val spaces = Regex("""[\p{Z}\s]+""")
private val topic = Regex(""" +[-–—] +topic$""", RegexOption.IGNORE_CASE)
private val suffix = Regex("""^(.+?) *(?:\(([^()]+)\)|\[([^\[\]]+)\]| [-–—] (.+))$""")
private val prefix = Regex("""^(.+?) (?:[-–—]|\|) (.+)$""")
private val tempo = Regex(
    """(nightcore|(?:sped|speed)[ -]?up|slowed|reverb|remix)( *(?:[+&/]|and| ) *reverb)?""",
    RegexOption.IGNORE_CASE,
)

private fun String.cleanTypography() = Normalizer.normalize(this, Normalizer.Form.NFKC)
    .replace('’', '\'').replace('‘', '\'').replace('‑', '-').replace('‐', '-')
    .replace(spaces, " ").trim()

private fun LyricsDbTrack.aliases(): List<LyricsDbTrack> {
    val name = title.cleanTypography()
    val fullArtist = artist.cleanTypography()
    val performer = fullArtist.replace(topic, "").trim()
    if (durationMs <= 0 || !performer.any(Char::isLetterOrDigit)) return emptyList()
    val titles = linkedSetOf(name)
    fun addForms(base: String, label: String) {
        if (!base.any(Char::isLetterOrDigit)) return
        val match = tempo.matchEntire(label.trim()) ?: return
        val marker = match.groupValues[1].lowercase()
        val tag = if (marker.startsWith("spe")) "sped up" else marker
        val version = if (match.groups[2] != null) "$tag + reverb" else tag
        titles += "$base ($version)"
        titles += "$base [$version]"
        titles += "$base - $version"
        titles += "$version - $base"
        if (version == "sped up") titles += "$base (sped-up)"
    }
    suffix.matchEntire(name)?.destructured?.let { (base, round, square, dash) ->
        addForms(base.trim(), round + square + dash)
    }
    prefix.matchEntire(name)?.destructured?.let { (label, base) -> addForms(base.trim(), label) }
    return setOf(fullArtist, performer).flatMap { artistName ->
        titles.map { copy(title = it, artist = artistName, keys = emptyList()) }
    }.filterNot { it.title == title && it.artist == artist }
}
