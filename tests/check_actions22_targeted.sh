#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
base=app/src/main/java/com/apple/android/music
javac -encoding UTF-8 -d "$work" "$base/BrushContrastPolicy.java" "$base/KugouLoginCrypto.java" tests/Actions22PolicySelfTest.java
java -cp "$work" com.apple.android.music.Actions22PolicySelfTest
python3 -S tests/check_actions22_targeted.py
