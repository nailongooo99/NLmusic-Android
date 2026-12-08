package com.apple.android.music;

import org.junit.Test;
import static org.junit.Assert.*;

public class AccountPlaylistLayoutTest {
    @Test public void filtersOnlyTheSelectedPlatform() {
        for (String key : new String[]{"wy","tx","qs","kg"}) {
            assertTrue(AccountPlaylistFilter.matches("all", key));
            assertTrue(AccountPlaylistFilter.matches(key, key));
            for (String other : new String[]{"wy","tx","qs","kg"}) {
                assertEquals(key.equals(other), AccountPlaylistFilter.matches(key, other));
            }
        }
        assertFalse(AccountPlaylistFilter.matches(null, "wy"));
        assertFalse(AccountPlaylistFilter.matches("qs", null));
    }
    @Test public void measuredWidthGovernsChoiceAndAlertLayout() {
        assertTrue(AdaptiveButtonLayout.fits(246, 2, 6, 32, 88));
        assertFalse(AdaptiveButtonLayout.fits(245, 2, 6, 32, 88));
        assertFalse(AdaptiveButtonLayout.fits(246, 2, 6, 32, 100));
        assertTrue(AdaptiveButtonLayout.fits(160, 1, 6, 32, 128));
        assertFalse(AdaptiveButtonLayout.fits(0, 2, 6, 32, 88));
        assertFalse(AdaptiveButtonLayout.fits(246, 0, 6, 32, 88));
        assertFalse(AdaptiveButtonLayout.fits(Integer.MAX_VALUE, Integer.MAX_VALUE, 6, 32, 88));
    }
}
