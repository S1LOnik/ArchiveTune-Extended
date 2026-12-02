/*
 * ArchiveTune (2026)
 * © Rukamori — github.com/rukamori
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package xyz.gianlu.librespot.core

import com.spotify.connectstate.Connect
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import xyz.gianlu.librespot.crypto.CipherPair
import xyz.gianlu.librespot.crypto.Packet
import java.io.ByteArrayInputStream
import java.io.IOException
import java.io.InterruptedIOException
import java.io.OutputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

class SessionConcurrencyTest {
    private val innerType = Session::class.java.declaredClasses.single { it.simpleName == "Inner" }
    private val connectionType = Session::class.java.declaredClasses.single { it.simpleName == "ConnectionHolder" }
    private val connectionField = Session::class.java.getDeclaredField("conn").apply { isAccessible = true }

    @Test(timeout = 5_000)
    fun `health check returns during reconnect and close wakes an existing writer`() {
        session().use { session ->
            val failure = CompletableFuture<Throwable?>()
            val writer = thread(isDaemon = true) {
                failure.complete(runCatching { session.send(Packet.Type.Pong, byteArrayOf()) }.exceptionOrNull())
            }
            await { writer.state == Thread.State.WAITING }

            assertFalse(session.isValid)
            session.close()

            assertTrue(failure.get(2, TimeUnit.SECONDS) is IOException)
        }
    }

    @Test(timeout = 5_000)
    fun `interrupting an auth wait reports an interrupted write`() {
        session().use { session ->
            val result = CompletableFuture<Pair<Throwable?, Boolean>>()
            val writer = thread(isDaemon = true) {
                val failure = runCatching { session.send(Packet.Type.Pong, byteArrayOf()) }.exceptionOrNull()
                result.complete(failure to Thread.currentThread().isInterrupted)
            }
            await { writer.state == Thread.State.WAITING }

            writer.interrupt()

            val (failure, interrupted) = result.get(2, TimeUnit.SECONDS)
            assertTrue(failure is InterruptedIOException)
            assertTrue(interrupted)
        }
    }

    @Test(timeout = 5_000)
    fun `close can break a socket write that is already in progress`() {
        val writing = CountDownLatch(1)
        val socketClosed = CountDownLatch(1)
        val socket = object : Socket() {
            override fun getInputStream() = ByteArrayInputStream(byteArrayOf())
            override fun getOutputStream() = object : OutputStream() {
                override fun write(value: Int) {
                    writing.countDown()
                    socketClosed.await()
                    throw IOException("Socket closed")
                }
            }

            override fun close() {
                socketClosed.countDown()
                super.close()
            }
        }

        session().use { session ->
            val connection = installConnection(session, socket)
            installCipher(connection, ByteArray(32))
            val result = CompletableFuture<Throwable?>()
            thread(isDaemon = true) {
                result.complete(runCatching { session.send(Packet.Type.Pong, byteArrayOf()) }.exceptionOrNull())
            }
            try {
                assertTrue(writing.await(2, TimeUnit.SECONDS))
                session.close()
                assertTrue(result.get(2, TimeUnit.SECONDS) is IOException)
            } finally {
                socket.close()
            }
        }
    }

    @Test(timeout = 5_000)
    fun `stale reconnect cannot close the replacement socket`() {
        loopbackServer().use { server ->
            Socket("127.0.0.1", server.localPort).use { socket ->
                session().use { session ->
                    val connection = installConnection(session, socket)

                    reconnect(session, expected = null)

                    assertSame(connection, connectionField.get(session))
                    assertFalse(socket.isClosed)
                }
            }
        }
    }

    @Test(timeout = 5_000)
    fun `failed handshake closes the replacement socket`() {
        loopbackServer().use { server ->
            val peerResult = CompletableFuture<Int>()
            thread(isDaemon = true) {
                runCatching {
                    server.accept().use { peer ->
                        peer.soTimeout = 2_000
                        peer.shutdownOutput()
                        peer.getInputStream().readBytes().size
                    }
                }.onSuccess(peerResult::complete).onFailure(peerResult::completeExceptionally)
            }

            session(server.localPort).use { session ->
                reconnect(session, expected = null)

                assertTrue(peerResult.get(2, TimeUnit.SECONDS) > 0)
                assertFalse(session.isValid)
            }
        }
    }

    @Test(timeout = 5_000)
    fun `receiver handles the next packet after a packet handler throws`() {
        loopbackServer().use { server ->
            Socket("127.0.0.1", server.localPort).use { socket ->
                server.accept().use { peer ->
                    session().use { session ->
                        val connection = installConnection(session, socket)
                        val key = ByteArray(32) { it.toByte() }
                        installCipher(connection, key)
                        Session::class.java.getDeclaredMethod("startReceiver", connectionType).apply { isAccessible = true }
                            .invoke(session, connection)

                        val peerCipher = CipherPair(key, key)
                        val output = peer.getOutputStream()
                        peerCipher.sendEncoded(output, Packet.Type.LicenseVersion.`val`, byteArrayOf())
                        peerCipher.sendEncoded(output, Packet.Type.CountryCode.`val`, "DE".toByteArray())

                        await { session.countryCode() != null }
                        assertEquals("DE", session.countryCode())
                    }
                }
            }
        }
    }

    private fun session(accessPointPort: Int = 1): Session {
        val json = """{"accesspoint":["127.0.0.1:$accessPointPort"],"dealer":[],"spclient":[]}"""
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            Response.Builder()
                .request(chain.request())
                .protocol(Protocol.HTTP_1_1)
                .code(200)
                .message("OK")
                .body(json.toResponseBody())
                .build()
        }.build()
        val config = Session.Configuration.Builder().build()
        val inner = innerType.getDeclaredConstructor(
            Connect.DeviceType::class.java,
            String::class.java,
            String::class.java,
            String::class.java,
            Session.Configuration::class.java,
        ).apply { isAccessible = true }.newInstance(Connect.DeviceType.COMPUTER, "test", "test-device", "en", config)
        return Session::class.java.getDeclaredConstructor(innerType, OkHttpClient::class.java)
            .apply { isAccessible = true }.newInstance(inner, client)
    }

    private fun loopbackServer() = ServerSocket(0, 1, InetAddress.getByName("127.0.0.1"))

    private fun installConnection(session: Session, socket: Socket): Any =
        connectionType.getDeclaredConstructor(Socket::class.java).apply { isAccessible = true }
            .newInstance(socket).also { connectionField.set(session, it) }

    private fun installCipher(connection: Any, key: ByteArray) {
        connectionType.getDeclaredField("cipher").apply { isAccessible = true }
            .set(connection, CipherPair(key, key))
    }

    private fun reconnect(session: Session, expected: Any?) {
        Session::class.java.getDeclaredMethod("reconnect", connectionType, Boolean::class.javaPrimitiveType)
            .apply { isAccessible = true }.invoke(session, expected, true)
    }

    private fun await(condition: () -> Boolean) {
        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(2)
        while (!condition() && System.nanoTime() < deadline) Thread.sleep(5)
        assertTrue(condition())
    }
}
