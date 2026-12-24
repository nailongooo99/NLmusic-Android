#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
tmp="$(mktemp -d)"
trap 'rm -rf "$tmp"' EXIT
if command -v javac >/dev/null 2>&1; then compiler=(javac); else compiler=(java -m jdk.compiler/com.sun.tools.javac.Main); fi
"${compiler[@]}" -d "$tmp" app/src/main/java/com/apple/android/music/LyricOffsetLookup.java tests/Build63OffsetSelfTest.java
java -cp "$tmp" com.apple.android.music.Build63OffsetSelfTest
python3 -S tests/check_build63_candidate.py
