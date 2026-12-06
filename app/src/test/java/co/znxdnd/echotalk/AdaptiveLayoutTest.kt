package co.znxdnd.echotalk

import androidx.compose.ui.unit.dp
import co.znxdnd.echotalk.ui.layout.*
import org.junit.Assert.*
import org.junit.Test

class AdaptiveLayoutTest {

    @Test
    fun `compact phones select compact width and bottom navigation bar`() {
        val targets = listOf(
            360.dp to 740.dp,
            360.dp to 800.dp,
            393.dp to 852.dp,
            412.dp to 915.dp
        )
        for ((w, h) in targets) {
            val state = computeAdaptiveLayoutState(w, h, fontScale = 1.0f)
            assertEquals("Width $w must be COMPACT", WindowWidthClass.COMPACT, state.widthClass)
            assertEquals("Navigation mode must be BOTTOM_BAR for $w x $h", AdaptiveNavigationMode.BOTTOM_BAR, state.navigationMode)
            assertFalse(state.isShortAndNarrow)
            assertFalse(state.isTwoPaneSplit)
            assertEquals(2, state.gridColumns)
            assertTrue(state.maxBubbleWidth <= 560.dp)
        }
    }

    @Test
    fun `foldable cover screen behaves like tall compact phone`() {
        val targets = listOf(
            340.dp to 780.dp,
            360.dp to 840.dp
        )
        for ((w, h) in targets) {
            val state = computeAdaptiveLayoutState(w, h)
            assertEquals(WindowWidthClass.COMPACT, state.widthClass)
            assertEquals(AdaptiveNavigationMode.BOTTOM_BAR, state.navigationMode)
            assertFalse(state.isShortAndNarrow)
        }
    }

    @Test
    fun `foldable unfolded behaves like medium width and collapsed rail with two pane split`() {
        val targets = listOf(
            600.dp to 780.dp,
            673.dp to 841.dp
        )
        for ((w, h) in targets) {
            val state = computeAdaptiveLayoutState(w, h)
            assertEquals(WindowWidthClass.MEDIUM, state.widthClass)
            assertEquals(AdaptiveNavigationMode.RAIL_COLLAPSED, state.navigationMode)
            assertTrue("Unfolded foldable must be two pane split", state.isTwoPaneSplit)
            assertEquals(80.dp, state.railWidth)
            assertEquals(3, state.gridColumns)
        }
    }

    @Test
    fun `flip cover screen triggers short and narrow with compact side icon rail`() {
        val flipTargets = listOf(
            260.dp to 300.dp,
            300.dp to 340.dp
        )
        for ((w, h) in flipTargets) {
            val state = computeAdaptiveLayoutState(w, h)
            assertTrue("Flip cover $w x $h must be short and narrow", state.isShortAndNarrow)
            assertEquals(AdaptiveNavigationMode.FLIP_SIDE_RAIL, state.navigationMode)
            assertEquals(54.dp, state.railWidth)
            assertEquals(1, state.gridColumns)
            assertFalse("Flip cover is single pane", state.isTwoPaneSplit)
        }
    }

    @Test
    fun `tablets and large foldables select medium or expanded labeled rail`() {
        val mediumTablet = computeAdaptiveLayoutState(700.dp, 1024.dp)
        assertEquals(WindowWidthClass.MEDIUM, mediumTablet.widthClass)
        assertEquals(AdaptiveNavigationMode.RAIL_COLLAPSED, mediumTablet.navigationMode)
        assertTrue(mediumTablet.isTwoPaneSplit)

        val expandedTablet = computeAdaptiveLayoutState(900.dp, 1200.dp)
        assertEquals(WindowWidthClass.EXPANDED, expandedTablet.widthClass)
        assertEquals(AdaptiveNavigationMode.RAIL_PERMANENT_LABELED, expandedTablet.navigationMode)
        assertEquals(98.dp, expandedTablet.railWidth)
        assertEquals(4, expandedTablet.gridColumns)
        assertTrue(expandedTablet.isTwoPaneSplit)
    }

    @Test
    fun `landscape phones select compact height and preserve responsive bubbles`() {
        val landscapePhones = listOf(
            740.dp to 360.dp,
            915.dp to 412.dp
        )
        for ((w, h) in landscapePhones) {
            val state = computeAdaptiveLayoutState(w, h, isLandscape = true)
            assertEquals(WindowHeightClass.COMPACT, state.heightClass)
            assertTrue(state.isLandscape)
            assertTrue("Bubbles must never exceed 560dp", state.maxBubbleWidth <= 560.dp)
        }
    }

    @Test
    fun `font scales 1_0, 1_3, and 2_0 compute valid layout metrics`() {
        val fontScales = listOf(1.0f, 1.3f, 2.0f)
        for (scale in fontScales) {
            val state = computeAdaptiveLayoutState(393.dp, 852.dp, fontScale = scale)
            assertEquals(scale, state.fontScale)
            assertTrue(state.maxBubbleWidth > 0.dp && state.maxBubbleWidth <= 560.dp)
        }
    }

    @Test
    fun `tabletop posture is detected for half-opened foldables`() {
        val tabletopState = computeAdaptiveLayoutState(
            widthDp = 673.dp,
            heightDp = 841.dp,
            hinge = HingeTelemetry(
                hasHinge = true,
                orientation = HingeOrientation.HORIZONTAL,
                hingePositionDp = 420.dp,
                hingeThicknessDp = 12.dp
            )
        )
        assertEquals(FoldPostureState.HALF_OPENED, tabletopState.foldPosture)
        assertTrue(tabletopState.isTabletop)
    }

    @Test
    fun `maxBubbleWidthForPane respects 78 percent cap and 560dp hard limit`() {
        assertEquals(234f, maxBubbleWidthForPane(300.dp).value, 0.01f)
        assertEquals(312f, maxBubbleWidthForPane(400.dp).value, 0.01f)
        assertEquals(560f, maxBubbleWidthForPane(1000.dp).value, 0.01f)
    }
}
