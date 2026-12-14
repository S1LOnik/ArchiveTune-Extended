package moe.rukamori.archivetune.lyrics

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.async
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.IOException

internal data class GithubResponse(val bytes: ByteArray?, val etag: String?, val notModified: Boolean = false)

internal class GithubIndex(val ref: String, val value: LyricsDbIndex, val etag: String?) {
    // All accesses are serialized by the provider's fetch lock. A new index resets both guards.
    private val attemptedUpgrades = mutableSetOf<String>()
    private val misses = object : LinkedHashMap<String, Long>(256, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Long>) = size > 256
    }

    fun confirmedAbsent(id: String, keys: List<String>, upgrade: Boolean, now: Long): Boolean {
        if (upgrade && id in attemptedUpgrades) return true
        if (misses[id]?.let { now - it < MISS_TTL_MS } != true) {
            if (keys.any(value.keys::containsKey)) return false
            misses[id] = now
        }
        if (upgrade) attemptedUpgrades.add(id)
        return true
    }

    private companion object {
        const val MISS_TTL_MS = 60_000L
    }
}

internal class GithubIndexCache(
    private val directory: File,
    private val scope: CoroutineScope,
    private val clock: () -> Long,
    private val read: suspend (repository: String, ref: String, etag: String?) -> GithubResponse?,
) {
    private val lock = Mutex()
    private var repository: String? = null
    private var current: GithubIndex? = null
    private var refresh: Deferred<GithubIndex?>? = null
    private var checkedAt: Long? = null

    suspend fun awaitFresh(repo: String, force: Boolean = false): GithubIndex? =
        get(repo, force = force, keys = null, waitForRefresh = true)

    suspend fun get(
        repo: String,
        force: Boolean = false,
        keys: List<String>? = null,
        waitForRefresh: Boolean = false,
    ): GithubIndex? {
        val pending = lock.withLock {
            if (repository != repo) {
                repository = repo
                current = restore(repo)
                checkedAt = null
                refresh = null
            }
            val previous = current
            if (!force && previous != null && checkedAt?.let { clock() - it < 15 * 60_000L } == true) {
                return previous
            }
            // A cancelled caller must not abort the shared cold download.
            val task = refresh?.takeIf { it.isActive } ?: scope.async {
                val result = download(repo, previous)
                lock.withLock {
                    if (repository == repo && result != null) {
                        current = result
                        checkedAt = clock()
                    }
                }
                result
            }.also { refresh = it }
            // Serve disk hits immediately. Confirm absences against the refreshed index.
            if (!force && !waitForRefresh && previous != null && (keys == null || keys.any(previous.value.keys::containsKey))) {
                return previous
            }
            task
        }
        return pending.await()
    }

    private suspend fun download(repo: String, previous: GithubIndex?): GithubIndex? {
        for (ref in listOf("main", "HEAD")) {
            val cached = previous?.takeIf { it.ref == ref }
            val response = try {
                read(repo, ref, cached?.etag)
            } catch (_: IOException) {
                null
            } ?: continue
            if (response.notModified && cached?.etag != null) return cached
            val bytes = response.bytes ?: continue
            val index = runCatching { LyricsDbJson.index(bytes) }.getOrNull() ?: continue
            val result = GithubIndex(ref, index, response.etag)
            persist(repo, result, bytes)
            return result
        }
        return null
    }

    // One atomic file keeps the validator paired with its exact repository, ref and body.
    private fun file(repo: String) = File(directory, repo.replace("/", "_") + ".index")

    private fun restore(repo: String): GithubIndex? = runCatching {
        DataInputStream(file(repo).inputStream().buffered()).use { input ->
            require(input.readUTF() == repo)
            val ref = input.readUTF()
            require(ref == "main" || ref == "HEAD")
            val etag = input.readUTF().ifEmpty { null }
            val size = input.readInt()
            require(size in 1..LYRICS_INDEX_LIMIT)
            val bytes = ByteArray(size)
            input.readFully(bytes)
            GithubIndex(ref, LyricsDbJson.index(bytes), etag)
        }
    }.getOrNull()

    private fun persist(repo: String, index: GithubIndex, bytes: ByteArray) {
        runCatching {
            directory.mkdirs()
            val temp = File.createTempFile("index", ".part", directory)
            try {
                DataOutputStream(temp.outputStream().buffered()).use { output ->
                    output.writeUTF(repo)
                    output.writeUTF(index.ref)
                    output.writeUTF(index.etag.orEmpty())
                    output.writeInt(bytes.size)
                    output.write(bytes)
                }
                check(temp.renameTo(file(repo)))
            } finally {
                temp.delete()
            }
        }
    }
}

/**
 * Tracks the remote archive bucket path last synced per `(repository, key)` so cached
 * `"GitHub Lyrics"` entries automatically refresh whenever `index.json` updates their bucket hash.
 */
internal class GithubSyncedBuckets(private val file: File) {
    private val entries = object : LinkedHashMap<String, String>(256, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, String>) = size > MAX_ENTRIES
    }
    private var loaded = false

    @Synchronized
    fun get(repo: String, key: String): String? {
        ensureLoaded()
        return entries[cacheKey(repo, key)]
    }

    @Synchronized
    fun put(repo: String, key: String, bucket: String) {
        ensureLoaded()
        val entryKey = cacheKey(repo, key)
        if (entries[entryKey] == bucket) return
        entries[entryKey] = bucket
        persist()
    }

    private fun cacheKey(repo: String, key: String) = "$repo\u0000$key"

    private fun ensureLoaded() {
        if (loaded) return
        loaded = true
        runCatching {
            if (!file.exists()) return
            DataInputStream(file.inputStream().buffered()).use { input ->
                val count = input.readInt().coerceIn(0, MAX_ENTRIES)
                repeat(count) {
                    val k = input.readUTF()
                    val v = input.readUTF()
                    entries[k] = v
                }
            }
        }
    }

    private fun persist() {
        runCatching {
            val parent = file.parentFile ?: return
            parent.mkdirs()
            val temp = File.createTempFile("buckets", ".part", parent)
            try {
                DataOutputStream(temp.outputStream().buffered()).use { output ->
                    output.writeInt(entries.size)
                    for ((k, v) in entries) {
                        output.writeUTF(k)
                        output.writeUTF(v)
                    }
                }
                check(temp.renameTo(file))
            } finally {
                temp.delete()
            }
        }
    }

    private companion object {
        const val MAX_ENTRIES = 2048
    }
}
