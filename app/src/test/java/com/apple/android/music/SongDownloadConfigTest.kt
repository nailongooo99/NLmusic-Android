package com.apple.android.music

import org.junit.Assert.*
import org.junit.Test
import java.util.Base64

class SongDownloadConfigTest {
    @Test fun defaultsAndAllQualities() {
        val config = DownloadPreferences()
        assertEquals("/storage/emulated/0/Download/NLmusic", config.path)
        assertEquals(DownloadQuality.HIGH, config.quality)
        assertEquals("歌名-歌手", config.template)
        assertTrue(config.writeTags && config.embedPicture && config.embedLyrics &&
            config.embedTranslation && config.embedRomanization && config.embedEnhanced)
        assertEquals(listOf("128k", "320k", "flac", "flac24bit", "atmos", "atmos_plus", "master"),
            DownloadQuality.entries.map { it.id })
    }

    @Test fun scopedStoragePaths() {
        assertEquals("Download/NLmusic/", DownloadRules.relativePath(DownloadRules.DEFAULT_PATH))
        assertEquals("/storage/emulated/0/Download/test", DownloadRules.normalizedPath("storage/emulated/0/Download/test/"))
        assertEquals("Download/", DownloadRules.relativePath("/storage/emulated/0/Download"))
        for (bad in listOf("/storage/emulated/0/Download/../Music", "/storage/emulated/0/Download//x",
            "/storage/emulated/0/Music", "/storage/emulated/0/Download/.hidden", "/data/local/tmp"))
            assertNull(bad, DownloadRules.normalizedPath(bad))
    }

    @Test fun filenameTokensAndSanitization() {
        assertTrue(DownloadRules.validTemplate("{name}-{singer}-{album}-{source}-{id}-{quality}"))
        for (bad in listOf("", "歌手", "歌名/歌手", "歌名.mp3", "歌名-{unknown}", "歌名\u0000"))
            assertFalse(bad, DownloadRules.validTemplate(bad))
        assertEquals("歌-未知歌手", DownloadRules.fileBase("歌名-歌手", "歌/<>", "", "", "wy", "1", "320k"))
        assertEquals("_CON", DownloadRules.fileBase("歌名", "CON", "", "", "wy", "1", "320k"))
        val long = DownloadRules.fileBase("歌名", "🐉".repeat(200), "", "", "wy", "1", "320k")
        assertTrue(long.toByteArray(Charsets.UTF_8).size <= 180)
        assertEquals(45, long.codePointCount(0, long.length))
        assertEquals("曲-歌-专辑-QQ-1-320k", DownloadRules.fileBase("{name}-{singer}-{album}-{source}-{id}-{quality}",
            "曲", "歌", "专辑", "QQ", "1", "320k"))
    }

    @Test fun audioResponseValidation() {
        assertEquals("flac", DownloadRules.extension("https://example.test/file.mp3", "320k", "audio/flac; charset=utf-8"))
        assertEquals("m4a", DownloadRules.extension("https://example.test/file.m4a?sig=1", "master", ""))
        assertEquals("mp3", DownloadRules.extension("https://example.test/audio", "128k", ""))
        assertEquals("flac", DownloadRules.extension("https://example.test/audio", "flac", ""))
        assertEquals(5000L, DownloadRules.contentLength("bytes 0-0/5000", "1"))
        assertNull(DownloadRules.contentLength(null, "0"))
        assertTrue(DownloadRules.badType("application/json"))
        assertTrue(DownloadRules.badType("application/vnd.apple.mpegurl"))
        assertFalse(DownloadRules.badType("application/octet-stream"))
        assertEquals("flac", DownloadRules.detectedExtension("fLaC".toByteArray()))
        assertEquals("mp3", DownloadRules.detectedExtension("ID3".toByteArray()))
        assertEquals("m4a", DownloadRules.detectedExtension(byteArrayOf(0, 0, 0, 16) + "ftyp".toByteArray()))
        assertNull(DownloadRules.detectedExtension("<html>error".toByteArray()))
    }

    @Test fun lyricsFlagsAndEnhancedContainer() {
        val lines = listOf(LyricLine(1000, "你好", listOf(LyricWord("你", 1000, 300), LyricWord("好", 1300, 400)),
            "Hello", "ni hao"))
        val settings = DownloadPreferences()
        val all = DownloadRules.lyrics(lines, settings)
        assertTrue(all.contains("[00:01.000]你好"))
        assertTrue(all.contains("[00:01.000]Hello"))
        assertTrue(all.contains("[00:01.000]ni hao"))
        val field = all.substringAfter("[awlrc:").substringBeforeLast(']').split(',')
            .first { it.startsWith("awlrc:") }.substringAfter(':')
        val enhanced = String(Base64.getDecoder().decode(field), Charsets.UTF_8)
        assertEquals("[00:01.000]<0,300>你<300,400>好", enhanced)
        assertEquals("[00:01.000]你好", DownloadRules.lyrics(lines,
            settings.copy(embedTranslation = false, embedRomanization = false, embedEnhanced = false)))
        assertTrue(DownloadRules.lyrics(emptyList(), settings).isEmpty())
    }
}
