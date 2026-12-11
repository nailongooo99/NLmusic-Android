#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
command -v kotlinc >/dev/null || { echo 'Kotlin compiler missing' >&2; exit 2; }
KOTLIN_LIB="$(cd "$(dirname "$(command -v kotlinc)")/../lib" && pwd)"
COROUTINES="$KOTLIN_LIB/kotlinx-coroutines-core-jvm.jar"
TMP="$(mktemp -d)"
trap 'rm -rf "$TMP"' EXIT
SRC=app/src/main/java/com/apple/android/music
kotlinc -cp "$COROUTINES" "$SRC/LxProtocol.kt" "$SRC/LyricsData.kt" "$SRC/PreviewLyricsPolicy.kt" "$SRC/BrushFeedWindow.kt" "$SRC/QishuiFeedSession.kt" "$SRC/CrashReportRedaction.kt" tests/TargetedPlayerOfflineTest.kt -include-runtime -d "$TMP/check.jar"
java -cp "$TMP/check.jar:$COROUTINES" com.apple.android.music.TargetedPlayerOfflineTestKt
