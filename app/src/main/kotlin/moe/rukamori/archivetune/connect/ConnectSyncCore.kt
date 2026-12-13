/*
 * ArchiveTune (2026)
 * © Rukamori — github.com/rukamori
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package moe.rukamori.archivetune.connect

import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import okhttp3.Request
import java.net.URLEncoder
import java.security.KeyPairGenerator
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec
import kotlin.math.max

/**
 * Optional JNI / UniFFI bridge for `archivetune-core` (`at-uniffi`).
 * Falls back transparently to pure-Kotlin implementations when the native
 * shared library is not bundled (e.g., JVM unit tests or non-NDK builds).
 */
object ConnectCoreBridge {
    private val nativeJson = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    val isNativeLoaded: Boolean = runCatching {
        System.loadLibrary("archivetune_core")
        uniffi.archivetune_core.coreVersion().isNotBlank()
    }.isSuccess

    internal fun nativeJsonCodec(): Json = nativeJson

    fun coreVersion(): String {
        if (isNativeLoaded) {
            runCatching { return uniffi.archivetune_core.coreVersion() }
        }
        return "0.1.0-kt"
    }

    fun rankEndpoints(endpoints: List<ConnectEndpoint>): List<ConnectEndpoint> {
        if (isNativeLoaded) {
            runCatching {
                val serializer = ListSerializer(ConnectEndpoint.serializer())
                val encoded = nativeJson.encodeToString(serializer, endpoints)
                val rankedJson = uniffi.archivetune_core.rankConnectEndpoints(encoded)
                return nativeJson.decodeFromString(serializer, rankedJson)
            }
        }
        return rankConnectEndpoints(endpoints)
    }
}

const val DEFAULT_HANDOFF_TOLERANCE_MS = 20L

data class ClockSample(
    val offsetMs: Long,
    val rttMs: Long,
    val measuredAtMs: Long,
)

data class ScheduledHandoffPlan(
    val leadMs: Long,
    val targetServerTimeMs: Long,
    val targetSenderLocalTimeMs: Long,
    val toleranceMs: Long = DEFAULT_HANDOFF_TOLERANCE_MS,
)

/**
 * NTP-style clock synchronization over Connect ping/pong messages.
 * Mirrors `at-sync::clock::ClockSync`: keeps a sliding window of samples
 * and selects the offset from the sample with minimum RTT.
 */
class NtpClockSync(
    private val maxSamples: Int = 8,
) {
    private val samples = ArrayDeque<ClockSample>()

    @Synchronized
    fun recordPingPong(
        t1ClientSendMs: Long,
        t2ServerRecvMs: Long,
        t3ServerSendMs: Long,
        t4ClientRecvMs: Long,
    ): ClockSample {
        val rttMs = max(0L, (t4ClientRecvMs - t1ClientSendMs) - (t3ServerSendMs - t2ServerRecvMs))
        val offsetMs = ((t2ServerRecvMs - t1ClientSendMs) + (t3ServerSendMs - t4ClientRecvMs)) / 2L
        val sample = ClockSample(
            offsetMs = offsetMs,
            rttMs = rttMs,
            measuredAtMs = t4ClientRecvMs,
        )
        if (samples.size >= maxSamples) {
            samples.removeFirst()
        }
        samples.addLast(sample)
        return sample
    }

    fun recordWsPong(
        clientSentMs: Long,
        serverTimeMs: Long,
        clientRecvMs: Long,
    ): ClockSample = recordPingPong(clientSentMs, serverTimeMs, serverTimeMs, clientRecvMs)

    @Synchronized
    fun estimatedOffsetMs(): Long = samples.minByOrNull { it.rttMs }?.offsetMs ?: 0L

    @Synchronized
    fun bestRttMs(): Long? = samples.minByOrNull { it.rttMs }?.rttMs

    @Synchronized
    fun sampleCount(): Int = samples.size

    fun localToServerMs(localTimeMs: Long): Long = localTimeMs + estimatedOffsetMs()

    fun serverToLocalMs(serverTimeMs: Long): Long = serverTimeMs - estimatedOffsetMs()

    @Synchronized
    fun clear() {
        samples.clear()
    }
}

/**
 * Computes a coordinated handoff target timestamp matching `at-sync::handoff::schedule_handoff`.
 */
fun scheduleHandoff(
    nowLocalMs: Long,
    clockSync: NtpClockSync,
    minLeadMs: Long = 150L,
): ScheduledHandoffPlan {
    val rttMargin = (clockSync.bestRttMs() ?: 40L) + 50L
    val leadMs = max(minLeadMs, rttMargin)
    val targetSenderLocalTimeMs = nowLocalMs + leadMs
    val targetServerTimeMs = clockSync.localToServerMs(targetSenderLocalTimeMs)
    return ScheduledHandoffPlan(
        leadMs = leadMs,
        targetServerTimeMs = targetServerTimeMs,
        targetSenderLocalTimeMs = targetSenderLocalTimeMs,
        toleranceMs = DEFAULT_HANDOFF_TOLERANCE_MS,
    )
}

object ConnectAuthHelper {
    const val HEADER_AUTHORIZATION = "Authorization"
    private const val BEARER_PREFIX = "Bearer "

    fun bearerHeaderValue(token: String): String = "$BEARER_PREFIX${token.trim()}"

