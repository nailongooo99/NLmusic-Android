#!/usr/bin/env sh
# Compile the ACTUAL provider adapters and MusicApi with Kotlin/JVM-only Android
# API/JSON/domain stubs. This catches Kotlin syntax/type errors but not HTTP/SDK behavior.
set -eu
ROOT=$(CDPATH= cd -- "$(dirname -- "$0")/.." && pwd)
TMP=$(mktemp -d)
trap 'rm -rf "$TMP"' EXIT
mkdir -p "$TMP/android/net" "$TMP/org/json" "$TMP/com/apple/android/music"
cat > "$TMP/android/net/Uri.kt" <<'KOTLIN'
package android.net
class Uri
KOTLIN
cat > "$TMP/org/json/JSONObject.kt" <<'KOTLIN'
package org.json
/** Minimal in-memory JSON model so the real QQ decoder can be tested offline. */
class JSONObject() {
    constructor(json: String): this()
    private val values = mutableMapOf<String, Any?>()
    fun put(key: String, value: Any?): JSONObject { values[key] = value; return this }
    fun optJSONObject(key: String): JSONObject? = values[key] as? JSONObject
    fun optJSONArray(key: String): JSONArray? = values[key] as? JSONArray
    fun opt(key: String): Any? = values[key]
    fun keys(): MutableIterator<String> = values.keys.iterator()
    fun optString(key: String, fallback: String = ""): String = values[key]?.toString() ?: fallback
    fun optLong(key: String, fallback: Long = 0L): Long = values[key]?.toString()?.toLongOrNull() ?: fallback
    fun optInt(key: String, fallback: Int = 0): Int = values[key]?.toString()?.toIntOrNull() ?: fallback
    fun has(key: String): Boolean = values.containsKey(key)
    fun length(): Int = values.size
}
class JSONArray() {
    constructor(json: String): this()
    private val values = mutableListOf<Any?>()
    fun put(value: Any?): JSONArray { values.add(value); return this }
    fun length(): Int = values.size
    fun optJSONObject(index: Int): JSONObject? = values.getOrNull(index) as? JSONObject
    fun optJSONArray(index: Int): JSONArray? = values.getOrNull(index) as? JSONArray
    fun opt(index: Int): Any? = values.getOrNull(index)
    fun optString(index: Int): String = values.getOrNull(index)?.toString() ?: ""
}

KOTLIN
cat > "$TMP/com/apple/android/music/Smoke.kt" <<'KOTLIN'
package com.apple.android.music
import kotlinx.coroutines.runBlocking
import org.json.JSONObject

enum class Platform(val key: String, val title: String) {
    QQ("tx", "QQ音乐"), NETEASE("wy", "网易云音乐"),
    KUGOU("kg", "酷狗音乐"), KUWO("kw", "酷我音乐"), MIGU("mg", "咪咕音乐")
}
enum class SortType(val label: String) {
    RECOMMEND("推荐"), HOT("最热"), NEW("最新"), COLLECT("热藏"), RISE("飙升")
}
fun Platform.availableSorts(): List<SortType> = when (this) {
    Platform.QQ -> listOf(SortType.RECOMMEND, SortType.HOT, SortType.NEW)
    Platform.NETEASE -> listOf(SortType.HOT, SortType.NEW)
    Platform.KUGOU -> SortType.entries
    Platform.KUWO -> listOf(SortType.HOT, SortType.NEW)
    Platform.MIGU -> listOf(SortType.RECOMMEND)
}
enum class CollectionKind { BOARD, PLAYLIST }
data class MusicCollection(val id: String, val name: String, val platform: Platform,
    val kind: CollectionKind, val cover: String = "", val subtitle: String = "")
data class MusicTrack(val id: String, val title: String, val artist: String,
    val platform: Platform, val cover: String = "", val playableUri: String = "",
    val duration: Long = 0, val extra: String = "")
object SafeNet { fun validHttps(url: String): Boolean = url.startsWith("https://") }
// Standalone JVM harness has no Android Looper; the real gate is tested by
// source integration checks. No network is executed by these parser cases.
object InteractionNetworkGate {
    fun awaitIdleOnWorker() { }
    fun readLimited(input: java.io.InputStream, max: Int): ByteArray = input.readNBytes(max + 1)
}

