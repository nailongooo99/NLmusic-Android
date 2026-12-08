package com.apple.android.music

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PreviewDurationPolicyTest {
    @Test fun detectsThirtySecondPreviewsOfLongTracks() {
        assertTrue(PreviewDurationPolicy.isPreview(29_000L, 180_000L))
        assertTrue(PreviewDurationPolicy.isPreview(30_999L, 180_000L))
    }

    @Test fun detectsFortyFourSecondPreviewsOfLongTracks() {
        assertTrue(PreviewDurationPolicy.isPreview(43_000L, 180_000L))
        assertTrue(PreviewDurationPolicy.isPreview(44_000L, 180_000L))
        assertTrue(PreviewDurationPolicy.isPreview(45_999L, 180_000L))
    }

    @Test fun doesNotInterruptUnknownOrGenuineShortTracks() {
        assertFalse(PreviewDurationPolicy.isPreview(29_500L, 0L))
        assertFalse(PreviewDurationPolicy.isPreview(44_000L, 46_000L))
        assertFalse(PreviewDurationPolicy.isPreview(31_000L, 180_000L))
        assertFalse(PreviewDurationPolicy.isPreview(42_999L, 180_000L))
        assertFalse(PreviewDurationPolicy.isPreview(46_000L, 180_000L))
    }

    @Test fun retriesAtMostThreeAlternatePlatforms() {
        assertTrue(PreviewDurationPolicy.MAX_OTHER_PLATFORMS == 3)
    }
}
