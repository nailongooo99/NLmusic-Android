package com.apple.android.music

import androidx.test.ext.junit.runners.AndroidJUnit4
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class Build63FeatureTest {
    @Test fun overlappingMembershipUsesLatestActiveRight() {
        val now = requireNotNull(KugouMembership.expiry("2026-12-23 00:00:00"))
        val d = JSONObject("""{"is_vip":1,"busi_vip":[
            {"product_type":"tvip","is_vip":1,"vip_end_time":"2026-12-24 00:00:00"},
            {"product_type":"tvip","is_vip":1,"vip_end_time":"2027-09-22 00:00:00"},
            {"product_type":"svip","is_vip":0,"vip_end_time":"2028-01-01 00:00:00"}]}""")
        val result = KugouMembership.parse(d, now)
        assertEquals("畅听 VIP", result.label)
        assertEquals(KugouMembership.expiry("2027-09-22 00:00:00"), result.expires)
        assertEquals(1, result.rights.count { it.active })
    }
    @Test fun songIdentityAndTimestampBoundary() {
        val song = MusicTrack("123", "Fixture", "Artist", Platform.NETEASE, duration = 12000)
        val lines = listOf(LyricLine(1000, "One"), LyricLine(2000, "Two"),
            LyricLine(3500, "A B", listOf(LyricWord("A", 3500, 100),
                LyricWord(" ", 3600, 100), LyricWord("B", 3700, 100))))
        val doc = requireNotNull(LyricPushDocument.build(song, 12000, lines, -2500,
            LyricPushPreferences(), "fixture", 7))
        assertEquals("Two", doc.lines.first().text)
        assertEquals(0L, doc.lines.first().begin)
        assertEquals(1000L, doc.lines.last().begin)
        val json = JSONObject(LyricPushDocument.info(doc, true))
        assertEquals("123", json.getString("songId"))
        assertEquals(song.libraryKey, json.getString("trackKey"))
        assertEquals(7L, json.getLong("sessionGeneration"))
        assertTrue(json.getString("lyric").contains("A B"))
        assertEquals(3500L, lines.last().startMs)
    }
    @Test fun committedSceneHistoryPreservesActualParent() {
        val home = musicDestination("home", null, null)
        val mine = musicDestination("mine", null, null)
        val playlist = musicDestination("mine", null, MusicCollection("p", "Fixture", Platform.QQ, CollectionKind.PLAYLIST))
        val artist = musicDestination("mine", "artist", null)
        val history = MusicSceneStack(home)
        history.record(mine)
        history.record(playlist)
        history.record(artist)
        assertEquals(playlist, history.parentOf(artist))
        history.record(playlist)
        assertEquals(mine, history.parentOf(playlist))
    }
}
