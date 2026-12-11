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
import moe.rukamori.archivetune.constants.GithubLyricsEnabledKey
import moe.rukamori.archivetune.constants.GithubLyricsRepositoryKey
import moe.rukamori.archivetune.db.MusicDatabase
import moe.rukamori.archivetune.db.entities.LocalLyricsKey
import moe.rukamori.archivetune.db.entities.LocalLyricsRecord
import moe.rukamori.archivetune.models.MediaMetadata
import moe.rukamori.archivetune.models.toMediaMetadata
import moe.rukamori.archivetune.utils.dataStore
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.InputStream
import java.io.OutputStream
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class GithubLyricsRepository @Inject constructor(
    @ApplicationContext private val context: Context,
    private val lazyDatabase: Lazy<MusicDatabase>,
) {
    private val database get() = lazyDatabase.get()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val fetchLock = Mutex()
    private val recentlyChecked = object : LinkedHashMap<Pair<String, String>, Long>(256, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Pair<String, String>, Long>): Boolean = size > 256
    }
    private var cachedIndex: CachedIndex? = null
    private var failedIndex: Pair<String, Long>? = null
    private val client = OkHttpClient.Builder().callTimeout(10, TimeUnit.SECONDS).build()

    fun start(scope: CoroutineScope) {
        scope.launch(Dispatchers.IO) {
            context.dataStore.data.map { it[GithubLyricsEnabledKey] == true }.distinctUntilChanged().collectLatest { enabled ->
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
                    if (preferences[GithubLyricsEnabledKey] == true) {
                        preferences[GithubLyricsRepositoryKey] ?: DEFAULT_LYRICS_REPOSITORY
                    } else null
                }
                .distinctUntilChanged()
                .collectLatest { repository ->
                    if (repository != null && validLyricsRepository(repository)) {
                        // Warm the index once while the provider is enabled.
                        quietly { fetchLock.withLock { indexFor(repository) } }
                    }
                }
        }
    }

    fun prefetch(metadata: MediaMetadata) {
        if (metadata.isPodcast) return
        scope.launch {
            quietly {
                val keys = lookupKeys(metadata)
                val result = find(keys) ?: fetch(metadata.id, keys) ?: return@quietly
                database.withTransaction {
                    replaceLyricsIfAbsentOrNotFound(
                        id = metadata.id,
                        lyrics = result.lyrics,
                        providerName = result.providerName,
                    )
                }
            }
        }
    }

    suspend fun find(metadata: MediaMetadata): LyricsResult? {
        if (metadata.isPodcast) return null
        return withContext(Dispatchers.IO) { quietly { find(lookupKeys(metadata)) } }
    }

    private suspend fun find(keys: List<String>): LyricsResult? =
        storedRecord(keys)?.let {
            LyricsResult(it.provider, LyricsDbJson.decode(it.payload.encodeToByteArray()).lrc)
        }

    private suspend fun storedRecord(keys: List<String>): LocalLyricsRecord? {
        for (key in keys) {
            database.localLyricsRecord(key)?.let { return it }
        }
        return null
    }

    private suspend fun lookupKeys(metadata: MediaMetadata): List<String> {
        val track = identity(metadata, metadata.isrc ?: database.getTrackAuditBlocking(metadata.id)?.isrc)
        val primary = metadata.artists.firstOrNull()?.name
        return (track.lookupKeys() + listOfNotNull(
            primary?.takeIf { it != track.artist && it.isNotBlank() && track.durationMs > 0 && track.title.isNotBlank() }
                ?.let { track.copy(artist = it).signature() },
        )).distinct()
    }

    private suspend fun fetch(trackId: String, keys: List<String>): LyricsResult? {
        if (keys.isEmpty()) return null
        return fetchLock.withLock {
            val preferences = context.dataStore.data.first()
            if (preferences[GithubLyricsEnabledKey] != true) return@withLock null
            val repository = preferences[GithubLyricsRepositoryKey] ?: DEFAULT_LYRICS_REPOSITORY
            if (!validLyricsRepository(repository)) return@withLock null
            find(keys)?.let { return@withLock it }
            val now = android.os.SystemClock.elapsedRealtime()
            val request = repository to trackId
            recentlyChecked[request]?.let { if (now - it < MISS_TTL_MS) return@withLock null }
            recentlyChecked[request] = now
            val index = indexFor(repository) ?: return@withLock null
            val record = lookupGithubLyrics(index.value, keys) { path ->
                readGithub(repository, index.ref, path, LYRICS_RECORD_LIMIT)
            } ?: return@withLock null
            database.withTransaction { save(record, GITHUB_PROVIDER) }
            LyricsResult(GITHUB_PROVIDER, record.lrc)
        }
    }

    private suspend fun indexFor(repository: String): CachedIndex? {
        val now = android.os.SystemClock.elapsedRealtime()
        cachedIndex?.takeIf { it.repository == repository && now - it.fetchedAt < INDEX_TTL_MS }?.let { return it }
        if (failedIndex?.let { it.first == repository && now - it.second < MISS_TTL_MS } == true) return null
        for (ref in listOf("lyrics-db", "HEAD")) {
            val bytes = readGithub(repository, ref, "index.json", LYRICS_INDEX_LIMIT) ?: continue
            val index = quietly { LyricsDbJson.index(bytes) } ?: continue
            return CachedIndex(repository, ref, now, index).also { cachedIndex = it }
        }
        failedIndex = repository to now
        return null
    }

    private suspend fun readGithub(repository: String, ref: String, path: String, limit: Int): ByteArray? = quietly {
        val request = Request.Builder().url("https://raw.githubusercontent.com/$repository/$ref/$path").build()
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
                    if (getSongById(id) != null) replaceLyricsIfAbsentOrNotFound(id, record.lrc, providerName = LOCAL_PROVIDER)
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
            usedKeys.addAll(record.track.lookupKeys())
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
                    if (track.lookupKeys().any { it in usedKeys }) continue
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
        val matches = record.track.lookupKeys().mapNotNull { localLyricsRecord(it) }.distinctBy { it.id }
        require(matches.size <= 1) { "Conflicting lyrics lookup keys" }
        val previous = matches.singleOrNull()
        if (provider == GITHUB_PROVIDER && previous?.provider == LOCAL_PROVIDER) return
        val merged = if (previous != null) {
            val old = LyricsDbJson.decode(previous.payload.encodeToByteArray())
            record.copy(track = record.track.copy(keys = (old.track.keys + record.track.keys).distinct().sorted()))
        } else record
        val payload = LyricsDbJson.encode(merged)
        if (previous != null && previous.payload == payload && previous.provider == provider) return
        if (previous != null) deleteLocalLyricsRecord(previous.id)
        val id = insertLocalLyricsRecord(LocalLyricsRecord(payload = payload, provider = provider))
        insertLocalLyricsKeys(merged.track.lookupKeys().map { LocalLyricsKey(it, id) })
    }

    private data class CachedIndex(val repository: String, val ref: String, val fetchedAt: Long, val value: LyricsDbIndex)

    private companion object {
        const val GITHUB_PROVIDER = "GitHub Lyrics"
        const val LOCAL_PROVIDER = "Local Lyrics DB"
        const val MISS_TTL_MS = 60_000L
        const val INDEX_TTL_MS = 15 * 60_000L
    }
}

