package com.apple.android.music

import org.junit.Assert.*
import org.junit.Test

class PlaylistLinksTest {
    @Test fun exactReportedShareLink() {
        val c = PlaylistLinks.parse("QQ音乐 - https://y.qq.com/n/ryqq_v2/playlist/8956954060?ADTAG=h5_share_playlist&redirecttag=mn.redirect.custom&mnst=1.33", Platform.NETEASE)
        assertNotNull(c)
        assertEquals("8956954060", c!!.id)
        assertEquals(Platform.QQ, c.platform)
    }
    @Test fun legacyAndUnsafeLinks() {
        assertEquals("123", PlaylistLinks.parse("https://y.qq.com/n/yqq/playsquare/123.html", Platform.QQ)?.id)
        assertEquals("456", PlaylistLinks.parse("https://i.y.qq.com/share?id=456", Platform.NETEASE)?.id)
        assertNull(PlaylistLinks.parse("https://y.qq.com.evil.test/playlist/123", Platform.QQ))
        assertNull(PlaylistLinks.parse("https://u@y.qq.com/playlist/123", Platform.QQ))
        assertNull(PlaylistLinks.parse("0", Platform.QQ))
    }

    private fun androidShare(version: String, id: String): String =
        "https://i2.y.qq.com/n3/other/pages/details/playlist.html?" +
            "platform=11&appshare=android_qq&appversion=$version&hosteuin=sample&id=$id&ADTAG=wxfshare"

    @Test fun reportedAndroidSharesParseWithoutRedirect() {
        // Account-specific hosteuin is replaced with a sample before committing tests.
        listOf("21000008" to "8165011414", "20090808" to "8956954060").forEach { (version, id) ->
            val link = androidShare(version, id)
            val collection = PlaylistLinks.parse(link, Platform.NETEASE)
            assertEquals(id, collection?.id)
            assertEquals(Platform.QQ, collection?.platform)
            assertEquals(CollectionKind.PLAYLIST, collection?.kind)
            assertEquals("https://y.qq.com/n/ryqq/playlist/$id", collection?.officialUrl)
        }
    }

    @Test fun reportedLinksResolveLocally() = kotlinx.coroutines.runBlocking {
        val first = PlaylistLinks.resolve(androidShare("21000008", "8165011414"), Platform.QQ)
        val second = PlaylistLinks.resolve(androidShare("20090808", "8956954060"), Platform.NETEASE)
        assertEquals("8165011414", first?.id)
        assertEquals("8956954060", second?.id)
        assertEquals(Platform.QQ, second?.platform)
    }

    @Test fun pastedShareCaptionsAndEscapedSeparators() {
        val link = androidShare("21000008", "8165011414")
        val escaped = link.replace("&", "\\&")
        val truncated = link.substringBefore("&id=")
        listOf(
            "QQ音乐分享：“$link”",
            "【$link】",
            link.replace("&", "&amp;"),
            escaped,
            "[$truncated]($escaped)",
            "[$truncated]($escaped)[**&id=8165011414**]($escaped)"
        ).forEach { pasted ->
            assertEquals("8165011414", PlaylistLinks.parse(pasted, Platform.QQ)?.id)
        }
    }

    @Test fun keepExactTrustedHostsAndCompleteId() {
        val link = androidShare("21000008", "8165011414")
        listOf(
            link.replace("i2.y.qq.com", "i2.y.qq.com.evil.test"),
            link.replace("i2.y.qq.com", "evil.test"),
            link.replace("i2.y.qq.com", "user@i2.y.qq.com"),
            link.replace("i2.y.qq.com", "i2.y.qq.com:444"),
            link.replace("https://", "http://"),
            androidShare("21000008", "8165011414abc"),
            androidShare("21000008", "0"),
            androidShare("21000008", "9007199254740992"),
            "https://y.qq.com/n/ryqq/playlist/123abc"
        ).forEach { unsafe ->
            assertNull(unsafe, PlaylistLinks.parse(unsafe, Platform.QQ))
        }
        assertEquals("8165011414", PlaylistLinks.parse("8165011414", Platform.QQ)?.id)
    }

    @Test fun existingProviderLinksRemainCompatible() {
        assertEquals(Platform.NETEASE, PlaylistLinks.parse(
            "https://music.163.com/#/playlist?id=123", Platform.QQ)?.platform)
        assertEquals(Platform.KUGOU, PlaylistLinks.parse(
            "https://www.kugou.com/yy/special/single/123.html", Platform.QQ)?.platform)
        assertEquals(Platform.KUWO, PlaylistLinks.parse(
            "https://www.kuwo.cn/playlist_detail/123", Platform.QQ)?.platform)
        assertEquals(Platform.MIGU, PlaylistLinks.parse(
            "https://music.migu.cn/v3/music/playlist/123", Platform.QQ)?.platform)
    }

