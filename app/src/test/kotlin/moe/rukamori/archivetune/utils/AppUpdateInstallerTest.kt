package moe.rukamori.archivetune.utils

import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.net.InetSocketAddress
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class AppUpdateInstallerTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun followsRedirectStreamsApkValidatesMagicBytesAndMovesAtomically() = runBlocking {
        val fakeApkBytes = ByteArray(64 * 1024) { index -> (index % 251).toByte() }.apply {
            this[0] = 'P'.code.toByte()
            this[1] = 'K'.code.toByte()
            this[2] = 0x03
            this[3] = 0x04
        }
        var seenUserAgent: String? = null
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        try {
            server.createContext("/releases/download/v16.7.6/app-foss-mobile-arm64-release.apk") { exchange ->
                exchange.responseHeaders.add(
                    "Location",
                    "http://127.0.0.1:${server.address.port}/cdn/app-foss-mobile-arm64-release.apk",
                )
                exchange.sendResponseHeaders(302, -1L)
                exchange.close()
            }
            server.createContext("/cdn/app-foss-mobile-arm64-release.apk") { exchange ->
                seenUserAgent = exchange.requestHeaders.getFirst("User-Agent")
                exchange.responseHeaders.add("Content-Type", "application/vnd.android.package-archive")
                exchange.sendResponseHeaders(200, fakeApkBytes.size.toLong())
                exchange.responseBody.use { out ->
                    out.write(fakeApkBytes, 0, fakeApkBytes.size / 2)
                    out.flush()
                    out.write(fakeApkBytes, fakeApkBytes.size / 2, fakeApkBytes.size - fakeApkBytes.size / 2)
                }
            }
            server.start()

            val updateDir = tempFolder.newFolder("app_update")
            val progressEvents = mutableListOf<AppUpdateInstaller.Progress>()
            val url =
                "http://127.0.0.1:${server.address.port}/releases/download/v16.7.6/app-foss-mobile-arm64-release.apk"

            val apkFile =
                AppUpdateInstaller.downloadApkToDirectory(
                    updateDir = updateDir,
                    url = url,
                    onProgress = { progressEvents.add(it) },
                    httpClient = AppUpdateInstaller.createHttpClient(),
                )

            assertTrue("Expected User-Agent header to be sent", !seenUserAgent.isNullOrBlank())
            assertEquals(File(updateDir, "archive-tune-update.apk"), apkFile)
            assertTrue(apkFile.isFile)
            assertArrayEquals(fakeApkBytes, apkFile.readBytes())
            assertTrue(AppUpdateInstaller.hasApkMagicBytes(apkFile))
            assertFalse(File(updateDir, "archive-tune-update.download.part").exists())
            assertTrue(progressEvents.isNotEmpty())
            assertEquals(fakeApkBytes.size.toLong(), progressEvents.last().downloadedBytes)
            assertEquals(fakeApkBytes.size.toLong(), progressEvents.last().totalBytes)
        } finally {
            server.stop(0)
        }
    }

    @Test
    fun rejectsNonApkMagicBytesAndCleansUpTempFiles() = runBlocking {
        val htmlBody = "<html><body>Not an APK</body></html>".encodeToByteArray()
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        try {
            server.createContext("/app-foss-mobile-arm64-release.apk") { exchange ->
                exchange.sendResponseHeaders(200, htmlBody.size.toLong())
                exchange.responseBody.use { it.write(htmlBody) }
            }
            server.start()

            val updateDir = tempFolder.newFolder("app_update_invalid")
            var failure: Throwable? = null
            try {
                AppUpdateInstaller.downloadApkToDirectory(
                    updateDir = updateDir,
                    url = "http://127.0.0.1:${server.address.port}/app-foss-mobile-arm64-release.apk",
                    onProgress = {},
                    httpClient = AppUpdateInstaller.createHttpClient(),
                )
            } catch (t: Throwable) {
                failure = t
            }

            assertTrue(failure is IOException)
            assertTrue(failure?.message?.contains("valid APK") == true)
            assertEquals(emptyList<String>(), updateDir.listFiles()?.map { it.name }.orEmpty())
        } finally {
            server.stop(0)
        }
    }

    @Test
    fun surfacesHttpErrorStatusAndLeavesNoPartialFiles() = runBlocking {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        try {
            server.createContext("/missing.apk") { exchange ->
                exchange.sendResponseHeaders(404, -1L)
                exchange.close()
            }
            server.start()

            val updateDir = tempFolder.newFolder("app_update_404")
            var failure: Throwable? = null
            try {
                AppUpdateInstaller.downloadApkToDirectory(
                    updateDir = updateDir,
                    url = "http://127.0.0.1:${server.address.port}/missing.apk",
                    onProgress = {},
                    httpClient = AppUpdateInstaller.createHttpClient(),
                )
            } catch (t: Throwable) {
                failure = t
            }

            assertTrue(failure is IOException)
            assertTrue(failure?.message?.contains("404") == true)
            assertEquals(emptyList<String>(), updateDir.listFiles()?.map { it.name }.orEmpty())
        } finally {
            server.stop(0)
        }
    }

    @Test
    fun extractsZipBundleApkAndValidatesHeader() = runBlocking {
        val embeddedApk = byteArrayOf('P'.code.toByte(), 'K'.code.toByte(), 0x03, 0x04, 0x05, 0x06)
        val zipBytes =
            ByteArrayOutputStream().use { out ->
                ZipOutputStream(out).use { zip ->
                    zip.putNextEntry(ZipEntry("ArchiveTune-Cleaner.apk"))
                    zip.write(byteArrayOf('P'.code.toByte(), 'K'.code.toByte(), 0x01, 0x02))
                    zip.closeEntry()

                    zip.putNextEntry(ZipEntry("app-foss-mobile-arm64-release.apk"))
                    zip.write(embeddedApk)
                    zip.closeEntry()
                }
                out.toByteArray()
            }

        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        try {
            server.createContext("/release.zip") { exchange ->
                exchange.sendResponseHeaders(200, zipBytes.size.toLong())
                exchange.responseBody.use { it.write(zipBytes) }
            }
            server.start()

            val updateDir = tempFolder.newFolder("app_update_zip")
            val apkFile =
                AppUpdateInstaller.downloadApkToDirectory(
                    updateDir = updateDir,
                    url = "http://127.0.0.1:${server.address.port}/release.zip",
                    onProgress = {},
                    httpClient = AppUpdateInstaller.createHttpClient(),
                )

            assertArrayEquals(embeddedApk, apkFile.readBytes())
            assertFalse(File(updateDir, "archive-tune-update.apk.part").exists())
        } finally {
            server.stop(0)
        }
    }
}
