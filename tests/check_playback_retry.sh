#!/bin/sh
# Offline Kotlin/JVM regression test; does not imply an APK or a successful stream.
set -eu
cd "$(dirname "$0")/.."
command -v kotlinc >/dev/null || { echo "Kotlin compiler (kotlinc) is required" >&2; exit 2; }
tmp="$(mktemp -d)"
trap 'rm -rf "$tmp"' EXIT HUP INT TERM
kotlinc app/src/main/java/com/apple/android/music/AudioQualityPolicy.kt app/src/main/java/com/apple/android/music/PlaybackRecoverySession.kt \
    tests/PlaybackRecoverySessionStub.kt tests/PlaybackRecoverySessionTest.kt -include-runtime -d "$tmp/playback-retry-tests.jar"
java -jar "$tmp/playback-retry-tests.jar"
