#!/usr/bin/env bash
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
TMP="$(mktemp -d)"
trap 'rm -rf "$TMP"' EXIT
BASE="$ROOT/app/src/main/java/com/apple/android/music"
javac -d "$TMP" "$BASE/EffectRuntimePolicy.java" "$BASE/EffectIntegrityPolicy.java" "$ROOT/tests/Actions17PolicySelfTest.java"
java -cp "$TMP" com.apple.android.music.Actions17PolicySelfTest
