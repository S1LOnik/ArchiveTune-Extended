package moe.rukamori.archivetune.lyrics

import moe.rukamori.archivetune.db.entities.LyricsEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.file.Files

class GithubLyricsHqVersionTest {
    @Test
    fun `json decodes hq_version 4 and future 5 with unknown fields`() {
        val v4Json =
            """
            {
              "schema_version": 1,
              "hq_version": 4,
              "future_meta": "ignored",
              "track": {
                "title": "Track",
                "artist": "Artist",
                "duration_ms": 180000,
                "keys": ["yt:dQw4w9WgXcQ"]
              },
              "lrc": "[00:01.00]HQ v4"
            }
            """.trimIndent().encodeToByteArray()

        val v5Json =
            """
            {
              "schema_version": 1,
              "hq_version": 5,
              "track": {
                "title": "Track",
                "artist": "Artist",
                "duration_ms": 180000,
                "keys": ["yt:dQw4w9WgXcQ"]
              },
              "lrc": "[00:01.00]HQ v5"
            }
            """.trimIndent().encodeToByteArray()

        val legacyJson =
            """
            {
              "schema_version": 1,
              "track": {
                "title": "Track",
                "artist": "Artist",
                "duration_ms": 180000,
                "keys": ["yt:dQw4w9WgXcQ"]
              },
              "lrc": "[00:01.00]Legacy"
            }
            """.trimIndent().encodeToByteArray()

        assertEquals(4, LyricsDbJson.decode(v4Json).resolvedHqVersion)
        assertEquals(5, LyricsDbJson.decode(v5Json).resolvedHqVersion)
        assertEquals(0, LyricsDbJson.decode(legacyJson).resolvedHqVersion)
    }

    @Test
    fun `hq_version 4 replaces hq_version 3 and unversioned whisper lrclib or blank rows`() {
        val v4Result = LyricsResult(GITHUB_PROVIDER, "[00:01.00]HQ v4", hqVersion = 4)

        val v3GithubRow = LyricsEntity("song1", "[00:01.00]HQ v3", providerName = GITHUB_PROVIDER)
        val unversionedGithubRow = LyricsEntity("song1", "[00:01.00]Old GH", providerName = GITHUB_PROVIDER)
        val whisperRow = LyricsEntity("song1", "[00:01.00]Whisper", providerName = "Whisper")
        val lrclibRow = LyricsEntity("song1", "[00:01.00]LrcLib", providerName = "LrcLib")
        val blankProviderRow = LyricsEntity("song1", "[00:01.00]Unknown", providerName = "")

        assertTrue(v3GithubRow.canUpgradeToGithub(v4Result, cachedHqVersion = 3))
        assertNotNull(v3GithubRow.githubUpgrade(v4Result, cachedHqVersion = 3))
        assertTrue(shouldReplaceCachedLyrics(v3GithubRow, v4Result, cachedHqVersion = 3))

        assertTrue(unversionedGithubRow.canUpgradeToGithub(v4Result, cachedHqVersion = 0))
        assertTrue(shouldReplaceCachedLyrics(unversionedGithubRow, v4Result, cachedHqVersion = 0))

        // Even if trackedGithubHqVersion had a stale number, non-GitHub rows count as version 0.
        assertEquals(0, cachedHqVersionFor(whisperRow, trackedGithubHqVersion = 4))
        assertEquals(0, cachedHqVersionFor(lrclibRow, trackedGithubHqVersion = 4))
        assertTrue(whisperRow.canUpgradeToGithub(v4Result, cachedHqVersion = 4))
        assertTrue(lrclibRow.canUpgradeToGithub(v4Result, cachedHqVersion = 4))
        assertTrue(blankProviderRow.canUpgradeToGithub(v4Result, cachedHqVersion = 0))
        assertTrue(shouldReplaceCachedLyrics(lrclibRow, v4Result, cachedHqVersion = 4))
    }

    @Test
    fun `future hq_version 5 replaces hq_version 4 forward-compatibly`() {
        val v4Row = LyricsEntity("song1", "[00:01.00]HQ v4", providerName = GITHUB_PROVIDER)
        val v5Result = LyricsResult(GITHUB_PROVIDER, "[00:01.00]HQ v5", hqVersion = 5)

        assertTrue(v4Row.canUpgradeToGithub(v5Result, cachedHqVersion = 4))
        assertEquals("[00:01.00]HQ v5", v4Row.githubUpgrade(v5Result, cachedHqVersion = 4)?.lyrics)
        assertTrue(shouldReplaceCachedLyrics(v4Row, v5Result, cachedHqVersion = 4))
    }

