package com.apple.android.music

import org.junit.Assert.*
import org.junit.Test

class LanRoomRangeTest {
    @Test fun ranges() {
        assertEquals(0L..99L, lanByteRange("bytes=0-99", 1000))
        assertEquals(500L..999L, lanByteRange("bytes=500-", 1000))
        assertEquals(900L..999L, lanByteRange("bytes=-100", 1000))
        assertEquals(0L..9L, lanByteRange("bytes=-100", 10))
        assertNull(lanByteRange("bytes=1000-", 1000))
        assertNull(lanByteRange("bytes=5-1", 1000))
        assertNull(lanByteRange("bytes=0-2,5-9", 1000))
        assertNull(lanByteRange("bytes=0-", -1))
    }
    @Test fun clock() {
        assertEquals(1050, lanExpectedPosition(1000, true, 100, 5000))
        assertEquals(1000, lanExpectedPosition(1000, false, 100, 5000))
        assertEquals(1000, lanExpectedPosition(990, true, 100, 1000))
    }
}
