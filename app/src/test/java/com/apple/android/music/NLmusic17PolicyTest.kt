package com.apple.android.music

import org.junit.Assert.*
import org.junit.Test

class NLmusic17PolicyTest {
    @Test fun currentProtocolIdsAndQuality() {
        val hash = "0123456789ABCDEF0123456789ABCDEF"
        assertEquals(32, hash.length)
        assertEquals(hash.lowercase() + "-42", CurrentProtocol.kugouId(hash, "42", ""))
        assertEquals("42", CurrentProtocol.kugouId("", "", "42"))
        assertNull(CurrentProtocol.kugouId("invalid", "", "https://example.org"))
        assertEquals("lossless", CurrentProtocol.kugouLevel("flac"))
        assertEquals("auto", CurrentProtocol.kugouLevel("unknown"))
        assertEquals("kugou", CurrentProtocol.platform("kg"))
        assertEquals("qqmusic", CurrentProtocol.platform("tx"))
    }

    @Test fun offsetsPreserveOriginalAndTimedWords() {
        val original = listOf(LyricLine(1000, "字", listOf(LyricWord("字", 1100, 500))))
        assertEquals(900L, shiftedLyrics(original, -100).single().startMs)
        assertEquals(1200L, shiftedLyrics(original, 100).single().words.single().startMs)
        assertEquals(1000L, original.single().startMs)
        assertEquals(500L, shiftedLyrics(original, 100).single().words.single().durationMs)
        assertEquals("当前：提前0.1秒", lyricOffsetDescription(-100))
        assertEquals("当前：延后0.1秒", lyricOffsetDescription(100))
        assertEquals(61000L, shiftedLyrics(original, 70000).single().startMs)
    }

    @Test fun sortUsesRealValuesAndUnknownLast() {
        val a = MusicTrack("1", "甲", "艺人", Platform.QQ, duration = 61000L)
        val b = MusicTrack("2", "乙", "艺人", Platform.QQ, duration = 90000L)
        val unknown = MusicTrack("3", "丙", "艺人", Platform.QQ)
        val tracks = listOf(unknown, a, b)
        val plays = mapOf(a.libraryKey to 2, b.libraryKey to 5)
        val dates = mapOf(a.libraryKey to 1000L, b.libraryKey to 2000L)
        assertEquals(listOf(b, a, unknown), sortPlaylist(tracks, PlaylistSort.PLAYS, plays))
        assertEquals(listOf(b, a, unknown), sortPlaylist(tracks, PlaylistSort.ADDED_NEW, added = dates))
        assertEquals(listOf(a, b, unknown), sortPlaylist(tracks, PlaylistSort.ADDED_OLD, added = dates))
        assertEquals(listOf(a, b, unknown), sortPlaylist(tracks, PlaylistSort.DURATION_SHORT))
        assertEquals(listOf(b, a, unknown), sortPlaylist(tracks, PlaylistSort.DURATION_LONG))
        assertEquals("播放 2 次 · 时长 1:01", playlistSortDetail(a, PlaylistSort.PLAYS, PlaylistSort.DURATION_SHORT, plays, dates))
        assertEquals("收藏时间未知", playlistSortDetail(unknown, PlaylistSort.ADDED_OLD, PlaylistSort.DEFAULT, plays, dates))
    }
}