    @Test
    fun `identical or lower hq_version stays cached cleanly without replacement`() {
        val v4Row = LyricsEntity("song1", "[00:01.00]HQ v4", providerName = GITHUB_PROVIDER)
        val sameV4Result = LyricsResult(GITHUB_PROVIDER, "[00:01.00]HQ v4", hqVersion = 4)
        val sameV4EditedText = LyricsResult(GITHUB_PROVIDER, "[00:01.00]HQ v4 alt", hqVersion = 4)
        val staleV3Result = LyricsResult(GITHUB_PROVIDER, "[00:01.00]HQ v3", hqVersion = 3)
        val unversionedResult = LyricsResult(GITHUB_PROVIDER, "[00:01.00]Legacy", hqVersion = 0)

        assertFalse(v4Row.canUpgradeToGithub(sameV4Result, cachedHqVersion = 4))
        assertNull(v4Row.githubUpgrade(sameV4Result, cachedHqVersion = 4))
        assertFalse(shouldReplaceCachedLyrics(v4Row, sameV4Result, cachedHqVersion = 4))

        assertFalse(v4Row.canUpgradeToGithub(sameV4EditedText, cachedHqVersion = 4))
        assertFalse(shouldReplaceCachedLyrics(v4Row, sameV4EditedText, cachedHqVersion = 4))

        assertFalse(v4Row.canUpgradeToGithub(staleV3Result, cachedHqVersion = 4))
        assertFalse(shouldReplaceCachedLyrics(v4Row, staleV3Result, cachedHqVersion = 4))

        assertFalse(v4Row.canUpgradeToGithub(unversionedResult, cachedHqVersion = 4))
        assertFalse(shouldReplaceCachedLyrics(v4Row, unversionedResult, cachedHqVersion = 4))
    }

    @Test
    fun `content hash busts same hq version cached row`() {
        val stale = LyricsEntity(
            "song1",
            "[00:01.00]old archive data",
            providerName = githubProviderName(7, "oldhash"),
        )
        val changed = LyricsResult(
            providerName = githubProviderName(7, "newhash"),
            lyrics = "[00:01.00]new archive data",
            hqVersion = 7,
            contentHash = "newhash",
        )
        assertTrue(stale.canUpgradeToGithub(changed, cachedHqVersion = 7))
        assertTrue(shouldReplaceCachedLyrics(stale, changed, cachedHqVersion = 7))
        assertEquals(GithubLyricsVersion(7, "oldhash"), githubLyricsVersion(stale.providerName))
        assertEquals(GithubLyricsVersion(7, "newhash"), githubLyricsVersion(changed.providerName))
    }

    @Test
    fun `user edits and local imports are never replaced by higher hq_version`() {
        val v5Result = LyricsResult(GITHUB_PROVIDER, "[00:01.00]HQ v5", hqVersion = 5)
        val userEditRow =
            LyricsEntity(
                id = "song1",
                lyrics = "[00:01.00]Edited",
                source = LyricsEntity.Source.USER_EDIT.value,
                providerName = GITHUB_PROVIDER,
            )
        val localDbRow =
            LyricsEntity(
                id = "song1",
                lyrics = "[00:01.00]Local",
                source = LyricsEntity.Source.REMOTE.value,
                providerName = "Local Lyrics DB",
            )

        assertFalse(userEditRow.isRemoteUpgradeCandidate())
        assertFalse(userEditRow.canUpgradeToGithub(v5Result, cachedHqVersion = 0))
        assertFalse(localDbRow.isRemoteUpgradeCandidate())
        assertFalse(localDbRow.canUpgradeToGithub(v5Result, cachedHqVersion = 0))
    }

    @Test
    fun `version tracker persists hq versions and manages recheck window`() {
        val dir = Files.createTempDirectory("gh-hq-versions").toFile()
        try {
            val file = dir.resolve("hq_versions.dat")
            val store = GithubLyricsVersions(file)

            assertEquals(0, store.getHqVersion("track1"))
            assertTrue(store.shouldBypassSyncedBucket("track1", nowMs = 1_000L))

            store.put("track1", hqVersion = 4, checkedAtMs = 1_000L)
            assertFalse(store.shouldBypassSyncedBucket("track1", nowMs = 2_000L))
            assertTrue(
                store.shouldBypassSyncedBucket(
                    "track1",
                    nowMs = 1_000L + GithubLyricsVersions.DEFAULT_RECHECK_INTERVAL_MS,
                ),
            )

            val reloaded = GithubLyricsVersions(file)
            assertEquals(4, reloaded.getHqVersion("track1"))
            assertFalse(reloaded.shouldBypassSyncedBucket("track1", nowMs = 2_000L))
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun `word-synced rows upgrade on newer content while preserving word-sync against line-only fallback`() {
        val staleWordSynced = "[00:01.00]<00:01.00>A <00:01.40>potter <00:01.80>like"
        val updatedWordSynced = "[00:01.00]<00:01.00>A <00:01.40>ball <00:01.80>er"
        val lineOnlyRemote = "[00:01.00]A baller like"

        assertFalse(shouldPreserveWordSyncedRow(true, staleWordSynced, updatedWordSynced))
        assertTrue(shouldPreserveWordSyncedRow(true, staleWordSynced, lineOnlyRemote))
        assertFalse(shouldPreserveWordSyncedRow(false, staleWordSynced, lineOnlyRemote))

        val cachedRow = LyricsEntity(
            id = "N-F_V0-hXOI",
            lyrics = staleWordSynced,
            providerName = githubProviderName(1, "oldhash"),
        )
        val refreshedResult = LyricsResult(
            providerName = githubProviderName(1, "newhash"),
            lyrics = updatedWordSynced,
            hqVersion = 1,
            contentHash = "newhash",
        )
        assertTrue(cachedRow.canUpgradeToGithub(refreshedResult, cachedHqVersion = 1))
        assertEquals(updatedWordSynced, cachedRow.githubUpgrade(refreshedResult, cachedHqVersion = 1)?.lyrics)
    }
}
