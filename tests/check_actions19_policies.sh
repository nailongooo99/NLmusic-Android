#!/usr/bin/env bash
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
TMP="$(mktemp -d)"
trap 'rm -rf "$TMP"' EXIT
BASE="$ROOT/app/src/main/java/com/apple/android/music"
javac -d "$TMP/classes" "$BASE/DialogPanePolicy.java" "$BASE/AdaptiveButtonLayout.java"
kotlinc -classpath "$TMP/classes" "$BASE/AdaptiveLayoutPolicy.kt" "$BASE/NativeMetadataPolicy.kt" "$BASE/LyricAnimation.kt" "$ROOT/tests/Actions19PolicySelfTest.kt" -include-runtime -d "$TMP/policies.jar"
java -cp "$TMP/policies.jar:$TMP/classes" com.apple.android.music.Actions19PolicySelfTestKt
