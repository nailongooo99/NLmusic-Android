#!/usr/bin/env bash
set -euo pipefail
ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
TMP="$(mktemp -d)"
trap 'rm -rf "$TMP"' EXIT
kotlinc \
  "$ROOT/app/src/main/java/com/apple/android/music/GlassStartupGuard.kt" \
  "$ROOT/app/src/main/java/com/apple/android/music/AppStartupGuard.kt" \
  "$ROOT/app/src/main/java/com/apple/android/music/LaunchAnimationMath.kt" \
  "$ROOT/tests/AppStartupGuardOfflineTest.kt" \
  -include-runtime -d "$TMP/startup-animation-tests.jar"
java -jar "$TMP/startup-animation-tests.jar"
python3 "$ROOT/tests/check_startup_safety_source.py"
