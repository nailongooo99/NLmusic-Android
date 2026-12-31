package com.apple.android.music

import org.junit.Assert.*
import org.junit.Test

class Build76TargetedTest {
    @Test fun sixSecondActualMediaAndBoundedFallback() {
        assertTrue(PreviewDurationPolicy.isSixSecond(6_000, 180_000))
        assertTrue(PreviewDurationPolicy.isPreview(5_500, 180_000))
        assertTrue(PreviewDurationPolicy.isPreview(6_500, 180_000))
        assertFalse(PreviewDurationPolicy.isPreview(5_499, 180_000))
        assertFalse(PreviewDurationPolicy.isPreview(6_501, 180_000))
        assertFalse(PreviewDurationPolicy.isPreview(6_000, 6_000))
        assertFalse(PreviewDurationPolicy.isPreview(6_000, 0))
        assertEquals(3, PreviewDurationPolicy.MAX_OTHER_PLATFORMS)
        assertFalse(PreviewDurationPolicy.shouldBlock(false, false, 6_000, 180_000))
        assertTrue(PreviewDurationPolicy.shouldBlock(false, true, 6_000, 180_000))
        assertTrue(PreviewDurationPolicy.shouldBlock(false, false, 30_000, 180_000))
    }

    @Test fun sourceChoicesRoundTripAndRejectUnknownValues() {
        assertEquals(6, LyricSourcePolicy.choices.size)
        LyricSourcePolicy.choices.forEach { assertEquals(it, LyricSourcePolicy.normalize(it)) }
        assertEquals(LyricSourcePolicy.AUTO, LyricSourcePolicy.normalize("unknown"))
    }

    @Test fun realWordTimingPreferredButIncompleteTimelineIsNot() {
        val base = (0..9).map { i -> LyricLine(i * 10_000L, "Test $i") }
        val words = base.map { it.copy(words = listOf(LyricWord(it.text, it.startMs, 500))) }
        assertEquals(1, LyricSourcePolicy.preferred(listOf(base, words)))
        assertEquals(1, LyricSourcePolicy.preferred(listOf(words.take(2), base)))
        assertEquals(0, LyricSourcePolicy.preferred(listOf(base, base)))
        assertEquals(-1, LyricSourcePolicy.preferred(listOf(emptyList())))
    }

    @Test fun enhancedLrcTimingAndAuxiliaryTextAreRetained() {
        val line = LyricsParser.parse("[00:01.000]<00:01.000>A<00:01.500>B<00:02.000>").single()
        assertEquals("AB", line.text)
        assertTrue(line.hasTimedWords)
        assertEquals(listOf(500L, 500L), line.words.map { it.durationMs })
        val partial = LyricsParser.parse("[00:01.000]<00:01.000>A").single()
        assertEquals("A", partial.text)
        assertFalse(partial.hasTimedWords)
        val enriched = listOf(line.copy(translation = "译", romanization = "AB"))
        assertEquals(enriched, LyricsParser.translated(enriched, "[00:01.000]//"))
        assertEquals(enriched, LyricsParser.romanized(enriched, "[00:20.000]Other"))
    }

    @Test fun lyricOnlyMetadataScoreRejectsDifferentVersions() {
        fun score(title: String = "Fixture", artist: String = "Artist", duration: Long = 180_000) =
            LyricRecordingMatch.score("Fixture", "Artist", "Album", 180_000,
                title, artist, "Album", duration)
        assertEquals(100, score())
        assertNull(score(title = "Fixture (Live)"))
        assertNull(score(artist = "Other"))
        assertNull(score(duration = 200_000L))
        assertEquals(95, score(duration = 182_000L))
        assertEquals(90, score(duration = 0L))
    }

    @Test fun authenticSceneIdNotDisplayNameControlsSelection() {
        assertEquals(123456789012L, QishuiScenePolicy.id("scene:123456789012:mode"))
        assertTrue(sameQishuiMode("scene:123:mode", "scene:123:drive"))
        assertFalse(sameQishuiMode("scene:123:mode", "scene:124:mode"))
        assertEquals("fresh", normalizeQishuiFeedMode("fresh"))
        assertEquals("default", normalizeQishuiFeedMode("scene:bad:mode"))
    }
}
