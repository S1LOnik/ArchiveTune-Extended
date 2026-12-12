/*
 * ArchiveTune (2026)
 * © Rukamori — github.com/rukamori
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package moe.rukamori.archivetune.downloads

import android.content.Context
import androidx.media3.datasource.cache.Cache
import androidx.media3.datasource.cache.CacheSpan
import androidx.media3.datasource.cache.ContentMetadata
import androidx.media3.exoplayer.offline.Download
import dagger.Lazy
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import moe.rukamori.archivetune.db.entities.detectAudioExtensionFromSpans
import moe.rukamori.archivetune.di.DownloadCache
import moe.rukamori.archivetune.di.PlayerCache
import java.io.File
import java.util.concurrent.Executors
import javax.inject.Inject
import javax.inject.Singleton

// Shared by both scanners. Never lower the priority of a pooled playback thread.
internal val audioAnalysisDispatcher = Executors.newSingleThreadExecutor { task ->
    Thread({
        android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_BACKGROUND)
        task.run()
    }, "LocalAudioAnalysis")
}.asCoroutineDispatcher()

@Singleton
class LocalAudioFiles @Inject constructor(
    @ApplicationContext private val context: Context,
    @DownloadCache private val downloadCache: Lazy<Cache>,
    @PlayerCache private val playerCache: Lazy<Cache>,
) {
    internal fun download(download: Download): LocalAudioFile? {
        if (download.state != Download.STATE_COMPLETED) return null
        upgraded(download.request.id)?.let { return it }
        return listOfNotNull(download.request.customCacheKey, download.request.id).distinct()
            .firstNotNullOfOrNull { key -> complete(downloadCache.get(), "download", key, download.contentLength) }
    }

    internal fun upgraded(id: String): LocalAudioFile? {
        val file = context.upgradeFile(id)
        if (!file.isFile) return null
        return LocalAudioFile("upgrade:$id:${file.length()}@${file.lastModified()}", file.length(), file.lastModified(), emptyList(), file)
    }

    internal fun download(key: String): LocalAudioFile? = complete(downloadCache.get(), "download", key)

    internal fun playbackKeys(): Set<String> = playerCache.get().keys

    internal fun playback(trackId: String): LocalAudioFile? =
        complete(playerCache.get(), "playback", trackId)

    private fun complete(cache: Cache, source: String, key: String, fallbackLength: Long = -1): LocalAudioFile? {
        val metadata = cache.getContentMetadata(key)
        val length = ContentMetadata.getContentLength(metadata).takeIf { it > 0 }
            ?: metadata.get("archivetune_download_content_length", fallbackLength)
        val spans = cache.getCachedSpans(key).toList()
        if (!isCompleteAudioCache(length, spans.map { AudioCacheSpan(it.position, it.length, it.file?.length()) })) {
            return null
        }
        var lastModified = 0L
        val fingerprint = buildString {
            append(source).append(':').append(key)
            for (span in spans) {
                val file = span.file ?: return null
                val modified = file.lastModified()
                lastModified = maxOf(lastModified, modified)
                append(':').append(file.name).append('/').append(span.length).append('@').append(modified)
            }
        }
        return LocalAudioFile(fingerprint, length, lastModified, spans)
    }

    // Only the input snapshot is copied. The native tools never receive access to the live cache.
    internal suspend fun <T> read(audio: LocalAudioFile, block: suspend (File) -> T): T {
        audio.managed?.let { return block(it) }
        val directory = File(context.cacheDir, "roadmap_audio").apply { mkdirs() }
        val extension = detectAudioExtensionFromSpans(audio.spans)
        val file = File.createTempFile("audio_", ".$extension", directory)
        val coroutine = currentCoroutineContext()
        try {
            val buffer = ByteArray(64 * 1024)
            file.outputStream().buffered().use { output ->
                audio.spans.forEach { span ->
                    var copied = 0L
                    checkNotNull(span.file).inputStream().use { input ->
                        while (true) {
                            coroutine.ensureActive()
                            val count = input.read(buffer)
                            if (count < 0) break
                            output.write(buffer, 0, count)
                            copied += count
                        }
                    }
                    check(copied == span.length)
                }
            }
            coroutine.ensureActive()
            return block(file)
        } finally {
            file.delete()
        }
    }
}

internal data class LocalAudioFile(val fingerprint: String, val length: Long, val lastModified: Long, val spans: List<CacheSpan>, val managed: File? = null)
