package com.apple.android.music

import org.junit.Assert.*
import org.junit.Test

class Build75PolicyTest {
    @Test fun desktopLyricTransitionUsesAbsoluteActiveIndex() {
        assertArrayEquals(intArrayOf(0, 1), DesktopLyricWrapPolicy.visibleIndices(0, 5, 2, "continue"))
        assertArrayEquals(intArrayOf(2, 1), DesktopLyricWrapPolicy.visibleIndices(1, 5, 2, "continue"))
        assertArrayEquals(intArrayOf(2, 3), DesktopLyricWrapPolicy.visibleIndices(2, 5, 2, "continue"))
        assertArrayEquals(intArrayOf(4, 3), DesktopLyricWrapPolicy.visibleIndices(3, 5, 2, "continue"))
        assertArrayEquals(intArrayOf(2, 3), DesktopLyricWrapPolicy.visibleIndices(3, 4, 2, "continue"))
        assertArrayEquals(intArrayOf(1, 2), DesktopLyricWrapPolicy.visibleIndices(1, 5, 2, "jump"))
        assertArrayEquals(intArrayOf(3), DesktopLyricWrapPolicy.visibleIndices(3, 5, 1, "continue"))
        assertEquals("jump", DesktopLyricWrapPolicy.normalize("invalid"))
    }

    @Test fun knownEntitlementOnlyForSameOwnerAndMembership() {
        assertEquals("flac24bit", QishuiBenefitQuality.label(5))
        assertEquals("", QishuiBenefitQuality.label(0))
        assertEquals("flac", QishuiBenefitQuality.retain("", "flac", true, true))
        assertEquals("", QishuiBenefitQuality.retain("", "flac", false, true))
        assertEquals("", QishuiBenefitQuality.retain("", "flac", true, false))
        assertEquals("320k", QishuiBenefitQuality.retain("320k", "flac", true, true))
    }

    @Test fun parentReturnsOnlyActualMovement() {
        assertEquals(-5f, CouiScrollPolicy.consumed(-95f, -100f, -60f), 0f)
        assertEquals(8f, CouiScrollPolicy.consumed(-8f, -100f, 50f), 0f)
        assertEquals(0f, CouiScrollPolicy.consumed(-100f, -100f, -20f), 0f)
        assertEquals(0f, CouiScrollPolicy.consumed(0f, -100f, 60f), 0f)
        assertEquals(0f, CouiScrollPolicy.consumed(0f, -Float.MAX_VALUE, -20f), 0f)
    }
}
