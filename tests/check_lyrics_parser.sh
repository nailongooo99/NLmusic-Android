#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
command -v kotlinc >/dev/null || { echo 'Kotlin compiler missing' >&2; exit 2; }
TMP="$(mktemp -d)"
trap 'rm -rf "$TMP"' EXIT
kotlinc app/src/main/java/com/apple/android/music/LyricsData.kt tests/LyricsParserOfflineTest.kt -include-runtime -d "$TMP/lyrics.jar"
java -jar "$TMP/lyrics.jar"
