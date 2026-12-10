#!/usr/bin/env bash
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
TMP="$(mktemp -d)"
trap 'rm -rf "$TMP"' EXIT
BASE="$ROOT/app/src/main/java/com/apple/android/music"
TEST="$ROOT/app/src/test/java/com/apple/android/music"
javac -d "$TMP" "$BASE/PassportAttemptGate.java" "$BASE/PassportVerificationPolicy.java" \
    "$BASE/QishuiSignerPolicy.java" "$TEST/SodaSdkGateSelfTest.java"
java -cp "$TMP" com.apple.android.music.SodaSdkGateSelfTest
node "$ROOT/tests/check_nlmusic_soda_sdk.js"
