package moe.rukamori.archivetune.ui.utils

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AppBarSnapTest {
    @Test
    fun snapsToNearestEdgeWithMidpointCollapsed() {
        assertEquals(0f, appBarSnapTarget(-49f, -100f))
        assertEquals(-100f, appBarSnapTarget(-50f, -100f))
        assertEquals(-100f, appBarSnapTarget(-99f, -100f))
    }

    @Test
    fun ignoresUnmeasuredAndSettledBars() {
        assertNull(appBarSnapTarget(-10f, -Float.MAX_VALUE))
        assertNull(appBarSnapTarget(-10f, 0f))
        assertNull(appBarSnapTarget(0f, -100f))
        assertNull(appBarSnapTarget(-100f, -100f))
    }
}
