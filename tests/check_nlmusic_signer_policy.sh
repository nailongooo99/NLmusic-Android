#!/usr/bin/env bash
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
TMP="$(mktemp -d)"
trap 'rm -rf "$TMP"' EXIT
javac -d "$TMP" "$ROOT/app/src/main/java/com/apple/android/music/QishuiSignerPolicy.java" \
  "$ROOT/app/src/test/java/com/apple/android/music/QishuiSignerPolicySelfTest.java"
java -cp "$TMP" com.apple.android.music.QishuiSignerPolicySelfTest