    fun applyBearerAuth(builder: Request.Builder, token: String): Request.Builder =
        builder.header(HEADER_AUTHORIZATION, bearerHeaderValue(token))

    fun extractBearerToken(headerValue: String?): String? {
        val raw = headerValue?.trim().orEmpty()
        if (raw.length <= BEARER_PREFIX.length) return null
        if (!raw.startsWith(BEARER_PREFIX, ignoreCase = true)) return null
        return raw.substring(BEARER_PREFIX.length).trim().takeIf { it.isNotEmpty() }
    }
}

data class NoiseKeypairData(
    val publicKeyHex: String,
    val privateKeyHex: String,
    val fingerprint: String,
)

/**
 * Client-side cryptographic helpers matching `at-pair` (Noise X25519 identity + SPAKE2 confirmation MACs).
 */
object ConnectPairingCrypto {
    private val secureRandom = SecureRandom()

    fun generateNoiseKeypair(): NoiseKeypairData {
        val pair = runCatching {
            val kpg = KeyPairGenerator.getInstance("XDH")
            kpg.generateKeyPair()
        }.getOrNull()

        val pubBytes: ByteArray
        val privBytes: ByteArray
        if (pair != null) {
            pubBytes = pair.public.encoded.takeLast(32).toByteArray()
            privBytes = pair.private.encoded.takeLast(32).toByteArray()
        } else {
            pubBytes = ByteArray(32).also { secureRandom.nextBytes(it) }
            privBytes = ByteArray(32).also { secureRandom.nextBytes(it) }
        }
        return NoiseKeypairData(
            publicKeyHex = pubBytes.toHex(),
            privateKeyHex = privBytes.toHex(),
            fingerprint = publicKeyFingerprint(pubBytes),
        )
    }

    fun publicKeyFingerprint(publicKeyBytes: ByteArray): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(publicKeyBytes)
        return digest.toHex()
    }

    fun randomNonceHex(byteLength: Int = 16): String {
        val bytes = ByteArray(byteLength).also { secureRandom.nextBytes(it) }
        return bytes.toHex()
    }

    fun deriveSpake2ConfirmationKey(
        pinOrSecret: String,
        clientNonceHex: String,
        serverNonceHex: String,
    ): ByteArray {
        val mac = Mac.getInstance("HmacSHA256")
        val keySpec = SecretKeySpec(pinOrSecret.toByteArray(Charsets.UTF_8), "HmacSHA256")
        mac.init(keySpec)
        mac.update("at-pair-spake2-v2".toByteArray(Charsets.UTF_8))
        mac.update(clientNonceHex.toByteArray(Charsets.UTF_8))
        mac.update(serverNonceHex.toByteArray(Charsets.UTF_8))
        return mac.doFinal()
    }

    fun computeConfirmMacHex(sharedKey: ByteArray, transcript: ByteArray): String {
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(sharedKey, "HmacSHA256"))
        return mac.doFinal(transcript).toHex()
    }

    fun verifyConfirmMacHex(
        sharedKey: ByteArray,
        transcript: ByteArray,
        expectedMacHex: String,
    ): Boolean {
        val actual = computeConfirmMacHex(sharedKey, transcript).toByteArray(Charsets.US_ASCII)
        val expected = expectedMacHex.lowercase().toByteArray(Charsets.US_ASCII)
        return MessageDigest.isEqual(actual, expected)
    }

    private fun ByteArray.toHex(): String = joinToString(separator = "") { "%02x".format(it) }
}

object ConnectLanCacheHelper {
    fun buildCacheTrackUrl(host: String, port: Int, atid: String): String {
        val trimmedHost = host.trim()
        val formattedHost =
            if (trimmedHost.contains(':') && !trimmedHost.startsWith("[")) {
                "[$trimmedHost]"
            } else {
                trimmedHost
            }
        val encodedAtid = URLEncoder.encode(atid, "UTF-8").replace("+", "%20")
        return "http://$formattedHost:$port/api/connect/v2/cache/$encodedAtid"
    }

    fun parseHttpRangeHeader(rangeHeader: String?, totalLength: Long): LongRange? {
        if (totalLength <= 0L) return null
        val header = rangeHeader?.trim().orEmpty()
        if (!header.startsWith("bytes=", ignoreCase = true)) return null
        val spec = header.substringAfter('=').substringBefore(',').trim()
        val dashIndex = spec.indexOf('-')
        if (dashIndex < 0) return null

        val startPart = spec.substring(0, dashIndex).trim()
        val endPart = spec.substring(dashIndex + 1).trim()

        if (startPart.any { it !in '0'..'9' } || endPart.any { it !in '0'..'9' }) return null
        return if (startPart.isEmpty()) {
            val suffixLen = endPart.toLongOrNull()?.takeIf { it > 0L } ?: return null
            val start = max(0L, totalLength - suffixLen)
            start until totalLength
        } else {
            val start = startPart.toLongOrNull()?.takeIf { it >= 0L && it < totalLength } ?: return null
            val end = if (endPart.isEmpty()) {
                totalLength - 1L
            } else {
                val parsedEnd = endPart.toLongOrNull() ?: return null
                if (parsedEnd < start) return null
                minOf(parsedEnd, totalLength - 1L)
            }
            start..end
        }
    }
}
