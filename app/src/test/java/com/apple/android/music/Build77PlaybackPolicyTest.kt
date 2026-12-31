package com.apple.android.music

import org.junit.Assert.*
import org.junit.Test

class Build77PlaybackPolicyTest {
    @Test fun requestedQualityIsCeiling() {
        assertEquals(listOf("128k"), AudioQualityPolicy.attempts("128k"))
        assertEquals(listOf("320k", "128k"), AudioQualityPolicy.attempts("320k"))
        assertEquals(listOf("flac", "exhigh", "320k", "128k"), AudioQualityPolicy.attempts("flac"))
        assertEquals(listOf("128k"), AudioQualityPolicy.attempts("128k", true))
    }
    @Test fun sixSecondTruncationRespectsPreviewPreference() {
        assertFalse(PreviewDurationPolicy.isSixSecond(6000L, 6000L))
        assertTrue(PreviewDurationPolicy.isSixSecond(6000L, 180000L))
        assertFalse(PreviewDurationPolicy.isPreview(0L, 180000L))
        assertTrue(PreviewDurationPolicy.shouldBlock(false, false, 6000L, 180000L))
    }
    @Test fun qishuiDoesNotPromoteStandard() {
        val flac = QishuiDirectQuality.Candidate("flac", "flac", 900000)
        assertNull(QishuiDirectQuality.select(listOf(flac), "128k"))
    }
}
