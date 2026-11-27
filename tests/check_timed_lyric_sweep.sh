#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
TMP="$(mktemp -d)"
trap 'rm -rf "$TMP"' EXIT
kotlinc app/src/main/java/com/apple/android/music/LyricsData.kt app/src/main/java/com/apple/android/music/TimedLyricSweep.kt tests/TimedLyricSweepOfflineTest.kt -include-runtime -d "$TMP/sweep.jar"
java -jar "$TMP/sweep.jar"
