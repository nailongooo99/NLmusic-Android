package com.apple.android.music

import android.content.ComponentName
import android.content.Context
import android.content.pm.ActivityInfo
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class Build65FeatureTest {
    @Test fun conceptMembershipWinsAndExpiredEntriesNeverWin() {
        val now = requireNotNull(KugouMembership.expiry("2026-12-24 00:00:00"))
        val fixture = JSONObject("""{"is_vip":1,"busi_vip":[
            {"product_type":"svip","is_vip":1,"vip_end_time":"2026-12-23 00:00:00"},
            {"product_type":"svip","is_vip":1,"vip_end_time":"2027-01-02 00:00:00"},
            {"product_type":"tvip","is_vip":1,"vip_end_time":"2029-01-01 00:00:00"}]}""")
        val result = KugouMembership.parse(fixture, now)
        assertEquals("概念版 VIP", result.label)
        assertEquals(KugouMembership.expiry("2027-01-02 00:00:00"), result.expires)
        assertEquals("暂未开通 VIP", KugouMembership.parse(JSONObject("""{"is_vip":1,"busi_vip":[]}"""), now).label)
    }
    @Test fun launcherReusesTask() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        @Suppress("DEPRECATION")
        val info = context.packageManager.getActivityInfo(ComponentName(context, MainActivity::class.java), 0)
        assertEquals(ActivityInfo.LAUNCH_SINGLE_TASK, info.launchMode)
    }
    @Test fun islandLyricsDoNotDependOnExternalProtocol() {
        val off = LyricPushPreferences(protocol = LyricPushProtocol.NONE, colorOs = false)
        assertFalse(off.needsLyrics)
        assertTrue(off.copy(xiaomiIsland = true).needsLyrics)
        assertTrue(off.copy(colorOsLockscreen = true).needsLyrics)
    }
    @Test fun metadataIdentifiersStayDistinct() {
        val fixture = MusicTrack("hash", "Fixture", "Artist", Platform.KUGOU,
            extra = """{"audioId":"77","albumAudioId":"1234","mvHash":"abc"}""")
        assertEquals("1234", fixture.kugouAudioId)
        assertTrue(fixture.hasKugouMvHint)
        assertEquals("", fixture.copy(extra = """{"audioId":"77"}""").kugouAudioId)
        assertEquals("", fixture.copy(platform = Platform.QQ).kugouAudioId)
        assertEquals(2, songExtraRows(JSONArray("""[[{"id":1}],{"id":2}]""")).size)
    }
}
