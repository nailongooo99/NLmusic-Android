#!/usr/bin/env bash
set -euo pipefail
ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
TMP="$(mktemp -d)"
trap 'rm -rf "$TMP"' EXIT
kotlinc \
    "$ROOT/app/src/main/java/com/apple/android/music/GlassStartupGuard.kt" \
    "$ROOT/tests/GlassStartupGuardOfflineTest.kt" \
    -include-runtime -d "$TMP/glass-startup-tests.jar"
java -jar "$TMP/glass-startup-tests.jar"
