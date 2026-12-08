#!/usr/bin/env sh
# Compile the ACTUAL provider adapters and MusicApi with Kotlin/JVM-only Android
# API/JSON/domain stubs. This catches Kotlin syntax/type errors but not HTTP/SDK behavior.
set -eu
ROOT=$(CDPATH= cd -- "$(dirname -- "$0")/.." && pwd)
TMP=$(mktemp -d)
trap 'rm -rf "$TMP"' EXIT
mkdir -p "$TMP/android/net" "$TMP/android/content" "$TMP/org/json" "$TMP/com/apple/android/music"
cat > "$TMP/android/net/Uri.kt" <<'KOTLIN'
package android.net
class Uri
KOTLIN
cat > "$TMP/android/content/Context.kt" <<'KOTLIN'
package android.content
class Context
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
    fun getJSONArray(key: String): JSONArray = optJSONArray(key)!!
    fun getString(key: String): String = optString(key)
    fun getLong(key: String): Long = optLong(key)
    fun getInt(key: String): Int = optInt(key)
    fun optBoolean(key: String): Boolean = values[key] == true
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
    constructor(items: Collection<*>): this() { items.forEach { put(it) } }
    private val values = mutableListOf<Any?>()
    fun put(value: Any?): JSONArray { values.add(value); return this }
    fun length(): Int = values.size
    fun getJSONObject(index: Int): JSONObject = optJSONObject(index)!!
    fun optJSONObject(index: Int): JSONObject? = values.getOrNull(index) as? JSONObject
    fun optJSONArray(index: Int): JSONArray? = values.getOrNull(index) as? JSONArray
    fun opt(index: Int): Any? = values.getOrNull(index)
    fun optString(index: Int): String = values.getOrNull(index)?.toString() ?: ""
}

KOTLIN
cat > "$TMP/com/apple/android/music/Smoke.kt" <<'KOTLIN'
package com.apple.android.music
import android.content.Context
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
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
    val kind: CollectionKind, val cover: String = "", val subtitle: String = "") {
    val isLocalPlaylist: Boolean get() = false
}
data class MusicTrack(val id: String, val title: String, val artist: String,
    val platform: Platform, val cover: String = "", val playableUri: String = "",
    val duration: Long = 0, val extra: String = "") {
    fun toJson(): JSONObject = JSONObject()
    companion object { fun fromJson(value: JSONObject): MusicTrack = error("Disk cache is not exercised") }
}
object MusicRuntime {
    val appContext: Context? = null
    fun user(context: Context): OfflineUser = error("Local library is not exercised")
}
class OfflineUser { fun localSongs(collection: MusicCollection): List<MusicTrack> = emptyList() }
object MusicResourceCache {
    fun read(context: Any, type: String, key: String): ByteArray? = null
    fun invalidateCatalog(context: Any, prefix: String, keepPage: Int? = null) { }
    fun write(context: Any, type: String, key: String, value: ByteArray, label: String) = false
}
object ArtworkCache { fun warm(urls: Sequence<String>, priority: Boolean = false) = Unit }
object BackupCodec { fun collectionsJson(collections: List<MusicCollection>) = JSONArray() }
object SafeNet {
    fun validHttps(url: String): Boolean = url.startsWith("https://")
    fun requirePublicHost(url: String) { error("Offline response tests do not use the network") }
}
// Standalone JVM harness has no Android Looper; the real gate is tested by
// source integration checks. No network is executed by these parser cases.
object InteractionNetworkGate {
    fun awaitIdleOnWorker() { }
    fun readLimited(input: java.io.InputStream, max: Int): ByteArray = input.readNBytes(max + 1)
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
    val validGcid = JSONObject().put("error_code", 0).put("data", JSONObject().put("list", org.json.JSONArray().put(JSONObject().put("global_collection_id", "global_123"))))
    check(MusicCatalogAdapters.kgDecodedGlobalId(validGcid) == "global_123")
    check(MusicCatalogAdapters.kgDecodedGlobalId(JSONObject().put("list", validGcid.optJSONObject("data")!!.optJSONArray("list")).put("info", JSONObject())) == "global_123")
    check(MusicCatalogAdapters.kgDecodedGlobalId(JSONObject().put("errcode", 0).put("info", validGcid.optJSONObject("data"))) == "global_123")
    check(MusicCatalogAdapters.kgDecodedGlobalId(validGcid.put("error_code", 1)) == null)
    check(MusicCatalogAdapters.kgDecodedGlobalId(JSONObject().put("err_code", 0)) == null)
    check(MusicCatalogAdapters.kgDecodedGlobalId(JSONObject().put("error_code", 0).put("data", JSONObject().put("list", org.json.JSONArray().put(JSONObject().put("global_collection_id", "https://bad"))))) == null)
    val body = """{"ret_info":1,"data":[{"id":"gcid_3zm51j3qz1z08c","id_type":2}]}"""
    check(MusicSignatures.kugouSignature("dfid=-&appid=1005&mid=0&clientver=20109&clienttime=640612895&uuid=-", body = body) == "edbcedc094143e9d92343bd70a5390c7")
    println("PASS actual Kotlin adapters/signatures + QQ response guards + Kugou GCID data/info/error envelopes and signed POST vector")
}
KOTLIN
KOTLIN_LIB=$(dirname "$(command -v kotlinc)")/../lib/kotlinx-coroutines-core-jvm.jar
if [ ! -f "$KOTLIN_LIB" ]; then
    KOTLIN_LIB=/root/.sdkman/candidates/kotlin/current/lib/kotlinx-coroutines-core-jvm.jar
fi
kotlinc "$ROOT/app/src/main/java/com/apple/android/music/MusicApi.kt" \
    "$ROOT/app/src/main/java/com/apple/android/music/MusicCatalogAdapters.kt" \
    "$ROOT/app/src/main/java/com/apple/android/music/MusicSignatures.kt" \
    "$ROOT/app/src/main/java/com/apple/android/music/PlaylistLinks.kt" \
    "$TMP/android/net/Uri.kt" "$TMP/android/content/Context.kt" "$TMP/org/json/JSONObject.kt" \
    "$TMP/com/apple/android/music/Smoke.kt" \
    -cp "$KOTLIN_LIB" -include-runtime -d "$TMP/adapter-test.jar" -nowarn
java -cp "$TMP/adapter-test.jar:$KOTLIN_LIB" com.apple.android.music.SmokeKt
