#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
tmp="$(mktemp -d)"
trap 'rm -rf "$tmp"' EXIT
if command -v javac >/dev/null 2>&1; then
  compiler=(javac)
else
  compiler=(java -m jdk.compiler/com.sun.tools.javac.Main)
fi
base=app/src/main/java/com/apple/android/music
"${compiler[@]}" -d "$tmp" "$base/LyricOffsetLookup.java" "$base/KugouVipReceiptPolicy.java" tests/Build60PolicySelfTest.java
java -cp "$tmp" com.apple.android.music.Build60PolicySelfTest
python3 -S tests/check_build60_targeted.py
