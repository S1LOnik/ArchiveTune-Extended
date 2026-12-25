package moe.rukamori.archivetune.updates

import moe.rukamori.archivetune.BuildConfig

private val apkArchitectures = setOf("arm64", "armeabi", "x86", "x86_64", "universal")

private data class Candidate<T>(val asset: T, val matchingLabels: Int, val abiRank: Int)

/** Accept both Gradle variant filenames and the shorter names published by release CI. */
internal fun <T> selectUpdateApk(
    assets: Sequence<T>,
    supportedAbis: List<String>,
    name: (T) -> String,
): T? {
    val architectures = supportedAbis.map { it.substringBefore('-') }
    return assets.mapNotNull { asset ->
        val filename = name(asset).lowercase()
        if (!filename.endsWith(".apk") || "cleaner" in filename) return@mapNotNull null
        val parts = filename.removeSuffix(".apk").split('-')
        val distribution = parts.firstOrNull { it == "foss" || it == "gms" }
        val device = parts.firstOrNull { it == "mobile" || it == "tv" || it == "automotive" }
        if (distribution != null && distribution != BuildConfig.DISTRIBUTION) return@mapNotNull null
        if (device != null && device != BuildConfig.DEVICE) return@mapNotNull null
        val abi = parts.firstOrNull { it in apkArchitectures }
        val abiRank = when (abi) {
            null -> architectures.size + 1
            "universal" -> architectures.size
            else -> architectures.indexOf(abi).takeIf { it >= 0 } ?: return@mapNotNull null
        }
        Candidate(asset, listOfNotNull(distribution, device).size, abiRank)
    }.minWithOrNull(compareByDescending<Candidate<T>> { it.matchingLabels }.thenBy { it.abiRank })?.asset
}
