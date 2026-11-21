#!/usr/bin/env sh
# Compile production navigation order with model stubs, with no Android SDK required.
set -eu
ROOT=$(CDPATH= cd -- "$(dirname -- "$0")/.." && pwd)
TMP=$(mktemp -d)
trap 'rm -rf "$TMP"' EXIT
cat > "$TMP/RoutesTest.kt" <<'KOTLIN'
package com.apple.android.music

enum class Platform(val key: String) { QQ("tx"), NETEASE("wy") }
enum class CollectionKind { BOARD, PLAYLIST }
data class MusicCollection(val id: String, val name: String, val platform: Platform,
    val kind: CollectionKind)

fun main() {
    val tabs = listOf("home", "playlists", "mine", "settings")
        .map { musicDestination(it, null, null) }
    check(tabs.map { it.order } == listOf(0, 10, 20, 30))
    check(tabs.zipWithNext().all { (left, right) -> right.order > left.order })
    check(tabs.reversed().zipWithNext().all { (left, right) -> right.order < left.order })
    val qq = MusicCollection("8956954060", "QQ歌单", Platform.QQ, CollectionKind.PLAYLIST)
    val detail = musicDestination("mine", null, qq)
    check(detail.key == "collection:tx:PLAYLIST:8956954060")
    check(detail.order > musicDestination("mine", null, null).order)
    check(musicDestination("settings", "about", null).order == 31)
    check(musicDestination("settings", "license", null).order == 32)
    check(musicDestination("settings", "disclaimer", null).order == 32)
    check(musicDestination("settings", null, null).order <
        musicDestination("settings", "backup", null).order)
    check(musicDestination("home", null, qq).order == 1)
    println("PASS Kotlin navigation order: four tabs and nested push/pop directions")
}
KOTLIN
kotlinc "$ROOT/app/src/main/java/com/apple/android/music/PageNavigation.kt" \
  "$TMP/RoutesTest.kt" -include-runtime -d "$TMP/routes-test.jar"
java -jar "$TMP/routes-test.jar"
