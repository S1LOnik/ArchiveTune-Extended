package moe.rukamori.archivetune.updates

import moe.rukamori.archivetune.BuildConfig
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GithubUpdateCheckerTest {
    @Test
    fun checkerAndUpdateScreenUseExtendedReleases() {
        assertEquals(
            "https://api.github.com/repos/S1LOnik/ArchiveTune-Extended/releases/latest",
            GithubUpdateChecker.LatestReleaseUrl,
        )
        assertEquals("https://github.com/S1LOnik/ArchiveTune-Extended/releases", GithubUpdateChecker.ReleasesUrl)
    }

    @Test
    fun parsesExtendedReleaseAndSelectsApkForDevice() {
        for (tag in listOf("v16.6.5", "v16.6.6")) {
            val baseUrl = "https://github.com/S1LOnik/ArchiveTune-Extended/releases/download/$tag"
            val release = """
                {
                  "tag_name": "$tag",
                  "body": "Release notes",
                  "assets": [
                    {"name":"ArchiveTune-Cleaner.apk","browser_download_url":"$baseUrl/ArchiveTune-Cleaner.apk"},
                    {"name":"ArchiveTune-$tag-universal.apk","browser_download_url":"$baseUrl/ArchiveTune-$tag-universal.apk"},
                    {"name":"ArchiveTune-$tag-arm64-v8a.apk","browser_download_url":"$baseUrl/ArchiveTune-$tag-arm64-v8a.apk"}
                  ]
                }
            """.trimIndent()

            val arm64 = requireNotNull(GithubUpdateChecker.parseRelease(release, listOf("arm64-v8a")))
            assertEquals(tag.removePrefix("v"), arm64.version)
            assertEquals("Release notes", arm64.notes)
            assertEquals("$baseUrl/ArchiveTune-$tag-arm64-v8a.apk", arm64.apkUrl)
            assertEquals(
                "$baseUrl/ArchiveTune-$tag-universal.apk",
                GithubUpdateChecker.parseRelease(release, listOf("x86_64"))?.apkUrl,
            )
        }
        assertTrue(GithubUpdateChecker.isNewer("v16.6.6", "16.6.5"))
    }

    @Test
    fun selectsDashArm64BeforeUniversalAndHandlesUniversalOnlyAndEmptyAssets() {
        val variant = "${BuildConfig.DISTRIBUTION}-${BuildConfig.DEVICE}"
        val otherDistribution = if (BuildConfig.DISTRIBUTION == "foss") "gms" else "foss"
        val v1676 = """
            {
              "tag_name": "v16.7.6",
              "body": "OTA fix",
              "assets": [
                {"name":"app-$otherDistribution-${BuildConfig.DEVICE}-arm64-release.apk","browser_download_url":"https://example.test/app-$otherDistribution-${BuildConfig.DEVICE}-arm64-release.apk"},
                {"name":"app-$variant-universal-release.apk","browser_download_url":"https://example.test/app-$variant-universal-release.apk"},
                {"name":"app-$variant-arm64-release.apk","browser_download_url":"https://example.test/app-$variant-arm64-release.apk"}
              ]
            }
        """.trimIndent()
        val arm64 = requireNotNull(GithubUpdateChecker.parseRelease(v1676, listOf("arm64-v8a")))
        assertEquals("16.7.6", arm64.version)
        assertEquals("https://example.test/app-$variant-arm64-release.apk", arm64.apkUrl)

        val nonArm64 = requireNotNull(GithubUpdateChecker.parseRelease(v1676, listOf("x86_64")))
        assertEquals("https://example.test/app-$variant-universal-release.apk", nonArm64.apkUrl)

        val universalOnly = """
            {
              "tag_name": "v16.7.6",
              "assets": [
                {"name":"app-$variant-armeabi-v7a-release.apk","browser_download_url":"https://example.test/app-$variant-armeabi-v7a-release.apk"},
                {"name":"app-$variant-universal-release.apk","browser_download_url":"https://example.test/app-$variant-universal-release.apk"}
              ]
            }
        """.trimIndent()
        val fallbackUniversal = requireNotNull(GithubUpdateChecker.parseRelease(universalOnly, listOf("arm64-v8a")))
        assertEquals("https://example.test/app-$variant-universal-release.apk", fallbackUniversal.apkUrl)

        val emptyAssets = """
            {
              "tag_name": "v16.7.6",
              "assets": []
            }
        """.trimIndent()
        assertNull(GithubUpdateChecker.parseRelease(emptyAssets, listOf("arm64-v8a")))
    }

    @Test
    fun incompatibleVariantsAreSkippedEvenWhenNoExactMatchExists() {
        val otherDistribution = if (BuildConfig.DISTRIBUTION == "foss") "gms" else "foss"
        val otherDevice = if (BuildConfig.DEVICE == "mobile") "tv" else "mobile"
        val incompatible = listOf(
            "app-$otherDistribution-universal-release.apk",
            "app-$otherDevice-universal-release.apk",
            "ArchiveTune-arm64-v8a.apk",
            "ArchiveTune-x86_64.apk",
        )
        fun select(files: List<String>) = selectUpdateApk(files.asSequence(), listOf("x86")) { it }
        assertNull(select(incompatible))
        assertEquals("ArchiveTune-universal.apk", select(incompatible + "ArchiveTune-universal.apk"))
    }

    @Test
    fun releaseWithOnlyCleanerAndAssetsWithoutDownloadUrlsIsIgnored() {
        val release = """
            {
              "tag_name": "v16.6.6",
              "assets": [
                {"name":"ArchiveTune-Cleaner.apk","browser_download_url":"https://example.test/cleaner.apk"},
                {"name":"ArchiveTune-v16.6.6-universal.apk"}
              ]
            }
        """.trimIndent()
        assertNull(GithubUpdateChecker.parseRelease(release, listOf("arm64-v8a")))
    }

    @Test
    fun newerPatchIsDetected() {
        assertTrue(GithubUpdateChecker.isNewer("16.2.1", "16.2.0"))
    }

    @Test
    fun newerMinorBeatsHigherPatch() {
        assertTrue(GithubUpdateChecker.isNewer("16.3.0", "16.2.9"))
    }

    @Test
    fun comparesNumericallyNotLexicographically() {
        assertTrue(GithubUpdateChecker.isNewer("16.10.0", "16.9.0"))
        assertFalse(GithubUpdateChecker.isNewer("16.9.0", "16.10.0"))
    }

    @Test
    fun sameVersionIsNotNewer() {
        assertFalse(GithubUpdateChecker.isNewer("16.2.0", "16.2.0"))
    }

    @Test
    fun missingTrailingPartsAreTreatedAsZero() {
        assertFalse(GithubUpdateChecker.isNewer("16.2", "16.2.0"))
        assertTrue(GithubUpdateChecker.isNewer("16.2.1", "16.2"))
        assertFalse(GithubUpdateChecker.isNewer("16", "16.0.0"))
    }

    @Test
    fun olderVersionIsNotNewer() {
        assertFalse(GithubUpdateChecker.isNewer("16.1.3", "16.2.0"))
    }

    @Test
    fun preReleaseSuffixIsIgnored() {
        assertFalse(GithubUpdateChecker.isNewer("16.2.0-beta", "16.2.0"))
        assertTrue(GithubUpdateChecker.isNewer("16.3.0-rc1", "16.2.0"))
    }
}
