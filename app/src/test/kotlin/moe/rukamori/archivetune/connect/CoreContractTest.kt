package moe.rukamori.archivetune.connect

import java.io.File
import java.security.MessageDigest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import moe.rukamori.archivetune.lyrics.LyricsUtils
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CoreContractTest {
    private fun sha256(bytes: ByteArray) =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

    @Test
    fun pinnedContractMatchesConnectAndNativeLyrics() {
        val raw = File("../core-manifest.json").readText().replace("\r\n", "\n")
        assertEquals("1f3ec2de635229106bb02e52524d9259f4800040f809b1be6f7c4408c9bc0b57", sha256(raw.toByteArray()))
        val manifest = Json.parseToJsonElement(raw).jsonObject
        assertEquals("1", manifest.getValue("contractVersion").jsonPrimitive.content)
        val revision = manifest.getValue("revision").jsonPrimitive.content
        val lock = File("native/automix/Cargo.lock").readText()
        assertTrue(lock.contains("archivetune-core.git?rev=$revision#$revision"))
        val connect = manifest.getValue("connect").jsonObject
        fun value(key: String) = connect.getValue(key).jsonPrimitive.content.toLong()
        assertEquals(value("version"), CONNECT_PROTOCOL_VERSION.toLong())
        assertEquals(value("extensionVersion"), CONNECT_PROTOCOL_VERSION_V2.toLong())
        assertEquals(value("defaultPort"), CONNECT_DEFAULT_PORT.toLong())
        assertEquals(value("beaconPort"), CONNECT_BEACON_PORT.toLong())
        assertEquals(value("handoffToleranceMs"), DEFAULT_HANDOFF_TOLERANCE_MS)
        assertEquals(value("remoteDedupMs"), UnifiedHistoryCore.REMOTE_DEDUP_WINDOW_MS)
        assertEquals(value("localRemoteDedupMs"), UnifiedHistoryCore.LOCAL_REMOTE_DEDUP_WINDOW_MS)
        val lyrics = manifest.getValue("lyrics").jsonObject
        val entry = LyricsUtils.parseLyrics(lyrics.getValue("input").jsonPrimitive.content).single()
        assertEquals(lyrics.getValue("timeMs").jsonPrimitive.content.toLong(), entry.time)
        assertEquals(lyrics.getValue("text").jsonPrimitive.content, entry.text)
    }

    @Test
    fun bundledUniFfiPairMatchesPinnedBuild() {
        val library = File("src/main/jniLibs/arm64-v8a/libat_uniffi.so")
        val bindings = File("src/main/kotlin/uniffi/archivetune_core/archivetune_core.kt")
        assertEquals("09742ae234a2d895d4979f052004aef4336020869c6f6e3e8695166fbbec863d", sha256(library.readBytes()))
        assertEquals("df7328408373a807bd709a5fd2f2318face268359481337ea97e5b7e9af7f0b4",
            sha256(bindings.readText().replace("\r\n", "\n").toByteArray()))
    }
}
