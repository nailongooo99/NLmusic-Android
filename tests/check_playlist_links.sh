#!/usr/bin/env sh
# Compile the actual production PlaylistLinks.kt against domain-model stubs.
# Requires Kotlin compiler; does not require Android SDK or network.
set -eu
PROJECT_DIR=$(CDPATH= cd -- "$(dirname -- "$0")/.." && pwd)
TMP_DIR=$(mktemp -d)
trap 'rm -rf "$TMP_DIR"' EXIT
cat > "$TMP_DIR/Smoke.kt" <<'KOTLIN'
package com.apple.android.music

object SafeNet { fun requirePublicHost(value: String) { error("Network should not be used by direct-link tests") } }
object InteractionNetworkGate {
    fun awaitIdleOnWorker() { }
    fun readLimited(input: java.io.InputStream, max: Int): ByteArray = input.readNBytes(max + 1)
}
enum class Platform(val title: String) {
    QQ("QQ音乐"), NETEASE("网易云音乐"), KUGOU("酷狗音乐"), KUWO("酷我音乐"), MIGU("咪咕音乐"), QISHUI("汽水音乐")
}
enum class CollectionKind { BOARD, PLAYLIST }
data class MusicCollection(val id: String, val name: String, val platform: Platform,
    val kind: CollectionKind, val cover: String = "", val subtitle: String = "")

