#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
if command -v javac >/dev/null 2>&1; then compiler=(javac); else compiler=(java -m jdk.compiler/com.sun.tools.javac.Main); fi
"${compiler[@]}" -encoding UTF-8 -d "$work" app/src/main/java/com/apple/android/music/IslandTextPolicy.java tests/IslandTextPolicySelfTest.java
java -cp "$work" com.apple.android.music.IslandTextPolicySelfTest
python3 -S tests/check_build66_targeted.py
