package com.apple.android.music

import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.json.JSONArray
import org.json.JSONObject

@RunWith(AndroidJUnit4::class)
class Release30RegressionTest {
    @Test fun playlistSortAndCollectionIdentity() {
        val a = MusicTrack("1", "Beta", "Alice", Platform.QISHUI)
        val b = MusicTrack("2", "Alpha", "Bob", Platform.QISHUI)
        val songs = listOf(a, b)
        assertEquals(listOf(b, a), sortPlaylist(songs, PlaylistSort.TITLE_ASC))
        assertEquals(songs, sortPlaylist(songs, PlaylistSort.TITLE_DESC))
        assertEquals(listOf(a, b), sortPlaylist(songs, PlaylistSort.ARTIST_ASC))
        assertEquals(songs, sortPlaylist(songs, PlaylistSort.DEFAULT))
        val collection = MusicCollection("99", "测试歌单", Platform.QISHUI, CollectionKind.PLAYLIST)
        assertNotEquals(collection.sortPreferenceKey, collection.copy(platform = Platform.NETEASE).sortPreferenceKey)
        assertNotEquals(collection.sortPreferenceKey, collection.copy(id = "100").sortPreferenceKey)
    }

    @Test fun personalizationRoundTripExcludesCredentials() {
        val data = PersonalizationBackup(
            mapOf("listenSaveEnabled" to false, "theme" to "跟随系统", "playlistSort:collection:qs:PLAYLIST:99" to "TITLE_ASC",
                "download.quality" to "320k", "cookie" to "never-export"),
            mapOf("offset:qs:1" to -120)
        )
        val json = BackupCodec.encode(emptyList(), emptyList(), emptyList(), emptyList(), personalization = data)
        assertEquals(5, JSONObject(json).getInt("version"))
        val restored = requireNotNull(BackupCodec.decode(json).personalization)
        assertEquals(false, restored.preferences["listenSaveEnabled"])
        assertEquals("TITLE_ASC", restored.preferences["playlistSort:collection:qs:PLAYLIST:99"])
        assertEquals(-120, restored.lyricOffsets["offset:qs:1"])
        assertFalse(restored.preferences.containsKey("cookie"))
    }

    @Test fun legacyBackupDoesNotResetPersonalization() {
        val json = JSONObject().put("type", "nailong.music.library").put("version", 1)
        listOf("favorites", "recent", "playlists", "searches").forEach { json.put(it, JSONArray()) }
        assertNull(BackupCodec.decode(json.toString()).personalization)
    }

    @Test fun settingsSearchSupportsPinyinAndAliases() {
        assertTrue(searchSettings("biantingbiancun").any { it.title == "边听边存" })
        assertTrue(searchSettings("btbc").any { it.title == "边听边存" })
        assertTrue(searchSettings("自动下载").any { it.title == "边听边存" })
        assertTrue(searchSettings("歌词延迟").any { it.title == "时间偏移（仅此歌曲）" })
        assertTrue(searchSettings("").isEmpty())
    }
}