private fun expect(platform: Platform, uri: String, id: String) {
    val parsed = PlaylistLinks.parse(uri, Platform.QQ)
    check(parsed?.id == id && parsed.platform == platform && parsed.kind == CollectionKind.PLAYLIST) {
        "Could not parse $uri: $parsed"
    }
}
fun main() {
    expect(Platform.QQ, "123456", "123456")
    expect(Platform.NETEASE, "lxmusic://songlist/play/wy/123456", "123456")
    expect(Platform.QQ, "tx__123456", "123456")
    expect(Platform.KUWO, "kw__digest-5__123", "digest-5__123")
    expect(Platform.NETEASE, "lxmusic://songlist/play/wy/https%3A%2F%2Fmusic.163.com%2Fplaylist%3Fid%3D123456/1", "123456")
    check(PlaylistLinks.parse("lxmusic://songlist/play/wy/https%3A%2F%2Fy.qq.com%2Fplaylist%2F123", Platform.QQ) == null)
    check(PlaylistLinks.parse("lxmusic://music/play/wy/123", Platform.QQ) == null)
    expect(Platform.QQ, "https://y.qq.com/n/ryqq/playlist/555555", "555555")
    expect(Platform.QQ,
        "https://y.qq.com/n/ryqq_v2/playlist/8956954060?ADTAG=h5_share_playlist&redirecttag=mn.redirect.custom&mnst=4.70",
        "8956954060")
    expect(Platform.QQ, "分享QQ歌单：https://y.qq.com/n/ryqq_v2/playlist/8956954060?ADTAG=weixin。", "8956954060")
    expect(Platform.QQ, "https://i.y.qq.com/n2/m/share/details/taoge.html?platform=11&id=7217720898&ADTAG=qfshare",
        "7217720898")
    expect(Platform.QQ, "https://y.qq.com/n/yqq/playlist/7217720898.html", "7217720898")
    expect(Platform.NETEASE, "https://music.163.com/#/playlist?id=77777&userid=222", "77777")
    expect(Platform.NETEASE, "https://music.163.com/playlist?id=99234", "99234")
    expect(Platform.KUGOU, "https://www.kugou.com/yy/special/single/1067062.html", "1067062")
    expect(Platform.KUWO, "https://www.kuwo.cn/playlist_detail/55555", "55555")
    expect(Platform.MIGU, "https://music.migu.cn/v3/music/playlist/123456", "123456")
    expect(Platform.KUGOU, "https://m.kugou.com/songlist/gcid_3zm51j3qz1z08c/?src_cid=3zm51j3qz1z08c&uid=1163050656&chl=message&iszlist=1", "kg-gcid-3zm51j3qz1z08c")
    expect(Platform.KUGOU, "https://m.kugou.com/songlist/3zm51j3qz1z08c/?src_cid=3zm51j3qz1z08c", "kg-gcid-3zm51j3qz1z08c")
    expect(Platform.KUGOU, "https://m3ws.kugou.com/zlist.html?global_collection_id=global_123&chain=abcd", "kg-mix-global_123.abcd")
    expect(Platform.KUGOU, "https://m.kugou.com/share/?global_collection_id=global_123", "kg-global-global_123")
    expect(Platform.KUGOU, "https://m.kugou.com/share/abcdef.html", "kg-chain-abcdef")
    expect(Platform.KUWO, "https://h5app.kuwo.cn/m/bodian/collection.html?uid=0&playlistId=444&source=5", "kw-bd-5-444")
    expect(Platform.MIGU, "https://h5.nf.migu.cn/app/v4/p/share/playlist/index.html?id=184187437&channel=0146921", "184187437")
    expect(Platform.MIGU, "https://music.migu.cn/v5/#/playlist?playlistId=221573417", "221573417")
    expect(Platform.NETEASE, "https://music.163.com/playlist/123/456/share", "123")
    expect(Platform.QQ, "https://i2.y.qq.com/n3/other/pages/details/playlist.html?platform=11&appshare=android_qq&hosteuin=sample&id=8165011414", "8165011414")
    expect(Platform.QQ, "https://y.qq.com/n/ryqq/playlist/555555?ADTAG=share".let { "QQ音乐分享：【$it】" }, "555555")
    expect(Platform.QQ, "https://i.y.qq.com/share?id=%31%32%33&amp;platform=11", "123")
    check(PlaylistLinks.parse("gcid_3zm51j3qz1z08c", Platform.KUGOU)?.id == "kg-gcid-3zm51j3qz1z08c")
    check(PlaylistLinks.parse("id_1067062", Platform.KUGOU)?.id == "1067062")
    check(PlaylistLinks.parse("digest-5__123", Platform.KUWO)?.id == "digest-5__123")
    check(PlaylistLinks.parse("digest-8__456", Platform.KUWO)?.id == "digest-8__456")
    check(PlaylistLinks.parse("12345", Platform.KUGOU)?.id == "kg-code-12345")
    check(PlaylistLinks.mixedParts("kg-mix-global_123.abcd") == ("global_123" to "abcd"))
    kotlinx.coroutines.runBlocking {
        val exact = "https://m.kugou.com/songlist/gcid_3zm51j3qz1z08c/?src_cid=3zm51j3qz1z08c&uid=1163050656&chl=message&iszlist=1"
        check(PlaylistLinks.resolve(exact, Platform.NETEASE)?.id == "kg-gcid-3zm51j3qz1z08c")
    }
    val bad = listOf("", "http://music.163.com/playlist?id=123", "https://music.163.com.evil.tld/#/playlist?id=1",
        "https://evil.tld/playlist/123", "javascript:alert(1)", "https://y.qq.com/album/123",
        "999999999999999999999", "https://www.kuwo.cn/playlist_detail/999999999999999999999999",
        "https://y.qq.com/n/ryqq_v2/playlist/99999999999999999999",
        "https://y.qq.com/n/ryqq_v2/playlist/9007199254740992", "0",
        "https://music.163.com/song?id=123", "https://y.qq.com/n/ryqq/songDetail/123?id=123",
        "https://music.163.com/playlist?id=123abc", "https://www.kuwo.cn/playlist_detail/123abc",
        "https://m.kugou.com/songlist/gcid_123.evil/", "https://m.kugou.com.evil.test/songlist/gcid_123/",
        "https://user@m.kugou.com/songlist/gcid_123/", "https://m.kugou.com:444/songlist/gcid_123/",
        "https://c.migu.cn/00bTY6?id=123", "https://h5.nf.migu.cn/song/index.html?id=123",
        "https://y.qq.com/share?next=https%3A%2F%2Fy.qq.com%2Fplaylist%3Fid%3D123",
        "https://url.cn/playlist/123?id=123", "https://163cn.tv/playlist/123?id=123")
    bad.forEach { check(PlaylistLinks.parse(it, Platform.QQ) == null) { "Unsafe URL accepted: $it" } }
    println("PASS standalone Kotlin playlist-link parsing: all providers, QQ ryqq_v2 and malicious inputs")
}
KOTLIN
cat > "$TMP_DIR/JSONObject.kt" <<'KOTLIN'
package org.json
// This isolated smoke suite tests path/ID formats only; real JSON is covered in Android tests.
class JSONObject(raw: String) { fun opt(key: String): Any? = error("Android JSON unavailable in this JVM stub") }
KOTLIN
KOTLIN_LIB=$(dirname "$(command -v kotlinc)")/../lib/kotlinx-coroutines-core-jvm.jar
kotlinc "$PROJECT_DIR/app/src/main/java/com/apple/android/music/PlaylistLinks.kt" "$TMP_DIR/Smoke.kt" "$TMP_DIR/JSONObject.kt" -cp "$KOTLIN_LIB" -include-runtime -d "$TMP_DIR/smoke.jar" -nowarn
java -cp "$TMP_DIR/smoke.jar:$KOTLIN_LIB" com.apple.android.music.SmokeKt
