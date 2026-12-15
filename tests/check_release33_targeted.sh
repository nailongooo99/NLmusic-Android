#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
work="$(mktemp -d)"
trap 'rm -rf "$work"' EXIT
javac -encoding UTF-8 -d "$work" app/src/main/java/com/apple/android/music/Release33Policy.java tests/Release33PolicySelfTest.java
java -cp "$work" com.apple.android.music.Release33PolicySelfTest
python3 -S tests/check_release33_targeted.py
