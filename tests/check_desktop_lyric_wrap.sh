#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
tmp="$(mktemp -d)"
trap 'rm -rf "$tmp"' EXIT
javac -d "$tmp" app/src/main/java/com/apple/android/music/DesktopLyricWrapPolicy.java tests/DesktopLyricWrapPolicyTest.java
java -cp "$tmp" com.apple.android.music.DesktopLyricWrapPolicyTest
python3 -S tests/check_desktop_lyric_wrap.py
