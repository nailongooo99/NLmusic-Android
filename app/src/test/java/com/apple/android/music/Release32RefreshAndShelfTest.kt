package com.apple.android.music

import org.junit.Assert.*
import org.junit.Test

class Release32RefreshAndShelfTest {
    @Test fun maximumRateUsesSameResolutionAndRespectsManualChoice() {
        val current = LyricDisplayPolicy.Mode(1, 1080, 2400, 60f)
        val high = LyricDisplayPolicy.Mode(2, 1080, 2400, 120f)
        val other = LyricDisplayPolicy.Mode(3, 1440, 3200, 144f)
        val modes = listOf(current, high, other)
        assertEquals(high, LyricDisplayPolicy.preferredMode(current, modes, LyricDisplayPolicy.MAXIMUM_RATE))
        assertEquals(current, LyricDisplayPolicy.preferredMode(current, modes, 60))
        assertNull(LyricDisplayPolicy.preferredMode(current, modes, 0))
        assertEquals(current, LyricDisplayPolicy.preferredMode(current, emptyList(), LyricDisplayPolicy.MAXIMUM_RATE))
    }

    @Test fun largeShelfHasBoundedRenderWindow() {
        assertTrue(shelfWindow(500f, 2000).count() <= 29)
        assertEquals(1, shelfWindow(0f, 1).count())
        assertTrue(shelfWindow(0f, 0).isEmpty())
    }
}
