#!/usr/bin/env bash
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
TMP="$(mktemp -d)"
trap 'rm -rf "$TMP"' EXIT
BASE="$ROOT/app/src/main/java/com/apple/android/music"
TEST="$ROOT/app/src/test/java/com/apple/android/music"
javac -d "$TMP" "$BASE/QishuiPlaybackClock.java" "$TEST/QishuiPlaybackClockSelfTest.java" \
    "$BASE/QishuiLoginTrace.java" "$TEST/QishuiLoginTraceSelfTest.java"
java -cp "$TMP" com.apple.android.music.QishuiPlaybackClockSelfTest
java -cp "$TMP" com.apple.android.music.QishuiLoginTraceSelfTest
