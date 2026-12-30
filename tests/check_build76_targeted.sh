#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
src=app/src/main/java/com/apple/android/music
tmp="$(mktemp -d)"
trap 'rm -rf "$tmp"' EXIT
javac -d "$tmp" "$src/ConcurrentFocusRecoveryPolicy.java" "$src/QishuiClearGrantPolicy.java" tests/Build76PolicySelfTest.java
java -cp "$tmp" com.apple.android.music.Build76PolicySelfTest
node tests/check_build76_sheet.js
python3 -S tests/check_build76_targeted.py
python3 -S tests/check_runtime_diagnostics.py
python3 -S tests/check_build75_targeted.py
