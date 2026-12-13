#!/usr/bin/env bash
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
TMP="$(mktemp -d)"
trap 'rm -rf "$TMP"' EXIT
BASE="$ROOT/app/src/main/java/com/apple/android/music"
kotlinc "$BASE/NativeMetadataPolicy.kt" "$BASE/PreviewDurationPolicy.kt" "$ROOT/tests/Actions18PolicySelfTest.kt" -include-runtime -d "$TMP/policies.jar"
java -jar "$TMP/policies.jar"
