#!/usr/bin/env bash
set -eu
cd "$(dirname "$0")/.."
D=app/src/main/java/com/apple/android/music
OUT=$(mktemp -d)
trap 'rm -rf "$OUT"' EXIT
kotlinc "$D/SourceAddressPolicy.kt" "$D/PreviewDurationPolicy.kt" tests/Nailong32PolicyOfflineTest.kt -include-runtime -d "$OUT/policy.jar"
java -jar "$OUT/policy.jar"
