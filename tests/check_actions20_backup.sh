#!/usr/bin/env bash
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
TMP="$(mktemp -d)"
trap 'rm -rf "$TMP"' EXIT
BASE="$ROOT/app/src/main/java/com/apple/android/music"
javac -encoding UTF-8 -d "$TMP" "$BASE/BackupVersionPolicy.java" "$BASE/BackupSyncPolicy.java" "$ROOT/tests/Actions20BackupSelfTest.java"
java -cp "$TMP" com.apple.android.music.Actions20BackupSelfTest
python3 -S "$ROOT/tests/check_actions20_backup_source.py"
