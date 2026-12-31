#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
KOTLIN_LIB="$(cd "$(dirname "$(command -v kotlinc)")/../lib" && pwd)"
COROUTINES="$KOTLIN_LIB/kotlinx-coroutines-core-jvm.jar"
TMP="$(mktemp -d)"
trap 'rm -rf "$TMP"' EXIT
kotlinc -cp "$COROUTINES" app/src/main/java/com/apple/android/music/SourceSlotPool.kt app/src/main/java/com/apple/android/music/MetadataSearchFallback.kt app/src/main/java/com/apple/android/music/AudioQualityPolicy.kt app/src/main/java/com/apple/android/music/SourceResolutionPolicy.kt app/src/main/java/com/apple/android/music/RuntimeLogBuffer.kt tests/RuntimeLogOfflineStub.kt tests/SourceSlotPoolOfflineTest.kt -include-runtime -d "$TMP/test.jar"
java -cp "$TMP/test.jar:$COROUTINES" com.apple.android.music.SourceSlotPoolOfflineTestKt
