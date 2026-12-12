/*
 * ArchiveTune (2026)
 * © Rukamori — github.com/rukamori
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package moe.rukamori.archivetune.lyrics

import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.preferencesOf
import kotlinx.coroutines.runBlocking
import moe.rukamori.archivetune.constants.GithubLyricsEnabledKey
import moe.rukamori.archivetune.constants.githubLyricsEnabled
import moe.rukamori.archivetune.db.entities.LyricsEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GitHubLyricsPriorityTest {
    private val index = """{"schema_version":1,"keys":{}}""".encodeToByteArray()
    private val kugou = LyricsResult("Kugou", "[00:01.00]<00:01.00>Word <00:01.50>timings")

    @Test
    fun enabledByDefaultAndRespectsOptOut() {
        assertTrue(emptyPreferences().githubLyricsEnabled)
        assertFalse(preferencesOf(GithubLyricsEnabledKey to false).githubLyricsEnabled)
    }

    @Test
    fun mainIsTheOnlyRequestOnSuccess() = runBlocking {
        val refs = mutableListOf<String>()
        val result = loadGithubIndex {
            refs.add(it)
            index
        }
        assertEquals("main", result?.first)
        assertEquals(listOf("main"), refs)
    }

    @Test
    fun headIsOnlyTriedAfterMainFails() = runBlocking {
        val refs = mutableListOf<String>()
        val result = loadGithubIndex { ref ->
            refs.add(ref)
            index.takeIf { ref == "HEAD" }
        }
        assertEquals("HEAD", result?.first)
        assertEquals(listOf("main", "HEAD"), refs)
    }

    @Test
    fun syncedGithubBeatsWordSyncedKugou() = runBlocking {
        val github = LyricsResult("GitHub Lyrics", "[00:01.000]Line timings")
        assertTrue(LyricsUtils.hasWordSyncedLyrics(kugou.lyrics))
        assertFalse(LyricsUtils.hasWordSyncedLyrics(github.lyrics))
        assertEquals(github, selectLyrics(github, prioritizeWordSynced = true) { kugou })
    }

    @Test
    fun onlyAutomaticThirdPartyRowsAreUpgraded() {
        val github = LyricsResult("GitHub Lyrics", "[00:01.000]Line timings")
        val row = LyricsEntity("track", kugou.lyrics, providerName = kugou.providerName)
        assertTrue(row.canUpgradeToGithub(github))
        assertFalse(row.copy(providerName = "Local Lyrics DB").canUpgradeToGithub(github))
        assertFalse(row.copy(providerName = github.providerName).canUpgradeToGithub(github))
        for (source in LyricsEntity.Source.entries.filter { it != LyricsEntity.Source.REMOTE }) {
            assertFalse(row.copy(source = source.value).canUpgradeToGithub(github))
        }
    }

    @Test
    fun manualRefreshSkipsStoredLyricsEvenWhenFetchMisses() = runBlocking {
        val stale = LyricsResult("GitHub Lyrics", "[00:01.000]Old")
        val fresh = LyricsResult("GitHub Lyrics", "[00:01.000]New")
        assertEquals(stale, resolveGithubLyrics(false, { stale }) { error("Unexpected fetch") })
        assertEquals(fresh, resolveGithubLyrics(true, { error("Stale cache read") }) { fresh })
        assertEquals(null, resolveGithubLyrics(true, { stale }) { null })
    }

    @Test
    fun wordSyncStillAppliesOutsideGithub() = runBlocking {
        val imported = LyricsResult("Local Lyrics DB", "[00:01.000]Line timings")
        assertEquals(kugou, selectLyrics(imported, prioritizeWordSynced = true) { kugou })
        assertEquals(imported, selectLyrics(imported, prioritizeWordSynced = false) { kugou })
        assertEquals(kugou, selectLyrics(null, prioritizeWordSynced = true) { kugou })
    }
}
