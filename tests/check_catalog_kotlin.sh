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
class JSONObject() {
    constructor(json: String): this()
    fun put(key: String, value: Any?): JSONObject = this
    fun optJSONObject(key: String): JSONObject? = null
    fun optJSONArray(key: String): JSONArray? = null
    fun opt(key: String): Any? = null
    fun keys(): MutableIterator<String> = mutableListOf<String>().iterator()
    fun optString(key: String, fallback: String = ""): String = fallback
    fun optLong(key: String, fallback: Long = 0L): Long = fallback
    fun optInt(key: String, fallback: Int = 0): Int = fallback
    fun has(key: String): Boolean = false
    fun length(): Int = 0
}
class JSONArray() {
    constructor(json: String): this()
    fun put(value: Any?): JSONArray = this
    fun length(): Int = 0
    fun optJSONObject(index: Int): JSONObject? = null
    fun optJSONArray(index: Int): JSONArray? = null
    fun opt(index: Int): Any? = null
    fun optString(index: Int): String = ""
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
    println("PASS Kotlin JVM compilation: MusicApi + MusicCatalogAdapters; offline URL and filter checks")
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
