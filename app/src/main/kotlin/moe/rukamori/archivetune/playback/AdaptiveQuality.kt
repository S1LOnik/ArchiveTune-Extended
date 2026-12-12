package moe.rukamori.archivetune.playback

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.os.SystemClock
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import moe.rukamori.archivetune.constants.AudioQuality
import moe.rukamori.archivetune.constants.TargetQualityCeiling
import okhttp3.Interceptor
import okhttp3.ResponseBody
import okio.ForwardingSource
import okio.buffer

internal enum class Tier(val label: String, val ceiling: TargetQualityCeiling) {
    SAVER("Data Saver · 128–160k", TargetQualityCeiling.LOSSY),
    HIGH("High · 320k", TargetQualityCeiling.LOSSY),
    CD("CD FLAC · 16-bit", TargetQualityCeiling.CD_FLAC_16),
    HI_RES("Hi-Res FLAC · 24-bit", TargetQualityCeiling.HI_RES_24),
}

internal data class Link(val metered: Boolean, val downKbps: Int, val wifi: Boolean, val cellular: Boolean)
internal data class Estimate(val tier: Tier, val mbps: Double? = null, val latencyMs: Long? = null) {
    fun permitsUpgrade(metered: Boolean, auto: Boolean, manual: Boolean) =
        manual || (!metered && tier >= Tier.CD && (!auto || tier == Tier.HI_RES) &&
            (mbps == null || mbps >= (if (auto) 9.0 else 3.0)) &&
            (latencyMs == null || latencyMs <= (if (auto) 200L else 450L)))
}

internal class AdaptivePolicy {
    private var pending: Tier? = null
    private var count = 0
    private var switched = 0L
    var value = Estimate(Tier.SAVER)
        private set

    fun reset(link: Link) {
        pending = null
        count = 0
        switched = 0
        value = Estimate(target(link, null, null))
    }

    private fun target(link: Link, speed: Double?, latency: Long?): Tier {
        // Cellular capability estimates distinguish LTE-class and 5G-class links without phone permissions.
        val initial = when {
            link.wifi -> 12.0
            link.cellular && link.downKbps >= 50000 -> 10.0
            link.cellular -> 2.0
            else -> 5.0
        }
        val rate = speed ?: minOf(initial, link.downKbps.takeIf { it > 0 }?.div(1000.0) ?: initial)
        return when {
            link.downKbps in 1..699 || rate < 0.7 || (latency ?: 0) > 900 -> Tier.SAVER
            link.metered || rate < 3 || (latency ?: 0) > 450 -> Tier.HIGH
            rate < 9 || (latency ?: 0) > 200 -> Tier.CD
            else -> Tier.HI_RES
        }
    }

    fun sample(link: Link, bytes: Long, elapsedMs: Long, latencyMs: Long, now: Long) {
        if (bytes < 16384 || elapsedMs <= 0) return
        val rate = bytes * 0.008 / elapsedMs
        val ewma = value.mbps?.let { 0.7 * it + 0.3 * rate } ?: rate
        val next = target(link, ewma, latencyMs)
        count = if (pending == next) count + 1 else 1
        pending = next
        val hardLimit = link.metered && value.tier > Tier.HIGH || link.downKbps in 1..699
        val change = next != value.tier && (hardLimit || count >= 3 && now - switched >= 15000)
        if (change) switched = now
        value = Estimate(if (change) next else value.tier, ewma, latencyMs)
    }
}

internal object AdaptiveQuality {
    private val policy = AdaptivePolicy()
    private val state = MutableStateFlow(policy.value)
    val estimate = state.asStateFlow()
    private var network: Network? = null
    private var link = Link(true, 1, false, false)
    private var lastSample = 0L

    @Synchronized
    fun refresh(context: Context): Estimate {
        val manager = context.getSystemService(ConnectivityManager::class.java)
        val active = manager?.activeNetwork
        val caps = active?.let { manager.getNetworkCapabilities(it) }
        val current = Link(
            caps?.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED) != true,
            caps?.linkDownstreamBandwidthKbps ?: 1,
            caps?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true ||
                caps?.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) == true,
            caps?.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) == true,
        )
        if (active != network || current.metered != link.metered ||
            (current.downKbps in 1..699) != (link.downKbps in 1..699) ||
            SystemClock.elapsedRealtime() - lastSample > 120000
        ) {
            policy.reset(current)
            state.value = policy.value
        }
        network = active
        link = current
        return state.value
    }

    fun lossy(context: Context, selected: AudioQuality): AudioQuality =
        if (selected != AudioQuality.AUTO) selected
        else if (refresh(context).tier == Tier.SAVER) AudioQuality.HIGH else AudioQuality.HIGHEST

    // Probe request-to-headers latency on actual media traffic. No timers or idle network requests.
    fun monitor(context: Context) = Interceptor { chain ->
        val start = SystemClock.elapsedRealtime()
        val origin = context.getSystemService(ConnectivityManager::class.java)?.activeNetwork
        val response = chain.proceed(chain.request())
        val body = response.body
        if (!response.isSuccessful || body == null) return@Interceptor response
        val headers = SystemClock.elapsedRealtime()
        val measured = object : ForwardingSource(body.source()) {
            var bytes = 0L
            var readNanos = 0L
            override fun read(sink: okio.Buffer, byteCount: Long): Long {
                val before = System.nanoTime()
                val n = super.read(sink, byteCount)
                readNanos += System.nanoTime() - before
                if (n > 0) bytes += n
                if (readNanos >= 1_000_000_000 || n < 0) publish()
                return n
            }

            override fun close() {
                super.close()
                publish()
            }

            private fun publish() {
                if (bytes >= 16384) {
                    val now = SystemClock.elapsedRealtime()
                    synchronized(this@AdaptiveQuality) {
                        refresh(context)
                        if (network == origin) {
                            policy.sample(link, bytes, (readNanos / 1_000_000).coerceAtLeast(1), headers - start, now)
                            state.value = policy.value
                            lastSample = now
                        }
                    }
                    bytes = 0
                    readNanos = 0
                }
            }
        }.buffer()
        response.newBuilder().body(object : ResponseBody() {
            override fun contentType() = body.contentType()
            override fun contentLength() = body.contentLength()
            override fun source() = measured
        }).build()
    }
}
