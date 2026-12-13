package com.apple.android.music

import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.json.JSONObject

@RunWith(AndroidJUnit4::class)
class Actions20BackupCodecTest {
    @Test fun completeLibraryRoundTrip() {
        val song = MusicTrack("123", "测试歌曲", "测试歌手", Platform.QISHUI,
            cover = "https://example.com/cover.jpg", playableUri = "https://example.com/temporary.mp3",
            duration = 180000L, extra = """{"albumId":"44","albumName":"测试专辑","cookie":"not-for-backup"}""")
        val alt = song.copy(id = "456", platform = Platform.NETEASE, playableUri = "")
        val playlist = MusicCollection("99", "已导入歌单", Platform.QISHUI, CollectionKind.PLAYLIST)
        val local = MusicCollection("local-01234567-89ab-cdef-0123-456789abcdef", "本地歌单", Platform.QISHUI, CollectionKind.PLAYLIST)
        val record = ListeningRecord("2026-12-13", 8, "qs:123", song.title, song.artist, "qs", 38000L, 1)
        val text = BackupCodec.encode(listOf(song), listOf(song), listOf(playlist), listOf("搜索历史"),
            listOf(record), listOf(PreferredSourceEntry("qs:123", alt)), listOf(LocalPlaylistSnapshot(local, listOf(song))))
        val backup = BackupCodec.decode(text)
        assertEquals(listOf("123"), backup.favorites.map { it.id })
        assertEquals(listOf("123"), backup.recent.map { it.id })
        assertEquals(listOf(playlist), backup.playlists)
        assertEquals(listOf("搜索历史"), backup.searches)
        assertEquals(listOf(record), backup.statistics)
        assertTrue(backup.statsIncluded && backup.preferredIncluded && backup.localIncluded)
        assertEquals("qs:123", backup.preferredSources.single().originalKey)
        assertEquals("123", backup.localPlaylists.single().songs.single().id)
        assertEquals("", backup.favorites.single().playableUri)
        assertFalse(JSONObject(backup.favorites.single().extra).has("cookie"))
    }
    @Test fun legacyBackupDoesNotClearNewerSections() {
        val data = JSONObject().put("type", "nailong.music.library").put("version", 1)
            .put("favorites", org.json.JSONArray()).put("recent", org.json.JSONArray())
            .put("playlists", org.json.JSONArray()).put("searches", org.json.JSONArray())
        val result = BackupCodec.decode(data.toString())
        assertFalse(result.statsIncluded)
        assertFalse(result.preferredIncluded)
        assertFalse(result.localIncluded)
    }
    @Test fun invalidVersionAndPartialPayloadAreRejected() {
        assertTrue(runCatching { BackupCodec.decode("{") }.isFailure)
        assertTrue(runCatching { BackupCodec.decode("""{"type":"nailong.music.library","version":99}""") }.isFailure)
    }
}
