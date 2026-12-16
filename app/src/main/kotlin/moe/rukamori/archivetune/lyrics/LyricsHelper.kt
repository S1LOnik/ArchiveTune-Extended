/*
 * ArchiveTune (2026)
 * © Rukamori — github.com/rukamori
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package moe.rukamori.archivetune.lyrics

import android.content.Context
import android.util.LruCache
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import dagger.Lazy
import moe.rukamori.archivetune.db.MusicDatabase
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.supervisorScope
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import moe.rukamori.archivetune.constants.githubLyricsEnabled
import moe.rukamori.archivetune.constants.LyricsProviderOrderKey
import moe.rukamori.archivetune.constants.PreferredLyricsProvider
import moe.rukamori.archivetune.constants.PrioritizeWordSyncedLyricsKey
import moe.rukamori.archivetune.constants.deserializeLyricsProviderOrder
import moe.rukamori.archivetune.db.entities.LyricsEntity
import moe.rukamori.archivetune.db.entities.LyricsEntity.Companion.LYRICS_NOT_FOUND
import moe.rukamori.archivetune.models.MediaMetadata
import moe.rukamori.archivetune.telegram.isTelegramMediaId
import moe.rukamori.archivetune.utils.isLocalMediaId
import moe.rukamori.archivetune.utils.NetworkConnectivityObserver
import moe.rukamori.archivetune.utils.dataStore
import moe.rukamori.archivetune.utils.get
import moe.rukamori.archivetune.utils.reportException
import javax.inject.Inject

class LyricsHelper
    @Inject
    constructor(
        @ApplicationContext private val context: Context,
        private val networkConnectivity: NetworkConnectivityObserver,
        private val githubLyrics: GitHubLyricsProvider,
        private val database: Lazy<MusicDatabase>,
    ) {
        private val baseProviders =
            listOf(
                LrcRedLyricsProvider,
                BiniLyricsProvider,
                BetterLyricsProvider,
                BetterLyricsPortatoProvider,
                YouLyPlusLyricsProvider,

                PaxSenixAppleMusicLyricsProvider,
                PaxSenixSpotifyLyricsProvider,
                PaxSenixMusixmatchLyricsProvider,

                SimpMusicLyricsProvider,

                UnisonLyricsProvider,

                LrcLibLyricsProvider,
                KuGouLyricsProvider,
                MegalobizLyricsProvider,

                AppleMusicAccountLyricsProvider,
                DeezerLyricsProvider,
                YouTubeSubtitleLyricsProvider,
                YouTubeLyricsProvider,

                MusixmatchExperimentalLyricsProvider,

                GeniusLyricsProvider,
            )

        private data class Recording(val id: String, val title: String, val artists: String, val album: String?, val duration: Int)
        private data class Lookup(
            val recording: Recording,
            val isrc: String?,
            val providers: List<String>,
            val karaoke: Boolean,
            val preferredOnly: Boolean,
            val archive: LyricsResult?,
            val cachedRowSignature: String?,
            val version: Int = 3,
        )

        private val cache = LruCache<Recording, List<LyricsResult>>(MAX_CACHE_SIZE)
        private val singleLyricsCache = LruCache<Lookup, LyricsResult>(MAX_CACHE_SIZE)

        suspend fun upgradeCachedLyrics(mediaMetadata: MediaMetadata, row: LyricsEntity) {
            if (row.id != mediaMetadata.id || !row.isRemoteUpgradeCandidate()) return
            val cachedHqVersion = githubLyrics.cachedHqVersionFor(row)
            if (row.providerName.isBlank() || row.providerName.contains("Whisper", ignoreCase = true)) {
                val prefs = context.dataStore.data.first()
                if (!prefs.githubLyricsEnabled) return
                val online = try {
                    networkConnectivity.isCurrentlyConnected()
                } catch (_: Exception) {
                    true
                }
                val upgradedResult = withTimeoutOrNull(GITHUB_TIMEOUT_MS) {
                    githubLyrics.upgradeResult(mediaMetadata, online)
                } ?: return
                if (!isMeaningfulLyrics(upgradedResult.lyrics) ||
                    !row.canUpgradeToGithub(upgradedResult, cachedHqVersion)
                ) return
                database.get().withTransaction {
                    if (getLyricsById(row.id) == row) {
                        upsert(LyricsEntity(row.id, upgradedResult.lyrics, providerName = upgradedResult.providerName))
                    }
                }
                githubLyrics.recordRoomUpgrade(row.id, upgradedResult.providerName, upgradedResult.hqVersion)
                invalidateCache(mediaMetadata.lyricsCacheKey)
                return
            }
            val karaoke = context.dataStore[PrioritizeWordSyncedLyricsKey] ?: false
            val result = getLyricsWithProvider(
                mediaMetadata = mediaMetadata,
                cachedRow = row,
                checkGithubUpdate = true,
            )
            if (!shouldReplaceCachedLyrics(row, result, cachedHqVersion)) return
            if ((context.dataStore[PrioritizeWordSyncedLyricsKey] ?: false) != karaoke) return
            database.get().withTransaction {
                if (getLyricsById(row.id) == row) upsert(LyricsEntity(row.id, result.lyrics, providerName = result.providerName))
            }
            githubLyrics.recordRoomUpgrade(row.id, result.providerName, result.hqVersion)
            invalidateCache(mediaMetadata.lyricsCacheKey)
        }

        suspend fun getLyrics(
            mediaMetadata: MediaMetadata,
            preferredProviderOnly: Boolean = false,
            forceRefresh: Boolean = false,
        ): String = getLyricsWithProvider(
            mediaMetadata = mediaMetadata,
            preferredProviderOnly = preferredProviderOnly,
            forceRefresh = forceRefresh,
        ).lyrics

        suspend fun getLyricsWithProvider(
            mediaMetadata: MediaMetadata,
            preferredProviderOnly: Boolean = false,
            forceRefresh: Boolean = false,
            cachedRow: LyricsEntity? = null,
            checkGithubUpdate: Boolean = false,
        ): LyricsResult {
            val prefs = context.dataStore.data.first()
            val prioritizeWordSynced = !preferredProviderOnly && prefs[PrioritizeWordSyncedLyricsKey] == true
            val order = deserializeLyricsProviderOrder(prefs[LyricsProviderOrderKey])
            val enabled = orderedProviders(order).filter { it.isEnabled(context) && supportsMediaId(it, mediaMetadata.id) }
            val archiveIndex = orderedProviders(order.takeWhile { it != PreferredLyricsProvider.GITHUB }, includeRest = false)
                .count { it in enabled }
            if (forceRefresh) invalidateCache(mediaMetadata.lyricsCacheKey)
            val online = try {
                networkConnectivity.isCurrentlyConnected()
            } catch (_: Exception) {
                true
            }
            val local = when {
                preferredProviderOnly && archiveIndex > 0 -> null
                !forceRefresh && !checkGithubUpdate && cachedRow != null && isGithubProvider(cachedRow.providerName) && prefs.githubLyricsEnabled ->
                    if (LyricsUtils.hasWordSyncedLyrics(cachedRow.lyrics)) {
                        LyricsResult(GITHUB_PROVIDER, cachedRow.lyrics)
                    } else {
                        githubLyrics.findLocal(mediaMetadata) ?: LyricsResult(GITHUB_PROVIDER, cachedRow.lyrics)
                    }
                checkGithubUpdate && !forceRefresh && prefs.githubLyricsEnabled ->
                    withTimeoutOrNull(GITHUB_TIMEOUT_MS) {
                        githubLyrics.upgradeResult(mediaMetadata, online)
                    } ?: githubLyrics.findLocal(mediaMetadata)?.let { cachedLocal ->
                        cachedLocal.copy(
                            hqVersion = maxOf(
                                cachedLocal.hqVersion,
                                cachedRow?.let(githubLyrics::cachedHqVersionFor) ?: 0,
                            ),
                        )
                    } ?: cachedRow?.takeIf { isGithubProvider(it.providerName) }?.let {
                        LyricsResult(GITHUB_PROVIDER, it.lyrics, hqVersion = githubLyrics.cachedHqVersionFor(it))
                    }
                else -> withTimeoutOrNull(GITHUB_TIMEOUT_MS) {
                    githubLyrics.findOrFetch(mediaMetadata, forceRefresh, online)
                }
            }
            val providers = enabled.map { it.name }.toMutableList()
            if (local != null) providers.add(archiveIndex, local.providerName)
            val key = Lookup(
                recording = mediaMetadata.lyricsCacheKey,
                isrc = mediaMetadata.isrc,
                providers = providers,
                karaoke = prioritizeWordSynced,
                preferredOnly = preferredProviderOnly,
                archive = local,
                cachedRowSignature = cachedRow?.let { "${it.providerName}:${it.source}:${it.updatedAt}:${it.lyrics.hashCode()}"},
            )
            if (!forceRefresh) {
                singleLyricsCache.get(key)?.let { cached ->
                    if (!prioritizeWordSynced || LyricsUtils.hasWordSyncedLyrics(cached.lyrics)) return cached
                }
            }
            if (!online) {
                val usableLocal = local?.takeIf { !prioritizeWordSynced || LyricsUtils.hasWordSyncedLyrics(it.lyrics) }
                return usableLocal ?: LyricsResult("", LYRICS_NOT_FOUND)
            }
            if (local != null && archiveIndex == 0 && (!prioritizeWordSynced || LyricsUtils.hasWordSyncedLyrics(local.lyrics))) {
                return local
            }
            if (local != null && checkGithubUpdate && cachedRow != null &&
                local.hqVersion >= 1 && cachedRow.canUpgradeToGithub(local, githubLyrics.cachedHqVersionFor(cachedRow))
            ) {
                return local
            }
            // Publish readable GitHub lines before waiting for karaoke. Compare the row
            // again inside the transaction so a concurrent edit always wins.
            val preview = if (local != null && isGithubProvider(local.providerName) && prioritizeWordSynced &&
                !forceRefresh && cachedRow == null && !LyricsUtils.hasWordSyncedLyrics(local.lyrics)
            ) {
                database.get().withTransaction {
                    replaceLyricsIfAbsentOrNotFound(mediaMetadata.id, local.lyrics, providerName = local.providerName)
                    getLyricsById(mediaMetadata.id)
                }?.takeIf { it.source == LyricsEntity.Source.REMOTE.value && isGithubProvider(it.providerName) && it.lyrics == local.lyrics }
            } else null
            val artist = mediaMetadata.artists.joinToString { it.name }
            val requests = enabled.map<LyricsProvider, suspend () -> LyricsResult?> { provider ->
                {
                    if (cachedRow?.providerName == provider.name) {
                        LyricsResult(provider.name, cachedRow.lyrics)
                    } else {
                        fetchProviderLyrics(provider, mediaMetadata, artist)?.let { LyricsResult(provider.name, it) }
                    }
                }
            }.toMutableList()
            if (local != null) requests.add(archiveIndex) { local }
            // A cached match already rules out every lower-ranked provider unless
            // we still need word timings.
            val cachedIndex = cachedRow?.let { providers.indexOf(it.providerName) } ?: -1
            val candidates = when {
                preferredProviderOnly -> requests.take(1)
                cachedRow != null && cachedIndex >= 0 &&
                    (!prioritizeWordSynced || LyricsUtils.hasWordSyncedLyrics(cachedRow.lyrics)) -> requests.take(cachedIndex + 1)
                else -> requests
            }
            val selected = fetchPriorityLyricsResult(candidates, prioritizeWordSynced)
                ?: (if (preferredProviderOnly) null else findTempoVariantLyrics(mediaMetadata))
                ?: return LyricsResult("", LYRICS_NOT_FOUND)
            singleLyricsCache.put(key, selected)
            if (preview != null && selected != local && context.dataStore[PrioritizeWordSyncedLyricsKey] == true) {
                database.get().withTransaction {
                    if (getLyricsById(preview.id) == preview) upsert(LyricsEntity(preview.id, selected.lyrics, providerName = selected.providerName))
                }
                githubLyrics.recordRoomUpgrade(preview.id, selected.providerName, selected.hqVersion)
            }
            return selected
        }

        suspend fun getAllLyrics(
            mediaId: String,
            songTitle: String,
            songArtists: String,
            songAlbum: String?,
            duration: Int,
            forceRefresh: Boolean = false,
            callback: (LyricsResult) -> Unit,
        ) {
            val cacheKey = Recording(mediaId, songTitle, songArtists, songAlbum, duration)
            if (forceRefresh) {
                invalidateCache(cacheKey)
            } else {
                cache.get(cacheKey)?.let { results ->
                    results.forEach(callback)
                    return
                }
            }

            val isNetworkAvailable =
                try {
                    networkConnectivity.isCurrentlyConnected()
                } catch (e: Exception) {
                    true
                }

            if (!isNetworkAvailable) {
                return
            }

            val allResult = mutableListOf<LyricsResult>()
            val providers = orderedProviders(deserializeLyricsProviderOrder(context.dataStore.data.first()[LyricsProviderOrderKey])).filter { it.isEnabled(context) }

            withContext(Dispatchers.IO) {
                supervisorScope {
                    providers.map { provider ->
                        async {
                            try {
                                withTimeoutOrNull(PROVIDER_TIMEOUT_MS) {
                                    provider.getAllLyrics(mediaId, songTitle, songArtists, songAlbum, duration) lyricsCallback@{ lyrics ->
                                        val normalizedLyrics = LyricsUtils.lyricsOrNotFound(lyrics)
                                        if (normalizedLyrics == LYRICS_NOT_FOUND) return@lyricsCallback
                                        val result = LyricsResult(provider.name, normalizedLyrics)
                                        synchronized(allResult) {
                                            allResult += result
                                        }
                                        callback(result)
                                    }
                                }
                            } catch (e: CancellationException) {
                                throw e
                            } catch (e: Exception) {
                                reportException(e)
                            }
                        }
                    }.forEach { it.await() }
                }
            }
            cache.put(cacheKey, allResult.toList())
        }

        private suspend fun fetchPriorityLyricsResult(
            requests: List<suspend () -> LyricsResult?>,
            prioritizeWordSynced: Boolean,
        ): LyricsResult? = supervisorScope {
            // Start concurrently, but consume in configured order under the same deadline.
            val jobs = requests.map { request ->
                async(Dispatchers.IO) { withTimeoutOrNull(PROVIDER_TIMEOUT_MS) { request() } }
            }
            try {
                chooseProvider(jobs.size, prioritizeWordSynced) { jobs[it].await() }
            } finally {
                jobs.forEach { it.cancel() }
            }
        }

        private suspend fun findTempoVariantLyrics(mediaMetadata: MediaMetadata): LyricsResult? {
            if (!LrcLibLyricsProvider.isEnabled(context) || mediaMetadata.isPodcast) return null
            val artist = mediaMetadata.artists.joinToString { it.name }
            return withTimeoutOrNull(PROVIDER_TIMEOUT_MS) {
                for (candidate in LyricsTempoScaler.originalLyricsQueries(mediaMetadata.title, artist)) {
                    // The original recording can have a different duration. The player aligns these lyrics to the variant.
                    val lyrics = LrcLibLyricsProvider
                        .getLyrics(mediaMetadata.id, candidate.title, candidate.artist, null, -1)
                        .getOrNull()
                    if (lyrics != null && isMeaningfulLyrics(lyrics)) {
                        return@withTimeoutOrNull LyricsResult(LrcLibLyricsProvider.name, lyrics)
                    }
                }
                null
            }
        }

        private suspend fun fetchProviderLyrics(
            provider: LyricsProvider,
            mediaMetadata: MediaMetadata,
            artist: String,
        ): String? =
            try {
                provider
                    .getLyrics(
                        mediaMetadata.id,
                        mediaMetadata.title,
                        artist,
                        mediaMetadata.album?.title,
                        mediaMetadata.duration,
                        mediaMetadata.isrc,
                    ).fold(
                        onSuccess = { lyrics ->
                            LyricsUtils.lyricsOrNotFound(lyrics).takeIf { it != LYRICS_NOT_FOUND }
                        },
                        onFailure = {
                            reportException(it)
                            null
                        },
                    )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                reportException(e)
                null
            }

        private fun orderedProviders(orderedEnums: List<PreferredLyricsProvider>, includeRest: Boolean = true): List<LyricsProvider> {
            val providerMap: Map<PreferredLyricsProvider, LyricsProvider> =
                mapOf(
                    PreferredLyricsProvider.LRC_RED to LrcRedLyricsProvider,
                    PreferredLyricsProvider.BINI_LYRICS to BiniLyricsProvider,
                    PreferredLyricsProvider.BETTER_LYRICS to BetterLyricsProvider,
                    PreferredLyricsProvider.BETTER_LYRICS_PORTATO to BetterLyricsPortatoProvider,
                    PreferredLyricsProvider.YOULY_PLUS to YouLyPlusLyricsProvider,
                    PreferredLyricsProvider.PAXSENIX to PaxSenixAppleMusicLyricsProvider,
                    PreferredLyricsProvider.PAXSENIX_SPOTIFY to PaxSenixSpotifyLyricsProvider,
                    PreferredLyricsProvider.PAXSENIX_MUSIXMATCH to PaxSenixMusixmatchLyricsProvider,
                    PreferredLyricsProvider.SIMP_MUSIC to SimpMusicLyricsProvider,

                    PreferredLyricsProvider.LRCLIB to LrcLibLyricsProvider,
                    PreferredLyricsProvider.KUGOU to KuGouLyricsProvider,
                    PreferredLyricsProvider.MEGALOBIZ to MegalobizLyricsProvider,

                    PreferredLyricsProvider.APPLE_MUSIC to AppleMusicAccountLyricsProvider,
                    PreferredLyricsProvider.UNISON to UnisonLyricsProvider,
                    PreferredLyricsProvider.MUSIXMATCH_EXPERIMENTAL to MusixmatchExperimentalLyricsProvider,
                    PreferredLyricsProvider.GENIUS to GeniusLyricsProvider,
                )
            val userOrdered = orderedEnums.mapNotNull { providerMap[it] }
            if (!includeRest) return userOrdered
            val rest = baseProviders.filterNot { it in userOrdered }
            return userOrdered + rest
        }

        private fun isMeaningfulLyrics(lyrics: String): Boolean = LyricsUtils.hasMeaningfulLyricsContent(lyrics)

        private fun supportsMediaId(
            provider: LyricsProvider,
            mediaId: String,
        ): Boolean {
            val isNonYouTubeId = mediaId.isTelegramMediaId() || mediaId.isLocalMediaId()
            if (!isNonYouTubeId) return true

            return provider !is YouTubeLyricsProvider &&
                provider !is YouTubeSubtitleLyricsProvider &&

                provider !is SimpMusicLyricsProvider
        }

        fun clearCache() {
            cache.evictAll()
            singleLyricsCache.evictAll()
        }

        suspend fun testAllProviders(): List<LyricsProviderTestResult> {
            val testTitle = "Shape of You"
            val testArtist = "Ed Sheeran"
            val testDuration = 233
            val testId = "test-ed-sheeran-shape-of-you"

            val enabled = baseProviders.filter { it.isEnabled(context) }
            return coroutineScope {
                enabled.map { provider ->
                    async(Dispatchers.IO) {
                        fun classify(result: Result<String>?): LyricsProviderTestOutcome =
                            when {
                                result == null -> LyricsProviderTestOutcome.TIMEOUT
                                result.isFailure -> LyricsProviderTestOutcome.FAILED
                                result.getOrNull().isNullOrBlank() ||
                                    result.getOrNull() == LYRICS_NOT_FOUND -> LyricsProviderTestOutcome.NO_MATCH
                                else -> LyricsProviderTestOutcome.OK
                            }

                        val outcome =
                            try {
                                val first =
                                    withTimeoutOrNull(PROVIDER_TEST_TIMEOUT_MS) {
                                        provider.getLyrics(testId, testTitle, testArtist, null, testDuration)
                                    }.let(::classify)
                                if (first == LyricsProviderTestOutcome.OK || first == LyricsProviderTestOutcome.NO_MATCH) {
                                    first
                                } else {
                                    val second =
                                        withTimeoutOrNull(PROVIDER_TEST_RETRY_TIMEOUT_MS) {
                                            provider.getLyrics(testId, testTitle, testArtist, null, testDuration)
                                        }.let(::classify)
                                    if (second == LyricsProviderTestOutcome.OK || second == LyricsProviderTestOutcome.NO_MATCH) {
                                        second
                                    } else {
                                        first
                                    }
                                }
                            } catch (_: CancellationException) {
                                throw CancellationException()
                            } catch (_: Throwable) {
                                LyricsProviderTestOutcome.FAILED
                            }
                        LyricsProviderTestResult(
                            providerName = provider.name,
                            outcome = outcome,
                        )
                    }
                }.awaitAll()
            }
        }

        private fun invalidateCache(cacheKey: Recording) {
            cache.remove(cacheKey)
            singleLyricsCache.snapshot().keys.filter { it.recording == cacheKey }.forEach { singleLyricsCache.remove(it) }
        }

        private val MediaMetadata.lyricsCacheKey: Recording
            get() = Recording(id, title, artists.joinToString { it.name }, album?.title, duration)

        companion object {
            private const val MAX_CACHE_SIZE = 16

            private const val GITHUB_TIMEOUT_MS = 35_000L
            private const val PROVIDER_TIMEOUT_MS = 8_000L

            private const val PROVIDER_TEST_TIMEOUT_MS = 12_000L

            private const val PROVIDER_TEST_RETRY_TIMEOUT_MS = 20_000L
        }
    }

internal suspend fun chooseProvider(count: Int, karaoke: Boolean, awaitResult: suspend (Int) -> LyricsResult?): LyricsResult? {
    var fallback: LyricsResult? = null
    for (index in 0 until count) {
        val match = awaitResult(index) ?: continue
        if (!karaoke || LyricsUtils.hasWordSyncedLyrics(match.lyrics)) return match
        if (fallback == null) fallback = match
    }
    return fallback
}

data class LyricsResult(
    val providerName: String,
    val lyrics: String,
    val hqVersion: Int = 0,
    val contentHash: String = "",
)

internal fun shouldReplaceCachedLyrics(
    row: LyricsEntity,
    result: LyricsResult,
    cachedHqVersion: Int = 0,
): Boolean {
    if (!row.isRemoteUpgradeCandidate() || !LyricsUtils.hasMeaningfulLyricsContent(result.lyrics)) return false
    val effectiveCached = cachedHqVersionFor(row, cachedHqVersion)
    if (isGithubProvider(result.providerName) && (result.hqVersion >= 1 || effectiveCached >= 1)) {
        val currentVersion = githubLyricsVersion(row.providerName)
        val changedContentAtSameVersion =
            result.hqVersion == currentVersion?.hqVersion && result.contentHash.isNotBlank() &&
                result.contentHash != currentVersion.contentHash
        if (result.hqVersion > effectiveCached || changedContentAtSameVersion) return true
        return result.hqVersion == effectiveCached &&
            !LyricsUtils.hasWordSyncedLyrics(row.lyrics) &&
            LyricsUtils.hasWordSyncedLyrics(result.lyrics)
    }
    return result.lyrics != row.lyrics || result.providerName != row.providerName
}

enum class LyricsProviderTestOutcome {
    OK,
    NO_MATCH,
    TIMEOUT,
    FAILED,
}

data class LyricsProviderTestResult(
    val providerName: String,
    val outcome: LyricsProviderTestOutcome,
)
