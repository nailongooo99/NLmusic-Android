#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
TMP="$(mktemp -d)"
trap 'rm -rf "$TMP"' EXIT
kotlinc app/src/main/java/com/apple/android/music/LyricDisplayPolicy.kt tests/LyricDisplayPolicyOfflineTest.kt -include-runtime -d "$TMP/display.jar"
java -jar "$TMP/display.jar"