private fun identity(metadata: MediaMetadata, isrc: String?): LyricsDbTrack {
    val id = metadata.id
    val spotify = metadata.spotifyTrackId ?: when {
        id.startsWith("spotify:track:") -> id.removePrefix("spotify:track:")
        id.startsWith("spotify://track/") -> id.removePrefix("spotify://track/")
        id.startsWith("spotify://") -> id.removePrefix("spotify://")
        id.startsWith("spotify//") -> id.removePrefix("spotify//")
        id.startsWith("sp:") -> id.removePrefix("sp:")
        id.startsWith("https://open.spotify.com/track/") -> id.removePrefix("https://open.spotify.com/track/").substringBefore('?')
        else -> null
    }
    return LyricsDbTrack(
        title = metadata.title,
        artist = metadata.artists.joinToString(", ") { it.name },
        durationMs = metadata.duration.toLong() * 1_000,
        keys = listOfNotNull(
            lyricsExactKey("yt", id.removePrefix("yt:")),
            spotify?.let { lyricsExactKey("sp", it) },
            isrc?.let { lyricsExactKey("isrc", it) },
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

private suspend fun okhttp3.Call.awaitBounded(limit: Int): ByteArray? =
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
                continuation.resumeWith(Result.success(bytes))
            }
        })
    }
