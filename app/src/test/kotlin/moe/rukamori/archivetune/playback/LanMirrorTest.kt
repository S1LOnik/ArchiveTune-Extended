package moe.rukamori.archivetune.playback

import java.net.ServerSocket
import okhttp3.Request
import org.junit.Assert.*
import org.junit.Test

class LanMirrorTest {
    @Test fun localPathsOnly() {
        val root = LanMirror.DEFAULT
        assertEquals("$root/api/mirror/file/lyrics-db/tracks/af/id.json",
            LanMirror.url(root, "lyrics-db", "tracks/af/id.json").toString())
        assertEquals("$root/api/mirror/file/flac/US1234567890.flac",
            LanMirror.url(root, "flac", "US1234567890.flac").toString())
        for (bad in listOf("../foo", "a//b", "a/%2e%2e/b", "x?y", "/x", "a\\b", "x#y", "https://evil")) {
            assertNull(LanMirror.url(root, "flac", bad))
        }
        for (bad in listOf("https://example.org", "http://127.0.0.1", "http://169.254.169.254", "http://user@10.1.1.1")) {
            assertNull(LanMirror.url(bad, "flac", "a"))
        }
        assertNull(LanMirror.url(root, "unknown", "a"))
    }

    @Test(timeout = 5000) fun stalledOrOfflineMirrorReturnsMiss() {
        assertEquals(500, LanMirror.client.connectTimeoutMillis)
        val server = ServerSocket(0, 1, java.net.InetAddress.getByName("127.0.0.1"))
        val request = Request.Builder().url("http://127.0.0.1:${server.localPort}/").build()
        server.use { assertNull(LanMirror.read(request, 32)) }
        assertNull(LanMirror.read(request, 32))
    }
}
