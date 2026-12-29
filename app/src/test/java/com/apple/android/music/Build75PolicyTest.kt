package com.apple.android.music

import org.junit.Assert.*
import org.junit.Test

class Build75PolicyTest {
    @Test fun currentQualityStaysExplicit() {
        assertEquals("lossless", CurrentQqQuality.requested("flac"))
        assertEquals("flac24bit", CurrentQqQuality.actual("hires"))
        assertEquals("hd", CurrentQqQuality.actual("qq_studio"))
        assertEquals("atmos", CurrentQqQuality.actual("dolby"))
        assertNull(CurrentQqQuality.actual("unknown"))
        assertNull(CurrentQqQuality.requested("bogus"))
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
