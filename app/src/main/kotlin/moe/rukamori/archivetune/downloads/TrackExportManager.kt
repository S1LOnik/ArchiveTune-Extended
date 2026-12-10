/*
 * ArchiveTune (2026)
 * © Rukamori — github.com/rukamori
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package moe.rukamori.archivetune.downloads

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.DocumentsContract
import android.provider.MediaStore
import android.webkit.MimeTypeMap
import androidx.core.net.toUri
import androidx.media3.datasource.cache.Cache
import androidx.media3.datasource.cache.CacheSpan
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import moe.rukamori.archivetune.acoustics.AudioCoreBridge
import moe.rukamori.archivetune.acoustics.CoreAuditReport
import moe.rukamori.archivetune.acoustics.CoreFlacMetadataInput
import moe.rukamori.archivetune.acoustics.CoreRichAudioMetadata
import moe.rukamori.archivetune.acoustics.CoreSpectrogram
import moe.rukamori.archivetune.constants.AutoExportToUserFolderKey
import moe.rukamori.archivetune.constants.DownloadSourceConfig
import moe.rukamori.archivetune.constants.ExportFolderUriKey
import moe.rukamori.archivetune.constants.ExportPathTemplateKey
import moe.rukamori.archivetune.constants.TargetQualityCeilingKey
import moe.rukamori.archivetune.db.MusicDatabase
import moe.rukamori.archivetune.db.entities.FormatEntity
import moe.rukamori.archivetune.db.entities.LyricsEntity
import moe.rukamori.archivetune.db.entities.TrackAuditEntity
import moe.rukamori.archivetune.db.entities.detectAudioExtensionFromSpans
import moe.rukamori.archivetune.db.entities.extensionToMimeType
import moe.rukamori.archivetune.di.DownloadCache
import moe.rukamori.archivetune.di.PlayerCache
import moe.rukamori.archivetune.utils.dataStore
import timber.log.Timber
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton

data class TrackExportResult(
    val success: Boolean,
    val exportedUri: String? = null,
    val exportedPath: String? = null,
    val container: String? = null,
    val error: String? = null,
)

internal fun mediaStoreAudioUri(songId: String): Uri? {
    val uri = songId.toUri()
    val segments = uri.pathSegments
    return uri.takeIf {
        it.scheme == "content" && it.authority == MediaStore.AUTHORITY &&
            segments.size == 4 && segments[1] == "audio" && segments[2] == "media" &&
            segments[3].toLongOrNull() != null
    }
}

/**
 * Coordinates post-download container inspection, DASH/fMP4 -> native FLAC remuxing,
 * Vorbis Comment / artwork / lyrics tagging, FLAC integrity verification,
 * acoustic lossless auditing, and real user folder export (MediaStore / SAF).
 */
