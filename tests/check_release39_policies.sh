#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
out="$(mktemp -d)"
trap 'rm -rf "$out"' EXIT
src=app/src/main/java/com/apple/android/music
if command -v javac >/dev/null; then compiler=(javac); else compiler=(java -m jdk.compiler/com.sun.tools.javac.Main); fi
"${compiler[@]}" -d "$out" "$src/BilibiliAudioPolicy.java" "$src/SourceHealth.java" tests/Release39PoliciesSelfTest.java
java -cp "$out" com.apple.android.music.Release39PoliciesSelfTest
python3 -S tests/check_release39_wiring.py
