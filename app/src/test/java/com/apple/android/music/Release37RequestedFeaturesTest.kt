package com.apple.android.music

import org.junit.Assert.*
import org.junit.Test

class Release37RequestedFeaturesTest {
    @Test fun lyricContextIncludesNeighbors() {
        assertEquals("前一句\n命中歌词\n后一句",
            LyricSearchContext.around(listOf("前一句", "", "命中歌词", "后一句", "末尾"), "命中"))
        assertEquals("Hello\nWorld", LyricSearchContext.around(listOf("Hello", "World"), "HELLO"))
        assertEquals("Hello\nWorld", LyricSearchContext.around(listOf("Hello", "World"), "world"))
        assertNull(LyricSearchContext.around(listOf("Hello"), "missing"))
        assertNull(LyricSearchContext.around(listOf("Hello"), " "))
    }

    @Test fun qishuiDirectPrefersRequestedGrantThenLowerQuality() {
        val standard = QishuiDirectQuality.Candidate("standard", "128k", 128000)
        val lossless = QishuiDirectQuality.Candidate("lossless", "flac", 900000)
        val highRes = QishuiDirectQuality.Candidate("hires", "flac24bit", 1800000)
        val candidates = listOf(standard, lossless, highRes)
        assertEquals(lossless, QishuiDirectQuality.select(candidates, "flac"))
        assertEquals(standard, QishuiDirectQuality.select(candidates, "320k"))
        assertEquals(highRes, QishuiDirectQuality.select(candidates, "flac24bit"))
        assertEquals(lossless, QishuiDirectQuality.select(listOf(lossless, highRes), "128k"))
        assertNull(QishuiDirectQuality.select(emptyList(), "flac"))
        assertEquals("flac", QishuiDirectQuality.tier("lossless", "flac", 900000))
        assertEquals("flac24bit", QishuiDirectQuality.tier("hires", "flac", 1800000))
    }
}