@Singleton
class TrackExportManager
    @Inject
    constructor(
        @ApplicationContext private val context: Context,
        private val database: MusicDatabase,
        @DownloadCache private val downloadCache: Cache,
        @PlayerCache private val playerCache: Cache,
        private val downloadedArtworkRepository: DownloadedArtworkRepository,
    ) {
        private val activeLocks = ConcurrentHashMap<String, Any>()

        private fun lockFor(songId: String): Any = activeLocks.computeIfAbsent(songId) { Any() }

        private fun verifiedFlacFile(songId: String): File {
            val safeName = songId.replace(Regex("[^a-zA-Z0-9._-]"), "_")
            val dir = File(context.filesDir, VERIFIED_FLAC_DIR).apply { mkdirs() }
            return File(dir, "$safeName.flac")
        }

        fun removeManagedArtifacts(downloadId: String) {
            val songId = DownloadSourceConfig.downloadIdToSongId(downloadId)
            runCatching { verifiedFlacFile(songId).delete() }
        }

        /**
         * Runs full verification, optional fMP4->FLAC remux + tagging, acoustic audit,
         * DB persistence, and optional auto-export to the user's configured folder.
         */
        suspend fun processCompletedDownload(downloadId: String): TrackAuditEntity? =
            withContext(Dispatchers.IO) {
                val songId = DownloadSourceConfig.downloadIdToSongId(downloadId)
                synchronized(lockFor(songId)) {
                    Unit
                }
                val prefs = runCatching { context.dataStore.data.first() }.getOrNull()
                val autoExport = prefs?.get(AutoExportToUserFolderKey) ?: false
                val exportTreeUri = prefs?.get(ExportFolderUriKey)?.takeIf { it.isNotBlank() }?.toUri()
                val pathTemplate = prefs?.get(ExportPathTemplateKey)
                val targetCeilingRaw = prefs?.get(TargetQualityCeilingKey)

                val prepared =
                    prepareWorkingAudioFile(
                        songId = songId,
                        preferredCacheKey = downloadId,
                        remuxFmp4ToFlac = true,
                        tagFlacMetadata = true,
                    ) ?: run {
                        val existing = database.getTrackAuditBlocking(songId)
                        if (existing != null) {
                            val failed =
                                existing.copy(
                                    isFlacVerified = false,
                                    integrityStatus = "FAILED: No cached audio spans available",
                                    updatedAt = System.currentTimeMillis(),
                                )
                            database.upsert(failed)
                            return@withContext failed
                        }
                        return@withContext null
                    }

                try {
                    val workingFile = prepared.file
                    val ext = prepared.extension
                    val existingAudit = database.getTrackAuditBlocking(songId)
                    val formatEntity = database.getFormatByIdBlocking(songId)

                    val richMeta = AudioCoreBridge.readMetadata(workingFile.absolutePath)
                    val isFlacFile =
                        ext.equals("flac", ignoreCase = true) ||
                            hasFlacMagic(workingFile) ||
                            richMeta?.codec.equals("FLAC", ignoreCase = true)

                    val (integrityOk, integrityMessage) =
                        verifyFileIntegrity(workingFile, isFlacFile)

                    val auditReport =
                        if (workingFile.length() > 0L) {
                            AudioCoreBridge.auditFile(workingFile.absolutePath)
                        } else {
                            null
                        }

                    var exportedUri = existingAudit?.exportedUri
                    var exportedPath = existingAudit?.exportedPath

                    if (autoExport && integrityOk) {
                        val exportOutcome =
                            writeToUserFolder(
                                songId = songId,
                                sourceFile = workingFile,
                                extension = ext,
                                richMeta = richMeta,
                                treeUri = exportTreeUri,
                                template = pathTemplate,
                            )
                        if (exportOutcome.success) {
                            exportedUri = exportOutcome.exportedUri
                            exportedPath = exportOutcome.exportedPath
                        } else {
                            Timber.tag(TAG).w(
                                "Auto-export failed for %s: %s",
                                songId,
                                exportOutcome.error,
                            )
                        }
                    }

                    val merged =
                        buildMergedAuditEntity(
                            songId = songId,
                            existing = existingAudit,
                            formatEntity = formatEntity,
                            targetCeilingRaw = targetCeilingRaw,
                            richMeta = richMeta,
                            auditReport = auditReport,
                            fileSizeBytes = workingFile.length(),
                            fallbackExtension = ext,
                            integrityOk = integrityOk,
                            integrityMessage = integrityMessage,
                            exportedUri = exportedUri,
                            exportedPath = exportedPath,
                        )
                    database.upsert(merged)
                    merged
                } finally {
                    if (prepared.deleteOnCleanup) {
                        runCatching { prepared.file.delete() }
                    }
                }
            }

        /**
         * Ensures a [TrackAuditEntity] with rich metadata and acoustic audit is available
         * for the given [songId] (e.g., when opening the Track Details & Audit sheet).
         */
        suspend fun ensureAudited(
            songId: String,
            forceReaudit: Boolean = false,
        ): TrackAuditEntity? =
            withContext(Dispatchers.IO) {
                val existing = database.getTrackAuditBlocking(songId)
                if (!forceReaudit && existing?.auditedAt != null && existing.verdict != null) {
                    return@withContext existing
                }

                val prepared =
                    prepareWorkingAudioFile(
                        songId = songId,
                        preferredCacheKey = null,
                        remuxFmp4ToFlac = false,
                        tagFlacMetadata = false,
                    ) ?: return@withContext existing

                try {
                    val workingFile = prepared.file
                    val richMeta = AudioCoreBridge.readMetadata(workingFile.absolutePath)
                    val isFlacFile =
                        prepared.extension.equals("flac", ignoreCase = true) ||
                            hasFlacMagic(workingFile) ||
                            richMeta?.codec.equals("FLAC", ignoreCase = true)
                    val (integrityOk, integrityMessage) =
                        verifyFileIntegrity(workingFile, isFlacFile)
                    val auditReport = AudioCoreBridge.auditFile(workingFile.absolutePath)
                    val prefs = runCatching { context.dataStore.data.first() }.getOrNull()
                    val formatEntity = database.getFormatByIdBlocking(songId)

                    val updated =
                        buildMergedAuditEntity(
                            songId = songId,
                            existing = existing,
                            formatEntity = formatEntity,
                            targetCeilingRaw = existing?.targetQualityCeiling ?: prefs?.get(TargetQualityCeilingKey),
                            richMeta = richMeta,
                            auditReport = auditReport,
                            fileSizeBytes = workingFile.length(),
                            fallbackExtension = prepared.extension,
                            integrityOk = integrityOk,
                            integrityMessage = integrityMessage,
                            exportedUri = existing?.exportedUri,
                            exportedPath = existing?.exportedPath,
                        )
                    database.upsert(updated)
                    updated
                } finally {
                    if (prepared.deleteOnCleanup) {
                        runCatching { prepared.file.delete() }
                    }
                }
            }

        /**
         * Generates a 2D spectrogram from a local, cached, verified, or exported audio file.
         */
        suspend fun loadSpectrogram(
            songId: String,
            zoomHighBand: Boolean,
            width: Int = 520,
            height: Int = 220,
        ): CoreSpectrogram? =
            withContext(Dispatchers.IO) {
                val prepared =
                    prepareWorkingAudioFile(
                        songId = songId,
                        preferredCacheKey = null,
                        remuxFmp4ToFlac = false,
                        tagFlacMetadata = false,
                    ) ?: return@withContext null
                try {
                    AudioCoreBridge.generateSpectrogram(
                        path = prepared.file.absolutePath,
                        width = width,
                        height = height,
                        zoomHighBand = zoomHighBand,
                    )
                } finally {
                    if (prepared.deleteOnCleanup) {
                        runCatching { prepared.file.delete() }
                    }
                }
            }

        /**
         * Exports a downloaded track to the user's configured SAF folder, explicit [treeUriOverride],
         * or Android MediaStore (`Music/ArchiveTune/...`), performing fMP4 -> FLAC remux + tagging
         * and integrity verification before writing.
         */
        suspend fun exportSongToUserFolder(
            songId: String,
            cacheKeyOverride: String? = null,
            treeUriOverride: Uri? = null,
            templateOverride: String? = null,
        ): TrackExportResult =
            withContext(Dispatchers.IO) {
                val prefs = runCatching { context.dataStore.data.first() }.getOrNull()
                val treeUri =
                    treeUriOverride
                        ?: prefs?.get(ExportFolderUriKey)?.takeIf { it.isNotBlank() }?.toUri()
                val template = templateOverride ?: prefs?.get(ExportPathTemplateKey)
                val targetCeilingRaw = prefs?.get(TargetQualityCeilingKey)

                val prepared =
                    prepareWorkingAudioFile(
                        songId = songId,
                        preferredCacheKey = cacheKeyOverride,
                        remuxFmp4ToFlac = true,
                        tagFlacMetadata = true,
                    )
                        ?: return@withContext TrackExportResult(
                            success = false,
                            error = "Downloaded audio spans not found in cache",
                        )

                try {
                    val workingFile = prepared.file
                    val richMeta = AudioCoreBridge.readMetadata(workingFile.absolutePath)
                    val isFlacFile =
                        prepared.extension.equals("flac", ignoreCase = true) ||
                            hasFlacMagic(workingFile) ||
                            richMeta?.codec.equals("FLAC", ignoreCase = true)
                    val (integrityOk, integrityMessage) =
                        verifyFileIntegrity(workingFile, isFlacFile)
                    if (!integrityOk) {
                        return@withContext TrackExportResult(
                            success = false,
                            error = integrityMessage,
                        )
                    }

                    val outcome =
                        writeToUserFolder(
                            songId = songId,
                            sourceFile = workingFile,
                            extension = if (isFlacFile) "flac" else prepared.extension,
                            richMeta = richMeta,
                            treeUri = treeUri,
                            template = template,
                        )

                    if (outcome.success) {
                        val existing = database.getTrackAuditBlocking(songId)
                        val formatEntity = database.getFormatByIdBlocking(songId)
                        val auditReport = AudioCoreBridge.auditFile(workingFile.absolutePath)
                        val updated =
                            buildMergedAuditEntity(
                                songId = songId,
                                existing = existing,
                                formatEntity = formatEntity,
                                targetCeilingRaw = existing?.targetQualityCeiling ?: targetCeilingRaw,
                                richMeta = richMeta,
                                auditReport = auditReport,
                                fileSizeBytes = workingFile.length(),
                                fallbackExtension = if (isFlacFile) "flac" else prepared.extension,
                                integrityOk = integrityOk,
                                integrityMessage = integrityMessage,
                                exportedUri = outcome.exportedUri,
                                exportedPath = outcome.exportedPath,
                            )
                        database.upsert(updated)
                    }

                    outcome
                } finally {
                    if (prepared.deleteOnCleanup) {
                        runCatching { prepared.file.delete() }
                    }
                }
            }

        private data class PreparedAudio(
            val file: File,
            val extension: String,
            val deleteOnCleanup: Boolean,
        )

        private fun prepareMediaStoreAudio(songId: String): PreparedAudio? {
            val uri = mediaStoreAudioUri(songId) ?: return null

            var tempFile: File? = null
            return runCatching {
                val resolver = context.contentResolver
                val extension = resolver.getType(uri)?.let(MimeTypeMap.getSingleton()::getExtensionFromMimeType) ?: "audio"
                val dir = File(context.cacheDir, "audit_tmp").apply { mkdirs() }
                resolver.openInputStream(uri)?.use { input ->
                    val file = File.createTempFile("local_audio_", ".$extension", dir)
                    tempFile = file
                    file.outputStream().buffered(COPY_BUFFER_BYTES).use { output ->
                        input.copyTo(output, COPY_BUFFER_BYTES)
                    }
                    if (file.length() > 0) PreparedAudio(file, extension, deleteOnCleanup = true) else null
                }
            }.getOrNull().also { prepared ->
                if (prepared == null) tempFile?.delete()
            }
        }

        private fun prepareWorkingAudioFile(
            songId: String,
            preferredCacheKey: String?,
            remuxFmp4ToFlac: Boolean,
            tagFlacMetadata: Boolean,
        ): PreparedAudio? {
            // 1. Prefer already-verified local native FLAC when present (unless caller wants a specific cache key remuxed)
            val verifiedLocal = verifiedFlacFile(songId)
            if (preferredCacheKey == null && verifiedLocal.exists() && verifiedLocal.length() > 0L) {
                return PreparedAudio(
                    file = verifiedLocal,
                    extension = "flac",
                    deleteOnCleanup = false,
                )
            }

            if (!remuxFmp4ToFlac) {
                prepareMediaStoreAudio(songId)?.let { return it }
            }

            // 2. Locate cached spans in downloadCache or playerCache
            val candidateKeys =
                buildList {
                    preferredCacheKey?.let { add(it) }
                    addAll(DownloadSourceConfig.songIdToDownloadIds(songId))
                }.distinct()

            var foundSpans: List<CacheSpan> = emptyList()
            for (key in candidateKeys) {
                val dlSpans =
                    runCatching { downloadCache.getCachedSpans(key) }
                        .getOrNull()
                        ?.filter { it.isCached && it.file != null }
                        .orEmpty()
                if (dlSpans.isNotEmpty()) {
                    foundSpans = dlSpans
                    break
                }
            }
            if (foundSpans.isEmpty()) {
                for (key in candidateKeys) {
                    val plSpans =
                        runCatching { playerCache.getCachedSpans(key) }
                            .getOrNull()
                            ?.filter { it.isCached && it.file != null }
                            .orEmpty()
                    if (plSpans.isNotEmpty()) {
                        foundSpans = plSpans
                        break
                    }
                }
            }

            if (foundSpans.isEmpty()) {
                // Fallback to previously verified local file or exported file path if accessible
                if (verifiedLocal.exists() && verifiedLocal.length() > 0L) {
                    return PreparedAudio(verifiedLocal, "flac", deleteOnCleanup = false)
                }
                val audit = database.getTrackAuditBlocking(songId)
                val localExportFile = audit?.exportedPath?.let { File(it) }
                if (localExportFile != null && localExportFile.exists() && localExportFile.length() > 0L) {
                    return PreparedAudio(
                        file = localExportFile,
                        extension = localExportFile.extension.ifBlank { "flac" },
                        deleteOnCleanup = false,
                    )
                }
                return null
            }

            val detectedExt = detectAudioExtensionFromSpans(foundSpans)
            val tempDir = File(context.cacheDir, "audit_tmp").apply { mkdirs() }
            val safeId = songId.replace(Regex("[^a-zA-Z0-9._-]"), "_")
            val extractedFile = File(tempDir, "${safeId}_${System.nanoTime()}.$detectedExt")

            val extractOk =
                runCatching {
                    FileOutputStream(extractedFile).use { out ->
                        BufferedOutputStream(out, COPY_BUFFER_BYTES).use { bufOut ->
                            foundSpans.sortedBy { it.position }.forEach { span ->
                                val spanFile = span.file ?: return@forEach
                                FileInputStream(spanFile).use { input ->
                                    BufferedInputStream(input, COPY_BUFFER_BYTES).use { bufIn ->
                                        bufIn.copyTo(bufOut)
                                    }
                                }
                            }
                            bufOut.flush()
                        }
                    }
                }.isSuccess

            if (!extractOk || !extractedFile.exists() || extractedFile.length() <= 0L) {
                runCatching { extractedFile.delete() }
                return null
            }

            val isNativeFlac = hasFlacMagic(extractedFile)
            val isMp4Container = hasFtypMagic(extractedFile) || detectedExt in setOf("m4a", "mp4")
            val formatRow = database.getFormatByIdBlocking(songId)
            val auditRow = database.getTrackAuditBlocking(songId)

            val shouldAttemptFlacRemux =
                remuxFmp4ToFlac && !isNativeFlac && isMp4Container && (
                    formatRow?.codecs?.contains("flac", ignoreCase = true) == true ||
                        formatRow?.mimeType?.contains("flac", ignoreCase = true) == true ||
                        auditRow?.codec.equals("FLAC", ignoreCase = true) ||
                        AudioCoreBridge.readMetadata(extractedFile.absolutePath)?.codec.equals("FLAC", ignoreCase = true)
                    )

            var finalFile = extractedFile
            var finalExt = if (isNativeFlac) "flac" else detectedExt
            var shouldDeleteFinal = true

            if (shouldAttemptFlacRemux) {
                val remuxedTarget = verifiedFlacFile(songId)
                val remuxTemp = File(tempDir, "${safeId}_remux_${System.nanoTime()}.flac")
                val remuxRes = AudioCoreBridge.remuxFmp4ToFlac(extractedFile.absolutePath, remuxTemp.absolutePath)
                val integrity =
                    if (remuxRes != null && remuxTemp.exists() && remuxTemp.length() > 0L) {
                        AudioCoreBridge.verifyFlacIntegrity(remuxTemp.absolutePath)
                    } else {
                        null
                    }
                if (remuxRes != null && integrity?.valid == true) {
                    remuxTemp.copyTo(remuxedTarget, overwrite = true)
                    runCatching { remuxTemp.delete() }
                    runCatching { extractedFile.delete() }
                    finalFile = remuxedTarget
                    finalExt = "flac"
                    shouldDeleteFinal = false
                } else {
                    Timber.tag(TAG).w(
                        "fMP4->FLAC remux failed or invalid for %s (error=%s)",
                        songId,
                        integrity?.errorMessage,
                    )
                    runCatching { remuxTemp.delete() }
                }
            } else if (isNativeFlac && remuxFmp4ToFlac) {
                // Persist a clean tagged copy in verified_flac for native FLAC streams as well
                val target = verifiedFlacFile(songId)
                runCatching {
                    extractedFile.copyTo(target, overwrite = true)
                    extractedFile.delete()
                    finalFile = target
                    finalExt = "flac"
                    shouldDeleteFinal = false
                }
            }

            if (tagFlacMetadata && finalExt == "flac" && hasFlacMagic(finalFile)) {
                val input = buildFlacMetadataInput(songId)
                AudioCoreBridge.writeFlacMetadata(finalFile.absolutePath, input)
            }

            return PreparedAudio(
                file = finalFile,
                extension = finalExt,
                deleteOnCleanup = shouldDeleteFinal,
            )
        }

        private fun buildFlacMetadataInput(songId: String): CoreFlacMetadataInput {
            val song = database.getSongByIdBlocking(songId)
            val format = database.getFormatByIdBlocking(songId)
            val trackNumber = database.getTrackNumberBySongIdBlocking(songId)?.takeIf { it > 0 }
            val lyricsRaw =
                runCatching { runBlocking { database.getLyricsById(songId)?.lyrics } }
                    .getOrNull()
                    ?.takeIf { it.isNotBlank() && it != LyricsEntity.LYRICS_NOT_FOUND }

            val isSynced = lyricsRaw != null && LRC_TIMESTAMP_REGEX.containsMatchIn(lyricsRaw)
            val syncedLyrics = if (isSynced) lyricsRaw else null
            val plainLyrics =
                lyricsRaw?.let { raw ->
                    if (isSynced) {
                        raw.lineSequence()
                            .map { line -> line.replace(LRC_TIMESTAMP_REGEX, "").trim() }
                            .filter { it.isNotEmpty() }
                            .joinToString("\n")
                            .takeIf { it.isNotBlank() }
                    } else {
                        raw
                    }
                }

            val artworkBytes = resolveCoverArtBytes(songId, song?.song?.thumbnailUrl)
            val artworkMime = artworkBytes?.let(::detectImageMimeType)

            val artistNames = song?.artists?.mapNotNull { it.name.takeIf(String::isNotBlank) }.orEmpty()
            val artistJoined = artistNames.joinToString(", ").takeIf { it.isNotBlank() }
            val albumArtist = artistNames.firstOrNull()
            val albumTitle =
                song?.album?.title?.takeIf(String::isNotBlank)
                    ?: song?.song?.albumName?.takeIf(String::isNotBlank)

            val lufsFormatted =
                format?.perceptualLoudnessDb?.let { "%.2f LUFS".format(Locale.US, it) }

            return CoreFlacMetadataInput(
                title = song?.song?.title?.takeIf(String::isNotBlank),
                artist = artistJoined,
                albumArtist = albumArtist,
                album = albumTitle,
                trackNumber = trackNumber,
                year = song?.song?.year?.takeIf { it > 0 } ?: song?.album?.year?.takeIf { it > 0 },
                syncedLyrics = syncedLyrics,
                plainLyrics = plainLyrics,
                lufs = lufsFormatted,
                coverArtBytes = artworkBytes,
                coverArtMime = artworkMime,
                preserveExistingComments = true,
            )
        }

        private fun resolveCoverArtBytes(
            songId: String,
            thumbnailUrl: String?,
        ): ByteArray? {
            val cachedArt = downloadedArtworkRepository.resolveFileForMediaId(songId)
            if (cachedArt != null && cachedArt.exists() && cachedArt.length() > 0L) {
                return runCatching { cachedArt.readBytes() }.getOrNull()
            }
            val url = thumbnailUrl?.takeIf { it.startsWith("http", ignoreCase = true) } ?: return null
            return fetchBytes(url)
        }

        private fun fetchBytes(url: String): ByteArray? =
            runCatching {
                val conn = URL(url).openConnection() as HttpURLConnection
                conn.connectTimeout = 10_000
                conn.readTimeout = 15_000
                conn.requestMethod = "GET"
                conn.setRequestProperty("User-Agent", "ArchiveTune")
                conn.instanceFollowRedirects = true
                try {
                    if (conn.responseCode !in 200..299) return@runCatching null
                    val contentType = conn.contentType.orEmpty()
                    if (contentType.isNotBlank() && !contentType.startsWith("image/")) {
                        return@runCatching null
                    }
                    conn.inputStream.use { it.readBytes() }.takeIf { it.isNotEmpty() }
                } finally {
                    conn.disconnect()
                }
            }.getOrNull()

        private fun verifyFileIntegrity(
            file: File,
            isFlacFile: Boolean,
        ): Pair<Boolean, String> {
            if (!file.exists() || file.length() <= 0L) {
                return false to "FAILED: Empty or missing file"
            }
            if (isFlacFile) {
                val res = AudioCoreBridge.verifyFlacIntegrity(file.absolutePath)
                if (res != null) {
                    return if (res.valid) {
                        val totalSamples = maxOf(res.decodedTotalSamples, res.streaminfoTotalSamples)
                        val durationMs = if (res.sampleRate > 0) totalSamples * 1000L / res.sampleRate else 0L
                        true to "VERIFIED_FLAC (${res.sampleRate / 1000}kHz/${res.bitsPerSample}bit, ${durationMs}ms)"
                    } else {
                        false to "FAILED: ${res.errorMessage ?: "Invalid FLAC stream"}"
                    }
                }
                // Fallback header check only when native lib is unavailable (e.g., host JVM unit test)
                return if (hasFlacMagic(file) && file.length() > 42L) {
                    true to "VERIFIED_HEADER"
                } else {
                    false to "FAILED: Missing fLaC header"
                }
            }
            return true to "VERIFIED_SIZE (${file.length()} bytes)"
        }

        private fun writeToUserFolder(
            songId: String,
            sourceFile: File,
            extension: String,
            richMeta: CoreRichAudioMetadata?,
            treeUri: Uri?,
            template: String?,
        ): TrackExportResult {
            val song = database.getSongByIdBlocking(songId)
            val trackNumber =
                database.getTrackNumberBySongIdBlocking(songId)?.takeIf { it > 0 }
                    ?: richMeta?.trackNumber

            val metadata =
                TrackPathMetadata(
                    title = song?.song?.title?.takeIf(String::isNotBlank) ?: richMeta?.title ?: songId,
                    artist =
                        song?.artists?.joinToString(", ") { it.name }?.takeIf(String::isNotBlank)
                            ?: richMeta?.artist,
                    albumArtist =
                        song?.artists?.firstOrNull()?.name?.takeIf(String::isNotBlank)
                            ?: richMeta?.albumArtist,
                    album =
                        song?.album?.title?.takeIf(String::isNotBlank)
                            ?: song?.song?.albumName?.takeIf(String::isNotBlank)
                            ?: richMeta?.album,
                    trackNumber = trackNumber,
                    discNumber = richMeta?.discNumber,
                    year =
                        song?.song?.year?.takeIf { it > 0 }
                            ?: song?.album?.year?.takeIf { it > 0 }
                            ?: richMeta?.year,
                    songId = songId,
                    extension = extension,
                )

            val formatted = ExportPathTemplate.formatRelativePath(template, metadata)
            val mimeType = extensionToMimeType(formatted.extension)

            if (treeUri != null) {
                return exportViaSaf(treeUri, sourceFile, formatted, mimeType)
            }

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                return exportViaMediaStore(sourceFile, formatted, mimeType)
            }

            return exportViaLegacyMusicDir(sourceFile, formatted)
        }

        private fun exportViaSaf(
            treeUri: Uri,
            sourceFile: File,
            formatted: FormattedExportPath,
            mimeType: String,
        ): TrackExportResult =
            runCatching {
                val resolver = context.contentResolver
                val rootDocId = DocumentsContract.getTreeDocumentId(treeUri)
                var currentDirUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, rootDocId)
                val pickedDisplayName = queryDisplayName(currentDirUri)
                val dirSegments =
                    ExportPathTemplate.safDirectorySegments(formatted, pickedDisplayName)

                for (segment in dirSegments) {
                    currentDirUri = findOrCreateSafDirectory(treeUri, currentDirUri, segment)
                        ?: return TrackExportResult(
                            success = false,
                            error = "Failed to create SAF folder '$segment'",
                        )
                }

                // Replace any pre-existing file with the same name so re-exports don't duplicate as " (1)".
                findSafChildByName(treeUri, currentDirUri, formatted.fileName)?.first?.let { existingUri ->
                    runCatching { DocumentsContract.deleteDocument(resolver, existingUri) }
                }

                val targetUri =
                    DocumentsContract.createDocument(
                        resolver,
                        currentDirUri,
                        mimeType,
                        formatted.fileName,
                    ) ?: return TrackExportResult(
                        success = false,
                        error = "DocumentsContract.createDocument returned null for ${formatted.fileName}",
                    )

                resolver.openOutputStream(targetUri, "w")?.use { out ->
                    BufferedOutputStream(out, COPY_BUFFER_BYTES).use { bufOut ->
                        FileInputStream(sourceFile).use { input ->
                            BufferedInputStream(input, COPY_BUFFER_BYTES).use { bufIn ->
                                bufIn.copyTo(bufOut)
                            }
                        }
                        bufOut.flush()
                    }
                } ?: return TrackExportResult(
                    success = false,
                    error = "Unable to open output stream for SAF URI",
                )

                TrackExportResult(
                    success = true,
                    exportedUri = targetUri.toString(),
                    exportedPath = formatted.fullRelativePath,
                    container = formatted.extension.uppercase(Locale.US),
                )
            }.getOrElse { error ->
                Timber.tag(TAG).e(error, "SAF export failed for %s", formatted.fullRelativePath)
                TrackExportResult(success = false, error = error.message ?: "SAF export failed")
            }

        private fun exportViaMediaStore(
            sourceFile: File,
            formatted: FormattedExportPath,
            mimeType: String,
        ): TrackExportResult =
            runCatching {
                val resolver = context.contentResolver
                val collection = MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
                val values =
                    ContentValues().apply {
                        put(MediaStore.Audio.Media.DISPLAY_NAME, formatted.fileName)
                        put(MediaStore.Audio.Media.MIME_TYPE, mimeType)
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                            put(MediaStore.Audio.Media.RELATIVE_PATH, formatted.mediaStoreRelativeDirectory)
                            put(MediaStore.Audio.Media.IS_PENDING, 1)
                        }
                    }

                val uri =
                    resolver.insert(collection, values)
                        ?: return TrackExportResult(
                            success = false,
                            error = "MediaStore insert returned null",
                        )

                try {
                    resolver.openOutputStream(uri, "w")?.use { out ->
                        BufferedOutputStream(out, COPY_BUFFER_BYTES).use { bufOut ->
                            FileInputStream(sourceFile).use { input ->
                                BufferedInputStream(input, COPY_BUFFER_BYTES).use { bufIn ->
                                    bufIn.copyTo(bufOut)
                                }
                            }
                            bufOut.flush()
                        }
                    } ?: error("MediaStore openOutputStream returned null")

                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        val publish =
                            ContentValues().apply {
                                put(MediaStore.Audio.Media.IS_PENDING, 0)
                            }
                        resolver.update(uri, publish, null, null)
                    }

                    TrackExportResult(
                        success = true,
                        exportedUri = uri.toString(),
                        exportedPath = "${formatted.mediaStoreRelativeDirectory}/${formatted.fileName}",
                        container = formatted.extension.uppercase(Locale.US),
                    )
                } catch (e: Throwable) {
                    runCatching { resolver.delete(uri, null, null) }
                    throw e
                }
            }.getOrElse { error ->
                Timber.tag(TAG).e(error, "MediaStore export failed for %s", formatted.fullRelativePath)
                TrackExportResult(success = false, error = error.message ?: "MediaStore export failed")
            }

        @Suppress("DEPRECATION")
        private fun exportViaLegacyMusicDir(
            sourceFile: File,
            formatted: FormattedExportPath,
        ): TrackExportResult =
            runCatching {
                val baseDir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MUSIC)
                val relativeDirs =
                    formatted.directorySegments
                        .let { segs ->
                            if (segs.firstOrNull().equals("Music", ignoreCase = true)) segs.drop(1) else segs
                        }
                val targetDir =
                    relativeDirs.fold(baseDir) { acc, seg -> File(acc, seg) }.apply { mkdirs() }
                val targetFile = File(targetDir, formatted.fileName)
                sourceFile.copyTo(targetFile, overwrite = true)
                TrackExportResult(
                    success = true,
                    exportedUri = Uri.fromFile(targetFile).toString(),
                    exportedPath = targetFile.absolutePath,
                    container = formatted.extension.uppercase(Locale.US),
                )
            }.getOrElse { error ->
                TrackExportResult(success = false, error = error.message ?: "Legacy export failed")
            }

        private fun findOrCreateSafDirectory(
            treeUri: Uri,
            parentDocUri: Uri,
            displayName: String,
        ): Uri? {
            val existing = findSafChildByName(treeUri, parentDocUri, displayName)
            if (existing != null && existing.second == DocumentsContract.Document.MIME_TYPE_DIR) {
                return existing.first
            }
            return DocumentsContract.createDocument(
                context.contentResolver,
                parentDocUri,
                DocumentsContract.Document.MIME_TYPE_DIR,
                displayName,
            )
        }

        private fun findSafChildByName(
            treeUri: Uri,
            parentDocUri: Uri,
            targetName: String,
        ): Pair<Uri, String>? {
            val resolver = context.contentResolver
            val childrenUri =
                DocumentsContract.buildChildDocumentsUriUsingTree(
                    treeUri,
                    DocumentsContract.getDocumentId(parentDocUri),
                )
            val projection =
                arrayOf(
                    DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                    DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                    DocumentsContract.Document.COLUMN_MIME_TYPE,
                )
            return runCatching {
                resolver.query(childrenUri, projection, null, null, null)?.use { cursor ->
                    val idCol = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
                    val nameCol = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
                    val mimeCol = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_MIME_TYPE)
                    while (cursor.moveToNext()) {
                        val name = if (nameCol >= 0) cursor.getString(nameCol) else null
                        if (name == targetName && idCol >= 0) {
                            val docId = cursor.getString(idCol)
                            val mime = if (mimeCol >= 0) cursor.getString(mimeCol).orEmpty() else ""
                            return@use DocumentsContract.buildDocumentUriUsingTree(treeUri, docId) to mime
                        }
                    }
                    null
                }
            }.getOrNull()
        }

        private fun queryDisplayName(docUri: Uri): String? =
            runCatching {
                context.contentResolver.query(
                    docUri,
                    arrayOf(DocumentsContract.Document.COLUMN_DISPLAY_NAME),
                    null,
                    null,
                    null,
                )?.use { cursor ->
                    if (cursor.moveToFirst()) cursor.getString(0) else null
                }
            }.getOrNull()

        private fun buildMergedAuditEntity(
            songId: String,
            existing: TrackAuditEntity?,
            formatEntity: FormatEntity?,
            targetCeilingRaw: String?,
            richMeta: CoreRichAudioMetadata?,
            auditReport: CoreAuditReport?,
            fileSizeBytes: Long,
            fallbackExtension: String,
            integrityOk: Boolean,
            integrityMessage: String,
            exportedUri: String?,
            exportedPath: String?,
        ): TrackAuditEntity {
            val container =
                richMeta?.container?.takeIf { it.isNotBlank() && !it.equals("unknown", ignoreCase = true) }
                    ?: auditReport?.container?.takeIf { it.isNotBlank() }
                    ?: existing?.container
                    ?: when (fallbackExtension.lowercase(Locale.US)) {
                        "flac" -> "Native FLAC"
                        "m4a", "mp4" -> if (formatEntity?.codecs?.contains("flac", ignoreCase = true) == true) "fMP4/DASH" else "M4A"
                        "webm", "opus" -> "Opus"
                        else -> fallbackExtension.uppercase(Locale.US)
                    }
            val codec =
                richMeta?.codec?.takeIf { it.isNotBlank() && !it.equals("unknown", ignoreCase = true) }
                    ?: auditReport?.codec?.takeIf { it.isNotBlank() }
                    ?: existing?.codec
                    ?: formatEntity?.codecs?.takeIf { it.isNotBlank() }
                    ?: fallbackExtension.uppercase(Locale.US)
            val sampleRate =
                richMeta?.sampleRate?.takeIf { it > 0 }
                    ?: auditReport?.sampleRate?.takeIf { it > 0 }
                    ?: existing?.sampleRate
                    ?: formatEntity?.sampleRate
            val bitDepth =
                richMeta?.bitDepth?.takeIf { it > 0 }
                    ?: auditReport?.bitDepth?.takeIf { it > 0 }
                    ?: existing?.bitDepth
            val bitrateKbps =
                richMeta?.averageBitrateKbps?.takeIf { it > 0 }
                    ?: auditReport?.bitrateKbps?.takeIf { it > 0 }
                    ?: existing?.bitrateKbps
                    ?: formatEntity?.bitrate?.takeIf { it > 0 }?.div(1000)

            val now = System.currentTimeMillis()
            val resolvedVerdict = auditReport?.verdict ?: existing?.verdict
            val isLocalFile = mediaStoreAudioUri(songId) != null
            val ceilingName = if (isLocalFile) null else existing?.targetQualityCeiling ?: targetCeilingRaw
            val ceilingEnum = DownloadProviderResolver.parseQualityCeiling(ceilingName)
            val isLosslessActual = codec.equals("FLAC", ignoreCase = true) || container.contains("FLAC", ignoreCase = true)
            val computedDowngraded =
                !isLocalFile && (existing?.isDowngraded
                    ?: (ceilingEnum != moe.rukamori.archivetune.constants.TargetQualityCeiling.LOSSY && !isLosslessActual))

            return TrackAuditEntity(
                songId = songId,
                container = container,
                codec = codec,
                sampleRate = sampleRate,
                bitDepth = bitDepth,
                bitrateKbps = bitrateKbps,
                fileSizeBytes = fileSizeBytes.takeIf { it > 0L } ?: richMeta?.fileSizeBytes ?: existing?.fileSizeBytes,
                exportedUri = exportedUri,
                exportedPath = exportedPath,
                sourceProvider = existing?.sourceProvider,
                targetQualityCeiling = ceilingName,
                isDowngraded = computedDowngraded,
                downgradeReason =
                    if (computedDowngraded) {
                        existing?.downgradeReason
                            ?: "Requested ${DownloadProviderResolver.ceilingLabel(ceilingEnum)}, actual $container ($codec)"
                    } else {
                        null
                    },
                isFlacVerified = if (isLosslessActual) integrityOk else existing?.isFlacVerified,
                integrityStatus = integrityMessage,
                lufs = richMeta?.integratedLufs?.toDouble() ?: formatEntity?.perceptualLoudnessDb?.toDouble() ?: existing?.lufs,
                truePeakDb = richMeta?.truePeakDb?.toDouble() ?: existing?.truePeakDb,
                replayGainTrackGain = richMeta?.replaygainTrackGain ?: existing?.replayGainTrackGain,
                replayGainTrackPeak = richMeta?.replaygainTrackPeak ?: existing?.replayGainTrackPeak,
                coverArtWidth = richMeta?.coverArtWidth ?: existing?.coverArtWidth,
                coverArtHeight = richMeta?.coverArtHeight ?: existing?.coverArtHeight,
                hasCoverArt = (richMeta?.hasCoverArt == true) || existing?.hasCoverArt == true,
                hasSyncedLyrics = (richMeta?.hasSyncedLyrics == true) || existing?.hasSyncedLyrics == true,
                hasPlainLyrics = (richMeta?.hasPlainLyrics == true) || existing?.hasPlainLyrics == true,
                isrc = richMeta?.isrc ?: existing?.isrc,
                verdict = resolvedVerdict,
                cutoffHz = auditReport?.cutoffHz?.toDouble() ?: existing?.cutoffHz,
                rollOffHz = auditReport?.rollOffHz?.toDouble() ?: existing?.rollOffHz,
                nyquistHz = auditReport?.nyquistHz?.toDouble() ?: existing?.nyquistHz,
                highBandEnergyRatio = auditReport?.highBandEnergyRatio ?: existing?.highBandEnergyRatio,
                confidence = auditReport?.confidence?.toDouble() ?: existing?.confidence,
                reason = auditReport?.reason ?: existing?.reason,
                summary = auditReport?.summary ?: existing?.summary,
                auditedAt = if (auditReport != null) now else existing?.auditedAt,
                updatedAt = now,
            )
        }

        private fun hasFlacMagic(file: File): Boolean {
            if (!file.exists() || file.length() < 4L) return false
            val header = ByteArray(4)
            runCatching {
                FileInputStream(file).use { it.read(header) }
            }.getOrNull() ?: return false
            return header[0] == 'f'.code.toByte() &&
                header[1] == 'L'.code.toByte() &&
                header[2] == 'a'.code.toByte() &&
                header[3] == 'C'.code.toByte()
        }

        private fun hasFtypMagic(file: File): Boolean {
            if (!file.exists() || file.length() < 8L) return false
            val header = ByteArray(8)
            runCatching {
                FileInputStream(file).use { it.read(header) }
            }.getOrNull() ?: return false
            return header[4] == 'f'.code.toByte() &&
                header[5] == 't'.code.toByte() &&
                header[6] == 'y'.code.toByte() &&
                header[7] == 'p'.code.toByte()
        }

        private fun detectImageMimeType(bytes: ByteArray): String =
            when {
                bytes.size >= 8 &&
                    bytes[0] == 0x89.toByte() &&
                    bytes[1] == 0x50.toByte() &&
                    bytes[2] == 0x4E.toByte() &&
                    bytes[3] == 0x47.toByte() -> "image/png"
                bytes.size >= 12 &&
                    bytes[0] == 'R'.code.toByte() &&
                    bytes[1] == 'I'.code.toByte() &&
                    bytes[8] == 'W'.code.toByte() &&
                    bytes[9] == 'E'.code.toByte() -> "image/webp"
                else -> "image/jpeg"
            }

        private companion object {
            const val TAG = "TrackExportManager"
            const val VERIFIED_FLAC_DIR = "verified_flac"
            const val COPY_BUFFER_BYTES = 512 * 1024
            val LRC_TIMESTAMP_REGEX = Regex("\\[\\d{2,}:\\d{2}(?:\\.\\d{2,3})?]")
        }
    }
