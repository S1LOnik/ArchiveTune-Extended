/*
 * ArchiveTune (2026)
 * © Rukamori — github.com/rukamori
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package moe.rukamori.archivetune.lyrics

import android.content.Context
import dagger.Lazy
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import moe.rukamori.archivetune.constants.GithubLyricsRepositoryKey
import moe.rukamori.archivetune.constants.PrioritizeWordSyncedLyricsKey
import moe.rukamori.archivetune.constants.LyricsProviderOrderKey
import moe.rukamori.archivetune.constants.PreferredLyricsProvider
import moe.rukamori.archivetune.constants.deserializeLyricsProviderOrder
import androidx.datastore.preferences.core.Preferences
import moe.rukamori.archivetune.constants.githubLyricsEnabled
import moe.rukamori.archivetune.db.MusicDatabase
import moe.rukamori.archivetune.db.entities.LocalLyricsKey
import moe.rukamori.archivetune.db.entities.LocalLyricsRecord
import moe.rukamori.archivetune.db.entities.LyricsEntity
import moe.rukamori.archivetune.metadata.AntiRemixSwapGuard
import moe.rukamori.archivetune.models.MediaMetadata
import moe.rukamori.archivetune.models.toMediaMetadata
import moe.rukamori.archivetune.spotify.SpotifyPlaybackResolver
import moe.rukamori.archivetune.utils.dataStore
import moe.rukamori.archivetune.utils.youtubeVideoIdOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.InputStream
import java.io.OutputStream
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class GitHubLyricsProvider @Inject constructor(
    @ApplicationContext private val context: Context,
    private val lazyDatabase: Lazy<MusicDatabase>,
) {
    private val database get() = lazyDatabase.get()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val fetchLock = Mutex()
    private val client = OkHttpClient.Builder()
        .callTimeout(25, TimeUnit.SECONDS)
        .readTimeout(25, TimeUnit.SECONDS)
        .connectTimeout(20, TimeUnit.SECONDS)
        .build()
    private val indexes by lazy {
        GithubIndexCache(
            directory = context.cacheDir.resolve("github-lyrics"),
            scope = scope,
            clock = android.os.SystemClock::elapsedRealtime,
        ) { repository, ref, etag ->
            readGithub(repository, ref, "index.json", LYRICS_INDEX_LIMIT, etag)
        }
    }
    private val syncedBuckets by lazy {
        GithubSyncedBuckets(context.cacheDir.resolve("github-lyrics-synced/buckets.dat"))
    }
    private val hqVersions by lazy {
        GithubLyricsVersions(context.filesDir.resolve("github-lyrics/hq_versions.dat"))
    }

    fun start(scope: CoroutineScope) {
        scope.launch(Dispatchers.IO) {
            context.dataStore.data.map { it.githubLyricsEnabled }.distinctUntilChanged().collectLatest { enabled ->
                if (!enabled) return@collectLatest
                var previous: Set<String>? = null
                database.likedSongIds().distinctUntilChanged().collect { ids ->
                    val baseline = previous
                    previous = ids.toSet()
                    if (baseline != null) {
                        for (id in ids) {
                            if (id !in baseline) quietly { database.getSongById(id)?.let { prefetch(it.toMediaMetadata()) } }
                        }
                    }
                }
            }
        }
        scope.launch(Dispatchers.IO) {
            context.dataStore.data
                .map { preferences ->
                    if (preferences.githubLyricsEnabled) {
                        preferences[GithubLyricsRepositoryKey] ?: DEFAULT_LYRICS_REPOSITORY
                    } else null
                }
                .distinctUntilChanged()
                .collectLatest { repository ->
                    if (repository != null && validLyricsRepository(repository)) {
                        // Warm the index once while the provider is enabled.
                        quietly { indexes.get(repository) }
                    }
                }
        }
    }

    private fun Preferences.archiveFirst() =
        deserializeLyricsProviderOrder(this[LyricsProviderOrderKey]).first() == PreferredLyricsProvider.GITHUB

    fun prefetch(metadata: MediaMetadata) {
        if (metadata.isPodcast) return
        scope.launch {
            quietly {
                val row = database.getLyricsById(metadata.id)
                if (row != null && row.lyrics != LyricsEntity.LYRICS_NOT_FOUND) {
                    upgrade(metadata, row)
                    return@quietly
                }
                val result = findOrFetch(metadata) ?: return@quietly
                if (!context.dataStore.data.first().archiveFirst()) return@quietly
                database.replaceLyricsIfAbsentOrNotFound(metadata.id, result.lyrics, providerName = result.providerName)
            }
        }
    }

    internal fun cachedHqVersionFor(row: LyricsEntity): Int =
        cachedHqVersionFor(row, hqVersions.getHqVersion(row.id))

    internal fun recordRoomUpgrade(
        trackId: String,
        providerName: String,
        hqVersion: Int,
    ) {
        if (isGithubProvider(providerName)) {
            hqVersions.put(trackId, hqVersion)
        } else {
            hqVersions.remove(trackId)
        }
    }

    suspend fun upgrade(metadata: MediaMetadata, row: LyricsEntity) = withContext(Dispatchers.IO) {
        if (metadata.isPodcast || row.id != metadata.id || !row.isRemoteUpgradeCandidate()) return@withContext
        quietly {
            val preferences = context.dataStore.data.first()
            val prioritizeWordSynced = preferences[PrioritizeWordSyncedLyricsKey] == true
            if (!preferences.githubLyricsEnabled || !preferences.archiveFirst()) return@quietly
            val result = fetch(metadata.id, lookup(metadata), forceRefresh = false, upgrade = true) ?: return@quietly
            if (shouldPreserveWordSyncedRow(prioritizeWordSynced, row.lyrics, result.lyrics)) return@quietly
            val latest = context.dataStore.data.first()
            val latestPrioritizeWordSynced = latest[PrioritizeWordSyncedLyricsKey] == true
            if (!latest.githubLyricsEnabled || !latest.archiveFirst() ||
                shouldPreserveWordSyncedRow(latestPrioritizeWordSynced, row.lyrics, result.lyrics) ||
                latest[GithubLyricsRepositoryKey] != preferences[GithubLyricsRepositoryKey]
            ) return@quietly
            database.withTransaction {
                // A user may have edited the lyrics while the request was in flight.
                getLyricsById(metadata.id)?.let { current ->
                    if (shouldPreserveWordSyncedRow(latestPrioritizeWordSynced, current.lyrics, result.lyrics)) {
                        return@let
                    }
                    current.githubUpgrade(result, cachedHqVersionFor(current))?.let { upgraded ->
                        upsert(upgraded)
                        recordRoomUpgrade(metadata.id, result.providerName, result.hqVersion)
                    }
                }
            }
        }
        Unit
    }

    suspend fun findLocal(metadata: MediaMetadata): LyricsResult? {
        if (metadata.isPodcast) return null
        return withContext(Dispatchers.IO) {
            quietly {
                val enabled = context.dataStore.data.first().githubLyricsEnabled
                find(lookup(metadata), enabled)
            }
        }
    }

    suspend fun upgradeResult(metadata: MediaMetadata, online: Boolean): LyricsResult? {
        if (metadata.isPodcast || !online) return null
        return withContext(Dispatchers.IO) {
            quietly {
                val enabled = context.dataStore.data.first().githubLyricsEnabled
                if (!enabled) return@quietly null
                fetch(metadata.id, lookup(metadata), forceRefresh = false, upgrade = true)
            }
        }
    }

    suspend fun findOrFetch(
        metadata: MediaMetadata,
        forceRefresh: Boolean = false,
        online: Boolean = true,
    ): LyricsResult? {
        if (metadata.isPodcast) return null
        return withContext(Dispatchers.IO) {
            quietly {
                val lookup = lookup(metadata)
                val enabled = context.dataStore.data.first().githubLyricsEnabled
                resolveGithubLyrics(
                    forceRefresh = forceRefresh,
                    cached = { find(lookup, enabled) },
                    isCacheStale = { enabled && online && isBucketStale(lookup) },
                ) {
                    if (enabled && online) fetch(metadata.id, lookup, forceRefresh) else null
                }
            }
        }
    }

    private suspend fun find(lookup: GithubLyricsLookup, enabled: Boolean): LyricsResult? =
        lookupCachedLyrics(lookup.keys, lookup::accepts) { key ->
            database.localLyricsRecord(key)?.let { row ->
                if (!enabled && row.provider == GITHUB_PROVIDER) return@let null
                val record = quietly { LyricsDbJson.decode(row.payload.encodeToByteArray()) } ?: return@let null
                row.provider to record
            }
        }

    private suspend fun lookup(metadata: MediaMetadata): GithubLyricsLookup {
        val track = identity(metadata, metadata.isrc ?: database.getTrackAuditBlocking(metadata.id)?.isrc)
        val primary = metadata.artists.firstOrNull()?.name
        return GithubLyricsLookup(track, primary)
    }

    private suspend fun isBucketStale(lookup: GithubLyricsLookup): Boolean {
        if (lookup.keys.isEmpty()) return false
        val repository = context.dataStore.data.first()[GithubLyricsRepositoryKey] ?: DEFAULT_LYRICS_REPOSITORY
        if (!validLyricsRepository(repository)) return false
        val index = indexes.awaitFresh(repository, force = false) ?: return false
        return syncedBuckets.isBucketStale(repository, index.value, lookup.keys)
    }

    private suspend fun fetch(
        trackId: String,
        lookup: GithubLyricsLookup,
        forceRefresh: Boolean,
        upgrade: Boolean = false,
    ): LyricsResult? {
        if (lookup.keys.isEmpty()) return null
        return fetchLock.withLock {
            val preferences = context.dataStore.data.first()
            if (!preferences.githubLyricsEnabled) return@withLock null
            val repository = preferences[GithubLyricsRepositoryKey] ?: DEFAULT_LYRICS_REPOSITORY
            if (!validLyricsRepository(repository)) return@withLock null
            val cached = if (!forceRefresh && !upgrade) find(lookup, enabled = true) else null
            val index = if (upgrade || forceRefresh || cached != null) {
                indexes.awaitFresh(repository, force = forceRefresh)
            } else {
                indexes.get(repository, force = false, keys = lookup.keys)
            } ?: return@withLock null
            if (cached != null && !forceRefresh && !upgrade &&
                !syncedBuckets.isBucketStale(repository, index.value, lookup.keys)
            ) {
                return@withLock cached
            }
            if (!forceRefresh && index.confirmedAbsent(trackId, lookup.keys, upgrade, android.os.SystemClock.elapsedRealtime())) {
                return@withLock null
            }
            var resolvedBucket: Pair<String, String>? = null
            val record = lookupGithubLyrics(
                index = index.value,
                keys = lookup.keys,
                accept = lookup::accepts,
                onMatched = { key, path -> resolvedBucket = key to path },
            ) { path ->
                readGithub(repository, index.ref, path, LYRICS_RECORD_LIMIT)?.bytes
            } ?: return@withLock null
            database.withTransaction { save(record, GITHUB_PROVIDER) }
            resolvedBucket?.let { (key, path) -> syncedBuckets.put(repository, key, path) }
            val resolvedHqVersion = record.resolvedHqVersion
            val contentHash = lyricsDigest(LyricsDbJson.encode(record).encodeToByteArray())
            hqVersions.recordRemoteVersionIfUnchangedRoom(trackId, resolvedHqVersion)
            LyricsResult(
                providerName = githubProviderName(resolvedHqVersion, contentHash),
                lyrics = record.toRenderableLyrics(),
                hqVersion = resolvedHqVersion,
                contentHash = contentHash,
            )
        }
    }

    private suspend fun readGithub(
        repository: String,
        ref: String,
        path: String,
        limit: Int,
        etag: String? = null,
    ): GithubResponse? = quietly {
        if (repository == DEFAULT_LYRICS_REPOSITORY) {
            val local = moe.rukamori.archivetune.playback.LanMirror.lyrics(context, path, limit)
            if (local != null && quietly {
                    if (path == "index.json") {
                        LyricsDbJson.index(local)
                        true
                    } else lyricsBucket(local) == path
                } == true) return@quietly GithubResponse(local, null)
        }
        val request = Request.Builder().url("https://raw.githubusercontent.com/$repository/$ref/$path")
            .apply { if (etag != null) header("If-None-Match", etag) }
            .build()
        // OkHttp's asynchronous call can be cancelled even while GitHub is stalled.
        val call = client.newCall(request)
        call.awaitBounded(limit)
    }

    suspend fun import(input: InputStream): Int = withContext(Dispatchers.IO) {
        database.withTransaction {
            LyricsDbJson.readJsonLines(input) { record ->
                currentCoroutineContext().ensureActive()
                save(record, LOCAL_PROVIDER)
                for (key in record.track.keys) {
                    val id = when {
                        key.startsWith("yt:") -> key.removePrefix("yt:")
                        key.startsWith("sp:") -> "spotify:track:${key.removePrefix("sp:")}"
                        else -> continue
                    }
                    if (getSongById(id) != null) replaceLyricsIfAbsentOrNotFound(id, record.toRenderableLyrics(), providerName = LOCAL_PROVIDER)
                }
            }
        }
    }

    suspend fun export(output: OutputStream): Int = withContext(Dispatchers.IO) {
        val writer = output.buffered()
        var size = 0L
        var count = 0
        val usedKeys = mutableSetOf<String>()
        fun write(record: LyricsDbRecord) {
            val line = (LyricsDbJson.encode(record) + "\n").encodeToByteArray()
            size += line.size
            require(size <= LYRICS_LIBRARY_LIMIT)
            writer.write(line)
            usedKeys.addAll(record.track.indexKeys())
            count++
        }
        database.withTransaction {
            var lastRecord = 0L
            while (true) {
                val rows = localLyricsExportPage(lastRecord)
                if (rows.isEmpty()) break
                for (row in rows) {
                    currentCoroutineContext().ensureActive()
                    write(LyricsDbJson.decode(row.payload.encodeToByteArray()))
                }
                lastRecord = rows.last().id
            }

            var lastSong = ""
            while (true) {
                val rows = cachedLyricsExportPage(lastSong)
                if (rows.isEmpty()) break
                for (row in rows) {
                    currentCoroutineContext().ensureActive()
                    val song = getSongById(row.id) ?: continue
                    val track = identity(song.toMediaMetadata(), getTrackAuditBlocking(row.id)?.isrc)
                    if (track.indexKeys().any { it in usedKeys }) continue
                    val record = LyricsDbRecord(track = track, lrc = row.lyrics)
                    if (runCatching { LyricsDbJson.encode(record) }.isSuccess) write(record)
                }
                lastSong = rows.last().id
            }
        }
        writer.flush()
        count
    }

    private suspend fun MusicDatabase.save(record: LyricsDbRecord, provider: String) {
        val existing = record.track.indexKeys().mapNotNull { key -> localLyricsRecord(key)?.let { key to it } }.toMap()
        val previous = existing.entries.firstOrNull { (key, row) ->
            val old = quietly { LyricsDbJson.decode(row.payload.encodeToByteArray()) } ?: return@firstOrNull false
            record.track.accepts(key, old.track)
        }?.value
        if (provider == GITHUB_PROVIDER && previous?.provider == LOCAL_PROVIDER) return
        val merged = if (previous != null) {
            val old = LyricsDbJson.decode(previous.payload.encodeToByteArray())
            record.copy(track = record.track.copy(keys = (old.track.keys + record.track.keys).distinct().sorted()))
        } else record
        val payload = LyricsDbJson.encode(merged)
        if (previous != null && previous.payload == payload && previous.provider == provider) return
        val keys = merged.track.indexKeys().filter { key ->
            val holder = existing[key] ?: localLyricsRecord(key)
            holder == null || holder.id == previous?.id
        }
        if (keys.isEmpty()) return
        if (previous != null) deleteLocalLyricsRecord(previous.id)
        val id = insertLocalLyricsRecord(LocalLyricsRecord(payload = payload, provider = provider))
        insertLocalLyricsKeys(keys.map { LocalLyricsKey(it, id) })
    }
}

internal const val LOCAL_PROVIDER = "Local Lyrics DB"
internal const val GITHUB_PROVIDER = "GitHub Lyrics"
private const val GITHUB_VERSION_SEPARATOR = "|"

internal data class GithubLyricsVersion(val hqVersion: Int, val contentHash: String)

internal fun githubProviderName(version: Int, contentHash: String): String =
    if (version <= 0 || contentHash.isBlank()) GITHUB_PROVIDER
    else "$GITHUB_PROVIDER$GITHUB_VERSION_SEPARATOR$version:$contentHash"

internal fun githubLyricsVersion(providerName: String): GithubLyricsVersion? {
    if (!providerName.startsWith(GITHUB_PROVIDER)) return null
    val suffix = providerName.removePrefix(GITHUB_PROVIDER).removePrefix(GITHUB_VERSION_SEPARATOR)
    val version = suffix.substringBefore(':').toIntOrNull() ?: return null
    val hash = suffix.substringAfter(':', "")
    return GithubLyricsVersion(version, hash)
}

internal fun isGithubProvider(providerName: String?): Boolean =
    providerName?.startsWith(GITHUB_PROVIDER) == true

internal fun LyricsEntity.isRemoteUpgradeCandidate(): Boolean =
    source == LyricsEntity.Source.REMOTE.value &&
        !providerName.startsWith("Local", ignoreCase = true)

internal fun LyricsEntity.isGithubCandidate(): Boolean =
    isRemoteUpgradeCandidate() &&
        !providerName.contains("Whisper", ignoreCase = true)

internal fun cachedHqVersionFor(
    row: LyricsEntity,
    trackedGithubHqVersion: Int,
): Int =
    if (isGithubProvider(row.providerName) && row.lyrics != LyricsEntity.LYRICS_NOT_FOUND) {
        trackedGithubHqVersion.coerceAtLeast(0)
    } else {
        0
    }

internal fun LyricsEntity.canUpgradeToGithub(
    result: LyricsResult,
    cachedHqVersion: Int = 0,
): Boolean {
    if (!isRemoteUpgradeCandidate() || !isGithubProvider(result.providerName)) return false
    val effectiveCachedHqVersion = cachedHqVersionFor(this, cachedHqVersion)
    val remoteHqVersion = result.hqVersion.coerceAtLeast(0)
    val currentVersion = githubLyricsVersion(providerName)
    val resultHash = result.contentHash
    val sameHqVersionChangedContent =
        currentVersion != null && remoteHqVersion == currentVersion.hqVersion &&
            resultHash.isNotBlank() && resultHash != currentVersion.contentHash
    if (remoteHqVersion >= 1) {
        if (remoteHqVersion > effectiveCachedHqVersion || sameHqVersionChangedContent) return true
        return remoteHqVersion == effectiveCachedHqVersion &&
            isGithubCandidate() &&
            !LyricsUtils.hasWordSyncedLyrics(lyrics) &&
            LyricsUtils.hasWordSyncedLyrics(result.lyrics)
    }
    if (effectiveCachedHqVersion >= 1) return false
    return isGithubCandidate() && result.lyrics != lyrics
}

internal fun LyricsEntity.githubUpgrade(
    result: LyricsResult,
    cachedHqVersion: Int = 0,
): LyricsEntity? =
    if (canUpgradeToGithub(result, cachedHqVersion)) {
        LyricsEntity(id, result.lyrics, providerName = result.providerName)
    } else null

internal fun shouldPreserveWordSyncedRow(
    prioritizeWordSynced: Boolean,
    existingLyrics: String,
    candidateLyrics: String,
): Boolean =
    prioritizeWordSynced &&
        LyricsUtils.hasWordSyncedLyrics(existingLyrics) &&
        !LyricsUtils.hasWordSyncedLyrics(candidateLyrics)

internal fun GithubSyncedBuckets.isBucketStale(
    repository: String,
    index: LyricsDbIndex,
    keys: List<String>,
): Boolean {
    var hasRecordedKey = false
    for (key in keys) {
        val recorded = get(repository, key) ?: continue
        hasRecordedKey = true
        val remote = index.keys[key] ?: continue
        if (isValidGithubBucketPath(remote) && remote != recorded) {
            return true
        }
    }
    if (hasRecordedKey) return false
    return resolveGithubBucketMatch(index, keys) != null
}

internal suspend fun resolveGithubLyrics(
    forceRefresh: Boolean,
    cached: suspend () -> LyricsResult?,
    fetch: suspend () -> LyricsResult?,
): LyricsResult? = resolveGithubLyrics(forceRefresh, cached, isCacheStale = { false }, fetch = fetch)

internal suspend fun resolveGithubLyrics(
    forceRefresh: Boolean,
    cached: suspend () -> LyricsResult?,
    isCacheStale: suspend () -> Boolean,
    fetch: suspend () -> LyricsResult?,
): LyricsResult? {
    if (forceRefresh) return fetch()
    val stored = cached()
    if (stored != null && !isCacheStale()) return stored
    return fetch() ?: stored
}

internal suspend fun lookupCachedLyrics(
    keys: List<String>,
    accept: (String, LyricsDbTrack) -> Boolean,
    read: suspend (String) -> Pair<String, LyricsDbRecord>?,
): LyricsResult? {
    for (key in keys) {
        val (provider, record) = read(key) ?: continue
        if (accept(key, record.track)) {
            val hash = lyricsDigest(LyricsDbJson.encode(record).encodeToByteArray())
            return LyricsResult(
                providerName = if (isGithubProvider(provider)) githubProviderName(record.resolvedHqVersion, hash) else provider,
                lyrics = record.toRenderableLyrics(),
                hqVersion = record.resolvedHqVersion,
                contentHash = hash,
            )
        }
    }
    return null
}

internal fun identity(metadata: MediaMetadata, isrc: String?): LyricsDbTrack {
    val id = metadata.id
    val spotify = metadata.spotifyTrackId ?: SpotifyPlaybackResolver.spotifyTrackId(id)
    return LyricsDbTrack(
        title = metadata.title,
        artist = metadata.artists.joinToString(", ") { it.name },
        durationMs = metadata.recordingDurationMs ?: metadata.duration.toLong() * 1_000,
        keys = listOfNotNull(
            youtubeVideoIdOrNull(id)?.let { lyricsExactKey("yt", it) },
            spotify?.let { lyricsExactKey("sp", it) },
            AntiRemixSwapGuard.normalizeIsrc(isrc)?.let { lyricsExactKey("isrc", it) },
        ).sorted(),
    )
}

private suspend fun <T> quietly(block: suspend () -> T): T? =
    try {
        block()
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        null
    }

private suspend fun okhttp3.Call.awaitBounded(limit: Int): GithubResponse? =
    kotlinx.coroutines.suspendCancellableCoroutine { continuation ->
        continuation.invokeOnCancellation { cancel() }
        enqueue(object : okhttp3.Callback {
            override fun onFailure(call: okhttp3.Call, e: java.io.IOException) {
                continuation.resumeWith(Result.success(null))
            }

            override fun onResponse(call: okhttp3.Call, response: okhttp3.Response) {
                val bytes = response.use {
                    if (!it.isSuccessful) null else runCatching {
                        val source = it.body.source()
                        val buffer = okio.Buffer()
                        while (buffer.size <= limit) {
                            val count = source.read(buffer, limit + 1L - buffer.size)
                            if (count < 0) break
                        }
                        if (buffer.size <= limit) buffer.readByteArray() else null
                    }.getOrNull()
                }
                continuation.resumeWith(Result.success(GithubResponse(bytes, response.header("ETag"), response.code == 304)))
            }
        })
    }
