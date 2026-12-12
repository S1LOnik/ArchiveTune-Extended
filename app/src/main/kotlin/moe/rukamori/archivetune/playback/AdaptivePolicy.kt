package moe.rukamori.archivetune.playback

import moe.rukamori.archivetune.constants.AudioQuality
import moe.rukamori.archivetune.constants.TargetQualityCeiling

internal enum class Tier(val label: String, val ceiling: TargetQualityCeiling) {
    SAVER("Data Saver · 70k", TargetQualityCeiling.LOSSY),
    HIGH("High · 160k", TargetQualityCeiling.LOSSY),
    CD("CD FLAC · 16-bit", TargetQualityCeiling.CD_FLAC_16),
    HI_RES("Hi-Res FLAC · 24-bit", TargetQualityCeiling.HI_RES_24),
}

internal enum class NetworkClass(val label: String) {
    OFFLINE("Offline"),
    BROADBAND("Unmetered Wi-Fi or Ethernet"),
    FAST_CELLULAR("Fast cellular"),
    CELLULAR("Cellular"),
    OTHER("Other network"),
}

internal data class Link(
    val metered: Boolean,
    val downKbps: Int,
    val wifi: Boolean,
    val cellular: Boolean,
    val online: Boolean = true,
) {
    // Android supplies a capacity hint even without permission to query the radio type.
    val networkClass: NetworkClass get() = when {
        !online -> NetworkClass.OFFLINE
        wifi && !metered -> NetworkClass.BROADBAND
        cellular && downKbps >= 50_000 -> NetworkClass.FAST_CELLULAR
        cellular -> NetworkClass.CELLULAR
        else -> NetworkClass.OTHER
    }

    val label: String get() = networkClass.label + if (online && metered) " (metered)" else ""
}

internal data class Estimate(
    val tier: Tier,
    val mbps: Double? = null,
    val latencyMs: Long? = null,
    val network: String = NetworkClass.OFFLINE.label,
    val reason: String = "No internet connection",
) {
    fun resolve(selected: AudioQuality): AudioQuality = when {
        selected != AudioQuality.AUTO -> selected
        tier == Tier.SAVER -> AudioQuality.LOW
        tier == Tier.HIGH -> AudioQuality.HIGH
        else -> AudioQuality.HIGHEST
    }

    fun permitsUpgrade(metered: Boolean, auto: Boolean, manual: Boolean) =
        manual || (!metered && tier >= Tier.CD && (!auto || tier == Tier.HI_RES) &&
            (mbps == null || mbps >= (if (auto) 9.0 else 3.0)) &&
            (latencyMs == null || latencyMs <= (if (auto) 200L else 450L)))
}

internal class AdaptivePolicy {
    private var pending: Tier? = null
    private var count = 0
    private var upgradeAfter = 0L
    var value = Estimate(Tier.SAVER)
        private set

    fun reset(link: Link) {
        pending = null
        count = 0
        upgradeAfter = 0
        value = target(link, null, null)
    }

    fun rebuffer(now: Long) {
        pending = null
        count = 0
        upgradeAfter = now + 30_000
        value = value.copy(tier = Tier.SAVER, reason = "Playback stalled. Waiting for a stable connection")
    }

    private fun target(link: Link, speed: Double?, latency: Long?): Estimate {
        val initial = when (link.networkClass) {
            NetworkClass.OFFLINE -> return Estimate(Tier.SAVER)
            NetworkClass.BROADBAND -> 12.0
            NetworkClass.FAST_CELLULAR -> 10.0
            NetworkClass.CELLULAR -> 2.0
            NetworkClass.OTHER -> 5.0
        }
        val rate = speed ?: minOf(initial, link.downKbps.takeIf { it > 0 }?.div(1000.0) ?: initial)
        val delay = latency ?: 0
        val (tier, reason) = when {
            link.downKbps in 1..699 || rate < 0.7 -> Tier.SAVER to "Limited bandwidth"
            delay > 900 -> Tier.SAVER to "Slow server response"
            link.metered -> Tier.HIGH to "Metered data limit"
            rate < 3 -> Tier.HIGH to "Limited bandwidth"
            delay > 450 -> Tier.HIGH to "Slow server response"
            delay > 200 -> Tier.CD to "Moderate server latency"
            rate < 9 -> Tier.CD to "Bandwidth suitable for CD quality"
            speed == null -> Tier.HI_RES to "Based on network capacity"
            else -> Tier.HI_RES to "Sustained high throughput"
        }
        return Estimate(tier, speed, latency, link.label, reason)
    }

    fun sample(link: Link, bytes: Long, elapsedMs: Long, latencyMs: Long, now: Long) {
        if (bytes < 16384 || elapsedMs <= 0 || !link.online) return
        val rate = bytes * 0.008 / elapsedMs
        val ewma = value.mbps?.let { 0.7 * it + 0.3 * rate } ?: rate
        val next = target(link, ewma, latencyMs)
        count = if (pending == next.tier) count + 1 else 1
        pending = next.tier
        val hardLimit = link.metered && value.tier > Tier.HIGH || link.downKbps in 1..699
        val upgrading = next.tier > value.tier
        value = when {
            next.tier == value.tier -> next
            upgrading && now < upgradeAfter ->
                next.copy(tier = value.tier, reason = "Upgrade paused after a quality drop")
            !hardLimit && count < 3 ->
                next.copy(tier = value.tier, reason = "Checking connection stability")
            else -> {
                upgradeAfter = now + 15_000
                next
            }
        }
    }
}
