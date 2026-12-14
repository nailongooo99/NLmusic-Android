package com.apple.android.music

import org.junit.Assert.*
import org.junit.Test
import java.util.Base64
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking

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

    @Test fun descendingQualityAttemptsRespectSelectionAndStopAfterSuccess() = runBlocking {
        assertEquals(listOf("flac", "320k", "128k"),
            DownloadQuality.LOSSLESS.candidates(true).map { it.id })
        assertEquals(listOf("flac"), DownloadQuality.LOSSLESS.candidates(false).map { it.id })
        assertEquals(listOf("master", "atmos_plus", "atmos", "flac24bit", "flac", "320k", "128k"),
            DownloadQuality.MASTER.candidates(true).map { it.id })
        for (quality in DownloadQuality.entries) {
            val chain = quality.candidates(true)
            assertEquals(quality, chain.first())
            assertEquals(DownloadQuality.STANDARD, chain.last())
            assertEquals(chain.size, chain.distinct().size)
            assertTrue(chain.zipWithNext().all { (higher, lower) -> higher.ordinal > lower.ordinal })
        }
        val seen = mutableListOf<DownloadQuality>()
        val config = DownloadPreferences(quality = DownloadQuality.LOSSLESS)
        val result = config.tryQualities { quality, _ ->
            seen += quality
            if (quality == DownloadQuality.LOSSLESS) throw DownloadQualityUnavailable("fixture")
            quality
        }
        assertEquals(DownloadQuality.HIGH, result)
        assertEquals(listOf(DownloadQuality.LOSSLESS, DownloadQuality.HIGH), seen)
        assertEquals(DownloadQuality.LOSSLESS, config.quality)
    }

    @Test fun noRetryOnCancellationStorageOrDisabledFallback() = runBlocking {
        val config = DownloadPreferences(quality = DownloadQuality.LOSSLESS)
        for (error in listOf(CancellationException("cancelled"), IOException("disk full"),
            SecurityException("permission"))) {
            var attempts = 0
            val failure = runCatching { config.tryQualities<String> { _, _ -> attempts++; throw error } }.exceptionOrNull()
            assertSame(error, failure)
            assertEquals(1, attempts)
        }
        var strictAttempts = 0
        val strict = runCatching {
            config.copy(allowLowerQuality = false).tryQualities<String> { _, _ ->
                strictAttempts++; throw DownloadQualityUnavailable("unsupported")
            }
        }.exceptionOrNull()
        assertTrue(strict is DownloadQualityUnavailable)
        assertEquals(1, strictAttempts)
        var allAttempts = 0
        val exhausted = runCatching {
            config.tryQualities<String> { _, _ -> allAttempts++; throw DownloadQualityUnavailable("unsupported") }
        }.exceptionOrNull()
        assertTrue(exhausted is IOException)
        assertEquals(3, allAttempts)
    }

    @Test fun id3OffsetAndPlayerLyricBounds() {
        val tag = byteArrayOf(73, 68, 51, 4, 0, 0, 0, 0, 1, 0)
        assertEquals(138L, DownloadRules.id3AudioOffset(tag))
        tag[5] = 16
        assertEquals(148L, DownloadRules.id3AudioOffset(tag))
        tag[9] = 128.toByte()
        assertNull(DownloadRules.id3AudioOffset(tag))
        val normalized = PlayerLyricPreferences(-3, " #abcdef ", "invalid").normalized()
        // Normalization now snapshots the selected animation's own color pair.
        // Keep the original font/color checks and assert the new persisted map explicitly.
        assertEquals(
            PlayerLyricPreferences(
                fontSize = 1,
                playedColor = "#ABCDEF",
                unplayedColor = "auto",
                animationColors = mapOf(
                    "wave" to mapOf("played" to "#ABCDEF", "unplayed" to "auto")
                )
            ),
            normalized
        )
        assertEquals(normalized, normalized.normalized())
        assertEquals(200, PlayerLyricPreferences(999).normalized().fontSize)
        assertEquals(30, PlayerLyricPreferences().normalized().fontSize)
    }

    @Test fun playerLyricColorsRemainIndependentAcrossAnimations() {
        val modes = LyricAnimation.entries
        val expected = modes.mapIndexed { index, mode ->
            mode.upstreamId to mapOf(
                "played" to String.format(java.util.Locale.ROOT, "#%06X", 0x123400 + index),
                "unplayed" to String.format(java.util.Locale.ROOT, "#%06X", 0x654300 + index)
            )
        }.toMap()
        // A migrated preference retains the current animation's color pair.
        val wave = expected.getValue("wave")
        var prefs = PlayerLyricPreferences(
            animation = LyricAnimation.WAVE,
            playedColor = wave.getValue("played"),
            unplayedColor = wave.getValue("unplayed")
        ).normalized()
        assertEquals(mapOf("wave" to wave), prefs.animationColors)

        // A never-customized animation starts with the original automatic colors.
        // Give each animation distinct played/unplayed colors.
        for (mode in modes.filterNot { it == LyricAnimation.WAVE }) {
            prefs = prefs.selectAnimation(mode)
            assertEquals("auto", prefs.playedColor)
            assertEquals("auto", prefs.unplayedColor)
            val colors = expected.getValue(mode.upstreamId)
            prefs = prefs.copy(
                playedColor = colors.getValue("played"),
                unplayedColor = colors.getValue("unplayed")
            ).normalized()
        }

        // Switching repeatedly must restore both colors without overwriting any mode.
        for (mode in modes + modes.reversed()) {
            prefs = prefs.selectAnimation(mode).normalized()
            val colors = expected.getValue(mode.upstreamId)
            assertEquals(colors.getValue("played"), prefs.playedColor)
            assertEquals(colors.getValue("unplayed"), prefs.unplayedColor)
            assertEquals(expected, prefs.animationColors)
        }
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
