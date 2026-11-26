#!/bin/sh
# Compile and run the actual RemoteSources.kt parser with minimal Android stubs.
set -eu
cd "$(dirname "$0")/.."
command -v kotlinc >/dev/null || { echo 'kotlinc needed' >&2; exit 2; }
tmp="$(mktemp -d)"; trap 'rm -rf "$tmp"' EXIT HUP INT TERM
KOTLIN_LIB="$(dirname "$(command -v kotlinc)")/../lib"
COROUTINES="$KOTLIN_LIB/kotlinx-coroutines-core-jvm.jar"
kotlinc -cp "$COROUTINES" app/src/main/java/com/apple/android/music/RemoteSources.kt \
    tests/LxRemoteAndroidStub.kt tests/LxRemoteUriStub.kt \
    tests/LxRemoteProjectStub.kt tests/LxRemoteSourcesIndexTest.kt -include-runtime -d "$tmp/remote-index.jar"
java -cp "$tmp/remote-index.jar:$COROUTINES" com.apple.android.music.LxRemoteSourcesIndexTestKt
