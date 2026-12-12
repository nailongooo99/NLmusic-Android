package com.apple.android.music

import org.junit.Assert.*
import org.junit.Test

class TargetedReliabilityTest {
    @Test fun kuwoNegativeMarkersNeverLeak() {
        val raw = "[00:01.12]<1120,-1120>こんにちは<0,500>世界"
        for (format in listOf(LyricFormat.LRC, LyricFormat.LRCX)) {
            val row = LyricsParser.parse(raw, format).single()
            assertEquals("こんにちは世界", row.text)
            assertFalse(row.text.contains("<1120"))
            assertTrue(row.words.all { it.durationMs > 0 })
        }
    }

    @Test fun unicodeAndLegacyEncoding() {
        val lyric = "[00:01.00]你好 안녕하세요 こんにちは Привет café 🎵"
        assertEquals(lyric, LyricByteDecoder.decode(lyric.toByteArray(Charsets.UTF_8)))
        assertEquals(lyric, LyricByteDecoder.decode(lyric.toByteArray(Charsets.UTF_16LE)))
        assertEquals(lyric, LyricByteDecoder.decode(lyric.toByteArray(Charsets.UTF_16BE)))
        assertEquals(lyric, LyricByteDecoder.decode(byteArrayOf(0xff.toByte(), 0xfe.toByte()) + lyric.toByteArray(Charsets.UTF_16LE)))
        val chinese = "[00:01.00]中文歌词"
        assertEquals(chinese, LyricByteDecoder.decode(chinese.toByteArray(java.nio.charset.Charset.forName("GB18030"))))
        assertEquals("", LyricByteDecoder.decode(byteArrayOf(0xff.toByte(), 0xff.toByte()), false))
    }

    @Test fun urlFormsPreserveSignedQueryAndRejectLocalTargets() {
        val http = "http://api.example.com/a?sig=a%2Bb"
        assertEquals(http, SourceUrlPolicy.normalize(http))
        assertEquals("https://api.example.com/a", SourceUrlPolicy.normalize(" //api.example.com/a "))
        assertEquals("https://8.8.8.8/a", SourceUrlPolicy.normalize("https://8.8.8.8/a"))
        listOf("file:///etc/passwd", "https://localhost/a", "https://127.0.0.1/a",
            "https://192.168.1.2/a", "https://[::1]/", "https://[fc00::1]/",
            "https://user@api.example.com/", "https://0177.0.0.1/", "https://0x7f.0.0.1/",
            "https://2130706433/", "https://host.local/").forEach {
            assertNull(it, SourceUrlPolicy.normalize(it))
        }
    }
}
