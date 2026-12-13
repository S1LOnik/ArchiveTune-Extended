package moe.rukamori.archivetune.ui.player

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.VectorConverter
import androidx.compose.foundation.gestures.DraggableState
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.runBlocking
import moe.rukamori.archivetune.constants.MiniPlayerStyle
import moe.rukamori.archivetune.ui.component.BottomSheetState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MorningGeometryTest {
    @Test
    fun compactPillLeavesRoomForBothControls() {
        for (style in listOf(MiniPlayerStyle.STANDARD, MiniPlayerStyle.BAR)) {
            for (step in 0..100) {
                val g = resolveMiniPlayerSpringGeometry(step / 100f, style)
                assertEquals(g.outerStartPadding, g.outerEndPadding)
                assertEquals(1f, g.standardCompactAlpha + g.standardExpandedAlpha, 0.001f)
                if (step == 100) {
                    assertTrue("Reserve edge, 48dp target and gap", g.outerStartPadding >= 60.dp)
                    assertTrue("Compact row must fit a 48dp control", g.containerHeight >= 48.dp)
                    assertTrue(320.dp - g.outerStartPadding - g.outerEndPadding >= 144.dp)
                }
            }
        }
    }

    @Test
    fun sheetAnchorTracksRapidSnaps() = runBlocking {
        val position = Animatable(0.dp, Dp.VectorConverter)
        position.updateBounds(0.dp, 640.dp)
        val sheet = BottomSheetState(
            draggableState = DraggableState { },
            coroutineScope = this,
            animatable = position,
            onAnchorChanged = {},
            animationsDisabled = true,
            density = Density(2f),
            collapsedBound = 72.dp,
        )
        repeat(5) {
            sheet.snapTo(640.dp)
            assertTrue(sheet.isExpanded && sheet.isExpandedOrExpanding)
            sheet.snapTo(72.dp)
            assertTrue(sheet.isCollapsed && !sheet.isExpandedOrExpanding)
            sheet.snapTo(0.dp)
            assertTrue(sheet.isDismissed && !sheet.isExpandedOrExpanding)
        }
    }
}
