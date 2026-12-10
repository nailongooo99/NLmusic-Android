package com.apple.android.music

import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import java.net.URLEncoder

@RunWith(AndroidJUnit4::class)
class NLmusicPlaylistCompatibilityTest {
    private fun encode(value: String) = URLEncoder.encode(value, "UTF-8")
    private fun verify(raw: String, platform: Platform, id: String) {
        val parsed = PlaylistLinks.parse(raw, Platform.QISHUI)
        assertEquals(platform, parsed?.platform)
        assertEquals(id, parsed?.id)
    }

    @Test fun lxPathAndQueueFormats() {
        verify("lxmusic://songlist/play/wy/123", Platform.NETEASE, "123")
        verify("tx__456", Platform.QQ, "456")
        verify("kw__digest-5__789", Platform.KUWO, "digest-5__789")
        verify("洛雪分享 lxmusic://songlist/play/wy/" +
            encode("https://music.163.com/playlist?id=123") + "/1", Platform.NETEASE, "123")
    }

    @Test fun lxJsonFormatsAndSecurityGuards() {
        verify("lxmusic://songlist/play?data=" + encode("""{"source":"mg","id":123}"""), Platform.MIGU, "123")
        verify("lxmusic://songlist/play?data=" + encode("""{"source":"wy","url":"https://music.163.com/playlist?id=123"}"""),
            Platform.NETEASE, "123")
        val bad = listOf("lxmusic://music/play/wy/123", "lxmusic://songlist/play/unknown/123",
            "lxmusic://songlist/play/wy/" + encode("https://y.qq.com/playlist/123"),
            "lxmusic://songlist/play/wy/" + encode("https://music.163.com.evil.test/playlist?id=123"),
            "lxmusic://songlist/play?data=" + encode("""{"source":"wy","id":true}"""),
            "wy__tx__123", "lxmusic://songlist/play/wy/0")
        bad.forEach { assertNull(it, PlaylistLinks.parse(it, Platform.QQ)) }
    }
}
