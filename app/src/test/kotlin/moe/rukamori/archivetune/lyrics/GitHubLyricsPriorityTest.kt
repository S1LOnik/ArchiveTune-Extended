/*
 * ArchiveTune (2026)
 * © Rukamori — github.com/rukamori
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package moe.rukamori.archivetune.lyrics

import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.preferencesOf
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import moe.rukamori.archivetune.constants.GithubLyricsEnabledKey
import moe.rukamori.archivetune.constants.deserializeLyricsProviderOrder
import moe.rukamori.archivetune.constants.PreferredLyricsProvider
import moe.rukamori.archivetune.constants.githubLyricsEnabled
import moe.rukamori.archivetune.db.entities.LyricsEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.net.SocketTimeoutException

class GitHubLyricsPriorityTest {
    @get:Rule val folder = TemporaryFolder()

    private val index = """{"schema_version":1,"keys":{}}""".encodeToByteArray()
    private val kugou = LyricsResult("Kugou", "[00:01.00]<00:01.00>Word <00:01.50>timings")

    @Test
    fun explicitOrderSurvivesSavingAndLegacyOrdersKeepGithubFirst() {
        val order = deserializeLyricsProviderOrder("LRCLIB,KUGOU,BETTER_LYRICS,GITHUB")
        assertEquals(PreferredLyricsProvider.LRCLIB, order.first())
        assertEquals(3, order.indexOf(PreferredLyricsProvider.GITHUB))
        assertEquals(PreferredLyricsProvider.GITHUB, deserializeLyricsProviderOrder("BETTER_LYRICS").first())
    }

    @Test
    fun providerOrderWinsRegardlessOfCompletionOrder() = runBlocking {
        val better = LyricsResult("BetterLyrics", "[00:01.00]Line")
        val first = CompletableDeferred<LyricsResult?>()
        val second = CompletableDeferred(kugou)
        val pinned = async(start = kotlinx.coroutines.CoroutineStart.UNDISPATCHED) { chooseProvider(2, false) { if (it == 0) first.await() else second.await() } }
        first.complete(better)
        assertEquals(better, pinned.await())
        assertEquals(kugou, chooseProvider(2, true) { listOf(better, kugou)[it] })
        assertEquals(kugou, chooseProvider(2, false) { listOf(null, kugou)[it] })
        val words = kugou.copy(providerName = "BetterLyrics")
        assertEquals(words, chooseProvider(2, true) { listOf(words, kugou)[it] })
    }

    @Test
    fun enabledByDefaultAndRespectsOptOut() {
        assertTrue(emptyPreferences().githubLyricsEnabled)
        assertFalse(preferencesOf(GithubLyricsEnabledKey to false).githubLyricsEnabled)
    }

    @Test
    fun mainIsTheOnlyRequestOnSuccess() = runBlocking {
        val refs = mutableListOf<String>()
        val result = GithubIndexCache(folder.root, this, { 0L }) { _, ref, _ ->
            refs.add(ref)
            GithubResponse(index, null)
        }.get("owner/repo")
        assertEquals("main", result?.ref)
        assertEquals(listOf("main"), refs)
    }

    @Test
    fun headIsOnlyTriedAfterMainFails() = runBlocking {
        val refs = mutableListOf<String>()
        val result = GithubIndexCache(folder.root, this, { 0L }) { _, ref, _ ->
            refs.add(ref)
            GithubResponse(index.takeIf { ref == "HEAD" }, null)
        }.get("owner/repo")
        assertEquals("HEAD", result?.ref)
        assertEquals(listOf("main", "HEAD"), refs)
    }

    @Test
    fun githubOnlyYieldsToWordsInKaraokeMode() = runBlocking {
        val github = LyricsResult("GitHub Lyrics", "[00:01.000]Line timings")
        assertTrue(LyricsUtils.hasWordSyncedLyrics(kugou.lyrics))
        assertFalse(LyricsUtils.hasWordSyncedLyrics(github.lyrics))
        assertEquals(github, chooseProvider(2, false) { if (it == 0) github else error("Pinned") })
        assertEquals(kugou, chooseProvider(2, true) { listOf(github, kugou)[it] })
        assertEquals(github, chooseProvider(2, true) { listOf(github, LyricsResult("Other", "[00:01.00]Line"))[it] })
    }

    @Test
    fun protectedRowsAreNeverUpgraded() {
        val github = LyricsResult("GitHub Lyrics", "[00:01.000]Line timings")
        val row = LyricsEntity("track", kugou.lyrics, providerName = kugou.providerName)
        assertTrue(row.canUpgradeToGithub(github))
        assertTrue(row.copy(providerName = github.providerName, lyrics = "[00:01.000]Stale").canUpgradeToGithub(github))
        assertFalse(row.copy(providerName = github.providerName, lyrics = github.lyrics).canUpgradeToGithub(github))
        assertFalse(row.copy(providerName = "Local Lyrics DB").canUpgradeToGithub(github))
        for (source in LyricsEntity.Source.entries.filter { it !in setOf(LyricsEntity.Source.REMOTE, LyricsEntity.Source.USER_SELECTION) }) {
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
        assertEquals(kugou, chooseProvider(2, true) { listOf(imported, kugou)[it] })
        assertEquals(imported, chooseProvider(2, false) { listOf(imported, kugou)[it] })
        assertEquals(kugou, chooseProvider(2, true) { listOf(null, kugou)[it] })
    }

    @Test
    fun upgradesKugouAndPreservesConcurrentEdits() {
        val result = LyricsResult(GITHUB_PROVIDER, "[00:01.00]Correct")
        val row = LyricsEntity("track", kugou.lyrics, providerName = "Kugou")
        val upgraded = requireNotNull(row.githubUpgrade(result))
        assertEquals(row.id, upgraded.id)
        assertEquals(result.lyrics, upgraded.lyrics)
        assertEquals(GITHUB_PROVIDER, upgraded.providerName)
        assertEquals(LyricsEntity.Source.REMOTE.value, upgraded.source)
        assertEquals(null, row.copy(source = LyricsEntity.Source.USER_SELECTION.value).githubUpgrade(result))
        for (provider in listOf("Whisper", LOCAL_PROVIDER)) {
            assertEquals(null, row.copy(providerName = provider).githubUpgrade(result))
        }
        val staleGithub = row.copy(providerName = GITHUB_PROVIDER, lyrics = "[00:01.00]Stale archive lyrics")
        val upgradedGithub = requireNotNull(staleGithub.githubUpgrade(result))
        assertEquals(result.lyrics, upgradedGithub.lyrics)
        assertEquals(null, row.copy(providerName = GITHUB_PROVIDER, lyrics = result.lyrics).githubUpgrade(result))
        assertEquals(null, row.copy(source = LyricsEntity.Source.USER_EDIT.value).githubUpgrade(result))
        assertEquals(null, row.githubUpgrade(kugou))
    }

    @Test
    fun coldTimeoutAndServerFailureAllowImmediateRetry() = runBlocking {
        var attempts = 0
        val cache = GithubIndexCache(folder.root, this, { 0L }) { _, _, _ ->
            when (++attempts) {
                1 -> throw SocketTimeoutException()
                2 -> GithubResponse(null, null)
                else -> GithubResponse(index, "v1")
            }
        }
        assertEquals(null, cache.get("owner/repo"))
        assertEquals("v1", cache.get("owner/repo")?.etag)
        assertEquals(3, attempts)
    }

    @Test
    fun cancellingColdCallerDoesNotCancelSharedDownload() = runBlocking {
        val started = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        var downloads = 0
        val cache = GithubIndexCache(folder.root, this, { 0L }) { _, _, _ ->
            downloads++
            started.complete(Unit)
            release.await()
            GithubResponse(index, "shared")
        }
        val caller = async { cache.get("owner/repo") }
        started.await()
        caller.cancelAndJoin()
        release.complete(Unit)
        assertEquals("shared", cache.get("owner/repo")?.etag)
        assertEquals(1, downloads)
    }

    @Test
    fun diskHitDoesNotWaitForConditionalRequestAndSurvives304() = runBlocking {
        val body = """{"schema_version":1,"keys":{"track":"bucket"}}""".encodeToByteArray()
        GithubIndexCache(folder.root, this, { 0L }) { _, _, _ ->
            GithubResponse(body, "v1")
        }.get("owner/repo")
        val release = CompletableDeferred<Unit>()
        val restored = GithubIndexCache(folder.root, this, { 0L }) { _, ref, etag ->
            assertEquals("main", ref)
            assertEquals("v1", etag)
            release.await()
            GithubResponse(null, null, notModified = true)
        }
        val hit = withTimeout(2_000L) { restored.get("owner/repo", keys = listOf("track")) }
        release.complete(Unit)
        assertEquals("bucket", hit?.value?.keys?.get("track"))
        assertEquals(hit, restored.get("owner/repo", keys = listOf("missing")))
    }

    @Test
    fun corruptCacheIsReplacedAndValidatorsAreScopedToRepository() = runBlocking {
        val first = GithubIndexCache(folder.root, this, { 0L }) { _, _, tag ->
            assertEquals(null, tag)
            GithubResponse(index, "v1")
        }
        first.get("owner/repo")
        folder.root.listFiles()!!.single().writeText("broken")
        val next = GithubIndexCache(folder.root, this, { 0L }) { _, _, tag ->
            assertEquals(null, tag)
            GithubResponse(index, "v2")
        }
        assertEquals("v2", next.get("owner/repo")?.etag)
        assertEquals("v2", next.get("other/repo")?.etag)
    }

    @Test
    fun indexedBucketFailureIsRetryableAndUpgradeMissesExpireWithIndex() {
        val snapshot = GithubIndex("main", LyricsDbIndex(1, mapOf("key" to "bucket")), null)
        repeat(2) {
            assertFalse(snapshot.confirmedAbsent("hit", listOf("key"), true, 0L))
        }
        assertTrue(snapshot.confirmedAbsent("missing", listOf("other"), true, 0L))
        assertTrue(snapshot.confirmedAbsent("missing", listOf("other"), true, 61_000L))
        val fresh = GithubIndex("main", LyricsDbIndex(1, mapOf("other" to "bucket")), null)
        assertFalse(fresh.confirmedAbsent("missing", listOf("other"), true, 61_000L))
    }

    @Test
    fun awaitFreshDetectsUpdatedBucketAndSyncedBucketTrackerInvalidatesOnHashChange() = runBlocking {
        val oldHash = "a".repeat(64)
        val newHash = "b".repeat(64)
        val oldBucket = "tracks/aa/$oldHash.json"
        val newBucket = "tracks/bb/$newHash.json"
        val oldBody = """{"schema_version":1,"keys":{"yt:N-F_V0-hXOI":"$oldBucket"}}""".encodeToByteArray()
        val newBody = """{"schema_version":1,"keys":{"yt:N-F_V0-hXOI":"$newBucket"}}""".encodeToByteArray()

        GithubIndexCache(folder.root, this, { 0L }) { _, _, _ ->
            GithubResponse(oldBody, "v1")
        }.get("owner/repo")

        val next = GithubIndexCache(folder.root, this, { 0L }) { _, _, etag ->
            assertEquals("v1", etag)
            GithubResponse(newBody, "v2")
        }
        val fresh = requireNotNull(next.awaitFresh("owner/repo"))
        assertEquals("v2", fresh.etag)
        assertEquals("yt:N-F_V0-hXOI" to newBucket, resolveGithubBucketMatch(fresh.value, listOf("yt:N-F_V0-hXOI")))

        val tracker = GithubSyncedBuckets(folder.newFile("buckets.dat"))
        tracker.put("owner/repo", "yt:N-F_V0-hXOI", oldBucket)
        assertEquals(oldBucket, tracker.get("owner/repo", "yt:N-F_V0-hXOI"))
        assertFalse(tracker.get("owner/repo", "yt:N-F_V0-hXOI") == newBucket)
        tracker.put("owner/repo", "yt:N-F_V0-hXOI", newBucket)

        val reloaded = GithubSyncedBuckets(trackerFile(folder))
        assertEquals(newBucket, reloaded.get("owner/repo", "yt:N-F_V0-hXOI"))
    }

    @Test
    fun staleBucketCacheRefreshesAndFallsBackOnlyWhenNotForced() = runBlocking {
        val stale = LyricsResult(GITHUB_PROVIDER, "[00:01.000]A potter like I'm 21")
        val fresh = LyricsResult(GITHUB_PROVIDER, "[00:01.000]Fixed lyrics")

        assertEquals(fresh, resolveGithubLyrics(false, { stale }, { true }) { fresh })
        assertEquals(stale, resolveGithubLyrics(false, { stale }, { true }) { null })
        assertEquals(null, resolveGithubLyrics(true, { stale }, { false }) { null })
    }

    @Test
    fun syncedBucketsIsBucketStaleDetectsHashUpdatesAndAvoidsUnmatchedKeyLoops() {
        val oldHash = "a".repeat(64)
        val newHash = "b".repeat(64)
        val otherHash = "c".repeat(64)
        val oldBucket = "tracks/aa/$oldHash.json"
        val newBucket = "tracks/bb/$newHash.json"
        val otherBucket = "tracks/cc/$otherHash.json"

        val tracker = GithubSyncedBuckets(folder.newFile("stale-buckets.dat"))
        val initialIndex = LyricsDbIndex(
            schemaVersion = 1,
            keys = mapOf("isrc:SKIP" to otherBucket, "yt:N-F_V0-hXOI" to oldBucket),
        )
        val lookupKeys = listOf("isrc:SKIP", "yt:N-F_V0-hXOI")

        // Unrecorded legacy cache entry invalidates once.
        assertTrue(tracker.isBucketStale("owner/repo", initialIndex, lookupKeys))

        // After recording the matched YouTube key, unchanged bucket stays fresh even if isrc was rejected.
        tracker.put("owner/repo", "yt:N-F_V0-hXOI", oldBucket)
        assertFalse(tracker.isBucketStale("owner/repo", initialIndex, lookupKeys))

        // Updated bucket hash in index.json invalidates immediately.
        val updatedIndex = LyricsDbIndex(
            schemaVersion = 1,
            keys = mapOf("isrc:SKIP" to otherBucket, "yt:N-F_V0-hXOI" to newBucket),
        )
        assertTrue(tracker.isBucketStale("owner/repo", updatedIndex, lookupKeys))
    }

    private fun trackerFile(rule: TemporaryFolder) = java.io.File(rule.root, "buckets.dat")
}
