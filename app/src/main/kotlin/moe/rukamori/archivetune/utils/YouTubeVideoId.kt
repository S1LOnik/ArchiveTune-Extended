package moe.rukamori.archivetune.utils

private val youtubeVideoId = Regex("""(?:[Yy][Tt]:\s*)?([A-Za-z0-9_-]{11})""")

// Connect may send a namespaced ID. Never take a substring of a different provider's ID.
internal fun youtubeVideoIdOrNull(id: String): String? =
    youtubeVideoId.matchEntire(id.trim())?.groupValues?.get(1)
