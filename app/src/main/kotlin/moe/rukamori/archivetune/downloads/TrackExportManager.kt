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
import androidx.media3.datasource.cache.ContentMetadata
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.NonCancellable
import moe.rukamori.archivetune.metadata.AntiRemixSwapGuard
import moe.rukamori.archivetune.metadata.AntiRemixSwapGuard.Recording
import moe.rukamori.archivetune.playback.DownloadUtil
import moe.rukamori.archivetune.db.entities.DownloadAuditEntity
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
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
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale
import java.util.UUID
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
        private val localAudio: LocalAudioFiles,
        private val downloadedArtworkRepository: DownloadedArtworkRepository,
    ) {
        private val trackLocks = Array(32) { Mutex() }

        private suspend fun <T> withTrackIo(songId: String, action: suspend () -> T): T =
            withContext(Dispatchers.IO) {
                val lock = trackLocks[(songId.hashCode() and Int.MAX_VALUE) % trackLocks.size]
                lock.withLock { action() }
            }

        private fun verifiedFlacFile(songId: String): File {
            val safeName = songId.replace(Regex("[^a-zA-Z0-9._-]"), "_")
            val dir = File(context.filesDir, VERIFIED_FLAC_DIR).apply { mkdirs() }
            return File(dir, "$safeName.flac")
        }

        internal suspend fun installUpgrade(
            id: String,
            old: TrackAuditEntity,
            source: TrackAuditEntity,
            original: LocalAudioFile,
            wanted: Recording,
            code: String,
            stream: DownloadResolutionMetadata,
            downloads: DownloadUtil,
        ): Boolean = withTrackIo(old.songId) {
            val target = context.upgradeFile(id)
            val dir = checkNotNull(target.parentFile).apply { mkdirs() }
            val temp = File.createTempFile("candidate", ".flac", dir)
            try {
                downloads.fetchUpgrade(stream.uri, temp)
                if (hasFtypMagic(temp)) {
                    val remux = File.createTempFile("native", ".flac", dir)
                    try {
                        checkNotNull(AudioCoreBridge.remuxFmp4ToFlac(temp.path, remux.path))
                        check(remux.renameTo(temp))
                    } finally {
                        remux.delete()
                    }
                }
                if (!hasFlacMagic(temp)) return@withTrackIo false
                val metadata = AudioCoreBridge.readMetadata(temp.path) ?: return@withTrackIo false
                if (!metadata.isrc.isNullOrBlank() &&
                    !AntiRemixSwapGuard.exactIsrcMatches(code, metadata.isrc)
                ) return@withTrackIo false
                val offered = Recording(stream.matchedTitle ?: return@withTrackIo false,
                    stream.matchedArtist ?: return@withTrackIo false, metadata.durationMs)
                val embedded = Recording(metadata.title?.takeIf { it.isNotBlank() } ?: offered.title,
                    metadata.artist?.takeIf { it.isNotBlank() } ?: offered.artist, metadata.durationMs)
                if (!AntiRemixSwapGuard.canSwap(wanted, embedded)) return@withTrackIo false
                val (valid, status) = verifyPreparedAudio(old.songId, PreparedAudio(temp, "flac", true), true, metadata)
                if (!valid) return@withTrackIo false
                val report = AudioCoreBridge.auditFile(temp.path) ?: return@withTrackIo false
                if (!improves(source, report, wanted, offered)) return@withTrackIo false
                val current = downloads.downloads.value[id] ?: return@withTrackIo false
                if (localAudio.download(current)?.fingerprint != original.fingerprint) return@withTrackIo false
                val row = buildMergedAuditEntity(old.songId, old, null, "HI_RES_24", metadata, report,
                    temp.length(), "flac", true, status, null, null).copy(
                    isrc = code, sourceProvider = stream.sourceProvider, targetQualityCeiling = "HI_RES_24",
                    isDowngraded = false, downgradeReason = null, isFlacVerified = true,
                )
                currentCoroutineContext().ensureActive()
                withContext(NonCancellable) {
                    atomicPublish(temp, target) {
                        val audio = checkNotNull(localAudio.upgraded(id))
                        database.withTransaction {
                            check(getTrackAuditBlocking(old.songId) == old)
                            upsertDownloadAudit(DownloadAuditEntity(id, audio.fingerprint, audio.length,
                                audio.lastModified, System.currentTimeMillis(), report))
                            upsert(row)
                        }
                    }
                }
                true
            } finally {
                temp.delete()
            }
        }

        fun removeManagedArtifacts(downloadId: String) {
            context.upgradeFile(downloadId).delete()
            val songId = DownloadSourceConfig.downloadIdToSongId(downloadId)
            runCatching { verifiedFlacFile(songId).delete() }
        }

        /**
         * Runs full verification, optional fMP4->FLAC remux + tagging, acoustic audit,
         * DB persistence, and optional auto-export to the user's configured folder.
         */
        suspend fun processCompletedDownload(downloadId: String): TrackAuditEntity? =
            withTrackIo(DownloadSourceConfig.downloadIdToSongId(downloadId)) {
                val songId = DownloadSourceConfig.downloadIdToSongId(downloadId)
                val prefs = runCatching { context.dataStore.data.first() }.getOrNull()
                val autoExport = prefs?.get(AutoExportToUserFolderKey) ?: false
                val exportTreeUri = prefs?.get(ExportFolderUriKey)?.takeIf { it.isNotBlank() }?.toUri()
                val pathTemplate = prefs?.get(ExportPathTemplateKey)
                val targetCeilingRaw = prefs?.get(TargetQualityCeilingKey)

                val snapshot = localAudio.download(downloadId)
                val prepared =
                    prepareWorkingAudioFile(
                        songId = songId,
                        preferredCacheKey = downloadId,
                        remuxFmp4ToFlac = true,
                        tagFlacMetadata = true,
                        completedDownloadOnly = true,
                    ) ?: run {
                        verifiedFlacFile(songId).delete()
                        val existing = database.getTrackAuditBlocking(songId) ?: TrackAuditEntity(songId = songId)
                        val failed = existing.copy(
                            isFlacVerified = false,
                            integrityStatus = "FAILED: Incomplete cached download",
                            verdict = null,
                            auditedAt = null,
                            updatedAt = System.currentTimeMillis(),
                        )
                        database.upsert(failed)
                        return@withTrackIo failed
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
                        verifyPreparedAudio(
                            songId, prepared, isFlacFile, richMeta,
                            existingAudit?.targetQualityCeiling ?: targetCeilingRaw,
                            enforceCeiling = true,
                        )

                    if (integrityOk && isFlacFile) publishVerifiedFlac(songId, workingFile)
                    else verifiedFlacFile(songId).delete()

                    // The prepared copy can be remuxed or tagged. Key the acoustic
                    // result by the original download, which supplies its audio.
                    val auditReport = if (integrityOk) withContext(audioAnalysisDispatcher) {
                        if (snapshot == null) return@withContext AudioCoreBridge.auditFile(workingFile.absolutePath)
                        val cached = database.downloadAudit(downloadId)
                        val entry = cachedAudit(downloadId, snapshot, cached) {
                            AudioCoreBridge.auditFile(workingFile.absolutePath)
                        }
                        if (entry != null && entry !== cached && localAudio.download(downloadId)?.fingerprint == snapshot.fingerprint) {
                            database.upsertDownloadAudit(entry)
                        }
                        entry?.report
                    } else null

                    var exportedUri = existingAudit?.exportedUri
                    var exportedPath = existingAudit?.exportedPath

                    if (autoExport && integrityOk) {
                        val exportOutcome =
                            writeToUserFolder(
                                songId = songId,
                                sourceFile = workingFile,
                                extension = if (isFlacFile) "flac" else ext,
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
            withTrackIo(songId) {
                val existing = database.getTrackAuditBlocking(songId)
                if (!forceReaudit && existing?.auditedAt != null && existing.verdict != null) {
                    return@withTrackIo existing
                }

                val prepared =
                    prepareWorkingAudioFile(
                        songId = songId,
                        preferredCacheKey = null,
                        remuxFmp4ToFlac = false,
                        tagFlacMetadata = false,
                    ) ?: return@withTrackIo existing

                try {
                    val workingFile = prepared.file
                    val richMeta = AudioCoreBridge.readMetadata(workingFile.absolutePath)
                    val isFlacFile =
                        prepared.extension.equals("flac", ignoreCase = true) ||
                            hasFlacMagic(workingFile) ||
                            richMeta?.codec.equals("FLAC", ignoreCase = true)
                    val (integrityOk, integrityMessage) =
                        verifyPreparedAudio(songId, prepared, isFlacFile, richMeta)
                    val auditReport = if (integrityOk) AudioCoreBridge.auditFile(workingFile.absolutePath) else null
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
            withTrackIo(songId) {
                val prepared =
                    prepareWorkingAudioFile(
                        songId = songId,
                        preferredCacheKey = null,
                        remuxFmp4ToFlac = false,
                        tagFlacMetadata = false,
                    ) ?: return@withTrackIo null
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
            withTrackIo(songId) {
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
                        ?: return@withTrackIo TrackExportResult(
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
                    val existing = database.getTrackAuditBlocking(songId)
                    val (integrityOk, integrityMessage) =
                        verifyPreparedAudio(
                            songId, prepared, isFlacFile, richMeta,
                            existing?.targetQualityCeiling ?: targetCeilingRaw,
                            enforceCeiling = mediaStoreAudioUri(songId) == null,
                        )
                    if (!integrityOk) {
                        return@withTrackIo TrackExportResult(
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
            val preparationFailure: String? = null,
        )

        private fun prepareContentAudio(uri: Uri): PreparedAudio? {
            var tempFile: File? = null
            return runCatching {
                val resolver = context.contentResolver
                val extension = queryDisplayName(uri)?.substringAfterLast('.', "")?.takeIf { it.isNotBlank() }
                    ?: resolver.getType(uri)?.let(MimeTypeMap.getSingleton()::getExtensionFromMimeType)
                    ?: "audio"
                val dir = File(context.cacheDir, "audit_tmp").apply { mkdirs() }
                resolver.openInputStream(uri)?.use { input ->
                    val file = File.createTempFile("local_audio_", ".$extension", dir)
                    tempFile = file
                    file.outputStream().buffered(COPY_BUFFER_BYTES).use { output ->
                        input.copyTo(output, COPY_BUFFER_BYTES)
                    }
                    if (file.length() <= 0L) return@use null
                    val actualExtension = if (hasFlacMagic(file)) "flac" else extension
                    PreparedAudio(file, actualExtension, deleteOnCleanup = true)
                }
            }.getOrNull().also { prepared ->
                if (prepared == null) tempFile?.delete()
            }
        }

        private suspend fun prepareWorkingAudioFile(
            songId: String,
            preferredCacheKey: String?,
            remuxFmp4ToFlac: Boolean,
            tagFlacMetadata: Boolean,
            completedDownloadOnly: Boolean = false,
        ): PreparedAudio? {
            if (!completedDownloadOnly) {
                val upgraded = if (preferredCacheKey == null) context.upgradedSong(songId)
                    else context.upgradeFile(preferredCacheKey).takeIf { it.isFile }
                if (upgraded != null) {
                    if (!tagFlacMetadata) return PreparedAudio(upgraded, "flac", false)
                    val copy = File.createTempFile("export", ".flac", context.cacheDir)
                    try {
                        upgraded.copyTo(copy, overwrite = true)
                        checkNotNull(AudioCoreBridge.writeFlacMetadata(copy.path, buildFlacMetadataInput(songId)))
                        return PreparedAudio(copy, "flac", true)
                    } catch (failure: Throwable) {
                        copy.delete()
                        throw failure
                    }
                }
            }
            // 1. Prefer already-verified local native FLAC when present (unless caller wants a specific cache key remuxed)
            val verifiedLocal = verifiedFlacFile(songId)
            if (preferredCacheKey == null && !tagFlacMetadata && verifiedLocal.length() > 0L) {
                return PreparedAudio(
                    file = verifiedLocal,
                    extension = "flac",
                    deleteOnCleanup = false,
                )
            }

            if (!remuxFmp4ToFlac) {
                mediaStoreAudioUri(songId)?.let(::prepareContentAudio)?.let { return it }
            }

            // 2. Locate cached spans in downloadCache or playerCache
            val candidateKeys =
                if (completedDownloadOnly) listOfNotNull(preferredCacheKey) else buildList {
                    preferredCacheKey?.let { add(it) }
                    addAll(DownloadSourceConfig.songIdToDownloadIds(songId))
                }.distinct()

            val caches = if (completedDownloadOnly || tagFlacMetadata) listOf(downloadCache) else listOf(downloadCache, playerCache)
            val foundSpans = caches.firstNotNullOfOrNull { cache ->
                candidateKeys.firstNotNullOfOrNull { key -> completeSpans(cache, key) }
            }
            if (foundSpans == null) {
                if (completedDownloadOnly) return null
                if (verifiedLocal.length() > 0L && preferredCacheKey == null) {
                    return PreparedAudio(verifiedLocal, "flac", deleteOnCleanup = false)
                }
                return (mediaStoreAudioUri(songId) ?: database.getTrackAuditBlocking(songId)?.exportedUri?.toUri())
                    ?.let(::prepareContentAudio)
            }

            val detectedExt = detectAudioExtensionFromSpans(foundSpans)
            val tempDir = File(context.cacheDir, "audit_tmp").apply { mkdirs() }
            val safeId = songId.replace(Regex("[^a-zA-Z0-9._-]"), "_")
            val extractedFile = File(tempDir, "${safeId}_${System.nanoTime()}.$detectedExt")

            val extractOk =
                runCatching {
                    FileOutputStream(extractedFile).use { out ->
                        BufferedOutputStream(out, COPY_BUFFER_BYTES).use { bufOut ->
                            foundSpans.forEach { span ->
                                val spanFile = checkNotNull(span.file)
                                FileInputStream(spanFile).use { input ->
                                    BufferedInputStream(input, COPY_BUFFER_BYTES).use { bufIn ->
                                        check(bufIn.copyTo(bufOut) == span.length)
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
            var preparationFailure: String? = null

            if (shouldAttemptFlacRemux) {
                val remuxTemp = File(tempDir, "${safeId}_remux_${System.nanoTime()}.flac")
                val remuxRes = AudioCoreBridge.remuxFmp4ToFlac(extractedFile.absolutePath, remuxTemp.absolutePath)
                if (remuxRes != null && hasFlacMagic(remuxTemp)) {
                    extractedFile.delete()
                    finalFile = remuxTemp
                    finalExt = "flac"
                } else {
                    remuxTemp.delete()
                    preparationFailure = "FLAC remux failed"
                }
            }

            if (tagFlacMetadata && finalExt == "flac" && hasFlacMagic(finalFile)) {
                try {
                    val input = buildFlacMetadataInput(songId)
                    if (AudioCoreBridge.writeFlacMetadata(finalFile.absolutePath, input) == null) {
                        preparationFailure = "Unable to write FLAC metadata"
                    }
                } catch (e: Exception) {
                    finalFile.delete()
                    throw e
                }
            }

            return PreparedAudio(
                file = finalFile,
                extension = finalExt,
                deleteOnCleanup = true,
                preparationFailure = preparationFailure,
            )
        }

        private fun completeSpans(cache: Cache, key: String): List<CacheSpan>? =
            runCatching {
                val spans = cache.getCachedSpans(key).sortedBy { it.position }
                val length = ContentMetadata.getContentLength(cache.getContentMetadata(key))
                spans.takeIf {
                    isCompleteAudioCache(length, spans.map { AudioCacheSpan(it.position, it.length, it.file?.length()) })
                }
            }.getOrNull()

        private fun publishVerifiedFlac(songId: String, source: File) {
            val target = verifiedFlacFile(songId)
            val staging = File.createTempFile("verified_", ".tmp", target.parentFile)
            try {
                source.copyTo(staging, overwrite = true)
                check(staging.length() == source.length() && staging.renameTo(target))
            } finally {
                staging.delete()
            }
        }

        private suspend fun buildFlacMetadataInput(songId: String): CoreFlacMetadataInput {
            val song = database.getSongByIdBlocking(songId)
            val format = database.getFormatByIdBlocking(songId)
            val trackNumber = database.getTrackNumberBySongIdBlocking(songId)?.takeIf { it > 0 }
            val lyricsRaw =
                database.getLyricsById(songId)?.lyrics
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
                ?.takeIf { detectImageMimeType(it) != null }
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
            if (cachedArt != null && cachedArt.length() in 1L..MAX_ARTWORK_BYTES.toLong()) {
                runCatching { cachedArt.readBytes() }.getOrNull()
                    ?.takeIf { detectImageMimeType(it) != null }
                    ?.let { return it }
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
                    if (conn.contentLengthLong > MAX_ARTWORK_BYTES) return@runCatching null
                    conn.inputStream.use { input ->
                        val output = ByteArrayOutputStream()
                        val buffer = ByteArray(16 * 1024)
                        while (true) {
                            val read = input.read(buffer)
                            if (read == -1) break
                            if (output.size() + read > MAX_ARTWORK_BYTES) return@runCatching null
                            output.write(buffer, 0, read)
                        }
                        output.toByteArray().takeIf { it.isNotEmpty() }
                    }
                } finally {
                    conn.disconnect()
                }
            }.getOrNull()

        private fun verifyPreparedAudio(
            songId: String,
            prepared: PreparedAudio,
            isFlacFile: Boolean,
            metadata: CoreRichAudioMetadata?,
            ceilingName: String? = null,
            enforceCeiling: Boolean = false,
        ): Pair<Boolean, String> {
            prepared.preparationFailure?.let { return false to "FAILED: $it" }
            val file = prepared.file
            val size = file.length()
            if (size <= 0L || (metadata != null && metadata.fileSizeBytes > 0L && metadata.fileSizeBytes != size)) {
                return false to "FAILED: Invalid file size"
            }
            val expectedMs = (database.getSongByIdBlocking(songId)?.song?.duration ?: 0) * 1000L
            if (!isFlacFile) {
                val durationMs = metadata?.durationMs ?: 0L
                if (durationMs > 0L && !matchesTrackDuration(durationMs, expectedMs)) {
                    return false to "FAILED: Unexpected audio duration"
                }
                return true to "VERIFIED_SIZE ($size bytes)"
            }
            if (size <= 42L || !hasFlacMagic(file)) return false to "FAILED: Missing native FLAC header or frames"
            val result = AudioCoreBridge.verifyFlacIntegrity(file.absolutePath)
                ?: return false to "FAILED: FLAC verification unavailable"
            if (!result.valid || result.sampleRate <= 0 || result.decodedTotalSamples <= 0L ||
                result.frameCount <= 0L || result.crcMismatches != 0 ||
                (result.streaminfoTotalSamples > 0 && result.streaminfoTotalSamples != result.decodedTotalSamples)
            ) return false to "FAILED: ${result.errorMessage ?: "Invalid FLAC stream"}"
            val durationMs = result.decodedTotalSamples * 1000L / result.sampleRate
            if (!matchesTrackDuration(durationMs, expectedMs)) return false to "FAILED: Unexpected FLAC duration"
            val ceiling = DownloadProviderResolver.parseQualityCeiling(ceilingName)
            if (enforceCeiling && DownloadProviderResolver.exceedsCeiling(ceiling, true, result.sampleRate, metadata?.bitDepth)) {
                return false to "FAILED: Audio exceeds ${DownloadProviderResolver.ceilingLabel(ceiling)}"
            }
            return true to "VERIFIED_FLAC ($size bytes, ${durationMs}ms)"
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
                val previousUri = database.getTrackAuditBlocking(songId)?.exportedUri?.toUri()
                return exportViaMediaStore(sourceFile, formatted, mimeType, previousUri)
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

                val existingUri = findSafChildByName(treeUri, currentDirUri, formatted.fileName)?.first
                val stageName = if (existingUri == null) formatted.fileName else
                    "ArchiveTune-${UUID.randomUUID()}.${formatted.extension}"
                var targetUri =
                    DocumentsContract.createDocument(
                        resolver,
                        currentDirUri,
                        mimeType,
                        stageName,
                    ) ?: return TrackExportResult(
                        success = false,
                        error = "DocumentsContract.createDocument returned null for ${formatted.fileName}",
                    )

                var backupUri: Uri? = null
                try {
                    copyExport(sourceFile, targetUri)
                    check(exportMatches(sourceFile, targetUri)) { "The exported file failed verification" }
                    if (existingUri != null) {
                        backupUri = DocumentsContract.renameDocument(
                            resolver, existingUri, "ArchiveTune-backup-${UUID.randomUUID()}.${formatted.extension}",
                        ) ?: error("Unable to set aside the previous export")
                        targetUri = DocumentsContract.renameDocument(resolver, targetUri, formatted.fileName)
                            ?: error("Unable to publish the replacement export")
                    }
                    check(queryDisplayName(targetUri) == formatted.fileName) { "The folder changed the export filename" }
                } catch (e: Exception) {
                    runCatching { DocumentsContract.deleteDocument(resolver, targetUri) }
                    backupUri?.let { runCatching { DocumentsContract.renameDocument(resolver, it, formatted.fileName) } }
                    throw e
                }
                backupUri?.let { runCatching { DocumentsContract.deleteDocument(resolver, it) } }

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
            previousUri: Uri?,
        ): TrackExportResult =
            runCatching {
                val resolver = context.contentResolver
                val collection = MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
                val directory = formatted.mediaStoreRelativeDirectory.trimEnd('/') + "/"
                if (previousUri?.authority == MediaStore.AUTHORITY &&
                    runCatching {
                        resolver.query(previousUri, arrayOf(MediaStore.Audio.Media.RELATIVE_PATH), null, null, null)?.use {
                            it.moveToFirst() && it.getString(0) == directory
                        } == true && queryDisplayName(previousUri) == formatted.fileName &&
                            exportMatches(sourceFile, previousUri)
                    }.getOrDefault(false)
                ) {
                    return TrackExportResult(true, previousUri.toString(), directory + formatted.fileName, formatted.extension.uppercase(Locale.US))
                }
                val values =
                    ContentValues().apply {
                        put(MediaStore.Audio.Media.DISPLAY_NAME, formatted.fileName)
                        put(MediaStore.Audio.Media.MIME_TYPE, mimeType)
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                            put(MediaStore.Audio.Media.RELATIVE_PATH, directory)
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
                    copyExport(sourceFile, uri)
                    check(exportMatches(sourceFile, uri)) { "The exported file failed verification" }
                    check(queryDisplayName(uri) == formatted.fileName) { "That filename is already in use in Music" }

                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        val publish =
                            ContentValues().apply {
                                put(MediaStore.Audio.Media.IS_PENDING, 0)
                            }
                        check(resolver.update(uri, publish, null, null) == 1) { "Unable to publish the MediaStore export" }
                    }
                    TrackExportResult(
                        success = true,
                        exportedUri = uri.toString(),
                        exportedPath = directory + formatted.fileName,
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

        private fun copyExport(sourceFile: File, uri: Uri) {
            val expectedSize = sourceFile.length()
            val copied = context.contentResolver.openOutputStream(uri, "w")?.buffered(COPY_BUFFER_BYTES)?.use { output ->
                sourceFile.inputStream().use { it.copyTo(output, COPY_BUFFER_BYTES) }
            }
            check(copied == expectedSize) { "The export did not write the complete file" }
        }

        private fun exportMatches(sourceFile: File, uri: Uri): Boolean {
            context.contentResolver.openInputStream(uri)?.let(::DataInputStream)?.use { exported ->
                sourceFile.inputStream().use { source ->
                    val wanted = ByteArray(COPY_BUFFER_BYTES)
                    val actual = ByteArray(COPY_BUFFER_BYTES)
                    while (true) {
                        val count = source.read(wanted)
                        if (count == -1) return exported.read() == -1
                        exported.readFully(actual, 0, count)
                        for (index in 0 until count) {
                            if (wanted[index] != actual[index]) return false
                        }
                    }
                }
            }
            return false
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
            val isLocalFile = mediaStoreAudioUri(songId) != null
            val ceilingName = if (isLocalFile) null else existing?.targetQualityCeiling ?: targetCeilingRaw
            val ceilingEnum = DownloadProviderResolver.parseQualityCeiling(ceilingName)
            val isLosslessActual = codec.equals("FLAC", ignoreCase = true) || container.contains("FLAC", ignoreCase = true)
            val computedDowngraded = !isLocalFile &&
                DownloadProviderResolver.isDowngrade(ceilingEnum, isLosslessActual, sampleRate, bitDepth)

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
                        val actual = listOfNotNull(
                            codec,
                            bitDepth?.let { "$it-bit" },
                            sampleRate?.let { "$it Hz" },
                        ).joinToString(" ")
                        "Requested ${DownloadProviderResolver.ceilingLabel(ceilingEnum)}, actual $actual"
                    } else {
                        null
                    },
                isFlacVerified = if (isLosslessActual) integrityOk else null,
                integrityStatus = integrityMessage,
                lufs = richMeta?.integratedLufs?.toDouble() ?: formatEntity?.perceptualLoudnessDb?.toDouble() ?: existing?.lufs,
                truePeakDb = richMeta?.truePeakDb?.toDouble() ?: existing?.truePeakDb,
                replayGainTrackGain = richMeta?.replaygainTrackGain ?: existing?.replayGainTrackGain,
                replayGainTrackPeak = richMeta?.replaygainTrackPeak ?: existing?.replayGainTrackPeak,
                coverArtWidth = richMeta?.coverArtWidth ?: existing?.coverArtWidth,
                coverArtHeight = richMeta?.coverArtHeight ?: existing?.coverArtHeight,
                hasCoverArt = richMeta?.hasCoverArt ?: (existing?.hasCoverArt == true),
                hasSyncedLyrics = richMeta?.hasSyncedLyrics ?: (existing?.hasSyncedLyrics == true),
                hasPlainLyrics = richMeta?.hasPlainLyrics ?: (existing?.hasPlainLyrics == true),
                isrc = richMeta?.isrc ?: existing?.isrc,
                verdict = auditReport?.verdict,
                cutoffHz = auditReport?.cutoffHz?.toDouble(),
                rollOffHz = auditReport?.rollOffHz?.toDouble(),
                nyquistHz = auditReport?.nyquistHz?.toDouble(),
                highBandEnergyRatio = auditReport?.highBandEnergyRatio,
                confidence = auditReport?.confidence?.toDouble(),
                reason = auditReport?.reason,
                summary = auditReport?.summary,
                auditedAt = auditReport?.let { now },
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

        private fun detectImageMimeType(bytes: ByteArray): String? =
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
                bytes.size >= 3 && bytes[0] == 0xFF.toByte() && bytes[1] == 0xD8.toByte() &&
                    bytes[2] == 0xFF.toByte() -> "image/jpeg"
                else -> null
            }

        private companion object {
            const val TAG = "TrackExportManager"
            const val VERIFIED_FLAC_DIR = "verified_flac"
            const val COPY_BUFFER_BYTES = 512 * 1024
            const val MAX_ARTWORK_BYTES = 8 * 1024 * 1024
            val LRC_TIMESTAMP_REGEX = Regex("\\[\\d{2,}:\\d{2}(?:\\.\\d{2,3})?]")
        }
    }
