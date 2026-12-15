package moe.rukamori.archivetune.updates

import android.os.Build
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import moe.rukamori.archivetune.BuildConfig
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit

/**
 * Checks the fork's GitHub releases for a newer APK.
 */
object GithubUpdateChecker {
    data class LatestRelease(
        val version: String,
        val apkUrl: String,
        val notes: String,
    )

    const val Repository = "S1LOnik/ArchiveTune-Extended"
    const val ReleasesUrl = "https://github.com/$Repository/releases"
    internal const val LatestReleaseUrl = "https://api.github.com/repos/$Repository/releases/latest"

    @Serializable
    private data class ReleaseResponse(
        @SerialName("tag_name") val tag: String = "",
        val body: String? = null,
        val assets: List<ReleaseAsset> = emptyList(),
    )

    @Serializable
    private data class ReleaseAsset(
        val name: String = "",
        @SerialName("browser_download_url") val downloadUrl: String = "",
    )

    private val json = Json { ignoreUnknownKeys = true }

    private val client: OkHttpClient =
        OkHttpClient
            .Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .build()

    suspend fun fetchLatest(): LatestRelease? =
        withContext(Dispatchers.IO) {
            runCatching {
                val request =
                    Request
                        .Builder()
                        .url(LatestReleaseUrl)
                        .header("Accept", "application/vnd.github+json")
                        .header("User-Agent", "ArchiveTune/${BuildConfig.VERSION_NAME}")
                        .build()
                client.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) return@runCatching null
                    parseRelease(response.body.string(), "arm64-v8a" in Build.SUPPORTED_ABIS)
                }
            }.getOrNull()
        }

    internal fun parseRelease(body: String, prefersArm64: Boolean): LatestRelease? {
        val release = json.decodeFromString<ReleaseResponse>(body)
        val version = release.tag.trim().removePrefix("v")
        if (version.isBlank()) return null
        val apks = release.assets.filter {
            it.name.endsWith(".apk", ignoreCase = true) &&
                !it.name.contains("cleaner", ignoreCase = true) &&
                it.downloadUrl.isNotBlank()
        }
        val distributionCandidates =
            apks.filter { it.name.contains("-${BuildConfig.DISTRIBUTION}-", ignoreCase = true) }
                .ifEmpty { apks }
        val candidates =
            distributionCandidates.filter { it.name.contains("-${BuildConfig.DEVICE}-", ignoreCase = true) }
                .ifEmpty { distributionCandidates }
        val preferred =
            candidates.firstOrNull { prefersArm64 && isArm64Asset(it.name) }
                ?: candidates.firstOrNull { it.name.contains("universal", ignoreCase = true) }
                ?: candidates.firstOrNull()
                ?: return null
        return LatestRelease(version, preferred.downloadUrl, release.body.orEmpty())
    }

    private fun isArm64Asset(name: String): Boolean =
        name.contains("arm64-v8a", ignoreCase = true) ||
            name.contains("-arm64-", ignoreCase = true) ||
            name.endsWith("-arm64.apk", ignoreCase = true)

    fun isNewer(
        latestVersion: String,
        currentVersion: String,
    ): Boolean {
        val latest = numericParts(latestVersion)
        val current = numericParts(currentVersion)
        val size = maxOf(latest.size, current.size)
        for (i in 0 until size) {
            val l = latest.getOrElse(i) { 0 }
            val c = current.getOrElse(i) { 0 }
            if (l != c) return l > c
        }
        return false
    }

    private fun numericParts(version: String): List<Int> =
        Regex("""\d+""").findAll(version.substringBefore('-')).map { it.value.toIntOrNull() ?: 0 }.toList()
}
