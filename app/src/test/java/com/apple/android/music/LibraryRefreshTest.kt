package com.apple.android.music

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LibraryRefreshTest {
    private fun track(platform: Platform, duration: Long = 180_000, title: String = "同一首歌") =
        MusicTrack(platform.key, title, "歌手", platform, duration = duration)

    private fun checked(song: MusicTrack, playable: MusicTrack? = song, rank: Int = 0,
                        cover: String = "", words: Boolean = false): LibraryTrackCheck =
        LibraryTrackCheck(song, playable, rank, cover, LyricRepository.Match(
            if (words) listOf(LyricLine(0, "你", listOf(LyricWord("你", 0, 500)))) else emptyList()))

    @Test fun audioProbeRejectsSuccessPagesAndAcceptsMedia() {
        fun accepts(text: String, mime: String) = LibraryRefresh.hasAudioHeader(text.toByteArray(), mime)
        assertFalse(accepts("<html>Access denied", "audio/mpeg"))
        assertFalse(accepts("  {\"error\":404}", "audio/mpeg"))
        assertFalse(accepts("Service unavailable", "audio/mpeg"))
        assertFalse(accepts("", "audio/mpeg"))
        assertTrue(accepts("ID3\u0000\u0000\u0000", "application/octet-stream"))
        assertTrue(accepts("fLaC\u0000\u0000\u0000", "application/octet-stream"))
        assertTrue(accepts("#EXTM3U\n#EXTINF:6.0", "application/vnd.apple.mpegurl"))
    }

    @Test fun optionalIsrcMetadataDoesNotAbortVerifiedMatching() {
        val qq = track(Platform.QQ)
        val wy = track(Platform.NETEASE)
        assertTrue(MusicRuntime.verifiedVersionMatch(qq, wy))
        assertTrue(MusicRuntime.verifiedVersionMatch(qq.copy(extra = "{invalid"), wy))
        assertTrue(MusicRuntime.verifiedVersionMatch(qq, wy.copy(extra = "{invalid")))
        assertTrue(MusicRuntime.verifiedVersionMatch(qq.copy(extra = "{}"), wy.copy(extra = "{}")))
        assertFalse(MusicRuntime.verifiedVersionMatch(qq, wy.copy(artist = "其他歌手", extra = "{invalid")))
    }

    @Test fun directVerifiedSourceWinsOverBorrowedAudio() {
        val qq = track(Platform.QQ)
        val wy = track(Platform.NETEASE)
        val groups = LibraryRefresh.findDuplicates(listOf(checked(qq, wy, cover = "art"), checked(wy, rank = 1)))
        assertEquals(wy, groups.single().keep.song)
    }

    @Test fun equalAudioQualityPrefersCoverAndTimedLyrics() {
        val qq = track(Platform.QQ)
        val wy = track(Platform.NETEASE)
        val groups = LibraryRefresh.findDuplicates(listOf(checked(qq, cover = "art"), checked(wy, cover = "art", words = true)))
        assertEquals(wy, groups.single().keep.song)
    }

    @Test fun excludesDistinctVersionsAndUnverifiedChoices() {
        val qq = track(Platform.QQ)
        val wy = track(Platform.NETEASE)
        assertTrue(LibraryRefresh.findDuplicates(listOf(checked(qq, null), checked(wy, null))).isEmpty())
        assertTrue(LibraryRefresh.findDuplicates(listOf(checked(qq), checked(wy.copy(title = "同一首歌（现场）")))).isEmpty())
        assertTrue(LibraryRefresh.findDuplicates(listOf(checked(qq), checked(wy.copy(duration = 0)))).isEmpty())
        assertTrue(LibraryRefresh.findDuplicates(listOf(checked(qq), checked(wy.copy(artist = "另一位歌手")))).isEmpty())
    }

    @Test fun checksWholeGroupBeforeConsolidatingVersions() {
        val qq = track(Platform.QQ, 180_000)
        val wy = track(Platform.NETEASE, 184_000)
        val kg = track(Platform.KUGOU, 188_000)
        val groups = LibraryRefresh.findDuplicates(listOf(checked(qq), checked(wy), checked(kg)))
        assertEquals(listOf(qq, wy), groups.single().tracks)
    }
}