    @Test fun providerRootAndAnySubdomainAreRecognized() {
        data class Example(val domain: String, val path: String, val platform: Platform, val id: String)
        val examples = listOf(
            Example("y.qq.com", "/n/ryqq/playlist/8165011414", Platform.QQ, "8165011414"),
            Example("music.163.com", "/#/playlist?id=123", Platform.NETEASE, "123"),
            Example("kugou.com", "/yy/special/single/123.html", Platform.KUGOU, "123"),
            Example("kuwo.cn", "/playlist_detail/123", Platform.KUWO, "123"),
            Example("migu.cn", "/v3/music/playlist/123", Platform.MIGU, "123"),
        )
        for (example in examples) {
            for (prefix in listOf("", "www.", "future-share.", "a.b.c.")) {
                val url = "https://$prefix${example.domain}${example.path}"
                val parsed = PlaylistLinks.parse(url, Platform.QQ)
                assertEquals(url, example.platform, parsed?.platform)
                assertEquals(url, example.id, parsed?.id)
                assertNotNull(PlaylistLinks.trustedUri(url))
            }
            for (host in listOf("fake-${example.domain}", "${example.domain}.evil.test",
                "${example.domain}evil.test")) {
                val url = "https://$host${example.path}"
                assertNull(url, PlaylistLinks.parse(url, Platform.QQ))
                assertNull(url, PlaylistLinks.trustedUri(url))
            }
        }
    }

    @Test fun lxMiguSharePathAndRedirectPolicy() {
        val url = "https://h5.nf.migu.cn/app/v4/p/share/playlist/index.html?id=184187437&channel=0146921"
        val parsed = PlaylistLinks.parse(url, Platform.QQ)
        assertEquals("184187437", parsed?.id)
        assertEquals(Platform.MIGU, parsed?.platform)
        assertNotNull(PlaylistLinks.trustedUri("https://c.migu.cn/00bTY6"))
        assertNotNull(PlaylistLinks.trustedUri("https://url.cn/example"))
        assertNotNull(PlaylistLinks.trustedUri("https://163cn.tv/example"))
        assertNull(PlaylistLinks.parse("https://url.cn/playlist/123?id=123", Platform.QQ))
        assertNull(PlaylistLinks.parse("https://163cn.tv/playlist/123?id=123", Platform.NETEASE))
        assertNull(PlaylistLinks.parse("https://h5.nf.migu.cn/song/index.html?id=123", Platform.MIGU))
        assertNull(PlaylistLinks.trustedUri("https://url.cn.evil.test/example"))
        assertNull(PlaylistLinks.trustedUri("https://evil.test/?next=https://i2.y.qq.com/playlist/123"))
        assertNull(PlaylistLinks.trustedUri("https://a.y.qq.com:444/playlist/123"))
        assertNull(PlaylistLinks.trustedUri("https://y.qq.com@evil.test/playlist/123"))
        assertNull(PlaylistLinks.trustedUri("http://i2.y.qq.com/playlist/123"))
    }

    @Test fun newSubdomainDirectIdDoesNotRequireSharePageNetwork() = kotlinx.coroutines.runBlocking {
        val url = "https://future.a.y.qq.com/n3/other/pages/details/playlist.html?id=8956954060"
        assertEquals("8956954060", PlaylistLinks.resolve(url, Platform.NETEASE)?.id)
    }
    @Test fun exactKugouGcidShareAndMixedIds() = kotlinx.coroutines.runBlocking {
        val url = "https://m.kugou.com/songlist/gcid_3zm51j3qz1z08c/?src_cid=3zm51j3qz1z08c&uid=1163050656&chl=message&iszlist=1"
        val c = PlaylistLinks.resolve(url, Platform.NETEASE)
        assertEquals(Platform.KUGOU, c?.platform)
        assertEquals("kg-gcid-3zm51j3qz1z08c", c?.id)
        assertEquals("https://m.kugou.com/songlist/gcid_3zm51j3qz1z08c/", c?.officialUrl)
        val mixed = PlaylistLinks.parse("https://m3ws.kugou.com/zlist.html?global_collection_id=abc&chain=def", Platform.QQ)
        assertEquals("kg-mix-abc.def", mixed?.id)
        assertEquals("https://m3ws.kugou.com/share/index.php?global_collection_id=abc&chain=def", mixed?.officialUrl)
        assertNull(PlaylistLinks.parse("https://m.kugou.com.evil.test/songlist/gcid_abc/", Platform.QQ))
        assertNull(PlaylistLinks.parse("https://music.163.com/song?id=123", Platform.NETEASE))
    }
}
