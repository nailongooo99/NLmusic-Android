#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
tmp=$(mktemp -d)
trap 'rm -rf "$tmp"' EXIT
if command -v javac >/dev/null 2>&1; then compiler=(javac); else compiler=(java -m jdk.compiler/com.sun.tools.javac.Main); fi
"${compiler[@]}" -encoding UTF-8 -d "$tmp" app/src/main/java/com/apple/android/music/Build65Policy.java tests/Build65PolicySelfTest.java
java -cp "$tmp" com.apple.android.music.Build65PolicySelfTest
python3 -S tests/check_build65_targeted.py
