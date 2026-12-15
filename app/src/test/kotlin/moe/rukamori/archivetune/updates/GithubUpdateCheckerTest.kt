package moe.rukamori.archivetune.updates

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

            val arm64 = requireNotNull(GithubUpdateChecker.parseRelease(release, prefersArm64 = true))
            assertEquals(tag.removePrefix("v"), arm64.version)
            assertEquals("Release notes", arm64.notes)
            assertEquals("$baseUrl/ArchiveTune-$tag-arm64-v8a.apk", arm64.apkUrl)
            assertEquals(
                "$baseUrl/ArchiveTune-$tag-universal.apk",
                GithubUpdateChecker.parseRelease(release, prefersArm64 = false)?.apkUrl,
            )
        }
        assertTrue(GithubUpdateChecker.isNewer("v16.6.6", "16.6.5"))
    }

    @Test
    fun selectsDashArm64BeforeUniversalAndHandlesUniversalOnlyAndEmptyAssets() {
        val v1676 = """
            {
              "tag_name": "v16.7.6",
              "body": "OTA fix",
              "assets": [
                {"name":"app-gms-mobile-arm64-release.apk","browser_download_url":"https://example.test/app-gms-mobile-arm64-release.apk"},
                {"name":"app-foss-mobile-universal-release.apk","browser_download_url":"https://example.test/app-foss-mobile-universal-release.apk"},
                {"name":"app-foss-mobile-arm64-release.apk","browser_download_url":"https://example.test/app-foss-mobile-arm64-release.apk"}
              ]
            }
        """.trimIndent()
        val arm64 = requireNotNull(GithubUpdateChecker.parseRelease(v1676, prefersArm64 = true))
        assertEquals("16.7.6", arm64.version)
        assertEquals("https://example.test/app-foss-mobile-arm64-release.apk", arm64.apkUrl)

        val nonArm64 = requireNotNull(GithubUpdateChecker.parseRelease(v1676, prefersArm64 = false))
        assertEquals("https://example.test/app-foss-mobile-universal-release.apk", nonArm64.apkUrl)

        val universalOnly = """
            {
              "tag_name": "v16.7.6",
              "assets": [
                {"name":"app-foss-mobile-armeabi-v7a-release.apk","browser_download_url":"https://example.test/app-foss-mobile-armeabi-v7a-release.apk"},
                {"name":"app-foss-mobile-universal-release.apk","browser_download_url":"https://example.test/app-foss-mobile-universal-release.apk"}
              ]
            }
        """.trimIndent()
        val fallbackUniversal = requireNotNull(GithubUpdateChecker.parseRelease(universalOnly, prefersArm64 = true))
        assertEquals("https://example.test/app-foss-mobile-universal-release.apk", fallbackUniversal.apkUrl)

        val emptyAssets = """
            {
              "tag_name": "v16.7.6",
              "assets": []
            }
        """.trimIndent()
        assertNull(GithubUpdateChecker.parseRelease(emptyAssets, prefersArm64 = true))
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
        assertNull(GithubUpdateChecker.parseRelease(release, prefersArm64 = true))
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
