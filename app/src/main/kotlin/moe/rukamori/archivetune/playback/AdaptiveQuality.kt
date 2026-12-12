package moe.rukamori.archivetune.playback

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.os.SystemClock
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import moe.rukamori.archivetune.constants.AudioQuality
import okhttp3.Interceptor
import okhttp3.ResponseBody
import okio.ForwardingSource
import okio.buffer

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
            online = caps?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true &&
                caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED),
        )
        val now = SystemClock.elapsedRealtime()
        if (active != network || current.networkClass != link.networkClass || current.metered != link.metered ||
            (current.downKbps in 1..699) != (link.downKbps in 1..699) ||
            now - lastSample > 120000
        ) {
            policy.reset(current)
            lastSample = now
            state.value = policy.value
        }
        network = active
        link = current
        return state.value
    }

    fun lossy(context: Context, selected: AudioQuality): AudioQuality =
        if (selected != AudioQuality.AUTO) selected
        else refresh(context).resolve(selected)

    @Synchronized
    fun rebuffer(context: Context) {
        refresh(context)
        if (!link.online) return
        lastSample = SystemClock.elapsedRealtime()
        policy.rebuffer(lastSample)
        state.value = policy.value
    }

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