object MusicSignatures {
    fun txSign(value: String): String = ""
    fun neteaseEapi(path: String, params: JSONObject): String = ""
    fun neteaseLinuxapi(id: String, count: Int = 1000): String = ""
    fun neteaseWeapi(params: JSONObject): String = ""
    fun miguSignature(query: String, now: String): Pair<String, String> = "id" to "signature"
    fun kuwoParam(json: JSONObject): String = ""
    fun kuwoDecode(encoded: String): JSONObject = JSONObject()
}
fun main() = runBlocking {
    check(MusicApi.artworkUrl("//test.example/a.jpg") == "https://test.example/a.jpg")
    check(MusicApi.artworkUrl("http://example.org/{size}.jpg") == "https://example.org/240.jpg")
    check(MusicApi.baselineCharts(Platform.NETEASE).size >= 5)
    check(MusicApi.playlists(Platform.NETEASE, SortType.RECOMMEND).items.isEmpty())
    check(MusicApi.search(Platform.QQ, "").items.isEmpty())
    check(MusicApi.searchPlaylists(Platform.QQ, "").items.isEmpty())
    val song = JSONObject().put("mid", "003QQPlaylistMid").put("title", "QQ试听曲目")
        .put("interval", 220).put("file", JSONObject().put("size_128mp3", 1000))
        .put("album", JSONObject().put("mid", "000QQAlbum"))
        .put("singer", org.json.JSONArray().put(JSONObject().put("name", "歌手")))
    val payload = JSONObject().put("code", 0)
        .put("req_1", JSONObject().put("code", 0)
            .put("data", JSONObject().put("songlist", org.json.JSONArray().put(song))))
    val tracks = MusicCatalogAdapters.qqPlaylistSongs(payload, "req_1")
    check(tracks?.singleOrNull()?.id == "003QQPlaylistMid") { "QQ playlist did not decode" }
    check(tracks?.singleOrNull()?.artist == "歌手") { "QQ singer was not mapped" }
    val badCode = JSONObject().put("code", 0)
        .put("req_1", JSONObject().put("code", 2000)
            .put("data", JSONObject().put("songlist", org.json.JSONArray().put(song))))
    check(MusicCatalogAdapters.qqPlaylistSongs(badCode, "req_1") == null)
    check(MusicCatalogAdapters.qqPlaylistSongs(JSONObject().put("code", 0), "req_1") == null)
    val empty = JSONObject().put("code", 0)
        .put("req_1", JSONObject().put("code", 0)
            .put("data", JSONObject().put("songlist", org.json.JSONArray())))
    check(MusicCatalogAdapters.qqPlaylistSongs(empty, "req_1")?.isEmpty() == true)
    val reportedButMissing = JSONObject().put("code", 0)
        .put("req_1", JSONObject().put("code", 0)
            .put("data", JSONObject().put("total_song_num", 16)
                .put("songlist", org.json.JSONArray())))
    check(MusicCatalogAdapters.qqPlaylistSongs(reportedButMissing, "req_1") == null)
    check(MusicCatalogAdapters.qqPlaylistSongs(reportedButMissing, "req_1", 100)?.isEmpty() == true)
    val legacy = JSONObject().put("code", 0).put("subcode", 0)
        .put("cdlist", org.json.JSONArray().put(JSONObject()
            .put("songlist", org.json.JSONArray().put(song))))
    check(MusicCatalogAdapters.qqPlaylistSongs(legacy, "cdlist")?.singleOrNull()?.id == "003QQPlaylistMid")
    check(MusicCatalogAdapters.qqPlaylistSongs(legacy.put("subcode", 10), "cdlist") == null)
    val invalidTracks = JSONObject().put("code", 0)
        .put("req_1", JSONObject().put("code", 0)
            .put("data", JSONObject().put("songlist", org.json.JSONArray().put(JSONObject().put("title", "无效曲目")))))
    check(MusicCatalogAdapters.qqPlaylistSongs(invalidTracks, "req_1") == null)
    println("PASS Kotlin JVM compilation + QQ modern/legacy response decoding and failure guards")
}
KOTLIN
KOTLIN_LIB=$(dirname "$(command -v kotlinc)")/../lib/kotlinx-coroutines-core-jvm.jar
if [ ! -f "$KOTLIN_LIB" ]; then
    KOTLIN_LIB=/root/.sdkman/candidates/kotlin/current/lib/kotlinx-coroutines-core-jvm.jar
fi
kotlinc "$ROOT/app/src/main/java/com/apple/android/music/MusicApi.kt" \
    "$ROOT/app/src/main/java/com/apple/android/music/MusicCatalogAdapters.kt" \
    "$TMP/android/net/Uri.kt" "$TMP/org/json/JSONObject.kt" \
    "$TMP/com/apple/android/music/Smoke.kt" \
    -cp "$KOTLIN_LIB" -include-runtime -d "$TMP/adapter-test.jar" -nowarn
java -cp "$TMP/adapter-test.jar:$KOTLIN_LIB" com.apple.android.music.SmokeKt
