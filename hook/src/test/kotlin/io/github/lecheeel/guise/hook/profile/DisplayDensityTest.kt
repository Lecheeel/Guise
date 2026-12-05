package io.github.lecheeel.guise.hook.profile

import org.junit.Assert.assertEquals
import org.junit.Test

class DisplayDensityTest {
    @Test
    fun rescalesDpAndRoundsToTheNearestPositiveSize() {
        assertEquals(764, rescaleDisplayDp(393, 560, 288))
        assertEquals(262, rescaleDisplayDp(393, 560, 840))
        assertEquals(1, rescaleDisplayDp(16, 160, Int.MAX_VALUE))
    }

    @Test
    fun preservesUndefinedDpAndDimensionsAtTheSameDensity() {
        assertEquals(0, rescaleDisplayDp(0, 560, 288))
        assertEquals(393, rescaleDisplayDp(393, 0, 288))
        assertEquals(393, rescaleDisplayDp(393, 560, 0))
        assertEquals(393, rescaleDisplayDp(393, 560, 560))
    }
}
