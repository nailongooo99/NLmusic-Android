package com.apple.android.music

import org.junit.Assert.*
import org.junit.Test

/** Pure catalog/settings invariants; no platform network dependency in these tests. */
class MusicCatalogTest {
    @Test fun platformCoverage() {
        val expectedKeys = setOf("tx", "wy", "kg", "kw", "mg", "qs", "bili")
        assertEquals(expectedKeys.size, Platform.entries.size)
        assertEquals("tx", Platform.QQ.key)
        assertEquals("bili", Platform.BILIBILI.key)
        assertEquals(expectedKeys, Platform.entries.map { it.key }.toSet())
        Platform.entries.forEach {
            // Qishui uses a bundled icon; Bilibili uses the existing music-note fallback.
            val usesLocalArtwork = it == Platform.QISHUI || it == Platform.BILIBILI
            assertTrue("${it.title} logo must use HTTPS or an explicitly supported local fallback",
                it.logoUrl.startsWith("https://") || (usesLocalArtwork && it.logoUrl.isEmpty()))
            assertTrue("${it.title} homepage must use HTTPS", it.homepage.startsWith("https://"))
        }
    }

    @Test fun catalogHasUniqueBoardIdentifiers() {
        Platform.entries.forEach { platform ->
            val boards = MusicApi.baselineCharts(platform)
            assertTrue("${platform.title} should include boards", boards.size >= 4)
            assertEquals(boards.size, boards.map { it.id }.distinct().size)
            assertTrue(boards.all { it.platform == platform && it.kind == CollectionKind.BOARD })
        }
    }

    @Test fun defaultPreferencesMeetRequirements() {
        val s = Preferences()
        assertEquals("跟随系统", s.theme)
        assertEquals(3, s.columns)
        assertFalse("Experimental materials default to safe mode", s.liquidGlassEnabled)
        assertFalse("COUI blur stays off by default for startup compatibility", s.couiBlurEnabled)
        assertTrue(s.analyticsEnabled)
        assertFalse(s.rememberProgress)
        assertTrue(s.simultaneousPlayback)
        assertTrue(s.lyricTranslation)
        assertEquals("FLAC", s.quality)
        assertFalse("Hot search is disabled by default", s.hotSearch)
        assertTrue(s.searchHistory)
    }

    @Test fun filterIncludesRequestedOptions() {
        assertEquals(
            listOf("推荐", "最热", "最新", "热藏", "飙升"),
            SortType.entries.map { it.label }
        )
    }
}
