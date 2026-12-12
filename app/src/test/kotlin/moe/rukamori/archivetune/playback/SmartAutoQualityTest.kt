package moe.rukamori.archivetune.playback

import moe.rukamori.archivetune.constants.AudioQuality
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SmartAutoQualityTest {
    private val wifi = Link(false, 50_000, true, false)
    private val cellular = Link(true, 60_000, false, true)
    private val policy = AdaptivePolicy().apply { reset(wifi) }

    private fun fast(now: Long, latency: Long = 50) =
        policy.sample(wifi, 2_000_000, 1_000, latency, now)

    @Test fun networkChangesClearMeasurementsAndRespectMetering() {
        fast(1_000)
        assertEquals("Unmetered Wi-Fi or Ethernet", policy.value.network)
        assertEquals(16.0, policy.value.mbps!!, 0.001)
        assertEquals(AudioQuality.HIGHEST, policy.value.resolve(AudioQuality.AUTO))
        policy.reset(cellular)
        assertNull(policy.value.mbps)
        assertEquals("Fast cellular (metered)", policy.value.network)
        repeat(5) { policy.sample(cellular, 5_000_000, 1_000, 30, 2_000L + it) }
        assertEquals(AudioQuality.HIGH, policy.value.resolve(AudioQuality.AUTO))
        assertTrue(policy.value.reason.contains("Metered"))
        policy.reset(cellular.copy(downKbps = 400))
        assertEquals(AudioQuality.LOW, policy.value.resolve(AudioQuality.AUTO))
        policy.reset(cellular.copy(metered = false))
        assertEquals(Tier.HI_RES, policy.value.tier)
    }

    @Test fun offlineAndInvalidSamplesHaveNoEstimate() {
        fast(1_000)
        val offline = wifi.copy(online = false)
        policy.reset(offline)
        policy.sample(offline, 2_000_000, 1_000, 30, 2_000)
        assertEquals("Offline", policy.value.network)
        assertEquals(Tier.SAVER, policy.value.tier)
        assertNull(policy.value.mbps)
        policy.reset(wifi)
        policy.sample(wifi, 10, 1_000, 30, 3_000)
        policy.sample(wifi, 2_000_000, 0, 30, 4_000)
        assertNull(policy.value.mbps)
    }

    @Test fun stallImmediatelyDropsAndRepeatedStallRestartsCooldown() {
        fast(1_000)
        policy.rebuffer(2_000)
        assertEquals(AudioQuality.LOW, policy.value.resolve(AudioQuality.AUTO))
        assertTrue(policy.value.reason.contains("stalled"))
        repeat(4) { fast(3_000L + it * 1_000) }
        assertEquals(Tier.SAVER, policy.value.tier)
        policy.rebuffer(20_000)
        repeat(3) { fast(32_000L + it * 1_000) }
        fast(49_999)
        assertEquals(Tier.SAVER, policy.value.tier)
        fast(50_000)
        assertEquals(Tier.HI_RES, policy.value.tier)
    }

    @Test fun alternatingCandidatesCannotUpgradeEvenAfterCooldown() {
        policy.rebuffer(0)
        repeat(8) {
            fast(31_000L + it * 1_000, if (it % 2 == 0) 50 else 350)
            assertEquals(Tier.SAVER, policy.value.tier)
        }
        fast(40_000)
        fast(41_000)
        assertEquals(Tier.SAVER, policy.value.tier)
        fast(42_000)
        assertEquals(Tier.HI_RES, policy.value.tier)
    }

    @Test fun manualModesBypassEveryTier() {
        for (tier in Tier.entries) {
            for (quality in listOf(AudioQuality.LOW, AudioQuality.HIGH, AudioQuality.HIGHEST)) {
                assertEquals(quality, Estimate(tier).resolve(quality))
            }
        }
    }
}
