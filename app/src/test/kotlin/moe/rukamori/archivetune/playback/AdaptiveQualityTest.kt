package moe.rukamori.archivetune.playback

import org.junit.Assert.*
import org.junit.Test

class AdaptiveQualityTest {
    private val wifi = Link(false, 50000, true, false)
    private val cell = Link(true, 50000, false, true)

    @Test fun capabilitiesAndCost() {
        val policy = AdaptivePolicy()
        for ((link, tier) in listOf(
            wifi to Tier.HI_RES, cell to Tier.HIGH, wifi.copy(downKbps = 500) to Tier.SAVER,
            cell.copy(metered = false, downKbps = 10000) to Tier.HIGH,
            cell.copy(metered = false) to Tier.HI_RES,
            wifi.copy(downKbps = 5000) to Tier.CD,
        )) {
            policy.reset(link)
            assertEquals(tier, policy.value.tier)
        }
    }

    @Test fun ewmaAndHysteresis() {
        val policy = AdaptivePolicy()
        policy.reset(wifi)
        fun sample(bytes: Long, time: Long, latency: Long = 50) = policy.sample(wifi, bytes, 1000, latency, time)
        sample(125000, 20000)
        sample(250000, 21000)
        assertEquals(1.3, policy.value.mbps!!, 0.0001)
        assertEquals(Tier.HI_RES, policy.value.tier)
        sample(125000, 22000)
        assertEquals(Tier.HIGH, policy.value.tier)
        repeat(3) { sample(10000000, 23000L + it * 1000) }
        assertEquals(Tier.HIGH, policy.value.tier)
        sample(10000000, 37000)
        assertEquals(Tier.HI_RES, policy.value.tier)
        repeat(3) { sample(10000000, 55000L + it * 1000, 1000) }
        assertEquals(Tier.SAVER, policy.value.tier)
        policy.reset(cell)
        assertNull(policy.value.mbps)
    }

    @Test fun upgradesRespectAutoAndManualOverride() {
        assertFalse(Estimate(Tier.HI_RES, 1.0, 40).permitsUpgrade(false, true, false))
        assertFalse(Estimate(Tier.HI_RES, 20.0, 600).permitsUpgrade(false, false, false))
        assertFalse(Estimate(Tier.HI_RES).permitsUpgrade(true, true, false))
        assertFalse(Estimate(Tier.CD).permitsUpgrade(false, true, false))
        assertFalse(Estimate(Tier.SAVER).permitsUpgrade(false, false, false))
        assertTrue(Estimate(Tier.SAVER).permitsUpgrade(true, true, true))
        assertTrue(Estimate(Tier.HI_RES).permitsUpgrade(false, true, false))
    }
}
