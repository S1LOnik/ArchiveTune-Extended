package moe.rukamori.archivetune.lyrics

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.FileOutputStream

/**
 * Persists per-track GitHub lyrics quality versions (`hq_version`) and last remote check
 * timestamps cleanly outside Room so upgrades work without database schema migrations.
 */
internal class GithubLyricsVersions(
    private val file: File,
) {
    internal data class Entry(
        val hqVersion: Int,
        val checkedAtMs: Long,
    )

    private val lock = Any()
    private var entries: MutableMap<String, Entry>? = null

    fun getHqVersion(trackId: String): Int =
        synchronized(lock) {
            load()[trackId]?.hqVersion ?: 0
        }

    fun getEntry(trackId: String): Entry? =
        synchronized(lock) {
            load()[trackId]
        }

    fun shouldBypassSyncedBucket(
        trackId: String,
        nowMs: Long = System.currentTimeMillis(),
        recheckIntervalMs: Long = DEFAULT_RECHECK_INTERVAL_MS,
    ): Boolean =
        synchronized(lock) {
            val existing = load()[trackId] ?: return@synchronized true
            nowMs - existing.checkedAtMs >= recheckIntervalMs
        }

    fun put(
        trackId: String,
        hqVersion: Int,
        checkedAtMs: Long = System.currentTimeMillis(),
    ) {
        val sanitizedVersion = hqVersion.coerceAtLeast(0)
        synchronized(lock) {
            val map = load()
            val previous = map[trackId]
            if (previous != null && previous.hqVersion == sanitizedVersion && previous.checkedAtMs == checkedAtMs) {
                return
            }
            map[trackId] = Entry(hqVersion = sanitizedVersion, checkedAtMs = checkedAtMs)
            persist(map)
        }
    }

    fun recordRemoteVersionIfUnchangedRoom(
        trackId: String,
        hqVersion: Int,
        checkedAtMs: Long = System.currentTimeMillis(),
    ) {
        val sanitizedVersion = hqVersion.coerceAtLeast(0)
        synchronized(lock) {
            val map = load()
            val previous = map[trackId]
            val keptVersion = maxOf(previous?.hqVersion ?: 0, sanitizedVersion)
            map[trackId] = Entry(hqVersion = keptVersion, checkedAtMs = checkedAtMs)
            persist(map)
        }
    }

    fun remove(trackId: String) {
        synchronized(lock) {
            val map = load()
            if (map.remove(trackId) != null) {
                persist(map)
            }
        }
    }

    private fun load(): MutableMap<String, Entry> {
        entries?.let { return it }
        val loaded = LinkedHashMap<String, Entry>()
        if (file.isFile) {
            runCatching {
                DataInputStream(ByteArrayInputStream(file.readBytes())).use { input ->
                    val formatVersion = input.readInt()
                    if (formatVersion == FORMAT_VERSION) {
                        val count = input.readInt()
                        repeat(count) {
                            val id = input.readUTF()
                            val hqVersion = input.readInt().coerceAtLeast(0)
                            val checkedAtMs = input.readLong()
                            loaded[id] = Entry(hqVersion = hqVersion, checkedAtMs = checkedAtMs)
                        }
                    }
                }
            }
        }
        entries = loaded
        return loaded
    }

    private fun persist(map: Map<String, Entry>) {
        runCatching {
            file.parentFile?.mkdirs()
            val bytes =
                ByteArrayOutputStream().use { baos ->
                    DataOutputStream(baos).use { output ->
                        output.writeInt(FORMAT_VERSION)
                        output.writeInt(map.size)
                        for ((id, entry) in map) {
                            output.writeUTF(id)
                            output.writeInt(entry.hqVersion)
                            output.writeLong(entry.checkedAtMs)
                        }
                    }
                    baos.toByteArray()
                }
            val temp = File(file.parentFile, "${file.name}.tmp")
            FileOutputStream(temp).use { fos ->
                fos.write(bytes)
                fos.fd.sync()
            }
            if (!temp.renameTo(file)) {
                file.writeBytes(bytes)
                temp.delete()
            }
        }
    }

    companion object {
        private const val FORMAT_VERSION = 1
        internal const val DEFAULT_RECHECK_INTERVAL_MS = 6 * 60 * 60 * 1000L
    }
}
