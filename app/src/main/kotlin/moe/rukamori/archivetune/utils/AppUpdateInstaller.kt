/*
 * ArchiveTune (2026)
 * © Rukamori — github.com/rukamori
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package moe.rukamori.archivetune.utils

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import moe.rukamori.archivetune.BuildConfig
import okhttp3.ConnectionPool
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.IOException
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.Locale
import java.util.concurrent.TimeUnit
import java.util.zip.ZipFile

object AppUpdateInstaller {
    data class Progress(
        val downloadedBytes: Long,
        val totalBytes: Long,
    ) {
        val fraction: Float?
            get() =
                totalBytes
                    .takeIf { it > 0L }
                    ?.let { downloadedBytes.toFloat() / it.toFloat() }
                    ?.coerceIn(0f, 1f)
    }

    private val client: OkHttpClient by lazy { createHttpClient() }

    /**
     * Creates an HTTP client configured for large APK downloads with GitHub redirects.
     */
    internal fun createHttpClient(): OkHttpClient =
        OkHttpClient
            .Builder()
            .connectTimeout(30, TimeUnit.SECONDS)
            .readTimeout(120, TimeUnit.SECONDS)
            .writeTimeout(30, TimeUnit.SECONDS)
            .connectionPool(ConnectionPool(2, 30, TimeUnit.SECONDS))
            .retryOnConnectionFailure(true)
            .followRedirects(true)
            .followSslRedirects(true)
            .build()

    suspend fun download(
        context: Context,
        url: String,
        onProgress: (Progress) -> Unit,
    ): Result<File> {
        if (!BuildConfig.UPDATER_AVAILABLE) {
            return Result.failure(IllegalStateException("In-app updates are disabled for this build"))
        }

        return try {
            val updateDir = File(context.applicationContext.cacheDir, UpdateDirectoryName)
            Result.success(
                downloadApkToDirectory(
                    updateDir = updateDir,
                    url = url,
                    onProgress = onProgress,
                    httpClient = client,
                    progressDispatcher = Dispatchers.Main.immediate,
                ),
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            Result.failure(e)
        }
    }

    suspend fun downloadAndInstall(
        context: Context,
        url: String,
        onProgress: (Progress) -> Unit,
    ): Result<Unit> {
        if (!BuildConfig.UPDATER_AVAILABLE) {
            return Result.failure(IllegalStateException("In-app updates are disabled for this build"))
        }

        return try {
            val updateDir = File(context.applicationContext.cacheDir, UpdateDirectoryName)
            val apkFile =
                downloadApkToDirectory(
                    updateDir = updateDir,
                    url = url,
                    onProgress = onProgress,
                    httpClient = client,
                    progressDispatcher = Dispatchers.Main.immediate,
                )
            withContext(Dispatchers.Main) {
                installApk(context, apkFile)
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            Result.failure(e)
        }
    }

    /**
     * Downloads an update APK or release archive into [updateDir] on [Dispatchers.IO], validates
     * its ZIP/APK header, and atomically moves it into place.
     */
    internal suspend fun downloadApkToDirectory(
        updateDir: File,
        url: String,
        onProgress: (Progress) -> Unit,
        httpClient: OkHttpClient = client,
        progressDispatcher: CoroutineDispatcher? = null,
    ): File =
        withContext(Dispatchers.IO) {
            if (url.isBlank()) {
                throw IOException("Update download URL is empty")
            }

            if (!updateDir.exists() && !updateDir.mkdirs()) {
                throw IOException("Could not create update cache directory")
            }
            updateDir.listFiles()?.forEach { file -> file.deleteRecursively() }

            val tempFile = File(updateDir, DownloadFileName)
            val targetApkFile = File(updateDir, ApkFileName)
            var succeeded = false

            try {
                val request =
                    Request
                        .Builder()
                        .url(url)
                        .header("User-Agent", "ArchiveTune/${BuildConfig.VERSION_NAME} (Android)")
                        .header("Accept", "application/vnd.android.package-archive, application/octet-stream, */*")
                        .build()

                httpClient.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) {
                        throw IOException("HTTP ${response.code}${response.message.takeIf { it.isNotBlank() }?.let { " $it" }.orEmpty()}")
                    }

                    val body = response.body
                    val totalBytes = body.contentLength()
                    var downloadedBytes = 0L
                    var lastUpdateMs = 0L

                    emitProgress(0L, totalBytes, onProgress, progressDispatcher)

                    body.byteStream().use { input ->
                        tempFile.outputStream().use { output ->
                            val buffer = ByteArray(STREAM_BUFFER_SIZE)
                            while (true) {
                                currentCoroutineContext().ensureActive()
                                val read = input.read(buffer)
                                if (read == -1) break
                                output.write(buffer, 0, read)
                                downloadedBytes += read.toLong()
                                val now = System.currentTimeMillis()
                                if (now - lastUpdateMs >= PROGRESS_UPDATE_INTERVAL_MS) {
                                    emitProgress(downloadedBytes, totalBytes, onProgress, progressDispatcher)
                                    lastUpdateMs = now
                                }
                            }
                            output.flush()
                        }
                    }

                    if (downloadedBytes <= 0L) {
                        throw IOException("Downloaded file is empty")
                    }
                    if (totalBytes > 0L && downloadedBytes != totalBytes) {
                        throw IOException("Incomplete download ($downloadedBytes of $totalBytes bytes)")
                    }
                    emitProgress(downloadedBytes, totalBytes, onProgress, progressDispatcher)
                }

                if (!hasApkMagicBytes(tempFile)) {
                    throw IOException("Downloaded file is not a valid APK")
                }

                val isDirectApk = url.lowercase(Locale.US).substringBefore('?').endsWith(".apk")
                val finalApk =
                    if (isDirectApk) {
                        moveAtomically(tempFile, targetApkFile)
                    } else {
                        val extractedTemp = File(updateDir, "$ApkFileName.part")
                        try {
                            extractMatchingApk(tempFile, extractedTemp)
                                ?: if (tempFile.containsApkManifest()) {
                                    moveAtomically(tempFile, targetApkFile)
                                } else {
                                    throw IOException("No compatible APK found in update archive")
                                }
                        } finally {
                            extractedTemp.delete()
                        }
                    }

                if (!hasApkMagicBytes(finalApk)) {
                    throw IOException("Extracted update is not a valid APK")
                }

                succeeded = true
                finalApk
            } finally {
                tempFile.delete()
                if (!succeeded) {
                    targetApkFile.delete()
                }
            }
        }

    /**
     * Checks that [file] exists, is non-empty, and starts with the ZIP/APK 'PK' magic bytes.
     */
    internal fun hasApkMagicBytes(file: File): Boolean {
        if (!file.isFile || file.length() < 4L) return false
        return runCatching {
            file.inputStream().use { input ->
                val header = ByteArray(2)
                input.read(header) == 2 && header[0] == 'P'.code.toByte() && header[1] == 'K'.code.toByte()
            }
        }.getOrDefault(false)
    }

    /**
     * Formats an update download or installation failure into a concise message for the UI.
     */
    internal fun formatError(error: Throwable): String {
        val message = error.message?.trim()?.takeIf { it.isNotEmpty() }
        return message ?: error::class.java.simpleName
    }

    private suspend fun emitProgress(
        downloadedBytes: Long,
        totalBytes: Long,
        onProgress: (Progress) -> Unit,
        dispatcher: CoroutineDispatcher?,
    ) {
        val progress = Progress(downloadedBytes, totalBytes)
        if (dispatcher == null) {
            onProgress(progress)
        } else {
            withContext(dispatcher) {
                onProgress(progress)
            }
        }
    }

    private fun extractMatchingApk(
        sourceFile: File,
        stagingTargetFile: File,
    ): File? =
        runCatching {
            ZipFile(sourceFile).use { zip ->
                val distributionPrefix = "app-${BuildConfig.DISTRIBUTION}-"
                val preferredArtifactNames =
                    listOf(
                        "$distributionPrefix${BuildConfig.DEVICE}-${BuildConfig.ARCHITECTURE}-",
                        "app-${BuildConfig.DEVICE}-${BuildConfig.ARCHITECTURE}-",
                    )
                val entries =
                    zip.entries().asSequence().filter { entry ->
                        val fileName = entry.name.substringAfterLast('/')
                        !entry.isDirectory &&
                            entry.name.endsWith(".apk", ignoreCase = true) &&
                            !fileName.contains("cleaner", ignoreCase = true)
                    }
                val selectedEntry =
                    entries
                        .sortedBy { entry ->
                            val fileName = entry.name.substringAfterLast('/')
                            val preferredIndex =
                                preferredArtifactNames.indexOfFirst { preferredArtifactName ->
                                    fileName.contains(preferredArtifactName, ignoreCase = true)
                                }
                            if (preferredIndex >= 0) preferredIndex else preferredArtifactNames.size
                        }.firstOrNull()
                        ?: return@runCatching null

                zip.getInputStream(selectedEntry).use { input ->
                    stagingTargetFile.outputStream().use { output -> input.copyTo(output) }
                }
                moveAtomically(stagingTargetFile, File(stagingTargetFile.parentFile, ApkFileName))
            }
        }.getOrNull()

    private fun File.containsApkManifest(): Boolean =
        runCatching {
            ZipFile(this).use { zip -> zip.getEntry("AndroidManifest.xml") != null }
        }.getOrDefault(false)

    private fun moveAtomically(
        sourceFile: File,
        targetFile: File,
    ): File {
        if (sourceFile == targetFile) return targetFile
        targetFile.parentFile?.mkdirs()
        try {
            Files.move(
                sourceFile.toPath(),
                targetFile.toPath(),
                StandardCopyOption.REPLACE_EXISTING,
                StandardCopyOption.ATOMIC_MOVE,
            )
        } catch (_: AtomicMoveNotSupportedException) {
            Files.move(
                sourceFile.toPath(),
                targetFile.toPath(),
                StandardCopyOption.REPLACE_EXISTING,
            )
        }
        return targetFile
    }

    fun installApk(
        context: Context,
        apkFile: File,
    ) {
        context.startActivity(buildInstallIntent(context, apkFile))
    }

    fun installPendingIntent(
        context: Context,
        apkFile: File,
    ): PendingIntent =
        PendingIntent.getActivity(
            context,
            INSTALL_PROMPT_REQUEST_CODE,
            buildInstallIntent(context, apkFile),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

    private fun buildInstallIntent(
        context: Context,
        apkFile: File,
    ): Intent {
        val uri =
            FileProvider.getUriForFile(
                context,
                "${context.packageName}.FileProvider",
                apkFile,
            )
        return Intent(Intent.ACTION_VIEW)
            .setDataAndType(uri, ApkMimeType)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }

    private const val UpdateDirectoryName = "app_update"
    private const val DownloadFileName = "archive-tune-update.download.part"
    private const val ApkFileName = "archive-tune-update.apk"
    private const val ApkMimeType = "application/vnd.android.package-archive"
    private const val STREAM_BUFFER_SIZE = 256 * 1024
    private const val PROGRESS_UPDATE_INTERVAL_MS = 200L
    private const val INSTALL_PROMPT_REQUEST_CODE = 4242
}
