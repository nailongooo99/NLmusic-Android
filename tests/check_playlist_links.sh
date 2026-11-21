#!/usr/bin/env sh
# Compile the actual production PlaylistLinks.kt against domain-model stubs.
# Requires Kotlin compiler; does not require Android SDK or network.
set -eu
PROJECT_DIR=$(CDPATH= cd -- "$(dirname -- "$0")/.." && pwd)
TMP_DIR=$(mktemp -d)
trap 'rm -rf "$TMP_DIR"' EXIT
cat > "$TMP_DIR/Smoke.kt" <<'KOTLIN'
package com.apple.android.music

enum class Platform(val title: String) {
    QQ("QQ音乐"), NETEASE("网易云音乐"), KUGOU("酷狗音乐"), KUWO("酷我音乐"), MIGU("咪咕音乐")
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
    val bad = listOf("", "http://music.163.com/playlist?id=123", "https://music.163.com.evil.tld/#/playlist?id=1",
        "https://evil.tld/playlist/123", "javascript:alert(1)", "https://y.qq.com/album/123",
        "999999999999999999999", "https://www.kuwo.cn/playlist_detail/999999999999999999999999",
        "https://y.qq.com/n/ryqq_v2/playlist/99999999999999999999",
        "https://y.qq.com/n/ryqq_v2/playlist/9007199254740992", "0")
    bad.forEach { check(PlaylistLinks.parse(it, Platform.QQ) == null) { "Unsafe URL accepted: $it" } }
    println("PASS standalone Kotlin playlist-link parsing: all providers, QQ ryqq_v2 and malicious inputs")
}
KOTLIN
kotlinc "$PROJECT_DIR/app/src/main/java/com/apple/android/music/PlaylistLinks.kt" "$TMP_DIR/Smoke.kt" -include-runtime -d "$TMP_DIR/smoke.jar"
java -jar "$TMP_DIR/smoke.jar"
