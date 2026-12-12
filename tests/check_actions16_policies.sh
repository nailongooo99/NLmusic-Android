#!/usr/bin/env bash
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
TMP="$(mktemp -d)"
trap 'rm -rf "$TMP"' EXIT
BASE="$ROOT/app/src/main/java/com/apple/android/music"
javac -d "$TMP" "$BASE/DialogPanePolicy.java" "$BASE/GlassRenderPolicy.java" "$ROOT/tests/Actions16PolicySelfTest.java"
java -cp "$TMP" com.apple.android.music.Actions16PolicySelfTest
