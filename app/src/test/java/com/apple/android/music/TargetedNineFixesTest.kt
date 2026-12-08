package com.apple.android.music

import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

class TargetedNineFixesTest {
    @Test fun qishuiRetriesOnlyAfterScanAndStops() {
        assertFalse(QishuiLoginRetryPolicy.canRetry(1049, false, 0))
        assertTrue(QishuiLoginRetryPolicy.canRetry(1049, true, 0))
        assertTrue(QishuiLoginRetryPolicy.canRetry(1049, true, 2))
        assertFalse(QishuiLoginRetryPolicy.canRetry(1049, true, 3))
        assertTrue(QishuiLoginRetryPolicy.canRetry(7, false, 0))
        assertFalse(QishuiLoginRetryPolicy.canRetry(2046, true, 0))
        assertFalse(QishuiLoginRetryPolicy.canRetry(0, true, 0))
    }

    @Test fun localChineseTextAndEncoding() {
        val lrc = "[00:01.000]你好，奶龙"
        assertEquals(lrc, LocalAudioText.decode(lrc.toByteArray(Charsets.UTF_8)))
        assertEquals(lrc, LocalAudioText.decode(("\uFEFF" + lrc).toByteArray(Charsets.UTF_16LE)))
        assertEquals(lrc, LocalAudioText.decode(lrc.toByteArray(java.nio.charset.Charset.forName("GB18030"))))
        val garbled = "奶龙".toByteArray(Charsets.UTF_8).toString(Charsets.ISO_8859_1)
        assertEquals("奶龙", LocalAudioText.tag(garbled, "fallback"))
        assertEquals("fallback", LocalAudioText.tag("\uFFFD", "fallback"))
        assertEquals("奶龙", LocalAudioText.tag("奶龙", "fallback"))
        assertEquals("Café", LocalAudioText.tag("Café", "fallback"))
    }

    @Test fun localLrcRoundTripWithTranslation() {
        val input = listOf(LyricLine(1000, "你好", listOf(
            LyricWord("你", 1000, 300), LyricWord("好", 1300, 400)), "Hello", "ni hao"))
        val encoded = DownloadRules.lyrics(input, DownloadPreferences())
        val decoded = LocalAudioText.parse(encoded)
        assertEquals(input, decoded)
    }

    @Test fun dateRangeIncludesEndDayAndHandlesDst() {
        val zone = ZoneId.of("America/Los_Angeles")
        val day = LocalDate.of(2026, 3, 8)
        val after = day.plusDays(2).atStartOfDay(zone).toInstant().toEpochMilli()
        val bounds = NetworkUsageRange.dates(day, day, zone, after)!!
        assertEquals(23L * 60 * 60 * 1000, bounds.second - bounds.first)
        assertNull(NetworkUsageRange.dates(day, day.minusDays(1), zone, after))
        assertNull(NetworkUsageRange.dates(day.plusDays(4), day.plusDays(4), zone, after))
        val noon = bounds.first + 3600000
        assertEquals(noon, NetworkUsageRange.dates(day, day, zone, noon)!!.second)
    }

    @Test fun customColorValidation() {
        assertEquals("#12ABEF", ThemeColors.normalize(" #12abef "))
        assertFalse(ThemeColors.valid("#123"))
        assertFalse(ThemeColors.valid("#12345678"))
        assertEquals("#0088FF", ThemeColors.normalize("invalid"))
    }
}
