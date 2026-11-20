package com.apple.android.music

import org.junit.Assert.*
import org.junit.Test

class LyricsParserTest {
    @Test fun ordinaryLrcUsesLineTimingOnly() {
        val lines = LyricsParser.parse("[offset:50]\n[00:01.20][00:03.00]Test line")
        assertEquals(listOf(1250L, 3050L), lines.map { it.startMs })
        assertTrue(lines.all { it.words.isEmpty() })
        assertEquals(-1, LyricsParser.activeIndex(lines, 1249))
        assertEquals(0, LyricsParser.activeIndex(lines, 1250))
        assertEquals(1, LyricsParser.activeIndex(lines, 5000))
    }
    @Test fun providerWordTimings() {
        val fixtures = listOf(
            LyricFormat.YRC to "[1000,600](1000,300,0)A(1300,300,0)B",
            LyricFormat.QRC to "[1000,600]A(1000,300)B(1300,300)",
            LyricFormat.KRC to "[1000,600]<0,300,0>A<300,300,0>B",
            LyricFormat.LRCX to "[00:01.00]<0,300>A<300,300>B",
            LyricFormat.MRC to "[1000,600]A(1000,300)B(1300,300)"
        )
        fixtures.forEach { (format, fixture) ->
            val line = LyricsParser.parse(fixture, format).single()
            assertEquals(format.name, "AB", line.text)
            assertEquals(listOf(1000L, 1300L), line.words.map { it.startMs })
            assertEquals(listOf(300L, 300L), line.words.map { it.durationMs })
        }
    }
    @Test fun translationAlignmentAndUnrecognizedInput() {
        val lines = LyricsParser.parse("[00:01.000]A\n[00:02.000]B")
        val translated = LyricsParser.translated(lines, "[00:01.050]甲\n[00:02.300]乙")
        assertEquals("甲", translated[0].translation)
        assertEquals("", translated[1].translation)
        assertTrue(LyricsParser.parse("plain text").isEmpty())
    }
}
