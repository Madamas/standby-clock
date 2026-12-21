package app.standbyclock.posture

import org.junit.Assert.*
import org.junit.Test

class StandByPolicyTest {
    @Test fun legacyThresholdsAndBoundaries() {
        assertTrue(StandByPolicy.canStart(9.8f, 0f, 0f))
        assertTrue(StandByPolicy.canStart(-9.8f, 0f, 0f))
        assertTrue(StandByPolicy.canStart(8f, 0f, 5.67f))
        assertFalse(StandByPolicy.canStart(6.5f, 0f, 0f))
        assertFalse(StandByPolicy.canStart(9f, 4f, 0f))
        assertFalse(StandByPolicy.canStart(9f, 0f, 7f))
        assertFalse(StandByPolicy.canStart(0f, 0f, 9.8f))
        assertTrue(StandByPolicy.isPortrait(0f, -9.8f))
        assertFalse(StandByPolicy.isPortrait(4f, 9f))
        assertTrue(StandByPolicy.canRearm(0f, -9.8f))
        assertFalse(StandByPolicy.canRearm(7f, 8.5f))
        assertTrue(StandByPolicy.sawLandscape(8f, 0f))
    }

    @Test fun physicalExitOnlySuppressedDuringFoldOrTransition() {
        assertFalse(StandByPolicy.suppressPhysicalExit(false, false))
        assertTrue(StandByPolicy.suppressPhysicalExit(true, false))
        assertTrue(StandByPolicy.suppressPhysicalExit(false, true))
        assertFalse(StandByPolicy.FLEX_AUTO_START_ENABLED)
    }

    @Test fun paneGeometry() {
        assertEquals(Pane(0, 0, 800, 900), safePane(800, 900, null))
        assertEquals(Pane(0, 0, 800, 450),
            safePane(800, 900, FoldBounds(0, 450, 800, 450, true)))
        assertEquals(Pane(0, 0, 800, 420),
            safePane(800, 900, FoldBounds(0, 420, 800, 460, true)))
        assertEquals(Pane(330, 0, 470, 900),
            safePane(800, 900, FoldBounds(320, 0, 330, 900, false)))
        assertEquals(Pane(0, 0, 800, 400),
            safePane(800, 400, FoldBounds(0, 450, 800, 450, true)))
    }
}
